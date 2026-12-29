# kotlinx.serialization and OkHttp bring their own rules.

# The widget (Glance) uses WorkManager, whose older rules keep these classes but not the constructors
# it calls through reflection. Without them the release build crashes on start.
-keepclassmembers class * extends androidx.room.RoomDatabase { <init>(); }
-keepclassmembers class * extends androidx.work.InputMerger { <init>(); }
