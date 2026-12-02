# IA do VOBConverterPro — IMDN_RTC

O único modelo é **IMDN_RTC**, executado por TensorFlow Lite. A integração Real-ESRGAN/NCNN/JNI foi removida.

- Origem: https://github.com/Zheng222/IMDN
- Revisão: `8f158e6a5ac9db6e5857d9159fd4a6c4214da574`
- Checkpoint: `TF_model/imdn_rtc_time.tflite` (104.488 bytes)
- Entrada float32 NHWC: `[1,720,480,3]`; saída: `[1,1440,960,3]`
- Ampliação neural real: **2x**; GPU TensorFlow Lite primeiro, CPU fallback.
- A imagem é ajustada ao tensor fixo sem deformar sua proporção.
- Escalas finais 3x/4x são redimensionamento convencional após IA 2x.

O checkpoint é baixado sob demanda, com revisão fixada e validação do tamanho e SHA-1 do Git blob. O upstream publica o checkpoint, mas não contém LICENSE explícita; os termos dos pesos precisam ser confirmados com os autores. Os pesos não são embutidos no APK.

A conversão normal permanece independente da IA. GPU/CPU, temperatura, memória e qualidade precisam de validação em aparelhos reais.
