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


## Catálogo de restauração avançada (29/11/2026)

O objetivo do catálogo é oferecer escolhas por tipo de defeito, em vez de um único botão genérico. Os nomes abaixo descrevem tecnologias/modelos de terceiros; não são equivalentes oficiais aos modelos Topaz e não devem ser anunciados como tal.

### Perfis planejados

| Perfil no aplicativo | Tecnologia candidata | Uso pretendido | Situação |
|---|---|---|---|
| Geral 4x | Real-ESRGAN x4plus (NCNN) | Filmes, cenas reais e fontes DVD comprimidas | Primeira integração; validar download, licença dos pesos e inferência física |
| Animação | Real-ESRGAN anime 6B (NCNN) | Desenhos/anime estáticos ou sequências simples | Próximo modelo NCNN candidato; precisa validar par de pesos e arquitetura |
| Animação em vídeo | Real-ESRGAN AnimeVideo-v3 | Redução de flicker e restauração de animação em sequência | Investigar suporte NCNN e custo por quadro antes de oferecer |
| Restauração temporal avançada | RealBasicVSR / BasicVSR++ | Usar informação de quadros vizinhos para reduzir inconsistência temporal e recuperar vídeo degradado | Pesquisa de arquitetura; não é plug-and-play no runtime NCNN atual |
| Recuperação facial opcional | GFPGAN ou alternativa com licença compatível | Melhorar rostos em material muito degradado | Etapa opcional e conservadora; nunca substituir rostos sem aviso |

### Por que um modelo temporal é importante

O Real-ESRGAN x4plus processa quadros individualmente. Isso pode melhorar detalhes, mas pequenas diferenças entre quadros podem produzir cintilação (flicker). Para um resultado de classe superior em vídeo, a evolução prioritária é um modelo temporal como RealBasicVSR ou BasicVSR++, que usa informação de vários quadros. O BasicSR reúne implementações de restauração de imagem e vídeo e é publicado sob Apache-2.0; RealBasicVSR é um projeto de super-resolução de vídeo do mundo real. Isso não significa que seus checkpoints estejam automaticamente liberados para redistribuição ou que possam ser executados diretamente pelo NCNN: arquitetura, dependências, conversão/exportação, precisão e licença de cada peso precisam ser verificadas individualmente.

Referências técnicas:
- BasicSR: https://github.com/XPixelGroup/BasicSR
- RealBasicVSR: https://github.com/ckkelvinchan/RealBasicVSR
- Real-ESRGAN: https://github.com/xinntao/Real-ESRGAN

### Preparação do motor para fatores variáveis (29/11/2026)

A ponte Kotlin/JNI deixou de assumir que toda sessão produz 4x:
- A inicialização aceita fator 2x, 3x ou 4x e rejeita valores fora desse conjunto.
- A escala escolhida é aplicada à instância RealESRGAN e aos cálculos dos buffers de saída.
- O teste sintético calcula a dimensão esperada com base na escala ativa.
- O instalador atual continua fornecendo apenas o modelo geral x4plus. A existência de uma API 2x/3x não significa que esse modelo tenha pesos ou arquitetura para essas escalas.
- Cada novo perfil deverá instalar o par NCNN específico da arquitetura e da escala correspondentes; não é permitido reutilizar pesos x4 em uma sessão x2/x3.

### Regras de segurança e qualidade do catálogo

- Nunca distribuir pesos Topaz, copiar modelos proprietários ou usar nomes Topaz como se fossem modelos equivalentes.
- Cada entrada do catálogo precisa registrar URL oficial, versão imutável, SHA-256, licença do código e licença/proveniência dos pesos.
- Não habilitar um modelo só porque o download terminou: exigir carregamento NCNN/PyTorch real e teste de inferência.
- Fazer comparação A/B no mesmo trecho de DVD, incluindo cenas com movimento, rostos, texto, granulação e cenas escuras.
- Exibir aviso de reconstrução generativa quando o modelo puder inventar textura ou detalhes; preservar o original e permitir intensidade/mesclagem quando tecnicamente suportado.
- Para o Redmi Pad Pro, medir memória, temperatura, velocidade e estabilidade antes de recomendar um perfil. Modelos temporais podem exigir memória e capacidade de cálculo muito superiores ao modelo de quadro único.
- Manter conversão sem IA totalmente funcional quando o aparelho não suportar o modelo selecionado.

### Plano de implementação por etapas

