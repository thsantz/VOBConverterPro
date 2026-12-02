package br.com.vobconverterpro
import java.io.File
import java.security.MessageDigest
internal object AiModelIntegrity {
 const val SOURCE_REVISION="8f158e6a5ac9db6e5857d9159fd4a6c4214da574"
 const val MODEL_BYTES=104_488L
 const val MODEL_GIT_BLOB_SHA1="3d62e53abf8ea419eaff2166e591c38db7653fcc"
 const val MODEL_URL="https://raw.githubusercontent.com/Zheng222/IMDN/$SOURCE_REVISION/TF_model/imdn_rtc_time.tflite"
 fun gitBlobSha1(file:File):String{val d=MessageDigest.getInstance("SHA-1");d.update("blob ${file.length()}\u0000".toByteArray(Charsets.UTF_8));file.inputStream().buffered().use{input->val b=ByteArray(16384);while(true){val n=input.read(b);if(n<0)break;d.update(b,0,n)}};return d.digest().joinToString(""){"%02x".format(it)}}
 fun matches(file:File)=file.isFile&&file.length()==MODEL_BYTES&&runCatching{gitBlobSha1(file).equals(MODEL_GIT_BLOB_SHA1,true)}.getOrDefault(false)
}
internal fun modelDownloadProgressFraction(received:Long,contentLength:Long,expectedBytes:Long):Float{val total=if(contentLength>0)contentLength else expectedBytes;return if(total<=0)0f else(received.toFloat()/total).coerceIn(0f,1f)}
