# Ink, PDFium and ML Kit call into Kotlin/Java from native code (JNI). Keep those classes intact.
-keep class androidx.ink.** { *; }
-keep class io.legere.pdfiumandroid.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
# SubsamplingScaleImageView decoders are created by reflection.
-keep class com.davemorrissey.labs.subscaleview.decoder.** { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# WorkManager (pulled in by ML Kit) creates its Room database by reflection at app start.
# Without these, R8 renames WorkDatabase_Impl and the app crashes on launch.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class androidx.work.impl.WorkDatabase_Impl { *; }
-keep class androidx.work.impl.** extends androidx.room.RoomDatabase { *; }
-keep class androidx.work.** { *; }
# Cloud sync's worker is created by class name.
-keep class com.badnotes.ink.sync.SyncWorker { <init>(...); }

# ML Kit discovers its components by reflection (Firebase-style registrars).
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_digital_ink** { *; }

# BadNotes Pro: Tink's Ed25519 check of licences (pure Java; it looks for optional providers by name).
-keep class com.google.crypto.tink.subtle.Ed25519Verify { *; }
-dontwarn com.google.crypto.tink.**
-dontwarn org.conscrypt.**
