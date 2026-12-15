# Keep Kotlinx Serialization models and SQLite/LiteRT-LM reflection hooks
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.nijoush.app.domain.engine.**$$serializer { *; }
-keepclassmembers class com.nijoush.app.domain.engine.** {
    *** Companion;
}
-keepclasseswithmembers class com.nijoush.app.domain.engine.** {
    kotlinx.serialization.KSerializer serializer(...);
}
