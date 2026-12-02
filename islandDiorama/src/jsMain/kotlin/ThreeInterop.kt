@file:Suppress("NOTHING_TO_INLINE", "UNCHECKED_CAST_TO_EXTERNAL_INTERFACE")

package island

@JsModule("three")
@JsNonModule
external val THREE: dynamic

@JsModule("three/addons/controls/OrbitControls.js")
@JsNonModule
external val OrbitControlsModule: dynamic

fun jsNew(ctor: dynamic): dynamic = js("new ctor()")
fun jsNew(ctor: dynamic, a: dynamic): dynamic = js("new ctor(a)")
fun jsNew(ctor: dynamic, a: dynamic, b: dynamic): dynamic = js("new ctor(a, b)")
fun jsNew(ctor: dynamic, a: dynamic, b: dynamic, c: dynamic): dynamic = js("new ctor(a, b, c)")
fun jsNew(ctor: dynamic, a: dynamic, b: dynamic, c: dynamic, d: dynamic): dynamic = js("new ctor(a, b, c, d)")

inline fun jsObj(block: dynamic.() -> Unit): dynamic {
    val o = js("({})")
    block(o)
    return o
}

fun vec3(x: Double, y: Double, z: Double): dynamic = jsNew(THREE.Vector3, x, y, z)
fun color(hex: Int): dynamic = jsNew(THREE.Color, hex)
fun color(css: String): dynamic = jsNew(THREE.Color, css)

/** A uniform shared by every material that animates with scene time. */
val timeUniform: dynamic = jsObj { value = 0.0 }
