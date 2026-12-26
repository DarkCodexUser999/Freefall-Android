package freefall.android

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
import android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import freefall.android.Look.look
import freefall.android.Look.symbol
import freefall.core.MakerHelp
import freefall.core.ModelConfig
import freefall.core.Vendor

/** Setup: turn on control, pick a model, choose how Freefall behaves. */
@SuppressLint("SetTextI18n")
class MainActivity : Activity() {
    private lateinit var settings: Settings
    private lateinit var status: TextView
    private lateinit var control: Row
    private lateinit var restricted: TextView
    private lateinit var microphone: Row
    private lateinit var modelRow: Row
    private lateinit var form: View
    private lateinit var company: TextView
    private lateinit var address: EditText
    private lateinit var model: EditText
    private lateinit var key: EditText
    private lateinit var consent: CheckBox
    private lateinit var delete: View
    private lateinit var running: Row
    private lateinit var runningHelp: View
    private lateinit var speed: TextView
    private var chosen = Vendor.OPENAI

    private val dark by lazy { resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES }
    private val ink by lazy { if (dark) Look.WHITE else Look.INK }
    private val faint by lazy { if (dark) Look.SOFT else 0xFF4B4F57.toInt() }

    /** A line of the list: a symbol, a name, and a tick once it is done. */
    private class Row(val view: LinearLayout, val name: TextView, val tick: View, val arrow: ImageView)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        settings = Settings(this)
        chosen = settings.vendor

