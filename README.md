# VOB Converter Pro

Aplicativo Android para converter arquivos VOB de DVD em MP4/H.264, com bitrate selecionável e tratamento de cadência.

## Estado atual

A primeira integração do motor FFmpeg foi enviada ao branch `main`. A interface já chama o processamento local, copia o arquivo selecionado pelo Storage Access Framework para o cache privado, executa a conversão em thread de fundo e solicita ao usuário um destino para salvar o MP4.

**Status: integração inicial compilada com sucesso no GitHub Actions, ainda não validada em aparelho com arquivos VOB reais.**

## Identidade visual

- Ícone adaptativo Android (incluindo variante redonda) com rolo de filme e seta de conversão VOB → MP4.
- Logo vetorial exibido também no cabeçalho do aplicativo, para manter nitidez em diferentes tamanhos de tela.

## Recursos conectados nesta etapa

- Seleção de um ou vários arquivos VOB pelo seletor Android. Quando todos os nomes seguem o padrão `VTS_nn_parte.VOB`, o app ordena automaticamente as partes pelo número, desde que pertençam ao mesmo conjunto. Se detectar conjuntos VTS diferentes, nomes misturados, numeração repetida, sequência aparentemente incompleta ou arquivos `_0.VOB` (normalmente menus), mantém a ordem original e exibe um alerta.
- Inspeção das faixas de áudio detectadas e seleção da faixa desejada antes da conversão; opção automática usa a primeira faixa disponível.
- Leitura inicial dos metadados da fonte via FFmpeg: duração, codec, resolução, FPS e indicação de ordem dos campos quando informada; os dados são exibidos na tela após a análise.
- Bitrates de vídeo predefinidos de 2 a 16 Mbps e valor personalizado (500–50000 kbps).
- Controle de taxa selecionável: VBR (variável, padrão) ou CBR (taxa constante-alvo com bitrate/minrate/maxrate/buffer; a estabilidade exata depende do encoder MediaCodec do aparelho).
- Conversão opcional da matriz de cor BT.601 para BT.709 pelo filtro `scale` do FFmpeg, com opção para preservar a matriz original. A conversão de matriz não cria HDR nem altera intencionalmente transferência/primárias.
- Bitrate de áudio AAC selecionável: 64, 96, 128, 160, 192, 224, 256, 320, 384 ou 448 kbps.
- Análise automática de barras pretas com FFmpeg `cropdetect` em cinco trechos distribuídos (ou um em vídeos curtos), com limiar mais sensível e 240 quadros por amostra; só sugere recorte global quando a mesma geometria aparece em pelo menos 80% das amostras. Também há corte manual central 16:9 e saída widescreen 848×480 (quadro 848×480 com SAR 160:159 para sinalizar DAR 16:9 exato).
- Exibição da resolução, SAR/DAR reportados e proporção estimada da área útil após o recorte.
- Saída MP4 com vídeo H.264 MediaCodec e áudio AAC.
- Preservação da taxa de quadros de origem nas conversões comuns e no desentrelaçamento por quadro. No IVTC, a combinação `fieldmatch` + `decimate` recupera a cadência original do filme quando há telecine confirmado; não se força 23,976 FPS em fontes nativas de 29,97 FPS.
- IVTC com `fieldmatch,decimate` para NTSC telecinado.
- Modo automático com FFmpeg `idet`: analisa até sete trechos distribuídos pela duração do vídeo (ou um trecho em arquivos curtos) e registra a classificação e as contagens TFF/BFF/progressivas/indeterminadas do `idet` em cada trecho no relatório técnico. Também coleta a metadata `lavfi.idet.repeated.current_frame` quadro a quadro com `metadata=mode=print`, exibindo contagens Top/Bottom/nenhum, estimativa exploratória de periodicidade curta (2–10 quadros) e proporção de campos repetidos em janelas temporais de 45 quadros para sinalizar possíveis mudanças de padrão ao longo do trecho. A classificação quadro a quadro também é resumida em janelas de 45 quadros; janelas com menos de 20 quadros classificados são marcadas como insuficientes, evitando percentuais enganosos quando predominam quadros indeterminados. Essa periodicidade é apenas diagnóstico: não confirma por si só cadência 3:2 ou 2:2 e ainda não altera a decisão automática de IVTC. Em NTSC 720×480/29,97, procura campos repetidos compatíveis com telecine e aplica `fieldmatch,yadif=deint=interlaced,decimate` apenas quando a classificação é consistente em pelo menos 80% das amostras. O `yadif` atua como fallback somente nos quadros que continuam marcados como entrelaçados após o casamento dos campos, para remover artefatos residuais sem desentrelaçar indiscriminadamente todos os quadros; se houver entrelaçamento consistente, aplica `bwdif` com saída por quadro; em conteúdo misto, exige evidência em pelo menos dois trechos (quando há múltiplas amostras) e usa `bwdif` adaptativo apenas nos quadros marcados como entrelaçados. A taxa final do IVTC é determinada pela cadência recuperada e pelo `decimate`; outros conteúdos preservam a taxa de origem.
- Desentrelaçamento manual com `bwdif=mode=send_frame`, mantendo a taxa de quadros de origem e evitando dobrar 29,97 para 59,94 FPS.
- Exportação do MP4 por seletor de destino do Android, com verificação do tamanho copiado.
- Conversão assíncrona com indicador de progresso baseado nas estatísticas do FFmpeg e botão de cancelamento.
- Verificação de espaço livre durante a preparação dos VOBs, com reserva mínima de 128 MB.

