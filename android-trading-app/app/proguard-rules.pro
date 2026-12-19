# kotlinx.serialization ships its own rules; keep model classes readable in crash logs.
-keep class com.tradepulse.app.model.** { *; }
-dontwarn okhttp3.internal.platform.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
