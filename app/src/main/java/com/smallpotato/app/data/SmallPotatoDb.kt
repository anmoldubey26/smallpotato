package com.smallpotato.app.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.smallpotato.app.model.ChatMessage
import com.smallpotato.app.model.ChatMode
import com.smallpotato.app.model.ChatThread
import com.smallpotato.app.model.EnergyMode
import com.smallpotato.app.model.LifeShelf
import com.smallpotato.app.model.LoudAlarmItem
import com.smallpotato.app.model.MemoryItem
import com.smallpotato.app.model.ParkedThought
import com.smallpotato.app.model.Sender
import com.smallpotato.app.model.SprintRule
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
                shelf_id INTEGER,
                category TEXT NOT NULL DEFAULT 'General',
                estimated_minutes INTEGER NOT NULL DEFAULT 10,
                remind_at_millis INTEGER,
                wake_up_at_millis INTEGER,
                repeat_daily INTEGER NOT NULL DEFAULT 0,
                is_critical INTEGER NOT NULL DEFAULT 0,
                is_daily_highlight INTEGER NOT NULL DEFAULT 0,
                skip_reason_tag TEXT NOT NULL DEFAULT '',
                sprint_id INTEGER,
                snooze_count INTEGER NOT NULL DEFAULT 0,
                deep_warmup_sent INTEGER NOT NULL DEFAULT 0,
                deep_halfway_sent INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT 'ACTIVE',
                last_nudged_at_millis INTEGER,
                created_at_millis INTEGER NOT NULL,
                completed_at_millis INTEGER,
                source_thread_id INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE life_shelves (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                emoji TEXT NOT NULL DEFAULT '📌',
                ai_rule TEXT NOT NULL DEFAULT '',
                is_quiet INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                is_daily_routine_shelf INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE parked_thoughts (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                raw_text TEXT NOT NULL,
                created_at_millis INTEGER NOT NULL,
                is_sorted INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE sprint_rules (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                group_name TEXT NOT NULL,
                task_title TEXT NOT NULL,
                shelf_id INTEGER NOT NULL DEFAULT 1,
                bucket TEXT NOT NULL DEFAULT 'DEEP_TASK',
                category TEXT NOT NULL DEFAULT 'Study',
                estimated_minutes INTEGER NOT NULL DEFAULT 60,
                start_day_millis INTEGER NOT NULL,
                expires_at_millis INTEGER,
                is_active INTEGER NOT NULL DEFAULT 1,
                completed_count INTEGER NOT NULL DEFAULT 0,
                missed_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE chat_threads (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                mode TEXT NOT NULL DEFAULT 'COMPANION',
                created_at_millis INTEGER NOT NULL,
                updated_at_millis INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                thread_id INTEGER NOT NULL DEFAULT 1,
                sender TEXT NOT NULL,
                text TEXT NOT NULL,
                created_at_millis INTEGER NOT NULL,
                linked_task_ids TEXT NOT NULL DEFAULT '',
                saved_memories TEXT NOT NULL DEFAULT '',
                image_note TEXT NOT NULL DEFAULT ''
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
                last_referenced_at_millis INTEGER,
                valid_for_day_key TEXT,
                linked_task_id INTEGER,
                is_archived INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE loud_alarms (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                label TEXT NOT NULL,
                trigger_at_millis INTEGER NOT NULL,
                repeat_daily INTEGER NOT NULL DEFAULT 0,
                enabled INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        seedStarterShelves(db)
        seedDefaultThreadAndWelcome(db)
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
            tryExec(db, "ALTER TABLE messages ADD COLUMN saved_memories TEXT NOT NULL DEFAULT ''")
        }
        if (oldVersion < 3) {
            tryExec(db, "ALTER TABLE tasks ADD COLUMN repeat_daily INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 4) {
            tryExec(db, "ALTER TABLE tasks ADD COLUMN is_critical INTEGER NOT NULL DEFAULT 0")
            tryExec(db, "ALTER TABLE tasks ADD COLUMN snooze_count INTEGER NOT NULL DEFAULT 0")
            tryExec(db, "ALTER TABLE messages ADD COLUMN thread_id INTEGER NOT NULL DEFAULT 1")
            tryExec(db, "ALTER TABLE messages ADD COLUMN image_note TEXT NOT NULL DEFAULT ''")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS chat_threads (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT NOT NULL,
                    mode TEXT NOT NULL DEFAULT 'COMPANION',
                    created_at_millis INTEGER NOT NULL,
                    updated_at_millis INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS loud_alarms (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    label TEXT NOT NULL,
                    trigger_at_millis INTEGER NOT NULL,
                    repeat_daily INTEGER NOT NULL DEFAULT 0,
                    enabled INTEGER NOT NULL DEFAULT 1
                )
                """.trimIndent()
            )
            val now = System.currentTimeMillis()
            db.rawQuery("SELECT COUNT(*) FROM chat_threads", null).use { c ->
                if (c.moveToFirst() && c.getInt(0) == 0) {
                    val tv = ContentValues().apply {
                        put("id", 1L)
                        put("title", "Main Chat")
                        put("mode", ChatMode.COMPANION.name)
                        put("created_at_millis", now)
                        put("updated_at_millis", now)
                    }
                    db.insert("chat_threads", null, tv)
                }
            }
        }
        if (oldVersion < 5) {
            tryExec(db, "ALTER TABLE tasks ADD COLUMN shelf_id INTEGER")
            tryExec(db, "ALTER TABLE tasks ADD COLUMN wake_up_at_millis INTEGER")
            tryExec(db, "ALTER TABLE tasks ADD COLUMN is_daily_highlight INTEGER NOT NULL DEFAULT 0")
            tryExec(db, "ALTER TABLE tasks ADD COLUMN skip_reason_tag TEXT NOT NULL DEFAULT ''")
            tryExec(db, "ALTER TABLE tasks ADD COLUMN sprint_id INTEGER")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS life_shelves (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    emoji TEXT NOT NULL DEFAULT '📌',
                    ai_rule TEXT NOT NULL DEFAULT '',
                    is_quiet INTEGER NOT NULL DEFAULT 0,
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    is_daily_routine_shelf INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS parked_thoughts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    raw_text TEXT NOT NULL,
                    created_at_millis INTEGER NOT NULL,
                    is_sorted INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS sprint_rules (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    group_name TEXT NOT NULL,
                    task_title TEXT NOT NULL,
                    shelf_id INTEGER NOT NULL DEFAULT 1,
                    bucket TEXT NOT NULL DEFAULT 'DEEP_TASK',
                    category TEXT NOT NULL DEFAULT 'Study',
                    estimated_minutes INTEGER NOT NULL DEFAULT 60,
                    start_day_millis INTEGER NOT NULL,
                    expires_at_millis INTEGER,
                    is_active INTEGER NOT NULL DEFAULT 1,
                    completed_count INTEGER NOT NULL DEFAULT 0,
                    missed_count INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            seedStarterShelves(db)
            tryExec(db, "UPDATE tasks SET shelf_id = 2 WHERE shelf_id IS NULL AND repeat_daily = 1")
            tryExec(db, "UPDATE tasks SET shelf_id = 4 WHERE shelf_id IS NULL AND bucket = 'IDEA_VAULT'")
            tryExec(db, "UPDATE tasks SET shelf_id = 1 WHERE shelf_id IS NULL")
        }
        if (oldVersion < 6) {
            tryExec(db, "ALTER TABLE tasks ADD COLUMN source_thread_id INTEGER")
        }
        if (oldVersion < 7) {
            tryExec(db, "ALTER TABLE memories ADD COLUMN valid_for_day_key TEXT")
            tryExec(db, "ALTER TABLE memories ADD COLUMN linked_task_id INTEGER")
            tryExec(db, "ALTER TABLE memories ADD COLUMN is_archived INTEGER NOT NULL DEFAULT 0")
        }
    }

    private fun seedStarterShelves(db: SQLiteDatabase) {
        db.rawQuery("SELECT COUNT(*) FROM life_shelves", null).use { c ->
            if (c.moveToFirst() && c.getInt(0) > 0) return
        }
        val starters = listOf(
            LifeShelf(1L, "Today & Urgent", "🔥", "Immediate today tasks, study blocks, timed reminders, must-do priorities", isQuiet = false, sortOrder = 0, isDailyRoutineShelf = false),
            LifeShelf(2L, "Daily Routines", "🔁", "Repeating habits, morning/night routine, hygiene, daily practice", isQuiet = false, sortOrder = 1, isDailyRoutineShelf = true),
            LifeShelf(3L, "Next 15-30 Days", "📅", "Plans for later this week, next 15 days, or end of month", isQuiet = true, sortOrder = 2, isDailyRoutineShelf = false),
            LifeShelf(4L, "Random Ideas", "💡", "Curiosity thoughts, drawing ideas, creative what-ifs, someday experiments", isQuiet = true, sortOrder = 3, isDailyRoutineShelf = false),
            LifeShelf(5L, "Buy & Wishlist", "🛒", "Things to buy later, stationery, art gear, tools, gifts", isQuiet = true, sortOrder = 4, isDailyRoutineShelf = false)
        )
        starters.forEach { s ->
            db.insert("life_shelves", null, ContentValues().apply {
                put("id", s.id)
                put("name", s.name)
                put("emoji", s.emoji)
                put("ai_rule", s.aiRule)
                put("is_quiet", if (s.isQuiet) 1 else 0)
                put("sort_order", s.sortOrder)
                put("is_daily_routine_shelf", if (s.isDailyRoutineShelf) 1 else 0)
            })
        }
    }

    private fun tryExec(db: SQLiteDatabase, sql: String) {
        try {
            db.execSQL(sql)
        } catch (_: Exception) {
        }
    }

    private fun seedDefaultThreadAndWelcome(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val tv = ContentValues().apply {
            put("id", 1L)
            put("title", "Main Chat")
            put("mode", ChatMode.COMPANION.name)
            put("created_at_millis", now)
            put("updated_at_millis", now)
        }
        db.insert("chat_threads", null, tv)
        seedWelcomeInThread(db, 1L, ChatMode.COMPANION)
    }

    private fun seedWelcomeInThread(db: SQLiteDatabase, threadId: Long, mode: ChatMode) {
        val greeting = when (mode) {
            ChatMode.FREE_CHAT -> "Pure Free Chat open 💬 Ask anything, brainstorm, or explore ideas—I won't turn anything into tasks unless you explicitly ask."
            ChatMode.PLANNING -> "Planning mode ready 📋 Voice-dump your rough day/night routine or snap a photo of your notebook list, and I'll organize it with you."
            ChatMode.MENTAL_CHECK -> "Safe space 🌿 Tell me how your head is feeling right now. Zero rush, zero judgment."
            ChatMode.GOGGINS_LOCKDOWN -> "Lockdown mode ON 🔥 No soft excuses here. Tell me what you've been putting off and let's get after it."
            ChatMode.COMPANION ->
                "Hey! I'm Small Potato 🥔\n\n" +
                    "Talk to me like ChatGPT or a close friend—vent, brainstorm, send a voice ramble 🎤, or snap a photo of your notebook list 📷.\n\n" +
                    "You can also tell me things like \"ring an alarm in 10 mins\", \"switch to Goggins mode\", or add free Groq/OpenRouter/Gemini keys in Settings so you never run out of quota!"
        }
        val values = ContentValues().apply {
            put("thread_id", threadId)
            put("sender", Sender.BOT.name)
            put("text", greeting)
            put("created_at_millis", System.currentTimeMillis())
            put("linked_task_ids", "")
            put("saved_memories", "")
            put("image_note", "")
        }
        db.insert("messages", null, values)
    }

    // ---- Chat Threads ----

    @Synchronized
    fun getAllThreads(): List<ChatThread> {
        val list = mutableListOf<ChatThread>()
        readableDatabase.rawQuery(
            "SELECT * FROM chat_threads ORDER BY updated_at_millis DESC, id ASC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) {
                list.add(
                    ChatThread(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                        mode = ChatMode.fromString(cursor.getString(cursor.getColumnIndexOrThrow("mode"))),
                        createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
                        updatedAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at_millis"))
                    )
                )
            }
        }
        if (list.isEmpty()) {
            val now = System.currentTimeMillis()
            val id = createThread("Main Chat", ChatMode.COMPANION)
            return listOf(ChatThread(id, "Main Chat", ChatMode.COMPANION, now, now))
        }
        return list
    }

    @Synchronized
    fun getThreadById(threadId: Long): ChatThread? {
        readableDatabase.rawQuery(
            "SELECT * FROM chat_threads WHERE id = ? LIMIT 1",
            arrayOf(threadId.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) {
                return ChatThread(
                    id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                    title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
                    mode = ChatMode.fromString(cursor.getString(cursor.getColumnIndexOrThrow("mode"))),
                    createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
                    updatedAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("updated_at_millis"))
                )
            }
        }
        return null
    }

    @Synchronized
    fun createThread(title: String, mode: ChatMode): Long {
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("title", title.ifBlank { mode.displayName })
            put("mode", mode.name)
            put("created_at_millis", now)
            put("updated_at_millis", now)
        }
        val id = writableDatabase.insert("chat_threads", null, cv)
        seedWelcomeInThread(writableDatabase, id, mode)
        return id
    }

    @Synchronized
    fun updateThread(threadId: Long, title: String? = null, mode: ChatMode? = null, touch: Boolean = true) {
        val cv = ContentValues()
        if (title != null) cv.put("title", title.take(50))
        if (mode != null) cv.put("mode", mode.name)
        if (touch) cv.put("updated_at_millis", System.currentTimeMillis())
        if (cv.size() > 0) {
            writableDatabase.update("chat_threads", cv, "id = ?", arrayOf(threadId.toString()))
        }
    }

    @Synchronized
    fun deleteThread(threadId: Long) {
        writableDatabase.delete("messages", "thread_id = ?", arrayOf(threadId.toString()))
        writableDatabase.delete("chat_threads", "id = ?", arrayOf(threadId.toString()))
    }

    // ---- Life Shelves, Brain Park & Sprints ----

    @Synchronized
    fun getAllShelves(): List<LifeShelf> {
        val list = mutableListOf<LifeShelf>()
        readableDatabase.rawQuery("SELECT * FROM life_shelves ORDER BY sort_order ASC, id ASC", null).use { c ->
            while (c.moveToNext()) list.add(cursorToShelf(c))
        }
        if (list.isEmpty()) {
            seedStarterShelves(writableDatabase)
            readableDatabase.rawQuery("SELECT * FROM life_shelves ORDER BY sort_order ASC, id ASC", null).use { c ->
                while (c.moveToNext()) list.add(cursorToShelf(c))
            }
        }
        return list
    }

    @Synchronized
    fun insertShelf(shelf: LifeShelf): Long {
        val existing = getAllShelves()
        val dup = existing.firstOrNull { it.name.equals(shelf.name.trim(), ignoreCase = true) }
        if (dup != null) return dup.id
        val maxSort = existing.maxOfOrNull { it.sortOrder } ?: -1
        val cv = ContentValues().apply {
            put("name", shelf.name.trim().take(36))
            put("emoji", shelf.emoji.ifBlank { "📌" })
            put("ai_rule", shelf.aiRule.trim().take(160))
            put("is_quiet", if (shelf.isQuiet) 1 else 0)
            put("sort_order", if (shelf.sortOrder > 0) shelf.sortOrder else maxSort + 1)
            put("is_daily_routine_shelf", if (shelf.isDailyRoutineShelf) 1 else 0)
        }
        return writableDatabase.insert("life_shelves", null, cv)
    }

    @Synchronized
    fun updateShelf(shelf: LifeShelf) {
        val cv = ContentValues().apply {
            put("name", shelf.name.trim().take(36))
            put("emoji", shelf.emoji.ifBlank { "📌" })
            put("ai_rule", shelf.aiRule.trim().take(160))
            put("is_quiet", if (shelf.isQuiet) 1 else 0)
            put("sort_order", shelf.sortOrder)
            put("is_daily_routine_shelf", if (shelf.isDailyRoutineShelf) 1 else 0)
        }
        writableDatabase.update("life_shelves", cv, "id = ?", arrayOf(shelf.id.toString()))
    }

    @Synchronized
    fun deleteShelfSafely(shelfId: Long) {
        val remaining = getAllShelves().filter { it.id != shelfId }
        val fallbackId = remaining.firstOrNull()?.id
        val db = writableDatabase
        val cv = ContentValues()
        if (fallbackId != null) cv.put("shelf_id", fallbackId) else cv.putNull("shelf_id")
        db.update("tasks", cv, "shelf_id = ?", arrayOf(shelfId.toString()))
        val scv = ContentValues()
        if (fallbackId != null) scv.put("shelf_id", fallbackId)
        if (scv.size() > 0) db.update("sprint_rules", scv, "shelf_id = ?", arrayOf(shelfId.toString()))
        db.delete("life_shelves", "id = ?", arrayOf(shelfId.toString()))
    }

    private fun cursorToShelf(c: Cursor) = LifeShelf(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        name = c.getString(c.getColumnIndexOrThrow("name")),
        emoji = c.getString(c.getColumnIndexOrThrow("emoji")),
        aiRule = c.getString(c.getColumnIndexOrThrow("ai_rule")),
        isQuiet = c.getInt(c.getColumnIndexOrThrow("is_quiet")) == 1,
        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
        isDailyRoutineShelf = c.getInt(c.getColumnIndexOrThrow("is_daily_routine_shelf")) == 1
    )

    @Synchronized
    fun insertParkedThought(rawText: String): Long {
        val cv = ContentValues().apply {
            put("raw_text", rawText.trim())
            put("created_at_millis", System.currentTimeMillis())
            put("is_sorted", 0)
        }
        return writableDatabase.insert("parked_thoughts", null, cv)
    }

    @Synchronized
    fun getUnsortedParkedThoughts(): List<ParkedThought> {
        val list = mutableListOf<ParkedThought>()
        readableDatabase.rawQuery(
            "SELECT * FROM parked_thoughts WHERE is_sorted = 0 ORDER BY created_at_millis ASC",
            null
        ).use { c ->
            while (c.moveToNext()) list.add(cursorToThought(c))
        }
        return list
    }

    @Synchronized
    fun getAllParkedThoughtsForBackup(): List<ParkedThought> {
        val list = mutableListOf<ParkedThought>()
        readableDatabase.rawQuery("SELECT * FROM parked_thoughts ORDER BY id ASC", null).use { c ->
            while (c.moveToNext()) list.add(cursorToThought(c))
        }
        return list
    }

    @Synchronized
    fun markThoughtsSorted(ids: List<Long>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val cv = ContentValues().apply { put("is_sorted", 1) }
        ids.forEach { id ->
            db.update("parked_thoughts", cv, "id = ?", arrayOf(id.toString()))
        }
    }

    @Synchronized
    fun deleteParkedThought(id: Long) {
        writableDatabase.delete("parked_thoughts", "id = ?", arrayOf(id.toString()))
    }

    private fun cursorToThought(c: Cursor) = ParkedThought(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        rawText = c.getString(c.getColumnIndexOrThrow("raw_text")),
        createdAtMillis = c.getLong(c.getColumnIndexOrThrow("created_at_millis")),
        isSorted = c.getInt(c.getColumnIndexOrThrow("is_sorted")) == 1
    )

    @Synchronized
    fun insertSprintRule(rule: SprintRule): Long {
        val cv = ContentValues().apply {
            put("group_name", rule.groupName.trim())
            put("task_title", rule.taskTitle.trim())
            put("shelf_id", rule.shelfId)
            put("bucket", rule.bucket.name)
            put("category", rule.category.ifBlank { "General" })
            put("estimated_minutes", rule.estimatedMinutes.coerceIn(1, 480))
            put("start_day_millis", rule.startDayMillis)
            if (rule.expiresAtMillis != null) put("expires_at_millis", rule.expiresAtMillis)
            else putNull("expires_at_millis")
            put("is_active", if (rule.isActive) 1 else 0)
            put("completed_count", rule.completedCount)
            put("missed_count", rule.missedCount)
        }
        return writableDatabase.insert("sprint_rules", null, cv)
    }

    @Synchronized
    fun getAllSprints(): List<SprintRule> {
        val list = mutableListOf<SprintRule>()
        readableDatabase.rawQuery("SELECT * FROM sprint_rules ORDER BY is_active DESC, id DESC", null).use { c ->
            while (c.moveToNext()) list.add(cursorToSprint(c))
        }
        return list
    }

    @Synchronized
    fun updateSprintStats(sprintId: Long, completedDelta: Int = 0, missedDelta: Int = 0, isActive: Boolean? = null) {
        val existing = getAllSprints().firstOrNull { it.id == sprintId } ?: return
        val cv = ContentValues().apply {
            put("completed_count", (existing.completedCount + completedDelta).coerceAtLeast(0))
            put("missed_count", (existing.missedCount + missedDelta).coerceAtLeast(0))
            if (isActive != null) put("is_active", if (isActive) 1 else 0)
        }
        writableDatabase.update("sprint_rules", cv, "id = ?", arrayOf(sprintId.toString()))
    }

    @Synchronized
    fun deleteSprintRule(id: Long) {
        writableDatabase.delete("sprint_rules", "id = ?", arrayOf(id.toString()))
    }

    private fun cursorToSprint(c: Cursor): SprintRule {
        val expIdx = c.getColumnIndexOrThrow("expires_at_millis")
        return SprintRule(
            id = c.getLong(c.getColumnIndexOrThrow("id")),
            groupName = c.getString(c.getColumnIndexOrThrow("group_name")),
            taskTitle = c.getString(c.getColumnIndexOrThrow("task_title")),
            shelfId = c.getLong(c.getColumnIndexOrThrow("shelf_id")),
            bucket = TaskBucket.fromString(c.getString(c.getColumnIndexOrThrow("bucket"))),
            category = c.getString(c.getColumnIndexOrThrow("category")),
            estimatedMinutes = c.getInt(c.getColumnIndexOrThrow("estimated_minutes")),
            startDayMillis = c.getLong(c.getColumnIndexOrThrow("start_day_millis")),
            expiresAtMillis = if (c.isNull(expIdx)) null else c.getLong(expIdx),
            isActive = c.getInt(c.getColumnIndexOrThrow("is_active")) == 1,
            completedCount = c.getInt(c.getColumnIndexOrThrow("completed_count")),
            missedCount = c.getInt(c.getColumnIndexOrThrow("missed_count"))
        )
    }

    // ---- Tasks ----

    @Synchronized
    fun insertTask(task: TaskItem): Long {
        return writableDatabase.insert("tasks", null, taskToContentValues(task))
    }

    @Synchronized
    fun updateTask(task: TaskItem) {
        writableDatabase.update("tasks", taskToContentValues(task), "id = ?", arrayOf(task.id.toString()))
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
            "SELECT * FROM tasks ORDER BY CASE WHEN status = 'ACTIVE' THEN 0 ELSE 1 END, is_critical DESC, COALESCE(remind_at_millis, 9999999999999) ASC, created_at_millis DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(cursorToTask(cursor))
        }
        return list
    }

    @Synchronized
    fun getActiveTasks(): List<TaskItem> {
        val list = mutableListOf<TaskItem>()
        readableDatabase.rawQuery(
            "SELECT * FROM tasks WHERE status = 'ACTIVE' ORDER BY is_critical DESC, COALESCE(remind_at_millis, 9999999999999) ASC, created_at_millis DESC",
            null
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(cursorToTask(cursor))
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
    fun getResurfaceCandidates(minAgeDays: Int = 2, limit: Int = 2): List<TaskItem> {
        val now = System.currentTimeMillis()
        val cutoff = now - minAgeDays.coerceAtLeast(0).toLong() * 24L * 3600_000L
        val active = getActiveTasks()

        val vault = active.filter { it.bucket == TaskBucket.IDEA_VAULT && (it.lastNudgedAtMillis ?: it.createdAtMillis) <= cutoff }
            .sortedBy { it.lastNudgedAtMillis ?: it.createdAtMillis }
        if (vault.isNotEmpty()) return vault.take(limit)

        return active.filter { it.createdAtMillis <= cutoff && it.remindAtMillis == null }
            .sortedBy { it.lastNudgedAtMillis ?: it.createdAtMillis }
            .take(limit)
    }

    // ---- Loud Alarms ----

    @Synchronized
    fun insertAlarm(alarm: LoudAlarmItem): Long {
        val cv = ContentValues().apply {
            put("label", alarm.label)
            put("trigger_at_millis", alarm.triggerAtMillis)
            put("repeat_daily", if (alarm.repeatDaily) 1 else 0)
            put("enabled", if (alarm.enabled) 1 else 0)
        }
        return writableDatabase.insert("loud_alarms", null, cv)
    }

    @Synchronized
    fun updateAlarm(alarm: LoudAlarmItem) {
        val cv = ContentValues().apply {
            put("label", alarm.label)
            put("trigger_at_millis", alarm.triggerAtMillis)
            put("repeat_daily", if (alarm.repeatDaily) 1 else 0)
            put("enabled", if (alarm.enabled) 1 else 0)
        }
        writableDatabase.update("loud_alarms", cv, "id = ?", arrayOf(alarm.id.toString()))
    }

    @Synchronized
    fun deleteAlarm(id: Long) {
        writableDatabase.delete("loud_alarms", "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun getAlarmById(id: Long): LoudAlarmItem? {
        readableDatabase.rawQuery("SELECT * FROM loud_alarms WHERE id = ? LIMIT 1", arrayOf(id.toString())).use { c ->
            return if (c.moveToFirst()) cursorToAlarm(c) else null
        }
    }

    @Synchronized
    fun getAllAlarms(): List<LoudAlarmItem> {
        val list = mutableListOf<LoudAlarmItem>()
        readableDatabase.rawQuery("SELECT * FROM loud_alarms ORDER BY enabled DESC, trigger_at_millis ASC", null).use { c ->
            while (c.moveToNext()) list.add(cursorToAlarm(c))
        }
        return list
    }

    private fun cursorToAlarm(c: Cursor) = LoudAlarmItem(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        label = c.getString(c.getColumnIndexOrThrow("label")),
        triggerAtMillis = c.getLong(c.getColumnIndexOrThrow("trigger_at_millis")),
        repeatDaily = c.getInt(c.getColumnIndexOrThrow("repeat_daily")) == 1,
        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1
    )

    // ---- Memories ----

    @Synchronized
    fun insertMemory(memory: MemoryItem): Long {
        val existing = getAllMemories()
        val dup = existing.firstOrNull {
            !it.isArchived && it.content.equals(memory.content.trim(), ignoreCase = true)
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
            if (!memory.validForDayKey.isNullOrBlank()) {
                put("valid_for_day_key", memory.validForDayKey)
            } else {
                putNull("valid_for_day_key")
            }
            if (memory.linkedTaskId != null) {
                put("linked_task_id", memory.linkedTaskId)
            } else {
                putNull("linked_task_id")
            }
            put("is_archived", if (memory.isArchived) 1 else 0)
        }
        return writableDatabase.insert("memories", null, cv)
    }

    @Synchronized
    fun deleteMemory(id: Long) {
        writableDatabase.delete("memories", "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun archiveMemory(id: Long) {
        val cv = ContentValues().apply { put("is_archived", 1) }
        writableDatabase.update("memories", cv, "id = ?", arrayOf(id.toString()))
    }

    @Synchronized
    fun archiveMemoriesByTaskId(taskId: Long) {
        val cv = ContentValues().apply { put("is_archived", 1) }
        writableDatabase.update("memories", cv, "linked_task_id = ?", arrayOf(taskId.toString()))
    }

    @Synchronized
    fun archiveMemoriesMatchingTopic(topic: String): Int {
        val clean = topic.trim()
        if (clean.length < 3) return 0
        val terms = clean.lowercase().split(Regex("\\s+")).filter { it.length >= 3 }
        if (terms.isEmpty()) return 0
        val all = getAllMemories().filter { !it.isArchived }
        var count = 0
        for (m in all) {
            val contentLow = m.content.lowercase()
            if (contentLow.contains(clean.lowercase()) || terms.all { contentLow.contains(it) }) {
                archiveMemory(m.id)
                count++
            }
        }
        return count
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
        readableDatabase.rawQuery("SELECT * FROM memories ORDER BY created_at_millis DESC", null).use { cursor ->
            val refIdx = cursor.getColumnIndexOrThrow("last_referenced_at_millis")
            val dayIdx = cursor.getColumnIndex("valid_for_day_key")
            val taskIdx = cursor.getColumnIndex("linked_task_id")
            val archIdx = cursor.getColumnIndex("is_archived")
            while (cursor.moveToNext()) {
                list.add(
                    MemoryItem(
                        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                        content = cursor.getString(cursor.getColumnIndexOrThrow("content")),
                        tag = cursor.getString(cursor.getColumnIndexOrThrow("tag")),
                        createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
                        lastReferencedAtMillis = if (cursor.isNull(refIdx)) null else cursor.getLong(refIdx),
                        validForDayKey = if (dayIdx >= 0 && !cursor.isNull(dayIdx)) cursor.getString(dayIdx) else null,
                        linkedTaskId = if (taskIdx >= 0 && !cursor.isNull(taskIdx)) cursor.getLong(taskIdx) else null,
                        isArchived = archIdx >= 0 && cursor.getInt(archIdx) == 1
                    )
                )
            }
        }
        return list
    }

    @Synchronized
    fun pickMemoriesToResurface(minAgeDays: Int = 3, limit: Int = 2): List<MemoryItem> {
        val now = System.currentTimeMillis()
        val cutoff = now - minAgeDays.coerceAtLeast(0).toLong() * 24L * 3600_000L
        val cooldownCutoff = now - 24L * 3600_000L
        val todayKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(now))
        val all = getAllMemories().filter { m ->
            if (m.isArchived) return@filter false
            if (m.validForDayKey != null && m.validForDayKey != todayKey) return@filter false
            val low = m.content.lowercase()
            !low.contains("clean backup") && !low.contains("organized all current tasks") &&
                !low.contains("which model") && m.content.length >= 20
        }
        val eligible = all.filter { m ->
            val ageOk = m.createdAtMillis <= cutoff
            val cooldownOk = m.lastReferencedAtMillis == null || m.lastReferencedAtMillis <= cooldownCutoff
            ageOk && cooldownOk
        }
        return eligible.sortedBy { it.lastReferencedAtMillis ?: it.createdAtMillis }.take(limit)
    }

    // ---- Messages (Paginated per Thread) ----

    @Synchronized
    fun insertMessage(message: ChatMessage): Long {
        val cv = ContentValues().apply {
            put("thread_id", message.threadId)
            put("sender", message.sender.name)
            put("text", message.text)
            put("created_at_millis", message.createdAtMillis)
            put("linked_task_ids", message.linkedTaskIds.joinToString(","))
            put("saved_memories", message.savedMemories.joinToString("\n"))
            put("image_note", message.imageNote)
        }
        val id = writableDatabase.insert("messages", null, cv)
        updateThread(message.threadId, touch = true)
        return id
    }

    @Synchronized
    fun getRecentMessages(threadId: Long, limit: Int = 60): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT * FROM messages WHERE thread_id = ? ORDER BY id DESC LIMIT ?",
            arrayOf(threadId.toString(), limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(cursorToMessage(cursor))
        }
        return list.reversed()
    }

    @Synchronized
    fun getOlderMessages(threadId: Long, beforeId: Long, limit: Int = 60): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT * FROM messages WHERE thread_id = ? AND id < ? ORDER BY id DESC LIMIT ?",
            arrayOf(threadId.toString(), beforeId.toString(), limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(cursorToMessage(cursor))
        }
        return list.reversed()
    }

    @Synchronized
    fun getEarliestUserMessages(threadId: Long, limit: Int = 4): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery(
            "SELECT * FROM messages WHERE thread_id = ? AND sender = 'USER' ORDER BY id ASC LIMIT ?",
            arrayOf(threadId.toString(), limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) list.add(cursorToMessage(cursor))
        }
        return list
    }

    @Synchronized
    fun getThreadLinkedTaskIds(threadId: Long): Set<Long> {
        val ids = LinkedHashSet<Long>()
        readableDatabase.rawQuery(
            "SELECT linked_task_ids FROM messages WHERE thread_id = ? AND linked_task_ids != ''",
            arrayOf(threadId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val raw = cursor.getString(0) ?: ""
                raw.split(",").mapNotNull { it.trim().toLongOrNull() }.forEach { ids.add(it) }
            }
        }
        return ids
    }

    @Synchronized
    fun getMessageCount(threadId: Long): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM messages WHERE thread_id = ?",
            arrayOf(threadId.toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    @Synchronized
    fun getAllMessagesForBackup(): List<ChatMessage> {
        val list = mutableListOf<ChatMessage>()
        readableDatabase.rawQuery("SELECT * FROM messages ORDER BY id ASC", null).use { cursor ->
            while (cursor.moveToNext()) list.add(cursorToMessage(cursor))
        }
        return list
    }

    @Synchronized
    fun clearThreadHistory(threadId: Long, mode: ChatMode) {
        writableDatabase.delete("messages", "thread_id = ?", arrayOf(threadId.toString()))
        seedWelcomeInThread(writableDatabase, threadId, mode)
    }

    @Synchronized
    fun clearDailyHighlights() {
        val cv = ContentValues().apply { put("is_daily_highlight", 0) }
        writableDatabase.update("tasks", cv, "is_daily_highlight = 1", null)
    }

    @Synchronized
    fun replaceAllDataFromBackup(
        threads: List<ChatThread>,
        messages: List<ChatMessage>,
        tasks: List<TaskItem>,
        memories: List<MemoryItem>,
        alarms: List<LoudAlarmItem>,
        shelves: List<LifeShelf> = emptyList(),
        parkedThoughts: List<ParkedThought> = emptyList(),
        sprints: List<SprintRule> = emptyList()
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("messages", null, null)
            db.delete("chat_threads", null, null)
            db.delete("tasks", null, null)
            db.delete("memories", null, null)
            db.delete("loud_alarms", null, null)
            db.delete("life_shelves", null, null)
            db.delete("parked_thoughts", null, null)
            db.delete("sprint_rules", null, null)

            if (shelves.isEmpty()) {
                seedStarterShelves(db)
            } else {
                shelves.forEach { s ->
                    db.insert("life_shelves", null, ContentValues().apply {
                        put("id", s.id)
                        put("name", s.name)
                        put("emoji", s.emoji)
                        put("ai_rule", s.aiRule)
                        put("is_quiet", if (s.isQuiet) 1 else 0)
                        put("sort_order", s.sortOrder)
                        put("is_daily_routine_shelf", if (s.isDailyRoutineShelf) 1 else 0)
                    })
                }
            }

            parkedThoughts.forEach { p ->
                db.insert("parked_thoughts", null, ContentValues().apply {
                    put("id", p.id)
                    put("raw_text", p.rawText)
                    put("created_at_millis", p.createdAtMillis)
                    put("is_sorted", if (p.isSorted) 1 else 0)
                })
            }

            sprints.forEach { r ->
                db.insert("sprint_rules", null, ContentValues().apply {
                    put("id", r.id)
                    put("group_name", r.groupName)
                    put("task_title", r.taskTitle)
                    put("shelf_id", r.shelfId)
                    put("bucket", r.bucket.name)
                    put("category", r.category)
                    put("estimated_minutes", r.estimatedMinutes)
                    put("start_day_millis", r.startDayMillis)
                    if (r.expiresAtMillis != null) put("expires_at_millis", r.expiresAtMillis) else putNull("expires_at_millis")
                    put("is_active", if (r.isActive) 1 else 0)
                    put("completed_count", r.completedCount)
                    put("missed_count", r.missedCount)
                })
            }

            if (threads.isEmpty()) {
                val now = System.currentTimeMillis()
                db.insert("chat_threads", null, ContentValues().apply {
                    put("id", 1L)
                    put("title", "Main Chat")
                    put("mode", ChatMode.COMPANION.name)
                    put("created_at_millis", now)
                    put("updated_at_millis", now)
                })
            } else {
                threads.forEach { t ->
                    db.insert("chat_threads", null, ContentValues().apply {
                        put("id", t.id)
                        put("title", t.title)
                        put("mode", t.mode.name)
                        put("created_at_millis", t.createdAtMillis)
                        put("updated_at_millis", t.updatedAtMillis)
                    })
                }
            }

            tasks.forEach { t ->
                val cv = taskToContentValues(t).apply { put("id", t.id) }
                db.insert("tasks", null, cv)
            }

            memories.forEach { m ->
                db.insert("memories", null, ContentValues().apply {
                    put("id", m.id)
                    put("content", m.content)
                    put("tag", m.tag)
                    put("created_at_millis", m.createdAtMillis)
                    if (m.lastReferencedAtMillis != null) put("last_referenced_at_millis", m.lastReferencedAtMillis)
                    else putNull("last_referenced_at_millis")
                    if (!m.validForDayKey.isNullOrBlank()) put("valid_for_day_key", m.validForDayKey)
                    else putNull("valid_for_day_key")
                    if (m.linkedTaskId != null) put("linked_task_id", m.linkedTaskId)
                    else putNull("linked_task_id")
                    put("is_archived", if (m.isArchived) 1 else 0)
                })
            }

            alarms.forEach { a ->
                db.insert("loud_alarms", null, ContentValues().apply {
                    put("id", a.id)
                    put("label", a.label)
                    put("trigger_at_millis", a.triggerAtMillis)
                    put("repeat_daily", if (a.repeatDaily) 1 else 0)
                    put("enabled", if (a.enabled) 1 else 0)
                })
            }

            messages.forEach { m ->
                db.insert("messages", null, ContentValues().apply {
                    put("id", m.id)
                    put("thread_id", m.threadId)
                    put("sender", m.sender.name)
                    put("text", m.text)
                    put("created_at_millis", m.createdAtMillis)
                    put("linked_task_ids", m.linkedTaskIds.joinToString(","))
                    put("saved_memories", m.savedMemories.joinToString("\n"))
                    put("image_note", m.imageNote)
                })
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun cursorToMessage(cursor: Cursor): ChatMessage {
        val threadCol = cursor.getColumnIndex("thread_id")
        val memCol = cursor.getColumnIndex("saved_memories")
        val imgCol = cursor.getColumnIndex("image_note")
        val rawIds = cursor.getString(cursor.getColumnIndexOrThrow("linked_task_ids"))
        val ids = rawIds.split(",").mapNotNull { it.trim().toLongOrNull() }
        val rawMems = if (memCol >= 0) cursor.getString(memCol) ?: "" else ""
        val mems = rawMems.split("\n").map { it.trim() }.filter { it.isNotEmpty() }

        return ChatMessage(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            threadId = if (threadCol >= 0) cursor.getLong(threadCol) else 1L,
            sender = Sender.fromString(cursor.getString(cursor.getColumnIndexOrThrow("sender"))),
            text = cursor.getString(cursor.getColumnIndexOrThrow("text")),
            createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
            linkedTaskIds = ids,
            savedMemories = mems,
            imageNote = if (imgCol >= 0) cursor.getString(imgCol) ?: "" else ""
        )
    }

    private fun taskToContentValues(task: TaskItem): ContentValues {
        return ContentValues().apply {
            put("title", task.title)
            put("details", task.details)
            put("bucket", task.bucket.name)
            if (task.shelfId != null) put("shelf_id", task.shelfId) else putNull("shelf_id")
            put("category", task.category)
            put("estimated_minutes", task.estimatedMinutes)
            if (task.remindAtMillis != null) put("remind_at_millis", task.remindAtMillis)
            else putNull("remind_at_millis")
            if (task.wakeUpAtMillis != null) put("wake_up_at_millis", task.wakeUpAtMillis)
            else putNull("wake_up_at_millis")
            put("repeat_daily", if (task.repeatDaily) 1 else 0)
            put("is_critical", if (task.isCritical) 1 else 0)
            put("is_daily_highlight", if (task.isDailyHighlight) 1 else 0)
            put("skip_reason_tag", task.skipReasonTag)
            if (task.sprintId != null) put("sprint_id", task.sprintId) else putNull("sprint_id")
            put("snooze_count", task.snoozeCount)
            put("deep_warmup_sent", if (task.deepWarmupSent) 1 else 0)
            put("deep_halfway_sent", if (task.deepHalfwaySent) 1 else 0)
            put("status", task.status.name)
            if (task.lastNudgedAtMillis != null) put("last_nudged_at_millis", task.lastNudgedAtMillis)
            else putNull("last_nudged_at_millis")
            put("created_at_millis", task.createdAtMillis)
            if (task.completedAtMillis != null) put("completed_at_millis", task.completedAtMillis)
            else putNull("completed_at_millis")
            if (task.sourceThreadId != null) put("source_thread_id", task.sourceThreadId)
            else putNull("source_thread_id")
        }
    }

    private fun cursorToTask(cursor: Cursor): TaskItem {
        val remindIdx = cursor.getColumnIndexOrThrow("remind_at_millis")
        val shelfIdx = cursor.getColumnIndex("shelf_id")
        val wakeIdx = cursor.getColumnIndex("wake_up_at_millis")
        val repeatIdx = cursor.getColumnIndex("repeat_daily")
        val criticalIdx = cursor.getColumnIndex("is_critical")
        val highlightIdx = cursor.getColumnIndex("is_daily_highlight")
        val skipIdx = cursor.getColumnIndex("skip_reason_tag")
        val sprintIdx = cursor.getColumnIndex("sprint_id")
        val snoozeIdx = cursor.getColumnIndex("snooze_count")
        val nudgedIdx = cursor.getColumnIndexOrThrow("last_nudged_at_millis")
        val completedIdx = cursor.getColumnIndexOrThrow("completed_at_millis")
        val sourceThreadIdx = cursor.getColumnIndex("source_thread_id")

        return TaskItem(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            title = cursor.getString(cursor.getColumnIndexOrThrow("title")),
            details = cursor.getString(cursor.getColumnIndexOrThrow("details")),
            bucket = TaskBucket.fromString(cursor.getString(cursor.getColumnIndexOrThrow("bucket"))),
            shelfId = if (shelfIdx >= 0 && !cursor.isNull(shelfIdx)) cursor.getLong(shelfIdx) else null,
            category = cursor.getString(cursor.getColumnIndexOrThrow("category")),
            estimatedMinutes = cursor.getInt(cursor.getColumnIndexOrThrow("estimated_minutes")),
            remindAtMillis = if (cursor.isNull(remindIdx)) null else cursor.getLong(remindIdx),
            wakeUpAtMillis = if (wakeIdx >= 0 && !cursor.isNull(wakeIdx)) cursor.getLong(wakeIdx) else null,
            repeatDaily = repeatIdx >= 0 && cursor.getInt(repeatIdx) == 1,
            isCritical = criticalIdx >= 0 && cursor.getInt(criticalIdx) == 1,
            isDailyHighlight = highlightIdx >= 0 && cursor.getInt(highlightIdx) == 1,
            skipReasonTag = if (skipIdx >= 0) cursor.getString(skipIdx) ?: "" else "",
            sprintId = if (sprintIdx >= 0 && !cursor.isNull(sprintIdx)) cursor.getLong(sprintIdx) else null,
            snoozeCount = if (snoozeIdx >= 0) cursor.getInt(snoozeIdx) else 0,
            deepWarmupSent = cursor.getInt(cursor.getColumnIndexOrThrow("deep_warmup_sent")) == 1,
            deepHalfwaySent = cursor.getInt(cursor.getColumnIndexOrThrow("deep_halfway_sent")) == 1,
            status = TaskStatus.fromString(cursor.getString(cursor.getColumnIndexOrThrow("status"))),
            lastNudgedAtMillis = if (cursor.isNull(nudgedIdx)) null else cursor.getLong(nudgedIdx),
            createdAtMillis = cursor.getLong(cursor.getColumnIndexOrThrow("created_at_millis")),
            completedAtMillis = if (cursor.isNull(completedIdx)) null else cursor.getLong(completedIdx),
            sourceThreadId = if (sourceThreadIdx >= 0 && !cursor.isNull(sourceThreadIdx)) cursor.getLong(sourceThreadIdx) else null
        )
    }

    companion object {
        private const val DB_NAME = "small_potato.db"
        private const val DB_VERSION = 7
    }
}
