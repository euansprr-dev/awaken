"""The deep (delve module, SPEC §28.3): Deepglass and its shard, the nine lode hearts, raw starmetal and its ingot, bell
bronze, the Tuning Fork, the Runner's piton and rope, the miner's lamp (icon and the band it wears on the head), and the
deep's own particles (sparks, grit, dust, glints, motes). Pixel art in the mod's palette like every texture; the game
tints sparks, grit, dust and glints per ore or rock.

    python3 tools/art/build_all.py delve        textures
    python3 tools/art/specs/delve.py content    blockstates, models, item models and definitions, the lamp's equipment
                                                asset, loot tables, recipes, tags, worldgen (lodes, Deepglass veins and
                                                their biome modifier), particles, lang, the fallen star's starmetal
    python3 tools/art/specs/delve.py preview DIR   a contact sheet of every texture, large

The tier metals (#awaken:tier_metal_<d|c|b|a|s>, PLAN 7.1) are written here too: the gear and Arms recipes read them.
"""
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import pixelart as P  # noqa: E402
from pixelart import Canvas, ramp, rng_for, value_noise  # noqa: E402

ROOT = os.path.abspath(os.path.join(HERE, "../../.."))
RES = os.path.join(ROOT, "src/main/resources")
ASSETS = os.path.join(RES, "assets/awaken")
DATA = os.path.join(RES, "data/awaken")
MERGE = os.path.join(ROOT, "src/main/merge/delve")

P.RAMPS.update({
    # the deep's rock: deepslate's cold grey-black, a little blue in it
    "deeprock": ["#121318", "#1a1c22", "#23262e", "#2e323b", "#3b3f4a", "#4a4f5b"],
    # Deepglass: black glass that holds a violet light
    "deepglass": ["#07050c", "#120a20", "#24133f", "#3e2470", "#6a45b0", "#b48cff", "#eadcff"],
    "starmetal": ["#0d1220", "#1e2a44", "#36507a", "#5f86b8", "#a6c8ee", "#eaf4ff"],
    "bronze": ["#2e1a0c", "#5a3314", "#8a5424", "#b87a3a", "#dca460", "#f6d29a"],
    "hemp": ["#3a2c18", "#5c4626", "#7e6336", "#a2844e", "#c4a870", "#e2cc9a"],
    "iron": ["#1c1e22", "#2e3238", "#474c55", "#68707a", "#9aa2ab", "#d2d8de"],
    "leather": ["#24160c", "#3a2414", "#54361e", "#704a2a", "#8c6038"],
})

ORES = ["coal", "copper", "iron", "gold", "redstone", "lapis", "emerald", "diamond", "deepglass"]
ORE_TITLE = {o: o.capitalize() for o in ORES}
# each heart's crystal ramp, dark to white-hot (the colours of Ore Sense's glass, deepened)
HEART = {
    "coal": ["#0c0d10", "#1b1d22", "#3a3f48", "#6c7380", "#a8b0bc", "#e6ecf4"],
    "copper": ["#2a1006", "#5a2a14", "#9a4a24", "#d8743e", "#ffb07a", "#ffe4c8"],
    "iron": ["#2a1e16", "#5a4636", "#8e7258", "#b89a80", "#ead2bc", "#fff6ec"],
    "gold": ["#3a2604", "#6e4a0a", "#b07c14", "#e2ac2a", "#ffe27a", "#fff8d8"],
    "redstone": ["#280404", "#5a0a0a", "#9a1414", "#e02a2a", "#ff7a6a", "#ffd8d0"],
    "lapis": ["#060c2e", "#0f1e64", "#2240a8", "#4a6ee0", "#9ab4ff", "#e2eaff"],
    "emerald": ["#022412", "#06401c", "#108a40", "#2cc866", "#8affb4", "#e8fff0"],
    "diamond": ["#04242a", "#0c4048", "#1a8090", "#3cc8d8", "#9ff8ff", "#ffffff"],
    "deepglass": ["#07050c", "#24133f", "#3e2470", "#6a45b0", "#b48cff", "#f4ecff"],
}
# which tool tier each heart takes (its ore's)
HEART_TOOL = {"coal": None, "copper": "stone", "iron": "stone", "lapis": "stone", "gold": "iron", "redstone": "iron",
              "emerald": "iron", "diamond": "iron", "deepglass": "diamond"}
# a heart's lump: the item and how many (before Fortune)
HEART_DROP = {"coal": ("minecraft:coal", 6, 10), "copper": ("minecraft:raw_copper", 6, 10), "iron": ("minecraft:raw_iron", 4, 7),
              "gold": ("minecraft:raw_gold", 3, 6), "redstone": ("minecraft:redstone", 10, 16), "lapis": ("minecraft:lapis_lazuli", 10, 16),
              "emerald": ("minecraft:emerald", 2, 4), "diamond": ("minecraft:diamond", 2, 4), "deepglass": ("awaken:deepglass_shard", 4, 7)}


def hx(h, a=255):
    return P.hex_rgba(h, a)


def canvas(fill, w=16, h=16):
    c = Canvas(w, h)
    for y in range(h):
        for x in range(w):
            v = fill(x, y)
            if v is not None:
                c.set(x, y, v)
    return c


def lerp(a, b, t):
    return tuple(round(a[i] + (b[i] - a[i]) * t) for i in range(4))


# ---- rock and crystal ------------------------------------------------------------------------------------------------

def rock(seed, rp="deeprock", lo=1, hi=4):
    """Deep rock: layered value noise, a few strata lines (seams follow the strata)."""
    r = ramp(rp)
    n = value_noise(16, 16, rng_for("rock", seed), scale=4, octaves=3)

    def f(x, y):
        v = n[y][x]
        strata = 0.12 if (y * 3 + int(n[(y + 5) % 16][x] * 6)) % 7 == 0 else 0.0
        i = lo + int((v - strata) * (hi - lo + 1))
        return r[max(lo - 1, min(hi, i))]
    return canvas(f)


def facets(c, cols, seed, count, cx=7.5, cy=7.5, spread=6.5, length=(3, 6), core=True):
    """Crystal facets radiating from (cx, cy): each a bright edge on a dark body, the tip lit."""
    rnd = rng_for("facets", seed)
    for k in range(count):
        ang = (k / count) * math.tau + rnd.uniform(-0.35, 0.35)
        ln = rnd.uniform(*length)
        ox = cx + math.cos(ang) * rnd.uniform(0, spread * 0.35)
        oy = cy + math.sin(ang) * rnd.uniform(0, spread * 0.35)
        for s in range(int(ln * 4)):
            t = s / (ln * 4)
            x = ox + math.cos(ang) * ln * t
            y = oy + math.sin(ang) * ln * t
            w = (1 - t) * 1.6 + 0.4
            for dx in (-1, 0, 1):
                for dy in (-1, 0, 1):
                    px, py = int(round(x + dx * w * 0.5)), int(round(y + dy * w * 0.5))
                    if not (0 <= px < 16 and 0 <= py < 16):
                        continue
                    lit = (dx - dy) > 0
                    i = 2 + int(t * 2) + (1 if lit else 0)
                    c.set(px, py, cols[min(len(cols) - 2, i)])
        tip = (int(round(ox + math.cos(ang) * ln)), int(round(oy + math.sin(ang) * ln)))
        c.set(*tip, cols[-2])
    if core:
        for (dx, dy, i) in ((0, 0, -1), (1, 0, -2), (0, 1, -2), (-1, 0, -3), (0, -1, -3), (1, 1, -3)):
            c.set(int(cx) + dx, int(cy) + dy, cols[i])
    return c


def deepglass():
    """Deepglass: black glass in deep rock, its facets dark inside and lit violet only at their edges and tips."""
    g = [hx(h) for h in P.RAMPS["deepglass"]]
    dark = [g[0], g[1], g[1], g[2], g[3], g[5], g[6]]
    c = rock("deepglass", lo=1, hi=3)
    rnd = rng_for("deepglass_body")
    for (cx, cy, n) in ((5.0, 5.5, 4), (11.0, 9.0, 5), (5.5, 12.0, 3)):
        facets(c, dark, f"dg{cx}{cy}", n, cx, cy, spread=4, length=(2.0, 3.8), core=False)
    for _ in range(5):
        x, y = rnd.randrange(16), rnd.randrange(16)
        if c.get(x, y)[2] > 50:
            c.set(x, y, g[6])
    return c


