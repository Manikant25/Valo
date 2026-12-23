# LiteRT-LM (com.google.ai.edge.litertlm) 0.20.1 ships no consumer rules. Its native library finds
# Kotlin classes, fields and callbacks by name over JNI, so R8 must neither remove nor rename them.
-keep class com.google.ai.edge.litertlm.** { *; }
-keep interface com.google.ai.edge.litertlm.** { *; }
-dontwarn com.google.ai.edge.litertlm.**
