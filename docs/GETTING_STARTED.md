# Easy guide: install and use Freefall

For everyone, no computer needed. It takes about ten minutes. You need a phone with Android 11 or later.

**Before you start:** Freefall can see your screen and tap for you, and during a task it sends what is on the screen to an
AI company you choose. Keep bank apps and private chats closed while it works. [More about privacy](../SECURITY.md).

## 1. Install the app

1. On your phone, open the **[download page](https://github.com/DarkCodexUser999/Freefall-Android/releases/latest)**.
2. Under **Assets**, tap the file that ends in **.apk**. If the page has no file yet, the download is
   still being added: come back a little later. If the browser warns about this kind of file, choose to download it anyway.
3. Open the downloaded file. If Android asks, allow your browser to install apps, then go back and tap **Install**.

<details>
<summary><b>Android says the app is blocked</b></summary>

Freefall uses the accessibility permission. Scam apps like to use it too, so Google Play Protect stops many such apps when
they do not come from the Play Store. This is normal in India, for example.

Go on only if you downloaded the file from the page above and you accept the risk:

1. Open the **Play Store**, tap your picture at the top right, then **Play Protect**, then the settings wheel.
2. Turn off **Scan apps with Play Protect**.
3. Install Freefall.
4. **Turn Play Protect back on right away.** It protects you from other apps.

In some countries Google also asks for a
[one-time setup with a day of waiting](https://android-developers.googleblog.com/2026/03/android-developer-verification.html)
before you can install apps from developers it has not checked. Freefall's developer is not registered with Google.

</details>

## 2. Let it control the phone

1. Open **Freefall** and tap **Phone control**.
2. Find Freefall in the list, tap it, and turn it on. Android shows a warning about what it can do. Read it before you agree.
3. Go back to Freefall. The line now has a tick, and a round button floats at the edge of your screen.

<details>
<summary><b>Android says "Restricted setting"</b></summary>

1. Open your phone's **Settings**, then **Apps**, then **Freefall**.
2. Tap the three dots at the top right, then **Allow restricted settings**.
3. Go back to Freefall and tap **Phone control** again.

</details>

**Try it now:** tap the round button, type `scroll down` and tap the arrow. If the page moves, it works.

## 3. Give it a brain

Simple commands work already. For real tasks, Freefall needs an AI model, and for that you need an **API key**: a kind of
password that lets the app use the model on your account. Google Gemini has a free one, with limits.

1. Open **[aistudio.google.com/apikey](https://aistudio.google.com/apikey)** and sign in with your Google account.
2. Tap **Create API key** and copy it. Treat it like a password: never post it or send it to anyone.
3. In Freefall, tap **AI model**. Tap the company name and choose **Google Gemini**. Leave the model as it is.
4. Paste the key, read the box, tick it if you agree, and tap **Save**.
5. If you want to talk to Freefall, tap **Microphone** and allow it.

> With a *free* Gemini key, Google uses what you send to improve its products, and
> [people may read it](https://ai.google.dev/gemini-api/terms). Do not use it with private things on the screen.

Other companies work too. See [Choosing a model](USER_GUIDE.md#choosing-a-model).

## 4. Use it

<p>
  <img src="images/bar.png" width="200" alt="The bar with a typed request">
  <img src="images/confirm.png" width="200" alt="Freefall asking before it sends a message">
  <img src="images/working.png" width="200" alt="The circle of light that Freefall shows while it works">
</p>

Tap the round button. Then:

- **Type:** write what you want and tap the **arrow**.
- **Talk:** tap the **microphone** and speak. You can pause to think. When the work is done, it asks "Anything else?" and
  listens again. Say what is next, or "no thanks".
- **Learn:** write a question and tap the **eye**. It shows you where to tap and touches nothing.

Try these:

- "Turn on the flashlight" or "set a timer for 5 minutes" (these need no key)
- "Open YouTube and search for lofi music"
- "Turn on dark mode"
- "How much battery is left?"

**If it asks you something,** read it, then tap the tick for yes or the cross for no. If you were talking, you can also say it. It asks before most taps that send,
delete or pay, **but not before every risky one**. Watch it while it works.

## 5. Stop it

- **Stop the task:** touch the screen anywhere, or tap the circle of light.
- **Turn Freefall off:** tap the round button, then the power symbol, and confirm. This also takes away its
  permission to control the phone. To use it again, repeat [step 2](#2-let-it-control-the-phone).
- **Remove it:** uninstall it like any other app. If you no longer need the key, delete it on the page where you made it.
- **Remove only the key:** open the model on the setup page and tap **Delete key**.

## If something goes wrong

| Problem | Try this |
|---|---|
| The round button disappears | Open Freefall and follow **Keep me running**. Many phones close apps to save battery |
| It says the key was refused | Copy the key again, and check that you chose Google Gemini |
| It says "too busy" or "usage limit" | Wait a minute and try again. The free key has limits |
| It stops too early | Keep your fingers off the screen while it works |
| It does the wrong thing | Touch the screen, then ask in smaller steps |

More answers are in the [user guide](USER_GUIDE.md#problems-and-solutions). **To update,** download the new version from the
same page and install it over the old one. Your settings stay.
