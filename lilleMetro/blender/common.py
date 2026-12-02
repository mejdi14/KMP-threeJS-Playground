"""Shared Blender 5.3 headless utilities for the Littlest Lille Métro diorama.

Conventions:
- Metric units: 1 Blender unit = 1 meter.
- Blender +Z is Up (glTF Y-up export maps Blender +Z -> Three.js +Y).
- Blender -Y is Front (glTF Y-up export maps Blender -Y -> Three.js +Z).
- Blender +X is Right (glTF Y-up export maps Blender +X -> Three.js +X).
"""

import math
import os
import bpy
import bmesh
from mathutils import Vector, Matrix, Euler

ROOT_DIR = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
MODELS_DIR = os.path.join(ROOT_DIR, "src", "jsMain", "resources", "models")
REF_ASSETS_DIR = os.path.join(ROOT_DIR, "references", "assets")
WORK_DIR = os.path.join(os.path.dirname(__file__), "work")


def ensure_dirs():
    os.makedirs(MODELS_DIR, exist_ok=True)
    os.makedirs(WORK_DIR, exist_ok=True)


def reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.unit_settings.system = "METRIC"
    scene.unit_settings.scale_length = 1.0
    scene.render.engine = "BLENDER_EEVEE"
    return scene


def link_object(ob, collection=None):
    col = collection or bpy.context.scene.collection
    if ob.name not in col.objects:
        col.objects.link(ob)
    return ob


def make_collection(name, parent=None):
    col = bpy.data.collections.new(name)
    (parent or bpy.context.scene.collection).children.link(col)
    return col


