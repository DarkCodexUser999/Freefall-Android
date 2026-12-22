# Freefall for Android

Talk or type, and an AI model operates your phone. This is an unofficial Android version of
[Freefall](https://github.com/walidboulanouar/freefall), rewritten in Kotlin because the original's Mac app and
Python brain do not run on a phone. It is not affiliated with Freefall or OpenAI.

## Set up

1. Install the app (Android 11 or later) and open it.
2. Turn on **Freefall** in Accessibility settings. For an app installed from a file, Android may first need
   **App info > menu > Allow restricted settings**.
3. Pick a model and paste an API key: OpenAI, OpenRouter, Anthropic, Google Gemini, or your own
   OpenAI-compatible server (Ollama, LM Studio).
4. Tap the floating button and type, or tap **Talk**.

**Go** does the task. **Explain** shows you how instead: it answers and marks things on screen, and touches nothing.
It remembers your last few requests for ten minutes, so "now do the same for Anna" works.

"Scroll down", "go back" and "open Maps" need no model. **Dry run** shows the steps and does nothing.

## Safety

- It asks before taps that look like sending, deleting, paying or signing in, before pressing Enter outside a
  search field, and when it cannot tell what it would tap. The check matches words in button names, so a risky
  button with an unusual name can get through: watch it work. **Second check** in settings also asks the model about each tap.
- It never types into password fields, and blacks them out of screenshots.
- Touching the screen stops it. So does **Stop**. It does not work on a locked phone.
- During a task, screenshots, the text on screen and your request go to the model you chose, and nowhere else.
  Speech is turned into text by your phone's own speech service.
- API keys are encrypted with the Android Keystore and left out of backups.

## Build

JDK 21 and the Android SDK (platform 36). Then:

```sh
./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug
```

`core` is plain Kotlin with no Android in it: commands, safety checks, prompt, model providers and the agent loop.
`app` is the accessibility service, the floating bar, voice and settings.

## Different phones

OnePlus, Xiaomi, Redmi and some others close background apps, which turns the floating button off. The app shows the
settings to change for your phone.

## Not included

Freefall's always-on Live voice, and its MCP server.

See [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) for how it works.
