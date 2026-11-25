import kotlin.math.pow

val busStopFormat = FilmFormat(1920, 1080, 60, 300)

class BusStopShot : FilmShot {
    override val format = busStopFormat
    override val scene: dynamic = make(three.Scene)
    override val camera: dynamic = make(three.PerspectiveCamera, 34.5, format.aspectRatio, 0.08, 104.0)
    override var focusDistance = 6.0
        private set

    private val environment = Environment(scene)
    private val characters = Characters(scene)
    private val atmosphere = Atmosphere(scene)
    private val target = vec(0.0, 0.0, 0.0)
    private val focus = vec(-0.04, 1.0, 0.04)

    init {
        scene.fog = make(three.FogExp2, 0xc6dcca, 0.027)

        val skylight = make(three.HemisphereLight, 0xe9f2ed, 0x798762, 1.45)
        scene.add(skylight)

        val sun = make(three.DirectionalLight, 0xffd9a3, 2.74)
        sun.position.set(-4.2, 5.15, 7.6)
        sun.target.position.set(-0.3, 0.45, -0.35)
        sun.castShadow = true
        sun.shadow.mapSize.set(2048, 2048)
        sun.shadow.camera.left = -6.2
        sun.shadow.camera.right = 6.2
        sun.shadow.camera.top = 6.2
        sun.shadow.camera.bottom = -6.2
        sun.shadow.camera.near = 1.0
        sun.shadow.camera.far = 22.0
        sun.shadow.normalBias = 0.022
        sun.shadow.bias = -0.00015
        sun.shadow.radius = 2.9
        scene.add(sun)
        scene.add(sun.target)

        val bounce = make(three.DirectionalLight, 0xedf0ff, 0.63)
        bounce.position.set(2.2, 2.05, 6.0)
        scene.add(bounce)

        val reflectedMeadow = make(three.DirectionalLight, 0xdde1ad, 0.24)
        reflectedMeadow.position.set(1.5, -1.5, 4.0)
        scene.add(reflectedMeadow)
    }

    override fun sample(time: Double) {
        val t = time.coerceIn(0.0, format.duration)
        val u = t / format.duration
        val ease = (u * u * (3.0 - 2.0 * u)).pow(1.75)
        val glide = 0.13 * u + 0.87 * ease
        camera.position.set(4.20 - 2.0 * glide, 1.83 - 0.43 * glide, 5.65 - 1.53 * glide)
        target.set(-0.14 + 0.15 * glide, 1.27 - 0.14 * glide, -0.03 + 0.05 * glide)
        camera.lookAt(target)
        camera.updateMatrixWorld()
        val focusInView = focus.clone().applyMatrix4(camera.matrixWorldInverse)
        focusDistance = -(focusInView.z as Double)

        atmosphere.sample(t)
        environment.sample(t)
        characters.sample(t)
    }
}
