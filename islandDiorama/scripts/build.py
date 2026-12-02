"""Build the island diorama .blend.

blender -b --factory-startup --python-exit-code 1 -P build.py -- [--parts terrain,water,tree,...] [--out island.blend]
"""
import math
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import bpy
import numpy as np
from mathutils import Vector

import common as C
import materials as M
import terrain as T


def argv():
    a = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    opts = {"parts": "terrain,water,tree,plants,props,anim", "out": "island.blend"}
    for i in range(0, len(a) - 1, 2):
        opts[a[i].lstrip("-")] = a[i + 1]
    return opts


def setup_render(scene):
    scene.render.engine = "CYCLES"
    prefs = bpy.context.preferences.addons["cycles"].preferences
    prefs.compute_device_type = "METAL"
    prefs.refresh_devices()
    for d in prefs.devices:
        d.use = d.type == "METAL"
    scene.cycles.device = "GPU"
    scene.cycles.samples = 256
    scene.cycles.adaptive_threshold = 0.02
    scene.cycles.use_denoising = True
    scene.cycles.denoising_input_passes = "RGB_ALBEDO_NORMAL"
    scene.cycles.max_bounces = 10
    scene.cycles.diffuse_bounces = 3
    scene.cycles.glossy_bounces = 3
    scene.cycles.transmission_bounces = 8
    scene.cycles.transparent_max_bounces = 8
    scene.cycles.volume_bounces = 0
    scene.cycles.caustics_reflective = False
    scene.cycles.caustics_refractive = False
    scene.cycles.sample_clamp_indirect = 6.0
    scene.render.film_transparent = True
    scene.render.resolution_x = 1080
    scene.render.resolution_y = 1350
    scene.render.fps = 60
    scene.view_settings.view_transform = "AgX"
    try:
        scene.view_settings.look = "AgX - Punchy"
    except TypeError:
        pass
    scene.view_settings.exposure = 0.0
    scene.render.use_persistent_data = True


def setup_camera(scene, az_deg=-45.0, el_deg=30.0, target=(0.0, 0.0, 2.2), ortho=18.6):
    cam_data = bpy.data.cameras.new("Cam")
    cam_data.type = "ORTHO"
    cam_data.ortho_scale = ortho
    cam_data.clip_start = 1.0
    cam_data.clip_end = 200.0
    cam = bpy.data.objects.new("Cam", cam_data)
    scene.collection.objects.link(cam)
    az, el = math.radians(az_deg), math.radians(el_deg)
    d = Vector((math.cos(el) * math.cos(az), math.cos(el) * math.sin(az), math.sin(el)))
    tgt = Vector(target)
    cam.location = tgt + d * 60.0
    cam.rotation_euler = (-d).to_track_quat("-Z", "Y").to_euler()
    scene.camera = cam
    return cam


def setup_sun(scene, az_deg=-72.0, el_deg=55.0, strength=3.8, angle=2.0):
    ld = bpy.data.lights.new("Sun", "SUN")
    ld.energy = strength
    ld.angle = math.radians(angle)
    ld.color = (1.0, 0.89, 0.74)
    sun = bpy.data.objects.new("Sun", ld)
    scene.collection.objects.link(sun)
    az, el = math.radians(az_deg), math.radians(el_deg)
    to_sun = Vector((math.cos(el) * math.cos(az), math.cos(el) * math.sin(az), math.sin(el)))
    sun.rotation_euler = (-to_sun).to_track_quat("-Z", "Y").to_euler()
    return sun


def build_water(coll):
    e = T.HALF - 0.004
    z0, z1 = T.BOTTOM + 0.01, T.SEA
    v = np.array([[-e, -e, z0], [e, -e, z0], [e, e, z0], [-e, e, z0],
                  [-e, -e, z1], [e, -e, z1], [e, e, z1], [-e, e, z1]])
    f = np.array([[0, 3, 2, 1], [4, 5, 6, 7], [0, 1, 5, 4], [1, 2, 6, 5], [2, 3, 7, 6], [3, 0, 4, 7]])
    ob = C.mesh_object("Water", v, f, coll=coll, smooth=False)
    ob.data.materials.append(M.water_material())
    ob.visible_shadow = False
    return ob


def main():
    o = argv()
    parts = set(o["parts"].split(","))
    t0 = time.time()
    C.reset_scene()
    scene = bpy.context.scene
    setup_render(scene)
    M.world()
    setup_camera(scene)
    setup_sun(scene)
    env = C.collection("Environment")
    report = {}

    if "terrain" in parts:
        ob = T.build(env)
        ob.data.materials.append(M.terrain_material())
        report["terrain_verts"] = len(ob.data.vertices)
    if "water" in parts:
        build_water(env)
    if "tree" in parts:
        import tree
        report.update(tree.build(C.collection("Tree")))
    if "plants" in parts and "terrain" in parts:
        import plants
        report.update(plants.build(C.collection("Plants"), bpy.data.objects["Island_Block"]))
    if "props" in parts:
        import props
        report.update(props.build(C.collection("Props")))

    if "anim" in parts:
        import animate
        report.update(animate.build(scene, C.collection("Animated")))

    if "web" in parts:
        import web_export
        report.update(web_export.export(o.get("webdir", os.path.join(C.ROOT, "src", "jsMain", "resources", "data"))))

    path = C.save(o["out"])
    report["blend"] = path
    report["seconds"] = round(time.time() - t0, 1)
    print("@@JSON@@", report)


if __name__ == "__main__":
    main()
