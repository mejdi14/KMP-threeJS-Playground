"""A procedural broadleaf tree: recursive tapered branches plus clustered leaf meshes."""
import math

import bpy
import numpy as np
from mathutils import Vector
from mathutils.bvhtree import BVHTree

import common as C
import noise as N
from common import hex_lin as H
from nodes import new_material


# ---------------------------------------------------------------- leaf geometry
def leaf_mesh(length=1.0, width=0.46, fold=0.16):
    """Unit leaf in local space: base at origin, tip along +Y, face normal ~ +Z, folded on the midrib."""
    ys = [0.0, 0.22, 0.5, 0.78, 1.0]
    half = [0.0, 0.34, 0.5, 0.34, 0.0]
    v = []
    for y in ys:
        v.append((0.0, y * length, 0.0))
    side = []
    for i in (1, 2, 3):
        w = half[i] * width
        v.append((-w, ys[i] * length, fold * w))
        v.append((w, ys[i] * length, fold * w))
    v = np.array(v)
    c = [0, 1, 2, 3, 4]
    L = {1: 5, 2: 7, 3: 9}
    R = {1: 6, 2: 8, 3: 10}
    f = [(c[0], L[1], c[1]), (c[1], L[1], L[2]), (c[1], L[2], c[2]), (c[2], L[2], L[3]), (c[2], L[3], c[3]),
         (c[3], L[3], c[4]),
         (c[0], c[1], R[1]), (c[1], R[2], R[1]), (c[1], c[2], R[2]), (c[2], R[3], R[2]), (c[2], c[3], R[3]),
         (c[3], c[4], R[3])]
    return v, np.array(f)


def leaf_material(name="M_Leaf", dark="#2c4a1a", mid="#5a8428", light="#9db447", sss=0.25):
    mat, g = new_material(name)
    var = g.attr("leafvar")
    tone = g.attr("leaftone")
    col = g.ramp(var, [(0.0, H(dark)), (0.55, H(mid)), (1.0, H(light))])
    col = g.mix(g.mul(tone, 0.6), col, H("#b7a34a"))
    rough = g.add(0.45, g.mul(var, 0.2))
    bsdf = g.principled(color=col, rough=rough, spec=0.45)
    tr = g.shader("ShaderNodeBsdfTranslucent", Color=g.hsv(col, s=1.15, v=1.25))
    out = g.mix_shader(sss, bsdf, tr)
    g.output(surface=out)
    return mat


def bark_material():
    mat, g = new_material("M_Bark")
    pos = g.coord("Object")
    _, _, nz = g.xyz(g.geo("Normal"))
    v = g.vm("MULTIPLY", pos, (6.0, 6.0, 1.2))
    n = g.noise(v, scale=3.0, detail=6, rough=0.65)
    col = g.ramp(n, [(0.3, H("#2e2820")), (0.55, H("#5a4d3e")), (0.75, H("#7d7060"))])
    moss = g.mul(g.smooth(nz, 0.1, 0.7), g.smooth(g.noise(pos, scale=2.0, detail=3), 0.45, 0.6))
    col = g.mix(moss, col, H("#4f6a24"))
    nb = g.bump(n, strength=0.6, distance=0.02)
    g.output(surface=g.principled(color=col, rough=0.85, normal=nb))
    return mat


# ---------------------------------------------------------------- branch skeleton
class Branch:
    def __init__(self, pts, radii, depth):
        self.pts = pts
        self.radii = radii
        self.depth = depth


