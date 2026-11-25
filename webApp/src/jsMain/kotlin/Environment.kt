import kotlin.math.*
import kotlinx.browser.document
import org.khronos.webgl.Float32Array

internal class LandRandom(seed: Int) {
    private var state = seed

    fun next(): Double {
        state = state * 1664525 + 1013904223
        return (state ushr 8) / 16777216.0
    }

    fun range(low: Double, high: Double) = low + (high - low) * next()
    fun index(size: Int) = (next() * size).toInt()
}

internal data class LandPoint(val x: Double, val y: Double, val z: Double) {
    operator fun plus(other: LandPoint) = LandPoint(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: LandPoint) = LandPoint(x - other.x, y - other.y, z - other.z)
    operator fun times(scale: Double) = LandPoint(x * scale, y * scale, z * scale)
    fun dot(other: LandPoint) = x * other.x + y * other.y + z * other.z
    fun cross(other: LandPoint) = LandPoint(y * other.z - z * other.y, z * other.x - x * other.z, x * other.y - y * other.x)
    fun unit(): LandPoint = this * (1.0 / sqrt(dot(this)).coerceAtLeast(1e-8))
    fun threeVector(): dynamic = vec(x, y, z)
}

internal data class LandColor(val r: Double, val g: Double, val b: Double) {
    operator fun times(scale: Double) = LandColor(r * scale, g * scale, b * scale)
    fun mix(other: LandColor, f: Double) =
        LandColor(r + (other.r - r) * f, g + (other.g - g) * f, b + (other.b - b) * f)
}

internal fun landColor(hex: Int): LandColor {
    val color = make(three.Color, hex)
    return LandColor(color.r as Double, color.g as Double, color.b as Double)
}

internal class LandMesh {
    private val positions = mutableListOf<Double>()
    private val colors = mutableListOf<Double>()
    private val flexibility = mutableListOf<Double>()
    private val indices = mutableListOf<Int>()

    fun point(p: LandPoint, c: LandColor, bend: Double = 0.0): Int {
        val index = positions.size / 3
        positions.add(p.x)
        positions.add(p.y)
        positions.add(p.z)
        colors.add(c.r)
        colors.add(c.g)
        colors.add(c.b)
        flexibility.add(bend)
        return index
    }

    fun triangle(a: Int, b: Int, c: Int) {
        indices.add(a)
        indices.add(b)
        indices.add(c)
    }

    fun quad(a: Int, b: Int, c: Int, d: Int) {
        triangle(a, b, d)
        triangle(b, c, d)
    }

    fun geometry(): dynamic {
        fun floatData(values: List<Double>): dynamic {
            val data = Float32Array(values.size)
            for (i in values.indices) data.asDynamic()[i] = values[i]
            return data
        }

        val geometry = make(three.BufferGeometry)
        geometry.setIndex(indices.toTypedArray())
        geometry.setAttribute("position", make(three.BufferAttribute, floatData(positions), 3))
        geometry.setAttribute("color", make(three.BufferAttribute, floatData(colors), 3))
        geometry.setAttribute("aBend", make(three.BufferAttribute, floatData(flexibility), 1))
        geometry.computeVertexNormals()
        return geometry
    }
}

internal fun landStep(low: Double, high: Double, value: Double): Double {
    val t = ((value - low) / (high - low)).coerceIn(0.0, 1.0)
    return t * t * (3.0 - 2.0 * t)
}

internal fun landNoise(x: Double, z: Double): Double {
    fun value(i: Double, j: Double): Double {
        val product = sin(i * 127.1 + j * 311.7) * 43758.5453
        return product - floor(product)
    }

    val i = floor(x)
    val j = floor(z)
    val s = landStep(0.0, 1.0, x - i)
    val t = landStep(0.0, 1.0, z - j)
    val low = value(i, j) + (value(i + 1.0, j) - value(i, j)) * s
    val high = value(i, j + 1.0) + (value(i + 1.0, j + 1.0) - value(i, j + 1.0)) * s
    return low + (high - low) * t
}

internal fun roadCenter(x: Double): Double = 2.89 + 0.60 * sin(x * 0.18 + 0.3) + x * 0.037
internal fun roadEdge(x: Double): Double = roadCenter(x) - 1.30

private val hillGroups = arrayOf(
    doubleArrayOf(-11.0, -11.0, 7.0, 8.6, 2.15),
    doubleArrayOf(4.0, -17.0, 13.0, 5.5, 2.68),
    doubleArrayOf(-25.0, -14.0, 12.0, 7.5, 2.4),
    doubleArrayOf(-18.0, -28.0, 19.0, 6.9, 4.3),
    doubleArrayOf(3.0, -32.0, 10.0, 6.0, 4.75),
    doubleArrayOf(-40.0, -31.0, 16.0, 8.0, 4.45),
    doubleArrayOf(9.0, -49.0, 20.0, 12.0, 8.8),
    doubleArrayOf(-27.0, -53.0, 16.0, 11.0, 10.8),
    doubleArrayOf(-61.0, -39.0, 13.5, 12.0, 7.0),
    doubleArrayOf(-43.0, -67.0, 37.0, 9.0, 11.7)
)

