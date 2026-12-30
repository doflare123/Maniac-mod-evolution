"""Build the bundled world template from the output of split_world.py (not a played save)."""
import gzip
import io
import sys
import zipfile
from pathlib import Path

from split_world import ARENAS, n

OUTPUT = Path(__file__).resolve().parents[1] / "src/main/resources/maniacrev/world.zip"


def fresh_scoreboard(path):
    board = n.load(path)
    data = board["data"]
    for team in data["Teams"]:
        team["Players"].clear()
    scores = data["PlayerScores"]
    scores[:] = [e for e in scores if e["Name"] in ("Game", "game", "playing", "Итого")]
    for e in scores:
        if e["Name"] != "Game" or e["Objective"] in ("game", "map"):
            e["Score"] = n.Int(0)
    out = io.BytesIO()
    board.write(out)
    return gzip.compress(out.getvalue(), mtime=0)


def pack(root):
    # Allowlist world geometry, gameplay data and functions. Never bundle level.dat,
    # player profiles, world/server configs, mod capabilities or match history.
    files = {}
    bases = [Path(".")] + [Path("dimensions/maniacrev") / a[0] for a in ARENAS.values()]
    for base in bases:
        for folder in ("region", "entities", "poi"):
            paths = list((root / base / folder).glob("*.mca"))
            if folder == "region" and not paths:
                raise ValueError(f"No terrain in {base}")
            for path in paths:
                files[path.relative_to(root).as_posix()] = path.read_bytes()
    for name in ("idcounts.dat", "maniacrev_game_settings.dat"):
        files["data/" + name] = (root / "data" / name).read_bytes()
    for path in (root / "data").glob("map_*.dat"):
        files["data/" + path.name] = path.read_bytes()
    files["data/scoreboard.dat"] = fresh_scoreboard(root / "data/scoreboard.dat")

    pack_dir = root / "datapacks/maniacpack"
    for path in pack_dir.rglob("*"):
        if path.suffix not in (".mcmeta", ".mcfunction", ".json"):
            continue
        # The preset defines the dimensions before datapacks in the new save exist.
        if path.relative_to(pack_dir).as_posix().startswith("data/maniacrev/dimension/"):
            continue
        files[path.relative_to(root).as_posix()] = path.read_bytes()
    if "datapacks/maniacpack/data/maniac/functions/arenas/arrivals.mcfunction" not in files:
        raise ValueError("Missing match functions")
    OUTPUT.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(OUTPUT, "w") as archive:
        for name, data in sorted(files.items()):
            archive.writestr(zipfile.ZipInfo(name), data, compress_type=zipfile.ZIP_DEFLATED)
    print(f"{OUTPUT}: {len(files)} entries, {OUTPUT.stat().st_size} bytes")


if __name__ == "__main__":
    pack(Path(sys.argv[1]).resolve())
