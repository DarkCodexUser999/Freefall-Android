package freefall.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import freefall.core.MakerHelp
import freefall.core.ModelConfig
import freefall.core.Vendor

/** Setup: turn on control, pick a model, choose how Freefall behaves. */
@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private lateinit var settings: Settings
    private lateinit var access: TextView
    private lateinit var microphone: TextView
    private lateinit var speed: TextView
    private lateinit var vendors: Spinner
    private lateinit var address: EditText
    private lateinit var model: EditText
    private lateinit var key: EditText
    private lateinit var consent: CheckBox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)

        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(40))
        }
        fun <T : View> add(view: T, top: Int = 8): T {
            page.addView(view, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(top) })
            return view
        }

        add(text("Freefall", 28f))
        add(text("Tell your phone what to do, by voice or text.", 16f))

        add(text("1. Let Freefall use the phone", 19f), 28)
        access = add(text("", 15f))
        add(button("Open accessibility settings") { startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) })
        add(text("If Android says the setting is restricted, open this app's info page, tap the menu, and choose \"Allow restricted settings\".", 13f))
        microphone = add(text("", 15f), 16)
        add(button("Allow the microphone") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) })

        add(text("2. Choose a model", 19f), 28)
        vendors = add(Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, Vendor.entries.map { it.title })
            setSelection(settings.vendor.ordinal)
        })
        address = add(field("Server address, like http://192.168.1.20:11434/v1", InputType.TYPE_TEXT_VARIATION_URI))
        model = add(field("Model", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS))
        key = add(field("API key", InputType.TYPE_TEXT_VARIATION_PASSWORD))
        consent = add(CheckBox(this))
        add(button("Save model") { save() })
        vendors.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) = fill(Vendor.entries[position])
            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        add(text("3. How it behaves", 19f), 28)
        add(toggle("Dry run: show the steps but do nothing", settings.dryRun) { settings.dryRun = it })
        add(toggle("Second check: ask the model about each tap first (slower, safer)", settings.secondCheck) { settings.secondCheck = it })
        add(toggle("Read every reply aloud (replies to Talk always are)", settings.speak) { settings.speak = it })
        add(toggle("Show the floating button", settings.showButton) {
            settings.showButton = it
            FreefallService.instance?.refreshButton()
        })

        add(text("4. Keep it running on this phone", 19f), 28)
        MakerHelp.steps(Build.MANUFACTURER).forEachIndexed { i, step -> add(text("${i + 1}. $step", 15f)) }
        add(button("Open Freefall's app info") {
            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        })

        add(text("5. Try it", 19f), 28)
        add(text("Tap the floating button, or add the Freefall tile to your Quick Settings. Go does the task. Explain shows you how, without touching anything.", 15f))
        add(text("Try \"scroll down\" or \"open Settings\" first: short commands like these need no model.", 15f))
        speed = add(text("", 13f))

        setContentView(ScrollView(this).apply {
            addView(page)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.CONSUMED
            }
        })
    }

    /** The service connects a moment after the user turns it on, often while this page is already in front. */
    private val refresh = object : Runnable {
        override fun run() {
            showAccess()
            access.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh.run()
    }

    override fun onPause() {
        super.onPause()
        access.removeCallbacks(refresh)
    }

    private fun showAccess() {
        speed.text = settings.lastTiming.let { if (it.isEmpty()) "" else "Last task: $it." }
        access.text = if (FreefallService.instance != null) "✓ Control is on." else "Turn on Freefall in the list of installed apps."
        val allowed = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        microphone.text = if (allowed) "✓ The microphone is allowed." else "The microphone is only needed for talking."
    }

    private fun fill(vendor: Vendor) {
        address.visibility = if (vendor == Vendor.CUSTOM) View.VISIBLE else View.GONE
        address.setText(settings.baseUrl(vendor))
        model.setText(settings.model(vendor))
        key.setText("")
        key.hint = when {
            settings.hasKey(vendor) -> "API key (saved; type to replace it)"
            vendor.needsKey -> "API key"
            else -> "API key (optional)"
        }
        consent.text = "While a task runs, send pictures of my screen, the text on it and my request to " +
            (if (vendor == Vendor.CUSTOM) "this server" else vendor.title) + ". This can include private things that are on screen."
        consent.isChecked = settings.consented(vendor)
    }

    private fun save() {
        val vendor = Vendor.entries[vendors.selectedItemPosition]
        val typed = key.text.toString()
        val url = if (vendor == Vendor.CUSTOM) address.text.toString().trim() else vendor.baseUrl
        val haveKey = if (typed.isNotBlank() || settings.hasKey(vendor)) "set" else ""
        val problem = ModelConfig(vendor, model.text.toString(), haveKey, url).problem()
            ?: if (consent.isChecked) null else "Tick the box to agree before Freefall can use this model."
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            return
        }
        settings.save(vendor, model.text.toString(), url, consent.isChecked)
        if (typed.isNotBlank()) settings.setKey(vendor, typed)
        fill(vendor)
        Toast.makeText(this, "Saved.", Toast.LENGTH_SHORT).show()
    }

    private fun text(value: String, size: Float) = TextView(this).apply { text = value; textSize = size }

    private fun button(value: String, onClick: () -> Unit) = Button(this).apply {
        text = value
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun field(label: String, variation: Int) = EditText(this).apply {
        hint = label
        inputType = InputType.TYPE_CLASS_TEXT or variation
    }

    private fun toggle(label: String, on: Boolean, change: (Boolean) -> Unit) = CheckBox(this).apply {
        text = label
        isChecked = on
        setOnCheckedChangeListener { _, checked -> change(checked) }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
