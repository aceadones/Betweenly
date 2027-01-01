package com.nextlayer.betweenly.ui

import com.nextlayer.betweenly.R

/**
 * The pets grow up with the streak: a baby (the smallest) until day 24, a teen from day 25, an adult from day 50 and a
 * wise old pet, fully grown, from day 100. A broken streak starts again from a baby (restoring it brings them back).
 * The order is the core's, which also knows what each age looks like.
 */
enum class PetStage(val minDays: Int, val label: Int, /** Height next to a grown-up. */ val tall: Float) {
    BABY(0, R.string.pet_stage_baby, 0.72f),
    TEEN(25, R.string.pet_stage_teen, 0.88f),
    ADULT(50, R.string.pet_stage_adult, 1f),
    OLD(100, R.string.pet_stage_old, 1.05f);

    /** The next stage, or null when this is the last one. */
    val next: PetStage? get() = entries.getOrNull(ordinal + 1)

    companion object {
        fun of(streak: Int): PetStage = entries.last { streak >= it.minDays }
    }
}
