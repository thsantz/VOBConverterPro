# Plano técnico: upscale por IA no Android

## Decisão de arquitetura

A integração será feita em etapas usando **NCNN + Vulkan** para executar modelos Real-ESRGAN localmente no aparelho. O FFmpeg continuará responsável por demux, extração de quadros, filtros de vídeo, áudio e montagem final. O motor de IA receberá imagens individuais e devolverá quadros ampliados; não substituirá o conversor atual.

Não será usado sharpen, Lanczos ou outro filtro convencional como se fosse IA. A opção de upscale permanece bloqueada na interface até que a inferência real esteja integrada e validada.

## Escopo inicial

- Dispositivos Android ARM64 (arm64-v8a) com suporte funcional a Vulkan.
- Modelo geral Real-ESRGAN para conteúdo de filmes e vídeos.
- Fatores 2x e 4x, sujeitos ao limite de resolução configurado pelo usuário.
- Processamento em blocos (tiles) para controlar memória GPU; reduzir o tile automaticamente em caso de falta de memória.
- Primeiro teste: processar uma imagem/quadro isolado, sem áudio ou remux.
- Segunda etapa: processar uma sequência curta e comparar dimensões, duração e estabilidade.
- Terceira etapa: pipeline completo com extração, upscale, remontagem e áudio original.

## Distribuição dos modelos

Os pesos não serão embutidos no APK inicial: isso aumentaria bastante o tamanho do aplicativo e dificultaria atualizações. O app deverá baixar o pacote de modelo sob demanda, mostrar tamanho e licença, validar SHA-256 antes de carregar e manter o arquivo em armazenamento privado. Download incompleto ou hash divergente deve ser descartado.

O pacote precisa incluir os arquivos de parâmetros e pesos NCNN correspondentes, metadados de versão, licença e hashes publicados. Não usar conversões de modelos de terceiros sem procedência verificável.

## Requisitos nativos

- Android NDK e CMake para compilar o runtime NCNN.
- Base técnica verificada: pacote oficial NCNN Android Vulkan `ncnn-20261020-android-vulkan.zip`, release `Tencent/ncnn` tag `20261020`. SHA-256 publicado pelo release: `6e0c5f9b397faf32b923de2ef6210af9bf375851869dceff06a8005331981086`. O CI baixa esse artefato por URL fixa, valida o SHA-256 e verifica a presença dos headers e da biblioteca estática ARM64. A ligação ao target JNI ainda é uma etapa separada.
- O release público do executável `Real-ESRGAN-ncnn-vulkan` está na versão `v0.2.0` (2022) e não publica um pacote Android pronto. Portanto, não copiar um executável desktop nem presumir compatibilidade binária: integrar os fontes C++ do projeto como biblioteca JNI e vinculá-los ao pacote Android NCNN escolhido.
- O projeto `Real-ESRGAN-ncnn-vulkan` declara licença MIT; a implementação deverá preservar os avisos de copyright/licença do código incorporado. A licença e a origem dos pesos do modelo devem ser verificadas separadamente antes de distribuir o modelo.
- Vulkan habilitado no build e verificado em runtime.
- Biblioteca nativa isolada em módulo JNI, sem bloquear a thread principal.
- ABI inicial: arm64-v8a. Outras ABIs só serão adicionadas depois de validar binários e desempenho.
- A inicialização deve detectar ausência de Vulkan, driver incompatível ou modelo inválido e retornar erro explicativo sem afetar a conversão normal.

## Estado da implementação (29/11/2026)

- [x] Ponte Kotlin/JNI criada para o módulo nativo.
- [x] Projeto CMake configurado e incluído no build Android.
- [x] CI configurado para instalar NDK `27.2.12479018` e CMake `3.22.1`.
- [x] Rotina nativa consulta o loader Vulkan, cria uma instância e enumera os dispositivos físicos.
- [x] Diagnóstico ampliado: identifica filas de computação/gráficas, tipo de GPU, limite de textura, memória local anunciada e limites básicos de compute.
- [ ] Confirmar CI do build com o diagnóstico ampliado.
- [ ] Testar a consulta Vulkan em aparelho Android físico.
- [ ] Integrar o runtime NCNN e a implementação Real-ESRGAN JNI; a rotina atual ainda não executa inferência nem amplia imagens.

