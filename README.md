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
4. Tap the floating button and type, or tap the microphone.

The bar uses symbols, to cover as little of your screen as possible. Long-press one to read its name.

| Symbol | What it does |
|---|---|
| Arrow | Does the task. |
| Eye | Shows you how instead: it answers and marks things on screen, and touches nothing. |
| Microphone | Listens. |
| Square in a turning ring | Freefall is working. Tap to stop it. |
| Tick, cross | Yes or no to a question. While it listens, the tick means you are done talking. |
| Power | Turns Freefall off completely. |

Tap an answer to type your next request. It remembers your last few requests for ten minutes, so "now do the same for Anna" works.

It waits through short pauses while you talk, and starts when you have been quiet for two seconds, or when you tap the
tick. After a short command such as "scroll down" it starts sooner. It then answers aloud.

"Scroll down", "go back", "open Maps" and "search YouTube for cats" need no model. **Dry run** shows the steps and does nothing.

## Turn it off

The power symbol stops everything: Freefall no longer sees the screen, takes no screenshots, never listens, and uses no
battery for work in the background. It stays off, also after a restart of the phone, until you open the app again.
Android still lists Freefall as on under Accessibility. That is on purpose: an app cannot switch that permission back on
by itself, so you would have to go through Android's settings each time. To take the permission away too, turn Freefall
off in that list.

## Safety

- It asks before taps that look like sending, deleting, paying or signing in, before pressing Enter outside a
  search field, and when it cannot tell what it would tap. The check matches words in button names, so a risky
  button with an unusual name can get through: watch it work. **Check twice** in the app also asks the model about each tap.
- It never types into password fields, and blacks them out of screenshots.
- Touching the screen stops it. So does the square. Turning the screen off stops it too, and hides
  the button until you unlock the phone.
- During a task, the text on screen, your request and sometimes a screenshot go to the model you chose, and nowhere else.
  Opening the bar connects to that service ahead of time, without sending anything about you.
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
