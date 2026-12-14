import java.security.MessageDigest

plugins {
    id("com.android.application")
}

// Runtime engine inclusion is opt-in and requires independent authorization.
val includeLife = providers.gradleProperty("authorizedCarLifeEngine").orNull == "yes"
val inputsDir = file("libs")
val sdkInputs = mapOf(
    "carlinkpro.aar" to "a7506d4a9e2ac29796eee73f765de22d502dce8ca3291b86be9828095b119a88",
    "carlifepro-adapter.aar" to "6862908434307c61fb0a98b62d49a4b43802fd6bcd1f964666e3cea95b6554c5",
    "carlifepro.jar" to "dd904e87c3800a229667f147af5bda1cfb191946c053ee5e73c723f4f6ede24f"
)
sdkInputs.forEach { (name, hash) ->
    val input = inputsDir.resolve(name)
    check(input.isFile && MessageDigest.getInstance("SHA-256")
        .digest(input.readBytes()).joinToString("") { "%02x".format(it) } == hash) { "Missing or unverified SDK input: $name" }
}

android {
    namespace = "com.headswap.desk"
    compileSdk = 37

    defaultConfig {
        applicationId = "lab.drivebridge.desktop"
        buildConfigField("boolean", "LIFE_ENGINE", includeLife.toString())
        minSdk = 33
        targetSdk = 37
        testInstrumentationRunner = "com.headswap.desk.qa.CompatibilityProbe"
        versionCode = 56
        versionName = "0.6.13-lab.1"
        // Wireless CarLife uses the same desktop source and channel protocol as USB.
        buildConfigField("boolean", "WIRELESS_BETA", "true")
    }

    buildFeatures {
        buildConfig = true
        aidl = true
    }

    // Bundle provenance with the application as well as retaining it in source.
    sourceSets.getByName("main").assets.srcDir(rootProject.file("../notices"))

    // Both APKs use the same pixels-to-dp calculation for their application windows.
    sourceSets.getByName("main").java.srcDir(rootProject.file("../tools/drivedeck-companion/shared"))

    packaging {
        // Preserve the notices shipped by each Bouncy Castle module used by Kadb.
        resources.merges += setOf("META-INF/LICENSE.md", "META-INF/NOTICE.md")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("robolectric.usePreinstrumentedJars", "false")
            it.systemProperty("robolectric.dependency.repo.url", "https://repo.maven.apache.org/maven2")
            System.getenv("LAB_ROBO_DIR")?.let { directory ->
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", directory)
            }
        }
    }
}

// Правила диагностики подключения общие с tools/logdiag.py: лежат в tools/, в APK копируются как assets/logdiag_rules.json
abstract class CopyLogdiagRules : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val rules: RegularFileProperty

    @get:OutputDirectory
    abstract val outDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val dir = outDir.get().asFile
        dir.deleteRecursively()
        dir.mkdirs()
        rules.get().asFile.copyTo(File(dir, "logdiag_rules.json"), overwrite = true)
    }
}

val copyLogdiagRules = tasks.register<CopyLogdiagRules>("copyLogdiagRules") {
    rules.set(rootProject.layout.projectDirectory.file("../tools/logdiag_rules.json"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(copyLogdiagRules, CopyLogdiagRules::outDir)
    }
}

dependencies {
    implementation(files("libs/carlinkpro.aar", "libs/carlifepro-adapter.aar"))
    val life = files("libs/carlifepro.jar")
    if (includeLife) implementation(life) else compileOnly(life)
    testImplementation(life)
    implementation(project(":desktop-panel-sdk"))
    implementation("androidx.core:core:1.7.0") // FileProvider for verified component APKs
    implementation("androidx.annotation:annotation:1.8.1")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    // 2.1.5 keeps the transport alive when a not-yet-listening scrcpy socket rejects OPEN.
    implementation("com.flyfishxu:kadb:2.1.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("junit:junit:4.13.2")
    // В unit-тестах android.jar — заглушки (isReturnDefaultValues), настоящий org.json нужен LogDiag
    testImplementation("org.json:json:20240303")
}