## Limitações conhecidas / próximos passos

- O motor consulta a tabela de encoders do FFmpeg e tenta, em ordem, os encoders H.264 anunciados (`h264_mediacodec`, `libopenh264` e `libx264`). A disponibilidade na compilação não garante que o encoder funcione no aparelho; a validação em dispositivos reais continua pendente.
- IVTC deve ser usado somente em NTSC telecinado. Não aplicar em PAL 25 fps ou vídeo entrelaçado real.
- A seleção de áudio usa os índices de stream reportados pelo diagnóstico do FFmpeg. A análise depende do formato dos logs e precisa ser validada com VOBs de diferentes DVDs.
- A ordenação automática depende dos nomes padrão `VTS_nn_parte.VOB`. Arquivos renomeados ou com nomenclatura diferente mantêm a ordem escolhida no seletor. A detecção de conjuntos diferentes é baseada no nome; confira sempre se as partes pertencem ao mesmo título do DVD.
- Legendas DVD (subpicture/VobSub) ainda não são exportadas. MP4 não oferece suporte universal às legendas bitmap de DVD; será necessário definir uma estratégia de extração/conversão.
- A conversão BT.601 → BT.709 deve ser usada em fontes DVD cuja matriz de entrada seja BT.601/SMPTE 170M. Não a aplique em material que já esteja em BT.709; confira a sinalização e a aparência em uma amostra curta.
- A detecção automática usa até sete amostras temporais distribuídas pelo vídeo (`idet`), com até 180 quadros por trecho, e inclui no relatório a classificação individual de cada trecho. Exige concordância de pelo menos 80% para aplicar IVTC ou desentrelaçamento global; em conteúdo misto, usa `bwdif` com `deint=interlaced` para tentar tratar apenas quadros identificados como entrelaçados. A identificação de telecine é heurística baseada em campos repetidos e restrita a NTSC 720×480/29,97; ela não confirma matematicamente a cadência 3:2 nem identifica com segurança todos os casos 2:2. Ruído, telecine irregular ou cadência variável podem gerar resultado inconclusivo ou classificação incorreta. Confira o resultado visualmente; os modos IVTC e desentrelaçamento manuais continuam disponíveis.
- A detecção de letterbox compara cinco trechos distribuídos com `cropdetect` mais sensível. Se as barras mudarem durante o filme, ou as amostras discordarem, não sugere um recorte global; nesses casos, os modos manuais de corte 16:9 ou 848×480 estão disponíveis, mas devem ser usados somente quando a fonte realmente contém letterbox 4:3. Cenas escuras, créditos e fades ainda podem afetar `cropdetect`; confira visualmente qualquer sugestão antes de processar o filme inteiro.
- O aspecto de tela usa DAR/SAR informados pelo FFmpeg quando disponíveis e calcula a proporção da área recortada; alguns DVDs não declaram corretamente seus metadados de proporção.
- A leitura de metadados é preliminar e depende do texto de diagnóstico do FFmpeg; o app informa quando a resolução é compatível com DVD NTSC (720×480) ou PAL (720×576), além de SAR/DAR quando o FFmpeg os reporta. Isso não substitui a validação completa de telecine nem garante a proporção exibida em todos os VOBs.
- O modo IVTC agora exige uma fonte identificada como 720×480 com aproximadamente 29,97 FPS e não força mais `-r 24000/1001`: `fieldmatch,decimate` determina a cadência de saída. A detecção ainda é conservadora e pode recusar material NTSC válido se o diagnóstico do FFmpeg não apresentar esses dados.
- O progresso e o cancelamento estão implementados no código, mas ainda precisam de validação em aparelho Android físico com arquivos VOB reais.
- O upscale por IA (2x/4x) permanece desativado para processamento: a interface informa que o modelo real ainda não foi integrado. Não é um filtro de nitidez disfarçado de IA.

