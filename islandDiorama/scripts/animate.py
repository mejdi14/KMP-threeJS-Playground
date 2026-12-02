"""Motion: wind in the foliage, bobbing boat, circling gulls, a fish school, falling leaves, camera.

All motion is a function of scene time (Scene Time node or frame drivers), so any frame renders alone.
"""
import math

import bpy
import numpy as np

import common as C
from common import hex_lin as H
from nodes import new_material
from tree import leaf_mesh

FPS = 30


# ------------------------------------------------------------------ wind
def wind_group():
    ng = bpy.data.node_groups.get("GN_Wind")
    if ng:
        return ng
    ng = bpy.data.node_groups.new("GN_Wind", "GeometryNodeTree")
    ng.interface.new_socket("Geometry", in_out="INPUT", socket_type="NodeSocketGeometry")
    a = ng.interface.new_socket("Amplitude", in_out="INPUT", socket_type="NodeSocketFloat")
    a.default_value = 0.05
    f = ng.interface.new_socket("Frequency", in_out="INPUT", socket_type="NodeSocketFloat")
    f.default_value = 0.6
    sp = ng.interface.new_socket("Speed", in_out="INPUT", socket_type="NodeSocketFloat")
    sp.default_value = 0.5
    ng.interface.new_socket("Geometry", in_out="OUTPUT", socket_type="NodeSocketGeometry")
    n = ng.nodes
    L = ng.links
    gi = n.new("NodeGroupInput")
    go = n.new("NodeGroupOutput")
    pos = n.new("GeometryNodeInputPosition")
    t = n.new("GeometryNodeInputSceneTime")
    sway = n.new("GeometryNodeInputNamedAttribute")
    sway.data_type = "FLOAT"
    sway.inputs["Name"].default_value = "sway"

    def math_node(op, a_, b_):
        m = n.new("ShaderNodeMath")
        m.operation = op
        for i, v in enumerate((a_, b_)):
            if isinstance(v, (int, float)):
                m.inputs[i].default_value = v
            else:
                L.new(v, m.inputs[i])
        return m.outputs[0]

    w_fast = math_node("MULTIPLY", t.outputs["Seconds"], gi.outputs["Speed"])
    w_slow = math_node("MULTIPLY", t.outputs["Seconds"], 0.13)

    def noise(scale_in, w, detail):
        nz = n.new("ShaderNodeTexNoise")
        nz.noise_dimensions = "4D"
        L.new(pos.outputs["Position"], nz.inputs["Vector"])
        L.new(w, nz.inputs["W"])
        if isinstance(scale_in, (int, float)):
            nz.inputs["Scale"].default_value = scale_in
        else:
            L.new(scale_in, nz.inputs["Scale"])
        nz.inputs["Detail"].default_value = detail
        return nz.outputs["Color"]

    flutter = noise(gi.outputs["Frequency"], w_fast, 2.0)
    gust = noise(0.12, w_slow, 1.0)

    def vsub_half(v):
        vm = n.new("ShaderNodeVectorMath")
        vm.operation = "SUBTRACT"
        L.new(v, vm.inputs[0])
        vm.inputs[1].default_value = (0.5, 0.5, 0.5)
        return vm.outputs[0]

    f_c = vsub_half(flutter)
    g_c = vsub_half(gust)
    # gusts push mostly one way (+x+y), flutter is isotropic and softer vertically
    comb = n.new("ShaderNodeVectorMath")
    comb.operation = "MULTIPLY_ADD"
    L.new(g_c, comb.inputs[0])
    comb.inputs[1].default_value = (1.6, 1.6, 0.3)
    L.new(f_c, comb.inputs[2])
    damp = n.new("ShaderNodeVectorMath")
    damp.operation = "MULTIPLY"
    L.new(comb.outputs[0], damp.inputs[0])
    damp.inputs[1].default_value = (1.0, 1.0, 0.45)
    w_amp = math_node("MULTIPLY", sway.outputs["Attribute"], gi.outputs["Amplitude"])
    sc = n.new("ShaderNodeVectorMath")
    sc.operation = "SCALE"
    L.new(damp.outputs[0], sc.inputs[0])
    L.new(w_amp, sc.inputs["Scale"])
    setp = n.new("GeometryNodeSetPosition")
    L.new(gi.outputs["Geometry"], setp.inputs["Geometry"])
    L.new(sc.outputs["Vector"], setp.inputs["Offset"])
    L.new(setp.outputs["Geometry"], go.inputs[0])
    return ng


