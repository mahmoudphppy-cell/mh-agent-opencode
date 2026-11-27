# MH Agent

An Android app that runs AI coding agents **on the phone itself**, talks to you by voice, and stays ready whenever you pick the phone up.

**Developer: Mahmoud Adel**
- Telegram: [@editortrue](https://t.me/editortrue)
- YouTube: [@editortrue](https://www.youtube.com/@editortrue)

Arabic documentation: [README.ar.md](README.ar.md)

---

## What it does

- **A full Linux environment on the device** (Debian under proot), installed once, running a real coding agent that reads your files, edits them and runs commands.
- **Several agents**: OpenCode, Claude Code, Codex and Google Antigravity — pick the agent, provider and model in-app.
- **Remote mode**: connect to a PC that runs the agent when you want a desktop-class machine.
- **File editor and terminal** in-app, with diffs and permission prompts before anything runs.
- **Schedules**: a prompt that fires at a time you set, even with the app closed.
- **Quick-input home-screen widget**.

## What this build adds

### 1. Always ready — no reload, no cold boot
- The idle auto-stop is **off by default**, so the runtime keeps running in a persistent foreground service: opening the app no longer restarts Linux from scratch, and there is no download-and-unpack wait on each launch.
- It survives **screen lock/unlock** and **device reboot** (automatic start on boot), and is restarted automatically if the system kills it.
- The service is `stopWithTask="false"`, so swiping the app from recents does not take the runtime down.
- Battery-minded users can still flip **Settings → Stop idle runtime**.

### 2. Voice conversation
- MH Agent can be the Android **default assistant**: press the assistant button and speak.
- **Continuous conversation** is on by default — the mic re-opens after each spoken answer, so you never touch the screen.
- **Barge-in**: start talking while it is speaking and it stops to listen.
- Optional **wake word** (Vosk) to start a conversation hands-free.
- **Launcher shortcut**: long-press the app icon → "Voice" to go straight into a spoken session.
- On-device TTS or a cloud voice (ElevenLabs and others) from the voice settings.

### 3. Identity and design
- The app is **MH Agent** throughout, package `com.mahmoudadel.mhagent`, with a new MH launcher icon.
- Default UI language is **Arabic (RTL)**; English and the other bundled languages are one setting away.
- A **Developer** page in Settings and a credit line in the drawer, with the developer's channels.
- Every trace of the previous app name is gone, and **Firebase is removed entirely** (no analytics, no crash reporting), so the build needs no `google-services.json`.

## Build

### Requirements
- JDK 17 (bundled with Android Studio)
- Android SDK **Platform 35** and **Build-Tools 35**
- **Python 3** on the build machine — the `prepareOpenCodeRuntimeAssets` task uses it to fetch the Termux packages (proot, libtalloc, libandroid-shmem) that get packaged into the APK
- Internet access for the first build

### Android Studio
Open the project folder, let Gradle sync, then `Build ▸ Build Bundle(s)/APK(s) ▸ Build APK(s)`.

### Command line

```bash
./gradlew assembleGithubDebug      # debug APK
./gradlew assembleGithubRelease    # release APK
```

Output:

```
app/build/outputs/apk/github/debug/app-github-debug.apk
app/build/outputs/apk/github/release/app-github-release-unsigned.apk
```

### Signing a release build

```bash
keytool -genkeypair -v -keystore mh-agent.jks -alias mhagent \
        -keyalg RSA -keysize 2048 -validity 10000

export MH_AGENT_STORE_FILE=/absolute/path/mh-agent.jks
export MH_AGENT_STORE_PASSWORD=...
export MH_AGENT_KEY_ALIAS=mhagent
export MH_AGENT_KEY_PASSWORD=...
./gradlew assembleGithubRelease
```

Without those variables the APK comes out unsigned; sign it with `apksigner`.

### Build notes
- Only `arm64-v8a` and `x86_64` are packaged — the bundled Linux environment exists for those ABIs only.
- The APK stays small; the ~300 MB Linux environment is downloaded on the device at first run, not shipped inside the APK.
- The first build is slow because it downloads dependencies and the Termux packages.

## Licence

The upstream code this project is built on is MIT-licensed, and its copyright notice is kept as
that licence requires — see [LICENSE](LICENSE). Changes in this build (rebranding, UI, added
features) are © 2026 Mahmoud Adel.

Bundled libraries and binaries are documented in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)
and `THIRD_PARTY_LICENSES/`.