A tela de upscale agora tem o botão **Verificar compatibilidade Vulkan**. O resultado serve apenas como diagnóstico preliminar: detectar uma GPU Vulkan não garante que o driver tenha memória/desempenho suficientes nem que o Real-ESRGAN esteja funcional. O seletor de IA continua bloqueando a conversão até a integração real.


## Análise da integração Real-ESRGAN (29/11/2026)

A inspeção dos fontes upstream confirmou que o projeto separa o núcleo reutilizável `RealESRGAN` (`src/realesrgan.h/.cpp`) do executável de linha de comando (`src/main.cpp`). A classe recebe `ncnn::Mat`, carrega os arquivos `.param/.bin` do modelo e processa um quadro em memória; isso permite criar uma API JNI sem depender de caminhos de arquivos de imagem ou do executável desktop.

Ponto importante para o build Android: `realesrgan.cpp` inclui cabeçalhos SPIR-V gerados a partir dos shaders GLSL (`realesrgan_preproc`, `realesrgan_postproc` e variantes TTA/FP16/INT8). O CMake upstream gera esses cabeçalhos com `glslangValidator`. Portanto, não basta adicionar somente `realesrgan.cpp` e apontar para `libncnn.so`: o build precisa gerar os shaders compatíveis e compilar o núcleo com as opções corretas. O executável `main.cpp` também inclui dependências de CLI, filesystem e codecs de imagem que não serão necessárias na ponte JNI.

Estratégia de integração adotada:
1. Usar o SDK Android Vulkan oficial do NCNN, validando SHA-256 e ABI do artefato antes de extrair.
2. Compilar os shaders específicos do Real-ESRGAN no CI e incluir os headers gerados no target nativo.
3. Criar uma classe JNI própria que receba buffers RGBA/RGB e dimensões, inicialize o dispositivo NCNN e mantenha uma instância do modelo carregada durante a sessão.
4. Fazer o primeiro teste de inferência com um único quadro em memória; somente depois conectar os arquivos temporários e o pipeline FFmpeg.
5. Conferir os códigos de retorno de carregamento e processamento; nunca considerar um quadro ampliado válido sem validar dimensões e conteúdo da saída.

O upstream Real-ESRGAN-ncnn-vulkan usa licença MIT e incorpora avisos de terceiros, incluindo realsr-ncnn-vulkan; os avisos precisam acompanhar qualquer código incorporado. A licença dos pesos do modelo permanece uma verificação independente.

### Estado atualizado do diagnóstico Vulkan
A rotina JNI agora também consulta filas de computação e gráficas, tipo de dispositivo, memória local anunciada e limites básicos de compute. Isso melhora o diagnóstico inicial, mas não equivale a testar criação de dispositivo NCNN, alocação de buffers ou inferência de modelo.

## Pipeline de vídeo planejado

1. Inspecionar resolução, FPS, SAR/DAR, duração e espaço livre.
2. Aplicar IVTC/desentrelaçamento antes do upscale, quando indicado pela análise atual.
3. Extrair quadros em formato intermediário sem perdas e manter timestamps/ordem.
4. Executar inferência em lotes pequenos, com tiles e controle de memória.
5. Verificar que nenhum quadro foi perdido e que dimensões são consistentes.
6. Remontar o vídeo com FPS/timestamps originais e preservar a faixa de áudio original.
7. Aplicar a resolução final solicitada somente se ela não reduzir inadvertidamente o resultado do upscale.
8. Validar duração, sincronismo, codec, resolução e presença de áudio antes de exportar.

## Proteções de desempenho

O upscale é muito mais pesado que a conversão H.264 comum. A implementação deverá:
- Exibir progresso separado para extração, inferência e montagem.
- Permitir cancelamento e limpar quadros temporários.
- Verificar espaço livre antes de iniciar e durante a geração de quadros.
- Usar tiles menores em aparelhos com pouca memória GPU.
- Pausar ou abortar com mensagem clara em caso de aquecimento/erro de GPU, quando a plataforma permitir detectar a condição.
- Não prometer tempo estimado preciso até obter medições reais por aparelho.

## Limitações da primeira versão

A primeira integração será Vulkan/ARM64. Não será anunciado fallback CPU até existir e ser testada uma implementação CPU independente; o executável oficial Real-ESRGAN NCNN Vulkan não deve ser tratado como prova de fallback CPU. Se Vulkan não estiver disponível, o usuário poderá continuar usando todas as funções normais do conversor, apenas sem IA.

