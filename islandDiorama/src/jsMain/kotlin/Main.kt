package island

import kotlinx.browser.document
import org.w3c.dom.HTMLCanvasElement
import org.w3c.dom.HTMLElement
import kotlin.math.roundToInt

private fun el(id: String) = document.getElementById(id) as HTMLElement

/** The island's own presentation page (dark backdrop, title and a control strip). */
fun main() {
    lateinit var baseStats: String
    val viewer = IslandViewer(
        canvas = document.getElementById("stage") as HTMLCanvasElement,
        theme = ViewerTheme.DARK,
        onProgress = { p ->
            val pct = (p * 100).roundToInt()
            el("loadtext").textContent = "Loading island · $pct%"
            el("loadbar").style.width = "$pct%"
        },
        onReady = { s ->
            el("loading").hidden = true
            baseStats = "${(s.triangles / 1e6).asDynamic().toFixed(1)}M triangles"
            el("stats").textContent = baseStats
        },
        onStatus = { s ->
            el("stats").textContent = "$baseStats · ${s.fps} fps · ${(s.resolution * 100).roundToInt()}% res" +
                (if (s.plantDensity < 1) " · ${(s.plantDensity * 100).roundToInt()}% plants" else "")
        },
        onError = { err ->
            console.error(err)
            el("loadtext").textContent = "The island could not load (${err.message}). Reload the page to try again."
            el("loadtext").classList.add("error")
        },
    )
    el("btn-pause").setAttribute("aria-pressed", viewer.paused.toString())
    el("btn-reset").addEventListener("click", {
        viewer.autoRotate = false
        el("btn-orbit").setAttribute("aria-pressed", "false")
        viewer.isoView()
    })
    el("btn-orbit").addEventListener("click", {
        viewer.autoRotate = !viewer.autoRotate
        el("btn-orbit").setAttribute("aria-pressed", viewer.autoRotate.toString())
    })
    el("btn-pause").addEventListener("click", {
        viewer.paused = !viewer.paused
        el("btn-pause").setAttribute("aria-pressed", viewer.paused.toString())
    })
}
