package com.smallpotato.app.data

import android.content.Context
import android.net.Uri
import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.ChatThread
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.ResurfaceSource
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.model.UserPatternProfile
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter

object BackupManager {

    fun exportJsonString(repo: AppRepository): String {
        val settings = repo.prefs.loadSettings()
        val pattern = repo.prefs.loadPatternProfile()
        val threads = repo.db.getAllThreads()
        val messages = repo.db.getAllMessagesForBackup()
        val tasks = repo.db.getAllTasks()
        val memories = repo.db.getAllMemories()
        val alarms = repo.db.getAllAlarms()

        return JSONObject().apply {
            put("version", 2)
            put("exportedAtMillis", System.currentTimeMillis())

            put("settings", JSONObject().apply {
                put("botName", settings.botName)
                put("primaryProvider", settings.primaryProvider.name)
                put("autoSwitchProviders", settings.autoSwitchProviders)
                put("ecoTokenSaver", settings.ecoTokenSaver)
                put("aiBackgroundNudges", settings.aiBackgroundNudges)
                put("geminiApiKey", settings.geminiApiKey)
                put("geminiModel", settings.geminiModel)
                put("groqApiKey", settings.groqApiKey)
                put("groqModel", settings.groqModel)
                put("openRouterApiKey", settings.openRouterApiKey)
                put("openRouterModel", settings.openRouterModel)
                put("mistralApiKey", settings.mistralApiKey)
                put("mistralModel", settings.mistralModel)
                put("personality", settings.personality.name)
                put("customInstructions", settings.customInstructions)
                put("voiceAutoSend", settings.voiceAutoSend)
                put("useWhisperVoice", settings.useWhisperVoice)
                put("streamReplies", settings.streamReplies)
                put("energyMode", settings.energyMode.name)
                put("checkInsEnabled", settings.checkInsEnabled)
                put("checkInTimes", JSONArray(settings.checkInTimes))
                put("quietHoursEnabled", settings.quietHoursEnabled)
                put("quietStart", settings.quietStart)
                put("quietEnd", settings.quietEnd)
                put("deepWarmupMinutes", settings.deepWarmupMinutes)
                put("deepHalfwayCheckInEnabled", settings.deepHalfwayCheckInEnabled)
                put("defaultSparkMinutes", settings.defaultSparkMinutes)
                put("aggressiveLevel", settings.aggressiveLevel.name)
                put("aggressiveIntervalMinutes", settings.aggressiveIntervalMinutes)
                put("consequenceMotivationEnabled", settings.consequenceMotivationEnabled)
                put("weeklyResurfaceEnabled", settings.weeklyResurfaceEnabled)
                put("resurfaceDaysOfWeek", JSONArray(settings.resurfaceDaysOfWeek.toList()))
                put("weeklyResurfaceTime", settings.weeklyResurfaceTime)
                put("resurfaceCount", settings.resurfaceCount)
                put("resurfaceSource", settings.resurfaceSource.name)
                put("resurfaceMinAgeDays", settings.resurfaceMinAgeDays)
                put("offlineFallbackOnly", settings.offlineFallbackOnly)
            })

            put("patternProfile", JSONObject().apply {
                put("learnedSummary", pattern.learnedSummary)
                put("totalCompleted", pattern.totalCompleted)
                put("totalSnoozed", pattern.totalSnoozed)
                put("messagesSinceLastSynthesis", pattern.messagesSinceLastSynthesis)
                put("activeHourCounts", JSONObject().apply {
                    pattern.activeHourCounts.forEach { (h, c) -> put(h.toString(), c) }
                })
            })

            put("threads", JSONArray().apply {
                threads.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("title", t.title)
                        put("mode", t.mode.name)
                        put("createdAtMillis", t.createdAtMillis)
                        put("updatedAtMillis", t.updatedAtMillis)
                    })
                }
            })

            put("tasks", JSONArray().apply {
                tasks.forEach { t ->
                    put(JSONObject().apply {
                        put("id", t.id)
                        put("title", t.title)
                        put("details", t.details)
                        put("bucket", t.bucket.name)
                        put("category", t.category)
                        put("estimatedMinutes", t.estimatedMinutes)
                        put("remindAtMillis", t.remindAtMillis ?: JSONObject.NULL)
                        put("repeatDaily", t.repeatDaily)
                        put("isCritical", t.isCritical)
                        put("snoozeCount", t.snoozeCount)
                        put("deepWarmupSent", t.deepWarmupSent)
                        put("deepHalfwaySent", t.deepHalfwaySent)
                        put("status", t.status.name)
                        put("lastNudgedAtMillis", t.lastNudgedAtMillis ?: JSONObject.NULL)
                        put("createdAtMillis", t.createdAtMillis)
                        put("completedAtMillis", t.completedAtMillis ?: JSONObject.NULL)
                    })
                }
            })

            put("memories", JSONArray().apply {
                memories.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("content", m.content)
                        put("tag", m.tag)
                        put("createdAtMillis", m.createdAtMillis)
                        put("lastReferencedAtMillis", m.lastReferencedAtMillis ?: JSONObject.NULL)
                    })
                }
            })

            put("alarms", JSONArray().apply {
                alarms.forEach { a ->
                    put(JSONObject().apply {
                        put("id", a.id)
                        put("label", a.label)
                        put("triggerAtMillis", a.triggerAtMillis)
                        put("repeatDaily", a.repeatDaily)
                        put("enabled", a.enabled)
                    })
                }
            })

            put("messages", JSONArray().apply {
                messages.forEach { m ->
                    put(JSONObject().apply {
                        put("id", m.id)
                        put("threadId", m.threadId)
                        put("sender", m.sender.name)
                        put("text", m.text)
                        put("createdAtMillis", m.createdAtMillis)
                        put("linkedTaskIds", JSONArray(m.linkedTaskIds))
                        put("savedMemories", JSONArray(m.savedMemories))
                        put("imageNote", m.imageNote)
                    })
                }
            })
        }.toString(2)
    }

    fun exportToUri(context: Context, uri: Uri, repo: AppRepository): Result<String> {
        return try {
            val json = exportJsonString(repo)
            context.contentResolver.openOutputStream(uri)?.use { os ->
                OutputStreamWriter(os, Charsets.UTF_8).use { it.write(json) }
            } ?: return Result.failure(RuntimeException("Could not open backup destination"))
            Result.success("Backup saved successfully!")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun importFromUri(context: Context, uri: Uri, repo: AppRepository): Result<String> {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.use { ins ->
                BufferedReader(InputStreamReader(ins, Charsets.UTF_8)).use { it.readText() }
            } ?: return Result.failure(RuntimeException("Could not read selected file"))

            val root = JSONObject(raw)
            val threads = mutableListOf<ChatThread>()
            val threadsArr = root.optJSONArray("threads") ?: JSONArray()
            for (i in 0 until threadsArr.length()) {
                val o = threadsArr.getJSONObject(i)
                threads.add(
                    ChatThread(
                        id = o.optLong("id", (i + 1).toLong()),
                        title = o.optString("title", "Main Chat"),
                        mode = ChatMode.fromString(o.optString("mode")),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        updatedAtMillis = o.optLong("updatedAtMillis", System.currentTimeMillis())
                    )
                )
            }

            val tasks = mutableListOf<TaskItem>()
            val tasksArr = root.optJSONArray("tasks") ?: JSONArray()
            for (i in 0 until tasksArr.length()) {
                val o = tasksArr.getJSONObject(i)
                tasks.add(
                    TaskItem(
                        id = o.optLong("id", (i + 1).toLong()),
                        title = o.optString("title", "Task"),
                        details = o.optString("details", ""),
                        bucket = TaskBucket.fromString(o.optString("bucket")),
                        category = o.optString("category", "General"),
                        estimatedMinutes = o.optInt("estimatedMinutes", 10),
                        remindAtMillis = if (o.isNull("remindAtMillis")) null else o.optLong("remindAtMillis"),
                        repeatDaily = o.optBoolean("repeatDaily", false),
                        isCritical = o.optBoolean("isCritical", false),
                        snoozeCount = o.optInt("snoozeCount", 0),
                        deepWarmupSent = o.optBoolean("deepWarmupSent", false),
                        deepHalfwaySent = o.optBoolean("deepHalfwaySent", false),
                        status = TaskStatus.fromString(o.optString("status")),
                        lastNudgedAtMillis = if (o.isNull("lastNudgedAtMillis")) null else o.optLong("lastNudgedAtMillis"),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        completedAtMillis = if (o.isNull("completedAtMillis")) null else o.optLong("completedAtMillis")
                    )
                )
            }

            val memories = mutableListOf<MemoryItem>()
            val memArr = root.optJSONArray("memories") ?: JSONArray()
            for (i in 0 until memArr.length()) {
                val o = memArr.getJSONObject(i)
                memories.add(
                    MemoryItem(
                        id = o.optLong("id", (i + 1).toLong()),
                        content = o.optString("content", ""),
                        tag = o.optString("tag", "Observation"),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        lastReferencedAtMillis = if (o.isNull("lastReferencedAtMillis")) null else o.optLong("lastReferencedAtMillis")
                    )
                )
            }

            val alarms = mutableListOf<LoudAlarmItem>()
            val alarmArr = root.optJSONArray("alarms") ?: JSONArray()
            for (i in 0 until alarmArr.length()) {
                val o = alarmArr.getJSONObject(i)
                alarms.add(
                    LoudAlarmItem(
                        id = o.optLong("id", (i + 1).toLong()),
                        label = o.optString("label", "Alarm"),
                        triggerAtMillis = o.optLong("triggerAtMillis", System.currentTimeMillis()),
                        repeatDaily = o.optBoolean("repeatDaily", false),
                        enabled = o.optBoolean("enabled", true)
                    )
                )
            }

            val messages = mutableListOf<ChatMessage>()
            val msgArr = root.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until msgArr.length()) {
                val o = msgArr.getJSONObject(i)
                val idsArr = o.optJSONArray("linkedTaskIds") ?: JSONArray()
                val ids = (0 until idsArr.length()).map { idsArr.optLong(it) }.filter { it > 0L }
                val memsArr = o.optJSONArray("savedMemories") ?: JSONArray()
                val mems = (0 until memsArr.length()).mapNotNull { memsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                messages.add(
                    ChatMessage(
                        id = o.optLong("id", (i + 1).toLong()),
                        threadId = o.optLong("threadId", 1L),
                        sender = Sender.fromString(o.optString("sender")),
                        text = o.optString("text", ""),
                        createdAtMillis = o.optLong("createdAtMillis", System.currentTimeMillis()),
                        linkedTaskIds = ids,
                        savedMemories = mems,
                        imageNote = o.optString("imageNote", "")
                    )
                )
            }

            root.optJSONObject("settings")?.let { s ->
                val current = repo.prefs.loadSettings()
                val checkTimesArr = s.optJSONArray("checkInTimes")
                val checkTimes = if (checkTimesArr != null) {
                    (0 until checkTimesArr.length()).map { checkTimesArr.optString(it) }.filter { it.isNotBlank() }
                } else current.checkInTimes
                val daysArr = s.optJSONArray("resurfaceDaysOfWeek")
                val daysSet = if (daysArr != null) {
                    (0 until daysArr.length()).map { daysArr.optInt(it) }.toSet()
                } else current.resurfaceDaysOfWeek

                repo.prefs.saveSettings(
                    current.copy(
                        botName = s.optString("botName", current.botName),
                        primaryProvider = AiProvider.fromString(s.optString("primaryProvider", current.primaryProvider.name)),
                        autoSwitchProviders = s.optBoolean("autoSwitchProviders", current.autoSwitchProviders),
                        ecoTokenSaver = s.optBoolean("ecoTokenSaver", current.ecoTokenSaver),
                        aiBackgroundNudges = s.optBoolean("aiBackgroundNudges", current.aiBackgroundNudges),
                        geminiApiKey = s.optString("geminiApiKey", "").ifBlank { current.geminiApiKey },
                        geminiModel = s.optString("geminiModel", current.geminiModel),
                        groqApiKey = s.optString("groqApiKey", "").ifBlank { current.groqApiKey },
                        groqModel = s.optString("groqModel", current.groqModel),
                        openRouterApiKey = s.optString("openRouterApiKey", "").ifBlank { current.openRouterApiKey },
                        openRouterModel = s.optString("openRouterModel", current.openRouterModel),
                        mistralApiKey = s.optString("mistralApiKey", "").ifBlank { current.mistralApiKey },
                        mistralModel = s.optString("mistralModel", current.mistralModel),
                        personality = BotPersonality.fromString(s.optString("personality", current.personality.name)),
                        customInstructions = s.optString("customInstructions", current.customInstructions),
                        voiceAutoSend = s.optBoolean("voiceAutoSend", current.voiceAutoSend),
                        useWhisperVoice = s.optBoolean("useWhisperVoice", current.useWhisperVoice),
                        streamReplies = s.optBoolean("streamReplies", current.streamReplies),
                        energyMode = EnergyMode.fromString(s.optString("energyMode", current.energyMode.name)),
                        checkInsEnabled = s.optBoolean("checkInsEnabled", current.checkInsEnabled),
                        checkInTimes = checkTimes,
                        quietHoursEnabled = s.optBoolean("quietHoursEnabled", current.quietHoursEnabled),
                        quietStart = s.optString("quietStart", current.quietStart),
                        quietEnd = s.optString("quietEnd", current.quietEnd),
                        deepWarmupMinutes = s.optInt("deepWarmupMinutes", current.deepWarmupMinutes),
                        deepHalfwayCheckInEnabled = s.optBoolean("deepHalfwayCheckInEnabled", current.deepHalfwayCheckInEnabled),
                        defaultSparkMinutes = s.optInt("defaultSparkMinutes", current.defaultSparkMinutes),
                        aggressiveLevel = AggressiveReminderLevel.fromString(s.optString("aggressiveLevel", current.aggressiveLevel.name)),
                        aggressiveIntervalMinutes = s.optInt("aggressiveIntervalMinutes", current.aggressiveIntervalMinutes),
                        consequenceMotivationEnabled = s.optBoolean("consequenceMotivationEnabled", current.consequenceMotivationEnabled),
                        weeklyResurfaceEnabled = s.optBoolean("weeklyResurfaceEnabled", current.weeklyResurfaceEnabled),
                        resurfaceDaysOfWeek = daysSet.ifEmpty { current.resurfaceDaysOfWeek },
                        weeklyResurfaceTime = s.optString("weeklyResurfaceTime", current.weeklyResurfaceTime),
                        resurfaceCount = s.optInt("resurfaceCount", current.resurfaceCount),
                        resurfaceSource = ResurfaceSource.fromString(s.optString("resurfaceSource", current.resurfaceSource.name)),
                        resurfaceMinAgeDays = s.optInt("resurfaceMinAgeDays", current.resurfaceMinAgeDays),
                        offlineFallbackOnly = s.optBoolean("offlineFallbackOnly", current.offlineFallbackOnly)
                    )
                )
            }

            root.optJSONObject("patternProfile")?.let { p ->
                val hrsObj = p.optJSONObject("activeHourCounts")
                val hrMap = mutableMapOf<Int, Int>()
                if (hrsObj != null) {
                    hrsObj.keys().forEach { k ->
                        val h = k.toIntOrNull()
                        if (h != null) hrMap[h] = hrsObj.optInt(k, 0)
                    }
                }
                repo.prefs.savePatternProfile(
                    UserPatternProfile(
                        learnedSummary = p.optString("learnedSummary", ""),
                        totalCompleted = p.optInt("totalCompleted", 0),
                        totalSnoozed = p.optInt("totalSnoozed", 0),
                        activeHourCounts = hrMap,
                        messagesSinceLastSynthesis = p.optInt("messagesSinceLastSynthesis", 0)
                    )
                )
            }

            repo.db.replaceAllDataFromBackup(threads, messages, tasks, memories, alarms)
            val firstThreadId = threads.firstOrNull()?.id ?: 1L
            repo.prefs.setCurrentThreadId(firstThreadId)
            repo.refreshAll()
            com.smallpotato.app.notifications.ReminderScheduler.rescheduleAll(context)
            Result.success("Restored ${messages.size} messages, ${memories.size} memories, and ${tasks.size} tasks!")
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
