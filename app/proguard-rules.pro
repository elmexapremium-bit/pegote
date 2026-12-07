# WhatsApp instancia el proveedor por su nombre del manifiesto (R8 ya lo conserva).
-keep class com.pegote.app.wa.StickerProvider { *; }
-dontwarn org.xmlpull.v1.**

# MediaPipe usa JNI y protobuf por reflexión.
-keep class com.google.mediapipe.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn com.google.mediapipe.**
-dontwarn com.google.protobuf.**
-dontwarn com.google.auto.value.**
-dontwarn javax.lang.model.**
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.annotations.**
