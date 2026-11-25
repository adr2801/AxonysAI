# Keep Gson's generic type metadata for persisted and API payloads.
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes InnerClasses,EnclosingMethod
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Gson needs model fields and no-arg/reflective constructors to remain visible.
-keepclassmembers,allowobfuscation class com.axonys.ai.** {
    @com.google.gson.annotations.SerializedName <fields>;
}
-keepclassmembers class com.axonys.ai.** {
    <fields>;
}

# WorkManager constructs workers by class name after process recreation.
-keepnames class com.axonys.ai.** extends androidx.work.ListenableWorker

# Room generated implementations are referenced by generated code and database metadata.
-keep class com.axonys.ai.AxonysDatabase_Impl { *; }
-keep class com.axonys.ai.MessageDao_Impl { *; }
-keep class com.axonys.ai.TriageSampleDao_Impl { *; }
