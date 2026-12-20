# DVD Conversor Pro

Aplicativo Android para conversão local de vídeos, com ferramentas de tratamento de DVD e ampliação experimental por IA usando exclusivamente **IMDN_RTC**.

> **Licença do aplicativo: GNU GPL-3.0.** Ao distribuir o APK, disponibilize também o código-fonte correspondente e os avisos/licenças das dependências, conforme a GPL-3.0.
>
> **Estado do projeto:** desenvolvimento ativo. Builds e testes automatizados são executados no GitHub Actions. A validação de qualidade, desempenho térmico, compatibilidade do delegate GPU e estabilidade em aparelhos físicos ainda é necessária.

## Plataformas e interface

- Android com interface Jetpack Compose adaptável a celulares e tablets.
- Layout responsivo para retrato, paisagem, tela dividida e janelas redimensionáveis.
- Build ARM64 (arm64-v8a); ABI x86 e ARM32 não estão incluídas.
- Alvos de teste: Redmi Pad Pro e Galaxy S23.

## Formatos e conversão

### Entrada
- VOB, MP4, MKV e MOV.

### Saída
- MP4, MKV e MOV.

### Codecs selecionáveis
- Vídeo: H.264, H.265/HEVC, MPEG-4 Part 2, VP9 e AV1.
- Áudio: AAC, MP3, AC3, Opus e FLAC.

A disponibilidade depende dos encoders incluídos no FFmpeg e da compatibilidade do contêiner. O aplicativo consulta os encoders disponíveis e valida o arquivo gerado.

## Ferramentas para DVD e vídeo

- Análise de metadados e faixas de áudio.
- Seleção de faixa de áudio e conversão de partes VOB.
- Controle de bitrate e modo VBR/CBR.
- Tratamento de matriz de cor BT.601/BT.709.
- Detecção de barras pretas e recorte manual.
- Proporções de saída 16:9 e 4:3, além de dimensões personalizadas.
- Detecção de entrelaçamento, desentrelaçamento e IVTC para fontes compatíveis.
- Progresso, FPS estimado, cancelamento e histórico de conversões.
- Verificação estrutural do arquivo final.

## HDR10 e HEVC

A dependência FFmpegKit Full GPL inclui a família de encoders GPL, incluindo **libx265**, quando presente na variante Android publicada. O modo HDR10 do aplicativo requer HEVC Main10, filtros e suporte a pixel format de 10 bits; a presença do artefato não substitui a detecção em tempo de execução. A confirmação deve ser feita no relatório do aparelho e pela inspeção do arquivo exportado (pixel format, primárias, transferência e matriz de cor).

O tone mapping SDR→HDR10 reorganiza a faixa tonal e a codificação de cor, mas não recupera detalhes de realces que não existiam na fonte SDR.

## Ampliação por IA — IMDN_RTC

O aplicativo possui **um único modelo de IA: IMDN_RTC**, executado com TensorFlow Lite.

- Checkpoint oficial: `imdn_rtc_time.tflite` (aprox. 102 KB).
- Entrada float32 NHWC: `[1,720,480,3]`.
- Saída float32 NHWC: `[1,1440,960,3]`.
- Ampliação neural nativa do checkpoint: **2x**.
- O aplicativo tenta primeiro o delegate GPU do TensorFlow Lite e usa CPU como fallback quando necessário.
- O modelo é baixado sob demanda, com revisão upstream fixada, verificação do tamanho e SHA-1 do Git blob.
- O quadro é ajustado ao tensor fixo preservando a proporção, sem esticar a imagem.

As opções de saída 3x e 4x, quando selecionadas, ampliam convencionalmente o resultado neural 2x; não são inferência neural nativa 3x/4x. Para obter a escala real do modelo, selecione 2x.

**Não há Real-ESRGAN, AnimeVideo, NCNN ou motor JNI no projeto.**

O repositório upstream disponibiliza o checkpoint, mas não contém um arquivo LICENSE explícito para os pesos. Os termos aplicáveis à redistribuição/uso do checkpoint devem ser confirmados com os autores. O APK não embute os pesos; o app baixa o arquivo diretamente da revisão upstream fixada.

## Licenciamento e dependências

- O código do DVD Conversor Pro é distribuído sob **GNU GPL versão 3**; consulte o arquivo [LICENSE](LICENSE).
- FFmpegKit Maintained Full GPL 8.1.9: dependência usada para disponibilizar encoders como `libx265`. Consulte também os avisos e termos publicados pelo projeto FFmpegKit Maintained e pelos componentes incluídos.
- Jetpack Compose / Material 3
- Kotlin Coroutines
- TensorFlow Lite 2.17.0 + GPU Delegate
- Qualcomm QNN 2.34.0

Quem redistribuir o aplicativo deve observar a GPL-3.0 e as licenças individuais das dependências, incluindo a disponibilização do código-fonte correspondente e dos avisos exigidos.

## Limites e validação

- A prévia IA e o pipeline de vídeo precisam ser testados em aparelhos reais.
- O delegate GPU depende do driver; o fallback CPU pode ser mais lento.
- O modelo foi publicado para super-resolução de imagem e sua qualidade em DVD/VOB deve ser avaliada em cenas reais, movimento, rostos, texto e granulação.
- Builds CI aprovados não substituem testes físicos de memória, temperatura, velocidade e estabilidade.
- A conversão normal permanece independente da IA.

## Compilar

- JDK 17
- Android SDK 35
- Gradle 8.9

O workflow GitHub Actions executa testes unitários, compila o APK debug e publica o artefato após sucesso.

