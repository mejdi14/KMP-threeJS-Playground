import kotlin.math.*

private const val TAU = PI * 2.0
private val UP = LandPoint(0.0, 1.0, 0.0)

private class MeadowWind {
    val time: dynamic = opts("value" to 0.0)

    fun material(name: String, branch: Boolean, pigment: Boolean = false): dynamic {
        val material = make(three.MeshStandardMaterial, opts(
            "color" to 0xffffff, "vertexColors" to true, "side" to three.DoubleSide, "roughness" to .94
        ))
        patch(material, name, branch, pigment)
        return material
    }

    fun depth(name: String, branch: Boolean): dynamic {
        val material = make(three.MeshDepthMaterial, opts("depthPacking" to three.RGBADepthPacking, "side" to three.DoubleSide))
        patch(material, "depth-$name", branch, false)
        return material
    }

    private fun patch(material: dynamic, name: String, branch: Boolean, pigment: Boolean) {
        material.customProgramCacheKey = { name }
        material.onBeforeCompile = { shader: dynamic ->
            shader.uniforms.uBreezeClock = time
            val rate = if (branch) "1.63" else "2.14"
            val vertex = shader.vertexShader as String
            val pigmentVertex = if (pigment) "varying vec3 vLeafPigment;\n" else ""
            shader.vertexShader = "attribute float aBend;\nuniform float uBreezeClock;\n$pigmentVertex" +
                vertex.replace("#include <begin_vertex>", """
                    #include <begin_vertex>
                    float gust = sin(uBreezeClock*1.44 + position.x*.40 + position.z*.72);
                    float wave = sin(uBreezeClock*$rate - position.x*1.32 + position.z*.37);
                    float noise = sin(uBreezeClock*3.93 + position.x*3.19 + position.z*2.37);
                    transformed.x += aBend * (.27 + .44*gust + .29*wave + .09*noise);
                    transformed.z += aBend * (.12 + .24*gust - .20*wave);
                    transformed.y -= aBend * (.055 + .075*wave*wave);
                    ${if (pigment) "vLeafPigment = position;" else ""}
                """.trimIndent())
            if (pigment) {
                val fragment = shader.fragmentShader as String
                shader.fragmentShader = "varying vec3 vLeafPigment;\n" +
                    fragment.replace("#include <color_fragment>", """
                        #include <color_fragment>
                        vec3 v = vLeafPigment;
                        float p = sin(v.x*49.0 + sin(v.y*14.0)*1.6 + v.z*35.0)
                                 * sin(v.z*39.0 + sin(v.x*19.0)*1.7 + v.y*65.0);
                        float shapes = sin(v.x*13.0 + v.y*12.0 + sin(v.z*9.0))
                                     * sin(v.y*19.4 + v.z*11.0 + sin(v.x*14.0));
                        float freckle = smoothstep(.25,.79,p + shapes*.54);
                        diffuseColor.rgb = mix(diffuseColor.rgb*(.94+shapes*.06),
                            diffuseColor.rgb*1.21 + vec3(.008,.008,.002),freckle*.69);
                    """.trimIndent())
            }
        }
    }
}

private fun ribbon(
    batch: LandMesh,
    base: LandPoint,
    direction: LandPoint,
    height: Double,
    width: Double,
    curve: Double,
    rootColor: LandColor,
    tipColor: LandColor,
    strength: Double = .10
) {
    val tangent = LandPoint(-direction.z, 0.0, direction.x)
    var left = batch.point(base - tangent * (width * .31), rootColor)
    var right = batch.point(base + tangent * (width * .31), rootColor * .93)
    for (i in 1..3) {
        val t = i / 4.0
        val center = base + UP * (height * (t - .16 * t * t)) + direction * (curve * t * t)
        val w = width * (1.10 - t * 1.16) * 0.5
        val color = rootColor.mix(tipColor, sqrt(t))
        val bend = strength * t * t
        val a = batch.point(center - tangent * w, color, bend)
        val b = batch.point(center + tangent * w + UP * (width * .20), color * .88, bend)
        batch.quad(left, right, b, a)
        left = a
        right = b
    }
    val tip = batch.point(base + UP * (height * .84) + direction * curve, tipColor * 1.05, strength)
    batch.triangle(left, right, tip)
}

