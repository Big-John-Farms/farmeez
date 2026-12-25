# Farmeez Go app ProGuard-R8 rules.
# G12a (SRP A1.4 / T17): code shrinking is ON for the release build. Room, Hilt, OkHttp and
# okio ship consumer rules inside their own artifacts; the rules below cover the app's own
# reflection, the kotlinx-serialization models and the Ktor HTTP stack. The release smoke
# build is signed with a throwaway TEST key (see build.gradle.kts); the real upload key stays
# in untracked keystore.properties and is never committed.

# Attributes reflection, serialization and DI need at runtime.
-keepattributes Signature,InnerClasses,EnclosingMethod,Annotation,*Annotation*,MethodParameters

# --- kotlinx.serialization: keep the @Serializable models and the JSON machinery ---
-keepclassmembers class * {
    @kotlinx.serialization.Serializable <fields>;
}
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class kotlinx.serialization.json.** { *; }
-dontwarn kotlinx.serialization.**

# --- Ktor HTTP client (reflection-heavy) and its engine ---
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.slf4j.**

# --- Room: keep the database entry point; entities and DAOs are kept by Room's consumer rules ---
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-dontwarn androidx.room.**

# --- Hilt / Dagger: DI is wired at compile time; silence the generated-component warnings ---
-dontwarn dagger.hilt.**
-dontwarn dagger.internal.**
