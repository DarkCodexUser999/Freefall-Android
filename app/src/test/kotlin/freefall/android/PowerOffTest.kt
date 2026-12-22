package freefall.android

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowWindowManagerImpl
import org.robolectric.util.ReflectionHelpers

/** After a power-off Freefall gets nothing from Android and shows nothing, until it is opened again. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class PowerOffTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    /** Android calls this once the user has turned the service on, and again after every restart. */
    private fun connect() = Robolectric.setupService(FreefallService::class.java).also {
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(it)
    }

    /** What the service last asked Android for. Reading it back the usual way needs a real connection. */
    private fun events(service: FreefallService) =
        ReflectionHelpers.getField<AccessibilityServiceInfo>(service, "mInfo").eventTypes

    private fun windows() = (shadowOf(context.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views.size

    @Test fun offUntilOpenedAlsoAfterARestart() {
        val first = connect()
        assertTrue(events(first) and AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED != 0)
        assertTrue(windows() > 0)

        first.powerOff()
        assertEquals(0, events(first))
        assertEquals(0, windows())
        first.onUnbind(null)

        val second = connect()
        assertEquals(0, events(second))
        assertEquals(0, windows())

        second.powerOn()
        assertTrue(events(second) and AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED != 0)
        assertTrue(windows() > 0)
        second.onUnbind(null)
    }
}
