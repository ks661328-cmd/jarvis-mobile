package com.jarvis.mobile

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.jarvis.mobile.core.JarvisController
import com.jarvis.mobile.core.JarvisEventBus
import com.jarvis.mobile.model.ActionCategory
import com.jarvis.mobile.model.AssistantPhase
import com.jarvis.mobile.model.ExecutionLogEntry
import com.jarvis.mobile.model.JarvisNote
import com.jarvis.mobile.model.JarvisRoutine
import com.jarvis.mobile.model.LogStatus
import com.jarvis.mobile.model.PendingConfirmation
import com.jarvis.mobile.model.PolicyDecision
import com.jarvis.mobile.model.RiskLevel
import com.jarvis.mobile.service.JarvisAccessibilityService
import com.jarvis.mobile.service.JarvisOverlayService
import com.jarvis.mobile.service.WakeWordService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val JarvisBg = Color(0xFF070D18)
private val JarvisSurface = Color(0xFF0F1A2C)
private val JarvisCard = Color(0xFF132238)
private val JarvisCyan = Color(0xFF22D3EE)
private val JarvisBlue = Color(0xFF38BDF8)
private val JarvisAmber = Color(0xFFF59E0B)
private val JarvisRed = Color(0xFFF43F5E)
private val JarvisGreen = Color(0xFF10B981)
private val JarvisMuted = Color(0xFF94A3B8)

class MainActivity : FragmentActivity() {

    private lateinit var controller: JarvisController
    private var pendingWakeStart = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true
        if (micGranted) {
            if (pendingWakeStart) {
                pendingWakeStart = false
                startWakeWordService()
            } else {
                controller.startListening()
            }
        } else {
            pendingWakeStart = false
            Toast.makeText(this, "Mic permission is required for voice commands.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        controller = JarvisController(this)

        handleIncomingIntent(intent)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = JarvisCyan,
                    background = JarvisBg,
                    surface = JarvisSurface,
                    onBackground = Color.White,
                    onSurface = Color.White,
                    error = JarvisRed
                )
            ) {
                JarvisApp(
                    controller = controller,
                    onMicClick = ::handleMicToggle,
                    onToggleWakeWord = ::toggleWakeWord,
                    onApprove = ::handleApproveWithOptionalBiometric,
                    onToggleOverlay = ::toggleFloatingOrb,
                    onOpenAccessibility = {
                        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onOpenNotificationAccess = {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    },
                    onOpenWriteSettings = {
                        startActivity(
                            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                        )
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        intent ?: return
        val wakeCmd = intent.getStringExtra(WakeWordService.EXTRA_WAKE_COMMAND)
        if (!wakeCmd.isNullOrBlank()) {
            controller.processCommand(wakeCmd)
        } else if (intent.getBooleanExtra(JarvisOverlayService.EXTRA_START_LISTENING, false)) {
            requestMicAndListen()
        }
    }

    private fun handleMicToggle() {
        if (controller.phase.value == AssistantPhase.LISTENING) {
            controller.stopListening()
        } else {
            requestMicAndListen()
        }
    }

    private fun toggleWakeWord() {
        if (WakeWordService.isRunning) {
            stopService(Intent(this, WakeWordService::class.java))
            Toast.makeText(this, "'Hey Jarvis' paused", Toast.LENGTH_SHORT).show()
            return
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingWakeStart = true
            requestAllBasePermissions()
            return
        }
        startWakeWordService()
    }

    private fun startWakeWordService() {
        ContextCompat.startForegroundService(this, Intent(this, WakeWordService::class.java))
        Toast.makeText(this, "'Hey Jarvis' wake word ON", Toast.LENGTH_SHORT).show()
    }

    private fun requestMicAndListen() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            controller.startListening()
        } else {
            pendingWakeStart = false
            requestAllBasePermissions()
        }
    }

    private fun requestAllBasePermissions() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) != PackageManager.PERMISSION_GRANTED) {
            needed += Manifest.permission.CALL_PHONE
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            needed += Manifest.permission.READ_CONTACTS
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.POST_NOTIFICATIONS
        }
        permissionLauncher.launch(needed.toTypedArray())
    }

    private fun handleApproveWithOptionalBiometric(pending: PendingConfirmation) {
        if (!pending.assessment.requiresBiometric) {
            controller.approvePendingAction()
            return
        }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            controller.approvePendingAction()
            return
        }

        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    controller.approvePendingAction()
                }
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    Toast.makeText(this@MainActivity, "Approval cancelled: $errString", Toast.LENGTH_SHORT).show()
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Approve Sensitive Action")
                .setSubtitle(pending.action.summary)
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }

    private fun toggleFloatingOrb() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            Toast.makeText(this, "Enable 'Display over other apps' first.", Toast.LENGTH_LONG).show()
            return
        }
        val svcIntent = Intent(this, JarvisOverlayService::class.java)
        if (JarvisOverlayService.isRunning) {
            stopService(svcIntent)
            Toast.makeText(this, "Floating Jarvis orb turned OFF", Toast.LENGTH_SHORT).show()
        } else {
            ContextCompat.startForegroundService(this, svcIntent)
            Toast.makeText(this, "Floating Jarvis orb turned ON", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        controller.release()
    }
}

