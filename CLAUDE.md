# Freefall for Android

An Android app that operates the phone for the user, by voice or text, with an AI model they choose. An unofficial
Kotlin rewrite of https://github.com/walidboulanouar/freefall (MIT). The code is also there to learn from: explain what
you change and why, in plain words.

Two Claudes work on this: one in a cloud project, one in VS Code. They do not see each other's chats. **After any change,
add a line to "Change log" below** with the date, who, what and why. Read it before you start.

## Layout

- `core/`: plain Kotlin, no Android. Commands, prompts, model calls, safety rules, the agent loop. Most tests are here.
- `app/`: Android. Accessibility service, floating bar, voice, setup screen. Tests use Robolectric (simulated Android).
- `docs/ARCHITECTURE.md`: how a request flows, and why things are the way they are.

## Build and test

JDK 21 and Android SDK platform 36: `./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug`. On a drive without
Unix permissions, such as exFAT, use `sh gradlew ...`.

## Rules that must hold

- Every command that touches the phone goes through `SafetyGate`. A model may add questions, never remove them.
- Never type into a password field. Black them out of screenshots.
- Before acting, check that the control is still what the model and the user saw.
- The user touching the screen stops the task.
- API keys: encrypted, never logged, never in an error message. Plain http only to private addresses.
- No libraries in the app beyond Kotlin and Android, unless there is a strong reason.

## Decisions

- Own API key rather than ChatGPT sign-in, so any model works.
- Android 11 or later: the first version with accessibility screenshots.
- No wake word: it would keep the microphone on and use battery. Quick Settings tile and floating button instead.
- Left out of the original: always-on Live voice (a streaming connection per model vendor, and constant microphone and
  screen upload on a battery) and the MCP server (it lets desktop agents drive the app; no use on a phone yet).

## Commits

One commit per separate change, each one building and passing the tests. This repository is public: no keys, `.env`
files, keystores or personal details, in any commit. Push every finished version, with README and change log up to date.

## Change log

- 2026-12-22, cloud: 0.1.0, first version.
- 2026-12-22, cloud: 0.2.0. `ask` command, memory of recent requests, Guide mode (Explain), optional second check, help
  for phone makers that close background apps, Quick Settings tile, movable button.
  Fixed: 0.1.0 crashed as soon as the service was turned on (the bar was updated before it was added to the screen).
  Fixed: tasks stopped by themselves, because Android reports `ACTION_CLICK` as a touch outside our bar. Every tap must
  sit between `gestures.before()` and `after()`.
  Tried on an Android 11 emulator with a scripted stand-in for the model. Later used on a OnePlus with Gemini.
- 2026-12-22, cloud: 0.3.0, after the first use on a real phone.
  Faster: waits for the screen to react instead of a fixed time, pictures only when needed (`look` command), least
  reasoning, early connection, YouTube and Google searches without a model. Setup shows where the last task's time went.
  Busy servers (503) are asked again. Talk waits through pauses and has a Done button; spoken requests get spoken
  replies, and a question can be answered by voice. The bar and any task go away with the screen.
  Tried on an Android 11 emulator, voice only in tests. Not yet tried: any of this on a real phone or with a real model.
