package freefall.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import freefall.core.Agent
import freefall.core.Exchange
import freefall.core.Host
import freefall.core.HttpPlanner
import freefall.core.Mode
import freefall.core.Outcome
import freefall.core.RiskJudge
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Runs tasks. The bar and the agent's lifecycle live on the main thread; each task has its own thread. */
class FreefallService : AccessibilityService(), Bar.Actions, Voice.Events {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var settings: Settings
    private lateinit var bar: Bar
    private lateinit var voice: Voice

    private var agent: Agent? = null
    private var question: Question? = null
    private var replying: Reply? = null
    private val earlier = ArrayDeque<Pair<Long, Exchange>>()
    private var spokenTask = false
    private var aloud = false
    private val said = mutableSetOf<String>()
    private var awake = true
    private var warmedUp = 0L
    private var again: () -> Unit = {}
    @Volatile private var ownTouchUntil = 0L

    private class Question {
        val answered = CountDownLatch(1)
        @Volatile var yes = false
    }

    private class Reply(val question: String) {
        val given = CountDownLatch(1)
        @Volatile var text: String? = null
    }

    override fun onServiceConnected() {
        settings = Settings(this)
        bar = Bar(this, settings, this)
        voice = Voice(this, this)
        instance = this
        if (settings.off) sleep() else wake()
    }

    fun refreshButton() = if (settings.showButton && awake && !settings.off) bar.attach() else bar.detach()

    /**
     * The power button. An app that switches its own accessibility service off cannot switch it on again: the user would
     * have to go through Android's settings every time. So the service stays listed as on, but asks Android for no
     * events and no windows, listens to nothing and shows nothing. It stays that way, also after a restart of the
     * phone, until the user opens the app.
     */
    override fun powerOff() {
        if (settings.off) return
        settings.off = true
        unregisterReceiver(screen)
        sleep()
        getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
    }

    fun powerOn() {
        if (!settings.off) return
        settings.off = false
        wake()
    }

    private fun sleep() {
        stop()
        voice.close()
        bar.detach()
        earlier.clear()
        again = {}
        ask(events = 0, flags = 0)
    }

