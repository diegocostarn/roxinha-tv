package com.pulso.tv.ui.pulso

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Roxinha.TV mark: a purple TV with antennas and a white play. Base 1024 x 1024. */
@Composable
fun PulsoMark(size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val k = this.size.width / 1024f
        fun p(x: Float, y: Float) = Offset(x * k, y * k)
        for (tip in listOf(p(350f, 110f), p(690f, 130f))) {
            drawLine(Pulso.Cobalt, tip, p(512f, 300f), strokeWidth = 56f * k)
            drawCircle(Pulso.Cobalt, radius = 44f * k, center = tip)
        }
        drawRoundRect(Pulso.Yellow, topLeft = p(90f, 270f), size = Size(844f * k, 650f * k), cornerRadius = CornerRadius(190f * k))
        val play = Path().apply {
            moveTo(420f * k, 440f * k)
            lineTo(420f * k, 750f * k)
            lineTo(690f * k, 595f * k)
            close()
        }
        drawPath(play, androidx.compose.ui.graphics.Color.White)
    }
}

/** Mark + "Roxinha.TV" (Figtree 700; ".TV" in 500 and purple). The text is 3/4 of the mark. */
@Composable
fun PulsoLogo(markSize: Dp = 40.dp, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(markSize * 0.22f)) {
        PulsoMark(markSize)
        androidx.compose.material3.Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = Pulso.TextPrimary, fontWeight = FontWeight.Bold)) { append("Roxinha") }
                withStyle(SpanStyle(color = Pulso.Yellow, fontWeight = FontWeight.Medium)) { append(".TV") }
            },
            fontSize = (markSize.value * 0.75f).sp,
            letterSpacing = (-0.03f * markSize.value * 0.75f).sp,
        )
    }
}
