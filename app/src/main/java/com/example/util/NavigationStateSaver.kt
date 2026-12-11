package com.example.util

import android.content.Context
import com.example.AppScreen
import com.example.data.SampleData
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object NavigationStateSaver {
    private const val PREFS_NAME = "appsc_last_screen_prefs"
    private const val KEY_ROUTE = "last_screen_route"
    private const val KEY_SUBJECT_ID = "last_subject_id"
    private const val KEY_UNIT_ID = "last_unit_id"
    private const val KEY_TOPIC_ID = "last_topic_id"
    private const val KEY_SET_ID = "last_set_id"
    private const val KEY_SET_NUMBER = "last_set_number"
    private const val KEY_SET_TITLE = "last_set_title"
    private const val KEY_SECTION = "last_section"

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun saveLastScreen(context: Context, screen: AppScreen) {
        val appContext = context.applicationContext
        ioScope.launch {
            val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return@launch
            val editor = prefs.edit()

            when (screen) {
                is AppScreen.Home -> editor.putString(KEY_ROUTE, "home")
                is AppScreen.CurrentAffairs -> editor.putString(KEY_ROUTE, "current_affairs")
                is AppScreen.Performance -> editor.putString(KEY_ROUTE, "performance")
                is AppScreen.Subscription -> editor.putString(KEY_ROUTE, "subscription")
                is AppScreen.Profile -> editor.putString(KEY_ROUTE, "profile")
                is AppScreen.SavedQuestions -> editor.putString(KEY_ROUTE, "saved_questions")
                is AppScreen.Notifications -> editor.putString(KEY_ROUTE, "notifications")
                is AppScreen.MockTests -> editor.putString(KEY_ROUTE, "mock_tests")
                is AppScreen.AvailableMockTests -> editor.putString(KEY_ROUTE, "available_mock_tests")
                is AppScreen.MockTestGenerator -> editor.putString(KEY_ROUTE, "mock_test_generator")
                is AppScreen.Leaderboard -> editor.putString(KEY_ROUTE, "leaderboard")
                is AppScreen.ContactUs -> editor.putString(KEY_ROUTE, "contact_us")
                is AppScreen.HelpSupport -> editor.putString(KEY_ROUTE, "help_support")
                is AppScreen.FontStudio -> editor.putString(KEY_ROUTE, "font_studio")
                is AppScreen.Settings -> editor.putString(KEY_ROUTE, "settings")
                is AppScreen.AnimationStudio -> editor.putString(KEY_ROUTE, "animation_studio")
                is AppScreen.CardDesignStudio -> editor.putString(KEY_ROUTE, "card_design_studio")
                is AppScreen.AdminDashboard -> editor.putString(KEY_ROUTE, "admin_dashboard")
                is AppScreen.VoiceLearning -> {
                    editor.putString(KEY_ROUTE, "voice_learning")
                    editor.putString(KEY_SECTION, screen.moduleName)
                    editor.putString(KEY_SUBJECT_ID, screen.subjectId ?: "")
                    editor.putString(KEY_TOPIC_ID, screen.topicId ?: "")
                }
                is AppScreen.LegalSupport -> {
                    editor.putString(KEY_ROUTE, "legal_support")
                    editor.putString(KEY_SECTION, screen.initialSection ?: "")
                }
                is AppScreen.SyllabusExplorer -> {
                    editor.putString(KEY_ROUTE, "units")
                    editor.putString(KEY_SUBJECT_ID, screen.subjectId)
                }
                is AppScreen.UnitTopics -> {
                    editor.putString(KEY_ROUTE, "topics")
                    editor.putString(KEY_SUBJECT_ID, screen.subjectId)
                    editor.putString(KEY_UNIT_ID, screen.unitId)
                }
                is AppScreen.TopicSets -> {
                    editor.putString(KEY_ROUTE, "sets")
                    editor.putString(KEY_SUBJECT_ID, screen.subjectId)
                    editor.putString(KEY_UNIT_ID, screen.unitId)
                    editor.putString(KEY_TOPIC_ID, screen.topicId)
                }
                is AppScreen.SetSubtopics -> {
                    editor.putString(KEY_ROUTE, "subtopics")
                    editor.putString(KEY_SUBJECT_ID, screen.subjectId)
                    editor.putString(KEY_UNIT_ID, screen.unitId)
                    editor.putString(KEY_TOPIC_ID, screen.topicId)
                    editor.putString(KEY_SET_ID, screen.setId)
                    editor.putInt(KEY_SET_NUMBER, screen.setNumber)
                    editor.putString(KEY_SET_TITLE, screen.setTitle)
                }
                else -> {
                    // Do not persist transient screens (Splash, Login, PaymentGateway, Result, PracticeArena, etc.)
                    return@launch
                }
            }
            editor.apply()
        }
    }

    fun restoreLastScreen(context: Context): AppScreen? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return null
        val route = prefs.getString(KEY_ROUTE, null) ?: return null
        val activeAppId = SampleData.currentActiveAppId.value

        return when (route) {
            "home" -> AppScreen.Home
            "current_affairs" -> AppScreen.CurrentAffairs
            "performance" -> AppScreen.Performance
            "subscription" -> AppScreen.Subscription
            "profile" -> AppScreen.Profile
            "saved_questions" -> AppScreen.SavedQuestions
            "notifications" -> AppScreen.Notifications
            "mock_tests" -> AppScreen.MockTests
            "available_mock_tests" -> AppScreen.AvailableMockTests
            "mock_test_generator" -> AppScreen.MockTestGenerator
            "leaderboard" -> AppScreen.Leaderboard
            "contact_us" -> AppScreen.ContactUs
            "help_support" -> AppScreen.HelpSupport
            "font_studio" -> AppScreen.FontStudio
            "settings" -> AppScreen.Settings
            "animation_studio" -> AppScreen.AnimationStudio
            "card_design_studio" -> AppScreen.CardDesignStudio
            "admin_dashboard" -> AppScreen.AdminDashboard
            "voice_learning" -> AppScreen.VoiceLearning(
                moduleName = prefs.getString(KEY_SECTION, "AUDIO_LESSONS")?.takeIf { it.isNotBlank() } ?: "AUDIO_LESSONS",
                subjectId = prefs.getString(KEY_SUBJECT_ID, null)?.takeIf { it.isNotBlank() },
                topicId = prefs.getString(KEY_TOPIC_ID, null)?.takeIf { it.isNotBlank() }
            )
            "legal_support" -> {
                val section = prefs.getString(KEY_SECTION, null)?.takeIf { it.isNotBlank() }
                AppScreen.LegalSupport(section)
            }
            "units" -> {
                val subjectId = prefs.getString(KEY_SUBJECT_ID, null) ?: return AppScreen.Home
                val subject = SampleData.getSubjectsForApp(activeAppId).find { it.id == subjectId }
                    ?: SampleData.subjectsState.find { it.id == subjectId }
                if (subject != null) {
                    AppScreen.SyllabusExplorer(subjectId, subject)
                } else {
                    AppScreen.Home
                }
            }
            "topics" -> {
                val subjectId = prefs.getString(KEY_SUBJECT_ID, null) ?: return AppScreen.Home
                val unitId = prefs.getString(KEY_UNIT_ID, null) ?: return AppScreen.Home
                val subject = SampleData.getSubjectsForApp(activeAppId).find { it.id == subjectId }
                    ?: SampleData.subjectsState.find { it.id == subjectId }
                val unit = subject?.units?.find { it.id == unitId }
                if (subject != null && unit != null) {
                    AppScreen.UnitTopics(subjectId, unitId, subject, unit)
                } else if (subject != null) {
                    AppScreen.SyllabusExplorer(subjectId, subject)
                } else {
                    AppScreen.Home
                }
            }
            "sets" -> {
                val subjectId = prefs.getString(KEY_SUBJECT_ID, null) ?: return AppScreen.Home
                val unitId = prefs.getString(KEY_UNIT_ID, null) ?: return AppScreen.Home
                val topicId = prefs.getString(KEY_TOPIC_ID, null) ?: return AppScreen.Home
                val subject = SampleData.getSubjectsForApp(activeAppId).find { it.id == subjectId }
                    ?: SampleData.subjectsState.find { it.id == subjectId }
                val unit = subject?.units?.find { it.id == unitId }
                val topic = unit?.topics?.find { it.id == topicId }
                if (subject != null && unit != null && topic != null) {
                    AppScreen.TopicSets(subjectId, unitId, topicId, subject, unit, topic)
                } else {
                    AppScreen.Home
                }
            }
            "subtopics" -> {
                val subjectId = prefs.getString(KEY_SUBJECT_ID, null) ?: return AppScreen.Home
                val unitId = prefs.getString(KEY_UNIT_ID, null) ?: return AppScreen.Home
                val topicId = prefs.getString(KEY_TOPIC_ID, null) ?: return AppScreen.Home
                val setId = prefs.getString(KEY_SET_ID, "") ?: ""
                val setNumber = prefs.getInt(KEY_SET_NUMBER, 1)
                val setTitle = prefs.getString(KEY_SET_TITLE, "") ?: ""
                val subject = SampleData.getSubjectsForApp(activeAppId).find { it.id == subjectId }
                    ?: SampleData.subjectsState.find { it.id == subjectId }
                val unit = subject?.units?.find { it.id == unitId }
                val topic = unit?.topics?.find { it.id == topicId }
                if (subject != null && unit != null && topic != null) {
                    AppScreen.SetSubtopics(
                        subjectId = subjectId,
                        unitId = unitId,
                        topicId = topicId,
                        setId = setId,
                        setNumber = setNumber,
                        setTitle = setTitle,
                        fallbackSubject = subject,
                        fallbackUnit = unit,
                        fallbackTopic = topic
                    )
                } else {
                    AppScreen.Home
                }
            }
            else -> AppScreen.Home
        }
    }

    fun clearLastScreen(context: Context) {
        try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) ?: return
            prefs.edit().clear().apply()
        } catch (_: Exception) {}
    }
}
