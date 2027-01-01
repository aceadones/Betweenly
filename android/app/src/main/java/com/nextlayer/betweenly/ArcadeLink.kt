package com.nextlayer.betweenly

import android.content.Context
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.security.SecureRandom
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * The live link of an arcade game: one WebSocket to my relay, open only while a two-player game is on screen.
 *
 * DATA-FLOW: about 15 small packets a second (position and moves in the game), each sealed on this phone with a key
 * only the two of you have, to the relay, which hands them straight to the partner's phone and stores nothing. The
 * relay sees that two connections share a random-looking room, when, and from which IP addresses.
 * When somebody turns their mic on, [Voice] sends its sealed packets the same way.
 * Nothing runs once the screen closes or the app goes to the background.
 */
object ArcadeLink {
    enum class State { Off, Connecting, Waiting, Playing, Away, Unavailable }

    private const val SEND_MS = 66L
    private const val QUIET_MS = 3_000L
    private val flow = MutableStateFlow(State.Off)
    val state: StateFlow<State> get() = flow

    private var job: Job? = null
    @Volatile private var socket: Socket? = null
    @Volatile private var heard = 0L
    @Volatile private var room = ""
    private var ticket = 0
    private var app: Context? = null
    /** Packets are numbered when they are sealed, so sealing and sending is one step for the game and the voice. */
    private val wire = Any()
    private var pipe: OutputStream? = null

    /** The game or the Hangout the link is open for. */
    @Volatile var kind = -1
        private set

    /** Starts a fresh meeting for one game. Returns the number to [close] it with. */
    @Synchronized
    fun open(context: Context, kind: Int, scope: CoroutineScope): Int {
        this.kind = kind
        end()
        flow.value = State.Connecting
        val app = context.applicationContext
        this.app = app
        job = scope.launch(Dispatchers.IO) {
            val session = Store.session(app)
            room = if (session == null) "" else ArcadeCore.meet(session, kind).joinToString("") { "%02x".format(it) }
            session?.fill(0)
            if (room.length != 32) {
                flow.value = State.Unavailable
                return@launch
            }
            run()
        }
        return ++ticket
    }

    /** The app went to the background: hang up, but remember the game so [resume] can go on with it. */
    @Synchronized
    fun pause() {
        Voice.away()
        hang()
    }

    private fun hang() {
        job?.cancel()
        job = null
        drop()
    }

    @Synchronized
    fun resume(scope: CoroutineScope) {
        if (job != null || room.length != 32 || flow.value == State.Off || flow.value == State.Unavailable) return
        job = scope.launch(Dispatchers.IO) { run() }
    }

    /** Ends a meeting. A screen that closes late cannot end the next one's. */
    @Synchronized
    fun close(number: Int) {
        if (number == ticket) end()
    }

    private fun end() {
        Voice.linkClosed()
        hang()
        room = ""
        flow.value = State.Off
        ArcadeCore.stop()
    }

    /** Seals one small voice packet and sends it, if my partner is there. */
    fun say(data: ByteArray) {
        if (flow.value != State.Playing) return
        try {
            synchronized(wire) {
                val out = pipe ?: return
                val b = ArcadeCore.say(data)
                if (b.isNotEmpty()) write(out, 2, b)
            }
        } catch (_: IOException) {
            // The reader notices the broken connection and calls again.
        }
    }

    private fun drop() {
        synchronized(wire) { pipe = null }
        val s = socket
        socket = null
        // Closing an encrypted socket writes to the network, so never on the screen's thread.
        if (s != null) AppScope.scope.launch(Dispatchers.IO) { runCatching { s.close() } }
    }

