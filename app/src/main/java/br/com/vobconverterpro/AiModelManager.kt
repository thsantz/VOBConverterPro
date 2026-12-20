package br.com.vobconverterpro
import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
object AiModelManager {
 fun installImdnRtcModel(context:Context,onStage:(String)->Unit={},onProgress:(Long,Long)->Unit={_,_->}):File {
  onStage("Verificando modelo IMDN_RTC...")
  val dir=File(context.filesDir,"ai-models/imdn-rtc");val model=File(dir,"imdn_rtc_time.tflite")
  if(AiModelIntegrity.matches(model)){onProgress(AiModelIntegrity.MODEL_BYTES,AiModelIntegrity.MODEL_BYTES);return model}
  check(dir.exists()||dir.mkdirs()){"Não foi possível criar a pasta do IMDN_RTC."}
  val modelUrl=URL(AiModelIntegrity.MODEL_URL)
  require(modelUrl.protocol=="https" && modelUrl.host=="raw.githubusercontent.com" && modelUrl.userInfo==null) {
   "Origem do modelo não autorizada; download bloqueado."
  }
  val tmp=File(dir,model.name+".download");onStage("Baixando IMDN_RTC oficial (102 KB)...");var last:Exception?=null
  repeat(3){attempt->
   val c=(modelUrl.openConnection() as HttpURLConnection).apply{
    connectTimeout=20000
    readTimeout=60000
    instanceFollowRedirects=false
    useCaches=false
    setRequestProperty("User-Agent","VOBConverterPro-Android")
    setRequestProperty("Accept-Encoding","identity")
   }
   try{
    c.connect()
    require(c.url.protocol=="https" && c.url.host=="raw.githubusercontent.com" && c.url.userInfo==null) {
     "O servidor tentou redirecionar o download para uma origem não autorizada."
    }
    require(c.responseCode in 200..299){"Servidor IMDN_RTC respondeu HTTP ${c.responseCode}; redirecionamentos não são aceitos."}
    require(c.contentLengthLong<0||c.contentLengthLong==AiModelIntegrity.MODEL_BYTES){"Tamanho inesperado do checkpoint."}
    var got=0L
    tmp.outputStream().buffered().use{out->c.inputStream.use{input->val buf=ByteArray(16384);while(true){val n=input.read(buf);if(n<0)break;got+=n;require(got<=AiModelIntegrity.MODEL_BYTES){"Download excedeu o tamanho esperado."};out.write(buf,0,n);onProgress(got,AiModelIntegrity.MODEL_BYTES)}}}
    check(got==AiModelIntegrity.MODEL_BYTES&&AiModelIntegrity.matches(tmp)){"Checkpoint IMDN_RTC incompleto ou com assinatura inválida."}
    runCatching{Files.move(tmp.toPath(),model.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}.getOrElse{Files.move(tmp.toPath(),model.toPath(),StandardCopyOption.REPLACE_EXISTING)}
    check(AiModelIntegrity.matches(model)){"Falha ao validar modelo instalado."};onStage("IMDN_RTC baixado e validado.");return model
   }catch(e:Exception){tmp.delete();last=e;if(attempt<2)Thread.sleep(800L*(attempt+1))}finally{c.disconnect()}
  }
  throw IllegalStateException("Falha ao baixar IMDN_RTC: ${last?.localizedMessage?:"erro de rede"}",last)
 }
}
