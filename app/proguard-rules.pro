-keep class androidx.media3.** { *; }
-keep class com.google.common.** { *; }
# Guava reflection references a Java 8 API that Android lacks; unused at runtime.
-dontwarn java.lang.reflect.AnnotatedType

# NewPipeExtractor (YouTube download): Rhino evaluates YouTube's player JS via reflection.
-keep class org.schabi.newpipe.extractor.** { *; }
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.**
-dontwarn javax.script.**
-dontwarn java.beans.**
-dontwarn jdk.dynalink.**
-dontwarn org.jsoup.**
-dontwarn com.google.re2j.**
