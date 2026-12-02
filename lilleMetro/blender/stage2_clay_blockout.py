"""Stage 2 — Architectural Clay Blockout for 'Littlest Lille' (Concept D: Elevated Viaduct Loop).

Builds clean clay massing (no textures yet) in headless Blender 5.3:
- Rounded-corner floating plinth (ground_z = 0.0, street z = 0.85, sidewalk z = 1.00)
- Continuous rounded-rectangle elevated VAL concrete viaduct loop on fluted piers
- Mini Quatre Cantons elevated station (red-brick base, upper gallery, external stairs, M/M1 pylon)
- Inner Lille block: Art Deco Beffroi, 3 Flemish stepped-gable townhouses, rear annex, chamfered corner Estaminet/Boulangerie
- Street-level proxy props: Friterie kiosk under viaduct, proxy 2CV, V'Lille dock
- Proxy 2-car Siemens VAL 208 positioned on the front-left curve of the viaduct

Run:
  /opt/homebrew/bin/blender -b --factory-startup --python-exit-code 1 -P lilleMetro/blender/stage2_clay_blockout.py
"""

import math
import os
import sys
import bpy
import bmesh
from mathutils import Vector, Matrix

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
WORK_DIR = os.path.join(os.path.dirname(__file__), "work")
os.makedirs(WORK_DIR, exist_ok=True)


# ---------------------------------------------------------------------------
# Track Loop Geometry (Rounded Rectangle in XY)
# ---------------------------------------------------------------------------
TRACK_HX = 8.6          # half-extent in X
TRACK_HY = 8.6          # half-extent in Y
TRACK_R = 4.2           # corner arc radius
TRACK_DECK_Z = 4.85     # rubber-tyre running surface Z


def rounded_rect_points(hx, hy, r, segs_per_arc=16, segs_per_straight=6):
    """Return ordered CCW list of (x, y) points along a rounded rectangle centered at (0,0)."""
    cx = hx - r
    cy = hy - r
    pts = []
    # 4 corners: TR (+cx,+cy), TL (-cx,+cy), BL (-cx,-cy), BR (+cx,-cy)
    corners = [
        (cx, cy, 0.0, math.pi * 0.5),
        (-cx, cy, math.pi * 0.5, math.pi),
        (-cx, -cy, math.pi, math.pi * 1.5),
        (cx, -cy, math.pi * 1.5, math.pi * 2.0),
    ]
    for i, (ox, oy, a0, a1) in enumerate(corners):
        # Arc
        for s in range(segs_per_arc):
            t = s / segs_per_arc
            a = a0 + (a1 - a0) * t
            pts.append(Vector((ox + r * math.cos(a), oy + r * math.sin(a))))
        # Straight to next corner start
        nox, noy, na0, _ = corners[(i + 1) % 4]
        p_start = Vector((ox + r * math.cos(a1), oy + r * math.sin(a1)))
        p_end = Vector((nox + r * math.cos(na0), noy + r * math.sin(na0)))
        for s in range(segs_per_straight):
            t = s / segs_per_straight
            pts.append(p_start.lerp(p_end, t))
    return pts


