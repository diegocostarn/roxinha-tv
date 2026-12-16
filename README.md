# Roxinha.TV

Cliente **não oficial** da Twitch para Android TV e celular, sem vínculo com a Twitch.

## Origem e créditos

Versão modificada (2026) do [pulso.tv](https://github.com/beetim/pulso-tv), que por sua vez é construído
sobre o motor do [Xtra](https://github.com/andreyasadchy/xtra), de Andrey Asadchy.

## O que mudou em relação ao pulso.tv

Resumo das novidades. O histórico completo, versão por versão, está em [CHANGELOG.md](CHANGELOG.md) e na tela **Novidades**, dentro do app (Perfil → Novidades).

### Celular
- **Layout próprio para celular**, na vertical e na horizontal. Na vertical o chat fica abaixo do vídeo; na horizontal ele fica ao lado, como no app oficial.
- **Mini player no canto inferior direito.** Ao deslizar o vídeo para baixo ou apertar voltar, a live continua em uma janela pequena enquanto você navega pelo app. A janela tem botões para expandir, pausar e fechar.
- **Arraste o mini player para o lado** para fechar a janela e encerrar a live.
- **Picture-in-picture** do sistema ao apertar o botão Home.

### Chat
- **Rolagem corrigida:** o chat agora acompanha as mensagens novas.
- **Tamanho "Mínimo"**, além de Pequeno, Médio e Grande.
- **Chat sobre o vídeo**, à esquerda ou à direita, com até 3 mensagens e fundo cinza levemente transparente para facilitar a leitura.
- **Tempo do chat na tela:** 3, 5, 7 ou 10 segundos, ou sempre à mostra (em Opções → Tempo do chat na tela).
- **Um só botão de chat** alterna entre: sem chat → ao lado do vídeo → sobre o vídeo à esquerda → sobre o vídeo à direita.

### Anúncios
- **Liberar anúncios por canal**, para apoiar um streamer: em Opções (três pontinhos) → Anúncios neste canal → Liberados. A escolha fica salva para cada canal.
- Em canais em que você é inscrito e quer a identificação da sub, use essa mesma opção.

### Avisos de live
- **Cartão no topo da tela** quando um canal que você segue entra ao vivo, inclusive enquanto você assiste a outro canal. Mostra o nome, o jogo e o título. Toque para abrir a live ou deslize para cima para dispensar.
- O app confere a lista de canais seguidos **a cada 1 minuto**, enquanto está aberto. O aviso aparece dentro do app, não como notificação do Android.
- **Som próprio** junto com o cartão, com 3 opções: **Gota**, **Sino** e **Triplo**. Toca também na TV, pelo volume de mídia.
- Em **Configurações → Avisos** dá para ligar ou desligar o cartão e o som, e escolher o tipo de som (ao escolher, o som toca para você ouvir).
- Nos 11 idiomas do app.

### Novidades e atualização
- **Tela "Novidades"** no Perfil, logo abaixo de "Verificar atualizações", com o histórico das versões.
- **Atualizador próprio:** Perfil → Verificar atualizações → Atualizar agora, direto das releases deste repositório.

### Marca
- Novo nome, **Roxinha.TV**, com ícones e cores em roxo, em referência à Twitch.
- Nome correto na tela de instalação, sem restos da marca antiga.

## Compilar

Precisa de JDK 21 e do SDK do Android. Crie a chave `app/debug-keystore.jks` (alias `debug`, senha `123456`)
ou configure um `keystore.properties`, e rode `./gradlew assembleRelease`.

## Atualizações

Defina `pulso.githubRepo=usuario/repositorio` em `gradle.properties`. O app procura a última *release*
com a tag `vX.Y.Z` e o arquivo `Roxinha.apk`.

## Licença

[GNU AGPL-3.0](LICENSE). Quem distribuir o app precisa publicar o código-fonte e manter os créditos.
