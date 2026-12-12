package com.pulso.tv.ui.pulso

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

/** A phone held upright. */
@Composable
fun isPhonePortrait(): Boolean = PulsoForm.touch && LocalConfiguration.current.screenWidthDp < 600

/** TV: a fixed number of columns. Phone: one list upright, as many cards as fit sideways. */
@Composable
fun pulsoCells(tvColumns: Int): GridCells = when {
    !PulsoForm.touch -> GridCells.Fixed(tvColumns)
    isPhonePortrait() -> GridCells.Fixed(1)
    else -> GridCells.Adaptive(Pulso.Dp.cardWidth)
}

/** Space between grid cells. */
val pulsoGridGap get() = if (PulsoForm.touch) 10.dp else 24.dp

/** List row used upright: thumbnail on the left, texts on the right. */
@Composable
fun PhoneCardRow(
    thumb: String?,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    live: Boolean = false,
    badge: String? = null,
    translateSubtitle: Boolean = true,
    onClick: () -> Unit,
) {
    val latestClick by rememberUpdatedState(onClick)
    Row(
        // a fixed width also works inside horizontal lists; narrower parents still clamp it
        modifier.width((LocalConfiguration.current.screenWidthDp - 28).dp).pointerInput(Unit) { detectTapGestures { latestClick() } },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp)).background(Pulso.Surface)
        ) {
            if (!thumb.isNullOrBlank()) {
                AsyncImage(model = thumb, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            if (live) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(4.dp).clip(RoundedCornerShape(3.dp))
                        .background(Pulso.Live).padding(horizontal = 4.dp, vertical = 1.dp)
                ) { Text("AO VIVO", color = androidx.compose.ui.graphics.Color.White, fontSize = 9.sp, fontWeight = FontWeight.Bold) }
            }
            if (!badge.isNullOrBlank()) PulsoChip(badge, Modifier.align(Alignment.BottomStart).padding(4.dp))
        }
        Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title, color = Pulso.TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, translate = false,
            )
            Text(
                subtitle, color = Pulso.TextSecondary, fontSize = 12.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis, translate = translateSubtitle,
            )
        }
    }
}

/** Bottom navigation of the phone Home. */
@Composable
fun PhoneNavBar(onHome: () -> Unit, onSearch: () -> Unit, onFollowed: () -> Unit, onProfile: () -> Unit) {
    Row(Modifier.fillMaxWidth().background(Pulso.Surface).padding(vertical = 4.dp)) {
        listOf(
            "Início" to onHome,
            "Buscar" to onSearch,
            "Seguindo" to onFollowed,
            "Perfil" to onProfile,
        ).forEach { (label, action) ->
            val latest by rememberUpdatedState(action)
            Box(
                Modifier.weight(1f).pointerInput(label) { detectTapGestures { latest() } }.padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = Pulso.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

/** Opens a link (used by the login screen: a phone cannot scan its own QR code). */
@Composable
fun OpenInBrowserPill(url: String) {
    val context = LocalContext.current
    PulsoPill("Abrir no navegador", primary = true, height = 44.dp) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))) }
    }
}
