package com.example.ui.screens

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.model.CulturalCarouselItem
import com.example.repository.CulturalCarouselRepository
import com.example.data.SampleData
import com.example.ui.components.AndhraCulturalCarousel
import com.example.util.AdminContentLifecycleService
import com.example.util.AdminFirebaseAuthManager
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Admin Cultural Carousel Management Screen.
 * Allows administrators to add, edit, reorder, toggle, and synchronize
 * Andhra Pradesh cultural hero carousel images dynamically without requiring app updates.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminCulturalCarouselTab(
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val currentAppId by SampleData.currentActiveAppId
    val repository = remember(currentAppId) { CulturalCarouselRepository.getInstance(context, currentAppId) }

    val allItems by repository.allItems.collectAsState()
    val enabledItems by repository.enabledItems.collectAsState()
    val isLoading by repository.isLoading.collectAsState()

    var showEditDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<CulturalCarouselItem?>(null) }
    var showDeleteConfirmDialog by remember { mutableStateOf<CulturalCarouselItem?>(null) }
    var showResetConfirmDialog by remember { mutableStateOf(false) }
    var previewMode by remember { mutableStateOf(true) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
            .padding(12.dp)
            .testTag("admin_cultural_carousel_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // 1. HEADER CARD: Title + Actions (Pastel Peach)
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = Color(0xFFFFF3EB),
            border = BorderStroke(1.dp, Color(0xFFFED7AA)),
            shadowElevation = 1.dp,
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .wrapContentHeight()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Cultural Carousel Manager",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFFECFDF5),
                                border = BorderStroke(0.5.dp, Color(0xFFA7F3D0))
                            ) {
                                Text(
                                    text = "LIVE CLOUD SYNC",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF047857),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = "ఆంధ్రప్రదేశ్ సాంస్కృతిక దృశ్యమాల నిర్వహణ • Login & OTP Hero",
                            fontSize = 11.5.sp,
                            color = Color(0xFFB45309),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Total Active Slides counter
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFFEFF6FF),
                        border = BorderStroke(0.5.dp, Color(0xFFBFDBFE))
                    ) {
                        Text(
                            text = "${enabledItems.size}/${allItems.size} Active",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF1D4ED8),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                // Recommended Dimensions Banner (16:9, minimum 1080 × 608)
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFFEFF6FF),
                    border = BorderStroke(1.dp, Color(0xFFBFDBFE)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.AspectRatio, contentDescription = null, tint = Color(0xFF2563EB), modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Recommended: 16:9 Aspect Ratio • Minimum 1080 × 608 px",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF1E40AF)
                        )
                    }
                }

                // Action Buttons Row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .wrapContentHeight(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            editingItem = CulturalCarouselItem(id = UUID.randomUUID().toString())
                            showEditDialog = true
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706)),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("admin_add_slide_button")
                    ) {
                        Icon(Icons.Default.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Add Slide",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    OutlinedButton(
                        onClick = { previewMode = !previewMode },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFF2563EB)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF2563EB)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(
                            imageVector = if (previewMode) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (previewMode) "Hide Preview" else "Show Preview",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }

                    OutlinedButton(
                        onClick = { showResetConfirmDialog = true },
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF475569)),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        modifier = Modifier
                            .weight(0.85f)
                            .heightIn(min = 48.dp)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Reset",
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        // 2. LIVE INTERACTIVE CAROUSEL PREVIEW (Collapsible)
        AnimatedVisibility(visible = previewMode && enabledItems.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "LIVE CANDIDATE VIEW PREVIEW",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF334155),
                        letterSpacing = 0.5.sp
                    )
                    Text(
                        text = "Auto-advancing 5.5s • Ken Burns",
                        fontSize = 10.5.sp,
                        color = Color(0xFF64748B)
                    )
                }

                AndhraCulturalCarousel(
                    items = enabledItems,
                    height = 190.dp,
                    compactMode = false
                )
            }
        }

        // 3. SLIDES LIST
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "MANAGE SLIDES & REORDER (${allItems.size})",
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                color = Color(0xFF0F172A),
                letterSpacing = 0.5.sp
            )
            Text(
                text = "Instant Backend Sync",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color(0xFF059669)
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(allItems, key = { _, item -> item.id }) { index, item ->
                AdminCulturalSlideCard(
                    item = item,
                    index = index,
                    totalCount = allItems.size,
                    onToggleEnabled = { enabled ->
                        coroutineScope.launch {
                            val result = repository.toggleItemEnabled(item.id, enabled)
                            result.onSuccess {
                                Toast.makeText(context, "${item.title} ${if (enabled) "Enabled" else "Disabled"}", Toast.LENGTH_SHORT).show()
                            }.onFailure { err ->
                                Toast.makeText(context, "Toggle failed: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onMoveUp = {
                        if (index > 0) {
                            coroutineScope.launch {
                                val mutable = allItems.toMutableList()
                                java.util.Collections.swap(mutable, index, index - 1)
                                repository.reorderItems(mutable).onFailure { err ->
                                    Toast.makeText(context, "Reorder failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    onMoveDown = {
                        if (index < allItems.size - 1) {
                            coroutineScope.launch {
                                val mutable = allItems.toMutableList()
                                java.util.Collections.swap(mutable, index, index + 1)
                                repository.reorderItems(mutable).onFailure { err ->
                                    Toast.makeText(context, "Reorder failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    onEdit = {
                        editingItem = item
                        showEditDialog = true
                    },
                    onDelete = {
                        showDeleteConfirmDialog = item
                    }
                )
            }
        }
    }

    // 4. ADD / EDIT DIALOG
    if (showEditDialog && editingItem != null) {
        AdminSlideEditDialog(
            initialItem = editingItem!!,
            currentAppId = currentAppId,
            onDismiss = {
                showEditDialog = false
                editingItem = null
            },
            onSaveWithScope = { updated, targetAppIds ->
                coroutineScope.launch {
                    val appsToPublish = if (targetAppIds.isEmpty()) listOf(currentAppId) else targetAppIds.distinct()
                    if (appsToPublish.size == 1 && appsToPublish.first() == currentAppId) {
                        val exists = repository.allItems.value.any { it.id == updated.id }
                        val itemForApp = updated.copy(appId = currentAppId)
                        val result = if (exists) repository.updateItem(itemForApp) else repository.addItem(itemForApp)
                        result.onSuccess {
                            Toast.makeText(context, "✅ Slide saved to cloud!", Toast.LENGTH_SHORT).show()
                            showEditDialog = false
                            editingItem = null
                        }.onFailure { err ->
                            Toast.makeText(context, "Slide save failed: ${err.message}", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        try {
                            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(
                                context = context,
                                appId = currentAppId
                            )
                            authCheck.getOrElse { err ->
                                Toast.makeText(context, err.message ?: "Administrator authorization required for multi-app carousel publish.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            val nowUpdated = System.currentTimeMillis()
                            AdminContentLifecycleService.publishMultiAppContent(
                                contentType = "CAROUSEL_ITEM",
                                resourceId = updated.id,
                                targetAppIds = appsToPublish,
                                payload = mapOf(
                                    "id" to updated.id,
                                    "title" to updated.title,
                                    "teluguTitle" to updated.teluguTitle,
                                    "subtitle" to updated.subtitle,
                                    "description" to updated.description,
                                    "tag" to updated.tag,
                                    "badgeText" to updated.badgeText,
                                    "imageUrl" to updated.imageUrl,
                                    "isEnabled" to updated.isEnabled,
                                    "orderIndex" to updated.orderIndex,
                                    "updatedAt" to nowUpdated
                                )
                            )
                            if (appsToPublish.contains(currentAppId)) {
                                repository.updateItem(updated.copy(updatedAt = nowUpdated))
                            }
                            Toast.makeText(
                                context,
                                "✅ Slide Published to ${appsToPublish.size} App(s)!",
                                Toast.LENGTH_SHORT
                            ).show()
                            showEditDialog = false
                            editingItem = null
                        } catch (e: Exception) {
                            Toast.makeText(context, "Multi-app carousel publish failed: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        )
    }

    // 5. DELETE CONFIRMATION DIALOG
    if (showDeleteConfirmDialog != null) {
        val itemToDelete = showDeleteConfirmDialog!!
        AlertDialog(
            onDismissRequest = { showDeleteConfirmDialog = null },
            title = { Text("Delete Cultural Slide?", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "Are you sure you want to remove \"${itemToDelete.title}\" from the candidate carousel? This action will remove it from both local cache and Cloud Firestore.",
                    color = Color(0xFF475569)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch {
                            repository.deleteItem(itemToDelete.id)
                                .onSuccess {
                                    Toast.makeText(context, "Slide deleted from cloud", Toast.LENGTH_SHORT).show()
                                    showDeleteConfirmDialog = null
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "Delete failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Text("Delete", fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirmDialog = null }) {
                    Text("Cancel", color = Color(0xFF64748B))
                }
            },
            containerColor = Color(0xFFFFECEF)
        )
    }

    // 6. RESET TO DEFAULTS CONFIRMATION DIALOG
    if (showResetConfirmDialog) {
        AlertDialog(
            onDismissRequest = { showResetConfirmDialog = false },
            title = { Text("Reset to Andhra Heritage Defaults?", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    "This will restore the 8 official curated Andhra Pradesh cultural slides (Araku Valley, Dhimsa Tribal Dance, Eastern Ghats, Lepakshi, Borra Caves, Tirumala Seshachalam, Prakasam Barrage, Kalamkari Heritage).",
                    color = Color(0xFF475569)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        coroutineScope.launch {
                            repository.resetToDefaults()
                                .onSuccess {
                                    Toast.makeText(context, "✅ Restored official Andhra cultural slides!", Toast.LENGTH_SHORT).show()
                                    showResetConfirmDialog = false
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, "Reset failed: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF059669))
                ) {
                    Text("Confirm Reset", fontWeight = FontWeight.Bold, color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmDialog = false }) {
                    Text("Cancel", color = Color(0xFF64748B))
                }
            },
            containerColor = Color(0xFFF6F9FC)
        )
    }
}

/**
 * Individual Slide Management Card
 */
@Composable
private fun AdminCulturalSlideCard(
    item: CulturalCarouselItem,
    index: Int,
    totalCount: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color(0xFFF6F9FC),
        border = BorderStroke(
            width = 1.dp,
            color = if (item.isEnabled) Color(0xFFCBD5E1) else Color(0xFFE2E8F0)
        ),
        shadowElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("admin_slide_card_${item.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Reorder Column (Move Up / Down)
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                IconButton(
                    onClick = onMoveUp,
                    enabled = index > 0,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowUp,
                        contentDescription = "Move Up",
                        tint = if (index > 0) Color(0xFF2563EB) else Color(0xFFCBD5E1)
                    )
                }

                Surface(
                    shape = CircleShape,
                    color = Color(0xFFF1F5F9),
                    modifier = Modifier.size(24.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "${index + 1}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF334155)
                        )
                    }
                }

                IconButton(
                    onClick = onMoveDown,
                    enabled = index < totalCount - 1,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.KeyboardArrowDown,
                        contentDescription = "Move Down",
                        tint = if (index < totalCount - 1) Color(0xFF2563EB) else Color(0xFFCBD5E1)
                    )
                }
            }

            // Thumbnail Image
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFFF8FAFC),
                border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(10.dp))
            ) {
                if (item.imageUrl.isNotBlank()) {
                    com.example.ui.components.AppFhdImage(
                        imageUrl = item.imageUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        cacheBustKey = "admin_carousel_${item.id}_${item.imageUrl.hashCode()}_${item.updatedAt}",
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(Icons.Default.Landscape, contentDescription = null, tint = Color(0xFF94A3B8))
                    }
                }
            }

            // Slide Info Column
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Badge + Status
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xFFFEF3C7),
                        border = BorderStroke(0.8.dp, Color(0xFFFDE68A))
                    ) {
                        Text(
                            text = item.badgeText.uppercase(),
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFB45309),
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = Color(0xFFF1F5F9)
                    ) {
                        Text(
                            text = item.tag,
                            fontSize = 9.sp,
                            color = Color(0xFF475569),
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                        )
                    }
                }

                // English Title
                Text(
                    text = item.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (item.isEnabled) Color(0xFF0F172A) else Color(0xFF94A3B8),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                // Telugu Cultural Title
                if (item.teluguTitle.isNotBlank()) {
                    Text(
                        text = item.teluguTitle,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (item.isEnabled) Color(0xFFD97706) else Color(0xFF94A3B8),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Subtitle
                Text(
                    text = item.subtitle,
                    fontSize = 11.sp,
                    color = Color(0xFF64748B),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            // Enable Toggle + Edit + Delete Column
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                // Enable/Disable Switch
                Switch(
                    checked = item.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Color(0xFF10B981)
                    ),
                    modifier = Modifier.scale(0.85f)
                )

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        onClick = onEdit,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Edit Slide",
                            tint = Color(0xFF2563EB),
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete Slide",
                            tint = Color(0xFFDC2626),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialog for Adding or Editing an Andhra Cultural Carousel Slide
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminSlideEditDialog(
    initialItem: CulturalCarouselItem,
    currentAppId: String,
    onDismiss: () -> Unit,
    onSaveWithScope: (CulturalCarouselItem, List<String>) -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val allApps = SampleData.appsListState

    var title by remember { mutableStateOf(initialItem.title) }
    var teluguTitle by remember { mutableStateOf(initialItem.teluguTitle) }
    var subtitle by remember { mutableStateOf(initialItem.subtitle) }
    var badgeText by remember { mutableStateOf(initialItem.badgeText) }
    var tag by remember { mutableStateOf(initialItem.tag) }
    var imageUrl by remember { mutableStateOf(initialItem.imageUrl) }
    var description by remember { mutableStateOf(initialItem.description) }
    var isEnabled by remember { mutableStateOf(initialItem.isEnabled) }
    var isUploadingImage by remember { mutableStateOf(false) }
    var uploadErrorMessage by remember { mutableStateOf<String?>(null) }
    var previewRevision by remember { mutableIntStateOf(0) }

    // App Targeting Mode: 0 = Single App (Active), 1 = Selective Apps, 2 = All Apps
    var targetScopeMode by remember { mutableIntStateOf(0) }
    var selectedTargetAppIds by remember { mutableStateOf(setOf(currentAppId)) }

    // Zero-permission Android Photo Picker (Google Play Policy Compliant)
    val launchCarouselCropPicker = com.example.ui.components.rememberAdminImageCropPicker(
        spec = com.example.ui.components.UploadImageType.HEADER_BANNER
    ) { croppedUri ->
        isUploadingImage = true
        uploadErrorMessage = null
        val previousUrl = imageUrl
        // Show immediate local preview before upload finishes
        imageUrl = croppedUri.toString()
        previewRevision += 1
        coroutineScope.launch {
            try {
                val savedPath = com.example.util.ImageStorageManager.persistPickedImage(
                    context = context,
                    sourceUri = croppedUri,
                    entityType = "carousel_slide",
                    awaitCloudSync = true,
                    appId = currentAppId,
                    contentRelationId = initialItem.id
                )
                if (previousUrl.isNotBlank() && previousUrl != savedPath) {
                    com.example.util.ImageStorageManager.invalidateImageCache(context, previousUrl)
                }
                imageUrl = savedPath
                previewRevision += 1
                Toast.makeText(context, "Image uploaded & verified for carousel", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                uploadErrorMessage = e.message ?: "Image upload failed"
                Toast.makeText(context, "Image upload failed: ${e.message}", Toast.LENGTH_LONG).show()
            } finally {
                isUploadingImage = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color(0xFFF6F9FC),
            border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.92f)
                .padding(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = if (initialItem.title.isBlank()) "Add Cultural Carousel Slide" else "Edit Cultural Slide",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF0F172A)
                        )
                        Text(
                            text = "Recommended: 16:9 Aspect Ratio • Minimum 1080 × 608 px",
                            fontSize = 11.5.sp,
                            color = Color(0xFFB45309),
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = Color(0xFF64748B))
                    }
                }

                HorizontalDivider(color = Color(0xFFE2E8F0))

                // Scrollable Form Fields
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // 16:9 Cropped Image Preview & Upload Row
                    Text(
                        text = "LIVE 16:9 CROPPED PREVIEW (1080 × 608)",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF0284C7)
                    )
                    if (isUploadingImage) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            text = "Uploading & syncing image to cloud CDN...",
                            fontSize = 11.sp,
                            color = Color(0xFF0369A1),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    uploadErrorMessage?.let { err ->
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = Color(0xFFFFECEF),
                            border = BorderStroke(1.dp, Color(0xFFFDA4AF)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = err,
                                fontSize = 11.sp,
                                color = Color(0xFF9F1239),
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFEDF2F7),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            if (imageUrl.isNotBlank()) {
                                com.example.ui.components.AppFhdImage(
                                    imageUrl = imageUrl,
                                    contentDescription = title,
                                    contentScale = ContentScale.Crop,
                                    cacheBustKey = "admin_carousel_preview_${imageUrl.hashCode()}_$previewRevision",
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Text(
                                        "No Image Selected • Enter URL or Upload Local Image (16:9, min 1080×608)",
                                        fontSize = 11.5.sp,
                                        color = Color(0xFF64748B),
                                        modifier = Modifier.padding(16.dp)
                                    )
                                }
                            }

                            // Pick / Replace button overlay
                            Button(
                                onClick = {
                                    if (!isUploadingImage) launchCarouselCropPicker()
                                },
                                enabled = !isUploadingImage,
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF0284C7)),
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                                    .heightIn(min = 48.dp)
                                    .testTag("carousel_pick_image_button")
                            ) {
                                Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (isUploadingImage) "Uploading..." else if (imageUrl.isBlank()) "Upload Local Image" else "Replace Image",
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                    }

                    // Image URL Input
                    OutlinedTextField(
                        value = imageUrl,
                        onValueChange = { imageUrl = it },
                        label = { Text("Image URL or Local Path") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF0F172A),
                            unfocusedTextColor = Color(0xFF0F172A),
                            focusedBorderColor = Color(0xFF0284C7),
                            unfocusedBorderColor = Color(0xFFCBD5E1),
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        )
                    )

                    // Target Apps Selection (Single App / Selective Apps / All Apps)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFF8FAFC),
                        border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Target Apps Distribution",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0F172A)
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf(
                                    0 to "Single App",
                                    1 to "Selective Apps",
                                    2 to "All Apps (${allApps.size})"
                                ).forEach { (mode, label) ->
                                    val selected = targetScopeMode == mode
                                    FilterChip(
                                        selected = selected,
                                        onClick = {
                                            targetScopeMode = mode
                                            when (mode) {
                                                0 -> selectedTargetAppIds = setOf(currentAppId)
                                                2 -> selectedTargetAppIds = allApps.map { it.id }.toSet()
                                            }
                                        },
                                        label = { Text(label, fontSize = 11.sp) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = Color(0xFF0284C7),
                                            selectedLabelColor = Color.White,
                                            containerColor = Color.White,
                                            labelColor = Color(0xFF475569)
                                        )
                                    )
                                }
                            }

                            if (targetScopeMode == 1) {
                                Text(
                                    text = "Select Apps (${selectedTargetAppIds.size} selected):",
                                    fontSize = 11.sp,
                                    color = Color(0xFF64748B)
                                )
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 140.dp)
                                        .verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    allApps.forEach { app ->
                                        val isChecked = selectedTargetAppIds.contains(app.id)
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    selectedTargetAppIds = if (isChecked) {
                                                        selectedTargetAppIds - app.id
                                                    } else {
                                                        selectedTargetAppIds + app.id
                                                    }
                                                }
                                                .padding(vertical = 2.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Checkbox(
                                                checked = isChecked,
                                                onCheckedChange = { checked ->
                                                    selectedTargetAppIds = if (checked) {
                                                        selectedTargetAppIds + app.id
                                                    } else {
                                                        selectedTargetAppIds - app.id
                                                    }
                                                }
                                            )
                                            Text(
                                                text = app.name,
                                                fontSize = 12.sp,
                                                color = Color(0xFF1E293B)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Title (English)
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Slide Title (English)") },
                        placeholder = { Text("e.g. Araku Valley & Coffee Plantations") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF0F172A),
                            unfocusedTextColor = Color(0xFF0F172A),
                            focusedBorderColor = Color(0xFFD97706),
                            unfocusedBorderColor = Color(0xFFCBD5E1),
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        )
                    )

                    // Telugu Title
                    OutlinedTextField(
                        value = teluguTitle,
                        onValueChange = { teluguTitle = it },
                        label = { Text("తెలుగు శీర్షిక (Telugu Cultural Title)") },
                        placeholder = { Text("e.g. అరకు లోయ & కాఫీ తోటలు") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF0F172A),
                            unfocusedTextColor = Color(0xFF0F172A),
                            focusedBorderColor = Color(0xFFD97706),
                            unfocusedBorderColor = Color(0xFFCBD5E1),
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        )
                    )

                    // Subtitle / Location
                    OutlinedTextField(
                        value = subtitle,
                        onValueChange = { subtitle = it },
                        label = { Text("Subtitle / Geographic Location") },
                        placeholder = { Text("e.g. Lush Terraced Hills • Eastern Ghats, Visakhapatnam") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF0F172A),
                            unfocusedTextColor = Color(0xFF0F172A),
                            focusedBorderColor = Color(0xFF10B981),
                            unfocusedBorderColor = Color(0xFFCBD5E1),
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        )
                    )

                    // Badge Text & Category Tag
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = badgeText,
                            onValueChange = { badgeText = it },
                            label = { Text("Badge Text") },
                            placeholder = { Text("e.g. NATURAL WONDER") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color(0xFF0F172A),
                                unfocusedTextColor = Color(0xFF0F172A),
                                focusedBorderColor = Color(0xFFD97706),
                                unfocusedBorderColor = Color(0xFFCBD5E1),
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White
                            )
                        )

                        OutlinedTextField(
                            value = tag,
                            onValueChange = { tag = it },
                            label = { Text("Tag Category") },
                            placeholder = { Text("e.g. Landscape, Dance") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color(0xFF0F172A),
                                unfocusedTextColor = Color(0xFF0F172A),
                                focusedBorderColor = Color(0xFF0284C7),
                                unfocusedBorderColor = Color(0xFFCBD5E1),
                                focusedContainerColor = Color.White,
                                unfocusedContainerColor = Color.White
                            )
                        )
                    }

                    // Description
                    OutlinedTextField(
                        value = description,
                        onValueChange = { description = it },
                        label = { Text("Cultural Description (Optional)") },
                        placeholder = { Text("Brief historical or cultural context for aspirants...") },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth(),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF0F172A),
                            unfocusedTextColor = Color(0xFF0F172A),
                            focusedBorderColor = Color(0xFF0284C7),
                            unfocusedBorderColor = Color(0xFFCBD5E1),
                            focusedContainerColor = Color.White,
                            unfocusedContainerColor = Color.White
                        )
                    )

                    // Enabled Toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFFF8FAFC))
                            .border(BorderStroke(1.dp, Color(0xFFE2E8F0)), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("Active in Candidate Carousel", fontWeight = FontWeight.SemiBold, color = Color(0xFF0F172A))
                            Text("When turned on, this slide appears on Login and OTP screens.", fontSize = 11.sp, color = Color(0xFF64748B))
                        }
                        Switch(
                            checked = isEnabled,
                            onCheckedChange = { isEnabled = it },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color(0xFF10B981),
                                checkedTrackColor = Color(0xFFD1FAE5)
                            )
                        )
                    }
                }

                // Action Buttons (Cancel / Publish)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, Color(0xFFCBD5E1))
                    ) {
                        Text("Cancel", color = Color(0xFF475569))
                    }

                    Button(
                        onClick = {
                            if (!isUploadingImage && title.isNotBlank()) {
                                val resolvedTargets = when (targetScopeMode) {
                                    0 -> listOf(currentAppId)
                                    2 -> allApps.map { it.id }
                                    else -> selectedTargetAppIds.toList().ifEmpty { listOf(currentAppId) }
                                }
                                onSaveWithScope(
                                    initialItem.copy(
                                        title = title.trim(),
                                        teluguTitle = teluguTitle.trim(),
                                        subtitle = subtitle.trim(),
                                        badgeText = badgeText.trim().ifBlank { "ANDHRA HERITAGE" },
                                        tag = tag.trim().ifBlank { "Culture" },
                                        imageUrl = imageUrl.trim(),
                                        description = description.trim(),
                                        isEnabled = isEnabled,
                                        updatedAt = System.currentTimeMillis()
                                    ),
                                    resolvedTargets
                                )
                            }
                        },
                        enabled = !isUploadingImage && title.isNotBlank(),
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("carousel_publish_button"),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD97706))
                    ) {
                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Publish Slide", fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                    }
                }
            }
        }
    }
}
