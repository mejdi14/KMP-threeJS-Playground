"""Stage 5 — Stylized Hand-Painted Look-Dev, Cycles AO/Curvature/Weathering Baking & glTF Export.

Pipeline:
1. Loads `stage4_diorama.blend` (removes static VAL208 preview before export) and `stage4_val208.blend`.
2. Builds rich Littlest Tokyo-inspired Cycles node shaders using local CC0 PBR textures
   (`red_brick_03`, `preconcrete_wall_001`) + Cycles Ambient Occlusion + Curvature/Pointiness
   edge highlights + World-Z vertical grime/weathering + warm Emissive windows & lamps.
3. Unwraps clean non-overlapping UVs (`UVMap_Bake`) across 2 packed 2K diorama atlases
   (`Buildings` 2K + `Street` 2K) plus 1 dedicated 1K atlas for `VAL208`, keeping
   `Signage_Decals` on its razor-sharp 2K `signage_atlas.png` and `PSD_Door_*` clean.
4. Bakes Cycles Diffuse (with AO + curvature + weathering), Roughness, and Emit on Metal GPU.
5. Rewires to lightweight glTF-safe baked Principled BSDF materials, saves `stage5_diorama_baked.blend`
   & `stage5_val208_baked.blend`, and exports:
   - `lilleMetro/src/jsMain/resources/models/lille_station_diorama.glb`
   - `lilleMetro/src/jsMain/resources/models/val208_metro.glb`
6. Renders a 4-panel Cycles Beauty Sheet (`stage5_beauty_sheet.png`) showing Hero 3/4, Back 3/4,
   Corner Close-up, and Dusk Emissive mood.

Run:
  /opt/homebrew/bin/blender -b --factory-startup --python-exit-code 1 -P lilleMetro/blender/stage5_lookdev_bake_export.py
"""

import math
import os
import sys
import bpy
import numpy as np
from mathutils import Vector

sys.path.insert(0, os.path.dirname(__file__))
import diorama_core as dc

TEX_DIR = os.path.join(dc.WORK_DIR, "textures")
BAKE_DIR = os.path.join(dc.WORK_DIR, "bakes")
os.makedirs(BAKE_DIR, exist_ok=True)

BRICK_DIFF = os.path.join(dc.REF_ASSETS_DIR, "brick", "red_brick_03_diffuse.jpg")
CONCRETE_DIFF = os.path.join(dc.REF_ASSETS_DIR, "concrete", "preconcrete_wall_001_diffuse.jpg")
HDRI_PATH = os.path.join(dc.REF_ASSETS_DIR, "evening_road_01_puresky_1k.hdr")


def setup_cycles_gpu(samples=16, use_gpu=False):
    sc = bpy.context.scene
    sc.render.engine = "CYCLES"
    sc.cycles.samples = samples
    sc.cycles.use_adaptive_sampling = True
    sc.cycles.use_denoising = False
    if use_gpu:
        try:
            prefs = bpy.context.preferences.addons["cycles"].preferences
            for dev_type in ("METAL", "OPTIX", "CUDA", "HIP"):
                try:
                    prefs.compute_device_type = dev_type
                    prefs.get_devices()
                    gpu_found = False
                    for d in prefs.devices:
                        d.use = (d.type != "CPU")
                        if d.type != "CPU":
                            gpu_found = True
                    if gpu_found:
                        sc.cycles.device = "GPU"
                        print(f"Cycles GPU enabled: {dev_type}", flush=True)
                        return
                except Exception:
                    continue
        except Exception as e:
            print(f"GPU init note: {e}", flush=True)
    sc.cycles.device = "CPU"
    print(f"Cycles CPU multi-core enabled (samples={samples})", flush=True)


