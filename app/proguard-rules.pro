# JNI entry points and callbacks
-keep class com.docnotes.whisper.WhisperNative { *; }
-keep class com.docnotes.llama.LlamaNative { *; }
-keep class com.docnotes.llama.PieceCallback { *; }
-keep class * implements com.docnotes.llama.PieceCallback { *; }
-keep class com.docnotes.llama.GenerationException { <init>(java.lang.String); }
# SQLCipher
-keep class net.zetetic.database.** { *; }
