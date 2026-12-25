# Writes the block files for every spring floor color.
import json, pathlib
root = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources"
assets, data = root / "assets/backflip", root / "data/backflip"
colors = "white orange magenta light_blue yellow lime pink gray light_gray cyan purple blue brown green red black".split()

def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2) + "\n")

def box(a, b, texture, bottom=False):
    faces = {f: {"texture": "#" + texture} for f in ("north", "south", "east", "west", "up", "down")}
    if bottom:
        faces["down"]["cullface"] = "down"
    return {"from": a, "to": b, "faces": faces}

springs = []
for x, z in ((1, 1), (11, 1), (1, 11), (11, 11), (6, 6)):
    # three coils joined by short slants on alternating sides
    for y in (0, 1.5, 3):
        springs.append(box([x, y, z], [x + 4, y + 0.6 if y < 3 else 4, z + 4], "spring", y == 0))
    springs.append(box([x, 0.6, z], [x + 1, 1.5, z + 4], "spring"))
    springs.append(box([x + 3, 2.1, z], [x + 4, 3, z + 4], "spring"))

write(assets / "models/block/spring_floor_base.json", {
    "parent": "minecraft:block/block",
    "textures": {"particle": "#wool", "planks": "minecraft:block/oak_planks", "spring": "minecraft:block/iron_block"},
    "elements": springs + [box([0, 4, 0], [16, 6.5, 16], "planks"), box([0, 6.5, 0], [16, 8, 16], "wool")]})

lang_path = assets / "lang/en_us.json"
lang = json.loads(lang_path.read_text())
lang["itemGroup.backflip.tricking"] = "Tricking Mod"
for color in colors:
    name = "spring_floor" if color == "blue" else color + "_spring_floor"
    write(assets / f"models/block/{name}.json", {"parent": "backflip:block/spring_floor_base",
                                                "textures": {"wool": f"minecraft:block/{color}_wool"}})
    write(assets / f"blockstates/{name}.json", {"variants": {"": {"model": f"backflip:block/{name}"}}})
    write(assets / f"items/{name}.json", {"model": {"type": "minecraft:model", "model": f"backflip:block/{name}"}})
    write(data / f"loot_table/blocks/{name}.json", {"type": "minecraft:block", "pools": [
        {"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"backflip:{name}"}]}]})
    lang[f"block.backflip.{name}"] = color.replace("_", " ").title() + " Spring Floor"
write(lang_path, lang)
