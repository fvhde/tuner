# kotlinx.serialization: keep the generated serializers of our own classes (the stored playlist).
-keepclassmembers class com.perso.tuner.** {
    *** Companion;
}
-keepclasseswithmembers class com.perso.tuner.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.perso.tuner.**$$serializer { *; }

# Optional dependencies the libraries reference but the app doesn't ship.
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# The FFmpeg decoders talk to native code, which calls back into these classes by name.
-keep class io.github.anilbeesetti.nextlib.media3ext.ffdecoder.** { *; }
-keep class androidx.media3.decoder.VideoDecoderOutputBuffer { *; }