private fun leaf(
    batch: LandMesh, base: LandPoint, axis: LandPoint, sideDirection: LandPoint,
    length: Double, width: Double, color: LandColor, bend: Double, cup: Double = .20
) {
    val side = sideDirection.unit()
    val normal = side.cross(axis).unit()
    val a = batch.point(base, color * .73, bend * .86)
    val r = batch.point(base + axis * (length * .38) + side * (width * .50), color * .91, bend)
    val rr = batch.point(base + axis * (length * .68) + side * (width * .33), color * 1.02, bend)
    val d = batch.point(base + axis * length - normal * (width * cup * .55), color * 1.13, bend * 1.10)
    val ll = batch.point(base + axis * (length * .68) - side * (width * .33), color * .94, bend)
    val l = batch.point(base + axis * (length * .38) - side * (width * .50), color * .85, bend)
    val center = batch.point(base + axis * (length * .5) + normal * (width * cup), color, bend)
    batch.triangle(a, r, center)
    batch.triangle(center, r, rr)
    batch.triangle(center, rr, d)
    batch.triangle(center, d, ll)
    batch.triangle(center, ll, l)
    batch.triangle(center, l, a)
}

private fun tube(
    batch: LandMesh,
    points: List<LandPoint>,
    radiusAt: (Double) -> Double,
    color: LandColor,
    tint: LandColor,
    seed: Int,
    sides: Int,
    wiggle: Double,
    flex: Double = 0.0
) {
    val points3 = points.map { it.threeVector() }.toTypedArray()
    val curve = make(three.CatmullRomCurve3, points3)
    val sections = (points.size * 3).coerceAtLeast(4)
    fun fromCurve(t: Double): LandPoint {
        val p = curve.getPoint(t)
        return LandPoint(p.x as Double, p.y as Double, p.z as Double)
    }
    val noise = LandRandom(seed)
    val grooves = DoubleArray(sides) { noise.range(.79, 1.21) }
    var reference = LandPoint(.71, .17, .68)
    val rows = Array(sections + 1) { IntArray(sides) }
    for (j in 0..sections) {
        val t = j / sections.toDouble()
        val c = fromCurve(t)
        val tangent = (fromCurve(min(1.0, t + .015)) - fromCurve(max(0.0, t - .015))).unit()
        reference = (reference - tangent * reference.dot(tangent)).unit()
        val side = tangent.cross(reference).unit()
        for (i in 0 until sides) {
            val a = TAU * i / sides + wiggle * sin(4.0 * t + .12 * seed)
            val ridges = 1.0 + wiggle * (grooves[i] - 1.0) + wiggle * .12 * sin(a * 5 + t * 11.3)
            val normal = reference * cos(a) + side * sin(a)
            val y = (.26 + .54 * grooves[i] + .18 * sin(t * 16.0 + i * .65) + normal.y * .14).coerceIn(.0, 1.0)
            val dab = color.mix(tint, y) * (.99 + .15 * sin(a * 7.0 + t * 15.0))
            rows[j][i] = batch.point(c + normal * (radiusAt(t) * ridges), dab, flex * t.pow(1.75))
        }
        if (j > 0) for (i in 0 until sides) {
            val k = (i + 1) % sides
            batch.quad(rows[j - 1][i], rows[j - 1][k], rows[j][k], rows[j][i])
        }
    }
    val tip = batch.point(points.last(), tint, flex)
    val base = batch.point(points.first(), color)
    for (i in 0 until sides) {
        val k = (i + 1) % sides
        batch.triangle(rows.last()[i], rows.last()[k], tip)
        batch.triangle(rows.first()[k], rows.first()[i], base)
    }
}

