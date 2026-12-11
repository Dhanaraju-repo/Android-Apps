package com.example.ui.screens

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.SampleData
import com.example.model.ContentFileRecord
import com.example.model.ManagedContentAssetType
import com.example.model.SynchronizedDeletionPlan
import com.example.util.AdminSessionManager
import com.example.util.ContentFileRegistryEngine
import com.example.util.ContentStatisticsEngine
import com.example.util.PdfUploadMetricsCalculator
import com.example.util.UniversalCurrentAffairsManager
import kotlinx.coroutines.launch

/**
 * Centralized Category-Wise Content & Translation File Manager with once-per-file
 * deduplicated statistics, hierarchy grouping, inline preview/editing, and
 * synchronized deletion.
 */
@Composable
fun AdminContentFileManagerSection(
    selectedAppId: String = "ALL"
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var filterAppId by remember(selectedAppId) { mutableStateOf(selectedAppId.ifBlank { "ALL" }) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedTypeFilter by remember { mutableStateOf<ManagedContentAssetType?>(null) }
    var hierarchyMode by remember { mutableIntStateOf(0) } // 0 = All, 1 = Syllabus, 2 = Current Affairs

    var previewFile by remember { mutableStateOf<ContentFileRecord?>(null) }
    var editingFile by remember { mutableStateOf<ContentFileRecord?>(null) }
    var editTitleInput by remember { mutableStateOf("") }
    var editPublishedFlag by remember { mutableStateOf(true) }
    var pendingDeletePlan by remember { mutableStateOf<SynchronizedDeletionPlan?>(null) }
    var isDeleting by remember { mutableStateOf(false) }
    var lastSyncMessage by remember { mutableStateOf<String?>(null) }

    val revision = ContentFileRegistryEngine.registryRevision.intValue
    val activeQSig = SampleData.activeQuestionSignature()
    val allRecords = remember(
        filterAppId,
        revision,
        activeQSig,
        SampleData.pdfDocumentsState.size,
        SampleData.webUrlContentsState.size,
        SampleData.currentAffairsState.size,
        UniversalCurrentAffairsManager.currentAffairsWebUrlsState.size
    ) {
        ContentFileRegistryEngine.buildCategoryFileIndex(filterAppId)
    }

    val filteredRecords = remember(allRecords, searchQuery, selectedTypeFilter, hierarchyMode) {
        val q = searchQuery.trim()
        allRecords.filter { rec ->
            val matchScope = when (hierarchyMode) {
                1 -> !rec.category.isCurrentAffairs
                2 -> rec.category.isCurrentAffairs
                else -> true
            }
            val matchType = selectedTypeFilter == null || rec.assetType == selectedTypeFilter
            val matchQuery = q.isBlank() ||
                rec.title.contains(q, ignoreCase = true) ||
                rec.fileName.contains(q, ignoreCase = true) ||
                rec.fileId.contains(q, ignoreCase = true) ||
                rec.category.folderPath.contains(q, ignoreCase = true) ||
                rec.sourceUrl.contains(q, ignoreCase = true)
            matchScope && matchType && matchQuery
        }
    }

    val oncePerFileTotals = remember(filteredRecords) {
        ContentFileRegistryEngine.computeDeduplicatedAggregateStats(filteredRecords)
    }

    val groupedByFolder = remember(filteredRecords) {
        filteredRecords.groupBy { it.category.folderPath }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_content_file_manager"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Deduplicated Once-Per-File Translation Stats Summary Banner (Pastel Lavender)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFEDE9FE),
            border = BorderStroke(1.dp, Color(0xFFC4B5FD)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            Icons.Default.FolderCopy,
                            contentDescription = "Category-Wise File Manager",
                            tint = Color(0xFF4338CA),
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = "Category-Wise File & Translation Manager",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = Color(0xFF312E81)
                            )
                            Text(
                                text = "${filteredRecords.size} unique files • Deduplicated once-per-file stats",
                                fontSize = 11.sp,
                                color = Color(0xFF4338CA)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FileStatPill("Translated", oncePerFileTotals.successfullyTranslated, Color(0xFFECFDF5), Color(0xFF047857))
                    FileStatPill("Approved MCQs", oncePerFileTotals.approvedMcqs, Color(0xFFE0F2FE), Color(0xFF0369A1))
                    FileStatPill("Pending", oncePerFileTotals.pending, Color(0xFFFFF3EB), Color(0xFFB45309))
                    FileStatPill("Failed", oncePerFileTotals.failed, Color(0xFFFFECEF), Color(0xFFBE123C))
                    FileStatPill("Rejected", oncePerFileTotals.rejected, Color(0xFFF3F0FF), Color(0xFF6D28D9))
                }
            }
        }

        lastSyncMessage?.let { msg ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFECFDF5),
                border = BorderStroke(1.dp, Color(0xFF6EE7B7)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF059669), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(msg, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, color = Color(0xFF065F46), modifier = Modifier.weight(1f))
                }
            }
        }

        // Filters Card (Pastel Ice Blue)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFF6F9FC),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search file ID, name, URL, Subject / Year / Month...", fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search files") },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Clear search")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("file_manager_search_input")
                )

                // App Filter Chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = filterAppId.equals("ALL", ignoreCase = true),
                        onClick = { filterAppId = "ALL" },
                        label = { Text("All Apps", maxLines = 1, softWrap = false, fontSize = 11.sp) }
                    )
                    SampleData.appsListState.forEach { app ->
                        FilterChip(
                            selected = filterAppId.equals(app.id, ignoreCase = true),
                            onClick = { filterAppId = app.id },
                            label = { Text(app.name, maxLines = 1, softWrap = false, fontSize = 11.sp) }
                        )
                    }
                }

                // Hierarchy + Type Filter Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "All Folders", 1 to "Syllabus Hierarchy", 2 to "Current Affairs (Year/Month)").forEach { (mode, label) ->
                        FilterChip(
                            selected = hierarchyMode == mode,
                            onClick = { hierarchyMode = mode },
                            label = { Text(label, maxLines = 1, softWrap = false, fontSize = 11.sp) }
                        )
                    }
                    FilterChip(
                        selected = selectedTypeFilter == null,
                        onClick = { selectedTypeFilter = null },
                        label = { Text("All Types", maxLines = 1, softWrap = false, fontSize = 11.sp) }
                    )
                    ManagedContentAssetType.entries.forEach { assetType ->
                        FilterChip(
                            selected = selectedTypeFilter == assetType,
                            onClick = { selectedTypeFilter = if (selectedTypeFilter == assetType) null else assetType },
                            label = { Text(assetType.label, maxLines = 1, softWrap = false, fontSize = 11.sp) }
                        )
                    }
                }
            }
        }

        if (groupedByFolder.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFFF3F0FF),
                border = BorderStroke(1.dp, Color(0xFFDDD6FE)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, contentDescription = null, tint = Color(0xFF6D28D9), modifier = Modifier.size(28.dp))
                    Text("No matching files in this category", fontWeight = FontWeight.Bold, color = Color(0xFF312E81), fontSize = 13.sp)
                    Text("Try switching filters or upload new JSON, PDF, or URL content.", fontSize = 11.5.sp, color = Color(0xFF475569))
                }
            }
        } else {
            groupedByFolder.forEach { (folderPath, files) ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFFF6F9FC),
                    border = BorderStroke(1.dp, Color(0xFFDCE7F3)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(Icons.Default.Folder, contentDescription = null, tint = Color(0xFF0284C7), modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = folderPath,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 12.5.sp,
                                    color = Color(0xFF0F172A),
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFFE0F2FE)) {
                                Text(
                                    text = "${files.size} file(s)",
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF0369A1),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        files.forEach { record ->
                            ContentFileItemCard(
                                record = record,
                                onPreview = { previewFile = record },
                                onEdit = {
                                    editingFile = record
                                    editTitleInput = record.title
                                    editPublishedFlag = record.publicationStatus.equals("PUBLISHED", ignoreCase = true)
                                },
                                onDelete = {
                                    if (AdminSessionManager.checkPermissionOrNotify(context, "Delete Content File")) {
                                        pendingDeletePlan = ContentFileRegistryEngine.buildDeletionPlan(record)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    previewFile?.let { rec ->
        AlertDialog(
            onDismissRequest = { previewFile = null },
            containerColor = Color(0xFFF6F9FC),
            title = {
                Text(rec.title, fontWeight = FontWeight.Bold, color = Color(0xFF0F172A), fontSize = 15.sp)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Unique File ID: ${rec.fileId}", fontSize = 11.sp, color = Color(0xFF334155), fontWeight = FontWeight.SemiBold)
                    Text("Folder: ${rec.category.folderPath}", fontSize = 11.sp, color = Color(0xFF475569))
                    Text("Type: ${rec.assetType.label} • Status: ${rec.publicationStatus}", fontSize = 11.sp, color = Color(0xFF475569))
                    if (rec.sourceUrl.isNotBlank()) {
                        Text("Source URL: ${rec.sourceUrl}", fontSize = 11.sp, color = Color(0xFF1D4ED8))
                    }
                    if (rec.sizeBytes > 0L) {
                        Text("Size: ${PdfUploadMetricsCalculator.formatByteSize(rec.sizeBytes)}", fontSize = 11.sp, color = Color(0xFF475569))
                    }
                    if (rec.translatedDerivatives.isNotEmpty()) {
                        HorizontalDivider(color = Color(0xFFE2E8F0))
                        Text("Paired Translation Link:", fontWeight = FontWeight.Bold, fontSize = 11.5.sp, color = Color(0xFF312E81))
                        rec.translatedDerivatives.forEach { deriv ->
                            Text(
                                text = "• ${deriv.translatedFileId} (${deriv.languageLabel}) → ${deriv.status} (${deriv.translatedUnits}/${deriv.totalUnits})",
                                fontSize = 11.sp,
                                color = Color(0xFF334155)
                            )
                        }
                    }
                }
            },
            confirmButton = {
                if (rec.sourceUrl.isNotBlank()) {
                    TextButton(onClick = { ContentStatisticsEngine.openExternalUrlSafely(context, rec.sourceUrl) }) {
                        Text("Open URL", maxLines = 1, softWrap = false)
                    }
                }
                TextButton(onClick = { previewFile = null }) {
                    Text("Close", maxLines = 1, softWrap = false)
                }
            }
        )
    }

    editingFile?.let { rec ->
        AlertDialog(
            onDismissRequest = { editingFile = null },
            containerColor = Color(0xFFF3F0FF),
            title = { Text("Edit File Metadata", fontWeight = FontWeight.Bold, color = Color(0xFF312E81)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = editTitleInput,
                        onValueChange = { editTitleInput = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Published to Students", fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = Color(0xFF0F172A))
                        Switch(checked = editPublishedFlag, onCheckedChange = { editPublishedFlag = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = ContentFileRegistryEngine.updateFileMetadata(
                            context = context,
                            record = rec,
                            updatedTitle = editTitleInput,
                            isPublished = editPublishedFlag
                        )
                        if (updated) {
                            Toast.makeText(context, "File metadata updated", Toast.LENGTH_SHORT).show()
                            editingFile = null
                        } else {
                            Toast.makeText(context, "Metadata edit is supported for URLs, PDFs, and CA Articles.", Toast.LENGTH_SHORT).show()
                        }
                    },
                    enabled = editTitleInput.isNotBlank()
                ) {
                    Text("Save", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingFile = null }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        )
    }

    pendingDeletePlan?.let { plan ->
        AlertDialog(
            onDismissRequest = { if (!isDeleting) pendingDeletePlan = null },
            containerColor = Color(0xFFFFECEF),
            title = {
                Text("Confirm Synchronized Deletion", fontWeight = FontWeight.Bold, color = Color(0xFF9F1239))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(plan.summary, fontSize = 12.sp, color = Color(0xFF1E293B))
                    if (plan.associatedTranslatedFileIds.isNotEmpty()) {
                        Text(
                            "Associated translations: ${plan.associatedTranslatedFileIds.joinToString(", ")}",
                            fontSize = 11.sp,
                            color = Color(0xFF881337)
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isDeleting = true
                        scope.launch {
                            val result = ContentFileRegistryEngine.performSynchronizedDelete(
                                context = context,
                                record = plan.targetFile,
                                syncToCloud = true
                            )
                            lastSyncMessage = result.summaryMessage
                            Toast.makeText(context, result.summaryMessage, Toast.LENGTH_LONG).show()
                            isDeleting = false
                            pendingDeletePlan = null
                        }
                    },
                    enabled = !isDeleting,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFBE123C)),
                    modifier = Modifier.testTag("confirm_synchronized_delete_btn")
                ) {
                    Text(if (isDeleting) "Deleting..." else "Delete Permanently", maxLines = 1, softWrap = false)
                }
            },
            dismissButton = {
                TextButton(enabled = !isDeleting, onClick = { pendingDeletePlan = null }) {
                    Text("Cancel", maxLines = 1, softWrap = false)
                }
            }
        )
    }
}

@Composable
private fun FileStatPill(label: String, count: Int, bgColor: Color, textColor: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = BorderStroke(1.dp, textColor.copy(alpha = 0.25f))
    ) {
        Text(
            text = "$label: $count",
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = textColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ContentFileItemCard(
    record: ContentFileRecord,
    onPreview: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    val cardBg = when (record.assetType) {
        ManagedContentAssetType.JSON_PACKAGE -> Color(0xFFECFDF5)
        ManagedContentAssetType.PDF_DOCUMENT, ManagedContentAssetType.CA_PDF_DOCUMENT -> Color(0xFFFFF3EB)
        ManagedContentAssetType.SYLLABUS_URL, ManagedContentAssetType.CA_EXTERNAL_URL -> Color(0xFFF3F0FF)
        ManagedContentAssetType.CA_ARTICLE -> Color(0xFFE0F2FE)
    }
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cardBg,
        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("file_card_${record.fileId}")
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = record.title,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = Color(0xFF0F172A),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${record.assetType.label} • ID: ${record.fileId} • ${record.publicationStatus}",
                        fontSize = 10.5.sp,
                        color = Color(0xFF475569),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (record.translatedDerivatives.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val deriv = record.translatedDerivatives.first()
                    Surface(shape = RoundedCornerShape(6.dp), color = Color(0xFFE0E7FF)) {
                        Text(
                            text = "2nd Lang (${deriv.languageLabel}): ${deriv.status}",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF3730A3),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                    FileStatPill("Translated", record.stats.successfullyTranslated, Color(0xFFD1FAE5), Color(0xFF065F46))
                    if (record.assetType == ManagedContentAssetType.JSON_PACKAGE) {
                        FileStatPill("Approved MCQs", record.stats.approvedMcqs, Color(0xFFE0F2FE), Color(0xFF0369A1))
                    }
                    FileStatPill("Pending", record.stats.pending, Color(0xFFFEF3C7), Color(0xFF92400E))
                    if (record.stats.failed > 0) {
                        FileStatPill("Failed", record.stats.failed, Color(0xFFFFE4E6), Color(0xFF9F1239))
                    }
                    if (record.stats.rejected > 0) {
                        FileStatPill("Rejected", record.stats.rejected, Color(0xFFF3E8FF), Color(0xFF6B21A8))
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onPreview,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("preview_file_${record.fileId}")
                ) {
                    Icon(Icons.Default.Visibility, contentDescription = "Preview", modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Preview", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
                if (record.assetType != ManagedContentAssetType.JSON_PACKAGE) {
                    TextButton(
                        onClick = onEdit,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("edit_file_${record.fileId}")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit metadata", modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Edit", fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                    }
                }
                TextButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("delete_file_${record.fileId}")
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = "Synchronized delete", tint = Color(0xFFBE123C), modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync Delete", color = Color(0xFFBE123C), fontSize = 11.5.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
