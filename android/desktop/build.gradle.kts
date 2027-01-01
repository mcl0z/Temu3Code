import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.compose.multiplatform)
    alias(libs.plugins.kotlin.serialization)
}

kotlin {
    jvmToolchain(21)
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("../app/compose-stability.conf"))
}

sourceSets {
    main {
        kotlin {
            srcDir("../app/src/main/kotlin")
            // macOS AppleDouble junk on exFAT
            exclude("**/._*")
            // Android-only app entrypoints & platform services
            exclude("com/tajchert/trefoil/CrashActivity.kt")
            exclude("com/tajchert/trefoil/MainActivity.kt")
            exclude("com/tajchert/trefoil/TrefoilViewModel.kt")
            exclude("com/tajchert/trefoil/keepalive/**")
            exclude("com/tajchert/trefoil/watch/**")
            exclude("com/tajchert/trefoil/notifications/AgentAlertNotifier.kt")
            exclude("com/tajchert/trefoil/widget/UsageWidget*.kt")
            exclude("com/tajchert/trefoil/widget/WidgetChrome.kt")
            exclude("com/tajchert/trefoil/widget/WidgetProviderIcon.kt")
            exclude("com/tajchert/trefoil/widget/limits/**")
            exclude("com/tajchert/trefoil/widget/usage/**")
            // Android-only security implementations (EnvironmentWrites.kt is shared pure JVM)
            exclude("com/tajchert/trefoil/security/ComposerDraftFileStore.kt")
            exclude("com/tajchert/trefoil/security/DeviceDpopKey.kt")
            exclude("com/tajchert/trefoil/security/EncryptedShellCacheStore.kt")
            exclude("com/tajchert/trefoil/security/EncryptedThreadDiskStore.kt")
            exclude("com/tajchert/trefoil/security/EncryptedThreadSnapshotStore.kt")
            exclude("com/tajchert/trefoil/security/EnvironmentVault.kt")
            exclude("com/tajchert/trefoil/security/RecentSearchStore.kt")
            exclude("com/tajchert/trefoil/security/SecretEnvelope.kt")
            // Android-only incoming share platform adapter
            exclude("com/tajchert/trefoil/share/IncomingShare.kt")
            // Android-only download adapters (FileDownloadCoordinator, HtmlRenderLoader, InlineImageLoader are shared)
            exclude("com/tajchert/trefoil/downloads/DownloadFileActions.kt")
            exclude("com/tajchert/trefoil/downloads/DownloadFiles.kt")
            exclude("com/tajchert/trefoil/downloads/MediaStoreDownloadStore.kt")
            // Android-only UI bindings replaced by Desktop counterparts in desktop/src/main/kotlin
            exclude("com/tajchert/trefoil/ui/platform/PlatformUiAndroid.kt")
            exclude("com/tajchert/trefoil/ui/ComposerAttachmentsAndroid.kt")
            exclude("com/tajchert/trefoil/ui/ComposerVoiceAndroid.kt")
            exclude("com/tajchert/trefoil/ui/ShareText.kt")
            exclude("com/tajchert/trefoil/ui/adaptive/WindowPosture.kt")
            exclude("com/tajchert/trefoil/ui/htmlrender/HtmlRenderWebView.kt")
            exclude("com/tajchert/trefoil/ui/ports/TunnelBrowserScreen.kt")
            exclude("com/tajchert/trefoil/ui/screens/ScreenSessionsScreen.kt")
            exclude("com/tajchert/trefoil/ui/screens/StreamWebView.kt")
            exclude("com/tajchert/trefoil/ui/shell/Shortcuts.kt")
        }
        resources {
            srcDir("../app/src/main/res")
            srcDir("../app/src/main/assets")
            include("font/*.ttf")
            include("drawable/ic_provider_*.xml")
            include("drawable-nodpi/ic_provider_*.png")
            include("icons/temu3code.png")
            include("mermaid/mermaid.min.js")
        }
    }
}

// The extended set contains over 11,000 vector getters. Keep it on the compiler
// classpath, then collect only the getters referenced by the compiled desktop app.
@CacheableTask
abstract class PackageDesktopIcons : DefaultTask() {
    @get:Classpath abstract val library: ConfigurableFileCollection
    @get:Classpath abstract val classes: ConfigurableFileCollection
    @get:OutputFile abstract val outputJar: RegularFileProperty

