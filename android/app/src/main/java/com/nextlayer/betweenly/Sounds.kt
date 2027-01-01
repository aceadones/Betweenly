package com.nextlayer.betweenly

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random

/**
 * The little sounds of the Hangout and the arcade games: steps, a splash, the ball, and the place itself, quietly.
 *
 * It exists only while such a screen is open. It never takes the sound away from another app, plays no music of its
 * own over the user's music, and steps back while somebody talks through [Voice].
 * DATA-FLOW: sound files inside the app, nothing is sent or saved except whether sound is on.
 */
class Sounds(context: Context, effects: List<Int>, private val beds: List<Int>) {
    private val pool = SoundPool.Builder().setMaxStreams(10).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build(),
    ).build()
    private val ids = HashMap<Int, Int>()
    private val ready = ConcurrentHashMap<Int, Boolean>()
    /** The running stream of each bed, how loud it is and how loud it should be. */
    private val stream = HashMap<Int, Int>()
    private val now = HashMap<Int, Float>()
    private val goal = HashMap<Int, Float>()
    /** The user's own music goes on, so ours stays out. */
    val ownMusic = context.getSystemService(AudioManager::class.java).isMusicActive
    private var closed = false
    private var held = false
    private var stepped = 0

    init {
        pool.setOnLoadCompleteListener { _, id, status -> if (status == 0) ready[id] = true }
        for (r in effects + beds) ids[r] = pool.load(context.applicationContext, r, 1)
    }

    /** How far everything steps back for a voice. */
    private fun room(bed: Boolean) = when {
        Voice.theirs.value == 2 && !Voice.muted.value -> if (bed) 0.3f else 0.5f
        // My own mic would hear the phone's speaker.
        Voice.on.value -> if (bed) 0.25f else 0.5f
        else -> 1f
    }

    @Synchronized
    fun play(sound: Int, volume: Float = 0.6f, rate: Float = 1f) {
        val id = ids[sound] ?: return
        if (closed || held || !on.value || ready[id] != true) return
        val v = volume * room(false)
        pool.play(id, v, v, 1, 0, rate.coerceIn(0.5f, 2f))
    }

    /** One of several takes, never the same twice in a row, each a little different. */
    fun step(takes: List<Int>, volume: Float) {
        stepped = (stepped + 1 + Random.nextInt(takes.size - 1)) % takes.size
        play(takes[stepped], volume * (0.8f + Random.nextFloat() * 0.3f), 0.92f + Random.nextFloat() * 0.2f)
    }

    /** How loud a bed should be from now on. It gets there slowly, see [tick]. */
    fun bed(sound: Int, volume: Float) {
        goal[sound] = volume
    }

    /** About ten times a second. A bed nobody can hear is stopped, so it costs nothing. */
    @Synchronized
    fun tick() {
        if (closed || held) return
        for (b in beds) {
            val id = ids[b] ?: continue
            if (ready[id] != true) continue
            val want = if (on.value) (goal[b] ?: 0f) * room(true) else 0f
            val was = now[b] ?: 0f
            val v = if (kotlin.math.abs(want - was) < 0.004f) want else was + (want - was) * 0.14f
            val s = stream[b] ?: 0
            if (s == 0 && v > 0.002f) {
                stream[b] = pool.play(id, v, v, 2, -1, 1f)
            } else if (s != 0 && v <= 0.002f) {
                pool.stop(s)
                stream[b] = 0
            } else if (s != 0 && v != was) {
                pool.setVolume(s, v, v)
            }
            now[b] = v
        }
    }

    @Synchronized
    fun pause() {
        held = true
        if (!closed) pool.autoPause()
    }

    @Synchronized
    fun resume() {
        held = false
        if (!closed) pool.autoResume()
    }

    @Synchronized
    fun close() {
        closed = true
        pool.release()
    }

    companion object {
        private val enabled = MutableStateFlow(true)
        /** Sound in the Hangout and the arcade games, for me. */
        val on: StateFlow<Boolean> get() = enabled

        private fun prefs(context: Context) = context.getSharedPreferences("ui", Context.MODE_PRIVATE)
        fun load(context: Context) {
            enabled.value = prefs(context).getBoolean("game_sound", true)
        }
        fun set(context: Context, value: Boolean) {
            enabled.value = value
            prefs(context).edit().putBoolean("game_sound", value).apply()
        }

        fun hangout(context: Context) = Sounds(
            context,
            WOOD + STONE + GRASS + listOf(
                R.raw.s_jump, R.raw.s_sit, R.raw.s_splash, R.raw.s_bounce, R.raw.s_rim, R.raw.s_throw, R.raw.s_score, R.raw.s_hug, R.raw.s_rocket,
                R.raw.s_burst, R.raw.s_sparkle, R.raw.s_good, R.raw.s_win, R.raw.s_lose, R.raw.s_squeak, R.raw.s_meow,
                R.raw.s_door, R.raw.s_horn, R.raw.s_crash, R.raw.b_engine, R.raw.b_tyres,
                R.raw.s_bite, R.raw.s_ding, R.raw.s_switch, R.raw.s_curtain, R.raw.b_heli,
            ),
            listOf(R.raw.b_sea, R.raw.b_night, R.raw.b_city, R.raw.b_fire, R.raw.b_rain, R.raw.b_warm),
        )

        fun arcade(context: Context) = Sounds(
            context,
            listOf(R.raw.s_jump, R.raw.s_throw, R.raw.s_hit, R.raw.s_pop, R.raw.s_score, R.raw.s_good, R.raw.s_squeak, R.raw.s_win, R.raw.s_lose),
            listOf(R.raw.b_play),
        )

        private val WOOD = listOf(R.raw.s_wood1, R.raw.s_wood2, R.raw.s_wood3)
        private val STONE = listOf(R.raw.s_stone1, R.raw.s_stone2, R.raw.s_stone3)
        private val GRASS = listOf(R.raw.s_grass1, R.raw.s_grass2, R.raw.s_grass3)
    }

    /** The bits of `snd` in core/src/arcade/home.rs. */
    fun happened(b: Int) {
        if (b == 0) return
        fun has(n: Int) = b shr n and 1 != 0
        if (has(0)) step(WOOD, 0.30f)
        if (has(1)) step(STONE, 0.30f)
        if (has(2)) step(GRASS, 0.30f)
        if (has(3)) play(R.raw.s_jump, 0.40f)
        if (has(4)) play(R.raw.s_sit, 0.35f)
        if (has(5)) play(R.raw.s_splash, 0.55f)
        if (has(6)) play(R.raw.s_bounce, 0.60f, 0.8f)
        if (has(7)) play(R.raw.s_rim, 0.30f)
        if (has(8)) play(R.raw.s_throw, 0.45f)
        if (has(9)) play(R.raw.s_score, 0.55f)
        if (has(10)) play(R.raw.s_hug, 0.55f)
        if (has(11)) play(R.raw.s_rocket, 0.45f, 0.9f)
        if (has(12)) { play(R.raw.s_burst, 0.55f, 1.1f); play(R.raw.s_sparkle, 0.25f) }
        if (has(13)) play(R.raw.s_good, 0.50f)
        if (has(14)) play(R.raw.s_win, 0.60f)
        if (has(15)) play(R.raw.s_lose, 0.50f)
        if (has(16)) play(R.raw.s_squeak, 0.35f, 1.15f)
        if (has(17)) play(R.raw.s_meow, 0.35f, 1.2f)
        if (has(18)) play(R.raw.s_door, 0.50f)
        if (has(19)) play(R.raw.s_crash, 0.50f)
        if (has(20)) play(R.raw.s_horn, 0.30f, 1.15f)
        if (has(21)) play(R.raw.s_bite, 0.45f)
        if (has(22)) play(R.raw.s_ding, 0.40f)
        if (has(23)) play(R.raw.s_throw, 0.60f, 0.55f)
        if (has(24)) play(R.raw.s_switch, 0.50f)
        if (has(25)) play(R.raw.s_curtain, 0.50f)
    }

    /** The nearest engine and its tyres: how fast it turns (6 bits), how much they slide (4), which one (2), how near (4). */
    @Synchronized
    fun engine(c: Int) {
        if (closed || held) return
        val near = (c shr 12 and 15) / 15f
        val which = c shr 10 and 3
        fun loop(sound: Int, volume: Float, rate: Float) {
            val id = ids[sound] ?: return
            if (ready[id] != true) return
            val v = if (on.value && which > 0) volume * near * room(true) else 0f
            val s = stream[sound] ?: 0
            when {
                s == 0 && v > 0.01f -> stream[sound] = pool.play(id, v, v, 3, -1, rate)
                s != 0 && v <= 0.01f -> { pool.stop(s); stream[sound] = 0 }
                s != 0 -> { pool.setVolume(s, v, v); pool.setRate(s, rate) }
            }
        }
        loop(R.raw.b_engine, if (which == 3) 0f else 0.34f, (0.55f + (c and 63) / 63f * 1.15f) * if (which == 2) 1.3f else 1f)
        loop(R.raw.b_heli, if (which == 3 && c and 63 > 2) 0.42f else 0f, 0.6f + (c and 63) / 63f * 0.5f)
        loop(R.raw.b_tyres, (c shr 6 and 15) / 15f * 0.30f, 0.95f)
    }

    /** What the place itself sounds like: rain, night and fire from 0 to 15, then the place. */
    fun around(c: Int) {
        val rain = (c and 15) / 15f
        val night = (c shr 4 and 15) / 15f
        val place = c shr 12 and 3
        val roof = place > 0
        bed(R.raw.b_rain, if (rain > 0.1f) rain * 0.8f else 0f)
        bed(R.raw.b_fire, if (place == 1) (c shr 8 and 15) / 15f else 0f)
        bed(R.raw.b_sea, if (roof) 0f else 0.9f)
        bed(R.raw.b_night, if (roof) 0f else night * (1f - rain) * 0.45f)
        bed(R.raw.b_city, when (place) { 1 -> 0.7f; 2 -> 0.55f; 3 -> 0.16f; else -> 0f })
        bed(R.raw.b_warm, if (ownMusic) 0f else 0.22f)
    }

    /** An arcade game: vibration bits (1 tap, 2 land, 4 good, 8 hit). */
    fun game(id: String, fx: Int) {
        if (fx and 1 != 0) play(if (id == "hop" || id == "treat") R.raw.s_jump else R.raw.s_throw, 0.40f)
        if (fx and 2 != 0) play(R.raw.s_hit, if (id == "tower") 0.9f else 0.5f)
        if (fx and 4 != 0) play(R.raw.s_score, 0.45f)
        if (fx and 8 != 0) { play(R.raw.s_hit, 0.9f); play(R.raw.s_squeak, 0.35f) }
    }
}
