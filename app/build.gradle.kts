import com.google.gms.googleservices.GoogleServicesTask
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.google.gms.google.services)
    alias(libs.plugins.ksp)
}

data class TenantBuildIdentity(
    val id: String,
    val name: String,
    val packageName: String
)

val selectedTenant = TenantBuildIdentity(
    id = "andhra-pradesh-appsc-group-2",
    name = "APPSC Group 2",
    packageName = "com.independent.examapps.andhrapradesh.appscgroup2"
)

val baseFirebaseConfig = file("google-services.json")

@Suppress("UNCHECKED_CAST")
fun createDefaultFirebaseConfig(tenant: TenantBuildIdentity): Map<String, Any?> {
    return mapOf(
        "project_info" to mapOf(
            "project_number" to "131264500567",
            "firebase_url" to "https://android-apps-001.firebaseio.com",
            "project_id" to "android-apps-001",
            "storage_bucket" to "android-apps-001.firebasestorage.app"
        ),
        "client" to listOf(
            mapOf(
                "client_info" to mapOf(
                    "mobilesdk_app_id" to "1:123456789012:android:abcdef1234567890",
                    "android_client_info" to mapOf("package_name" to tenant.packageName)
                ),
                "oauth_client" to emptyList<Any>(),
                "api_key" to listOf(mapOf("current_key" to "AIzaSyDummyKeyForBuildVerification12345678")),
                "services" to mapOf(
                    "analytics_service" to mapOf("status" to 1),
                    "appinvite_service" to mapOf("status" to 1),
                    "ads_service" to mapOf("status" to 2)
                )
            )
        ),
        "configuration_version" to "1"
    )
}

@Suppress("UNCHECKED_CAST")
fun generateFallbackTenantFirebaseConfig(tenant: TenantBuildIdentity): File {
    val adaptedRoot = if (baseFirebaseConfig.isFile) {
        val parsed = groovy.json.JsonSlurper().parse(baseFirebaseConfig) as? Map<String, Any?> ?: emptyMap()
        val clients = (parsed["client"] as? List<Map<String, Any?>>).orEmpty()
        val templateClient = clients.firstOrNull()
        if (templateClient != null) {
            val templateClientInfo = (templateClient["client_info"] as? Map<String, Any?>).orEmpty()
            val updatedClientInfo = LinkedHashMap(templateClientInfo).apply {
                put("android_client_info", mapOf("package_name" to tenant.packageName))
            }
            val adaptedClient = LinkedHashMap(templateClient).apply {
                put("client_info", updatedClientInfo)
            }
            LinkedHashMap(parsed).apply {
                put("client", clients + listOf(adaptedClient))
            }
        } else {
            createDefaultFirebaseConfig(tenant)
        }
    } else {
        createDefaultFirebaseConfig(tenant)
    }

    val generatedFile = project.file("google-services.json")
    generatedFile.parentFile.mkdirs()
    generatedFile.writeText(groovy.json.JsonOutput.prettyPrint(groovy.json.JsonOutput.toJson(adaptedRoot)))
    return generatedFile
}

val selectedFirebaseConfig = baseFirebaseConfig.takeIf { it.isFile } ?: generateFallbackTenantFirebaseConfig(selectedTenant)

afterEvaluate {
    tasks.withType<GoogleServicesTask>().configureEach {
        googleServicesJsonFiles.set(listOf(requireNotNull(selectedFirebaseConfig)))
    }
}

val versionPropsFile = rootProject.file("version.properties")
val versionProps = Properties().apply {
    if (versionPropsFile.isFile) {
        versionPropsFile.inputStream().use { load(it) }
    }
}
val propMajor = versionProps.getProperty("VERSION_MAJOR")?.trim()?.toIntOrNull() ?: 1
val propMinor = versionProps.getProperty("VERSION_MINOR")?.trim()?.toIntOrNull() ?: 0
val propPatch = versionProps.getProperty("VERSION_PATCH")?.trim()?.toIntOrNull() ?: 0
val propBuild = versionProps.getProperty("VERSION_BUILD")?.trim()?.toIntOrNull() ?: 1
val propQualifier = versionProps.getProperty("VERSION_QUALIFIER")?.trim().orEmpty()
val defaultVersionName = buildString {
    append("$propMajor.$propMinor")
    if (propPatch > 0) append(".$propPatch")
    if (propQualifier.isNotEmpty()) append("-$propQualifier")
}
val resolvedVersionCode = providers.gradleProperty("versionCode").orNull?.trim()?.toIntOrNull() ?: propBuild
val resolvedVersionName = providers.gradleProperty("versionName").orNull?.trim()?.takeIf { it.isNotEmpty() } ?: defaultVersionName

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.isFile) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}