def crack(rnd, a, b, rough=0.3, depth=4):
    """A line from a to b that wanders like split rock (midpoint displacement); its ends stay put."""
    pts = [a, b]
    for _ in range(depth):
        out = [pts[0]]
        for p, q in zip(pts, pts[1:]):
            mx, my = (p[0] + q[0]) / 2, (p[1] + q[1]) / 2
            ln = math.hypot(q[0] - p[0], q[1] - p[1]) or 1.0
            off = rnd.uniform(-1, 1) * ln * rough
            out += [(mx - (q[1] - p[1]) / ln * off, my + (q[0] - p[0]) / ln * off), q]
        pts = out
    # even steps along it, so a caller can fade by distance
    walk = []
    for p, q in zip(pts, pts[1:]):
        n = max(1, int(math.hypot(q[0] - p[0], q[1] - p[1]) * 2))
        walk += [(p[0] + (q[0] - p[0]) * i / n, p[1] + (q[1] - p[1]) * i / n) for i in range(n)]
    return walk + [pts[-1]]


def heart(ore):
    """A lode's heart (SPEC §42.11): a crystallised knot of its ore grown through the rock, drawn on nothing, because the block
    model lays it over whichever rock the heart sits in."""
    cols = [hx(h) for h in HEART[ore]]
    c = Canvas()
    rnd = rng_for("heart_veins", ore)
    # the mineral's stain on the rock round the knot, in flecks that thin out toward the edges
    for y in range(16):
        for x in range(16):
            if rnd.random() < max(0.0, 0.62 - math.hypot(x - 7.5, y - 7.5) * 0.075):
                c.set(x, y, cols[2] if rnd.random() < 0.7 else cols[1])
    # a crack to the middle of each edge, where the veins on the next block pick up
    for tx, ty in ((7.5, -0.5), (16.5, 7.5), (7.5, 16.5), (-0.5, 7.5)):
        path = crack(rnd, (7.5, 7.5), (tx, ty), rough=0.22)
        for i, (x, y) in enumerate(path):
            t = i / max(1, len(path) - 1)
            c.set(int(round(x)), int(round(y)), cols[4] if t < 0.45 else cols[3])
            if t < 0.7 or rnd.random() < 0.5:
                c.set(int(round(x + (ty - 7.5) / 9)), int(round(y + (tx - 7.5) / 9)), cols[3] if t < 0.6 else cols[2])
    # the crystals that have broken through: three uneven clumps off to one side, never a star round the middle
    mx, my = 6.4 + rnd.uniform(-0.8, 0.8), 8.6 + rnd.uniform(-0.8, 0.8)
    facets(c, cols, "heart_" + ore, 8, mx, my, spread=4.6, length=(2.8, 4.8))
    facets(c, cols, "heart2_" + ore, 5, mx + 4.6, my - 3.4, spread=2.6, length=(1.8, 3.2), core=False)
    facets(c, cols, "heart3_" + ore, 4, mx + 1.2, my - 5.2, spread=1.8, length=(1.4, 2.4), core=False)
    # a dark edge round it, so the crystals stand in a broken hollow in the rock
    solid = {(x, y) for y in range(16) for x in range(16) if sum(c.get(x, y)[:3]) >= sum(cols[3][:3])}
    for x, y in solid:
        for dx, dy in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            nx, ny = x + dx, y + dy
            if 0 <= nx < 16 and 0 <= ny < 16 and (nx, ny) not in solid and c.get(nx, ny)[3] and rnd.random() < 0.55:
                c.set(nx, ny, cols[1])
    return c


def heart_shard(ore):
    """The crystal the shards standing out of a heart are cut from: a lit edge down one side, the body in the ore's colour."""
    cols = [hx(h) for h in HEART[ore]]
    rnd = rng_for("heart_shard", ore)
    c = Canvas()
    for y in range(16):
        for x in range(16):
            i = 2 + (1 if x < 3 else 0) + (1 if y < 2 and x < 8 else 0) - (1 if x > 11 else 0)
            c.set(x, y, cols[min(4, i + (1 if rnd.random() < 0.08 else 0))])
    return c


# ---- the veins on the rock round a heart (SPEC §42.11): white, so one sheet serves every ore (the game tints it) ---------------

TRACE_COLS = 8


def trace_cell(mask, reach, v):
    return (mask - 1) * 4 + reach * 2 + v


def trace_tile(mask, reach, v):
    """A vein across one block's face, from each connected edge to a wandering hub, cracked like split rock with spurs off it:
    bright and thick beside the heart (reach 0), dim and broken further out (reach 1). With one connection it's the vein's tip."""
    rnd = rng_for("lode_trace", mask, reach, v)
    c = Canvas()
    hub = (7.5 + rnd.uniform(-2.4, 2.4), 7.5 + rnd.uniform(-2.4, 2.4))
    ports = [p for bit, p in ((1, (7.5, -0.5)), (2, (7.5, 16.5)), (4, (-0.5, 7.5)), (8, (16.5, 7.5))) if mask & bit]
    tip = len(ports) == 1
    def grey(k):
        k = int(k)
        return (k, k, k, 255)
    def draw(path, base, fade):
        for i, (x, y) in enumerate(path):
            t = i / max(1, len(path) - 1)
            if reach == 1 and rnd.random() < 0.14 + (0.62 * t if fade else 0.0):
                continue
            if reach == 0 and fade and rnd.random() < 0.5 * t * t:
                continue
            ix, iy = int(round(x)), int(round(y))
            k = base * (0.72 + rnd.random() * 0.28) * (1 - 0.35 * t if fade else 1)
            for hxx, hyy in ((ix + 1, iy), (ix - 1, iy), (ix, iy + 1), (ix, iy - 1)):
                if c.get(hxx, hyy)[3] == 0 and rnd.random() < (0.28 if reach == 0 else 0.1):
                    c.set(hxx, hyy, grey(base * 0.3))
            c.set(ix, iy, grey(k))
            if reach == 0 and rnd.random() < 0.5:
                c.set(ix + (1 if rnd.random() < 0.5 else 0), iy + (1 if rnd.random() < 0.5 else 0), grey(k * 0.8))
    base = 235 if reach == 0 else 150
    for port in ports:
        path = crack(rnd, port, hub, rough=0.3)
        draw(path, base, tip)
        # a spur or two: the mineral found another crack
        for _ in range(2 if reach == 0 else 1):
            if len(path) < 8:
                continue
            sx, sy = path[rnd.randrange(3, len(path) - 3)]
            a = rnd.uniform(0, math.tau)
            ln = rnd.uniform(2.5, 5.5)
            draw(crack(rnd, (sx, sy), (sx + math.cos(a) * ln, sy + math.sin(a) * ln), rough=0.3, depth=2), base * 0.62, True)
    return c


def trace_sheet():
    c = Canvas(TRACE_COLS * 16, TRACE_COLS * 16)
    for mask in range(1, 16):
        for reach in (0, 1):
            for v in range(2):
                t = trace_tile(mask, reach, v)
                cell = trace_cell(mask, reach, v)
                ox, oy = cell % TRACE_COLS * 16, cell // TRACE_COLS * 16
                for y in range(16):
                    for x in range(16):
                        if t.get(x, y)[3]:
                            c.set(ox + x, oy + y, t.get(x, y))
    return c


def heart_frames(ore):
    """Its slow pulse: the core and facet tips breathe brighter and back (the block's animation)."""
    base = heart(ore)
    cols = [hx(h) for h in HEART[ore]]
    frames = []
    for k in range(4):
        f = base.copy()
        glow = [0.0, 0.45, 0.8, 0.45][k]
        for y in range(16):
            for x in range(16):
                p = f.get(x, y)
                if p[3] and sum(p[:3]) > sum(cols[3][:3]):
                    f.set(x, y, lerp(p, cols[-1], glow * 0.6))
        frames.append(f)
    return frames


def glow_of(c, keep):
    """The pixels that glow (their colour among {@code keep}), the rest clear: the model's emissive overlay."""
    keep = {k[:3] for k in keep}
    out = Canvas(c.w, c.h)
    for y in range(c.h):
        for x in range(c.w):
            p = c.get(x, y)
            if p[3] and p[:3] in keep:
                out.set(x, y, p)
    return out


def deepglass_glow():
    g = [hx(h) for h in P.RAMPS["deepglass"]]
    return glow_of(deepglass(), [g[5], g[6]])


