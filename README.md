# VOB Converter Pro

Aplicativo Android para converter arquivos VOB de DVD em MP4/H.264, com bitrate selecionável e modos de tratamento de cadência.

## Estado atual
Primeira estrutura Android criada: interface Jetpack Compose, seletor de arquivos, presets de bitrate e seleção dos modos de FPS. **A conversão real ainda não está implementada**; o botão valida as opções e informa que o motor FFmpeg será integrado em uma etapa seguinte.

## Modos de vídeo planejados
- **Preservar FPS:** manter a cadência original.
- **IVTC 23,976:** detectar telecine NTSC, casar campos e descartar quadros repetidos. A cadeia de referência é `fieldmatch=order=auto:combmatch=full,decimate`; usar fallback de desentrelaçamento somente quando necessário e validado.
- **Desentrelaçar:** para conteúdo realmente entrelaçado, usar um filtro como `bwdif`/ `yadif`, sem forçar 23,976 FPS.

Não aplicar IVTC indiscriminadamente: DVDs PAL 25 fps e conteúdo NTSC entrelaçado verdadeiro exigem tratamento diferente.

## Saída planejada
- Contêiner MP4
- Vídeo H.264/AVC, pixel format yuv420p
- Áudio AAC com sincronização preservada
- Bitrate configurável em kbps
- Seleção de faixa de áudio e legendas como etapa posterior

## Build
Abra o projeto no Android Studio (JDK 17, Android SDK 35) e sincronize o Gradle.
