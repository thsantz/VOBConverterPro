# VOB Converter Pro

Aplicativo Android para conversão local de vídeos, com ferramentas de tratamento de DVD e ampliação experimental por IA usando NCNN/Vulkan.

> **Estado do projeto:** desenvolvimento ativo. Os builds e testes automatizados são executados no GitHub Actions. A validação de qualidade, desempenho térmico, compatibilidade de codecs e estabilidade Vulkan em aparelhos físicos ainda é necessária.

## Plataformas e interface

- Android, com interface Jetpack Compose.
- Layout adaptável: uma coluna em telas estreitas e duas colunas quando há espaço horizontal suficiente.
- Cabeçalho, margens e espaçamentos ajustados por largura disponível.
- Suporte a redimensionamento de janela no Android.
- Projeto compilado para **ARM64 (arm64-v8a)**. Não há suporte nativo incluído para ABI x86 ou ARM32 neste momento.

A interface responsiva foi preparada para celulares como Galaxy S23 e tablets Android em paisagem. A confirmação final depende de teste nos aparelhos físicos, inclusive em tela dividida e com redimensionamento.

## Formatos e conversão

### Entrada
- VOB
- MP4
- MKV
- MOV

Blu-ray não faz parte do escopo atual.

### Saída
- MP4
- MKV
- MOV

### Codecs selecionáveis
- Vídeo: H.264, H.265/HEVC, MPEG-4 Part 2, VP9 e AV1.
- Áudio: AAC, MP3, AC3, Opus e FLAC.

A disponibilidade real depende dos encoders incluídos na compilação FFmpeg e da compatibilidade do contêiner. O aplicativo consulta os encoders disponíveis e verifica o arquivo gerado; nem toda combinação de codec e contêiner é aceita.

## Ferramentas para DVD e vídeo

- Análise de metadados e faixas de áudio.
- Seleção de faixa de áudio.
- Conversão de partes VOB com detecção conservadora de sequência.
- Controle de bitrate e modo VBR/CBR.
- Tratamento de matriz de cor BT.601/BT.709.
- Detecção de barras pretas e recorte manual.
- Proporções de tela predefinidas e personalizadas.
- Detecção de entrelaçamento, desentrelaçamento e IVTC para fontes compatíveis.
- Prévia de quadro para orientar o recorte.
- Progresso, FPS estimado e cancelamento durante o processamento.
- Verificação estrutural do arquivo final e conferência da cópia para o destino escolhido.

## Ampliação experimental por IA

O motor de IA utiliza **NCNN com Vulkan** e modelos da família Real-ESRGAN:

- Real-ESRGAN x4plus, para imagens e cenas reais.
- Real-ESRGAN AnimeVideo-v3, para animação.

O processamento executa inferência em 4x e pode reduzir a imagem para a escala final selecionada: 2x, 3x ou 4x. Os perfis disponíveis são Natural/Equilibrado, Redução de ruído e Realçar detalhes.

### Limites atuais

- A resolução final de IA está limitada pela interface a até 1920×1080 em 16:9 ou 1440×1080 em 4:3; presets de 720p também estão disponíveis.
- O motor usa lotes de quadros e controla o uso de memória, mas vídeos longos podem exigir bastante espaço temporário.
- O tamanho dos tiles é escolhido com base na classe de memória do app; o motor nativo pode reduzir o tile e tentar novamente após falha de inferência.
- O diagnóstico registra recuperações automáticas da GPU.
- O suporte Vulkan depende do driver e da implementação do fabricante. Ter uma GPU Adreno não garante que todos os modelos ou tamanhos de quadro funcionem sem ajustes.
- A IA é experimental e precisa de testes visuais e de desempenho em aparelhos reais. Não é uma implementação equivalente ao Topaz Video AI.

## Modelos de IA: download e integridade

Os modelos são baixados para o armazenamento privado do aplicativo a partir de uma revisão fixada do repositório espelho `edgetools/realesrgan`. Antes de instalar, o app verifica o tamanho esperado e o hash SHA-256 dos arquivos:

- Real-ESRGAN x4plus: `realesrgan-x4plus.param` e `realesrgan-x4plus.bin`.
- AnimeVideo-v3 x4: `realesr-animevideov3-x4.param` e `realesr-animevideov3-x4.bin`.

A transferência aceita respostas HTTP com tamanho conhecido ou desconhecido, aplica limites durante o download e só promove os arquivos temporários após conferir tamanho e SHA-256. O arquivo `.param` também passa por validação estrutural NCNN.

**Nota de confiança:** os hashes estão associados aos arquivos e metadados publicados na revisão fixada do espelho compatível. Eles detectam downloads corrompidos ou arquivos diferentes dos esperados, mas não são uma assinatura digital oficial do fabricante do modelo.

## Comparação da prévia IA

A prévia de comparação oferece um controle deslizante de revelação: a imagem original fica como base e a versão processada é revelada progressivamente, permitindo avaliar detalhes sem alternar entre duas imagens. O divisor inicia no centro e pode ser movido para comparar qualquer proporção do quadro.

## Arquivos temporários e recuperação

- Ao iniciar uma nova conversão IA, o app remove workspaces `ai_video_*` com mais de 24 horas.
- Arquivos de saída temporários `ai_upscaled_*` com mais de 72 horas também podem ser removidos.
- Workspaces recentes, arquivos não relacionados e saídas recentes são preservados.
- Em falhas de inferência Vulkan, o motor tenta novamente com tiles progressivamente menores, até o limite mínimo configurado.
- A limpeza é limitada aos nomes e extensões usados pelo próprio app dentro do cache privado.

## Diagnóstico e limitações conhecidas

- Builds CI aprovados não substituem testes de conversão em aparelhos reais.
- A compatibilidade de encoders FFmpeg varia por aparelho e por combinação de contêiner.
- O processamento IA Vulkan precisa ser validado em diferentes drivers, temperaturas e tamanhos de vídeo.
- A instalação dos modelos depende de rede e espaço livre suficiente.
- Legendas bitmap de DVD ainda precisam de uma estratégia dedicada de extração/conversão.
- A interface e o processamento devem ser testados em celular, tablet, modo paisagem, retrato, tela dividida e retomada após interrupção.

## Compilar

- Android Studio
- JDK 17
- Android SDK 35
- NDK 30.0.16248370
- CMake 3.22.1

Abra o projeto no Android Studio ou execute o workflow do GitHub Actions. O workflow executa testes unitários, compila o APK debug e publica o artefato quando as etapas passam.

## Próximos passos prioritários

1. Testes reais no Galaxy S23 e no Redmi Pad Pro, em retrato e paisagem.
2. Testar codecs e contêineres em matriz de compatibilidade por aparelho.
3. Medir memória, temperatura, FPS e duração em vídeos curtos e longos.
4. Validar downloads dos modelos e inferência IA em aparelhos físicos.
5. Melhorar o fluxo de prévia IA e comparação antes/depois.
6. Documentar resultados dos testes físicos e publicar uma versão assinada para distribuição.

## Dependências principais

- Jetpack Compose / Material 3
- Kotlin Coroutines
- FFmpegKit maintained (artefato Android LGPL)
- NCNN / Vulkan
- Real-ESRGAN
