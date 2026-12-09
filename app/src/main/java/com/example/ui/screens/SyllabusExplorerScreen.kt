package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.HourglassEmpty
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.AutoAwesomeMosaic
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.Subject
import com.example.model.TopicModel
import com.example.model.UnitModel
import com.example.ui.components.*
import com.example.ui.theme.AppLuminousBackground

/**
 * Full-Screen Units Screen (Level 1 -> Level 2 of the Learning Hierarchy):
 * Displays the selected Subject's summary header and its full-screen list of Unit cards.
 * Clicking a Unit card opens the dedicated full-screen [UnitTopicsScreen] destination
 * rather than expanding topics inline underneath the clicked card.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyllabusExplorerScreen(
    subjectId: String,
    fallbackSubject: Subject? = null,
    onBack: () -> Unit,
    onNavigateToHome: (() -> Unit)? = null,
    onSelectUnit: (Subject, UnitModel) -> Unit = { _, _ -> },
    onNavigateToPdfViewer: (pdfUrl: String, pdfTitle: String, subjectId: String, unitId: String, topicId: String, fallbackTopic: TopicModel?) -> Unit = { _, _, _, _, _, _ -> },
    onPracticeDirectMcqs: (subject: Subject, unitId: String, title: String, questions: List<com.example.model.Question>) -> Unit = { _, _, _, _ -> },
    onNavigateToSubscription: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentSubject = remember(subjectId, SampleData.subjectsState.size, SampleData.subjectUpdateRevision.intValue) {
        SampleData.subjectsState.find { it.id == subjectId } ?: fallbackSubject
    }
    val isPremium = SampleData.isUserPremium()
    val isSubjectFree = remember(subjectId) { SampleData.isSubjectCompletelyFree(subjectId) }
    var upgradePromptFeature by remember { mutableStateOf<String?>(null) }
    val unitsListState = androidx.compose.runtime.saveable.rememberSaveable(subjectId, saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState()
    }

    BackHandler {
        onBack()
    }

    AppLuminousBackground(screenName = "Syllabus Explorer") {
        Scaffold(
            topBar = {
                PremiumSectionHeader(
                    title = currentSubject?.name ?: "Units",
                    level = HeaderLevel.SUBJECT,
                    onBack = onBack,
                    onNavigateToHome = onNavigateToHome,
                    rightAction = {
                        if (isSubjectFree) {
                            ScreenFreeBadge()
                        } else {
                            PremiumSubscriptionBadge(
                                onNavigateToSubscription = onNavigateToSubscription
                            )
                        }
                    }
                )
            },
            containerColor = Color.Transparent
        ) { padding ->
            if (currentSubject == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    HierarchyEmptyOrErrorCard(
                        title = "Subject Not Found",
                        subtitle = "The requested subject could not be loaded. Please go back and select another subject.",
                        actionLabel = "Go Back",
                        onAction = onBack
                    )
                }
            } else {
                val sortedUnits = remember(currentSubject.units) { currentSubject.units.sortedBy { it.displayOrder } }
                val totalUnits = sortedUnits.size
                val totalTopics = sortedUnits.sumOf { it.topics.size }
                val totalSets = sortedUnits.sumOf { u ->
                    u.topics.sumOf { t ->
                        SampleData.getPracticeSetsForTopic(currentSubject.id, u, t).size
                    }
                }
                val activeQuestionSig = SampleData.activeQuestionSignature()
                val totalMcqs = remember(currentSubject.id, activeQuestionSig) {
                    SampleData.getQuestionsCountForSubject(currentSubject.id, currentSubject.appId)
                }
                val subjectPdfs = remember(currentSubject.appId, currentSubject.id, SampleData.pdfDocumentsState.size) {
                    SampleData.getPdfsForSubject(currentSubject.appId, currentSubject.id)
                }
                val subjectDirectMcqs = remember(currentSubject.appId, currentSubject.id, activeQuestionSig) {
                    SampleData.questionsState.filter {
                        (it.appId == currentSubject.appId || it.appId == "ALL") &&
                            it.subjectId == currentSubject.id &&
                            it.unitId.isBlank() &&
                            it.topicId.isBlank() &&
                            it.isActive
                    }
                }
                val subjGradient = remember(currentSubject.id, currentSubject.name) {
                    com.example.ui.theme.PremiumCardColorSystem.getGradientForSubject(
                        currentSubject.name,
                        currentSubject.id
                    )
                }

                LazyColumn(
                    state = unitsListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // ==========================================
                    // 1. COMPACT SUBJECT DASHBOARD HEADER (IMAGE-FREE)
                    // ==========================================
                    item(key = "subject_header_${currentSubject.id}") {
                        val subjectAppearance = com.example.util.UserPersonalSettingsManager.resolveCardAppearance(
                            context = context,
                            category = "subject",
                            adminDefault = SampleData.cardBorderConfigState.value.subjectAppearance
                        )
                        val isSubjectDownloaded = com.example.util.OfflineSyncManager.isSubjectDownloaded(currentSubject.id)
                        val totalSubtopics = remember(currentSubject.id, activeQuestionSig, SampleData.dynamicSubtopicCounts.size) {
                            currentSubject.units.sumOf { unit ->
                                unit.topics.sumOf { topic ->
                                    SampleData.getSubtopicCount(currentSubject.appId, topic.id, topic.subtopics)
                                }
                            }
                        }
                        CompactEntityDashboardCard(
                            title = currentSubject.name,
                            palette = com.example.ui.theme.EntityColorScheme.Subjects,
                            borderColor = com.example.ui.theme.EntityColorScheme.resolveEntityBorderColor(
                                category = "SUBJECT",
                                configuredHex = subjectAppearance.borderColorHex
                            ),
                            cornerRadiusDp = subjectAppearance.cardCornerRadiusDp,
                            borderThicknessDp = subjectAppearance.borderThicknessDp,
                            stats = listOf(
                                CompactDashboardStat(
                                    label = "Units",
                                    value = "$totalUnits",
                                    color = com.example.ui.theme.EntityColorScheme.Units.border,
                                    icon = Icons.Default.MenuBook
                                ),
                                CompactDashboardStat(
                                    label = "Topics",
                                    value = "$totalTopics",
                                    color = com.example.ui.theme.EntityColorScheme.Topics.border,
                                    icon = Icons.Default.Layers
                                ),
                                CompactDashboardStat(
                                    label = "Sets",
                                    value = "$totalSubtopics",
                                    color = com.example.ui.theme.EntityColorScheme.Tests.border,
                                    icon = Icons.Default.AutoAwesomeMosaic
                                ),
                                CompactDashboardStat(
                                    label = "MCQs",
                                    value = "$totalMcqs",
                                    color = com.example.ui.theme.EntityColorScheme.Mcqs.border,
                                    isMcq = true
                                )
                            ),
                            dashboardTestTag = "subject_dashboard_header",
                            isDownloaded = isSubjectDownloaded,
                            downloadContentDescription = "Download Subject",
                            onDownloadClick = {
                                val profile = SampleData.userProfileState.value
                                val isSubscribed = profile.isProSubscribed || profile.expiresAt > System.currentTimeMillis()
                                if (!isSubscribed) {
                                    android.widget.Toast.makeText(context, "Active Subscription required to download MCQs for offline practice.", android.widget.Toast.LENGTH_LONG).show()
                                    onNavigateToSubscription()
                                } else {
                                    com.example.util.OfflineSyncManager.downloadSubject(
                                        context = context,
                                        subject = currentSubject,
                                        onComplete = {
                                            android.widget.Toast.makeText(context, "${currentSubject.name} downloaded offline!", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.premiumTargetAnimation(
                                target = com.example.model.AnimatableTarget.SUBJECT_CARDS,
                                index = 0,
                                screenKey = "Syllabus Explorer"
                            )
                        )
                    }

                    item(key = "syllabus_ad_banner") {
                        com.example.ui.components.GoogleAdBanner(
                            placement = com.example.util.AdPlacement.SYLLABUS_BANNER
                        )
                    }

                    if (subjectPdfs.isNotEmpty() || subjectDirectMcqs.isNotEmpty()) {
                        item(key = "subject_study_materials_block") {
                            val pdfCardAppearance = SampleData.getPdfCardAppearanceConfigForApp(currentSubject.appId)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(com.example.ui.components.SubjectCardDesignTokens.GridItemSpacing)
                            ) {
                                subjectPdfs.forEach { pdfDoc ->
                                    com.example.ui.components.SubjectStyledPdfCard(
                                        pdfDoc = pdfDoc,
                                        appearance = pdfCardAppearance,
                                        levelBadgeLabel = "SUBJECT PDF",
                                        onClick = {
                                            onNavigateToPdfViewer(pdfDoc.pdfUrl, pdfDoc.title, currentSubject.id, "", "", null)
                                        }
                                    )
                                }
                                if (subjectDirectMcqs.isNotEmpty()) {
                                    Card(
                                        shape = RoundedCornerShape(14.dp),
                                        colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A).copy(alpha = 0.88f)),
                                        border = BorderStroke(1.5.dp, Color(0xFFFBBF24)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onPracticeDirectMcqs(
                                                    currentSubject,
                                                    "",
                                                    "${currentSubject.name} • Subject MCQs",
                                                    subjectDirectMcqs
                                                )
                                            }
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 14.dp, vertical = 9.dp),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "SUBJECT PRACTICE BANK",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Black,
                                                    color = Color(0xFFFBBF24)
                                                )
                                                Text(
                                                    text = "Practice ${subjectDirectMcqs.size} Subject-Level MCQs",
                                                    fontSize = 14.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color.White
                                                )
                                            }
                                            Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFFFBBF24)) {
                                                Text(
                                                    text = "Practice",
                                                    color = Color(0xFF0F172A),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // ==========================================
                    // 2. SECTION HEADER (SELECT A UNIT)
                    // ==========================================
                    if (sortedUnits.isNotEmpty() || (subjectPdfs.isEmpty() && subjectDirectMcqs.isEmpty())) {
                        item(key = "select_unit_instruction") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MenuBook,
                                    contentDescription = null,
                                    tint = Color(0xFFFBBF24),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "SELECT A UNIT",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.sp,
                                        letterSpacing = 0.5.sp
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // ==========================================
                    // 3. FULL-SCREEN UNITS LIST (NO INLINE EXPANSION)
                    // ==========================================
                    if (sortedUnits.isEmpty()) {
                        if (subjectPdfs.isEmpty() && subjectDirectMcqs.isEmpty()) {
                            item(key = "empty_units_state", contentType = "empty_state") {
                                HierarchyEmptyOrErrorCard(
                                    title = "No Units Available",
                                    subtitle = "Syllabus units for ${currentSubject.name} are being updated."
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = sortedUnits,
                            key = { _, unit -> unit.id },
                            contentType = { _, _ -> "unit_card_item" }
                        ) { unitIndex, unit ->
                            val isUnitLocked = !isPremium && !isSubjectFree
                            val questionsCountSignature = SampleData.activeQuestionSignature()
                            val subtopicsCountSignature = SampleData.dynamicSubtopicCounts.size
                            val unitMcqCount = remember(currentSubject.id, unit.id, currentSubject.appId, questionsCountSignature) {
                                SampleData.getQuestionsCountForUnit(currentSubject.id, unit.id, currentSubject.appId)
                            }
                            val unitSubtopicsCount = remember(currentSubject.id, unit.id, currentSubject.appId, subtopicsCountSignature) {
                                unit.topics.sumOf { topic -> SampleData.getSubtopicCount(currentSubject.appId, topic.id, topic.subtopics) }
                            }
                            val unitGradient = remember(unit.id, currentSubject.name) {
                                com.example.ui.theme.PremiumCardColorSystem.getGradientForUnit(
                                    unit.unitNumber,
                                    currentSubject.name,
                                    unit.name
                                )
                            }
                            val unitAppearance = com.example.util.UserPersonalSettingsManager.resolveCardAppearance(
                                context = context,
                                category = "unit",
                                adminDefault = SampleData.cardBorderConfigState.value.unitAppearance
                            )
                            val unitCardShape = RoundedCornerShape(unitAppearance.cardCornerRadiusDp.dp)
                            val unitBorderColor = com.example.ui.theme.EntityColorScheme.resolveEntityBorderColor(
                                category = "UNIT",
                                configuredHex = unitAppearance.borderColorHex
                            )
                            val hasUploadedUnitImage = com.example.ui.theme.hasUploadedImageUrl(unit.imageUrl)
                            val unitFormattedTitle = SampleData.formatUnitTitle(unit.unitNumber, unit.name)
                            val isUnitDownloaded = com.example.util.OfflineSyncManager.isUnitDownloaded(currentSubject.id, unit.id)
                            val onDownloadUnitClick = {
                                val profile = SampleData.userProfileState.value
                                val isSubscribed = profile.isProSubscribed || profile.expiresAt > System.currentTimeMillis()
                                if (!isSubscribed) {
                                    android.widget.Toast.makeText(context, "Active Subscription required to download MCQs for offline practice.", android.widget.Toast.LENGTH_LONG).show()
                                    onNavigateToSubscription()
                                } else {
                                    com.example.util.OfflineSyncManager.downloadUnit(
                                        context = context,
                                        subject = currentSubject,
                                        unit = unit,
                                        onComplete = {
                                            android.widget.Toast.makeText(context, "Unit ${unit.unitNumber} downloaded offline!", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }

                            Card(
                                shape = unitCardShape,
                                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(com.example.ui.components.SubjectCardDesignTokens.TotalHeight)
                                    .applyCardBackgroundShadow(unitAppearance, unitCardShape)
                                    .testTag("unit_card_${unit.id}")
                                    .cascadeDropItem(
                                        index = unitIndex,
                                        visible = true,
                                        target = com.example.model.AnimatableTarget.UNIT_CARDS,
                                        screenKey = "Syllabus Explorer Screen",
                                        triggerKey = currentSubject.id
                                    )
                                    .dashboardPressAnimation(
                                        target = com.example.model.AnimatableTarget.UNIT_CARDS
                                    ) {
                                        if (isUnitLocked) {
                                            upgradePromptFeature =
                                                "Unit ${unit.unitNumber.takeIf { it > 0 } ?: (unitIndex + 1)}: ${unit.name}"
                                        } else {
                                            val unitPdfs = SampleData.getPdfsForUnit(currentSubject.appId, currentSubject.id, unit.id)
                                            val unitMcqs = SampleData.questionsState.filter {
                                                (it.appId == currentSubject.appId || it.appId == "ALL") &&
                                                it.subjectId == currentSubject.id &&
                                                it.unitId == unit.id &&
                                                it.isActive
                                            }
                                            if (unitPdfs.isNotEmpty() && unit.topics.isEmpty() && unitMcqs.isEmpty()) {
                                                val firstPdf = unitPdfs.first()
                                                onNavigateToPdfViewer(firstPdf.pdfUrl, firstPdf.title, currentSubject.id, unit.id, "", null)
                                            } else if (unitMcqs.isNotEmpty() && unit.topics.isEmpty() && unitPdfs.isEmpty()) {
                                                onPracticeDirectMcqs(
                                                    currentSubject,
                                                    unit.id,
                                                    "${unit.name} • Unit MCQs",
                                                    unitMcqs
                                                )
                                            } else {
                                                onSelectUnit(currentSubject, unit)
                                            }
                                        }
                                    },
                                border = BorderStroke(
                                    unitAppearance.borderThicknessDp.coerceAtLeast(1.8f).dp,
                                    com.example.ui.theme.EntityColorScheme.Subjects.border
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = com.example.ui.components.cardElevationDp(unitAppearance))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(unitCardShape)
                                ) {
                                    if (hasUploadedUnitImage) {
                                        UploadedEntityImageOnly(
                                            imageUrl = unit.imageUrl,
                                            contentDescription = unitFormattedTitle,
                                            cacheBustKey = "unit_${unit.id}",
                                            modifier = Modifier.matchParentSize()
                                        )
                                        UploadedImageCornerActionIcon(
                                            isLocked = isUnitLocked,
                                            isDownloaded = isUnitDownloaded,
                                            onDownloadClick = onDownloadUnitClick,
                                            downloadContentDescription = "Download Unit",
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(10.dp)
                                        )
                                    } else {
                                        UniqueSolidEntityContainer(
                                            entityId = unit.id,
                                            entityName = unitFormattedTitle,
                                            modifier = Modifier.matchParentSize()
                                        )

                                        Column(modifier = Modifier.fillMaxSize()) {
                                            // 1. Unit Overlay Area matching exact SubjectCardDesignTokens.ImageHeight (150.dp)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(com.example.ui.components.SubjectCardDesignTokens.ImageHeight)
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(
                                                            horizontal = com.example.ui.components.SubjectCardDesignTokens.HeaderHorizontalPadding,
                                                            vertical = com.example.ui.components.SubjectCardDesignTokens.HeaderVerticalPadding
                                                        ),
                                                    verticalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.End,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        if (isUnitLocked) {
                                                            PremiumLockBadge(text = "LOCKED (PRO)", isSmall = true)
                                                        }
                                                    }

                                                    com.example.ui.components.CardTitleBadge(
                                                        text = unitFormattedTitle,
                                                        appearance = unitAppearance.copy(
                                                            fontColorHex = "#FFFFFF",
                                                            titleBackgroundEnabled = false,
                                                            titleBackgroundShadowEnabled = false,
                                                            titleBorderEnabled = false,
                                                            textHighlightEnabled = false,
                                                            autoContrastEnabled = false,
                                                            shadowEnabled = false
                                                        ),
                                                        maxLines = 2,
                                                        typographyCategory = com.example.util.FontCustomizationCategory.UNITS,
                                                        allowTextShadow = false
                                                    )
                                                }
                                            }

                                            // 2. Footer Strip matching SubjectCardDesignTokens.FooterHeight (56.dp)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(com.example.ui.components.SubjectCardDesignTokens.FooterHeight)
                                                    .background(Color.Transparent)
                                                    .padding(horizontal = com.example.ui.components.SubjectCardDesignTokens.FooterHorizontalPadding),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                ExactCardCountRow(
                                                    topicsCount = unit.topics.size,
                                                    subtopicsCount = unitSubtopicsCount,
                                                    mcqsCount = unitMcqCount,
                                                    level = HeaderLevel.UNIT
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            val unitPdfs = remember(currentSubject.appId, currentSubject.id, unit.id, SampleData.pdfDocumentsState.size) {
                                SampleData.getPdfsForUnit(currentSubject.appId, currentSubject.id, unit.id)
                            }
                            if (unitPdfs.isNotEmpty()) {
                                val pdfCardAppearance = SampleData.getPdfCardAppearanceConfigForApp(currentSubject.appId)
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp, bottom = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(com.example.ui.components.SubjectCardDesignTokens.GridItemSpacing)
                                ) {
                                    unitPdfs.forEach { pdfDoc ->
                                        com.example.ui.components.SubjectStyledPdfCard(
                                            pdfDoc = pdfDoc,
                                            appearance = pdfCardAppearance,
                                            levelBadgeLabel = "UNIT PDF",
                                            onClick = {
                                                onNavigateToPdfViewer(pdfDoc.pdfUrl, pdfDoc.title, currentSubject.id, unit.id, "", null)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ==========================================
                    // 4. TOPICS LIST (NO INLINE EXPANSION)
                    // ==========================================
                    // ... this is handled in TopicSetsScreen ...
                    // (Actually the user meant Topic cards in UnitTopicsScreen)
                    // Continuing in SyllabusExplorerScreen.kt ... (wait, topics are in UnitTopicsScreen, 
                    // and I have SyllabusExplorerScreen which renders units)
                    // The topic cards for the user are likely in SyllabusExplorerScreen if they meant the Topic sets,
                    // but they specifically said "Topic cards". Let me check where UnitTopicsScreen uses Topic cards.



                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }




    upgradePromptFeature?.let { feature ->
        PremiumUpgradePromptDialog(
            title = "Unlock Premium Content",
            featureName = feature,
            description = "Free candidates can access only the first Unit and first Topic Set. Upgrade to Premium for unrestricted access to all syllabus units, topic MCQs, and mock tests.",
            onDismiss = { upgradePromptFeature = null },
            onUpgradeClick = {
                upgradePromptFeature = null
                onNavigateToSubscription()
            }
        )
    }
}
}

/**
 * Backward-compatible overload accepting [Subject] directly.
 */
