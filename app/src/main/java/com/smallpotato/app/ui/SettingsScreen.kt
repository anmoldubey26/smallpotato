package com.smallpotato.app.ui

import android.app.TimePickerDialog
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.smallpotato.app.model.AggressiveReminderLevel
import com.smallpotato.app.model.AiProvider
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BehaviorMetrics
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.model.ResurfaceSource
import com.smallpotato.app.model.TokenUsageStats
import com.smallpotato.app.model.UserPatternProfile
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion
import java.util.Calendar
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    patternProfile: UserPatternProfile,
    behaviorMetrics: BehaviorMetrics,
    tokenUsage: TokenUsageStats,
    fetchedModelsByProvider: Map<AiProvider, List<String>>,
    providerTestMessages: Map<AiProvider, String>,
    testingProvider: AiProvider?,
    isGeneratingBehaviorReport: Boolean,
    hasNotifPermission: Boolean,
    canExactAlarm: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestProvider: (AiProvider, String) -> Unit,
    onRefreshPatternsNow: () -> Unit,
    onGeneratePrivateBehaviorReport: () -> Unit,
    onCopiedMessage: (String) -> Unit,
    onReplayTutorial: () -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit,
    onTriggerTestCheckIn: () -> Unit,
    onTriggerTestResurface: () -> Unit,
    onRequestNotifPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onClearCurrentChat: () -> Unit
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val reducedMotion = rememberReducedMotion()
    var botNameInput by remember(settings.botName) { mutableStateOf(settings.botName) }
    var customInstrInput by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
    var selectedProviderTab by remember(settings.primaryProvider) { mutableStateOf(settings.primaryProvider) }
    var confirmClearChat by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "🥔 Small Potato Settings",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        // 1. Multi-Provider AI Brains & Auto-Switching
        SettingsSectionCard("1. AI Providers & Auto-Backup Switching") {
            Text("Primary AI provider:", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiProvider.entries.forEach { p ->
                    FilterChip(
                        selected = settings.primaryProvider == p,
                        onClick = {
                            selectedProviderTab = p
                            onUpdateSettings { it.copy(primaryProvider = p) }
                        },
                        label = { Text(p.displayName) }
                    )
                }
            }

            SettingsToggleRow(
                title = "Auto-switch models & providers",
                subtitle = "Automatically jumps to backup models/providers on quota (429) or errors",
                checked = settings.autoSwitchProviders,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoSwitchProviders = v) } }
            )

            SettingsToggleRow(
                title = "Eco Token Saver (for Gemini Free Tier)",
                subtitle = "Disables hidden Gemini thinking tokens, trims old chat history/irrelevant tasks (~75% fewer tokens), and runs quick commands locally",
                checked = settings.ecoTokenSaver,
                onCheckedChange = { v -> onUpdateSettings { it.copy(ecoTokenSaver = v) } }
            )

            AnimatedVisibility(visible = settings.ecoTokenSaver) {
                SettingsToggleRow(
                    title = "AI-written background reminders",
                    subtitle = "OFF = scheduled & aggressive pings use 0-token local templates (saves Gemini RPM & daily limits)",
                    checked = settings.aiBackgroundNudges,
                    onCheckedChange = { v -> onUpdateSettings { it.copy(aiBackgroundNudges = v) } }
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = "Today's Usage: ${tokenUsage.requestsToday} API calls • ${tokenUsage.totalTokensToday} tokens" +
                            if (tokenUsage.cachedTokensToday > 0L) " (${tokenUsage.cachedTokensToday} cached)" else "",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = "⚡ Saved ${tokenUsage.savedCallsToday} API calls locally today",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text("Configure keys (tap tab to edit any provider):", style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AiProvider.entries.forEach { p ->
                    val hasKey = when (p) {
                        AiProvider.GEMINI -> settings.geminiApiKey.isNotBlank()
                        AiProvider.GROQ -> settings.groqApiKey.isNotBlank()
                        AiProvider.OPENROUTER -> settings.openRouterApiKey.isNotBlank()
                        AiProvider.MISTRAL -> settings.mistralApiKey.isNotBlank()
                    }
                    FilterChip(
                        selected = selectedProviderTab == p,
                        onClick = { selectedProviderTab = p },
                        label = { Text(p.name + if (hasKey) " ✓" else "") }
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            ProviderKeyEditor(
                provider = selectedProviderTab,
                settings = settings,
                fetchedModels = fetchedModelsByProvider[selectedProviderTab].orEmpty(),
                statusMessage = providerTestMessages[selectedProviderTab],
                isTesting = testingProvider == selectedProviderTab,
                onKeyChange = { newKey ->
                    onUpdateSettings { s ->
                        when (selectedProviderTab) {
                            AiProvider.GEMINI -> s.copy(geminiApiKey = newKey.trim())
                            AiProvider.GROQ -> s.copy(groqApiKey = newKey.trim())
                            AiProvider.OPENROUTER -> s.copy(openRouterApiKey = newKey.trim())
                            AiProvider.MISTRAL -> s.copy(mistralApiKey = newKey.trim())
                        }
                    }
                },
                onModelChange = { newModel ->
                    onUpdateSettings { s ->
                        when (selectedProviderTab) {
                            AiProvider.GEMINI -> s.copy(geminiModel = newModel.trim())
                            AiProvider.GROQ -> s.copy(groqModel = newModel.trim())
                            AiProvider.OPENROUTER -> s.copy(openRouterModel = newModel.trim())
                            AiProvider.MISTRAL -> s.copy(mistralModel = newModel.trim())
                        }
                    }
                },
                onTest = { key -> onTestProvider(selectedProviderTab, key) }
            )

            SettingsToggleRow(
                title = "Offline mode only",
                subtitle = "Never call online AI providers",
                checked = settings.offlineFallbackOnly,
                onCheckedChange = { v -> onUpdateSettings { it.copy(offlineFallbackOnly = v) } }
            )
        }

        // 2. Friend Name, Personalities (including Goggins!) & Custom Instructions
        SettingsSectionCard("2. Friend Name, Personality & Custom Rules") {
            OutlinedTextField(
                value = botNameInput,
                onValueChange = {
                    botNameInput = it
                    onUpdateSettings { s -> s.copy(botName = it) }
                },
                label = { Text("Bot Name (shown in notifications & chat)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(10.dp))
            BotPersonality.entries.forEach { p ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onUpdateSettings { it.copy(personality = p) } }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = p.displayName,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (settings.personality == p) FontWeight.Bold else FontWeight.Normal,
                            color = if (settings.personality == p) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = p.tagline,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (settings.personality == p) {
                        Text("Active ✓", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = customInstrInput,
                onValueChange = {
                    customInstrInput = it
                    onUpdateSettings { s -> s.copy(customInstructions = it) }
                },
                label = { Text("Custom Instructions for Small Potato") },
                placeholder = { Text("e.g. Remind me to plan tomorrow before midnight...") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 3. Adaptive Pattern Learning & Private Brain #2
        SettingsSectionCard("3. Private Brain #2: Patterns & Habit Mirror") {
            Text(
                text = "Completed: ${patternProfile.totalCompleted} • Snoozed: ${patternProfile.totalSnoozed}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "🔒 Strictly behavioral & private — zero personal chat text or memories are included in Brain #2 exports.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.secondary
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = patternProfile.learnedSummary.ifBlank {
                    "Still learning your rhythm! As you complete tasks, park distractions, or snooze, Small Potato adapts silently."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onGeneratePrivateBehaviorReport,
                    enabled = !isGeneratingBehaviorReport
                ) {
                    Text(if (isGeneratingBehaviorReport) "Analyzing..." else "Generate Pattern Report")
                }
                if (behaviorMetrics.lastPrivateReport.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(behaviorMetrics.lastPrivateReport))
                            onCopiedMessage("Copied Private Pattern Report!")
                        }
                    ) {
                        Text("📋 Copy Report")
                    }
                }
                OutlinedButton(onClick = onRefreshPatternsNow) {
                    Text("Refresh Summary")
                }
            }

            if (behaviorMetrics.lastPrivateReport.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = behaviorMetrics.lastPrivateReport,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // 4. Brain Park, Voice, Streaming & Tutorial
        SettingsSectionCard("4. Brain Park, Voice & App Walkthrough") {
            SettingsToggleRow(
                title = "Auto-apply Brain Park sorting",
                subtitle = "ON = auto-sorts parked thoughts straight onto shelves. OFF = shows a 1-tap Review Card first",
                checked = settings.autoApplyBrainSort,
                onCheckedChange = { v -> onUpdateSettings { it.copy(autoApplyBrainSort = v) } }
            )
            SettingsToggleRow(
                title = "Feature Tutorial Walkthrough",
                subtitle = "Shows the game-style guide explaining new features on update (you can turn off anytime)",
                checked = settings.tutorialEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(tutorialEnabled = v) } }
            )
            OutlinedButton(onClick = onReplayTutorial) {
                Text("Replay Interactive Walkthrough")
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            SettingsToggleRow(
                title = "Whisper Voice Recording (via Groq)",
                subtitle = "Lets you pause & ramble freely without cutoffs (falls back to Android mic if no Groq key)",
                checked = settings.useWhisperVoice,
                onCheckedChange = { v -> onUpdateSettings { it.copy(useWhisperVoice = v) } }
            )
            SettingsToggleRow(
                title = "Auto-send after speaking",
                subtitle = "If off, voice text goes into the text box so you can edit first",
                checked = settings.voiceAutoSend,
                onCheckedChange = { v -> onUpdateSettings { it.copy(voiceAutoSend = v) } }
            )
            SettingsToggleRow(
                title = "Stream replies live",
                subtitle = "Words appear immediately as the AI thinks, like ChatGPT",
                checked = settings.streamReplies,
                onCheckedChange = { v -> onUpdateSettings { it.copy(streamReplies = v) } }
            )
        }

        // 5. Aggressive Reminders & Consequence Motivation
        SettingsSectionCard("5. Aggressive Reminders & Consequences") {
            Text("Aggressive follow-up checks:", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(4.dp))
            AggressiveReminderLevel.entries.forEach { lvl ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onUpdateSettings { it.copy(aggressiveLevel = lvl) } }
                        .padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            lvl.label,
                            fontWeight = if (settings.aggressiveLevel == lvl) FontWeight.Bold else FontWeight.Normal,
                            color = if (settings.aggressiveLevel == lvl) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(lvl.description, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (settings.aggressiveLevel == lvl) {
                        Text("✓", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    }
                }
            }

            AnimatedVisibility(visible = settings.aggressiveLevel != AggressiveReminderLevel.OFF) {
                Column {
                    Spacer(Modifier.height(6.dp))
                    Text("Follow-up check interval:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(10, 15, 30).forEach { mins ->
                            FilterChip(
                                selected = settings.aggressiveIntervalMinutes == mins,
                                onClick = { onUpdateSettings { it.copy(aggressiveIntervalMinutes = mins) } },
                                label = { Text("Every ${mins}m") }
                            )
                        }
                    }
                }
            }

            SettingsToggleRow(
                title = "Consequence-based motivation",
                subtitle = "Points out realistic consequences of skipping (e.g. tomorrow's brain fog) + a tiny 2m fix",
                checked = settings.consequenceMotivationEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(consequenceMotivationEnabled = v) } }
            )
        }

        // 6. Daily Check-Ins & Quiet Hours
        SettingsSectionCard("6. Daily Check-Ins & Quiet Hours") {
            SettingsToggleRow(
                title = "Daily 10-Min Spark Check-Ins",
                subtitle = "Suggests 2–3 untimed sparks at your chosen times",
                checked = settings.checkInsEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(checkInsEnabled = v) } }
            )
            AnimatedVisibility(
                visible = settings.checkInsEnabled,
                enter = expandVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut)) + fadeIn(),
                exit = shrinkVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)) + fadeOut()
            ) {
                Column {
                    Text("Check-in times (${settings.checkInTimes.size}/day):", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        settings.checkInTimes.forEachIndexed { idx, hhmm ->
                            FilterChip(
                                selected = true,
                                onClick = {
                                    val next = settings.checkInTimes.toMutableList().apply { removeAt(idx) }
                                    onUpdateSettings { it.copy(checkInTimes = next) }
                                },
                                label = { Text("$hhmm ✕") }
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val cal = Calendar.getInstance()
                                TimePickerDialog(
                                    context,
                                    { _, h, m ->
                                        val formatted = String.format(Locale.US, "%02d:%02d", h, m)
                                        if (!settings.checkInTimes.contains(formatted)) {
                                            val next = (settings.checkInTimes + formatted).sorted()
                                            onUpdateSettings { it.copy(checkInTimes = next) }
                                        }
                                    },
                                    cal.get(Calendar.HOUR_OF_DAY),
                                    cal.get(Calendar.MINUTE),
                                    true
                                ).show()
                            }
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Time")
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsToggleRow(
                title = "Quiet Hours",
                subtitle = "OFF = 24 hours active. Turn ON to silence random nudges at night.",
                checked = settings.quietHoursEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(quietHoursEnabled = v) } }
            )
            AnimatedVisibility(visible = settings.quietHoursEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            showTimePicker(context, settings.quietStart) { picked ->
                                onUpdateSettings { it.copy(quietStart = picked) }
                            }
                        }
                    ) { Text("Start: ${settings.quietStart}") }
                    OutlinedButton(
                        onClick = {
                            showTimePicker(context, settings.quietEnd) { picked ->
                                onUpdateSettings { it.copy(quietEnd = picked) }
                            }
                        }
                    ) { Text("End: ${settings.quietEnd}") }
                }
            }
        }

        // 7. Customizable Forgotten-Idea Check-In & Deep Defaults
        SettingsSectionCard("7. Forgotten-Idea Check-In (Multi-Day) & Deep Tasks") {
            SettingsToggleRow(
                title = "Forgotten Idea & Memory Check-Ins",
                subtitle = "Select 1 to 7 days a week to gently resurface untouched ideas & memories",
                checked = settings.weeklyResurfaceEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(weeklyResurfaceEnabled = v) } }
            )
            AnimatedVisibility(visible = settings.weeklyResurfaceEnabled) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val allDays = listOf(
                        Calendar.SUNDAY to "Sun",
                        Calendar.MONDAY to "Mon",
                        Calendar.TUESDAY to "Tue",
                        Calendar.WEDNESDAY to "Wed",
                        Calendar.THURSDAY to "Thu",
                        Calendar.FRIDAY to "Fri",
                        Calendar.SATURDAY to "Sat"
                    )
                    Text("Days (${settings.resurfaceDaysOfWeek.size}/7 selected):", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        allDays.forEach { (dayInt, label) ->
                            val selected = settings.resurfaceDaysOfWeek.contains(dayInt)
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    val next = settings.resurfaceDaysOfWeek.toMutableSet()
                                    if (selected && next.size > 1) next.remove(dayInt) else next.add(dayInt)
                                    onUpdateSettings { it.copy(resurfaceDaysOfWeek = next) }
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                showTimePicker(context, settings.weeklyResurfaceTime) { picked ->
                                    onUpdateSettings { it.copy(weeklyResurfaceTime = picked) }
                                }
                            }
                        ) { Text("Time: ${settings.weeklyResurfaceTime}") }

                        listOf(1, 2, 3).forEach { count ->
                            FilterChip(
                                selected = settings.resurfaceCount == count,
                                onClick = { onUpdateSettings { it.copy(resurfaceCount = count) } },
                                label = { Text("$count item${if (count > 1) "s" else ""}") }
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ResurfaceSource.entries.forEach { src ->
                            FilterChip(
                                selected = settings.resurfaceSource == src,
                                onClick = { onUpdateSettings { it.copy(resurfaceSource = src) } },
                                label = { Text(src.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 3, 7, 14).forEach { days ->
                            FilterChip(
                                selected = settings.resurfaceMinAgeDays == days,
                                onClick = { onUpdateSettings { it.copy(resurfaceMinAgeDays = days) } },
                                label = { Text("Untouched ${days}d+", style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            Text("Deep Task warm-up heads-up:", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 10, 15, 30).forEach { mins ->
                    FilterChip(
                        selected = settings.deepWarmupMinutes == mins,
                        onClick = { onUpdateSettings { it.copy(deepWarmupMinutes = mins) } },
                        label = { Text(if (mins == 0) "Off" else "${mins}m") }
                    )
                }
            }
            SettingsToggleRow(
                title = "Halfway check-in on Deep Tasks",
                subtitle = "Gentle mid-session nudge so you don't drift off",
                checked = settings.deepHalfwayCheckInEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(deepHalfwayCheckInEnabled = v) } }
            )
            Text("Default spark length:", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15).forEach { mins ->
                    FilterChip(
                        selected = settings.defaultSparkMinutes == mins,
                        onClick = { onUpdateSettings { it.copy(defaultSparkMinutes = mins) } },
                        label = { Text("${mins}m") }
                    )
                }
            }
        }

        // 8. Export / Import Backup
        SettingsSectionCard("8. Backup & Restore (Safe Updates)") {
            Text(
                text = "Save every chat thread, memory, task, alarm, and setting into one .json file so you never lose data.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                    Text("Export Backup")
                }
                OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) {
                    Text("Import Backup")
                }
            }
        }

        // 9. Phone Reliability & Tests
        SettingsSectionCard("9. Phone Reliability & Notification Tests") {
            Text(
                text = "Notifications: ${if (hasNotifPermission) "Allowed ✓" else "Blocked ✕"}   •   Exact Alarms: ${if (canExactAlarm) "Allowed ✓" else "Limited ⚠"}",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!hasNotifPermission) {
                    OutlinedButton(onClick = onRequestNotifPermission) { Text("Allow Notifications") }
                }
                if (!canExactAlarm) {
                    OutlinedButton(onClick = onOpenExactAlarmSettings) { Text("Allow Exact Alarms") }
                }
                OutlinedButton(onClick = onOpenBatterySettings) { Text("Battery -> Unrestricted") }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onTriggerTestCheckIn) { Text("Test Spark Notification") }
                OutlinedButton(onClick = onTriggerTestResurface) { Text("Test Idea Nudge") }
            }
        }

        TextButton(onClick = { confirmClearChat = true }) {
            Text("Clear Current Chat Thread", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmClearChat) {
        AlertDialog(
            onDismissRequest = { confirmClearChat = false },
            title = { Text("Clear messages in this chat?") },
            text = { Text("Your saved tasks, memories, and other chat threads stay safe.") },
            confirmButton = {
                Button(onClick = { onClearCurrentChat(); confirmClearChat = false }) { Text("Clear") }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmClearChat = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ProviderKeyEditor(
    provider: AiProvider,
    settings: AppSettings,
    fetchedModels: List<String>,
    statusMessage: String?,
    isTesting: Boolean,
    onKeyChange: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onTest: (String) -> Unit
) {
    val currentKey = when (provider) {
        AiProvider.GEMINI -> settings.geminiApiKey
        AiProvider.GROQ -> settings.groqApiKey
        AiProvider.OPENROUTER -> settings.openRouterApiKey
        AiProvider.MISTRAL -> settings.mistralApiKey
    }
    val currentModel = when (provider) {
        AiProvider.GEMINI -> settings.geminiModel
        AiProvider.GROQ -> settings.groqModel
        AiProvider.OPENROUTER -> settings.openRouterModel
        AiProvider.MISTRAL -> settings.mistralModel
    }
    var keyInput by remember(provider, currentKey) { mutableStateOf(currentKey) }
    var modelInput by remember(provider, currentModel) { mutableStateOf(currentModel) }
    var showKey by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = keyInput,
            onValueChange = {
                keyInput = it
                onKeyChange(it)
            },
            label = { Text("${provider.displayName} API Key") },
            singleLine = true,
            visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                        contentDescription = "Toggle key visibility"
                    )
                }
            },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = modelInput,
            onValueChange = {
                modelInput = it
                onModelChange(it)
            },
            label = { Text("${provider.displayName} Model ID") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Button(
            onClick = { onTest(keyInput) },
            enabled = !isTesting && keyInput.isNotBlank()
        ) {
            Text(if (isTesting) "Probing ${provider.displayName}..." else "Test ${provider.displayName} & Auto-Pick Model")
        }

        statusMessage?.let { msg ->
            Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }

        if (fetchedModels.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                fetchedModels.take(8).forEach { m ->
                    FilterChip(
                        selected = modelInput == m,
                        onClick = {
                            modelInput = m
                            onModelChange(m)
                        },
                        label = { Text(m, style = MaterialTheme.typography.labelSmall) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit
) {
    val reducedMotion = rememberReducedMotion()
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut))
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            content()
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

private fun showTimePicker(
    context: android.content.Context,
    currentHhMm: String,
    onPicked: (String) -> Unit
) {
    val parts = currentHhMm.split(":")
    val initH = parts.getOrNull(0)?.toIntOrNull() ?: 12
    val initM = parts.getOrNull(1)?.toIntOrNull() ?: 0
    TimePickerDialog(
        context,
        { _, h, m -> onPicked(String.format(Locale.US, "%02d:%02d", h, m)) },
        initH,
        initM,
        true
    ).show()
}
