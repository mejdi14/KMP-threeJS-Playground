"""Planting: grass tufts, ferns, shrubs, hanging ivy curtains, seabed pebbles and boulders."""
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
from tree import leaf_mesh, leaf_material


# ------------------------------------------------------------------ primitives
def blade(height, width, bend, segs=4):
    v, f = [], []
    for i in range(segs + 1):
        t = i / segs
        w = width * (1 - t) ** 0.8 if i < segs else 0.0
        y = bend * height * t * t
        z = height * t
        if i < segs:
            v.append((-w / 2, y, z))
            v.append((w / 2, y, z))
        else:
            v.append((0.0, y, z))
    for i in range(segs - 1):
        a = 2 * i
        f += [(a, a + 1, a + 3), (a, a + 3, a + 2)]
    a = 2 * (segs - 1)
    f.append((a, a + 1, a + 2))
    return np.array(v, dtype=float), np.array(f)


def merge(parts):
    vs, fs, off = [], [], 0
    for v, f in parts:
        vs.append(v)
        fs.append(f + off)
        off += len(v)
    return np.concatenate(vs), np.concatenate(fs)


def grass_clump(rng, n=11, h=(0.16, 0.38)):
    parts = []
    for _ in range(n):
        bv, bf = blade(rng.uniform(*h), rng.uniform(0.012, 0.022), rng.uniform(0.15, 0.6))
        yaw = rng.uniform(0, 2 * np.pi)
        tilt = rng.uniform(0.0, 0.5)
        R = C.rot_matrices(np.array([yaw]), np.array([0.0]), np.array([tilt]))[0]
        off = np.array([rng.normal(0, 0.03), rng.normal(0, 0.03), 0])
        parts.append((bv @ R.T + off, bf))
    return merge(parts)


def fern_frond(rng, length):
    """A frond: arched rachis with pairs of tapering leaflets."""
    lv, lf = leaf_mesh(width=0.32, fold=0.25)
    parts = []
    n = 16
    arch = rng.uniform(0.25, 0.45)
    for i in range(1, n):
        t = i / n
        y = length * t
        z = length * (arch * 2 * t - arch * 1.6 * t * t)
        size = length * 0.24 * math.sin(math.pi * (0.15 + 0.85 * t)) * (1.05 - t * 0.5)
        if size < 0.01:
            continue
        for side in (-1, 1):
            yaw = side * math.radians(70 + 15 * t)
            R = C.rot_matrices(np.array([yaw]), np.array([0.0]), np.array([0.25]))[0]
            parts.append(((lv * size) @ R.T + np.array([0, y, z]), lf))
    # rachis as a thin blade
    bv, bf = blade(length, 0.008, 0.0, segs=6)
    bvp = bv.copy()
    t = bvp[:, 2] / length
    bvp[:, 1] = length * t
    bvp[:, 2] = length * (arch * 2 * t - arch * 1.6 * t * t)
    parts.append((bvp, bf))
    return merge(parts)


def fern_clump(rng):
    parts = []
    k = rng.integers(6, 10)
    for j in range(k):
        L = rng.uniform(0.35, 0.65)
        fv, ff = fern_frond(rng, L)
        yaw = j / k * 2 * np.pi + rng.uniform(-0.3, 0.3)
        pitch = rng.uniform(-0.25, 0.15)
        R = C.rot_matrices(np.array([yaw]), np.array([0.0]), np.array([pitch]))[0]
        parts.append((fv @ R.T, ff))
    return merge(parts)


