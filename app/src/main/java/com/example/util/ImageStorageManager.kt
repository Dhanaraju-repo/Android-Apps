package com.example.util

import android.content.Context
import android.net.Uri
import android.util.Log
import coil.Coil
import coil.request.ImageRequest
import com.example.data.SampleData
import com.google.firebase.storage.StorageMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DecimalFormat
import java.util.UUID

object ImageStorageManager {

    private const val TAG = "ImageStorageManager"
    private const val LEGACY_MEDIA_SUBDIR = "exam_media"
    private const val MAX_IMAGE_UPLOAD_BYTES = 25L * 1024L * 1024L

    /**
     * Uploads the selected image to Firebase Storage and writes its published reference to Firestore.
     * The selected URI is read only for the duration of this call; it is never copied to filesDir.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun persistPickedImage(
        context: Context,
        sourceUri: Uri,
        entityType: String = "item",
        awaitCloudSync: Boolean = false,
        appId: String = SampleData.currentActiveAppId.value,
        contentRelationId: String = ""
    ): String = withContext(Dispatchers.IO) {
        var localDurableUri: String? = null
        try {
            val appContext = context.applicationContext
            val normalizedAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val imageBytes = compressImageStreamForCloud(appContext.contentResolver, sourceUri)
            if (imageBytes.isEmpty()) throw java.io.IOException("The selected image is empty.")
            if (imageBytes.size.toLong() > MAX_IMAGE_UPLOAD_BYTES) {
                throw java.io.IOException("The processed image exceeds the 25 MB upload limit.")
            }

            val safeEntityType = entityType.lowercase()
                .replace(Regex("[^a-z0-9_-]"), "_")
                .take(48)
                .ifBlank { "item" }
            val assetId = "${safeEntityType}_${System.currentTimeMillis()}_${UUID.randomUUID()}"
            val storagePath = "apps/$normalizedAppId/media_assets/$assetId.jpg"
            val fileName = queryDisplayName(appContext, sourceUri) ?: "$assetId.jpg"

            // Always persist a durable local copy in filesDir/uploaded_media so cache cleanups or rebuilds never lose the image
            localDurableUri = com.example.data.CatalogPersistenceStore.saveLocalMediaBytes(
                context = appContext,
                assetId = assetId,
                bytes = imageBytes,
                extension = "jpg"
            )

            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(
                context = appContext,
                appId = normalizedAppId
            )
            val authorized = authCheck.getOrNull()
            val tenantId = authorized?.tenantId.orEmpty()
            if (authorized == null || tenantId.isBlank()) {
                val err = authCheck.exceptionOrNull()
                throw SecurityException(err?.message ?: "Admin Firebase authentication required for image upload.", err)
            }

            var downloadUrl = ""
            var storageProvider = "cloudflare_r2"
            var r2Bucket = "learning-app-assets"
            var uploadedBytes = imageBytes.size.toLong()

            val r2Attempt = runCatching {
                val uploadResult = CloudflareR2Client.uploadAssetBytes(
                    objectKey = storagePath,
                    bytes = imageBytes,
                    contentType = "image/jpeg",
                    appId = normalizedAppId,
                    tenantId = tenantId
                )
                require(uploadResult.sizeBytes <= 0L || uploadResult.sizeBytes == imageBytes.size.toLong()) {
                    "Cloudflare R2 image size verification failed."
                }
                uploadResult
            }

            if (r2Attempt.isSuccess) {
                val r2 = r2Attempt.getOrThrow()
                downloadUrl = r2.url
                uploadedBytes = if (r2.sizeBytes > 0L) r2.sizeBytes else imageBytes.size.toLong()
            } else {
                Log.w(TAG, "Cloudflare R2 image upload failed (${r2Attempt.exceptionOrNull()?.message}); attempting Firebase Storage fallback.")
                val storageRef = FirebaseSyncManager.storage.reference.child(storagePath)
                val metadata = StorageMetadata.Builder()
                    .setContentType("image/jpeg")
                    .setCustomMetadata("appId", normalizedAppId)
                    .setCustomMetadata("tenantId", tenantId)
                    .setCustomMetadata("entityType", safeEntityType)
                    .build()
                storageRef.putBytes(imageBytes, metadata).await()
                downloadUrl = storageRef.downloadUrl.await().toString()
                storageProvider = "firebase_storage"
                r2Bucket = ""
            }

            runCatching {
                FirebaseSyncManager.firestore.collection("apps")
                    .document(normalizedAppId)
                    .collection("media_assets")
                    .document(assetId)
                    .set(
                        mapOf(
                            "assetId" to assetId,
                            "appId" to normalizedAppId,
                            "tenantId" to tenantId,
                            "entityType" to safeEntityType,
                            "contentRelationId" to contentRelationId,
                            "fileName" to fileName,
                            "contentType" to "image/jpeg",
                            "fileSizeBytes" to uploadedBytes,
                            "storagePath" to storagePath,
                            "downloadUrl" to downloadUrl,
                            "storageProvider" to storageProvider,
                            "r2Bucket" to r2Bucket,
                            "publicationStatus" to "PUBLISHED",
                            "uploadedAt" to System.currentTimeMillis()
                        )
                    )
                    .await()
            }.onFailure { metaErr ->
                Log.w(TAG, "Image uploaded ($storageProvider) but Firestore metadata index write failed: ${metaErr.message}")
            }

            FirebaseSyncManager.bumpLiveContentVersion(
                appId = normalizedAppId,
                section = "assets_$safeEntityType",
                contentKey = storagePath,
                contentUrl = downloadUrl
            )

            cleanupTemporaryCropFile(appContext, sourceUri)
            preloadIntoCoil(appContext, downloadUrl)
            runCatching {
                withContext(Dispatchers.Main.immediate) {
                    SampleData.uploadedMediaCountState.intValue += 1
                    SampleData.subjectUpdateRevision.intValue += 1
                    SampleData.cardImagesUpdateRevision.intValue += 1
                }
            }
            Log.d(TAG, "Uploaded image asset $assetId via $storageProvider for $normalizedAppId.")
            downloadUrl
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Log.e(TAG, "Failed to upload selected image to cloud storage.", error)
            throw error
        }
    }

    private fun queryDisplayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (index >= 0) cursor.getString(index)?.takeIf(String::isNotBlank) else null
                } else {
                    null
                }
            }

    fun cleanupTemporaryCropFile(context: Context, uri: Uri) {
        if (uri.scheme != "file") return
        val source = uri.path?.let(::File) ?: return
        if (!source.name.startsWith("admin_crop_")) return
        val cacheRoot = context.cacheDir.canonicalFile
        val candidate = source.canonicalFile
        if (candidate.path.startsWith(cacheRoot.path + File.separator) && candidate.exists() && !candidate.delete()) {
            Log.w(TAG, "Uploaded image crop temporary file could not be removed from cache.")
        }
    }

    fun calculateInSampleSize(
        rawWidth: Int,
        rawHeight: Int,
        maxDimensionPx: Int = 1600
    ): Int {
        if (rawWidth <= 0 || rawHeight <= 0 || maxDimensionPx <= 0) return 1
        var sampleSize = 1
        while (rawWidth / (sampleSize * 2) >= maxDimensionPx &&
            rawHeight / (sampleSize * 2) >= maxDimensionPx
        ) {
            sampleSize *= 2
        }
        return sampleSize.coerceAtLeast(1)
    }

    private fun readExifRotationDegrees(
        contentResolver: android.content.ContentResolver,
        sourceUri: Uri
    ): Int = runCatching {
        contentResolver.openInputStream(sourceUri)?.use { stream ->
            when (
                android.media.ExifInterface(stream).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION,
                    android.media.ExifInterface.ORIENTATION_NORMAL
                )
            ) {
                android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                else -> 0
            }
        } ?: 0
    }.getOrDefault(0)

    private fun compressImageStreamForCloud(
        contentResolver: android.content.ContentResolver,
        sourceUri: Uri,
        maxDimensionPx: Int = 1600
    ): ByteArray {
        val rawBytes = runCatching {
            if (sourceUri.scheme.equals("file", ignoreCase = true)) {
                sourceUri.path?.let { File(it) }?.takeIf { it.exists() }?.readBytes()
                    ?: contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            } else {
                contentResolver.openInputStream(sourceUri)?.use { it.readBytes() }
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: throw java.io.IOException("The selected image could not be opened.")

        val boundsOptions = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, boundsOptions)

        if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
            throw java.io.IOException("The selected file is not a supported image.")
        }

        val exifRotation = runCatching {
            java.io.ByteArrayInputStream(rawBytes).use { stream ->
                when (
                    android.media.ExifInterface(stream).getAttributeInt(
                        android.media.ExifInterface.TAG_ORIENTATION,
                        android.media.ExifInterface.ORIENTATION_NORMAL
                    )
                ) {
                    android.media.ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    android.media.ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    android.media.ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            }
        }.getOrDefault(0)

        val sampleSize = calculateInSampleSize(
            rawWidth = boundsOptions.outWidth,
            rawHeight = boundsOptions.outHeight,
            maxDimensionPx = maxDimensionPx
        )
        val decodeOptions = android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
        }
        val decodedBitmap = android.graphics.BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOptions)
            ?: throw java.io.IOException("The selected image could not be decoded.")

        val bitmap = if (exifRotation != 0) {
            try {
                val matrix = android.graphics.Matrix().apply { postRotate(exifRotation.toFloat()) }
                val rotated = android.graphics.Bitmap.createBitmap(
                    decodedBitmap, 0, 0, decodedBitmap.width, decodedBitmap.height, matrix, true
                )
                if (rotated !== decodedBitmap) decodedBitmap.recycle()
                rotated
            } catch (_: Exception) {
                decodedBitmap
            }
        } else {
            decodedBitmap
        }

        try {
            val ratio = minOf(maxDimensionPx.toFloat() / bitmap.width, maxDimensionPx.toFloat() / bitmap.height, 1f)
            val scaled = if (ratio < 1f) {
                android.graphics.Bitmap.createScaledBitmap(
                    bitmap,
                    (bitmap.width * ratio).toInt().coerceAtLeast(1),
                    (bitmap.height * ratio).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                bitmap
            }
            try {
                val output = java.io.ByteArrayOutputStream()
                var quality = 88
                scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, output)
                while (output.size() > 1_500_000 && quality > 58) {
                    output.reset()
                    quality -= 10
                    scaled.compress(android.graphics.Bitmap.CompressFormat.JPEG, quality, output)
                }
                return output.toByteArray()
            } finally {
                if (scaled !== bitmap) scaled.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /**
     * Transitional compatibility for records created by older app versions using file:// references.
     * Legacy bytes are cached only in cacheDir; new uploads and published references use Firebase.
     */
    fun resolveAndSyncLocalMediaUrl(
        context: Context?,
        imageUrl: String,
        onDownloaded: ((String) -> Unit)? = null
    ): String {
        if (context == null || imageUrl.isBlank()) return imageUrl
        if (!imageUrl.contains("/$LEGACY_MEDIA_SUBDIR/")) return imageUrl

        val fileName = imageUrl.substringAfterLast("/").substringBefore("?")
        if (fileName.isBlank()) return imageUrl

        val cacheDir = File(context.cacheDir, LEGACY_MEDIA_SUBDIR).apply { mkdirs() }
        val cacheFile = File(cacheDir, fileName)
        val cachedUri = Uri.fromFile(cacheFile).toString()
        if (cacheFile.isFile && cacheFile.length() > 0) return cachedUri

        FirebaseSyncManager.fetchMediaAssetFromFirestore(fileName) { bytes ->
            if (bytes == null || bytes.isEmpty()) {
                Log.w(TAG, "Legacy Firebase media asset $fileName is unavailable.")
                return@fetchMediaAssetFromFirestore
            }
            try {
                cacheFile.writeBytes(bytes)
                onDownloaded?.invoke(cachedUri)
            } catch (error: Exception) {
                Log.w(TAG, "Failed to cache legacy Firebase image $fileName.", error)
            }
        }
        return imageUrl
    }

