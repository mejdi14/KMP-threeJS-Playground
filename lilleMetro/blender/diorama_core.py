"""Shared geometry, track-spline, and hard-surface bmesh helpers for 'Littlest Lille'.

Conventions:
- Metric units: 1 Blender unit = 1 meter.
- Blender +Z is Up (glTF Y-up export maps Blender +Z -> Three.js +Y).
- Plinth bottom sits at z = 0.0 (ground_z = 0.0).
- Street surface sits at z = 0.85; raised sidewalks sit at z = 1.02.
- Elevated VAL viaduct running deck sits at z = 4.85.
"""

import math
import os
import bpy
import bmesh
from mathutils import Vector, Matrix

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
WORK_DIR = os.path.join(os.path.dirname(__file__), "work")
MODELS_DIR = os.path.join(ROOT_DIR, "src", "jsMain", "resources", "models")
REF_ASSETS_DIR = os.path.join(ROOT_DIR, "references", "assets")
os.makedirs(WORK_DIR, exist_ok=True)
os.makedirs(MODELS_DIR, exist_ok=True)

# ---------------------------------------------------------------------------
# Locked Concept D Track Loop Constants (Rounded Rectangle in XY)
# ---------------------------------------------------------------------------
TRACK_HX = 8.6          # half-extent in X
TRACK_HY = 8.6          # half-extent in Y
TRACK_R = 4.2           # corner arc radius
TRACK_DECK_Z = 4.85     # rubber-tyre running surface Z
STREET_Z = 0.85
SIDEWALK_Z = 1.02


def track_loop_length():
    sx = 2.0 * (TRACK_HX - TRACK_R)
    sy = 2.0 * (TRACK_HY - TRACK_R)
    return 2.0 * sx + 2.0 * sy + 2.0 * math.pi * TRACK_R


def rounded_rect_points(hx, hy, r, segs_per_arc=20, segs_per_straight=8):
    """Return ordered CCW list of Vector((x, y)) points along a rounded rectangle."""
    cx = hx - r
    cy = hy - r
    pts = []
    corners = [
        (cx, cy, 0.0, math.pi * 0.5),
        (-cx, cy, math.pi * 0.5, math.pi),
        (-cx, -cy, math.pi, math.pi * 1.5),
        (cx, -cy, math.pi * 1.5, math.pi * 2.0),
    ]
    for i, (ox, oy, a0, a1) in enumerate(corners):
        for s in range(segs_per_arc):
            t = s / segs_per_arc
            a = a0 + (a1 - a0) * t
            pts.append(Vector((ox + r * math.cos(a), oy + r * math.sin(a))))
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
                return p0.lerp(p1, u), (p1 - p0).normalized()
            else:
                center, a0, a1 = seg[1], seg[2], seg[3]
                a = a0 + (a1 - a0) * u
                pos = Vector((center.x + r * math.cos(a), center.y + r * math.sin(a)))
                tan = Vector((-math.sin(a), math.cos(a))).normalized()
                return pos, tan
        acc += length
    return Vector((hx, 0.0)), Vector((0.0, 1.0))


# ---------------------------------------------------------------------------
# Scene & Material Helpers
# ---------------------------------------------------------------------------
def reset_scene(engine="BLENDER_WORKBENCH"):
    bpy.ops.wm.read_factory_settings(use_empty=True)
    sc = bpy.context.scene
    sc.unit_settings.system = "METRIC"
    sc.unit_settings.scale_length = 1.0
    sc.render.engine = engine
    return sc


def make_collection(name, parent=None):
    col = bpy.data.collections.new(name)
    (parent or bpy.context.scene.collection).children.link(col)
    return col