def grow(rng, start, direction, length, radius, depth, max_depth, out, up_bias):
    segs = max(3, int(length / 0.18))
    pts = [np.array(start, dtype=float)]
    d = np.array(direction, dtype=float)
    d /= np.linalg.norm(d)
    step = length / segs
    for i in range(segs):
        jitter = rng.normal(0, 0.16 if depth > 0 else 0.07, 3)
        d = d + jitter + np.array([0, 0, up_bias[depth]])
        d /= np.linalg.norm(d)
        pts.append(pts[-1] + d * step)
    pts = np.array(pts)
    t = np.linspace(0, 1, len(pts))
    radii = radius * (1.0 - 0.62 * t)
    out.append(Branch(pts, radii, depth))
    if depth >= max_depth:
        return
    n_child = [7, 6, 6, 5, 0][depth]
    start_t = [0.42, 0.25, 0.2, 0.15, 0][depth]
    for k in range(n_child):
        tt = start_t + (1 - start_t) * (k + rng.random() * 0.8) / n_child
        idx = min(int(tt * (len(pts) - 1)), len(pts) - 2)
        p = pts[idx]
        tang = pts[idx + 1] - pts[idx]
        tang /= np.linalg.norm(tang)
        # pick a perpendicular, rotate around the tangent by golden-angle phyllotaxis
        ref = np.array([0, 0, 1.0]) if abs(tang[2]) < 0.9 else np.array([1.0, 0, 0])
        p1 = np.cross(tang, ref)
        p1 /= np.linalg.norm(p1)
        p2 = np.cross(tang, p1)
        a = k * 2.39996 + rng.random() * 0.6
        perp = math.cos(a) * p1 + math.sin(a) * p2
        spread = math.radians(rng.uniform(30, 60))
        cd = math.cos(spread) * tang + math.sin(spread) * perp
        if depth == 0:
            # main limbs: fan out at a low elevation for an umbrella crown
            el = math.radians(rng.uniform(18, 38))
            hz = np.array([math.cos(a), math.sin(a), 0.0])
            cd = math.cos(el) * hz + math.sin(el) * np.array([0, 0, 1.0])
            tt = 0.7 + 0.3 * (k + rng.random() * 0.5) / n_child
            idx = min(int(tt * (len(pts) - 1)), len(pts) - 2)
            p = pts[idx]
        else:
            cd = cd / np.linalg.norm(cd)
            cd[2] *= 0.35 if depth == 1 else 0.6
            cd = cd + np.array([0, 0, -0.05 if depth >= 2 else 0.08])
        cl = (rng.uniform(2.2, 2.8) if depth == 0 else length * rng.uniform(0.55, 0.72) * (1.0 - 0.3 * tt))
        cr = radii[idx] * rng.uniform(0.5, 0.68)
        grow(rng, p, cd, cl, cr, depth + 1, max_depth, out, up_bias)


def tube_mesh(branches):
    verts, faces = [], []
    off = 0
    for b in branches:
        sides = [12, 9, 6, 5, 4][min(b.depth, 4)]
        pts, radii = b.pts, b.radii
        n = len(pts)
        tang = np.gradient(pts, axis=0)
        tang /= np.linalg.norm(tang, axis=1, keepdims=True)
        ref = np.array([0, 0, 1.0]) if abs(tang[0, 2]) < 0.9 else np.array([1.0, 0, 0])
        nrm = np.cross(tang[0], ref)
        nrm /= np.linalg.norm(nrm)
        ang = np.linspace(0, 2 * np.pi, sides, endpoint=False)
        for i in range(n):
            # parallel transport the normal
            nrm = nrm - np.dot(nrm, tang[i]) * tang[i]
            nrm /= np.linalg.norm(nrm)
            bn = np.cross(tang[i], nrm)
            r = radii[i]
            ring = pts[i] + r * (np.cos(ang)[:, None] * nrm + np.sin(ang)[:, None] * bn)
            verts.append(ring)
        for i in range(n - 1):
            for s in range(sides):
                a = off + i * sides + s
                b2 = off + i * sides + (s + 1) % sides
                faces.append((a, b2, b2 + sides, a + sides))
        # cap the tip
        off += n * sides
    return np.concatenate(verts), np.array(faces)


