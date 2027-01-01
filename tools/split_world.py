"""Split the Forge 1.20.1 new_world2 export. Requires Python 3.10+ and nbtlib 2.
Run with Minecraft closed: python tools/split_world.py SOURCE NEW_SAVE
"""
import io
import json
import re
import shutil
import sys
import zlib
from pathlib import Path

import nbtlib as n
import numpy as np

# Preserve Java modified UTF-8 bytes (including surrogate pairs) during NBT round trips.
def read_string(stream, byteorder="big"):
    size = int.from_bytes(stream.read(2), byteorder)
    return stream.read(size).decode("utf8", "surrogateescape")


def write_string(value, stream, byteorder="big"):
    raw = value.encode("utf8", "surrogateescape")
    stream.write(len(raw).to_bytes(2, byteorder) + raw)


n.tag.read_string = read_string
n.tag.write_string = write_string

# Inclusive chunk X/Z and section Y ranges. Polis is above the pizzeria and lobby.
ARENAS = {
    1: ("mansion", -19, -10, -3, 3, -4, 5),
    2: ("polis", -36, -24, -4, 6, 6, 19),
    3: ("castle", -21, -11, -15, -7, -4, 19),
    4: ("pizzeria", -36, -28, -10, 2, -4, 5),
    5: ("fort", -21, -7, 4, 17, -4, 5),
}

# The hub is stepped, with a beacon pyramid below the central floor.
LOBBY = (
    (-382, 37, -23, -374, 40, -15),
    (-379, 41, -20, -377, 42, -18),
    (-385, 43, -20, -371, 46, -18),
    (-384, 43, -21, -372, 46, -17),
    (-383, 43, -22, -373, 46, -16),
    (-380, 43, -23, -376, 46, -15),
    (-379, 43, -24, -377, 46, -14),
    (-381, 47, -20, -375, 53, -18),
    (-383, 60, 3, -372, 72, 45),    # Survivors
    (-344, 41, 24, -333, 52, 66),   # Maniacs, including the rear wall
    (-432, 42, 23, -415, 70, 44),   # Parkour
)

DISCARD = {"minecraft:" + name for name in (
    "command_block", "repeating_command_block", "chain_command_block",
    "redstone_wire", "repeater", "redstone_block", "dirt", "grass_block",
)}


def in_lobby(x, y, z):
    return any(a <= x <= d and b <= y <= e and c <= z <= f for a,b,c,d,e,f in LOBBY)


