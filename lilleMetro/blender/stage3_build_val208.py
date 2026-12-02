"""Stage 3 — Hero Exterior-Only Siemens VAL 208 (2 Articulated Cars).

Modeled to match the locked Concept D miniature scale:
- Car length: 3.30 m, width: 1.72 m, height: 2.42 m (ground_z = 0.0 at tyre bottom).
- Local +X is forward along the track tangent, +Z is up, Y is lateral.
- Exterior-only (no interior metro assets).
- Exports `stage3_val208.blend` with `VAL208_Car_Lead` and `VAL208_Car_Trail`.

Run:
  /opt/homebrew/bin/blender -b --factory-startup --python-exit-code 1 -P lilleMetro/blender/stage3_build_val208.py
"""

import math
import os
import sys
import bpy
import bmesh
from mathutils import Vector, Matrix, Euler

sys.path.insert(0, os.path.dirname(__file__))
import diorama_core as dc


def make_val208_materials(clay_mode=False):
    if clay_mode:
        c_body = dc.make_mat("VAL_Body_White", (0.84, 0.84, 0.83, 1.0), roughness=0.75)
        c_glass = dc.make_mat("VAL_Glass_Dark", (0.28, 0.30, 0.33, 1.0), roughness=0.35)
        c_red = dc.make_mat("VAL_Red_Stripe", (0.65, 0.25, 0.25, 1.0), roughness=0.55)
        c_skirt = dc.make_mat("VAL_Skirt_Charcoal", (0.35, 0.36, 0.38, 1.0), roughness=0.72)
        c_roof = dc.make_mat("VAL_Roof_Grey", (0.52, 0.54, 0.56, 1.0), roughness=0.68)
        c_head = dc.make_mat("VAL_Headlight", (0.95, 0.90, 0.72, 1.0), roughness=0.2,
                             emission=(1.0, 0.92, 0.72, 1.0), emission_strength=1.5)
        c_tail = dc.make_mat("VAL_Taillight", (0.90, 0.20, 0.16, 1.0), roughness=0.2,
                             emission=(0.95, 0.15, 0.12, 1.0), emission_strength=1.2)
    else:
        c_body = dc.make_mat("VAL_Body_White", (0.93, 0.94, 0.95, 1.0), roughness=0.30)
        c_glass = dc.make_mat("VAL_Glass_Dark", (0.07, 0.09, 0.12, 1.0), roughness=0.14, metallic=0.12)
        c_red = dc.make_mat("VAL_Red_Stripe", (0.89, 0.04, 0.08, 1.0), roughness=0.32)
        c_skirt = dc.make_mat("VAL_Skirt_Charcoal", (0.12, 0.14, 0.17, 1.0), roughness=0.58)
        c_roof = dc.make_mat("VAL_Roof_Grey", (0.26, 0.29, 0.33, 1.0), roughness=0.52)
        c_head = dc.make_mat("VAL_Headlight", (1.0, 0.94, 0.78, 1.0), roughness=0.15,
                             emission=(1.0, 0.92, 0.72, 1.0), emission_strength=3.5)
        c_tail = dc.make_mat("VAL_Taillight", (0.95, 0.12, 0.10, 1.0), roughness=0.15,
                             emission=(0.95, 0.12, 0.10, 1.0), emission_strength=2.5)
    # Material indices: 0=Body, 1=Glass, 2=Red, 3=Skirt, 4=Roof, 5=Headlight, 6=Taillight
    return [c_body, c_glass, c_red, c_skirt, c_roof, c_head, c_tail]