def add_wind(ob, amp, freq, speed):
    mod = ob.modifiers.new("Wind", "NODES")
    mod.node_group = wind_group()
    ins = mod.properties.inputs if hasattr(mod, "properties") else None
    for name, val in (("Amplitude", amp), ("Frequency", freq), ("Speed", speed)):
        ident = next(s.identifier for s in mod.node_group.interface.items_tree
                     if getattr(s, "in_out", "") == "INPUT" and s.name == name)
        if ins is not None:
            getattr(ins, ident).value = val
        else:
            mod[ident] = val
    return mod


# ------------------------------------------------------------------ drivers
def drive(ob, path, index, expr):
    fc = ob.driver_add(path, index) if index is not None else ob.driver_add(path)
    fc.driver.type = "SCRIPTED"
    fc.driver.expression = expr
    return fc


def boat_bob(hull):
    x, y, z = hull.location
    r0, _, yaw = hull.rotation_euler
    drive(hull, "location", 2, f"{z:.3f} + 0.018*sin(frame*0.071) + 0.007*sin(frame*0.19+1.3)")
    drive(hull, "rotation_euler", 0, f"{r0:.3f} + 0.035*sin(frame*0.055+0.7)")
    drive(hull, "rotation_euler", 1, "0.02*sin(frame*0.083+2.1)")
    drive(hull, "rotation_euler", 2, f"{yaw:.4f} + 0.03*sin(frame*0.021)")


# ------------------------------------------------------------------ gulls
def gull_parts():
    # body: a stretched octahedron-ish spindle; wings: tapered planes hinged at the shoulder
    body_v = np.array([[0.22, 0, 0], [-0.2, 0, 0.0], [0, 0.05, 0], [0, -0.05, 0], [0, 0, 0.05], [0, 0, -0.04],
                       [0.27, 0, 0.02], [-0.3, 0, 0.01]])
    body_f = np.array([[0, 2, 4], [0, 4, 3], [0, 3, 5], [0, 5, 2], [1, 4, 2], [1, 3, 4], [1, 5, 3], [1, 2, 5],
                       [6, 4, 0], [7, 1, 4]])
    wing_v = np.array([[0.06, 0, 0], [-0.06, 0, 0], [-0.1, 0.3, 0.02], [0.02, 0.32, 0.02],
                       [-0.16, 0.52, -0.02], [-0.07, 0.55, -0.02]])
    wing_f = np.array([[0, 1, 2, 3], [3, 2, 4, 5]])
    return (body_v, body_f), (wing_v, wing_f)


def gull_material():
    mat, g = new_material("M_Gull")
    pos = g.coord("Object")
    _, y, _ = g.xyz(pos)
    tip = g.maprange(g.m("ABSOLUTE", y), 0.38, 0.45, 0, 1)
    col = g.mix(tip, H("#eeeae2"), H("#2b2b2e"))
    g.output(surface=g.principled(color=col, rough=0.7))
    return mat


