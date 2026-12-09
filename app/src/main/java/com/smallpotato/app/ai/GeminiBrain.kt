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

object GeminiBrain {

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

        return@withContext try {
            val responseJson = callGeminiChatApi(userText, settings, activeTasks, memories, recentMessages)
            parseGeminiResponse(responseJson, settings, activeTasks, userText)
        } catch (e: Exception) {
            val shortErr = e.message?.take(60) ?: "network issue"
            LocalParser.parseOffline(
                userText,
                settings,
                activeTasks,
                "Offline fallback: $shortErr"
            )
        }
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

        return try {
            val model = settings.geminiModel.trim().ifEmpty { "gemini-3.8-flash" }
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")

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
                connectTimeout = 7_000
                readTimeout = 8_000
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", settings.geminiApiKey.trim())
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val code = conn.responseCode
            if (code !in 200..299) return fallback
            val body = BufferedReader(InputStreamReader(conn.inputStream)).use { it.readText() }
            val text = JSONObject(body)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
            text?.takeIf { it.isNotBlank() } ?: fallback
        } catch (_: Exception) {
            fallback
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

    private fun callGeminiChatApi(
        userText: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>
    ): String {
        val model = settings.geminiModel.trim().ifEmpty { "gemini-3.8-flash" }
        val url = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")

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
                "- id=${t.id} | ${t.bucket.name} | [${t.category}] ${t.title} (${t.estimatedMinutes}m, remind=$rem)"
            }
        }

        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nUSER CUSTOM INSTRUCTIONS (FOLLOW CLOSELY):\n${settings.customInstructions.trim()}\n"
        } else ""

        val systemInstruction = """
            ${settings.personality.promptStyle}
            Your name is ${settings.botName}.$customBlock

            CORE IDENTITY & PRIORITY:
            1. FIRST AND FOREMOST, you are a genuine conversational AI companion and close friend (like ChatGPT + a supportive friend on WhatsApp).
            2. The user talks to you about anything: how they are feeling, motivation levels, mental health struggles, random daily observations, creative brainstorming, life advice, or asking suggestions.
            3. DO NOT turn casual conversation, venting, feelings, questions, or random observations into tasks! Only create tasks/reminders when the user actually expresses wanting to do/remember an actionable task, habit, or timed reminder.
            4. When the user casually shares an observation, feeling, preference, personal story, or "someday" curiosity that isn't a scheduled task, quietly store a concise note in `save_memories` so you remember who they are across future chats and friendly check-ins!
            5. For mental health, overwhelm, or low motivation: respond with genuine empathy, emotional validation, gentle grounding/perspective, and practical tiny steps if helpful. Never judge, never lecture, and do not claim to be a licensed clinician if asked for medical diagnosis.
            6. Answer general questions, give creative suggestions, and hold rich back-and-forth conversations freely—don't force productivity talk into every reply!

            CONTEXT:
            - Current local date/time: $nowStr
            - Current Energy Mode: ${settings.energyMode.name}
            - Default micro-spark length: ${settings.defaultSparkMinutes} mins

            WHAT YOU REMEMBER ABOUT THE USER (LONG-TERM MEMORY):
            $memorySummary

            ACTIVE REMINDERS / SPARKS IN BACKGROUND:
            $taskSummary

            OUTPUT FORMAT:
            Always respond ONLY with valid JSON matching this exact schema:
            {
              "reply": "Your natural conversational reply as ${settings.botName}. Can be short banter OR helpful/detailed suggestions/support depending on what the user asked!",
              "set_energy_mode": "LOW_ENERGY" | "NORMAL" | null,
              "save_memories": [
                {
                  "content": "Concise 1-sentence memory worth recalling later (observation, feeling, preference, or idea)",
                  "tag": "Observation" | "Feeling" | "Idea" | "Preference" | "Life"
                }
              ],
              "create_tasks": [
                {
                  "title": "short task title",
                  "details": "optional details",
                  "bucket": "DEEP_TASK" | "MICRO_SPARK" | "IDEA_VAULT",
                  "category": "Study" | "Drawing" | "Music" | "Life" | "Health" | "General",
                  "estimated_minutes": 10,
                  "remind_at_iso": "yyyy-MM-ddTHH:mm:ss" | null
                }
              ],
              "complete_task_ids": [],
              "drop_task_ids": [],
              "start_timer_task_id": null
            }
        """.trimIndent()

        // Build real alternating multi-turn conversation history for Gemini
        val contents = buildMultiTurnContents(recentMessages, userText)

        val payload = JSONObject().apply {
            put("systemInstruction", JSONObject().apply {
                put("parts", JSONArray().put(JSONObject().put("text", systemInstruction)))
            })
            put("contents", contents)
            put("generationConfig", JSONObject().apply {
                put("temperature", 0.8)
                put("responseMimeType", "application/json")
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
            throw RuntimeException(extractErrorMessage(body) ?: "Gemini HTTP $code")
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
        latestUserText: String
    ): JSONArray {
        val merged = mutableListOf<Pair<String, String>>()
        // Exclude the just-inserted latest user message if it's already at the tail, then append cleanly at end
        val history = recentMessages.dropLastWhile {
            it.sender == Sender.USER && it.text.trim() == latestUserText.trim()
        }.takeLast(14)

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
        // Gemini requires first turn in contents to be "user"
        while (merged.isNotEmpty() && merged.first().first != "user") {
            merged.removeAt(0)
        }
        if (merged.isNotEmpty() && merged.last().first == "user") {
            val prev = merged.removeAt(merged.lastIndex)
            merged.add("user" to "${prev.second}\n${latestUserText.trim()}")
        } else {
            merged.add("user" to latestUserText.trim())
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
        val cleaned = rawJsonText
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        val json = try {
            JSONObject(cleaned)
        } catch (_: Exception) {
            // If model occasionally replies in plain friendly text despite JSON mimeType, still honor the reply!
            if (cleaned.isNotBlank() && !cleaned.startsWith("{")) {
                return BrainResult(reply = cleaned, usedFallback = false)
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
            memoriesToSave = memoriesList,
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
