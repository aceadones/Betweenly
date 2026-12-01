package com.nextlayer.betweenly

import android.content.Context
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * App lock: a 4 to 8 digit PIN, and optionally the phone's own fingerprint.
 *
 * The PIN is never stored. What is stored is a salted PBKDF2 hash that is then signed with a key that lives in
 * the Android Keystore and cannot leave this phone, so copying the file off the phone does not let anyone
 * guess PINs offline.
 *
 * Wrong tries: 3 wrong shows a warning with the tries left; the 5th wrong try locks input for 2 minutes. If the
 * next 5 tries are wrong too (with no right PIN in between), the lock is 1 hour, and stays 1 hour for every
 * round after that. A right PIN, or the fingerprint, resets everything back to the 2-minute step. The counters
 * are saved, so closing the app does not reset them.
 *
 * There is no PIN recovery: if the PIN is forgotten, the only way back in is clearing the app's data, which
 * removes the pairing too. That is deliberate, so nobody else can get in either.
 *
 * DATA-FLOW: none. Everything stays in a private preferences file and the Keystore on this phone.
 */
object AppLock {
    const val MIN_LEN = 4
    const val MAX_LEN = 8
    const val WARN_AT = 3
    const val TRIES_PER_ROUND = 5
    const val FIRST_BLOCK_MS = 2 * 60_000L
    const val LONG_BLOCK_MS = 60 * 60_000L

    private const val PREFS = "app_lock"
    private const val ALIAS = "betweenly_app_lock"
    private const val ITERATIONS = 120_000

    private val lockedMut = MutableStateFlow(false)
    private val enabledMut = MutableStateFlow(false)
    val locked: StateFlow<Boolean> = lockedMut.asStateFlow()
    val enabled: StateFlow<Boolean> = enabledMut.asStateFlow()

