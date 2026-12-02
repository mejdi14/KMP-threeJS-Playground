"""Headless Blender 5.3 builder for the exterior-only mini Lille VAL 208 Metro train.

Exports:
  - lilleMetro/blender/work/val208_metro.blend
  - lilleMetro/src/jsMain/resources/models/val208_metro.glb

Local coordinate conventions:
  - Bottom of rubber tyres sits cleanly at Z = 0.0 (place at Y = 3.57 in Three.js to sit on viaduct).
  - Train runs along X axis (length = 5.90 m, 2 cars of 2.86 m + 0.18 m coupler).
  - Body width = 1.14 m (Y = -0.57 .. +0.57), height = 1.62 m (Z = 0.0 .. 1.62).
  - Exterior-only (no interior furniture); subtle warm glow panes sit behind dark-tinted glass.
"""

import json
import math
import os
import sys
import bpy
import bmesh

sys.path.insert(0, os.path.dirname(__file__))
import common as C


def build_materials():
    return {
        "body_white": C.make_pbr_mat("M_VAL_White", (0.93, 0.94, 0.95, 1.0), roughness=0.26, metallic=0.05),
        "roof_grey": C.make_pbr_mat("M_VAL_RoofGrey", (0.36, 0.39, 0.43, 1.0), roughness=0.45, metallic=0.20),
        "skirt_dark": C.make_pbr_mat("M_VAL_SkirtDark", (0.12, 0.14, 0.17, 1.0), roughness=0.52, metallic=0.25),
        "ilevia_red": C.make_pbr_mat("M_VAL_Red", (0.85, 0.05, 0.08, 1.0), roughness=0.30, metallic=0.05),
        "window_dark": C.make_pbr_mat("M_VAL_Glass", (0.09, 0.12, 0.16, 1.0), roughness=0.10, metallic=0.35),
        "window_glow": C.make_pbr_mat(
            "M_VAL_WindowGlow",
            (0.98, 0.88, 0.65, 1.0),
            roughness=0.18,
            emission=(1.0, 0.85, 0.56, 1.0),
            emission_strength=1.15,
        ),
        "headlight": C.make_pbr_mat(
            "M_VAL_Headlight",
            (1.0, 0.96, 0.85, 1.0),
            roughness=0.10,
            emission=(1.0, 0.94, 0.78, 1.0),
            emission_strength=4.5,
        ),
        "taillight": C.make_pbr_mat(
            "M_VAL_Taillight",
            (1.0, 0.12, 0.10, 1.0),
            roughness=0.15,
            emission=(1.0, 0.10, 0.08, 1.0),
            emission_strength=3.6,
        ),
        "tyre_black": C.make_pbr_mat("M_VAL_Tyre", (0.09, 0.09, 0.10, 1.0), roughness=0.85),
        "metal_frame": C.make_pbr_mat("M_VAL_Frame", (0.20, 0.22, 0.25, 1.0), roughness=0.35, metallic=0.70),
    }


