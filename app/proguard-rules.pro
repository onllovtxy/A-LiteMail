# Gson models (serialized via reflection)
-keep class com.litemail.app.mail.** { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keep class * extends com.google.gson.TypeAdapter

# Coroutines / ViewModel
-keepclassmembers class * extends androidx.lifecycle.ViewModel {
    <init>(...);
}

# JavaMail / AndroidMail (IMAP & SMTP providers loaded via reflection)
-keep class javax.mail.** { *; }
-keep class com.sun.mail.** { *; }
-keep class javax.activation.** { *; }
-keep class com.sun.activation.** { *; }
-keep class org.apache.harmony.awt.** { *; }
-dontwarn javax.mail.**
-dontwarn com.sun.mail.**
-dontwarn javax.activation.**
-dontwarn com.sun.activation.**
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn javax.naming.**
-dontwarn org.apache.harmony.**

# Tink (transitive dependency of androidx.security:security-crypto)
-dontwarn javax.annotation.**
-dontwarn javax.annotation.concurrent.**
