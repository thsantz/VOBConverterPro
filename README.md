# VOB Converter Pro

Aplicativo Android para converter arquivos VOB de DVD em MP4/H.264, com bitrate selecionável e tratamento de cadência.

## Estado atual

A primeira integração do motor FFmpeg foi enviada ao branch `main`. A interface já chama o processamento local, copia o arquivo selecionado pelo Storage Access Framework para o cache privado, executa a conversão em thread de fundo e solicita ao usuário um destino para salvar o MP4.

**Status: integração inicial compilada com sucesso no GitHub Actions, ainda não validada em aparelho com arquivos VOB reais.**

## Identidade visual

- Ícone adaptativo Android (incluindo variante redonda) com rolo de filme e seta de conversão VOB → MP4.
- Logo vetorial exibido também no cabeçalho do aplicativo, para manter nitidez em diferentes tamanhos de tela.

## Recursos conectados nesta etapa

- Seleção de arquivo por seletor Android.
- Leitura inicial dos metadados da fonte via FFmpeg: duração, codec, resolução, FPS e indicação de ordem dos campos quando informada; os dados são exibidos na tela após a análise.
- Bitrates predefinidos de 2 a 16 Mbps e valor personalizado (500–50000 kbps).
- Saída MP4 com vídeo H.264 MediaCodec e áudio AAC.
- Preservar FPS original.
- IVTC com `fieldmatch,decimate` para NTSC telecinado.
- Desentrelaçamento com `bwdif=mode=send_field` para fontes realmente entrelaçadas, preservando a cadência temporal dos campos.
- Exportação do MP4 por seletor de destino do Android.

## Limitações conhecidas / próximos passos

- O motor consulta a tabela de encoders do FFmpeg e tenta, em ordem, os encoders H.264 anunciados (`h264_mediacodec`, `libopenh264` e `libx264`). A disponibilidade na compilação não garante que o encoder funcione no aparelho; a validação em dispositivos reais continua pendente.
- IVTC deve ser usado somente em NTSC telecinado. Não aplicar em PAL 25 fps ou vídeo entrelaçado real.
- A seleção atual processa a primeira faixa de vídeo e a primeira faixa de áudio; seleção de faixas, legendas e processamento de DVDs com múltiplos VOBs ainda precisam ser implementados.
- A leitura de metadados é preliminar e depende do texto de diagnóstico do FFmpeg; o app informa quando a resolução é compatível com DVD NTSC (720×480) ou PAL (720×576), além de SAR/DAR quando o FFmpeg os reporta. Isso não substitui a validação completa de telecine nem garante a proporção exibida em todos os VOBs.
- O modo IVTC agora exige uma fonte identificada como 720×480 com aproximadamente 29,97 FPS e não força mais `-r 24000/1001`: `fieldmatch,decimate` determina a cadência de saída. A detecção ainda é conservadora e pode recusar material NTSC válido se o diagnóstico do FFmpeg não apresentar esses dados.
- Ainda faltam progresso detalhado, cancelamento, gerenciamento robusto de espaço em disco e testes com amostras NTSC/PAL.
- O upscale por IA (2x/4x) permanece desativado para processamento: a interface informa que o modelo real ainda não foi integrado. Não é um filtro de nitidez disfarçado de IA.

## Motor FFmpeg

- Dependência: `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` (artefato LGPL).
- O encoder H.264 usado nesta primeira versão é `h264_mediacodec`; não se presume a presença de `libx264` no artefato LGPL.
- Projeto independente: [ffmpegkit-maintained/ffmpeg](https://github.com/ffmpegkit-maintained/ffmpeg).

## Build

Abra no Android Studio com JDK 17 e Android SDK 35. O GitHub Actions gera um APK debug quando o build passa.
