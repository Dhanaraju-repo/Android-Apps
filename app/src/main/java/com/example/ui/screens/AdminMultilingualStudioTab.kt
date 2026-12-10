package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.*
import com.example.util.ExamConsolidationMigrationEngine
import com.example.util.MultilingualExamManager
import java.text.SimpleDateFormat
import java.util.*

/**
 * Compact, mobile-first Unified Translation Studio shell:
 * 0 -> Translate & Verify (Default unified translation workspace for EN, Mother Tongue, Urdu)
 * 1 -> MCQs & JSON (Question catalog creation, validation & JSON import/export)
 * 2 -> Unified Exams (Exam config, mother tongue binding & visibility)
 * 3 -> Localized Alerts (EN, Mother Tongue & Urdu exam notifications)
 * 4 -> Migration & Audit (Safe legacy consolidation & rollback)
 */
@Composable
fun AdminMultilingualStudioTab() {
    var subTab by remember { mutableIntStateOf(0) }
    val subTabs = listOf(
        "Translate & Verify",
        "MCQs & JSON",
        "Exams",
        "Alerts",
        "Migration"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Slim unified header + scrollable tab pills (minimal vertical chrome for mobile)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color.White,
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2563EB).copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Translate,
                            contentDescription = "Translation Studio",
                            tint = Color(0xFF2563EB),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Text(
                        text = "Unified Translation Studio",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFEFF6FF),
                        border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                    ) {
                        Text(
                            text = "EN • State • اردو",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1D4ED8),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(subTabs.indices.toList()) { idx ->
                        val selected = subTab == idx
                        Surface(
                            onClick = { subTab = idx },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) Color(0xFF2563EB) else Color(0xFFF1F5F9),
                            border = BorderStroke(1.dp, if (selected) Color(0xFF1D4ED8) else Color(0xFFE2E8F0)),
                            modifier = Modifier.testTag("admin_multilingual_subtab_$idx")
                        ) {
                            Text(
                                text = subTabs[idx],
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else Color(0xFF334155),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (subTab) {
                0 -> AdminManualTranslationStudio(onOpenMcqManager = { subTab = 1 })
                1 -> AdminMultilingualMcqPanel()
                2 -> AdminUnifiedExamsPanel()
                3 -> AdminLocalizedAlertsPanel()
                4 -> AdminMigrationAuditPanel()
            }
        }
    }
}

