# Progress

## First master

- Read the reference's scene, sculpting, audio, post-processing, capture, and mastering source. Recorded the relevant techniques and provenance in `REFERENCE.md`.
- Replaced the web application entry point with a Kotlin/JS and Three.js player. The original `shared` module is outside the film build.
- Built the bus-stop set, weathered surfaces, two procedural characters, deterministic camera and choreography, wind, sky, lens pass, and synthesized stereo ambience.
- Reviewed all five story beats at 1080p. The second pass closed roof gaps, improved the cat’s limb continuity, cleared the boy’s legs of the bench, softened the shrubs, and pulled the final composition closer. The final pass cleaned up the sign crop and eave seam and refined the airborne silhouette and settled tail.
- Tested play, pause, restart, keyboard scrubbing, sound toggle, and playback through 5.00 seconds in the browser.
- Mastered the film using a separate Chrome DevTools capture for each integer frame. FFprobe decoded 300 H.264 frames at 1920 × 1080 and 60 fps and measured both the video and stereo AAC stream at 5.000 seconds.
- Reviewed the encoded film across the full timeline. All five 1920 × 1080 stills matched byte-for-byte when captured in a fresh Chrome profile with only the still indices sampled.
- Packaged the production browser build and tested offline startup directly from the extracted `index.html`.

## Still-first art revision

The baseline was the encoded MP4. A ten-frame contact sheet and a 4.4-second frame showed the blank shirt, nearly unreadable gaze, cylindrical cat silhouette and tall brown wall competing with the leads. The technique-by-technique assessment is in [REFERENCE.md](REFERENCE.md).

Review on the Chrome Metal renderer used frame 286 at 1920 × 1080 throughout.

| Render | What changed after looking at the frame |
| --- | --- |
| First portrait | The open bay gave the boy a silhouette. The new eyes were legible, but the fixed-depth cat nose disappeared and the far eye floated outside the cheek. The row of houses and poles rose directly behind the heads. Reprojected the face marks onto the sculpt, shifted the hamlet, softened the smile and opened the framing. |
| Offered hand | The fingers, nose and eyelines needed a common destination. Reposed the back and forelegs for a seated cat, added a weighted arm gesture, and composed the shot around the space between them. Planted hanging racemes on the inner header where the camera could see them. |
| Summer hat | The crown initially intersected the hair and the station plaque was cropped by the top edge. Refit the hat around the hair, moved the plaque to the rear header and turned the cat toward the hand. |
| Contact | The curled tail dipped through the slats. Recomputed its rest height in the pitched body's coordinates. Lowered the final aim to give the shoes clearance and added soft occlusion under the cat and child. |
| Surface finish | Inspected the fur, nose, laces and bag at full resolution. Slimmed the cheek tufts, solved the shoe surface for the laces, reshaped the satchel and fitted its hardware. A fur-shader identifier collided with the leaf-light shader during one capture. Renamed it and made console errors fail future exports. |

## Integration

Time sampling is absolute. Chrome on Apple Metal is the mastering renderer. GPU, driver, and browser differences may change exact pixels across machines.
