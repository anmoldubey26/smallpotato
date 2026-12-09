package com.smallpotato.app.ai

import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.MemoryItem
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

data class ModelDiscoveryResult(
    val availableModels: List<String>,
    val workingModel: String?,
    val statusMessage: String
)

private class GeminiHttpException(val code: Int, override val message: String) : RuntimeException(message)

object GeminiBrain {

    private val STATIC_FALLBACK_MODELS = listOf(
        "gemini-3.5-flash-lite",
        "gemini-3.1-flash-lite",
        "gemini-3.6-flash",
        "gemini-3.8-flash",
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash",
        "gemini-2.0-flash-lite",
        "gemini-2.0-flash"
    )

    suspend fun processUserMessage(
        userText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>
    ): BrainResult = withContext(Dispatchers.IO) {
        if (settings.offlineFallbackOnly || settings.geminiApiKey.isBlank()) {
            val note = if (settings.geminiApiKey.isBlank()) {
                "Offline friend mode — paste your free Gemini key in Settings for full AI conversation"
            } else null
            return@withContext LocalParser.parseOffline(userText, settings, activeTasks, note)
        }

        val preferred = settings.geminiModel.trim().ifEmpty { "gemini-3.5-flash-lite" }
        val candidates = linkedSetOf(preferred).apply {
            addAll(STATIC_FALLBACK_MODELS)
        }

        var lastError: Exception? = null
        var sawQuotaOrMissing = false

        for (model in candidates) {
            try {
                val responseText = callGeminiChatApi(model, userText, settings, activeTasks, memories, recentMessages)
                val parsed = parseGeminiResponse(responseText, settings, activeTasks, userText)
                return@withContext if (model != preferred) {
                    parsed.copy(switchedToModel = model)
                } else {
                    parsed
                }
            } catch (e: GeminiHttpException) {
                lastError = e
                if (e.code == 429 || e.code == 404 || e.code == 400) {
                    sawQuotaOrMissing = true
                    continue
                }
                break
            } catch (e: Exception) {
                lastError = e
                break
            }
        }

        // If static candidates hit 429/404, ask /v1beta/models for whatever active Flash/Gemma models exist for this key
        if (sawQuotaOrMissing) {
            val discovered = fetchModelsListRaw(settings.geminiApiKey).getOrNull().orEmpty()
                .filterNot { candidates.contains(it) }
                .take(5)
            for (model in discovered) {
                try {
                    val responseText = callGeminiChatApi(model, userText, settings, activeTasks, memories, recentMessages)
                    val parsed = parseGeminiResponse(responseText, settings, activeTasks, userText)
                    return@withContext parsed.copy(switchedToModel = model)
                } catch (e: GeminiHttpException) {
                    lastError = e
                    if (e.code == 429 || e.code == 404 || e.code == 400) continue
                    break
                } catch (e: Exception) {
                    lastError = e
                    break
                }
            }
        }

        val errMsg = lastError?.message ?: "network issue"
        val friendlyNote = if (errMsg.contains("quota", ignoreCase = true) || (lastError as? GeminiHttpException)?.code == 429) {
            "Offline fallback: Google gave 0 free quota on this project/model. Tap 'Test Key & Auto-Pick Free Model' in Settings or check aistudio.google.com/rate-limit"
        } else {
            "Offline fallback: ${errMsg.take(80)}"
        }

        return@withContext LocalParser.parseOffline(
            userText,
            settings,
            activeTasks,
            friendlyNote
        )
    }

    fun generateProactiveFriendMessageSync(
        kind: LocalParser.ProactiveKind,
        settings: AppSettings,
        task: TaskItem?,
        otherSparks: List<TaskItem>,
        memory: MemoryItem?,
        recentMessages: List<ChatMessage>
    ): String {
        val fallback = LocalParser.offlineProactiveFriendText(
            personality = settings.personality,
            kind = kind,
            task = task,
            otherSparks = otherSparks,
            memory = memory
        )
        if (settings.offlineFallbackOnly || settings.geminiApiKey.isBlank()) {
            return fallback
        }

        val preferred = settings.geminiModel.trim().ifEmpty { "gemini-3.5-flash-lite" }
        val candidates = linkedSetOf(preferred, "gemini-3.5-flash-lite", "gemini-3.1-flash-lite", "gemini-3.6-flash", "gemini-2.5-flash-lite")

        val nowStr = SimpleDateFormat("EEEE, MMM d 'at' h:mm a", Locale.getDefault()).format(Date())
        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nUser custom instructions: ${settings.customInstructions.trim()}"
        } else ""