internal fun landHeight(x: Double, z: Double): Double {
    val flat = landStep(2.0, 7.7, hypot(x, z))
    val road = landStep(1.25, 2.20, abs(z - roadCenter(x)))
    val hillGate = max(landStep(4.6, 9.0, -z), landStep(8.0, 14.0, -x) * landStep(3.0, 6.0, 4.0 - z))
    var hills = 0.0
    if (hillGate > 0.0) {
        val u = x + (landNoise(x * 0.09, z * 0.09) - 0.5) * 5.0
        val v = z + (landNoise(x * 0.075 + 8.0, z * 0.09) - 0.5) * 5.0
        for (hill in hillGroups) {
            val dx = (u - hill[0]) / hill[2]
            val dz = (v - hill[1]) / hill[3]
            val height = hill[4] * exp(-dx * dx * 1.45 - dz * dz * 1.6)
            hills = max(hills, height)
        }
        hills *= 0.9 + 0.14 * landNoise(x * 0.17, z * 0.13)
    }
    return -0.028 + road * flat * ((landNoise(x * 0.49, z * 0.43) - 0.43) * 0.15 + hillGate * hills)
}

private val paintNoise = """
    float matHash(vec2 p) {
        vec3 h = fract(vec3(p.xyx) * .1031);
        h += dot(h,h.yzx+33.33);
        return fract((h.x+h.y)*h.z);
    }
    float matNoise(vec2 p) {
        vec2 q = floor(p);
        vec2 f = fract(p);
        f *= f * (3.0 - 2.0*f);
        return mix(mix(matHash(q),matHash(q+vec2(1,0)),f.x),
                   mix(matHash(q+vec2(0,1)),matHash(q+vec2(1,1)),f.x),f.y);
    }
""".trimIndent()

private fun paintMaterial(color: Int, name: String, formula: String, vertexColors: Boolean = false): dynamic {
    val material = make(three.MeshStandardMaterial,
        opts("color" to color, "roughness" to 0.91, "vertexColors" to vertexColors))
    material.customProgramCacheKey = { name }
    material.onBeforeCompile = { shader: dynamic ->
        val vertex = shader.vertexShader as String
        shader.vertexShader = "varying vec3 vCraft;\nvarying vec3 vCraftWorld;\nvarying vec3 vCraftOrigin;\n" +
            vertex.replace("#include <begin_vertex>", """
                #include <begin_vertex>
                vCraft = position;
                vCraftWorld = (modelMatrix * vec4(position,1.0)).xyz;
                vCraftOrigin = modelMatrix[3].xyz;
            """.trimIndent())
        val fragment = shader.fragmentShader as String
        shader.fragmentShader = "varying vec3 vCraft;\nvarying vec3 vCraftWorld;\nvarying vec3 vCraftOrigin;\n$paintNoise\n" +
            fragment.replace("#include <color_fragment>", "#include <color_fragment>\n$formula")
    }
    return material
}

internal fun landMeshObject(group: dynamic, batch: LandMesh, material: dynamic, cast: Boolean = false): dynamic {
    val item = mesh(batch.geometry(), material)
    item.castShadow = cast
    item.receiveShadow = true
    group.add(item)
    return item
}

private fun beam(group: dynamic, material: dynamic, point: LandPoint, size: LandPoint): dynamic {
    val item = mesh(make(three.BoxGeometry, size.x, size.y, size.z), material)
    item.position.copy(point.threeVector())
    item.castShadow = true
    item.receiveShadow = true
    group.add(item)
    return item
}

private fun join(group: dynamic, a: LandPoint, b: LandPoint, size: Double, material: dynamic, thickness: Double = size): dynamic {
    val along = b - a
    val item = beam(group, material, (a + b) * 0.5, LandPoint(thickness, sqrt(along.dot(along)), size))
    item.quaternion.setFromUnitVectors(vec(0.0, 1.0, 0.0), along.unit().threeVector())
    return item
}

