"""Procedural materials: limestone/turf/sand terrain, water, world and the shared caustic term."""
import bpy

from common import hex_lin as H
from nodes import new_material, G


def time_value(g, name="Time"):
    """A value socket that equals scene time in seconds (driver on the frame)."""
    v = g.value(0.0)
    node = v.node
    node.label = name
    fc = v.driver_add("default_value")
    fc.driver.type = "SCRIPTED"
    fc.driver.expression = "frame / 60.0"
    return v


def caustics(g, pos, t, nz, z, strength=1.0):
    """Animated caustic light pattern for surfaces under the water line (0..~1)."""
    X, Y, Z = g.xyz(pos)
    warp = g.noise(pos, scale=0.7, detail=2, out="Color", dims="4D", w=g.mul(t, 0.15))
    v = g.vm("ADD", g.combine(X, Y, g.mul(Z, 0.25)), g.vm("SCALE", warp, scale=0.35))
    d1 = g.voronoi(v, scale=3.4, feature="DISTANCE_TO_EDGE", dims="4D", w=g.mul(t, 0.32))
    d2 = g.voronoi(v, scale=4.9, feature="DISTANCE_TO_EDGE", dims="4D", w=g.add(g.mul(t, 0.41), 3.7))
    c1 = g.maprange(d1, 0.0, 0.05, 1.0, 0.0, interp="SMOOTHSTEP")
    c2 = g.maprange(d2, 0.0, 0.045, 1.0, 0.0, interp="SMOOTHSTEP")
    c = g.add(g.mul(c1, 0.75), g.mul(c2, 0.55))
    under = g.maprange(z, 0.02, -0.25, 0.0, 1.0)
    facing = g.maprange(nz, -0.2, 0.9, 0.15, 1.0)
    return g.mul(g.mul(c, under), g.mul(facing, strength))


