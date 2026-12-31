import java.security.MessageDigest
import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.TaskAction

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

abstract class VerifyLiveMeshExecutable : DefaultTask() {
    @get:InputFile abstract val executable: RegularFileProperty
    @get:Input abstract val expectedSha256: Property<String>

    @TaskAction fun verify() {
        val digest = MessageDigest.getInstance("SHA-256")
        executable.get().asFile.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
        require(actual.equals(expectedSha256.get(), ignoreCase = true)) { "Custom core executable hash mismatch" }
    }
}

val releaseKeystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
val liveMeshCore = (project.findProperty("liveMeshCore") as String?)?.toBoolean() ?: false
val liveCoreHash = project.findProperty("liveCoreSha256") as String?
if (liveMeshCore) {
    require((project.findProperty("prebuiltNode") as String?)?.toBoolean() == true) { "Live mesh requires the native executable backend" }
    require(project.findProperty("abis") == "arm64-v8a") { "The live mesh candidate is ARM64 only" }
    require(liveCoreHash?.matches(Regex("[a-fA-F0-9]{64}")) == true) { "Provide the verified custom core SHA-256" }
}

android {
    namespace = "org.freenet.androidnode"
    compileSdk = 36
    ndkVersion = "28.2.13676358"

    defaultConfig {
        applicationId = "win.freecushion.freenetmesh"
        minSdk = 28
        targetSdk = 36
        versionCode = (project.findProperty("appVersionCode") as String?)?.toIntOrNull() ?: 2
        versionName = project.findProperty("appVersionName") as String? ?: "0.1.1"

        testInstrumentationRunner = "org.freenet.androidnode.FreenetAndroidTestRunner"

        val prebuiltNode = (project.findProperty("prebuiltNode") as String?)?.toBoolean() ?: false
        buildConfigField("Boolean", "PREBUILT_NODE", prebuiltNode.toString())
        buildConfigField("Boolean", "LIVE_MESH_CORE", liveMeshCore.toString())
        val coreVersion = (project.findProperty("coreVersion") as String?)?.removePrefix("v")
            ?: "unknown"
        buildConfigField("String", "CORE_VERSION", "\"$coreVersion\"")

        val abis = (project.findProperty("abis") as String?)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: listOf("arm64-v8a", "x86_64")
        ndk {
            abiFilters += abis
        }

        val crashReportToken = (project.findProperty("crashReportToken") as String?)
            ?: System.getenv("CRASH_REPORT_TOKEN")
            ?: ""
        buildConfigField("String", "CRASH_REPORT_TOKEN", "\"${crashReportToken.replace("\"", "")}\"")
        val serviceReportToken = (project.findProperty("serviceReportToken") as String?)
            ?: System.getenv("SERVICE_REPORT_TOKEN")
            ?: ""
        buildConfigField(
            "String",
            "SERVICE_REPORT_TOKEN",
            "\"${serviceReportToken.replace("\"", "")}\"",
        )
    }

    signingConfigs {
        if (releaseKeystorePath != null) {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (releaseKeystorePath != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            // The experimental backend executes libfreenet.so from the
            // extracted native library directory.
            useLegacyPackaging = (project.findProperty("prebuiltNode") as String?)?.toBoolean() ?: false
        }
    }
}

if (liveMeshCore) {
    val verifyLiveCore = tasks.register<VerifyLiveMeshExecutable>("verifyLiveMeshCore") {
        executable.set(layout.projectDirectory.file("src/main/jniLibs/arm64-v8a/libfreenet.so"))
        expectedSha256.set(liveCoreHash!!)
    }
    tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(verifyLiveCore) }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.06.00")

    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")


    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    // The android.jar org.json stubs throw in local unit tests.
    testImplementation("org.json:json:20240303")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}
