package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.SampleData
import com.example.model.LocalizedQuestionContent
import com.example.model.Question
import com.example.model.SupportedLanguageCatalog
import com.example.model.TranslationWorkflowStatus
import com.example.model.isRtlLanguage
import com.example.ui.theme.UrduNastaliqFontFamily
import com.example.ui.theme.applyLanguageTypography
import com.example.util.EducationalTranslationEngine
import com.example.util.MultilingualExamManager
import com.example.util.TenantAuthManager
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Unified, mobile-first & desktop-responsive Translation Studio:
 * - Compact single-header controls (Exam picker, Mother Tongue / Urdu target toggle, inline filter counts)
 * - Supports English (Primary), State Mother Tongue, and RTL Urdu ("ur")
 * - Mobile (< 720dp): compact card list + full-screen workspace editor with Prev/Next navigation
 * - Tablet/Desktop (>= 720dp): 2-pane split list + live workspace editor side-by-side
 */
@Composable
fun AdminManualTranslationStudio(
    onOpenMcqManager: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val exams by MultilingualExamManager.unifiedExams.collectAsState()
    var selectedExamId by remember { mutableStateOf(exams.firstOrNull()?.examId ?: "APPSC_GROUP_2") }
    val selectedExam = remember(exams, selectedExamId) {
        exams.firstOrNull { it.examId == selectedExamId } ?: exams.first()
    }

    val motherLangCode = remember(selectedExam) {
        MultilingualExamManager.getSecondaryLanguageForExam(selectedExam.examId)
    }
    var activeTargetLang by remember(motherLangCode) { mutableStateOf(motherLangCode) }
    val targetLangInfo = remember(activeTargetLang) {
        SupportedLanguageCatalog.findByCode(activeTargetLang)
    }
    val motherLangInfo = remember(motherLangCode) {
        SupportedLanguageCatalog.findByCode(motherLangCode)
    }

    var filterStatus by remember { mutableStateOf("ALL") } // "ALL", "PENDING", "VERIFIED", "REJECTED", "FAILED"
    var searchQuery by remember { mutableStateOf("") }
    var examDropdownExpanded by remember { mutableStateOf(false) }

    var selectedQuestionId by remember { mutableStateOf<String?>(null) }
    var openMobileEditor by remember { mutableStateOf(false) }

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
            val normLower = TenantAuthManager.normalizeInternalAppId(q.appId).lowercase(Locale.ROOT)
            appLower in validIds ||
                normLower in validIds ||
                MultilingualExamManager.resolveUnifiedExamIdForApp(q.appId)
                    .equals(selectedExam.examId, ignoreCase = true)
        }
    }

    val summary = remember(examQuestions, activeTargetLang) {
        MultilingualExamManager.getTranslationVerificationSummary(
            examIdOrAppId = selectedExam.examId,
            questions = examQuestions,
            targetLangCode = activeTargetLang
        )
    }

    val filteredQuestions = remember(examQuestions, activeTargetLang, filterStatus, searchQuery) {
        examQuestions.filter { q ->
            val langContent = q.languages[activeTargetLang]
            val workflowStatus = langContent?.resolvedStatus() ?: TranslationWorkflowStatus.PENDING
            val statusMatches = when (filterStatus) {
                "PENDING" -> workflowStatus == TranslationWorkflowStatus.PENDING
                "VERIFIED" -> workflowStatus == TranslationWorkflowStatus.APPROVED
                "REJECTED" -> workflowStatus == TranslationWorkflowStatus.REJECTED
                "FAILED" -> workflowStatus == TranslationWorkflowStatus.FAILED
                else -> true
            }
            val query = searchQuery.trim().lowercase(Locale.ROOT)
            val searchMatches = query.isBlank() ||
                q.id.lowercase(Locale.ROOT).contains(query) ||
                q.subjectId.lowercase(Locale.ROOT).contains(query) ||
                q.questionText.lowercase(Locale.ROOT).contains(query) ||
                (langContent?.question?.lowercase(Locale.ROOT)?.contains(query) == true)

            statusMatches && searchMatches
        }
    }

    val selectedIndex = remember(filteredQuestions, selectedQuestionId) {
        val idx = filteredQuestions.indexOfFirst { it.id == selectedQuestionId }
        if (idx >= 0) idx else if (filteredQuestions.isNotEmpty()) 0 else -1
    }
    val activeDesktopQuestion = filteredQuestions.getOrNull(selectedIndex)
    val mobileEditingQuestion = remember(allQuestions, selectedQuestionId, openMobileEditor) {
        if (!openMobileEditor) null
        else allQuestions.firstOrNull { it.id == selectedQuestionId }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isSplitDesktop = maxWidth >= 720.dp

        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // COMPACT UNIFIED CONTROL BAR
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Row 1: Exam Picker Dropdown + Target Language Switcher (Mother Tongue vs Urdu)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(modifier = Modifier.weight(1f)) {
                            Surface(
                                onClick = { examDropdownExpanded = true },
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFFF8FAFC),
                                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = selectedExam.shortName,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = Color(0xFF0F172A),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "Target: ${targetLangInfo.englishName} (${targetLangInfo.nativeLabel})",
                                            fontSize = 10.sp,
                                            color = Color(0xFF2563EB),
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.Default.ArrowDropDown,
                                        contentDescription = "Select Exam",
                                        tint = Color(0xFF475569),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            DropdownMenu(
                                expanded = examDropdownExpanded,
                                onDismissRequest = { examDropdownExpanded = false }
                            ) {
                                exams.forEach { exam ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = "${exam.name} (${exam.examId})",
                                                fontSize = 12.5.sp,
                                                fontWeight = if (exam.examId == selectedExam.examId) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            selectedExamId = exam.examId
                                            selectedQuestionId = null
                                            examDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }

                        // Target Language Switcher (Mother Tongue / Urdu)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xFFF1F5F9),
                            border = BorderStroke(1.dp, Color(0xFFE2E8F0))
                        ) {
                            Row(
                                modifier = Modifier.padding(2.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                listOf(
                                    motherLangCode to motherLangInfo.nativeLabel,
                                    "ur" to "اردو"
                                ).distinctBy { it.first }.forEach { (code, label) ->
                                    val selected = activeTargetLang == code
                                    Surface(
                                        onClick = { activeTargetLang = code },
                                        shape = RoundedCornerShape(8.dp),
                                        color = if (selected) Color(0xFF2563EB) else Color.Transparent,
                                        modifier = Modifier.testTag("studio_target_lang_$code")
                                    ) {
                                        Text(
                                            text = label,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (selected) Color.White else Color(0xFF334155),
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Row 2: Search + Quick Action Buttons (Auto-Translate, Verify All, +MCQ)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search ID, subject, text...", fontSize = 12.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            trailingIcon = {
                                if (searchQuery.isNotBlank()) {
                                    IconButton(
                                        onClick = { searchQuery = "" },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(15.dp))
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            textStyle = LocalTextStyle.current.copy(fontSize = 12.sp),
                            modifier = Modifier.weight(1f)
                        )

                        if (onOpenMcqManager != null) {
                            FilledTonalIconButton(
                                onClick = onOpenMcqManager,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "Manage & Add MCQs", modifier = Modifier.size(18.dp))
                            }
                        }
                    }

                    // Row 3: Combined Filter Count Pills + Progress + Batch Buttons
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StudioStatusFilterChip(
                            label = "All ${summary.totalCount}",
                            selected = filterStatus == "ALL",
                            activeBg = Color(0xFF0F172A),
                            onClick = { filterStatus = "ALL" }
                        )
                        StudioStatusFilterChip(
                            label = "Pending ${summary.pendingVerificationCount}",
                            selected = filterStatus == "PENDING",
                            activeBg = Color(0xFFB45309),
                            onClick = { filterStatus = "PENDING" }
                        )
                        StudioStatusFilterChip(
                            label = "Approved ${summary.verifiedCount}",
                            selected = filterStatus == "VERIFIED",
                            activeBg = Color(0xFF059669),
                            onClick = { filterStatus = "VERIFIED" }
                        )
                        StudioStatusFilterChip(
                            label = "Rejected ${summary.rejectedCount}",
                            selected = filterStatus == "REJECTED",
                            activeBg = Color(0xFFDC2626),
                            onClick = { filterStatus = "REJECTED" }
                        )
                        StudioStatusFilterChip(
                            label = "Failed ${summary.failedCount}",
                            selected = filterStatus == "FAILED",
                            activeBg = Color(0xFF991B1B),
                            onClick = { filterStatus = "FAILED" }
                        )

                        Spacer(modifier = Modifier.width(6.dp))

                        FilledTonalButton(
                            onClick = {
                                if (!isAutoTranslatingBatch && examQuestions.isNotEmpty()) {
                                    isAutoTranslatingBatch = true
                                    batchProgressText = "0/${examQuestions.size}"
                                    coroutineScope.launch {
                                        val translatedCount = MultilingualExamManager.autoTranslateMissingQuestionsForExam(
                                            examIdOrAppId = selectedExam.examId,
                                            questions = examQuestions,
                                            includeUntranslatedEnglish = true,
                                            targetLangCode = activeTargetLang,
                                            onProgress = { done, total ->
                                                batchProgressText = "$done/$total"
                                            }
                                        )
                                        isAutoTranslatingBatch = false
                                        batchProgressText = null
                                        Toast.makeText(
                                            context,
                                            if (translatedCount > 0) {
                                                "Auto-translated $translatedCount MCQs into ${targetLangInfo.nativeLabel}"
                                            } else {
                                                "No untranslated/failed MCQs updated — check Failed tab for diagnostics."
                                            },
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            enabled = !isAutoTranslatingBatch && examQuestions.isNotEmpty(),
                            shape = RoundedCornerShape(9.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                            modifier = Modifier
                                .height(32.dp)
                                .testTag("admin_auto_translate_missing_btn")
                        ) {
                            if (isAutoTranslatingBatch) {
                                com.example.ui.components.PremiumRainbowLoader(
                                    size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                    customDiameter = 16.dp,
                                    showHaloBackdrop = false,
                                    contentDesc = "Auto-translating batch"
                                )
                            } else {
                                Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(13.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = batchProgressText ?: "Auto",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        if (summary.pendingVerificationCount > 0 || summary.failedCount > 0 || summary.rejectedCount > 0) {
                            Button(
                                onClick = { showBatchConfirmDialog = true },
                                enabled = !isAutoTranslatingBatch,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                shape = RoundedCornerShape(9.dp),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .testTag("admin_batch_verify_translations_btn")
                            ) {
                                Icon(Icons.Default.DoneAll, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(3.dp))
                                Text("Verify All", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Slim progress indicator
                    if (summary.totalCount > 0) {
                        LinearProgressIndicator(
                            progress = { (summary.verifiedCount.toFloat() / summary.totalCount.toFloat()).coerceIn(0f, 1f) },
                            color = Color(0xFF059669),
                            trackColor = Color(0xFFE2E8F0),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                    }
                }
            }

            // MAIN WORKSPACE: 2-Pane Split on Tablet/Desktop (>= 720dp) or Single List on Mobile
            if (isSplitDesktop) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Left Pane: Question List
                    Box(modifier = Modifier.weight(0.43f).fillMaxHeight()) {
                        TranslationQuestionListPane(
                            questions = filteredQuestions,
                            activeTargetLang = activeTargetLang,
                            motherLangCode = motherLangCode,
                            filterStatus = filterStatus,
                            targetLangName = targetLangInfo.englishName,
                            selectedQuestionId = activeDesktopQuestion?.id,
                            translatingQuestionId = translatingQuestionId,
                            onSelectOrEdit = { q -> selectedQuestionId = q.id },
                            onAutoTranslate = { q ->
                                if (translatingQuestionId == null) {
                                    translatingQuestionId = q.id
                                    coroutineScope.launch {
                                        val updated = MultilingualExamManager.autoTranslateQuestionAndSave(
                                            question = q,
                                            targetLangCode = activeTargetLang,
                                            markVerified = false
                                        )
                                        translatingQuestionId = null
                                        val ok = !updated.languages[activeTargetLang]?.question.isNullOrBlank()
                                        Toast.makeText(
                                            context,
                                            if (ok) "Drafted ${targetLangInfo.nativeLabel} translation" else "Could not translate.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }
                            },
                            onToggleVerify = { q, verified ->
                                val resultQ = MultilingualExamManager.verifyTranslationForQuestion(
                                    questionId = q.id,
                                    languageCode = activeTargetLang,
                                    verified = verified
                                )
                                val resultEntry = resultQ?.languages?.get(activeTargetLang)
                                val msg = when {
                                    verified && resultEntry?.resolvedStatus() == TranslationWorkflowStatus.FAILED ->
                                        resultEntry.resolvedErrorMessage.ifBlank { "Validation failed for ${targetLangInfo.nativeLabel}" }
                                    verified -> "Approved ${q.id} (${targetLangInfo.nativeLabel})"
                                    else -> "Marked ${q.id} as pending"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        )
                    }

                    // Right Pane: Inline Live Translation & Verification Editor
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.weight(0.57f).fillMaxHeight()
                    ) {
                        if (activeDesktopQuestion != null) {
                            key(activeDesktopQuestion.id, activeTargetLang) {
                                UnifiedTranslationWorkspacePane(
                                    question = activeDesktopQuestion,
                                    motherLangCode = motherLangCode,
                                    initialEditLangCode = activeTargetLang,
                                    currentPosition = selectedIndex + 1,
                                    totalCount = filteredQuestions.size,
                                    hasPrev = selectedIndex > 0,
                                    hasNext = selectedIndex in 0 until filteredQuestions.lastIndex,
                                    onPrev = {
                                        filteredQuestions.getOrNull(selectedIndex - 1)?.let {
                                            selectedQuestionId = it.id
                                        }
                                    },
                                    onNext = {
                                        filteredQuestions.getOrNull(selectedIndex + 1)?.let {
                                            selectedQuestionId = it.id
                                        }
                                    },
                                    onClose = null,
                                    onReject = { langCode, reason ->
                                        MultilingualExamManager.rejectTranslationForQuestion(
                                            questionId = activeDesktopQuestion.id,
                                            languageCode = langCode,
                                            rejectionReason = reason
                                        )
                                        Toast.makeText(context, "Marked translation Rejected.", Toast.LENGTH_SHORT).show()
                                    },
                                    onSave = { langCode, updatedContent, markVerified, advanceNext ->
                                        val resQ = MultilingualExamManager.verifyTranslationForQuestion(
                                            questionId = activeDesktopQuestion.id,
                                            languageCode = langCode,
                                            verified = markVerified,
                                            updatedContent = updatedContent
                                        )
                                        val resEntry = resQ?.languages?.get(langCode)
                                        val approvedOk = !markVerified || resEntry?.resolvedStatus() == TranslationWorkflowStatus.APPROVED
                                        val langLabel = SupportedLanguageCatalog.findByCode(langCode).nativeLabel
                                        Toast.makeText(
                                            context,
                                            if (!approvedOk) resEntry?.resolvedErrorMessage.orEmpty().ifBlank { "Validation failed" }
                                            else if (markVerified) "$langLabel approved & live!"
                                            else "Saved $langLabel draft.",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        if (advanceNext && approvedOk) {
                                            filteredQuestions.getOrNull(selectedIndex + 1)?.let {
                                                selectedQuestionId = it.id
                                            }
                                        }
                                    }
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier.fillMaxSize().padding(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Select any question on the left to review, edit, and verify translations.",
                                    fontSize = 13.sp,
                                    color = Color(0xFF64748B)
                                )
                            }
                        }
                    }
                }
            } else {
                // MOBILE SINGLE-COLUMN LIST
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    TranslationQuestionListPane(
                        questions = filteredQuestions,
                        activeTargetLang = activeTargetLang,
                        motherLangCode = motherLangCode,
                        filterStatus = filterStatus,
                        targetLangName = targetLangInfo.englishName,
                        selectedQuestionId = selectedQuestionId,
                        translatingQuestionId = translatingQuestionId,
                        onSelectOrEdit = { q ->
                            selectedQuestionId = q.id
                            openMobileEditor = true
                        },
                        onAutoTranslate = { q ->
                            if (translatingQuestionId == null) {
                                translatingQuestionId = q.id
                                coroutineScope.launch {
                                    val updated = MultilingualExamManager.autoTranslateQuestionAndSave(
                                        question = q,
                                        targetLangCode = activeTargetLang,
                                        markVerified = false
                                    )
                                    translatingQuestionId = null
                                    val entry = updated.languages[activeTargetLang]
                                    val ok = entry != null && entry.resolvedStatus() != TranslationWorkflowStatus.FAILED
                                    Toast.makeText(
                                        context,
                                        if (ok) "Drafted ${targetLangInfo.nativeLabel} translation" else entry?.resolvedErrorMessage ?: "Could not translate.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        },
                        onToggleVerify = { q, verified ->
                            val resultQ = MultilingualExamManager.verifyTranslationForQuestion(
                                questionId = q.id,
                                languageCode = activeTargetLang,
                                verified = verified
                            )
                            val resultEntry = resultQ?.languages?.get(activeTargetLang)
                            val msg = when {
                                verified && resultEntry?.resolvedStatus() == TranslationWorkflowStatus.FAILED ->
                                    resultEntry.resolvedErrorMessage.ifBlank { "Validation failed for ${targetLangInfo.nativeLabel}" }
                                verified -> "${targetLangInfo.nativeLabel} approved & live!"
                                else -> "Marked as pending"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    )
                }
            }
        }
    }

    // Mobile Full-Screen Translation Workspace Dialog
    if (mobileEditingQuestion != null) {
        val currentIdx = remember(filteredQuestions, mobileEditingQuestion.id) {
            filteredQuestions.indexOfFirst { it.id == mobileEditingQuestion.id }
        }
        Dialog(
            onDismissRequest = { openMobileEditor = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = Color.White
            ) {
                key(mobileEditingQuestion.id, activeTargetLang) {
                    UnifiedTranslationWorkspacePane(
                        question = mobileEditingQuestion,
                        motherLangCode = motherLangCode,
                        initialEditLangCode = activeTargetLang,
                        currentPosition = if (currentIdx >= 0) currentIdx + 1 else 1,
                        totalCount = filteredQuestions.size.coerceAtLeast(1),
                        hasPrev = currentIdx > 0,
                        hasNext = currentIdx in 0 until filteredQuestions.lastIndex,
                        onPrev = {
                            filteredQuestions.getOrNull(currentIdx - 1)?.let {
                                selectedQuestionId = it.id
                            }
                        },
                        onNext = {
                            filteredQuestions.getOrNull(currentIdx + 1)?.let {
                                selectedQuestionId = it.id
                            }
                        },
                        onClose = { openMobileEditor = false },
                        onReject = { langCode, reason ->
                            MultilingualExamManager.rejectTranslationForQuestion(
                                questionId = mobileEditingQuestion.id,
                                languageCode = langCode,
                                rejectionReason = reason
                            )
                            Toast.makeText(context, "Marked translation Rejected.", Toast.LENGTH_SHORT).show()
                        },
                        onSave = { langCode, updatedContent, markVerified, advanceNext ->
                            val resQ = MultilingualExamManager.verifyTranslationForQuestion(
                                questionId = mobileEditingQuestion.id,
                                languageCode = langCode,
                                verified = markVerified,
                                updatedContent = updatedContent
                            )
                            val resEntry = resQ?.languages?.get(langCode)
                            val approvedOk = !markVerified || resEntry?.resolvedStatus() == TranslationWorkflowStatus.APPROVED
                            val langLabel = SupportedLanguageCatalog.findByCode(langCode).nativeLabel
                            Toast.makeText(
                                context,
                                if (!approvedOk) resEntry?.resolvedErrorMessage.orEmpty().ifBlank { "Validation failed" }
                                else if (markVerified) "$langLabel approved & live!"
                                else "Saved $langLabel draft.",
                                Toast.LENGTH_SHORT
                            ).show()
                            if (advanceNext && approvedOk) {
                                val nextQ = filteredQuestions.getOrNull(currentIdx + 1)
                                if (nextQ != null) {
                                    selectedQuestionId = nextQ.id
                                } else {
                                    openMobileEditor = false
                                }
                            } else if (approvedOk) {
                                openMobileEditor = false
                            }
                        }
                    )
                }
            }
        }
    }

    // Batch Verify Confirmation Dialog
    if (showBatchConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showBatchConfirmDialog = false },
            containerColor = Color.White,
            title = {
                Text(
                    text = "Verify All ${targetLangInfo.nativeLabel} Translations?",
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
            },
            text = {
                Text(
                    text = "Marks all ${summary.pendingVerificationCount} pending ${targetLangInfo.englishName} translations with drafted text as Admin-verified and makes them live for students.",
                    fontSize = 12.5.sp,
                    color = Color(0xFF334155)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val verifiedCount = MultilingualExamManager.batchVerifyTranslations(
                            questionIds = filteredQuestions.map { it.id },
                            languageCode = activeTargetLang
                        )
                        Toast.makeText(
                            context,
                            "Verified $verifiedCount questions in ${targetLangInfo.nativeLabel}!",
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

@Composable
private fun StudioStatusFilterChip(
    label: String,
    selected: Boolean,
    activeBg: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) activeBg else Color(0xFFF1F5F9),
        border = BorderStroke(1.dp, if (selected) activeBg else Color(0xFFE2E8F0))
    ) {
        Text(
            text = label,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = if (selected) Color.White else Color(0xFF334155),
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun TranslationQuestionListPane(
    questions: List<Question>,
    activeTargetLang: String,
    motherLangCode: String,
    filterStatus: String,
    targetLangName: String,
    selectedQuestionId: String?,
    translatingQuestionId: String?,
    onSelectOrEdit: (Question) -> Unit,
    onAutoTranslate: (Question) -> Unit,
    onToggleVerify: (Question, Boolean) -> Unit
) {
    val targetLangInfo = remember(activeTargetLang) { SupportedLanguageCatalog.findByCode(activeTargetLang) }
    val motherLangInfo = remember(motherLangCode) { SupportedLanguageCatalog.findByCode(motherLangCode) }
    val isRtlTarget = remember(activeTargetLang) { isRtlLanguage(activeTargetLang) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 24.dp)
    ) {
        if (questions.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color.White,
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(30.dp))
                        Text(
                            text = if (filterStatus == "PENDING") {
                                "All $targetLangName translations are verified!"
                            } else {
                                "No questions match your search or filter."
                            },
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFF475569)
                        )
                    }
                }
            }
        } else {
            items(questions, key = { it.id }) { question ->
                val targetContent = question.languages[activeTargetLang]
                val targetStatus = targetContent?.resolvedStatus() ?: TranslationWorkflowStatus.PENDING
                val isVerified = targetStatus == TranslationWorkflowStatus.APPROVED
                val isSelected = selectedQuestionId == question.id
                val motherContent = question.languages[motherLangCode]
                val urduContent = question.languages["ur"]
                val enReady = question.questionText.isNotBlank() || !question.languages["en"]?.question.isNullOrBlank()

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isSelected) Color(0xFFF0F7FF) else Color.White,
                    border = BorderStroke(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = when {
                            isSelected -> Color(0xFF2563EB)
                            isVerified -> Color(0xFFA7F3D0)
                            targetStatus == TranslationWorkflowStatus.FAILED || targetStatus == TranslationWorkflowStatus.REJECTED -> Color(0xFFFCA5A5)
                            else -> Color(0xFFFDE68A)
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectOrEdit(question) }
                        .testTag("translation_item_${question.id}")
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        // Top metadata + 3-language status pills
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFFF1F5F9)
                                ) {
                                    Text(
                                        text = question.id,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFF334155),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                if (question.subjectId.isNotBlank()) {
                                    Text(
                                        text = question.subjectId,
                                        fontSize = 10.5.sp,
                                        color = Color(0xFF64748B),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                StudioLangMiniBadge(label = "EN", verified = enReady, hasDraft = enReady)
                                if (motherLangCode != "en" && motherLangCode != "ur") {
                                    StudioLangMiniBadge(
                                        label = motherLangInfo.code.uppercase(Locale.ROOT),
                                        verified = motherContent?.isVerified == true,
                                        hasDraft = !motherContent?.question.isNullOrBlank(),
                                        status = motherContent?.resolvedStatus()
                                    )
                                }
                                StudioLangMiniBadge(
                                    label = "UR",
                                    verified = urduContent?.isVerified == true,
                                    hasDraft = !urduContent?.question.isNullOrBlank(),
                                    status = urduContent?.resolvedStatus()
                                )
                            }
                        }

                        // English Primary Snippet
                        Text(
                            text = question.languages["en"]?.question?.ifBlank { question.questionText }
                                ?: question.questionText.ifBlank { "(No English text)" },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF1E293B),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            lineHeight = 16.sp
                        )

                        // Active Target Translation Snippet (RTL-aware for Urdu)
                        CompositionLocalProvider(
                            LocalLayoutDirection provides if (isRtlTarget) LayoutDirection.Rtl else LayoutDirection.Ltr
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFF8FAFC),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "${targetLangInfo.nativeLabel}: ${
                                        targetContent?.question?.takeIf { it.isNotBlank() } ?: "No draft yet"
                                    }",
                                    style = applyLanguageTypography(MaterialTheme.typography.bodySmall, activeTargetLang, preferCompactUi = true),
                                    color = if (targetContent?.question.isNullOrBlank()) Color(0xFF94A3B8) else Color(0xFF0F172A),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }

                        val issueMsg = targetContent?.resolvedErrorMessage?.ifBlank { targetContent.resolvedRejectionReason }.orEmpty()
                        if ((targetStatus == TranslationWorkflowStatus.FAILED || targetStatus == TranslationWorkflowStatus.REJECTED) && issueMsg.isNotBlank()) {
                            Text(
                                text = "${targetStatus.label}: $issueMsg",
                                fontSize = 10.5.sp,
                                color = Color(0xFFB91C1C),
                                fontWeight = FontWeight.Medium
                            )
                        }

                        // Compact Actions Row
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = { onSelectOrEdit(question) },
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .testTag("admin_review_translation_btn_${question.id}")
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Edit", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            val isThisTranslating = translatingQuestionId == question.id
                            OutlinedButton(
                                onClick = { onAutoTranslate(question) },
                                enabled = translatingQuestionId == null,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                modifier = Modifier
                                    .height(32.dp)
                                    .testTag("admin_auto_translate_single_btn_${question.id}")
                            ) {
                                if (isThisTranslating) {
                                    com.example.ui.components.PremiumRainbowLoader(
                                        size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                        customDiameter = 16.dp,
                                        showHaloBackdrop = false,
                                        contentDesc = "Auto-translating question"
                                    )
                                } else {
                                    Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(13.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Auto", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            if (!isVerified) {
                                Button(
                                    onClick = { onToggleVerify(question, true) },
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                    modifier = Modifier
                                        .height(32.dp)
                                        .testTag("admin_verify_single_btn_${question.id}")
                                ) {
                                    Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(13.dp))
                                    Spacer(modifier = Modifier.width(3.dp))
                                    Text("Verify", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                TextButton(
                                    onClick = { onToggleVerify(question, false) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(32.dp)
                                ) {
                                    Text("Verified ✓", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color(0xFF059669))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioLangMiniBadge(
    label: String,
    verified: Boolean,
    hasDraft: Boolean,
    status: TranslationWorkflowStatus? = null
) {
    val (bg, fg) = when {
        status == TranslationWorkflowStatus.FAILED || status == TranslationWorkflowStatus.REJECTED ->
            Color(0xFFFEE2E2) to Color(0xFF991B1B)
        verified || status == TranslationWorkflowStatus.APPROVED -> Color(0xFFDCFCE7) to Color(0xFF166534)
        hasDraft -> Color(0xFFFEF3C7) to Color(0xFF92400E)
        else -> Color(0xFFF1F5F9) to Color(0xFF64748B)
    }
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = bg
    ) {
        Text(
            text = when {
                status == TranslationWorkflowStatus.FAILED -> "$label !"
                status == TranslationWorkflowStatus.REJECTED -> "$label ✕"
                verified -> "$label ✓"
                hasDraft -> "$label •"
                else -> label
            },
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
        )
    }
}

/**
 * Shared mobile & desktop workspace editor for all 3 languages (English, Mother Tongue, Urdu RTL).
 */
@Composable
fun UnifiedTranslationWorkspacePane(
    question: Question,
    motherLangCode: String,
    initialEditLangCode: String,
    currentPosition: Int,
    totalCount: Int,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: (() -> Unit)?,
    onReject: ((langCode: String, reason: String) -> Unit)? = null,
    onSave: (langCode: String, updatedContent: LocalizedQuestionContent, markVerified: Boolean, advanceNext: Boolean) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val editableLangCodes = remember(motherLangCode) {
        listOf("en", motherLangCode, "ur").distinct()
    }
    var activeLangCode by remember(question.id, initialEditLangCode) {
        mutableStateOf(
            if (initialEditLangCode in editableLangCodes) initialEditLangCode else motherLangCode
        )
    }
    val activeLangInfo = remember(activeLangCode) { SupportedLanguageCatalog.findByCode(activeLangCode) }
    val isRtlActive = remember(activeLangCode) { isRtlLanguage(activeLangCode) }

    val existingForLang = remember(question, activeLangCode) {
        question.languages[activeLangCode] ?: if (activeLangCode == "en") {
            LocalizedQuestionContent(
                question = question.questionText,
                options = question.options,
                explanation = question.explanation.orEmpty(),
                isVerified = true,
                translationStatus = TranslationWorkflowStatus.APPROVED.code
            )
        } else {
            LocalizedQuestionContent()
        }
    }

    var draftQuestionText by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.question) }
    var draftOptionA by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.options["A"].orEmpty()) }
    var draftOptionB by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.options["B"].orEmpty()) }
    var draftOptionC by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.options["C"].orEmpty()) }
    var draftOptionD by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.options["D"].orEmpty()) }
    var draftExplanation by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.explanation) }
    var isVerifiedState by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.isVerified) }
    var statusState by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.resolvedStatus()) }
    var errorBanner by remember(question.id, activeLangCode) {
        mutableStateOf(existingForLang.resolvedErrorMessage.ifBlank { existingForLang.resolvedRejectionReason }.takeIf { it.isNotBlank() })
    }
    var rejectionReasonInput by remember(question.id, activeLangCode) { mutableStateOf(existingForLang.resolvedRejectionReason) }
    var isAutoTranslating by remember(question.id, activeLangCode) { mutableStateOf(false) }
    var showEnglishRef by remember(question.id) { mutableStateOf(true) }

    fun buildCurrentDraft(verifiedFlag: Boolean, statusOverride: TranslationWorkflowStatus? = null): LocalizedQuestionContent {
        val finalStatus = statusOverride ?: if (verifiedFlag) TranslationWorkflowStatus.APPROVED else statusState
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
            translationStatus = finalStatus.code,
            errorMessage = if (finalStatus == TranslationWorkflowStatus.FAILED) errorBanner.orEmpty() else "",
            rejectionReason = if (finalStatus == TranslationWorkflowStatus.REJECTED) rejectionReasonInput.trim() else "",
            updatedAt = System.currentTimeMillis()
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Sticky Top Bar
        Surface(
            color = Color(0xFFF8FAFC),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        if (onClose != null) {
                            IconButton(
                                onClick = onClose,
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", modifier = Modifier.size(20.dp))
                            }
                        }
                        Column {
                            Text(
                                text = "Q $currentPosition / $totalCount • ${question.id}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF0F172A),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Ans: Option ${question.correctOption} • ${statusState.label}",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = when (statusState) {
                                    TranslationWorkflowStatus.APPROVED -> Color(0xFF059669)
                                    TranslationWorkflowStatus.REJECTED, TranslationWorkflowStatus.FAILED -> Color(0xFFDC2626)
                                    TranslationWorkflowStatus.PENDING -> Color(0xFFB45309)
                                }
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalIconButton(
                            onClick = onPrev,
                            enabled = hasPrev,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous Question", modifier = Modifier.size(20.dp))
                        }
                        FilledTonalIconButton(
                            onClick = onNext,
                            enabled = hasNext,
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next Question", modifier = Modifier.size(20.dp))
                        }
                    }
                }

                // 3-Language Switcher Bar (EN | Mother Tongue | اردو)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    editableLangCodes.forEach { code ->
                        val lang = SupportedLanguageCatalog.findByCode(code)
                        val selected = activeLangCode == code
                        val verified = if (code == "en") {
                            question.questionText.isNotBlank() || question.languages["en"]?.isVerified == true
                        } else {
                            question.languages[code]?.isVerified == true
                        }
                        Surface(
                            onClick = { activeLangCode = code },
                            shape = RoundedCornerShape(9.dp),
                            color = if (selected) Color(0xFF2563EB) else Color.White,
                            border = BorderStroke(1.dp, if (selected) Color(0xFF1D4ED8) else Color(0xFFCBD5E1)),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("workspace_lang_tab_$code")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (verified) "${lang.nativeLabel} ✓" else lang.nativeLabel,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (selected) Color.White else Color(0xFF334155),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Scrollable Editor Content
        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Collapsible English Reference Card when editing a translation
            if (activeLangCode != "en") {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { showEnglishRef = !showEnglishRef },
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "English Reference (Ans: ${question.correctOption})",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF475569)
                            )
                            Text(
                                text = if (showEnglishRef) "Hide ▲" else "Show ▼",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF2563EB)
                            )
                        }
                        if (showEnglishRef) {
                            val enText = question.languages["en"]?.question?.ifBlank { question.questionText } ?: question.questionText
                            val enOpts = question.languages["en"]?.options?.takeIf { it.isNotEmpty() } ?: question.options
                            val enExp = question.languages["en"]?.explanation?.ifBlank { question.explanation.orEmpty() } ?: question.explanation.orEmpty()
                            Text(enText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                            listOf("A", "B", "C", "D").forEach { optKey ->
                                val t = enOpts[optKey].orEmpty()
                                if (t.isNotBlank()) {
                                    Text(
                                        text = "$optKey) $t",
                                        fontSize = 11.sp,
                                        color = if (optKey.equals(question.correctOption, true)) Color(0xFF15803D) else Color(0xFF334155),
                                        fontWeight = if (optKey.equals(question.correctOption, true)) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                            if (enExp.isNotBlank()) {
                                Text("Explanation: $enExp", fontSize = 10.5.sp, color = Color(0xFF64748B))
                            }
                        }
                    }
                }

                // Auto-Translate Helper Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${activeLangInfo.englishName} (${activeLangInfo.nativeLabel}) Fields",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color(0xFF0F172A)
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
                                    val draft = EducationalTranslationEngine.generateAutoTranslationCheckedAsync(
                                        enContent = enContent,
                                        targetLanguageCode = activeLangCode,
                                        markVerified = false
                                    )
                                    if (draft.resolvedStatus() == TranslationWorkflowStatus.FAILED) {
                                        statusState = TranslationWorkflowStatus.FAILED
                                        errorBanner = draft.resolvedErrorMessage.ifBlank { "Translation failed." }
                                    } else {
                                        draftQuestionText = draft.question
                                        draftOptionA = draft.options["A"].orEmpty()
                                        draftOptionB = draft.options["B"].orEmpty()
                                        draftOptionC = draft.options["C"].orEmpty()
                                        draftOptionD = draft.options["D"].orEmpty()
                                        draftExplanation = draft.explanation
                                        statusState = TranslationWorkflowStatus.PENDING
                                        errorBanner = null
                                    }
                                    isAutoTranslating = false
                                }
                            }
                        },
                        enabled = !isAutoTranslating,
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier
                            .height(32.dp)
                            .testTag("admin_dialog_auto_translate_btn")
                    ) {
                        if (isAutoTranslating) {
                            com.example.ui.components.PremiumRainbowLoader(
                                size = com.example.ui.components.RainbowLoaderSize.SMALL,
                                customDiameter = 16.dp,
                                showHaloBackdrop = false,
                                contentDesc = "Translating question"
                            )
                        } else {
                            Icon(Icons.Default.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (isAutoTranslating) "Translating..." else "Translate / Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            errorBanner?.let { errMsg ->
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFFEF2F2),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                    modifier = Modifier.fillMaxWidth().testTag("admin_workspace_error_banner")
                ) {
                    Text(
                        text = errMsg,
                        fontSize = 11.5.sp,
                        color = Color(0xFF991B1B),
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(8.dp)
                    )
                }
            }

            // RTL-aware Text Inputs (Urdu gets RTL direction & Nastaliq font automatically)
            CompositionLocalProvider(
                LocalLayoutDirection provides if (isRtlActive) LayoutDirection.Rtl else LayoutDirection.Ltr
            ) {
                val fieldStyle = if (isRtlActive) {
                    applyLanguageTypography(MaterialTheme.typography.bodyMedium, activeLangCode, preferCompactUi = false)
                } else {
                    LocalTextStyle.current
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftQuestionText,
                        onValueChange = {
                            draftQuestionText = it
                            if (statusState == TranslationWorkflowStatus.FAILED) statusState = TranslationWorkflowStatus.PENDING
                            errorBanner = null
                        },
                        label = { Text("Question (${activeLangInfo.nativeLabel})") },
                        textStyle = fieldStyle,
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_draft_question_input")
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = draftOptionA,
                            onValueChange = { draftOptionA = it },
                            label = { Text("Option A") },
                            textStyle = fieldStyle,
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_draft_optA_input")
                        )
                        OutlinedTextField(
                            value = draftOptionB,
                            onValueChange = { draftOptionB = it },
                            label = { Text("Option B") },
                            textStyle = fieldStyle,
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_draft_optB_input")
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = draftOptionC,
                            onValueChange = { draftOptionC = it },
                            label = { Text("Option C") },
                            textStyle = fieldStyle,
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_draft_optC_input")
                        )
                        OutlinedTextField(
                            value = draftOptionD,
                            onValueChange = { draftOptionD = it },
                            label = { Text("Option D") },
                            textStyle = fieldStyle,
                            singleLine = true,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("admin_draft_optD_input")
                        )
                    }

                    OutlinedTextField(
                        value = draftExplanation,
                        onValueChange = { draftExplanation = it },
                        label = { Text("Explanation (${activeLangInfo.nativeLabel})") },
                        textStyle = fieldStyle,
                        minLines = 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("admin_draft_explanation_input")
                    )
                }
            }

            if (isRtlActive && draftQuestionText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xFFFAF5FF),
                    border = BorderStroke(1.dp, Color(0xFFD8B4FE)),
                    modifier = Modifier.fillMaxWidth().testTag("admin_workspace_urdu_rtl_preview")
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                        Column(modifier = Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "اردو پیش نظارہ",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = UrduNastaliqFontFamily,
                                color = Color(0xFF7C3AED)
                            )
                            Text(
                                text = draftQuestionText,
                                style = applyLanguageTypography(MaterialTheme.typography.bodyLarge, "ur")
                            )
                        }
                    }
                }
            }

            if (activeLangCode != "en") {
                OutlinedTextField(
                    value = rejectionReasonInput,
                    onValueChange = { rejectionReasonInput = it },
                    label = { Text("Rejection Note (if rejecting)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("admin_workspace_reject_note_input")
                )
            }

            // Verification Checkbox
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFF8FAFC),
                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Checkbox(
                        checked = isVerifiedState,
                        onCheckedChange = { isVerifiedState = it },
                        modifier = Modifier.testTag("admin_verify_checkbox")
                    )
                    Column {
                        Text(
                            text = "Approve & Verify ${activeLangInfo.englishName}",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "Verified translations become immediately visible to students.",
                            fontSize = 10.5.sp,
                            color = Color(0xFF64748B)
                        )
                    }
                }
            }
        }

        // 3. Sticky Footer Actions
        Surface(
            color = Color(0xFFF8FAFC),
            border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedButton(
                    onClick = { onSave(activeLangCode, buildCurrentDraft(false, TranslationWorkflowStatus.PENDING), false, false) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(0.32f)
                        .testTag("admin_save_draft_unverified_btn")
                ) {
                    Text("Draft", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
                if (activeLangCode != "en" && onReject != null) {
                    OutlinedButton(
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                        onClick = {
                            val note = rejectionReasonInput.trim().ifBlank { "Needs translation correction" }
                            statusState = TranslationWorkflowStatus.REJECTED
                            isVerifiedState = false
                            onReject(activeLangCode, note)
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(0.28f)
                            .testTag("admin_reject_translation_btn")
                    ) {
                        Text("Reject", fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Button(
                    onClick = {
                        val candidate = buildCurrentDraft(true, TranslationWorkflowStatus.APPROVED)
                        if (activeLangCode != "en") {
                            val enSource = question.languages["en"] ?: LocalizedQuestionContent(
                                question = question.questionText,
                                options = question.options,
                                explanation = question.explanation.orEmpty()
                            )
                            val check = MultilingualExamManager.validateLocalizedQuestionEntry(activeLangCode, candidate, enSource)
                            if (!check.isValid) {
                                statusState = TranslationWorkflowStatus.FAILED
                                errorBanner = check.errorMessage
                                isVerifiedState = false
                                return@Button
                            }
                        }
                        errorBanner = null
                        statusState = TranslationWorkflowStatus.APPROVED
                        isVerifiedState = true
                        onSave(activeLangCode, candidate, true, hasNext)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(0.45f)
                        .testTag("admin_confirm_verify_and_publish_btn")
                ) {
                    Icon(Icons.Default.Verified, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = if (hasNext) "Verify & Next" else "Verify & Save",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

/**
 * Compatibility wrapper preserving AdminTranslationReviewDialog API in full-screen responsive layout.
 */
@Composable
fun AdminTranslationReviewDialog(
    question: Question,
    targetLangCode: String,
    onDismiss: () -> Unit,
    onSave: (LocalizedQuestionContent, Boolean) -> Unit
) {
    val motherLangCode = remember(question.appId) {
        MultilingualExamManager.getSecondaryLanguageForExam(question.appId)
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = Color.White
        ) {
            UnifiedTranslationWorkspacePane(
                question = question,
                motherLangCode = motherLangCode,
                initialEditLangCode = targetLangCode,
                currentPosition = 1,
                totalCount = 1,
                hasPrev = false,
                hasNext = false,
                onPrev = {},
                onNext = {},
                onClose = onDismiss,
                onReject = { _, reason ->
                    onSave(
                        (question.languages[targetLangCode] ?: LocalizedQuestionContent()).copy(
                            isVerified = false,
                            translationStatus = TranslationWorkflowStatus.REJECTED.code,
                            rejectionReason = reason
                        ),
                        false
                    )
                },
                onSave = { _, updatedContent, markVerified, _ ->
                    onSave(updatedContent, markVerified)
                }
            )
        }
    }
}