1. Fechar a primeira inferência Real-ESRGAN NCNN e testar o modelo em aparelho ARM64 real.
2. Adicionar o perfil anime NCNN reutilizando o gerenciador de modelos, após validar arquivos e parâmetros.
3. Fazer benchmark de AnimeVideo-v3 e de um modelo temporal (RealBasicVSR/BasicVSR++) em clipes curtos de DVD.
4. Escolher o melhor caminho Android: exportação compatível (por exemplo ONNX/TFLite quando suportada) e runtime acelerado, ou backend nativo separado. Não forçar um modelo temporal a caber no NCNN se a conversão alterar a qualidade ou não for suportada.
5. Só então expor o perfil temporal avançado na interface e ligar ao pipeline FFmpeg, com sequência de quadros, timestamps, áudio e cancelamento preservados.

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


## Atualização de implementação e validação (29/11/2026)

- O instalador passou a oferecer dois pacotes NCNN oficiais: `realesrgan-x4plus` para cenas reais e `realesr-animevideov3` para animação. A seleção de perfil é capturada antes do download/carregamento em segundo plano.
- A substituição dos arquivos extraídos usa movimentação atômica quando suportada e substituição segura como alternativa.
- O perfil geral x4plus agora expõe somente 4x na interface. O modelo foi treinado para a arquitetura de ampliação x4; não se deve alterar a escala de saída do pós-processamento para simular um modelo 2x/3x. O perfil AnimeVideo-v3 mantém as opções 2x/3x/4x documentadas pelo upstream.
- CI Android ARM64 concluído com sucesso no run `46279259797`, commit `7261ad45efd1d8727d46d79b3e0c90eb997bd33d`: testes unitários, build debug e upload do APK passaram. Artefato `VOBConverterPro-debug`, 35.346.230 bytes.
- O commit seguinte `22f090a` restringe o perfil x4plus a 4x e está sob nova execução de CI. O APK do run anterior não inclui essa última alteração.
- A compilação confirma integração/link do código NCNN e Real-ESRGAN, não confirma execução física da GPU, carregamento correto dos pesos ou qualidade da inferência. Os critérios de teste no Redmi Pad Pro e pipeline de vídeo continuam pendentes.

## Atualização de implementação — 29/11/2026, rodada NCNN/Vulkan

O estado do repositório avançou além das etapas iniciais descritas acima:

- [x] SDK Android NCNN Vulkan ARM64 é baixado no CI com SHA-256 fixado e validado.
- [x] Shaders Vulkan do Real-ESRGAN são gerados no CI e o núcleo C++ é compilado no APK.
- [x] Gerenciador baixa e instala os pares oficiais de pesos NCNN para Real-ESRGAN x4plus e AnimeVideo-v3; o perfil geral fica restrito a 4x, enquanto AnimeVideo permite 2x/3x/4x.
- [x] JNI inicializa a sessão NCNN/Vulkan, carrega os arquivos .param/.bin e aceita um quadro RGB24 em memória.
- [x] O teste da tela executa inferência num quadro sintético, verifica dimensões e amostra a variação dos pixels. Isso é um teste técnico inicial, não uma avaliação visual de qualidade.
- [x] O carregamento verifica os retornos de criação dos pipelines de pré/pós-processamento e interpolação.
- [x] O processamento nativo agora propaga erros de entrada/extração da rede e de submissão/espera Vulkan, além de verificar buffers vazios; falhas não devem ser tratadas como quadros válidos.
- [x] CI executou testes unitários, build Android ARM64 e upload do APK no commit `dca7043fcede8aaaf2ab94597971b3a11d32cbd7`. Artefato: 35.345.928 bytes, SHA-256 `f825b7a37578beb9761635408800406d2e085d5bdf91a97e0a3234cddcd71ffe`.
- [ ] Testar a inicialização e inferência no Redmi Pad Pro; o CI não substitui teste no hardware.
- [ ] Avaliar visualmente o resultado com quadros reais de DVD, incluindo cenas escuras, movimento, rostos, texto e granulação.
- [ ] Implementar o pipeline de vídeo em blocos temporários, com controle de espaço, timestamps, FPS, áudio e cancelamento.
- [ ] Validar sincronismo e duração em vídeo completo antes de habilitar o upscale na conversão.

**Regra de liberação:** a opção de upscale de vídeo continua bloqueada. A existência de uma API de inferência por quadro e de um APK compilado não significa que a conversão de vídeo por IA esteja pronta. O pipeline deve ser integrado e testado ponta a ponta primeiro.
