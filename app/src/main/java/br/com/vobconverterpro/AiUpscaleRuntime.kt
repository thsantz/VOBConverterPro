package br.com.vobconverterpro
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter
import org.tensorflow.lite.gpu.GpuDelegate
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min
import kotlin.math.roundToInt
object AiUpscaleRuntime {
 const val MODEL_INFERENCE_SCALE=2
 private const val IW=480;private const val IH=720;private const val OW=960;private const val OH=1440;private const val C=3
 @Volatile private var interpreter:Interpreter?=null
 @Volatile private var gpu:GpuDelegate?=null
 @Volatile private var backend="não inicializado"
 @Volatile private var errorText="IMDN_RTC ainda não carregado."
 private val lock=Any()
 fun initializeModel(path:String):String=synchronized(lock){
  closeLocked();val file=File(path);require(AiModelIntegrity.matches(file)){"Checkpoint IMDN_RTC ausente ou inválido."}
  val mapped=file.inputStream().channel.use{it.map(java.nio.channels.FileChannel.MapMode.READ_ONLY,0,it.size())}
  var gpuError="delegate indisponível"
  try{val delegate=GpuDelegate();try{val t=Interpreter(mapped,Interpreter.Options().addDelegate(delegate).setNumThreads(4));validate(t);gpu=delegate;interpreter=t;backend="GPU delegate";errorText="IMDN_RTC pronto • TensorFlow Lite • GPU • neural 2x.";return@synchronized errorText}catch(e:Throwable){runCatching{delegate.close()};gpuError=e.localizedMessage?:e.javaClass.simpleName}}catch(e:Throwable){gpuError=e.localizedMessage?:e.javaClass.simpleName}
  val cpu=Interpreter(mapped,Interpreter.Options().setNumThreads(4));validate(cpu);interpreter=cpu;backend="CPU fallback";errorText="IMDN_RTC pronto • TensorFlow Lite • CPU fallback. GPU: $gpuError";errorText
 }
 private fun validate(t:Interpreter){require(t.getInputTensor(0).shape().contentEquals(intArrayOf(1,IH,IW,C))){"Entrada IMDN_RTC inesperada."};require(t.getOutputTensor(0).shape().contentEquals(intArrayOf(1,OH,OW,C))){"Saída IMDN_RTC inesperada."};require(t.getInputTensor(0).dataType()==DataType.FLOAT32&&t.getOutputTensor(0).dataType()==DataType.FLOAT32){"Checkpoint IMDN_RTC não está em float32."}}
 fun probeVulkan():String=synchronized(lock){if(gpu!=null)"GPU TensorFlow Lite ativa para IMDN_RTC." else try{val d=GpuDelegate();d.close();"Delegate GPU disponível; carregue o modelo para validar inferência."}catch(e:Throwable){"GPU indisponível: ${e.localizedMessage?:e.javaClass.simpleName}. CPU poderá ser usada."}}
 fun probeRuntime()="Modelo IMDN_RTC • TensorFlow Lite • backend: $backend • escala neural: 2x."
 fun backendName()=backend
 fun currentScale()=2
 fun lastUpscaleError()=errorText
 fun upscaleRgbFrame(rgb:ByteArray,width:Int,height:Int):ByteArray?=synchronized(lock){
  val t=interpreter?:run{errorText="Carregue IMDN_RTC antes de processar.";return@synchronized null}
  if(width<=0||height<=0||rgb.size.toLong()!=width.toLong()*height*C){errorText="Quadro RGB inválido.";return@synchronized null}
  try{
   val input=ByteBuffer.allocateDirect(IH*IW*C*4).order(ByteOrder.nativeOrder());val output=ByteBuffer.allocateDirect(OH*OW*C*4).order(ByteOrder.nativeOrder())
   val fit=min(IW.toDouble()/height,IH.toDouble()/width);val left=(IW-height*fit)/2.0;val top=(IH-width*fit)/2.0
   for(y in 0 until IH)for(x in 0 until IW){val rx=(x+.5-left)/fit;val ry=(y+.5-top)/fit;if(rx>=0&&rx<height&&ry>=0&&ry<width){val sx=ry.toInt().coerceIn(0,width-1);val sy=(height-1-rx).toInt().coerceIn(0,height-1);val p=(sy*width+sx)*C;input.putFloat((rgb[p].toInt()and 255)/255f);input.putFloat((rgb[p+1].toInt()and 255)/255f);input.putFloat((rgb[p+2].toInt()and 255)/255f)}else{input.putFloat(0f);input.putFloat(0f);input.putFloat(0f)}}
   input.rewind();output.rewind();t.run(input,output)
   val ow=width*2;val oh=height*2;val result=ByteArray(ow*oh*C)
   for(y in 0 until oh){val oy=(y+.5)/2.0;val mx=((left+(height-oy)*fit)*2).toInt().coerceIn(0,OW-1);for(x in 0 until ow){val ox=(x+.5)/2.0;val my=((top+ox*fit)*2).toInt().coerceIn(0,OH-1);val dst=(y*ow+x)*C;val src=(my*OW+mx)*C*4;for(ch in 0 until C)result[dst+ch]=(output.getFloat(src+ch*4).coerceIn(0f,1f)*255).roundToInt().toByte()}}
   errorText="IMDN_RTC inferência 2x concluída • $backend.";result
  }catch(e:OutOfMemoryError){errorText="Memória insuficiente durante IMDN_RTC.";throw e}catch(e:Throwable){errorText="Falha IMDN_RTC: ${e.localizedMessage?:e.javaClass.simpleName}";null}
 }
 fun shutdownUpscale()=synchronized(lock){closeLocked()}
 private fun closeLocked(){runCatching{interpreter?.close()};interpreter=null;runCatching{gpu?.close()};gpu=null;backend="não inicializado"}
}