def terrain_material(caustics_on=True, name="M_Island"):
    mat, g = new_material(name)
    pos = g.coord("Object")
    X, Y, Z = g.xyz(pos)
    nrm = g.geo("Normal")
    _, _, nz = g.xyz(nrm)
    sand = g.attr("sand")
    t = time_value(g)

    # ---- limestone ---------------------------------------------------------------
    n_big = g.noise(pos, scale=0.42, detail=6, rough=0.62)
    rock = g.ramp(n_big, [(0.30, H("#574f43")), (0.46, H("#857a66")), (0.60, H("#a99c82")),
                          (0.74, H("#706654"))])
    warm = g.noise(pos, scale=0.22, detail=3)
    rock = g.mix(g.maprange(warm, 0.5, 0.7, 0, 0.5), rock, H("#b0956b"))
    cool = g.noise(pos, scale=0.3, detail=3, dims="3D")
    rock = g.mix(g.maprange(cool, 0.55, 0.7, 0, 0.45), rock, H("#7d8384"))
    strata = g.wave(pos, scale=1.25, distort=5.5, detail=3, direction="Z")
    rock = g.mix(g.maprange(strata, 0.62, 1.0, 0, 0.35), rock, H("#6f695b"))
    streak_v = g.vm("MULTIPLY", pos, (3.0, 3.0, 0.32))
    streak = g.noise(streak_v, scale=1.6, detail=4)
    rock = g.mix(g.maprange(streak, 0.5, 0.72, 0, 0.7), rock, H("#45463a"))
    iron = g.noise(pos, scale=0.55, detail=4)
    rock = g.mix(g.maprange(iron, 0.58, 0.72, 0, 0.4), rock, H("#9a7448"))
    lichen = g.voronoi(pos, scale=9.0, feature="F1")
    lichen_m = g.mul(g.maprange(lichen, 0.12, 0.05, 0, 1),
                     g.maprange(g.noise(pos, scale=1.3, detail=2), 0.55, 0.65, 0, 1))
    rock = g.mix(g.mul(lichen_m, 0.6), rock, H("#d8d0b8"))
    crack_d = g.voronoi(g.vm("MULTIPLY", pos, (1.0, 1.0, 0.55)), scale=1.25,
                        feature="DISTANCE_TO_EDGE")
    crack = g.mul(g.maprange(crack_d, 0.018, 0.0, 0, 1),
                  g.maprange(g.noise(pos, scale=1.1, detail=2), 0.45, 0.6, 0, 1))
    rock = g.mix(g.mul(crack, 0.7), rock, H("#3a352c"))
    cav = g.maprange(g.geo("Pointiness"), 0.42, 0.51, 0.25, 1.0)
    rock = g.mix(1.0, rock, g.combine(cav, cav, cav), blend="MULTIPLY")
    edges = g.maprange(g.geo("Pointiness"), 0.5, 0.58, 0.0, 0.35)
    rock = g.mix(edges, rock, H("#ddd4bf"))

    # ---- moss, turf --------------------------------------------------------------
    moss_col = g.ramp(g.noise(pos, scale=3.2, detail=5, rough=0.6),
                      [(0.32, H("#34511c")), (0.5, H("#5f822a")), (0.68, H("#93ab45"))])
    top = g.smooth(nz, 0.62, 0.9)
    land = g.smooth(Z, 0.15, 0.55)
    patch = g.smooth(g.noise(pos, scale=0.9, detail=5, rough=0.65), 0.42, 0.56)
    turf = g.mul(g.mul(top, land), g.add(g.mul(patch, 0.6), g.mul(g.smooth(Z, 1.5, 2.2), 0.6)), clamp=True)
    cliff_moss = g.mul(g.smooth(g.noise(g.vm("MULTIPLY", pos, (1, 1, 0.55)), scale=1.5, detail=5), 0.56, 0.68),
                       g.mul(g.smooth(Z, 0.2, 0.8), g.sub(1.0, top)))
    moss = g.m("MAXIMUM", turf, g.mul(cliff_moss, 0.85))
    col = g.mix(moss, rock, moss_col)

    # ---- sand ----------------------------------------------------------------
    sand_col = g.ramp(g.noise(pos, scale=7, detail=6), [(0.38, H("#a3865d")), (0.62, H("#bea277"))])
    pebbles = g.voronoi(pos, scale=14.0, feature="F1")
    sand_col = g.mix(g.mul(g.maprange(pebbles, 0.1, 0.04, 0, 1),
                           g.maprange(g.noise(pos, scale=2, detail=2), 0.5, 0.6, 0, 1)),
                     sand_col, H("#8c8270"))
    bed_col = g.ramp(g.voronoi(pos, scale=11.0, feature="F1", out="Color"),
                     [(0.0, H("#6f8f6a")), (0.5, H("#a4b88e")), (1.0, H("#c7c9a0"))])
    sand_col = g.mix(g.maprange(Z, -0.4, -1.4, 0, 0.85), sand_col, bed_col)
    sand_m = g.mul(g.smooth(sand, 0.35, 0.7), g.smooth(nz, 0.45, 0.75))
    col = g.mix(sand_m, col, sand_col)

    cutm = g.attr("cut")
    col = g.mix(g.mul(cutm, 0.55), col, g.hsv(col, v=0.6, s=0.9))

    # ---- waterline: wet dark band, algae below -------------------------------------
    wet = g.maprange(Z, 0.32, 0.02, 0, 1)
    col = g.mix(g.mul(wet, 0.55), col, g.hsv(col, v=0.55, s=1.1))
    algae = g.mul(g.maprange(Z, -0.05, -0.7, 0, 0.45), g.sub(1.0, sand_m))
    col = g.mix(algae, col, H("#55633a"))

    # ---- caustics -------------------------------------------------------------
    if caustics_on:
        k = g.add(1.0, g.mul(caustics(g, pos, t, nz, Z), 1.3))
        col = g.mix(1.0, col, g.combine(k, k, k), blend="MULTIPLY", clamp=False)

    # ---- bump --------------------------------------------------------------------
    fine = g.noise(pos, scale=7.0, detail=8, rough=0.6)
    h_rock = g.add(g.add(g.mul(fine, 0.6), g.mul(g.sub(1.0, crack), 0.5)), g.mul(strata, 0.25))
    ripple = g.wave(g.add(pos, g.vm("SCALE", g.noise(pos, scale=0.8, out="Color"), scale=0.6)),
                    scale=5.5, distort=2.0, detail=1, direction="X")
    h_sand = g.add(g.mul(ripple, 0.25), g.mul(fine, 0.05))
    hgt = g.mixf(sand_m, h_rock, h_sand)
    nb = g.bump(hgt, strength=0.42, distance=0.035)
    rough = g.mixf(wet, 0.86, 0.38)

    bsdf = g.principled(color=col, rough=rough, normal=nb, spec=0.35)
    g.output(surface=bsdf)
    return mat


