"""Human-scale props that give the island its size: a jetty, a moored rowboat, driftwood."""
import math

import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree

import common as C
import noise as N
import terrain as T
from common import hex_lin as H
from nodes import new_material
from plants import merge
from tree import Branch, tube_mesh, bark_material


def box(cx, cy, cz, sx, sy, sz, yaw=0.0):
    v = np.array([[-1, -1, -1], [1, -1, -1], [1, 1, -1], [-1, 1, -1],
                  [-1, -1, 1], [1, -1, 1], [1, 1, 1], [-1, 1, 1]], dtype=float) * 0.5 * np.array([sx, sy, sz])
    c, s = math.cos(yaw), math.sin(yaw)
    R = np.array([[c, -s, 0], [s, c, 0], [0, 0, 1]])
    v = v @ R.T + np.array([cx, cy, cz])
    f = np.array([[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [1, 2, 6, 5], [2, 3, 7, 6], [3, 0, 4, 7]])
    return v, f


def cyl(p0, p1, r, sides=8):
    p0, p1 = np.array(p0, float), np.array(p1, float)
    d = p1 - p0
    L = np.linalg.norm(d)
    d /= L
    ref = np.array([0, 0, 1.0]) if abs(d[2]) < 0.9 else np.array([1.0, 0, 0])
    a = np.cross(d, ref)
    a /= np.linalg.norm(a)
    b = np.cross(d, a)
    ang = np.linspace(0, 2 * np.pi, sides, endpoint=False)
    ring = r * (np.cos(ang)[:, None] * a + np.sin(ang)[:, None] * b)
    v = np.concatenate([p0 + ring, p1 + ring])
    f = [(i, (i + 1) % sides, sides + (i + 1) % sides, sides + i) for i in range(sides)]
    f = np.array(f)
    return v, f


def wood_material(name="M_Wood", base="#8a7760", dark="#4f4436", light="#a9987e"):
    mat, g = new_material(name)
    pos = g.coord("Object")
    grain = g.wave(g.vm("MULTIPLY", pos, (0.6, 14.0, 14.0)), scale=1.2, distort=6, detail=3, direction="X")
    n = g.noise(pos, scale=4.0, detail=5)
    col = g.ramp(g.add(g.mul(grain, 0.5), g.mul(n, 0.5)), [(0.25, H(dark)), (0.55, H(base)), (0.8, H(light))])
    _, _, z = g.xyz(pos)
    wet = g.maprange(z, 0.12, -0.05, 0, 1)
    col = g.mix(g.mul(wet, 0.6), col, H("#3c4a30"))
    nb = g.bump(grain, strength=0.35, distance=0.01)
    g.output(surface=g.principled(color=col, rough=0.8, normal=nb))
    return mat


def paint_material():
    mat, g = new_material("M_BoatPaint")
    pos = g.coord("Object")
    _, _, z = g.xyz(pos)
    stripe = g.maprange(z, 0.25, 0.27, 0, 1)
    band = g.mul(stripe, g.maprange(z, 0.33, 0.31, 0, 1))
    col = g.mix(g.maprange(z, 0.05, 0.08, 0, 1), H("#7c3b2c"), H("#e6e1d3"))
    col = g.mix(band, col, H("#2f6f86"))
    worn = g.maprange(g.noise(pos, scale=9, detail=6), 0.6, 0.7, 0, 1)
    col = g.mix(g.mul(worn, 0.7), col, H("#8a7760"))
    g.output(surface=g.principled(color=col, rough=0.6))
    return mat


def ground(bvh, x, y):
    hit = bvh.ray_cast(Vector((x, y, 30.0)), Vector((0, 0, -1)))
    return hit[0].z if hit[0] is not None else 0.0


def jetty(bvh, start=(1.15, 0.95), end=(4.0, 0.25), deck=0.42, width=0.95):
    s, e = np.array(start), np.array(end)
    d = e - s
    L = np.linalg.norm(d)
    u = d / L
    nrm = np.array([-u[1], u[0]])
    yaw = math.atan2(u[1], u[0])
    parts = []
    # planks across the walkway
    n = int(L / 0.15)
    rng = np.random.default_rng(4)
    for i in range(n):
        c = s + u * (i + 0.5) * 0.15
        if rng.random() < 0.04:
            continue  # a missing plank
        parts.append(box(c[0], c[1], deck + rng.normal(0, 0.006), 0.13, width * rng.uniform(0.96, 1.02), 0.035,
                         yaw + rng.normal(0, 0.02)))
    # stringers
    for side in (-0.36, 0.36):
        c0 = s + nrm * side * width
        cm = c0 + u * L / 2
        parts.append(box(cm[0], cm[1], deck - 0.07, L, 0.07, 0.1, yaw))
    # posts down to the ground
    for i in range(int(L / 0.9) + 1):
        c = s + u * min(i * 0.9 + 0.2, L - 0.1)
        for side in (-0.42, 0.42):
            p = c + nrm * side * width
            zb = ground(bvh, p[0], p[1]) - 0.15
            parts.append(cyl((p[0], p[1], zb), (p[0], p[1], deck + (0.25 if i == int(L / 0.9) else -0.02)),
                             0.055, 8))
    # cross bracing under the deck
    for i in range(int(L / 0.9) + 1):
        c = s + u * min(i * 0.9 + 0.2, L - 0.1)
        a = c + nrm * -0.42 * width
        b = c + nrm * 0.42 * width
        parts.append(cyl((a[0], a[1], deck - 0.12), (b[0], b[1], -0.5), 0.025, 6))
    vs, fs, off = [], [], 0
    sizes = []
    for v, f in parts:
        vs.append(v)
        fs.append(f + off)
        off += len(v)
    return np.concatenate(vs), np.concatenate(fs)


def hull(L=2.5, B=0.92, D=0.42, n=24, m=10, t=0.03):
    """Rowboat hull as a closed shell (outer, inner, gunwale)."""
    xs = np.linspace(-L / 2, L / 2, n)
    outer, inner = [], []
    for x in xs:
        k = 2 * x / L
        half = B / 2 * max(1 - abs(k) ** 2.2, 0.0) ** 0.55
        if x < 0:  # flatter transom stern
            half = B / 2 * max(1 - abs(k) ** 4, 0.0) ** 0.45 * 0.92 + 0.08 * (1 - abs(k))
        sheer = D + 0.09 * k ** 2
        keel = 0.06 * k ** 2 * (1 if x > 0 else 0.3)
        ring_o, ring_i = [], []
        for j in range(m):
            a = math.pi * j / (m - 1)  # 0..pi from port gunwale to starboard gunwale
            yy = -math.cos(a) * half
            zz = keel + (sheer - keel) * (1 - math.sin(a) ** 0.6)
            ring_o.append((x, yy, zz))
            ring_i.append((x, yy * (1 - t / max(half, 0.05)), zz + t))
        outer.append(ring_o)
        inner.append(ring_i)
    O = np.array(outer).reshape(-1, 3)
    I = np.array(inner).reshape(-1, 3)
    v = np.concatenate([O, I])
    off = len(O)
    f = []
    for i in range(n - 1):
        for j in range(m - 1):
            a, b, c, d = i * m + j, (i + 1) * m + j, (i + 1) * m + j + 1, i * m + j + 1
            f.append((a, b, c, d))
            f.append((off + a, off + d, off + c, off + b))
    for i in range(n - 1):
        for j in (0, m - 1):
            a, b = i * m + j, (i + 1) * m + j
            if j == 0:
                f.append((a, off + a, off + b, b))
            else:
                f.append((a, b, off + b, off + a))
    return v, np.array(f)


def boat(pos=(3.25, -0.45), yaw=math.radians(-12)):
    hv, hf = hull()
    parts_wood = []
    for x in (-0.55, 0.15, 0.75):
        parts_wood.append(box(x, 0, 0.27, 0.2, 0.78 - abs(x) * 0.35, 0.03))
    parts_wood.append(box(-1.12, 0, 0.27, 0.06, 0.55, 0.3))   # transom board
    # oars resting across the seats
    for side in (-1, 1):
        ov, of = cyl((-0.9, side * 0.18, 0.31), (1.05, side * 0.12, 0.33), 0.022, 6)
        parts_wood.append((ov, of))
        parts_wood.append(box(1.0, side * 0.12, 0.33, 0.35, 0.09, 0.012))
    wv, wf = merge(parts_wood)
    return (hv, hf), (wv, wf), (pos[0], pos[1], -0.16), yaw


def driftwood(bvh, rng):
    bs = []
    for (x, y, a, L) in ((1.55, -0.15, 0.6, 1.4), (0.95, 1.95, -0.9, 0.9)):
        z = ground(bvh, x, y) + 0.06
        d = np.array([math.cos(a), math.sin(a), 0.02])
        pts = np.array([np.array([x, y, z]) + d * t * L + np.array([0, 0, 0.03 * math.sin(t * 6)])
                        for t in np.linspace(0, 1, 9)])
        bs.append(Branch(pts, np.linspace(0.07, 0.035, 9), 2))
        mid = pts[4]
        bp = np.array([mid + np.array([-d[1], d[0], 0.2]) * t * 0.4 for t in np.linspace(0, 1, 4)])
        bs.append(Branch(bp, np.linspace(0.03, 0.012, 4), 3))
    return tube_mesh(bs)


def build(coll):
    terr = bpy.data.objects.get("Island_Block")
    bvh = BVHTree.FromObject(terr, bpy.context.evaluated_depsgraph_get())
    rng = np.random.default_rng(12)
    jv, jf = jetty(bvh)
    jo = C.mesh_object("Jetty", jv, jf, coll=coll, smooth=False)
    jo.data.materials.append(wood_material())
    (hv, hf), (wv, wf), loc, yaw = boat()
    ho = C.mesh_object("Boat_Hull", hv, hf, coll=coll, smooth=True)
    ho.location = loc
    ho.rotation_euler = (0.03, 0.0, yaw)
    ho.data.materials.append(paint_material())
    wo = C.mesh_object("Boat_Wood", wv, wf, coll=coll, smooth=False)
    wo.parent = ho
    wo.data.materials.append(wood_material("M_BoatWood", "#9a7b55", "#5d4630", "#b89a70"))
    dv, df = driftwood(bvh, rng)
    do = C.mesh_object("Driftwood", dv, df, coll=coll)
    do.data.materials.append(wood_material("M_Drift", "#9d968a", "#6b655c", "#c4bdb0"))
    # mooring rope: a sagging curve from the jetty end post to the bow
    p0 = np.array([3.62, -0.12, 0.62])
    p1 = np.array([3.25 + 1.2 * math.cos(-0.21), -0.45 + 1.2 * math.sin(-0.21), 0.3])
    pts = np.array([p0 + (p1 - p0) * t - np.array([0, 0, 0.18 * math.sin(math.pi * t)]) for t in np.linspace(0, 1, 12)])
    rv, rf = tube_mesh([Branch(pts, np.full(12, 0.012), 4)])
    ro = C.mesh_object("Rope", rv, rf, coll=coll)
    ro.data.materials.append(wood_material("M_Rope", "#b59c6c", "#7d6845", "#d2bd8e"))
    return {"jetty_tris": int(len(jf) * 2), "boat_tris": int((len(hf) + len(wf)) * 2)}
