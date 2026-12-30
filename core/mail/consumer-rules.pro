# Eclipse Angus Mail & Jakarta Mail reflection / ServiceLoader provider rules
-keep class jakarta.mail.** { *; }
-keep class jakarta.activation.** { *; }
-keep class org.eclipse.angus.mail.** { *; }
-keep class org.eclipse.angus.activation.** { *; }
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Suppress desktop JDK/AWT warnings unused on Android
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.security.sasl.**
-dontwarn javax.security.auth.callback.**
-dontwarn com.sun.mail.util.logging.**
-dontwarn org.eclipse.angus.mail.util.logging.**
-dontwarn org.graalvm.nativeimage.**
