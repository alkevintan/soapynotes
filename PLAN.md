# DocNotes — plan

On-device dictation for clinicians. The doctor dictates; the app transcribes locally with
Whisper and turns the transcript into an editable SOAP note with a small local LLM.
No audio, transcript or note leaves the phone. The network is used only to download models.

## Decisions (defaults — change any of them)

| Area | Choice | Why |
|---|---|---|
| App | Kotlin, Jetpack Compose, single activity, minSdk 28, arm64-v8a only | ggml needs arm64 NEON to be usable |
| Speech-to-text | whisper.cpp (`ggml-base.en`, optional `small.en`) via JNI | Fully offline, good with medical vocab for its size |
| SOAP model | llama.cpp + Qwen2.5-1.5B-Instruct Q4_K_M (~1 GB), swappable GGUF | Apache-2.0, ungated download, fits 6 GB phones |
| Structured output | GBNF grammar forcing JSON `{subjective, objective, assessment, plan}` | Small models drift; the grammar makes output always parseable |
| Native isolation | Separate `:whisper` and `:llama` modules, each with static ggml + hidden symbols | Both vendor ggml; one `.so` each avoids symbol clashes |
| Storage | Room on SQLCipher, key wrapped by Android Keystore | Notes are PHI; encrypted at rest |
| Privacy | `allowBackup=false`, no analytics, audio deleted after transcription, FLAG_SECURE | |
| Models | Downloaded on first run into app-private storage; `adb push` path for dev | Keeps APK small |

## Phase 1: Scaffold
- [x] Gradle project (version catalog, :app, Compose, Hilt-free manual DI)
- [x] App builds and launches on device

## Phase 2: Native engines
- [x] :whisper module — whisper.cpp pinned, CMake, JNI (init, transcribe float PCM, free)
- [x] :llama module — llama.cpp pinned, CMake, JNI (load, generate with grammar, stream tokens, cancel)

## Phase 3: Dictation pipeline
- [x] Audio capture (AudioRecord 16 kHz mono) in a microphone foreground service
- [x] Chunked transcription while recording, so transcript is ready on stop

## Phase 4: SOAP generation
- [x] Prompt, GBNF grammar, JSON parsing, unit tests

## Phase 5: Storage and models
- [x] Encrypted Room DB (notes: title, transcript, S/O/A/P, timestamps)
- [x] Model manager: catalog, download with progress + SHA check, delete

## Phase 6: UI
- [x] Notes list, Record screen, Note editor (edit sections, regenerate, copy/share), Settings/Models

## Phase 7: Verify
- [x] Unit tests pass, debug APK builds
- [x] On-device end-to-end (OPPO CPH2725, SD662): sample audio → transcript → SOAP note

## Out of scope for v1
EHR integration, speaker diarisation / ambient scribe, multi-language, cloud sync, user accounts.

## Follow-ups
- [ ] SOAP quality: prompt v3 + DRY stopped invented content (host eval d1–d4, phone d4). Still: 1.5B sometimes files exam findings under Subjective and drops background history; Qwen3 1.7B better but needs 6 GB RAM
- [ ] Speed on low-end SoCs: 222 s to write a 76 s dictation on Snapdragon 662; add a dotprod build picked at runtime for newer phones
- [ ] Whisper base mishears terms (sats → "SADs", ST → "saint", atorvastatin → "Orvasta"); try small.en or a better vocabulary hint
- [ ] Debug APK is 80 MB (minify not applied to debug); look into it

## Phase 8: Preload and prompt cache
- [x] Native: persistent context, cached system-prompt prefix, reuse KV across notes
- [x] Engines holder: load both models at launch, keep resident, warm prefix in background
- [x] Splash screen while models load
- [x] Measure on phone: 192 s → 141 s per note; screen kept on during model work (screen-off is ~15x slower on OPPO)
- [x] Note writing in a foreground service + wake lock (stays on fast cores when screen is off)
- [x] Notes list: month headers + Google Photos–style date scrubber (fast = years, slow = months)
- [x] Verify scrubber on phone with seeded sample notes (user confirmed)
- [x] Smooth list scrolling: summary query, shared date formatter, scroller thumb drawn in draw phase (33% → 3–7% janky frames)
- [ ] Delete the 300 sample notes when the user is done testing

## Phase 9: Search, theme, copy
- [x] Scrubber: drop debug logs, lighter scroll call (each jump took ~200 ms to render)
- [x] Search notes (title, transcript, SOAP sections)
- [x] Theme setting: System / Light / Dark
- [x] Trim copy in Settings, Record and Note screens
- [x] Instant screen transitions (no 700 ms crossfade on back)
- [x] Swipe actions: right = archive, left = delete, with Undo; Archived screen
- [x] Custom models from a Hugging Face link (size + SHA-256 from HF)
- [x] Build, test, install (32 unit tests; verified on phone)

## Phase 10: Smoothness
- [x] Turn off predictive-back preview (ColorOS float-away)
- [x] Measure scroll jank: debug 59% during warm-up; release 0.2–0.6% once compiled (thread cap tried: no gain, slower warm-up)
- [x] Fix the measured causes: phone runs the `profile` build, compiled (`cmd package compile -m speed -f`): 0.3% janky during warm-up
- [x] Multi-select: long-press to select, bulk archive/restore/delete with Undo
- [x] Prompt v3 + DRY sampler + placeholder filter (no invented content in host eval d1–d4 or phone d4)
- [x] Highlight note words not in the transcript (Grounding.kt, amber, live while editing)
- [x] Rename to SoapyNotes; new adaptive icon + monochrome notification icon
- [x] Skeleton rows while the notes list first loads

## Phase 11: Publish
- [x] README, first commit, public GitHub repo
- [x] Alpha release with APK (v0.1.0-alpha)
