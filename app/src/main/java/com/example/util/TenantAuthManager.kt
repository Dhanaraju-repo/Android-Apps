package com.example.util

import android.content.Context
import android.util.Log
import com.example.BuildConfig
import com.example.data.SampleData
import com.example.model.AppTenantModel
import com.example.model.TenantAuthBinding
import com.example.model.TenantAuthValidationResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Enforces strict Firebase Authentication Multi-Tenancy (Google Cloud Identity Platform)
 * across all exam tenant applications defined in app/src/main/assets/apps_config.json.
 *
 * Security Invariants:
 * 1. Never allows authentication against the shared parent Firebase project (tenantId == null).
 * 2. Sets FirebaseAuth.tenantId explicitly before every auth operation.
 * 3. Validates FirebaseUser.tenantId (and ID token firebase.tenant claim when fetched) on login,
 *    token restore, and startup, immediately signing out on any null or mismatched tenant.
 */
object TenantAuthManager {
    private const val TAG = "TenantAuthManager"
    private const val MAPPING_ASSET_NAME = "tenant_auth_mapping.json"

    private val gson = Gson()
    private val authLock = Any()
    private val bindingsByAppId = ConcurrentHashMap<String, TenantAuthBinding>()
    private val bindingsByPackage = ConcurrentHashMap<String, TenantAuthBinding>()
    private val adminOverridesByAppId = ConcurrentHashMap<String, TenantAuthBinding>()

    @Volatile
    private var isAssetMappingLoaded = false

    private val _activeBindingFlow = MutableStateFlow(
        TenantAuthBinding(
            internalAppTenantId = TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID,
            packageName = "com.independent.examapps.andhrapradesh.appscgroup2.en",
            appName = "APPSC Group 2",
            shortName = "APPSC Group 2 (English)",
            medium = "English",
            languageCode = "en",
            firebaseAuthTenantId = TenantAuthBinding.DEFAULT_FIREBASE_TENANT_ID,
            firebaseAuthTenantDisplayName = TenantAuthBinding.DEFAULT_FIREBASE_TENANT_DISPLAY_NAME,
        )
    )
    val activeBindingFlow: StateFlow<TenantAuthBinding> = _activeBindingFlow.asStateFlow()

    /**
     * Loads the 575-tenant static auth mapping JSON from assets/tenant_auth_mapping.json.
     * Safe to invoke multiple times and from background/unit test threads.
     */
    fun ensureInitialized(context: Context?) {
        if (context == null) return
        if (!isAssetMappingLoaded) {
            synchronized(this) {
                if (!isAssetMappingLoaded) {
                    loadMappingFromAssets(context.applicationContext ?: context)
                    isAssetMappingLoaded = true
                }
            }
        }
        _activeBindingFlow.value = resolveActiveTenantBinding(context = context)
    }

