package com.mifamiliaz.nbw3;

import android.app.ActivityManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/**
 * The app shortcuts of the launcher icon (long-press the icon): Android's own App Shortcuts,
 * shown by the launcher in its native popup, like the recent contacts of a chat app.
 * They are dynamic shortcuts so the first two can say Enable or Disable depending on the current state.
 */
public class AppShortcuts{

public static final String COFFEE_URL="https://www.paypal.com/ncp/payment/LFM832W6QEWUA";

public static final String ACTION_FMB="com.mifamiliaz.nbw3.SHORTCUT_TOGGLE_FMB";
public static final String ACTION_ALT_VOLUMES="com.mifamiliaz.nbw3.SHORTCUT_TOGGLE_ALT_VOLUMES";
public static final String ACTION_UNPLUG_ALARM="com.mifamiliaz.nbw3.SHORTCUT_TOGGLE_UNPLUG_ALARM";

private static final int COLOR_ON=0xFF2E9E5B;
private static final int COLOR_OFF=0xFFC0392B;
private static final int COLOR_ALT_ON=0xFF1E88E5;
private static final int COLOR_ALT_OFF=0xFF607D8B;
private static final int COLOR_ALARM_OFF=0xFF8E24AA;
private static final int COLOR_ALARM_ON=0xFFC62828;
private static final int COLOR_COFFEE=0xFF8D6E63;

// The state the published shortcuts show: nothing is rebuilt or sent to the launcher while it is the same
private static String lastPublishedState=null;

/** Publishes the shortcuts (safe to call often: it does nothing unless something changed; nothing before Android 7.1). */
public static void refresh(Context context){
refresh(context,null);
}

/** fmbRunning: what the Floating Multi-action Button state is right now, when the caller has just changed it (null = look it up). */
public static void refresh(Context context,Boolean fmbRunning){
if(Build.VERSION.SDK_INT<25||context==null){
return;
}

try{
Context app=context.getApplicationContext()!=null?context.getApplicationContext():context;
ExtraSettings.init(app);

ShortcutManager manager=(ShortcutManager)app.getSystemService(Context.SHORTCUT_SERVICE);

if(manager==null){
return;
}

// On means really showing: enabled in the settings and the service running (after Terminate it is not)
boolean fmbOn=fmbRunning!=null
?fmbRunning.booleanValue()
:(FloatingMuteService.isEnabledInPrefs(app)&&isServiceRunning(app,FloatingMuteService.class));
boolean altOn=ExtraSettings.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED);
boolean alarmOn=UnplugAlarm.isActive(app);

String state=fmbOn+","+altOn+","+alarmOn;

if(state.equals(lastPublishedState)){
return;
}

List<ShortcutInfo> list=new ArrayList<ShortcutInfo>();

list.add(build(app,"fmb",
fmbOn?"Disable FMB":"Enable FMB",
fmbOn?"Disable FMB":"Enable FMB",
makeIcon(app,R.drawable.ic_shortcut_mute,fmbOn?COLOR_OFF:COLOR_ON),
action(app,ACTION_FMB),0));

list.add(build(app,"alt_volumes",
altOn?"Disable ALT Volumes":"Enable ALT Volumes",
altOn?"Disable ALT Volumes":"Enable ALT Volumes",
makeIcon(app,R.drawable.ic_shortcut_tune,altOn?COLOR_ALT_OFF:COLOR_ALT_ON),
action(app,ACTION_ALT_VOLUMES),1));

list.add(build(app,"unplug_alarm",
alarmOn?"Disable Alarm":"Enable Alarm",
alarmOn?"Disable Unplug Alarm":"Enable Unplug Alarm",
makeIcon(app,R.drawable.ic_shortcut_shield,alarmOn?COLOR_ALARM_ON:COLOR_ALARM_OFF),
action(app,ACTION_UNPLUG_ALARM),2));

Intent coffee=new Intent(Intent.ACTION_VIEW,Uri.parse(COFFEE_URL));
list.add(build(app,"coffee",
"Coffee",
"Buy Me a Coffee",
makeIcon(app,R.drawable.ic_shortcut_cup,COLOR_COFFEE),
coffee,3));

if(manager.setDynamicShortcuts(list)){
lastPublishedState=state;
}
}catch(Throwable t){
AppLog.w("[WARN] [AppShortcuts] Could not publish the shortcuts: "+t.getClass().getSimpleName());
}
}

private static Intent action(Context context,String action){
Intent intent=new Intent(context,ShortcutActionActivity.class);
intent.setAction(action);
return intent;
}

private static ShortcutInfo build(Context context,String id,String shortLabel,String longLabel,Icon icon,Intent intent,int rank){
return new ShortcutInfo.Builder(context,id)
.setShortLabel(shortLabel)
.setLongLabel(longLabel)
.setIcon(icon)
.setIntent(intent)
.setRank(rank)
.build();
}

// A round, single-color icon with a white symbol (the launcher cuts it to its own round shape)
private static Icon makeIcon(Context context,int drawableRes,int background){
float density=context.getResources().getDisplayMetrics().density;
int size=Math.max(216,Math.round(108*density));

Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
Canvas canvas=new Canvas(bitmap);

Drawable glyph=context.getResources().getDrawable(drawableRes);
int glyphSize=Math.round(size*0.42f);
int offset=(size-glyphSize)/2;
glyph.setBounds(offset,offset,offset+glyphSize,offset+glyphSize);

if(Build.VERSION.SDK_INT>=26){
canvas.drawColor(background);
glyph.draw(canvas);
return Icon.createWithAdaptiveBitmap(bitmap);
}

Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
paint.setColor(background);
canvas.drawCircle(size/2f,size/2f,size*0.46f,paint);
glyph.draw(canvas);
return Icon.createWithBitmap(bitmap);
}

// ===================== Services (used by the TERMINATE THE APP button) =====================

// Android keeps Accessibility and notification listener services bound (and restarts the app for them), so they
// cannot be stopped from here: they check this saved flag and do nothing until the app is started again.
public static boolean isTerminated(Context context){
return context.getSharedPreferences("nbw3_prefs",Context.MODE_PRIVATE).getBoolean("app_terminated",false);
}

public static void setTerminated(Context context,boolean terminated){
context.getSharedPreferences("nbw3_prefs",Context.MODE_PRIVATE).edit().putBoolean("app_terminated",terminated).commit();
}

public static boolean isServiceRunning(Context context,Class<?> serviceClass){
try{
ActivityManager am=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);

if(am==null){
return false;
}

for(ActivityManager.RunningServiceInfo info:am.getRunningServices(Integer.MAX_VALUE)){
if(serviceClass.getName().equals(info.service.getClassName())){
return true;
}
}
}catch(Exception ignored){
}

return false;
}

/** The overlay button (sound is put back first) and the screen capture; only if they are running. */
public static void stopFloatingServices(Context context){
try{
if(isServiceRunning(context,FloatingMuteService.class)){
FloatingMuteService.stop(context);
}
}catch(Exception ignored){
}

ScreenCaptureService.stop(context);

try{
ClipboardOverlayService.stop(context);
}catch(Exception ignored){
}
}
}
