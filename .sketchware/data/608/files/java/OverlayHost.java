package com.mifamiliaz.nbw3;

import android.app.KeyguardManager;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.WindowManager;
import java.util.ArrayList;

/**
 * Where an overlay window lives: in the accessibility service (Android does not hide its windows) or in the app.
 * While the phone is locked nothing stays in the service, so the lock screen covers every overlay.
 */
final class OverlayHost{

private static final class Entry{
final View view;
final int setting;
Entry(View view,int setting){
this.view=view;
this.setting=setting;
}
}

private static final ArrayList<Entry> windows=new ArrayList<Entry>();
private static final Handler main=new Handler(Looper.getMainLooper());
private static Context app;
static boolean screenOff=false;

/** The running Touch & App Detector when the setting is on and the phone is unlocked, else the fallback. */
static Context context(Context fallback,int setting){
// "Notification Alerts over lockscreen": only an accessibility window can be seen there
if(Build.VERSION.SDK_INT>=22&&setting==ExtraSettings.ALERT_ACCESSIBILITY&&AlertPrefs.flag(fallback,"lockscreen",false)){
Context detector=TouchAppDetectService.running();
if(detector!=null){
return detector;
}
}
if(Build.VERSION.SDK_INT>=22&&!screenOff){
ExtraSettings.init(fallback);
Context service=ExtraSettings.getBool(setting)?TouchAppDetectService.running():null;
KeyguardManager keyguard=(KeyguardManager)fallback.getSystemService(Context.KEYGUARD_SERVICE);
if(service!=null&&(keyguard==null||!keyguard.isKeyguardLocked())){
return service;
}
}
return fallback;
}

static WindowManager manager(Context host){
return (WindowManager)host.getSystemService(Context.WINDOW_SERVICE);
}

static int type(Context host){
if(host instanceof TouchAppDetectService){
return WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
}
return Build.VERSION.SDK_INT>=26
?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:WindowManager.LayoutParams.TYPE_PHONE;
}

/** Adds an overlay window where it belongs right now, and remembers it for later moves. */
static void add(Context context,int setting,View view,WindowManager.LayoutParams params){
app=context.getApplicationContext();
prune();
Context host=context(app,setting);
params.type=type(host);
params.token=null;
manager(host).addView(view,params);
windows.add(new Entry(view,setting));
}

private static void prune(){
for(int i=windows.size()-1;i>=0;i--){
if(windows.get(i).view.getParent()==null){
windows.remove(i);
}
}
}

/** Lock, unlock, the detector switched on or off, or a setting applied: move what is in the wrong place. */
static void changed(){
main.post(new Runnable(){
@Override
public void run(){
prune();
for(Entry entry:new ArrayList<Entry>(windows)){
move(entry);
}
}
});
}

private static void move(Entry entry){
try{
WindowManager.LayoutParams params=(WindowManager.LayoutParams)entry.view.getLayoutParams();
Context host=context(app,entry.setting);
int wanted=type(host);
if(params.type==wanted){
return;
}
manager(app).removeViewImmediate(entry.view);
params.type=wanted;
params.token=null;
manager(host).addView(entry.view,params);
}catch(Exception error){
AppLog.w("[WARN] [OverlayHost] Could not move a window: "+error);
}
}
}
