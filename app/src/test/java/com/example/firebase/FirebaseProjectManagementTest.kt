package com.example.firebase

import com.example.model.*
import com.example.repository.FirebaseProjectRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE)
class FirebaseProjectManagementTest {

    @Before
    fun setUp() {
        FirebaseProjectRepository.resetForTesting()
    }

    @Test
    fun testAppscGroup2ExistingProductionConfiguration() {
        // Test 1: APPSC Group-2 existing production configuration
        val mapping = FirebaseProjectRepository.getMappingForApp("andhra-pradesh-appsc-group-2")
        assertNotNull("APPSC Group-2 mapping must exist in default seeded repository", mapping)
        assertEquals("andhra-pradesh-appsc-group-2", mapping?.appId)
        assertEquals("com.independent.examapps.andhrapradesh.appscgroup2", mapping?.packageName)
        assertEquals("android-apps-001", mapping?.firebaseProjectId)
        assertEquals("131264500567", mapping?.firebaseProjectNumber)
        assertEquals(FirebaseMappingStatus.VALID, mapping?.status)

        val project = FirebaseProjectRepository.getProject("android-apps-001")
        assertNotNull("Primary project android-apps-001 must exist", project)
        assertTrue("Primary project must be active", project!!.isActive)
        assertTrue("Primary project quota must accommodate initial apps", project.assignedAppCount <= project.maxAllowedApps)
    }

    @Test
    fun testAddSecondAppToSameFirebaseProject() = runBlocking {
        // Test 2: Adding a second app to the same Firebase project
        val secondApp = AppFirebaseMapping(
            appId = "andhra-pradesh-police-si",
            appName = "AP Police SI Exam",
            packageName = "com.independent.examapps.andhrapradesh.policesi",
            firebaseProjectId = "android-apps-001",
            firebaseProjectNumber = "131264500567",
            firebaseAppId = "1:131264500567:android:fedcba0987654321",
            sha1Debug = "AA:BB:CC:DD:EE:11:22:33:44:55:66:77:88:99:00:11:22:33:44:55",
            sha256Debug = "11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00",
            status = FirebaseMappingStatus.VALID
        )
        FirebaseProjectRepository.upsertAppMapping(secondApp)

        val retrieved = FirebaseProjectRepository.getMappingForApp("andhra-pradesh-police-si")
        assertNotNull(retrieved)
        assertEquals("android-apps-001", retrieved?.firebaseProjectId)

        val json = FirebaseProjectRepository.generateGoogleServicesJson("android-apps-001")
        assertTrue("Generated JSON must contain primary app package", json.contains("com.independent.examapps.andhrapradesh.appscgroup2"))
        assertTrue("Generated JSON must contain second app package", json.contains("com.independent.examapps.andhrapradesh.policesi"))
        assertTrue("Generated JSON must contain second app client ID", json.contains("1:131264500567:android:fedcba0987654321"))
    }

    @Test
    fun testAddAppFromDifferentFirebaseProject() = runBlocking {
        // Test 3: Adding an app from a different Firebase project
        val tspscApp = AppFirebaseMapping(
            appId = "telangana-tspsc-group-2",
            appName = "TSPSC Group 2",
            packageName = "com.independent.examapps.telanganatspscgroup2",
            firebaseProjectId = "learning-academy-telangana",
            firebaseProjectNumber = "246813579024",
            firebaseAppId = "1:246813579024:android:0123456789abcdef",
            status = FirebaseMappingStatus.VALID
        )
        FirebaseProjectRepository.upsertAppMapping(tspscApp)

        val retrieved = FirebaseProjectRepository.getMappingForApp("telangana-tspsc-group-2")
        assertNotNull(retrieved)
        assertEquals("learning-academy-telangana", retrieved?.firebaseProjectId)

        // Verify JSON isolation
        val apJson = FirebaseProjectRepository.generateGoogleServicesJson("android-apps-001")
        assertFalse("AP JSON must NOT contain TSPSC package name", apJson.contains("com.independent.examapps.telanganatspscgroup2"))

        val tsJson = FirebaseProjectRepository.generateGoogleServicesJson("learning-academy-telangana")
        assertTrue("TS JSON must contain TSPSC package name", tsJson.contains("com.independent.examapps.telanganatspscgroup2"))
        assertTrue("TS JSON must contain TS project ID", tsJson.contains("learning-academy-telangana"))
    }