@Composable
private fun JarvisApp(
    controller: JarvisController,
    onMicClick: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onApprove: (PendingConfirmation) -> Unit,
    onToggleOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenWriteSettings: () -> Unit
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val phase by controller.phase.collectAsState()
    val transcript by controller.transcript.collectAsState()
    val reply by controller.assistantReply.collectAsState()
    val pending by controller.pendingConfirmation.collectAsState()
    val logs by controller.logs.collectAsState()
    val policies by controller.safetyEngine.policies.collectAsState()
    val requireBiometric by controller.safetyEngine.requireBiometricForSensitive.collectAsState()
    val wakeOn by JarvisEventBus.wakeServiceActive.collectAsState()
    val notes by controller.memoryStore.notes.collectAsState()
    val routines by controller.memoryStore.routines.collectAsState()
    val userName by controller.memoryStore.userName.collectAsState()
    val apiKey by controller.geminiApiKey.collectAsState()
    val voiceLang by controller.voiceLanguage.collectAsState()

    Scaffold(
        containerColor = JarvisBg,
        bottomBar = {
            NavigationBar(containerColor = JarvisSurface) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Rounded.Mic, contentDescription = "Jarvis") },
                    label = { Text("Jarvis", fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Rounded.Bolt, contentDescription = "Routines") },
                    label = { Text("Routines", fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Rounded.Security, contentDescription = "Safety") },
                    label = { Text("Safety", fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Rounded.History, contentDescription = "Logs") },
                    label = { Text("Logs", fontSize = 10.sp) }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Rounded.Settings, contentDescription = "Setup") },
                    label = { Text("Setup", fontSize = 10.sp) }
                )
            }
        }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when (selectedTab) {
                0 -> AssistantScreen(
                    phase = phase,
                    wakeOn = wakeOn,
                    transcript = transcript,
                    reply = reply,
                    onMicClick = onMicClick,
                    onToggleWakeWord = onToggleWakeWord,
                    onSubmitCommand = controller::processCommand
                )
                1 -> RoutinesAndNotesScreen(
                    routines = routines,
                    notes = notes,
                    onRunRoutine = { r -> controller.runRoutineByCommands(r.title, r.commands) },
                    onAddRoutine = controller.memoryStore::addCustomRoutine,
                    onDeleteRoutine = controller.memoryStore::deleteCustomRoutine,
                    onAddNote = { controller.memoryStore.addNote(it) },
                    onDeleteNote = controller.memoryStore::deleteNote
                )
                2 -> SafetyPolicyScreen(
                    policies = policies,
                    requireBiometric = requireBiometric,
                    onPolicyChange = controller.safetyEngine::updatePolicy,
                    onBiometricToggle = controller.safetyEngine::setRequireBiometric
                )
                3 -> LogsScreen(logs = logs)
                4 -> SetupScreen(
                    wakeOn = wakeOn,
                    userName = userName,
                    apiKey = apiKey,
                    voiceLang = voiceLang,
                    onToggleWakeWord = onToggleWakeWord,
                    onSaveUserName = controller.memoryStore::setUserName,
                    onSaveApiKey = controller::saveApiKey,
                    onLanguageChange = controller::setLanguage,
                    onToggleOverlay = onToggleOverlay,
                    onOpenAccessibility = onOpenAccessibility,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                    onOpenWriteSettings = onOpenWriteSettings
                )
            }
        }
    }

    pending?.let { request ->
        SensitiveConfirmationDialog(
            pending = request,
            onApprove = { onApprove(request) },
            onCancel = controller::cancelPendingAction
        )
    }
}

