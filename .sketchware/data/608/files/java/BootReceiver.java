package com.mifamiliaz.nbw3;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

public class BootReceiver extends BroadcastReceiver {

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_NOTIFICATION_SERVICE_ENABLED="notification_service_enabled";
private static final String KEY_WIDGET_SERVICE_ENABLED="widget_service_enabled";
private static final String KEY_ANNOUNCE_TIME_ENABLED="announce_time_enabled";

@Override
public void onReceive(
Context context,
Intent intent
){

String action=
intent==null
?null
:intent.getAction();

if(!Intent.ACTION_BOOT_COMPLETED.equals(action)
&&!Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)){

return;
}

// The launcher icon shortcuts are there (and up to date) without opening the app first
AppShortcuts.refresh(context);

if(Intent.ACTION_BOOT_COMPLETED.equals(action)){

AppLog.w(
"[INFO] [BootReceiver] BOOT_COMPLETED received..."
);

}else{

AppLog.w(
"[INFO] [BootReceiver] MY_PACKAGE_REPLACED received..."
);
}

SharedPreferences prefs=
context.getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

boolean notificationEnabled=
prefs.getBoolean(
KEY_NOTIFICATION_SERVICE_ENABLED,
true
);

boolean widgetEnabled=
prefs.getBoolean(
KEY_WIDGET_SERVICE_ENABLED,
true
);

boolean timeEnabled=
prefs.getBoolean(
KEY_ANNOUNCE_TIME_ENABLED,
true
);

AppLog.w(
"[INFO] [BootReceiver] Saved settings: notification="+
notificationEnabled+
", widget="+
widgetEnabled+
", timeAnnouncer="+
timeEnabled+
"..."
);

if(notificationEnabled){

startBatteryService(context);

}else{

AppLog.w(
"[INFO] [BootReceiver] Notification service is disabled; BatteryForegroundService will not be started..."
);
}

if(timeEnabled){

startTimeAnnouncer(context);

}else{

AppLog.w(
"[INFO] [BootReceiver] Time announcer is disabled; TimeAnnouncerService will not be started..."
);
}

// Clipboard History capture (off by default) has no service of its own: BatteryForegroundService starts it when it is switched on

if(FloatingMuteService.isEnabledInPrefs(context)){

if(FloatingMuteService.canDraw(context)){

AppLog.w(
"[INFO] [BootReceiver] Floating Multi-action Button is enabled; starting FloatingMuteService..."
);

FloatingMuteService.start(context);

}else{

AppLog.w(
"[WARN] [BootReceiver] Floating Multi-action Button is enabled but the overlay permission is missing; turning it off..."
);

FloatingMuteService.setEnabledInPrefs(context,false);
}
}

if(ClipboardOverlayService.isEnabledInPrefs(context)){

if(ClipboardOverlayService.canDraw(context)){

AppLog.w("[INFO] [BootReceiver] Clipboard overlay is enabled; starting ClipboardOverlayService...");

ClipboardOverlayService.start(context);

}else{

AppLog.w("[WARN] [BootReceiver] Clipboard overlay is enabled but the overlay permission is missing; turning it off...");

ClipboardPrefs.setBool(context,ClipboardPrefs.OVERLAY_ENABLED,false);
}
}

if(widgetEnabled&&!notificationEnabled){

AppLog.w(
"[INFO] [BootReceiver] Widget service is enabled but the notification service is disabled; widgets will stay frozen..."
);
}
}

private void startBatteryService(
Context context
){

Intent serviceIntent=
new Intent(
context,
BatteryForegroundService.class
);

try{

if(Build.VERSION.SDK_INT>=26){

AppLog.w(
"[INFO] [BootReceiver] Starting BatteryForegroundService with startForegroundService()..."
);

context.startForegroundService(
serviceIntent
);

}else{

AppLog.w(
"[INFO] [BootReceiver] Starting BatteryForegroundService with startService()..."
);

context.startService(
serviceIntent
);
}

AppLog.w(
"[INFO] [BootReceiver] BatteryForegroundService start requested successfully..."
);

}catch(Exception e){

AppLog.w(
"[ERROR] [BootReceiver] Unable to start BatteryForegroundService: "+
(e.getMessage()==null
?"Unknown error"
:e.getMessage())+
"..."
);
}
}

private void startTimeAnnouncer(
Context context
){

Intent serviceIntent=
new Intent(
context,
TimeAnnouncerService.class
);

try{

AppLog.w(
"[INFO] [BootReceiver] Starting TimeAnnouncerService with startService()..."
);

context.startService(
serviceIntent
);

AppLog.w(
"[INFO] [BootReceiver] TimeAnnouncerService start requested successfully..."
);

}catch(Exception e){

AppLog.w(
"[ERROR] [BootReceiver] Unable to start TimeAnnouncerService: "+
(e.getMessage()==null
?"Unknown error"
:e.getMessage())+
"..."
);
}
}

}
