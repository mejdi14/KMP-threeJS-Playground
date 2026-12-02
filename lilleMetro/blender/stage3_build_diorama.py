"""Stage 3 — Hero Hard-Surface & Organic Props Pass for 'Littlest Lille' (Concept D).

Builds the fully detailed diorama in headless Blender 5.3 with clean material slots
ready for Stage 4 (2D graphic signage atlas) and Stage 5 (Cycles AO/curvature baking):
- Plinth_And_Street (beveled plinth z=0.0, curbs, sidewalks, bollards)
- Viaduct_Loop (U-girder, expansion ribs, rubber-tyre pads, cable trench, white guide rails, bollards, 10 fluted piers)
- Station_QuatreCantons + animatable PSD_Door_L0..3 / PSD_Door_R0..3
- Beffroi_Lille (Art Deco ribs, 4 clock faces with hands, stepped lantern spire, rear annex)
- Flemish_Townhouses (3 stepped-gable houses, multi-pane windows, dormers, chimneys, gutters, drainpipes, poster frames)
- Corner_Estaminet (chamfered corner café/boulangerie, awnings, flower boxes, rooftop AC units & ducts)
- Street_Props (Friterie kiosk, stylized Citroën 2CV, V'Lille 5-bike dock, café tables/chairs, streetlamps, catenary wires)
- Preview placement of hero 2-car VAL 208 on the front-left viaduct loop

Run:
  /opt/homebrew/bin/blender -b --factory-startup --python-exit-code 1 -P lilleMetro/blender/stage3_build_diorama.py
"""

import math
import os
import sys
import bpy
import bmesh
from mathutils import Vector, Matrix, Euler

sys.path.insert(0, os.path.dirname(__file__))
import diorama_core as dc
import stage3_build_val208 as val_mod


def build_stage3_palette(clay_preview=True):
    """Material palette with semantic slots so Stage 4/5 can upgrade shaders cleanly."""
    if clay_preview:
        # Cohesive warm clay tones with subtle value separation so every hard-surface detail reads clearly
        return {
            "plinth": dc.make_mat("M_Plinth", (0.52, 0.50, 0.48, 1.0), 0.85),
            "asphalt": dc.make_mat("M_Asphalt", (0.42, 0.42, 0.44, 1.0), 0.88),
            "sidewalk": dc.make_mat("M_Sidewalk", (0.68, 0.65, 0.61, 1.0), 0.85),
            "concrete": dc.make_mat("M_Concrete", (0.76, 0.74, 0.70, 1.0), 0.82),
            "concrete_dark": dc.make_mat("M_Concrete_Dark", (0.58, 0.56, 0.53, 1.0), 0.85),
            "guide_rail": dc.make_mat("M_GuideRail_White", (0.90, 0.90, 0.89, 1.0), 0.45),
            "brick": dc.make_mat("M_Brick_Red", (0.68, 0.48, 0.42, 1.0), 0.82),
            "brick_alt": dc.make_mat("M_Brick_Warm", (0.74, 0.54, 0.45, 1.0), 0.82),
            "limestone": dc.make_mat("M_Limestone", (0.84, 0.80, 0.73, 1.0), 0.78),
            "slate": dc.make_mat("M_Slate_Roof", (0.36, 0.38, 0.43, 1.0), 0.72),
            "wood_dark": dc.make_mat("M_Wood_Dark", (0.44, 0.34, 0.28, 1.0), 0.72),
            "frame_white": dc.make_mat("M_Frame_White", (0.88, 0.87, 0.84, 1.0), 0.55),
            "metal_dark": dc.make_mat("M_Metal_Dark", (0.30, 0.32, 0.35, 1.0), 0.45, metallic=0.5),
            "copper": dc.make_mat("M_Copper", (0.58, 0.46, 0.38, 1.0), 0.45, metallic=0.6),
            "glass_bronze": dc.make_mat("M_Glass_Bronze", (0.54, 0.44, 0.32, 1.0), 0.22, metallic=0.15),
            "glass_win": dc.make_mat("M_Glass_Window", (0.34, 0.38, 0.42, 1.0), 0.20, metallic=0.1),
            "glass_psd": dc.make_mat("M_Glass_PSD", (0.62, 0.70, 0.74, 1.0), 0.18, alpha=0.55),
            "gold": dc.make_mat("M_Clock_Gold", (0.85, 0.72, 0.42, 1.0), 0.38, metallic=0.4),
            "awning_red": dc.make_mat("M_Awning_Red", (0.72, 0.36, 0.32, 1.0), 0.82),
            "awning_cream": dc.make_mat("M_Awning_Cream", (0.88, 0.84, 0.76, 1.0), 0.82),
            "foliage": dc.make_mat("M_Foliage", (0.44, 0.56, 0.40, 1.0), 0.80),
            "flower": dc.make_mat("M_Flower_Red", (0.80, 0.36, 0.34, 1.0), 0.75),
            "car_blue": dc.make_mat("M_Car_Blue", (0.46, 0.58, 0.68, 1.0), 0.40),
            "car_cream": dc.make_mat("M_Car_Cream", (0.86, 0.84, 0.76, 1.0), 0.42),
            "sign_panel": dc.make_mat("M_Sign_Panel", (0.86, 0.82, 0.74, 1.0), 0.55),
            "lamp_glow": dc.make_mat("M_Lamp_Glow", (0.98, 0.90, 0.72, 1.0), 0.20,
                                     emission=(1.0, 0.88, 0.62, 1.0), emission_strength=1.2),
        }
    return {}


# ---------------------------------------------------------------------------
# 1. Plinth & Street
# ---------------------------------------------------------------------------
def build_plinth_and_street(col, pal):
    mats = [pal["plinth"], pal["asphalt"], pal["sidewalk"], pal["metal_dark"]]
    bm = bmesh.new()

    # Outer plinth slab: X in [-11.4, +12.8], Y in [-11.4, +11.4], z = 0.0 to 0.85
    pts_outer = [p + Vector((0.7, 0.0)) for p in dc.rounded_rect_points(12.1, 11.4, 2.6, 14, 2)]
    pts_base = [p + Vector((0.7, 0.0)) for p in dc.rounded_rect_points(11.95, 11.25, 2.5, 14, 2)]
    # Stepped chamfered lower plinth skirt (z = 0.0 to 0.14 -> z = 0.14 to 0.85)
    dc.add_extruded_poly(bm, pts_base, 0.0, 0.14, mat_idx=0, top_mat_idx=0)
    dc.add_extruded_poly(bm, pts_outer, 0.14, dc.STREET_Z, mat_idx=0, top_mat_idx=1)

    # Raised inner building island sidewalk (z = 0.85 to 1.02)
    pts_inner = dc.rounded_rect_points(6.65, 6.65, 1.45, 10, 2)
    dc.add_extruded_poly(bm, pts_inner, dc.STREET_Z - 0.02, dc.SIDEWALK_Z, mat_idx=2, top_mat_idx=2)

    # Station-side sidewalk along +X (z = 0.85 to 1.02)
    dc.add_beveled_box(bm, 9.95, 0.6, dc.STREET_Z - 0.02, 4.9, 11.5, 0.19, bevel=0.04, segments=1, mat_idx=2)
    # Outer corner sidewalks at (-X, -Y) and front-right (+X, -Y)
    dc.add_beveled_box(bm, -8.8, -8.8, dc.STREET_Z - 0.02, 4.3, 4.3, 0.19, bevel=0.04, segments=1, mat_idx=2)
    dc.add_beveled_box(bm, 6.8, -9.6, dc.STREET_Z - 0.02, 5.4, 2.4, 0.19, bevel=0.04, segments=1, mat_idx=2)

    # French street bollards along front sidewalks
    bollard_pts = [
        (4.4, -8.6), (5.3, -8.6), (6.2, -8.6), (7.1, -8.6), (8.0, -8.6),
        (7.7, -4.6), (7.7, -3.6), (7.7, -2.6),
        (-6.9, -7.2), (-6.9, -8.2), (-6.9, -9.2),
    ]
    for bx, by in bollard_pts:
        dc.add_cylinder(bm, bx, by, dc.SIDEWALK_Z - 0.02, 0.055, 0.72, segs=8, mat_idx=3)
        dc.add_cylinder(bm, bx, by, dc.SIDEWALK_Z + 0.68, 0.072, 0.07, segs=8, mat_idx=3)

    return dc.create_mesh_obj("Plinth_And_Street", bm, col, mats, smooth_angle_deg=35.0)


