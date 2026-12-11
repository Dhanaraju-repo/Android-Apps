package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.SampleData
import com.example.ui.components.SpeechSpeedSelectorRow
import com.example.ui.components.VoicePastelColors
import com.example.voice.VoiceLanguageManager
import com.example.voice.VoiceLearningManager
import com.example.voice.model.VoiceAppAdminConfig
import com.example.voice.model.VoiceUsageMetrics
import kotlinx.coroutines.launch

/**
 * Admin Dashboard Tab 24: Voice Learning Management & Analytics.
 * Controls per-app Voice enable/disable, 2-language policy (no Urdu), default speed,
 * AI Tutor toggles, R2 cache retention, daily usage limits, and recognition error logs.
 * Never displays or stores any API secrets.
 */
@Composable
fun AdminVoiceConfigTab(
    selectedAppId: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        VoiceLearningManager.ensureInitialized(context)
    }

    val allApps = SampleData.appsListState
    var targetAppId by remember(selectedAppId) {
        mutableStateOf(
            if (selectedAppId == "ALL") {
                allApps.firstOrNull()?.id ?: "andhra-pradesh-appsc-group-2"
            } else {
                selectedAppId
            }
        )
    }

    var config by remember(targetAppId) {
        mutableStateOf(VoiceLearningManager.getAdminVoiceConfigForApp(targetAppId))
    }
    var usageMetrics by remember(targetAppId) {
        mutableStateOf(VoiceUsageMetrics(appId = targetAppId))
    }
    var isSaving by remember { mutableStateOf(false) }

    val errorLogs by VoiceLearningManager.errorLogs.collectAsStateWithLifecycle()

    LaunchedEffect(targetAppId) {
        config = VoiceLearningManager.getAdminVoiceConfigForApp(targetAppId)
        usageMetrics = VoiceLearningManager.getLocalUsageMetrics(targetAppId)
    }

    val permittedLanguages = remember(targetAppId) {
        VoiceLanguageManager.getPermittedLanguagesForApp(targetAppId)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .testTag("admin_voice_config_tab"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // App Switcher Chips
        Surface(
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Color(0xFFDDD6FE)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .background(VoicePastelColors.LavenderCardBrush)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.GraphicEq, contentDescription = null, tint = VoicePastelColors.LavenderAccent)
                    Text(
                        text = "Voice Learning Admin Control",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = VoicePastelColors.InkPrimary
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    allApps.forEach { app ->
                        val active = app.id == targetAppId
                        Surface(
                            onClick = { targetAppId = app.id },
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) VoicePastelColors.LavenderAccent else Color.White,
                            border = BorderStroke(1.dp, if (active) VoicePastelColors.LavenderAccent else Color(0xFFCBD5E1)),
                            modifier = Modifier.height(42.dp).testTag("admin_voice_app_${app.id}")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = app.shortName.ifBlank { app.name },
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (active) Color.White else VoicePastelColors.InkPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Strict Two-Language Summary (Urdu Permanently Blocked)
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFFECFDF5),
            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Default.Translate, contentDescription = null, tint = VoicePastelColors.MintAccent)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Enforced Two-Language Policy: ${permittedLanguages.joinToString(" + ") { "${it.englishName} (${it.nativeLabel})" }}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF065F46)
                    )
                    Text(
                        text = "Urdu is permanently blocked across TTS, STT, AI Tutor, and Current Affairs.",
                        fontSize = 11.5.sp,
                        color = VoicePastelColors.InkSecondary
                    )
                }
            }
        }

        // Usage Stats Strip
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceStatPill("Minutes", "${usageMetrics.totalListeningMinutes}", Color(0xFFE0F2FE), Color(0xFF0369A1), Modifier.weight(1f))
            VoiceStatPill("Sessions", "${usageMetrics.totalSessionsCount}", Color(0xFFEDE9FE), Color(0xFF6D28D9), Modifier.weight(1f))
            VoiceStatPill("AI Tutor Qs", "${usageMetrics.totalAiTutorQueries}", Color(0xFFFCE7F3), Color(0xFFBE185D), Modifier.weight(1f))
            VoiceStatPill("Errors", "${errorLogs.size}", Color(0xFFFFEDD5), Color(0xFFC2410C), Modifier.weight(1f))
        }

        // Toggles & Feature Controls
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            border = BorderStroke(1.dp, VoicePastelColors.PastelBorder),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                AdminVoiceToggleRow("Enable Voice Learning for This App", config.voiceEnabled) {
                    config = config.copy(voiceEnabled = it)
                }
                AdminVoiceToggleRow("Enable AI Voice Tutor (Worker Gemini)", config.aiTutorEnabled) {
                    config = config.copy(aiTutorEnabled = it)
                }
                AdminVoiceToggleRow("Enable Audio Lessons", config.audioLessonsEnabled) {
                    config = config.copy(audioLessonsEnabled = it)
                }
                AdminVoiceToggleRow("Enable Voice MCQ Practice", config.voiceMcqEnabled) {
                    config = config.copy(voiceMcqEnabled = it)
                }
                AdminVoiceToggleRow("Enable Audio Current Affairs", config.audioCurrentAffairsEnabled) {
                    config = config.copy(audioCurrentAffairsEnabled = it)
                }
                AdminVoiceToggleRow("Enable Smart Audio Revision", config.smartRevisionEnabled) {
                    config = config.copy(smartRevisionEnabled = it)
                }
                AdminVoiceToggleRow("Enable R2 Audio Caching", config.r2AudioCacheEnabled) {
                    config = config.copy(r2AudioCacheEnabled = it)
                }
                AdminVoiceToggleRow("Gate Paid Subjects Behind Pro Subscription", config.requireSubscriptionForPremiumSubjects) {
                    config = config.copy(requireSubscriptionForPremiumSubjects = it)
                }
                AdminVoiceToggleRow("Speak Approved Translations Only", config.requireApprovedTranslationsOnly) {
                    config = config.copy(requireApprovedTranslationsOnly = it)
                }

                Text(
                    text = "Default Speech Speed",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    color = VoicePastelColors.InkPrimary
                )
                SpeechSpeedSelectorRow(
                    selectedSpeed = config.defaultSpeechSpeed,
                    onSpeedSelected = { config = config.copy(defaultSpeechSpeed = it) }
                )

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = config.dailyAiTutorQueriesFree.toString(),
                        onValueChange = { v -> config = config.copy(dailyAiTutorQueriesFree = v.toIntOrNull() ?: 5) },
                        label = { Text("Free AI Limit/Day", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = config.dailyAiTutorQueriesPro.toString(),
                        onValueChange = { v -> config = config.copy(dailyAiTutorQueriesPro = v.toIntOrNull() ?: 60) },
                        label = { Text("Pro AI Limit/Day", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = config.cacheRetentionDays.toString(),
                        onValueChange = { v -> config = config.copy(cacheRetentionDays = v.toIntOrNull() ?: 30) },
                        label = { Text("R2 Cache Days", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Zero-secret assurance notice
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF8FAFC),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Security, contentDescription = null, tint = VoicePastelColors.SkyAccent, modifier = Modifier.size(18.dp))
                        Text(
                            text = "Gemini API credentials are encrypted server-side in Cloudflare Worker Secrets (never stored in app config or client APKs).",
                            fontSize = 11.5.sp,
                            color = VoicePastelColors.InkSecondary
                        )
                    }
                }

                Button(
                    onClick = {
                        isSaving = true
                        scope.launch {
                            val res = VoiceLearningManager.saveAdminVoiceConfig(config)
                            isSaving = false
                            if (res.isSuccess) {
                                Toast.makeText(context, "Voice config saved for $targetAppId", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Saved locally; Firestore sync needs Admin login", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    enabled = !isSaving,
                    colors = ButtonDefaults.buttonColors(containerColor = VoicePastelColors.LavenderAccent),
                    modifier = Modifier.fillMaxWidth().height(48.dp).testTag("admin_save_voice_config")
                ) {
                    Icon(Icons.Default.Save, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (isSaving) "Saving…" else "Save Voice Configuration", fontWeight = FontWeight.Bold)
                }
            }
        }

        // Recognition / TTS Error Logs Section
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFFECACA)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.BugReport, contentDescription = null, tint = VoicePastelColors.PinkAccent)
                    Text(
                        text = "Voice Recognition & Playback Logs (${errorLogs.size})",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = VoicePastelColors.InkPrimary
                    )
                }
                if (errorLogs.isEmpty()) {
                    Text("No recent speech recognition or playback issues logged.", fontSize = 12.sp, color = VoicePastelColors.InkSecondary)
                } else {
                    errorLogs.take(15).forEach { entry ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFEF2F2),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text(
                                    text = "${entry.errorType} • ${entry.module} (${entry.languageCode})",
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFB91C1C)
                                )
                                Text(entry.errorMessage, fontSize = 12.sp, color = VoicePastelColors.InkPrimary)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminVoiceToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = VoicePastelColors.InkPrimary,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun VoiceStatPill(
    label: String,
    value: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(shape = RoundedCornerShape(14.dp), color = bg, modifier = modifier) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(value, fontSize = 16.sp, fontWeight = FontWeight.Black, color = fg)
            Text(label, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = fg)
        }
    }
}
