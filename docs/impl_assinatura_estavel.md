# Assinatura estavel do APK

## Problema

O APK de depuracao era assinado com a chave de depuracao temporaria de cada maquina do CI.
Cada build tinha uma assinatura diferente, e o Android recusa instalar uma atualizacao assinada
com outra chave. Resultado: era preciso desinstalar a app, e os dados locais (memoria, etc.) perdiam-se.

## Solucao

1. **Chave fixa** (`KAIRO_KEYSTORE_B64` e restantes segredos do GitHub). A chave nunca entra no repositorio.
2. **Gradle** (`app/build.gradle.kts`): se a chave estiver disponivel, o build `debug` usa-a.
3. **versionCode** = numero da execucao do CI (`GITHUB_RUN_NUMBER`). Cada build e superior ao anterior,
   requisito do Android para atualizar.
4. **CI**: decodifica a chave, assina, e mostra o SHA-256 do certificado no resumo da execucao.
   Se o SHA-256 for o mesmo em todas as builds, a assinatura esta estavel.

## Configuracao (uma vez)

Num computador com `gh` autenticado, JDK instalado e permissao de administracao do repositorio:

```
bash tools/create_signing_key.sh hexoscott-droid/kairo
```

O script cria a chave em `~/kairo-signing/` (fora do repositorio) e grava 4 segredos:
`KAIRO_KEYSTORE_B64`, `KAIRO_KEYSTORE_PASSWORD`, `KAIRO_KEY_ALIAS`, `KAIRO_KEY_PASSWORD`.

**Faca uma copia de seguranca de `~/kairo-signing/`.** Sem a chave, nao e possivel atualizar a app
sem desinstalar. A pasta esta excluida do Git (`.gitignore`).

## Primeira instalacao com a nova chave

O telefone tem a app assinada com a chave antiga (depuracao temporaria). A primeira instalacao
com a chave nova exige desinstalar a versao antiga, uma vez. Os dados dessa versao perdem-se nesse passo.
A partir dai, as atualizacoes instalam por cima e os dados mantem-se.

## Sem os segredos

O CI continua a compilar, mas assina com a chave temporaria e mostra um aviso no resumo.