# ---------------------------------------------------------------------------
# 2. Continuous Elevated VAL Viaduct Loop + Guide Rails + Fluted Piers
# ---------------------------------------------------------------------------
def build_viaduct_loop(col, pal):
    mats = [pal["concrete"], pal["concrete_dark"], pal["guide_rail"], pal["metal_dark"]]
    bm = bmesh.new()
    pts = dc.rounded_rect_points(dc.TRACK_HX, dc.TRACK_HY, dc.TRACK_R, segs_per_arc=24, segs_per_straight=10)
    n = len(pts)

    # 1. Main U-girder with recessed central trench & raised rubber-tyre running pads
    # Cross-section (offset_from_centerline, z)
    profile = [
        (-1.15, 4.25),   # inner soffit chamfer
        (1.15, 4.25),    # outer soffit chamfer
        (1.56, 4.65),    # outer lower wall
        (1.56, 5.66),    # outer parapet outer top
        (1.34, 5.66),    # outer parapet inner top
        (1.34, 4.85),    # outer running pad edge
        (0.42, 4.85),    # central trench outer rim
        (0.36, 4.66),    # central trench outer floor
        (-0.36, 4.66),   # central trench inner floor
        (-0.42, 4.85),   # central trench inner rim
        (-1.34, 4.85),   # inner running pad edge
        (-1.34, 5.66),   # inner parapet inner top
        (-1.56, 5.66),   # inner parapet outer top
        (-1.56, 4.65),   # inner lower wall
    ]
    m = len(profile)
    rings = []
    out_normals = []
    for i in range(n):
        p_prev = pts[(i - 1) % n]
        p_curr = pts[i]
        p_next = pts[(i + 1) % n]
        tan = ((p_curr - p_prev).normalized() + (p_next - p_curr).normalized()).normalized()
        out_n = Vector((tan.y, -tan.x))
        out_normals.append((tan, out_n))
        rings.append([bm.verts.new((p_curr.x + out_n.x * off, p_curr.y + out_n.y * off, z)) for off, z in profile])

    for i in range(n):
        r0, r1 = rings[i], rings[(i + 1) % n]
        for j in range(m):
            jn = (j + 1) % m
            f = bm.faces.new((r0[j], r1[j], r1[jn], r0[jn]))
            # Running pads & trench get concrete_dark (idx 1), girder & parapets get concrete (idx 0)
            f.material_index = 1 if j in (5, 6, 7, 8, 9) else 0

    # 2. Twin white-painted steel lateral guide rails along the entire loop
    rail_prof = [(-0.045, 5.02), (0.045, 5.02), (0.045, 5.20), (-0.045, 5.20)]
    for side_off in (-1.22, 1.22):
        r_rings = []
        for i in range(n):
            p_curr = pts[i]
            _, out_n = out_normals[i]
            r_rings.append([
                bm.verts.new((p_curr.x + out_n.x * (side_off + ro), p_curr.y + out_n.y * (side_off + ro), rz))
                for ro, rz in rail_prof
            ])
        for i in range(n):
            r0, r1 = r_rings[i], r_rings[(i + 1) % n]
            for j in range(4):
                jn = (j + 1) % 4
                f = bm.faces.new((r0[j], r1[j], r1[jn], r0[jn]))
                f.material_index = 2

    # 3. Precast concrete vertical joint ribs & rounded white trackside sensor bollards
    loop_len = dc.track_loop_length()
    num_joints = 28
    for k in range(num_joints):
        s = k * (loop_len / num_joints)
        pos, tan = dc.sample_track_loop(s)
        ang = math.atan2(tan.y, tan.x)
        out_n = Vector((tan.y, -tan.x))
        # Subtle outer precast joint pilaster rib
        rib_p = pos + out_n * 1.57
        dc.add_box(bm, rib_p.x, rib_p.y, 4.66, 0.08, 0.06, 0.98, mat_idx=1, rot_z=ang)
        # White lateral rail bracket tie into parapet
        for side_s in (-1.28, 1.28):
            bp = pos + out_n * side_s
            dc.add_box(bm, bp.x, bp.y, 4.83, 0.10, 0.14, 0.24, mat_idx=3, rot_z=ang)
        # Rounded white VAL trackside sensor bollard every 2nd joint on outer parapet
        if k % 2 == 0 and not (pos.x > 7.5 and -3.5 < pos.y < 4.5):
            bol_p = pos + out_n * 1.45
            dc.add_cylinder(bm, bol_p.x, bol_p.y, 5.64, 0.085, 0.24, segs=10, mat_idx=2)
            dc.add_cone(bm, bol_p.x, bol_p.y, 5.87, 0.085, 0.04, 0.08, segs=10, mat_idx=2)

    # 4. 10 Fluted Precast Concrete Piers (Porte d'Arras style)
    pier_positions = [
        (-5.0, -8.6), (-0.8, -8.6), (4.8, -8.6),
        (-8.6, -4.4), (-8.6, 0.2), (-8.6, 4.6),
        (-4.4, 8.6), (0.0, 8.6), (4.4, 8.6),
        (8.6, 5.4),
    ]
    for px, py in pier_positions:
        # Chamfered plinth foot seated at z = 0.82
        dc.add_beveled_box(bm, px, py, 0.82, 1.38, 1.38, 0.36, bevel=0.05, segments=1, mat_idx=1)
        # Main column shaft
        dc.add_beveled_box(bm, px, py, 1.15, 1.02, 1.02, 2.78, bevel=0.04, segments=1, mat_idx=0)
        # Vertical fluting ribs on all 4 sides of pier
        for d in (-0.30, 0.0, 0.30):
            dc.add_box(bm, px + d, py - 0.52, 1.20, 0.09, 0.05, 2.65, mat_idx=1)
            dc.add_box(bm, px + d, py + 0.52, 1.20, 0.09, 0.05, 2.65, mat_idx=1)
            dc.add_box(bm, px - 0.52, py + d, 1.20, 0.05, 0.09, 2.65, mat_idx=1)
            dc.add_box(bm, px + 0.52, py + d, 1.20, 0.05, 0.09, 2.65, mat_idx=1)
        # Flared pier capital embedded into girder soffit (z = 3.88 to 4.36)
        dc.add_beveled_box(bm, px, py, 3.88, 1.72, 1.72, 0.48, bevel=0.06, segments=1, mat_idx=0)

    return dc.create_mesh_obj("Viaduct_Loop", bm, col, mats, smooth_angle_deg=35.0)


