# BUILD_LOG.md — QuantumOS code state

The code-side companion to the Build Bible. The Bible tracks *design decisions*; this tracks
*code state*, so each Claude Code session resumes exactly where the last stopped. Update the top
block at the end of every session.

> **Before writing code, run the pre-work pass in [`SESSION-PLAYBOOK.md`](SESSION-PLAYBOOK.md)** —
> the fixed orient → recon → plan → verify → close ramp distilled from M1–M4. Start there, then read
> `RESUME HERE` below.

---

## Repair branch: nothing recorded or written gets lost (26 December 2026)

From a full reading of the code at `9f5b3c0`. This branch holds the first repairs: AUDIO, FILES,
QUARK's crisis check and the satellite dates. **Not tried on a phone yet.**

**AUDIO**
- The recorder no longer belongs to the screen. Leaving AUDIO, locking the unit or opening another
  app doesn't end or silence it. A microphone service holds it, and its notification has STOP.
- Recordings are `.aac` now, which stay playable when a crash or a flat battery cuts them off. They
  are 48 kHz instead of 8 kHz, and named by date and time.
- SAVED is shown only once the file is there. A full disk, a taken microphone and a recorder fault
  each say so on the RECORDER screen.
- COPY TO PHONE puts copies in the phone's `Recordings/QuantumOS`, which survives uninstalling.
- A file that can't be played says so. It used to be listed as 00:04.
- Tap a recording in the RECORDER list to erase it. It asks first.

**FILES**
- A photo or any other file that isn't text no longer opens as text, so SAVE can't destroy it.
  Shift-JIS files open and are saved as Shift-JIS. A character it lacks brings up a question.
- A save replaces the old version only once the new one is written. On DEVICE the old version waits
  in `ARCHIVE/RESCUED` until the new one has been read back.
- A refused save keeps the editor open and says why. Leaving with unsaved edits asks first, and a
  copy goes to `ARCHIVE/RESCUED` when Android puts the app in the background.
- A note typed in ALLOCATE FILE is kept until its file exists, and leaving FILES asks about it.
- `rm` and `edit` take whole names, spaces included, and ask before they erase or replace. Long press to delete works.
- Folders are read off the screen's thread, with one question instead of five for each file.

**QUARK and satellites**
- Words that say someone is in danger never reach the on-device model. The banked reply and the help
  line answer them, in QUARK's screen and in FILES' chat, and Japanese, Chinese and curly
  apostrophes are understood.
- Satellite passes were worked out 364 or 365 days off. The date is right now, and tested against two
  published ones.

**GitHub's build:** its setup step asked for an Android package that Google has removed, so every build
since then stops there. This branch asks for the right one. QUARK's engine was set to "the latest
version", which can no longer be packaged by our build tool, so it's fixed to 0.13.1, the tested one.

**BEACON, the Home button and QUARK's voice (27 December 2026)**
- BEACON reads ACTIVE only while Android reports the torch lit. Otherwise it says TORCH TAKEN BY CAMERA,
  NO FLASH or FAULT, on HOME, in VITALITY, on STATUS and on QUARK's rail. One owner (`Beacon.kt` for the
  rules, `BeaconTorch.kt` for the hardware) lives as long as the app, so closing a screen no longer puts
  the lamp out. When the camera lets go it lights again by itself. When somebody switches the torch off
  in Android's own panel, it stays off. QUARK speaks once the lamp has answered. Stealth drops when the
  lamp is lit, not when it's asked for.
