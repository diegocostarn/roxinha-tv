/*
 * Roxinha.TV — cliente Twitch não oficial para Android TV e celular.
 *
 * Versão modificada (2026) do pulso.tv — https://github.com/beetim/pulso-tv
 * Mudanças: rolagem do chat, layout para celular com janela flutuante,
 * chat de tamanho mínimo, nome, ícones e cores.
 *
 * Créditos
 * ========
 * Este aplicativo é construído sobre o motor do Xtra, o cliente Twitch para
 * Android de Andrey Asadchy, licenciado sob a GNU Affero General Public
 * License v3.0:
 *
 *     Xtra — https://github.com/andreyasadchy/xtra
 *     Copyright (C) Andrey Asadchy
 *
 * Do Xtra vem o motor de reprodução (ExoPlayer/media3, HLS de baixa latência),
 * o acesso às APIs da Twitch (GraphQL e Helix), o chat (IRC, WebSocket, EventSub,
 * PubSub), emotes de terceiros (7TV, BTTV, FFZ), seguidores, buscas e o banco
 * local (Room). Toda a interface do Pulso — Home, busca, canal, jogo, player e
 * chat — é nova, escrita em Jetpack Compose para uso com controle remoto, e não
 * reutiliza nenhuma tela do Xtra.
 *
 * Como o Xtra é AGPL-3.0, o Pulso também é: quem distribuir este aplicativo
 * precisa publicar o código-fonte e manter estes créditos.
 */

package com.pulso.tv
