# The Wind at the Bus Stop

The deliverable is one original 5-second, 1920 × 1080, 60 fps film and a live procedural player. Use Kotlin Multiplatform's JS target for scene construction and animation, Three.js for rendering, GLSL for effects, and FFmpeg for the master. The starter `shared` module is independent of the film.

## Scene conventions

- Y is up. The shelter opens toward positive Z. The bench seat top is y = 0.66.
- The boy sits left of the cat in world space. Keep both faces legible from the low front three-quarter camera. Use a continuous dolly with no cut.
- Establish from 0 to 1 s, approach from 1 to 2 s, anticipate and jump from 2 to 3 s, glance from 3 to 4 s, smile and settle from 4 to 5 s.
- Generate every visible detail in code. Use original geometry, palettes and shaders. Keep the reference film's characters, scenery, code and assets out of this project.
- Prefer soft organic forms, legible silhouettes, varied vegetation, matte material, warm light and cool distance. Review renders at the story beats and use the footage to guide changes.

## Modules

- `Three.kt` provides Three.js interop and shared constructor and material helpers.
- `Timeline.kt` defines `FilmFormat` and `FilmShot`. Sample animation by absolute seconds. Use seeded randomness for static variation and evaluate wind by time.
- `BusStopShot.kt` owns scene assembly and camera. `Characters.kt` owns modeling and performance. `Environment.kt` and `Vegetation.kt` own set and planting.
- `Atmosphere.kt` owns sky and airborne detail. `FilmRenderer.kt` owns presentation and post. `Sound.kt` owns deterministic procedural audio.
- `Main.kt` binds the reusable scene and renderer to the web player. `tools/export.mjs` drives indexed capture and FFmpeg.

Check `PROGRESS.md` for integration and visual review notes. Commit meaningful milestones locally.
