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
- `docs/GETTING_STARTED.md`: the short guide for beginners. `docs/USER_GUIDE.md`: installing and using the app, in full.
  `SECURITY.md`: what is read and sent, what protects the user and what does not. `CONTRIBUTING.md`: building, testing and rules. A change to behaviour changes these too.
- `docs/images/`: pictures of the real app on an emulator. Take them again when the look changes.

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
- Power-off gives the accessibility permission back (`disableSelf`), since 0.6. The user must turn it on again by hand, which
  is worth it: Android itself then shows that Freefall is off. Always state the service's events and flags in full: Android
  remembers the last ones, also after a restart.
- The bar is a small black pill with symbols and no words, to cover as little as possible. Freefall's face, a pill with two
  eyes, is on the resting button, the app icon and the setup screen. While it works, the bar is a circle of light.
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
- 2026-12-22, cloud: 0.4.0. New look: small black bar with symbols, new setup screen, icon and font (Figtree). Power-off
  button. "Try again" after a problem. A tap elsewhere closes the bar. A dry run lists its steps. The microphone's level shows.
  Fixed while testing: after a power-off and a restart, opening the app did not bring Freefall back.
  Tried on an Android 11 emulator with a stand-in for the model. Not yet on a real phone.
- 2026-12-22, cloud: 0.5.0. Faster: `press "Name"` lets one reply cross several screens, and `done` may follow the last
  action directly (5 model turns down to 1 for a four-step Settings task with a scripted model). Talk starts sooner after
  short commands. Tap an answer to type the next request. Scrolling also works on Freefall's own page.
  Fixed: just after the service was turned on, Android could hand out an old copy of the screen (`forgetScreen`).
  Tried on an Android 11 emulator. Not yet known: how often real models use the names, and how well they guess.
- 2026-12-23, cloud: documentation for 0.5.0, no change to the app. New README, user guide, privacy and security page,
  contributing guide, and the command language, limits and a diagram in the architecture notes. Pictures come from 0.5.0 on
  an Android 11 emulator, with a stand-in for the model.
- 2026-12-23, cloud: new easy guide for beginners, and links to a download. Each version gets a GitHub release, tagged like
  `v0.5.0`, with the APK and its SHA-256 checksum. The repository's owner publishes it, because cloud sessions may not. Sign
  every APK with the same debug key, so that updates install over each other.
- 2026-12-23, cloud: 0.6.0, a real conversation, after feedback from a real phone.
  Talk judges from the words whether a request is finished, asks the model during the pause, and takes in words that come
  just after the start. After a spoken task it says so, asks "Anything else?" and listens. Yes and no work by voice.
  Power-off gives the accessibility permission back. The bar turns into a circle of light while it works. New logo.
  Learned: Android shortens a text at its start only if it has one line and no movement method.
  Tried on an Android 11 emulator with stand-ins for the model and the speech recognizer. Not yet known: how well real
  models judge pauses, and how spoken replies sound and overlap on a real phone.
- 2026-12-26, cloud: 0.7.0, faster and smoother, after "works perfectly smooth, but it could be smoother" on a real phone.
  The bar flows between its shapes (`Shell.kt`, `Bar.flow`). Never change the width of the bar's window: Android then shows
  the old picture at the new place for a moment. Touches on the small button go to a window of their own (`grip`).
  Faster: the model is asked after 0.4 s of silence, a spare connection stands by, shorter waits before the first step and
  each press. Flashlight, volume, music, timers and alarms without a model (`Quick.kt`), some Hindi phrases, app names that
  were heard wrong. "Last task" shows how soon a spoken request started.
  Safer: asks before Allow, Call, Install, Share and the like. A saved key can be deleted and consent taken back.
  Tried on an Android 11 emulator with stand-ins for the model and the speech recognizer. Not yet known: whether asking
  earlier runs into the request limit of a free key.
