"""The island block: seabed, tiered limestone island, sandy cove, sea stack, cut faces."""
import math

import bpy
import numpy as np

import common as C
import noise as N

HALF = 4.5          # block spans [-HALF, HALF] in x and y
BOTTOM = -3.0      # underside of the block
SEA = 0.0           # still-water level
ISLAND_C = np.array([-1.05, 1.1])
STACK_C = np.array([2.35, -2.45])
BEACH_DIR = math.radians(-8.0)   # beach faces +x (screen right, toward the camera)


def seabed(x, y):
    return (-2.42 + 0.16 * N.fbm2(x * 0.21 + 4.0, y * 0.21 - 3.0, 4, seed=11)
            + 0.04 * N.fbm2(x * 1.3, y * 1.3, 3, seed=12))


def island_m(x, y):
    """Signed island coordinate: 1 at the summit, 0 at the shoreline, negative offshore."""
    wx = x + 0.75 * N.fbm2(x * 0.17 + 3.1, y * 0.17 - 1.7, 4, seed=1)
    wy = y + 0.75 * N.fbm2(x * 0.17 - 5.2, y * 0.17 + 2.3, 4, seed=2)
    dx, dy = wx - ISLAND_C[0], wy - ISLAND_C[1]
    r = np.sqrt(dx * dx + dy * dy)
    th = np.arctan2(dy, dx)
    R = (3.05 + 0.55 * N.perlin2(np.cos(th) * 1.1 + 10, np.sin(th) * 1.1 + 10, seed=3)
         + 0.22 * N.perlin2(np.cos(th) * 3.0 + 4, np.sin(th) * 3.0, seed=4))
    # pull the island's back toward the rear edges so it reads as one big mass
    return 1.0 - r / R, th


def beach_weight(x, y, m, th):
    ang = np.cos(th - BEACH_DIR)
    aw = N.smoothstep(math.cos(math.radians(50)), math.cos(math.radians(18)), ang)
    aw *= 1.0 - N.smoothstep(0.25, 0.31, m)
    return aw


def stack_s(x, y):
    wx = x + 0.12 * N.fbm2(x * 0.8, y * 0.8, 3, seed=21)
    wy = y + 0.12 * N.fbm2(x * 0.8 + 9, y * 0.8, 3, seed=22)
    a = 0.32
    u = np.cos(a) * (wx - STACK_C[0]) + np.sin(a) * (wy - STACK_C[1])
    v = -np.sin(a) * (wx - STACK_C[0]) + np.cos(a) * (wy - STACK_C[1])
    d = np.maximum(np.abs(u) / 0.85, np.abs(v) / 0.62)
    return 1.0 - d


def height(x, y, return_masks=False):
    sb = seabed(x, y)
    m, th = island_m(x, y)

    # quarried limestone: running-bond blocks with random heights and joint grooves
    e1, r1, bcx, bcy = N.blocks2(x, y, 1.55, 1.05, 0.32, seed=5, warp=0.05, centers=True)
    e2, r2 = N.blocks2(x, y, 0.72, 0.48, 0.32 + 1.5708, seed=6, warp=0.04)
    landish = N.smoothstep(0.0, 0.04, m)

    # underwater rock skirt up to just below the waterline
    skirt_n = 0.05 * N.fbm2(x * 0.9, y * 0.9, 3, seed=7)
    h = sb + (-0.30 - sb) * N.smoothstep(-0.22, -0.02, m + skirt_n)

    m_c, _ = island_m(bcx, bcy)
    m_t = 0.3 * m + 0.7 * m_c + (r1 - 0.5) * 0.07
    tiers = [(0.0, 1.15), (0.2, 1.45), (0.45, 1.55), (0.71, 1.1)]
    for i, (t, dh) in enumerate(tiers):
        tn = t + 0.035 * N.fbm2(x * 0.6 + i * 7.3, y * 0.6 - i * 3.1, 3, seed=30 + i)
        mm = m if i == 0 else m_t
        h = h + dh * N.smoothstep(tn - 0.01, tn + 0.01, mm)
    h = h + landish * ((r1 - 0.5) * 0.85 + (r2 - 0.5) * 0.22)
    groove = (1.0 - N.smoothstep(0.0, 0.05, e1)) * 0.38 + (1.0 - N.smoothstep(0.0, 0.035, e2)) * 0.12
    h = h - groove * N.smoothstep(0.02, 0.07, m)

    # sandy cove sloping into the water on the side facing the camera
    bw = beach_weight(x, y, m, th)
    hb = sb + (0.55 - sb) * N.smoothstep(-0.6, 0.27, m) + 0.03 * N.fbm2(x * 1.7, y * 1.7, 2, seed=8)
    h = h * (1 - bw) + hb * bw

    # a sea stack standing in the open water
    s = stack_s(x, y)
    se, sid = N.blocks2(x, y, 0.75, 0.55, 0.32, seed=9, warp=0.03)
    stack_top = 1.25 + (sid - 0.5) * 0.6 - (1.0 - N.smoothstep(0.0, 0.04, se)) * 0.2
    stack_skirt = sb + (-0.6 - sb) * N.smoothstep(-0.45, -0.05, s)
    hs = np.where(s > 0, stack_skirt + (stack_top - stack_skirt) * N.smoothstep(0.0, 0.03, s), stack_skirt)
    hs = np.maximum(hs, sb)
    h = np.maximum(h, hs)

    if return_masks:
        sand_bed = 1.0 - N.smoothstep(-0.34, -0.20, m)
        sand_bed *= 1.0 - N.smoothstep(-0.40, -0.25, s)
        sand = np.maximum(bw * (1.0 - N.smoothstep(-0.35, -0.1, s)), sand_bed)
        return h, dict(m=m, sand=sand, beach=bw, stack=s)
    return h


