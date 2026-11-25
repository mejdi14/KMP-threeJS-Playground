import kotlin.random.Random

private const val SKY_VERTEX = """
varying vec3 vDirection;

void main() {
    vDirection = position;
    vec4 clip = projectionMatrix * vec4(mat3(viewMatrix) * position, 1.);
    gl_Position = clip.xyww;
}
"""

private const val SKY_FRAGMENT = """
uniform float uTime;
uniform vec3 uZenith;
uniform vec3 uHorizon;
uniform vec3 uCloudLit;
uniform vec3 uCloudShade;
uniform vec3 uSun;
varying vec3 vDirection;

float hash(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(.1031, .1079, .0973));
    q += dot(q, q.yzx + 31.32);
    return fract((q.x + q.y) * q.z);
}

float noise(vec2 p) {
    vec2 i = floor(p);
    vec2 f = fract(p);
    f = f * f * (3. - 2. * f);
    return mix(mix(hash(i), hash(i + vec2(1., 0.)), f.x),
               mix(hash(i + vec2(0., 1.)), hash(i + vec2(1., 1.)), f.x), f.y);
}

float paperCloud(vec2 p) {
    mat2 turn = mat2(.91, .42, -.42, .91);
    float value = .53 * noise(p);
    p = turn * p * 2.1 + 3.2;
    value += .25 * noise(p);
    p = turn * p * 2.3;
    value += .13 * noise(p) + .061 * noise(p * 2.4);
    return value;
}

void main() {
    vec3 d = normalize(vDirection);
    float height = max(d.y, 0.);
    float blue = smoothstep(-.055, .53, d.y);
    vec3 sky = mix(uHorizon, uZenith, pow(blue, .53));
    float sunward = pow(max(dot(d, uSun), 0.), 8.);
    sky += vec3(.22, .095, .019) * sunward;

    // The same sky plane stays in world orientation throughout the dolly.
    // A bank of sunlit cumulus is built as overlapping lobes along the horizon.
    // Cylindrical coordinates keep the cloud bank fixed on the hills during the dolly.
    float az = atan(d.x, -d.z) + uTime*.0008;
    vec2 q = vec2(az, d.y);
    vec2 drift = vec2(paperCloud(q*37.),paperCloud(q*43.+12.))-.5;
    q += .016*drift;
    float dist = 8.;
    float sunlit = 8.;
    for (int i=-2;i<=2;i++) {
        float cell = floor(az/.155)+float(i);
        float h = hash(vec2(cell,9.));
        float x = (cell+.35+.34*h)*.155;
        float base = .012 + .025*sin(cell*.63);
        float r = .050 + .108*hash(vec2(cell,12.));
        vec2 local = (q-vec2(x,base))/vec2(1.25,1.);
        dist = min(dist, length(local)-r);
        sunlit = min(sunlit,length(local-vec2(-r*.20,r*.35))-r*.86);
        vec2 smaller = local-vec2(-r*.80,-r*.12);
        dist = min(dist,length(smaller)-r*.70);
        sunlit = min(sunlit,length(smaller-vec2(-r*.12,r*.21))-r*.58);
    }
    float brush = paperCloud(q*vec2(94.,150.))-.5;
    float bank = 1.-smoothstep(-.004,.004,dist+brush*.009);
    float roll = 1.-smoothstep(-.020,.020,sunlit+brush*.038);
    float bounced = smoothstep(.0,.16,q.y + .040*paperCloud(q*32.)-.025);
    vec3 cloud = mix(uCloudShade,uCloudLit,.14+.77*roll*bounced);
    cloud = mix(uHorizon,cloud,smoothstep(-.075,.09,d.y)*.90+.10);
    sky = mix(sky,cloud,bank);
    float highWisps = paperCloud(q*vec2(8.,55.)+vec2(7.,18.));
    sky = mix(sky,uCloudLit,.21*smoothstep(.53,.76,highWisps)*smoothstep(.09,.35,d.y));
    gl_FragColor = vec4(sky, 1.);
}
"""

private const val MOTE_VERTEX = """
uniform float uTime;
attribute vec4 seed;
varying float vAlpha;
varying float vTint;

void main() {
    float a = seed.x * 6.283;
    float t = uTime;
    vec3 p = position + vec3(t * (.07 + seed.z * .065) + .10 * sin(t * .83 + a),
                            .13 * sin(t * (.55 + seed.y) + a),
                            .19 * cos(t * (.60 + seed.z * .53) + a));
    vec4 view = modelViewMatrix * vec4(p, 1.);
    gl_Position = projectionMatrix * view;
    gl_PointSize = clamp((10. + seed.y * 15.) / max(1.3, -view.z), 1.2, 6.7);
    vAlpha = (.23 + .25 * seed.y) * (.49 + .51 * pow(.5 + .5 * sin(t * 1.8 + a), 2.));
    vTint = seed.w;
}
"""

private const val MOTE_FRAGMENT = """
varying float vAlpha;
varying float vTint;

void main() {
    float radius = length(gl_PointCoord - .5) * 2.;
    float light = exp(-3.05 * radius * radius) * (1. - smoothstep(.68, 1., radius));
    gl_FragColor = vec4(mix(vec3(1.41, 1.13, .65), vec3(1.29, 1.31, .96), vTint), light * vAlpha);
}
"""

class Atmosphere(scene: dynamic) {
    private val skyTime = opts("value" to 0.0)
    private val moteTime = opts("value" to 0.0)

    init {
        val skyMaterial = make(three.ShaderMaterial, opts(
            "side" to three.BackSide,
            "depthWrite" to false,
            "depthTest" to false,
            "fog" to false,
            "vertexShader" to SKY_VERTEX,
            "fragmentShader" to SKY_FRAGMENT,
            "uniforms" to opts(
                "uTime" to skyTime,
                "uZenith" to opts("value" to make(three.Color, 0x388dbc)),
                "uHorizon" to opts("value" to make(three.Color, 0xe1e7d7)),
                "uCloudLit" to opts("value" to make(three.Color, 0xfff4df)),
                "uCloudShade" to opts("value" to make(three.Color, 0xb1ccda)),
                "uSun" to opts("value" to vec(-0.48, 0.54, 0.69).normalize())
            )
        ))
        val dome = make(three.Mesh, make(three.SphereGeometry, 1, 48, 24), skyMaterial)
        dome.renderOrder = -100
        dome.frustumCulled = false
        scene.add(dome)

        val rng = Random(18097)
        val positions = mutableListOf<Double>()
        val seeds = mutableListOf<Double>()
        repeat(114) {
            positions.addAll(listOf(rng.nextDouble(-4.5, 4.0), rng.nextDouble(0.18, 3.5), rng.nextDouble(-3.4, 4.3)))
            repeat(4) { seeds.add(rng.nextDouble()) }
        }
        val geometry = make(three.BufferGeometry)
        geometry.setAttribute("position", make(three.Float32BufferAttribute, positions.toTypedArray(), 3))
        geometry.setAttribute("seed", make(three.Float32BufferAttribute, seeds.toTypedArray(), 4))
        val specks = make(three.Points, geometry, make(three.ShaderMaterial, opts(
            "transparent" to true,
            "depthWrite" to false,
            "vertexShader" to MOTE_VERTEX,
            "fragmentShader" to MOTE_FRAGMENT,
            "uniforms" to opts("uTime" to moteTime)
        )))
        specks.frustumCulled = false
        scene.add(specks)
    }

    fun sample(time: Double) {
        skyTime.value = time
        moteTime.value = time
    }
}
