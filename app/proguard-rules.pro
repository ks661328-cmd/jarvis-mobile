# Keep Jarvis models and JSON helpers safe if ProGuard/R8 is enabled later
-keepattributes *Annotation*
-keep class com.jarvis.mobile.model.** { *; }
