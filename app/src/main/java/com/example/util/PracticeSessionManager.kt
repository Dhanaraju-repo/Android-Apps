package com.example.util

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.async
import kotlinx.coroutines.launch

data class PracticeSession(
    val sessionId: String,
    val startTimestamp: Long,
    val elapsedTime: Long, // cumulative seconds
    val questionIdsOrder: List<String>,
    val currentQuestionIndex: Int,
    val userAnswers: Map<String, String>,
    val markedForReviewIds: Set<String>,
    val completedTimestamp: Long = 0L,
    val isCompleted: Boolean = false
)

data class PracticeSessionProgress(
    val status: String, // Completed, In Progress, Not Started
    val attemptedCount: Int,
    val totalQuestions: Int,
    val progressFraction: Float
)

object PracticeSessionManager {
    private const val TAG = "PracticeSessionManager"
    private const val PREFS_NAME = "practice_sessions_prefs"
    private const val KEY_SESSIONS_PREFIX = "session_"
    private val gson = Gson()
    private val sessionCache = java.util.concurrent.ConcurrentHashMap<String, PracticeSession>()
    private val missingSessionIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val pendingSessionLoads =
        java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Deferred<PracticeSession?>>()
    private val sessionLoadGeneration = java.util.concurrent.atomic.AtomicLong(0L)
    private val ioScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
    )

    private fun getPrefs(context: Context): SharedPreferences {
        return context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun saveSession(context: Context, session: PracticeSession) {
        sessionCache[session.sessionId] = session
        missingSessionIds.remove(session.sessionId)
        val appCtx = context.applicationContext
        ioScope.launch {
            try {
                val prefs = getPrefs(appCtx)
                val json = gson.toJson(session)
                prefs.edit().putString(KEY_SESSIONS_PREFIX + session.sessionId, json).apply()
            } catch (_: Exception) {}
        }
    }

    fun clearAllSessions(context: Context) {
        sessionLoadGeneration.incrementAndGet()
        pendingSessionLoads.values.forEach { it.cancel() }
        pendingSessionLoads.clear()
        sessionCache.clear()
        missingSessionIds.clear()
        val appCtx = context.applicationContext
        ioScope.launch {
            try {
                getPrefs(appCtx).edit().clear().apply()
            } catch (_: Exception) {}
        }
    }

    fun getSession(context: Context, sessionId: String): PracticeSession? {
        sessionCache[sessionId]?.let { return it }
        if (missingSessionIds.contains(sessionId)) return null

        val prefs = getPrefs(context)
        val json = prefs.getString(KEY_SESSIONS_PREFIX + sessionId, null)
        if (json == null) {
            missingSessionIds.add(sessionId)
            return null
        }
        return try {
            val parsed = gson.fromJson(json, PracticeSession::class.java)
            if (parsed != null) {
                sessionCache[sessionId] = parsed
            } else {
                missingSessionIds.add(sessionId)
            }
            parsed
        } catch (e: Exception) {
            missingSessionIds.add(sessionId)
            null
        }
    }

    suspend fun getSessionAsync(context: Context, sessionId: String): PracticeSession? {
        sessionCache[sessionId]?.let { return it }
        if (missingSessionIds.contains(sessionId)) return null

        val appContext = context.applicationContext
        val generation = sessionLoadGeneration.get()
        val load = pendingSessionLoads.computeIfAbsent(sessionId) { id ->
            ioScope.async {
                val json = try {
                    getPrefs(appContext).getString(KEY_SESSIONS_PREFIX + id, null)
                } catch (e: Exception) {
                    android.util.Log.e(TAG, "Failed to read practice session $id", e)
                    return@async null
                }

                if (generation != sessionLoadGeneration.get()) return@async null
                if (json == null) {
                    if (sessionCache[id] == null) missingSessionIds.add(id)
                    return@async null
                }

                val parsed = try {
                    gson.fromJson(json, PracticeSession::class.java)
                } catch (e: Exception) {
                    android.util.Log.e(TAG, "Failed to parse practice session $id", e)
                    missingSessionIds.add(id)
                    return@async null
                }
                if (parsed == null) {
                    missingSessionIds.add(id)
                    return@async null
                }
                if (generation != sessionLoadGeneration.get()) return@async null

                val existing = sessionCache.putIfAbsent(id, parsed)
                missingSessionIds.remove(id)
                sessionCache[id] ?: existing ?: parsed
            }
        }

        load.invokeOnCompletion { pendingSessionLoads.remove(sessionId, load) }
        return load.await()
    }

    fun deleteSession(context: Context, sessionId: String) {
        sessionCache.remove(sessionId)
        missingSessionIds.add(sessionId)
        val prefs = getPrefs(context)
        prefs.edit().remove(KEY_SESSIONS_PREFIX + sessionId).apply()
    }

    fun getSessionStatus(context: Context, sessionId: String, hasDbCompleted: Boolean): String {
        return when (getSessionProgress(context, sessionId, 0, hasDbCompleted).status) {
            "Completed" -> "Completed"
            "In Progress" -> "Attempting"
            else -> "Not Attempted"
        }
    }

    fun getSessionProgress(
        context: Context,
        sessionId: String,
        totalQuestions: Int,
        hasDbCompleted: Boolean = false
    ): PracticeSessionProgress {
        val session = getSession(context, sessionId)
        val safeTotal = totalQuestions.coerceAtLeast(0)
        val attempted = (session?.userAnswers?.size ?: 0).coerceAtMost(if (safeTotal > 0) safeTotal else Int.MAX_VALUE)
        val isCompleted = hasDbCompleted || (session?.isCompleted == true)
        val hasProgress = attempted > 0 || (session?.elapsedTime ?: 0L) > 0L || (session?.currentQuestionIndex ?: 0) > 0
        val status = when {
            isCompleted -> "Completed"
            hasProgress -> "In Progress"
            else -> "Not Started"
        }
        val fraction = when {
            isCompleted && safeTotal > 0 -> 1f
            safeTotal > 0 -> (attempted.toFloat() / safeTotal.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }
        val normalizedAttempted = if (isCompleted && safeTotal > 0 && attempted < safeTotal) safeTotal else attempted
        return PracticeSessionProgress(
            status = status,
            attemptedCount = normalizedAttempted,
            totalQuestions = safeTotal,
            progressFraction = fraction
        )
    }
}