def build_stylized_cycles_shader(
    mat,
    base_color,
    roughness=0.78,
    metallic=0.0,
    tex_path=None,
    tex_scale=0.35,
    tex_mix=0.55,
    ao_dist=1.8,
    ao_strength=0.72,
    edge_lift=0.14,
    grime_z_low=0.85,
    grime_z_high=3.2,
    grime_strength=0.22,
    emission_color=None,
    emission_strength=0.0,
    use_existing_uv_image=False,
):
    """Build a Littlest Tokyo hand-painted Cycles shader with AO + Curvature + World-Z weathering."""
    nt = mat.node_tree
    nodes, links = nt.nodes, nt.links

    existing_img = None
    if use_existing_uv_image:
        for n in nodes:
            if n.type == "TEX_IMAGE" and n.image is not None:
                existing_img = n.image
                break

    nodes.clear()
    out = nodes.new("ShaderNodeOutputMaterial")
    bsdf = nodes.new("ShaderNodeBsdfPrincipled")
    bsdf.inputs["Metallic"].default_value = metallic
    links.new(bsdf.outputs["BSDF"], out.inputs["Surface"])

    # Geometry & World Position for procedural weathering + curvature
    geom = nodes.new("ShaderNodeNewGeometry")
    tex_coord = nodes.new("ShaderNodeTexCoord")

    # 1. Base Albedo (either existing UV image, box-projected CC0 texture, or solid stylized color)
    if existing_img is not None:
        tex_n = nodes.new("ShaderNodeTexImage")
        tex_n.image = existing_img
        links.new(tex_coord.outputs["UV"], tex_n.inputs["Vector"])
        base_sock = tex_n.outputs["Color"]
    elif tex_path and os.path.exists(tex_path):
        mapping = nodes.new("ShaderNodeMapping")
        mapping.inputs["Scale"].default_value = (tex_scale, tex_scale, tex_scale)
        links.new(tex_coord.outputs["Object"], mapping.inputs["Vector"])
        tex_n = nodes.new("ShaderNodeTexImage")
        img = bpy.data.images.load(tex_path, check_existing=True)
        img.colorspace_settings.name = "sRGB"
        tex_n.image = img
        tex_n.projection = "BOX"
        tex_n.projection_blend = 0.25
        links.new(mapping.outputs["Vector"], tex_n.inputs["Vector"])

        mix_base = nodes.new("ShaderNodeMix")
        mix_base.data_type = "RGBA"
        mix_base.blend_type = "MIX"
        mix_base.inputs["Factor"].default_value = tex_mix
        mix_base.inputs[6].default_value = base_color
        links.new(tex_n.outputs["Color"], mix_base.inputs[7])
        # Warm multiply tint so CC0 textures harmonize with our storybook palette
        mix_tint = nodes.new("ShaderNodeMix")
        mix_tint.data_type = "RGBA"
        mix_tint.blend_type = "MULTIPLY"
        mix_tint.inputs["Factor"].default_value = 0.42
        links.new(mix_base.outputs[2], mix_tint.inputs[6])
        mix_tint.inputs[7].default_value = base_color
        base_sock = mix_tint.outputs[2]
    else:
        # Subtle painterly color breakup noise on flat stylized surfaces
        noise = nodes.new("ShaderNodeTexNoise")
        noise.inputs["Scale"].default_value = 2.4
        noise.inputs["Detail"].default_value = 4.0
        links.new(geom.outputs["Position"], noise.inputs["Vector"])

        ramp_n = nodes.new("ShaderNodeValToRGB")
        c_lo = tuple(max(0.0, c * 0.88) for c in base_color[:3]) + (1.0,)
        c_hi = tuple(min(1.0, c * 1.08) for c in base_color[:3]) + (1.0,)
        ramp_n.color_ramp.elements[0].position = 0.25
        ramp_n.color_ramp.elements[0].color = c_lo
        ramp_n.color_ramp.elements[1].position = 0.78
        ramp_n.color_ramp.elements[1].color = c_hi
        links.new(noise.outputs["Fac"], ramp_n.inputs["Fac"])
        base_sock = ramp_n.outputs["Color"]

    # 2. World-Z Vertical Grime / Weathering Gradient (darker damp base near street, warmer sunlit tops)
    sep = nodes.new("ShaderNodeSeparateXYZ")
    links.new(geom.outputs["Position"], sep.inputs["Vector"])
    map_z = nodes.new("ShaderNodeMapRange")
    map_z.inputs["From Min"].default_value = grime_z_low
    map_z.inputs["From Max"].default_value = grime_z_high
    map_z.inputs["To Min"].default_value = 0.0
    map_z.inputs["To Max"].default_value = 1.0
    map_z.clamp = True
    links.new(sep.outputs["Z"], map_z.inputs["Value"])

    mix_grime = nodes.new("ShaderNodeMix")
    mix_grime.data_type = "RGBA"
    mix_grime.blend_type = "MULTIPLY"
    mix_grime.inputs["Factor"].default_value = grime_strength
    links.new(base_sock, mix_grime.inputs[6])
    # Ramp from warm-dark street grime to clean white aloft
    ramp_g = nodes.new("ShaderNodeValToRGB")
    ramp_g.color_ramp.elements[0].position = 0.0
    ramp_g.color_ramp.elements[0].color = (0.48, 0.44, 0.40, 1.0)
    ramp_g.color_ramp.elements[1].position = 1.0
    ramp_g.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
    links.new(map_z.outputs["Result"], ramp_g.inputs["Fac"])
    links.new(ramp_g.outputs["Color"], mix_grime.inputs[7])

    # 3. Curvature / Pointiness Soft Edge Highlight (Littlest Tokyo hand-painted bevel warmth)
    ramp_edge = nodes.new("ShaderNodeValToRGB")
    ramp_edge.color_ramp.elements[0].position = 0.48
    ramp_edge.color_ramp.elements[0].color = (0.0, 0.0, 0.0, 1.0)
    ramp_edge.color_ramp.elements[1].position = 0.58
    ramp_edge.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
    links.new(geom.outputs["Pointiness"], ramp_edge.inputs["Fac"])

    mix_edge = nodes.new("ShaderNodeMix")
    mix_edge.data_type = "RGBA"
    mix_edge.blend_type = "SCREEN"
    mix_edge.inputs["Factor"].default_value = edge_lift
    links.new(mix_grime.outputs[2], mix_edge.inputs[6])
    links.new(ramp_edge.outputs["Color"], mix_edge.inputs[7])

    # 4. Cycles Ambient Occlusion (rich warm-charcoal contact shadow in every crevice & under viaduct!)
    ao = nodes.new("ShaderNodeAmbientOcclusion")
    ao.samples = 8
    ao.only_local = False
    ao.inputs["Distance"].default_value = ao_dist

    ramp_ao = nodes.new("ShaderNodeValToRGB")
    ramp_ao.color_ramp.elements[0].position = 0.05
    ramp_ao.color_ramp.elements[0].color = (0.24, 0.21, 0.23, 1.0)
    ramp_ao.color_ramp.elements[1].position = 0.92
    ramp_ao.color_ramp.elements[1].color = (1.0, 1.0, 1.0, 1.0)
    links.new(ao.outputs["AO"], ramp_ao.inputs["Fac"])

    mix_ao = nodes.new("ShaderNodeMix")
    mix_ao.data_type = "RGBA"
    mix_ao.blend_type = "MULTIPLY"
    mix_ao.inputs["Factor"].default_value = ao_strength
    links.new(mix_edge.outputs[2], mix_ao.inputs[6])
    links.new(ramp_ao.outputs["Color"], mix_ao.inputs[7])

    links.new(mix_ao.outputs[2], bsdf.inputs["Base Color"])

    # 5. Subtle Roughness Breakup (matte storybook tactile feel)
    r_noise = nodes.new("ShaderNodeTexNoise")
    r_noise.inputs["Scale"].default_value = 3.8
    r_noise.inputs["Detail"].default_value = 3.0
    links.new(geom.outputs["Position"], r_noise.inputs["Vector"])
    r_map = nodes.new("ShaderNodeMapRange")
    r_map.inputs["To Min"].default_value = max(0.08, roughness - 0.10)
    r_map.inputs["To Max"].default_value = min(0.98, roughness + 0.10)
    links.new(r_noise.outputs["Fac"], r_map.inputs["Value"])
    links.new(r_map.outputs["Result"], bsdf.inputs["Roughness"])

    # 6. Emissive pass (warm windows, streetlamps, station gallery, headlights)
    if emission_color is not None and emission_strength > 0.0:
        bsdf.inputs["Emission Color"].default_value = emission_color
        bsdf.inputs["Emission Strength"].default_value = emission_strength


