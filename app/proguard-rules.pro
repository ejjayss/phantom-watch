# R8 keeps for the release build

# crash reports need file/line info to be retraceable with mapping.txt
-keepattributes SourceFile,LineNumberTable

# the provider bridge is called from JavaScript by name
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# rustls verifier is called through JNI by class, method and field name
-keep class org.rustls.platformverifier.CertificateVerifier { *; }
-keep class org.rustls.platformverifier.VerificationResult { *; }

# okhttp probes for optional TLS providers that are not in the APK
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn java.lang.invoke.**
