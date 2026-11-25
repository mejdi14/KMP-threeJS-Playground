import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private data class CPoint(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: CPoint) = CPoint(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: CPoint) = CPoint(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = CPoint(x * scale, y * scale, z * scale)
    fun dot(other: CPoint) = x * other.x + y * other.y + z * other.z
    fun cross(other: CPoint) = CPoint(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)
    fun length() = sqrt(dot(this))
    fun unit() = this * (1.0 / max(length(), 1e-8))
}

private data class CColor(val r: Double, val g: Double, val b: Double) {
    fun mix(other: CColor, amount: Double) = CColor(cMix(r, other.r, amount), cMix(g, other.g, amount), cMix(b, other.b, amount))
    fun shade(amount: Double) = CColor(r * amount, g * amount, b * amount)
}

private fun cColor(hex: Int): CColor {
    fun linear(byte: Int): Double {
        val s = byte / 255.0
        return if (s <= .04045) s / 12.92 else ((s + .055) / 1.055).pow(2.4)
    }
    return CColor(linear(hex shr 16), linear(hex shr 8 and 255), linear(hex and 255))
}

private fun cMix(a: Double, b: Double, t: Double) = a + (b - a) * t
private fun cStep(a: Double, b: Double, value: Double): Double {
    val t = ((value - a) / (b - a)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}
private fun cSmooth(a: Double, b: Double, k: Double): Double {
    val h = max(k - abs(a - b), 0.0) / k
    return min(a, b) - .25 * k * h * h
}
private fun cGaussian(q: Double) = exp(-q * q)
private fun cSet(target: dynamic, point: CPoint) { target.set(point.x, point.y, point.z) }
private fun cGroup(parent: dynamic): dynamic {
    val group = make(three.Group)
    parent.add(group)
    return group
}
private fun cAttribute(values: FloatArray, size: Int = 3): dynamic =
    make(three.BufferAttribute, values, size)

private fun cGeometry(positions: FloatArray, indices: Array<Int>, colors: FloatArray? = null, normals: FloatArray? = null): dynamic {
    val geometry = make(three.BufferGeometry)
    geometry.setAttribute("position", cAttribute(positions))
    geometry.setIndex(indices)
    if (colors != null) geometry.setAttribute("color", cAttribute(colors))
    if (normals != null) geometry.setAttribute("normal", cAttribute(normals)) else geometry.computeVertexNormals()
    return geometry
}

// Broad pigment steps keep facial planes readable under the roof. The real key shadow
// modulates the bands, while skylight keeps a little violet in the turned-away planes.
private fun cMaterial(): dynamic {
    val material = make(three.MeshStandardMaterial, opts(
        "vertexColors" to true, "roughness" to .98, "side" to three.DoubleSide
    ))
    material.customProgramCacheKey = { "gouache-figure" }
    material.onBeforeCompile = { shader: dynamic ->
        shader.vertexShader = "varying vec3 paintPoint;\n"+(shader.vertexShader as String)
            .replace("#include <begin_vertex>","#include <begin_vertex>\npaintPoint=position;")
        val source = "varying vec3 paintPoint;\n"+(shader.fragmentShader as String)
        shader.fragmentShader = source.replace("#include <opaque_fragment>", """
            vec3 direction = normalize(mat3(viewMatrix)*vec3(-.72,.57,.49));
            float facing = dot(normal,direction);
            float daylight = dot(reflectedLight.directDiffuse,vec3(.25,.55,.2))
                / max(.004,dot(diffuseColor.rgb,vec3(.25,.55,.2)));
            float lit = smoothstep(.015,.18,daylight);
            float mid = smoothstep(-.43,.04,facing);
            float wash = smoothstep(.12,.53,facing)*(.56+.44*lit);
            vec3 pigment = mix(vec3(.68,.69,.77),vec3(.86,.84,.84),mid);
            pigment = mix(pigment,vec3(1.19,1.09,.96),wash);
            float rim = pow(1.-clamp(dot(normal,normalize(vViewPosition)),0.,1.),3.);
            vec2 brushUV=vec2(paintPoint.x*193.+paintPoint.z*73.,paintPoint.y*260.+paintPoint.z*147.);
            float brush=sin(brushUV.x+.6*sin(brushUV.y*.29))*sin(brushUV.y*.57);
            pigment*=1.+.019*brush*(1.-smoothstep(.8,2.4,length(fwidth(brushUV))));
            outgoingLight = diffuseColor.rgb*pigment + rim*lit*vec3(.026,.015,.007);
            #include <opaque_fragment>
        """.trimIndent())
    }
    return material
}

private fun cAttach(parent: dynamic, geometry: dynamic, material: dynamic, shadow: Boolean = true): dynamic {
    val objectMesh = mesh(geometry, material)
    objectMesh.castShadow = shadow
    objectMesh.receiveShadow = true
    parent.add(objectMesh)
    return objectMesh
}

private fun cDot(parent: dynamic, at: CPoint, size: CPoint, hex: Int): dynamic {
    val dot = cAttach(parent, make(three.SphereGeometry, 1, 18, 12), matte(hex), false)
    cSet(dot.position, at)
    cSet(dot.scale, size)
    return dot
}

private typealias CField = (Double, Double, Double) -> Double
private typealias CPaint = (Double, Double, Double) -> CColor

private fun cEllipsoid(cx: Double, cy: Double, cz: Double, rx: Double, ry: Double, rz: Double): CField {
    val ax = 1.0 / (rx * rx)
    val ay = 1.0 / (ry * ry)
    val az = 1.0 / (rz * rz)
    val m = min(rx, min(ry, rz))
    return { x, y, z ->
        val dx = x - cx
        val dy = y - cy
        val dz = z - cz
        (sqrt(dx * dx * ax + dy * dy * ay + dz * dz * az) - 1.0) * m
    }
}

private fun cBlend(k: Double, vararg fields: CField): CField = { x, y, z ->
    var value = fields[0](x, y, z)
    for (i in 1 until fields.size) value = cSmooth(value, fields[i](x, y, z), k)
    value
}

private fun cCut(shape: CField, cut: CField, k: Double): CField =
    { x, y, z -> -cSmooth(-shape(x, y, z), cut(x, y, z), k) }

private fun cFront(field: CField, x: Double, y: Double, front: Double, inside: Double): Double {
    var lo = inside
    var hi = front
    repeat(16) {
        val mid = (lo + hi) * .5
        if (field(x, y, mid) < 0.0) lo = mid else hi = mid
    }
    return (lo + hi) * .5
}

/** One vertex per intersected voxel, snapped to the zero surface after averaging edge crossings. */
private fun cSculpt(field: CField, lo: CPoint, hi: CPoint, resolution: Int, paint: CPaint): dynamic {
    val range = hi - lo
    val step = max(range.x, max(range.y, range.z)) / resolution
    val nx = (range.x / step).toInt() + 2
    val ny = (range.y / step).toInt() + 2
    val nz = (range.z / step).toInt() + 2
    val plane = nx * ny
    val fieldValues = FloatArray(plane * nz)
    val vertexAt = IntArray(fieldValues.size) { -1 }
    for (z in 0 until nz) for (y in 0 until ny) for (x in 0 until nx) {
        fieldValues[x + nx * y + plane * z] = field(lo.x + x * step, lo.y + y * step, lo.z + z * step).toFloat()
    }

    val corners = intArrayOf(0, 1, nx, nx + 1, plane, plane + 1, plane + nx, plane + nx + 1)
    val edgeEnds = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 0, 2, 1, 3, 4, 6, 5, 7, 0, 4, 1, 5, 2, 6, 3, 7)
    val positions = mutableListOf<Float>()
    val normals = mutableListOf<Float>()
    val colors = mutableListOf<Float>()
    val indices = mutableListOf<Int>()
    val delta = step * .3

    fun gradient(x: Double, y: Double, z: Double) = CPoint(
        field(x + delta, y, z) - field(x - delta, y, z),
        field(x, y + delta, z) - field(x, y - delta, z),
        field(x, y, z + delta) - field(x, y, z - delta)
    )

    for (z in 0 until nz - 1) for (y in 0 until ny - 1) for (x in 0 until nx - 1) {
        val start = x + nx * y + plane * z
        var mask = 0
        for (i in corners.indices) if (fieldValues[start + corners[i]] < 0) mask = mask or (1 shl i)
        if (mask == 0 || mask == 255) continue

        var sx = 0.0
        var sy = 0.0
        var sz = 0.0
        var count = 0
        for (edge in edgeEnds.indices step 2) {
            val a = edgeEnds[edge]
            val b = edgeEnds[edge + 1]
            val da = fieldValues[start + corners[a]]
            val db = fieldValues[start + corners[b]]
            if ((da < 0) == (db < 0)) continue
            val t = (da / (da - db)).toDouble()
            sx += cMix((a and 1).toDouble(), (b and 1).toDouble(), t)
            sy += cMix((a shr 1 and 1).toDouble(), (b shr 1 and 1).toDouble(), t)
            sz += cMix((a shr 2 and 1).toDouble(), (b shr 2 and 1).toDouble(), t)
            count++
        }
        val p = CPoint(lo.x + (x + sx / count) * step, lo.y + (y + sy / count) * step, lo.z + (z + sz / count) * step)
        val g = gradient(p.x, p.y, p.z)
        val snap = (field(p.x, p.y, p.z) * 2.0 * delta / max(g.dot(g), 1e-10)).coerceIn(-1.0, 1.0)
        val q = p - g * snap
        val n = gradient(q.x, q.y, q.z).unit()
        val c = paint(q.x, q.y, q.z)
        vertexAt[start] = positions.size / 3
        positions.add(q.x.toFloat()); positions.add(q.y.toFloat()); positions.add(q.z.toFloat())
        normals.add(n.x.toFloat()); normals.add(n.y.toFloat()); normals.add(n.z.toFloat())
        colors.add(c.r.toFloat()); colors.add(c.g.toFloat()); colors.add(c.b.toFloat())
    }

    fun quad(a: Int, b: Int, c: Int, d: Int, outward: Boolean) {
        val ia = vertexAt[a]
        val ib = vertexAt[b]
        val ic = vertexAt[c]
        val id = vertexAt[d]
        if (min(min(ia, ib), min(ic, id)) < 0) return
        indices.add(ia); indices.add(if (outward) ib else id); indices.add(ic)
        indices.add(ia); indices.add(ic); indices.add(if (outward) id else ib)
    }

    for (z in 1 until nz - 1) for (y in 1 until ny - 1) for (x in 1 until nx - 1) {
        val i = x + nx * y + plane * z
        val inside = fieldValues[i] < 0.0
        if (inside != (fieldValues[i + 1] < 0.0)) quad(i - nx - plane, i - plane, i, i - nx, inside)
        if (inside != (fieldValues[i + nx] < 0.0)) quad(i - 1 - plane, i - 1, i, i - plane, inside)
        if (inside != (fieldValues[i + plane] < 0.0)) quad(i - 1 - nx, i - nx, i, i - 1, inside)
    }
    return cGeometry(positions.toFloatArray(), indices.toTypedArray(), colors.toFloatArray(), normals.toFloatArray())
}