        val page = column(11).apply {
            setPadding(dp(18), dp(16), dp(18), dp(24))
            addView(header(), MATCH_PARENT, WRAP_CONTENT)
        }
        control = row(R.drawable.ic_control, "Phone control") {
            // Android has no link straight to one service, but most phones scroll to it and light it up when told its name.
            val service = ComponentName(this, FreefallService::class.java).flattenToString()
            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(HIGHLIGHT, service)
                .putExtra(":settings:show_fragment_args", Bundle().apply { putString(HIGHLIGHT, service) }))
        }
        restricted = text("Choose Freefall in the list of installed apps. If Android says the setting is restricted, open App info below, tap the menu, and choose \"Allow restricted settings\".", 14f, 500, faint)
            .apply { setPadding(dp(20), 0, dp(20), dp(4)) }
        microphone = row(R.drawable.ic_mic, "Microphone") { requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1) }
        speed = text("", 13f, 500, faint).apply { setPadding(dp(20), 0, dp(20), 0) }
        listOf(control.view, restricted, microphone.view, modelCard(), switches(), keepRunning(),
            text("Try \"scroll down\" or \"open Settings\" first: short commands like these need no model.", 14f, 500, faint).apply { setPadding(dp(20), 0, dp(20), 0) },
            speed).forEach { page.addView(it, MATCH_PARENT, WRAP_CONTENT) }

        setContentView(ScrollView(this).apply {
            setBackgroundColor(if (dark) 0xFF000000.toInt() else 0xFFF1F2F4.toInt())
            isFillViewport = true
            addView(page)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                WindowInsets.CONSUMED
            }
        })
        @Suppress("DEPRECATION") // Newer versions always draw behind the bars; older ones need to be told.
        window.setDecorFitsSystemWindows(false)
        val light = APPEARANCE_LIGHT_STATUS_BARS or APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (dark) 0 else light, light)
        fill(chosen)
        openModel(settings.config().problem() != null || !settings.consented(chosen))
    }

    private fun header() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(2), 0, 0, dp(8))
        addView(Eyes(context).apply {
            setBackgroundResource(R.drawable.bar)
            (background.mutate() as GradientDrawable).cornerRadius = dp(32).toFloat()
        }, dp(64), dp(64))
        status = text("", 16f, 600, faint)
        addView(column(0).apply {
            setPadding(dp(14), 0, 0, 0)
            addView(text("Freefall", 34f, 800, ink))
            addView(status)
        })
    }

    private fun modelCard(): View {
        modelRow = row(R.drawable.ic_model, "AI model") { openModel(form.visibility != View.VISIBLE) }
        modelRow.view.background = null
        modelRow.arrow.visibility = View.VISIBLE
        company = text("", 16f, 700).apply {
            gravity = Gravity.CENTER_VERTICAL
            background = well()
            setPadding(dp(16), 0, dp(14), 0)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand, 0)
            compoundDrawableTintList = ColorStateList.valueOf(Look.WHITE)
            setOnClickListener { chooseCompany() }
        }
        address = field("Server, like http://192.168.1.20:11434/v1", InputType.TYPE_TEXT_VARIATION_URI)
        model = field("Model", InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        key = field("Key", InputType.TYPE_TEXT_VARIATION_PASSWORD)
        consent = CheckBox(this).apply {
            look(15f, 500)
            buttonTintList = ColorStateList.valueOf(Look.WHITE)
            setPadding(dp(8), dp(4), 0, dp(4))
        }
        form = column(9).apply {
            setPadding(dp(14), 0, dp(14), dp(14))
            listOf(company, address, model, key).forEach { addView(it, MATCH_PARENT, dp(48)) }
            addView(consent, MATCH_PARENT, WRAP_CONTENT)
            addView(button("Save") { save() }, MATCH_PARENT, dp(48))
            delete = text("Delete key", 16f, 700, Look.CORAL).apply {
                gravity = Gravity.CENTER
                setOnClickListener { askToDelete() }
            }
            addView(delete, MATCH_PARENT, dp(44))
        }
        return column(0).apply {
            background = card()
            addView(modelRow.view, MATCH_PARENT, WRAP_CONTENT)
            addView(form, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun openModel(open: Boolean) {
        form.visibility = if (open) View.VISIBLE else View.GONE
        modelRow.arrow.setImageResource(if (open) R.drawable.ic_collapse else R.drawable.ic_expand)
        modelRow.view.stateDescription = if (open) "Expanded" else "Collapsed"
        showStatus()
    }

    private fun chooseCompany() = PopupMenu(this, company).run {
        Vendor.entries.forEach { menu.add(0, it.ordinal, it.ordinal, it.title) }
        setOnMenuItemClickListener {
            fill(Vendor.entries[it.itemId])
            true
        }
        show()
    }

    private fun switches() = LinearLayout(this).apply {
        background = card()
        setPadding(dp(8), dp(14), dp(8), dp(12))
        fun add(symbol: Int, name: String, meaning: String, on: Boolean, change: (Boolean) -> Unit) =
            addView(option(symbol, name, meaning, on, change), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        add(R.drawable.ic_speak, "Talk back", "Read every reply aloud. Replies to Talk always are.", settings.speak) { settings.speak = it }
        add(R.drawable.ic_floating, "On top", "Show the floating button", settings.showButton) {
            settings.showButton = it
            FreefallService.instance?.refreshButton()
        }
        add(R.drawable.ic_second_check, "Check twice", "Ask the model about each tap first: slower and safer", settings.secondCheck) { settings.secondCheck = it }
        add(R.drawable.ic_dry_run, "Dry run", "Show the steps but do nothing", settings.dryRun) { settings.dryRun = it }
    }

    private fun option(symbol: Int, name: String, meaning: String, start: Boolean, change: (Boolean) -> Unit): View {
        var on = start
        val circle = ImageView(this)
        fun draw() {
            circle.symbol(symbol, if (on) Look.INK else Look.WHITE)
            circle.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                if (on) setColor(Look.WHITE) else setStroke(dp(2), 0xFF8A8E97.toInt())
            }
        }
        circle.setPadding(dp(13.5f), dp(13.5f), dp(13.5f), dp(13.5f))
        draw()
        return column(6).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            contentDescription = "$name. $meaning"
            tooltipText = meaning
            accessibilityDelegate = object : View.AccessibilityDelegate() {
                override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                    super.onInitializeAccessibilityNodeInfo(host, info)
                    info.className = Switch::class.java.name
                    info.isCheckable = true
                    @Suppress("DEPRECATION") // The replacement only exists from Android 16.
                    info.isChecked = on
                }
            }
            addView(circle, dp(52), dp(52))
            addView(text(name, 14f, 700).apply { gravity = Gravity.CENTER })
            setOnClickListener {
                on = !on
                change(on)
                draw()
                Toast.makeText(context, "$meaning: ${if (on) "on" else "off"}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun keepRunning(): View {
        running = row(R.drawable.ic_battery, "Always running") { openAppInfo() }
        val symbols = listOf(R.drawable.ic_battery, R.drawable.ic_auto_launch, R.drawable.ic_lock)
        runningHelp = column(12).apply {
            background = card()
            setPadding(dp(20), dp(16), dp(14), dp(14))
            addView(text("Keep me running", 18f, 800))
            MakerHelp.steps(Build.MANUFACTURER).forEachIndexed { i, step ->
                addView(LinearLayout(context).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    addView(ImageView(context).apply { symbol(symbols[i % symbols.size], Look.WHITE) }, dp(22), dp(22))
                    addView(text(step, 15f, 600).apply { setPadding(dp(14), 0, 0, 0) })
                })
            }
            addView(button("App info") { openAppInfo() }, MATCH_PARENT, dp(48))
        }
        return column(0).apply {
            addView(running.view, MATCH_PARENT, WRAP_CONTENT)
            addView(runningHelp, MATCH_PARENT, WRAP_CONTENT)
        }
    }

    private fun openAppInfo() =
        startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))

    /** The service connects a moment after the user turns it on, often while this page is already in front. */
    private val refresh = object : Runnable {
        override fun run() {
            showStatus()
            status.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh.run()
    }

    override fun onPause() {
        super.onPause()
        status.removeCallbacks(refresh)
    }

    private fun showStatus() {
        val controls = FreefallService.instance != null
        val hears = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val thinks = settings.config().problem() == null && settings.consented(settings.vendor)
        val stays = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        control.done(controls)
        restricted.visibility = if (controls) View.GONE else View.VISIBLE
        microphone.done(hears)
        modelRow.done(thinks)
        modelRow.name.text = if (thinks && form.visibility != View.VISIBLE) settings.vendor.title else "AI model"
        running.done(true)
        running.view.visibility = if (stays) View.VISIBLE else View.GONE
        runningHelp.visibility = if (stays) View.GONE else View.VISIBLE
        val left = listOf(controls, hears, thinks).count { !it }
        status.text = when (left) {
            0 -> "Ready"
            1 -> "One thing left to do"
            else -> "$left things left to do"
        }
        speed.text = settings.lastTiming.let { if (it.isEmpty()) "" else "Last task: $it." }
    }

    private fun Row.done(yes: Boolean) {
        tick.visibility = if (yes) View.VISIBLE else View.INVISIBLE
        if (view !== modelRow.view) view.stateDescription = if (yes) "Done" else "To do"
    }

    private fun fill(vendor: Vendor) {
        chosen = vendor
        company.text = vendor.title
        company.contentDescription = "Company: ${vendor.title}"
        address.visibility = if (vendor == Vendor.CUSTOM) View.VISIBLE else View.GONE
        address.setText(settings.baseUrl(vendor))
        model.setText(settings.model(vendor))
        key.setText("")
        key.hint = when {
            settings.hasKey(vendor) -> "Key saved. Type to replace it"
            vendor.needsKey -> "API key"
            else -> "API key, if it needs one"
        }
        delete.visibility = if (settings.hasKey(vendor)) View.VISIBLE else View.GONE
        consent.text = "While a task runs, send pictures of my screen, the text on it and my request to " +
            (if (vendor == Vendor.CUSTOM) "this server" else vendor.title) + ". This can include private things."
        consent.isChecked = settings.consented(vendor)
    }

    private fun askToDelete() {
        AlertDialog.Builder(this)
            .setTitle("Delete the ${chosen.title} key?")
            .setMessage("Freefall forgets it and sends nothing more to ${if (chosen == Vendor.CUSTOM) "this server" else chosen.title}. The key itself keeps working until you delete it on their site too.")
            .setNegativeButton("Keep", null)
            .setPositiveButton("Delete") { _, _ ->
                settings.forget(chosen)
                withdrawn("Key deleted.")
            }
            .show()
    }

    /** A task that is still running must not go on sending. */
    private fun withdrawn(message: String) {
        FreefallService.instance?.stop()
        fill(chosen)
        showStatus()
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
    }

    private fun save() {
        if (!consent.isChecked && settings.consented(chosen)) {
            settings.withdraw(chosen)
            withdrawn("Freefall sends nothing more to ${if (chosen == Vendor.CUSTOM) "this server" else chosen.title} until you agree again.")
            return
        }
        val typed = key.text.toString()
        val url = if (chosen == Vendor.CUSTOM) address.text.toString().trim() else chosen.baseUrl
        val haveKey = if (typed.isNotBlank() || settings.hasKey(chosen)) "set" else ""
        val problem = ModelConfig(chosen, model.text.toString(), haveKey, url).problem()
            ?: if (consent.isChecked) null else "Tick the box to agree before Freefall can use this model."
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            return
        }
        settings.save(chosen, model.text.toString(), url, consent.isChecked)
        if (typed.isNotBlank()) settings.setKey(chosen, typed)
        fill(chosen)
        openModel(false)
        Toast.makeText(this, "Saved.", Toast.LENGTH_SHORT).show()
    }

    private fun row(symbol: Int, label: String, onClick: () -> Unit): Row {
        val name = text(label, 17f, 700)
        val arrow = ImageView(this).apply { symbol(R.drawable.ic_expand, Look.SOFT); visibility = View.GONE }
        val tick = ImageView(this).apply {
            symbol(R.drawable.ic_check, Look.INK)
            setBackgroundResource(R.drawable.main_white)
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        val view = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(54)
            background = card()
            setPadding(dp(20), dp(6), dp(13), dp(6))
            addView(ImageView(context).apply { symbol(symbol, Look.WHITE) }, dp(24), dp(24))
            addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
            addView(arrow, dp(22), dp(22))
            addView(tick, LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginStart = dp(10) })
            setOnClickListener { onClick() }
        }
        return Row(view, name, tick, arrow)
    }

    private fun column(gap: Int) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        dividerDrawable = GradientDrawable().apply { setSize(0, dp(gap)) }
        showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE
    }

    private fun card() = if (dark) {
        GradientDrawable().apply {
            setColor(0xFF1D1E22.toInt())
            setStroke(dp(1.5f), 0x42FFFFFF)
            cornerRadius = dp(27).toFloat()
        }
    } else {
        (getDrawable(R.drawable.bar)!!.mutate() as GradientDrawable).apply {
            setStroke(0, 0)
            cornerRadius = dp(27).toFloat()
        }
    }

    private fun well() = GradientDrawable().apply {
        setColor(if (dark) 0xFF34363C.toInt() else 0xFF2B2D32.toInt())
        cornerRadius = dp(24).toFloat()
    }

    private fun text(value: String, size: Float, weight: Int, color: Int = Look.WHITE) = TextView(this).apply {
        text = value
        look(size, weight, color)
    }

    private fun button(value: String, onClick: () -> Unit) = text(value, 17f, 800, Look.INK).apply {
        gravity = Gravity.CENTER
        background = GradientDrawable().apply { setColor(Look.WHITE); cornerRadius = dp(24).toFloat() }
        setOnClickListener { onClick() }
    }

    private fun field(label: String, variation: Int) = EditText(this).apply {
        hint = label
        inputType = InputType.TYPE_CLASS_TEXT or variation
        look(16f, 700)
        setHintTextColor(Look.SOFT)
        background = well()
        setPadding(dp(16), 0, dp(16), 0)
    }

    private fun dp(value: Number) = Look.dp(this, value)

    private companion object {
        const val HIGHLIGHT = ":settings:fragment_args_key"
    }
}
