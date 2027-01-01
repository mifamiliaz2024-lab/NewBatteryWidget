package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/**
 * Invisible: does what a launcher shortcut asks and closes right away, so the app itself never opens.
 */
public class ShortcutActionActivity extends Activity{

@Override
protected void onCreate(Bundle savedInstanceState){
super.onCreate(savedInstanceState);

try{
handle(getIntent());
}catch(Throwable t){
AppLog.w("[ERROR] [ShortcutAction] Failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

finish();
}

private void handle(Intent intent){
if(intent==null||intent.getAction()==null){
return;
}

Context app=getApplicationContext();
String action=intent.getAction();

ExtraSettings.init(app);

Boolean fmbNow=null;

if(AppShortcuts.ACTION_FMB.equals(action)){
fmbNow=toggleFloatingMuteButton(app);
}else if(AppShortcuts.ACTION_ALT_VOLUMES.equals(action)){
toggleAltVolumes(app);
}else if(AppShortcuts.ACTION_UNPLUG_ALARM.equals(action)){
toggleUnplugAlarm(app);
}

AppShortcuts.refresh(app,fmbNow);
}

/** Returns what the button is now (true = showing), or null when nothing changed. */
private Boolean toggleFloatingMuteButton(Context app){
// What counts is whether the button is really there, not only the saved switch (after Terminate it is saved as on)
boolean showing=FloatingMuteService.isEnabledInPrefs(app)&&AppShortcuts.isServiceRunning(app,FloatingMuteService.class);
boolean nowShowing;

if(showing){
FloatingMuteService.setEnabledInPrefs(app,false);
FloatingMuteService.stop(app);
CustomToast.show(app,"Floating Multi-action Button disabled");
nowShowing=false;
}else if(!FloatingMuteService.canDraw(app)){
CustomToast.show(app,"Allow Display over other apps for this app first");
return null;
}else{
FloatingMuteService.setEnabledInPrefs(app,true);
FloatingMuteService.start(app);
CustomToast.show(app,"Floating Multi-action Button enabled");
nowShowing=true;
}

// If the app is open in the background, its switch follows
try{
Intent changed=new Intent(FloatingMuteService.ACTION_STATE_CHANGED);
changed.setPackage(app.getPackageName());
app.sendBroadcast(changed);
}catch(Exception ignored){
}

return Boolean.valueOf(nowShowing);
}

private void toggleUnplugAlarm(Context app){
if(UnplugAlarm.isActive(app)){
UnplugAlarm.deactivate(app);
EventEffects.onAlarmDisarmed(app);
CustomToast.show(app,"Anti-Theft Alarm Deactivated");
return;
}

String problem=UnplugAlarm.activate(app);

if(problem!=null){
CustomToast.show(app,"Anti-Theft Alarm not activated: "+problem);
return;
}

// Armed: the plugged-in vibration and Sound11 at 80% volume
EventEffects.onAlarmArmed(app);

if(AppShortcuts.isServiceRunning(app,BatteryForegroundService.class)){
CustomToast.show(app,"Anti-Theft Alarm Activated");
return;
}

// Unplugging is detected by the notification service: start it again if it was only stopped (Terminate)
boolean serviceWanted=app.getSharedPreferences("nbw3_prefs",Context.MODE_PRIVATE).getBoolean("notification_service_enabled",true);

if(serviceWanted){
try{
Intent start=new Intent(app,BatteryForegroundService.class);

if(android.os.Build.VERSION.SDK_INT>=26){
app.startForegroundService(start);
}else{
app.startService(start);
}

CustomToast.show(app,"Anti-Theft Alarm Activated");
return;
}catch(Exception e){
AppLog.w("[ERROR] [ShortcutAction] Could not start the notification service: "+e.getMessage());
}
}

CustomToast.show(app,"Anti-Theft Alarm Activated, but the notification service is off, so unplugging cannot be detected");
}

private void toggleAltVolumes(Context app){
ExtraSettings.Values values=ExtraSettings.getValues();
boolean enable=!values.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED);

values.setBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED,enable);
ExtraSettings.saveValues(values);
PhoneUseMonitor.sync(app);

CustomToast.show(app,enable?"ALT Volumes enabled":"ALT Volumes disabled");
}
}
