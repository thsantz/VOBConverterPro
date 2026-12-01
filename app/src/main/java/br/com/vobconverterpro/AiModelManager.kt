package br.com.vobconverterpro

import android.content.Context
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

data class InstalledAiModel(val param: File, val weights: File)

/**
 * Downloads the official Real-ESRGAN NCNN Vulkan release archive and installs
 * only the matching x4plus model pair into app-private storage.
 */
object AiModelManager {
    private const val MODEL_BASE = "realesrgan-x4plus"
    // NCNN release stores AnimeVideo-v3 as scale-specific model pairs.
    // The video engine runs x4 inference and downsamples for 2x/3x output.
    private const val ANIME_MODEL_BASE = "realesr-animevideov3-x4"
    private const val RELEASE_URL =
        "https://github.com/xinntao/Real-ESRGAN/releases/download/v0.2.5.0/realesrgan-ncnn-vulkan-20220424-windows.zip"
    private const val MAX_ARCHIVE_BYTES = 64L * 1024 * 1024
    private const val MAX_MODEL_BYTES = 512L * 1024 * 1024

    fun installGeneralModel(
        context: Context,
        onStage: (String) -> Unit = {},
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): InstalledAiModel = installDirectModel(context, MODEL_BASE, 64L * 1024 * 1024, onStage, onProgress)

    fun installAnimeVideoModel(
        context: Context,
        onStage: (String) -> Unit = {},
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): InstalledAiModel = installDirectModel(context, ANIME_MODEL_BASE, 8L * 1024 * 1024, onStage, onProgress)

    /**
     * Fetches only the selected NCNN .param/.bin pair from the verified
     * file-for-file Real-ESRGAN mirror. This avoids downloading/extracting
     * the unrelated Windows executable and models.
     */
    private fun installDirectModel(
        context: Context,
        modelBase: String,
        maxWeightsBytes: Long,
        onStage: (String) -> Unit,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): InstalledAiModel {
        onStage("Verificando arquivos locais do modelo...")
        val directory = File(context.filesDir, "ai-models/$modelBase")
        val param = File(directory, "$modelBase.param")
        val weights = File(directory, "$modelBase.bin")
        if (isValidPair(param, weights, modelBase)) {
            onProgress(20_000L, 20_000L)
            return InstalledAiModel(param, weights)
        }
        if (!directory.exists() && !directory.mkdirs()) {
            error("Não foi possível criar a pasta privada do modelo.")
        }
        val baseUrl = "https://huggingface.co/edgetools/realesrgan/resolve/b8b8b5de432a09da4ef74279243dcdd66c82d484/"
        val paramSpec = AiModelIntegrity.spec(modelBase, "param")
        val weightsSpec = AiModelIntegrity.spec(modelBase, "bin")
        require(paramSpec != null && weightsSpec != null) { "Versão de modelo sem checksums fixados: $modelBase." }
        onStage("Conectando ao Hugging Face para baixar os parâmetros (.param)...")
        downloadModelFile(
            "$baseUrl$modelBase.param?download=true",
            param,
            paramSpec.byteCount,
            paramSpec.byteCount,
            paramSpec.sha256
        ) { fraction -> onProgress((fraction * 10_000).toLong(), 20_000L) }
        onStage("Baixando pesos da rede neural (.bin)...")
        downloadModelFile(
            "$baseUrl$modelBase.bin?download=true",
            weights,
            minOf(maxWeightsBytes, weightsSpec.byteCount),
            weightsSpec.byteCount,
            weightsSpec.sha256
        ) { fraction -> onProgress((10_000L + fraction * 10_000L).toLong(), 20_000L) }
        onStage("Validando tamanho, SHA-256 e estrutura NCNN dos arquivos...")
        check(isValidPair(param, weights, modelBase)) {
            "O download de $modelBase terminou, mas os arquivos .param/.bin não passaram na validação."
        }
        onProgress(20_000L, 20_000L)
        onStage("Arquivos baixados e validados. Preparando o carregamento NCNN...")
        return InstalledAiModel(param, weights)
    }

