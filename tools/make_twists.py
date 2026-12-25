"""Builds the round off, full and neck animations. Run: python tools/make_twists.py"""
import json, math, pathlib

TWIST = 1  # 1 = twist left, -1 = twist right

def mat(axis, deg):
    c, s = math.cos(math.radians(deg)), math.sin(math.radians(deg))
    return {"z": [[c,-s,0],[s,c,0],[0,0,1]], "x": [[1,0,0],[0,c,-s],[0,s,c]], "y": [[c,0,s],[0,1,0],[-s,0,c]]}[axis]

def mul(a, b):
    return [[sum(a[i][k]*b[k][j] for k in range(3)) for j in range(3)] for i in range(3)]

def zyx(m, prev):
    """Angles (x, y, z) with m = Rz*Ry*Rx, picking the pair closest to the last frame."""
    y = math.asin(max(-1, min(1, -m[2][0])))
    x = math.atan2(m[2][1], m[2][2])
    z = math.atan2(m[1][0], m[0][0])
    def near(v, p): return v + 360*round((p - v)/360)
    options = [(x, y, z), (x+math.pi, math.pi-y, z+math.pi)]
    options = [[near(math.degrees(v), p) for v, p in zip(o, prev)] for o in options]
    return min(options, key=lambda o: sum((a-b)**2 for a, b in zip(o, prev)))

def lerp(keys, t):
    for (t0, v0), (t1, v1) in zip(keys, keys[1:]):
        if t <= t1:
            return v0 + (v1-v0)*(t-t0)/(t1-t0)
    return keys[-1][1]

def body(ticks, flip, twist, facing=0, height=((0, 0), (99, 0)), tilt=((0, 0), (99, 0))):
    """flip: + is backward. twist: + is left. facing: 180 starts turned around."""
    rot, pos, prev = {}, {}, [0, 0, 0]
    for i in range(ticks+1):
        m = mul(mat("y", facing), mul(mat("z", lerp(tilt, i)), mul(mat("x", lerp(flip, i)), mat("y", TWIST*lerp(twist, i)))))
        prev = zyx(m, prev)
        x, y, z = prev
        key = str(round(i/20, 2))
        rot[key] = [round(-x, 2), round(-y, 2), round(z, 2)]
        pos[key] = [0, round(lerp(height, i), 2), 0]
    return {"rotation": rot, "position": pos}

def limb(*keys):
    return {"rotation": {str(round(t/20, 2)): [x, 0, z] for t, x, z in keys}}

def anim(ticks, bones):
    return {"animation_length": ticks/20, "loop": "hold_on_last_frame", "bones": bones}

both = lambda arms, legs: {"right_arm": arms, "left_arm": arms, "right_leg": legs, "left_leg": legs}

RAIZ_FLIP = [(0,0),(3,-70),(6,-180),(9,-290),(12,-360)]
RAIZ_TWIST = [(0,0),(2,80),(4,150),(6,180),(12,180)]
RAIZ_TILT = [(0,0),(3,-22),(6,-44),(9,-20),(12,0)]  # leans onto the left hand

roundoff = anim(12, {
    "body": body(12, [(0,0),(3,-60),(6,-180),(9,-300),(12,-360)], [(0,0),(3,20),(6,90),(9,160),(12,180)]),
    "right_arm": limb((0,0,0),(3,-170,0),(9,-170,0),(12,-60,0)),
    "left_arm": limb((0,0,0),(3,-170,0),(9,-170,0),(12,-60,0)),
    "right_leg": limb((0,0,0),(3,-40,0),(6,0,30),(9,0,0),(12,20,0)),
    "left_leg": limb((0,0,0),(3,30,0),(6,0,-30),(9,0,0),(12,20,0)),
})

# Sloppy landing: pitch forward and catch yourself
stumble = anim(14, {
    "body": body(14, [(0,0),(4,-35),(8,-20),(14,0)], [(0,0),(14,0)], facing=0),
    **both(limb((0,-80,0),(4,-120,0),(8,-40,0),(14,0,0)),
           limb((0,-25,0),(4,-35,0),(14,0,0))),
})

# Missed it: hit your back, bounce, lie there, sit up, get a knee under you, stand
def pose(*keys):
    return {"rotation": {str(round(t/20, 2)): list(v) for t, *v in keys}}

fall = anim(44, {
    "body": body(44, [(0,0),(5,90),(7,80),(9,90),(19,90),(25,15),(29,-10),(33,-35),(38,-20),(44,0)],
                     [(0,0),(44,0)],
                     height=[(0,0),(5,-10),(7,-8),(9,-10),(25,-10),(29,-9),(33,-5),(38,-3),(44,0)]),
    # arms: fly up, flop, then the right hand plants behind you to push
    "right_arm": pose((0,-60,0,0),(5,-165,0,35),(9,-150,0,45),(19,-20,0,25),(25,35,0,20),
                      (29,45,0,15),(33,-30,0,10),(38,-20,0,5),(44,0,0,0)),
    "left_arm": pose((0,-60,0,0),(5,-165,0,-35),(9,-150,0,-45),(19,-30,0,-20),(25,-75,0,-5),
                     (29,-85,0,0),(33,-60,0,-5),(38,-25,0,-5),(44,0,0,0)),
    # legs: kick up on impact, rock into a sit, then step through
    "right_leg": pose((0,20,0,0),(5,-35,0,5),(9,-5,0,5),(19,-10,0,5),(25,-75,0,5),
                      (29,-90,0,8),(33,-25,0,5),(38,-5,0,2),(44,0,0,0)),
    "left_leg": pose((0,20,0,0),(5,-55,0,-5),(9,-10,0,-5),(19,-35,0,-5),(25,-95,0,-5),
                     (29,-60,0,-5),(33,55,0,-3),(38,20,0,-2),(44,0,0,0)),
    # chin tucks before the sit up, then looks ahead
    "head": pose((0,0,0,0),(5,-20,0,0),(9,0,0,0),(19,35,0,0),(25,25,0,0),(29,0,15,0),
                 (33,20,0,0),(38,-5,0,0),(44,0,0,0)),
})

