package com.yongho.posephotobooth.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.yongho.posephotobooth.qr.QrCode

/** QR 코드를 흰 바탕에 그린다. 표준대로 둘레에 4칸 여백을 둔다. */
@Composable
fun QrImage(text: String, modifier: Modifier = Modifier) {
    val qr = remember(text) { runCatching { QrCode.encode(text) }.getOrNull() } ?: return
    Canvas(
        modifier.aspectRatio(1f).background(Color.White).semantics { contentDescription = "사진 받기 QR 코드" },
    ) {
        val cells = qr.size + QUIET * 2
        val cell = size.minDimension / cells
        for (y in 0 until qr.size) {
            for (x in 0 until qr.size) {
                if (!qr[x, y]) continue
                // 칸 사이에 실금이 생기지 않게 조금 겹쳐 그린다.
                drawRect(
                    color = Color.Black,
                    topLeft = Offset((x + QUIET) * cell, (y + QUIET) * cell),
                    size = Size(cell + 0.5f, cell + 0.5f),
                )
            }
        }
    }
}

private const val QUIET = 4
