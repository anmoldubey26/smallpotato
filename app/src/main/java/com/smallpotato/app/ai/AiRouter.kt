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
import java.util.Collections
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

object AiRouter {

    private val deadModels: MutableSet<String> = Collections.newSetFromMap(ConcurrentHashMap())
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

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
        if (settings.ecoTokenSaver) {
            LocalParser.tryFastLocalCommand(userText, settings)?.let { localHit ->
                return@withContext localHit
            }
        }

        val configuredAttempts = buildAttemptPlan(settings)
        if (settings.offlineFallbackOnly || configuredAttempts.isEmpty()) {
            val note = if (configuredAttempts.isEmpty()) {
                "Offline friend mode — paste a free Groq, Gemini, OpenRouter, or Mistral key in Settings for full AI chat"
            } else null
            return@withContext LocalParser.parseOffline(userText, settings, activeTasks, note)
        }

        val systemInstruction = buildSystemPrompt(
            userText = userText,
            chatMode = chatMode,
            settings = settings,
            patternProfile = patternProfile,
            activeTasks = activeTasks,
            memories = memories,
            recentMessages = recentMessages
        )
        val maxOut = maxOutputTokensForMode(chatMode, settings.ecoTokenSaver)

        var lastError: Exception? = null
        val liveBuffer = StringBuilder()

