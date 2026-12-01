package com.nextlayer.betweenly

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The file could not be opened: wrong words, or the file is damaged or was changed. */
class BackupException(message: String) : IOException(message)

/**
 * Streaming encryption for the backup file. No third-party library, no network.
 *
 * File layout: a random 16-byte salt, then the data in 1 MiB chunks. Each chunk is
 * AES-256-GCM sealed. The chunk key and the nonce prefix come from HKDF-SHA256 over the
 * 256-bit recovery key and the salt, so every file gets its own key even though the words
 * never change. The nonce is the prefix plus a chunk counter, and the authenticated data is a
 * one-byte "last chunk" flag, so a reordered, cut or extended file fails to open.
 *
 * DATA-FLOW: none. The caller decides where the output stream goes (a file the person picked).
 */
internal object BackupCrypto {
    const val CHUNK = 1 shl 20
    private const val SALT = 16
    private const val TAG = 16
    private val random = SecureRandom()

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(data)
    }

    /** HKDF-SHA256 with one output block: enough for a 32-byte key. */
    private fun hkdf(ikm: ByteArray, salt: ByteArray, info: String): ByteArray {
        val prk = hmac(salt, ikm)
        return hmac(prk, info.toByteArray() + byteArrayOf(1))
    }

    private fun nonce(prefix: ByteArray, counter: Int): ByteArray {
        val n = ByteArray(12)
        prefix.copyInto(n, 0, 0, 8)
        n[8] = (counter ushr 24).toByte()
        n[9] = (counter ushr 16).toByte()
        n[10] = (counter ushr 8).toByte()
        n[11] = counter.toByte()
        return n
    }

    private fun cipher(mode: Int, key: ByteArray, prefix: ByteArray, counter: Int): Cipher {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce(prefix, counter)))
        return c
    }

    /** Encrypts everything written to it. [close] writes the last chunk; it does not close [out]. */
    class Sealer(private val out: OutputStream, master: ByteArray) : OutputStream() {
        private val key: ByteArray
        private val prefix: ByteArray
        private val buf = ByteArray(CHUNK)
        private var len = 0
        private var counter = 0
        private var done = false

        /** Plaintext bytes accepted so far, for padding. */
        var written = 0L
            private set

        init {
            val salt = ByteArray(SALT).also { random.nextBytes(it) }
            key = hkdf(master, salt, "betweenly-backup-key-v1")
            prefix = hkdf(master, salt, "betweenly-backup-nonce-v1").copyOf(8)
            out.write(salt)
        }

        override fun write(b: Int) {
            write(byteArrayOf(b.toByte()), 0, 1)
        }

        override fun write(b: ByteArray, off: Int, n: Int) {
            check(!done)
            var o = off
            var left = n
            while (left > 0) {
                if (len == CHUNK) seal(final = false)
                val take = minOf(left, CHUNK - len)
                System.arraycopy(b, o, buf, len, take)
                len += take
                o += take
                left -= take
                written += take
            }
        }

        private fun seal(final: Boolean) {
            try {
                val c = cipher(Cipher.ENCRYPT_MODE, key, prefix, counter)
                c.updateAAD(byteArrayOf(if (final) 1 else 0))
                out.write(c.doFinal(buf, 0, len))
            } catch (e: GeneralSecurityException) {
                throw IOException("Could not seal the backup")
            }
            counter++
            len = 0
        }

        override fun close() {
            if (done) return
            seal(final = true)
            done = true
            buf.fill(0)
            out.flush()
        }
    }

    /** Decrypts and authenticates a file made by [Sealer]. Throws [BackupException] on any mismatch. */
    class Opener(source: InputStream, master: ByteArray) : InputStream() {
        private val input = PushbackInputStream(source, 1)
        private val key: ByteArray
        private val prefix: ByteArray
        private var plain = ByteArray(0)
        private var pos = 0
        private var counter = 0
        private var finished = false

        init {
            val salt = ByteArray(SALT)
            try {
                readFully(salt, SALT)
            } catch (_: EOFException) {
                throw BackupException("This is not a Betweenly backup")
            }
            key = hkdf(master, salt, "betweenly-backup-key-v1")
            prefix = hkdf(master, salt, "betweenly-backup-nonce-v1").copyOf(8)
        }

        private fun readFully(into: ByteArray, want: Int): Int {
            var got = 0
            while (got < want) {
                val r = input.read(into, got, want - got)
                if (r < 0) break
                got += r
            }
            if (got == 0 && want > 0) throw EOFException()
            return got
        }

        private fun nextChunk(): Boolean {
            if (finished) return false
            val enc = ByteArray(CHUNK + TAG)
            val got = try {
                readFully(enc, CHUNK + TAG)
            } catch (_: EOFException) {
                throw BackupException("The file ends too early")
            }
            var final = got < CHUNK + TAG
            if (!final) {
                // A full chunk is the last one only if nothing follows it.
                val peek = input.read()
                if (peek < 0) final = true else input.unread(peek)
            }
            if (got < TAG) throw BackupException("The file ends too early")
            try {
                val c = cipher(Cipher.DECRYPT_MODE, key, prefix, counter)
                c.updateAAD(byteArrayOf(if (final) 1 else 0))
                plain = c.doFinal(enc, 0, got)
            } catch (e: GeneralSecurityException) {
                throw BackupException("Wrong words, or the file is damaged")
            }
            counter++
            pos = 0
            finished = final
            return true
        }

        override fun read(): Int {
            val one = ByteArray(1)
            return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
        }

        override fun read(b: ByteArray, off: Int, n: Int): Int {
            if (n == 0) return 0
            while (pos >= plain.size) {
                if (!nextChunk()) return -1
            }
            val take = minOf(n, plain.size - pos)
            System.arraycopy(plain, pos, b, off, take)
            pos += take
            return take
        }
    }
}
