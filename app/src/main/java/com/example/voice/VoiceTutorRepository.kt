package com.example.voice

import android.content.Context
import android.util.Log
import com.example.util.CloudflareR2Client
import com.example.util.TenantAuthManager
import com.example.voice.model.VoiceTutorRequest
import com.example.voice.model.VoiceTutorResponse
import com.google.gson.Gson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * Authenticated Cloudflare Worker client for the AI Voice Tutor and optional R2 cached audio.
 * Zero-Secret Architecture: never embeds any Gemini API key in the Android client;
 * forwards verified Firebase ID Token + tenant/app headers to the Cloudflare Worker proxy.
 */
class VoiceTutorRepository(
    context: Context
) {
    companion object {
        private const val TAG = "VoiceTutorRepository"
        private const val TUTOR_PATH = "/api/voice/tutor"
        private const val LOG_PATH = "/api/voice/log"
    }

    private val appContext = context.applicationContext
    private val gson = Gson()
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .build()

    suspend fun askVoiceTutor(req: VoiceTutorRequest): Result<VoiceTutorResponse> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(req.appId)
            val safeLang = VoiceLanguageManager.sanitizeRequestedLanguage(cleanAppId, req.languageCode)
            val binding = TenantAuthManager.resolveBindingForAppId(cleanAppId)
            val idToken = CloudflareR2Client.getFirebaseIdToken(forceRefresh = false)
                ?: throw IllegalStateException("Please sign in to your exam account to use the AI Voice Tutor.")

            val historyArray = JSONArray()
            req.conversationHistory.takeLast(8).forEach { msg ->
                historyArray.put(
                    JSONObject().apply {
                        put("role", if (msg.role == "assistant") "model" else "user")
                        put("text", msg.text.take(600))
                    }
                )
            }

            val payload = JSONObject().apply {
                put("appId", cleanAppId)
                put("tenantId", binding.firebaseAuthTenantId)
                put("prompt", req.prompt.trim().take(1200))
                put("languageCode", safeLang)
                put("subjectId", req.subjectId)
                put("subjectName", req.subjectName)
                put("unitName", req.unitName)
                put("topicName", req.topicName)
                put("questionId", req.questionId)
                put("questionContext", req.questionContext.take(1500))
                put("history", historyArray)
            }

            val body = payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
            val httpRequest = Request.Builder()
                .url("${CloudflareR2Client.WORKER_BASE_URL}$TUTOR_PATH")
                .header("Authorization", "Bearer $idToken")
                .header("X-App-Id", cleanAppId)
                .header("X-Tenant-Id", binding.firebaseAuthTenantId)
                .post(body)
                .build()

            client.newCall(httpRequest).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val errJson = runCatching { JSONObject(rawBody) }.getOrNull()
                    val msg = errJson?.optString("message").orEmpty()
                        .ifBlank { "AI Voice Tutor request failed (HTTP ${response.code})." }
                    throw IllegalStateException(msg)
                }
                val json = JSONObject(rawBody)
                val replyText = json.optString("replyText").trim()
                if (replyText.isBlank()) {
                    throw IllegalStateException("AI Voice Tutor returned an empty response.")
                }
                VoiceTutorResponse(
                    replyText = replyText,
                    languageCode = VoiceLanguageManager.sanitizeRequestedLanguage(
                        cleanAppId,
                        json.optString("languageCode", safeLang)
                    ),
                    remainingDailyQuota = json.optInt("remainingDailyQuota", -1),
                    modelUsed = json.optString("modelUsed", ""),
                    cachedAudioUrl = json.optString("cachedAudioUrl", "").takeIf { it.isNotBlank() }
                )
            }
        }.onFailure { err ->
            Log.w(TAG, "askVoiceTutor failed: ${err.message}")
        }
    }

    suspend fun reportUsageAnalyticsToWorker(
        appId: String,
        module: String,
        languageCode: String,
        durationSeconds: Int,
        queriesCount: Int
    ) = withContext(Dispatchers.IO) {
        runCatching {
            val cleanAppId = TenantAuthManager.normalizeInternalAppId(appId)
            val binding = TenantAuthManager.resolveBindingForAppId(cleanAppId)
            val idToken = CloudflareR2Client.getFirebaseIdToken(forceRefresh = false) ?: return@runCatching
            val payload = gson.toJson(
                mapOf(
                    "appId" to cleanAppId,
                    "module" to module,
                    "languageCode" to VoiceLanguageManager.sanitizeRequestedLanguage(cleanAppId, languageCode),
                    "durationSeconds" to durationSeconds,
                    "queriesCount" to queriesCount
                )
            )
            val req = Request.Builder()
                .url("${CloudflareR2Client.WORKER_BASE_URL}$LOG_PATH")
                .header("Authorization", "Bearer $idToken")
                .header("X-App-Id", cleanAppId)
                .header("X-Tenant-Id", binding.firebaseAuthTenantId)
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(req).execute().close()
        }
    }
}
