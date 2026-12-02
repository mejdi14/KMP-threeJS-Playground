package island

import org.khronos.webgl.Float32Array
import org.khronos.webgl.Int16Array
import org.khronos.webgl.Uint32Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min

/** Builds the exported island into a three scene: terrain, props, instanced planting, water. */
class IslandScene(private val scene: dynamic, private val data: IslandData, private val rimColor: Int = 0xd8fbf3) {

    /** Called every frame with the animation frame number (30 per second, like the Blender drivers). */
    val animated = mutableListOf<(Double) -> Unit>()

    /** Instanced sets that may be thinned when the frame rate drops: mesh to (full count, share that can go). */
    val thinnable = mutableListOf<Pair<dynamic, Double>>()

    /** Group whose children use Blender's Z-up frame, so the render's driver formulas apply unchanged. */
    val blenderSpace: dynamic = makeBlenderSpace()

    private fun makeBlenderSpace(): dynamic {
        val g = jsNew(THREE.Group)
        g.rotation.x = -PI / 2
        scene.add(g)
        return g
    }

    val treeBase: dynamic = vec3(data.manifest.tree_base[0] as Double, data.manifest.tree_base[1] as Double,
        data.manifest.tree_base[2] as Double)

    var triangles = 0.0
        private set

    fun build() {
        buildStatic()
        buildInstances()
        buildWater()
        Creatures(blenderSpace, animated).build()
    }

    // ---------------------------------------------------------------- static meshes
    private fun geometryFrom(pos: dynamic, idx: dynamic, flat: Boolean = false): dynamic {
        var g = jsNew(THREE.BufferGeometry)
        g.setAttribute("position", jsNew(THREE.BufferAttribute, pos, 3))
        g.setIndex(jsNew(THREE.BufferAttribute, idx, 1))
        if (flat) g = g.toNonIndexed()
        g.computeVertexNormals()
        return g
    }

    private fun standard(hex: Int, rough: Double): dynamic =
        jsNew(THREE.MeshStandardMaterial, jsObj { this.color = hex; roughness = rough })

    private fun materialFor(name: String): dynamic = when (name) {
        "terrain" -> patchUnderwater(jsNew(THREE.MeshStandardMaterial, jsObj { vertexColors = true; roughness = 0.9; metalness = 0 }))
        "bark" -> standard(0x564a3c, 0.9)
        "wood" -> patchUnderwater(standard(0x8a7760, 0.85))
        "drift" -> standard(0xa49c8f, 0.9)
        "rope" -> standard(0xb59c6c, 0.9)
        "boatwood" -> standard(0x9a7b55, 0.8)
        "boat" -> boatPaint()
        else -> standard(0x888888, 0.8)
    }

    private fun buildStatic() {
        var hull: dynamic = null
        val meshes = data.manifest.meshes.unsafeCast<Array<dynamic>>()
        for (e in meshes) {
            val name = e.name as String
            val mat = materialFor(e.material as String)
            val geo: dynamic
            if (name == "terrain") {
                geo = jsNew(THREE.BufferGeometry)
                geo.setAttribute("position", jsNew(THREE.BufferAttribute, data.view(e.position), 3))
                geo.setAttribute("normal", jsNew(THREE.BufferAttribute, data.view(e.normal), 3, true))
                geo.setAttribute("color", jsNew(THREE.BufferAttribute, srgbBytesToLinear(data.view(e.color)), 3))
                geo.setIndex(jsNew(THREE.BufferAttribute, data.view(e.index), 1))
            } else {
                var pos = data.view(e.position)
                if (e.material == "boat" || e.material == "boatwood") pos = toBlenderFrame(pos.unsafeCast<Float32Array>())
                geo = geometryFrom(pos, data.view(e.index), flat = e.flat == true)
            }
            val mesh = jsNew(THREE.Mesh, geo, mat)
            mesh.castShadow = true
            mesh.receiveShadow = true
            triangles += (if (geo.index != null) geo.index.count else geo.attributes.position.count) as Int / 3.0
            when (name) {
                "Boat_Hull" -> {
                    hull = boat(mesh, e.boat)
                }
                "Boat_Wood" -> (hull ?: blenderSpace).add(mesh)
                else -> scene.add(mesh)
            }
        }
    }

