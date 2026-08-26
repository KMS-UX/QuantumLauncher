# Checkpoint β — verification pass

The milestone M7 was always pointing at. **Scope is frozen**: nothing new goes in from here, and only
what this pass finds gets fixed.

**Build under test:** `app/build/outputs/apk/release/app-release.apk`
**Signed:** `CN=QuantumOS Field Unit`, SHA-256 `b0b88952e5d5226402129c81d7c88fecb8f463038371027ad71dc715259f89a9`
**Tests:** 302 unit, 0 failures.

> **Install note.** This is the RELEASE build, signed with a different identity from the debug APK.
> Android will refuse to install it over the debug one — **uninstall QuantumOS first**. That also
> clears every persisted setting, which is deliberate for a β pass: it verifies first-run behaviour,
> which nothing else does.

---

## How to use this document

Work top to bottom. For each item write **PASS**, **FAIL** or **N/A** and, on a failure, *what you saw*
rather than what you expected — the gap between those two is where every defect this project has
found actually lived.

**Anything ambiguous is a FAIL.** Round 8's lesson: a report that reads "nothing happened, maybe
that's intended" cost a round, and both times the generous reading was wrong.

---

## 0. First run

- [ ] Uninstalled the debug build, installed the release build cleanly.
- [ ] Boot ceremony plays: the CRT power-on **blooms and decays** rather than flashing.
- [ ] Stepped boot log runs through its five stages, QUARK comes online, wordmark, PLEASE STANDBY.
- [ ] Lands on HOME. Set as default launcher.
- [ ] **The way back exists**: Settings → Apps → Default apps → Home → stock launcher. Confirm this
      BEFORE going further. The Fold is the daily phone.

## 1. The launcher

- [ ] HOME, APPS, STATUS, LOG all reachable from the channel strip; each makes a select clunk.
- [ ] APPS grid: house glyphs on recognised apps, phosphor-filtered real icons on the rest.
- [ ] STATUS shows POWER, STATE, CORE TEMP, UPTIME, LINK, **STORAGE**, READINESS, **QUARK**, **VOICE**.
- [ ] LOG shows **timestamps and subsystem tags**, with a filter row built from what has logged.
- [ ] Vitality panel rolls down from the atom pull; Phosphor / Stealth / Beacon all act.
- [ ] Phosphor cycle recolours the launcher **and** a docked module without a restart.

## 2. QUARK

- [ ] Floating trigger hovers over another app and is draggable with edge-snapping.
- [ ] Trigger opens the Assistant. Her four states read correctly.
- [ ] Free text reaches the on-device brain and she answers.
- [ ] Voice speaks (QUARK-H2, the sherpa model).
- [ ] HOLSTER stows the conversation; DEPLOY brings it back.
- [ ] Half-open on the hinge: she sits in one pane with the conversation in the other, divider **on
      the crease**.

## 3. The eight instruments

- [ ] **COMMS** — see §4, it has its own section.
- [ ] **FILES** — ARCHIVE and DEVICE roots; SAF mount; a save chirps HAPPY, a read-only write chirps WARN.
- [ ] **AUDIO** — records and plays back; the waveform follows real amplitude.
- [ ] **CAM/OPTICS** — captures; film processing runs; spool log persists. Shutter **hidden** while the
      calibration panel or the develop console is open.
- [ ] **MAPS/NAV** — real GPS position; map controls click.
- [ ] **RADIO** — a stream plays; directory and pinning work; WX shows a real reading.
- [ ] **SIGNAL** — telephony and Wi-Fi readouts are real.
- [ ] **CONFIG** — see §6.

## 4. FIELD NET (BLE)

Proven working in round 9; this is the regression pass.

- [ ] `[ RADIO REPORT ]` **leads with the net status** (`NET OPEN` / `NET LISTENING` / `NET STOWED`).
- [ ] Stowed, it reports `SERVICE IDLE (NET STOWED)` — not `SERVICE DOWN`.
- [ ] Open, it reports `NET OPEN` and `SERVICE UP`, and does not sit stuck on `REGISTERING SERVICE`.
- [ ] `[ SELF TEST ]` puts a loopback line in the log.
- [ ] Laptop: `python tools/fieldnet_peer.py` links, reads the callsign, and **you can type replies
      both ways.**
- [ ] A long **CJK** transmission arrives whole in both directions.
- [ ] Open a peer channel; it says **ADDRESSED, NOT PRIVATE**.
- [ ] `python tools/fieldnet_peer.py --to <your callsign>` — an addressed line arrives; one addressed
      to a third callsign does **not** appear.
- [ ] `[ CLOSE ]` on a peer channel opens a confirmation naming the transmission count; FIELD-NET has
      no CLOSE control.

