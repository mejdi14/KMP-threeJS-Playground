package island

/**
 * Shader patches layered onto three's standard materials.
 *
 * Water colour lives in the underwater surfaces, not the water mesh: every fragment below the
 * surface loses light along its whole path through the tank (down from the surface, then out to
 * the eye, found with a ray-box intersection), so shallows stay clear and long paths turn teal.
 */
object Water {
    const val HALF = 4.496      // tank half-size in x and z (metres)
    const val BOTTOM = -2.99    // tank floor
}

private val CAUSTIC_GLSL = """
#define WATER_E ${Water.HALF}
#define WATER_B ${Water.BOTTOM}
#define WATER_SIGMA vec3(0.62, 0.105, 0.15)
#define WATER_SCATTER vec3(0.006, 0.17, 0.145)
uniform float uTime;
varying vec3 vWPos;
float caustic(vec2 uv, float time) {
  const float TAU = 6.28318530718;
  vec2 p = mod(uv * 1.9, TAU) - 250.0;
  vec2 i = p;
  float c = 1.0;
  float inten = 0.005;
  for (int n = 0; n < 4; n++) {
    float t = time * (1.0 - (3.5 / float(n + 1)));
    i = p + vec2(cos(t - i.x) + sin(t + i.y), sin(t - i.y) + cos(t + i.x));
    c += 1.0 / length(vec2(p.x / (sin(i.x + t) / inten), p.y / (cos(i.y + t) / inten)));
  }
  c /= 4.0;
  c = 1.17 - pow(c, 1.4);
  return clamp(pow(abs(c), 8.0), 0.0, 1.5);
}
"""

private const val WIND_GLSL = """
uniform float uTime;
uniform float uAmp;
uniform float uFreq;
uniform float uSpeed;
uniform float uHeight;
uniform vec3 uTreeBase;
varying vec3 vWPos;
varying float vShade;
vec3 windOffset(vec3 p, vec3 o, float t) {
  float gust = 0.5 + 0.5 * sin(t * 0.55 + o.x * 0.25 + o.z * 0.18) * sin(t * 0.21 + o.z * 0.11);
  vec3 f = vec3(
    sin(t * uSpeed * 2.1 + p.x * uFreq * 3.1 + p.y * 1.7) + 0.5 * sin(t * uSpeed * 3.7 + p.z * uFreq * 4.3),
    0.35 * sin(t * uSpeed * 1.7 + p.z * uFreq * 2.9),
    sin(t * uSpeed * 2.3 + p.z * uFreq * 3.3 + p.x * 1.3) + 0.5 * sin(t * uSpeed * 3.1 + p.x * uFreq * 3.9));
  return vec3(1.0, 0.0, 0.7) * gust * 1.1 + f * 0.55;
}
"""

private fun String.inject(chunk: String, code: String): String = replace("#include <$chunk>", code)

