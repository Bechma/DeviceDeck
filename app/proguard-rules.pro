# Keep KSP-generated AppFunctionService subclass and @AppFunctionSerializable DTOs
-keep class com.devicedeck.app.appfunctions.** { *; }

# Keep Glance widget ActionCallback invoked reflectively by Jetpack Glance
-keep class com.devicedeck.app.widget.SendWakeOnLanAction { *; }

# Ensure RoomDatabase generated *_Impl constructors used by WorkManager/Glance survive R8 full mode
-keep class * extends androidx.room.RoomDatabase {
    public <init>();
}
