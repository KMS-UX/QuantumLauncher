# QUARK 3D Avatar — Production Log

Parallel art-asset track, not part of the Tree 1.5 Launcher milestone tree (M0–M7) and not
blocking Checkpoint β. Mirrors `BUILD_LOG.md`'s "resume here" discipline for this track's own
Blender/asset pipeline. Directions on where this eventually plugs into the app are in
`BUILD_LOG.md`'s Phase-1-planning entry (workflow discussion before this log existed).

## Decisions locked (Director, this track)
- **Render path: Hybrid.** Pre-rendered Blender frames (neutral-value, alpha-matted, one per
  posture — NOT pre-tinted per hue) + a real-time AGSL overlay shader in-app for rim glow / edge
  fade / data-particle threads, tinted live from the existing `PhosphorHueRuntime`. Avoids an
  N-postures × 3-hues baked-asset explosion.
- **Scope: new dedicated "QUARK Core App" surface.** Does NOT replace the existing
  Canvas-drawn `QuarkMascot` (`audio/…/QuarkMascot.kt`) used inline in AUDIO etc. — that stays as
  the lightweight small-context glyph.
- **Palette: RESOLVED (Director, 2026-08-20, Phase 4 kickoff session).** QUARK is a guardrail
  exception, not a violation: the four physical materials (Ceramic, Synth-Skin, Graphite, Metal
  Alloy — locked, concept-sheet-accurate hex values) stay their real-world material colors
  permanently, in every hue mode. They were never phosphor colors in either comparison render —
  the `palette_compare` renders only ever swapped the emissive accent (spine conduit, headband),
  not the body — so this wasn't actually the "8-token vs phosphor-collapsed body" choice the
  Phase 3c framing implied; flagged and corrected before locking anything in, per this track's own
  "flag forks, verify don't eyeball" discipline. What's actually decided: the emissive accent is
  the only thing hue-aware, and it's tinted **live at runtime by the Phase 4 AGSL overlay shader**
  from `PhosphorHueRuntime` — consistent with the render-path decision above (pre-rendered frames
  are neutral-value, not pre-tinted per hue). The `sheet_neutral` bake (`#E6F1FF`, the sheet's own
  "Neutral"/rest-state token) is therefore the correct default for the static pre-rendered frames
  — already what `main()` ships — and needs no code change; `phosphor_green` was a preview of what
  the live shader's GREEN-hue tint will look like, not an alternate bake to ship. **The `CLAUDE.md`
  "phosphor only / no off-palette colors" guardrail is satisfied**: the one hue-bearing element
  (the accent) is phosphor-driven and single-sourced from `PhosphorHueRuntime`; the body materials
  are an explicitly Director-approved exception for this one photoreal/holographic surface, not an
  off-palette violation of the rule elsewhere in the app.

## ■ Era 1 (Phases 1–6) — building QUARK as a 3D character. CLOSED.

*Condensed 2026-08-22. ~1,900 lines of build narrative for a path whose artefacts were deleted in
Phases 14–15 and whose renders are gone. What is kept below is everything that still constrains the
code, plus the negative results worth not repeating.*

**What it was.** QUARK modelled from scratch in Blender: a procedural bmesh base mesh and rig,
voxel-remesh retopology to ~21k quads, UV unwrap, a procedural panel/plate material system, baked
base-colour / roughness / normal / AO / emission maps, hand knuckles and separate toe geometry, a
posture library, and a lighting/lens/raytracing pass. Exported to GLB and taken end to end on device
through SceneView.

**Why it lost.** A good stylised character, but a different order of craft from the Director's
reference art, and several sessions could not close that gap. Superseded by the native-art route
(Phase 14); model, textures and renders deleted in Phase 15.

### Findings that outlived it

- **The anthropometric canon was wrong, and flagging beat fixing.** The mesh was built on the classic
  Loomis 7.5-head canon: scaled to 167 cm it put the knee landmark at 33–36 cm where two real
  anthropometric sources put it at 51–61 cm. Raised to the Director rather than silently corrected;
  the Director chose the corrected variant, applied in Phase 4a as a continuous compression
  transform. **This is the origin of this track's standing rule that proportion and look choices go
  to the Director, not into code.**

- **A regression caught by the file's own topology check, not by eye.** The correction produced a
  disconnected mesh fragment. Several wrong theories were chased before dumping the fragment's raw
  vertex coordinates, which pointed at the real cause: `ring()` had no `axis='Y'` mode, so one ring
  varied the wrong pair of axes. **The lesson stuck: dump the data rather than reason about it.**

- **Verification by rendering, not by reading the code.** Repeatedly decisive here — the ear
  audio-module was implemented, rendered, seen to be wrong (an axis-aligned material-region box can
  only make a rectangle, never a small circle) and walked back in the same pass. One texture bake
  silently failed and was caught only because the output PNGs were opened directly.

- **SceneView/Filament, still true today:** a second Filament `Engine` created after a first is
  destroyed **in the same Activity renders NOTHING** — no error, clean logcat. One SceneView, kept
  alive, was the workaround. (Moot since Phase 18 removed SceneView, but it cost a session to find.)

- **The palette guardrail conflict, resolved by the Director (Phase 4 kickoff):** QUARK is an
  exception to "phosphor only" — her art keeps its own colour, and the phosphor treatment is applied
  as a live tint rather than baked. That decision is why `PHOSPHOR TINT` is a control and not a
  constant.

---


## ■ Era 2 (Phases 7–13) — reconstruction → native art. CLOSED.

*Condensed 2026-08-22. The splat and relief paths are both cut (Phases 14 and 18). Kept below: the
two hard SDK limits that closed whole options, and the plate pipeline, which is still live — every
plate the app ships came out of it.*

### The two findings that closed options permanently

- **SceneView 4.22.0 renders Gaussian splats ISOTROPICALLY.** It never packs the per-gaussian
  rotations, so surface detail cannot be sharp on that path *regardless of source quality*. This is
  not a tuning problem and it ended the TripoSplat route outright (Phase 8, after a long hunt that
  assumed a yaw bug).
- **A custom `CameraNode` renders nothing.** SceneView's `DefaultCameraNode` carries framing a bare
  `rememberCameraNode` does not, so tilt parallax was applied by rotating the MODEL instead. At
  ±10° that is visually equivalent (Phase 7).

### The Gatebox presentation (Phase 7) and the plates (Phase 9)

The Director's reference art is dead-on front-facing, and the specified presentation — a projection
housing, front-on, static at rest — never needs a viewing angle the plate does not already contain.
So the plates are shown AS the art, and nothing reconstructs anything. That is the decision the whole
current build rests on.

**Chroma key (`comfy/chroma_key.py`, live):** the art is delivered on flat magenta, and the subject
is entirely blue/cyan, so `R−G` separates them outright — background +235..+238 against subject
−35..−52. Measured residual spill **0.000%**. Despill clamps R to G, which is safe because the
subject never has R > G anywhere. This is exact, not an approximation.

### The state plates (Phase 12) — still the live pipeline

`comfy/flux2_state_plates.py`, Flux 2 Klein 4B fp8, all installed locally, no download.

- **Denoise is the whole ballgame.** ComfyUI's own template starts from an EMPTY latent, i.e. it
  *regenerates* with the source as conditioning only — and the first WARN plate came back with the
  right expression on a subtly different face and hair. Starting from the **encoded source** with
  `SplitSigmasDenoise` on the tail of the schedule makes it a true edit. **0.45** for SCAN and WARN.
- **HAPPY needs 0.30.** At 0.45 the model reads "smile" as a broad open one however the prompt is
  worded; the prompt also had to say what NOT to do. Director's pick from a side-by-side.
- **A shared crop box is mandatory.** Keyed independently each plate gets its own tight bbox and the
  avatar jumps a few pixels on every state change. The bust set is cropped to the union box
  `(121, 40, 900, 996)`; the body set to `(227, 26, 793, 1024)` (Phase 18).

### The housing (Phases 10–13)

The DA3 relief and its tilt parallax lived here and are gone (Phase 18). What survives is the
housing's design language and two rules:

- **WARN drives the HOUSING, not just the plate.** Red inside the art alone measured as merely
  legible; the alert has to be carried by the surface the Operator is already looking at.
- **Animate the PROJECTION, never the character.** The house rule that QUARK is static at rest is
  about *her*, not about the apparatus projecting her — which is what makes the AMBIENT carrier and,
  later, B1's materialise and B3's emitter cadence house-style legal. With AMBIENT off the surface
  is pixel-identical frame to frame; that has been re-verified in every phase since.

Two deliberate house-style departures were opened here and are still live: the **320 ms crossfade**
between states (the style says stepped) and the **AMBIENT loop** (the style says zero idle redraw).
Both were asked for, both are behind controls.

---


## Phase 14 — the native-art route, and everything else removed

**Director's decision: QUARK ships as native art.** The plates are shown as the art they are, with
no reconstruction step anywhere in the pipeline. The four other paths the track evaluated are out.

### Removed from the build

Dead render paths are not left switched off — a mode nobody uses is a thing every future session has
to read past before it can work.

| removed | |
|---|---|
| `assets/models/quark.glb` | 8.53 MB — the Blender/MPFB character model |
| `assets/models/quark_{body,bust,head,holo}.spz` | 12.17 MB — four TripoSplat reconstructions |
| `drawable-nodpi/posture_*.png` | 3.06 MB — the Phase 4b pre-rendered posture frames |
| `drawable-nodpi/quark_plate_bust.png` | 1.77 MB — superseded by `quark_state_idle` |
| `ui/effects/QuarkAvatarShader.kt` | the AGSL green-dominance colour key, dead with the frames it keyed |
| `DemoPosture.kt` | superseded by `QuarkState` |
| `RenderMode.BAKED_2D / MODEL_3D / SPLAT_*` | five modes down to three |

`QuarkSceneView.kt` went from **318 lines to 117** — it had become mostly splat machinery
(percentile fitting, sort-camera counter-rotation, per-gaussian scale trimming) and none of that has
a job any more.

**One measurement I cannot reconcile, stated rather than smoothed over.** The APK went 262.28 → 
261.47 MB, a 0.81 MB drop for ~25.5 MB of removed source assets. What I *can* verify by reading the
APK directly is its current composition: **10.24 MB of QUARK assets total** (relief 3.22, four state
plates 5.11, body plate 1.42, voice 0.50), and none of the deleted files present. The pre-cleanup
figure on disk was probably not a build containing all of them. **No saving is claimed** — the
composition above is the number that was actually measured.

For scale, the APK is dominated by things unrelated to this track: `classes.dex` 28.62 MB,
`classes21.dex` 26.29, `libonnxruntime.so` 24.63, `liblitertlm_jni.so` 24.46 + 20.53, `libmaplibre.so`
10.74 + 10.62.

### Archived, not deleted

`art/quark-avatar/archive/` with a README explaining what each path was and why it lost. The
measurements in this log only mean anything next to the artefacts they were measured on.

One real dependency had to be broken first: `da3_relief_mesh.py` and `flux2_state_plates.py` both
imported their HTTP transport from `triposplat_reference_to_splat.py`, which would have made the
archive load-bearing. Extracted to `comfy/comfy_client.py`.

### Deliberately NOT removed

`blender/` and `reference/` stay. `blender/` is hand-authored source and one of its scripts
(`05_relief_cleanup.py`) is **live** in the relief pipeline; `reference/` is the Director's art and
what every plate is measured against. Removing either is a decision, not a cleanup — flagged rather
than taken.

### What the live route is now

    reference plate (magenta key)
        -> comfy/chroma_key.py                 exact matte, shared crop box
        -> comfy/flux2_state_plates.py         IDLE / SCAN / HAPPY / WARN
        -> res/drawable-nodpi/quark_state_*    PLATE_BUST, crossfaded
        -> comfy/da3_relief_mesh.py            depth as geometry, art as texture
           + blender/scripts/05_relief_cleanup.py
           + comfy/glb_unlit_patch.py
        -> assets/models/quark_relief_bust.glb RELIEF_BUST, tilt parallax

Three render modes, all native art. Verified on the Pixel_10a after the cull: plate renders, states
cycle, housing responds, no crash.

---

## Phase 15 — the archive goes, the laser disc goes, and A1 is armed

Two Director instructions, both narrow, plus the readiness check the workplan asks for.

### The floor pool read as a laser disc, so it is gone

`ui/scene/QuarkHologramOverlay.kt`. The housing drew two ovals on `FLOOR_FRACTION` — a radial
gradient pool and a hard bright core line — whose job (Phase 13) was to make QUARK read as
**projected into** the housing rather than pasted onto the background.

On device it does not do that job. At this framing the pool has no floor to sit on: it reads as a
bright cyan disc hanging in mid-screen, and it is the brightest thing on the surface, so it competes
with QUARK for the eye. Both ovals removed. Nothing else in the housing changed — column, ambient
sweep, scanlines and CRT falloff all stand — and `FLOOR_FRACTION` is still the line the figure is
framed standing on, it simply is not drawn any more.

`:quark-avatar:assembleDebug` green.

**What is now unproven, stated rather than assumed:** Phase 13 claimed the pool was one of three
surfaces WARN turned red (pool, column, CRT glow). It is now two. WARN was measured as
"unmistakable at a glance" *with* the pool; whether it still is, is a device question, not one this
can answer from the source. `QuarkState`'s comment has been corrected to say two rather than three.

**Also unproven:** whether QUARK still reads as projected rather than pasted without the pool. That
was the pool's stated purpose. The column alone may carry it; it may not. Both of these want the
same look on device.

### The archive is deleted, not archived

Phase 14 moved five dead render paths into `archive/` on the reasoning that "the measurements only
mean anything next to the artefacts they were measured on". **The Director has overruled that** —
the route is native art, and the dead paths are not coming back.

| deleted | |
|---|---|
| `archive/` | 84 MB — splats, the Blender GLB, posture frames, baked textures, QA renders |
| `blender/mpfb_test/` | 35 MB — the MPFB character-build experiments and their renders |
| `blender/quark_base.blend` + `.blend1` | 4.4 MB — the Blender character source |
| `hdri/photo_studio_01_2k.hdr` | 6.1 MB — lighting input for the Blender render scripts |
| `blender/scripts/01–04` | the MPFB build, anthro compare, posture library and glTF exporter |

**172 MB → 44 MB on disk.** Verified afterwards: `blender/` now holds exactly one file,
`scripts/05_relief_cleanup.py`, which is live in the relief pipeline; `comfy/`, `reference/`,
`renders/{plate,relief,state}` and `export/{relief,state}` — the whole live native-art route — are
untouched, and `:quark-avatar:assembleDebug` is green after the cull.

**Recoverability, honestly.** Everything above except roughly 26 MB was committed at some point and
restores with `git checkout`. The exception is `archive/export/splat`, `archive/renders/splat` and
`archive/comfy/` — never committed, now unrecoverable. The Director chose that explicitly with the
figure in front of them. What survives is the reasoning, which is in this log.

Two stale pointers to `archive/` were fixed rather than left to rot: the header comment in
`RenderMode.kt` and the provenance note in `comfy/comfy_client.py`.

### A1 readiness — checked, not assumed

The workplan's next item is A1 (relief the other three states). Its prerequisites are all live:

| | |
|---|---|
| ComfyUI on 127.0.0.1:8188 | HTTP 200 |
| DA3 mono large | installed, the model Phase 10 used |
| the four keyed plates | `export/state/{idle,scan,happy,warn}_keyed.png`, all on the shared crop box `(121, 40, 900, 996)` |
| existing relief | `export/relief/quark_relief_bust.glb` — the geometry A1 proposes to reuse |
| `blender/scripts/05_relief_cleanup.py` | survived the cull, still live |

The shared crop box is the thing that makes A1's one-mesh-four-textures plan plausible, and it is
confirmed present on all four. The depth-map diff that would *prove* it has not been run — that is
A1's first step, not a claim to make here.

Nothing committed.

---

## ■ Phases 16–17 — the relief gained expressions and a feathered edge. CLOSED.

*Condensed 2026-08-22. Both phases were relief work and the relief was cut in Phase 18, so the
method is kept and the narrative is not. The FRAMING half of Phase 17 is still live and is below.*

### A1 — one mesh, four textures (dead with the relief)

Proven before building rather than assumed: DA3 depth was run over all four keyed plates and diffed
over the eroded matte intersection — worst single-pixel disagreement **7/255**, mean ≤1.07, against
a relief whose own depth spanned ~29 levels. The expressions move the art, not the surface. And the
plates turned out to BE the relief's texture (same crop, different scale; 6.5/255 inside the matte),
so all four states cost **zero new bytes**. Verified by measuring the relief's state-to-state delta
against the flat plate's as a control: ratio 0.83–1.06 across all six pairs.

### A2 — the silhouette (dead with the relief)

The workplan blamed the hard 0.5 matte cutoff on semi-transparent hair. Measured, the matte was
**99.6% binary** — there were almost no such strands. The real defect was **crenellation**: one
vertex per source texel plus a binary keep/drop quantises the outline into a texel-resolution
staircase. Cutoff → 0.004 plus `alphaMode: BLEND` cut roughness from **17.48 to 6.54 px RMS** and
matched the flat plate's edge softness exactly. A 3-ring `COLOR_0` vertex feather was then built,
measured (roughness 6.54 → 6.40, a 2% gain, while blurring the edge 4× past the reference) and
**removed** — recorded so nobody builds it twice.

*Also from A2: dropping `NORMAL` (the material is unlit, nothing reads them) and tightening Draco
quantisation took the relief 3.38 MB → 1.45 MB. The same lever applies to any future GLB.*

### Framing — STILL LIVE, and the method matters more than the numbers

QUARK is bottom-anchored: her plate runs off the bottom edge so the art's own cut never shows, and
the CRT falloff dissolves the approach to it. Three bugs, each of which presented as "nothing
happened", are worth keeping:

1. **`ContentScale.Fit` centres the bitmap inside whatever box it is given**, so a bottom-anchored
   offset is absorbed by the slack — measured as a 232 px shortfall. Size the layout box with
   `aspectRatio` off the painter's own intrinsic size.
2. **SceneView re-frames the scene**, so `centerOrigin` and `position` were both *exact* no-ops on
   the model. The surface had to be offset instead. (Moot now; SceneView is gone.)
3. **`Modifier.width` is clamped by the parent.** The FRAMING control produced four pixel-identical
   screenshots before this was found. `requiredWidth` ignores the incoming constraint.

**The method lesson, which cost two wrong answers:** the overhang constant was set twice from the
**maximum** of the silhouette's height profile, and was wrong both times. The maximum is a single
narrow notch. Read the distribution — for the body it said 0.08 where the max said 0.230, and for
the bust 0.05 where the max said 0.146 (Phase 19 corrected that one, and found the bust plate has no
cut at all).

The two modes are locked to the same size and position, calibrated by normalised cross-correlation
of their screenshots rather than by eye — which mattered, since eyeballing said `RELIEF_EXTENT`
1.625 and correlation said 1.222.

---


## Phase 18 — the relief is cut, QUARK stands up, and B1 scans her in

Three Director calls in one session: **ditch the DA3 relief** (the slicing), **present the full
figure** rather than a floating bust, and **build B1**.

### The relief, SceneView and 24.98 MB of native libraries are gone

Phase 17 took the relief's silhouette roughness from 17.48 to 6.54 px RMS and could not reach the
flat plate's 3.12 without giving up the shared textures that made it free. The Director's verdict on
the residual is that slicing on a face is not something you ship, and that settles it.

Removed: `QuarkSceneView.kt`, `QuarkReliefTexture.kt`, `QuarkTilt.kt`, `RenderMode.RELIEF_BUST`, the
TILT PARALLAX control, `assets/models/quark_relief_bust.glb`, the whole relief half of the art
pipeline (`relief_pipeline.py`, `da3_relief_mesh.py`, `da3_state_depth_check.py`,
`glb_unlit_patch.py`, `blender/`), and `quark_plate_body.png` — superseded by the new
`quark_body_idle`.

**APK 231.90 → 196.39 MB compressed, a 35.5 MB reclaim.** Larger than the 24.98 MB of
Filament/gltfio `.so` files across four ABIs, because SceneView's own classes came out of the dex
with them. `filament/sceneview` in the APK now measures **0.00 MB**. Tilt parallax goes with it, and
coming back means re-adding the dependency — which the Director accepted with the figure in front
of them.

### Four BODY state plates

The full figure had one pose and no expressions, so A1's four states existed only on the bust.
`flux2_state_plates.py` was run unchanged on `reference/QUARK_HOLOGRAM_FRONT.png` — the prompts
name the face and the accent glow, not the framing, so they transfer — and `body_state_key.py`
keys all four on the shared box `(227, 26, 793, 1024)`.

