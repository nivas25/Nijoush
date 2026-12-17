# Nijoush release keep rules.
# App code may shrink. Reflection, JNI, and serializer surfaces below stay.

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations

-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Room
-keep class com.nijoush.app.data.local.patient.entity.** { *; }
-keep class com.nijoush.app.data.local.patient.dao.** { *; }
-keep class com.nijoush.app.data.local.patient.PatientDatabase { *; }
-keep class com.nijoush.app.data.local.patient.PatientTypeConverters { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**

# Clinical and serialization DTOs (kotlinx.serialization + Room enums)
-keep class com.nijoush.app.domain.model.** { *; }
-keepclassmembers class com.nijoush.app.** {
    *** Companion;
}
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-keepclasseswithmembers class com.nijoush.app.**$$serializer {
    *** INSTANCE;
}
-keep,includedescriptorclasses class com.nijoush.app.**$$serializer { *; }

# LiteRT-LM / MediaPipe JNI
-keep class com.google.ai.edge.** { *; }
-keep class com.google.mediapipe.** { *; }
-dontwarn com.google.ai.edge.**
-dontwarn com.google.mediapipe.**

# ML Kit text recognition
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# ZXing QR
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**

# Gson is not on the app classpath today. Keep the rule so a transitive copy cannot be stripped.
-keep class com.google.gson.** { *; }
-dontwarn com.google.gson.**

# PDF fonts and launcher art are resources. Resource shrinking stays off.
-keep class com.nijoush.app.R$font { *; }
-keep class com.nijoush.app.R$drawable { *; }
-keep class com.nijoush.app.R$mipmap { *; }
