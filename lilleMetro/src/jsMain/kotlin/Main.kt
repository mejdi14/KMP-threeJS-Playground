import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import kotlin.js.Promise
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

private enum class Mood(
    val id: String,
    val label: String,
    val bgHex: Int,
    val sunHex: Int,
    val sunIntensity: Double,
    val sunPos: Triple<Double, Double, Double>,
    val hemiSky: Int,
    val hemiGround: Int,
    val hemiIntensity: Double,
    val envIntensity: Double,
    val lampIntensity: Double,
    val exposure: Double,
    val emissiveBoost: Double,
) {
    DAYLIGHT(
        id = "daylight",
        label = "☀️ Daylight",
        bgHex = 0xbfe3dd,
        sunHex = 0xfff5e4,
        sunIntensity = 2.35,
        sunPos = Triple(22.0, 28.0, 18.0),
        hemiSky = 0xdff5ff,
        hemiGround = 0x8d7f71,
        hemiIntensity = 0.85,
        envIntensity = 1.0,
        lampIntensity = 0.15,
        exposure = 1.06,
        emissiveBoost = 0.25,
    ),
    GOLDEN(
        id = "golden",
        label = "🌅 Golden Hour",
        bgHex = 0xeec19a,
        sunHex = 0xff9a48,
        sunIntensity = 2.75,
        sunPos = Triple(-24.0, 10.5, 16.0),
        hemiSky = 0xffcfa2,
        hemiGround = 0x5c463d,
        hemiIntensity = 0.70,
        envIntensity = 0.62,
        lampIntensity = 1.8,
        exposure = 1.04,
        emissiveBoost = 1.35,
    ),
    DUSK(
        id = "dusk",
        label = "🌙 Dusk",
        bgHex = 0x1a263f,
        sunHex = 0x6b88c9,
        sunIntensity = 0.65,
        sunPos = Triple(-18.0, 18.0, 14.0),
        hemiSky = 0x3b4f7a,
        hemiGround = 0x1a1d28,
        hemiIntensity = 0.48,
        envIntensity = 0.22,
        lampIntensity = 5.5,
        exposure = 1.02,
        emissiveBoost = 2.6,
    ),
}

private data class CamPreset(
    val label: String,
    val pos: Triple<Double, Double, Double>,
    val target: Triple<Double, Double, Double>,
)

private val CAM_PRESETS = listOf(
    CamPreset("🎥 Overview", Triple(34.5, 25.0, 34.5), Triple(0.4, 7.2, 0.0)),
    CamPreset("🚉 Station", Triple(22.5, 10.5, 13.5), Triple(9.0, 5.8, -0.6)),
    CamPreset("☕ Corner", Triple(14.5, 7.8, 21.5), Triple(1.5, 3.6, 5.0)),
    CamPreset("🏰 Beffroi", Triple(-32.0, 23.0, -31.0), Triple(0.0, 7.2, 0.0)),
)

// Exact locked Concept D rounded-rectangle elevated viaduct spline (matching diorama_core.py)
private const val TRACK_HX = 8.6
private const val TRACK_HY = 8.6
private const val TRACK_R = 4.2
private const val TRACK_DECK_Y = 4.85
private const val CAR_SPACING = 3.60

private data class TrackSample(val x: Double, val z: Double, val yaw: Double)

private fun trackLoopLength(): Double {
    val sx = 2.0 * (TRACK_HX - TRACK_R)
    val sy = 2.0 * (TRACK_HY - TRACK_R)
    return 2.0 * sx + 2.0 * sy + 2.0 * PI * TRACK_R
}

/**
 * Sample (Three.js X, Three.js Z, yaw around +Y) along the CCW rounded-rectangle viaduct loop.
 * Blender (bx, by) maps to Three.js (x = bx, z = -by).
 */