def srgb(r, g, b, a=1.0):
    """Convert intuitive sRGB 0..1 values to Blender linear RGB for rich storybook colors."""
    return (pow(r, 2.2), pow(g, 2.2), pow(b, 2.2), a)


def apply_diorama_lookdev_materials():
    """Upgrade all Stage 4 diorama materials into rich Littlest Tokyo Cycles look-dev shaders."""
    specs = {
        "M_Plinth": dict(base_color=srgb(0.32, 0.30, 0.28), roughness=0.86, ao_dist=1.4, ao_strength=0.68, grime_z_low=0.0, grime_z_high=0.9, grime_strength=0.28),
        "M_Street_Markings": dict(base_color=(1, 1, 1, 1), roughness=0.84, ao_dist=2.2, ao_strength=0.78, edge_lift=0.0, grime_strength=0.0, use_existing_uv_image=True),
        "M_Sidewalk": dict(base_color=srgb(0.68, 0.64, 0.57), roughness=0.84, tex_path=CONCRETE_DIFF, tex_scale=0.45, tex_mix=0.42, ao_dist=1.6, ao_strength=0.74),
        "M_Concrete": dict(base_color=srgb(0.76, 0.72, 0.65), roughness=0.82, tex_path=CONCRETE_DIFF, tex_scale=0.35, tex_mix=0.52, ao_dist=2.0, ao_strength=0.78, grime_z_low=1.0, grime_z_high=5.2, grime_strength=0.26),
        "M_Concrete_Dark": dict(base_color=srgb(0.48, 0.45, 0.41), roughness=0.86, tex_path=CONCRETE_DIFF, tex_scale=0.40, tex_mix=0.45, ao_dist=1.8, ao_strength=0.80),
        "M_GuideRail_White": dict(base_color=srgb(0.95, 0.94, 0.91), roughness=0.42, ao_dist=1.0, ao_strength=0.55),
        "M_Brick_Red": dict(base_color=srgb(0.66, 0.27, 0.19), roughness=0.82, tex_path=BRICK_DIFF, tex_scale=0.55, tex_mix=0.58, ao_dist=1.8, ao_strength=0.78, grime_z_low=1.0, grime_z_high=4.5, grime_strength=0.26),
        "M_Brick_Warm": dict(base_color=srgb(0.75, 0.36, 0.24), roughness=0.82, tex_path=BRICK_DIFF, tex_scale=0.55, tex_mix=0.55, ao_dist=1.8, ao_strength=0.78, grime_z_low=1.0, grime_z_high=4.5, grime_strength=0.24),
        "M_Limestone": dict(base_color=srgb(0.88, 0.82, 0.70), roughness=0.78, tex_path=CONCRETE_DIFF, tex_scale=0.50, tex_mix=0.22, ao_dist=1.6, ao_strength=0.72, edge_lift=0.18),
        "M_Slate_Roof": dict(base_color=srgb(0.24, 0.29, 0.38), roughness=0.68, ao_dist=1.4, ao_strength=0.72, edge_lift=0.16, grime_strength=0.10),
        "M_Wood_Dark": dict(base_color=srgb(0.30, 0.18, 0.12), roughness=0.68, ao_dist=1.2, ao_strength=0.72),
        "M_Frame_White": dict(base_color=srgb(0.93, 0.91, 0.85), roughness=0.50, ao_dist=0.9, ao_strength=0.60),
        "M_Metal_Dark": dict(base_color=srgb(0.20, 0.22, 0.26), roughness=0.44, metallic=0.35, ao_dist=1.2, ao_strength=0.65),
        "M_Copper": dict(base_color=srgb(0.58, 0.36, 0.22), roughness=0.42, metallic=0.45, ao_dist=1.0, ao_strength=0.62),
        "M_Glass_Bronze": dict(base_color=srgb(0.66, 0.44, 0.22), roughness=0.22, ao_dist=1.2, ao_strength=0.45, emission_color=srgb(1.0, 0.72, 0.36), emission_strength=0.55),
        "M_Glass_Window": dict(base_color=srgb(0.22, 0.29, 0.38), roughness=0.20, ao_dist=0.8, ao_strength=0.40, emission_color=srgb(1.0, 0.78, 0.42), emission_strength=0.75),
        "M_Clock_Gold": dict(base_color=srgb(0.90, 0.72, 0.32), roughness=0.36, ao_dist=0.9, ao_strength=0.50, emission_color=srgb(1.0, 0.82, 0.45), emission_strength=0.35),
        "M_Awning_Red": dict(base_color=srgb(0.76, 0.19, 0.16), roughness=0.82, ao_dist=1.2, ao_strength=0.68),
        "M_Awning_Cream": dict(base_color=srgb(0.95, 0.90, 0.78), roughness=0.82, ao_dist=1.2, ao_strength=0.68),
        "M_Foliage": dict(base_color=srgb(0.26, 0.48, 0.22), roughness=0.80, ao_dist=0.8, ao_strength=0.68),
        "M_Flower_Red": dict(base_color=srgb(0.88, 0.18, 0.15), roughness=0.72, ao_dist=0.6, ao_strength=0.52),
        "M_Car_Blue": dict(base_color=srgb(0.24, 0.48, 0.68), roughness=0.34, ao_dist=1.0, ao_strength=0.62),
        "M_Car_Cream": dict(base_color=srgb(0.94, 0.89, 0.76), roughness=0.36, ao_dist=1.0, ao_strength=0.58),
        "M_Sign_Panel": dict(base_color=srgb(0.86, 0.82, 0.74), roughness=0.58, ao_dist=1.0, ao_strength=0.60),
        "M_Lamp_Glow": dict(base_color=srgb(1.0, 0.92, 0.72), roughness=0.18, ao_dist=0.5, ao_strength=0.20, emission_color=srgb(1.0, 0.84, 0.48), emission_strength=2.0),
    }
    for name, kw in specs.items():
        if name in bpy.data.materials:
            build_stylized_cycles_shader(bpy.data.materials[name], **kw)


