private const val SCREEN_VERTEX = """
varying vec2 vUv;

void main() {
    vUv = position.xy * .5 + .5;
    gl_Position = vec4(position.xy, 0., 1.);
}
"""

private const val HALATION_FRAGMENT = """
uniform sampler2D uSource;
uniform vec2 uOffset;
uniform float uThreshold;
varying vec2 vUv;
void main(){
    vec3 light=vec3(0.);
    for(int y=-2;y<=2;y++) for(int x=-2;x<=2;x++){
        vec2 d=vec2(float(x),float(y));
        vec3 c=texture2D(uSource,vUv+d*uOffset).rgb;
        float l=dot(c,vec3(.28,.54,.18));
        light+=c*smoothstep(uThreshold,uThreshold+.19,l)*exp(-.38*dot(d,d));
    }
    gl_FragColor=vec4(light/7.89,1.);
}
"""

private const val SCREEN_FRAGMENT = """
uniform sampler2D uImage;
uniform sampler2D uGlow;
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
    float contour = 0.;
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
        float neighbour = viewDepth(vUv + ray * 1.35);
        contour = max(contour, smoothstep(.012 + .002*z, .048 + .006*z, neighbour-z));
        occlusion += smoothstep(.014, .054, edge) * (1. - smoothstep(.11, .31, edge));
    }

    vec3 paint = mix(sharp, softened / weight, circle * .77);
    paint *= 1. - occlusion * .025 * (1. - smoothstep(10., 17., z));

    // Warm paper in the light, indigo in the short contour on the near side of a fold.
    paint = mix(paint, paint * vec3(.48,.50,.61) + vec3(.006,.004,.008),
                contour * .76 * (1. - smoothstep(4.,11.,z)));
    paint += texture2D(uGlow,vUv).rgb * vec3(.085,.063,.045);
    float luma = dot(paint, vec3(.2126,.7152,.0722));
    paint = mix(vec3(luma), paint, 1.065);
    paint = max(paint, vec3(0.));
    float peak = max(max(paint.r,paint.g),paint.b);
    paint *= (1. + .13 * smoothstep(.045,.58,luma)) / (1. + .75 * max(peak-.72,0.));
    paint += vec3(.0035,.005,.010) * (1.-smoothstep(.03,.22,luma));
    vec2 edge = (vUv-.5)*vec2(.92,1.12);
    paint *= 1.-.095*smoothstep(.32,.79,length(edge));
    float grainValue = grain(gl_FragCoord.xy) * .72 + grain(gl_FragCoord.xy + floor(uTime*20.)) * .28 - .5;
    paint *= 1. + .045*grainValue;
    gl_FragColor = vec4(max(paint, 0.), 1.);
    #include <colorspace_fragment>
}
"""

// Project the broken shade of the linden onto the shelter, bench, and figures in
// the same world coordinates. The slow movement is sampled in absolute film time.
private class LeafLight(scene: dynamic) {
    private val cat = scene.getObjectByName("Tabby ground reference")
    private val footprint = opts("value" to make(three.Vector4))
    val clock = opts("value" to 0.0)

    fun sample(time: Double) {
        clock.value=time
        footprint.value.set(cat.position.x,cat.position.y,cat.position.z,cat.rotation.y)
    }

