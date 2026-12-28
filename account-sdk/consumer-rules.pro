# SDK 消费者混淆规则：keep 公开 API 与序列化模型
-keep class com.qahwatv.accountsdk.** { *; }
-dontwarn kotlinx.serialization.**