private fun dressedStone(
    group: dynamic, position: LandPoint, size: LandPoint, color: LandColor, rng: LandRandom,
    material: dynamic, squareness: Double = .57
) {
    val b = LandMesh()
    val n = 12
    val turn = rng.range(-.51, .53)
    val xLean = rng.range(-.065, .065)
    val zLean = rng.range(-.072, .072)
    val grain = DoubleArray(n) { rng.range(.87, 1.10) }
    val elevations = doubleArrayOf(.0, .17, .70, 1.0)
    val widths = doubleArrayOf(.89, 1.0, .96, .66)
    val rows = Array(elevations.size) { IntArray(n) }
    for (j in elevations.indices) {
        for (i in 0 until n) {
            val a = (i + .42) / n * PI * 2.0
            val x = sign(cos(a)) * abs(cos(a)).pow(squareness)
            val z = sign(sin(a)) * abs(sin(a)).pow(squareness)
            val q = widths[j] * grain[i]
            val scale = if (j == 0) .70 else .85 + .11 * j / 3.0
            val p = position + LandPoint(
                size.x * (x * cos(turn) + z * sin(turn)) * q * .5,
                size.y * (elevations[j] + j * .03 * sin(a * 2.0) + xLean * x + zLean * z),
                size.z * (z * cos(turn) - x * sin(turn)) * q * .5
            )
            rows[j][i] = b.point(p, color * (scale * rng.range(.91,1.05)))
        }
        if (j > 0) for (i in 0 until n) {
            val k = (i + 1) % n
            b.quad(rows[j - 1][i], rows[j][i], rows[j][k], rows[j - 1][k])
        }
    }
    val top = b.point(position + LandPoint(size.x * .04, size.y * 1.003, -size.z * .025), color * .97)
    for (i in 0 until n) b.triangle(rows.last()[i], top, rows.last()[(i + 1) % n])
    landMeshObject(group, b, material, true)
}

private fun terrain(group: dynamic) {
    val colors = listOf(0x819850, 0x6c9653, 0x4f784c, 0xa1ad63, 0x5d8e76, 0x82a59c).map(::landColor)
    val gravel = landColor(0xc1a384)
    val path = landColor(0xb39a7c)
    val roadBase = landColor(0x8f887a)
    val earth = landColor(0x897858)
    val batch = LandMesh()

    // Keep the verge fine while letting distant hills use larger triangles.
    val xs = (0..160).map { i ->
        val v = (i - 80) / 80.0
        sign(v) * (abs(v) * 13.0 + 66.0 * abs(v).pow(3.0))
    }
    val zs = (0..144).map { i ->
        val v = (i - 107) / 107.0
        if (v < 0.0) v * 15.0 + 77.0 * v.pow(3) else v * 35.0
    }
    for ((j, z) in zs.withIndex()) {
        for ((i, x) in xs.withIndex()) {
            val patch = landNoise(x * 0.39 + 9.0, z * 0.38)
            val fields = landNoise(x * 0.15, z * 0.13)
            val fine = landNoise(x * 1.6, z * 1.47)
            val y = landHeight(x, z)
            val drive = abs(z - roadCenter(x))
            val bare = landStep(0.78, 1.4, abs(z - 0.46) + abs(x + 0.45) * 0.07)
            val sitting = (1.0 - landStep(1.53, 2.52, abs(x))) * (1.0 - bare)
            val hillMix = landStep(5.5, 28.0, max(-z, -x - 4.0))
            var color = colors[0].mix(colors[1], patch).mix(colors[2], landStep(0.08, 0.37, fields) * (1.0 - fields) * 0.85)
            color = color.mix(colors[3], landStep(0.67, 0.94, fine) * 0.72)
            color = color.mix(colors[4], hillMix * (0.35 + 0.38 * patch))
            color = color.mix(colors[5], landStep(22.0, 62.0, -z) * 0.72)
            color = color.mix(earth, sitting * 0.66)
            color = color.mix(path, (1.0 - landStep(0.22, 0.57, abs(z - 0.73 + 0.02 * x))) * landStep(0.35, 1.35, x) * (1.0 - landStep(3.95, 4.7, x)) * 0.80)
            val roughEdge = (fine - 0.5) * 0.13
            color = color.mix(gravel, 1.0 - landStep(1.30, 1.53, drive + roughEdge))
            color = color.mix(roadBase, 1.0 - landStep(0.95, 1.31, drive + roughEdge))
            val rut = 1.0 - landStep(0.08, 0.27, abs(drive - 0.53 + sin(x * 0.45) * 0.035))
            color = color * (0.95 + patch * 0.13 - rut * 0.08 * (1.0 - landStep(0.79, 1.23, drive)))
            val n = batch.point(LandPoint(x, y, z), color)
            if (i > 0 && j > 0) batch.quad(n - xs.size - 1, n - 1, n, n - xs.size)
        }
    }
    val ground = paintMaterial(0xffffff, "terrain", """
        vec2 p = vCraftWorld.xz;
        float d = length(vCraftWorld - cameraPosition);
        float patches = matNoise(p * vec2(3.9, 5.7));
        float grain = matNoise(p * vec2(57.0, 31.0));
        float daub = matNoise(p * 9.7 + (patches - .5)* .95);
        float strands = matNoise(p * vec2(7.0, 29.0));
        float score = .89 + .14 * patches + .09 * daub;
        score += (grain - .52) * .19 * (1.0 - smoothstep(4.0,24.0,d));
        score += (strands-.5)*.11;
        diffuseColor.rgb *= score;
    """.trimIndent(), true)
    val item = landMeshObject(group, batch, ground)
    item.name = "Rolling countryside and worn lane"
}

