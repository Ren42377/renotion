-dontobfuscate
# JNI symbols are resolved by the original class and native method names.
-keepclasseswithmembers class * {
    native <methods>;
}
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**