@Composable
private fun AssistantScreen(
    phase: AssistantPhase,
    wakeOn: Boolean,
    transcript: String,
    reply: String,
    onMicClick: () -> Unit,
    onToggleWakeWord: () -> Unit,
    onSubmitCommand: (String) -> Unit
) {
    var typedCommand by remember { mutableStateOf("") }
    val quickChips = listOf(
        "Hey Jarvis torch on karo",
        "Good Morning",
        "Torch on karo aur 7 baje ka alarm lagao",
        "15% of 2400 kitna hai",
        "Note likho gym 6 baje",
        "Next song chalao",
        "Screen padho",
        "Screenshot lo",
        "Phone status batao",
        "Rahul ko GPay se 5000 bhejo",
        "Saare photos delete kar do",
        "Emergency SOS call"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("J.A.R.V.I.S. v2", color = JarvisCyan, fontWeight = FontWeight.Bold, fontSize = 19.sp, letterSpacing = 2.sp)
                Text("Wake Word • Routines • Guard", color = JarvisMuted, fontSize = 11.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (wakeOn) JarvisCyan.copy(alpha = 0.2f) else JarvisCard,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable(onClick = onToggleWakeWord)
                        .border(1.dp, if (wakeOn) JarvisCyan else Color(0xFF233856), RoundedCornerShape(20.dp))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.GraphicEq,
                            contentDescription = "Toggle Hey Jarvis",
                            tint = if (wakeOn) JarvisCyan else JarvisMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = if (wakeOn) "HEY JARVIS ON" else "WAKE OFF",
                            color = if (wakeOn) JarvisCyan else JarvisMuted,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = if (phase == AssistantPhase.AWAITING_PERMISSION) JarvisRed.copy(alpha = 0.2f)
                    else JarvisGreen.copy(alpha = 0.16f)
                ) {
                    Icon(
                        Icons.Rounded.Shield,
                        contentDescription = "Safety Gate Active",
                        tint = if (phase == AssistantPhase.AWAITING_PERMISSION) JarvisRed else JarvisGreen,
                        modifier = Modifier.padding(6.dp).size(14.dp)
                    )
                }
            }
        }

        Spacer(Modifier.weight(1f))
        JarvisOrbButton(phase = phase, wakeOn = wakeOn, onClick = onMicClick)
        Spacer(Modifier.height(14.dp))

        Text(
            text = when (phase) {
                AssistantPhase.IDLE -> if (wakeOn) "Say \"Hey Jarvis\" + command, or tap orb" else "Tap orb & speak in Hinglish / English"
                AssistantPhase.WAKE_LISTENING -> "\"Hey Jarvis\" heard! Listening..."
                AssistantPhase.LISTENING -> "Listening..."
                AssistantPhase.THINKING -> "Planning steps..."
                AssistantPhase.AWAITING_PERMISSION -> "Waiting for your approval..."
                AssistantPhase.EXECUTING -> "Executing on phone..."
                AssistantPhase.SPEAKING -> "Speaking..."
            },
            color = if (phase == AssistantPhase.AWAITING_PERMISSION) JarvisAmber else JarvisCyan,
            fontWeight = FontWeight.SemiBold,
            fontSize = 13.sp
        )

        Spacer(Modifier.height(10.dp))

        if (transcript.isNotBlank()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = JarvisCard),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "\"$transcript\"",
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(10.dp),
                    textAlign = TextAlign.Center
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        Card(
            colors = CardDefaults.cardColors(containerColor = JarvisSurface),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, JarvisCyan.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
        ) {
            Text(
                text = reply,
                color = Color(0xFFE2E8F0),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier.padding(14.dp)
            )
        }

        Spacer(Modifier.weight(1f))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            quickChips.forEach { cmd ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = JarvisCard,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { onSubmitCommand(cmd) }
                        .border(1.dp, Color(0xFF233856), RoundedCornerShape(20.dp))
                ) {
                    Text(
                        text = cmd,
                        color = Color(0xFFCBD5E1),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = typedCommand,
                onValueChange = { typedCommand = it },
                placeholder = { Text("Try: 'Torch on aur alarm 7 am'...", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            IconButton(
                onClick = {
                    if (typedCommand.isNotBlank()) {
                        onSubmitCommand(typedCommand)
                        typedCommand = ""
                    }
                },
                modifier = Modifier
                    .size(48.dp)
                    .background(JarvisCyan, RoundedCornerShape(14.dp))
            ) {
                Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send command", tint = JarvisBg)
            }
        }
    }
}

@Composable
private fun JarvisOrbButton(phase: AssistantPhase, wakeOn: Boolean, onClick: () -> Unit) {
    val transition = rememberInfiniteTransition(label = "orb")
    val pulse by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.09f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (phase == AssistantPhase.LISTENING || phase == AssistantPhase.WAKE_LISTENING) 650 else 1700,
                easing = FastOutSlowInEasing
            ),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse"
    )
    val accent = when (phase) {
        AssistantPhase.LISTENING, AssistantPhase.WAKE_LISTENING -> JarvisBlue
        AssistantPhase.AWAITING_PERMISSION -> JarvisRed
        AssistantPhase.THINKING, AssistantPhase.EXECUTING -> JarvisAmber
        else -> if (wakeOn) JarvisCyan else JarvisBlue.copy(alpha = 0.8f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size(172.dp).clickable(onClick = onClick)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = (size.minDimension / 2f) * pulse
            drawCircle(
                brush = Brush.radialGradient(colors = listOf(accent.copy(alpha = 0.35f), Color.Transparent)),
                radius = r
            )
            drawCircle(
                color = accent.copy(alpha = 0.72f),
                radius = size.minDimension * 0.36f,
                style = Stroke(width = 4f)
            )
            drawCircle(
                color = accent.copy(alpha = 0.35f),
                radius = size.minDimension * 0.43f,
                style = Stroke(width = 2f)
            )
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(100.dp)
                .clip(CircleShape)
                .background(Brush.verticalGradient(listOf(accent.copy(alpha = 0.9f), JarvisSurface)))
                .border(2.dp, accent, CircleShape)
        ) {
            Icon(
                imageVector = if (phase == AssistantPhase.LISTENING) Icons.Rounded.Stop else Icons.Rounded.Mic,
                contentDescription = if (phase == AssistantPhase.LISTENING) "Stop listening" else "Start listening",
                tint = Color.White,
                modifier = Modifier.size(40.dp)
            )
        }
    }
}

