# Lille Métro — Reference & Asset Pack ("La Ligne Dorée")

Adaptation of Prasenjit's **"The Golden Line"** (`@prasenx`, Three.js endless cinematic train ride transitioning from golden hour → sunset → dusk) to the **Lille Métro (Ilévia / VAL)**, built with **headless Blender 5.3.0 Python (`bpy`)** exporting `.glb` assets for **Three.js (`0.183.2`)**.

---

## 1. Inspiration Breakdown: *The Golden Line* → *Lille Métro*

| Element | *The Golden Line* (`@prasenx`) | *Lille Métro* Adaptation |
|---|---|---|
| **Hero Vehicle** | Vintage steam locomotive + dining car | Driverless rubber-tyred **Siemens VAL 208** (2-car, 26 m) or **Alstom Metropolis BOA** (4-car, 52 m) |
| **Signature View** | Velvet window seat + driver's cab + director auto-cut | **Front panoramic windshield seat** (iconic driverless view down the guideway), side window seat, elevated viaduct tracking shot, station flyby, director mode |
| **Track / Structure** | Ballasted steel rail + stone viaduct + tunnels | **Elevated precast concrete viaduct** with flat rubber-tyre running strips, **white-painted steel lateral guide rails**, central cable trench, and concrete tunnel portals |
| **Lighting & Mood** | Continuous Golden Hour → Sunset → Dusk/Blue Hour; train & town lights auto-activate | Same continuous Golden Hour → Sunset → Dusk arc; warm train interior coves, LED headlights, station Platform Screen Door (PSD) strips, red-brick house windows, and Beffroi floodlights turn on as dusk falls |
| **Scenery Loop** | Wheat fields, rivers, pine forests, station towns, viaduct | **Lille elevated viaduct** over **Flemish red-brick townhouses** (*briques rouges*), **Canal de la Deûle**, tree-lined boulevards, **elevated glass & brick metro station** (*Quatre Cantons* / *Porte d'Arras* style), concrete trench/tunnel portal (*Triolo* style), and the **Beffroi de l'Hôtel de Ville** on the horizon |
| **Atmospheric FX** | World-space steam puffs, distance haze, ACES + bloom | Subtle golden-hour volumetric haze, warm headlight cones at dusk, reflective canal water, speed-synced tunnel/viaduct light strobes |

---

## 2. Rolling Stock Specs (1 Blender Unit = 1 Meter)

### Option A — Siemens VAL 208 *(Classic Lille Icon)*
- **Dimensions (2-car trainset):**
  - Width: `2.08 m`
  - Height: `3.27 m`
  - Length: `26.0 m` (`~13.0 m` per car, linked by external coupler, no interior gangway)
- **Exterior cues** (verified in `photos/val208_exterior.jpg`, `photos/val208_front_depot.jpg`):
  - Tall, narrow white fiberglass nose framing a **large trapezoidal dark-tinted panoramic windshield** (`VAL 208` badge bottom-left, fleet number e.g. `P87` top-left).
  - Crisp **red horizontal pinstripe** under the windshield above the dark charcoal lower skirt and recessed headlight/taillight pods.
  - 3 full-height dark-framed glass sliding doors per car side; bevelled dark-grey roof panels.
- **Interior cues** (verified in `photos/val208_interior.jpg`):
  - Signature **turquoise/teal molded seats** (`#3DA8A6`) and matching teal linoleum floor (`#458D91`).
  - Brushed stainless-steel vertical grab poles (angled V-poles at doors + central aisle stanchions).
  - Continuous overhead luminous coves flanking a dark perforated metallic ceiling spine.
  - Unobstructed **front panoramic window** looking directly down the track.

### Option B — Alstom Metropolis BOA *(New 52 m Line 1 Flagship)*
- **Dimensions (4-car articulated trainset):**
  - Width: `2.08 m`
  - Height: `~3.27 m`
  - Length: `52.0 m` (full open walk-through "boa" gangways between cars)
- **Exterior cues** (verified in `photos/alstom_boa_triolo.jpg`):
  - Sculpted glossy white nose with a bold **Ilévia red (`#E30613`) horseshoe surround** framing the curved panoramic front glass.
  - Dot-matrix LED headlight smile below the windshield; visible horizontal rubber guide wheels at the leading bogie.
  - Flush white/light-grey roof with low-profile HVAC modules and continuous dark side window band.

---

## 3. Infrastructure & Lille Environment Specs

### Elevated Concrete Viaduct (`photos/viaduct_quatre_cantons.jpg`, `photos/station_porte_darras.jpg`, `photos/val208_exterior.jpg`)
- **Deck height:** `~6.5–7.5 m` above street level; modular spans `~22–26 m` between fluted/chamfered concrete piers.
- **Guideway cross-section (per track):**
  - Twin flat concrete running pads for rubber tyres (`gauge ~1.62 m` center-to-center).
  - Recessed central drainage/cable trench.
  - Twin **white-painted steel lateral guide rails** (`~0.35 m` above running surface) + white rounded trackside sensor bollards.
  - Precast concrete side parapets (`~1.1 m` high above deck) with vertical expansion joints and subtle weathered streaks.

### Elevated Station & Signage (`photos/viaduct_quatre_cantons.jpg`, `photos/alstom_boa_triolo.jpg`)
- **Platform:** `26 m` (VAL 208) or `52 m` (BOA) side platforms with **full-height glass Platform Screen Doors (PSD)** and overhead LED status strips.
- **Architecture:** Red-brick ground-floor plinth + white concrete fascia + bronze/amber reflective curtain-wall glazing (Quatre Cantons style).
- **Signage:** Iconic square white pylon with red **`M` (Métro de Lille)** emblem, plus Ilévia line badges (`M1` yellow `#F5C400`, `M2` red `#E30613`).

### Lille Skyline & Roadside Scenery (`photos/lille_beffroi.jpg`, `photos/station_porte_darras.jpg`)
- **Flemish red-brick row houses:** 2–4 stories, warm terracotta/red brick (`#9E4735`–`#B85A42`), white-framed tall windows, dark slate pitched roofs, occasional stepped gables (*pignons à pas de moineau*).
- **Hero landmark:** **Beffroi de l'Hôtel de Ville de Lille** (`104 m` tall) — red-brick shaft with pale concrete Art Deco vertical ribs, circular golden clock faces, and stepped concrete lantern spire.
- **Trench / Tunnel Portal:** Concrete retaining walls with stepped planter blocks (Triolo style) transitioning cleanly into a lit concrete tunnel segment.

---

## 4. Color Palette Reference

| Role | Hex | Notes |
|---|---|---|
| Body White (VAL / BOA) | `#EEF0F2` | Matte-satin painted fiberglass (`roughness ~0.28`) |
| Ilévia Red Accent | `#E30613` | BOA nose surround, VAL pinstripe, `M` logo |
| Window Tint / Frame | `#1A1E24` | Dark smoked glass + anodized aluminum mullions |
| VAL 208 Interior Teal | `#3DA8A6` | Molded seats & handrails accents |
| Viaduct Concrete | `#9E9A92` | Weathered precast concrete (`roughness ~0.82`) |
| Flemish Red Brick | `#9C4A38` | Terraced houses & Beffroi shaft |
| Golden Hour Sun | `#FFAE5C` | Low elevation (`8°–14°`) transitioning to `#FF6B3D` → dusk `#263554` |
| Warm Interior / Lamp Glow | `#FFE0A8` | Emissive cabin coves, house windows, streetlamps |

---

## 5. Collected Local Reference Photos (`photos/`)

| File | Subject | Size | License | Source |
|---|---|---|---|---|
| `photos/val208_exterior.jpg` | VAL 208 (`P87`) on curved concrete guideway | 355 KB | GFDL 1.2 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Ligne_1_du_m%C3%A9tro_de_Lille_M%C3%A9tropole_-_Garage-atelier_des_Quatre_Cantons_(01).JPG) |
| `photos/val208_front_depot.jpg` | VAL 208 front & side elevation detail | 348 KB | GFDL 1.2 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Ligne_1_du_m%C3%A9tro_de_Lille_M%C3%A9tropole_-_Garage_du_CHR_B-Calmette_(01).JPG) |
| `photos/val208_interior.jpg` | VAL 208 interior (teal seats, grab poles, front window) | 120 KB | CC BY-SA 3.0 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Inside_VAL_208_(Lille_Metro).jpg) |
| `photos/alstom_boa_triolo.jpg` | Alstom Metropolis BOA 52m emerging from Triolo portal | 524 KB | CC BY 4.0 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Alstom_Metropolis_BOA_218_-_Triolo.jpg) |
| `photos/viaduct_quatre_cantons.jpg` | Elevated concrete viaduct & Quatre Cantons station | 137 KB | CC BY 4.0 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Villeneuve_d%27Ascq.-_Station_Quatre_Cantons_-_Grand_Stade_(Lille-metro).jpg) |
| `photos/station_porte_darras.jpg` | Elevated viaduct girder, fluted piers, red-brick houses, `M` sign | 296 KB | GFDL 1.2 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Ligne_2_du_m%C3%A9tro_de_Lille-M%C3%A9tropole_-_Station_Porte_d%27Arras_(01).JPG) |
| `photos/lille_beffroi.jpg` | Beffroi de l'Hôtel de Ville de Lille (skyline hero) | 612 KB | CC BY-SA 4.0 | [Wikimedia Commons](https://commons.wikimedia.org/wiki/File:Lille_beffroi_hotel_de_ville.jpg) |

