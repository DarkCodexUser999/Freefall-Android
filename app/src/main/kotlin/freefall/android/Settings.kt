package freefall.android

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import freefall.core.ModelConfig
import freefall.core.Vendor
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** What the user chose. API keys are encrypted with a key that never leaves the Android Keystore. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var vendor: Vendor
        get() = Vendor.entries.firstOrNull { it.name == prefs.getString("vendor", null) } ?: Vendor.OPENAI
        set(value) = prefs.edit().putString("vendor", value.name).apply()

    var dryRun: Boolean
        get() = prefs.getBoolean("dry_run", false)
        set(value) = prefs.edit().putBoolean("dry_run", value).apply()

    /** Also when the request was typed. Replies to a spoken request are always read aloud. */
    var speak: Boolean
        get() = prefs.getBoolean("speak", false)
        set(value) = prefs.edit().putBoolean("speak", value).apply()

    /** Where the time of the last task went, for the setup screen. No content. */
    var lastTiming: String
        get() = prefs.getString("last_timing", "").orEmpty()
        set(value) = prefs.edit().putString("last_timing", value).apply()

    var showButton: Boolean
        get() = prefs.getBoolean("show_button", true)
        set(value) = prefs.edit().putBoolean("show_button", value).apply()

    /** Ask the model about each tap the rules allow. Slower, and catches risky buttons with harmless names. */
    var secondCheck: Boolean
        get() = prefs.getBoolean("second_check", false)
        set(value) = prefs.edit().putBoolean("second_check", value).apply()

    /** Where the user dragged the floating button, in pixels from the right and top edges. */
    var buttonPosition: Pair<Int, Int>?
        get() = if (prefs.contains("button_x")) prefs.getInt("button_x", 0) to prefs.getInt("button_y", 0) else null
        set(value) {
            if (value != null) prefs.edit().putInt("button_x", value.first).putInt("button_y", value.second).apply()
        }

    fun model(vendor: Vendor): String = prefs.getString("model_$vendor", null) ?: vendor.defaultModel

    fun baseUrl(vendor: Vendor): String =
        if (vendor == Vendor.CUSTOM) prefs.getString("base_url", "").orEmpty() else vendor.baseUrl

    /** The user agreed that screenshots go to this destination. A new server address asks again. */
    fun consented(vendor: Vendor) = prefs.getString("consent_$vendor", null) == baseUrl(vendor)

    fun save(vendor: Vendor, model: String, baseUrl: String, consent: Boolean) {
        prefs.edit()
            .putString("vendor", vendor.name)
            .putString("model_$vendor", model.trim())
            .apply { if (vendor == Vendor.CUSTOM) putString("base_url", baseUrl.trim()) }
            .apply {
                val destination = if (vendor == Vendor.CUSTOM) baseUrl.trim() else vendor.baseUrl
                if (consent) putString("consent_$vendor", destination) else remove("consent_$vendor")
            }
            .apply()
    }

    fun config() = vendor.let { ModelConfig(it, model(it), key(it), baseUrl(it)) }

    fun hasKey(vendor: Vendor) = prefs.contains("key_$vendor")

    fun setKey(vendor: Vendor, value: String) {
        if (value.isBlank()) {
            prefs.edit().remove("key_$vendor").apply()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, secret()) }
        val sealed = cipher.iv + cipher.doFinal(value.trim().toByteArray())
        prefs.edit().putString("key_$vendor", Base64.encodeToString(sealed, Base64.NO_WRAP)).apply()
    }

    /** Deletes the key, and nothing goes to this company until the user agrees again. */
    fun forget(vendor: Vendor) = prefs.edit().remove("key_$vendor").remove("consent_$vendor").apply()

    fun withdraw(vendor: Vendor) = prefs.edit().remove("consent_$vendor").apply()

    private fun key(vendor: Vendor): String {
        val sealed = prefs.getString("key_$vendor", null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return ""
        return try {
            val cipher = Cipher.getInstance(TRANSFORM)
            cipher.init(Cipher.DECRYPT_MODE, secret(), GCMParameterSpec(128, sealed, 0, IV_BYTES))
            String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES))
        } catch (e: GeneralSecurityException) {
            "" // The Keystore entry is gone (for example after a restore): the user enters the key again.
        }
    }

    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val ALIAS = "api-keys"
        const val TRANSFORM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
