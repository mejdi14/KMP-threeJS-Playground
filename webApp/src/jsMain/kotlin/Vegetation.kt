import kotlin.math.*

private const val TAU = PI * 2.0
private val UP = LandPoint(0.0, 1.0, 0.0)

private class MeadowWind {
    val time: dynamic = opts("value" to 0.0)

    fun material(name: String, branch: Boolean, pigment: Boolean = false, bark: Boolean = false): dynamic {
        val material = make(three.MeshStandardMaterial, opts(
            "color" to 0xffffff, "vertexColors" to true, "side" to three.DoubleSide, "roughness" to .94
        ))
        patch(material, name, branch, pigment || bark, bark)
        return material
    }

    fun depth(name: String, branch: Boolean): dynamic {
        val material = make(three.MeshDepthMaterial, opts("depthPacking" to three.RGBADepthPacking, "side" to three.DoubleSide))
        patch(material, "depth-$name", branch, false)
        return material
    }

    private fun patch(material: dynamic, name: String, branch: Boolean, pigment: Boolean, bark: Boolean = false) {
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
                val grain = if (bark) """
                    vec3 p = vLeafPigment;
                    float drift = .043*sin(p.y*3.4 + .48) + .019*sin(p.y*9.5 + p.z);
                    vec2 across = p.xz - vec2(-2.61 - .08*max(0.0,p.y-1.2), -.67 - .085*p.y);
                    float a = atan(across.y, across.x);
                    float axis = a + drift + .018*sin(13.0*a + p.y*4.2);
                    float channels = sin(axis*21.0 + .70*sin(a*5.0) + .37*sin(p.y*6.4+a));
                    float incision = smoothstep(.70,.98,channels) *
                        (.60 + .40*sin(p.y*18.0 + a*32.0 + sin(p.y*8.0)));
                    float hairline = smoothstep(.82,.97,sin(axis*43.0 + sin(a*22.0 + p.y*6.0)));
                    float moss = smoothstep(.49,.80,sin(a*8.0 + p.y*3.0) * sin(a*3.0 - p.y*4.4));
                    moss *= smoothstep(-.60,.67,sin(axis*31.0 + sin(a*19.0) + p.y*20.0));
                    float ridges = .94 + .14*sin(axis*13.0) + .12*sin(axis*25.0 + p.y*1.2);
                    float flare = 1.0 - smoothstep(2.4,3.4,p.y);
                    vec3 fissures = diffuseColor.rgb*max(.28, ridges-.49*incision-.18*hairline);
                    vec3 patina = mix(fissures, vec3(.097,.102,.044), moss*.48);
                    diffuseColor.rgb = mix(diffuseColor.rgb,patina,.65+.35*flare);
                """.trimIndent() else """
                    vec3 v = vLeafPigment;
                    float p = sin(v.x*49.0 + sin(v.y*14.0)*1.6 + v.z*35.0)
                             * sin(v.z*39.0 + sin(v.x*19.0)*1.7 + v.y*65.0);
                    float shapes = sin(v.x*13.0 + v.y*12.0 + sin(v.z*9.0))
                                 * sin(v.y*19.4 + v.z*11.0 + sin(v.x*14.0));
                    float freckle = smoothstep(.25,.79,p + shapes*.54);
                    diffuseColor.rgb = mix(diffuseColor.rgb*(.94+shapes*.06),
                        diffuseColor.rgb*1.21 + vec3(.008,.008,.002),freckle*.69);
                """.trimIndent()
                shader.fragmentShader = "varying vec3 vLeafPigment;\n" +
                    fragment.replace("#include <color_fragment>", "#include <color_fragment>\n$grain")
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
    length: Double, width: Double, color: LandColor, bend: Double, cup: Double = .20, shoulder: Double = .38
) {
    val side = sideDirection.unit()
    val normal = side.cross(axis).unit()
    val a = batch.point(base, color * .73, bend * .86)
    val r = batch.point(base + axis * (length * shoulder) + side * (width * .50), color * .91, bend)
    val rr = batch.point(base + axis * (length * .68) + side * (width * .33), color * 1.02, bend)
    val d = batch.point(base + axis * length - normal * (width * cup * .55), color * 1.13, bend * 1.10)
    val ll = batch.point(base + axis * (length * .68) - side * (width * .33), color * .94, bend)
    val l = batch.point(base + axis * (length * shoulder) - side * (width * .50), color * .85, bend)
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
    flex: Double = 0.0,
    fluted: Boolean = false
) {
    val points3 = points.map { it.threeVector() }.toTypedArray()
    val curve = make(three.CatmullRomCurve3, points3)
    val sections = if (fluted) 72 else (points.size * 3).coerceAtLeast(4)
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
            val grain = if (fluted) {
                val wave = a * 11.0 + sin(a * 3.0) * .56 + t * 4.6 + sin(t * 16.0 + a * 2.0) * .35
                .22 * sin(wave) - .15 * ((sin(wave * 1.73) + 1.0) * .5).pow(5.0)
            } else .0
            val ridges = 1.0 + wiggle * (grooves[i] - 1.0) + wiggle * .12 * sin(a * 5 + t * 11.3) + grain
            val normal = reference * cos(a) + side * sin(a)
            val y = (.26 + .54 * grooves[i] + .18 * sin(t * 16.0 + i * .65) + normal.y * .14).coerceIn(.0, 1.0)
            val dab = color.mix(tint, y) * (.99 + .15 * sin(a * 7.0 + t * 15.0) + .84 * grain)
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

private fun twig(
    batch: LandMesh, start: LandPoint, end: LandPoint,
    color: LandColor, width: Double, bendStart: Double, bendEnd: Double
) {
    val axis = (end - start).unit()
    val side = axis.cross(LandPoint(.41, .53, .73)).unit() * width
    val across = axis.cross(side)
    val a = batch.point(start - side, color * .82, bendStart)
    val b = batch.point(start + side, color, bendStart)
    val c = batch.point(end + side * .63, color * 1.17, bendEnd)
    val d = batch.point(end - side * .63, color, bendEnd)
    batch.quad(a, b, c, d)
    val e = batch.point(start - across, color * .89, bendStart)
    val f = batch.point(start + across, color, bendStart)
    val g = batch.point(end + across * .63, color * 1.11, bendEnd)
    val h = batch.point(end - across * .63, color, bendEnd)
    batch.quad(e, f, g, h)
}

private fun spray(
    leaves: LandMesh, wood: LandMesh, base: LandPoint, reach: LandPoint, curl: Double,
    length: Double, palette: List<LandColor>, tint: Double, sway: Double, rng: LandRandom,
    pairs: Int, broad: Boolean, visiblePetioles: Boolean = false
) {
    val axis = reach.unit()
    val side = LandPoint(-axis.z, .0, axis.x).unit()
    val stem = palette[0].mix(palette[1], .30)
    val mid = base + reach * .54 + UP * (curl * .16)
    twig(wood, base, mid, stem, length * .032, sway * .42, sway * .78)
    twig(wood, mid, base + reach + UP * curl, stem, length * .023, sway * .78, sway)
    for (i in 0 until pairs) {
        val u = (i + .47) / pairs
        for (sign in -1..1 step 2) {
            val t = (u + sign * .12 / pairs).coerceIn(.0, 1.0)
            val anchor = base + reach * t + UP * (curl * t * t)
            val leafAxis = (axis * (.36 + .67 * t) + side * (sign * rng.range(.54, 1.15)) +
                UP * rng.range(-.66, .26)).unit()
            val tilt = LandPoint(rng.range(-.58, .57), 1.0, rng.range(-.71, .72))
            val right = leafAxis.cross(tilt).unit()
            val bladeBase = anchor + leafAxis * (length * .11)
            val localTint = (tint + .19 * t + rng.range(-.23, .16)).coerceIn(0.0, 1.0)
            val dark = palette[rng.index(2)]
            val light = palette[2 + rng.index(palette.size - 2)]
            val color = dark.mix(light, localTint) * rng.range(.84, 1.13)
            val bend = sway * (.46 + .54 * t)
            val bladeLength = length * rng.range(.75, 1.23) * (1.04 - .40 * t * t)
            if (visiblePetioles) twig(wood, anchor, bladeBase, stem, length * .012, bend, bend)
            leaf(leaves, if (visiblePetioles) bladeBase else anchor, leafAxis, right, bladeLength, bladeLength * rng.range(.51, .78),
                color, bend, .28, if (broad) .23 else .35)
        }
    }
}

private fun canopy(
    bulk: LandMesh, tips: LandMesh, wood: LandMesh, center: LandPoint, radius: LandPoint,
    palette: List<LandColor>, rng: LandRandom, count: Int, sway: Double
) {
    val size = (radius.x + radius.z) * .5
    val rotation = rng.range(0.0, TAU)
    val detailed = count >= 40
    val fans = if (detailed) (8 + count / 12) else 5 + count / 3
    val pairs = if (detailed) 5 else 4
    for (i in 0 until fans) {
        val angle = rotation + i * 2.399963 + rng.range(-.32, .34)
        val height = rng.range(-.85, .99)
        val wave = .73 + .25 * sin(angle * 3.0 + rotation) + rng.range(-.12, .10)
        val base = center + LandPoint(cos(angle) * radius.x * .13, height * radius.y * .48,
            sin(angle) * radius.z * .13)
        val reach = LandPoint(cos(angle) * radius.x * wave, radius.y * height * .52,
            sin(angle) * radius.z * wave)
        val tint = (.43 + height * .23 - cos(angle) * .13 + rng.range(-.17, .16)).coerceIn(.12, .86)
        spray(bulk, wood, base, reach * .74, radius.y * rng.range(-.15, .22),
            size * rng.range(.30, .42), palette, tint * .68, sway * .72, rng, pairs, true)
        val forkDirection = LandPoint(-sin(angle), 0.0, cos(angle))
        val outer = base + reach * rng.range(.23, .57)
        spray(tips, wood, outer, reach * rng.range(.58, .85) + forkDirection * (size * .26),
            radius.y * rng.range(-.34, .24), size * rng.range(.14, .24), palette, tint,
            sway, rng, pairs, true)
        if (detailed) {
            spray(tips, wood, base + reach * .24, reach * rng.range(.45, .71) - forkDirection * (size * .36),
                -radius.y * rng.range(.03, .49), size * rng.range(.14, .22), palette, tint + .08,
                sway * 1.04, rng, pairs, true)
        }
    }
}

private fun linden(group: dynamic, wind: MeadowWind) {
    val bark = LandMesh()
    val crown = LandMesh()
    val leaves = LandMesh()
    val dark = landColor(0x4b392c)
    val light = landColor(0x8b6a49)
    val colors = listOf(0x2e5146, 0x4a6e58, 0x73874f, 0x91a350, 0x9da861, 0xb8ad59, 0x749a65, 0xc1a65d).map(::landColor)
    val rng = LandRandom(79542)
    val trunk = listOf(
        LandPoint(-2.57, -.064, -.59), LandPoint(-2.62, .36, -.62),
        LandPoint(-2.58, .86, -.78), LandPoint(-2.64, 1.38, -.81),
        LandPoint(-2.82, 2.05, -.86), LandPoint(-2.99, 2.66, -.98),
        LandPoint(-2.78, 3.24, -1.14), LandPoint(-3.06, 3.88, -1.34),
        LandPoint(-3.24, 4.53, -1.62)
    )
    tube(bark, trunk, { t -> .242 * (1.0 - t).pow(1.22) + .07 * exp(-t * 20.0) + .036 }, dark, light, 41, 56, .64, .045, fluted = true)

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
            canopy(crown, leaves, bark, outer + UP * rng.range(.06, .22),
                LandPoint(size, size * rng.range(.45, .79), size * rng.range(.64, 1.09)),
                colors, rng, 126, .064 + .018 * j)
        }
    }