Result: four plates at **566x998**, visible area 57.9–58.5%, residual spill **0.000%** on every
one, ~1.0 MB each. `renders/state/body_four_states.png`.

Two differences from the bust run, both forced by the art rather than chosen:

* **`drop_base=False`.** `chroma_key.py` crops the bust's projection rings at 0.915 of the height.
  The body plate has no rings — it is cut at mid-thigh over flat magenta — so that crop would
  simply amputate her legs.
* **IDLE is resampled, not regenerated.** The generator runs at ~1 MP so the edits come back
  1024x1024 against a 1254x1254 reference. A shared crop box means nothing across two resolutions.

**A finding about the sampler that cost a sweep to learn.** WARN looked wrong at first pass, so it
was re-run at denoise 0.30 and 0.38 against the standing 0.45. **0.38 and 0.45 came back
byte-identical** — with `STEPS = 4`, `SplitSigmasDenoise` quantises the tail, so there are only
about four distinct denoise levels available on this graph and two of the three tested collapsed
onto the same one. 0.30 holds identity best but loses the red accent almost entirely (mean R-B
−105.2 against IDLE's −100.5, i.e. *bluer* than neutral). 0.45 keeps identity well enough and
puts real red on the ear modules and neck circuitry. Kept at 0.45.
`renders/state/body_warn_denoise_sweep.png`.

*Worth knowing for next time:* the body framing gives the model far less resolution on the face than
the bust did — at 1 MP over a full figure the head is a few hundred pixels — so expression edits
drift more here for the same denoise.

### Framing: the cut is not a line, and treating it as one buried her

`RenderMode.baseOverhang` is now per plate set, because the two cuts are shaped completely
differently and a shared constant is wrong for one of them.

The instructive part is the BODY. Measured off its matte, **88% of the columns run to within 0.05 of
the plate's bottom edge**; only the narrow notches beside and between the legs reach as high as
**0.230**. Sizing the overhang to that maximum — the first attempt, and the same reasoning that
was correct for the bust — hides the entire lower body to bury a few percent of the width. Thighs,
hands, the whole reason for using the full figure, all pushed off screen.

**0.08 is right**, and the notches that remain sit inside the CRT falloff, which dissolves them.
Verified by brightening the base region 4.5x: the figure runs continuously off the bottom edge with
no hard line anywhere.

| | BUST | BODY |
|---|---|---|
| shape of the cut | broad scallop across the chest | 88% flush to the edge, narrow notches |
| overhang | 0.17 | **0.08** |

FRAMING steps were rescaled for the body's 0.567 aspect — 0.9 / 1.0 / 1.25 / 1.5. Measured on
device, her top edge lands **37% / 29% / 14% / 12%** down the frame. **Default 100%**: head about a
quarter down, side margins on both edges, the figure running out of the bottom rather than ending in
it — the closest match to the Director's reference framing.
`renders/plate/device_body_framing_sweep.png`.

BODY is the default presentation now; BUST stays selectable and both sets carry all four states.

### B1 — the materialise

`QuarkMaterialise.kt`. Pure data, no Compose types, so the timing is testable without a device:

    0.00 -- 0.12   the emitter STRIKES at the bottom edge, fast up and slow down
    0.08 -- 0.78   a scan band travels from the bottom edge up past the top of the frame
    0.12 -- 0.82   the figure RESOLVES behind it, revealed bottom-up with a soft edge
    0.10 -- 0.90   the figure fades from nothing to full
    0.72 -- 1.00   the emitter falls back to rest

1400 ms end to end — an entrance, not a wait. The house style reserves PLEASE STANDBY for actual
waiting.

**The emitter is at the bottom edge and off-screen**, per the Director. It is the only placement
that works: the plates have no feet, so nothing can stand on a drawn base, and a drawn base was
already removed once for reading as a disc floating mid-frame. What gets drawn is only the *bloom*
the emitter throws back up into the frame.

**Two mechanics that had to be right:**

* The reveal mask is a full-canvas vertical gradient composited `DstIn`. Full-canvas because a blend
  mode only applies inside the bounds of what is drawn — a partial rect leaves everything above it
  untouched instead of erased.
* `CompositingStrategy.Offscreen` is mandatory. Without its own buffer the blend acts against what is
  already on screen, which here is the housing — so the mask would eat the projection column
  instead of the figure.

**This is reactive, so it is house-style clean** where the AMBIENT loop is a flagged departure. And
it genuinely stops. Eight unit tests cover the timing (monotonic reveal, band leaves, emitter
returns to rest, everything in range), and on device with AMBIENT off:

| | |
|---|---|
| static frames before the replay, 12 fps | mean abs diff **0.000** |
| two screencaps 2 s apart after it settles | mean abs diff **0.0000** |

`renders/state/device_materialise.png`.

### A measured regression from Phase 15, and a partial fix

Phase 15 removed the floor pool and flagged that WARN's "unmistakable at a glance" had been measured
*with* it. Now quantified: driving the housing to `--warn` moved the housing strip's R-B by **1.08
out of 255**. The column alone is drawn at alpha 0.016–0.10, so the colour had nothing bright to
land on. WARN's housing read was, in practice, not working.

B1's emitter bloom is reused as the fix: an alert state now burns the emitter at rest as well as
recolouring the housing, so the red has a bright element to sit on — and it is a projection
artefact at the bottom edge rather than the disc that was removed. Measured over the emitter band:

| | IDLE R−B | WARN R−B | delta |
|---|---|---|---|
| housing strip (colour only) | −7.57 | −7.12 | +0.45 |
| emitter band (colour + burn) | −18.22 | −6.31 | **+11.92** |

**Honest limit:** an 11x stronger signal, and on device it now reads as a warm glow rising from
below where before it read as nothing — but it is still *legible* rather than *loud*. If the
Director wants Phase 13's punch back, the lever is `ALERT_EMITTER` (0.75 today) or giving WARN a
housing element of its own.

Nothing committed.

---

## Phase 19 — the bust stops being cropped, and QUARK finally makes a sound

### FRAMING is two settings now

100% and 125%, defaulting to 100%, on the Director's call. 90% and 150% were only ever there to
bracket the judgement and the judgement has been made.

### The bust overhang was calibrated against a defect that no longer exists

Applying the body's measured approach to the bust turned up a mistake in Phase 17. Re-measured off
the plate itself:

| | |
|---|---|
| columns running flush to the plate's bottom edge | **99%** |
| bottom 15% of the plate that is OPAQUE | **98.8%**, at mean luminance ~190 |
| columns ending more than 0.05 above the edge | **0.5%** |

**There is no cut in the bust plate at all.** It is bright, opaque art right to its bottom edge. The
"hard black scalloped curve across her chest" that `BASE_OVERHANG = 0.17` was set to hide belonged to
the **DA3 relief's culled mesh boundary** — the relief was the mode being looked at when that
number was chosen, and the plate inherited it. With the relief gone (Phase 18) the constant was
cropping roughly **12% of her height** to hide nothing.

All that has to leave the frame is the plate's own straight bottom edge, so **0.05**. Verified on
device: at 100% and 125%, in both BODY and BUST, the bottom row of the frame is lit (mean luminance
~16 against a black ground) — the figure runs out of the frame in every combination and no cut is
visible anywhere. `renders/plate/device_framing_body_and_bust.png`.

*Method note worth carrying:* both times this constant has been wrong, it was wrong because it was
set from the **maximum** of the silhouette's height profile. The maximum is a single narrow notch.
The distribution is the thing to look at — for the body it said 0.08 where the max said 0.230, and
for the bust it says 0.05 where the max said 0.146.

**Flagged, not decided:** with the crop corrected, the BUST at 100% puts her head **49% down** the
frame, leaving the upper half empty (BODY sits at 29%). The bust plate is simply squarer, so the same
width buys less height. It reads better at 125% (36% down), which is one tap away. Whether the BUST
should default differently from the BODY is a look call.

---

### B2 — sound. It was already built, and unreachable

The workplan reads as though the sound needed writing. It did not. `SoundEngine` has existed since
M6 with the full house-style bank — the signature four, the supporting cues, **and QUARK's three
wordless chirps**, synthesised exactly as `design-tokens.md` specifies them:

    CHIRP_SCAN    600 -> 1050 Hz sine, rising interrogative
    CHIRP_HAPPY   880 + 1320 Hz two-note, 1980 Hz sparkle on top
    CHIRP_WARN    300/240 Hz square, 20 Hz tremolo -- the denial language
    BOOT_SWEEP    196 -> 880 Hz power-up sweep, "system alive"

QUARK could not play any of them, and the reason is the same structural one the workplan flags for
state wiring: **`SoundEngine` lived in `com.quantumos.shell.ui`, inside `:app`, and `:app` depends on
every docked module and never the reverse.** Her chirps had been in the build for three milestones
with no path from her own module to reach them.

**Moved to `:app-shell`**, beside the other things every module shares. The class is unchanged apart
from its package; `:app` constructed it in exactly one place (`QuantumRuntime`), so the move is a
one-line import change there. **Every docked module gains sound, not only the avatar** — COMMS,
FILES, OPTICS and the rest can now emit the same bank.

### Verified rather than assumed, twice over

The bank had never been tested; it was only ever known to compile. `synth()` is pure Kotlin — only
`blast()` touches Android — so it is now `internal` and covered by **7 JVM unit tests** in
`:app-shell`: every QUARK cue produces non-silent, non-clipping PCM (peak > 3000, ≤ 32767); the
signature four all exist; the cues are brief (≤ 600 ms, "functional, not cinematic"); the three
chirps are measurably distinct from each other; an unknown token yields **null** rather than a
placeholder beep; and WARN sits in the same weight class as ACCESS DENIED rather than chirping
brightly, which is what "shares the denial language" has to mean.

Then on device, by watching `dumpsys audio` create players:

| | |
|---|---|
| open the avatar | new AudioTrack — **BOOT_SWEEP** |
| STATE → SCAN / HAPPY / WARN | a new AudioTrack **each time** |
| STATE → IDLE | **no** new player |
| 4 s sitting idle | **no** new player |
| state change with STEALTH on | **no** new player — the gate holds |

IDLE is silent by design: it is rest, and the house style is explicit that sound is reactive rather
than ambient. The stealth gate was already in the engine and now has something in this module to
gate.

### Where the cue lives

On `QuarkState`, beside `line` and `housingAccent`, rather than in a `when` at the call site. The
plate, the voice line, the housing colour and the sound are four expressions of one state, and
splitting them across files is how they drift apart. The chirp fires on a state **edge**, not a
level — a remembered previous state — so rotating the device does not sound an alert.

Nothing committed.

---

## Phase 20 — B3: the projector speaks and powers down, and one draw-order bug fixed three things

### Framing is per mode now

`RenderMode.defaultFramingIndex`: **BODY opens at 100%, BUST at 125%** (Director's call — the bust
is squarer, 0.815 against 0.567, so the same width buys it much less height and it sat with its head
49% down the frame). Each mode also *remembers its own* framing choice rather than sharing one index,
so switching between them to compare no longer discards a deliberate change to the other.

### SPEAKING: the apparatus carries it, not a ring over her face

What was there: a stroked Compose circle expanding from the centre of the screen, inherited from the
pre-rendered-frames path. It spoke none of the housing's language — not a projection artefact, no
relationship to the emitter or the column, and the only round thing on the surface. Deleted.

What replaced it: **the emitter burns with her cadence** and the column brightens with it, so the
projector is visibly under load while she talks. Keeps the Phase 13 principle — the apparatus
moves, QUARK does not — and needs no new drawn element, because B1 already made the emitter the
place where the machine is.

The cadence is a **stepped 13-level table, not a sine** (`QuarkSpeaking.kt`). A sine reads as a
smooth ambient throb, which is both the wrong feeling and against the house rule that motion is
"stepped, not interpolated"; a table of levels held in turn reads as a machine keying a signal.
Thirteen because a prime step count against the loop keeps the pattern from settling into a visible
rhythm, and it never rests at zero because a projector carrying a voice is never fully off. Five unit
tests hold that shape — including one that asserts the signal is genuinely stepped by counting value
changes across 2000 samples, and one that asserts the step count is prime.

*(One of those tests failed first time at 13 changes against an expected 12. The test was wrong, not
the table: it sampled the closed interval, and phase 1.0 is the same instant as phase 0.)*

### STEALTH: a power-down, not an opacity multiply

What was there: `stealthDim = 0.35f` on the plate's colour matrix and nothing else. The housing went
on burning at full strength around a dimmed figure, which is the opposite of what going dark looks
like.

Now the **apparatus** powers down, as a 420 ms ramp rather than a switch: the column collapses toward
the emitter, everything the housing draws dims by 80%, the figure settles at 35%, and an ember is
left at the bottom edge so the unit reads as running dark rather than switched off. The house style
says Stealth is "dimmed" — QUARK stays legible, because Stealth is for operating unseen, not for
losing your assistant.

It also plays **STEALTH_DOWN / STEALTH_UP**, which the engine deliberately exempts from its own
stealth gate — those two cues *are* the sound of going dark and coming back, so they have to be
heard as everything else falls silent.

### The bug that was quietly costing three separate things

First measurement of SPEAKING put the housing corners at **1.02x their silent value**. That is
nothing, and the cause was draw ORDER: the emitter's bloom occupies the bottom 22% of the frame and
the CRT falloff paints black over the bottom 26% **after** it. The vignette was erasing the emitter.

The emitter now draws **last**, after the falloff. That is not a workaround, it is the correct
reading of what each element is for: the falloff exists to fade *content* to black at the edges, and
the emitter **is** the edge — it is the apparatus, not something being projected.

| measured in the housing corners / emitter band | before | after |
|---|---|---|
| SPEAKING vs silent | 1.02x | **1.85x**, frame spread 9.93 against 0.27 |
| WARN alert burn (R−B delta) | +11.92 | **+39.87** |
| STEALTH vs silent | — | 54% |

**The WARN row is the one that matters most.** Phases 18 and 19 both closed with the same caveat:
the alert was *legible* rather than *loud*, and Phase 15 had measured the housing colour alone at
1.08/255. It was never a strength problem — the alert burn was being vignetted away by the same
bug. At +39.87 it now reads as unmistakable red from below. **That caveat is closed.**

One retune followed: `STEALTH_EMBER` went 0.10 → **0.035**. Un-vignetted, the old value left Stealth
at 72% of normal brightness, which is brighter than a unit running dark has any business being.

### Still static at rest

`SPEAKING` and `STEALTH` are both reactive — the cadence animation exists only while she is
speaking. Two screencaps 3 s apart with everything off: **mean abs diff 0.0000.**

`renders/state/device_b3_speaking_stealth.png` — normal, speaking at an emitter peak, stealth
power-down, WARN alert burn.

Nothing committed.

---

## Phase 21 — B4: QUARK stops simulating the unit and starts reading it

Also: the speaking cadence slowed **1.4x**, 1300 → 1820 ms, on the Director's call. At the original
rate the emitter read as agitated rather than as a projector carrying a voice.

### The blocker was smaller than the workplan thought

The workplan has said since Phase 4b that this "needs the same cross-module extraction `:quark-brain`
needed — a real piece of work, not a wiring task". Recon before building found that most of the work
was already done years of phases ago:

- `QuantumStateEngine`, `QuantumLauncherState` and **`QuarkReflexPosture { IDLE, SCAN, HAPPY, WARN }`**
  — the exact four states — have always been in **`:core`**, which every module already depends on.
- `environment.isStealthMode` and `quarkBrain.activePosture` were already modelled.
- `toggleStealthMode()` and `dispatchQuarkReflex()` already existed as real mutators.

What could not be reached was the live **instance**, which `:app`'s `QuantumRuntime` object owns. So
this is a **publishing seam, not an extraction** — and Phase 19 had already proved the shape by
moving `SoundEngine` the same way.

### `QuantumStateRuntime`, in `:app-shell`

Deliberately the same shape as `PhosphorHueRuntime`, which solved the identical problem for the
active hue: one process-wide object beneath everything, `:app` feeds it at boot, docked modules read
it with `collectAsState()`. A second use of that seam confirms the pattern rather than inventing a
new one.

Two details that matter:

- **Before `:app` publishes, `masterState` reports defaults rather than null.** A docked module can
  be built and previewed without a booted launcher, and every consumer would otherwise need its own
  null branch. The actuators are no-ops until then for the same reason.
- **`publish()` is idempotent** — republishing the same engine returns early, so a re-entrant boot
  cannot stack a second collector on the same flow.

### `isSpeaking`: the one thing genuinely missing

Nothing in the model carried it. The voice engine knew QUARK was speaking and no surface could ask.
Added to `QuarkBrainState` in `:core`, raised in `QuantumRuntime`'s voice observer at `onStart`,
cleared at `onDone` **and in `stopCurrentSpeech()`** — a stopped utterance never reaches its
`onDone`, and the avatar would otherwise keep her emitter burning for a voice that had stopped.

It is deliberately **not** part of `dispatchQuarkReflex`: a posture change and the act of speaking
are different events with different lifetimes, and the posture persists after she stops. The reflex
now carries `isSpeaking` across rather than resetting it, so a posture raised mid-sentence cannot
silently claim she has finished.

*Inserting a field into the middle of a positional data-class constructor broke two existing
`QuarkBrainState(...)` call sites. The compiler caught both; they are named arguments now, which is
what they should have been.*

### The controls are real actuators

On the Director's call. STATE dispatches a genuine reflex and STEALTH calls `toggleStealthMode()`, so
the avatar is no longer a simulation of the unit running inside the unit.

**SPEAKING is a readout, not a control** — QUARK speaks because she has something to say, and faking
it here would put a second source of truth back on the screen. The row is labelled `LIVE -- SILENT` /
`LIVE -- SPEAKING` so it does not read as a dead toggle.

One consequence had to be handled: making the controls real created a **double-fire**. The avatar was
playing its own chirp on a state change, and the reflex dispatch now carries the cue token so the
engine plays one too. The local chirp is gone — the engine's path is the better one, because a
posture raised anywhere in the OS now sounds, not only one raised while this screen is open.

What stays local is **presentation**: RENDER, FRAMING, AMBIENT, MATERIALISE, PHOSPHOR TINT. Those are
how the avatar is drawn, not what the unit is doing.

### Verified through the LOG channel, not the screen

The avatar's own display is not proof — it reads back from `masterState`, so it changing only shows
the round trip. The proof that it reached the **OS** is the launcher's own LOG channel, read after
driving the avatar's rows:

    > QUARK_BRAIN: [AVATAR_PREVIEW] posture [SCAN]
    > QUARK_BRAIN: [AVATAR_PREVIEW] posture [HAPPY]
    > ENV: Stealth ENGAGED — emission dimmed

And the read direction shows in the same log — `QUARK_BRAIN: [ONLINE] posture [HAPPY]` and
`[VOICE_DONE] posture [IDLE]` are the launcher's own boot flow driving the posture the avatar
displays. Stealth released cleanly from the same row, so the toggle round-trips both ways. Zero
crashes (`grep -v adbd` first — `adbd` echoes the search string into logcat, which produced three
false positives across this session before it was noticed).

Nothing committed.

---

## Phase 22 — QUARK moves into the OS

The avatar track's whole point, finally connected: **the floating trigger opens QUARK herself, in one
tap.** W2 + W3 + W4 of the approved plan.

### W4 — the trigger is her face now

`reference/QUARKIcon.png` — her portrait in a circular HUD badge — replaces the drawn iris rings
that this file had labelled "static placeholder art, NOT the final QUARK mascot" since the day they
were written.

**Phosphor-tinted at draw time, not baked.** The source art measured mean saturation **0.55** — full
colour, and the house style is explicit that icons are themeable with the active phosphor and that
off-palette colour is not introduced. The bitmap is mapped luminance → active hue through a
ColorMatrix using the same Rec.709 weights the plates use, so one asset serves green, amber and cyan
and it re-tints live when the hue changes.

The art survives the treatment: its luminance spans the full 0–255, and at the trigger's **140 px**
footprint (52 dp on the test device) the face, the ring ticks and the QUARK wordmark all stay
legible rather than flattening into a disc. Downscaled 1254 → 256 px: **1795 KB → 131 KB**.

### W2 — the Assistant View IS QUARK

`ui/QuarkProjection.kt` extracts the whole presentation — plate, housing, materialise, emitter — as
a drop-in composable, and `QuarkAssistantActivity` draws it full-screen with the conversation and
command rail over her lower frame. The 132 dp ring-and-iris mark it replaces is **deleted**, not
switched off.

**It takes no state parameters, on purpose.** Posture, speaking and stealth all come from the one
live engine through `QuantumStateRuntime` (B4), so a caller cannot hand it a state that disagrees
with the unit. What a caller chooses is *presentation* — plate set, size, whether the ambient
carrier runs — because that belongs to the surface, not to what she is doing. The dev screen now
calls the same composable, so the two cannot drift.

The enabling step was one line: `:app` did not depend on `:quark-avatar`, which is why CONFIG had
been reaching the avatar by class-name string. `:app` → docked module is the allowed direction and
`:quark-avatar` depends only on `:core` and `:app-shell`, so it adds no cycle.

**One real defect, caught on device.** The first build put the acquisition panel's body text directly
on her lit chest plate, barely readable. Fixed with a vertical CRT-ground scrim — transparent across
her face, opaque by the time it reaches the copy. A gradient rather than a panel deliberately: it is
the falloff language the housing and App Shell already use, so it reads as the screen fading rather
than as a drawn box over her, which the house style forbids.

### W3 — QUARK's settings panel

Everything about *her*, in one place the Operator can find.

**What it replaces, and why that mattered.** The voice controls and the brain's kill switch were
behind a **triple-tap on the title**, described in the source as "visible only if you know to look".
As engineering scaffolding that was fine; as the only route to her voice model it was not. It is a
visible `QUARK ▾` control now, and the panel is grouped by what the Operator is thinking about —
**// MIND** (weights status, `[ MANAGE WEIGHTS ]`, fallback kill switch) then **// VOICE** (speech,
identity, `[ IMPORT VOICE MODEL ]`) — rather than by which subsystem owns each flag.

