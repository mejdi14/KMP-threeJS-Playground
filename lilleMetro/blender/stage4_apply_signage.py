"""Stage 4 — Map Illustrated 2D Signage Atlas & French Road Markings onto Littlest Lille.

Loads `stage3_diorama.blend` (and `stage3_val208.blend`), builds exact 1:1 UV-mapped
signage quads (`Signage_Decals`), maps `street_markings.png` onto the asphalt street
deck of `Plinth_And_Street`, saves `stage4_diorama.blend` & `stage4_val208.blend`,
and renders a 2x2 close-up EEVEE signage verification sheet.

Run:
  /opt/homebrew/bin/blender -b --factory-startup --python-exit-code 1 -P lilleMetro/blender/stage4_apply_signage.py
"""

import json
import math
import os
import sys
import bpy
import bmesh
import numpy as np
from mathutils import Vector, Matrix

sys.path.insert(0, os.path.dirname(__file__))
import diorama_core as dc

TEX_DIR = os.path.join(dc.WORK_DIR, "textures")
ATLAS_PATH = os.path.join(TEX_DIR, "signage_atlas.png")
UV_JSON_PATH = os.path.join(TEX_DIR, "signage_uvs.json")
ROAD_PATH = os.path.join(TEX_DIR, "street_markings.png")


