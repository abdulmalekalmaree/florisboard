# لوحتي (Lawhati) on FlorisBoard

Fork of [FlorisBoard](https://github.com/florisboard/florisboard) (Apache-2.0) with
AI features powered by Google Gemini using the user's own API key. App label: «لوحتي».

## Features

- 🌍 Instant translation Arabic ⇄ Turkish: type a sentence (or select text),
  tap translate in the smartbar, preview, then «استبدال ✓» — never silent.
- 💬 AI chat inside the keyboard: multi-turn, history stored on-device only,
  insert reply into the field or copy it, «جديد» clears the conversation.
- ✨ Improve / rewrite: polish, grammar, formal, friendly — preview-confirm.
- 🪄 AI correction: optional, **default OFF**; when on, each finished sentence
  is corrected by Gemini and previewed before replacing.
- 🎤 Voice: record → Gemini transcription → insert; optional translation to
  Turkish with preview. Audio is deleted after transcription, never stored.
- 🌐 Layouts: Arabic (ض leftmost: ض ص ث ق ف غ ع ه خ ح ج / ش س ي ب ل ا ت ن م ك ة /
  ء ظ ط ذ د ز ر و ى), Turkish Q and English QWERTY, switchable from the 🌐 key
  or settings. (Upstream 0.6.0-alpha02 only shipped a German QWERTZ placeholder
  keyboard; these layouts are fork additions in the foundation extension.)

## Privacy

No key is bundled; the key is entered in Settings → «لوحتي — الذكاء» and stored
on-device only. The keyboard core works offline; only text/audio the user
explicitly sends goes to Gemini (INTERNET + RECORD_AUDIO permissions exist
solely for these user-triggered actions). No telemetry. A one-time disclosure
is shown before the first AI request. Upstream licence and attribution remain
intact (see LICENSE and the About screen).

## Settings

Settings → «لوحتي — الذكاء»: Gemini API key (+ test button), model picker
(`gemini-3.8-flash` default, `gemini-3.5-flash-lite`, `gemini-4-hydrogen`),
keyboard language, 🪄 correction toggle, microphone permission.

## Build / download APK

GitHub Actions (upstream `android.yml`) builds `assembleDebug` on every push
to `main` and uploads the `app-debug.apk` artifact:
repo → Actions → latest run → Artifacts → download → install `app-debug.apk`
(debug build, installs alongside a release FlorisBoard).

CI enabled on this fork 2026-12-12; this commit triggers the first build.
