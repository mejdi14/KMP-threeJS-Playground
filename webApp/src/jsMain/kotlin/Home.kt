import island.IslandViewer
import island.ViewerTheme
import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import kotlin.math.roundToInt

private fun node(id: String) = document.getElementById(id) as HTMLElement

/** The home screen: the live island diorama on a light stage, with a floating view dock. */
fun startHome() {
    val loading = node("loading")
    val stats = node("stats")
    val viewer = IslandViewer(
        canvas = document.getElementById("island-view") as HTMLCanvasElement,
        theme = ViewerTheme.LIGHT,
        dataBase = "island-data",
        isoDistance = 48.0,
        onProgress = { p ->
            val pct = (p * 100).roundToInt()
            node("loadtext").textContent = "Loading island · $pct%"
            node("loadbar").style.width = "$pct%"
        },
        onReady = { loading.hidden = true },
        onStatus = { s ->
            stats.textContent = "${s.fps} fps" + (if (s.resolution < 1) " · ${(s.resolution * 100).roundToInt()}% res" else "") +
                (if (s.plantDensity < 1) " · ${(s.plantDensity * 100).roundToInt()}% plants" else "")
        },
        onError = { err ->
            console.error(err)
            loading.classList.add("error")
            node("loadtext").textContent = "The island could not load. Reload the page to try again."
        },
    )

    val reset = node("btn-reset")
    val orbit = node("btn-orbit")
    val pause = node("btn-pause")
    reset.addEventListener("click", {
        viewer.autoRotate = false
        orbit.setAttribute("aria-pressed", "false")
        viewer.isoView()
    })
    orbit.addEventListener("click", {
        viewer.autoRotate = !viewer.autoRotate
        orbit.setAttribute("aria-pressed", viewer.autoRotate.toString())
    })
    fun showPaused() {
        pause.setAttribute("aria-pressed", viewer.paused.toString())
        val label = if (viewer.paused) "Resume motion" else "Pause motion"
        pause.setAttribute("aria-label", label)
        pause.setAttribute("title", label)
    }
    showPaused()
    pause.addEventListener("click", {
        viewer.paused = !viewer.paused
        showPaused()
    })
}
