# R8 rules (Play release only)
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class org.json.** { *; }
# Google Play Billing and Cast (reflection / service loading)
-keep class com.android.billingclient.** { *; }
-keep class com.google.android.gms.cast.** { *; }
-keep class nz.co.chordalicious.app.CastOptionsProvider { *; }
-keep class * implements com.google.android.gms.cast.framework.OptionsProvider { *; }
# the app's own data classes
-keep class nz.co.chordalicious.app.** { *; }
