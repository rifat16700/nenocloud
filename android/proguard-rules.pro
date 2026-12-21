# Debug logging is a user-facing setting, so Log calls must survive R8.
# Never add -assumenosideeffects for android.util.Log here.
-keep class com.drdisagree.teledrive.core.common.SafeLog { *; }
-keep class android.util.Log { *; }

# TDLib is reached through JNI, so its classes and native callbacks must stay.
-keep class org.drinkless.tdlib.** { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Room entities are constructed reflectively by generated code.
-keep class com.drdisagree.teledrive.data.local.entity.** { *; }
-keep class com.drdisagree.teledrive.data.local.dao.** { *; }

# kotlinx.serialization keeps generated serializers on the classes themselves.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class com.drdisagree.teledrive.data.remote.telegram.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class com.drdisagree.teledrive.data.remote.telegram.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# R8 aggressive size shrinking without breaking stack/reflection contracts
-repackageclasses 'o'
-allowaccessmodification
-renamesourcefileattribute SourceFile
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkNotNullParameter(...);
    static void checkParameterIsNotNull(...);
    static void checkNotNullExpressionValue(...);
    static void checkExpressionValueIsNotNull(...);
    static void checkReturnedValueIsNotNull(...);
    static void checkFieldIsNotNull(...);
}
-assumenosideeffects class kotlinx.coroutines.DebugKt {
    *;
}
-assumenosideeffects class androidx.compose.runtime.ComposerKt {
    void sourceInformation(...);
    void sourceInformationMarkerStart(...);
    void sourceInformationMarkerEnd(...);
    boolean isTraceInProgress();
    void traceEventStart(...);
    void traceEventEnd();
}
-assumenosideeffects class com.reiux.lumen.util.LumenLogger {
    void v(...);
    void d(...);
    void animStart(...);
    void animEnd(...);
}
