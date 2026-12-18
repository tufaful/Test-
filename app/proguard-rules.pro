# OpenHost ProGuard / R8 Rules

# Keep WebView @JavascriptInterface bridge methods used by the offline Code Editor
-keepattributes JavascriptInterface
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# Preserve source line numbers for crash stack traces
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod

# Room Database entities and DAOs
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-dontwarn androidx.room.paging.**

# ZXing QR encoder
-dontwarn com.google.zxing.**
