# WhatsApp instancia el proveedor por su nombre del manifiesto (R8 ya lo conserva).
-keep class com.pegote.app.wa.StickerProvider { *; }
-dontwarn org.xmlpull.v1.**
