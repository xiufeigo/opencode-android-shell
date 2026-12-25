package com.xiufeigo.opencodeshell.nativeapp

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Encrypted multi-server persistence for saved remote OpenCode profiles (URL, Basic Auth username,
 * password, display name, custom headers, and active URL). Keystore failures fail explicitly.
 *
 * A separate plain preference file ([HINT_FILE]) caches only non-secret booleans so launcher
 * cold starts can skip Keystore IPC when unpaired and otherwise load secrets off the UI thread.
 */
object NativeServerStore {
    private const val FILE = "oc_native_server_secrets"
    private const val HINT_FILE = "oc_native_launch_hint"
    private const val HINT_INITIALIZED = "hint_initialized"
    private const val HINT_HAS_PROFILE = "hint_has_profile"
    private const val HINT_SIGNED_OUT = "hint_signed_out"

    // Current multi-profile keys
    private const val KEY_PROFILES_JSON = "server_profiles_json"
    private const val KEY_ACTIVE_URL = "active_server_url"
    private const val KEY_SIGNED_OUT = "server_signed_out"

    // Legacy single-profile keys (migrated transparently on first access)
    private const val LEGACY_KEY_URL = "server_url"
    private const val LEGACY_KEY_USERNAME = "server_username"
    private const val LEGACY_KEY_PASSWORD = "server_password"
    private const val LEGACY_KEY_NAME = "server_name"
    private const val LEGACY_KEY_HEADERS = "server_headers_json"

    enum class AutoConnectHint {
        LIKELY_READY,
        NEEDS_PAIRING,
        UNKNOWN,
    }

    data class LaunchBundle(
        val active: NativeServerProfile,
        val encodedServersJson: String,
    )

    @Volatile
    private var prefs: SharedPreferences? = null

    /** Drops the cached encrypted prefs instance so cross-process edits are re-read from disk. */
    fun invalidateCache() {
        synchronized(this) {
            prefs = null
        }
    }

    /** Fast non-Keystore check of whether the launcher should try auto-connecting. */
    fun peekAutoConnectHint(context: Context): AutoConnectHint {
        val hint = context.applicationContext.getSharedPreferences(HINT_FILE, Context.MODE_PRIVATE)
        if (!hint.getBoolean(HINT_INITIALIZED, false)) {
            return AutoConnectHint.UNKNOWN
        }
        return if (hint.getBoolean(HINT_HAS_PROFILE, false) && !hint.getBoolean(HINT_SIGNED_OUT, false)) {
            AutoConnectHint.LIKELY_READY
        } else {
            AutoConnectHint.NEEDS_PAIRING
        }
    }

