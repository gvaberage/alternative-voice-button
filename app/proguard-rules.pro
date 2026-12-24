# sherpa-onnx's native code reads its Kotlin config classes by field and method name over JNI,
# so they must keep their names. The AAR ships no rules of its own.
-keep class com.k2fsa.sherpa.onnx.** { *; }
