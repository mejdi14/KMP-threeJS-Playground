package island

import org.khronos.webgl.Float32Array
import org.khronos.webgl.Uint32Array
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Gulls, a fish school and falling leaves. Built in Blender's Z-up frame (inside `space`) and driven
 * by the same formulas as the Blender drivers, with `f` the frame number at 30 fps.
 */
class Creatures(private val space: dynamic, private val animated: MutableList<(Double) -> Unit>) {

    fun build() {
        gulls()
        fish()
        fallingLeaves()
    }

    private fun mesh(verts: List<List<Double>>, faces: List<List<Int>>, material: dynamic, flat: Boolean = true): dynamic {
        val pos = Float32Array(verts.flatten().map { it.toFloat() }.toTypedArray())
        val idx = mutableListOf<Int>()
        for (f in faces) for (i in 1 until f.size - 1) idx += listOf(f[0], f[i], f[i + 1])
        var g = jsNew(THREE.BufferGeometry)
        g.setAttribute("position", jsNew(THREE.BufferAttribute, pos, 3))
        g.setIndex(jsNew(THREE.BufferAttribute, Uint32Array(idx.toTypedArray()), 1))
        if (flat) g = g.toNonIndexed()
        g.computeVertexNormals()
        val m = jsNew(THREE.Mesh, g, material)
        m.castShadow = true
        return m
    }

    private fun List<List<Double>>.scaled(s: Double) = map { v -> v.map { it * s } }

    private fun gulls() {
        val body = listOf(listOf(0.22, 0.0, 0.0), listOf(-0.2, 0.0, 0.0), listOf(0.0, 0.05, 0.0), listOf(0.0, -0.05, 0.0),
            listOf(0.0, 0.0, 0.05), listOf(0.0, 0.0, -0.04), listOf(0.27, 0.0, 0.02), listOf(-0.3, 0.0, 0.01)).scaled(0.65)
        val bodyF = listOf(listOf(0, 2, 4), listOf(0, 4, 3), listOf(0, 3, 5), listOf(0, 5, 2), listOf(1, 4, 2), listOf(1, 3, 4),
            listOf(1, 5, 3), listOf(1, 2, 5), listOf(6, 4, 0), listOf(7, 1, 4))
        val wing = listOf(listOf(0.06, 0.0, 0.0), listOf(-0.06, 0.0, 0.0), listOf(-0.1, 0.3, 0.02), listOf(0.02, 0.32, 0.02),
            listOf(-0.16, 0.52, -0.02), listOf(-0.07, 0.55, -0.02)).scaled(0.65)
        val wingF = listOf(listOf(0, 1, 2, 3), listOf(3, 2, 4, 5))
        val white = jsNew(THREE.MeshStandardMaterial, jsObj { this.color = 0xeeeae2; roughness = 0.7; side = THREE.DoubleSide })
        // radius, height, phase, angular speed per frame
        val specs = listOf(listOf(6.0, 9.6, 0.0, 0.016), listOf(7.2, 10.4, 2.2, 0.013), listOf(5.2, 8.9, 4.1, 0.018))
        for ((r, h, ph, w) in specs) {
            val b = mesh(body, bodyF, white)
            b.rotation.order = "ZYX"
            val wings = listOf(1.0, -1.0).map { side ->
                val wv = wing.map { listOf(it[0], it[1] * side, it[2]) }
                val wf = if (side > 0) wingF else wingF.map { it.reversed() }
                val m = mesh(wv, wf, white)
                m.position.set(0.02, 0.03 * side, 0.02)
                b.add(m)
                Pair<dynamic, Double>(m, side)
            }
            space.add(b)
            animated += { f ->
                b.position.set(-0.8 + r * cos(f * w + ph), 0.8 + r * sin(f * w + ph), h + 0.35 * sin(f * w * 3 + ph))
                b.rotation.set(-0.35 + 0.1 * sin(f * w * 2), 0, f * w + ph + PI / 2)
                val flap = 0.75 * sin(f * 0.55 + ph * 3) * max(0.0, sin(f * 0.06 + ph)) + 0.12
                for (wing in wings) wing.first.rotation.x = wing.second * flap
            }
        }
    }

