package freefall.android

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.TextView
import freefall.core.Vendor
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class MainActivityTest {
    private fun texts(v: View): List<String> =
        if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else listOfNotNull((v as? TextView)?.text?.toString())

    private fun find(v: View, test: (View) -> Boolean): View? =
        if (test(v)) v else (v as? ViewGroup)?.let { g -> (0 until g.childCount).firstNotNullOfOrNull { find(g.getChildAt(it), test) } }

    private fun open() = Robolectric.buildActivity(MainActivity::class.java).setup().get().findViewById<View>(android.R.id.content)

    @Test fun showsHelpForThisPhone() {
        ShadowBuild.setManufacturer("OnePlus")
        val page = texts(open())
        assertTrue(page.any { "Allow background activity" in it })
        assertTrue(page.any { "send pictures of my screen" in it && "OpenAI" in it })
        assertTrue("3 things left to do" in page)
    }

    @Test fun switchesAreKept() {
        val settings = Settings(RuntimeEnvironment.getApplication())
        find(open()) { it.contentDescription?.startsWith("Dry run") == true }!!.performClick()
        assertTrue(settings.dryRun)
    }

    private fun tap(page: View, label: String) = find(page) { it is TextView && it.text.toString() == label }!!.performClick()

    /** The simulated phone has no Keystore, so a made-up entry stands in for an encrypted key. */
    private fun withKey(): Settings {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("settings", 0).edit().putString("key_${Vendor.OPENAI}", "AAAA").commit()
        return Settings(context).apply { save(Vendor.OPENAI, "a-model", "", consent = true) }
    }

    @Test fun aKeyCanBeDeleted() {
        val settings = withKey()
        tap(open(), "Delete key")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(settings.hasKey(Vendor.OPENAI))
        tap(open(), "Delete key")
        ShadowAlertDialog.getLatestAlertDialog().getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(settings.hasKey(Vendor.OPENAI))
        assertFalse(settings.consented(Vendor.OPENAI))
    }

    @Test fun consentCanBeTakenBack() {
        val settings = withKey()
        val page = open()
        (find(page) { it is CheckBox } as CheckBox).isChecked = false
        tap(page, "Save")
        assertFalse(settings.consented(Vendor.OPENAI))
        assertTrue(settings.hasKey(Vendor.OPENAI))
    }
}