def _solid_from_heightfield(res=0.02):
    n = int(round(2 * HALF / res)) + 1
    xs = np.linspace(-HALF, HALF, n)
    X, Y = np.meshgrid(xs, xs, indexing="xy")
    Z = height(X, Y)
    top = np.stack([X.ravel(), Y.ravel(), Z.ravel()], axis=1)
    idx = np.arange(n * n).reshape(n, n)
    quads = np.stack([idx[:-1, :-1], idx[:-1, 1:], idx[1:, 1:], idx[1:, :-1]], axis=-1).reshape(-1, 4)
    # boundary ring, counter-clockwise seen from above
    ring = np.concatenate([idx[0, :], idx[1:, -1], idx[-1, -2::-1], idx[-2:0:-1, 0]])
    bot = top[ring].copy()
    bot[:, 2] = BOTTOM
    base = len(top)
    bidx = base + np.arange(len(ring))
    side = np.stack([ring, bidx, np.roll(bidx, -1), np.roll(ring, -1)], axis=1)
    verts = np.concatenate([top, bot])
    flat = np.concatenate([quads.ravel(), side.ravel(), bidx[::-1]])
    sizes = np.concatenate([np.full(len(quads), 4), np.full(len(side), 4), [len(bidx)]])
    return verts, flat, sizes


def build(coll, voxel=0.028):
    v, f, sizes = _solid_from_heightfield()
    ob = C.mesh_object("Island_Block", v, f, coll=coll, sizes=sizes, smooth=True)
    mod = ob.modifiers.new("remesh", "REMESH")
    mod.mode = "VOXEL"
    mod.voxel_size = voxel
    mod.adaptivity = 0.0
    C.bake_modifiers(ob)
    _displace(ob)
    return ob


def _displace(ob):
    me = ob.data
    verts, nrm = C.mesh_arrays(ob)
    x, y, z = verts[:, 0].astype(float), verts[:, 1].astype(float), verts[:, 2].astype(float)
    h, masks = height(x, y, return_masks=True)
    sand = masks["sand"]
    nz = nrm[:, 2]

    edge = np.maximum(np.abs(x), np.abs(y))
    keep_cut = N.smoothstep(HALF - 0.025, HALF - 0.22, edge) * N.smoothstep(BOTTOM + 0.02, BOTTOM + 0.2, z)
    steep = 1.0 - N.smoothstep(0.45, 0.85, np.abs(nz))
    rock = 1.0 - N.smoothstep(0.35, 0.75, sand)

    big = N.fbm3(x * 0.85, y * 0.85, z * 0.85, 4, seed=41)
    ridge = N.ridged3(x * 2.4, y * 2.4, z * 2.4, 3, seed=42)
    fine = N.fbm3(x * 4.0, y * 4.0, z * 4.0, 3, seed=44)

    # fractured bedding: uneven layers 0.5-1.2 m, split by sparse joints; each chunk is offset and tilted
    zz = z + 0.16 * N.fbm2(x * 0.45, y * 0.45, 2, seed=45)
    lf = zz / 0.78 + 0.32 * np.sin(zz * 2.3 + 1.0) + 0.12 * N.fbm2(x * 0.3 + 2, y * 0.3, 2, seed=47)
    layer = np.floor(lf)
    fz = lf - layer
    dz = np.minimum(fz, 1 - fz) * 0.78
    ej, rj = N.blocks2(x + layer * 0.53, y - layer * 0.31, 1.9, 1.9, 0.32 + 0.4 * np.sin(layer), seed=46, warp=0.12)
    ek, rk = N.blocks2(x - layer * 0.2, y + layer * 0.4, 0.7, 0.7, 1.1, seed=48, warp=0.08)
    rnd = np.mod(np.sin(rj * 91.3 + layer * 12.9) * 43758.5453, 1.0)
    rnd2 = np.mod(np.sin(rj * 17.1 + layer * 3.7) * 24634.6345, 1.0)
    chunk = (rnd - 0.5) * 0.12 + (rnd2 - 0.5) * 0.14 * (fz - 0.5)
    minor = (rk > 0.55) * (1 - N.smoothstep(0.0, 0.015, ek)) * 0.025
    groove = (1 - N.smoothstep(0.0, 0.05, dz)) * 0.045 + (1 - N.smoothstep(0.0, 0.04, ej)) * 0.05 + minor
    pits = np.clip(N.fbm3(x * 6, y * 6, z * 6, 2, seed=49) - 0.25, 0, 1) * 0.03

    d_cliff = 0.045 * big + chunk - groove - pits + 0.014 * (ridge - 0.5) + 0.01 * fine
    d_flat = 0.025 * big + 0.012 * fine
    d = rock * (steep * d_cliff + (1 - steep) * d_flat) + (1 - rock) * 0.008 * fine
    d *= keep_cut
    newv = verts + nrm * d[:, None].astype(np.float32)
    me.vertices.foreach_set("co", newv.ravel())
    me.update()

    # attributes the shaders read
    verts2, nrm2 = C.mesh_arrays(ob)
    for name, arr in (("sand", sand), ("cut", 1.0 - keep_cut)):
        a = me.attributes.new(name, "FLOAT", "POINT")
        a.data.foreach_set("value", arr.astype(np.float32))
    return ob
