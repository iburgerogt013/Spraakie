# Native code calls back into these classes by name.
-keep class nl.spraakie.engine.WhisperNative { *; }
-keep class nl.spraakie.engine.LlamaNative { *; }
-keep class nl.spraakie.engine.DiarizationNative { *; }
-keep interface nl.spraakie.engine.WhisperNative$Callback { *; }
-keep interface nl.spraakie.engine.LlamaNative$TokenCallback { *; }
-keepclasseswithmembernames class * { native <methods>; }
