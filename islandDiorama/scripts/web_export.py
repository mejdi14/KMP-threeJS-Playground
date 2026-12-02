"""Export the island for the Three.js viewer.

Runs inside build.py (part "web") because it needs the instance transforms recorded during the build.
Writes <out>/island.json (manifest) and binary chunk files. Coordinates are converted to three.js
Y-up: (x, y, z)_blender -> (x, z, -y)_three.
"""
import json
import os

import bpy
import numpy as np

import common as C

CB = np.array([[1, 0, 0], [0, 0, 1], [0, -1, 0]], dtype=float)  # blender -> three


def to3(v):
    return np.asarray(v, dtype=float) @ CB.T


def mat_to_quat(M):
    """(N,3,3) rotation matrices -> (N,4) quaternions xyzw."""
    m00, m01, m02 = M[:, 0, 0], M[:, 0, 1], M[:, 0, 2]
    m10, m11, m12 = M[:, 1, 0], M[:, 1, 1], M[:, 1, 2]
    m20, m21, m22 = M[:, 2, 0], M[:, 2, 1], M[:, 2, 2]
    tr = m00 + m11 + m22
    q = np.zeros((len(M), 4))
    c0 = tr > 0
    s = np.sqrt(np.maximum(tr + 1.0, 1e-12)) * 2
    q[c0] = np.stack([(m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s, 0.25 * s], 1)[c0]
    c1 = (~c0) & (m00 > m11) & (m00 > m22)
    s = np.sqrt(np.maximum(1.0 + m00 - m11 - m22, 1e-12)) * 2
    q[c1] = np.stack([0.25 * s, (m01 + m10) / s, (m02 + m20) / s, (m21 - m12) / s], 1)[c1]
    c2 = (~c0) & (~c1) & (m11 > m22)
    s = np.sqrt(np.maximum(1.0 + m11 - m00 - m22, 1e-12)) * 2
    q[c2] = np.stack([(m01 + m10) / s, 0.25 * s, (m12 + m21) / s, (m02 - m20) / s], 1)[c2]
    c3 = (~c0) & (~c1) & (~c2)
    s = np.sqrt(np.maximum(1.0 + m22 - m00 - m11, 1e-12)) * 2
    q[c3] = np.stack([(m02 + m20) / s, (m12 + m21) / s, 0.25 * s, (m10 - m01) / s], 1)[c3]
    q /= np.linalg.norm(q, axis=1, keepdims=True)
    return q


class Pack:
    """Append typed arrays into one binary file, 4-byte aligned; returns descriptors for the manifest."""

    def __init__(self, path):
        self.path = path
        self.buf = bytearray()

    def add(self, arr, dtype):
        arr = np.ascontiguousarray(np.asarray(arr).astype(dtype))
        while len(self.buf) % 4:
            self.buf.append(0)
        off = len(self.buf)
        self.buf += arr.tobytes()
        return {"file": os.path.basename(self.path), "offset": off, "count": int(arr.size),
                "type": {np.float32: "f32", np.uint32: "u32", np.uint16: "u16", np.int16: "i16",
                         np.uint8: "u8", np.int8: "i8"}[np.dtype(dtype).type]}

    def close(self):
        with open(self.path, "wb") as f:
            f.write(self.buf)
        return len(self.buf)


def mesh_tris(ob, world=True, eval_mods=True):
    dg = bpy.context.evaluated_depsgraph_get()
    ev = ob.evaluated_get(dg) if eval_mods else ob
    me = ev.to_mesh()
    me.calc_loop_triangles()
    n = len(me.vertices)
    v = np.empty(n * 3, np.float32)
    me.vertices.foreach_get("co", v)
    nr = np.empty(n * 3, np.float32)
    me.vertex_normals.foreach_get("vector", nr)
    t = np.empty(len(me.loop_triangles) * 3, np.int32)
    me.loop_triangles.foreach_get("vertices", t)
    v, nr = v.reshape(-1, 3), nr.reshape(-1, 3)
    if world:
        M = np.array(ob.matrix_world)
        v = v @ M[:3, :3].T + M[:3, 3]
        nr = nr @ M[:3, :3].T
    ev.to_mesh_clear()
    return v, nr, t.reshape(-1, 3)


def bake_terrain(ob):
    """Bake albedo and ambient occlusion of the procedural terrain into colour attributes."""
    import materials as M
    scene = bpy.context.scene
    orig = ob.data.materials[0]
    bake_mat = M.terrain_material(caustics_on=False, name="M_Island_Bake")
    ob.data.materials[0] = bake_mat
    me = ob.data
    scene.render.bake.target = "VERTEX_COLORS"
    results = {}
    for name, kind, spp in (("albedo", "DIFFUSE", 4), ("ao", "AO", 48)):
        attr = me.color_attributes.get(name) or me.color_attributes.new(name, "FLOAT_COLOR", "POINT")
        me.color_attributes.active_color = attr
        scene.cycles.samples = spp
        with bpy.context.temp_override(object=ob, active_object=ob, selected_objects=[ob],
                                       selected_editable_objects=[ob]):
            if kind == "DIFFUSE":
                r = bpy.ops.object.bake(type="DIFFUSE", pass_filter={"COLOR"}, target="VERTEX_COLORS")
            else:
                scene.world.light_settings.distance = 0.6
                r = bpy.ops.object.bake(type="AO", target="VERTEX_COLORS")
        results[name] = list(r)
    ob.data.materials[0] = orig
    return results


def decimated_terrain(ob, ratio):
    dup = ob.copy()
    dup.data = ob.data.copy()
    bpy.context.scene.collection.objects.link(dup)
    mod = dup.modifiers.new("dec", "DECIMATE")
    mod.ratio = ratio
    C.bake_modifiers(dup)
    me = dup.data
    n = len(me.vertices)
    cols = {}
    for name in ("albedo", "ao"):
        a = me.color_attributes[name]
        c = np.empty(n * 4, np.float32)
        a.data.foreach_get("color", c)
        cols[name] = c.reshape(-1, 4)[:, :3]
    v, nr, t = mesh_tris(dup, world=True, eval_mods=False)
    bpy.data.objects.remove(dup, do_unlink=True)
    return v, nr, t, cols


DECIMATE = {"leaf": 0.34, "ivy": 0.34, "shrub": 0.3, "fern": 0.35, "grass": 0.55, "boulder": 0.4}
_dec_cache = {}


def simplify_base(kind, bv, bf):
    """Collapse-decimate a foliage base mesh for the web (cached per identical base)."""
    ratio = DECIMATE.get(kind)
    if ratio is None:
        return bv, bf
    key = (kind, bv.shape, float(bv.sum()))
    if key in _dec_cache:
        return _dec_cache[key]
    ob = C.mesh_object("_dec_tmp", bv, bf, smooth=True)
    mod = ob.modifiers.new("dec", "DECIMATE")
    mod.ratio = ratio
    C.bake_modifiers(ob)
    v, _, t = mesh_tris(ob, world=False, eval_mods=False)
    me = ob.data
    bpy.data.objects.remove(ob, do_unlink=True)
    bpy.data.meshes.remove(me)
    _dec_cache[key] = (v.astype(float), t)
    return _dec_cache[key]


def lin_to_srgb(c):
    c = np.clip(c, 0, 1)
    return np.where(c <= 0.0031308, c * 12.92, 1.055 * np.power(c, 1 / 2.4) - 0.055)


def export(out_dir, ratio=0.33):
    os.makedirs(out_dir, exist_ok=True)
    manifest = {"meshes": [], "instances": [], "coords": "three-y-up"}

    # ---- terrain: baked colour, decimated
    terr = bpy.data.objects["Island_Block"]
    bake_info = bake_terrain(terr)
    v, nr, t, cols = decimated_terrain(terr, ratio)
    ao = cols["ao"].mean(axis=1, keepdims=True)
    col = cols["albedo"] * (0.3 + 0.7 * ao)
    p = Pack(os.path.join(out_dir, "terrain.bin"))
    manifest["meshes"].append({
        "name": "terrain", "material": "terrain",
        "position": p.add(to3(v), np.float32),
        "normal": p.add(np.round(to3(nr) * 127), np.int8),
        "color": p.add(np.round(lin_to_srgb(col) * 255), np.uint8),
        "index": p.add(t, np.uint32),
    })
    sizes = {"terrain.bin": p.close()}

    # ---- static meshes
    p = Pack(os.path.join(out_dir, "static.bin"))
    statics = [("Tree_Wood", "bark", True), ("Jetty", "wood", True), ("Driftwood", "drift", True),
               ("Rope", "rope", True), ("Boat_Hull", "boat", False), ("Boat_Wood", "boatwood", False)]
    for name, mat, world in statics:
        ob = bpy.data.objects.get(name)
        if ob is None:
            continue
        vv, nn, tt = mesh_tris(ob, world=world, eval_mods=False)
        if name == "Boat_Wood":   # parented to the hull: store in the hull's local frame
            vv, nn, tt = mesh_tris(ob, world=False, eval_mods=False)
        entry = {"name": name, "material": mat, "flat": name in ("Jetty", "Boat_Wood"),
                 "position": p.add(to3(vv), np.float32), "index": p.add(tt, np.uint32)}
        if name == "Boat_Hull":
            loc = np.array(ob.location)
            entry["boat"] = {"location": to3(loc[None])[0].tolist(),
                             "yaw": float(ob.rotation_euler[2]), "roll": float(ob.rotation_euler[0])}
        manifest["meshes"].append(entry)

    # ---- instanced foliage and stones
    for tag, bv, bf, R, T, S in C.RECORD:
        kind = tag.split(":")[0]
        n = len(T)
        S = np.ones(n) if S is None else (S if S.ndim == 1 else S.mean(axis=1))
        bv, bf = simplify_base(kind, bv, bf)
        Rt = np.einsum("ij,njk,lk->nil", CB, R, CB)      # rotation expressed in three's frame
        q = mat_to_quat(Rt)
        bt = to3(bv)
        entry = {"tag": tag, "kind": kind, "count": int(n),
                 "base_position": p.add(bt, np.float32),
                 "base_index": p.add(bf.astype(np.uint32), np.uint32),
                 "base_extent": (bt.max(0) - bt.min(0)).tolist(),
                 "base_min_y": float(bt[:, 1].min()), "base_max_y": float(bt[:, 1].max()),
                 "offset": p.add(to3(T), np.float32),
                 "quat": p.add(np.round(q * 32767), np.int16),
                 "scale": p.add(S, np.float32)}
        manifest["instances"].append(entry)
    sizes["static.bin"] = p.close()

    tree = bpy.data.objects.get("Tree_Wood")
    manifest["tree_base"] = to3(np.array(tree.data.vertices[0].co)[None])[0].tolist() if tree else [0, 0, 0]
    sun = bpy.data.objects["Sun"]
    d = np.array(sun.matrix_world)[:3, 2]           # light shines along -Z; +Z points at the sun
    manifest["sun_dir"] = to3(d[None])[0].tolist()
    manifest["bake"] = bake_info
    with open(os.path.join(out_dir, "island.json"), "w") as f:
        json.dump(manifest, f)
    sizes["island.json"] = os.path.getsize(os.path.join(out_dir, "island.json"))
    return {"web_files": sizes, "terrain_tris_web": int(len(t)),
            "instance_sets": len(manifest["instances"]),
            "instances_total": int(sum(e["count"] for e in manifest["instances"]))}
