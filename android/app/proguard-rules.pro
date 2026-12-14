# Hookmill uses org.json and plain classes; nothing is reflected. OkHttp, Coil, Media3 ship their own rules.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-keep class com.twitter.twittertext.** { *; }