def vein_cracks(k):
    """The vein's light breaking through a face (white: the game tints it the ore's light and adds it over the rock): a
    crack edge to edge (midpoint-displaced, so it wanders like split rock) with a branch and hairline spurs, a faint
    halo round it. Four shapes; the game turns them per face."""
    rnd = rng_for("vein_cracks", k)
    core = {}

    def put(x, y, v):
        x, y = int(math.floor(x)), int(math.floor(y))
        if 0 <= x < 16 and 0 <= y < 16:
            core[(x, y)] = max(core.get((x, y), 0), v)

    def path(a, b, rough=0.45, depth=4):
        pts = [a, b]
        for _ in range(depth):
            nxt = [pts[0]]
            for p, q in zip(pts, pts[1:]):
                dx, dy = q[0] - p[0], q[1] - p[1]
                n = math.hypot(dx, dy) or 1
                off = (rnd.random() - 0.5) * rough * n
                nxt += [((p[0] + q[0]) / 2 - dy / n * off, (p[1] + q[1]) / 2 + dx / n * off), q]
            pts = nxt
        return pts

    def draw(pts, hot, fall=0.0):
        total = len(pts) - 1
        for i, (p, q) in enumerate(zip(pts, pts[1:])):
            v = int(hot - fall * i / max(1, total))
            steps = int(max(abs(q[0] - p[0]), abs(q[1] - p[1])) * 2) + 1
            for s in range(steps + 1):
                t = s / steps
                put(p[0] + (q[0] - p[0]) * t, p[1] + (q[1] - p[1]) * t, v)

    def crack(a, b, hot, branch_to=None, at=0.45):
        pts = path(a, b)
        draw(pts, hot, 40)
        if branch_to:
            o = pts[int(len(pts) * at)]
            draw(path(o, branch_to, 0.5, 3), int(hot * 0.82), 50)
        # hairline spurs, dim
        for _ in range(3):
            o = pts[rnd.randrange(2, len(pts) - 2)]
            ang = rnd.random() * math.tau
            ln = rnd.uniform(1.5, 3.2)
            draw([o, (o[0] + math.cos(ang) * ln, o[1] + math.sin(ang) * ln)], int(hot * 0.5))

    if k == 0:
        crack((0, rnd.uniform(5, 11)), (16, rnd.uniform(5, 11)), 255, (rnd.uniform(9, 14), 0))
    elif k == 1:
        crack((rnd.uniform(5, 11), 0), (rnd.uniform(5, 11), 16), 255, (0, rnd.uniform(10, 15)))
    elif k == 2:
        crack((0, 0), (16, 16), 255, (16, rnd.uniform(3, 7)), 0.55)
    else:
        c0 = (rnd.uniform(6.5, 9), rnd.uniform(6.5, 9))
        crack(c0, (0, rnd.uniform(4, 12)), 255)
        crack(c0, (16, rnd.uniform(0, 5)), 235)
        crack(c0, (rnd.uniform(6, 12), 16), 220)
    c = Canvas()
    for (x, y) in core:
        for nx, ny in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)):
            if 0 <= nx < 16 and 0 <= ny < 16 and (nx, ny) not in core:
                c.set(nx, ny, (255, 255, 255, 48))
    for (x, y), v in core.items():
        c.set(x, y, (255, 255, 255, v))
    return c


def heart_glow_frames(ore):
    cols = [hx(h) for h in HEART[ore]]
    base = heart(ore)
    out = []
    for f in heart_frames(ore):
        # the core and the crystals' lit tips, and whatever the pulse brightened past them
        keep = {(x, y) for y in range(16) for x in range(16) if f.get(x, y)[3] and sum(f.get(x, y)[:3]) >= sum(cols[-2][:3]) - 6}
        g = Canvas()
        for (x, y) in keep:
            # full-bright pale pixels burn out to white under Lens: only the core keeps its heat, the tips glow in the ore's own colour
            core = sum(base.get(x, y)[:3]) >= sum(cols[-1][:3]) - 6
            g.set(x, y, f.get(x, y) if core else lerp(cols[3], f.get(x, y), 0.3))
        out.append(g)
    return out


# ---- items -----------------------------------------------------------------------------------------------------------

def outline(c):
    P._outline(c)
    return c


def shard_icon(rp, seed):
    g = [hx(h) for h in P.RAMPS[rp]]
    c = Canvas()
    # a long splinter of glass, corner to corner, with a smaller one beside it
    for (x0, y0, x1, y1, w) in ((4, 13, 12, 3, 2.3), (8, 14, 13, 8, 1.4)):
        n = 40
        for i in range(n + 1):
            t = i / n
            x, y = x0 + (x1 - x0) * t, y0 + (y1 - y0) * t
            ww = w * (1 - abs(t - 0.45) * 1.2)
            for dx in range(-2, 3):
                for dy in range(-2, 3):
                    if math.hypot(dx, dy) <= ww:
                        px, py = int(round(x + dx * 0.6)), int(round(y + dy * 0.6))
                        lit = dx - dy > 0
                        c.set(px, py, g[5 if lit else 3 if t > 0.3 else 2])
        c.set(int(round(x1)), int(round(y1)), g[6])
    return outline(c)


def nugget_icon(rp, seed, specks):
    g = [hx(h) for h in P.RAMPS[rp]]
    c = Canvas()
    rnd = rng_for("nugget", seed)
    n = value_noise(16, 16, rnd, scale=3, octaves=2)
    for y in range(16):
        for x in range(16):
            d = math.hypot((x - 7.5) / 5.6, (y - 8.2) / 4.6) + (n[y][x] - 0.5) * 0.5
            if d < 1:
                i = 1 + int((1 - d) * 2.4 + (1 if (x - y) < -2 else 0))
                c.set(x, y, g[min(4, i)])
    for _ in range(specks):
        x, y = rnd.randrange(4, 12), rnd.randrange(5, 12)
        if c.get(x, y)[3]:
            c.set(x, y, g[5])
    return outline(c)


def ingot_icon(rp, accent=None):
    g = [hx(h) for h in P.RAMPS[rp]]
    c = Canvas()
    # vanilla's ingot read: a long bar seen from above at an angle, its top face lit
    for y in range(16):
        for x in range(16):
            u, v = x - 7.5, y - 8.5
            a = (u * 0.8 + v * 0.6)
            b = (-u * 0.6 + v * 0.8)
            if abs(a) < 6.2 and abs(b) < 2.6:
                top = b < -0.2
                i = 4 if top else 2
                if abs(a) > 5.4:
                    i -= 1
                c.set(x, y, g[i])
    for (x, y) in ((5, 8), (6, 7), (7, 7), (8, 6)):
        c.set(x, y, g[5])
    if accent:
        ac = [hx(h) for h in P.RAMPS[accent]]
        for (x, y) in ((9, 8), (10, 9), (7, 10)):
            c.set(x, y, ac[4])
    return outline(c)


def starmetal_ingot():
    c = ingot_icon("starmetal")
    sm = [hx(h) for h in P.RAMPS["starmetal"]]
    for (x, y) in ((4, 9), (9, 6), (11, 9)):
        c.set(x, y, sm[5])
    return c


def tuning_fork():
    """A tuning fork, held at a slant: a copper stem, two long tines side by side, amethyst at their tips."""
    cu = [hx(h) for h in P.RAMPS["bronze"]]
    am = [hx(h) for h in P.RAMPS["deepglass"]]
    rows = [
        "...........A..A.",
        "..........aT.aT.",
        ".........Tt.Tt..",
        "........Tt.Tt...",
        ".......Tt.Tt....",
        "......Tt.Tt.....",
        ".....Tt.Tt......",
        ".....TTTt.......",
        "....TTtt........",
        "...Ss...........",
        "..Ss............",
        ".Ss.............",
        "Ss..............",
        "s...............",
        "................",
        "................",
    ]
    pal = {"T": cu[4], "t": cu[2], "S": cu[3], "s": cu[1], "A": am[6], "a": am[5]}
    c = Canvas()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch in pal:
                c.set(x, y + 1, pal[ch])
    return outline(c)


# Each verse's look (SPEC §34.4): the spine's light (ramp, None: unlit Deepglass), the head's edge (ramp, None: iron),
# the head's metal (ramp). Asleep, Kindle, Echo, Tempered, Glass, Hush, Call.
VERSE_LOOKS = [
    (None, None, "iron"),
    ("ember", None, "iron"),
    ("signal", None, "iron"),
    ("signal", "frost", "iron"),
    ("deepglass", "frost", "iron"),
    ("spirit", "frost", "obsidian"),
    ("amber", "amber", "obsidian"),
]


