# Room
-keepclassmembers class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep class * extends androidx.room.Entity
-keep class * extends androidx.room.Dao

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.android.HandlerContext {
    private *** lastExecutionTime;
}

# Room Entity Classes
-keep class com.jebil.ukilrtracker.data.entity.** { *; }
