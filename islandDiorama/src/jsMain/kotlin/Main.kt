import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.roundToInt

private const val FPS = 30.0   // the Blender drivers count frames at 30 per second
private val BACKDROP = 0x1d3a3f

private fun el(id: String) = document.getElementById(id) as HTMLElement

fun main() {
    val canvas = document.getElementById("stage") as HTMLCanvasElement
    val renderer = jsNew(THREE.WebGLRenderer, jsObj {
        this.canvas = canvas
        antialias = true
        powerPreference = "high-performance"
    })
    val maxDpr = min(window.devicePixelRatio, 1.5)
    var dpr = min(maxDpr, 1.25)
    renderer.setPixelRatio(dpr)
    renderer.outputColorSpace = THREE.SRGBColorSpace
    renderer.toneMapping = THREE.AgXToneMapping
    renderer.toneMappingExposure = 1.35
    renderer.shadowMap.enabled = true
    renderer.shadowMap.type = THREE.PCFShadowMap
    renderer.shadowMap.autoUpdate = false   // the sun never moves: draw the shadow map once after loading
    renderer.setClearColor(BACKDROP, 1)

    val scene = jsNew(THREE.Scene)
    val camera = jsNew(THREE.PerspectiveCamera, 22, 1, 1, 400)
    val controls = jsNew(OrbitControlsModule.OrbitControls, camera, canvas)
    controls.enableDamping = true
    controls.dampingFactor = 0.07
    controls.minDistance = 14
    controls.maxDistance = 110
    controls.maxPolarAngle = PI * 0.62
    controls.autoRotateSpeed = 0.8
    val target = vec3(0.0, 2.0, 0.0)
    val isoDir = vec3(0.612, 0.5, 0.612).normalize()
    fun isoView() {
        camera.position.copy(target).addScaledVector(isoDir, 50)
        controls.target.copy(target)
        controls.update()
    }
    isoView()

    scene.add(jsNew(THREE.HemisphereLight, 0xc9dfe9, 0x5a6646, 1.5))
    val sun = jsNew(THREE.DirectionalLight, 0xffe7c8, 3.8)
    sun.castShadow = true
    sun.shadow.mapSize.set(2048, 2048)
    sun.shadow.camera.left = -10; sun.shadow.camera.right = 10
    sun.shadow.camera.top = 10; sun.shadow.camera.bottom = -10
    sun.shadow.camera.near = 1; sun.shadow.camera.far = 80
    sun.shadow.bias = -0.0003
    sun.shadow.normalBias = 0.03
    scene.add(sun)
    scene.add(sun.target)

    fun resize() {
        val w = canvas.clientWidth
        val h = canvas.clientHeight
        renderer.setSize(w, h, false)
        camera.aspect = w.toDouble() / h
        camera.fov = if (w < h) 32 else 22
        camera.updateProjectionMatrix()
    }
    window.addEventListener("resize", { resize() })
    resize()

    var paused = window.matchMedia("(prefers-reduced-motion: reduce)").matches
    el("btn-pause").setAttribute("aria-pressed", paused.toString())
    el("btn-reset").addEventListener("click", {
        controls.autoRotate = false
        el("btn-orbit").setAttribute("aria-pressed", "false")
        isoView()
    })
    el("btn-orbit").addEventListener("click", {
        controls.autoRotate = !(controls.autoRotate as Boolean)
        el("btn-orbit").setAttribute("aria-pressed", controls.autoRotate.toString())
    })
    el("btn-pause").addEventListener("click", {
        paused = !paused
        el("btn-pause").setAttribute("aria-pressed", paused.toString())
    })

    IslandData.load("data") { p ->
        val pct = (p * 100).roundToInt()
        el("loadtext").textContent = "Loading island · $pct%"
        el("loadbar").style.width = "$pct%"
    }.then { data ->
        val sd = vec3(data.manifest.sun_dir[0] as Double, data.manifest.sun_dir[1] as Double,
            data.manifest.sun_dir[2] as Double).normalize()
        sun.position.copy(sd).multiplyScalar(40).add(vec3(0.0, 1.0, 0.0))
        sun.target.position.set(0, 1, 0)

        val island = IslandScene(scene, data)
        island.build()
        renderer.shadowMap.needsUpdate = true
        el("loading").hidden = true
        val baseStats = "${(island.triangles / 1e6).asDynamic().toFixed(1)}M triangles"
        el("stats").textContent = baseStats

        // adaptive quality: hold ~60 fps by trading pixels first, then ground-cover density
        val timer = jsNew(THREE.Timer)
        timer.connect(document)   // hidden-tab time is not counted as one giant frame
        var simTime = 0.0
        var ftSum = 0.0
        var ftN = 0
        var density = 1.0
        fun adapt(rawDt: Double) {
            ftSum += rawDt; ftN++
            if (ftN < 45) return
            val avg = ftSum / ftN
            ftSum = 0.0; ftN = 0
            var next = dpr
            if (avg > 0.024) {
                if (dpr > 0.75) next = maxOf(0.75, dpr - 0.15)
                else if (density > 0.4) { density = maxOf(0.4, density - 0.2); island.setDensity(density) }
            } else if (avg < 0.0135) {
                if (density < 1) { density = minOf(1.0, density + 0.2); island.setDensity(density) }
                else if (dpr < maxDpr) next = minOf(maxDpr, dpr + 0.1)
            }
            if (next != dpr) { dpr = next; renderer.setPixelRatio(dpr); resize() }
            el("stats").textContent = "$baseStats · ${(1 / avg).roundToInt()} fps · ${(dpr * 100).roundToInt()}% res" +
                (if (density < 1) " · ${(density * 100).roundToInt()}% plants" else "")
        }

        val tick: (Double) -> Unit = { ts ->
            timer.update(ts)
            val rawDt = timer.getDelta() as Double
            adapt(rawDt)
            if (!paused) simTime += min(rawDt, 0.05)
            timeUniform.value = simTime
            val frame = simTime * FPS
            for (fn in island.animated) fn(frame)
            controls.update()
            renderer.render(scene, camera)
        }
        renderer.setAnimationLoop(tick)
        // don't spin the GPU while nobody is looking
        document.addEventListener("visibilitychange", {
            renderer.setAnimationLoop(if (document.asDynamic().hidden as Boolean) null else tick)
        })
        null
    }.catch { err ->
        console.error(err)
        el("loadtext").textContent = "The island could not load (${err.message}). Reload the page to try again."
        el("loadtext").classList.add("error")
    }
}