## 5. The two open transports

- [ ] **QR burst** — type a line, `[BURST]`, scan with a stock phone camera. No app installed.
- [ ] A long CJK line becomes several frames, scanned in order.
- [ ] **Field terminal** — TERMINAL channel → `[ SERVE TERMINAL ]`. Scan the QR with a phone on the
      same Wi-Fi; the page opens and you can type **both ways**.
- [ ] The page shows the **NOT ENCRYPTED** warning.
- [ ] `[ STOP SERVING ]` ends it; reloading the page in the browser then fails.
- [ ] Restart the terminal — **the pairing code is different**, and the old URL no longer works.

## 6. Settings and sound

- [ ] CONFIG carries phosphor, boot pace, region, **sound cues**, WX alert region, QUARK's voice /
      voice identity / brain fallback, and the field-net callsign.
- [ ] Change the voice in CONFIG → open QUARK → the change is already there, and the reverse.
- [ ] **Force-quit and reopen: the brain fallback survives.** It never did before this round.
- [ ] `SOUND CUES: SILENT` stops every cue **without** entering Stealth.
- [ ] Stealth mutes everything except its own two transition cues.
- [ ] Toggling something ON sounds different from OFF.
- [ ] Set ALERT REGION to JAPAN, read the WX band, then **set it back to AUTO**.

## 7. The fold

- [ ] Cover screen: single-pane everywhere, **unchanged from the phone layout**.
- [ ] Unfolded flat: an even computed split, visibly different from half-open.
- [ ] Half-open: divider **on the crease** in QUARK, FILES and COMMS.
- [ ] Every dialog avoids the hinge.
- [ ] Fold mid-conversation in COMMS: the open channel survives.

## 8. Endurance

- [ ] Leave it as the daily launcher for a day. Note anything that drifts, leaks or annoys.
- [ ] Battery: nothing keeps the GPS, the BLE radio or the web server alive in the background.
- [ ] LOG after a day of use reads sensibly and is not flooded by any one subsystem.

---

## Known and accepted at β

Not defects. Listed so they are not re-reported as such.

* **The icon pack is 25 of 56 subjects.** The remaining 31 are undrawn art, deferred by the Director.
  Unmatched apps fall back to their own phosphor-filtered icon by design.
* **Macao and mainland China have no weather alert feed.** No key-free public API was found; the panel
  reports NONE honestly rather than showing an empty list.
* **Japan's alert feed is BEST_EFFORT.** JMA's endpoint is undocumented; its silence never reads as
  "no warnings in force", and an unrecognised warning code renders as `WARNING CODE nn`.
* **The field terminal is plain HTTP on the local network.** The pairing code controls who can OPEN
  the page; it encrypts nothing, and the UI says so.
* **Addressing routes, it does not conceal.** Every linked unit still physically receives every
  frame. `FieldCipher` is what conceals.
* **QR burst is one-way.** The recipient reads with a camera; replying needs software.
* **The field terminal serves over the existing network, not a hotspot.** `startLocalOnlyHotspot`
  is a separate feature and was deliberately not bolted on.

---

## After the pass

If it is clean, **β is stamped**: tag the commit and archive this document with the results in it.

If it is not, the failures are the only work that happens before it is re-cut. Scope stays frozen.

---

## Round 1 result — 2026-08-24

The Director ran the pass on the Fold 6. **Almost everything passed, the half-open fold behaviour
included.** Four FAILs, now fixed and awaiting re-verification. Scope stayed frozen on exactly
these; nothing else was touched.

| § | Item | Reported | Cause |
|---|------|----------|-------|
| 3 | FILES | Opening a document had no way back to the directory | The document replaces the grid on one pane, had no CLOSE, and FILES had no `BackHandler` — so the gesture left the module |
| 5 | QR burst | Would not scan from a stock iPhone camera; scanned fine once photographed and shown on a laptop | The shell's CRT shader was being applied to the burst — a 3px scanline ripple over the binarizer's decision, and corner falloff over three of the four finder patterns |
| 4 | FIELD NET | Two-way with the laptop succeeded **once** | A single `inFlight` GATT latch with three paths that never released it; once set it stayed set for the session, and `transmit` went on returning true |
| 6 | Sound palette | Nothing audible except QUARK | Cues played on the **system** stream (a separate, platform-muted slider), with no strong reference to the `AudioTrack` and a `MODE_STATIC` buffer some devices reject — three silent failures stacked |

Full write-up in `BUILD_LOG.md`, 2026-08-24. **Only these four items need re-running** — the
re-verification steps are in that entry's "resume here", and each is written to fail loudly rather
than ambiguously, per this document's own rule.