    suspend fun preloadIntoCoil(context: Context, imageUrl: String) = withContext(Dispatchers.IO) {
        if (imageUrl.isBlank()) return@withContext
        try {
            val resolvedUrl = CdnConfigManager.resolveImageUrl(imageUrl) ?: imageUrl
            val modelData: Any = when {
                resolvedUrl.startsWith("file://", ignoreCase = true) -> {
                    val path = runCatching { Uri.parse(resolvedUrl).path }.getOrNull()
                    if (!path.isNullOrBlank() && File(path).exists()) File(path) else resolvedUrl
                }
                resolvedUrl.startsWith("/") && File(resolvedUrl).exists() -> File(resolvedUrl)
                else -> resolvedUrl
            }
            Coil.imageLoader(context).enqueue(
                ImageRequest.Builder(context)
                    .data(modelData)
                    .memoryCacheKey(resolvedUrl)
                    .diskCacheKey(resolvedUrl)
                    .build()
            )
        } catch (error: Exception) {
            Log.w(TAG, "Failed to preload image.", error)
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    fun evictFromCoil(context: Context?, imageUrl: String?) {
        if (context == null || imageUrl.isNullOrBlank()) return
        try {
            val trimmed = imageUrl.trim()
            val resolved = CdnConfigManager.resolveImageUrl(trimmed) ?: trimmed
            val imageLoader = Coil.imageLoader(context)
            listOf(trimmed, resolved).distinct().forEach { key ->
                imageLoader.memoryCache?.remove(coil.memory.MemoryCache.Key(key))
                imageLoader.diskCache?.remove(key)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Failed to evict image from Coil cache.", error)
        }
    }

    /**
     * Evicts stale image cache entries for [oldUrl] when a carousel or banner image is replaced or deleted.
     */
    fun invalidateImageCache(context: Context?, oldUrl: String?) {
        evictFromCoil(context, oldUrl)
    }

    fun getStorageStats(context: Context): StorageStats {
        val coilCacheDir = File(context.cacheDir, "image_cache")
        val legacyCacheDir = File(context.cacheDir, LEGACY_MEDIA_SUBDIR)
        val coilSize = getFolderSize(coilCacheDir)
        val legacyCacheSize = getFolderSize(legacyCacheDir)
        return StorageStats(
            coilCacheFormatted = formatBytes(coilSize),
            savedMediaFormatted = formatBytes(legacyCacheSize),
            totalFormatted = formatBytes(coilSize + legacyCacheSize),
            customImagesCount = legacyCacheDir.listFiles()?.size ?: 0
        )
    }

    suspend fun clearCoilCache(context: Context) = withContext(Dispatchers.IO) {
        try {
            val coilCacheDir = File(context.cacheDir, "image_cache")
            if (coilCacheDir.exists()) {
                coilCacheDir.deleteRecursively()
                coilCacheDir.mkdirs()
            }
        } catch (error: Exception) {
            Log.e(TAG, "Error clearing Coil cache.", error)
        }
    }

    private fun getFolderSize(folder: File): Long {
        if (!folder.exists()) return 0L
        return folder.listFiles()?.sumOf { if (it.isDirectory) getFolderSize(it) else it.length() } ?: 0L
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0) return "0 KB"
        val units = arrayOf("B", "KB", "MB", "GB")
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        val index = digitGroups.coerceIn(0, units.size - 1)
        val value = bytes / Math.pow(1024.0, index.toDouble())
        return DecimalFormat("#,##0.#").format(value) + " " + units[index]
    }

    data class StorageStats(
        val coilCacheFormatted: String,
        val savedMediaFormatted: String,
        val totalFormatted: String,
        val customImagesCount: Int
    )
}
