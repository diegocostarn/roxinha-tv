@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
package com.pulso.tv.ui.pulso

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What changed in each version, newest first. Written for the viewer, not for the developer.
 * Every release adds its entry here (and in CHANGELOG.md). Portuguese, with English for other languages.
 */
private class News(val version: String, val pt: List<String>, val en: List<String>)

private val NEWS = listOf(
    News(
        "1.4.0",
        pt = listOf(
            "Aviso no topo da tela quando um canal que você segue entra ao vivo, inclusive enquanto você assiste a outro. Toque para abrir, ou deslize para cima para dispensar.",
            "Som próprio junto com o cartão, com 3 opções (Gota, Sino e Triplo). Funciona também na TV. Tudo em Configurações → Avisos.",
        ),
        en = listOf(
            "A card at the top of the screen when a channel you follow goes live, even while you watch another one. Tap to open it, or swipe up to dismiss.",
            "The app's own sound plays with the card, with 3 choices (Drop, Bell and Triple). It also works on TV. All in Settings → Notices.",
        ),
    ),
    News(
        "1.3.0",
        pt = listOf(
            "O botão de chat alterna entre sem chat, ao lado do vídeo, sobre o vídeo à esquerda e à direita.",
            "Chat sobre o vídeo com fundo cinza, para ler melhor.",
            "Tempo do chat na tela: 3, 5, 7, 10 segundos ou sempre à mostra, em Opções.",
            "Celular: arraste o mini player para o lado para fechar a live.",
        ),
        en = listOf(
            "The chat button cycles through no chat, beside the video, over it on the left and on the right.",
            "Grey backing behind the chat over the video, easier to read.",
            "Chat time on screen: 3, 5, 7, 10 seconds or always, in Options.",
            "Phone: swipe the mini player sideways to close the stream.",
        ),
    ),
    News(
        "1.2.0",
        pt = listOf(
            "Celular: o vídeo desliza para um mini player no canto inferior direito, com expandir, pausar e fechar.",
            "Chat sobre o vídeo, à esquerda ou à direita, em Opções → Posição do chat.",
            "Anúncios liberados por canal, para apoiar um streamer, em Opções → Anúncios neste canal.",
            "Esta tela de novidades.",
            "Nome do app corrigido na tela de instalação.",
        ),
        en = listOf(
            "Phone: the video slides into a mini player in the lower right corner, with expand, pause and close.",
            "Chat over the video, on the left or right, in Options → Chat position.",
            "Allow ads on one channel to support a streamer, in Options → Ads on this channel.",
            "This news screen.",
            "App name fixed on the install screen.",
        ),
    ),
    News(
        "1.1.2",
        pt = listOf("Limpeza de textos e imagens da marca antiga."),
        en = listOf("Old brand texts and images removed."),
    ),
    News(
        "1.1.0",
        pt = listOf(
            "O app agora se chama Roxinha.TV, com ícones e cores novos.",
            "Rolagem do chat corrigida.",
            "Layout para celular, na vertical e na horizontal.",
            "Novo tamanho de chat: Mínimo.",
        ),
        en = listOf(
            "The app is now called Roxinha.TV, with new icons and colors.",
            "Chat scrolling fixed.",
            "Phone layout, upright and sideways.",
            "New chat size: Minimum.",
        ),
    ),
)

/** The history over the Home. A tap outside (or Back) closes it; with a remote, up and down scroll it. */
@Composable
fun NewsCard(onClose: () -> Unit) {
    val first = remember { FocusRequester() }
    focusWhenReady(first, true, Unit)
    val portuguese = PulsoLang.current == "pt"
    Box(
        Modifier.fillMaxSize().background(Color(0xB3000000))
            .focusProperties { exit = { FocusRequester.Cancel } }
            .focusGroup()
            .pointerInput(Unit) { detectTapGestures { onClose() } },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .fillMaxHeight(0.9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Pulso.Surface)
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Novidades", color = Pulso.TextPrimary, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NEWS.forEachIndexed { index, news ->
                    // each version takes the focus, which is what scrolls the list on a TV
                    var focused by remember { mutableStateOf(false) }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .then(if (index == 0) Modifier.focusRequester(first) else Modifier)
                            .onFocusChanged { focused = it.isFocused }
                            .focusable()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (focused && !PulsoForm.touch) Pulso.SurfaceRaised else Color.Transparent)
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text("v${news.version}", color = Pulso.Yellow, fontSize = 16.sp, fontWeight = FontWeight.Bold, translate = false)
                        (if (portuguese) news.pt else news.en).forEach {
                            Text("• $it", color = Pulso.TextPrimary, fontSize = 13.sp, translate = false)
                        }
                    }
                }
            }
            PulsoPill("Fechar", height = 40.dp, modifier = Modifier.fillMaxWidth(), onClick = onClose)
        }
    }
}
