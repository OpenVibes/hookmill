package com.openvibes.hookmill

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the user-typed server address (never baked in), Android Keystore-encrypted session token,
 * account metadata, order status tracker for background notifications, and notification/Live preferences.
 */
class Store(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("hookmill", Context.MODE_PRIVATE)

    var server: String
        get() = prefs.getString("server", "") ?: ""
        set(v) = prefs.edit().putString("server", v).apply()

    /** Last decrypted token keyed by its stored ciphertext: a Keystore decrypt per image or screen would be slow. */
    @Volatile private var tokenCache: Pair<String, String?>? = null

    var token: String?
        get() {
            val raw = prefs.getString("token", null) ?: return null
            tokenCache?.let { if (it.first == raw) return it.second }
            return decrypt(raw).also { tokenCache = raw to it }
        }
        set(v) = prefs.edit().apply { if (v == null) remove("token") else putString("token", encrypt(v)) }.apply()

    var email: String
        get() = prefs.getString("email", "") ?: ""
        set(v) = prefs.edit().putString("email", v).apply()

    var name: String
        get() = prefs.getString("name", "") ?: ""
        set(v) = prefs.edit().putString("name", v).apply()

    var role: String
        get() = prefs.getString("role", "") ?: ""
        set(v) = prefs.edit().putString("role", v).apply()

    val signedIn: Boolean
        get() = server.isNotEmpty() && token != null

    fun api(): Api? {
        val t = token ?: return null
        if (server.isEmpty()) return null
        return Api(server, t)
    }

    // ---------------------------------------------------------------- order status tracker

    fun <T> tracker(block: (OrderStatusTracker) -> T): T = synchronized(LOCK) {
        val t = OrderStatusTracker.fromJson(prefs.getString("order_tracker", null))
        val out = block(t)
        prefs.edit().putString("order_tracker", t.toJson()).commit()
        out
    }

    fun resetTracker() = synchronized(LOCK) {
        prefs.edit().remove("order_tracker").commit()
    }

    // ---------------------------------------------------------------- app settings

    var live: Boolean
        get() = prefs.getBoolean("live", false)
        set(v) = prefs.edit().putBoolean("live", v).apply()

    var notifyOrders: Boolean
        get() = prefs.getBoolean("notify.orders", true)
        set(v) = prefs.edit().putBoolean("notify.orders", v).apply()

    var notifyIdeas: Boolean
        get() = prefs.getBoolean("notify.ideas", true)
        set(v) = prefs.edit().putBoolean("notify.ideas", v).apply()

    fun notifyPrefs(): NotifyPrefs = NotifyPrefs(onOrders = notifyOrders, onIdeas = notifyIdeas)

    var askedNotifications: Boolean
        get() = prefs.getBoolean("asked.notifications", false)
        set(v) = prefs.edit().putBoolean("asked.notifications", v).apply()

    fun signOut() {
        prefs.edit()
            .remove("token")
            .remove("order_tracker")
            .remove("live")
            .remove("name")
            .remove("role")
            .apply()
    }

    // ---------------------------------------------------------------- Android Keystore

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, secretKey())
        return Base64.encodeToString(c.iv + c.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String? = try {
        val raw = Base64.decode(stored, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, raw, 0, 12))
        String(c.doFinal(raw, 12, raw.size - 12))
    } catch (_: Exception) {
        null
    }

    companion object {
        private const val ALIAS = "hookmill-token"
        private val LOCK = Any()
        /** Order currently open on screen while app is foregrounded: skip redundant notification. */
        @Volatile var openOrderId: Long = 0L
        /** True while the user is actively viewing Today in the foreground. */
        @Volatile var viewingTodayInForeground: Boolean = false
    }
}