`forceAcquisition` is new: the model-acquisition panel had been shown only while `!brainLoaded`, so
once she was online there was **no way back to it** — no re-import, no way to see what was on the
device. `[ MANAGE WEIGHTS ]` reopens it.

*Placement was wrong first time:* nested in the title's centre column the panel expanded inside the
header Row and sat across the STOW control. It is a sibling below the header row now, full width.

**A correction to what this session first reported.** Recon initially concluded that the LLM download
route "is not surfaced in any UI" and that the Operator had no way to obtain the 2.59 GB brain. That
was wrong — `ModelAcquisitionPanel` already existed and does it properly on first run, with
progress, offline side-load instructions and error states. The real gap was narrower: no way to
reach it *after* load, and the voice half being hidden.

### Still outstanding

`QuarkModelConfig.DOWNLOAD_URL` is **`""`**. `[ ACQUIRE WEIGHTS ]` cannot download until that is
filled in; `PICK FILE` and `IMPORT FILE` work today. That is a Director decision about where the
weights are served from, not something to guess in code.

### Verified

Trigger → `QuarkAssistantActivity` confirmed by `dumpsys activity`; the panel's rows confirmed
present by `uiautomator`; zero crashes (`grep -v adbd` first). Full gate green: `:core`,
`:app-shell` and `:quark-avatar` tests plus `:app:assembleDebug`. APK **195.11 MB**.

Nothing committed.

---

## Phase 23 — W1: the C1 harness

`tools/c1_field_measure.py`. C1 has stayed open for eight phases because the Fold 6 has never been
connected. This makes the whole pass one command, so the moment it is plugged in the measurement is a
run rather than an afternoon of remembering how it was done.

### What it measures, and why those two things

