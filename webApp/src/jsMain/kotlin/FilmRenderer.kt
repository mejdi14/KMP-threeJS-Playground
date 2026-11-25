private const val SCREEN_VERTEX = """
varying vec2 vUv;

void main() {
    vUv = position.xy * .5 + .5;
    gl_Position = vec4(position.xy, 0., 1.);
}
"""

private const val SCREEN_FRAGMENT = """
uniform sampler2D uImage;
uniform sampler2D uDepth;
uniform vec2 uPixel;
uniform float uNear;
uniform float uFar;
uniform float uFocus;
uniform float uTime;
varying vec2 vUv;

float viewDepth(vec2 uv) {
    float d = texture2D(uDepth, uv).x;
    return (uNear * uFar) / (uFar - d * (uFar - uNear));
}

float grain(vec2 p) {
    vec3 q = fract(vec3(p.xyx) * vec3(.1031, .1030, .0973));
    q += dot(q, q.yzx + 19.19);
    return fract((q.x + q.y) * q.z);
}

float lens(float depth) {
    return smoothstep(.065, .32, abs(depth - uFocus) / max(1., depth));
}

void main() {
    float z = viewDepth(vUv);
    float circle = lens(z);
    vec3 sharp = texture2D(uImage, vUv).rgb;
    vec3 softened = sharp * 1.8;
    float weight = 1.8;
    float occlusion = 0.;
    float radius = ((z < uFocus) ? 4.25 : 2.45) * circle;

    for (int i = 0; i < 8; ++i) {
        float angle = float(i) * .785398 + .19;
        vec2 ray = vec2(cos(angle), sin(angle)) * uPixel;
        vec2 uv = vUv + ray * radius;
        float zTap = viewDepth(uv);
        float behind = smoothstep(.03, .75, zTap - z);
        float tapWeight = 1. - behind * .84;
        softened += texture2D(uImage, uv).rgb * tapWeight;
        weight += tapWeight;

        float edge = z - viewDepth(vUv + ray * 4.0);
        occlusion += smoothstep(.014, .054, edge) * (1. - smoothstep(.11, .31, edge));
    }

    vec3 paint = mix(sharp, softened / weight, circle * .77);
    paint *= 1. - occlusion * .025 * (1. - smoothstep(10., 17., z));

    // Compress the afternoon highlights and cool just the low values.
    paint *= .99;
    float luma = dot(paint, vec3(.2126, .7152, .0722));
    paint = mix(vec3(luma), paint, 1.092);
    paint = pow(max(paint, 0.), vec3(1.12));
    float peak = max(paint.r, max(paint.g, paint.b));
    paint /= 1. + max(peak - .73, 0.) * .78;
    paint *= vec3(1.009, 1.014, .998);
    paint += vec3(.0012, .0033, .0046) * (1. - smoothstep(.035, .27, luma));

    vec2 edge = (vUv - .5) * vec2(1.03, 1.19);
    paint *= 1. - smoothstep(.34, .76, length(edge)) * .16;
    float paper = grain(gl_FragCoord.xy + floor(uTime * 60.) * 11.7) - .5;
    paint += paper * .011 * (.32 + .68 * smoothstep(.05, .49, luma));
    gl_FragColor = vec4(max(paint, 0.), 1.);
    #include <colorspace_fragment>
}
"""

class FilmRenderer(val canvas: dynamic, private val shot: FilmShot, capture: Boolean) {
    private val renderer = make(three.WebGLRenderer, opts(
        "canvas" to canvas,
        "alpha" to false,
        "antialias" to false,
        "powerPreference" to "high-performance",
        "preserveDrawingBuffer" to capture
    ))
    private val buffer = make(three.WebGLRenderTarget, 1, 1, opts(
        "type" to if (renderer.extensions.has("EXT_color_buffer_float") as Boolean) three.HalfFloatType else three.UnsignedByteType,
        "minFilter" to three.LinearFilter,
        "magFilter" to three.LinearFilter,
        "depthBuffer" to true,
        "samples" to 4
    ))
    private val screen = make(three.Scene)
    private val screenCamera = make(three.Camera)
    private val pixel = make(three.Vector2, 1.0, 1.0)
    private val focus = opts("value" to 5.0)
    private val time = opts("value" to 0.0)
    private var currentWidth = 0
    private var currentHeight = 0

    init {
        renderer.setPixelRatio(1)
        renderer.outputColorSpace = three.SRGBColorSpace
        renderer.toneMapping = three.NoToneMapping
        renderer.shadowMap.enabled = true
        renderer.shadowMap.type = three.PCFShadowMap
        buffer.depthTexture = make(three.DepthTexture, 1, 1, three.UnsignedIntType)
        val material = make(three.ShaderMaterial, opts(
            "depthTest" to false,
            "depthWrite" to false,
            "toneMapped" to false,
            "vertexShader" to SCREEN_VERTEX,
            "fragmentShader" to SCREEN_FRAGMENT,
            "uniforms" to opts(
                "uImage" to opts("value" to buffer.texture),
                "uDepth" to opts("value" to buffer.depthTexture),
                "uPixel" to opts("value" to pixel),
                "uNear" to opts("value" to shot.camera.near),
                "uFar" to opts("value" to shot.camera.far),
                "uFocus" to focus,
                "uTime" to time
            )
        ))
        val plane = make(three.Mesh, make(three.PlaneGeometry, 2, 2), material)
        plane.frustumCulled = false
        screen.add(plane)
    }

    fun resize(width: Int, height: Int) {
        if (width == currentWidth && height == currentHeight) return
        currentWidth = width
        currentHeight = height
        renderer.setSize(width, height, false)
        buffer.setSize(width, height)
        pixel.set(1.0 / width, 1.0 / height)
    }

    fun draw(seconds: Double) {
        shot.sample(seconds)
        time.value = seconds
        focus.value = shot.focusDistance
        renderer.setRenderTarget(buffer)
        renderer.render(shot.scene, shot.camera)
        renderer.setRenderTarget(null)
        renderer.render(screen, screenCamera)
    }
}
