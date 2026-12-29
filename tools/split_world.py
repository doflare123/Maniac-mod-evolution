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
    5: ("fort", -22, -7, 4, 17, -4, 5),
}


def owner(x, y, z):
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
        entities[:] = [e for e in entities if keep(e["Pos"][1] // 16)]
        return bool(entities)
    if kind == "poi":
        sections = tag["Sections"]
        for key in list(sections):
            if not keep(key):
                del sections[key]
        return bool(sections)

    sections = tag["sections"]
    sections[:] = [s for s in sections if keep(s["Y"]) and "block_states" in s]
    if not sections:
        return False
    for s in sections:
        s.pop("SkyLight", None)
        s.pop("BlockLight", None)
    for key in ("isLightOn", "Heightmaps"):
        tag.pop(key, None)
    for key in ("block_entities", "block_ticks", "fluid_ticks"):
        entries = tag.get(key, [])
        entries[:] = [e for e in entries if keep(e["y"] // 16)]
    for e in tag.get("block_entities", []):
        if "Command" in e:
            e["Command"] = n.String(route(e["Command"], i))
    for j, entries in enumerate(tag.get("PostProcessing", [])):
        if not keep(j + int(tag["yPos"])):
            entries.clear()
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
        if ids == {0} and not (-27 <= x <= -18 and -8 <= z <= 3):
            append_chunk(outputs[0], raw, index, record)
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
    data["LevelName"] = n.String("Maniac Revolution - Dimensions")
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
                blocks[:] = [b for b in blocks if not owner(*(int(b[k])//16 for k in "XYZ"))]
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
    play.insert(0, "maniacrev computer reset all")
    for folder, number in (("mansion", 1), ("fnaf", 4)):
        cmd = f"function maniac:{folder}/{folder}_skulkclear"
        play[play.index(cmd)] = f"execute if score Game map matches {number} run {cmd}"
    write("arenas/begin", ["scoreboard players set #pending game 0"] + play)
    for name in ("game/give_items", "game/game_end", "game/start_game"):
        lines = read(name).splitlines()
        write(name, ["execute in minecraft:overworld run " + line
                     if line.startswith(("spawnpoint ", "tp ", "playsound ", "execute if score Game rndClass"))
                     else line for line in lines])

    release, prepare, check = [], [], []
    for i, (name, left, right, back, front, _, _) in ARENAS.items():
        (dimensions / (name + ".json")).write_text(
            json.dumps(definition, indent=2) + "\n", encoding="utf8")
        area = f"{left*16} {back*16} {right*16} {front*16}"
        release.append(f"execute if score #arena game matches {i} in {dimension(i)} run forceload remove {area}")
        prepare.append(f"execute if score Game map matches {i} in {dimension(i)} run forceload add {area}")
        check.append(f"execute if score #arena game matches {i} in {dimension(i)} run function maniac:arenas/check_{name}")
        # Entity/marker placement must wait until all arena chunks are available.
        ready = ["scoreboard players set #ready game 1"]
        for x in range(left, right+1):
            for z in range(back, front+1):
                ready.append(f"execute unless loaded {x*16} 48 {z*16} run scoreboard players set #ready game 0")
        ready.append("execute if score #ready game matches 1 run function maniac:arenas/begin")
        write("arenas/check_" + name, ready)

    write("arenas/release", release + ["scoreboard players set #arena game 0",
                                       "scoreboard players set #pending game 0"])
    write("arenas/prepare", ["function maniac:arenas/release"] + prepare + [
        "scoreboard players operation #arena game = Game map"])
    write("arenas/check", check + [
        "scoreboard players add #wait game 1",
        "execute if score #pending game matches 1 if score #wait game matches 600.. run function maniac:arenas/timeout"])
    write("arenas/timeout", [
        'tellraw @a {"text":"Карта не загрузилась за 30 секунд. Возврат в лобби.","color":"red"}',
        "function maniac:game/game_end"])
    write("game/play_game", [
        "execute unless score #arena game = Game map run function maniac:arenas/prepare",
        "scoreboard players set #wait game 0",
        "execute if score Game map matches 1..5 run scoreboard players set #pending game 1"])
    write("tick", [
        "execute if score #arena game matches 1..5 unless score Game game matches 1 run function maniac:arenas/release",
        "execute if score Game game matches 1 if score playing game matches 0 if score Game map matches 1..5 unless score #arena game = Game map run function maniac:arenas/prepare",
        "execute if score #pending game matches 1 if score #arena game = Game map run function maniac:arenas/check"
    ] + read("tick").splitlines())
    write("game/game_end", read("game/game_end").splitlines() + ["function maniac:arenas/release"])
    write("load", read("load").splitlines() + [
        "execute unless score Game game matches 1 run function maniac:arenas/release"])


def main(source, dest):
    if dest.exists() or dest.is_relative_to(source):
        raise ValueError("Choose a new save outside the source folder")
    if not (source / "datapacks/maniacpack/data/maniac/functions/game/play_game.mcfunction").is_file():
        raise ValueError("Expected new_world2 export")
    if (source / "dimensions/maniacrev").exists():
        raise ValueError("Already migrated")
    shutil.copytree(source, dest, ignore=shutil.ignore_patterns("session.lock"))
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
