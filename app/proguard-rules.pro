# ==============================================================================
# smail — Release R8 / ProGuard Hardening Rules
# ==============================================================================

# 1. Strip all non-error Android Logcat calls in release builds to prevent
#    accidental leakage of credentials, headers, or email bodies.
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
}

# Strip SmailLogger debug/info/warn calls in release builds
-assumenosideeffects class dev.fraggelabs.smail.core.security.SmailLogger {
    public static void d(...);
    public static void i(...);
    public static void w(...);
}

# 2. Keep Kotlinx Serialization generated serializers for Nav3 keys & models
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.fraggelabs.smail.**$$serializer { *; }
-keepclassmembers class dev.fraggelabs.smail.** {
    *** Companion;
}
-keepclasseswithmembers class dev.fraggelabs.smail.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# 3. Ensure Angus Mail / Jakarta Mail providers survive full-mode R8
-keep class jakarta.mail.** { *; }
-keep class jakarta.activation.** { *; }
-keep class org.eclipse.angus.mail.** { *; }
-keep class org.eclipse.angus.activation.** { *; }
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.security.sasl.**
-dontwarn javax.security.auth.callback.**
-dontwarn org.eclipse.angus.mail.util.logging.**
-dontwarn org.graalvm.nativeimage.**
