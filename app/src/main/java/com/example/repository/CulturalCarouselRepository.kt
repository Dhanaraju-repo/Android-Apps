package com.example.repository

import android.content.Context
import android.util.Log
import coil.Coil
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.example.db.AppDatabase
import com.example.db.CulturalCarouselEntity
import com.example.model.CulturalCarouselItem
import com.example.util.AdminFirebaseAuthManager
import com.example.util.CdnConfigManager
import com.example.util.FirebaseSyncManager
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await

class CulturalCarouselRepository(
    private val context: Context,
    private val database: AppDatabase,
    private val appId: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val carouselDao = database.culturalCarouselDao()
    private val firestore by lazy { FirebaseSyncManager.firestore }
    
    private val collectionPath = "apps/$appId/cultural_carousel"

    private var firestoreListener: ListenerRegistration? = null

    private val initialDefaultItems = CulturalCarouselItem.getDefaultCulturalItems()
        .map { it.copy(appId = appId) }
        .sortedBy { it.orderIndex }

    private val _allItems = MutableStateFlow(initialDefaultItems)
    val allItems: StateFlow<List<CulturalCarouselItem>> = _allItems.asStateFlow()

    private val _enabledItems = MutableStateFlow(
        initialDefaultItems.filter { it.isEnabled }.ifEmpty { initialDefaultItems }
    )
    val enabledItems: StateFlow<List<CulturalCarouselItem>> = _enabledItems.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    init {
        scope.launch { loadLocalItems() }
        startFirestoreSync()
    }

    private suspend fun loadLocalItems() {
        val cached = carouselDao.getAllItemsDirect().filter { it.appId == appId }
        if (cached.isNotEmpty()) {
            val domainList = cached.map { it.toDomainModel() }
            updateStateWithItems(domainList)
            preloadCarouselImages(domainList)
        } else {
            val defaults = CulturalCarouselItem.getDefaultCulturalItems().map { it.copy(appId = appId) }
            val entities = defaults.map { CulturalCarouselEntity.fromDomainModel(it) }
            carouselDao.insertItems(entities)
            updateStateWithItems(defaults)
            preloadCarouselImages(defaults)
        }
    }

    private fun updateStateWithItems(items: List<CulturalCarouselItem>) {
        val sorted = items.distinctBy { it.id }.sortedBy { it.orderIndex }
        _allItems.value = sorted
        val enabledOnly = sorted.filter { it.isEnabled }
        _enabledItems.value = if (enabledOnly.isNotEmpty()) enabledOnly else sorted
    }

    fun startFirestoreSync() {
        _isLoading.value = true
        firestoreListener?.remove()
        try {
            firestoreListener = firestore.collection(collectionPath)
                .addSnapshotListener { snapshot, error ->
                    _isLoading.value = false
                    if (error != null) return@addSnapshotListener

                    if (snapshot != null) {
                        val remoteItems = snapshot.documents.mapNotNull { doc ->
                            try {
                                val item = doc.toObject(CulturalCarouselItem::class.java)
                                item?.copy(id = doc.id, appId = item.appId.ifBlank { appId })
                            } catch (e: Exception) { null }
                        }.distinctBy { it.id }
                        if (remoteItems.isNotEmpty()) {
                            scope.launch {
                                try {
                                    carouselDao.replaceItemsForApp(
                                        appId = appId,
                                        items = remoteItems.map { CulturalCarouselEntity.fromDomainModel(it) }
                                    )
                                } catch (_: Exception) {}
                                updateStateWithItems(remoteItems)
                                preloadCarouselImages(remoteItems)
                            }
                        }
                    }
                }
        } catch (e: Exception) {
            _isLoading.value = false
        }
    }

    suspend fun addItem(item: CulturalCarouselItem): Result<Unit> = withContext(ioDispatcher) {
        val existingDuplicate = _allItems.value.any {
            it.id == item.id || (
                item.imageUrl.isNotBlank() &&
                    it.imageUrl.equals(item.imageUrl, ignoreCase = true) &&
                    it.title.equals(item.title, ignoreCase = true)
                )
        }
        if (existingDuplicate) {
            return@withContext updateItem(item)
        }
        val nextOrder = (_allItems.value.maxOfOrNull { it.orderIndex } ?: 0) + 1
        val newItem = item.copy(
            appId = appId,
            orderIndex = if (item.orderIndex > 0) item.orderIndex else nextOrder,
            updatedAt = System.currentTimeMillis()
        )
        syncItemToFirestoreAndAwait(newItem)
    }

    suspend fun updateItem(item: CulturalCarouselItem): Result<Unit> = withContext(ioDispatcher) {
        val prev = _allItems.value.find { it.id == item.id }
        if (prev != null && prev.imageUrl.isNotBlank() && prev.imageUrl != item.imageUrl) {
            com.example.util.ImageStorageManager.invalidateImageCache(context, prev.imageUrl)
        }
        val updated = item.copy(appId = appId, updatedAt = System.currentTimeMillis())
        syncItemToFirestoreAndAwait(updated)
    }

    suspend fun toggleItemEnabled(id: String, isEnabled: Boolean): Result<Unit> = withContext(ioDispatcher) {
        val item = _allItems.value.find { it.id == id }
            ?: return@withContext Result.failure(IllegalArgumentException("Carousel slide '$id' not found."))
        updateItem(item.copy(isEnabled = isEnabled))
    }

    suspend fun deleteItem(id: String): Result<Unit> = withContext(ioDispatcher) {
        try {
            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(context, appId)
            authCheck.getOrElse { return@withContext Result.failure(it) }
            val deletedItem = _allItems.value.find { it.id == id }
            firestore.collection(collectionPath).document(id).delete().await()
            deletedItem?.imageUrl?.takeIf { it.isNotBlank() }?.let { oldUrl ->
                com.example.util.ImageStorageManager.invalidateImageCache(context, oldUrl)
            }
            val remaining = _allItems.value.filterNot { it.id == id }
            updateStateWithItems(remaining)
            try { carouselDao.deleteById(id) } catch (_: Exception) {}
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CulturalCarouselRepo", "Failed deleting carousel item $id for $appId", e)
            Result.failure(e)
        }
    }

    suspend fun reorderItems(orderedList: List<CulturalCarouselItem>): Result<Unit> = withContext(ioDispatcher) {
        try {
            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(context, appId)
            authCheck.getOrElse { return@withContext Result.failure(it) }
            val reindexed = orderedList.distinctBy { it.id }.mapIndexed { idx, it ->
                it.copy(appId = appId, orderIndex = idx + 1, updatedAt = System.currentTimeMillis())
            }
            val batch = firestore.batch()
            for (item in reindexed) {
                val ref = firestore.collection(collectionPath).document(item.id)
                batch.set(ref, item, SetOptions.merge())
            }
            batch.commit().await()
            try {
                carouselDao.replaceItemsForApp(appId, reindexed.map { CulturalCarouselEntity.fromDomainModel(it) })
            } catch (_: Exception) {}
            updateStateWithItems(reindexed)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CulturalCarouselRepo", "Failed reordering carousel items for $appId", e)
            Result.failure(e)
        }
    }

    suspend fun resetToDefaults(): Result<Unit> = withContext(ioDispatcher) {
        try {
            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(context, appId)
            authCheck.getOrElse { return@withContext Result.failure(it) }
            val defaults = CulturalCarouselItem.getDefaultCulturalItems().map { it.copy(appId = appId) }
            val batch = firestore.batch()
            for (item in defaults) {
                batch.set(firestore.collection(collectionPath).document(item.id), item, SetOptions.merge())
            }
            batch.commit().await()
            try {
                carouselDao.replaceItemsForApp(appId, defaults.map { CulturalCarouselEntity.fromDomainModel(it) })
            } catch (_: Exception) {}
            updateStateWithItems(defaults)
            preloadCarouselImages(defaults)
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CulturalCarouselRepo", "Failed resetting carousel defaults for $appId", e)
            Result.failure(e)
        }
    }

    fun preloadCarouselImages(items: List<CulturalCarouselItem>) {
        try {
            val loader = Coil.imageLoader(context)
            items.forEach { item ->
                if (item.imageUrl.isNotBlank()) {
                    val resolvedUrl = CdnConfigManager.resolveImageUrl(item.imageUrl) ?: item.imageUrl
                    val cacheKey = "${item.id}_${item.imageUrl.hashCode()}_${item.updatedAt}"
                    val request = ImageRequest.Builder(context)
                        .data(resolvedUrl)
                        .memoryCacheKey(cacheKey)
                        .diskCacheKey(cacheKey)
                        .build()
                    loader.enqueue(request)
                }
            }
        } catch (e: Exception) {}
    }

    private suspend fun syncItemToFirestoreAndAwait(item: CulturalCarouselItem): Result<Unit> {
        return try {
            val authCheck = AdminFirebaseAuthManager.requireAuthorizedCloudAdmin(context, appId)
            authCheck.getOrElse { return Result.failure(it) }
            firestore.collection(collectionPath).document(item.id).set(item, SetOptions.merge()).await()
            try { carouselDao.insertItems(listOf(CulturalCarouselEntity.fromDomainModel(item))) } catch (_: Exception) {}
            val current = _allItems.value.toMutableList()
            val idx = current.indexOfFirst { it.id == item.id }
            if (idx != -1) current[idx] = item else current.add(item)
            updateStateWithItems(current)
            preloadCarouselImages(listOf(item))
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CulturalCarouselRepo", "Failed syncing carousel item ${item.id} for $appId", e)
            Result.failure(e)
        }
    }

    companion object {
        private val instances = java.util.concurrent.ConcurrentHashMap<String, CulturalCarouselRepository>()

        fun getInstance(context: Context, appId: String): CulturalCarouselRepository {
            val cleanKey = appId.trim().ifBlank { "default" }
            return instances.getOrPut(cleanKey) {
                val appCtx = context.applicationContext
                val db = AppDatabase.getInstance(appCtx)
                CulturalCarouselRepository(appCtx, db, cleanKey)
            }
        }
    }
}
