# Griha Hub (ks-streamflix) Compose Desktop release shrinking rules.
# Applied alongside ks-utility/kotlin/desktop/proguard-desktop.pro (which keeps com.ks.**, JNA,
# Coroutines Swing dispatcher, and Skia/Skiko, with -dontobfuscate).

# Shrink unused library code without bytecode optimization/obfuscation so Kotlin default
# interface methods (e.g., kotlinx.coroutines.JobSupport.cancel) never hit ProGuard 7.8
# invokespecial VerifyError at runtime on Java 25.
-dontoptimize

-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, Exceptions, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations

# Kotlinx Coroutines: keep JobSupport & friends whole so ProGuard 7.8's shrinker does not strip
# the direct superinterface kotlinx.coroutines.Job required by invokespecial Job.cancel() (JVMS §4.10.1.9).
-keep class kotlinx.coroutines.** { *; }
-keep interface kotlinx.coroutines.** { *; }

# kotlinx.serialization: generated serializers, descriptors and companion hooks.
-keepclassmembers class ** {
    @kotlinx.serialization.Serializable <fields>;
}
-keepclassmembers class kotlinx.serialization.internal.** { *; }
-keep,includedescriptorclasses class com.ks.**$$serializer { *; }
-keepclassmembers class com.ks.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class * {
    public static ** Companion;
}
-keep class kotlinx.serialization.** { *; }
-dontwarn kotlinx.serialization.**

# Ktor server/engine plugins, Netty transport and ServiceLoader metadata.
-keep class io.ktor.** { *; }
-dontwarn io.ktor.**
-keep class io.netty.** { *; }
-dontwarn io.netty.**
-dontwarn sun.misc.Unsafe

# SQLDelight & SQLite JDBC (native JNI callbacks into org.sqlite.core.NativeDB and DB).
-keep class app.cash.sqldelight.** { *; }
-keep class org.sqlite.** { *; }
-keepclassmembers class org.sqlite.core.NativeDB {
    native <methods>;
    void _open_utf8(byte[], int);
    void _close();
    int _exec_utf8(byte[]);
    long prepare_utf8(byte[]);
    int finalize(long);
    int step(long);
    void throwex();
}
-keepclassmembers class org.sqlite.core.DB { *; }
-keepclassmembers class org.sqlite.Function { *; }
-keepclassmembers class org.sqlite.BusyHandler { *; }
-keepclassmembers class org.sqlite.ProgressHandler { *; }
-keepclassmembers class org.sqlite.Collation { *; }
-dontwarn org.sqlite.**

# Bouncy Castle JCE provider (loaded dynamically by name for TLS and EC J-PAKE pairing).
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.cert.** { *; }
-keep class org.bouncycastle.operator.** { *; }
-dontwarn org.bouncycastle.**

# SLF4J binding discovery via ServiceLoader / StaticLoggerBinder.
-keep class org.slf4j.** { *; }
-dontwarn org.slf4j.**

# Optional browser-remote dependencies (present only when train D + BROWSER flag are enabled).
-dontwarn org.shredzone.acme4j.**
-dontwarn org.jose4j.**

# Excluded Compose Material 2 references from DesktopTheme_jvmKt (app uses Material 3 only).
-dontwarn androidx.compose.material.**

# Optional unused Apache Commons Compress codecs/pack200 (not bundled at runtime).
-dontwarn org.objectweb.asm.**
-dontwarn org.apache.commons.compress.harmony.pack200.**
-dontwarn com.github.luben.zstd.**
-dontwarn org.brotli.dec.**
