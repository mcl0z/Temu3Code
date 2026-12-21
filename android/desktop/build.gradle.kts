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
            exclude("com/tajchert/trefoil/notifications/AgentAlertDriver.kt")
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
            // Android-only read aloud & incoming share platform adapters
            exclude("com/tajchert/trefoil/readaloud/ReadAloud.kt")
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

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:protocol"))
    implementation(project(":core:session"))
    implementation(project(":core:ssh"))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation("org.jetbrains.compose.material:material-icons-extended-desktop:${libs.versions.composeIconsDesktop.get()}")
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
            packageVersion = "1.10.0"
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
                iconFile.set(project.file("src/main/resources/icons/temu3code.png"))
            }
        }
    }
}
