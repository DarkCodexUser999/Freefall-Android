package freefall.android

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.view.WindowManager
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

/** The power button gives the permission back and leaves nothing behind. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class PowerOffTest {
    private val context: Context = RuntimeEnvironment.getApplication()

    private fun windows() = (shadowOf(context.getSystemService(WindowManager::class.java)) as ShadowWindowManagerImpl).views.size

    @Test fun givesThePermissionBack() {
        val given = mutableListOf<String>()
        val service = Robolectric.setupService(FreefallService::class.java)
        // Android's side of the connection. disableSelf() only talks to that, so the test listens there.
        val connection = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Class.forName("android.accessibilityservice.IAccessibilityServiceConnection"))) { _, method, _ ->
            given += method.name
            when (method.returnType) {
                Boolean::class.java -> false
                Int::class.java -> 0
                else -> null
            }
        }
        val id = 7
        ReflectionHelpers.setField(service, "mConnectionId", id)
        val client = Class.forName("android.view.accessibility.AccessibilityInteractionClient")
        client.declaredMethods.first { it.name == "addConnection" }.apply { isAccessible = true }
            .let { if (it.parameterCount == 2) it.invoke(null, id, connection) else it.invoke(null, id, connection, true) }
        AccessibilityService::class.java.getDeclaredMethod("onServiceConnected").apply { isAccessible = true }.invoke(service)
        assertTrue(windows() > 0)

        service.powerOff()
        assertTrue(given.toString(), "disableSelf" in given)
        service.onUnbind(null)
        assertEquals(0, windows())
        assertNull(FreefallService.instance)
    }
}
