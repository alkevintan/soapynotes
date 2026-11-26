# SoapyNotes

Dictate a patient encounter and get an editable SOAP note. Everything runs on the phone: speech recognition, note writing and storage. Nothing leaves the device except the one-time model downloads.

> **Alpha. Not a medical device.** Notes are drafted by a small language model and can omit, misplace or invent details. Review every note against your own knowledge of the encounter before using it.

## Features

- **On-device speech recognition** with [whisper.cpp](https://github.com/ggml-org/whisper.cpp). The transcript appears while you speak.
- **On-device SOAP drafting** with [llama.cpp](https://github.com/ggml-org/llama.cpp). Output is constrained to JSON by a grammar, and each section fills in as it is written.
- **Highlighting** of words in the note that don't appear in the transcript, so anything the model added stands out.
- **Encrypted storage**: SQLCipher, with the key wrapped by the Android Keystore. Backups are off, and screenshots and the recent-apps preview are blocked.
- **Notes list**: search, swipe to archive or delete with Undo, multi-select, and a date scrubber (hold and drag on the right edge).
- **Models**: pick from a small catalogue, or paste a Hugging Face link to a `.gguf` (note) or `.bin` (speech) file. Every download is checked against its published SHA-256.
- Light and dark themes.

## Models

| Purpose | Model | Download | RAM |
|---|---|---|---|
| Speech | Whisper base.en (default) | 148 MB | 3 GB |
| Speech | Whisper small.en | 488 MB | 4 GB |
| Notes | Qwen2.5 1.5B Instruct Q4_K_M | 1.1 GB | 4 GB |
| Notes | Qwen3 1.7B Q8_0 (default) | 1.8 GB | 6 GB |
| Notes | Qwen3 4B Q4_K_M | 2.5 GB | 8 GB |

On a Snapdragon 662 (4 GB RAM) with Qwen2.5 1.5B, writing the note for a 15-second dictation takes about 40 seconds after you stop recording. Speech is transcribed in chunks while you talk. The models load during the splash screen, and the fixed part of the prompt is cached in the background after launch.

## Install

Download the APK from [Releases](../../releases) and install it (arm64 phones, Android 9 or later). On first launch, open Settings and download a speech model and a note model.

The alpha APK is signed with a development key. Later releases signed with a release key will need an uninstall first, which deletes notes stored on the phone.

## Build

Requires Android Studio (or JDK 17+), Android SDK 37, NDK 28.2.13676358 and CMake 3.22.1.

```sh
git clone --recurse-submodules https://github.com/alkevintan/soapynotes.git
cd soapynotes
./gradlew :app:assembleRelease      # or :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

The native engines are built for `armv8-a` without dotprod, so older SoCs work.

## Privacy

- Audio is processed in memory and never written to disk.
- Notes are stored encrypted in app-private storage and excluded from backups.
- The only network traffic is model downloads from Hugging Face.
- Copied notes are marked sensitive so the clipboard doesn't preview them.

## Project layout

```
app/       Compose UI, dictation, SOAP generation, Room + SQLCipher storage
whisper/   JNI wrapper around whisper.cpp
llama/     JNI wrapper around llama.cpp (persistent KV cache, grammar, DRY sampling)
third_party/  whisper.cpp and llama.cpp (git submodules)
```
