# User guide

Everything about installing, setting up and using Freefall 0.7.0. New here? Start with the [easy guide](GETTING_STARTED.md). Read [Privacy and security](../SECURITY.md) before you add a model.

- [Install](#install)
- [Set up](#set-up)
- [Give it a task](#give-it-a-task)
- [What the symbols mean](#what-the-symbols-mean)
- [Talk to it](#talk-to-it)
- [Commands that need no model](#commands-that-need-no-model)
- [When it asks you something](#when-it-asks-you-something)
- [Options](#options)
- [Stop it, or turn it off](#stop-it-or-turn-it-off)
- [Keep it running](#keep-it-running)
- [Problems and solutions](#problems-and-solutions)

## Install

You need a phone with Android 11 or later. Freefall is not in the Play Store. Download the APK from the
[releases page](https://github.com/DarkCodexUser999/Freefall-Android/releases/latest) on your phone and open it. Android asks
whether your browser may install other apps.

To check that a download is intact, compare its SHA-256 checksum with the one on the releases page.

You can also [build it yourself](../CONTRIBUTING.md#build-the-app). Connect the phone with USB debugging on and run:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

**Google Play Protect may block it.** In some countries, India among them, it stops apps that use accessibility
[when they come from a browser, a messaging app or a file manager](https://blog.google/intl/en-in/products/launching-enhanced-fraud-protection-pilot-in-india/),
because scammers use the same permission. That is a good reason to install only an APK from the releases page
above or one you built yourself. If you pause Play Protect to install it, turn it back on right afterwards.

## Set up

Open Freefall. The page shows what is left to do, and each line gets a tick when it is done.

1. **Phone control.** Tap it, choose Freefall in Android's list of installed apps, and turn it on. If Android says the setting is
   restricted, open Freefall's **App info**, tap the menu at the top right, choose **Allow restricted settings**, and try again.
   Android 13 and later do this for apps installed from a file.
2. **Microphone.** Only needed for talking.
3. **AI model.** Choose a company, paste an API key, tick the box to agree to what is sent, and tap **Save**.

When the page says **Ready**, a round button floats at the edge of your screen. You can drag it anywhere.

### Choosing a model

An API key is a password that lets an app use a model on your account. **The model's company bills you, not Freefall.**
Every step of a task is one request, and a task can take up to 30, so set a spending limit there if you can.

| Company | Model filled in for you | Where to get a key |
|---|---|---|
| OpenAI | `gpt-6-luna` | [platform.openai.com](https://platform.openai.com/api-keys) |
| OpenRouter | `anthropic/claude-haiku-5.5` | [openrouter.ai](https://openrouter.ai/settings/keys) |
| Anthropic | `claude-haiku-5-5` | [platform.claude.com](https://platform.claude.com/settings/keys) |
| Google Gemini | `gemini-3.1-flash-lite` | [aistudio.google.com](https://aistudio.google.com/apikey) |
| Your own server | none | Depends on the server. Often no key is needed |

You can type any other model of the same company. It should be able to read pictures. A small, fast model usually feels
better than a large one, because Freefall waits for it at every step.

**Your own server** can be any that speaks the OpenAI chat format, such as Ollama or LM Studio on your computer. Enter its
address, for example `http://192.168.1.20:11434/v1`. Plain `http` works only for private network addresses.

## Give it a task

Tap the round button, type what you want, and tap the arrow. Say it the way you would to a person:

- "Turn on dark mode"
- "Open YouTube and search for lofi music"
- "How much battery is left?"
- "Write Anna that I'll be ten minutes late"

<p>
  <img src="images/bar.png" width="230" alt="The bar with a typed request">
  <img src="images/confirm.png" width="230" alt="Freefall asking before it sends a message">
  <img src="images/guide.png" width="230" alt="Show me how: a marker on the Display setting, with the answer below it">
</p>

While it works, the bar rolls up into a circle of flowing light, and a dot shows where it taps. Tap the circle to stop.
Then it shows the answer.
**Tap the answer to type your next request.** It remembers your last three requests for ten minutes, so "now do the same for Ben" works.

**Show me how.** Tap the eye instead of the arrow, and Freefall explains the steps and marks where to tap, but touches nothing.

**It can be wrong.** It can tap the wrong thing, or say a task is done when it is not. Watch it work, above all in chats
and shops, and check the result. It does badly in games and in apps that block
screenshots, such as many banking apps.

## What the symbols mean

Long-press a symbol to read its name.

| Symbol | Meaning |
|---|---|
| Arrow | Do it |
| Eye | Show me how |
| Microphone | Talk |
| Black circle with two eyes | Resting. Tap to open the bar, drag to move it |
| Square in a circle of light | Working. Tap to stop |
| Tick | Yes. While it listens: I am done talking |
| Cross | No, cancel or close |
| Round arrow | Try again, after a problem |
| Power | Turn Freefall off |

You can also start from Quick Settings, the tiles you see when you pull down from the top. Edit the tiles and add **Freefall**.

## Talk to it

<p>
  <img src="images/listening.png" width="230" alt="The bar while it listens to a spoken request">
  <img src="images/working.png" width="230" alt="The circle of light that Freefall shows while it works">
  <img src="images/next.png" width="230" alt="The bar asks: Anything else?">
</p>

Tap the microphone and speak. It works like a conversation:

1. **Take your time.** When you pause, Freefall looks at your words. "Open YouTube" is a complete request, so it starts at
   once. After "remind me to" it waits several seconds for the rest. When it cannot tell, it starts after two seconds of silence.
2. **Add something.** If you go on speaking just after it has started, it stops and starts again with everything you said.
3. **Answer its questions.** It asks when only you know the answer, or before a risky tap. Say the answer, or "yes" or "no".
   Only a clear yes counts as one.
4. **Carry on.** When the work is done it says so, asks "Anything else?" and listens for about six seconds. Say the
   next request, or "no thanks". Staying quiet or touching the screen also ends the conversation.

Tap the tick to start right away, or the cross to cancel. If you say nothing for eight seconds after tapping the microphone,
it stops listening. Spoken replies need a text-to-speech voice on the phone, which nearly every phone has. Without one, you
read them.

There is no wake word like "Hey Google". The microphone is on only after you tap the symbol and for the short moments
above. [What is sent while you speak](../SECURITY.md#what-leaves-the-phone).

## Commands that need no model

These work at once, without a key, and send nothing on your screen to a model. They must be in English, or in the few Hindi
phrases below. For anything else you can use any language your model knows.

| Say or type | What happens |
|---|---|
| "scroll down", "scroll up", "scroll down a little" | Scrolls half a screen, or a quarter |
| "page down", "page up" | Scrolls most of a screen |
| "go back", "go home" | Like the phone's own buttons |
| "recent apps", "show notifications" | Opens them |
| "open Maps", "WhatsApp kholo" | Opens an installed app, also when the name was heard a little wrong |
| "turn on the flashlight", "torch off", "torch on karo" | Switches the light |
| "volume up", "turn down the volume", "mute", "unmute" | Changes the sound of music and videos |
| "play", "pause the music", "next song", "previous song" | Controls the app that played last |
| "set a timer for 5 minutes" | Starts a timer in the clock app |
| "set an alarm for 7:30 am", "wake me up at 6 am" | Sets an alarm. Without am or pm the model decides |
| "search YouTube for cats", "search cats on Google" | Opens the results |

## When it asks you something

**A yes or no question** appears before a tap that looks like sending, deleting, paying, signing in, calling, installing
or giving permission, and when Freefall cannot tell what it would tap. Read it, then tap the tick or the cross. No answer
within a minute counts as no. A no ends the task.

**An open question** appears when only you know the answer, such as which Anna you mean. Type or say it, and the task goes
on. After five minutes without an answer the task ends.

Not every risky tap leads to a question. See [what does not protect you](../SECURITY.md#what-does-not-protect-you).

## Options

These are the four round switches on the setup page.

| Option | What it does | At first |
|---|---|---|
| Talk back | Reads every reply aloud, also when you typed | Off |
| On top | Shows the floating button. When it is off, start from Quick Settings | On |
| Check twice | Asks the model about each tap first. Slower and safer | Off |
| Dry run | Lists the steps it would take, and taps nothing. The model still sees your screen | Off |

Dry run is a good way to try a new model.

<p>
  <img src="images/setup.png" width="230" alt="The setup page">
</p>

## Stop it, or turn it off

- **Stop a task:** touch the screen anywhere, or tap the circle. Turning the screen off stops it too. If you touch at the very moment
  Freefall is tapping, touch again.
- **Turn it off:** open the bar, tap the power symbol and confirm. It stops reading the screen, listening and working in the
  background, and gives the accessibility permission back to Android.
- **Turn it on again:** open the app, tap **Phone control**, and turn Freefall on in Android's list. Only you can do this,
  so no app can wake it behind your back. [More about this](../SECURITY.md#turning-it-off).

## Keep it running

Some phone makers close apps in the background to save battery, and then the button disappears. The setup page shows the
steps for your phone under **Keep me running**:

| Phone | What to change in Freefall's app info |
|---|---|
| OnePlus, Oppo, Realme | Battery usage: allow background activity and auto launch. In recent apps, open Freefall's menu and choose Lock |
| Xiaomi, Redmi, Poco | Turn on Autostart. Battery saver: No restrictions. Other permissions: allow opening new windows in the background |
| Samsung | Battery: Unrestricted |
| Vivo, iQOO, Huawei, Honor | Battery: allow background use and auto launch |
| Others | Battery: Unrestricted, if the button disappears |

The names differ a little between Android versions.

## Problems and solutions

| What you see | What to do |
|---|---|
| Android will not let you turn on phone control | Allow restricted settings, as in [Set up](#set-up), step 1 |
| The button is gone | Unlock the phone. Then check that **On top** is on, open the app and turn **Phone control** on in case Freefall was turned off, and see [Keep it running](#keep-it-running) |
| "… refused the API key" | Paste the key again, and check that it belongs to the company you chose |
| "… does not know the model" | Check the spelling of the model name on the company's site |
| "… is too busy right now (error 503)" | The company's servers are full. Freefall has already tried again a few times. Wait a minute or choose another model |
| "… says you have reached a usage limit" | Wait, or check your plan and credit with the company |
| "I can't reach …" | Check the internet connection. For your own server, check that the phone is on the same network |
| "I can't see this screen" | The app hides its contents and blocks screenshots. Freefall cannot work there |
| "I kept trying the same thing, so I stopped" | Say it in smaller steps, or try a stronger model |
| "Allow the microphone in the Freefall app first" | Tap **Microphone** on the setup page |
| It stops when you did not want it to | Something touched the screen. Keep your fingers off while it works |
| It is slow | Look at **Last task** at the bottom of the setup page. If most of the time is "waiting for the model", try a faster model, and turn **Check twice** off |
| A new version will not install over the old one | One was downloaded and the other was built on a computer, so they are signed with different keys. Uninstall the old one first. You will have to enter your settings and key again |

Still stuck? Open an [issue](https://github.com/DarkCodexUser999/Freefall-Android/issues) with your phone model, Android
version and the text of the message. Leave out API keys and pictures of private screens.
