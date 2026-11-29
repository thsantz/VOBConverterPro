# Decisões técnicas — motor de conversão

## Estado

O aplicativo ainda é uma interface; não há conversão real nesta revisão. Este documento registra as decisões necessárias antes de adicionar bibliotecas nativas ao APK.

## Motor FFmpeg

A implementação deve usar FFmpeg integrado ao processo Android, sem enviar vídeos para servidores. O seletor de documentos usa Storage Access Framework; portanto, a implementação precisa copiar o conteúdo selecionado para um arquivo temporário privado (ou usar um protocolo SAF suportado pelo motor), manter o acesso durante a tarefa e remover temporários ao terminar/cancelar.

### Opções verificadas em 2026-11-29

- **FFmpegKit original:** aposentado e arquivado; não adicionar os antigos artefatos `com.arthenica:ffmpeg-kit-*` ao projeto.
- **FFmpegKitNext oficial:** continuação mantida pelo autor original, mas distribuída como código-fonte; exige compilar as bibliotecas para Android e integrar os artefatos gerados.
- **Forks binários comunitários:** podem simplificar a integração, mas é necessário auditar manutenção, ABI, alinhamento de páginas de 16 KB, codecs incluídos e licença exata do artefato antes de distribuir o APK.

Referências:
- https://github.com/arthenica/ffmpeg-kit
- https://github.com/arthenica/ffmpeg-kit-next
- https://github.com/ffmpegkit-maintained/ffmpeg

## Licenciamento e H.264

A escolha do encoder precisa ser explícita. Builds que incluem `libx264` podem acionar a licença GPL do FFmpeg; uma distribuição LGPL não deve ser presumida como contendo esse encoder. Antes de publicar APK, registrar a configuração de compilação, avisos de licença e obrigações de disponibilização do código-fonte aplicáveis. Não trocar silenciosamente para um encoder inexistente.

## Regras do processamento

1. Detectar informações de entrada com FFprobe: duração, resolução, SAR/DAR, taxa de quadros, ordem de campos e trilhas de áudio.
2. Manter o áudio por padrão e mapear explicitamente a trilha de vídeo e as trilhas de áudio disponíveis.
3. Preservar a geometria anamórfica do DVD; não forçar 16:9 nem alterar a proporção sem opção explícita.
4. IVTC deve ser uma opção voltada a material NTSC telecinado. A cadeia planejada é `fieldmatch=order=auto:combmatch=full,decimate`, com cadência de saída 24000/1001. Não aplicar automaticamente a vídeo entrelaçado real, PAL ou material misto.
5. Desentrelaçamento é uma operação separada. Para preservar movimento, avaliar `bwdif=mode=send_field:parity=auto:deint=all` após detectar conteúdo entrelaçado.
6. Conversão deve ocorrer em segundo plano, com progresso, cancelamento, espaço livre verificado, arquivo de saída temporário e publicação no destino somente após sucesso.
7. Upscale por IA permanece desativado no pipeline até integrar e validar um modelo real. Redimensionamento convencional não pode ser rotulado como IA.

## Próximos passos de implementação

- Fazer a compilação debug passar antes de adicionar dependências nativas.
- Escolher e fixar uma versão de FFmpeg/FFmpegKitNext, documentando flags e licenças.
- Implementar cópia segura do URI, probe, comando de conversão e progresso/cancelamento.
- Adicionar testes com amostras NTSC telecinadas, entrelaçadas e PAL, incluindo áudio e proporção de tela.
