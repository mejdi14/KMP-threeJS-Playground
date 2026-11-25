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
    vec2 plane = d.xz / (height + .26);
    vec2 p = plane * vec2(2.15, 4.4) + vec2(13.5 + uTime * .017, 21.37);
    vec2 billow = vec2(noise(p * .53 - 9.), noise(p * .65 + 3.));
    p += (billow - .5) * 1.17;
    float field = paperCloud(p);
    float cloudMass = smoothstep(.49, .69, field);
    float lightRim = max(field - paperCloud(p + vec2(-.21, .16)), 0.);
    vec3 cloud = mix(uCloudShade, uCloudLit, smoothstep(.003, .135, lightRim + .048));
    cloud += vec3(.155, .084, .023) * sunward;
    float veil = smoothstep(.015, .16, height);
    sky = mix(sky, cloud, cloudMass * veil * .97);

    float cirrus = smoothstep(.645, .82, paperCloud(p * vec2(.49, 1.66) - 12.4));
    sky = mix(sky, uCloudLit, cirrus * veil * .19);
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
                "uZenith" to opts("value" to make(three.Color, 0x659cba)),
                "uHorizon" to opts("value" to make(three.Color, 0xd5e3d1)),
                "uCloudLit" to opts("value" to make(three.Color, 0xfff4df)),
                "uCloudShade" to opts("value" to make(three.Color, 0xc2d0cc)),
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
