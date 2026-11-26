-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep class com.milan.b01.protocol.** { *; }
-keep class com.milan.b01.data.** { *; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Glance 通过反射实例化 ActionCallback（小组件按钮），必须保留无参构造。
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    <init>();
}
