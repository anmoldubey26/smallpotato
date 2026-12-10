package com.smallpotato.app.ai

import com.smallpotato.app.model.AiProvider
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class ProviderHttpException(val code: Int, override val message: String) : RuntimeException(message)

object OpenAiCompatClient {

    private fun baseUrl(provider: AiProvider): String = when (provider) {
        AiProvider.GROQ -> "https://api.groq.com/openai/v1"
        AiProvider.OPENROUTER -> "https://openrouter.ai/api/v1"
        AiProvider.MISTRAL -> "https://api.mistral.ai/v1"
        AiProvider.GEMINI -> ""
    }

    fun streamChat(
        provider: AiProvider,
        apiKey: String,
        model: String,
        messagesArray: JSONArray,
        stream: Boolean,
        maxTokens: Int = 600,
        onUsage: (Int, Int) -> Unit = { _, _ -> },
        onChunk: (String) -> Unit
    ): String {
        val url = URL("${baseUrl(provider)}/chat/completions")
        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messagesArray)
            put("temperature", 0.78)
            if (maxTokens > 0) put("max_tokens", maxTokens)
            put("stream", stream)
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 35_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            if (provider == AiProvider.OPENROUTER) {
                setRequestProperty("HTTP-Referer", "https://smallpotato.app")
                setRequestProperty("X-Title", "Small Potato")
            }
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
        val code = conn.responseCode
        if (code !in 200..299) {
            val errBody = BufferedReader(InputStreamReader(conn.errorStream ?: conn.inputStream)).use { it.readText() }
            throw ProviderHttpException(code, extractError(errBody) ?: "${provider.displayName} HTTP $code")
        }

        if (!stream) {
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val root = JSONObject(body)
            root.optJSONObject("usage")?.let { u ->
                onUsage(u.optInt("prompt_tokens", 0), u.optInt("completion_tokens", 0))
            }
            val content = root
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?: ""
            onChunk(content)
            return content
        }

        val sb = StringBuilder()
        var promptTok = 0
        var outTok = 0
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (!trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data == "[DONE]") break
                if (data.isEmpty()) continue
                try {
                    val obj = JSONObject(data)
                    obj.optJSONObject("usage")?.let { u ->
                        promptTok = u.optInt("prompt_tokens", promptTok)
                        outTok = u.optInt("completion_tokens", outTok)
                    }
                    val delta = obj.optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("delta")
                        ?.optString("content")
                    if (!delta.isNullOrEmpty()) {
                        sb.append(delta)
                        onChunk(delta)
                    }
                } catch (_: Exception) {
                }
            }
        }
        onUsage(promptTok, outTok)
        return sb.toString()
    }

    fun callVision(
        provider: AiProvider,
        apiKey: String,
        model: String,
        prompt: String,
        base64Jpeg: String,
        maxTokens: Int = 800,
        onUsage: (Int, Int) -> Unit = { _, _ -> }
    ): String {
        val url = URL("${baseUrl(provider)}/chat/completions")
        val contentArr = JSONArray().apply {
            put(JSONObject().apply {
                put("type", "text")
                put("text", prompt)
            })
            put(JSONObject().apply {
                put("type", "image_url")
                put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$base64Jpeg"))
            })
        }
        val messages = JSONArray().put(
            JSONObject().apply {
                put("role", "user")
                put("content", contentArr)
            }
        )
        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messages)
            put("temperature", 0.3)
            if (maxTokens > 0) put("max_tokens", maxTokens)
        }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 35_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            if (provider == AiProvider.OPENROUTER) {
                setRequestProperty("HTTP-Referer", "https://smallpotato.app")
                setRequestProperty("X-Title", "Small Potato")
            }
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
        if (code !in 200..299) {
            throw ProviderHttpException(code, extractError(body) ?: "${provider.displayName} Vision HTTP $code")
        }
        val root = JSONObject(body)
        root.optJSONObject("usage")?.let { u ->
            onUsage(u.optInt("prompt_tokens", 0), u.optInt("completion_tokens", 0))
        }
        return root
            .optJSONArray("choices")
            ?.optJSONObject(0)
            ?.optJSONObject("message")
            ?.optString("content")
            ?: ""
    }

    fun transcribeAudioWithGroq(apiKey: String, audioFile: File): Result<String> {
        if (apiKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Groq key required for Whisper"))
        }
        return try {
            val boundary = "----SmallPotatoBoundary${System.currentTimeMillis()}"
            val url = URL("https://api.groq.com/openai/v1/audio/transcriptions")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 20_000
                readTimeout = 30_000
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
                setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            }

            DataOutputStream(conn.outputStream).use { out ->
                // model field
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"model\"\r\n\r\n")
                out.writeBytes("whisper-large-v3-turbo\r\n")

                // response_format field
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"response_format\"\r\n\r\n")
                out.writeBytes("json\r\n")

                // file field
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"voice.m4a\"\r\n")
                out.writeBytes("Content-Type: audio/mp4\r\n\r\n")
                FileInputStream(audioFile).use { fis ->
                    val buf = ByteArray(4096)
                    var read: Int
                    while (fis.read(buf).also { read = it } != -1) {
                        out.write(buf, 0, read)
                    }
                }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            if (code !in 200..299) {
                return Result.failure(RuntimeException(extractError(body) ?: "Whisper HTTP $code"))
            }
            val text = JSONObject(body).optString("text", "").trim()
            if (text.isBlank()) Result.failure(RuntimeException("No speech detected"))
            else Result.success(text)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun fetchModels(provider: AiProvider, apiKey: String): Result<List<String>> {
        return try {
            val url = URL("${baseUrl(provider)}/models")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            if (code !in 200..299) {
                return Result.failure(RuntimeException(extractError(body) ?: "HTTP $code"))
            }
            val arr = JSONObject(body).optJSONArray("data") ?: JSONArray()
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val id = arr.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                if (id.isEmpty()) continue
                val low = id.lowercase(Locale.US)
                if (low.contains("whisper") || low.contains("guard") || low.contains("tts") || low.contains("embed")) continue
                if (provider == AiProvider.OPENROUTER && !low.endsWith(":free")) continue
                list.add(id)
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun testAndPickModel(
        provider: AiProvider,
        apiKey: String,
        staticFallbacks: List<String>
    ): Result<ProviderDiscoveryResult> {
        if (apiKey.isBlank()) {
            return Result.failure(IllegalArgumentException("Please paste your ${provider.displayName} API key first."))
        }
        val fetched = fetchModels(provider, apiKey).getOrElse { err ->
            if (staticFallbacks.isEmpty()) return Result.failure(err)
            staticFallbacks
        }
        val probeOrder = linkedSetOf<String>().apply {
            addAll(staticFallbacks)
            addAll(fetched)
        }.take(4)

        var working: String? = null
        var lastErr: String? = null
        for (m in probeOrder) {
            try {
                val probeMsgs = JSONArray().put(
                    JSONObject().put("role", "user").put("content", "OK")
                )
                streamChat(provider, apiKey, m, probeMsgs, stream = false, maxTokens = 16) {}
                working = m
                break
            } catch (e: Exception) {
                lastErr = e.message
            }
        }
        val msg = if (working != null) {
            "Working ${provider.displayName} model selected: $working ✓"
        } else {
            "${provider.displayName} check failed: ${lastErr?.take(100) ?: "no working free model"}"
        }
        return Result.success(
            ProviderDiscoveryResult(
                provider = provider,
                availableModels = fetched.ifEmpty { staticFallbacks },
                workingModel = working,
                statusMessage = msg
            )
        )
    }

    private fun extractError(body: String): String? {
        return try {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("message").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }
}