    canopy(crown, leaves, bark, trunk.last() + UP * .14, LandPoint(1.15, .70, 1.17), colors, rng, 134, .16)

    val bough = listOf(trunk[4], LandPoint(-2.64, 2.51, -.18), LandPoint(-2.43, 2.96, .56),
        LandPoint(-1.74, 3.08, .93), LandPoint(-.84, 2.97, 1.17))
    tube(bark, bough, { t -> .098 * (1.0 - t).pow(1.18) + .006 },
        dark, light, 561, 10, .76, .072)
    for (i in 0..14) {
        val t = i / 14.0
        val side = if (i % 2 == 0) -1.0 else 1.0
        val base = LandPoint(-2.56 + 1.70 * t, 2.79 + .30 * sin(t * PI), .29 + .87 * t)
        val reach = LandPoint(rng.range(.25, .57), rng.range(-.26, -.11), side * rng.range(.15, .54))
        val fork = base + reach * .53
        spray(leaves, bark, base, reach, rng.range(-.33, -.12), rng.range(.115, .165),
            colors, .66 + .22 * t, .087 + .068 * t, rng, 7, true, visiblePetioles = true)
        spray(leaves, bark, fork, reach * .38 + LandPoint(-.19, -.13, .08 * side), -.13,
            rng.range(.076, .11), colors, .60 + .29 * t, .106 + .060 * t, rng, 5, true, visiblePetioles = true)
    }
    val lowerBranch = listOf(LandPoint(-2.81, 2.09, -.86), LandPoint(-2.56, 2.40, -.60),
        LandPoint(-2.15, 2.41, -.31), LandPoint(-1.71, 2.30, .20))
    tube(bark, lowerBranch, { t -> .046 * (1.0 - t) + .005 }, dark, light, 688, 8, .65, .065)
    for (i in 0..8) {
        val t = i / 8.0
        val side = if (i % 2 == 0) -1.0 else 1.0
        val base = LandPoint(-2.53 + .80 * t, 2.38 + .053 * sin(t * PI) - .085 * t, -.57 + .74 * t)
        val reach = LandPoint(rng.range(.17, .42), rng.range(-.12, -.04), side * rng.range(.10, .28))
        spray(leaves, bark, base, reach, rng.range(-.21, -.089), rng.range(.082, .12),
            colors, rng.range(.58, .89), .060 + .052 * t, rng, 5 + rng.index(2), true, visiblePetioles = true)
    }

