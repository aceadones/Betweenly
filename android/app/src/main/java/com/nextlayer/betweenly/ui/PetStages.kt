package com.nextlayer.betweenly.ui

import androidx.compose.ui.geometry.Offset
import com.nextlayer.betweenly.R
import kotlin.math.hypot

/**
 * The pets grow up with the streak: a baby (the smallest) until day 24, a teen from day 25, an adult from day 50 and a
 * wise old pet, fully grown, from day 100. A broken streak starts again from a baby (restoring it brings them back).
 */
enum class PetStage(val minDays: Int, val heightScale: Float, val label: Int) {
    BABY(0, 0.70f, R.string.pet_stage_baby),
    TEEN(25, 0.88f, R.string.pet_stage_teen),
    ADULT(50, 1f, R.string.pet_stage_adult),
    OLD(100, 1.05f, R.string.pet_stage_old);

    /** The next stage, or null when this is the last one. */
    val next: PetStage? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun of(streak: Int): PetStage = entries.last { streak >= it.minDays }
    }
}

/**
 * One pet picture: its drawable, where its eyes are (fractions of the picture WIDTH for x and y, as
 * the blink overlay uses them) and the eye radius.
 */
internal class PetArt(val res: Int, val eyes: List<Offset>, val eyeRadius: Float, val aspect: Float) {
    /** Distance between the eyes over the picture height. */
    val eyeSpan: Float get() = hypot(eyes[1].x - eyes[0].x, eyes[1].y - eyes[0].y) / aspect
}

private fun art(res: Int, lx: Float, ly: Float, rx: Float, ry: Float, r: Float, aspect: Float) =
    PetArt(res, listOf(Offset(lx, ly), Offset(rx, ry)), r, aspect)

/** Adult pictures: the accessory spots in [spotFor] were placed on these. */
private val ADULT_BUNNY = art(R.drawable.pet_bunny, 0.339f, 0.434f, 0.690f, 0.434f, 0.085f, 482f / 351f)
private val ADULT_KITTEN = art(R.drawable.pet_kitten, 0.325f, 0.327f, 0.689f, 0.328f, 0.085f, 403f / 344f)

/** Height over width of the adult pictures. */
private fun adultAspect(skin: Int): Float = if (skin == 0) 482f / 351f else 403f / 344f

internal fun petArt(skin: Int, sad: Boolean, stage: PetStage): PetArt {
    val bunny = skin == 0
    return when (stage) {
        PetStage.ADULT -> when {
            bunny && sad -> PetArt(R.drawable.pet_bunny_sad, ADULT_BUNNY.eyes, ADULT_BUNNY.eyeRadius, 482f / 344f)
            bunny -> ADULT_BUNNY
            sad -> PetArt(R.drawable.pet_kitten_sad, ADULT_KITTEN.eyes, ADULT_KITTEN.eyeRadius, ADULT_KITTEN.aspect)
            else -> ADULT_KITTEN
        }
        PetStage.BABY -> when {
            bunny && sad -> STAGE_ART.getValue("bunny_baby_sad")
            bunny -> STAGE_ART.getValue("bunny_baby")
            sad -> STAGE_ART.getValue("kitten_baby_sad")
            else -> STAGE_ART.getValue("kitten_baby")
        }
        PetStage.TEEN -> when {
            bunny && sad -> STAGE_ART.getValue("bunny_teen_sad")
            bunny -> STAGE_ART.getValue("bunny_teen")
            sad -> STAGE_ART.getValue("kitten_teen_sad")
            else -> STAGE_ART.getValue("kitten_teen")
        }
        PetStage.OLD -> when {
            bunny && sad -> STAGE_ART.getValue("bunny_old_sad")
            bunny -> STAGE_ART.getValue("bunny_old")
            sad -> STAGE_ART.getValue("kitten_old_sad")
            else -> STAGE_ART.getValue("kitten_old")
        }
    }
}

/**
 * How tall to draw this picture, as a fraction of the space a grown-up pet gets. A sad picture has
 * droopy ears, so it is a different shape: it is sized so its eyes sit as far apart as on the happy
 * picture of the same stage, and the pet does not jump in size when it cheers up.
 */
