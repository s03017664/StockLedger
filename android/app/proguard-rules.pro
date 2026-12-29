# Keep Kotlinx Serialization classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.personal.stockledger.model.**$$serializer { *; }
-keepclassmembers class com.personal.stockledger.model.** { *** Companion; }
-keepclasseswithmembers class com.personal.stockledger.model.** { kotlinx.serialization.KSerializer serializer(...); }
