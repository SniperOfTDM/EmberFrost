# Project EmberFrost R8 / ProGuard Rules

# Preserve JNI native bridges and method signatures
-keep class com.sniperoftdm.emberfrost.nativecore.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Preserve Kotlinx Serialization generated serializers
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

# Keep GLSL shader and Camera2 callback classes clean
-keep class com.sniperoftdm.emberfrost.gl.** { *; }
-keep class com.sniperoftdm.emberfrost.camera.** { *; }

# Keep source file and line numbers for readable stack traces
-keepattributes SourceFile,LineNumberTable
