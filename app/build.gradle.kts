import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

val appVersion: String = providers.gradleProperty("reader.version").get()

/**
 * SemVer "MAJOR.MINOR.PATCH[-beta]" -> monotonic versionCode.
 * Fixes bump PATCH, so each beta has a unique number.
 * 0.1.0-beta -> 10001, 0.1.1-beta -> 10101, 1.0.0 -> 1000002.
 */
fun versionCodeOf(v: String): Int {
    val m = Regex("""^(\d+)\.(\d+)\.(\d+)(-beta)?$""").matchEntire(v)
        ?: error("reader.version must look like 1.2.3 or 1.2.3-beta, was '$v'")
    val (major, minor, patch, beta) = m.destructured
    require(minor.toInt() < 100 && patch.toInt() < 100) { "minor and patch must be < 100" }
    val pre = if (beta.isEmpty()) 2 else 1
    return major.toInt() * 1_000_000 + minor.toInt() * 10_000 + patch.toInt() * 100 + pre
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun secret(name: String): String? = System.getenv(name) ?: localProps.getProperty(name)

android {
    namespace = "com.tessellators.reader"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.tessellators.reader"
        minSdk = 31
        targetSdk = 37
        versionName = appVersion
        versionCode = versionCodeOf(appVersion)
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        create("release") {
            val store = secret("READER_KEYSTORE_FILE")
            if (store != null) {
                storeFile = file(store)
                storePassword = secret("READER_KEYSTORE_PASSWORD")
                keyAlias = secret("READER_KEY_ALIAS")
                keyPassword = secret("READER_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (secret("READER_KEYSTORE_FILE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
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

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        // Version-bump nags are handled deliberately, not by lint.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

/** Puts the licence texts of the repository into the app, which has to carry them. */
abstract class CopyLicences : DefaultTask() {
    @get:InputFiles @get:PathSensitive(PathSensitivity.NAME_ONLY) abstract val texts: ConfigurableFileCollection
    @get:OutputDirectory abstract val assets: DirectoryProperty
    @get:Inject abstract val files: FileSystemOperations

    @TaskAction fun copy() {
        files.sync { from(texts); into(assets.dir("licences")) }
    }
}

val copyLicences = tasks.register<CopyLicences>("copyLicences") {
    texts.from(rootProject.file("LICENSE"), rootProject.fileTree("licenses"))
}

androidComponents {
    onVariants { it.sources.assets?.addGeneratedSourceDirectory(copyLicences, CopyLicences::assets) }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.add("androidx.pdf.ExperimentalPdfApi")
        allWarningsAsErrors.set(false)
    }
}

room {
    schemaDirectory("$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.pdf.core)
    implementation(libs.pdf.document.service)
    implementation(libs.pdf.viewer)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.commonmark.core)
    implementation(libs.commonmark.tables)
    implementation(libs.commonmark.strikethrough)
    implementation(libs.commonmark.alerts)
    implementation(libs.commonmark.tasks)
    implementation(libs.commonmark.footnotes)

    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)

    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}
