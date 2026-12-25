"""Draws the trampoline, energy drink and effect icon, and writes their files. Needs Pillow."""
import json, pathlib, random
from PIL import Image, ImageDraw

root = pathlib.Path(__file__).resolve().parent.parent / "src/main/resources"
assets, data = root / "assets/backflip", root / "data/backflip"
blocks = assets / "textures/block"
blocks.mkdir(parents=True, exist_ok=True)
rng = random.Random(4)

LIGHT, BLUE, WHITE, RED = (126, 200, 245), (34, 92, 196), (238, 240, 244), (214, 38, 44)
PAD, EDGE, N = 8, 3, 80  # pixels: pad width, light blue rim, whole trampoline

def write(path, obj):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, indent=2) + "\n")

def shade(c, amount):
    return tuple(max(0, min(255, v + amount)) for v in c)

def texture(size, pick):
    im = Image.new("RGB", size)
    for x in range(size[0]):
        for y in range(size[1]):
            im.putpixel((x, y), shade(pick(x, y), rng.randint(-5, 5)))
    return im

def top(x, y):
    d = min(x, y, N-1-x, N-1-y)  # distance in from the rim
    if d < EDGE:
        return shade(LIGHT, 14 if d == 0 else 0)
    if d < PAD:
        return shade(BLUE, -22 if d in (EDGE, PAD-1) else 0)
    if d < PAD + 2:  # springs between the pad and the bed
        return (176, 182, 190) if (x if min(y, N-1-y) == d else y) % 3 else (52, 56, 64)
    # Red squares: a big one, one around the middle, and the cross that joins them
    c = max(abs(x - 39.5), abs(y - 39.5))
    if 21 < c < 24 or 8 < c < 11:
        return RED
    if 11 < c < 21 and min(abs(x - 39.5), abs(y - 39.5)) < 1:
        return RED
    return shade(WHITE, -8 if (x + y) % 2 else 0)  # woven bed

full = texture((N, N), top)
for x in range(5):
    for z in range(5):
        full.crop((x*16, z*16, x*16+16, z*16+16)).save(blocks / f"trampoline_{x}_{z}.png")
full.resize((32, 32), Image.LANCZOS).save(blocks / "trampoline_small.png")
texture((16, 16), lambda x, y: shade(LIGHT, -14 if y > 13 else 0)).save(blocks / "trampoline_rim.png")
texture((16, 16), lambda x, y: BLUE).save(blocks / "trampoline_pad.png")
texture((16, 16), lambda x, y: (28, 70, 150) if x % 4 else (52, 104, 190)).save(blocks / "trampoline_frame.png")
texture((16, 16), lambda x, y: (206, 209, 216)).save(blocks / "trampoline_under.png")

def box(a, b, up, side, down):
    faces = {f: {"texture": "#" + side} for f in ("north", "south", "east", "west")}
    faces["up"] = {"texture": "#" + up, "uv": [a[0], a[2], b[0], b[2]]}
    faces["down"] = {"texture": "#" + down}
    return {"from": a, "to": b, "faces": faces}

variants = {}
for x in range(5):
    for z in range(5):
        w, e, n, s = x == 0, x == 4, z == 0, z == 4
        bed = [8 if w else 0, 8 if n else 0, 8 if e else 16, 8 if s else 16]
        parts = [box([bed[0], 14.5, bed[1]], [bed[2], 15.5, bed[3]], "top", "under", "under")]
        if w: parts.append(box([0, 12, 0], [8, 16, 16], "top", "rim", "pad"))
        if e: parts.append(box([8, 12, 0], [16, 16, 16], "top", "rim", "pad"))
        lo, hi = (8 if w else 0), (8 if e else 16)
        if n: parts.append(box([lo, 12, 0], [hi, 16, 8], "top", "rim", "pad"))
        if s: parts.append(box([lo, 12, 8], [hi, 16, 16], "top", "rim", "pad"))
        # Legs at the corners and halfway along each side
        if (w or e or n or s) and x in (0, 2, 4) and z in (0, 2, 4):
            lx, lz = (2 if w else 11 if e else 6.5), (2 if n else 11 if s else 6.5)
            parts.append(box([lx, 0, lz], [lx+3, 12, lz+3], "frame", "frame", "frame"))
        write(assets / f"models/block/trampoline_{x}_{z}.json", {
            "parent": "minecraft:block/block", "ambientocclusion": False,
            "textures": {"particle": "backflip:block/trampoline_pad", "top": f"backflip:block/trampoline_{x}_{z}",
                         **{k: f"backflip:block/trampoline_{k}" for k in ("rim", "pad", "frame", "under")}},
            "elements": parts})
        variants[f"x={x},z={z}"] = {"model": f"backflip:block/trampoline_{x}_{z}"}
