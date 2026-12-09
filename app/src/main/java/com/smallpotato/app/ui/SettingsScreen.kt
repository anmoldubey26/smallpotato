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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.BotPersonality
import com.smallpotato.app.ui.theme.PotatoMotion
import com.smallpotato.app.ui.theme.rememberReducedMotion
import java.util.Calendar
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AppSettings,
    fetchedModels: List<String>,
    modelTestMessage: String?,
    isTestingKey: Boolean,
    hasNotifPermission: Boolean,
    canExactAlarm: Boolean,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    onTestAndFetchModels: (String) -> Unit,
    onTriggerTestCheckIn: () -> Unit,
    onTriggerTestResurface: () -> Unit,
    onRequestNotifPermission: () -> Unit,
    onOpenExactAlarmSettings: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onClearChat: () -> Unit
) {
    val context = LocalContext.current
    var botNameInput by remember(settings.botName) { mutableStateOf(settings.botName) }
    var apiKeyInput by remember(settings.geminiApiKey) { mutableStateOf(settings.geminiApiKey) }
    var modelInput by remember(settings.geminiModel) { mutableStateOf(settings.geminiModel) }
    var customInstrInput by remember(settings.customInstructions) { mutableStateOf(settings.customInstructions) }
    var showKey by remember { mutableStateOf(false) }
    var confirmClearChat by remember { mutableStateOf(false) }
    val reducedMotion = rememberReducedMotion()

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

        // 1. Gemini API Brain
        SettingsSectionCard("1. AI Brain (Free Gemini Key)") {
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = {
                    apiKeyInput = it
                    onUpdateSettings { s -> s.copy(geminiApiKey = it.trim()) }
                },
                label = { Text("Gemini API Key (from Google AI Studio)") },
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
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = modelInput,
                onValueChange = {
                    modelInput = it
                    onUpdateSettings { s -> s.copy(geminiModel = it.trim()) }
                },
                label = { Text("Gemini Model ID") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { onTestAndFetchModels(apiKeyInput) },
                enabled = !isTestingKey && apiKeyInput.isNotBlank()
            ) {
                Text(if (isTestingKey) "Probing free models..." else "Test Key & Auto-Pick Free Model")
            }
            modelTestMessage?.let { msg ->
                Spacer(Modifier.height(6.dp))
                Text(msg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            if (fetchedModels.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    fetchedModels.take(8).forEach { m ->
                        FilterChip(
                            selected = modelInput == m,
                            onClick = {
                                modelInput = m
                                onUpdateSettings { s -> s.copy(geminiModel = m) }
                            },
                            label = { Text(m, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
            }
            SettingsToggleRow(
                title = "Offline parser only",
                subtitle = "Skip calling Gemini even when online",
                checked = settings.offlineFallbackOnly,
                onCheckedChange = { v -> onUpdateSettings { it.copy(offlineFallbackOnly = v) } }
            )
        }

        // 2. Personality Switcher & Custom Instructions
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
                placeholder = { Text("e.g. Never put drawing in Deep Task, remind me playfully, speak Hinglish...") },
                minLines = 2,
                maxLines = 5,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // 3. Voice Typing
        SettingsSectionCard("3. Voice Typing") {
            SettingsToggleRow(
                title = "Auto-send after speaking",
                subtitle = "If off, spoken text goes into the text box so you can edit first",
                checked = settings.voiceAutoSend,
                onCheckedChange = { v -> onUpdateSettings { it.copy(voiceAutoSend = v) } }
            )
        }

        // 4. Daily Check-Ins & Quiet Hours
        SettingsSectionCard("4. Daily Check-Ins & Quiet Hours") {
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
            AnimatedVisibility(
                visible = settings.quietHoursEnabled,
                enter = expandVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut)) + fadeIn(),
                exit = shrinkVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)) + fadeOut()
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = {
                            showTimePicker(context, settings.quietStart) { picked ->
                                onUpdateSettings { it.copy(quietStart = picked) }
                            }
                        }
                    ) {
                        Text("Start: ${settings.quietStart}")
                    }
                    OutlinedButton(
                        onClick = {
                            showTimePicker(context, settings.quietEnd) { picked ->
                                onUpdateSettings { it.copy(quietEnd = picked) }
                            }
                        }
                    ) {
                        Text("End: ${settings.quietEnd}")
                    }
                }
            }
        }

        // 5. Deep Tasks, Sparks & Weekly Idea Check-In
        SettingsSectionCard("5. Deep Tasks, Timer & Weekly Resurface") {
            Text("Deep Task warm-up heads-up:", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 10, 15, 30).forEach { mins ->
                    FilterChip(
                        selected = settings.deepWarmupMinutes == mins,
                        onClick = { onUpdateSettings { it.copy(deepWarmupMinutes = mins) } },
                        label = { Text(if (mins == 0) "Off" else "${mins}m before") }
                    )
                }
            }

            SettingsToggleRow(
                title = "Halfway check-in on Deep Tasks",
                subtitle = "Gentle mid-session nudge so you don't drift off",
                checked = settings.deepHalfwayCheckInEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(deepHalfwayCheckInEnabled = v) } }
            )

            Text("Default micro-spark duration:", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15).forEach { mins ->
                    FilterChip(
                        selected = settings.defaultSparkMinutes == mins,
                        onClick = { onUpdateSettings { it.copy(defaultSparkMinutes = mins) } },
                        label = { Text("${mins}m") }
                    )
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

            SettingsToggleRow(
                title = "Weekly Forgotten Idea Check-In",
                subtitle = "Gently resurfaces old promises to try for 10m or drop guilt-free",
                checked = settings.weeklyResurfaceEnabled,
                onCheckedChange = { v -> onUpdateSettings { it.copy(weeklyResurfaceEnabled = v) } }
            )
            AnimatedVisibility(
                visible = settings.weeklyResurfaceEnabled,
                enter = expandVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_NORMAL, easing = PotatoMotion.EaseOut)) + fadeIn(),
                exit = shrinkVertically(tween(if (reducedMotion) 0 else PotatoMotion.DURATION_FAST)) + fadeOut()
            ) {
                val days = listOf(
                    Calendar.SUNDAY to "Sun",
                    Calendar.MONDAY to "Mon",
                    Calendar.WEDNESDAY to "Wed",
                    Calendar.FRIDAY to "Fri",
                    Calendar.SATURDAY to "Sat"
                )
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    days.forEach { (dayInt, label) ->
                        FilterChip(
                            selected = settings.weeklyResurfaceDayOfWeek == dayInt,
                            onClick = { onUpdateSettings { it.copy(weeklyResurfaceDayOfWeek = dayInt) } },
                            label = { Text(label) }
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showTimePicker(context, settings.weeklyResurfaceTime) { picked ->
                                onUpdateSettings { it.copy(weeklyResurfaceTime = picked) }
                            }
                        }
                    ) {
                        Text(settings.weeklyResurfaceTime)
                    }
                }
            }
        }

        // 6. Phone Reliability & Quick Tests
        SettingsSectionCard("6. Phone Reliability & Notification Tests") {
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
                    OutlinedButton(onClick = onRequestNotifPermission) {
                        Text("Allow Notifications")
                    }
                }
                if (!canExactAlarm) {
                    OutlinedButton(onClick = onOpenExactAlarmSettings) {
                        Text("Allow Exact Alarms")
                    }
                }
                OutlinedButton(onClick = onOpenBatterySettings) {
                    Text("Battery -> Unrestricted")
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(onClick = onTriggerTestCheckIn) {
                    Text("Test Spark Notification")
                }
                OutlinedButton(onClick = onTriggerTestResurface) {
                    Text("Test Idea Nudge")
                }
            }
        }

        TextButton(onClick = { confirmClearChat = true }) {
            Text("Clear Chat History", color = MaterialTheme.colorScheme.error)
        }

        Spacer(Modifier.height(24.dp))
    }

    if (confirmClearChat) {
        AlertDialog(
            onDismissRequest = { confirmClearChat = false },
            title = { Text("Clear chat messages?") },
            text = { Text("Your saved tasks and sparks stay safe—only chat messages will reset.") },
            confirmButton = {
                Button(
                    onClick = {
                        onClearChat()
                        confirmClearChat = false
                    }
                ) {
                    Text("Clear")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { confirmClearChat = false }) {
                    Text("Cancel")
                }
            }
        )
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
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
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
            Text(
                subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
        { _, h, m ->
            onPicked(String.format(Locale.US, "%02d:%02d", h, m))
        },
        initH,
        initM,
        true
    ).show()
}
