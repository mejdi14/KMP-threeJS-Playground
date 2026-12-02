"""Mesh and scene helpers shared by the island build scripts (Blender 5.3, headless)."""
import math
import os

import bpy
import numpy as np

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
BLEND_DIR = os.path.join(ROOT, "blend")
RENDER_DIR = os.path.join(ROOT, "renders")


def reset_scene():
    for ob in list(bpy.data.objects):
        bpy.data.objects.remove(ob, do_unlink=True)
    for coll in (bpy.data.meshes, bpy.data.materials, bpy.data.lights, bpy.data.cameras,
                 bpy.data.node_groups, bpy.data.images, bpy.data.curves):
        for block in list(coll):
            coll.remove(block)
    for c in list(bpy.data.collections):
        bpy.data.collections.remove(c)


def collection(name):
    c = bpy.data.collections.get(name)
    if c is None:
        c = bpy.data.collections.new(name)
        bpy.context.scene.collection.children.link(c)
    return c


def mesh_object(name, verts, faces, coll=None, sizes=None, smooth=True, point_attrs=None,
                face_attrs=None, corner_uv=None):
    """Build an object from numpy data.

    verts: (N,3) float. faces: (M,k) int array with uniform k, or flat int array with ``sizes``.
    point_attrs / face_attrs: {name: (N,) or (N,3)/(N,4) arrays}. corner_uv: (L,2) per-loop UVs.
    """
    verts = np.asarray(verts, dtype=np.float32).reshape(-1, 3)
    if sizes is None:
        faces = np.asarray(faces, dtype=np.int64)
        k = faces.shape[1]
        sizes = np.full(len(faces), k, dtype=np.int64)
        flat = faces.ravel()
    else:
        sizes = np.asarray(sizes, dtype=np.int64)
        flat = np.asarray(faces, dtype=np.int64)
    starts = np.concatenate([[0], np.cumsum(sizes)[:-1]])

    me = bpy.data.meshes.new(name)
    me.vertices.add(len(verts))
    me.vertices.foreach_set("co", verts.ravel())
    me.loops.add(len(flat))
    me.loops.foreach_set("vertex_index", flat.astype(np.int32))
    me.polygons.add(len(sizes))
    me.polygons.foreach_set("loop_start", starts.astype(np.int32))
    me.update(calc_edges=True)
    if smooth:
        me.shade_smooth()
    else:
        me.shade_flat()
    for attrs, domain in ((point_attrs, "POINT"), (face_attrs, "FACE")):
        if not attrs:
            continue
        for an, arr in attrs.items():
            arr = np.asarray(arr, dtype=np.float32)
            if arr.ndim == 1:
                a = me.attributes.new(an, "FLOAT", domain)
                a.data.foreach_set("value", arr)
            elif arr.shape[1] == 3:
                a = me.attributes.new(an, "FLOAT_VECTOR", domain)
                a.data.foreach_set("vector", arr.ravel())
            else:
                a = me.attributes.new(an, "FLOAT_COLOR", domain)
                a.data.foreach_set("color", arr.ravel())
    if corner_uv is not None:
        uv = me.uv_layers.new(name="UVMap")
        uv.data.foreach_set("uv", np.asarray(corner_uv, dtype=np.float32).ravel())
    ob = bpy.data.objects.new(name, me)
    (coll or bpy.context.scene.collection).objects.link(ob)
    return ob


def mesh_arrays(ob):
    me = ob.data
    n = len(me.vertices)
    v = np.empty(n * 3, dtype=np.float32)
    me.vertices.foreach_get("co", v)
    nrm = np.empty(n * 3, dtype=np.float32)
    me.vertex_normals.foreach_get("vector", nrm)
    tri = np.empty(len(me.loop_triangles) * 3, dtype=np.int32) if me.loop_triangles else None
    return v.reshape(-1, 3), nrm.reshape(-1, 3)


def triangles(ob):
    me = ob.data
    me.calc_loop_triangles()
    t = np.empty(len(me.loop_triangles) * 3, dtype=np.int32)
    me.loop_triangles.foreach_get("vertices", t)
    return t.reshape(-1, 3)


def bake_modifiers(ob):
    """Replace ob's mesh with its evaluated (modifier-applied) mesh, without operators."""
    dg = bpy.context.evaluated_depsgraph_get()
    ev = ob.evaluated_get(dg)
    new = bpy.data.meshes.new_from_object(ev, preserve_all_data_layers=True, depsgraph=dg)
    old = ob.data
    ob.modifiers.clear()
    ob.data = new
    bpy.data.meshes.remove(old)
    return ob