def apply_val208_lookdev_materials():
    specs = {
        "VAL_Body_White": dict(base_color=srgb(0.94, 0.95, 0.96), roughness=0.30, ao_dist=0.8, ao_strength=0.55, edge_lift=0.10, grime_z_low=0.0, grime_z_high=0.7, grime_strength=0.12),
        "VAL_Glass_Dark": dict(base_color=srgb(0.11, 0.14, 0.18), roughness=0.16, ao_dist=0.6, ao_strength=0.35, edge_lift=0.05, grime_strength=0.0),
        "VAL_Red_Stripe": dict(base_color=srgb(0.88, 0.07, 0.11), roughness=0.30, ao_dist=0.6, ao_strength=0.40, edge_lift=0.08, grime_strength=0.0),
        "VAL_Skirt_Charcoal": dict(base_color=srgb(0.18, 0.20, 0.24), roughness=0.58, ao_dist=0.9, ao_strength=0.65, edge_lift=0.10, grime_z_low=0.0, grime_z_high=0.5, grime_strength=0.18),
        "VAL_Roof_Grey": dict(base_color=srgb(0.32, 0.35, 0.39), roughness=0.52, ao_dist=0.8, ao_strength=0.60, edge_lift=0.12, grime_strength=0.0),
        "VAL_Headlight": dict(base_color=srgb(1.0, 0.95, 0.82), roughness=0.16, ao_strength=0.10, edge_lift=0.0, grime_strength=0.0, emission_color=srgb(1.0, 0.92, 0.72), emission_strength=2.2),
        "VAL_Taillight": dict(base_color=srgb(0.92, 0.14, 0.12), roughness=0.16, ao_strength=0.10, edge_lift=0.0, grime_strength=0.0, emission_color=srgb(1.0, 0.14, 0.10), emission_strength=1.8),
        "M_Signage_Atlas": dict(base_color=(1, 1, 1, 1), roughness=0.22, ao_dist=0.5, ao_strength=0.25, edge_lift=0.0, grime_strength=0.0, use_existing_uv_image=True),
    }
    for name, kw in specs.items():
        if name in bpy.data.materials:
            build_stylized_cycles_shader(bpy.data.materials[name], **kw)