private fun canopy(
    bulk: LandMesh,
    tips: LandMesh,
    center: LandPoint,
    radius: LandPoint,
    palette: List<LandColor>,
    rng: LandRandom,
    count: Int,
    texture: Double,
    sway: Double
) {
    val seed = rng.range(0.0, 50.0)
    val shadow = palette[0]
    val green = palette[1 + rng.index(palette.size - 1)]
    val highlight = palette[2 + rng.index(palette.size - 2)]
    fun shape(d: LandPoint): LandPoint {
        val field = sin(d.x * 7.2 + seed + sin(d.y * 4.8)) * sin(d.z * 6.3 - seed * 1.2)
        val lobes = sin(d.x * 3.0 + d.z * 4.0 + seed) * sin(d.y * 4.2 + d.z * 3.1)
        val bump = 1.0 + texture * (.052 * field + .13 * lobes)
        return LandPoint(radius.x * d.x * bump, radius.y * d.y * bump, radius.z * d.z * bump)
    }
    val n = if (count > 40) 23 else 13
    val m = if (count > 40) 15 else 8
    val rows = Array(m + 1) { IntArray(n) }
    val bottom = bulk.point(center + shape(UP * -1.0) * .89, shadow * .98, sway)
    val top = bulk.point(center + shape(UP) * .89, green.mix(highlight,.34), sway)
    for (j in 1 until m) {
        val t = j / m.toDouble()
        val phi = (t - .5) * PI
        for (i in 0 until n) {
            val a = i / n.toDouble() * TAU
            val d = LandPoint(cos(phi) * cos(a), sin(phi), cos(phi) * sin(a))
            val p = shape(d) * .89
            val patch = landNoise((p.x + center.x) * 6.8 + seed + p.y * 3.9, (p.z + center.z) * 7.1)
            val c = shadow.mix(green, (.13 + t * .76 + patch * .21).coerceIn(0.0, 1.0)).mix(highlight, t * t * patch * .33)
            rows[j][i] = bulk.point(center + p, c, sway)
        }
        for (i in 0 until n) {
            val k = (i + 1) % n
            if (j == 1) bulk.triangle(bottom, rows[j][i], rows[j][k])
            else bulk.quad(rows[j - 1][i], rows[j][i], rows[j][k], rows[j - 1][k])
            if (j == m - 1) bulk.triangle(rows[j][i], top, rows[j][k])
        }
    }

    for (i in 0 until count) {
        val y = -0.98 + (i + .5) / count * 1.97
        val p = sqrt(1.0 - y * y)
        val angle = i * 2.399963 + rng.range(-.39, .39)
        val d = LandPoint(p * cos(angle), y, p * sin(angle))
        val base = center + shape(d) * rng.range(.82, .97)
        val around = LandPoint(cos(angle + 1.4), rng.range(.02, .70), sin(angle + 1.4))
        val axis = (d * .58 + around * .8).unit()
        val side = axis.cross(d + UP * .17).unit()
        val k = landNoise(base.x * 5.7 + seed, base.z * 5.2) * .53 + y * .2
        val color = green.mix(highlight, (k + .17 + rng.range(-.06, .14)).coerceIn(.0, 1.0)) * rng.range(.85, 1.10)
        val l = rng.range(.080, .161) * (radius.x + radius.z) * .55
        leaf(tips, base, axis, side, l, l * rng.range(.46, .71), color, sway, .24)
    }
}

