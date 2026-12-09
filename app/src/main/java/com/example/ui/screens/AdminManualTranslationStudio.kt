package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.LocalizedQuestionContent
import com.example.model.Question
import com.example.model.SupportedLanguageCatalog
import com.example.util.EducationalTranslationEngine
import com.example.util.MultilingualExamManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Dedicated Admin Panel for Manual & Automatic MCQ Translations:
 * - English is the primary language across all apps; each app's mother tongue is secondary.
 * - Uploaded English MCQs are automatically translated into the app's mother tongue.
 * - Admins can auto-translate missing content, manually edit any translation, and verify entries.
 * - All edits and auto-translations are persisted to Room and synchronized to Firestore.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminManualTranslationStudio() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val exams by MultilingualExamManager.unifiedExams.collectAsState()
    var selectedExamId by remember { mutableStateOf(exams.firstOrNull()?.examId ?: "APPSC_GROUP_2") }
    val selectedExam = remember(exams, selectedExamId) {
        exams.firstOrNull { it.examId == selectedExamId } ?: exams.first()
    }

    val targetLangCode = remember(selectedExam) {
        MultilingualExamManager.getSecondaryLanguageForExam(selectedExam.examId)
    }
    val targetLangInfo = remember(targetLangCode) {
        SupportedLanguageCatalog.findByCode(targetLangCode)
    }

    var filterStatus by remember { mutableStateOf("ALL") } // "PENDING", "VERIFIED", "ALL"
    var searchQuery by remember { mutableStateOf("") }
    var reviewingQuestion by remember { mutableStateOf<Question?>(null) }
    var showBatchConfirmDialog by remember { mutableStateOf(false) }
    var isAutoTranslatingBatch by remember { mutableStateOf(false) }
    var batchProgressText by remember { mutableStateOf<String?>(null) }
    var translatingQuestionId by remember { mutableStateOf<String?>(null) }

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

    val summary = remember(examQuestions, targetLangCode) {
        MultilingualExamManager.getTranslationVerificationSummary(selectedExam.examId, examQuestions)
    }

    val filteredQuestions = remember(examQuestions, targetLangCode, filterStatus, searchQuery) {
        examQuestions.filter { q ->
            val langContent = q.languages[targetLangCode]
            val isVerified = langContent != null && langContent.isVerified
            val statusMatches = when (filterStatus) {
                "PENDING" -> !isVerified
                "VERIFIED" -> isVerified
                else -> true
            }
            val query = searchQuery.trim().lowercase(Locale.ROOT)
            val searchMatches = query.isBlank() ||
                q.id.lowercase(Locale.ROOT).contains(query) ||
                q.questionText.lowercase(Locale.ROOT).contains(query) ||
                (langContent?.question?.lowercase(Locale.ROOT)?.contains(query) == true)

            statusMatches && searchMatches
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(bottom = 32.dp)
    ) {
        // 1. Exam Selector & Target Language Header
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "Manual Translation & Verification Studio",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0F172A)
                            )
                            Text(
                                text = "English → ${targetLangInfo.englishName} (${targetLangInfo.nativeLabel})",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF2563EB)
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFEFF6FF),
                            border = BorderStroke(1.dp, Color(0xFFBFDBFE))
                        ) {
                            Text(
                                text = "English Primary • Auto + Manual",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF1D4ED8),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // Exam selector chips
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(exams, key = { it.examId }) { exam ->
                            FilterChip(
                                selected = exam.examId == selectedExam.examId,
                                onClick = { selectedExamId = exam.examId },
                                label = { Text(exam.shortName, fontSize = 11.5.sp) }
                            )
                        }
                    }

                    // Statistics Cards
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFFFFBEB),
                            border = BorderStroke(1.dp, Color(0xFFFDE68A)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Needs Review", fontSize = 10.5.sp, color = Color(0xFF92400E), fontWeight = FontWeight.Bold)
                                Text("${summary.pendingVerificationCount}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFFB45309))
                                Text("Auto / Draft", fontSize = 9.5.sp, color = Color(0xFFB45309))
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFECFDF5),
                            border = BorderStroke(1.dp, Color(0xFFA7F3D0)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Verified", fontSize = 10.5.sp, color = Color(0xFF065F46), fontWeight = FontWeight.Bold)
                                Text("${summary.verifiedCount}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF047857))
                                Text("Admin approved", fontSize = 9.5.sp, color = Color(0xFF047857))
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color(0xFFF8FAFC),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Text("Total MCQs", fontSize = 10.5.sp, color = Color(0xFF475569), fontWeight = FontWeight.Bold)
                                Text("${summary.totalCount}", fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF1E293B))
                                Text("In catalog", fontSize = 9.5.sp, color = Color(0xFF64748B))
                            }
                        }
                    }

                    // Information alert about bilingual sync
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFF1F5F9),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Default.Translate, contentDescription = null, tint = Color(0xFF2563EB), modifier = Modifier.size(18.dp))
                            Text(
                                text = "English is the primary language. Uploaded English MCQs auto-translate into ${targetLangInfo.englishName} (${targetLangInfo.nativeLabel}). Use Auto-Translate Missing or manually edit & sync any question below.",
                                fontSize = 11.5.sp,
                                color = Color(0xFF334155),
                                lineHeight = 16.sp
                            )
                        }
                    }
                }
            }
        }

        // 2. Filter, Auto-Translate & Search Controls
        item {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = filterStatus == "ALL",
                            onClick = { filterStatus = "ALL" },
                            label = { Text("All (${summary.totalCount})", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = filterStatus == "PENDING",
                            onClick = { filterStatus = "PENDING" },
                            label = { Text("Pending (${summary.pendingVerificationCount})", fontSize = 11.sp) }
                        )
                        FilterChip(
                            selected = filterStatus == "VERIFIED",
                            onClick = { filterStatus = "VERIFIED" },
                            label = { Text("Verified (${summary.verifiedCount})", fontSize = 11.sp) }
                        )
                    }

                    // Action Buttons Row: Auto-Translate Missing + Verify All
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                if (!isAutoTranslatingBatch && examQuestions.isNotEmpty()) {
                                    isAutoTranslatingBatch = true
                                    batchProgressText = "Starting auto-translation..."
                                    coroutineScope.launch {
                                        val translatedCount = MultilingualExamManager.autoTranslateMissingQuestionsForExam(
                                            examIdOrAppId = selectedExam.examId,
                                            questions = examQuestions,
                                            includeUntranslatedEnglish = true,
                                            onProgress = { done, total ->
                                                batchProgressText = "Translating $done / $total to ${targetLangInfo.englishName}..."
                                            }
                                        )
                                        isAutoTranslatingBatch = false
                                        batchProgressText = null
                                        Toast.makeText(
                                            context,
                                            if (translatedCount > 0) {
                                                "Auto-translated & synced $translatedCount MCQs into ${targetLangInfo.nativeLabel}!"
                                            } else {
                                                "All MCQs already have ${targetLangInfo.englishName} translations."
                                            },
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                }
                            },
                            enabled = !isAutoTranslatingBatch && examQuestions.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_auto_translate_missing_btn")
                        ) {
                            if (isAutoTranslatingBatch) {
                                CircularProgressIndicator(
                                    color = Color.White,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(14.dp)
                                )
                            } else {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(15.dp))
                            }
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = batchProgressText ?: "Auto-Translate Missing",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (summary.pendingVerificationCount > 0) {
                            Button(
                                onClick = { showBatchConfirmDialog = true },
                                enabled = !isAutoTranslatingBatch,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("admin_batch_verify_translations_btn")
                            ) {
                                Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Verify All (${summary.pendingVerificationCount})", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search by ID or question text...", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (searchQuery.isNotBlank()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // 3. Question Cards List
        if (filteredQuestions.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(36.dp))
                        Text(
                            text = if (filterStatus == "PENDING") {
                                "All translations in ${targetLangInfo.englishName} are verified! No pending reviews."
                            } else {
                                "No questions found matching your filter criteria."
                            },
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF475569)
                        )
                    }
                }
            }
        } else {
            items(filteredQuestions, key = { it.id }) { question ->
                val targetLangContent = question.languages[targetLangCode]
                val isVerified = targetLangContent != null && targetLangContent.isVerified

                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(
                        1.dp,
                        if (isVerified) Color(0xFFA7F3D0) else Color(0xFFFDE68A)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("translation_item_${question.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Header row with ID & Status Badge
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFFF1F5F9)
                                ) {
                                    Text(
                                        text = question.id,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF334155),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (question.subjectId.isNotBlank()) {
                                    Text(
                                        text = "• ${question.subjectId}",
                                        fontSize = 11.sp,
                                        color = Color(0xFF64748B)
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isVerified) Color(0xFFECFDF5) else Color(0xFFFFFBEB),
                                border = BorderStroke(
                                    1.dp,
                                    if (isVerified) Color(0xFFA7F3D0) else Color(0xFFFDE68A)
                                )
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(6.dp)
                                            .clip(CircleShape)
                                            .background(if (isVerified) Color(0xFF10B981) else Color(0xFFF59E0B))
                                    )
                                    Text(
                                        text = if (isVerified) "Verified" else "Auto / Draft",
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isVerified) Color(0xFF065F46) else Color(0xFF92400E)
                                    )
                                }
                            }
                        }

                        // English Text Snippet
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("English (Primary):", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF64748B))
                            Text(
                                text = question.questionText.ifBlank { "(No English text)" },
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF1E293B),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // Target Language Text Snippet
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${targetLangInfo.nativeLabel} Translation:", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2563EB))
                            Text(
                                text = targetLangContent?.question?.ifBlank { "(No translation drafted yet)" }
                                    ?: "(No translation drafted yet)",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (targetLangContent?.question.isNullOrBlank()) Color(0xFF94A3B8) else Color(0xFF0F172A),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        HorizontalDivider(color = Color(0xFFF1F5F9))

                        // Action Buttons Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { reviewingQuestion = question },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("admin_review_translation_btn_${question.id}")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }

                            val isThisTranslating = translatingQuestionId == question.id
                            OutlinedButton(
                                onClick = {
                                    if (translatingQuestionId == null) {
                                        translatingQuestionId = question.id
                                        coroutineScope.launch {
                                            val updated = MultilingualExamManager.autoTranslateQuestionAndSave(
                                                question = question,
                                                targetLangCode = targetLangCode,
                                                markVerified = false
                                            )
                                            translatingQuestionId = null
                                            val translatedText = updated.languages[targetLangCode]?.question
                                            Toast.makeText(
                                                context,
                                                if (!translatedText.isNullOrBlank()) {
                                                    "Auto-translated & synced to ${targetLangInfo.nativeLabel}!"
                                                } else {
                                                    "Could not auto-translate this question."
                                                },
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    }
                                },
                                enabled = translatingQuestionId == null,
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("admin_auto_translate_single_btn_${question.id}")
                            ) {
                                if (isThisTranslating) {
                                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                                } else {
                                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Auto", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            if (!isVerified) {
                                Button(
                                    onClick = {
                                        MultilingualExamManager.verifyTranslationForQuestion(
                                            questionId = question.id,
                                            languageCode = targetLangCode,
                                            verified = true
                                        )
                                        Toast.makeText(
                                            context,
                                            "${targetLangInfo.nativeLabel} translation verified & synced!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("admin_verify_single_btn_${question.id}")
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Verify", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                TextButton(
                                    onClick = {
                                        MultilingualExamManager.verifyTranslationForQuestion(
                                            questionId = question.id,
                                            languageCode = targetLangCode,
                                            verified = false
                                        )
                                        Toast.makeText(
                                            context,
                                            "Marked as draft for re-review",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                ) {
                                    Text("Unverify", fontSize = 11.sp, color = Color(0xFFB45309))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Side-by-side Bilingual Review & Manual Editing Dialog
    reviewingQuestion?.let { q ->
        AdminTranslationReviewDialog(
            question = q,
            targetLangCode = targetLangCode,
            onDismiss = { reviewingQuestion = null },
            onSave = { updatedContent, markVerified ->
                MultilingualExamManager.verifyTranslationForQuestion(
                    questionId = q.id,
                    languageCode = targetLangCode,
                    verified = markVerified,
                    updatedContent = updatedContent
                )
                Toast.makeText(
                    context,
                    if (markVerified) {
                        "${targetLangInfo.nativeLabel} translation verified & live for students!"
                    } else {
                        "Draft saved (awaiting verification, hidden from students)."
                    },
                    Toast.LENGTH_SHORT
                ).show()
                reviewingQuestion = null
            }
        )
    }

    // Batch Verification Confirmation Dialog
    if (showBatchConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showBatchConfirmDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Verify All Translations in ${targetLangInfo.nativeLabel}?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            },
            text = {
                Text(
                    text = "This will mark all ${summary.pendingVerificationCount} pending questions as verified by Admin. They will immediately become readable in ${targetLangInfo.nativeLabel} for students across all screens.",
                    fontSize = 12.5.sp,
                    color = Color(0xFF334155)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val verifiedCount = MultilingualExamManager.batchVerifyTranslations(
                            questionIds = filteredQuestions.map { it.id },
                            languageCode = targetLangCode
                        )
                        Toast.makeText(
                            context,
                            "Successfully verified $verifiedCount questions in ${targetLangInfo.nativeLabel}!",
                            Toast.LENGTH_LONG
                        ).show()
                        showBatchConfirmDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                ) {
                    Text("Verify All (${summary.pendingVerificationCount})")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showBatchConfirmDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

/**
 * Detailed Side-by-Side Bilingual Review & Manual Editor Dialog.
 */
@Composable
fun AdminTranslationReviewDialog(
    question: Question,
    targetLangCode: String,
    onDismiss: () -> Unit,
    onSave: (LocalizedQuestionContent, Boolean) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val targetLangInfo = remember(targetLangCode) {
        SupportedLanguageCatalog.findByCode(targetLangCode)
    }

    val existingTarget = remember(question, targetLangCode) {
        question.languages[targetLangCode] ?: LocalizedQuestionContent()
    }

    var draftQuestionText by remember { mutableStateOf(existingTarget.question) }
    var draftOptionA by remember { mutableStateOf(existingTarget.options["A"].orEmpty()) }
    var draftOptionB by remember { mutableStateOf(existingTarget.options["B"].orEmpty()) }
    var draftOptionC by remember { mutableStateOf(existingTarget.options["C"].orEmpty()) }
    var draftOptionD by remember { mutableStateOf(existingTarget.options["D"].orEmpty()) }
    var draftExplanation by remember { mutableStateOf(existingTarget.explanation) }
    var isVerifiedState by remember { mutableStateOf(existingTarget.isVerified) }
    var isAutoTranslating by remember { mutableStateOf(false) }

    // If the target draft is completely empty, run async auto-translation into the mother tongue
    LaunchedEffect(question.id, targetLangCode) {
        if (draftQuestionText.isBlank()) {
            isAutoTranslating = true
            val enContent = question.languages["en"] ?: LocalizedQuestionContent(
                question = question.questionText,
                options = question.options,
                explanation = question.explanation.orEmpty()
            )
            val draft = EducationalTranslationEngine.generateAutoTranslationAsync(enContent, targetLangCode)
            draftQuestionText = draft.question
            draftOptionA = draft.options["A"].orEmpty()
            draftOptionB = draft.options["B"].orEmpty()
            draftOptionC = draft.options["C"].orEmpty()
            draftOptionD = draft.options["D"].orEmpty()
            draftExplanation = draft.explanation
            isAutoTranslating = false
        }
    }

    fun buildCurrentDraft(verifiedFlag: Boolean): LocalizedQuestionContent {
        return LocalizedQuestionContent(
            question = draftQuestionText.trim(),
            options = mapOf(
                "A" to draftOptionA.trim(),
                "B" to draftOptionB.trim(),
                "C" to draftOptionC.trim(),
                "D" to draftOptionD.trim()
            ),
            explanation = draftExplanation.trim(),
            isVerified = verifiedFlag,
            updatedAt = System.currentTimeMillis()
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Color.White,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Review & Translate MCQ",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
                    )
                    Text(
                        text = "Question ID: ${question.id}",
                        fontSize = 11.5.sp,
                        color = Color(0xFF64748B)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isVerifiedState) Color(0xFFECFDF5) else Color(0xFFFFFBEB),
                    border = BorderStroke(1.dp, if (isVerifiedState) Color(0xFFA7F3D0) else Color(0xFFFDE68A))
                ) {
                    Text(
                        text = if (isVerifiedState) "Verified" else "Pending Review",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (isVerifiedState) Color(0xFF065F46) else Color(0xFF92400E),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 500.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Section 1: Original English Reference Card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Original English Reference:", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF475569))
                            Text("Correct: Option ${question.correctOption}", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = Color(0xFF16A34A))
                        }
                        Text(
                            text = question.questionText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF0F172A)
                        )
                        listOf("A", "B", "C", "D").forEach { optKey ->
                            val text = question.options[optKey].orEmpty()
                            if (text.isNotBlank()) {
                                Text(
                                    text = "$optKey) $text",
                                    fontSize = 11.5.sp,
                                    color = if (optKey.equals(question.correctOption, ignoreCase = true)) Color(0xFF15803D) else Color(0xFF334155),
                                    fontWeight = if (optKey.equals(question.correctOption, ignoreCase = true)) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                        if (!question.explanation.isNullOrBlank()) {
                            Text(
                                text = "Explanation: ${question.explanation}",
                                fontSize = 11.sp,
                                color = Color(0xFF64748B)
                            )
                        }
                    }
                }

                // Section 2: Auto-Translate Draft Helper Button
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Manual ${targetLangInfo.nativeLabel} Translation Fields:",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF1E293B)
                    )
                    OutlinedButton(
                        onClick = {
                            if (!isAutoTranslating) {
                                isAutoTranslating = true
                                coroutineScope.launch {
                                    val enContent = question.languages["en"] ?: LocalizedQuestionContent(
                                        question = question.questionText,
                                        options = question.options,
                                        explanation = question.explanation.orEmpty()
                                    )
                                    val draft = EducationalTranslationEngine.generateAutoTranslationAsync(enContent, targetLangCode)
                                    draftQuestionText = draft.question
                                    draftOptionA = draft.options["A"].orEmpty()
                                    draftOptionB = draft.options["B"].orEmpty()
                                    draftOptionC = draft.options["C"].orEmpty()
                                    draftOptionD = draft.options["D"].orEmpty()
                                    draftExplanation = draft.explanation
                                    isAutoTranslating = false
                                }
                            }
                        },
                        enabled = !isAutoTranslating,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.testTag("admin_dialog_auto_translate_btn")
                    ) {
                        if (isAutoTranslating) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(13.dp))
                        } else {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isAutoTranslating) "Translating..." else "Auto-Translate", fontSize = 10.5.sp)
                    }
                }

                // Question Text in Target Language
                OutlinedTextField(
                    value = draftQuestionText,
                    onValueChange = { draftQuestionText = it },
                    label = { Text("Question in ${targetLangInfo.nativeLabel}") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_draft_question_input")
                )

                // Options A, B, C, D in Target Language
                OutlinedTextField(
                    value = draftOptionA,
                    onValueChange = { draftOptionA = it },
                    label = { Text("Option A (${targetLangInfo.nativeLabel})") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_draft_optA_input")
                )

                OutlinedTextField(
                    value = draftOptionB,
                    onValueChange = { draftOptionB = it },
                    label = { Text("Option B (${targetLangInfo.nativeLabel})") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_draft_optB_input")
                )

                OutlinedTextField(
                    value = draftOptionC,
                    onValueChange = { draftOptionC = it },
                    label = { Text("Option C (${targetLangInfo.nativeLabel})") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_draft_optC_input")
                )

                OutlinedTextField(
                    value = draftOptionD,
                    onValueChange = { draftOptionD = it },
                    label = { Text("Option D (${targetLangInfo.nativeLabel})") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_draft_optD_input")
                )

                OutlinedTextField(
                    value = draftExplanation,
                    onValueChange = { draftExplanation = it },
                    label = { Text("Explanation in ${targetLangInfo.nativeLabel}") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_draft_explanation_input")
                )

                // Editorial Verification Checkbox
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = isVerifiedState,
                            onCheckedChange = { isVerifiedState = it },
                            modifier = Modifier.testTag("admin_verify_checkbox")
                        )
                        Column {
                            Text(
                                text = "Admin Verification Confirmed",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A)
                            )
                            Text(
                                text = "Checked: Marked as Admin-verified.\nUnchecked: Saved as editable translation draft.",
                                fontSize = 10.5.sp,
                                color = Color(0xFF64748B),
                                lineHeight = 14.sp
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSave(buildCurrentDraft(true), true)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("admin_confirm_verify_and_publish_btn")
            ) {
                Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save & Verify")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
                OutlinedButton(
                    onClick = {
                        onSave(buildCurrentDraft(false), false)
                    },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("admin_save_draft_unverified_btn")
                ) {
                    Text("Save Draft")
                }
            }
        }
    )
}