    /** Positions were exported Y-up; the boat lives in Blender space so it can bob like the render. */
    private fun toBlenderFrame(p: Float32Array): Float32Array {
        val b = Float32Array(p.length)
        var i = 0
        while (i < p.length) {
            b[i] = p[i]; b[i + 1] = -p[i + 2]; b[i + 2] = p[i + 1]
            i += 3
        }
        return b
    }

    private fun boat(mesh: dynamic, info: dynamic): dynamic {
        val hull = jsNew(THREE.Group)
        hull.rotation.order = "ZYX"
        hull.add(mesh)
        blenderSpace.add(hull)
        val bx = info.location[0] as Double
        val by = -(info.location[2] as Double)
        val bz = info.location[1] as Double
        val roll = info.roll as Double
        val yaw = info.yaw as Double
        animated += { f ->
            hull.position.set(bx, by, bz + 0.018 * kotlin.math.sin(f * 0.071) + 0.007 * kotlin.math.sin(f * 0.19 + 1.3))
            hull.rotation.set(roll + 0.035 * kotlin.math.sin(f * 0.055 + 0.7), 0.02 * kotlin.math.sin(f * 0.083 + 2.1),
                yaw + 0.03 * kotlin.math.sin(f * 0.021))
        }
        return hull
    }

    // ---------------------------------------------------------------- instanced planting and stones
    private val foliage = mapOf(
        "leaf" to Foliage(Sway.TREE, 0.09, 0.55, 0.9, rough = 0.62, thinnable = 0.35),
        "shrub" to Foliage(Sway.BY_HEIGHT, 0.035, 1.2, 1.1, height = 1.0, rough = 0.7, thinnable = 1.0),
        "fern" to Foliage(Sway.BY_HEIGHT, 0.05, 1.4, 1.2, height = 0.6, rough = 0.6, thinnable = 1.0),
        "grass" to Foliage(Sway.BY_HEIGHT, 0.04, 2.0, 1.4, height = 0.35, rough = 0.7, thinnable = 1.0),
        "ivy" to Foliage(Sway.CONSTANT, 0.015, 2.5, 1.2, rough = 0.55, thinnable = 0.6),
    )

    private val palettes = mapOf(
        "leaf" to listOf("#2c4a1a", "#5a8428", "#9db447"),
        "shrub" to listOf("#22401a", "#466e24", "#7f9c3a"),
        "fern" to listOf("#2f5a1c", "#5f9a2e", "#a8c454"),
        "ivy" to listOf("#1f3d17", "#3f6b22", "#7ea63c"),
        "grass" to listOf("#3b5a1d", "#6f9330", "#a9b54d"),
        "pebble" to listOf("#7d867a", "#a3a796", "#c2bba2"),
        "boulder" to listOf("#6f7d6a", "#8f9784", "#a9a28a"),
    )

