"""Render one frame of the island .blend and composite it on the flat backdrop.

blender -b blend/island.blend -P render_still.py -- --frame 1 --pct 50 --samples 96 --out renders/test.png
"""
import os
import sys
import time

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy
import numpy as np

BG = (0x1d, 0x3a, 0x3f)


def argv():
    a = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    opts = {"frame": "1", "pct": "50", "samples": "128", "out": "renders/test.png", "cam": ""}
    for i in range(0, len(a) - 1, 2):
        opts[a[i].lstrip("-")] = a[i + 1]
    return opts


def composite(path):
    img = bpy.data.images.load(path)
    w, h = img.size
    px = np.array(img.pixels[:], dtype=np.float32).reshape(h, w, 4)
    bg = np.array([c / 255.0 for c in BG], dtype=np.float32)
    a = px[..., 3:4]
    rgb = px[..., :3] + bg * (1.0 - a)   # premultiplied over a display-referred flat colour
    out = np.concatenate([rgb, np.ones_like(a)], axis=-1)
    img.pixels[:] = out.ravel()
    img.file_format = "PNG"
    img.save()


def main():
    o = argv()
    sc = bpy.context.scene
    prefs = bpy.context.preferences.addons["cycles"].preferences
    prefs.compute_device_type = "METAL"
    prefs.refresh_devices()
    for d in prefs.devices:
        d.use = d.type == "METAL"
    sc.cycles.device = "GPU"
    sc.frame_set(int(o["frame"]))
    sc.render.resolution_percentage = int(o["pct"])
    sc.cycles.samples = int(o["samples"])
    if o["cam"]:
        sc.camera = bpy.data.objects[o["cam"]]
    sc.render.image_settings.file_format = "PNG"
    sc.render.image_settings.color_mode = "RGBA"
    out = os.path.abspath(o["out"])
    sc.render.filepath = out
    t0 = time.time()
    bpy.ops.render.render(write_still=True)
    print("@@JSON@@", {"out": out, "seconds": round(time.time() - t0, 1)})


if __name__ == "__main__":
    main()
