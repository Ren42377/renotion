-dontobfuscate
# JNI symbols are resolved by the original class and native method names.
-keepclasseswithmembers class * {
    native <methods>;
}
# QuickJS looks these up through GetMethodID.
-keepclassmembers class app.absentmotion.model.ExpressionProgram {
    byte[] read(int,double);
    byte[] pixels(int,double,double,double,double,double,boolean);
}
-dontwarn androidx.window.extensions.**
-dontwarn androidx.window.sidecar.**