@Composable
private fun AdminUnifiedExamsPanel() {
    val context = LocalContext.current
    val exams by MultilingualExamManager.unifiedExams.collectAsState()
    var filterType by remember { mutableStateOf<ExamType?>(null) }
    var editingExam by remember { mutableStateOf<UnifiedExamConfig?>(null) }
    var showEditorDialog by remember { mutableStateOf(false) }

    val filteredExams = remember(exams, filterType) {
        if (filterType == null) exams else exams.filter { it.examType == filterType }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(
                        selected = filterType == null,
                        onClick = { filterType = null },
                        label = { Text("All (${exams.size})", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = filterType == ExamType.CENTRAL,
                        onClick = { filterType = ExamType.CENTRAL },
                        label = { Text("Central", fontSize = 11.sp) }
                    )
                    FilterChip(
                        selected = filterType == ExamType.STATE,
                        onClick = { filterType = ExamType.STATE },
                        label = { Text("State", fontSize = 11.sp) }
                    )
                }

                Button(
                    onClick = {
                        editingExam = null
                        showEditorDialog = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("admin_add_unified_exam_btn")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("New Exam", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        items(filteredExams, key = { it.examId }) { exam ->
            val accent = Color(exam.accentColorHex)
            val readerLangs = remember(exam.examId) {
                MultilingualExamManager.getReaderLanguagesForExam(exam.examId)
            }
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                border = BorderStroke(1.dp, accent.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(11.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(9.dp)
                                        .clip(CircleShape)
                                        .background(accent)
                                )
                                Text(
                                    text = exam.name,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF0F172A),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = "${exam.examType.displayName} • ${exam.category} • ${exam.examId}",
                                fontSize = 10.5.sp,
                                color = Color(0xFF64748B),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            IconButton(
                                onClick = {
                                    editingExam = exam
                                    showEditorDialog = true
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit Exam", tint = Color(0xFF2563EB), modifier = Modifier.size(18.dp))
                            }
                            IconButton(
                                onClick = {
                                    val deleted = MultilingualExamManager.deleteUnifiedExam(context, exam.examId)
                                    Toast.makeText(
                                        context,
                                        if (deleted) "Deleted ${exam.name}" else "At least one exam must remain",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.DeleteOutline, contentDescription = "Delete Exam", tint = Color(0xFFDC2626), modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        readerLangs.forEach { l ->
                            Surface(
                                shape = RoundedCornerShape(7.dp),
                                color = accent.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, accent.copy(alpha = 0.25f))
                            ) {
                                Text(
                                    text = l.nativeLabel,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accent,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.weight(1f))
                        FilterChip(
                            selected = exam.isPublished,
                            onClick = { MultilingualExamManager.toggleExamPublished(context, exam.examId) },
                            label = { Text(if (exam.isPublished) "Live" else "Draft", fontSize = 10.5.sp) }
                        )
                        FilterChip(
                            selected = exam.isVisible,
                            onClick = { MultilingualExamManager.toggleExamVisible(context, exam.examId) },
                            label = { Text(if (exam.isVisible) "Visible" else "Hidden", fontSize = 10.5.sp) }
                        )
                    }
                }
            }
        }
    }

    if (showEditorDialog) {
        UnifiedExamEditorDialog(
            initialExam = editingExam,
            onDismiss = { showEditorDialog = false },
            onSave = { updated ->
                MultilingualExamManager.upsertUnifiedExam(context, updated)
                showEditorDialog = false
                Toast.makeText(context, "Saved ${updated.name}", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
private fun UnifiedExamEditorDialog(
    initialExam: UnifiedExamConfig?,
    onDismiss: () -> Unit,
    onSave: (UnifiedExamConfig) -> Unit
) {
    var name by remember { mutableStateOf(initialExam?.name ?: "") }
    var examId by remember { mutableStateOf(initialExam?.examId ?: "") }
    var category by remember { mutableStateOf(initialExam?.category ?: "Andhra Pradesh") }
    var examType by remember { mutableStateOf(initialExam?.examType ?: ExamType.STATE) }
    var motherLangCode by remember {
        mutableStateOf(
            initialExam?.supportedLanguages?.firstOrNull { it != "en" } ?: "te"
        )
    }
    var selectedAccent by remember { mutableStateOf(initialExam?.accentColorHex ?: 0xFF2563EB) }
    val nonEnglishLangs = remember { SupportedLanguageCatalog.allLanguages.filter { it.code != "en" && it.code != "ur" } }
    val palette = listOf(0xFF2563EB, 0xFF059669, 0xFF4F46E5, 0xFFD97706, 0xFFDC2626, 0xFF7C3AED, 0xFF0D9488)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = if (initialExam == null) "Create Unified Exam" else "Edit ${initialExam.name}",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        if (initialExam == null) {
                            examId = it.trim().uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]+"), "_")
                        }
                    },
                    label = { Text("Examination Name (e.g., AP DSC, SSC MTS)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = examId,
                    onValueChange = { if (initialExam == null) examId = it.uppercase(Locale.ROOT) },
                    label = { Text("Canonical Exam ID") },
                    enabled = initialExam == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = category,
                    onValueChange = { category = it },
                    label = { Text("State or Central Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ExamType.values().forEach { type ->
                        FilterChip(
                            selected = examType == type,
                            onClick = {
                                examType = type
                                if (type == ExamType.CENTRAL) motherLangCode = "hi"
                            },
                            label = { Text(type.displayName, fontSize = 11.sp) }
                        )
                    }
                }
                Text(
                    text = "State Mother Tongue (English primary + Urdu supported automatically):",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFF334155)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(nonEnglishLangs, key = { it.code }) { lang ->
                        FilterChip(
                            selected = motherLangCode == lang.code,
                            onClick = { motherLangCode = lang.code },
                            label = { Text("${lang.nativeLabel} (${lang.englishName})", fontSize = 11.sp) }
                        )
                    }
                }
                Text("Accent Color:", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    palette.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .clickable { selectedAccent = hex },
                            contentAlignment = Alignment.Center
                        ) {
                            if (selectedAccent == hex) {
                                Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim()
                    val cleanId = examId.trim().ifBlank {
                        cleanName.uppercase(Locale.ROOT).replace(Regex("[^A-Z0-9]+"), "_")
                    }
                    if (cleanName.isNotBlank() && cleanId.isNotBlank()) {
                        onSave(
                            (initialExam ?: UnifiedExamConfig(
                                examId = cleanId,
                                name = cleanName,
                                shortName = cleanName.take(14),
                                category = category.trim().ifBlank { examType.displayName },
                                examType = examType,
                                supportedLanguages = listOf("en", motherLangCode),
                                defaultLanguage = "en"
                            )).copy(
                                name = cleanName,
                                shortName = cleanName.take(14),
                                category = category.trim().ifBlank { examType.displayName },
                                examType = examType,
                                stateName = if (examType == ExamType.STATE) category.trim() else "",
                                supportedLanguages = listOf("en", motherLangCode),
                                defaultLanguage = "en",
                                accentColorHex = selectedAccent,
                                secondaryAccentHex = selectedAccent
                            )
                        )
                    }
                }
            ) { Text("Save Exam") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun AdminLocalizedAlertsPanel() {
    val context = LocalContext.current
    val exams by MultilingualExamManager.unifiedExams.collectAsState()
    var selectedExamId by remember { mutableStateOf(exams.firstOrNull()?.examId ?: "APPSC_GROUP_2") }
    val selectedExam = remember(exams, selectedExamId) {
        exams.firstOrNull { it.examId == selectedExamId } ?: exams.first()
    }
    val motherCode = remember(selectedExam) {
        selectedExam.supportedLanguages.firstOrNull { it != "en" && it != "ur" } ?: "te"
    }
    val motherLang = remember(motherCode) { SupportedLanguageCatalog.findByCode(motherCode) }

    var notifType by remember { mutableStateOf(ExamNotificationType.HALL_TICKET_RELEASED) }
    var enTitle by remember { mutableStateOf("") }
    var enBody by remember { mutableStateOf("") }
    var motherTitle by remember { mutableStateOf("") }
    var motherBody by remember { mutableStateOf("") }
    var urduTitle by remember { mutableStateOf("") }
    var urduBody by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Publish Localized Exam Notification",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(exams, key = { it.examId }) { ex ->
                            FilterChip(
                                selected = ex.examId == selectedExamId,
                                onClick = { selectedExamId = ex.examId },
                                label = { Text(ex.shortName, fontSize = 11.sp) }
                            )
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(ExamNotificationType.values().toList()) { t ->
                            FilterChip(
                                selected = notifType == t,
                                onClick = { notifType = t },
                                label = { Text(t.displayName, fontSize = 11.sp) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = enTitle,
                        onValueChange = { enTitle = it },
                        label = { Text("English Title *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = enBody,
                        onValueChange = { enBody = it },
                        label = { Text("English Message *") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = motherTitle,
                        onValueChange = { motherTitle = it },
                        label = { Text("${motherLang.englishName} (${motherLang.nativeLabel}) Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = motherBody,
                        onValueChange = { motherBody = it },
                        label = { Text("${motherLang.englishName} (${motherLang.nativeLabel}) Message") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = urduTitle,
                                onValueChange = { urduTitle = it },
                                label = { Text("Urdu (اردو) Title") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = urduBody,
                                onValueChange = { urduBody = it },
                                label = { Text("Urdu (اردو) Message") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }

                    Button(
                        onClick = {
                            if (enTitle.isBlank() || enBody.isBlank()) {
                                Toast.makeText(context, "English title and message are required.", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            val contentMap = mutableMapOf(
                                "en" to LocalizedNotificationContent(enTitle.trim(), enBody.trim())
                            )
                            if (motherTitle.isNotBlank() && motherBody.isNotBlank()) {
                                contentMap[motherCode] = LocalizedNotificationContent(motherTitle.trim(), motherBody.trim())
                            }
                            if (urduTitle.isNotBlank() && urduBody.isNotBlank()) {
                                contentMap["ur"] = LocalizedNotificationContent(urduTitle.trim(), urduBody.trim())
                            }
                            val created = MultilingualExamManager.createLocalizedNotification(
                                examId = selectedExam.examId,
                                notificationType = notifType,
                                localizedContent = contentMap
                            )
                            SampleData.adminNotificationsState.add(0, created)
                            enTitle = ""
                            enBody = ""
                            motherTitle = ""
                            motherBody = ""
                            urduTitle = ""
                            urduBody = ""
                            Toast.makeText(context, "Published localized alert for ${selectedExam.name}", Toast.LENGTH_SHORT).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_publish_localized_alert_btn")
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Publish Notification", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminMigrationAuditPanel() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val backups by ExamConsolidationMigrationEngine.backups.collectAsState()
    val lastReport by ExamConsolidationMigrationEngine.lastReport.collectAsState()

    val legacyRecords = remember {
        ExamConsolidationMigrationEngine.loadLegacyAppsFromAssets(context)
    }
    val previewGroups = remember(legacyRecords) {
        ExamConsolidationMigrationEngine.analyzeLegacyApps(legacyRecords)
    }
    val safePairCount = remember(previewGroups) {
        previewGroups.count { it.isSafeToMerge && it.legacyRecords.size >= 2 }
    }
    val skippedCount = remember(previewGroups) {
        previewGroups.count { !it.isSafeToMerge }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 20.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Safe Non-Destructive Legacy Consolidation",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
                    )
                    Text(
                        text = "Scanned ${legacyRecords.size} entries • $safePairCount canonical pairs ready • $skippedCount ambiguous skipped • Zero records deleted.",
                        fontSize = 11.5.sp,
                        color = Color(0xFF475569),
                        lineHeight = 16.sp
                    )

                    Button(
                        onClick = {
                            val (report, _) = ExamConsolidationMigrationEngine.executeSafeConsolidation(
                                context = context,
                                legacyRecords = legacyRecords,
                                currentQuestions = SampleData.questionsState.toList(),
                                applyToRuntimeState = true,
                                onConsolidatedQuestionsReady = { consolidated ->
                                    val existingIds = SampleData.questionsState.map { it.id }.toHashSet()
                                    consolidated.forEach { q ->
                                        val idx = SampleData.questionsState.indexOfFirst { it.id == q.id }
                                        if (idx >= 0) SampleData.questionsState[idx] = q
                                        else if (existingIds.add(q.id)) SampleData.questionsState.add(q)
                                    }
                                }
                            )
                            Toast.makeText(
                                context,
                                "Consolidated ${report.totalPairsConsolidated} exam pairs. Backup ${report.backupId} saved.",
                                Toast.LENGTH_LONG
                            ).show()
                        },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_run_safe_consolidation_btn")
                    ) {
                        Icon(Icons.Default.MergeType, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Run Safe Consolidation", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        lastReport?.let { report ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFECFDF5),
                    border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Migration Audit Report",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF065F46)
                            )
                            TextButton(
                                onClick = {
                                    val json = ExamConsolidationMigrationEngine.exportAuditReportJson(report)
                                    clipboard.setText(AnnotatedString(json))
                                    Toast.makeText(context, "Audit report JSON copied", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("Copy JSON", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                        Text(
                            text = "Report ${report.reportId} • Backup: ${report.backupId}",
                            fontSize = 10.5.sp,
                            color = Color(0xFF047857)
                        )
                        Text(
                            text = "Unified: ${report.totalUnifiedExamsGenerated} | Merged Pairs: ${report.totalPairsConsolidated} | MCQs: ${report.totalQuestionsMerged} | Duplicates: ${report.totalDuplicatesFlagged}",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF064E3B)
                        )
                    }
                }
            }
        }

        if (backups.isNotEmpty()) {
            item {
                Text(
                    text = "Backup Snapshots & Rollback (${backups.size})",
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFF0F172A)
                )
            }
            items(backups, key = { it.backupId }) { snap ->
                val formatted = remember(snap.createdAt) {
                    SimpleDateFormat("dd MMM yyyy HH:mm", Locale.getDefault()).format(Date(snap.createdAt))
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(snap.label, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A))
                            Text(
                                text = "$formatted • ${snap.examCount} exams • ${snap.questionCount} MCQs",
                                fontSize = 10.5.sp,
                                color = Color(0xFF64748B)
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                val ok = ExamConsolidationMigrationEngine.rollbackToBackup(
                                    context = context,
                                    backupId = snap.backupId,
                                    onRestoreQuestions = { restored ->
                                        SampleData.questionsState.clear()
                                        SampleData.questionsState.addAll(restored)
                                    }
                                )
                                Toast.makeText(
                                    context,
                                    if (ok) "Rolled back to ${snap.backupId}" else "Rollback failed",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.testTag("admin_rollback_${snap.backupId}")
                        ) {
                            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Rollback", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        item {
            Text(
                text = "Canonical Consolidation Preview (${previewGroups.size} groups)",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFF0F172A)
            )
        }
        items(previewGroups.take(25), key = { "${it.unifiedExamId}_${it.packageBase}" }) { grp ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = Color.White,
                border = BorderStroke(1.dp, if (grp.isSafeToMerge) Color(0xFFCBD5E1) else Color(0xFFFCA5A5)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = grp.unifiedDisplayName,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = grp.supportedLanguages.joinToString(" + ") {
                                SupportedLanguageCatalog.findByCode(it).nativeLabel
                            },
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF2563EB)
                        )
                    }
                    Text(
                        text = "Sources: ${grp.legacyRecords.joinToString(", ") { it.id }}",
                        fontSize = 10.sp,
                        color = Color(0xFF64748B)
                    )
                    Text(
                        text = grp.confidenceNote,
                        fontSize = 10.sp,
                        color = if (grp.isSafeToMerge) Color(0xFF059669) else Color(0xFFDC2626)
                    )
                }
            }
        }
    }
}