private fun cGridPositions(nu: Int, nv: Int, point: (Double, Double) -> CPoint): FloatArray {
    val positions = FloatArray((nu + 1) * (nv + 1) * 3)
    var index = 0
    for (j in 0..nv) for (i in 0..nu) {
        val p = point(i.toDouble() / nu, j.toDouble() / nv)
        positions[index++] = p.x.toFloat()
        positions[index++] = p.y.toFloat()
        positions[index++] = p.z.toFloat()
    }
    return positions
}

private fun cGridIndices(nu: Int, nv: Int): Array<Int> {
    val indices = Array(nu * nv * 6) { 0 }
    var index = 0
    for (j in 0 until nv) for (i in 0 until nu) {
        val a = j * (nu + 1) + i
        val b = a + nu + 1
        indices[index++] = a
        indices[index++] = b
        indices[index++] = a + 1
        indices[index++] = b
        indices[index++] = b + 1
        indices[index++] = a + 1
    }
    return indices
}

private fun cGrid(
    nu: Int, nv: Int,
    paint: ((Double, Double, CPoint) -> CColor)? = null,
    point: (Double, Double) -> CPoint
): dynamic {
    val positions = cGridPositions(nu, nv, point)
    val colors = if (paint == null) null else FloatArray(positions.size).also { values ->
        var index = 0
        for (j in 0..nv) for (i in 0..nu) {
            val p = CPoint(positions[index].toDouble(), positions[index + 1].toDouble(), positions[index + 2].toDouble())
            val color = paint(i.toDouble() / nu, j.toDouble() / nv, p)
            values[index++] = color.r.toFloat()
            values[index++] = color.g.toFloat()
            values[index++] = color.b.toFloat()
        }
    }
    return cGeometry(positions, cGridIndices(nu, nv), colors)
}

private fun cSpline(points: List<CPoint>, u: Double): CPoint {
    val u2 = u.coerceIn(0.0, 1.0) * (points.size - 1)
    val i = floor(u2).toInt().coerceAtMost(points.size - 2)
    val t = u2 - i
    val a = points[max(i - 1, 0)]
    val b = points[i]
    val c = points[i + 1]
    val d = points[min(i + 2, points.size - 1)]
    return b + ((c - a) * t + (a * 2.0 - b * 5.0 + c * 4.0 - d) * (t * t) +
        (d - a + (b - c) * 3.0) * (t * t * t)) * .5
}

/** Sweeps an elliptical section along a continuous curve. */
private fun cSweepPoint(
    u: Double, v: Double, center: (Double) -> CPoint, spread: (Double) -> Pair<Double, Double>,
    reference: CPoint
): CPoint {
    val c = center(u)
    val tangent = (center(min(u + .003, 1.0)) - center(max(u - .003, 0.0))).unit()
    val sideways = tangent.cross(reference).unit()
    val up = sideways.cross(tangent).unit()
    val (width, depth) = spread(u)
    return c + sideways * (width * cos(v * 2.0 * PI)) + up * (depth * sin(v * 2.0 * PI))
}

private fun cTube(
    points: List<CPoint>, sides: Int, rings: Int,
    reference: CPoint = CPoint(0.0, 0.0, 1.0),
    paint: ((Double, Double, CPoint) -> CColor)? = null,
    spread: (Double) -> Pair<Double, Double>
): dynamic = cGrid(sides, rings, paint) { v, u ->
    cSweepPoint(u, v, { cSpline(points, it) }, spread, reference)
}

private class SeatedBoy(scene: dynamic) {
    private val root = cGroup(scene)
    private val torso = cGroup(root)
    private val head = cGroup(torso)
    private val hair = cGroup(head)
    private val eyes = mutableListOf<BoyEye>()
    private val greetingShoulder = make(three.Bone)
    private val greetingElbow = make(three.Bone)
    private val greetingRig: dynamic
    private val mouth: dynamic
    private val sleeveHems = mutableListOf<dynamic>()
    private val fabric = cMaterial()
    private val skin = cColor(0xf0b79a)
    private val warmSkin = cColor(0xe79b85)
    private val lightSkin = cColor(0xffd3af)

    init {
        root.position.set(-.48, .674, -.102)
        root.rotation.y = .23
        head.position.set(0.0, .432, .024)
        head.scale.set(1.17, 1.12, 1.10)
        greetingShoulder.position.set(.217,.277,.013)
        greetingElbow.position.set(.026,-.086,.108)
        greetingShoulder.add(greetingElbow)
        greetingShoulder.updateMatrixWorld(true)
        greetingRig = make(three.Skeleton,arrayOf(greetingShoulder,greetingElbow))
        torso.add(greetingShoulder)
        buildOutfit()
        mouth = buildFace()
        buildHair()
        buildSunHat()
        buildBag(scene)
    }

    private fun skinPaint(x: Double, y: Double, z: Double): CColor {
        val cheek = cGaussian((abs(x) - .097) / .049) * cGaussian((y - .126) / .047) * cStep(.04, .12, z)
        val ear = cStep(.127, .176, abs(x))
        val nose = cGaussian(x / .039) * cGaussian((y - .136) / .029) * cStep(.12, .165, z)
        val lip = cGaussian(x / .044) * cGaussian((y - .087) / .022) * cStep(.08, .13, z)
        val grain = .017 * sin(x * 128 + y * 139 + z * 239) * sin(z * 181 - y * 42)
        return skin.mix(lightSkin, .22 * cStep(.09, .29, y)).mix(warmSkin, .65 * cheek + .47 * ear + .34 * nose + .12 * lip)
            .shade(.93 + .09 * cStep(-.02, .15, z) + grain)
    }

