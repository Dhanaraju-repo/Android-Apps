package com.example.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import com.example.data.SampleData
import com.example.model.AdminNotificationModel
import com.example.model.AnimationEngineConfig
import com.example.model.AppWallpaperModel
import com.example.model.CardBorderConfig
import com.example.model.CardImageConfigModel
import com.example.model.CategoryContentCounts
import com.example.model.CurrentAffair
import com.example.model.CurrentAffairsAuditLog
import com.example.model.CurrentAffairsDepartmentConfig
import com.example.model.DrawerConfig
import com.example.model.DynamicThemeConfigModel
import com.example.model.LegalDocument
import com.example.model.LiveDashboardConfig
import com.example.model.LoginHeaderConfigModel
import com.example.model.MonthlyCaCardAppearanceConfig
import com.example.model.MonthlyCurrentAffairsModel
import com.example.model.PdfCardAppearanceConfig
import com.example.model.PdfCardDesignAuthGuard
import com.example.model.PdfDocumentModel
import com.example.model.PromotionalPosterModel
import com.example.model.Question
import com.example.model.Subject
import com.example.model.SupportFaq
import com.example.model.TenantAuthBinding
import com.example.model.ExamContentSourceModel
import com.example.model.TopBarConfig
import com.example.model.TranslationVisibilityConfig
import com.example.model.UserProfileModel
import com.example.model.WebUrlContentModel
import com.example.repository.AppRepository
import com.example.repository.toEntity
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentChange
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.storage.FirebaseStorage
import com.google.firebase.storage.StorageException
import com.google.firebase.storage.StorageMetadata
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Central Firebase Authentication, Named-Database Firestore, and Cloud Storage synchronization
 * engine for multi-tenant APPSC / competitive exam apps.
 */
object FirebaseSyncManager {
    private const val TAG = "FirebaseSyncManager"

    const val ADMIN_EMAIL: String = "sobhadhanaraju2@gmail.com"
    const val FIRESTORE_DATABASE_ID: String = "(default)"

    val masterSyncScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()

    private val _isSyncingState = mutableStateOf(false)
    val isSyncingState: State<Boolean> get() = _isSyncingState

    private val _lastSyncStatusState = mutableStateOf("Synced")
    val lastSyncStatusState: State<String> get() = _lastSyncStatusState

    private val activeListeners = ConcurrentHashMap<String, ListenerRegistration>()

    data class StorageExceptionDiagnosis(
        val userFriendlyMessage: String,
        val isBucketMissing: Boolean = false,
        val errorCode: Int = 0
    )

    data class ValidatedPdfMetadata(
        val isValid: Boolean,
        val fileName: String = "",
        val sizeBytes: Long = 0L,
        val errorMessage: String? = null
    )

    data class UploadedCloudMediaMetadata(
        val downloadUrl: String,
        val storagePath: String,
        val verifiedSizeBytes: Long = 0L
    )

