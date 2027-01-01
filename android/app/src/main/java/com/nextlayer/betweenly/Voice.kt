package com.nextlayer.betweenly

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaFormat
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Talking while you play, in the Hangout and the arcade games.
 *
 * My microphone is off until I tap the button, and goes off by itself when I leave, when the app is no longer in front
 * or when nobody has been there for a while. My partner always sees when it is on.
 *
 * DATA-FLOW: while my mic is on and I am speaking, the sound is made small on this phone (AMR wideband, about 2 KB a
 * second), sealed for my partner only and sent over [ArcadeLink]. In silence only "the mic is on" is sent, about once a
 * second. Nothing is recorded or saved on either phone or on the relay.
 */
object Voice {
    private const val RATE = 16_000
    private const val CHUNK = 640 // 40 ms, two frames
    private const val MIME = "audio/amr-wb"
    private const val TAG = 0x56
    private const val ALONE_MS = 20_000L
    /** Bytes in a frame without its first byte, by frame type. */
    private val SIZES = intArrayOf(17, 23, 32, 36, 40, 46, 50, 58, 60, 5, 0, 0, 0, 0, 0, 0)

    private val mine = MutableStateFlow(false)
    /** My microphone is on. */
    val on: StateFlow<Boolean> get() = mine
    private val other = MutableStateFlow(0)
    /** My partner's microphone: 0 off, 1 on, 2 speaking right now. */
    val theirs: StateFlow<Int> get() = other
    private val quiet = MutableStateFlow(false)
    /** I am deafened: I hear nothing, and my own mic waits too. */
    val muted: StateFlow<Boolean> get() = quiet
    private val deaf = MutableStateFlow(false)
    /** My partner is deafened and hears nothing of what I say. */
    val theyAreDeaf: StateFlow<Boolean> get() = deaf
    @Volatile private var deafAt = 0L
    /** My mic was on when I deafened myself, so it comes back afterwards. */
    private var again = false

    /** Set while going from the Hangout straight into a game, so the mic stays as it was. */
    @Volatile private var carry = 0L
    @Volatile private var run = 0
    @Volatile private var heardAt = 0L
    private val queue = ArrayBlockingQueue<ByteArray>(40)
    @Volatile private var player: Thread? = null

    /** Replaces the microphone in tests: fills the buffer with 16 kHz sound. */
    @Volatile internal var fake: ((ShortArray) -> Unit)? = null
    /** Loudness of what was last played, for tests. */
    @Volatile internal var level = 0
        private set

    fun allowed(context: Context) = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Hear nothing and say nothing for a moment, or go back to how it was. */
    fun deafen(context: Context, off: Boolean) {
        if (quiet.value == off) return
        quiet.value = off
        if (off) {
            again = mine.value
            stop()
            queue.clear()
            tellDeaf()
        } else {
            send(byteArrayOf(TAG.toByte(), 0))
            if (again) start(context)
            again = false
        }
    }

    /** Says that I hear nothing. One byte: 2.1.0 passes over a packet this short. */
    fun tellDeaf() = send(byteArrayOf(TAG.toByte()))

    /** From the screen's own thread: the network has to wait on another one. */
    private fun send(b: ByteArray) {
        thread(name = "voice-say") { ArcadeLink.say(b) }
    }

    /** Turns my mic on. False when it is not allowed. */
    @Synchronized
    fun start(context: Context): Boolean {
        if (mine.value) return true
        // Talking again means listening again.
        quiet.value = false
        if (!allowed(context) && fake == null) return false
        val app = context.applicationContext
        val me = ++run
        mine.value = true
        thread(name = "voice-mic", priority = Thread.MAX_PRIORITY) {
            try {
                talk(app, me)
            } catch (_: Exception) {
                // Another app has the mic, or this phone cannot make the sound small. The button shows it is off.
            } finally {
                synchronized(this@Voice) { if (run == me) mine.value = false }
                ArcadeLink.say(byteArrayOf(TAG.toByte(), 0))
            }
        }
        return true
    }

    /** Turns my mic off. */
    @Synchronized
    fun stop() {
        run++
        mine.value = false
    }

    /** The next screen is a game with the same partner: keep the mic as it is for the change. */
    fun keep() {
        carry = SystemClock.elapsedRealtime() + 4_000
    }

    /** The live link closed. */
    fun linkClosed() {
        other.value = 0
        deaf.value = false
        queue.clear()
        if (SystemClock.elapsedRealtime() > carry) {
            stop()
            quiet.value = false
            again = false
        }
    }

    /** My partner's phone hung up. */
    fun gone() {
        other.value = 0
        deaf.value = false
        queue.clear()
    }

    /** The app is no longer in front: no mic, whatever was planned. */
    fun away() {
        carry = 0
        stop()
        again = false
        other.value = 0
        queue.clear()
    }