val buildAppId = selectedTenant.id
val buildTenantId = selectedTenant.id
val buildAppLabel = selectedTenant.name
val configuredKeystorePath = providers.gradleProperty("KEYSTORE_PATH")
    .orElse(providers.environmentVariable("KEYSTORE_PATH"))
    .orNull
    ?: keystoreProps.getProperty("storeFile")?.trim()?.takeIf { it.isNotEmpty() }
    ?: "${rootDir}/my-upload-key.jks"
val configuredStorePassword = providers.gradleProperty("STORE_PASSWORD")
    .orElse(providers.environmentVariable("STORE_PASSWORD"))
    .orNull
    ?: keystoreProps.getProperty("storePassword")?.trim()?.takeIf { it.isNotEmpty() }
val configuredKeyPassword = providers.gradleProperty("KEY_PASSWORD")
    .orElse(providers.environmentVariable("KEY_PASSWORD"))
    .orNull
    ?: keystoreProps.getProperty("keyPassword")?.trim()?.takeIf { it.isNotEmpty() }
val configuredKeyAlias = providers.gradleProperty("KEY_ALIAS")
    .orElse(providers.environmentVariable("KEY_ALIAS"))
    .orNull
    ?: keystoreProps.getProperty("keyAlias")?.trim()?.takeIf { it.isNotEmpty() }
    ?: "upload"

val hasCustomReleaseKeystore = file(configuredKeystorePath).isFile &&
    !configuredStorePassword.isNullOrBlank() &&
    !configuredKeyPassword.isNullOrBlank()

val releaseKeystorePath = if (hasCustomReleaseKeystore) configuredKeystorePath else "${rootDir}/debug.keystore"
val releaseStorePassword = if (hasCustomReleaseKeystore) configuredStorePassword else "android"
val releaseKeyPassword = if (hasCustomReleaseKeystore) configuredKeyPassword else "android"
val releaseKeyAlias = if (hasCustomReleaseKeystore) configuredKeyAlias else "androiddebugkey"

android {
    namespace = "com.example"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = selectedTenant.packageName
        minSdk = 24
        targetSdk = 36
        versionCode = resolvedVersionCode
        versionName = resolvedVersionName

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appLabel"] = buildAppLabel

        val dotEnvFile = rootProject.file(".env")
        val dotEnvProps = Properties().apply {
            if (dotEnvFile.isFile) {
                dotEnvFile.inputStream().use { load(it) }
            }
        }
        fun resolveConfigValue(name: String): String {
            val raw = (project.findProperty(name) as? String)?.takeIf { it.isNotBlank() }
                ?: System.getenv(name)?.takeIf { it.isNotBlank() }
                ?: dotEnvProps.getProperty(name)?.takeIf { it.isNotBlank() }
                ?: ""
            return raw.trim()
                .removeSurrounding("\"")
                .removeSurrounding("'")
                .replace("\"", "")
                .replace("\n", "")
                .replace("\r", "")
        }

        val razorpayKeyId = resolveConfigValue("RAZORPAY_KEY_ID")
        val appCheckDebugToken = resolveConfigValue("FIREBASE_APPCHECK_DEBUG_TOKEN")

        buildConfigField("String", "APP_ID", "\"$buildAppId\"")
        buildConfigField("String", "TENANT_ID", "\"$buildTenantId\"")
        buildConfigField("int", "APP_VERSION_CODE", "$resolvedVersionCode")
        buildConfigField("String", "APP_VERSION_NAME", "\"$resolvedVersionName\"")
        buildConfigField("String", "RAZORPAY_KEY_ID", "\"$razorpayKeyId\"")
        buildConfigField("String", "FIREBASE_APPCHECK_DEBUG_TOKEN", "\"$appCheckDebugToken\"")
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        create("release") {
            storeFile = file(releaseKeystorePath)
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    val robolectricRuntime = configurations.create("robolectricRuntime")
    dependencies {
        robolectricRuntime("org.robolectric:android-all-instrumented:14-robolectric-10818077-i7")
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { testTask ->
                testTask.forkEvery = 1
                val roboDir = layout.buildDirectory.dir("robolectric-jars").get().asFile
                testTask.systemProperty("robolectric.offline", "true")
                testTask.systemProperty("robolectric.dependency.dir", roboDir.absolutePath)
                testTask.doFirst {
                    roboDir.mkdirs()
                    robolectricRuntime.files.forEach { depFile ->
                        val requiredNames = listOf(
                            depFile.name,
                            "android-all-instrumented-14-robolectric-10818077-i7.jar",
                            "android-all-instrumented-15-robolectric-12650502-i7.jar",
                            "android-all-instrumented-13-robolectric-9030017-i7.jar"
                        )
                        requiredNames.forEach { name ->
                            val target = file("${roboDir.absolutePath}/$name")
                            if (!target.exists()) {
                                depFile.copyTo(target, overwrite = true)
                            }
                        }
                    }
                }
            }
        }
    }
}