def rock_mesh(rng, subdiv=2):
    """Rounded pebble: icosphere with low-frequency noise, flattened."""
    t = (1 + 5 ** 0.5) / 2
    v = np.array([(-1, t, 0), (1, t, 0), (-1, -t, 0), (1, -t, 0), (0, -1, t), (0, 1, t), (0, -1, -t),
                  (0, 1, -t), (t, 0, -1), (t, 0, 1), (-t, 0, -1), (-t, 0, 1)], dtype=float)
    f = [(0, 11, 5), (0, 5, 1), (0, 1, 7), (0, 7, 10), (0, 10, 11), (1, 5, 9), (5, 11, 4), (11, 10, 2),
         (10, 7, 6), (7, 1, 8), (3, 9, 4), (3, 4, 2), (3, 2, 6), (3, 6, 8), (3, 8, 9), (4, 9, 5), (2, 4, 11),
         (6, 2, 10), (8, 6, 7), (9, 8, 1)]
    v = list(map(tuple, v / np.linalg.norm(v, axis=1, keepdims=True)))
    for _ in range(subdiv):
        cache, nf = {}, []

        def mid(a, b):
            key = (min(a, b), max(a, b))
            if key not in cache:
                p = (np.array(v[a]) + np.array(v[b])) / 2
                v.append(tuple(p / np.linalg.norm(p)))
                cache[key] = len(v) - 1
            return cache[key]
        for a, b, c in f:
            ab, bc, ca = mid(a, b), mid(b, c), mid(c, a)
            nf += [(a, ab, ca), (b, bc, ab), (c, ca, bc), (ab, bc, ca)]
        f = nf
    v = np.array(v)
    s = rng.integers(0, 10000)
    d = 1 + 0.22 * N.perlin3(v[:, 0] * 1.3 + s, v[:, 1] * 1.3, v[:, 2] * 1.3, seed=int(s) % 97)
    v = v * d[:, None] * np.array([1.0, rng.uniform(0.6, 0.95), rng.uniform(0.45, 0.7)])
    v[:, 2] -= v[:, 2].min() * 0.35
    return v, np.array(f)


# ------------------------------------------------------------------ materials
def grass_material():
    mat, g = new_material("M_Grass")
    var = g.attr("leafvar")
    h = g.attr("bladeh")
    col = g.ramp(var, [(0.0, H("#3b5a1d")), (0.5, H("#6f9330")), (1.0, H("#a9b54d"))])
    col = g.mix(g.mul(g.sub(1.0, h), 0.5), col, H("#2a3b15"))
    bsdf = g.principled(color=col, rough=0.55, spec=0.4)
    tr = g.shader("ShaderNodeBsdfTranslucent", Color=g.hsv(col, v=1.2))
    g.output(surface=g.mix_shader(0.25, bsdf, tr))
    return mat


def pebble_material():
    mat, g = new_material("M_Pebble")
    pos = g.coord("Object")
    var = g.attr("leafvar")
    n = g.noise(pos, scale=18, detail=4)
    col = g.ramp(var, [(0.0, H("#6f7d6a")), (0.4, H("#9aa48c")), (0.7, H("#bfb79c")), (1.0, H("#85917a"))])
    col = g.mix(g.maprange(n, 0.4, 0.7, 0, 0.3), col, H("#4c5646"))
    import materials as M
    t = M.time_value(g)
    gp = g.coord("Object")
    _, _, nz = g.xyz(g.geo("Normal"))
    _, _, z = g.xyz(gp)
    k = g.add(1.0, g.mul(M.caustics(g, gp, t, nz, z), 1.3))
    col = g.mix(1.0, col, g.combine(k, k, k), blend="MULTIPLY", clamp=False)
    g.output(surface=g.principled(color=col, rough=0.6, normal=g.bump(n, strength=0.2, distance=0.01)))
    return mat


# ------------------------------------------------------------------ placement
def tri_data(ob):
    v, _ = C.mesh_arrays(ob)
    tris = C.triangles(ob)
    sand = np.empty(len(ob.data.vertices), dtype=np.float32)
    ob.data.attributes["sand"].data.foreach_get("value", sand)
    a, b, c = v[tris[:, 0]], v[tris[:, 1]], v[tris[:, 2]]
    cen = (a + b + c) / 3
    cr = np.cross(b - a, c - a)
    nrm = cr / np.maximum(np.linalg.norm(cr, axis=1, keepdims=True), 1e-12)
    sd = sand[tris].mean(axis=1)
    return v, tris, cen, nrm, sd


