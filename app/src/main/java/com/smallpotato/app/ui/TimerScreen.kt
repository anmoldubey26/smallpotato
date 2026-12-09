package com.smallpotato.app.ui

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.smallpotato.app.model.AppSettings
import com.smallpotato.app.model.ActiveTimerState
import com.smallpotato.app.model.TaskBucket
import com.smallpotato.app.model.TaskItem
import com.smallpotato.app.model.TaskStatus
import com.smallpotato.app.notifications.TimerForegroundService

@Composable
fun TimerScreen(
    tasks: List<TaskItem>,
    settings: AppSettings,
    timerState: ActiveTimerState,
    remainingMillis: Long,
    completedPrompt: TimerCompletedPrompt?,
    onStartTimer: (TaskItem?, String, Int) -> Unit,
    onStopTimer: () -> Unit,
    onAddMinutes: (Int) -> Unit,
    onMarkDone: (Long) -> Unit,
    onDismissComplete: () -> Unit
) {
    val sparks = remember(tasks) {
        tasks.filter { it.status == TaskStatus.ACTIVE && it.bucket != TaskBucket.DEEP_TASK }
    }
    var selectedTask by remember { mutableStateOf<TaskItem?>(null) }
    var chosenMinutes by remember(settings.defaultSparkMinutes) {
        mutableStateOf(settings.defaultSparkMinutes)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = "🥔 The Only-10-Minutes Contract",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "You only owe ${chosenMinutes} minutes. Once it chimes, you are officially allowed to stop guilt-free.",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(Modifier.height(24.dp))

        Card(
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val activeTitle = if (timerState.isRunning) {
                    timerState.title
                } else {
                    selectedTask?.title ?: "Tiny Step Sprint"
                }
                Text(
                    text = activeTitle,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(12.dp))

                val displayMillis = if (timerState.isRunning) {
                    remainingMillis
                } else {
                    chosenMinutes * 60_000L
                }
                Text(
                    text = TimerForegroundService.formatMmSs(displayMillis),
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                if (timerState.isRunning && timerState.totalDurationMillis > 0L) {
                    Spacer(Modifier.height(14.dp))
                    val progress = (1f - (remainingMillis.toFloat() / timerState.totalDurationMillis.toFloat()))
                        .coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                    )
                }

                Spacer(Modifier.height(20.dp))

                if (timerState.isRunning) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = { onAddMinutes(5) }) {
                            Text("+5 mins")
                        }
                        Button(onClick = onStopTimer) {
                            Icon(Icons.Rounded.Stop, contentDescription = null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop Early")
                        }
                    }
                } else {
                    Button(
                        onClick = {
                            onStartTimer(
                                selectedTask,
                                selectedTask?.title ?: "Tiny Step Sprint",
                                chosenMinutes
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Start $chosenMinutes-Minute Contract", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        if (!timerState.isRunning) {
            Spacer(Modifier.height(20.dp))
            Text("Duration", style = MaterialTheme.typography.labelMedium)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15, 25).forEach { m ->
                    FilterChip(
                        selected = chosenMinutes == m,
                        onClick = { chosenMinutes = m },
                        label = { Text("${m}m") }
                    )
                }
            }

            if (sparks.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("Attach a Spark (optional)", style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = selectedTask == null,
                        onClick = { selectedTask = null },
                        label = { Text("Free Sprint") }
                    )
                    sparks.forEach { sp ->
                        FilterChip(
                            selected = selectedTask?.id == sp.id,
                            onClick = {
                                selectedTask = sp
                                chosenMinutes = sp.estimatedMinutes.coerceIn(1, 60)
                            },
                            label = { Text(sp.title) }
                        )
                    }
                }
            }
        }
    }

    completedPrompt?.let { done ->
        AlertDialog(
            onDismissRequest = onDismissComplete,
            title = { Text("🎉 ${done.minutes} mins done!") },
            text = {
                Text(
                    "Nice work on \"${done.title}\"! You fulfilled your 10-minute contract—stop completely guilt-free, or keep rolling if you're in flow."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (done.taskId != null && done.taskId > 0L) {
                            onMarkDone(done.taskId)
                        } else {
                            onDismissComplete()
                        }
                    }
                ) {
                    Text(if (done.taskId != null && done.taskId > 0L) "Done & Celebrate!" else "Awesome!")
                }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            onStartTimer(null, done.title, done.minutes)
                        }
                    ) {
                        Text("+${done.minutes}m More")
                    }
                    TextButton(onClick = onDismissComplete) {
                        Text("Stop Here")
                    }
                }
            }
        )
    }
}