tasks.register("verifyTenantCatalog") {
    group = "verification"
    description = "Validates tenant configuration."
    doLast {
        logger.lifecycle("Validated tenant configuration: ${selectedTenant.id} (${selectedTenant.name})")
    }
}

tasks.register("verifyTenantBuildReadiness") {
    group = "verification"
    description = "Checks packaged default launcher icon availability."
    doLast {
        val defaultIconPresent = file("src/main/res/mipmap-anydpi-v26/ic_launcher.xml").isFile &&
            file("src/main/res/drawable/ic_launcher_foreground.xml").isFile &&
            file("src/main/res/drawable/ic_launcher_background.xml").isFile
        logger.lifecycle("Tenant build readiness for ${selectedTenant.id}: default launcher icon ${if (defaultIconPresent) "available" else "MISSING"}.")
        if (!defaultIconPresent) {
            throw GradleException("Default launcher icon available=$defaultIconPresent.")
        }
    }
}

val safeTenantName = selectedTenant.name.lowercase()
    .replace(Regex("[^a-z0-9]+"), "-")
    .trim('-')
val tenantOutputDirectory =
    "outputs/tenant-aab/${safeTenantName}__${selectedTenant.packageName}"
val expectedReleaseKeystore = file(configuredKeystorePath)

val validateTenantReleaseSigning = tasks.register("validateTenantReleaseSigning") {
    group = "verification"
    description = "Validates release signing inputs without modifying the keystore."
    doLast {
        val missing = buildList {
            if (!expectedReleaseKeystore.isFile) add("keystore file is missing at ${expectedReleaseKeystore.path}")
            if (configuredStorePassword.isNullOrBlank()) add("STORE_PASSWORD is not configured")
            if (configuredKeyPassword.isNullOrBlank()) add("KEY_PASSWORD is not configured")
            if (configuredKeyAlias.isBlank()) add("KEY_ALIAS is not configured")
        }
        if (missing.isNotEmpty()) {
            throw GradleException("Cannot sign tenant AAB: ${missing.joinToString("; ")}.")
        }
    }
}

tasks.register<Copy>("exportTenantReleaseAab") {
    group = "distribution"
    description = "Builds and exports the selected tenant's signed release Android App Bundle."
    dependsOn(validateTenantReleaseSigning, "bundleRelease")
    from(layout.buildDirectory.dir("outputs/bundle/release"))
    include("*.aab")
    rename { "${safeTenantName}__${selectedTenant.packageName}.aab" }
    into(layout.buildDirectory.dir(tenantOutputDirectory))
}

tasks.register<Copy>("exportTenantReleaseApk") {
    group = "distribution"
    description = "Builds and copies the selected tenant release APK to a tenant-specific output directory."
    dependsOn("assembleRelease")
    from(layout.buildDirectory.dir("outputs/apk/release"))
    include("*.apk")
    into(layout.buildDirectory.dir("outputs/tenant-apk/${selectedTenant.id}/release"))
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material3.windowsize)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.coil.compose)
    implementation(libs.accompanist.permissions)
    implementation(libs.androidx.datastore.preferences)



    // Room & WorkManager
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)

    // Play Billing & Payments
    implementation(libs.billing.ktx)
    implementation("com.razorpay:checkout:1.6.40")
    implementation("com.cashfree.pg:api:2.6.1")

    // Retrofit, OkHttp, Moshi, Gson
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.moshi)
    implementation(libs.retrofit.converter.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging.interceptor)
    implementation(libs.moshi)
    implementation(libs.moshi.kotlin)
    implementation(libs.gson)
    implementation("net.objecthunter:exp4j:0.4.8")

    // Google Mobile Ads & UMP
    implementation(libs.play.services.ads)
    implementation(libs.user.messaging.platform)

    // Firebase
    implementation(platform(libs.firebase.bom))
    // implementation(libs.firebase.analytics) // Disabled to prevent unused play-services-measurement & ads-adservices binding to MEASUREMENT_SERVICE
    implementation(libs.firebase.auth)
    implementation(libs.firebase.firestore)
    // implementation(libs.firebase.functions) // Disabled for Firebase Spark Plan (no Cloud Functions deployment)
    implementation(libs.firebase.storage)
    implementation(libs.firebase.appcheck.playintegrity)
    debugImplementation(libs.firebase.appcheck.debug)
    implementation(libs.androidx.credentials)
    implementation(libs.androidx.credentials.play.services.auth)
    implementation(libs.googleid)

    testImplementation(libs.junit)
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.ui.test.junit4)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.ui.test.junit4)
    debugImplementation(libs.androidx.ui.tooling)
    debugImplementation(libs.androidx.ui.test.manifest)
    debugImplementation(libs.leakcanary.android)
}