def trim_lobby(section, x, z):
    """Mask a 16³ section without changing the properties of retained blocks."""
    y = int(section["Y"]) * 16
    mask = np.zeros((16, 16, 16), dtype=bool)
    for a,b,c,d,e,f in LOBBY:
        if a > x+15 or b > y+15 or c > z+15 or d < x or e < y or f < z:
            continue
        mask[max(0,b-y):e-y+1, max(0,c-z):f-z+1, max(0,a-x):d-x+1] = True
    if not mask.any():
        return False
    states = section["block_states"]
    palette = states["palette"]
    bits = max(4, (len(palette)-1).bit_length())
    indices = np.zeros(4096, dtype=np.uint64)
    if len(palette) > 1:
        shifts = np.arange(64//bits, dtype=np.uint64) * bits
        words = np.asarray(states["data"], dtype=np.uint64)
        indices = ((words[:,None] >> shifts) & ((1<<bits)-1)).ravel()[:4096]
    air = next((k for k,p in enumerate(palette) if p["Name"] == "minecraft:air"), len(palette))
    if air == len(palette):
        palette.append(n.Compound({"Name": n.String("minecraft:air")}))
    indices[~mask.ravel()] = air
    indices[np.isin(indices, [k for k,p in enumerate(palette) if p["Name"] in DISCARD])] = air
    # Close the two floor recesses that previously opened into the wiring.
    for bx, bz in ((-382, -21), (-381, -21), (-382, -17), (-381, -17)):
        if x <= bx < x+16 and z <= bz < z+16 and y <= 43 < y+16:
            quartz = next(k for k,p in enumerate(palette) if p["Name"] == "minecraft:quartz_block")
            indices[(43-y)*256 + (bz-z)*16 + bx-x] = quartz
    if np.all(indices == air):
        return False
    used, indices = np.unique(indices, return_inverse=True)
    indices = indices.astype(np.uint64)
    palette[:] = [palette[int(k)] for k in used]
    if len(palette) == 1:
        states.pop("data", None)
        return True
    bits = max(4, (len(palette)-1).bit_length())
    per_word = 64//bits
    padded = np.pad(indices, (0, -4096 % per_word)).reshape(-1, per_word)
    packed = np.bitwise_or.reduce(padded << (np.arange(per_word, dtype=np.uint64)*bits), axis=1)
    states["data"] = n.LongArray(packed.view(np.int64))
    return True


def owner(x, y, z):
    # The rear wall of the maniac hall extends three blocks into chunk Z=4.
    if x == -21 and z == 4:
        return 0
    # Lobby timer, hack counters and reset circuitry at Y=52.
    if -19 <= x <= -18 and -3 <= z <= -1 and y >= 3:
        return 0
    for i, (_, left, right, back, front, low, high) in ARENAS.items():
        if left <= x <= right and back <= z <= front and low <= y <= high:
            return i
    return 0


def dimension(i):
    return "maniacrev:" + ARENAS[i][0] if i else "minecraft:overworld"


def route(command, current=0):
    # Legacy command blocks and absolute setblock/tp commands in the datapack.
    match = re.search(r'(?:^/?| run )(setblock|tp|spawnpoint) (?:@\S+ )?(-?\d+) (-?\d+) (-?\d+)(?: |$)', command)
    if not match:
        return command
    x, y, z = (int(v) // 16 for v in match.groups()[1:])
    target = owner(x, y, z)
    if target == current:
        return command
    pos = match.start(1)
    return command[:pos] + f"execute in {dimension(target)} run " + command[pos:]


def split_chunk(tag, kind, x, z, i):
    def keep(y):
        return owner(x, int(y), z) == i

    if kind == "entities":
        entities = tag["Entities"]
        entities[:] = [e for e in entities if keep(e["Pos"][1] // 16)
                       and (i or in_lobby(*(v//1 for v in e["Pos"])))]
        return bool(entities)
    if kind == "poi":
        sections = tag["Sections"]
        for key in list(sections):
            records = sections[key]["Records"]
            if not i:
                records[:] = [r for r in records if in_lobby(*r["pos"])]
            if not keep(key) or not records:
                del sections[key]
        return bool(sections)

    sections = tag["sections"]
    sections[:] = [s for s in sections if keep(s["Y"]) and "block_states" in s
                   and (i or trim_lobby(s, x*16, z*16))]
    if not sections:
        return False
    for s in sections:
        s.pop("SkyLight", None)
        s.pop("BlockLight", None)
    for key in ("isLightOn", "Heightmaps"):
        tag.pop(key, None)
    for key in ("block_entities", "block_ticks", "fluid_ticks"):
        entries = tag.get(key, [])
        entries[:] = [e for e in entries if keep(e["y"] // 16)
                      and (i or (in_lobby(e["x"], e["y"], e["z"])
                                 and e.get("id", e.get("i")) not in DISCARD))]
    for e in tag.get("block_entities", []):
        if "Command" in e:
            e["Command"] = n.String(route(e["Command"], i))
    for j, entries in enumerate(tag.get("PostProcessing", [])):
        if not i or not keep(j + int(tag["yPos"])):
            entries.clear()
    if not i:
        tag["structures"] = n.Compound({"starts": n.Compound(), "References": n.Compound()})
    return True


def append_chunk(data, header, index, record):
    count = (len(record) + 4095) // 4096
    if count > 255:
        raise ValueError("External chunks unsupported")
    data[index:index+4] = (len(data) // 4096).to_bytes(3, "big") + bytes([count])
    data[4096+index:4100+index] = header[4096+index:4100+index]
    data.extend(record.ljust(count * 4096, b"\0"))


def split_region(path, dest):
    kind = path.parent.name
    _, rx, rz, _ = path.name.split(".")
    raw = path.read_bytes()
    outputs = {0: bytearray(8192)}
    for index in range(0, 4096, 4):
        offset = int.from_bytes(raw[index:index+3], "big") * 4096
        if not offset:
            continue
        x = int(rx)*32 + index//4 % 32
        z = int(rz)*32 + index//128
        size = int.from_bytes(raw[offset:offset+4], "big")
        record = raw[offset:offset+4+size]
        ids = {owner(x, y, z) for y in range(-4, 20)}
        if 0 in ids and not (-28 <= x <= -18 and -7 <= z <= 4):
            ids.remove(0)
        if not ids:
            continue
        if record[4] != 2:
            raise ValueError(f"Unexpected compression at {path} {x} {z}")
        original = zlib.decompress(record[5:])
        for i in ids:
            tag = n.File.parse(io.BytesIO(original))
            if not split_chunk(tag, kind, x, z, i):
                continue
            buf = io.BytesIO()
            tag.write(buf)
            body = b"\x02" + zlib.compress(buf.getvalue())
            if i not in outputs:
                outputs[i] = bytearray(8192)
            append_chunk(outputs[i], raw, index, len(body).to_bytes(4, "big") + body)
    for i, data in outputs.items():
        base = dest / "dimensions" / "maniacrev" / ARENAS[i][0] if i else dest
        (base / kind).mkdir(parents=True, exist_ok=True)
        (base / kind / path.name).write_bytes(data)


def update_save(dest):
    level = n.load(dest / "level.dat")
    data = level["Data"]
    data["LevelName"] = n.String("Maniac Revolution - Void Lobby")
    overworld = data["WorldGenSettings"]["dimensions"]["minecraft:overworld"]
    overworld["generator"] = n.parse_nbt(
        '{type:"minecraft:flat",settings:{biome:"minecraft:the_void",features:0b,lakes:0b,'
        'layers:[{block:"minecraft:air",height:1}],structure_overrides:[]}}')
    if "file/maniacpack" not in data["DataPacks"]["Enabled"]:
        raise ValueError("Expected enabled maniacpack")
    def lobby(player):
        if player.get("Dimension") == "minecraft:overworld":
            player["Pos"] = n.List[n.Double]([-378.5, 43, -18.5])
            player["Motion"] = n.List[n.Double]([0, 0, 0])
            player["FallDistance"] = n.Float(0)
    if "Player" in data:
        lobby(data["Player"])
    level.save()
    for path in (dest / "playerdata").glob("*.dat"):
        player = n.load(path)
        lobby(player)
        player.save()
    tickets = n.load(dest / "data/chunks.dat")
    for mod in tickets["data"]["ForgeForced"]:
        if mod["Mod"] == "chickenchunks":
            for entry in mod["ModForced"]:
                blocks = entry["TickingBlocks"]
                blocks[:] = [b for b in blocks if in_lobby(*(int(b[k]) for k in "XYZ"))]
            mod["ModForced"][:] = [e for e in mod["ModForced"] if e["TickingBlocks"]]
    tickets.save()


def install_pack(source_data, data):
    functions = data / "maniac/functions"
    dimensions = data / "maniacrev/dimension"
    dimensions.mkdir(parents=True, exist_ok=True)
    (functions / "arenas").mkdir(exist_ok=True)

    def read(name):
        return (source_data / "maniac/functions" / (name + ".mcfunction")).read_text(encoding="utf-8-sig")

    def write(name, lines):
        (functions / (name + ".mcfunction")).write_text(
            "\n".join(lines) + "\n", encoding="utf8")

    definition = {
        "type": "minecraft:overworld",
        "generator": {"type": "minecraft:flat", "settings": {
            "biome": "minecraft:the_void", "features": False, "lakes": False,
            "layers": [{"block": "minecraft:air", "height": 1}],
            "structure_overrides": []
        }}
    }
    # Keep the existing public functions used by Java and by the map's command blocks.
    teleports = read("game/teleport_players").splitlines()
    for line in teleports + read("game/spawn_markers").splitlines():
        match = re.search(r'Game map matches (\d+) run (?:summon \S+|setblock|tp \S+) (-?\d+) (-?\d+) (-?\d+)', line)
        if match and not line.startswith("#"):
            i, x, y, z = map(int, match.groups())
            if owner(x//16, y//16, z//16) != i:
                raise ValueError(f"Outside arena {i}: {line}")
    # Keep spectators on the same map after death until game_end resets their spawn.
    write("game/teleport_players", teleports + [
        line.replace(" run tp ", " run spawnpoint ") for line in teleports if " run tp " in line])
    play = read("game/play_game").splitlines()
    # Both /maniacrev start and /maniacrev timer start start the countdown.
    # Run neither until a later server tick confirms the complete roster.
    play.remove("maniacrev timer start")
    play.remove("maniacrev phase 1")
    play.remove("scoreboard players set playing game 1")
    for folder, number in (("mansion", 1), ("fnaf", 4)):
        cmd = f"function maniac:{folder}/{folder}_skulkclear"
        play[play.index(cmd)] = f"execute if score Game map matches {number} run {cmd}"
    split = play.index("function maniac:game/teleport_players") + 1
    write("arenas/begin", [
        "scoreboard players set #pending game 2",
        "scoreboard players set #wait game 0",
        "maniacrev timer stop",
        "tag @a remove mr_joining",
        "tag @a[team=survivors] add mr_joining",
        "tag @a[team=maniac] add mr_joining",
        "scoreboard players set #expected game 0",
        "execute as @a[tag=mr_joining] run scoreboard players add #expected game 1"
    ] + play[:split])
    write("arenas/start", [
        "scoreboard players set #pending game 0",
        "scoreboard players set playing game 1",
        "tag @a remove mr_joining",
        "maniacrev phase 1"
    ] + play[split:])
    for name in ("game/give_items", "game/game_end", "game/start_game"):
        # The old redstone triggers would otherwise place blocks in the void.
        lines = [line for line in read(name).splitlines()
                 if not re.search(r"setblock (-329 43 -79|-360 43 -90|-373 47 -19) ", line)]
        if name == "game/game_end":
            lines.append("function maniac:arenas/release")
        write(name, ["execute in minecraft:overworld run " + line
                     if line.startswith(("spawnpoint ", "tp ", "playsound ", "execute if score Game rndClass"))
                     else line for line in lines])

    release, prepare, check, arrivals = [], [], [], []
    for i, (name, left, right, back, front, _, _) in ARENAS.items():
        (dimensions / (name + ".json")).write_text(
            json.dumps(definition, indent=2) + "\n", encoding="utf8")
        area = f"{left*16} {back*16} {right*16} {front*16}"
        release.append(f"execute if score #arena game matches {i} in {dimension(i)} run forceload remove {area}")
        prepare.append(f"execute if score Game map matches {i} in {dimension(i)} run forceload add {area}")
        check.append(f"execute if score #arena game matches {i} in {dimension(i)} run function maniac:arenas/check_{name}")
        arrivals.extend([
            f"execute if score #arena game matches {i} as @a[tag=mr_joining] at @s if dimension {dimension(i)} run scoreboard players add #arrived game 1",
            f"execute if score #arena game matches {i} if score #expected game matches 1.. if score #arrived game = #expected game in {dimension(i)} run function maniac:arenas/start"
        ])
        # Entity/marker placement must wait until all arena chunks are available.
        ready = ["scoreboard players set #ready game 1"]
        for x in range(left, right+1):
            for z in range(back, front+1):
                ready.append(f"execute unless loaded {x*16} 48 {z*16} run scoreboard players set #ready game 0")
        ready.append("execute if score #ready game matches 1 run function maniac:arenas/begin")
        write("arenas/check_" + name, ready)

    write("arenas/arrivals", ["scoreboard players set #arrived game 0"] + arrivals + [
        "scoreboard players add #wait game 1",
        "execute if score #pending game matches 2 if score #wait game matches 600.. run function maniac:arenas/timeout"])
    write("arenas/release", release + ["tag @a remove mr_joining", "scoreboard players set #arena game 0",
                                       "scoreboard players set #pending game 0"])
    write("arenas/prepare", ["function maniac:arenas/release"] + prepare + [
        "scoreboard players operation #arena game = Game map"])
    write("arenas/check", check + [
        "scoreboard players add #wait game 1",
        "execute if score #pending game matches 1 if score #wait game matches 600.. run function maniac:arenas/timeout"])
    write("arenas/timeout", [
        'tellraw @a {"text":"Не удалось загрузить карту или собрать игроков за 30 секунд. Возврат в лобби.","color":"red"}',
        "function maniac:game/game_end"])
    write("game/play_game", [
        "execute unless score #arena game = Game map run function maniac:arenas/prepare",
        "scoreboard players set #wait game 0",
        "execute if score Game map matches 1..5 run scoreboard players set #pending game 1"])
    write("tick", [
        "execute if score #arena game matches 1..5 unless score Game game matches 1 run function maniac:arenas/release",
        "execute if score Game game matches 1 if score playing game matches 0 if score Game map matches 1..5 unless score #arena game = Game map run function maniac:arenas/prepare",
        "execute if score #pending game matches 2 run function maniac:arenas/arrivals",
        "execute if score #pending game matches 1 if score #arena game = Game map run function maniac:arenas/check"
    ] + read("tick").splitlines())
    write("load", read("load").splitlines() + [
        "execute unless score Game game matches 1 run function maniac:arenas/release"])


def main(source, dest):
    for a,b,c,d,e,f in LOBBY:
        for x in range(a//16, d//16+1):
            for y in range(b//16, e//16+1):
                for z in range(c//16, f//16+1):
                    if owner(x, y, z):
                        raise ValueError(f"Lobby overlaps {dimension(owner(x,y,z))} at section {x,y,z}")
    if dest.exists() or dest.is_relative_to(source):
        raise ValueError("Choose a new save outside the source folder")
    if not (source / "datapacks/maniacpack/data/maniac/functions/game/play_game.mcfunction").is_file():
        raise ValueError("Expected new_world2 export")
    if (source / "dimensions/maniacrev").exists():
        raise ValueError("Already migrated")
    def exclude(path, names):
        return {"session.lock", "region", "entities", "poi"} if Path(path) == source else set()
    shutil.copytree(source, dest, ignore=exclude)
    update_save(dest)
    install_pack(source / "datapacks/maniacpack/data", dest / "datapacks/maniacpack/data")
    for kind in ("region", "entities", "poi"):
        for x in (-2, -1):
            for z in (-1, 0):
                path = source / kind / f"r.{x}.{z}.mca"
                if path.exists():
                    print(kind, path.name, flush=True)
                    split_region(path, dest)


if __name__ == "__main__":
    main(*(Path(p).resolve() for p in sys.argv[1:]))
