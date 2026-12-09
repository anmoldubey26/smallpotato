package com.smallpotato.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.smallpotato.app.notifications.NotificationHelper
import com.smallpotato.app.notifications.ReminderScheduler
import com.smallpotato.app.ui.AppTab
import com.smallpotato.app.ui.MainViewModel
import com.smallpotato.app.ui.SmallPotatoRoot
import com.smallpotato.app.ui.theme.SmallPotatoTheme
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val openModeState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openModeState.value = intent?.getStringExtra(EXTRA_OPEN_MODE)

        setContent {
            SmallPotatoTheme {
                val viewModel: MainViewModel = viewModel()
                var selectedTab by remember { mutableStateOf(AppTab.CHAT) }
                var draftText by remember { mutableStateOf("") }
                var hasNotifPermission by remember {
                    mutableStateOf(NotificationHelper.hasNotificationPermission(this))
                }
                var canExactAlarm by remember {
                    mutableStateOf(ReminderScheduler.canScheduleExactAlarms(this))
                }

                val notifPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    hasNotifPermission = granted
                }

                val voiceLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        val matches = result.data
                            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        if (spoken.isNotEmpty()) {
                            if (viewModel.settings.value.voiceAutoSend) {
                                viewModel.sendChatMessage(spoken)
                            } else {
                                draftText = if (draftText.isBlank()) spoken else "$draftText $spoken"
                            }
                        }
                    }
                }

                fun launchVoiceTyping() {
                    val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(
                            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                        )
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Talk to Small Potato...")
                    }
                    try {
                        voiceLauncher.launch(speechIntent)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(
                            this@MainActivity,
                            "No speech recognizer found — try your keyboard mic!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

                // Refresh permissions & repository when returning from Settings / background
                val lifecycleOwner = LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = LifecycleEventObserver { _, event ->
                        if (event == Lifecycle.Event.ON_RESUME) {
                            hasNotifPermission = NotificationHelper.hasNotificationPermission(this@MainActivity)
                            canExactAlarm = ReminderScheduler.canScheduleExactAlarms(this@MainActivity)
                            viewModel.refreshFromSystem()
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }

                // Prompt once on first launch if notifications aren't granted yet (Android 13+)
                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !NotificationHelper.hasNotificationPermission(this@MainActivity)
                    ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                // Handle widget / notification deep links
                val openMode = openModeState.value
                LaunchedEffect(openMode) {
                    when (openMode) {
                        "TASKS" -> selectedTab = AppTab.TASKS
                        "TIMER" -> selectedTab = AppTab.TIMER
                        "SETTINGS" -> selectedTab = AppTab.SETTINGS
                        "DUMP", "CHAT" -> selectedTab = AppTab.CHAT
                        "VOICE" -> {
                            selectedTab = AppTab.CHAT
                            launchVoiceTyping()
                        }
                    }
                    if (openMode != null) {
                        openModeState.value = null
                    }
                }

                SmallPotatoRoot(
                    viewModel = viewModel,
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                    draftText = draftText,
                    onDraftChange = { draftText = it },
                    hasNotifPermission = hasNotifPermission,
                    canExactAlarm = canExactAlarm,
                    onRequestNotifPermission = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                    onOpenExactAlarmSettings = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            val alarmIntent = Intent(
                                Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                Uri.parse("package:$packageName")
                            )
                            try {
                                startActivity(alarmIntent)
                            } catch (_: Exception) {
                                openAppDetailsSettings()
                            }
                        }
                    },
                    onOpenBatterySettings = { openAppDetailsSettings() },
                    onStartVoiceTyping = { launchVoiceTyping() }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openModeState.value = intent.getStringExtra(EXTRA_OPEN_MODE)
    }

    private fun openAppDetailsSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        startActivity(intent)
    }

    companion object {
        const val EXTRA_OPEN_MODE = "open_mode"
    }
}
