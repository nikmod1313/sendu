# libsodium is reached through JNA, which maps Java classes, methods and struct fields to native code by name.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { <fields>; }
-keep class com.goterl.lazysodium.** { *; }
-dontwarn java.awt.**
-dontwarn com.sun.jna.**

# kotlinx.serialization: API bodies and the encrypted manifest are (de)serialized by generated serializers.
-keepclassmembers @kotlinx.serialization.Serializable class app.sendu.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class app.sendu.**$$serializer { *; }

# Retrofit reads the API interface's annotations and generic return types reflectively.
-keep interface app.sendu.net.SenduApi { *; }
-keepattributes Signature, *Annotation*, InnerClasses, EnclosingMethod
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep,allowobfuscation,allowshrinking class retrofit2.Response