    val fork = listOf(LandPoint(-2.60, 1.24, -.75), LandPoint(-2.51, 1.52, -.66),
        LandPoint(-2.39, 1.81, -.44), LandPoint(-2.14, 1.91, -.26), LandPoint(-1.87, 1.82, .028))
    tube(bark, fork, { t -> .099 * (1.0 - t).pow(1.38) + .006 },
        dark, light, 694, 12, .68, .071)
    tube(bark, listOf(fork[1], LandPoint(-2.47, 1.66, -.54), LandPoint(-2.41, 1.71, -.47)),
        { t -> .059 * (1.0 - t).pow(1.35) + .012 }, dark, light, 701, 10, .78, .023)
    for (i in 0..8) {
        val t = i / 8.0
        val side = if (i % 2 == 0) -1.0 else 1.0
        val base = LandPoint(-2.34 + .49 * t, 1.84 + sin(t * PI) * .083 - .025 * t, -.40 + .45 * t)
        val reach = LandPoint(rng.range(.095, .21), rng.range(-.097, -.026), side * rng.range(.099, .28))
        val drop = rng.range(-.27, -.13)
        spray(leaves, bark, base, reach, drop, rng.range(.072, .107), colors,
            rng.range(.57, .82), .075 + .064 * t, rng, 4 + rng.index(3), true, visiblePetioles = true)
    }