**The AMBIENT loop's battery cost**, by coulomb counter (`/sys/class/power_supply/battery/
charge_counter`, microamp-hours) over matched windows with AMBIENT on and off. Not `dumpsys battery`:
that reports whole percent, which over five minutes is 0 or 1 and tells you nothing.

**Frame cost** via `dumpsys gfxinfo`, across four scenarios: idle with AMBIENT off, idle with AMBIENT
on, the materialise, and a state change.

Those are the two things the house style actually put at risk. QUARK is specified as "static at rest
(zero idle redraw)" *because* she sits on an always-visible surface on a battery-as-vitality tool,
and AMBIENT is a flagged departure from that rule whose cost decides whether it ships on by default.

### Three things it gets right that are easy to get wrong

**It refuses to fabricate.** On an emulator the battery section runs *not at all* and the report says
why, with a banner stating the run is a harness smoke-test and not C1 results. Detection is
`ro.hardware in (ranchu, goldfish)` OR `ro.build.characteristics` containing "emulator" OR a model
starting `sdk_` — three signals so that any one of them changing does not silently turn a VM into
"real hardware".

**It unplugs the battery.** The device is on USB because adb is on USB, so without
`dumpsys battery unplug` the whole window measures the charger. Restored in a `finally`, because a
device left unplugged reports as discharging until it is rebooted.

**It finds controls by label, never by coordinate.** C1's entire purpose is to run somewhere other
than the 1080x2424 phone everything was tuned on. Hard-coded taps would hit the wrong row on a Fold 6
and the run would confidently report numbers for the wrong thing.

It drives the **avatar dev screen** rather than the Assistant View, deliberately: since Phase 22 both
draw the same `QuarkProjection`, but only the dev screen exposes AMBIENT, so only it can do the A/B.
*That makes CONFIG's dev-preview row load-bearing for measurement* — it should not be retired
without giving this harness another way onto an instrumented surface.

### Smoke test, and one real result that does transfer

Run on the emulator. The harness executed end to end and produced no battery numbers, as designed.

The frame *timings* from a desktop GPU mean nothing for the Fold 6. But one row is not a timing, it
is a **correctness property**, and that one does transfer:

| scenario | frames rendered in 10 s |
|---|---|
| idle, AMBIENT off | **0** |
| idle, AMBIENT on | 601 |

Whether a Compose surface recomposes at all is device-independent. **Zero frames is the
zero-idle-redraw guarantee measured by the platform's own frame counter** — until now it had only
been shown by diffing screenshots, which cannot distinguish "not drawing" from "drawing the same
thing". And 601 frames is ~60/s of continuous redraw, which is precisely why the battery question
needs real hardware rather than an argument.

### One honesty fix the smoke test forced

The first run reported `p50 4950ms` for the AMBIENT-off row — percentiles computed over **zero
frames**. That reads like a five-second frame when it means the opposite. Percentiles are now blanked
whenever `frames == 0` and the row is annotated `no frames drawn`. A harness built to stop bad
numbers reaching this log should not be the thing that puts one in it.

Reports land in `renders/c1/c1-<model>-<timestamp>.md`.

Nothing committed.

---

## Phase 24 — the first real-hardware pass, and what nine phases of emulator work had hidden

The Director sideloaded to the Fold 6 and tested. **This is the first time this project has been run
on the target device**, and it immediately found things the emulator never would have.

That is now a standing rule, recorded in CLAUDE.md: after any major or significant change, build the
APK and hand it over for a Fold 6 pass.

### Fixed: nothing was ever full screen

Android's clock, signal and battery sat on top of the CRT surface on **every screen** — launcher,
QUARK, all nine modules. The cause was uniform and had been there from the start: all eleven
activities called `enableEdgeToEdge()`, and **nothing anywhere ever hid the system bars**.
`enableEdgeToEdge()` only means "draw BEHIND the bars"; it does not remove them.

For this product that is not cosmetic. The house style forbids a drawn bezel precisely so nothing
frames the phosphor, the launcher takes the HOME intent so it IS the surface, and a second OS's
status bar contradicts the whole premise — while also overlapping the App Shell's own nameplate,
which carries the information the Operator actually needs.

`app-shell/FieldUnitDisplay.kt`: one `engageFieldUnitDisplay()` helper, called from all eleven
activities in place of `enableEdgeToEdge()`, plus an `onWindowFocusChanged` hook that re-hides.
Behaviour is **transient, not sticky** — an edge swipe brings the bars back for a few seconds. A
field tool must not trap its Operator away from the system, and the Fold 6 is the Director's daily
phone; same reasoning as the M1 rollback rule. Verified on device: the QUANTUM OS nameplate now sits
at the very top with no clock, signal or battery anywhere.

### Fixed: QUARK could not be looked at — HOLSTER

Since Phase 22 she fills the Assistant View, with the conversation and rail over her lower frame —
permanently. `[ HOLSTER ]` in the header stows the log, the rail, the panels **and the scrim** (which
exists only to keep copy legible, so with no copy it was just dimming her for nothing). `[ DEPLOY ]`
is the way back, and it is in the header for the same reason the system bars are transient: never
strand the Operator.

### Diagnosed: the voice model was never imported, and nothing said so

The sherpa native libraries **are** in the APK for arm64, so that was not it. The Kokoro model is
deliberately not bundled and must be imported once — and selecting QUARK-H2 without it does not
error, it **silently falls back to the placeholder**, which from outside is exactly what "the voice
model did not work" looks like. Until Phase 22 the import control was behind a triple-tap nobody
would find.

The QUARK panel now reports it outright:

    MODEL          NOT IMPORTED
    MISSING: model.onnx · tokens.txt · espeak-ng-data/ · voices.bin
    [ IMPORT VOICE MODEL ]

`--warn` red when not ready, per the rule that red means access-denied rather than decoration. That
row would have answered the question on the spot.

### NOT reproduced: the phosphor sync failure

Reported: the hue did not propagate to CONFIG, MAPS and the other modules — only the launcher and
QUARK followed. **It does not reproduce on the emulator, and I could not find it by reading either.**

Ruled out by inspection: multi-process (there is none — statics are shared), a module holding its
own hue copy (CONFIG's ViewModel exposes `PhosphorHueRuntime.activeHue` itself, not a snapshot), any
module failing to pass `themeColor` (all nine pass it), and nav using different chrome (it collects
the runtime and threads `activeHue` down to `NavUi` and `MapCanvas`).

Ruled out by testing all three paths on device:

| path | result |
|---|---|
| cycle in CONFIG → launcher, MAPS, AUDIO | all followed |
| cycle in the Vitality panel → launcher, CONFIG | both followed |
| cycle, then `am force-stop`, then cold-launch CONFIG | persisted (`phosphor_hue=AMBER` in prefs) and correct |

*One measurement trap worth recording:* MAPS first read as "not synced" because the colour sampler
averaged in Android's location-permission dialog and MapLibre's tiles. Cropping to the nameplate
band showed it green like everything else. The screenshot is the evidence, not the mean.

**So this one is still open and needs the Director's repro:** which surface the hue was changed
FROM, which module showed the wrong colour, and whether that module had been opened before or after
the change. There is a real defect here — it was seen — but guessing at a fix for something that
cannot be reproduced is how a working path gets broken.

### One more thing the Fold 6 pass confirmed for free

The phosphor-tinted trigger badge (Phase 22) re-tints correctly across hues — visible amber in this
session's screenshots after the hue was cycled, having been cyan before.

Nothing committed.

---

## Phase 25 — the THINKING plate loses the furrowed brow

Director's call, 2026-08-22, alongside the Fold 6 audio round: the furrow is out. It reads as
displeasure rather than thought, and QUARK is a peer-grade aide, not a disapproving one.

### This is a revision of SCAN, not a fifth state

Worth stating plainly because the request came in as "the THINKING plate" and the codebase does not
have one under that name. Panel 04 defines **`SCAN (THINKING) — Focused. Analyzing. One moment.`** —
SCAN *is* the thinking state. And the shipped `scan` prompt in `flux2_state_plates.py` says, in so
many words, `brows a fraction drawn in`. So the thing to change was already identified by name in
the prompt that produced it; no new state, no new pipeline.

With the brow ruled out, the thinking has to live in the mouth instead. The Director gave three
directions, and every candidate below states the relaxed brow as an explicit **NOT** — the model
reaches for a furrow unprompted the moment the word "concentration" appears, which is presumably how
it got into the shipped plate in the first place.

### Results

Candidates are `think_a` / `think_b` / `think_c` in `flux2_state_plates.py`, seeds 10_004–10_006,
rendered from the same `QUARK_HOLOGRAMBUST_FRONT.png` source as every other state plate. Comparison
sheet: `renders/state/thinking_candidates_sheet.png`, built by the new `comfy/thinking_contact_sheet.py`
— head-crop only at a fixed crop box, because at full-bust size the entire difference between these
candidates is a few dozen pixels of mouth and a side-by-side of whole figures hides exactly the thing
being judged.

**A — lightly pressed lips, firm straight line. Works at denoise 0.30.** Reads composed and
attentive; clearly distinct from the IDLE source, which has a softer, fuller mouth. The safest of
the three and the closest to what ships today minus the furrow.

**B — questioning half-smirk. Works, but needed denoise 0.42–0.52, not 0.30.** At 0.30 it was
indistinguishable from A — the instruction simply did not land. This is the same restraint/uptake
trade-off HAPPY hit in Phase 12, but pulling in the opposite direction: HAPPY had to be pulled DOWN
to 0.30 to stop the model over-delivering a smile, while B had to be pushed UP because an asymmetric
micro-expression is a smaller ask than the model's default step size. Both d42 and d52 are on the
sheet; d52 is unmistakably a smirk and arguably drifts toward amused rather than considering, which
would put it in HAPPY's register. **Director's pick between d42 and d52 — flagged, not chosen here.**

**C — tongue against the inside of the cheek. NEGATIVE RESULT. Three attempts, no change.**
Rendered at denoise 0.40, 0.52 and — after a full rewrite — 0.55, and the mouth came back centred,
symmetrical and unchanged from the neutral plate every single time. The rewrite (`think_c2`) removed
the word "tongue" entirely and asked only for the visible geometry: lips pushed distinctly off-centre
to her left, left cheek visibly rounded and bulging, right cheek flat, with the softening words
("subtle", "gently") deleted. Still nothing. The only thing 0.55 changed was the neck circuitry,
which drifted asymmetric — i.e. the denoise budget went somewhere, just not to the mouth.

Reading: the model will not act on an instruction about a structure it cannot see, and restating it
as external geometry does not rescue it, because a one-sided closed-mouth bulge is not a shape this
model appears to hold a strong prior for. Pushing denoise further is the wrong lever — it buys
identity drift, not this expression. If the Director wants direction C specifically it needs a
different tool (a posed reference to edit toward, or an inpaint masked to the mouth region), not a
higher number in this script. Recorded rather than quietly dropped so nobody re-runs it in three
months.

### Director's pick, and what shipped

**B at denoise 0.30.** d42 and d52 were rejected in the Director's words as "a villain smirk" — which
is the same register warning this entry already flagged from the other side, confirmed from the
chair. So the shipped plate is the one where the smirk instruction only *partly* lands: lips closed
and set, with a faint asymmetric lift at her right corner. Not the broad half-smirk B was written
for; a considering mouth. It is distinct from IDLE (whose mouth is fuller and softer) and from HAPPY
(which lifts both corners), so the four plates still read apart — checked on the set sheet, not
assumed. **The brows are relaxed and level. The furrow is gone**, which was the entire brief.

Exported to `export/state/scan_keyed.png`, replacing the furrowed plate. The old one is recoverable
from git (commit `bf51aac`) if the Director wants it back.

### The neck-glow concern was measured, and it was wrong

This entry originally flagged, by eye, that candidate A came back with a weaker neck glow than the
shipped plate and that the winner would need a glow-matching re-render. **Measured, that does not
hold**, and the re-render round was not needed. Percentage of strongly-cyan pixels in the neck band
(`G-R > 40`, alpha-masked), and mean `G-R` across that band:

| plate | glow px | mean G−R |
|---|---|---|
| IDLE (shipped) | 20.28% | 34.71 |
| SCAN (shipped, old) | 39.49% | 44.99 |
| HAPPY (shipped) | 39.54% | 42.39 |
| WARN (shipped) | 14.17% | 26.56 |
| **B d30 (shipped now)** | **36.49%** | **41.21** |
| A d30 | 35.09% | 40.60 |
| B d42 / d52 | 29.56% | 37.68 |

B at d30 lands inside the SCAN/HAPPY band. A was never the outlier it looked like. Worth keeping as
a method note: on this plate set, glow differences are visible to the eye at a magnitude the numbers
call negligible, and the numbers are the ones to trust — a re-render round was nearly spent on an
artefact of looking at two images side by side at different moments.

### The shared crop box, recovered — write this down

`chroma_key.py`'s own docstring warns that keying each state independently gives each its own tight
bbox, so the avatar jumps by a few pixels whenever the state changes, and that a shared box is what
makes the set register. **The box the shipped set was keyed with was not recorded anywhere.** It is:

    python chroma_key.py <src.png> <dst.png> --keep-base --box=121,40,900,996

Recovered empirically rather than guessed: the candidate's own natural bbox is `(121, 40, 900, 936)`
— same width and scale as the set, but 60px shorter, because the default `BASE_CUT_FRACTION` of
0.915 cuts at row 936 while the set was cut at 996 (≈ 0.973). Sliding the candidate's alpha mask
against the shipped `scan_keyed.png` over a ±120px search found the registration at **IoU 0.9989**,
which pins the box exactly. The exported plate then measures **IoU 0.9970 against `idle_keyed.png`**
— i.e. it registers with the set. Any future state plate must use this box.

### Installed — and the export was not the last step

Worth writing down because it was nearly missed: the state plates ship as **renamed drawables**, not
as the `*_keyed.png` exports. `quark-avatar/src/main/res/drawable-nodpi/quark_state_*.png` (bust) and
`quark_body_*.png` (body), referenced from `QuarkState.kt:59-73`. Exporting `scan_keyed.png` alone
changes nothing on device.

So both sets were finished:

* **Bust** — new plate copied through to `quark_state_scan.png`. scan/idle silhouette IoU **0.9970**.
* **Body** — this is the **default presentation** (Phase 18) and still had the furrowed SCAN.
  Re-rendered from `QUARK_HOLOGRAM_FRONT.png` with the same `think_b` prompt at denoise 0.30 and
  re-keyed via `body_state_key.py` (its `GENERATED["scan"]` now points at the new render). The
  recomputed shared box came back **(227, 26, 793, 1024) → 566×998** — identical to the installed
  set, so nothing shifted; residual spill **0.000%** on all four; scan/idle IoU **0.9958**.
* Both confirmed present and byte-identical inside `app-debug.apk`. The rebuilt APK is the same byte
  size as the previous one — a PNG-compression coincidence, checked rather than trusted.

The same prompt transferring cleanly across two framings is the Phase 12 claim holding up: the state
prompts name the face and the accent glow, never the framing.

### Not done here

Candidate C is not resolved and is not going to be by this pipeline (see above). Nothing else in the
state set was touched: IDLE, HAPPY and WARN are the shipped plates, unmodified. The AGSL overlay
shader tints the emissive accent live from `PhosphorHueRuntime`, so no per-hue variant of the new
plate exists or is needed.

Comparison sheets: `renders/state/thinking_candidates_sheet.png` (the six candidates) and
`renders/state/state_set_after_thinking.png` (the four shipped plates as they now stand).

---

## Phase 26 — C2, the fold: the framing was not "untuned", it was width-driven

The priority list called this "FRAMING, baseOverhang and the housing fractions are all tuned on one
1080x2424 portrait — never looked at on either Fold screen." Looking at it, the problem is not that
the numbers are untuned for a second screen. **The sizing rule itself only works on a tall narrow
viewport**, and fails structurally on anything else.

`QuarkPlateView` sized QUARK purely off viewport WIDTH: `plateWidth = maxWidth * framingScale`. These
plates are much taller than they are wide, so height is the dependent variable. Computed:

| viewport | BODY @100% plate height |
|---|---|
| 1080x2424 (the tuned screen) | 0.79 of screen — fine |
| ~2160x1856 (Fold 6 inner) | **2.05x screen height** — head off-frame |
| 2424x1080 (landscape) | **3.96x screen height** — torso only |

On the inner display the Operator would have been looking at a chest.

### Clamp the BASE, not the result

The obvious fix — cap the final plate height — was written, then rejected before it shipped: it makes
FRAMING a **dead control** on the inner screen, because both steps hit the same ceiling and render
identically. That is precisely the "four pixel-identical screenshots" defect `QuarkPlateView` already
carries a warning comment about, from when every setting was being silently clamped to the viewport
width. Re-introducing it one line below that warning would have been poor.

So the clamp applies to the base size and FRAMING scales the result:

    baseHeight  = min(maxWidth / aspect, maxHeight * baseHeightFill)
    plateHeight = min(baseHeight * framingScale, maxHeight * 0.99)

`RenderMode.baseHeightFill` is **derived, not eyeballed**: it is what the tuned phone already produces
at FRAMING 100% (BODY 0.786, BUST 0.547), rounded a hair up so float equality cannot make the clamp
bind there. BODY 0.80, BUST 0.56.

### Verified across three viewports, at every reachable setting

Not just the defaults. A first attempt used 0.86/0.76 and **silently clamped BODY@125%** — a framing
the Director can reach from the control — on the very screen it was supposed to leave alone. Caught by
computing all four mode×framing combinations rather than checking the default one:

* **Tuned phone: all four unchanged**, bit for bit.
* **Fold inner / landscape:** QUARK is drawn at the SAME PROPORTION the Director already approved
  (0.80 / 0.56 of height at 100%), not a different composition — and FRAMING still moves her
  (0.80 -> 0.99 on the inner screen).

### Not done, flagged

**No `FoldingFeature` / hinge awareness.** On the inner display QUARK is centred, which puts her
across the hinge. That is a separate problem from the overflow fixed here and a look call on
hardware. Also untouched: the App Shell chrome (nameplate, channel strip, action rail) has had no
adaptive pass at all — C2 named the avatar's framing, and that is what this is.

**Deliberately no `WindowSizeClass` dependency.** The priority list suggested one. A continuous clamp
against the actual measured viewport handles the fold's intermediate and table-top postures, landscape,
and any future aspect, with no new dependency to resolve — size-class buckets would answer a coarser
question than the one that was actually broken. Flagged as a deviation from the written plan.

---

## Phase 27 — identity: the trigger goes hologram, the badge comes on-palette

Two pieces of Director reference art landed this round: `reference/QUARKICON_HOLOGRAM.png` (the
hologram trigger this log has been expecting since Phase 22) and
`reference/QuantumLauncherIcon_reference.png` (the app badge).

### The trigger swap was measured, not judged

`QuarkTriggerService.IrisView` maps the source luminance→hue through a ColorMatrix, so "does this art
work as the trigger" is not a taste question -- it is whether the source's LUMINANCE survives being
collapsed to one channel and shown at 52dp. Both candidates were run through the real matrix at the
deployed size in all three hues:

| source | coverage | luma spread | std | mean saturation |
|---|---|---|---|---|
| current `QUARKIcon` | 76.6% | 176.0 | 58.6 | 0.541 |
| hologram (new) | 65.6% | 170.3 | 56.4 | **0.709** |

Equivalent under tint; the hologram is better at 78px because its ring geometry and bracket ticks are
cleaner while the current art's finer internal detail muds. Installed.

**This log's own prediction was wrong and is corrected here.** Phase 22's priority list said a
hologram source "would drop the tint hack". It does not. The hologram is *more* saturated than the
art it replaces (0.709 vs 0.541) -- hologram blue is itself a saturated colour -- and it must render
green and amber as well as cyan regardless. The luminance→hue mapping stays. The win is legibility.

The previous badge is retained at `export/trigger/quark_trigger_classic_256.png`: the Director wants
a coloured cosmetic/theme pack later, and that art is its natural starting point.

### The badge: flagged first, then rebuilt

The reference is the Director's composition and it is kept -- Q-ring lockup, segmented arcs and
bracket ticks, hexagon ground, circuit traces inside the ring. What could not ship as delivered:
measured mean saturation **0.603**, running cyan->magenta->purple over chrome with an Earth-blue
horizon, against a phosphor-only house rule; app-store gloss against a "used-future" register; a
strapline illegible at icon size; and its own rounded-square badge, which Android would double-mask.
Raised with the Director rather than quietly shipped, per this track's standing rule. Their call:
re-render on-palette.

Also flagged, deliberately not "fixed" in art: the reference strapline reads **QUANTUMOIS PROJECT**,
not QUANTUMOS. The strapline is dropped from the badge, so the typo never ships -- but the source art
still carries it.

### Two stages, because diffusion is not exact

* `comfy/app_icon_repalette.py` -- Flux 2 Klein edit, **importing `graph()` from
  `flux2_state_plates.py`** rather than copying it, so this pipeline still has one graph. Denoise is
  the whole story again: **0.62 left the chrome, the planet, every line of text and the frame
  intact**; 0.88 is what actually re-palettes. Higher is safe here in a way it never is on the
  plates -- there is no facial identity to protect, only a composition.
* `comfy/app_icon_finish.py` -- everything that has to be exact: crop off the render's own badge
  frame, re-derive every pixel as luminance x the **exact** locked token, fit the lockup to the
  66/108dp adaptive safe zone. Result: **0 off-token pixels**, and the Q stays readable under both
  circle and squircle masks down to 48px.

GREEN ships as `ic_launcher_foreground.png`. AMBER and CYAN are exported to `export/icon/` for the
theme pack. The old placeholder vector foreground was deleted -- keeping it would have been a
same-name resource collision against the new nodpi PNG.

Sheets: `renders/icon/app_icon_result.png`, `renders/icon/app_icon_masked_preview.png`,
`renders/trigger_hologram_compare.png`.

### Where ComfyUI belongs, and where it does not

The Director asked whether ComfyUI should be the icon pipeline. Split answer, recorded so it does not
get re-litigated: **yes for illustrative badges** -- app icon, trigger medallion, anything painterly
-- now proven twice. **No for the ~36 UI line glyphs**: those need exact geometry, uniform stroke
weight, legibility at 12-20dp and live retinting from `PhosphorHueRuntime`. Diffusion gives raster
approximations with inconsistent stroke weight and no vector. `QuantumIcon`'s Canvas/Path discipline
stays the route there.

---

## Phase 28 — the badge is centred on what the eye sees, not on its bounding box

Director, end of session: after the strapline and planet came off, the Q sat high with "~20%
emptiness at the bottom".

### The box was already perfectly centred

Measured on the shipped file before touching anything: ink rows **83..348 in a 432 canvas, centre
216 — exactly the canvas centre**. So the obvious reading (the fit routine got the maths wrong) was
wrong, and nudging it by hand would have been fixing a symptom.

What the box did not account for: the bottom third of it is **near-invisible**. The re-palette left
faint low-alpha residue in the region the wordmark and planet used to occupy — hexagon texture and
arc ghosts, real ink to `np.where`, nothing to the eye. The BRIGHT mark spanned only rows **90..276,
centre 183** — 33px above where the numbers said it was centred. The Director was reading the mark;
the code was reading the bounding box.

### Extent and position are now measured separately

`app_icon_finish.py`'s `fit_safe_zone()` uses two thresholds: the **full-ink box sets the SCALE**, so
nothing is clipped and the faint arcs still fit the safe zone, and the **bright-ink centroid sets the
POSITION**, so the lockup lands where it is looked at. Offset clamped so the whole artwork stays on
the canvas.

**One trap worth recording, because the first attempt fell in it.** The bright set has to be measured
**after** the downscale, not before. Measured on the full-size render the bright region looks
centred (bcy/height = 0.504); measured on the 267px art that actually ships it is at 0.376. LANCZOS
averaging the faint hexagon field toward black at ~3x reduction is the difference — most of that
field drops below the threshold while the ring survives intact. Measure the pixels that ship.

Result: bright mark **centre_y 216, delta +0** from the canvas centre, 28% clear above and below.
The full-ink box now sits +32 off centre, which is correct and intended — the faint residue trails
below the mark and some of it falls outside the mask, which is exactly where it should go. All three
hues regenerated, **0 off-token pixels** each; verified in `app-debug.apk` by md5 against the source.
Sheet: `renders/icon/app_icon_centred.png`.

---

## Phase 29 — Fold 6 round 4: the dial goes behind the chassis, QUARK gets a front door

Four Director items off the round-3 sideload. Art-track reasoning here; full code detail in
`BUILD_LOG.md`'s RESUME HERE.

### The dial was a sticker; now it is a control in a housing

The Director's Paint mock-up was ambiguous on its face — one patch covered a copied object, another
sat over the target — so the four readings were put to them rather than guessed. Their pick was the
one this log would have argued for anyway: **draw it behind the console.**

That is a draw-order change, not a geometry trick. The dial is declared before the opaque panel, and
the panel's own fill and border do the cutting. The value of doing it that way instead of clipping the
Canvas is that the cut line is the console's **real** edge in every dial mode — and the console's
height changes with the active mode, which is exactly the fact that forced the dial inside the console
in round 3. A wrapper Box keeps that property while inverting the paint order.

**The text went, and the Director pre-authorised it.** Asked whether anything beyond position was
wrong, they answered "position only, but if ditching the lower-left part of the dial will also cut
away part of the text then we let go the text." It does: the label column was centred, so the second
line sat below the cut. `TAP DIAL` is gone — 6sp, under the panel, and smaller than anything else in
the OS. The mode label is raised clear.

**One thing that would have shipped as a lie.** With the dial under a panel that has a background but
no `pointerInput`, Compose does not consume the touch — a clickable on the whole disc keeps taking
taps from *under* an opaque surface, so tapping the console's own CORE SYMMETRY corner would silently
cycle the camera mode. The tap target is now the exposed band only. Occlusion that does not also
block the touch is decoration.

**Flagged, not decided:** the panel is 85% opaque, so the buried part will ghost at ~15% rather than
disappear. Smoked glass or dirt is a hardware call.

### Two mismatches that were the same kind of mistake

**MAP's header** and **RADIO's atom** both turned out to be a module carrying its own copy of
something the house already owns. NAV was the only one of nine modules placing the HOME affordance on
the nameplate's own row instead of below it. RADIO drew its own atom — nucleus plus two ovals — beside
HOME's shared `Glyph.Atom`. Neither was a rendering bug; both were single-source discipline not yet
applied. Both now go through the one house path, and RADIO's spring easing went with it (the style
says stepped).

The pattern is worth naming, because it is the third time: the ports from the standalone apps brought
their own vocabulary, and every round of hardware review keeps finding another piece of it.

### QUARK's door, and then the room behind it

The floating trigger is a `SYSTEM_ALERT_WINDOW` service, so reaching QUARK meant leaving the OS for
Android Settings first. **That gate was never hers** — `QuarkAssistantActivity` is an ordinary
Activity in the same process needing no permission. There was simply no door. One full-width cell on
the Vitality shade, Director's pick: at half width she would read as a fifth utility toggle beside
Stealth/Phosphor/Beacon/Lock, and she is not one.

Then the Director found the room behind the door was worse. `MANAGE WEIGHTS` did nothing, and the
first-run model prompt never came back once skipped.

**Two linked bugs, and the second was invisible behind the first.** The panel's guard was
`!killSwitchActive && (!brainLoaded || forceAcquisition)` — and CONTINUE OFFLINE ("skip") *engages the
kill switch*. So the act of skipping latched the door shut, because the flag MANAGE WEIGHTS sets sat
inside the parentheses and could never overrule a conjunct that had already gone false. Fixing only
that would have exposed the second: `forceAcquisition` was never set back to false **anywhere in the
file**, so the panel would then have been the only thing on screen with no way back.

Worth recording why it never recovered on its own: nothing here is persisted, but `QuantumRuntime` is
a process singleton and the launcher is the HOME app — the process effectively never dies, so the
flag never reset. A state that is "not persisted" is not the same as a state that resets.

### The picker could not express what was coming

Reading it to fix the guard turned up the real problem: `MODEL_FILENAME` was a single `const`, and
every import — whatever file was picked — was copied to that one name. The Director is planning
E2B → E4B when the unit changes. On the old shape, importing an E4B would have stored it under the
E2B's name and every readout in the OS would have reported the wrong model, confidently.

So this became a catalogue rather than a patch: named slots, files under their own names, instant
switching, and the URL download path **removed** rather than left as a button that cannot succeed.
That last one was the Director's call from three options, and the reasoning is in the module header
so it does not get re-added by reflex.

**The migration is the part that mattered most and was easiest to miss.** Moving to
`filesDir/models/` would have orphaned the 2.6 GB already on the Director's device — QUARK would have
come up asking for weights that were sitting right there. Caught by asking what happens to an
*existing* install rather than what happens to a fresh one.

### The vocabulary problem, named properly this time

Three rounds of hardware review have now each found the same shape of defect: a module carrying its
own copy of something the house already owns. Round 3 it was RADIO's Material controls. Round 4 it
was NAV's HOME affordance, RADIO's hand-drawn atom — and then a sweep found OPTICS, FILES and AUDIO
still driving their controls with Material3.

The pattern is not carelessness, it is **provenance**: every one of these modules was ported in from
a standalone app that had its own vocabulary, and the ports brought it along. Each hardware round
surfaces another piece.

So this round stopped fixing instances and wrote the vocabulary down. `HouseControls.kt` in
`:app-shell` holds the button, toggle, dialog, text field and notice, next to the `SteppedSlider`
round 3 promoted for exactly the same reason. Fixing three modules the RADIO way would have
hand-rolled the same idiom three more times, which is how the problem reproduces itself.

**The measure that matters:** repo-wide, 0 Material controls, 0 Toasts, 0 rounded corners, 0 Material
text fields. And the glyph enum went 59/60 reachable to 60/60 — `Glyph.Shutter` retired on the ruling
`ModeToggle` already had, because CAM's shutter is a bespoke Canvas collar by design, not a gap
waiting on an icon.

**One self-inflicted regression, caught before it shipped.** A blanket `RoundedCornerShape` →
`CutCornerShape` replace turned AUDIO's transport keys from perfect circles (`RoundedCornerShape(50)`,
a percentage) into 50% chamfers — diamonds. Percentage-based corner shapes do not survive
find-and-replace. Found by reading the diff rather than by the compiler, which was perfectly happy.

**Flagged, not done:** hinge avoidance still needs `androidx.window`, a new dependency against a
pinned toolchain. The adaptive chrome that ships here is keyed on measured width and its compact
branch returns the exact previous values, so it cannot move anything on the screen being tested.
Adding a dependency immediately before a test round is the kind of risk this track has learned to
take separately.

## Phase 30 — Fold 6 round 5: two minor items, both wider than reported

The sideload passed. The adaptive pass reads well on the inner display, the whole house-control sweep
is accepted, and only two things came back.

### A fix that was never enforced

Round 4 "fixed" the ∞ tile by giving it a glyph in the value row so it would match its siblings' two
element rhythm. It did match — in *content*. Nothing in that change made the tiles the same HEIGHT,
because they are wrap-content boxes in a weighted Row with no shared height, and a drawn 10dp mark is
simply shorter than a text line box carrying a font's ascent and descent.

That is the lesson worth keeping: **matching the structure is not the same as matching the geometry.**
The round-4 comment claimed the slot "occupies the row the number occupies", and it was written in
good faith, but nothing in the code made that true. It is true now — an invisible sizer in the exact
text style, plus a minimum above the glyph size, so both branches resolve to the same height by
construction rather than by having looked right once.

Checking the sibling row found the identical bug **inverted** — there the ∞ tile was taller, because
it took a different code path entirely. One tile shape now, both scales. The Director reported one
symptom; the cause had two.

### A path that was correct, rendered badly, hiding a real constraint

Reported as the weights directory being wrong: `/storage/emulated/0/Android/data/…`. It is not wrong.
`/sdcard` is a symlink to `/storage/emulated/0` — same directory, and `absolutePath` just returns the
resolved form.

Worth recording because the instinct was to "fix the path", and the path had nothing wrong with it.
What was actually wrong sat underneath: **on Android 11+ that folder is not browsable from an
on-device file manager at all.** Scoped storage hides an app's own `Android/data/<pkg>/`. So the
panel was showing a correct, unreachable location as though it were a route, to an Operator holding
only the phone. Displaying it in shorter form is cosmetics; labelling it adb-only and pointing at
PICK FILE is the fix.

Third time this track's "verify with a decisive test, not a plausible fix" rule has paid: the badge's
dead space was a bounding box counting invisible ink, the voice fault was latency, and this was a
correct path with a platform restriction behind it.

## Phase 31 — the hinge, and a build lock that was never what it looked like

### QUARK is off the crease

The oldest open item on this track's list closes here. Since Phase 26 the log has said "QUARK is
centred, which puts her across the fold" and every adaptive pass since has failed to help, for a
reason worth stating plainly: **those passes measured size, and a hinge is a position.** No amount of
clamping against a measured viewport can find a crease. It needed the platform, and the platform
needed a dependency.

Taken deliberately AFTER the adaptive chrome passed on hardware rather than alongside it — so if
something regresses on the next sideload there is exactly one candidate for it.

`avoidHinge` moves her rather than resizing her pane. That is a specific call about what she is: a
fixed-aspect projection plate. Narrowing the pane scales her down, which loses the thing Phases 15-21
were built to protect. Moving her costs only symmetry, and the housing she projects from was never
symmetric anyway.

The same modifier went onto `QuantumDialog` — one place, every modal in the OS. Worth noting because
it is the payoff of round 4's decision to write the house vocabulary down once: hinge awareness for
every dialog in the OS was a three-line change, where before it would have been three modules'
worth of Material AlertDialogs, none of which could have had it at all.

### The build lock was a second JVM the whole time

Four occurrences across two rounds of `FileSystemException … classes.jar`, each cleared by hand.
Round 4 guessed Gradle's file-watcher and set `vfs.watch=false`, which reduced the frequency enough to
look like a partial fix. It was not a fix; it was noise moving.

Enumerating the actual processes settled it in one command: `gradlew --stop` kills the **Gradle**
daemon, and Kotlin compiles in a separate `KotlinCompileDaemon` JVM that survives it and keeps
handles on the output jars. Compiling in-process removes the second JVM.

This track's own rule caught it, late: **dump the data rather than reason about it.** Two rounds were
spent treating a locked file as a Gradle quirk without once asking which process held the lock.

---

## Phase 32 — the modules stop pretending

The arc this session closed is bigger than any one item in it, so it is worth naming: **QuantumOS
stopped being a beautifully-dressed prop and became a set of instruments that do things.**

That framing came from the Director's question — *"can we work on the core modules so their content
is no longer fictional placeholders but something actually functional"* — and the first honest answer
was that the premise was only half right.

### The audit came first, and it changed the plan

Eight modules were read rather than assumed about. **Five were already real**: CAM (CameraX capture,
film processing, Room-persisted spool log), MAPS (MapLibre + GPS), AUDIO (MediaRecorder/MediaPlayer,
with a genuine `maxAmplitude` waveform), SIGNAL (Telephony/Wifi sensors), CONFIG/STATUS/LOG. Only
**COMMS and RADIO were fiction end to end**, and **FILES was the interesting case** — entirely real
code doing real work, in a private sandbox full of invented documents. Functional, and still fiction.

Auditing before proposing meant the session spent its effort on the three things that were actually
hollow instead of "improving" five that were already fine.

### The constraint that shaped everything

**RADIO cannot be made a real FM receiver.** Android exposes no public tuner API and the Fold 6 has
no tuner. That is not a defect to fix, it is a fact that changes what the module can BE — and raising
it as a decision rather than quietly building something adjacent is what let the Director choose
internet streams and a real weather band instead. Same for COMMS: there is no field network out
there, so satellite passes, ciphers and device-to-device were choices about identity, not features.

### What was built

* **COMMS ciphers** — `:core/FieldCipher.kt`. Was decode-only, on three hardcoded INTERCEPT strings.
  Now both directions, five formats, **AES-256-GCM** with PBKDF2. It was also the *third* copy of the
  same codecs in the repo; `FieldDecoder` now delegates and COMMS's private copies are gone.
* **FILES** — a two-root storage layer. Real device storage through SAF, archive kept alongside.
* **RADIO** — a receiver that produces audio, a live directory with pinning, and a real WX band.
* **COMMS satellites** — `:core/Orbital.kt`, SGP4 near-Earth, real ISS/NOAA passes.
* **QUARK resources** — voice and weights folded into one provisioning screen.
* **Hinge awareness** — `androidx.window`, `FoldPosture`, `avoidHinge` on QUARK and every dialog.

### The three findings worth carrying forward

**1. Honesty is a feature, and it kept being the hard part.** The recurring design problem was never
"how do we compute this" but "what do we show when we cannot". Every module landed on the same rule:
*an absent source is a state to report, not a blank to leave.* `WxState.alertsAreAuthoritative` exists
so "no warnings in force" and "we cannot see whether there are warnings" never render alike. The
satellite panel **refuses** to predict from stale elements rather than drawing drifted times. RADIO's
reception meter went to discrete steps because a digital stream reporting "73%" lies with more
precision than the truth has. The old smooth meter was deleted rather than kept beside the real one —
two answers to one question, and the confident-looking one was wrong.

**2. Silent failure was the enemy in every module, and the fixes rhyme.** `.m3u` vs `.m3u8`; a
cleartext stream refused before it reached the network; a SAF cache empty after cold start; SGP4
returning a plausible vector for wrong constants. None of these throw. All of them look like
"the thing is broken" from outside. The answer each time was a **decisive test rather than a
plausible fix** — enumerate the processes holding the jar, assert the ISS altitude band, pin the
`nossl` link ordering.

**3. Writing the vocabulary down once paid off within the same session.** `HouseControls.kt` was
built to stop hand-rolling the same button a seventh time. Two rounds later, hinge awareness for
every modal in the OS was a three-line change — impossible with three modules' worth of Material
`AlertDialog`s.

### One thing I got wrong, recorded because the pattern matters

A test asserted satellite range 300–3000 km unconditionally and failed at 11,502 km. The code was
right; **the assertion was wrong** — that bound only holds above the horizon, and below it the line
of sight runs through the planet. Physics tests are only as good as the physics in them. Same shape
as the badge's "dead space" that turned out to be a bounding box counting invisible ink.

---

## Phase 33 — two panes, and the last blocker cleared

The Director answered every open item from Phase 32 in one pass, which changed what this session was
for: three of the five things listed as "blocked only on the Director" stopped being blockers, and
the approved build could run straight through.

**The answers, recorded so they are not re-asked.** QUARK's voice model is on the Fold 6 and working.
A new keystore is fine — every sideload test is already an uninstall/reinstall, so a changed signing
identity costs nothing. RADIO NISEKO is removed permanently, not deferred. An iOS device and a laptop
with Bluetooth are available for device-to-device testing. Commits are handled personally, from local.

### The reflow, and the question it turned out to be two of

The obvious framing is "split the screen in half". The build did not survive contact with that
framing, and the reason is worth keeping.

There are **two** questions and they want different information. *Should this surface be two panes at
all?* is about the screen and the crease across it, and it must be answered before either branch is
composed. *Where exactly does the boundary go?* is about the container doing the laying out. QUARK's
content starts at the window origin; FILES's starts inside the App Shell's padded content area. One
window-coordinate number cannot answer both, and feeding the crease straight into the padded
container puts the divider **beside** the fold — the exact defect the feature exists to prevent,
arriving by the back door.

So the decision lives in `:core/PaneReflow.kt` (pure, 14 tests) and the placement lives in `TwoPane`,
which measures its own origin. `PaneSplit.onCrease` is the flag that separates "the divider goes at
380dp" from "the divider goes in the middle" — and it is asserted in a test rather than trusted,
because getting it backwards is silent and looks like nothing worse than a misaligned line.

### The rule, and the corollary that is where the real test is

**When there is a separating hinge, the split IS the hinge.** Not a fraction near it. A 50/50 split
of the inner display lands within a few dp of the crease and photographs correctly, but the gutter is
a physical gap and a computed divider is not it.

The corollary took longer to see: **if the crease sits too close to one edge for both panes to be
usable, the answer is SINGLE — not "split somewhere else".** Rescuing a two-pane layout by moving the
divider off the crease would be precisely the thing this is here to stop. Single-pane surfaces
already have `avoidHinge` for that case, and it is better than a bad split.

### What each surface lost, which is the interesting half

Reflow is usually described as gaining space. In practice each surface mostly **stopped emitting a
workaround**:

* **QUARK** loses `PRESENCE_HEADROOM` — 300dp of spacer that existed only to push the conversation
  clear of her face — and the scrim, which was a fix for an overlap that no longer happens. She also
  loses `avoidHinge`, because the pane boundary is already on the crease and hinge avoidance would be
  a second, contradicting opinion about the same fold.
* **COMMS** loses the `◄ CHANNELS` back control, which in two panes returns to a list that is already
  on screen. A control that appears to do nothing is the failure mode this project keeps writing
  down; better to not draw it.
* **FILES** loses nothing and gains only that the grid and the document stop taking turns.

Nothing in any of the three was re-authored. Both FILES branches were lifted verbatim into
`SectorPane` and `DocumentPane`; the compact path calls them in the order the single view used. The
content passed on hardware, and a reflow should move tested content, not rewrite it.

### One regression introduced by the feature, caught before it shipped

COMMS held its open channel in `remember`. Folding the unit is a configuration change — and this
build is the reason folding mid-task is now something the Operator does — so the open channel would
have been lost on exactly the gesture the feature is for. `rememberSaveable` now. The pattern is the
one Phase 32 recorded about the QUARK kill switch: process-lifetime state that behaves as if
persisted right up until the moment it does not.

### The build lock, and a correction to a standing note

`FileSystemException … classes.jar` came back. Phase 31 recorded that `gradlew --stop` kills the
Gradle daemon but not the separate `KotlinCompileDaemon`, and that the latter is the holder. **This
time there was no Kotlin daemon at all** — `in-process` is set — and a single `java.exe` was the
Gradle daemon itself. Verified rather than reasoned about: stop the daemon, then try to delete the
jar; it deleted. The old note is still true, it is just not the whole story. `--stop` plus deleting
the stale jar clears both causes.

---

## Phase 34 — FIELD NET: the first real link between two units

The last item on the Director's original COMMS list, and the most on-theme thing left in the OS: a
field net between units that is an actual radio link rather than a rendering of one.

### The transport was a fork, and it was raised before building

**BLE GATT, confirmed after checking that nothing better is universal.** The Director's condition was
"unless there is a better option that applies to iOS, Android, Windows and the mainstream OSes", and
the honest answer is that there is not, because every faster transport is single-vendor: Wi-Fi Aware
and Nearby Connections are Android-only, AWDL and Multipeer are Apple-only, Wi-Fi Direct excludes iOS
outright, and UWB has no cross-platform app API at all.

The one genuine rival is **a local-only hotspot carrying TCP with mDNS discovery** — universal,
orders of magnitude faster, and the right answer if this were ever about moving files. It loses here
on identity, not on capability: it requires the Operator to leave their network and join an SSID by
hand, which is infrastructure, and COMMS carries short transmissions and a presence pulse. Recorded
in `FieldLink.kt` so the comparison is not re-run from scratch. **If FILES ever wants unit-to-unit
file transfer, that is the transport to reach for — not this one.**

### The testing constraint turned out to design the wire format

There is no QuantumOS build for iOS. So "test device-to-device against the iPhone" can only ever mean
**a generic BLE utility on the far end** (nRF Connect, LightBlue — free, both platforms). That is
only possible if a human can read and hand-type the payloads.

So the frame is printable UTF-8 text rather than a packed struct:

    QOS1:<msgId>:<index>/<total>|<callsign>|<text>

A whole one-chunk transmission is `QOS1:7:1/1|RECON-2|North ridge clear.` — legible in any BLE
inspector and typeable back into one. It costs a few bytes of header per chunk, and it buys a format
that can be debugged on the hardware that actually exists. The service UUID spells QUANTUMOS in ASCII
hex for the same unglamorous reason: it has to be recognised in a scan list and hand-typed into a
filter on a phone.

**This is the general shape worth keeping: the hardware available for testing is a design input, not
a detail to sort out afterwards.**

### Both GATT roles at once, and that is not redundancy

Two QuantumOS units are symmetric — each must be findable and each must find. But a generic BLE tool
is always a *central*, never a peripheral. So the unit is both: it advertises and hosts the service
(a peer writes into the inbound characteristic, subscribes to the outbound one), and it also scans,
connects and writes into other units' inbound characteristics. Outgoing traffic goes out both ways
because those are two different sets of peers, not two routes to one.

### Two real bugs the protocol tests caught, neither of which would have thrown

**1. `isLetterOrDigit()` is Unicode-aware.** A CJK callsign passed normalisation completely untouched
and then failed validation — the normaliser and the validator were asking different questions in two
hand-written character tests. They share one predicate now, which is the actual fix; keeping them
separate is how they drifted. Callsigns are ASCII-only on purpose: the message BODY carries CJK (this
OS ships regions for Hong Kong, Macao, Japan and mainland China, so that is ordinary), and the
identifier has to survive a fixed-width phosphor log and a hand-typed BLE filter.

**2. A retried final chunk opened a phantom.** BLE write retries are ordinary, and the retry of a
LAST chunk arrives after its message is complete and its buffer is gone — so it read as chunk 1 of a
brand new message and opened a partial that could never finish. A "1/3 RECEIVING" sitting in the
panel until it timed out. Fixed with a short-lived completed-id set, and the test was rewritten to
assert the property that actually matters: **exactly one Received, and nothing left in flight** — not
"the last event was Received", which is what it had been asserting and is a weaker claim.

Both are the Phase 32 pattern again: the dangerous failures do not throw.

### One pre-existing bug found on the way in

`ChannelsScreen` never called `selectChannel`. `sendMessage()` reads `state.selectedChannel`, which
nothing was setting, so **every transmission the Operator sent landed on COMMAND** regardless of which
channel was open. Invisible while all channels carried seeded fiction and all sends succeeded; it
would have become the first FIELD NET defect. Found by asking what `selectedChannel` was actually set
by, rather than assuming the wiring existed.

### Honesty, in the one place it now costs something

FIELD NET is the only channel in the OS whose contents are real, so it is the only one where "sent"
is a claim about the physical world and can therefore be false:

* A failed transmit **is not appended to the log.** Appending it would render identically to a
  delivered one — a confidently-wrong readout, applied to something the Operator might act on.
* `[ SIGNAL CHECK ]`, which fires canned traffic for the pulse dot, is **not offered** on this
  channel. It would put a line nobody sent into the one log that is not fiction.
* `FieldNetStatus` has **no value meaning "off, reasons unknown"**. NO_RADIO, RADIO_OFF and
  NO_CLEARANCE are three different states with three different remedies, and from outside all three
  are "nothing happened". LISTEN_ONLY is a fourth: plenty of chipsets and every emulator cannot
  advertise, and that is a state to report, not a failure — it tells the Operator to link from the
  far end.
* Peer signal is **four discrete bars, not a percentage**, on the same reasoning that took RADIO's
  reception meter to steps: RSSI swings 10 dB from a hand moving.

### The net is not a background service, deliberately

It lives only while the FIELD NET channel is open, and opening it is an explicit act. Advertising
continuously would broadcast the Operator's presence for as long as the launcher is running — and
the launcher is the HOME app, so that is always. That is the opposite of what this tool should do,
and it would spend the battery this OS treats as vitality.

---

## Phase 35 — four backlog items, and a table that lied thirteen times

A clearing session before the sideload: the settings home, the APPS-grid coverage, the COMMS fiction
cut, and the Japan alert feed. All four approved in one pass. The interesting parts were not the
features.

### COMMS: cut, not labelled

Offered the Director a choice between labelling the seeded channels honestly and cutting them; they
cut them. It is the stronger answer. COMMAND, CIPHER-DEC, BEACON-NET and TELEM-FEED carried canned
callsign traffic and a `[ SIGNAL CHECK ]` control that fabricated more on demand, and once FIELD NET
started carrying real transmissions the five sat in one list, indistinguishable. **A log that is
sometimes fiction is a log you cannot trust at a glance, and a field tool is judged at a glance.**

Grepping for readers before deleting found more than expected: `SatelliteLink` / `satellites`
(QSAT-ALPHA/BETA/GAMMA) and `activeBeacons` / `triggerDistressBeacon` / `clearBeacons` were seeded,
declared and **read by nothing**. Round 8 replaced the satellites with real overhead passes and left
the invented ones sitting in state. Dead fiction is still fiction.

**The cut redesigned the two-pane split, and improved it.** `channels | content` had nothing left for
the first pane, and a channel list holding one channel is a control that never has a decision to
make. What FIELD NET actually has is a roster — net status, this unit's callsign, every peer in range
— so the split is now **who is out there | what was said**. Better than what it replaced, and the
Director's cut is what produced it.

### The settings home: one source of truth, not one place to tap

CONFIG's own copy has read "THE ONLY SETTINGS SURFACE IN THE FIELD UNIT" since it was built, and it
had quietly stopped being true — the kill switch and the voice pair behind a caret in QUARK's panel,
the callsign in COMMS, one of them not persisted at all.

**What was NOT done is the part worth recording: QUARK's panel was not removed.** It is the surface
an Operator is on when they are already talking to her, and making them navigate to CONFIG to mute
her would be worse. Both surfaces now read and write the same `SettingsStore` keys, so they cannot
disagree. Consolidation means one source of truth, not one place to tap — and the header copy was
rewritten to say exactly that, because the old line was the claim that had gone stale.

The kill switch is persisted now. It was process-only, and because the launcher is the HOME app the
process never dies, so it behaved as if persisted right up until it did not. Same trap as MANAGE
WEIGHTS. The FIELD NET callsign moved out of its own `comms_fieldnet` pref file, which it had lived
in for about an hour — a setting the settings home cannot see is not consolidated, just hidden
somewhere new.

### APPS-grid: the reachability test found the gap, not a reading of the list

Doubled the package rules, aimed at what this unit actually carries — including WeChat, LINE, QQ,
KakaoTalk, Alipay and Octopus, which are ordinary apps in the regions this OS ships for and every one
of which fell through to a phosphor-filtered real icon.

Two findings:

* **Order is load-bearing.** TikTok's package id is `com.zhiliaoapp.musically`, which CONTAINS
  "music", so it took the music note. Fixed with a rule placed deliberately above the Music one, and
  asserted — because nothing about the wrong result looks wrong.
* **A "does every drawn glyph have a route to it" test found a real hole.** Samsung's voice recorder
  is `com.sec.android.app.voicenote`, and the Recorder rule listed "recorder", "soundrecorder" and
  "voicerecorder" — none of which match it. The mark had been drawn and was unreachable.

**A correction to the backlog line:** it read "`AppIconPackRef` has 56 subjects; the pack uses 25",
which implied 31 unmapped rules. It is 31 **undrawn glyphs** — an art job, not a rules job. The rules
half is now done; the art half is untouched and separate.

### Japan: the table was wrong thirteen times and none of it was visible

JMA keys warnings by prefecture-level area code, so the work is not a URL swap — it is a
position-to-prefecture resolver. The codes derive cleanly (JIS prefecture number × 10000, with
Hokkaido's districts and Kagoshima/Amami as the two real exceptions). **The geography did not.**

Fifty coarse bounding boxes written from memory had **thirteen errors**, every one the same shape: a
box drawn generously into a neighbour that happens to be tested later, so the neighbour's capital
silently took the wrong prefecture's warnings. Kyoto read as Shiga. Nagoya as Gifu. Hiroshima as
Shimane. Chiba as Ibaraki. **None of that is visible by reading the table**, and all of it would have
rendered as authoritatively as the truth.

Found by pinning all 46 prefectural capitals and resolving them in a batch. **The batch is the
lesson.** The first four were fixed one per test run — four full cycles to learn four things — before
switching to resolving every city at once and fixing nine in a single pass. When a table has more
than one error in it by construction, fixing one per run is the slowest possible way to find out.

Three honesty decisions came with it:

* Japan is **BEST_EFFORT, never OFFICIAL**, so `alertsAreAuthoritative` stays false. The endpoint is
  real and undocumented; a feed that can vanish without notice has not earned the right to have its
  silence read as "no warnings in force".
* An unmapped position inside Japan reports **NONE**, not a default prefecture. Warnings for the
  wrong end of the country look exactly as authoritative as the right ones.
* An unrecognised warning code renders as `WARNING CODE nn` — not dropped, not guessed. A dropped
  code is a warning in force that the Operator never sees.

### The region override, and why it is a feature rather than a debug flag

The Japanese feed **cannot be tested from Hong Kong**: the region comes from the GPS fix, so this
would have shipped verifiable only by travelling. CONFIG now carries `ALERT REGION: AUTO / HONG KONG
/ JAPAN / MACAO / CHINA`, and a forced region is marked FORCED in the source note and carries a
`--warn` line on the settings row. An override left switched on must never read as a detected region
— a typhoon signal for the wrong city is the exact failure the whole subsystem exists to prevent.

---

## Phase 36 — Fold 6 round 7: two reports, five defects, one of them my advice

The Director sideloaded three rounds at once and cleared everything except FIELD NET and the Japan
alert feed. Both reports were short — "could not scan anything", "nothing shows up" — and both turned
out to be several separate faults wearing the same sentence. **That is the finding worth carrying:
when a report is one sentence and the subsystem has six ways to produce it, the panel is the bug too.**

### The one that was not code: my tooling recommendation was wrong

I told the Director to use nRF Connect for Desktop on the laptop. **nRF Connect for Desktop does not
scan with a laptop's built-in Bluetooth adapter** — its Bluetooth Low Energy app drives an external
nRF52 dongle or development kit over USB. Without one it enumerates nothing, which is exactly what
happened. The laptop half of that test could never have worked, and the hours spent on it are on me.

For Windows with the built-in radio the working options are Microsoft's **Bluetooth LE Explorer**
(free, Microsoft Store) or a short Python **`bleak`** script. On the iPhone nRF Connect and LightBlue
both use the phone's own radio and are fine — **the iPhone was always the better peer and should be
the primary test device.**

Also worth stating plainly: pointing nRF on the Fold 6 at itself could not work either. QuantumOS
filters its scan to our service UUID, nRF was advertising something else, and it is the same radio in
the same device regardless.

### Three real bugs in the radio, none of which would have thrown

Reviewing the code against the report rather than guessing at it found three, and every one is the
same species this project keeps meeting: **silent, and indistinguishable from being out of range.**

**1. A GATT server must answer reads itself.** `onCharacteristicReadRequest` was never overridden.
Setting `characteristic.value` does nothing on the server side — that field is the CLIENT's cache —
so the stack simply never replied and the peer's read timed out. The callsign characteristic exists
precisely so a generic BLE tool can label a link before traffic flows, and **it could never once have
been read.** It was step 3 of this project's own written test procedure and it was dead on arrival.

**2. No GATT operation queue, so every chunk after the first was dropped.** BLE permits exactly one
outstanding operation per connection. `chunks.forEach { write(it) }` issues every chunk while the
previous is still in flight; the stack refuses them and returns a status nothing was reading. A
single-chunk message would have appeared to work perfectly. Anything longer would have arrived as its
own first twenty bytes and nothing else — **and the CJK test, the one flagged as most likely to break
on hardware, is exactly a multi-chunk message.** Operations are queued and drained one at a time now,
each released by its own completion callback.

**3. Advertising started before the service was registered.** `addService` is asynchronous;
`onServiceAdded` was not implemented. A peer connecting quickly could discover a device with an empty
service list. Advertising waits for registration now, and the status no longer claims ON_NET before
the advertiser has accepted — a status that is briefly wrong is a status the Operator cannot trust.

### And the panel could not tell any of that apart, so it can now

Two controls were added, and the split between them is the point:

* **RADIO REPORT** — what this radio can do and what is attached: radio on, cleared, can advertise,
  service up, how many listening, how many linked, negotiated MTU, queue depth.
* **SELF TEST** — pushes a real chunked transmission through the real chunker and reassembler with
  no radio involved, deliberately at the smallest MTU so the multi-chunk path is what gets exercised.
  If its line lands in the log, everything except the BLE stack and the far end is proven and the
  fault is outside us.

"I opened the net and nothing happened" is not answerable. "CAN ADVERTISE · SERVICE UP · 0 LISTENING"
is.

### Japan: the override could not do the one job it was built for

`refreshWx()` took the position fix and **returned early when there was none, before the override was
ever read.** So forcing ALERT REGION to JAPAN changed nothing at all — the fetch never ran. The
Director saw the setting read back correctly in CONFIG and no result in WX, and both were true.

The override now reads first and falls back to the region's reference position when there is no fix,
while still preferring a real fix when there is one — so forcing JAPAN *while standing in Japan* reads
the Operator's actual prefecture rather than Tokyo. **Forcing a region is saying "pretend I am there",
and that is meaningless without somewhere to be.**

### And the WX panel collapsed three states into one — the exact thing WxState exists to prevent

This is the more embarrassing half. `WxState` was built around one distinction: "no warnings in
force" must never render like "we cannot see whether there are warnings". Making Japan's BEST_EFFORT
feed fetchable created a **third** case the vocabulary could not express — fetched, read, and
genuinely empty — and the rendering was still keyed on OFFICIAL, so it fell through to a branch that
printed the source note. A label. With no verdict about warnings anywhere in it.

So fetched-and-empty, never-fetched, and fetched-but-unreadable all looked identical: **the collapse
the type was designed to prevent, reintroduced by widening the fetch without widening the vocabulary.**

Four outcomes, four lines now, and the distinction that matters is between what a source SAID and
what is TRUE:

* `NO WARNINGS IN FORCE` — asked, answered, and entitled to be believed. Hong Kong only.
* `NO WARNINGS REPORTED / BEST EFFORT — MAY BE INCOMPLETE` — asked and answered by a feed without
  standing.
* `ALERT FEED UNREACHABLE — WARNING STATE UNKNOWN` — a source exists and we could not read it.
* The source note — no source for this region, which is a fact rather than a failure.

A forced region now also announces itself in `--warn` above all of it.

### The lesson, stated once

Both of this round's defects came from **widening a mechanism without widening the language that
describes it.** BEST_EFFORT became fetchable but stayed unrenderable. The override became settable but
stayed ungated-for. In both cases the code change was small and correct in isolation, and the thing
that broke was the vocabulary around it.

---

## Phase 37 — pre-retest work, and the transport question reframed

A build-out session between hardware passes: the OPTICS shutter QOL, peer channels and channel
deletion in COMMS, a laptop peer script, and STATUS/LOG depth. Plus the Director's question, which
turned out to be the most consequential thing in the round.

### The question that reframes FIELD NET

*"I want to communicate with other devices in the real world without the others installing nRF or
similar apps."*

That is not a request for a better BLE implementation. It is a different requirement, and measured
against it **BLE GATT fails** — not because it is slow or fragile, but because a raw GATT service is
not something a stranger's phone can talk to without installing a scanner. The design brief said
"universal across operating systems"; the real brief is **"universal across people"**, and those are
different problems with different answers.

**What actually reaches an arbitrary device with nothing installed** — checked properly rather than
assumed:

* **A browser.** Every phone and laptop has one. A page served by the unit needs nothing on the far
  end but a URL.
* **A camera.** iOS and Android both read QR codes natively from the stock camera app, no install.
  They also both understand the `WIFI:` QR schema for joining a network.
* **NFC tag reads.** iPhone XS and later read NDEF tags in the background with no app; Android too.

**What does not:**

* **Web Bluetooth** — the obvious clever answer, and it is Chromium-only. **iOS Safari does not
  implement it at all**, and on iOS every browser is Safari underneath. It fails the requirement
  outright.
* **A raw BLE service** — needs a scanner app. This is where we are.
* **Ultrasonic, audio modems, custom radio** — all need software on the far end.

### The conclusion: three transports for three jobs, not one transport that should have been better

This is the useful reframing. FIELD NET is not underbuilt; it is answering a narrower question than
the Director is now asking, and the answer is to add rather than replace.

**BLE GATT — unit to unit.** What it is good at: no network, no pairing, opens in seconds, low power,
both ends symmetric. What it requires: software on the far end. So it is the **QuantumOS-to-QuantumOS**
link, and it is correct for that. Keep it.

**QR burst — unit to anyone, one way, no infrastructure at all.** The unit displays a transmission as
a QR code; the other person points their camera at it. No network, no pairing, no install, works in a
basement. And it composes with what already exists: `FieldLink`'s frames are **already printable
text**, chunked to a byte budget, with reassembly and duplicate handling written and tested. A QR
burst is the same frames on a screen instead of over a radio, which means the protocol work is done.
This is also the most on-theme thing in the whole proposal — holding a unit up to be read is exactly
what a field tool does.

**Local web terminal — unit to anyone, bidirectional, high bandwidth.** The unit raises a local-only
hotspot (`startLocalOnlyHotspot`, no internet, generated credentials) and serves a phosphor-styled
page over it. A QR carries the `WIFI:` join string, a second carries the URL. The far end joins and
opens a browser. This is the option previously written up in `FieldLink.kt` as "the transport to reach
for if file transfer is ever wanted" — **the Director's question promotes it from a speed
optimisation to the answer for talking to people**, which is a much better reason to build it.

### What the two new ones would cost, honestly

* **QR burst** is small. The frames exist; it needs a QR encoder and a display surface. No new
  permissions, no network, no server. The reverse direction needs them to *generate* a QR, which they
  cannot do without software — so it is **one-way by nature**, and that should be stated in the UI
  rather than discovered.
* **The web terminal** is the largest single build proposed since FIELD NET: an embedded HTTP server,
  a WebSocket or long-poll for live traffic, a served page that has to look like QuantumOS without
  being able to use any of its Compose vocabulary, hotspot lifecycle, and a security question that
  does not exist for BLE — anyone who joins the hotspot can reach the page, so it needs at minimum a
  displayed pairing code. **That security point is the part most likely to be underestimated.**

Raised as a fork rather than started, per this track's standing rule. The recommendation is QR burst
first: it is small, it is the most on-theme, it reuses tested protocol work, and it answers the
"someone with nothing installed" case immediately, which is what was actually asked.

### The rest of the round

**OPTICS.** The Shell draws the shutter above its content, so the release collar floated over every
full-screen panel the module opened. Hidden while the calibration panel is up — the reported case —
and also during the chemical develop sequence, which is the same defect and worse: a shutter over a
develop run does not merely obstruct it, it invites a capture in the middle of one. Flagged that
second instance rather than folding it in silently, and the Director took it.

**COMMS peer channels.** A transmission now lands in two places on purpose: FIELD-NET, the net-wide
log in order, and a per-callsign channel. Neither substitutes for the other — the log loses
who-said-what-to-whom, the per-peer view loses the ordering across the net. **Channels are created by
TRAFFIC, never by presence:** a unit seen in the roster but silent is a contact, not a conversation,
and opening a room for every device that drifts past would fill the list with empty ones.

The shape creates an honesty problem and the UI states it rather than letting the Operator infer
otherwise: **a per-callsign channel is not a private line.** BLE GATT here notifies every subscriber
and writes to every linked unit, and the frame carries no addressing at all, so a reply typed in
RECON-2's channel reaches everyone. Every peer channel says so in `--warn`. Real addressing is a
protocol change, not a UI change.

**Channel deletion** (Director's request) refuses to touch FIELD-NET — it is the only channel that
can always send, and deleting it would leave a COMMS module that cannot transmit with no way back
short of clearing app data. Guarded in the ViewModel, not only in the UI, because a guard that lives
only inside the thing being guarded is not a guard. The confirmation names the transmission count
rather than asking "are you sure", which tells the Operator nothing they did not already know.

**`tools/fieldnet_peer.py`.** A `bleak`-based central that uses the laptop's own Bluetooth — the
thing nRF Connect for Desktop does not do. Its chunker was verified against the Kotlin spec rather
than assumed compatible: the pinned single frame matches byte-for-byte, CJK chunks respect the
20-byte floor with no split codepoints, and a shuffled, duplicated round trip reassembles.

**STATUS and LOG.** STATUS gains STORAGE (which the M2 brief asked for and it never had) and QUARK's
brain and voice state. LOG gained the thing it was throwing away: **the engine stamps every line with
a timestamp and the screen was stripping it off with `substringAfter("] ")` and discarding it.** The
subsystem tag was being discarded too, and both have been in every log line since M2. `LogRegister`
in `:core` parses what is already emitted rather than changing forty `logEvent` call sites, and it
**invents no severity** — the tempting move is to treat "FAIL" as an error level, which is a
confident-looking readout built on keyword matching, and this project has been bitten twice now by a
display stating more than its data supports.

---

## Phase 38 — Fold 6 round 8: a generous report, and the test that got lucky

Two of the four results came back as cleared or nearly cleared. Both were defects.

### "Nothing happened when I tapped close" — and the generous reading was wrong

The Director offered a way out: *"If it is the 'no close control' you meant, test cleared."* It was
not. Checking rather than accepting it found a real bug, and a simple one.

`ChannelsScreen` is called inside `CommsScreen`'s `Column(fillMaxSize())`, so everything it emits is
a **column child**. The confirmation dialog is `fillMaxSize()` and sat as a SIBLING of the pane
content, which already takes the whole height — so the dialog composed, measured to zero, and drew
nothing. Tapping CLOSE set the state and the screen did not move.

Worth naming as a shape: **a modal that is not inside an overlay container is not a modal, it is
another row.** It is now wrapped in a Box.

The lesson is the other half though. A tester saying "maybe that's what you meant" is offering to
absorb a defect on the implementer's behalf, and taking that offer is how a bug ships. **The report
was ambiguous; the code was not.**

### Tokyo resolved to CHIBA, and the test passed by 700 metres

The Director stood in Tokyo and the WX band named JAPAN but no prefecture. Cause: ordering, again —
Chiba's box reached west to 139.7 and was tested before Tokyo's, so **Tokyo Station, Shinjuku,
Shibuya, Ginza, Asakusa and Haneda all resolved to CHIBA.** Effectively the entire city.

**How it survived the sweep that caught thirteen others is the finding.** The capitals test used one
coordinate per prefecture, and for Tokyo it used 35.6895/139.6917 — which sits **0.008 degrees, about
700 metres, west of Chiba's boundary**. The single point chosen to represent the largest city in the
country was the one point in it that happened to pass.

That is not bad luck, it is a weak test design meeting a coarse table: **a capital sits near the
middle of its prefecture by construction**, which makes a capitals-only sweep the least searching
test of a bounding box that could be written. It probes the interior and never the edges.

So the fix is density, not numbers. `JmaAreasTest` now pins ten points across Tokyo (Hachioji to
Kasai, Adachi to Haneda), the six neighbours Tokyo must not swallow, and seven second cities chosen
because they sit near a border — Kitakyushu among them, which was being taken by Yamaguchi **across
the Kanmon Strait**, and which no capitals list would ever have caught. Sixty-six points, and two
more real errors fell out of the denser set immediately (Kawaguchi, Kitakyushu).

Kanto is reordered so **Tokyo is tested first**: it is small, dense, and surrounded on three sides, so
it is the box whose bounds must be tight rather than the one that has to fight its way out from under
its neighbours.

### The Director's questions, answered

**"Does QR burst answer real addressing?"** — **No, and it is worth being precise about why.** QR
burst SIDESTEPS the problem: you point a screen at one person, so the addressing is physical rather
than in the protocol. The BLE field net is unchanged by it — a per-callsign channel there is still a
view of a broadcast, and every linked unit still hears every transmission. Real addressing means a
recipient field in the frame and a protocol version bump. The two are independent, and QR burst is
the smaller, more useful one to build first.

**50/50 pane split: CONFIRMED** by the Director, exactly on the crease. No longer a flagged default.

**The undrawn glyphs** are deferred to a future art session by the Director's call; the applied ones
read correctly on hardware.

---

## Phase 39 — QR burst, and a power-on that stops flashing

Two builds, and both turned on the same kind of question: what is this actually for, and what does
that forbid.

### The cold-boot flash

The Director asked for the green flash to be "more gentle, gradual, just like how the QUARK
materialising VFX is". That reference is exactly right and it settles the design question that would
otherwise come up: **does an eased power-on violate "stepped, not interpolated"?**

It does not, and `QuarkMaterialise` already carries the precedent in its own comment — *"stepped
motion is the house rule for STATE changes; a single scan-in is a move."* A CRT raster reaching
brightness is the same category. It is not the OS changing state, it is hardware waking up, and
hardware does not click into place.

What was there: alpha `1.0, 0.7, 0.4, 0.15, 0` at 45ms apiece. **Full-strength phosphor across the
whole display, arriving and leaving in five visible jumps over 225ms.** Now a smoothstepped
asymmetric curve — fast strike, long decay, peaking at 0.55 — in `:core/CrtPowerOn.kt` with tests.

Two details worth keeping:

* **It is timed to the boot pace, not to a constant.** `CRT_POWER_ON` lasts exactly one step: 600ms
  on the shipping DELIBERATE pace, 100ms on the dev SNAPPY one. A fixed duration would either finish
  early and sit dark or be cut off mid-wash when the lifecycle advanced.
* **The curve reaches zero on its own.** The old one ENDED BY ASSIGNING zero when the state changed,
  so a slow step could chop the wash off mid-brightness — a hard edge exactly where gentleness was
  asked for. There is nothing left to cut now.

The test asserts smoothness rather than describing it: **no per-frame jump across a 600ms beat at
60fps may be as large as the old sequence's smallest step.**

### QR burst — and the palette exception it forces

`FieldLink`'s frames are printable UTF-8 with tested chunking and reassembly, so a burst is the same
frames on a screen instead of over a radio. **One wire format**: a frame read off a screen can be
typed straight into a BLE tool, and the radio and the burst share one set of protocol tests rather
than drifting apart.

**The hard call is polarity, and the house style loses it.** Inverted QR codes — light modules on a
dark ground — are legal in the specification and read fine in dedicated scanner apps. They are NOT
read reliably by the stock iOS camera, which is precisely and only the audience this feature exists
for. A phosphor-green burst would be beautiful, on-style, and would fail the single requirement it
was built to meet. So the CODE is standard black-on-white and the SURFACE around it is house: CRT
ground, phosphor chrome, terse status copy. **A lit panel the unit projects is a better fiction than
a broken feature.**

### The second dependency in many rounds, and why not to hand-roll it

`com.google.zxing:core`. A QR encoder is Reed-Solomon, mask-pattern selection and version fitting —
about eight hundred lines of well-specified maths **where a subtle mistake produces a code that looks
perfect and does not scan.** That is the worst possible failure mode for this feature, and it is
unreviewable by eye. ZXing core is pure Java, which is why it can live in `:core` at all without
costing that module its Android-free, emulator-free testability.

### The tests decode rather than inspect, and that is the point

Every QR test runs the module grid back through ZXing's **reader** and asserts the payload survives.
An encoder bug yields a tidy square with finder patterns in the corners that simply does not scan;
there is no way to eyeball that, and "the QR looked fine" is exactly the report that would come back
from hardware.

It also caught the thing most likely to be wrong: **ZXing defaults to ISO-8859-1**, so a CJK
transmission encoded with the defaults produces a perfectly scannable code containing rubbish. Same
defect class as the chunker's codepoint handling, one layer up, and only a decode test finds it.

Sizing is asserted too rather than left as a comment: codes stay at or below 101 modules across.
A version-40 code is ~177 modules and on a phone screen at arm's length those fall below what a
camera can resolve — **speed of scanning beats fewer codes.**

### What QR burst is not

**One way.** The far end reads with a camera they already have; they cannot generate a code back
without software, which is the whole thing being avoided. On screen, not left to be discovered.

**Not addressing.** It addresses PHYSICALLY — you point a screen at one person — which sidesteps the
problem rather than solving it. The BLE net still broadcasts to every linked unit and a per-callsign
channel there is still a view of a broadcast. Real addressing is a recipient field and a version bump.

---

## Phase 40 — the sound pass, and an enabler that shipped without its wiring

The audit came first again, and again it changed the plan.

### What the count found

Cue call sites, per module, before touching anything:

> `:app` **9** · `:quark-avatar` **2** · `:app-shell` **0** · COMMS, FILES, AUDIO, CAM, MAPS, RADIO,
> SIGNAL, CONFIG, NAV — **zero, all of them.**

`SoundEngine` was moved from `:app` to `:app-shell` in **Phase 19** for exactly this reason, and its
own class comment ends *"Every docked module gains sound, not just the avatar."* It was true and
nothing acted on it. **The move made sound possible everywhere, and that got quietly mistaken for
making it happen.** Twenty-one phases later the sixteen-cue bank was still being played by one module
and a half.

Worth naming as a pattern: an enabler landing is not the feature landing, and a comment describing
what a change *makes possible* reads, a year later, exactly like a comment describing what it did.

**Two engines were also running.** `:app` owned one and `QuarkProjection` constructed its own — two
AudioTracks, two independent ideas of stealth. One now.

### The fix is a seam, not a sprinkle

The obvious approach is to add `playCue` calls across nine modules. That is how it was silent in the
first place: sound-per-call-site means sound only where somebody remembered.

`SoundRuntime` in `:app-shell` holds the one engine, reads stealth from the live state so no call
site can get it wrong, and gates on a persisted preference. Then **the cue went into the shared
control vocabulary** — `QuantumButton` and `QuantumToggle` — and the whole OS gained its click at
once. Same move as putting hinge awareness in `QuantumDialog`, and it paid the same way:

> **11 controls in `:app` · 16 in COMMS · 14 in FILES · 9 in OPTICS · 5 in SIGNAL · 4 in AUDIO ·
> 4 in RADIO** — all sounding, with **zero call sites added in any of those modules.**

The exceptions are now the thing that has to be declared rather than the rule: `cue` is a parameter,
and passing null makes a control silent.

### Where the palette earns its existence

A single click would have been cheaper. The reason there are sixteen cues is that a cue can carry
*which way it went*, and three places now use that:

* **The toggle** plays the granted two-note going ON and a neutral clunk going OFF. An Operator
  working by feel knows the state without looking.
* **The cipher** plays granted or denied on the result. Every other use of that pair in this OS is an
  analogy; a cipher either opened or it did not, and this is the literal case the palette specifies.
* **A failed field-net transmit** buzzes. It is otherwise the quietest failure in the OS — the text
  stays in the box and nothing else moves.

And a category distinction that matters: **incoming traffic gets QUARK's scan chirp, not the select
clunk.** One is the unit reporting, the other is the Operator acting. It is also the only sound in
COMMS the Operator did not cause.

### FILES, via twenty-two call sites and one function

FILES speaks through QUARK — every feedback point calls `triggerQuarkFeedback(state, message)`, and
the states are already HAPPY / WARN / SCAN, which **are** three of the cues. Wiring the mapping into
that one function gave all twenty-two her voice.

SCAN is deliberately left silent there. It means "working", it is set repeatedly through a deep
decrypt's stepped log, and chirping each step would turn a status into a stutter.

### The mute question, answered by not folding it into Stealth

Stealth already mutes. It would have been easy to call that the volume control and stop — but Stealth
also dims the display and changes QUARK's behaviour. **It is a posture, not a volume control**, and an
Operator who wants a quiet unit in a quiet room should not have to enter a tactical mode to get one.

So CONFIG gains `SOUND CUES: ENABLED / SILENT`, defaulting on, with a line under it saying it is
separate from Stealth — because both mute, and a reasonable Operator would otherwise assume one of
those controls is the other.

### Director's calls, this round

* **Density: every control.** Confirmed rather than assumed. A field tool that answers every press
  reads mechanical; that is the point of the motion and sound languages both.
* **The boot sweep stays cold-boot only.** Docking into a module is a navigation, not a power-up, and
  reusing the most distinctive cue in the palette on something ordinary would spend it.

---

## Phase 41 — FIELD NET proven, and everything left on the list

The Director sideloaded and **FIELD NET worked**: the laptop linked, read the callsign, and received a
transmission. That was the last unproven subsystem in the OS. Then all four remaining items were
approved at once, so this round closed them.

### Two things in a good report that were not good news

The report was generous in both places it could have been, and both times the generous reading was
wrong. This is the second round running that has happened, and it is now a standing note.

**"Not able to reply from laptop which I think is intended."** It was not intended — it was my tool.
The peer script only transmitted if `--send` or `--cjk` was passed at launch, so running it plain
looked like a receive-only device. It always *could* write back; there was simply no way to say
anything once the link was up. It prompts now, with input on a thread executor so incoming traffic
still prints while you are mid-sentence.

**`RADIO REPORT` returned "service down / 0 listening / 0 linked" after a successful session.** The
alarming part is not the content, it is that **the report never said whether the net was open**. So
"stowed, therefore no service" and "open, and registration failed" read identically — and I could not
tell from it either. That is precisely the failure the report was BUILT to fix, reproduced inside the
fix: **a readout that cannot distinguish its own states.** It leads with `NET OPEN` / `NET LISTENING`
/ `NET STOWED` now, and a stowed net says `SERVICE IDLE (NET STOWED)`.

Chasing it found a real race. `open()` set its "REGISTERING SERVICE" status *after* calling
`startServer`, and `onServiceAdded` arrives on a binder thread — so a fast registration could publish
ON_NET and then be overwritten back to LISTEN_ONLY, leaving the strip permanently one step behind
while the radio advertised perfectly well. Plausibly what the Director saw. The status update goes
first now, so the only writer after registration is `beginAdvertising`.

### QOS2: addressing, and being precise about what it is not

The frame body went from `<callsign>|<text>` to `<from>|<to>|<text>`, with `*` for the whole net.

**QOS1 is still accepted, read as broadcast** — and that is the correct interpretation rather than a
courtesy: a protocol with no addressing sent everything to everyone. It also keeps every hand-typed
frame in this repo's own documentation valid, and keeps an older unit on the net instead of being
reported incompatible and ignored. The protocol TAG decides how the body splits, never its shape;
reading a QOS1 message with QOS2 rules would turn the first bar-separated word of the text into a
recipient, which is pinned by a test.

**The warning had to get MORE careful, not less.** It used to read "NOT A PRIVATE LINK — EVERY LINKED
UNIT HEARS THIS", which was right when a peer channel was a view of a broadcast. It would have been
very easy, and wrong, to drop it once frames carried addresses. **Addressing is routing, not
confidentiality**: BLE notifies every subscriber regardless, other units merely decline to display
what is not theirs, and anyone with a generic BLE tool reads all of it. So the line now says
`ADDRESSED, NOT PRIVATE — OTHERS ON THE NET CAN STILL READ IT. USE CIPHER.` and points at the thing
that actually conceals, which has been built since Phase 32.

### The field terminal, and the security problem BLE never had

A hand-rolled HTTP server, no library. NanoHTTPD or Ktor would bring a general-purpose stack with
routing trees, sessions and content negotiation — all of which this deliberately does not want. The
whole surface is one page and two endpoints, and every dangerous line of it is in `:core` under
seventeen tests.

**A GATT service is reachable within a few metres by something deliberately scanning. An HTTP server
is reachable by everything on the subnet.** That single sentence is the design:

* A **pairing code** on every request, checked *before* the path is even considered — so an
  unauthenticated prober cannot learn which endpoints exist from the difference between 403 and 404.
* **Regenerated every start**, so a URL screenshotted yesterday is dead today.
* **Length-constant comparison**, because a fast early-exit compare leaks the code one character at a
  time to anyone who can time it.
* **No filesystem at all.** Not filtered — absent. A server that maps a path onto storage is one
  traversal bug away from serving the Operator's documents to the café.

The two transports also composed better than either was designed for: **QR burst now hands out the
terminal's URL.** The recipient points the camera they already have at the unit and lands in a
two-way conversation with nothing installed. Neither piece was built for the other; they fit because
both answer the same question.

**The browser gets its own channel rather than a bridge.** The tempting shortcut is to relay browser
traffic onto the BLE net — which would rebroadcast a stranger's words to every linked unit under this
unit's callsign. Nobody would choose that if asked. If the Operator wants something relayed they can
retype it, which is the moment they decided to.

### Scope, stated rather than implied

The terminal serves over the network the unit is **already on**; it does not raise a hotspot.
`startLocalOnlyHotspot` has an awkward lifecycle, varies by OEM, and on many devices drops the unit's
own connection. That is a real feature and a separate one, and bolting it on here would have risked
the part that works for the part that might.

### Checkpoint β is cut

Signed release built and verified: `CN=QuantumOS Field Unit`, SHA-256 `b0b88952…`. **302 unit tests,
0 failures.** `CHECKPOINT-BETA.md` is the verification pass — scope frozen, nothing new from here,
only what the pass finds gets fixed.

Sequencing note worth keeping: the Director asked for all four items including β, and β had to go
**last**. Stamping a milestone and then adding three features to it is not a milestone.

---

## Phase 40 — Hunyuan3D pilot: the geometry is reachable, and the aspect ratio was the whole game

Director, parallel to the beta retest: "what about a pilot study = experiment into pushing QUARK's
rendering? I have Hunyuan pipeline installed on ComfyUI now." Director's two calls up front: run it
as an **authoring** experiment with ship-3D held behind the result, source it from the reference
folder ("the very first blender models were too far from the par"), and allow **one tuning pass**.

### What is actually installed, checked rather than assumed

Probed `127.0.0.1:8188/object_info`. The Hunyuan video and image nodes are present but are ComfyUI
core stubs with **no checkpoints behind them**; the only Hunyuan weights on disk are
`hunyuan_3d_v2.1.safetensors`. So the capability is image-to-3D and nothing else, and this pilot is
concretely about reconstruction.

**Geometry only.** There is no local texture stage. The texture nodes that do exist
(`Tencent3DTextureEditNode`, `MeshyTextureNode`, `TripoTextureNode`) are **paid cloud API nodes that
would upload the Director's unreleased character art to a third party** — a decision for the
Director, not a step in a script, and not taken.

### What this pilot is NOT

Era 2 closed reconstruction, and the reason is one no better reconstructor touches: the presentation
is a projection housing, front-on, static at rest, and "never needs a viewing angle the plate does
not already contain". That decision still stands. **Nothing here ships.** No mesh in the APK, no 3D
renderer, `SceneView` and its 24.98 MB stay deleted.

What it is for is the plate pipeline's one documented weakness — **identity drift**. Plates are Flux
edits at denoise 0.30–0.45, and those numbers are low precisely because at 0.45 the model redraws her
face; HAPPY had to drop to 0.30. A mesh is an identity lock: depth and normal passes from one
canonical source, at one canonical camera, for every state. Authoring tool, upstream of
`chroma_key.py`, invisible at runtime.

### The four runs that failed, and the one thing wrong with all of them

Runs 1–4 produced a solid 2x2x2 cube at mesh threshold 0.0, and clouds of horizontal shards at 0.5
and 0.6. Two of those runs were spent on the wrong suspects: the background contract (a real defect —
the model wants background-removed subjects and was being shown figures on a dark navy field, which
it reconstructed as a flat 167 x 8 x 64 cm **card**), and then the mesh iso-level, which was never
wrong at all.

The Director sent a screenshot of a graph that works, and the difference was a node I did not have:

> **`ModelSamplingAuraFlow`.** Hunyuan3D v2 is a flow-matching model. Without that wrapper the
> sampler runs the wrong sigma schedule, the latent never denoises, and the decoded field is noise.
> That is why no threshold worked — there was no surface in there to find. Every threshold was a
> different way of slicing the same garbage, and the "correctly proportioned bounding box" I read as
> encouraging at 0.6 was the extent of the noise, not of a body.

**The lesson, written down because this project keeps paying for it:** I inferred a cause from a
plausible symptom and tuned against it, twice, instead of getting a known-good reference to diff
against. A working example beats a good hypothesis. The Director had one the whole time. Four other
deltas came with it and were all adopted — scheduler `normal` not `simple`, CLIP-vision crop `none`
not `center`, latent 4096 not 3072, `basic` meshing at 0.60 rather than `surface net`.

### The finding that transfers straight back to the Director's own graph

The reproduction ran and produced a body — **128.1 cm wide at 167 cm tall**. Squat, thick-legged,
wide-hipped, with a head carrying no detail. The same signature is visible in the Director's own
render.

`QUARK_HiRes1.png` is **560 x 1536**. `CLIPVisionEncode` resizes its input to a square **without
preserving aspect**, so a figure two and a half times taller than she is wide reaches the model
squashed to a third of her height — and the reconstruction faithfully returns a squat, wide person.

That was the one authorised tuning pass, spent on padding the source to square first:

| | W | D | H | verts | loose parts |
|---|---|---|---|---|---|
| raw 560x1536 source | 128.1 cm | 70.9 cm | 167 cm | 12,804 | 2 |
| letterboxed to square | **49.5 cm** | **35.0 cm** | 167 cm | 52,447 | **1** |

49.5 x 35.0 x 167 cm is a real human figure. One connected body, four times the geometry, and
recognisably QUARK from all four sides — hair bun, shoulder line, hands, boots.

### Two harness findings worth keeping

**ComfyUI's `voxel_to_mesh` "basic" emits an unwelded quad soup.** Every face carries its own four
vertices and shares none, so a loose-parts pass on raw output reports 12,832 islands of 4 verts each,
"keeps the largest", and throws away the entire model — which is exactly what happened, while the log
line read 0.0% and sounded useful. Merge-by-distance at a tenth of the voxel pitch first; only then
does connectivity mean anything.

**The first good reconstruction rendered as an unreadable blob and was nearly discarded.** It came out
lying along Y with a stray island stretching the bounding box, so the camera framed the outlier. The
NUMBERS were already saying "this is a person" (42.9 x 48.2 x 167.0 cm) while the picture said
nothing. Trusting the picture over the measurement would have thrown away the run that finally
worked — the exact inversion of this track's own rule. The render script now uprights by baking the
transform into the mesh data and reports loose-part counts before framing anything.

### Where it stands, and what is NOT established

Established: the pipeline runs locally, end to end, **65 s a reconstruction**; the proportions are
correct once aspect is preserved; the silhouette is hers.

Not established, and deliberately not pushed further because the tuning pass is spent:

* **Whether the geometry is hers to the standard identity-locking actually needs.** The side-by-side
  against the shipping IDLE plate is not yet a fair test — the plate is a three-quarter crop at high
  fidelity, the reconstruction a full-body clay. It needs matched framing at the shipping crop box,
  and then the Director's eye.
* **The terracing.** Visible voxel stepping over the whole surface, and it is the MESHER, not the
  reconstruction: `basic` thresholds occupancy into binary voxels at octree 256. `surface net`
  interpolates the crossing, and octree 512 is available. Both are extraction-side, cheap, and change
  nothing upstream — the obvious next move, and not taken here.


### Addendum — surface net at octree 512, and the face question answered

One run, no retries, at the Director's instruction.

| | verts | faces | GLB | W | D | H |
|---|---|---|---|---|---|---|
| basic @ 256 | 52,447 | 105,020 | 0.9 MB | 49.5 cm | 35.0 cm | 167 cm |
| **surface net @ 512** | **210,356** | **425,607** | **7.6 MB** | 49.7 cm | 35.4 cm | 167 cm |

**The terracing is gone completely.** Four times the geometry, and what it buys is real: the hair bun
resolves into individual strands, the torso panel seams read, the hip and knee plates separate, the
boots have a heel break, the fingers are articulated, the spine line runs down the back. This is a
clean character mesh rather than a voxel blob.

Note the proportions: 49.7 x 35.4 x 167 against 49.5 x 35.0 x 167. **Identical to within a
half-centimetre**, which confirms what the change was supposed to be — the extraction got finer and
the reconstruction did not move. Also worth recording: surface net's output is already welded
(210,758 -> 210,369 verts, a 0.2% merge) where `basic`'s was a fully unwelded quad soup.

**And the face limit is confirmed, with evidence rather than argument.** The head crop shows hair
resolved to the strand, and a face that is a smooth mask: eye sockets are shallow depressions, the
nose a soft bump, the mouth barely present, the headband circlet absent entirely.

That split is the whole finding, and it is not a resolution problem:

> **Hair is SHAPE in the reference art. The face is PAINT.** Hunyuan3D recovers geometry that exists
> as geometry in the source. Raising the octree from 256 to 512 samples the same field more finely;
> it does not add information that was never in the 560px-wide view. The hair came out because it is
> genuinely modelled in the source render. The face did not because, geometrically, it is nearly
> flat there — the eyes, brows and mouth are painted onto a smooth surface.

So "reference-art-level facial features" is closed by this route at this input resolution, exactly as
predicted before the run. The open question it leaves is a good one and is cheap to answer: the
character bible carries HEAD & EXPRESSION insets at far higher pixels-per-face, front, three-quarter
and back, plus all four states. A **head-only reconstruction** from those is a different experiment
with a genuinely different input, and it has not been tried.


### Addendum 2 — the head-only reconstruction, and the face limit reversed

The Director added `reference/QUARK_CloseupFrontview.png` -- a face close-up delivered on the house
magenta key, 1254x1254, with the face about 500px across against roughly 80px in the full-body view.
Keyed through the same R-G separation `chroma_key.py` uses (background +223, subject +24), letterboxed
to square, single view, same proven graph, surface net @ 512.

**The face limit was an INPUT limit, not a method limit, and this reverses the previous addendum's
conclusion.** At 1,004,235 verts / 2,074,646 faces the reconstruction has: a brow ridge, real eye
sockets with lids, a nose with a defined bridge and nostrils, lips with a philtrum and separated
upper and lower, a jawline, cheekbones, and a PROFILE that reads correctly through the nose-lip-chin
relationship. The audio module resolves as a proper disc with its ring. Neck seams, collarbone and
shoulder armour panel lines are all present.

Same model, same settings, same seed -- six times the pixels across the face. Everything the previous
run concluded about "paint versus shape" was true of that input and false as a general claim.

**Why this matters more than it first looks:** the app's primary QUARK surface is `PLATE_BUST`, head
and shoulders. **The head-only reconstruction covers exactly the framing that actually ships.** The
full-body mesh is the supporting asset, not the main one.

Two honest defects in it: the eyes are sculpted as closed lids rather than open eyes with a spherical
eyeball (open eyes are painted specular detail, so this is expected and is a sculpt-pass fix, and in
any real pipeline eyes are separate geometry anyway), and the headband circlet is faint to absent.

Note the scale line in the render log is meaningless for this asset -- `pilot_render_front.py` scales
the tallest axis to the sheet's 167 cm, which is a full-body figure's height being applied to a bust.


### Addendum 3 — the bust comparison, and the Director's route

Rendered the head mesh into the shipping bust canvas -- 779x956, the shared crop box
`(121, 40, 900, 996)` the whole bust set is keyed to -- and put it against `quark_state_idle.png`
side by side and as a 50% blend. The blend is the test: a side-by-side lets the eye forgive a jaw
sitting twenty pixels low, an overlay does not.

**The landmarks co-register.** Eye line, nose, mouth, jaw, the hair silhouette and its loose tendrils,
the neck seams, the shoulder line and the armour panels all fall within a few pixels. In the blend the
plate's headband circlet sits across the mesh's brow where it belongs. The mesh's bust ends a little
higher than the plate's and the shoulders are marginally narrower.

Stated honestly: the framing was matched by FILLING THE FRAME, not by a landmark alignment, so some of
that agreement is the camera fit rather than the geometry. What the overlay does establish is that no
gross misregistration exists -- and that is what Use A needs. **The geometry lands where the painted
face already is.**

### Director's route, decided

**A, then C, with B remaining in scope. The current in-app plate implementation stays as the
fallback** -- nothing is replaced until something better has been shown on hardware.

Tools approved: **InstantMeshes** for retopology and **Mixamo** for auto-rigging. Two constraints
recorded because they change who does what:

* **Mixamo uploads the model to Adobe.** The Director approved this explicitly after it was flagged.
  It still cannot be done from here -- it needs an Adobe account login, and signing in on the
  Director's behalf is out of bounds. The mesh gets prepared and handed over; the upload is theirs.
* **InstantMeshes is not installed and will not be downloaded from here.** Blender's built-in
  QuadriFlow is already on the machine and is likely sufficient for a static hologram at 20-40k
  quads. First retopo pass uses QuadriFlow; InstantMeshes gets installed only if the edge flow proves
  inadequate, so the need is demonstrated before the tool is added.

Also recorded: **there are no ControlNets installed at all.** Use A does not need one. Rather than
conditioning Flux with a depth map, render the mesh, shade it in house style, and run the EXISTING
Flux edit over it at low denoise -- the mesh holds pose and identity, Flux adds surface finish. That
works with what is on disk today, which is why A goes first.

### Reference art requested, in priority order

1. **The four states as face close-ups** -- NEUTRAL / FOCUSED / WARM / ALERT, same framing and magenta
   key as `QUARK_CloseupFrontview.png`. Highest value by a distance: per-state heads or blend-shape
   targets, and it feeds A directly.
2. **Profile and three-quarter face close-ups** at that resolution. The current head's profile is
   inferred rather than observed.
3. **A T-pose or A-pose full body.** The present reference is a relaxed stance with the arms slightly
   forward, which bakes that pose into the mesh and is poor for rigging.
4. **Hands close-up.** Currently mittens, and hands are the classic reconstruction failure.
5. **Eyes clearly open** in at least one close-up. The reconstruction sculpts closed lids because open
   eyes are painted specular detail.


### Addendum 4 — a design fork caught, and three state heads

**The fork, first, because it nearly went into the pipeline.** The Director added three state
close-ups (FOCUS / WARM / ALERT) and they were a DIFFERENT DESIGN from the NEUTRAL close-up and from
every shipping plate: a hard armoured crest plate instead of the jewelled circlet, a white angular ear
unit instead of the ring disc, lilac hair, violet accent and violet eyes against blonde/cyan/blue.
The three were internally consistent with each other; NEUTRAL was the odd one out.

Flagged rather than built on. The colour differences would not have mattered -- the bake is
neutral-value and the accent is tinted live from `PhosphorHueRuntime`, exactly as the Phase 4 palette
decision specifies -- but the HEADPIECE, EAR MODULE and HAIRLINE are geometry, and reconstructing
those four would have produced three heads with an armoured crown and one with a human hairline. Not
a state set: four different characters. There was a scope consequence behind it too, since all eight
shipping plates use the NEUTRAL design and would have been silently stale.

Director: "You are right, I should not have let them slipped." FOCUS and WARM were redrawn on canon
and replaced; **ALERT still carries the old design and is deliberately not reconstructed**, borrowing
FOCUS's asset as a placeholder until its art is redrawn.

Worth naming what this was: **identity drift arriving in the reference art itself** -- the exact
failure the mesh-as-identity-lock idea exists to fix, one layer earlier than the plan assumed.

### The three heads

`comfy/head_states.py` -- key, letterbox, reconstruct, fetch, per state. A driver rather than
hand-edited constants, because ALERT gets re-run alone later by someone who will not remember which
six module-level values had to be right.

| state | source | verts | GLB | bbox |
|---|---|---|---|---|
| neutral | `QUARK_CloseupFrontview.png` 1254² | 1,045,371 | 38.6 MB | 1.923 x 1.266 x 1.968 |
| focus | `QUARK_Closeup_FOCUS.png` 1254² | 1,049,705 | 38.7 MB | 1.918 x 1.234 x 1.972 |
| warm | `QUARK_Closeup_WARM.png` 1024² | 928,260 | 33.7 MB | 1.934 x 1.261 x 1.970 |
| alert | *(placeholder: focus)* | — | — | — |

**The expressions came through as geometry, which is the result.** FOCUS has the brow genuinely drawn
down and in, a firmer jaw, a flatter tighter mouth. WARM is an unmistakable smile -- raised corners,
lifted cheeks, a rounder face. These are not lighting differences; they are sculpted.

Dimensions agree to within about 1% across all three, so the reconstruction is stable state to state.

**But the difference maps say they are three heads, not one head with three faces.** 21.9% of the
frame differs between neutral and focus, 18.8% between neutral and warm, and the difference is NOT
confined to the face: the hair strands are completely re-authored each time, and the shoulders and
collar move. That is exactly what independent reconstructions do.

The architectural consequence, and it decides how C is built:

> **Reconstruct once, express many.** Three separate meshes cannot be blended and cannot be swapped
> at runtime -- the hair alone would pop. For a rigged head, ONE mesh (neutral) gets retopologised and
> the expressions become shape keys on that topology. The per-state reconstructions are useful as
> SCULPTING TARGETS for those keys, and they are directly useful for A, where each state conditions
> its own plate and re-authored hair costs nothing. They cannot themselves be the shape keys.

Eyes are sculpted closed in all three, as in the first head. Still expected, still a sculpt-pass fix,
and eyes are separate geometry in any real pipeline.


### Addendum 5 — the Director's retopology, inspected

Two files arrived in `reference/`, both about 1 MB. `comfy/inspect_asset.py` was written to answer
"will this come in handy" with numbers rather than a viewport glance, because a triangulated export
and a clean quad cage look identical in a screenshot.

| | verts | faces | quads | UVs | rig |
|---|---|---|---|---|---|
| `..._Clone1.fbx` | 11,036 | 10,811 | **10,793 (99.8%)** | none | none |
| `..._Clone1.glb` | 11,036 | 21,604 | **0 (0.0%)** | none | none |

**Same mesh, and the GLB is useless for anything topological. glTF cannot store quads**, so the
exporter triangulated the cage on the way out -- identical vertices, destroyed edge structure. The
FBX is the asset; the GLB is a delivery format. Worth writing down because the two sit side by side
in the folder under nearly the same name and the wrong one silently costs a rigging session.

It is genuinely QUARK: **49.7 x 36.5 x 167 cm** against the reconstruction's 49.7 x 35.4 x 167, so
within a centimetre. Material is `tripo_mat_6a0da896` -- it went through Tripo.

**Wireframe check, because 99.8% quads says nothing about EDGE FLOW.** The cage is a clean, regular,
isotropic grid -- excellent for subdivision, baking and body deformation. But it has **no edge loops
around the eyes or the mouth**; the quads simply flow uniformly across the face. Facial deformation
on that topology smears, because there is no loop structure to fold along.

And the retopo is a **mannequin**: panel seams, armour plates, hair strands, ear module and facial
features are all gone. That is correct behaviour for an 11k cage off a 210k sculpt -- the detail lived
in high-frequency geometry -- but it means the asset is only half finished. The detail is recoverable
by **UV unwrapping the cage and baking normal + AO from the high-poly heads**, and with no UV layer
present, none of that has happened yet. That is the single largest missing step.

**What it unlocks, and it is the thing that was blocking C.** Addendum 4 found three independent
reconstructions could not be a state set -- three heads, not one head with three faces. A shared
retopology is exactly the answer: transfer all four expressions onto ONE topology as shape keys.
This cage is that shared topology for the body.

**What it does not solve.** The head carries roughly 2k of the 11k verts, with no facial loops and no
features. The app's primary surface is `PLATE_BUST` -- head and shoulders -- so the head is the part
that matters most and is the part this serves least. It wants its own retopology at higher density
with proper loops around the eyes and mouth, either from Tripo on the head sculpt alone or by
wrapping a loop-correct human base onto it. Noted while inspecting: **MPFB (MakeHuman for Blender) is
installed**, which supplies exactly such a base.

**Practical sequence for C, now concrete:**

1. UV unwrap the FBX cage.
2. Bake normal + AO from `quark_head_neutral.glb` / the body sculpt onto it. Without this it stays a mannequin.
3. Rigify on the body -- clean quads at 11k is what auto-weighting wants.
4. Head: separate, denser retopology with facial loops, then expressions as shape keys transferred from the FOCUS/WARM sculpts.


### Addendum 6 — UV unwrap and normal bake, and the local Comfy MCP connection

**The MCP connection first.** `comfy-mcp` 0.10.0 was installed but its prerequisite was not -- there
was no `comfy` binary anywhere on the machine, so the server would have started and been unable to
reach anything. `comfy-cli` 1.18.0 installed, and the server registered in `~/.claude.json` under the
existing `mcpServers` block (backed up first to `.bak-comfy-mcp`), with ABSOLUTE paths for both the
command and `COMFY_BIN` -- the guide warns that MCP clients launch servers without the shell's PATH,
and here that warning is load-bearing.

Verified rather than assumed: a stdio handshake returned `initialize` OK and **39 tools**, and
`comfy env` reports the live server at `127.0.0.1:8188`. One real defect found in passing --
comfy-cli's workspace was the guessed default `Documents\comfy\ComfyUI`, **a directory that does not
exist**. Live-server tools would have worked; every install-management tool (`install_node`,
`download_model`, `update_comfyui`) would have pointed at nothing. Repointed at the real
Comfy-Desktop install. The connection is live only after a session restart.

### The bake

`comfy/retopo_bake.py`. Cage in, sculpt in, register, MEASURE, unwrap, bake.

**The measurement gate is the part worth keeping.** A selected-to-active bake ray-casts from the cage
out to the high-poly; if the two are not in register the rays hit the wrong surface and produce a
confident, plausible normal map made of nonsense -- no error, nothing obviously wrong in a file
listing. So surface distance is sampled and printed before anything bakes, and the bake refuses above
a 1%-of-height mean.

    cage 11,036 verts / 10,793 quads / UV layers NONE
    high 210,758 verts, scaled x0.5066 onto the cage
    surface distance: mean 0.87% (1.46 cm), p95 2.62% (4.38 cm), max 4.38% (7.31 cm)

Unwrapped with Smart Project (angle limit 66 degrees, island margin 0.003), baked NORMAL at
2048x2048, exported the cage WITH its UVs so the unwrap is not trapped in one process.

**It works.** Hair strands, facial features, chest and abdominal panel seams, knee plates, boot cuffs
and the collarbone all come back on an 11k cage that had none of them.

**Two bakes, and the second proved the problem is not the setting.**

| ray distance | result |
|---|---|
| 4% (6.7 cm) | under-reaches; left arm, left thigh and right shoulder bake FLAT -- dead dark patches |
| 9% (15 cm) | those fill in, but the arm's ray now reaches the TORSO behind it -- inner arm and inner thigh cross-read into dark bands |

No value fixes both, because the fault is not the ray: the cage and the sculpt are up to 7 cm apart
there. Stopped rather than swept. The real fixes are a cage retopologised from THIS sculpt rather than
from a separate reconstruction, or Blender's explicit CAGE OBJECT mode -- duplicate the cage,
shrink/fatten outward, bake through it -- which gives per-region reach that one global number cannot.

AO was deliberately not baked. Baking ambient occlusion on top of a normal map with known artifacts
would bake the artifacts in twice.


### Addendum 7 — the cage-object bake works; the Rigify bind silently did not

**Cage object, and it did what two ray distances could not.** A copy of the low-poly displaced 5% of
height (8.3 cm) along its normals, used as the bake cage. Rays now start on that surface and follow
interpolated cage normals, so reach is per-region instead of one global number:

| approach | result |
|---|---|
| ray 4% | under-reaches; arm, thigh, shoulder bake FLAT |
| ray 9% | fills those, but the arm's ray reaches the torso -- inner arm and thigh cross-read |
| **cage object, 5% inflate** | **left-arm streak largely gone, right inner-thigh band cleared, leg panel seams and boot detail crisper** |

Residual dark patches remain at both deltoids and one inner thigh -- the worst-disagreement regions.
Stopped there as promised rather than sweeping the inflate value.

### The rig generated correctly and the bind failed silently

`comfy/rigify_bind.py`. Rigify metarig added, scaled uniformly to the figure, stood on the soles, and
generated: **QUARK_RIG, 706 bones, 160 DEF- bones, full FK/IK controls.** The mesh got an Armature
modifier pointing at it and **160 correctly-named `DEF-*` vertex groups**.

All of which reads like success, and none of it was.

    verts 11036, unweighted 11036 (100.0%)
    groups holding any weight: 0 of 160

**Every group empty. Not one weighted vertex.** Blender's automatic weighting creates the groups from
the deform bones first and then runs bone-heat diffusion; when the solve fails it leaves the empty
groups behind. So the mesh had a rig, a modifier, a parent, and a full set of correctly-named groups,
and could not deform by a millimetre.

It took three wrong turns to find, each worth recording because each is a different flavour of the
same trap:

1. The pose test grabbed `[0]` of the scene's armatures and got **QUARK_METARIG**, not QUARK_RIG.
   The metarig has no `_fk` controls, so every pose silently did nothing and the flat render looked
   like a bind failure. It was a lookup failure. Both armatures are supposed to be there.
2. Posing the FK controls on the real rig also did nothing, because **Rigify limbs default to IK** --
   `upper_arm_fk.L` is a live handle wired to nothing until `IK_FK` is 1.
3. Only then did the vertex-weight count expose the actual fault.

**Root cause: metarig placement.** Bone heat needs each bone to lie inside the mesh volume, and a
uniformly scaled metarig stood on the soles does not put Rigify's default arms inside QUARK's arms.
The landmark check written to catch exactly this was too crude -- it reported a plausible -2.4 cm at
the chest while the bind was failing completely. (Its waist figure was meaningless anyway: the
"shoulder" slice measured NARROWER than the "waist" slice, so those landmarks were not measuring what
their names claimed.)

`rigify_bind.py` now counts weighted vertices and fails loudly under 90%. **The group count is not
evidence of anything** -- that is the durable lesson here.

**What this means for C.** Metarig fitting is the one step of Rigify that genuinely cannot be done
headlessly: it is joint-by-joint placement judged against the silhouette in the viewport. The
generated rig, the UVs, the normal map and the cage are all real and reusable; the fit is a Director
task, or a much larger automated joint-estimation job with no guarantee.


### Addendum 8 — the head cage, done locally, and why QuadriFlow was abandoned

`comfy/head_retopo.py`. Sculpt in, manifold cleanup, reduce, unwrap, bake through a cage object.

| | verts | faces |
|---|---|---|
| head sculpt | 1,004,235 | 2,074,646 |
| **head cage** | **7,262** | **14,855** |

**138x fewer vertices, and the render is very close to the sculpt.** The plain cage is visibly
faceted -- blocky nose, flat face; with the baked normal map it carries the brow, nose, lips,
philtrum, neck seams, collarbone, shoulder panels and hair strands.

**The prediction about alignment held, and it is the headline number:**

    head cage (retopologised FROM the sculpt):  mean 0.043%,  p95 0.110%,  max 0.238%
    body cage (a separate reconstruction):      mean 0.87%,   p95 2.62%,   max 4.38%

Twenty times tighter, and that is the whole difference between the two bakes. The body cage's
deltoid and inner-thigh artifacts were never a ray-distance problem; they were a shape disagreement,
and generating the cage from the sculpt removes it at the source rather than compensating for it.

### QuadriFlow was refused three times, and the third diagnosis was the right one

It warns "needs to be manifold and have face normals that point in a consistent direction". So:

1. Made it manifold. Voxel remesh took non-manifold edges from **88,792 to 0**. Still `CANCELLED`.
2. Recalculated normals AFTER the remesh rather than before -- the first attempt had recalculated and
   then thrown the result away by remeshing over it. Still `CANCELLED`.
3. Measured properly:

        V 632,512   E 1,265,480   F 632,740   ->   Euler V-E+F = -228

   Zero non-manifold verts, zero non-manifold edges, zero boundaries, zero loose geometry -- and
   **roughly 115 handles**. The voxel field bridges the gaps where her hair strands nearly touch, and
   every bridge is a tunnel. The mesh is manifold AND a 115-holed pretzel, which is not something a
   quad-field solver will parameterise.

**Quads were then dropped deliberately.** They matter for subdivision and for edge-loop deformation
under bones. This cage exists to carry a normal map and to receive shape keys transferred from the
FOCUS and WARM sculpts, and neither cares whether a face has three corners or four -- a shape key
just moves each vertex to a target position. Chasing quads would have been optimising something that
is not the requirement. This also corrects the earlier claim that isotropic topology blocks facial
expression: it blocks a face RIG, not a shape-key state set.

**Two gates earned their keep this run.** The first version reported a "cage" of 239,257 faces at 0%
quads and an alignment of 0.003% -- both real numbers, both describing the untouched input, because
the script read the object afterwards instead of the operator's return value. And the face-count gate
caught a clean off-by-two: Decimate's ratio is a fraction of the TRIANGULATED mesh, and voxel remesh
outputs quads, so dividing by the polygon count asked for exactly twice the target (29,452 against
15,000).

Residual: faint speckling in the thin hair strands and along the collarbone seam, where the geometry
is thinner than the cage offset. Minor, and not chased.


### Addendum 9 — the state set exists: one head, three expressions

`comfy/head_shapekeys.py`. This is the step Addendum 4 said was needed and Addendum 8 made possible:
three independent reconstructions become one mesh with three positions per vertex.

| | face mean | face max | back mean | back/face |
|---|---|---|---|---|
| NEUTRAL (control) | 0.006% | 0.057% | 0.000% | 0.01 |
| FOCUS | 0.139% | 1.429% | 0.001% | 0.01 |
| WARM | 0.123% | 1.627% | 0.001% | 0.01 |

**The hair is now identical across all three states.** That was the whole point -- three separate
heads could never be swapped because the hair would pop, and the difference maps now show change
confined to the brows, eyes, nose and mouth.

Three things had to be right, and two of them only became visible because they were measured.

**A control, first.** NEUTRAL is transferred onto the sculpt the cage was made FROM, so its shape key
must be near zero. It is (0.006%). Without that line, a broken harness and a broken expression look
identical.

**Bounding-box registration was not enough, and the gate said so.** The first run came back with
back/face ratios of 0.90 and 1.62 -- the back of the skull moving as much as the face, which is what
a misalignment looks like and not what an expression looks like. Cause: **the three sculpts have
genuinely different hair**, so matching their bounding boxes matches their hair volumes and leaves
the faces offset. Fixed with **ICP registered on the face vertices only** (Kabsch fit, twelve
iterations, with a hand-rolled 3x3 Jacobi SVD since mathutils has none). Residuals settled at 0.63%
and 0.55% -- that remainder IS the expression plus reconstruction noise, which is what should be left
after a rigid fit.

**The delta is masked to the face, by design rather than as a workaround.** Even perfectly
registered, the back of the head still differs between states because the hair really is different
and no alignment fixes that. So the offset is full strength within 0.22 of extent from the nose tip,
smoothstepped to zero by 0.42 -- 429 vertices at full, 2,113 in falloff, 4,720 frozen. The hair and
skull cannot move, by construction.

**And the delta is SMOOTHED, not the mesh.** The first good run produced a smooth Basis face and
visibly FACETED FOCUS and WARM faces. Nearest-surface-point shrinkwrap snaps each cage vertex to the
closest point on a 1M-vertex sculpt, and neighbouring cage vertices land on different micro-features;
the expression came through and so did per-vertex jitter on top of it. An expression is low-frequency
and the jitter is high-frequency, so averaging the OFFSET VECTORS over each vertex's neighbours (ten
passes at 0.6) keeps the first and removes the second. Smoothing the positions instead would have
flattened the face's real shape.

**Known trade-off, stated rather than hidden.** Smoothing halved the amplitude -- face max went from
3.478% to 1.429% -- so the expressions read subtler than the source sculpts. Two things recover it if
the Director wants more: Blender shape-key values go **above 1.0**, so a key can simply be
over-driven at use time, and the smoothing strength is a named constant. Neither needs a re-transfer
of the pipeline.

Exported as `.blend` and as `.glb` with morph targets, which is the form any runtime would want.

### ALERT closes the set

The Director redrew ALERT on canon and it was checked against the other three before anything was fed
to it -- jewelled circlet, cyan gem, ring ear discs, blonde, blue eyes. That eyeball is now a standing
step in `head_states.py`: the first three state close-ups arrived on a different design and would have
put two characters into one state set, and the only thing that caught it was looking.

| | ICP residual | face mean | face max | back/face |
|---|---|---|---|---|
| NEUTRAL (control) | 0.047% | 0.006% | 0.057% | 0.01 |
| FOCUS | 0.634% | 0.139% | 1.429% | 0.01 |
| WARM | 0.545% | 0.123% | 1.627% | 0.01 |
| ALERT | 0.651% | 0.134% | 1.270% | 0.01 |

**All four states on one topology, one set of hair, every gate green.** `PLATE_BUST` is head and
shoulders, so this is the surface the app actually draws -- the state set for the shipping framing is
complete, as geometry, for the first time on this track.

The placeholder is gone: ALERT has its own reconstruction and its own shape key.

### Files

    comfy/turnaround_slice.py              six-panel projection split of the turnaround sheet
    comfy/pilot_matte_views.py             background key onto white, per the model's input contract
    comfy/hunyuan3d_reference_to_mesh.py   the shape graph; VIEW_MODE single|multi
    comfy/pilot_render_front.py            weld, upright, four orthographic clay views (run under Blender)
    renders/pilot/_contact_views.png       basic @ 256, four sides
    renders/pilot/_contact_sn512.png       surface net @ 512, four sides -- the one to look at
    renders/pilot/_head_sn512.png          the head crop off the BODY mesh -- the face limit
    renders/pilot/_head_only_sn512.png     the HEAD-ONLY reconstruction -- the limit reversed
    comfy/pilot_bust_compare.py            render at the shipping bust crop box (run under Blender)
    renders/pilot/_bust_vs_plate.png       plate | mesh | 50% blend -- the registration test
    comfy/head_states.py                   per-state head reconstruction driver
    export/quark_head_{neutral,focus,warm}.glb   the state heads -- AUTHORING ONLY, never shipped
    renders/heads/_state_set.png           three states + two difference maps
    comfy/inspect_asset.py                 topology/UV/rig report for any GLB or FBX
    renders/retopo/head_wire.png           the retopo cage's edge flow at the face
    comfy/retopo_bake.py                   unwrap + measure-gated normal bake (Blender)
    export/baked/quark_retopo_uv.fbx       the cage WITH UVs
    export/baked/quark_retopo_normal.png   2048 normal map (ray 9%; see trade-off note)
    renders/retopo/_bake_result2.png       plain cage vs normal-mapped cage
    renders/retopo/_cage_vs_raydist.png    plain | ray-9% | cage-object
    comfy/rigify_bind.py                   metarig fit + generate + bind, weight-gated
    comfy/inspect_asset.py                 five-number check for any GLB/FBX
    export/rigged/quark_rigged.blend       rig generated; BIND EMPTY, see Addendum 7
    comfy/head_retopo.py                   local head retopo + unwrap + bake (Blender)
    export/head_retopo/quark_head_cage.fbx 7,262-vert head cage with UVs
    export/head_retopo/quark_head_normal.png  2048 normal map baked from the sculpt
    renders/retopo/_head_bake.png          cage | cage+normal | the 1.0M sculpt
    comfy/head_shapekeys.py                ICP + masked, smoothed shape-key transfer
    export/head_retopo/quark_head_states.blend  one head, Basis + FOCUS + WARM
    export/head_retopo/quark_head_states.glb    the same, as morph targets
    renders/heads/_shapekeys.png           basis | focus | warm | two difference maps
    renders/heads/_state_set_final.png     all four states + three difference maps
    export/quark_head_alert.glb            the ALERT sculpt (canon art)
    renders/pilot/_vs_shipping_plate.png   against quark_body_idle, framing NOT yet matched

Multi-view conditioning (`Hunyuan3Dv2ConditioningMultiView`, front/left/back/right off the turnaround
sheet) is written and wired but has never run against a known-good pipeline — every multi-view attempt
predates the `ModelSamplingAuraFlow` fix. It is one flag away and is the first thing to try next,
because the sheet's four drawn views are the difference between a back that is observed and a back
that is invented.

---

## ▶ RESUME HERE — next session

**State: β ROUND 1 IS RUN. FOUR FAILURES, FIXED, AWAITING RE-VERIFICATION.** Scope is frozen. 303
unit tests, 0 failures. Nothing committed — the Director commits personally.

> **Superseded below.** The pass HAS happened (2026-08-24). Almost everything held, the half-open
> fold included; FILES had no way back out of a document, QR burst would not scan from a stock
> iPhone camera, FIELD NET's two-way link worked exactly once, and the sound palette was inaudible
> apart from QUARK. All four are fixed and a debug APK is built. **The current job is re-running
> those four items and nothing else** — the steps are
> in `BUILD_LOG.md`'s 2026-08-24 entry. The sections that follow describe round 1 and are kept for
> the parts that still stand: the install note, the accepted non-defects, and what happens after β.

### 1. The β pass — this is the whole job

`CHECKPOINT-BETA.md` in the repo root. Work it top to bottom and write PASS / FAIL / N/A against each
item, recording **what you saw** rather than what you expected.

**Install note:** the release build is signed with a different identity from the debug one, so
Android will refuse to install it over the top. **Uninstall QuantumOS first.** That also clears every
persisted setting, which is deliberate — it verifies first-run behaviour, which nothing else does.

**Anything ambiguous is a FAIL.** Two rounds running, a generous reading in a report turned out to be
hiding a real defect.

The two genuinely new things to exercise:
* **The field terminal** — COMMS → TERMINAL → `[ SERVE TERMINAL ]`, scan the QR from a phone on the
  same Wi-Fi, talk both ways in the browser. Then stop it and confirm the page dies, and restart it
  and confirm the pairing code changed.
* **Addressing** — `python tools/fieldnet_peer.py --to <your callsign>` should arrive; a line
  addressed to a third callsign should not appear.

### 2. If the pass is clean

β is stamped: tag the commit and archive `CHECKPOINT-BETA.md` with the results filled in. That closes
Tree 1.5's milestone list, which has been open since M0.

### 3. If it is not

The failures are the only work that happens. Scope stays frozen until β is re-cut.

### 4. Deliberately NOT in β (accepted, not defects)

Listed in full at the bottom of `CHECKPOINT-BETA.md` so they are not re-reported: the 31 undrawn
glyphs, no alert feed for Macao or mainland China, Japan's feed being BEST_EFFORT, the terminal being
plain HTTP on the local network, addressing routing rather than concealing, QR burst being one-way,
and the terminal serving over the existing network rather than a hotspot.

### 5. After β — not before

* **The hotspot path for the field terminal**, so it works with no shared network at all.
* **The 31 undrawn glyphs** — an art session of its own.
* **A peripheral-mode laptop peer**, to exercise QuantumOS's central role — the half neither the
  iPhone nor `bleak` can test.
* **`QuarkMaterialise`'s private `ease`/`span` duplicate `CrtPowerOn`'s** — held back twice now while
  something was unproven; β is the moment that stops being a reason.

### 6. Standing notes

* **Local Gradle works** — `JAVA_HOME=C:\Program Files\AdoptOpenJDK\jdk-17.0.0.20-hotspot`.
* **The `classes.jar` lock has two causes.** `gradlew --stop` **and delete the stale jar**.
* **XML comments cannot contain `--`.**
* **Ship the APK after any significant change**, without waiting to be asked.
* **Audit before building.** Four times now the count has changed the plan.
* **An enabler landing is not the feature landing.**
* **Put the behaviour in the vocabulary, not the call sites.**
* **Do not accept a generous reading of an ambiguous report.** Twice running: "maybe that's what you
  meant" hid a modal that could not draw, and "I think that's intended" hid a tool with no reply path.
* **A readout that cannot distinguish its own states is the bug**, even when it is the readout that
  was built to fix exactly that. `RADIO REPORT` did it to itself.
* **One sample per region is the weakest possible test of a boundary.**
* **Test by DECODING, not by inspecting**, wherever the output is machine-read.
* **The house style loses to the requirement when they conflict, and the loss gets written down.**
* **A milestone goes last.** Stamping β and then adding features to it is not a milestone.
* **Nothing is committed.** The Director commits personally.