@Composable
fun SyllabusExplorerScreen(
    subject: Subject,
    initialUnit: UnitModel? = null,
    onBack: () -> Unit,
    onNavigateToHome: (() -> Unit)? = null,
    onSelectUnit: (Subject, UnitModel) -> Unit = { _, _ -> },
    onSelectTopic: (UnitModel, TopicModel) -> Unit = { _, _ -> },
    onSelectSubjectSets: (Subject) -> Unit = { _ -> },
    onSelectUnitSets: (UnitModel) -> Unit = { _ -> },
    onNavigateToSubscription: () -> Unit = {}
) {
    SyllabusExplorerScreen(
        subjectId = subject.id,
        fallbackSubject = subject,
        onBack = onBack,
        onNavigateToHome = onNavigateToHome,
        onSelectUnit = onSelectUnit,
        onNavigateToSubscription = onNavigateToSubscription
    )
}

/**
 * Full-Screen Topics Screen for a Selected Unit (Level 2 -> Level 3 of the Learning Hierarchy):
 * Displays the selected Unit's summary header card and its full-screen list of Topic cards.
 * Clicking a Topic card opens the dedicated full-screen [TopicSetsScreen] destination.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UnitTopicsScreen(
    subjectId: String,
    unitId: String,
    fallbackSubject: Subject? = null,
    fallbackUnit: UnitModel? = null,
    onBack: () -> Unit,
    onNavigateToHome: (() -> Unit)? = null,
    onSelectTopic: (Subject, UnitModel, TopicModel) -> Unit = { _, _, _ -> },
    onNavigateToPdfViewer: (pdfUrl: String, pdfTitle: String, subjectId: String, unitId: String, topicId: String, fallbackTopic: TopicModel?) -> Unit = { _, _, _, _, _, _ -> },
    onPracticeDirectMcqs: (subject: Subject, unitId: String, title: String, questions: List<com.example.model.Question>) -> Unit = { _, _, _, _ -> },
    onNavigateToSubscription: () -> Unit = {}
) {
    val context = LocalContext.current
    val currentSubject = remember(subjectId, SampleData.subjectsState.size, SampleData.subjectUpdateRevision.intValue) {
        SampleData.subjectsState.find { it.id == subjectId } ?: fallbackSubject
    }
    val currentUnit = remember(currentSubject, unitId) {
        currentSubject?.units?.find { it.id == unitId } ?: fallbackUnit
    }
    val isPremium = SampleData.isUserPremium()
    val isSubjectFree = remember(subjectId) { SampleData.isSubjectCompletelyFree(subjectId) }
    var upgradePromptFeature by remember { mutableStateOf<String?>(null) }
    val topicsListState = androidx.compose.runtime.saveable.rememberSaveable(subjectId, unitId, saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState()
    }

    BackHandler {
        onBack()
    }

    AppLuminousBackground(screenName = "Unit Topics Screen") {
        Scaffold(
            topBar = {
                PremiumSectionHeader(
                    title = currentUnit?.name ?: "Unit Topics",
                    level = HeaderLevel.UNIT,
                    onBack = onBack,
                    onNavigateToHome = onNavigateToHome,
                    rightAction = {
                        if (isSubjectFree) {
                            ScreenFreeBadge()
                        } else {
                            PremiumSubscriptionBadge(
                                onNavigateToSubscription = onNavigateToSubscription
                            )
                        }
                    }
                )
            },
            containerColor = Color.Transparent
        ) { padding ->
            if (currentSubject == null || currentUnit == null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    HierarchyEmptyOrErrorCard(
                        title = "Unit Not Found",
                        subtitle = "The selected unit could not be found. Please return to the Units screen.",
                        actionLabel = "Back to Units",
                        onAction = onBack
                    )
                }
            } else {
                val unitIndex = remember(currentSubject.units, currentUnit.id) {
                    currentSubject.units.indexOfFirst { it.id == currentUnit.id }.coerceAtLeast(0)
                }
                val activeUnitQuestionSig = SampleData.activeQuestionSignature()
                val unitMcqCount = remember(currentSubject.id, currentUnit.id, activeUnitQuestionSig) {
                    currentUnit.topics.sumOf {
                        SampleData.getQuestionsCountForTopic(currentSubject.id, currentUnit.id, it.id)
                    }
                }
                val unitSubtopicsCount = remember(currentSubject.id, currentUnit.id, SampleData.dynamicSubtopicCounts.size, activeUnitQuestionSig) {
                    currentUnit.topics.sumOf { topic -> SampleData.getSubtopicCount(currentSubject.appId, topic.id, topic.subtopics) }
                }
                val unitGradient = remember(currentUnit.id, currentSubject.name) {
                    com.example.ui.theme.PremiumCardColorSystem.getGradientForUnit(
                        currentUnit.unitNumber,
                        currentSubject.name,
                        currentUnit.name
                    )
                }

                val sortedTopics = remember(currentUnit.topics) { currentUnit.topics.sortedBy { it.displayOrder } }
                val unitPdfs = remember(currentSubject.appId, currentSubject.id, currentUnit.id, SampleData.pdfDocumentsState.size) {
                    SampleData.getPdfsForUnit(currentSubject.appId, currentSubject.id, currentUnit.id)
                }
                val unitDirectMcqs = remember(currentSubject.appId, currentSubject.id, currentUnit.id, activeUnitQuestionSig) {
                    SampleData.questionsState.filter {
                        (it.appId == currentSubject.appId || it.appId == "ALL") &&
                            it.subjectId == currentSubject.id &&
                            it.unitId == currentUnit.id &&
                            it.topicId.isBlank() &&
                            it.isActive
                    }
                }
                LazyColumn(
                    state = topicsListState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .padding(horizontal = 16.dp)
                        .testTag("unit_topics_lazy_list"),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    // ==========================================
                    // 1. COMPACT UNIT DASHBOARD HEADER (IMAGE-FREE)
                    // ==========================================
                    item(key = "unit_header_${currentUnit.id}", contentType = "unit_hero_header") {
                        val unitAppearance = com.example.util.UserPersonalSettingsManager.resolveCardAppearance(
                            context = context,
                            category = "unit",
                            adminDefault = SampleData.cardBorderConfigState.value.unitAppearance
                        )
                        val isUnitDownloaded = com.example.util.OfflineSyncManager.isUnitDownloaded(currentSubject.id, currentUnit.id)
                        CompactEntityDashboardCard(
                            title = SampleData.formatUnitTitle(currentUnit.unitNumber, currentUnit.name),
                            palette = com.example.ui.theme.EntityColorScheme.Units,
                            borderColor = com.example.ui.theme.EntityColorScheme.resolveEntityBorderColor(
                                category = "UNIT",
                                configuredHex = unitAppearance.borderColorHex
                            ),
                            cornerRadiusDp = unitAppearance.cardCornerRadiusDp,
                            borderThicknessDp = unitAppearance.borderThicknessDp,
                            stats = listOf(
                                CompactDashboardStat(
                                    label = "Topics",
                                    value = "${currentUnit.topics.size}",
                                    color = com.example.ui.theme.EntityColorScheme.Topics.border,
                                    icon = Icons.Default.Layers
                                ),
                                CompactDashboardStat(
                                    label = "Sets",
                                    value = "$unitSubtopicsCount",
                                    color = com.example.ui.theme.EntityColorScheme.Tests.border,
                                    icon = Icons.Default.AutoAwesomeMosaic
                                ),
                                CompactDashboardStat(
                                    label = "MCQs",
                                    value = "$unitMcqCount",
                                    color = com.example.ui.theme.EntityColorScheme.Mcqs.border,
                                    isMcq = true
                                )
                            ),
                            dashboardTestTag = "unit_dashboard_header",
                            isDownloaded = isUnitDownloaded,
                            downloadContentDescription = "Download Unit",
                            onDownloadClick = {
                                val profile = SampleData.userProfileState.value
                                val isSubscribed = profile.isProSubscribed || profile.expiresAt > System.currentTimeMillis()
                                if (!isSubscribed && !isSubjectFree) {
                                    android.widget.Toast.makeText(context, "Active Subscription required to download MCQs for offline practice.", android.widget.Toast.LENGTH_LONG).show()
                                    onNavigateToSubscription()
                                } else {
                                    com.example.util.OfflineSyncManager.downloadUnit(
                                        context = context,
                                        subject = currentSubject,
                                        unit = currentUnit,
                                        onComplete = {
                                            android.widget.Toast.makeText(context, "Unit ${currentUnit.unitNumber} downloaded offline!", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            },
                            modifier = Modifier.premiumTargetAnimation(
                                target = com.example.model.AnimatableTarget.UNIT_CARDS,
                                index = 0,
                                screenKey = "Unit Topics Screen"
                            )
                        )
                    }

                    if (unitPdfs.isNotEmpty()) {
                        item(key = "unit_study_pdfs_${currentUnit.id}") {
                            val pdfCardAppearance = SampleData.getPdfCardAppearanceConfigForApp(currentSubject.appId)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(com.example.ui.components.SubjectCardDesignTokens.GridItemSpacing)
                            ) {
                                unitPdfs.forEach { pdfDoc ->
                                    com.example.ui.components.SubjectStyledPdfCard(
                                        pdfDoc = pdfDoc,
                                        appearance = pdfCardAppearance,
                                        levelBadgeLabel = "UNIT PDF",
                                        onClick = {
                                            onNavigateToPdfViewer(
                                                pdfDoc.pdfUrl,
                                                pdfDoc.title,
                                                currentSubject.id,
                                                currentUnit.id,
                                                "",
                                                null
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (unitDirectMcqs.isNotEmpty()) {
                        item(key = "unit_direct_mcqs_${currentUnit.id}") {
                            Card(
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFF0F172A).copy(alpha = 0.88f)),
                                border = BorderStroke(1.5.dp, Color(0xFF38BDF8)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp)
                                    .clickable {
                                        onPracticeDirectMcqs(
                                            currentSubject,
                                            currentUnit.id,
                                            "${currentUnit.name} • Unit MCQs",
                                            unitDirectMcqs
                                        )
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "UNIT PRACTICE BANK",
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Black,
                                            color = Color(0xFF38BDF8)
                                        )
                                        Text(
                                            text = "Practice ${unitDirectMcqs.size} Unit-Level MCQs",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = Color.White
                                        )
                                    }
                                    Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFF38BDF8)) {
                                        Text(
                                            text = "Practice",
                                            color = Color(0xFF0F172A),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // ==========================================
                    // 2. SECTION HEADER (SELECT A TOPIC)
                    // ==========================================
                    if (sortedTopics.isNotEmpty() || (unitPdfs.isEmpty() && unitDirectMcqs.isEmpty())) {
                        item(key = "select_topic_instruction") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AutoAwesomeMosaic,
                                    contentDescription = null,
                                    tint = Color(0xFFFBBF24),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "SELECT A TOPIC",
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = FontWeight.Black,
                                        fontSize = 15.sp,
                                        letterSpacing = 0.5.sp
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                    }

                    // ==========================================
                    // 3. FULL-SCREEN TOPICS LIST
                    // ==========================================
                    if (sortedTopics.isEmpty()) {
                        if (unitPdfs.isEmpty() && unitDirectMcqs.isEmpty()) {
                            item(key = "empty_topics_state", contentType = "empty_state") {
                                HierarchyEmptyOrErrorCard(
                                    title = "No Topics Available",
                                    subtitle = "Topics for ${currentUnit.name} are being prepared."
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = sortedTopics,
                            key = { _, topic -> topic.id },
                            contentType = { _, _ -> "topic_card_item" }
                        ) { topicIndex, topic ->
                            val isTopicLocked = !isPremium && !isSubjectFree
                            val questionsCountSignature = SampleData.activeQuestionSignature()
                            val subtopicsCountSignature = SampleData.dynamicSubtopicCounts.size
                            val (totalSetsCount, totalSubtopicsCount, totalMcqCount) = remember(
                                topic.id,
                                currentSubject.id,
                                currentSubject.appId,
                                currentUnit.id,
                                questionsCountSignature,
                                subtopicsCountSignature
                            ) {
                                val topicSets = SampleData.getPracticeSetsForTopic(currentSubject.id, currentUnit, topic)
                                val setsCount = topicSets.size
                                val subtopicsCount = SampleData.getSubtopicCount(currentSubject.appId, topic.id, topic.subtopics)
                                val mcqCount = SampleData.getQuestionsCountForTopic(currentSubject.id, currentUnit.id, topic.id, currentSubject.appId)
                                Triple(setsCount, subtopicsCount, mcqCount)
                            }
                            val topicGradient = remember(topic.id, topic.name) {
                                com.example.ui.theme.PremiumCardColorSystem.getGradientForTopic(
                                    topicIndex,
                                    topic.name,
                                    currentSubject.name
                                )
                            }
                            val topicAppearance = com.example.util.UserPersonalSettingsManager.resolveCardAppearance(
                                context = context,
                                category = "topic",
                                adminDefault = SampleData.cardBorderConfigState.value.topicAppearance
                            )
                            val topicCardShape = RoundedCornerShape(topicAppearance.cardCornerRadiusDp.dp)
                            val topicBorderColor = com.example.ui.theme.EntityColorScheme.resolveEntityBorderColor(
                                category = "TOPIC",
                                configuredHex = topicAppearance.borderColorHex
                            )
                            val hasUploadedTopicImage = com.example.ui.theme.hasUploadedImageUrl(topic.imageUrl)
                            val isUnitDownloaded = com.example.util.OfflineSyncManager.isUnitDownloaded(currentSubject.id, currentUnit.id)
                            val onDownloadTopicClick = {
                                val profile = SampleData.userProfileState.value
                                val isSubscribed = profile.isProSubscribed || profile.expiresAt > System.currentTimeMillis()
                                if (!isSubscribed && !isSubjectFree) {
                                    android.widget.Toast.makeText(context, "Active Subscription required to download MCQs for offline practice.", android.widget.Toast.LENGTH_LONG).show()
                                    onNavigateToSubscription()
                                } else {
                                    com.example.util.OfflineSyncManager.downloadUnit(
                                        context = context,
                                        subject = currentSubject,
                                        unit = currentUnit,
                                        onComplete = {
                                            android.widget.Toast.makeText(context, "${topic.name} downloaded offline!", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                }
                            }

                            Card(
                                shape = topicCardShape,
                                colors = CardDefaults.cardColors(containerColor = Color.Transparent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(com.example.ui.components.SubjectCardDesignTokens.TotalHeight)
                                    .applyCardBackgroundShadow(topicAppearance, topicCardShape)
                                    .testTag("topic_card_${topic.id}")
                                    .cascadeDropItem(
                                        index = topicIndex,
                                        visible = true,
                                        target = com.example.model.AnimatableTarget.TOPIC_CARDS,
                                        screenKey = "Unit Topics Screen",
                                        triggerKey = currentUnit.id
                                    )
                                    .dashboardPressAnimation(
                                        target = com.example.model.AnimatableTarget.TOPIC_CARDS
                                    ) {
                                        if (isTopicLocked) {
                                            upgradePromptFeature = "Topic: ${topic.name}"
                                        } else {
                                            val topicPdfs = SampleData.getPdfsForTopic(
                                                currentSubject.appId,
                                                currentSubject.id,
                                                currentUnit.id,
                                                topic.id
                                            )
                                            if (topicPdfs.size == 1 && totalMcqCount == 0 && totalSetsCount == 0) {
                                                val singlePdf = topicPdfs.first()
                                                onNavigateToPdfViewer(
                                                    singlePdf.pdfUrl,
                                                    singlePdf.title,
                                                    currentSubject.id,
                                                    currentUnit.id,
                                                    topic.id,
                                                    topic
                                                )
                                            } else if (topicPdfs.isNotEmpty() && totalMcqCount == 0 && totalSetsCount == 0) {
                                                val firstPdf = topicPdfs.first()
                                                onNavigateToPdfViewer(
                                                    firstPdf.pdfUrl,
                                                    firstPdf.title,
                                                    currentSubject.id,
                                                    currentUnit.id,
                                                    topic.id,
                                                    topic
                                                )
                                            } else {
                                                onSelectTopic(currentSubject, currentUnit, topic)
                                            }
                                        }
                                    },
                                border = BorderStroke(
                                    topicAppearance.borderThicknessDp.coerceAtLeast(1.8f).dp,
                                    com.example.ui.theme.EntityColorScheme.Subjects.border
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = com.example.ui.components.cardElevationDp(topicAppearance))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(topicCardShape)
                                ) {
                                    if (hasUploadedTopicImage) {
                                        UploadedEntityImageOnly(
                                            imageUrl = topic.imageUrl,
                                            contentDescription = topic.name,
                                            cacheBustKey = "topic_${topic.id}",
                                            modifier = Modifier.matchParentSize()
                                        )
                                        UploadedImageCornerActionIcon(
                                            isLocked = isTopicLocked,
                                            isDownloaded = isUnitDownloaded,
                                            onDownloadClick = onDownloadTopicClick,
                                            downloadContentDescription = "Download Topic",
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(10.dp)
                                        )
                                    } else {
                                        UniqueSolidEntityContainer(
                                            entityId = topic.id,
                                            entityName = topic.name,
                                            modifier = Modifier.matchParentSize()
                                        )

                                        Column(modifier = Modifier.fillMaxSize()) {
                                            // 1. Topic Overlay Area matching exact SubjectCardDesignTokens.ImageHeight (150.dp)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(com.example.ui.components.SubjectCardDesignTokens.ImageHeight)
                                            ) {
                                                Column(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .padding(
                                                            horizontal = com.example.ui.components.SubjectCardDesignTokens.HeaderHorizontalPadding,
                                                            vertical = com.example.ui.components.SubjectCardDesignTokens.HeaderVerticalPadding
                                                        ),
                                                    verticalArrangement = Arrangement.SpaceBetween
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.End,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        if (isTopicLocked) {
                                                            PremiumLockBadge(text = "LOCKED (PRO)", isSmall = true)
                                                        }
                                                    }

                                                    com.example.ui.components.CardTitleBadge(
                                                        text = topic.name,
                                                        subtitle = topic.subtitle,
                                                        appearance = topicAppearance.copy(
                                                            fontColorHex = "#FFFFFF",
                                                            titleBackgroundEnabled = false,
                                                            titleBackgroundShadowEnabled = false,
                                                            titleBorderEnabled = false,
                                                            textHighlightEnabled = false,
                                                            autoContrastEnabled = false,
                                                            shadowEnabled = false
                                                        ),
                                                        maxLines = 2,
                                                        typographyCategory = com.example.util.FontCustomizationCategory.TOPICS,
                                                        allowTextShadow = false
                                                    )
                                                }
                                            }

                                            // 2. Footer Strip matching SubjectCardDesignTokens.FooterHeight (56.dp)
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(com.example.ui.components.SubjectCardDesignTokens.FooterHeight)
                                                    .background(Color.Transparent)
                                                    .padding(horizontal = com.example.ui.components.SubjectCardDesignTokens.FooterHorizontalPadding),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                ExactCardCountRow(
                                                    subtopicsCount = totalSubtopicsCount,
                                                    mcqsCount = totalMcqCount,
                                                    level = HeaderLevel.TOPIC
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                        val topicPdfs = remember(currentSubject.appId, currentSubject.id, currentUnit.id, topic.id, SampleData.pdfDocumentsState.size) {
                            SampleData.getPdfsForTopic(currentSubject.appId, currentSubject.id, currentUnit.id, topic.id)
                        }
                        if (topicPdfs.isNotEmpty()) {
                            val pdfCardAppearance = SampleData.getPdfCardAppearanceConfigForApp(currentSubject.appId)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, bottom = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(com.example.ui.components.SubjectCardDesignTokens.GridItemSpacing)
                            ) {
                                topicPdfs.forEach { pdfDoc ->
                                    com.example.ui.components.SubjectStyledPdfCard(
                                        pdfDoc = pdfDoc,
                                        appearance = pdfCardAppearance,
                                        levelBadgeLabel = "TOPIC PDF",
                                        onClick = {
                                            onNavigateToPdfViewer(
                                                pdfDoc.pdfUrl,
                                                pdfDoc.title,
                                                currentSubject.id,
                                                currentUnit.id,
                                                topic.id,
                                                topic
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(24.dp))
                    }
                }
            }
        }
    }

    upgradePromptFeature?.let { feature ->
        PremiumUpgradePromptDialog(
            title = "Unlock Premium Content",
            featureName = feature,
            description = "The first Subject on the Home Screen is 100% FREE with all its Units, Topics, Sets, and MCQs! Upgrade to Premium for full access to all other subjects, topics, and mock tests.",
            onDismiss = { upgradePromptFeature = null },
            onUpgradeClick = {
                upgradePromptFeature = null
                onNavigateToSubscription()
            }
        )
    }
}
}

@Composable
fun HierarchyEmptyOrErrorCard(
    title: String,
    subtitle: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        border = BorderStroke(1.5.dp, Color(0xFFE2E8F0)),
        modifier = Modifier
            .fillMaxWidth()
            .premiumTargetAnimation(
                target = com.example.model.AnimatableTarget.EMPTY_ERROR_STATES,
                index = 0
            )
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Default.HourglassEmpty,
                contentDescription = null,
                tint = Color(0xFF94A3B8),
                modifier = Modifier.size(40.dp)
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = title,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = Color(0xFF334155)
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitle,
                fontSize = 12.sp,
                color = Color(0xFF64748B)
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onAction,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, Color(0xFF2563EB))
                ) {
                    Text(
                        text = actionLabel,
                        color = Color(0xFF2563EB),
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp
                    )
                }
            }
        }
    }
}
