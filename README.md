# Roxinha.TV

Cliente **não oficial** da Twitch para Android TV e celular, sem vínculo com a Twitch.

## Origem e créditos

Versão modificada (2026) do [pulso.tv](https://github.com/beetim/pulso-tv), que por sua vez é construído
sobre o motor do [Xtra](https://github.com/andreyasadchy/xtra), de Andrey Asadchy.

## O que mudou em relação ao pulso.tv

- Correção da rolagem do chat.
- Layout para celular (vertical e horizontal) com picture-in-picture.
- Tamanho de chat "Mínimo".
- Novo nome, ícones e cores.

## Compilar

Precisa de JDK 21 e do SDK do Android. Crie a chave `app/debug-keystore.jks` (alias `debug`, senha `123456`)
ou configure um `keystore.properties`, e rode `./gradlew assembleRelease`.

## Atualizações

Defina `pulso.githubRepo=usuario/repositorio` em `gradle.properties`. O app procura a última *release*
com a tag `vX.Y.Z` e o arquivo `Roxinha.apk`.

## Licença

[GNU AGPL-3.0](LICENSE). Quem distribuir o app precisa publicar o código-fonte e manter os créditos.