# ---------------------------------------------------------------------------
# 3. Elevated Quatre Cantons Station + Animatable Platform Screen Doors
# ---------------------------------------------------------------------------
def build_station(col, pal):
    mats = [
        pal["brick"], pal["concrete"], pal["glass_bronze"], pal["metal_dark"],
        pal["limestone"], pal["glass_psd"], pal["lamp_glow"], pal["sign_panel"],
    ]
    bm = bmesh.new()
    y_mid = 0.4
    st_len = 7.6

    # Ground-floor red-brick base & lobby (seated into sidewalk at z = 0.98, strictly outside viaduct parapet X=10.16)
    dc.add_box(bm, 7.15, y_mid, 0.98, 0.78, st_len, 3.30, mat_idx=0)
    dc.add_box(bm, 10.75, y_mid, 0.98, 1.15, st_len, 3.68, mat_idx=0)
    dc.add_box(bm, 8.85, y_mid, 0.98, 2.55, 6.2, 3.25, mat_idx=0)
    # Limestone plinth band around outer station base (proud by 40mm)
    dc.add_box(bm, 10.75, y_mid, 0.98, 1.24, st_len + 0.08, 0.42, mat_idx=4)
    # Recessed ground-level entrance doors on south face (Y = -2.72)
    for dx in (8.15, 9.15):
        dc.add_box(bm, dx, -2.72, 1.00, 0.78, 0.14, 2.15, mat_idx=3)
        dc.add_box(bm, dx, -2.78, 1.12, 0.64, 0.08, 1.92, mat_idx=2)

    # Platform slab strictly outside viaduct parapet (X in [10.20, 11.45], z = 4.64 to 4.96)
    dc.add_box(bm, 10.82, y_mid, 4.64, 1.25, st_len, 0.32, mat_idx=1)

    # Upper bronze-amber glass curtain-wall gallery (outer + inner walls, open ends for VAL train)
    # Outer glass pane (X = 11.18) + aluminum mullions & horizontal transoms (staggered >= 15mm)
    dc.add_box(bm, 11.18, y_mid, 4.96, 0.08, st_len - 0.36, 2.86, mat_idx=2)
    for my in (-3.2, -2.15, -1.1, 0.0, 1.1, 2.15, 3.2):
        dc.add_box(bm, 11.28, y_mid + my, 4.96, 0.12, 0.10, 2.88, mat_idx=3)
    for mz in (5.92, 6.90):
        dc.add_box(bm, 11.24, y_mid, mz, 0.08, st_len - 0.30, 0.08, mat_idx=3)
    # Inner glass wall (X = 6.92, strictly inside viaduct inner parapet X=7.04) + mullions
    dc.add_box(bm, 6.92, y_mid, 4.96, 0.08, st_len - 0.36, 2.86, mat_idx=2)
    for my in (-3.2, -2.15, -1.1, 0.0, 1.1, 2.15, 3.2):
        dc.add_box(bm, 6.84, y_mid + my, 4.96, 0.10, 0.10, 2.88, mat_idx=3)

    # White concrete overhanging roof fascia with recessed cornice & warm under-canopy light strip
    dc.add_beveled_box(bm, 9.10, y_mid, 7.82, 4.86, st_len + 0.62, 0.72, bevel=0.05, segments=1, mat_idx=4)
    # Roof gravel/membrane recessed cap
    dc.add_box(bm, 9.10, y_mid, 8.54, 4.30, st_len + 0.10, 0.12, mat_idx=1)
    # Warm glowing overhead platform light strip under roof soffit
    dc.add_box(bm, 10.65, y_mid, 7.68, 0.36, st_len - 0.80, 0.12, mat_idx=6)

    # End portal frames (north & south) with station nameplate fascia panel (staggered depths to prevent coplanar faces)
    for ye in (y_mid - st_len * 0.5, y_mid + st_len * 0.5):
        dc.add_box(bm, 6.90, ye, 4.64, 0.38, 0.36, 3.16, mat_idx=4)
        dc.add_box(bm, 11.30, ye, 4.64, 0.38, 0.36, 3.16, mat_idx=4)
        dc.add_box(bm, 9.10, ye, 7.50, 4.54, 0.44, 0.30, mat_idx=4)
    # Station nameplate panel on south portal fascia (Stage 4 texture target)
    dc.add_box(bm, 9.10, y_mid - st_len * 0.5 - 0.25, 7.54, 2.80, 0.06, 0.24, mat_idx=7)

    # Fixed Platform Screen Door (PSD) bulkhead frame along track edge (X = 10.26, clear of viaduct parapet!)
    dc.add_box(bm, 10.26, y_mid, 7.05, 0.16, st_len - 0.34, 0.24, mat_idx=3)
    dc.add_box(bm, 10.34, y_mid, 7.12, 0.06, st_len - 0.50, 0.08, mat_idx=6)
    door_centers_y = [-2.25, -0.75, 0.75, 2.25]
    pier_ys = [-3.35, -1.50, 0.0, 1.50, 3.35]
    for py in pier_ys:
        dc.add_box(bm, 10.26, y_mid + py, 4.96, 0.14, 0.36, 2.09, mat_idx=3)

    # External angled metal/glass staircase along outer +X face
    stair_x = 11.88
    # Upper landing & support column
    dc.add_box(bm, stair_x, 3.60, 4.64, 1.20, 1.38, 0.32, mat_idx=1)
    dc.add_box(bm, stair_x + 0.45, 4.10, 0.98, 0.22, 0.22, 3.70, mat_idx=3)
    # 18 crisp stair treads (non-overlapping in Y) + inclined side stringers + glass balustrade + handrails
    steps = 18
    y_top, y_bot = 2.95, -2.65
    z_top, z_bot = 4.86, 1.00
    step_dy = abs(y_top - y_bot) / steps
    for i in range(steps):
        t0 = i / steps
        t1 = (i + 1) / steps
        ym = y_top + (y_bot - y_top) * (t0 + t1) * 0.5
        zm = z_top + (z_bot - z_top) * t1
        dc.add_box(bm, stair_x, ym, max(0.98, zm - 0.24), 1.00, step_dy - 0.012, 0.24, mat_idx=1)

    for sx_off in (-0.52, 0.52):
        # Stringer beam + glass balustrade + top metal handrail
        for z_off0, z_off1, thick, m_idx in [
            (-0.18, 0.10, 0.08, 3),    # steel stringer
            (0.08, 0.94, 0.035, 5),    # glass balustrade
            (0.92, 1.02, 0.07, 3),     # top metal handrail
        ]:
            ht = thick * 0.5
            v = [
                bm.verts.new((stair_x + sx_off - ht, y_bot, z_bot + z_off0)),
                bm.verts.new((stair_x + sx_off + ht, y_bot, z_bot + z_off0)),
                bm.verts.new((stair_x + sx_off - ht, y_top, z_top + z_off0)),
                bm.verts.new((stair_x + sx_off + ht, y_top, z_top + z_off0)),
                bm.verts.new((stair_x + sx_off - ht, y_bot, z_bot + z_off1)),
                bm.verts.new((stair_x + sx_off + ht, y_bot, z_bot + z_off1)),
                bm.verts.new((stair_x + sx_off - ht, y_top, z_top + z_off1)),
                bm.verts.new((stair_x + sx_off + ht, y_top, z_top + z_off1)),
            ]
            fs = [
                bm.faces.new((v[0], v[1], v[5], v[4])),
                bm.faces.new((v[3], v[2], v[6], v[7])),
                bm.faces.new((v[0], v[2], v[6], v[4])),
                bm.faces.new((v[3], v[1], v[5], v[7])),
                bm.faces.new((v[4], v[5], v[7], v[6])),
                bm.faces.new((v[1], v[0], v[2], v[3])),
            ]
            for f in fs:
                f.material_index = m_idx

    # Iconic Lille M / M1 Cube Pylon at (11.30, 5.20)
    px, py = 11.30, 5.20
    dc.add_beveled_box(bm, px, py, 0.98, 1.48, 1.48, 0.34, bevel=0.04, segments=1, mat_idx=1)  # plinth collar
    dc.add_beveled_box(bm, px, py, 1.30, 1.34, 1.34, 6.05, bevel=0.06, segments=2, mat_idx=4)  # white shaft
    dc.add_beveled_box(bm, px, py, 7.30, 1.42, 1.42, 0.18, bevel=0.04, segments=1, mat_idx=1)  # cap
    # Raised sign panels on front (-Y) and right (+X) upper faces of pylon (Stage 4 texture target)
    dc.add_box(bm, px, py - 0.68, 5.55, 0.96, 0.04, 1.45, mat_idx=7)
    dc.add_box(bm, px + 0.68, py, 5.55, 0.04, 0.96, 1.45, mat_idx=7)

    station_ob = dc.create_mesh_obj("Station_QuatreCantons", bm, col, mats, smooth_angle_deg=35.0)

    # Separate Animatable Platform Screen Door Leaves (4 pairs -> 8 named objects)
    psd_mats = [pal["metal_dark"], pal["glass_psd"]]
    psd_obs = []
    for idx, dy in enumerate(door_centers_y):
        cy = y_mid + dy
        for side_label, sign in (("L", -1.0), ("R", 1.0)):
            bm_d = bmesh.new()
            # Centered locally at (0,0,0), placed in world via object location for effortless Three.js animation
            dc.add_box(bm_d, 0.0, 0.0, 0.0, 0.07, 0.46, 2.08, mat_idx=0)
            dc.add_box(bm_d, 0.0, 0.0, 0.14, 0.09, 0.36, 1.78, mat_idx=1)
            ob_d = dc.create_mesh_obj(f"PSD_Door_{side_label}{idx}", bm_d, col, psd_mats)
            ob_d.location = Vector((10.26, cy + sign * 0.24, 4.97))
            psd_obs.append(ob_d)

    return [station_ob] + psd_obs