    private fun buildFace(): dynamic {
        val face = cBlend(.026,
            cEllipsoid(0.0, .197, .008, .154, .146, .123),
            cEllipsoid(0.0, .128, .044, .133, .091, .102),
            cEllipsoid(0.0, .072, .045, .077, .050, .071),
            cEllipsoid(0.0, .051, -.001, .046, .078, .047),
            cEllipsoid(0.0, .159, .127, .017, .037, .022),
            cEllipsoid(-.002, .143, .151, .019, .016, .023),
            cEllipsoid(.085, .133, .078, .059, .056, .058),
            cEllipsoid(-.084, .132, .076, .061, .052, .060),
            cEllipsoid(.149, .146, .013, .034, .043, .031),
            cEllipsoid(-.148, .147, .013, .034, .044, .031)
        )
        var skull = face
        for (side in listOf(-1, 1)) {
            skull = cCut(skull, cEllipsoid(side * .065, .179, .133, .052, .030, .035), .008)
            skull = cCut(skull, cEllipsoid(side * .173, .149, .030, .012, .024, .017), .009)
        }
        cAttach(head, cSculpt(skull, CPoint(-.200, -.039, -.136), CPoint(.20, .370, .194), 68, ::skinPaint), fabric)

        for (side in listOf(-1, 1)) {
            eyes.add(buildEye(head, side * .065, .179, side, face))
            val browBase = cColor(0x422b25)
            val brow = cTube(listOf(-1.0, -.6, -.04, .53, 1.0).map { a ->
                val x = side * (.063 + a * .035)
                val y = .232 + .006 * (1 - a * a) - .006 * a + .0025 * side
                CPoint(x, y, cFront(face, x, y, .23, .02) + .0026)
            }, 8, 18, paint = { _, u, _ -> browBase.shade(.84 + .23 * sin(PI * u)) }) { u ->
                val w = .0015 + .0036 * sin(PI * u).pow(.65)
                w to (.56 * w)
            }
            cAttach(head, brow, fabric, false)
            // Dry vermilion hatch over the warm cheek; each dash hugs the cheek plane.
            for (i in 0..3) {
                val x = side * (.079 + i*.009)
                val y = .139 + .003*sin(i*1.2)
                val slash = (-1..1).map { k ->
                    val px = x + .0028*k
                    val py = y + .0035*k
                    CPoint(px,py,cFront(face,px,py,.22,.03)+.0016)
                }
                cAttach(head,cTube(slash,6,6) { u ->
                    val r = .0006 + .00065*sin(PI*u)
                    r to r
                }, matte(0xc87966), false)
            }
            val nx = side * .010
            cDot(head,CPoint(nx,.139,cFront(face,nx,.139,.21,.06)+.001),
                CPoint(.0022,.0010,.0011),0xad7967)
        }

        fun lips(smile: Double, lower: Boolean, u: Double, v: Double): CPoint {
            val a = 2.0 * u - 1.0
            val x = a * (.029 + .0075 * smile)
            val height = if (lower) .0040 else .0017 + .0012 * smile
            val y = .090 + smile * (.0105 * a * a - .002 + .0022*a) + .0014 * a * a + if (lower) -.0060 else .0
            val ry = y + (v - .5) * 2.0 * height * (.15 + .85 * (1.0 - a * a))
            return CPoint(x, ry, cFront(face, x, ry, .23, .04) + if (lower) .00085 else .0018)
        }
        fun mouthPart(lower: Boolean, hex: Int): dynamic {
            val geometry = cGrid(28, 6) { u, v -> lips(0.0, lower, u, v) }
            geometry.morphAttributes.position = arrayOf(cAttribute(cGridPositions(28, 6) { u, v -> lips(1.0, lower, u, v) }))
            val material = matte(hex)
            material.side = three.DoubleSide
            return cAttach(head, geometry, material, false)
        }
        return arrayOf(mouthPart(false, 0x8c5249), mouthPart(true, 0xeb9b83))
    }

    private class BoyEye(val lids: dynamic, val gaze: dynamic)

    private fun buildEye(parent: dynamic, cx: Double, cy: Double, side: Int, face: CField): BoyEye {
        val z = cFront(face,cx,cy,.25,.03)
        val group = cGroup(parent)
        group.position.set(cx,cy,z)
        val gaze = opts("value" to make(three.Vector2, .04, .0))
        fun surface(u: Double, v: Double): CPoint {
            val a = 2*u-1
            val arch = max(0.0,1.0-a*a).pow(.68)
            val x = a*.0435
            val y = (.043*v-.0155)*arch+.0025*a*side
            val f = cFront(face,cx+x,cy+y,.24,.03)-z
            return CPoint(x,y,f+.0024+.005*arch*sin(PI*v))
        }
        // Shader coordinates are physical on the face so the iris remains round
        // and is clipped cleanly by the almond opening when the child looks aside.
        val geometry = cGrid(40,16) { u,v -> surface(u,v) }
        val material = make(three.MeshBasicMaterial,opts("side" to three.DoubleSide))
        material.customProgramCacheKey = { "painted-eye" }
        material.onBeforeCompile = { shader: dynamic ->
            shader.uniforms.uGaze = gaze
            shader.vertexShader = "varying vec2 eyePlane;\n" + (shader.vertexShader as String)
                .replace("#include <begin_vertex>","#include <begin_vertex>\neyePlane=position.xy/.022;")
            shader.fragmentShader = "varying vec2 eyePlane; uniform vec2 uGaze;\n" +
                (shader.fragmentShader as String).replace("#include <color_fragment>", """
                    vec2 p = eyePlane-uGaze;
                    float r = length(p*vec2(1.04,.82));
                    float aa = max(.012,fwidth(r));
                    vec3 sclera = mix(vec3(.99,.88,.71),vec3(.65,.58,.56),smoothstep(.48,1.08,eyePlane.y)*.55);
                    vec3 iris = mix(vec3(.30,.155,.065),vec3(.048,.035,.034),smoothstep(-.91,.31,p.y));
                    iris = mix(iris,vec3(.034,.025,.029),smoothstep(.79,.95,r));
                    iris = mix(iris,vec3(.021,.017,.023),1.0-smoothstep(.49-aa,.49+aa,r));
                    vec3 col = mix(sclera,iris,1.0-smoothstep(1.0-aa,1.0+aa,r));
                    col = mix(col,vec3(1.,.97,.85),1.0-smoothstep(.16-aa,.16+aa,length(p-vec2(-.28,.40))));
                    col = mix(col,vec3(.88,.66,.35),.8*(1.0-smoothstep(.075-aa,.075+aa,length(p-vec2(.31,-.57)))));
                    diffuseColor.rgb=col;
                """.trimIndent())
        }
        cAttach(group,geometry,material,false)
        for (top in listOf(false,true)) {
            val rim = cTube((0..14).map { surface(it/14.0,if(top) 1.0 else 0.0) },8,32) { u ->
                val r = (if(top) .0039 else .0015)*(.16+.84*sin(PI*u).pow(.6))
                r to r
            }
            cAttach(group,rim,matte(if(top) 0x483035 else 0xaf7468),false)
        }
        return BoyEye(group,gaze)
    }

    private fun buildHair() {
        val ink = cColor(0x302f38)
        val chestnut = cColor(0x564249)
        val copper = cColor(0x88614f)
        fun crown(a: Double, theta: Double): CPoint {
            val volume = 1.0+.025*sin(3*a+theta)+.016*sin(7*a-theta)
            return CPoint(.174*sin(theta)*sin(a)*volume-.012*cos(theta),
                .206+.167*cos(theta)*volume,-.006+.150*sin(theta)*cos(a)*volume)
        }
        cAttach(hair,cGrid(72,35,{ _,v,p -> ink.mix(chestnut,.30+.32*(1.0-v)+.09*sin(p.x*32.0)) }) { u,v ->
            val a = 2*PI*u
            val edge = 2.18-.97*max(0.0,cos(a)).pow(.75)
            crown(a,max(.001,v*edge))
        },fabric)

        // Broad overlapping locks follow the scalp from an offset part. Their
        // asymmetric lens sections fold towards pointed tips that lift off the head.
        for(i in 0 until 19) {
            val a = -PI+2*PI*i/19.0
            val phase = sin(i*8.17+.9)
            val front = max(0.0,cos(a))
            val end = 2.22-.98*front + .24*phase + .21*sin(a*3.1-.6)*front
            val sweep = .94+.22*sin(a*1.7)+.10*phase
            val halfWidth = .22+.054*sin(i*2.71)
            val geo = cGrid(20,36,{ v,u,_ ->
                val ridge = max(0.0,cos(2*PI*v-.65))
                val shine = cGaussian((u-.39-.08*phase)/.17)*ridge
                ink.mix(chestnut,.25+.40*ridge+.12*phase).mix(copper,.30*shine)
            }) { v,u ->
                val angle = a-sweep*(1.0-u)*(1.0-u) + .10*sin(PI*u+phase)
                val theta = .20+(end-.20)*u
                val breadth = sin(PI*u).pow(.56)*halfWidth*(1.0-.48*cStep(.73,1.0,u))
                val across = cos(v*2*PI)
                val relief = sin(v*2*PI)
                val center = crown(angle+breadth*across,theta)
                val normal = CPoint(sin(theta)*sin(angle),cos(theta),sin(theta)*cos(angle))
                center + normal*(.004 + .013*sin(PI*u)*(.40+.60*relief) + .017*u*u*u*(.55+.45*phase)) +
                    CPoint(-.034*abs(sin(a))*u*u+.020*phase*u*u,.011*phase*u*u,0.0)
            }
            cAttach(hair,geo,fabric,false)
        }
        val bangs = listOf(
            listOf(CPoint(.082,.344,.044),CPoint(.038,.345,.097),CPoint(-.032,.321,.143),CPoint(-.087,.269,.136),CPoint(-.121,.253,.123)),
            listOf(CPoint(.011,.346,.085),CPoint(-.063,.334,.118),CPoint(-.124,.296,.095),CPoint(-.161,.252,.070),CPoint(-.185,.246,.055)),
            listOf(CPoint(-.049,.331,.080),CPoint(-.109,.308,.089),CPoint(-.160,.275,.069),CPoint(-.187,.257,.043),CPoint(-.204,.265,.034)),
            listOf(CPoint(.066,.351,.079),CPoint(.089,.320,.113),CPoint(.090,.282,.138),CPoint(.072,.251,.144),CPoint(.067,.230,.147))
        )
        for ((i, path) in bangs.withIndex()) {
            cAttach(hair,cTube(path,16,36,CPoint(0.0,0.0,1.0),{ v,u,_ ->
                val paint = .40+.30*cos(2*PI*v)+.22*cGaussian((u-.42)/.18)
                ink.mix(chestnut,paint).mix(copper,.15*cGaussian((v-.2)/.10)*sin(PI*u))
            }) { u ->
                val w=(.024+.004*sin(i*2.1))*(.02+sin(PI*u).pow(.72))
                w to w*.40
            },fabric,false)
        }
    }

