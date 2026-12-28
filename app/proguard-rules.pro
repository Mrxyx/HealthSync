# Add project specific ProGuard rules here.

# Keep Samsung Health Data SDK classes
-keep class com.samsung.android.sdk.health.** { *; }
-dontwarn com.samsung.android.sdk.health.**

# Keep Strava API models
-keep class com.healthsync.strava.api.** { *; }

# Rust export library: JNA finds these classes and fields by name
-keep class com.sun.jna.** { *; }
-keep class com.healthsync.export.rust.** { *; }
-dontwarn java.awt.**

# Retrofit
-keepattributes Signature
-keepattributes Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Gson
-keepattributes Signature
-keepattributes *Annotation*
-keep class com.google.gson.** { *; }
-keep class * extends com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Hilt
-keep class dagger.hilt.** { *; }
-keep class javax.inject.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ComponentSupplier { *; }
