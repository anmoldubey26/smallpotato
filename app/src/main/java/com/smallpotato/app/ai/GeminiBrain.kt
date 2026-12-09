package com.smallpotato.app.ai

import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object GeminiBrain {

    suspend fun processUserMessage(
        userText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        recentMessages: List<ChatMessage>
    ): BrainResult = withContext(Dispatchers.IO) {
        if (settings.offlineFallbackOnly || settings.geminiApiKey.isBlank()) {
            val note = if (settings.geminiApiKey.isBlank()) {
                "Offline smart mode — paste your free Gemini key in Settings anytime"
            } else null
            return@withContext LocalParser.parseOffline(userText, settings, activeTasks, note)
        }

        return@withContext try {
            val responseJson = callGeminiApi(userText, settings, activeTasks, recentMessages)
            parseGeminiResponse(responseJson, settings, activeTasks, userText)
        } catch (e: Exception) {
            val shortErr = e.message?.take(60) ?: "network issue"
            LocalParser.parseOffline(
                userText,
                settings,
                activeTasks,
                "Saved via offline fallback: $shortErr"
            )
        }
    }

    suspend fun fetchAvailableModels(apiKey: String): Result<List<String>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please paste your API key first."))
        }
        return@withContext try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            if (code !in 200..299) {
                val msg = extractErrorMessage(body) ?: "HTTP $code"
                return@withContext Result.failure(RuntimeException(msg))
            }

            val root = JSONObject(body)
            val modelsArr = root.optJSONArray("models") ?: JSONArray()
            val names = mutableListOf<String>()
            for (i in 0 until modelsArr.length()) {
                val m = modelsArr.getJSONObject(i)
                val methods = m.optJSONArray("supportedGenerationMethods") ?: JSONArray()
                var supportsGenerate = false
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        supportsGenerate = true
                        break
                    }
                }
                if (supportsGenerate) {
                    val rawName = m.optString("name").removePrefix("models/")
                    if (rawName.contains("gemini", ignoreCase = true) || rawName.contains("gemma", ignoreCase = true)) {
                        names.add(rawName)
                    }
                }
            }
            if (names.isEmpty()) {
                Result.failure(RuntimeException("Key works, but no generateContent models returned."))
            } else {
                Result.success(names.sortedByDescending { it.contains("flash", ignoreCase = true) })
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGeminiApi(
        userText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        recentMessages: List<ChatMessage>
    ): String {
        val model = settings.geminiModel.trim().ifEmpty { "gemini-3.8-flash" }
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")

        val nowFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss (EEEE)", Locale.getDefault())
        val nowStr = nowFmt.format(Date())

        val taskSummary = if (activeTasks.isEmpty()) {
            "None yet."
        } else {
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            activeTasks.take(30).joinToString("\n") { t ->
                val rem = t.remindAtMillis?.let { dateFmt.format(Date(it)) } ?: "untimed"
                "- id=${t.id} | ${t.bucket.name} | [${t.category}] ${t.title} (${t.estimatedMinutes}m, remind=$rem)"
            }
        }

        val chatContext = recentMessages.takeLast(8).joinToString("\n") { m ->
            val who = if (m.sender == Sender.USER) "User" else "Bot"
            "$who: ${m.text.replace("\n", " ").take(180)}"
        }

        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nUSER CUSTOM INSTRUCTIONS (FOLLOW STRICTLY):\n${settings.customInstructions.trim()}\n"
        } else ""

        val systemInstruction = """
            ${settings.personality.promptStyle}
            $customBlock
            CONTEXT:
            - App name: Small Potato (an anti-guilt ADHD-friendly brain-dump & 10-minute spark companion).
            - Current local date/time: $nowStr
            - Current Energy Mode: ${settings.energyMode.name}
            - Default spark duration: ${settings.defaultSparkMinutes} minutes
            
            TASK BUCKETS:
            1. DEEP_TASK: multi-hour or heavy tasks (studying, long drawing sessions, deep work).
            2. MICRO_SPARK: low-friction small tasks meant to be done in short bursts (like "guitar 10 mins", "quick sketch 10 mins", tiny chores).
            3. IDEA_VAULT: vague "someday / I promised myself I'd try this" ideas with no urgency today.
            
            CURRENT ACTIVE TASKS:
            $taskSummary
            
            RECENT CHAT:
            $chatContext
            
            RULES:
            - Parse everything the user just said. One message may contain multiple tasks (split them cleanly!).
            - If the user asks for something to do now / says "bored", pick up to 3 active MICRO_SPARK / IDEA_VAULT tasks (if LOW_ENERGY, avoid DEEP_TASK) and list them warmly in `reply`, and optionally set `start_timer_task_id` ONLY if the user explicitly says "start X now".
            - If the user says they finished or want to drop an existing task, put its id in `complete_task_ids` or `drop_task_ids`.
            - If the user says they are tired / low energy / brain fried, set `set_energy_mode` to "LOW_ENERGY".
            - For `remind_at_iso`, output local ISO-8601 format WITHOUT timezone offset, e.g. "2026-12-09T19:00:00", or null if untimed.
            - Always respond ONLY with valid JSON matching this exact schema:
            {
              "reply": "string (short, natural chat reply in your active personality)",
              "set_energy_mode": "LOW_ENERGY" | "NORMAL" | null,
              "create_tasks": [
                {
                  "title": "short task title",
                  "details": "extra context or empty string",
                  "bucket": "DEEP_TASK" | "MICRO_SPARK" | "IDEA_VAULT",
                  "category": "Study" | "Drawing" | "Music" | "Life" | "Health" | "General",
                  "estimated_minutes": 10,
                  "remind_at_iso": "yyyy-MM-ddTHH:mm:ss" | null
                }
              ],
              "complete_task_ids": [123],
              "drop_task_ids": [124],
              "start_timer_task_id": null
            }
        """.trimIndent()

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            })
            put("contents", JSONArray().put(
                JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userText)))
                }
            ))
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.7)
                put("responseMimeType", "application/json")
            })
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 20_000
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("x-goog-api-key", settings.geminiApiKey.trim())
        }

        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payload.toString())
        }

        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
        if (code !in 200..299) {
            throw RuntimeException(extractErrorMessage(body) ?: "Gemini HTTP $code")
        }

        val outer = JSONObject(body)
        val candidates = outer.optJSONArray("candidates")
            ?: throw RuntimeException("Empty Gemini response")
        val content = candidates.getJSONObject(0).getJSONObject("content")
        val parts = content.getJSONArray("parts")
        return parts.getJSONObject(0).getString("text")
    }

    private fun parseGeminiResponse(
        rawJsonText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        originalUserText: String
    ): BrainResult {
        val cleaned = rawJsonText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val json = try {
            JSONObject(cleaned)
        } catch (_: Exception) {
            return LocalParser.parseOffline(originalUserText, settings, activeTasks, "AI JSON fallback")
        }

        val reply = json.optString("reply").ifBlank { "Got it, saved!" }
        val energyRaw = json.optString("set_energy_mode", "")
        val energy = when (energyRaw.uppercase(Locale.getDefault())) {
            "LOW_ENERGY" -> EnergyMode.LOW_ENERGY
            "NORMAL" -> EnergyMode.NORMAL
            else -> null
        }

        val createList = mutableListOf<ParsedTaskDraft>()
        val createArr = json.optJSONArray("create_tasks") ?: JSONArray()
        for (i in 0 until createArr.length()) {
            val obj = createArr.optJSONObject(i) ?: continue
            val title = obj.optString("title").trim()
            if (title.isEmpty()) continue
            val bucket = TaskBucket.fromString(obj.optString("bucket"))
            val defaultMins = if (bucket == TaskBucket.DEEP_TASK) 60 else settings.defaultSparkMinutes
            val mins = obj.optInt("estimated_minutes", defaultMins).coerceIn(1, 480)
            val iso = obj.optString("remind_at_iso", "").takeIf {
                it.isNotBlank() && !it.equals("null", ignoreCase = true)
            }
            createList.add(
                ParsedTaskDraft(
                    title = title,
                    details = obj.optString("details", ""),
                    bucket = bucket,
                    category = obj.optString("category", "General").ifBlank { "General" },
                    estimatedMinutes = mins,
                    remindAtMillis = parseLocalIso(iso)
                )
            )
        }

        val completeIds = mutableListOf<Long>()
        val compArr = json.optJSONArray("complete_task_ids") ?: JSONArray()
        for (i in 0 until compArr.length()) {
            val id = compArr.optLong(i, -1L)
            if (id > 0L) completeIds.add(id)
        }

        val dropIds = mutableListOf<Long>()
        val dropArr = json.optJSONArray("drop_task_ids") ?: JSONArray()
        for (i in 0 until dropArr.length()) {
            val id = dropArr.optLong(i, -1L)
            if (id > 0L) dropIds.add(id)
        }

        val startTimerId = json.optLong("start_timer_task_id", -1L).takeIf { it > 0L }

        return BrainResult(
            reply = reply,
            setEnergyMode = energy,
            tasksToCreate = createList,
            completeTaskIds = completeIds,
            dropTaskIds = dropIds,
            startTimerTaskId = startTimerId,
            usedFallback = false
        )
    }

    private fun parseLocalIso(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd'T'HH:mm",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd HH:mm"
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
                val parsed = fmt.parse(iso.trim().take(19))
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    private fun extractErrorMessage(body: String): String? {
        return try {
            JSONObject(body).optJSONObject("error")?.optString("message")
        } catch (_: Exception) {
            null
        }
    }
}