    private fun buildSunHat() {
        // A used straw hat, pushed up at the front. Four profile sections describe
        // the rolled brim, crease above the ribbon, domed crown and thumb dent.
        val hat=cGroup(head)
        hat.position.set(-.008,.302,-.008)
        hat.scale.set(1.19,1.19,1.16)
        hat.rotation.set(-.10,.16,.112)
        val honey=cColor(0xd6a66e)
        val oat=cColor(0xf6d49a)
        val ochre=cColor(0xb88552)
        val ribbon=cColor(0x425257)
        fun brim(a: Double,t: Double): CPoint {
            val radius=.148+.108*t
            val wobble=.007*sin(3*a+.8)+.003*sin(7*a-.4)
            return CPoint((radius+wobble*t)*sin(a),.006+.019*t*t+
                t*(.010*sin(2*a-.4)+.008*sin(3*a+.8))+.003*sin(PI*t*2),
                (radius*.88+wobble*t)*cos(a))
        }
        val straw=cMaterial()
        val before=straw.onBeforeCompile
        straw.customProgramCacheKey={ "gouache-straw" }
        straw.onBeforeCompile={ shader: dynamic, renderer: dynamic ->
            before.call(straw,shader,renderer)
            shader.vertexShader="varying vec3 strawP;\n"+(shader.vertexShader as String)
                .replace("#include <begin_vertex>","#include <begin_vertex>\nstrawP=position;")
            shader.fragmentShader="varying vec3 strawP;\n"+(shader.fragmentShader as String)
                .replace("#include <color_fragment>", """
                    #include <color_fragment>
                    float angle=atan(strawP.x,strawP.z/.88);
                    float coil=length(strawP.xz*vec2(1.,1./.88))*168.+strawP.y*141.;
                    float rib=sin(6.283*coil+angle+.4*sin(4.*angle));
                    float yarn=sin(angle*119.+coil*2.);
                    float visible=1.-smoothstep(.18,.62,fwidth(coil));
                    diffuseColor.rgb*=1.+visible*(.074*rib+.055*yarn);
                """.trimIndent())
        }
        cAttach(hat,cGrid(112,35,{ u,v,_ ->
            honey.mix(oat,.28+.35*v+.08*sin(2*PI*u*3)).mix(ochre,.19*cStep(.91,1.0,v))
        }) { u,v -> brim(u*2*PI,v) },straw)
        val edging=(0..84).map { brim(it*2*PI/84,1.0) }
        cAttach(hat,cTube(edging,9,106,CPoint(0.0,1.0,0.0)) { .0032 to .0035 },matte(0xd0a171))
        val profile=listOf(CPoint(.151,.008,.140),CPoint(.154,.025,.142),
            CPoint(.146,.063,.137),CPoint(.137,.084,.130),CPoint(.113,.097,.110),
            CPoint(.075,.105,.075),CPoint(.033,.099,.039),CPoint(.001,.098,.001))
        fun cap(a: Double,v: Double): CPoint {
            val q=cSpline(profile,v)
            return CPoint(sin(a)*q.x,q.y+.004*sin(2*a)*sin(v*PI),cos(a)*q.z)
        }
        cAttach(hat,cGrid(110,48,{ u,v,_ ->
            honey.mix(oat,.33+.22*v+.10*cos(2*PI*u))
        }) { u,v -> cap(u*2*PI,v) },straw)
        cAttach(hat,cGrid(96,12,{ _,v,_ ->
            ribbon.mix(cColor(0x819183),.12+.19*cGaussian((v-.82)/.075))
        }) { u,v ->
            val a=u*2*PI
            val q=cap(a,.044+.191*v)
            CPoint(q.x*1.012,q.y+.0012*cos(3*a),q.z*1.012)
        },fabric,false)
    }

    private fun buildNeckerchief() {
        val red=cColor(0xb24d3d)
        val coral=cColor(0xe5895e)
        val geo=cGrid(64,15,{ u,v,_ -> red.mix(coral,.18+.30*v+.13*sin(6*PI*u+v)) }) { u,v ->
            val a=2*PI*u
            val front=max(0.0,cos(a))
            val drop=.022+.072*front.pow(4.0)
            val rad=.064+.042*(1-v)+.004*sin(v*PI*3+a)
            CPoint(sin(a)*rad,.427-(1-v)*drop+.005*sin(2*a),.009+cos(a)*(rad+.010*(1-v)))
        }
        cAttach(torso,geo,fabric,false)
        val knot=cDot(torso,CPoint(-.072,.401,.051),CPoint(.023,.019,.022),0xae4b3a)
        knot.rotation.z=.48
        for(i in 0..1) {
            val j=i.toDouble()
            cAttach(torso,cGrid(8,22,{ u,v,_ -> red.mix(coral,.18+.32*u+.12*sin(PI*v)) }) { u,v ->
                val w=(.013+.007*sin(PI*v))*(1.0-cStep(.70,1.0,v))
                CPoint(-.077-.069*v-.021*j*v,.402-.052*v-.039*j*v+(u-.5)*w,
                    .054+.040*v+(u-.5)*w*2+.010*sin(PI*v))
            },fabric,false)
        }
    }

    private fun armPart(geometry: dynamic, material: dynamic, right: Boolean) {
        if (!right) {
            cAttach(torso,geometry,material)
            return
        }
        val positions=geometry.getAttribute("position")
        val count=positions.count as Int
        val ids=IntArray(4*count)
        val weights=FloatArray(4*count)
        for (i in 0 until count) {
            val w=cStep(.080,.196,positions.getZ(i) as Double)
            ids[i*4+1]=1
            weights[i*4]=(1-w).toFloat()
            weights[i*4+1]=w.toFloat()
        }
        geometry.setAttribute("skinIndex",make(three.Uint16BufferAttribute,ids,4))
        geometry.setAttribute("skinWeight",cAttribute(weights,4))
        val sleeve=make(three.SkinnedMesh,geometry,material)
        sleeve.bind(greetingRig,make(three.Matrix4))
        sleeve.castShadow=true
        sleeve.receiveShadow=true
        sleeve.frustumCulled=false
        torso.add(sleeve)
    }