private fun linden(group: dynamic, wind: MeadowWind) {
    val bark = LandMesh()
    val crown = LandMesh()
    val leaves = LandMesh()
    val dark = landColor(0x4b392c)
    val light = landColor(0x8b6a49)
    val colors = listOf(0x4b683e, 0x577744, 0x6f8b50, 0x8a9c52, 0x9da861, 0xa1a655, 0x749a56, 0xb79d52).map(::landColor)
    val rng = LandRandom(79542)
    val trunk = listOf(
        LandPoint(-2.57, -.064, -.59), LandPoint(-2.62, .36, -.62),
        LandPoint(-2.58, .86, -.78), LandPoint(-2.64, 1.38, -.81),
        LandPoint(-2.82, 2.05, -.86), LandPoint(-2.99, 2.66, -.98),
        LandPoint(-2.78, 3.24, -1.14), LandPoint(-3.06, 3.88, -1.34),
        LandPoint(-3.24, 4.53, -1.62)
    )
    tube(bark, trunk, { t -> .242 * (1.0 - t).pow(1.22) + .07 * exp(-t * 20.0) + .036 }, dark, light, 41, 17, .92, .045)

    for (j in 0..6) {
        val angle = j * TAU / 7.0 + rng.range(-.21, .24)
        val reach = rng.range(.45, .92)
        val root = trunk.first()
        val heading = LandPoint(cos(angle), .0, sin(angle))
        val end = root + heading * reach
        val elbow = root + heading * (reach * .64) + LandPoint(.033, .078, -.023)
        tube(bark, listOf(root + heading * .05 + UP * .28, root + heading * .32 + UP * .13, elbow, end),
            { t -> .13 * (1.0 - t).pow(.9) + .015 }, dark, light, 100 + j, 8, 1.03)
    }

    data class Limb(val join: Int, val elbow: LandPoint, val end: LandPoint, val width: Double, val spread: Double)
    val limbs = listOf(
        Limb(4, LandPoint(-3.32, 2.44, -.98), LandPoint(-4.58, 3.30, -.81), .128, 1.11),
        Limb(5, LandPoint(-2.66, 3.04, -.36), LandPoint(-2.15, 3.35, .02), .137, .98),
        Limb(5, LandPoint(-2.58, 3.16, -1.05), LandPoint(-1.20, 3.62, -1.45), .129, 1.09),
        Limb(6, LandPoint(-3.22, 3.45, -1.54), LandPoint(-3.64, 4.07, -2.39), .124, 1.02),
        Limb(7, LandPoint(-3.64, 4.04, -1.32), LandPoint(-4.04, 4.61, -1.79), .101, .92),
        Limb(7, LandPoint(-2.83, 4.24, -1.57), LandPoint(-2.41, 4.77, -1.86), .102, 1.07),
        Limb(6, LandPoint(-1.96, 3.30, -1.90), LandPoint(-1.64, 3.78, -2.75), .115, .89),
        Limb(5, LandPoint(-3.48, 2.85, -.43), LandPoint(-3.79, 3.16, .32), .132, .85)
    )
    for ((i, limb) in limbs.withIndex()) {
        val start = trunk[limb.join]
        val l = limb.end - limb.elbow
        val knot = limb.elbow + l * .48 + UP * rng.range(-.018, .15)
        tube(bark, listOf(start, limb.elbow, knot, limb.end),
            { t -> limb.width * (1.0 - t).pow(1.4) + .014 }, dark, light, 24 + i * 23, 12, .8, .08)
        for (j in 0..4) {
            val a = rng.range(-PI, PI)
            val dir = LandPoint(cos(a), 0.0, sin(a))
            val outer = limb.end + dir * rng.range(.30, .87) + UP * rng.range(-.077, .37)
            val mid = ((if (j < 2) knot else limb.end) + outer) * .5 - UP * rng.range(.04, .14)
            tube(bark, listOf(if (j < 2) knot else limb.end, mid, outer),
                { t -> limb.width * .31 * (1.0 - t) + .004 }, dark, light, 817 + 5 * i + j, 6, .53, .12)
            val size = limb.spread * rng.range(.55, .88)
            canopy(crown, leaves, outer + UP * rng.range(.06, .22),
                LandPoint(size, size * rng.range(.45, .79), size * rng.range(.64, 1.09)),
                colors, rng, 156, 1.05, .084 + .023 * j)
        }
    }

    canopy(crown, leaves, trunk.last() + UP * .14, LandPoint(1.15, .70, 1.17), colors, rng, 134, 1.18, .16)
    val m = landMeshObject(group, bark, wind.material("Linden wood", true), true)
    m.name = "Flared linden trunk and branch network"
    m.customDepthMaterial = wind.depth("Linden wood", true)
    val c = landMeshObject(group, crown, wind.material("Linden foliage", true, true), true)
    c.name = "Rounded foliage masses"
    c.customDepthMaterial = wind.depth("Linden foliage", true)
    val l = landMeshObject(group, leaves, wind.material("Linden leaves", true), true)
    l.name = "Individual linden leaves along the canopy edge"
    l.customDepthMaterial = wind.depth("Linden leaves", true)
}

