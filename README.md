# The Wind at the Bus Stop

A five-second, single-shot procedural film. At a late-summer bus stop, a tabby approaches a seated boy, jumps onto his bench, and curls up beside him. The browser renders the scene live with Kotlin/JS, Three.js, and GLSL. The soundtrack is a synthesized countryside ambience with wind, swallows, and paw contacts.

## Watch

- `deliverables/the-wind-at-the-bus-stop.mp4` is the 1920 × 1080, 60 fps H.264 master with stereo audio.
- `deliverables/stills/` contains five full-resolution PNGs from the master’s frame sequence.
- `deliverables/browser-player.zip` contains the standalone live browser build. Extract it and open `index.html` in a browser with WebGL 2.

Play or pause with the canvas, the play button, or Space. Scrubbing pauses at the selected position. Restart returns to the opening and keeps the current play/pause state. Sound begins on playback and can be muted independently.

## Run from source

Use a WebGL 2 browser and a JDK 21 installation. The Gradle wrapper resolves the Kotlin/JS and npm dependencies on the first build.

```sh
./gradlew :webApp:jsBrowserDevelopmentRun
```

Open the local URL printed by Gradle. To serve the production distribution, run:

```sh
./gradlew :webApp:jsBrowserDistribution
python3 -m http.server 4173 --bind 127.0.0.1 --directory webApp/build/dist/js/productionExecutable
```

Then open [the local player](http://127.0.0.1:4173/).

## Export

Install Node.js 22 or newer, Chrome or Chromium, and FFmpeg with `libx264` and AAC. Build the production distribution, then run:

```sh
node tools/export.mjs
node tools/export.mjs --stills-only --out /tmp/bus-stop-review
```

The script starts an isolated browser and a loopback server. For every integer frame from 0 through 299 it calls `window.film.drawFrame(index)`, reads the rendered canvas as PNG, and pipes it to FFmpeg. It generates the WAV from the same procedural score used for browser playback. Rendering can take longer than five seconds and still produces a 300-frame, 5.000-second video. To select a browser explicitly, pass `--browser` or set `CHROME_PATH`. Run `node tools/export.mjs --help` for all options.

To build another short, implement `FilmShot` in `webApp/src/jsMain/kotlin` with a scene, camera, focus distance, and `FilmFormat`. Evaluate poses, wind, and camera at the absolute time passed to `sample`. Use seeded generation during construction. Wire the new shot and score in `Main.kt`, and set the output name and still frame selections at the top of `tools/export.mjs`. The script reads the rest of the render format from the new film.

## How it works

| Module | Technique |
| --- | --- |
| Characters | Smooth-union distance fields carve the head, cheeks, paw pads, and other organic forms. Surface nets turn the fields into indexed meshes. Swept locks and whiskers, vertex paint, eyelids, a mouth morph, and fabric geometry build up detail close to the camera. |
| Choreography | The cat’s walk phases its four legs independently. Crouch, extension, a ballistic-shaped flight arc, and landing compression change the silhouette through the jump. The boy’s eye movement precedes the head and shoulder turn. Blinks, breathing, ear twitches, and tail motion continue through the shot. |
| Environment | Seeded color and geometry variation weather the timber and stagger the roof shingles. In-world canvas signs and timetables are drawn by code. A common height field places the road, hills, plants, stones, and utility poles. The large linden grows along tapering curved limbs. |
| Vegetation and atmosphere | Varying blade, stem, petal, and leaf geometry builds the meadow. Wind follows a position-dependent shader with matching shadow displacement. The sky layers advected fractal cloud fields over a horizon gradient. Fog and drifting flecks give the view depth. |
| Camera and rendering | A continuous dolly eases from the whole shelter toward the bench. A warm directional key, cool bounce, and shadow mapping shape the set. A depth-aware screen pass adds soft focus falloff, local contact occlusion, restrained grading, and grain. |
| Audio | Seeded filtered noise and shaped oscillators synthesize wind and birds. Time-coded transients add soft steps and landing detail. The score uses 48 kHz stereo PCM before encoding. |

See [REFERENCE.md](REFERENCE.md) for the source study and [PROGRESS.md](PROGRESS.md) for integration and visual review notes.
# KMP-threeJS-Playground