    private fun buildOutfit() {
        val ivory = cColor(0xf0ded0)
        val linen = cColor(0xbba994)
        val white = cColor(0xffeed1)
        val teal = cColor(0x364d60)
        val tealLight = cColor(0x667886)
        val shoe = cColor(0x725343)
        val rubber = cColor(0xada287)
        val slateThread = cColor(0x8c9a8d)

        val shirtProfiles = listOf(
            CPoint(.001, .036, .001), CPoint(.175, .046, .108), CPoint(.181, .085, .115),
            CPoint(.158, .193, .105), CPoint(.165, .286, .102), CPoint(.184, .351, .093),
            CPoint(.143, .391, .075), CPoint(.050, .421, .049), CPoint(.047, .426, .046)
        )
        cAttach(torso, cGrid(80, 106, { u, v, p ->
            val fold = .5 + .5 * sin(u * 12 * PI + 3.4 * v + sin(v * 11.0))
            val waist = cGaussian((p.y - .09) / .05)
            val dyeLine = .5+.5*cos((p.y + .007*sin(2*PI*u+.5) + .004*sin(6*PI*u+v*4)) * 151)
            val seaBlue = cColor(0x365966)
            white.mix(ivory,.41+.25*fold).mix(linen,.12*fold+.19*waist)
                .mix(seaBlue,.94*cStep(.55,.76,dyeLine)*cStep(.055,.072,p.y)*(1.0-cStep(.32,.34,p.y)))

        }) { u, v ->
            val p = cSpline(shirtProfiles, v)
            val a = 2.0 * PI * u
            val lower = cGaussian((p.y - .090) / .076)
            val fold = lower * (.011 * sin(a * 6 + p.y * 46) + .005 * sin(a * 11 - p.y * 34)) +
                .004 * sin(a * 4 + p.y * 17)
            CPoint((p.x + fold) * sin(a), p.y + .006 * lower * sin(a * 3), (p.z + fold) * cos(a) + .007)
        }, fabric)

        buildNeckerchief()
        val collarPoints = (0..22).map { j ->
            val a = 2.0 * PI * j / 22.0
            CPoint(.054 * sin(a), .421 - .020 * max(0.0, cos(a)), .007 + .053 * cos(a))
        }
        cAttach(torso, cTube(collarPoints, 9, 42, CPoint(0.0, 1.0, 0.0)) { .0046 to .0048 }, matte(0xb7b6a0))
        val pocket = cGrid(8, 8) { u, v ->
            val width = cMix(.033, .040, cStep(0.0, .24, v))
            val x = -.080 + (u * 2 - 1) * width
            val y = .241 + v * .082 + .008 * abs(u - .5)
            CPoint(x, y, .108 * sqrt(max(.03, 1 - (x / .174).pow(2.0))) + .011)
        }
        val pocketMaterial = matte(0xe5cfa1)
        pocketMaterial.side = three.DoubleSide
        cAttach(torso, pocket, pocketMaterial, false)
        cAttach(torso, cTube(listOf(
            CPoint(-.114, .323, .098), CPoint(-.093, .322, .107),
            CPoint(-.068, .322, .110), CPoint(-.041, .325, .113)
        ), 6, 16) { .0019 to .0017 }, matte(0xbfae8f), false)
        val patch = cDot(torso, CPoint(-.083, .290, .113), CPoint(.009,.011,.0015), 0x8d9e74)
        patch.rotation.z = -.44

        for (side in listOf(-1, 1)) {
            val mirror = side.toDouble()
            val sleevePivot = cGroup(torso)
            sleevePivot.position.set(mirror * .133, .347, -.006)
            val sleeve = cTube(listOf(CPoint(mirror * -.069, -.016, 0.0), CPoint(mirror * .026, -.005, .008),
                CPoint(mirror * .095, -.086, .014)), 34, 26,
                paint = { v, u, _ ->
                    val thread = cGaussian((u - .897) / .017) + .61 * cGaussian((u - .953) / .013)
                    ivory.mix(linen, .12 + .22 * sin(v * PI * 10 + u * 5).pow(2.0) + .17 * cStep(.88, 1.0, u))
                        .mix(slateThread, .76 * thread).mix(teal,.53*cGaussian((u-.83)/.028))
                }) { u ->
                val scallop = .0025 * sin(u * 19.0)
                val flare = cMix(.21, 1.0, cStep(0.0, .36, u))
                (cMix(.075, .058, u) + scallop) * flare to (cMix(.073, .057, u) + scallop) * flare
            }
            cAttach(sleevePivot, sleeve, fabric)
            val seam = cGrid(32, 3, { _, _, _ -> cColor(0xa3a899) }) { v, u ->
                val a = v * 2 * PI
                val p = CPoint(mirror * .093, -.082, .013)
                val tangent = CPoint(mirror * .5, -.86, .078).unit()
                val across = tangent.cross(CPoint(0.0, 0.0, 1.0)).unit()
                val normal = across.cross(tangent).unit()
                p + tangent * ((u - .50) * .005) + across * (.061 * cos(a)) + normal * (.059 * sin(a))
            }
            cAttach(sleevePivot, seam, fabric, false)
            sleeveHems.add(sleevePivot)

            // The forearm flows into the wrist and palm; fingertips curl around the knee.
            val arm = cTube(listOf(
                CPoint(mirror * .218, .277, .013), CPoint(mirror * .247, .205, .094),
                CPoint(mirror * .227, .149, .224), CPoint(mirror * .158, .106, .297),
                CPoint(mirror * .149, .081, .352)
            ), 22, 32, CPoint(1.0, 0.0, .1), { v, u, _ ->
                skin.mix(lightSkin, .12 + .16 * sin(v * 2 * PI)).mix(warmSkin, .13 * cStep(.77, 1.0, u))
            }) { u ->
                val r = cMix(.049, .025, u) + .004 * cGaussian((u - .65) / .11)
                r to (r * .90)
            }
            armPart(arm, fabric, side>0)
            for (digit in 0..3) {
                val x = mirror * (.123 + digit * .015)
                val d = 1.0 - abs(digit - 1.6) * .13
                val finger = cTube(listOf(
                    CPoint(x, .092, .335),
                    CPoint(x - mirror * .004, .076, .358 + d * .013),
                    CPoint(x - mirror * .006, .072 - d * .011, .373 + d * .019),
                    CPoint(x - mirror * .007, .058 - d * .016, .367 + d * .017)
                ), 10, 13, paint = { _, u, _ -> skin.mix(warmSkin, .22 * u) }) { u ->
                    val r = cMix(.0095, .0051, u) * (1 - .98 * cStep(.84, 1.0, u))
                    r to (r * .95)
                }
                armPart(finger, fabric, side>0)
            }
            armPart(cTube(listOf(CPoint(mirror * .143, .105, .325),
                CPoint(mirror * .111, .093, .339), CPoint(mirror * .096, .070, .354)
            ), 12, 14) { u -> cMix(.011, .004, u) to cMix(.011, .004, u) }, matte(0xe9b28f),side>0)

            val x = mirror * .106
            val shorts = cTube(listOf(
                CPoint(x, .055, -.110), CPoint(x + mirror * .006, .010, .037),
                CPoint(x + mirror * .012, -.001, .235), CPoint(x + mirror * .019, -.014, .335)
            ), 34, 28, CPoint(0.0, 1.0, 0.0), { v, u, p ->
                val crease = .50 + .5 * sin(v * 25.13 + u * 9.0) * sin(u * 11.3)
                teal.mix(tealLight, .14 + crease * .16 + .11 * cStep(.93, 1.0, u))
                    .shade(.93 + .07 * cStep(-.02,.04,p.y))
            }) { u ->
                val w = cMix(.112, .084, u)
                w to (w * cMix(.74, .77, u))
            }
            cAttach(root, shorts, fabric)
            val leg = cTube(listOf(
                CPoint(x + mirror * .018, .012, .330),
                CPoint(x + mirror * .020, -.041, .359),
                CPoint(x + mirror * .026, -.110, .354),
                CPoint(x + mirror * .042, -.235, .354),
                CPoint(x + mirror * .056, -.348, .366),
                CPoint(x + mirror * .063, -.397, .390)
            ), 32, 40, paint = { _, u, p ->
                val kneeBlush = .26 * cGaussian((u - .23) / .18) * cStep(.365,.405,p.z)
                skin.mix(warmSkin, .06 + kneeBlush + .15 * cStep(.8,1.0,u))
            }) { u ->
                val radius = cMix(.056,.034,u) + .010 * cGaussian((u-.27)/.17)
                radius to (radius * (.88 + .11 * cGaussian((u-.25)/.19)))
            }
            cAttach(root, leg, fabric)
            val ankleX = x + mirror * .063
            val sock = cTube(listOf(
                CPoint(ankleX - mirror * .005, -.345, .366),
                CPoint(ankleX, -.379, .374), CPoint(ankleX, -.422, .390)
            ), 30, 18, paint = { v, u, _ ->
                ivory.mix(linen, .17 + .12 * sin(v * 2 * PI * 25).pow(2.0)).mix(teal,.72*(cGaussian((u-.24)/.042)+cGaussian((u-.39)/.036)))
            }) { u ->
                val radius = .036 + .005 * (1 - u)
                radius to (radius * .90)
            }
            cAttach(root, sock, fabric)

            val foot = cBlend(.017,
                cEllipsoid(ankleX, -.413, .398, .050,.055,.061),
                cEllipsoid(ankleX + mirror * .005, -.430, .470, .057,.044,.093),
                cEllipsoid(ankleX + mirror * .010, -.443, .497, .061,.029,.070))
            cAttach(root, cSculpt(foot, CPoint(ankleX-.074,-.487,.328), CPoint(ankleX+.080,-.344,.582), 28) { _, y, z ->
                shoe.mix(rubber, max(1.0 - cStep(-.451, -.446, y), .85 * cStep(.504, .513, z))).mix(teal,(1.0-cStep(-.464,-.460,y))*.87)
            }, fabric)
            for (lace in 0..3) {
                val z=.422+lace*.019
                val ends=listOf(CPoint(ankleX-.030,0.0,z),CPoint(ankleX,0.0,z+.004),CPoint(ankleX+.031,0.0,z+.009))
                val points=ends.map { at ->
                    // Solve the upper surface so the laces follow the instep.
                    var low=-.430
                    var high=-.311
                    repeat(13) {
                        val h=(low+high)*.5
                        if(foot(at.x,h,at.z)<0.0) low=h else high=h
                    }
                    CPoint(at.x,high+.0022,at.z)
                }
                cAttach(root,cTube(points,7,12,CPoint(0.0,1.0,0.0)) { .0026 to .0020 },matte(0xdfd1b6),false)
            }
        }
    }

    private fun buildBag(scene: dynamic) {
        val bag = cGroup(scene)
        bag.position.set(-1.035, .786, -.160)
        bag.rotation.set(-.12, .35, .045)
        val canvas = cColor(0x8e8551)
        val ochre = cColor(0xafa16a)
        val flap = cColor(0x89734e)
        val leather = cColor(0x79553e)
        val bagField: CField = { x,y,z ->
            val qx=abs(x)-.145
            val qy=abs(y)-.081
            val qz=abs(z+.009*sin(x*15.0))-.055
            sqrt(max(0.0,qx).pow(2)+max(0.0,qy).pow(2)+max(0.0,qz).pow(2))+
                min(0.0,max(qx,max(qy,qz)))-.027
        }
        cAttach(bag, cSculpt(bagField, CPoint(-.189,-.122,-.119), CPoint(.19,.131,.102), 40) { x,y,z ->
            val weave = sin(x * 298 + z * 200) * sin(y * 212 - x * 121)
            canvas.mix(ochre,.30 + .18 * cStep(0.0,.09,y) + .10 * weave).mix(leather,.14 * (1.0-cStep(-.08,.0,y)))
        }, fabric)
        cAttach(bag, cGrid(32, 24, { u, v, _ ->
            val seam=cGaussian((v-.944)/.010)*cStep(.24,.77,.5+.5*cos(u*PI*72))
            flap.mix(ochre,.29+.08*sin(u*41+v*19)).mix(cColor(0xd5bd8b),.8*seam)
        }) { u,v ->
            val a = u * 2.0 - 1.0
            val x = a * cMix(.131,.144,sin(PI * v))
            val y = .099 - .142 * v + .023 * a * a * cStep(.36, 1.0, v)
            val z = cFront(bagField, x, y, .13, -.015) + .006 + .004 * cos(v * PI)
            CPoint(x,y,z)
        }, fabric)
        for (side in listOf(-1, 1)) {
            val x = side * .079
            fun surface(y: Double, offset: Double) = CPoint(x,y,cFront(bagField,x,y,.13,.0)+offset)
            cAttach(bag,cTube(listOf(surface(.098,.007),surface(.064,.012),surface(-.037,.010),
                surface(-.072,.004)),14,24,CPoint(1.0,0.0,0.0)) { .005 to .013 },matte(0x745540))
            val brass=surface(-.023,.020)
            val loop=listOf(CPoint(-.016,.013,.0),CPoint(.016,.013,.0),CPoint(.016,-.012,.0),
                CPoint(-.016,-.012,.0),CPoint(-.016,.013,.0)).map { it+brass }
            cAttach(bag,cTube(loop,7,24) { .0026 to .0026 },matte(0xcfb478),false)
            cDot(bag,surface(-.050,.014),CPoint(.003,.0021,.0019),0xd2b473)
        }
        val strap = cTube(listOf(CPoint(-.146,.027,.004), CPoint(-.185,.132,-.023), CPoint(-.133,.206,-.091),
            CPoint(-.016,.198,-.132), CPoint(.120,.125,-.101), CPoint(.155,.032,-.010)
        ), 10, 36, CPoint(.1,.25,1.0)) { .018 to .0048 }
        cAttach(bag,strap,matte(0x8a6947))
    }

