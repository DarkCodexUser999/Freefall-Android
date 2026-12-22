package freefall.android

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import freefall.core.Agent
import freefall.core.Host
import freefall.core.HttpPlanner
import freefall.core.Outcome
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
    @Volatile private var ownTouchUntil = 0L

    private class Question {
        val answered = CountDownLatch(1)
        @Volatile var yes = false
    }

    override fun onServiceConnected() {
        settings = Settings(this)
        bar = Bar(this, this)
        voice = Voice(this, this)
        instance = this
        refreshButton()
    }

    fun refreshButton() = if (settings.showButton) bar.attach() else bar.detach()

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        stop()
        voice.close()
        bar.detach()
        return super.onUnbind(intent)
    }

    override fun submit(text: String) {
        if (agent != null) return
        voice.quiet()
        val config = settings.config()
        // Instant commands work without a model, so a missing one is only reported when a task needs it.
        val problem = config.problem()
            ?: if (settings.consented(config.vendor)) null else "Open Freefall and agree to what is sent to ${config.vendor.title} first."
        val planner = if (problem == null) HttpPlanner(config) else null
        val task = Agent(PhoneDevice(this, touches), host, planner, config.space, settings.dryRun)
        agent = task
        bar.working("Starting…")
        thread(name = "freefall-task") {
            val outcome = try {
                task.run(text)
            } catch (e: RuntimeException) {
                android.util.Log.e("Freefall", "task failed", e)
                Outcome(false, "Something went wrong, so I stopped.")
            }
            main.post { finish(task, if (planner == null && !outcome.finished && !task.stopped) problem!! else outcome.message) }
        }
    }

    private fun finish(task: Agent, message: String) {
        if (agent !== task) return
        agent = null
        question = null
        bar.result(message)
        if (settings.speak && !task.stopped) voice.speak(message)
    }

    override fun talk() = voice.listen()

    override fun stop() {
        agent?.stop()
        answer(false)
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
    override fun touchedOutside() {
        if (agent == null || question != null || SystemClock.uptimeMillis() < ownTouchUntil) return
        stop()
    }

    override fun hearing(partial: String) = bar.working(partial.ifBlank { "Listening…" })

    override fun heard(text: String) = submit(text)

    override fun failed(reason: String) = bar.result(reason)

    private val host = object : Host {
        override fun status(text: String) {
            main.post { if (agent != null && question == null) bar.working(text) }
        }

        override fun say(text: String) {
            main.post {
                if (agent == null) return@post
                bar.working(text)
                if (settings.speak) voice.speak(text)
            }
            Thread.sleep(READING_MS)
        }

        override fun confirm(question: String): Boolean {
            val asked = Question()
            main.post {
                if (agent == null || agent?.stopped == true) {
                    asked.answered.countDown()
                } else {
                    this@FreefallService.question = asked
                    bar.ask(question)
                }
            }
            asked.answered.await(CONFIRM_SECONDS, TimeUnit.SECONDS)
            main.post { if (this@FreefallService.question === asked) this@FreefallService.question = null }
            // The user's finger may still be on the way up.
            ownTouchUntil = SystemClock.uptimeMillis() + OWN_TOUCH_MS
            return asked.yes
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
        private const val OWN_TOUCH_MS = 400L
        private const val WINDOW_UPDATE_MS = 60L
        private const val READING_MS = 1200L

        /** Set while the user has the service turned on. Main thread only. */
        var instance: FreefallService? = null
            private set
    }
}