---

## 6. Collected CC0 Starter Assets (`assets/`)

Ready for both **Blender 5.3.0** look-dev/baking and **Three.js `0.183.2`**:

| Asset | Path | Resolution / Maps | License | Source |
|---|---|---|---|---|
| **Sunset / Golden Hour HDRI** | `assets/evening_road_01_puresky_1k.hdr` | 1K `.hdr` (1.25 MB) | CC0 | [Poly Haven](https://polyhaven.com/a/evening_road_01_puresky) |
| **Flemish Red Brick PBR** | `assets/brick/red_brick_03_*.jpg` | 1K Diffuse, OpenGL Normal, Roughness | CC0 | [Poly Haven](https://polyhaven.com/a/red_brick_03) |
| **Precast Viaduct Concrete PBR** | `assets/concrete/preconcrete_wall_001_*.jpg` | 1K Diffuse, OpenGL Normal, Roughness | CC0 | [Poly Haven](https://polyhaven.com/a/preconcrete_wall_001) |

Full machine-readable metadata is stored in `manifest.json`.

---

## 7. Local Toolchain Verified

- **Blender:** `5.3.0` (`/opt/homebrew/bin/blender`, Python `3.13.13`, Apple M5 Metal GPU, `io_scene_gltf2` enabled)
- **Three.js:** `0.183.2` (matches `lagoonDrift` / `kyotoGarden` KMP JS setup)
- **Planned Modular Blender Pipeline** (mirroring `lagoonDrift/blender/`):
  1. `build_train.py` → `lille_metro_train.glb` (VAL 208 or Alstom BOA with interior + glowing headlights/cabin coves)
  2. `build_viaduct.py` → `viaduct_kit.glb` (repeatable elevated viaduct span, piers, rubber-tyre guideway, lateral guide rails, tunnel portal)
  3. `build_station.py` → `station_kit.glb` (elevated glass/brick station, Platform Screen Doors, `M` pylon sign)
  4. `build_lille_city.py` → `lille_city_pack.glb` (Flemish red-brick townhouse variants, Lille Beffroi hero landmark, streetlamps, trees)
