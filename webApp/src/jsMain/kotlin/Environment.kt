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

private fun hamletLane(x: Double): Double = -13.2 + (x + 6.0) * .30 + sin(x * .52) * .53

private fun terrain(group: dynamic) {
    val colors = listOf(0x819850, 0x6c9653, 0x4f784c, 0xa1ad63, 0x5d8e76, 0x82a59c).map(::landColor)
    val stubble = landColor(0xcbb477)
    val sunlitStubble = landColor(0xe1c688)
    val gravel = landColor(0xc1a384)
    val path = landColor(0xb39a7c)
    val chalkLane = landColor(0xc9b394)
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
            val fieldU = x + z * .46 + sin(z * .21) * 2.1
            val fieldV = z - x * .23 + sin(x * .33) * .95
            val plot = (1.0 - landStep(3.2, 3.9, abs(fieldU + 11.3))) *
                (1.0 - landStep(3.5, 4.4, abs(fieldV + 9.9)))
            val secondPlot = (1.0 - landStep(3.2, 3.9, abs(fieldU + 18.1))) *
                (1.0 - landStep(3.8, 4.7, abs(fieldV + 14.2)))
            val swaths = .5 + .5 * sin(fieldV * 4.9 + sin(fieldU * .62) * .38)
            color = color.mix(stubble.mix(sunlitStubble, .25 + .3 * swaths + .3 * patch),
                min(.95, (plot + secondPlot * .82) * (.80 + fine * .22)))
            val lane = (1.0 - landStep(.24, .51, abs(z - hamletLane(x) + (fine - .5) * .15))) *
                landStep(-13.4, -11.5, x) * (1.0 - landStep(-4.5, -2.3, x))
            color = color.mix(chalkLane, lane * (.62 + fine * .24))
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
        float fieldU = p.x + p.y * .46 + sin(p.y * .21) * 2.1;
        float fieldV = p.y - p.x * .23 + sin(p.x * .33) * .95;
        float plot = (1.0 - smoothstep(3.2, 3.9, abs(fieldU + 11.3)))
                   * (1.0 - smoothstep(3.5, 4.4, abs(fieldV + 9.9)));
        float furrow = sin(fieldV * 15.5 + sin(fieldU * .62) * 1.2 + (patches - .5) * .84);
        float stubble = matNoise(vec2(fieldU * 23.0, fieldV * 4.0));
        float score = .89 + .14 * patches + .09 * daub;
        score *= 1.0 + plot * (smoothstep(-.24, .79, furrow) - .44) * (.13 + .14 * stubble);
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
        float abrasion = matNoise(vec2(wood.x * 480.0, wood.y * 17.0));
        float scratches = smoothstep(.75,.92,abrasion) * smoothstep(.49,.83,grain);
        diffuseColor.rgb *= 1.0 + scratches*.19;
        ${if (painted) """
            float peel = smoothstep(.70,.89, matNoise(wood * vec2(109.0, 7.1)));
            diffuseColor.rgb = mix(diffuseColor.rgb, vec3(.155,.095,.049),
                dent*.51 + smoothstep(.72,.93,stain)*.23 + peel*.15);
        """ else ""}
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

private fun travelPosterTexture(): dynamic {
    val canvas = document.createElement("canvas").asDynamic()
    canvas.width = 480
    canvas.height = 700
    val ctx = canvas.getContext("2d")
    val rng = LandRandom(13942)
    val cream = "#dfc599"
    val petrol = "#2b514f"
    val umber = "#874f3f"
    fun polygon(color: String, vararg points: Int) {
        ctx.fillStyle = color
        ctx.beginPath()
        ctx.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) ctx.lineTo(points[i], points[i + 1])
        ctx.closePath()
        ctx.fill()
    }
    ctx.fillStyle = cream
    ctx.fillRect(0, 0, 480, 700)
    ctx.strokeStyle = umber
    ctx.lineWidth = 3
    ctx.strokeRect(13, 13, 454, 674)
    ctx.lineWidth = 1
    ctx.strokeRect(20, 20, 440, 660)
    ctx.textAlign = "center"
    ctx.textBaseline = "middle"
    ctx.fillStyle = umber
    ctx.font = "bold 21px Georgia, serif"
    ctx.fillText("PAR LE PETIT TRAIN", 240, 55)
    ctx.fillStyle = petrol
    ctx.font = "bold 66px Georgia, serif"
    ctx.fillText("VAL DE RIVE", 240, 112, 408)
    ctx.fillStyle = "#cba479"
    ctx.fillRect(30, 165, 420, 406)
    ctx.fillStyle = "#e8c994"
    ctx.beginPath()
    ctx.arc(320, 279, 85, 0, PI * 2)
    ctx.fill()
    polygon("#819284", 30, 373, 91, 339, 158, 328, 221, 363, 302, 351, 375, 306, 450, 324, 450, 571, 30, 571)
    polygon("#5f796a", 30, 428, 105, 405, 166, 370, 238, 392, 309, 391, 380, 362, 450, 400, 450, 571, 30, 571)
    polygon("#d9aa63", 30, 488, 104, 459, 195, 465, 271, 421, 328, 430, 396, 463, 450, 460, 450, 571, 30, 571)
    polygon("#a15d44", 30, 537, 112, 491, 169, 485, 241, 467, 305, 472, 191, 500, 136, 530, 105, 571, 30, 571)
    polygon("#ecd09b", 165, 571, 215, 535, 277, 520, 364, 481, 450, 469, 450, 482, 379, 490, 306, 530, 250, 548, 223, 571)
    polygon(petrol, 321, 440, 324, 391, 331, 378, 337, 399, 336, 445)
    polygon(petrol, 340, 444, 342, 404, 350, 381, 356, 400, 354, 446)
    polygon(cream, 361, 444, 361, 420, 392, 417, 392, 449)
    polygon(umber, 358, 424, 374, 407, 397, 422)
    polygon(cream, 397, 452, 397, 431, 427, 428, 427, 454)
    polygon(umber, 393, 435, 410, 419, 431, 433)
    fun swallow(x: Double, y: Double, scale: Double, angle: Double) {
        ctx.save()
        ctx.translate(x, y)
        ctx.rotate(angle)
        ctx.scale(scale, scale)
        ctx.fillStyle = petrol
        ctx.beginPath()
        ctx.moveTo(-74, -29)
        ctx.bezierCurveTo(-54, -22, -33, -20, -15, -8)
        ctx.bezierCurveTo(-10, -11, -7, -17, 4, -16)
        ctx.bezierCurveTo(13, -38, 39, -47, 65, -53)
        ctx.bezierCurveTo(41, -39, 34, -21, 22, -8)
        ctx.bezierCurveTo(17, 1, 14, 8, 5, 12)
        ctx.lineTo(-9, 37)
        ctx.lineTo(-10, 17)
        ctx.lineTo(-26, 29)
        ctx.lineTo(-19, 11)
        ctx.bezierCurveTo(-35, 3, -43, -12, -74, -29)
        ctx.closePath()
        ctx.fill()
        ctx.restore()
    }
    swallow(152.0, 267.0, 1.04, -.19)
    swallow(261.0, 226.0, .47, -.21)
    swallow(336.0, 309.0, .34, .21)
    ctx.fillStyle = umber
    ctx.font = "bold 26px Georgia, serif"
    ctx.fillText("L’ÉTÉ DANS LES COLLINES", 240, 609, 390)
    ctx.fillStyle = petrol
    ctx.font = "18px Georgia, serif"
    ctx.fillText("LES TILLEULS  ·  SAINT-AUBIN", 240, 651)
    for (i in 0 until 14500) {
        ctx.globalAlpha = rng.range(.025, .20)
        ctx.fillStyle = if (i % 5 == 2) "#704c3a" else cream
        ctx.fillRect(rng.range(0.0, 480.0), rng.range(0.0, 700.0),
            rng.range(.5, 5.0), rng.range(.55, 2.3))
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
    val structural = plankMaterial(0x28585c, true, true)
    val trim = plankMaterial(0x537c77, true, true)
    val rail = plankMaterial(0x375d5c, false, true)
    val seat = listOf(0xad783f, 0xbc884b, 0xc19054).map { plankMaterial(it, false) }
    val boards = listOf(0x649a8c, 0x76a697, 0x7daa99, 0x6e9a8e, 0x719b8e, 0x85a99b, 0x659487)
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
    join(shelter, LandPoint(1.69, 1.72, -1.28), LandPoint(1.23, 2.17, -1.28), .083, structural)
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

    // The wainscot runs under the opening. The right bay carries the noticeboard.
    for (i in 0..19) {
        val x = -1.549 + i * 0.163
        val height = if (i < 15) rng.range(.674, .700) else rng.range(1.83, 1.92)
        val plank = beam(shelter, boards[rng.index(boards.size)],
            LandPoint(x, .146 + height * .5, -1.30),
            LandPoint(rng.range(.151, .161), height, rng.range(.062, .079)))
        plank.rotation.z = rng.range(-.007, .007)
        plank.rotation.y = rng.range(-.023, .023)
    }
    beam(shelter, rail, LandPoint(-.40, .853, -1.292), LandPoint(2.48, .052, .102))
    beam(shelter, rail, LandPoint(.824, 1.424, -1.287), LandPoint(.071, 1.15, .102))
    beam(shelter, rail, LandPoint(.01, 2.071, -1.279), LandPoint(3.29, .128, .098))
    for (i in 0..9) {
        val z = -1.229 + i * .156
        val height = rng.range(0.65, 0.81)
        val panel = beam(shelter, boards[rng.index(boards.size)], LandPoint(-1.626, .16 + height * 0.5, z), LandPoint(0.063, height, .14))
        panel.rotation.x = rng.range(-0.014, 0.014)
    }
    join(shelter, LandPoint(-1.632, 0.91, -1.27), LandPoint(-1.632, 0.91, 0.40), 0.074, structural)
    for (i in 0..5) {
        val z = -1.22 + i * 0.171
        val height = rng.range(.65, .70)
        val panel = beam(shelter, boards[rng.index(boards.size)], LandPoint(1.68, 0.15 + height * 0.5, z), LandPoint(.066, height, .156))
        panel.rotation.x = rng.range(-0.016, 0.016)
    }
    join(shelter, LandPoint(1.677, .85, -1.31), LandPoint(1.707, .85, -.27), .078, structural)

    // Separate hardwood slats, dark iron fasteners and irregular legs.
    for (i in 0..3) {
        val z = -0.348 + i * 0.135
        val slat = beam(shelter, seat[i % seat.size], LandPoint(0.005 + rng.range(-.01, .01), 0.626, z), LandPoint(2.73, 0.068, 0.129))
        slat.rotation.y = rng.range(-.002, .002)
        for (x in listOf(-0.99, 1.03))
            beam(shelter, iron, LandPoint(x, .661, z), LandPoint(.019, .005, .02))
    }
    for (i in 0..1) {
        val back = beam(shelter, seat[(i + 1) % seat.size], LandPoint(0.005, 0.753 + i * 0.090, -0.422 - i * 0.024), LandPoint(2.76 + rng.range(-.02, .014), .101, .064))
        back.rotation.x = -0.160
        back.rotation.z = rng.range(-0.005, 0.006)
        for (x in listOf(-1.02, 1.02))
            beam(shelter, iron, LandPoint(x, .753 + i * .090, -.384 - i * .024), LandPoint(.025, .018, .007))
    }
    beam(shelter, rail, LandPoint(0.0, 0.48, -.075), LandPoint(2.43, .12, .087))
    for (x in listOf(-1.055, 1.068)) {
        join(shelter, LandPoint(x + .026, .05, .092), LandPoint(x, .63, .026), .104, structural)
        join(shelter, LandPoint(x - .036, .05, -.386), LandPoint(x, .88, -.548), .101, structural)
        join(shelter, LandPoint(x, .425, -.44), LandPoint(x, .526, .075), .072, structural)
    }

    val posterPosition = LandPoint(1.136, 1.492, -1.245)
    val posterMount = beam(shelter, rail, posterPosition, LandPoint(.478, .678, .031))
    posterMount.rotation.z = -.016
    val poster = rectanglePanel(shelter, travelPosterTexture(), .441, .642,
        posterPosition + LandPoint(0.0, 0.0, .018))
    poster.rotation.z = -.016
    val timetable = rectanglePanel(shelter, labelTexture("schedule"), .21, .229,
        LandPoint(1.374, 1.025, -1.254))
    timetable.rotation.z = .028
    val plaquePosition = LandPoint(-.71, 1.925, -1.15)
    beam(shelter, structural, plaquePosition, LandPoint(.86, .246, .041))
    rectanglePanel(shelter, labelTexture("station"), .84, .230, plaquePosition + LandPoint(0.0, 0.0, .025))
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

private fun hamlet(group: dynamic) {
    val batch = LandMesh()
    val rng = LandRandom(63430)
    val plaster = listOf(0xe0c7a0, 0xe5c9ad, 0xd7bd9e, 0xd6c3a5, 0xdbcda9).map(::landColor)
    val clay = listOf(0x996c59, 0xa67861, 0xa16c55, 0x9c7665).map(::landColor)
    val shutters = listOf(0x65817c, 0x8d8f77, 0x87816b).map(::landColor)
    val foliage = listOf(0x537454, 0x617b59, 0x74895e, 0x627e68).map(::landColor)
    val glass = landColor(0x555b55)
    val mortar = landColor(0xb5a58a)
    val shade = landColor(0x8c7763)
    fun face(a: LandPoint, b: LandPoint, c: LandPoint, d: LandPoint, color: LandColor) {
        fun point(p: LandPoint) = batch.point(p, color * rng.range(.93, 1.09))
        batch.quad(point(a), point(b), point(c), point(d))
    }
    fun house(x: Double, z: Double, scale: Double, turn: Double) {
        val y = landHeight(x, z) - .10
        val w = rng.range(.44, .66)
        val d = rng.range(.34, .48)
        val wall = rng.range(.52, 1.03)
        val crest = wall + rng.range(.24, .45)
        val paint = plaster[rng.index(plaster.size)]
        val tile = clay[rng.index(clay.size)]
        val shutter = shutters[rng.index(shutters.size)]
        fun p(u: Double, v: Double, q: Double) = LandPoint(
            x + (u * cos(turn) + q * sin(turn)) * scale, y + v * scale,
            z + (q * cos(turn) - u * sin(turn)) * scale
        )
        fun plane(x0: Double, y0: Double, x1: Double, y1: Double, depth: Double, color: LandColor) =
            face(p(x0, y0, depth), p(x1, y0, depth), p(x1, y1, depth), p(x0, y1, depth), color)
        plane(-w, -.20, w, wall, d, paint)
        plane(-w, wall - .081, w, wall - .012, d + .006, shade.mix(paint, .38))
        plane(-w, .010, w, .096, d + .004, mortar.mix(paint, .37))
        face(p(-w, -.20, -d), p(-w, -.20, d), p(-w, wall, d), p(-w, wall, -d), paint * .83)
        face(p(w, -.20, d), p(w, -.20, -d), p(w, wall, -d), p(w, wall, d), paint * .88)
        for (side in listOf(-1.0, 1.0)) {
            val gable = listOf(p(w * side, wall, d), p(w * side, wall, -d), p(w * side, crest, 0.0))
            val indices = gable.map { batch.point(it, paint * .87) }
            if (side > 0) batch.triangle(indices[0], indices[1], indices[2])
            else batch.triangle(indices[1], indices[0], indices[2])
        }
        val e = w + .057
        val lip = d + .062
        val low = wall - .027
        face(p(-e, low, lip), p(e, low, lip), p(e, crest, 0.0), p(-e, crest, 0.0), tile)
        face(p(-e, crest, 0.0), p(e, crest, 0.0), p(e, low, -lip), p(-e, low, -lip), tile * .84)
        for (column in listOf(-w * .48, w * .44)) {
            val windowTop = wall - rng.range(.164, .198)
            plane(column - .052, windowTop - .150, column + .052, windowTop, d + .006, glass)
            plane(column - .104, windowTop - .156, column - .055, windowTop + .004, d + .007, shutter)
            plane(column + .055, windowTop - .156, column + .104, windowTop + .004, d + .007, shutter)
            plane(column - .085, windowTop - .168, column + .085, windowTop - .149, d + .014, paint * 1.05)
        }
        val door = rng.range(-w * .18, w * .18)
        plane(door - .105, -.05, door + .105, .364, d + .010, mortar)
        plane(door - .077, -.05, door + .077, .305, d + .013, shutter * .73)
        plane(door - .008, -.05, door + .008, .30, d + .016, shutter * .87)
        if (rng.next() > .34) {
            val chimney = w * .56
            plane(chimney - .055, crest - .15, chimney + .055, crest + .19, .14, shade.mix(paint, .48))
            face(p(chimney + .055, crest - .15, .14), p(chimney + .055, crest - .15, .02),
                p(chimney + .055, crest + .19, .02), p(chimney + .055, crest + .19, .14), paint * .72)
            plane(chimney - .071, crest + .15, chimney + .071, crest + .208, .15, tile * .82)
        }
    }
    fun crown(x: Double, z: Double, width: Double, height: Double, color: LandColor) {
        val y = landHeight(x, z) - .075
        val rings = doubleArrayOf(.03, .21, .49, .73, .91, 1.0)
        val shape = doubleArrayOf(.39, .86, 1.0, .86, .56, .02)
        val sides = 11
        val bend = rng.range(-.35, .25) * width
        val ridge = rng.range(0.0, PI)
        val radius = DoubleArray(sides) { rng.range(.75, 1.17) }
        var prev = IntArray(sides)
        for (j in rings.indices) {
            val t = rings[j]
            val row = IntArray(sides) { i ->
                val angle = i * PI * 2 / sides
                val r = width * shape[j] * radius[i] *
                    (1.0 + .24 * sin(angle * 3.0 + ridge + j * .71))
                val lift = sin(angle * 2.0 + ridge + j * .88) * height * .11 * sin(t * PI)
                batch.point(LandPoint(x + cos(angle) * r + bend * t * t, y + t * height + lift,
                    z + sin(angle) * r * .8 + bend * .47 * t), color * rng.range(.71, 1.13))
            }
            if (j > 0) for (i in 0 until sides) {
                val next = (i + 1) % sides
                batch.quad(prev[i], row[i], row[next], prev[next])
            }
            prev = row
        }
    }
    for ((x, z, scale) in listOf(
        Triple(-6.00, -14.55, .67), Triple(-6.85, -15.20, .79), Triple(-7.35, -16.68, .59),
        Triple(-7.65, -15.22, .52), Triple(-6.56, -17.82, .85), Triple(-7.75, -18.53, .66),
        Triple(-8.83, -19.13, .65), Triple(-9.10, -20.04, .56)
    )) {
        house(x, z, scale, rng.range(-.38, .31))
    }
    for ((x, z) in listOf(-6.85 to -14.22, -5.88 to -15.11, -7.90 to -15.45,
        -8.11 to -15.69, -6.28 to -17.46, -8.21 to -17.94, -9.32 to -19.6, -9.58 to -19.5)) {
        val tint = foliage[rng.index(foliage.size)]
        val height = rng.range(.67, 1.35)
        crown(x, z, rng.range(.23, .39), height, tint)
        crown(x - .13, z + .09, rng.range(.16, .28), height * rng.range(.43, .72), tint * .92)
    }
    for (i in 0..57) {
        val x = -12.9 + i * .215
        val z = -8.21 + sin(i * .084) * .81 + (x + 5.0) * .27
        val h = .14 + .21 * landNoise(x * .91, z * .67)
        crown(x, z + rng.range(-.13, .13), rng.range(.16, .28), h * rng.range(.72, 1.22),
            foliage[rng.index(foliage.size)])
    }
    for (i in 0..39) {
        val x = -12.3 + i * .20
        val z = -16.54 + sin(i * .28) * .36
        crown(x, z + rng.range(-.15, .15), rng.range(.21, .41),
            rng.range(.13, .37), foliage[rng.index(foliage.size)])
    }
    for (i in 0..31) {
        val x0 = -10.07 + i * .143
        val x1 = x0 + rng.range(.124, .160)
        val z0 = hamletLane(x0) - .40 + rng.range(-.033, .033)
        val z1 = hamletLane(x1) - .40 + rng.range(-.033, .033)
        val a = LandPoint(x0, landHeight(x0, z0) - .018, z0)
        val b = LandPoint(x1, landHeight(x1, z1) - .018, z1)
        val c = b + LandPoint(-.009, rng.range(.095, .175), -.024)
        val d = a + LandPoint(.009, rng.range(.099, .174), -.024)
        val stone = mortar.mix(plaster[rng.index(plaster.size)], rng.range(.10, .45))
        face(a, b, c, d, stone * rng.range(.79, 1.02))
        val depth = LandPoint(0.0, -.031, -.13)
        face(d, c, c + depth, d + depth, stone * 1.08)
    }
    val material = make(three.MeshStandardMaterial,
        opts("vertexColors" to true, "roughness" to .97))
    val item = landMeshObject(group, batch, material)
    item.name = "Limewashed hamlets and their field hedges"
}

class Environment(scene: dynamic) {
    private val vegetation: Vegetation

    init {
        val landscape = make(three.Group)
        landscape.name = "Les Tilleuls countryside"
        scene.add(landscape)
        terrain(landscape)
        shelter(landscape)
        hamlet(landscape)
        vegetation = Vegetation(landscape)
    }

    fun sample(t: Double) {
        vegetation.sample(t)
    }
}
