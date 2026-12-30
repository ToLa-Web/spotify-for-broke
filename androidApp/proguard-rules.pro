# Sonora Android ProGuard / R8 rules
-keep class com.sonora.music.core.model.** { *; }
-keepattributes *Annotation*, InnerClasses
-dontwarn kotlinx.serialization.**
-dontwarn io.ktor.**
