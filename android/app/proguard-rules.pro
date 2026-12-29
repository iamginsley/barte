# kotlinx.serialization keeps generated serializers through its own consumer rules.
# Ktor and OkHttp reference optional classes that are not on Android.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn io.ktor.utils.io.jvm.javaio.**
