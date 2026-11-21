-keepattributes SourceFile, LineNumberTable
-keepattributes Signature, Exceptions, *Annotation*

-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory