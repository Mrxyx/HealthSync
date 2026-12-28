# Rules for shrinking the release build. Hilt, Room, WorkManager, Compose, OkHttp and
# the Samsung Health SDK bring their own rules, so only the rest is listed here.

-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions,*Annotation*

# Samsung Health Data SDK
-dontwarn com.samsung.android.sdk.health.**

# Strava API models are filled by Gson, which finds fields by name
-keep class com.healthsync.strava.api.** { *; }

# Rust export library: JNA finds these classes and fields by name
-keep class com.sun.jna.* { *; }
-keepclassmembers class * extends com.sun.jna.* { public *; }
-keep class com.healthsync.export.rust.** { *; }
-dontwarn java.awt.**

# Retrofit 2.9 reads generic types that full-mode shrinking would otherwise remove
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response
