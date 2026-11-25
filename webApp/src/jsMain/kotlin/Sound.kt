import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

private const val SAMPLE_RATE = 48_000
private const val TAU = 2.0 * PI

/** A fixed score of wind, distant swallows, and cloth and paw detail. */
class MeadowSound(format: FilmFormat) {
    private val samples = (format.duration * SAMPLE_RATE).toInt()
    private val left = FloatArray(samples)
    private val right = FloatArray(samples)

    init {
        val swallows = doubleArrayOf(.30, .50, .73, 2.96, 3.11, 3.33, 4.27, 4.45)
        val pawBeats = doubleArrayOf(.96, 1.11, 1.26, 1.42, 1.58, 1.74, 1.90, 2.04, 2.30, 2.94, 3.04)
        var state = 0x16878d52
        var wind = 0.0
        var rustle = 0.0
        var side = 0.0
        for (i in left.indices) {
            val t = i.toDouble() / SAMPLE_RATE
            state = state xor (state shl 13)
            state = state xor (state ushr 17)
            state = state xor (state shl 5)
            val n = state.toDouble() / Int.MAX_VALUE
            wind += (n - wind) * .010
            rustle += (n - rustle) * .116
            side += (wind - side) * .0023

            val gust = .71 + .15 * sin(TAU * (.39 * t + .10)) + .10 * sin(TAU * .83 * t)
            val breeze = gust * (.53 * wind + .11 * (rustle - wind))
            var birds = 0.0
            for ((j, note) in swallows.withIndex()) {
                val age = t - note
                if (age in 0.0..0.103) {
                    val f = 1310.0 + (j % 3) * 210
                    val phase = TAU * (f * age + 9800.0 * age * age - 43000.0 * age * age * age)
                    val envelope = sin(PI * age / .103)
                    birds += (.010 * sin(phase) + .0033 * sin(2.008 * phase)) * envelope * envelope
                }
            }

            var footContact = 0.0
            for ((j, beat) in pawBeats.withIndex()) {
                val age = t - beat
                if (age in 0.0..0.093) {
                    val attack = (age * 240.0).coerceAtMost(1.0)
                    val ring = sin(TAU * ((48.0 + j * 2.0) * age - 50.0 * age * age))
                    val cloth = (.13 * rustle + .006 * ring) * exp(-age * 53.0)
                    footContact += attack * cloth * if (j >= 9) 1.30 else .58
                }
            }

            val grass = (sin(TAU * 2634.0 * t + .83 * sin(TAU * 18.7 * t)) * .0019) *
                (.55 + .45 * sin(TAU * 2.8 * t))
            val level = 1.65 * sqrt((t / .095).coerceAtMost(1.0)) * ((format.duration - t) / .32).coerceIn(0.0, 1.0)
            left[i] = ((breeze - .12 * side + .77 * birds + .68 * footContact + grass) * level).toFloat()
            right[i] = ((breeze + .19 * side + 1.13 * birds + footContact + .74 * grass) * level).toFloat()
        }
    }

    fun audioBuffer(context: dynamic): dynamic {
        val buffer = context.createBuffer(2, samples, SAMPLE_RATE)
        buffer.getChannelData(0).set(left)
        buffer.getChannelData(1).set(right)
        return buffer
    }

    fun wav(): dynamic {
        val dataSize = samples * 4
        val bytes = js("new Uint8Array(44 + dataSize)")
        val view = js("new DataView(bytes.buffer)")
        fun label(offset: Int, name: String) {
            for (i in name.indices) view.setUint8(offset + i, name[i].code)
        }
        label(0, "RIFF")
        view.setUint32(4, 36 + dataSize, true)
        label(8, "WAVE")
        label(12, "fmt ")
        view.setUint32(16, 16, true)
        view.setUint16(20, 1, true)
        view.setUint16(22, 2, true)
        view.setUint32(24, SAMPLE_RATE, true)
        view.setUint32(28, SAMPLE_RATE * 4, true)
        view.setUint16(32, 4, true)
        view.setUint16(34, 16, true)
        label(36, "data")
        view.setUint32(40, dataSize, true)
        for (i in left.indices) {
            view.setInt16(44 + 4 * i, (left[i].coerceIn(-1f, 1f) * 32767).toInt(), true)
            view.setInt16(46 + 4 * i, (right[i].coerceIn(-1f, 1f) * 32767).toInt(), true)
        }
        return bytes
    }
}

class AudioPlayback(private val window: dynamic, private val score: MeadowSound) {
    private var context: dynamic = null
    private var samples: dynamic = null
    private var source: dynamic = null
    private var playbackId = 0

    fun play(time: Double, currentTime: () -> Double) {
        stop()
        val constructor = window.AudioContext ?: window.webkitAudioContext ?: return
        if (context == null) {
            context = make(constructor)
            samples = score.audioBuffer(context)
        }
        val id = playbackId
        if (context.state == "running") {
            start(time)
        } else {
            context.resume().then {
                if (id == playbackId) start(currentTime())
            }.catch { _: dynamic -> Unit }
        }
    }

    private fun start(time: Double) {
        if (time >= (samples.duration as Double)) return
        source = context.createBufferSource()
        source.buffer = samples
        source.connect(context.destination)
        source.start(0, time)
    }

    fun stop() {
        playbackId++
        source?.stop()
        source?.disconnect()
        source = null
    }
}
