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

## Modelos de IA: instalação e validação

Os modelos são baixados para o armazenamento privado do aplicativo. O instalador:
- aceita downloads com tamanho HTTP conhecido ou desconhecido;
- aplica limites máximos de tamanho durante a transferência;
- verifica espaço livre, arquivo não vazio e integridade básica do par NCNN;
- usa arquivo temporário e substituição após a transferência;
- tenta novamente em falhas transitórias de rede.

A validação do arquivo `.param` é estrutural, não uma verificação criptográfica de origem. O carregamento pelo NCNN é a validação final do modelo. Ainda é recomendável adicionar hashes SHA-256 oficiais/versionados para cada modelo, assim que as referências confiáveis forem fixadas.

## Diagnóstico e limitações conhecidas

- Builds CI aprovados não substituem testes de conversão em aparelhos reais.
- A compatibilidade de encoders FFmpeg varia por aparelho e por combinação de contêiner.
- O processamento IA Vulkan precisa ser validado em diferentes drivers, temperaturas e tamanhos de vídeo.
- A instalação dos modelos depende de rede e espaço livre suficiente.
- A validação atual do modelo não substitui checksum oficial.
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
2. Fixar hashes SHA-256 oficiais dos modelos e versões das fontes de download.
3. Testar codecs e contêineres em matriz de compatibilidade por aparelho.
4. Medir memória, temperatura, FPS e duração em vídeos curtos e longos.
5. Reforçar limpeza e recuperação de arquivos temporários após cancelamento ou encerramento inesperado.
6. Melhorar o fluxo de prévia IA e comparação antes/depois.
7. Documentar resultados dos testes físicos e publicar uma versão assinada para distribuição.

## Dependências principais

- Jetpack Compose / Material 3
- Kotlin Coroutines
- FFmpegKit maintained (artefato Android LGPL)
- NCNN / Vulkan
- Real-ESRGAN