def inside(cen, margin=0.12):
    return (np.abs(cen[:, 0]) < T.HALF - margin) & (np.abs(cen[:, 1]) < T.HALF - margin)


def scatter(base_list, rng, pts, nrms, scale, align=0.3, tag=None):
    """Instance a random choice of base meshes at pts. Returns merged v, f, per-face instance id."""
    choice = rng.integers(0, len(base_list), len(pts))
    vs, fs, ids, off = [], [], [], 0
    gid = 0
    for k, (bv, bf) in enumerate(base_list):
        sel = np.where(choice == k)[0]
        if len(sel) == 0:
            continue
        up = (1 - align) * np.array([0, 0, 1.0]) + align * nrms[sel]
        R = C.frame_from_up(up, rng.uniform(0, 2 * np.pi, len(sel)))
        v, f, inst = C.instance(bv, bf, R, pts[sel], scale[sel], tag=None if tag is None else f"{tag}:{k}")
        vs.append(v)
        fs.append(f + off)
        ids.append(sel[inst])
        off += len(v)
        gid += len(sel)
    return np.concatenate(vs), np.concatenate(fs), np.concatenate(ids), len(pts)


def leaf_ball(rng, n, radius, flat=0.7):
    lv, lf = leaf_mesh()
    d = rng.normal(0, 1, (n, 3))
    d /= np.linalg.norm(d, axis=1, keepdims=True)
    r = radius * rng.random(n) ** 0.3
    P = d * r[:, None] * np.array([1, 1, flat])
    P[:, 2] = np.abs(P[:, 2]) * 1.1
    up = 0.5 * d + 0.5 * np.array([0, 0, 1.0]) + rng.normal(0, 0.3, (n, 3))
    R = C.frame_from_up(up, rng.uniform(0, 2 * np.pi, n))
    v, f, inst = C.instance(lv, lf, R, P, rng.uniform(0.07, 0.11, n))
    return v, f


