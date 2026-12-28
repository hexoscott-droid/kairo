# Icone oficial do KAIRO (Adaptive Icon)

Conceito: nucleo de IA com um olho digital luminoso no centro (percepcao, inteligencia, assistencia).
Paleta: azul-marinho profundo, azul eletrico, ciano luminoso. Desenho original, sem imagens de terceiros.

## Ficheiros

- `tools/generate_icon.py` – gera todos os PNG (script versionado; editar aqui e regenerar).
- `app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml` e `ic_launcher_round.xml` – adaptive icon (Android 8+).
- `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/`:
  - `ic_launcher_background.png` (108/162/216/324/432 px)
  - `ic_launcher_foreground.png` (idem)
  - `ic_launcher_monochrome.png` (idem; temas monocromaticos do Android 13+)
  - `ic_launcher.png` e `ic_launcher_round.png` (48/72/96/144/192 px; legado, Android 7 e anteriores)
- `branding/kairo_icon_1024.png` – icone mestre 1024 px.
- `branding/kairo_icon_preview.png` – previsao com mascaras de launcher e tamanhos reais.
- `AndroidManifest.xml` – `android:icon` e `android:roundIcon` (antes o projeto nao tinha icone).

## Geometria

- Canvas de 108 dp (432 px a xxxhdpi). Zona segura: circulo de 66 dp (raio 132 px).
- Foreground: olho + anel HUD. Conteudo solido verificado dentro da zona segura (0 pixeis opacos fora).
- Background: gradiente azul-marinho com brilho eletrico suave, sem elementos importantes nas bordas.

## Verificacao

- Tamanhos de todos os ficheiros verificados por densidade.
- Legibilidade: o olho continua reconhecivel a 48 px.
- Launcher real nao foi testado em emulador neste ambiente: a validacao de recursos e feita pela compilacao
  do APK no CI. Confirmacao visual final deve ser feita no telefone.
