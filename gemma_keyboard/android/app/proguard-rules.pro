# ProGuard / R8 rules for the Gemma AI Keyboard.
#
# The Flutter embedding already ships its own consumer rules in
# `flutter_embedding_release.jar` so we only need to cover what is
# specific to this project.

# Keep our IME service so the system can instantiate it via the
# android:service manifest entry. R8 might otherwise strip it because
# it is only referenced from the manifest, not from Java/Kotlin code.
-keep class com.gemmaboard.gemma_keyboard.GemmaKeyboardService { *; }
-keep class com.gemmaboard.gemma_keyboard.MainActivity { *; }

# Keep the InputMethodService base class callbacks (onCreate, onCreateInputView,
# onStartInputView, onComputeInsets, etc.) that the system invokes via
# reflection.
-keepclassmembers class * extends android.inputmethodservice.InputMethodService {
    public *;
    protected *;
}

# Keep Flutter MethodChannel handler signatures on the Kotlin side so
# reflection-driven lookups from the Flutter engine still work.
-keep class * implements io.flutter.plugin.common.MethodChannel$MethodCallHandler { *; }

# Plugins we use (per-project registration is fine, but be safe).
-keep class io.flutter.plugins.sharedpreferences.** { *; }
-keep class io.flutter.plugins.permissionhandler.** { *; }
-keep class io.flutter.plugins.urllauncher.** { *; }

# Suppress warnings for missing optional dependencies that some
# transitive libraries optionally reference.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**

# Keep generic signatures so reflection (used by Flutter plugin
# registry, the embedding's channel codec, etc.) works.
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses
-keepattributes Exceptions