def unwrap_group_for_bake(obs, uv_name="UVMap_Bake", island_margin=0.008):
    """Create a clean non-overlapping UVMap_Bake packed across all objects in `obs`."""
    bpy.ops.object.select_all(action="DESELECT")
    for ob in obs:
        me = ob.data
        uv = me.uv_layers.get(uv_name) or me.uv_layers.new(name=uv_name)
        me.uv_layers.active = uv
        ob.select_set(True)
    bpy.context.view_layer.objects.active = obs[0]
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_all(action="SELECT")
    bpy.ops.uv.smart_project(
        angle_limit=math.radians(66.0),
        margin_method="SCALED",
        island_margin=island_margin,
        area_weight=0.0,
        correct_aspect=True,
        scale_to_bounds=False,
    )
    bpy.ops.object.mode_set(mode="OBJECT")


def bake_group_maps(obs, group_name, res=2048, margin_px=16, uv_name="UVMap_Bake"):
    """Bake Diffuse (Color+AO+Weathering), Roughness, and Emit for `obs` into packed PNGs."""
    sc = bpy.context.scene
    sc.render.bake.margin = margin_px
    sc.render.bake.use_clear = True
    sc.render.bake.use_selected_to_active = False

    # Ensure every object in obs has UVMap_Bake active for baking (keep UVMap for source images!)
    for ob in obs:
        me = ob.data
        if uv_name in me.uv_layers:
            me.uv_layers.active = me.uv_layers[uv_name]
            # Keep original UVMap as active_render so source UV textures (like street_markings) still sample UV0!
            if "UVMap" in me.uv_layers:
                me.uv_layers["UVMap"].active_render = True

    unique_mats = list({m for ob in obs for m in ob.data.materials if m is not None})

    def run_pass(suffix, bake_type, is_data=False):
        img_name = f"T_{group_name}_{suffix}"
        img = bpy.data.images.new(img_name, width=res, height=res, alpha=False)
        img.colorspace_settings.name = "Non-Color" if is_data else "sRGB"

        # Add temporary active image target node in every material of this group
        temp_nodes = []
        for mat in unique_mats:
            nt = mat.node_tree
            n = nt.nodes.new("ShaderNodeTexImage")
            n.image = img
            n.select = True
            nt.nodes.active = n
            temp_nodes.append((nt, n))

        bpy.ops.object.select_all(action="DESELECT")
        for ob in obs:
            ob.select_set(True)
        bpy.context.view_layer.objects.active = obs[0]

        if bake_type == "DIFFUSE":
            sc.cycles.samples = 16
            sc.render.bake.use_pass_direct = False
            sc.render.bake.use_pass_indirect = False
            sc.render.bake.use_pass_color = True
            bpy.ops.object.bake(type="DIFFUSE")
        elif bake_type == "ROUGHNESS":
            sc.cycles.samples = 4
            bpy.ops.object.bake(type="ROUGHNESS")
        elif bake_type == "EMIT":
            sc.cycles.samples = 4
            bpy.ops.object.bake(type="EMIT")

        out_path = os.path.join(BAKE_DIR, f"{img_name}.png")
        img.filepath_raw = out_path
        img.file_format = "PNG"
        img.save()
        print(f"Baked {out_path} ({res}x{res})", flush=True)

        for nt, n in temp_nodes:
            nt.nodes.remove(n)
        return out_path

    bc_path = run_pass("BC", "DIFFUSE", is_data=False)
    r_path = run_pass("R", "ROUGHNESS", is_data=True)
    e_path = run_pass("E", "EMIT", is_data=False)
    return bc_path, r_path, e_path