# ---------------------------------------------------------------------------
# 4. Art Deco Beffroi de l'Hôtel de Ville de Lille + Rear Annex
# ---------------------------------------------------------------------------
def build_beffroi(col, pal):
    mats = [pal["brick"], pal["limestone"], pal["slate"], pal["gold"], pal["metal_dark"], pal["glass_win"], pal["frame_white"]]
    bm = bmesh.new()
    bx, by = -4.2, 1.1

    # Stepped Art Deco base hall (seated at z = 0.98)
    dc.add_beveled_box(bm, bx, by, 0.98, 4.25, 4.25, 0.55, bevel=0.05, segments=1, mat_idx=1)
    dc.add_box(bm, bx, by, 1.50, 4.00, 4.00, 2.75, mat_idx=0)
    # Base limestone entrance arch surround on -Y face
    dc.add_box(bm, bx, by - 2.02, 1.00, 1.45, 0.22, 2.40, mat_idx=1)
    dc.add_box(bm, bx, by - 2.08, 1.00, 0.95, 0.14, 1.95, mat_idx=4)

    # Main tall red-brick Art Deco shaft (z = 4.20 to 13.20, 3.30m wide so ribs stand cleanly proud by 25mm+)
    dc.add_box(bm, bx, by, 4.20, 3.30, 3.30, 9.05, mat_idx=0)
    # 4 prominent fluted corner limestone Art Deco ribs + 8 intermediate vertical ribs (staggered depths)
    for dx in (-1.62, 1.62):
        for dy in (-1.62, 1.62):
            dc.add_beveled_box(bm, bx + dx, by + dy, 3.70, 0.44, 0.44, 9.65, bevel=0.04, segments=1, mat_idx=1)
    for off in (-0.65, 0.65):
        dc.add_box(bm, bx + off, by - 1.68, 4.25, 0.22, 0.16, 8.75, mat_idx=1)
        dc.add_box(bm, bx + off, by + 1.68, 4.25, 0.22, 0.16, 8.75, mat_idx=1)
        dc.add_box(bm, bx - 1.68, by + off, 4.25, 0.16, 0.22, 8.75, mat_idx=1)
        dc.add_box(bm, bx + 1.68, by + off, 4.25, 0.16, 0.22, 8.75, mat_idx=1)

    # 4 Circular Golden Clock Faces (z = 11.45) with bezels & clock hands
    clock_z = 11.45
    clock_faces = [
        (Vector((bx, by - 1.70, clock_z)), Euler((math.pi * 0.5, 0.0, 0.0), "XYZ"), Vector((0, -1, 0))),
        (Vector((bx, by + 1.70, clock_z)), Euler((-math.pi * 0.5, 0.0, 0.0), "XYZ"), Vector((0, 1, 0))),
        (Vector((bx + 1.70, by, clock_z)), Euler((0.0, math.pi * 0.5, 0.0), "XYZ"), Vector((1, 0, 0))),
        (Vector((bx - 1.70, by, clock_z)), Euler((0.0, -math.pi * 0.5, 0.0), "XYZ"), Vector((-1, 0, 0))),
    ]
    for cpos, ceul, cnrm in clock_faces:
        # Outer limestone bezel ring
        dc.add_cylinder(bm, cpos.x, cpos.y, cpos.z - 0.06, 0.72, 0.14, segs=20, mat_idx=1, rot_euler=ceul)
        # Golden dial disc
        dpos = cpos + cnrm * 0.05
        dc.add_cylinder(bm, dpos.x, dpos.y, dpos.z - 0.04, 0.60, 0.08, segs=20, mat_idx=3, rot_euler=ceul)
        # Clock hands (proud by 0.04m from dial)
        hpos = cpos + cnrm * 0.11
        dc.add_box(bm, hpos.x, hpos.y, hpos.z + 0.16, 0.06, 0.06, 0.36, mat_idx=4)
        if abs(cnrm.y) > 0.5:
            dc.add_box(bm, hpos.x + 0.14, hpos.y, hpos.z, 0.30, 0.06, 0.06, mat_idx=4)
        else:
            dc.add_box(bm, hpos.x, hpos.y + 0.14, hpos.z, 0.06, 0.30, 0.06, mat_idx=4)

    # Crown cornice & stepped Art Deco concrete lantern tiers with dark louver recesses
    dc.add_beveled_box(bm, bx, by, 13.15, 3.82, 3.82, 0.62, bevel=0.05, segments=1, mat_idx=1)
    # Tier 1 lantern (staggered X/Y louver Z by 15mm so zero coplanar faces)
    dc.add_beveled_box(bm, bx, by, 13.75, 2.58, 2.58, 2.05, bevel=0.04, segments=1, mat_idx=1)
    for lz in (14.15, 14.70, 15.25):
        dc.add_box(bm, bx, by, lz, 2.66, 1.35, 0.24, mat_idx=4)
        dc.add_box(bm, bx, by, lz + 0.015, 1.35, 2.66, 0.21, mat_idx=4)
    # Tier 2 & 3 stepped crown + finial spire
    dc.add_beveled_box(bm, bx, by, 15.78, 1.76, 1.76, 1.45, bevel=0.04, segments=1, mat_idx=1)
    dc.add_beveled_box(bm, bx, by, 17.20, 0.98, 0.98, 0.95, bevel=0.04, segments=1, mat_idx=1)
    dc.add_cone(bm, bx, by, 18.12, 0.22, 0.04, 1.45, segs=10, mat_idx=4)

    # Rear-left pitched slate annex behind Beffroi
    dc.add_box(bm, -4.2, 4.5, 0.98, 3.6, 3.2, 5.45, mat_idx=0)
    dc.add_prism_y(bm, -4.2, 2.85, 6.15, 1.92, 6.40, 8.65, mat_idx=2)
    # Annex windows & dormer
    dc.add_window_unit(bm, Vector((-6.0, 4.5, 3.4)), Vector((-1, 0, 0)), 0.85, 1.35, frame_mat=6, glass_mat=5, sill_mat=1)
    dc.add_window_unit(bm, Vector((-6.0, 4.5, 5.2)), Vector((-1, 0, 0)), 0.85, 1.25, frame_mat=6, glass_mat=5, sill_mat=1)
    dc.add_window_unit(bm, Vector((-4.2, 6.1, 4.4)), Vector((0, 1, 0)), 0.95, 1.35, frame_mat=6, glass_mat=5, sill_mat=1)
    # Dormer on annex slate slope
    dc.add_box(bm, -5.05, 4.5, 6.75, 0.95, 1.05, 1.15, mat_idx=0)
    dc.add_prism_y(bm, -5.05, 3.92, 5.08, 0.56, 7.88, 8.35, mat_idx=2)
    dc.add_window_unit(bm, Vector((-5.52, 4.5, 7.30)), Vector((-1, 0, 0)), 0.55, 0.72, frame_mat=6, glass_mat=5, sill_mat=1, mullions_x=0, mullions_z=1)

    return dc.create_mesh_obj("Beffroi_Lille", bm, col, mats, smooth_angle_deg=35.0)