    private fun fish() {
        val prof = listOf(0.0, 0.25, 0.42, 0.5, 0.47, 0.38, 0.24, 0.1, 0.0)
        val v = mutableListOf<List<Double>>()
        val f = mutableListOf<List<Int>>()
        for (i in 0 until 9) {
            val x = -0.5 + i / 8.0
            for (j in 0 until 6) {
                val a = j / 6.0 * 2 * PI
                v += listOf(x, cos(a) * prof[i] * 0.22, sin(a) * prof[i] * 0.34)
            }
        }
        for (i in 0 until 8) for (j in 0 until 6) {
            val a = i * 6 + j
            val b = i * 6 + (j + 1) % 6
            f += listOf(a, b, b + 6, a + 6)
        }
        val base = v.size
        v += listOf(listOf(-0.48, 0.0, 0.0), listOf(-0.72, 0.0, 0.17), listOf(-0.66, 0.0, 0.0), listOf(-0.72, 0.0, -0.17))
        f += listOf(base, base + 1, base + 2, base + 3)
        val verts = v.scaled(0.2)
        val mat = patchUnderwater(jsNew(THREE.MeshStandardMaterial, jsObj {
            this.color = 0x8a9ea0; roughness = 0.35; metalness = 0.3; side = THREE.DoubleSide
        }))
        val rnd = Mulberry(31)
        for (i in 0 until 11) {
            val m = mesh(verts, f, mat, flat = false)
            m.rotation.order = "ZYX"
            space.add(m)
            val r = 0.9 + (rnd.next() - 0.5) * 0.5
            val ph = i * 0.42 + rnd.next() * 0.2
            val w = -0.011
            val dz = (rnd.next() - 0.5) * 0.5
            animated += { fr ->
                m.position.set(1.2 + r * cos(fr * w + ph) + 0.12 * sin(fr * 0.03 + i), -2.6 + r * 0.7 * sin(fr * w + ph),
                    -1.35 + dz + 0.08 * sin(fr * 0.04 + i * 1.7))
                m.rotation.set(0, 0, fr * w + ph - PI / 2 + 0.12 * sin(fr * 0.6 + i))
            }
        }
    }

    private fun fallingLeaves() {
        val ys = listOf(0.0, 0.22, 0.5, 0.78, 1.0)
        val half = listOf(0.0, 0.34, 0.5, 0.34, 0.0)
        val v = ys.map { listOf(0.0, it, 0.0) }.toMutableList()
        for (i in listOf(1, 2, 3)) {
            val w = half[i] * 0.46
            v += listOf(-w, ys[i], 0.16 * w)
            v += listOf(w, ys[i], 0.16 * w)
        }
        val faces = listOf(listOf(0, 5, 1), listOf(1, 5, 7), listOf(1, 7, 2), listOf(2, 7, 9), listOf(2, 9, 3), listOf(3, 9, 4),
            listOf(0, 1, 6), listOf(1, 8, 6), listOf(1, 2, 8), listOf(2, 10, 8), listOf(2, 3, 10), listOf(3, 4, 10))
        val verts = v.scaled(0.12)
        val mat = jsNew(THREE.MeshStandardMaterial, jsObj { this.color = 0xa8a446; roughness = 0.6; side = THREE.DoubleSide })
        val starts = listOf(listOf(-0.4, 0.1, 7.2, 0.0), listOf(0.6, 0.9, 7.6, 2.4), listOf(-1.6, -0.6, 7.0, 4.5))
        for ((i, s0) in starts.withIndex()) {
            val (x, y, z, d) = s0
            val m = mesh(verts, faces, mat)
            space.add(m)
            val s = 0.0075 + i * 0.0012
            val delay = floor(d * 30 / 2)
            val cycle = 900.0   // the render's 10 s plays once; here each leaf falls again every 30 s
            animated += { fr ->
                val tt = max(fr % cycle - delay, 0.0)
                val zz = max(z - tt * s, 0.006)
                val alive = min(max((z - tt * s - 0.006) * 4, 0.0), 1.0)
                m.position.set(x + 0.35 * sin(tt * 0.045 + i) + tt * 0.006, y + 0.25 * cos(tt * 0.05 + i) - tt * 0.004, zz)
                m.rotation.set(1.2 * sin(tt * 0.09 + i) * alive, 0.9 * cos(tt * 0.07) * alive, tt * 0.02 + i)
            }
        }
    }
}
