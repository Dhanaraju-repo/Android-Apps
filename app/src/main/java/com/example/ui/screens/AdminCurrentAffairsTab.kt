package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import com.example.model.MonthlyCaCardAppearanceConfig
import com.example.util.UniversalCurrentAffairsManager
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.MonthlyCurrentAffairsModel
import com.example.model.HighlightRange
import com.example.ui.components.AdminPaginationControls
import com.example.ui.components.MathAndHighlightText
import com.example.ui.components.AppFhdImage
import com.example.util.AdminFirebaseAuthManager
import com.example.util.FirebaseSyncManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminCurrentAffairsTab() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val months = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    val years = listOf("2024", "2025", "2026", "2027")
    
    // Multi-app selection state
    val allApps = SampleData.appsListState
    var selectedAppIds by remember {
        mutableStateOf(allApps.filter { it.isActive }.map { it.id }.toSet())
    }
    
    var selectedMonth by remember { mutableStateOf("September") }
    var selectedYear by remember { mutableStateOf("2026") }
    var selectedUploadLanguage by remember { mutableStateOf("English") }
    val supportedLanguages = listOf("English", "Telugu", "Hindi", "Kannada", "Tamil", "Marathi")
    
    var jsonInput by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var validationSuccess by remember { mutableStateOf<String?>(null) }
    var parsedPreviewQuestions by remember { mutableStateOf<List<Map<String, Any>>>(emptyList()) }
    
    var uploadOption by remember { mutableStateOf(0) } // 0: Paste, 1: File
    var showEditAppsDialogForCA by remember { mutableStateOf<MonthlyCurrentAffairsModel?>(null) }

    // DUAL UPLOAD SYSTEM STATE (Method A: Legacy, Method B: Multilingual Single JSON)
    var mainUploadMethod by remember { mutableIntStateOf(1) } // Default to the single multilingual upload flow
    var multilingualJsonInput by remember { mutableStateOf("") }
    var multilingualValidationError by remember { mutableStateOf<String?>(null) }
    var multilingualValidationSuccess by remember { mutableStateOf<String?>(null) }
    var multilingualValidationReport by remember { mutableStateOf<UniversalCurrentAffairsManager.ValidationReport?>(null) }
    var multilingualUploadOption by remember { mutableIntStateOf(0) } // 0: Paste, 1: File

    val all13Languages = remember {
        listOf(
            Triple("en", "English", "en-IN"),
            Triple("hi", "Hindi", "hi-IN"),
            Triple("te", "Telugu", "te-IN"),
            Triple("mr", "Marathi", "mr-IN"),
            Triple("bn", "Bengali", "bn-IN"),
            Triple("or", "Odia", "or-IN"),
            Triple("kn", "Kannada", "kn-IN"),
            Triple("ml", "Malayalam", "ml-IN"),
            Triple("ta", "Tamil", "ta-IN"),
            Triple("gu", "Gujarati", "gu-IN"),
            Triple("pa", "Punjabi", "pa-IN"),
            Triple("as", "Assamese", "as-IN"),
            Triple("mni", "Manipuri", "mni-IN")
        )
    }

    // Activation State
    var isActive by remember { mutableStateOf(true) }
    var startDate by remember { mutableStateOf(java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.getDefault()).format(java.util.Date())) }
    var startTime by remember { mutableStateOf("00:00") }
    var endDate by remember { mutableStateOf("9999-12-31") }
    var endTime by remember { mutableStateOf("23:59") }
    var cardImageUrl by remember { mutableStateOf("") }
    var isPublishingMethodA by remember { mutableStateOf(false) }

    val launchCurrentAffairsCropPicker = com.example.ui.components.rememberAdminImageCropPicker(
        spec = com.example.ui.components.UploadImageType.CURRENT_AFFAIRS_CARD
    ) { croppedUri ->
        scope.launch {
            try {
                cardImageUrl = com.example.util.ImageStorageManager.persistPickedImage(
                    context,
                    croppedUri,
                    "ca_wallpaper",
                    awaitCloudSync = true
                )
            } catch (e: Exception) {
                Toast.makeText(context, "Error saving image: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                try {
                    val content = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(it)?.use { inputStream ->
                            inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                                reader.readText()
                            }.trimStart('\uFEFF')
                        } ?: throw IllegalStateException("Unable to open selected file stream.")
                    }
                    jsonInput = content
                    validationError = null
                    validationSuccess = "File loaded successfully. Click 'Validate & Preview' to inspect."
                    uploadOption = 0 // Switch to editor view
                } catch (e: Exception) {
                    validationError = "Error reading file: ${e.message}"
                    validationSuccess = null
                }
            }
        }
    }
    
    val activeAppId by SampleData.currentActiveAppId
    val activeApp = SampleData.getActiveApp()
    val caEditions = SampleData.monthlyCurrentAffairsState.filter {
        it.appId == activeAppId || it.mappedAppIds.contains(activeAppId) || it.mappedAppIds.contains("ALL")
    }
    val caArticles = SampleData.currentAffairsState.filter {
        it.appId == activeAppId || it.mappedAppIds.contains(activeAppId) || it.mappedAppIds.contains("ALL")
    }
    val publishedArticlesCount = caArticles.count { !it.isExternalArticle && !it.isArchived && it.status.equals("PUBLISHED", true) }
    val externalArticlesCount = caArticles.count { it.isExternalArticle && !it.isArchived }
    val postersAndMagsCount = caEditions.sumOf { it.posters.size } + caEditions.count { it.magazine?.hasContent() == true }
    val totalFactsCount = caEditions.sumOf { com.example.util.CurrentAffairsDepartmentEngine.resolveFactsForEdition(it, onlyPublishedForUsers = false).size }
    val totalMcqSetsCount = caEditions.sumOf { it.sets.size }
    val totalPdfsCount = caEditions.count { it.pdfUrl.isNotBlank() }

    var activeCaSectionIndex by remember { mutableStateOf<Int?>(null) }

    androidx.activity.compose.BackHandler(enabled = activeCaSectionIndex != null) {
        activeCaSectionIndex = null
    }

    data class CaGridTool(
        val index: Int,
        val title: String,
        val subtitle: String,
        val badge: String,
        val group: String,
        val icon: androidx.compose.ui.graphics.vector.ImageVector,
        val cardBg: Color,
        val cardBorder: Color,
        val accent: Color,
        val badgeBg: Color
    )

    val caTools = listOf(
        // Group 1: Overview & Editorial
        CaGridTool(
            index = 0,
            title = "Operations Dashboard",
            subtitle = "Monthly editions, KPIs & sample pack",
            badge = "${caEditions.size} Months",
            group = "Overview & Editorial",
            icon = Icons.Default.Dashboard,
            cardBg = Color(0xFFE4F4F0),
            cardBorder = Color(0xFFADD9CE),
            accent = Color(0xFF0F766E),
            badgeBg = Color(0xFFCDEBE3)
        ),
        CaGridTool(
            index = 1,
            title = "Posters & Magazine",
            subtitle = "Monthly showcase banners & issues",
            badge = "$postersAndMagsCount Items",
            group = "Overview & Editorial",
            icon = Icons.Default.AutoStories,
            cardBg = Color(0xFFFFEFE2),
            cardBorder = Color(0xFFF3C69F),
            accent = Color(0xFFC25E1A),
            badgeBg = Color(0xFFFBDAC0)
        ),
        CaGridTool(
            index = 2,
            title = "Articles Studio",
            subtitle = "Create, schedule & publish articles",
            badge = "$publishedArticlesCount Live",
            group = "Overview & Editorial",
            icon = Icons.Default.Article,
            cardBg = Color(0xFFF2EEFC),
            cardBorder = Color(0xFFD5C8F2),
            accent = Color(0xFF6D28D9),
            badgeBg = Color(0xFFE3D9FA)
        ),
        CaGridTool(
            index = 3,
            title = "External Articles",
            subtitle = "Curated news links & web sources",
            badge = "$externalArticlesCount Links",
            group = "Overview & Editorial",
            icon = Icons.Default.Public,
            cardBg = Color(0xFFFAF3E6),
            cardBorder = Color(0xFFE0D1B8),
            accent = Color(0xFF8A4F17),
            badgeBg = Color(0xFFF0DFC2)
        ),
        // Group 2: Facts, MCQs & Study Packs
        CaGridTool(
            index = 4,
            title = "Important Facts",
            subtitle = "Month-wise high-yield revision facts",
            badge = "$totalFactsCount Facts",
            group = "Facts, MCQs & Study Packs",
            icon = Icons.Default.FactCheck,
            cardBg = Color(0xFFEBF5EA),
            cardBorder = Color(0xFFBBDDB8),
            accent = Color(0xFF166534),
            badgeBg = Color(0xFFD4EBD1)
        ),
        CaGridTool(
            index = 5,
            title = "Practice MCQs",
            subtitle = "Multilingual JSON upload & editor",
            badge = "$totalMcqSetsCount Sets",
            group = "Facts, MCQs & Study Packs",
            icon = Icons.Default.Quiz,
            cardBg = Color(0xFFFDECF0),
            cardBorder = Color(0xFFF2BFD0),
            accent = Color(0xFFBE185D),
            badgeBg = Color(0xFFF8D6E1)
        ),
        CaGridTool(
            index = 6,
            title = "Monthly PDFs",
            subtitle = "Upload downloadable PDF digests",
            badge = "$totalPdfsCount PDFs",
            group = "Facts, MCQs & Study Packs",
            icon = Icons.Default.PictureAsPdf,
            cardBg = Color(0xFFFFECE8),
            cardBorder = Color(0xFFF5BDB0),
            accent = Color(0xFFC2410C),
            badgeBg = Color(0xFFFCD6CD)
        ),
        CaGridTool(
            index = 8,
            title = "Quick Study",
            subtitle = "Rapid revision cards & summaries",
            badge = "Revision",
            group = "Facts, MCQs & Study Packs",
            icon = Icons.Default.MenuBook,
            cardBg = Color(0xFFE4F4F0),
            cardBorder = Color(0xFFADD9CE),
            accent = Color(0xFF0F766E),
            badgeBg = Color(0xFFCDEBE3)
        ),
        // Group 3: Curation & Card Styling
        CaGridTool(
            index = 7,
            title = "Latest Feed & Config",
            subtitle = "Top-20 curation, categories & toggles",
            badge = "Settings",
            group = "Curation & Card Styling",
            icon = Icons.Default.DynamicFeed,
            cardBg = Color(0xFFFFEFE2),
            cardBorder = Color(0xFFF3C69F),
            accent = Color(0xFF9A3412),
            badgeBg = Color(0xFFFBDAC0)
        ),
        CaGridTool(
            index = 9,
            title = "Monthly Card Appearance",
            subtitle = "Authoritative Monthly CA card designer",
            badge = "Design",
            group = "Curation & Card Styling",
            icon = Icons.Default.Palette,
            cardBg = Color(0xFFF2EEFC),
            cardBorder = Color(0xFFD5C8F2),
            accent = Color(0xFF6D28D9),
            badgeBg = Color(0xFFE3D9FA)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFFAF6EE))
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Compact Pastel-Premium Current Affairs Header
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFF4E9D8),
            border = BorderStroke(1.2.dp, Color(0xFFDFCEB4)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color(0xFF0F766E)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Newspaper,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Current Affairs Management",
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFF1F2937),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${activeApp.name} • ${caEditions.size} Months • $publishedArticlesCount Articles",
                            fontSize = 11.sp,
                            color = Color(0xFF6B543E),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (activeCaSectionIndex != null) {
                    Surface(
                        onClick = { activeCaSectionIndex = null },
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFFE4F4F0),
                        border = BorderStroke(1.2.dp, Color(0xFF0F766E))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.GridView,
                                contentDescription = "All Current Affairs Tools",
                                tint = Color(0xFF0F766E),
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "All Tools",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color(0xFF064E3B),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                } else {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFE4F4F0),
                        border = BorderStroke(1.dp, Color(0xFFADD9CE))
                    ) {
                        Text(
                            text = "${caTools.size} Tools",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F766E),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }

        if (activeCaSectionIndex == null) {
            // Responsive Grouped Pastel-Premium Grid Hub
            val groupedTools = caTools.groupBy { it.group }
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 600.dp) 3 else 2
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    groupedTools.forEach { (groupTitle, groupItems) ->
                        Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(horizontal = 2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xFF0F766E))
                                )
                                Text(
                                    text = groupTitle.uppercase(),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Color(0xFF6B543E),
                                    letterSpacing = 0.6.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }

                            val rows = groupItems.chunked(columns)
                            rows.forEach { rowTools ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowTools.forEach { tool ->
                                        Surface(
                                            onClick = { activeCaSectionIndex = tool.index },
                                            shape = RoundedCornerShape(14.dp),
                                            color = tool.cardBg,
                                            border = BorderStroke(1.2.dp, tool.cardBorder),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(11.dp),
                                                verticalArrangement = Arrangement.spacedBy(7.dp)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(30.dp)
                                                            .clip(RoundedCornerShape(9.dp))
                                                            .background(tool.accent),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = tool.icon,
                                                            contentDescription = tool.title,
                                                            tint = Color.White,
                                                            modifier = Modifier.size(16.dp)
                                                        )
                                                    }
                                                    Surface(
                                                        shape = RoundedCornerShape(7.dp),
                                                        color = tool.badgeBg
                                                    ) {
                                                        Text(
                                                            text = tool.badge,
                                                            fontSize = 9.5.sp,
                                                            fontWeight = FontWeight.ExtraBold,
                                                            color = tool.accent,
                                                            maxLines = 1,
                                                            softWrap = false,
                                                            overflow = TextOverflow.Ellipsis,
                                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                        )
                                                    }
                                                }

                                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                    Text(
                                                        text = tool.title,
                                                        fontSize = 13.sp,
                                                        fontWeight = FontWeight.ExtraBold,
                                                        color = Color(0xFF1F2937),
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = tool.subtitle,
                                                        fontSize = 10.5.sp,
                                                        color = Color(0xFF4B5563),
                                                        lineHeight = 14.sp,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }

                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = "Open",
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Bold,
                                                        color = tool.accent,
                                                        maxLines = 1,
                                                        softWrap = false
                                                    )
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                                        contentDescription = null,
                                                        tint = tool.accent,
                                                        modifier = Modifier.size(13.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    repeat(columns - rowTools.size) {
                                        Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            // Compact Quick-Switch Chip Strip when inside a Current Affairs tool
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(caTools, key = { it.index }) { tool ->
                    val isSelected = activeCaSectionIndex == tool.index
                    Surface(
                        onClick = { activeCaSectionIndex = tool.index },
                        shape = RoundedCornerShape(10.dp),
                        color = if (isSelected) tool.accent else tool.cardBg,
                        border = BorderStroke(
                            if (isSelected) 1.5.dp else 1.dp,
                            if (isSelected) tool.accent else tool.cardBorder
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = tool.icon,
                                contentDescription = null,
                                tint = if (isSelected) Color.White else tool.accent,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = tool.title,
                                fontSize = 11.5.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                color = if (isSelected) Color.White else Color(0xFF1F2937),
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            when (activeCaSectionIndex) {
                0 -> {
                    AdminCaDashboardSection(
                        onSelectDepartmentTab = { targetTab -> activeCaSectionIndex = targetTab }
                    )
                }
                1 -> {
                    AdminCaPosterMagazineSection()
                }
                2 -> {
                    AdminCaArticlesSection()
                }
                3 -> {
                    AdminCaExternalArticlesSection()
                }
                4 -> {
                    AdminCaImportantFactsSection()
                }
                5 -> {
                    // Single-Language & Universal Multilingual MCQ JSON Upload (Preserved) + Inline Question Editor
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF2EEFC),
                        border = BorderStroke(1.2.dp, Color(0xFFD5C8F2)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Language,
                            contentDescription = null,
                            tint = Color(0xFF4338CA),
                            modifier = Modifier.size(22.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Current Affairs is published in each selected app's configured medium",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.5.sp,
                                color = Color(0xFF1E1B4B)
                            )
                            Text(
                                text = "Use the multilingual upload for mixed-medium selections. The legacy single-language path must match every selected app's medium.",
                                fontSize = 11.5.sp,
                                color = Color(0xFF4338CA)
                            )
                        }
                    }
                }

                // 1. SELECT TARGET APPS (Multi-App Selection)
                Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "1. Select Target Apps for Publishing",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color(0xFF0F172A)
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "Choose which exam apps will receive this Current Affairs compilation",
                            fontSize = 12.sp,
                            color = Color(0xFF64748B)
                        )
                    }
                    
                    val allSelected = selectedAppIds.size == allApps.size && allApps.isNotEmpty()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clickable {
                                if (allSelected) selectedAppIds = emptySet()
                                else selectedAppIds = allApps.map { it.id }.toSet()
                            }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    ) {
                        Checkbox(
                            checked = allSelected,
                            onCheckedChange = { checked ->
                                if (checked) selectedAppIds = allApps.map { it.id }.toSet()
                                else selectedAppIds = emptySet()
                            },
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = "Select All",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF2563EB)
                        )
                    }
                }
                
                // Search & Paginated App selection checkboxes / cards (25 per page to prevent 662-item freeze)
                var appSearchQuery by remember { mutableStateOf("") }
                var appPage by remember(appSearchQuery) { mutableIntStateOf(0) }
                var appPageSize by remember { mutableIntStateOf(25) }
                val filteredApps = remember(allApps.size, appSearchQuery) {
                    val q = appSearchQuery.trim().lowercase()
                    if (q.isEmpty()) allApps.toList()
                    else allApps.filter {
                        it.name.lowercase().contains(q) ||
                            it.code.lowercase().contains(q) ||
                            it.examCategory.lowercase().contains(q) ||
                            it.id.lowercase().contains(q)
                    }
                }
                val pagedApps = remember(filteredApps, appPage, appPageSize) {
                    val start = (appPage * appPageSize).coerceAtMost(filteredApps.size)
                    val end = (start + appPageSize).coerceAtMost(filteredApps.size)
                    filteredApps.subList(start, end)
                }

                OutlinedTextField(
                    value = appSearchQuery,
                    onValueChange = { appSearchQuery = it },
                    placeholder = { Text("Search target exam apps (${allApps.size} total)...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp)) },
                    trailingIcon = {
                        if (appSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { appSearchQuery = "" }, modifier = Modifier.size(24.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Clear", modifier = Modifier.size(14.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                )

                AdminPaginationControls(
                    currentPage = appPage,
                    totalItems = filteredApps.size,
                    pageSize = appPageSize,
                    onPageChange = { appPage = it },
                    onPageSizeChange = {
                        appPageSize = it
                        appPage = 0
                    }
                )

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    pagedApps.forEach { app ->
                        val isSelected = selectedAppIds.contains(app.id)
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) Color(0xFFEFF6FF) else Color(0xFFF8FAFC),
                            border = BorderStroke(
                                1.dp,
                                if (isSelected) Color(0xFF3B82F6) else Color(0xFFE2E8F0)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedAppIds = if (isSelected) {
                                        selectedAppIds - app.id
                                    } else {
                                        selectedAppIds + app.id
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { checked ->
                                            selectedAppIds = if (checked) {
                                                selectedAppIds + app.id
                                            } else {
                                                selectedAppIds - app.id
                                            }
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = app.name,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                color = Color(0xFF1E293B),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            Surface(
                                                color = Color(app.primaryColorHex).copy(alpha = 0.15f),
                                                shape = RoundedCornerShape(4.dp)
                                            ) {
                                                Text(
                                                    text = app.code.ifBlank { app.id },
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = Color(app.primaryColorHex),
                                                    maxLines = 1,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = "ID: ${app.id} • ${app.examCategory}",
                                            fontSize = 11.5.sp,
                                            color = Color(0xFF64748B),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = "Selected",
                                        tint = Color(0xFF2563EB),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                
                if (selectedAppIds.isEmpty()) {
                    Text(
                        text = "⚠️ Please select at least one app to publish.",
                        color = Color(0xFFDC2626),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Text(
                        text = "✓ ${selectedAppIds.size} Apps selected for publishing",
                        color = Color(0xFF16A34A),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        
        // 2. TARGET MONTH & YEAR
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("2. Publication Settings", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    // Month Dropdown
                    var monthExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = monthExpanded,
                        onExpandedChange = { monthExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedMonth,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Month") },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = monthExpanded) },
                            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
                        )
                        ExposedDropdownMenu(
                            expanded = monthExpanded,
                            onDismissRequest = { monthExpanded = false },
                            containerColor = Color.White
                        ) {
                            months.forEach { m ->
                                DropdownMenuItem(
                                    text = { Text(m) },
                                    onClick = {
                                        selectedMonth = m
                                        monthExpanded = false
                                    }
                                )
                            }
                        }
                    }
                    
                    // Year Dropdown
                    var yearExpanded by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = yearExpanded,
                        onExpandedChange = { yearExpanded = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = selectedYear,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Year") },
                            modifier = Modifier.menuAnchor().fillMaxWidth(),
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = yearExpanded) },
                            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors()
                        )
                        ExposedDropdownMenu(
                            expanded = yearExpanded,
                            onDismissRequest = { yearExpanded = false },
                            containerColor = Color.White
                        ) {
                            years.forEach { y ->
                                DropdownMenuItem(
                                    text = { Text(y) },
                                    onClick = {
                                        selectedYear = y
                                        yearExpanded = false
                                    }
                                )
                            }
                        }
                    }
                }

                if (mainUploadMethod == 0) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Legacy single-language upload",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = Color(0xFF0F172A)
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(supportedLanguages) { lang ->
                                val isSelected = selectedUploadLanguage.equals(lang, ignoreCase = true)
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { selectedUploadLanguage = lang },
                                    label = {
                                        Text(
                                            text = lang,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            fontSize = 12.sp
                                        )
                                    },
                                    leadingIcon = if (isSelected) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(15.dp)
                                            )
                                        }
                                    } else null
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = Color(0xFFF1F5F9))

                // Activation Controls
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Enable Compilation Immediately", fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
                            Text("Visible to students after publishing", fontSize = 11.sp, color = Color.Gray)
                        }
                        Switch(
                            checked = isActive,
                            onCheckedChange = { isActive = it }
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = startDate,
                            onValueChange = { startDate = it },
                            label = { Text("Start Date") },
                            placeholder = { Text("YYYY-MM-DD") },
                            modifier = Modifier.weight(1f),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
                        )
                        OutlinedTextField(
                            value = startTime,
                            onValueChange = { startTime = it },
                            label = { Text("Start Time") },
                            placeholder = { Text("HH:mm") },
                            modifier = Modifier.weight(0.7f),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(
                            value = endDate,
                            onValueChange = { endDate = it },
                            label = { Text("End Date") },
                            placeholder = { Text("YYYY-MM-DD") },
                            modifier = Modifier.weight(1f),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
                        )
                        OutlinedTextField(
                            value = endTime,
                            onValueChange = { endTime = it },
                            label = { Text("End Time") },
                            placeholder = { Text("HH:mm") },
                            modifier = Modifier.weight(0.7f),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp)
                        )
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9))

                    // Wallpaper Selection
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Card Background Wallpaper (Optional)",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.5.sp,
                            color = Color(0xFF0F172A)
                        )
                        
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = cardImageUrl,
                                onValueChange = { cardImageUrl = it },
                                label = { Text("Wallpaper URL or Path") },
                                placeholder = { Text("https://example.com/image.jpg") },
                                modifier = Modifier.weight(1f),
                                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
                                trailingIcon = {
                                    if (cardImageUrl.isNotEmpty()) {
                                        IconButton(onClick = { cardImageUrl = "" }) {
                                            Icon(Icons.Default.Clear, contentDescription = "Clear", modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                            )
                            
                            Button(
                                onClick = {
                                    launchCurrentAffairsCropPicker()
                                },
                                modifier = Modifier.height(56.dp).padding(top = 4.dp),
                                shape = RoundedCornerShape(8.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF475569))
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Gallery", fontSize = 12.sp)
                            }
                        }
                        
                        if (cardImageUrl.isNotEmpty()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(top = 4.dp)
                            ) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (cardImageUrl.startsWith("http")) "Remote URL linked" else "Local image selected",
                                    fontSize = 11.sp,
                                    color = Color(0xFF16A34A),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
        
        // 3. Single Current Affairs upload
        Card(
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = Color.White),
            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text("3. Single Current Affairs Upload & Validation", fontWeight = FontWeight.Bold, fontSize = 15.sp)

                Text(
                    "Upload one multilingual JSON and optionally attach one monthly PDF.",
                    fontSize = 12.sp,
                    color = Color(0xFF475569)
                )

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val isNarrow = maxWidth < 480.dp
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF1F5F9),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isNarrow) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(4.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (mainUploadMethod == 0) Color.White else Color.Transparent,
                                    shadowElevation = if (mainUploadMethod == 0) 2.dp else 0.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { mainUploadMethod = 0 }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FormatListBulleted,
                                            contentDescription = null,
                                            tint = if (mainUploadMethod == 0) Color(0xFF2563EB) else Color(0xFF64748B),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Method A: Single-Language Upload (Legacy)",
                                            fontSize = 12.sp,
                                            fontWeight = if (mainUploadMethod == 0) FontWeight.Bold else FontWeight.Medium,
                                            color = if (mainUploadMethod == 0) Color(0xFF1E293B) else Color(0xFF64748B)
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (mainUploadMethod == 1) Color.White else Color.Transparent,
                                    shadowElevation = if (mainUploadMethod == 1) 2.dp else 0.dp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { mainUploadMethod = 1 }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Translate,
                                            contentDescription = null,
                                            tint = if (mainUploadMethod == 1) Color(0xFF16A34A) else Color(0xFF64748B),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "Method B: Multilingual JSON Upload (All 13 Languages)",
                                            fontSize = 12.sp,
                                            fontWeight = if (mainUploadMethod == 1) FontWeight.Bold else FontWeight.Medium,
                                            color = if (mainUploadMethod == 1) Color(0xFF1E293B) else Color(0xFF64748B)
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(modifier = Modifier.padding(4.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (mainUploadMethod == 0) Color.White else Color.Transparent,
                                    shadowElevation = if (mainUploadMethod == 0) 2.dp else 0.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { mainUploadMethod = 0 }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.FormatListBulleted,
                                            contentDescription = null,
                                            tint = if (mainUploadMethod == 0) Color(0xFF2563EB) else Color(0xFF64748B),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Method A: Single-Language Upload (Legacy)",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (mainUploadMethod == 0) FontWeight.Bold else FontWeight.Medium,
                                            color = if (mainUploadMethod == 0) Color(0xFF1E293B) else Color(0xFF64748B)
                                        )
                                    }
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = if (mainUploadMethod == 1) Color.White else Color.Transparent,
                                    shadowElevation = if (mainUploadMethod == 1) 2.dp else 0.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { mainUploadMethod = 1 }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Translate,
                                            contentDescription = null,
                                            tint = if (mainUploadMethod == 1) Color(0xFF16A34A) else Color(0xFF64748B),
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = "Method B: Multilingual JSON Upload (All 13 Languages)",
                                            fontSize = 11.5.sp,
                                            fontWeight = if (mainUploadMethod == 1) FontWeight.Bold else FontWeight.Medium,
                                            color = if (mainUploadMethod == 1) Color(0xFF1E293B) else Color(0xFF64748B)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                if (mainUploadMethod == 0) {
                    // METHOD A: EXISTING LANGUAGE-WISE UPLOAD (LEGACY)
                    TabRow(
                        selectedTabIndex = uploadOption,
                        containerColor = Color.Transparent,
                        contentColor = MaterialTheme.colorScheme.primary,
                        divider = {}
                    ) {
                        Tab(
                            selected = uploadOption == 0,
                            onClick = { uploadOption = 0 },
                            text = { 
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Paste JSON")
                                }
                            }
                        )
                        Tab(
                            selected = uploadOption == 1,
                            onClick = { uploadOption = 1 },
                            text = { 
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Upload JSON File")
                                }
                            }
                        )
                    }

                    if (uploadOption == 1) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                                .background(Color(0xFFF1F5F9), RoundedCornerShape(8.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Button(
                                    onClick = { filePickerLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF475569))
                                ) {
                                    Icon(Icons.Default.UploadFile, contentDescription = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Select JSON File")
                                }
                                Text("Imports JSON array directly from local storage", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "JSON Array of MCQs:",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.Gray
                            )
                            TextButton(
                                onClick = {
                                    jsonInput = """
{
  "title": "August 2025 Current Affairs - 25 MCQs",
  "language": "English",
  "questions": [
    {
      "question": "What was the repo rate retained by the RBI Monetary Policy Committee in August 2025?",
      "options": [
        "5.00%",
        "5.25%",
        "5.50%",
        "5.75%"
      ],
      "explanation": "The RBI Monetary Policy Committee kept the repo rate unchanged at 5.50% in August 2025."
    },
    {
      "question": "What was India's real GDP growth rate in Q1 of FY 2025-26, according to the August 2025 data?",
      "options": [
        "6.5%",
        "7.0%",
        "7.8%",
        "8.4%"
      ],
      "explanation": "India's real GDP grew by 7.8% in the first quarter of FY 2025-26."
    },
    {
      "question": "On which date was National Space Day celebrated in India in 2025?",
      "options": [
        "15 August",
        "23 August",
        "24 August",
        "29 August"
      ],
      "explanation": "National Space Day was celebrated on 23 August 2025. The 2025 theme was 'Aryabhatta to Gaganyaan: Ancient Wisdom to Infinite Possibilities'."
    }
  ]
}
                                    """.trimIndent()
                                    validationError = null
                                    validationSuccess = null
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text("Load Sample Template", fontSize = 11.sp)
                            }
                        }
                        
                        OutlinedTextField(
                            value = jsonInput,
                            onValueChange = { 
                                jsonInput = it
                                validationError = null
                                validationSuccess = null
                                parsedPreviewQuestions = emptyList()
                            },
                            modifier = Modifier.fillMaxWidth().height(180.dp),
                            placeholder = { Text("Paste JSON array or questions list here...") },
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                        )
                    }

                    // Validation Status Area
                    if (validationError != null) {
                        Surface(
                            color = Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFFFECACA)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Error, contentDescription = null, tint = Color(0xFFDC2626))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(validationError!!, color = Color(0xFFDC2626), fontSize = 12.5.sp)
                            }
                        }
                    }

                    if (validationSuccess != null) {
                        Surface(
                            color = Color(0xFFF0FDF4),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFFBBF7D0)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF16A34A))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(validationSuccess!!, color = Color(0xFF16A34A), fontSize = 12.5.sp)
                            }
                        }
                    }
                    
                    // Action Buttons
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(
                            onClick = {
                                if (jsonInput.isBlank()) {
                                    validationError = "Please enter or paste JSON content to validate."
                                    return@OutlinedButton
                                }
                                val inputSnapshot = jsonInput
                                val curMonth = selectedMonth
                                val curYear = selectedYear
                                scope.launch {
                                    try {
                                        val resultTriple = withContext(Dispatchers.Default) {
                                            val trimmed = inputSnapshot.trim()
                                            var extractedTitle = ""
                                            var detectedM = curMonth
                                            var detectedY = curYear
                                            val arr = if (trimmed.startsWith("[")) {
                                                JSONArray(trimmed)
                                            } else if (trimmed.startsWith("{")) {
                                                val obj = JSONObject(trimmed)
                                                extractedTitle = obj.optString("title", "")
                                                if (extractedTitle.isNotBlank()) {
                                                    for (m in months) {
                                                        if (extractedTitle.contains(m, ignoreCase = true)) {
                                                            detectedM = m
                                                            break
                                                        }
                                                    }
                                                    val yMatch = Regex("""\b(202\d|203\d)\b""").find(extractedTitle)
                                                    if (yMatch != null && years.contains(yMatch.value)) {
                                                        detectedY = yMatch.value
                                                    }
                                                }
                                                when {
                                                    obj.has("questions") -> obj.getJSONArray("questions")
                                                    obj.has("mcqs") -> obj.getJSONArray("mcqs")
                                                    obj.has("data") -> obj.getJSONArray("data")
                                                    obj.has("items") -> obj.getJSONArray("items")
                                                    else -> throw IllegalArgumentException("Root JSON object must contain 'questions' or 'mcqs' array.")
                                                }
                                            } else {
                                                throw IllegalArgumentException("Invalid format: Must be a JSON array or object.")
                                            }

                                            val total = arr.length()
                                            val totalSets = (total + 9) / 10
                                            val optionLetters = listOf("A", "B", "C", "D", "E", "F")
                                            val previewList = mutableListOf<Map<String, Any>>()

                                            for (i in 0 until minOf(3, total)) {
                                                val q = arr.getJSONObject(i)
                                                val text = q.optString("questionText", q.optString("question", "Question ${i + 1}"))
                                                val exp = q.optString("explanation", q.optString("expl", ""))

                                                val optionsMap = mutableMapOf<String, String>()
                                                if (q.has("options")) {
                                                    val optRaw = q.get("options")
                                                    if (optRaw is JSONArray) {
                                                        for (idx in 0 until optRaw.length()) {
                                                            optionsMap[optionLetters.getOrElse(idx) { ('A' + idx).toString() }] = optRaw.getString(idx)
                                                        }
                                                    } else if (optRaw is JSONObject) {
                                                        val keys = optRaw.keys()
                                                        while (keys.hasNext()) {
                                                            val k = keys.next().uppercase()
                                                            optionsMap[k] = optRaw.optString(k, "")
                                                        }
                                                    }
                                                }

                                                var ans = q.optString("correctOption", q.optString("answer", "")).trim().uppercase()
                                                if (ans.isEmpty() && exp.isNotBlank() && optionsMap.isNotEmpty()) {
                                                    val matches = optionsMap.filter { (_, optText) ->
                                                        optText.isNotBlank() && exp.contains(optText, ignoreCase = true)
                                                    }
                                                    ans = matches.maxByOrNull { it.value.length }?.key ?: "A"
                                                } else if (ans.isEmpty()) {
                                                    ans = "A"
                                                }

                                                previewList.add(mapOf("text" to text, "ans" to ans, "exp" to exp))
                                            }
                                            val detectedMonthYear = if (extractedTitle.isNotBlank()) " | Detected: $detectedM $detectedY" else ""
                                            val msg = "✓ Valid format: $total MCQs ready$detectedMonthYear. Will be organized into $totalSets Sets (max 10 Qs/set)."
                                            Triple(previewList, Pair(detectedM, detectedY), msg)
                                        }
                                        selectedMonth = resultTriple.second.first
                                        selectedYear = resultTriple.second.second
                                        parsedPreviewQuestions = resultTriple.first
                                        validationError = null
                                        validationSuccess = resultTriple.third
                                    } catch (e: Exception) {
                                        validationError = "Invalid JSON: ${e.message}"
                                        validationSuccess = null
                                        parsedPreviewQuestions = emptyList()
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Validate & Preview")
                        }

                        Button(
                            onClick = {
                                if (isPublishingMethodA) return@Button
                                if (selectedAppIds.isEmpty()) {
                                    validationError = "Please select at least one target app."
                                    return@Button
                                }
                                if (jsonInput.isBlank()) {
                                    validationError = "JSON content is empty."
                                    return@Button
                                }
                                val cleanedJson = jsonInput.trimStart('\uFEFF')
                                val inputObject = runCatching { JSONObject(cleanedJson) }.getOrNull()
                                val isUniversalJson = inputObject?.has("languages") == true ||
                                    inputObject?.optJSONArray("questions")?.optJSONObject(0)?.has("translations") == true
                                if (!isUniversalJson) {
                                    val uploadLanguageCode = UniversalCurrentAffairsManager
                                        .resolveMediumMapping(selectedUploadLanguage).bcp47Code
                                    val mismatchedApps = allApps.filter { app ->
                                        selectedAppIds.contains(app.id) &&
                                            UniversalCurrentAffairsManager.detectAppMedium(app).bcp47Code != uploadLanguageCode
                                    }
                                    if (mismatchedApps.isNotEmpty()) {
                                        validationError =
                                            "Single-language content is $uploadLanguageCode, but selected apps include other mediums. Use the multilingual upload or select only matching apps."
                                        validationSuccess = null
                                        return@Button
                                    }
                                }
                                val inputSnapshot = cleanedJson
                                val targetIdsSnapshot = selectedAppIds.toList()
                                scope.launch {
                                    isPublishingMethodA = true
                                    try {
                                        val activeId = SampleData.currentActiveAppId.value
                                        val primaryAppId = targetIdsSnapshot.firstOrNull() ?: activeId
                                        val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(
                                            context = context,
                                            appId = primaryAppId
                                        )
                                        if (authCheck.isFailure) {
                                            validationError = "❌ ${authCheck.exceptionOrNull()?.message ?: "Firebase Admin authorization required."}"
                                            validationSuccess = null
                                            return@launch
                                        }

                                        val result = SampleData.processCurrentAffairsMcqsAndAwait(
                                            jsonString = inputSnapshot,
                                            month = selectedMonth,
                                            year = selectedYear,
                                            targetAppIds = targetIdsSnapshot,
                                            isActive = isActive,
                                            startDate = startDate,
                                            startTime = startTime,
                                            endDate = endDate,
                                            endTime = endTime,
                                            cardImageUrl = cardImageUrl,
                                            selectedLanguage = selectedUploadLanguage
                                        )

                                        if (result.isSuccess) {
                                            val count = result.getOrNull() ?: 0
                                            val targetNames = allApps.filter { selectedAppIds.contains(it.id) }.take(5).joinToString(", ") { it.name } +
                                                if (selectedAppIds.size > 5) " (+${selectedAppIds.size - 5} more)" else ""
                                            val setsCount = (count + 9) / 10

                                            validationSuccess = "🎉 Successfully published & synced $count Current Affairs MCQs ($setsCount Sets) to: $targetNames!"
                                            validationError = null
                                            parsedPreviewQuestions = emptyList()
                                            Toast.makeText(context, "Published & confirmed sync to ${selectedAppIds.size} apps!", Toast.LENGTH_SHORT).show()
                                            jsonInput = "" // Clear only after confirmed sync
                                        } else {
                                            val error = result.exceptionOrNull()?.message ?: "Unknown error"
                                            validationError = "❌ Publishing failed: $error"
                                            validationSuccess = null
                                        }
                                    } finally {
                                        isPublishingMethodA = false
                                    }
                                }
                            },
                            enabled = !isPublishingMethodA,
                            modifier = Modifier.weight(1.2f),
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isPublishingMethodA) "Publishing..." else "Publish to (${selectedAppIds.size}) Apps")
                        }
                    }
                    
                    // Parsed Questions Preview Snippets
                    if (parsedPreviewQuestions.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(Color(0xFFF8FAFC), RoundedCornerShape(8.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Sample Question Preview (${parsedPreviewQuestions.size} shown):",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF334155)
                            )
                            parsedPreviewQuestions.forEachIndexed { idx, q ->
                                Surface(
                                    color = Color.White,
                                    shape = RoundedCornerShape(6.dp),
                                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(10.dp)) {
                                        MathAndHighlightText(
                                            text = "${idx + 1}. ${q["text"]}",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = Color(0xFF0F172A)
                                        )
                                        Row(modifier = Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "Correct: Option ${q["ans"]}",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = Color(0xFF16A34A)
                                            )
                                            if ((q["exp"] as? String)?.isNotBlank() == true) {
                                                Spacer(modifier = Modifier.width(6.dp))
                                                MathAndHighlightText(
                                                    text = "• Exp: ${q["exp"]}",
                                                    fontSize = 10.5.sp,
                                                    color = Color(0xFF64748B)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    // METHOD B: NEW SINGLE MULTILINGUAL JSON UPLOAD (ALL 13 LANGUAGES)
                    MultilingualUploadSection(
                        selectedMonth = selectedMonth,
                        selectedYear = selectedYear,
                        isActive = isActive,
                        startDate = startDate,
                        startTime = startTime,
                        endDate = endDate,
                        endTime = endTime,
                        cardImageUrl = cardImageUrl,
                        allApps = allApps,
                        selectedAppIds = selectedAppIds,
                        all13Languages = all13Languages
                    )
                }
            }
        }
        
        // 4. EXISTING PUBLISHED CURRENT AFFAIRS LIST
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Published Monthly Compilations",
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0F172A),
                modifier = Modifier.padding(top = 8.dp)
            )
            Surface(
                color = Color(0xFFE0E7FF),
                shape = CircleShape
            ) {
                Text(
                    text = "${SampleData.monthlyCurrentAffairsState.size} Months Active",
                    color = Color(0xFF3730A3),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        
        val monthlyCA = SampleData.monthlyCurrentAffairsState
        if (monthlyCA.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("No Current Affairs data available yet.", color = Color.Gray)
            }
        } else {
            monthlyCA.forEach { ca ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Wallpaper Thumbnail (Compact 48dp)
                            Card(
                                shape = RoundedCornerShape(8.dp),
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier.size(48.dp)
                            ) {
                                if (ca.cardImageUrl.isNotBlank()) {
                                    coil.compose.AsyncImage(
                                        model = if (ca.cardImageUrl.startsWith("http")) ca.cardImageUrl else java.io.File(ca.cardImageUrl),
                                        contentDescription = "Thumbnail",
                                        modifier = Modifier.fillMaxSize(),
                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop
                                    )
                                } else {
                                    Box(modifier = Modifier.fillMaxSize().background(Color(0xFFF1F5F9)), contentAlignment = Alignment.Center) {
                                        Icon(Icons.Default.Image, contentDescription = null, tint = Color(0xFF94A3B8), modifier = Modifier.size(20.dp))
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = ca.title,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.5.sp,
                                    color = Color(0xFF0F172A),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val status = ca.getStatus()
                                val statusColor = when (status) {
                                    com.example.model.PromotionStatus.ACTIVE -> Color(0xFF16A34A)
                                    com.example.model.PromotionStatus.SCHEDULED -> Color(0xFF2563EB)
                                    com.example.model.PromotionStatus.EXPIRED -> Color(0xFFDC2626)
                                    com.example.model.PromotionStatus.INACTIVE -> Color(0xFF94A3B8)
                                }
                                val totalQuestions = if (ca.questions.isNotEmpty()) ca.questions.size else ca.sets.sumOf { it.questions.size }
                                val caLanguage = ca.sets.asSequence().flatMap { it.questions.asSequence() }.firstOrNull()?.language?.takeIf { it.isNotBlank() } ?: "English"
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    modifier = Modifier.padding(top = 2.dp)
                                ) {
                                    Surface(
                                        color = statusColor.copy(alpha = 0.12f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = status.name,
                                            color = statusColor,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Surface(
                                        color = Color(0xFFEEF2FF),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            text = caLanguage.uppercase(),
                                            color = Color(0xFF4338CA),
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text(
                                        text = "$totalQuestions Questions",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color(0xFF475569)
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                IconButton(
                                    onClick = { showEditAppsDialogForCA = ca },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Settings,
                                        contentDescription = "Edit Metadata & Apps",
                                        tint = Color(0xFF2563EB),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { SampleData.deleteMonthlyCurrentAffairs(ca.id) },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete from all apps",
                                        tint = Color(0xFFDC2626),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        // Published To: Horizontal Wrapping Badges
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Published To: ",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF64748B),
                                modifier = Modifier.padding(end = 4.dp)
                            )
                            if (ca.mappedAppIds.isEmpty()) {
                                Surface(
                                    color = Color(0xFFFEF3C7),
                                    shape = RoundedCornerShape(4.dp)
                                ) {
                                    Text(
                                        text = "All Apps (Global)",
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFB45309),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                            } else {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    items(ca.mappedAppIds) { targetId ->
                                        val app = allApps.find { it.id == targetId }
                                        // Compact horizontal badge label (e.g. "APPSC (EN)" instead of vertically wrapping multi-word)
                                        val label = app?.shortName?.ifBlank { app.name } ?: targetId
                                        val appColor = Color(app?.primaryColorHex ?: 0xFF2563EB)
                                        Surface(
                                            color = appColor.copy(alpha = 0.12f),
                                            shape = RoundedCornerShape(4.dp),
                                            border = BorderStroke(0.8.dp, appColor.copy(alpha = 0.3f))
                                        ) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            ) {
                                                Text(
                                                    text = label,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = appColor,
                                                    maxLines = 1
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = "Unlink from $label",
                                                    tint = appColor,
                                                    modifier = Modifier
                                                        .size(11.dp)
                                                        .clickable {
                                                            SampleData.unlinkMonthlyCurrentAffairFromApp(ca.id, targetId)
                                                            Toast.makeText(context, "Unlinked from $label", Toast.LENGTH_SHORT).show()
                                                        }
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
        }
        Spacer(modifier = Modifier.height(14.dp))
        AdminCaMcqEditorSection()
    }
            6 -> {
                AdminCaMonthlyPdfSection()
            }
            7 -> {
                AdminCaLatestAndSettingsSection()
            }
            8 -> {
                AdminCaQuickStudySection()
            }
            9 -> {
                MonthlyCaAppearancePanel()
            }
        }
        }
    }

    // Edit Current Affairs Metadata Dialog
    if (showEditAppsDialogForCA != null) {
        val ca = showEditAppsDialogForCA!!
        var tempTitle by remember(ca.id) { mutableStateOf(ca.title) }
        var tempDisplayOrder by remember(ca.id) { mutableStateOf(ca.displayOrder.toString()) }
        var tempWallpaper by remember(ca.id) { mutableStateOf(ca.cardImageUrl) }
        var tempIsActive by remember(ca.id) { mutableStateOf(ca.isActive) }
        var tempMapped by remember(ca.id) { mutableStateOf(ca.mappedAppIds.toSet()) }
        var tempStartD by remember(ca.id) { mutableStateOf(ca.startDate) }
        var tempStartT by remember(ca.id) { mutableStateOf(ca.startTime) }
        var tempEndD by remember(ca.id) { mutableStateOf(ca.endDate) }
        var tempEndT by remember(ca.id) { mutableStateOf(ca.endTime) }

        val launchEditCurrentAffairsCropPicker = com.example.ui.components.rememberAdminImageCropPicker(
            spec = com.example.ui.components.UploadImageType.CURRENT_AFFAIRS_CARD
        ) { croppedUri ->
            scope.launch {
                try {
                    tempWallpaper = com.example.util.ImageStorageManager.persistPickedImage(
                        context,
                        croppedUri,
                        "ca_wallpaper_edit",
                        awaitCloudSync = true
                    )
                } catch (e: Exception) {
                    Toast.makeText(context, "Error saving image: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }

        AlertDialog(
            onDismissRequest = { showEditAppsDialogForCA = null },
            title = {
                Text(
                    text = "Edit Compilation Metadata",
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.verticalScroll(rememberScrollState())
                ) {
                    OutlinedTextField(
                        value = tempTitle,
                        onValueChange = { tempTitle = it },
                        label = { Text("Compilation Title") },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.5.sp)
                    )
                    OutlinedTextField(
                        value = tempDisplayOrder,
                        onValueChange = { tempDisplayOrder = it.filter { ch -> ch.isDigit() } },
                        label = { Text("Display Order") },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.5.sp)
                    )

                    // Wallpaper Edit
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Card Wallpaper", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = tempWallpaper,
                                onValueChange = { tempWallpaper = it },
                                label = { Text("URL or Local Path") },
                                modifier = Modifier.weight(1f),
                                textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                            )
                            IconButton(
                                onClick = {
                                    launchEditCurrentAffairsCropPicker()
                                }
                            ) {
                                Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Pick Image", tint = Color(0xFF2563EB))
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Status: ${if (tempIsActive) "Active" else "Inactive"}", fontSize = 13.5.sp)
                        Switch(checked = tempIsActive, onCheckedChange = { tempIsActive = it })
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = tempStartD,
                            onValueChange = { tempStartD = it },
                            label = { Text("Start Date") },
                            modifier = Modifier.weight(1f),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                        )
                        OutlinedTextField(
                            value = tempStartT,
                            onValueChange = { tempStartT = it },
                            label = { Text("Start Time") },
                            modifier = Modifier.weight(0.7f),
                            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                        )
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9))

                    Text("App Visibility (${tempMapped.size}/${allApps.size} selected)", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    var dialogAppQuery by remember { mutableStateOf("") }
                    var dialogAppPage by remember(dialogAppQuery) { mutableIntStateOf(0) }
                    val filteredDialogApps = remember(allApps.size, dialogAppQuery) {
                        val q = dialogAppQuery.trim().lowercase()
                        if (q.isEmpty()) allApps.toList()
                        else allApps.filter { it.name.lowercase().contains(q) || it.code.lowercase().contains(q) }
                    }
                    val pagedDialogApps = remember(filteredDialogApps, dialogAppPage) {
                        val start = (dialogAppPage * 25).coerceAtMost(filteredDialogApps.size)
                        val end = (start + 25).coerceAtMost(filteredDialogApps.size)
                        filteredDialogApps.subList(start, end)
                    }
                    OutlinedTextField(
                        value = dialogAppQuery,
                        onValueChange = { dialogAppQuery = it },
                        placeholder = { Text("Search apps...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    AdminPaginationControls(
                        currentPage = dialogAppPage,
                        totalItems = filteredDialogApps.size,
                        pageSize = 25,
                        onPageChange = { dialogAppPage = it }
                    )
                    pagedDialogApps.forEach { app ->
                        val isChecked = tempMapped.contains(app.id)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    tempMapped = if (isChecked) tempMapped - app.id else tempMapped + app.id
                                }
                        ) {
                            Checkbox(
                                checked = isChecked,
                                onCheckedChange = { checked ->
                                    tempMapped = if (checked) tempMapped + app.id else tempMapped - app.id
                                }
                            )
                            Text(text = app.name, fontSize = 13.sp)
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        SampleData.updateMonthlyCurrentAffairs(
                            id = ca.id,
                            title = tempTitle,
                            isActive = tempIsActive,
                            cardImageUrl = tempWallpaper,
                            mappedAppIds = tempMapped.toList(),
                            startDate = tempStartD,
                            startTime = tempStartT,
                            endDate = tempEndD,
                            endTime = tempEndT,
                            displayOrder = tempDisplayOrder.toIntOrNull() ?: 0
                        )
                        showEditAppsDialogForCA = null
                        Toast.makeText(context, "Metadata updated!", Toast.LENGTH_SHORT).show()
                    }
                ) {
                    Text("Update")
                }
            },
            dismissButton = {
                OutlinedButton(onClick = { showEditAppsDialogForCA = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultilingualUploadSection(
    selectedMonth: String,
    selectedYear: String,
    isActive: Boolean,
    startDate: String,
    startTime: String,
    endDate: String,
    endTime: String,
    cardImageUrl: String,
    allApps: List<com.example.model.AppTenantModel>,
    selectedAppIds: Set<String>,
    all13Languages: List<Triple<String, String, String>>
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var uploadOption by remember { mutableIntStateOf(0) } // 0: Paste, 1: File
    var jsonText by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    var validationSuccess by remember { mutableStateOf<String?>(null) }
    var validationReport by remember { mutableStateOf<UniversalCurrentAffairsManager.ValidationReport?>(null) }
    var isPublishing by remember { mutableStateOf(false) }
    var showVersionHistory by remember { mutableStateOf(false) }
    var selectedPdfUri by remember { mutableStateOf<Uri?>(null) }
    var selectedPdfName by remember { mutableStateOf<String?>(null) }
    var selectedPdfSizeBytes by remember { mutableLongStateOf(0L) }
    var pdfUploadProgress by remember { mutableFloatStateOf(0f) }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        uri?.let {
            scope.launch {
                try {
                    val content = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(it)?.use { inputStream ->
                            inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                                reader.readText()
                            }.trimStart('\uFEFF')
                        } ?: throw IllegalStateException("Unable to open selected file stream.")
                    }
                    if (content.isNotBlank()) {
                        jsonText = content
                        validationError = null
                        validationReport = null
                        Toast.makeText(context, "JSON loaded from file!", Toast.LENGTH_SHORT).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(context, "Error reading file: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val meta = withContext(Dispatchers.IO) {
                    FirebaseSyncManager.validateCurrentAffairsPdfUri(context, uri)
                }
                if (meta.isValid) {
                    selectedPdfUri = uri
                    selectedPdfName = meta.fileName
                    selectedPdfSizeBytes = meta.sizeBytes
                    validationError = null
                    validationSuccess = "Validated PDF: ${meta.fileName} (${meta.sizeBytes / 1024} KB). It will stream upload with the monthly compilation."
                } else {
                    selectedPdfUri = null
                    selectedPdfName = null
                    selectedPdfSizeBytes = 0L
                    validationSuccess = null
                    validationError = meta.errorMessage ?: "Invalid PDF file selected."
                }
            }
        }
    }

    fun validateUpload() {
        val selectedIds = selectedAppIds.toList()
        val report = UniversalCurrentAffairsManager.validateUniversalJson(
            jsonString = jsonText,
            fallbackMonth = selectedMonth,
            fallbackYear = selectedYear.toIntOrNull() ?: 2026,
            targetAppIds = selectedIds
        )
        val translationErrors = report.parsedCompilation?.let {
            UniversalCurrentAffairsManager.validateTranslationsForApps(it, selectedIds)
        }.orEmpty()
        validationReport = if (report.isValid && translationErrors.isNotEmpty()) {
            report.copy(
                isValid = false,
                errors = report.errors + translationErrors,
                parsedCompilation = null
            )
        } else {
            report
        }
        if (validationReport?.isValid == true) {
            validationError = null
            validationSuccess = "Validated ${report.parsedQuestionCount} questions for ${selectedIds.size} selected apps across ${report.supportedLanguages.size} languages."
        } else {
            validationSuccess = null
            validationError = validationReport?.errors?.joinToString("\n").orEmpty()
                .ifBlank { "Select at least one app and provide valid Current Affairs JSON." }
        }
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        // Banner
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFFF0FDF4),
            border = BorderStroke(1.dp, Color(0xFFBBF7D0)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Language, contentDescription = null, tint = Color(0xFF15803D), modifier = Modifier.size(20.dp))
                    Text(
                        text = "Single Multilingual Current Affairs Upload",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.5.sp,
                        color = Color(0xFF14532D)
                    )
                }
                Text(
                    text = "Upload one multilingual JSON for selected apps. Each app receives only its configured medium, and publication is blocked if any selected app is missing a complete translation.",
                    fontSize = 12.sp,
                    color = Color(0xFF166534)
                )
            }
        }

        // Quick Load Template & File Picker controls
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 520.dp
            if (isNarrow) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = uploadOption == 0,
                            onClick = { uploadOption = 0 },
                            label = { Text("Paste JSON Text", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = uploadOption == 1,
                            onClick = {
                                uploadOption = 1
                                filePickerLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                            },
                            label = { Text("Upload JSON File", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(14.dp)) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            jsonText = generateSample13LanguageJson(selectedMonth, selectedYear.toIntOrNull() ?: 2026)
                            validationError = null
                            validationSuccess = "Loaded 13-Language Sample JSON!"
                            validationReport = UniversalCurrentAffairsManager.validateUniversalJson(jsonText, selectedMonth, selectedYear.toIntOrNull() ?: 2026)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4338CA)),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Load 13-Language Sample JSON", fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = uploadOption == 0,
                        onClick = { uploadOption = 0 },
                        label = { Text("Paste JSON Text", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(14.dp)) }
                    )
                    FilterChip(
                        selected = uploadOption == 1,
                        onClick = {
                            uploadOption = 1
                            filePickerLauncher.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        },
                        label = { Text("Upload JSON File", fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(14.dp)) }
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Button(
                        onClick = {
                            jsonText = generateSample13LanguageJson(selectedMonth, selectedYear.toIntOrNull() ?: 2026)
                            validationError = null
                            validationSuccess = "Loaded 13-Language Sample JSON!"
                            validationReport = UniversalCurrentAffairsManager.validateUniversalJson(jsonText, selectedMonth, selectedYear.toIntOrNull() ?: 2026)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4338CA)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Load 13-Lang Sample JSON", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = { pdfPickerLauncher.launch(arrayOf("application/pdf", "application/octet-stream")) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (selectedPdfUri == null) "Attach Current Affairs PDF" else "Replace PDF")
            }
            if (selectedPdfUri != null) {
                TextButton(onClick = {
                    selectedPdfUri = null
                    selectedPdfName = null
                    selectedPdfSizeBytes = 0L
                    pdfUploadProgress = 0f
                }) {
                    Text("Remove")
                }
            }
        }
        if (selectedPdfUri != null) {
            Text(
                text = "Ready to stream ${selectedPdfName ?: "PDF"} (${selectedPdfSizeBytes / 1024} KB) for $selectedMonth $selectedYear.",
                fontSize = 11.sp,
                color = Color(0xFF475569)
            )
        }
        if (isPublishing && selectedPdfUri != null && pdfUploadProgress > 0f && pdfUploadProgress < 1f) {
            LinearProgressIndicator(
                progress = { pdfUploadProgress.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Input Box
        OutlinedTextField(
            value = jsonText,
            onValueChange = {
                jsonText = it
                validationError = null
                validationSuccess = null
                validationReport = null
            },
            placeholder = { Text("Paste single multilingual JSON or load 13-Language template...", fontSize = 12.sp) },
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 12.sp)
        )

        // Validation & Audit Trigger Button
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val isNarrow = maxWidth < 480.dp
            if (isNarrow) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            validateUpload()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Validate & Preview", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = { showVersionHistory = !showVersionHistory },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Version Snapshots (${UniversalCurrentAffairsManager.versionHistoryState.size})", fontSize = 12.sp)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            validateUpload()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Validate & Preview", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = { showVersionHistory = !showVersionHistory }
                    ) {
                        Icon(Icons.Default.History, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Version Snapshots (${UniversalCurrentAffairsManager.versionHistoryState.size})", fontSize = 12.sp)
                    }
                }
            }
        }

        // Status Messages
        if (!validationError.isNullOrBlank()) {
            Surface(
                color = Color(0xFFFEF2F2),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, Color(0xFFFECACA)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = validationError!!,
                    color = Color(0xFFDC2626),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        if (!validationSuccess.isNullOrBlank()) {
            Surface(
                color = Color(0xFFF0FDF4),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, Color(0xFFBBF7D0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = validationSuccess!!,
                    color = Color(0xFF16A34A),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        // 13-LANGUAGES DETECTION MATRIX & DISTRIBUTION REPORT
        val report = validationReport
        if (report != null && report.parsedCompilation != null) {
            val comp = report.parsedCompilation!!

            Text(
                text = "1. 13-Languages Detection Matrix & Script Purity Audit",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = Color(0xFF0F172A)
            )

            // Matrix Grid
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                all13Languages.chunked(3).forEach { rowLangs ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowLangs.forEach { (shortCode, langName, bcp47) ->
                            val detectedQCount = comp.questions.count { q ->
                                q.translations.containsKey(bcp47) || q.translations.keys.any {
                                    UniversalCurrentAffairsManager.resolveMediumMapping(it).shortLangCode == shortCode
                                }
                            }
                            val isDetected = detectedQCount > 0
                            val matchingAppsCount = allApps.count { app ->
                                UniversalCurrentAffairsManager.detectAppMedium(app).shortLangCode == shortCode
                            }

                            Card(
                                shape = RoundedCornerShape(8.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isDetected) Color(0xFFF0FDF4) else Color(0xFFF8FAFC)
                                ),
                                border = BorderStroke(
                                    1.dp,
                                    if (isDetected) Color(0xFF86EFAC) else Color(0xFFE2E8F0)
                                ),
                                modifier = Modifier.weight(1f)
                            ) {
                                Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Surface(
                                            color = if (isDetected) Color(0xFF16A34A) else Color(0xFF94A3B8),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                text = shortCode.uppercase(),
                                                color = Color.White,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                        Text(
                                            text = if (isDetected) "✓ Detected" else "Not Present",
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isDetected) Color(0xFF15803D) else Color(0xFF94A3B8)
                                        )
                                    }
                                    Text(
                                        text = langName,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF1E293B)
                                    )
                                    Text(
                                        text = "$detectedQCount Qs • $matchingAppsCount Tenant Apps",
                                        fontSize = 10.sp,
                                        color = Color(0xFF64748B)
                                    )
                                }
                            }
                        }
                        repeat(3 - rowLangs.size) {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }

            val previewApps = allApps.filter { selectedAppIds.contains(it.id) }
            val previewMediums = previewApps
                .map { UniversalCurrentAffairsManager.detectAppMedium(it) }
                .distinctBy { it.bcp47Code }
            if (previewMediums.isNotEmpty()) {
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Preview by selected app medium", fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
                        previewMediums.forEach { medium ->
                            val question = comp.questions.firstOrNull { it.translations.containsKey(medium.bcp47Code) }
                            val translation = question?.translations?.get(medium.bcp47Code)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    "${medium.mediumName} • ${medium.bcp47Code}",
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = Color(0xFF1E40AF)
                                )
                                if (question != null && translation != null) {
                                    Text("${question.category}: ${translation.question}", fontSize = 11.5.sp)
                                    listOf("A", "B", "C", "D").forEach { key ->
                                        Text("$key. ${translation.options[key].orEmpty()}", fontSize = 10.5.sp, color = Color(0xFF475569))
                                    }
                                    Text("Correct: ${question.correctOption}", fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF15803D))
                                    Text("Explanation: ${translation.explanation}", fontSize = 10.5.sp, color = Color(0xFF475569))
                                } else {
                                    Text("Translation missing — this medium cannot be published.", fontSize = 10.5.sp, color = Color(0xFFDC2626))
                                }
                            }
                        }
                    }
                }
            }

            // Pre-Publish Distribution Report
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFFEFF6FF)),
                border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "2. Pre-Publish Multi-App Distribution Summary",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.5.sp,
                        color = Color(0xFF1E3A8A)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Target Month: ${comp.month} ${comp.year}", fontSize = 12.sp, color = Color(0xFF1E40AF))
                        Text("Total Questions: ${comp.questions.size}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1E40AF))
                    }
                    Text(
                        text = "Publishing targets ${selectedAppIds.size} selected apps only. Each receives content exclusively in its configured medium.",
                        fontSize = 11.5.sp,
                        color = Color(0xFF2563EB)
                    )
                }
            }

            suspend fun publishCompilationAndAwait(pdfUrl: String, pdfStoragePath: String) {
                val existingComp = UniversalCurrentAffairsManager.universalCompilationsState
                    .firstOrNull {
                        it.month.equals(comp.month, ignoreCase = true) && it.year == comp.year
                    }
                val existingPdfUrl = existingComp?.pdfUrl.orEmpty()
                val existingPdfPath = existingComp?.pdfStoragePath.orEmpty()
                val primaryTargetAppId = selectedAppIds.firstOrNull() ?: SampleData.currentActiveAppId.value
                val resolvedTenantId = com.example.util.TenantAuthManager.resolveBindingForAppId(primaryTargetAppId).firebaseAuthTenantId
                val finalCompilation = comp.copy(
                    month = comp.month,
                    year = comp.year,
                    isActive = isActive,
                    mappedAppIds = selectedAppIds.toList(),
                    startDate = startDate,
                    startTime = startTime,
                    endDate = endDate,
                    endTime = endTime,
                    cardImageUrl = cardImageUrl,
                    pdfUrl = pdfUrl.ifBlank { comp.pdfUrl.ifBlank { existingPdfUrl } },
                    pdfStoragePath = pdfStoragePath.ifBlank { comp.pdfStoragePath.ifBlank { existingPdfPath } },
                    tenantId = resolvedTenantId
                )
                val missingTranslations = UniversalCurrentAffairsManager.validateTranslationsForApps(
                    finalCompilation,
                    selectedAppIds.toList()
                )
                if (missingTranslations.isNotEmpty()) {
                    validationError = missingTranslations.joinToString("\n")
                    validationSuccess = null
                    return
                }
                val publishResult = UniversalCurrentAffairsManager.publishUniversalCompilationAndAwait(
                    compilation = finalCompilation,
                    actionType = "SINGLE_JSON_MULTILINGUAL_PUBLISH",
                    summaryNote = "Published to ${selectedAppIds.size} selected apps across ${finalCompilation.supportedLanguages.size} languages"
                )
                if (publishResult.isSuccess) {
                    val published = publishResult.getOrThrow()
                    validationSuccess = "Published & synced v${published.version}; app-specific delivery confirmed below."
                    validationError = null
                    Toast.makeText(
                        context,
                        "Published ${published.month} ${published.year} to ${selectedAppIds.size} selected apps.",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    validationError = "Publish Error: ${publishResult.exceptionOrNull()?.message ?: "Cloud synchronization failed."}"
                    validationSuccess = null
                }
            }

            // ATOMIC PUBLISHING BUTTON
            Button(
                onClick = {
                    val targetIds = selectedAppIds.toList()
                    if (targetIds.isEmpty()) {
                        validationError = "Select at least one target app."
                        return@Button
                    }
                    scope.launch {
                        isPublishing = true
                        pdfUploadProgress = 0f
                        try {
                            val activeId = SampleData.currentActiveAppId.value
                            val primaryAppId = targetIds.first()
                            val isMultiAppPublish = targetIds.size > 1 || primaryAppId != activeId
                            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(
                                context = context,
                                appId = primaryAppId
                            )
                            if (authCheck.isFailure) {
                                validationError = authCheck.exceptionOrNull()?.message ?: "Firebase Admin authorization required."
                                validationSuccess = null
                                return@launch
                            }

                            val pdfUri = selectedPdfUri
                            if (pdfUri == null) {
                                publishCompilationAndAwait("", "")
                            } else {
                                val validatedCompilation = validationReport?.parsedCompilation
                                    ?: throw IllegalStateException("Validate the JSON before uploading the PDF.")
                                val uploadResult = FirebaseSyncManager.uploadCurrentAffairsPdfStreamingAndAwait(
                                    context = context,
                                    appId = primaryAppId,
                                    month = validatedCompilation.month,
                                    year = validatedCompilation.year,
                                    pdfUri = pdfUri,
                                    isMultiApp = isMultiAppPublish,
                                    onProgress = { pct ->
                                        pdfUploadProgress = (pct / 100f).coerceIn(0f, 1f)
                                    }
                                )
                                if (uploadResult.isFailure) {
                                    validationError = "PDF upload failed: ${uploadResult.exceptionOrNull()?.message ?: "Unknown upload error"}"
                                    validationSuccess = null
                                    return@launch
                                }
                                val uploadedMeta = uploadResult.getOrThrow()
                                publishCompilationAndAwait(
                                    pdfUrl = uploadedMeta.downloadUrl,
                                    pdfStoragePath = uploadedMeta.storagePath
                                )
                            }
                        } catch (e: Exception) {
                            validationError = "Publish failed: ${e.message}"
                            validationSuccess = null
                        } finally {
                            isPublishing = false
                        }
                    }
                },
                enabled = !isPublishing && validationReport?.isValid == true,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp)
            ) {
                Icon(Icons.Default.Publish, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (isPublishing) "Uploading & Publishing..." else "Publish / Update (${selectedAppIds.size} Apps)",
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                )
            }

            val selectedApps = allApps.filter { selectedAppIds.contains(it.id) }
            if (selectedApps.isNotEmpty()) {
                var distributionStatusPage by remember(comp.id, selectedAppIds) { mutableIntStateOf(0) }
                var distributionStatusPageSize by remember(comp.id, selectedAppIds) { mutableIntStateOf(25) }
                val distributionPageApps = selectedApps
                    .drop(distributionStatusPage * distributionStatusPageSize)
                    .take(distributionStatusPageSize)
                Card(
                    shape = RoundedCornerShape(10.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("Per-app upload and distribution status", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        AdminPaginationControls(
                            currentPage = distributionStatusPage,
                            totalItems = selectedApps.size,
                            pageSize = distributionStatusPageSize,
                            onPageChange = { distributionStatusPage = it },
                            onPageSizeChange = {
                                distributionStatusPageSize = it
                                distributionStatusPage = 0
                            }
                        )
                        distributionPageApps.forEach { app ->
                            val medium = UniversalCurrentAffairsManager.detectAppMedium(app)
                            val statusKey = "${comp.id}_${app.id}"
                            val status = UniversalCurrentAffairsManager.appDistributionStatusState[statusKey]
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("${app.name} • ${medium.mediumCode} (${medium.languageName})", fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = status?.let { "${it.status}: ${it.questionCount} questions${if (it.error.isNotBlank()) " • ${it.error}" else ""}" }
                                            ?: "Waiting for publish",
                                        fontSize = 10.5.sp,
                                        color = if (status?.status == "FAILED" || status?.status == "BLOCKED") Color(0xFFDC2626) else Color(0xFF475569)
                                    )
                                }
                                if (status?.status == "FAILED") {
                                    TextButton(
                                        onClick = {
                                            scope.launch {
                                                val retryRes = UniversalCurrentAffairsManager.retryAppDistributionAndAwait(comp.id, app.id)
                                                if (retryRes.isFailure) {
                                                    validationError = "Retry failed: ${retryRes.exceptionOrNull()?.message}"
                                                } else {
                                                    validationSuccess = "Re-published Current Affairs to ${app.name}."
                                                }
                                            }
                                        }
                                    ) {
                                        Text("Retry")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // VERSION SNAPSHOTS & ROLLBACK
        if (showVersionHistory) {
            Card(
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White),
                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Multilingual Version Snapshots & 1-Click Rollback",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color(0xFF0F172A)
                    )

                    val history = UniversalCurrentAffairsManager.versionHistoryState
                    if (history.isEmpty()) {
                        Text("No previous version snapshots available.", fontSize = 12.sp, color = Color(0xFF64748B))
                    } else {
                        history.forEach { snap ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = Color(0xFFF8FAFC),
                                border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "${snap.month} ${snap.year} — Version v${snap.versionNumber}",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.5.sp,
                                            color = Color(0xFF1E293B)
                                        )
                                        Text(
                                            text = "${snap.summary} • ${snap.createdAt}",
                                            fontSize = 11.sp,
                                            color = Color(0xFF64748B)
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val res = UniversalCurrentAffairsManager.rollbackToVersion(snap.versionId)
                                            if (res.isSuccess) {
                                                Toast.makeText(context, "Rolled back to Version v${snap.versionNumber}!", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Rollback failed: ${res.exceptionOrNull()?.message}", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                        border = BorderStroke(1.dp, Color(0xFFFCA5A5))
                                    ) {
                                        Text("Rollback", fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun generateSample13LanguageJson(month: String, year: Int): String {
    return """
{
  "schema_version": "2.0",
  "document_type": "universal_monthly_current_affairs",
  "metadata": {
    "month": "$month",
    "year": $year,
    "question_count": 1,
    "supported_languages": ["en", "hi", "te", "mr", "bn", "or", "kn", "ml", "ta", "gu", "pa", "as", "mni"]
  },
  "languages": {
    "en": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "What is the enhanced health insurance cover approved under Ayushman Bharat PM-JAY for senior citizens aged 70 and above?",
          "options": {
            "A": "₹5 Lakh per family per year",
            "B": "₹2.5 Lakh per family per year",
            "C": "₹10 Lakh per family per year",
            "D": "₹7.5 Lakh per family per year"
          },
          "explanation": "The Union Cabinet approved health coverage of ₹5 Lakh per year for all senior citizens aged 70+ under Ayushman Bharat PM-JAY."
        }
      ]
    },
    "te": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "ఆదాయంతో సంబంధం లేకుండా 70 ఏళ్లు పైబడిన సీనియర్ సిటిజన్లకు ఆయుష్మాన్ భారత్ PM-JAY కింద ఆమోదించబడిన ఆరోగ్య బీమా కవరేజ్ ఎంత?",
          "options": {
            "A": "కుటుంబానికి ఏడాదికి ₹5 లక్షలు",
            "B": "కుటుంబానికి ఏడాదికి ₹2.5 లక్షలు",
            "C": "కుటుంబానికి ఏడాదికి ₹10 లక్షలు",
            "D": "కుటుంబానికి ఏడాదికి ₹7.5 లక్షలు"
          },
          "explanation": "70 ఏళ్లు నిండిన వృద్ధులందరికీ ఆయుష్మాన్ భారత్ PM-JAY కింద ప్రతి సంవత్సరం ₹5 లక్షల ఉచిత ఆరోగ్య కవరేజీని కేంద్ర మంత్రివర్గం ఆమోదించింది."
        }
      ]
    },
    "hi": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "आयुष्मान भारत PM-JAY के तहत 70 वर्ष और उससे अधिक आयु के वरिष्ठ नागरिकों के लिए कितना स्वास्थ्य बीमा स्वीकृत किया गया है?",
          "options": {
            "A": "₹5 लाख प्रति परिवार प्रति वर्ष",
            "B": "₹2.5 लाख प्रति परिवार प्रति वर्ष",
            "C": "₹10 लाख प्रति परिवार प्रति वर्ष",
            "D": "₹7.5 लाख प्रति परिवार प्रति वर्ष"
          },
          "explanation": "केंद्रीय मंत्रिमंडल ने 70 वर्ष से अधिक आयु के सभी वरिष्ठ नागरिकों के लिए आयुष्मान भारत PM-JAY के तहत ₹5 लाख का मुफ्त बीमा स्वीकृत किया।"
        }
      ]
    },
    "mr": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "आयुष्मान भारत PM-JAY अंतर्गत ७० वर्षे आणि त्याहून अधिक वयाच्या ज्येष्ठांसाठी किती आरोग्य विमा मंजूर करण्यात आला आहे?",
          "options": {
            "A": "दरवर्षी प्रति कुटुंब ₹५ लाख",
            "B": "दरवर्षी प्रति कुटुंब ₹२.५ लाख",
            "C": "दरवर्षी प्रति कुटुंब ₹१० लाख",
            "D": "दरवर्षी प्रति कुटुंब ₹७.५ लाख"
          },
          "explanation": "आयुष्मान भारत PM-JAY अंतर्गत ७० वर्षांवरील सर्व ज्येष्ठ नागरिकांसाठी ₹५ लाखांपर्यंतच्या मोफत आरोग्य विम्याला मंजुरी देण्यात आली."
        }
      ]
    },
    "bn": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "আয়ুষ্মান ভারত PM-JAY-এর অধীনে ৭০ বছর ও তার বেশি বয়সী প্রবীণ নাগরিকদের জন্য কত টাকার স্বাস্থ্য বীমা অনুমোদিত হয়েছে?",
          "options": {
            "A": "প্রতি পরিবার প্রতি বছর ₹৫ লাখ",
            "B": "প্রতি পরিবার প্রতি বছর ₹২.৫ লাখ",
            "C": "প্রতি পরিবার প্রতি বছর ₹১০ লাখ",
            "D": "প্রতি পরিবার প্রতি বছর ₹৭.৫ লাখ"
          },
          "explanation": "আয়ুষ্মান ভারত PM-JAY-এর অধীনে ৭০ বছর বা তার বেশি বয়সী সকল প্রবীণ নাগরিকদের জন্য প্রতি বছর ₹৫ লাখ টাকার বিনামূল্যে চিকিৎসা বীমা অনুমোদিত হয়েছে।"
        }
      ]
    },
    "or": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "ଆୟୁଷ୍ମାନ ଭାରତ PM-JAY ଅଧୀନରେ ୭୦ ବର୍ଷ କିମ୍ବା ତା’ଠାରୁ ଅଧିକ ବୟସ୍କ ନାଗରିକମାନଙ୍କ ପାଇଁ କେତେ ଟଙ୍କାର ସ୍ୱାସ୍ଥ୍ୟ ବୀମା ଅନୁମୋଦିତ ହୋଇଛି?",
          "options": {
            "A": "ପରିବାର ପିଛା ବାର୍ଷିକ ₹୫ ଲକ୍ଷ",
            "B": "ପରିବାର ପିଛା ବାର୍ଷିକ ₹୨.୫ ଲକ୍ଷ",
            "C": "ପରିବାର ପିଛା ବାର୍ଷିକ ₹୧୦ ଲକ୍ଷ",
            "D": "ପରିବାର ପିଛା ବାର୍ଷିକ ₹୭.୫ ଲକ୍ଷ"
          },
          "explanation": "ଆୟୁଷ୍ମାନ ଭାରତ PM-JAY ଅଧୀନରେ ୭୦ ବର୍ଷରୁ ଅଧିକ ସମସ୍ତ ବରିଷ୍ଠ ନାଗରିକଙ୍କ ପାଇଁ ବାର୍ଷିକ ₹୫ ଲକ୍ଷର ମାଗଣା ସ୍ୱାସ୍ଥ୍ୟ କଭରେଜ୍ ଅନୁମୋଦନ କରାଯାଇଛି।"
        }
      ]
    },
    "kn": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "ಆಯುಷ್ಮಾನ್ ಭಾರತ್ PM-JAY ಅಡಿಯಲ್ಲಿ 70 ವರ್ಷ ಮತ್ತು ಅದಕ್ಕಿಂತ ಹೆಚ್ಚಿನ ವಯಸ್ಸಿನ ಹಿರಿಯ ನಾಗರಿಕರಿಗೆ ಎಷ್ಟು ಉಚಿತ ಆರೋಗ್ಯ ವಿಮೆ ನೀಡಲಾಗಿದೆ?",
          "options": {
            "A": "ಪ್ರತಿ ಕುಟುಂಬಕ್ಕೆ ವರ್ಷಕ್ಕೆ ₹5 ಲಕ್ಷ",
            "B": "ಪ್ರತಿ ಕುಟುಂಬಕ್ಕೆ ವರ್ಷಕ್ಕೆ ₹2.5 ಲಕ್ಷ",
            "C": "ಪ್ರತಿ ಕುಟುಂಬಕ್ಕೆ ವರ್ಷಕ್ಕೆ ₹10 ಲಕ್ಷ",
            "D": "ಪ್ರತಿ ಕುಟುಂಬಕ್ಕೆ ವರ್ಷಕ್ಕೆ ₹7.5 ಲಕ್ಷ"
          },
          "explanation": "70 ವರ್ಷ ಮೇಲ್ಪಟ್ಟ ಪ್ರತಿಯೊಬ್ಬ ಹಿರಿಯ ನಾಗರಿಕರಿಗೂ ಆಯುಷ್ಮಾನ್ ಭಾರತ್ ಅಡಿಯಲ್ಲಿ ವರ್ಷಕ್ಕೆ ₹5 ಲಕ್ಷ ಉಚಿತ ಆರೋಗ್ಯ ವಿಮೆ ಅನುಮೋದಿಸಲಾಗಿದೆ."
        }
      ]
    },
    "ml": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "ആയുഷ്മാൻ ഭാരത് PM-JAY പദ്ധതിക്ക് കീഴിൽ 70 വയസ്സും അതിൽ കൂടുതലുമുള്ള മുതിർന്ന പൗരന്മാർക്ക് എത്ര രൂപയുടെ ആരോഗ്യ ഇൻഷുറൻസ് അംഗീകരിച്ചു?",
          "options": {
            "A": "പ്രതിവർഷം കുടുംബത്തിന് ₹5 ലക്ഷം",
            "B": "പ്രതിവർഷം കുടുംബത്തിന് ₹2.5 ലക്ഷം",
            "C": "പ്രതിവർഷം കുടുംബത്തിന് ₹10 ലക്ഷം",
            "D": "പ്രതിവർഷം കുടുംബത്തിന് ₹7.5 ലക്ഷം"
          },
          "explanation": "70 വയസ്സ് കഴിഞ്ഞ എല്ലാ മുതിർന്ന പൗരന്മാർക്കും പ്രതിവർഷം ₹5 ലക്ഷത്തിന്റെ സൗജന്യ ചികിത്സാ കവറേജ് കേന്ദ്ര മന്ത്രിസഭ അംഗീകരിച്ചു."
        }
      ]
    },
    "ta": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "ஆயுஷ்மான் பாரத் PM-JAY திட்டத்தின் கீழ் 70 வயது மற்றும் அதற்கு மேற்பட்ட மூத்த குடிமக்களுக்கு அனுமதிக்கப்பட்ட இலவச மருத்துவக் காப்பீடு எவ்வளவு?",
          "options": {
            "A": "ஆண்டுக்கு குடும்பத்திற்கு ₹5 லட்சம்",
            "B": "ஆண்டுக்கு குடும்பத்திற்கு ₹2.5 லட்சம்",
            "C": "ஆண்டுக்கு குடும்பத்திற்கு ₹10 லட்சம்",
            "D": "ஆண்டுக்கு குடும்பத்திற்கு ₹7.5 லட்சம்"
          },
          "explanation": "70 வயதுக்கு மேற்பட்ட அனைத்து மூத்த குடிமக்களுக்கும் ஆயுஷ்மான் பாரத் திட்டத்தின் கீழ் ஆண்டுக்கு ₹5 லட்சம் இலவச மருத்துவக் காப்பீடு வழங்க மத்திய அமைச்சரவை ஒப்புதல் அளித்துள்ளது."
        }
      ]
    },
    "gu": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "આયુષ્માન ભારત PM-JAY હેઠળ 70 વર્ષ અને તેથી વધુ વયના વરિષ્ઠ નાગરિકો માટે કેટલું સ્વાસ્થ્ય વીમા કવચ મંજૂર કરવામાં આવ્યું છે?",
          "options": {
            "A": "પરિવાર દીઠ વાર્ષિક ₹5 લાખ",
            "B": "પરિવાર દીઠ વાર્ષિક ₹2.5 લાખ",
            "C": "પરિવાર દીઠ વાર્ષિક ₹10 લાખ",
            "D": "પરિવાર દીઠ વાર્ષિક ₹7.5 લાખ"
          },
          "explanation": "કેન્દ્રીય કેબિનેટે 70 વર્ષ કે તેથી વધુ વયના તમામ વરિષ્ઠ નાગરિકો માટે આયુષ્માન ભારત હેઠળ વાર્ષિક ₹5 લાખનું મફત કવરેજ મંજૂર કર્યું છે."
        }
      ]
    },
    "pa": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "ਆਯੁਸ਼ਮਾਨ ਭਾਰਤ PM-JAY ਤਹਿਤ 70 ਸਾਲ ਅਤੇ ਉਸ ਤੋਂ ਵੱਧ ਉਮਰ ਦੇ ਬਜ਼ੁਰਗ ਨਾਗਰਿਕਾਂ ਲਈ ਕਿੰਨਾ ਸਿਹਤ ਬੀਮਾ ਪ੍ਰਵਾਨ ਕੀਤਾ ਗਿਆ ਹੈ?",
          "options": {
            "A": "₹5 ਲੱਖ ਪ੍ਰਤੀ ਪਰਿਵਾਰ ਪ੍ਰਤੀ ਸਾਲ",
            "B": "₹2.5 ਲੱਖ ਪ੍ਰਤੀ ਪਰਿਵਾਰ ਪ੍ਰਤੀ ਸਾਲ",
            "C": "₹10 ਲੱਖ ਪ੍ਰਤੀ ਪਰਿਵਾਰ ਪ੍ਰਤੀ ਸਾਲ",
            "D": "₹7.5 ਲੱਖ ਪ੍ਰਤੀ ਪਰਿਵਾਰ ਪ੍ਰਤੀ ਸਾਲ"
          },
          "explanation": "70 ਸਾਲ ਤੋਂ ਵੱਧ ਉਮਰ ਦੇ ਸਾਰੇ ਬਜ਼ੁਰਗਾਂ ਲਈ ਆਯੁਸ਼ਮਾਨ ਭਾਰਤ ਤਹਿਤ ਸਾਲਾਨਾ ₹5 ਲੱਖ ਦੇ ਮੁਫ਼ਤ ਇਲਾਜ ਦੀ ਮਨਜ਼ੂਰੀ ਦਿੱਤੀ ਗਈ ਹੈ।"
        }
      ]
    },
    "as": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "আয়ুষ্মান ভাৰত PM-JAY ৰ অধীনত ৭০ বছৰ বা তাতকৈ অধিক বয়সৰ জ্যেষ্ঠ নাগৰিকসকলৰ বাবে কিমান টকাৰ স্বাস্থ্য বীমা অনুমোদন কৰা হৈছে?",
          "options": {
            "A": "প্ৰতি পৰিয়ালত বছৰি ₹৫ লাখ",
            "B": "প্ৰতি পৰিয়ালত বছৰি ₹২.৫ লাখ",
            "C": "প্ৰতি পৰিয়ালত বছৰি ১০ লাখ",
            "D": "প্ৰতি পৰিয়ালত বছৰি ₹৭.৫ লাখ"
          },
          "explanation": "৭০ বছৰৰ ঊৰ্ধ্বৰ সকলো জ্যেষ্ঠ নাগৰিকৰ বাবে আয়ুষ্মান ভাৰতৰ অধীনত বছৰি ₹৫ লাখৰ বিনামূলীয়া স্বাস্থ্য বীমা অনুমোদন জনোৱা হৈছে।"
        }
      ]
    },
    "mni": {
      "questions": [
        {
          "id": "CA-001",
          "category": "National Affairs",
          "correctOption": "A",
          "question": "Ayushman Bharat PM-JAY gi makhada chahi 70 amasung masigi mathakta leiba ahal singi kaba Health Insurance amangba kayeelagi ayaba pikhre?",
          "options": {
            "A": "₹5 Lakh per family per year",
            "B": "₹2.5 Lakh per family per year",
            "C": "₹10 Lakh per family per year",
            "D": "₹7.5 Lakh per family per year"
          },
          "explanation": "Ayushman Bharat PM-JAY gi makhada chahi 70 mathakgi ahal pumnamakgi chahi khudinggi ₹5 Lakh gi health insurance ayaba pikhre."
        }
      ]
    }
  }
}
    """.trimIndent()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonthlyCaAppearancePanel() {
    val context = LocalContext.current
    val currentActiveAppId = SampleData.currentActiveAppId.value
    val currentConfig = SampleData.getMonthlyCaAppearanceConfigForApp(currentActiveAppId)
    
    var draft by remember(currentConfig) {
        mutableStateOf(currentConfig)
    }
    
    var isExpanded by remember { mutableStateOf(true) }
    
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Panel Header with expand toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isExpanded = !isExpanded },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xFFEFF6FF),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Palette,
                                contentDescription = "Appearance",
                                tint = Color(0xFF2563EB),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "Monthly Current Affairs – Appearance Settings",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.5.sp,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "Customize card background, borders, badge, typography, progress bar & status colors",
                            fontSize = 11.5.sp,
                            color = Color(0xFF64748B)
                        )
                    }
                }
                IconButton(onClick = { isExpanded = !isExpanded }) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = "Toggle",
                        tint = Color(0xFF64748B)
                    )
                }
            }

            if (isExpanded) {
                HorizontalDivider(color = Color(0xFFE2E8F0))

                // Scope Selector Card
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF8FAFC),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("1. Target Publishing Scope", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color(0xFF1E293B))
                        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                            val isNarrow = maxWidth < 480.dp
                            if (isNarrow) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        FilterChip(
                                            selected = draft.targetScope == "CURRENT",
                                            onClick = { draft = draft.copy(targetScope = "CURRENT") },
                                            label = { Text("Active App ($currentActiveAppId)", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilterChip(
                                            selected = draft.targetScope == "SELECTED",
                                            onClick = { draft = draft.copy(targetScope = "SELECTED") },
                                            label = { Text("Selected Apps (${draft.selectedAppIds.size})", fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    FilterChip(
                                        selected = draft.targetScope == "ALL",
                                        onClick = { draft = draft.copy(targetScope = "ALL") },
                                        label = { Text("All Tenant Apps", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    FilterChip(
                                        selected = draft.targetScope == "CURRENT",
                                        onClick = { draft = draft.copy(targetScope = "CURRENT") },
                                        label = { Text("Active App ($currentActiveAppId)", fontSize = 11.5.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterChip(
                                        selected = draft.targetScope == "SELECTED",
                                        onClick = { draft = draft.copy(targetScope = "SELECTED") },
                                        label = { Text("Selected Apps (${draft.selectedAppIds.size})", fontSize = 11.5.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilterChip(
                                        selected = draft.targetScope == "ALL",
                                        onClick = { draft = draft.copy(targetScope = "ALL") },
                                        label = { Text("All Tenant Apps", fontSize = 11.5.sp) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }

                // LIVE PREVIEW CARD
                Text("2. Live Card Design Preview", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = Color(0xFF0F172A))
                
                val previewCardBg = safeParseColor(draft.cardBgColorHex, Color(0xFFFFF1F2)).copy(alpha = draft.cardOpacity.coerceIn(0.1f, 1.0f))
                val previewBorderColor = safeParseColor(draft.cardBorderColorHex, Color(0xFFE11D48))
                val previewBadgeBg = safeParseColor(draft.badgeBgColorHex, Color(0xFFE11D48))
                val previewBadgeText = safeParseColor(draft.badgeTextColorHex, Color.White)
                val previewTitleText = safeParseColor(draft.titleTextColorHex, Color(0xFF0F172A))
                val previewSubText = safeParseColor(draft.questionCountTextColorHex, Color(0xFF64748B))
                val previewCalendarIcon = safeParseColor(draft.calendarIconColorHex, Color(0xFF64748B))
                val previewStatusBg = safeParseColor(draft.statusInProgressBgHex, Color(0xFFF59E0B))
                val previewStatusText = safeParseColor(draft.statusInProgressTextHex, Color.White)
                val previewBarFill = safeParseColor(draft.progressBarColorHex, Color(0xFF16A34A))
                val previewTrackFill = safeParseColor(draft.progressTrackColorHex, Color(0xFFDCFCE7))
                val previewPercentColor = safeParseColor(draft.progressPercentTextColorHex, Color(0xFF15803D))
                val previewArrowBg = safeParseColor(draft.arrowBgColorHex, Color(0xFFE11D48))
                val previewArrowIcon = safeParseColor(draft.arrowIconColorHex, Color.White)

                val previewFontWeight = when (draft.titleFontWeight.lowercase()) {
                    "light" -> FontWeight.Light
                    "medium" -> FontWeight.Medium
                    "semibold", "semi-bold" -> FontWeight.SemiBold
                    "extrabold", "extra-bold" -> FontWeight.ExtraBold
                    "black" -> FontWeight.Black
                    "normal", "regular" -> FontWeight.Normal
                    else -> FontWeight.Bold
                }

                Card(
                    shape = RoundedCornerShape(draft.cardCornerRadiusDp.dp),
                    colors = CardDefaults.cardColors(containerColor = previewCardBg),
                    border = BorderStroke(draft.cardBorderWidthDp.dp, previewBorderColor),
                    elevation = CardDefaults.cardElevation(defaultElevation = draft.cardElevationDp.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(draft.cardPaddingDp.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = previewBadgeBg,
                                modifier = Modifier.size(width = 72.dp, height = 72.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text("SEPTEMBER", color = previewBadgeText, fontSize = 12.sp, fontWeight = FontWeight.Black)
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text("2026", color = previewBadgeText.copy(alpha = 0.9f), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Current Affairs - September 2026",
                                    fontWeight = previewFontWeight,
                                    fontSize = draft.titleFontSizeSp.sp,
                                    color = previewTitleText
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Default.Today, contentDescription = null, tint = previewCalendarIcon, modifier = Modifier.size(13.dp))
                                    Text("50 Questions • 25/50 attempted", fontSize = 12.sp, color = previewSubText, fontWeight = FontWeight.Medium)
                                }
                                Surface(shape = RoundedCornerShape(50), color = previewStatusBg) {
                                    Text("🕒 In Progress • 50%", color = previewStatusText, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    LinearProgressIndicator(
                                        progress = { 0.5f },
                                        modifier = Modifier.weight(1f).height(7.dp).clip(RoundedCornerShape(50)),
                                        color = previewBarFill,
                                        trackColor = previewTrackFill,
                                        drawStopIndicator = {}
                                    )
                                    Text("50%", fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, color = previewPercentColor)
                                }
                            }
                        }

                        Surface(shape = CircleShape, color = previewArrowBg, modifier = Modifier.size(36.dp)) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open", tint = previewArrowIcon, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }

                // CONTROLS FORM
                Text("3. Customize Card Properties", fontWeight = FontWeight.Bold, fontSize = 13.5.sp, color = Color(0xFF0F172A))

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Row 1: Card Background & Border Color
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HexColorPickerInput(
                            label = "Card Background Color",
                            value = draft.cardBgColorHex,
                            onValueChange = { draft = draft.copy(cardBgColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                        HexColorPickerInput(
                            label = "Card Border Color",
                            value = draft.cardBorderColorHex,
                            onValueChange = { draft = draft.copy(cardBorderColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Sliders: Border Width, Corner Radius, Elevation, Padding, Opacity
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Border Thickness: ${draft.cardBorderWidthDp} dp", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Slider(
                            value = draft.cardBorderWidthDp,
                            onValueChange = { draft = draft.copy(cardBorderWidthDp = (it * 2).toInt() / 2f) },
                            valueRange = 0f..6f
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Corner Radius: ${draft.cardCornerRadiusDp} dp", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Slider(
                                value = draft.cardCornerRadiusDp.toFloat(),
                                onValueChange = { draft = draft.copy(cardCornerRadiusDp = it.toInt()) },
                                valueRange = 0f..32f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Elevation / Shadow: ${draft.cardElevationDp} dp", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Slider(
                                value = draft.cardElevationDp.toFloat(),
                                onValueChange = { draft = draft.copy(cardElevationDp = it.toInt()) },
                                valueRange = 0f..12f
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Card Padding: ${draft.cardPaddingDp} dp", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Slider(
                                value = draft.cardPaddingDp.toFloat(),
                                onValueChange = { draft = draft.copy(cardPaddingDp = it.toInt()) },
                                valueRange = 8f..24f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Card Opacity: ${(draft.cardOpacity * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Slider(
                                value = draft.cardOpacity,
                                onValueChange = { draft = draft.copy(cardOpacity = (it * 100).toInt() / 100f) },
                                valueRange = 0.3f..1.0f
                            )
                        }
                    }

                    HorizontalDivider(color = Color(0xFFF1F5F9))

                    // Month Badge Colors
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HexColorPickerInput(
                            label = "Badge Background",
                            value = draft.badgeBgColorHex,
                            onValueChange = { draft = draft.copy(badgeBgColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                        HexColorPickerInput(
                            label = "Badge Text Color",
                            value = draft.badgeTextColorHex,
                            onValueChange = { draft = draft.copy(badgeTextColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Typography & Title
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HexColorPickerInput(
                            label = "Title Text Color",
                            value = draft.titleTextColorHex,
                            onValueChange = { draft = draft.copy(titleTextColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                        HexColorPickerInput(
                            label = "Question Count Text Color",
                            value = draft.questionCountTextColorHex,
                            onValueChange = { draft = draft.copy(questionCountTextColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Title Font Size: ${draft.titleFontSizeSp} sp", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            Slider(
                                value = draft.titleFontSizeSp,
                                onValueChange = { draft = draft.copy(titleFontSizeSp = (it * 2).toInt() / 2f) },
                                valueRange = 12f..20f
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Title Font Weight", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                            val weights = listOf("Normal", "Medium", "SemiBold", "Bold", "ExtraBold", "Black")
                            var weightMenuOpen by remember { mutableStateOf(false) }
                            Box {
                                OutlinedButton(
                                    onClick = { weightMenuOpen = true },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(draft.titleFontWeight, fontSize = 12.sp)
                                }
                                DropdownMenu(expanded = weightMenuOpen, onDismissRequest = { weightMenuOpen = false }) {
                                    weights.forEach { w ->
                                        DropdownMenuItem(
                                            text = { Text(w, fontSize = 12.sp) },
                                            onClick = {
                                                draft = draft.copy(titleFontWeight = w)
                                                weightMenuOpen = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    HexColorPickerInput(
                        label = "Calendar Icon Color",
                        value = draft.calendarIconColorHex,
                        onValueChange = { draft = draft.copy(calendarIconColorHex = it) }
                    )

                    HorizontalDivider(color = Color(0xFFF1F5F9))

                    // Status Badge & Progress Colors (Responsive 3-column / 2+1 column layout)
                    Text("Status Badge Colors", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF334155))
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val isNarrow = maxWidth < 480.dp
                        if (isNarrow) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    HexColorPickerInput(
                                        label = "In-Progress Bg",
                                        value = draft.statusInProgressBgHex,
                                        onValueChange = { draft = draft.copy(statusInProgressBgHex = it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    HexColorPickerInput(
                                        label = "Completed Bg",
                                        value = draft.statusCompletedBgHex,
                                        onValueChange = { draft = draft.copy(statusCompletedBgHex = it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                HexColorPickerInput(
                                    label = "Not Started Bg",
                                    value = draft.statusNotStartedBgHex,
                                    onValueChange = { draft = draft.copy(statusNotStartedBgHex = it) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                HexColorPickerInput(
                                    label = "In-Progress Bg",
                                    value = draft.statusInProgressBgHex,
                                    onValueChange = { draft = draft.copy(statusInProgressBgHex = it) },
                                    modifier = Modifier.weight(1f)
                                )
                                HexColorPickerInput(
                                    label = "Completed Bg",
                                    value = draft.statusCompletedBgHex,
                                    onValueChange = { draft = draft.copy(statusCompletedBgHex = it) },
                                    modifier = Modifier.weight(1f)
                                )
                                HexColorPickerInput(
                                    label = "Not Started Bg",
                                    value = draft.statusNotStartedBgHex,
                                    onValueChange = { draft = draft.copy(statusNotStartedBgHex = it) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    Text("Progress Bar & Percentage", fontWeight = FontWeight.Bold, fontSize = 12.5.sp, color = Color(0xFF334155))
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val isNarrow = maxWidth < 480.dp
                        if (isNarrow) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    HexColorPickerInput(
                                        label = "Progress Bar Fill",
                                        value = draft.progressBarColorHex,
                                        onValueChange = { draft = draft.copy(progressBarColorHex = it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    HexColorPickerInput(
                                        label = "Track Background",
                                        value = draft.progressTrackColorHex,
                                        onValueChange = { draft = draft.copy(progressTrackColorHex = it) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                HexColorPickerInput(
                                    label = "Percentage Text",
                                    value = draft.progressPercentTextColorHex,
                                    onValueChange = { draft = draft.copy(progressPercentTextColorHex = it) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        } else {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                HexColorPickerInput(
                                    label = "Progress Bar Fill",
                                    value = draft.progressBarColorHex,
                                    onValueChange = { draft = draft.copy(progressBarColorHex = it) },
                                    modifier = Modifier.weight(1f)
                                )
                                HexColorPickerInput(
                                    label = "Track Background",
                                    value = draft.progressTrackColorHex,
                                    onValueChange = { draft = draft.copy(progressTrackColorHex = it) },
                                    modifier = Modifier.weight(1f)
                                )
                                HexColorPickerInput(
                                    label = "Percentage Text",
                                    value = draft.progressPercentTextColorHex,
                                    onValueChange = { draft = draft.copy(progressPercentTextColorHex = it) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Arrow Action Button
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        HexColorPickerInput(
                            label = "Arrow Button Background",
                            value = draft.arrowBgColorHex,
                            onValueChange = { draft = draft.copy(arrowBgColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                        HexColorPickerInput(
                            label = "Arrow Icon Color",
                            value = draft.arrowIconColorHex,
                            onValueChange = { draft = draft.copy(arrowIconColorHex = it) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                HorizontalDivider(color = Color(0xFFE2E8F0))

                // Action Buttons Bar (Responsive single row vs 2-row layout)
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val isNarrow = maxWidth < 480.dp
                    if (isNarrow) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        val defaultConf = MonthlyCaCardAppearanceConfig()
                                        draft = defaultConf
                                        SampleData.updateMonthlyCaAppearanceConfig(defaultConf)
                                        Toast.makeText(context, "Reset to default theme!", Toast.LENGTH_SHORT).show()
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Reset to Default", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                OutlinedButton(
                                    onClick = {
                                        SampleData.updateMonthlyCaAppearanceConfig(draft)
                                        Toast.makeText(context, "Design draft saved!", Toast.LENGTH_SHORT).show()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Save Draft", fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            Button(
                                onClick = {
                                    val targetApps = when (draft.targetScope) {
                                        "ALL" -> (SampleData.appsListState.map { it.id } + listOf(currentActiveAppId, "global")).distinct()
                                        "SELECTED" -> draft.selectedAppIds.ifEmpty { listOf(currentActiveAppId) }
                                        else -> listOf(currentActiveAppId)
                                    }
                                    SampleData.updateMonthlyCaAppearanceConfig(draft, targetApps)
                                    targetApps.forEach { appId ->
                                        FirebaseSyncManager.syncMonthlyCaAppearanceConfigToFirestore(appId, draft)
                                    }
                                    Toast.makeText(
                                        context,
                                        "Published to ${targetApps.size} app(s)!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Publish, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Publish Design", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val defaultConf = MonthlyCaCardAppearanceConfig()
                                    draft = defaultConf
                                    SampleData.updateMonthlyCaAppearanceConfig(defaultConf)
                                    Toast.makeText(context, "Reset to default theme!", Toast.LENGTH_SHORT).show()
                                },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFDC2626)),
                                border = BorderStroke(1.dp, Color(0xFFFCA5A5))
                            ) {
                                Text("Reset to Default", fontSize = 12.sp)
                            }

                            Spacer(modifier = Modifier.weight(1f))

                            OutlinedButton(
                                onClick = {
                                    SampleData.updateMonthlyCaAppearanceConfig(draft)
                                    Toast.makeText(context, "Design draft saved!", Toast.LENGTH_SHORT).show()
                                }
                            ) {
                                Text("Save Draft", fontSize = 12.sp)
                            }

                            Button(
                                onClick = {
                                    val targetApps = when (draft.targetScope) {
                                        "ALL" -> (SampleData.appsListState.map { it.id } + listOf(currentActiveAppId, "global")).distinct()
                                        "SELECTED" -> draft.selectedAppIds.ifEmpty { listOf(currentActiveAppId) }
                                        else -> listOf(currentActiveAppId)
                                    }
                                    SampleData.updateMonthlyCaAppearanceConfig(draft, targetApps)
                                    targetApps.forEach { appId ->
                                        FirebaseSyncManager.syncMonthlyCaAppearanceConfigToFirestore(appId, draft)
                                    }
                                    Toast.makeText(
                                        context,
                                        "Published to ${targetApps.size} app(s)!",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                            ) {
                                Icon(Icons.Default.Publish, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Publish Design", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HexColorPickerInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    presetSwatches: List<String> = listOf("#FFF1F2", "#E11D48", "#0F172A", "#16A34A", "#F59E0B", "#2563EB", "#7C3AED", "#FFFFFF", "#64748B")
) {
    val parsedColor = remember(value) { safeParseColor(value, Color.Gray) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = label, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, color = Color(0xFF334155))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(parsedColor)
                    .border(1.dp, Color(0xFFCBD5E1), RoundedCornerShape(8.dp))
            )
            OutlinedTextField(
                value = value,
                onValueChange = { input ->
                    val clean = input.trim().uppercase()
                    onValueChange(if (clean.startsWith("#")) clean else "#$clean")
                },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color(0xFF2563EB),
                    unfocusedBorderColor = Color(0xFFCBD5E1)
                )
            )
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(presetSwatches) { hex ->
                val c = safeParseColor(hex, Color.Transparent)
                Box(
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(1.dp, if (hex.equals(value, ignoreCase = true)) Color(0xFF2563EB) else Color(0xFFE2E8F0), CircleShape)
                        .clickable { onValueChange(hex) }
                )
            }
        }
    }
}

private fun safeParseColor(hexStr: String?, defaultColor: Color): Color {
    if (hexStr.isNullOrBlank()) return defaultColor
    return try {
        val cleaned = hexStr.trim()
            .removePrefix("#")
            .removePrefix("0x")
            .removePrefix("0X")
        val colorLong = when (cleaned.length) {
            3 -> {
                val r = cleaned[0].toString().repeat(2)
                val g = cleaned[1].toString().repeat(2)
                val b = cleaned[2].toString().repeat(2)
                ("FF" + r + g + b).toLong(16)
            }
            6 -> {
                ("FF" + cleaned).toLong(16)
            }
            8 -> {
                cleaned.toLong(16)
            }
            else -> return defaultColor
        }
        Color(colorLong)
    } catch (e: Exception) {
        defaultColor
    }
}