    /** Spelled out each time: after a restart Android may still remember the empty list from a power-off. */
    private fun ask(events: Int, flags: Int) {
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = events
            this.flags = flags
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            packageNames = if (events == 0) arrayOf(packageName) else null
        }
    }

    private fun askForWindows() = ask(
        events = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
        flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS,
    )

    private fun wake() {
        askForWindows()
        awake = !locked()
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        refreshButton()
    }

    /**
     * Android draws our bar above everything, even the lock screen and the clock some phones show while the screen is
     * "off". So it goes away with the screen, along with the task, and comes back once the phone is unlocked.
     */
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                awake = false
                bar.detach()
                stop()
            } else if (!awake && !locked()) {
                awake = true
                refreshButton()
            }
        }
    }

    private fun locked() = getSystemService(KeyguardManager::class.java).isKeyguardLocked

    fun openFromTile() {
        if (!awake || settings.off) return
        // Close the panel first, or the task would start on it.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
        else performGlobalAction(GLOBAL_ACTION_BACK)
        bar.attach()
        if (agent == null) bar.open()
    }

    /** Only windows coming and going: no typing, no text. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED) bar.keyboardMoved()
        else if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.packageName != packageName) bar.screenChanged()
    }

    override fun keyboardTop(): Int? =
        windows.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }?.let { Rect().also(it::getBoundsInScreen).top }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        if (!settings.off) unregisterReceiver(screen)
        stop()
        voice.close()
        bar.detach()
        return super.onUnbind(intent)
    }

    /** Connects ahead of time, but only to a model the user has already agreed to use. */
    override fun opened() {
        val now = SystemClock.elapsedRealtime()
        val config = settings.config()
        if (config.problem() != null || !settings.consented(config.vendor) || now - warmedUp < WARM_MS && warmedUp > 0) return
        warmedUp = now
        thread(name = "freefall-connect") { HttpPlanner.warmUp(config) }
    }

    override fun submit(text: String, guide: Boolean) = start(text, guide, spoken = false)

    private fun start(text: String, guide: Boolean, spoken: Boolean) {
        if (agent != null || settings.off) return
        again = { start(text, guide, spoken) }
        spokenTask = spoken
        aloud = spoken || settings.speak
        said.clear()
        bar.clearMarks()
        voice.quiet()
        val config = settings.config()
        // Instant commands work without a model, so a missing one is only reported when a task needs it.
        val problem = config.problem()
            ?: if (settings.consented(config.vendor)) null else "Open Freefall and agree to what is sent to ${config.vendor.title} first."
        val planner = if (problem == null) HttpPlanner(config, onRetry = host::status) else null
        val mode = when {
            guide -> Mode.GUIDE
            settings.dryRun -> Mode.DRY_RUN
            else -> Mode.DO
        }
        val judge = if (planner != null && settings.secondCheck) RiskJudge(HttpPlanner(config)) else null
        val task = Agent(PhoneDevice(this, touches), host, planner, config.space, mode, judge, recent())
        agent = task
        bar.working("Starting…")
        thread(name = "freefall-task") {
            val outcome = try {
                task.run(text)
            } catch (e: RuntimeException) {
                Log.e("Freefall", "task failed", e)
                Outcome(false, "Something went wrong, so I stopped.")
            }
            Log.i("Freefall", task.timing.toString())
            main.post {
                finish(task, text, if (planner == null && !outcome.finished && !task.stopped) Outcome(false, problem!!) else outcome)
            }
        }
    }

    /** Kept in memory only, for ten minutes. */
    private fun recent(): List<Exchange> {
        val oldest = SystemClock.elapsedRealtime() - REMEMBER_MS
        while (earlier.isNotEmpty() && (earlier.size > 3 || earlier.first().first < oldest)) earlier.removeFirst()
        return earlier.map { it.second }
    }

    private fun finish(task: Agent, request: String, outcome: Outcome) {
        if (agent !== task) return
        agent = null
        question = null
        replying = null
        earlier.addLast(SystemClock.elapsedRealtime() to Exchange(request, outcome.message))
        if (task.timing.turns > 0) settings.lastTiming = task.timing.toString()
        if (!awake) return
        if (outcome.finished || outcome.byUser) bar.result(outcome.message) else bar.problem(outcome.message)
        if (aloud && !task.stopped) voice.speak(outcome.message.lines().filter { it !in said }.joinToString("\n"))
    }

    override fun retry() = again()

    override fun talk() {
        again = ::talk
        opened()
        voice.listen()
    }

    override fun doneTalking() = voice.done()

    override fun stop() {
        agent?.stop()
        answer(false)
        replying?.given?.countDown()
        replying = null
        voice.cancel()
        voice.quiet()
        if (agent == null) bar.close()
    }

    override fun answer(yes: Boolean) {
        question?.let {
            it.yes = yes
            it.answered.countDown()
        }
        question = null
    }

    /** Your input wins: touching the phone while Freefall works stops it. */
    override fun touchedOutside(at: Long) {
        if (agent == null) {
            if (at >= ownTouchUntil) bar.touchedOutside()
            return
        }
        if (question != null || replying != null || at < ownTouchUntil) return
        Log.i("Freefall", "stopped by a touch at $at, own touches until $ownTouchUntil")
        stop()
    }

    override fun hearing(partial: String) = bar.listening(partial.ifBlank { replying?.question ?: "Listening…" })

    override fun loudness(decibels: Float) = bar.hear(decibels)

    override fun heard(text: String) = if (replying != null) reply(text) else start(text, guide = false, spoken = true)

    override fun failed(reason: String) = if (replying != null) bar.askForReply("${replying?.question}\n$reason") else bar.problem(reason)

    override fun reply(text: String) {
        replying?.let {
            it.text = text
            it.given.countDown()
        }
        replying = null
        bar.working("Thanks, carrying on…")
    }

    private val host = object : Host {
        override fun status(text: String) {
            main.post { if (agent != null && question == null && replying == null) bar.working(text) }
        }

        override fun say(text: String) {
            main.post {
                if (agent == null) return@post
                bar.working(text)
                said += text.lines()
                if (aloud) voice.speak(text)
            }
        }

        override fun confirm(question: String): Boolean {
            val asked = Question()
            main.post {
                if (agent == null || agent?.stopped == true) {
                    asked.answered.countDown()
                } else {
                    this@FreefallService.question = asked
                    bar.ask(question)
                    if (aloud) voice.speak(question)
                }
            }
            asked.answered.await(CONFIRM_SECONDS, TimeUnit.SECONDS)
            main.post { if (this@FreefallService.question === asked) this@FreefallService.question = null }
            // The user's finger may still be on the way up.
            ownTouchUntil = SystemClock.uptimeMillis() + OWN_TOUCH_MS
            return asked.yes
        }

        override fun ask(question: String): String? {
            val waiting = Reply(question)
            main.post {
                if (agent == null || agent?.stopped == true) {
                    waiting.given.countDown()
                } else {
                    replying = waiting
                    bar.askForReply(question)
                    if (aloud) voice.speak(question) {
                        // A conversation: someone who asked by voice can answer by voice.
                        if (spokenTask && replying === waiting) voice.listen()
                    }
                }
            }
            waiting.given.await(REPLY_SECONDS, TimeUnit.SECONDS)
            main.post { if (replying === waiting) replying = null }
            ownTouchUntil = SystemClock.uptimeMillis() + OWN_TOUCH_MS
            return waiting.text
        }
    }

    private val touches = object : PhoneDevice.GestureGuard {
        override fun before(x: Float, y: Float) {
            ownTouchUntil = Long.MAX_VALUE
            onMain {
                bar.pointAt(x, y)
                bar.passThrough(true)
            }
            Thread.sleep(WINDOW_UPDATE_MS)
        }

        override fun after() {
            ownTouchUntil = SystemClock.uptimeMillis() + OWN_TOUCH_MS
            onMain { bar.passThrough(false) }
        }

        override fun forgetScreen() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) clearCache()
            // Asking again, even for the same, also drops the copy. On the main thread, so never after a power-off.
            else onMain { if (!settings.off) askForWindows() }
        }

        override fun mark(x: Float, y: Float, label: String) = onMain { bar.mark(x, y, label) }
    }

    private fun onMain(work: () -> Unit) {
        val done = CountDownLatch(1)
        main.post {
            work()
            done.countDown()
        }
        done.await(1, TimeUnit.SECONDS)
    }

    companion object {
        private const val CONFIRM_SECONDS = 60L
        private const val REPLY_SECONDS = 300L
        private const val REMEMBER_MS = 10 * 60_000L
        private const val OWN_TOUCH_MS = 400L
        private const val WINDOW_UPDATE_MS = 60L
        private const val WARM_MS = 60_000L

        /** Set while the user has the service turned on. Main thread only. */
        var instance: FreefallService? = null
            private set
    }
}