        for ((provider, model, apiKey) in configuredAttempts) {
            liveBuffer.setLength(0)
            var pTok = 0
            var oTok = 0
            var cTok = 0
            try {
                val rawOutput = when (provider) {
                    AiProvider.GEMINI -> {
                        val contents = buildGeminiContents(recentMessages, userText, settings.ecoTokenSaver)
                        GeminiBrain.streamGemini(
                            apiKey = apiKey,
                            model = model,
                            systemInstruction = systemInstruction,
                            contents = contents,
                            stream = settings.streamReplies,
                            maxOutputTokens = maxOut,
                            disableThinking = settings.ecoTokenSaver,
                            onUsage = { p, o, c -> pTok = p; oTok = o; cTok = c }
                        ) { chunk ->
                            liveBuffer.append(chunk)
                            onPartialReply(stripTrailingActionsForPreview(liveBuffer.toString()))
                        }
                    }
                    AiProvider.GROQ, AiProvider.OPENROUTER, AiProvider.MISTRAL -> {
                        val msgs = buildOpenAiMessages(systemInstruction, recentMessages, userText, settings.ecoTokenSaver)
                        OpenAiCompatClient.streamChat(
                            provider = provider,
                            apiKey = apiKey,
                            model = model,
                            messagesArray = msgs,
                            stream = settings.streamReplies,
                            maxTokens = maxOut,
                            onUsage = { p, o -> pTok = p; oTok = o }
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
                    switchedModel = changedModel,
                    promptTokens = pTok,
                    outputTokens = oTok,
                    cachedTokens = cTok
                )
            } catch (e: ProviderHttpException) {
                lastError = e
                recordFailureCooldown(provider, model, e)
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

        val nowStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.getDefault()).format(Date())
        val prompt = """
            Read EVERY handwritten item in this image. User note: "${captionHint.ifBlank { "Organize my handwritten list." }}"
            Time: $nowStr
            Reply naturally summarizing what you read, then append `<app_actions>`:
            <app_actions>{"create_tasks":[{"title":"...","details":"","bucket":"DEEP_TASK|MICRO_SPARK|IDEA_VAULT","category":"Study|Drawing|Music|Life|Health|General","estimated_minutes":10,"remind_at_iso":null,"repeat_daily":false,"is_critical":false}],"save_memories":[]}</app_actions>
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
            var pTok = 0
            var oTok = 0
            var cTok = 0
            try {
                val raw = when (prov) {
                    AiProvider.GEMINI -> GeminiBrain.callGeminiVision(
                        apiKey = key,
                        model = model,
                        prompt = prompt,
                        base64Jpeg = base64Jpeg,
                        maxOutputTokens = 800,
                        disableThinking = settings.ecoTokenSaver,
                        onUsage = { p, o, c -> pTok = p; oTok = o; cTok = c }
                    )
                    else -> OpenAiCompatClient.callVision(
                        provider = prov,
                        apiKey = key,
                        model = model,
                        prompt = prompt,
                        base64Jpeg = base64Jpeg,
                        maxTokens = 800,
                        onUsage = { p, o -> pTok = p; oTok = o }
                    )
                }
                if (raw.isNotBlank()) {
                    return@withContext parseResponseWithActions(raw, settings).copy(
                        promptTokens = pTok,
                        outputTokens = oTok,
                        cachedTokens = cTok
                    )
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
        // Zero-token background nudges when Eco Saver is ON and AI background nudges aren't opted in
        if (settings.ecoTokenSaver && !settings.aiBackgroundNudges) return fallback
        val attempts = buildAttemptPlan(settings).take(2)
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
                        GeminiBrain.streamGemini(
                            apiKey = key,
                            model = model,
                            systemInstruction = "Be brief.",
                            contents = c,
                            stream = false,
                            maxOutputTokens = 160,
                            disableThinking = true
                        ) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(
                            provider = prov,
                            apiKey = key,
                            model = model,
                            messagesArray = m,
                            stream = false,
                            maxTokens = 160
                        ) {}
                    }
                }.trim()
                if (reply.isNotBlank()) return reply
            } catch (e: ProviderHttpException) {
                recordFailureCooldown(prov, model, e)
                continue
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
            .take(3)
            .joinToString(",") { "${it.key}h:${it.value}" }

        val recentChat = recentMessages.takeLast(6).joinToString("\n") {
            "${if (it.sender == Sender.USER) "U" else "B"}:${it.text.take(90)}"
        }
        val taskStats = "Done=${currentProfile.totalCompleted},Snooze=${currentProfile.totalSnoozed}"
        val memStr = memories.take(8).joinToString("; ") { it.content.take(70) }

        val prompt = """
            Summarize user's habits, excuses & motivators in 2-3 short sentences (<75 words).
            Prev: ${currentProfile.learnedSummary.ifBlank { "None" }}
            Stats: $taskStats | Hours: ${topHours.ifBlank { "?" }}
            Mem: $memStr
            Chat:
            $recentChat
        """.trimIndent()

        for ((prov, model, key) in attempts) {
            try {
                val res = when (prov) {
                    AiProvider.GEMINI -> {
                        val c = JSONArray().put(
                            JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                        )
                        GeminiBrain.streamGemini(
                            apiKey = key,
                            model = model,
                            systemInstruction = "Concise summary only.",
                            contents = c,
                            stream = false,
                            maxOutputTokens = 140,
                            disableThinking = true
                        ) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(
                            provider = prov,
                            apiKey = key,
                            model = model,
                            messagesArray = m,
                            stream = false,
                            maxTokens = 140
                        ) {}
                    }
                }.trim()
                if (res.isNotBlank()) return res
            } catch (e: ProviderHttpException) {
                recordFailureCooldown(prov, model, e)
                continue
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

    private fun recordFailureCooldown(provider: AiProvider, model: String, e: ProviderHttpException) {
        val key = "${provider.name}:$model"
        if (e.code == 404) {
            deadModels.add(key)
        } else if (e.code == 429) {
            val msg = e.message.lowercase(Locale.US)
            val isDailyOrZero = msg.contains("daily") || msg.contains("limit: 0") ||
                msg.contains("quota") || msg.contains("exhausted")
            val duration = if (isDailyOrZero) 10 * 60_000L else 75_000L
            cooldownUntilMs[key] = System.currentTimeMillis() + duration
        }
    }

    private fun buildAttemptPlan(settings: AppSettings): List<Triple<AiProvider, String, String>> {
        val all = mutableListOf<Triple<AiProvider, String, String>>()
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
            models.forEach { m -> all.add(Triple(prov, m, key)) }
        }

        val now = System.currentTimeMillis()
        val ready = all.filter { (prov, model, _) ->
            val k = "${prov.name}:$model"
            !deadModels.contains(k) && (cooldownUntilMs[k] ?: 0L) <= now
        }
        return ready.ifEmpty { all.take(2) }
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

    private fun maxOutputTokensForMode(chatMode: ChatMode, ecoMode: Boolean): Int = when (chatMode) {
        ChatMode.FREE_CHAT -> if (ecoMode) 950 else 1400
        ChatMode.PLANNING -> if (ecoMode) 650 else 1000
        else -> if (ecoMode) 450 else 800
    }

    private fun buildSystemPrompt(
        userText: String,
        chatMode: ChatMode,
        settings: AppSettings,
        patternProfile: UserPatternProfile,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>
    ): String {
        val eco = settings.ecoTokenSaver
        val lowerInput = userText.lowercase(Locale.getDefault())
        val keywords = extractKeywords(
            listOf(userText) + recentMessages.takeLast(2).map { it.text }
        )

        val wantsActionSchema = if (!eco) {
            true
        } else {
            chatMode != ChatMode.FREE_CHAT && chatMode != ChatMode.MENTAL_CHECK ||
                hasActionHint(lowerInput)
        }

        val includeTasks = if (!eco) true else {
            chatMode != ChatMode.FREE_CHAT && chatMode != ChatMode.MENTAL_CHECK || hasActionHint(lowerInput)
        }

        val memLimit = if (!eco) 20 else if (chatMode == ChatMode.FREE_CHAT || chatMode == ChatMode.MENTAL_CHECK) 4 else 8
        val selectedMems = selectRelevantMemories(memories, keywords, memLimit)
        val memorySummary = if (selectedMems.isEmpty()) "None" else {
            selectedMems.joinToString("\n") { "- [${it.tag}] ${it.content.take(if (eco) 120 else 200)}" }
        }

        val taskLimit = if (!eco) 20 else if (chatMode == ChatMode.FREE_CHAT || chatMode == ChatMode.MENTAL_CHECK) 6 else 10
        val selectedTasks = if (includeTasks) selectRelevantTasks(activeTasks, keywords, taskLimit) else emptyList()
        val taskSummary = if (!includeTasks) {
            "(omitted in this mode)"
        } else if (selectedTasks.isEmpty()) {
            "None"
        } else {
            val dateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            selectedTasks.joinToString("\n") { t ->
                val rem = t.remindAtMillis?.let { dateFmt.format(Date(it)) } ?: "-"
                val flags = buildString {
                    if (t.repeatDaily) append(",D")
                    if (t.isCritical) append(",!")
                }
                val titleMatched = keywords.any { kw -> t.title.contains(kw, ignoreCase = true) }
                val det = if ((!eco || titleMatched) && t.details.isNotBlank()) {
                    " | ${t.details.replace("\n", "; ").take(90)}"
                } else ""
                "- ${t.id}|${t.bucket.name}|${t.title}(${t.estimatedMinutes}m,$rem$flags)$det"
            }
        }

        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nCustom rules: ${settings.customInstructions.trim().take(280)}"
        } else ""
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm (EEE)", Locale.getDefault()).format(Date())
        val consequenceLine = if (settings.consequenceMotivationEnabled) {
            "If stalling, point out 1 realistic consequence + a 2m start."
        } else ""

        // Keep static prefix first to maximize implicit prompt cache hits
        val prefix = """
            ${settings.personality.promptStyle}
            Name: ${settings.botName}. Mode: ${chatMode.displayName} (${chatMode.instruction})$customBlock
            Rules:
            - Chat naturally like ChatGPT/a friend. Voice-typers mix words ("night routine" vs "night tasks")—merge with `update_tasks` using existing `id`, never duplicate.
            - Use `alarms_to_set` for loud ringing alarms ("ring alarm in Xm"/"at 11pm"). $consequenceLine
        """.trimIndent()

        val actionRef = if (wantsActionSchema) {
            """

            If running app actions, end with `<app_actions>{...}</app_actions>` (omit unused keys; skip tag on plain chat):
            {"set_energy_mode":"LOW_ENERGY|NORMAL","set_personality":"POTATO_PAL|GOGGINS_MODE|PLAYFUL_COACH|CHILL_GENTLE|SHORT_PUNCHY|CHAOS_POTATO","set_aggressive_level":"OFF|CRITICAL_ONLY|ALL_ACTIVE","suggested_thread_title":"2-4 words","save_memories":[{"content":"","tag":"Observation|Feeling|Idea|Preference|Life"}],"create_tasks":[{"title":"","details":"","bucket":"DEEP_TASK|MICRO_SPARK|IDEA_VAULT","category":"Study|Drawing|Music|Life|Health|General","estimated_minutes":10,"remind_at_iso":"yyyy-MM-ddTHH:mm:ss","repeat_daily":false,"is_critical":false}],"update_tasks":[{"id":1,"title":null,"details":"","remind_at_iso":null,"repeat_daily":null,"is_critical":null}],"complete_task_ids":[],"drop_task_ids":[],"alarms_to_set":[{"label":"","in_minutes":10,"at_iso":null,"repeat_daily":false}],"start_timer":{"task_id":null,"title":"","minutes":10}}
            """.trimIndent()
        } else ""

        val profileNote = patternProfile.learnedSummary.takeIf { it.isNotBlank() }?.let { "\nHabits: ${it.take(180)}" } ?: ""

        return """
            $prefix
            Now: $nowStr | Energy:${settings.energyMode.name} | Aggr:${settings.aggressiveLevel.name}$profileNote
            Memories:
            $memorySummary
            Tasks:
            $taskSummary$actionRef
        """.trimIndent()
    }

    private fun hasActionHint(lower: String): Boolean {
        val cues = listOf(
            "remind", "alarm", "ring ", "timer", "task", "todo", "to-do", "routine",
            "remember", "schedule", "goggins", "mode", "aggressive", "critical",
            "done", "finish", "drop", "note", "habit"
        )
        return cues.any { lower.contains(it) }
    }

    private fun extractKeywords(texts: List<String>): Set<String> {
        val stop = setOf(
            "the", "and", "for", "with", "that", "this", "have", "from", "just", "what",
            "when", "want", "make", "need", "about", "like", "your", "you", "can", "how"
        )
        val out = LinkedHashSet<String>()
        for (t in texts) {
            t.lowercase(Locale.US).split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 && !stop.contains(it) }
                .forEach { out.add(it) }
        }
        return out
    }

    private fun selectRelevantMemories(memories: List<MemoryItem>, keywords: Set<String>, limit: Int): List<MemoryItem> {
        if (memories.size <= limit) return memories
        return memories.sortedByDescending { m ->
            var score = m.createdAtMillis / 1_000_000_000.0
            if (keywords.any { m.content.contains(it, ignoreCase = true) || m.tag.contains(it, ignoreCase = true) }) {
                score += 1000.0
            }
            score
        }.take(limit)
    }

    private fun selectRelevantTasks(tasks: List<TaskItem>, keywords: Set<String>, limit: Int): List<TaskItem> {
        if (tasks.size <= limit) return tasks
        val soonCutoff = System.currentTimeMillis() + 48 * 3600_000L
        return tasks.sortedByDescending { t ->
            var score = 0
            if (keywords.any { t.title.contains(it, ignoreCase = true) || t.details.contains(it, ignoreCase = true) }) score += 50
            if (t.isCritical) score += 20
            if (t.remindAtMillis != null && t.remindAtMillis <= soonCutoff) score += 15
            if (t.repeatDaily) score += 10
            score
        }.take(limit)
    }

    private fun buildGeminiContents(recentMessages: List<ChatMessage>, latestUserText: String, ecoMode: Boolean): JSONArray {
        val merged = buildHistoryPairs(recentMessages, latestUserText, ecoMode)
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
        latestUserText: String,
        ecoMode: Boolean
    ): JSONArray {
        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", systemInstruction))
        val merged = buildHistoryPairs(recentMessages, latestUserText, ecoMode)
        merged.forEach { (role, text) ->
            arr.put(JSONObject().put("role", role).put("content", text))
        }
        return arr
    }

    private fun buildHistoryPairs(recentMessages: List<ChatMessage>, latestUserText: String, ecoMode: Boolean): List<Pair<String, String>> {
        val maxTurns = if (ecoMode) 8 else 14
        val totalCharBudget = if (ecoMode) 2600 else 6500
        val candidateHistory = recentMessages.dropLastWhile {
            it.sender == Sender.USER && it.text.trim() == latestUserText.trim()
        }.takeLast(maxTurns)

        // Keep newest turns within character budget so long chats don't explode TPM
        val kept = ArrayList<Pair<String, String>>()
        var usedChars = latestUserText.trim().length
        for (i in candidateHistory.indices.reversed()) {
            val msg = candidateHistory[i]
            val role = if (msg.sender == Sender.USER) "user" else "assistant"
            val rawClean = msg.text.trim()
            if (rawClean.isEmpty()) continue
            val isVeryRecent = i >= candidateHistory.size - 2
            val maxTurnChars = when {
                !ecoMode -> 900
                isVeryRecent -> 550
                role == "assistant" -> 220
                else -> 280
            }
            val clipped = if (rawClean.length > maxTurnChars) rawClean.take(maxTurnChars) + "…" else rawClean
            if (kept.isNotEmpty() && usedChars + clipped.length > totalCharBudget) break
            usedChars += clipped.length
            kept.add(0, role to clipped)
        }

        val merged = mutableListOf<Pair<String, String>>()
        for ((role, clean) in kept) {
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
