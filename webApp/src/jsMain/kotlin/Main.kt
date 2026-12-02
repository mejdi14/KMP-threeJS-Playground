import kotlin.math.roundToInt

private val browser: dynamic = js("window")
private val document: dynamic = js("document")

/** One bundle, two pages: the island home screen (index.html) and the film player (film.html). */
fun main() {
    if (document.body.dataset.page == "film") startFilm() else startHome()
}

private fun startFilm() {
    try {
        val capture = (browser.location.search as String).contains("capture=1")
        document.body.classList.toggle("capture", capture)
        val canvas = document.getElementById("film-view")
        val status = document.getElementById("status")
        val shot = BusStopShot()
        val renderer = FilmRenderer(canvas, shot, capture)
        val format = shot.format
        val score by lazy { MeadowSound(format) }

        if (capture) {
            renderer.resize(format.width, format.height)
            renderer.draw(0.0)
        } else {
            FilmPlayer(renderer, format, AudioPlayback(browser, score)).initialize()
        }

        val api = opts(
            "canvas" to canvas,
            "width" to format.width,
            "height" to format.height,
            "fps" to format.fps,
            "frameCount" to format.frameCount,
            "drawFrame" to { index: Int -> renderer.draw(format.timeAt(index)); Unit },
            "wav" to { score.wav() }
        )
        browser.film = api
        status.hidden = true
    } catch (error: Throwable) {
        val message = error.message ?: error.toString()
        browser.filmError = message
        document.getElementById("status").textContent = "The film could not start. Enable WebGL 2 and reload."
        browser.console.error(error)
    }
}

private class FilmPlayer(
    private val renderer: FilmRenderer,
    private val format: FilmFormat,
    private val audio: AudioPlayback
) {
    private val screen = document.getElementById("screen")
    private val playButton = document.getElementById("play")
    private val restartButton = document.getElementById("restart")
    private val soundButton = document.getElementById("sound")
    private val fullscreenButton = document.getElementById("fullscreen")
    private val timeline = document.getElementById("timeline")
    private val clock = document.getElementById("clock")
    private var seconds = 0.0
    private var anchor = 0.0
    private var playing = false
    private var withSound = true
    private var animation = 0

    fun initialize() {
        screen.style.setProperty("--frame-ratio", format.aspectRatio.toString())
        playButton.addEventListener("click", { _: dynamic -> toggle() })
        restartButton.addEventListener("click", { _: dynamic ->
            val resume = playing
            pause()
            seek(0.0)
            if (resume) play()
        })
        timeline.addEventListener("input", { _: dynamic ->
            pause()
            seek(timeline.valueAsNumber as Double)
        })
        soundButton.addEventListener("click", { _: dynamic ->
            withSound = !withSound
            soundButton.setAttribute("aria-pressed", withSound)
            soundButton.textContent = if (withSound) "Sound on" else "Sound off"
            if (playing && withSound) audio.play(seconds, ::playhead) else audio.stop()
        })
        fullscreenButton.addEventListener("click", { _: dynamic ->
            if (document.fullscreenElement != null) document.exitFullscreen()
            else screen.requestFullscreen().catch { _: dynamic -> Unit }
        })
        if (screen.requestFullscreen == null) fullscreenButton.hidden = true
        renderer.canvas.addEventListener("click", { _: dynamic -> toggle() })
        document.addEventListener("keydown", { event: dynamic ->
            if (event.code == "Space" && (event.target == document.body || event.target == renderer.canvas)) {
                event.preventDefault()
                toggle()
            }
        })
        browser.addEventListener("resize", { _: dynamic -> sizeScreen() })
        document.addEventListener("fullscreenchange", { _: dynamic -> sizeScreen() })

        timeline.max = format.duration.toString()
        timeline.step = (1.0 / format.fps).toString()
        for (control in arrayOf(playButton, restartButton, soundButton, fullscreenButton, timeline)) {
            control.disabled = false
        }
        sizeScreen()
    }

    private fun sizeScreen() {
        val bounds = screen.getBoundingClientRect()
        val ratio = (browser.devicePixelRatio as Double).coerceIn(1.0, 1.6)
        val available = minOf(bounds.width as Double, (bounds.height as Double) * format.aspectRatio)
        val pixelWidth = (ratio * available).roundToInt().coerceIn(minOf(320, format.width), format.width)
        renderer.resize(pixelWidth, (pixelWidth / format.aspectRatio).roundToInt().coerceAtLeast(1))
        renderer.draw(seconds)
    }

    private fun toggle() {
        if (playing) pause() else play()
    }

    private fun playhead(): Double = ((browser.performance.now() as Double) / 1000.0 - anchor)
        .coerceIn(0.0, format.duration)

    private fun play() {
        if (seconds >= format.duration - .0001) seek(0.0)
        anchor = (browser.performance.now() as Double) / 1000.0 - seconds
        playing = true
        setPlayLabel()
        if (withSound) audio.play(seconds, ::playhead)
        animation = browser.requestAnimationFrame(::advance)
    }

    private fun advance(timestamp: Double) {
        seek(timestamp / 1000.0 - anchor)
        if (seconds < format.duration) animation = browser.requestAnimationFrame(::advance) else pause()
    }

    private fun pause() {
        if (!playing) return
        playing = false
        browser.cancelAnimationFrame(animation)
        audio.stop()
        setPlayLabel()
    }

    private fun setPlayLabel() {
        playButton.setAttribute("aria-label", if (playing) "Pause film" else "Play film")
        playButton.setAttribute("data-playing", playing)
    }

    private fun seek(time: Double) {
        seconds = time.coerceIn(0.0, format.duration)
        renderer.draw(seconds)
        timeline.value = seconds.toString()
        val centiseconds = (seconds * 100).roundToInt()
        val timeDisplay = "${centiseconds / 100}.${(centiseconds % 100).toString().padStart(2, '0')}"
        clock.textContent = "${timeDisplay} / ${format.duration} s"
        timeline.setAttribute("aria-valuetext", "$timeDisplay seconds")
        timeline.style.setProperty("--progress", "${seconds / format.duration * 100}%")
    }
}
