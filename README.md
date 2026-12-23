# Freefall for Android

Say or type what you want, and an AI model operates your phone: it opens apps, taps, scrolls and types until the job is done.

![Version 0.5.0](https://img.shields.io/badge/version-0.5.0-black)
![Android 11 or later](https://img.shields.io/badge/Android-11%20or%20later-black)
![Kotlin](https://img.shields.io/badge/Kotlin-no%20extra%20libraries-black)
[![MIT license](https://img.shields.io/badge/license-MIT-black)](LICENSE)

<p>
  <img src="docs/images/bar.png" width="200" alt="The bar with a typed request">
  <img src="docs/images/confirm.png" width="200" alt="Freefall asking before it sends a message">
  <img src="docs/images/guide.png" width="200" alt="Show me how: a marker on the Display setting, with the answer below it">
  <img src="docs/images/setup.png" width="200" alt="The setup page">
</p>

This is an unofficial Android version of [Freefall](https://github.com/walidboulanouar/freefall), an agent for the
desktop, rewritten in Kotlin. It is not affiliated with Freefall or OpenAI.

> [!IMPORTANT]
> Freefall reads your screen and sends it to the AI model you choose. It asks before taps that look risky, but it can
> miss some. Read [Privacy and security](SECURITY.md) first, and watch it work.

## What it can do

- **Work inside any app** that shows its controls to Android: "open YouTube and search for lofi music", "turn on dark mode".
- **Listen and answer aloud.** It waits through short pauses, and can ask you a question in the middle of a task.
- **Show you how** instead: it explains the steps and marks where to tap, and touches nothing.
- **Follow up.** After one request, "now do the same for Ben" works.
- **Do simple things at once**, without a model or a key: "scroll down", "go back", "open Maps", "search YouTube for cats".
- **Use the model you like**: OpenAI, Anthropic, Google Gemini, OpenRouter, or your own server such as Ollama or LM Studio.
- **Stay out of the way**: a round button that opens into a small black bar, and a power symbol that turns everything off.

## Get started

1. [Build the app](CONTRIBUTING.md#build-the-app) and [install it](docs/USER_GUIDE.md#install). There is no ready-made download yet.
2. Open Freefall and turn on **Phone control**. Android may first ask you to
   [allow restricted settings](docs/USER_GUIDE.md#set-up).
3. Tap the round button and type "scroll down". This works without a model.
4. For real tasks, [choose a model](docs/USER_GUIDE.md#choosing-a-model) and paste your API key. The model's company bills you for its use.

## How it works

Freefall repeats three steps until the task is done, up to 30 times:

1. **Look.** Android's accessibility service lists the controls on screen, such as `#4 button "Search"`. A picture is added only
   when the list says too little.
2. **Think.** The model gets that list with your request, and writes short commands, such as `press #4`.
3. **Act.** Fixed safety rules check each command and ask you if needed. Then the app does it.

[How it works](docs/ARCHITECTURE.md) explains this in detail, with the reasons behind the design.

## Privacy and security in short

- Nothing on your screen is sent until you have agreed and given it a task. There is no Freefall server and no tracking.
- It asks before taps that look like sending, deleting, paying or signing in. The rules match words on buttons, so a risky
  button with an unusual name can get through.
- It never types into password fields, and blacks them out of pictures. Other private things on screen are not hidden.
- API keys are encrypted on the phone and left out of backups.
- Touching the screen stops it.

The [full page](SECURITY.md) lists everything that leaves the phone, and what does **not** protect you.

## Where it stands

This is an early version. It has run on a OnePlus phone with Google Gemini and on an Android 11 emulator. Other phones are
untested, and phone makers differ, above all in how they [close background apps](docs/USER_GUIDE.md#keep-it-running).

Left out on purpose, compared with the desktop version: a voice connection that is always on, and the MCP server.

## Documentation

| Page | What is in it |
|---|---|
| [User guide](docs/USER_GUIDE.md) | Installing, setting up, every symbol and option, problems and solutions |
| [Privacy and security](SECURITY.md) | What it can see, where that goes, what protects you, how to report a problem |
| [How it works](docs/ARCHITECTURE.md) | The path of a request, the command language, the design choices |
| [Contributing](CONTRIBUTING.md) | Building, testing, finding your way in the code, rules for changes |
| [Change log](CLAUDE.md#change-log) | What changed in each version |

## License

[MIT](LICENSE). The command language, the prompt and the lists of risk words are adapted from Freefall, also MIT, and the
typeface is Figtree, under the SIL Open Font License. See [NOTICE](NOTICE).