    fun sample(t: Double) {
        val eyesFirst = cStep(2.97, 3.19, t)
        val turn = cStep(3.10, 3.89, t)
        val smile = cStep(3.80, 4.61, t)
        val breath = sin(2.0 * PI * (t / 3.2) + .5)
        val breeze = .55 * sin(t * 3.2) + .27 * sin(t * 6.7 + .6)
        torso.rotation.x = -.016 + .041 * turn + .010 * breath
        torso.rotation.y = .015 * breath + .075 * turn
        torso.rotation.z = .008 * breath - .027 * turn
        head.rotation.y = .044 + .82 * turn + .014 * sin(t * 2.3)
        head.rotation.x = .008 + .345 * turn - .047 * smile + .012 * sin(t * 2.7)
        head.rotation.z = -.027 - .070 * turn - .010 * breath
        hair.rotation.x = .0073 * breeze
        hair.rotation.z = .0108 * breeze
        for (i in sleeveHems.indices) sleeveHems[i].rotation.z = breeze * (i * 2 - 1) * .020
        val hello = cStep(3.28,4.48,t)
        greetingShoulder.rotation.set(-.55*hello,.77*hello,.41*hello)
        greetingElbow.rotation.set(-.25*hello,.44*hello,.12*hello)
        val blink = cGaussian((t - .73) / .061) + cGaussian((t - 2.55) / .057) + cGaussian((t - 4.67) / .069)
        for (eye in eyes) {
            eye.lids.scale.y = max(.055, 1.0 - .95 * blink - smile * .24)
            eye.gaze.value.set(.04 + .61*eyesFirst - .21*turn, -.025 - .24*eyesFirst + .13*turn)
        }
        mouth[0].morphTargetInfluences[0] = smile
        mouth[1].morphTargetInfluences[0] = smile
    }
}

private class Tabby(scene: dynamic) {
    private val root = cGroup(scene)
    private val body = cGroup(root)
    private val head = cGroup(body)
    private val ears = mutableListOf<dynamic>()
    private val eyelids = mutableListOf<dynamic>()
    private val legs = mutableListOf<CatLeg>()
    private val fur = cMaterial()
    private val shoulders = make(three.Bone)
    private val haunches = make(three.Bone)
    private val tailPositions: dynamic
    private val tailGeometry: dynamic
    private val gold = cColor(0xcc7843)
    private val light = cColor(0xf2a458)
    private val cream = cColor(0xffe9c8)
    private val stripe = cColor(0x99583c)
    private val shadow = cColor(0x825438)
    private val tau = PI * 2.0

    init {
        root.name = "Tabby ground reference"
        val paintCoat=fur.onBeforeCompile
        fur.customProgramCacheKey={ "tabby-brush" }
        fur.onBeforeCompile={ shader: dynamic, renderer: dynamic ->
            paintCoat.call(fur,shader,renderer)
            shader.fragmentShader=(shader.fragmentShader as String).replace("#include <color_fragment>", """
                #include <color_fragment>
                vec2 lay=vec2(paintPoint.z*2.4+.5*paintPoint.y,paintPoint.y*8.3+paintPoint.x*3.7);
                lay.y+=.18*sin(paintPoint.z*17.)+.12*sin(paintPoint.x*24.);
                vec2 bristle=lay*42.;
                vec2 cell=floor(bristle);
                float seed=fract(sin(dot(cell,vec2(34.61,67.14)))*4376.17);
                vec2 fibrePoint=fract(bristle)-vec2(.5,.5+.18*(seed-.5));
                float dash=1.-smoothstep(.50,.95,length(fibrePoint*vec2(2.5,5.8)));
                float keep=1.-smoothstep(.26,.90,length(fwidth(bristle)));
                diffuseColor.rgb*=1.+.12*dash*(2.*seed-1.)*keep;
            """.trimIndent())
        }
        buildBody()
        head.scale.set(1.35,1.32,1.22)
        buildHead()
        buildLegs()
        tailGeometry = cGrid(11, 38, { v, u, _ ->
            val bands = cStep(.54, .88, .5 + .5 * sin(14.7 * PI * u + .27 * cos(2 * PI * v)))
            gold.mix(light, .24 * cStep(-.5, .8, sin(v * tau))).mix(stripe, .63 * bands + .23 * cStep(.90, 1.0, u))
        }) { v, u -> tailPoint(v, u, 0.0, 0.0, 0.0) }
        tailPositions = tailGeometry.getAttribute("position")
        tailPositions.setUsage(three.DynamicDrawUsage)
        val tail = cAttach(body, tailGeometry, fur)
        tail.frustumCulled = false
    }

    private fun mottled(x: Double, y: Double, z: Double): Double =
        sin(x * 184.0 + y * 86.0 + z * 174.0) * sin(x * 123.0 + z * 206.0 - y * 150.0)

    private fun buildBody() {
        val bodyField = cBlend(.047,
            cEllipsoid(0.0, -.004, -.043, .126, .132, .225),
            cEllipsoid(-.006, .025, -.209, .130, .150, .151),
            cEllipsoid(.004, .035, .119, .107, .129, .127),
            cEllipsoid(0.0, .086, .190, .086, .108, .095),
            cEllipsoid(0.0, -.050, .142, .082, .084, .099))
        val g = cSculpt(bodyField,CPoint(-.163,-.167,-.398),CPoint(.164,.209,.321),68,::coatPaint)
        val p = g.getAttribute("position")
        val count = p.count as Int
        val indices = IntArray(count*4)
        val weights = FloatArray(count*4)
        // Paint weights across the saddle in bind space. The shoulder can lift and
        // the rump can compress without breaking the continuous painted coat.
        for(i in 0 until count) {
            val z = p.getZ(i) as Double
            val front = cStep(-.06,.15,z)*.95
            val back = (1.0-cStep(-.24,-.055,z))*.97
            indices[4*i+1]=1
            indices[4*i+2]=2
            weights[4*i]=(1.0-front-back).toFloat()
            weights[4*i+1]=front.toFloat()
            weights[4*i+2]=back.toFloat()
        }
        g.setAttribute("skinIndex",make(three.Uint16BufferAttribute,indices,4))
        g.setAttribute("skinWeight",cAttribute(weights,4))
        val spine = make(three.Bone)
        shoulders.position.z=.14
        haunches.position.z=-.20
        spine.add(shoulders,haunches)
        val coat = make(three.SkinnedMesh,g,fur)
        coat.add(spine)
        coat.bind(make(three.Skeleton,arrayOf(spine,shoulders,haunches)))
        coat.castShadow=true
        coat.receiveShadow=true
        coat.frustumCulled=false
        body.add(coat)
    }

    private fun coatPaint(x: Double, y: Double, z: Double): CColor {
        val edge = .09*sin(z*13.0+.5)+.020*sin(z*37.0)+.095*cStep(.06,.24,z)
        val mantle = cStep(edge-.024,edge+.005,y+.044)
        val slope = abs(x)*.63 + .009*sin(z*16)
        val ribbon = .5+.5*cos(56*z - 24*slope + 9*y + .38*sin(y*25+z*19))
        val taper = cStep(-.031,.089,y+.025*sin(31*z))
        val bars = cStep(.70,.90,ribbon)*taper
        return cream.mix(gold.mix(light,.37+.12*sin(z*11)).mix(stripe,.81*bars),mantle)
            .shade(.98+.019*mottled(x,y,z))
    }