def make_pbr_mat(
    name,
    color=(0.8, 0.8, 0.8, 1.0),
    roughness=0.55,
    metallic=0.0,
    emission=None,
    emission_strength=0.0,
    alpha=1.0,
    ior=1.45,
):
    """Create a clean Principled BSDF material (glTF-safe)."""
    if name in bpy.data.materials:
        return bpy.data.materials[name]
    mat = bpy.data.materials.new(name=name)
    nt = mat.node_tree
    bsdf = next(n for n in nt.nodes if n.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Base Color"].default_value = color
    bsdf.inputs["Roughness"].default_value = roughness
    bsdf.inputs["Metallic"].default_value = metallic
    bsdf.inputs["IOR"].default_value = ior
    if emission is not None and emission_strength > 0.0:
        bsdf.inputs["Emission Color"].default_value = emission
        bsdf.inputs["Emission Strength"].default_value = emission_strength
    if alpha < 0.999:
        bsdf.inputs["Alpha"].default_value = alpha
        if hasattr(mat, "blend_method"):
            try:
                mat.blend_method = "BLEND"
            except Exception:
                pass
    return mat


def make_textured_pbr_mat(
    name,
    diffuse_path,
    normal_path=None,
    roughness_path=None,
    uv_scale=1.0,
    tint=None,
    roughness_fallback=0.75,
    normal_strength=0.75,
):
    """Create a glTF-exportable image-textured Principled BSDF material."""
    if name in bpy.data.materials:
        return bpy.data.materials[name]
    mat = bpy.data.materials.new(name=name)
    nt = mat.node_tree
    nodes = nt.nodes
    links = nt.links
    bsdf = next(n for n in nodes if n.type == "BSDF_PRINCIPLED")

    tex_coord = nodes.new("ShaderNodeTexCoord")
    mapping = nodes.new("ShaderNodeMapping")
    mapping.inputs["Scale"].default_value = (uv_scale, uv_scale, uv_scale)
    links.new(tex_coord.outputs["UV"], mapping.inputs["Vector"])

    def load_img(path, is_data=False):
        img = bpy.data.images.load(path, check_existing=True)
        img.colorspace_settings.name = "Non-Color" if is_data else "sRGB"
        try:
            img.pack()
        except Exception:
            pass
        return img

    if diffuse_path and os.path.exists(diffuse_path):
        tex_d = nodes.new("ShaderNodeTexImage")
        tex_d.image = load_img(diffuse_path, is_data=False)
        links.new(mapping.outputs["Vector"], tex_d.inputs["Vector"])
        if tint is not None:
            mix = nodes.new("ShaderNodeMix")
            mix.data_type = "RGBA"
            mix.blend_type = "MULTIPLY"
            mix.inputs["Factor"].default_value = 0.35
            mix.inputs["B"].default_value = tint
            links.new(tex_d.outputs["Color"], mix.inputs["A"])
            links.new(mix.outputs["Result"], bsdf.inputs["Base Color"])
        else:
            links.new(tex_d.outputs["Color"], bsdf.inputs["Base Color"])

    if roughness_path and os.path.exists(roughness_path):
        tex_r = nodes.new("ShaderNodeTexImage")
        tex_r.image = load_img(roughness_path, is_data=True)
        links.new(mapping.outputs["Vector"], tex_r.inputs["Vector"])
        links.new(tex_r.outputs["Color"], bsdf.inputs["Roughness"])
    else:
        bsdf.inputs["Roughness"].default_value = roughness_fallback

    if normal_path and os.path.exists(normal_path):
        tex_n = nodes.new("ShaderNodeTexImage")
        tex_n.image = load_img(normal_path, is_data=True)
        links.new(mapping.outputs["Vector"], tex_n.inputs["Vector"])
        nmap = nodes.new("ShaderNodeNormalMap")
        nmap.inputs["Strength"].default_value = normal_strength
        links.new(tex_n.outputs["Color"], nmap.inputs["Color"])
        links.new(nmap.outputs["Normal"], bsdf.inputs["Normal"])

    return mat


def box_uv_project(bm, scale=0.5):
    """Assign clean tri-planar/box-projected UVs to every loop in a bmesh."""
    uv_layer = bm.loops.layers.uv.verify()
    for face in bm.faces:
        n = face.normal
        ax, ay, az = abs(n.x), abs(n.y), abs(n.z)
        for loop in face.loops:
            co = loop.vert.co
            if az >= ax and az >= ay:
                u, v = co.x * scale, co.y * scale
            elif ax >= ay and ax >= az:
                u, v = co.y * scale, co.z * scale
            else:
                u, v = co.x * scale, co.z * scale
            loop[uv_layer].uv = (u, v)


def add_box(bm, center, size, rot_euler=(0.0, 0.0, 0.0), bevel=0.0, bevel_segs=2, mat_index=0):
    """Add a box into bmesh with optional bevel and material index."""
    sx, sy, sz = size
    mat_scale = Matrix.Diagonal((sx, sy, sz, 1.0))
    mat_rot = Euler(rot_euler, "XYZ").to_matrix().to_4x4()
    mat_loc = Matrix.Translation(Vector(center))
    xform = mat_loc @ mat_rot @ mat_scale

    ret = bmesh.ops.create_cube(bm, size=1.0, matrix=xform)
    verts = ret["verts"]
    faces = list({f for v in verts for f in v.link_faces})
    edges = list({e for v in verts for e in v.link_edges})

    if bevel > 0.0:
        b_ret = bmesh.ops.bevel(
            bm,
            geom=edges,
            offset=bevel,
            offset_type="OFFSET",
            segments=bevel_segs,
            profile=0.5,
            affect="EDGES",
            clamp_overlap=True,
        )
        faces = list(set(faces) | set(b_ret.get("faces", [])))

    for f in faces:
        if f.is_valid:
            f.material_index = mat_index
    return faces


def add_cylinder(
    bm,
    center,
    radius1,
    radius2=None,
    depth=1.0,
    segments=16,
    rot_euler=(0.0, 0.0, 0.0),
    mat_index=0,
    cap_ends=True,
):
    if radius2 is None:
        radius2 = radius1
    mat_rot = Euler(rot_euler, "XYZ").to_matrix().to_4x4()
    mat_loc = Matrix.Translation(Vector(center))
    xform = mat_loc @ mat_rot
    ret = bmesh.ops.create_cone(
        bm,
        cap_ends=cap_ends,
        cap_tris=False,
        segments=segments,
        radius1=radius1,
        radius2=radius2,
        depth=depth,
        matrix=xform,
    )
    verts = ret["verts"]
    faces = list({f for v in verts for f in v.link_faces})
    for f in faces:
        if f.is_valid:
            f.material_index = mat_index
    return faces


def add_icosphere(bm, center, radius, subdivisions=2, scale=(1.0, 1.0, 1.0), mat_index=0):
    mat_scale = Matrix.Diagonal((scale[0], scale[1], scale[2], 1.0))
    mat_loc = Matrix.Translation(Vector(center))
    xform = mat_loc @ mat_scale
    ret = bmesh.ops.create_icosphere(
        bm, subdivisions=subdivisions, radius=radius, matrix=xform
    )
    verts = ret["verts"]
    faces = list({f for v in verts for f in v.link_faces})
    for f in faces:
        if f.is_valid:
            f.material_index = mat_index
    return faces


def finalize_bmesh_object(
    name,
    bm,
    materials,
    collection=None,
    uv_scale=0.5,
    smooth=False,
    triangulate_ngons=True,
):
    """Clean, UV-project, assign materials, and create a Blender mesh object."""
    bmesh.ops.dissolve_degenerate(bm, dist=1e-4, edges=bm.edges)
    loose_edges = [e for e in bm.edges if not e.link_faces]
    if loose_edges:
        bmesh.ops.delete(bm, geom=loose_edges, context="EDGES")
    loose_verts = [v for v in bm.verts if not v.link_edges]
    if loose_verts:
        bmesh.ops.delete(bm, geom=loose_verts, context="VERTS")
    if triangulate_ngons:
        ngons = [f for f in bm.faces if len(f.verts) > 4]
        if ngons:
            bmesh.ops.triangulate(bm, faces=ngons)
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    box_uv_project(bm, scale=uv_scale)

    me = bpy.data.meshes.new(name)
    bm.to_mesh(me)
    bm.free()

    for m in materials:
        me.materials.append(m)

    me.polygons.foreach_set("use_smooth", [smooth] * len(me.polygons))
    me.update()

    ob = bpy.data.objects.new(name, me)
    link_object(ob, collection=collection)
    return ob


def export_glb(filepath, objects=None):
    """Export scene or selected objects to a clean Y-up glTF 2.0 binary (.glb)."""
    ensure_dirs()
    bpy.ops.object.select_all(action="DESELECT")
    if objects is not None:
        for ob in objects:
            ob.select_set(True)
        use_sel = True
    else:
        use_sel = False

    bpy.ops.export_scene.gltf(
        filepath=filepath,
        export_format="GLB",
        use_selection=use_sel,
        export_yup=True,
        export_apply=True,
        export_texcoords=True,
        export_normals=True,
        export_materials="EXPORT",
        export_image_format="AUTO",
        export_lights=False,
        export_cameras=False,
    )
    size = os.path.getsize(filepath) if os.path.exists(filepath) else 0
    return {"path": filepath, "bytes": size}
