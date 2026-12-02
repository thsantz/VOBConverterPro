package br.com.vobconverterpro
import org.junit.Assert.assertEquals
import org.junit.Test
class AiModelValidationTest {
 @Test fun progressUsesPinnedSizeWhenUnknown(){assertEquals(.5f,modelDownloadProgressFraction(500,-1,1000),.0001f)}
 @Test fun progressPrefersResponseLength(){assertEquals(.25f,modelDownloadProgressFraction(250,1000,2000),.0001f)}
}