def make_mat(name, color=(0.75, 0.72, 0.68, 1.0), roughness=0.78, metallic=0.0,
             emission=None, emission_strength=0.0, alpha=1.0):
    if name in bpy.data.materials:
        return bpy.data.materials[name]
    mat = bpy.data.materials.new(name=name)
    bsdf = next(n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Base Color"].default_value = color
    bsdf.inputs["Roughness"].default_value = roughness
    bsdf.inputs["Metallic"].default_value = metallic
    if emission is not None and emission_strength > 0.0:
        bsdf.inputs["Emission Color"].default_value = emission
        bsdf.inputs["Emission Strength"].default_value = emission_strength
    if alpha < 0.999:
        bsdf.inputs["Alpha"].default_value = alpha
    mat.diffuse_color = color
    return mat


def create_mesh_obj(name, bm, col, materials, smooth_angle_deg=None):
    """Finalize bmesh into a clean Blender object with zero degenerate geo and outward normals."""
    bmesh.ops.dissolve_degenerate(bm, dist=1e-4, edges=bm.edges)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()
    if not me.uv_layers:
        me.uv_layers.new(name="UVMap")
    if smooth_angle_deg is not None:
        rad = math.radians(smooth_angle_deg)
        for p in me.polygons:
            p.use_smooth = True
        # Mark sharp edges above threshold via sharp_edge attribute
        bm_tmp = bmesh.new()
        bm_tmp.from_mesh(me)
        bm_tmp.edges.ensure_lookup_table()
        sharp_idx = [e.index for e in bm_tmp.edges if e.calc_face_angle(0.0) > rad]
        bm_tmp.free()
        if sharp_idx:
            sh = me.attributes.get("sharp_edge") or me.attributes.new("sharp_edge", "BOOLEAN", "EDGE")
            for idx in sharp_idx:
                sh.data[idx].value = True
    ob = bpy.data.objects.new(name, me)
    col.objects.link(ob)
    if isinstance(materials, (list, tuple)):
        for m in materials:
            ob.data.materials.append(m)
    elif materials is not None:
        ob.data.materials.append(materials)
    return ob


# ---------------------------------------------------------------------------
# Clean BMesh Hard-Surface Primitives (with per-face material_index support)
# ---------------------------------------------------------------------------
def _tag_faces(faces, mat_idx):
    for f in faces:
        f.material_index = mat_idx


def add_box(bm, cx, cy, z0, sx, sy, sz, mat_idx=0, rot_z=0.0):
    """Add a closed box with bottom at z0, centered at (cx, cy), optional yaw rot_z."""
    m = (
        Matrix.Translation((cx, cy, z0 + sz * 0.5))
        @ Matrix.Rotation(rot_z, 4, "Z")
        @ Matrix.Diagonal((sx, sy, sz, 1.0))
    )
    res = bmesh.ops.create_cube(bm, size=1.0, matrix=m)
    verts = res["verts"]
    faces = list({f for v in verts for f in v.link_faces})
    _tag_faces(faces, mat_idx)
    return faces


def add_beveled_box(bm, cx, cy, z0, sx, sy, sz, bevel=0.04, segments=2, mat_idx=0, rot_z=0.0):
    """Add a cleanly beveled closed box."""
    m = (
        Matrix.Translation((cx, cy, z0 + sz * 0.5))
        @ Matrix.Rotation(rot_z, 4, "Z")
        @ Matrix.Diagonal((sx, sy, sz, 1.0))
    )
    res = bmesh.ops.create_cube(bm, size=1.0, matrix=m)
    verts = res["verts"]
    orig_faces = list({f for v in verts for f in v.link_faces})
    edges = list({e for v in verts for e in v.link_edges})
    b_res = bmesh.ops.bevel(
        bm,
        geom=edges,
        offset=min(bevel, min(sx, sy, sz) * 0.35),
        offset_type="OFFSET",
        segments=segments,
        profile=0.5,
        affect="EDGES",
        clamp_overlap=True,
    )
    faces = [f for f in orig_faces if f.is_valid] + [f for f in b_res.get("faces", []) if f.is_valid]
    _tag_faces(faces, mat_idx)
    return faces


def add_cylinder(bm, cx, cy, z0, radius, height, segs=12, mat_idx=0, rot_euler=None):
    """Add a closed cylinder with bottom at z0 (or oriented via rot_euler around its center)."""
    m = Matrix.Translation((cx, cy, z0 + height * 0.5))
    if rot_euler is not None:
        m = m @ rot_euler.to_matrix().to_4x4()
    res = bmesh.ops.create_cone(
        bm,
        cap_ends=True,
        cap_tris=False,
        segments=segs,
        radius1=radius,
        radius2=radius,
        depth=height,
        matrix=m,
    )
    verts = res["verts"]
    faces = list({f for v in verts for f in v.link_faces})
    _tag_faces(faces, mat_idx)
    return faces


def add_cone(bm, cx, cy, z0, r1, r2, height, segs=12, mat_idx=0):
    m = Matrix.Translation((cx, cy, z0 + height * 0.5))
    res = bmesh.ops.create_cone(
        bm, cap_ends=True, cap_tris=False, segments=segs, radius1=r1, radius2=r2, depth=height, matrix=m
    )
    verts = res["verts"]
    faces = list({f for v in verts for f in v.link_faces})
    _tag_faces(faces, mat_idx)
    return faces


def add_extruded_poly(bm, pts_xy, z0, z1, mat_idx=0, top_mat_idx=None):
    """Extrude a 2D CCW polygon from z0 to z1 as a closed manifold solid."""
    bot = [bm.verts.new((p.x, p.y, z0)) for p in pts_xy]
    top = [bm.verts.new((p.x, p.y, z1)) for p in pts_xy]
    n = len(pts_xy)
    faces = []
    f_bot = bm.faces.new(list(reversed(bot)))
    f_bot.material_index = mat_idx
    faces.append(f_bot)
    f_top = bm.faces.new(top)
    f_top.material_index = top_mat_idx if top_mat_idx is not None else mat_idx
    faces.append(f_top)
    for i in range(n):
        j = (i + 1) % n
        f = bm.faces.new((bot[i], bot[j], top[j], top[i]))
        f.material_index = mat_idx
        faces.append(f)
    return faces


def add_prism_y(bm, cx, y0, y1, half_w, z_eave, z_peak, mat_idx=0):
    """Add a closed triangular roof prism along Y from y0 to y1."""
    v0 = bm.verts.new((cx - half_w, y0, z_eave))
    v1 = bm.verts.new((cx + half_w, y0, z_eave))
    v2 = bm.verts.new((cx, y0, z_peak))
    v3 = bm.verts.new((cx - half_w, y1, z_eave))
    v4 = bm.verts.new((cx + half_w, y1, z_eave))
    v5 = bm.verts.new((cx, y1, z_peak))
    fs = [
        bm.faces.new((v0, v2, v1)),
        bm.faces.new((v3, v4, v5)),
        bm.faces.new((v0, v1, v4, v3)),
        bm.faces.new((v1, v2, v5, v4)),
        bm.faces.new((v2, v0, v3, v5)),
    ]
    _tag_faces(fs, mat_idx)
    return fs


def add_catenary_tube(bm, p0, p1, sag=0.45, radius=0.022, segs_len=14, segs_rad=6, mat_idx=0):
    """Build a closed tubular catenary wire between Vector p0 and p1 (watertight capped ends)."""
    p0 = Vector(p0)
    p1 = Vector(p1)
    pts = []
    for i in range(segs_len + 1):
        t = i / segs_len
        p = p0.lerp(p1, t)
        p.z -= 4.0 * sag * t * (1.0 - t)
        pts.append(p)

    rings = []
    up = Vector((0, 0, 1))
    for i, p in enumerate(pts):
        if i == 0:
            tan = (pts[1] - pts[0]).normalized()
        elif i == len(pts) - 1:
            tan = (pts[-1] - pts[-2]).normalized()
        else:
            tan = (pts[i + 1] - pts[i - 1]).normalized()
        ref = up if abs(tan.dot(up)) < 0.95 else Vector((1, 0, 0))
        u = tan.cross(ref).normalized()
        v = tan.cross(u).normalized()
        ring = []
        for k in range(segs_rad):
            a = 2.0 * math.pi * k / segs_rad
            off = u * (radius * math.cos(a)) + v * (radius * math.sin(a))
            ring.append(bm.verts.new(p + off))
        rings.append(ring)

    faces = []
    for i in range(len(rings) - 1):
        r0, r1 = rings[i], rings[i + 1]
        for k in range(segs_rad):
            kn = (k + 1) % segs_rad
            faces.append(bm.faces.new((r0[k], r1[k], r1[kn], r0[kn])))
    faces.append(bm.faces.new(list(reversed(rings[0]))))
    faces.append(bm.faces.new(rings[-1]))
    _tag_faces(faces, mat_idx)
    return faces


def add_window_unit(bm, center_pos, normal_dir, width, height, frame_mat=0, glass_mat=1, sill_mat=2,
                    mullions_x=1, mullions_z=1):
    """Build a proud architectural window unit (outer frame, recessed glass, mullions, stone sill & lintel).

    center_pos lies on the wall face; geometry embeds 0.04m into the wall and projects out cleanly
    to guarantee zero z-fighting and zero floating.
    """
    n = Vector(normal_dir).normalized()
    up = Vector((0, 0, 1))
    right = up.cross(n).normalized()
    # Build local-to-world matrix: local X = right, local Y = n (outward), local Z = up
    rot = Matrix((
        (right.x, n.x, up.x, center_pos.x),
        (right.y, n.y, up.y, center_pos.y),
        (right.z, n.z, up.z, center_pos.z),
        (0.0, 0.0, 0.0, 1.0),
    ))

    def local_box(lx, ly, lz, sx, sy, sz, m_idx):
        m = rot @ Matrix.Translation((lx, ly, lz)) @ Matrix.Diagonal((sx, sy, sz, 1.0))
        res = bmesh.ops.create_cube(bm, size=1.0, matrix=m)
        fs = list({f for v in res["verts"] for f in v.link_faces})
        _tag_faces(fs, m_idx)

    ft = 0.065  # frame thickness
    # Recessed glass pane sitting cleanly proud of wall (ly in [-0.02, +0.036])
    local_box(0.0, 0.008, 0.0, width - ft * 2.0 - 0.01, 0.056, height - ft * 2.0 - 0.01, glass_mat)
    # Outer frame surround: left/right stiles (ly in [-0.035, +0.085]); top/bottom rails (ly in [-0.025, +0.065]) -> 20mm clear!
    local_box(-width * 0.5 + ft * 0.5, 0.025, 0.0, ft, 0.12, height, frame_mat)
    local_box(width * 0.5 - ft * 0.5, 0.025, 0.0, ft, 0.12, height, frame_mat)
    inner_w = width - ft * 2.0 - 0.012
    local_box(0.0, 0.020, height * 0.5 - ft * 0.5, inner_w, 0.09, ft, frame_mat)
    local_box(0.0, 0.020, -height * 0.5 + ft * 0.5, inner_w, 0.09, ft, frame_mat)
    # Cross mullions embedded solidly into glass & stiles, staggered by 14mm in ly
    inner_h = height - ft * 2.0 - 0.016
    for ix in range(1, mullions_x + 1):
        lx = -width * 0.5 + width * ix / (mullions_x + 1)
        local_box(lx, 0.038, 0.0, 0.032, 0.044, inner_h, frame_mat)
    for iz in range(1, mullions_z + 1):
        lz = -height * 0.5 + height * iz / (mullions_z + 1)
        local_box(0.0, 0.048, lz, inner_w + 0.02, 0.046, 0.032, frame_mat)
    # Stone sill & lintel (clear of frame vertically by 12mm, staggered in ly)
    local_box(0.0, 0.065, -height * 0.5 - 0.060, width + 0.16, 0.19, 0.09, sill_mat)
    local_box(0.0, 0.052, height * 0.5 + 0.062, width + 0.12, 0.15, 0.10, sill_mat)