def gulls(coll, n=3):
    (bv, bf), (wv, wf) = gull_parts()
    bv, wv = bv * 0.65, wv * 0.65
    mat = gull_material()
    specs = [(6.0, 9.6, 0.0, 0.016), (7.2, 10.4, 2.2, 0.013), (5.2, 8.9, 4.1, 0.018)][:n]
    for i, (R, h, ph, w) in enumerate(specs):
        body = C.mesh_object(f"Gull_{i}", bv, bf, coll=coll, smooth=False)
        body.data.materials.append(mat)
        cx, cy = -0.8, 0.8
        drive(body, "location", 0, f"{cx} + {R}*cos(frame*{w}+{ph})")
        drive(body, "location", 1, f"{cy} + {R}*sin(frame*{w}+{ph})")
        drive(body, "location", 2, f"{h} + 0.35*sin(frame*{w * 3:.4f}+{ph})")
        drive(body, "rotation_euler", 0, f"-0.35 + 0.1*sin(frame*{w * 2:.4f})")
        drive(body, "rotation_euler", 2, f"frame*{w}+{ph}+1.5708")
        for side in (1, -1):
            v = wv.copy()
            v[:, 1] *= side
            wing = C.mesh_object(f"Gull_{i}_Wing{'L' if side > 0 else 'R'}", v, wf, coll=coll, smooth=False)
            wing.data.materials.append(mat)
            wing.parent = body
            wing.location = (0.02, 0.03 * side, 0.02)
            # flap fast, then glide: the 'max' clamps the stroke for long soaring stretches
            flap = f"(0.75*sin(frame*0.55+{ph * 3:.2f}))*max(0, sin(frame*0.06+{ph:.2f}))+0.12"
            drive(wing, "rotation_euler", 0, f"{side}*({flap})")


# ------------------------------------------------------------------ fish
def fish_mesh():
    xs = np.linspace(-0.5, 0.5, 9)
    prof = np.array([0.0, 0.25, 0.42, 0.5, 0.47, 0.38, 0.24, 0.1, 0.0])
    v, f = [], []
    for i, x in enumerate(xs):
        w = prof[i] * 0.22
        hgt = prof[i] * 0.34
        for a in np.linspace(0, 2 * np.pi, 6, endpoint=False):
            v.append((x, math.cos(a) * w, math.sin(a) * hgt))
    for i in range(len(xs) - 1):
        for j in range(6):
            a, b = i * 6 + j, i * 6 + (j + 1) % 6
            f.append((a, b, b + 6, a + 6))
    v = np.array(v)
    base = len(v)
    tail = np.array([[-0.48, 0, 0], [-0.72, 0, 0.17], [-0.66, 0, 0.0], [-0.72, 0, -0.17]])
    v = np.concatenate([v, tail])
    f.append((base, base + 1, base + 2, base + 3))
    return v, np.array(f)


def fish_material():
    mat, g = new_material("M_Fish")
    pos = g.coord("Object")
    _, _, z = g.xyz(pos)
    col = g.mix(g.maprange(z, -0.05, 0.08, 0, 1), H("#d7dcd2"), H("#3f5459"))
    g.output(surface=g.principled(color=col, rough=0.35, metal=0.3))
    return mat


def fish_school(coll, n=11, centre=(1.2, -2.6), z=-1.35):
    fv, ff = fish_mesh()
    fv = fv * 0.2
    mat = fish_material()
    rng = np.random.default_rng(31)
    for i in range(n):
        ob = C.mesh_object(f"Fish_{i}", fv, ff, coll=coll, smooth=True)
        ob.data.materials.append(mat)
        r = 0.9 + rng.uniform(-0.25, 0.25)
        ph = i * 0.42 + rng.uniform(0, 0.2)
        w = -0.011
        dz = rng.uniform(-0.25, 0.25)
        cx, cy = centre
        drive(ob, "location", 0, f"{cx} + {r:.3f}*cos(frame*{w}+{ph:.3f}) + 0.12*sin(frame*0.03+{i})")
        drive(ob, "location", 1, f"{cy} + {r * 0.7:.3f}*sin(frame*{w}+{ph:.3f})")
        drive(ob, "location", 2, f"{z + dz:.3f} + 0.08*sin(frame*0.04+{i * 1.7:.2f})")
        drive(ob, "rotation_euler", 2, f"frame*{w}+{ph:.3f}-1.5708 + 0.12*sin(frame*0.6+{i})")