/** Caustics, shoreline foam and path-length absorption for anything that can sit under the water. */
fun patchUnderwater(mat: dynamic): dynamic {
    mat.onBeforeCompile = { sh: dynamic ->
        sh.uniforms.uTime = timeUniform
        sh.vertexShader = (sh.vertexShader as String)
            .inject("common", "#include <common>\nvarying vec3 vWPos;")
            .inject("project_vertex", """
                #include <project_vertex>
                vec4 wcp = vec4(transformed, 1.0);
                #ifdef USE_INSTANCING
                  wcp = instanceMatrix * wcp;
                #endif
                vWPos = (modelMatrix * wcp).xyz;
            """)
        sh.fragmentShader = (sh.fragmentShader as String)
            .inject("common", "#include <common>\n$CAUSTIC_GLSL")
            .inject("color_fragment", """
                #include <color_fragment>
                vec3 wn = normalize(cross(dFdx(vWPos), dFdy(vWPos)));
                float inBox = step(abs(vWPos.x), WATER_E + 0.02) * step(abs(vWPos.z), WATER_E + 0.02);
                float under = smoothstep(0.015, -0.1, vWPos.y) * inBox;
                if (under > 0.0) {
                  float facing = 0.25 + 0.75 * smoothstep(-0.2, 0.9, wn.y);
                  float cz = caustic(vWPos.xz, uTime * 0.55) * under * facing;
                  diffuseColor.rgb *= 1.0 + 1.7 * cz * exp(-max(-vWPos.y, 0.0) * 0.22);
                }
                float foamBand = (1.0 - smoothstep(0.0, 0.05, abs(vWPos.y + 0.004))) * inBox;
                if (foamBand > 0.0) {
                  float foamN = 0.5 + 0.5 * sin(vWPos.x * 17.0 + uTime * 1.3) * sin(vWPos.z * 15.0 - uTime * 1.1);
                  diffuseColor.rgb = mix(diffuseColor.rgb, vec3(0.9, 0.94, 0.92), foamBand * smoothstep(0.3, 0.9, foamN) * 0.6);
                }
            """)
            .inject("opaque_fragment", """
                if (under > 0.0) {
                  vec3 ro = cameraPosition;
                  vec3 rd = normalize(vWPos - ro);
                  float tFrag = length(vWPos - ro);
                  vec3 inv = 1.0 / rd;
                  vec3 t0 = (vec3(-WATER_E, WATER_B, -WATER_E) - ro) * inv;
                  vec3 t1 = (vec3(WATER_E, 0.0, WATER_E) - ro) * inv;
                  vec3 tmn = min(t0, t1);
                  float tIn = max(max(tmn.x, tmn.y), tmn.z);
                  float L = max(tFrag - max(tIn, 0.0), 0.0);
                  float d = max(-vWPos.y, 0.0);
                  vec3 lit = outgoingLight * exp(-WATER_SIGMA * d * 0.9);
                  vec3 T = exp(-WATER_SIGMA * L);
                  vec3 inscatter = WATER_SCATTER * (1.0 - exp(-L * 0.3));
                  outgoingLight = mix(outgoingLight, lit * T + inscatter, under);
                }
                #include <opaque_fragment>
            """)
    }
    return mat
}

/** How a foliage set bends in the wind. */
enum class Sway { TREE, BY_HEIGHT, CONSTANT }

class Foliage(val sway: Sway, val amp: Double, val freq: Double, val speed: Double, val height: Double = 0.4,
              val rough: Double, val thinnable: Double)

/** Instanced foliage: wind in world space keyed on each instance's origin, plus per-cell tint variation. */
fun patchFoliage(mat: dynamic, f: Foliage, treeBase: dynamic): dynamic {
    val weight = when (f.sway) {
        Sway.TREE -> "w = clamp((distance(iOrigin, uTreeBase) - 1.5) / 4.0, 0.0, 1.0);"
        Sway.BY_HEIGHT -> "w = clamp(position.y / uHeight, 0.0, 1.0);"
        Sway.CONSTANT -> "w = 0.35;"
    }
    val shade = if (f.sway == Sway.BY_HEIGHT) "0.55 + 0.45 * clamp(position.y / uHeight, 0.0, 1.0)" else "1.0"
    mat.onBeforeCompile = { sh: dynamic ->
        sh.uniforms.uTime = timeUniform
        sh.uniforms.uAmp = jsObj { value = f.amp }
        sh.uniforms.uFreq = jsObj { value = f.freq }
        sh.uniforms.uSpeed = jsObj { value = f.speed }
        sh.uniforms.uHeight = jsObj { value = f.height }
        sh.uniforms.uTreeBase = jsObj { value = treeBase }
        sh.vertexShader = (sh.vertexShader as String)
            .inject("common", "#include <common>\n$WIND_GLSL")
            .inject("project_vertex", """
                vec4 mvPosition = vec4(transformed, 1.0);
                vec3 iOrigin = vec3(0.0);
                #ifdef USE_INSTANCING
                  mvPosition = instanceMatrix * mvPosition;
                  iOrigin = (modelMatrix * instanceMatrix * vec4(0.0, 0.0, 0.0, 1.0)).xyz;
                #endif
                vec4 wpos = modelMatrix * mvPosition;
                float w = 0.0;
                $weight
                wpos.xyz += windOffset(wpos.xyz, iOrigin, uTime) * w * uAmp;
                vWPos = wpos.xyz;
                vShade = $shade;
                mvPosition = viewMatrix * wpos;
                gl_Position = projectionMatrix * mvPosition;
            """)
        sh.fragmentShader = (sh.fragmentShader as String)
            .inject("common", "#include <common>\nvarying float vShade;\nvarying vec3 vWPos;")
            .inject("color_fragment", """
                #include <color_fragment>
                float hv = fract(sin(dot(floor(vWPos * 9.0), vec3(12.9898, 78.233, 37.719))) * 43758.5453);
                diffuseColor.rgb *= vShade * (0.86 + 0.28 * hv);
            """)
    }
    return mat
}