    private suspend fun run() {
        var wait = 500L
        while (currentCoroutineContext().isActive) {
            try {
                val s = connect() ?: run {
                    flow.value = State.Unavailable
                    return
                }
                wait = 500L
                talk(s)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (_: Exception) {
                // No signal for a moment. Try again below.
            } finally {
                drop()
            }
            if (flow.value == State.Playing) flow.value = State.Away
            delay(wait)
            wait = (wait * 2).coerceAtMost(5_000L)
        }
    }

    private suspend fun talk(s: Socket) = kotlinx.coroutines.coroutineScope {
        val out = s.getOutputStream()
        val input = DataInputStream(s.getInputStream().buffered())
        write(out, 2, ArcadeCore.hello())
        synchronized(wire) { pipe = out }
        if (flow.value != State.Away) flow.value = State.Waiting
        heard = 0L
        val sender = launch {
            while (isActive) {
                delay(SEND_MS)
                if (flow.value == State.Playing && System.nanoTime() / 1_000_000 - heard > QUIET_MS) flow.value = State.Away
                // While the other phone is away a slow beat is enough.
                synchronized(wire) {
                    val b = ArcadeCore.send()
                    if (b.isNotEmpty()) write(out, 2, b)
                }
                if (flow.value == State.Away || flow.value == State.Waiting) delay(400)
            }
        }
        try {
            while (isActive) {
                val msg = read(input, out) ?: break
                if (msg.size == 1 && msg[0].toInt() == 2) {
                    Voice.gone()
                    if (flow.value == State.Playing) flow.value = State.Away
                    continue
                }
                val got = ArcadeCore.receive(msg)
                if (got == 2) write(out, 2, ArcadeCore.hello())
                // Only what my partner's phone really sealed counts as a sign of life.
                if (got > 0) {
                    heard = System.nanoTime() / 1_000_000
                    flow.value = State.Playing
                }
                if (got == 3) app?.let { Voice.heard(it, ArcadeCore.heard()) }
            }
        } finally {
            sender.cancel()
        }
    }

    /** Opens the WebSocket. Null when this relay has no game rooms yet; throws when the network is down. */
    private fun connect(): Socket? {
        val base = URI(BuildConfig.RELAY_URL)
        val tls = base.scheme == "https"
        // Plain http is for a relay on the developer's own computer, in debug builds only.
        if (!tls && !BuildConfig.DEBUG) return null
        val port = if (base.port > 0) base.port else if (tls) 443 else 80
        val raw = Socket()
        socket = raw
        raw.tcpNoDelay = true
        raw.connect(InetSocketAddress(base.host, port), 10_000)
        val s = if (!tls) raw else {
            val ssl = (SSLSocketFactory.getDefault() as SSLSocketFactory).createSocket(raw, base.host, port, true) as SSLSocket
            // A bare SSL socket does not check the server's name by itself.
            ssl.sslParameters = ssl.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            ssl.soTimeout = 10_000
            ssl.startHandshake()
            ssl
        }
        socket = s
        s.soTimeout = 10_000
        val key = Base64.encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP)
        val head = "GET /play/$room HTTP/1.1\r\nHost: ${base.host}${if (base.port > 0) ":$port" else ""}\r\nUpgrade: websocket\r\n" +
            "Connection: Upgrade\r\nSec-WebSocket-Version: 13\r\nSec-WebSocket-Key: $key\r\nUser-Agent: Betweenly\r\n\r\n"
        s.getOutputStream().run { write(head.toByteArray()); flush() }
        val reply = StringBuilder()
        val input = s.getInputStream()
        while (!reply.endsWith("\r\n\r\n")) {
            val c = input.read()
            if (c < 0 || reply.length > 8_192) throw IOException("closed")
            reply.append(c.toChar())
        }
        val code = reply.substring(0, reply.indexOf("\r\n")).split(' ').getOrNull(1)?.toIntOrNull() ?: 0
        if (code == 101) {
            // A quiet room is normal while waiting; pings below keep the connection honest.
            s.soTimeout = 45_000
            return s
        }
        s.close()
        if (code == 404 || code == 426) return null
        throw IOException("http $code")
    }

    private fun write(out: OutputStream, op: Int, data: ByteArray) {
        if (data.size > 125) return
        val frame = ByteArray(6 + data.size)
        frame[0] = (0x80 or op).toByte()
        frame[1] = (0x80 or data.size).toByte()
        val mask = ByteArray(4).also { java.util.concurrent.ThreadLocalRandom.current().nextBytes(it) }
        mask.copyInto(frame, 2)
        for (i in data.indices) frame[6 + i] = (data[i].toInt() xor mask[i and 3].toInt()).toByte()
        synchronized(wire) { out.write(frame); out.flush() }
    }

    /** The next binary message, or null when the other end hung up. */
    private fun read(input: DataInputStream, out: OutputStream): ByteArray? {
        while (true) {
            val a = try {
                input.readUnsignedByte()
            } catch (_: java.net.SocketTimeoutException) {
                write(out, 9, ByteArray(0))
                continue
            }
            val b = input.readUnsignedByte()
            var len = b and 127
            if (len == 126) len = input.readUnsignedShort()
            if (len > 4_096 || b and 128 != 0) throw IOException("frame")
            val data = ByteArray(len)
            input.readFully(data)
            when (a and 15) {
                2 -> return data
                8 -> return null
                9 -> write(out, 10, data)
            }
        }
    }
}