## Motor FFmpeg

- Dependência: `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` (artefato LGPL).
- O motor consulta dinamicamente os encoders H.264 anunciados pela compilação do FFmpeg e tenta os compatíveis (`h264_mediacodec`, `libopenh264` e `libx264`) em sequência. A presença na lista não garante suporte funcional no aparelho: cada tentativa é validada após a codificação. O controle CBR envia `-b:v`, `-minrate`, `-maxrate` e `-bufsize`, mas a aderência ao bitrate constante depende do encoder e do dispositivo.
- Projeto independente: [ffmpegkit-maintained/ffmpeg](https://github.com/ffmpegkit-maintained/ffmpeg).

## Build

Abra no Android Studio com JDK 17 e Android SDK 35. O GitHub Actions gera um APK debug quando o build passa.


## Validação pós-conversão

Após o FFmpeg informar sucesso, o aplicativo abre o MP4 gerado novamente para conferir o contêiner, a presença de vídeo H.264, a presença de áudio quando a origem contém áudio e a duração. Arquivos que não passam nessas verificações não são apresentados como conversões concluídas. Essa verificação estrutural não substitui uma reprodução completa em aparelho real.


### Detecção adaptativa de entrelaçamento

O modo automático analisa até sete trechos distribuídos do vídeo e exibe a classificação e as contagens de campos de cada trecho. Em conteúdo misto, exige confirmação em pelo menos dois trechos quando há várias amostras e pode aplicar `bwdif` apenas aos quadros marcados como entrelaçados (`deint=interlaced`). O IVTC continua reservado a fontes NTSC com cadência compatível com telecine e concordância suficiente entre as amostras.


### Recorte manual e formato de saída
- Captura de um quadro do VOB no instante informado e seleção tátil de uma região retangular por arraste; o recorte escolhido é aplicado ao vídeo completo.
- Formatos de tela selecionáveis: original, 16:9, 4:3, 1:1, 21:9 ou proporção personalizada pela resolução.
- Largura e altura de saída podem ser definidas livremente (160–7680 × 120–4320); se os campos ficarem vazios, a resolução resultante da fonte/recorte é preservada.
- A seleção manual é alinhada a coordenadas pares para manter compatibilidade com H.264 em YUV 4:2:0.