def make_image_mat(name, img_path, roughness=0.45, metallic=0.0):
    if name in bpy.data.materials:
        bpy.data.materials.remove(bpy.data.materials[name])
    mat = bpy.data.materials.new(name=name)
    nt = mat.node_tree
    nodes, links = nt.nodes, nt.links
    bsdf = next(n for n in nodes if n.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Roughness"].default_value = roughness
    bsdf.inputs["Metallic"].default_value = metallic

    tex = nodes.new("ShaderNodeTexImage")
    img = bpy.data.images.load(img_path, check_existing=True)
    img.colorspace_settings.name = "sRGB"
    img.pack()
    tex.image = img
    links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
    return mat


def add_uv_sign_quad(bm, uv_layer, center, normal, width, height, uv_rect, thickness=0.024):
    """Create a thin closed sign plate whose front face has exact 1:1 UVs in uv_rect (u0,v0,u1,v1)."""
    n = Vector(normal).normalized()
    up = Vector((0, 0, 1))
    right = up.cross(n).normalized()
    #Wait: when looking AT the sign (along -n), screen-right is n.cross(up)!
    # Let's verify: if n = (0, -1, 0) (facing -Y toward viewer), viewer looks +Y:
    # viewer's right is +X. n.cross(up) = (0,-1,0)x(0,0,1) = (-1,0,0), so up.cross(n) = (+1,0,0)!
    #Wait: up=(0,0,1), n=(0,-1,0) -> up x n = (0*0 - 1*(-1), 1*0 - 0*0, 0) = (+1, 0, 0) -> YES! right = +X!
    # Check n = (1, 0, 0) (facing +X toward viewer on right): viewer looks -X -> viewer's right is +Y.
    # up x n = (0,0,1) x (1,0,0) = (0, +1, 0) -> YES! right = +Y!
    c = Vector(center)
    hw, hh = width * 0.5, height * 0.5
    u0, v0, u1, v1 = uv_rect

    # Front corners (BL, BR, TR, TL) looking at the front face
    f_pts = [
        c - right * hw - up * hh + n * (thickness * 0.5),
        c + right * hw - up * hh + n * (thickness * 0.5),
        c + right * hw + up * hh + n * (thickness * 0.5),
        c - right * hw + up * hh + n * (thickness * 0.5),
    ]
    b_pts = [p - n * thickness for p in f_pts]

    fv = [bm.verts.new(p) for p in f_pts]
    bv = [bm.verts.new(p) for p in b_pts]

    f_front = bm.faces.new((fv[0], fv[1], fv[2], fv[3]))
    f_back = bm.faces.new((bv[3], bv[2], bv[1], bv[0]))
    side_uv = ((u0 + u1) * 0.5, (v0 + v1) * 0.5)
    f_uvs = [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]
    for loop, uv in zip(f_front.loops, f_uvs):
        loop[uv_layer].uv = uv
    for loop in f_back.loops:
        loop[uv_layer].uv = side_uv
    for i in range(4):
        j = (i + 1) % 4
        fs = bm.faces.new((bv[i], bv[j], fv[j], fv[i]))
        for loop in fs.loops:
            loop[uv_layer].uv = side_uv


def map_street_markings(plinth_ob, mat_road):
    """Assign street_markings.png to the asphalt slot (slot 1) of Plinth_And_Street with world XY UVs."""
    plinth_ob.data.materials[1] = mat_road
    me = plinth_ob.data
    if not me.uv_layers:
        me.uv_layers.new(name="UVMap")
    uv_layer = me.uv_layers.active.data
    X0, X1 = -11.4, 12.8
    Y0, Y1 = -11.4, 11.4
    for poly in me.polygons:
        if poly.material_index == 1:
            for li in poly.loop_indices:
                v = me.vertices[me.loops[li].vertex_index].co
                u = (v.x - X0) / (X1 - X0)
                vv = (v.y - Y0) / (Y1 - Y0)
                uv_layer[li].uv = (u, vv)


def build_diorama_signage(col, mat_signage, uvs):
    """Build all crisp UV-mapped 2D signage plates cleanly seated onto their Stage 3 frames."""
    bm = bmesh.new()
    uv_layer = bm.loops.layers.uv.new("UVMap")

    # 1. Iconic Lille M / M1 Pylon (front -Y and right +X upper faces at X=11.30, Y=5.20)
    add_uv_sign_quad(bm, uv_layer, (11.30, 5.20 - 0.705, 6.275), (0, -1, 0), 0.94, 1.42, uvs["pylon_m1"])
    add_uv_sign_quad(bm, uv_layer, (11.30 + 0.705, 5.20, 6.275), (1, 0, 0), 0.94, 1.42, uvs["pylon_m1"])

    # 2. Station Nameplate: QUATRE CANTONS · LILLE (south portal fascia at Y=-3.65, z=7.66)
    add_uv_sign_quad(bm, uv_layer, (9.10, -3.68, 7.66), (0, -1, 0), 2.76, 0.34, uvs["station_name"])
    # Also add a matching nameplate on the outer +X station fascia above the staircase!
    add_uv_sign_quad(bm, uv_layer, (11.54, 0.40, 8.18), (1, 0, 0), 3.40, 0.44, uvs["station_name"])

    # 3. Corner Estaminet / Café / Boulangerie Shopfront Signs
    add_uv_sign_quad(bm, uv_layer, (2.15, -5.94, 3.46), (0, -1, 0), 2.82, 0.46, uvs["estaminet"])
    add_uv_sign_quad(bm, uv_layer, (5.94, -1.70, 3.46), (1, 0, 0), 3.46, 0.46, uvs["boulangerie"])
    add_uv_sign_quad(bm, uv_layer, (4.93, -4.93, 3.46), (0.7071, -0.7071, 0), 1.24, 0.46, uvs["cafe"])

    # 4. FRITERIE DU NORD Kiosk Fascia under front-left viaduct arch
    add_uv_sign_quad(bm, uv_layer, (-2.90, -9.68, dc.STREET_Z + 2.79), (0, -1, 0), 2.42, 0.42, uvs["friterie"])

    # 5. Blue-and-White Enameled Lille Street Plaques (Estaminet corner + Station brick wall)
    add_uv_sign_quad(bm, uv_layer, (0.95, -5.84, 4.05), (0, -1, 0), 0.68, 0.42, uvs["plaque_1"])
    add_uv_sign_quad(bm, uv_layer, (11.35, -2.55, 3.45), (1, 0, 0), 0.68, 0.42, uvs["plaque_2"])

    # 6. Three Vintage Illustrated Lille Posters on Townhouse 3 exposed +X brick wall (X=5.975)
    for idx, py_off in enumerate((-1.2, 0.0, 1.2)):
        add_uv_sign_quad(bm, uv_layer, (6.02, 3.6 + py_off, 5.775), (1, 0, 0), 0.84, 1.12, uvs[f"poster_{idx+1}"])

    # 7. Four Beffroi Roman-Numeral Golden Clock Faces (seated cleanly on the clock dials, behind the hands)
    bx, by, cz = -4.2, 1.1, 11.45
    for pos, nrm in [
        ((bx, by - 1.795, cz), (0, -1, 0)),
        ((bx, by + 1.795, cz), (0, 1, 0)),
        ((bx + 1.795, by, cz), (1, 0, 0)),
        ((bx - 1.795, by, cz), (-1, 0, 0)),
    ]:
        add_uv_sign_quad(bm, uv_layer, pos, nrm, 1.12, 1.12, uvs["clock_dial"], thickness=0.014)

    return dc.create_mesh_obj("Signage_Decals", bm, col, mat_signage)


def add_val208_windshield_decal(car_ob, mat_signage, uvs, front_sign=1.0):
    """Add crisp P87 / VAL 208 windshield decal onto a VAL 208 car mesh."""
    bm = bmesh.new()
    bm.from_mesh(car_ob.data)
    uv_layer = bm.loops.layers.uv.verify()
    car_ob.data.materials.append(mat_signage)
    mat_idx = len(car_ob.data.materials) - 1

    L = 3.30
    W = 1.72
    ex = front_sign * (L * 0.50 + 0.048)
    n = Vector((front_sign, 0.0, 0.0))
    up = Vector((0, 0, 1))
    right = up.cross(n).normalized()
    c = Vector((ex, 0.0, 1.45))
    hw, hh = (W * 0.70) * 0.5, 0.54
    u0, v0, u1, v1 = uvs["val208_front"]

    pts = [
        c - right * hw - up * hh + n * 0.008,
        c + right * hw - up * hh + n * 0.008,
        c + right * hw + up * hh + n * 0.008,
        c - right * hw + up * hh + n * 0.008,
    ]
    bpts = [p - n * 0.016 for p in pts]
    fv = [bm.verts.new(p) for p in pts]
    bv = [bm.verts.new(p) for p in bpts]
    f = bm.faces.new((fv[0], fv[1], fv[2], fv[3]))
    f.material_index = mat_idx
    for loop, uv in zip(f.loops, [(u0, v0), (u1, v0), (u1, v1), (u0, v1)]):
        loop[uv_layer].uv = uv
    fb = bm.faces.new((bv[3], bv[2], bv[1], bv[0]))
    fb.material_index = mat_idx
    for i in range(4):
        j = (i + 1) % 4
        fs = bm.faces.new((bv[i], bv[j], fv[j], fv[i]))
        fs.material_index = mat_idx

    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(car_ob.data)
    bm.free()


def render_signage_closeups(out_path):
    """Render a 2x2 EEVEE close-up review sheet of all Stage 4 signage."""
    sc = bpy.context.scene
    sc.render.engine = "BLENDER_EEVEE"
    sc.render.resolution_x = 768
    sc.render.resolution_y = 768
    sc.render.resolution_percentage = 100
    sc.render.image_settings.file_format = "PNG"
    sc.view_settings.view_transform = "AgX"

    # Soft bright studio sky + warm key sun so all signage reads clearly
    world = bpy.data.worlds.new("Stage4_World")
    sc.world = world
    bg = next(n for n in world.node_tree.nodes if n.type == "BACKGROUND")
    bg.inputs["Color"].default_value = (0.72, 0.85, 0.84, 1.0)
    bg.inputs["Strength"].default_value = 0.9

    sun_d = bpy.data.lights.new("Stage4_Sun", type="SUN")
    sun_d.energy = 3.2
    sun_d.color = (1.0, 0.94, 0.84)
    sun = bpy.data.objects.new("Stage4_Sun", sun_d)
    sun.rotation_euler = (math.radians(52), math.radians(12), math.radians(-38))
    sc.collection.objects.link(sun)

    cam_d = bpy.data.cameras.new("Stage4_Cam")
    cam_d.lens = 55
    cam = bpy.data.objects.new("Stage4_Cam", cam_d)
    sc.collection.objects.link(cam)
    sc.camera = cam

    # 4 targeted close-up shots: (name, cam_pos, target_pos)
    shots = [
        ("pylon_station", Vector((16.5, -5.8, 7.6)), Vector((10.5, 2.2, 6.2))),
        ("estaminet_corner", Vector((11.2, -11.2, 4.1)), Vector((4.2, -4.2, 2.8))),
        ("friterie_val208", Vector((2.2, -16.8, 5.0)), Vector((-1.4, -8.6, 3.4))),
        ("posters_beffroi", Vector((9.6, 8.8, 8.2)), Vector((5.8, 3.8, 5.9))),
    ]

    imgs = []
    for name, pos, tgt in shots:
        cam.location = pos
        direction = (tgt - pos).normalized()
        cam.rotation_euler = direction.to_track_quat("-Z", "Y").to_euler()
        p = os.path.splitext(out_path)[0] + f"_{name}.png"
        sc.render.filepath = p
        bpy.ops.render.render(write_still=True)
        im = bpy.data.images.load(p, check_existing=False)
        a = np.empty(768 * 768 * 4, dtype=np.float32)
        im.pixels.foreach_get(a)
        imgs.append(a.reshape(768, 768, 4))
        bpy.data.images.remove(im)

    # Compose 2x2 sheet
    sheet = np.zeros((1536, 1536, 4), dtype=np.float32)
    for i, a in enumerate(imgs):
        rr, cc = 1 - i // 2, i % 2
        sheet[rr * 768:(rr + 1) * 768, cc * 768:(cc + 1) * 768] = a
    im_out = bpy.data.images.new("Stage4_Sheet", 1536, 1536, alpha=True)
    im_out.pixels.foreach_set(sheet.ravel())
    im_out.filepath_raw = out_path
    im_out.file_format = "PNG"
    im_out.save()
    print(f"Rendered Stage 4 signage close-up sheet: {out_path}")


def main():
    with open(UV_JSON_PATH) as f:
        uvs = json.load(f)

    # 1. Update Diorama Blend
    bpy.ops.wm.open_mainfile(filepath=os.path.join(dc.WORK_DIR, "stage3_diorama.blend"))
    mat_signage = make_image_mat("M_Signage_Atlas", ATLAS_PATH, roughness=0.42)
    mat_road = make_image_mat("M_Street_Markings", ROAD_PATH, roughness=0.86)

    plinth = bpy.data.objects["Plinth_And_Street"]
    map_street_markings(plinth, mat_road)

    col_sign = dc.make_collection("Signage")
    build_diorama_signage(col_sign, mat_signage, uvs)

    if "VAL208_Car_Lead" in bpy.data.objects:
        add_val208_windshield_decal(bpy.data.objects["VAL208_Car_Lead"], mat_signage, uvs, front_sign=1.0)
    if "VAL208_Car_Trail" in bpy.data.objects:
        add_val208_windshield_decal(bpy.data.objects["VAL208_Car_Trail"], mat_signage, uvs, front_sign=-1.0)

    out_blend = os.path.join(dc.WORK_DIR, "stage4_diorama.blend")
    bpy.ops.wm.save_as_mainfile(filepath=out_blend)
    print(f"Saved {out_blend}")

    # Render close-up proof sheet
    sheet_path = os.path.join(dc.WORK_DIR, "stage4_signage_closeup.png")
    render_signage_closeups(sheet_path)

    # 2. Update Standalone VAL 208 Blend
    bpy.ops.wm.open_mainfile(filepath=os.path.join(dc.WORK_DIR, "stage3_val208.blend"))
    mat_signage_v = make_image_mat("M_Signage_Atlas", ATLAS_PATH, roughness=0.35)
    add_val208_windshield_decal(bpy.data.objects["VAL208_Car_Lead"], mat_signage_v, uvs, front_sign=1.0)
    add_val208_windshield_decal(bpy.data.objects["VAL208_Car_Trail"], mat_signage_v, uvs, front_sign=-1.0)
    out_val = os.path.join(dc.WORK_DIR, "stage4_val208.blend")
    bpy.ops.wm.save_as_mainfile(filepath=out_val)
    print(f"Saved {out_val}")


if __name__ == "__main__":
    main()
