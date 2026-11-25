@JsModule("three")
@JsNonModule
private external val threeModule: dynamic

val three: dynamic get() = threeModule

@Suppress("UNUSED_PARAMETER")
fun make(constructor: dynamic, vararg args: dynamic): dynamic = js("Reflect.construct(constructor, args)")

fun opts(vararg entries: Pair<String, Any?>): dynamic {
    val obj = js("({})")
    for ((key, value) in entries) obj[key] = value
    return obj
}

fun vec(x: Double, y: Double, z: Double): dynamic = make(three.Vector3, x, y, z)

fun matte(color: Int, roughness: Double = 0.91): dynamic = make(
    three.MeshStandardMaterial,
    opts("color" to color, "roughness" to roughness)
)

fun mesh(geometry: dynamic, material: dynamic): dynamic {
    val result = make(three.Mesh, geometry, material)
    result.castShadow = true
    result.receiveShadow = true
    return result
}
