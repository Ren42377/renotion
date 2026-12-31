import java.io.DataOutputStream
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.Deflater
import java.util.zip.GZIPOutputStream

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val appVersion = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val appAbi = providers.gradleProperty("amAbi").getOrElse("arm64-v8a")
require(appAbi in setOf("arm64-v8a", "x86_64")) { "amAbi must be arm64-v8a or x86_64, not $appAbi" }
// Only CI supplies a verified set of libraries for the selected variant.
val nativeBundle = providers.gradleProperty("renotionNativeBundle").orNull
val engineOnly = providers.gradleProperty("renotionEngineOnly").isPresent
require(!engineOnly || nativeBundle != null) { "An engine-only build needs the other JNI libraries" }
val toolVerificationOff = providers.gradleProperty("toolVerificationOff").orNull == "true"
if (toolVerificationOff && gradle.startParameter.taskNames.any { it.contains("Release", ignoreCase = true) || it.contains("bundle", ignoreCase = true) || it == "build" || it == "assemble" }) {
    throw GradleException("toolVerificationOff is for debug builds only: release builds always check tool signatures")
}

android {
    namespace = "app.renotion"

    packaging {
        jniLibs { useLegacyPackaging = true }
        dex { useLegacyPackaging = true }
    }

    androidResources {
        ignoreAssetsPatterns += listOf("!.svn", "!.git", "!.ds_store", "!*.scc", ".*", "<dir>_*", "!CVS", "!thumbs.db", "!picasa.ini", "!*~", "!absent_bg.abg")
    }
    compileSdk = 37
    ndkVersion = "30.0.16248370"

    defaultConfig {
        applicationId = "com.ren42377.renotion"
        manifestPlaceholders["appLabel"] = "Renotion"
        minSdk = 33
        targetSdk = 37
        versionCode = appVersion.getProperty("versionCode").toInt()
        versionName = appVersion.getProperty("versionName")
        buildConfigField("boolean", "TOOL_VERIFY_OFF", "false")
        buildConfigField("boolean", "MCP_ENABLED", "true")
        if (nativeBundle == null || engineOnly) externalNativeBuild {
            cmake {
                arguments += listOf("-DANDROID_STL=c++_static")
                if (engineOnly) arguments += "-DREN_ENGINE_ONLY=ON"
            }
        }
    }

    if (nativeBundle == null || engineOnly) externalNativeBuild {
        cmake {
            path = file("../shared/cpp/CMakeLists.txt")
            version = "3.31.6"
        }
    }

    // GitHub Actions signs both APKs on a separate runner after Gradle finishes.
    buildTypes {
        debug {
            signingConfig = null
            buildConfigField("boolean", "TOOL_VERIFY_OFF", toolVerificationOff.toString())
        }
        release {
            signingConfig = null
            vcsInfo.include = false
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), file("proguard-rules.pro"))
        }
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    lint {
        checkReleaseBuilds = false
        warning += "MissingTranslation"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("foss") {
            dimension = "distribution"
            manifestPlaceholders["variant"] = "foss"
            ndk { abiFilters += appAbi }
        }
    }

    sourceSets {
        nativeBundle?.let { bundle ->
            require(appAbi == "arm64-v8a" && bundle in listOf("debug", "release"))
            named(bundle) { jniLibs.srcDir(rootProject.file(".ci-native/$bundle")) }
        }
        named("main") {
            kotlin.directories += "../shared/kotlin"
            res.directories += "../shared/res"
        }
    }
}

abstract class PackLanguages : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun pack() {
        val from = source.get().asFile
        val to = output.get().asFile
        to.deleteRecursively()
        val helpLanguages = from.resolve("help").listFiles().orEmpty().filter { it.isDirectory && it.name !in setOf("assets", "effects") }.map { it.name }
        val effectLanguages = from.resolve("effects/i18n").listFiles().orEmpty().filter { it.isFile && it.extension == "json" }.map { it.nameWithoutExtension }
        val languages = (helpLanguages + effectLanguages).distinct().sorted()
        val packed = languages.map { "help/$it/" } + "effects/i18n/"
        from.walkTopDown().filter { it.isFile && !it.name.startsWith(".") }.forEach { file ->
            val path = file.relativeTo(from).invariantSeparatorsPath
            if (packed.none(path::startsWith)) file.copyTo(to.resolve(path))
        }
        for (language in languages) {
            val files = (from.resolve("help/$language").walkTopDown() + from.resolve("effects/i18n/$language.json"))
                .filter { it.isFile && !it.name.startsWith(".") }.map { it.relativeTo(from).invariantSeparatorsPath to it.readBytes() }.sortedBy { it.first }.toList()
            val digest = MessageDigest.getInstance("SHA-256")
            files.forEach { (path, bytes) -> digest.update(path.toByteArray()); digest.update(bytes) }
            val target = to.resolve("langpacks/$language.pack").apply { parentFile.mkdirs() }
            val zipped = object : GZIPOutputStream(target.outputStream().buffered()) { init { def.setLevel(Deflater.BEST_COMPRESSION) } }
            DataOutputStream(zipped).use { out ->
                out.writeUTF(digest.digest().joinToString("") { "%02x".format(it) }.take(16))
                for ((path, bytes) in files) { out.writeUTF(path); out.writeInt(bytes.size); out.write(bytes) }
                out.writeUTF("")
            }
        }
    }
}

val packLanguages = tasks.register<PackLanguages>("packLanguages") {
    source.set(rootProject.layout.projectDirectory.dir("shared/assets"))
    output.set(layout.buildDirectory.dir("generated/amAssets"))
}

abstract class WidgetFonts : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val source: DirectoryProperty

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun copyFonts() {
        for (weight in listOf("Regular", "Bold")) {
            source.file("Poppins-$weight.ttf").get().asFile.copyTo(
                output.file("font/mw_${weight.lowercase()}.ttf").get().asFile, overwrite = true
            )
        }
    }
}

val widgetFonts = tasks.register<WidgetFonts>("widgetFonts") {
    source.set(rootProject.layout.projectDirectory.dir("shared/assets/fonts/Poppins"))
    output.set(layout.buildDirectory.dir("generated/widgetRes"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(packLanguages, PackLanguages::output)
        variant.sources.res?.addGeneratedSourceDirectory(widgetFonts, WidgetFonts::output)
    }
}

tasks.withType<org.jetbrains.kotlin.gradle.tasks.KotlinCompile>().configureEach {
    if (!name.contains("Test")) compilerOptions.allWarningsAsErrors.set(true)
}

dependencies {
    implementation("org.dyn4j:dyn4j:5.0.2")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("io.github.kyant0:backdrop:2.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    // The BOM pins 1.4.0, where the Expressive theme and motion scheme are internal.
    implementation("androidx.compose.material3:material3:1.5.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.camera:camera-camera2:1.6.2")
    implementation("androidx.camera:camera-view:1.6.2")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("com.google.zxing:core:3.5.4")
    implementation("org.brotli:dec:0.1.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
}