private fun sampleTrackLoop(sDist: Double): TrackSample {
    val hx = TRACK_HX
    val hy = TRACK_HY
    val r = TRACK_R
    val sx = 2.0 * (hx - r)
    val sy = 2.0 * (hy - r)
    val arc = 0.5 * PI * r
    val total = 2.0 * sx + 2.0 * sy + 4.0 * arc
    var s = sDist % total
    if (s < 0.0) s += total
    val cx = hx - r
    val cy = hy - r

    fun line(x0: Double, y0: Double, x1: Double, y1: Double, u: Double): TrackSample {
        val bx = x0 + (x1 - x0) * u
        val by = y0 + (y1 - y0) * u
        val tx = x1 - x0
        val ty = y1 - y0
        val len = sqrt(tx * tx + ty * ty).coerceAtLeast(1e-6)
        return TrackSample(bx, -by, atan2(ty / len, tx / len))
    }

    fun arcSeg(ox: Double, oy: Double, a0: Double, a1: Double, u: Double): TrackSample {
        val a = a0 + (a1 - a0) * u
        val bx = ox + r * cos(a)
        val by = oy + r * sin(a)
        val tx = -sin(a)
        val ty = cos(a)
        return TrackSample(bx, -by, atan2(ty, tx))
    }

    var acc = 0.0
    if (s <= acc + sy) return line(hx, -cy, hx, cy, (s - acc) / sy)
    acc += sy
    if (s <= acc + arc) return arcSeg(cx, cy, 0.0, PI * 0.5, (s - acc) / arc)
    acc += arc
    if (s <= acc + sx) return line(cx, hy, -cx, hy, (s - acc) / sx)
    acc += sx
    if (s <= acc + arc) return arcSeg(-cx, cy, PI * 0.5, PI, (s - acc) / arc)
    acc += arc
    if (s <= acc + sy) return line(-hx, cy, -hx, -cy, (s - acc) / sy)
    acc += sy
    if (s <= acc + arc) return arcSeg(-cx, -cy, PI, PI * 1.5, (s - acc) / arc)
    acc += arc
    if (s <= acc + sx) return line(-cx, -hy, cx, -hy, (s - acc) / sx)
    acc += sx
    return arcSeg(cx, -cy, PI * 1.5, PI * 2.0, ((s - acc) / arc).coerceIn(0.0, 1.0))
}

fun main() {
    window.addEventListener("DOMContentLoaded", { boot() })
    if (document.readyState.toString() != "loading") {
        boot()
    }
}

private var booted = false