    val m = landMeshObject(group, bark, wind.material("Linden wood", true, bark = true), true)
    m.name = "Flared linden trunk and branch network"
    m.customDepthMaterial = wind.depth("Linden wood", true)
    val c = landMeshObject(group, crown, wind.material("Linden foliage", true, true), true)
    c.name = "Overlapping leaves inside the linden crown"
    c.customDepthMaterial = wind.depth("Linden foliage", true)
    val l = landMeshObject(group, leaves, wind.material("Linden leaves", true), true)
    l.name = "Individual linden leaves along the canopy edge"
    l.customDepthMaterial = wind.depth("Linden leaves", true)
}

private fun wisteria(group: dynamic, wind: MeadowWind) {
    val vines = LandMesh()
    val blossoms = LandMesh()
    val rng = LandRandom(53836)
    val stem = landColor(0x586343)
    val palette = listOf(0x364e42, 0x567256, 0x778d59, 0x9da260, 0xb0a764).map(::landColor)
    val violet = landColor(0x76638c)
    val lavender = landColor(0xb3a2c5)
    val cream = landColor(0xe8ddbc)
    val plum = landColor(0x695572)
    val eave = listOf(
        LandPoint(-1.83, .41, .797), LandPoint(-1.73, .26, .808), LandPoint(-1.60, .35, .821),
        LandPoint(-1.48, .45, .819), LandPoint(-1.32, .28, .822), LandPoint(-1.19, .34, .807),
        LandPoint(-1.03, .22, .807), LandPoint(-.98, .27, .765),
        LandPoint(1.31, .24, .804), LandPoint(1.46, .36, .797), LandPoint(1.57, .28, .807),
        LandPoint(1.71, .39, .804), LandPoint(1.85, .30, .778), LandPoint(1.95, .19, .66)
    )

    val header = listOf(
        LandPoint(-1.64, .58, -1.162), LandPoint(-1.52, .43, -1.194),
        LandPoint(-1.40, .33, -1.186), LandPoint(-1.23, .24, -1.192),
        LandPoint(.51, .27, -1.184), LandPoint(.64, .35, -1.180),
        LandPoint(.76, .54, -1.189), LandPoint(.86, .28, -1.184),
        LandPoint(1.48, .36, -1.200), LandPoint(1.63, .57, -1.159)
    )
    val hangers = eave + header
    val lastAtPosition = setOf(7, eave.lastIndex, eave.size + 3, eave.size + 7, hangers.lastIndex)
    for ((index, hanger) in hangers.withIndex()) {
        val baseHeight = if (index < eave.size) 2.208 else 2.087
        val behindSeat = index >= eave.size
        val root = LandPoint(hanger.x, baseHeight + rng.range(-.022, .035), hanger.z)
        val length = hanger.y
        val drift = if (behindSeat) rng.range(-.12, .025) else rng.range(-.105, .14)
        val lean = LandPoint(drift, -length, rng.range(.018, .075))
        val shade = if (index % 4 == 2 || index == 10) cream else lavender
        val dark = if (shade == cream) landColor(0xaaa77c) else violet
        val curve = LandPoint(rng.range(-.064, .045), 0.0, rng.range(.038, .069))
        var prior = root
        var priorBend = .015
        val nodes = (length * 31).toInt()
        val turn = rng.range(0.0, TAU)
        for (i in 1..nodes) {
            val t = i.toDouble() / nodes
            val anchor = root + lean * t + curve * sin(PI * t)
            val flex = .016 + .112 * t * t
            twig(vines, prior, anchor, stem, .0035 * (1.0 - .70 * t), priorBend, flex)
            prior = anchor
            priorBend = flex
            val count = if (t < .61) 4 else 3
            for (k in 0 until count) {
                val angle = turn + i * 1.17 + TAU * k / count + rng.range(-.28, .28)
                val radial = LandPoint(cos(angle), 0.0, sin(angle))
                val outward = rng.range(.033, .064) * (1.0 - .55 * t)
                val flower = anchor + radial * outward + UP * rng.range(-.017, .01)
                val side = UP.cross(radial)
                twig(vines, anchor, flower, stem, .0017, flex, flex)
                val petalColor = dark.mix(shade, rng.range(.44, .99)) * rng.range(.90, 1.10)
                val petalSize = rng.range(.033, .054) * (1.0 - .55 * t)
                val flag = (radial * .78 + UP * .58).unit()
                leaf(blossoms, flower, flag, side, petalSize, petalSize * .81, petalColor,
                    flex, .42, .46)
                for (sign in -1..1 step 2) {
                    val wing = (radial * .87 + side * (sign * .46) - UP * .34).unit()
                    leaf(blossoms, flower + radial * .006, wing, wing.cross(UP), petalSize * .91,
                        petalSize * .50, petalColor.mix(dark, .21), flex, .51, .37)
                }
                leaf(blossoms, flower, (radial * .76 - UP * .55).unit(), side,
                    petalSize * .66, petalSize * .32, petalColor.mix(plum, .28), flex, .45)
            }
        }

        val direction = if (behindSeat && hanger.x in .51..1.0 || index % 2 != 0) -1.0 else 1.0
        spray(vines, vines, root - UP * .03, LandPoint(direction * rng.range(.13, .26), -.072, .073),
            rng.range(-.13, -.041), rng.range(.055, .078), palette, rng.range(.47, .81),
            .041, rng, 3 + rng.index(3), false, visiblePetioles = true)
        if (index !in lastAtPosition) {
            val next = hangers[index + 1]
            val elbow = root + LandPoint((next.x - hanger.x) * .52, .031, .016)
            twig(vines, root, elbow, stem, .009, .017, .019)
            twig(vines, elbow, LandPoint(next.x, baseHeight, next.z), stem, .008, .019, .017)
        }
    }
    fun runner(points: List<LandPoint>, seed: Int, leaflets: Int, sideBias: Int) {
        tube(vines, points, { t -> .009 * (1.0 - t * .81) }, stem * .72, stem * 1.29, seed, 5, .45, .049)
        for (i in 0 until leaflets) {
            val t = (i + rng.range(.09, .88)) / leaflets
            val at = t * points.lastIndex
            val j = at.toInt()
            val u = at - j
            val branch = points[j] * (1.0 - u) + points[j + 1] * u
            val direction = if (sideBias != 0) sideBias.toDouble() else if (i % 3 != 1) -1.0 else 1.0
            val reach = LandPoint(direction * rng.range(.075, .17), rng.range(-.12, .09), rng.range(.025, .12))
            val flex = .015 + .033 * t
            spray(vines, vines, branch, reach, rng.range(-.075, .018), rng.range(.040, .069),
                palette, rng.range(.35, .82), flex, rng, 2 + rng.index(2), false, visiblePetioles = true)
            if (i % 3 == 2) {
                val curlRoot = branch + reach * .49
                val turn = rng.range(0.0, TAU)
                for (k in 0..1) {
                    val scale = rng.range(.65, 1.17)
                    val curl = List(6) { p ->
                        val v = p / 5.0
                        val r = (.047 - .031 * v) * scale
                        val a = turn + v * TAU * (1.16 + .16 * k)
                        curlRoot + LandPoint(cos(a) * r + direction * v * .035, -.041 * v + sin(a) * r, .019 * k + v * .073)
                    }
                    tube(vines, curl, { v -> .0021 * (1.0 - v * .70) }, stem, palette[2], seed + i * 2 + k, 4, .29, flex)
                }
            }
        }
    }

    runner(listOf(
        LandPoint(-1.86, .045, .53), LandPoint(-1.68, .37, .505), LandPoint(-1.51, .67, .496),
        LandPoint(-1.519, .96, .436), LandPoint(-1.57, 1.20, .491), LandPoint(-1.72, 1.44, .499),
        LandPoint(-1.65, 1.68, .512), LandPoint(-1.505, 1.90, .50), LandPoint(-1.42, 2.09, .473)
    ), 70, 17, 0)
    runner(listOf(
        LandPoint(-1.91, -.01, .45), LandPoint(-1.79, .38, .372), LandPoint(-1.73, .59, .504),
        LandPoint(-1.61, .89, .526), LandPoint(-1.53, 1.21, .485), LandPoint(-1.60, 1.46, .499)
    ), 75, 9, -1)
    runner(listOf(
        LandPoint(-1.72, .845, -1.143), LandPoint(-1.62, 1.08, -1.166),
        LandPoint(-1.53, 1.39, -1.151), LandPoint(-1.61, 1.68, -1.136), LandPoint(-1.51, 2.075, -1.178)
    ), 88, 10, -1)
    runner(listOf(
        LandPoint(.80, .89, -1.175), LandPoint(.81, 1.17, -1.17),
        LandPoint(.77, 1.48, -1.169), LandPoint(.84, 1.71, -1.172), LandPoint(.81, 1.92, -1.172),
        LandPoint(.681, 2.078, -1.183)
    ), 100, 10, -1)
    runner(listOf(
        LandPoint(1.72, .866, -1.169), LandPoint(1.53, 1.072, -1.174),
        LandPoint(1.55, 1.34, -1.181), LandPoint(1.58, 1.65, -1.171), LandPoint(1.68, 1.88, -1.161),
        LandPoint(1.53, 2.087, -1.17)
    ), 110, 8, 1)

    val foliage = landMeshObject(group, vines, wind.material("Wisteria vine", true), true)
    foliage.name = "Wisteria runners and leaflets"
    foliage.customDepthMaterial = wind.depth("Wisteria vine", true)
    val clusters = landMeshObject(group, blossoms, wind.material("Wisteria petals", true), true)
    clusters.name = "Ivory and lavender wisteria racemes"
    clusters.customDepthMaterial = wind.depth("Wisteria petals", true)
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
    val blush = landColor(0xc798a7)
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
        LandPoint(4.17, 1.20, -.32), LandPoint(-1.72, .67, -2.16), LandPoint(4.65, 1.45, 1.7),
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
        val species = when (i) {
            2, 6 -> 2
            1, 5 -> 1
            else -> 0
        }
        val pigment = when (species) {
            0 -> daisy
            1 -> buttercup
            else -> purple.mix(blush, if (i == 2) .42 else .16)
        }
        for (j in 0..6) {
            val turn = j * 2.399963 + rng.range(-.33, .29)
            val radius = sqrt(j / 6.0)
            val x = bunch.x + cos(turn) * radius * .16
            val z = roadEdge(x) + bunch.z + sin(turn) * radius * .13
            val height = bunch.y * rng.range(.81, 1.11) * (1.14 - radius * .40)
            flower(blooms, x, z, height, species, rng, pigment, center, grassStem)
        }
    }
    val towerFlowers = listOf(
        LandPoint(-1.74, .80, .620), LandPoint(-1.91, .68, .558),
        LandPoint(-1.57, .54, .591), LandPoint(-1.68, .63, .755),
        LandPoint(-1.97, .53, .698)
    )
    for ((i, plant) in towerFlowers.withIndex()) {
        val root = LandPoint(plant.x, landHeight(plant.x, plant.z) + .012, plant.z)
        val lean = LandPoint(rng.range(-.12, .098), plant.y, rng.range(-.038, .047))
        val flexible = .092
        val middle = root + lean * .57 - LandPoint(lean.x * .21, .0, .0)
        val crown = root + lean
        twig(blooms, root, middle, grassStem, .007, .0, .027)
        twig(blooms, middle, crown, grassStem, .0047, .027, flexible)
        for (k in 0..5) {
            val t = (k + .5) / 7.5
            val stalk = if (t < .57) root + (middle - root) * (t / .57)
                else middle + (crown - middle) * ((t - .57) / .43)
            val angle = k * 2.399963 + i
            val axis = LandPoint(cos(angle), rng.range(.15, .69), sin(angle)).unit()
            val length = rng.range(.078, .145) * (1.14 - .67 * t)
            leaf(blooms, stalk, axis, axis.cross(UP), length, length * .57,
                grassStem * rng.range(.74, 1.11), .059 * t, .35)
        }
        if (i < 3) {
            val pink = blush.mix(purple, i * .19)
            for (k in 0..8) {
                val t = .63 + k * .042
                val stemNode = middle + (crown - middle) * ((t - .57) / .43)
                val angle = k * 2.399963 + i * .73
                val radial = LandPoint(cos(angle), .0, sin(angle))
                val sideAxis = radial.cross(UP)
                val neck = stemNode + radial * (.037 - t * .012)
                val direction = (radial * .75 - UP * .50).unit()
                val cross = sideAxis.cross(direction)
                val flex = .107 * t * t
                val length = (.115 - t * .063) * rng.range(.86, 1.10)
                val throat = neck + direction * length
                val pigment = pink.mix(daisy, rng.range(.06, .31))
                twig(blooms, stemNode, neck, grassStem, .0028, flex, flex)
                val n = 7
                val collar = IntArray(n)
                val lip = IntArray(n)
                val centerBell = blooms.point(throat - direction * (length * .57), purple * .66, flex)
                for (j in 0 until n) {
                    val turn = j * TAU / n
                    val spread = sideAxis * cos(turn) + cross * sin(turn)
                    val shade = pigment * (.82 + .24 * cos(turn))
                    collar[j] = blooms.point(neck + spread * .008, shade.mix(purple, .43), flex)
                    lip[j] = blooms.point(throat + spread * (length * rng.range(.28, .41)), shade, flex)
                }
                for (j in 0 until n) {
                    val next = (j + 1) % n
                    blooms.quad(collar[j], collar[next], lip[next], lip[j])
                    blooms.triangle(centerBell, lip[j], lip[next])
                }
            }
        } else {
            for (k in 0..11) {
                val angle = k * 2.399963
                val radius = sqrt(k / 11.0) * .111
                val head = crown + LandPoint(cos(angle) * radius, .074 - radius * .31, sin(angle) * radius)
                twig(blooms, crown - UP * .055, head, grassStem, .0016, flexible, flexible)
                for (j in 0..5) {
                    val petal = angle + j * TAU / 6
                    val axis = LandPoint(cos(petal), .19, sin(petal)).unit()
                    leaf(blooms, head, axis, axis.cross(UP), rng.range(.008, .016),
                        .008, daisy * rng.range(.94, 1.10), flexible, .20, .33)
                }
            }
        }
    }
    val g = landMeshObject(group, meadow, wind.material("Meadow ribbon grasses", false))
    g.name = "Seeded meadow grasses and roadside tussocks"
    val f = landMeshObject(group, blooms, wind.material("Roadside wildflowers", false), true)
    f.name = "Daisies, buttercups and summer seedheads"
    f.customDepthMaterial = wind.depth("Roadside wildflowers", false)
}