    private fun downloadModelFile(
        url: String,
        destination: File,
        maxBytes: Long,
        expectedBytes: Long,
        expectedSha256: String,
        onProgress: (Float) -> Unit
    ) {
        val temporary = File(destination.parentFile, destination.name + ".download")
        var lastError: Exception? = null
        repeat(3) { attempt ->
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 25_000
                readTimeout = 90_000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", "VOBConverterPro-Android")
                setRequestProperty("Accept", "application/octet-stream")
                // Avoid transparent compression changing the byte count/hash of model assets.
                setRequestProperty("Accept-Encoding", "identity")
                setRequestProperty("Cache-Control", "no-cache")
            }
            try {
                connection.connect()
                val response = connection.responseCode
                if (response !in 200..299) {
                    val serverMessage = runCatching {
                        connection.errorStream?.bufferedReader()?.use { it.readText().take(400) }.orEmpty()
                    }.getOrDefault("")
                    throw IllegalStateException(
                        "Servidor do modelo respondeu HTTP $response (${connection.url.host}). " +
                            serverMessage.replace(Regex("\\s+"), " ").take(300)
                    )
                }
                val contentType = connection.contentType.orEmpty()
                require(!contentType.contains("text/html", ignoreCase = true) &&
                    !contentType.contains("application/json", ignoreCase = true)) {
                    "O servidor retornou uma página de erro em vez do modelo (${connection.url.host}; $contentType)."
                }
                // Hugging Face/Xet may omit Content-Length. Use the pinned expected
                // byte count for progress and storage preflight, while still enforcing
                // the hard cap and the SHA-256 below.
                val expected = connection.contentLengthLong
                require(expected != 0L && (expected < 0L || expected <= maxBytes)) {
                    "Tamanho inesperado de ${destination.name} ($expected bytes)."
                }
                check((destination.parentFile?.usableSpace ?: 0L) > expectedBytes + 2L * 1024 * 1024) {
                    "Espaço livre insuficiente: são necessários aproximadamente " +
                        "${(expectedBytes / (1024 * 1024)) + 2} MB para baixar o modelo."
                }
                onProgress(0f)
                var received = 0L
                var lastProgressBytes = 0L
                var lastProgressNanos = System.nanoTime()
                connection.inputStream.use { input ->
                    temporary.outputStream().buffered().use { output ->
                        val buffer = ByteArray(32 * 1024)
                        while (true) {
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            require(received <= maxBytes) {
                                "O arquivo ${destination.name} excedeu o limite esperado."
                            }
                            check((destination.parentFile?.usableSpace ?: 0L) > count + 1024L * 1024L) {
                                "Espaço de armazenamento esgotado durante o download de ${destination.name}."
                            }
                            output.write(buffer, 0, count)
                            // Avoid launching a main-thread coroutine for every 32 KB chunk.
                            // The UI only needs a smooth update a few times per second.
                            val now = System.nanoTime()
                            if (received - lastProgressBytes >= 256L * 1024L ||
                                now - lastProgressNanos >= 500_000_000L) {
                                onProgress(modelDownloadProgressFraction(received, expected, expectedBytes))
                                lastProgressBytes = received
                                lastProgressNanos = now
                            }
                        }
                    }
                }
                onProgress(1f)
                check(expected < 0L || received == expected) {
                    "Download incompleto de ${destination.name}: $received/$expected bytes."
                }
                check(received == expectedBytes) {
                    "Tamanho inválido de ${destination.name}: $received/$expectedBytes bytes."
                }
                val downloadedHash = AiModelIntegrity.sha256(temporary)
                check(downloadedHash.equals(expectedSha256, ignoreCase = true)) {
                    "SHA-256 inválido para ${destination.name}. O arquivo foi rejeitado."
                }
                check(received > 0L) { "O servidor enviou um arquivo vazio para ${destination.name}." }
                onProgress(1f)
                runCatching {
                    java.nio.file.Files.move(
                        temporary.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                }.getOrElse {
                    java.nio.file.Files.move(
                        temporary.toPath(), destination.toPath(),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING
                    )
                }
                check(destination.isFile && destination.length() == received) {
                    "Não foi possível gravar ${destination.name} no armazenamento do aplicativo."
                }
                return
            } catch (error: Exception) {
                temporary.delete()
                lastError = error
                val message = error.message.orEmpty()
                // Retry rate limits and transient server failures; permanent auth/not-found
                // responses should fail fast with the server's diagnostic.
                val permanentClientError = Regex("HTTP (4\\d{2})").find(message)
                    ?.groupValues?.get(1)?.toIntOrNull()
                    ?.let { it in 400..499 && it != 429 } == true
                if (permanentClientError) throw error
                if (attempt < 2) Thread.sleep(1_000L * (attempt + 1))
            } finally {
                connection.disconnect()
            }
        }
        throw IllegalStateException(
            "Falha ao baixar ${destination.name} após 3 tentativas: " +
                (lastError?.localizedMessage ?: lastError?.javaClass?.simpleName ?: "erro de rede"),
            lastError
        )
    }

