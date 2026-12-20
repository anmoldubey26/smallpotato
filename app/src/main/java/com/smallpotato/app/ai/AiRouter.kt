package com.smallpotato.app.ai

import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.ParkedThought
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.SprintRule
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

    internal data class HistoryWindow(
        val keptIds: Set<Long>,
        val pairs: List<Pair<String, String>>
    )

    suspend fun processUserMessageStreaming(
        userText: String,
        chatMode: ChatMode,
        settings: AppSettings,
        patternProfile: UserPatternProfile,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>,
        shelves: List<LifeShelf> = emptyList(),
        currentThreadId: Long? = null,
        threadLinkedTaskIds: Set<Long> = emptySet(),
        earliestUserMessages: List<ChatMessage> = emptyList(),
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

        val historyWindow = buildHistoryWindow(recentMessages, userText, settings.ecoTokenSaver)
        val systemInstruction = buildSystemPrompt(
            userText = userText,
            chatMode = chatMode,
            settings = settings,
            patternProfile = patternProfile,
            activeTasks = activeTasks,
            memories = memories,
            recentMessages = recentMessages,
            shelves = shelves,
            currentThreadId = currentThreadId,
            threadLinkedTaskIds = threadLinkedTaskIds,
            earliestUserMessages = earliestUserMessages,
            keptHistoryIds = historyWindow.keptIds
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
                        val contents = buildGeminiContents(historyWindow.pairs)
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
                        val msgs = buildOpenAiMessages(systemInstruction, historyWindow.pairs)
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

        // Try Gemini Vision -> Groq Llama 4 Vision -> OpenRouter Vision
        val visionAttempts = mutableListOf<Triple<AiProvider, String, String>>()
        if (settings.geminiApiKey.isNotBlank()) {
            linkedSetOf(
                settings.geminiModel.ifBlank { "gemini-2.5-flash" },
                "gemini-2.5-flash",
                "gemini-2.5-flash-lite",
                "gemini-2.0-flash"
            ).forEach { m ->
                visionAttempts.add(Triple(AiProvider.GEMINI, m, settings.geminiApiKey))
            }
        }
        if (settings.groqApiKey.isNotBlank()) {
            visionAttempts.add(Triple(AiProvider.GROQ, "meta-llama/llama-4-scout-17b-16e-instruct", settings.groqApiKey))
            visionAttempts.add(Triple(AiProvider.GROQ, "meta-llama/llama-4-maverick-17b-128e-instruct", settings.groqApiKey))
        }
        if (settings.openRouterApiKey.isNotBlank()) {
            linkedSetOf(settings.openRouterModel, "openrouter/free").forEach { m ->
                if (m.isNotBlank()) visionAttempts.add(Triple(AiProvider.OPENROUTER, m, settings.openRouterApiKey))
            }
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
            } catch (e: ProviderHttpException) {
                recordFailureCooldown(prov, model, e)
                lastErr = e.message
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
        val activeMems = memories.filter { !it.isArchived }
        val memStr = activeMems.take(8).joinToString("; ") { it.content.take(70) }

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
        ChatMode.FREE_CHAT -> if (ecoMode) 1500 else 2200
        ChatMode.PLANNING -> if (ecoMode) 1600 else 2400
        else -> if (ecoMode) 1100 else 1600
    }

    private fun buildSystemPrompt(
        userText: String,
        chatMode: ChatMode,
        settings: AppSettings,
        patternProfile: UserPatternProfile,
        activeTasks: List<TaskItem>,
        memories: List<MemoryItem>,
        recentMessages: List<ChatMessage>,
        shelves: List<LifeShelf>,
        currentThreadId: Long?,
        threadLinkedTaskIds: Set<Long>,
        earliestUserMessages: List<ChatMessage>,
        keptHistoryIds: Set<Long>
    ): String {
        val eco = settings.ecoTokenSaver
        val lowerInput = userText.lowercase(Locale.getDefault())
        val keywords = extractKeywords(
            listOf(userText) + recentMessages.takeLast(2).map { it.text }
        )
        val shelfById = shelves.associateBy { it.id }

        val wantsActionSchema = if (!eco) {
            true
        } else {
            chatMode != ChatMode.FREE_CHAT && chatMode != ChatMode.MENTAL_CHECK ||
                hasActionHint(lowerInput)
        }

        val includeTasks = if (!eco) true else {
            chatMode != ChatMode.FREE_CHAT && chatMode != ChatMode.MENTAL_CHECK || hasActionHint(lowerInput)
        }

        val calNow = Calendar.getInstance()
        val todayDayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(calNow.time)
        val wantsMemoryDump = lowerInput.contains("memory") || lowerInput.contains("remember") ||
            lowerInput.contains("summary") || lowerInput.contains("forget") || lowerInput.contains("stop mentioning")
        val memLimit = when {
            !eco -> 24
            wantsMemoryDump -> 18
            chatMode == ChatMode.FREE_CHAT || chatMode == ChatMode.MENTAL_CHECK -> 6
            else -> 12
        }
        val visibleMemories = memories.filter { m ->
            !m.isArchived && (m.validForDayKey == null || m.validForDayKey == todayDayKey)
        }
        val selectedMems = selectRelevantMemories(visibleMemories, keywords, memLimit)
        val memDayFmt = SimpleDateFormat("MM-dd", Locale.getDefault())
        val memorySummary = if (selectedMems.isEmpty()) "None" else {
            selectedMems.joinToString("\n") {
                val memDate = memDayFmt.format(Date(it.createdAtMillis))
                val scopeTag = if (it.validForDayKey != null) " • TODAY_ONLY" else ""
                "- #${it.id} [$memDate • ${it.tag}$scopeTag] ${it.content.take(if (eco) 140 else 220)}"
            }
        }

        val wantsFullOrTodayList = lowerInput.contains("all") || lowerInput.contains("list") ||
            lowerInput.contains("today") || lowerInput.contains("chat") ||
            lowerInput.contains("task") || lowerInput.contains("bullet") ||
            lowerInput.contains("summary") || lowerInput.contains("urgent") || lowerInput.contains("shelf")
        val taskLimit = when {
            wantsFullOrTodayList -> 45
            !eco -> 28
            chatMode == ChatMode.PLANNING -> 28
            chatMode == ChatMode.FREE_CHAT || chatMode == ChatMode.MENTAL_CHECK -> 8
            else -> 16
        }
        val selectedTasks = if (includeTasks) {
            selectRelevantTasks(
                tasks = activeTasks,
                keywords = keywords,
                limit = taskLimit,
                shelfById = shelfById,
                currentThreadId = currentThreadId,
                threadLinkedTaskIds = threadLinkedTaskIds,
                lowerInput = lowerInput
            )
        } else emptyList()

        val taskSummary = if (!includeTasks) {
            "(omitted in this mode)"
        } else if (selectedTasks.isEmpty()) {
            "None"
        } else {
            val dateFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            val dayFmt = SimpleDateFormat("MM-dd", Locale.getDefault())
            selectedTasks.joinToString("\n") { t ->
                val shelf = t.shelfId?.let { shelfById[it] }
                val shelfName = shelf?.name ?: "Today & Urgent"
                val shelfTag = if (shelf?.isQuiet == true) "QUIET:$shelfName" else shelfName
                val inThisChat = isTaskFromCurrentThread(t, currentThreadId, threadLinkedTaskIds)
                val originTag = if (inThisChat) "THIS_CHAT" else "OTHER"
                val rem = t.remindAtMillis?.let { dateFmt.format(Date(it)) } ?: "-"
                val createdDay = dayFmt.format(Date(t.createdAtMillis))
                val flags = buildString {
                    if (t.repeatDaily) append(",D")
                    if (t.isCritical) append(",!")
                    if (t.isDailyHighlight) append(",*")
                }
                val titleMatched = keywords.any { kw -> t.title.contains(kw, ignoreCase = true) }
                val det = if ((!eco || titleMatched) && t.details.isNotBlank()) {
                    " | ${t.details.replace("\n", "; ").take(90)}"
                } else ""
                "- ${t.id}|$originTag|$shelfTag|${t.bucket.name}|${t.title}(${t.estimatedMinutes}m,cr=$createdDay,rem=$rem$flags)$det"
            }
        }

        // Preserve earliest user turns if they scrolled past the sliding chat window
        val latestUserMsgId = recentMessages.lastOrNull {
            it.sender == Sender.USER && it.text.trim() == userText.trim()
        }?.id
        val allOrderedUsers = (earliestUserMessages + recentMessages.filter { it.sender == Sender.USER })
            .distinctBy { it.id }
            .sortedBy { it.id }
        val unkeptOpeningUsers = allOrderedUsers
            .filter { it.id !in keptHistoryIds && it.id != latestUserMsgId && it.text.isNotBlank() }
            .take(4)
        val anchorBlock = if (unkeptOpeningUsers.isEmpty()) "" else {
            val anchorTimeFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
            var remainingBudget = 850
            val lines = mutableListOf<String>()
            unkeptOpeningUsers.forEachIndexed { idx, msg ->
                if (remainingBudget > 40) {
                    val tsPrefix = if (msg.createdAtMillis > 0L) "[${anchorTimeFmt.format(Date(msg.createdAtMillis))}] " else ""
                    val snippet = msg.text.trim().replace("\n", " ").take(minOf(320, remainingBudget))
                    lines.add("${idx + 1}. $tsPrefix\"$snippet\"")
                    remainingBudget -= snippet.length
                }
            }
            if (lines.isEmpty()) "" else "\nOpening user texts earlier in THIS chat (chronological):\n${lines.joinToString("\n")}"
        }

        val customBlock = if (settings.customInstructions.isNotBlank()) {
            "\nCustom rules: ${settings.customInstructions.trim().take(600)}"
        } else ""
        val nowHour = calNow.get(Calendar.HOUR_OF_DAY)
        val dayPeriod = when (nowHour) {
            in 0..4 -> "late night"
            in 5..11 -> "morning"
            in 12..16 -> "afternoon"
            in 17..20 -> "evening"
            else -> "night"
        }
        val yestCal = (calNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        val nextCal = (calNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 1) }
        val nextWeekCal = (calNow.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, 7) }
        val dayLabelFmt = SimpleDateFormat("yyyy-MM-dd (EEE)", Locale.getDefault())
        val yestCalLabel = dayLabelFmt.format(yestCal.time)
        val todayCalLabel = dayLabelFmt.format(calNow.time)
        val nextCalLabel = dayLabelFmt.format(nextCal.time)
        val nextWeekLabel = dayLabelFmt.format(nextWeekCal.time)
        val tzOffset = SimpleDateFormat("ZZZZ", Locale.getDefault()).format(calNow.time)
        val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss (EEEE)", Locale.getDefault()).format(calNow.time)

        val lateNightHint = if (nowHour in 0..4) {
            "\nLate-night clock rule (00:00-04:59): Before sleep, \"tomorrow\" or \"next day\" usually means upcoming daytime on $todayCalLabel (after waking up), NOT $nextCalLabel. Schedule/label the explicit date carefully and briefly check if ambiguous."
        } else ""
        val consequenceLine = if (settings.consequenceMotivationEnabled) {
            "If stalling, point out 1 realistic consequence + a 2m start."
        } else ""

        // Keep static prefix first to maximize implicit prompt cache hits
        val prefix = """
            ${settings.personality.promptStyle}
            Name: ${settings.botName}. Mode: ${chatMode.displayName} (${chatMode.instruction})$customBlock
            Rules:
            - Chat naturally like ChatGPT/a friend. Never output `[MM-dd HH:mm]` timestamp prefixes in your reply, and never write raw internal enum names (like `LOW_ENERGY`, `DEEP_TASK`, `MICRO_SPARK`, `CRITICAL_ONLY`) in visible prose.
            - Real-time clock awareness: Resolve relative phrases ("today", "tomorrow", "yesterday", "this evening", "tonight", "next week", "in X mins", "an hour ago") strictly against live Now below and user message timestamps. For relative offsets ("in 12 mins", "add 5 mins"), prefer `remind_in_minutes` / `in_minutes` integers in `<app_actions>` instead of doing mental clock math.
            - Memory date & lifecycle discipline: Each memory shows `[MM-dd • Tag]`. NEVER treat a previous day's step count, sleep note, or fatigue as today's! If the user completes something or says "stop mentioning X" / "that's done", emit `archive_memory_ids` or `forget_topics` so it stops resurfacing. Only save useful durable facts or same-day states (`daily_only:true`), never vague meta-lines like "user organized backup".
            - Thread & shelf isolation: Tasks are tagged `THIS_CHAT` vs `OTHER` and `QUIET:<shelf>`. If asked for tasks "from this chat only" or what the USER mentioned in this chat, ONLY use THIS chat's messages (including Opening user texts) and `THIS_CHAT` tasks—NEVER pull `OTHER` tasks.
            - Complete lists & Today filter: When asked for all tasks in a shelf or section (e.g. "Today & Urgent"), list EVERY matching active task—never stop after 3–4 items. Exclude `QUIET:...` shelves when asked for "today's tasks" unless requested.
            - Fresh dump first & completed-task dedupe: Only avoid duplicating ACTIVE tasks in the Tasks list below. Completed tasks from earlier days are NOT listed; if the user logs today's Gym/Study/routine again, create a fresh ACTIVE task. Keep distinct items separate.
            - Action honesty (CRITICAL): NEVER claim "Saved", "Added", "Marked as done/completed", "Updated", "Deleted", or "Set alarm/reminder" unless you ACTUALLY emit the corresponding `create_tasks` / `update_tasks` / `complete_task_ids` / `drop_task_ids` / `alarms_to_set` / `forget_topics` inside `<app_actions>...</app_actions>`! Never output raw JSON or `<app_actions>` in visible prose.
            - Alarms vs Notification Reminders: Use `create_tasks` / `update_tasks` (`remind_at_iso` or `remind_in_minutes`) for normal notification reminders ("remind me at/in..."). ONLY use `alarms_to_set` when the user explicitly wants a loud ringing alarm ("set/ring an alarm"), and NEVER if they say "not an alarm" or "just a reminder". $consequenceLine$lateNightHint
        """.trimIndent()

        val actionRef = if (wantsActionSchema) {
            """

            If running app actions, end with `<app_actions>{...}</app_actions>` (omit unused keys; skip tag on plain chat):
            {"set_energy_mode":"LOW_ENERGY|NORMAL","set_personality":"POTATO_PAL|GOGGINS_MODE|PLAYFUL_COACH|CHILL_GENTLE|SHORT_PUNCHY|CHAOS_POTATO","set_aggressive_level":"OFF|CRITICAL_ONLY|ALL_ACTIVE","set_custom_instructions":"","suggested_thread_title":"2-4 words","save_memories":[{"content":"","tag":"Observation|Feeling|Idea|Preference|Life","daily_only":false}],"archive_memory_ids":[],"forget_topics":[],"create_tasks":[{"title":"Clean single-line title","details":"","bucket":"DEEP_TASK|MICRO_SPARK|IDEA_VAULT","shelf":"Today & Urgent|Daily Routines|Next 15-30 Days|Random Ideas|Buy & Wishlist","category":"Study|Drawing|Music|Life|Health|General","estimated_minutes":10,"remind_at_iso":"yyyy-MM-ddTHH:mm:ss","remind_in_minutes":null,"repeat_daily":false,"is_critical":false}],"update_tasks":[{"id":1,"title":null,"details":"","remind_at_iso":null,"remind_in_minutes":null,"repeat_daily":null,"is_critical":null}],"complete_task_ids":[],"drop_task_ids":[],"alarms_to_set":[{"label":"","in_minutes":10,"at_iso":null,"repeat_daily":false}],"start_timer":{"task_id":null,"title":"","minutes":10}}
            """.trimIndent()
        } else ""

        val profileNote = patternProfile.learnedSummary.takeIf { it.isNotBlank() }?.let { "\nHabits: ${it.take(180)}" } ?: ""

        return """
            $prefix
            Now: $nowStr [$tzOffset • $dayPeriod] | Yesterday=$yestCalLabel | Today=$todayCalLabel | Tomorrow=$nextCalLabel | NextWeek=$nextWeekLabel
            State: Energy=${settings.energyMode.name} | Aggr=${settings.aggressiveLevel.name}$profileNote$anchorBlock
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

    private fun isTaskFromCurrentThread(
        task: TaskItem,
        currentThreadId: Long?,
        threadLinkedTaskIds: Set<Long>
    ): Boolean {
        if (currentThreadId == null) return false
        return task.sourceThreadId == currentThreadId ||
            (task.sourceThreadId == null && threadLinkedTaskIds.contains(task.id))
    }

    internal fun selectRelevantTasks(
        tasks: List<TaskItem>,
        keywords: Set<String>,
        limit: Int,
        shelfById: Map<Long, LifeShelf> = emptyMap(),
        currentThreadId: Long? = null,
        threadLinkedTaskIds: Set<Long> = emptySet(),
        lowerInput: String = ""
    ): List<TaskItem> {
        if (tasks.size <= limit) return tasks
        val soonCutoff = System.currentTimeMillis() + 48 * 3600_000L
        val asksIdeasOrFuture = lowerInput.contains("idea") || lowerInput.contains("long term") ||
            lowerInput.contains("long-term") || lowerInput.contains("wishlist") ||
            lowerInput.contains("buy") || lowerInput.contains("future") ||
            lowerInput.contains("next month") || lowerInput.contains("someday") ||
            lowerInput.contains("everything")

        return tasks.sortedByDescending { t ->
            var score = 0
            val inThisChat = isTaskFromCurrentThread(t, currentThreadId, threadLinkedTaskIds)
            val isQuietShelf = t.shelfId?.let { shelfById[it]?.isQuiet } == true

            if (inThisChat) score += 120
            if (keywords.any { t.title.contains(it, ignoreCase = true) || t.details.contains(it, ignoreCase = true) }) score += 50
            if (t.isDailyHighlight) score += 40
            if (t.remindAtMillis != null && t.remindAtMillis <= soonCutoff) score += 25
            if (t.isCritical) score += 20
            if (t.repeatDaily) score += 10
            if (isQuietShelf && !asksIdeasOrFuture && !inThisChat && !t.isCritical && !t.isDailyHighlight) {
                score -= 50
            }
            score
        }.take(limit)
    }

    private fun buildGeminiContents(historyPairs: List<Pair<String, String>>): JSONArray {
        return JSONArray().apply {
            historyPairs.forEach { (role, text) ->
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
        historyPairs: List<Pair<String, String>>
    ): JSONArray {
        val arr = JSONArray()
        arr.put(JSONObject().put("role", "system").put("content", systemInstruction))
        historyPairs.forEach { (role, text) ->
            arr.put(JSONObject().put("role", role).put("content", text))
        }
        return arr
    }

    private val LEADING_TS_REGEX = Regex("^(?:\\[\\d{2}-\\d{2}(?:\\s+\\d{2}:\\d{2})?\\]\\s*)+")
    private val TRAILING_BROKEN_TS_REGEX = Regex("\\s*\\[\\d{0,2}-?\\d{0,2}\\s*\\d{0,2}:?\\d{0,2}$")
    private val ACTION_JSON_KEY_REGEX = Regex("\"(?:create_tasks|update_tasks|complete_task_ids|drop_task_ids|alarms_to_set|save_memories|archive_memory_ids|forget_topics|set_custom_instructions|set_energy_mode|set_personality)\"\\s*:")

    private fun stripBotTimestamps(raw: String): String {
        var s = raw.trimStart()
        s = LEADING_TS_REGEX.replace(s, "")
        // If the entire reply was just repeated/truncated timestamps like "[12-17 18:08] [12-17 1", drop the tail too
        if (s.isNotEmpty() && s.startsWith("[") && TRAILING_BROKEN_TS_REGEX.matches(s)) {
            return ""
        }
        return s.trim()
    }

    private fun sanitizeTaskTitle(raw: String): String {
        return raw.replace(Regex("\\s+"), " ").trim().take(80)
    }

    internal fun buildHistoryWindow(recentMessages: List<ChatMessage>, latestUserText: String, ecoMode: Boolean): HistoryWindow {
        val maxTurns = if (ecoMode) 16 else 24
        val totalCharBudget = if (ecoMode) 4500 else 9000
        val candidateHistory = recentMessages.dropLastWhile {
            it.sender == Sender.USER && it.text.trim() == latestUserText.trim()
        }.takeLast(maxTurns)

        // Keep newest turns within character budget, stripping any leaked timestamps from assistant history
        val kept = ArrayList<Pair<String, String>>()
        val keptIds = LinkedHashSet<Long>()
        val msgTimeFmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
        var usedChars = latestUserText.trim().length
        for (i in candidateHistory.indices.reversed()) {
            val msg = candidateHistory[i]
            val role = if (msg.sender == Sender.USER) "user" else "assistant"
            val rawClean = stripBotTimestamps(msg.text)
            if (rawClean.isEmpty()) continue
            if (i == 0 && msg.sender == Sender.BOT && candidateHistory.size > 1 &&
                rawClean.contains("mode ready", ignoreCase = true)
            ) continue
            val isVeryRecent = i >= candidateHistory.size - 2
            val maxTurnChars = when {
                !ecoMode -> if (role == "user") 1200 else 900
                role == "user" -> if (isVeryRecent) 750 else 450
                isVeryRecent -> 550
                else -> 180
            }
            val clippedBody = if (rawClean.length > maxTurnChars) rawClean.take(maxTurnChars) + "…" else rawClean
            // Only tag USER messages with timestamps so the assistant never learns to echo [MM-dd HH:mm] prefixes
            val tsTag = if (role == "user" && msg.createdAtMillis > 0L) "[${msgTimeFmt.format(Date(msg.createdAtMillis))}] " else ""
            val clipped = "$tsTag$clippedBody"
            if (kept.isNotEmpty() && usedChars + clipped.length > totalCharBudget) break
            usedChars += clipped.length
            kept.add(0, role to clipped)
            if (msg.id > 0L) keptIds.add(msg.id)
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
        return HistoryWindow(keptIds = keptIds, pairs = merged)
    }

    private fun stripTrailingActionsForPreview(raw: String): String {
        var s = stripBotTimestamps(raw)
        val tagIdx = s.indexOf("<app_actions", ignoreCase = true)
        if (tagIdx >= 0) {
            s = s.substring(0, tagIdx)
        } else {
            val fenceIdx = s.lastIndexOf("```json")
            if (fenceIdx >= 0 && ACTION_JSON_KEY_REGEX.containsMatchIn(s.substring(fenceIdx))) {
                s = s.substring(0, fenceIdx)
            }
        }
        return s.trimEnd()
    }

    private fun extractOrRepairActionJson(rawAction: String): JSONObject? {
        val cleaned = rawAction
            .removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val first = cleaned.indexOf('{')
        if (first < 0) return null
        val sub = cleaned.substring(first)
        val last = sub.lastIndexOf('}')
        if (last > 0) {
            try {
                return JSONObject(sub.substring(0, last + 1))
            } catch (_: Exception) {
            }
        }
        // Salvage truncated JSON array/object up to the last complete object
        val lastObjEnd = sub.lastIndexOf('}')
        if (lastObjEnd > 0) {
            val prefix = sub.substring(0, lastObjEnd + 1).trimEnd(',', ' ', '\n', '\r', '\t')
            val candidates = listOf("$prefix]}", "$prefix}", "$prefix]]}")
            for (c in candidates) {
                try {
                    return JSONObject(c)
                } catch (_: Exception) {
                }
            }
        }
        return null
    }

    private fun parseResponseWithActions(raw: String, settings: AppSettings): BrainResult {
        val tagStart = raw.indexOf("<app_actions", ignoreCase = true)
        val visibleReplyRaw: String
        val actionJsonStr: String?
        if (tagStart >= 0) {
            visibleReplyRaw = raw.substring(0, tagStart)
            val gtIdx = raw.indexOf('>', tagStart)
            val contentStart = if (gtIdx >= 0) gtIdx + 1 else tagStart + "<app_actions".length
            val endIdx = raw.indexOf("</app_actions>", contentStart, ignoreCase = true)
            actionJsonStr = if (endIdx >= contentStart) {
                raw.substring(contentStart, endIdx).trim()
            } else {
                raw.substring(contentStart).trim()
            }
        } else {
            // Fallback: catch raw ```json { "create_tasks": ... } ``` blocks emitted without <app_actions>
            val fenceStart = raw.lastIndexOf("```json")
            val braceFallback = if (fenceStart >= 0) fenceStart else raw.lastIndexOf("\n{")
            if (braceFallback >= 0 && ACTION_JSON_KEY_REGEX.containsMatchIn(raw.substring(braceFallback))) {
                visibleReplyRaw = raw.substring(0, braceFallback)
                actionJsonStr = raw.substring(braceFallback).trim()
            } else {
                visibleReplyRaw = raw
                actionJsonStr = null
            }
        }

        val visibleReply = stripBotTimestamps(visibleReplyRaw)
            .ifBlank { "I'm here with you—tell me what's on your mind!" }

        if (actionJsonStr.isNullOrBlank()) {
            return BrainResult(reply = visibleReply)
        }

        val json = extractOrRepairActionJson(actionJsonStr)
            ?: return BrainResult(reply = visibleReply)

        val energy = optStr(json, "set_energy_mode")?.let {
            if (it.equals("LOW_ENERGY", true)) EnergyMode.LOW_ENERGY
            else if (it.equals("NORMAL", true)) EnergyMode.NORMAL else null
        }
        val personality = optStr(json, "set_personality")?.let { BotPersonality.fromString(it) }
        val aggLevel = optStr(json, "set_aggressive_level")?.let { AggressiveReminderLevel.fromString(it) }
        val customInstr = optStr(json, "set_custom_instructions")
        val threadTitle = optStr(json, "suggested_thread_title")
        val learnedProfile = optStr(json, "updated_learned_profile")

        val mems = mutableListOf<ParsedMemoryDraft>()
        val memArr = json.optJSONArray("save_memories") ?: JSONArray()
        for (i in 0 until memArr.length()) {
            val o = memArr.optJSONObject(i) ?: continue
            val c = o.optString("content").trim()
            if (c.isNotEmpty()) {
                mems.add(
                    ParsedMemoryDraft(
                        content = c,
                        tag = o.optString("tag", "Observation").ifBlank { "Observation" },
                        dailyOnly = o.optBoolean("daily_only", false),
                        linkedTaskId = if (!o.isNull("linked_task_id")) o.optLong("linked_task_id", -1L).takeIf { it > 0L } else null
                    )
                )
            }
        }

        val archiveMemIds = mutableListOf<Long>()
        val archArr = json.optJSONArray("archive_memory_ids") ?: JSONArray()
        for (i in 0 until archArr.length()) archArr.optLong(i, -1L).takeIf { it > 0L }?.let { archiveMemIds.add(it) }

        val forgetTopics = mutableListOf<String>()
        val forgetArr = json.optJSONArray("forget_topics") ?: JSONArray()
        for (i in 0 until forgetArr.length()) {
            val topic = forgetArr.optString(i, "").trim()
            if (topic.isNotEmpty()) forgetTopics.add(topic)
        }

        val createList = mutableListOf<ParsedTaskDraft>()
        val createArr = json.optJSONArray("create_tasks") ?: JSONArray()
        for (i in 0 until createArr.length()) {
            val o = createArr.optJSONObject(i) ?: continue
            val t = sanitizeTaskTitle(o.optString("title"))
            if (t.isEmpty()) continue
            val bucket = TaskBucket.fromString(o.optString("bucket"))
            val defMins = if (bucket == TaskBucket.DEEP_TASK) 60 else settings.defaultSparkMinutes
            val inMins = if (!o.isNull("remind_in_minutes")) o.optInt("remind_in_minutes", -1).takeIf { it > 0 } else null
            val remindAt = inMins?.let { System.currentTimeMillis() + it * 60_000L }
                ?: parseLocalIso(optStr(o, "remind_at_iso"))
            createList.add(
                ParsedTaskDraft(
                    title = t,
                    details = o.optString("details", "").trim(),
                    bucket = bucket,
                    targetShelfId = if (!o.isNull("shelf_id")) o.optLong("shelf_id", -1L).takeIf { it > 0L } else null,
                    targetShelfName = optStr(o, "shelf"),
                    category = o.optString("category", "General").ifBlank { "General" },
                    estimatedMinutes = o.optInt("estimated_minutes", defMins).coerceIn(1, 480),
                    remindAtMillis = remindAt,
                    remindInMinutes = inMins,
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
            val inMins = if (!o.isNull("remind_in_minutes")) o.optInt("remind_in_minutes", -1).takeIf { it > 0 } else null
            val remindAt = inMins?.let { System.currentTimeMillis() + it * 60_000L }
                ?: parseLocalIso(optStr(o, "remind_at_iso"))
            updateList.add(
                ParsedTaskUpdate(
                    id = id,
                    title = optStr(o, "title")?.let { sanitizeTaskTitle(it) }?.takeIf { it.isNotEmpty() },
                    details = optStr(o, "details"),
                    bucket = optStr(o, "bucket")?.let { TaskBucket.fromString(it) },
                    category = optStr(o, "category"),
                    estimatedMinutes = if (!o.isNull("estimated_minutes")) o.optInt("estimated_minutes", -1).takeIf { it in 1..480 } else null,
                    remindAtMillis = remindAt,
                    remindInMinutes = inMins,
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
            reply = visibleReply,
            setEnergyMode = energy,
            setPersonality = personality,
            setAggressiveLevel = aggLevel,
            updatedLearnedProfile = learnedProfile,
            setCustomInstructions = customInstr,
            memoriesToSave = mems,
            archiveMemoryIds = archiveMemIds,
            forgetTopics = forgetTopics,
            tasksToCreate = createList,
            tasksToUpdate = updateList,
            completeTaskIds = compIds,
            dropTaskIds = dropIds,
            alarmsToSet = alarms,
            timerToStart = timerAction,
            suggestedThreadTitle = threadTitle
        )
    }

    suspend fun processShelfBubbleCommand(
        commandText: String,
        settings: AppSettings,
        shelves: List<LifeShelf>,
        activeTasks: List<TaskItem>,
        sprints: List<SprintRule>
    ): BubbleCommandResult = withContext(Dispatchers.IO) {
        LocalParser.tryFastLocalBubbleCommand(commandText, shelves)?.let { return@withContext it }

        val attempts = buildAttemptPlan(settings).take(4)
        if (settings.offlineFallbackOnly || attempts.isEmpty()) {
            return@withContext BubbleCommandResult(
                reply = "Offline mode: tap Edit on any shelf directly, or go online for natural AI shelf commands!",
                usedFallback = true
            )
        }

        val shelfLines = shelves.joinToString("\n") { s ->
            "- id=${s.id} | ${s.emoji} ${s.name} | quiet=${s.isQuiet} | rule=${s.aiRule.take(80)}"
        }
        val taskLines = activeTasks.take(18).joinToString("\n") { t ->
            "- id=${t.id} | shelfId=${t.shelfId ?: 1L} | ${t.title.take(60)}"
        }
        val sprintLines = sprints.filter { it.isActive }.take(10).joinToString("\n") { sp ->
            "- ${sp.groupName}: ${sp.taskTitle} (${sp.estimatedMinutes}m)"
        }.ifBlank { "None" }

        val nowStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.getDefault()).format(Date())
        val prompt = """
            You are Small Potato's Floating Life-Workspace Commander. Time: $nowStr
            Current Shelves:
            $shelfLines
            Active Tasks (subset):
            ${taskLines.ifBlank { "None" }}
            Active Routines/Sprints:
            $sprintLines

            User command: "$commandText"

            Return ONLY valid JSON:
            {
              "reply": "Short clear confirmation (1 sentence)",
              "shelf_actions": [{"action":"CREATE|DELETE|RENAME|UPDATE_RULE|TOGGLE_QUIET","shelf_id":null,"name":"...","emoji":"📌","ai_rule":"1-line sorting rule","is_quiet":false}],
              "move_tasks": [{"task_id": 1, "target_shelf_id": null, "target_shelf_name": "..."}],
              "create_sprints": [{"group_name":"Exam Prep","task_title":"Physics","shelf_name":"Today & Urgent","category":"Study","estimated_minutes":120,"duration_days":7}],
              "create_tasks": [{"title":"...","details":"","bucket":"DEEP_TASK|MICRO_SPARK|IDEA_VAULT","category":"General","estimated_minutes":10,"remind_at_iso":null,"repeat_daily":false,"is_critical":false}],
              "set_highlight_title": null,
              "set_energy_mode": null,
              "set_personality": null
            }
            Notes: Use `create_sprints` for multi-day daily exam/habit commitments (`duration_days: null` if ongoing). Omit empty arrays.
        """.trimIndent()

        var lastErr: String? = null
        for ((prov, model, key) in attempts) {
            var pTok = 0; var oTok = 0; var cTok = 0
            try {
                val raw = when (prov) {
                    AiProvider.GEMINI -> {
                        val c = JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
                        GeminiBrain.streamGemini(key, model, "JSON only.", c, stream = false, maxOutputTokens = 550, disableThinking = settings.ecoTokenSaver, onUsage = { p, o, ch -> pTok = p; oTok = o; cTok = ch }) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(prov, key, model, m, stream = false, maxTokens = 550, onUsage = { p, o -> pTok = p; oTok = o }) {}
                    }
                }
                val parsed = parseBubbleCommandJson(raw, settings)
                if (parsed != null) {
                    return@withContext parsed.copy(promptTokens = pTok, outputTokens = oTok, cachedTokens = cTok)
                }
            } catch (e: ProviderHttpException) {
                recordFailureCooldown(prov, model, e)
                lastErr = e.message
            } catch (e: Exception) {
                lastErr = e.message
            }
        }
        BubbleCommandResult(
            reply = "Couldn't run that command online (${lastErr?.take(60) ?: "network error"}).",
            usedFallback = true
        )
    }

    suspend fun organizeParkedThoughts(
        thoughts: List<ParkedThought>,
        settings: AppSettings,
        shelves: List<LifeShelf>,
        activeTasks: List<TaskItem>
    ): BrainSortPlan = withContext(Dispatchers.IO) {
        if (thoughts.isEmpty()) return@withContext BrainSortPlan("Brain Park is empty!")
        val attempts = buildAttemptPlan(settings).take(4)
        if (settings.offlineFallbackOnly || attempts.isEmpty()) {
            return@withContext LocalParser.organizeThoughtsOffline(thoughts, shelves, settings)
        }

        val shelfLines = shelves.joinToString("\n") { s ->
            "- id=${s.id} | ${s.emoji} ${s.name} | rule=${s.aiRule.take(90)}"
        }
        val taskLines = activeTasks.take(15).joinToString("\n") { t ->
            "- id=${t.id} | ${t.title.take(55)}"
        }.ifBlank { "None" }
        val thoughtLines = thoughts.joinToString("\n") { th ->
            "- id=${th.id}: ${th.rawText.replace("\n", " ").take(220)}"
        }
        val nowStr = SimpleDateFormat("yyyy-MM-dd'T'HH:mm", Locale.getDefault()).format(Date())

        val prompt = """
            Sort these Brain Park thoughts cleanly using the user's current shelves. Fix voice-typing errors and NEVER duplicate existing tasks.
            Time: $nowStr
            Current Shelves:
            $shelfLines
            Existing Active Tasks:
            $taskLines
            Parked Thoughts:
            $thoughtLines

            Return ONLY valid JSON:
            {
              "summary": "Short 1-sentence summary of what you sorted",
              "suggested_shelves": [{"action":"CREATE","name":"...","emoji":"📌","ai_rule":"...","is_quiet":true}],
              "proposed_tasks": [{
                "source_thought_id": 1,
                "title": "Clean concise title",
                "details": "",
                "bucket": "DEEP_TASK|MICRO_SPARK|IDEA_VAULT",
                "target_shelf_id": 4,
                "suggested_new_shelf_name": null,
                "category": "Study|Drawing|Music|Life|Health|General",
                "estimated_minutes": 10,
                "remind_at_iso": null,
                "wake_up_at_iso": null,
                "repeat_daily": false,
                "is_critical": false
              }],
              "proposed_memories": [{"source_thought_id": 2, "content": "...", "tag": "Observation|Preference|Feeling|Life"}],
              "update_tasks": [{"id": 1, "details": "..."}],
              "discarded_thought_ids": []
            }
            Rules:
            - ALWAYS rewrite each `title` into a crisp, single-line title (<= 55 chars, NO newlines, NO raw voice ramble). Put extra context, dates, or conditions into `details` and `remind_at_iso`.
            - If a single parked thought contains distinct separate errands or prerequisites (e.g. two separate items), split them into separate `proposed_tasks` sharing the same `source_thought_id`.
            - Put shopping in Wishlist/Buy shelf, end-of-month/next-15-days in Future/Later shelf (optionally set `wake_up_at_iso`), routines in Daily Routines (`repeat_daily:true`), curiosity/random thoughts in Random Ideas (`IDEA_VAULT`). Only suggest a new shelf if 3+ thoughts clearly need it.
        """.trimIndent()

        for ((prov, model, key) in attempts) {
            var pTok = 0; var oTok = 0; var cTok = 0
            try {
                val raw = when (prov) {
                    AiProvider.GEMINI -> {
                        val c = JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
                        GeminiBrain.streamGemini(key, model, "JSON only.", c, stream = false, maxOutputTokens = 900, disableThinking = settings.ecoTokenSaver, onUsage = { p, o, ch -> pTok = p; oTok = o; cTok = ch }) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(prov, key, model, m, stream = false, maxTokens = 900, onUsage = { p, o -> pTok = p; oTok = o }) {}
                    }
                }
                val parsed = parseBrainSortPlanJson(raw, thoughts, settings)
                if (parsed != null) {
                    return@withContext parsed.copy(promptTokens = pTok, outputTokens = oTok, cachedTokens = cTok)
                }
            } catch (e: ProviderHttpException) {
                recordFailureCooldown(prov, model, e)
            } catch (_: Exception) {
            }
        }
        LocalParser.organizeThoughtsOffline(thoughts, shelves, settings)
    }

    suspend fun synthesizePrivateBehaviorReport(
        privacySafeMetricsSummary: String,
        settings: AppSettings
    ): Result<Pair<String, Triple<Int, Int, Int>>> = withContext(Dispatchers.IO) {
        val attempts = buildAttemptPlan(settings).take(3)
        if (settings.offlineFallbackOnly || attempts.isEmpty()) {
            return@withContext Result.failure(RuntimeException("Enable an online AI provider key first to generate Behavioral Diagnosis."))
        }
        val prompt = """
            You are a Kaizen Behavioral & Habit System Analyst.
            Notice: NO private chats or personal feelings are shown for privacy. Analyze ONLY these quantitative habit & app-structure metrics and write a concise, practical report (<180 words) with 4 crisp bullet sections:
            1. Peak Focus & Distraction Windows
            2. Recurring Friction / Failure Patterns
            3. Ideal Tone & Task Sizing
            4. Recommended Shelf / Routine Tweaks

            $privacySafeMetricsSummary
        """.trimIndent()

        var lastErr: String? = null
        for ((prov, model, key) in attempts) {
            var pTok = 0; var oTok = 0; var cTok = 0
            try {
                val reply = when (prov) {
                    AiProvider.GEMINI -> {
                        val c = JSONArray().put(JSONObject().put("role", "user").put("parts", JSONArray().put(JSONObject().put("text", prompt))))
                        GeminiBrain.streamGemini(key, model, "Concise anonymous behavioral report only.", c, stream = false, maxOutputTokens = 380, disableThinking = settings.ecoTokenSaver, onUsage = { p, o, ch -> pTok = p; oTok = o; cTok = ch }) {}
                    }
                    else -> {
                        val m = JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                        OpenAiCompatClient.streamChat(prov, key, model, m, stream = false, maxTokens = 380, onUsage = { p, o -> pTok = p; oTok = o }) {}
                    }
                }.trim()
                if (reply.isNotBlank()) {
                    val header = "=== Small Potato Private Pattern & System Report ===\n(Behavioral metrics only — zero personal chats/memories included)\n\n"
                    return@withContext Result.success(
                        Pair(header + reply + "\n\n---\n" + privacySafeMetricsSummary, Triple(pTok, oTok, cTok))
                    )
                }
            } catch (e: ProviderHttpException) {
                recordFailureCooldown(prov, model, e)
                lastErr = e.message
            } catch (e: Exception) {
                lastErr = e.message
            }
        }
        Result.failure(RuntimeException(lastErr ?: "Could not reach AI provider"))
    }

    private fun extractJsonObject(raw: String): JSONObject? {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        return try {
            val first = cleaned.indexOf('{')
            val last = cleaned.lastIndexOf('}')
            if (first >= 0 && last > first) JSONObject(cleaned.substring(first, last + 1)) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun parseBubbleCommandJson(raw: String, settings: AppSettings): BubbleCommandResult? {
        val json = extractJsonObject(raw) ?: return null
        val reply = json.optString("reply", "Done!").ifBlank { "Done!" }

        val shelfActs = mutableListOf<ParsedShelfAction>()
        val sArr = json.optJSONArray("shelf_actions") ?: JSONArray()
        for (i in 0 until sArr.length()) {
            val o = sArr.optJSONObject(i) ?: continue
            val act = o.optString("action", "").trim()
            if (act.isEmpty()) continue
            shelfActs.add(
                ParsedShelfAction(
                    action = act,
                    shelfId = if (!o.isNull("shelf_id")) o.optLong("shelf_id", -1L).takeIf { it > 0L } else null,
                    name = optStr(o, "name"),
                    emoji = optStr(o, "emoji"),
                    aiRule = optStr(o, "ai_rule"),
                    isQuiet = if (!o.isNull("is_quiet")) o.optBoolean("is_quiet") else null
                )
            )
        }

        val moves = mutableListOf<ParsedMoveTaskAction>()
        val mvArr = json.optJSONArray("move_tasks") ?: JSONArray()
        for (i in 0 until mvArr.length()) {
            val o = mvArr.optJSONObject(i) ?: continue
            val tid = o.optLong("task_id", -1L)
            if (tid <= 0L) continue
            moves.add(
                ParsedMoveTaskAction(
                    taskId = tid,
                    targetShelfId = if (!o.isNull("target_shelf_id")) o.optLong("target_shelf_id", -1L).takeIf { it > 0L } else null,
                    targetShelfName = optStr(o, "target_shelf_name")
                )
            )
        }

        val sprints = mutableListOf<ParsedSprintDraft>()
        val spArr = json.optJSONArray("create_sprints") ?: JSONArray()
        for (i in 0 until spArr.length()) {
            val o = spArr.optJSONObject(i) ?: continue
            val title = o.optString("task_title", "").trim()
            if (title.isEmpty()) continue
            sprints.add(
                ParsedSprintDraft(
                    groupName = o.optString("group_name", "Sprint").ifBlank { "Sprint" },
                    taskTitle = title,
                    shelfName = optStr(o, "shelf_name"),
                    category = o.optString("category", "Study").ifBlank { "Study" },
                    estimatedMinutes = o.optInt("estimated_minutes", 60).coerceIn(1, 480),
                    durationDays = if (!o.isNull("duration_days")) o.optInt("duration_days", -1).takeIf { it > 0 } else null
                )
            )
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
                    targetShelfId = if (!o.isNull("shelf_id")) o.optLong("shelf_id", -1L).takeIf { it > 0L } else null,
                    targetShelfName = optStr(o, "shelf"),
                    category = o.optString("category", "General").ifBlank { "General" },
                    estimatedMinutes = o.optInt("estimated_minutes", defMins).coerceIn(1, 480),
                    remindAtMillis = parseLocalIso(optStr(o, "remind_at_iso")),
                    repeatDaily = o.optBoolean("repeat_daily", false),
                    isCritical = o.optBoolean("is_critical", false)
                )
            )
        }

        return BubbleCommandResult(
            reply = reply,
            shelfActions = shelfActs,
            moveTasks = moves,
            sprintsToCreate = sprints,
            tasksToCreate = createList,
            highlightTitle = optStr(json, "set_highlight_title"),
            setEnergyMode = optStr(json, "set_energy_mode")?.let {
                if (it.equals("LOW_ENERGY", true)) EnergyMode.LOW_ENERGY
                else if (it.equals("NORMAL", true)) EnergyMode.NORMAL else null
            },
            setPersonality = optStr(json, "set_personality")?.let { BotPersonality.fromString(it) }
        )
    }

    private fun parseBrainSortPlanJson(
        raw: String,
        thoughts: List<ParkedThought>,
        settings: AppSettings
    ): BrainSortPlan? {
        val json = extractJsonObject(raw) ?: return null
        val thoughtMap = thoughts.associateBy { it.id }

        val sugShelves = mutableListOf<ParsedShelfAction>()
        val shArr = json.optJSONArray("suggested_shelves") ?: JSONArray()
        for (i in 0 until shArr.length()) {
            val o = shArr.optJSONObject(i) ?: continue
            val name = optStr(o, "name") ?: continue
            sugShelves.add(
                ParsedShelfAction(
                    action = o.optString("action", "CREATE").ifBlank { "CREATE" },
                    name = name,
                    emoji = optStr(o, "emoji") ?: "📌",
                    aiRule = optStr(o, "ai_rule") ?: "",
                    isQuiet = if (!o.isNull("is_quiet")) o.optBoolean("is_quiet", true) else true
                )
            )
        }

        val proposedTasks = mutableListOf<SortProposedTask>()
        val tArr = json.optJSONArray("proposed_tasks") ?: JSONArray()
        for (i in 0 until tArr.length()) {
            val o = tArr.optJSONObject(i) ?: continue
            val title = sanitizeTaskTitle(o.optString("title", ""))
            if (title.isEmpty()) continue
            val tid = o.optLong("source_thought_id", -1L)
            val bucket = TaskBucket.fromString(o.optString("bucket"))
            val defMins = if (bucket == TaskBucket.DEEP_TASK) 60 else settings.defaultSparkMinutes
            proposedTasks.add(
                SortProposedTask(
                    sourceThoughtId = tid,
                    originalThought = thoughtMap[tid]?.rawText ?: "",
                    title = title,
                    details = o.optString("details", ""),
                    bucket = bucket,
                    targetShelfId = if (!o.isNull("target_shelf_id")) o.optLong("target_shelf_id", -1L).takeIf { it > 0L } else null,
                    suggestedNewShelfName = optStr(o, "suggested_new_shelf_name"),
                    category = o.optString("category", "General").ifBlank { "General" },
                    estimatedMinutes = o.optInt("estimated_minutes", defMins).coerceIn(1, 480),
                    remindAtMillis = parseLocalIso(optStr(o, "remind_at_iso")),
                    wakeUpAtMillis = parseLocalIso(optStr(o, "wake_up_at_iso")),
                    repeatDaily = o.optBoolean("repeat_daily", false),
                    isCritical = o.optBoolean("is_critical", false),
                    selected = true
                )
            )
        }

        val proposedMems = mutableListOf<SortProposedMemory>()
        val mArr = json.optJSONArray("proposed_memories") ?: JSONArray()
        for (i in 0 until mArr.length()) {
            val o = mArr.optJSONObject(i) ?: continue
            val c = o.optString("content", "").trim()
            if (c.isEmpty()) continue
            proposedMems.add(
                SortProposedMemory(
                    sourceThoughtId = o.optLong("source_thought_id", -1L),
                    content = c,
                    tag = o.optString("tag", "Observation").ifBlank { "Observation" },
                    selected = true
                )
            )
        }

        val updList = mutableListOf<ParsedTaskUpdate>()
        val uArr = json.optJSONArray("update_tasks") ?: JSONArray()
        for (i in 0 until uArr.length()) {
            val o = uArr.optJSONObject(i) ?: continue
            val id = o.optLong("id", -1L)
            if (id <= 0L) continue
            updList.add(
                ParsedTaskUpdate(
                    id = id,
                    details = optStr(o, "details"),
                    remindAtMillis = parseLocalIso(optStr(o, "remind_at_iso")),
                    repeatDaily = if (!o.isNull("repeat_daily")) o.optBoolean("repeat_daily") else null,
                    isCritical = if (!o.isNull("is_critical")) o.optBoolean("is_critical") else null
                )
            )
        }

        val discarded = mutableListOf<Long>()
        val dArr = json.optJSONArray("discarded_thought_ids") ?: JSONArray()
        for (i in 0 until dArr.length()) dArr.optLong(i, -1L).takeIf { it > 0L }?.let { discarded.add(it) }

        return BrainSortPlan(
            summary = json.optString("summary", "Sorted ${proposedTasks.size + proposedMems.size} thoughts!"),
            proposedTasks = proposedTasks,
            proposedMemories = proposedMems,
            discardedThoughtIds = discarded,
            suggestedShelves = sugShelves,
            updatedTaskIds = updList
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