private fun distantCrown(
    batch: LandMesh, summit: LandPoint, radius: Double,
    palette: List<LandColor>, seed: Int
) {
    val rng = LandRandom(seed)
    val turn = rng.range(-.29, .62)
    val spread = LandPoint(cos(turn), 0.0, sin(turn))
    val depth = spread.cross(UP)
    for (layer in 0..1) {
        for (i in -2..2) {
            val offset = i * radius * .235
            val base = summit + spread * offset + depth * (radius * (.18 * layer + rng.range(-.17, .15))) -
                UP * (radius * (.55 + .14 * abs(i) - .15 * layer))
            val rise = radius * rng.range(.76, 1.10) * (1.0 - .070 * abs(i))
            for (j in -2..2) {
                val angle = j * .31 + i * .14 + rng.range(-.13, .14)
                val axis = (UP * cos(angle) + spread * sin(angle) + depth * rng.range(-.23, .23)).unit()
                val side = depth.cross(axis).unit()
                val tint = (.13 + .21 * layer + rng.range(-.085, .23)).coerceIn(.0, 1.0)
                val color = palette[rng.index(2)].mix(palette[2 + rng.index(palette.size - 2)], tint)
                val size = rise * rng.range(.80, 1.21) * (1.0 - abs(j) * .08)
                val anchor = base + spread * (radius * .052 * j) + UP * (radius * rng.range(-.07, .11))
                leaf(batch, anchor, axis, side, size, radius * rng.range(.24, .39), color,
                    .042 + .007 * layer, .24, rng.range(.34, .48))
            }
        }
    }
}