    @TaskAction
    fun pack() {
        val reference = Regex("androidx/compose/material/icons/[A-Za-z0-9_/]+Kt")
        ZipFile(library.singleFile).use { source ->
            val used = sortedSetOf<String>()
            fun collect(bytes: ByteArray) {
                // The owner of each static icon getter is a UTF-8 constant in JVM bytecode.
                val constants = bytes.toString(Charsets.ISO_8859_1)
                if ("androidx/compose/material/icons/" !in constants) return
                for (match in reference.findAll(constants)) {
                    val name = match.value + ".class"
                    val entry = source.getEntry(name) ?: continue // Core icons live in their own jar.
                    if (used.add(name)) source.getInputStream(entry).use { collect(it.readBytes()) }
                }
            }
            classes.asFileTree.matching { include("**/*.class") }.forEach { collect(it.readBytes()) }
            check(used.isNotEmpty()) { "No extended desktop icons found. Check icon library and bytecode format." }
            ZipOutputStream(outputJar.get().asFile.outputStream().buffered()).use { out ->
                for (name in used) {
                    out.putNextEntry(ZipEntry(name).apply { time = 0L })
                    source.getInputStream(source.getEntry(name)).use { it.copyTo(out) }
                    out.closeEntry()
                }
            }
            logger.lifecycle("Packaged ${used.size} extended desktop icons")
        }
    }
}

val extendedIcons by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
val packageDesktopIcons by tasks.registering(PackageDesktopIcons::class) {
    library.from(extendedIcons)
    classes.from(sourceSets.main.get().output.classesDirs)
    outputJar.set(layout.buildDirectory.file("generated/icons/material-icons-used.jar"))
}

dependencies {
    testImplementation(libs.junit)
    implementation(project(":core:model"))
    implementation(project(":core:protocol"))
    implementation(project(":core:session"))
    implementation(project(":core:ssh"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    val iconLibrary = "org.jetbrains.compose.material:material-icons-extended-desktop:${libs.versions.composeIconsDesktop.get()}"
    implementation("org.jetbrains.compose.material:material-icons-core-desktop:${libs.versions.composeIconsDesktop.get()}")
    compileOnly(iconLibrary)
    extendedIcons(iconLibrary)
    runtimeOnly(files(packageDesktopIcons))
    implementation(libs.coroutines.core)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:${libs.versions.coroutines.get()}")
    implementation(libs.serialization.json)
    implementation(libs.okhttp)
}

compose.desktop {
    application {
        mainClass = "com.tajchert.trefoil.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb)
            packageName = "Temu3Code"
            packageVersion = "1.15.14"
            // Windows CI stages the optional, pinned PresentMon console here.
            appResourcesRootDir.set(layout.buildDirectory.dir("diagnostics"))
            description = "Temu3Code Desktop Client for T3 Code"
            vendor = "Temu3Code"
            modules("java.desktop", "java.instrument", "java.logging", "java.naming", "java.net.http", "java.prefs", "java.sql", "java.xml", "jdk.crypto.ec", "jdk.unsupported")
            windows {
                menuGroup = "Temu3Code"
                perUserInstall = true
                upgradeUuid = "c4e91f20-7b3a-4c8d-9e12-6f0a5d8b3c21"
                iconFile.set(project.file("src/main/resources/icons/temu3code.ico"))
            }
            macOS {
                iconFile.set(project.file("src/main/resources/icons/temu3code.icns"))
            }
            linux {
                shortcut = true
                iconFile.set(project.file("src/main/resources/icons/temu3code.png"))
            }
        }
    }
}

// Preserve expected and actual sidebar coordinates when a headless CI assertion fails.
tasks.withType<Test>().configureEach {
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}

// On Windows Chromium accepts inherited pipe handles, not POSIX descriptors 3 and 4.
// Compile the small AnyCPU adapter with the in-box .NET Framework compiler.
if (System.getProperty("os.name").startsWith("Windows")) {
    val source = layout.projectDirectory.file("src/windows/PreviewPipe.cs")
    val previewDir = layout.buildDirectory.dir("diagnostics/common")
    val compilePreviewPipe by tasks.registering(Exec::class) {
        inputs.file(source)
        val output = previewDir.get().file("Temu3CodePreviewPipe.exe").asFile
        outputs.file(output)
        val framework = File(System.getenv("SystemRoot"), "Microsoft.NET")
        val compiler = listOf("Framework64", "Framework").map { File(framework, "$it/v4.0.30319/csc.exe") }
            .firstOrNull { it.isFile } ?: error("The Windows .NET Framework compiler is missing")
        doFirst { output.parentFile.mkdirs() }
        commandLine(compiler, "/nologo", "/target:exe", "/platform:anycpu", "/optimize+", "/out:$output", source.asFile)
    }
    tasks.matching { it.name == "prepareAppResources" || it.name == "createDistributable" || it.name == "run" }.configureEach {
        dependsOn(compilePreviewPipe)
    }
    tasks.withType<Test>().configureEach {
        dependsOn(compilePreviewPipe)
        systemProperty("compose.application.resources.dir", previewDir.get().asFile.absolutePath)
    }
}