private fun flower(
    batch: LandMesh, x: Double, z: Double, size: Double, species: Int,
    rng: LandRandom, petal: LandColor, heart: LandColor, stem: LandColor
) {
    val root = LandPoint(x, landHeight(x, z) + .018, z)
    val a = rng.range(0.0, TAU)
    val direction = LandPoint(cos(a), 0.0, sin(a))
    val height = size * rng.range(.23, .43)
    val offset = size * rng.range(.035, .098)
    val tip = root + UP * height + direction * offset
    val side = direction.cross(UP).unit()
    val mid = root + UP * (height * .52) + direction * (offset * .24)
    val b0 = batch.point(root - side * .0038, stem * .66)
    val b1 = batch.point(root + side * .0038, stem * .64)
    val b2 = batch.point(mid + side * .0031, stem, .031)
    val b3 = batch.point(mid - side * .0031, stem * 1.08, .031)
    val b4 = batch.point(tip + side * .0022, stem * .95, .092)
    val b5 = batch.point(tip - side * .0022, stem, .092)
    batch.quad(b0, b1, b2, b3)
    batch.quad(b3, b2, b4, b5)
    for (i in 0..1) {
        val axis = ((if (i == 0) side else direction * -.8 - side * .6) + UP * .43).unit()
        leaf(batch, mid - UP * (.032 * i), axis, axis.cross(UP), size * rng.range(.061, .091),
            size * .022, stem, .045)
    }
    val heads = if (species == 2) 4 else 1
    for (h in 0 until heads) {
        val r = size * if (species == 2) .025 else rng.range(.035, .060)
        val center = tip + UP * (h * .037 * size) + direction * (h * h * .0035)
        val normal = (UP * .59 + direction * if (species == 2) .9 else .64).unit()
        val across = side.cross(normal).unit()
        val count = when (species) { 0 -> 9; 1 -> 5; else -> 5 }
        val offsetAngle = rng.range(.0, TAU)
        val disk = batch.point(center + normal * (r * .16), heart * 1.08, .096)
        val outer = IntArray(count)
        for (i in 0 until count) {
            val angle = (i + .5) * TAU / count + offsetAngle
            val v = side * cos(angle) + across * sin(angle)
            outer[i] = batch.point(center + v * (r * .28), heart * rng.range(.82, 1.08), .096)
            leaf(batch, center + v * (r * .17), (v + normal * rng.range(-.16, .18)).unit(), v.cross(normal),
                r * rng.range(.67, .91), r * if (species == 0) .26 else .48, petal * rng.range(.89, 1.16), .099, .12)
            if (i > 0) batch.triangle(disk, outer[i], outer[i - 1])
        }
        batch.triangle(disk, outer[0], outer.last())
    }
}