private fun brush(group: dynamic, wind: MeadowWind) {
    val shapes = LandMesh()
    val tips = LandMesh()
    val trunks = LandMesh()
    val colors = listOf(0x2d5149, 0x4b6e58, 0x678859, 0x7f9857, 0x8ca162, 0xa3a367).map(::landColor)
    val close = listOf(
        LandPoint(-5.38, 1.0, -.8), LandPoint(-4.37, .90, -2.11), LandPoint(-3.94, .66, -1.89),
        LandPoint(-2.74, .75, -2.37), LandPoint(-1.58, .47, -3.27), LandPoint(-.65, .31, -4.2),
        LandPoint(2.18, .71, -2.41), LandPoint(2.99, .52, -1.83), LandPoint(3.91, 1.0, -2.60),
        LandPoint(4.71, .71, -3.05), LandPoint(1.79, .49, -4.63), LandPoint(.68, .36, -5.21),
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
            canopy(shapes, tips, trunks, p, LandPoint(r * 1.03, r * .80, r * .86), colors, rng, 71, .064)
            for (k in 0..1) {
                val side = LandPoint(cos(a + k + 1.7), .52 + .27 * k, sin(a + k + 1.7))
                val lobes = r * rng.range(.38, .49)
                canopy(shapes, tips, trunks, p + side * (r * .61), LandPoint(lobes, lobes * .84, lobes * 1.1),
                    colors, rng, 24, .065)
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
        canopy(shapes, tips, trunks, summit, LandPoint(r * rng.range(.89, 1.26), r * .85, r), farPalette, rng,
            if (z < -23.0) 5 else 18, .049)
        val side = direction.cross(UP)
        canopy(shapes, tips, trunks, summit + side * (.54 * r) + UP * (-.18 * r),
            LandPoint(r * .68, r * .70, r * .68), farPalette, rng, 6, .053)
        if (tree && i % 2 == 0) {
            canopy(shapes, tips, trunks, summit + side * (-.62 * r) - UP * (.12 * r),
                LandPoint(r * .68, r * .61, r * .75), farPalette, rng, 9, .054)
        }
        if (tree) distantCrown(shapes, summit, r, farPalette, 6070 + i)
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
        wisteria(group, wind)
        grassAndFlowers(group, wind)
        brush(group, wind)
        gravel(group)
    }

    fun sample(t: Double) {
        wind.time.value = t
    }
}