    private fun loadMappingFromAssets(context: Context) {
        try {
            val files = context.assets.list("") ?: emptyArray()
            if (files.contains(MAPPING_ASSET_NAME)) {
                val json = context.assets.open(MAPPING_ASSET_NAME).bufferedReader().use { it.readText() }
                val type = object : TypeToken<List<TenantAuthBinding>>() {}.type
                val list: List<TenantAuthBinding> = gson.fromJson(json, type) ?: emptyList()
                list.forEach { rawBinding ->
                    val isProvisioned = rawBinding.internalAppTenantId == TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID ||
                        rawBinding.internalAppTenantId == TenantAuthBinding.AP_DSC_INTERNAL_TENANT_ID ||
                        rawBinding.identityPlatformProvisioned
                    val binding = rawBinding.copy(
                        firebaseProjectId = rawBinding.firebaseProjectId.ifBlank { TenantAuthBinding.DEFAULT_FIREBASE_PROJECT_ID },
                        isIdentityPlatformEnabled = true,
                        isTenantAuthEnabled = true,
                        identityPlatformProvisioned = isProvisioned,
                        firebaseAuthTenantDisplayName = rawBinding.firebaseAuthTenantDisplayName?.takeIf { it.isNotBlank() }
                            ?: if (rawBinding.internalAppTenantId == TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID) {
                                TenantAuthBinding.DEFAULT_FIREBASE_TENANT_DISPLAY_NAME
                            } else {
                                rawBinding.shortName
                            }
                    )
                    if (binding.internalAppTenantId.isNotBlank() && binding.firebaseAuthTenantId.isNotBlank()) {
                        bindingsByAppId[binding.internalAppTenantId.lowercase()] = binding
                        binding.legacyAppIds.forEach { legId ->
                            if (legId.isNotBlank()) {
                                bindingsByAppId[legId.lowercase()] = binding
                            }
                        }
                        if (binding.packageName.isNotBlank()) {
                            bindingsByPackage[binding.packageName.lowercase()] = binding
                        }
                    }
                }
                Log.d(TAG, "Loaded ${bindingsByAppId.size} tenant Firebase Auth mappings from assets")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed loading $MAPPING_ASSET_NAME: ${e.message}", e)
        }
    }

    fun resetForTests(context: Context? = null) {
        adminOverridesByAppId.clear()
        bindingsByAppId.clear()
        bindingsByPackage.clear()
        isAssetMappingLoaded = false
        if (context != null) {
            ensureInitialized(context)
        }
    }

    /**
     * Derives a deterministic, Identity Platform compatible tenant ID (<=64 chars, [a-z0-9-])
     * matching the generator used for app/src/main/assets/tenant_auth_mapping.json.
     */
    fun deriveDeterministicFirebaseTenantId(internalAppTenantId: String): String {
        val cleanInput = internalAppTenantId.trim().lowercase()
        if (
            (cleanInput.isBlank()) ||
            (cleanInput == "appsc-group2") ||
            (cleanInput == "tenant_default") ||
            (cleanInput == TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID)
        ) {
            return TenantAuthBinding.DEFAULT_FIREBASE_TENANT_ID
        }
        if (cleanInput == "ap-dsc" || cleanInput == TenantAuthBinding.AP_DSC_INTERNAL_TENANT_ID || cleanInput == TenantAuthBinding.AP_DSC_EN_INTERNAL_TENANT_ID) {
            return TenantAuthBinding.AP_DSC_FIREBASE_TENANT_ID
        }
        val base = cleanInput.replace(Regex("[^a-z0-9-]"), "-").trim('-')
        val candidate = "tn-$base"
        if (candidate.length <= 64) {
            return candidate
        }
        val sha1Hex = MessageDigest.getInstance("SHA-1")
            .digest(cleanInput.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(6)
        return "${candidate.take(57).trimEnd('-')}-$sha1Hex"
    }

    private fun buildDefaultBinding(
        internalAppId: String,
        packageName: String = "",
        appName: String = "",
        medium: String = "English",
        languageCode: String = "en"
    ): TenantAuthBinding {
        val normalizedId = normalizeInternalAppId(internalAppId)
        val matchedApp = SampleData.appsListState.find { it.id.equals(normalizedId, ignoreCase = true) }
        val isRegistered = matchedApp != null
        return TenantAuthBinding(
            internalAppTenantId = normalizedId,
            packageName = packageName.ifBlank { matchedApp?.packageName.orEmpty() },
            appName = appName.ifBlank { matchedApp?.name ?: normalizedId },
            shortName = matchedApp?.shortName ?: appName,
            medium = medium.ifBlank { matchedApp?.medium ?: "English" },
            languageCode = languageCode.ifBlank { matchedApp?.languageCode ?: "en" },
            firebaseAuthTenantId = matchedApp?.firebaseAuthTenantId?.takeIf { it.isNotBlank() }
                ?: deriveDeterministicFirebaseTenantId(normalizedId),
            isIdentityPlatformEnabled = isRegistered,
            isTenantAuthEnabled = isRegistered
        )
    }

    fun normalizeInternalAppId(rawAppId: String?): String {
        val candidate = rawAppId?.trim().orEmpty()
        return when {
            candidate.isBlank() || candidate == "tenant_default" || candidate == "com.aistudio.syllabus.groups" -> {
                val resolvedPkg = resolveBuildPackageName()
                val byPkg = SampleData.appsListState.find { it.packageName.equals(resolvedPkg, ignoreCase = true) }
                byPkg?.id ?: TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID
            }
            candidate.equals("appsc-group2", ignoreCase = true) ||
                candidate.equals("appsc_group2", ignoreCase = true) ||
                candidate.equals("appsc_group_2", ignoreCase = true) ||
                candidate.equals("andhra-pradesh-appsc-group-2-en", ignoreCase = true) ||
                candidate.equals("andhra-pradesh-appsc-group-2-te", ignoreCase = true) ->
                TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID
            candidate == "ap-dsc" || candidate == "andhra-pradesh-ap-dsc-en" || candidate == "andhra-pradesh-ap-dsc-te" ->
                "andhra-pradesh-ap-dsc"
            candidate == "appsc-group1" || candidate == "andhra-pradesh-appsc-group-1-en" || candidate == "andhra-pradesh-appsc-group-1-te" ->
                "andhra-pradesh-appsc-group-1"
            candidate == "ap-tet" || candidate == "andhra-pradesh-ap-tet-en" || candidate == "andhra-pradesh-ap-tet-te" ->
                "andhra-pradesh-ap-tet"
            else -> {
                val stripped = candidate
                    .removeSuffix("-en").removeSuffix("-te").removeSuffix("-hi")
                    .removeSuffix("-ta").removeSuffix("-kn").removeSuffix("-ml")
                    .removeSuffix("-mr").removeSuffix("-bn").removeSuffix("-or")
                    .removeSuffix("-gu").removeSuffix("-as").removeSuffix("-pa")
                    .removeSuffix("-mni")
                if (stripped != candidate && (bindingsByAppId.containsKey(stripped.lowercase()) || SampleData.appsListState.any { it.id.equals(stripped, ignoreCase = true) })) {
                    stripped
                } else {
                    candidate
                }
            }
        }
    }

    private fun resolveBuildPackageName(): String {
        return try {
            BuildConfig.APPLICATION_ID
        } catch (_: Exception) {
            ""
        }
    }

    /**
     * Resolves the active [TenantAuthBinding] for the running tenant flavor or selected app context.
     */
    fun resolveActiveTenantBinding(
        appIdOverride: String? = null,
        context: Context? = null
    ): TenantAuthBinding {
        if (context != null && !isAssetMappingLoaded) {
            ensureInitialized(context)
        }

        val buildTenantId = try { BuildConfig.TENANT_ID } catch (_: Exception) { "" }
        val buildAppId = try { BuildConfig.APP_ID } catch (_: Exception) { "" }
        val buildPkg = resolveBuildPackageName()
        val sampleAppId = try { SampleData.currentActiveAppId.value } catch (_: Exception) { "" }

        val targetInternalId = when {
            !appIdOverride.isNullOrBlank() -> normalizeInternalAppId(appIdOverride)
            sampleAppId.isNotBlank() && sampleAppId != "appsc-group2" && sampleAppId != "tenant_default" ->
                normalizeInternalAppId(sampleAppId)
            buildTenantId.isNotBlank() && buildTenantId != "tenant_default" ->
                normalizeInternalAppId(buildTenantId)
            buildAppId.isNotBlank() && buildAppId != "com.aistudio.syllabus.groups" && buildAppId != "appsc-group2" ->
                normalizeInternalAppId(buildAppId)
            buildPkg.isNotBlank() && bindingsByPackage.containsKey(buildPkg.lowercase()) ->
                bindingsByPackage[buildPkg.lowercase()]!!.internalAppTenantId
            else -> {
                val appMatch = SampleData.appsListState.find {
                    it.packageName.equals(buildPkg, ignoreCase = true)
                }
                appMatch?.id ?: TenantAuthBinding.DEFAULT_INTERNAL_TENANT_ID
            }
        }

        val binding = resolveBindingForAppId(targetInternalId)
        _activeBindingFlow.value = binding
        return binding
    }

    fun resolveBindingForAppId(internalAppId: String): TenantAuthBinding {
        val normalizedId = normalizeInternalAppId(internalAppId)
        val key = normalizedId.lowercase()
        adminOverridesByAppId[key]?.let { return it }
        bindingsByAppId[key]?.let { assetBinding ->
            val liveApp = SampleData.appsListState.find { it.id.equals(normalizedId, ignoreCase = true) }
            val customTenant = liveApp?.firebaseAuthTenantId?.takeIf { it.isNotBlank() }
            val isStaleOverrideForProvisioned = assetBinding.identityPlatformProvisioned &&
                customTenant != null &&
                customTenant != assetBinding.firebaseAuthTenantId
            return if (customTenant != null && !isStaleOverrideForProvisioned && customTenant != assetBinding.firebaseAuthTenantId) {
                assetBinding.copy(firebaseAuthTenantId = customTenant, appName = liveApp.name, packageName = liveApp.packageName)
            } else if (liveApp != null) {
                assetBinding.copy(appName = liveApp.name.ifBlank { assetBinding.appName }, packageName = liveApp.packageName.ifBlank { assetBinding.packageName })
            } else {
                assetBinding
            }
        }
        return buildDefaultBinding(normalizedId)
    }

    fun resolveBindingForAppModel(app: AppTenantModel): TenantAuthBinding {
        val base = resolveBindingForAppId(app.id)
        val candidateTenant = app.firebaseAuthTenantId.takeIf { it.isNotBlank() }
        val customTenant = if (base.identityPlatformProvisioned && !adminOverridesByAppId.containsKey(base.internalAppTenantId.lowercase())) {
            base.firebaseAuthTenantId
        } else {
            candidateTenant ?: base.firebaseAuthTenantId
        }
        return base.copy(
            packageName = app.packageName.ifBlank { base.packageName },
            appName = app.name.ifBlank { base.appName },
            shortName = app.shortName.ifBlank { base.shortName },
            medium = app.medium.ifBlank { base.medium },
            languageCode = app.languageCode.ifBlank { base.languageCode },
            firebaseAuthTenantId = customTenant
        )
    }

    fun getAllBindings(): List<TenantAuthBinding> {
        return bindingsByAppId.values.sortedBy { it.internalAppTenantId }
    }

    fun updateAdminOverride(binding: TenantAuthBinding, isRemoteSync: Boolean = false) {
        if (binding.internalAppTenantId.isBlank() || binding.firebaseAuthTenantId.isBlank()) return
        val key = binding.internalAppTenantId.lowercase()
        val existingBinding = bindingsByAppId[key]
        if (existingBinding?.identityPlatformProvisioned == true &&
            (binding.firebaseAuthTenantId.startsWith("tn-") ||
                (isRemoteSync && binding.firebaseAuthTenantId != existingBinding.firebaseAuthTenantId))
        ) {
            Log.w(
                TAG,
                "Ignoring stale override '${binding.firebaseAuthTenantId}' for provisioned app '$key' (keeping '${existingBinding.firebaseAuthTenantId}')"
            )
            return
        }
        val normalizedBinding = if (existingBinding?.identityPlatformProvisioned == true) {
            binding.copy(
                firebaseAuthTenantDisplayName = binding.firebaseAuthTenantDisplayName
                    ?.takeIf { it.isNotBlank() } ?: existingBinding.firebaseAuthTenantDisplayName,
                identityPlatformProvisioned = true,
                isIdentityPlatformEnabled = true
            )
        } else {
            binding
        }
        adminOverridesByAppId[key] = normalizedBinding
        bindingsByAppId[key] = normalizedBinding
        if (normalizedBinding.packageName.isNotBlank()) {
            bindingsByPackage[normalizedBinding.packageName.lowercase()] = normalizedBinding
        }
        val idx = SampleData.appsListState.indexOfFirst { it.id.equals(normalizedBinding.internalAppTenantId, ignoreCase = true) }
        if (idx != -1) {
            val current = SampleData.appsListState[idx]
            if (current.firebaseAuthTenantId != normalizedBinding.firebaseAuthTenantId) {
                SampleData.appsListState[idx] = current.copy(firebaseAuthTenantId = normalizedBinding.firebaseAuthTenantId)
            }
        }
        if (_activeBindingFlow.value.internalAppTenantId.equals(normalizedBinding.internalAppTenantId, ignoreCase = true)) {
            _activeBindingFlow.value = normalizedBinding
        }
    }

    /**
     * Strictly applies the active tenant ID to FirebaseAuth before any authentication operation.
     * Guarantees [FirebaseAuth.getTenantId] is non-null and matches the app's mapped tenant.
     */
    fun configureAuthForTenant(
        auth: FirebaseAuth = FirebaseSyncManager.auth,
        appIdOverride: String? = null,
        context: Context? = null
    ): TenantAuthBinding = synchronized(authLock) {
        if (context != null) {
            try {
                if (com.google.firebase.FirebaseApp.getApps(context).isEmpty()) {
                    com.google.firebase.FirebaseApp.initializeApp(context)
                }
            } catch (e: Exception) {
                Log.w(TAG, "FirebaseApp ensure check note: ${e.message}")
            }
        }
        val binding = resolveActiveTenantBinding(appIdOverride = appIdOverride, context = context)
        if (!binding.isIdentityPlatformEnabled || !binding.isTenantAuthEnabled) {
            throw IllegalStateException(
                "Authentication is disabled for app '${binding.internalAppTenantId}' because its Firebase app is not registered."
            )
        }
        require(binding.firebaseAuthTenantId.isNotBlank()) {
            "Refusing authentication: empty firebaseAuthTenantId for app '${binding.internalAppTenantId}'"
        }
        auth.setTenantId(binding.firebaseAuthTenantId)
        if (auth.tenantId != binding.firebaseAuthTenantId) {
            throw IllegalStateException(
                "Failed to enforce FirebaseAuth tenantId '${binding.firebaseAuthTenantId}' (actual='${auth.tenantId}')"
            )
        }
        binding
    }

    /**
     * Validates that an authenticated [FirebaseUser] actually belongs to [expectedBinding]'s tenant
     * and was NOT authenticated against the shared parent project or another app's tenant.
     */
    fun verifyAuthenticatedUserTenant(
        user: FirebaseUser?,
        expectedBinding: TenantAuthBinding = resolveActiveTenantBinding()
    ): TenantAuthValidationResult {
        if (user == null) {
            return TenantAuthValidationResult.Unauthenticated
        }
        return verifyTenantValues(
            uid = user.uid,
            isAnonymous = user.isAnonymous,
            actualTenantId = user.tenantId,
            expectedBinding = expectedBinding
        )
    }

    /**
     * Pure validation of tenantId claim values against [expectedBinding].
     * Rejects unauthenticated/anonymous sessions, unscoped parent-project users (tenantId == null),
     * and cross-tenant users whose tenantId differs from [expectedBinding.firebaseAuthTenantId].
     */
    fun verifyTenantValues(
        uid: String?,
        isAnonymous: Boolean,
        actualTenantId: String?,
        expectedBinding: TenantAuthBinding = resolveActiveTenantBinding()
    ): TenantAuthValidationResult {
        if (uid.isNullOrBlank() || isAnonymous) {
            return TenantAuthValidationResult.Unauthenticated
        }
        if (actualTenantId.isNullOrBlank()) {
            return TenantAuthValidationResult.TenantMismatch(
                expectedTenantId = expectedBinding.firebaseAuthTenantId,
                actualTenantId = actualTenantId,
                internalAppTenantId = expectedBinding.internalAppTenantId,
                reason = "Authenticated user has no tenantId (parent-project shared session is prohibited)."
            )
        }
        if (actualTenantId != expectedBinding.firebaseAuthTenantId) {
            return TenantAuthValidationResult.TenantMismatch(
                expectedTenantId = expectedBinding.firebaseAuthTenantId,
                actualTenantId = actualTenantId,
                internalAppTenantId = expectedBinding.internalAppTenantId,
                reason = "Cross-tenant session rejected: expected '${expectedBinding.firebaseAuthTenantId}' for '${expectedBinding.appName}', got '$actualTenantId'."
            )
        }
        return TenantAuthValidationResult.Valid(expectedBinding, uid)
    }

    /**
     * Checks ID token claims asynchronously to verify `firebase.tenant` equals [expectedBinding.firebaseAuthTenantId].
     */
    fun verifyIdTokenTenantClaim(
        user: FirebaseUser,
        expectedBinding: TenantAuthBinding = resolveActiveTenantBinding(),
        onResult: (Boolean, String?) -> Unit
    ) {
        val quickCheck = verifyAuthenticatedUserTenant(user, expectedBinding)
        if (quickCheck is TenantAuthValidationResult.TenantMismatch) {
            onResult(false, quickCheck.reason)
            return
        }
        try {
            user.getIdToken(false)
                .addOnSuccessListener { tokenResult ->
                    val firebaseClaim = tokenResult.claims["firebase"] as? Map<*, *>
                    val claimTenant = firebaseClaim?.get("tenant")?.toString()
                    if (claimTenant == expectedBinding.firebaseAuthTenantId &&
                        user.tenantId == expectedBinding.firebaseAuthTenantId
                    ) {
                        onResult(true, null)
                    } else {
                        onResult(
                            false,
                            "ID token tenant claim mismatch: expected '${expectedBinding.firebaseAuthTenantId}', got '${claimTenant.orEmpty()}'."
                        )
                    }
                }
                .addOnFailureListener { error ->
                    onResult(false, error.localizedMessage ?: "Unable to validate the Firebase tenant ID token.")
                }
        } catch (e: Exception) {
            onResult(false, e.localizedMessage ?: "Unable to validate the Firebase tenant ID token.")
        }
    }

    /**
     * Checks whether [user] is non-null, non-anonymous, and bound strictly to the expected active tenant.
     */
    fun isUserValidForActiveTenant(
        user: FirebaseUser?,
        appIdOverride: String? = null,
        context: Context? = null
    ): Boolean {
        val expected = resolveActiveTenantBinding(appIdOverride = appIdOverride, context = context)
        val authProjectId = FirebaseSyncManager.auth.app.options.projectId
        val expectedProjectId = expected.firebaseProjectId.ifBlank { authProjectId.orEmpty() }
        return expected.isIdentityPlatformEnabled &&
            expected.isTenantAuthEnabled &&
            (expectedProjectId.isBlank() || authProjectId == expectedProjectId) &&
            verifyAuthenticatedUserTenant(user, expected) is TenantAuthValidationResult.Valid
    }

    fun currentAccountIdentity(
        appIdOverride: String? = null,
        context: Context? = null
    ): com.example.model.TenantAccountIdentity? {
        val binding = resolveActiveTenantBinding(appIdOverride = appIdOverride, context = context)
        if (!binding.isIdentityPlatformEnabled || !binding.isTenantAuthEnabled) return null
        val auth = FirebaseSyncManager.auth
        val activeProjectId: String = try { auth.app.options.projectId.orEmpty() } catch (_: Exception) { "" }
        if (binding.firebaseProjectId.isNotBlank() && activeProjectId.isNotBlank() && activeProjectId != binding.firebaseProjectId) return null
        val user = auth.currentUser ?: return null
        val validation = verifyAuthenticatedUserTenant(user, binding)
        if (validation !is TenantAuthValidationResult.Valid) return null
        return com.example.model.TenantAccountIdentity(
            firebaseProjectId = binding.firebaseProjectId.ifBlank { activeProjectId },
            firebaseAuthTenantId = binding.firebaseAuthTenantId,
            appId = binding.internalAppTenantId,
            uid = validation.uid
        )
    }

    /**
     * Enforces tenant binding on the current FirebaseAuth session. If [auth.currentUser] belongs
     * to a null/mismatched tenant, signs it out immediately and leaves [auth.tenantId] configured
     * for [expectedBinding].
     */
    fun enforceActiveTenantSessionOrSignOut(
        auth: FirebaseAuth = FirebaseSyncManager.auth,
        context: Context? = null,
        appIdOverride: String? = null
    ): Boolean = synchronized(authLock) {
        if (context != null &&
            AdminFirebaseAuthManager.isActiveVerifiedSingleAdminUser(context, auth.currentUser)
        ) {
            return@synchronized true
        }
        val activeBinding = resolveActiveTenantBinding(appIdOverride = appIdOverride, context = context)
        if (!activeBinding.isIdentityPlatformEnabled || !activeBinding.isTenantAuthEnabled) {
            Log.e(TAG, "Authentication is disabled for unregistered app '${activeBinding.internalAppTenantId}'.")
            try {
                auth.signOut()
            } catch (e: Exception) {
                Log.w(TAG, "Error signing out unregistered app session: ${e.message}")
            }
            return@synchronized false
        }
        val binding = configureAuthForTenant(auth = auth, appIdOverride = appIdOverride, context = context)
        val expectedProjectId = binding.firebaseProjectId.ifBlank { auth.app.options.projectId.orEmpty() }
        if (expectedProjectId.isNotBlank() && auth.app.options.projectId != expectedProjectId) {
            Log.w(
                TAG,
                "Signing out session from Firebase project '${auth.app.options.projectId}' for app '${binding.internalAppTenantId}', expected '${binding.firebaseProjectId}'."
            )
            try {
                auth.signOut()
            } catch (e: Exception) {
                Log.w(TAG, "Error signing out mismatched project session: ${e.message}")
            }
            try {
                auth.setTenantId(binding.firebaseAuthTenantId)
            } catch (_: Exception) {}
            return@synchronized false
        }
        val user = auth.currentUser ?: return@synchronized false
        return@synchronized when (val result = verifyAuthenticatedUserTenant(user, binding)) {
            is TenantAuthValidationResult.Valid -> true
            is TenantAuthValidationResult.Unauthenticated -> false
            is TenantAuthValidationResult.TenantMismatch -> {
                Log.w(TAG, result.reason)
                try {
                    auth.signOut()
                } catch (e: Exception) {
                    Log.w(TAG, "Error signing out mismatched tenant session: ${e.message}")
                }
                // Re-apply tenantId cleanly after signOut
                try {
                    auth.setTenantId(binding.firebaseAuthTenantId)
                } catch (_: Exception) {}
                false
            }
        }
    }

    fun getScopedProfilePrefsName(internalAppTenantId: String): String {
        val safeTenant = normalizeInternalAppId(internalAppTenantId)
            .lowercase()
            .replace(Regex("[^a-z0-9._-]"), "_")
        return "user_profile_prefs_$safeTenant"
    }

    fun getScopedUserDocId(internalAppTenantId: String, uid: String): String {
        val safeTenant = normalizeInternalAppId(internalAppTenantId)
            .lowercase()
            .replace(Regex("[^a-z0-9._-]"), "_")
        return "${safeTenant}__$uid"
    }
}
