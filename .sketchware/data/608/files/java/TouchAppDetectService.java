package com.mifamiliaz.nbw3;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashMap;
import java.util.HashSet;

/**
 * "Touch & App Detector": the first way the app notices (1) that the phone is being used (taps,
 * scrolls, typing, touch start/end) for the phone-in-use volume limit and Auto-activate, and (2)
 * which app just came to the front, for the Auto-Rotate Helper.
 *
 * It does NOT read the screen: the service is declared without access to window content, and the
 * code only looks at the type of an event, the package name and the window class of an app that
 * came to the front. Nothing is stored. Copy Screen Text has its own separate service
 * (ScreenTextService) and is not touched by this one.
 *
 * When this service is not turned on in Accessibility settings, the app uses the touch overlay and
 * Usage access like before.
 */
public class TouchAppDetectService extends AccessibilityService{

private static final String PREFS="touch_detect_prefs";
private static final String KEY_ALSO_OVERLAY="also_use_overlay";

private static final long TOUCH_NOTIFY_MS=300L;
private static final long SETTINGS_REPEAT_MS=60000L;
private static final int ACTIVITY_CACHE_MAX=300;

private static volatile TouchAppDetectService instance=null;
private static long lastSettingsOpenMs=0L;

private long lastTouchNotifyMs=0L;

// Real touches: scroll and text events only count while a finger is down or just lifted (apps can fire them by themselves)
private boolean fingerDown=false;
private long fingerDownMs=0L;
private long lastRealTouchMs=-100000L;
private static final long SCROLL_AFTER_TOUCH_MS=2000L;
private static final long FINGER_DOWN_MAX_MS=30000L;
private final HashSet<Integer> seenTypes=new HashSet<Integer>();
private final HashMap<String,Boolean> activityCache=new HashMap<String,Boolean>();

// ===================== Status =====================

/** The running service, or null. Only it can add accessibility overlay windows. */
static TouchAppDetectService running(){
return instance;
}

/** True while Android has the service running (turned on in Accessibility settings). */
public static boolean isConnected(){
return instance!=null;
}

/** True when the service is turned on in Accessibility settings (it may still be starting). */
public static boolean isEnabled(Context context){
if(instance!=null){
return true;
}

try{
String enabled=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

if(enabled==null||enabled.length()==0){
return false;
}

ComponentName name=new ComponentName(context,TouchAppDetectService.class);
String full=name.flattenToString();
String shortName=name.flattenToShortString();

for(String part:enabled.split(":")){
if(part.equalsIgnoreCase(full)||part.equalsIgnoreCase(shortName)){
return true;
}
}
}catch(Throwable ignored){
}

return false;
}

// ===================== "Also use the overlay" checkbox =====================

/** True when the touch overlay should keep running even while this service is on. */
public static boolean isAlsoOverlayWanted(Context context){
try{
return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getBoolean(KEY_ALSO_OVERLAY,false);
}catch(Throwable t){
return false;
}
}

public static void setAlsoOverlayWanted(Context context,boolean wanted){
try{
SharedPreferences.Editor editor=context.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit();
editor.putBoolean(KEY_ALSO_OVERLAY,wanted);
editor.apply();
}catch(Throwable ignored){
}
}

// ===================== Settings screens =====================

public static void openAccessibilitySettings(Context context){
try{
Intent intent=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
context.startActivity(intent);
}catch(Throwable t){
AppLog.w("[WARN] [TouchAppDetect] Could not open Accessibility settings: "+t.getClass().getSimpleName()+"...");
}
}

public static void openAppInfo(Context context){
try{
Intent intent=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.getPackageName()));
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
context.startActivity(intent);
}catch(Throwable t){
AppLog.w("[WARN] [TouchAppDetect] Could not open App info: "+t.getClass().getSimpleName()+"...");
}
}

