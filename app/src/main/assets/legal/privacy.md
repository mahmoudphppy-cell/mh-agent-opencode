# Privacy Policy

_Last updated: 2026-11-21_

This document describes what MhAgent stores, what it sends off-device, and to whom. It describes
the app as implemented in this repository, not aspirational behavior — where something is handled
entirely by a third-party official CLI rather than by MhAgent, that is called out explicitly.

MhAgent is an independent, local-first Android app. **MhAgent does not operate a server that your
conversations, prompts, code, or files pass through.** There is no MhAgent-owned backend between
you and the AI provider you configure.

## 1. What MhAgent stores on your device

- **App preferences** (theme, language, font size, selected model/agent, UI toggles, permission
  mode selection, and similar settings) are stored in local app preferences / `SharedPreferences`.
- **Connection profiles** for remote OpenCode servers (name, URL, username, password, LAN/TLS
  options) and other sensitive settings (provider API keys, GitHub token, TTS provider API keys)
  are stored using `EncryptedSharedPreferences` backed by the Android Keystore
  (`AES256_GCM`/`AES256_SIV`), in `SecureSettingsRepository`. These values never leave the device
  except when they are used to make the specific connection or API call they were entered for
  (e.g., the OpenCode connection password is sent only to the OpenCode server it authenticates to;
  the GitHub token is sent only to GitHub's API).
- **Session/chat history, schedules, and workspace metadata** are stored locally in the app's own
  storage (SQLite/local catalog) so sessions survive an app restart. Schedule definitions and run
  history are stored in Keystore-backed `EncryptedSharedPreferences`.
- **Claude Code, Codex, and Antigravity credentials are not stored by MhAgent at all.** Each
  official CLI manages its own OAuth/token storage inside the on-device Linux (Alpine) or Debian
  rootfs it runs in — for example, Antigravity's guest token lives at `root/.gemini/antigravity-cli/antigravity-oauth-token`
  inside its rootfs, and Claude Code and Codex (under `/root/.codex`) keep their own credential
  stores the same way they would on a desktop Linux machine. MhAgent does not read, copy, or mirror the contents of these files into
  Android app preferences, and does not transmit them anywhere. See
  [docs/AUTHENTICATION_AND_DATA_FLOW.md](docs/AUTHENTICATION_AND_DATA_FLOW.md) for the full flow.

## 2. API keys, connection passwords, and GitHub tokens

- Provider API keys (entered through **Settings → Providers**), remote OpenCode connection
  passwords, and the GitHub personal access/OAuth token obtained through GitHub's device-flow login
  are stored with `EncryptedSharedPreferences` as described above.
- **If you use OpenCode's local (on-device) runtime,** a provider API key you enter is stored in two
  places: `EncryptedSharedPreferences` (as above) and — via `LocalProviderCredentialStore.syncToRuntime()`
  — synced in plaintext into `root/.local/share/opencode/auth.json` inside the on-device Alpine
  rootfs, because that is the file format the local OpenCode process itself reads to authenticate to
  the provider. That file is only as protected as the app's private rootfs directory (not additionally
  encrypted at rest the way `EncryptedSharedPreferences` is). See
  [OpenCode credential paths](THIRD_PARTY_SERVICES.md#opencode-credential-paths) in
  THIRD_PARTY_SERVICES.md for all three distinct OpenCode credential paths.
- These values are redacted on a best-effort basis before being written to logs or crash reports
  (see §7 — this is not a guarantee of complete removal in every code path). `toString()` on the
  in-memory connection/credential data classes used in the codebase does not print secret fields in
  plain text.
- When GitHub integration is enabled for the local runtime, the token is also made available to the
  child CLI through its environment and is written to the runtime's `.git-credentials` file for Git
  compatibility. Disconnect GitHub and delete the local runtime if immediate removal from all
  runtime files is required.

## 3. Data sent to AI services you configure

When you send a prompt, the resulting request — including the prompt text, relevant file contents,
and tool output the agent needs — is sent directly from the on-device CLI (or, for remote OpenCode,
from your PC's OpenCode server) to whichever AI provider you have configured (for example,
Anthropic for Claude Code, OpenAI for Codex, Google for Antigravity, or the model provider you
connected inside OpenCode). MhAgent does not intercept, log, or relay this traffic through a server it operates.
Each provider's own privacy policy and terms of service apply to that traffic — see
the third-party services table in Settings → Legal.

## 4. MCP servers and voice services you configure

- If you add a Model Context Protocol (MCP) server (local command or remote URL) in **Settings →
  MCP**, MhAgent/the agent CLI sends requests to that server as part of a session. Only the servers
  you explicitly configure are contacted; nothing is added automatically.
- If you enable a non-default text-to-speech provider (OpenAI TTS or ElevenLabs, configured in
  **Settings → Voice**) with your own API key, the text to be spoken is sent to that provider's API.

## 5. Microphone, camera, and speech recognition

- **Wake-word detection** runs fully on-device using bundled TensorFlow Lite models
  (`app/src/main/assets/wakeword/`); no audio leaves the device for this step.
- **Speech-to-text (push-to-talk and voice input)** is implemented with Android's standard
  `SpeechRecognizer.createSpeechRecognizer()` API (`SpeechRecognizerManager`), which delegates
  recognition to **whatever speech-recognition service is set as the device's default** — this is
  commonly a cloud-backed service (e.g. Google's), and audio and/or the recognized text may be sent
  to that service's servers depending on which service is installed and configured, and on that
  service's own settings (an on-device/offline recognizer, if one is installed and selected, would
  not need to). MhAgent does not choose or restrict which recognition service handles this, and does
  not request the platform's "prefer offline" recognition flag.
- **Camera (`CAMERA`)** is used only to scan a connection QR code (via the bundled
  ZXing scanner) when adding a remote OpenCode connection. MhAgent does not otherwise access or
  store camera images.
- **Text-to-speech (TTS)** reads agent responses aloud. By default this uses the Android system TTS
  engine and whichever voice you or the device has selected for it — some system TTS engines and
  voices are on-device, and others are network-backed (the platform, not MhAgent, controls this), so
  the text being read aloud may be sent to that engine/voice provider's servers. If you instead
  configure the OpenAI or ElevenLabs TTS provider in **Settings → Voice**, the text is always sent to
  that provider's API as described above.

## 6. File access

MhAgent requests **all-files access** (`MANAGE_EXTERNAL_STORAGE`) so that repositories and folders
anywhere on your device (for example, under `Download` or a folder synced from a PC) can be opened
in place, without copying them into app storage first. Nothing outside MhAgent's own storage is
reachable until you grant this permission from system settings.

**Once granted, the boundary is at the OS permission, not at the folder you pick.** `DeviceStorage`
bind-mounts the *entire* shared storage volume (`/sdcard`) and any additional storage volumes (SD
cards, USB drives, as `/storage`) into every local agent's Linux/Debian sandbox as soon as the
permission is held — not only the specific workspace folder you open. The workspace you select in
the folder picker is the agent's default working directory, **not an OS-level access boundary**: a
CLI running with a permission mode that allows arbitrary commands (see the in-app risk warning
before enabling Full Access) could read or write other mounted files reachable from `/sdcard` or
`/storage`, not only the ones under the folder you chose. Revoke all-files access from Android's app
settings to remove these mounts.

## 7. Diagnostics and crash reporting

MH Agent contains **no analytics SDK and no crash-reporting SDK**. Nothing about how you use the
app, and no crash report, is ever sent anywhere by MH Agent itself:

- There is no third-party telemetry library in the APK. `AnalyticsReporter` and `CrashReporter` in
  `core/diagnostics` are deliberately empty implementations, so the "usage analytics" switch in
  Settings has nothing to switch on.
- Crash information stays on the device, in a local log file written by `CrashLog` under the app's
  private storage. It is shown in Settings → Diagnostics, and it leaves the phone only if you copy
  it out yourself.
- A session failure is recorded as a fixed category (runtime id + error type). The free-form error
  text a provider returns - which can quote prompts, model output, file paths and hosts - is shown
  on-device only and is never transmitted to the developer.
- Prompts, model responses, tokens, API keys and workspace paths are never sent to the developer,
  because there is no channel to send them through.

## 8. Scheduled tasks and background processing

Scheduled prompts (**Schedules**) run through a foreground service
(`ScheduleExecutionService`) and Android's `AlarmManager`/exact-alarm scheduling so a run can start
even if the app isn't in the foreground. A scheduled run sends the same prompt data to the same
agent/provider a manual chat message would; nothing about scheduling itself changes where data goes
(see §3). Voice/wake-word processing may similarly run as a foreground service
(`FOREGROUND_SERVICE_MICROPHONE`) while wake-word detection is enabled.

## 9. Deleting your data

- **Sign out** of Claude Code, Codex, or Antigravity from their respective agent settings screens to
  remove their locally stored credentials (this deletes the token file inside that CLI's own rootfs).
- **Disconnect** a provider or GitHub from **Settings → Providers** / **Settings → GitHub** to
  remove the stored API key/token from `EncryptedSharedPreferences`.
- **Delete a local runtime** from **Settings → Local runtime** to remove the on-device Linux/Debian
  rootfs and everything installed inside it, including agent credentials and installed packages.
- **Uninstalling the app** removes all app-local storage, including encrypted preferences, cached
  sessions/schedules, and the on-device runtime directories. It does not affect accounts or data
  held by third-party services themselves (e.g., your Anthropic, Google, or GitHub account).

## 10. Third-party services

Any AI provider, MCP server, GitHub, or optional voice provider you connect to MhAgent is a
separate service governed by its own privacy policy and terms. See
the third-party services table in Settings → Legal for the current list and what each one receives.

## 11. Agent release downloads and update checks

To install an agent CLI and keep it current, MhAgent looks up and downloads releases from the public
sources that publish them. These requests are separate from the prompt traffic in §3 and carry none
of it:

- **OpenCode and Antigravity:** MhAgent's HTTP client asks GitHub's API (`api.github.com`) for the
  latest release of `anomalyco/opencode` and `google-antigravity/antigravity-cli`, then downloads
  the release asset GitHub names and checks it against the SHA-256 digest GitHub reports. GitHub
  may redirect that download to its own asset-storage hosts (for example
  `release-assets.githubusercontent.com`). OpenCode's first install and reinstall download the
  release pinned in the app from `github.com` without a lookup.
- **Codex:** MhAgent's HTTP client asks the npm registry (`registry.npmjs.org`) for the latest
  `@openai/codex` version and that platform's package, then downloads the tarball URL the registry
  reports and checks it against the SHA-512 integrity string the registry records.
- **Claude Code:** the `wget` and `apk` tools inside the on-device sandbox download Anthropic's
  signing key, package index and package from `downloads.claude.ai`; the same `apk update` also
  refreshes the Alpine package repositories (`dl-cdn.alpinelinux.org`) the sandbox is set up with.

What is sent: unauthenticated HTTPS requests. The lookups MhAgent's own HTTP client makes, and the
Codex download, carry `User-Agent: MhAgent`; the OpenCode and Antigravity archive downloads use the
HTTP library's default `User-Agent`, and the sandbox tools send their own. No prompt, code, file,
workspace path, account identifier, or credential is included — in particular, the GitHub token you
may have connected in **Settings → GitHub** is not attached. As with any HTTPS request, the
destination's operator sees your IP address, the time of the request, and which release was
requested. None of these requests go to a server MhAgent operates.

When: when you install or update the agent in question, plus — for OpenCode — when you open
**Settings → Agents → OpenCode** or tap its update check, and when the app automatically restarts
an out-of-date local runtime (after a crash, a service restore or the watchdog), which can happen
without you opening the screen and then also updates OpenCode to the release it finds. There is no
periodic job that polls for releases. See
[Release and update lookups](docs/AUTHENTICATION_AND_DATA_FLOW.md#release-and-update-lookups) for
the exact destinations and checks, and the third-party services table in Settings → Legal for each
service's terms.

## 12. Contact

This project is maintained on GitHub at
[mahmoudadel/mh-agent](https://github.com/mahmoudadel/mh-agent). Open an issue there with
privacy questions or data-deletion requests related to this repository's code.
