# Assinatura estavel do APK

## Problema

O APK de depuracao era assinado com a chave temporaria de cada maquina do CI. Cada build tinha
uma assinatura diferente; o Android recusa atualizar com outra chave, e era preciso desinstalar
(perdendo dados locais, como a memoria do KAIRO).

## Solucao (sem configuracao manual)

- **Chave fixa no repositorio:** `app/keystore/kairo-release.p12` (PKCS12, alias `kairo`,
  certificado valido ate 2054). O build `debug` assina sempre com ela.
- **versionCode = numero da execucao do CI** (`GITHUB_RUN_NUMBER`): cada build e superior ao anterior.
- **CI:** mostra o SHA-256 do certificado no resumo da execucao. Deve ser o mesmo em todas as builds.
- **Opcional:** `KAIRO_KEYSTORE_PATH`, `KAIRO_KEYSTORE_PASSWORD`, `KAIRO_KEY_ALIAS`, `KAIRO_KEY_PASSWORD`
  substituem a chave, se quiser usar outra no futuro.

## Riscos

O repositorio e publico, por isso a chave esta visivel a qualquer pessoa. Quem tiver a chave pode
assinar APK com a mesma identidade. A alternativa mais segura e tornar o repositorio privado,
ou guardar a chave apenas em segredos do GitHub (ver historico do documento).

## Primeira instalacao com esta chave

A versao antiga do telefone foi assinada com outra chave. A primeira instalacao com esta chave
exige desinstalar a versao antiga, uma vez (os dados locais dessa versao perdem-se). Depois disso,
as atualizacoes instalam por cima e os dados mantem-se.
