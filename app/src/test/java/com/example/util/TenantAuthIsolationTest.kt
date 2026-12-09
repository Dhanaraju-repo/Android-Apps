package com.example.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.AppApplication
import com.example.data.SampleData
import com.example.db.AppDatabase
import com.example.db.BookmarkEntity
import com.example.db.UserEntitlementEntity
import com.example.db.UserProgressEntity
import com.example.model.TenantAuthBinding
import com.example.model.TenantAuthValidationResult
import com.google.gson.Gson
import com.google.gson.JsonParser
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = AppApplication::class)
class TenantAuthIsolationTest {

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        TenantAuthManager.resetForTests(context)
        SampleData.initializeWithContext(context)
        TenantAuthManager.ensureInitialized(context)
    }

    @Test
    fun `apps_config and tenant_auth_mapping have 271 unified exam entries with 1-to-1 unique firebaseAuthTenantIds`() {
        val appsJson = context.assets.open("apps_config.json").bufferedReader().use { it.readText() }
        val mappingJson = context.assets.open("tenant_auth_mapping.json").bufferedReader().use { it.readText() }

        val appsArray = JsonParser.parseString(appsJson).asJsonArray
        val mappingArray = JsonParser.parseString(mappingJson).asJsonArray

        assertEquals("Expected 271 unified exam apps in apps_config.json", 271, appsArray.size())
        assertEquals("Expected 271 unified exam mappings in tenant_auth_mapping.json", 271, mappingArray.size())

        val appIds = mutableSetOf<String>()
        val firebaseTenantIds = mutableSetOf<String>()
        val firebaseProjectIds = mutableSetOf<String>()
        val mappingByAppId = mutableMapOf<String, String>()

        for (elem in mappingArray) {
            val obj = elem.asJsonObject
            val internalId = obj.get("internalAppTenantId").asString
            val fbTenantId = obj.get("firebaseAuthTenantId").asString
            val projectId = obj.get("firebaseProjectId").asString

            assertTrue("firebaseAuthTenantId must be non-blank", fbTenantId.isNotBlank())
            assertTrue("firebaseAuthTenantId <= 64 chars: $fbTenantId", fbTenantId.length <= 64)
            assertTrue(
                "firebaseAuthTenantId must match [A-Za-z0-9-]+: $fbTenantId",
                fbTenantId.matches(Regex("^[A-Za-z0-9-]+$"))
            )
            assertTrue("Duplicate internalAppTenantId: $internalId", appIds.add(internalId))
            assertTrue("Duplicate firebaseAuthTenantId: $fbTenantId", firebaseTenantIds.add(fbTenantId))
            mappingByAppId[internalId] = fbTenantId
        }

        for (elem in appsArray) {
            val id = elem.asJsonObject.get("id").asString
            assertTrue("Missing mapping for app ID $id", mappingByAppId.containsKey(id))
        }

        val tenantProjectBinding = TenantAuthManager.resolveBindingForAppId("telangana-tg-dsc")
        assertEquals("android-apps-001", tenantProjectBinding.firebaseProjectId)

        val unregisteredBinding = TenantAuthManager.resolveBindingForAppId("unregistered-mystery-exam")
        assertFalse("Apps without a registered Firebase config must fail closed", unregisteredBinding.isTenantAuthEnabled)
        assertFalse("Apps without a registered Firebase config must fail closed", unregisteredBinding.isIdentityPlatformEnabled)
    }

    @Test
    fun `priority targets resolve to exact expected tenant IDs and packages`() {
        val appscBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2")
        assertEquals("andhra-pradesh-appsc-group-2", appscBinding.internalAppTenantId)
        assertEquals("APPSC-Group-2-ll5o9", appscBinding.firebaseAuthTenantId)
        assertEquals("com.independent.examapps.andhrapradesh.appscgroup2", appscBinding.packageName)

        val dscBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-ap-dsc")
        assertEquals("andhra-pradesh-ap-dsc", dscBinding.internalAppTenantId)
        assertEquals("tn-andhra-pradesh-ap-dsc", dscBinding.firebaseAuthTenantId)
        assertEquals("com.independent.examapps.andhrapradesh.apdsc", dscBinding.packageName)

        assertNotEquals(appscBinding.firebaseAuthTenantId, dscBinding.firebaseAuthTenantId)
    }

    @Test
    fun `verifyTenantValues rejects parent project null tenant and cross-tenant tokens`() {
        val appscBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2")
        val dscBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-ap-dsc")

        // 1. Rejects unscoped parent-project session (tenantId == null)
        val nullTenantResult = TenantAuthManager.verifyTenantValues(
            uid = "uid_shared_parent",
            isAnonymous = false,
            actualTenantId = null,
            expectedBinding = appscBinding
        )
        assertTrue(nullTenantResult is TenantAuthValidationResult.TenantMismatch)

        // 2. Rejects user authenticated in AP DSC when checked against APPSC Group 2
        val crossTenantResult = TenantAuthManager.verifyTenantValues(
            uid = "uid_dsc_user",
            isAnonymous = false,
            actualTenantId = dscBinding.firebaseAuthTenantId,
            expectedBinding = appscBinding
        )
        assertTrue(crossTenantResult is TenantAuthValidationResult.TenantMismatch)
        val mismatch = crossTenantResult as TenantAuthValidationResult.TenantMismatch
        assertEquals(appscBinding.firebaseAuthTenantId, mismatch.expectedTenantId)
        assertEquals(dscBinding.firebaseAuthTenantId, mismatch.actualTenantId)

        // 3. Rejects anonymous user even with tenant
        val anonResult = TenantAuthManager.verifyTenantValues(
            uid = "uid_anon",
            isAnonymous = true,
            actualTenantId = appscBinding.firebaseAuthTenantId,
            expectedBinding = appscBinding
        )
        assertTrue(anonResult is TenantAuthValidationResult.Unauthenticated)

        // 4. Accepts matching tenant user
        val validResult = TenantAuthManager.verifyTenantValues(
            uid = "uid_valid_appsc",
            isAnonymous = false,
            actualTenantId = appscBinding.firebaseAuthTenantId,
            expectedBinding = appscBinding
        )
        assertTrue(validResult is TenantAuthValidationResult.Valid)
        assertEquals("uid_valid_appsc", (validResult as TenantAuthValidationResult.Valid).uid)
    }

    @Test
    fun `same email registered in two tenants stays strictly isolated in directory and subscriptions`() {
        val email = "candidate_isolation_test@example.com"
        val appscId = "andhra-pradesh-appsc-group-2"
        val dscId = "andhra-pradesh-ap-dsc"
        val now = System.currentTimeMillis()

        SampleData.ensureAdminUser(
            com.example.model.AdminUserModel(
                id = "uid_appsc_test_1",
                appId = appscId,
                name = "Candidate APPSC",
                email = email,
                phone = "",
                registeredAt = now,
                lastActiveAt = now,
                isPremium = false,
                subscriptionPlan = null,
                status = com.example.model.UserAccountStatus.ACTIVE,
                totalMcqsAttempted = 0,
                totalMockTestsAttempted = 0,
                averageAccuracy = 0.0
            )
        )
        SampleData.ensureAdminUser(
            com.example.model.AdminUserModel(
                id = "uid_dsc_test_1",
                appId = dscId,
                name = "Candidate DSC",
                email = email,
                phone = "",
                registeredAt = now,
                lastActiveAt = now,
                isPremium = false,
                subscriptionPlan = null,
                status = com.example.model.UserAccountStatus.ACTIVE,
                totalMcqsAttempted = 0,
                totalMockTestsAttempted = 0,
                averageAccuracy = 0.0
            )
        )

        val appscUserBefore = SampleData.findUserByGmail(email, appscId)
        val dscUserBefore = SampleData.findUserByGmail(email, dscId)
        assertNotNull(appscUserBefore)
        assertNotNull(dscUserBefore)
        assertFalse(appscUserBefore!!.isPremium)
        assertFalse(dscUserBefore!!.isPremium)

        // Upgrade ONLY AP DSC subscription for this email
        SampleData.assignOrUpdateUserSubscription(
            userId = dscUserBefore.id,
            userEmail = email,
            planTitle = "AP DSC Annual Pro",
            durationDays = 365,
            adminEmail = "admin@example.com",
            action = "ASSIGN",
            appId = dscId
        )

        val appscUserAfter = SampleData.findUserByGmail(email, appscId)!!
        val dscUserAfter = SampleData.findUserByGmail(email, dscId)!!

        assertTrue("AP DSC user should be subscribed", dscUserAfter.isPremium && dscUserAfter.isSubscriptionActive())
        assertFalse("APPSC user must remain unsubscribed (isolated per tenant)", appscUserAfter.isPremium)
        assertNull("Unregistered tenant must return null", SampleData.findUserByGmail(email, "nonexistent-tenant-id"))
    }

    @Test
    fun `dynamic branding differs cleanly between APPSC Group 2 and AP DSC without leakage`() {
        val appscId = "andhra-pradesh-appsc-group-2"
        val dscId = "andhra-pradesh-ap-dsc"

        SampleData.setActiveApp(dscId)
        val dscTopBar = SampleData.getTopBarConfigForApp(dscId)
        val dscLogin = SampleData.getLoginHeaderConfigForApp(dscId)
        val dscLegalDocs = SampleData.getDefaultLegalDocs()

        assertTrue("Expected AP DSC topbar title to contain AP DSC, was ${dscTopBar.title}", dscTopBar.title.contains("AP DSC", ignoreCase = true))
        assertFalse("AP DSC topbar must not leak APPSC Group 2", dscTopBar.title.contains("APPSC", ignoreCase = true))
        assertTrue("AP DSC login card must reference AP DSC", dscLogin.cardTitle.contains("AP DSC", ignoreCase = true))
        assertFalse("AP DSC login card must not leak APPSC", dscLogin.cardTitle.contains("APPSC", ignoreCase = true))
        assertTrue(
            "AP DSC legal docs must brand as AP DSC",
            dscLegalDocs.any { it.content.contains("AP DSC") && !it.content.contains("APPSC Group-2") }
        )

        SampleData.setActiveApp(appscId)
        val appscTopBar = SampleData.getTopBarConfigForApp(appscId)
        assertTrue("Expected APPSC Group 2 topbar title, was ${appscTopBar.title}", appscTopBar.title.contains("APPSC Group 2", ignoreCase = true))
    }

    @Test
    fun `scoped preferences and user document IDs do not collide across tenants`() {
        val appscPrefs = TenantAuthManager.getScopedProfilePrefsName("andhra-pradesh-appsc-group-2")
        val dscPrefs = TenantAuthManager.getScopedProfilePrefsName("andhra-pradesh-ap-dsc")
        assertNotEquals(appscPrefs, dscPrefs)

        val uid = "same_uid_123"
        val appscDocId = TenantAuthManager.getScopedUserDocId("andhra-pradesh-appsc-group-2", uid)
        val dscDocId = TenantAuthManager.getScopedUserDocId("andhra-pradesh-ap-dsc", uid)
        assertNotEquals(appscDocId, dscDocId)
        assertEquals("andhra-pradesh-appsc-group-2__same_uid_123", appscDocId)
        assertEquals("andhra-pradesh-ap-dsc__same_uid_123", dscDocId)
    }

    @Test
    fun `account scope cleanup removes user cache but preserves verified entitlements`() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            database.userProgressDao().upsertProgress(UserProgressEntity(appId = "andhra-pradesh-appsc-group-2"))
            database.bookmarkDao().insertBookmark(
                BookmarkEntity(
                    id = "question-1",
                    appId = "andhra-pradesh-appsc-group-2",
                    subjectId = "subject-1",
                    questionText = "Question",
                    optionA = "A",
                    optionB = "B",
                    optionC = "C",
                    optionD = "D",
                    correctOption = "A"
                )
            )
            database.userEntitlementDao().insertEntitlement(
                UserEntitlementEntity(
                    transactionId = "verified-payment-1",
                    appId = "andhra-pradesh-appsc-group-2",
                    userId = "uid-1",
                    firebaseProjectId = "project-1",
                    firebaseAuthTenantId = "tenant-1",
                    planTitle = "Annual"
                )
            )

            TenantLocalDataIsolation.clearUserScopedData(database)

            assertNull(database.userProgressDao().getUserProgressDirect("andhra-pradesh-appsc-group-2"))
            assertEquals(0, database.bookmarkDao().getBookmarkCount("andhra-pradesh-appsc-group-2"))
            assertNotNull(database.userEntitlementDao().getEntitlementByTransactionId("verified-payment-1"))
        } finally {
            database.close()
        }
    }

    @Test
    fun `loadAppsConfigJson preserves console tenant IDs for target apps and leaves others untouched`() {
        SampleData.loadAppsConfigJson(context)
        val appscModel = SampleData.appsListState.find { it.id == "andhra-pradesh-appsc-group-2" }
        val dscModel = SampleData.appsListState.find { it.id == "andhra-pradesh-ap-dsc" }
        val otherModel = SampleData.appsListState.find { it.id == "andhra-pradesh-ap-tet" }

        assertNotNull(appscModel)
        assertNotNull(dscModel)
        assertNotNull(otherModel)

        assertEquals("APPSC-Group-2-ll5o9", appscModel!!.firebaseAuthTenantId)
        assertEquals("tn-andhra-pradesh-ap-dsc", dscModel!!.firebaseAuthTenantId)
        assertEquals("tn-andhra-pradesh-ap-tet", otherModel!!.firebaseAuthTenantId)
    }

    @Test
    fun `stale derived or obsolete live app entries never overwrite provisioned Identity Platform tenant IDs`() {
        val dscIdx = SampleData.appsListState.indexOfFirst { it.id == "andhra-pradesh-ap-dsc" }
        val appscIdx = SampleData.appsListState.indexOfFirst { it.id == "andhra-pradesh-appsc-group-2" }
        assertTrue(dscIdx >= 0)
        assertTrue(appscIdx >= 0)
        val originalDsc = SampleData.appsListState[dscIdx]
        val originalAppsc = SampleData.appsListState[appscIdx]
        try {
            SampleData.appsListState[dscIdx] = originalDsc.copy(firebaseAuthTenantId = "tn-andhra-pradesh-ap-dsc")
            SampleData.appsListState[appscIdx] = originalAppsc.copy(firebaseAuthTenantId = "obsolete-deleted-tenant-id")
            assertEquals("tn-andhra-pradesh-ap-dsc", TenantAuthManager.resolveBindingForAppId("andhra-pradesh-ap-dsc").firebaseAuthTenantId)
            assertEquals("APPSC-Group-2-ll5o9", TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2").firebaseAuthTenantId)
        } finally {
            SampleData.appsListState[dscIdx] = originalDsc
            SampleData.appsListState[appscIdx] = originalAppsc
        }
    }

    @Test
    fun `getTenantAuth enforces active tenantId for each of the two apps`() {
        val appscAuth = FirebaseSyncManager.getTenantAuth("andhra-pradesh-appsc-group-2", context)
        assertEquals("APPSC-Group-2-ll5o9", appscAuth.tenantId)

        val dscAuth = FirebaseSyncManager.getTenantAuth("andhra-pradesh-ap-dsc", context)
        assertEquals("tn-andhra-pradesh-ap-dsc", dscAuth.tenantId)
    }

    @Test
    fun `switching active apps keeps selected branding and Firebase auth tenant aligned`() {
        val tenants = listOf(
            "andhra-pradesh-appsc-group-2" to "APPSC-Group-2-ll5o9",
            "andhra-pradesh-ap-dsc" to "tn-andhra-pradesh-ap-dsc"
        )

        tenants.forEach { (appId, expectedFirebaseTenantId) ->
            SampleData.setActiveApp(appId, preserveAdminSession = false)

            val activeBinding = TenantAuthManager.resolveActiveTenantBinding(context = context)
            val auth = FirebaseSyncManager.getTenantAuth(appId, context)

            assertEquals(appId, SampleData.currentActiveAppId.value)
            assertEquals(appId, activeBinding.internalAppTenantId)
            assertEquals(expectedFirebaseTenantId, activeBinding.firebaseAuthTenantId)
            assertEquals(expectedFirebaseTenantId, auth.tenantId)
            assertTrue(SampleData.getActiveAppDisplayName().isNotBlank())
        }
    }

    @Test
    fun `logout resets session state, subscription flags, and scoped preferences`() {
        SampleData.setActiveApp("andhra-pradesh-ap-dsc")
        SampleData.sampleUserProfile = SampleData.sampleUserProfile.copy(
            name = "Test Candidate",
            email = "candidate@example.com",
            targetAppId = "andhra-pradesh-ap-dsc",
            isLoggedIn = true,
            isProSubscribed = true,
            proPlanName = "AP DSC Annual Pro"
        )
        assertTrue(SampleData.sampleUserProfile.isLoggedIn)

        SampleData.logout()

        assertFalse(SampleData.sampleUserProfile.isLoggedIn)
        assertFalse(SampleData.sampleUserProfile.isProSubscribed)
        assertEquals("", SampleData.sampleUserProfile.email)
        assertEquals("tn-andhra-pradesh-ap-dsc", FirebaseSyncManager.auth.tenantId)
    }

    @Test
    fun `updateAdminOverride rejects stale derived or remote obsolete Firestore overrides for provisioned target apps`() {
        val staleAppsc = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2")
            .copy(firebaseAuthTenantId = "tn-andhra-pradesh-appsc-group-2", identityPlatformProvisioned = false)
        val obsoleteRemoteAppsc = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2")
            .copy(firebaseAuthTenantId = "obsolete-deleted-tenant-id", identityPlatformProvisioned = true)
        val staleDsc = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-ap-dsc")
            .copy(firebaseAuthTenantId = "tn-andhra-pradesh-ap-dsc", identityPlatformProvisioned = false)

        TenantAuthManager.updateAdminOverride(staleAppsc)
        TenantAuthManager.updateAdminOverride(obsoleteRemoteAppsc, isRemoteSync = true)
        TenantAuthManager.updateAdminOverride(staleDsc)

        assertEquals(
            "APPSC-Group-2-ll5o9",
            TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2").firebaseAuthTenantId
        )
        assertEquals(
            "tn-andhra-pradesh-ap-dsc",
            TenantAuthManager.resolveBindingForAppId("andhra-pradesh-ap-dsc").firebaseAuthTenantId
        )
    }

    @Test
    fun `repeated tenant auth configuration switches maintain isolation cleanly`() {
        val dscBinding = TenantAuthManager.configureAuthForTenant(
            auth = FirebaseSyncManager.auth,
            appIdOverride = "andhra-pradesh-ap-dsc",
            context = context
        )
        assertEquals("tn-andhra-pradesh-ap-dsc", dscBinding.firebaseAuthTenantId)
        assertEquals("tn-andhra-pradesh-ap-dsc", FirebaseSyncManager.auth.tenantId)

        val appscBinding = TenantAuthManager.configureAuthForTenant(
            auth = FirebaseSyncManager.auth,
            appIdOverride = "andhra-pradesh-appsc-group-2",
            context = context
        )
        assertEquals("APPSC-Group-2-ll5o9", appscBinding.firebaseAuthTenantId)
        assertEquals("APPSC-Group-2", appscBinding.firebaseAuthTenantDisplayName)
        assertEquals("APPSC-Group-2-ll5o9", FirebaseSyncManager.auth.tenantId)
    }

    @Test
    fun `legacy language suffixed app IDs resolve seamlessly to unified parent binding`() {
        val legacyEnBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2-en")
        val legacyTeBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2-te")
        val unifiedBinding = TenantAuthManager.resolveBindingForAppId("andhra-pradesh-appsc-group-2")

        assertEquals(unifiedBinding.firebaseAuthTenantId, legacyEnBinding.firebaseAuthTenantId)
        assertEquals(unifiedBinding.firebaseAuthTenantId, legacyTeBinding.firebaseAuthTenantId)
        assertEquals("APPSC-Group-2-ll5o9", unifiedBinding.firebaseAuthTenantId)
    }
}
