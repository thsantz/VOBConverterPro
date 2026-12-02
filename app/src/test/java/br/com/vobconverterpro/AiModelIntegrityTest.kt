package br.com.vobconverterpro
import org.junit.Assert.*
import org.junit.Test
import java.io.File
class AiModelIntegrityTest {
 @Test fun pinsOfficialImdnRtc(){assertEquals(104_488L,AiModelIntegrity.MODEL_BYTES);assertEquals(40,AiModelIntegrity.MODEL_GIT_BLOB_SHA1.length);assertTrue(AiModelIntegrity.MODEL_URL.contains(AiModelIntegrity.SOURCE_REVISION))}
 @Test fun calculatesGitBlobSha1(){val f=File.createTempFile("imdn","tflite");try{f.writeText("abc");val expected=java.security.MessageDigest.getInstance("SHA-1").digest("blob 3\u0000abc".toByteArray()).joinToString(""){"%02x".format(it)};assertEquals(expected,AiModelIntegrity.gitBlobSha1(f));assertFalse(AiModelIntegrity.matches(f))}finally{f.delete()}}
}