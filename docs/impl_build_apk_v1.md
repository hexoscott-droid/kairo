# Build do APK v1.0 — primeiro funcional

**Data:** primeira compilação bem-sucedida
**APK:** app/build/outputs/apk/debug/app-debug.apk
**Dispositivo de teste:** Samsung Galaxy A14 5G (SM-A145F)

## O que foi feito

- Criados os ficheiros Gradle (raiz + app), Manifest, MainActivity e recursos.
- Copiado o cérebro Python (prototype/brain/*) para app/src/main/python/kairo_brain/.
- Ajustados os imports do cérebro para imports relativos (pacote).
- Adicionada função `handle_for_android(text) -> dict` no pipeline.py (bridge Kotlin ↔ Python).
- Integrado Chaquopy para embutir Python 3.11 no APK.
- Compilado APK debug com `./gradlew assembleDebug`.
- Instalado e testado no telefone: 10/10 respostas esperadas.

## Ficheiros criados

### Gradle (raiz)
- settings.gradle.kts
- build.gradle.kts
- gradle.properties
- gradle/wrapper/gradle-wrapper.properties
- gradlew, gradlew.bat, gradle/wrapper/gradle-wrapper.jar

### App (Kotlin + recursos)
- app/build.gradle.kts (com Chaquopy + ndk.abiFilters)
- app/src/main/AndroidManifest.xml
- app/src/main/java/com/kairo/android/MainActivity.kt
- app/src/main/res/layout/activity_main.xml
- app/src/main/res/values/strings.xml
- app/src/main/res/values/themes.xml

### Cérebro Python (dentro do APK)
- app/src/main/python/kairo_brain/__init__.py
- app/src/main/python/kairo_brain/contract.py
- app/src/main/python/kairo_brain/personality.py
- app/src/main/python/kairo_brain/context.py
- app/src/main/python/kairo_brain/classifier.py
- app/src/main/python/kairo_brain/generator.py
- app/src/main/python/kairo_brain/pipeline.py (com handle_for_android)

## Alteracoes ao cerebro ao portar

- Imports absolutos -> relativos:
  - `from contract import` -> `from .contract import`
  - `from classifier import` -> `from .classifier import`
  - `import personality as P` -> `from . import personality as P`
- Adicionada funcao `handle_for_android(text) -> dict`:
  - Cria pipeline singleton (persiste contexto entre chamadas)
  - Devolve {"kind": output_kind, "text": valor textual}
- Resto do codigo ficou identico (logica offline intacta).

## Configuracao tecnica

| Item | Valor |
|------|-------|
| Java | OpenJDK 21 |
| Gradle | 8.9 |
| Android Gradle Plugin | 8.5.2 |
| Kotlin | 1.9.23 |
| Chaquopy | 16.0.0 |
| Python (dentro do APK) | 3.11 |
| compileSdk / targetSdk | detectado do SDK local |
| minSdk | 24 |
| ABI | arm64-v8a |
| Application ID | com.kairo.android |

## Avisos durante o build (nao bloqueantes)

- "Python version 3.11 may have fewer packages available" — sem pacotes externos usados, ok.
- "Unable to strip the following libraries" — normal sem NDK; libs empacotadas como estao.
- "Caught exception: Already watching path" — bug conhecido do Chaquopy 16.0.0, ignoravel.
- Deprecation warnings Gradle 9.0 — corrigir quando atualizar Gradle.

## Problemas resolvidos durante o setup

1. "Temporary failure in name resolution" — DNS instavel; resolvido com retry.
2. "Chaquopy requires ndk.abiFilters" — adicionado bloco ndk { abiFilters } em app/build.gradle.kts.
3. "./gradlew: no such file" — wrapper regenerado com `gradle wrapper --gradle-version 8.9`.

## Testes validados no telefone

| Input | Output esperado | Estado |
|-------|-----------------|--------|
| abre o WhatsApp | [SPEAK_AND_ACT] A abrir WhatsApp. | OK |
| fecha o YouTube | [SPEAK_AND_ACT] A fechar YouTube. | OK |
| liga o Joao | [SPEAK_AND_ACT] A ligar a Joao, Senhor. | OK |
| que horas sao | [SPEAK] Nao tenho acesso a essa informacao, Senhor. | OK |
| ola | [SPEAK] Aqui estou, Senhor. | OK |
| lembra-te que gosto de cafe | [SPEAK] Anotado, Senhor. | OK |
| pesquisa gatos | [SPEAK] Pesquisa offline ainda nao disponivel, Senhor. | OK |
| compra-me um bilhete | [REFUSE] Isso esta fora do meu alcance, Senhor. | OK |
| xyzabc | [REFUSE] Nao consegui perceber, Senhor. | OK |
| (vazio) | [REFUSE] Nao consegui perceber, Senhor. | OK |

## Notas para a proxima fase

- O cerebro funciona offline. Voz (STT/TTS) ainda nao esta integrada.
- MainActivity e texto puro. UI minimalista para validar a integracao.
- O contexto persiste entre chamadas (singleton _PIPELINE).
- Proxima fase: Sistema de Voz (STT + TTS + wake word, todos offline).
- O APK tem ~50 MB por causa do Python runtime (Chaquopy).
  Considerar port para Kotlin em v1.1 para reduzir tamanho.

## Alteracoes

- v1.0 (inicial): primeiro build funcional no telefone.
