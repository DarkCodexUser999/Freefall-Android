# Contributing

How to build and test Freefall, where things are in the code, and the rules for changes.

## Build the app

You need:

- **JDK 21.** `java -version` shows which one you have.
- **The Android SDK, platform 36.** [Android Studio](https://developer.android.com/studio) installs it for you. Without Android
  Studio, use Google's command line tools: `sdkmanager --licenses`, then `sdkmanager "platforms;android-36"`.

Tell the build where the SDK is, unless Android Studio has done so. Either set `ANDROID_HOME`, or write a file called
`local.properties` in the project folder:

```properties
sdk.dir=/path/to/Android/sdk
```

Then:

```sh
git clone https://github.com/DarkCodexUser999/Freefall-Android.git
cd Freefall-Android
./gradlew :app:assembleDebug
```

On Windows, use `gradlew.bat`. On a drive without Unix permissions, such as exFAT, use `sh gradlew`.

The app is then in `app/build/outputs/apk/debug/app-debug.apk`. [Install it](docs/USER_GUIDE.md#install) on a phone with
Android 11 or later.

A debug build is signed with a key that belongs to your computer. Android only installs an update that is signed with the
same key, so switching between your own build and a downloaded one means uninstalling first.

## Test

```sh
./gradlew :core:test :app:testDebugUnitTest
```

The tests need no phone, emulator, API key or model. In `core`, small stand-ins play the phone and the model, so the
whole agent loop runs in seconds. In `app`, [Robolectric](https://robolectric.org) simulates Android on your computer.

They cannot show how a real phone behaves: other makers' background limits, how a microphone handles pauses, or how fast and how
well a real model answers. Try such changes on a phone, and say in the change log what you tried them on.

## Find your way

| Folder | What is in it |
|---|---|
| `core/` | The logic, in plain Kotlin without Android: commands, prompts, model connections, safety rules, the agent loop |
| `app/` | The Android part: accessibility service, bar, voice, setup page |
| `docs/` | [User guide](docs/USER_GUIDE.md) and [how it works](docs/ARCHITECTURE.md) |

| To change | Look at |
|---|---|
| What the model is told | `core/…/Prompt.kt` |
| The commands it can write | `core/…/Commands.kt`, then `Prompt.kt`, `SafetyGate.kt` and `PhoneDevice.kt` |
| When Freefall asks first | `core/…/SafetyGate.kt` and `RiskWords.kt` |
| Commands that need no model | `core/…/Instant.kt` |
| Companies and models | `Vendor` in `core/…/Planner.kt` |
| When it has heard enough | `core/…/Dictation.kt` |
| Help for a phone maker | `core/…/MakerHelp.kt` |
| Reading the screen, tapping, typing | `app/…/ScreenReader.kt` and `PhoneDevice.kt` |
| The bar | `app/…/Bar.kt` |
| The setup page | `app/…/MainActivity.kt` |

## Rules for changes

These protect the people who use the app. A change that breaks one will not be accepted.

- Every command that touches the phone goes through `SafetyGate`. A model may add questions, never remove them.
- Never type into a password field, and black them out of screenshots.
- Before acting, check that the control is still what the model and the user saw.
- The user touching the screen stops the task.
- API keys are encrypted, never logged, and never in an error message. Plain `http` goes only to private addresses.
- No libraries in the app beyond Kotlin and Android, unless there is a strong reason.

And for the work itself:

- One commit for each separate change. Each one builds and passes the tests.
- Add a test for what you change. A new safety rule gets one that fails without it.
- Update the pages in `docs/`, [SECURITY.md](SECURITY.md) if it changes what is read, sent or asked, and the change log at the
  end of [CLAUDE.md](CLAUDE.md).
- No keys, `.env` files, keystores or personal details in any commit. The repository is public.

[CLAUDE.md](CLAUDE.md) holds the same rules, and past decisions with their reasons. AI coding assistants read it too, and much
of this app was written with one.

## Report a bug

Open an [issue](https://github.com/DarkCodexUser999/Freefall-Android/issues) with your phone model, Android version, the
model you use, what you asked and what happened. Leave out API keys and private screens. For a security problem, see
[how to report it](SECURITY.md#reporting-a-problem).