private fun grassAndFlowers(group: dynamic, wind: MeadowWind) {
    val meadow = LandMesh()
    val blooms = LandMesh()
    val stems = listOf(0x77874a, 0xa8a163, 0x859153, 0x8da26f, 0x6f8d56, 0xc1ae61, 0x858654, 0x889e5c).map(::landColor)
    val under = listOf(0x475b36, 0x566e36, 0x626b39, 0x445633, 0x7a7848).map(::landColor)
    val daisy = landColor(0xf3dfae)
    val buttercup = landColor(0xe5b64d)
    val purple = landColor(0x8780a4)
    val center = landColor(0xc5923a)
    val grassStem = landColor(0x789354)
    val wheat = landColor(0xb6a16d)
    val rng = LandRandom(25691)

    fun tuft(x: Double, z: Double, scale: Double, num: Int) {
        val y = landHeight(x, z) - .016
        val lush = landNoise(x * .69 + 4.0, z * .81)
        val c = stems[rng.index(stems.size)].mix(stems[4], lush * .45)
        val c0 = under[rng.index(under.size)]
        for (j in 0 until num) {
            val theta = rng.range(.0, TAU)
            val dx = cos(theta)
            val dz = sin(theta)
            val p = LandPoint(x + dx * rng.range(-.054, .071), y, z + dz * rng.range(-.063, .067))
            val height = rng.range(.095, .34) * scale * (1.03 + .23 * lush)
            ribbon(meadow, p, LandPoint(dx, 0.0, dz), height, rng.range(.015, .043) * scale,
                height * rng.range(.38, 1.10), c0, c * rng.range(.86, 1.15), min(.11, height * .33))
        }
    }

    for (i in 0..2280) {
        val x = rng.range(-15.0, 10.0)
        val z = rng.range(-11.0, 6.0)
        val edge = roadEdge(x)
        val stripe = abs(z - roadCenter(x))
        val mask = landNoise(x * .53, z * .67)
        val underRed = x in -1.85..1.91 && z in -1.5..0.67
        val stage = x in -1.5..4.8 && z in -.28..1.94
        if (stripe > 1.34 && !underRed && !stage && (mask + rng.next() * .65) > .50) {
            val distance = hypot(x, z)
            val tall = z < edge + .27 && z > edge - .76
            val scale = (.66 + mask * .72 + if (tall) .13 else .0) * if (distance > 10.0) .89 else 1.0
            val count = if (distance < 6.7) 4 + rng.index(5) else 3 + rng.index(3)
            tuft(x, z, scale, count)
        }
    }

    // Groups along the shoulder and the tree roots make the verge read as a continuous bed.
    val patches = listOf(
        LandPoint(-3.75, 1.14, .75), LandPoint(-3.13, 1.08, .63), LandPoint(-2.16, .85, .68),
        LandPoint(-3.56, 1.32, -.98), LandPoint(-2.64, 1.08, .18), LandPoint(-2.06, 1.05, -1.26),
        LandPoint(1.76, .75, -1.73), LandPoint(2.56, 1.08, -1.03), LandPoint(3.67, 1.12, -1.02),
        LandPoint(4.17, 1.20, -.32), LandPoint(-.42, 1.12, -2.14), LandPoint(4.65, 1.45, 1.7),
        LandPoint(1.87, 1.23, 5.32), LandPoint(.71, 1.15, 5.41), LandPoint(-.69, 1.26, 5.26)
    )
    for ((j, p) in patches.withIndex()) {
        for (i in 0..39) {
            val a = rng.range(0.0, TAU)
            val radius = sqrt(rng.next()) * p.y * .64
            val x = p.x + cos(a) * radius
            val z = p.z + sin(a) * radius * .69
            if (abs(z - roadCenter(x)) < 1.38) continue
            if (x in -1.5..4.52 && z in -.47..1.59) continue
            tuft(x, z, p.y * rng.range(.63, 1.24), 5 + rng.index(4))
            if (i % 4 == 0) {
                val species = if (j in listOf(0, 2, 7, 8, 11, 14)) 0 else if (j % 2 == 0) 1 else 2
                val color = when (species) { 0 -> daisy; 1 -> buttercup; else -> purple }
                flower(blooms, x, z, p.y * rng.range(.71, 1.24), species, rng, color, center, grassStem)
            }
            if (i % 9 == 0) {
                val base = LandPoint(x, landHeight(x, z), z)
                val theta = rng.range(.0, TAU)
                val dir = LandPoint(cos(theta), 0.0, sin(theta))
                val h = rng.range(.32, .51) * p.y
                ribbon(blooms, base, dir, h, .012, h * .20, grassStem, wheat, .12)
                for (n in 0..4) {
                    val t = .68 + n * .047
                    val loc = base + UP * (h * t * .94) + dir * (h * .20 * t * t)
                    for (k in listOf(-1, 1)) {
                        val side = LandPoint(-dir.z * k, .89, dir.x * k).unit()
                        leaf(blooms, loc, side, side.cross(dir), .048 * p.y, .009 * p.y, wheat, .088, .11)
                    }
                }
            }
        }
    }
    val roadsideFlowers = listOf(
        LandPoint(-3.77, 1.54, -.21), LandPoint(-3.50, 1.76, -.29), LandPoint(-3.28, 1.40, -.15),
        LandPoint(-3.08, 1.58, -.20), LandPoint(-2.83, 1.37, -.14), LandPoint(-2.62, 1.40, -.21),
        LandPoint(-2.05, 1.48, -.11), LandPoint(-1.87, 1.32, -.22)
    )
    for ((i, bunch) in roadsideFlowers.withIndex()) {
        for (j in 0..3) {
            val x = bunch.x + rng.range(-.12, .12)
            val z = roadEdge(x) + bunch.z + rng.range(-.06, .05)
            val species = if (i == 2 || i == 6) 2 else if (j == 1) 1 else 0
            val color = when (species) { 0 -> daisy; 1 -> buttercup; else -> purple }
            flower(blooms, x, z, bunch.y * rng.range(.72, 1.05), species, rng, color, center, grassStem)
        }
    }
    val g = landMeshObject(group, meadow, wind.material("Meadow ribbon grasses", false))
    g.name = "Seeded meadow grasses and roadside tussocks"
    val f = landMeshObject(group, blooms, wind.material("Roadside wildflowers", false), true)
    f.name = "Daisies, buttercups and summer seedheads"
    f.customDepthMaterial = wind.depth("Roadside wildflowers", false)
}

