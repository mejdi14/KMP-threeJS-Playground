/** The scene is a pure sample of this clock. Preview and capture share the same scene. */
data class FilmFormat(val width: Int, val height: Int, val fps: Int, val frameCount: Int) {
    init {
        require(width > 0 && height > 0 && fps > 0 && frameCount > 0)
    }

    val duration: Double get() = frameCount.toDouble() / fps
    val aspectRatio: Double get() = width.toDouble() / height

    fun timeAt(frame: Int): Double {
        require(frame in 0 until frameCount) { "Frame $frame is outside the film" }
        return frame.toDouble() / fps
    }
}

interface FilmShot {
    val format: FilmFormat
    val scene: dynamic
    val camera: dynamic
    val focusDistance: Double
    fun sample(time: Double)
}