def sample_track_loop(s_dist):
    """Sample (pos_xy, tangent_xy) along the CCW rounded rectangle at arc distance s_dist."""
    hx, hy, r = TRACK_HX, TRACK_HY, TRACK_R
    sx = 2.0 * (hx - r)
    sy = 2.0 * (hy - r)
    arc = 0.5 * math.pi * r
    total = 2.0 * sx + 2.0 * sy + 4.0 * arc
    s = s_dist % total
    cx, cy = hx - r, hy - r

    # Segments starting from right straight (x=+hx, y from -cy to +cy)
    segs = [
        ("line", Vector((hx, -cy)), Vector((hx, cy)), sy),
        ("arc", Vector((cx, cy)), 0.0, math.pi * 0.5, arc),
        ("line", Vector((cx, hy)), Vector((-cx, hy)), sx),
        ("arc", Vector((-cx, cy)), math.pi * 0.5, math.pi, arc),
        ("line", Vector((-hx, cy)), Vector((-hx, -cy)), sy),
        ("arc", Vector((-cx, -cy)), math.pi, math.pi * 1.5, arc),
        ("line", Vector((-cx, -hy)), Vector((cx, -hy)), sx),
        ("arc", Vector((cx, -cy)), math.pi * 1.5, math.pi * 2.0, arc),
    ]
    acc = 0.0
    for seg in segs:
        length = seg[-1]
        if s <= acc + length or seg is segs[-1]:
            u = max(0.0, min(1.0, (s - acc) / max(length, 1e-6)))
            if seg[0] == "line":
                p0, p1 = seg[1], seg[2]
                pos = p0.lerp(p1, u)
                tan = (p1 - p0).normalized()
                return pos, tan
            else:
                center, a0, a1 = seg[1], seg[2], seg[3]
                a = a0 + (a1 - a0) * u
                pos = Vector((center.x + r * math.cos(a), center.y + r * math.sin(a)))
                tan = Vector((-math.sin(a), math.cos(a))).normalized()
                return pos, tan
        acc += length
    return Vector((hx, 0.0)), Vector((0.0, 1.0))


# ---------------------------------------------------------------------------
# Scene & Mesh Helpers
# ---------------------------------------------------------------------------
def reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.unit_settings.system = "METRIC"
    sc.unit_settings.scale_length = 1.0
    sc.render.engine = "BLENDER_WORKBENCH"
    return sc