# ---------------------------------------------------------------------------
# 5. Three Flemish Red-Brick Stepped-Gable Townhouses
# ---------------------------------------------------------------------------
def build_townhouses(col, pal):
    mats = [
        pal["brick"], pal["brick_alt"], pal["limestone"], pal["slate"],
        pal["frame_white"], pal["glass_win"], pal["copper"], pal["sign_panel"],
    ]
    bm = bmesh.new()
    houses = [
        (-0.85, 3.7, 2.85, 4.6, 8.8, 12.2, 0),
        (1.95, 3.8, 2.75, 4.5, 8.2, 11.4, 1),
        (4.65, 3.6, 2.65, 4.4, 7.6, 10.6, 0),
    ]
    for idx, (cx, cy, wx, dy, ez, pz, b_mat) in enumerate(houses):
        y_front = cy - dy * 0.5
        y_back = cy + dy * 0.5
        # Main brick volume
        dc.add_box(bm, cx, cy, 0.98, wx, dy, ez - 0.98, mat_idx=b_mat)
        # Limestone plinth course at bottom
        dc.add_box(bm, cx, cy, 0.98, wx + 0.05, dy + 0.05, 0.55, mat_idx=2)
        # Pitched dark slate roof
        dc.add_prism_y(bm, cx, y_front + 0.05, y_back - 0.05, wx * 0.52, ez, pz, mat_idx=3)

        # Stepped Flemish gables (pignons à pas de moineau) with non-overlapping tiers + limestone coping caps
        steps = 5
        for side_y in (y_front + 0.18, y_back - 0.18):
            for s in range(steps):
                frac0 = s / steps
                frac1 = (s + 1) / steps
                sw = wx * (1.0 - frac0 * 0.78)
                sz0 = ez + (pz - ez) * frac0
                sz1 = ez + (pz - ez) * frac1
                dc.add_box(bm, cx, side_y, sz0 + 0.01, sw, 0.34, (sz1 - sz0) - 0.02, mat_idx=b_mat)
                # Limestone step coping cap
                dc.add_box(bm, cx, side_y, sz1 - 0.01, sw + 0.08, 0.42, 0.08, mat_idx=2)

        # Brick chimney stack + twin terracotta clay pots
        ch_x, ch_y = cx + wx * 0.28, cy + 0.55
        ch_top = pz + 0.55
        dc.add_box(bm, ch_x, ch_y, ez + 0.4, 0.58, 0.58, ch_top - (ez + 0.4), mat_idx=b_mat)
        dc.add_box(bm, ch_x, ch_y, ch_top, 0.68, 0.68, 0.12, mat_idx=2)
        for pot_dx in (-0.14, 0.14):
            dc.add_cylinder(bm, ch_x + pot_dx, ch_y, ch_top + 0.10, 0.09, 0.28, segs=8, mat_idx=1)

        # Tall recessed white-framed Flemish windows on front (-Y) and back (+Y)
        win_zs = [3.1, 5.4, 7.5] if ez > 8.5 else [3.0, 5.2, 6.9]
        for wz in win_zs:
            if wz + 0.75 < ez:
                for wx_off in (-wx * 0.24, wx * 0.24):
                    dc.add_window_unit(bm, Vector((cx + wx_off, y_front, wz)), Vector((0, -1, 0)),
                                       0.72, 1.25, frame_mat=4, glass_mat=5, sill_mat=2)
                    dc.add_window_unit(bm, Vector((cx + wx_off, y_back, wz)), Vector((0, 1, 0)),
                                       0.72, 1.25, frame_mat=4, glass_mat=5, sill_mat=2)
        # Attic gable window centered solidly on stepped gable front face (y_front + 0.01)
        dc.add_window_unit(bm, Vector((cx, y_front + 0.01, ez + 1.05)), Vector((0, -1, 0)),
                           0.62, 0.92, frame_mat=4, glass_mat=5, sill_mat=2, mullions_x=0, mullions_z=1)

        # Copper vertical drainpipe running from eave down to sidewalk
        dp_x = cx - wx * 0.46
        dc.add_cylinder(bm, dp_x, y_front - 0.08, 1.00, 0.048, ez - 0.95, segs=8, mat_idx=6)

        # Exposed right-side wall of Townhouse 3 (+X face) gets poster frames & dormer
        if idx == 2:
            x_side = cx + wx * 0.5
            # Side dormer on slate roof
            dc.add_box(bm, x_side - 0.35, cy, ez + 0.35, 0.85, 0.95, 1.05, mat_idx=b_mat)
            dc.add_prism_y(bm, x_side - 0.35, cy - 0.52, cy + 0.52, 0.52, ez + 1.38, ez + 1.82, mat_idx=3)
            # 3 weathered poster frames on brick side wall facing the station (Stage 4 graphics!)
            for py_off in (-1.2, 0.0, 1.2):
                dc.add_box(bm, x_side + 0.025, cy + py_off, 5.20, 0.05, 0.88, 1.15, mat_idx=7)

    return dc.create_mesh_obj("Flemish_Townhouses", bm, col, mats, smooth_angle_deg=35.0)


