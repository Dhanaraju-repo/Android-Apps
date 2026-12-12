package com.example.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import com.example.voice.model.VoiceConstants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID

/**
 * Manages Text-to-Speech synthesis with sentence/paragraph chunking, playback speeds
 * (0.75x..2.0x), pitch control, pause/resume/repeat/chunk stepping, and optional R2 cached
 * audio playback with seamless fallback to native Android TTS.
 */
class TextToSpeechManager(
    context: Context
) {
    companion object {
        private const val TAG = "TextToSpeechManager"
        private const val DEFAULT_CHUNK_MAX_CHARS = 320

        fun splitIntoChunks(rawText: String, maxChars: Int = DEFAULT_CHUNK_MAX_CHARS): List<String> {
            val clean = rawText
                .replace(Regex("\\s+"), " ")
                .trim()
            if (clean.isBlank()) return emptyList()
            if (clean.length <= maxChars) return listOf(clean)

            val sentences = clean.split(Regex("(?<=[.!?।॥\\n])\\s+"))
            val chunks = mutableListOf<String>()
            val current = StringBuilder()

            for (sentence in sentences) {
                val trimmed = sentence.trim()
                if (trimmed.isBlank()) continue
                if (trimmed.length > maxChars) {
                    if (current.isNotEmpty()) {
                        chunks.add(current.toString().trim())
                        current.clear()
                    }
                    // Hard-split exceptionally long clauses at word boundaries
                    val words = trimmed.split(" ")
                    val piece = StringBuilder()
                    for (word in words) {
                        if (piece.length + word.length + 1 > maxChars && piece.isNotEmpty()) {
                            chunks.add(piece.toString().trim())
                            piece.clear()
                        }
                        if (piece.isNotEmpty()) piece.append(' ')
                        piece.append(word)
                    }
                    if (piece.isNotEmpty()) chunks.add(piece.toString().trim())
                } else if (current.length + trimmed.length + 1 > maxChars) {
                    if (current.isNotEmpty()) {
                        chunks.add(current.toString().trim())
                        current.clear()
                    }
                    current.append(trimmed)
                } else {
                    if (current.isNotEmpty()) current.append(' ')
                    current.append(trimmed)
                }
            }
            if (current.isNotEmpty()) {
                chunks.add(current.toString().trim())
            }
            return chunks
        }
    }

    interface Listener {
        fun onChunkStarted(chunkIndex: Int, totalChunks: Int, chunkText: String)
        fun onAllChunksCompleted()
        fun onError(errorCode: String, message: String)
    }

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var tts: TextToSpeech? = null
    private var mediaPlayer: MediaPlayer? = null

    private val _isInitialized = MutableStateFlow(false)
    val isInitialized: StateFlow<Boolean> = _isInitialized.asStateFlow()

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking.asStateFlow()

    private val _usingCachedAudio = MutableStateFlow(false)
    val usingCachedAudio: StateFlow<Boolean> = _usingCachedAudio.asStateFlow()

    private var currentLocale: Locale = VoiceLanguageManager.toLocale("en")
    private var currentSpeed: Float = 1.0f
    private var currentPitch: Float = 1.0f

    private var chunks: List<String> = emptyList()
    private var currentChunkIndex: Int = 0
    private var isPaused: Boolean = false
    private var activeUtteranceId: String = ""
    private var listener: Listener? = null

    init {
        initTtsEngine()
    }

    private fun initTtsEngine() {
        runCatching {
            tts = TextToSpeech(appContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    _isInitialized.value = true
                    tts?.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    applyLanguageInternal(currentLocale)
                    tts?.setSpeechRate(currentSpeed)
                    tts?.setPitch(currentPitch)
                    attachProgressListener()
                } else {
                    _isInitialized.value = false
                    listener?.onError("TTS_INIT_FAILED", "Text-to-Speech engine failed to initialize (code $status).")
                }
            }
        }.onFailure { err ->
            Log.w(TAG, "Unable to create TextToSpeech engine: ${err.message}")
            _isInitialized.value = false
        }
    }

    private fun attachProgressListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                scope.launch {
                    _isSpeaking.value = true
                    val text = chunks.getOrNull(currentChunkIndex).orEmpty()
                    listener?.onChunkStarted(currentChunkIndex, chunks.size, text)
                }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                scope.launch {
                    if (isPaused) return@launch
                    val nextIdx = currentChunkIndex + 1
                    if (nextIdx < chunks.size) {
                        currentChunkIndex = nextIdx
                        speakCurrentChunkInternal()
                    } else {
                        _isSpeaking.value = false
                        listener?.onAllChunksCompleted()
                    }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                if (utteranceId != activeUtteranceId) return
                scope.launch {
                    _isSpeaking.value = false
                    listener?.onError("TTS_SPEAK_ERROR", "Speech synthesis failed for this segment.")
                }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                if (utteranceId != activeUtteranceId) return
                scope.launch {
                    _isSpeaking.value = false
                    listener?.onError("TTS_ERROR_$errorCode", "Text-to-Speech playback error ($errorCode).")
                }
            }
        })
    }

    fun setListener(callback: Listener?) {
        listener = callback
    }

    fun getRawTtsInstance(): TextToSpeech? = tts

    fun setVoiceGender(languageCode: String, gender: String): Boolean {
        val engine = tts ?: return false
        val locale = VoiceLanguageManager.toLocale(languageCode)
        currentLocale = locale
        applyLanguageInternal(locale)
        val voices = runCatching { engine.voices }.getOrNull() ?: return false
        val matchingVoice = voices.firstOrNull { v ->
            v.locale.language.equals(locale.language, ignoreCase = true) &&
                when (gender.uppercase(java.util.Locale.ROOT)) {
                    "MALE" -> v.name.contains("male", ignoreCase = true) && !v.name.contains("female", ignoreCase = true)
                    "FEMALE" -> v.name.contains("female", ignoreCase = true)
                    else -> true
                }
        } ?: voices.firstOrNull { v -> v.locale.language.equals(locale.language, ignoreCase = true) }
        
        if (matchingVoice != null) {
            runCatching { engine.voice = matchingVoice }
            return true
        }
        return false
    }

    fun setLanguage(languageCode: String): Boolean {
        val locale = VoiceLanguageManager.toLocale(languageCode)
        currentLocale = locale
        return applyLanguageInternal(locale)
    }

    private fun applyLanguageInternal(locale: Locale): Boolean {
        val engine = tts ?: return false
        val res = runCatching { engine.setLanguage(locale) }.getOrDefault(TextToSpeech.LANG_NOT_SUPPORTED)
        if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
            runCatching { engine.setLanguage(Locale.forLanguageTag("en-IN")) }
            return false
        }
        return true
    }

    fun setSpeed(speed: Float) {
        currentSpeed = VoiceConstants.SUPPORTED_SPEEDS.minByOrNull { kotlin.math.abs(it - speed) } ?: 1.0f
        runCatching { tts?.setSpeechRate(currentSpeed) }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            runCatching {
                mediaPlayer?.let { mp ->
                    if (mp.isPlaying) {
                        mp.playbackParams = mp.playbackParams.setSpeed(currentSpeed)
                    }
                }
            }
        }
        if (_isSpeaking.value && !isPaused && !_usingCachedAudio.value) {
            // Re-speak active chunk at new speed cleanly
            speakCurrentChunkInternal()
        }
    }

    fun setPitch(pitch: Float) {
        currentPitch = pitch.coerceIn(0.75f, 1.35f)
        runCatching { tts?.setPitch(currentPitch) }
    }

    fun speakText(
        text: String,
        languageCode: String,
        startChunkIndex: Int = 0,
        cachedAudioUrl: String? = null
    ) {
        stopInternal()
        setLanguage(languageCode)
        chunks = splitIntoChunks(text)
        currentChunkIndex = startChunkIndex.coerceIn(0, (chunks.size - 1).coerceAtLeast(0))
        isPaused = false

        if (!cachedAudioUrl.isNullOrBlank()) {
            val startedCached = tryPlayCachedAudio(cachedAudioUrl)
            if (startedCached) return
        }

        _usingCachedAudio.value = false
        if (chunks.isEmpty()) {
            _isSpeaking.value = false
            listener?.onAllChunksCompleted()
            return
        }
        speakCurrentChunkInternal()
    }

    private fun tryPlayCachedAudio(url: String): Boolean {
        return runCatching {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                setDataSource(url)
                setOnPreparedListener { mp ->
                    _usingCachedAudio.value = true
                    _isSpeaking.value = true
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
                        runCatching { mp.playbackParams = mp.playbackParams.setSpeed(currentSpeed) }
                    }
                    mp.start()
                    listener?.onChunkStarted(0, chunks.size.coerceAtLeast(1), chunks.firstOrNull().orEmpty())
                }
                setOnCompletionListener {
                    _usingCachedAudio.value = false
                    _isSpeaking.value = false
                    listener?.onAllChunksCompleted()
                }
                setOnErrorListener { _, _, _ ->
                    // Graceful fallback to native TTS
                    _usingCachedAudio.value = false
                    releaseMediaPlayer()
                    if (chunks.isNotEmpty()) {
                        speakCurrentChunkInternal()
                    } else {
                        listener?.onError("AUDIO_CACHE_FALLBACK", "Cached audio failed; switched to device TTS.")
                    }
                    true
                }
                prepareAsync()
            }
            mediaPlayer = player
            true
        }.getOrElse {
            releaseMediaPlayer()
            false
        }
    }

    private fun speakCurrentChunkInternal() {
        val text = chunks.getOrNull(currentChunkIndex).orEmpty()
        if (text.isBlank()) {
            _isSpeaking.value = false
            listener?.onAllChunksCompleted()
            return
        }
        val engine = tts
        if (engine == null || !_isInitialized.value) {
            listener?.onError("TTS_NOT_READY", "Text-to-Speech engine is initializing.")
            return
        }
        activeUtteranceId = UUID.randomUUID().toString()
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, activeUtteranceId)
        }
        runCatching { engine.setSpeechRate(currentSpeed) }
        runCatching { engine.setPitch(currentPitch) }
        val result = engine.speak(text, TextToSpeech.QUEUE_FLUSH, params, activeUtteranceId)
        if (result == TextToSpeech.ERROR) {
            _isSpeaking.value = false
            listener?.onError("TTS_SPEAK_ERROR", "Unable to start speech synthesis.")
        } else {
            _isSpeaking.value = true
        }
    }

    fun pause() {
        isPaused = true
        _isSpeaking.value = false
        if (_usingCachedAudio.value) {
            runCatching { mediaPlayer?.takeIf { it.isPlaying }?.pause() }
        } else {
            activeUtteranceId = ""
            runCatching { tts?.stop() }
        }
    }

    fun resume() {
        if (!isPaused) return
        isPaused = false
        if (_usingCachedAudio.value && mediaPlayer != null) {
            runCatching {
                mediaPlayer?.start()
                _isSpeaking.value = true
            }
        } else if (chunks.isNotEmpty()) {
            speakCurrentChunkInternal()
        }
    }

    fun repeatCurrentChunk() {
        isPaused = false
        if (_usingCachedAudio.value && mediaPlayer != null) {
            runCatching {
                mediaPlayer?.seekTo(0)
                mediaPlayer?.start()
                _isSpeaking.value = true
            }
        } else if (chunks.isNotEmpty()) {
            speakCurrentChunkInternal()
        }
    }

    fun nextChunk(): Boolean {
        if (currentChunkIndex + 1 >= chunks.size) return false
        currentChunkIndex += 1
        isPaused = false
        speakCurrentChunkInternal()
        return true
    }

    fun previousChunk(): Boolean {
        if (currentChunkIndex <= 0) {
            repeatCurrentChunk()
            return true
        }
        currentChunkIndex -= 1
        isPaused = false
        speakCurrentChunkInternal()
        return true
    }

    fun currentChunkIndex(): Int = currentChunkIndex
    fun totalChunks(): Int = chunks.size

    fun stop() {
        stopInternal()
    }

    private fun stopInternal() {
        isPaused = false
        activeUtteranceId = ""
        _isSpeaking.value = false
        _usingCachedAudio.value = false
        runCatching { tts?.stop() }
        releaseMediaPlayer()
    }

    private fun releaseMediaPlayer() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
    }

    fun release() {
        stopInternal()
        runCatching { tts?.shutdown() }
        tts = null
        _isInitialized.value = false
    }
}
