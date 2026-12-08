-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
# data/protocol 内无 Class.forName/反射、无 @Serializable、无 Gson/Moshi/Jackson/kxml、
# 无自有 JNI；只保留类名，未被引用的成员允许裁剪（枚举 name/valueOf 依赖见下方兜底）。
-keepnames class com.milan.b01.protocol.**
-keepnames class com.milan.b01.data.**

# 4 个枚举按 Enum.name 落 prefs/Room 再 valueOf 还原：保留枚举常量字段名。
-keep class com.milan.b01.data.ControlEnergyKind { <fields>; }
-keep class com.milan.b01.data.UnconfirmedReason { <fields>; }
-keep class com.milan.b01.data.VerificationPhase { <fields>; }
-keep class com.milan.b01.data.CapturedAtSource { <fields>; }
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Glance 通过反射实例化 ActionCallback（小组件按钮），必须保留无参构造。
-keep class * implements androidx.glance.appwidget.action.ActionCallback {
    <init>();
}

# release 不留 debug/verbose：logcat 对同机应用可读，车况与指令细节不该跟着出门。
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** isLoggable(...);
}