private fun plankMaterial(color: Int, vertical: Boolean, painted: Boolean = false): dynamic {
    val plane = if (vertical) "vec2(vCraft.x+vCraft.z*.78, vCraft.y)" else "vec2(vCraft.y+vCraft.z*.82, vCraft.x)"
    return paintMaterial(color, "timber-${vertical}-${painted}", """
        vec2 wood = $plane + vec2(dot(vCraftOrigin,vec3(5.13,1.17,3.31)),
                                   dot(vCraftOrigin,vec3(2.81,5.78,2.02))) * .134;
        float wobble = matNoise(wood * vec2(12.0,2.0));
        float grain = matNoise(vec2(wood.x*102.0+wobble*2.8,wood.y*3.4));
        float fine = matNoise(vec2(wood.x*340.0+wobble*4.4,wood.y*12.0));
        float dent = smoothstep(.75,.91,matNoise(wood*vec2(39.0,7.0)));
        float stain = matNoise(vCraftWorld.xy*vec2(5.0,3.0)+vCraftWorld.z);
        vec2 streakCell = floor(wood * vec2(14.0,2.2));
        vec2 streakP = fract(wood * vec2(14.0,2.2)) - .5;
        float knot = matHash(streakCell) * (1.0 - smoothstep(.07,.46,
                     length(streakP * vec2(1.45,1.0)))) * smoothstep(.74,.95,matHash(streakCell+2.2));
        float edge = .80+.26*grain + .12*fine - dent*.20 - knot*.46;
        diffuseColor.rgb *= edge*(.90+.21*stain);
        ${if (painted) "diffuseColor.rgb = mix(diffuseColor.rgb, vec3(.155,.095,.049), dent*.62 + smoothstep(.72,.93,stain)*.35);" else ""}
    """.trimIndent())
}

private fun rectanglePanel(group: dynamic, texture: dynamic, width: Double, height: Double, p: LandPoint): dynamic {
    val material = make(three.MeshStandardMaterial, opts("map" to texture, "roughness" to 0.86))
    val item = mesh(make(three.PlaneGeometry, width, height), material)
    item.position.copy(p.threeVector())
    item.receiveShadow = true
    group.add(item)
    return item
}

private fun labelTexture(kind: String): dynamic {
    val canvas = document.createElement("canvas").asDynamic()
    canvas.width = 512
    canvas.height = if (kind == "schedule") 512 else 224
    val height = canvas.height as Int
    val ctx = canvas.getContext("2d")
    val rng = LandRandom(342 + kind.length)
    val station = kind == "station"
    val schedule = kind == "schedule"
    ctx.fillStyle = if (station) "#3c5146" else if (schedule) "#d3c398" else "#e0cf9f"
    ctx.fillRect(0, 0, 512, height)
    for (i in 0..9900) {
        ctx.globalAlpha = rng.range(0.02, 0.17)
        ctx.fillStyle = if (rng.next() > 0.48) "#52382e" else "#fff1c9"
        ctx.fillRect(rng.range(0.0, 512.0), rng.range(0.0, height.toDouble()), rng.range(0.5, 5.0), rng.range(0.5, 2.4))
    }
    ctx.globalAlpha = 1
    ctx.strokeStyle = if (station) "#ac8a55" else "#885543"
    ctx.lineWidth = 3
    ctx.strokeRect(13, 14, 486, height - 28)
    ctx.lineWidth = 1
    ctx.strokeRect(21, 22, 470, height - 44)
    ctx.textAlign = "center"
    ctx.textBaseline = "middle"
    ctx.fillStyle = if (station) "#e6cf9e" else "#593f35"
    when (kind) {
        "station" -> {
            ctx.font = "bold 48px Georgia, serif"
            ctx.fillText("LES TILLEULS", 256, 119)
            ctx.font = "19px Georgia, serif"
            ctx.fillText("•   HALTE COMMUNALE   •", 256, 167)
            ctx.fillRect(80, 59, 352, 2)
        }
        "schedule" -> {
            ctx.font = "bold 36px Georgia, serif"
            ctx.fillText("SERVICE RURAL", 256, 62)
            ctx.font = "24px Georgia, serif"
            ctx.fillText("HORAIRES", 256, 104)
            ctx.fillRect(44, 132, 424, 3)
            ctx.font = "24px Georgia, serif"
            ctx.textAlign = "left"
            val lines = listOf("07 h 20     Saint-Aubin", "12 h 15     Le Moulin", "16 h 40     Saint-Aubin", "18 h 05     Val-de-Rive")
            for (i in lines.indices) {
                ctx.fillText(lines[i], 55, 176 + 52 * i)
                ctx.fillRect(51, 201 + 52 * i, 408, 1)
            }
            ctx.textAlign = "center"
            ctx.font = "italic 20px Georgia, serif"
            ctx.fillText("Sauf les dimanches et fêtes", 256, 428)
        }
        else -> {
            ctx.fillStyle = "#8b5140"
            ctx.fillRect(30, 34, 452, 70)
            ctx.fillStyle = "#f0ddaa"
            ctx.font = "bold 42px Georgia, serif"
            ctx.fillText("AUTOBUS", 256, 71)
            ctx.fillStyle = "#4c4437"
            ctx.font = "28px Georgia, serif"
            ctx.fillText("LES TILLEULS", 256, 152)
            ctx.lineWidth = 2
            ctx.strokeRect(92, 178, 328, 1)
        }
    }
    for (i in 0..320) {
        ctx.globalAlpha = rng.range(0.03, 0.3)
        ctx.fillStyle = if (kotlin.math.abs(i % 5) > 1) "#cab989" else "#613e2e"
        ctx.fillRect(rng.range(6.0, 505.0), rng.range(7.0, height.toDouble() - 7.0), rng.range(1.0, 9.0), rng.range(0.7, 2.6))
    }
    val texture = make(three.CanvasTexture, canvas)
    texture.colorSpace = three.SRGBColorSpace
    texture.anisotropy = 4
    return texture
}