/** Painted rowboat: hull colours by local height, so the stripes stay crisp however coarse the mesh. */
fun boatPaint(): dynamic {
    val m = jsNew(THREE.MeshStandardMaterial, jsObj { this.color = 0xffffff; roughness = 0.6 })
    m.onBeforeCompile = { sh: dynamic ->
        sh.vertexShader = (sh.vertexShader as String)
            .inject("common", "#include <common>\nvarying float vLocalZ;")
            .inject("begin_vertex", "#include <begin_vertex>\nvLocalZ = position.z;")
        sh.fragmentShader = (sh.fragmentShader as String)
            .inject("common", "#include <common>\nvarying float vLocalZ;")
            .inject("color_fragment", """
                #include <color_fragment>
                vec3 hull = mix(vec3(0.20, 0.045, 0.025), vec3(0.79, 0.76, 0.66), smoothstep(0.05, 0.08, vLocalZ));
                float band = smoothstep(0.25, 0.27, vLocalZ) * (1.0 - smoothstep(0.31, 0.33, vLocalZ));
                diffuseColor.rgb = mix(hull, vec3(0.03, 0.16, 0.24), band);
            """)
    }
    return m
}

/**
 * The water surface only adds what sits on top of the already-tinted seabed: Fresnel sky reflection
 * and sun glints, over gently moving geometric ripples. One cheap transparent pass.
 */
fun waterSurfaceMaterial(sunDir: dynamic): dynamic = jsNew(THREE.ShaderMaterial, jsObj {
    transparent = true
    depthWrite = false
    uniforms = jsObj {
        uTime = timeUniform
        uSunDir = jsObj { value = sunDir.clone().normalize() }
    }
    vertexShader = """
        uniform float uTime;
        varying vec3 vW;
        varying vec3 vN;
        float wH(vec2 p, float t) {
          return 0.0045 * sin(dot(p, vec2(0.83, 0.55)) * 3.1 + t * 1.4 + sin(p.y * 0.9 + t * 0.3))
               + 0.0040 * sin(dot(p, vec2(-0.47, 0.88)) * 4.3 + t * 1.9 + sin(p.x * 1.1 - t * 0.4))
               + 0.0030 * sin(dot(p, vec2(0.62, -0.78)) * 6.7 + t * 2.6)
               + 0.0022 * sin(dot(p, vec2(-0.95, -0.31)) * 9.4 + t * 3.3)
               + 0.0016 * sin(dot(p, vec2(0.21, 0.98)) * 13.1 + t * 4.1);
        }
        void main() {
          vec2 p = position.xy;
          float h0 = wH(p, uTime);
          float hx = wH(p + vec2(0.02, 0.0), uTime);
          float hy = wH(p + vec2(0.0, 0.02), uTime);
          vec3 n = normalize(vec3(-(hx - h0) / 0.02, -(hy - h0) / 0.02, 1.0));
          vec4 w = modelMatrix * vec4(p, position.z + h0, 1.0);
          vW = w.xyz;
          vN = normalize(mat3(modelMatrix) * n);
          gl_Position = projectionMatrix * viewMatrix * w;
        }
    """
    fragmentShader = """
        uniform vec3 uSunDir;
        varying vec3 vW;
        varying vec3 vN;
        vec3 sky(vec3 d) {
          vec3 c = mix(vec3(0.62, 0.74, 0.82), vec3(0.20, 0.38, 0.64), smoothstep(0.0, 0.75, d.y));
          return c * 1.1;
        }
        void main() {
          vec3 V = normalize(cameraPosition - vW);
          vec3 N = normalize(vN);
          float nv = max(dot(N, V), 0.0);
          float fres = 0.02 + 0.98 * pow(1.0 - nv, 5.0);
          vec3 R = reflect(-V, N);
          float sd = max(dot(R, uSunDir), 0.0);
          float glint = pow(sd, 900.0) * 6.0 + pow(sd, 70.0) * 0.12;
          vec3 num = sky(R) * fres + vec3(1.0, 0.94, 0.82) * glint + vec3(0.02, 0.2, 0.18) * 0.06;
          float a = clamp(fres + glint + 0.06, 0.0, 1.0);
          gl_FragColor = vec4(num / a, a);
          #include <tonemapping_fragment>
          #include <colorspace_fragment>
        }
    """
})
