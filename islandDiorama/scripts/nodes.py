"""Tiny shader-graph builder so material code reads like expressions."""
import bpy


class G:
    def __init__(self, mat):
        self.mat = mat
        self.nt = mat.node_tree
        self.nt.nodes.clear()
        self.out = self.nt.nodes.new("ShaderNodeOutputMaterial")
        self.x = 0

    # -- plumbing ---------------------------------------------------------
    def node(self, kind, **props):
        n = self.nt.nodes.new(kind)
        n.location = (self.x, 0)
        self.x -= 10
        for k, v in props.items():
            setattr(n, k, v)
        return n

    def _sock(self, node, key, want=None, outputs=False):
        socks = node.outputs if outputs else node.inputs
        if isinstance(key, int):
            return socks[key]
        cands = [s for s in socks if (s.name == key or s.identifier == key)]
        if want:
            typed = [s for s in cands if s.type == want]
            cands = typed or cands
        enabled = [s for s in cands if getattr(s, "enabled", True)]
        return (enabled or cands)[0]

    def set(self, node, key, val, want=None):
        s = self._sock(node, key, want)
        if hasattr(val, "is_output") or isinstance(val, bpy.types.NodeSocket):
            self.nt.links.new(val, s)
        else:
            s.default_value = val
        return node

    def o(self, node, key=0, want=None):
        return self._sock(node, key, want, outputs=True)

    # -- sources ----------------------------------------------------------
    def coord(self, kind="Object"):
        n = self.node("ShaderNodeTexCoord")
        return self.o(n, kind)

    def geo(self, key):
        n = self.node("ShaderNodeNewGeometry")
        return self.o(n, key)

    def attr(self, name, key="Fac", kind="GEOMETRY"):
        n = self.node("ShaderNodeAttribute", attribute_name=name, attribute_type=kind)
        return self.o(n, key)

    def value(self, v):
        n = self.node("ShaderNodeValue")
        n.outputs[0].default_value = v
        return n.outputs[0]

    def xyz(self, vec):
        n = self.node("ShaderNodeSeparateXYZ")
        self.set(n, "Vector", vec)
        return self.o(n, "X"), self.o(n, "Y"), self.o(n, "Z")

    def combine(self, x, y, z):
        n = self.node("ShaderNodeCombineXYZ")
        for k, v in (("X", x), ("Y", y), ("Z", z)):
            self.set(n, k, v)
        return self.o(n, 0)

    # -- textures ---------------------------------------------------------
    def noise(self, vec=None, scale=1.0, detail=4.0, rough=0.5, distort=0.0, dims="3D", w=None,
              out="Fac", lac=2.0):
        n = self.node("ShaderNodeTexNoise", noise_dimensions=dims)
        if vec is not None:
            self.set(n, "Vector", vec)
        self.set(n, "Scale", scale)
        self.set(n, "Detail", detail)
        self.set(n, "Roughness", rough)
        self.set(n, "Distortion", distort)
        self.set(n, "Lacunarity", lac)
        if w is not None:
            self.set(n, "W", w)
        return self.o(n, out)

    def voronoi(self, vec=None, scale=1.0, feature="F1", out="Distance", dims="3D", w=None,
                rand=1.0, detail=0.0, metric="EUCLIDEAN"):
        n = self.node("ShaderNodeTexVoronoi", feature=feature, voronoi_dimensions=dims,
                      distance=metric)
        if vec is not None:
            self.set(n, "Vector", vec)
        self.set(n, "Scale", scale)
        self.set(n, "Randomness", rand)
        try:
            self.set(n, "Detail", detail)
        except Exception:
            pass
        if w is not None:
            self.set(n, "W", w)
        return self.o(n, out)

    def wave(self, vec=None, scale=1.0, distort=0.0, detail=2.0, kind="BANDS", direction="Z",
             profile="SIN", out="Fac", phase=0.0):
        n = self.node("ShaderNodeTexWave", wave_type=kind, wave_profile=profile)
        if kind == "BANDS":
            n.bands_direction = direction
        else:
            n.rings_direction = direction
        if vec is not None:
            self.set(n, "Vector", vec)
        self.set(n, "Scale", scale)
        self.set(n, "Distortion", distort)
        self.set(n, "Detail", detail)
        self.set(n, "Phase Offset", phase)
        return self.o(n, out)

    # -- math -------------------------------------------------------------
    def m(self, op, a, b=0.0, c=None, clamp=False):
        n = self.node("ShaderNodeMath", operation=op, use_clamp=clamp)
        self.set(n, 0, a)
        self.set(n, 1, b)
        if c is not None:
            self.set(n, 2, c)
        return n.outputs[0]

    def add(self, a, b):
        return self.m("ADD", a, b)

    def mul(self, a, b, clamp=False):
        return self.m("MULTIPLY", a, b, clamp=clamp)

    def sub(self, a, b):
        return self.m("SUBTRACT", a, b)

    def vm(self, op, a, b=None, scale=None):
        n = self.node("ShaderNodeVectorMath", operation=op)
        self.set(n, 0, a)
        if b is not None:
            self.set(n, 1, b)
        if scale is not None:
            self.set(n, "Scale", scale)
        key = "Value" if op in ("DOT_PRODUCT", "LENGTH", "DISTANCE") else "Vector"
        return self.o(n, key)

    def maprange(self, v, a, b, c=0.0, d=1.0, interp="LINEAR", clamp=True):
        n = self.node("ShaderNodeMapRange", interpolation_type=interp, clamp=clamp)
        self.set(n, "Value", v)
        self.set(n, "From Min", a)
        self.set(n, "From Max", b)
        self.set(n, "To Min", c)
        self.set(n, "To Max", d)
        return self.o(n, "Result")

    def smooth(self, v, a, b):
        return self.maprange(v, a, b, interp="SMOOTHSTEP")

    def ramp(self, fac, stops, interp="LINEAR"):
        n = self.node("ShaderNodeValToRGB")
        cr = n.color_ramp
        cr.interpolation = interp
        while len(cr.elements) > 1:
            cr.elements.remove(cr.elements[-1])
        cr.elements[0].position = stops[0][0]
        cr.elements[0].color = stops[0][1]
        for pos, col in stops[1:]:
            e = cr.elements.new(pos)
            e.color = col
        self.set(n, "Fac", fac)
        return self.o(n, "Color")

    def mix(self, fac, a, b, blend="MIX", clamp=True):
        n = self.node("ShaderNodeMix", data_type="RGBA", blend_type=blend, clamp_result=clamp)
        self.set(n, "Factor", fac, want="VALUE")
        self.set(n, "A", a, want="RGBA")
        self.set(n, "B", b, want="RGBA")
        return self.o(n, "Result", want="RGBA")

    def mixf(self, fac, a, b):
        n = self.node("ShaderNodeMix", data_type="FLOAT")
        self.set(n, "Factor", fac, want="VALUE")
        self.set(n, "A", a, want="VALUE")
        self.set(n, "B", b, want="VALUE")
        return self.o(n, "Result", want="VALUE")

    def hsv(self, col, h=0.5, s=1.0, v=1.0, fac=1.0):
        n = self.node("ShaderNodeHueSaturation")
        self.set(n, "Hue", h)
        self.set(n, "Saturation", s)
        self.set(n, "Value", v)
        self.set(n, "Fac", fac)
        self.set(n, "Color", col)
        return self.o(n, "Color")

    def bump(self, height, strength=0.5, distance=0.05, normal=None):
        n = self.node("ShaderNodeBump")
        self.set(n, "Height", height)
        self.set(n, "Strength", strength)
        self.set(n, "Distance", distance)
        if normal is not None:
            self.set(n, "Normal", normal)
        return self.o(n, "Normal")

    def ao(self, distance=0.3, samples=8, only_local=False):
        n = self.node("ShaderNodeAmbientOcclusion", samples=samples, only_local=only_local)
        self.set(n, "Distance", distance)
        return self.o(n, "AO")

    # -- shaders ----------------------------------------------------------
    def principled(self, **inputs):
        n = self.node("ShaderNodeBsdfPrincipled")
        names = {
            "color": "Base Color", "rough": "Roughness", "normal": "Normal", "metal": "Metallic",
            "ior": "IOR", "trans": "Transmission Weight", "sss": "Subsurface Weight",
            "sss_radius": "Subsurface Radius", "sss_scale": "Subsurface Scale", "alpha": "Alpha",
            "spec": "Specular IOR Level", "coat": "Coat Weight", "sheen": "Sheen Weight",
            "emit": "Emission Color", "emit_strength": "Emission Strength",
        }
        for k, v in inputs.items():
            self.set(n, names.get(k, k), v)
        return self.o(n, "BSDF")

    def shader(self, kind, **inputs):
        n = self.node(kind)
        for k, v in inputs.items():
            self.set(n, k, v)
        return n.outputs[0]

    def mix_shader(self, fac, a, b):
        n = self.node("ShaderNodeMixShader")
        self.set(n, 0, fac)
        self.nt.links.new(a, n.inputs[1])
        self.nt.links.new(b, n.inputs[2])
        return n.outputs[0]

    def output(self, surface=None, volume=None, displacement=None):
        if surface is not None:
            self.nt.links.new(surface, self.out.inputs["Surface"])
        if volume is not None:
            self.nt.links.new(volume, self.out.inputs["Volume"])
        if displacement is not None:
            self.nt.links.new(displacement, self.out.inputs["Displacement"])


def new_material(name):
    mat = bpy.data.materials.get(name) or bpy.data.materials.new(name)
    return mat, G(mat)
