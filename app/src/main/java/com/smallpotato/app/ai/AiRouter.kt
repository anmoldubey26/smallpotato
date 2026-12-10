package com.smallpotato.app.ai

import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.UserPatternProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object AiRouter {

    private val GROQ_FALLBACKS = listOf(
        "llama-3.3-70b-versatile",
        "openai/gpt-oss-120b",
        "openai/gpt-oss-20b",
        "qwen/qwen3.8-27b",
        "llama-3.1-8b-instant"
    )

    private val OPENROUTER_FALLBACKS = listOf(
        "mistralai/mistral-small-3.1-24b-instruct:free",
        "meta-llama/llama-3.3-70b-instruct:free",
        "openrouter/free"
    )

    private val MISTRAL_FALLBACKS = listOf(
        "mistral-small-latest",
        "open-mistral-nemo"
    )

    suspend fun processUserMessageStreaming(
        userText: String,
        chatMode: ChatMode,
        settings: AppSettings,
        patternProfile: UserPatternProfile,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>,
        onPartialReply: (String) -> Unit
    ): BrainResult = withContext(Dispatchers.IO) {
        val configuredAttempts = buildAttemptPlan(settings)
        if (settings.offlineFallbackOnly || configuredAttempts.isEmpty()) {
            val note = if (configuredAttempts.isEmpty()) {
                "Offline friend mode — paste a free Groq, Gemini, OpenRouter, or Mistral key in Settings for full AI chat"
            } else null
            return@withContext LocalParser.parseOffline(userText, settings, activeTasks, note)
        }

        val systemInstruction = buildSystemPrompt(
            chatMode = chatMode,
            settings = settings,
            patternProfile = patternProfile,
            activeTasks = activeTasks,
            memories = memories
        )

        var lastError: Exception? = null
        val liveBuffer = StringBuilder()

        for ((provider, model, apiKey) in configuredAttempts) {
            liveBuffer.setLength(0)
            try {
                val rawOutput = when (provider) {
                    AiProvider.GEMINI -> {
                        val contents = buildGeminiContents(recentMessages, userText)
                        GeminiBrain.streamGemini(
                            apiKey = apiKey,
                            model = model,
                            systemInstruction = systemInstruction,
                            contents = contents,
                            stream = settings.streamReplies
                        ) { chunk ->
                            liveBuffer.append(chunk)
                            onPartialReply(stripTrailingActionsForPreview(liveBuffer.toString()))
                        }
                    }
                    AiProvider.GROQ, AiProvider.OPENROUTER, AiProvider.MISTRAL -> {
                        val msgs = buildOpenAiMessages(systemInstruction, recentMessages, userText)
                        OpenAiCompatClient.streamChat(
                            provider = provider,
                            apiKey = apiKey,
                            model = model,
                            messagesArray = msgs,
                            stream = settings.streamReplies
                        ) { chunk ->
                            liveBuffer.append(chunk)
                            onPartialReply(stripTrailingActionsForPreview(liveBuffer.toString()))
                        }
                    }
                }

                if (rawOutput.isBlank()) throw RuntimeException("Empty model output")
                val parsed = parseResponseWithActions(rawOutput, settings)
                val changedProvider = if (provider != settings.primaryProvider) provider else null
                val changedModel = if (model != configuredModelFor(settings, provider)) model else null
                return@withContext parsed.copy(
                    switchedProvider = changedProvider,
                    switchedModel = changedModel
                )
            } catch (e: ProviderHttpException) {
                lastError = e
                // Continue failover on rate limit, missing model, or transient server error
                if (e.code == 429 || e.code == 404 || e.code == 400 || e.code >= 500) {
                    continue
                }
                if (settings.autoSwitchProviders) continue else break
            } catch (e: Exception) {
                lastError = e
                if (settings.autoSwitchProviders) continue else break
            }
        }

        val errMsg = lastError?.message ?: "network issue"
        val friendlyNote = if (errMsg.contains("quota", ignoreCase = true) || (lastError as? ProviderHttpException)?.code == 429) {
            "Offline fallback: configured AI keys hit quota/rate limits. Add a free Groq key or check Settings."
        } else {
            "Offline fallback: ${errMsg.take(80)}"
        }
        return@withContext LocalParser.parseOffline(userText, settings, activeTasks, friendlyNote)
    }

    suspend fun analyzeNotebookPhoto(
        base64Jpeg: String,
        captionHint: String,
        settings: AppSettings,
        activeTasks: List<TaskItem>
    ): BrainResult = withContext(Dispatchers.IO) {
        if (settings.offlineFallbackOnly) {
            return@withContext BrainResult(
                reply = "Offline-only mode is turned on in Settings—turn it off to scan handwritten notebook photos.",
                usedFallback = true
            )
        }

        val nowStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss (EEEE)", Locale.getDefault()).format(Date())
        val prompt = """
            ${settings.personality.promptStyle}
            Your name is ${settings.botName}. Current local time: $nowStr.
            The user uploaded a photo of their handwritten notebook / to-do list / notes.
            User note with photo: "${captionHint.ifBlank { "Please read my handwritten list and help organize it." }}"
            
            TASK:
            1. Read EVERY handwritten item on the page carefully (even messy handwriting).
            2. Summarize clearly in natural friendly text what you read from their notebook!
            3. Turn actionable items into `create_tasks` inside `<app_actions>{...}</app_actions>` at the end (splitting heavy study/work into DEEP_TASK, small 10-min items into MICRO_SPARK, and vague ideas into IDEA_VAULT).
            4. If the handwriting mentions a time (e.g. "7pm"), include `remind_at_iso` ("yyyy-MM-ddTHH:mm:ss"). If "must" / urgent / circled / starred, set `is_critical: true`.
            
            <app_actions>
            {
              "create_tasks": [
                {
                  "title": "...",
                  "details": "",
                  "bucket": "DEEP_TASK" | "MICRO_SPARK" | "IDEA_VAULT",
                  "category": "Study" | "Drawing" | "Music" | "Life" | "Health" | "General",
                  "estimated_minutes": 10,
                  "remind_at_iso": null,
                  "repeat_daily": false,
                  "is_critical": false
                }
              ],
              "save_memories": []
            }
            </app_actions>
        """.trimIndent()

        // Try Gemini Vision -> Groq Qwen Vision -> OpenRouter Vision
        val visionAttempts = mutableListOf<Triple<AiProvider, String, String>>()
        if (settings.geminiApiKey.isNotBlank()) {
            visionAttempts.add(Triple(AiProvider.GEMINI, settings.geminiModel.ifBlank { "gemini-3.5-flash-lite" }, settings.geminiApiKey))
            visionAttempts.add(Triple(AiProvider.GEMINI, "gemini-2.5-flash", settings.geminiApiKey))
        }
        if (settings.groqApiKey.isNotBlank()) {
            visionAttempts.add(Triple(AiProvider.GROQ, "qwen/qwen3.8-27b", settings.groqApiKey))
        }
        if (settings.openRouterApiKey.isNotBlank()) {
            visionAttempts.add(Triple(AiProvider.OPENROUTER, settings.openRouterModel, settings.openRouterApiKey))
        }

        if (visionAttempts.isEmpty()) {
            return@withContext BrainResult(
                reply = "To read handwritten notebook photos, paste a free Gemini or Groq key in Settings!",
                usedFallback = true
            )
        }

        var lastErr: String? = null
        for ((prov, model, key) in visionAttempts) {
            try {
                val raw = when (prov) {
                    AiProvider.GEMINI -> GeminiBrain.callGeminiVision(key, model, prompt, base64Jpeg)
                    else -> OpenAiCompatClient.callVision(prov, key, model, prompt, base64Jpeg)
                }
                if (raw.isNotBlank()) {
                    return@withContext parseResponseWithActions(raw, settings)
                }
            } catch (e: Exception) {
                lastErr = e.message
            }
        }

        BrainResult(
            reply = "I couldn't scan that photo right now (${lastErr?.take(80) ?: "no working vision model"}). You can also voice-read the list to me!",
            usedFallback = true
        )
    }

    fun generateProactiveFriendMessageSync(
        kind: LocalParser.ProactiveKind,
        settings: AppSettings,
        patternProfile: UserPatternProfile,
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
            memory = memory,
            consequencesEnabled = settings.consequenceMotivationEnabled
        )
        val attempts = buildAttemptPlan(settings).take(3)
        if (settings.offlineFallbackOnly || attempts.isEmpty()) return fallback

        val nowStr = SimpleDateFormat("EEEE, MMM d 'at' h:mm a", Locale.getDefault()).format(Date())
        val customBlock = if (settings.customInstructions.isNotBlank()) "\nCustom instructions: ${settings.customInstructions.trim()}" else ""
        val learnedBlock = if (patternProfile.learnedSummary.isNotBlank()) "\nWhat I learned about user: ${patternProfile.learnedSummary}" else ""
        val consequenceRule = if (settings.consequenceMotivationEnabled) {
            "Include ONE sharp, realistic consequence of skipping this right now (e.g. tomorrow's brain fog, wasted morning, broken momentum) paired with a tiny 2-minute starting move!"
        } else {
            "Keep it encouraging with zero pressure."
        }

        val detail = when (kind) {
            LocalParser.ProactiveKind.CHECKIN -> {
                val picks = (listOfNotNull(task) + otherSparks).joinToString(", ") { "${it.title} (${it.estimatedMinutes}m)" }
                "Write a casual friend text checking in and offering these tiny options naturally (NOT a stiff list): $picks."
            }
            LocalParser.ProactiveKind.DEEP_WARMUP ->
                "Friendly heads-up: they planned \"${task?.title}\" in ~${settings.deepWarmupMinutes} mins. Tell them to just get comfy/open their desk."
            LocalParser.ProactiveKind.DEEP_MAIN ->
                "Time to start \"${task?.title}\" (snoozed ${task?.snoozeCount ?: 0} times before). $consequenceRule"
            LocalParser.ProactiveKind.DEEP_HALFWAY ->
                "Quick mid-session friend wave checking how \"${task?.title}\" is going."
            LocalParser.ProactiveKind.AGGRESSIVE_FOLLOWUP ->
                "Aggressive accountability follow-up on \"${task?.title}\"! They still haven't confirmed Done. $consequenceRule Demand a clear yes/no or immediate 2-min start."
            LocalParser.ProactiveKind.RESURFACE -> {
                val subj = memory?.content ?: task?.title ?: "an earlier idea"
                "Warm friend text bringing back an old memory/idea: \"$subj\". Ask if they still want a 10-min try or want to drop it guilt-free."
            }
        }

        val prompt = """
            ${settings.personality.promptStyle}
            Your name is ${settings.botName}. Current time: $nowStr.$customBlock$learnedBlock
            
            TASK: $detail
            Write ONE natural text message (1 to 3 sentences max) that reads like a friend texting on WhatsApp. Plain text only (no JSON, no <app_actions>).
        """.trimIndent()

        for ((prov, model, key) in attempts) {
            try {
                val reply = when (prov) {
                    AiProvider.GEMINI -> {
                        val c = JSONArray().put(
                            JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        )
                        GeminiBrain.streamGemini(key, model, "Be natural and concise.", c, stream = false) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(prov, key, model, m, stream = false) {}
                    }
                }.trim()
                if (reply.isNotBlank()) return reply
            } catch (_: Exception) {
                continue
            }
        }
        return fallback
    }

    fun synthesizeUserPatternSync(
        settings: AppSettings,
        currentProfile: UserPatternProfile,
        tasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>
    ): String? {
        val attempts = buildAttemptPlan(settings).take(2)
        if (settings.offlineFallbackOnly || attempts.isEmpty()) return null

        val topHours = currentProfile.activeHourCounts.entries
            .sortedByDescending { it.value }
            .take(4)
            .joinToString(", ") { "${it.key}:00 (${it.value} msgs)" }

        val recentChat = recentMessages.takeLast(12).joinToString("\n") {
            "${if (it.sender == Sender.USER) "User" else settings.botName}: ${it.text.take(120)}"
        }
        val taskStats = "Completed=${currentProfile.totalCompleted}, Snoozed=${currentProfile.totalSnoozed}, Active=${tasks.count { it.status == com.smallpotato.app.model.TaskStatus.ACTIVE }}"
        val memStr = memories.take(15).joinToString("; ") { it.content }

        val prompt = """
            Summarize what you've learned about this user's habits, energy rhythms, excuses, and what motivates them in 3–4 crisp sentences (max 90 words).
            Previous summary: ${currentProfile.learnedSummary.ifBlank { "None yet" }}
            Stats: $taskStats | Most active hours: ${topHours.ifBlank { "unknown" }}
            Memories: $memStr
            Recent chat:
            $recentChat
            Return ONLY the updated concise summary text.
        """.trimIndent()

        for ((prov, model, key) in attempts) {
            try {
                val res = when (prov) {
                    AiProvider.GEMINI -> {
                        val c = JSONArray().put(
                            JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        )
                        GeminiBrain.streamGemini(key, model, "Summarize neutrally and insightfully.", c, stream = false) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(prov, key, model, m, stream = false) {}
                    }
                }.trim()
                if (res.isNotBlank()) return res
            } catch (_: Exception) {
                continue
            }
        }
        return null
    }

    suspend fun testProviderAndPickModel(provider: AiProvider, apiKey: String): Result<ProviderDiscoveryResult> =
        withContext(Dispatchers.IO) {
            when (provider) {
                AiProvider.GEMINI -> GeminiBrain.testKeyAndFindWorkingModels(apiKey)
                AiProvider.GROQ -> OpenAiCompatClient.testAndPickModel(provider, apiKey, GROQ_FALLBACKS)
                AiProvider.OPENROUTER -> OpenAiCompatClient.testAndPickModel(provider, apiKey, OPENROUTER_FALLBACKS)
                AiProvider.MISTRAL -> OpenAiCompatClient.testAndPickModel(provider, apiKey, MISTRAL_FALLBACKS)
            }
        }

    private fun buildAttemptPlan(settings: AppSettings): List<Triple<AiProvider, String, String>> {
        val list = mutableListOf<Triple<AiProvider, String, String>>()
        val orderedProviders = if (settings.autoSwitchProviders) {
            listOf(settings.primaryProvider) + AiProvider.entries.filter { it != settings.primaryProvider }
        } else {
            listOf(settings.primaryProvider)
        }

        for (prov in orderedProviders) {
            val key = keyFor(settings, prov)
            if (key.isBlank()) continue
            val chosenModel = configuredModelFor(settings, prov)
            val fallbacks = when (prov) {
                AiProvider.GEMINI -> GeminiBrain.STATIC_FALLBACK_MODELS
                AiProvider.GROQ -> GROQ_FALLBACKS
                AiProvider.OPENROUTER -> OPENROUTER_FALLBACKS
                AiProvider.MISTRAL -> MISTRAL_FALLBACKS
            }
            val models = if (settings.autoSwitchProviders) {
                linkedSetOf(chosenModel).apply { addAll(fallbacks) }
            } else {
                listOf(chosenModel)
            }
            models.forEach { m -> list.add(Triple(prov, m, key)) }
        }
        return list
    }

    private fun keyFor(s: AppSettings, p: AiProvider): String = when (p) {
        AiProvider.GEMINI -> s.geminiApiKey.trim()
        AiProvider.GROQ -> s.groqApiKey.trim()
        AiProvider.OPENROUTER -> s.openRouterApiKey.trim()
        AiProvider.MISTRAL -> s.mistralApiKey.trim()
    }

    private fun configuredModelFor(s: AppSettings, p: AiProvider): String = when (p) {
        AiProvider.GEMINI -> s.geminiModel.trim().ifEmpty { p.defaultModel }
        AiProvider.GROQ -> s.groqModel.trim().ifEmpty { p.defaultModel }
        AiProvider.OPENROUTER -> s.openRouterModel.trim().ifEmpty { p.defaultModel }
        AiProvider.MISTRAL -> s.mistralModel.trim().ifEmpty { p.defaultModel }
    }

    private fun buildSystemPrompt(
        chatMode: ChatMode,
        settings: AppSettings,
        patternProfile: UserPatternProfile,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>
    ): String {
        val nowStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss (EEEE)", Locale.getDefault()).format(Date())
        val memorySummary = if (memories.isEmpty()) "None saved yet." else {
            val df = SimpleDateFormat("MMM d", Locale.getDefault())
            memories.take(35).joinToString("\n") { "- [${it.tag} • ${df.format(Date(it.createdAtMillis))}] ${it.content}" }
        }
        val taskSummary = if (activeTasks.isEmpty()) "None right now." else {
            val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
            activeTasks.take(30).joinToString("\n") { t ->
                val rem = t.remindAtMillis?.let { dateFmt.format(Date(it)) } ?: "untimed"
                val flags = buildString {
                    if (t.repeatDaily) append(", DAILY")
                    if (t.isCritical) append(", CRITICAL")
                    if (t.snoozeCount > 0) append(", snoozed=${t.snoozeCount}x")
                }
                val det = if (t.details.isNotBlank()) " | steps: ${t.details.replace("\n", "; ").take(120)}" else ""
                "- id=${t.id} | ${t.bucket.name} | [${t.category}] ${t.title} (${t.estimatedMinutes}m, remind=$rem$flags)$det"
            }
        }
        val topHours = patternProfile.activeHourCounts.entries
            .sortedByDescending { it.value }
            .take(3)
            .joinToString(", ") { "${it.key}:00" }
        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nUSER CUSTOM INSTRUCTIONS:\n${settings.customInstructions.trim()}\n"
        } else ""

        return """
            ${settings.personality.promptStyle}
            Your name is ${settings.botName}.
            ACTIVE CHAT MODE: ${chatMode.displayName} — ${chatMode.instruction}$customBlock

            CORE PRINCIPLES (CHATGPT / GEMINI-STYLE FREEDOM + FULL APP CONTROL):
            1. Talk completely freely and naturally—like ChatGPT or Gemini in a real conversation! Answer deep questions, discuss life, mental health, study help, random topics, and give thoughtful advice with zero robotic app handcuffs.
            2. VOICE-TYPING & CONTEXT CONTINUITY:
               - The user mostly voice-types and may fumble words or refer to the same item slightly differently across messages (e.g., "night routine" vs "night tasks"). Understand intent from RECENT CHAT and ACTIVE REMINDERS!
               - NEVER make duplicates! Use `update_tasks` with the existing `id` to add steps/time or clean up titles.
            3. CONSEQUENCE MOTIVATION:
               - ${if (settings.consequenceMotivationEnabled) "When they procrastinate or skip planning/tasks (especially important routines like planning tomorrow before bed), vividly point out the real downstream consequences (e.g., waking up brain-fogged, wasting tomorrow morning) AND offer a tiny 2-minute starting step." else "Keep encouragement supportive and pressure-free."}
            4. APP CONTROL TOOLS:
               - Only when you want to perform an app action (save memory, create/update/complete/drop task, ring a loud alarm, start a timer, switch personality/energy/aggressive mode, or title this thread), append ONE `<app_actions>{...}</app_actions>` JSON block at the very end of your reply.
               - For normal conversation or brainstorming, just write your natural reply with NO `<app_actions>` tag needed!
               - When user says "ring an alarm in X minutes" or "set an alarm for 11 PM", put it in `alarms_to_set` (separate from gentle text reminders!).
               - In `FREE_CHAT` mode, do NOT create tasks unless explicitly asked.

            CONTEXT:
            - Current local date/time: $nowStr
            - Energy Mode: ${settings.energyMode.name}
            - Aggressive Reminders: ${settings.aggressiveLevel.name} (every ${settings.aggressiveIntervalMinutes}m)
            - Pattern profile: ${patternProfile.learnedSummary.ifBlank { "Learning user habits..." }} (Completed=${patternProfile.totalCompleted}, Snoozed=${patternProfile.totalSnoozed}, Peak hours=${topHours.ifBlank { "unknown" }})

            LONG-TERM MEMORIES:
            $memorySummary

            ACTIVE REMINDERS / SPARKS:
            $taskSummary

            OPTIONAL `<app_actions>` SCHEMA (include ONLY fields needed, at the VERY END if acting):
            <app_actions>
            {
              "set_energy_mode": "LOW_ENERGY" | "NORMAL" | null,
              "set_personality": "POTATO_PAL" | "GOGGINS_MODE" | "PLAYFUL_COACH" | "CHILL_GENTLE" | "SHORT_PUNCHY" | "CHAOS_POTATO" | null,
              "set_aggressive_level": "OFF" | "CRITICAL_ONLY" | "ALL_ACTIVE" | null,
              "suggested_thread_title": "2-4 word chat title or null",
              "updated_learned_profile": null,
              "save_memories": [{"content": "...", "tag": "Observation|Feeling|Idea|Preference|Life"}],
              "create_tasks": [{"title": "...", "details": "...", "bucket": "DEEP_TASK|MICRO_SPARK|IDEA_VAULT", "category": "Study|Drawing|Music|Life|Health|General", "estimated_minutes": 10, "remind_at_iso": "yyyy-MM-ddTHH:mm:ss", "repeat_daily": false, "is_critical": false}],
              "update_tasks": [{"id": 1, "title": null, "details": "...", "remind_at_iso": null, "repeat_daily": null, "is_critical": null}],
              "complete_task_ids": [],
              "drop_task_ids": [],
              "alarms_to_set": [{"label": "Wake / Task Alarm", "in_minutes": 10, "at_iso": null, "repeat_daily": false}],
              "start_timer": {"task_id": null, "title": "...", "minutes": 10}
            }
            </app_actions>
        """.trimIndent()
    }

    private fun buildGeminiContents(recentMessages: List<ChatMessage>, latestUserText: String): JSONArray {
        val merged = buildHistoryPairs(recentMessages, latestUserText)
        return JSONArray().apply {
            merged.forEach { (role, text) ->
                val geminiRole = if (role == "assistant") "model" else "user"
                put(
                    JSONObject().apply {
                        put("role", geminiRole)
                        put("parts", JSONArray().put(JSONObject().put("text", text)))
                    }
                )
            }
        }
    }

    private fun buildOpenAiMessages(
        systemInstruction: String,
        recentMessages: List<ChatMessage>,
        latestUserText: String
    ): JSONArray {
        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", systemInstruction))
        val merged = buildHistoryPairs(recentMessages, latestUserText)
        merged.forEach { (role, text) ->
            arr.put(JSONObject().put("role", role).put("content", text))
        }
        return arr
    }

    private fun buildHistoryPairs(recentMessages: List<ChatMessage>, latestUserText: String): List<Pair<String, String>> {
        val merged = mutableListOf<Pair<String, String>>()
        val history = recentMessages.dropLastWhile {
            it.sender == Sender.USER && it.text.trim() == latestUserText.trim()
        }.takeLast(20)

        for (msg in history) {
            val role = if (msg.sender == Sender.USER) "user" else "assistant"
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
        return merged
    }

    private fun stripTrailingActionsForPreview(raw: String): String {
        val idx = raw.indexOf("<app_actions", ignoreCase = true)
        return (if (idx >= 0) raw.substring(0, idx) else raw).trimEnd()
    }

    private fun parseResponseWithActions(raw: String, settings: AppSettings): BrainResult {
        val startIdx = raw.indexOf("<app_actions>", ignoreCase = true)
        val endIdx = raw.indexOf("</app_actions>", ignoreCase = true)

        val visibleReply: String
        val actionJsonStr: String?
        if (startIdx >= 0) {
            visibleReply = raw.substring(0, startIdx).trim()
            val afterTag = raw.substring(startIdx + "<app_actions>".length)
            actionJsonStr = if (endIdx > startIdx) {
                raw.substring(startIdx + "<app_actions>".length, endIdx).trim()
            } else {
                afterTag.trim()
            }
        } else {
            visibleReply = raw.trim()
            actionJsonStr = null
        }

        if (actionJsonStr.isNullOrBlank()) {
            return BrainResult(reply = visibleReply.ifBlank { "I'm here with you!" })
        }

        val cleanedJson = actionJsonStr
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val json = try {
            val first = cleanedJson.indexOf('{')
            val last = cleanedJson.lastIndexOf('}')
            if (first >= 0 && last > first) JSONObject(cleanedJson.substring(first, last + 1)) else null
        } catch (_: Exception) {
            null
        } ?: return BrainResult(reply = visibleReply.ifBlank { "Got it!" })

        val energy = optStr(json, "set_energy_mode")?.let {
            if (it.equals("LOW_ENERGY", true)) EnergyMode.LOW_ENERGY
            else if (it.equals("NORMAL", true)) EnergyMode.NORMAL else null
        }
        val personality = optStr(json, "set_personality")?.let { BotPersonality.fromString(it) }
        val aggLevel = optStr(json, "set_aggressive_level")?.let { AggressiveReminderLevel.fromString(it) }
        val threadTitle = optStr(json, "suggested_thread_title")
        val learnedProfile = optStr(json, "updated_learned_profile")

        val mems = mutableListOf<ParsedMemoryDraft>()
        val memArr = json.optJSONArray("save_memories") ?: JSONArray()
        for (i in 0 until memArr.length()) {
            val o = memArr.optJSONObject(i) ?: continue
            val c = o.optString("content").trim()
            if (c.isNotEmpty()) mems.add(ParsedMemoryDraft(c, o.optString("tag", "Observation").ifBlank { "Observation" }))
        }

        val createList = mutableListOf<ParsedTaskDraft>()
        val createArr = json.optJSONArray("create_tasks") ?: JSONArray()
        for (i in 0 until createArr.length()) {
            val o = createArr.optJSONObject(i) ?: continue
            val t = o.optString("title").trim()
            if (t.isEmpty()) continue
            val bucket = TaskBucket.fromString(o.optString("bucket"))
            val defMins = if (bucket == TaskBucket.DEEP_TASK) 60 else settings.defaultSparkMinutes
            createList.add(
                ParsedTaskDraft(
                    title = t,
                    details = o.optString("details", ""),
                    bucket = bucket,
                    category = o.optString("category", "General").ifBlank { "General" },
                    estimatedMinutes = o.optInt("estimated_minutes", defMins).coerceIn(1, 480),
                    remindAtMillis = parseLocalIso(optStr(o, "remind_at_iso")),
                    repeatDaily = o.optBoolean("repeat_daily", false),
                    isCritical = o.optBoolean("is_critical", false)
                )
            )
        }

        val updateList = mutableListOf<ParsedTaskUpdate>()
        val updArr = json.optJSONArray("update_tasks") ?: JSONArray()
        for (i in 0 until updArr.length()) {
            val o = updArr.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1L)
            if (id <= 0L) continue
            updateList.add(
                ParsedTaskUpdate(
                    id = id,
                    title = optStr(o, "title"),
                    details = optStr(o, "details"),
                    bucket = optStr(o, "bucket")?.let { TaskBucket.fromString(it) },
                    category = optStr(o, "category"),
                    estimatedMinutes = if (!o.isNull("estimated_minutes")) o.optInt("estimated_minutes", -1).takeIf { it in 1..480 } else null,
                    remindAtMillis = parseLocalIso(optStr(o, "remind_at_iso")),
                    repeatDaily = if (!o.isNull("repeat_daily")) o.optBoolean("repeat_daily") else null,
                    isCritical = if (!o.isNull("is_critical")) o.optBoolean("is_critical") else null
                )
            )
        }

        val compIds = mutableListOf<Long>()
        val compArr = json.optJSONArray("complete_task_ids") ?: JSONArray()
        for (i in 0 until compArr.length()) compArr.optLong(i, -1L).takeIf { it > 0L }?.let { compIds.add(it) }

        val dropIds = mutableListOf<Long>()
        val dropArr = json.optJSONArray("drop_task_ids") ?: JSONArray()
        for (i in 0 until dropArr.length()) dropArr.optLong(i, -1L).takeIf { it > 0L }?.let { dropIds.add(it) }

        val alarms = mutableListOf<ParsedAlarmAction>()
        val alarmArr = json.optJSONArray("alarms_to_set") ?: JSONArray()
        for (i in 0 until alarmArr.length()) {
            val o = alarmArr.optJSONObject(i) ?: continue
            val label = o.optString("label", "Alarm").ifBlank { "Alarm" }
            val inMins = if (!o.isNull("in_minutes")) o.optInt("in_minutes", -1) else -1
            val atIso = parseLocalIso(optStr(o, "at_iso"))
            val triggerAt = when {
                inMins > 0 -> System.currentTimeMillis() + inMins * 60_000L
                atIso != null -> {
                    if (atIso <= System.currentTimeMillis()) {
                        Calendar.getInstance().apply {
                            timeInMillis = atIso
                            add(Calendar.DAY_OF_YEAR, 1)
                        }.timeInMillis
                    } else atIso
                }
                else -> null
            }
            if (triggerAt != null) {
                alarms.add(ParsedAlarmAction(label, triggerAt, o.optBoolean("repeat_daily", false)))
            }
        }

        val timerAction = json.optJSONObject("start_timer")?.let { o ->
            if (!o.isNull("minutes") || !o.isNull("title")) {
                ParsedTimerAction(
                    taskId = if (!o.isNull("task_id")) o.optLong("task_id", -1L).takeIf { it > 0L } else null,
                    title = o.optString("title", "10-Min Spark").ifBlank { "10-Min Spark" },
                    minutes = o.optInt("minutes", settings.defaultSparkMinutes).coerceIn(1, 180)
                )
            } else null
        }

        return BrainResult(
            reply = visibleReply.ifBlank { "Got it!" },
            setEnergyMode = energy,
            setPersonality = personality,
            setAggressiveLevel = aggLevel,
            updatedLearnedProfile = learnedProfile,
            memoriesToSave = mems,
            tasksToCreate = createList,
            tasksToUpdate = updateList,
            completeTaskIds = compIds,
            dropTaskIds = dropIds,
            alarmsToSet = alarms,
            timerToStart = timerAction,
            suggestedThreadTitle = threadTitle
        )
    }

    private fun optStr(obj: JSONObject, key: String): String? {
        if (obj.isNull(key)) return null
        val s = obj.optString(key, "").trim()
        return if (s.isEmpty() || s.equals("null", ignoreCase = true)) null else s
    }

    private fun parseLocalIso(iso: String?): Long? {
        if (iso.isNullOrBlank()) return null
        val patterns = listOf("yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm")
        for (p in patterns) {
            try {
                val fmt = SimpleDateFormat(p, Locale.US).apply { isLenient = false }
                val d = fmt.parse(iso.trim().take(19))
                if (d != null) return d.time
            } catch (_: Exception) {
            }
        }
        return null
    }
}