private fun boot() {
    if (booted) return
    booted = true

    val root = document.getElementById("canvas-root") as? HTMLElement ?: return
    val loadingEl = document.getElementById("loading-overlay") as? HTMLElement
    val btnMood = document.getElementById("btn-mood") as? HTMLButtonElement
    val btnPlay = document.getElementById("btn-play") as? HTMLButtonElement
    val btnCam = document.getElementById("btn-cam") as? HTMLButtonElement

    val width = window.innerWidth
    val height = window.innerHeight

    val renderer = jsNew(THREE.WebGLRenderer, jsObj {
        antialias = true
        powerPreference = "high-performance"
    })
    renderer.setPixelRatio(window.devicePixelRatio.coerceAtMost(2.0))
    renderer.setSize(width, height)
    renderer.shadowMap.enabled = true
    renderer.shadowMap.type = THREE.PCFSoftShadowMap
    renderer.toneMapping = THREE.ACESFilmicToneMapping
    renderer.toneMappingExposure = Mood.DAYLIGHT.exposure
    root.appendChild(renderer.domElement)

    val scene = jsNew(THREE.Scene)
    scene.background = color(Mood.DAYLIGHT.bgHex)

    // Soft studio IBL matching Three.js Littlest Tokyo (RoomEnvironment)
    val pmrem = jsNew(THREE.PMREMGenerator, renderer)
    val envTex = pmrem.fromScene(jsNew(RoomEnvironmentModule.RoomEnvironment), 0.04).texture
    scene.environment = envTex
    pmrem.dispose()

    val camera = jsNew(THREE.PerspectiveCamera, 36.0, width.toDouble() / height.toDouble(), 0.25, 160.0)
    val initPreset = CAM_PRESETS[0]
    camera.position.set(initPreset.pos.first, initPreset.pos.second, initPreset.pos.third)

    val controls = jsNew(OrbitControlsModule.OrbitControls, camera, renderer.domElement)
    controls.target.set(initPreset.target.first, initPreset.target.second, initPreset.target.third)
    controls.enableDamping = true
    controls.dampingFactor = 0.06
    controls.minDistance = 9.0
    controls.maxDistance = 58.0
    controls.maxPolarAngle = PI * 0.49
    controls.update()

    // Lights
    val hemiLight = jsNew(THREE.HemisphereLight, Mood.DAYLIGHT.hemiSky, Mood.DAYLIGHT.hemiGround, Mood.DAYLIGHT.hemiIntensity)
    scene.add(hemiLight)

    val sunLight = jsNew(THREE.DirectionalLight, Mood.DAYLIGHT.sunHex, Mood.DAYLIGHT.sunIntensity)
    sunLight.position.set(Mood.DAYLIGHT.sunPos.first, Mood.DAYLIGHT.sunPos.second, Mood.DAYLIGHT.sunPos.third)
    sunLight.castShadow = true
    sunLight.shadow.mapSize.width = 2048
    sunLight.shadow.mapSize.height = 2048
    sunLight.shadow.camera.near = 4.0
    sunLight.shadow.camera.far = 78.0
    sunLight.shadow.camera.left = -18.0
    sunLight.shadow.camera.right = 18.0
    sunLight.shadow.camera.top = 18.0
    sunLight.shadow.camera.bottom = -18.0
    sunLight.shadow.bias = -0.0005
    scene.add(sunLight)

    // Practical warm lights (glow up in Golden Hour & Dusk!)
    val practicalLights = mutableListOf<dynamic>()
    val lightCoords = listOf(
        Triple(10.2, 6.8, -0.4),   // Quatre Cantons platform gallery
        Triple(4.6, 3.2, 5.2),     // Corner Estaminet / Café terrace
        Triple(-2.9, 2.8, 9.6),    // Friterie kiosk under viaduct
        Triple(-4.2, 12.2, 0.2),   // Beffroi clock tower accent
    )
    for ((lx, ly, lz) in lightCoords) {
        val pl = jsNew(THREE.PointLight, 0xffd088, Mood.DAYLIGHT.lampIntensity, 14.0, 1.5)
        pl.position.set(lx, ly, lz)
        scene.add(pl)
        practicalLights.add(pl)
    }

    // Soft floating miniature cotton clouds drifting above the Beffroi
    val cloudGroup = jsNew(THREE.Group)
    val cloudMat = jsNew(THREE.MeshStandardMaterial, jsObj {
        color = 0xffffff
        roughness = 0.92
        metalness = 0.0
    })
    val cloudGeo = jsNew(THREE.IcosahedronGeometry, 1.0, 2)
    val clouds = mutableListOf<Pair<dynamic, Double>>()
    val cloudSpecs = listOf(
        Pair(Triple(-8.5, 19.2, -6.5), 1.05),
        Pair(Triple(6.5, 17.6, -5.8), 0.85),
        Pair(Triple(0.0, 20.6, -8.5), 0.92),
    )
    for ((idx, spec) in cloudSpecs.withIndex()) {
        val (pos, sc) = spec
        val c = jsNew(THREE.Group)
        val puffs = listOf(
            Pair(Triple(0.0, 0.0, 0.0), 1.0),
            Pair(Triple(0.85, -0.1, 0.1), 0.72),
            Pair(Triple(-0.8, -0.12, -0.05), 0.68),
            Pair(Triple(0.25, 0.32, -0.1), 0.62),
        )
        for ((pp, psc) in puffs) {
            val m = jsNew(THREE.Mesh, cloudGeo, cloudMat)
            m.position.set(pp.first, pp.second, pp.third)
            m.scale.set(psc * 1.15, psc * 0.72, psc * 0.85)
            c.add(m)
        }
        c.position.set(pos.first, pos.second, pos.third)
        c.scale.setScalar(sc)
        cloudGroup.add(c)
        clouds.add(Pair(c, idx * 2.1))
    }
    scene.add(cloudGroup)

    // Dynamic scene handles populated after GLB load
    val bakedEmissiveMaterials = mutableListOf<Pair<dynamic, Double>>()
    val psdLeftLeaves = mutableListOf<Pair<dynamic, Double>>()
    val psdRightLeaves = mutableListOf<Pair<dynamic, Double>>()
    var carLead: dynamic = null
    var carTrail: dynamic = null

    fun applyMood(mood: Mood) {
        scene.background = color(mood.bgHex)
        document.body?.style?.background = "#" + mood.bgHex.toString(16).padStart(6, '0')
        sunLight.color.setHex(mood.sunHex)
        sunLight.intensity = mood.sunIntensity
        sunLight.position.set(mood.sunPos.first, mood.sunPos.second, mood.sunPos.third)
        hemiLight.color.setHex(mood.hemiSky)
        hemiLight.groundColor.setHex(mood.hemiGround)
        hemiLight.intensity = mood.hemiIntensity
        renderer.toneMappingExposure = mood.exposure
        scene.environmentIntensity = mood.envIntensity
        for (pl in practicalLights) {
            pl.intensity = mood.lampIntensity
        }
        for ((mat, baseStr) in bakedEmissiveMaterials) {
            mat.emissiveIntensity = baseStr * mood.emissiveBoost
        }
        btnMood?.textContent = mood.label
    }

    var moodIdx = 0
    var playing = true
    var camIdx = 0
    var camLerp = 1.0
    val camFromPos = vec3(0.0, 0.0, 0.0)
    val camToPos = vec3(0.0, 0.0, 0.0)
    val camFromTgt = vec3(0.0, 0.0, 0.0)
    val camToTgt = vec3(0.0, 0.0, 0.0)

    fun switchToCam(idx: Int, instant: Boolean = false) {
        camIdx = idx.mod(CAM_PRESETS.size)
        val p = CAM_PRESETS[camIdx]
        if (instant) {
            camera.position.set(p.pos.first, p.pos.second, p.pos.third)
            controls.target.set(p.target.first, p.target.second, p.target.third)
            camLerp = 1.0
            controls.update()
        } else {
            camFromPos.copy(camera.position)
            camFromTgt.copy(controls.target)
            camToPos.set(p.pos.first, p.pos.second, p.pos.third)
            camToTgt.set(p.target.first, p.target.second, p.target.third)
            camLerp = 0.0
        }
        btnCam?.textContent = p.label
    }

    btnMood?.addEventListener("click", {
        moodIdx = (moodIdx + 1) % Mood.entries.size
        applyMood(Mood.entries[moodIdx])
    })

    btnPlay?.addEventListener("click", {
        playing = !playing
        btnPlay.textContent = if (playing) "⏸ Pause" else "▶ Play"
    })

    btnCam?.addEventListener("click", {
        switchToCam(camIdx + 1, instant = false)
    })

    // Expose clean debug hooks for automated browser verification
    window.asDynamic().__lilleDebug = jsObj {
        setMood = { name: String ->
            val found = Mood.entries.indexOfFirst { it.id == name.lowercase() }
            if (found >= 0) {
                moodIdx = found
                applyMood(Mood.entries[moodIdx])
            }
        }
        setCam = { idx: Int -> switchToCam(idx, instant = true) }
        setPlaying = { p: Boolean ->
            playing = p
            btnPlay?.textContent = if (playing) "⏸ Pause" else "▶ Play"
        }
    }

    fun registerBakedEmissive(m: dynamic) {
        if (m == null) return
        val mName = (m.name as? String) ?: ""
        if (mName.endsWith("_Baked") && m.emissiveMap != null) {
            bakedEmissiveMaterials.add(Pair(m, 1.0))
        }
    }

    // Load Blender-exported baked GLBs
    Promise.all(
        arrayOf(
            loadGlb("models/lille_station_diorama.glb"),
            loadGlb("models/val208_metro.glb"),
        )
    ).then { results ->
        val stationGltf = results[0]
        val trainGltf = results[1]

        val stationScene = stationGltf.scene
        stationScene.traverse { obj: dynamic ->
            if (obj.isMesh == true) {
                obj.castShadow = true
                obj.receiveShadow = true
                val mat: dynamic = obj.material
                if (mat != null) {
                    val mName = (mat.name as? String) ?: ""
                    if (mName == "M_PSD_Glass") {
                        mat.transparent = true
                        mat.opacity = 0.45
                        mat.depthWrite = false
                        obj.castShadow = false
                    }
                    registerBakedEmissive(mat)
                }
            }
            val n = (obj.name as? String) ?: ""
            if (n.startsWith("PSD_Door_L")) {
                psdLeftLeaves.add(Pair(obj, (obj.position.z as Double)))
            } else if (n.startsWith("PSD_Door_R")) {
                psdRightLeaves.add(Pair(obj, (obj.position.z as Double)))
            }
        }
        scene.add(stationScene)

        val metroScene = trainGltf.scene
        metroScene.traverse { obj: dynamic ->
            if (obj.isMesh == true) {
                obj.castShadow = true
                obj.receiveShadow = true
                registerBakedEmissive(obj.material)
            }
            val n = (obj.name as? String) ?: ""
            if (n == "VAL208_Car_Lead") carLead = obj
            if (n == "VAL208_Car_Trail") carTrail = obj
        }
        scene.add(metroScene)

        applyMood(Mood.DAYLIGHT)
        loadingEl?.classList?.add("hidden")
    }.catch { err ->
        console.error("Failed to load Lille Metro GLBs:", err)
        loadingEl?.textContent = "Failed to load 3D models. Check console."
    }

    window.addEventListener("resize", {
        val w = window.innerWidth
        val h = window.innerHeight
        camera.aspect = w.toDouble() / h.toDouble()
        camera.updateProjectionMatrix()
        renderer.setSize(w, h)
    })

    // Smooth 18-second continuous viaduct loop + station stop & PSD door cycle
    val loopLen = trackLoopLength()
    val stationStopS = 4.8 + CAR_SPACING * 0.5 // Lead car stop inside Quatre Cantons station
    val cycleDuration = 18.0
    val cruiseDuration = 12.5
    // Start around 9.4s so the VAL 208 is curving across the front-left viaduct heading into the station!
    var simTime = 9.4
    var lastTs = 0.0

    fun smoothstep(t: Double): Double = t * t * (3.0 - 2.0 * t)
    fun easeInOutCubic(t: Double): Double =
        if (t < 0.5) 4.0 * t * t * t else 1.0 - (-2.0 * t + 2.0).pow(3.0) / 2.0

    fun animate(ts: Double) {
        window.requestAnimationFrame(::animate)
        val dt = if (lastTs == 0.0) 0.016 else ((ts - lastTs) / 1000.0).coerceIn(0.0, 0.05)
        lastTs = ts

        if (playing) {
            simTime += dt
        }

        // Smooth camera preset glide
        if (camLerp < 1.0) {
            camLerp = (camLerp + dt * 1.8).coerceAtMost(1.0)
            val s = smoothstep(camLerp)
            camera.position.lerpVectors(camFromPos, camToPos, s)
            controls.target.lerpVectors(camFromTgt, camToTgt, s)
        }

        // 1. Continuous loop travel (0..12.5s) -> Station dwell & PSD boarding (12.5..18.0s)
        val t = simTime % cycleDuration
        val sLead = if (t < cruiseDuration) {
            val u = easeInOutCubic(t / cruiseDuration)
            stationStopS + u * loopLen
        } else {
            stationStopS
        }
        val sTrail = sLead - CAR_SPACING

        if (carLead != null) {
            val p = sampleTrackLoop(sLead)
            carLead.position.set(p.x, TRACK_DECK_Y, p.z)
            carLead.rotation.y = p.yaw
        }
        if (carTrail != null) {
            val p = sampleTrackLoop(sTrail)
            carTrail.position.set(p.x, TRACK_DECK_Y, p.z)
            carTrail.rotation.y = p.yaw
        }

        // 2. Animated Platform Screen Doors synchronized with station dwell (12.5..18.0s)
        val doorOpen = when {
            t in 12.9..13.7 -> smoothstep((t - 12.9) / 0.8)
            t in 13.7..16.6 -> 1.0
            t in 16.6..17.4 -> 1.0 - smoothstep((t - 16.6) / 0.8)
            else -> 0.0
        }
        val slideOffset = doorOpen * 0.34
        for ((leaf, baseZ) in psdLeftLeaves) {
            leaf.position.z = baseZ + slideOffset
        }
        for ((leaf, baseZ) in psdRightLeaves) {
            leaf.position.z = baseZ - slideOffset
        }

        // 3. Gentle cloud drift above the Beffroi
        val wallSec = ts * 0.001
        for ((cloud, phase) in clouds) {
            val nx = (cloud.position.x as Double) + dt * 0.18
            cloud.position.x = if (nx > 13.0) -13.0 else nx
            cloud.position.y = (cloud.position.y as Double) + sin(wallSec * 0.65 + phase) * 0.0015
        }

        controls.update()
        renderer.render(scene, camera)
    }

    window.requestAnimationFrame(::animate)
}