    private fun buildHead() {
        val sculpt = cBlend(.025,
            cEllipsoid(0.0,.027,-.010,.106,.095,.103),
            cEllipsoid(0.0,-.020,.044,.092,.075,.075),
            cEllipsoid(-.026,-.029,.086,.039,.032,.039),
            cEllipsoid(.026,-.029,.086,.039,.032,.039),
            cEllipsoid(0.0,-.055,.067,.057,.026,.049),
            cEllipsoid(0.0,-.006,.079,.024,.029,.032))
        cAttach(head, cSculpt(sculpt, CPoint(-.125,-.097,-.129),CPoint(.126,.135,.144),44) { x,y,z ->
            val chin = cStep(.032,.080,z) * (1.0 - cStep(-.026,.003,y))
            val blaze = cStep(.043,.078,z)*(1.0-cStep(.009,.021,abs(x+.003)-.018*(1.0-cStep(-.022,.088,y))))*(1.0-cStep(.043,.085,y))
            val mask = max(chin,blaze)
            val jaw = (1.0 - cStep(-.071,-.039,y)) * cStep(.000,.084,z)
            val forehead = cStep(.034,.078,y) * cStep(.010,.071,z)
            val foreStripe = cStep(.56,.87,.5 + .5 * sin(abs(x) * 159.0 + y * 18.0 + z * 29.5))
            val cheek = cStep(.048,.081,abs(x)) * cStep(-.039,.037,z) *
                cStep(.62,.88,.5 + .5 * sin(y * 123.0 + z * 42.0))
            gold.mix(light,.35).mix(stripe,.70 * foreStripe * forehead + cheek * .76)
                .mix(cream,max(mask * .93, jaw * .74))
                .shade(.97 + .033 * mottled(x,y,z))
        }, fur)

        for (side in listOf(-1, 1)) {
            val direction = side.toDouble()
            val ear = cGroup(head)
            ear.position.set(direction * .069, .087, -.014)
            ears.add(ear)
            val pink = cColor(0xd49677)
            val earDepth = cColor(0x9e6559)
            cAttach(ear,cGrid(30,25, { u,v,_ ->
                val front = max(0.0, cos(u * tau))
                val inner = cStep(.53,.87,front) * cStep(.05,.26,v) * (1.0 - cStep(.78,.96,v))
                gold.mix(shadow,.15 + .43 * cStep(.75,1.0,v)).mix(pink.mix(earDepth,
                    cGaussian((v - .24) / .21) * .54),inner)
            }) { u,v ->
                val a = u * tau
                val taper = max(.012, 1.0 - v).pow(.80)
                val width = .054 * taper * (1.0 + .18 * sin(PI * v))
                val depth = .034 * taper * (1.0 - .38 * cStep(.33,.91,v))
                val recess = .008 * cStep(.73,.97,cos(a)) * sin(PI * v)
                CPoint(direction * (.036 * v + .015 * v * v) + width * sin(a),
                    -.018 + .117 * v - .013 * sin(a) * (1-v) * direction,
                    depth * cos(a) - .029 * v * v - recess)
            },fur)
            val fluff = cColor(0xdfb184)
            for (w in 0..1) {
                val x = direction * (-.017 + w * .011)
                cAttach(ear,cTube(listOf(CPoint(x,.018,.007), CPoint(x+direction*.009,.040,.021),
                    CPoint(x+direction*.012,.043 + w * .004,.001)),7,12,paint={ _,u,_ -> fluff.mix(pink,.18*(1 - u)) }) { u ->
                    val r = .0024 * (1.0 - .99 * cStep(.34,1.0,u))
                    r to r
                }, fur,false)
            }

            // Overlapping locks at the jaw soften the transition from ear to bib.
            for (j in 0..4) {
                val f=j/4.0
                val tuft=listOf(CPoint(direction*(.077-.008*f),.050-.063*f,-.027+.048*f),
                    CPoint(direction*(.092+.002*f),.031-.058*f,-.021+.046*f),
                    CPoint(direction*(.109-.012*f),.008-.057*f,-.026+.042*f),
                    CPoint(direction*(.107-.010*f),-.003-.061*f,-.035+.038*f))
                cAttach(head,cTube(tuft,10,18,CPoint(.0,.0,1.0),{ v,u,_ ->
                    gold.mix(cream,.10+.23*f).mix(light,.21*sin(2*PI*v)*sin(PI*u))
                }) { u ->
                    val w=(.005+.001*f)*(.025+sin(PI*u).pow(.62))
                    w to w*.43
                },fur,false)
            }
            val cx = direction*.055
            val cy = .023
            val eye = cGroup(head)
            val cz = cFront(sculpt,cx,cy,.17,-.013)
            eye.position.set(cx,cy,cz)
            eyelids.add(eye)
            fun cornea(u: Double,v: Double): CPoint {
                val a=2*u-1
                val arch=max(0.0,1.0-a*a).pow(.77)
                val x=.027*a
                val y=(v-.5)*.0325*arch+.004*direction*a
                val z=cFront(sculpt,cx+x,cy+y,.17,-.01)-cz
                return CPoint(x,y,z+.0018+.003*arch*sin(v*PI))
            }
            val amber=cColor(0xc7cc84)
            val teal=cColor(0x749b81)
            val ink=cColor(0x443938)
            cAttach(eye,cGrid(38,19,{ u,v,_ ->
                val a=(2*u-1)+.16
                val b=2*v-1
                val pupil=1.0-cStep(.12,.21,abs(a)/max(.26,1.0-b*b*.73))
                val rim=max(abs(2*u-1),abs(b))
                amber.mix(teal,.29+.47*v).mix(ink,max(pupil,cStep(.83,.99,rim)))
            }) { u,v -> cornea(u,v) },fur,false)
            cDot(eye,cornea(.35,.69)+CPoint(0.0,0.0,.0009),CPoint(.0034,.0028,.0014),0xfff1cf)
            for (upper in listOf(false,true)) {
                cAttach(eye,cTube((0..12).map { cornea(it/12.0,if(upper) 1.0 else 0.0) },7,25) { u ->
                    val r=(if(upper) .0025 else .0013)*(.11+.89*sin(PI*u))
                    r to r
                },matte(0x62433a),false)
            }

            for (j in 0..1) {
                val points=(0..8).map { k ->
                    val t=k/8.0
                    val px=direction*(.066+.031*t)
                    val py=.006-j*.011+.010*t+.002*sin(t*PI)
                    CPoint(px,py,cFront(sculpt,px,py,.17,-.018)+.0011)
                }
                cAttach(head,cTube(points,7,17,paint={ _,_,_ -> stripe }) { u ->
                    val width=.0025*(.04+.96*sin(PI*u))
                    width to width*.52
                },fur,false)
            }
            for (i in 0..3) {
                val y1 = -.040 + i * .007
                val x1 = direction * (.048 - i * .003)
                val z1 = cFront(sculpt,x1,y1,.15,.04)
                cDot(head,CPoint(x1,y1,z1), CPoint(.0018,.0018,.0011),0xae8060)
                cAttach(head,cTube(listOf(
                    CPoint(x1,y1,z1), CPoint(direction * .078,y1+.005 * (i-1.5),z1+.008),
                    CPoint(direction * (.122 + i * .006),y1+.010 * (i-1.5),z1-.006),
                    CPoint(direction * (.156 + i * .005),y1+.018 * (i-1.5),z1-.029)
                ),5,17) { u ->
                    val r = cMix(.00165,.00025,u)
                    r to r
                },matte(if (i%2==0) 0xffe3b6 else 0xcba782),false)
            }
        }

        // Project every muzzle mark back onto the finished field. A fixed Z plane
        // sinks through the fused whisker pads as soon as the head is seen in profile.
        fun muzzle(x: Double,y: Double,lift: Double=.0023) =
            CPoint(x,y,cFront(sculpt,x,y,.17,.03)+lift)
        val nose = cGrid(26,16,{ u,v,_ ->
            cColor(0xbf8478).mix(cColor(0x67423f),.21+.49*(1.0-v)+.15*abs(2*u-1))
        }) { u,v ->
            val x=(2*u-1)*(.002+.018*sin(v*PI*.59))
            muzzle(x,-.039+.021*v,.0026+.0032*sin(u*PI)*sin(v*PI))
        }
        cAttach(head,nose,fur,false)
        for (side in listOf(-1,1)) {
            val mouthLine=listOf(muzzle(.0,-.038),muzzle(.0,-.047),muzzle(side*.012,-.055),
                muzzle(side*.024,-.055),muzzle(side*.034,-.050))
            cAttach(head,cTube(mouthLine,8,22) { u ->
                val r=.0018*(1.0-.84*cStep(.67,1.0,u))
                r to r
            },matte(0x976857),false)
        }
    }

    private class CatLeg(
        val front: Boolean,
        val side: Int,
        val geometry: dynamic,
        val positions: dynamic,
        val colors: dynamic
    )

    private val legSides get() = 14
    private val legRings get() = 30

    private fun buildLegs() {
        for (front in listOf(false,true)) for (side in listOf(-1,1)) {
            val geometry = cGrid(legSides, legRings, { _,_,_ -> gold }) { u,v ->
                CPoint(.03 * cos(u*tau), -.25*v, .03 * sin(u*tau))
            }
            val limb = cAttach(root, geometry, fur)
            limb.frustumCulled = false
            val positions = geometry.getAttribute("position")
            val colors = geometry.getAttribute("color")
            positions.setUsage(three.DynamicDrawUsage)
            colors.setUsage(three.DynamicDrawUsage)
            legs.add(CatLeg(front,side,geometry,positions,colors))
        }
    }