## Critérios para liberar a opção no aplicativo

- [ ] Compilação nativa Android ARM64 reproduzível no CI.
- [ ] Licenças e hashes dos modelos documentados.
- [ ] Detecção de Vulkan testada em aparelho físico.
- [ ] Teste de um quadro com saída maior e imagem decodificável.
- [ ] Teste de tiles em quadro DVD 720x480 e saída 2x/4x.
- [ ] Teste de sequência com quantidade de quadros preservada.
- [ ] Teste de vídeo com áudio e sincronismo.
- [ ] Cancelamento e limpeza de temporários validados.
- [ ] Conversão sem IA continua funcionando em aparelhos sem Vulkan.

Até todos os critérios relevantes passarem, a opção da interface deve continuar identificada como "em desenvolvimento" e bloquear a conversão quando selecionada.

## Integração inicial do NCNN no módulo Android (29/11/2026)

O CI agora extrai o pacote oficial NCNN Android Vulkan com SHA-256 fixado e coloca somente a pasta ARM64 no diretório temporário de terceiros do módulo CMake (app/src/main/cpp/third_party/ncnn/arm64-v8a). Esse conteúdo não é versionado no Git; é baixado e verificado durante a compilação.

O CMake procura o pacote de configuração fornecido pelo próprio SDK e vincula o target NCNN ao módulo JNI quando a ABI é ARM64 e o SDK está presente. Outras ABIs continuam compilando o diagnóstico Vulkan sem declarar suporte NCNN. A ponte JNI expõe uma consulta separada de GPUs enumeradas pelo NCNN (ncnn::get_gpu_count()).

Essa consulta é apenas uma prova de vínculo e enumeração do runtime NCNN. Não carrega pesos, não executa Real-ESRGAN e não comprova que um modelo possa inferir com sucesso. O próximo gate é validar o link ARM64 no CI; depois, implementar uma sessão NCNN com modelo e teste de quadro real.

## Núcleo Real-ESRGAN incorporado (29/11/2026)

Foi incorporado ao repositório o núcleo C++ RealESRGAN e os quatro shaders Vulkan do projeto upstream, fixados no commit 37026f49824c5cf84062e7c6a5dd71445dcf610f do repositório xinntao/Real-ESRGAN-ncnn-vulkan (licença MIT). O executável CLI, codecs de imagem e dependências desktop não foram incorporados.

O CMake prepara as 12 variantes SPIR-V esperadas pelo núcleo (4 shaders × padrão/fp16/int8) usando glslangValidator instalado no runner do CI. Os headers gerados são artefatos temporários do build, não arquivos gerados manualmente. O alvo realesrgan_core é compilado e ligado ao módulo JNI quando o SDK NCNN ARM64 está disponível.

Estado funcional: isso comprova apenas preparação/compilação do núcleo, se o CI passar. Ainda não existe uma API JNI que carregue pesos nem que chame RealESRGAN::process; não há inferência disponível no app. A integração futura precisa validar retorno de load_param/load_model, inicialização Vulkan e dimensões/bytes de uma saída 4x. A origem/licença dos arquivos de pesos será verificada antes de distribuí-los com o APK.

## API JNI de frame e importação de modelo

Foi adicionada uma API JNI de sessão para Android ARM64:
- `nativeInit(paramPath, modelPath, tileSize)`: cria a instância Vulkan/NCNN, seleciona a GPU 0 e carrega o par NCNN `.param`/`.bin`.
- `nativeUpscaleRgb(inputRgb, width, height)`: recebe RGB24 e solicita saída 4x em RGB24.
- `nativeLastError()` e `nativeShutdown()` fornecem diagnóstico e liberação dos recursos.

A tela de upscale permite selecionar o par de arquivos local, copia os arquivos para cache privado (limite de 512 MB por arquivo) e oferece um teste com frame sintético 64×64. O teste só informa sucesso se a inferência retornar exatamente 256×256 RGB. Os arquivos precisam pertencer ao mesmo modelo NCNN; não são empacotados no APK. A API processa um frame isolado, ainda não está ligada à extração/recomposição do vídeo.

Limites de memória no JNI: entrada RGB até 64 MiB e saída até 512 MiB; dimensões máximas de entrada 8192×8192. O fator desta API é fixo em 4x. O uso real em vídeo precisa de limites adaptativos de tile, cancelamento e testes em aparelho físico.