def water_material():
    mat, g = new_material("M_Water")
    pos = g.coord("Object")
    _, _, nz = g.xyz(g.geo("Normal"))
    t = time_value(g)
    w1 = g.noise(g.vm("MULTIPLY", pos, (1.0, 1.0, 0.0)), scale=1.3, detail=3, dims="4D", w=g.mul(t, 0.35))
    w2 = g.noise(g.vm("MULTIPLY", pos, (1.0, 1.0, 0.0)), scale=4.5, detail=2, dims="4D", w=g.mul(t, 0.6))
    hgt = g.add(w1, g.mul(w2, 0.35))
    nb = g.bump(hgt, strength=g.mul(g.smooth(nz, 0.5, 0.9), 0.3), distance=0.05)
    surf = g.principled(color=(1, 1, 1, 1), rough=0.015, ior=1.333, trans=1.0, normal=nb)
    absorb = g.shader("ShaderNodeVolumeAbsorption", Color=H("#08cfb8"), Density=0.42)
    scat = g.shader("ShaderNodeVolumeScatter", Color=H("#3fe6d0"), Density=0.07, Anisotropy=0.3)
    n_add = g.node("ShaderNodeAddShader")
    g.nt.links.new(absorb, n_add.inputs[0])
    g.nt.links.new(scat, n_add.inputs[1])
    vol = n_add.outputs[0]
    g.output(surface=surf, volume=vol)
    return mat


def world(bg_hex="#1d3a3f", sky=(0.52, 0.64, 0.80), sky_strength=1.5):
    w = bpy.data.worlds.get("W_Diorama") or bpy.data.worlds.new("W_Diorama")
    bpy.context.scene.world = w
    nt = w.node_tree
    nt.nodes.clear()
    out = nt.nodes.new("ShaderNodeOutputWorld")
    lp = nt.nodes.new("ShaderNodeLightPath")
    b_sky = nt.nodes.new("ShaderNodeBackground")
    b_sky.inputs["Color"].default_value = (*sky, 1)
    b_sky.inputs["Strength"].default_value = sky_strength
    b_cam = nt.nodes.new("ShaderNodeBackground")
    b_cam.inputs["Color"].default_value = H(bg_hex)
    b_cam.inputs["Strength"].default_value = 1.0
    b_refl = nt.nodes.new("ShaderNodeBackground")
    b_refl.inputs["Color"].default_value = (0.30, 0.42, 0.47, 1)
    b_refl.inputs["Strength"].default_value = 1.0
    gmix = nt.nodes.new("ShaderNodeMixShader")
    nt.links.new(lp.outputs["Is Glossy Ray"], gmix.inputs[0])
    nt.links.new(b_sky.outputs[0], gmix.inputs[1])
    nt.links.new(b_refl.outputs[0], gmix.inputs[2])
    mix = nt.nodes.new("ShaderNodeMixShader")
    nt.links.new(lp.outputs["Is Camera Ray"], mix.inputs[0])
    nt.links.new(gmix.outputs[0], mix.inputs[1])
    nt.links.new(b_cam.outputs[0], mix.inputs[2])
    nt.links.new(mix.outputs[0], out.inputs["Surface"])
    return w