# ---------------------------------------------------------------------------
# 6. Chamfered Corner Estaminet / Café / Boulangerie
# ---------------------------------------------------------------------------
def build_corner_estaminet(col, pal):
    mats = [
        pal["brick"], pal["limestone"], pal["wood_dark"], pal["glass_win"],
        pal["awning_red"], pal["awning_cream"], pal["sign_panel"],
        pal["metal_dark"], pal["copper"], pal["foliage"], pal["flower"], pal["frame_white"],
    ]
    bm = bmesh.new()
    pts = [
        Vector((0.4, -5.8)),
        Vector((3.8, -5.8)),
        Vector((5.8, -3.8)),
        Vector((5.8, 0.4)),
        Vector((0.4, 0.4)),
    ]
    # Main 2-story brick body (z = 0.98 to 6.80)
    dc.add_extruded_poly(bm, pts, 0.98, 6.80, mat_idx=0, top_mat_idx=1)
    # Recessed rooftop parapet rim (limestone coping z = 6.80 to 7.22)
    dc.add_extruded_poly(bm, pts, 6.80, 7.16, mat_idx=0, top_mat_idx=1)
    dc.add_extruded_poly(bm, [p + Vector((0, 0)) for p in pts], 7.16, 7.26, mat_idx=1, top_mat_idx=1)

    # Dark timber storefront frames & glowing café windows on -Y (Estaminet), chamfer (Café), and +X (Boulangerie)
    # -Y Estaminet facade (X in [0.65, 3.65], Y = -5.8)
    dc.add_box(bm, 2.15, -5.82, 1.00, 2.95, 0.14, 2.65, mat_idx=2)
    dc.add_box(bm, 2.15, -5.86, 1.55, 2.45, 0.08, 1.55, mat_idx=3)
    # Fascia sign board "ESTAMINET"
    dc.add_box(bm, 2.15, -5.89, 3.22, 2.85, 0.08, 0.48, mat_idx=6)

    # +X Boulangerie facade (Y in [-3.55, 0.15], X = 5.8)
    dc.add_box(bm, 5.82, -1.70, 1.00, 0.14, 3.65, 2.65, mat_idx=2)
    dc.add_box(bm, 5.86, -1.70, 1.55, 0.08, 3.10, 1.55, mat_idx=3)
    # Fascia sign board "BOULANGERIE"
    dc.add_box(bm, 5.89, -1.70, 3.22, 0.08, 3.50, 0.48, mat_idx=6)

    # 45-degree chamfered corner entrance (wall runs from (3.8,-5.8) to (5.8,-3.8) -> angle +45 deg, normal (+0.707,-0.707))
    ang_c = math.radians(45.0)
    dc.add_box(bm, 4.82, -4.82, 1.00, 2.55, 0.16, 2.65, mat_idx=2, rot_z=ang_c)
    dc.add_box(bm, 4.86, -4.86, 1.08, 1.10, 0.10, 2.15, mat_idx=3, rot_z=ang_c)
    # Corner fascia sign board "CAFÉ"
    dc.add_box(bm, 4.89, -4.89, 3.22, 1.35, 0.09, 0.48, mat_idx=6, rot_z=ang_c)

    # Striped fabric awnings on -Y and +X facades (valance embedded 15mm into slab, proud 12mm in front -> zero float & zero z-fight)
    # -Y awning
    for i in range(9):
        ax = 0.85 + i * 0.32
        m_idx = 4 if i % 2 == 0 else 5
        dc.add_box(bm, ax, -6.22, 2.75, 0.30, 0.84, 0.10, mat_idx=m_idx)
        dc.add_box(bm, ax, -6.65, 2.54, 0.28, 0.05, 0.24, mat_idx=m_idx)
    # +X awning
    for i in range(11):
        ay = -3.30 + i * 0.32
        m_idx = 4 if i % 2 == 0 else 5
        dc.add_box(bm, 6.22, ay, 2.75, 0.84, 0.30, 0.10, mat_idx=m_idx)
        dc.add_box(bm, 6.65, ay, 2.54, 0.05, 0.28, 0.24, mat_idx=m_idx)

    # Upper story windows + lush geranium flower boxes
    upper_wins = [
        (Vector((1.45, -5.8, 5.15)), Vector((0, -1, 0))),
        (Vector((2.85, -5.8, 5.15)), Vector((0, -1, 0))),
        (Vector((4.80, -4.80, 5.15)), Vector((0.707, -0.707, 0))),
        (Vector((5.8, -2.65, 5.15)), Vector((1, 0, 0))),
        (Vector((5.8, -0.85, 5.15)), Vector((1, 0, 0))),
    ]
    for wpos, wnrm in upper_wins:
        dc.add_window_unit(bm, wpos, wnrm, 0.88, 1.38, frame_mat=11, glass_mat=3, sill_mat=1)
        # Wooden flower box + leafy mound + red geranium blooms under each window sill
        fpos = wpos + wnrm * 0.16 - Vector((0, 0, 0.72))
        fang = math.atan2(wnrm.y, wnrm.x) + math.pi * 0.5
        dc.add_box(bm, fpos.x, fpos.y, fpos.z - 0.12, 0.86, 0.22, 0.22, mat_idx=2, rot_z=fang)
        dc.add_beveled_box(bm, fpos.x, fpos.y, fpos.z + 0.08, 0.80, 0.24, 0.20, bevel=0.06, segments=1, mat_idx=9, rot_z=fang)
        for fd in (-0.24, 0.0, 0.24):
            right = Vector((0, 0, 1)).cross(wnrm).normalized()
            bp = fpos + right * fd
            dc.add_beveled_box(bm, bp.x, bp.y, fpos.z + 0.22, 0.14, 0.14, 0.12, bevel=0.04, segments=1, mat_idx=10)

    # Rooftop AC units with fan grilles, copper ducts & skylight hatch
    for acx, acy, acw in ((2.1, -1.5, 1.05), (3.7, -1.1, 0.92)):
        dc.add_beveled_box(bm, acx, acy, 7.22, acw, 0.68, 0.66, bevel=0.04, segments=1, mat_idx=1)
        # Fan grille cylinder on front face
        dc.add_cylinder(bm, acx - 0.14, acy - 0.34, 7.36, 0.22, 0.06, segs=12, mat_idx=7,
                        rot_euler=Euler((math.pi * 0.5, 0, 0), "XYZ"))
        # Copper refrigerant pipe running down into roof
        dc.add_cylinder(bm, acx + acw * 0.44, acy + 0.36, 7.20, 0.055, 0.48, segs=8, mat_idx=8)
    # Rooftop hatch
    dc.add_beveled_box(bm, 1.6, -3.5, 7.22, 1.15, 0.95, 0.34, bevel=0.03, segments=1, mat_idx=7)
    # Corner copper drainpipe
    dc.add_cylinder(bm, 0.42, -5.86, 1.00, 0.048, 6.20, segs=8, mat_idx=8)

    return dc.create_mesh_obj("Corner_Estaminet", bm, col, mats, smooth_angle_deg=35.0)


