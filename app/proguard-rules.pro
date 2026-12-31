# sherpa-onnx loads libsherpa-onnx-jni.so, which looks up its Java classes and methods by name.
# The AAR ships an empty proguard.txt, so keep the whole package here.
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Ktor 3.6.3's IntelliJ debug detector references desktop-only JDK classes that do not exist on
# Android, which makes R8 fail the release build. The detector is never reached from the ASR
# server, so the missing references are only suppressed here.
-dontwarn java.lang.management.ManagementFactory
-dontwarn java.lang.management.RuntimeMXBean