def assign_baked_pbr_material(obs, mat_name, bc_path, r_path, e_path, uv_name="UVMap_Bake"):
    """Replace procedural shaders on `obs` with one clean glTF-exportable baked Principled BSDF."""
    mat = bpy.data.materials.new(name=mat_name)
    nt = mat.node_tree
    nodes, links = nt.nodes, nt.links
    bsdf = next(n for n in nodes if n.type == "BSDF_PRINCIPLED")
    bsdf.inputs["Metallic"].default_value = 0.04
    bsdf.inputs["Emission Strength"].default_value = 1.0

    def load_tex(path, is_data=False):
        t = nodes.new("ShaderNodeTexImage")
        img = bpy.data.images.load(path, check_existing=False)
        img.colorspace_settings.name = "Non-Color" if is_data else "sRGB"
        img.pack()
        t.image = img
        return t

    t_bc = load_tex(bc_path, is_data=False)
    t_r = load_tex(r_path, is_data=True)
    t_e = load_tex(e_path, is_data=False)
    links.new(t_bc.outputs["Color"], bsdf.inputs["Base Color"])
    links.new(t_r.outputs["Color"], bsdf.inputs["Roughness"])
    links.new(t_e.outputs["Color"], bsdf.inputs["Emission Color"])

    for ob in obs:
        me = ob.data
        # Make UVMap_Bake the single clean UV map on the exported mesh
        for uv in list(me.uv_layers):
            if uv.name != uv_name:
                me.uv_layers.remove(uv)
        me.uv_layers[0].name = "UVMap"
        me.materials.clear()
        me.materials.append(mat)
    return mat


