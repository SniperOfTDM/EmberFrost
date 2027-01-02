# EmberFrost Studio R8 / ProGuard Rules

-keep class com.sniperoftdm.emberfrost.nativecore.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.sniperoftdm.emberfrost.**$$serializer { *; }
-keepclassmembers class com.sniperoftdm.emberfrost.** {
    *** Companion;
}
-keepclasseswithmembers class com.sniperoftdm.emberfrost.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep class com.sniperoftdm.emberfrost.gl.** { *; }
-keep class com.sniperoftdm.emberfrost.ml.** { *; }
-keep class com.sniperoftdm.emberfrost.storage.** { *; }

-keep class com.github.luben.zstd.** { *; }
-keep class net.jpountz.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-keep class ai.onnxruntime.** { *; }
-dontwarn com.google.ai.edge.litert.**
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn ai.onnxruntime.**
-dontwarn net.jpountz.**

-keepattributes SourceFile,LineNumberTable