    private fun loud(b: ShortArray): Int {
        var s = 0.0
        for (x in b) s += x.toDouble() * x
        return sqrt(s / b.size).toInt()
    }

    @SuppressLint("MissingPermission")
    private fun talk(app: Context, me: Int) {
        val am = app.getSystemService(AudioManager::class.java)
        val test = fake
        val rec = if (test != null) null else AudioRecord(
            MediaRecorder.AudioSource.VOICE_COMMUNICATION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
            max(AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT), CHUNK * 8),
        )
        val codec = MediaCodec.createEncoderByType(MIME)
        var echo: AcousticEchoCanceler? = null
        var noise: NoiseSuppressor? = null
        try {
            codec.configure(MediaFormat.createAudioFormat(MIME, RATE, 1).apply {
                setInteger(MediaFormat.KEY_BIT_RATE, 15_850)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, CHUNK * 2)
            }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            if (rec != null) {
                // Without this the partner would hear themselves come back out of my speaker.
                if (AcousticEchoCanceler.isAvailable()) echo = AcousticEchoCanceler.create(rec.audioSessionId)?.apply { enabled = true }
                if (NoiseSuppressor.isAvailable()) noise = NoiseSuppressor.create(rec.audioSessionId)?.apply { enabled = true }
                route(am, true)
                rec.startRecording()
            }
            val pcm = ShortArray(CHUNK)
            val info = MediaCodec.BufferInfo()
            val before = ArrayDeque<ShortArray>()
            val frames = ArrayList<ByteArray>()
            var floor = 300f
            var until = 0L
            var beat = 0L
            var met = SystemClock.elapsedRealtime()
            while (run == me) {
                if (test != null) {
                    test(pcm)
                    Thread.sleep(40)
                } else {
                    var n = 0
                    while (n < CHUNK) {
                        val k = rec!!.read(pcm, n, CHUNK - n)
                        if (k <= 0) return
                        n += k
                    }
                }
                val now = SystemClock.elapsedRealtime()
                if (ArcadeLink.state.value == ArcadeLink.State.Playing) met = now
                if (now - met > ALONE_MS) return
                // Only speech is sent. The quietest sound of late is the room itself.
                val l = loud(pcm)
                floor = if (l < floor) floor + (l - floor) * 0.3f else floor + (l - floor).coerceAtMost(400f) * 0.006f
                val was = now < until
                if (l > max(220f, floor * 2.1f)) until = now + 520
                if (now < until) {
                    if (!was) for (b in before) feed(codec, b)
                    before.clear()
                    feed(codec, pcm)
                } else {
                    // The first moment of a word is kept, so it is not cut off.
                    before.addLast(pcm.copyOf())
                    if (before.size > 3) before.removeFirst()
                }
                drain(codec, info, frames)
                while (frames.size >= 2) {
                    val (a, b) = frames.removeAt(0) to frames.removeAt(0)
                    ArcadeLink.say(byteArrayOf(TAG.toByte(), 1) + a + b)
                    beat = now
                }
                if (now - beat > 900) {
                    beat = now
                    ArcadeLink.say(byteArrayOf(TAG.toByte(), 1, 0))
                }
            }
        } finally {
            runCatching { rec?.stop() }
            runCatching { rec?.release() }
            runCatching { echo?.release() }
            runCatching { noise?.release() }
            runCatching { codec.stop() }
            codec.release()
            if (rec != null) synchronized(this) { if (run == me || !mine.value) route(am, false) }
        }
    }

    private fun feed(codec: MediaCodec, pcm: ShortArray) {
        val i = codec.dequeueInputBuffer(20_000)
        if (i < 0) return
        val b = codec.getInputBuffer(i) ?: return
        b.clear()
        b.order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().put(pcm)
        codec.queueInputBuffer(i, 0, pcm.size * 2, System.nanoTime() / 1_000, 0)
    }

    private fun drain(codec: MediaCodec, info: MediaCodec.BufferInfo, out: MutableList<ByteArray>) {
        while (true) {
            val i = codec.dequeueOutputBuffer(info, 0)
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
            if (i < 0) return
            val all = ByteArray(info.size)
            codec.getOutputBuffer(i)?.run { position(info.offset); get(all) }
            codec.releaseOutputBuffer(i, false)
            out += frames(all, 0)
        }
    }

    /** Cuts a run of frames apart. Stops at anything that does not fit. */
    private fun frames(b: ByteArray, from: Int): List<ByteArray> {
        val out = ArrayList<ByteArray>(2)
        var i = from
        while (i < b.size) {
            val n = 1 + SIZES[b[i].toInt() shr 3 and 15]
            if (n == 1 || i + n > b.size) break
            out += b.copyOfRange(i, i + n)
            i += n
        }
        return out
    }

    /** One voice packet, already opened and proven to be my partner's. Called on the link's thread. */
    fun heard(app: Context, b: ByteArray) {
        if (b.size < 2) {
            deafAt = SystemClock.elapsedRealtime()
            deaf.value = true
            other.value = 0
            return
        }
        deaf.value = false
        if (b[1].toInt() == 0) {
            other.value = 0
            return
        }
        val parts = frames(b, 2)
        heardAt = SystemClock.elapsedRealtime()
        if (parts.isEmpty()) {
            if (other.value == 0) other.value = 1
            return
        }
        other.value = 2
        if (quiet.value) return
        for (f in parts) {
            // After a hiccup in the network the newest words matter, not the oldest.
            if (!queue.offer(f)) {
                repeat(queue.size - 8) { queue.poll() }
                queue.offer(f)
            }
        }
        synchronized(queue) {
            if (player == null) player = thread(name = "voice-play", priority = Thread.MAX_PRIORITY) {
                try {
                    play(app)
                } catch (_: Exception) {
                    // No decoder or no speaker just now. The next words try again.
                } finally {
                    synchronized(queue) { player = null }
                }
            }
        }
    }

    /** Called now and then by the screen: the signs fade when nothing comes any more. */
    fun tick() {
        val gone = SystemClock.elapsedRealtime() - heardAt
        if (other.value == 2 && gone > 350) other.value = 1
        if (other.value != 0 && gone > 4_000) other.value = 0
        if (deaf.value && SystemClock.elapsedRealtime() - deafAt > 4_000) deaf.value = false
    }

    /** Runs while there is something to hear, and a few seconds longer. */
    private fun play(app: Context) {
        val codec = MediaCodec.createDecoderByType(MIME)
        var track: AudioTrack? = null
        try {
            codec.configure(MediaFormat.createAudioFormat(MIME, RATE, 1), null, null, 0)
            codec.start()
            val both = mine.value
            val made = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        // With my own mic on, the phone needs to know this is a talk, to take the echo out.
                        .setUsage(if (both) AudioAttributes.USAGE_VOICE_COMMUNICATION else AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                )
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(max(AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT), 6_400))
                .build()
            track = made
            made.play()
            val info = MediaCodec.BufferInfo()
            var idle = true
            while (other.value != 0 && !quiet.value && mine.value == both) {
                val f = queue.poll(200, TimeUnit.MILLISECONDS)
                if (f == null) {
                    idle = true
                    if (SystemClock.elapsedRealtime() - heardAt > 6_000) break
                    continue
                }
                // A tenth of a second in hand evens out a shaky network.
                if (idle) Thread.sleep(100)
                idle = false
                val i = codec.dequeueInputBuffer(20_000)
                if (i >= 0) {
                    codec.getInputBuffer(i)?.run { clear(); put(f) }
                    codec.queueInputBuffer(i, 0, f.size, System.nanoTime() / 1_000, 0)
                }
                while (true) {
                    val o = codec.dequeueOutputBuffer(info, 5_000)
                    if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) continue
                    if (o < 0) break
                    val pcm = ByteArray(info.size)
                    codec.getOutputBuffer(o)?.run { position(info.offset); get(pcm) }
                    codec.releaseOutputBuffer(o, false)
                    if (BuildConfig.DEBUG) {
                        val s = ShortArray(pcm.size / 2)
                        java.nio.ByteBuffer.wrap(pcm).order(java.nio.ByteOrder.nativeOrder()).asShortBuffer().get(s)
                        if (s.isNotEmpty()) level = loud(s)
                    }
                    made.write(pcm, 0, pcm.size)
                }
            }
        } finally {
            runCatching { track?.stop() }
            runCatching { track?.release() }
            runCatching { codec.stop() }
            codec.release()
        }
    }

    /** Sound comes from the loudspeaker like in a game, unless headphones are connected. */
    private fun route(am: AudioManager, talking: Boolean) {
        runCatching {
            val ears = setOf(
                AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_USB_HEADSET,
                AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26, // 26: Bluetooth LE headset
            )
            am.mode = if (talking) AudioManager.MODE_IN_COMMUNICATION else AudioManager.MODE_NORMAL
            if (Build.VERSION.SDK_INT >= 31) {
                if (!talking) {
                    am.clearCommunicationDevice()
                } else {
                    val list = am.availableCommunicationDevices
                    (list.firstOrNull { it.type in ears } ?: list.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER })?.let { am.setCommunicationDevice(it) }
                }
            } else {
                @Suppress("DEPRECATION")
                am.isSpeakerphoneOn = talking && am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.type in ears }
            }
        }
    }
}
