"""Render a list or range of frames from one Blender process (scene loads once).

blender -b blend/a1.blend -P render_frames.py -- --frames 1,150,300 --pct 50 --samples 64 --out renders/check/f_
blender -b blend/a1.blend -P render_frames.py -- --frames 1-300 --pct 100 --samples 96 --out renders/frames/f_
Frames that already exist are skipped, so an interrupted run can resume.
"""
import os
import sys
import time

import bpy


def argv():
    a = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
    o = {"frames": "1", "pct": "50", "samples": "64", "out": "renders/check/f_"}
    for i in range(0, len(a) - 1, 2):
        o[a[i].lstrip("-")] = a[i + 1]
    return o


def frame_list(spec):
    out = []
    for part in spec.split(","):
        if "-" in part:
            a, b = part.split("-")
            out += list(range(int(a), int(b) + 1))
        else:
            out.append(int(part))
    return out


def main():
    o = argv()
    sc = bpy.context.scene
    prefs = bpy.context.preferences.addons["cycles"].preferences
    prefs.compute_device_type = "METAL"
    prefs.refresh_devices()
    for d in prefs.devices:
        d.use = d.type == "METAL"
    sc.cycles.device = "GPU"
    sc.render.resolution_percentage = int(o["pct"])
    sc.cycles.samples = int(o["samples"])
    sc.render.use_persistent_data = True
    sc.render.image_settings.file_format = "PNG"
    sc.render.image_settings.color_mode = "RGBA"
    prefix = os.path.abspath(o["out"])
    os.makedirs(os.path.dirname(prefix), exist_ok=True)
    done = 0
    t0 = time.time()
    for f in frame_list(o["frames"]):
        path = f"{prefix}{f:04d}.png"
        if os.path.exists(path):
            continue
        sc.frame_set(f)
        sc.render.filepath = path
        t1 = time.time()
        bpy.ops.render.render(write_still=True)
        done += 1
        print(f"@@FRAME@@ {f} {time.time() - t1:.1f}s", flush=True)
    print("@@JSON@@", {"rendered": done, "seconds": round(time.time() - t0, 1)})


if __name__ == "__main__":
    main()
