# Progress

## Completed

- Read the reference's scene, sculpting, audio, post-processing, capture, and mastering source. Recorded the relevant techniques and provenance in `REFERENCE.md`.
- Replaced the web application entry point with a Kotlin/JS and Three.js player. The original `shared` module is outside the film build.
- Built the bus-stop set, weathered surfaces, two procedural characters, deterministic camera and choreography, wind, sky, lens pass, and synthesized stereo ambience.
- Reviewed all five story beats at 1080p. The second pass closed roof gaps, improved the cat’s limb continuity, cleared the boy’s legs of the bench, softened the shrubs, and pulled the final composition closer. The final pass cleaned up the sign crop and eave seam and refined the airborne silhouette and settled tail.
- Tested play, pause, restart, keyboard scrubbing, sound toggle, and playback through 5.00 seconds in the browser.
- Mastered the film using a separate Chrome DevTools capture for each integer frame. FFprobe decoded 300 H.264 frames at 1920 × 1080 and 60 fps and measured both the video and stereo AAC stream at 5.000 seconds.
- Reviewed the encoded film across the full timeline. All five 1920 × 1080 stills matched byte-for-byte when captured in a fresh Chrome profile with only the still indices sampled.
- Packaged the production browser build and tested offline startup directly from the extracted `index.html`.

## Integration

Time sampling is absolute. Chrome on Apple Metal is the mastering renderer. GPU, driver, and browser differences may change exact pixels across machines.