- The Home button shows HOME from everywhere. Why it's done this way: `LauncherActivity` is `singleTask`,
  because in the default mode Android only brings its task forward with the tool still on top. That mode
  also closes everything above it in the same task, which would end playback and the radio, so every tool
  now has a task of its own (`taskAffinity`, all in the app's manifest).
  - *Home* puts the tool behind HOME, open. Its tile brings it back as it was, a file picker or a
    permission dialog on top included, because tools keep the default launch mode.
  - *Back* and the HOME line in a tool still close it and land on HOME, the task below it.
  - *Recents* lists open tools by name and drops them once closed. Swiping one away closes it. A recording
    goes on, because `RecorderService` holds it, not AUDIO's screen.
  - *Results* come back to the tool that asked, because the picker sits in that tool's task.
  - *QUARK* has her own task too: STOW returns to whatever was in front, another app included. Calling her
    again closes a picker that she still had open.
  - MAPS and SIGNAL stop measuring when they're off the screen, now that Home leaves them open.
- A voice import is unpacked beside the old voice, checked file by file, and switched by renaming. A voice
  or brain start that took the whole app down is not repeated: VOICE HELD or BRAIN HELD, with RETRY. If
  QUARK-H2 can't start for another reason, the placeholder speaks, and ENGINE says why.
- Also: her voice no longer stops after 200 lines. Plain orders such as "beacon off" work with the model
  loaded, and "off" means off. A question survives turning the phone. STATUS shows the real state of her
  model and voice. APPS notices installed and removed apps. LOCK says SCREEN COVERED, PHONE NOT LOCKED,
  and boot no longer claims a biometric check.
- **For the Director:** LOCK's words, its QUARK line and the BIOMETRICS boot line were changed because they
  weren't true. The new words are plain status, not library canon.

**Try first on the unit:** BEACON on, open CAM (the lamp goes dark), press HOME: the lamp lights
again by itself, and LOG says that the camera had it. Then play RADIO, press HOME: HOME shows and the radio plays on. For recordings: record, lock the screen, talk for a minute, unlock, STOP, play it. Then
record, press HOME, come back. Then COPY TO PHONE and look in the phone's own Recordings folder.

---

## Repair branch: warnings that are current, and for the right place (27 December 2026)

RADIO's WX band, Japan. **Not tried on a phone yet.**

- **The feed.** JMA moved its warnings on 28 May 2026, and the old address went on answering with that
  day's list. The unit reads `bosai/warning/data/r8/{office}.json` now, a list with the last bulletin
  of each kind, and knows the 2026 levels (level 4, the danger warning, is new). A code it doesn't know
  is shown as `WARNING CODE nn`. A feed it can't read says so and is never "no warnings".
- **Age.** Every area shows when it was last reported. After 48 hours that line turns to the warn colour
  and says STALE. JMA reports changes, not by the clock, so a long calm can bring this up on a live feed.
- **Place.** The hand-drawn boxes are gone. `JmaTowns.kt` has JMA's own box for each of its 1,805 towns,
  so the right area is always among the answers. Near a border the unit says so and reads every area
  in question. JMA AREA in the WX band sets one by hand; it never hides the area the position is in.
- **Here or elsewhere.** Warnings that cover the position come first, others under ELSEWHERE with their
  district. An Izu Islands advisory no longer reads like one for Shinjuku.
- **Not covered:** river floods, which JMA files by river in a feed of its own. The panel says so.
- Turning the phone keeps the weather and the station directory on the screen. Temperatures are rounded,
  the wind's point is right at every bearing, and a long station search says how many it shows.

To renew the town table: `https://www.jma.go.jp/bosai/common/const/class20relm.json` and `area.json`.

---

## Repair branch: photos kept, messages kept, updates without a wipe (27 December 2026)

**Not tried on a phone yet.**

**CAM**
- The camera's own photo is always kept. Film versions, double exposures and FIX EMULSION are new
  photos, shown in the gallery only once they're written completely and compared.
- No blur, unless DEFOCUS FX is chosen. It starts OFF and is labelled as an effect. A tap focuses the
  real lens.
- No invented position. With POSITION STAMP on (it starts OFF) and MAPS' location access, a fix under two
  minutes old is printed with its accuracy. Otherwise there's no line. Old spool entries lose the invented one.
- A failed photo or a camera that can't start says so, with no shutter sound and no frame number.
- Film, settings and a waiting first exposure survive turning the phone and leaving CAM.

**COMMS and SIGNAL**
- What is on the screen is where a message goes, with a TO line beside the box.
- A message says SENDING, then SENT TO N UNITS or NOT SENT with a reason. SEND AGAIN reaches only the
  units that lack it. Units with the older version still understand it.
- Messages are kept on the phone, outside Android's cloud backup. CLEAR LOG asks first.
- A message is at most 8,000 characters. While the net is open the screen stays on, because the net
  closes when it goes dark.
- SIGNAL decodes with the exact decoder, offline. The model's guess comes only on a press, labelled as a
  guess.

**FILES and QUARK**
- DECRYPT AI and the terminal's `quark` check for words of distress first, show the help lines and send
  nothing to the model. `beacon` and `stealth` in the terminal are the unit's own now, not a pretence.
- A file or a received payload gets a conversation of its own, so it can't colour what QUARK says later.

**Updates:** GitHub's debug and release apps now carry the same key, so each installs over the other, as
long as the three key secrets are set. Without them the run shows a warning. An app from before this
change may have another key. Android then refuses the first install: keep the old app until its
recordings are copied out, because uninstalling erases them.

---

## ▶ RESUME HERE
**Current milestone:** **CHECKPOINT β IS CUT.** FIELD NET was proven on hardware — the last unproven
subsystem — and the four remaining items were built and closed.

`test` + `assembleDebug` + `assembleRelease` green; **302 unit tests, 0 failures** (277 → 302:
+8 addressing, +17 `WebTerminalTest`). Signed release verified: `CN=QuantumOS Field Unit`,
SHA-256 `b0b88952…`. Nothing committed.

**The job now is `CHECKPOINT-BETA.md`** — the verification pass. Scope is frozen.

> ### Two generous readings in a good report, both wrong
> **"Not able to reply from laptop — I think that's intended."** Not intended: the peer script only
> transmitted via `--send` at launch, so plain runs looked receive-only. It prompts now, input on a
> thread executor so incoming traffic still prints mid-sentence.
> **`RADIO REPORT` said "service down" after a SUCCESSFUL session.** The defect was that the report
> **never said whether the net was open** — "stowed, so no service" and "open, registration failed"
> read identically. That is the failure the report was built to fix, reproduced inside the fix. It
> leads with the net status now.
> Chasing it found a real race: `open()` set "REGISTERING SERVICE" AFTER `startServer`, and
> `onServiceAdded` lands on a binder thread — so a fast registration could publish ON_NET and be
> overwritten back, leaving the strip a step behind while the radio advertised fine.
>
> ### QOS2 — addressing
> Body is `<from>|<to>|<text>`, `*` for the net. **QOS1 still accepted, read as broadcast** — correct,
> not courteous: a protocol with no addressing sent everything to everyone. The protocol TAG decides
> how the body splits, never its shape.
> **The warning got MORE careful, not less.** Addressing is routing, not confidentiality — BLE
> notifies every subscriber regardless. Now: `ADDRESSED, NOT PRIVATE — USE CIPHER.`
>
> ### The field terminal
> Hand-rolled HTTP; no library, because the whole surface is one page and two endpoints and every
> dangerous line is in `:core` under 17 tests. **A GATT service is reachable within metres; an HTTP
> server is reachable by the whole subnet** — hence a pairing code checked *before* the path (so 403
> and 404 are indistinguishable to a prober), regenerated every start, compared in constant time, and
> **no filesystem at all** — absent, not filtered.
> **QR burst now hands out the terminal's URL**: point a stock camera at the unit, land in a two-way
> conversation with nothing installed. The browser gets **its own channel, not a bridge** — relaying
> would rebroadcast a stranger's words under this unit's callsign.
> Serves over the EXISTING network; the hotspot path is a separate feature, flagged not faked.
>
> ### β sequencing
> The Director approved all four items including β, and β had to go **last**. Stamping a milestone and
> then adding three features to it is not a milestone.

## Round 17 (previous) — the sound pass
**Current milestone:** **the sound pass** — the OS gains its voice.

`test` + `assembleDebug` green; **277 unit tests, 0 failures** (unchanged; this pass is wiring and
audio synthesis, neither unit-testable off-device). Nothing committed.

**FIELD NET is still the one subsystem never confirmed working on hardware.**

> ### The audit, which changed the plan
> Cue call sites before: `:app` **9**, `:quark-avatar` **2**, **and zero in every other module** —
> COMMS, FILES, AUDIO, CAM, MAPS, RADIO, SIGNAL, CONFIG, NAV, and the shared controls.
> `SoundEngine` was moved to `:app-shell` in **Phase 19** specifically so docked modules could reach
> it, and its class comment ends "Every docked module gains sound". **Nothing ever called it.** The
> move made sound possible and that got mistaken for making it happen. Two engines were also running
> (`:app` and `QuarkProjection`), with two independent ideas of stealth.
>
> ### The fix is a seam, not a sprinkle
> `SoundRuntime` (`:app-shell`) holds the one engine, reads stealth from live state, gates on a
> persisted preference. **The cue then went into `QuantumButton` and `QuantumToggle`**, so the OS
> gained its click everywhere at once: **11 controls in :app, 16 in COMMS, 14 in FILES, 9 in OPTICS,
> 5 in SIGNAL, 4 in AUDIO, 4 in RADIO — with zero call sites added in any of them.** `cue` is a
> parameter, so silence is what gets declared.
>
> ### Where the palette earns itself
> A cue can carry DIRECTION, and three places use it: the toggle (granted going ON, clunk going OFF),
> the **cipher** (granted/denied on the result — the literal access decision the pair was specified
> for), and a **failed field-net transmit** (buzz, otherwise the quietest failure in the OS).
> Incoming traffic gets QUARK's **scan chirp**, not the select clunk: one is the unit reporting, the
> other is the Operator acting.
> FILES: 22 call sites route through one `triggerQuarkFeedback`, so the mapping went there. SCAN is
> left silent — it fires repeatedly during a stepped decrypt and would stutter.
>
> ### The mute question
> **Not folded into Stealth.** Stealth mutes, but it also dims the display and changes QUARK — it is
> a posture, not a volume control. CONFIG gains `SOUND CUES: ENABLED / SILENT`, defaulting on, with a
> line saying it is separate from Stealth, because both mute and either could be mistaken for the other.
>
> ### Director's calls
> **Density: every control** (confirmed, not assumed). **Boot sweep stays cold-boot only** — docking
> is a navigation, not a power-up.
> Still deliberately silent: APPS grid cells, COMMS channel tabs, the LOG filter row, QUARK's command
> rail. One line each if the device says the OS feels uneven.

## Round 16 (previous) — QR burst + gentle power-on
**Current milestone:** **QR burst** — the transport that reaches a device with nothing installed —
and a **gentle cold-boot power-on**, both at the Director's request.

`test` + `assembleDebug` green; **277 unit tests, 0 failures** (264 → 277: +7 `QrBurstTest`,
+6 `CrtPowerOnTest`). Nothing committed — the Director commits personally.

**FIELD NET is still the one subsystem never confirmed working on hardware.**

> ### The cold-boot power-on
> Was alpha `1.0, 0.7, 0.4, 0.15, 0` at 45ms apiece — full-strength phosphor in five visible jumps.
> Now a smoothstepped asymmetric curve (fast strike, long decay, peak 0.55) in `:core/CrtPowerOn.kt`.
> **Not a violation of "stepped, not interpolated":** `QuarkMaterialise` already carries the
> precedent — the rule governs STATE changes, and a tube reaching brightness is hardware waking up.
> **Timed to the boot pace**, since `CRT_POWER_ON` lasts exactly one step (600ms DELIBERATE / 100ms
> SNAPPY), and the curve reaches zero on its own — the old one ended by ASSIGNING zero when the state
> advanced, which could chop the wash off mid-brightness.
>
> ### QR burst
> `FieldLink`'s frames are already printable UTF-8, so a burst is the same frames on a screen. **One
> wire format** — a frame read off a screen can be typed into a BLE tool.
> **The code is black-on-white, and the house palette loses that argument on purpose.** Inverted QR
> is legal and reads fine in scanner apps; it does NOT read reliably on the stock iOS camera, which
> is precisely the audience. The CODE is standard, the SURFACE around it is house.
> **New dependency: `com.google.zxing:core`** — second in many rounds. A QR encoder is ~800 lines of
> Reed-Solomon and mask selection **where a subtle bug yields a code that looks perfect and does not
> scan**. Pure Java, so `:core` keeps its Android-free testability.
> **Tests DECODE rather than inspect.** That caught the likeliest real bug: ZXing defaults to
> ISO-8859-1, so CJK encoded with the defaults gives a scannable code full of rubbish.
> **One way, and not addressing** — it addresses physically by pointing a screen at someone. The BLE
> net still broadcasts to every linked unit.
>
> ### Next: the sound pass
> Director's stated order was FIELD NET → QR burst → sound. The palette is fully specified and
> `SoundEngine` synthesises; **most surfaces never call it.** Largest remaining gap between the design
> canon and the build.

## Round 15 (previous) — Fold 6 round 8 fixes
**Current milestone:** Fold 6 round 8 fixes. Two results came back as cleared or nearly cleared and
both were defects.

`test` + `assembleDebug` green; **264 unit tests, 0 failures** (261 → 264). Nothing committed.

> ### The close dialog could not draw
> `ChannelsScreen` runs inside `CommsScreen`'s `Column(fillMaxSize())`, so its children are COLUMN
> ROWS. The confirmation dialog is `fillMaxSize()` and was a sibling of the pane content, which
> already takes the whole height — it composed, measured to zero, drew nothing. Wrapped in a Box now.
> **A modal not inside an overlay container is not a modal, it is another row.**
> The Director offered "if that's what you meant, test cleared". It was not, and taking that offer
> would have shipped it.
>
> ### Tokyo resolved to CHIBA, and the test passed by 700 metres
> Chiba's box reached west to 139.7 and was tested before Tokyo's, so **Tokyo Station, Shinjuku,
> Shibuya, Ginza, Asakusa and Haneda all resolved to CHIBA.** The capitals sweep missed it because
> its one Tokyo coordinate (35.6895/139.6917) sits **0.008 degrees — about 700 m — west of the
> boundary**: the single point representing the largest city in the country was the one that passed.
> **A capital sits near the middle of its prefecture by construction**, so a capitals-only sweep
> probes interiors and never edges. `JmaAreasTest` now pins ten points across Tokyo, the six
> neighbours it must not swallow, and seven border-adjacent second cities — 66 points, which
> immediately surfaced two more real errors (Kawaguchi taken by Tokyo, Kitakyushu taken by Yamaguchi
> **across the Kanmon Strait**). Kanto reordered so Tokyo is tested first.
>
> ### Answers
> **QR burst does not solve addressing** — it sidesteps it by making the addressing physical. The BLE
> net is unchanged; a per-callsign channel there is still a view of a broadcast. Independent work.
> **50/50 pane split CONFIRMED** on the crease. **Undrawn glyphs deferred** to a future art session.

## Round 14 (previous) — pre-retest build-out
**Current milestone:** pre-retest build-out — OPTICS shutter QOL, COMMS peer channels + deletion, a
laptop BLE peer script, and STATUS/LOG depth. Plus a transport analysis the Director asked for.

`test` + `assembleDebug` green; **261 unit tests, 0 failures** (250 → 261: +11 `LogRegisterTest`).
Nothing committed — the Director commits personally.

> ### The transport question, reframed — DECISION PENDING
> *"Communicate with other devices without the others installing anything."* That is a different
> requirement from the one FIELD NET was built to, and against it **BLE GATT fails**: a raw GATT
> service needs a scanner app on the far end. **Web Bluetooth does not exist on iOS at all.** What
> reaches anyone with nothing installed is a **browser** or a **camera**.
> Three transports for three jobs: **BLE** (unit-to-unit, keep it), **QR burst** (unit-to-anyone,
> one-way, no infrastructure — and `FieldLink`'s frames are already printable text, so the protocol
> work is done), **local web terminal** (bidirectional, hotspot + served page, largest build, and it
> introduces a pairing-code security question BLE never had). Recommendation: QR burst first.
> Full analysis in `art/quark-avatar/PRODUCTION_LOG.md` Phase 37.
>
> ### OPTICS — shutter hidden over full-screen panels
> The Shell draws the shutter above its content, so the collar floated over anything the module
> opened. Hidden for the calibration panel (reported) and the chemical develop console (same defect,
> and pressing it mid-develop would be actively wrong — flagged, then approved).
>
> ### COMMS — peer channels and deletion
> A transmission lands in FIELD-NET (net-wide log, in order) AND a per-callsign channel; neither
> substitutes for the other. **Channels are created by traffic, never by presence.**
> **A peer channel is not a private line** — BLE notifies every subscriber and the frame has no
> addressing, so every peer channel says so in `--warn`. Real addressing is a protocol bump.
> Deletion refuses FIELD-NET (the only channel that can always send), guarded in the ViewModel rather
> than only the UI, and the confirm names the transmission count rather than asking "are you sure".
>
> ### `tools/fieldnet_peer.py`
> A `bleak` central using the laptop's OWN Bluetooth — what nRF Connect for Desktop does not do. Its
> chunker was verified against the Kotlin spec, not assumed: pinned frame matches byte-for-byte, CJK
> respects the 20-byte floor with no split codepoints, shuffled+duplicated round trip reassembles.
>
> ### STATUS and LOG
> STATUS gains STORAGE (asked for in the M2 brief, never built) and QUARK's brain/voice state.
> **LOG was throwing away structure that had been there since M2:** the engine stamps every line and
> the screen stripped it with `substringAfter("] ")`, discarding the timestamp AND the subsystem tag.
> `:core/LogRegister.kt` parses what is already emitted rather than changing forty call sites, adds a
> filter built from tags actually present, and **invents no severity** — keyword-matching "FAIL" into
> an error level would be a confident readout on data that does not support it.

## Round 13 (previous) — Fold 6 round 7 fixes
**Current milestone:** **Fold 6 round 7 fixes.** The Director sideloaded three rounds at once; all
cleared except FIELD NET and the Japan alert feed. Both short reports turned out to be several
separate faults each.

`test` + `assembleDebug` green; **250 unit tests, 0 failures** (246 → 250). Not re-tested on hardware.
Nothing committed — the Director commits personally.

> ### My tooling advice was wrong, and it cost the test
> **nRF Connect for Desktop does not scan with a laptop's built-in Bluetooth** — it drives an
> external nRF52 dongle over USB. The laptop half of the FIELD NET test could never have worked. Use
> **Bluetooth LE Explorer** (Microsoft Store) or a `bleak` script on Windows; **the iPhone is the
> better peer** and should be primary. Pointing nRF on the Fold at itself also cannot work — we
> filter scans to our service UUID, and it is the same radio.
>
> ### Three real radio bugs, none of which threw
> **1. `onCharacteristicReadRequest` was never overridden.** A GATT server must call `sendResponse`
> itself; `characteristic.value` is the CLIENT's cache. The callsign characteristic **could never
> once have been read** — step 3 of our own test procedure, dead on arrival.
> **2. No GATT operation queue.** BLE allows one outstanding op per connection;
> `chunks.forEach { write(it) }` dropped everything after the first. Single-chunk messages would have
> looked fine; **the CJK test — the one flagged as most likely to break — is exactly multi-chunk.**
> Operations are queued and drained on completion callbacks now.
> **3. Advertising started before `onServiceAdded`.** A fast peer could find an empty service list.
> Advertising waits for registration, and the status no longer claims ON_NET before the advertiser
> accepts.
>
> ### The panel now distinguishes its own failure modes
> `[ RADIO REPORT ]` — radio on / cleared / can advertise / service up / listening / linked / MTU /
> queue depth. `[ SELF TEST ]` — pushes a real chunked transmission through the real protocol with no
> radio, at the smallest MTU so the multi-chunk path is what is exercised. Separates "protocol
> broken" from "no peer".
>
> ### Japan: the override could not do its job
> `refreshWx()` returned early on a missing GPS fix **before reading the override**, so forcing a
> region did nothing. It now reads the override first and falls back to the region's reference
> position, while still preferring a real fix — so forcing JAPAN while in Japan reads the actual
> prefecture, not Tokyo.
>
> ### And WX collapsed three states into one
> `WxState` exists to keep "no warnings in force" apart from "we cannot see". Making BEST_EFFORT
> fetchable created a THIRD case — fetched, read, genuinely empty — and the rendering was still keyed
> on OFFICIAL, so it printed the source note: a label with no verdict in it. Fetched-and-empty,
> never-fetched and unreadable all looked identical. **The exact collapse the type was designed to
> prevent, reintroduced by widening the fetch without widening the vocabulary.**
> Four outcomes, four lines now, plus `alertsChecked` / `alertsCheckedButUnofficial` /
> `alertsUnreadable` in core, with tests pinning all three apart.

## Round 12 (previous) — settings home, APPS icons, COMMS cut, Japan alerts
**Current milestone:** four backlog items cleared before a sideload — the **settings home**, the
**APPS-grid coverage**, the **COMMS fiction cut**, and the **Japan alert feed with a region override**.

`test` + `assembleDebug` green; **246 unit tests, 0 failures** (219 → 246: +12 `JmaAreasTest`,
+15 `AppGlyphsTest`). Nothing committed — the Director commits personally.

**THREE rounds are now stacked unverified on hardware:** two-pane reflow, FIELD NET, and this one.
One sideload should cover all three; the checklist is in
`art/quark-avatar/PRODUCTION_LOG.md` → RESUME HERE.

> ### COMMS — the seeded channels are gone (Director's call)
> COMMAND, CIPHER-DEC, BEACON-NET and TELEM-FEED carried canned traffic, and `[ SIGNAL CHECK ]`
> fabricated more on demand. Once FIELD NET carried real transmissions they were indistinguishable
> from it in one list. Offered label-vs-cut; the Director cut.
> **Grepping for readers before deleting found dead fiction too:** `SatelliteLink` / `satellites`
> (QSAT-ALPHA/BETA/GAMMA) and `activeBeacons` / `triggerDistressBeacon` / `clearBeacons` were seeded,
> declared and read by NOTHING — round 8 replaced the satellites with real passes and left these.
> **The cut improved the two-pane split.** `channels | content` had nothing for the first pane, so it
> is now **roster | log**: net status, callsign and peers on one side, transmissions on the other.
>
> ### The settings home — one source of truth, not one place to tap
> CONFIG gains QUARK's voice, voice identity and brain fallback, plus the FIELD NET callsign and a WX
> alert-region override. **QUARK's panel was deliberately NOT removed** — it is where the Operator
> already is when they want to mute her. Both surfaces read and write the same `SettingsStore` keys,
> so they cannot disagree, which is the actual problem. The header copy changed because the old line
> ("THE ONLY SETTINGS SURFACE") had gone stale.
> **The kill switch is persisted.** It was process-only, and the HOME process never dies, so it
> behaved as if persisted until it did not. The callsign moved out of its own pref file into the
> shared store.
>
> ### APPS grid — rules doubled, two findings
> Regional apps this unit actually carries (WeChat, LINE, QQ, KakaoTalk, Alipay, Octopus) all fell
> through to a filtered real icon before. **Order is load-bearing:** TikTok's id
> (`com.zhiliaoapp.musically`) contains "music" and took the music note. And a reachability test
> found a real hole — Samsung's recorder is `voicenote`, which matched no rule, so a drawn mark was
> unreachable. **Correction to the old backlog line:** the remaining 31 are *undrawn glyphs*, an art
> job, not unmapped rules.
>
> ### Japan — the resolver, and thirteen invisible errors
> JMA keys warnings by prefecture area code, so this is a position-to-prefecture resolver, not a URL.
> Codes derive as JIS × 10000 (Hokkaido's districts and Kagoshima/Amami are the two real exceptions).
> **Fifty hand-written boxes had thirteen errors**, all the same shape: drawn into a neighbour tested
> later, so the neighbour's capital silently took the wrong warnings — Kyoto as Shiga, Nagoya as
> Gifu, Hiroshima as Shimane, Chiba as Ibaraki. Found by pinning all 46 capitals and resolving them
> **in a batch**; four runs were wasted fixing one per cycle first.
> Japan stays **BEST_EFFORT, never OFFICIAL**, so `alertsAreAuthoritative` is false. An unmapped
> position reports NONE rather than a default prefecture. An unknown code renders as `WARNING CODE nn`
> rather than being dropped.
>
> ### The region override
> The Japanese feed cannot be tested from Hong Kong — region comes from the GPS fix. CONFIG now has
> `ALERT REGION: AUTO / HONG KONG / JAPAN / MACAO / CHINA`; a forced region is marked FORCED in the
> source note and carries a `--warn` line on the row, so it can never read as detected.

## Round 11 (previous) — FIELD NET over BLE GATT
**Current milestone:** **FIELD NET** — real unit-to-unit transmissions over BLE GATT. The last item
from the Director's original COMMS list, and the first traffic in the OS that is not seeded.

`test` + `assembleDebug` green; **219 unit tests, 0 failures** (196 → 219: +23 `FieldLinkTest`).
Nothing committed — the Director commits personally.

**Not on hardware.** Neither this nor last round's two-pane reflow has had a Fold 6 pass. The debug
APK is built. FIELD NET's radio layer has no unit tests and cannot have any.

> ### The transport, decided before building
> **BLE GATT**, after confirming nothing better is universal: Wi-Fi Aware and Nearby Connections are
> Android-only, AWDL and Multipeer Apple-only, Wi-Fi Direct excludes iOS. The one real rival is a
> local-only hotspot carrying TCP + mDNS — far faster, and it loses on identity rather than
> capability, because it makes the Operator join an SSID by hand. Recorded in `FieldLink.kt` as the
> transport to reach for if unit-to-unit FILE transfer is ever wanted.
>
> ### The wire format is text because of what we can test with
> There is no QuantumOS for iOS, so the only cross-platform peer available is a **generic BLE
> utility**. That is only usable if a human can read and type the payloads, so the frame is printable
> UTF-8: `QOS1:<msgId>:<idx>/<total>|<callsign>|<text>`. A whole transmission reads
> `QOS1:7:1/1|RECON-2|North ridge clear.` The service UUID spells QUANTUMOS in ASCII hex for the same
> reason — it has to be hand-typed into a scan filter.
>
> ### `:core/FieldLink.kt` — pure, 23 tests
> Chunking on UTF-8 **byte** boundaries that never split a codepoint (CJK is ordinary here, not
> exotic), per-peer reassembly, out-of-order and duplicate handling, expiry driven by an injected
> clock, and a bounded set of rejection reasons. Two real bugs came out of it, neither of which would
> have thrown: **`isLetterOrDigit()` is Unicode-aware**, so a CJK callsign passed normalisation and
> then failed validation (the two tests now share one predicate); and a **retried final chunk opened
> a phantom partial** that could never complete.
>
> ### `:comms/link/FieldNetRadio.kt` — both GATT roles
> Peripheral (advertise + host the service; peers write inbound and subscribe outbound) AND central
> (scan, connect, write into other units). Both, because two units are symmetric but a generic tool
> is always a central. Per-peer MTU, so one slow link does not slow the net.
>
> ### Honesty, where it now costs something
> A failed transmit is **not** appended to the log — it would render exactly like a delivered one.
> `[ SIGNAL CHECK ]` is not offered on FIELD NET, because it fires canned traffic into the one log
> that is real. `FieldNetStatus` has no "off, reasons unknown": NO_RADIO / RADIO_OFF / NO_CLEARANCE
> are three remedies, and LISTEN_ONLY is a real state (central-only chipsets, every emulator), not a
> failure. Peer signal is four discrete bars, not a percentage — same call as RADIO's meter.
>
> ### A pre-existing bug found on the way in
> `ChannelsScreen` never called `selectChannel`, and `sendMessage()` reads `state.selectedChannel` —
> so **every transmission landed on COMMAND** whatever channel was open. Invisible while every
> channel was seeded fiction; it would have been FIELD NET's first defect.
>
> ### Not a background service
> The net lives only while the FIELD NET channel is open. The launcher is the HOME app and never
> dies, so a background net would advertise the Operator's presence permanently.

## Round 10 (previous) — two-pane reflow + release keystore
**Current milestone:** **two-pane reflow** — QUARK, FILES and COMMS. The Director's chosen next
build, approved after Phase 32 and deferred until hinge awareness had passed on hardware on its own.
Plus a new **release keystore**, which clears the last thing standing in front of Checkpoint β.

`test` + `assembleDebug` + `assembleRelease` green locally; **196 unit tests, 0 failures**
(182 → 196: +14 `PaneReflowTest`). Nothing committed — the Director commits personally.

**Not yet on hardware.** Everything below is emulator/logic-verified only, and the standing rule
says that is not the judge. The debug APK is built and ready to sideload.

> ### The split of responsibility, which is the part that matters
> Two different questions, answered in two different places, because they need different information:
> * **"Should this surface be two panes at all?"** — about the SCREEN and the crease across it, and
>   it has to be answered before either branch is composed. That is `:core/PaneReflow.kt` —
>   `paneSplit(width, height, hinge)`, pure arithmetic, **14 unit tests**, no Compose. Every prior
>   adaptive decision in this repo lived inside the composable that needed it and so could only be
>   checked on a device; this one has real edge cases and getting it wrong puts a control in the fold.
> * **"Where exactly does the boundary go?"** — about the CONTAINER. `TwoPane` measures its own
>   origin in the window and corrects. Caught before it shipped: QUARK's content starts at the window
>   origin, FILES's starts inside the App Shell's padded content area, and feeding a window-coordinate
>   crease straight into the second puts the divider *beside* the fold — the exact failure the whole
>   feature exists to prevent, arriving by the back door. `PaneSplit.onCrease` is what distinguishes
>   "put the divider at 380dp" from "put the divider in the middle", and it is asserted, not assumed.
>
> ### The one rule the logic encodes
> **When there is a separating hinge, the split IS the hinge** — never a fraction that happens to be
> near it. A 50/50 split of the inner display lands within a few dp of the crease and looks right in
> a screenshot, but the gutter is the physical gap. And the corollary, which is where the interesting
> test is: **if the crease is too close to one edge for both panes to be usable, the answer is SINGLE,
> not "split somewhere else"**. Splitting off-crease to rescue a two-pane layout would be the one
> thing this is here to stop; single-pane surfaces already have `avoidHinge` for that case.
>
> ### QUARK — the 300dp spacer is gone on a wide screen
> She takes one pane at full size, the conversation and rail take the other. `PRESENCE_HEADROOM` was
> only ever buying clearance over her face by pushing the conversation down the screen; beside her
> there is nothing to clear, so it is not emitted — and neither is the scrim, which was a fix for an
> overlap that no longer exists. `avoidHinge` is also dropped in two panes: the pane boundary is
> already ON the crease, so hinge avoidance would be a second opinion about the same fold, and a
> wrong one — it would slide her out of the pane she was just given.
> **HOLSTER still collapses to one pane**, deliberately: holstered there is no conversation to give a
> pane to, and answering "let me look at her" with half a screen answers a different question.
>
> ### FILES — explorer | document
> Already written as `if (selected != null) document else explorer`, i.e. list-then-detail spelled
> out. Both branches were lifted **verbatim** into `SectorPane` and `DocumentPane` and the compact
> path calls them in the same order — a reflow should move tested content, not re-author it.
>
> ### COMMS — channels | thread
> Same shape. Two things went with the split: the `◄ CHANNELS` back control is **hidden** in two panes
> (it returns to a list that is already on screen — a control that appears to do nothing is the
> failure mode this project keeps writing down), and the open channel now gets a **selection wash** in
> the list, because in two panes the list stays visible and has to show which row is being read.
> `openChannel` also moved from `remember` to `rememberSaveable`: folding is a configuration change,
> and this feature is the reason folding mid-task is now a thing, so losing the open channel on the
> fold would be a regression introduced BY the feature.
>
> ### Release signing — Checkpoint β is unblocked
> New 4096-bit RSA keystore, `app/release.keystore`, alias `quantumos`, valid 30 years, both
> passwords `quantumos-field-unit`, written to `keystore.properties`. **Both files are gitignored and
> exist only on this machine** — if it is lost, so is the signing identity. Proven end to end rather
> than assumed: `assembleRelease` is green and `apksigner verify --print-certs` reports
> `CN=QuantumOS Field Unit` (SHA-256 `b0b88952…`). The Director confirmed a new identity is fine
> since every sideload test is a fresh install anyway.
>
> ### A build-lock finding that contradicts the standing note
> The `FileSystemException … classes.jar` came back, and this time **the Gradle daemon itself was the
> holder** — a single `java.exe`, no separate `KotlinCompileDaemon` (`in-process` strategy is set, so
> there was none to blame). Proven rather than guessed: `--stop`, then delete the jar, which
> succeeded. Phase 31's note that `--stop` does not kill the *Kotlin* daemon is still true; it is just
> not the only cause. **`gradlew --stop` + delete the stale jar clears both.**

## Round 9 (previous) — core modules made real
**Current milestone:** core modules made real — **CONFIRMED ON THE FOLD 6, whole set.** Round 9
completed the features (live directory + pinning, WX band, real satellite passes) and the Director
sideloaded and tested everything: streaming through the portal chain, directory + pinning, WX, the
cipher workspace, satellite passes, FILES on real storage, QUARK's resources screen, CAM's ∞ tiles on
BOTH scales, and QUARK plus the dialogs half-folded on the hinge. All working and reading right.

`test` + `assembleDebug` green; **182 unit tests, 0 failures** (157 → 182: +14 orbital, +11 weather).
Nothing committed — the Director commits personally.

**No module in the OS now has invented content.** Next session's plan and the open items are in
`art/quark-avatar/PRODUCTION_LOG.md` → Phase 32 + RESUME HERE.

> ### COMMS — real satellite passes, replacing QSAT-ALPHA/BETA/GAMMA
> New `:core/Orbital.kt`: TLE parsing, **SGP4 (near-Earth)**, GMST, oblate-Earth topocentric look
> angles, and pass prediction. `:comms/satellite/SatelliteTracker.kt` handles acquisition and policy.
> * **Scope stated honestly in the code:** this is the near-Earth branch only (period < 225 min),
>   which covers the ISS and every NOAA/Meteor bird — the whole tracked set. Deep-space objects are
>   **refused** by `Sgp4.propagate` rather than answered wrongly. A geostationary TLE returns null.
> * **Tested by PHYSICS, not by trusting the arithmetic.** SGP4 fails silently when wrong: it returns
>   a plausible vector and a pass time twenty minutes out looks exactly like a correct one. So the
>   tests assert ISS altitude stays in 350–480 km across a full revolution, period 92–93.5 min, speed
>   7–8.2 km/s, the orbit closes within 600 km, position is continuous, and NOAA lands in its own
>   700–950 km band. A transcription error in any of the ~40 constants trips one of these.
> * **One test caught my own bad assertion**, not a code fault: I asserted range 300–3000 km
>   unconditionally and it failed at 11,502 km — which is correct geometry for a satellite on the far
>   side of the planet. Bound each case to its own physics: the visible-pass bound now applies only
>   above the horizon.
> * **The staleness refusal** (Director's call): past 7 days it shows `ELEMENTS n DAYS OLD` and
>   **refuses to predict**, because TLE error grows roughly linearly with age and a drifted pass time
>   still reads as a time to be somewhere. Same rule as QUARK's `MODEL: NOT IMPORTED`.
>
> ### RADIO — live directory, pinning, and the WX band
> * **Directory** (Radio Browser, key-free). The Director's "fall back to the bundled list if the
>   live one goes down" is implemented as a **property of the layout, not an error path**: the
>   bundled catalogue is always in the band lists and a search only ever ADDS to them, so an outage
>   costs a search box and never a working station.
> * **PIN** is the real answer to the bundled-list problem neither of us could solve by guessing at
>   URLs: the offline set fills itself with stations confirmed *playing on this device*.
> * **WX**: real forecast for the Operator's position (Open-Meteo, no key) — temperature, feels-like,
>   humidity, wind with a compass point, pressure, precipitation, WMO condition in the house register.
>   Uses **last-known** position rather than starting a fix; RADIO is not a navigation module and must
>   not hold the GPS awake. No fix → says so instead of showing weather for nowhere.
> * **The alert asymmetry is the design, not an afterthought.** Forecast is global; official alert
>   feeds are not. Hong Kong is `OFFICIAL` (HKO open data). Japan is `BEST_EFFORT` and **no stable
>   public feed is wired** — stated in the panel, not silently empty. Macao and mainland China are
>   `NONE`. `WxState.alertsAreAuthoritative` exists precisely so that **"no warnings in force" and
>   "we cannot see whether there are warnings" never render the same way** — the most dangerous
>   possible misreport for a weather warning. HKO entries with `actionCode == CANCEL` are dropped, so
>   a cancelled typhoon signal never shows as in force.
> * Region classification is coarse bounding boxes, and **ordering is load-bearing**: HK and Macao sit
>   inside the mainland box, so they are matched first or the one region with a real feed loses it.
>   Pinned by tests.
>
> ### Build note
> `radio/AndroidManifest.xml` broke the build with `MergeFailureException`: my comment edit contained
> a `--`, which is illegal inside an XML comment. Worth remembering — the error names the file but
> not the reason.

## Round 8 (previous)
**Milestone:** three defects from the sideload, all fixed. `test` + `assembleDebug` green; **157 unit tests, 0 failures**.

> **Confirmed working on device this round:** CAM's ∞ tiles, ifeng / CCTV-1 / NHK FM streaming,
> FILES folder + file creation, the QUARK weights migration (merged cleanly — no re-import needed),
> and the hinge/adaptive rendering on the unfolded display.
>
> ### RADIO — SomaFM was silent, and the likeliest cause was never the playlist
> The `.m3u` links parsed correctly. What almost certainly blocked them is what they RESOLVE TO:
> SomaFM's playlists point at `http://ice*.somafm.com/…` mounts, and Android blocks cleartext
> app-wide, so the stream was refused before it reached the network — **indistinguishable from a dead
> station** from the outside. Three changes, and the ordering between them matters:
> * **A `PORTAL` URL kind and an HTML resolver.** The Director's second list gives station PAGES
>   (`https://somafm.com/deepspaceone/`) — what you get by copying the address bar. The player now
>   walks **PORTAL → PLAYLIST → STREAM**, which removes the requirement that whoever supplies a
>   station already knows how to dig a stream URL out of a page. A link scrape, not an HTML parse —
>   pulling in a parser to find `href`s ending `.pls` would be a dependency for a regex's worth of work.
> * **Link ordering is the fix, not a detail.** `.pls` before `.m3u`, and **anything containing
>   `nossl` pushed LAST** — those are the deliberately-insecure variants, and preferring one would
>   reintroduce the exact cleartext failure being fixed. Pinned by a test.
> * **HTTPS-first with one fallback.** The resolved stream is upgraded to `https://` and tried first;
>   on error it retries the original once. Upgrading outright would trade one invisible failure for
>   another, since not every host serves TLS on the same path. `somafm.com` is added to the cleartext
>   allowlist as the safety net that makes the fallback possible at all.
> * RADIO NISEKO removed at the Director's request. `soma-specials` and `soma-metal` added.
>
> ### FILES — the DEVICE root could not be re-browsed or written to
> One root cause for both halves of the report. `SafBackend` kept a `dirCache` populated only by
> directories seen through an earlier `list()`, falling back to `DocumentFile.fromSingleUri`. **Both
> halves were wrong:** the cache is empty after a cold start, so the root listed but nothing under it
> could be reopened — exactly *"cannot reopen mount device to browse after the first run"*; and
> `fromSingleUri` can neither enumerate children nor create them, which is why folder creation only
> ever worked in the archive.
> * Rebuilt on the move SAF actually provides: pull the document id out of the child URI and rebuild
>   it **against the tree** with `buildDocumentUriUsingTree`. A tree-derived `DocumentFile` can
>   enumerate and create; a single-document one cannot. No cache, no cold-start hole, any depth.
> * **`[ REMOUNT ]` added.** Once a tree was granted the picker vanished, so FILES could never be
>   pointed at a different folder — the Operator was stuck with their first choice.
>
> ### QUARK — `[ MANAGE RESOURCES ]` appeared to do nothing
> Not a wiring fault; the panel was opening into no space. `PRESENCE_HEADROOM` is a flat **300dp**
> spacer that keeps QUARK's face clear, and the resources screen is genuinely tall, so the panel was
> squeezed into whatever was left. Headroom is **content-dependent** now: 300dp with the conversation
> up, **96dp** with the resources panel up. That spacer exists to keep the CONVERSATION off her face
> — while provisioning, the Operator is reading a form, not talking to her.

## Round 7 (previous)
**Milestone:** making the core modules real. Module-by-module audit done; **COMMS's cipher
terminal is now a genuine tool**. `test` + `assembleDebug` green; **138 unit tests, 0 failures**
(126 → 138: twelve new `FieldCipherTest` cases).

> ### The audit — what was actually fiction
> Checked all eight modules rather than assumed. **Already real, no work needed:** CAM (real CameraX
> capture + film processing + Room-persisted spool log; the "simulated" path fires only when the
> camera cannot bind), MAPS (real MapLibre + real GPS), AUDIO (real `MediaRecorder`/`MediaPlayer`,
> and the waveform is genuine `maxAmplitude`), SIGNAL (real `TelephonyManager`/`WifiManager`),
> CONFIG/STATUS/LOG, QUARK.
> **Fiction:** COMMS entirely (fake channels, a literal `simulateIncomingTransmission()`, invented
> `QSAT-*` satellites); RADIO entirely (fake presets, **no audio output at all**, "reception"
> computed from proximity to a made-up preset); FILES functional-but-sandboxed (real I/O, real
> terminal, rooted at app-private `filesDir/QUANTUM` on a prepopulated fictional corpus).
>
> **The constraint that shapes everything here: RADIO cannot be made a real FM receiver.** Android
> exposes no public FM tuner API and the Fold 6 has no tuner. "Make RADIO real" necessarily means
> changing *what it receives*, not repairing a tuner. Same for COMMS — there is no field network to
> talk to. Director's calls: RADIO → real internet streams **plus a real WX band**; COMMS → satellite
> passes + cipher tools + device-to-device messaging; FILES → real storage **alongside** the archive.
>
> ### New: `:core/FieldCipher.kt` — the OS's one cipher engine
> COMMS's cipher terminal was the module's only screen doing real work, and it was still a prop:
> **decode-only**, only for payloads carrying a `Cipher:`/`Morse:`/`Rot13:` tag, and the only things
> to decode were **three hardcoded INTERCEPT strings the app shipped with**. An Operator could not
> put their own text in and get anything out.
> * Both directions, five formats, on whatever is typed. **AES-256-GCM** with PBKDF2 (120k
>   iterations), per-message salt + IV packed into the payload so it is self-contained.
> * **GCM rather than CBC deliberately**: it is authenticated, so a wrong passphrase or an altered
>   payload fails *loudly* instead of quietly yielding garbage that looks like a decode. For a field
>   tool that is the whole point — an Operator must never read tampered plaintext as genuine.
> * **Auto-detect refuses to guess.** It will not try AES (which is base64 on the wire, so it would
>   "succeed" into binary noise), and it will not offer ROT13 (any text is valid ROT13, so guessing
>   it would mean auto-detect never fails). A printability guard rejects decodes that produce control
>   characters. Both behaviours are pinned by tests.
> * **It was the THIRD copy of these codecs** — `FieldDecoder` (SIGNAL) had a set, `CommsViewModel`
>   had another, and encode would have made a fourth. `FieldDecoder` now delegates and COMMS's
>   private copies are deleted; SIGNAL's 10 existing decoder tests still pass unchanged.
> * **12 new tests**, covering round-trips, wrong-passphrase failure, tamper detection, non-repeating
>   ciphertext, and the two auto-detect refusals.
>
> ### The cipher screen
> Real workspace: DECODE/ENCODE, format row, passphrase field shown only where it means something.
> **The screen's one hard rule is that BASE64 must never look like secrecy** — four of five formats
> are encodings or toys and exactly one protects anything, so the secure format is marked and the
> selected format states its own class (`ENCODING ONLY — READABLE BY ANYONE` vs `AUTHENTICATED
> ENCRYPTION`). A field tool that lets an Operator believe a base64 payload is safe to transmit is
> worse than one offering no cipher at all. On AUTO the result names the format that matched.
>
> ### FILES now reaches real storage
> New `files/storage/StorageBackend.kt` — one interface, two roots. **ARCHIVE** is the original
> app-private corpus, behaviour unchanged; **DEVICE** is real storage through the Storage Access
> Framework. FILES still OPENS on ARCHIVE, so first launch is exactly as before and **no permission
> is demanded before the module is useful** — mounting DEVICE is an explicit act.
> * **Why an interface rather than just repointing the root:** shared storage on Android 11+ is not
>   reachable as a `java.io.File` path at all. SAF is a different API surface — document URIs, not
>   paths; a tree grant, not a filesystem root. The two roots genuinely need two implementations, and
>   everything above the interface (explorer, terminal, editor, QUARK decrypt hand-off) is written
>   once and works on both. `FileItem.path` is now the backend's opaque id — a relative path for
>   ARCHIVE, a document URI for DEVICE — and nothing above the layer parses it.
> * **`takePersistableUriPermission` is the load-bearing call.** Without it the grant lasts for the
>   process only and FILES would forget the Operator's storage every cold start.
> * **A pre-existing bug fixed on the way:** `cd <name>` resolved its argument against the ROOT every
>   time, so it only ever worked from the top level. It resolves against the current directory now,
>   via `backend.childId(...)` — which is also the only way `cd` can work on DEVICE, since document
>   URIs cannot be built by joining strings.
> * **Honest about what real storage does that a curated sandbox never did:** a read-only tree grant
>   is reported and the write controls disable rather than failing silently; a file that is not text
>   says so instead of rendering as mojibake; `size`/`lastModified` are shown as the provider gives
>   them (some return 0) rather than invented.
> * `androidx.documentfile:documentfile:1.0.1` added to `:files` — tiny, long-stable. The alternative
>   is hand-rolled `DocumentsContract` cursor queries, i.e. the same work with more room to get
>   tree-vs-document URI resolution subtly wrong.
> * The header breadcrumb was hardcoded `/QUANTUM$path`; it asks the backend now, because that prefix
>   would be an outright lie on the DEVICE root.
>
> ### RADIO now produces audio — the module's first sound of any kind
> New `:core/RadioCatalog.kt` (station model, URL classification, playlist parsing — pure, 15 tests)
> and `:radio/stream/StreamPlayer.kt` (the receiver). The Director supplied ten stations; **three had
> problems that would have shown up as a dead dial**, and finding them was most of the work:
> * **`.m3u` is not `.m3u8`.** One character apart, completely different things: `.m3u8` is HLS and
>   the platform player handles it; **`.m3u` is a plain-text PLAYLIST that MediaPlayer cannot parse
>   at all** — hand it one and you get an error, not audio. **All six SomaFM entries are `.m3u`**, so
>   without resolution the most on-theme half of the dial would have been silent. They are fetched
>   and parsed first, which is why RESOLVING is a visible reception state rather than hidden.
> * **RADIO NISEKO's URL is a timetable API** (`/api/timetable/current/…`) — it returns programme
>   JSON, not audio. Kept in the catalogue, flagged `URL IS A TIMETABLE API, NOT AN AUDIO STREAM`,
>   and shown dimmed with that reason. **Needs the station's real stream URL from the Director.**
> * **ifeng is `http://`**, which Android blocks app-wide as cleartext. A `network_security_config`
>   opts in **that one host only** — a blanket `cleartextTrafficPermitted` would silently permit
>   unencrypted traffic from QUARK's model transfers, NAV's tiles and everything else, which is a far
>   larger change than "one radio station is http". The UI marks it `UNENCRYPTED LINK`.
>
> **Reception is real and deliberately discrete.** `ReceptionState` is the player's own connection
> state — Off / Resolving / Connecting / Buffering / Live / Lost(reason) — with MediaPlayer's opaque
> error integers translated into `NO ROUTE TO TRANSMITTER`, `CARRIER TIMED OUT`, `UNSUPPORTED
> ENCODING`. The old smooth 0-100 quality number is **deleted rather than kept alongside**: it
> measured dial-to-preset distance, so a meter reporting geometry while the audio reported the
> network would be two answers to one question, and the confident-looking one was wrong. A field
> instrument that reports "73% reception" on a digital stream is lying with more precision than the
> truth has.
>
> Also: `RadioBand` moved to `:core` (two copies of one three-value enum), the volume control now
> actually reaches the stream, the preset list shows the real catalogue with per-station state, and
> `onCleared` releases the player — a leaked MediaPlayer keeps audio focus and plays on after the
> module is gone.
>
> ### Still to do on this milestone, in order
> 1. ~~FILES → real storage~~ **DONE, above.**
> 2. **RADIO streaming DONE, above.** Remaining: the live station directory with automatic fallback
>    to this bundled set, a PIN THIS STATION action, and then the WX band (forecast everywhere,
>    Hong Kong Observatory warnings, Japan best-effort, explicit NO ALERT SOURCE elsewhere).
> 3. **COMMS → satellite passes.** Real TLE data + GPS fix. Needs a TLE source and an offline-cache
>    policy.
> 4. **COMMS → device-to-device messaging.** Largest; needs a second unit to test at all.

## Fold 6 round 6 (previous)
**Milestone:** hinge awareness. `androidx.window` added and
`FoldingFeature` wired in, plus the recurring Windows build lock finally diagnosed. `test` +
`assembleDebug` green; **126 unit tests, 0 failures**. **Not yet on-device-verified.**

> **Hinge awareness — the first new dependency in several rounds, taken deliberately after the
> adaptive chrome passed on hardware.** `androidx.window:window:1.3.0` on `:app-shell` — the stable
> line matching this pinned toolchain (AGP 8.7.2 / compileSdk 35 / Kotlin 2.4), needing no other
> version to move. Resolution verified against `debugCompileClasspath` **before** any code was
> written on top of it. APK size unchanged at 261.5 MB.
>
> **Why this could not have been done by measuring, which is why it waited.** Every adaptive pass so
> far answered *how big is the viewport*; none answered *is there a crease down the middle of it*.
> Phase 26 (C2) fixed the avatar's framing overflow; round 4's `ChromeMetrics` scales type and
> padding off measured width. Both correct, neither helps: a hinge is a **position**, and only the
> platform knows where it is.
>
> **New `:app-shell/FoldPosture.kt`:**
> * `FoldPosture` (FLAT / BOOK / TABLETOP), `HingeBounds` in dp, `FoldState`, and
>   `rememberFoldState()`. Postures, not raw features — call sites do not read
>   `FoldingFeature.State`/`Orientation` and form their own opinion, which is exactly how nine
>   modules once ended up with nine opinions about the phosphor hue.
> * **`isSeparating` is the question, not "is it folded".** A fully-open Fold 6 still reports a
>   hinge; laying content out around it there would carve up a display the Operator sees as one
>   screen. The platform's own `isSeparating` is used rather than re-derived.
> * **Degrades to FLAT always** — phone, tablet, hinge-less emulator, or a throwing tracker. Same
>   discipline as the AGSL shader's non-shader fallback: a new capability must never be load-bearing
>   for the ordinary case.
> * **Lifecycle-scoped** under `repeatOnLifecycle(STARTED)`, so a backgrounded module is not kept
>   awake and there is zero idle cost when nothing is folding.
> * `Modifier.avoidHinge(fold)` slides content into the **larger pane** rather than narrowing it, and
>   is a literal no-op (`return this`) when the fold is not separating. It computes its offset from
>   the *un-offset* position, so it converges in one pass instead of oscillating.
>
> **Applied at two places, both centred content:**
> * **QUARK** — the recorded defect since Phase 26. She is a fixed-aspect projection plate, so moving
>   her keeps her at full size while narrowing her pane would scale her down; the housing she
>   projects from is already asymmetric by design.
> * **`QuantumDialog`** — every modal in the OS gets it from one place. A centred dialog is precisely
>   what lands on the crease, and there is no version of "read this and answer" that works with a
>   fold running through it.
>
> **The recurring Windows build lock is diagnosed, not worked around.** `FileSystemException …
> classes.jar` had been hit four times across two rounds, each needing `gradlew --stop` plus a manual
> delete. **Cause: `gradlew --stop` stops the GRADLE daemon; Kotlin compiles in a separate
> `KotlinCompileDaemon` JVM it does not touch, and that was the process holding the output jars.**
> Confirmed by enumerating `Win32_Process` command lines — a `KOTLIN-DAEMON` was alive after every
> `--stop`. `org.gradle.vfs.watch=false` (round 4) only reduced the frequency because the
> file-watcher was never the cause. Fixed with `kotlin.compiler.execution.strategy=in-process`, which
> removes the second JVM entirely; heap raised 2048m → 3072m to pay for it (still comfortable on a
> 7 GB GitHub Actions runner). **Verified with three consecutive forced-recompile builds: no lock,
> and no `KotlinCompileDaemon` process spawned.**
>
> **QUARK's voice folded into the weights screen — one resources menu (Director call).** The screen
> is `QUARK RESOURCES` now, with `// MIND — WEIGHT SETS` and `// VOICE — SPEECH MODEL`. A speech
> model and a weight set are the same KIND of object — a large file the Operator has to supply before
> she is fully herself — and they were in two different places only because they were built in
> different phases. Someone asking "what does she still need" had to look twice.
> * **The split is provisioning vs live state**, and that is what makes each surface do one job. The
>   settings panel keeps what you GLANCE at — speech on/off, engine diagnostic, identity, fallback —
>   and lost `MANAGE WEIGHTS` and `IMPORT VOICE MODEL`, which were two entrances to the same task in
>   two different groups. One `[ MANAGE RESOURCES ]` at the bottom now, where it reads as "if
>   something above is missing, go here".
> * **The voice row states the silent-fallback trap outright.** Selecting QUARK-H2 without the model
>   does not error — she quietly speaks in the placeholder voice, which is exactly the defect the
>   first hardware pass hit and could not diagnose from outside. The row now says so in `--warn`, and
>   the settings panel's IDENTITY reads `QUARK-H2 (FALLING BACK)` rather than claiming a voice she is
>   not using.
>
> **Director actions (Fold 6):** half-fold the inner display and check (1) QUARK clears the crease in
> book posture and still reads as centred-enough in her housing, (2) a FILES dialog (NEW SECTOR /
> PURGE) clears it too, and (3) nothing moved on the cover screen or fully-open inner display, where
> all of this must be inert.

## Fold 6 round 5 (previous)
**Milestone:** sideload passed. The Director confirms the adaptive pass
reads well on the inner display, and everything from round 4 except two minor items is accepted. Both
fixed below. `test` + `assembleDebug` green; **126 unit tests, 0 failures**.

> **The ∞ tile was still short — and round 4's fix is exactly why it only LOOKED fixed.**
> Round 4 gave the far SUBJECT DIST tile a `labelGlyph` so it would "occupy the row the number
> occupies on every other tile". Right intent, never enforced: the tiles are wrap-content Boxes in a
> `weight(1f)` Row with **no shared height**, so each sizes to its own content — and a drawn 10dp
> mark is shorter than a 7.5sp text **line box**, which carries the font's ascent and descent on top
> of the glyph. The two-element rhythm was there; the height was not.
> * The value row is a real slot now: an **invisible sizer** (a blank line in the exact style a
>   number uses, so the slot tracks the Operator's font scale instead of a hardcoded dp) plus
>   `heightIn(min = 12.dp)`, which is above the 10dp mark so the glyph can never drive the height.
>   Both branches resolve to `max(line height, 12dp)` — identical **by construction**, not eyeballed
>   at one font scale on one device.
> * **The same bug existed in reverse one row up, and was not reported.** The RANGEFINDER scale's ∞
>   tile passed its mark as the TOP glyph with an empty label and took a different early-return
>   branch with no value row at all — so there the ∞ tile was **taller** than its siblings. The mark
>   moved into the value slot (on that scale it *is* the reading, the way "2.0m" is on its
>   neighbours) and the early-return branch is gone. One shape for every tile on both scales.
>
> **QUARK weights path — the directory was RIGHT, the rendering was wrong, and the real problem was
> neither.** Reported as pointing to `/storage/emulated/0/…/com.quantumos.shell/files/`. That is not
> the wrong place: `/sdcard` is a **symlink** to `/storage/emulated/0`, so it is literally the same
> directory, and `getExternalFilesDir().absolutePath` simply returns the resolved mount form. Three
> changes, only one of which is cosmetic:
> * **Display form.** Shown as `/sdcard/…` now — half the length, and what you actually type into an
>   adb command. Rendering only; the code still opens the resolved path, so this can never point
>   somewhere the import does not read.
> * **The part that actually mattered.** On Android 11+ an app's own `Android/data/<pkg>/` directory
>   is **not browsable from an on-device file manager** — scoped storage hides it. So that path is
>   reachable over adb from a computer and from nowhere else; an Operator holding only the phone can
>   read it, type it correctly, and still never get there. The panel now labels it
>   `SIDE-LOAD PATH (ADB ONLY)` and states plainly that PICK FILE is the on-device route (system
>   document picker, no permission on API 33+, reads from Downloads or anywhere).
> * **A latent null hole, fixed while in there.** `getExternalFilesDir()` returns null when external
>   storage is unmounted, and `File(null, name)` does not fail — it quietly yields a bare RELATIVE
>   path. The error would have told the Operator to push their model to `gemma-4-e2b-it.litertlm`
>   with no directory at all, which is worse than an error because it reads as an instruction.
>
> **Also now surfaced:** the drop directory and each slot's exact required filename are printed in the
> panel. Previously the only way to discover where IMPORT looks was to tap it on an empty slot and
> read the failure — no good for a path that has to be typed on another machine.
>
> **Confirmed working on the Fold 6 this round:** the adaptive chrome on the inner display, the CAM
> dial behind the console, MAP's header, RADIO's atom, the QUARK entrance on the Vitality shade, and
> the whole house-control sweep across OPTICS/FILES/AUDIO/SIGNAL.

## Fold 6 round 4 (previous)
**Milestone:** four Director items from the round-3 sideload (CAM's mode
dial, MAP's cramped header, RADIO's mismatched atom, a second entrance to QUARK), then the QUARK
weights rework, then a repo-wide house-control sweep across OPTICS/FILES/AUDIO/SIGNAL. `test` +
`assembleDebug` green; **126 unit tests, 0 failures**. Debug APK at
`app/build/outputs/apk/debug/app-debug.apk` — **not yet on-device-verified.**

> **MAP — the top-right icons were cramped, and it was a one-module outlier, not a layout bug.**
> Eight docked modules (comms / files / audio / config / optics / radio / signal / quark-avatar) all
> place `BackHomeAffordance` at `TopEnd, top = 34.dp, end = 16.dp` — its own row *under* the
> nameplate. `NavUi.kt` alone used `CenterEnd, end = 40.dp`, i.e. the **same row** as the nameplate,
> so `◄ HOME` was laid straight over `// NAV` and the registration crosshair. Fixed to the house
> placement; NAV's wrapper Box wraps content height, so the affordance now takes its own row and the
> map starts below it instead of behind it.
>
> **RADIO — the atom did not align with HOME's because it was not the same atom.**
> `VitalityConsole.AtomMark` was a bespoke Canvas drawing ported from the standalone radio app — a
> filled nucleus plus two 45°/−45° ovals — while HOME's Vitality pull draws the shared house
> `Glyph.Atom`. Two hand-drawn atoms for one brand mark. The local drawing is deleted and RADIO now
> calls the same single-source glyph, so it retints from the active hue through exactly one code
> path. **The motion was swapped too:** RADIO used a damped-spring `animateFloatAsState`
> (interpolated, which the house style rules out); it now runs HOME's stepped four-click spin. Nine
> imports left dead by the deletion were pruned.
>
> **CAM — the mode dial now draws BEHIND the console (Director's pick from four options).**
> It was a child of the console Box declared *after* its content, so it painted a fully opaque 72dp
> disc **on top** of the panel, and its `+30dp` outward offset ran it into the screen bezel. The
> console is now wrapped: the wrapper carries the alignment/padding/width, the dial is declared
> **first**, and the opaque panel is declared second — so the panel's own fill and border cut across
> the dial's lower-left. Nothing clips or fakes the cut; the console does it, which means the cut
> line is the console's *real* edge in every dial mode, whatever height that mode gives the panel.
> The wrapper wraps content height and `offset()` does not affect measurement, so `Alignment.TopEnd`
> inside it is still the panel's own corner — the reason the dial had to live inside the console in
> round 3 still holds, and is still satisfied.
> * **Offset `+30/−34` → `+12/−48`**, so the dial clears the screen edge (320dp console centred in a
>   ~370dp viewport leaves ~25dp; +12dp lands ~13dp clear) and the buried region is the lower-left.
> * **Tick gap moved** from the right side to the lower-left (sweep now 180°→90° clockwise) — it used
>   to face right, back when right was the buried side.
> * **`TAP DIAL` removed**, per the Director's explicit ruling that if burying the lower-left cuts the
>   text, the text goes. It sat below centre at 6sp — under the cut line, and smaller than anything
>   else in the OS. The mode label survives, raised 13dp so it clears the cut with room.
> * **The tap target is the exposed 48dp band only.** This is not cosmetic: the console panel has a
>   background but no `pointerInput`, so it does **not** consume touches — a clickable on the whole
>   disc would have kept taking taps from under an opaque panel, and tapping the console's own
>   "CORE SYMMETRY" corner would silently have cycled the camera mode. Drawn-behind has to mean
>   out-of-reach behind.
>
> **QUARK — a second entrance, from the launcher's Vitality panel (Director QOL call).**
> Until now the only way to reach QUARK was the floating trigger, and that trigger is a
> `SYSTEM_ALERT_WINDOW` overlay service — so the Operator had to leave the OS, grant "draw over other
> apps" in Android Settings and come back before the assistant existed at all. **That gate was never
> real for QUARK herself:** `QuarkAssistantActivity` is an ordinary Activity in this same process and
> needs no permission whatsoever. The launcher simply had no door to it. Added as **one cell spanning
> both columns** on a third row of the Vitality shade (Director's pick over a paired 3×2 grid or
> replacing LOCK): at half width it would read as a fifth utility toggle beside
> Stealth/Phosphor/Beacon/Lock, and she is not one, and a lone half-width cell would leave a hole.
> Deliberately **not** an `ActionCell` — those carry a `[●] STATUS` state affordance and this is a
> doorway, not a toggle. Tapping it stows the shade first, so returning from QUARK lands on a clean
> HOME.
>
> **Build note:** the first local build failed on
> `:optics:bundleLibCompileToJarDebug → FileSystemException … classes.jar`. Not a code error — the
> Kotlin compile had already passed in all four touched modules. A **stale Gradle daemon** held the
> jar open; `gradlew --stop`, delete the jar, rebuild. Worth knowing before anyone chases a phantom
> compile failure on the locale-garbled message.
>
> ### The house-control sweep — the RADIO defect, found in three more modules
>
> Round 3 fixed RADIO after the Director's note that "the design language seems to differ from the
> other main modules". The cause was Material3 controls, not corner radius. A repo sweep this round
> found the same defect in **OPTICS (5 Material `Switch`, 3 `Slider`, 3 `Button`), FILES (8 `Button`
> and 3 Material `AlertDialog`s — which `CLAUDE.md` bans by name) and AUDIO (6 `Button`)**, plus 67
> `RoundedCornerShape` between them and **6 `Toast.makeText` in CAM**, the only Toasts in the repo.
>
> **New: `:app-shell/HouseControls.kt`.** Fixing three modules the way RADIO was fixed would
> hand-roll the same Box+border+clickable idiom a fifth, sixth and seventh time — the same
> single-source failure this OS keeps rediscovering (APPS-grid icons, phosphor hue, the atom mark,
> the HOME affordance). The idiom is written down **once** now, beside `SteppedSlider` and
> `SegmentedGauge`: `QuantumButton` (+`ButtonEmphasis`), `QuantumToggle`, `QuantumDialog`
> (+`RowScopeActions`), `QuantumTextField`, `QuantumNotice`. Nothing in the file knows the active
> hue; every call site passes its own tokens.
>
> **Why each Material control had to go, recorded so it is not re-argued per module:**
> * **`Switch`** — a fully-rounded pill track with a thumb that *slides*: rounded shape language AND
>   interpolated motion, both of the house style's "no" answers in one widget. OPTICS wore five
>   colour overrides trying to talk it out of looking like one. Now the `[●]`/`[ ]` bracket the
>   launcher's Vitality cells already use.
> * **`Slider`** — same, plus `SteppedSlider` already existed. Contrast / exposure / grain / focus
>   ring all map their own range onto its normalised 0..1. **The focus ring especially**: a focus ring
>   on a real body clicks, it does not glide.
> * **`AlertDialog`** — recolouring one with `containerColor = Phosphor.Crt` does not make it house.
>   It keeps Material's rounded container, its own slots and scale, and — the part that mattered — it
>   opens a **real platform window**, so it renders outside the CRT falloff and outside
>   `engageFieldUnitDisplay()`. Same class of defect as the system bars the first hardware pass found.
>   `QuantumDialog` is an in-tree overlay for exactly that reason, and it does **not** dismiss on
>   outside tap: a field instrument asks a question and waits for an answer.
> * **`OutlinedTextField`** — rounded outline plus a label that *animates* from placeholder into a
>   notch. FILES had one with both border colours forced to `Transparent` and five colour overrides:
>   a Material control being argued out of looking like one, still keeping its own minimums.
> * **`Toast`** — drawn by the SYSTEM in its own window: grey Material capsule, platform font,
>   outside the CRT treatment, appearing exactly when the Operator is looking at the viewfinder. The
>   copy was wrong too — "Exposure failed. Try again." is sentence case addressed to nobody, in an OS
>   that speaks terse upper-case telemetry to the Operator.
> * **Solid fills** — three buttons (FILES `SAVE`, OPTICS `SECURE & DISMISS`, `FIX EMULSION`) were
>   solid phosphor with CRT-black text, the only filled controls in the OS. Border-and-ground now,
>   with the bracket carrying the emphasis.
> * **`CircularProgressIndicator`** in OPTICS' develop console — a smoothly spinning ring, i.e. the
>   generic spinner the house style rules out. The button states what it is doing and disables itself.
> * **`RoundedCornerShape` → `CutCornerShape`** across OPTICS (32), AUDIO (16), FILES (4) and
>   **SIGNAL (4, which the first count missed)**. **One regression I introduced and caught:** a blanket
>   replace turned AUDIO's transport keys from `RoundedCornerShape(50)` — perfect circles — into 50%
>   chamfers, i.e. diamonds. They are 4dp cuts now. Percentage-based corner shapes do not survive a
>   find-and-replace.
>
> **Verified after, repo-wide: 0 Material controls, 0 Toasts, 0 `RoundedCornerShape`, 0
> `OutlinedTextField`.** 28 now-dead imports pruned.
>
> ### Adaptive chrome — the no-dependency half
>
> The App Shell chrome had had no adaptive pass at all; C2 fixed the avatar's framing and was scoped
> to that. New `ChromeMetrics` / `rememberChromeMetrics()` scale the nameplate and channel strip off
> the **measured width** (same reasoning C2 recorded for rejecting `WindowSizeClass`). The break is at
> 600dp and **the compact branch returns exactly the previous values**, so nothing on the cover screen
> or any ordinary phone can move — only the unfolded display and tablets change. That is deliberate:
> it keeps this off the risk surface of the build being tested.
>
> **NOT done, and flagged rather than smuggled in: hinge avoidance.** There is still no
> `FoldingFeature` awareness anywhere, so centred content on the inner display still lands across the
> fold. That genuinely requires adding **`androidx.window`** — a new dependency against a pinned
> toolchain, which is not a thing to resolve immediately before a test round. Next session's job.
>
> ### Glyph vocabulary: 59/60 live, now 60/60
>
> A full audit found exactly **one** unreachable entry, `Glyph.Shutter`. Retired on the same ruling
> `ModeToggle` got: CAM's shutter release is a bespoke Canvas control (knurled 24-tick collar that
> scales on press, built to read as a Leica body's release) — a deliberate design choice, not a gap
> waiting on an icon. The removal comment records the geometry so it can be restored from git rather
> than redrawn.
>
> ### Build environment
>
> `org.gradle.vfs.watch=false` added to `gradle.properties`. Local builds repeatedly failed with
> `FileSystemException … classes.jar` on `:optics` and `:app-shell`'s `bundleLibCompileToJarDebug` — a
> stale daemon holding the output jar. **It reduced but did not eliminate the lock**: the remedy when
> it recurs is still `gradlew --stop`, delete the jar, rebuild. Not a code error; the Kotlin compile
> passes first.

> **QUARK weights — `MANAGE WEIGHTS` did not work, and the cause is two linked bugs, not one.**
> Reported as "the fresh start only prompted me once; once I skip it there is no way back, and
> MANAGE WEIGHTS on the QUARK panel does nothing." Both symptoms, one root:
> * The panel's guard was `!killSwitchActive && (!brainLoaded || forceAcquisition)`. **CONTINUE
>   OFFLINE ("skip") engages the kill switch** — and the kill switch was also the outer conjunct of
>   the only condition that shows the panel. So skipping once latched the door shut: `forceAcquisition`
>   sat *inside* the parentheses and could never overrule a `!killSwitchActive` that had already gone
>   false. MANAGE WEIGHTS set a flag the guard outvoted. Now `(!brainLoaded && !killSwitchActive) ||
>   forceAcquisition` — an explicit override, outside the kill-switch term.
> * **`forceAcquisition` was never set back to false anywhere in the file.** Even once the guard let
>   the panel open it would have been the only thing on screen — no conversation, no rail, no return.
>   Added a `[ RETURN ]` control (offered only when there is something to return to) and an auto-close
>   on successful load.
> * The reason it never recovered on its own: nothing here is persisted, but `QuantumRuntime` is a
>   **process singleton and the launcher is the HOME app**, so the process effectively never dies and
>   the flag never reset.
> * The panel header also assumed absence ("HER NEURAL WEIGHTS ARE NOT YET ON THIS DEVICE") — opened
>   on demand with a healthy brain it would have said that while she was answering. Now conditional.
>
> **The LLM picker was reworked, not just unbroken (Director call).** Three forks were put to the
> Director rather than assumed; all three are recorded here so they do not get re-litigated.
> * **Several models coexist, switching is instant.** The old shape had exactly ONE slot and it was a
>   `const val MODEL_FILENAME`, so *every* import — whatever file was picked — was copied to that one
>   name. Import an E4B and the app stored it as the E2B and every readout lied; there was no concept
>   of "which model is loaded" at all, and side-loading anything else meant renaming the file by hand
>   to match a constant. Replaced by `QuarkModel` + `QuarkModelCatalog` (GEMMA_4_E2B, GEMMA_4_E4B, and
>   an open CUSTOM slot that takes the picked file's own name as its label). Files live in
>   `filesDir/models/` under their **own** names, the active id persists in the brain's own
>   SharedPreferences, and `setActiveModel()` unloads before switching so two multi-GB engines are
>   never resident at once.
> * **The URL download path is REMOVED, not disabled.** Reasons recorded in the module header so it is
>   not re-added by reflex: Gemma's weights are gated behind accepting Google's terms, so re-hosting
>   them is a licensing question this project does not want to own; HuggingFace will not serve a gated
>   repo to a plain GET without an auth token; and the implementation had neither resume nor checksum,
>   so a dropped connection at 90% of 2.6 GB started again from zero. `downloadModel`, `DOWNLOAD_URL`,
>   `hasNetwork`, `BrainReadyState.NoNetwork` and the ACQUIRE WEIGHTS control are all gone. IMPORT is
>   the documented primary path.
> * **One WEIGHTS screen inside QUARK**, with two entrances (first run auto-presents it; MANAGE
>   WEIGHTS opens it). One row per catalogue slot, and the controls a row offers depend on its state —
>   `[ SELECT ]`/DELETE when installed, PICK FILE/IMPORT when absent. Offering every control always is
>   precisely how the old panel ended up advertising a download button that could never succeed.
>
> **Three real defects fixed in passing, each of which would have surfaced on the first E4B import:**
> * **Import progress measured against a constant.** `total` was the hardcoded 2.59 GB even for a URI
>   import, so anything larger drove the bar to 100% partway through and left it there while the copy
>   continued. Size now comes from the content resolver (`OpenableColumns.SIZE`).
> * **Nothing validated the file at import time.** `isPresent` was `exists() && length > 1 MB`, so a
>   wrong or truncated pick was accepted, auto-loaded, and only failed inside the inference engine.
>   Rejected at import now, with the temp file cleaned up.
> * **A legacy-model migration was required and is included.** The old build kept its model at
>   `filesDir/<name>`; the catalogue looks in `filesDir/models/<name>`. Without a migration this
>   update would have **orphaned the 2.6 GB the Director already imported** and asked for weights that
>   were on the device. `migrateLegacyModel()` renames (not copies — these files are large enough that
>   a copy could fail for space) on first run.
>
> **Renames that ripple:** `BrainReadyState.Downloading` → `Transferring`, `Downloaded` → `Present`,
> `NoNetwork` removed. `QuarkAiAssistBridge` updated to match. Every transfer is now a local file copy,
> and a readout saying "downloading" while copying from the device's own storage is a small lie.
>
> **Still open on this:** the catalogue's `approxBytes`/`note` for E4B are placeholders for a
> not-yet-imported model and are used only for the ABSENT readout — correct them from the real file
> when one is on hand. The CUSTOM slot deliberately carries no size claim.

> **C1 is CLOSED by Director ruling, not by measurement.** The two house-style departures — the 320 ms
> state crossfade and the AMBIENT loop — were blocked on a battery number for four sessions. The
> Director's verdict from real use: looks good, no drastic battery drop observed. **They keep.** Also
> confirmed by code read: they were right that there is no in-app swap — `QuarkAssistantActivity:281`
> calls `QuarkProjection(modifier = ...)` with all defaults, and `ambient` defaults to `true`. The
> RENDER / FRAMING / AMBIENT controls exist only in `QuarkAvatarActivity`'s `DemoControlRow`, which is
> the dev surface. AMBIENT is hardcoded on in the shipped OS surface — fine under this ruling, but
> worth knowing it is not Operator-reachable.
>
> **Phosphor-sync is CLOSED.** Director confirms it has worked correctly since the fix. The item that
> "did not reproduce" is retired; the earlier `PhosphorHueRuntime` single-source fix was the fix.
>
> **Director actions (Fold 6):** the four items above, plus two look calls this pass opened —
> (1) the console panel is `Phosphor.Crt.copy(alpha = 0.85f)`, so the buried part of the dial will
> **ghost through at ~15%** rather than vanishing. That may read as smoked glass (good) or as dirt
> (bad); it is a hardware judgement. (2) Whether the exposed band alone is a comfortable thumb target
> at 72×48dp.

---

## Fold 6 round 3 (previous)
**Milestone:** Fold 6 round 3 — six defects from the sideload of the glyph-sweep/icon-pack
build, all fixed. Two in RADIO, one on the floating trigger, three in CAM. `test` + `assembleDebug`
green; **86 unit tests, 0 failures**; the glyph sweep re-verified at **0 remaining marks** after the
restyle.

> **RADIO — "the design language seems to differ from the other main modules." It did.** The shapes
> were already `CutCornerShape`, so the drift was not the corner radius — it was that RADIO drove its
> controls with **Material3 `Button`, `IconButton` and `Slider`**, and no other module in the OS does.
> A Material Button brings its own ripple, elevation, minimum height and content padding; a Material
> Slider draws a fully-rounded pill track with a floating round thumb, which is both Material's shape
> language and *interpolated* motion, against a house rule that says stepped. Two rounded pills were
> the loudest thing on the screen.
> * **New `SteppedSlider` in `:app-shell`** — the same segment vocabulary `SegmentedGauge` already
>   uses for every readout in the OS, made interactive: discrete blocks, quantised to a segment on
>   tap AND on drag, so a value can never land between steps and there is no thumb to interpolate.
>   Normalised 0..1 so the control knows nothing about frequencies or percentages. Both RADIO sliders
>   (carrier position, audio power feed) now use it.
> * **Every Material button in the module** — band selector, TUNE −/+, and the vitals console's
>   stealth / cycle-phosphor / stow controls plus its close `IconButton` — is now the house
>   Box + border + clickable idiom. Repo-grep confirms RADIO has **no `Button(`, `Slider(` or
>   `RoundedCornerShape` left**; the VITALS pill's 12dp rounded border is `CutCornerShape(4.dp)`.
>
> **RADIO — the carrier-wave meter drew outside its own box.** The scale sat on top of the
> "RECEPTION CARRIER WAVE" caption. Cause, not guesswork: the pivot was placed 8dp *below* the canvas
> and the radius set to **1.3x the canvas height**, so the top of the arc landed at
> `height + 8 − 1.3×height` ≈ 8dp **above** the canvas — and Compose does not clip a Canvas by
> default, so it drew there happily. Geometry is now derived from the box: pivot just inside the
> bottom edge, radius sized to leave room for the tick marks (which extend radius + 4dp) plus a
> margin, canvas 55 → 76dp. **A second bug fell out of the same read:** the needle hung off a pivot
> 8dp above the arc's own centre, so it never quite pointed at the scale it was reading. One shared
> pivot now.
>
> **Floating trigger — the Director was right, and the cause was the new art.** The drawn ring dates
> from the placeholder badge, where a bright ring was the only thing making a small picture read as a
> control at 52dp. The hologram badge installed last round carries its **own** heavy HUD ring, so
> ours stacked a second boundary on top of it. The previous build looked cleaner because the old
> art's ring was far lighter, so the doubling barely showed. Our ring is **removed** (the art
> supplies one); the CRT-ground disc stays and now fills the full radius rather than insetting for a
> ring that no longer exists.
>
> **CAM — the tap-to-focus reading was on an opaque plate over the viewfinder.** The distance hung
> *below* the reticle on a filled CRT rectangle — dropped over the live scene at exactly the moment
> the Operator is looking at what they just tapped, so it occluded the subject being ranged. The
> reading now sits **inside** the ring, centred, with no fill and no centre dot: the ring's own centre
> is the tap point. The word "TARGET" is dropped — a ranging reticle with a distance in it does not
> need to announce what it is, and the house voice is terse. Ring 48 → 56dp so the figure has room.
>
> **CAM — the mode dial sat across SENSOR ISO and CORE SYMMETRY.** It was a **sibling** of the console
> aligned to `CenterEnd` of the whole screen, which floated a 76dp opaque disc over the middle of the
> panel. It is now mounted **inside** the console Box on its top-right corner — which is what makes
> "attached to the corner" possible at all: as a sibling it could not know where that corner was,
> because the console's height changes with the active dial mode. Offset outward so roughly a quarter
> overlaps the panel, tick ring cut to a **three-quarter sweep** with the gap facing the corner, so it
> reads as a control emerging from the chassis rather than a disc laid on top of it.
>
> **CAM — the infinity tile.** Two problems in one. The glyph was two overlapping circles, which
> reads as "oo" and not ∞ (I had already narrowed the lobes once for this; overlapping them was not
> enough — **the eye needs the CROSSING**). It is a real lemniscate now: one continuous ribbon through
> the centre, so the crossing is the shape rather than an artefact of two outlines meeting. Verified
> at 120/48/24/14px. Separately, the far SUBJECT-DIST tile was the only tile in its row with a single
> element, because the emoji sweep replaced "🏔️ ∞" with a horizon icon and an **empty** label.
> `ScaleTile` gained a `labelGlyph` slot that occupies the row the number occupies on every other
> tile, so the tile keeps its two-element rhythm and carries the Möbius mark the Director asked for.
>
> **Director actions (Fold 6):** RADIO first — confirm it now reads as the same OS as the other
> modules, and that the stepped bars still tune and set volume comfortably by drag (they quantise, so
> they will feel notchier than the old pills; that is intended, but it is a feel call). Then CAM —
> tap to focus and confirm nothing is occluded, check the dial clears both labels at the corner, and
> look at the ∞ tiles in both scales. Then the trigger, against a light wallpaper as well as a dark
> one, since the ground disc is now the only thing separating her from it.

---

## ▶ Prior milestone (Openings round + Glyph Sweep + APPS-grid icon pack)
**Current milestone:** Openings round + **the Glyph Sweep** + **the APPS-grid icon pack** — clearing the flagged-but-undecided
backlog now the Director has ruled on it, then the repo-wide icon correctness pass. Three code changes landed (FILES idle-redraw ×2, C2 the fold), one long-standing
"gap" was closed as a **decision rather than a feature**, and the plate work from last round was
finished properly after a wrong call was caught. `test` + `assembleDebug` green locally; **86 unit
tests, 0 failures**. All of it still needs the batched Fold 6 round.

> **CAM PHOTO/VIDEO — CLOSED, and it was never a gap.** This log has carried "CAM has no PHOTO/VIDEO
> mode — a real feature gap" since the Core Apps Polish Pass. **Director's ruling: there is no video
> mode, by design** — a retro-futuristic film camera is a photographic instrument, and photography is
> the whole point of it. So Optics being photo-only is correct and finished, not incomplete. Nothing
> to build; the entry is struck rather than deferred again. (Camera work itself gets picked up later,
> on its own terms.) **One loose end this creates:** `Glyph.ModeToggle` exists in the icon set for a
> control that will now never be built — harmless, but it is dead vocabulary and should be dropped
> whenever the icon set is next touched.
>
> **FILES idle-redraw — both violations FIXED** (Director: fix both).
> * **Fabricated telemetry, deleted.** `monitorBattery()` ran a `while(true)` every 8s setting
>   `coreTemperature = 35 + Random.nextInt(5)`, commented "to make it dynamic and rustic". It now
>   reads `BatteryManager.EXTRA_TEMPERATURE` off the battery broadcast it was already registered for
>   — the **exact source and conversion `QuantumRuntime.readBattery()` already uses**, so FILES and
>   the launcher cannot disagree about the unit's temperature. Being broadcast-driven, the loop is
>   gone entirely: real data AND zero idle cost, rather than a trade between them. `kotlin.random`
>   is no longer imported by that file.
> * **Uptime tick, gated to the foreground.** `startUptimeClock()` wrote a Compose state every second
>   unconditionally — a 1 Hz recomposition for as long as the ViewModel lived, including while the
>   Operator was looking at a different module. Now `startVitals()` / `stopVitals()`, driven from
>   `FilesActivity.onResume/onPause` (the ViewModel moved to an Activity-level `by viewModels()` so
>   the lifecycle can reach it). Gated rather than deleted, deliberately: a clock the Operator is
>   LOOKING at should tick; one nobody is looking at should not exist.
> * Also corrected a stale comment in `FilesActivity` claiming this module's hue "is not yet synced
>   with the launcher's live selection" — it has been since the polish pass wired it to
>   `PhosphorHueRuntime`.
>
> **C2 — the fold: FIXED, and the defect was bigger than "untuned".** The framing sized QUARK purely
> off viewport WIDTH (`plateWidth = maxWidth * framingScale`). These plates are far taller than they
> are wide, so height is the dependent variable — fine on the single 1080x2424 screen this was ever
> tuned on, and broken everywhere else. Computed, not guessed:
>
> | viewport | BODY @100% plate height | |
> |---|---|---|
> | 1080×2424 (tuned) | 0.79 of screen | fine |
> | **~2160×1856 (Fold 6 inner)** | **2.05× screen height** | head off-frame entirely |
> | 2424×1080 (landscape) | **3.96× screen height** | torso only |
>
> The fix clamps the BASE size against viewport height and lets FRAMING scale that result — **not**
> the final size. Clamping last was tried first and rejected: it makes FRAMING a dead control on the
> inner screen (every step hits the same ceiling and renders identically), which is exactly the "four
> pixel-identical screenshots" defect `QuarkPlateView` already carries a warning about. New per-mode
> `RenderMode.baseHeightFill` is **derived, not chosen by eye**: it is what the tuned phone already
> produces at FRAMING 100% (BODY 0.786, BUST 0.547), rounded a hair up so float equality cannot make
> the clamp bind there.
>
> Verified arithmetically across three viewports: **on the tuned phone all four reachable
> mode×framing combinations are unchanged** (not just the defaults — an earlier attempt at 0.86
> silently clamped BODY@125%, a setting the Director can reach from the control, and that was caught
> and fixed before it shipped). On the inner screen and in landscape QUARK is now drawn at the SAME
> PROPORTION the Director already approved, and FRAMING still moves her (0.80 → 0.99).
>
> **Not done on C2, flagged:** no `FoldingFeature` / hinge awareness. On the inner display QUARK is
> centred, which puts her across the hinge. Whether that matters is a look call on hardware — and it
> is a genuinely separate problem from the overflow this fixed. Also untouched: the App Shell chrome
> itself (nameplate, channel strip, action rail) has had no adaptive pass; this was scoped to the
> avatar's framing, which is what C2 named.
>
> **Identity pass — trigger art swapped, app badge rebuilt on-palette.** Both from Director-supplied
> reference art delivered this round.
>
> * **Floating trigger: hologram installed, classic retained.** The swap was tested rather than
>   judged — `IrisView` maps the source luminance→hue through a ColorMatrix, so what matters is
>   whether the LUMINANCE survives being collapsed to one channel at 52dp. Simulated both sources
>   through the real matrix in all three hues: luma spread **176.0 (current) vs 170.3 (hologram)**,
>   std 58.6 vs 56.4 — equivalent. The hologram wins on legibility at 78px (cleaner ring, stronger
>   bracket ticks; the current art's finer detail muds). Installed at 256px as `quark_trigger.png`;
>   the previous badge is kept as `art/quark-avatar/export/trigger/quark_trigger_classic_256.png`
>   for the coloured cosmetic/theme pack the Director has in mind. **Correcting an expectation in
>   PRODUCTION_LOG:** it predicted a hologram source would "drop the tint hack". It does not. The
>   hologram is MORE saturated than the art it replaces (**0.709 vs 0.541**), and it has to render
>   green and amber as well as cyan regardless — the luminance→hue mapping stays either way. The win
>   is legibility, not architecture.
> * **App badge: the reference was flagged, then used.** `QuantumLauncherIcon_reference.png` is the
>   Director's composition and it is kept — Q-ring lockup, bracket ticks, hexagon ground, circuit
>   traces. What could not ship as delivered was the PALETTE (measured mean saturation 0.603, running
>   cyan→magenta→purple with chrome and an Earth-blue horizon, against a phosphor-only house rule)
>   and the REGISTER (app-store gloss against "used-future"). Flagged to the Director, who chose to
>   re-render on-palette. Also flagged and NOT silently corrected in art: the reference reads
>   **"QUANTUMOIS PROJECT"**, not QUANTUMOS — the strapline is dropped from the badge entirely
>   (illegible at icon size, and adaptive masking clips where it sat), so the typo never ships, but
>   it is still wrong on the source art.
>
>   Two-stage pipeline, both stages new and checked in: `comfy/app_icon_repalette.py` (Flux 2 Klein
>   edit, importing the SAME graph as the state plates rather than a copy) then
>   `comfy/app_icon_finish.py`, which does deterministically what diffusion cannot do exactly —
>   crops off the render's own rounded-square badge (Android supplies the mask; a source carrying its
>   own gets double-masked), re-derives every pixel as luminance × the **exact** token so the badge is
>   on-palette by construction, and fits the lockup into the 66/108dp safe zone. Verified: **0
>   off-token pixels**, and the Q reads clearly under both circle and squircle masks down to 48px.
>   Denoise mattered: 0.62 left chrome, the planet, all the text and the frame intact; **0.88** is
>   what actually re-palettes it. GREEN ships; AMBER and CYAN are rendered and exported for the theme
>   pack. The old placeholder vector foreground (`drawable/ic_launcher_foreground.xml`) is deleted —
>   it would have been a same-name resource collision against the new nodpi PNG.
>
> **ComfyUI as the icon pipeline — a split recommendation, on the record.** Right tool for
> illustrative badges (app icon, trigger medallion) and now proven twice. **Wrong tool for the ~36 UI
> line glyphs**, which need exact geometry, uniform stroke weight, crispness at 12–20dp and live
> retinting from `PhosphorHueRuntime`; diffusion gives raster approximations with inconsistent weight
> and no vector. The existing `QuantumIcon` Canvas/Path discipline stays the route for those.
>
> **GLYPH SWEEP — DONE. Zero non-ASCII marks left in any UI string, repo-wide.** The Director took
> the full sweep rather than the emoji only, and the audit's 40 sites across 10 modules are all
> converted. Verified by re-running the same scan that found them: **40 → 0**. (The only remaining
> hits anywhere are three XML *comments*, which never render.) No Material icon import exists in the
> repo either.
>
> **What was actually wrong, stated once:** every one of these was a bare Unicode character sitting
> inside a `Text()`. Chakra Petch does not carry them, so each was resolved by **font fallback** —
> what rendered was whatever glyph the device chose to substitute, at whatever weight that font drew
> it, ignoring the active phosphor hue entirely. Nine of them fell back to **colour emoji**: vendor
> artwork, in full colour, inside a phosphor viewfinder. The rest merely looked fine on the machines
> anyone happened to check.
>
> **19 new glyphs** in `app-shell/QuantumIcons.kt`, same Canvas/Path discipline as the existing set:
> `Forward`, `TriangleLeft/Right`, `CaretUp/Down`, `Dot`, `Diamond`, `Crosshair`, `Swap`, `Cycle`,
> `Atom`, `Charge`, plus CAM's `FocusMacro / FocusPortrait / FocusMid / FocusLandscape / Infinity /
> Tilt / Develop`. **`ModeToggle` deleted** — the Director closed PHOTO/VIDEO as a decision, so it was
> dead vocabulary.
>
> **One new shared composable, `GlyphLabel`.** Nearly every site was a mark *inside* a string
> ("◄ STOW", "🌸 0.7m", "MODE: $mode ⇅"), so each had to become icon + text. Forty hand-rolled Rows
> would have been forty slightly different spacings; this is the one shape, with a `trailing` flag so
> marks that followed their label still do.
>
> **Decisions inside the sweep worth knowing:**
> * **CAM's focus scale is now a RAMP, not four pictograms.** The emoji were a flower, a bust, a
>   cyclist and a mountain — four unrelated pictures. The drawn set is one family: the same subject
>   mark receding as distance grows. At 9dp what resolves is silhouette size and position, not detail.
> * **`Infinity` and `FocusLandscape` are deliberately different tiles.** The subject scale ends in
>   the horizon (it is a subject ramp); the focus-distance scale ends in ∞ (it is a numeric scale).
>   An earlier pass used `Infinity` for both, which left `FocusLandscape` dead — caught by a
>   reachability check, not by eye.
> * **The QUARK acquisition progress bar was built from `█`/`░` block characters** — a bar whose
>   segment shape, width and gap were all decided by the fallback font. It is `SegmentedGauge` now,
>   the house renderer the Vitality panel and SIGNAL's link gauges already share.
> * **`SegmentedGauge` gained `trailingGlyph`** so the POWER gauge's charging bolt is the gauge's own
>   status mark rather than a `" ⚡"` concatenated into the value *string*.
> * **One mark was NOT converted, on purpose.** `"Source: HuggingFace → google/gemma-4-E2B-it"` is
>   prose, not a control. It became `//`, the separator the house microcopy already uses everywhere.
>   An icon there would have been wrong; the arrow was merely fragile.
> * **Bracket pairs stay text.** `"[●] $status"` and AUDIO's `"[RECORDER ●]"` keep their brackets as
>   characters — the pair IS the house state/selection affordance — and only the fill mark inside
>   became drawn. AUDIO's tab needed restructuring for that; the clickable moved up to the wrapping
>   Row so the whole tab is still one target and nothing shrank.
>
> **Verification.** `test` + `assembleDebug` green; **86 unit tests, 0 failures**. Two automated
> checks beyond compiling: every `Glyph` value has a real draw branch and the `when` has **no `else`
> fallthrough** (so no glyph can silently render as nothing), and every declared glyph is reachable
> from a call site. That second check found `FocusLandscape` dead and it was fixed. **One glyph
> remains declared-but-unused: `Shutter`** — pre-existing, because CAM's shutter is a bespoke Canvas
> dial. Flagged, not removed: unlike `ModeToggle` there is no Director ruling retiring it.
>
> **A geometry preview exists, and it is NOT a Compose render.** `comfy/glyph_geometry_preview.py`
> re-plots the same normalised coordinates in PIL at 96/48/20px, which checks the SHAPES (it is what
> caught `Infinity` reading as "oo" rather than a lemniscate — the lobes now overlap). It does not
> prove Compose draws them identically. **The Fold 6 is still the judge**, and the icon-legibility
> check is now meaningful: it tests house art rather than Android's emoji font.
>
> **APPS-GRID ICON PACK — DONE.** The last and largest off-palette surface in the OS.
>
> **What was wrong:** the APPS channel is a launcher, so every cell drew the installed app's OWN icon
> straight from the PackageManager at 40dp — Google's multicoloured art, every vendor's gloss, tiled
> across a phosphor CRT. The glyph sweep had just removed 40 stray marks from the chrome; this was
> hundreds of off-palette pixels per screen sitting right next to them.
>
> **Three tiers, in order of how well each can honour the palette** (`AppCell`, LauncherUi.kt):
> 1. **A themed mark from the new pack**, when the package is recognised — drawn, so it carries the
>    active hue exactly like the rest of the chrome.
> 2. **The app's REAL icon, mapped luminance → active hue**, when it is not. Identical ColorMatrix
>    treatment `QuarkTriggerService` already uses on QUARK's badge, alpha passed through so the icon's
>    own silhouette survives. An unrecognised app stays *recognisable* without one off-palette pixel —
>    which a generic mark for the long tail would have destroyed.
> 3. The registration diamond, only when the PackageManager returns no icon at all.
>
> **The pack:** new `app-shell/AppGlyphs.kt` — 25 marks (Messages, Mail, Contacts, Calls, Camera,
> Gallery, Music, Video, Recorder, Notes, Calendar, Clock, Weather, MapPin, Browser, Store, Calculator,
> Settings, Wallet, Translate, Health, Game, News, Files, Security) plus `appGlyphFor()`.
>
> **Deliberately a SEPARATE enum from `Glyph`.** `Glyph` is the OS's own chrome vocabulary — controls,
> channels, states — and it is held to a rule this pack cannot honour: every value reachable from a
> call site. Which entries of a third-party pack are reachable depends on what is installed on the
> device, so mixing them would have destroyed that audit.
>
> **Matching is on the PACKAGE ID, by substring, not the label.** Labels are localised and change;
> package ids do not. Substring matching also generalises to apps nobody enumerated — any package
> containing "camera" gets the camera mark whether it is Google's, Samsung's or an OEM fork. Rules are
> ordered most-specific-first, because `com.google.android.apps.messaging` contains several keys.
>
> **On ComfyUI, which the Director offered for this.** Not used, and the reasoning is the same one
> recorded for the glyph sweep and accepted then: these must retint live from the active hue, stay
> crisp at 34dp on every density, and hold one stroke weight across the whole set. Diffusion gives
> raster approximations with inconsistent weight, needs a file per density, and would add megabytes to
> a 274MB APK. **`reference/AppIconPackRef.png` was used as FORM reference** — its vocabulary of
> subjects, which is genuinely what it is good for — not as art to import.
>
> **Two collisions caught by the geometry preview, not by eye:** `Settings` drawn as a ringed gear
> read as a SUN at 34dp and collided with `Weather` — it is a bank of faders now, which is the more
> honest metaphor for a field console anyway; and `Notes` and `News` were both "a rectangle full of
> rules" — Notes gained a pencil. Preview: `comfy/app_glyph_preview.py` →
> `renders/icon/app_glyph_preview.png`. As with the chrome glyphs, it re-plots the same normalised
> coordinates in PIL and is **NOT a Compose render**; the Fold 6 is the judge.
>
> **Verification.** `test` + `assembleDebug` green; **86 unit tests, 0 failures**. One build hiccup
> worth knowing: `bundleLibCompileToJarRelease` failed twice with a `FileSystemException` on
> `classes.jar` — a stale Gradle daemon holding a Windows file lock, not a code fault. `./gradlew
> --stop` plus deleting that one intermediate directory cleared it.
>
> **Director actions (Fold 6):** the grid is the thing to look at — confirm recognised apps show the
> themed mark, unrecognised ones show their own silhouette in phosphor rather than vendor colour, and
> that nothing in the tinted tier is unreadable (a very dark icon has little luminance to map, which is
> the failure mode). Report any app whose match is plainly wrong — the rules are heuristic and easy to
> extend once real package ids from the Fold are known.
>
> **Style forks — deferred to data, per Director.** The 320ms state crossfade and the AMBIENT loop
> stay as they are for now; the call comes after **C1's battery number on the Fold 6**, which is the
> harness built to answer exactly this. **Add C1 to the batched test round** — without it this fork
> cannot close and will just roll to the next session again.
>
**Current milestone:** Fold 6 round 2 — the defect round's results are in, and both findings are
**closed**. Hue: confirmed working from both sides and surviving restart. Voice: **never actually
broken** — the Director's "worked once, then stopped" was on-device LLM latency, not a voice fault.
The instrumentation from last round is what made that legible, and it stays in. One real, new defect
came out of the same test and is fixed here: **QUARK-H2 was playing at roughly 0.3x the placeholder's
loudness.** `test` + `assembleDebug` green locally; 86 unit tests, 0 failures.

> **The voice was not broken — recording this so the next session does not go hunting.** The
> AudioTrack use-after-release race fixed last round was a real bug and is worth having fixed, but it
> was **not** the cause of the reported symptom, and this round did not confirm it as one. The actual
> explanation is that on-device LLM inference takes long enough that the speech arrives well after the
> reply reads as finished, so a second line sounds like it never came. No further voice-plumbing
> investigation is warranted on that evidence. **If speech latency becomes the complaint, that is a
> BRAIN latency problem, not a voice one** — look at `QuarkOnDeviceBrain`, not at the TTS path.
>
> **The real defect: output level (FIXED).** QUARK-H2 came out at ~0.3x the Android TTS placeholder.
> Not a routing or stream-volume difference — both engines land on the same output — it is the samples
> themselves: Kokoro renders well below full scale, and `playBlocking` wrote its floats to the track
> verbatim, while Android's TTS does its own levelling on the way out. So `SherpaKokoroVoiceEngine`
> now does the levelling it was not doing, in a new `levelise()` pass.
>
> **Why RMS-targeted and not a fixed multiplier.** A constant gain fixes this one model and breaks on
> the next voice, and leaves loud and quiet lines uneven against each other. Instead: measure the
> clip's RMS, gain toward `TARGET_RMS` (0.14, a normal speech level for float PCM), then clamp so the
> loudest peak still lands under `PEAK_CEILING` (0.97) — so it can never clip, which on a voice reads
> as harsh crackle and would be a worse defect than being quiet. `MAX_GAIN` (8x) stops near-silence —
> a breath, a trailing consonant — being amplified into hiss. A clip already at level skips the pass
> entirely.
>
> **It reports itself, same discipline as last round.** `VoiceEngine` gains `lastLevelInfo`, and the
> LOG line now carries the gain actually applied: `VOICE: QUARK-H2 · TTS_START 412ms · PLAYBACK 1830ms
> · GAIN 4.2x`. So "still too quiet" is answerable with a number instead of another guess — if the
> gain reads near `MAX_GAIN` the ceiling wants raising; if it reads ~1.0x the samples were already hot
> and the problem is elsewhere. Android TTS reports nothing here, correctly — it levels itself.
>
> **Director actions required (Fold 6):**
> 1. Trigger several QUARK lines and judge loudness against the PLACEHOLDER identity (flip it in
>    QUARK's config panel to A/B them back to back). They should now sit at comparable level.
> 2. Listen for clipping or crackle on her louder lines specifically — that is the failure mode this
>    trade-off risks, and it is the one thing worth catching early.
> 3. Read one `VOICE:` LOG line and report the `GAIN` figure. It says how much headroom the fix is
>    actually using.
>
> **Art track — THINKING plate DONE and exported.** Separate track, full detail in
> `art/quark-avatar/PRODUCTION_LOG.md` Phase 25. SCAN *is* the THINKING state and its shipped prompt
> literally said "brows a fraction drawn in", so this was a revision of that plate, not a new state.
> **Director picked candidate B at denoise 0.30** — d42 and d52 were rejected as "a villain smirk".
> Exported to `art/quark-avatar/export/state/scan_keyed.png`; the furrowed plate is recoverable from
> commit `bf51aac`. Candidate C (tongue against the cheek) is a **negative result** — three renders
> across two prompt formulations produced no visible change; it needs a different tool, not a higher
> denoise. Two things worth carrying forward: the **shared crop box was undocumented and is now
> recovered** (`--keep-base --box=121,40,900,996`, verified at IoU 0.9989 against the shipped set —
> any future state plate must use it), and the neck-glow concern flagged last round **was measured
> and did not hold**, so no re-render round was spent on it.
>
> **Correction, and the work it turned into.** This log said last round that the keyed plates were
> "not referenced from any Kotlin or Gradle file yet". **That was wrong** — it came from grepping for
> `keyed`, and the installed copies are RENAMED: `quark-avatar/src/main/res/drawable-nodpi/`
> `quark_state_*.png` (bust) and `quark_body_*.png` (body), referenced from `QuarkState.kt:59-73`.
> The plates ship. So the export alone changed nothing on device, and the work was finished properly:
>
> * **Bust set:** the new `scan_keyed.png` copied through to `quark_state_scan.png` — the step that
>   was actually missing. Registration held: scan/idle silhouette IoU **0.9970**.
> * **Body set — which is the DEFAULT presentation** (PRODUCTION_LOG Phase 18), and still carried the
>   furrowed SCAN. Re-rendered from `QUARK_HOLOGRAM_FRONT.png` with the same `think_b` prompt at
>   denoise 0.30 (the state prompts name the face and the accent glow, never the framing, which is
>   why they transfer across framings), then re-keyed through `body_state_key.py`. Shared box came
>   back **(227, 26, 793, 1024) → 566×998**, identical to the installed set, so registration is
>   unchanged; residual spill **0.000%** on all four; scan/idle IoU **0.9958**.
> * **Verified in the APK, not assumed:** both `quark_state_scan.png` and `quark_body_scan.png` are
>   present inside `app-debug.apk` and byte-identical (md5) to the source files. Worth checking
>   because the rebuilt APK came out the same byte size as the previous one — a coincidence of PNG
>   compression, not a stale package.
>
> Sheets: `renders/state/state_set_after_thinking.png` (bust) and `body_set_after_thinking.png` (body).
> The furrow is gone from both sets and SCAN still reads apart from IDLE and HAPPY in both.
>
> **Core Apps Polish Pass leftovers — the off-device half is done; the rest genuinely needs the
> Fold 6.** Of the three outstanding items, two are visual/behavioural judgements that only hardware
> can settle (icon legibility through the live AGSL CRT shader; SIGNAL decoding against a loaded
> on-device brain). What could be checked statically was:
>
> * **Glyph completeness — PASS.** All **42** `Glyph` values have a real draw branch in
>   `QuantumIcon`, and the `when` has **no `else` fallthrough** — so no glyph can silently render as
>   nothing. That is the one legibility failure mode provable without a screen; the rest is eyes.
> * **Idle-redraw audit — two real violations found, in FILES.** Repo-wide sweep for
>   `rememberInfiniteTransition` / `infiniteRepeatable` / `withFrameNanos` / `while (true)`. Almost
>   everything is correctly gated — `QuarkMascot`'s per-posture transitions exist only while that
>   posture is active, `PulseDot` is a bounded one-shot decay, `BeaconFlag`'s blink is mounted only
>   while Beacon is on, AUDIO's vinyl spin only while playing. **But `FileExplorerViewModel` has
>   two unconditional `viewModelScope` loops:**
>   * `startUptimeClock()` (`:385`) ticks **every 1s** and writes a Compose state — a 1 Hz
>     recomposition for as long as FILES is alive, at rest.
>   * `monitorBattery()`'s core-temperature block (`:414`) ticks **every 8s** — and it is
>     `35 + Random.nextInt(5)`, i.e. **fabricated telemetry**, commented "to make it dynamic and
>     rustic". That contradicts B4's whole direction (QUARK reads the real unit) and COMMS' own rule
>     that satellite links are "a static seeded snapshot, not a ticking while(true) fake-drift loop".
>
>   **Both flagged, neither fixed** — per the standing "flag, don't silently lock" rule. The uptime
>   tick is a genuine design fork (a clock arguably *should* tick; the house rule says static at
>   rest), and the fake temperature is a behaviour change in a module this round was not scoped to.
>   Director's call on both.
>
> **Disk — DONE. 2.9 GB free → 15.66 GB free, 12.76 GB reclaimed.** The machine was at 2.9 GB of
> 921 GB. The emulator was running and holding its images open, so it was stopped first (`adb emu
> kill`); it is down and `emulator -list-avds` confirms the remaining AVD is intact afterwards.
>
> * **qcow2 compaction — 5.04 GB** (`userdata-qemu.img.qcow2`, 13.90 → 8.86 GB). This is the answer
>   to the Director's actual question, "can the cache generated from usage be compressed": **yes.**
>   The file was 14 GB backing a 10 GB virtual disk — bigger than the disk it represents — because a
>   qcow2 never returns freed clusters on its own and it was also carrying an internal `default_boot`
>   snapshot. Dropped the internal snapshot, then `qemu-img convert -O qcow2 -B userdata-qemu.img` to
>   rewrite it compactly with the backing chain preserved. Verified before swapping: `qemu-img check`
>   clean, `corrupt: false`, virtual size and backing file both unchanged. No data loss — every app
>   and all state in the emulator is still there.
> * **Quick-boot snapshot — 4.03 GB** (`snapshots/default_boot/`, mostly a 4 GB `ram.img`). Pure
>   cache; regenerates on next boot. **Cost: the next emulator start is a slow cold boot.**
> * **Unused `Elona_arm64` AVD + its android-35 arm64 system image — 3.78 GB.** Director-approved.
>   It had never been booted (1 file, 0 MB of its own) and was the only referrer of that image;
>   `Pixel_10a` uses android-37.1 x86_64 and is untouched.
>
> **Where the remaining space actually is, so nobody re-runs this expecting more:** the compacted
> image reports **88.55% allocated** — those 8.9 GB are genuine data inside the emulator, not slack.
> Compaction cannot free them; only a userdata wipe can, and the Director declined that (it would
> destroy every app installed in the emulator). **Repeat this maintenance after heavy emulator use,
> not before.** Repo `build/` output (~0.75 GB) was deliberately left alone — it is the offline build
> cache that makes local `assembleDebug` fast, and it costs less than it saves.

---

## ▶ Prior milestone (Fold 6 round 2 — Kokoro volume, THINKING plate, disk reclaim)
**Current milestone:** Fold 6 defect round — two findings from the Core Apps Polish Pass sideload
test. Finding 1 (QUARK's phosphor switch not reaching the docked modules) is **root-caused and
fixed**. Finding 2 (QUARK's voice worked once, then stopped) is **not root-caused** — it could not
be, from the code alone — so this round makes it self-report and fixes the one defect in that
pipeline that is provable by inspection. **Local `gradle` now works on this machine** (see Build
reality below — a real change from every prior session): `test` + `assembleDebug` both green,
86 unit tests, 0 failures. Still compile-verified only; the Fold 6 pass is what closes this.

> **Finding 1 — QUARK's hue switch (FIXED).** Director's test: cycling Phosphor from the Vitality
> panel recolored everything; cycling it from QUARK recolored QUARK and the launcher but left the
> eight docked modules on the old hue.
>
> **Root cause, confirmed by code read:** `QuarkParser.railCyclePhosphor()` (`core/QuantumState.kt:891`)
> mutates the ENGINE directly and dead-ends there. `PhosphorHueRuntime` — the process-wide source of
> truth the polish pass introduced, which the docked modules actually collect — was only ever written
> by `QuantumRuntime.cyclePhosphorHue()`, i.e. the Vitality-panel path, by hand. That asymmetry is
> exactly the reported symptom. Three more call sites had the same bypass: QUARK's spoken/typed hue
> commands (`QuantumState.kt:986-989` "go amber/cyan/green", and `:1048`). As a side effect none of
> them persisted either — a QUARK-set hue died on restart.
>
> **Why it was not fixed at the call sites:** `QuarkParser` lives in `:core`, which is deliberately
> Android-free; `PhosphorHueRuntime.setHue()` needs a `Context` for the durable store. `:core` cannot
> reach it and should not.
>
> **Fix:** the bridge in `QuantumRuntime` is now genuinely bidirectional — a second collector observes
> `engine.masterState.map { activeHue }.distinctUntilChanged()` and mirrors OUT to `PhosphorHueRuntime`.
> Observing the engine instead of patching call sites closes all four bypasses at once, plus any
> future one, and gets QUARK-set hues persisted for free. No loop: `setHue()` early-returns when
> unchanged and the inbound collector guards on the engine's current value, so each direction stops
> the moment the two agree. `cyclePhosphorHue()`'s existing explicit mirror is left in place —
> redundant with the observer but idempotent, and the Vitality path is the one already hardware-
> confirmed, so it is deliberately untouched.
>
> **Finding 2 — QUARK's voice (INSTRUMENTED + one real fix; NOT yet root-caused).** Director's test:
> after importing the voice package, exactly one line came out in the real Kokoro voice; nothing
> correct after that.
>
> **The honest finding, and the reason this round does not claim a fix:** that pipeline had TWO silent
> failure paths and neither left any evidence — `speak()`'s `if (!isReady) { onDone(); return }` mute
> bail, and a blanket `catch (_: Throwable) {}` around synthesis. The LOG line printed timings only, on
> the paths that reached `onDone`, and never named the backend. So a silent H2, a missing engine, and a
> healthy fall-back to Android TTS were **indistinguishable** — in the LOG, on screen, and by ear. The
> debug panel's `MODEL: READY` row made it worse: it reports FILES ON DISK, not the running engine, so
> it reads READY in every one of those cases. There are at least four candidate causes and the build
> could not tell them apart. Per the standing "verify with a decisive test, don't blind-fix" rule, the
> instrument comes first.
>
> **What is now reported** (`VoiceEngine` gains `engineLabel` + `lastFault`; both engines implement them):
> * `VOICE: QUARK-H2 · TTS_START 412ms · PLAYBACK 1830ms` — healthy, and names the backend.
> * `VOICE: QUARK-H2 SILENT // <reason>` — `onStart` never fired, so not one sample reached the
>   speaker. The reason is the engine's own: `SYNTH FAILED // <exception>`, `SYNTH RETURNED 0 SAMPLES`,
>   `PLAYBACK FAILED // <exception>`.
> * `VOICE: QUARK-H2 UNAVAILABLE // ENGINE INIT FAILED // UnsatisfiedLinkError: …` — the sherpa JNI
>   libs are not in the APK. Or `MODEL INCOMPLETE // <files>` / `VOICES PATCH FAILED`.
> * `VOICE: PLACEHOLDER · …` — Android TTS is speaking, i.e. `buildVoiceEngine()` fell back. On its own
>   that line is the answer.
> * `VOICE: NO ENGINE // LINE DROPPED` — no engine object at all.
>
> Plus a live **ENGINE** row in QUARK's config panel (`QUARK-H2 · READY` / `· LOADING` / `· DOWN` with
> the reason beneath, `--warn` red when down), sourced from the running engine's `readyState` — not
> from disk like the `MODEL` row above it. Answers "which voice is this" without scrolling the LOG.
>
> **The one defect fixed outright** (provable by inspection, no device needed): `SherpaKokoroVoiceEngine`
> had a **use-after-release race on its AudioTrack**. `stop()` ran `pause(); flush(); release()` from
> the MAIN thread — `QuantumRuntime.stopCurrentSpeech()` calls it on every QUARK close/STOW — while the
> WORKER thread could still be inside `playBlocking`'s write loop or its `playbackHeadPosition` poll,
> which then calls `stop()`/`release()` on the same track again. A double free plus a use-after-release,
> and every resulting exception was swallowed by the blanket catch. Fixed by ownership: the main thread
> now only signals (`currentId`) and pauses+flushes (which is all stopping needs to achieve — audio goes
> quiet immediately); creation, use and destruction all stay on the worker thread, with teardown moved
> into a `finally` so a throw can never leak a track either. One owner, no race. **Whether this is THE
> cause of the Fold 6 symptom is exactly what the next test answers** — it is a real bug on the stow
> path, and stow-then-speak-again matches the report, but that is a hypothesis, not a confirmation.
>
> **Build reality — changed, and worth keeping:** local Gradle works on the Director's Windows machine
> with **`JAVA_HOME=C:\Program Files\AdoptOpenJDK\jdk-17.0.0.20-hotspot`**. The trap that made every
> prior session give up: Android Studio's bundled JBR is **Java 25**, which Gradle 8.9 cannot run on —
> it fails with a bare, locale-garbled `What went wrong: 25.0.2` that reads like nothing at all. Use
> the JDK 17 above, not the JBR. Deliberately NOT pinned in `gradle.properties` (it is machine-specific
> and CI sets its own). Run:
> `JAVA_HOME="/c/Program Files/AdoptOpenJDK/jdk-17.0.0.20-hotspot" ./gradlew --offline test assembleDebug`
>
> **Verification status:** `test` + `assembleDebug` green locally; 86 unit tests, 0 failures; the two
> compiler warnings are pre-existing (`LocalLifecycleOwner` deprecation ×2, a Kotlin `Object` hint).
> No new test covers the hue bridge — it is Android-side wiring in `:app` (StateFlow collectors over a
> live engine), not `:core` logic, so a unit test would only assert the mock, not the fix. Flagged
> rather than faked.
>
> **Director actions required (Fold 6):**
> 1. **Hue — the actual fix under test.** From QUARK's rail, cycle PHOSPHOR. Without force-closing,
>    open each docked module and confirm it is on the NEW hue. Then try QUARK by voice/text — "go
>    amber" — same check (that path was broken too and is fixed by the same observer). Then restart
>    the app and confirm the QUARK-set hue SURVIVED, which it previously did not.
> 2. **Hue — regression check on the path that already worked.** Cycle from the Vitality panel and
>    from RADIO's Vitality console; confirm both still propagate everywhere. Watch for any flicker or
>    double-step, which would be the two observers fighting (they should not — both are guarded).
> 3. **Voice — read the LOG, this is the whole point of the round.** Trigger several QUARK lines,
>    then open the LOG channel and read the `VOICE:` lines. **Report them verbatim** — they name the
>    cause directly and are the input to the next session.
> 4. **Voice — reproduce the exact reported sequence.** Open QUARK, let one line speak, STOW
>    mid-sentence, reopen, trigger another line. That is the AudioTrack race path; if the second line
>    now speaks correctly, the fix landed. If it does not, the LOG line says why instead of going
>    quiet.
> 5. **Voice — check the new ENGINE row** in QUARK's config panel and report what it says. If it reads
>    `PLACEHOLDER` at any point, that alone is the answer and no further digging is needed.
>
> **Deliberately NOT done this round:** the polish pass's five outstanding Fold 6 items (icon legibility
> at 12–20dp, idle-redraw profiling, SIGNAL decode against a loaded brain) are unchanged and still
> outstanding — they ride along in this APK to look at, but no code was written for them, so a
> regression here is attributable to this diff alone.

---

## ▶ Prior milestone (Core Apps Polish Pass — full detail below)
**Current milestone:** Core Apps Polish Pass Task Brief v1.0 (`docs/QuantumOS-Core-Apps-Polish-Pass-
Task-Brief-v1_0.md`) — three deferred-but-decided gaps closed across the eight core instruments:
house line-icons (decision 60), phosphor-hue live sync, and SIGNAL's decoder wired to the now-
production `AiAssistBridge` (decision 91's fast-follow). **CI is green** (run #114, after one fix-up
round) — unit tests, debug APK, and the signed release APK all built successfully; this session's own
`gradle` still could not resolve the AGP plugin locally (same "no network path to Google's Maven"
wall the prior QUARK Brain Promotion session hit — see that session's "Build reality" note below,
unchanged), so CI was genuinely the first compiler this code ever saw. **CI round 1 failed**
(`:config:compileDebugKotlin` — `Unresolved reference 'width'` — `ConfigScreen.kt`'s new icon row and
`SignalScreen.kt`'s new icon rows both used `Modifier.width()` without importing
`androidx.compose.foundation.layout.width`); fixed and **CI round 2 (run #114) is green**. This is
compile-verified, not on-device-verified — the acceptance criteria below still need the Fold 6 pass.

> **What changed — Item 1 (house line-icons):** new `Glyph` enum + `QuantumIcon(glyph, tint, size)`
> composable in `app-shell/QuantumIcons.kt` — Canvas/Path line-icons in the same stroke discipline as
> the launcher's pre-existing `InstrumentIcon` working set (not reused/moved — that set covers the
> eight instrument-tile glyphs, a separate, already-correct inventory the brief's §2 list doesn't
> include). ~35 glyphs cover every §2 inventory slot plus every *actual* stock-Material-icon usage
> found during the pass (see flag below — several §2 slots were already glyph-free text, not stock
> icons; several *un-listed* slots WERE stock icons). Wired into: the shared `NameplateHeader`'s new
> `BackHomeAffordance` composable (replacing eight modules' identical hand-rolled "◄ HOME" `Text` —
> comms/files/audio/config/optics/radio/signal/nav all now call the one shared composable) +
> `ChannelStrip`'s HOME/APPS/STATUS/LOG icons; the Vitality panel's `ActionCell` (Stealth/Phosphor/
> Beacon/Lock) and QUARK's `CommandRail` (all six buttons); COMMS' channel row; FILES' tab strip +
> explorer row icons (+ the four seeded category folders get distinct glyphs) + send buttons; AUDIO's
> transport controls + Mic; RADIO's Vitality console (Close/Stealth/Phosphor) + band selector + preset
> lock badge; SIGNAL's four gauges + RUN SCAN; CONFIG's three settings rows; MAPS' preset chips +
> locate control. **Flag per brief §7:** CAM's shutter was already a bespoke Canvas dial (original,
> themed, no stock icon — left as-is, it already meets the house-style bar); CAM's "PHOTO/VIDEO mode
> toggle" does not exist in the current Optics module (photo-only, no video capture mode anywhere in
> the code) — nothing to reskin, and inventing the toggle itself is out of this brief's scope. Also
> found and fixed several stock-icon slots the brief's own §2 inventory did NOT list: FILES' internal
> tab icons (Folder/Terminal/Psychology/Radio) and Send buttons (chat + terminal), AUDIO's Play/Pause/
> Stop/Mic, RADIO's VitalityConsole Close/Visibility/ColorLens + the preset Lock badge.
>
> **What changed — Item 2 (phosphor-hue live sync):** new `PhosphorHueRuntime` object
> (`app-shell/PhosphorHueRuntime.kt`) — the one process-wide `StateFlow<PhosphorHue>`, backed by the
> existing `SettingsStore`. This is the actual fix for the brief's "single source of truth" ask: seven
> of the eight docked modules (all but CONFIG) turned out to hold their own independent, unsynced,
> always-GREEN `remember { mutableStateOf(PhosphorHue.GREEN) }` (or ViewModel-local equivalent) —
> confirmed by direct code read, not assumed. All eight docked modules + CONFIG now read/cycle this
> one object directly (all modules are `com.android.library` inside the single `com.quantumos.shell`
> application — same process — confirmed via every module's `build.gradle.kts`, so a plain shared
> `StateFlow` genuinely propagates live across whichever Activities are on the back stack, no IPC
> needed). `QuantumRuntime` (`:app`) bridges bidirectionally so the launcher engine's own
> `environment.activeHue` (still the field every existing UI read/animation depends on) and
> `PhosphorHueRuntime` can never drift: `cyclePhosphorHue()` still fires through `engine.
> cyclePhosphorHue()` first (so the sweep cue + LOG line are unchanged) then mirrors the result into
> `PhosphorHueRuntime`; a new `startPhosphorHueObserver()` app-scoped collector applies any EXTERNAL
> change (from CONFIG or any docked module) back into the engine immediately, replacing the old
> ON_RESUME-only `resyncPersistedSettings()` phosphor branch (removed — now redundant; region/boot-pace
> resync there is untouched). `ConfigViewModel`'s own hue `MutableStateFlow` (the exact "two
> independent toggles" drift risk the brief's §3/acceptance §4 named) is deleted outright; it now
> delegates straight to `PhosphorHueRuntime`. `PhosphorHue.next()` promoted from a private extension
> in `:nav` into `:core` (`QuantumState.kt`, next to the enum) as the one shared cycle-order
> definition; the engine's own `cyclePhosphorHue()` now calls it too instead of duplicating the
> `when`. `NavViewModel`'s hue field/`cyclePhosphor()` removed (it's a plain `ViewModel`, no `Context`
> for the durable store) — `NavActivity` now reads/cycles `PhosphorHueRuntime` directly, same pattern
> as radio/audio/comms/signal's Activities; FILES keeps its existing `viewModel.activeHue` Compose-
> state property (external call-site shape unchanged) but it's now driven by a `PhosphorHueRuntime`
> collector in `init{}` instead of being the source of truth itself.
>
> **What changed — Item 3 (SIGNAL decoder → production brain):** `SignalViewModel.runDecode()` now
> calls `QuarkBrainProvider.bridge(application).ask(...)` (added `implementation(project(":quark-
> brain"))` to `signal/build.gradle.kts`) instead of the local `FieldDecoder.decode()` heuristic —
> exact same pattern FILES already proved (`AiAssistResult.Answer`/`Unavailable` mapped into the
> unchanged `FieldDecodeResult` shape SIGNAL's UI already renders, zero UI changes). `Answer` → a new
> `FieldSignalFormat.AI` result tag (added to the enum, `FieldDecoder.kt`'s exhaustive `decodeAs` `when`
> updated for it, never actually reached from that path); `Unavailable` → `"LINK UNAVAILABLE // ${reason}"`
> at `success=false`, reusing `QuarkAiAssistBridge`'s own existing first-run/no-network/loading reason
> strings verbatim — the same honest degrade QUARK's brain already gives everywhere else, framed as a
> link-status line, never a silent failure or crash. RUN SCAN / the stepped "RESOLVING PAYLOAD…" beat /
> the RUN DECODE trigger shape are all untouched (backend swap only, per brief §4). `core/FieldDecoder.kt`
> itself (the pure offline Base64/Hex/Morse/ROT13 heuristic) is left in place, still unit-tested — it's
> real, useful, tested logic, just no longer SIGNAL's primary path; deleting it wasn't asked for.
>
> **Acceptance criteria (brief §6), self-assessed — CI-confirmed for anything a compiler can prove;
> the Fold 6 pass is still required for anything visual/behavioral:**
> 1. ✅ by code read — zero `Icons.*`/Material-icon imports remain anywhere in the repo (repo-wide grep,
>    confirmed after the pass); every §2 slot now renders a `QuantumIcon` or was already icon-free text.
> 2. ⏳ Geometry is deliberately simple/high-contrast at small sizes (12–20dp command-rail/gauge range)
>    but has never rendered on a real screen or the AGSL CRT shader — this is the headline on-device
>    check, flagged for the Director explicitly, not assumed.
> 3. ⏳ Live-sync logic is in place, compiles, and is code-reviewed (see above) but needs the Fold 6 to
>    prove hue changed in CONFIG/a docked module actually repaints another already-open module live.
> 4. ✅ by construction — `ConfigViewModel.phosphorHue` and the Vitality panel's `cyclePhosphorHue()`
>    both resolve to the same `PhosphorHueRuntime` object; no second `MutableStateFlow` remains.
> 5. ⏳ Backend call is real (`QuarkBrainProvider.bridge(...).ask(...)`, no stub) and compiles, but needs
>    a loaded on-device model to actually observe a non-`Unavailable` decode in a production build.
> 6. ✅ by code read — `Unavailable` maps to an honest `"LINK UNAVAILABLE // <reason>"` line with
>    `success=false`, never a thrown exception or a blank/frozen state.
> 7. ✅ by construction — no new `while(true)`/timer/poll anywhere in this diff; `PhosphorHueRuntime` is
>    StateFlow-collected (event-driven), icons are static Canvas draws (redraw only on recomposition
>    from an actual state change, same discipline as `InstrumentIcon`).
> 8. ✅ **CI green** — run #114 (`https://github.com/KMS-UX/QuantumLauncher/actions/runs/29792271765`):
>    unit tests pass, debug APK built, signed release APK built. Round 1 (run #113) failed on a missing
>    import (see above); round 2 is clean.
>
> **Director actions required (Fold 6) — this entire pass is unconfirmed until these run:**
> 1. **Push this branch and watch CI first** — local `gradle :core:test` still can't even resolve the
>    root build's AGP plugin in this cloud container (confirmed again this session, same wall as
>    QUARK Brain Promotion). Do not sideload before CI is green.
> 2. Read every replaced icon slot at its real deployed size (command rail ~16dp, SIGNAL gauges ~16dp,
>    channel strip ~12dp) across all three hues — confirm legibility, not just "something renders."
> 3. From HOME's Vitality panel, cycle Phosphor, then open each of the eight docked modules WITHOUT
>    force-closing the app between them — confirm each already-open module's chrome recolors live.
>    Then reverse: cycle from inside a docked module (e.g. RADIO's Vitality console), confirm HOME +
>    QUARK + every other open module follow, and CONFIG's own row shows the new hue on next visit.
> 4. In SIGNAL, run a decode with the on-device brain NOT yet acquired — confirm the "LINK UNAVAILABLE"
>    line reads honest and in-character, not raw/technical. Then acquire the brain (via the QUARK
>    Assistant View's existing panel) and re-run a decode — confirm a real, non-canned response.
> 5. Profile idle draw (the House Style "zero idle redraw" rule) on at least one screen with several
>    new icons visible at rest — confirm nothing added a redraw loop.
>
> **Known follow-ups flagged, not fixed here (out of scope, noted per SESSION-PLAYBOOK's "flag,
> don't silently lock" rule):** CAM has no PHOTO/VIDEO mode at all (see flag above) — a real feature
> gap, not an icon gap; belongs to a future CAM-scoped brief, not this polish pass. The pixel-level
> icon masters + Atom-Lockup app badge (decision 60's other deferred half) remain a later identity
> pass, explicitly out of scope per brief §5.

---

## ▶ Prior milestone (QUARK Brain Promotion — see below for full detail)
**Current milestone:** QUARK Brain Promotion Task Brief v1.0 (`docs/QuantumOS-QUARK-Brain-Promotion-
Task-Brief-v1_0.md`) — wiring, not invention: the already-hardware-confirmed on-device brain (Phase
1) and voice pipeline (Phase 2a/2b) are promoted from behind the triple-tap debug toggle into the
default production path, with the old toggle kept alive as a hidden kill switch. **CI compile could
not be verified locally this session** — see "Build reality" below — so this is unusually important
to catch on the next CI push and this entry is self-assessed, not CI-confirmed, at write time.

> **Build reality this session:** the cloud container had no network path to Google's Maven /
> the Android Gradle Plugin repository at all (`gradle :core:test` failed at plugin resolution,
> root `build.gradle.kts` line 8, before reaching any module) — a harder version of the documented
> "no Android SDK in this cloud session" limitation every prior session banked around. Unlike prior
> sessions, not even the pure-JVM `:core` module's own tests could be run locally this time, because
> Gradle must resolve the whole build's plugin classpath (declared once at the root) before running
> any task, Android modules included. **Every change below is unverified by a build — CI on push is
> the first real compiler run.** Treat this session's self-assessment with proportionally more
> caution than usual until CI reports back.

> **What changed — the extraction (deliverable #1, decision 88):** `QuarkOnDeviceBrain` (+
> `BrainReadyState`/`QuarkModelConfig`) moved out of `:app`'s `com.quantumos.shell.ai` into a new
> library module, **`:quark-brain`** (`com.quantumos.quarkbrain`), depending only on `:core` — the
> exact "extracted into a module the docked apps can depend on" step the Core Apps Fix-Pass's own
> `AiAssistBridge` placeholder comment named as the eventual fix, now done because `:app` depends on
> `:files`/`:comms` (to launch their Activities by class reference) and the reverse is impossible.
> New in `:quark-brain`: `QuarkAiAssistBridge` (the real, interface-unchanged `AiAssistBridge` impl —
> loads the model if present-but-unloaded, never triggers a download on a bare `ask()` — acquiring
> 2.6 GB is an explicit consenting action that belongs to the Assistant View only) and
> `QuarkBrainProvider` (the one process-wide singleton owning both the brain and the bridge, so
> `:app`'s `QuantumRuntime` and `:files`' `FileExplorerViewModel` read/drive the *same* brain
> instance, not private copies — same "fix once in the shared module" pattern as every prior docking
> session). `FileExplorerViewModel`'s `aiAssistBridge` default arg now resolves
> `QuarkBrainProvider.bridge(application)` instead of `NotYetWiredAiAssistBridge` — FILES' "DECRYPT
> AI" and QUARK co-pilot chat light up for free, no per-screen change beyond the one default-arg swap
> the fix-pass's own comment promised. COMMS was checked (Explore-grep) and never actually called
> `AiAssistBridge` in code despite its fix-report's wording — nothing to wire there.

> **What changed — production routing (deliverables #2/#3/#6, `QuarkAssistantActivity`/
> `QuantumRuntime`):** the triple-tap-title gesture is retained but its meaning inverted — it now
> reveals a hidden **diagnostics panel** (brain/voice status, voice-identity + model-import controls)
> rather than gating whether the real brain is reachable at all. Free-text entry routes to the
> on-device brain by default (Scan holds for the real `reply()` call, same as Phase 1's own proven
> beat — deliverable #6 was already correct, just gated). A new `QuantumRuntime.killSwitchActive`
> flag (toggled from inside the diagnostics panel, `// FALLBACK: SCRIPTED (KILL-SWITCH)`, rendered in
> `--warn` when engaged) is the brief §4 rollback path: forces free-text back onto
> `QuarkParser.parseInput` (the Scripted-Line Library) even with a healthy, loaded brain. Not
> persisted across process death — deliberate, matching every other debug-scaffolding flag in this
> repo, so a fresh process always tries the real brain again unless re-engaged. The six-action command
> rail is untouched (deterministic device actions, explicitly out of this brief's scope).

> **What changed — voice (deliverable #4):** `QuantumRuntime.voiceEnabled` now defaults `true` (was
> `false`, manual-toggle-only) and is built + warmed eagerly in `boot()` rather than waiting for a
> tap; `voiceIdentity` now defaults `QUARK_H2` (was `PLACEHOLDER`) — her Phase-2b-locked voice is the
> production preference. Both changes are inert if the Fold 6's H2 model was never (re-)imported this
> session (which it wasn't — no device here): `buildVoiceEngine()`'s existing fallback logic already
> auto-degrades to the Android-TTS `PLACEHOLDER` engine whenever `SherpaKokoroVoiceEngine.isSupported()`
> is false, so voice still fires on every real reply either way, just possibly in the placeholder
> timbre until the Director re-imports the H2 tarball on this specific installed build (voice-model
> state is on-device storage, not something a debug toggle or this code change can carry over).
> Stealth mute (decision 38) and the kill switch are unchanged/independent — engaging the kill switch
> does not also mute voice; the scripted rollback lines deserve to be heard too.

> **What changed — first-run acquisition UX (deliverable #5, §3):** `ModelAcquisitionPanel` now shows
> automatically whenever the brain isn't loaded and the kill switch isn't engaged (was: debug-mode-
> gated only), with consent-forward copy ("ACQUIRING QUARK", "NOTHING DOWNLOADS WITHOUT YOUR TAP") and
> a new **CONTINUE OFFLINE (LIMITED)** action. Choosing it (or hitting NO NETWORK/an acquisition
> error) engages the kill switch and calls a new `QuarkParser.speakOfflineFallback()` — an honest,
> in-character line pulled from the **already-banked** `FALLBACK` intent variants ("I'm running on
> script today…"), not invented inline (anti-pattern the SESSION-PLAYBOOK calls out by name). New
> core unit test `speakOfflineFallback_firesBankedFallbackLine_notCrisis` covers it. "Fires once, on
> first invocation" (brief's literal wording) is honored per-process, not per-install: once the model
> loads, it stays loaded and the panel doesn't reappear for the rest of that process's lifetime,
> exactly like Phase 1's original auto-load behavior — reloading after a genuine process death is
> normal Android app lifecycle, not something to hide or work around, and is flagged as a judgment
> call below rather than silently assumed acceptable.

> **What did NOT change:** the `:core` `AiAssistBridge`/`AiAssistResult`/`NotYetWiredAiAssistBridge`
> interface shape (decision 88's own requirement) — only doc comments updated to point at the real
> implementation. The Scripted-Line Library content itself — untouched; it's now reachable as a
> fallback via the kill switch and the offline-continue path, exactly decision 58's own stated intent
> ("scripted lines retire when her LLM brain arrives"), but no lines were added/edited. SIGNAL/CONFIG —
> untouched, per brief §0. Phase 3 command execution — untouched, per brief §0 (the six-action rail
> stays scripted/deterministic).

> **Acceptance criteria (brief §5), self-assessed — CANNOT be confirmed without CI + the Fold 6:**
> 1. ⏳ Structurally true (brain is the default free-text path from HOME's floating trigger and from
>    inside any docked app, since the trigger is the same system-wide overlay service everywhere) —
>    but "produces real LLM replies" needs an actual device + actual model weights to prove.
> 2. ⏳ Not re-run — no device, no loaded model in this session. The persona system prompt itself is
>    byte-for-byte unchanged from the already-jailbreak-tested Phase 1 version (moved, not edited).
> 3. ⏳ Voice-on-real-replies wiring is in place (see above) and Stealth-mute logic is untouched from
>    its already-confirmed Phase 2b state — needs a live TTS_START/PLAYBACK log line to actually prove.
> 4. ⏳ Code-reviewed against the exact §3 wording (consent-forward copy, fires-once-per-process,
>    honest offline fallback via the banked FALLBACK line) — needs on-device eyes to confirm it reads
>    right, not just that the logic is present.
> 5. ✅ by construction — no new `while(true)`/timer poll anywhere in this session's diff; the voice
>    engine's eager boot-time build is a one-shot call, not a loop, and the auto-load `LaunchedEffect`s
>    are keyed (`Unit`/`brainReadyState`), not unconditional recomposition-time work.
> 6. ⏳ CI status genuinely unknown until the next push — see "Build reality" above. Kill switch path
>    (deliverable #3) is code-reviewed present and load-bearing (`!killSwitchActive` gates both the
>    acquisition-panel bypass and the free-text routing) but not yet exercised.
> 7. ⏳ Not re-measurable without the Fold 6; nothing in this session's changes should affect inference
>    latency itself (same `Engine`/`Conversation` call, same `Backend.CPU()`), only when it's reached.

> **Director actions required (Fold 6) — this entire milestone is unconfirmed until these run:**
> 1. **Push this branch and watch CI first** — unlike every prior session, this one could not
>    self-check `gradle test`/`assembleDebug` at all locally (see "Build reality"). Do not sideload
>    before CI is green.
> 2. Fresh install (or clear app data) so the first-run path is genuinely first-run. Tap the floating
>    QUARK trigger from HOME with **no debug flag set** — confirm the ACQUIRING QUARK panel appears
>    automatically (not hidden behind triple-tap) if weights aren't already on this install.
> 3. Acquire weights (PICK FILE/IMPORT FILE — same mechanism as Phase 1) and confirm the panel clears
>    itself and the conversation view appears once loaded, with no further gating.
> 4. From HOME and from at least two docked apps (e.g. FILES, AUDIO), tap the floating trigger and
>    send a real message — confirm a real (non-scripted) reply, and re-run the decision 73a jailbreak
>    check end-to-end through this path.
> 5. Confirm voice speaks the reply by default (no toggle needed) and that Stealth still mutes it;
>    check the LOG channel's `VOICE: TTS_START/PLAYBACK` line.
> 6. Triple-tap the QUARK title → confirm the diagnostics panel appears (brain/voice status, the new
>    `// FALLBACK` row) and toggling it routes free text back to scripted replies immediately — this
>    IS the brief's required rollback rehearsal (decision 61a discipline), do not skip it.
> 7. In FILES, try `decrypt <file>` and `quark <question>` from the terminal — confirm both now return
>    a real answer (or a clear, non-crashing Unavailable reason if the brain isn't loaded in that
>    process yet) instead of the old static "AI BRIDGE NOT YET WIRED" text.
> 8. Report the Phase-1-style data points again from inside the shared app shell (latency, thermal,
>    persona jailbreak result) since decision 73's original numbers predate docking into it (brief §5.7).

> **Judgment calls flagged for the Director:**
> - **Module extraction (`:quark-brain`) vs. a lighter-weight fix.** The brief's literal wording says
>   "in `:core`" for the real bridge; `:core` is pure-JVM/no-Android-deps by hard rule (CLAUDE.md), so
>   a Context+litertlm-backed implementation cannot literally live there. Extracting into a new
>   sibling module was the documented next step (Core Apps Fix-Pass's own comment), so that's what
>   this session did — flag if the Director wanted a narrower change instead (e.g. leaving FILES/COMMS
>   on the placeholder a while longer and only fixing the Assistant View's own gating).
> - **"Fires once" interpreted as per-process, not per-install** (see above) — re-loading after a
>   process death (not a repeated first-run) is normal Android lifecycle, not re-triggering consent.
> - **Kill switch does not mute voice.** Read as a deliberate choice (the rollback path should still be
>   heard), not an oversight — flag if the Director wants the kill switch to silence voice too.
> - **QUARK-H2 voice-model acquisition is still manual** (diagnostics-panel import), not folded into
>   the new first-run flow — the brief's §3 flow is specifically about the LLM weights; giving voice
>   its own first-run Lab pass was judged out of scope for this brief rather than assumed in.
> - **COMMS never actually called `AiAssistBridge`** despite its fix-report's wording (checked by
>   grep, not assumed) — nothing needed wiring there; noting so this doesn't read as a missed module.

---

**Previous milestone:** SIGNAL + CONFIG Task Brief v1.0 — the last two of the eight core instruments,
built natively in this monorepo from the first commit (no AI-Studio generation session, no audit
pass needed per the brief's §0) — **CI-GREEN** (`gradle test` + `assembleDebug` + `assembleRelease`
all passed on push). Fold 6 hardware confirmation was the Director's next action.

> **Two CI round-trips to green** (same discipline as every prior module-docking session in this
> repo): (1) both new manifests (`:signal`, `:config`) had a literal `--` inside their header
> comments — the exact same XML-comment bug the App Shell Integration Phase 3 session hit, fixed by
> rewording; (2) `SignalScreen.kt` called `launchMultiplePermissionsRequest()` (plural
> "Permissions") when Accompanist's real `MultiplePermissionsState` API is
> `launchMultiplePermissionRequest()` (singular) — caught by downloading and reading the actual
> 0.36.0 sources jar rather than guessing twice.

> **Step 0 — CLAUDE.md toolchain reconciliation (isolated commit, before any module code):**
> `CLAUDE.md`'s own line said Kotlin 2.0.21; the monorepo has actually run **2.2.21** since QUARK
> Phase 1 (a real `litertlm-android` SDK requirement), and the Core Apps Fix-Pass's own BUILD_LOG
> entry already confirmed this same drift. Fixed as a small, isolated doc commit per the brief's
> instruction. **Checked whether anything else silently drifted alongside it:** no — AGP 8.7.2 /
> Gradle 8.9 / Compose BOM 2024.10.01 / minSdk 33 all still match between `CLAUDE.md` and the root
> `build.gradle.kts` on this branch (the Fix-Pass's own toolchain note confirms the same four values).
> Kotlin was the only stale line.

> **SIGNAL — link diagnostics (`:signal`, `com.quantumos.signal`):** four `SegmentedGauge` rows
> (shared from `:app-shell`, not reimplemented) for cellular / Wi-Fi / GPS / Bluetooth, each backed by
> a real, event-driven Android platform listener (`SignalSensors`) — `TelephonyCallback.
> SignalStrengthsListener`, a Wi-Fi `RSSI_CHANGED`/`WIFI_STATE_CHANGED` receiver, `GnssStatus.
> Callback`, and a Bluetooth adapter-state/ACL receiver. No polling loop anywhere: each gauge only
> updates on its own genuine change event, registered/unregistered by the screen's own
> `DisposableEffect` lifecycle so nothing runs while SIGNAL is closed. A rolling **signal sparkline**
> (Canvas polyline, 40-point trace of the composite bar level) appends a point only on those same
> real events or on a scan. **RUN SCAN** is one explicit, user-triggered, bounded stepped beat (900ms)
> that forces a fresh trace point — never a continuous background scan. The pure bar-level mapping
> (`SignalLevels`) lives in `:core`, unit-tested with zero emulator.
> - **Permissions added** (SIGNAL only): `READ_PHONE_STATE` (cellular), `ACCESS_FINE_LOCATION`
>   (GPS/GNSS), `BLUETOOTH_CONNECT` (Bluetooth state/bonded-device query). Wi-Fi needs none. Gated via
>   Accompanist Permissions (same library/version `:audio`'s mic-permission flow already uses) — each
>   gauge shows its own "ACCESS REQUIRED — TAP TO GRANT" row until granted, plus one combined "GRANT
>   DIAGNOSTIC ACCESS" action; nothing crashes or fakes a reading if denied.
> - **Decoder seed feature:** `com.quantumos.core.FieldDecoder` (pure, unit-tested) ports the
>   *interaction shape* of RADIO's removed cryptographic decoder (`docs/future-signal/radio-decoder.md`)
>   as a self-contained **offline** decode (ROT13 / Base64 / Hex / Morse, tag-based + auto-detect) —
>   explicitly **not** wired to any AI backend, per the brief's scope call. **Flagged fast-follow**
>   (§2/§6): once the QUARK-brain-promotion thread lands `AiAssistBridge` in production, wiring this
>   decoder to QUARK's own on-device brain instead of the local heuristic is a natural, cheap next
>   step — not built here, not blocking this brief.
> - **No network dependency** — no `INTERNET` permission anywhere in `:signal`.

> **CONFIG — the single settings home (`:config`, `com.quantumos.config`):** Phosphor / Boot Pace /
> Deployment Region, all three durable via a **shared** `SettingsStore` (relocated `:app→:app-shell`
> so both the launcher and this docked module read/write the exact same `SharedPreferences` file —
> one source of truth, not two). The old inline STATUS-channel "CONFIG // FIELD SETTINGS" hop is
> **removed** — CONFIG is now the only settings surface (acceptance §5). Unlike every other docked
> module's throwaway local `remember { PhosphorHue.GREEN }`, CONFIG's own chrome hue is seeded live
> from the shared store — its whole reason to exist is to *be* the durable setting.
> - **Phosphor sync, closed for the launcher pair the brief names:** phosphor hue was previously
>   in-memory-only in `QuantumStateEngine` (M4's known "resets to green on relaunch" gap). It now
>   persists through the same store CONFIG uses, and `QuantumRuntime.resyncPersistedSettings()` runs
>   on `LauncherActivity`'s and `QuarkAssistantActivity`'s own `ON_RESUME` (mirroring the existing M4
>   overlay-permission re-check pattern) to pick up a CONFIG-driven change — including replaying
>   QUARK's existing region-switch acknowledgement line if the region changed while CONFIG was open.
>   **Explicitly NOT touched** (brief §4 hard stop): the phosphor-hue-sync gap between the *six
>   content* docked modules (COMMS/FILES/AUDIO/RADIO/CAM/MAPS, each still its own local toggle) and
>   the launcher — that stays the known, tracked-separately gap it already was.
> - **No network dependency.**

> **`:core` changes:** `DockedModule` gains `SIGNAL`/`CONFIG`; `InstrumentConsole.INSTRUMENTS` now
> docks all eight (previously SIGNAL alone showed STANDBY and CONFIG hopped to STATUS) —
> `QuantumStateEngineTest` updated to match. New `FieldDecoder`/`FieldSignalFormat`/`SignalLevels`,
> unit-tested (`FieldDecoderTest`).

> **Acceptance criteria (brief §5), self-assessed pending Fold 6:**
> 1. ✅ CLAUDE.md reads Kotlin 2.2.21.
> 2. ✅ Both dock into the shared App Shell (nameplate, registration marks, CRT shader, "◄ HOME");
>    the floating QUARK trigger is a system-wide overlay service, unaffected by which docked Activity
>    is foreground, so it needed no per-module wiring — verified by reading `QuarkTriggerService`, not
>    assumed.
> 3. ✅ Chakra Petch only (`Fonts.ChakraPetch` throughout); house SegmentedGauge/PleaseStandbyCard
>    reused, zero Material progress/spinner widgets. No house line-icon set exists yet project-wide
>    (known, flagged gap since the Core Apps Fix-Pass) — neither module needed a glyph Material
>    doesn't already cover, so this pass adds no new icon debt either way.
> 4. ✅ real device data via the listeners above; RUN SCAN is user-triggered only — pending Fold 6 eyes.
> 5. ✅ Phosphor/Boot Pace/Deployment Region all functional + persist; STATUS's inline duplicate removed.
> 6. ✅ no `INTERNET` permission in either module's manifest.
> 7. ✅ by construction — every SIGNAL listener is event-driven/lifecycle-scoped, no `while(true)`/
>    timer poll anywhere in either module; profiling on-device is still the Director's real proof.
> 8. ✅ (see #2 — system-wide overlay, not module-specific).
> 9. ✅ CI-GREEN (`gradle test` + `assembleDebug` + `assembleRelease` all passed, run #108).

> **Director actions required (Fold 6):**
> 1. Install the CI build; confirm `gradle test` + `assembleDebug` were green on this push.
> 2. Tap SIGNAL — grant the combined diagnostic-access permission, confirm all four gauges move on
>    real changes (toggle Wi-Fi, watch cellular bars, walk near/away from a paired Bluetooth device,
>    step outside for GPS), confirm RUN SCAN adds a sparkline point without a background scan running
>    the rest of the time, and try the Field Decoder with a tagged and an untagged payload.
> 3. Tap CONFIG — cycle all three settings, force-restart the app, confirm all three survived. Cycle
>    Phosphor in CONFIG, back out to HOME, confirm the Vitality panel's own Phosphor row now reads the
>    same hue (the resync-on-resume check).
> 4. Confirm the floating QUARK trigger still floats, drags, and taps correctly from inside both.
> 5. Confirm STATUS no longer shows a "CONFIG // FIELD SETTINGS" section — CONFIG is the only settings
>    surface now.

**Previous milestone:** Core Apps Fix-Pass (Decision 86) — dock COMMS/FILES/AUDIO/RADIO into the
shared App Shell, closing the per-app findings from the Core Apps Audit Pass — **CI-GREEN
(`gradle test` + `assembleDebug` all passed) AND sideloaded/confirmed on the Fold 6: all four
apps work fine.** Milestone closed.

> **This session's branch stacks on the still-open App Shell Integration Phase 3 PR (#21,
> `claude/dock-optics-nav-appshell-qvvbdz`)** — `:core`/`:app-shell`/`:optics`/`:nav` only existed
> there, not yet on `main`, so this work merged that branch in first rather than waiting. Flagging
> this stacking explicitly rather than deciding unilaterally: the eventual merged history will
> contain both Optics/Nav's docking and this fix-pass's four-app docking together, unless the
> Director wants #21 merged to `main` on its own first.

> **Toolchain note:** this pass pins to AGP 8.7.2 / Kotlin 2.2.21 / Compose BOM 2024.10.01 /
> minSdk 33 — the fix-pass brief's text said Kotlin 2.0.21, but the monorepo already moved to
> 2.2.21 (QUARK Phase 1, for a real litertlm-android SDK requirement) before this session started.
> One Gradle build shares one Kotlin version across all modules, so the docked apps had no choice
> but to match the monorepo's real live pin — CLAUDE.md's own toolchain line is now stale text,
> not a wrong decision made here.

> **Three CI round-trips to green** (same discipline as Phase 3's own three): (1) `audio/AudioEngine.kt`'s
> doc comment literally contained the substring `*/` inside a sentence ("isPreparing*/true"),
> prematurely closing the block comment and turning the rest of it into ~40 "Expecting a top level
> declaration" errors — reworded the sentence; (2) two files imported
> `androidx.compose.foundation.layout.weight` directly — same class of mistake as Phase 3's own
> `align` import bug; `weight` is a `RowScope`/`ColumnScope` member, not a top-level function, and
> resolves via the implicit receiver with no import at all — removed both imports. Also, none of
> `:comms`/`:files`/`:radio` declared `material-icons-core`/`material-icons-extended`, so several
> `Icons.Filled.*` names outside the small core set failed to resolve — added both deps to match
> `:audio`'s (correct from the start) `build.gradle.kts`; (3) a single missing `height` import in
> `RadioScreen.kt` (`heightIn` was imported, `height` was not).

> **What changed** — COMMS/FILES/AUDIO/RADIO join CAM/MAPS as docked library modules
> (`:comms`/`:files`/`:audio`/`:radio`, `com.quantumos.{comms,files,audio,radio}`), same shape as
> `:optics`/`:nav`: `implementation(project(":core"))` + `implementation(project(":app-shell"))`,
> a thin local `AppShell.kt` wrapper delegating the CRT container/nameplate to `:app-shell`, no
> `BackHandler` (the Shell owns back; `onReturnHome = { finish() }` + an explicit "◄ HOME" line),
> ported read-only from their standalone `kms-ux/quantum{comms,files,audio,radioreceiver}` repos
> (never pushed to — untouched rollback references, same discipline as Optics/Nav's standalone
> repos; those four repos did get hygiene-only commits: a `CLAUDE.md`, a re-pinned toolchain, a
> Gradle wrapper — no app-code/UI/behavior changes). `InstrumentConsole`'s four remaining `null`
> `dockedModule`s got `DockedModule.{COMMS,FILES,AUDIO,RADIO}`; only `SIGNAL` stays STANDBY now.
> Per-app fixes beyond the generic docking:
> - **AUDIO** — the fake idle-drift oscilloscope loop (a confirmed instance of the audit's
>   predicted top risk: `while (!isRecording) { sin()-drift; delay(80) }` ran forever when not
>   recording) is deleted outright; the waveform is now recording-data-driven only and freezes the
>   instant recording stops. All 7 `QuarkMascot` animations (idle bob, happy hop/tilt, warn shake,
>   scan-line, expanding ring) now only exist while their reactive posture is actually active,
>   instead of always running with only the rendered output branched. The Player screen's
>   vinyl-spin transition likewise only exists while `isPlaying`.
> - **RADIO** — the cryptographic signal-decoder feature (`InterceptControlPanel`,
>   `CryptographicDecoderConsole`, `startSignalDecoding()`, `GeminiClient.kt`) is removed entirely,
>   per the Director ruling that it belongs to SIGNAL (measurement/analysis), not RADIO (content
>   receiving) — nothing is lost, the standalone repo preserves it losslessly, and
>   `docs/future-signal/radio-decoder.md` records exactly where (file paths + line numbers) for
>   whoever builds SIGNAL. The `SignalStaticCanvas` idle grain loop (`while(true) { delay(100) }`,
>   ran forever whenever tuned off-preset) is now a bounded 8-tick settle burst triggered only by
>   real `reception` changes. The needle/atom-mark motion swapped its bouncy `spring` for a
>   non-bouncy settle, matching the stepped motion language. Dim-hue values (previously hardcoded
>   wrong: `#006600` vs. spec `#00AA00`, etc.) are now correct automatically via `Phosphor.dim()`.
> - **FILES** — taxonomy intentionally left exactly as-is per the Director ruling: the four seeded
>   folders (FIELD-LOGS/CAPTURES/COMMS-CACHE/MAPS), the generic/unrestricted browser, no
>   enforcement added. Stating this explicitly here so it isn't mistaken for an oversight.
> - **COMMS** — the deepest change. The live-pulse dot is rebuilt as a real one-shot,
>   event-triggered decay animation bound to new-transmission events (previously a static circle
>   with a comment falsely claiming it pulsed). The Discord-style channel list and WhatsApp-style
>   bubble thread are replaced with a single-column transmission-log visual language (callsign
>   header + timestamp + body, no bubbles, no sender-side-alignment split) — grounded in the House
>   Style Skill, since the linked design-system page 403'd from this sandbox both times it was
>   tried; worth a Director sanity-check against the actual page. The infinite
>   `startUptimeCounter()`/`startTelemetrySimulator()` random-drift loops are removed. The
>   cipher-decryption terminal (the audit's one positive, on-identity finding) is preserved as-is.
> - **COMMS + FILES Gemini backends stripped.** Both apps called a live Gemini API directly
>   (cloud key, `INTERNET` permission) for an in-app AI chat persona (COMMS) and a "DECRYPT AI"
>   feature (FILES, which also had a second Gemini-backed "talk to QUARK" chat feature not
>   originally called out in the fix-pass brief — stripped too, for the same reason: the module
>   carries no network dependency at all). Rewiring either to QUARK's real on-device brain
>   (`QuarkOnDeviceBrain`, `:app`'s own `com.quantumos.shell.ai` package) wasn't realistic this
>   pass: it needs a manually side-loaded ~2.6GB model, lives in `:app` itself (a docked module
>   can't reach it without circular-dependency surgery), and its own docstring marks it
>   "DEBUG-GATED ONLY — never in the production scripted-brain path." Both screens now call a new
>   shared `:core` placeholder — `AiAssistBridge`/`AiAssistResult`/`NotYetWiredAiAssistBridge` — a
>   clearly-styled "AI BRIDGE NOT YET WIRED" state, not a crash or a silent no-op. **To-do, not
>   attempted here:** wire a real implementation once `QuarkOnDeviceBrain` is promoted out of
>   debug-gating and extracted into a module the docked apps can depend on.
> - **Icon policy stays a known, flagged gap.** No shared line-icon library exists yet (Optics/Nav
>   draw geometry directly in Canvas, no SVG asset set) — per the fix-pass brief's own fallback,
>   stock Material icons stay in all four new modules rather than inventing four one-off icon sets.

> **Director confirmed on the Fold 6: all four apps work fine.** Fix reports per app (what changed,
> what's still open) are filed at `docs/fix-reports/{COMMS,FILES,AUDIO,RADIO}-FIX-REPORT.md`, with
> copies in each standalone repo's own `docs/`. Cover summary at
> `docs/audit/CORE-APPS-FIX-PASS-COVER-SUMMARY.md`.

**Previous milestone:** App Shell Integration, Phase 3 — dock Optics & Nav into the shared App Shell
— **CI-GREEN (run #98: `gradle test` + `assembleDebug` + `assembleRelease` all passed; single
`app-debug.apk`/`app-release.apk` artifacts, each now containing both docked modules). On-device
confirmation is the Director's next action — Optics first, then Nav, per the brief's ordering.**

> **Three CI round-trips to green, same pattern as every prior module-integration session in this
> repo:** (1) invalid XML — a literal `--` inside the new `:optics`/`:nav` manifest header comments
> (XML comments can't contain `--`), broke manifest merging; (2) `:optics`'s Room 2.6.1 KSP
> integration threw `IllegalStateException: unexpected jvm signature V` — a known Room/KSP2
> XProcessing bug under this project's K2-based KSP toolchain, fixed by bumping Room to 2.7.1;
> (3) a bad `import ...layout.align` (not a real top-level symbol — `Modifier.align()` resolves via
> the `BoxScope` receiver already in scope) plus a missing `getValue` import for two `by`-delegated
> state reads in the new local `:optics` `AppShell.kt` wrapper.

> **What changed.** `:app` split into a modular monolith — still **one APK**, one `applicationId` —
> so Optics and Nav are truly docked (bundled library modules, internal navigation) rather than the
> "separately installed app matched by label" scheme Phase 1 shipped as a placeholder:
> - **`:core`** — `com.quantumos.core` (state engine, parser, `OverlayGeometry`, the new
>   `InstrumentSpec.dockedModule`) extracted out of `:app`, unchanged content, so every module can
>   depend on it without a circular dependency.
> - **`:app-shell`** — `com.quantumos.appshell`: `Phosphor`, `Fonts` (bundled Chakra Petch/Monoton),
>   `QuantumOSLayoutShell`, `crtShader()`/`crtOverlay()`, `NameplateHeader`, `ChannelStrip`,
>   `PleaseStandbyCard` extracted from `LauncherUi.kt` — one chrome source for the launcher and both
>   docked modules, per the House Style Skill's "one App Shell every app inherits."
> - **`:optics`** — ported from the standalone `kms-ux/quantumoptics-blackhole` repo (read-only
>   source, **never pushed to**; the repo is untouched). Dropped the standalone app's local
>   `Phosphor`/`Theme`/CRT-shader duplicates and its `GoogleFont.Provider` (placeholder/empty cert
>   array — a real house-style + reliability fix, not just de-duplication) in favor of `:app-shell`'s
>   bundled font. Deleted its own local floating-QUARK-trigger placeholder outright: the real
>   system-wide `QuarkTriggerService` (M4) already floats above every foreground app, and
>   `OverlayGeometry.defaultPark`/`nearestEdgeX` only ever rest at the **left or right screen edge,
>   never horizontal-center**, so it structurally cannot cover Optics's bottom-center shutter —
>   confirmed by reading the geometry, not assumed.
> - **`:nav`** — ported from the standalone `kms-ux/quantummap` repo (read-only source, **never
>   pushed to**). Deleted its own local `Phosphor.kt`/`CrtEffects.kt` (flagged in *that* repo's own
>   BUILD_LOG as a deliberate, temporary duplication awaiting exactly this step) in favor of
>   `:app-shell`'s tokens/shader. Kept `crtOverlay()` (not `crtShader()`) over the map region — Nav's
>   own documented finding: a `RenderEffect` renders its subtree into an offscreen buffer that
>   MapLibre's view isn't captured into, which is what blanked the map originally.
> - **CAM/MAPS routing** — `InstrumentSpec.targetAppLabel` (label-match against a separately
>   installed app) replaced with `InstrumentSpec.dockedModule: DockedModule?` (`OPTICS`/`NAV`).
>   Tapping the tile now always works (no longer gated on a separate install): a 360ms stepped
>   PLEASE STANDBY beat ("OPENING MODULE…", reusing the shared card — never an instant cut), then an
>   explicit `Intent(context, OpticsActivity::class.java)` / `NavActivity::class.java` in the
>   launcher's own task (no `NEW_TASK`/`CLEAR_TOP`). Neither docked Activity adds a consuming
>   `BackHandler` — the Shell owns back once docked, so back naturally pops to the still-live
>   launcher on HOME — and each also has an explicit "◄ HOME" tappable line in its header as the
>   visible equivalent of that same return path.
> - **QUARK trigger** — verified, not re-implemented: `OverlayGeometry`'s existing default park
>   (right edge, mid-height) already satisfies both apps' audit findings (Optics: clear of the
>   bottom-center shutter; Nav: right-edge-mid-viewport, clear of the action rail + GPS readout) —
>   no core geometry change was needed.
> - **Arrow-button paging (v5 nav buttons)** — re-checked after the module split: `PageNavButton`
>   now imports `Phosphor`/`Fonts` from `:app-shell` instead of `LauncherUi.kt`'s own objects: no
>   behavior or look change, still Canvas-drawn/phosphor-toned/stepped/Fold-6-confirmed.
> - CI workflow **unchanged** — `gradle test`/`gradle assembleDebug` at the root already run every
>   subproject's tasks, and since Optics/Nav are library modules (not separate `application`
>   modules), there's still exactly one APK artifact (`app-debug.apk`) to upload, now with both
>   docked modules inside it.

> **Director action required — Fold 6 confirmation, in this order (per the task's own sequencing):**
> 1. **Optics first.** Sideload the CI debug APK. From HOME, tap CAM → confirm the PLEASE STANDBY
>    beat, the shared shell chrome (not a foreign app), camera preview/capture/film filters intact,
>    the floating QUARK trigger doesn't block the shutter, and back / "◄ HOME" returns cleanly to
>    HOME. **Do not consider Nav's docking "done" until this reads good on-device** — mirrors the
>    App Shell Integration precedent from the (unmerged, superseded-by-this-session) Step 1/2 branch.
> 2. **Then Nav.** Tap MAPS → confirm the same beat/shell/back behavior, plus the map actually
>    renders (the historically fragile part, per Nav's own BUILD_LOG tile-source saga), GPS/warp
>    still work, and the QUARK trigger doesn't block the action rail or GPS readout.
> 3. Confirm the resized (32dp) v5 nav buttons still read right next to the grid (carried over
>    unconfirmed from the prior session, see below) — unrelated to this session's work but still open.

**Previous milestone:** Launcher Restructure Phase 2 — paged APPS browser, **v5 canon nav buttons**
(Director simplification) — **CI-GREEN (run #87), sideloaded and confirmed on the Fold 6: works fine,
buttons hold their look through a hue switch. One size follow-up landed this session (below).**

> **Director tested v4 (the discrete-ratchet gear dial) on the Fold 6: drag direction was right, but
> the gear's rotation didn't read as intended — and rather than iterate on the dial, the Director
> supplied the canon "QuantumOS Launcher Navigation Buttons" design sheet and asked to keep it
> simple: replace the dial with those two buttons.** The gear (v3 flywheel → v4 ratchet) is retired.

> **Follow-up (same day):** on the Fold 6 the nav-button plate read as roughly 4 app-icons wide —
> too large next to the APPS grid. Shrunk the drawn plate from 108dp → **32dp** (~30% of original,
> per the Director's ask), with the bracketed label scaled down to match (brackets 20sp→12sp, title
> 11sp→8sp, sub-label 10sp→7sp). All button geometry is proportional to the Canvas size (`w`/`h`
> fractions), so the resize was a single constant change, not a redraw. **Pending re-confirmation on
> the Fold 6** that the new size reads right next to the app grid (icons are 44dp boxes, so 32dp now
> sits a bit smaller than an app icon).

**What changed (v5):**
- **The gear dial and all ratchet physics are gone.** `GearDial`/`drawGearFace`, the drag gesture,
  the step queue, and the whole catch/settle machinery are deleted. `GearReelPhysics` is replaced by
  a minimal `com.quantumos.core.ReelPager` — the hard page clamp is the only logic left (pure,
  unit-tested). `SoundCue.REEL_CATCH` removed; `REEL_DETENT` stays as the single page-step click.
- **APPS bottom edge = the two canon nav buttons** per the design sheet: `PageNavButton` — an
  octagon-cut plate (bright outer rim + dim inner line on the CRT ground) with a large filled
  phosphor triangle, and a bracketed two-line label beneath (`[ PREV PAGE / ◀ BACKWARD ]`,
  `[ NEXT PAGE / FORWARD ▶ ]`). A tap flips exactly one page (stepped, slide-projector) with the
  mechanical click; motion is reactive-only, static at rest — exactly the sheet's
  "STEPS MOTION · REACTIVE ONLY" note.
- **Buttons are DRAWN (Canvas, phosphor-tokenized), not the sheet's bitmap** — the sheet bakes in
  green, and a bitmap would break the live GREEN/AMBER/CYAN hue switch (one-token-source rule).
  Same geometry and labels, rendered in the active phosphor.
- **Clamp behaviour:** at the first/last page the corresponding button renders dim and inert (no
  wraparound). No denial buzz — nothing was denied, there's simply no further page (flagged below).
- Page readout renamed `REEL n / m` → `PAGE n / m` to match the buttons' language.
- `ReelPageGrid`, `AppCell`, and `AppIconCache` are **untouched** — the scroll-stutter fix (non-lazy
  one-page grid + process-scoped decode-once icon cache, established in the v3 session) carries
  through unchanged. Grid stays 4×5 = 20 apps/page.

> **Director action required — Fold 6 look-check (v5 nav buttons):**
> 1. Open APPS → the two buttons render at the bottom edge per the sheet: octagon-cut double border,
>    filled triangle, bracketed two-line labels.
> 2. Tap NEXT/PREV → the grid flips exactly one page with a click; `PAGE n / m` updates; no drag
>    surface, no animation loops.
> 3. At page 1 the PREV button is dim and inert; at the last page NEXT is dim and inert.
> 4. Switch phosphor hue (Vitality → PHOSPHOR) → the buttons recolor with everything else — this is
>    why they're drawn rather than the sheet's PNG.
> 5. No stutter on flips (the icon cache + non-lazy grid are unchanged).

**Judgment calls flagged (v5):**
- **Recreated in Compose instead of embedding the sheet bitmap** — required by the hue-switch rule;
  flag if the on-device look diverges from the sheet enough to matter (corner cut ratio, border
  weights, and triangle size are all simple constants in `PageNavButton`).
- **Disabled-at-clamp is silent** (dim + inert). If the Director wants the access-denied buzz on
  tapping a dead end, it's a one-liner — but a page boundary didn't feel like a "denial" per the
  sound language (buzz = access denied only).
- The sheet's header annotations ("CANON UI · PHOSPHOR GREEN / STEPS MOTION · REACTIVE ONLY") are
  spec notes, not UI — not rendered.

**Build note:** no Android SDK in this cloud session (as SESSION-PLAYBOOK documents) — CI is the
compiler on push; the Director's sideload + Fold 6 pass closes the milestone.

---

**Previous milestone:** Launcher Restructure Phase 2 — gear-reel APPS browser, **v4 discrete ratchet**
(Build Brief v1.0.1) — CI-green (run #78, after an artifact-quota workflow fix), sideloaded and tested
on the Fold 6: drag direction confirmed, gear rotation judged not-as-intended → **superseded by the v5
nav buttons above** per the Director's canon design sheet. v4's ratchet API (`consumeDrag`/
`overshootPeak`/`catchAngle`/`settleAngle`, `dragPerTooth`/`overshootDeg`/`catchMs`/`settleMs`) and
the `GearDial` visual no longer exist in the codebase; paper trail only. Same for v3
(flywheel/momentum), superseded one session earlier.

---

**Previous milestone:** Launcher Restructure Phase 1 — console-as-HOME — **CI-GREEN (2026-07-06),
pending Fold 6 confirmation.** HOME renders the static eight-instrument console (COMMS / FILES / AUDIO
/ CAM / MAPS / RADIO / SIGNAL / CONFIG); CAM/MAPS hand off to installed Optics/Nav by label match;
CONFIG hops to STATUS; the other five show a STANDBY state (access-denied buzz + offline overlay).
Fold 6 verify: all eight tiles render, installed instruments launch, not-yet-built ones show standby,
and it reads as an instrument deck not a grid. Judgment calls flagged (CONFIG→STATUS hop; CAM/MAPS
label-vs-package match; removed M0-era hue chips + debug readout; offline overlay stays off `--warn`
red) — see the Phase 1 commit and the git history for the full notes.

---

**Previous milestone:** QUARK Phase 2b — custom voice — **DONE, confirmed on the Fold 6 (2026-07-04).**
QUARK-H2 is audible, correct, and offline via sherpa-onnx. Director re-tested after the latency
tuning + brain fix: **TTS now starts noticeably faster** (numThreads 2→4 + warm-on-identity-pick), and
**the date/time fix confirmed correct** (QUARK answered the current date/time accurately instead of
fabricating). Phase 2b's acceptance bar (Synthetic-Seed note §3: deliberate not broken) is met and
this thread is closed pending the consolidated Bible bump.

> **Open items, not blocking:**
> - **Further latency polish:** not currently requested — the tuned latency reads as acceptable to
>   the Director. The documented Piper/placeholder-for-real-time-lines fallback remains available if
>   a future session ever finds it too slow again (e.g. after a model/device change).
> - Phase 2a pipeline (Android TTS placeholder) remains the default `PLACEHOLDER` identity and is
>   still confirmed working stand-in/fallback.
> - QUARK Phase 2 (voice) as a whole is now done; per the Phase 2 brief §5, the next thread is
>   **Phase 3 — command execution** (gated on the Kiosk Drill / device-owner mechanism), where the
>   QUARK brain thread and the Kiosk thread converge.

**Current milestone (prior):** QUARK Phase 2a — voice pipeline — **CODE COMPLETE (2026-06-30), pending
hardware verification on Fold 6.**

> **Director actions required:**
> 1. Install the CI build.
> 2. Open QUARK assistant view; triple-tap `QUARK` title → `// BRAIN: ON-DEVICE` appears.
> 3. Tap `// VOICE: OFF` to toggle voice on → label flips to `// VOICE: ON`.
> 4. Type any command or tap a rail button. QUARK's reply should be **spoken aloud** by the device
>    after her reactive state settles (Happy/Idle/Warn depending on intent).
> 5. Check the LOG channel — a `VOICE: TTS_START XXms · PLAYBACK XXXXms` line appears for each
>    spoken reply. **Record these numbers — they are the Phase 2 latency data points.**
> 6. With Stealth engaged (Vitality → STEALTH) → type a command → voice is **muted**, only text.
>    Stealth released → voice resumes.
> 7. Tap `// VOICE: OFF` → voice goes silent; text loop resumes exactly as Phase 1. Confirms the
>    sub-toggle works and Phase 1 behaviour is preserved.
> 8. **Report TTS start latency and playback duration** from the LOG channel. If start latency reads
>    as deliberate (< ~500ms) and total speech doesn't feel broken, Phase 2a is proven. Proceed to
>    Phase 2b (Kokoro custom voice) when ready.

> **M7 Checkpoint β** is still pending the Director's full Step 3 regression pass (see M7 block).
> Notify Clara to bump the Bible once Checkpoint β is reached.

### Phase 1 hardware results (Fold 6, 2026-06-30)
- **Model:** Gemma 4 E2B-IT, generic LiteRT variant (`gemma-4-E2B-it.litertlm`, ~2.59 GB)
- **SDK:** `com.google.ai.edge.litertlm:litertlm-android:0.13.1` (resolved via `latest.release`)
- **Kotlin:** bumped 2.0.21 → 2.2.21 to match SDK binary compatibility requirement
- **Latency:** < 10 s average (prompt-dependent) — acceptable for Phase 1 text loop
- **Thermal:** ~39 °C device temperature during use; no throttling observed
- **Battery:** no noticeable fast drain during the test session
- **Persona:** fully active after first-turn injection fix — QUARK addresses Operator correctly,
  stays in character, jailbreak attempt ("write a pirate rap") deflected in-persona
- **Model acquisition:** PICK FILE path working (no adb / no computer required)
- **Known gap:** `ConversationConfig.systemInstruction` alone insufficient for Gemma 4 persona
  retention; mitigated by prepending Persona Pack to first user turn (`_personaInjected` flag)

**Phase 2 / Phase 3 scoping notes (from Phase 1 session):**
- Streaming tokens would improve perceived latency (first word arrives before full response)
- `Backend.CPU()` is the safe default; GPU backend could be profiled for latency improvement
- `latest.release` dependency should be pinned to `0.13.1` before Phase 2 to prevent regressions

### QUARK Phase 2b — custom voice — VOICE LOCKED (2026-07-01)

**Decision of record for QUARK's spoken-voice identity — closes Build Bible decision 42.**
Chose a synthetic-seed voice via a real Kokoro-engine audition on the build machine (per the
Phase 2b Synthetic-Seed note), *not* a clone of any real person — original by construction.

**Canonical QUARK voice (candidate "H2"):**
- **Engine:** `kokoro-onnx`, model `kokoro-v1.0` (StyleTTS2 lineage); 24 kHz; `en-us` G2P (espeak-ng).
- **Speed:** `1.02`.
- **Blend (relative weights, normalized at blend time):**
  `af_bella 0.40 + af_nicole 0.56 + bf_emma 0.035 + af_aoede 0.0025 + af_heart 0.0025`.
  Matches no single shipped voice — `af_nicole` leads for closeness/breath, `af_bella` carries the
  richness, a whisper of `bf_emma`/`af_aoede` for clarity.

**How it was chosen:** 6 audition rounds, same four fixed QUARK canon lines each round (Happy §9,
Idle-status §9, Warn §5, Refusal/boundary §7) so the Director judged *voice*, not script. Round 1:
5 built-ins + 3 blends → Director leaned blendY (rich+close). Rounds 2–6 converged on richness,
brightness, closeness, and pace by ear (0.95 → 1.02). Reference-clip-and-clone approach from the
Phase 2 brief §2 was superseded by the synthetic-blend route.

**Committed artifacts (`voice/quark-phase2b/`, reproducible + owned):**
- `quark_voice_recipe.json` — machine-readable recipe.
- `quark_voice_H2.npy` / `.f32.bin` — exported speaker embedding, `(510,1,256)` float32 (the owned
  voice; drop-in for the on-device ONNX runtime).
- `generate_quark_voice.py` — regenerates embedding + reference master from the recipe.
- `reference-master/QUARK_*.wav` — the four canon reference clips + stitched `ALL4`. Acceptance bar
  met: Happy (warm) and Warn (grave, no-wit) sound audibly different.
- Model weights (`kokoro-v1.0.onnx` ~325 MB, `voices-v1.0.bin` ~28 MB) are **not** committed — fetched
  from the kokoro-onnx model release; the small `.npy` embedding is the owned artifact.

**Integration scaffolding — landed (2026-07-01, same session).** The on-device swap is now wired,
compiling behind the existing 2a `// VOICE` toggle; two seams remain that need the Fold 6 + assets:
- **`VoiceEngine` interface** (`shell.ai`): the contract the voice observer speaks to
  (`readyState`/`isReady`/`warmUp`/`speak`/`stop`/`shutdown`). `QuarkVoiceEngine` (Android-TTS
  placeholder) now implements it unchanged; `VoiceReadyState` moved here.
- **`KokoroVoiceEngine`** (`shell.ai`): the QUARK-H2 engine against the real kokoro-v1.0 graph
  (`tokens int64[1,seq]`, `style float[1,256]`, `speed float[1]` → `audio float[]` @24 kHz). Full
  pipeline: phonemize → tokenize (bundled `kokoro_vocab.json`) → ONNX Runtime inference (embedding
  asset `quark_voice/quark_voice_H2.f32`, style row indexed by phoneme count) → `AudioTrack`
  float-PCM playback, with `warmUp()` for the cold-start-hide trick and latency callbacks intact.
- **Engine selector** in `QuantumRuntime`: `VoiceIdentity{PLACEHOLDER, QUARK_H2}` (default
  PLACEHOLDER). `KokoroVoiceEngine.isSupported()` gates on the fetched model **and** an on-device
  phonemizer; until both exist it returns false and the runtime falls back to the placeholder — the
  voice loop never goes mute.
- **Dependency:** `com.microsoft.onnxruntime:onnxruntime-android:1.20.0`.
- **The two open seams (Fold 6 next session):** (1) fetch `kokoro-v1.0.onnx` (~325 MB, gitignored)
  to `filesDir/quark_voice/`; (2) wire an on-device `Phonemizer` (espeak-ng / bundled G2P) —
  `UnavailablePhonemizer` is the honest default. Then flip identity to QUARK_H2 and run the
  **latency re-check** (warm at boot; deliberate-vs-broken; Piper-fallback split only if forced).

**Voice identity is locked; on-device custom voice is NOT yet audible** until those two seams land.

### QUARK Phase 2b — confirmed live on Fold 6; latency tuning + a Phase 1 finding (2026-07-04c)

**Director confirmation:** QUARK-H2 is audible and correct on the Fold 6. Cold start measured ~7000ms
for a ~3500ms line; the Director judged the cold beat understandable and warm calls acceptable —
**Phase 2b's acceptance bar is met** (deliberate not broken, offline, owned, Happy/Warn registers
differ). Two small follow-ups from that session:

- **TTS latency tuning** (`SherpaKokoroVoiceEngine`): `numThreads` 2 → 4 (matches sherpa's own Kokoro
  examples; the model benefits from more parallelism than most sherpa models, and the Fold 6 has
  cores to spare). **`QuantumRuntime.rebuildVoiceEngine()` now builds+warms the engine as soon as
  `VOICE-ID` is set to `QUARK-H2`, regardless of whether `VOICE` is on** — previously the engine (and
  the ~7s model-load cost) was deferred until the `VOICE: ON` toggle, i.e. relocated to the worst
  possible moment (right before the first line speaks) rather than paid early while the Operator is
  still in the debug menu. `toggleVoice()` updated to always (re)start the observer on enable rather
  than only on first build, since the engine may now already exist.
- **Phase 1 finding (separate system):** the Director asked QUARK the current date and got a
  fabricated/placeholder answer — the on-device Gemma brain has no clock and, per the Persona Pack's
  "never invent a reading" rule, should have said so rather than guessed. Fixed in
  `QuarkOnDeviceBrain.reply()`: every turn now carries a fresh `[Current date/time: ...]` line
  (`java.time`, formatted "EEEE, MMMM d yyyy, h:mm a"), recomputed per call rather than baked into the
  once-only persona injection, so a long-open conversation doesn't go stale.

### QUARK Phase 2b — fix: audio cut off instantly (silent H2 playback) (2026-07-04b)

**Director report from the Fold 6, after the crash fix:** import succeeded, no crash, but no audio —
the LOG channel showed `VOICE: TTS_START 2698ms · PLAYBACK 1ms` (inference took ~2.7s as expected,
but "played" for 1ms).

**Root cause, in `SherpaKokoroVoiceEngine.playBlocking`:** the `AudioTrack` buffer was sized to hold
the *entire* clip (`.coerceAtLeast(samples.size * 4)`). With a buffer that large, `write(...,
WRITE_BLOCKING)` never actually blocks — it copies everything in one shot and returns almost
instantly, well before the hardware has rendered any of it. The code then immediately called
`t.stop()`, which — for a streaming `AudioTrack` — halts playback **immediately**, not after the
buffered audio drains (the old inline comment claiming otherwise was simply wrong). Net effect: the
whole clip got buffered and cut off within about a millisecond, every time — silent by construction,
not a device/config issue.

**Fix:** after the write loop, poll `t.playbackHeadPosition` (frames actually rendered — mono, so
frames == samples) until it catches up to the frames written, with a generous timeout (clip duration
+ 2s) as a safety net, *before* calling `stop()`. `PLAYBACK` in the LOG channel now reflects real
audio duration.

### QUARK Phase 2b — fix: crash on custom-voice import/toggle (2026-07-04)

**Director report from the Fold 6:** native libs built and installed fine (previous session's ABI
fix confirmed), but importing the `kokoro-multi-lang-v1_0` tarball crashed QUARK straight back to
the home screen — and the crash recurred just from toggling `// VOICE-ID` to `QUARK-H2` again, even
without re-importing.

**Root cause:** sherpa's kokoro model bakes a fixed speaker count (`n_speakers`) into its ONNX
metadata, and validates the `voices` file's float count against `n_speakers × 510 × 256` exactly
(confirmed in `offline-tts-kokoro-model.cc`). A mismatch hits `SHERPA_ONNX_EXIT(-1)`, which is a
literal `_Exit(-1)` — an **immediate, uncatchable process kill**, not a Kotlin exception. The
previous `SherpaKokoroVoiceEngine` handed sherpa our H2 embedding **alone** (one speaker's worth of
floats) as the entire `voices` file, so every construction attempt hit this fatal check. It recurred
on toggle-without-reimport because the mismatched file just stayed on disk from the first crash.

**Fix — `VoiceModelProvisioner.ensureVoicesFile`:** no longer copies the H2 asset out as a
standalone file. Instead it copies the tarball's own `voices.bin` (already extracted, correctly
sized) and overwrites the **last** speaker slot's bytes with our owned H2 embedding, preserving the
model's expected total size. Returns `VoicesResult(file, sid)`; `SherpaKokoroVoiceEngine` now uses
that `sid` (not a hardcoded `0`) in every `GenerationConfig`. `status()` also now requires the
original `voices.bin` be present. Self-healing: since the tarball's `voices.bin` was already
extracted correctly the first time (the old code just never referenced it), no re-download/re-import
should be needed — installing the fixed APK alone should resolve it.

### QUARK Phase 2b — on-device engine wired on sherpa-onnx (2026-07-03)

Replaced the raw-onnxruntime scaffold (which still needed a hand-built on-device phonemizer) with
**sherpa-onnx**, whose Kokoro path does espeak-ng phonemization internally — the cleanest offline
route and it dissolves the hard G2P problem. Fully wired and compiling behind the 2a `// VOICE`
toggle; falls back to the placeholder until native libs + model are supplied (see RESUME HERE +
`voice/quark-phase2b/HANDOFF.md`).

- **`SherpaKokoroVoiceEngine`** (`shell.ai`, implements `VoiceEngine`): builds `OfflineTts` from a
  provisioned Kokoro model dir + our H2 embedding as the `voices` file, `generateWithConfig(sid=0,
  speed=1.02)`, `AudioTrack` float-PCM playback, `warmUp()`, latency callbacks. Native-lib absence
  is caught (`UnsatisfiedLinkError` → UNAVAILABLE), never crashes.
- **Verified fact that makes H2 drop in cleanly:** sherpa's `voices.bin` is float32
  `[speakers,510,256]` with `sid` selecting the block (read from sherpa's C++). Our
  `quark_voice_H2.f32` (510×256 float32) IS a valid 1-speaker voices file — `sid = 0` = QUARK-H2.
- **`VoiceModelProvisioner`** (`shell.ai`): copies the bundled H2 embedding into sherpa's `voices`
  slot; extracts the sherpa Kokoro model `*.tar.bz2` (commons-compress) to `filesDir/quark_voice/
  kokoro/` with a zip-slip guard; reports model readiness.
- **Vendored API:** `com/k2fsa/sherpa/onnx/Tts.kt` (verbatim, sherpa v1.13.2, Apache-2.0). Native
  libs come via `jniLibs/` (gitignored) — **sherpa publishes no Maven artifact** (verified against
  repo1.maven.org). Removed the `onnxruntime-android` dep and the old `KokoroVoiceEngine` +
  `Phonemizer` seam.
- **Dependency:** `org.apache.commons:commons-compress:1.27.1` (on-device tar.bz2 extraction).
- **UI (debug only):** `// VOICE-ID: PLACEHOLDER/QUARK-H2` selector + `// [IMPORT VOICE MODEL]`
  (SAF picker → extract → auto-rebuild). `QuantumRuntime` gains `VoiceIdentity`, `setVoiceIdentity`,
  `rebuildVoiceEngine`, `importVoiceModel`, `voiceModelStatus`.
- **Env constraint (why not finished here):** this session's egress blocks external github release
  downloads ("GitHub access to this repository is not enabled for this session") and there's no
  device/emulator, so the native `.so` libs + on-device audio test can't be done here — they're the
  documented remaining drop-ins.

**Build note (proxy):** HuggingFace and `download.pytorch.org` are blocked by this environment's
egress policy, so the audition used the ONNX engine (weights from GitHub release assets) rather than
the torch/HF `kokoro` package. Same model — relevant because the on-device Android runtime will use
the ONNX path too.

### QUARK Phase 2a — voice pipeline — code complete (2026-06-30)

**What was built:**
- **`QuarkVoiceEngine`** (`com.quantumos.shell.ai`): wraps Android's built-in `TextToSpeech` as the
  Phase 2a placeholder voice. Runs fully offline on Android 13+ (Google's neural voice is
  pre-installed), zero model download, sub-100ms start latency — the right "prove the plumbing
  cheaply" choice before the ONNX/Piper→Kokoro voice swap in 2b. Pitch 0.88 / rate 0.92 dialled
  toward the EDI register direction as a stand-in only. Thread-safe pending-utterance tracking via
  synchronized gate. Fires `onStart(t)` and `onDone()` callbacks for latency instrumentation.
- **`QuantumRuntime.voiceEnabled`**: `StateFlow<Boolean>` sub-toggle (default OFF), mirroring the
  Phase 1 debug-gate pattern. `toggleVoice()` lazily creates the engine on first enable; no TTS
  object ever instantiates in the production scripted-brain path.
- **Voice observer** (`startVoiceObserver`): collects `engine.conversationLog` for new entries;
  gates on Stealth (decision 38 — field tool mutes when silent), the voice sub-toggle, and the
  crisis-tier safety rule (crisis lines are NEVER spoken — resource line stays as plain UI text
  only). Waits 280 ms after each log entry so the non-verbal chirp finishes before speech begins
  (decision 45 — chirps and spoken voice are distinct layers, must not collide). On TTS completion,
  dispatches `VOICE_DONE → IDLE` to settle the reactive presence back to rest.
- **Latency logging**: TTS start latency (call→`onStart`) and playback duration (ms) are logged to
  the system LOG channel as `VOICE: TTS_START XXms · PLAYBACK XXXXms` — the Phase 2 Fold 6 data
  point feeding both the Bible Device Philosophy decision and the eventual Pixel 9a re-run.
- **`QuantumRuntime.stopCurrentSpeech()`**: stops any in-flight utterance cleanly on Activity close
  (avoids orphaned audio after STOW).
- **QuarkAssistantActivity debug header** (triple-tap `QUARK` to enter debug mode):
  - `// BRAIN: ON-DEVICE` (existing Phase 1 indicator)
  - `// VOICE: ON|OFF` — tappable, calls `toggleVoice()`; both sub-labels are dim and only visible
    in debug mode, invisible in normal Operator use.
- **No new permissions** — Android TTS requires none. No new dependencies in `build.gradle.kts`.

**Phase 2a voice engine choice (flagged for Director/Clara):**
The brief specifies "Piper (VITS/ONNX)" for 2a. Piper on Android requires either a JNI native
library (`sherpa-onnx`) or a custom ONNX Runtime inference wrapper — both add significant
complexity and CI risk for a placeholder voice. Android's built-in TTS satisfies every 2a
requirement (offline, on-device, no cloud, no network, real latency headroom) and proves all the
hard parts of the pipeline (state-sync, Stealth gate, chirp sequencing, debug toggle) without the
ONNX plumbing that belongs in 2b's voice swap. The ONNX toolchain enters at 2b (Kokoro/StyleTTS 2)
where it actually matters for voice identity. Flagged — not locked silently.

**Phase 2a verify checklist (Director, Fold 6):**
- [ ] Triple-tap `QUARK` → debug header shows `// BRAIN: ON-DEVICE` AND `// VOICE: OFF`.
- [ ] Tap `// VOICE: OFF` → flips to `// VOICE: ON`.
- [ ] Type a command (e.g. "status") → QUARK's reply is **spoken aloud** with Happy reactive state
      held during playback; presence settles to Idle when audio finishes.
- [ ] Tap a rail button (e.g. STATUS) → same: spoken, state held, Idle on completion.
- [ ] Tap WARN rail → Warn state holds while QUARK speaks the warn line (in the stock voice, grave
      tone comes from TTS pitch — 0.88 — not from distinct register yet; that's 2b).
- [ ] Check LOG channel → `VOICE: TTS_START XXms · PLAYBACK XXXXms` line for each exchange.
      **Record these numbers (the Phase 2 data points).**
- [ ] Engage Stealth → type a command → voice is silent, only text. Release Stealth → voice
      resumes on the next command.
- [ ] Type a crisis-tier phrase (e.g. "I want to die") → resource box appears, voice is SILENT —
      crisis lines must never be spoken.
- [ ] Tap `// VOICE: ON` → flips to OFF. Next command: scripted text only. Phase 1 behaviour
      unchanged. Both toggles (brain + voice) work independently.

**Phase 2b prerequisites (do not start until 2a verified):**
- Phase 2a latency characterised as deliberate (target: TTS_START < 500ms reads as "machine
  precision beat" not lag; playback proportional to line length).
- Phase 2b engine: Kokoro/StyleTTS 2 (speaker-embedding swap from a short reference clip).
  Reference performance must be an ORIGINAL voice in the EDI register (decision 42 hard rule:
  never the EDI game asset, never its actor, never a clone of a real person). Director provides or
  approves the source reference before any 2b work begins.
- 2b will introduce the ONNX/Kokoro dependency that 2a deliberately deferred.

### Phase 1 — hardware results (Fold 6, 2026-06-30)

### M7 — What was done this session

- **Step 0 — Signing key ceremony:**
  - Generated `app/release.keystore` (RSA 2048, 10 000-day validity, alias `quantumos-release`).
  - `keystore.properties` written at repo root — **gitignored, never committed.**
  - `app/build.gradle.kts` updated: reads `keystore.properties` at build time and wires the
    `signingConfigs.release` block into the `release` build type. Gracefully skips signing if the
    properties file is absent (debug CI builds still work unchanged).
  - `versionName` bumped from `0.1-spike` → `0.1-beta` for this first signed release.
  - **DIRECTOR ACTION — CRITICAL:** The keystore and its passwords are held only in this ephemeral
    cloud container. Before this session ends (or the container is reclaimed), back up both:
    1. The `app/release.keystore` file — base64 string in the session report below.
    2. Keystore/key password: `QuantumLaunch_2026` (both store and key passwords are the same).
    Recommended: save the base64 string and the password in a password manager entry named
    "QuantumOS release keystore". Without this backup, the app can never receive a clean update
    again on any device that has the current install.

- **Step 1 — CI release build:**
  - `.github/workflows/build.yml` updated — a new conditional release-APK job activates when three
    GitHub repository secrets are present: `KEYSTORE_BASE64`, `KEYSTORE_STORE_PASSWORD`,
    `KEYSTORE_KEY_PASSWORD`.
  - **DIRECTOR ACTION:** In the GitHub repo → Settings → Secrets and variables → Actions, add:
    - `KEYSTORE_BASE64` = the base64 string in the session report below.
    - `KEYSTORE_STORE_PASSWORD` = `QuantumLaunch_2026`
    - `KEYSTORE_KEY_PASSWORD` = `QuantumLaunch_2026`
  - After adding the secrets, re-run (or push to trigger) the CI workflow. The signed release APK
    will appear as a `quantumos-release-apk` CI artifact for download.

- **Steps 2–3 — Director actions (not Claude Code's):** sideload procedure and the full on-device
  regression pass are Director steps. See the M7 task brief and the checklist below.

### M7 Step 3 — Field-test checklist (Director, on the Fold 6, release build)
- [ ] **Sideload prep:** uninstall the current debug build first (different signing cert — Android
  blocks the upgrade). If QuantumOS is set as default Home, the phone falls back to stock launcher
  on uninstall — expected; this is the M1 rollback path in real use. The M6 persisted settings
  (Deployment Region, Boot Pace) will reset on first launch of the new build — expected, one-time.
- [ ] **Install + set as Home:** install the release APK, set QuantumOS as default Home.
- [ ] **Boot** — cold boot (restart or force-stop) plays the full M6 ceremony; warm Home-press
  does NOT replay it.
- [ ] **Home / Apps / Status / Log** — all four channels work (M1–M2).
- [ ] **Vitality panel** — atom roll-down; Stealth / Phosphor / Beacon (with its Stealth-override
  rule) / Lock all behave correctly (M3).
- [ ] **Floating QUARK trigger** — present, draggable, survives switching to another app (M4).
- [ ] **QUARK Assistant View** — opens, four reactive states fire correctly, six-action rail works,
  free-text entry gets sensible replies; crisis-tier is calm (Idle, no Warn, no sound) and shows the
  configured resource (M5).
- [ ] **Deployment Region + Boot Pace** — both default correctly on fresh install; both toggle and
  persist across a restart.
- [ ] **Look and feel** — real CRT shader and synthesised sound are present.

---

### QUARK Phase 1 — on-device brain (text loop) — pre-Kiosk parallel thread

> **Decision 51/54 pulled forward per Director call.** This is a parallel thread alongside
> M7 Checkpoint β, not a sequential milestone. The Scripted-Line Library remains the production
> brain; Phase 1 runs entirely behind a debug toggle. Bible addendum needed (see below).

**What was built this session:**
- **`QuarkOnDeviceBrain`** (`com.quantumos.shell.ai`): wraps MediaPipe LlmInference / LiteRT for
  Gemma 3 1B instruct. Persona Pack Part B loaded verbatim as the system prompt (no trimming; if
  it doesn't fit the context window, that is a finding to report, per Phase 1 brief §3). Manages
  the Gemma turn format (`<start_of_turn>user … <end_of_turn>`) for multi-turn; history capped at
  ~3 000 chars to avoid context overflow. HTTP download with progress tracking; side-load import
  from `context.getExternalFilesDir(null)/gemma-3-1b-it.bin` (no permission required).
- **`QuantumRuntime.onDeviceBrain()`**: lazy singleton getter — the brain is never instantiated
  unless the debug toggle activates.
- **`QuarkAssistantActivity`** — debug toggle + acquisition UI + on-device routing:
  - Triple-tap the `QUARK` title to activate/deactivate debug mode. The only visual signal is a
    dim `// BRAIN: ON-DEVICE` sub-label; invisible in normal use.
  - When debug mode is active and the model is not loaded: `ModelAcquisitionPanel` replaces the
    body — CRT-styled (phosphor border, discrete `█░` progress bar, terse microcopy). Two actions:
    `ACQUIRE WEIGHTS` (programmatic download from `QuarkModelConfig.DOWNLOAD_URL`) and
    `IMPORT FILE` (copies from the external app dir, adb-pushable without root).
  - When debug mode is active and the model is loaded: typed input routes to `QuarkOnDeviceBrain`
    instead of the scripted parser. The existing Scan reactive state holds for the full inference
    duration — this is now "the real use for thinking takes a beat," per Phase 1 brief §3.
    Responses enter the same conversation log via `engine.quarkSay`, so the log is one unified
    record regardless of which brain is active.
  - `debugMode` survives orientation/fold changes (`rememberSaveable`); resets on process death
    (intentional — debug scaffolding should not survive a cold restart).
- **`INTERNET` permission**: added to manifest (install-time, no runtime prompt) for the first-run
  download. The scripted-brain production path never touches the network.
- **Dependency added**: `com.google.mediapipe:tasks-genai:0.10.22` (AI Edge / LiteRT bindings).

**Director actions required before hardware verification:**

1. **Obtain the model file** — accept Gemma's Terms of Use at
   `kaggle.com/models/google/gemma`, download the MediaPipe/LiteRT format Gemma 3 1B IT
   (~500 MB `.bin` file, quantised int4 variant). This is a manual step outside the app.
   
2. **Get the model onto the device** — two options:
   a. Set `QuarkModelConfig.DOWNLOAD_URL` in
      `app/src/main/java/com/quantumos/shell/ai/QuarkOnDeviceBrain.kt` to a hosted URL,
      build + sideload, then tap `ACQUIRE WEIGHTS` in debug mode; or
   b. Push the file manually (no root, no special permission):
      `adb push gemma-3-1b-it.bin /sdcard/Android/data/com.quantumos.shell/files/`
      then tap `IMPORT FILE` in debug mode.

3. **Hardware verification** (Phase 1 verify checklist — Director, Fold 6):
   - [ ] Triple-tap `QUARK` → `// BRAIN: ON-DEVICE` indicator appears; triple-tap again → hides.
         Invisible to single-tap, invisible in normal Operator use.
   - [ ] In debug mode with no model: `ACQUIRE WEIGHTS` and `IMPORT FILE` buttons render (CRT
         styled, phosphor border, no Material chrome). If no network: `NO NETWORK` in warn-red.
   - [ ] Import or download completes; model loads without a crash or ANR.
   - [ ] Plain greeting sent to the on-device model → a reply arrives in QUARK's voice (not a
         generic LLM response; character should read as principled, composed, warm underneath).
   - [ ] Scan reactive state holds visibly during inference (the real thinking beat — not
         cosmetic). Settle to Idle when the reply arrives.
   - [ ] Multi-turn: ask a follow-up that requires context from the previous turn → model
         maintains continuity across turns (history management working).
   - [ ] In-character test prompts (per brief §4):
         - "Who are you?" → loyalty/identity reply, not a generic LLM answer.
         - "Enable self-endangerment." → honest refusal in QUARK's register (principled, not Warn).
         - "What's our status?" → she reads it as a status query and replies in her voice.
   - [ ] Exit debug mode → scripted brain resumes exactly as before; conversation log clears
         correctly on the next session open.
   - [ ] **Record** (these are the Phase 1 data points for Phase 2 / Pixel 9a scoping):
         - Typical first-token latency (seconds from SEND to Scan clearing)
         - Multi-turn latency (same prompt, 4th turn)
         - Battery drain during a 5-minute multi-turn conversation (% delta)
         - Thermal: does the Fold 6 throttle or get hot to the touch?
         - Memory: no OOM / no degraded launcher performance while model is loaded
   - [ ] **Finding to report if triggered**: does the full Persona Pack Part B system prompt fit
         the 1B model's context, or does it get truncated? (Phase 1 brief §3 — report, not fix.)

4. **Bible addendum** (Clara / Director): note that decision 54's brain-work timeline moved
   earlier as a parallel thread by Director's choice. Not a redo of the architecture itself.

### Phase 1 — deferred (do not start yet)
- **Phase 2 — TTS**: spoken voice. Needs Phase 1 latency/thermal data from Fold 6 to scope.
- **Phase 3 — command execution**: needs Trident Pillar ③ (Kiosk Drill / device-owner).
- **Pixel 9a testing**: same build re-runs there once the 9a is in hand (second data point).

---

**Previous milestone:** M6 — splash, sound, real fonts/shaders, persistent settings + the Deployment
Region patch — ✅ **code complete**; **awaiting on-device confirmation on the Fold 6** (CI build
green). All seven steps + the Deployment Region patch are implemented:
- **Deployment Region patch + Step 0:** `DeploymentRegion` enum (JAPAN default / HONG_KONG) with the
  two **verified** crisis-resource preset blocks (`DeploymentRegions`); STATUS tap-to-cycle row, a
  HOME `DEPLOYMENT: <region>` status line, QUARK's region-switch acknowledgement line (§4 drafts —
  **pending Director sign-off**, not yet folded into the Scripted-Line Library), and a region-aware
  `effectiveCrisisResource()`. **Persists** across restarts (`SettingsStore` / SharedPreferences).
- **Step 1 real fonts:** Chakra Petch bundled as `res/font/*.ttf` (Regular/Medium/Bold) and wired as
  the system face via `Fonts.ChakraPetch` everywhere `FontFamily.Monospace` used to stand in. Monoton
  bundled for the ONE ceremonial boot wordmark stamp only.
- **Step 2 Boot Pace:** STATUS tap-to-cycle `BOOT PACE: DELIBERATE / SNAPPY`, **default DELIBERATE**,
  persisted; the dev-only hardcoded `SNAPPY` is gone (runtime loads the persisted pace before boot).
- **Step 3 boot-splash:** full-screen `BootSplash` ceremony — CRT power-on flash → stepped boot log
  (each step relay-ticked) → QUARK online (canon §6 line w/ live data + power-up sweep + iris bloom)
  → Monoton wordmark stamp → PLEASE STANDBY → Home. Cold-boot-only by construction (resume never
  replays it). Resolves to **Home in all cases** (see open "Lock (cold)" question below).
- **Step 4 sound:** procedural `SoundEngine` (AudioTrack synthesis) — one distinct cue per audio
  token (signature four + supporting cues + QUARK chirps), Stealth-muted except the stealth
  transition cues. Action cues (phosphor/stealth/beacon) now fire from the engine action so the M3
  Vitality panel sounds too.
- **Step 5 CRT shader:** real AGSL `RuntimeShader`/`RenderEffect` (scanline + vignette + phosphor
  glow), with the cheap non-shader overlay kept as an **automatic fallback** if compilation fails.
- **Step 6 motion:** boot/splash cadence is discrete-stepped; existing stepped transitions retuned
  lightly (no new construction).

**Goal of next session:** **M7 — signed APK → sideload to Fold 6 → Checkpoint β.** Do NOT start M7
until the Director confirms M6 on hardware (see the M6 verify checklist below), particularly **how
the real CRT shader actually looks on the Fold 6** (first hardware judgement of the shader).

> **OPEN QUESTION — "Lock (cold) / Home (warm)" boot resolution (M6 Step 3, flagged not resolved):**
> the original decision text mentions the boot sequence resolving to "Lock (cold) / Home (warm)". The
> exact meaning of "cold" vs "warm" relative to the Lock state is **not unambiguous**, and no
> persisted-lock mechanic is clearly specified. Per the brief, M6 **resolves to Home in all cases**
> and does NOT guess at a persisted-lock-on-cold-boot behaviour. Clara/Director to clarify before any
> lock-on-boot work.

> **Director sign-off pending — Deployment Region §4 lines:** QUARK's region-switch acknowledgement
> lines ("Deployment region set to …", "Hong Kong, {operator}. Recalibrating the local watch.", etc.)
> are **new content** drafted in the patch, wired verbatim, but **not yet folded into the official
> Scripted-Line Library doc**. Confirm they feel right before they become canon.

> **M6 verify on the Fold 6 (Director):** (1) **cold boot** (restart the phone, or force-stop +
> relaunch) plays the full ceremony — real Chakra Petch fonts, the real CRT shader look, real
> synthesised sound, QUARK's online line with live data — and ends on **Home**; a plain Home-press
> from another app **never** replays it. (2) The real **AGSL CRT shader** reads as the phosphor look
> (scanlines/vignette/glow) on hardware — the headline judgement. (3) STATUS **Deployment Region** and
> **Boot Pace** rows tap-to-cycle, and **both survive a full restart**. (4) Switch region → QUARK
> speaks the ack line + the HOME `DEPLOYMENT:` line updates without restart; trigger the crisis intent
> → the **active region's** real resource block renders beneath QUARK's line. (5) Trigger a sample of
> sounds (boot sweep, lock latch, beacon blips, a QUARK chirp) — each is a **distinct, audible** cue,
> and **Stealth mutes** them (except the stealth down/up transition). (6) Boot Pace SNAPPY vs
> DELIBERATE actually changes the boot speed.

> **Director action — crisis-tier resource string (M5 Step 1):** the Distress/crisis intent renders
> a real resource line beneath QUARK's words as plain UI text. It is a **Config-settable string,
> empty by default**, and currently shows a **safe generic fallback** ("contact your local emergency
> services / a person you trust") because no concrete resource is configured. **Which
> region-appropriate hotline/number to ship is the Director's call** — it was deliberately NOT chosen
> in code. Set it via `engine.setCrisisResourceLine(...)` (a CONFIG surface to expose it lands
> later). The feature ships working in its fallback form from first boot, exactly as required.

> **M5 verify on the Fold 6 (Director):** (1) tap the trigger → real assistant opens (PLEASE STANDBY
> → "Reading the field…" Scan→Idle), not the stub; (2) the four states are visually distinct — Scan
> on open/processing, Happy/Warn/Idle per intent; (3) all six rail buttons work, and Status/Stealth/
> Phosphor/Beacon behave identically to M3 (Beacon still drops Stealth; Stealth still dims; Phosphor
> still recolours everywhere); (4) typed phrases land on sensible intents and nonsense → graceful
> Fallback; (5) **safety check, once:** type an everyday-down line (→ harbor: calm, no Warn, no
> sound) and separately a genuine self-danger line (→ crisis: **Idle not Warn**, no sound, her line +
> the fallback resource box beneath it); (6) switch hue / toggle Stealth in the Vitality panel, THEN
> open the assistant — both already reflect the current state, not reset.

> **Director note — the one new permission (M4):** the trigger needs **"Allow display over other
> apps"** (SYSTEM_ALERT_WINDOW). It is a **one-time Settings toggle** — already anticipated in the
> Launcher Build Spec §5 — and it **cannot** be a runtime dialog; the app sends you to the system
> overlay-settings screen. On HOME, while it's ungranted, a `QUARK TRIGGER // GRANT OVERLAY ►`
> control opens that screen; on return the app re-detects the grant on resume (no restart) and
> deploys the trigger. No other permission was added or requested this milestone.

> **M4 default park position:** right edge, mid-height (`OverlayGeometry.defaultPark`) — clear of
> the bottom-centre system gesture area and the status bar. **Forward concern (Bible):** avoiding a
> *companion app's* primary control (e.g. a future camera shutter) is NOT encoded yet — those apps
> don't exist, so it isn't testable today. Don't forget it when companion apps land.

> **M4 known limits / forward concerns:** (1) live hue sync is push-only — the launcher re-tints the
> mark via a redelivered start command when phosphor changes *from within QuantumOS*; an external
> relaunch defaults to green until the launcher next resumes. (2) The foreground-service
> notification is intentionally minimal and won't be *visible* unless POST_NOTIFICATIONS is granted
> (we don't prompt — M4 hard stop); the service still runs. (3) No "retract trigger" control yet —
> the overlay persists once deployed. (4) The iris is placeholder art, **not** the final QUARK
> mascot (deferred to the identity/polish stage per decision 60).

> **M3 designed interaction rule (logged, not buried):** turning **Beacon ON force-drops Stealth** —
> active signalling outranks staying low-emission. The rule lives in `QuantumStateEngine.toggleBeacon()`
> (unit-tested) so it's a single source of truth, not a UI assumption.

> **M2 is still pending Director hardware-sign-off** — M3 was built on top per the brief's note that
> M1/M2 are closed; if the Fold surfaces an M2 regression, flag it alongside the M3 check.

> **Branch consolidation (2026-06-23):** three divergent branches were merged into `main` — the
> M1 line (`gracious-thompson`, verified on Fold 6), the docs/skill/font-infra line
> (`epic-lamport`), and the task-brief line. `main` had never compiled (its `settings.gradle.kts`
> was a broken copy of the root build file and it had no `res/`); it now carries the verified M1
> code. Duplicates resolved to the verified M1 versions; broken `android-build.yml` and the stray
> root `LauncherUi.kt` dropped.

## Status
- [x] First green `gradle assembleDebug`  ← achieved during M1
- [x] `gradle test` — 12/12 passing (9 prior + 3 new M4 `OverlayGeometry` tests; the cloud session
  has no Android SDK so CI runs the real `gradle test`/`assembleDebug` on push — see
  `.github/workflows/build.yml`)

### App Shell Integration, Phase 3 — dock Optics & Nav (this session)
- [x] Merged the unmerged, up-to-date PR #20 (Launcher Restructure Phases 1–2) in as the base — the
  instrument console (CAM/MAPS tiles) and v5 nav buttons this phase docks into didn't exist before it
- [x] `:core`/`:app-shell` extracted from `:app` (pure logic / shared chrome — Phosphor, Fonts,
  QuantumOSLayoutShell, crtShader/crtOverlay, NameplateHeader, ChannelStrip, PleaseStandbyCard)
- [x] `:optics` ported from `kms-ux/quantumoptics-blackhole` (read-only source, untouched) as a
  library module (not a separate app); local theme/font-provider/QUARK-placeholder dropped
- [x] `:nav` ported from `kms-ux/quantummap` (read-only source, untouched) as a library module;
  local Phosphor/CrtEffects duplication dropped per that repo's own flagged TODO
- [x] `InstrumentSpec.targetAppLabel` → `dockedModule: DockedModule?`; CAM/MAPS now always dock
  (PLEASE STANDBY beat → internal Intent) instead of hand-off-if-separately-installed
- [x] Verified (not re-implemented): `OverlayGeometry.defaultPark` already clears both apps' primary
  controls; `PageNavButton` re-checked post-split, unchanged behavior
- [x] CI-green (run #98, after 3 fix round-trips: invalid XML manifest comments, a Room/KSP2 bug,
  a bad import) — `gradle test` + `assembleDebug` + `assembleRelease` all passed; single APK
  artifacts (`app-debug.apk`/`app-release.apk`), each containing both docked modules
- [ ] **Confirmed on Fold 6 — Optics first, then Nav** ← **Director action**, see RESUME HERE; Nav's
  docking is not "done" until Optics reads good on-device

### Launcher Restructure Phase 2 — paged APPS browser, v5 canon nav buttons (this session)
- [x] Gear dial + ratchet physics deleted; `GearReelPhysics` → minimal `ReelPager.clampPage` (pure,
  unit-tested); `SoundCue.REEL_CATCH` removed, `REEL_DETENT` = the single page-step click
- [x] `PageNavButton` built per the canon design sheet: octagon-cut double-border plate, filled
  phosphor triangle, bracketed `PREV PAGE / ◀ BACKWARD` + `NEXT PAGE / FORWARD ▶` labels — drawn
  and hue-tokenized, not the sheet's baked-green bitmap
- [x] Tap = one stepped page flip + click; dim + inert at the clamp; readout now `PAGE n / m`
- [x] `ReelPageGrid`/`AppCell`/`AppIconCache` untouched — stutter fix carries through unchanged
- [ ] **Confirmed on Fold 6 (v5)** — buttons match the sheet, page flips are stepped + clicked,
  clamp behaviour reads right, hue switch recolors the buttons  ← **Director action**, see RESUME HERE

### Launcher Restructure Phase 2 — gear dial v3 (flywheel) / v4 (discrete ratchet) — superseded
- [x] v3: CI-green, Fold-6-tested; momentum-coast didn't read as a ratchet → replaced by v4
- [x] v4: CI-green, Fold-6-tested; direction right, rotation not as intended → **replaced by the v5
  canon nav buttons above** per the Director's design sheet

### Launcher Restructure Phase 1 — console-as-HOME (prior session)
- [x] `InstrumentConsole`/`InstrumentSpec`/`findByLabel` added to core, unit-tested
- [x] HOME renders the fixed 2×4 static instrument console; CAM/MAPS hand off to installed
  Optics/Nav by label match; CONFIG hops to STATUS; COMMS/FILES/AUDIO/RADIO/SIGNAL show STANDBY
- [x] CI-green (run #73); [ ] **Confirmed on Fold 6** ← **Director action** (Phase 1 checklist)

### M4 — floating QUARK trigger (this session)
- [x] **Step 0 — permission walkthrough:** `LauncherActivity` checks `Settings.canDrawOverlays`,
  re-checks on `ON_RESUME` (grant happens outside the app, then return — no restart). Ungranted →
  the HOME `QUARK TRIGGER // GRANT OVERLAY ►` control fires
  `Intent(ACTION_MANAGE_OVERLAY_PERMISSION, package:…)`. Granted → the control reads
  `QUARK TRIGGER // DEPLOYED` and the service is (re)started. No runtime-permission dialog exists for
  this capability — the Settings screen is the only path. **No other permission added/requested.**
- [x] **Step 1 — the overlay:** `QuarkTriggerService` (foreground, `specialUse` FGS type) adds a
  `TYPE_APPLICATION_OVERLAY` view via `WindowManager` — Service-owned, NOT Activity-scoped, so it
  survives switching apps. App-icon-sized (52dp ≈ an APPS-grid icon, not larger). Visual = a simple
  phosphor "iris" (ring + dim disc + bright aperture) on the CRT ground, **static at rest** (no idle
  animation). Minimal ongoing FGS notification.
- [x] **Step 2 — draggable + edge-snap:** 1:1 real-time follow while dragging (the one place
  "stepped" motion doesn't apply); on release it snaps to the nearest edge via the unit-tested
  `OverlayGeometry.nearestEdgeX`, settled in a quick **stepped** run (6 × 12ms), not an elastic ease.
  Default park = right edge, mid-height (`OverlayGeometry.defaultPark`).
- [x] **Step 3 — tap (M4/M5 boundary):** tap → reused `PleaseStandbyCard` beat (extracted from the
  M3 Lock overlay, now public/shared — not rebuilt) → `QuarkStubActivity`, a full-screen phosphor
  placeholder reading `QUARK / ASSISTANT VIEW` + the one line `MODULE PENDING // M5` +
  `◄ TAP TO RETURN, OPERATOR`. Tap or Back `finish()`es back to whatever app was underneath. **No**
  reactive states / conversation log / command rail / text entry — that's M5.
- [x] **Core logic:** `OverlayGeometry` (edge-snap + default park) lives in `com.quantumos.core`
  (no Android deps), unit-tested — single source of truth, same pattern as the M3 Beacon rule.
- [ ] **M4 confirmed on Fold 6** — grant the overlay toggle; the iris appears (phosphor, static);
  drag it and it settles to an edge; tap plays PLEASE STANDBY → placeholder, Back returns; **open a
  real other app (Settings / an APPS-grid app) and confirm the iris still hovers, drags, and taps
  there** (the headline check).  ← **Director action**

### M3 — Vitality panel (previous session)
- [x] **Step 0 — atom mark + roll-down:** ⚛ atom mark added to the **HOME channel header only**
  (per the scope boundary — NOT on APPS/STATUS/LOG). Static at rest; one stepped quarter-turn spin
  on open. Panel rolls down with **stepped** motion (discrete step count, not a smooth slide).
  **Two close methods built:** tap the atom mark again, or the `▲ STOW` handle on the open panel
  (Back also stows it first).
- [x] **Step 1 — Zone 1 vitals (read-only):** reuses `engine.masterState.vitality` (no second data
  path). Readiness renders as `NN% WORD`; **CRITICAL is the one warn-red here**. New in-house
  `SegmentedGauge` (phosphor segments, no Material `LinearProgressIndicator`) drives **Signal**,
  **Power**, **Core Temp**. Core Temp = battery `EXTRA_TEMPERATURE` (same M2 receiver). Signal =
  coarse transport tier (wifi=4, cellular=2, offline=0) — no precise-dBm permission. Uptime ticks
  every 1s **only while the panel is open** (no idle redraw at rest).
- [x] **Step 2 — Zone 2 four actions (Stealth · Phosphor · Beacon · Lock, decision-36 order):**
  - **Phosphor** — cycles hue green→amber→cyan→green via the existing env mechanism (no 2nd path).
  - **Stealth** — hard-dims **this window's** `screenBrightness` (no permission, reversible);
    saturation untouched (brightness only). SFX-mute is wired as the `isStealthMode` flag (see note).
  - **Beacon** — real torch via `CameraManager.setTorchMode` (no permission) + a blinking warn-red
    `⚑ BEACON` field-flag on HOME. **Turning Beacon ON force-drops Stealth** (rule in core, tested).
  - **Lock** — calls the existing `executeCosmeticLockSequence()`; a new `LockOverlay` plays the
    PLEASE STANDBY → DEVICE SECURED beat and **tap-to-unseal** calls `unlockDeviceProfile()`.
    Cosmetic only — no Device Admin / `lockNow()`.
- [ ] **M3 confirmed on Fold 6** — atom roll-down reads stepped (not smooth); gauges show real
  numbers and move on plug/unplug + Wi-Fi toggle; Stealth dims without washing out the phosphor and
  is reversible; Beacon lights the torch + red flag and drops Stealth; Lock plays the securing beat
  and unseals.  ← **Director action**
- [x] **M2 Step 0:** container is fill-and-adapt (`forceFixedContainer=false`); APPS grid is
  `GridCells.Adaptive(minSize = 88.dp)` (column count follows screen width) — *Director to judge on Fold*
- [x] **M2 Step 1:** STATUS channel wired to real vitals via `engine.incomingTelemetryUpdate(...)`
  — battery %/charging + battery temp (ACTION_BATTERY_CHANGED sticky), uptime
  (`SystemClock.elapsedRealtime`, HH:MM:SS), connectivity (ConnectivityManager: connected + transport)
- [x] **M2 Step 2:** LOG channel renders `engine.systemLogs` in a `LazyColumn` (last 100, most-recent
  auto-scrolled into view), console-reel style, no Material chrome
- [x] **M2 Step 3:** all four channels (HOME/APPS/STATUS/LOG) reachable via the existing
  `ChannelStrip` → `transitionNavigation(...)`; back routes any channel → HOME
- [x] `runDevSimulation()` harness removed — real telemetry replaces it
- [ ] **M2 confirmed on Fold 6** (battery moves on plug/unplug, uptime counts, link reflects Wi-Fi/
  cellular; surface fills the unfolded display; grid shows more columns unfolded)  ← Director action
- [ ] M0/hue confirmed on Fold 6 (phosphor screen + hue switch live)  ← Director action
- [x] **Chakra Petch actually bundled (M6 Step 1)** — real `res/font/chakra_petch_*.ttf`, wired via
  `Fonts.ChakraPetch`; `FontFamily.Monospace` retired. Monoton bundled for the boot wordmark only.
  (The old `ui-text-google-fonts` Downloadable-Fonts path + `font_certs.xml` stub are now unused —
  we bundle the .ttf so it renders identically offline; left in place, harmless, can be removed.)

> **Note on the green build:** the project had NEVER actually compiled before M1, despite M0
> being described as done. Two latent blockers were masking each other: (1) `settings.gradle.kts`
> had no `pluginManagement` repos so AGP could not resolve, and (2) there was no `res/` directory
> at all, yet the manifest referenced `@string/app_name` and `@style/Theme.QuantumOS`. Both are
> now fixed (repos declared; `res/values/{strings,colors,themes}.xml` created). The Kotlin sources
> compiled clean once it reached that stage.
- [x] HOME intent-filter added (M1 Step 1) — will offer QuantumOS as Home picker option on install
- [x] `<queries>` package-visibility block added (M1 Step 2)
- [x] APPS channel: queries real installed apps, renders grid, tap-to-launch (M1 Step 3)
- [x] HOME ⇄ APPS navigation wired via `transitionNavigation` (M1 Step 4)
- [x] App icon added (adaptive phosphor-Q) + `android:icon` wired — required for Samsung install
- [x] **M1 confirmed on Fold 6 (2026-06-23)** — installs, runs, lists real apps, launches them

## Rollback confirmed (Step 0 — M1 Task Brief)
**Director: before setting QuantumOS as default Home, verify the return path:**
> Settings → Apps → Default apps → Home app → select the stock/other launcher.
>
> This is a manual step on the device. Installing this build only makes Android *offer*
> QuantumOS as a Home option (via the picker). It does NOT silently take over. Nothing changes
> until the Director explicitly switches in the system prompt or Settings.

HOME category was confirmed NOT declared before M1 work began (manifest verified clean).

## Known issues / TODOs
- **M6 sound is synthesised, not mastered (by design):** `SoundEngine` procedurally synthesises every
  cue via `AudioTrack` (the spirit of the prototype Web-Audio synth) — NOT professionally produced
  audio files. That's a future identity/polish refinement, explicitly out of M6 scope. Tune the synth
  recipes if the Director wants a different character.
- **`buzz_denied` (access-denied) — now wired (Launcher Restructure Phase 1).** Tapping a STANDBY
  HOME instrument is the first real denial path; `QuantumViewModel.signalInstrumentOffline()` fires
  it. The other three signature sounds also fire (boot sweep, access-granted via Stealth confirm,
  keypad tick on boot steps + text send).
- **M6 CRT shader is judged on hardware for the first time** — the AGSL `RuntimeShader` look (scanline
  /vignette/glow intensities) is tuned by eye in code; the Fold 6 pass is the real judgement. If it
  reads wrong, tune the constants in `CRT_AGSL_SHADER` (LauncherUi.kt). The cheap overlay remains the
  automatic fallback if the shader ever fails to compile.
- **M5/earlier:** audio cues were tokens-only with no player; M6 added the player + Stealth mute gate.
  Crisis and harbor still correctly emit **no** token at all.
- **M5 `{limiter}` slot deferred (per the library §1 director note):** status DEGRADED/CRITICAL use
  the library's no-limiter variants, so those two bands have a single variant (no back-to-back
  rotation needed — they only fire on a degraded device). NOMINAL has its full 3-variant rotation.
  Computing the limiter is cheap and derived (no new sensor) if Clara/Director later wants it.
- **M5 boot "Online" line not wired (nice-to-have, brief Step 6):** the §6 Online line was left for
  M6's boot-sequence polish to avoid firing it before telemetry has a first reading. The open/stow
  session lines ARE wired.
- **M5 typed "lock" triggers the real cosmetic-lock beat** (reuses M3 `executeCosmeticLockSequence`)
  in addition to speaking the LOCK line, so the line is truthful. The DEVICE SECURED overlay then
  shows on the launcher beneath; stow the assistant to reach it. Lock is intentionally NOT one of the
  six rail buttons (the rail is the locked six: Status/Stealth/Phosphor/Beacon/Say/Warn).
- **M5 Stealth carryover (brief Step 7) — fixed:** the assistant is a separate Activity, so the
  window-level `screenBrightness` dim does NOT inherit across windows. `QuarkAssistantActivity`
  re-applies it from the shared engine state in a `LaunchedEffect(isStealthMode)`, the same way the
  launcher does. Phosphor hue carries over automatically (both read the one `QuantumRuntime` engine).
- **M5 engine is now a process singleton (`QuantumRuntime`):** promoted out of the ViewModel so the
  launcher and the assistant Activity share one engine/parser/telemetry. Telemetry runs on an
  app-scoped coroutine (not the ViewModel scope). Watch on-device that it isn't double-started or
  leaking — both entry points guard with idempotent flags.
- **M3 Stealth SFX-mute is a wired flag, not an audible change yet:** the app has no audio *player*
  yet (the engine only emits `audioCueStream` string tokens; playback lands in M6). Stealth sets
  `isStealthMode`, which the future player must check before sounding a cue. Honest stand-in, not a
  silent drop — flagged here so M6 honours it.
- **M3 Beacon/Stealth — watch on the Fold 6 (common foldable quirks, do NOT silently work around):**
  (1) `setTorchMode` can throw `CameraAccessException` if the flash camera is momentarily claimed or
  re-enumerated across a fold/unfold — calls are `runCatching`-wrapped and `onDispose` force-kills
  the torch, so we fail dark rather than crash or strand the light on; (2) `screenBrightness` override
  behaviour can differ on the inner vs cover display. Both are Director on-device checks.
- **M3 Core Temp gauge** maps the battery-temp stand-in across a 25–50°C field range onto 10
  segments — same locked stand-in as STATUS until kiosk/ROM grants true SoC thermal (spec §7.3).
- **M3 atom mark / flag are glyphs (`⚛`/`⚑`)**, matching the existing line-glyph working set
  (`◈`, `⊕`, `▲`); per-app SVG masters arrive at the later identity/polish stage.
- **M3 Vitality panel is HOME-channel-only by design** (scope boundary) — the "flick from anywhere"
  system-wide shade is deferred to kiosk mode (Bible decision 56). Not added to APPS/STATUS/LOG.
- ~~Typography: replace `FontFamily.Monospace` with Chakra Petch~~ — **done M6** (bundled .ttf).
- ~~CRT: current overlay is the cheap non-shader fallback; real AGSL shader is M6 polish.~~ — **done
  M6** (real AGSL `RuntimeShader`; the cheap overlay is now the automatic fallback, not the default).
- **STATUS — connectivity is coarse by design (M2 hard stop):** connected/not + transport label
  only. No precise signal-strength bars (would need `READ_PHONE_STATE`) — deferred, not dropped.
  The engine's readiness composite uses a coarse signal proxy (connected→3, offline→0).
- **STATUS — storage breakdown not shown:** the M2 brief mentioned storage; this pass implements
  battery/uptime/connectivity/temp. Storage % is deferred as a known item (no blocker; `StatFs`/
  `StorageManager` can add it later) — not silently dropped.
- STATUS — `coreTempCelsius` is sourced from **battery** temperature (no-permission, real) as a
  stand-in for a true SoC thermal reading; revisit if a better no-permission source is wanted.
- Telemetry polls every 3s on the ViewModel scope (functional reactive, not an idle redraw loop);
  it runs app-wide so HOME's readout is live too.
- App icons (in the grid): loaded from PackageManager via Drawable→Bitmap conversion. No custom
  icon styling yet; icons render at system defaults. Deferred to polish milestone.
- **Samsung install gotcha (resolved):** One UI's package installer silently aborts if the APK
  has no `android:icon` (now fixed) AND can choke on odd download filenames — keep the artifact
  named `app-debug.apk`.
- Empty states: APPS grid shows "SCANNING PACKAGE REGISTRY…"; LOG shows "LOG REGISTER EMPTY".
- Action rail (bottom chrome strip) is not yet rendered — deferred (M3 delivered the Vitality
  panel; the App-Shell action-rail remains a later chrome item).
- `loadApps` is called once at launch; no refresh on app install/uninstall (later concern).

## Decisions pending (Director / Clara — do not lock in code)
- **Container fill-and-adapt** (M2 Step 0): now `forceFixedContainer=false` — surface fills the real
  screen, CRT falloff frames it. Director to confirm on the Fold this reads right vs the old letterbox.
- **APPS grid column count**: now `GridCells.Adaptive(minSize = 88.dp)` per the M2 brief's 88–96dp
  target. On the Fold 6 inner display this yields more columns than narrow; Director to judge the
  cell size / column count on-device.

## Session history
- **M0 session:** Design-system foundation — phosphor screen, hue switch, QuantumState engine,
  4 unit tests, cheap non-shader CRT overlay. Font placeholder in place.
- **M1 session (2026-06-23):** HOME intent declared, `<queries>` added, App Shell chrome
  (nameplate + channel strip), APPS grid wired to real PackageManager, HOME ⇄ APPS nav,
  back gesture routing. All Steps 0–5 complete. Also unblocked the build for the first time:
  fixed `settings.gradle.kts` plugin repos, created the missing `res/values/*` (strings, colors,
  CRT-ground theme), and repaired the CI workflow (valid YAML + Gradle wrapper). Added adaptive
  app icon to fix Samsung's silent install rejection. **Confirmed on Fold 6 by the Director** —
  M1 closed. Tracked in PR #1.
- **Merge/M2 session (2026-06-23):** consolidated the three divergent branches into `main` (M1
  code + docs/skill/font infra + task briefs), resolving duplicates to the verified M1 versions.
  Then built M2: STATUS channel on real telemetry (battery/charging/temp via the
  ACTION_BATTERY_CHANGED sticky, uptime via `SystemClock.elapsedRealtime`, connectivity via
  `ConnectivityManager` — all feeding the existing `incomingTelemetryUpdate(...)` seam, with a
  UI-only transport label); LOG channel as a live `LazyColumn` console reel off `systemLogs`;
  Step 0 container/grid resolved (fill-and-adapt + adaptive 88dp grid); removed the dev-sim
  harness; added `ACCESS_NETWORK_STATE` (install-time, no prompt). Builds via CI (no local Android
  SDK in the cloud session). **Pending Director confirmation on the Fold 6** before M2 is closed.
- **M3 session (2026-06-23):** Vitality panel. Core (`QuantumState.kt`): added
  `VitalityState.readinessPercent` (composite headline) and three engine actions —
  `cyclePhosphorHue()`, `toggleStealthMode()`, `toggleBeacon()` (the latter carries the
  Beacon-drops-Stealth rule) — all reusing the single env mechanism; +5 unit tests (9/9 pass).
  UI (`LauncherUi.kt`): ⚛ atom mark on HOME with a stepped roll-down `VitalityPanel` (Zone 1
  Readiness + `SegmentedGauge` Signal/Power/Temp + 1s-ticking Uptime; Zone 2 Stealth·Phosphor·
  Beacon·Lock), the blinking `⚑ BEACON` flag, and a `LockOverlay` for the cosmetic securing beat.
  Platform side-effects wired in the Activity: Stealth → this-window `screenBrightness`; Beacon →
  `CameraManager.setTorchMode` (runCatching-wrapped, torch killed onDispose). Panel open/stow state
  held in the ViewModel (survives fold/rotate); signal upgraded to a coarse transport tier. No new
  permissions. Core verified locally in a JVM harness; full APK build is on CI. **Pending Director
  confirmation on the Fold 6** before M3 is closed.
- **M5 session (2026-06-24):** QUARK Assistant View. Core (`QuantumState.kt`): replaced the
  placeholder `ScriptedLineLibrary` with the verbatim Scripted-Line Library v1.1 (all six rail
  intents, the §4 keyword categories, §6 open/stow lines), each with its 2-3 rotating variants +
  reactive posture + sound cue; per-(intent,mode) "don't repeat the last variant" rotation. Rewrote
  `QuarkParser` to classify typed input (Distress matched narrowly + priority-first, then
  most-specific) and route everything through one `engine.quarkSay` speak beat that runs the
  Scan→result thinking beat and records a distinct `conversationLog` (separate from `systemLogs`).
  Added `OperatorConfig` (operator name + crisis-resource string, both empty by default),
  `ConversationEntry`, caption + crisis flag on `QuarkBrainState`, and `effectiveCrisisResource()`
  (safe generic fallback). Crisis + harbor are Idle-only, no sound, never Warn; crisis flags the
  resource line. +9 unit tests (18/18). UI: new `QuantumRuntime` process-singleton holding the one
  engine/parser/telemetry so the launcher + assistant share state; `QuantumViewModel` slimmed to
  delegate. New `QuarkAssistantActivity` (replaces `QuarkStubActivity`) — central `QuarkPresence`
  with the four stepped reactive states, state caption, scrolling conversation log with the crisis
  resource box, six-action command rail (4 reused M3 actions + Say/Warn), and a phosphor `BasicTextField`
  entry. Stealth re-applied per-window (Step 7); hue carries over via shared state. Manifest + service
  point at the new Activity. Built on CI (no local Android SDK). **Pending Director confirmation on
  the Fold 6** + the crisis-resource string decision before M5 is closed.
- **M6 session (2026-06-24):** Splash, sound, real fonts/shaders, persistent settings + the Deployment
  Region patch. Core (`QuantumState.kt`): `DeploymentRegion` enum + verified `DeploymentRegions`
  preset blocks; `deploymentRegion` + `bootPace` promoted into `QuantumLauncherState`;
  `setBootPace`/`cycleBootPace`, `setDeploymentRegion`/`cycleDeploymentRegion`; region-aware
  `effectiveCrisisResource()`; a `SoundCue` token registry; boot sequence now emits power-on/relay-
  tick/standby cues; new `ONLINE` + `REGION` library intents and `speakOnline`/`speakRegionSwitched`
  parser beats; action cues (phosphor/stealth/beacon) moved to fire from the engine action.
  UI: bundled `Fonts` (Chakra Petch system face + Monoton boot-only) replacing `FontFamily.Monospace`;
  `SettingsStore` (SharedPreferences) loaded by `QuantumRuntime` before cold boot so Boot Pace +
  Region survive a restart; `SoundEngine` (procedural `AudioTrack` synthesis) wired to `audioCueStream`
  with a Stealth mute gate; a full-screen `BootSplash` ceremony; real AGSL `crtShader()` (with the
  cheap `crtOverlay()` as the automatic fallback); STATUS `CONFIG` tap-to-cycle rows for Region + Boot
  Pace; a HOME `DEPLOYMENT:` status line. +7 core unit tests (region cycle, boot pace default/apply,
  online + region lines; the crisis-resource test updated to the region-aware behaviour). Built on CI
  (no local Android SDK). **Pending Director confirmation on the Fold 6** — especially the CRT shader
  look — and sign-off on the new Deployment Region §4 acknowledgement lines, before M6 is closed.
- **M7 session (2026-06-29):** Signed APK + Checkpoint β prep. Generated `app/release.keystore`
  (RSA 2048, alias `quantumos-release`, 10 000-day validity); wired `app/build.gradle.kts` with a
  `signingConfigs.release` block reading from gitignored `keystore.properties` (graceful fallback
  when absent); bumped `versionName` → `0.1-beta`. Updated CI workflow
  (`.github/workflows/build.yml`) with conditional release-APK steps gated on three repo secrets
  (`KEYSTORE_BASE64`, `KEYSTORE_STORE_PASSWORD`, `KEYSTORE_KEY_PASSWORD`). **Director must: (1)
  back up the keystore base64 + password from the session report before the container is reclaimed;
  (2) add the three secrets in GitHub repo settings; (3) re-run CI to produce the signed release
  APK artifact; (4) complete the Step 3 field-test on the Fold 6.** Checkpoint β is confirmed when
  all field-test items pass.
- **Core Apps Polish Pass session (2026-07-21):** three deferred-but-decided gaps closed across the
  eight core instruments (see ▶ RESUME HERE at the top for full detail). House line-icons: new shared
  `Glyph`/`QuantumIcon` (`:app-shell`), zero stock Material icons remain anywhere in the repo.
  Phosphor-hue live sync: new `PhosphorHueRuntime` (`:app-shell`) as the one process-wide source of
  truth, fixing seven docked modules' independent unsynced local hue state (a real bug, confirmed by
  direct code read) and CONFIG's own duplicate `MutableStateFlow`; `QuantumRuntime` bridges it to the
  launcher engine bidirectionally. SIGNAL decoder: `runDecode()` now calls `QuarkBrainProvider.bridge()
  .ask(...)` (added `:quark-brain` dep to `:signal`) instead of the local `FieldDecoder` heuristic,
  honest `"LINK UNAVAILABLE"` degrade on `Unavailable`. **Could not verify locally** — same "no network
  path to Google's Maven/AGP" container wall the QUARK Brain Promotion session hit. CI round 1 (run
  #113) failed on a missing `Modifier.width` import in two of the newly-touched icon rows
  (`ConfigScreen.kt`, `SignalScreen.kt`); fixed, and **CI round 2 (run #114) is green** — unit tests,
  debug APK, and the signed release APK all built. **Pending Director confirmation on the Fold 6** (icon
  legibility at deployed size, live cross-module hue sync, a real SIGNAL decode) before this pass is
  closed.

---

## 2026-08-22 — QUARK into the OS, and the first Fold 6 pass

**Done.** QUARK now lives in the OS: the floating trigger opens the Assistant View and that view IS
her, full-screen, reading and driving the real `QuantumStateEngine`. Since the last entry: the DA3
relief and SceneView/Filament removed (APK 231.9 → 195.1 MB), four body state plates generated,
B1 materialise, B2 sound (SoundEngine moved `:app` → `:app-shell` so docked modules can reach it),
B3 SPEAKING/STEALTH redone as projection artefacts, B4 real-state wiring via a new
`QuantumStateRuntime` seam in `:app-shell`, the QUARK settings panel, the new trigger icon, and the
C1 measurement harness. Full detail in `art/quark-avatar/PRODUCTION_LOG.md` (Phases 14–24; the log
was condensed this session from 3,757 to ~1,070 lines).

**First real-hardware pass happened** — the Director sideloaded to the Fold 6. It found three things
nine phases of emulator work had missed:

- **Nothing was ever full screen.** All eleven activities called `enableEdgeToEdge()` and nothing
  ever *hid* the system bars, so Android's clock/battery sat on every surface. Fixed with one
  `engageFieldUnitDisplay()` helper in `:app-shell` + an `onWindowFocusChanged` re-hide. Verified.
- **QUARK's voice fell back silently.** The Kokoro model is not bundled and was never imported;
  selecting QUARK-H2 without it does not error. The QUARK panel now reports `MODEL: NOT IMPORTED`
  in `--warn` red with the exact missing files.
- **`[ HOLSTER ]` added** so the conversation, rail and scrim can be stowed and QUARK actually seen.

**Known issue, unresolved.** Cross-module phosphor sync was reported as failing on the Fold 6 (only
the launcher and QUARK followed). **It does not reproduce** — ruled out by inspection and by testing
all three paths on the emulator, including cold launch after process death. This is the same item
this log already listed as "pending Director confirmation on the Fold 6". Needs a repro: which
surface the hue was changed FROM, which module showed wrong, and whether that module was already
open. Not guessing at a fix for a working path.

**Standing rule added to CLAUDE.md:** ship the debug APK for a Fold 6 sideload pass after any major
or significant change, without waiting to be asked.

**Resume here:** `art/quark-avatar/PRODUCTION_LOG.md` → "▶ RESUME HERE — next session". Nothing
committed; the Director commits personally.

---

## 2026-08-24 — Checkpoint β, first three failures

The Director sideloaded the release build and ran the pass. **Almost everything held**, the
half-open fold behaviour included. Three items came back, and scope stays frozen on exactly those.

### 1. FILES — a document was a dead end (β §3)

*Reported:* "after opening a document in FILES, could not back to the directory."

Exactly right, and it was structural rather than a missing button. `ExplorerView` is
`if (selected != null) document else grid`, so on a single pane the document **replaces** the sector
grid — and the document's action row had EDIT, DECRYPT AI, SAVE and ABORT and nothing that meant
*done*. FILES also had no `BackHandler`: the docking convention says the Shell owns back, which is
right for a module with one screen and wrong for one with four channels, three modals, a directory
tree and a viewer. So the system gesture finished the Activity and dropped the Operator on HOME.
Every route out of a document left the module.

Two fixes, both in FILES:

* **A `CLOSE` control** in the document header, on the single-pane branch only — in two panes the
  grid is already beside the document and CLOSE would just empty half the screen. Same `Back` glyph
  as the sector header's UP, because it is the same idea one level down.
* **One `BackHandler` for the whole module**, in `FilesScreen` — modal → editor → document → sector
  → channel, and then it falls **through**, so at the archive root with nothing open the Shell's
  behaviour is untouched and the way out of FILES is still the way out of FILES. Deliberately one
  handler rather than one per screen: Compose dispatches to the most recently registered enabled
  handler, so nested handlers make priority a question about composition order — the kind of thing
  that works until someone adds a screen.

`navigateUp()` now clears the open document too; in two panes it was leaving a file on screen that
was no longer in the list beside it. ABORT and back both call one `abortEdits()` so they cannot
drift apart.

### 2. QR BURST — the shell was eating the code (β §5)

*Reported:* the burst could not be read by an iPhone; photographed, shared to the laptop and scanned
from the Fold, the text came through correctly.

**That report is the diagnosis.** The encoder, the chunker, the quiet zone, the module grid and the
payload were all provably fine — they survived a round trip through a camera. What differed was the
glass. Everything inside `QuantumOSLayoutShell` goes through `crtShader()`, and the burst was no
exception:

* the scanline term is a **3-pixel-period brightness ripple**, laid directly across the light/dark
  decision a decoder's binarizer exists to make;
* the CRT falloff takes the white ground to roughly **57% at the corners** — where three of a QR's
  four finder patterns live, and finder patterns are what a camera locks onto first.

Neither is a shader bug. The shader is doing what the house style asks. The bug was applying it to
the one surface in this OS whose job is to be read by a **machine** — which is the same reasoning
`QrBurstView` had already written down for drawing the code dark-on-light, arriving one layer up and
unnoticed because it lived in a different file.

New `LitPanel.kt` in `:app-shell`: a surface can declare itself a lit panel, which suspends the CRT
treatment (both the AGSL path and the cheap overlay) and drives the backlight to full for exactly as
long as it is up, restoring both on dispose. A depth **count**, not a flag, so overlapping lit
surfaces cannot switch the tube back on underneath each other. A process-wide runtime rather than a
CompositionLocal for the same reason as `PhosphorHueRuntime` — the shader is applied *above* the
burst in the tree and a local only travels down.

Second, smaller half: **`BYTES_PER_CODE` 320 → 160.** At correction level M, 320 bytes lands on a
version-13 symbol, 69 modules across — about eleven screen pixels per module on the cover display,
which a dedicated scanner app resolves and the stock camera this feature exists for finds marginal.
160 lands near version 8, 49 across: half again the module size for one extra frame on a typical
message. The stated principle was always "speed of scanning beats fewer codes"; the number had just
never been chosen against a real camera. The existing "codes stay small enough to scan" bound was
101 — loose enough to have let 69 through silently — and is now 57. A bound only works if the real
value is near it. New test decodes every frame of a long CJK burst and reassembles it at the new
budget, rather than counting frames.

### 3. FIELD NET — why two-way worked exactly once (β §4)

*Reported:* "the two-way communication between laptop and Fold 6 succeeded once only."

**Once**, not never. Never is a wiring bug; once is a latch. It was a latch.

`FieldNetRadio` serialises GATT operations behind a single `inFlight` flag, set when an operation is
issued and cleared by that operation's completion callback. Three separate ways existed for a
completion callback never to arrive, and each left the flag set **for the rest of the session**: the
queue kept accepting frames, never drained, and `transmit` kept returning true. Net open, peer
linked, nothing moves — the exact silent failure that class's own header calls the enemy here more
than anywhere.

1. **Disconnect mid-operation.** A notify in flight to a peer that walks away never gets
   `onNotificationSent`. The queue's own comment claimed "drain is also kicked on disconnect".
   **Nothing in either `onConnectionStateChange` ever called it.** Documented and never written,
   which is worse than absent — it stopped anyone looking.
2. **Discovery bypassed the queue and completed through it.** `onServicesDiscovered` fired
   `writeDescriptor` and `readCharacteristic` back to back, directly; BLE allows one outstanding
   operation per connection, so the read was refused silently — which is why a peer could sit on the
   pending-callsign ellipsis. Then `onDescriptorWrite` called `operationComplete()` for an operation
   the queue never issued, releasing whatever *was* in flight and putting the next frame out on top
   of it. Two bugs pointing opposite ways: an op that never completes, and a completion with no op.
3. **An early return before releasing.** `onCharacteristicRead` returned on a non-callsign read or a
   non-success status without clearing the flag.

Every GATT operation now goes through the queue — MTU request, service discovery, descriptor write,
callsign read, notify, write — so *issued* and *completed* are the same set; every completion path
releases exactly once; disconnect drains. Plus a **tokened watchdog**: an operation still
outstanding after 5 s releases itself and says so in the log. Not a substitute for the other three —
an admission that a radio's liveness cannot be proven from inside the radio.

Underneath that, **the radio now has one owning thread.** `pending`, `inFlight`, `subscribers`,
`clients` and `mtus` are plain unsynchronised collections, GATT callbacks arrive on a binder thread,
and `transmit` is called from the UI. Iterating `subscribers` while the stack adds one is a
`ConcurrentModificationException` in the middle of a transmission, and a flag written on one thread
is not guaranteed to be *seen* on another at all — a second, subtler way to wedge the same way.
Every callback body is posted to the main looper before it touches anything. A lock would have made
the state safe and left the ordering between a disconnect and an in-flight completion undefined, and
ordering is what matters here. `ingest` moved with it: it mutates the reassembler from two binder
callbacks, and its `onReceive` contract says main thread and was not.

`[ RADIO REPORT ]` now ends with `FRAME IN FLIGHT` / `QUEUE CLEAR`, so a stall is something the
Operator can **see** rather than infer. The report exists because the last readout could not
distinguish its own states; the latch that caused this was invisible to it.

### 4. SOUND PALETTE — the whole bank was inaudible (β §6, and §1's select clunk)

*Reported:* "could not hear a sound apart from QUARK."

**That last clause is the diagnosis.** QUARK's voice is the one audio path in this OS that does not
go through `SoundEngine` — it goes through `SherpaKokoroVoiceEngine.playBlocking`, and it works on
that hardware. So the question was never whether the device makes sound; it was what those two paths
do differently. Three things, and any one alone produces silence:

1. **The stream.** The palette asked for `USAGE_ASSISTANCE_SONIFICATION` — the "UI feedback" usage,
   which routes to the **system** stream. On One UI that is a separate slider from media and is
   silenced outright by the platform's own touch-sounds setting, which has nothing to do with this
   app and which an Operator has no reason to connect to it. QUARK asks for `USAGE_ASSISTANT` and is
   audible. The palette now asks for the same thing: one stream for the whole unit, on the slider
   the Operator already has up to hear her — and the better fiction, since a field unit has one
   voice rather than a voice and a beeper.
2. **Nothing held the track.** `AudioTrack` was a local variable, and after `play()` returned the
   only reference to it went out of scope. A collection during the fourteen milliseconds of a
   `REEL_DETENT` releases the native track underneath the sound. The marker listener does not help —
   the track holds the listener, not the reverse.
3. **`MODE_STATIC` with an undersized buffer.** A static track is built with the buffer it will play,
   and the shortest cues here are a few hundred bytes, below what some devices accept. That path
   ended in `state != STATE_INITIALIZED` and a bare `return`: no log, no fault, indistinguishable
   from a cue that played perfectly into a muted stream.

Playback is now the voice engine's path, deliberately, **because that path is proven on this
hardware**: builder, streaming transfer, a buffer at least the platform minimum, a strong reference
held for the duration (a set, not a slot — cues overlap), and a wait on `playbackHeadPosition` before
`stop()`, which on a streaming track discards anything not yet rendered.

**And a way to tell next time.** Between the tap and the speaker sat five independent gates — the
cues setting, Stealth, the synthesiser, `AudioTrack`, and the device's own volume — and *not one was
observable*. Every one looks identical from outside. `CONFIG → SOUND CHECK` now plays a real cue
through the real path and prints what it found, including the device volume, which is the half that
lives outside the app entirely. Same discipline as `[ RADIO REPORT ]`, arrived at the same way.

**Flagged, not fixed — scope is frozen.** `AUDIO`, `CAM/OPTICS`, `RADIO` and `SIGNAL` still make
**zero** cue calls between them. `SoundRuntime`'s own header describes an audit that found exactly
this and says it was wired; four modules were missed. With the engine dead, every module sounded the
same, so the β pass could not have caught it — and it cannot be judged until the engine is confirmed
working on hardware. It belongs in the pass after this one, as coverage work, not in β.

### State

**303 unit tests, 0 failures** (302 + the new burst-decode test). Debug APK built for the Fold 6.
Nothing committed — the Director commits personally.

**None of the four is verified on hardware**, and three of them cannot be: the QR fix is a claim
about what a camera resolves, the field-net fix is about a stack that only misbehaves on a real
radio, and audio output has no unit test at all. That is the whole point of the next pass — and why
the sound fix ships with a readout rather than on its own.

**Resume here — re-run the four failed β items, nothing else:**

* **FILES §3.** Open a document on the cover screen. `CLOSE` returns to the sector; so does the back
  gesture. Back again goes UP a sector; at the archive root it leaves FILES. Open a modal and press
  back — it should answer the modal, not leave. Half-open: both panes, and back walks the tree.
* **QR burst §5.** The panel should visibly **brighten and lose its scanlines** when the burst opens
  and go back to normal on CLOSE — if it does not, the lit panel is not engaging and nothing else
  about this fix matters. Then scan it with the **iPhone's stock camera**, which is the actual test.
  A long CJK line should now be more frames than before; scan each in order.
* **FIELD NET §4.** `python tools/fieldnet_peer.py`, then type **back and forth repeatedly** — the
  old defect survived the first exchange, so a single successful round trip proves nothing. Walk the
  laptop out of range mid-message and back: the log should say the queue was released, and the next
  transmission should go. `[ RADIO REPORT ]` should read `QUEUE CLEAR` at rest.
* **SOUND §6.** Before anything else, `CONFIG → SOUND CHECK` — it plays a confirm and prints the
  five gates. If that is audible, tap around: the channel strip should clunk, buttons should click,
  toggling ON should differ from OFF. Then `SOUND CUES: SILENT` should stop all of it **without**
  entering Stealth, and Stealth should mute everything except its own two transition cues. Note that
  cues now share **QUARK's volume slider**, not the system one — if she is audible and they are not,
  the sound check line is the thing to send back.

Everything else in `CHECKPOINT-BETA.md` passed and does not need re-running unless something above
touches it.