def render_beauty_sheet(out_path):
    """Render 4-panel Cycles Beauty Sheet of the actual baked glTF-ready diorama."""
    sc = bpy.context.scene
    setup_cycles_gpu(samples=48)
    sc.cycles.use_denoising = True
    sc.render.resolution_x = 768
    sc.render.resolution_y = 768
    sc.render.resolution_percentage = 100
    sc.render.image_settings.file_format = "PNG"
    sc.view_settings.view_transform = "AgX"
    sc.view_settings.look = "AgX - Medium High Contrast"

    # World: soft pastel mint-blue Littlest Tokyo backdrop for daylight panels, warm HDRI for lighting
    world = bpy.data.worlds.new("Beauty_World")
    sc.world = world
    wn = world.node_tree.nodes
    wl = world.node_tree.links
    wn.clear()
    w_out = wn.new("ShaderNodeOutputWorld")
    w_lp = wn.new("ShaderNodeLightPath")
    w_mix = wn.new("ShaderNodeMixShader")
    w_bg_cam = wn.new("ShaderNodeBackground")
    w_bg_cam.inputs["Color"].default_value = (0.74, 0.88, 0.86, 1.0)
    w_bg_cam.inputs["Strength"].default_value = 1.0
    w_bg_env = wn.new("ShaderNodeBackground")
    w_bg_env.inputs["Strength"].default_value = 0.85
    if os.path.exists(HDRI_PATH):
        w_env = wn.new("ShaderNodeTexEnvironment")
        w_env.image = bpy.data.images.load(HDRI_PATH, check_existing=True)
        wl.new(w_env.outputs["Color"], w_bg_env.inputs["Color"])
    else:
        w_bg_env.inputs["Color"].default_value = (0.95, 0.90, 0.82, 1.0)
    wl.new(w_lp.outputs["Is Camera Ray"], w_mix.inputs["Fac"])
    wl.new(w_bg_env.outputs["Background"], w_mix.inputs[1])
    wl.new(w_bg_cam.outputs["Background"], w_mix.inputs[2])
    wl.new(w_mix.outputs["Shader"], w_out.inputs["Surface"])

    # Warm key sun
    sun_d = bpy.data.lights.new("Beauty_Sun", type="SUN")
    sun_d.energy = 3.2
    sun_d.angle = math.radians(3.5)
    sun_d.color = (1.0, 0.92, 0.80)
    sun = bpy.data.objects.new("Beauty_Sun", sun_d)
    sun.rotation_euler = (math.radians(48), math.radians(15), math.radians(-35))
    sc.collection.objects.link(sun)

    cam_d = bpy.data.cameras.new("Beauty_Cam")
    cam_d.lens = 50
    cam = bpy.data.objects.new("Beauty_Cam", cam_d)
    sc.collection.objects.link(cam)
    sc.camera = cam

    shots = [
        ("hero_day", Vector((28.0, -28.0, 21.0)), Vector((0.4, 0.0, 5.4)), False),
        ("back_day", Vector((-28.0, 28.0, 20.0)), Vector((0.0, 0.4, 5.4)), False),
        ("corner_close", Vector((16.0, -18.0, 9.5)), Vector((3.2, -3.5, 4.0)), False),
        ("hero_dusk", Vector((27.0, -27.0, 19.5)), Vector((0.4, 0.0, 5.4)), True),
    ]

    imgs = []
    for name, pos, tgt, is_dusk in shots:
        if is_dusk:
            w_bg_cam.inputs["Color"].default_value = (0.09, 0.13, 0.22, 1.0)
            w_bg_env.inputs["Strength"].default_value = 0.22
            sun_d.energy = 0.45
            sun_d.color = (0.65, 0.78, 1.0)
            for mat in bpy.data.materials:
                if mat.name.endswith("_Baked"):
                    bsdf = next((n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
                    if bsdf:
                        bsdf.inputs["Emission Strength"].default_value = 2.6
        else:
            w_bg_cam.inputs["Color"].default_value = (0.74, 0.88, 0.86, 1.0)
            w_bg_env.inputs["Strength"].default_value = 0.85
            sun_d.energy = 3.2
            sun_d.color = (1.0, 0.92, 0.80)
            for mat in bpy.data.materials:
                if mat.name.endswith("_Baked"):
                    bsdf = next((n for n in mat.node_tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
                    if bsdf:
                        bsdf.inputs["Emission Strength"].default_value = 0.35

        cam.location = pos
        cam.rotation_euler = (tgt - pos).normalized().to_track_quat("-Z", "Y").to_euler()
        p = os.path.splitext(out_path)[0] + f"_{name}.png"
        sc.render.filepath = p
        bpy.ops.render.render(write_still=True)
        im = bpy.data.images.load(p, check_existing=False)
        a = np.empty(768 * 768 * 4, dtype=np.float32)
        im.pixels.foreach_get(a)
        imgs.append(a.reshape(768, 768, 4))
        bpy.data.images.remove(im)

    sheet = np.zeros((1536, 1536, 4), dtype=np.float32)
    for i, a in enumerate(imgs):
        rr, cc = 1 - i // 2, i % 2
        sheet[rr * 768:(rr + 1) * 768, cc * 768:(cc + 1) * 768] = a
    im_out = bpy.data.images.new("Stage5_Beauty", 1536, 1536, alpha=True)
    im_out.pixels.foreach_set(sheet.ravel())
    im_out.filepath_raw = out_path
    im_out.file_format = "PNG"
    im_out.save()
    print(f"Saved Cycles Beauty Sheet: {out_path}")


def export_glb(obs, out_path):
    bpy.ops.object.select_all(action="DESELECT")
    for ob in obs:
        ob.select_set(True)
    bpy.context.view_layer.objects.active = obs[0]
    bpy.ops.export_scene.gltf(
        filepath=out_path,
        export_format="GLB",
        use_selection=True,
        export_yup=True,
        export_apply=True,
        export_materials="EXPORT",
        export_image_format="AUTO",
        export_texcoords=True,
        export_normals=True,
    )
    size_kb = os.path.getsize(out_path) / 1024.0
    print(f"Exported {out_path} ({size_kb:.1f} KB)")


def process_val208():
    bpy.ops.wm.open_mainfile(filepath=os.path.join(dc.WORK_DIR, "stage4_val208.blend"))
    setup_cycles_gpu(samples=32)
    apply_val208_lookdev_materials()

    cars = [bpy.data.objects["VAL208_Car_Lead"], bpy.data.objects["VAL208_Car_Trail"]]
    unwrap_group_for_bake(cars, uv_name="UVMap_Bake", island_margin=0.012)
    bc, r, e = bake_group_maps(cars, "VAL208", res=1024, margin_px=12, uv_name="UVMap_Bake")
    assign_baked_pbr_material(cars, "M_VAL208_Baked", bc, r, e, uv_name="UVMap_Bake")

    # Reset BOTH cars cleanly to origin (0,0,0) so Three.js drives each car independently along the spline!
    for c in cars:
        c.location = Vector((0.0, 0.0, 0.0))
        c.rotation_euler = (0.0, 0.0, 0.0)

    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(dc.WORK_DIR, "stage5_val208_baked.blend"))
    export_glb(cars, os.path.join(dc.MODELS_DIR, "val208_metro.glb"))


def process_diorama():
    bpy.ops.wm.open_mainfile(filepath=os.path.join(dc.WORK_DIR, "stage4_diorama.blend"))
    setup_cycles_gpu(samples=32)

    # Remove static preview train cars before baking diorama AO (so no ghost train shadow is baked onto the viaduct!)
    for cname in ("VAL208_Car_Lead", "VAL208_Car_Trail"):
        if cname in bpy.data.objects:
            bpy.data.objects.remove(bpy.data.objects[cname], do_unlink=True)

    apply_diorama_lookdev_materials()

    grp_buildings = [
        bpy.data.objects["Beffroi_Lille"],
        bpy.data.objects["Flemish_Townhouses"],
        bpy.data.objects["Corner_Estaminet"],
        bpy.data.objects["Station_QuatreCantons"],
    ]
    grp_street = [
        bpy.data.objects["Plinth_And_Street"],
        bpy.data.objects["Viaduct_Loop"],
        bpy.data.objects["Street_Props"],
    ]
    psd_obs = [o for o in bpy.data.objects if o.name.startswith("PSD_Door_")]
    signage_ob = bpy.data.objects["Signage_Decals"]

    # Unwrap and bake 2 high-density 2K atlases
    unwrap_group_for_bake(grp_buildings, uv_name="UVMap_Bake", island_margin=0.008)
    bc_b, r_b, e_b = bake_group_maps(grp_buildings, "Lille_Buildings", res=2048, margin_px=16, uv_name="UVMap_Bake")

    unwrap_group_for_bake(grp_street, uv_name="UVMap_Bake", island_margin=0.008)
    bc_s, r_s, e_s = bake_group_maps(grp_street, "Lille_Street", res=2048, margin_px=16, uv_name="UVMap_Bake")

    # Rewire to clean glTF-ready baked PBR materials
    assign_baked_pbr_material(grp_buildings, "M_Lille_Buildings_Baked", bc_b, r_b, e_b, uv_name="UVMap_Bake")
    assign_baked_pbr_material(grp_street, "M_Lille_Street_Baked", bc_s, r_s, e_s, uv_name="UVMap_Bake")

    # Keep PSD doors clean stylized dark frame + translucent glass
    if "M_Metal_Dark" in bpy.data.materials:
        m_psd_f = dc.make_mat("M_PSD_Frame", (0.16, 0.18, 0.22, 1.0), roughness=0.40, metallic=0.35)
        m_psd_g = dc.make_mat("M_PSD_Glass", (0.68, 0.80, 0.86, 1.0), roughness=0.14, alpha=0.45)
        for p in psd_obs:
            p.data.materials[0] = m_psd_f
            p.data.materials[1] = m_psd_g

    export_obs = grp_buildings + grp_street + psd_obs + [signage_ob]
    bpy.ops.wm.save_as_mainfile(filepath=os.path.join(dc.WORK_DIR, "stage5_diorama_baked.blend"))
    export_glb(export_obs, os.path.join(dc.MODELS_DIR, "lille_station_diorama.glb"))

    # Append baked VAL 208 cars ONLY for the Stage 5 beauty render preview (after export!)
    val_blend = os.path.join(dc.WORK_DIR, "stage5_val208_baked.blend")
    with bpy.data.libraries.load(val_blend, link=False) as (data_from, data_to):
        data_to.objects = ["VAL208_Car_Lead", "VAL208_Car_Trail"]
    for car, s_pos in zip(data_to.objects, (50.6, 50.6 - 3.60)):
        bpy.context.scene.collection.objects.link(car)
        p2, t2 = dc.sample_track_loop(s_pos)
        car.location = Vector((p2.x, p2.y, dc.TRACK_DECK_Z))
        car.rotation_euler = (0.0, 0.0, math.atan2(t2.y, t2.x))

    render_beauty_sheet(os.path.join(dc.WORK_DIR, "stage5_beauty_sheet.png"))


def main():
    process_val208()
    process_diorama()


if __name__ == "__main__":
    main()
