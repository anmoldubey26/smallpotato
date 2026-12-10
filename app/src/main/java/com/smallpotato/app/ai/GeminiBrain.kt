package com.smallpotato.app.ai

import com.smallpotato.app.model.AiProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

object GeminiBrain {

    val STATIC_FALLBACK_MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-3.6-flash",
        "gemini-3.8-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.0-flash-lite",
        "gemini-2.0-flash"
    )

    fun streamGemini(
        apiKey: String,
        model: String,
        systemInstruction: String,
        contents: JSONArray,
        stream: Boolean,
        maxOutputTokens: Int = 600,
        disableThinking: Boolean = true,
        onUsage: (Int, Int, Int) -> Unit = { _, _, _ -> },
        onChunk: (String) -> Unit
    ): String {
        return try {
            executeStreamGemini(
                apiKey = apiKey,
                model = model,
                systemInstruction = systemInstruction,
                contents = contents,
                stream = stream,
                maxOutputTokens = maxOutputTokens,
                includeThinkingConfig = disableThinking,
                onUsage = onUsage,
                onChunk = onChunk
            )
        } catch (e: ProviderHttpException) {
            if (e.code == 400 && disableThinking && e.message.contains("thinking", ignoreCase = true)) {
                executeStreamGemini(
                    apiKey = apiKey,
                    model = model,
                    systemInstruction = systemInstruction,
                    contents = contents,
                    stream = stream,
                    maxOutputTokens = maxOutputTokens,
                    includeThinkingConfig = false,
                    onUsage = onUsage,
                    onChunk = onChunk
                )
            } else {
                throw e
            }
        }
    }

    private fun executeStreamGemini(
        apiKey: String,
        model: String,
        systemInstruction: String,
        contents: JSONArray,
        stream: Boolean,
        maxOutputTokens: Int,
        includeThinkingConfig: Boolean,
        onUsage: (Int, Int, Int) -> Unit,
        onChunk: (String) -> Unit
    ): String {
        val isGemma = model.contains("gemma", ignoreCase = true)
        val endpoint = if (stream) "streamGenerateContent?alt=sse" else "generateContent"
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:$endpoint")

        val finalContents = if (isGemma && contents.length() > 0) {
            val copy = JSONArray()
            for (i in 0 until contents.length()) {
                val turn = JSONObject(contents.getJSONObject(i).toString())
                if (i == 0) {
                    val parts = turn.getJSONArray("parts")
                    val firstPart = parts.getJSONObject(0)
                    val orig = firstPart.optString("text", "")
                    firstPart.put("text", "$systemInstruction\n\n---\n$orig")
                }
                copy.put(turn)
            }
            copy
        } else {
            contents
        }

        val genConfig = JSONObject().apply {
            put("temperature", 0.78)
            if (maxOutputTokens > 0) put("maxOutputTokens", maxOutputTokens)
            if (includeThinkingConfig && !isGemma) {
                buildMinimalThinkingConfig(model)?.let { put("thinkingConfig", it) }
            }
        }

        val payload = JSONObject().apply {
            if (!isGemma) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                })
            }
            put("contents", finalContents)
            put("generationConfig", genConfig)
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 35_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }

        val code = conn.responseCode
        if (code !in 200..299) {
            val errBody = BufferedReader(InputStreamReader(conn.errorStream ?: conn.inputStream)).use { it.readText() }
            throw ProviderHttpException(code, extractErrorMessage(errBody) ?: "Gemini HTTP $code")
        }

        var promptTokens = 0
        var outputTokens = 0
        var cachedTokens = 0

        if (!stream) {
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val root = JSONObject(body)
            root.optJSONObject("usageMetadata")?.let { u ->
                promptTokens = u.optInt("promptTokenCount", promptTokens)
                outputTokens = u.optInt("candidatesTokenCount", 0) + u.optInt("thoughtsTokenCount", 0)
                cachedTokens = u.optInt("cachedContentTokenCount", cachedTokens)
            }
            onUsage(promptTokens, outputTokens, cachedTokens)
            val text = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?: ""
            onChunk(text)
            return text
        }

        val sb = StringBuilder()
        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                val trimmed = line.trim()
                if (!trimmed.startsWith("data:")) continue
                val data = trimmed.removePrefix("data:").trim()
                if (data.isEmpty() || data == "[DONE]") continue
                try {
                    val obj = JSONObject(data)
                    obj.optJSONObject("usageMetadata")?.let { u ->
                        promptTokens = u.optInt("promptTokenCount", promptTokens)
                        outputTokens = u.optInt("candidatesTokenCount", 0) + u.optInt("thoughtsTokenCount", 0)
                        cachedTokens = u.optInt("cachedContentTokenCount", cachedTokens)
                    }
                    val partsArr = obj.optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                    if (partsArr != null) {
                        for (i in 0 until partsArr.length()) {
                            val p = partsArr.optJSONObject(i) ?: continue
                            if (p.optBoolean("thought", false)) continue
                            val chunk = p.optString("text")
                            if (chunk.isNotEmpty()) {
                                sb.append(chunk)
                                onChunk(chunk)
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }
        }
        onUsage(promptTokens, outputTokens, cachedTokens)
        return sb.toString()
    }

    fun callGeminiVision(
        apiKey: String,
        model: String,
        prompt: String,
        base64Jpeg: String,
        maxOutputTokens: Int = 800,
        disableThinking: Boolean = true,
        onUsage: (Int, Int, Int) -> Unit = { _, _, _ -> }
    ): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val parts = JSONArray().apply {
            put(JSONObject().put("text", prompt))
            put(
                JSONObject().put(
                    "inline_data",
                    JSONObject().apply {
                        put("mime_type", "image/jpeg")
                        put("data", base64Jpeg)
                    }
                )
            )
        }
        val genConfig = JSONObject().apply {
            put("temperature", 0.3)
            if (maxOutputTokens > 0) put("maxOutputTokens", maxOutputTokens)
            if (disableThinking && !model.contains("gemma", ignoreCase = true)) {
                buildMinimalThinkingConfig(model)?.let { put("thinkingConfig", it) }
            }
        }
        val payload = JSONObject().apply {
            put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            put("generationConfig", genConfig)
        }
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 20_000
            readTimeout = 35_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", apiKey.trim())
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
        if (code !in 200..299) {
            val err = extractErrorMessage(body) ?: "Gemini Vision HTTP $code"
            if (code == 400 && disableThinking && err.contains("thinking", ignoreCase = true)) {
                return callGeminiVision(apiKey, model, prompt, base64Jpeg, maxOutputTokens, false, onUsage)
            }
            throw ProviderHttpException(code, err)
        }
        val root = JSONObject(body)
        root.optJSONObject("usageMetadata")?.let { u ->
            onUsage(
                u.optInt("promptTokenCount", 0),
                u.optInt("candidatesTokenCount", 0) + u.optInt("thoughtsTokenCount", 0),
                u.optInt("cachedContentTokenCount", 0)
            )
        }
        return root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text")
            ?: ""
    }

    private fun buildMinimalThinkingConfig(model: String): JSONObject? {
        val low = model.lowercase(Locale.US)
        return when {
            low.contains("gemini-3") || low.contains("gemini-4") -> JSONObject().apply {
                put("thinkingLevel", "minimal")
                put("includeThoughts", false)
            }
            low.contains("gemini-2.5") -> JSONObject().apply {
                put("thinkingBudget", 0)
                put("includeThoughts", false)
            }
            else -> null
        }
    }

    suspend fun testKeyAndFindWorkingModels(apiKey: String): Result<ProviderDiscoveryResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please paste your Gemini API key first."))
        }
        val listRes = fetchModelsListRaw(apiKey)
        if (listRes.isFailure) {
            return@withContext Result.failure(listRes.exceptionOrNull() ?: RuntimeException("Failed to reach Gemini API"))
        }
        val models = listRes.getOrThrow()
        val probeOrder = linkedSetOf<String>().apply {
            addAll(STATIC_FALLBACK_MODELS)
            addAll(models)
        }.take(4)

        var workingModel: String? = null
        var lastErrMsg: String? = null
        for (m in probeOrder) {
            try {
                val probeContents = JSONArray().put(
                    JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", "OK")))
                )
                streamGemini(
                    apiKey = apiKey.trim(),
                    model = m,
                    systemInstruction = "",
                    contents = probeContents,
                    stream = false,
                    maxOutputTokens = 16,
                    disableThinking = true
                ) {}
                workingModel = m
                break
            } catch (e: Exception) {
                lastErrMsg = e.message
            }
        }
        val statusMsg = if (workingModel != null) {
            "Working Gemini free model selected: $workingModel ✓"
        } else {
            "Key valid, but Google returned quota/plan limit on tested models (${lastErrMsg?.take(90) ?: "limit 0"}). Consider adding a free Groq key!"
        }
        Result.success(
            ProviderDiscoveryResult(
                provider = AiProvider.GEMINI,
                availableModels = models,
                workingModel = workingModel,
                statusMessage = statusMsg
            )
        )
    }

    fun fetchModelsListRaw(apiKey: String): Result<List<String>> {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            if (code !in 200..299) {
                return Result.failure(RuntimeException(extractErrorMessage(body) ?: "HTTP $code"))
            }
            val modelsArr = JSONObject(body).optJSONArray("models") ?: JSONArray()
            val names = mutableListOf<String>()
            for (i in 0 until modelsArr.length()) {
                val m = modelsArr.getJSONObject(i)
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                var ok = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        ok = true; break
                    }
                }
                if (ok) {
                    val rawName = m.optString("name").removePrefix("models/")
                    val lower = rawName.lowercase(Locale.US)
                    val isTextChat = (lower.contains("gemini") || lower.contains("gemma")) &&
                        !lower.contains("image") && !lower.contains("tts") &&
                        !lower.contains("audio") && !lower.contains("robotics") &&
                        !lower.contains("computer-use") && !lower.contains("embedding")
                    if (isTextChat) names.add(rawName)
                }
            }
            val sorted = names.sortedWith(
                compareBy<String>(
                    { !it.contains("flash-lite", ignoreCase = true) },
                    { !it.contains("flash", ignoreCase = true) },
                    { !it.contains("gemma", ignoreCase = true) }
                )
            )
            Result.success(sorted)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun extractErrorMessage(body: String): String? {
        return try {
            JSONObject(body).optJSONObject("error")?.optString("message")
        } catch (_: Exception) {
            null
        }
    }
}
