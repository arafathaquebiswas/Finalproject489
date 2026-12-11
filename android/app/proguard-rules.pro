# kotlinx.serialization: keep generated serializers.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers class kotlinx.serialization.json.** { *** Companion; }
-keepclasseswithmembers class kotlinx.serialization.json.** { kotlinx.serialization.KSerializer serializer(...); }
-keep,includedescriptorclasses class com.safestitch.business.**$$serializer { *; }
-keepclassmembers class com.safestitch.business.** {
    *** Companion;
}
-keepclasseswithmembers class com.safestitch.business.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# LiveKit / WebRTC use JNI and reflection.
-keep class livekit.** { *; }
-keep class io.livekit.** { *; }
-keep class org.webrtc.** { *; }
-keep class com.google.protobuf.** { *; }
-dontwarn org.webrtc.**
# LiveKit's bundled WebRTC references a build-generated JniZero helper that it does not ship;
# it is only used by JniZero.setJniClassLoader, which this app never calls.
-dontwarn livekit.org.jni_zero.JniZeroJni
-dontwarn javax.sip.**
-dontwarn gov.nist.**
-dontwarn org.slf4j.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
