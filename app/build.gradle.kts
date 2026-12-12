import com.google.gms.googleservices.GoogleServicesPlugin.GoogleServicesPluginConfig
import com.google.gms.googleservices.GoogleServicesPlugin.MissingGoogleServicesStrategy
import groovy.json.JsonSlurper
import java.security.MessageDigest

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.ksp.plugin)
    alias(libs.plugins.google.services) apply false
}

fun firebaseConfigAvailable(config: File, expectedProject: String): Boolean {
    if (!config.isFile) return false
    val data = try {
        JsonSlurper().parse(config) as? Map<*, *>
    } catch (_: Exception) {
        throw GradleException("${config.parentFile.name}/google-services.json is not valid JSON")
    }
    val project = data?.get("project_info") as? Map<*, *>
    if (project?.get("project_id") != expectedProject) {
        throw GradleException("${config.parentFile.name}/google-services.json must use Firebase project $expectedProject")
    }
    val release = config.parentFile.name == "release"
    val pkg = if (release) "com.haebi.petworld" else "com.haebi.petworld.dev"
    val matches = (data?.get("client") as? List<*>)?.filterIsInstance<Map<*, *>>()?.filter {
        val info = it["client_info"] as? Map<*, *>
        (info?.get("android_client_info") as? Map<*, *>)?.get("package_name") == pkg
    }
    val client = matches?.singleOrNull() ?: throw GradleException("Ambiguous or missing Android client for $pkg")
    val number = project?.get("project_number") as? String ?: ""
    val appId = (client["client_info"] as? Map<*, *>)?.get("mobilesdk_app_id") as? String ?: ""
    val key = (client["api_key"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.singleOrNull()?.get("current_key") as? String
    if (!number.matches(Regex("[1-9][0-9]+")) || !appId.matches(Regex("1:$number:android:[0-9a-f]+")) ||
        key.isNullOrBlank()) throw GradleException("Invalid Android app configuration")
    val mode = providers.environmentVariable("PETWORLD_FIREBASE_RELEASE_MODE").orNull
    val fixture = key == "fake-ci-key"
    if (release && mode != (if (fixture) "fixture" else "production")) {
        throw GradleException("Explicit Firebase release mode required")
    }
    if (release || !fixture) {
        val oauth = (client["oauth_client"] as? List<*>)?.filterIsInstance<Map<*, *>>()
            ?.singleOrNull { it["client_type"] == 3 }?.get("client_id") as? String
        val validWeb = if (fixture) oauth == "release-ci.invalid"
            else oauth?.matches(Regex("$number-[A-Za-z0-9_-]+[.]apps[.]googleusercontent[.]com")) == true
        if (project?.get("storage_bucket") != "$expectedProject.firebasestorage.app" || !validWeb) {
            throw GradleException("Missing or mismatched Firebase Storage bucket or Google OAuth client")
        }
    }
    return true
}

val sharedFirebasePaths = listOf(
    "google-services.json",
    "src/main/google-services.json",
    "src/debug/google-services.json",
)
if (sharedFirebasePaths.any { file(it).isFile }) {
    throw GradleException("Place Firebase settings in src/firebaseDev or src/release for the matching app")
}

val firebaseDevConfigured = firebaseConfigAvailable(
    file("src/firebaseDev/google-services.json"), "petworld-dev",
)
val firebaseReleaseConfigured = firebaseConfigAvailable(
    file("src/release/google-services.json"), "petworld-prod-3b5c5",
)
if (!firebaseReleaseConfigured && providers.environmentVariable("PETWORLD_FIREBASE_RELEASE_MODE").isPresent) {
    throw GradleException("Firebase release was requested without its Android configuration")
}
if (firebaseDevConfigured || firebaseReleaseConfigured) {
    apply(plugin = "com.google.gms.google-services")
    configure<GoogleServicesPluginConfig> {
        missingGoogleServicesStrategy = MissingGoogleServicesStrategy.IGNORE
    }
}

val releaseStore = providers.environmentVariable("ANDROID_RELEASE_KEYSTORE_PATH").orNull
val releaseStorePassword = providers.environmentVariable("ANDROID_RELEASE_STORE_PASSWORD").orNull
val releaseAlias = providers.environmentVariable("ANDROID_RELEASE_KEY_ALIAS").orNull
val releaseKeyPassword = providers.environmentVariable("ANDROID_RELEASE_KEY_PASSWORD").orNull
val releaseSigningReady = listOf(releaseStore, releaseStorePassword, releaseAlias, releaseKeyPassword)
    .all { !it.isNullOrBlank() }

val devStorePath = providers.environmentVariable("PETWORLD_DEV_KEYSTORE_PATH").orNull
val devStorePassword = providers.environmentVariable("PETWORLD_DEV_STORE_PASSWORD").orNull
val devKeyAlias = providers.environmentVariable("PETWORLD_DEV_KEY_ALIAS").orNull
val devKeyPassword = providers.environmentVariable("PETWORLD_DEV_KEY_PASSWORD").orNull
val devSignerFields = listOf(devStorePath, devStorePassword, devKeyAlias, devKeyPassword)
val devSignerProvided = devSignerFields.count { !it.isNullOrBlank() }
val devSigningReady = devSignerProvided == devSignerFields.size
val requireFixedDevSigning = providers.environmentVariable("PETWORLD_DEV_REQUIRE_STABLE_SIGNING")
    .orElse("false").get().equals("true", ignoreCase = true)

if (firebaseDevConfigured && (devSignerProvided in 1..3 || (requireFixedDevSigning && !devSigningReady))) {
    throw GradleException("firebaseDev requires all four dedicated development signing settings")
}
if (firebaseDevConfigured && devSigningReady && !file(devStorePath!!).isFile) {
    throw GradleException("Dedicated firebaseDev keystore file does not exist")
}
val releaseVersionCode = providers.environmentVariable("ANDROID_VERSION_CODE").orElse("1").get()
    .toIntOrNull()?.takeIf { it in 1..2100000000 }
    ?: throw GradleException("ANDROID_VERSION_CODE must be a positive supported integer")

if (gradle.startParameter.taskNames.any { it.contains("release", ignoreCase = true) } && !releaseSigningReady) {
    throw GradleException("Release tasks require the app-specific upload signer configuration")
}

android {
    namespace = "com.haebi.petworld"
    compileSdk = 37
    if (firebaseDevConfigured && gradle.startParameter.taskNames.any {
            it.contains("FirebaseDevAndroidTest", ignoreCase = true)
        }) {
        testBuildType = "firebaseDev"
    }

    defaultConfig {
        val rulesDigest = MessageDigest.getInstance("SHA-256").apply {
            for (rules in listOf("firestore.rules", "storage.rules")) {
                update(rootProject.file("firebase/$rules").readText().replace("\r\n", "\n").toByteArray())
            }
        }.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        buildConfigField("String", "FIREBASE_RULES_DIGEST", "\"$rulesDigest\"")
        applicationId = "com.haebi.petworld"
        minSdk = 26
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        targetSdk = 36
        versionCode = releaseVersionCode
        versionName = providers.environmentVariable("ANDROID_VERSION_NAME").orElse("0.1.0").get()
    }

    signingConfigs {
        if (releaseSigningReady) {
            create("release") {
                storeFile = file(releaseStore!!)
                storePassword = releaseStorePassword
                keyAlias = releaseAlias
                keyPassword = releaseKeyPassword
            }
        }
        if (firebaseDevConfigured && devSigningReady) {
            create("firebaseDevFixed") {
                storeFile = file(devStorePath!!)
                storePassword = devStorePassword
                keyAlias = devKeyAlias
                keyPassword = devKeyPassword
            }
        }
    }

    buildTypes {
        if (firebaseDevConfigured) {
            create("firebaseDev") {
                initWith(getByName("debug"))
                applicationIdSuffix = ".dev"
                matchingFallbacks += "debug"
                if (devSigningReady) {
                    signingConfig = signingConfigs.getByName("firebaseDevFixed")
                }
            }
        }
        release {
            optimization {
                enable = true
            }
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    if (firebaseReleaseConfigured) {
        sourceSets.getByName("release") {
            // Only the Android adapters and components are shared. No dev resources, credentials or test fixtures.
            kotlin.srcDir("src/firebaseDev/java")
            manifest.srcFile("src/firebaseDev/AndroidManifest.xml")
            res.srcDir("src/firebaseRelease/res")
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // Use the canonical Maven Central endpoint for Robolectric's runtime SDK jars.
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            it.testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val firebaseVariants = buildList {
        if (firebaseDevConfigured) add("firebaseDevImplementation")
        if (firebaseReleaseConfigured) add("releaseImplementation")
    }
    for (variant in firebaseVariants) {
        add(variant, platform(libs.firebase.bom))
        add(variant, libs.firebase.auth)
        add(variant, libs.firebase.firestore)
        add(variant, libs.firebase.storage)
        // The Play Services transitive Fragment must support registerForActivityResult.
        constraints.add(variant, libs.fragment.get())
        add(variant, libs.credentials)
        add(variant, libs.credentials.play.services.auth)
        add(variant, libs.googleid)
        add(variant, libs.work.runtime)
    }

    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.datastore.preferences)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.icons.extended)

    debugImplementation(libs.compose.tooling)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.test.core)
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