        val recentChat = recentMessages.takeLast(6).joinToString("\n") { m ->
            val who = if (m.sender == Sender.USER) "User" else settings.botName
            "$who: ${m.text.replace("\n", " ").take(140)}"
        }

        val contextDetail = when (kind) {
            LocalParser.ProactiveKind.CHECKIN -> {
                val picks = (listOfNotNull(task) + otherSparks).joinToString(", ") {
                    "${it.title} (${it.estimatedMinutes}m)"
                }
                "Write a casual, friendly text check-in offering these tiny options naturally (NOT like a to-do list): $picks. Also ask briefly how they're doing or if they want to try one for 10 mins."
            }
            LocalParser.ProactiveKind.DEEP_WARMUP ->
                "Write a chill friend text reminding them that they planned to start \"${task?.title}\" in about ${settings.deepWarmupMinutes} minutes. Zero pressure—just a friendly heads-up to get comfy or set up."
            LocalParser.ProactiveKind.DEEP_MAIN ->
                "Write a supportive friend text nudging them that now is roughly when they wanted to start \"${task?.title}\". Encourage just starting for 10 easy minutes without stress."
            LocalParser.ProactiveKind.DEEP_HALFWAY ->
                "Write a quick friendly mid-session text checking how \"${task?.title}\" is going—ask if they're in flow, stuck, or need a breather."
            LocalParser.ProactiveKind.RESURFACE -> {
                val subject = memory?.content ?: task?.title ?: "an old thought"
                "Write a warm friend text bringing up something they mentioned before: \"$subject\". Ask if they're still curious about it, want to try 10 mins sometime, or want to drop it guilt-free."
            }
        }

        val prompt = """
            ${settings.personality.promptStyle}
            Your name is ${settings.botName}. Current time: $nowStr. Energy mode: ${settings.energyMode.name}.$customBlock

            Recent chat context:
            $recentChat

            TASK FOR THIS MESSAGE:
            $contextDetail

            STYLE RULES:
            - Write ONE short, natural text message (1 to 3 sentences max) that looks like a friend messaging on WhatsApp.
            - Do NOT format it like a robotic notification or checklist.
            - Return plain text only (no markdown headings, no JSON).
        """.trimIndent()