def build(coll, terrain, seed=3):
    rng = np.random.default_rng(seed)
    v, tris, cen, nrm, sd = tri_data(terrain)
    nz = nrm[:, 2]
    z = cen[:, 2]
    area = 0.5 * np.linalg.norm(np.cross(v[tris[:, 1]] - v[tris[:, 0]], v[tris[:, 2]] - v[tris[:, 0]]), axis=1)
    ok = inside(cen)
    report = {}
    patch = N.fbm2(cen[:, 0] * 0.9, cen[:, 1] * 0.9, 4, seed=77)

    # ---- grass on the turf tops
    w = ok * (nz > 0.8) * (z > 0.55) * (sd < 0.3) * np.clip(patch * 3 + 0.65, 0, 1)
    pts, nn = C.sample_surface(v, tris, 6000, rng, weight=w)
    clumps = [grass_clump(rng) for _ in range(8)]
    gv, gf, gid, n = scatter(clumps, rng, pts, nn, rng.uniform(0.6, 1.3, len(pts)), align=0.6, tag="grass")
    face_var = rng.random(n)[gid]
    # blade height attribute per point (for darkening the base)
    gob = C.mesh_object("Grass", gv, gf, coll=coll, face_attrs={"leafvar": face_var})
    _store_local_height(gob, gv, pts, gid, gf, rng)
    set_sway(gob, gv, gf, gid, pts, 0.35)
    gob.data.materials.append(grass_material())
    report["grass_clumps"] = n

    # ---- ferns on ledges, preferring cliff edges and shade
    w = ok * (nz > 0.7) * (z > 0.45) * (sd < 0.3) * np.clip(-patch * 2 + 0.7, 0.05, 1)
    pts, nn = C.sample_surface(v, tris, 340, rng, weight=w)
    ferns = [fern_clump(rng) for _ in range(6)]
    fv, ff, fid, n = scatter(ferns, rng, pts, nn, rng.uniform(0.75, 1.35, len(pts)), align=0.4, tag="fern")
    fob = C.mesh_object("Ferns", fv, ff, coll=coll, face_attrs={"leafvar": rng.random(n)[fid],
                                                                 "leaftone": np.zeros(len(ff))})
    set_sway(fob, fv, ff, fid, pts, 0.6)
    fob.data.materials.append(leaf_material("M_Fern", "#2f5a1c", "#5f9a2e", "#a8c454", sss=0.3))
    report["fern_clumps"] = n

    # ---- shrubs
    w = ok * (nz > 0.75) * (z > 0.6) * (sd < 0.25)
    pts, nn = C.sample_surface(v, tris, 70, rng, weight=w)
    balls = []
    for _ in range(6):
        balls.append(leaf_ball(rng, int(rng.integers(700, 1300)), rng.uniform(0.35, 0.6)))
    bv, bf, bid, n = scatter(balls, rng, pts, nn, rng.uniform(0.8, 1.5, len(pts)), align=0.1, tag="shrub")
    nl = len(bf) // 12
    bob = C.mesh_object("Shrubs", bv, bf, coll=coll,
                        face_attrs={"leafvar": np.repeat(rng.random(nl), 12) * 0.8,
                                    "leaftone": np.repeat((rng.random(nl) < 0.03).astype(float), 12)})
    set_sway(bob, bv, bf, bid, pts, 1.0)
    bob.data.materials.append(leaf_material("M_Shrub", "#22401a", "#466e24", "#7f9c3a", sss=0.2))
    report["shrubs"] = n

    # ---- ivy curtains down the cliff faces
    iv, ivf, n_leaves, n_strands = ivy(terrain, rng)
    iob = C.mesh_object("Ivy", iv, ivf, coll=coll,
                        face_attrs={"leafvar": np.repeat(rng.random(n_leaves), 12),
                                    "leaftone": np.repeat((rng.random(n_leaves) < 0.05).astype(float), 12)})
    a = iob.data.attributes.new("sway", "FLOAT", "POINT")
    a.data.foreach_set("value", np.full(len(iv), 0.35, dtype=np.float32))
    iob.data.materials.append(leaf_material("M_Ivy", "#1f3d17", "#3f6b22", "#7ea63c", sss=0.2))
    report["ivy_strands"] = n_strands
    report["ivy_leaves"] = n_leaves

    # ---- seabed pebbles and boulders around the island foot
    w = ok * (nz > 0.55) * (z < -0.9) * (sd > 0.4)
    pts, nn = C.sample_surface(v, tris, 9000, rng, weight=w)
    rocks = [rock_mesh(rng) for _ in range(8)]
    pv, pf, pid, n = scatter(rocks, rng, pts, nn, rng.uniform(0.015, 0.055, len(pts)) * (1 + 2 * (rng.random(len(pts)) < 0.06)), align=0.8, tag="pebble")
    w = ok * (z < -0.35) * (z > -2.2) * (sd < 0.5)
    pts2, nn2 = C.sample_surface(v, tris, 90, rng, weight=w)
    bv2, bf2, bid2, n2 = scatter(rocks, rng, pts2, nn2, rng.uniform(0.08, 0.24, len(pts2)), align=0.5, tag="boulder")
    allv = np.concatenate([pv, bv2])
    allf = np.concatenate([pf, bf2 + len(pv)])
    var = np.concatenate([rng.random(n)[pid], rng.random(n2)[bid2]])
    rob = C.mesh_object("Seabed_Stones", allv, allf, coll=coll, face_attrs={"leafvar": var})
    rob.data.materials.append(pebble_material())
    report["pebbles"] = n
    report["boulders"] = n2
    return report


