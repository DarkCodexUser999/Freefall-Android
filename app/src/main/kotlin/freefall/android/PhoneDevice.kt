package freefall.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.KeyguardManager
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.display.DisplayManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.AlarmClock
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Display
import android.view.KeyEvent
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import freefall.core.Command
import freefall.core.Device
import freefall.core.DeviceException
import freefall.core.Element
import freefall.core.Key
import freefall.core.Links
import freefall.core.Observation
import freefall.core.Quick
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.max

/** Reads and operates the phone through the accessibility service. Runs on the agent's thread. */
class PhoneDevice(
    private val service: AccessibilityService,
    private val gestures: GestureGuard,
) : Device {
    /** Lets taps pass through Freefall's own bar, and marks them as ours rather than the user's. */
    interface GestureGuard {
        /** [touch] is false when Android presses the control itself, so that nothing can land on the bar. */
        fun before(x: Float, y: Float, touch: Boolean = true)
        fun after()

        /**
         * Android keeps a copy of the controls it has already handed out, and that copy can lag behind the screen, above
         * all just after the service was turned on. This makes the next look ask the app itself.
         */
        fun forgetScreen()

        /** Guide mode: show the user a place on the screen. */
        fun mark(x: Float, y: Float, label: String)
    }

    private val reader = ScreenReader(service)
    private var tree: ScreenTree? = null
    private var treeAt = 0L
    private var scale = 1f

    /** What the screen showed before the last action, to notice when the action has had its effect. */
    private var before: ScreenTree? = null

    override fun glance(): Observation {
        checkUnlocked()
        val screen = screenSize()
        var now = reader.read(screen)
        // Our own keyboard is still sliding away after a typed request, and would take the swipe or the Back.
        for (i in 1..10) {
            if (!now.keyboard) break
            Thread.sleep(LOOK_EVERY_MS)
            now = reader.read(screen)
        }
        return observation(screen, now)
    }

    override fun observe(): Observation {
        checkUnlocked()
        val screen = screenSize()
        return observation(screen, settle(screen))
    }

    override fun picture(): String? {
        val seen = tree ?: return null
        val screen = screenSize()
        return screenshot()?.let { encode(it, (screen.width() * scale).toInt(), (screen.height() * scale).toInt(), seen) }
    }

    private fun observation(screen: Rect, seen: ScreenTree): Observation {
        tree = seen
        treeAt = SystemClock.uptimeMillis()
        scale = minOf(1f, MAX_SIDE / max(screen.width(), screen.height()).toFloat())
        val width = (screen.width() * scale).toInt()
        val height = (screen.height() * scale).toInt()
        return Observation(width, height, null, seen.app, seen.elements.map(::scaled), seen.dialogText)
    }

    override fun perform(command: Command, screen: Observation): String? {
        checkUnlocked()
        val harmless = command is Command.Open || command is Command.Press || command is Command.Scroll ||
            command is Command.Do || command is Command.Timer || command is Command.Alarm
        if (tree?.packageName == service.packageName && !harmless) {
            return "this is the Freefall app itself; open another app"
        }
        // After typing in the same turn, compare with the screen as it is now, not as it was before the typing.
        before = if (before == null) tree else reader.read(screenSize())
        return when (command) {
            is Command.Click -> at(command.x, command.y, screen) { x, y -> gesture(x, y, tap(x, y)) }
            is Command.DoubleTap -> at(command.x, command.y, screen) { x, y -> gesture(x, y, tap(x, y), tap(x, y, start = 120)) }
            is Command.LongPress -> at(command.x, command.y, screen) { x, y ->
                gesture(x, y, tap(x, y, duration = ViewConfiguration.getLongPressTimeout() + 200L))
            }
            is Command.Drag -> at(command.x1, command.y1, screen) { x, y ->
                gesture(x, y, stroke(x, y, command.x2 / scale, command.y2 / scale, 500))
            }
            is Command.Scroll -> scroll(command)
            is Command.PressElement -> element(command.id) { press(it) }
            is Command.TypeInto -> element(command.id) { type(it, command.text) }
            is Command.Type -> {
                val field = service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (field == null) "no text field is focused" else type(field, command.text)
            }
            is Command.Press -> key(command.key)
            is Command.Open -> open(command.target)
            is Command.Do -> quick(command.what)
            is Command.Timer -> start(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, command.seconds).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
            is Command.Alarm -> start(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, command.hour)
                .putExtra(AlarmClock.EXTRA_MINUTES, command.minute).putExtra(AlarmClock.EXTRA_SKIP_UI, true))
            else -> null
        }
    }

    override fun point(x: Int, y: Int, label: String) = gestures.mark(x / scale, y / scale, label)

    /** The control may have moved or changed while the model was writing or the user was deciding. */
    private fun element(id: Int, act: (AccessibilityNodeInfo) -> String?): String? {
        val seen = tree ?: return CHANGED
        val node = seen.nodes[id] ?: return CHANGED
        val before = seen.elements.first { it.id == id }
        val screen = screenSize()
        val now = reader.read(screen)
        val same = now.elements.firstOrNull { now.nodes[it.id] == node }
        if (!node.refresh() || now.packageName != seen.packageName || same == null || same.label != before.label) return CHANGED
        return act(node)
    }

    private fun at(x: Int, y: Int, screen: Observation, act: (Float, Float) -> String?): String? {
        val now = reader.read(screenSize())
        val target = Observation(screen.width, screen.height, null, now.app, now.elements.map(::scaled)).at(x, y)
        if (now.packageName != tree?.packageName || target?.label != screen.at(x, y)?.label) return CHANGED
        return act(x / scale, y / scale)
    }

    private fun press(node: AccessibilityNodeInfo): String? {
        val box = Rect().also(node::getBoundsInScreen)
        if (box.isEmpty) return CHANGED
        if (node.isClickable) {
            // Android reports even this as a touch outside our bar, so it has to be marked as ours too.
            gestures.before(box.exactCenterX(), box.exactCenterY(), touch = false)
            val clicked = try {
                node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            } finally {
                gestures.after()
            }
            if (clicked) return null
        }
        return gesture(box.exactCenterX(), box.exactCenterY(), tap(box.exactCenterX(), box.exactCenterY()))
    }

    private fun type(node: AccessibilityNodeInfo, text: String): String? {
        if (!node.isEditable) return "that is not a text field"
        if (node.isPassword) return "password fields are for the user to fill in"
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) null
        else "this field does not accept text"
    }

    private fun scroll(c: Command.Scroll): String? {
        if (c.dx == 0 && c.dy == 0) return null
        val screen = screenSize()
        // Fingers drag the page, so moving down the page is a swipe up. Stay clear of the edges, which are system gestures.
        val area = Rect(screen).apply { inset(screen.width() / 12, screen.height() / 10) }
        val halfX = (c.dx / scale / 2).coerceIn(-area.width() / 2f, area.width() / 2f)
        val halfY = (c.dy / scale / 2).coerceIn(-area.height() / 2f, area.height() / 2f)
        val x = (c.x / scale).coerceIn(area.left + abs(halfX), area.right - abs(halfX))
        val y = (c.y / scale).coerceIn(area.top + abs(halfY), area.bottom - abs(halfY))
        return gesture(x + halfX, y + halfY, stroke(x + halfX, y + halfY, x - halfX, y - halfY, 250))
    }

    private fun key(key: Key): String? {
        val done = when (key) {
            Key.BACK -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            Key.HOME -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            Key.RECENTS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            Key.NOTIFICATIONS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            Key.ENTER -> service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?.performAction(AccessibilityAction.ACTION_IME_ENTER.id) ?: false
        }
        return if (done) null else "the ${key.name.lowercase()} key did not work here"
    }

    private fun quick(what: Quick): String? = when (what) {
        Quick.TORCH_ON -> torch(true)
        Quick.TORCH_OFF -> torch(false)
        Quick.VOLUME_UP -> volume(AudioManager.ADJUST_RAISE, times = 2)
        Quick.VOLUME_DOWN -> volume(AudioManager.ADJUST_LOWER, times = 2)
        Quick.MUTE -> volume(AudioManager.ADJUST_MUTE)
        Quick.UNMUTE -> volume(AudioManager.ADJUST_UNMUTE)
        Quick.PLAY -> media(KeyEvent.KEYCODE_MEDIA_PLAY)
        Quick.PAUSE -> media(KeyEvent.KEYCODE_MEDIA_PAUSE)
        Quick.NEXT -> media(KeyEvent.KEYCODE_MEDIA_NEXT)
        Quick.PREVIOUS -> media(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
    }

    /** The light can be switched without the camera permission, because it takes no picture. */
    private fun torch(on: Boolean): String? {
        val cameras = service.getSystemService(CameraManager::class.java)
        return try {
            val light = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
                ?: return "this phone has no flashlight"
            cameras.setTorchMode(light, on)
            null
        } catch (e: CameraAccessException) {
            "the camera is in use, so the flashlight is not available"
        }
    }

    private fun volume(change: Int, times: Int = 1): String? {
        val audio = service.getSystemService(AudioManager::class.java)
        return try {
            repeat(times) { audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, change, AudioManager.FLAG_SHOW_UI) }
            null
        } catch (e: SecurityException) {
            "Do Not Disturb does not allow that"
        }
    }

    /** What a headset button does. It reaches the app that played something last. */
    private fun media(key: Int): String? {
        val audio = service.getSystemService(AudioManager::class.java)
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
        return null
    }

    private fun open(target: String): String? {
        if (Links.looksLikeLink(target)) {
            val uri = Uri.parse(target)
            val action = if (uri.scheme.equals("mailto", true)) Intent.ACTION_SENDTO else Intent.ACTION_VIEW
            if (uri.host?.removePrefix("www.") == "youtube.com") {
                // Straight to the app when it is there: some phones send links to the browser.
                if (start(Intent(action, uri).setPackage("com.google.android.youtube")) == null) return null
            }
            return start(Intent(action, uri))
        }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = service.packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(service.packageManager).toString() to it.activityInfo }
        val name = target.trim()
        val matches = listOf<(String) -> Boolean>(
            { it.equals(name, true) },
            { it.startsWith(name, true) },
            { it.contains(name, true) },
        ).firstNotNullOfOrNull { test -> apps.filter { test(it.first) }.distinctBy { it.second.packageName }.ifEmpty { null } }
            ?: return "no app called \"$name\" is installed"
        if (matches.size > 1) return "several apps match: " + matches.take(5).joinToString { it.first }
        val app = matches.single().second
        return start(launcher.setClassName(app.packageName, app.name))
    }

    private fun start(intent: Intent): String? = try {
        service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        null
    } catch (e: ActivityNotFoundException) {
        "nothing on this phone can open that"
    } catch (e: SecurityException) {
        "Android did not allow opening that"
    }

    private fun tap(x: Float, y: Float, start: Long = 0, duration: Long = 60) =
        GestureDescription.StrokeDescription(Path().apply { moveTo(x, y) }, start, duration)

    private fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, duration: Long) =
        GestureDescription.StrokeDescription(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, 0, duration)

    private fun gesture(x: Float, y: Float, vararg strokes: GestureDescription.StrokeDescription): String? {
        val description = GestureDescription.Builder().apply { strokes.forEach(::addStroke) }.build()
        val finished = CountDownLatch(1)
        var completed = false
        gestures.before(x, y)
        try {
            val sent = service.dispatchGesture(description, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) {
                    completed = true
                    finished.countDown()
                }

                override fun onCancelled(d: GestureDescription?) = finished.countDown()
            }, null)
            if (!sent) return "Android did not accept the touch"
            finished.await(5, TimeUnit.SECONDS)
        } finally {
            gestures.after()
        }
        return if (completed) null else "the touch was interrupted"
    }

    private fun checkUnlocked() {
        if (service.getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
            throw DeviceException("The phone is locked, so I stopped.")
        }
    }

    private fun screenSize(): Rect {
        val display = service.getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        @Suppress("DEPRECATION") // Still the way to get the size of the whole screen outside an activity.
        val metrics = DisplayMetrics().also(display::getRealMetrics)
        return Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    }

    private fun scaled(e: Element) = e.copy(
        left = (e.left * scale).toInt(), top = (e.top * scale).toInt(),
        right = (e.right * scale).toInt(), bottom = (e.bottom * scale).toInt(),
    )

    /**
     * Waits until the screen has reacted to the last action and then holds still, so the model never sees the old
     * screen or the middle of an animation. Quick when the phone is quick, instead of a fixed wait.
     */
    private fun settle(screen: Rect): ScreenTree {
        val old = before
        before = null
        val start = SystemClock.uptimeMillis()
        gestures.forgetScreen()
        val known = tree
        if (old == null && known != null) {
            // Nothing was done since the last look, so two looks that agree are enough.
            Thread.sleep((treeAt + LOOK_EVERY_MS - start).coerceIn(0, LOOK_EVERY_MS))
        }
        var last = reader.read(screen)
        if (old == null && known != null && last.elements.isNotEmpty() && last.sameAs(known)) return last
        var forgot = start
        var stillSince = SystemClock.uptimeMillis()
        while (true) {
            Thread.sleep(LOOK_EVERY_MS)
            // Nothing happened, or so it seems.
            if (old != null && last.sameAs(old) && SystemClock.uptimeMillis() - forgot > FORGET_MS) {
                gestures.forgetScreen()
                forgot = SystemClock.uptimeMillis()
            }
            val next = reader.read(screen)
            val now = SystemClock.uptimeMillis()
            if (!next.sameAs(last)) stillSince = now
            last = next
            val enough = when {
                old == null -> STILL_MS
                next.sameAs(old) -> NO_REACTION_MS
                next.packageName != old.packageName -> NEW_APP_MS
                else -> STILL_MS
            }
            // Between two apps there is briefly nothing at all. That is not a settled screen.
            if (next.elements.isNotEmpty() && now - stillSince >= enough) return next
            if (now - start > GIVE_UP_MS) return next
        }
    }

    /** Null when Android will not allow one, for example in a banking app that blocks screenshots. */
    private fun screenshot(): Bitmap? {
        repeat(3) { attempt ->
            val done = CountDownLatch(1)
            var bitmap: Bitmap? = null
            var error = 0
            service.takeScreenshot(Display.DEFAULT_DISPLAY, Executor(Runnable::run), object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    result.hardwareBuffer.use { buffer ->
                        bitmap = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    }
                    done.countDown()
                }

                override fun onFailure(code: Int) {
                    error = code
                    done.countDown()
                }
            })
            if (!done.await(5, TimeUnit.SECONDS)) return null
            bitmap?.let { return it }
            if (error != AccessibilityService.ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) return null
            Thread.sleep(400L * (attempt + 1))
        }
        return null
    }

    private fun encode(full: Bitmap, width: Int, height: Int, tree: ScreenTree): String {
        val small = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(small)
        canvas.drawBitmap(full, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
        val black = Paint().apply { color = Color.BLACK }
        tree.elements.filter { it.password }.map(::scaled).forEach {
            canvas.drawRect(Rect(it.left, it.top, it.right, it.bottom), black)
        }
        full.recycle()
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 70, out)
        small.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    private companion object {
        const val MAX_SIDE = 1024
        const val LOOK_EVERY_MS = 40L
        const val FORGET_MS = 150L
        const val STILL_MS = 120L
        const val NEW_APP_MS = 250L
        const val NO_REACTION_MS = 500L
        const val GIVE_UP_MS = 2500L
        const val CHANGED = "the screen changed before I could act; look again"
    }
}