write(assets / "blockstates/trampoline.json", {"variants": variants})

# In your hand it's the whole trampoline, shrunk down.
small = box([0, 5, 0], [16, 6.5, 16], "top", "rim", "under")
small["faces"]["up"]["uv"] = [0, 0, 16, 16]
write(assets / "models/item/trampoline.json", {
    "parent": "minecraft:block/block",
    "textures": {"particle": "backflip:block/trampoline_pad", "top": "backflip:block/trampoline_small",
                 **{k: f"backflip:block/trampoline_{k}" for k in ("rim", "frame", "under")}},
    "elements": [small] + [box([lx, 1.5, lz], [lx+1, 5, lz+1], "frame", "frame", "frame")
                           for lx in (1, 14) for lz in (1, 14)]})
write(assets / "items/trampoline.json", {"model": {"type": "minecraft:model", "model": "backflip:item/trampoline"}})
write(data / "loot_table/blocks/trampoline.json", {"type": "minecraft:block", "pools": [{"rolls": 1, "entries": [{
    "type": "minecraft:item", "name": "backflip:trampoline",
    "condition": {"type": "minecraft:match_block", "blocks": "backflip:trampoline", "state": {"x": "2", "z": "2"}}}]}]})

# Energy drink: a slim can with a lightning bolt
def sprite(path, rows, colors):
    im = Image.new("RGBA", (len(rows[0]), len(rows)))
    for y, row in enumerate(rows):
        assert len(row) == len(rows[0]), (path, y)
        for x, c in enumerate(row):
            if c != ".":
                im.putpixel((x, y), colors[c] + (255,))
    path.parent.mkdir(parents=True, exist_ok=True)
    im.save(path)

palette = {"k": (18, 24, 44), "s": (214, 220, 228), "g": (142, 150, 164), "b": (24, 58, 140), "B": (40, 92, 204),
           "d": (16, 38, 98), "y": (255, 226, 64), "c": (74, 226, 255), "w": (255, 255, 255)}
sprite(assets / "textures/item/energy_drink.png", [
    "................",
    "......kkkk......",
    ".....kswsgk.....",
    "....kswsssgk....",
    "....kcccccck....",
    "....kBBBybdk....",
    "....kBByybdk....",
    "....kByybbdk....",
    "....kyyyyydk....",
    "....kBByybdk....",
    "....kByybbdk....",
    "....kBybbbdk....",
    "....kcccccck....",
    "....kgsssggk....",
    ".....kggggk.....",
    "......kkkk......"], palette)
write(assets / "models/item/energy_drink.json", {"parent": "minecraft:item/generated",
                                                "textures": {"layer0": "backflip:item/energy_drink"}})
write(assets / "items/energy_drink.json", {"model": {"type": "minecraft:model", "model": "backflip:item/energy_drink"}})

# Height effect icon: two arrows up
arrow = ["..................", "........kk........", ".......kcck.......", "......kcwcck......", ".....kcwcccck.....",
         "....kcwcccccck....", "...kcwccccccccck.."[:18], "...kkkkcccckkkk..."[:18], "......kcccck......", "......kcccck......",
         "......kcccck......", "......kkkkkk......", "..................", "......kkkkkk......", "......kccccK......".replace("K", "k"),
         "......kccccK......".replace("K", "k"), "......kkkkkk......", ".................."]
arrow[6] = "...kcwccccccccck.."
arrow[6] = "...kcwcccccccck..."
sprite(assets / "textures/mob_effect/height.png", arrow, palette)

path = assets / "lang/en_us.json"
lang = json.loads(path.read_text())
lang.update({"block.backflip.trampoline": "Trampoline", "block.backflip.trampoline.no_room": "Needs a clear 5x5 space",
             "item.backflip.energy_drink": "Energy Drink", "effect.backflip.height": "Height",
             "key.backflip.view": "First person spin on/off"})
write(path, lang)
full.resize((480, 480), Image.NEAREST).save("/tmp/tramp.png") if pathlib.Path("/tmp").exists() else None