    private fun ensureFirebaseInitialized(context: Context? = null): FirebaseApp? {
        val ctx = context ?: SampleData.getAppContext()
        return try {
            FirebaseApp.getInstance()
        } catch (_: IllegalStateException) {
            if (ctx != null) {
                try {
                    FirebaseApp.initializeApp(ctx.applicationContext)
                } catch (_: Exception) {
                    null
                }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    val auth: FirebaseAuth
        get() {
            val app = ensureFirebaseInitialized()
            return if (app != null) FirebaseAuth.getInstance(app) else FirebaseAuth.getInstance()
        }

    val firestore: FirebaseFirestore
        get() {
            val app = ensureFirebaseInitialized()
            return if (app != null) {
                FirebaseFirestore.getInstance(app, FIRESTORE_DATABASE_ID)
            } else {
                FirebaseFirestore.getInstance(FIRESTORE_DATABASE_ID)
            }
        }

    val storage: FirebaseStorage
        get() {
            val app = ensureFirebaseInitialized()
            return if (app != null) FirebaseStorage.getInstance(app) else FirebaseStorage.getInstance()
        }

    fun getTenantAuth(appId: String, context: Context? = null): FirebaseAuth {
        ensureFirebaseInitialized(context)
        val instance = auth
        TenantAuthManager.configureAuthForTenant(
            auth = instance,
            appIdOverride = appId,
            context = context
        )
        return instance
    }

    fun isCurrentSessionSingleAdmin(context: Context? = SampleData.getAppContext()): Boolean {
        return try {
            AdminAuthorizationManager.isAuthorizedAdminSession(context)
        } catch (_: Exception) {
            false
        }
    }

    fun diagnoseStorageException(
        exception: Throwable,
        bucket: String?,
        storagePath: String?
    ): StorageExceptionDiagnosis {
        val storageEx = (exception as? StorageException)
            ?: (exception.cause as? StorageException)
        val code = storageEx?.errorCode ?: 0
        val httpCode = storageEx?.httpResultCode ?: 0
        val rawMsg = exception.message.orEmpty()
        val isBucketMissing = httpCode == 404 &&
            (rawMsg.contains("bucket", ignoreCase = true) ||
                code == StorageException.ERROR_BUCKET_NOT_FOUND ||
                code == StorageException.ERROR_PROJECT_NOT_FOUND)
        val friendly = when {
            isBucketMissing ->
                "Firebase Storage bucket '${bucket.orEmpty()}' is not provisioned or could not be found."
            code == StorageException.ERROR_NOT_AUTHORIZED || httpCode == 403 ->
                "Permission denied uploading to '${storagePath.orEmpty()}'. Sign in with the authorized Single-Admin account."
            code == StorageException.ERROR_NOT_AUTHENTICATED || httpCode == 401 ->
                "Authentication required before uploading to Firebase Storage."
            code == StorageException.ERROR_QUOTA_EXCEEDED ->
                "Firebase Storage quota exceeded for bucket '${bucket.orEmpty()}'."
            code == StorageException.ERROR_CANCELED ->
                "Upload was cancelled."
            else ->
                rawMsg.ifBlank { "Firebase Storage operation failed." }
        }
        return StorageExceptionDiagnosis(
            userFriendlyMessage = friendly,
            isBucketMissing = isBucketMissing,
            errorCode = code
        )
    }

    fun validateCurrentAffairsPdfUri(context: Context, uri: Uri): ValidatedPdfMetadata {
        return try {
            var resolvedName = uri.lastPathSegment?.substringAfterLast('/') ?: "current_affairs.pdf"
            var resolvedSize = -1L

            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val file = File(uri.path!!)
                if (!file.exists() || !file.isFile) {
                    return ValidatedPdfMetadata(
                        isValid = false,
                        fileName = resolvedName,
                        sizeBytes = 0L,
                        errorMessage = "Selected PDF file does not exist."
                    )
                }
                resolvedName = file.name
                resolvedSize = file.length()
            } else {
                context.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx != -1) {
                            cursor.getString(nameIdx)?.takeIf { it.isNotBlank() }?.let { resolvedName = it }
                        }
                        if (sizeIdx != -1 && !cursor.isNull(sizeIdx)) {
                            resolvedSize = cursor.getLong(sizeIdx)
                        }
                    }
                }
            }

            val headerBytes = if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                File(uri.path!!).inputStream().use { stream ->
                    val buf = ByteArray(64)
                    val read = stream.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                }
            } else {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val buf = ByteArray(64)
                    val read = stream.read(buf)
                    if (read > 0) buf.copyOf(read) else ByteArray(0)
                } ?: ByteArray(0)
            }

            if (resolvedSize <= 0L) {
                resolvedSize = headerBytes.size.toLong()
            }
            if (headerBytes.size < 5) {
                return ValidatedPdfMetadata(
                    isValid = false,
                    fileName = resolvedName,
                    sizeBytes = resolvedSize.coerceAtLeast(0L),
                    errorMessage = "Selected file is empty or too small to be a valid PDF."
                )
            }
            val headerPrefix = String(headerBytes, 0, minOf(headerBytes.size, 16), StandardCharsets.US_ASCII)
            if (!headerPrefix.startsWith("%PDF-")) {
                return ValidatedPdfMetadata(
                    isValid = false,
                    fileName = resolvedName,
                    sizeBytes = resolvedSize.coerceAtLeast(0L),
                    errorMessage = "Invalid PDF file: missing required '%PDF-' magic header."
                )
            }
            ValidatedPdfMetadata(
                isValid = true,
                fileName = resolvedName,
                sizeBytes = resolvedSize.coerceAtLeast(1L),
                errorMessage = null
            )
        } catch (e: Exception) {
            ValidatedPdfMetadata(
                isValid = false,
                fileName = uri.lastPathSegment.orEmpty(),
                sizeBytes = 0L,
                errorMessage = e.message ?: "Unable to read PDF file."
            )
        }
    }

    /**
     * Bumps the Firestore live content version on /apps/{appId} so connected Student devices
     * receive real-time refresh signals whenever Admin publishes R2 assets, MCQ JSON, or PDFs.
     */
    fun bumpLiveContentVersion(
        appId: String,
        section: String,
        contentKey: String = "",
        contentUrl: String = ""
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val now = System.currentTimeMillis()
                val versionPayload = hashMapOf<String, Any>(
                    "liveContentVersion" to now,
                    "liveContentUpdatedAt" to now,
                    "liveContentSection" to section,
                    "storageProvider" to "cloudflare_r2"
                ).apply {
                    if (contentKey.isNotBlank()) put("latestContentKey", contentKey)
                    if (contentUrl.isNotBlank()) put("latestContentUrl", contentUrl)
                }
                firestore.collection("apps")
                    .document(cleanAppId)
                    .set(versionPayload, SetOptions.merge())
                    .await()
                Log.d(TAG, "Bumped Firestore liveContentVersion=$now ($section) for $cleanAppId")
            } catch (e: Exception) {
                Log.w(TAG, "Unable to bump liveContentVersion for $appId: ${e.message}")
            }
        }
    }

    suspend fun uploadCurrentAffairsImageAndAwait(
        appId: String,
        imageUri: Uri,
        folderSegment: String = "articles",
        fileName: String = "ca_image.jpg",
        onProgress: (Float) -> Unit = {}
    ): Result<UploadedCloudMediaMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
            val safeName = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "ca_image.jpg" }
            val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(8)
            val storagePath = "apps/$cleanAppId/current_affairs/$folderSegment/${System.currentTimeMillis()}_${uniqueSuffix}_$safeName"
            val appContext = SampleData.getAppContext() ?: firestore.app.applicationContext
            val mimeType = appContext.contentResolver.getType(imageUri)?.takeIf { it.startsWith("image/") } ?: "image/jpeg"

            val r2Result = runCatching {
                CloudflareR2Client.uploadAssetUri(
                    context = appContext,
                    objectKey = storagePath,
                    sourceUri = imageUri,
                    contentType = mimeType,
                    appId = cleanAppId,
                    tenantId = tenantId,
                    onProgress = onProgress
                )
            }
            if (r2Result.isSuccess) {
                val uploaded = r2Result.getOrThrow()
                bumpLiveContentVersion(cleanAppId, "current_affairs_image", storagePath, uploaded.url)
                onProgress(100f)
                return@runCatching UploadedCloudMediaMetadata(
                    downloadUrl = uploaded.url,
                    storagePath = storagePath,
                    verifiedSizeBytes = uploaded.sizeBytes.coerceAtLeast(0L)
                )
            }

            // Fallback 1: Firebase Storage
            val fbResult = runCatching {
                val ref = storage.reference.child(storagePath)
                val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                    .setContentType(mimeType)
                    .setCustomMetadata("appId", cleanAppId)
                    .setCustomMetadata("tenantId", tenantId)
                    .build()
                val taskSnap = ref.putFile(imageUri, metadata).await()
                val downloadUrl = ref.downloadUrl.await().toString()
                UploadedCloudMediaMetadata(
                    downloadUrl = downloadUrl,
                    storagePath = storagePath,
                    verifiedSizeBytes = taskSnap.totalByteCount.coerceAtLeast(0L)
                )
            }
            if (fbResult.isSuccess) {
                val uploaded = fbResult.getOrThrow()
                bumpLiveContentVersion(cleanAppId, "current_affairs_image", storagePath, uploaded.downloadUrl)
                onProgress(100f)
                return@runCatching uploaded
            }

            // Fallback 2: ImageStorageManager durable local / resilient upload
            val resilientUrl = ImageStorageManager.persistPickedImage(
                context = appContext,
                sourceUri = imageUri,
                entityType = "ca_$folderSegment",
                awaitCloudSync = true,
                appId = cleanAppId
            )
            onProgress(100f)
            UploadedCloudMediaMetadata(
                downloadUrl = resilientUrl,
                storagePath = storagePath,
                verifiedSizeBytes = 0L
            )
        }
    }

    suspend fun uploadCurrentAffairsModulePdfAndAwait(
        context: Context,
        appId: String,
        month: String,
        year: String,
        pdfUri: Uri,
        folderSegment: String = "monthly",
        onProgress: (Float) -> Unit = {}
    ): Result<UploadedCloudMediaMetadata> = withContext(Dispatchers.IO) {
        val validation = validateCurrentAffairsPdfUri(context, pdfUri)
        if (!validation.isValid) {
            return@withContext Result.failure(
                IllegalArgumentException(validation.errorMessage ?: "Invalid PDF file.")
            )
        }
        runCatching {
            val appContext = context.applicationContext
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
            val safeFile = validation.fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "module.pdf" }
            val safeMonth = month.trim().replace(Regex("[^A-Za-z0-9_-]"), "_")
            val safeYear = year.trim().replace(Regex("[^0-9]"), "").ifBlank { "2026" }
            val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(8)
            val uniqueKey = "${safeYear}_${safeMonth}_${System.currentTimeMillis()}_${uniqueSuffix}_$safeFile"
            val storagePath = "apps/$cleanAppId/current_affairs/$folderSegment/$uniqueKey"

            // Persist durable local copy first so SAF permissions never expire during upload/viewing
            val localCopy = com.example.data.CatalogPersistenceStore.saveLocalPdfFromUri(
                context = appContext,
                docId = "ca_$uniqueKey",
                sourceUri = pdfUri
            )
            val effectiveUri = localCopy?.let { Uri.fromFile(it) } ?: pdfUri
            val effectiveSize = localCopy?.length()?.takeIf { it > 0L } ?: validation.sizeBytes

            val r2Result = runCatching {
                CloudflareR2Client.uploadPrivatePdfUri(
                    context = appContext,
                    objectKey = storagePath,
                    pdfUri = effectiveUri,
                    totalBytes = effectiveSize,
                    appId = cleanAppId,
                    tenantId = tenantId,
                    onProgress = { transferred, total ->
                        if (total > 0L) {
                            onProgress(((transferred.toFloat() / total.toFloat()) * 100f).coerceIn(0f, 100f))
                        }
                    }
                )
            }
            if (r2Result.isSuccess) {
                val uploaded = r2Result.getOrThrow()
                bumpLiveContentVersion(cleanAppId, "current_affairs_pdf", storagePath, uploaded.url)
                onProgress(100f)
                return@runCatching UploadedCloudMediaMetadata(
                    downloadUrl = uploaded.url,
                    storagePath = storagePath,
                    verifiedSizeBytes = uploaded.sizeBytes.takeIf { it > 0L } ?: effectiveSize
                )
            }

            // Fallback 1: Firebase Storage
            val fbResult = runCatching {
                val ref = storage.reference.child(storagePath)
                val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                    .setContentType("application/pdf")
                    .setCustomMetadata("appId", cleanAppId)
                    .setCustomMetadata("tenantId", tenantId)
                    .build()
                val uploadTask = ref.putFile(effectiveUri, metadata)
                uploadTask.addOnProgressListener { snap ->
                    if (snap.totalByteCount > 0L) {
                        onProgress(((snap.bytesTransferred.toFloat() / snap.totalByteCount.toFloat()) * 100f).coerceIn(0f, 100f))
                    }
                }
                val snap = uploadTask.await()
                val downloadUrl = ref.downloadUrl.await().toString()
                UploadedCloudMediaMetadata(
                    downloadUrl = downloadUrl,
                    storagePath = storagePath,
                    verifiedSizeBytes = snap.totalByteCount.takeIf { it > 0L } ?: effectiveSize
                )
            }
            if (fbResult.isSuccess) {
                val uploaded = fbResult.getOrThrow()
                bumpLiveContentVersion(cleanAppId, "current_affairs_pdf", storagePath, uploaded.downloadUrl)
                onProgress(100f)
                return@runCatching uploaded
            }

            throw (r2Result.exceptionOrNull() ?: fbResult.exceptionOrNull() ?: Exception("PDF cloud upload failed."))
        }
    }

    suspend fun uploadCurrentAffairsPdfStreamingAndAwait(
        context: Context,
        appId: String,
        month: String,
        year: Int,
        pdfUri: Uri,
        isMultiApp: Boolean = false,
        onProgress: (Float) -> Unit = {}
    ): Result<UploadedCloudMediaMetadata> {
        return uploadCurrentAffairsModulePdfAndAwait(
            context = context,
            appId = appId,
            month = month,
            year = year.toString(),
            pdfUri = pdfUri,
            folderSegment = if (isMultiApp) "universal_monthly" else "monthly",
            onProgress = onProgress
        )
    }

    fun uploadPdfCardArtworkToStorage(
        context: Context,
        appId: String,
        tenantId: String,
        imageUri: Uri,
        fileName: String,
        onProgress: (Float) -> Unit = {},
        onSuccess: (downloadUrl: String, storagePath: String, verifiedBytes: Long) -> Unit = { _, _, _ -> },
        onFailure: (StorageExceptionDiagnosis) -> Unit = {}
    ) {
        masterSyncScope.launch {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val safeFile = fileName.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "pdf_card_artwork.jpg" }
            val uniqueSuffix = UUID.randomUUID().toString().replace("-", "").take(8)
            val storagePath = "apps/$cleanAppId/pdf_card_artwork/${System.currentTimeMillis()}_${uniqueSuffix}_$safeFile"
            try {
                if (!PdfCardDesignAuthGuard.isAuthorizedAdmin(context)) {
                    throw SecurityException("Only the authorized Single-Admin account can upload PDF card artwork.")
                }
                val persistedUrl = ImageStorageManager.persistPickedImage(
                    context = context.applicationContext,
                    sourceUri = imageUri,
                    entityType = "pdf_card_artwork",
                    awaitCloudSync = true,
                    appId = cleanAppId
                )
                bumpLiveContentVersion(cleanAppId, "pdf_card_artwork", storagePath, persistedUrl)
                val verifiedBytes = runCatching {
                    context.contentResolver.openAssetFileDescriptor(imageUri, "r")?.use { it.length } ?: 1024L
                }.getOrDefault(1024L).coerceAtLeast(1024L)
                withContext(Dispatchers.Main) {
                    onProgress(100f)
                    onSuccess(persistedUrl, storagePath, verifiedBytes)
                }
            } catch (e: Exception) {
                val diag = StorageExceptionDiagnosis(
                    userFriendlyMessage = e.localizedMessage ?: "Artwork upload failed.",
                    isBucketMissing = false
                )
                withContext(Dispatchers.Main) {
                    onFailure(diag)
                }
            }
        }
    }

    fun uploadProfilePictureToStorage(
        context: Context,
        fileUri: Uri,
        onProgress: (Float) -> Unit = {},
        onSuccess: (String) -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val appId = TenantAuthManager.normalizeInternalAppId(SampleData.currentActiveAppId.value)
                val binding = TenantAuthManager.resolveBindingForAppId(appId)
                val tenantId = binding.firebaseAuthTenantId
                val projectId = binding.firebaseProjectId
                val uid = auth.currentUser?.uid
                    ?: throw SecurityException("Please sign in to upload your profile picture.")
                val validated = AppProfilePictureManager.validatePickedImage(context, fileUri).getOrThrow()
                val profileFileName = "profile_${System.currentTimeMillis()}.${validated.extension}"
                val r2StoragePath = "apps/$appId/users/$uid/$profileFileName"
                val firebaseStoragePath = "tenants/$tenantId/apps/$appId/users/$uid/$profileFileName"
                val finalUrl = runCatching {
                    CloudflareR2Client.uploadAssetBytes(
                        objectKey = r2StoragePath,
                        bytes = validated.bytes,
                        contentType = validated.contentType,
                        appId = appId,
                        tenantId = tenantId,
                        onProgress = onProgress
                    ).url
                }.getOrElse {
                    val ref = storage.reference.child(firebaseStoragePath)
                    val metadata = com.google.firebase.storage.StorageMetadata.Builder()
                        .setContentType(validated.contentType)
                        .setCustomMetadata("appId", appId)
                        .setCustomMetadata("firebaseAuthTenantId", tenantId)
                        .setCustomMetadata("firebaseUid", uid)
                        .setCustomMetadata("firebaseProjectId", projectId)
                        .build()
                    ref.putBytes(validated.bytes, metadata).await()
                    ref.downloadUrl.await().toString()
                }
                withContext(Dispatchers.Main) {
                    onSuccess(finalUrl)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun posterToMap(poster: PromotionalPosterModel): Map<String, Any> {
        val targetAppId = poster.appId.ifBlank { SampleData.currentActiveAppId.value }
        return mapOf(
            "id" to poster.id,
            "appId" to targetAppId,
            "mappedAppIds" to poster.mappedAppIds,
            "posterType" to poster.posterType,
            "title" to poster.title,
            "imageUrl" to poster.imageUrl,
            "promotionalText" to poster.promotionalText,
            "ctaText" to poster.ctaText,
            "offerDetails" to poster.offerDetails,
            "destinationPage" to poster.destinationPage,
            "targetPages" to poster.targetPages,
            "targetPlans" to poster.targetPlans,
            "targetUserTypes" to poster.targetUserTypes,
            "startDate" to poster.startDate,
            "startTime" to poster.startTime,
            "endDate" to poster.endDate,
            "endTime" to poster.endTime,
            "priorityOrder" to poster.priorityOrder,
            "isActive" to poster.isActive,
            "isSharedMultiApp" to poster.isSharedMultiApp,
            "showFooter" to poster.showFooter,
            "footerBackgroundEnabled" to poster.footerBackgroundEnabled,
            "footerBackgroundColorHex" to poster.footerBackgroundColorHex,
            "footerBackgroundOpacity" to poster.footerBackgroundOpacity,
            "footerGradientEnabled" to poster.footerGradientEnabled,
            "footerGradientEndColorHex" to poster.footerGradientEndColorHex,
            "footerTextColorHex" to poster.footerTextColorHex,
            "footerAccentColorHex" to poster.footerAccentColorHex,
            "footerButtonTextColorHex" to poster.footerButtonTextColorHex,
            "footerBorderColorHex" to poster.footerBorderColorHex,
            "footerBorderThicknessDp" to poster.footerBorderThicknessDp,
            "footerCornerRadiusDp" to poster.footerCornerRadiusDp,
            "footerPaddingDp" to poster.footerPaddingDp,
            "showFooterLabel" to poster.showFooterLabel,
            "showFooterTitle" to poster.showFooterTitle,
            "showFooterDescription" to poster.showFooterDescription,
            "showFooterButton" to poster.showFooterButton,
            "posterImageBackgroundColorHex" to poster.posterImageBackgroundColorHex,
            "posterImageAspectRatio" to poster.posterImageAspectRatio,
            "posterImageAlignment" to poster.posterImageAlignment,
            "showBottomHeadlines" to poster.showBottomHeadlines,
            "headlineStripBackgroundColorHex" to poster.headlineStripBackgroundColorHex,
            "headlineStripBackgroundOpacity" to poster.headlineStripBackgroundOpacity,
            "headlineSeparatorText" to poster.headlineSeparatorText,
            "updatedAt" to System.currentTimeMillis()
        )
    }

    fun syncPosterToFirestore(poster: PromotionalPosterModel) {
        masterSyncScope.launch {
            try {
                syncPosterToFirestoreAndAwait(poster)
            } catch (e: Exception) {
                Log.w(TAG, "syncPosterToFirestore notice: ${e.message}")
            }
        }
    }

    suspend fun syncPosterToFirestoreAndAwait(poster: PromotionalPosterModel) = withContext(Dispatchers.IO) {
        val appId = TenantAuthManager.normalizeInternalAppId(poster.appId.ifBlank { SampleData.currentActiveAppId.value })
        val payload = posterToMap(poster.copy(appId = appId))
        firestore.collection("apps").document(appId)
            .collection("posters").document(poster.id)
            .set(payload, SetOptions.merge())
            .await()
    }

    fun deletePosterFromFirestore(id: String, appId: String = SampleData.currentActiveAppId.value) {
        masterSyncScope.launch {
            try {
                deletePosterFromFirestoreAndAwait(id, appId)
            } catch (e: Exception) {
                Log.w(TAG, "deletePosterFromFirestore notice: ${e.message}")
            }
        }
    }

    suspend fun deletePosterFromFirestoreAndAwait(
        id: String,
        appId: String = SampleData.currentActiveAppId.value
    ) = withContext(Dispatchers.IO) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        firestore.collection("apps").document(cleanAppId)
            .collection("posters").document(id)
            .delete()
            .await()
    }

    fun syncWallpaperToFirestore(wallpaper: AppWallpaperModel) {
        masterSyncScope.launch {
            try {
                syncWallpaperToFirestoreAndAwait(wallpaper)
            } catch (e: Exception) {
                Log.w(TAG, "syncWallpaperToFirestore notice: ${e.message}")
            }
        }
    }

    suspend fun syncWallpaperToFirestoreAndAwait(wallpaper: AppWallpaperModel) = withContext(Dispatchers.IO) {
        val appId = TenantAuthManager.normalizeInternalAppId(SampleData.currentActiveAppId.value)
        firestore.collection("apps").document(appId)
            .collection("wallpapers").document(wallpaper.id)
            .set(wallpaper, SetOptions.merge())
            .await()
    }

    fun deleteWallpaperFromFirestore(id: String) {
        masterSyncScope.launch {
            try {
                deleteWallpaperFromFirestoreAndAwait(id)
            } catch (e: Exception) {
                Log.w(TAG, "deleteWallpaperFromFirestore notice: ${e.message}")
            }
        }
    }

    suspend fun deleteWallpaperFromFirestoreAndAwait(
        id: String,
        appId: String = SampleData.currentActiveAppId.value
    ) = withContext(Dispatchers.IO) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        firestore.collection("apps").document(cleanAppId)
            .collection("wallpapers").document(id)
            .delete()
            .await()
    }

    suspend fun syncCardImageToFirestoreAndAwait(
        config: CardImageConfigModel,
        appId: String = SampleData.currentActiveAppId.value
    ) = withContext(Dispatchers.IO) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val payload = mapOf(
            "id" to config.id,
            "appId" to cleanAppId,
            "cardType" to config.cardType,
            "cardTitle" to config.cardTitle,
            "imageUrl" to config.imageUrl,
            "isEnabled" to config.isEnabled,
            "order" to config.order,
            "mappedAppIds" to config.mappedAppIds,
            "updatedAt" to System.currentTimeMillis()
        )
        firestore.collection("apps").document(cleanAppId)
            .collection("card_images").document(config.id)
            .set(payload, SetOptions.merge())
            .await()
    }

    suspend fun deleteCardImageFromFirestoreAndAwait(
        id: String,
        appId: String = SampleData.currentActiveAppId.value
    ) = withContext(Dispatchers.IO) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        firestore.collection("apps").document(cleanAppId)
            .collection("card_images").document(id)
            .delete()
            .await()
    }

    fun syncSubjectToFirestore(subject: Subject) {
        masterSyncScope.launch {
            try {
                syncSubjectToFirestoreAndAwait(subject)
            } catch (e: Exception) {
                Log.w(TAG, "syncSubjectToFirestore notice: ${e.message}")
            }
        }
    }

    suspend fun syncSubjectToFirestoreAndAwait(subject: Subject) = withContext(Dispatchers.IO) {
        val appId = TenantAuthManager.normalizeInternalAppId(subject.appId.ifBlank { SampleData.currentActiveAppId.value })
        val scoped = subject.copy(appId = appId)
        firestore.collection("apps").document(appId)
            .collection("syllabus").document(scoped.id)
            .set(scoped, SetOptions.merge())
            .await()
    }

    fun deleteSubjectFromFirestore(appId: String, subjectId: String) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("apps").document(cleanAppId)
                    .collection("syllabus").document(subjectId)
                    .delete()
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteSubjectFromFirestore notice: ${e.message}")
            }
        }
    }

    fun syncQuestionModelToFirestore(question: Question) {
        masterSyncScope.launch {
            try {
                val appId = TenantAuthManager.normalizeInternalAppId(question.appId.ifBlank { SampleData.currentActiveAppId.value })
                val scoped = question.copy(appId = appId)
                firestore.collection("apps").document(appId)
                    .collection("questions").document(scoped.id)
                    .set(scoped, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "syncQuestionModelToFirestore notice: ${e.message}")
            }
        }
    }

    fun deleteQuestionFromFirestore(appId: String, questionId: String) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("apps").document(cleanAppId)
                    .collection("questions").document(questionId)
                    .delete()
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteQuestionFromFirestore notice: ${e.message}")
            }
        }
    }

    fun syncQuestionsBatchToFirestore(appId: String, questions: List<Question>) {
        masterSyncScope.launch {
            syncQuestionsBatchToFirestoreAndAwait(appId, questions)
        }
    }

    suspend fun syncQuestionsBatchToFirestoreAndAwait(
        appId: String,
        questions: List<Question>
    ): Result<Int> = withContext(Dispatchers.IO) {
        if (questions.isEmpty()) return@withContext Result.success(0)
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val col = firestore.collection("apps").document(cleanAppId).collection("questions")
            var written = 0
            questions.chunked(400).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { q ->
                    val scoped = q.copy(appId = cleanAppId)
                    batch.set(col.document(scoped.id), scoped, SetOptions.merge())
                }
                batch.commit().await()
                written += chunk.size
            }
            written
        }
    }

    fun syncCategoryContentCountsToFirestore(
        appId: String,
        counts: CategoryContentCounts,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            val res = syncCategoryContentCountsToFirestoreAndAwait(appId, counts)
            withContext(Dispatchers.Main) {
                res.fold(
                    onSuccess = { onSuccess() },
                    onFailure = { onFailure(it as? Exception ?: Exception(it.message, it)) }
                )
            }
        }
    }

    suspend fun syncCategoryContentCountsToFirestoreAndAwait(
        appId: String,
        counts: CategoryContentCounts
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val payload = counts.copy(lastUpdated = System.currentTimeMillis())
            firestore.collection("content_counts").document(cleanAppId)
                .set(payload, SetOptions.merge())
                .await()
            Unit
        }
    }

    fun observeCategoryContentCounts(appId: String): Flow<CategoryContentCounts> = callbackFlow {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val reg = try {
            firestore.collection("content_counts").document(cleanAppId)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.w(TAG, "observeCategoryContentCounts notice: ${err.message}")
                        return@addSnapshotListener
                    }
                    val parsed = snap?.toObject(CategoryContentCounts::class.java)
                    if (parsed != null) {
                        trySend(parsed)
                    }
                }
        } catch (e: Exception) {
            Log.w(TAG, "observeCategoryContentCounts setup error: ${e.message}")
            null
        }
        awaitClose { reg?.remove() }
    }

    fun ensureCategoryCountsInitialized(appId: String, defaultCounts: CategoryContentCounts) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val ref = firestore.collection("content_counts").document(cleanAppId)
                val snap = ref.get().await()
                if (!snap.exists()) {
                    ref.set(defaultCounts).await()
                }
            } catch (_: Exception) {
            }
        }
    }

    fun fetchCategoryContentCounts(
        appId: String,
        onResult: (CategoryContentCounts) -> Unit
    ) {
        masterSyncScope.launch {
            val result = try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("content_counts").document(cleanAppId)
                    .get()
                    .await()
                    .toObject(CategoryContentCounts::class.java)
            } catch (_: Exception) {
                null
            }
            if (result != null) {
                withContext(Dispatchers.Main) {
                    onResult(result)
                }
            }
        }
    }

    fun observeSyllabusForApp(appId: String): Flow<List<Subject>> = callbackFlow {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val reg = try {
            firestore.collection("apps").document(cleanAppId)
                .collection("syllabus")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.w(TAG, "observeSyllabusForApp notice: ${err.message}")
                        return@addSnapshotListener
                    }
                    if (snap != null && !snap.isEmpty) {
                        val subjects = snap.documents.mapNotNull { doc ->
                            try {
                                doc.toObject(Subject::class.java)?.copy(appId = cleanAppId)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        if (subjects.isNotEmpty()) {
                            trySend(subjects)
                        }
                    }
                }
        } catch (e: Exception) {
            Log.w(TAG, "observeSyllabusForApp setup error: ${e.message}")
            null
        }
        awaitClose { reg?.remove() }
    }

    fun observeQuestionsForApp(appId: String): Flow<List<Question>> = callbackFlow {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val reg = try {
            firestore.collection("apps").document(cleanAppId)
                .collection("questions")
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        Log.w(TAG, "observeQuestionsForApp notice: ${err.message}")
                        return@addSnapshotListener
                    }
                    if (snap != null && !snap.isEmpty) {
                        val list = snap.documents.mapNotNull { doc ->
                            try {
                                doc.toObject(Question::class.java)?.copy(appId = cleanAppId)
                            } catch (_: Exception) {
                                null
                            }
                        }
                        trySend(list)
                    }
                }
        } catch (e: Exception) {
            Log.w(TAG, "observeQuestionsForApp setup error: ${e.message}")
            null
        }
        awaitClose { reg?.remove() }
    }

    fun mergeQuestionsIntoSampleDataFast(remoteQuestions: List<Question>): Pair<Int, Int> {
        if (remoteQuestions.isEmpty()) return 0 to 0
        val existingIndexByKey = HashMap<String, Int>(SampleData.questionsState.size)
        SampleData.questionsState.forEachIndexed { idx, q ->
            existingIndexByKey["${q.appId}|${q.id}"] = idx
        }
        var added = 0
        var updated = 0
        val toAdd = mutableListOf<Question>()
        val changedForRoom = mutableListOf<Question>()
        for (q in remoteQuestions) {
            val key = "${q.appId}|${q.id}"
            val existingIdx = existingIndexByKey[key]
            if (existingIdx != null) {
                val existing = SampleData.questionsState[existingIdx]
                val merged = q.copy(
                    imageUrl = SampleData.preservePermanentCloudUrlNullable(q.imageUrl, existing.imageUrl)
                )
                if (existing != merged) {
                    SampleData.questionsState[existingIdx] = merged
                    changedForRoom.add(merged)
                    updated++
                }
            } else {
                added++
                toAdd.add(q)
                changedForRoom.add(q)
            }
        }
        if (toAdd.isNotEmpty()) {
            SampleData.questionsState.addAll(toAdd)
        }
        if (toAdd.isNotEmpty() || updated > 0) {
            SampleData.invalidateQuestionIndex()
            val ctx = SampleData.getAppContext()
            if (ctx != null && changedForRoom.isNotEmpty()) {
                masterSyncScope.launch {
                    try {
                        val dao = com.example.db.AppDatabase.getDatabase(ctx).questionDao()
                        val entities = changedForRoom.map { q -> q.toEntity(q.appId) }
                        dao.insertQuestions(entities)
                    } catch (e: Exception) {
                        Log.w(TAG, "Room question cache persist notice: ${e.message}")
                    }
                }
            }
        }
        return added to updated
    }

    fun reconcileSubjectsFromRemoteQuestions(appId: String, remoteQuestions: List<Question>) {
        if (remoteQuestions.isEmpty()) return
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val appQuestions = remoteQuestions.filter { it.appId == cleanAppId && it.isActive }
        if (appQuestions.isEmpty()) return
        SampleData.invalidateQuestionIndex()
    }

    fun publishLocalAdminContentToGlobalFirestore(appId: String) {
        if (!isCurrentSessionSingleAdmin()) return
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val subjects = SampleData.getSubjectsForApp(cleanAppId)
                subjects.forEach { subj ->
                    syncSubjectToFirestoreAndAwait(subj)
                }
            } catch (e: Exception) {
                Log.w(TAG, "publishLocalAdminContentToGlobalFirestore notice: ${e.message}")
            }
        }
    }

    fun fetchQuestionsAndSyncMetrics(
        appId: String,
        context: Context? = null,
        onComplete: (success: Boolean, count: Int, message: String) -> Unit = { _, _, _ -> }
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val snap = firestore.collection("apps").document(cleanAppId)
                    .collection("questions")
                    .get()
                    .await()
                val remoteQuestions = snap.documents.mapNotNull { doc ->
                    try {
                        doc.toObject(Question::class.java)?.copy(appId = cleanAppId)
                    } catch (_: Exception) {
                        null
                    }
                }
                withContext(Dispatchers.Main) {
                    if (remoteQuestions.isNotEmpty()) {
                        mergeQuestionsIntoSampleDataFast(remoteQuestions)
                        reconcileSubjectsFromRemoteQuestions(cleanAppId, remoteQuestions)
                    }
                    val total = SampleData.questionsState.count { it.appId == cleanAppId && it.isActive }
                    onComplete(true, total, "Synchronized $total active MCQs.")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    val localCount = SampleData.questionsState.count { it.appId == appId && it.isActive }
                    onComplete(false, localCount, e.message ?: "Offline cache active ($localCount MCQs).")
                }
            }
        }
    }

    fun fetchTenantAuthConfigsFromFirestore(appId: String) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val doc = firestore.collection("tenant_auth_configs").document(cleanAppId).get().await()
                if (doc.exists()) {
                    val binding = doc.toObject(TenantAuthBinding::class.java)
                    if (binding != null && binding.internalAppTenantId.isNotBlank()) {
                        TenantAuthManager.updateAdminOverride(binding, isRemoteSync = true)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun syncTenantAuthConfigToFirestore(
        binding: TenantAuthBinding,
        adminEmail: String = ADMIN_EMAIL,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(binding.internalAppTenantId)
                val payload = mapOf(
                    "internalAppTenantId" to cleanAppId,
                    "appName" to binding.appName,
                    "packageName" to binding.packageName,
                    "firebaseProjectId" to binding.firebaseProjectId,
                    "firebaseAuthTenantId" to binding.firebaseAuthTenantId,
                    "firebaseAuthTenantDisplayName" to binding.firebaseAuthTenantDisplayName,
                    "isIdentityPlatformEnabled" to binding.isIdentityPlatformEnabled,
                    "isTenantAuthEnabled" to binding.isTenantAuthEnabled,
                    "identityPlatformProvisioned" to binding.identityPlatformProvisioned,
                    "updatedByAdminEmail" to adminEmail,
                    "updatedAt" to System.currentTimeMillis()
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("configs").document("tenant_auth_binding")
                    .set(payload, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    private fun registerAdminListener(key: String, registration: ListenerRegistration) {
        activeListeners.remove(key)?.let { prev ->
            try { prev.remove() } catch (_: Throwable) {}
        }
        activeListeners[key] = registration
    }

    fun startMasterAdminConfigSync(
        appId: String,
        coroutineScope: CoroutineScope = masterSyncScope
    ) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val appContext = SampleData.getAppContext()

        // 0. Real-time per-app Admin Default Profile Picture listener
        try {
            AppProfilePictureManager.startObservingAppDefault(cleanAppId, appContext)
        } catch (t: Throwable) {
            Log.w(TAG, "Default profile picture listener notice: ${t.message}")
        }

        // 1. Real-time Admin Card Design & Borders listener (per-app + global fallback)
        try {
            val appCardBorderReg = firestore.collection("card_border_configs")
                .document(cleanAppId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    if (snapshot != null && snapshot.exists()) {
                        val cfg = snapshot.toObject(CardBorderConfig::class.java)
                        if (cfg != null) {
                            SampleData.updateCardBorderConfig(cfg, listOf(cleanAppId))
                        }
                    } else {
                        // Fall back to global doc when no app-specific doc exists
                        firestore.collection("card_border_configs")
                            .document("global")
                            .get()
                            .addOnSuccessListener { globalSnap ->
                                if (globalSnap.exists()) {
                                    globalSnap.toObject(CardBorderConfig::class.java)?.let { globalCfg ->
                                        SampleData.updateCardBorderConfig(globalCfg, listOf(cleanAppId))
                                    }
                                }
                            }
                    }
                }
            registerAdminListener("admin_card_border_$cleanAppId", appCardBorderReg)

            val globalCardBorderReg = firestore.collection("card_border_configs")
                .document("global")
                .addSnapshotListener { globalSnap, error ->
                    if (error != null || globalSnap == null || !globalSnap.exists()) return@addSnapshotListener
                    val globalCfg = globalSnap.toObject(CardBorderConfig::class.java) ?: return@addSnapshotListener
                    // Only apply global update if no dedicated per-app doc overrides it
                    firestore.collection("card_border_configs")
                        .document(cleanAppId)
                        .get()
                        .addOnSuccessListener { appSnap ->
                            if (!appSnap.exists()) {
                                SampleData.updateCardBorderConfig(globalCfg, listOf(cleanAppId))
                            }
                        }
                }
            registerAdminListener("admin_card_border_global", globalCardBorderReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Card border realtime listener notice: ${t.message}")
        }

        // 2. Real-time Admin Dynamic Theme & Colors listener (per-app + global fallback)
        try {
            val appThemeReg = firestore.collection("dynamic_theme_configs")
                .document(cleanAppId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    if (snapshot != null && snapshot.exists()) {
                        val cfg = snapshot.toObject(DynamicThemeConfigModel::class.java)
                        if (cfg != null) {
                            SampleData.updateDynamicThemeConfig(
                                config = cfg,
                                scope = com.example.model.TargetScopeType.SINGLE_APP,
                                selectedAppIds = listOf(cleanAppId)
                            )
                        }
                    } else {
                        firestore.collection("dynamic_theme_configs")
                            .document("global")
                            .get()
                            .addOnSuccessListener { globalSnap ->
                                if (globalSnap.exists()) {
                                    globalSnap.toObject(DynamicThemeConfigModel::class.java)?.let { globalCfg ->
                                        SampleData.updateDynamicThemeConfig(
                                            config = globalCfg,
                                            scope = com.example.model.TargetScopeType.SINGLE_APP,
                                            selectedAppIds = listOf(cleanAppId)
                                        )
                                    }
                                }
                            }
                    }
                }
            registerAdminListener("admin_dynamic_theme_$cleanAppId", appThemeReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Dynamic theme realtime listener notice: ${t.message}")
        }

        // 3. Real-time Admin Animation Engine listener (per-app + global fallback)
        try {
            val appAnimReg = firestore.collection("animation_engine_configs")
                .document(cleanAppId)
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    if (snapshot != null && snapshot.exists()) {
                        snapshot.toObject(AnimationEngineConfig::class.java)?.let { cfg ->
                            AnimationConfigManager.applyRemoteSyncedConfig(
                                appId = cleanAppId,
                                remoteConfig = cfg,
                                isFromGlobalDoc = false,
                                context = appContext
                            )
                        }
                    } else {
                        firestore.collection("animation_engine_configs")
                            .document("global")
                            .get()
                            .addOnSuccessListener { globalSnap ->
                                if (globalSnap.exists()) {
                                    globalSnap.toObject(AnimationEngineConfig::class.java)?.let { globalCfg ->
                                        AnimationConfigManager.applyRemoteSyncedConfig(
                                            appId = cleanAppId,
                                            remoteConfig = globalCfg,
                                            isFromGlobalDoc = true,
                                            context = appContext
                                        )
                                    }
                                }
                            }
                    }
                }
            registerAdminListener("admin_anim_engine_$cleanAppId", appAnimReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Animation engine realtime listener notice: ${t.message}")
        }

        // 4. Real-time Admin Practice Appearance defaults listener (per section)
        try {
            com.example.model.PracticeSectionType.entries.forEach { section ->
                val practiceReg = firestore.collection("apps").document(cleanAppId)
                    .collection("configs").document("appearance_${section.id}")
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) return@addSnapshotListener
                        if (snapshot != null && snapshot.exists()) {
                            val data = snapshot.data ?: return@addSnapshotListener
                            val parsed = PracticeAppearanceManager.parseSettingsFromFirestoreMap(section, data)
                            PracticeAppearanceManager.applyRemoteAdminDefault(appContext, section, parsed)
                        }
                    }
                registerAdminListener("admin_practice_${cleanAppId}_${section.id}", practiceReg)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Practice appearance realtime listener notice: ${t.message}")
        }

        // 5. PDF Card Appearance sync
        coroutineScope.launch(Dispatchers.IO) {
            try {
                val pdfAppearanceDoc = firestore.collection("apps").document(cleanAppId)
                    .collection("configs").document("pdf_card_appearance")
                    .get()
                    .await()
                if (pdfAppearanceDoc.exists()) {
                    val cfg = pdfAppearanceDoc.toObject(PdfCardAppearanceConfig::class.java)
                    if (cfg != null && cfg.appId == cleanAppId) {
                        withContext(Dispatchers.Main) {
                            SampleData.appPdfCardAppearanceConfigsState[cleanAppId] = cfg
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        // 6. Real-time per-app Home Header (TopBarConfig) listener
        try {
            val topBarSettingsReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("admin_settings")
                .document("top_bar_config")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    if (snapshot != null && snapshot.exists()) {
                        val json = snapshot.getString("settingsJson")
                        if (!json.isNullOrBlank()) {
                            try {
                                val cfg = com.google.gson.Gson().fromJson(json, TopBarConfig::class.java)
                                if (cfg != null) {
                                    SampleData.updateTopBarConfig(
                                        config = cfg,
                                        scope = com.example.model.TargetScopeType.SINGLE_APP,
                                        selectedAppIds = listOf(cleanAppId)
                                    )
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed parsing TopBarConfig JSON: ${e.message}")
                            }
                        }
                    } else {
                        // Fallback to legacy top_bar_configs/{cleanAppId}
                        firestore.collection("top_bar_configs")
                            .document(cleanAppId)
                            .get()
                            .addOnSuccessListener { legacySnap ->
                                if (legacySnap.exists()) {
                                    legacySnap.toObject(TopBarConfig::class.java)?.let { legacyCfg ->
                                        SampleData.updateTopBarConfig(
                                            config = legacyCfg,
                                            scope = com.example.model.TargetScopeType.SINGLE_APP,
                                            selectedAppIds = listOf(cleanAppId)
                                        )
                                    }
                                }
                            }
                    }
                }
            registerAdminListener("admin_top_bar_$cleanAppId", topBarSettingsReg)
        } catch (t: Throwable) {
            Log.w(TAG, "TopBar realtime listener notice: ${t.message}")
        }

        // 7. Real-time per-app Login Screen (LoginHeaderConfigModel) listener
        try {
            val loginSettingsReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("admin_settings")
                .document("login_screen_config")
                .addSnapshotListener { snapshot, error ->
                    if (error != null) return@addSnapshotListener
                    if (snapshot != null && snapshot.exists()) {
                        val json = snapshot.getString("settingsJson")
                        if (!json.isNullOrBlank()) {
                            try {
                                val cfg = com.google.gson.Gson().fromJson(json, LoginHeaderConfigModel::class.java)
                                if (cfg != null) {
                                    SampleData.updateLoginHeaderConfig(
                                        config = cfg,
                                        scope = com.example.model.TargetScopeType.SINGLE_APP,
                                        selectedAppIds = listOf(cleanAppId)
                                    )
                                }
                            } catch (e: Exception) {
                                Log.w(TAG, "Failed parsing LoginHeaderConfigModel JSON: ${e.message}")
                            }
                        }
                    }
                }
            registerAdminListener("admin_login_screen_$cleanAppId", loginSettingsReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Login screen realtime listener notice: ${t.message}")
        }

        // 8. Real-time PDF Documents listener (apps/{cleanAppId}/pdf_documents)
        try {
            val pdfReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("pdf_documents")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val docs = snapshot.documents.mapNotNull { doc ->
                        try {
                            doc.toObject(PdfDocumentModel::class.java)?.copy(id = doc.id, appId = cleanAppId)
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (docs.isNotEmpty()) {
                        SampleData.syncPdfDocumentsFromRemote(docs)
                    }
                    if (!snapshot.metadata.isFromCache) {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.REMOVED }
                            .forEach { change ->
                                SampleData.removePdfDocumentFromLocalState(change.document.id)
                            }
                    }
                }
            registerAdminListener("admin_pdfs_$cleanAppId", pdfReg)
        } catch (t: Throwable) {
            Log.w(TAG, "PDF documents realtime listener notice: ${t.message}")
        }

        // 9. Real-time Promotional Posters listener (apps/{cleanAppId}/posters)
        try {
            val postersReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("posters")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    snapshot.documents.forEach { doc ->
                        try {
                            doc.toObject(PromotionalPosterModel::class.java)?.copy(id = doc.id)?.let { poster ->
                                SampleData.upsertPosterLocalOnly(poster)
                            }
                        } catch (_: Exception) {}
                    }
                    if (!snapshot.metadata.isFromCache) {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.REMOVED }
                            .forEach { change ->
                                SampleData.removePosterLocalOnly(change.document.id)
                            }
                    }
                }
            registerAdminListener("admin_posters_$cleanAppId", postersReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Posters realtime listener notice: ${t.message}")
        }

        // 10. Real-time Card Images listener (apps/{cleanAppId}/card_images)
        try {
            val cardImagesReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("card_images")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    snapshot.documents.forEach { doc ->
                        try {
                            doc.toObject(CardImageConfigModel::class.java)?.copy(id = doc.id)?.let { cfg ->
                                SampleData.upsertCardImageLocalOnly(cfg)
                            }
                        } catch (_: Exception) {}
                    }
                    if (!snapshot.metadata.isFromCache) {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.REMOVED }
                            .forEach { change ->
                                SampleData.deleteCardImage(change.document.id)
                            }
                    }
                }
            registerAdminListener("admin_card_images_$cleanAppId", cardImagesReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Card images realtime listener notice: ${t.message}")
        }

        // 11. Real-time Wallpapers listener (apps/{cleanAppId}/wallpapers)
        try {
            val wallpapersReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("wallpapers")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    snapshot.documents.forEach { doc ->
                        try {
                            doc.toObject(AppWallpaperModel::class.java)?.copy(id = doc.id)?.let { wp ->
                                SampleData.upsertAppWallpaperLocalOnly(wp)
                            }
                        } catch (_: Exception) {}
                    }
                    if (!snapshot.metadata.isFromCache) {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.REMOVED }
                            .forEach { change ->
                                SampleData.removeAppWallpaperLocalOnly(change.document.id)
                            }
                    }
                }
            registerAdminListener("admin_wallpapers_$cleanAppId", wallpapersReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Wallpapers realtime listener notice: ${t.message}")
        }

        // 12. Real-time External Articles & Current Affairs Articles listener (apps/{cleanAppId}/current_affairs_articles)
        try {
            val articlesReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("current_affairs_articles")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    snapshot.documents.forEach { doc ->
                        try {
                            doc.toObject(CurrentAffair::class.java)?.copy(id = doc.id, appId = cleanAppId)?.let { article ->
                                SampleData.upsertCurrentAffairLocalOnly(article)
                            }
                        } catch (_: Exception) {}
                    }
                    if (!snapshot.metadata.isFromCache) {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.REMOVED }
                            .forEach { change ->
                                SampleData.deleteCurrentAffairLocalOnly(change.document.id)
                            }
                    }
                }
            registerAdminListener("admin_ca_articles_$cleanAppId", articlesReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Current affairs articles realtime listener notice: ${t.message}")
        }

        // 12b. Real-time Global Translation Visibility Config listener (global_admin_configs/translation_visibility)
        try {
            val visReg = firestore.collection("global_admin_configs")
                .document("translation_visibility")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null || !snapshot.exists()) return@addSnapshotListener
                    val json = snapshot.getString("configJson")
                    if (!json.isNullOrBlank()) {
                        try {
                            val parsed = gson.fromJson(json, TranslationVisibilityConfig::class.java)
                            if (parsed != null) {
                                MultilingualExamManager.applyRemoteTranslationVisibilityConfig(
                                    config = parsed,
                                    context = appContext
                                )
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "Failed parsing translation visibility config: ${e.message}")
                        }
                    }
                }
            registerAdminListener("global_translation_visibility", visReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Translation visibility realtime listener notice: ${t.message}")
        }

        // 13. Real-time Monthly Current Affairs listener (apps/{cleanAppId}/monthly_current_affairs)
        try {
            val monthlyCaReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("monthly_current_affairs")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    snapshot.documents.forEach { doc ->
                        try {
                            doc.toObject(MonthlyCurrentAffairsModel::class.java)?.copy(id = doc.id, appId = cleanAppId)?.let { edition ->
                                SampleData.upsertMonthlyCurrentAffairsLocalOnly(edition)
                            }
                        } catch (_: Exception) {}
                    }
                    if (!snapshot.metadata.isFromCache) {
                        snapshot.documentChanges
                            .filter { it.type == DocumentChange.Type.REMOVED }
                            .forEach { change ->
                                SampleData.deleteMonthlyCurrentAffairsLocalOnly(change.document.id)
                            }
                    }
                }
            registerAdminListener("admin_monthly_ca_$cleanAppId", monthlyCaReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Monthly current affairs realtime listener notice: ${t.message}")
        }

        // 14. Real-time MCQs listener (apps/{cleanAppId}/questions) — non-destructive merge + Room cache persistence
        try {
            val questionsReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("questions")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val remoteQuestions = snapshot.documents.mapNotNull { doc ->
                        try {
                            doc.toObject(Question::class.java)?.copy(id = doc.id, appId = cleanAppId)
                        } catch (_: Exception) {
                            null
                        }
                    }
                    if (remoteQuestions.isNotEmpty()) {
                        mergeQuestionsIntoSampleDataFast(remoteQuestions)
                    }
                }
            registerAdminListener("admin_questions_$cleanAppId", questionsReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Questions realtime listener notice: ${t.message}")
        }

        // 15. Real-time Syllabus Website URLs listener (apps/{cleanAppId}/web_url_contents)
        try {
            val webUrlsReg = firestore.collection("apps")
                .document(cleanAppId)
                .collection("web_url_contents")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val parsedUrls = snapshot.documents.mapNotNull { doc ->
                        parseWebUrlContentDoc(doc, defaultAppId = cleanAppId)
                    }
                    SampleData.syncWebUrlContentsFromRemote(cleanAppId, parsedUrls)
                }
            registerAdminListener("admin_web_urls_$cleanAppId", webUrlsReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Web URLs realtime listener notice: ${t.message}")
        }

        // 16. Real-time Centralized Current Affairs Website URLs listener (universal_ca_web_urls)
        try {
            val caWebUrlsReg = firestore.collection("universal_ca_web_urls")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null) return@addSnapshotListener
                    val parsedUrls = snapshot.documents.mapNotNull { doc ->
                        parseWebUrlContentDoc(doc, defaultAppId = "ALL")
                    }
                    UniversalCurrentAffairsManager.syncUniversalCaWebUrlsFromRemote(appContext, parsedUrls)
                }
            registerAdminListener("admin_universal_ca_web_urls", caWebUrlsReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Universal CA Web URLs realtime listener notice: ${t.message}")
        }

        // 17. Real-time Global Translation Visibility config listener
        try {
            val visReg = firestore.collection("global_admin_configs")
                .document("translation_visibility")
                .addSnapshotListener { snapshot, error ->
                    if (error != null || snapshot == null || !snapshot.exists()) return@addSnapshotListener
                    val json = snapshot.getString("configJson") ?: return@addSnapshotListener
                    try {
                        val cfg = gson.fromJson(json, TranslationVisibilityConfig::class.java)
                        if (cfg != null) {
                            MultilingualExamManager.applyRemoteTranslationVisibilityConfig(appContext, cfg)
                        }
                    } catch (_: Exception) {
                    }
                }
            registerAdminListener("global_translation_visibility", visReg)
        } catch (t: Throwable) {
            Log.w(TAG, "Translation visibility realtime listener notice: ${t.message}")
        }
    }

    /**
     * Immediately fetches the latest Admin Card Design & Theme defaults from Firestore.
     * Called when a user selects "Reset to Admin Default".
     */
    fun refreshAdminCardAndThemeDefaults(appId: String = SampleData.currentActiveAppId.value) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        masterSyncScope.launch(Dispatchers.IO) {
            try {
                val appBorderDoc = firestore.collection("card_border_configs")
                    .document(cleanAppId)
                    .get()
                    .await()
                val resolvedBorder = when {
                    appBorderDoc.exists() -> appBorderDoc.toObject(CardBorderConfig::class.java)
                    else -> {
                        val globalBorderDoc = firestore.collection("card_border_configs")
                            .document("global")
                            .get()
                            .await()
                        if (globalBorderDoc.exists()) globalBorderDoc.toObject(CardBorderConfig::class.java) else null
                    }
                }
                if (resolvedBorder != null) {
                    withContext(Dispatchers.Main) {
                        SampleData.updateCardBorderConfig(resolvedBorder, listOf(cleanAppId))
                    }
                }
            } catch (_: Exception) {
            }

            try {
                val appThemeDoc = firestore.collection("dynamic_theme_configs")
                    .document(cleanAppId)
                    .get()
                    .await()
                val resolvedTheme = when {
                    appThemeDoc.exists() -> appThemeDoc.toObject(DynamicThemeConfigModel::class.java)
                    else -> {
                        val globalThemeDoc = firestore.collection("dynamic_theme_configs")
                            .document("global")
                            .get()
                            .await()
                        if (globalThemeDoc.exists()) globalThemeDoc.toObject(DynamicThemeConfigModel::class.java) else null
                    }
                }
                if (resolvedTheme != null) {
                    withContext(Dispatchers.Main) {
                        SampleData.updateDynamicThemeConfig(
                            config = resolvedTheme,
                            scope = com.example.model.TargetScopeType.SINGLE_APP,
                            selectedAppIds = listOf(cleanAppId)
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Immediately fetches the latest Admin Animation Studio defaults from Firestore.
     */
    fun refreshAdminAnimationDefaults(appId: String = SampleData.currentActiveAppId.value) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val appContext = SampleData.getAppContext()
        masterSyncScope.launch(Dispatchers.IO) {
            try {
                val appAnimDoc = firestore.collection("animation_engine_configs")
                    .document(cleanAppId)
                    .get()
                    .await()
                val (resolved, isGlobal) = when {
                    appAnimDoc.exists() -> appAnimDoc.toObject(AnimationEngineConfig::class.java) to false
                    else -> {
                        val globalDoc = firestore.collection("animation_engine_configs")
                            .document("global")
                            .get()
                            .await()
                        (if (globalDoc.exists()) globalDoc.toObject(AnimationEngineConfig::class.java) else null) to true
                    }
                }
                if (resolved != null) {
                    withContext(Dispatchers.Main) {
                        AnimationConfigManager.applyRemoteSyncedConfig(
                            appId = cleanAppId,
                            remoteConfig = resolved,
                            isFromGlobalDoc = isGlobal,
                            context = appContext
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Immediately fetches the latest Admin Practice Appearance default for [section] from Firestore.
     */
    fun refreshAdminPracticeDefaults(
        appId: String = SampleData.currentActiveAppId.value,
        section: com.example.model.PracticeSectionType
    ) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val appContext = SampleData.getAppContext()
        masterSyncScope.launch(Dispatchers.IO) {
            try {
                val appDoc = firestore.collection("apps").document(cleanAppId)
                    .collection("configs").document("appearance_${section.id}")
                    .get()
                    .await()
                val rawMap = when {
                    appDoc.exists() -> appDoc.data
                    else -> {
                        val globalDoc = firestore.collection("practice_appearance_configs")
                            .document(section.id)
                            .get()
                            .await()
                        if (globalDoc.exists()) globalDoc.data else null
                    }
                }
                if (rawMap != null) {
                    val parsed = PracticeAppearanceManager.parseSettingsFromFirestoreMap(section, rawMap)
                    withContext(Dispatchers.Main) {
                        PracticeAppearanceManager.applyRemoteAdminDefault(appContext, section, parsed)
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    fun triggerManualAdminSync(
        appId: String = SampleData.currentActiveAppId.value,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        _isSyncingState.value = true
        _lastSyncStatusState.value = "Syncing..."
        masterSyncScope.launch {
            try {
                startMasterAdminConfigSync(cleanAppId, this)
                fetchQuestionsAndSyncMetrics(cleanAppId) { ok, count, _ ->
                    _isSyncingState.value = false
                    _lastSyncStatusState.value = if (ok) "Synced ($count MCQs)" else "Local cache active"
                    onComplete(ok, if (ok) "Cloud synchronization completed ($count MCQs)." else "Using local cache.")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    _isSyncingState.value = false
                    _lastSyncStatusState.value = "Sync notice"
                    onComplete(false, "Sync notice: ${e.message}")
                }
            }
        }
    }

    fun saveAppCardVisibility(
        appId: String,
        isPrelims: Boolean,
        isMains: Boolean,
        isAll: Boolean,
        isGeneral: Boolean,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val payload = mapOf(
                    "appId" to cleanAppId,
                    "isPrelims" to isPrelims,
                    "isMains" to isMains,
                    "isAll" to isAll,
                    "isGeneral" to isGeneral,
                    "updatedAt" to System.currentTimeMillis()
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("configs").document("filter_visibility")
                    .set(payload, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncAnimationEngineConfigToFirestore(
        appId: String,
        config: AnimationEngineConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("animation_engine_configs").document(cleanAppId)
                    .set(config, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncAnnouncementToFirestore(appId: String, noticeText: String) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val payload = mapOf(
                    "appId" to cleanAppId,
                    "noticeText" to noticeText,
                    "updatedAt" to System.currentTimeMillis()
                )
                firestore.collection("announcements").document(cleanAppId)
                    .set(payload, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "syncAnnouncementToFirestore notice: ${e.message}")
            }
        }
    }

    fun syncCardBorderConfigToFirestore(
        appId: String,
        config: CardBorderConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("card_border_configs").document(cleanAppId)
                    .set(config, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncDynamicThemeConfigToFirestore(
        appId: String,
        config: DynamicThemeConfigModel,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("dynamic_theme_configs").document(cleanAppId)
                    .set(config, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncDrawerConfigToFirestore(
        appId: String,
        config: DrawerConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("drawer_configs").document(cleanAppId)
                    .set(config, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncTopBarConfigToFirestore(
        appId: String,
        config: TopBarConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        syncTopBarConfigsForTargetApps(
            targetAppIds = listOf(appId),
            config = config,
            onSuccess = onSuccess,
            onFailure = onFailure
        )
    }

    fun syncTopBarConfigsForTargetApps(
        targetAppIds: List<String>,
        config: TopBarConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val gson = com.google.gson.Gson()
                val jsonPayload = gson.toJson(config)
                val normalizedIds = targetAppIds
                    .map { TenantAuthManager.normalizeInternalAppId(it) }
                    .filter { it.isNotBlank() && it != "ALL" }
                    .distinct()
                var firstError: Exception? = null
                normalizedIds.forEach { cleanAppId ->
                    try {
                        val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
                        firestore.collection("top_bar_configs").document(cleanAppId)
                            .set(config, SetOptions.merge())
                            .await()
                        if (tenantId.isNotBlank()) {
                            firestore.collection("apps").document(cleanAppId)
                                .collection("admin_settings").document("top_bar_config")
                                .set(
                                    mapOf(
                                        "appId" to cleanAppId,
                                        "tenantId" to tenantId,
                                        "settingId" to "top_bar_config",
                                        "settingsJson" to jsonPayload,
                                        "updatedAt" to System.currentTimeMillis()
                                    )
                                )
                                .await()
                        }
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e
                    }
                }
                withContext(Dispatchers.Main) {
                    if (firstError == null) onSuccess() else onFailure(firstError!!)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncLoginHeaderConfigsForTargetApps(
        targetAppIds: List<String>,
        config: LoginHeaderConfigModel,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val gson = com.google.gson.Gson()
                val jsonPayload = gson.toJson(config)
                val normalizedIds = targetAppIds
                    .map { TenantAuthManager.normalizeInternalAppId(it) }
                    .filter { it.isNotBlank() && it != "ALL" }
                    .distinct()
                var firstError: Exception? = null
                normalizedIds.forEach { cleanAppId ->
                    try {
                        val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
                        if (tenantId.isNotBlank()) {
                            firestore.collection("apps").document(cleanAppId)
                                .collection("admin_settings").document("login_screen_config")
                                .set(
                                    mapOf(
                                        "appId" to cleanAppId,
                                        "tenantId" to tenantId,
                                        "settingId" to "login_screen_config",
                                        "settingsJson" to jsonPayload,
                                        "updatedAt" to System.currentTimeMillis()
                                    )
                                )
                                .await()
                        }
                    } catch (e: Exception) {
                        if (firstError == null) firstError = e
                    }
                }
                withContext(Dispatchers.Main) {
                    if (firstError == null) onSuccess() else onFailure(firstError!!)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncLiveDashboardConfigToFirestore(
        appId: String,
        config: LiveDashboardConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("live_dashboard_configs").document(cleanAppId)
                    .set(config, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncMonthlyCaAppearanceConfigToFirestore(
        appId: String,
        config: MonthlyCaCardAppearanceConfig,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("monthly_ca_appearance_configs").document(cleanAppId)
                    .set(config, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncPdfCardAppearanceToFirestore(
        appId: String,
        tenantId: String,
        config: PdfCardAppearanceConfig,
        context: Context? = null,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        if (!PdfCardDesignAuthGuard.isAuthorizedAdmin(context)) {
            onFailure(SecurityException("Authorized Single-Admin session is required to modify PDF card appearance."))
            return
        }
        val validation = PdfCardDesignAuthGuard.validateAppAndTenantMatch(
            expectedAppId = appId,
            expectedTenantId = tenantId,
            config = config
        )
        if (validation.isFailure) {
            val err = validation.exceptionOrNull()
            onFailure(err as? Exception ?: SecurityException(err?.message ?: "Tenant validation failed."))
            return
        }
        val validatedConfig = validation.getOrThrow()
        masterSyncScope.launch {
            try {
                firestore.collection("apps").document(validatedConfig.appId)
                    .collection("configs").document("pdf_card_appearance")
                    .set(validatedConfig, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncLegalDocumentToFirestore(
        doc: LegalDocument,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                firestore.collection("legal_documents").document(doc.id)
                    .set(doc, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun deleteLegalDocumentFromFirestore(id: String) {
        masterSyncScope.launch {
            try {
                firestore.collection("legal_documents").document(id).delete().await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteLegalDocumentFromFirestore notice: ${e.message}")
            }
        }
    }

    fun syncSupportFaqToFirestore(
        faq: SupportFaq,
        onSuccess: () -> Unit = {},
        onFailure: (Exception) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                firestore.collection("support_faqs").document(faq.id)
                    .set(faq, SetOptions.merge())
                    .await()
                withContext(Dispatchers.Main) {
                    onSuccess()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun deleteSupportFaqFromFirestore(id: String) {
        masterSyncScope.launch {
            try {
                firestore.collection("support_faqs").document(id).delete().await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteSupportFaqFromFirestore notice: ${e.message}")
            }
        }
    }

    fun fetchAndSyncLegalSupport(
        repository: AppRepository,
        onComplete: (Boolean) -> Unit = {}
    ) {
        masterSyncScope.launch {
            try {
                val docsSnap = firestore.collection("legal_documents").get().await()
                docsSnap.documents.forEach { snap ->
                    try {
                        val doc = snap.toObject(LegalDocument::class.java)
                        if (doc != null) repository.saveLegalDocument(doc)
                    } catch (_: Exception) {
                    }
                }
                val faqsSnap = firestore.collection("support_faqs").get().await()
                faqsSnap.documents.forEach { snap ->
                    try {
                        val faq = snap.toObject(SupportFaq::class.java)
                        if (faq != null) repository.saveSupportFaq(faq)
                    } catch (_: Exception) {
                    }
                }
                withContext(Dispatchers.Main) {
                    onComplete(true)
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    onComplete(false)
                }
            }
        }
    }

    fun syncNotificationToFirestore(notification: AdminNotificationModel) {
        masterSyncScope.launch {
            try {
                firestore.collection("notifications").document(notification.id)
                    .set(notification, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "syncNotificationToFirestore notice: ${e.message}")
            }
        }
    }

    fun deleteNotificationFromFirestore(id: String) {
        masterSyncScope.launch {
            try {
                firestore.collection("notifications").document(id).delete().await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteNotificationFromFirestore notice: ${e.message}")
            }
        }
    }

    fun syncPdfDocumentToFirestore(pdfDoc: PdfDocumentModel) {
        masterSyncScope.launch {
            syncPdfDocumentToFirestoreAndAwait(pdfDoc)
        }
    }

    suspend fun syncPdfDocumentToFirestoreAndAwait(pdfDoc: PdfDocumentModel): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                    pdfDoc.appId.ifBlank { SampleData.currentActiveAppId.value }
                )
                val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
                val payload = mapOf(
                    "id" to pdfDoc.id,
                    "appId" to cleanAppId,
                    "tenantId" to tenantId,
                    "subjectId" to pdfDoc.subjectId,
                    "unitId" to pdfDoc.unitId,
                    "topicId" to pdfDoc.topicId,
                    "title" to pdfDoc.title,
                    "fileName" to pdfDoc.fileName,
                    "pdfUrl" to pdfDoc.pdfUrl,
                    "storagePath" to pdfDoc.storagePath,
                    "fileSizeBytes" to pdfDoc.fileSizeBytes,
                    "isPublished" to pdfDoc.isPublished,
                    "uploadedAt" to pdfDoc.uploadedAt
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("pdf_documents").document(pdfDoc.id)
                    .set(payload, SetOptions.merge())
                    .await()
                Unit
            }
        }

    fun deletePdfDocumentFromFirestore(
        pdfId: String,
        appId: String = SampleData.currentActiveAppId.value,
        storagePath: String = ""
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                    appId.ifBlank { SampleData.currentActiveAppId.value }
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("pdf_documents").document(pdfId)
                    .delete()
                    .await()
                if (storagePath.isNotBlank()) {
                    try {
                        storage.reference.child(storagePath).delete().await()
                    } catch (_: Exception) {
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "deletePdfDocumentFromFirestore notice: ${e.message}")
            }
        }
    }

    private fun webUrlContentToFirestoreMap(
        urlDoc: WebUrlContentModel,
        appIdOverride: String? = null
    ): Map<String, Any> {
        val cleanAppId = (appIdOverride ?: urlDoc.appId).ifBlank { "ALL" }
        val tenantId = if (cleanAppId.equals("ALL", ignoreCase = true)) {
            ""
        } else {
            TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
        }
        return mapOf(
            "id" to urlDoc.id,
            "appId" to cleanAppId,
            "tenantId" to tenantId,
            "subjectId" to urlDoc.subjectId,
            "unitId" to urlDoc.unitId,
            "topicId" to urlDoc.topicId,
            "title" to urlDoc.title,
            "url" to urlDoc.url,
            "normalizedUrl" to urlDoc.normalizedUrl,
            "sourceHost" to urlDoc.sourceHost,
            "isHttps" to urlDoc.isHttps,
            "isPublished" to urlDoc.isPublished,
            "validationStatus" to urlDoc.validationStatus,
            "publicationStatus" to urlDoc.publicationStatus,
            "uploadedAt" to urlDoc.uploadedAt,
            "updatedAt" to urlDoc.updatedAt,
            "summary" to (urlDoc.summary as String?).orEmpty(),
            "content" to (urlDoc.content as String?).orEmpty(),
            "articleImages" to (urlDoc.articleImages as List<String>?).orEmpty(),
            "authorName" to (urlDoc.authorName as String?).orEmpty(),
            "publishedDate" to (urlDoc.publishedDate as String?).orEmpty(),
            "sourceWebsiteName" to (urlDoc.sourceWebsiteName as String?).orEmpty(),
            "localizedTitles" to (urlDoc.localizedTitles as Map<String, String>?).orEmpty(),
            "localizedSummaries" to (urlDoc.localizedSummaries as Map<String, String>?).orEmpty(),
            "localizedContents" to (urlDoc.localizedContents as Map<String, String>?).orEmpty(),
            "approvedLanguages" to ((urlDoc.approvedLanguages as Map<String, Boolean>?) ?: mapOf("en" to true)),
            "translationStatuses" to (urlDoc.translationStatuses as Map<String, String>?).orEmpty(),
            "translationErrors" to (urlDoc.translationErrors as Map<String, String>?).orEmpty(),
            "translationRejectionNotes" to (urlDoc.translationRejectionNotes as Map<String, String>?).orEmpty(),
            "translationHidden" to urlDoc.translationHidden,
            "hiddenAppIdsForTranslation" to (urlDoc.hiddenAppIdsForTranslation as List<String>?).orEmpty(),
            "sourceContentHash" to (urlDoc.sourceContentHash as String?).orEmpty(),
            "fetchedAt" to urlDoc.fetchedAt,
            "hiddenFromAppIds" to (urlDoc.hiddenFromAppIds as List<String>?).orEmpty(),
            "publishedTranslationsAt" to (urlDoc.publishedTranslationsAt as Map<String, Long>?).orEmpty()
        )
    }

    private fun parseWebUrlContentDoc(
        doc: com.google.firebase.firestore.DocumentSnapshot,
        defaultAppId: String
    ): WebUrlContentModel? {
        return try {
            val data = doc.data ?: return null
            val urlStr = (data["url"] as? String).orEmpty()
            if (urlStr.isBlank()) return null
            @Suppress("UNCHECKED_CAST")
            fun strMap(key: String): Map<String, String> =
                (data[key] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
                    val ks = k?.toString()?.trim() ?: return@mapNotNull null
                    val vs = v?.toString()?.trim() ?: return@mapNotNull null
                    ks to vs
                }?.toMap().orEmpty()
            fun boolMap(key: String): Map<String, Boolean> =
                (data[key] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
                    val ks = k?.toString()?.trim() ?: return@mapNotNull null
                    val vb = (v as? Boolean) ?: v?.toString()?.toBooleanStrictOrNull() ?: return@mapNotNull null
                    ks to vb
                }?.toMap() ?: mapOf("en" to true)
            fun longMap(key: String): Map<String, Long> =
                (data[key] as? Map<*, *>)?.entries?.mapNotNull { (k, v) ->
                    val ks = k?.toString()?.trim() ?: return@mapNotNull null
                    val vl = (v as? Number)?.toLong() ?: return@mapNotNull null
                    ks to vl
                }?.toMap().orEmpty()
            fun strList(key: String): List<String> =
                (data[key] as? List<*>)?.mapNotNull { it?.toString()?.trim() }?.filter { it.isNotBlank() }.orEmpty()

            val isPub = (data["isPublished"] as? Boolean) ?: true
            WebUrlContentModel(
                id = (data["id"] as? String)?.ifBlank { doc.id } ?: doc.id,
                appId = (data["appId"] as? String)?.ifBlank { defaultAppId } ?: defaultAppId,
                subjectId = (data["subjectId"] as? String).orEmpty(),
                unitId = (data["unitId"] as? String).orEmpty(),
                topicId = (data["topicId"] as? String).orEmpty(),
                title = (data["title"] as? String).orEmpty(),
                url = urlStr,
                normalizedUrl = (data["normalizedUrl"] as? String).orEmpty().ifBlank { urlStr },
                sourceHost = (data["sourceHost"] as? String).orEmpty(),
                isHttps = (data["isHttps"] as? Boolean) ?: urlStr.startsWith("https://", ignoreCase = true),
                isPublished = isPub,
                uploadedAt = (data["uploadedAt"] as? Number)?.toLong() ?: 0L,
                updatedAt = (data["updatedAt"] as? Number)?.toLong() ?: 0L,
                tenantId = (data["tenantId"] as? String).orEmpty(),
                validationStatus = (data["validationStatus"] as? String).orEmpty().ifBlank { "VALID" },
                publicationStatus = (data["publicationStatus"] as? String).orEmpty().ifBlank { if (isPub) "PUBLISHED" else "DRAFT" },
                summary = (data["summary"] as? String).orEmpty(),
                content = (data["content"] as? String).orEmpty(),
                articleImages = strList("articleImages"),
                authorName = (data["authorName"] as? String).orEmpty(),
                publishedDate = (data["publishedDate"] as? String).orEmpty(),
                sourceWebsiteName = (data["sourceWebsiteName"] as? String).orEmpty(),
                localizedTitles = strMap("localizedTitles"),
                localizedSummaries = strMap("localizedSummaries"),
                localizedContents = strMap("localizedContents"),
                approvedLanguages = boolMap("approvedLanguages"),
                translationStatuses = strMap("translationStatuses"),
                translationErrors = strMap("translationErrors"),
                translationRejectionNotes = strMap("translationRejectionNotes"),
                translationHidden = (data["translationHidden"] as? Boolean) ?: false,
                hiddenAppIdsForTranslation = strList("hiddenAppIdsForTranslation"),
                sourceContentHash = (data["sourceContentHash"] as? String).orEmpty(),
                fetchedAt = (data["fetchedAt"] as? Number)?.toLong() ?: 0L,
                hiddenFromAppIds = strList("hiddenFromAppIds"),
                publishedTranslationsAt = longMap("publishedTranslationsAt")
            )
        } catch (_: Exception) {
            null
        }
    }

    fun syncWebUrlContentToFirestore(urlDoc: WebUrlContentModel) {
        masterSyncScope.launch {
            syncWebUrlContentToFirestoreAndAwait(urlDoc)
        }
    }

    suspend fun syncWebUrlContentToFirestoreAndAwait(urlDoc: WebUrlContentModel): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                    urlDoc.appId.ifBlank { SampleData.currentActiveAppId.value }
                )
                val payload = webUrlContentToFirestoreMap(urlDoc, appIdOverride = cleanAppId)
                firestore.collection("apps").document(cleanAppId)
                    .collection("web_url_contents").document(urlDoc.id)
                    .set(payload, SetOptions.merge())
                    .await()
                Unit
            }
        }

    fun deleteWebUrlContentFromFirestore(
        urlId: String,
        appId: String = SampleData.currentActiveAppId.value
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                    appId.ifBlank { SampleData.currentActiveAppId.value }
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("web_url_contents").document(urlId)
                    .delete()
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteWebUrlContentFromFirestore notice: ${e.message}")
            }
        }
    }

    fun syncUniversalCaWebUrlToFirestore(urlDoc: WebUrlContentModel) {
        masterSyncScope.launch {
            syncUniversalCaWebUrlAndAwait(urlDoc)
        }
    }

    suspend fun syncUniversalCaWebUrlAndAwait(urlDoc: WebUrlContentModel): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val payload = webUrlContentToFirestoreMap(urlDoc, appIdOverride = urlDoc.appId.ifBlank { "ALL" })
                firestore.collection("universal_ca_web_urls")
                    .document(urlDoc.id)
                    .set(payload, SetOptions.merge())
                    .await()
                Unit
            }
        }

    fun deleteUniversalCaWebUrlFromFirestore(urlId: String) {
        masterSyncScope.launch {
            try {
                firestore.collection("universal_ca_web_urls")
                    .document(urlId)
                    .delete()
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "deleteUniversalCaWebUrlFromFirestore notice: ${e.message}")
            }
        }
    }

    fun syncExamContentSourceModelToFirestore(
        appId: String,
        model: ExamContentSourceModel
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                    appId.ifBlank { SampleData.currentActiveAppId.value }
                )
                val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
                val payload = mapOf(
                    "appId" to cleanAppId,
                    "tenantId" to tenantId,
                    "contentSourceModel" to model.value,
                    "updatedAt" to System.currentTimeMillis()
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("configs").document("content_source_model")
                    .set(payload, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "syncExamContentSourceModelToFirestore notice: ${e.message}")
            }
        }
    }

    fun syncPdfUploadJobToFirestore(session: PersistedPdfUploadSession) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(session.appId)
                val tenantId = TenantAuthManager.resolveBindingForAppId(cleanAppId).firebaseAuthTenantId
                val payload = mapOf(
                    "sessionId" to session.sessionId,
                    "appId" to cleanAppId,
                    "tenantId" to tenantId,
                    "subjectId" to session.subjectId,
                    "unitId" to session.unitId,
                    "topicId" to session.topicId,
                    "title" to session.title,
                    "fileName" to session.fileName,
                    "storagePath" to session.storagePath,
                    "expectedSizeBytes" to session.expectedSizeBytes,
                    "bytesTransferred" to session.bytesTransferred,
                    "status" to session.status.name,
                    "errorMessage" to (session.errorMessage ?: ""),
                    "updatedAt" to session.updatedAt
                )
                firestore.collection("apps").document(cleanAppId)
                    .collection("pdf_upload_jobs").document(session.sessionId)
                    .set(payload, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "syncPdfUploadJobToFirestore notice: ${e.message}")
            }
        }
    }

    fun deletePdfUploadJobFromFirestore(appId: String, sessionId: String) {
        masterSyncScope.launch {
            deletePdfUploadJobFromFirestoreAndAwait(appId, sessionId)
        }
    }

    suspend fun deletePdfUploadJobFromFirestoreAndAwait(appId: String, sessionId: String) =
        withContext(Dispatchers.IO) {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                firestore.collection("apps").document(cleanAppId)
                    .collection("pdf_upload_jobs").document(sessionId)
                    .delete()
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "deletePdfUploadJobFromFirestoreAndAwait notice: ${e.message}")
            }
        }

    fun syncMonthlyCurrentAffairsToFirestore(model: MonthlyCurrentAffairsModel) {
        masterSyncScope.launch {
            syncMonthlyCurrentAffairsToFirestoreAndAwait(model)
        }
    }

    suspend fun syncMonthlyCurrentAffairsToFirestoreAndAwait(
        model: MonthlyCurrentAffairsModel
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                model.appId.ifBlank { SampleData.currentActiveAppId.value }
            )
            val scoped = model.copy(appId = cleanAppId)
            firestore.collection("apps").document(cleanAppId)
                .collection("monthly_current_affairs").document(scoped.id)
                .set(scoped, SetOptions.merge())
                .await()
            Unit
        }
    }

    fun deleteMonthlyCurrentAffairsFromFirestore(id: String) {
        masterSyncScope.launch {
            deleteMonthlyCurrentAffairsFromFirestoreAndAwait(id, SampleData.currentActiveAppId.value)
        }
    }

    suspend fun deleteMonthlyCurrentAffairsFromFirestoreAndAwait(
        id: String,
        appId: String = SampleData.currentActiveAppId.value
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            firestore.collection("apps").document(cleanAppId)
                .collection("monthly_current_affairs").document(id)
                .delete()
                .await()
            Unit
        }
    }

    fun deleteLegacyMonthlyCurrentAffairsProjection(compilationId: String) {
        masterSyncScope.launch {
            try {
                firestore.collection("monthly_current_affairs").document(compilationId).delete().await()
            } catch (_: Exception) {
            }
        }
    }

    fun deleteUniversalMonthlyCurrentAffairsFromFirestore(
        compilationId: String,
        appId: String
    ) {
        masterSyncScope.launch {
            try {
                val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
                val docId = "${compilationId}_$cleanAppId"
                firestore.collection("apps").document(cleanAppId)
                    .collection("monthly_current_affairs").document(docId)
                    .delete()
                    .await()
            } catch (_: Exception) {
            }
        }
    }

    fun syncUniversalMonthlyCurrentAffairsToFirestore(
        ca: MonthlyCurrentAffairsModel,
        documentId: String,
        onComplete: (Exception?) -> Unit = {}
    ) {
        masterSyncScope.launch {
            val res = syncUniversalMonthlyCurrentAffairsToFirestoreAndAwait(ca, documentId)
            withContext(Dispatchers.Main) {
                onComplete(res.exceptionOrNull() as? Exception)
            }
        }
    }

    suspend fun syncUniversalMonthlyCurrentAffairsToFirestoreAndAwait(
        ca: MonthlyCurrentAffairsModel,
        documentId: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                ca.appId.ifBlank { SampleData.currentActiveAppId.value }
            )
            val scoped = ca.copy(id = documentId, appId = cleanAppId)
            firestore.collection("apps").document(cleanAppId)
                .collection("monthly_current_affairs").document(documentId)
                .set(scoped, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun syncCurrentAffairsArticleToFirestoreAndAwait(
        article: CurrentAffair
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                article.appId.ifBlank { SampleData.currentActiveAppId.value }
            )
            val scoped = article.copy(appId = cleanAppId)
            firestore.collection("apps").document(cleanAppId)
                .collection("current_affairs_articles").document(scoped.id)
                .set(scoped, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun deleteCurrentAffairsArticleFromFirestoreAndAwait(
        id: String,
        appId: String = SampleData.currentActiveAppId.value
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            firestore.collection("apps").document(cleanAppId)
                .collection("current_affairs_articles").document(id)
                .delete()
                .await()
            Unit
        }
    }

    suspend fun syncCurrentAffairsDepartmentConfigAndAwait(
        appId: String,
        config: CurrentAffairsDepartmentConfig
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val scoped = config.copy(appId = cleanAppId)
            firestore.collection("apps").document(cleanAppId)
                .collection("configs").document("current_affairs_department")
                .set(scoped, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun hasDuplicateExternalArticleUrlInFirestore(
        appId: String,
        normalizedUrl: String,
        excludeId: String? = null
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val snap = firestore.collection("apps").document(cleanAppId)
                .collection("current_affairs_articles")
                .whereEqualTo("normalizedExternalUrl", normalizedUrl)
                .get()
                .await()
            snap.documents.any { doc -> doc.id != excludeId }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun logCurrentAffairsAuditAndAwait(
        appId: String,
        entry: CurrentAffairsAuditLog
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(
                appId.ifBlank { SampleData.currentActiveAppId.value }
            )
            val scoped = entry.copy(appId = cleanAppId)
            firestore.collection("apps").document(cleanAppId)
                .collection("current_affairs_audit").document(scoped.id)
                .set(scoped, SetOptions.merge())
                .await()
            Unit
        }
    }

    fun observeCurrentAffairsAuditLogs(
        appId: String,
        limit: Long = 40L
    ): Flow<List<CurrentAffairsAuditLog>> = callbackFlow {
        val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
        val reg = try {
            firestore.collection("apps").document(cleanAppId)
                .collection("current_affairs_audit")
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(limit)
                .addSnapshotListener { snap, err ->
                    if (err != null) {
                        return@addSnapshotListener
                    }
                    val logs = snap?.documents?.mapNotNull { doc ->
                        try {
                            doc.toObject(CurrentAffairsAuditLog::class.java)
                        } catch (_: Exception) {
                            null
                        }
                    }.orEmpty()
                    trySend(logs)
                }
        } catch (_: Exception) {
            null
        }
        awaitClose { reg?.remove() }
    }

    fun syncTranslationVisibilityConfigToFirestore(
        config: TranslationVisibilityConfig,
        onComplete: (Result<Unit>) -> Unit = {}
    ) {
        masterSyncScope.launch {
            val res = runCatching {
                val payload = mapOf(
                    "configJson" to gson.toJson(config),
                    "updatedAt" to config.updatedAt
                )
                firestore.collection("global_admin_configs")
                    .document("translation_visibility")
                    .set(payload, SetOptions.merge())
                    .await()
                Unit
            }
            withContext(Dispatchers.Main) {
                onComplete(res)
            }
        }
    }

    fun fetchMediaAssetFromFirestore(
        fileName: String,
        onResult: (ByteArray?) -> Unit
    ) {
        masterSyncScope.launch {
            val bytes = try {
                val snap = firestore.collection("media_assets").document(fileName).get().await()
                val base64 = snap.getString("base64Data") ?: snap.getString("data")
                if (!base64.isNullOrBlank()) {
                    Base64.decode(base64, Base64.DEFAULT)
                } else {
                    null
                }
            } catch (_: Exception) {
                null
            }
            withContext(Dispatchers.Main) {
                onResult(bytes)
            }
        }
    }

    fun fetchUserProfileFromFirestore(
        email: String,
        onSuccess: (UserProfileModel?) -> Unit,
        onFailure: (Exception) -> Unit = {},
        appIdOverride: String? = null
    ) {
        masterSyncScope.launch {
            try {
                val appId = TenantAuthManager.normalizeInternalAppId(
                    appIdOverride ?: SampleData.currentActiveAppId.value
                )
                val uid = auth.currentUser?.uid
                if (uid.isNullOrBlank()) {
                    withContext(Dispatchers.Main) { onSuccess(null) }
                    return@launch
                }
                val snap = firestore.collection("apps").document(appId)
                    .collection("users").document(uid)
                    .get()
                    .await()
                val profile = if (snap.exists()) {
                    snap.toObject(UserProfileModel::class.java)
                } else {
                    val scopedDocId = TenantAuthManager.getScopedUserDocId(appId, uid)
                    val rootSnap = firestore.collection("users").document(scopedDocId).get().await()
                    if (rootSnap.exists()) rootSnap.toObject(UserProfileModel::class.java) else null
                }
                withContext(Dispatchers.Main) {
                    onSuccess(profile)
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    onFailure(e)
                }
            }
        }
    }

    fun syncUserProfileToFirestore(profile: UserProfileModel) {
        masterSyncScope.launch {
            try {
                val currentUser = auth.currentUser ?: return@launch
                if (currentUser.isAnonymous) return@launch
                val appId = TenantAuthManager.normalizeInternalAppId(
                    profile.targetAppId.ifBlank { SampleData.currentActiveAppId.value }
                )
                val binding = TenantAuthManager.resolveBindingForAppId(appId)
                val uid = currentUser.uid
                val payload = mapOf(
                    "uid" to uid,
                    "firebaseUid" to uid,
                    "appId" to appId,
                    "internalAppTenantId" to appId,
                    "firebaseAuthTenantId" to binding.firebaseAuthTenantId,
                    "firebaseProjectId" to binding.firebaseProjectId,
                    "name" to profile.name,
                    "email" to profile.email,
                    "phone" to profile.phone,
                    "district" to profile.district,
                    "profileImageUrl" to (profile.profileImageUrl ?: ""),
                    "customProfileImageUrl" to (profile.customProfileImageUrl ?: ""),
                    "hasResetToAdminDefault" to profile.hasResetToAdminDefault,
                    "targetExam" to profile.targetExam,
                    "targetAppId" to appId,
                    "preferredLanguage" to profile.preferredLanguage,
                    "updatedAt" to System.currentTimeMillis()
                )
                firestore.collection("apps").document(appId)
                    .collection("users").document(uid)
                    .set(payload, SetOptions.merge())
                    .await()
            } catch (e: Exception) {
                Log.w(TAG, "syncUserProfileToFirestore notice: ${e.message}")
            }
        }
    }
}