"""Headless Blender 5.3 builder for the Littlest Lille Métro Station Diorama.

Exports:
  - lilleMetro/blender/work/lille_station_diorama.blend
  - lilleMetro/src/jsMain/resources/models/lille_station_diorama.glb

Key alignment constants (shared with build_val208.py and Three.js):
  - Plinth base Z = 0.0, street surface Z = 0.72
  - Viaduct deck top (rubber-tyre running surface) Z = 3.55
  - Track centerline Y = +1.15 (Blender Y) -> Three.js Z = -1.15
  - Station platform center X = -0.30, X span = [-3.60, +3.00]
  - PSD sliding door bays centered at X = -2.15, -0.30, +1.55 (matching VAL 208 doors)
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
    brick_dir = os.path.join(C.REF_ASSETS_DIR, "brick")
    conc_dir = os.path.join(C.REF_ASSETS_DIR, "concrete")

    mats = {
        "plinth_dark": C.make_pbr_mat("M_PlinthDark", (0.14, 0.16, 0.19, 1.0), roughness=0.78),
        "plinth_trim": C.make_pbr_mat("M_PlinthTrim", (0.76, 0.72, 0.65, 1.0), roughness=0.72),
        "asphalt": C.make_pbr_mat("M_Asphalt", (0.21, 0.22, 0.25, 1.0), roughness=0.86),
        "sidewalk": C.make_pbr_mat("M_Sidewalk", (0.70, 0.68, 0.63, 1.0), roughness=0.82),
        "road_white": C.make_pbr_mat("M_RoadWhite", (0.92, 0.91, 0.88, 1.0), roughness=0.65),
        "concrete": C.make_textured_pbr_mat(
            "M_ViaductConcrete",
            os.path.join(conc_dir, "preconcrete_wall_001_diffuse.jpg"),
            os.path.join(conc_dir, "preconcrete_wall_001_nor_gl.jpg"),
            os.path.join(conc_dir, "preconcrete_wall_001_rough.jpg"),
            uv_scale=0.35,
            normal_strength=0.6,
        ),
        "concrete_light": C.make_pbr_mat("M_ConcreteLight", (0.86, 0.85, 0.82, 1.0), roughness=0.68),
        "brick_red": C.make_textured_pbr_mat(
            "M_FlemishBrick",
            os.path.join(brick_dir, "red_brick_03_diffuse.jpg"),
            os.path.join(brick_dir, "red_brick_03_nor_gl.jpg"),
            os.path.join(brick_dir, "red_brick_03_rough.jpg"),
            uv_scale=0.55,
            normal_strength=0.65,
        ),
        "brick_warm": C.make_textured_pbr_mat(
            "M_WarmBrick",
            os.path.join(brick_dir, "red_brick_03_diffuse.jpg"),
            os.path.join(brick_dir, "red_brick_03_nor_gl.jpg"),
            os.path.join(brick_dir, "red_brick_03_rough.jpg"),
            uv_scale=0.55,
            tint=(1.0, 0.82, 0.58, 1.0),
            normal_strength=0.60,
        ),
        "ochre_plaster": C.make_pbr_mat("M_OchrePlaster", (0.84, 0.69, 0.46, 1.0), roughness=0.78),
        "roof_slate": C.make_pbr_mat("M_RoofSlate", (0.19, 0.22, 0.27, 1.0), roughness=0.70),
        "roof_terracotta": C.make_pbr_mat("M_RoofTerracotta", (0.68, 0.30, 0.20, 1.0), roughness=0.74),
        "metal_dark": C.make_pbr_mat("M_MetalDark", (0.14, 0.16, 0.19, 1.0), roughness=0.38, metallic=0.72),
        "steel": C.make_pbr_mat("M_Steel", (0.76, 0.78, 0.81, 1.0), roughness=0.30, metallic=0.82),
        "ilevia_red": C.make_pbr_mat("M_IleviaRed", (0.82, 0.05, 0.08, 1.0), roughness=0.34),
        "line1_yellow": C.make_pbr_mat("M_Line1Yellow", (0.95, 0.76, 0.08, 1.0), roughness=0.38),
        "white_sign": C.make_pbr_mat("M_WhiteSign", (0.94, 0.94, 0.92, 1.0), roughness=0.35),
        "glass_bronze": C.make_pbr_mat(
            "M_GlassBronze", (0.62, 0.48, 0.32, 1.0), roughness=0.10, metallic=0.22, alpha=0.38
        ),
        "glass_psd": C.make_pbr_mat(
            "M_GlassPSD", (0.72, 0.84, 0.88, 1.0), roughness=0.10, metallic=0.12, alpha=0.45
        ),
        "window_warm": C.make_pbr_mat(
            "M_WindowWarm",
            (0.98, 0.84, 0.56, 1.0),
            roughness=0.20,
            emission=(1.0, 0.80, 0.45, 1.0),
            emission_strength=1.4,
        ),
        "lamp_glow": C.make_pbr_mat(
            "M_LampGlow",
            (1.0, 0.93, 0.76, 1.0),
            roughness=0.15,
            emission=(1.0, 0.88, 0.62, 1.0),
            emission_strength=2.8,
        ),
        "psd_led": C.make_pbr_mat(
            "M_PsdLed",
            (0.95, 0.76, 0.14, 1.0),
            roughness=0.25,
            emission=(1.0, 0.78, 0.15, 1.0),
            emission_strength=2.2,
        ),
        "clock_gold": C.make_pbr_mat(
            "M_ClockGold",
            (0.92, 0.75, 0.34, 1.0),
            roughness=0.28,
            metallic=0.65,
            emission=(0.95, 0.76, 0.32, 1.0),
            emission_strength=0.6,
        ),
        "wood_trunk": C.make_pbr_mat("M_WoodTrunk", (0.34, 0.24, 0.17, 1.0), roughness=0.88),
        "foliage_green": C.make_pbr_mat("M_FoliageGreen", (0.28, 0.48, 0.26, 1.0), roughness=0.78),
        "foliage_warm": C.make_pbr_mat("M_FoliageWarm", (0.44, 0.57, 0.25, 1.0), roughness=0.78),
        "car_blue": C.make_pbr_mat("M_CarBlue", (0.20, 0.44, 0.68, 1.0), roughness=0.25, metallic=0.30),
        "awning_cream": C.make_pbr_mat("M_AwningCream", (0.95, 0.91, 0.82, 1.0), roughness=0.75),
        "track_dark": C.make_pbr_mat("M_TrackDark", (0.16, 0.17, 0.19, 1.0), roughness=0.85),
    }
    return mats


def build_plinth_and_street(mats, col):
    bm = bmesh.new()
    m_list = [
        mats["plinth_dark"],
        mats["plinth_trim"],
        mats["asphalt"],
        mats["sidewalk"],
        mats["road_white"],
    ]
    # Base plinth slab (Z = 0.0 .. 0.40)
    C.add_box(bm, (0.0, 0.0, 0.20), (13.6, 10.4, 0.40), bevel=0.06, bevel_segs=2, mat_index=0)
    # Stone curb cornice (Z = 0.40 .. 0.64)
    C.add_box(bm, (0.0, 0.0, 0.52), (13.8, 10.6, 0.24), bevel=0.03, bevel_segs=2, mat_index=1)
    # Asphalt street (front strip Y = -5.06 .. -2.02, Z = 0.635 .. 0.72)
    C.add_box(bm, (0.0, -3.54, 0.6775), (13.52, 3.04, 0.085), mat_index=2)
    # Raised plaza & building sidewalk (Y = -2.02 .. +5.08, Z = 0.62 .. 0.76)
    C.add_box(bm, (0.0, 1.53, 0.69), (13.58, 7.10, 0.14), bevel=0.015, bevel_segs=1, mat_index=3)
    # Front narrow curb sidewalk (Y = -5.08 .. -4.74, Z = 0.625 .. 0.76)
    C.add_box(bm, (0.0, -4.91, 0.6925), (13.56, 0.34, 0.135), mat_index=3)

    # Dashed center lane markings (embed into asphalt, top at Z=0.732)
    for ix in range(-5, 6, 2):
        C.add_box(bm, (ix * 1.05, -3.35, 0.722), (0.85, 0.11, 0.020), mat_index=4)

    # Pedestrian crosswalk near station entrance (X = -2.5 .. -1.2)
    for iy in range(5):
        y = -4.35 + iy * 0.46
        C.add_box(bm, (-2.2, y, 0.722), (1.15, 0.22, 0.020), mat_index=4)

    return C.finalize_bmesh_object("SM_Plinth_Street", bm, m_list, collection=col, uv_scale=0.35)


def build_viaduct(mats, col):
    """Precast concrete elevated VAL viaduct spanning X = -6.8 .. +6.8 at Y = +1.15."""
    bm = bmesh.new()
    m_list = [
        mats["concrete"],
        mats["concrete_light"],
        mats["track_dark"],
        mats["white_sign"],
        mats["metal_dark"],
    ]

    # Fluted concrete piers supporting the viaduct (Z = 0.75 .. 3.12)
    for px in (-5.3, 0.0, 5.3):
        # Pier plinth foot
        C.add_box(bm, (px, 1.15, 0.90), (1.25, 1.85, 0.32), bevel=0.03, mat_index=0)
        # Main fluted shaft
        C.add_box(bm, (px, 1.15, 1.98), (0.96, 1.48, 1.90), bevel=0.04, mat_index=0)
        # Pier capital / saddle beam
        C.add_box(bm, (px, 1.15, 2.98), (1.35, 2.15, 0.28), bevel=0.03, mat_index=1)

    # Main precast girder underside (Z = 3.10 .. 3.45, Y = 1.15, width 2.25)
    C.add_box(bm, (0.0, 1.15, 3.275), (13.6, 2.22, 0.35), bevel=0.02, mat_index=0)
    # Track deck base (Z = 3.45 .. 3.55)
    C.add_box(bm, (0.0, 1.15, 3.50), (13.6, 2.30, 0.10), mat_index=2)

    # Twin concrete rubber-tyre running strips (embed into deck, top at Z = 3.57)
    for dy in (-0.38, 0.38):
        C.add_box(bm, (0.0, 1.15 + dy, 3.545), (13.56, 0.28, 0.05), mat_index=1)

    # Twin white-painted steel lateral guide rails (iconic VAL detail!)
    for dy in (-0.64, 0.64):
        C.add_box(bm, (0.0, 1.15 + dy, 3.74), (13.56, 0.06, 0.14), mat_index=3)
        # Support brackets solidly connecting deck (Z=3.50) to guide rail (Z=3.74)
        for bx in range(-6, 7):
            C.add_box(bm, (bx * 1.05, 1.15 + dy, 3.62), (0.08, 0.11, 0.22), mat_index=4)

    # Front & rear concrete parapet walls
    # Rear parapet (full length, Y = +2.24, Z = 3.46 .. 4.35)
    C.add_box(bm, (0.0, 2.24, 3.905), (13.58, 0.18, 0.89), bevel=0.02, mat_index=0)
    # Front parapet ONLY outside station platform X = [-6.8..-3.65] and [+3.05..+6.8]
    C.add_box(bm, (-5.225, 0.06, 3.82), (3.13, 0.18, 0.74), bevel=0.02, mat_index=0)
    C.add_box(bm, (4.925, 0.06, 3.82), (3.73, 0.18, 0.74), bevel=0.02, mat_index=0)

    # Expansion joint ribs along outer viaduct fascia
    for rx in (-6.0, -4.5, 3.8, 5.3):
        C.add_box(bm, (rx, -0.04, 3.55), (0.06, 0.04, 0.72), mat_index=1)

    return C.finalize_bmesh_object("SM_Viaduct", bm, m_list, collection=col, uv_scale=0.4)


def build_station(mats, col):
    """Mini elevated Lille Metro station (Quatre Cantons x Porte d'Arras style)."""
    bm = bmesh.new()
    m_list = [
        mats["brick_red"],      # 0
        mats["concrete_light"], # 1
        mats["metal_dark"],     # 2
        mats["glass_bronze"],   # 3
        mats["glass_psd"],      # 4
        mats["ilevia_red"],     # 5
        mats["line1_yellow"],   # 6
        mats["white_sign"],     # 7
        mats["window_warm"],    # 8
        mats["psd_led"],        # 9
        mats["steel"],          # 10
        mats["sidewalk"],       # 11
    ]

    # 1. Ground-floor red-brick ticket hall (X = -3.4 .. +1.6, Y = -1.15 .. +0.35, Z = 0.75 .. 3.18)
    C.add_box(bm, (-0.90, -0.40, 1.96), (5.00, 1.50, 2.42), bevel=0.02, mat_index=0)
    # Concrete base plinth trim
    C.add_box(bm, (-0.90, -0.40, 0.86), (5.08, 1.58, 0.22), mat_index=1)
    # Glazed front entrance bay (warm glowing interior behind glass)
    C.add_box(bm, (-1.80, -1.16, 1.72), (1.90, 0.05, 1.62), mat_index=8)
    # Entrance door mullions
    for dx in (-2.75, -2.10, -1.50, -0.85):
        C.add_box(bm, (dx, -1.18, 1.72), (0.07, 0.08, 1.66), mat_index=2)
    C.add_box(bm, (-1.80, -1.18, 2.55), (1.98, 0.10, 0.09), mat_index=2)
    # Crisp white station entrance fascia with Ilévia red accent bar
    C.add_box(bm, (-0.90, -1.20, 2.88), (5.12, 0.14, 0.38), bevel=0.015, mat_index=1)
    C.add_box(bm, (-0.90, -1.28, 2.88), (5.00, 0.03, 0.10), mat_index=5)

    # 2. Elevated station platform deck (X = -3.65 .. +3.05, Y = -1.20 .. +0.36, Z = 3.16 .. 3.68)
    C.add_box(bm, (-0.30, -0.42, 3.42), (6.70, 1.56, 0.52), bevel=0.02, mat_index=1)
    # Platform surface tile & tactile yellow edge strip
    C.add_box(bm, (-0.30, -0.42, 3.69), (6.64, 1.50, 0.03), mat_index=11)
    C.add_box(bm, (-0.30, 0.25, 3.71), (6.58, 0.12, 0.015), mat_index=6)

    # 3. External Quatre-Cantons-style metal & glass staircase (X = +1.70 .. +3.75, Y = -1.18 .. -0.32)
    # Stair stringer ramp climbing from Z=0.76 at X=+3.75 to Z=3.68 at X=+1.70
    steps = 14
    for i in range(steps):
        t = i / (steps - 1)
        sx = 3.70 - t * 1.95
        sz = 0.85 + t * 2.75
        C.add_box(bm, (sx, -0.78, sz), (0.24, 0.82, 0.10), mat_index=1)
    # Angled concrete/steel side stringers
    stair_len = math.hypot(2.05, 2.85)
    stair_ang = math.atan2(2.85, -2.05)
    for sy in (-1.20, -0.36):
        C.add_box(
            bm,
            (2.72, sy, 2.22),
            (stair_len, 0.08, 0.26),
            rot_euler=(0.0, -stair_ang, 0.0),
            mat_index=10,
        )
        # Glass balustrade along stairs
        C.add_box(
            bm,
            (2.72, sy, 2.72),
            (stair_len - 0.15, 0.03, 0.58),
            rot_euler=(0.0, -stair_ang, 0.0),
            mat_index=3,
        )
    # Stair landing support column
    C.add_box(bm, (2.65, -0.78, 1.50), (0.24, 0.24, 1.50), mat_index=2)

    # 4. Station canopy & amber-bronze glass curtain wall (Z = 3.68 .. 5.65)
    # Roof slab
    C.add_box(bm, (-0.30, 0.42, 5.68), (6.86, 3.55, 0.24), bevel=0.03, mat_index=1)
    # Recessed warm glowing ceiling light strip over platform
    C.add_box(bm, (-0.30, -0.40, 5.54), (6.10, 0.34, 0.04), mat_index=8)
    # Front glass curtain wall with dark vertical mullions (Y = -1.16)
    C.add_box(bm, (-0.30, -1.16, 4.65), (6.56, 0.04, 1.88), mat_index=3)
    for mx in range(11):
        x = -3.58 + mx * 0.656
        C.add_box(bm, (x, -1.18, 4.65), (0.06, 0.08, 1.94), mat_index=2)
    # Horizontal transoms (slightly prouder in Y to avoid coplanar overlap with mullions)
    for tz in (3.72, 4.66, 5.56):
        C.add_box(bm, (-0.30, -1.18, tz), (6.68, 0.105, 0.07), mat_index=2)

    # End portal pillars framing the viaduct opening
    for ex in (-3.62, 3.02):
        C.add_box(bm, (ex, -0.45, 4.65), (0.18, 1.48, 1.94), mat_index=1)
        C.add_box(bm, (ex, 2.18, 4.65), (0.22, 0.28, 1.94), mat_index=1)

    # 5. Fixed Platform Screen Door (PSD) bulkhead frames along Y = +0.34
    # Three 1.10 m door openings at X = -2.15, -0.30, +1.55
    # Overhead PSD header box with glowing amber/yellow LED status strip
    C.add_box(bm, (-0.30, 0.34, 5.26), (6.50, 0.14, 0.24), mat_index=2)
    C.add_box(bm, (-0.30, 0.26, 5.24), (6.36, 0.02, 0.06), mat_index=9)

    # Fixed glass panels between door bays
    fixed_spans = [(-3.55, -2.72), (-1.58, -0.87), (0.27, 0.98), (2.12, 2.95)]
    for x0, x1 in fixed_spans:
        cx = 0.5 * (x0 + x1)
        w = x1 - x0
        C.add_box(bm, (cx, 0.34, 4.44), (w - 0.06, 0.04, 1.44), mat_index=4)
        C.add_box(bm, (x0, 0.34, 4.44), (0.06, 0.09, 1.50), mat_index=2)
        C.add_box(bm, (x1, 0.34, 4.44), (0.06, 0.09, 1.50), mat_index=2)

    # 6. Station Nameplate + Ilévia M1 badge on front canopy fascia (Y = -1.28, Z = 5.68)
    C.add_box(bm, (-0.30, -1.36, 5.68), (2.40, 0.08, 0.30), bevel=0.015, mat_index=7)
    C.add_box(bm, (-1.28, -1.41, 5.68), (0.28, 0.03, 0.22), mat_index=6)  # M1 Yellow square
    C.add_box(bm, (-0.94, -1.41, 5.68), (0.28, 0.03, 0.22), mat_index=5)  # Red M square

    # 7. Platform benches (2 mini benches)
    for bx in (-1.25, 0.65):
        C.add_box(bm, (bx, -0.92, 4.02), (0.90, 0.30, 0.06), bevel=0.01, mat_index=5)
        for lx in (-0.34, 0.34):
            C.add_box(bm, (bx + lx, -0.92, 3.85), (0.05, 0.24, 0.30), mat_index=2)

    station_ob = C.finalize_bmesh_object("SM_Lille_Station", bm, m_list, collection=col, uv_scale=0.45)

    # 8. Separate animated Platform Screen Door leaves (Left & Right sets for smooth sliding in Three.js)
    bm_l = bmesh.new()
    bm_r = bmesh.new()
    psd_mats = [mats["glass_psd"], mats["metal_dark"], mats["ilevia_red"]]
    for bay_x in (-2.15, -0.30, 1.55):
        # Left leaf centered at bay_x - 0.27
        C.add_box(bm_l, (bay_x - 0.27, 0.30, 4.43), (0.50, 0.03, 1.42), mat_index=0)
        C.add_box(bm_l, (bay_x - 0.03, 0.30, 4.43), (0.04, 0.05, 1.44), mat_index=1)
        C.add_box(bm_l, (bay_x - 0.27, 0.28, 4.45), (0.46, 0.01, 0.06), mat_index=2)
        # Right leaf centered at bay_x + 0.27
        C.add_box(bm_r, (bay_x + 0.27, 0.30, 4.43), (0.50, 0.03, 1.42), mat_index=0)
        C.add_box(bm_r, (bay_x + 0.03, 0.30, 4.43), (0.04, 0.05, 1.44), mat_index=1)
        C.add_box(bm_r, (bay_x + 0.27, 0.28, 4.45), (0.46, 0.01, 0.06), mat_index=2)

    psd_left = C.finalize_bmesh_object("SM_PSD_Leaves_Left", bm_l, psd_mats, collection=col, uv_scale=0.5)
    psd_right = C.finalize_bmesh_object("SM_PSD_Leaves_Right", bm_r, psd_mats, collection=col, uv_scale=0.5)
    return station_ob, psd_left, psd_right


def build_lille_buildings(mats, col):
    """Mini Beffroi corner tower + Flemish red-brick townhouses + corner café."""
    bm = bmesh.new()
    m_list = [
        mats["brick_red"],       # 0
        mats["brick_warm"],      # 1
        mats["concrete_light"],  # 2
        mats["ochre_plaster"],   # 3
        mats["roof_slate"],      # 4
        mats["roof_terracotta"], # 5
        mats["window_warm"],     # 6
        mats["white_sign"],      # 7
        mats["clock_gold"],      # 8
        mats["ilevia_red"],      # 9
        mats["awning_cream"],    # 10
        mats["metal_dark"],      # 11
    ]

    # --- A. Mini Beffroi de Lille (Left-rear hero landmark at X = -5.1, Y = +3.7) ---
    bx, by = -5.15, 3.70
    # Base podium (Z = 0.75 .. 2.75)
    C.add_box(bm, (bx, by, 1.75), (2.35, 2.25, 2.00), bevel=0.02, mat_index=0)
    C.add_box(bm, (bx, by, 2.82), (2.48, 2.38, 0.16), mat_index=2)
    # Main Art Deco brick tower shaft (Z = 2.90 .. 7.10)
    C.add_box(bm, (bx, by, 5.00), (1.68, 1.68, 4.20), bevel=0.02, mat_index=0)
    # Pale concrete Art Deco vertical corner ribs
    for sx in (-0.82, 0.82):
        for sy in (-0.82, 0.82):
            C.add_box(bm, (bx + sx, by + sy, 5.05), (0.20, 0.20, 4.35), mat_index=2)
    # Golden circular clock faces (front -Y and right +X)
    C.add_cylinder(
        bm, (bx, by - 0.86, 5.10), 0.42, 0.42, 0.06, segments=20, rot_euler=(math.pi / 2, 0, 0), mat_index=8
    )
    C.add_cylinder(
        bm, (bx + 0.86, by, 5.10), 0.42, 0.42, 0.06, segments=20, rot_euler=(0, math.pi / 2, 0), mat_index=8
    )
    # Upper belfry crown & stepped lantern spire (Z = 7.10 .. 9.05)
    C.add_box(bm, (bx, by, 7.52), (1.88, 1.88, 0.84), bevel=0.02, mat_index=2)
    C.add_box(bm, (bx, by, 7.52), (1.42, 1.92, 0.44), mat_index=6)  # warm lantern glow
    C.add_box(bm, (bx, by, 8.20), (1.22, 1.22, 0.56), bevel=0.02, mat_index=2)
    C.add_box(bm, (bx, by, 8.68), (0.68, 0.68, 0.42), bevel=0.02, mat_index=0)
    C.add_cylinder(bm, (bx, by, 9.18), 0.05, 0.015, 0.64, segments=8, mat_index=11)

    # --- B. Three Flemish Red-Brick Townhouses (Center-rear, Y = +3.75) ---
    houses = [
        # (cx, width, height, wall_mat, roof_mat)
        (-2.85, 1.85, 4.85, 0, 4),
        (-0.95, 1.90, 5.55, 1, 5),
        (0.95, 1.85, 4.65, 0, 4),
    ]
    for hx, hw, hh, wmat, rmat in houses:
        hy = 3.82
        hd = 2.10
        # Main brick body
        C.add_box(bm, (hx, hy, 0.75 + hh * 0.5), (hw, hd, hh), bevel=0.015, mat_index=wmat)
        # White stone cornice line
        C.add_box(bm, (hx, hy - hd * 0.5 - 0.02, 0.75 + hh), (hw + 0.06, 0.12, 0.10), mat_index=2)
        # Flemish stepped gable (pignon à pas de moineau) on front facade
        steps = 4
        for s in range(steps):
            sw = hw * (1.0 - (s + 0.3) / (steps + 0.6))
            sh = 0.30
            sz = 0.75 + hh + s * 0.27 + sh * 0.5
            C.add_box(bm, (hx, hy - hd * 0.5 + 0.09, sz), (sw, 0.20, sh), mat_index=wmat)
            C.add_box(bm, (hx, hy - hd * 0.5 + 0.09, sz + sh * 0.5), (sw + 0.06, 0.24, 0.05), mat_index=2)
        # Pitched roof behind gable
        roof_h = steps * 0.28
        C.add_box(
            bm,
            (hx - hw * 0.22, hy + 0.08, 0.75 + hh + roof_h * 0.45),
            (hw * 0.62, hd - 0.12, 0.14),
            rot_euler=(0.0, -0.62, 0.0),
            mat_index=rmat,
        )
        C.add_box(
            bm,
            (hx + hw * 0.22, hy + 0.08, 0.75 + hh + roof_h * 0.45),
            (hw * 0.62, hd - 0.12, 0.14),
            rot_euler=(0.0, 0.62, 0.0),
            mat_index=rmat,
        )
        # Brick chimney
        C.add_box(bm, (hx + hw * 0.28, hy + 0.40, 0.75 + hh + roof_h * 0.75), (0.30, 0.30, 0.85), mat_index=0)

        # Warm glowing windows with white sills & lintels (upper floors visible above viaduct)
        floors = 3 if hh > 5.0 else 2
        for fl in range(floors):
            wz = 2.65 + fl * 1.18
            if wz + 0.45 > 0.75 + hh:
                continue
            for wx_off in (-hw * 0.26, hw * 0.26):
                wx = hx + wx_off
                C.add_box(bm, (wx, hy - hd * 0.5 - 0.015, wz), (0.42, 0.04, 0.72), mat_index=6)
                # White window surround/sill
                C.add_box(bm, (wx, hy - hd * 0.5 - 0.035, wz - 0.38), (0.50, 0.07, 0.06), mat_index=7)
                C.add_box(bm, (wx, hy - hd * 0.5 - 0.035, wz + 0.38), (0.50, 0.07, 0.06), mat_index=7)

    # --- C. Right-rear Corner Brasserie / Boulangerie (X = +4.15, Y = +3.65) ---
    cx, cy = 4.15, 3.65
    C.add_box(bm, (cx, cy, 2.75), (3.40, 2.30, 4.00), bevel=0.02, mat_index=3)
    # Dark mansard/slate roof
    C.add_box(bm, (cx, cy, 5.15), (3.20, 2.10, 0.82), bevel=0.18, bevel_segs=2, mat_index=4)
    # Roof dormer window
    C.add_box(bm, (cx, cy - 0.98, 5.15), (0.72, 0.38, 0.54), mat_index=2)
    C.add_box(bm, (cx, cy - 1.18, 5.15), (0.50, 0.04, 0.38), mat_index=6)
    # Upper floor windows
    for wx in (cx - 1.0, cx, cx + 1.0):
        C.add_box(bm, (wx, cy - 1.16, 3.70), (0.54, 0.04, 0.82), mat_index=6)
        C.add_box(bm, (wx, cy - 1.19, 3.28), (0.62, 0.07, 0.06), mat_index=7)
    # Ground-floor warm shopfront + red & cream striped café awning
    C.add_box(bm, (cx, cy - 1.15, 1.65), (2.70, 0.06, 1.38), mat_index=6)
    for i in range(9):
        ax = (cx - 1.28) + i * 0.32
        C.add_box(
            bm,
            (ax, cy - 1.44, 2.36),
            (0.31, 0.74, 0.06),
            rot_euler=(0.35, 0.0, 0.0),
            mat_index=9 if i % 2 == 0 else 10,
        )

    return C.finalize_bmesh_object("SM_Lille_Buildings", bm, m_list, collection=col, uv_scale=0.5)


def build_street_props(mats, col):
    """Iconic Lille Metro 'M' cube pylon sign, trees, streetlamps, bollards, mini car."""
    bm = bmesh.new()
    m_list = [
        mats["white_sign"],    # 0
        mats["ilevia_red"],    # 1
        mats["metal_dark"],    # 2
        mats["lamp_glow"],     # 3
        mats["wood_trunk"],    # 4
        mats["foliage_green"], # 5
        mats["foliage_warm"],  # 6
        mats["car_blue"],      # 7
        mats["glass_psd"],     # 8
    ]

    # 1. Iconic Lille Métro 'M' Cube Pylon Sign (X = -4.65, Y = -1.65)
    px, py = -4.65, -1.65
    C.add_cylinder(bm, (px, py, 1.65), 0.07, 0.07, 1.80, segments=12, mat_index=2)
    C.add_box(bm, (px, py, 2.75), (0.58, 0.58, 0.58), bevel=0.03, mat_index=0)
    # Stylized geometric red 'M' emblem on front (-Y) and sides (+X/-X)
    for side in ("front", "right", "left"):
        if side == "front":
            # Vertical legs + prouder V-bars (avoid coplanar overlap)
            C.add_box(bm, (px - 0.14, py - 0.295, 2.75), (0.07, 0.025, 0.36), mat_index=1)
            C.add_box(bm, (px + 0.14, py - 0.295, 2.75), (0.07, 0.025, 0.36), mat_index=1)
            C.add_box(bm, (px - 0.07, py - 0.302, 2.80), (0.15, 0.032, 0.06), rot_euler=(0, 0.65, 0), mat_index=1)
            C.add_box(bm, (px + 0.07, py - 0.306, 2.80), (0.15, 0.036, 0.06), rot_euler=(0, -0.65, 0), mat_index=1)
        elif side == "right":
            C.add_box(bm, (px + 0.295, py - 0.14, 2.75), (0.025, 0.07, 0.36), mat_index=1)
            C.add_box(bm, (px + 0.295, py + 0.14, 2.75), (0.025, 0.07, 0.36), mat_index=1)
            C.add_box(bm, (px + 0.302, py - 0.07, 2.80), (0.032, 0.15, 0.06), rot_euler=(-0.65, 0, 0), mat_index=1)
            C.add_box(bm, (px + 0.306, py + 0.07, 2.80), (0.036, 0.15, 0.06), rot_euler=(0.65, 0, 0), mat_index=1)
        else:
            C.add_box(bm, (px - 0.295, py - 0.14, 2.75), (0.025, 0.07, 0.36), mat_index=1)
            C.add_box(bm, (px - 0.295, py + 0.14, 2.75), (0.025, 0.07, 0.36), mat_index=1)

    # 2. Streetlamps along front plaza (Z = 0.76 .. 3.05)
    for lx, ly in ((-5.8, -1.78), (-3.1, -1.78), (0.6, -1.78), (4.5, -1.78), (5.8, 1.95)):
        C.add_cylinder(bm, (lx, ly, 1.82), 0.045, 0.032, 2.15, segments=10, mat_index=2)
        C.add_box(bm, (lx, ly - 0.16, 2.86), (0.06, 0.36, 0.05), mat_index=2)
        C.add_icosphere(bm, (lx, ly - 0.30, 2.78), 0.11, subdivisions=2, mat_index=3)

    # 3. Sidewalk safety bollards
    for bx in (-5.2, -3.9, -0.5, 0.2, 1.1, 2.1, 3.2, 4.9):
        C.add_cylinder(bm, (bx, -1.92, 1.04), 0.045, 0.040, 0.56, segments=10, mat_index=2)
        C.add_cylinder(bm, (bx, -1.92, 1.28), 0.046, 0.046, 0.05, segments=10, mat_index=0)

    # 4. Stylized miniature trees framing the diorama
    trees = [
        (-5.85, -0.45, 1.15, 5),
        (-5.90, 2.35, 1.30, 6),
        (5.55, -0.85, 1.20, 5),
        (5.95, 3.80, 1.05, 6),
    ]
    for tx, ty, sc, fmat in trees:
        # Planter ring
        C.add_box(bm, (tx, ty, 0.80), (0.72, 0.72, 0.12), mat_index=2)
        # Tapered trunk
        C.add_cylinder(bm, (tx, ty, 0.85 + 0.75 * sc), 0.10 * sc, 0.06 * sc, 1.50 * sc, segments=10, mat_index=4)
        # Multi-lobe stylized foliage crown
        C.add_icosphere(bm, (tx, ty, 0.85 + 1.75 * sc), 0.62 * sc, subdivisions=2, scale=(1.0, 1.0, 0.88), mat_index=fmat)
        C.add_icosphere(bm, (tx + 0.32 * sc, ty - 0.18 * sc, 0.85 + 1.52 * sc), 0.42 * sc, subdivisions=2, mat_index=5)
        C.add_icosphere(bm, (tx - 0.28 * sc, ty + 0.22 * sc, 0.85 + 1.58 * sc), 0.44 * sc, subdivisions=2, mat_index=6)

    # 5. Cute miniature French hatchback parked on the front street (X = +3.6, Y = -2.75)
    cx, cy = 3.60, -2.78
    # Lower body
    C.add_box(bm, (cx, cy, 1.05), (1.76, 0.82, 0.38), bevel=0.06, bevel_segs=2, mat_index=7)
    # Cabin greenhouse
    C.add_box(bm, (cx + 0.08, cy, 1.34), (0.98, 0.72, 0.30), bevel=0.05, bevel_segs=2, mat_index=8)
    C.add_box(bm, (cx + 0.08, cy, 1.49), (0.86, 0.68, 0.04), bevel=0.015, mat_index=7)
    # 4 Wheels
    for wx in (-0.54, 0.54):
        for wy in (-0.40, 0.40):
            C.add_cylinder(
                bm, (cx + wx, cy + wy, 0.88), 0.17, 0.17, 0.10, segments=14, rot_euler=(math.pi / 2, 0, 0), mat_index=2
            )
    # Headlights & taillights
    for ly in (-0.26, 0.26):
        C.add_box(bm, (cx - 0.88, cy + ly, 1.06), (0.04, 0.14, 0.09), mat_index=3)
        C.add_box(bm, (cx + 0.88, cy + ly, 1.06), (0.04, 0.14, 0.09), mat_index=1)

    return C.finalize_bmesh_object("SM_Street_Props", bm, m_list, collection=col, uv_scale=0.6)


def run(**kwargs):
    C.ensure_dirs()
    C.reset_scene()
    col = C.make_collection("Lille_Station_Diorama")
    mats = build_materials()

    objs = []
    objs.append(build_plinth_and_street(mats, col))
    objs.append(build_viaduct(mats, col))
    station_ob, psd_l, psd_r = build_station(mats, col)
    objs.extend([station_ob, psd_l, psd_r])
    objs.append(build_lille_buildings(mats, col))
    objs.append(build_street_props(mats, col))

    blend_path = os.path.join(C.WORK_DIR, "lille_station_diorama.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)

    glb_path = os.path.join(C.MODELS_DIR, "lille_station_diorama.glb")
    exp = C.export_glb(glb_path, objects=objs)

    summary = {
        "ok": True,
        "blend": blend_path,
        "glb": exp["path"],
        "glb_kb": round(exp["bytes"] / 1024, 1),
        "objects": {
            o.name: {
                "tris": sum(len(p.vertices) - 2 for p in o.data.polygons),
                "dims": [round(d, 2) for d in o.dimensions],
            }
            for o in objs
        },
    }
    print("@@JSON@@" + json.dumps(summary))
    return summary


if __name__ == "__main__":
    run()