    private fun poseLeg(leg: CatLeg, bodyY: Double, bodyPitch: Double, stride: Double, walk: Double,
                        takeoff: Double, flight: Double, inAir: Double, settle: Double) {
        val sign = leg.side.toDouble()
        val stridePhase = stride + (if (leg.front) .30 else 0.0) + (if (leg.side < 0) .50 else 0.0)
        val cycle = stridePhase - floor(stridePhase)
        val stance = .63
        val swing = cStep(stance,1.0,cycle)
        val arc = sin(PI * swing)
        val gaitZ = (if (cycle < stance) cMix(.195,-.195,cycle/stance) else cMix(-.195,.195,swing)) * walk
        val gaitY = .081 * arc * walk
        val front = leg.front
        val restZ = if (front) .177 else -.237
        val reaching = cStep(.22,.80,flight)
        val retract = sin(PI * flight)
        val offsetZ = if (front) cMix(-.075,.114,reaching) * inAir - retract * .021
            else (-.158 + .182 * cStep(.30,.89,flight)) * inAir
        val offsetY = if (front) retract * .105 else retract * .072
        val footY = .020 + gaitY + offsetY * inAir
        val footZ = restZ + gaitZ + offsetZ + (if (front) .037 else .128) * settle + (if (front) -.034 else .045) * takeoff
        val footX = sign * ((if (front) .067 else .085) + .014 * settle)
        val foot = CPoint(footX,footY,footZ)
        val jointX = sign * (if (front) .062 else .063)
        val jointY = if (front) .019 else .012
        val jointZ = if (front) .151 else -.238
        val joint = CPoint(jointX,bodyY+jointY*cos(bodyPitch)-jointZ*sin(bodyPitch),
            jointY*sin(bodyPitch)+jointZ*cos(bodyPitch))
        val ankle = foot + CPoint(0.0,.021,-.006)

        // Two-bone IK places the bend in the sagittal plane while the planted paw stays fixed.
        val direction = ankle - joint
        val distance = max(.001,direction.length())
        val axis = direction * (1.0 / distance)
        val upper = if (front) .134 else .121
        val lower = if (front) .124 else .127
        val lengthScale = max(1.0,distance / (upper + lower - .004))
        val thigh = upper * lengthScale
        val calf = lower * lengthScale
        val d = (thigh * thigh - calf * calf + distance * distance) / (2.0 * distance)
        val perpendicular = CPoint(0.0,axis.z,-axis.y) * (if (front) -1.0 else 1.0)
        val bend = sqrt(max(.0001,thigh * thigh - d * d))
        val knee = joint + axis * d + perpendicular * (bend * (1.0 - settle * .29))
        val toe = foot + CPoint(sign * (.004 + .004 * settle),-.008 + .012 * inAir,.047)
        val pads = foot + CPoint(sign * .003,-.002,.020)
        val shoulder = joint + CPoint(-sign * .015,.057,if (front) -.018 else .008)
        val points = listOf(shoulder,joint,knee,ankle,pads,toe)
        val widths = if (front) listOf(.002,.047,.032,.021,.028,.001) else listOf(.002,.060,.039,.021,.030,.001)
        val depths = if (front) listOf(.001,.039,.027,.018,.029,.001) else listOf(.001,.051,.036,.019,.031,.001)

        var index = 0
        for (j in 0..legRings) {
            val u = j / legRings.toDouble()
            val p = cSpline(points,u)
            val tangent = (cSpline(points,min(u+.012,1.0))-cSpline(points,max(u-.012,0.0))).unit()
            val across = tangent.cross(CPoint(1.0,0.0,0.0)).unit()
            val normal = across.cross(tangent).unit()
            val at = u * (points.size - 1)
            val ring = floor(at).toInt().coerceAtMost(points.size-2)
            val ease = cStep(0.0,1.0,at-ring)
            val sagittal = cMix(widths[ring],widths[ring+1],ease)
            val lateral = cMix(depths[ring],depths[ring+1],ease)
            val lowerLeg = cStep(.31,.66,u)
            val padsWeight = cStep(.63,.90,u)
            for (k in 0..legSides) {
                val angle = k * tau / legSides
                val q = p + across * (sagittal * cos(angle)) + normal * (lateral * sin(angle))
                val inversionY = (q.y-bodyY)*cos(bodyPitch) + q.z*sin(bodyPitch)
                val inversionZ = -(q.y-bodyY)*sin(bodyPitch) + q.z*cos(bodyPitch)
                val base = coatPaint(q.x,inversionY,inversionZ)
                val tabby = cStep(.66,.91,.5+.5*sin(u*34 + 1.2*cos(angle) + sign*.07))
                val sock = gold.mix(light,.20).mix(stripe,.33*tabby).mix(cream,.67*padsWeight)
                val pigment = base.mix(sock,lowerLeg)
                leg.positions.setXYZ(index,q.x,max(.0015,q.y),q.z)
                leg.colors.setXYZ(index,pigment.r,pigment.g,pigment.b)
                index++
            }
        }
        leg.positions.needsUpdate = true
        leg.colors.needsUpdate = true
        leg.geometry.computeVertexNormals()
    }

    private fun tailPoint(v: Double,u: Double,time: Double,settle: Double,jump: Double): CPoint {
        fun center(s: Double): CPoint {
            val rest = CPoint(.080*sin(s*PI*.88) + .064*s*s*sin(3.4*time - s*3.2),
                .028 + .223*sin(s*2.23) + s*s*.036*sin(3.7*time-s*2.2) - .098*s*jump,
                -.295 - .350*s + .074*s*s)
            val z = -.276 - .211*sin(PI*s) + .455*s*s
            val floor = .039 + .070*(1.0-s).pow(4.0) + .023*cStep(.80,1.0,s)
            val curled = CPoint(.224*sin(s*2.38) + .012*s*s*sin(2.9*time),
                (floor-.189-sin(.43)*.77*z)/(.919*cos(.43)),z)
            return rest * (1.0-settle) + curled*settle
        }
        return cSweepPoint(u,v,::center,{ s ->
            val r = cMix(.035,.012,s) * (1.0 - .98*cStep(.90,1.0,s))
            r to (r * .94)
        },CPoint(0.0,1.0,0.0))
    }

    fun sample(t: Double) {
        val run = ((t-.83)/(2.075-.83)).coerceIn(0.0,1.0)
        val easedRun = if (run < .14) run*run/.28 else if (run > .87) .93 + .07*cStep(.87,1.0,run) else .07+(run-.14)*(.86/.73)
        val walk = cStep(.81,1.08,t) * (1.0-cStep(1.98,2.14,t))
        val crouch = cStep(2.03,2.25,t) * (1.0-cStep(2.25,2.35,t))
        val air = ((t-2.31)/.63).coerceIn(0.0,1.0)
        val inAir = cStep(0.0,.16,air) * (1.0-cStep(.83,1.0,air))
        val airborne = .66 * air + .475 * 4.0 * air * (1.0-air)
        val arrival = cStep(2.940,3.12,t)
        val compression = cStep(2.857,2.955,t) * (1.0-cStep(2.965,3.18,t))
        val settle = cStep(3.68,4.57,t)
        val approachX = cMix(4.27,1.42,easedRun)
        val approachZ = cMix(1.49,.63,easedRun)
        val x = cMix(approachX,.65,air)-.286*arrival
        val y = airborne
        val z = cMix(approachZ,-.096,air)-.024*arrival
        root.position.set(x,y,z)
        root.rotation.y = -1.91 - .35 * cStep(2.05,2.35,t) + 1.26 * cStep(2.37,2.87,t) + .11 * settle

        val stride = easedRun*4.50
        val bob = .013 * sin(stride*tau*2.0) * walk
        val height = .252 + bob - .091*crouch + .024*sin(PI*air) - .064*compression - .063*settle
        val pitch = -.35 * sin(air*tau) - .10 * crouch + .16*compression - .43*settle
        body.position.set(.006*sin(stride*tau)*walk,height,0.0)
        body.rotation.set(pitch, .023*sin(stride*tau)*walk, .037*cos(stride*tau)*walk + .045*settle)
        body.scale.set(1.0 + .046*settle,1.0 + .024*sin(t*3.8) - .081*settle,1.0 + .125*sin(PI*air) - .23*settle)
        shoulders.rotation.x = -.055*settle
        haunches.rotation.x = .12*settle
        head.position.set(0.0,.111-.030*crouch+.019*settle,.205-.018*settle)
        head.rotation.set(-pitch*.55-.034*walk+.31*settle+.039*sin(stride*tau)*walk,
            .075 + .21*sin(PI*air) + .06*cStep(3.32,4.66,t) - .23*cGaussian((t-3.27)/.27),
            .029*sin(t*2.7) - .061*settle)
        val blink = max(cGaussian((t-3.113)/.067),cGaussian((t-4.49)/.093)*.78)
        for (eye in eyelids) eye.scale.y = max(.075,1.0-.94*blink-.035*settle)
        for (i in ears.indices) {
            val sign = i*2-1.0
            ears[i].rotation.x = -.08 + .043*sin(t*5.3+i) + .20*inAir
            ears[i].rotation.z = sign*(.05 + .087*settle + .21*cGaussian((t-3.49-i*.085)/.080))
        }
        for (leg in legs) poseLeg(leg,height,pitch,stride,walk,crouch,air,inAir,settle)

        var vertex = 0
        for (j in 0..38) for (i in 0..11) {
            val p = tailPoint(i/11.0,j/38.0,t,settle,inAir)
            tailPositions.setXYZ(vertex++,p.x,p.y,p.z)
        }
        tailPositions.needsUpdate = true
        tailGeometry.computeVertexNormals()
    }
}

class Characters(scene: dynamic) {
    private val boy = SeatedBoy(scene)
    private val cat = Tabby(scene)

    fun sample(t: Double) {
        boy.sample(t)
        cat.sample(t)
    }
}