    private fun buildInstances() {
        val mats = mutableMapOf<String, dynamic>()
        val dummy = jsNew(THREE.Object3D)
        val col = jsNew(THREE.Color)
        val autumn = color("#b7a34a")
        val sets = data.manifest.instances.unsafeCast<Array<dynamic>>()
        for (e in sets) {
            val kind = e.kind as String
            val count = e.count as Int
            val geo: dynamic = if (kind == "pebble") {
                // seabed pebbles are tiny at diorama scale: a squashed icosahedron per stone is plenty
                val ex = e.base_extent
                val ico = jsNew(THREE.IcosahedronGeometry, 0.5, 0)
                ico.scale(ex[0], ex[1], ex[2])
                ico.translate(0, (ex[1] as Double) * 0.3, 0)
                ico
            } else geometryFrom(data.view(e.base_position), data.view(e.base_index))

            val f = foliage[kind]
            val mat = mats.getOrPut(kind) {
                val base = jsNew(THREE.MeshStandardMaterial, jsObj {
                    roughness = f?.rough ?: 0.75
                    metalness = 0
                    side = if (f != null) THREE.DoubleSide else THREE.FrontSide
                })
                if (f != null) patchFoliage(base, f, treeBase) else patchUnderwater(base)
            }
            val mesh = jsNew(THREE.InstancedMesh, geo, mat, count)
            val off = data.view(e.offset).unsafeCast<Float32Array>()
            val q = data.view(e.quat).unsafeCast<Int16Array>()
            val s = data.view(e.scale).unsafeCast<Float32Array>()
            val rnd = Mulberry(count * 7919 + (e.tag as String).length * 104729)
            val pal = palettes.getValue(kind).map { color(it) }
            for (i in 0 until count) {
                dummy.position.set(off[i * 3], off[i * 3 + 1], off[i * 3 + 2])
                dummy.quaternion.set(q[i * 4] / 32767.0, q[i * 4 + 1] / 32767.0, q[i * 4 + 2] / 32767.0, q[i * 4 + 3] / 32767.0).normalize()
                dummy.scale.setScalar(s[i])
                dummy.updateMatrix()
                mesh.setMatrixAt(i, dummy.matrix)
                var t = rnd.next()
                if (kind == "leaf") {
                    val height = ((off[i * 3 + 1] - (treeBase.y as Double) - 1.5) / 3.0).coerceIn(0.0, 1.0)
                    t = min(1.0, t * 0.7 + height * 0.4)
                }
                if (t < 0.55) col.copy(pal[0]).lerp(pal[1], t / 0.55) else col.copy(pal[1]).lerp(pal[2], (t - 0.55) / 0.45)
                if ((kind == "leaf" || kind == "ivy") && rnd.next() < 0.04) col.lerp(autumn, 0.6)
                mesh.setColorAt(i, col)
            }
            mesh.instanceMatrix.needsUpdate = true
            mesh.castShadow = kind !in setOf("pebble", "grass", "ivy")
            mesh.receiveShadow = true
            mesh.frustumCulled = false
            scene.add(mesh)
            val thin = f?.thinnable ?: (if (kind == "pebble") 1.0 else 0.0)
            if (thin > 0) thinnable.add(Pair<dynamic, Double>(mesh, thin))
            val perInstance = (if (geo.index != null) geo.index.count else geo.attributes.position.count) as Int / 3.0
            triangles += perInstance * count
        }
    }

    /** Draws only part of each thinnable set; instance order is random, so the cut thins evenly. */
    fun setDensity(q: Double) {
        for (entry in thinnable) {
            val mesh = entry.first
            val share = entry.second
            val full = mesh.instanceMatrix.count as Int
            mesh.count = max(1, (full * (1 - share * (1 - q))).toInt())
        }
    }

    // ---------------------------------------------------------------- water
    private fun buildWater() {
        val e = Water.HALF
        val b = Water.BOTTOM
        val sunDir = vec3(data.manifest.sun_dir[0] as Double, data.manifest.sun_dir[1] as Double,
            data.manifest.sun_dir[2] as Double).normalize()
        val top = jsNew(THREE.Mesh, jsNew(THREE.PlaneGeometry, e * 2, e * 2, 160, 160), waterSurfaceMaterial(sunDir))
        top.rotation.x = -PI / 2
        scene.add(top)

        // glass walls: a faint tint and a bright rim; the water's colour comes from the underwater shader
        val sides = jsNew(THREE.Group)
        val glass = jsNew(THREE.MeshBasicMaterial, jsObj { this.color = 0xbff0e6; transparent = true; opacity = 0.06; depthWrite = false })
        val h = -b
        for (k in 0 until 4) {
            val p = jsNew(THREE.Mesh, jsNew(THREE.PlaneGeometry, e * 2, h), glass)
            val a = k * PI / 2
            p.position.set(kotlin.math.sin(a) * e, b / 2, kotlin.math.cos(a) * e)
            p.rotation.y = a
            p.renderOrder = 1
            sides.add(p)
        }
        val edges = jsNew(THREE.LineSegments, jsNew(THREE.EdgesGeometry, jsNew(THREE.BoxGeometry, e * 2, h, e * 2)),
            jsNew(THREE.LineBasicMaterial, jsObj { this.color = rimColor; transparent = true; opacity = 0.55 }))
        edges.position.y = b / 2
        sides.add(edges)
        scene.add(sides)
    }
}
