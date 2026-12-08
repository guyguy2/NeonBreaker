-dontwarn com.badlogic.gdx.**
-keep class com.badlogic.gdx.backends.android.** { *; }
-keep class com.badlogic.gdx.graphics.** { *; }
-keep class com.badlogic.gdx.utils.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
-keepattributes SourceFile,LineNumberTable