// The GRANT button takes turns: Accessibility settings, then this app's App info (where the 3 dots menu has
// "Allow restricted settings" when the switch is greyed out), then Accessibility settings again, and so on.
private static boolean nextOpensAppInfo=false;

// The part of the package name after the last dot (com.mifamiliaz.nbw3 -> nbw3)
private static String shortPackageName(Context context){
String name=context.getPackageName();
int dot=name.lastIndexOf('.');

return dot>=0&&dot<name.length()-1?name.substring(dot+1):name;
}

public static void promptEnable(Context context){
if(nextOpensAppInfo){
nextOpensAppInfo=false;

if(Build.VERSION.SDK_INT>=33){
CustomToast.show(context,"Switch greyed out? Tap the 3 dots here and choose Allow restricted settings");
}else{
CustomToast.show(context,"App info opened. Press GRANT again to go back to Accessibility");
}

openAppInfo(context);
return;
}

nextOpensAppInfo=true;
CustomToast.show(context,"Turn on "+shortPackageName(context)+": Touch and App Detector in Accessibility");
openAccessibilitySettings(context);
}

// ===================== Service =====================

@Override
protected void onServiceConnected(){
super.onServiceConnected();
instance=this;
watchLock(true);
seenTypes.clear();
AppLog.w("[INFO] [TouchAppDetect] Accessibility service connected...");
PhoneUseMonitor.onDetectorChanged();
ActivityRecorder.onServiceConnected(getApplicationContext());
OverlayHost.changed();
}

private android.content.BroadcastReceiver lockReceiver;

// Overlays leave this service while the phone is locked
private void watchLock(boolean on){
try{
if(lockReceiver!=null){
unregisterReceiver(lockReceiver);
lockReceiver=null;
}
if(!on){
OverlayHost.screenOff=false;
return;
}
android.os.PowerManager power=(android.os.PowerManager)getSystemService(POWER_SERVICE);
OverlayHost.screenOff=power!=null&&!power.isInteractive();
lockReceiver=new android.content.BroadcastReceiver(){
@Override
public void onReceive(android.content.Context context,Intent intent){
OverlayHost.screenOff=Intent.ACTION_SCREEN_OFF.equals(intent.getAction());
OverlayHost.changed();
}
};
android.content.IntentFilter filter=new android.content.IntentFilter(Intent.ACTION_SCREEN_OFF);
filter.addAction(Intent.ACTION_SCREEN_ON);
filter.addAction(Intent.ACTION_USER_PRESENT);
registerReceiver(lockReceiver,filter);
}catch(Exception error){
AppLog.w("[WARN] [TouchAppDetect] Lock watch: "+error);
}
}

@Override
public boolean onUnbind(Intent intent){
if(instance==this){
watchLock(false);
instance=null;
OverlayHost.changed();
AppLog.w("[INFO] [TouchAppDetect] Accessibility service disconnected...");
PhoneUseMonitor.onDetectorChanged();
}

return super.onUnbind(intent);
}

@Override
public void onDestroy(){
if(instance==this){
watchLock(false);
instance=null;
OverlayHost.changed();
PhoneUseMonitor.onDetectorChanged();
}

super.onDestroy();
}

/**
 * Hardware keys, only to see the volume buttons: while "Peek once when a volume button is pressed" (FMB invisible state) is on,
 * the first press of a button tells the Floating Multi-action Button to peek. Held buttons (repeats) and releases are ignored, and
 * no key is ever swallowed: the volume changes as always. Nothing is stored.
 */
@Override
protected boolean onKeyEvent(KeyEvent event){
try{
if(event!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.getRepeatCount()==0){
int code=event.getKeyCode();

if(code==KeyEvent.KEYCODE_VOLUME_UP||code==KeyEvent.KEYCODE_VOLUME_DOWN){
ExtraSettings.init(getApplicationContext());

if(ExtraSettings.getBool(ExtraSettings.FMB_INV_PEEK_VOLUME)){
FloatingMuteService.volumeKeyPressed();
}
}
}
}catch(Throwable t){
AppLog.w("[ERROR] [TouchAppDetect] Key event failed: "+t.getClass().getSimpleName()+"...");
}

return false;
}

