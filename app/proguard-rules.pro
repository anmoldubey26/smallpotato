# Keep app data models, receivers, services, and widget providers intact under R8
-keep class com.smallpotato.app.model.** { *; }
-keep class com.smallpotato.app.notifications.** { *; }
-keep class com.smallpotato.app.widget.** { *; }
-keep class com.smallpotato.app.ui.MainViewModel {
    public <init>(android.app.Application);
}
-keepclassmembers class * extends android.content.BroadcastReceiver {
    public void onReceive(android.content.Context, android.content.Intent);
}
-keepclassmembers class * extends android.appwidget.AppWidgetProvider {
    *;
}
-dontwarn org.slf4j.**