private fun roof(group: dynamic) {
    val batch = LandMesh()
    val rng = LandRandom(9102)
    val colors = listOf(0x8c4e3f, 0x995847, 0xb27054, 0x995a4d, 0x784737, 0xa8614b, 0xad765b).map(::landColor)
    val ridge = -0.44
    val eave = 1.18
    val rise = 0.57
    val n = 7
    val deck = landColor(0x78513d)
    for (face in listOf(-1, 1)) {
        val cols = 32
        for (i in 0..cols) {
            val x = -2.027 + i * 4.054 / cols
            val y = .020 * sin(x * 2.07)
            val a = batch.point(LandPoint(x, 2.149 + y, ridge + face * 1.171), deck * .81)
            val b = batch.point(LandPoint(x, 2.772 + y, ridge), deck)
            if (i > 0) {
                if (face > 0) batch.quad(a - 2, a, b, b - 2)
                else batch.quad(b - 2, b, a, a - 2)
            }
        }
    }
    for (face in listOf(-1, 1)) {
        for (row in 0 until n) {
            val v0 = row.toDouble() / n
            val v1 = (row + 1.30) / n
            var x = -1.97 - if (row % 2 == 0) 0.027 else 0.10
            while (x < 1.94) {
                val width = rng.range(0.135, 0.27)
                val nx = min(x + width, 1.95 + rng.range(-0.014, 0.035))
                val c = colors[rng.index(colors.size)] * rng.range(0.86, 1.10)
                val lower = rng.range(-0.025, 0.025)
                val bend = rng.range(0.006, 0.020)
                val crooked = rng.range(-0.018, 0.018)
                fun p(u: Double, v: Double, shift: Double, lift: Double): LandPoint {
                    val px = x + (nx - x) * u + shift
                    val z = ridge + face * (eave * (1.0 - v) + lower)
                    val y = 2.21 + rise * v - 0.034 * max(0.0, 1.0 - v).pow(2.1) + 0.020 * sin(px * 2.07) + lift + bend * sin(u * PI)
                    return LandPoint(px, y, z)
                }
                val a = batch.point(p(0.0, v0, crooked, 0.025), c * 0.86)
                val b = batch.point(p(0.46, v0, 0.0, 0.025), c * 1.03)
                val d = batch.point(p(1.0, v0, -crooked, 0.024), c * 0.88)
                val a1 = batch.point(p(0.0, v1, 0.0, 0.005), c * 0.90)
                val b1 = batch.point(p(0.52, v1, crooked, 0.005), c)
                val d1 = batch.point(p(1.0, v1, 0.0, 0.005), c * 0.95)
                val a0 = batch.point(p(0.0, v0, crooked, -0.010), c * 0.56)
                val b0 = batch.point(p(0.46, v0, 0.0, -0.010), c * 0.63)
                val d0 = batch.point(p(1.0, v0, -crooked, -0.010), c * 0.55)
                if (face > 0) {
                    batch.quad(a, b, b1, a1)
                    batch.quad(b, d, d1, b1)
                    batch.quad(a0, b0, b, a)
                    batch.quad(b0, d0, d, b)
                } else {
                    batch.quad(a1, b1, b, a)
                    batch.quad(b1, d1, d, b)
                    batch.quad(a, b, b0, a0)
                    batch.quad(b, d, d0, b0)
                }
                x = nx + rng.range(0.001, 0.008)
            }
        }
    }
    for (i in 0..19) {
        val x = -1.985 + i * 0.201
        val c = colors[1 + rng.index(4)] * 0.85
        val width = rng.range(0.208, 0.237)
        val y = 2.786 + 0.020 * sin(x * 2.07)
        val a = batch.point(LandPoint(x, y - 0.04, ridge + 0.102), c * .82)
        val b = batch.point(LandPoint(x + width, y - 0.04, ridge + 0.102), c * .82)
        val d = batch.point(LandPoint(x, y - 0.04, ridge - 0.102), c * .92)
        val e = batch.point(LandPoint(x + width, y - 0.04, ridge - 0.102), c * .92)
        val f = batch.point(LandPoint(x, y + 0.011, ridge), c * 1.10)
        val h = batch.point(LandPoint(x + width, y + 0.011, ridge), c)
        batch.quad(a, b, h, f)
        batch.quad(f, h, e, d)
    }
    val roofMat = paintMaterial(0xffffff, "cedar-shingles", """
        vec2 p = vCraftWorld.xz;
        float color = .84 + .21*matNoise(p*vec2(18.0,5.0))
            + .10*matNoise(p*vec2(97.0,12.0));
        float lichen = smoothstep(.63,.84, matNoise(p*13.0)*.68+matNoise(p*61.0)*.32);
        diffuseColor.rgb = mix(diffuseColor.rgb * color, vec3(.32,.27,.15), lichen*.37);
    """.trimIndent(), true)
    roofMat.side = three.DoubleSide
    val item = landMeshObject(group, batch, roofMat, true)
    item.name = "Hand-cut overlapping shingles"
}