@Override
public void onInterrupt(){
}

@Override
public void onAccessibilityEvent(AccessibilityEvent event){
if(event==null||AppShortcuts.isTerminated(this)){
return;
}

try{
int type=event.getEventType();

// The first event of each kind is logged, to see on this phone which kinds really arrive
if(seenTypes.add(type)){
AppLog.w("[INFO] [TouchAppDetect] First event of type "+AccessibilityEvent.eventTypeToString(type)+"...");
}

switch(type){
case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
handleWindowChange(event);
break;

case AccessibilityEvent.TYPE_TOUCH_INTERACTION_START:
fingerDown=true;
fingerDownMs=SystemClock.elapsedRealtime();
lastRealTouchMs=fingerDownMs;
noteTouch();
break;

case AccessibilityEvent.TYPE_TOUCH_INTERACTION_END:
fingerDown=false;
lastRealTouchMs=SystemClock.elapsedRealtime();
noteTouch();
break;

case AccessibilityEvent.TYPE_VIEW_CLICKED:
case AccessibilityEvent.TYPE_VIEW_LONG_CLICKED:
lastRealTouchMs=SystemClock.elapsedRealtime();
noteTouch();
break;

case AccessibilityEvent.TYPE_VIEW_SCROLLED:
case AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED:
if(isTouching()){
noteTouch();
}
break;

default:
break;
}
}catch(Throwable t){
AppLog.w("[ERROR] [TouchAppDetect] Event failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

// A finger is on the screen (or was a moment ago): scroll and typing events are then the person's
private boolean isTouching(){
long now=SystemClock.elapsedRealtime();

if(fingerDown&&now-fingerDownMs<FINGER_DOWN_MAX_MS){
return true;
}

return now-lastRealTouchMs<SCROLL_AFTER_TOUCH_MS;
}

private void noteTouch(){
long now=SystemClock.elapsedRealtime();

if(now-lastTouchNotifyMs<TOUCH_NOTIFY_MS){
return;
}

lastTouchNotifyMs=now;
LastActivityTracker.onAccessibilityActivity(getApplicationContext());
PhoneUseMonitor.accessibilityTouched();
ActivityRecorder.onTouch(getApplicationContext());
}

/** An app came to the front: tell the Auto-Rotate Helper. Popups, toasts and overlays are skipped. */
private void handleWindowChange(AccessibilityEvent event){
CharSequence packageText=event.getPackageName();
CharSequence classText=event.getClassName();

if(packageText==null||classText==null){
return;
}

String pkg=packageText.toString();
String cls=classText.toString();

if(!isActivityWindow(pkg,cls)){
return;
}

LastActivityTracker.onAppInFront(getApplicationContext(),pkg);
AutoRotateEngine.onAppInFront(pkg);
ActivityRecorder.onAppInFront(getApplicationContext(),pkg);
}

/** True when the window class is an activity (a real app screen) and not a dialog, popup or overlay. */
private boolean isActivityWindow(String pkg,String cls){
String key=pkg+"/"+cls;
Boolean cached=activityCache.get(key);

if(cached!=null){
return cached.booleanValue();
}

boolean result;

try{
getPackageManager().getActivityInfo(new ComponentName(pkg,cls),0);
result=true;
}catch(Throwable t){
// Not found (or hidden from this app): accept only names that look like an activity of an app
result=!cls.startsWith("android.")&&!cls.startsWith("androidx.")&&!cls.startsWith("com.android.internal.")&&cls.contains("Activity");
}

if(activityCache.size()>=ACTIVITY_CACHE_MAX){
activityCache.clear();
}

activityCache.put(key,Boolean.valueOf(result));
return result;
}
}
