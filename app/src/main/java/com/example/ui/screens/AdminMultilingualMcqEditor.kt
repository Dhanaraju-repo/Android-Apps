package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.LocalizedQuestionContent
import com.example.model.Question
import com.example.model.SupportedLanguageCatalog
import com.example.model.UnifiedExamConfig
import com.example.ui.components.InstantLanguageSwitcher
import com.example.util.EducationalTranslationEngine
import com.example.util.MultilingualExamManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Multilingual MCQ Management Panel inside AdminMultilingualStudioTab:
 * - Add/edit English & Mother Language versions under shared question_id
 * - Real-time language completion badges ("English: Completed", "Telugu: Missing")
 * - Duplicate detection & Hard Publish Gate blocking incomplete/unverified MCQs
 * - Live dual-language preview, Auto-Translate from English, & Section 4 JSON Import / Export
 */
@Composable
fun AdminMultilingualMcqPanel() {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val exams by MultilingualExamManager.unifiedExams.collectAsState()
    var selectedExamId by remember { mutableStateOf(exams.firstOrNull()?.examId ?: "APPSC_GROUP_2") }
    val selectedExam = remember(exams, selectedExamId) {
        exams.firstOrNull { it.examId == selectedExamId } ?: exams.first()
    }

    var editingQuestion by remember { mutableStateOf<Question?>(null) }
    var showMcqDialog by remember { mutableStateOf(false) }
    var showJsonImportDialog by remember { mutableStateOf(false) }

    val questionRevision = SampleData.activeQuestionSignature()
    val allQuestions = remember(questionRevision, SampleData.questionsState.size) {
        SampleData.questionsState.toList()
    }
    val examQuestions = remember(allQuestions, selectedExam) {
        val validIds = (listOf(selectedExam.examId) + selectedExam.legacyAppIds)
            .map { it.lowercase(Locale.ROOT) }
            .toSet()
        allQuestions.filter { q ->
            val appLower = q.appId.lowercase(Locale.ROOT)
            appLower in validIds ||
                MultilingualExamManager.resolveUnifiedExamIdForApp(q.appId)
                    .equals(selectedExam.examId, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(exams, key = { it.examId }) { exam ->
                            FilterChip(
                                selected = exam.examId == selectedExam.examId,
                                onClick = { selectedExamId = exam.examId },
                                label = { Text(exam.shortName, fontSize = 11.sp) }
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                editingQuestion = null
                                showMcqDialog = true
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_add_multilingual_mcq_btn")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Bilingual MCQ", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = { showJsonImportDialog = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("admin_import_multilingual_json_btn")
                        ) {
                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("JSON Import", fontSize = 11.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                val json = MultilingualExamManager.exportQuestionsToMultilingualJson(examQuestions)
                                clipboard.setText(AnnotatedString(json))
                                Toast.makeText(
                                    context,
                                    "Exported ${examQuestions.size} MCQs in Multilingual JSON format",
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("admin_export_multilingual_json_btn")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }

        if (examQuestions.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No MCQs linked to ${selectedExam.name} yet. Tap 'Add Bilingual MCQ' or 'JSON Import' to author verified questions.",
                        fontSize = 12.5.sp,
                        color = Color(0xFF64748B),
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        } else {
            items(examQuestions, key = { it.id }) { question ->
                val validation = remember(question, selectedExam, examQuestions) {
                    MultilingualExamManager.validateQuestion(question, selectedExam, examQuestions)
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White,
                    border = BorderStroke(
                        1.dp,
                        if (validation.isPublishable) Color(0xFFA7F3D0) else Color(0xFFFDE68A)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(13.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${question.id} • Ans: ${question.correctOption} • ${question.status.uppercase()}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF475569)
                            )
                            IconButton(
                                onClick = {
                                    editingQuestion = question
                                    showMcqDialog = true
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit MCQ", tint = Color(0xFF2563EB), modifier = Modifier.size(18.dp))
                            }
                        }

                        Text(
                            text = question.languages["en"]?.question?.ifBlank { question.questionText } ?: question.questionText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        // Per-language Completion & Verification Badges (e.g., "English: Completed", "Telugu: Missing")
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(validation.languageStatuses, key = { it.languageCode }) { st ->
                                val (bg, fg) = when {
                                    st.isComplete && st.isVerified -> Color(0xFFDCFCE7) to Color(0xFF166534)
                                    st.isComplete && !st.isVerified -> Color(0xFFFEF3C7) to Color(0xFF92400E)
                                    else -> Color(0xFFFEE2E2) to Color(0xFF991B1B)
                                }
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = bg
                                ) {
                                    Text(
                                        text = st.badgeText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = fg,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                            if (validation.duplicateOfQuestionId != null) {
                                item {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0xFFFEE2E2)
                                    ) {
                                        Text(
                                            text = "Duplicate of ${validation.duplicateOfQuestionId}",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF991B1B),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMcqDialog) {
        MultilingualMcqEditorDialog(
            exam = selectedExam,
            initialQuestion = editingQuestion,
            existingQuestions = examQuestions,
            onDismiss = { showMcqDialog = false },
            onSave = { savedQ ->
                SampleData.updateQuestion(savedQ)
                showMcqDialog = false
                Toast.makeText(
                    context,
                    "Saved & synced ${savedQ.id} (${savedQ.status.uppercase()})",
                    Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    if (showJsonImportDialog) {
        MultilingualJsonImportDialog(
            exam = selectedExam,
            existingQuestions = examQuestions,
            onDismiss = { showJsonImportDialog = false },
            onImported = { questions ->
                questions.forEach { q ->
                    SampleData.updateQuestion(q)
                }
                showJsonImportDialog = false
            }
        )
    }
}

@Composable
private fun MultilingualMcqEditorDialog(
    exam: UnifiedExamConfig,
    initialQuestion: Question?,
    existingQuestions: List<Question>,
    onDismiss: () -> Unit,
    onSave: (Question) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var isAutoTranslating by remember { mutableStateOf(false) }
    val supportedLangs = remember(exam) {
        MultilingualExamManager.getSupportedLanguagesForExam(exam.examId)
    }
    var activeEditLang by remember { mutableStateOf(supportedLangs.first().code) }
    var previewLang by remember { mutableStateOf(supportedLangs.first().code) }

    var questionId by remember {
        mutableStateOf(initialQuestion?.id ?: "${exam.examId}_${System.currentTimeMillis() % 100000}")
    }
    var subjectId by remember { mutableStateOf(initialQuestion?.subjectId ?: "GENERAL_KNOWLEDGE") }
    var topicId by remember { mutableStateOf(initialQuestion?.topicId ?: "GENERAL") }
    var difficulty by remember { mutableStateOf(initialQuestion?.difficulty ?: "MEDIUM") }
    var correctOption by remember { mutableStateOf(initialQuestion?.correctOption ?: "A") }
    var masterVerified by remember { mutableStateOf(initialQuestion?.isVerified ?: false) }

    val localizedDrafts = remember(initialQuestion, supportedLangs) {
        mutableStateMapOf<String, LocalizedQuestionContent>().apply {
            supportedLangs.forEach { l ->
                val existing = initialQuestion?.languages?.get(l.code)
                put(
                    l.code,
                    existing ?: if (l.code == "en" && initialQuestion != null) {
                        LocalizedQuestionContent(
                            question = initialQuestion.questionText,
                            options = initialQuestion.options,
                            explanation = initialQuestion.explanation.orEmpty(),
                            isVerified = initialQuestion.isVerified
                        )
                    } else {
                        LocalizedQuestionContent()
                    }
                )
            }
        }
    }

    val currentDraft = localizedDrafts[activeEditLang] ?: LocalizedQuestionContent()
    val candidateQuestion = remember(
        questionId, subjectId, topicId, difficulty, correctOption, masterVerified,
        localizedDrafts.toMap()
    ) {
        val enContent = localizedDrafts["en"] ?: localizedDrafts.values.firstOrNull() ?: LocalizedQuestionContent()
        (initialQuestion ?: Question(
            id = questionId.trim(),
            appId = exam.examId,
            subjectId = subjectId.trim(),
            unitId = topicId.trim(),
            topicId = topicId.trim(),
            questionText = enContent.question,
            options = enContent.options,
            correctOption = correctOption,
            explanation = enContent.explanation
        )).copy(
            id = questionId.trim(),
            appId = exam.examId,
            subjectId = subjectId.trim(),
            unitId = topicId.trim(),
            topicId = topicId.trim(),
            difficulty = difficulty,
            correctOption = correctOption,
            questionText = enContent.question,
            options = enContent.options,
            explanation = enContent.explanation,
            languages = localizedDrafts.toMap(),
            isVerified = masterVerified
        )
    }

    val validation = remember(candidateQuestion, exam, existingQuestions) {
        MultilingualExamManager.validateQuestion(candidateQuestion, exam, existingQuestions)
    }
    val previewResolved = remember(candidateQuestion, previewLang) {
        MultilingualExamManager.resolveLocalizedMcq(candidateQuestion, previewLang)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Text(
                text = if (initialQuestion == null) "New Multilingual MCQ" else "Edit ${initialQuestion.id}",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 16.sp
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = questionId,
                    onValueChange = { if (initialQuestion == null) questionId = it },
                    label = { Text("Shared Question ID") },
                    enabled = initialQuestion == null,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = subjectId,
                        onValueChange = { subjectId = it },
                        label = { Text("Subject") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = topicId,
                        onValueChange = { topicId = it },
                        label = { Text("Topic") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                // Shared Correct Option & Master Verification
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("Correct:", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    listOf("A", "B", "C", "D").forEach { opt ->
                        FilterChip(
                            selected = correctOption == opt,
                            onClick = { correctOption = opt },
                            label = { Text(opt, fontSize = 11.sp) }
                        )
                    }
                }

                // Language Editor Switcher
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Edit Version:", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    InstantLanguageSwitcher(
                        supportedLanguages = supportedLangs,
                        selectedLanguageCode = activeEditLang,
                        compact = true,
                        onLanguageSelected = { activeEditLang = it }
                    )
                }

                val activeLangMeta = SupportedLanguageCatalog.findByCode(activeEditLang)
                if (activeEditLang != "en") {
                    OutlinedButton(
                        onClick = {
                            if (!isAutoTranslating) {
                                val enSource = localizedDrafts["en"] ?: LocalizedQuestionContent()
                                if (enSource.question.isBlank()) {
                                    Toast.makeText(context, "Enter English question first to auto-translate.", Toast.LENGTH_SHORT).show()
                                } else {
                                    isAutoTranslating = true
                                    coroutineScope.launch {
                                        val translated = EducationalTranslationEngine.generateAutoTranslationAsync(enSource, activeEditLang)
                                        localizedDrafts[activeEditLang] = translated
                                        isAutoTranslating = false
                                        Toast.makeText(
                                            context,
                                            "Auto-translated into ${activeLangMeta.nativeLabel}!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            }
                        },
                        enabled = !isAutoTranslating,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_mcq_editor_auto_translate_btn")
                    ) {
                        if (isAutoTranslating) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(14.dp))
                        } else {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isAutoTranslating) {
                                "Auto-Translating to ${activeLangMeta.englishName}..."
                            } else {
                                "Auto-Translate from English → ${activeLangMeta.nativeLabel}"
                            },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                OutlinedTextField(
                    value = currentDraft.question,
                    onValueChange = { text ->
                        localizedDrafts[activeEditLang] = currentDraft.copy(question = text)
                    },
                    label = { Text("Question (${activeLangMeta.nativeLabel})") },
                    modifier = Modifier.fillMaxWidth()
                )

                listOf("A", "B", "C", "D").forEach { key ->
                    OutlinedTextField(
                        value = currentDraft.options[key].orEmpty(),
                        onValueChange = { text ->
                            val updatedOpts = currentDraft.options.toMutableMap().apply { put(key, text) }
                            localizedDrafts[activeEditLang] = currentDraft.copy(options = updatedOpts)
                        },
                        label = { Text("Option $key (${activeLangMeta.nativeLabel})") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                OutlinedTextField(
                    value = currentDraft.explanation,
                    onValueChange = { text ->
                        localizedDrafts[activeEditLang] = currentDraft.copy(explanation = text)
                    },
                    label = { Text("Explanation (${activeLangMeta.nativeLabel})") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = currentDraft.isVerified,
                        onCheckedChange = { checked ->
                            localizedDrafts[activeEditLang] = currentDraft.copy(isVerified = checked)
                        }
                    )
                    Text("${activeLangMeta.englishName} text verified by reviewer", fontSize = 12.sp)
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = masterVerified,
                        onCheckedChange = { masterVerified = it }
                    )
                    Text("Master MCQ verified for publication", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }

                // Validation Status Summary
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (validation.isPublishable) Color(0xFFECFDF5) else Color(0xFFFFFBEB),
                    border = BorderStroke(
                        1.dp,
                        if (validation.isPublishable) Color(0xFFA7F3D0) else Color(0xFFFDE68A)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = validation.languageStatuses.joinToString("  •  ") { it.badgeText },
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (validation.isPublishable) Color(0xFF065F46) else Color(0xFF92400E)
                        )
                        if (validation.issues.isNotEmpty()) {
                            Text(
                                text = validation.issues.joinToString("\n"),
                                fontSize = 10.5.sp,
                                color = Color(0xFF991B1B)
                            )
                        }
                    }
                }

                // Live Dual-Language Preview
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Live Student Preview", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF334155))
                            InstantLanguageSwitcher(
                                supportedLanguages = supportedLangs,
                                selectedLanguageCode = previewLang,
                                compact = true,
                                onLanguageSelected = { previewLang = it }
                            )
                        }
                        Text(
                            text = previewResolved.questionText.ifBlank { "(Empty question)" },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A)
                        )
                        listOf("A", "B", "C", "D").forEach { k ->
                            Text(
                                text = "$k) ${previewResolved.options[k].orEmpty().ifBlank { "—" }}",
                                fontSize = 11.5.sp,
                                color = if (k == correctOption) Color(0xFF15803D) else Color(0xFF475569)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = { onSave(candidateQuestion.copy(status = "draft")) }
                ) {
                    Text("Save Draft", fontSize = 12.sp)
                }
                Button(
                    onClick = {
                        if (!validation.isPublishable) {
                            Toast.makeText(
                                context,
                                "Publish blocked: complete and verify all required languages first.",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            onSave(candidateQuestion.copy(status = "published"))
                        }
                    },
                    enabled = validation.isPublishable,
                    modifier = Modifier.testTag("admin_publish_mcq_btn")
                ) {
                    Text("Publish", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun MultilingualJsonImportDialog(
    exam: UnifiedExamConfig,
    existingQuestions: List<Question>,
    onDismiss: () -> Unit,
    onImported: (List<Question>) -> Unit
) {
    val context = LocalContext.current
    var rawJson by remember { mutableStateOf("") }
    var summaryText by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = { Text("Import Multilingual MCQ JSON", fontWeight = FontWeight.ExtraBold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Paste JSON matching shared question_id + languages map schema. Incomplete or unverified items are automatically held in Draft status.",
                    fontSize = 11.5.sp,
                    color = Color(0xFF475569)
                )
                OutlinedTextField(
                    value = rawJson,
                    onValueChange = { rawJson = it },
                    label = { Text("Multilingual JSON Array or Object") },
                    minLines = 6,
                    maxLines = 10,
                    modifier = Modifier.fillMaxWidth()
                )
                summaryText?.let {
                    Text(it, fontSize = 11.5.sp, color = Color(0xFF065F46), fontWeight = FontWeight.SemiBold)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val result = MultilingualExamManager.importQuestionsFromMultilingualJson(
                        jsonString = rawJson,
                        examConfig = exam,
                        existingQuestions = existingQuestions
                    )
                    if (result.parseErrors.isNotEmpty() && result.importedQuestions.isEmpty()) {
                        summaryText = result.parseErrors.joinToString("\n")
                    } else {
                        Toast.makeText(
                            context,
                            "Imported ${result.importedQuestions.size} MCQs (${result.blockedFromPublishCount} held as draft, ${result.duplicateQuestionIds.size} duplicates flagged)",
                            Toast.LENGTH_LONG
                        ).show()
                        onImported(result.importedQuestions)
                    }
                }
            ) { Text("Validate & Import") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