    @Volatile private var loaded = false
    @Volatile private var leftAt = 0L

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Reads the saved state. A fresh process starts locked when the lock is on. */
    fun init(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val on = prefs(context).getString("hash", null) != null && prefs(context).getBoolean("on", false)
            enabledMut.value = on
            lockedMut.value = on
            loaded = true
        }
    }

    fun isEnabled(context: Context): Boolean {
        init(context)
        return enabledMut.value
    }

    // ---- PIN ---------------------------------------------------------------------------------

    /** Saves a new PIN (4 to 8 digits) and turns the lock on. The app stays unlocked for now. */
    fun setPin(context: Context, pin: String): Boolean {
        init(context)
        if (!validPin(pin)) return false
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val (hash, ks) = derive(pin, salt, useKeystore = true)
        prefs(context).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(hash, Base64.NO_WRAP))
            .putBoolean("ks", ks)
            .putBoolean("on", true)
            .putInt("fails", 0)
            .putInt("round", 0)
            .remove("until_wall").remove("until_elapsed").remove("set_elapsed").remove("block_ms")
            .apply()
        enabledMut.value = true
        lockedMut.value = false
        return true
    }

    /** Turns the lock off and forgets the PIN. The caller must have checked the PIN first. */
    fun disable(context: Context) {
        init(context)
        prefs(context).edit().clear().apply()
        try {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(ALIAS)
        } catch (_: Exception) {
        }
        enabledMut.value = false
        lockedMut.value = false
    }

    fun validPin(pin: String): Boolean = pin.length in MIN_LEN..MAX_LEN && pin.all { it in '0'..'9' }

    sealed class Attempt {
        /** Right PIN. The app is now unlocked. */
        data object Ok : Attempt()
        /** Wrong. [left] tries remain before the next block; [warn] is true from the third wrong try on. */
        data class Wrong(val left: Int, val warn: Boolean, val nextBlockMs: Long) : Attempt()
        /** Input is blocked for [ms] more milliseconds. This try was not counted. */
        data class Blocked(val ms: Long) : Attempt()
    }

    /** Checks a PIN and applies the wrong-try rules. Slow on purpose (about a tenth of a second): call it off the main thread. */
    fun attempt(context: Context, pin: String): Attempt {
        init(context)
        val p = prefs(context)
        val wait = blockedForMs(context)
        if (wait > 0) return Attempt.Blocked(wait)
        val salt = p.getString("salt", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        val stored = p.getString("hash", null)?.let { Base64.decode(it, Base64.NO_WRAP) }
        if (salt == null || stored == null || !validPin(pin)) return wrong(context)
        val (hash, _) = derive(pin, salt, useKeystore = p.getBoolean("ks", false))
        return if (MessageDigest.isEqual(hash, stored)) {
            success(context)
            Attempt.Ok
        } else {
            wrong(context)
        }
    }

    private fun wrong(context: Context): Attempt {
        val p = prefs(context)
        val fails = p.getInt("fails", 0) + 1
        val round = p.getInt("round", 0)
        if (fails >= TRIES_PER_ROUND) {
            val ms = if (round == 0) FIRST_BLOCK_MS else LONG_BLOCK_MS
            p.edit()
                .putInt("fails", 0)
                .putInt("round", round + 1)
                .putLong("until_wall", System.currentTimeMillis() + ms)
                .putLong("until_elapsed", SystemClock.elapsedRealtime() + ms)
                .putLong("set_elapsed", SystemClock.elapsedRealtime())
                .putLong("block_ms", ms)
                .apply()
            return Attempt.Blocked(ms)
        }
        p.edit().putInt("fails", fails).apply()
        val next = if (round == 0) FIRST_BLOCK_MS else LONG_BLOCK_MS
        return Attempt.Wrong(left = TRIES_PER_ROUND - fails, warn = fails >= WARN_AT, nextBlockMs = next)
    }

    private fun success(context: Context) {
        prefs(context).edit()
            .putInt("fails", 0)
            .putInt("round", 0)
            .remove("until_wall").remove("until_elapsed").remove("set_elapsed").remove("block_ms")
            .apply()
        lockedMut.value = false
    }

    /** Milliseconds left in the current block, or 0. Survives the app being closed, and a restart of the phone. */
    fun blockedForMs(context: Context): Long {
        val p = prefs(context)
        val wall = p.getLong("until_wall", 0L)
        if (wall == 0L) return 0L
        val total = p.getLong("block_ms", FIRST_BLOCK_MS)
        val nowElapsed = SystemClock.elapsedRealtime()
        val setAt = p.getLong("set_elapsed", 0L)
        val rebooted = nowElapsed < setAt
        val left = if (rebooted) wall - System.currentTimeMillis() else p.getLong("until_elapsed", 0L) - nowElapsed
        val capped = left.coerceAtMost(total)
        if (capped <= 0L) {
            p.edit().remove("until_wall").remove("until_elapsed").remove("set_elapsed").remove("block_ms").apply()
            return 0L
        }
        return capped
    }

    // ---- fingerprint -------------------------------------------------------------------------

    fun bioOn(context: Context): Boolean = prefs(context).getBoolean("bio", false)

    fun setBio(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("bio", on).apply()
    }

    /** The phone's own fingerprint worked. Counts like a right PIN, unless a block is running. */
    fun unlockWithBiometric(context: Context): Boolean {
        init(context)
        if (blockedForMs(context) > 0) return false
        success(context)
        return true
    }

    // ---- when to lock --------------------------------------------------------------------------

    /** Seconds the app may stay away before it locks again: 0 (at once), 60 or 300. */
    fun timeoutSec(context: Context): Int = prefs(context).getInt("timeout", 60)

    fun setTimeoutSec(context: Context, sec: Int) {
        prefs(context).edit().putInt("timeout", sec).apply()
    }

    fun lockNow() {
        if (enabledMut.value) lockedMut.value = true
    }

    /** The app left the screen. With "at once" it locks right now, so the recents picture is hidden too. */
    fun onLeave(context: Context) {
        init(context)
        if (!enabledMut.value || lockedMut.value) return
        leftAt = SystemClock.elapsedRealtime()
        if (timeoutSec(context) == 0) lockedMut.value = true
    }

    /** The app came back. Locks it if it was away longer than the chosen time. */
    fun onReturn(context: Context) {
        init(context)
        if (!enabledMut.value || lockedMut.value) return
        val away = SystemClock.elapsedRealtime() - leftAt
        if (leftAt == 0L || away >= timeoutSec(context) * 1000L) lockedMut.value = true
    }

    // ---- hashing -------------------------------------------------------------------------------

    private fun derive(pin: String, salt: ByteArray, useKeystore: Boolean): Pair<ByteArray, Boolean> {
        val spec = PBEKeySpec(pin.toCharArray(), salt, ITERATIONS, 256)
        val raw = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        if (!useKeystore) return raw to false
        val signed = keystoreMac(raw)
        return if (signed != null) signed to true else raw to false
    }

    private fun keystoreMac(data: ByteArray): ByteArray? = try {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        var key = ks.getKey(ALIAS, null) as? SecretKey
        if (key == null) {
            val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore")
            gen.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN).build())
            key = gen.generateKey()
        }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        mac.doFinal(data)
    } catch (_: Exception) {
        null
    }
}
