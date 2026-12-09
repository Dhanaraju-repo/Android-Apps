package com.example.util

import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.BuildConfig
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.AppCheckProviderFactory
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

private const val APP_CHECK_TAG = "FirebaseAppCheckInit"
private const val DEBUG_TOKEN_EXTRA = "FIREBASE_APPCHECK_DEBUG_TOKEN"
private const val DEBUG_STORE_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

@Volatile
private var appCheckInitialized = false

@Volatile
private var lastAppliedDebugToken: String? = null

/**
 * Configures Firebase App Check before any Firebase Auth, Firestore, Storage, or AI request runs.
 *
 * Must be invoked from MainActivity.onCreate() (and onNewIntent()) so that any debug token
 * supplied via launch Intent extras (`FIREBASE_APPCHECK_DEBUG_TOKEN`) is persisted synchronously
 * via `.commit()` before `DebugAppCheckProviderFactory` is installed.
 */
fun configureAppCheck(context: Context, intent: Intent? = null) {
    try {
        val appContext = context.applicationContext
        val firebaseApp = FirebaseApp.getApps(appContext).firstOrNull()
            ?: FirebaseApp.initializeApp(appContext)
            ?: return

        if (BuildConfig.DEBUG) {
            val intentToken = intent?.getStringExtra(DEBUG_TOKEN_EXTRA)?.trim().orEmpty()
            val buildConfigToken = BuildConfig.FIREBASE_APPCHECK_DEBUG_TOKEN.trim()
            val resolvedDebugToken = intentToken.ifEmpty { buildConfigToken }

            if (resolvedDebugToken.isNotEmpty() && resolvedDebugToken != lastAppliedDebugToken) {
                val persistenceKey = firebaseApp.persistenceKey
                val committed = appContext.getSharedPreferences(
                    "$DEBUG_STORE_PREFIX$persistenceKey",
                    Context.MODE_PRIVATE
                ).edit()
                    .putString(DEBUG_SECRET_KEY, resolvedDebugToken)
                    .commit()
                lastAppliedDebugToken = resolvedDebugToken
                Log.d(
                    APP_CHECK_TAG,
                    "Persisted App Check debug secret synchronously (source=${if (intentToken.isNotEmpty()) "intent" else "buildConfig"}, committed=$committed)"
                )
            } else if (resolvedDebugToken.isEmpty() && !appCheckInitialized) {
                Log.w(
                    APP_CHECK_TAG,
                    "No FIREBASE_APPCHECK_DEBUG_TOKEN provided. If App Check enforcement is enabled in Firebase Console, register the DebugAppCheckProvider secret printed in Logcat."
                )
            }

            if (appCheckInitialized && resolvedDebugToken.isEmpty()) {
                return
            }

            val debugFactory = createDebugProviderFactoryOrFallback()
            FirebaseAppCheck.getInstance(firebaseApp).installAppCheckProviderFactory(debugFactory)
            appCheckInitialized = true
            Log.d(
                APP_CHECK_TAG,
                "Firebase App Check provider installed (mode=DEBUG, factory=${debugFactory::class.java.simpleName})"
            )
        } else {
            if (appCheckInitialized) return
            FirebaseAppCheck.getInstance(firebaseApp)
                .installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
            appCheckInitialized = true
            Log.d(APP_CHECK_TAG, "Firebase App Check provider installed (mode=RELEASE, factory=PlayIntegrity)")
        }
    } catch (t: Throwable) {
        Log.e(APP_CHECK_TAG, "Failed to configure Firebase App Check: ${t.message}", t)
    }
}

private fun createDebugProviderFactoryOrFallback(): AppCheckProviderFactory {
    return try {
        val clazz = Class.forName("com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory")
        val getInstance = clazz.getMethod("getInstance")
        getInstance.invoke(null) as AppCheckProviderFactory
    } catch (t: Throwable) {
        Log.w(
            APP_CHECK_TAG,
            "DebugAppCheckProviderFactory unavailable (${t.message}); falling back to PlayIntegrityAppCheckProviderFactory"
        )
        PlayIntegrityAppCheckProviderFactory.getInstance()
    }
}
