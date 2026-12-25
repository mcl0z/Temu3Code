# Release shrinking rules. Libraries with bundled consumer rules (Compose, Glance, WorkManager,
# OkHttp, kotlinx.serialization) need nothing here.

# BouncyCastle: the JCA provider registers its SPI implementations by class name, and sshj
# resolves algorithms through Security providers, so R8 cannot see these references.
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
-dontwarn org.bouncycastle.**

# sshj: algorithm factories and key formats are looked up by name; keep the library intact.
-keep class net.schmizz.** { *; }
-keep class com.hierynomus.** { *; }
-dontwarn net.schmizz.**
-dontwarn com.hierynomus.**
-dontwarn org.slf4j.**
-dontwarn javax.naming.**
-dontwarn org.ietf.jgss.**

# WebView bridge methods are called from JavaScript.
-keepattributes RuntimeVisibleAnnotations
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Glance widget action callbacks are instantiated reflectively by GlanceAppWidgetReceiver.
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    public <init>();
}

# AGP 9.5 + Kotlin 2.4 + R8 aggressive optimization / class merging can corrupt large Compose UI
# files (notably ConversationUiKt) into silent ART verification/native crashes on release builds.
# Keep dead-code & resource shrinking enabled for small APK size, but disable destructive
# bytecode optimization and protect ConversationUiKt & motion threshold metadata.
-dontoptimize
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keep class com.tajchert.trefoil.ui.ConversationUiKt { *; }
-keep class com.tajchert.trefoil.ui.ConversationUiKt$** { *; }
-keep class com.tajchert.trefoil.ui.TfMotion { *; }
-keepclassmembers class androidx.compose.animation.core.Spring { <fields>; }
-keepclassmembers class androidx.compose.ui.unit.*$Companion { *; }
