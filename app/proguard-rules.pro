# Keep TvProviderShell invoked via reflection through app_process over local ADB
-keep class dev.xdark.aethertv.vidda.TvProviderShell {
    public static void main(java.lang.String[]);
}

# Keep AccessibilityService, NotificationListenerService, JobService, IME & BootReceiver
-keep class dev.xdark.aethertv.vidda.AetherNotificationListener { *; }
-keep class dev.xdark.aethertv.vidda.AetherAccessibilityService { *; }
-keep class dev.xdark.aethertv.vidda.AetherHealJob { *; }
-keep class dev.xdark.aethertv.ime.AetherKeyboardService { *; }
-keep class dev.xdark.aethertv.vidda.BootReceiver { *; }

# Keep kotlinx.serialization generated serializers & @Serializable models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.xdark.aethertv.model.**$$serializer { *; }
-keepclassmembers class dev.xdark.aethertv.model.** {
    *** Companion;
}
-keepclasseswithmembers class dev.xdark.aethertv.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Hisense reflection & JNI helpers
-keep class dev.xdark.aethertv.vidda.HisenseInputController { *; }
-keep class dev.xdark.aethertv.vidda.MikCecBridge { *; }

# Keep Voice overlay & Vosk + JNA native bindings
-keep class dev.xdark.aethertv.voice.VoiceOverlayActivity { *; }
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn com.sun.jna.**
-dontwarn java.awt.**