    init {
        val visited: dynamic = js("new Set()")
        scene.traverse { item: dynamic ->
            val material = item.material
            if (material != null && material.isMeshStandardMaterial == true && visited.has(material) != true) {
                visited.add(material)
                val previous = material.onBeforeCompile
                val key = material.customProgramCacheKey.call(material) as String
                material.customProgramCacheKey = { key + "-leaf-light" }
                material.onBeforeCompile = { shader: dynamic, renderer: dynamic ->
                    previous.call(material,shader,renderer)
                    shader.uniforms.leafTime = clock
                    shader.uniforms.catFootprint = footprint
                    shader.vertexShader = "varying vec3 shelterPoint;\n" + (shader.vertexShader as String)
                        .replace("#include <project_vertex>","shelterPoint=(modelMatrix*vec4(transformed,1.)).xyz;\n#include <project_vertex>")
                    shader.fragmentShader = """
                        varying vec3 shelterPoint;
                        uniform float leafTime;
                        uniform vec4 catFootprint;
                        float leafHash(vec2 p){
                            vec3 q = fract(p.xyx*vec3(.1013,.1039,.0971));
                            q += dot(q,q.zxy+31.77);
                            return fract((q.x+q.z)*q.y);
                        }
                        float leafNoise(vec2 p){
                            vec2 c=floor(p),f=fract(p);
                            f=f*f*(3.-2.*f);
                            return mix(mix(leafHash(c),leafHash(c+vec2(1,0)),f.x),
                                mix(leafHash(c+vec2(0,1)),leafHash(c+1.),f.x),f.y);
                        }
                    """.trimIndent() + "\n" + (shader.fragmentShader as String)
                        .replace("#include <opaque_fragment>", """
                            vec2 dapple=shelterPoint.xz+vec2(-1.02,.76)*(2.5-shelterPoint.y);
                            dapple+=.022*vec2(sin(leafTime*1.25+dapple.x*1.6),cos(leafTime*.83+dapple.y*2.3));
                            float clump=leafNoise(dapple*1.56+7.1);
                            float leaves=leafNoise(dapple*6.4+clump*2.);
                            float hole=leafNoise(dapple*17.1+leaves);
                            float shade=smoothstep(.45,.60,.55*clump+.32*leaves+.13*hole);
                            float nearby=1.-smoothstep(3.8,8.,length(shelterPoint.xz));
                            float local=nearby*smoothstep(-.7,.0,shelterPoint.z+1.7);
                            outgoingLight*=mix(vec3(1.),mix(vec3(1.10,1.052,.98),vec3(.64,.72,.86),shade),local);
                            // Soft contact in the gaps where a broad skylight shadow map
                            // loses the small distance between fur, canvas and the slat.
                            float dy=catFootprint.y-shelterPoint.y;
                            vec2 delta=shelterPoint.xz-catFootprint.xz;
                            float ca=cos(catFootprint.w),sa=sin(catFootprint.w);
                            vec2 foot=mat2(ca,sa,-sa,ca)*delta;
                            float spread=max(0.,dy);
                            foot/=vec2(.17,.34)+.46*spread;
                            float contact=exp(-1.6*dot(foot,foot)-4.*spread)*smoothstep(-.008,.0,dy+.006);
                            float slat=1.-smoothstep(.007,.020,abs(shelterPoint.y-.66));
                            vec2 seat=(shelterPoint.xz-vec2(-.47,-.10))/vec2(.23,.20);
                            float seated=exp(-dot(seat,seat));
                            outgoingLight*=1.-.42*contact-.28*slat*seated;
                            #include <opaque_fragment>
                        """.trimIndent())
                }
            }
        }
    }
}

class FilmRenderer(val canvas: dynamic, private val shot: FilmShot, capture: Boolean) {
    private val leafLight = LeafLight(shot.scene)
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
    private val glow = make(three.WebGLRenderTarget,1,1,opts(
        "depthBuffer" to false, "minFilter" to three.LinearFilter, "magFilter" to three.LinearFilter
    ))
    private val softGlow = glow.clone()
    private val blurStep = make(three.Vector2,1.0,1.0)
    private val blurSource = opts("value" to buffer.texture)
    private val threshold = opts("value" to .58)
    private val bloomMaterial = make(three.ShaderMaterial,opts(
        "depthTest" to false,"depthWrite" to false,
        "uniforms" to opts("uSource" to blurSource,"uOffset" to opts("value" to blurStep),"uThreshold" to threshold),
        "vertexShader" to SCREEN_VERTEX,"fragmentShader" to HALATION_FRAGMENT
    ))
    private val plane: dynamic
    private val presentation: dynamic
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
        presentation = make(three.ShaderMaterial, opts(
            "depthTest" to false,
            "depthWrite" to false,
            "toneMapped" to false,
            "vertexShader" to SCREEN_VERTEX,
            "fragmentShader" to SCREEN_FRAGMENT,
            "uniforms" to opts(
                "uImage" to opts("value" to buffer.texture),
                "uGlow" to opts("value" to softGlow.texture),
                "uDepth" to opts("value" to buffer.depthTexture),
                "uPixel" to opts("value" to pixel),
                "uNear" to opts("value" to shot.camera.near),
                "uFar" to opts("value" to shot.camera.far),
                "uFocus" to focus,
                "uTime" to time
            )
        ))
        plane = make(three.Mesh, make(three.PlaneGeometry, 2, 2), presentation)
        plane.frustumCulled = false
        screen.add(plane)
    }

    fun resize(width: Int, height: Int) {
        if (width == currentWidth && height == currentHeight) return
        currentWidth = width
        currentHeight = height
        renderer.setSize(width, height, false)
        buffer.setSize(width, height)
        glow.setSize(maxOf(1,width/8),maxOf(1,height/8))
        softGlow.setSize(maxOf(1,width/16),maxOf(1,height/16))
        pixel.set(1.0 / width, 1.0 / height)
    }

    fun draw(seconds: Double) {
        shot.sample(seconds)
        leafLight.sample(seconds)
        time.value = seconds
        focus.value = shot.focusDistance
        renderer.setRenderTarget(buffer)
        renderer.render(shot.scene, shot.camera)
        plane.material = bloomMaterial
        blurSource.value = buffer.texture
        blurStep.set(2.4/currentWidth,2.4/currentHeight)
        threshold.value=.56
        renderer.setRenderTarget(glow)
        renderer.render(screen,screenCamera)
        blurSource.value=glow.texture
        blurStep.set(11.0/currentWidth,11.0/currentHeight)
        threshold.value=-.20
        renderer.setRenderTarget(softGlow)
        renderer.render(screen,screenCamera)
        plane.material=presentation
        renderer.setRenderTarget(null)
        renderer.render(screen, screenCamera)
    }
}
