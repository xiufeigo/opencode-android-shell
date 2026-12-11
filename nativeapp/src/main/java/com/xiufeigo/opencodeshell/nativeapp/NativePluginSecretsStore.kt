package com.xiufeigo.opencodeshell.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted Android Keystore-backed key/value store for JS plugins (`Secrets` service).
 * Namespaced strictly under `opencode.plugin.<id>` and fail-closed on invalid/oversized values.
 */
object NativePluginSecretsStore {
    private const val FILE = "oc_native_plugin_secrets"
    private const val MAX_SECRET_BYTES = 2560

    @Volatile
    private var prefs: SharedPreferences? = null

    private fun get(context: Context): SharedPreferences {
        prefs?.let { return it }
        return synchronized(this) {
            prefs ?: create(context.applicationContext).also { prefs = it }
        }
    }

    private fun create(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        return EncryptedSharedPreferences.create(
            context,
            FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private fun storageKey(service: String, key: String): String? {
        if (!service.startsWith("opencode.plugin.") || key.isEmpty() || service.contains('\u0000') || key.contains('\u0000')) {
            return null
        }
        return "$service\u0000$key"
    }

    fun get(context: Context, service: String, key: String): String? {
        val k = storageKey(service, key) ?: return null
        return runCatching { get(context).getString(k, null) }.getOrNull()
    }

    fun set(context: Context, service: String, key: String, value: String): Boolean {
        val k = storageKey(service, key) ?: return false
        if (value.toByteArray(Charsets.UTF_8).size > MAX_SECRET_BYTES) {
            return false
        }
        return runCatching {
            get(context).edit().putString(k, value).commit()
        }.getOrDefault(false)
    }

    fun delete(context: Context, service: String, key: String): Boolean {
        val k = storageKey(service, key) ?: return false
        return runCatching {
            get(context).edit().remove(k).commit()
        }.getOrDefault(false)
    }
}