# ---------------------------------------------------------------------------
# 7. Street-Level Props (Friterie, Citroën 2CV, V'Lille, Café Terrace, Streetlamps, Catenary Wires)
# ---------------------------------------------------------------------------
def build_street_props(col, pal):
    mats = [
        pal["wood_dark"], pal["awning_red"], pal["awning_cream"], pal["sign_panel"],
        pal["metal_dark"], pal["car_blue"], pal["car_cream"], pal["glass_win"],
        pal["lamp_glow"], pal["foliage"], pal["flower"], pal["limestone"],
    ]
    bm = bmesh.new()

    # A. Colorful FRITERIE Kiosk tucked under front-left viaduct arch (-2.9, -8.6)
    fx, fy = -2.9, -8.6
    dc.add_box(bm, fx, fy, dc.STREET_Z - 0.01, 2.75, 1.72, 1.10, mat_idx=1)       # lower counter base
    dc.add_box(bm, fx, fy, dc.STREET_Z + 1.08, 2.65, 1.62, 1.48, mat_idx=2)       # upper kiosk walls
    # Serving counter window & shelf on -Y face
    dc.add_box(bm, fx, fy - 0.82, dc.STREET_Z + 1.18, 1.85, 0.14, 1.05, mat_idx=0)
    dc.add_box(bm, fx, fy - 0.92, dc.STREET_Z + 1.06, 2.05, 0.32, 0.09, mat_idx=0)
    # Kiosk overhanging roof + "FRITERIE" sign fascia
    dc.add_beveled_box(bm, fx, fy, dc.STREET_Z + 2.54, 3.05, 2.05, 0.24, bevel=0.03, segments=1, mat_idx=4)
    dc.add_box(bm, fx, fy - 1.04, dc.STREET_Z + 2.58, 2.45, 0.06, 0.42, mat_idx=3)
    # 2 tiny barstools in front of counter
    for sx in (fx - 0.55, fx + 0.55):
        dc.add_cylinder(bm, sx, fy - 1.25, dc.STREET_Z - 0.01, 0.04, 0.62, segs=8, mat_idx=4)
        dc.add_cylinder(bm, sx, fy - 1.25, dc.STREET_Z + 0.60, 0.18, 0.07, segs=12, mat_idx=1)

    # B. (Parked car removed per user request — keeps crosswalk & Friterie foreground open)

    # C. V'Lille 5-Bike Rental Dock on front-right sidewalk (X=4.9..8.1, Y=-9.6)
    dc.add_box(bm, 6.5, -10.25, dc.SIDEWALK_Z - 0.01, 4.1, 0.28, 0.12, mat_idx=4)  # dock base rail
    dc.add_beveled_box(bm, 4.35, -10.15, dc.SIDEWALK_Z - 0.01, 0.42, 0.36, 1.65, bevel=0.04, segments=1, mat_idx=1)  # kiosk
    for i in range(5):
        bx = 5.0 + i * 0.72
        by = -9.65
        # Docking stanchion
        dc.add_box(bm, bx, -10.25, dc.SIDEWALK_Z + 0.08, 0.10, 0.14, 0.65, mat_idx=4)
        # 2 wheels resting at SIDEWALK_Z (radius 0.26, height 0.07 -> z0 = SIDEWALK_Z + 0.225)
        for wy in (by - 0.44, by + 0.44):
            dc.add_cylinder(bm, bx, wy, dc.SIDEWALK_Z + 0.225, 0.26, 0.07, segs=12, mat_idx=4,
                            rot_euler=Euler((0, math.pi * 0.5, 0), "XYZ"))
        # Red frame tube + seat post + handlebars + front basket (staggered X widths so zero coplanar faces)
        dc.add_box(bm, bx, by, dc.SIDEWALK_Z + 0.34, 0.085, 0.84, 0.10, mat_idx=1)
        dc.add_box(bm, bx, by + 0.18, dc.SIDEWALK_Z + 0.37, 0.055, 0.07, 0.42, mat_idx=1)
        dc.add_box(bm, bx, by + 0.18, dc.SIDEWALK_Z + 0.77, 0.14, 0.22, 0.07, mat_idx=4)  # saddle
        dc.add_box(bm, bx, by - 0.36, dc.SIDEWALK_Z + 0.37, 0.055, 0.07, 0.54, mat_idx=1)
        dc.add_box(bm, bx, by - 0.38, dc.SIDEWALK_Z + 0.89, 0.44, 0.055, 0.055, mat_idx=4)  # handlebars
        dc.add_box(bm, bx, by - 0.52, dc.SIDEWALK_Z + 0.68, 0.26, 0.20, 0.20, mat_idx=4)  # basket

    # D. Café Terrace Bistro Tables, Chairs & Potted Plants under Estaminet & Boulangerie awnings
    table_pts = [(1.5, -6.28), (2.8, -6.28), (6.28, -2.5), (6.28, -1.0)]
    for tx, ty in table_pts:
        # Pedestal table seated on inner sidewalk (z = 1.02)
        dc.add_cylinder(bm, tx, ty, dc.SIDEWALK_Z - 0.01, 0.18, 0.05, segs=10, mat_idx=4)
        dc.add_cylinder(bm, tx, ty, dc.SIDEWALK_Z + 0.03, 0.04, 0.68, segs=8, mat_idx=4)
        dc.add_cylinder(bm, tx, ty, dc.SIDEWALK_Z + 0.70, 0.34, 0.05, segs=14, mat_idx=0)
        # 2 bistro chairs flanking table
        for d in (-0.42, 0.42):
            cx_c = tx + (d if ty < -5.0 else 0.0)
            cy_c = ty + (0.0 if ty < -5.0 else d)
            dc.add_cylinder(bm, cx_c, cy_c, dc.SIDEWALK_Z - 0.01, 0.04, 0.44, segs=8, mat_idx=4)
            dc.add_cylinder(bm, cx_c, cy_c, dc.SIDEWALK_Z + 0.42, 0.18, 0.05, segs=10, mat_idx=0)
            dc.add_box(bm, cx_c + (0.14 if d > 0 and ty < -5.0 else (-0.14 if d < 0 and ty < -5.0 else 0.0)),
                       cy_c + (0.14 if d > 0 and ty >= -5.0 else (-0.14 if d < 0 and ty >= -5.0 else 0.0)),
                       dc.SIDEWALK_Z + 0.46, 0.05 if ty < -5.0 else 0.30, 0.30 if ty < -5.0 else 0.05, 0.38, mat_idx=0)

    # Potted geranium planters at corner entrance & station base
    pot_pts = [(4.1, -5.9), (5.9, -4.1), (6.2, 0.1), (7.6, -2.9)]
    for px, py in pot_pts:
        dc.add_cone(bm, px, py, dc.SIDEWALK_Z - 0.01, 0.18, 0.24, 0.38, segs=10, mat_idx=1)
        dc.add_beveled_box(bm, px, py, dc.SIDEWALK_Z + 0.34, 0.42, 0.42, 0.38, bevel=0.12, segments=2, mat_idx=9)
        dc.add_beveled_box(bm, px + 0.08, py - 0.06, dc.SIDEWALK_Z + 0.62, 0.16, 0.16, 0.14, bevel=0.05, segments=1, mat_idx=10)

    # E. Period Lille Cast-Iron Streetlamps (6 around the street perimeter)
    lamp_pts = [
        (-7.4, -9.8, dc.SIDEWALK_Z), (-1.2, -10.4, dc.STREET_Z),
        (3.8, -9.6, dc.SIDEWALK_Z), (8.2, -5.0, dc.SIDEWALK_Z),
        (11.8, -3.5, dc.SIDEWALK_Z), (-9.8, 0.0, dc.STREET_Z),
    ]
    for lx, ly, lz in lamp_pts:
        dc.add_cone(bm, lx, ly, lz - 0.01, 0.14, 0.08, 0.55, segs=8, mat_idx=4)
        dc.add_cylinder(bm, lx, ly, lz + 0.52, 0.055, 2.35, segs=8, mat_idx=4)
        dc.add_cone(bm, lx, ly, lz + 2.85, 0.12, 0.18, 0.34, segs=8, mat_idx=8)  # glowing lantern
        dc.add_cone(bm, lx, ly, lz + 3.18, 0.22, 0.04, 0.18, segs=8, mat_idx=4)  # lantern cap

    # F. Rooftop Utility Masts & Sagging Tubular Catenary Power Lines (watertight!)
    masts = [
        Vector((-2.8, 1.5, 11.4)),   # Beffroi upper wall anchor
        Vector((-0.85, 1.55, 12.6)), # Townhouse 1 gable mast
        Vector((1.95, 1.70, 11.8)),  # Townhouse 2 gable mast
        Vector((4.65, 1.55, 11.0)),  # Townhouse 3 gable mast
        Vector((5.7, -0.2, 7.3)),    # Estaminet roof mast
        Vector((7.05, 0.4, 8.2)),    # Station inner roof mast
    ]
    # Small mast poles embedded cleanly into roofs/walls
    for mpos in masts[1:4]:
        dc.add_cylinder(bm, mpos.x, mpos.y, mpos.z - 0.85, 0.045, 0.95, segs=6, mat_idx=4)
        dc.add_box(bm, mpos.x, mpos.y, mpos.z - 0.06, 0.42, 0.05, 0.05, mat_idx=4)
    dc.add_cylinder(bm, masts[4].x, masts[4].y, 7.15, 0.045, 0.85, segs=6, mat_idx=4)

    # Twin sagging catenary lines between masts
    wire_pairs = [
        (masts[0], masts[1], 0.55),
        (masts[1], masts[2], 0.45),
        (masts[2], masts[3], 0.45),
        (masts[3], masts[5], 0.65),
        (masts[4] + Vector((0, 0, 0.65)), masts[5], 0.50),
    ]
    for p0, p1, sag in wire_pairs:
        dc.add_catenary_tube(bm, p0, p1, sag=sag, radius=0.022, segs_len=14, segs_rad=6, mat_idx=4)
        dc.add_catenary_tube(bm, p0 + Vector((0, 0, -0.18)), p1 + Vector((0, 0, -0.18)),
                             sag=sag * 1.15, radius=0.018, segs_len=14, segs_rad=6, mat_idx=4)

    return dc.create_mesh_obj("Street_Props", bm, col, mats, smooth_angle_deg=35.0)


