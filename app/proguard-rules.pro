-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keep class com.milan.b01.core.model.** { *; }
-keep class com.milan.b01.core.network.dto.** { *; }
