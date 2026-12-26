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
import freefall.core.ModelConfig
import freefall.core.Outcome
import freefall.core.Pause
import freefall.core.RiskJudge
import freefall.core.Speech
import java.util.Locale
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
    private var aloud = false
    private val said = mutableSetOf<String>()
    private var awake = true
    private var warmedUp = 0L
    private var attempt: Attempt? = null

    /** The microphone is open for a next request that may not come. */
    private var followingUp = false

    /** The last task only explained, and the user may be following it. */
    private var guiding = false

    /** Something has happened that the user can see or hear. */
    private var reacted = false

    /** Puts the last answer back on the bar. */
    private var lastAnswer: () -> Unit = {}
    private var again: () -> Unit = {}

    /** Milliseconds between the last spoken word and the start of the task. */
    private var startedAfter: Long? = null
    @Volatile private var ownTouchUntil = 0L

    private class Question {
        val answered = CountDownLatch(1)
        @Volatile var yes = false
    }

    /** A head start on a spoken request that may not be finished yet. Touches nothing until it becomes the task. */
    private class Attempt(val text: String, val agent: Agent)

    private class Reply(val question: String) {
        val given = CountDownLatch(1)
        @Volatile var text: String? = null
    }

    override fun onServiceConnected() {
        settings = Settings(this)
        bar = Bar(this, settings, this)
        voice = Voice(this, this)
        instance = this
        askForWindows()
        awake = !locked()
        registerReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        })
        refreshButton()
    }

    fun refreshButton() = if (settings.showButton && awake) bar.attach() else bar.detach()

    /**
     * The power button. Everything stops, and Freefall gives its accessibility permission back, so that it cannot see or
     * touch the screen even by mistake. The price: an app cannot take that permission again by itself, so the user has to
     * switch it on in Android's settings next time.
     */
    override fun powerOff() {
        earlier.clear()
        getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
        disableSelf() // Android answers with onUnbind, which cleans up the rest.
    }

    /** In full each time, because Android remembers the last list it was given, also after a restart. */
    private fun askForWindows() {
        serviceInfo = AccessibilityServiceInfo().apply {
            eventTypes = AccessibilityEvent.TYPE_WINDOWS_CHANGED or AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
        }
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
        if (!awake) return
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
        unregisterReceiver(screen)
        stop()
        voice.close()
        bar.detach()
        return super.onUnbind(intent)
    }

    /** Connects ahead of time, but only to a model the user has already agreed to use. */
    override fun opened() {
        endConversation()
        connect()
    }

    /**
     * A spoken request gets [spare] connections: when the user goes on talking, the question that was already on its way
     * is dropped, and its connection with it.
     */
    private fun connect(spare: Int = 0) {
        val now = SystemClock.elapsedRealtime()
        val config = settings.config()
        if (config.problem() != null || !settings.consented(config.vendor)) return
        val first = if (warmedUp == 0L || now - warmedUp >= WARM_MS) 1 else 0
        if (first == 1) warmedUp = now
        repeat(first + spare) { thread(name = "freefall-connect") { HttpPlanner.warmUp(config) } }
    }

    private fun dropAttempt() {
        val early = attempt ?: return
        attempt = null
        early.agent.stop()
        connect(spare = 1)
    }

    override fun submit(text: String, guide: Boolean) = start(text, guide, spoken = false)

    private fun setupProblem(config: ModelConfig) = config.problem()
        ?: if (settings.consented(config.vendor)) null else "Open Freefall and agree to what is sent to ${config.vendor.title} first."

    private fun newAgent(guide: Boolean, spoken: Boolean): Agent {
        val config = settings.config()
        // Instant commands work without a model, so a missing one is only reported when a task needs it.
        val planner = if (setupProblem(config) == null) HttpPlanner(config, onRetry = host::status) else null
        val mode = when {
            guide -> Mode.GUIDE
            settings.dryRun -> Mode.DRY_RUN
            else -> Mode.DO
        }
        val judge = if (planner != null && settings.secondCheck) RiskJudge(HttpPlanner(config)) else null
        return Agent(PhoneDevice(this, touches), host, planner, config.space, mode, judge, recent(), spoken = spoken)
    }

    private fun start(text: String, guide: Boolean, spoken: Boolean) {
        if (agent != null) return
        startedAfter = if (spoken) voice.quietFor else null
        followingUp = false
        guiding = guide
        reacted = false
        again = { start(text, guide, spoken) }
        aloud = spoken || settings.speak
        said.clear()
        bar.clearMarks()
        voice.quiet()
        val problem = setupProblem(settings.config())
        val ready = attempt?.takeIf { spoken && Speech.same(it.text, text) }
        if (ready == null) attempt?.agent?.stop()
        attempt = null
        val task = ready?.agent ?: newAgent(guide, spoken)
        agent = task
        bar.working("Starting…")
        if (spoken) main.postDelayed({
            if (agent === task && !reacted) voice.speak("On it.")
        }, SLOW_MS)
        thread(name = "freefall-task") {
            val outcome = try {
                task.run(text)
            } catch (e: RuntimeException) {
                Log.e("Freefall", "task failed", e)
                Outcome(false, "Something went wrong, so I stopped.")
            }
            Log.i("Freefall", "started after ${startedAfter ?: "-"} ms of silence; ${task.timing}")
            main.post {
                finish(task, text, guide, if (problem != null && !outcome.finished && !task.stopped) Outcome(false, problem) else outcome)
            }
        }
    }

    /** Kept in memory only, for ten minutes. */
    private fun recent(): List<Exchange> {
        val oldest = SystemClock.elapsedRealtime() - REMEMBER_MS
        while (earlier.isNotEmpty() && (earlier.size > 3 || earlier.first().first < oldest)) earlier.removeFirst()
        return earlier.map { it.second }
    }

    private fun finish(task: Agent, request: String, guide: Boolean, outcome: Outcome) {
        if (agent !== task) return
        agent = null
        question = null
        replying = null
        earlier.addLast(SystemClock.elapsedRealtime() to Exchange(request, outcome.message))
        if (task.timing.turns > 0) {
            val start = startedAfter?.let { "started %.1f s after your last word, ".format(Locale.ROOT, it / 1000.0) }.orEmpty()
            settings.lastTiming = start + task.timing
        }
        if (!awake) return
        lastAnswer = { if (outcome.finished || outcome.byUser) bar.result(outcome.message) else bar.problem(outcome.message) }
        lastAnswer()
        if (!aloud || task.stopped) return
        voice.speak(outcome.message.lines().filter { it !in said }.joinToString("\n"))
        // Not after "show me how": the user is busy following the markers.
        if (!guide) voice.speak(ANYTHING_ELSE) { if (agent == null && awake) followUp() }
    }

    private fun followUp() {
        followingUp = true
        connect(spare = 1)
        voice.listen(insist = false)
    }

    private fun endConversation() {
        followingUp = false
        attempt?.agent?.stop()
        attempt = null
        voice.cancel()
        voice.quiet()
    }

    override fun retry() = again()

    override fun talk() {
        endConversation()
        again = ::talk
        connect(spare = 1)
        voice.listen()
    }

    override fun doneTalking() = voice.done()

    override fun stop() {
        agent?.stop()
        attempt?.agent?.stop()
        attempt = null
        followingUp = false
        answer(false)
        replying?.given?.countDown()
        replying = null
        voice.cancel()
        voice.quiet()
        if (agent == null) bar.close()
    }

    override fun answer(yes: Boolean) {
        question?.let {
            voice.cancel()
            voice.quiet()
            it.yes = yes
            it.answered.countDown()
        }
        question = null
    }

    /** Your input wins: touching the phone while Freefall works stops it. */
    override fun touchedOutside(at: Long) {
        if (agent == null) {
            if (at < ownTouchUntil) return
            // Somebody who goes on using the phone is not waiting to be asked, and must not be listened to.
            if (followingUp || !guiding && !voice.listening) {
                if (followingUp) bar.close()
                endConversation()
            }
            bar.touchedOutside()
            return
        }
        if (question != null || replying != null || at < ownTouchUntil) return
        Log.i("Freefall", "stopped by a touch at $at, own touches until $ownTouchUntil")
        stop()
    }

    override fun hearing(partial: String) {
        if (attempt?.let { Speech.same(it.text, partial) } == false) dropAttempt()
        if (question != null) return // Its buttons stay on the bar.
        bar.listening(partial, replying?.question ?: if (followingUp) ANYTHING_ELSE else "Listening…")
    }

    /** Finds out whether the request sounds finished, and has the first step ready in case it is. */
    override fun paused(text: String) {
        if (question != null) {
            Speech.yesOrNo(text)?.let(::answer)
            return
        }
        if (replying != null) {
            if (Speech.cutOff(text)) voice.goOn(text)
            return
        }
        if (followingUp && Speech.goodbye(text)) {
            voice.finished(text)
            return
        }
        val early = Attempt(text, newAgent(guide = false, spoken = true))
        dropAttempt()
        attempt = early
        thread(name = "freefall-listen") {
            val verdict = try {
                early.agent.prepare(text)
            } catch (e: RuntimeException) {
                Log.e("Freefall", "head start failed", e)
                Pause.UNKNOWN
            }
            Log.i("Freefall", "pause: $verdict")
            main.post {
                if (attempt !== early) return@post
                when (verdict) {
                    Pause.COMPLETE -> voice.finished(text)
                    Pause.CUT_OFF -> voice.goOn(text)
                    Pause.UNKNOWN -> Unit
                }
            }
        }
    }

    /** The user had only paused, and the task has already begun: drop it. The whole request comes next. */
    override fun resumed() {
        val early = agent ?: return
        agent = null
        early.stop()
        answer(false)
        replying?.given?.countDown()
        replying = null
        bar.clearMarks()
    }

    override fun silence() {
        if (question != null) return
        followingUp = false
        lastAnswer()
    }

    override fun loudness(decibels: Float) = bar.hear(decibels)

    override fun heard(text: String) {
        if (question != null) {
            // Anything but a clear yes or no leaves the question open, for the buttons.
            voice.cancel()
            Speech.yesOrNo(text)?.let(::answer)
        } else if (replying != null) {
            voice.cancel()
            reply(text)
        } else if (followingUp && Speech.goodbye(text)) {
            endConversation()
            bar.close()
        } else {
            start(text, guide = false, spoken = true)
        }
    }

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
            main.post {
                if (agent == null || question != null || replying != null) return@post
                if (text != Agent.THINKING) reacted = true
                bar.working(text)
            }
        }

        override fun say(text: String) {
            main.post {
                if (agent == null) return@post
                reacted = true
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
                    reacted = true
                    this@FreefallService.question = asked
                    bar.ask(question)
                    if (aloud) voice.speak("$question Say yes or no.") {
                        if (this@FreefallService.question === asked) voice.listen(insist = false)
                    }
                }
            }
            asked.answered.await(CONFIRM_SECONDS, TimeUnit.SECONDS)
            main.post {
                if (this@FreefallService.question !== asked) return@post
                this@FreefallService.question = null
                voice.cancel()
            }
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
                    reacted = true
                    replying = waiting
                    bar.askForReply(question)
                    if (aloud) voice.speak(question) {
                        // It asked aloud, so it can be answered aloud.
                        if (replying === waiting) voice.listen()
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
        override fun before(x: Float, y: Float, touch: Boolean) {
            ownTouchUntil = Long.MAX_VALUE
            onMain {
                bar.pointAt(x, y)
                if (touch) bar.passThrough(true)
            }
            if (touch) Thread.sleep(WINDOW_UPDATE_MS)
        }

        override fun after() {
            ownTouchUntil = SystemClock.uptimeMillis() + OWN_TOUCH_MS
            onMain { bar.passThrough(false) }
        }

        override fun forgetScreen() {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) clearCache()
            else onMain { askForWindows() } // Asking again, even for the same, also drops the copy.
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
        private const val ANYTHING_ELSE = "Anything else?"
        private const val SLOW_MS = 600L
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