@Composable
private fun RoutinesAndNotesScreen(
    routines: List<JarvisRoutine>,
    notes: List<JarvisNote>,
    onRunRoutine: (JarvisRoutine) -> Unit,
    onAddRoutine: (trigger: String, title: String, commands: List<String>) -> Unit,
    onDeleteRoutine: (String) -> Unit,
    onAddNote: (String) -> Unit,
    onDeleteNote: (String) -> Unit
) {
    var noteDraft by remember { mutableStateOf("") }
    var routineTrigger by remember { mutableStateOf("") }
    var routineSteps by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Voice Routines & Notes", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("One phrase runs multiple actions automatically — safe by default.", fontSize = 12.sp, color = JarvisMuted)
        }

        items(routines, key = { it.id }) { routine ->
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(routine.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Say: \"${routine.triggerPhrase}\"", color = JarvisCyan, fontSize = 11.sp)
                        Text(routine.description, color = JarvisMuted, fontSize = 11.sp)
                    }
                    Row {
                        IconButton(onClick = { onRunRoutine(routine) }) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = "Run routine", tint = JarvisGreen)
                        }
                        if (!routine.isBuiltIn) {
                            IconButton(onClick = { onDeleteRoutine(routine.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete routine", tint = JarvisRed)
                            }
                        }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisSurface), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Create Custom Routine", color = Color.White, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = routineTrigger,
                        onValueChange = { routineTrigger = it },
                        label = { Text("Trigger phrase (e.g. office mode)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = routineSteps,
                        onValueChange = { routineSteps = it },
                        label = { Text("Commands separated by comma") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = {
                        val cmds = routineSteps.split(",").map { it.trim() }.filter { it.isNotBlank() }
                        if (routineTrigger.isNotBlank() && cmds.isNotEmpty()) {
                            onAddRoutine(routineTrigger, routineTrigger.replaceFirstChar { it.uppercase() }, cmds)
                            routineTrigger = ""
                            routineSteps = ""
                        }
                    }) {
                        Text("Save Routine")
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(6.dp))
            Text("Saved Voice Notes (${notes.size})", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = { Text("Add quick note...") },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    if (noteDraft.isNotBlank()) {
                        onAddNote(noteDraft)
                        noteDraft = ""
                    }
                }) { Text("Save") }
            }
        }

        items(notes, key = { it.id }) { note ->
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(note.text, color = Color(0xFFE2E8F0), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    IconButton(onClick = { onDeleteNote(note.id) }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete note", tint = JarvisMuted)
                    }
                }
            }
        }
    }
}