private fun shelter(group: dynamic) {
    val shelter = make(three.Group)
    shelter.name = "Les Tilleuls shelter and bench"
    group.add(shelter)
    val structural = plankMaterial(0x674a37, true)
    val trim = plankMaterial(0x526456, true, true)
    val rail = plankMaterial(0x705641, false)
    val seat = listOf(0x906c51, 0xa47c56, 0x815b42).map { plankMaterial(it, false) }
    val boards = listOf(0x815f4a, 0x8d7156, 0x967459, 0x745b49, 0x725946, 0xa18162, 0x84675a)
        .map { plankMaterial(it, true) }
    val iron = matte(0x4d493e, 0.78)
    val hinge = matte(0x393a30, 0.79)
    val stoneColors = listOf(0x827d69, 0xa99c83, 0x817a6b, 0xb3a58a, 0x95917a).map(::landColor)
    val stone = paintMaterial(0xffffff, "shelter stone", """
        vec2 p = vCraftWorld.xz + vCraftWorld.y;
        diffuseColor.rgb *= .84 + .12*matNoise(p*40.0) + .10*matNoise(p*168.0);
        diffuseColor.rgb = mix(diffuseColor.rgb, vec3(.18,.19,.092),
            .22*smoothstep(.58,.80, matNoise(p*13.0)*.7+matNoise(p*61.0)*.3));
    """.trimIndent(), true)
    val rng = LandRandom(4821)

    for ((x, z) in listOf(-1.63 to 0.39, -1.62 to -1.28, 1.66 to -1.28, 1.73 to -0.21)) {
        dressedStone(shelter, LandPoint(x, -.039, z), LandPoint(.31, .19, .33), stoneColors[rng.index(stoneColors.size)], rng, stone)
        val post = beam(shelter, structural, LandPoint(x, 1.155, z), LandPoint(0.154, 2.03, 0.165))
        post.rotation.z = rng.range(-0.018, 0.017)
        beam(shelter, trim, LandPoint(x, 0.23, z), LandPoint(0.177, 0.095, 0.182))
        beam(shelter, trim, LandPoint(x, 1.91, z), LandPoint(0.195, 0.067, 0.182))
        for (y in listOf(0.32, 1.89, 2.05))
            beam(shelter, iron, LandPoint(x, y, z + 0.09), LandPoint(0.029, 0.025, 0.008))
    }

    // The offset right post and its knee brace leave a clear approach to the seat.
    val front = 0.665
    join(shelter, LandPoint(1.73, 1.68, -0.21), LandPoint(1.72, 2.18, 0.55), 0.107, structural)
    join(shelter, LandPoint(-1.62, 1.69, .39), LandPoint(-1.10, 2.13, .39), .092, structural)
    join(shelter, LandPoint(1.69, 1.72, -1.28), LandPoint(1.26, 2.17, -1.28), .083, structural)
    join(shelter, LandPoint(-1.61, 1.72, -1.28), LandPoint(-1.10, 2.17, -1.28), .086, structural)
    val fascia = beam(shelter, rail, LandPoint(0.0, 2.11, front), LandPoint(3.93, 0.145, 0.114))
    fascia.rotation.z = 0.004
    beam(shelter, trim, LandPoint(-0.005, 2.155, front + 0.052), LandPoint(3.91, 0.026, 0.029))
    beam(shelter, structural, LandPoint(0.0, 2.115, -1.48), LandPoint(3.85, 0.12, 0.117))
    beam(shelter, rail, LandPoint(0.0, 2.724, -0.44), LandPoint(3.93, 0.101, 0.079))
    for (x in listOf(-1.89, -1.61, -0.98, -0.31, 0.34, 0.99, 1.65, 1.88)) {
        join(shelter, LandPoint(x, 2.131, 0.718), LandPoint(x, 2.751, -0.445), 0.081, structural)
        join(shelter, LandPoint(x, 2.138, -1.602), LandPoint(x, 2.751, -0.445), 0.081, structural)
    }

    roof(shelter)

    // The header caps the siding, with a small gap left at each end.
    for (i in 0..19) {
        val x = -1.549 + i * 0.163
        val height = rng.range(1.78, 1.84)
        val plank = beam(shelter, boards[rng.index(boards.size)], LandPoint(x, 0.146 + height * 0.5, -1.30), LandPoint(rng.range(0.149, 0.163), height, rng.range(0.062, 0.081)))
        plank.rotation.z = rng.range(-0.009, 0.009)
        plank.rotation.y = rng.range(-0.032, 0.032)
    }
    for (y in listOf(0.176, 0.98, 1.97))
        beam(shelter, rail, LandPoint(0.0, y, -1.235), LandPoint(3.25, 0.07, 0.074))
    beam(shelter, rail, LandPoint(.009, 2.071, -1.279), LandPoint(3.06, .156, .083))
    for (i in 0..9) {
        val z = -1.229 + i * .156
        val height = rng.range(0.65, 0.81)
        val panel = beam(shelter, boards[rng.index(boards.size)], LandPoint(-1.626, .16 + height * 0.5, z), LandPoint(0.063, height, .14))
        panel.rotation.x = rng.range(-0.014, 0.014)
    }
    join(shelter, LandPoint(-1.632, 0.91, -1.27), LandPoint(-1.632, 0.91, 0.40), 0.074, structural)
    for (i in 0..5) {
        val z = -1.22 + i * 0.171
        val height = rng.range(.78, .92)
        val panel = beam(shelter, boards[rng.index(boards.size)], LandPoint(1.68, 0.15 + height * 0.5, z), LandPoint(.066, height, .156))
        panel.rotation.x = rng.range(-0.016, 0.016)
    }
    join(shelter, LandPoint(1.677, 1.031, -1.31), LandPoint(1.707, 1.031, -.27), .078, structural)

    // Separate hardwood slats, dark iron fasteners and irregular legs.
    for (i in 0..3) {
        val z = -0.348 + i * 0.135
        val slat = beam(shelter, seat[i % seat.size], LandPoint(0.005 + rng.range(-.01, .01), 0.626, z), LandPoint(2.73, 0.068, 0.129))
        slat.rotation.y = rng.range(-.002, .002)
        for (x in listOf(-0.99, 1.03))
            beam(shelter, iron, LandPoint(x, .661, z), LandPoint(.019, .005, .02))
    }
    for (i in 0..2) {
        val back = beam(shelter, seat[(i + 1) % seat.size], LandPoint(0.005, 0.80 + i * 0.116, -0.422 - i * 0.024), LandPoint(2.76 + rng.range(-.02, .014), .101, .064))
        back.rotation.x = -0.160
        back.rotation.z = rng.range(-0.005, 0.006)
        for (x in listOf(-1.02, 1.02))
            beam(shelter, iron, LandPoint(x, .80 + i * .116, -.384 - i * .024), LandPoint(.025, .018, .007))
    }
    beam(shelter, rail, LandPoint(0.0, 0.48, -.075), LandPoint(2.43, .12, .087))
    for (x in listOf(-1.055, 1.068)) {
        join(shelter, LandPoint(x + .026, .05, .092), LandPoint(x, .63, .026), .104, structural)
        join(shelter, LandPoint(x - .036, .05, -.360), LandPoint(x, 1.10, -.510), .117, structural)
        join(shelter, LandPoint(x, .425, -.40), LandPoint(x, .526, .075), .072, structural)
    }

    val schedulePosition = LandPoint(0.73, 1.53, -1.245)
    beam(shelter, rail, schedulePosition, LandPoint(.48, .52, .054))
    rectanglePanel(shelter, labelTexture("schedule"), .411, .446, schedulePosition + LandPoint(0.0, 0.0, .029))
    val plaquePosition = LandPoint(-.205, 2.049, front + .075)
    beam(shelter, structural, plaquePosition, LandPoint(.855, .359, .041))
    rectanglePanel(shelter, labelTexture("station"), .825, .339, plaquePosition + LandPoint(0.0, 0.0, .025))
    for (x in listOf(-1.34, 1.40)) {
        val base = LandPoint(x, -.037, .27 + rng.range(-.045, .072))
        dressedStone(shelter, base, LandPoint(.29, .106, .24), stoneColors[rng.index(stoneColors.size)], rng, stone, .74)
    }

    val stop = make(three.Group)
    stop.name = "Vintage enamel autobus sign"
    stop.position.set(2.65, -.015, -.573)
    stop.rotation.y = .21
    group.add(stop)
    val post = beam(stop, trim, LandPoint(0.0, .89, 0.0), LandPoint(.093, 1.79, .093))
    post.rotation.z = -.035
    beam(stop, hinge, LandPoint(0.0, 1.69, .022), LandPoint(.69, .30, .046))
    val frontLabel = rectanglePanel(stop, labelTexture("stop"), .663, .278, LandPoint(0.0, 1.69, .049))
    frontLabel.rotation.z = .028
    beam(stop, iron, LandPoint(-.014, 1.847, .005), LandPoint(.126, .065, .109))
    dressedStone(stop, LandPoint(.014, -.015, .0), LandPoint(.23, .105, .20), stoneColors[1], rng, stone)
}