def delvers_pick(verse=0):
    """The Delver's Pick (SPEC §34.4): a pick held at a slant, an old ash handle bound in leather at the grip, a worn
    dark-iron head curving both ways, a thread of Deepglass set along the head's spine. Asleep the thread is dark; each
    verse lights it its own colour (Kindle ember, Echo blue), Tempered turns the edge blue-white, Hush darkens the head,
    Call gilds it."""
    spine, edge, metal = VERSE_LOOKS[verse]
    fe = [hx(h) for h in P.RAMPS[metal]]
    if len(fe) < 6:
        fe = fe + [fe[-1]] * (6 - len(fe))
    wd = [hx(h) for h in P.RAMPS["wood"]]
    lt = [hx(h) for h in P.RAMPS["leather"]]
    dg = [hx(h) for h in P.RAMPS["deepglass"]]
    rows = [
        "......HHHh......",
        "....HHhhhhHH....",
        "...Hhh.ggg.hHH..",
        "..Hh....W...hHh.",
        ".Hh....W.....hH.",
        ".h....W.......h.",
        "h....W..........",
        ".....W..........",
        "....W...........",
        "...W............",
        "...w............",
        "..L.............",
        ".Ll.............",
        "Ll..............",
        "l...............",
        "................",
    ]
    lit = [hx(h) for h in P.RAMPS[spine]] if spine else None
    hi = [hx(h) for h in P.RAMPS[edge]] if edge else None
    if metal == "obsidian":
        # a dark head still needs to read: lift it two steps
        fe = fe[2:] + [fe[-1]] * 2
    pal = {"H": fe[3], "h": fe[2], "W": wd[3], "w": wd[2], "L": lt[3], "l": lt[2], "g": lit[-2] if lit else dg[3]}
    c = Canvas()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch in pal:
                c.set(x, y, pal[ch])
    # the head's lit upper edge and its worn points (Tempered and on: blue-white; Call: gold)
    e = hi[-2] if hi else fe[4]
    for (x, y) in ((6, 0), (7, 0), (8, 0), (4, 1), (5, 1), (10, 1), (11, 1)):
        c.set(x, y, e)
    c.set(0, 6, hi[-1] if hi else fe[4])
    c.set(14, 5, hi[-1] if hi else fe[4])
    if lit:
        # the spine's brightest bead, and a glint of it on the head below
        c.set(8, 2, lit[-1])
        c.set(8, 1, lit[-3])
    return outline(c)