# Swing gainer landing: right foot is already down, the left comes through after
gainer_land = anim(10, {
    "body": body(10, [(0,0),(3,-10),(10,0)], [(0,0),(10,0)], height=[(0,0),(3,-1),(10,0)]),
    "right_arm": limb((0,-70,0),(4,-40,0),(10,0,0)),
    "left_arm": limb((0,-70,0),(4,-40,0),(10,0,0)),
    "right_leg": limb((0,-10,0),(4,-12,0),(10,0,0)),
    "left_leg": limb((0,50,0),(4,20,0),(10,0,0)),
})

# Touchdown raiz: push off the right leg, turn, left hand down, block over it
# slightly off axis, land on the left foot with the right trailing, ready to swing
def arm(*keys):
    return {"rotation": {str(round(t/20, 2)): [x, 0, z] for t, x, z in keys}}

# The turn finishes early so your back leads. Hips push forward and the head drops back for the
# arch. The left leg kicks over first with the right trailing behind it.
def hips(*keys):
    """Leg pivots follow the hips forward so the legs stay attached to an arched torso."""
    return {str(round(t/20, 2)): [0, round(12*(1-math.cos(math.radians(a))), 2), round(-12*math.sin(math.radians(a)), 2)]
            for t, a in keys}

ARCH = [(0, 0), (2, 16), (4, 30), (7, 32), (9, 24), (12, 0)]
raiz = anim(12, {
    "body": body(12, RAIZ_FLIP, RAIZ_TWIST, height=[(0,0),(3,2),(5,9),(7,9),(9,4),(12,0)], tilt=RAIZ_TILT),
    "torso": {"rotation": {str(round(t/20, 2)): [-a, 0, 0] for t, a in ARCH}},
    "head": pose((0,0,0,0),(3,-35,0,0),(7,-50,0,0),(10,-25,0,0),(12,0,0,0)),
    "left_arm": arm((0,-40,0),(3,-165,15),(5,-178,38),(7,-182,40),(9,-150,20),(12,-30,0)),
    "right_arm": arm((0,30,0),(3,-60,50),(6,-60,75),(9,-80,45),(12,-60,0)),
    "right_leg": {**limb((0,0,0),(3,35,0),(6,66,10),(9,62,6),(12,45,0)), "position": hips(*ARCH)},
    "left_leg": {**limb((0,-45,0),(2,-60,0),(4,-15,-6),(6,18,-8),(9,20,-4),(12,0,0)), "position": hips(*ARCH)},
})

# Way under rotated: land on your head, crumple, flop onto your front, push up
neck = anim(54, {
    "body": body(54, [(0,180),(4,170),(9,200),(15,270),(30,270),(37,290),(44,335),(54,360)],
                     [(0,0),(54,0)],
                     height=[(0,5),(4,2),(9,3),(15,-10),(30,-10),(37,-7),(44,-4),(54,0)]),
    "right_arm": pose((0,-175,0,20),(4,-160,0,45),(15,-150,0,40),(30,-120,0,25),(37,-90,0,10),
                      (44,-50,0,5),(54,0,0,0)),
    "left_arm": pose((0,-175,0,-20),(4,-160,0,-45),(15,-170,0,-35),(30,-120,0,-25),(37,-90,0,-10),
                     (44,-50,0,-5),(54,0,0,0)),
    "right_leg": pose((0,-40,0,10),(4,-70,0,12),(9,-20,0,10),(15,10,0,8),(30,0,0,5),
                      (37,-60,0,5),(44,-70,0,4),(54,0,0,0)),
    "left_leg": pose((0,25,0,-10),(4,20,0,-12),(9,30,0,-10),(15,0,0,-8),(30,0,0,-5),
                     (37,-10,0,-5),(44,30,0,-3),(54,0,0,0)),
    "head": pose((0,45,0,0),(9,35,0,0),(15,-25,0,0),(30,0,20,0),(37,-30,0,0),(54,0,0,0)),
})

# Under rotated front flip: the same head landing, but you flop onto your back
neck_front = json.loads(json.dumps(neck))
mirrored = body(54, [(0,-180),(4,-170),(9,-200),(15,-270),(30,-270),(37,-290),(44,-335),(54,-360)],
                [(0,0),(54,0)],
                height=[(0,5),(4,2),(9,3),(15,-10),(30,-10),(37,-7),(44,-4),(54,0)])
neck_front["bones"]["body"] = mirrored

path = pathlib.Path(__file__).parent.parent / "src/main/resources/assets/backflip/player_animations/twists.json"
path.write_text(json.dumps({"format_version": "1.8.0",
    "animations": {"roundoff": roundoff, "stumble": stumble, "fall": fall, "neck": neck, "neck_front": neck_front, "raiz": raiz, "gainer_land": gainer_land}}, indent=1))

# Sanity check: body up and forward direction at each landing
m = mul(mat("y", 0), mul(mat("x", -360), mat("y", TWIST*180)))
print("roundoff up", [round(r[1]) for r in m], "faces", [round(-r[2]) for r in m])
