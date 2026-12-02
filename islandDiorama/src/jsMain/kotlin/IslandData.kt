package island

import kotlinx.browser.window
import org.khronos.webgl.ArrayBuffer
import org.khronos.webgl.Float32Array
import org.khronos.webgl.Int16Array
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint16Array
import org.khronos.webgl.Uint32Array
import org.khronos.webgl.Uint8Array
import org.khronos.webgl.get
import org.khronos.webgl.set
import kotlin.js.Promise
import kotlin.math.pow

/**
 * The island as exported by `scripts/web_export.py`: a JSON manifest plus binary chunks.
 * Coordinates are already three.js Y-up. Every descriptor is {file, offset, count, type}.
 */
class IslandData(val manifest: dynamic, private val buffers: Map<String, ArrayBuffer>) {

    fun view(d: dynamic): dynamic {
        val buf = buffers.getValue(d.file as String)
        val off = d.offset as Int
        val n = d.count as Int
        return when (d.type as String) {
            "f32" -> Float32Array(buf, off, n)
            "u32" -> Uint32Array(buf, off, n)
            "u16" -> Uint16Array(buf, off, n)
            "i16" -> Int16Array(buf, off, n)
            "u8" -> Uint8Array(buf, off, n)
            "i8" -> Int8Array(buf, off, n)
            else -> error("unknown chunk type ${d.type}")
        }
    }

    companion object {
        private val BINARIES = listOf("terrain.bin", "static.bin")

        /** Loads the manifest and binaries, reporting overall progress as 0..1. */
        fun load(base: String, onProgress: (Double) -> Unit): Promise<IslandData> {
            val loaded = DoubleArray(BINARIES.size)
            val totals = DoubleArray(BINARIES.size)
            fun report() {
                val total = totals.sum()
                if (total > 0) onProgress((loaded.sum() / total).coerceAtMost(0.99))
            }
            val manifest = window.fetch("$base/island.json").then { r -> r.json() }.unsafeCast<Promise<dynamic>>()
            val bins = BINARIES.mapIndexed { i, name ->
                fetchBinary("$base/$name", { got, total -> loaded[i] = got; totals[i] = total; report() })
                    .then { buf -> name to buf }
            }
            return Promise.all(bins.toTypedArray()).then { pairs ->
                manifest.then { m: dynamic -> IslandData(m, pairs.toMap()) }
            }.unsafeCast<Promise<IslandData>>()
        }

        /**
         * Streams a binary file. Hosts that will not serve raw binaries get a base64 text twin
         * (`name.b64.txt`), which is tried when the binary itself is missing.
         */
        private fun fetchBinary(url: String, progress: (Double, Double) -> Unit): Promise<ArrayBuffer> =
            window.fetch(url).then { res ->
                if (res.ok) readStream(res.asDynamic(), progress)
                else window.fetch(url.removeSuffix(".bin") + ".b64.txt").then { alt ->
                    if (!alt.ok) error("$url: HTTP ${res.status}")
                    alt.text().then { txt -> decodeBase64(txt) }
                }
            }.unsafeCast<Promise<ArrayBuffer>>()

        private fun readStream(res: dynamic, progress: (Double, Double) -> Unit): Promise<ArrayBuffer> {
            val total = ((res.headers.get("content-length") as String?)?.toDoubleOrNull()) ?: 0.0
            val reader = res.body.getReader()
            val chunks = mutableListOf<Uint8Array>()
            var got = 0
            fun pump(): Promise<ArrayBuffer> = (reader.read() as Promise<dynamic>).then { r: dynamic ->
                if (r.done as Boolean) {
                    val out = Uint8Array(got)
                    var o = 0
                    for (c in chunks) { out.set(c, o); o += c.length }
                    out.buffer
                } else {
                    val v = r.value.unsafeCast<Uint8Array>()
                    chunks.add(v)
                    got += v.length
                    progress(got.toDouble(), if (total > 0) total else got.toDouble())
                    pump()
                }
            }.unsafeCast<Promise<ArrayBuffer>>()
            return pump()
        }

        private fun decodeBase64(text: String): ArrayBuffer {
            val bin = window.atob(text.filterNot { it.isWhitespace() })
            val out = Uint8Array(bin.length)
            for (i in bin.indices) out[i] = bin[i].code.toByte()
            return out.buffer
        }
    }
}

/** sRGB-encoded bytes to linear floats, for vertex colours three expects in linear space. */
fun srgbBytesToLinear(u8: Uint8Array): Float32Array {
    val lut = FloatArray(256) { i ->
        val c = i / 255.0
        (if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)).toFloat()
    }
    val out = Float32Array(u8.length)
    for (i in 0 until u8.length) out[i] = lut[u8[i].toInt() and 0xff]
    return out
}

/** Deterministic per-set random numbers, so instance colours do not change between visits. */
class Mulberry(private var seed: Int) {
    fun next(): Double {
        seed += 0x6D2B79F5
        var t = seed
        t = (t xor (t ushr 15)) * (1 or t)
        t = (t + ((t xor (t ushr 7)) * (61 or t))) xor t
        return ((t xor (t ushr 14)).toUInt().toDouble()) / 4294967296.0
    }
}
