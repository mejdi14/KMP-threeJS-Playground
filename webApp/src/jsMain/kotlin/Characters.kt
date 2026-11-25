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

private fun cMaterial(): dynamic = make(three.MeshStandardMaterial, opts(
    "vertexColors" to true, "roughness" to .93, "side" to three.DoubleSide
))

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
    private val mouth: dynamic
    private val sleeveHems = mutableListOf<dynamic>()
    private val fabric = cMaterial()
    private val skin = cColor(0xe4a581)
    private val warmSkin = cColor(0xdf8e79)
    private val lightSkin = cColor(0xf6be9c)

    init {
        root.position.set(-.48, .674, -.102)
        root.rotation.y = .23
        head.position.set(0.0, .438, .017)
        buildOutfit()
        mouth = buildFace()
        buildHair()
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
            cEllipsoid(0.0, .051, -.001, .051, .078, .049),
            cEllipsoid(0.0, .159, .127, .020, .043, .028),
            cEllipsoid(-.003, .141, .151, .027, .019, .022),
            cEllipsoid(.085, .133, .078, .059, .056, .058),
            cEllipsoid(-.084, .132, .076, .061, .052, .060),
            cEllipsoid(.152, .145, -.006, .026, .042, .025),
            cEllipsoid(-.151, .147, -.006, .027, .043, .026)
        )
        var skull = face
        for (side in listOf(-1, 1)) {
            skull = cCut(skull, cEllipsoid(side * .065, .179, .133, .047, .021, .036), .008)
            skull = cCut(skull, cEllipsoid(side * .175, .146, .008, .010, .022, .016), .009)
        }
        cAttach(head, cSculpt(skull, CPoint(-.200, -.039, -.136), CPoint(.20, .370, .194), 56, ::skinPaint), fabric)

        for (side in listOf(-1, 1)) {
            eyes.add(buildEye(head, side * .064, .179, side, face))
            val browBase = cColor(0x422b25)
            val brow = cTube(listOf(-1.0, -.6, -.04, .53, 1.0).map { a ->
                val x = side * (.063 + a * .037)
                val y = .228 + .007 * (1 - a * a) - .004 * a
                CPoint(x, y, cFront(face, x, y, .23, .02) + .0026)
            }, 8, 18, paint = { _, u, _ -> browBase.shade(.84 + .23 * sin(PI * u)) }) { u ->
                val w = .002 + .004 * sin(PI * u).pow(.65)
                w to (.56 * w)
            }
            cAttach(head, brow, fabric, false)
            for (i in 0..3) {
                val x = side * (.078 + i * .0111)
                val y = .149 - .0058 * (i % 2) + i * .0005
                val z = cFront(face, x, y, .22, .04)
                cDot(head, CPoint(x, y, z), CPoint(.00125 + .00035 * (i % 2), .00108, .00105), 0xbb795d)
            }
        }

        fun lips(smile: Double, lower: Boolean, u: Double, v: Double): CPoint {
            val a = 2.0 * u - 1.0
            val x = a * (.033 + .008 * smile)
            val height = if (lower) .0040 else .0017
            val y = .090 + smile * (.014 * a * a - .001) + .0014 * a * a + if (lower) -.0060 else .0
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
        return arrayOf(mouthPart(false, 0x86493c), mouthPart(true, 0xeb9b83))
    }

    private class BoyEye(val lids: dynamic, val iris: dynamic, val x: Double)

    private fun buildEye(parent: dynamic, cx: Double, cy: Double, side: Int, face: CField): BoyEye {
        val z = cFront(face, cx, cy, .24, .02)
        val lidGroup = cGroup(parent)
        lidGroup.position.set(cx, cy, z)
        val cream = cColor(0xf4e4cf)
        val ink = cColor(0x422821)
        fun eyelid(u: Double, top: Boolean): CPoint {
            val a = 2 * u - 1.0
            val x = .039 * a
            val arc = max(0.0, 1.0 - a * a).pow(.77)
            val y = (if (top) .0169 else -.012) * arc - .004 * a * side
            val front = cFront(face, cx + x, cy + y, .23, .04)
            return CPoint(x, y, front - z + .003)
        }
        val white = cGrid(28, 12, { u, v, _ ->
            cream.shade(.80 + .20 * sin(PI * u) * (.65 + .35 * v))
        }) { u, v ->
            val a = eyelid(u, false)
            val b = eyelid(u, true)
            val k = sin(PI * u) * sin(PI * v)
            a * (1.0 - v) + b * v + CPoint(0.0, 0.0, .0062 * k)
        }
        cAttach(lidGroup, white, fabric, false)

        val iris = cGroup(lidGroup)
        val hazel = cColor(0x725036)
        val amber = cColor(0x9b6d3e)
        val pupil = cColor(0x231818)
        val irisMesh = cGrid(36, 12, { u, v, _ ->
            val ray = .5 + .29 * sin(u * 2 * PI * 19) + .14 * sin(u * 2 * PI * 11)
            pupil.mix(hazel.mix(amber, ray * .76), cStep(.55, .68, v) * (1.0 - .76 * cStep(.81, 1.0, v)))
        }) { u, v ->
            val a = u * 2 * PI
            CPoint(.0161 * v * cos(a), .0150 * v * sin(a), .0128 - .0038 * v * v)
        }
        cAttach(iris, irisMesh, fabric, false)
        cDot(iris, CPoint(-.0045, .0060, .0133), CPoint(.0028, .0024, .0011), 0xfff3db)
        cDot(iris, CPoint(.0051, -.005, .013), CPoint(.00115, .0012, .0008), 0xe0b893)

        for (upper in listOf(true, false)) {
            val rim = cTube((0..10).map { eyelid(it / 10.0, upper) }, 8, 25,
                paint = { _, u, _ -> if (upper) ink.mix(warmSkin, .30 + .10 * u) else warmSkin.mix(skin, .42) }) { u ->
                val radius = (if (upper) .0032 else .0020) * (.30 + .70 * sin(PI * u))
                radius to radius
            }
            cAttach(lidGroup, rim, fabric, false)
        }
        return BoyEye(lidGroup, iris, cx)
    }

    private fun buildHair() {
        val dense = cColor(0x322621)
        val shade = cColor(0x654433)
        val rim = cColor(0x956545)
        val cap = cGrid(72, 27, { u, v, p ->
            val striation = sin(u * 2 * PI * 44 + v * 5.0) * sin(v * 9.0 + u * 2 * PI * 5)
            dense.mix(shade, .21 + .19 * cStep(.23, .35, p.y) + .07 * striation)
        }) { u, v ->
            val a = u * PI * 2
            val fringe = max(0.0, cos(a))
            val end = cMix(2.05, 1.33, fringe.pow(1.2)) +
                fringe * (.09 * sin(5 * a + 1.0) + .075 * cos(11 * a)) + .035 * sin(17 * a)
            val angle = max(.0001, v * end)
            val wave = 1.0 + .019 * sin(9 * a + 4.5 * v) + .018 * sin(13 * a - 3.1 * v)
            CPoint(.165 * sin(a) * sin(angle) * wave - .012 * (1 - v),
                .200 + .161 * cos(angle) * wave,
                -.003 + .146 * cos(a) * sin(angle) * wave)
        }
        cAttach(hair, cap, fabric)

        // Swept locks share a part but vary in length, twist, and cross-section.
        for (i in 0..27) {
            val phase = .73 * i + .47
            val q = i / 27.0
            val a = cMix(-3.0, 3.0, q)
            val front = max(0.0, cos(a))
            val curl = .026 * sin(phase)
            val p = listOf(
                CPoint(-.042 + .012 * sin(phase), .336 - .006 * q, -.046),
                CPoint(.061 * sin(a - .85) - .012, .366 + .011 * cos(phase), .005 + .075 * cos(a - .5)),
                CPoint(.123 * sin(a - .34), .324 + .027 * sin(a + 1.1), .121 * cos(a) + .012),
                CPoint(.150 * sin(a), .175 + .091 * front + .016 * sin(phase), .143 * cos(a)),
                CPoint(.150 * sin(a + .09) + curl, .141 + (.078 + .024 * sin(2.4 * a)) * front + .014 * cos(phase), .135 * cos(a) + .012)
            )
            val geometry = cTube(p, 13, 28, CPoint(0.0, 1.0, .72), paint = { v, u, _ ->
                val filament = sin(v * 2 * PI * 4.0 + u * 8.5 + phase) * .042
                val reflection = cGaussian((u - (.45 + .06 * sin(phase))) / .22) * cStep(-.3, .65, sin(v * 2 * PI))
                dense.mix(shade, .16 + .22 * sin(phase).pow(2.0) + .23 * reflection + filament).mix(rim, .11 * reflection)
            }) { u ->
                val tip = 1.0 - cStep(.57, 1.0, u) * .98
                val width = (.016 + .013 * sin(phase).pow(2.0)) * (.12 + .88 * sin(PI * u * .88).pow(.6)) * tip
                width to (width * (.51 + .17 * cos(phase)))
            }
            cAttach(hair, geometry, fabric, i % 3 == 0)
        }
        for (i in 0..3) {
            val j = i.toDouble()
            val tuft = cTube(listOf(
                CPoint(-.097 + .029 * j, .331, -.054 + .018 * j),
                CPoint(-.113 + .031 * j, .363 + .009 * j, -.049 + .019 * j),
                CPoint(-.124 + .032 * j, .371 + .005 * j, -.067 + .023 * j),
                CPoint(-.151 + .036 * j, .358 + .014 * j, -.071 + .023 * j)
            ), 8, 19, paint = { _, u, _ -> dense.mix(shade, .22 + .19 * sin(PI * u)) }) { u ->
                val r = .0092 * (.075 + .925 * sin(PI * u).pow(.7))
                r to (r * .64)
            }
            cAttach(hair, tuft, fabric)
        }
    }

    private fun buildOutfit() {
        val ivory = cColor(0xf0ded0)
        val linen = cColor(0xbba994)
        val white = cColor(0xffeed1)
        val teal = cColor(0x3f635b)
        val tealLight = cColor(0x6b8271)
        val shoe = cColor(0x725343)
        val rubber = cColor(0xada287)
        val slateThread = cColor(0x8c9a8d)

        val shirtProfiles = listOf(
            CPoint(.001, .036, .001), CPoint(.175, .046, .108), CPoint(.181, .085, .115),
            CPoint(.158, .193, .105), CPoint(.165, .286, .102), CPoint(.184, .351, .093),
            CPoint(.143, .391, .075), CPoint(.050, .421, .049), CPoint(.047, .426, .046)
        )
        cAttach(torso, cGrid(64, 44, { u, v, p ->
            val fold = .5 + .5 * sin(u * 12 * PI + 3.4 * v + sin(v * 11.0))
            val waist = cGaussian((p.y - .09) / .05)
            white.mix(ivory, .47 + .32 * fold).mix(linen, .13 * fold + .27 * waist)
                .shade(.97 + .024 * sin(p.y * 194 + p.x * 174) * sin(p.y * 247 - p.z * 201))
        }) { u, v ->
            val p = cSpline(shirtProfiles, v)
            val a = 2.0 * PI * u
            val lower = cGaussian((p.y - .090) / .076)
            val fold = lower * (.011 * sin(a * 6 + p.y * 46) + .005 * sin(a * 11 - p.y * 34)) +
                .004 * sin(a * 4 + p.y * 17)
            CPoint((p.x + fold) * sin(a), p.y + .006 * lower * sin(a * 3), (p.z + fold) * cos(a) + .007)
        }, fabric)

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
        val pocketMaterial = matte(0xe4d5b2)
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
                        .mix(slateThread, .47 * thread)
                }) { u ->
                val scallop = .0025 * sin(u * 19.0)
                val flare = cMix(.21, 1.0, cStep(0.0, .36, u))
                (cMix(.075, .058, u) + scallop) * flare to (cMix(.073, .057, u) + scallop) * flare
            }
            cAttach(sleevePivot, sleeve, fabric)
            val seam = cGrid(32, 3, { _, _, _ -> cColor(0xd0c0a0) }) { v, u ->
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
            cAttach(torso, arm, fabric)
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
                cAttach(torso, finger, fabric)
            }
            cAttach(torso, cTube(listOf(CPoint(mirror * .143, .105, .325),
                CPoint(mirror * .111, .093, .339), CPoint(mirror * .096, .070, .354)
            ), 12, 14) { u -> cMix(.011, .004, u) to cMix(.011, .004, u) }, matte(0xe9b28f))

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
                ivory.mix(linen, .17 + .16 * sin(v * 2 * PI * 25).pow(2.0) + .10 * cStep(.10, .16, u))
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
                shoe.mix(rubber, max(1.0 - cStep(-.464, -.455, y), .30 * cStep(.490, .566, z)))
            }, fabric)
            for (lace in 0..3) {
                val z = .427 + lace * .017
                val y = -.389 - lace * .0062
                cAttach(root, cTube(listOf(CPoint(ankleX-.024,y,z),
                    CPoint(ankleX+ .004,y + .006,z+.008), CPoint(ankleX+.028,y-.002,z+.015)
                ), 5, 9) { .0022 to .0021 }, matte(0xdbccae), false)
            }
        }
    }

    private fun buildBag(scene: dynamic) {
        val bag = cGroup(scene)
        bag.position.set(-1.035, .754, -.160)
        bag.rotation.set(-.20, .30, .14)
        val canvas = cColor(0x8e8551)
        val ochre = cColor(0xafa16a)
        val flap = cColor(0x7c754e)
        val leather = cColor(0x79553e)
        val bagField = cBlend(.03,
            cEllipsoid(0.0, -.003, 0.0, .173, .088, .090),
            cEllipsoid(0.0, .040, -.016, .161, .077, .078))
        cAttach(bag, cSculpt(bagField, CPoint(-.189,-.103,-.119), CPoint(.19,.131,.102), 40) { x,y,z ->
            val weave = sin(x * 298 + z * 200) * sin(y * 212 - x * 121)
            canvas.mix(ochre,.30 + .18 * cStep(0.0,.09,y) + .10 * weave).mix(leather,.14 * (1.0-cStep(-.08,.0,y)))
        }, fabric)
        cAttach(bag, cGrid(32, 24, { u, v, _ ->
            flap.mix(ochre,.29 + .08 * sin(u * 41 + v * 19) - .12 * cStep(.94, 1.0, v))
        }) { u,v ->
            val a = u * 2.0 - 1.0
            val x = a * cMix(.131,.144,sin(PI * v))
            val y = .099 - .142 * v + .023 * a * a * cStep(.36, 1.0, v)
            val z = cFront(bagField, x, y, .13, -.015) + .006 + .004 * cos(v * PI)
            CPoint(x,y,z)
        }, fabric)
        for (side in listOf(-1, 1)) {
            val x = side * .079
            cAttach(bag,cTube(listOf(CPoint(x,.085,.050),CPoint(x,.043,.094),CPoint(x,-.023,.092),
                CPoint(x,-.053,.071)), 12, 20) { .011 to .0045 }, matte(0x71513d))
            cDot(bag,CPoint(x,-.005,.097), CPoint(.0115,.0107,.0031), 0xb49b66)
            cDot(bag,CPoint(x,-.006,.100), CPoint(.0032,.0040,.0013), 0x6f5339)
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
        head.rotation.y = .044 + .79 * turn + .019 * sin(t * 2.3)
        head.rotation.x = .018 + .35 * turn - .060 * smile + .012 * sin(t * 2.7)
        head.rotation.z = -.027 - .070 * turn - .010 * breath
        hair.rotation.x = .0073 * breeze
        hair.rotation.z = .0108 * breeze
        for (i in sleeveHems.indices) sleeveHems[i].rotation.z = breeze * (i * 2 - 1) * .020
        val blink = cGaussian((t - .73) / .061) + cGaussian((t - 2.55) / .057) + cGaussian((t - 4.67) / .069)
        for (eye in eyes) {
            eye.lids.scale.y = max(.055, 1.0 - .95 * blink - smile * .14)
            eye.iris.position.x = .0025 + .0101 * eyesFirst - .0071 * turn + eye.x * .016 * eyesFirst
            eye.iris.position.y = -.0018 - .0046 * eyesFirst + .0042 * turn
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
    private val tailPositions: dynamic
    private val tailGeometry: dynamic
    private val gold = cColor(0xcf8244)
    private val light = cColor(0xe7ab64)
    private val cream = cColor(0xf4d6a5)
    private val stripe = cColor(0x9d5533)
    private val shadow = cColor(0x825438)
    private val tau = PI * 2.0

    init {
        buildBody()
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
        val bodyField = cBlend(.044,
            cEllipsoid(0.0, -.010, -.052, .113, .122, .263),
            cEllipsoid(-.004, -.006, -.239, .121, .112, .138),
            cEllipsoid(.003, .016, .142, .100, .124, .141),
            cEllipsoid(0.0, .050, .228, .082, .085, .080),
            cEllipsoid(0.0, -.061, .151, .078, .071, .090))
        cAttach(body, cSculpt(bodyField, CPoint(-.153,-.164,-.405), CPoint(.153,.172,.329), 57, ::coatPaint), fur)
    }

    private fun coatPaint(x: Double, y: Double, z: Double): CColor {
        val band = .5 + .5 * sin(z * 65 + 3.55 * y + 8.4 * abs(x) + .53 * sin(y * 29 - z * 21) + .29 * sin(z * 33))
        val tiger = cStep(.64, .90, band) * cStep(-.084, .082, y)
        val belly = (1.0 - cStep(-.117, -.016, y)) * .84 + .19 * cStep(.149, .288, z) * (1.0 - cStep(.02,.09,y))
        return gold.mix(light, .18 + .14 * cStep(-.15,.14,y)).mix(stripe, tiger * .72)
            .mix(cream, belly).shade(.97 + .035 * mottled(x,y,z))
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
            val mask = cStep(.049,.103,z) * (1.0 - cStep(-.027,.016,y))
            val jaw = (1.0 - cStep(-.071,-.039,y)) * cStep(.000,.084,z)
            val forehead = cStep(.034,.078,y) * cStep(.010,.071,z)
            val foreStripe = cStep(.56,.87,.5 + .5 * sin(abs(x) * 159.0 + y * 18.0 + z * 29.5))
            val cheek = cStep(.057,.091,abs(x)) * cStep(.007,.061,z) *
                cStep(.62,.88,.5 + .5 * sin(y * 123.0 + z * 42.0))
            gold.mix(light,.35).mix(stripe,.70 * foreStripe * forehead + cheek * .55)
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
            for (w in 0..2) {
                val x = direction * (-.017 + w * .011)
                cAttach(ear,cTube(listOf(CPoint(x,.020,.018), CPoint(x+direction*.009,.040,.021),
                    CPoint(x+direction*.012,.058 + w * .005,.018)),7,12,paint={ _,u,_ -> fluff.mix(pink,.18*(1 - u)) }) { u ->
                    val r = .0024 * (1.0 - .99 * cStep(.34,1.0,u))
                    r to r
                }, fur,false)
            }

            val x = direction * .057
            val y = .023
            val z = cFront(sculpt,x,y,.16,-.03)
            val eye = cGroup(head)
            eye.position.set(x,y,z)
            eye.rotation.y = direction * .47
            eye.rotation.z = direction * .17
            eyelids.add(eye)
            val amber = cColor(0xc3af66)
            val leaf = cColor(0x8d9456)
            val pupil = cColor(0x30231c)
            cAttach(eye, cGrid(28,14,{ u,v,_ ->
                val a = u * 2.0 - 1.0
                val b = v * 2.0 - 1.0
                val edge = max(abs(a),abs(b))
                val radial = atan2(b,a * 1.8)
                val grain = .28 + .20 * cos(radial * 13) + .16 * sin(radial * 27)
                val slit = 1.0-cStep(.12,.23,abs(a) / max(.18, 1 - .77 * b * b))
                amber.mix(leaf,grain + abs(b)*.24).mix(pupil,max(slit * .95, cStep(.80,1.0,edge)*.94))
            }) { u,v ->
                val a = u * 2.0 - 1.0
                val arch = max(0.0,1.0-a*a).pow(.78)
                CPoint(a*.021, (v*2-1)*.0120*arch, .0037 + .0056 * arch * sin(v * PI))
            },fur,false)
            cDot(eye, CPoint(-.005,.0044,.0098), CPoint(.0029,.0026,.0015),0xffefc9)
            for (upper in listOf(-1,1)) {
                cAttach(eye,cTube((0..11).map {
                    val a = it / 11.0 * 2.0 - 1.0
                    CPoint(a * .021,upper * .0121 * max(0.0,1.0-a*a).pow(.78), .004 + .0008 * (1-a*a))
                },7,26) { u ->
                    val r = .0016 + .0008 * sin(PI * u)
                    r to r
                }, matte(0x6a452c),false)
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
                    val r = cMix(.00115,.00017,u)
                    r to r
                },matte(if (i%2==0) 0xffe3b6 else 0xcba782),false)
            }
        }

        val nose = cGrid(16,10, { u,v,_ -> cColor(0xad6b5e).mix(cColor(0x664137), .27 * (1-v) + .25 * abs(u-.5)) }) { u,v ->
            val x = (u * 2.0 - 1.0) * .016 * (.17 + .83 * sin(v * PI * .62))
            CPoint(x,-.036 + .021 * v, .120 + .007 * sin(PI * v) + .0038 * sin(u * PI))
        }
        cAttach(head,nose,fur,false)
        for (side in listOf(-1,1)) {
            cAttach(head,cTube(listOf(CPoint(0.0,-.034,.125),
                CPoint(0.0,-.048,.121), CPoint(side * .014,-.055,.117),
                CPoint(side * .030,-.051,.115)
            ),6,14) { u ->
                val r = .0014 * (1.0 - .86 * cStep(.64,1.0,u))
                r to r
            },matte(0x8e5745),false)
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
        val footZ = restZ + gaitZ + offsetZ + (if (front) .078 else .050) * settle + (if (front) -.034 else .045) * takeoff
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
            val curled = CPoint(.251*sin(s*1.70) + .025*s*s*sin(2.9*time),
                -.015 - .049*sin(PI*s) + .072*s*s,
                -.300 - .155*s + .448*s*s)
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
        val x = cMix(approachX,.709,air)-.126*arrival
        val y = airborne
        val z = cMix(approachZ,-.096,air)-.024*arrival
        root.position.set(x,y,z)
        root.rotation.y = -1.91 - .35 * cStep(2.05,2.35,t) + 1.26 * cStep(2.37,2.87,t) + .11 * settle

        val stride = easedRun*4.50
        val bob = .013 * sin(stride*tau*2.0) * walk
        val height = .251 + bob - .091*crouch + .024*sin(PI*air) - .064*compression - .114*settle
        val pitch = -.35 * sin(air*tau) - .10 * crouch + .16*compression - .04*settle
        body.position.set(.006*sin(stride*tau)*walk,height,0.0)
        body.rotation.set(pitch, .023*sin(stride*tau)*walk, .037*cos(stride*tau)*walk + .045*settle)
        body.scale.set(1.0 + .046*settle,1.0 + .024*sin(t*3.8) - .081*settle,1.0 + .153*sin(PI*air) - .05*settle)
        head.position.set(0.0,.087-.030*crouch+.019*settle,.233-.005*settle)
        head.rotation.set(-pitch*.55-.034*walk+.100*settle+.039*sin(stride*tau)*walk,
            .075 + .21*sin(PI*air) + .46*cStep(3.32,4.66,t) - .23*cGaussian((t-3.27)/.27),
            .029*sin(t*2.7) - .061*settle)
        val blink = max(cGaussian((t-3.113)/.067),cGaussian((t-4.62)/.151)*.78)
        for (eye in eyelids) eye.scale.y = max(.075,1.0-.94*blink-.17*settle)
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