def pick_stone_tex():
    """The pick in the stone's parts on one sheet: the handle's wood (x 0-3), the head's iron (x 4-11, its spine's dark
    Deepglass at y 7-8), the leather grip (x 12-15)."""
    fe = [hx(h) for h in P.RAMPS["iron"]]
    wd = [hx(h) for h in P.RAMPS["wood"]]
    lt = [hx(h) for h in P.RAMPS["leather"]]
    dg = [hx(h) for h in P.RAMPS["deepglass"]]
    r = rng_for("pick_stone")
    c = Canvas()
    for y in range(16):
        for x in range(4):
            c.set(x, y, wd[2 + (1 if (x + y // 3) % 3 == 0 else 0) + (1 if x == 1 else 0) - (1 if x == 3 else 0)])
        for x in range(4, 12):
            v = 2 + (1 if r.random() < 0.35 else 0) + (1 if y < 3 else 0) - (1 if y > 12 else 0)
            c.set(x, y, dg[3] if y in (7, 8) and 5 <= x <= 10 else fe[max(1, min(4, v))])
        for x in range(12, 16):
            c.set(x, y, lt[2 + (1 if (y + x) % 4 == 0 else 0)])
    return c


def piton_icon():
    ir = [hx(h) for h in P.RAMPS["iron"]]
    c = Canvas()
    # a spike, point down-left, a ring at its head
    for i in range(9):
        x, y = 3 + i, 12 - i
        c.set(x, y, ir[4 if i > 2 else 3])
        c.set(x + 1, y, ir[2])
    for (dx, dy) in ((0, -2), (1, -2), (2, -1), (2, 0), (2, 1), (1, 2), (0, 2), (-1, 1), (-1, 0), (-1, -1)):
        c.set(12 + dx, 3 + dy, ir[5] if dy < 0 else ir[3])
    return outline(c)


def rope_icon():
    hp = [hx(h) for h in P.RAMPS["hemp"]]
    am = [hx(h) for h in P.RAMPS["amber"]] if "amber" in P.RAMPS else hp
    c = Canvas()
    # a coil: three loops, the Runners' amber tracer thread through it
    for loop, (cx, cy, r) in enumerate(((8, 7.5, 5.2), (8, 8.5, 4.0), (8, 9.5, 2.8))):
        for k in range(64):
            a = k / 64 * math.tau
            x, y = cx + math.cos(a) * r, cy + math.sin(a) * r * 0.62
            px, py = int(round(x)), int(round(y))
            lit = math.sin(a) < 0
            col = hp[4 if lit else 2]
            if (k + loop * 7) % 11 == 0:
                col = am[4]
            c.set(px, py, col)
    c.set(12, 12, hp[3])
    c.set(13, 13, hp[4])
    return outline(c)


def lamp_icon():
    br = [hx(h) for h in P.RAMPS["brass"]]
    lt = [hx(h) for h in P.RAMPS["leather"]]
    c = Canvas()
    # the strap round the back, the brass lamp at the front with its glass lit
    for k in range(48):
        a = k / 48 * math.tau
        x, y = 8 + math.cos(a) * 6, 9.5 + math.sin(a) * 3
        c.set(int(round(x)), int(round(y)), lt[3 if math.sin(a) < 0 else 2])
    for y in range(4, 11):
        for x in range(5, 11):
            d = math.hypot(x - 7.5, y - 7.5)
            if d < 3.6:
                c.set(x, y, br[4 if x < 8 else 3] if d > 2.2 else (255, 244, 214, 255) if d < 1.2 else (255, 214, 140, 255))
    c.set(6, 5, br[5])
    return outline(c)


def lamp_layer():
    """The lamp as worn (humanoid layer, 64 x 32): a leather band round the head, the brass lamp on the brow."""
    lt = [hx(h) for h in P.RAMPS["leather"]]
    br = [hx(h) for h in P.RAMPS["brass"]]
    c = Canvas(64, 32)
    # the head's four sides are u 0-32, v 8-16: a band two pixels high round them all
    for x in range(0, 32):
        c.set(x, 11, lt[3] if x % 4 else lt[2])
        c.set(x, 12, lt[2])
    # the buckle at the back
    c.set(27, 11, br[3])
    c.set(28, 11, br[4])
    # the lamp on the front face (u 8-16): a brass housing, its glass lit, a reflector rim
    for (x, y, col) in ((10, 9, br[3]), (11, 9, br[4]), (12, 9, br[4]), (13, 9, br[3]),
                        (10, 10, br[4]), (11, 10, (255, 236, 190, 255)), (12, 10, (255, 248, 226, 255)), (13, 10, br[3]),
                        (10, 11, br[3]), (11, 11, (255, 214, 140, 255)), (12, 11, (255, 236, 190, 255)), (13, 11, br[2]),
                        (11, 12, br[2]), (12, 12, br[2])):
        c.set(x, y, col)
    return c


def lamp_cage():
    """The Delver lamp's cage (SPEC §34.6): old blackened iron, four bars a face and a band top and bottom, open between
    (cutout), rust in its joints."""
    ir = [hx(h) for h in P.RAMPS["iron"]]
    r = rng_for("lamp_cage")
    c = Canvas()
    for y in range(16):
        for x in range(16):
            band = y in (0, 1, 14, 15)
            bar = x in (0, 5, 10, 15)
            if band or bar:
                v = 1 + (1 if r.random() < 0.4 else 0) + (1 if y < 2 and not bar else 0)
                c.set(x, y, ir[v])
                if (band and bar) and r.random() < 0.5:
                    c.set(x, y, (112, 62, 38, 255))
    return c


def lamp_crystal(lit):
    """The clouded crystal in the cage: dead, a milky grey-violet with dark flaws; lit, warm white at the heart going to
    amber at the edges."""
    r = rng_for("lamp_crystal", lit)
    n = value_noise(16, 16, r, scale=4)

    def f(x, y):
        d = math.hypot(x - 7.5, y - 7.5) / 10.6
        k = n[y][x]
        if lit:
            t = max(0.0, min(1.0, 1.0 - d * 0.9 + (k - 0.5) * 0.25))
            return (int(250 - 20 * (1 - t)), int(236 - 70 * (1 - t)), int(206 - 120 * (1 - t)), 255)
        t = max(0.0, min(1.0, 0.55 - d * 0.35 + (k - 0.5) * 0.5))
        return (int(92 + 70 * t), int(88 + 60 * t), int(104 + 70 * t), 255)
    return canvas(f)


def piton_block():
    ir = [hx(h) for h in P.RAMPS["iron"]]
    n = value_noise(16, 16, rng_for("piton"), scale=4)
    return canvas(lambda x, y: ir[2 + int(n[y][x] * 3)])


def rope_block():
    hp = [hx(h) for h in P.RAMPS["hemp"]]
    am = [hx(h) for h in P.RAMPS["amber"]] if "amber" in P.RAMPS else hp

    def f(x, y):
        # a braid: strands crossing every four rows, an amber tracer winding through
        strand = (x + y) % 4 < 2
        if (y * 2 + x) % 16 == 0:
            return am[4]
        return hp[4 if strand else 2] if x % 3 else hp[1]
    return canvas(f)


# ---- particles (greyscale: the game tints them) ------------------------------------------------------------------

def soft(size, r, hard=0.0, a_max=255):
    c = Canvas(size, size)
    m = (size - 1) / 2
    for y in range(size):
        for x in range(size):
            d = math.hypot(x - m, y - m) / r
            if d < 1:
                a = int(a_max * ((1 - d) ** (1.4 - hard)))
                c.set(x, y, (255, 255, 255, a))
    return c


def spark_frames():
    """A white-hot fleck: a hard bright core in a short soft bloom, shrinking as it cools."""
    out = []
    for r, core in ((3.4, 2), (2.8, 2), (2.2, 1), (1.6, 1)):
        c = soft(8, r, hard=0.7)
        for dx in range(core):
            for dy in range(core):
                c.set(3 + dx, 3 + dy, (255, 255, 255, 255))
        out.append(c)
    return out


def grit_frames():
    out = []
    for k in range(4):
        rnd = rng_for("grit", k)
        c = Canvas(8, 8)
        for _ in range(3 + k % 2):
            x, y = rnd.randrange(2, 6), rnd.randrange(2, 6)
            v = rnd.randrange(170, 255)
            c.set(x, y, (v, v, v, 255))
            if rnd.random() < 0.6:
                c.set(x + 1, y, (v - 40, v - 40, v - 40, 255))
        out.append(c)
    return out


def dust_frames():
    return [soft(8, r, a_max=a) for r, a in ((3.8, 170), (3.4, 140), (2.8, 100))]


def glint_frames():
    out = []
    for arm in (1, 2, 3, 2):
        c = soft(9, 1.8, hard=0.4)
        for i in range(-arm, arm + 1):
            a = 255 - abs(i) * 50
            c.set(4 + i, 4, (255, 255, 255, a))
            c.set(4, 4 + i, (255, 255, 255, a))
        c.set(4, 4, (255, 255, 255, 255))
        out.append(c)
    return out


def mote_frames():
    return [soft(8, r, hard=0.2) for r in (2.2, 3.0, 3.6, 2.6)]


PARTICLES = {"delve_spark": spark_frames, "delve_grit": grit_frames, "delve_dust": dust_frames, "delve_glint": glint_frames,
             "delve_mote": mote_frames}


def build(out):
    out.block("deepglass", deepglass())
    out.block("deepglass_glow", deepglass_glow())
    for o in ORES:
        out.block(o + "_lode_heart", heart_frames(o), frametime=20)
        out.block(o + "_lode_heart_glow", heart_glow_frames(o), frametime=20)
        out.block(o + "_lode_heart_shard", heart_shard(o))
    out.block("lode_trace", trace_sheet())
    for k in range(4):
        out.block(f"vein_cracks_{k}", vein_cracks(k))
    out.block("piton", piton_block())
    out.block("runner_line", rope_block())
    out.item("deepglass_shard", shard_icon("deepglass", "dg"))
    out.item("raw_starmetal", nugget_icon("starmetal", "raw_starmetal", 6))
    out.item("starmetal_ingot", starmetal_ingot())
    out.item("bell_bronze_ingot", ingot_icon("bronze", accent="deepglass"))
    out.item("tuning_fork", tuning_fork())
    for v in range(len(VERSE_LOOKS)):
        out.item("waking_pick" if v == 0 else f"waking_pick_{v}", delvers_pick(v))
    out.block("waking_pick_stone", pick_stone_tex())
    out.item("piton", piton_icon())
    out.block("delver_lamp_cage", lamp_cage())
    out.block("delver_lamp_crystal", lamp_crystal(False))
    out.block("delver_lamp_crystal_lit", lamp_crystal(True))
    out.item("runner_rope", rope_icon())
    out.item("miners_lamp", lamp_icon())
    out._save("entity/equipment/humanoid/miners_lamp", lamp_layer())
    for name, fn in PARTICLES.items():
        for i, f in enumerate(fn()):
            out.particle(f"{name}_{i}", f)


# ---- content ---------------------------------------------------------------------------------------------------------

def write(path, data):
    import sys as _sys; _sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../loot'))
    from loot_grammar import loot26; data = loot26(path, data)  # loot tables in the 26.3 grammar (SPEC §73.1)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w") as f:
        json.dump(data, f, indent=2, ensure_ascii=False)
        f.write("\n")


def cube(name):
    write(os.path.join(ASSETS, "models/block", name + ".json"), {"parent": "minecraft:block/cube_all", "textures": {"all": "awaken:block/" + name}})


def glowing_cube(name):
    """A cube in its texture with a second skin of just its glowing pixels at full light (the crystal's light shows in
    the dark, the rock round it stays lit by the world)."""
    faces = lambda tex: {d: {"uv": [0, 0, 16, 16], "texture": tex, "cullface": d} for d in ("down", "up", "north", "south", "west", "east")}  # noqa: E731
    write(os.path.join(ASSETS, "models/block", name + ".json"), {
        "parent": "minecraft:block/block", "render_type": "minecraft:cutout",
        "textures": {"all": "awaken:block/" + name, "glow": "awaken:block/" + name + "_glow", "particle": "awaken:block/" + name},
        "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces("#all")},
                     {"from": [0, 0, 0], "to": [16, 16, 16], "light_emission": 15, "shade_direction_override": "up",
                      "neoforge_data": {"ambient_occlusion": False}, "faces": faces("#glow")}]})


# a heart's look in each rock (LodeHeartBlock.Host): the rock's own block model, so it matches the wall exactly
HEART_HOSTS = {"deepslate": "minecraft:block/deepslate", "stone": "minecraft:block/stone", "andesite": "minecraft:block/andesite",
               "diorite": "minecraft:block/diorite", "granite": "minecraft:block/granite", "tuff": "minecraft:block/tuff",
               "rootstone": "awaken:block/caves/rootstone", "ochre": "awaken:block/caves/ochre_stone", "limestone": "awaken:block/caves/limestone",
               "slate": "awaken:block/caves/banded_slate", "siltstone": "awaken:block/caves/siltstone", "glimmer": "awaken:block/caves/glimmerstone",
               "basalt": "awaken:block/caves/column_basalt", "seepstone": "awaken:block/caves/seepstone"}


def heart_particle(o):
    return "awaken:block/deepglass" if o == "deepglass" else f"minecraft:block/{o}_ore"


def heart_shards(o):
    """Crystals standing out of each face of the heart, three to a face, so the knot has an outline of its own. Each face's shards
    go when something solid is against that face."""
    rnd = rng_for("heart_shards", o)
    els = []
    for face in ("north", "south", "east", "west", "up", "down"):
        for w, h, dp in ((2.4, 2.8, 1.4), (1.8, 2.2, 1.0), (1.2, 1.6, 0.6)):
            cu, cv = 8 + rnd.uniform(-3.4, 3.4), 8 + rnd.uniform(-3.4, 3.4)
            a0, a1, b0, b1 = round(cu - w / 2, 2), round(cu + w / 2, 2), round(cv - h / 2, 2), round(cv + h / 2, 2)
            frm, to = {"north": ([a0, b0, -dp], [a1, b1, 0]), "south": ([a0, b0, 16], [a1, b1, 16 + dp]),
                       "west": ([-dp, b0, a0], [0, b1, a1]), "east": ([16, b0, a0], [16 + dp, b1, a1]),
                       "down": ([a0, -dp, b0], [a1, 0, b1]), "up": ([a0, 16, b0], [a1, 16 + dp, b1])}[face]
            faces = {d: {"uv": [1, 1, 5, 5], "texture": "#shard", "cullface": face} for d in ("north", "south", "east", "west", "up", "down")}
            els.append({"from": frm, "to": to, "light_emission": 9, "shade_direction_override": "up", "neoforge_data": {"ambient_occlusion": False}, "faces": faces})
    return els


def heart_models(o):
    """The heart: its knot of crystal as one model, over the block model of the rock it sits in. The model named for the heart is
    the same thing in deepslate, for the item in the hand."""
    name = o + "_lode_heart"
    # turned differently on each face, so the same drawing doesn't repeat round the block
    turn = {"down": 180, "up": 90, "north": 0, "south": 180, "west": 90, "east": 270}
    faces = lambda tex: {d: {"uv": [0, 0, 16, 16], "texture": tex, "cullface": d, "rotation": turn[d]} for d in turn}  # noqa: E731
    skin = {"from": [-0.005, -0.005, -0.005], "to": [16.005, 16.005, 16.005], "faces": faces("#all")}
    glow = {"from": [-0.01, -0.01, -0.01], "to": [16.01, 16.01, 16.01], "light_emission": 15, "shade_direction_override": "up",
            "neoforge_data": {"ambient_occlusion": False}, "faces": faces("#glow")}
    tex = {"all": "awaken:block/" + name, "glow": "awaken:block/" + name + "_glow", "shard": "awaken:block/" + name + "_shard", "particle": heart_particle(o)}
    write(os.path.join(ASSETS, "models/block/lode_heart", o + "_knot.json"),
          {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "textures": tex, "elements": [skin, glow] + heart_shards(o)})
    write(os.path.join(ASSETS, "models/block", name + ".json"),
          {"parent": "minecraft:block/block", "render_type": "minecraft:cutout", "textures": {**tex, "rock": "minecraft:block/deepslate"},
           "elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": faces("#rock")}, skin, glow]})
    write(os.path.join(ASSETS, "blockstates", name + ".json"), {"multipart": [{"apply": {"model": f"awaken:block/lode_heart/{o}_knot"}}] + [
        {"when": {"host": h}, "apply": {"model": m}} for h, m in HEART_HOSTS.items()]})


def trace_models():
    """The veins on the rock (LodeTraceBlock): one plane per connection shape, reach and cut, turned to the face it's on."""
    turns = {"north": {}, "east": {"y": 90}, "south": {"y": 180}, "west": {"y": 270}, "down": {"x": 90}, "up": {"x": 270}}
    size = 16 / TRACE_COLS
    for mask in range(1, 16):
        for reach in (0, 1):
            for v in range(2):
                cell = trace_cell(mask, reach, v)
                cx, cy = cell % TRACE_COLS, cell // TRACE_COLS
                write(os.path.join(ASSETS, "models/block/lode_trace", f"{mask}_{reach}_{v}.json"), {
                    "ambientocclusion": False, "render_type": "minecraft:cutout",
                    "textures": {"particle": "awaken:block/lode_trace", "t": "awaken:block/lode_trace"},
                    "elements": [{"from": [0, 0, 0.1], "to": [16, 16, 0.1], "light_emission": 8 if reach == 0 else 5,
                                  "faces": {"south": {"uv": [cx * size, cy * size, (cx + 1) * size, (cy + 1) * size], "texture": "#t", "tintindex": 0}}}]})
    flag = lambda m, b: str(bool(m & b)).lower()  # noqa: E731
    variants = {}
    for f, rot in turns.items():
        for mask in range(16):
            for reach in (0, 1):
                key = f"down={flag(mask, 2)},facing={f},left={flag(mask, 4)},reach={reach},right={flag(mask, 8)},up={flag(mask, 1)}"
                variants[key] = [{"model": f"awaken:block/lode_trace/{mask or 1}_{reach}_{v}", **rot} for v in range(2)]
    write(os.path.join(ASSETS, "blockstates/lode_trace.json"), {"variants": variants})


def piton_models():
    """The piton: a spike out of the wall (north-facing model: the wall to the south), a ring at its head; roped, a knot
    under the ring and the rope's first length down to the cell's floor."""
    spike = {"from": [7.5, 8, 9], "to": [8.5, 9, 16], "faces": {d: {"texture": "#iron"} for d in ("north", "south", "east", "west", "up", "down")}}
    ring = [
        {"from": [7, 9, 7.5], "to": [9, 10.5, 8.5]},
        {"from": [7, 6.5, 7.5], "to": [9, 8, 8.5]},
        {"from": [6, 7, 7.5], "to": [7, 10, 8.5]},
        {"from": [9, 7, 7.5], "to": [10, 10, 8.5]},
    ]
    for r in ring:
        r["faces"] = {d: {"texture": "#iron"} for d in ("north", "south", "east", "west", "up", "down")}
    plate = {"from": [6.5, 7.5, 15.5], "to": [9.5, 10.5, 16], "faces": {d: {"texture": "#iron"} for d in ("north", "east", "west", "up", "down")}}
    base = {"parent": "minecraft:block/block", "ambientocclusion": False, "textures": {"iron": "awaken:block/piton", "particle": "awaken:block/piton"},
            "elements": [spike, plate] + ring}
    write(os.path.join(ASSETS, "models/block/piton.json"), base)
    knot = {"from": [7, 5, 7], "to": [9, 7.5, 9], "faces": {d: {"texture": "#rope"} for d in ("north", "south", "east", "west", "up", "down")}}
    line = {"from": [7.25, 0, 7.25], "to": [8.75, 5, 8.75], "faces": {d: {"texture": "#rope"} for d in ("north", "south", "east", "west")}}
    roped = {"parent": "minecraft:block/block", "ambientocclusion": False,
             "textures": {"iron": "awaken:block/piton", "rope": "awaken:block/runner_line", "particle": "awaken:block/piton"},
             "elements": [spike, plate] + ring + [knot, line]}
    write(os.path.join(ASSETS, "models/block/piton_roped.json"), roped)
    variants = {}
    for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        for r in ("false", "true"):
            v = {"model": "awaken:block/piton" + ("_roped" if r == "true" else "")}
            if y:
                v["y"] = y
            variants[f"facing={facing},roped={r}"] = v
    write(os.path.join(ASSETS, "blockstates/piton.json"), {"variants": variants})


def pick_stone_model():
    """The pick in the stone (facing north: the drift's end face to the south): a mound of cobbled deepslate, the head
    driven into it at a slant with one point showing, the handle leaning out of it toward you."""
    def box(f, t, tex, uv=None, rot=None):
        e = {"from": f, "to": t, "faces": {d: ({"texture": tex, "uv": uv} if uv else {"texture": tex}) for d in ("north", "south", "east", "west", "up", "down")}}
        if rot:
            e["rotation"] = rot
        return e
    lean = {"angle": -22.5, "axis": "x", "origin": [8, 3, 9]}
    elements = [
        box([3, 0, 5], [13, 3, 15], "#rock"),
        box([5, 3, 8], [11, 5, 14], "#rock"),
        # the head: its point showing out of the mound, the rest in the rock
        box([4.5, 3.5, 9], [11.5, 5.5, 10.5], "#pick", uv=[4, 2, 11, 4], rot=lean),
        box([3.5, 2.5, 9], [5, 4.5, 10.5], "#pick", uv=[4, 1, 6, 3], rot=lean),
        # the handle and its grip
        box([7.25, 4, 9.25], [8.75, 13, 10.75], "#pick", uv=[0, 0, 2, 9], rot=lean),
        box([7, 13, 9], [9, 16, 11], "#pick", uv=[12, 0, 14, 3], rot=lean),
    ]
    write(os.path.join(ASSETS, "models/block/waking_pick_stone.json"), {
        "parent": "minecraft:block/block", "ambientocclusion": False,
        "textures": {"rock": "minecraft:block/cobbled_deepslate", "pick": "awaken:block/waking_pick_stone", "particle": "minecraft:block/cobbled_deepslate"},
        "elements": elements})
    variants = {}
    for facing, y in (("north", 0), ("east", 90), ("south", 180), ("west", 270)):
        v = {"model": "awaken:block/waking_pick_stone"}
        if y:
            v["y"] = y
        variants[f"facing={facing}"] = v
    write(os.path.join(ASSETS, "blockstates/waking_pick_stone.json"), {"variants": variants})


def lamp_models():
    """The Delver lamp: a crystal in an iron cage with a cap and a hook, hung from the roof (cutout); dead and lit."""
    def box(f, t, tex, sides=("north", "south", "east", "west", "up", "down"), uv=None):
        return {"from": f, "to": t, "faces": {d: ({"texture": tex, "uv": uv} if uv else {"texture": tex}) for d in sides}}
    hook = [{"from": [6.5, 14, 8], "to": [9.5, 16, 8], "rotation": {"origin": [8, 8, 8], "axis": "y", "angle": a},
             "faces": {"north": {"texture": "#cage", "uv": [0, 0, 3, 2]}, "south": {"texture": "#cage", "uv": [0, 0, 3, 2]}}} for a in (45, -45)]
    for lit in (False, True):
        name = "delver_lamp" + ("_lit" if lit else "")
        write(os.path.join(ASSETS, "models/block", name + ".json"), {
            "parent": "minecraft:block/block", "ambientocclusion": False, "render_type": "minecraft:cutout",
            "textures": {"cage": "awaken:block/delver_lamp_cage", "crystal": "awaken:block/delver_lamp_crystal" + ("_lit" if lit else ""),
                         "particle": "awaken:block/delver_lamp_cage"},
            "elements": [
                box([5.5, 3, 5.5], [10.5, 10.5, 10.5], "#crystal"),
                box([3, 1, 3], [13, 12, 13], "#cage"),
                box([5, 12, 5], [11, 14, 11], "#cage", uv=[0, 0, 6, 2]),
            ] + hook})
    write(os.path.join(ASSETS, "blockstates/delver_lamp.json"), {"variants": {
        "lit=false": {"model": "awaken:block/delver_lamp"}, "lit=true": {"model": "awaken:block/delver_lamp_lit"}}})
    write(os.path.join(ASSETS, "items", "delver_lamp.json"), {"model": {"type": "minecraft:model", "model": "awaken:block/delver_lamp"}})


def rope_model():
    faces = {d: {"texture": "#rope", "uv": [6, 0, 9, 16]} for d in ("north", "south", "east", "west")}
    write(os.path.join(ASSETS, "models/block/runner_line.json"), {
        "parent": "minecraft:block/block", "ambientocclusion": False,
        "textures": {"rope": "awaken:block/runner_line", "particle": "awaken:block/runner_line"},
        "elements": [{"from": [7.25, 0, 7.25], "to": [8.75, 16, 8.75], "faces": faces}]})
    write(os.path.join(ASSETS, "blockstates/runner_line.json"), {"variants": {"": {"model": "awaken:block/runner_line"}}})


def item_generated(name, texture=None):
    write(os.path.join(ASSETS, "models/item", name + ".json"), {"parent": "minecraft:item/generated", "textures": {"layer0": "awaken:item/" + (texture or name)}})
    write(os.path.join(ASSETS, "items", name + ".json"), {"model": {"type": "minecraft:model", "model": "awaken:item/" + name}})


def item_handheld(name):
    write(os.path.join(ASSETS, "models/item", name + ".json"), {"parent": "minecraft:item/handheld", "textures": {"layer0": "awaken:item/" + name}})
    write(os.path.join(ASSETS, "items", name + ".json"), {"model": {"type": "minecraft:model", "model": "awaken:item/" + name}})


def item_block(name):
    write(os.path.join(ASSETS, "items", name + ".json"), {"model": {"type": "minecraft:model", "model": "awaken:block/" + name}})


def loot(name, pools):
    write(os.path.join(DATA, "loot_table/blocks", name + ".json"), {"type": "minecraft:block", "pools": pools, "random_sequence": "awaken:blocks/" + name})


SILK = {"type": "minecraft:match_tool", "predicate": {"predicates": {"minecraft:enchantments": [{"enchantments": "minecraft:silk_touch", "levels": {"min": 1}}]}}}


def ore_drop(item, lo, hi):
    return {"type": "minecraft:item", "name": item, "modifier": [
        {"type": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": lo, "max": hi}, "add": False},
        {"type": "minecraft:apply_bonus", "enchantment": "minecraft:fortune", "formula": "minecraft:ore_drops"},
        {"type": "minecraft:explosion_decay"}]}


def recipes():
    r = os.path.join(DATA, "recipe")
    write(os.path.join(r, "starmetal_ingot_from_smelting.json"), {"type": "minecraft:smelting", "category": "misc", "cookingtime": 400,
          "experience": 2.0, "group": "starmetal_ingot", "ingredient": "awaken:raw_starmetal", "result": {"id": "awaken:starmetal_ingot"}})
    write(os.path.join(r, "starmetal_ingot_from_blasting.json"), {"type": "minecraft:blasting", "category": "misc", "cookingtime": 200,
          "experience": 2.0, "group": "starmetal_ingot", "ingredient": "awaken:raw_starmetal", "result": {"id": "awaken:starmetal_ingot"}})
    write(os.path.join(r, "bell_bronze_ingot.json"), {"type": "minecraft:crafting_shapeless", "category": "misc",
          "ingredients": ["minecraft:copper_ingot", "minecraft:copper_ingot", "minecraft:copper_ingot", "minecraft:amethyst_shard"],
          "result": {"id": "awaken:bell_bronze_ingot", "count": 3}})
    # a bell, cast from bell bronze: vanilla never let you make one
    write(os.path.join(r, "bell_from_bell_bronze.json"), {"type": "minecraft:crafting_shaped", "category": "misc",
          "key": {"B": "awaken:bell_bronze_ingot", "/": "minecraft:stick"}, "pattern": [" / ", "BBB", "B B"], "result": {"id": "minecraft:bell"}})
    write(os.path.join(r, "tuning_fork.json"), {"type": "minecraft:crafting_shaped", "category": "equipment",
          "key": {"A": "minecraft:amethyst_shard", "C": "minecraft:copper_ingot"}, "pattern": ["A A", "C C", " C "], "result": {"id": "awaken:tuning_fork"}})
    write(os.path.join(r, "piton.json"), {"type": "minecraft:crafting_shaped", "category": "equipment",
          "key": {"I": "minecraft:iron_ingot", "N": "minecraft:iron_nugget"}, "pattern": ["N", "I", "I"], "result": {"id": "awaken:piton", "count": 4}})
    write(os.path.join(r, "runner_rope.json"), {"type": "minecraft:crafting_shaped", "category": "equipment",
          "key": {"S": "minecraft:string", "N": "minecraft:iron_nugget"}, "pattern": ["SSS", "SNS", "SSS"], "result": {"id": "awaken:runner_rope"}})
    write(os.path.join(r, "miners_lamp.json"), {"type": "minecraft:crafting_shaped", "category": "equipment",
          "key": {"L": "minecraft:leather", "C": "minecraft:copper_ingot", "G": "minecraft:glowstone_dust"}, "pattern": ["LCL", "CGC"],
          "result": {"id": "awaken:miners_lamp"}})


def tags():
    t = os.path.join(MERGE, "data")
    hearts = ["awaken:" + o + "_lode_heart" for o in ORES]
    write(os.path.join(t, "minecraft/tags/block/mineable/pickaxe.json"), {"values": ["awaken:deepglass", "awaken:piton", "awaken:delver_lamp"] + hearts})
    write(os.path.join(t, "minecraft/tags/block/needs_diamond_tool.json"), {"values": ["awaken:deepglass", "awaken:deepglass_lode_heart"]})
    write(os.path.join(t, "minecraft/tags/block/needs_iron_tool.json"), {"values": ["awaken:" + o + "_lode_heart" for o in ORES if HEART_TOOL[o] == "iron"]})
    write(os.path.join(t, "minecraft/tags/block/needs_stone_tool.json"), {"values": ["awaken:" + o + "_lode_heart" for o in ORES if HEART_TOOL[o] == "stone"]})
    # the Veil sees Deepglass and the hearts; each heart counts as its ore (Ore Sense's colour, the Veil's)
    write(os.path.join(t, "c/tags/block/ores.json"), {"values": ["awaken:deepglass"] + hearts})
    for o in ORES[:-1]:
        write(os.path.join(t, f"c/tags/block/ores/{o}.json"), {"values": [f"awaken:{o}_lode_heart"]})
        write(os.path.join(t, f"minecraft/tags/block/{o}_ores.json"), {"values": [f"awaken:{o}_lode_heart"]})
    write(os.path.join(t, "awaken/tags/block/runner_climbs.json"), {"values": ["awaken:runner_line"]})
    # the tier metals (PLAN 7.1): one item each, nothing to stand in for it
    metals = {"d": "minecraft:iron_ingot", "c": "minecraft:diamond", "b": "awaken:deepglass_shard", "a": "minecraft:netherite_scrap",
              "s": "awaken:starmetal_ingot"}
    for k, v in metals.items():
        write(os.path.join(t, f"awaken/tags/item/tier_metal_{k}.json"), {"values": [v]})
    sets = ["wildhide", "beastbound", "gatewrought", "veilwoven", "lordscale", "sovereign"]
    write(os.path.join(t, "awaken/tags/item/mining_tools.json"), {"values": ["#minecraft:pickaxes"] + [{"id": f"awaken:{s}_mattock", "required": False} for s in sets]})
    # the Delver's Pick is a pickaxe (enchanting, the dig motion, the strike)
    write(os.path.join(t, "minecraft/tags/item/pickaxes.json"), {"values": ["awaken:waking_pick"]})


def worldgen():
    w = os.path.join(DATA, "worldgen")
    write(os.path.join(w, "feature/delve/lodes.json"), {"type": "awaken:lodes"})
    write(os.path.join(w, "placed_feature/delve/lodes.json"), {"feature": "awaken:delve/lodes", "placement": []})
    # Deepglass veins below y 0 (W5 adds the seeps): small, open to the caves they cross
    write(os.path.join(w, "feature/delve/deepglass.json"), {"type": "minecraft:ore", "discard_chance_on_air_exposure": 0.0, "size": 5,
          "targets": [{"state": "awaken:deepglass",
                       "target": {"predicate_type": "minecraft:tag_match", "tag": "minecraft:deepslate_ore_replaceables"}}]})
    write(os.path.join(w, "placed_feature/delve/deepglass.json"), {"feature": "awaken:delve/deepglass", "placement": [
        {"type": "minecraft:count", "count": 3}, {"type": "minecraft:in_square"},
        {"type": "minecraft:height_range", "height": {"type": "minecraft:uniform", "min_inclusive": {"above_bottom": 4}, "max_inclusive": {"absolute": 0}}},
        {"type": "minecraft:biome"}]})
    write(os.path.join(DATA, "neoforge/biome_modifier/delve.json"), {"type": "neoforge:add_features", "biomes": "#minecraft:is_overworld",
          "features": ["awaken:delve/lodes", "awaken:delve/deepglass"], "step": "underground_ores"})


def fallen_star():
    """The fallen star's core: raw starmetal, cut out of every meteor (S-rank's metal: you chase stars across the night)."""
    path = os.path.join(DATA, "loot_table/blocks/anomaly_fallen_star.json")
    d = json.load(open(path))
    d["pools"] = [p for p in d["pools"] if not any(e.get("name") == "awaken:raw_starmetal" for e in p.get("entries", []))]
    d["pools"].append({"rolls": 1, "entries": [{"type": "minecraft:item", "name": "awaken:raw_starmetal", "modifier": {
        "type": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": 1, "max": 3}}}]})
    write(path, d)


def content():
    lang = {}
    # Deepglass
    glowing_cube("deepglass")
    write(os.path.join(ASSETS, "blockstates/deepglass.json"), {"variants": {"": {"model": "awaken:block/deepglass"}}})
    item_block("deepglass")
    loot("deepglass", [{"rolls": 1, "entries": [{"type": "minecraft:alternatives", "children": [
        {"type": "minecraft:item", "name": "awaken:deepglass", "condition": SILK},
        ore_drop("awaken:deepglass_shard", 1, 2)]}]}])
    lang["block.awaken.deepglass"] = "Deepglass"
    # the hearts
    for o in ORES:
        name = o + "_lode_heart"
        heart_models(o)
        item_block(name)
        item, lo, hi = HEART_DROP[o]
        # the lump, and the heart itself (it builds the Ore Shed, SPEC §43.6)
        loot(name, [{"rolls": 1, "entries": [ore_drop(item, lo, hi)]}, {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "awaken:" + name}]}])
        lang["block.awaken." + name] = ORE_TITLE[o] + " Lode Heart"
    trace_models()
    lang["block.awaken.lode_trace"] = "Vein in the Rock"
    # piton and rope
    piton_models()
    rope_model()
    item_generated("piton")
    loot("piton", [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "awaken:piton"}], "condition": {"type": "minecraft:survives_explosion"}},
                   {"rolls": 1, "entries": [{"type": "minecraft:item", "name": "awaken:runner_rope"}],
                    "condition": {"type": "minecraft:match_block", "blocks": "awaken:piton", "state": {"roped": "true"}}}])
    lang["block.awaken.piton"] = "Runner's Piton"
    lang["block.awaken.runner_line"] = "Runner's Rope"
    # items
    for n in ("deepglass_shard", "raw_starmetal", "starmetal_ingot", "bell_bronze_ingot", "runner_rope", "miners_lamp"):
        item_generated(n)
    item_handheld("tuning_fork")
    item_handheld("waking_pick")
    # the pick's look by its verse: PickVerses sets custom_model_data's first float to the verse
    entries = []
    for v in range(len(VERSE_LOOKS)):
        name = "waking_pick" if v == 0 else f"waking_pick_{v}"
        if v:
            write(os.path.join(ASSETS, "models/item", name + ".json"), {"parent": "minecraft:item/handheld", "textures": {"layer0": "awaken:item/" + name}})
        entries.append({"threshold": v - 0.5 if v else 0.0, "model": {"type": "minecraft:model", "model": "awaken:item/" + name}})
    write(os.path.join(ASSETS, "items", "waking_pick.json"), {"model": {"type": "minecraft:range_dispatch", "property": "minecraft:custom_model_data",
          "index": 0, "fallback": {"type": "minecraft:model", "model": "awaken:item/waking_pick"}, "entries": entries}})
    pick_stone_model()
    lang["item.awaken.waking_pick"] = "Delver's Pick"
    lang["block.awaken.waking_pick_stone"] = "The Delver's Pick, in the Stone"
    # the Delver lamps (SPEC §34.6): broken, a lamp leaves its iron
    lamp_models()
    lang["block.awaken.delver_lamp"] = "Delver Lamp"
    loot("delver_lamp", [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": "minecraft:iron_nugget",
                          "functions": [{"function": "minecraft:set_count", "count": {"type": "minecraft:uniform", "min": 2, "max": 4}}]}],
                          "conditions": [{"condition": "minecraft:survives_explosion"}]}])
    lang.update({"item.awaken.deepglass_shard": "Deepglass Shard", "item.awaken.raw_starmetal": "Raw Starmetal",
                 "item.awaken.starmetal_ingot": "Starmetal Ingot", "item.awaken.bell_bronze_ingot": "Bell Bronze Ingot",
                 "item.awaken.tuning_fork": "Tuning Fork", "item.awaken.runner_rope": "Runner's Rope", "item.awaken.miners_lamp": "Miner's Lamp"})
    # the lamp as worn
    write(os.path.join(ASSETS, "equipment/miners_lamp.json"), {"layers": {"humanoid": [{"texture": "awaken:miners_lamp"}]}})
    # particles
    for name, fn in PARTICLES.items():
        write(os.path.join(ASSETS, "particles", name + ".json"), {"textures": [f"awaken:{name}_{i}" for i in range(len(fn()))]})
    # dust in your light: the mote's own frames, lit by the world (SPEC §34.5)
    write(os.path.join(ASSETS, "particles", "delve_light_mote.json"), {"textures": [f"awaken:delve_mote_{i}" for i in range(len(mote_frames()))]})
    recipes()
    tags()
    worldgen()
    fallen_star()
    lang_path = os.path.join(MERGE, "assets/awaken/lang/en_us.json")
    cur = json.load(open(lang_path)) if os.path.exists(lang_path) else {}
    cur.update(lang)
    write(lang_path, dict(sorted(cur.items())))
    print("delve content:", len(lang), "names")


def preview(dest):
    from PIL import Image

    class Grab(P.Out):
        def __init__(self):
            self.items = []
            self.written = []

        def _save(self, rel, c, frametime=None):
            self.items.append((rel, c[0] if isinstance(c, list) else c))

    g = Grab()
    build(g)
    scale = 8
    cols = 8
    w = cols * (16 * scale + 8)
    rows = (len(g.items) + cols - 1) // cols
    sheet = Image.new("RGBA", (w, rows * (16 * scale + 8)), (40, 40, 46, 255))
    for i, (rel, c) in enumerate(g.items):
        img = c.image()
        f = max(1, (16 * scale) // max(img.width, img.height))
        img = img.resize((img.width * f, img.height * f), Image.NEAREST)
        sheet.alpha_composite(img, ((i % cols) * (16 * scale + 8) + 4, (i // cols) * (16 * scale + 8) + 4))
    os.makedirs(dest, exist_ok=True)
    out = os.path.join(dest, "delve_sheet.png")
    sheet.save(out)
    print(out)


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else ""
    if cmd == "content":
        content()
    elif cmd == "preview":
        preview(sys.argv[2] if len(sys.argv) > 2 else ".")
    else:
        raise SystemExit(__doc__)
