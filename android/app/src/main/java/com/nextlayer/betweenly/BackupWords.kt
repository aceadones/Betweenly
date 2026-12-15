package com.nextlayer.betweenly

import java.math.BigInteger
import java.security.MessageDigest

/**
 * Turns the 256-bit backup key into 24 easy-to-write words and back.
 *
 * Each word carries 11 bits and is made of four letters (consonant, vowel, consonant, vowel),
 * for example "bika" or "tomo". There is no word-list file to ship or to trust: the words are
 * computed. 24 words x 11 bits = 264 bits = the 256-bit key plus one check byte
 * (the first byte of SHA-256 of the key), so a typo is caught before anything is decrypted.
 *
 * DATA-FLOW: none. Pure maths.
 */
object BackupWords {
    private const val CONSONANTS = "bdfghklmnprstvwz" // 16 letters, no look-alikes of the vowels
    private const val VOWELS = "aeio"
    private const val ENDINGS = "ao"
    const val COUNT = 24

    sealed class Decoded {
        class Ok(val key: ByteArray) : Decoded()
        /** Fewer or more than 24 words were typed. */
        class WrongCount(val found: Int) : Decoded()
        /** The word at [position] (1-based) is not one of ours. */
        class BadWord(val position: Int) : Decoded()
        /** All words are valid but one is wrong or out of order. */
        data object BadChecksum : Decoded()
    }

    private fun word(n: Int): String {
        val c1 = (n shr 7) and 15
        val v1 = (n shr 5) and 3
        val c2 = (n shr 1) and 15
        val v2 = n and 1
        return "" + CONSONANTS[c1] + VOWELS[v1] + CONSONANTS[c2] + ENDINGS[v2]
    }

    private fun index(word: String): Int {
        if (word.length != 4) return -1
        val c1 = CONSONANTS.indexOf(word[0])
        val v1 = VOWELS.indexOf(word[1])
        val c2 = CONSONANTS.indexOf(word[2])
        val v2 = ENDINGS.indexOf(word[3])
        if (c1 < 0 || v1 < 0 || c2 < 0 || v2 < 0) return -1
        return (c1 shl 7) or (v1 shl 5) or (c2 shl 1) or v2
    }

    private fun check(key: ByteArray): Byte = MessageDigest.getInstance("SHA-256").digest(key)[0]

    /** 24 words for a 32-byte [key]. */
    fun encode(key: ByteArray): List<String> {
        require(key.size == 32)
        val bytes = ByteArray(33)
        key.copyInto(bytes)
        bytes[32] = check(key)
        val big = BigInteger(1, bytes)
        return (0 until COUNT).map { i ->
            word(big.shiftRight(11 * (COUNT - 1 - i)).toInt() and 2047)
        }
    }

    /** Reads whatever the person typed: any case, any spaces, commas or line breaks. */
    fun decode(text: String): Decoded {
        val tokens = text.lowercase().split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
        if (tokens.size != COUNT) return Decoded.WrongCount(tokens.size)
        var big = BigInteger.ZERO
        for ((i, token) in tokens.withIndex()) {
            val n = index(token)
            if (n < 0) return Decoded.BadWord(i + 1)
            big = big.shiftLeft(11).or(BigInteger.valueOf(n.toLong()))
        }
        val raw = big.toByteArray()
        val bytes = ByteArray(33)
        // BigInteger drops leading zeros and may add a sign byte; right-align into 33 bytes.
        val src = if (raw.size > 33) raw.copyOfRange(raw.size - 33, raw.size) else raw
        src.copyInto(bytes, 33 - src.size)
        val key = bytes.copyOfRange(0, 32)
        if (bytes[32] != check(key)) return Decoded.BadChecksum
        return Decoded.Ok(key)
    }
}
