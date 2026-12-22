# FarmSmart ProGuard rules.
# Room, Hilt and Kotlinx-Serialization ship consumer rules; add project rules here
# when minification is enabled at Release Candidate stage.
# WP-G1 (Farmeez): keep serialization models and the HTTP client when minifying.
-keepattributes Signature, InnerClasses, EnclosingMethod
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**
-dontwarn io.ktor.**
-keep class io.ktor.** { *; }