# ------------------------------------------------------------------ falling leaves
def falling_leaves(coll, mat):
    lv, lf = leaf_mesh()
    lv = lv * 0.12
    starts = [(-0.4, 0.1, 7.2, 0.0), (0.6, 0.9, 7.6, 2.4), (-1.6, -0.6, 7.0, 4.5)]
    for i, (x, y, z, d) in enumerate(starts):
        ob = C.mesh_object(f"FallingLeaf_{i}", lv, lf, coll=coll, face_attrs={
            "leafvar": np.full(len(lf), 0.85), "leaftone": np.full(len(lf), 1.0)})
        ob.data.materials.append(mat)
        s = 0.0075 + i * 0.0012
        delay = int(d * FPS / 2)
        tt = f"max(frame-{delay},0)"
        drive(ob, "location", 0, f"{x} + 0.35*sin({tt}*0.045+{i}) + {tt}*0.006")
        drive(ob, "location", 1, f"{y} + 0.25*cos({tt}*0.05+{i}) - {tt}*0.004")
        drive(ob, "location", 2, f"max({z} - {tt}*{s}, 0.006)")
        alive = f"min(max(({z} - {tt}*{s} - 0.006)*4, 0), 1)"
        drive(ob, "rotation_euler", 0, f"1.2*sin({tt}*0.09+{i})*{alive}")
        drive(ob, "rotation_euler", 1, f"0.9*cos({tt}*0.07)*{alive}")
        drive(ob, "rotation_euler", 2, f"{tt}*0.02+{i}")


# ------------------------------------------------------------------ camera
def camera_move(cam, scene, seconds=10.0, orbit_start=5.0, orbit_deg=35.0, target=(0.0, 0.0, 2.3)):
    pivot = bpy.data.objects.new("CamPivot", None)
    scene.collection.objects.link(pivot)
    pivot.location = target
    bpy.context.view_layer.update()
    mw = cam.matrix_world.copy()
    cam.parent = pivot
    cam.matrix_parent_inverse = pivot.matrix_world.inverted()
    cam.matrix_world = mw
    end = int(seconds * FPS)
    o0 = cam.data.ortho_scale
    pivot.rotation_euler = (0, 0, 0)
    pivot.keyframe_insert("rotation_euler", index=2, frame=1)
    pivot.keyframe_insert("rotation_euler", index=2, frame=int(orbit_start * FPS))
    pivot.rotation_euler = (0, 0, math.radians(orbit_deg))
    pivot.keyframe_insert("rotation_euler", index=2, frame=end)
    cam.data.ortho_scale = o0
    cam.data.keyframe_insert("ortho_scale", frame=1)
    cam.data.ortho_scale = o0 * 0.95
    cam.data.keyframe_insert("ortho_scale", frame=int(orbit_start * FPS))
    cam.data.ortho_scale = o0 * 0.98
    cam.data.keyframe_insert("ortho_scale", frame=end)
    scene.frame_start = 1
    scene.frame_end = end
    scene.render.fps = FPS


def build(scene, coll):
    report = {}
    winds = {"Tree_Leaves": (0.09, 0.55, 0.9), "Shrubs": (0.035, 1.2, 1.1), "Ferns": (0.05, 1.4, 1.2),
             "Grass": (0.04, 2.0, 1.4), "Ivy": (0.015, 2.5, 1.2)}
    for name, (a, f, s) in winds.items():
        ob = bpy.data.objects.get(name)
        if ob:
            add_wind(ob, a, f, s)
    hull = bpy.data.objects.get("Boat_Hull")
    if hull:
        boat_bob(hull)
    gulls(coll)
    fish_school(coll)
    leaf_mat = bpy.data.materials.get("M_Leaf")
    if leaf_mat:
        falling_leaves(coll, leaf_mat)
    camera_move(scene.camera, scene)
    report["frames"] = scene.frame_end
    return report