    private fun writeHint(context: Context, hasProfile: Boolean, signedOut: Boolean) {
        context.applicationContext
            .getSharedPreferences(HINT_FILE, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(HINT_INITIALIZED, true)
            .putBoolean(HINT_HAS_PROFILE, hasProfile)
            .putBoolean(HINT_SIGNED_OUT, signedOut)
            .apply()
    }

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

    private fun loadStateLocked(p: SharedPreferences): Pair<List<NativeServerProfile>, String?> {
        val rawProfiles = p.getString(KEY_PROFILES_JSON, null)
        if (rawProfiles != null) {
            val list = NativeServerProfile.parseProfilesJson(rawProfiles)
            val active = NativeServerProfile.normalizeServerUrl(p.getString(KEY_ACTIVE_URL, null))
                ?.takeIf { url -> list.any { it.url == url } }
                ?: list.firstOrNull()?.url
            return list to active
        }
        val legacyUrl = NativeServerProfile.normalizeServerUrl(p.getString(LEGACY_KEY_URL, null))
            ?: return emptyList<NativeServerProfile>() to null
        val legacyProfile = NativeServerProfile(
            url = legacyUrl,
            username = p.getString(LEGACY_KEY_USERNAME, null)?.trim()
                ?.ifEmpty { NativeServerProfile.DEFAULT_USERNAME }
                ?: NativeServerProfile.DEFAULT_USERNAME,
            password = p.getString(LEGACY_KEY_PASSWORD, null)?.trim().orEmpty(),
            displayName = p.getString(LEGACY_KEY_NAME, null)?.trim().orEmpty(),
            headers = NativeServerProfile.parseHeadersJson(p.getString(LEGACY_KEY_HEADERS, null)),
        )
        return listOf(legacyProfile) to legacyUrl
    }

    private fun writeStateLocked(
        context: Context,
        p: SharedPreferences,
        profiles: List<NativeServerProfile>,
        activeUrl: String?,
        signedOut: Boolean,
    ) {
        val active = activeUrl?.takeIf { url -> profiles.any { it.url == url } } ?: profiles.firstOrNull()?.url
        val ok = p.edit()
            .putString(KEY_PROFILES_JSON, NativeServerProfile.encodeProfilesJson(profiles))
            .putString(KEY_ACTIVE_URL, active.orEmpty())
            .putBoolean(KEY_SIGNED_OUT, signedOut)
            .commit()
        check(ok) { "Cannot persist native server profiles" }
        writeHint(context, hasProfile = profiles.isNotEmpty(), signedOut = signedOut)
    }

    /** Returns all saved profiles ordered with most recently saved/active preserved. */
    fun loadAll(context: Context): List<NativeServerProfile> = synchronized(this) {
        loadStateLocked(get(context)).first
    }

    /** Returns the active server profile (if any), ignoring signed-out state. */
    fun loadActive(context: Context): NativeServerProfile? = synchronized(this) {
        val (list, active) = loadStateLocked(get(context))
        list.firstOrNull { it.url == active } ?: list.firstOrNull()
    }

    /**
     * Reads encrypted prefs once, refreshes the non-secret launch hint, and returns both the
     * active profile and encoded server list JSON for Rust (or `null` when unpaired/signed out).
     */
    fun loadAutoConnectBundle(context: Context): LaunchBundle? = synchronized(this) {
        val p = get(context)
        val signedOut = p.getBoolean(KEY_SIGNED_OUT, false)
        val (list, active) = loadStateLocked(p)
        writeHint(context, hasProfile = list.isNotEmpty(), signedOut = signedOut)
        if (signedOut) {
            return null
        }
        val activeProfile = list.firstOrNull { it.url == active } ?: list.firstOrNull() ?: return null
        val encoded = NativeServerProfile.encodeProfilesJson(list, activeProfile.url, includePasswords = true)
        LaunchBundle(activeProfile, encoded)
    }

    /** Returns the active stored profile for auto-launch, or `null` when unpaired or explicitly signed out. */
    fun loadAutoConnect(context: Context): NativeServerProfile? = synchronized(this) {
        val p = get(context)
        if (p.getBoolean(KEY_SIGNED_OUT, false)) {
            return null
        }
        val (list, active) = loadStateLocked(p)
        list.firstOrNull { it.url == active } ?: list.firstOrNull()
    }

    /** Returns the active profile for UI prefill. */
    fun loadPrefill(context: Context): NativeServerProfile? = loadActive(context)

    /** Upserts [profile], sets it active, and clears the signed-out flag. */
    fun save(context: Context, profile: NativeServerProfile) = synchronized(this) {
        val cleanUrl = NativeServerProfile.normalizeServerUrl(profile.url)
            ?: throw IllegalArgumentException("Invalid server URL")
        val clean = profile.copy(
            url = cleanUrl,
            username = profile.username.trim().ifEmpty { NativeServerProfile.DEFAULT_USERNAME },
            password = profile.password.trim(),
            displayName = profile.displayName.trim(),
            headers = NativeServerProfile.sanitizeHeaders(profile.headers),
        )
        val p = get(context)
        val (existing, _) = loadStateLocked(p)
        val updated = existing.filterNot { it.url == cleanUrl } + clean
        writeStateLocked(context, p, updated, cleanUrl, signedOut = false)
    }

    /** Removes the profile matching [url]; picks the next remaining profile as active if deleted. */
    fun delete(context: Context, url: String): Boolean = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return false
        val p = get(context)
        val (existing, active) = loadStateLocked(p)
        val next = existing.filterNot { it.url == norm }
        if (next.size == existing.size) return false
        val nextActive = if (active == norm) next.firstOrNull()?.url else active
        writeStateLocked(context, p, next, nextActive, signedOut = next.isEmpty())
        true
    }

    /** Marks [url] as the active profile if present and clears signed-out state. */
    fun setActive(context: Context, url: String): NativeServerProfile? = synchronized(this) {
        val norm = NativeServerProfile.normalizeServerUrl(url) ?: return null
        val p = get(context)
        val (existing, _) = loadStateLocked(p)
        val hit = existing.firstOrNull { it.url == norm } ?: return null
        writeStateLocked(context, p, existing, norm, signedOut = false)
        hit
    }

    /** Clears the saved password for the active (or specified) server and marks signed-out while keeping URL/headers. */
    fun clearPassword(context: Context, url: String? = null) = synchronized(this) {
        val p = get(context)
        val (existing, active) = loadStateLocked(p)
        val target = NativeServerProfile.normalizeServerUrl(url) ?: active
        val updated = existing.map { item ->
            if (item.url == target) item.copy(password = "") else item
        }
        writeStateLocked(context, p, updated, active, signedOut = true)
    }

    /** Encodes all profiles for the Rust launch configuration and live server changes. */
    fun encodeAllForRust(context: Context, selectUrl: String? = null): String = synchronized(this) {
        val (existing, active) = loadStateLocked(get(context))
        NativeServerProfile.encodeProfilesJson(existing, selectUrl ?: active, includePasswords = true)
    }

    /** Removes all stored server configuration from this device. */
    fun clearAll(context: Context) = synchronized(this) {
        val ok = get(context).edit().clear().commit()
        check(ok) { "Cannot clear native server store" }
        writeHint(context, hasProfile = false, signedOut = false)
    }
}