internal fun petHeightFactor(skin: Int, sad: Boolean, stage: PetStage): Float {
    if (!sad || stage == PetStage.ADULT) return stage.heightScale
    val happy = petArt(skin, false, stage)
    val now = petArt(skin, true, stage)
    // Droopy ears make a sad pet shorter, never taller.
    return minOf(stage.heightScale * happy.eyeSpan / now.eyeSpan, stage.heightScale * 0.9f)
}

/**
 * Where an accessory goes on a stage's picture. The spots in [spotFor] were placed on the adult, so
 * they are carried over by the eyes: the same offset from the point between the eyes, scaled by how
 * far apart the eyes are. Returns the centre x and y and the width, all as fractions of the picture
 * WIDTH, and the rotation.
 */
internal class MappedSpot(val cx: Float, val cyW: Float, val width: Float, val rotate: Float)

internal fun mapSpot(spot: Spot, skin: Int, sad: Boolean, stage: PetStage): MappedSpot {
    val aspect = adultAspect(skin)
    val px = spot.cx
    val py = spot.cy * aspect
    if (stage == PetStage.ADULT) return MappedSpot(px, py, spot.width, spot.rotate)
    val a = (if (skin == 0) ADULT_BUNNY else ADULT_KITTEN).eyes
    val s = petArt(skin, sad, stage).eyes
    val ma = Offset((a[0].x + a[1].x) / 2f, (a[0].y + a[1].y) / 2f)
    val ms = Offset((s[0].x + s[1].x) / 2f, (s[0].y + s[1].y) / 2f)
    val k = hypot(s[1].x - s[0].x, s[1].y - s[0].y) / hypot(a[1].x - a[0].x, a[1].y - a[0].y)
    return MappedSpot(ms.x + (px - ma.x) * k, ms.y + (py - ma.y) * k, spot.width * k, spot.rotate)
}

/** Filled in from the generated pictures (eye positions measured from each picture). */
private val STAGE_ART: Map<String, PetArt> = mapOf(
    "bunny_baby" to art(R.drawable.pet_bunny_baby, 0.311f, 0.559f, 0.688f, 0.559f, 0.090f, 386f / 304f),
    "bunny_baby_sad" to art(R.drawable.pet_bunny_baby_sad, 0.332f, 0.349f, 0.674f, 0.349f, 0.076f, 348f / 360f),
    "bunny_teen" to art(R.drawable.pet_bunny_teen, 0.301f, 0.715f, 0.721f, 0.715f, 0.088f, 628f / 371f),
    "bunny_teen_sad" to art(R.drawable.pet_bunny_teen_sad, 0.352f, 0.388f, 0.669f, 0.388f, 0.068f, 549f / 479f),
    "bunny_old" to art(R.drawable.pet_bunny_old, 0.319f, 0.675f, 0.692f, 0.675f, 0.079f, 669f / 434f),
    "bunny_old_sad" to art(R.drawable.pet_bunny_old_sad, 0.345f, 0.416f, 0.661f, 0.416f, 0.069f, 604f / 514f),
    "kitten_baby" to art(R.drawable.pet_kitten_baby, 0.309f, 0.370f, 0.693f, 0.370f, 0.089f, 352f / 301f),
    "kitten_baby_sad" to art(R.drawable.pet_kitten_baby_sad, 0.320f, 0.318f, 0.683f, 0.318f, 0.083f, 345f / 325f),
    "kitten_teen" to art(R.drawable.pet_kitten_teen, 0.300f, 0.465f, 0.706f, 0.465f, 0.087f, 526f / 362f),
    "kitten_teen_sad" to art(R.drawable.pet_kitten_teen_sad, 0.334f, 0.368f, 0.681f, 0.368f, 0.085f, 774f / 568f),
    "kitten_old" to art(R.drawable.pet_kitten_old, 0.329f, 0.438f, 0.681f, 0.438f, 0.074f, 573f / 452f),
    "kitten_old_sad" to art(R.drawable.pet_kitten_old_sad, 0.336f, 0.459f, 0.676f, 0.459f, 0.079f, 852f / 623f),
)