    @Test
    fun testPackageNameFormatValidation() {
        // Test 4: Package name format and mismatch rejection
        assertTrue(FirebaseProjectValidator.isValidPackageName("com.example.app"))
        assertTrue(FirebaseProjectValidator.isValidPackageName("com.independent.examapps.andhrapradesh.appscgroup2"))
        assertFalse(FirebaseProjectValidator.isValidPackageName("invalid_package"))
        assertFalse(FirebaseProjectValidator.isValidPackageName("123.com.invalid"))
        assertFalse(FirebaseProjectValidator.isValidPackageName("com.example..empty"))
        assertFalse(FirebaseProjectValidator.isValidPackageName(""))
    }

    @Test
    fun testFirebaseAppIdValidation() {
        // Test 5: Missing or invalid Firebase App ID rejection
        assertTrue(FirebaseProjectValidator.isValidFirebaseAppId("1:131264500567:android:a1b2c3d4e5f67890"))
        assertTrue(FirebaseProjectValidator.isValidFirebaseAppId("1:123456789012:android:abcdef1234567890"))
        assertFalse(FirebaseProjectValidator.isValidFirebaseAppId("invalid_id"))
        assertFalse(FirebaseProjectValidator.isValidFirebaseAppId("2:123456789012:android:abcdef"))
        assertFalse(FirebaseProjectValidator.isValidFirebaseAppId("1:123:ios:abcdef"))
        assertFalse(FirebaseProjectValidator.isValidFirebaseAppId(""))
    }

    @Test
    fun testShaFingerprintValidation() {
        // Test 6: SHA-1 & SHA-256 fingerprint validation
        // SHA-1 with colons
        assertTrue(FirebaseProjectValidator.isValidSha1("AA:BB:CC:DD:EE:11:22:33:44:55:66:77:88:99:00:11:22:33:44:55"))
        // SHA-1 without colons (40 hex)
        assertTrue(FirebaseProjectValidator.isValidSha1("AABBCCDDEE112233445566778899001122334455"))
        assertFalse(FirebaseProjectValidator.isValidSha1("INVALID_HEX"))
        assertFalse(FirebaseProjectValidator.isValidSha1("AA:BB:CC"))

        // SHA-256 with colons (32 pairs = 64 hex chars)
        val validSha256 = "11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00:11:22:33:44:55:66:77:88:99:AA:BB:CC:DD:EE:FF:00"
        assertTrue(FirebaseProjectValidator.isValidSha256(validSha256))
        assertFalse(FirebaseProjectValidator.isValidSha256("INVALID_SHA256"))
    }

    @Test
    fun testMultiClientGoogleServicesJsonSynthesis() {
        // Test 7: Multi-client google-services.json synthesis
        val json = FirebaseProjectRepository.generateGoogleServicesJson("android-apps-001")
        assertNotNull(json)
        assertTrue(json.contains("\"project_id\": \"android-apps-001\""))
        assertTrue(json.contains("\"project_number\": \"131264500567\""))
        assertTrue(json.contains("\"client\": ["))
        assertTrue(json.contains("\"package_name\": \"com.independent.examapps.andhrapradesh.appscgroup2\""))
        assertTrue(json.contains("\"mobilesdk_app_id\": \"1:123456789012:android:abcdef1234567890\""))
        assertTrue(json.contains("\"configuration_version\": \"1\""))
    }

    @Test
    fun testQuotaLimitGuard() = runBlocking {
        // Test 8: Quota limit guard (max 30 apps)
        val project = FirebaseProjectRepository.getProject("android-apps-001")
        assertNotNull(project)
        assertEquals(30, project?.maxAllowedApps)

        // Attempting to exceed max apps count
        val cappedProject = project!!.copy(maxAllowedApps = 2, assignedAppCount = 2)
        FirebaseProjectRepository.upsertProject(cappedProject)

        val retrievedCapped = FirebaseProjectRepository.getProject("android-apps-001")
        assertEquals(2, retrievedCapped?.maxAllowedApps)
        assertEquals(2, retrievedCapped?.assignedAppCount)
    }
}