private fun brush(group: dynamic, wind: MeadowWind) {
    val shapes = LandMesh()
    val tips = LandMesh()
    val trunks = LandMesh()
    val colors = listOf(0x425a3c, 0x597442, 0x67804d, 0x7f914e, 0x8c9d5f, 0xa3a366).map(::landColor)
    val close = listOf(
        LandPoint(-5.38, 1.0, -.8), LandPoint(-4.37, .90, -2.11), LandPoint(-3.94, .66, -1.89),
        LandPoint(-2.74, .75, -2.37), LandPoint(-1.30, .77, -2.59), LandPoint(-.65, .69, -3.7),
        LandPoint(2.18, .71, -2.41), LandPoint(2.99, .52, -1.83), LandPoint(3.91, 1.0, -2.60),
        LandPoint(4.71, .71, -3.05), LandPoint(1.79, .55, -4.63), LandPoint(.58, .63, -4.21),
        LandPoint(-1.36, .70, -5.67), LandPoint(-4.72, .83, -4.45), LandPoint(5.94, 1.29, -4.49)
    )
    val rng = LandRandom(73119)
    for (patch in close) {
        for (i in 0..3) {
            val a = rng.range(.0, TAU)
            val x = patch.x + cos(a) * rng.range(.30, .97) * patch.y
            val z = patch.z + sin(a) * rng.range(.24, .93) * patch.y
            val r = rng.range(.37, .75) * patch.y
            val p = LandPoint(x, landHeight(x, z) + r * rng.range(.65, .95), z)
            canopy(shapes, tips, p, LandPoint(r * 1.03, r * .80, r * .86), colors, rng, 92, 1.06, .064)
            for (k in 0..1) {
                val side = LandPoint(cos(a + k + 1.7), .52 + .27 * k, sin(a + k + 1.7))
                val lobes = r * rng.range(.38, .49)
                canopy(shapes, tips, p + side * (r * .61), LandPoint(lobes, lobes * .84, lobes * 1.1),
                    colors, rng, 41, 1.16, .065)
            }
        }
    }

    val shade = landColor(0x655c45)
    val sun = landColor(0x928160)
    val farPalette = listOf(0x4f6c59, 0x617c58, 0x6f8a61, 0x829468, 0x899c73).map(::landColor)
    for (i in 0..160) {
        val x = rng.range(-49.0, 20.0)
        val z = rng.range(-44.0, -6.0)
        val y = landHeight(x, z)
        val edge = landNoise(x * .26 + 7.0, z * .36)
        if (edge < .54) continue
        val a = rng.range(.0, TAU)
        val direction = LandPoint(cos(a), 0.0, sin(a))
        val h = rng.range(.43, 1.64) * if (z < -30.0) 1.29 else 1.0
        val root = LandPoint(x, y, z)
        val tree = h > 1.08
        val summit = root + direction * (h * .24) + UP * (h * if (tree) 1.0 else .54)
        if (tree) {
            tube(trunks, listOf(root, root + UP * (h * .53) + direction * .05, summit), { t -> h * (.036 - .028*t) },
                shade, sun, i + 242, if (z > -27.0) 6 else 4, .65, .038)
        }
        val r = rng.range(.48, .67) * h
        canopy(shapes, tips, summit, LandPoint(r * rng.range(.89, 1.26), r * .85, r), farPalette, rng,
            if (z < -23.0) 5 else 18, 1.30, .049)
        val side = direction.cross(UP)
        canopy(shapes, tips, summit + side * (.54 * r) + UP * (-.18 * r),
            LandPoint(r * .68, r * .70, r * .68), farPalette, rng, 6, 1.35, .053)
        if (tree && i % 2 == 0) {
            canopy(shapes, tips, summit + side * (-.62 * r) - UP * (.12 * r),
                LandPoint(r * .68, r * .61, r * .75), farPalette, rng, 9, 1.35, .054)
        }
    }

    val m = landMeshObject(group, shapes, wind.material("Meadow hedges", true, true), true)
    m.name = "Hedgerows and distant groves"
    m.customDepthMaterial = wind.depth("Meadow hedges", true)
    val l = landMeshObject(group, tips, wind.material("Hedge leaves", true))
    l.name = "Hedge edges and undergrowth"
    val trees = landMeshObject(group, trunks, wind.material("Grove branches", true))
    trees.name = "Midground sapling trunks"
}

