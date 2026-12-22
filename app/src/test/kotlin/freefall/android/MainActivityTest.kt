package freefall.android

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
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

    @Test fun openingTheAppEndsAPowerOff() {
        val settings = Settings(RuntimeEnvironment.getApplication())
        settings.off = true
        open()
        assertFalse(settings.off)
    }
}