def trunk_flare(branches, base):
    """Widen the trunk base into roots that grip the rock."""
    tr = branches[0]
    t = np.linspace(0, 1, len(tr.pts))
    tr.radii = tr.radii * (1 + 0.9 * np.exp(-t * 14))
    tr.pts = tr.pts.copy()
    tr.pts[0] = tr.pts[0] - np.array([0, 0, 0.25])


def leaves_for(branches, rng, per_twig=(80, 110), size=(0.085, 0.13), cluster=0.3):
    base_v, base_f = leaf_mesh()
    P, U, S = [], [], []
    for b in branches:
        if b.depth < 2:
            continue
        pts = b.pts
        k = rng.integers(*per_twig) if b.depth >= 4 else (rng.integers(22, 34) if b.depth == 3 else rng.integers(12, 20))
        sel = rng.random(k) ** 0.6  # bias to the outer end
        idx = np.minimum((sel * (len(pts) - 1)).astype(int), len(pts) - 1)
        p = pts[idx] + rng.normal(0, cluster * 0.55, (k, 3)) * np.array([1, 1, 0.5])
        P.append(p)
        out = p - pts[0]
        out /= np.maximum(np.linalg.norm(out, axis=1, keepdims=True), 1e-6)
        up = 0.7 * np.array([0, 0, 1.0]) + 0.3 * out + rng.normal(0, 0.35, (k, 3))
        U.append(up)
        S.append(rng.uniform(*size, k))
    P = np.concatenate(P)
    U = np.concatenate(U)
    S = np.concatenate(S)
    R = C.frame_from_up(U, rng.uniform(0, 2 * np.pi, len(P)))
    v, f, inst = C.instance(base_v, base_f, R, P, S, tag="leaf")
    return v, f, inst, P


def ground_at(terrain_ob, x, y):
    bvh = BVHTree.FromObject(terrain_ob, bpy.context.evaluated_depsgraph_get())
    hit = bvh.ray_cast(Vector((x, y, 50.0)), Vector((0, 0, -1)))
    return hit[0].z if hit[0] is not None else 0.0


def build(coll, root=(-1.55, 1.75), seed=7, terrain_name="Island_Block"):
    rng = np.random.default_rng(seed)
    terr = bpy.data.objects.get(terrain_name)
    z0 = ground_at(terr, *root) if terr else 4.5
    base = np.array([root[0], root[1], z0])
    branches = []
    up_bias = [0.04, 0.02, 0.01, 0.0, -0.01]
    lean = np.array([0.25, -0.32, 1.0])
    grow(rng, base, lean, 3.3, 0.28, 0, 4, branches, up_bias)
    trunk_flare(branches, base)
    tv, tf = tube_mesh(branches)
    trunk = C.mesh_object("Tree_Wood", tv, tf, coll=coll)
    trunk.data.materials.append(bark_material())

    lv, lf, inst, P = leaves_for(branches, rng)
    n = len(P)
    var = rng.random(n)
    # leaves on the sunny top and outside are lighter
    centre = P.mean(axis=0)
    outward = np.linalg.norm(P[:, :2] - centre[:2], axis=1)
    tone = np.clip((P[:, 2] - centre[2]) / 2.0 + 0.5, 0, 1) * 0.5 + rng.random(n) * 0.2
    face_var = np.repeat(np.clip(var * 0.7 + tone * 0.4, 0, 1), 12)
    face_tone = np.repeat((rng.random(n) < 0.04).astype(float), 12)
    sway = np.clip((np.linalg.norm(lv - base, axis=1) - 1.5) / 4.0, 0, 1)
    leaves = C.mesh_object("Tree_Leaves", lv, lf, coll=coll,
                           face_attrs={"leafvar": face_var, "leaftone": face_tone},
                           point_attrs={"sway": sway})
    leaves.data.materials.append(leaf_material())
    return {"tree_branches": len(branches), "tree_leaves": int(n), "tree_tris": int(len(lf) + len(tf) * 2),
            "tree_base": [round(float(c), 2) for c in base]}