private fun utilityLines(group: dynamic) {
    val support = plankMaterial(0x786450, true)
    val insulator = matte(0x697e75, .72)
    val cord = make(three.LineBasicMaterial, opts("color" to 0x58574f, "transparent" to true, "opacity" to 0.76))
    val coords = listOf(
        LandPoint(5.45, 3.71, -2.83),
        LandPoint(-.90, 3.56, -8.7),
        LandPoint(-6.45, 3.46, -15.8),
        LandPoint(-12.4, 3.09, -22.7),
        LandPoint(-19.9, 2.80, -30.9),
        LandPoint(-27.2, 2.62, -39.20)
    )
    val cableEnds = mutableListOf<LandPoint>()
    for ((i, pos) in coords.withIndex()) {
        val y = landHeight(pos.x, pos.z)
        val h = pos.y
        val b = LandPoint(pos.x, y, pos.z)
        val top = b + LandPoint(.045 * sin(i.toDouble()), h, .052 * cos(i.toDouble()))
        val pole = mesh(make(three.CylinderGeometry, .039, .088, h, 8), support)
        pole.position.copy(((b + top) * .5).threeVector())
        pole.quaternion.setFromUnitVectors(vec(0.0, 1.0, 0.0), (top - b).unit().threeVector())
        pole.castShadow = i < 2
        pole.receiveShadow = true
        group.add(pole)
        val arm = top + LandPoint(0.0, -.148, 0.0)
        beam(group, support, arm, LandPoint(.73, .062, .063))
        join(group, arm + LandPoint(-.25, .0, .0), arm + LandPoint(.0, -.21, .0), .036, support)
        for (x in listOf(-.282, .282)) {
            val peg = mesh(make(three.CylinderGeometry, .024, .033, .067, 8), insulator)
            peg.position.copy((arm + LandPoint(x, .058, 0.0)).threeVector())
            group.add(peg)
        }
        cableEnds.add(arm + LandPoint(0.0, .087, 0.0))
    }
    for (j in 1 until cableEnds.size) {
        for (x in listOf(-.282, .282)) {
            val a = cableEnds[j - 1] + LandPoint(x, .014, 0.0)
            val b = cableEnds[j] + LandPoint(x, .014, 0.0)
            val points = (0..32).map { i ->
                val t = i / 32.0
                val p = a * (1.0 - t) + b * t
                (p - LandPoint(0.0, sin(t * PI) * .48, 0.0)).threeVector()
            }.toTypedArray()
            val g = make(three.BufferGeometry)
            g.setFromPoints(points)
            val line = make(three.Line, g, cord)
            group.add(line)
        }
    }
}

class Environment(scene: dynamic) {
    private val vegetation: Vegetation

    init {
        val landscape = make(three.Group)
        landscape.name = "Les Tilleuls countryside"
        scene.add(landscape)
        terrain(landscape)
        shelter(landscape)
        utilityLines(landscape)
        vegetation = Vegetation(landscape)
    }

    fun sample(t: Double) {
        vegetation.sample(t)
    }
}