def add_car(bm, cx, is_front_car):
    """Build one sleek VAL 208 car centered at cx (length 2.86 m, width 1.14 m, height 1.62 m)."""
    # Material indices:
    # 0: body_white, 1: roof_grey, 2: skirt_dark, 3: ilevia_red,
    # 4: window_dark, 5: window_glow, 6: headlight, 7: taillight,
    # 8: tyre_black, 9: metal_frame

    car_len = 2.86
    car_w = 1.14

    # 1. Underframe chassis & charcoal lower skirt (Z = 0.24 .. 0.54)
    C.add_box(bm, (cx, 0.0, 0.39), (car_len - 0.04, car_w - 0.04, 0.30), bevel=0.03, bevel_segs=2, mat_index=2)

    # 2. Main white upper fiberglass shell (Z = 0.54 .. 1.54)
    C.add_box(bm, (cx, 0.0, 1.04), (car_len, car_w, 1.00), bevel=0.07, bevel_segs=3, mat_index=0)

    # 3. Recessed bevelled dark-grey roof panel + slim HVAC pods (Z = 1.53 .. 1.62)
    C.add_box(bm, (cx, 0.0, 1.56), (car_len - 0.22, car_w - 0.22, 0.07), bevel=0.02, mat_index=1)
    for hx in (-0.65, 0.65):
        C.add_box(bm, (cx + hx, 0.0, 1.60), (0.52, 0.62, 0.05), bevel=0.015, mat_index=1)

    # 4. Crisp Ilévia red horizontal accent stripe wrapping sides (Z = 0.57)
    for sy in (-1.0, 1.0):
        C.add_box(bm, (cx, sy * (car_w * 0.5 - 0.004), 0.57), (car_len - 0.16, 0.036, 0.058), mat_index=3)

    # 5. Side dark-framed windows & 2 full-height sliding door bays per side
    for sy in (-1.0, 1.0):
        # Continuous dark window band (embeds cleanly into body, protrudes to 0.57 + 0.012)
        C.add_box(bm, (cx, sy * (car_w * 0.5 - 0.008), 1.14), (car_len - 0.24, 0.040, 0.56), mat_index=4)
        # Warm glowing exterior window panes (staggered out to 0.57 + 0.020, clear of door frames)
        for wx, ww in ((-0.94, 0.38), (0.0, 0.42), (0.94, 0.38)):
            C.add_box(bm, (cx + wx, sy * (car_w * 0.5 + 0.008), 1.14), (ww, 0.024, 0.42), mat_index=5)
        # Two full-height sliding door frames (staggered out to 0.57 + 0.016, non-overlapping with window panes)
        for dx in (-0.48, 0.48):
            C.add_box(bm, (cx + dx, sy * (car_w * 0.5 - 0.004), 0.94), (0.44, 0.040, 0.94), mat_index=9)
            C.add_box(bm, (cx + dx, sy * (car_w * 0.5 + 0.012), 1.12), (0.34, 0.022, 0.46), mat_index=5)
            # Center door seam bar (protrudes cleanly to 0.57 + 0.028)
            C.add_box(bm, (cx + dx, sy * (car_w * 0.5 + 0.018), 0.94), (0.022, 0.020, 0.92), mat_index=2)

    # 6. Iconic VAL 208 Nose (outer end of each car)
    nose_dir = -1.0 if is_front_car else 1.0
    nose_x = cx + nose_dir * (car_len * 0.5)

    # Large panoramic dark-tinted trapezoidal windshield (embeds into nose shell)
    C.add_box(
        bm,
        (nose_x + nose_dir * 0.004, 0.0, 1.08),
        (0.045, 0.86, 0.74),
        bevel=0.008,
        mat_index=4,
    )
    # Subtle warm cabin reflection tint inside windshield (protrudes +10 mm beyond frame)
    C.add_box(
        bm,
        (nose_x + nose_dir * 0.024, 0.0, 1.10),
        (0.022, 0.72, 0.56),
        mat_index=5,
    )
    # Red accent stripe right beneath the windshield (embeds solidly into nose shell)
    C.add_box(
        bm,
        (nose_x + nose_dir * 0.002, 0.0, 0.64),
        (0.044, 0.94, 0.062),
        mat_index=3,
    )
    # Lower bumper housing
    C.add_box(
        bm,
        (nose_x + nose_dir * 0.032, 0.0, 0.42),
        (0.12, 0.98, 0.24),
        bevel=0.025,
        mat_index=2,
    )
    # Headlights (front car -X) or Taillights (rear car +X)
    light_mat = 6 if is_front_car else 7
    for ly in (-0.34, 0.34):
        C.add_box(
            bm,
            (nose_x + nose_dir * 0.088, ly, 0.47),
            (0.032, 0.16, 0.08),
            mat_index=light_mat,
        )

    # 7. Rubber-tyre bogies & horizontal VAL guide wheels (bottom of tyres at Z = 0.0!)
    tyre_r = 0.17
    for bx in (-0.86, 0.86):
        # Axle beam
        C.add_box(bm, (cx + bx, 0.0, tyre_r + 0.04), (0.28, 0.76, 0.12), mat_index=9)
        # Main vertical rubber tyres (gauge Y = ±0.38 matching viaduct running strips!)
        for ty in (-0.38, 0.38):
            C.add_cylinder(
                bm,
                (cx + bx, ty, tyre_r),
                tyre_r,
                tyre_r,
                0.13,
                segments=16,
                rot_euler=(math.pi / 2, 0.0, 0.0),
                mat_index=8,
            )
        # Horizontal rubber guide wheels reaching toward the white lateral guide rails
        for gy in (-0.54, 0.54):
            C.add_cylinder(
                bm,
                (cx + bx, gy, 0.22),
                0.085,
                0.085,
                0.05,
                segments=12,
                mat_index=8,
            )


def run(**kwargs):
    C.ensure_dirs()
    C.reset_scene()
    col = C.make_collection("VAL208_Metro")
    mats = build_materials()
    m_list = [
        mats["body_white"],  # 0
        mats["roof_grey"],   # 1
        mats["skirt_dark"],  # 2
        mats["ilevia_red"],  # 3
        mats["window_dark"], # 4
        mats["window_glow"], # 5
        mats["headlight"],   # 6
        mats["taillight"],   # 7
        mats["tyre_black"],  # 8
        mats["metal_frame"], # 9
    ]

    bm = bmesh.new()
    # Two-car VAL 208 trainset: Car A at -1.52, Car B at +1.52 (total length ~5.90 m)
    add_car(bm, -1.52, is_front_car=True)
    add_car(bm, 1.52, is_front_car=False)

    # Inter-car coupler & rubber bellows diaphragm (X = -0.10 .. +0.10)
    C.add_box(bm, (0.0, 0.0, 0.42), (0.24, 0.36, 0.14), mat_index=9)
    C.add_box(bm, (0.0, 0.0, 0.96), (0.22, 0.78, 0.86), bevel=0.03, mat_index=2)

    train_ob = C.finalize_bmesh_object("SM_VAL208_Metro", bm, m_list, collection=col, uv_scale=1.0)

    blend_path = os.path.join(C.WORK_DIR, "val208_metro.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)

    glb_path = os.path.join(C.MODELS_DIR, "val208_metro.glb")
    exp = C.export_glb(glb_path, objects=[train_ob])

    summary = {
        "ok": True,
        "blend": blend_path,
        "glb": exp["path"],
        "glb_kb": round(exp["bytes"] / 1024, 1),
        "tris": sum(len(p.vertices) - 2 for p in train_ob.data.polygons),
        "dims": [round(d, 2) for d in train_ob.dimensions],
    }
    print("@@JSON@@" + json.dumps(summary))
    return summary


if __name__ == "__main__":
    run()
