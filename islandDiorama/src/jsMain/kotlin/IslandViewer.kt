package island

import kotlinx.browser.document
import kotlinx.browser.window
import org.w3c.dom.HTMLCanvasElement
import kotlin.math.PI
import kotlin.math.min

/** Colours that change between a dark presentation page and a light app shell. */
class ViewerTheme(val backdrop: Int, val rim: Int, val exposure: Double = 1.35) {
    companion object {
        val DARK = ViewerTheme(backdrop = 0x1d3a3f, rim = 0xd8fbf3)
        val LIGHT = ViewerTheme(backdrop = 0xefefed, rim = 0x8fc7bd, exposure = 1.25)
    }
}

/** What the viewer reports back to the page around it. */
class ViewerStatus(val triangles: Double, val fps: Int, val resolution: Double, val plantDensity: Double)

/**
 * The interactive island: renderer, orbit camera, lights, adaptive quality and the animation loop,
 * drawn into a canvas the host page owns. The canvas's CSS size decides the render size.
 *
 * @param dataBase URL folder holding `island.json`, `terrain.bin` and `static.bin`
 */
class IslandViewer(
    private val canvas: HTMLCanvasElement,
    private val theme: ViewerTheme = ViewerTheme.DARK,
    private val dataBase: String = "data",
    /** Camera distance for the isometric framing; closer suits a wide landscape stage. */
    private val isoDistance: Double = 50.0,
    private val onProgress: (Double) -> Unit = {},
    private val onReady: (ViewerStatus) -> Unit = {},
    private val onStatus: (ViewerStatus) -> Unit = {},
    private val onError: (Throwable) -> Unit = {},
) {
    private val renderer: dynamic = jsNew(THREE.WebGLRenderer, jsObj {
        this.canvas = canvas
        antialias = true
        powerPreference = "high-performance"
    })
    private val scene: dynamic = jsNew(THREE.Scene)
    private val camera: dynamic = jsNew(THREE.PerspectiveCamera, 22, 1, 1, 400)
    private val controls: dynamic = jsNew(OrbitControlsModule.OrbitControls, camera, canvas)
    private val target = vec3(0.0, 2.0, 0.0)
    private val isoDir = vec3(0.612, 0.5, 0.612).normalize()
    private val sun: dynamic = jsNew(THREE.DirectionalLight, 0xffe7c8, 3.8)
    private val maxDpr = min(window.devicePixelRatio, 1.5)
    private var dpr = min(maxDpr, 1.25)
    private var island: IslandScene? = null

    var paused = window.matchMedia("(prefers-reduced-motion: reduce)").matches
    var autoRotate: Boolean
        get() = controls.autoRotate as Boolean
        set(v) { controls.autoRotate = v }

    init {
        renderer.setPixelRatio(dpr)
        renderer.outputColorSpace = THREE.SRGBColorSpace
        renderer.toneMapping = THREE.AgXToneMapping
        renderer.toneMappingExposure = theme.exposure
        renderer.shadowMap.enabled = true
        renderer.shadowMap.type = THREE.PCFShadowMap
        renderer.shadowMap.autoUpdate = false   // the sun never moves: draw the shadow map once after loading
        renderer.setClearColor(theme.backdrop, 1)

        controls.enableDamping = true
        controls.dampingFactor = 0.07
        controls.minDistance = 14
        controls.maxDistance = 110
        controls.maxPolarAngle = PI * 0.62
        controls.autoRotateSpeed = 0.8
        isoView()

        scene.add(jsNew(THREE.HemisphereLight, 0xc9dfe9, 0x5a6646, 1.5))
        sun.castShadow = true
        sun.shadow.mapSize.set(2048, 2048)
        sun.shadow.camera.left = -10; sun.shadow.camera.right = 10
        sun.shadow.camera.top = 10; sun.shadow.camera.bottom = -10
        sun.shadow.camera.near = 1; sun.shadow.camera.far = 80
        sun.shadow.bias = -0.0003
        sun.shadow.normalBias = 0.03
        scene.add(sun)
        scene.add(sun.target)

        // follow the canvas's laid-out size, whatever the host page does with it
        val observer = js("ResizeObserver")
        jsNew(observer, { _: dynamic -> resize() }).observe(canvas)
        resize()
        load()
    }

    /** Frames the whole diorama from the render's isometric angle. */
    fun isoView() {
        camera.position.copy(target).addScaledVector(isoDir, isoDistance)
        controls.target.copy(target)
        controls.update()
    }

    private fun resize() {
        val w = canvas.clientWidth
        val h = canvas.clientHeight
        if (w == 0 || h == 0) return
        renderer.setSize(w, h, false)
        camera.aspect = w.toDouble() / h
        camera.fov = if (w < h) 32 else 22
        camera.updateProjectionMatrix()
    }

    private fun load() {
        IslandData.load(dataBase, onProgress).then { data ->
            val sd = vec3(data.manifest.sun_dir[0] as Double, data.manifest.sun_dir[1] as Double,
                data.manifest.sun_dir[2] as Double).normalize()
            sun.position.copy(sd).multiplyScalar(40).add(vec3(0.0, 1.0, 0.0))
            sun.target.position.set(0, 1, 0)
            val built = IslandScene(scene, data, theme.rim)
            built.build()
            island = built
            renderer.shadowMap.needsUpdate = true
            onReady(ViewerStatus(built.triangles, 0, dpr, 1.0))
            start(built)
            null
        }.catch { err -> onError(err) }
    }

    private fun start(built: IslandScene) {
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
                else if (density > 0.4) { density = maxOf(0.4, density - 0.2); built.setDensity(density) }
            } else if (avg < 0.0135) {
                if (density < 1) { density = minOf(1.0, density + 0.2); built.setDensity(density) }
                else if (dpr < maxDpr) next = minOf(maxDpr, dpr + 0.1)
            }
            if (next != dpr) { dpr = next; renderer.setPixelRatio(dpr); resize() }
            onStatus(ViewerStatus(built.triangles, (1 / avg).toInt(), dpr, density))
        }
        val tick: (Double) -> Unit = { ts ->
            timer.update(ts)
            val rawDt = timer.getDelta() as Double
            adapt(rawDt)
            if (!paused) simTime += min(rawDt, 0.05)
            timeUniform.value = simTime
            val frame = simTime * 30.0   // the Blender drivers count frames at 30 per second
            for (fn in built.animated) fn(frame)
            controls.update()
            renderer.render(scene, camera)
        }
        renderer.setAnimationLoop(tick)
        // don't spin the GPU while nobody is looking
        document.addEventListener("visibilitychange", {
            renderer.setAnimationLoop(if (document.asDynamic().hidden as Boolean) null else tick)
        })
    }
}