def make_clay_mat(name="Clay_Warm", color=(0.76, 0.72, 0.68, 1.0)):
    if name in bpy.data.materials:
        return bpy.data.materials[name]
    mat = bpy.data.materials.new(name=name)
    bsdf = next(n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Base Color"].default_value = color
    bsdf.inputs["Roughness"].default_value = 0.85
    mat.diffuse_color = color
    return mat


def make_collection(name, parent=None):
    col = bpy.data.collections.new(name)
    (parent or bpy.context.scene.collection).children.link(col)
    return col


def create_mesh_obj(name, bm, col, mat):
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    ob = bpy.data.objects.new(name, me)
    col.objects.link(ob)
    ob.data.materials.append(mat)
    return ob


def add_box(bm, cx, cy, z0, sx, sy, sz):
    """Add an axis-aligned box with bottom at z0 and center (cx, cy)."""
    m = Matrix.Translation((cx, cy, z0 + sz * 0.5)) @ Matrix.Diagonal((sx, sy, sz, 1.0))
    bmesh.ops.create_cube(bm, size=1.0, matrix=m)


def add_extruded_poly(bm, pts_xy, z0, z1):
    """Extrude a 2D CCW polygon from z0 to z1 as a closed solid."""
    bot = [bm.verts.new((p.x, p.y, z0)) for p in pts_xy]
    top = [bm.verts.new((p.x, p.y, z1)) for p in pts_xy]
    n = len(pts_xy)
    bm.faces.new(list(reversed(bot)))
    bm.faces.new(top)
    for i in range(n):
        j = (i + 1) % n
        bm.faces.new((bot[i], bot[j], top[j], top[i]))


def add_prism_y(bm, cx, y0, y1, half_w, z_eave, z_peak):
    """Add a triangular gable roof prism extending along Y from y0 to y1."""
    v0 = bm.verts.new((cx - half_w, y0, z_eave))
    v1 = bm.verts.new((cx + half_w, y0, z_eave))
    v2 = bm.verts.new((cx, y0, z_peak))
    v3 = bm.verts.new((cx - half_w, y1, z_eave))
    v4 = bm.verts.new((cx + half_w, y1, z_eave))
    v5 = bm.verts.new((cx, y1, z_peak))
    bm.faces.new((v0, v2, v1))
    bm.faces.new((v3, v4, v5))
    bm.faces.new((v0, v1, v4, v3))
    bm.faces.new((v1, v2, v5, v4))
    bm.faces.new((v2, v0, v3, v5))


# ---------------------------------------------------------------------------
# 1. Curved Corner Plinth
# ---------------------------------------------------------------------------
def build_plinth(col, mat):
    bm = bmesh.new()
    # Base plinth slab: X in [-11.4, +12.8], Y in [-11.4, +11.4] (plenty of margin for stairs & M pylon)
    pts_outer = [p + Vector((0.7, 0.0)) for p in rounded_rect_points(12.1, 11.4, 2.6, segs_per_arc=12, segs_per_straight=2)]
    # Lower beveled rim z=0.0 to 0.85
    add_extruded_poly(bm, pts_outer, 0.0, 0.85)
    # Inner sidewalk island (where Beffroi, Townhouses, Estaminet sit): z=0.85 to 1.02
    pts_inner = rounded_rect_points(6.6, 6.6, 1.4, segs_per_arc=8, segs_per_straight=1)
    add_extruded_poly(bm, pts_inner, 0.85, 1.02)
    # Station-side sidewalk pad along +X: z=0.85 to 1.02
    add_box(bm, 9.9, 0.6, 0.85, 4.8, 11.4, 0.17)
    # Outer corner sidewalk pads at (-X, -Y) and (+X, -Y)
    add_box(bm, -8.8, -8.8, 0.85, 4.2, 4.2, 0.17)
    add_box(bm, 6.8, -9.6, 0.85, 5.2, 2.4, 0.17)
    return create_mesh_obj("Plinth_Blockout", bm, col, mat)


# ---------------------------------------------------------------------------
# 2. Continuous Elevated VAL Viaduct Loop & Piers
# ---------------------------------------------------------------------------
def build_viaduct(col, mat):
    bm = bmesh.new()
    pts = rounded_rect_points(TRACK_HX, TRACK_HY, TRACK_R, segs_per_arc=20, segs_per_straight=8)
    n = len(pts)

    # Cross-section profile in (offset_from_centerline, z):
    # U-girder with chamfered soffit + side parapets
    # Inner offset = -1.55 (toward block), Outer offset = +1.55
    profile = [
        (-1.15, 4.25),   # inner soffit chamfer
        (1.15, 4.25),    # outer soffit chamfer
        (1.55, 4.65),    # outer lower wall
        (1.55, 5.65),    # outer parapet top
        (1.35, 5.65),    # outer parapet inner top
        (1.35, 4.85),    # deck outer
        (-1.35, 4.85),   # deck inner
        (-1.35, 5.65),   # inner parapet inner top
        (-1.55, 5.65),   # inner parapet top
        (-1.55, 4.65),   # inner lower wall
    ]
    m = len(profile)
    rings = []
    for i in range(n):
        p_prev = pts[(i - 1) % n]
        p_curr = pts[i]
        p_next = pts[(i + 1) % n]
        t1 = (p_curr - p_prev).normalized()
        t2 = (p_next - p_curr).normalized()
        tan = (t1 + t2).normalized()
        # Outward normal for CCW loop: (tan.y, -tan.x)
        out_n = Vector((tan.y, -tan.x))
        ring = []
        for off, z in profile:
            pos = p_curr + out_n * off
            ring.append(bm.verts.new((pos.x, pos.y, z)))
        rings.append(ring)

    for i in range(n):
        r0 = rings[i]
        r1 = rings[(i + 1) % n]
        for j in range(m):
            jn = (j + 1) % m
            bm.faces.new((r0[j], r1[j], r1[jn], r0[jn]))

    viaduct_ob = create_mesh_obj("Viaduct_Loop_Blockout", bm, col, mat)

    # Fluted-style concrete piers around the loop (leaving station & crosswalk clear)
    bm_p = bmesh.new()
    pier_positions = [
        # Front-left straight (flanking Friterie kiosk)
        (-5.0, -8.6), (-0.8, -8.6),
        # Front-right before station
        (4.8, -8.6),
        # Left straight
        (-8.6, -4.4), (-8.6, 0.2), (-8.6, 4.6),
        # Back straight
        (-4.4, 8.6), (0.0, 8.6), (4.4, 8.6),
        # Right straight (north of station)
        (8.6, 5.4),
    ]
    for px, py in pier_positions:
        # Column shaft embedded from z=0.80 to z=4.35
        add_box(bm_p, px, py, 0.80, 1.05, 1.05, 3.55)
        # Pier capital flaring up into girder soffit
        add_box(bm_p, px, py, 3.85, 1.65, 1.65, 0.50)
        # Pier plinth foot
        add_box(bm_p, px, py, 0.80, 1.35, 1.35, 0.35)
    piers_ob = create_mesh_obj("Viaduct_Piers_Blockout", bm_p, col, mat)
    return viaduct_ob, piers_ob


# ---------------------------------------------------------------------------
# 3. Elevated Mini Station (Quatre Cantons inspired) + External Stairs + M Pylon
# ---------------------------------------------------------------------------
def build_station(col, mat):
    bm = bmesh.new()
    # Straddles right straight viaduct leg at X=8.6, Y in [-3.4, +4.2] (length 7.6 m)
    y_mid = 0.4
    st_len = 7.6

    # Red-brick ground floor base (under viaduct & outer platform side)
    # Left pier wall (inner side, X in [6.8, 7.6]) + right brick base (X in [9.4, 11.0])
    add_box(bm, 7.25, y_mid, 0.95, 0.85, st_len, 3.65)
    add_box(bm, 10.25, y_mid, 0.95, 1.55, st_len, 3.90)
    # Ground-floor enclosed lobby block (X in [7.6, 9.6], Y in [-2.6, +3.4])
    add_box(bm, 8.65, y_mid, 0.95, 2.00, 6.2, 3.35)

    # Platform deck on outer side (X in [9.8, 11.15], z=4.60 to 4.95)
    add_box(bm, 10.50, y_mid, 4.60, 1.40, st_len, 0.35)

    # Upper bronze-glass gallery shell (recessed behind white fascia & mullions so gallery reads cleanly)
    # Outer glass gallery wall (recessed at X=10.88)
    add_box(bm, 10.88, y_mid, 4.95, 0.18, st_len - 0.30, 2.90)
    # Outer mullion ribs along gallery
    for my in (-2.6, -1.3, 0.0, 1.3, 2.6):
        add_box(bm, 11.02, y_mid + my, 4.95, 0.16, 0.14, 2.92)
    # Inner gallery wall (X=7.08)
    add_box(bm, 7.08, y_mid, 4.95, 0.18, st_len - 0.30, 2.90)
    # White concrete roof fascia slab overhanging cleanly over train & platform
    add_box(bm, 9.05, y_mid, 7.85, 4.65, st_len + 0.55, 0.68)
    # End portal frames (north & south) framing the train opening cleanly
    for ye in (y_mid - st_len * 0.5, y_mid + st_len * 0.5):
        add_box(bm, 7.05, ye, 4.60, 0.45, 0.40, 3.35)
        add_box(bm, 11.05, ye, 4.60, 0.45, 0.40, 3.35)
        add_box(bm, 9.05, ye, 7.55, 4.45, 0.40, 0.40)

    # External angled staircase along outer +X face (descending from Y=+3.4, z=4.95 to Y=-2.6, z=1.00)
    stair_x = 11.65
    # Upper landing at Y=+3.6
    add_box(bm, stair_x, 3.6, 4.65, 1.15, 1.35, 0.30)
    # Angled stair flight (16 stepped treads + solid stringer mass)
    steps = 16
    y_top, y_bot = 2.95, -2.65
    z_top, z_bot = 4.85, 1.00
    for i in range(steps):
        t0 = i / steps
        t1 = (i + 1) / steps
        ym = y_top + (y_bot - y_top) * (t0 + t1) * 0.5
        zm = z_top + (z_bot - z_top) * t1
        step_len = abs(y_top - y_bot) / steps + 0.08
        add_box(bm, stair_x, ym, max(0.95, zm - 0.35), 1.05, step_len, 0.38)
    # Stair side glass/metal balustrades (simplified inclined boxes)
    for sx_off in (-0.50, 0.50):
        # Build inclined rail beam via bmesh
        v_b0 = bm.verts.new((stair_x + sx_off - 0.04, y_bot, z_bot))
        v_b1 = bm.verts.new((stair_x + sx_off + 0.04, y_bot, z_bot))
        v_t0 = bm.verts.new((stair_x + sx_off - 0.04, y_top, z_top))
        v_t1 = bm.verts.new((stair_x + sx_off + 0.04, y_top, z_top))
        v_b0u = bm.verts.new((stair_x + sx_off - 0.04, y_bot, z_bot + 1.05))
        v_b1u = bm.verts.new((stair_x + sx_off + 0.04, y_bot, z_bot + 1.05))
        v_t0u = bm.verts.new((stair_x + sx_off - 0.04, y_top, z_top + 1.05))
        v_t1u = bm.verts.new((stair_x + sx_off + 0.04, y_top, z_top + 1.05))
        bm.faces.new((v_b0, v_b1, v_b1u, v_b0u))
        bm.faces.new((v_t1, v_t0, v_t0u, v_t1u))
        bm.faces.new((v_b0, v_t0, v_t0u, v_b0u))
        bm.faces.new((v_t1, v_b1, v_b1u, v_t1u))
        bm.faces.new((v_b0u, v_b1u, v_t1u, v_t0u))
        bm.faces.new((v_b1, v_b0, v_t0, v_t1))

    # Iconic Lille M / M1 Pylon solidly on the station-side sidewalk (X=11.3, Y=+5.2)
    add_box(bm, 11.30, 5.20, 0.95, 1.35, 1.35, 6.45)

    return create_mesh_obj("Station_Blockout", bm, col, mat)


# ---------------------------------------------------------------------------
# 4. Inner Lille Block: Beffroi, Stepped-Gable Townhouses, Corner Estaminet
# ---------------------------------------------------------------------------
def build_beffroi(col, mat):
    bm = bmesh.new()
    bx, by = -4.2, 1.1
    # Lower base hall
    add_box(bm, bx, by, 1.00, 4.1, 4.1, 3.2)
    # Main Art Deco brick shaft
    add_box(bm, bx, by, 4.20, 3.4, 3.4, 9.0)
    # Corner concrete vertical Art Deco ribs (4 corners + center pilasters)
    for dx in (-1.65, 1.65):
        for dy in (-1.65, 1.65):
            add_box(bm, bx + dx, by + dy, 3.80, 0.45, 0.45, 9.6)
    for dx, dy in [(0, -1.72), (0, 1.72), (-1.72, 0), (1.72, 0)]:
        add_box(bm, bx + dx, by + dy, 4.20, 0.32, 0.32, 8.6)
    # Clock-face cornice & parapet crown
    add_box(bm, bx, by, 13.10, 3.75, 3.75, 0.65)
    # Stepped concrete Art Deco lantern tiers
    add_box(bm, bx, by, 13.75, 2.55, 2.55, 2.05)
    add_box(bm, bx, by, 15.80, 1.75, 1.75, 1.45)
    add_box(bm, bx, by, 17.25, 0.95, 0.95, 0.95)
    # Finial spire
    add_box(bm, bx, by, 18.20, 0.22, 0.22, 1.30)

    # Rear-left pitched roof annex behind Beffroi (closes 360 silhouette)
    add_box(bm, -4.2, 4.5, 1.00, 3.6, 3.2, 5.4)
    add_prism_y(bm, -4.2, 2.9, 6.1, 1.85, 6.4, 8.6)

    return create_mesh_obj("Beffroi_Blockout", bm, col, mat)


def build_townhouses(col, mat):
    bm = bmesh.new()
    # 3 Flemish stepped-gable townhouses stepping along rear-center to rear-right
    # Facing -Y (toward the corner Estaminet and viewer)
    houses = [
        # (cx, cy, width_x, depth_y, eave_z, peak_z)
        (-0.85, 3.7, 2.85, 4.6, 8.8, 12.2),
        (1.95, 3.8, 2.75, 4.5, 8.2, 11.4),
        (4.65, 3.6, 2.65, 4.4, 7.6, 10.6),
    ]
    for cx, cy, wx, dy, ez, pz in houses:
        # Main brick body
        add_box(bm, cx, cy, 1.00, wx, dy, ez - 1.00)
        # Pitched slate roof
        add_prism_y(bm, cx, cy - dy * 0.5, cy + dy * 0.5, wx * 0.5, ez, pz)
        # Stepped Flemish gable wall (pignon à pas de moineau) on BOTH front (-Y) and back (+Y)
        steps = 5
        for side_y in (cy - dy * 0.5 + 0.14, cy + dy * 0.5 - 0.14):
            for s in range(steps):
                frac = s / steps
                sw = wx * (1.0 - frac * 0.78)
                sz0 = ez + (pz - ez) * frac
                sz1 = ez + (pz - ez) * ((s + 1) / steps) + 0.25
                add_box(bm, cx, side_y, sz0, sw, 0.34, sz1 - sz0)
        # Chimney stack
        add_box(bm, cx + wx * 0.28, cy + 0.6, ez + 0.5, 0.55, 0.55, (pz - ez) + 0.9)

    return create_mesh_obj("Townhouses_Blockout", bm, col, mat)


def build_corner_estaminet(col, mat):
    bm = bmesh.new()
    # Chamfered foreground corner building tucked inside front corner:
    # X in [0.4, 5.8], Y in [-5.8, 0.4], with 45-degree chamfer at (+5.8, -5.8)
    pts = [
        Vector((0.4, -5.8)),
        Vector((3.8, -5.8)),
        Vector((5.8, -3.8)),
        Vector((5.8, 0.4)),
        Vector((0.4, 0.4)),
    ]
    # Main 2-story body z=1.0 to 6.8
    add_extruded_poly(bm, pts, 1.00, 6.80)
    # Roof parapet rim z=6.8 to 7.25
    add_extruded_poly(bm, pts, 6.80, 7.22)
    # Striped awning blockouts on -Y and +X facades
    add_box(bm, 2.1, -6.15, 3.15, 3.1, 0.85, 0.45)
    add_box(bm, 6.15, -1.7, 3.15, 0.85, 3.6, 0.45)
    # Rooftop AC units & skylight massing
    add_box(bm, 2.2, -1.6, 7.20, 1.1, 0.75, 0.65)
    add_box(bm, 3.8, -1.2, 7.20, 0.9, 0.65, 0.55)
    add_box(bm, 1.6, -3.4, 7.20, 1.2, 1.0, 0.30)

    return create_mesh_obj("Estaminet_Blockout", bm, col, mat)


# ---------------------------------------------------------------------------
# 5. Street-Level Proxy Props (Friterie, 2CV, V'Lille)
# ---------------------------------------------------------------------------
def build_street_proxies(col, mat):
    bm = bmesh.new()
    # Friterie kiosk tucked neatly under front-left viaduct arch
    add_box(bm, -2.9, -8.6, 0.85, 2.8, 1.75, 2.55)
    add_box(bm, -2.9, -8.6, 3.40, 3.0, 1.95, 0.25)  # kiosk roof overhang

    # Proxy retro Citroën 2CV parked on street near front-left
    add_box(bm, 0.2, -10.1, 0.85, 2.9, 1.35, 0.75)   # lower body
    add_box(bm, 0.0, -10.1, 1.60, 1.8, 1.20, 0.65)   # curved cabin proxy

    # Proxy V'Lille bike rack (5 bikes) on front-right sidewalk
    for i in range(5):
        bx = 5.0 + i * 0.72
        add_box(bm, bx, -9.6, 1.02, 0.35, 1.45, 0.95)

    return create_mesh_obj("Street_Proxies_Blockout", bm, col, mat)


# ---------------------------------------------------------------------------
# 6. Proxy 2-Car Siemens VAL 208 on Front-Left Curve (Matching Concept D)
# ---------------------------------------------------------------------------
def build_val208_proxy(col, mat):
    bm = bmesh.new()
    # Place 2 articulated cars cleanly inside the viaduct channel along the front-left straight/curve
    car_len = 3.30
    car_w = 1.72
    car_h = 2.40
    gap = 0.28
    s_lead = 50.6
    s_rear = s_lead - (car_len + gap)

    for idx, s_pos in enumerate((s_lead, s_rear)):
        pos2d, tan2d = sample_track_loop(s_pos)
        angle = math.atan2(tan2d.y, tan2d.x)
        # Local car box centered at origin, length along +X, width along Y, z from 0.25 to 0.25+car_h
        m = (
            Matrix.Translation((pos2d.x, pos2d.y, TRACK_DECK_Z + 0.22 + car_h * 0.5))
            @ Matrix.Rotation(angle, 4, "Z")
            @ Matrix.Diagonal((car_len, car_w, car_h, 1.0))
        )
        bmesh.ops.create_cube(bm, size=1.0, matrix=m)
        # Bogie undercarriage block
        mb = (
            Matrix.Translation((pos2d.x, pos2d.y, TRACK_DECK_Z + 0.14))
            @ Matrix.Rotation(angle, 4, "Z")
            @ Matrix.Diagonal((car_len * 0.82, car_w * 0.78, 0.28, 1.0))
        )
        bmesh.ops.create_cube(bm, size=1.0, matrix=mb)

    return create_mesh_obj("VAL208_Proxy_Blockout", bm, col, mat)


# ---------------------------------------------------------------------------
# Main Build
# ---------------------------------------------------------------------------
def main():
    reset_scene()
    col_arch = make_collection("Architecture")
    col_transit = make_collection("Transit")
    col_props = make_collection("Props")

    # Neutral clay tones so silhouette & massing separation read cleanly in clay renders
    mat_clay_plinth = make_clay_mat("Clay_Plinth", (0.68, 0.66, 0.64, 1.0))
    mat_clay_viaduct = make_clay_mat("Clay_Viaduct", (0.78, 0.76, 0.73, 1.0))
    mat_clay_bldg = make_clay_mat("Clay_Building", (0.74, 0.68, 0.63, 1.0))
    mat_clay_train = make_clay_mat("Clay_Train", (0.86, 0.86, 0.85, 1.0))

    obs = []
    obs.append(build_plinth(col_arch, mat_clay_plinth))
    obs.extend(build_viaduct(col_transit, mat_clay_viaduct))
    obs.append(build_station(col_transit, mat_clay_bldg))
    obs.append(build_beffroi(col_arch, mat_clay_bldg))
    obs.append(build_townhouses(col_arch, mat_clay_bldg))
    obs.append(build_corner_estaminet(col_arch, mat_clay_bldg))
    obs.append(build_street_proxies(col_props, mat_clay_plinth))
    obs.append(build_val208_proxy(col_transit, mat_clay_train))

    blend_path = os.path.join(WORK_DIR, "stage2_clay_blockout.blend")
    bpy.ops.wm.save_as_mainfile(filepath=blend_path)

    total_tris = sum(len(o.data.polygons) * 2 for o in obs if o.type == "MESH")
    print(f"Saved {blend_path} | objects={len(obs)} | approx_tris={total_tris}")


if __name__ == "__main__":
    main()
