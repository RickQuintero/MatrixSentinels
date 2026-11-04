"""Generate the Sentinel's GeckoLib model, texture and glow mask.

    python tools/gen_sentinel_model.py

Writes into src/main/resources/assets/matrixsentinels/:
    geo/sentinel.geo.json                 bones + cubes (Bedrock 1.12 format, opens in Blockbench)
    textures/entity/sentinel.png          box-UV texture
    textures/entity/sentinel_glowmask.png eyes, claw tips and seams (GeckoLib AutoGlowingGeoLayer)

The Java side depends on these names, so keep them in sync with SentinelModel / SentinelLimbs:
    root > body > eyes, mandible_left, mandible_right, t{i}_0 > t{i}_1 > ... > t{i}_{SEGMENTS-1}

Coordinates are Blockbench pixels; the model faces north (-Z). Tentacles rest pointing straight back (+Z)
from a collar on the back of the body, so a bone rotation of 0 means "trailing behind".
Needs Pillow (pip install pillow).
"""
import json
import math
import random
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
ASSETS = ROOT / "src/main/resources/assets/matrixsentinels"

TEX = 128
TENTACLES = 10
SEGMENTS = 7
SEG_LEN = 5
SEG_WIDTH = [3, 3, 3, 2, 2, 2, 1]
COLLAR_Z = 10.5          # where tentacles leave the body
COLLAR_RADIUS = 4.0
BODY_PIVOT = [0, 12, 0]

rng = random.Random(1999)


# ── Texture atlas (shelf packing of box-UV nets) ─────────────────────────────

class Atlas:
    def __init__(self, size):
        self.size = size
        self.x = 0
        self.y = 0
        self.row_h = 0
        self.slots = {}   # (w, h, d, material) -> (u, v)

    def place(self, w, h, d, material):
        key = (w, h, d, material)
        if key in self.slots:
            return self.slots[key]
        nw, nh = 2 * (d + w), d + h
        if self.x + nw > self.size:
            self.x, self.y, self.row_h = 0, self.y + self.row_h, 0
        if self.y + nh > self.size:
            raise SystemExit(f"[gen] texture atlas full ({self.size}px); raise TEX")
        self.slots[key] = (self.x, self.y)
        self.x += nw
        self.row_h = max(self.row_h, nh)
        return self.slots[key]


atlas = Atlas(TEX)
paint_jobs = []  # (u, v, w, h, d, material)


def cube(origin, size, material, inflate=0.0, pivot=None, rotation=None):
    w, h, d = (int(math.ceil(s)) for s in size)
    u, v = atlas.place(w, h, d, material)
    paint_jobs.append((u, v, w, h, d, material))
    c = {"origin": [round(o, 3) for o in origin], "size": list(size), "uv": [u, v]}
    if inflate:
        c["inflate"] = inflate
    if pivot is not None:
        c["pivot"] = pivot
        c["rotation"] = rotation
    return c


# ── Geometry ─────────────────────────────────────────────────────────────────

bones = [{"name": "root", "pivot": [0, 0, 0]}]

bones.append({"name": "body", "parent": "root", "pivot": BODY_PIVOT, "cubes": [
    cube([-5, 7, -8], [10, 10, 17], "armor"),                    # core hull
    cube([-6.5, 8, -6], [2, 8, 13], "side"),                     # side plates with red seam
    cube([4.5, 8, -6], [2, 8, 13], "side"),
    cube([-1.5, 17, -6], [3, 2, 14], "armor_light"),             # spine ridge
    cube([-4, 16, -9], [8, 2, 9], "armor_light", inflate=0.1),   # brow
    cube([-4.5, 8, -9.5], [9, 8, 2], "face"),                    # face plate the eyes sit on
    cube([-3, 6, -9], [6, 2, 8], "armor_dark"),                  # jaw
    cube([-5.5, 6.5, 8], [11, 11, 3], "armor_dark"),             # tentacle collar
    cube([-4, 8, 11], [8, 8, 1], "collar_core"),                 # glowing collar core
    cube([-0.5, 19, -3], [1, 3, 1], "armor_light", pivot=[0, 19, -2.5], rotation=[-25, 0, 0]),  # antenna
]})

eyes = []
for x in (-3.5, -1.5, 0.5, 2.5):
    eyes.append(cube([x, 14, -10.5], [1, 1, 1], "eye"))
for x in (-3, 1):
    eyes.append(cube([x, 11, -10.5], [2, 2, 1], "eye"))
for x in (-2.5, -0.5, 1.5):
    eyes.append(cube([x, 9, -10.5], [1, 1, 1], "eye"))
bones.append({"name": "eyes", "parent": "body", "pivot": [0, 12, -9.5], "cubes": eyes})

for side, sx in (("left", -1), ("right", 1)):
    x = 2.5 * sx
    bones.append({"name": f"mandible_{side}", "parent": "body", "pivot": [x, 7, -8.5], "cubes": [
        cube([x - 1, 6, -13.5], [2, 1, 5], "claw"),
        cube([x - 0.5 - 0.5 * sx, 6, -14.5], [1, 1, 1], "tip"),
    ]})