def set_sway(ob, verts, faces, face_inst, pts, height):
    """Point attribute 'sway': 0 at each instance's anchor, rising to 1 at ``height`` above it."""
    vid = np.zeros(len(verts), dtype=np.int64)
    vid[faces.ravel()] = np.repeat(face_inst, faces.shape[1])
    d = np.linalg.norm(verts - pts[vid], axis=1)
    a = ob.data.attributes.new("sway", "FLOAT", "POINT")
    a.data.foreach_set("value", np.clip(d / height, 0, 1).astype(np.float32))


def _store_local_height(ob, gv, pts, gid, gf, rng):
    """Per-point 0..1 height within each blade clump (for a darker base)."""
    vid_inst = np.zeros(len(gv), dtype=np.int64)
    vid_inst[gf.ravel()] = np.repeat(gid, 3)
    hh = np.clip((gv[:, 2] - pts[vid_inst, 2]) / 0.3, 0, 1)
    a = ob.data.attributes.new("bladeh", "FLOAT", "POINT")
    a.data.foreach_set("value", hh.astype(np.float32))


def ivy(terrain, rng, n_clusters=70):
    """Strands that start at cliff top edges and hang down the face, snapped to the rock."""
    dg = bpy.context.evaluated_depsgraph_get()
    bvh = BVHTree.FromObject(terrain, dg)
    # candidate top-edge points from the analytic heightfield
    xs = rng.uniform(-T.HALF + 0.3, T.HALF - 0.3, 60000)
    ys = rng.uniform(-T.HALF + 0.3, T.HALF - 0.3, 60000)
    h0 = T.height(xs, ys)
    best_drop = np.zeros_like(xs)
    best_dir = np.zeros((len(xs), 2))
    for a in np.linspace(0, 2 * np.pi, 8, endpoint=False):
        d = np.array([math.cos(a), math.sin(a)])
        h1 = T.height(xs + d[0] * 0.16, ys + d[1] * 0.16)
        drop = h0 - h1
        better = drop > best_drop
        best_drop = np.where(better, drop, best_drop)
        best_dir[better] = d
    cand = np.where((best_drop > 0.5) & (h0 > 0.6))[0]
    centres = rng.choice(cand, size=min(n_clusters, len(cand)), replace=False)
    lv, lf = leaf_mesh(width=0.85, fold=0.1)
    P, U, S = [], [], []
    strands = 0
    for c in centres:
        k = rng.integers(5, 14)
        for _ in range(k):
            # neighbours along the edge
            j = cand[rng.integers(len(cand))]
            if np.hypot(xs[j] - xs[c], ys[j] - ys[c]) > 0.7:
                j = c
            p = Vector((xs[j] + best_dir[j][0] * 0.1 + rng.normal(0, 0.12),
                        ys[j] + best_dir[j][1] * 0.1 + rng.normal(0, 0.12), h0[j] - 0.02))
            length = rng.uniform(0.4, 2.4)
            travelled = 0.0
            strands += 1
            sway = rng.normal(0, 0.008, 2)
            while travelled < length:
                loc, normal, _, dist = bvh.find_nearest(p)
                if loc is None or loc.z < 0.12:
                    break
                p = loc + normal * 0.025
                m = rng.integers(1, 4)
                for _ in range(m):
                    off = np.array(p) + rng.normal(0, 0.035, 3)
                    P.append(off)
                    U.append(np.array(normal) * 0.8 + np.array([0, 0, 0.35]) + rng.normal(0, 0.35, 3))
                    S.append(rng.uniform(0.04, 0.075))
                p = p + Vector((sway[0], sway[1], -0.045))
                travelled += 0.045
    P, U, S = np.array(P), np.array(U), np.array(S)
    R = C.frame_from_up(U, rng.uniform(0, 2 * np.pi, len(P)))
    v, f, inst = C.instance(lv, lf, R, P, S, tag="ivy")
    return v, f, len(P), strands
