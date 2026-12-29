# chiaki-jni.c resolves the Kotlin bridge by literal class/member names through
# FindClass, GetFieldID and GetMethodID. R8 cannot see those native references.
# Keep the entire small JNI bridge, including private callbacks, constructors,
# enum constants and Kotlin object INSTANCE fields used by discovery, pairing
# and streaming. Keeping only native methods does not preserve these upcalls.
-keep class com.metallic.chiaki.lib.** { *; }

# libwebrtc (Xbox) finds its Java classes by name from native code.
-keep class org.webrtc.** { *; }
-dontwarn org.webrtc.**

# jsch (LG TV install) finds its ciphers, key exchanges and signatures by class name. The optional parts for desktops
# (agents, Kerberos, loggers, Bouncy Castle) are not on Android.
-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**
-dontwarn org.ietf.jgss.**
