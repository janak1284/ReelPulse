# ReelPulse R8 / ProGuard Rules
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Navigation 3 @Serializable NavKey routes & kotlinx.serialization
-keep,includedescriptorclasses class com.reelpulse.app.ReelPulseRoute { *; }
-keep,includedescriptorclasses class com.reelpulse.app.ReelPulseRoute$** { *; }
-keep,includedescriptorclasses class com.reelpulse.app.**$$serializer { *; }
-keepclassmembers class com.reelpulse.app.** {
    *** Companion;
}
-keepclassmembers class kotlinx.serialization.internal.** { *; }

# Room entities, DAOs, and database implementation
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class com.reelpulse.app.data.local.** { *; }
-keep @androidx.room.Dao interface com.reelpulse.app.data.local.** { *; }
-dontwarn androidx.room.paging.**

# Hilt / Dagger generated entry points & bindings
-keep class dagger.hilt.** { *; }
-keep class * extends dagger.hilt.android.internal.managers.ViewComponentManager$FragmentContextWrapper { *; }
-keepclasseswithmembers class com.reelpulse.app.** {
    @dagger.hilt.android.AndroidEntryPoint *;
}

# Android framework service components referenced from AndroidManifest.xml
-keep class com.reelpulse.app.service.BankingPauseTileService { *; }
-keep class com.reelpulse.app.service.ReelPulseAccessibilityService { *; }
-keep class com.reelpulse.app.service.LiveAlertObserverService { *; }

# Preserve Inter font typeface lookups via ResourcesCompat
-keepclassmembers class com.reelpulse.app.R$font {
    public static int inter_*;
}
