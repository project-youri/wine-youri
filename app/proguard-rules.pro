# Only unused library code is removed: nothing is renamed, and everything of our own is kept
# (native code, layouts and stores reach classes by name).
-dontobfuscate
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*

-keep class com.winlator.** { *; }
-keep class org.projectyouri.** { *; }

# called from native code, or jars that look classes up by name
-keep class com.github.luben.zstd.** { *; }
-keep class org.tukaani.xz.** { *; }
-keep class jp.kshoji.** { *; }
-keep class cn.sherlock.** { *; }
-keepclasseswithmembernames class * { native <methods>; }
