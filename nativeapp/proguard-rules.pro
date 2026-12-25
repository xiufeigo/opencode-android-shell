# Keep dev.rune.** for JNI RegisterNatives / callbacks and framework entry points
-keep class dev.rune.** { *; }

# Keep nativeapp host classes, JNI callbacks, @JavascriptInterface bridges, and manifest components
-keep class com.xiufeigo.opencodeshell.nativeapp.** { *; }

# Kotlin emits compile-only JetBrains nullability annotations not dexed at runtime
-dontwarn org.jetbrains.annotations.**

# Tink (androidx.security:security-crypto) references compile-only annotations not dexed at runtime
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy
