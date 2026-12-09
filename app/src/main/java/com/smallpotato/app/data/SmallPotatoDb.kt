package com.smallpotato.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus

class SmallPotatoDb(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE tasks (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                details TEXT NOT NULL DEFAULT '',
                bucket TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT 'General',
                estimated_minutes INTEGER NOT NULL DEFAULT 10,
                remind_at_millis INTEGER,
                repeat_daily INTEGER NOT NULL DEFAULT 0,
                deep_warmup_sent INTEGER NOT NULL DEFAULT 0,
                deep_halfway_sent INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'ACTIVE',
                last_nudged_at_millis INTEGER,
                created_at_millis INTEGER NOT NULL,
                completed_at_millis INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                sender TEXT NOT NULL,
                text TEXT NOT NULL,
                created_at_millis INTEGER NOT NULL,
                linked_task_ids TEXT NOT NULL DEFAULT '',
                saved_memories TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE memories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                content TEXT NOT NULL,
                tag TEXT NOT NULL DEFAULT 'Observation',
                created_at_millis INTEGER NOT NULL,
                last_referenced_at_millis INTEGER
            )
            """.trimIndent()
        )
        seedWelcome(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS memories (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    content TEXT NOT NULL,
                    tag TEXT NOT NULL DEFAULT 'Observation',
                    created_at_millis INTEGER NOT NULL,
                    last_referenced_at_millis INTEGER
                )
                """.trimIndent()
            )
            try {
                db.execSQL("ALTER TABLE messages ADD COLUMN saved_memories TEXT NOT NULL DEFAULT ''")
            } catch (_: Exception) {
            }
        }
        if (oldVersion < 3) {
            try {
                db.execSQL("ALTER TABLE tasks ADD COLUMN repeat_daily INTEGER NOT NULL DEFAULT 0")
            } catch (_: Exception) {
            }
        }
    }

    private fun seedWelcome(db: SQLiteDatabase) {
        val values = ContentValues().apply {
            put("sender", Sender.BOT.name)
            put(
                "text",
                "Hey! I'm Small Potato 🥔\n\n" +
                    "Think of me like a friend you can text anytime—about how you're feeling, random things you noticed today, mental health check-ins, or ideas you want suggestions on.\n\n" +
                    "Whenever you *do* want me to remember something or ping you later like a friend, just mention it naturally in chat (type or tap 🎤). And whenever you want smarter AI replies, paste your Gemini key in Settings!"
            )
            put("created_at_millis", System.currentTimeMillis())
            put("linked_task_ids", "")
            put("saved_memories", "")
        }
        db.insert("messages", null, values)
    }

    @Synchronized
    fun insertTask(task: TaskItem): Long {
        val cv = taskToContentValues(task)
        return writableDatabase.insert("tasks", null, cv)
    }

    @Synchronized
    fun updateTask(task: TaskItem) {
        val cv = taskToContentValues(task)
        writableDatabase.update("tasks", cv, "id = ?", arrayOf(task.id.toString()))
    }

    @Synchronized
    fun deleteTask(taskId: Long) {
        writableDatabase.delete("tasks", "id = ?", arrayOf(taskId.toString()))
    }

    @Synchronized
    fun getTaskById(id: Long): TaskItem? {
        readableDatabase.rawQuery(
            "SELECT * FROM tasks WHERE id = ? LIMIT 1",
            arrayOf(id.toString())
        ).use { cursor ->
            return if (cursor.moveToFirst()) cursorToTask(cursor) else null
        }
    }

    @Synchronized
    fun getAllTasks(): List<TaskItem> {
        val list = mutableListOf<TaskItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM tasks ORDER BY CASE WHEN status = 'ACTIVE' THEN 0 ELSE 1 END, COALESCE(remind_at_millis, 9999999999999) ASC, created_at_millis DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursorToTask(cursor))
            }
        }
        return list
    }

    @Synchronized
    fun getActiveTasks(): List<TaskItem> {
        val list = mutableListOf<TaskItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM tasks WHERE status = 'ACTIVE' ORDER BY COALESCE(remind_at_millis, 9999999999999) ASC, created_at_millis DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(cursorToTask(cursor))
            }
        }
        return list
    }

    @Synchronized
    fun getSparkSuggestions(
        energyMode: EnergyMode,
        excludeId: Long? = null,
        limit: Int = 3
    ): List<TaskItem> {
        val allActive = getActiveTasks()
        val now = System.currentTimeMillis()
        val sixHoursAgo = now - 6 * 3600_000L

        val candidates = allActive.filter { task ->
            val bucketOk = when (energyMode) {
                EnergyMode.LOW_ENERGY -> task.bucket == TaskBucket.MICRO_SPARK
                EnergyMode.NORMAL -> task.bucket == TaskBucket.MICRO_SPARK || task.bucket == TaskBucket.IDEA_VAULT
            }
            bucketOk && (excludeId == null || task.id != excludeId)
        }

        if (candidates.isEmpty()) return emptyList()

        val fresh = candidates.filter { (it.lastNudgedAtMillis ?: 0L) < sixHoursAgo }.shuffled()
        val stale = candidates.filter { (it.lastNudgedAtMillis ?: 0L) >= sixHoursAgo }.shuffled()
        return (fresh + stale).take(limit)
    }

    @Synchronized
    fun getResurfaceCandidates(limit: Int = 2): List<TaskItem> {
        val now = System.currentTimeMillis()
        val twoDaysAgo = now - 2L * 24 * 3600_000L
        val active = getActiveTasks()

        val vault = active.filter { it.bucket == TaskBucket.IDEA_VAULT }
            .sortedBy { it.lastNudgedAtMillis ?: it.createdAtMillis }
        if (vault.isNotEmpty()) return vault.take(limit)

        return active.filter { it.createdAtMillis < twoDaysAgo && it.remindAtMillis == null }
            .sortedBy { it.lastNudgedAtMillis ?: it.createdAtMillis }
            .take(limit)
    }

    @Synchronized
    fun insertMemory(memory: MemoryItem): Long {
        // Avoid near-duplicate memory rows
        val existing = getAllMemories()
        val dup = existing.firstOrNull {
            it.content.equals(memory.content.trim(), ignoreCase = true)
        }
        if (dup != null) return dup.id

        val cv = ContentValues().apply {
            put("content", memory.content.trim())
            put("tag", memory.tag.trim().ifEmpty { "Observation" })
            put("created_at_millis", memory.createdAtMillis)
            if (memory.lastReferencedAtMillis != null) {
                put("last_referenced_at_millis", memory.lastReferencedAtMillis)
            } else {
                putNull("last_referenced_at_millis")
            }
        }
        return writableDatabase.insert("memories", null, cv)
    }

    @Synchronized
    fun deleteMemory(id: Long) {
        writableDatabase.delete("memories", "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun markMemoryReferenced(id: Long) {
        val cv = ContentValues().apply {
            put("last_referenced_at_millis", System.currentTimeMillis())
        }
        writableDatabase.update("memories", cv, "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun getAllMemories(): List<MemoryItem> {
        val list = mutableListOf<MemoryItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM memories ORDER BY created_at_millis DESC",
            null
        ).use { cursor ->
            val refIdx = cursor.getColumnIndexOrThrow("last_referenced_at_millis")
            while (cursor.moveToNext()) {
                list.add(
                    MemoryItem(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        content = cursor.getString(cursor.getColumnIndexOrThrow("content")),
                        tag = cursor.getString(cursor.getColumnIndexOrThrow("tag")),
                        createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
                        lastReferencedAtMillis = if (cursor.isNull(refIdx)) null else cursor.getLong(refIdx)
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun pickMemoryToResurface(): MemoryItem? {
        val memories = getAllMemories()
        if (memories.isEmpty()) return null
        return memories.minByOrNull { it.lastReferencedAtMillis ?: it.createdAtMillis }
    }

    @Synchronized
    fun insertMessage(message: ChatMessage): Long {
        val cv = ContentValues().apply {
            put("sender", message.sender.name)
            put("text", message.text)
            put("created_at_millis", message.createdAtMillis)
            put("linked_task_ids", message.linkedTaskIds.joinToString(","))
            put("saved_memories", message.savedMemories.joinToString("\n"))
        }
        return writableDatabase.insert("messages", null, cv)
    }

    @Synchronized
    fun getMessages(): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT * FROM messages ORDER BY created_at_millis ASC, id ASC",
            null
        ).use { cursor ->
            val memCol = cursor.getColumnIndex("saved_memories")
            while (cursor.moveToNext()) {
                val rawIds = cursor.getString(cursor.getColumnIndexOrThrow("linked_task_ids"))
                val ids = rawIds.split(",").mapNotNull { it.trim().toLongOrNull() }
                val rawMems = if (memCol >= 0) cursor.getString(memCol) ?: "" else ""
                val mems = rawMems.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                list.add(
                    ChatMessage(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        sender = Sender.fromString(cursor.getString(cursor.getColumnIndexOrThrow("sender"))),
                        text = cursor.getString(cursor.getColumnIndexOrThrow("text")),
                        createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
                        linkedTaskIds = ids,
                        savedMemories = mems
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun clearChatHistory() {
        writableDatabase.delete("messages", null, null)
        seedWelcome(writableDatabase)
    }

    private fun taskToContentValues(task: TaskItem): ContentValues {
        return ContentValues().apply {
            put("title", task.title)
            put("details", task.details)
            put("bucket", task.bucket.name)
            put("category", task.category)
            put("estimated_minutes", task.estimatedMinutes)
            if (task.remindAtMillis != null) {
                put("remind_at_millis", task.remindAtMillis)
            } else {
                putNull("remind_at_millis")
            }
            put("repeat_daily", if (task.repeatDaily) 1 else 0)
            put("deep_warmup_sent", if (task.deepWarmupSent) 1 else 0)
            put("deep_halfway_sent", if (task.deepHalfwaySent) 1 else 0)
            put("status", task.status.name)
            if (task.lastNudgedAtMillis != null) {
                put("last_nudged_at_millis", task.lastNudgedAtMillis)
            } else {
                putNull("last_nudged_at_millis")
            }
            put("created_at_millis", task.createdAtMillis)
            if (task.completedAtMillis != null) {
                put("completed_at_millis", task.completedAtMillis)
            } else {
                putNull("completed_at_millis")
            }
        }
    }

    private fun cursorToTask(cursor: Cursor): TaskItem {
        val remindIdx = cursor.getColumnIndexOrThrow("remind_at_millis")
        val repeatIdx = cursor.getColumnIndex("repeat_daily")
        val nudgedIdx = cursor.getColumnIndexOrThrow("last_nudged_at_millis")
        val completedIdx = cursor.getColumnIndexOrThrow("completed_at_millis")

        return TaskItem(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
            details = cursor.getString(cursor.getColumnIndexOrThrow("details")),
            bucket = TaskBucket.fromString(cursor.getString(cursor.getColumnIndexOrThrow("bucket"))),
            category = cursor.getString(cursor.getColumnIndexOrThrow("category")),
            estimatedMinutes = cursor.getInt(cursor.getColumnIndexOrThrow("estimated_minutes")),
            remindAtMillis = if (cursor.isNull(remindIdx)) null else cursor.getLong(remindIdx),
            repeatDaily = repeatIdx >= 0 && cursor.getInt(repeatIdx) == 1,
            deepWarmupSent = cursor.getInt(cursor.getColumnIndexOrThrow("deep_warmup_sent")) == 1,
            deepHalfwaySent = cursor.getInt(cursor.getColumnIndexOrThrow("deep_halfway_sent")) == 1,
            status = TaskStatus.fromString(cursor.getString(cursor.getColumnIndexOrThrow("status"))),
            lastNudgedAtMillis = if (cursor.isNull(nudgedIdx)) null else cursor.getLong(nudgedIdx),
            createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
            completedAtMillis = if (cursor.isNull(completedIdx)) null else cursor.getLong(completedIdx)
        )
    }

    companion object {
        private const val DB_NAME = "small_potato.db"
        private const val DB_VERSION = 3
    }
}
