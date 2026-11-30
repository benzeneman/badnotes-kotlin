# Ink, PDFium and ML Kit call into Kotlin/Java from native code (JNI). Keep those classes intact.
-keep class androidx.ink.** { *; }
-keep class io.legere.pdfiumandroid.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
# SubsamplingScaleImageView decoders are created by reflection.
-keep class com.davemorrissey.labs.subscaleview.decoder.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
