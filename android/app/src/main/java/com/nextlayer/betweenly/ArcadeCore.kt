package com.nextlayer.betweenly

/**
 * JNI bridge to the arcade games in the Rust core (core/src/arcade_jni.rs). One game at a time.
 * The gl functions run on the drawing thread only; the rest may be called from any thread.
 * DATA-FLOW: pure computation. [ArcadeLink] moves the sealed packets.
 */
object ArcadeCore {
    init { System.loadLibrary("betweenly_core") }

    const val STICK_BUTTON_A = 1
    const val STICK_BUTTON_B = 2

    /** The games in the order the core knows them. */
    val IDS = listOf("kart", "hop", "snow", "tanks", "tower", "sumo", "puck", "treat")

    /** The number of a game in the core. 5 is the Hangout, so the games after it count one further. */
    fun kindOf(id: String): Int = IDS.indexOf(id).let { if (it < HANGOUT) it else it + 1 }

    external fun practice(kind: Int, seed: Int, level: Float)
    /** The Hangout's number in the core. It is a place, not a game, so it is not in [IDS]. */
    const val HANGOUT = 5
    /** Opens the Hangout with my pet, see [petPicture] for the numbers. Place 0 is the house by the sea, 1 the rooftop. */
    external fun hangout(look: IntArray, place: Int)
    /** 1 look around by a, b. 2 was my partner tapped at a, b (-1..1)? 3 hug. 4 next sky. 5 wave. 6 sky number a. 7 stand at a, b (tests). 10 go to place a. 11 ask to play game a together, or stop asking with -1. */
    external fun ask(op: Int, a: Float, b: Float): Int

    /** 16-byte room id worked out from the pair's key, or empty. */
    external fun meet(session: ByteArray, kind: Int): ByteArray
    external fun hello(): ByteArray
    /** 0 = not from my partner, 1 = a game packet, 2 = the partner has just appeared: answer with [hello], 3 = voice: take it with [heard]. */
    external fun receive(data: ByteArray): Int
    /** My sealed state, or empty until the partner is there. */
    external fun send(): ByteArray
    /** Seals a voice packet, see [Voice]. Empty until the partner is there. */
    external fun say(data: ByteArray): ByteArray
    /** The voice packet [receive] has just opened. */
    external fun heard(): ByteArray
    external fun input(x: Float, y: Float, buttons: Int)
    external fun again()
    /** phase, countdown, mine, theirs, a, b, c, result, vibration, partner wants another, seconds, round. */
    external fun hud(out: FloatArray): Boolean
    external fun stop()

    /**
     * Draws one or two pets into a direct buffer of w * h * 4 bytes. Each pet is seven numbers: 0 bunny or 1 kitten, age 0..3,
     * 1 when sad, and what it wears on its head, face, neck and back (or -1).
     */
    external fun petPicture(out: java.nio.ByteBuffer, w: Int, h: Int, looks: IntArray, act: Int, t: Float)
    external fun petItem(out: java.nio.ByteBuffer, w: Int, h: Int, id: Int)
    /** The moving pets, on the drawing thread of their own surface. [who] moves, or both for -1. */
    external fun petInit()
    external fun petFrame(w: Int, h: Int, looks: IntArray, act: Int, t: Float, who: Int)

    external fun glInit()
    external fun glSize(w: Int, h: Int)
    external fun glFrame(dt: Float)
}