def rot_matrices(yaw, pitch=None, roll=None):
    """Rz(yaw) @ Ry(pitch) @ Rx(roll) for arrays of angles -> (N,3,3)."""
    n = len(yaw)
    pitch = np.zeros(n) if pitch is None else pitch
    roll = np.zeros(n) if roll is None else roll
    cz, sz = np.cos(yaw), np.sin(yaw)
    cy, sy = np.cos(pitch), np.sin(pitch)
    cx, sx = np.cos(roll), np.sin(roll)
    R = np.empty((n, 3, 3))
    R[:, 0, 0] = cz * cy
    R[:, 0, 1] = cz * sy * sx - sz * cx
    R[:, 0, 2] = cz * sy * cx + sz * sx
    R[:, 1, 0] = sz * cy
    R[:, 1, 1] = sz * sy * sx + cz * cx
    R[:, 1, 2] = sz * sy * cx - cz * sx
    R[:, 2, 0] = -sy
    R[:, 2, 1] = cy * sx
    R[:, 2, 2] = cy * cx
    return R


def frame_from_up(up, yaw):
    """Rotation matrices whose local Z aligns with ``up`` (N,3), spun by ``yaw`` around it."""
    up = up / np.linalg.norm(up, axis=1, keepdims=True)
    ref = np.where(np.abs(up[:, 2:3]) < 0.95, np.array([[0, 0, 1.0]]), np.array([[1.0, 0, 0]]))
    x = np.cross(ref, up)
    x /= np.linalg.norm(x, axis=1, keepdims=True)
    y = np.cross(up, x)
    c, s = np.cos(yaw)[:, None], np.sin(yaw)[:, None]
    x2 = c * x + s * y
    y2 = np.cross(up, x2)
    return np.stack([x2, y2, up], axis=2)  # columns are the local axes


RECORD = []   # (tag, base_v, base_f, R, T, S) for every tagged instancing call, used by the web export


def instance(base_v, base_f, R, T, S=None, tag=None):
    """Copy a mesh (base_v (n,3), base_f (m,k)) by rotations R (N,3,3), translations T (N,3), scales S.

    S may be (N,) or (N,3). Returns (verts (N*n,3), faces (N*m,k), instance index per face)."""
    N = len(T)
    if tag is not None:
        RECORD.append((tag, np.array(base_v), np.array(base_f), np.array(R), np.array(T),
                       None if S is None else np.array(S, dtype=float)))
    bv = base_v[None, :, :]
    if S is not None:
        S = np.asarray(S, dtype=float)
        bv = bv * (S[:, None, None] if S.ndim == 1 else S[:, None, :])
    else:
        bv = np.repeat(bv, N, axis=0)
    v = np.einsum("nij,nkj->nki", R, bv) + T[:, None, :]
    off = (np.arange(N) * len(base_v))[:, None, None]
    f = base_f[None, :, :] + off
    inst = np.repeat(np.arange(N), len(base_f))
    return v.reshape(-1, 3), f.reshape(-1, base_f.shape[1]), inst


def sample_surface(verts, tris, count, rng, weight=None):
    """Area-weighted random points on a triangle mesh. weight: optional per-triangle multiplier."""
    a, b, c = verts[tris[:, 0]], verts[tris[:, 1]], verts[tris[:, 2]]
    cr = np.cross(b - a, c - a)
    area = 0.5 * np.linalg.norm(cr, axis=1)
    nrm = cr / np.maximum(2 * area[:, None], 1e-12)
    w = area if weight is None else area * weight
    if w.sum() <= 0:
        return np.zeros((0, 3)), np.zeros((0, 3))
    idx = rng.choice(len(tris), size=count, p=w / w.sum())
    r1 = np.sqrt(rng.random(count))
    r2 = rng.random(count)
    p = (1 - r1)[:, None] * a[idx] + (r1 * (1 - r2))[:, None] * b[idx] + (r1 * r2)[:, None] * c[idx]
    return p, nrm[idx]


def hex_lin(h):
    h = h.lstrip("#")
    c = [int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4)]
    return tuple(x / 12.92 if x <= 0.04045 else ((x + 0.055) / 1.055) ** 2.4 for x in c) + (1.0,)


def save(name):
    os.makedirs(BLEND_DIR, exist_ok=True)
    path = os.path.join(BLEND_DIR, name)
    bpy.ops.wm.save_as_mainfile(filepath=path, compress=True)
    return path
