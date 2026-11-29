# VOB Converter Pro

Aplicativo Android para converter arquivos VOB de DVD em MP4/H.264, com bitrate selecionável, modos de tratamento de cadência e opção planejada de upscale por IA.

## Estado atual
A interface Android em Jetpack Compose inclui seletor de arquivos, presets de bitrate, modos de FPS/IVTC/desentrelaçamento e controles de upscale por IA (2x e 4x). O projeto agora declara a dependência Android do FFmpegKit mantido pela comunidade (linha 8.1.9, artefato LGPL). **A execução real de conversão ainda não está conectada à interface nem validada em aparelho**; isso será feito em etapas, incluindo teste de codecs e encoder H.264 disponível no dispositivo.

## Recursos de interface
- Seleção de arquivo VOB pelo seletor de documentos Android.
- Bitrates predefinidos de 2 a 16 Mbps e valor personalizado.
- Manter FPS, IVTC 23,976 FPS e desentrelaçamento.
- Opção de upscale por IA com fatores 2x e 4x.

## Upscale por IA — implementação planejada
O objetivo é oferecer um modelo leve de super-resolução executado localmente, com aceleração por GPU quando suportada e fallback por CPU. A integração deverá avaliar modelos compactos de super-resolução (por exemplo, uma variante móvel baseada em Real-ESRGAN/NCNN ou TFLite), consumo de memória, desempenho e compatibilidade de dispositivos. O modelo e seus pesos precisam ser incluídos/licenciados corretamente antes de ativar processamento real.

O upscale deve preservar proporção de aspecto e corrigir a geometria anamórfica do DVD antes ou durante a ampliação. 2x será o padrão recomendado; 4x poderá consumir bastante memória e tempo. IA não recupera detalhes que não existem na fonte e pode criar artefatos.

## Modos de vídeo planejados
- **Preservar FPS:** manter a cadência original.
- **IVTC 23,976:** para NTSC telecinado, casar campos e descartar quadros repetidos. Cadeia de referência: `fieldmatch=order=auto:combmatch=full,decimate`; validar cadência e conteúdo misto.
- **Desentrelaçar:** para conteúdo realmente entrelaçado, usar filtro como `bwdif` ou `yadif`, sem forçar 23,976 FPS.

Não aplicar IVTC indiscriminadamente: DVDs PAL 25 fps e NTSC entrelaçado verdadeiro exigem tratamento diferente.

## Saída planejada
- Contêiner MP4.
- Vídeo H.264/AVC, pixel format yuv420p.
- Áudio AAC com sincronização preservada.
- Bitrate configurável em kbps.
- Seleção de faixa de áudio e legendas como etapa posterior.

## Motor FFmpeg
- Dependência: `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` (artefato LGPL, sem os componentes GPL/x264).
- Projeto de origem independente: [ffmpegkit-maintained/ffmpeg](https://github.com/ffmpegkit-maintained/ffmpeg). Não é afiliado ao autor original do FFmpegKit.
- O encoder H.264 será selecionado conforme disponibilidade real (MediaCodec/encoder habilitado); não presumir que `libx264` esteja presente no artefato LGPL.
- Antes de disponibilizar conversão, validar leitura de VOB, áudio, proporção anamórfica, cancelamento e saída MP4 em dispositivos físicos.

## Build
Abra o projeto no Android Studio (JDK 17, Android SDK 35) e sincronize o Gradle. O workflow do GitHub Actions gera um APK debug quando o build passa.