    private fun installModel(
        context: Context,
        modelBase: String,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): InstalledAiModel {
        val directory = File(context.filesDir, "ai-models/$modelBase")
        val param = File(directory, "$modelBase.param")
        val weights = File(directory, "$modelBase.bin")
        if (isValidPair(param, weights, modelBase)) return InstalledAiModel(param, weights)

        if (!directory.exists() && !directory.mkdirs()) {
            error("Não foi possível criar a pasta privada dos modelos.")
        }
        val archive = File(directory, "model-download.tmp")
        val connection = (URL(RELEASE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 60000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "VOBConverterPro-Android")
        }
        try {
            connection.connect()
            check(connection.responseCode in 200..299) {
                "Servidor oficial respondeu HTTP ${connection.responseCode}."
            }
            val total = connection.contentLengthLong
            require(total > 0L && total <= MAX_ARCHIVE_BYTES) {
                "Tamanho inesperado do pacote do modelo (${total} bytes)."
            }
            connection.inputStream.use { input ->
                archive.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var downloaded = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        downloaded += count
                        require(downloaded <= MAX_ARCHIVE_BYTES) { "Pacote excedeu o limite de 64 MB." }
                        output.write(buffer, 0, count)
                        onProgress(downloaded, total)
                    }
                    check(downloaded == total) { "Download incompleto: ${downloaded}/${total} bytes." }
                }
            }
        } finally {
            connection.disconnect()
        }

        try {
            val found = FileInputStream(archive).use { extractModelPair(it, directory, modelBase) }
            check(found) {
                "O pacote oficial não contém o par NCNN ${modelBase}.param/.bin esperado."
            }
            check(isValidPair(param, weights, modelBase)) { "Os arquivos do modelo foram baixados, mas a validação falhou." }
        } finally {
            archive.delete()
        }
        return InstalledAiModel(param, weights)
    }

    private fun isValidPair(param: File, weights: File, modelBase: String): Boolean {
        val paramSpec = AiModelIntegrity.spec(modelBase, "param") ?: return false
        val weightsSpec = AiModelIntegrity.spec(modelBase, "bin") ?: return false
        if (!AiModelIntegrity.matches(param, paramSpec) || !AiModelIntegrity.matches(weights, weightsSpec)) return false
        val content = runCatching { param.readText() }.getOrNull() ?: return false
        return isValidNcnnParamText(content)
    }

    private fun extractModelPair(source: InputStream, destination: File, modelBase: String, depth: Int = 0): Boolean {
        require(depth <= 2) { "Pacote ZIP aninhado além do limite permitido." }
        var foundParam = false
        var foundWeights = false
        ZipInputStream(source).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) {
                    val name = entry.name.substringAfterLast('/').substringAfterLast('\\')
                    val lower = name.lowercase()
                    if (lower == "$modelBase.param" || lower == "$modelBase.bin") {
                        val limit = if (lower.endsWith(".param")) 4L * 1024 * 1024 else MAX_MODEL_BYTES
                        val bytes = readLimited(zip, limit)
                        val target = File(destination, "$name.tmp")
                        target.writeBytes(bytes)
                        val finalTarget = File(destination, name)
                        runCatching {
                            java.nio.file.Files.move(
                                target.toPath(),
                                finalTarget.toPath(),
                                java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                            )
                        }.getOrElse {
                            java.nio.file.Files.move(
                                target.toPath(),
                                finalTarget.toPath(),
                                java.nio.file.StandardCopyOption.REPLACE_EXISTING
                            )
                        }
                        check(finalTarget.isFile && finalTarget.length() == bytes.size.toLong()) {
                            "Não foi possível finalizar a instalação de $name."
                        }
                        if (lower.endsWith(".param")) foundParam = true else foundWeights = true
                    } else if (lower.endsWith(".zip") && depth < 2) {
                        val nested = readLimited(zip, MAX_ARCHIVE_BYTES)
                        if (extractModelPair(ByteArrayInputStream(nested), destination, modelBase, depth + 1)) {
                            foundParam = File(destination, "$modelBase.param").isFile
                            foundWeights = File(destination, "$modelBase.bin").isFile
                        }
                    }
                }
                zip.closeEntry()
            }
        }
        return foundParam && foundWeights
    }

    private fun readLimited(input: java.io.InputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            require(total <= limit) { "Arquivo dentro do pacote excede o limite permitido." }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }
}


/**
 * Validates the NCNN param header and declared layer count before a model is
 * handed to the native loader. This catches HTML/error pages and truncated
 * downloads that happen to be non-empty.
 */
internal fun isValidNcnnParamText(content: String): Boolean {
    val lines = content.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .toList()
    if (lines.size < 3 || lines[0] != "7767517") return false
    val counts = lines[1].split(Regex("\\s+"))
    if (counts.size != 2) return false
    val layerCount = counts[0].toIntOrNull() ?: return false
    val blobCount = counts[1].toIntOrNull() ?: return false
    if (layerCount !in 1..10_000 || blobCount !in layerCount..20_000) return false
    return lines.size - 2 >= layerCount
}


/** Uses the pinned model size when a CDN omits the HTTP Content-Length header. */
internal fun modelDownloadProgressFraction(received: Long, responseLength: Long, expectedBytes: Long): Float {
    val denominator = if (responseLength > 0L) responseLength else expectedBytes
    if (denominator <= 0L) return 0f
    return (received.toDouble() / denominator.toDouble()).toFloat().coerceIn(0f, 1f)
}