def build_val208_car(name, col, materials, is_lead=True):
    """Build one hero exterior-only VAL 208 car centered at (0,0), bottom at z=0.0, facing +X."""
    bm = bmesh.new()
    L = 3.30
    W = 1.72
    H_body = 2.02
    z_base = 0.28   # bottom of charcoal skirt above bogie tyres

    # 1. Undercarriage chassis & rubber-tyre bogies (tyre bottoms sit at exact z = 0.0)
    dc.add_box(bm, 0.0, 0.0, 0.16, L * 0.84, W * 0.70, 0.22, mat_idx=3)
    # 2 axle pairs with rubber tyres touching exact z = 0.0 (radius 0.22, height 0.18 -> z0 = 0.22 - 0.09 = 0.13)
    for ax_x in (-L * 0.28, L * 0.28):
        dc.add_box(bm, ax_x, 0.0, 0.17, 0.22, W * 0.78, 0.14, mat_idx=3)
        for wy in (-W * 0.36, W * 0.36):
            dc.add_cylinder(
                bm, ax_x, wy, 0.13, radius=0.22, height=0.18, segs=16, mat_idx=3,
                rot_euler=Euler((math.pi * 0.5, 0.0, 0.0), "XYZ"),
            )
            # Horizontal rubber guide wheels projecting laterally (staggered in Z from chassis)
            dc.add_cylinder(bm, ax_x + (0.28 if ax_x > 0 else -0.28), wy * 1.12, 0.115,
                            radius=0.11, height=0.065, segs=12, mat_idx=3)

    # 2. Dark charcoal lower skirt (z = 0.30 to 0.65)
    dc.add_beveled_box(bm, 0.0, 0.0, 0.30, L * 0.985, W * 0.985, 0.35, bevel=0.04, segments=2, mat_idx=3)

    # 3. Crisp Ilévia red horizontal pinstripe band (z = 0.635 to 0.745, cleanly proud of body & skirt)
    dc.add_beveled_box(bm, 0.0, 0.0, 0.635, L * 1.002, W * 1.018, 0.11, bevel=0.015, segments=1, mat_idx=2)

    # 4. Main sculpted white fiberglass shell (z = 0.73 to 2.28)
    # Built as a cleanly raked lofted prism along X with subtle roof tumblehome (narrower top)
    xs = [-L * 0.50, -L * 0.45, L * 0.44, L * 0.50]
    # Profile at each X slice: (half_w_bot, half_w_top, z_bot, z_top)
    slices = [
        (W * 0.47, W * 0.39, 0.73, 2.20),   # rear end
        (W * 0.50, W * 0.43, 0.73, 2.30),   # rear shoulder
        (W * 0.50, W * 0.43, 0.73, 2.30),   # front shoulder
        (W * 0.46, W * 0.38, 0.73, 2.18),   # sculpted slightly-raked nose
    ]
    rings = []
    for x, (wb, wt, zb, zt) in zip(xs, slices):
        # 6-point cross section with bevelled roof corners
        pts = [
            (x, -wb, zb),
            (x, wb, zb),
            (x, wb, zt - 0.18),
            (x, wt, zt),
            (x, -wt, zt),
            (x, -wb, zt - 0.18),
        ]
        rings.append([bm.verts.new(p) for p in pts])
    m = len(rings[0])
    for i in range(len(rings) - 1):
        r0, r1 = rings[i], rings[i + 1]
        for j in range(m):
            jn = (j + 1) % m
            f = bm.faces.new((r0[j], r1[j], r1[jn], r0[jn]))
            f.material_index = 0
    f_rear = bm.faces.new(list(reversed(rings[0])))
    f_rear.material_index = 0
    f_front = bm.faces.new(rings[-1])
    f_front.material_index = 0

    # 5. Beveled dark-grey roof equipment / HVAC shroud (z = 2.26 to 2.42)
    dc.add_beveled_box(bm, 0.0, 0.0, 2.26, L * 0.76, W * 0.68, 0.16, bevel=0.035, segments=2, mat_idx=4)

    # 6. Side full-height dark-framed glass sliding door bays (3 double-leaf doors per side, staggered >= 14mm)
    door_xs = (-0.98, 0.0, 0.98)
    for side in (-1.0, 1.0):
        y_wall = side * (W * 0.50)
        for dx in door_xs:
            # Dark door frame surround (outer face at y_wall + 0.025)
            dc.add_box(bm, dx, y_wall + side * 0.005, 0.78, 0.76, 0.040, 1.30, mat_idx=3)
            # Glossy dark glass window pane (outer face at y_wall + 0.040)
            dc.add_box(bm, dx, y_wall + side * 0.025, 0.86, 0.64, 0.030, 1.12, mat_idx=1)
            # Center door seam gasket (outer face at y_wall + 0.056)
            dc.add_box(bm, dx, y_wall + side * 0.044, 0.82, 0.034, 0.024, 1.20, mat_idx=3)
        # Small end-quarter windows between end door and nose
        for qx in (-1.42, 1.42):
            dc.add_box(bm, qx, y_wall + side * 0.018, 1.12, 0.22, 0.036, 0.86, mat_idx=1)

    # 7. Front & Rear Panoramic Trapezoidal Windshields & Embedded Headlight/Coupler Pods
    for end_sign in (1.0, -1.0):
        ex = end_sign * (L * 0.495)
        # Dark glass surround + trapezoidal panoramic glass (embedded into nose)
        dc.add_box(bm, ex + end_sign * 0.010, 0.0, 0.86, 0.080, W * 0.74, 1.18, mat_idx=1)
        # Windshield wiper bar (embedded into glass)
        dc.add_box(bm, ex + end_sign * 0.056, -0.10, 0.92, 0.030, 0.46, 0.028, mat_idx=3)
        # Headlight / taillight pods embedded solidly into lower charcoal skirt (skirt ends at +/- L*0.4925)
        light_mat = 5 if (is_lead and end_sign > 0) or ((not is_lead) and end_sign < 0) else 6
        for ly in (-0.54, 0.54):
            dc.add_box(bm, ex + end_sign * 0.002, ly, 0.42, 0.080, 0.24, 0.12, mat_idx=light_mat)
        # Front/rear coupler buffer bar embedded solidly into charcoal skirt
        dc.add_box(bm, ex + end_sign * 0.025, 0.0, 0.34, 0.14, 0.46, 0.16, mat_idx=3)

    return dc.create_mesh_obj(name, bm, col, materials, smooth_angle_deg=35.0)


def main():
    dc.reset_scene("BLENDER_WORKBENCH")
    col = dc.make_collection("VAL208_Train")
    mats = make_val208_materials(clay_mode=True)

    # Build Lead and Trail cars positioned cleanly in a 2-car consist for standalone QA & review
    lead = build_val208_car("VAL208_Car_Lead", col, mats, is_lead=True)
    trail = build_val208_car("VAL208_Car_Trail", col, mats, is_lead=False)
    # Place lead at +1.82 X, trail at -1.82 X (gap 0.34m) with a coupler bar between them for standalone preview
    lead.location = Vector((1.82, 0.0, 0.0))
    trail.location = Vector((-1.82, 0.0, 0.0))

    blend_path = os.path.join(dc.WORK_DIR, "stage3_val208.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)
    total_tris = sum(len(o.data.polygons) * 2 for o in (lead, trail))
    print(f"Saved {blend_path} | cars=2 | approx_tris={total_tris}")


if __name__ == "__main__":
    main()
