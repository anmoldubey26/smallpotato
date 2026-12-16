package com.smallpotato.app

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.smallpotato.app.data.PrefsStore
import com.smallpotato.app.notifications.NotificationHelper
import com.smallpotato.app.notifications.ReminderScheduler
import com.smallpotato.app.ui.AppTab
import com.smallpotato.app.ui.MainViewModel
import com.smallpotato.app.ui.SmallPotatoRoot
import com.smallpotato.app.ui.theme.SmallPotatoTheme
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {

    private val openModeState = mutableStateOf<String?>(null)
    private var mediaRecorder: MediaRecorder? = null
    private var currentAudioFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        openModeState.value = intent?.getStringExtra(EXTRA_OPEN_MODE)

        setContent {
            SmallPotatoTheme {
                val viewModel: MainViewModel = viewModel()
                var selectedTab by remember { mutableStateOf(AppTab.CHAT) }
                var draftText by remember { mutableStateOf("") }
                var isRecordingAudio by remember { mutableStateOf(false) }
                var openParkBubbleSignal by remember { mutableStateOf(false) }
                var pendingVoiceCallback by remember { mutableStateOf<((String) -> Unit)?>(null) }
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

                val nativeSpeechLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { result ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        val matches = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                        val spoken = matches?.firstOrNull()?.trim().orEmpty()
                        val customCb = pendingVoiceCallback
                        pendingVoiceCallback = null
                        if (spoken.isNotEmpty()) {
                            if (customCb != null) {
                                customCb(spoken)
                            } else if (viewModel.settings.value.voiceAutoSend) {
                                viewModel.sendChatMessage(spoken)
                            } else {
                                draftText = if (draftText.isBlank()) spoken else "$draftText $spoken"
                            }
                        }
                    } else {
                        pendingVoiceCallback = null
                    }
                }

                fun launchNativeVoiceTyping() {
                    val speechIntent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Talk to Small Potato...")
                    }
                    try {
                        nativeSpeechLauncher.launch(speechIntent)
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(
                            this@MainActivity,
                            "No speech recognizer found — try your keyboard mic!",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }

                fun startWhisperRecording() {
                    try {
                        val dir = File(cacheDir, "voice").apply { mkdirs() }
                        val outFile = File(dir, "voice_${System.currentTimeMillis()}.m4a")
                        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            MediaRecorder(this@MainActivity)
                        } else {
                            @Suppress("DEPRECATION")
                            MediaRecorder()
                        }
                        rec.apply {
                            setAudioSource(MediaRecorder.AudioSource.MIC)
                            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                            setAudioEncodingBitRate(64_000)
                            setAudioSamplingRate(16_000)
                            setOutputFile(outFile.absolutePath)
                            prepare()
                            start()
                        }
                        mediaRecorder = rec
                        currentAudioFile = outFile
                        isRecordingAudio = true
                    } catch (_: Exception) {
                        mediaRecorder?.release()
                        mediaRecorder = null
                        currentAudioFile?.delete()
                        currentAudioFile = null
                        isRecordingAudio = false
                        launchNativeVoiceTyping()
                    }
                }

                fun stopWhisperRecordingAndSend() {
                    isRecordingAudio = false
                    val rec = mediaRecorder
                    val file = currentAudioFile
                    mediaRecorder = null
                    currentAudioFile = null
                    try {
                        rec?.stop()
                    } catch (_: Exception) {
                    } finally {
                        try {
                            rec?.release()
                        } catch (_: Exception) {
                        }
                    }
                    if (file != null && file.exists() && file.length() > 500L) {
                        viewModel.transcribeAudioFileAndHandle(file) { text ->
                            draftText = if (draftText.isBlank()) text else "$draftText $text"
                        }
                    } else {
                        file?.delete()
                    }
                }

                val audioPermissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestPermission()
                ) { granted ->
                    if (granted) startWhisperRecording() else launchNativeVoiceTyping()
                }

                fun handleVoiceTap() {
                    if (isRecordingAudio) {
                        stopWhisperRecordingAndSend()
                        return
                    }
                    val s = viewModel.settings.value
                    val canUseWhisper = s.useWhisperVoice && s.groqApiKey.isNotBlank() && !s.offlineFallbackOnly
                    if (!canUseWhisper) {
                        launchNativeVoiceTyping()
                        return
                    }
                    val hasMic = ContextCompat.checkSelfPermission(
                        this@MainActivity,
                        Manifest.permission.RECORD_AUDIO
                    ) == PackageManager.PERMISSION_GRANTED
                    if (hasMic) {
                        startWhisperRecording()
                    } else {
                        audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }

                val galleryPhotoLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.PickVisualMedia()
                ) { uri ->
                    if (uri != null) {
                        viewModel.scanNotebookPhoto(uri, draftText.trim())
                        draftText = ""
                    }
                }

                val cameraPhotoLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult()
                ) { activityResult ->
                    val prefsStore = PrefsStore(this@MainActivity)
                    val savedPath = prefsStore.getPendingCameraPath()
                    prefsStore.savePendingCameraPath(null)
                    val file = savedPath?.let { File(it) }

                    when {
                        file != null && file.exists() && file.length() > 0L -> {
                            viewModel.scanNotebookPhoto(Uri.fromFile(file), draftText.trim())
                            draftText = ""
                        }
                        activityResult.resultCode == Activity.RESULT_OK && activityResult.data?.data != null -> {
                            file?.delete()
                            viewModel.scanNotebookPhoto(activityResult.data!!.data!!, draftText.trim())
                            draftText = ""
                        }
                        activityResult.resultCode == Activity.RESULT_OK -> {
                            @Suppress("DEPRECATION")
                            val thumb = activityResult.data?.extras?.get("data") as? Bitmap
                            if (thumb != null) {
                                val targetFile = file ?: File(
                                    File(filesDir, "captured").apply { mkdirs() },
                                    "note_${System.currentTimeMillis()}.jpg"
                                )
                                FileOutputStream(targetFile).use { fos ->
                                    thumb.compress(Bitmap.CompressFormat.JPEG, 92, fos)
                                }
                                viewModel.scanNotebookPhoto(Uri.fromFile(targetFile), draftText.trim())
                                draftText = ""
                            } else {
                                file?.delete()
                                Toast.makeText(
                                    this@MainActivity,
                                    "Camera didn't save the image — try Gallery instead!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                        else -> {
                            file?.delete()
                        }
                    }
                }

                val exportBackupLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.CreateDocument("application/json")
                ) { uri ->
                    if (uri != null) viewModel.exportBackup(uri)
                }

                val importBackupLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.OpenDocument()
                ) { uri ->
                    if (uri != null) viewModel.importBackup(uri)
                }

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

                LaunchedEffect(Unit) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        !NotificationHelper.hasNotificationPermission(this@MainActivity)
                    ) {
                        notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }

                val openMode = openModeState.value
                LaunchedEffect(openMode) {
                    when (openMode) {
                        "TASKS" -> selectedTab = AppTab.TASKS
                        "PARK" -> {
                            selectedTab = AppTab.TASKS
                            openParkBubbleSignal = true
                        }
                        "TIMER" -> selectedTab = AppTab.TIMER
                        "SETTINGS" -> selectedTab = AppTab.SETTINGS
                        "DUMP", "CHAT" -> selectedTab = AppTab.CHAT
                        "VOICE" -> {
                            selectedTab = AppTab.CHAT
                            pendingVoiceCallback = null
                            handleVoiceTap()
                        }
                    }
                    if (openMode != null) openModeState.value = null
                }

                SmallPotatoRoot(
                    viewModel = viewModel,
                    selectedTab = selectedTab,
                    onSelectTab = { selectedTab = it },
                    draftText = draftText,
                    onDraftChange = { draftText = it },
                    isRecordingAudio = isRecordingAudio,
                    openParkBubbleSignal = openParkBubbleSignal,
                    onConsumeParkBubbleSignal = { openParkBubbleSignal = false },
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
                    onVoiceTap = {
                        pendingVoiceCallback = null
                        handleVoiceTap()
                    },
                    onVoiceCapture = { callback ->
                        pendingVoiceCallback = callback
                        launchNativeVoiceTyping()
                    },
                    onPickGalleryPhoto = {
                        galleryPhotoLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onTakeCameraPhoto = {
                        try {
                            val dir = File(filesDir, "captured").apply { mkdirs() }
                            val file = File(dir, "note_${System.currentTimeMillis()}.jpg")
                            val contentUri = FileProvider.getUriForFile(
                                this@MainActivity,
                                "$packageName.fileprovider",
                                file
                            )
                            val captureIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                                putExtra(MediaStore.EXTRA_OUTPUT, contentUri)
                                clipData = ClipData.newRawUri("photo", contentUri)
                                addFlags(
                                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                                )
                            }
                            @Suppress("DEPRECATION")
                            val camApps = packageManager.queryIntentActivities(captureIntent, 0)
                            if (camApps.isEmpty() && captureIntent.resolveActivity(packageManager) == null) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "No camera app found — try Gallery instead!",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                camApps.forEach { resInfo ->
                                    try {
                                        grantUriPermission(
                                            resInfo.activityInfo.packageName,
                                            contentUri,
                                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                                        )
                                    } catch (_: Exception) {
                                    }
                                }
                                PrefsStore(this@MainActivity).savePendingCameraPath(file.absolutePath)
                                cameraPhotoLauncher.launch(captureIntent)
                            }
                        } catch (_: Exception) {
                            PrefsStore(this@MainActivity).savePendingCameraPath(null)
                            Toast.makeText(
                                this@MainActivity,
                                "Camera unavailable — try Gallery instead!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onExportBackup = {
                        val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                        exportBackupLauncher.launch("small-potato-backup-$stamp.json")
                    },
                    onImportBackup = {
                        importBackupLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                    }
                )
            }
        }
    }

    override fun onDestroy() {
        try {
            mediaRecorder?.release()
        } catch (_: Exception) {
        }
        mediaRecorder = null
        super.onDestroy()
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
