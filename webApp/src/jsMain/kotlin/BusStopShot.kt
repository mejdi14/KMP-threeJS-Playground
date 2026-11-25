import kotlin.math.pow

val busStopFormat = FilmFormat(1920, 1080, 60, 300)

class BusStopShot : FilmShot {
    override val format = busStopFormat
    override val scene: dynamic = make(three.Scene)
    override val camera: dynamic = make(three.PerspectiveCamera, 32.0, format.aspectRatio, 0.08, 104.0)
    override var focusDistance = 6.0
        private set

    private val environment = Environment(scene)
    private val characters = Characters(scene)
    private val atmosphere = Atmosphere(scene)
    private val target = vec(0.0, 0.0, 0.0)
    private val focus = vec(-0.04, 1.0, 0.04)

    init {
        scene.fog = make(three.FogExp2, 0xb8d7da, 0.023)

        val skylight = make(three.HemisphereLight, 0xdce9ff, 0xb09886, 1.49)
        scene.add(skylight)

        val sun = make(three.DirectionalLight, 0xffe4b3, 3.38)
        sun.position.set(-5.6, 4.1, 3.1)
        sun.target.position.set(-0.3, 0.45, -0.35)
        sun.castShadow = true
        sun.shadow.mapSize.set(2048, 2048)
        sun.shadow.camera.left = -6.2
        sun.shadow.camera.right = 6.2
        sun.shadow.camera.top = 6.2
        sun.shadow.camera.bottom = -6.2
        sun.shadow.camera.near = 1.0
        sun.shadow.camera.far = 22.0
        sun.shadow.normalBias = 0.008
        sun.shadow.bias = -0.00015
        sun.shadow.radius = 2.9
        scene.add(sun)
        scene.add(sun.target)

        val bounce = make(three.DirectionalLight, 0xf8efed, 0.46)
        bounce.position.set(2.2, 2.05, 6.0)
        scene.add(bounce)

        val reflectedMeadow = make(three.DirectionalLight, 0xf8cfad, 0.19)
        reflectedMeadow.position.set(1.5, -1.5, 4.0)
        scene.add(reflectedMeadow)
    }

    override fun sample(time: Double) {
        val t = time.coerceIn(0.0, format.duration)
        val u = t / format.duration
        val ease = (u * u * (3.0 - 2.0 * u)).pow(1.75)
        val glide = 0.13 * u + 0.87 * ease
        camera.position.set(3.40 - 2.12 * glide, 1.52 - 0.36 * glide, 5.55 - 2.30 * glide)
        target.set(0.18 - 0.25 * glide, 1.24 - 0.128 * glide, -0.09 + 0.13 * glide)
        camera.lookAt(target)
        camera.updateMatrixWorld()
        val focusInView = focus.clone().applyMatrix4(camera.matrixWorldInverse)
        focusDistance = -(focusInView.z as Double)

        atmosphere.sample(t)
        environment.sample(t)
        characters.sample(t)
    }
}