# ---------------------------------------------------------------------------
# Main Stage 3 Build
# ---------------------------------------------------------------------------
def build_all(clay_preview=True, include_train_preview=True):
    dc.reset_scene("BLENDER_WORKBENCH")
    col_arch = dc.make_collection("Architecture")
    col_transit = dc.make_collection("Transit")
    col_props = dc.make_collection("Props")

    pal = build_stage3_palette(clay_preview=clay_preview)

    obs = []
    obs.append(build_plinth_and_street(col_arch, pal))
    obs.append(build_viaduct_loop(col_transit, pal))
    obs.extend(build_station(col_transit, pal))
    obs.append(build_beffroi(col_arch, pal))
    obs.append(build_townhouses(col_arch, pal))
    obs.append(build_corner_estaminet(col_arch, pal))
    obs.append(build_street_props(col_props, pal))

    if include_train_preview:
        col_train = dc.make_collection("VAL208_Preview")
        val_mats = val_mod.make_val208_materials(clay_mode=clay_preview)
        car_lead = val_mod.build_val208_car("VAL208_Car_Lead", col_train, val_mats, is_lead=True)
        car_trail = val_mod.build_val208_car("VAL208_Car_Trail", col_train, val_mats, is_lead=False)
        for car, s_pos in ((car_lead, 50.6), (car_trail, 50.6 - 3.60)):
            p2, t2 = dc.sample_track_loop(s_pos)
            car.location = Vector((p2.x, p2.y, dc.TRACK_DECK_Z))
            car.rotation_euler = Euler((0.0, 0.0, math.atan2(t2.y, t2.x)), "XYZ")
            obs.append(car)

    return obs


def main():
    obs = build_all(clay_preview=True, include_train_preview=True)
    blend_path = os.path.join(dc.WORK_DIR, "stage3_diorama.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)
    total_tris = sum(sum(max(1, len(p.vertices) - 2) for p in o.data.polygons) for o in obs if o.type == "MESH")
    print(f"Saved {blend_path} | objects={len(obs)} | total_tris={total_tris}")


if __name__ == "__main__":
    main()
