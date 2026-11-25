# Shyaam Release R8 / ProGuard Rules

# Preserve Moshi DTOs and generated JSON adapters
-keep class com.example.data.remote.** { *; }
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class * {
    @com.squareup.moshi.Json <fields>;
}

# Preserve Kotlin metadata for Moshi KotlinJsonAdapterFactory and kotlinx.serialization
-keep class kotlin.Metadata { *; }
-keepattributes RuntimeVisibleAnnotations,Signature,InnerClasses,EnclosingMethod

# Preserve Retrofit service interfaces and generic signatures
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface com.example.data.remote.ShyaamApiService { *; }

# Preserve Room entities and database classes
-keep class com.example.data.local.entities.** { *; }
-keep class * extends androidx.room.RoomDatabase

# Preserve Google Mobile Ads & UMP SDK classes
-keep public class com.google.android.gms.ads.** { public *; }
-keep public class com.google.android.ump.** { public *; }
-dontwarn com.google.android.gms.ads.**
-dontwarn com.google.android.ump.**

# Keep useful stack trace line numbers in crash reports
-keepattributes SourceFile,LineNumberTable