private fun gravel(group: dynamic) {
    val batch = LandMesh()
    val colors = listOf(0x7c7669, 0x9d917b, 0xb6a888, 0x897e67, 0xc5b691, 0xaa9782).map(::landColor)
    val rng = LandRandom(153)
    for (i in 0..555) {
        val x = rng.range(-6.8, 6.2)
        val z = if (i < 370) roadEdge(x) + rng.range(-.31, .20) else rng.range(-.54, 1.66)
        val scale = rng.range(.006, .043) * if (i > 512) 1.65 else 1.0
        val c = colors[rng.index(colors.size)]
        val y = landHeight(x, z)
        val center = batch.point(LandPoint(x + scale * .20, y + scale * .53, z + scale * .18), c * 1.06)
        val n = 5 + rng.index(3)
        val points = IntArray(n)
        val turn = rng.next() * TAU
        for (j in points.indices) {
            val a = TAU * j / n + turn
            val r = scale * rng.range(.73, 1.24)
            points[j] = batch.point(LandPoint(x + cos(a)*r, y - .004, z + sin(a)*r*.82), c * rng.range(.74, .99))
        }
        for (j in points.indices) batch.triangle(center, points[(j + 1) % n], points[j])
    }
    val mat = make(three.MeshStandardMaterial, opts("color" to 0xffffff, "vertexColors" to true, "roughness" to .98))
    val path = landMeshObject(group, batch, mat)
    path.name = "Scattered weathered stone chips"
}

internal class Vegetation(group: dynamic) {
    private val wind = MeadowWind()

    init {
        linden(group, wind)
        grassAndFlowers(group, wind)
        brush(group, wind)
        gravel(group)
    }

    fun sample(t: Double) {
        wind.time.value = t
    }
}