for i in range(TENTACLES):
    theta = math.radians(i * 360 / TENTACLES)
    # GeckoLib mirrors X when it loads a model, so write -x here to get +x at runtime.
    px = round(-COLLAR_RADIUS * math.cos(theta), 3)
    py = round(BODY_PIVOT[1] + COLLAR_RADIUS * math.sin(theta), 3)
    parent = "body"
    for s in range(SEGMENTS):
        pz = COLLAR_Z + s * SEG_LEN
        w = SEG_WIDTH[s]
        cubes = [cube([px - w / 2, py - w / 2, pz - 0.5], [w, w, SEG_LEN + 1], "tentacle")]
        if s == SEGMENTS - 1:  # claw at the end
            end = pz + SEG_LEN
            for a in (-28, 28):
                cubes.append(cube([px - 0.5, py - 0.5, end - 0.5], [1, 1, 3], "claw",
                                  pivot=[px, py, end], rotation=[0, a, 0]))
            cubes.append(cube([px - 0.5, py - 0.5, end + 0.5], [1, 1, 1], "tip"))
        name = f"t{i}_{s}"
        bones.append({"name": name, "parent": parent, "pivot": [px, py, pz], "cubes": cubes})
        parent = name

geo = {
    "format_version": "1.12.0",
    "minecraft:geometry": [{
        "description": {
            "identifier": "geometry.sentinel",
            "texture_width": TEX, "texture_height": TEX,
            "visible_bounds_width": 6, "visible_bounds_height": 4, "visible_bounds_offset": [0, 1, 0],
        },
        "bones": bones,
    }],
}


# ── Painting ─────────────────────────────────────────────────────────────────

PALETTE = {
    "armor":       (40, 43, 47),
    "armor_light": (52, 56, 61),
    "armor_dark":  (27, 29, 32),
    "side":        (36, 39, 43),
    "face":        (19, 20, 23),
    "tentacle":    (33, 35, 38),
    "claw":        (66, 70, 76),
    "collar_core": (45, 8, 8),
    "eye":         (255, 38, 28),
    "tip":         (255, 60, 40),
}
GLOWING = {"eye", "tip", "collar_core"}


def faces(u, v, w, h, d):
    """Box-UV face rectangles: name -> (x, y, width, height)."""
    return {
        "up": (u + d, v, w, d), "down": (u + d + w, v, w, d),
        "east": (u, v + d, d, h), "north": (u + d, v + d, w, h),
        "west": (u + d + w, v + d, d, h), "south": (u + 2 * d + w, v + d, w, h),
    }


def shade(c, k):
    return tuple(max(0, min(255, int(ch * k))) for ch in c)


def paint(img, glow, u, v, w, h, d, material):
    base = PALETTE[material]
    for name, (fx, fy, fw, fh) in faces(u, v, w, h, d).items():
        for y in range(fh):
            for x in range(fw):
                n = rng.uniform(-0.07, 0.07)
                k = 1 + n
                if material in GLOWING:
                    # bright core, darker rim
                    rim = x in (0, fw - 1) or y in (0, fh - 1)
                    col = shade(base, 0.62 if rim and fw > 1 and fh > 1 else 1.0)
                    if material == "collar_core" and not rim:
                        col = (200, 30, 22) if (x + y) % 2 == 0 else (120, 14, 12)
                    img.putpixel((fx + x, fy + y), col + (255,))
                    glow.putpixel((fx + x, fy + y), col + (255,))
                    continue
                if fw > 2 and fh > 2:  # bevel: light top-left edge, dark bottom-right edge
                    if x == 0 or y == 0:
                        k += 0.32
                    elif x == fw - 1 or y == fh - 1:
                        k -= 0.3
                if material == "tentacle" and name not in ("north", "south"):
                    # ribs across the tentacle: the length runs along x on side faces, along y on top/bottom
                    along = x if name in ("east", "west") else y
                    if along % 3 == 0:
                        k -= 0.28
                col = shade(base, k)
                if material in ("armor", "armor_light", "side") and fw > 4 and fh > 4 and rng.random() < 0.025:
                    col = shade(base, 1.7)  # rivets
                img.putpixel((fx + x, fy + y), col + (255,))
        if material == "side" and name in ("east", "west") and fh >= 6:
            y = fy + fh // 2
            for x in range(fx + 1, fx + fw - 1):  # red machine seam, glows
                img.putpixel((x, y), (230, 34, 26, 255))
                glow.putpixel((x, y), (230, 34, 26, 255))
        if material in ("armor", "armor_dark") and fw >= 8 and fh >= 8:
            y = fy + rng.randint(3, fh - 3)
            for x in range(fx + 1, fx + fw - 1):  # panel seam
                img.putpixel((x, y), shade(base, 0.55) + (255,))


def main():
    img = Image.new("RGBA", (TEX, TEX), (0, 0, 0, 0))
    glow = Image.new("RGBA", (TEX, TEX), (0, 0, 0, 0))
    painted = set()
    for job in paint_jobs:
        key = job[:2] + (job[5],)
        if key in painted:
            continue
        painted.add(key)
        paint(img, glow, *job)

    (ASSETS / "geo").mkdir(parents=True, exist_ok=True)
    (ASSETS / "textures/entity").mkdir(parents=True, exist_ok=True)
    (ASSETS / "geo/sentinel.geo.json").write_text(json.dumps(geo, indent=1), encoding="utf-8")
    img.save(ASSETS / "textures/entity/sentinel.png")
    glow.save(ASSETS / "textures/entity/sentinel_glowmask.png")
    n_cubes = sum(len(b.get("cubes", [])) for b in bones)
    print(f"[gen] {len(bones)} bones, {n_cubes} cubes, atlas used {atlas.y + atlas.row_h}px of {TEX}")


if __name__ == "__main__":
    main()
