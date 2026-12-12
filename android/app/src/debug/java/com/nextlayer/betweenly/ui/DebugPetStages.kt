package com.nextlayer.betweenly.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.nextlayer.betweenly.PetStore

/** Debug only: every stage, both pets, happy and sad, wearing a set of accessories. */
@Composable
fun DebugPetStages(outfitSet: Int) {
    val outfit = when (outfitSet) {
        1 -> listOf(22, 24, 26, -1)
        2 -> listOf(13, 15, 17, -1)
        else -> listOf(1, 4, 6, -1)
    }
    Column(Modifier.statusBarsPadding().background(Color(0xFFFBEFF2))) {
        for (stage in PetStage.entries) {
            Row {
                for (skin in 0..1) for (sad in listOf(false, true)) {
                    val worn = wornItems(PetStore.Look(skin, outfit))
                    val art = petArt(skin, sad, stage)
                    val img = ImageBitmap.imageResource(art.res)
                    val f = petHeightFactor(skin, sad, stage)
                    Canvas(Modifier.size(98.dp, 160.dp)) {
                        val ih = size.height * 0.9f * f.coerceIn(0.4f, 1.15f)
                        val iw = ih * img.width / img.height
                        val left = (size.width - iw) / 2f
                        translate(0f, size.height - ih) {
                            drawOutfit(worn, skin, left, iw, ih, behind = true, sad = sad, stage = stage)
                            drawImage(img, dstOffset = IntOffset(left.toInt(), 0), dstSize = IntSize(iw.toInt(), ih.toInt()))
                            if (!sad) drawOutfit(worn, skin, left, iw, ih, sad = sad, stage = stage)
                            for (e in art.eyes) drawCircle(Color.Red, 2f, androidx.compose.ui.geometry.Offset(left + e.x * iw, e.y * iw))
                        }
                    }
                }
            }
        }
    }
}