@Composable
private fun SensitiveConfirmationDialog(
    pending: PendingConfirmation,
    onApprove: () -> Unit,
    onCancel: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = JarvisCard,
        icon = {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = JarvisRed, modifier = Modifier.size(34.dp))
        },
        title = { Text("Sensitive Action Blocked", fontWeight = FontWeight.Bold, color = Color.White) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pending.action.summary, color = JarvisAmber, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                Text(pending.assessment.reason, color = Color(0xFFCBD5E1), fontSize = 13.sp)
                if (pending.assessment.requiresBiometric) {
                    Text("Fingerprint / Face / PIN required to proceed.", color = JarvisCyan, fontSize = 12.sp)
                }
            }
        },
        dismissButton = { OutlinedButton(onClick = onCancel) { Text("Cancel (Safe)") } },
        confirmButton = {
            Button(onClick = onApprove, colors = ButtonDefaults.buttonColors(containerColor = JarvisRed)) {
                Text(if (pending.assessment.requiresBiometric) "Verify & Approve" else "Approve Once")
            }
        }
    )
}

@Composable
private fun SafetyPolicyScreen(
    policies: Map<ActionCategory, PolicyDecision>,
    requireBiometric: Boolean,
    onPolicyChange: (ActionCategory, PolicyDecision) -> Unit,
    onBiometricToggle: (Boolean) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Permission Gate Rules", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Control what Jarvis runs automatically vs asks permission for.", fontSize = 13.sp, color = JarvisMuted)
            Spacer(Modifier.height(8.dp))
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Biometric Lock on Sensitive Tasks", color = Color.White, fontWeight = FontWeight.SemiBold)
                        Text("Require fingerprint/PIN before payments, delete, SOS, or uninstall", color = JarvisMuted, fontSize = 12.sp)
                    }
                    Switch(checked = requireBiometric, onCheckedChange = onBiometricToggle)
                }
            }
        }

        items(ActionCategory.entries) { category ->
            val current = policies[category] ?: category.defaultDecision
            Card(
                colors = CardDefaults.cardColors(containerColor = JarvisSurface),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.border(
                    1.dp,
                    if (category.defaultRisk == RiskLevel.SENSITIVE) JarvisRed.copy(alpha = 0.35f) else Color(0xFF1E3250),
                    RoundedCornerShape(14.dp)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(category.title, fontWeight = FontWeight.SemiBold, color = Color.White)
                        Text(
                            category.defaultRisk.label,
                            fontSize = 11.sp,
                            color = when (category.defaultRisk) {
                                RiskLevel.SENSITIVE -> JarvisRed
                                RiskLevel.MEDIUM -> JarvisAmber
                                RiskLevel.LOW -> JarvisGreen
                            }
                        )
                    }
                    Text(category.description, fontSize = 12.sp, color = JarvisMuted)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PolicyDecision.entries.forEach { mode ->
                            FilterChip(
                                selected = current == mode,
                                onClick = { onPolicyChange(category, mode) },
                                label = { Text(mode.label, fontSize = 11.sp) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LogsScreen(logs: List<ExecutionLogEntry>) {
    val formatter = remember { SimpleDateFormat("hh:mm:ss a", Locale("en", "IN")) }
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Execution & Security Log", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
        Text("Every voice command, routine step, and safety intercept.", fontSize = 13.sp, color = JarvisMuted)
        Spacer(Modifier.height(12.dp))
        if (logs.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Abhi koi command run nahi hui hai.", color = JarvisMuted)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(logs, key = { it.id }) { entry ->
                    val statusColor = when (entry.status) {
                        LogStatus.AUTO_EXECUTE, LogStatus.AUTO_EXECUTED, LogStatus.APPROVED_AND_EXECUTED -> JarvisGreen
                        LogStatus.AWAITING_APPROVAL -> JarvisAmber
                        LogStatus.CANCELLED_BY_USER, LogStatus.BLOCKED_BY_POLICY, LogStatus.FAILED -> JarvisRed
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(entry.actionSummary, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(formatter.format(Date(entry.timestampMs)), color = JarvisMuted, fontSize = 11.sp)
                            }
                            Text("Said: \"${entry.utterance}\"", color = Color(0xFFCBD5E1), fontSize = 12.sp)
                            Text(entry.detail, color = JarvisMuted, fontSize = 12.sp)
                            Text("${entry.status.name} • ${entry.toolName} • ${entry.source}", color = statusColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupScreen(
    wakeOn: Boolean,
    userName: String,
    apiKey: String,
    voiceLang: String,
    onToggleWakeWord: () -> Unit,
    onSaveUserName: (String) -> Unit,
    onSaveApiKey: (String) -> Unit,
    onLanguageChange: (String) -> Unit,
    onToggleOverlay: () -> Unit,
    onOpenAccessibility: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onOpenWriteSettings: () -> Unit
) {
    var keyDraft by remember(apiKey) { mutableStateOf(apiKey) }
    var nameDraft by remember(userName) { mutableStateOf(userName) }
    val accessibilityOn = JarvisAccessibilityService.instance != null

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Setup & 'Hey Jarvis'", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.White)
            Text("Configure hands-free wake word, permissions, and AI brain.", fontSize = 13.sp, color = JarvisMuted)
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("1. 'Hey Jarvis' Wake Word", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (wakeOn) "Status: LISTENING — Say 'Hey Jarvis', 'OK Jarvis', or 'Sun Jarvis' + command"
                        else "Status: OFF — Tap below for hands-free background wake word",
                        color = if (wakeOn) JarvisGreen else JarvisAmber,
                        fontSize = 12.sp
                    )
                    Button(onClick = onToggleWakeWord) {
                        Text(if (wakeOn) "Stop 'Hey Jarvis'" else "Start 'Hey Jarvis'")
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("2. Screen Automation (Accessibility)", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (accessibilityOn) "Status: ACTIVE — Ready for scroll, screenshot, lock, read screen & tap"
                        else "Status: OFF — Enable for hands-free screen control",
                        color = if (accessibilityOn) JarvisGreen else JarvisAmber,
                        fontSize = 12.sp
                    )
                    Button(onClick = onOpenAccessibility) { Text("Open Accessibility Settings") }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("3. Floating Orb & Extra Controls", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onToggleOverlay) {
                            Text(if (JarvisOverlayService.isRunning) "Stop Orb" else "Start Orb")
                        }
                        OutlinedButton(onClick = onOpenNotificationAccess) { Text("Notif Access") }
                        OutlinedButton(onClick = onOpenWriteSettings) { Text("Brightness") }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("4. Your Name (Custom Greeting)", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = nameDraft,
                            onValueChange = { nameDraft = it },
                            label = { Text("Call me...") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Button(onClick = { onSaveUserName(nameDraft) }) { Text("Save") }
                    }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = JarvisCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("5. Optional Gemini AI Brain (gemini-helium)", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedTextField(
                        value = keyDraft,
                        onValueChange = { keyDraft = it },
                        label = { Text("Gemini API Key (optional)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(onClick = { onSaveApiKey(keyDraft) }) { Text("Save Key") }
                }
            }
        }

        item {
            Card(colors = CardDefaults.cardColors(containerColor = JarvisCard), shape = RoundedCornerShape(14.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("6. Voice Language", color = Color.White, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = voiceLang == "en-IN",
                            onClick = { onLanguageChange("en-IN") },
                            label = { Text("Hinglish (en-IN)") }
                        )
                        FilterChip(
                            selected = voiceLang == "hi-IN",
                            onClick = { onLanguageChange("hi-IN") },
                            label = { Text("Hindi (hi-IN)") }
                        )
                    }
                }
            }
        }
    }
}
