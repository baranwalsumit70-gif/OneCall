# WebRTC is called from native code via JNI.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**
# Keep line numbers out of release builds to keep logs minimal.
-renamesourcefileattribute SourceFile
# Strip verbose/debug logging in release.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
