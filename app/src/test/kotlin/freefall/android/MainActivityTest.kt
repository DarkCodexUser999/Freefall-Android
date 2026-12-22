package freefall.android

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowBuild

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
class MainActivityTest {
    private fun texts(v: View): List<String> =
        if (v is ViewGroup) (0 until v.childCount).flatMap { texts(v.getChildAt(it)) } else listOfNotNull((v as? TextView)?.text?.toString())

    @Test fun showsHelpForThisPhone() {
        ShadowBuild.setManufacturer("OnePlus")
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val page = texts(activity.findViewById(android.R.id.content))
        assertTrue(page.any { "Allow background activity" in it })
        assertTrue(page.any { "send pictures of my screen" in it && "OpenAI" in it })
    }
}