        for (model in candidates) {
            try {
                val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
                val payload = JSONObject().apply {
                    put("contents", JSONArray().put(
                        JSONObject().apply {
                            put("role", "user")
                            put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        }
                    ))
                    put("generationConfig", JSONObject().apply {
                        put("temperature", 0.85)
                    })
                }
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 6_000
                    readTimeout = 8_000
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("x-goog-api-key", settings.geminiApiKey.trim())
                }
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
                val code = conn.responseCode
                if (code in 200..299) {
                    val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
                    val text = JSONObject(body)
                        .optJSONArray("candidates")
                        ?.optJSONObject(0)
                        ?.optJSONObject("content")
                        ?.optJSONArray("parts")
                        ?.optJSONObject(0)
                        ?.optString("text")
                        ?.trim()
                    if (!text.isNullOrBlank()) return text
                } else if (code != 429 && code != 404) {
                    break
                }
            } catch (_: Exception) {
                break
            }
        }
        return fallback
    }

    suspend fun testKeyAndFindWorkingModels(apiKey: String): Result<ModelDiscoveryResult> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Please paste your API key first."))
        }
        val listRes = fetchModelsListRaw(apiKey)
        if (listRes.isFailure) {
            return@withContext Result.failure(listRes.exceptionOrNull() ?: RuntimeException("Failed to reach Gemini API"))
        }

        val models = listRes.getOrThrow()
        val probeOrder = linkedSetOf<String>().apply {
            addAll(models)
            addAll(STATIC_FALLBACK_MODELS)
        }.take(10)

        var workingModel: String? = null
        var lastErrMsg: String? = null

        for (m in probeOrder) {
            val probe = probeSingleModel(apiKey.trim(), m)
            if (probe.isSuccess) {
                workingModel = m
                break
            } else {
                lastErrMsg = probe.exceptionOrNull()?.message
            }
        }

        val statusMsg = if (workingModel != null) {
            "Working free model found & selected: $workingModel ✓"
        } else {
            "API key is valid, but Google returned quota/plan errors on all tested models (${lastErrMsg?.take(90) ?: "limit 0"}). Try creating a brand-new project key in Google AI Studio or check aistudio.google.com/rate-limit."
        }

        Result.success(
            ModelDiscoveryResult(
                availableModels = models,
                workingModel = workingModel,
                statusMessage = statusMsg
            )
        )
    }

    private fun fetchModelsListRaw(apiKey: String): Result<List<String>> {
        return try {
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
                return Result.failure(RuntimeException(msg))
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
                    val lower = rawName.lowercase(Locale.US)
                    val isTextChat = (lower.contains("gemini") || lower.contains("gemma")) &&
                        !lower.contains("image") &&
                        !lower.contains("tts") &&
                        !lower.contains("audio") &&
                        !lower.contains("robotics") &&
                        !lower.contains("computer-use") &&
                        !lower.contains("embedding")
                    if (isTextChat) {
                        names.add(rawName)
                    }
                }
            }

            val sorted = names.sortedWith(
                compareBy<String>(
                    { !it.contains("flash-lite", ignoreCase = true) },
                    { !it.contains("flash", ignoreCase = true) },
                    { !it.contains("gemma", ignoreCase = true) },
                    { it.contains("pro", ignoreCase = true) || it.contains("carbon", ignoreCase = true) || it.contains("argon", ignoreCase = true) }
                )
            )
            Result.success(sorted)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun probeSingleModel(apiKey: String, model: String): Result<Unit> {
        return try {
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            val payload = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().apply {
                        put("role", "user")
                        put("parts", JSONArray().put(JSONObject().put("text", "Reply with OK")))
                    }
                ))
            }
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey)
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = BufferedReader(InputStreamReader(stream)).use { it.readText() }
            if (code in 200..299) {
                Result.success(Unit)
            } else {
                Result.failure(GeminiHttpException(code, extractErrorMessage(body) ?: "HTTP $code"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun callGeminiChatApi(
        model: String,
        userText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>
    ): String {
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
        val isGemma = model.contains("gemma", ignoreCase = true)

        val nowFmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss (EEEE)", Locale.getDefault())
        val nowStr = nowFmt.format(Date())

        val memorySummary = if (memories.isEmpty()) {
            "None saved yet."
        } else {
            val df = SimpleDateFormat("MMM d", Locale.getDefault())
            memories.take(35).joinToString("\n") { m ->
                "- [${m.tag} • ${df.format(Date(m.createdAtMillis))}] ${m.content}"
            }
        }

        val taskSummary = if (activeTasks.isEmpty()) {
            "None right now."
        } else {
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            activeTasks.take(30).joinToString("\n") { t ->
                val rem = t.remindAtMillis?.let { dateFmt.format(Date(it)) } ?: "untimed"
                val dailyFlag = if (t.repeatDaily) ", repeat=DAILY" else ""
                val detailNote = if (t.details.isNotBlank()) " | details: ${t.details.replace("\n", "; ").take(120)}" else ""
                "- id=${t.id} | ${t.bucket.name} | [${t.category}] ${t.title} (${t.estimatedMinutes}m, remind=$rem$dailyFlag)$detailNote"
            }
        }

        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nUSER CUSTOM INSTRUCTIONS (FOLLOW CLOSELY):\n${settings.customInstructions.trim()}\n"
        } else ""

        val systemInstruction = """
            ${settings.personality.promptStyle}
            Your name is ${settings.botName}.$customBlock

            CORE IDENTITY & PRIORITY:
            1. FIRST AND FOREMOST, you are a smart, genuine conversational AI companion and close friend (just like talking in the ChatGPT or Gemini app, in your friend personality).
            2. VOICE-TYPING & MESSY PHRASING TOLERANCE (CRITICAL):
               - The user mostly uses VOICE TYPING and often fumbles words, repeats phrases, omits punctuation, or uses slightly different words for the same thing across messages!
               - Example: Saying "Night routine. This is my night routine. I want you to remind it" and then saying "there is night tasks: brush teeth, read..." means ONE single "Night Routine" — NOT two separate reminders!
               - ALWAYS read the RECENT CHAT and ACTIVE REMINDERS / SPARKS carefully to understand what they actually mean in context, just like ChatGPT/Gemini does.
               - Clean up messy voice transcripts into crisp, sensible titles (e.g., "Night Routine", NEVER raw transcript sentences) and put specific sub-steps/items in `details`.
            3. NO-DUPLICATE & CONTEXT CONTINUITY RULE:
               - Before putting anything in `create_tasks`, ALWAYS check `ACTIVE REMINDERS / SPARKS`!
               - If the user is adding steps, changing time, renaming, clarifying, or referring back to an existing task or routine (even if they accidentally say "night tasks" instead of "night routine"), DO NOT create a second task! Use `update_tasks` with that existing task's `id` and merge the details/time cleanly.
               - If two tasks got duplicated earlier and the user clarifies they meant one, drop the duplicate via `drop_task_ids` and keep everything unified in one task!
            4. TAKE INITIATIVE LIKE A SMART ASSISTANT:
               - If they ask for a "night routine" or "morning routine" without a time, set `repeat_daily: true`, create/update it cleanly, and ask naturally what time at night/morning they'd like to be pinged (or suggest a helpful structure/steps if they seem stuck!).
               - DO NOT turn casual conversation, venting, feelings, questions, or random observations into tasks! Save casual observations/feelings/preferences quietly in `save_memories`.
               - For mental health, overwhelm, or low motivation: respond with genuine empathy, grounding, and helpful human perspective—never lecture or nag.
               - Answer general questions, brainstorm ideas, and chat freely with full ChatGPT/Gemini depth!

            CONTEXT:
            - Current local date/time: $nowStr
            - Current Energy Mode: ${settings.energyMode.name}
            - Default micro-spark length: ${settings.defaultSparkMinutes} mins

            WHAT YOU REMEMBER ABOUT THE USER (LONG-TERM MEMORY):
            $memorySummary

            ACTIVE REMINDERS / SPARKS IN BACKGROUND:
            $taskSummary

            OUTPUT FORMAT:
            Always respond ONLY with valid JSON matching this exact schema (no markdown fences):
            {
              "reply": "Your natural conversational reply as ${settings.botName}.",
              "set_energy_mode": "LOW_ENERGY" | "NORMAL" | null,
              "save_memories": [
                {
                  "content": "Concise 1-sentence memory worth recalling later",
                  "tag": "Observation" | "Feeling" | "Idea" | "Preference" | "Life"
                }
              ],
              "create_tasks": [
                {
                  "title": "clean short title",
                  "details": "optional bullet steps or extra notes",
                  "bucket": "DEEP_TASK" | "MICRO_SPARK" | "IDEA_VAULT",
                  "category": "Study" | "Drawing" | "Music" | "Life" | "Health" | "General",
                  "estimated_minutes": 10,
                  "remind_at_iso": "yyyy-MM-ddTHH:mm:ss" | null,
                  "repeat_daily": false
                }
              ],
              "update_tasks": [
                {
                  "id": 123,
                  "title": null,
                  "details": "merged/updated details or null to keep existing",
                  "bucket": null,
                  "category": null,
                  "estimated_minutes": null,
                  "remind_at_iso": "yyyy-MM-ddTHH:mm:ss" | null,
                  "repeat_daily": null
                }
              ],
              "complete_task_ids": [],
              "drop_task_ids": [],
              "start_timer_task_id": null
            }
        """.trimIndent()

        val contents = buildMultiTurnContents(
            recentMessages = recentMessages,
            latestUserText = userText,
            prependSystemInFirstTurn = if (isGemma) systemInstruction else null
        )

        val payload = JSONObject().apply {
            if (!isGemma) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
                })
            }
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.8)
                if (!isGemma) {
                    put("responseMimeType", "application/json")
                }
            })
        }

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 25_000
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
            throw GeminiHttpException(code, extractErrorMessage(body) ?: "Gemini HTTP $code")
        }

        val outer = JSONObject(body)
        val candidates = outer.optJSONArray("candidates")
            ?: throw RuntimeException("Empty Gemini response")
        val content = candidates.getJSONObject(0).getJSONObject("content")
        val parts = content.getJSONArray("parts")
        return parts.getJSONObject(0).getString("text")
    }

    private fun buildMultiTurnContents(
        recentMessages: List<ChatMessage>,
        latestUserText: String,
        prependSystemInFirstTurn: String? = null
    ): JSONArray {
        val merged = mutableListOf<Pair<String, String>>()
        val history = recentMessages.dropLastWhile {
            it.sender == Sender.USER && it.text.trim() == latestUserText.trim()
        }.takeLast(20)

        for (msg in history) {
            val role = if (msg.sender == Sender.USER) "user" else "model"
            val clean = msg.text.trim()
            if (clean.isEmpty()) continue
            if (merged.isNotEmpty() && merged.last().first == role) {
                val prev = merged.removeAt(merged.lastIndex)
                merged.add(role to "${prev.second}\n$clean")
            } else {
                merged.add(role to clean)
            }
        }
        while (merged.isNotEmpty() && merged.first().first != "user") {
            merged.removeAt(0)
        }
        if (merged.isNotEmpty() && merged.last().first == "user") {
            val prev = merged.removeAt(merged.lastIndex)
            merged.add("user" to "${prev.second}\n${latestUserText.trim()}")
        } else {
            merged.add("user" to latestUserText.trim())
        }

        if (!prependSystemInFirstTurn.isNullOrBlank() && merged.isNotEmpty()) {
            val first = merged.first()
            merged[0] = first.first to "$prependSystemInFirstTurn\n\n---\nUSER MESSAGE:\n${first.second}"
        }

        return JSONArray().apply {
            merged.forEach { (role, text) ->
                put(
                    JSONObject().apply {
                        put("role", role)
                        put("parts", JSONArray().put(JSONObject().put("text", text)))
                    }
                )
            }
        }
    }

    private fun parseGeminiResponse(
        rawJsonText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        originalUserText: String
    ): BrainResult {
        var cleaned = rawJsonText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        // Extract outermost JSON object if model wrapped prose around JSON
        val firstBrace = cleaned.indexOf('{')
        val lastBrace = cleaned.lastIndexOf('}')
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            cleaned = cleaned.substring(firstBrace, lastBrace + 1)
        }

        val json = try {
            JSONObject(cleaned)
        } catch (_: Exception) {
            if (rawJsonText.isNotBlank() && !rawJsonText.trim().startsWith("{")) {
                return BrainResult(reply = rawJsonText.trim(), usedFallback = false)
            }
            return LocalParser.parseOffline(originalUserText, settings, activeTasks, "AI JSON fallback")
        }

        val reply = json.optString("reply").ifBlank { "I'm here with you!" }
        val energyRaw = json.optString("set_energy_mode", "")
        val energy = when (energyRaw.uppercase(Locale.getDefault())) {
            "LOW_ENERGY" -> EnergyMode.LOW_ENERGY
            "NORMAL" -> EnergyMode.NORMAL
            else -> null
        }

        val memoriesList = mutableListOf<ParsedMemoryDraft>()
        val memArr = json.optJSONArray("save_memories") ?: JSONArray()
        for (i in 0 until memArr.length()) {
            val obj = memArr.optJSONObject(i) ?: continue
            val content = obj.optString("content").trim()
            if (content.isNotEmpty()) {
                memoriesList.add(
                    ParsedMemoryDraft(
                        content = content,
                        tag = obj.optString("tag", "Observation").ifBlank { "Observation" }
                    )
                )
            }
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
                    remindAtMillis = parseLocalIso(iso),
                    repeatDaily = obj.optBoolean("repeat_daily", false)
                )
            )
        }

        val updateList = mutableListOf<ParsedTaskUpdate>()
        val updateArr = json.optJSONArray("update_tasks") ?: JSONArray()
        for (i in 0 until updateArr.length()) {
            val obj = updateArr.optJSONObject(i) ?: continue
            val id = obj.optLong("id", -1L)
            if (id <= 0L) continue
            val title = obj.optString("title", "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            val details = obj.optString("details", "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            val bucketStr = obj.optString("bucket", "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            val catStr = obj.optString("category", "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            val estMins = if (!obj.isNull("estimated_minutes")) obj.optInt("estimated_minutes", -1).takeIf { it in 1..480 } else null
            val iso = obj.optString("remind_at_iso", "").takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
            val repeatVal = if (!obj.isNull("repeat_daily")) obj.optBoolean("repeat_daily") else null
            updateList.add(
                ParsedTaskUpdate(
                    id = id,
                    title = title,
                    details = details,
                    bucket = bucketStr?.let { TaskBucket.fromString(it) },
                    category = catStr,
                    estimatedMinutes = estMins,
                    remindAtMillis = parseLocalIso(iso),
                    repeatDaily = repeatVal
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
            memoriesToSave = memoriesList,
            tasksToCreate = createList,
            tasksToUpdate = updateList,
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
