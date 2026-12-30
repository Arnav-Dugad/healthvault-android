# Native code looks these up by name.
-keep class net.zetetic.database.** { *; }
-keep class com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
-dontwarn com.google.errorprone.annotations.**
# No log output in release builds, so nothing medical can reach the system log.
-assumenosideeffects class android.util.Log { public static int v(...); public static int d(...); public static int i(...); public static int w(...); }
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
# ML Kit finds its parts by the names in the manifest and creates them by reflection.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
