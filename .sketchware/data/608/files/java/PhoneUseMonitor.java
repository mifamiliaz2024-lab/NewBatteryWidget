package com.mifamiliaz.nbw3;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;

/**
 * Knows whether the user is using the phone right now: the screen is on, the phone is unlocked
 * and there was a touch, an unlock or a screen-on within the chosen idle time.
 *
 * It also does Auto-activate: once there has been no touch for the chosen time (or the screen is
 * off or locked for that long), Repeat Unplugged Alert is switched on (saved like any other
 * setting). Auto-activate 0 = off.
 *
 * It only runs while "limit the volume while the phone is in use" is on. Touches are noticed
 * first by the Touch & App Detector accessibility service (taps, scrolls, typing, touch start and
 * end; it never reads the screen). When that service is not on, or when the "also use the overlay"
 * checkbox is ticked, a 1 pixel invisible window (the overlay permission the app already uses)
 * that is told about touches outside of itself is used too. Either gives the time of a touch,
 * never what was touched or typed. Without both only unlocks and screen-ons are noticed.
 */
public final class PhoneUseMonitor{

private static final Handler MAIN=new Handler(Looper.getMainLooper());

private static Context appContext=null;
private static boolean started=false;
private static long lastInteractionMs=0L;// SystemClock.elapsedRealtime(), 0 = never

private static final String ACTION_AUTO_ACTIVATE="com.mifamiliaz.nbw3.PHONE_USE_AUTO_ACTIVATE";

private static BroadcastReceiver receiver=null;
private static BroadcastReceiver alarmReceiver=null;
private static Runnable changedListener=null;
private static View touchView=null;
private static WindowManager windowManager=null;
private static String touchSourceLogged="";

private PhoneUseMonitor(){}

// ===================== Public =====================

/** Starts or stops the monitor to match the setting. Safe to call at any time. */
public static synchronized void sync(Context context){
try{
if(context==null){
return;
}

ExtraSettings.init(context);

// Runs for the phone-use limit and also for the Last Activity line in the notification
if(ExtraSettings.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED)
||ExtraSettings.getBool(ExtraSettings.SHOW_LAST_ACTIVITY)){
start(context);
}else{
stop();
}
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Could not update the monitor: "+e+"...");
}
}

/** True when the phone is in use (only ever true while the setting is on). */
public static synchronized boolean isInUse(Context context){
try{
if(context==null){
return false;
}

ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED)){
return false;
}

if(!started){
// Not started yet (nothing called sync): start now, a phone that is on and unlocked counts as in use
start(context);
}

if(!isScreenOnAndUnlocked(appContext!=null?appContext:context)){
return false;
}

if(lastInteractionMs==0L){
return false;
}

long idleMs=ExtraSettings.getInt(ExtraSettings.PHONE_USE_IDLE_S)*1000L;

return SystemClock.elapsedRealtime()-lastInteractionMs<=idleMs;
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Could not read the phone use: "+e+"...");
return false;
}
}

/**
 * The highest volume (percent) the app may use for this event right now, or -1 when there is
 * no limit (setting off, or the phone is not in use). limitSettingId is one of the
 * PHONE_USE_*_PCT settings.
 */
public static int limitPercent(Context context,int limitSettingId){
try{
if(!isInUse(context)){
return -1;
}

return ExtraSettings.getInt(limitSettingId);
}catch(Exception e){
return -1;
}
}

// ===================== Start / stop =====================

private static void start(Context context){
if(started){
return;
}

appContext=context.getApplicationContext()!=null?context.getApplicationContext():context;
started=true;

receiver=new BroadcastReceiver(){
@Override
public void onReceive(Context c,Intent intent){
String action=intent!=null?intent.getAction():null;

if(Intent.ACTION_USER_PRESENT.equals(action)){
// An unlock is the person using the phone
touched(true);
}else if(Intent.ACTION_SCREEN_ON.equals(action)){
// The screen can turn on by itself (a notification): not Last Activity
touched(false);
}else if(Intent.ACTION_SCREEN_OFF.equals(action)){
// Not in use any more: the Auto-activate time starts counting now (not Last Activity: no touch happened)
rescheduleAutoActivate();
}
}
};

IntentFilter filter=new IntentFilter();
filter.addAction(Intent.ACTION_USER_PRESENT);
filter.addAction(Intent.ACTION_SCREEN_ON);
filter.addAction(Intent.ACTION_SCREEN_OFF);

try{
appContext.registerReceiver(receiver,filter);
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Could not listen for unlock and screen-on: "+e+"...");
}

// Auto-activate: an alarm (works while the phone sleeps), and a re-check whenever settings are saved
alarmReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context c,Intent intent){
autoActivateNow();
}
};

try{
IntentFilter alarmFilter=new IntentFilter(ACTION_AUTO_ACTIVATE);

if(Build.VERSION.SDK_INT>=33){
appContext.registerReceiver(alarmReceiver,alarmFilter,4);// 4 = RECEIVER_NOT_EXPORTED
}else{
appContext.registerReceiver(alarmReceiver,alarmFilter);
}
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Could not listen for the Auto-activate alarm: "+e+"...");
}

changedListener=new Runnable(){
@Override
public void run(){
rescheduleAutoActivate();
}
};

ExtraSettings.addOnChangedListener(changedListener);

// Starting while the phone is on and unlocked: it is in use right now
if(isScreenOnAndUnlocked(appContext)){
touched(false);
}

updateTouchSources();
rescheduleAutoActivate();

AppLog.w("[INFO] [PhoneUseMonitor] Started...");
}

private static void stop(){
if(!started){
return;
}

started=false;
lastInteractionMs=0L;

cancelAutoActivate();

if(changedListener!=null){
ExtraSettings.removeOnChangedListener(changedListener);
changedListener=null;
}

try{
if(receiver!=null&&appContext!=null){
appContext.unregisterReceiver(receiver);
}
}catch(Exception ignored){}

receiver=null;

try{
if(alarmReceiver!=null&&appContext!=null){
appContext.unregisterReceiver(alarmReceiver);
}
}catch(Exception ignored){}

alarmReceiver=null;

removeTouchWindow();
touchSourceLogged="";

AppLog.w("[INFO] [PhoneUseMonitor] Stopped...");
}

// record: also counts as Last Activity (a touch on the overlay, an unlock); screen on and starting do not
private static void touched(boolean record){
lastInteractionMs=SystemClock.elapsedRealtime();

if(record&&appContext!=null){
LastActivityTracker.onAccessibilityActivity(appContext);
}

rescheduleAutoActivate();
}

/** True while the invisible overlay touch window is on screen. */
public static boolean isOverlayActive(){
return touchView!=null;
}

/** A tap, scroll or typing noticed by the Touch & App Detector accessibility service. */
public static void accessibilityTouched(){
if(started){
// The service has already told Last Activity
touched(false);
}
}

/**
 * The accessibility service connected or disconnected, or the "also use the overlay" checkbox
 * changed: choose the touch sources again. Safe to call at any time.
 */
public static void onDetectorChanged(){
MAIN.post(new Runnable(){
@Override
public void run(){
synchronized(PhoneUseMonitor.class){
updateTouchSources();
}
}
});
}

/**
 * Accessibility first: while the Touch & App Detector is connected the overlay window is not
 * needed, unless the checkbox asks for both. Without the service the overlay is used.
 */
private static void updateTouchSources(){
Context context=appContext;

if(!started||context==null){
return;
}

boolean accessibility=TouchAppDetectService.isConnected();
boolean both=TouchAppDetectService.isAlsoOverlayWanted(context);
String source=accessibility?(both?"Accessibility and overlay":"Accessibility"):"Overlay";

if(!source.equals(touchSourceLogged)){
touchSourceLogged=source;
AppLog.w("[INFO] [PhoneUseMonitor] Touch detection: "+source+"...");
}

if(!accessibility||both){
addTouchWindow();
}else{
removeTouchWindow();
}
}

// ===================== Auto-activate =====================

// A touch is only noticed when the finger goes down, not while it scrolls or holds. This extra time
// keeps a long scroll or hold from making Auto-activate fire too early (screen on only).
private static final long GESTURE_ALLOWANCE_MS=2000L;

private static final Runnable AUTO_ACTIVATE_RUNNABLE=new Runnable(){
@Override
public void run(){
autoActivateNow();
}
};

private static PendingIntent autoActivateIntent(Context context){
Intent intent=new Intent(ACTION_AUTO_ACTIVATE);
intent.setPackage(context.getPackageName());

int flags=PendingIntent.FLAG_UPDATE_CURRENT;

if(Build.VERSION.SDK_INT>=23){
flags|=PendingIntent.FLAG_IMMUTABLE;
}

return PendingIntent.getBroadcast(context,7202,intent,flags);
}

private static boolean autoScheduled=false;// an Auto-activate timer/alarm is waiting

private static void cancelAutoActivate(){
MAIN.removeCallbacks(AUTO_ACTIVATE_RUNNABLE);
autoScheduled=false;

try{
if(appContext!=null){
AlarmManager alarms=(AlarmManager)appContext.getSystemService(Context.ALARM_SERVICE);

if(alarms!=null){
alarms.cancel(autoActivateIntent(appContext));
}
}
}catch(Exception ignored){}
}

/**
 * (Re)starts the Auto-activate countdown: it counts from the moment the phone is not in use
 * (screen off or locked, or no touch for the idle time) and ends by switching Repeat Unplugged
 * Alert on. Does nothing while it is off (0), the monitor is off, or the alert is already on.
 */
private static synchronized void rescheduleAutoActivate(){
try{
MAIN.removeCallbacks(AUTO_ACTIVATE_RUNNABLE);

boolean skip=!started||appContext==null;
int seconds=0;

if(!skip){
ExtraSettings.init(appContext);
seconds=ExtraSettings.getInt(ExtraSettings.AUTO_ACTIVATE_S);
skip=seconds<=0||ExtraSettings.getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT)
||!ExtraSettings.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED);
}

if(skip){
// Off, or nothing left to do: only clean up when something is waiting (touches come often)
if(autoScheduled){
cancelAutoActivate();
}

return;
}

long now=SystemClock.elapsedRealtime();
long idleFrom;

// The Auto-activate time counts from the last touch (or from the screen turning off / locking)
if(!isScreenOnAndUnlocked(appContext)||lastInteractionMs==0L){
idleFrom=now;
}else{
idleFrom=lastInteractionMs;
}

long allowance=(idleFrom==now)?0L:GESTURE_ALLOWANCE_MS;
long delayMs=Math.max(0L,idleFrom+seconds*1000L+allowance-now);

// A short timer while the phone is awake, plus an alarm that also fires while it sleeps
MAIN.postDelayed(AUTO_ACTIVATE_RUNNABLE,delayMs);
autoScheduled=true;
AppLog.w("[INFO] [PhoneUseMonitor] Auto-activate set: Repeat Unplugged Alert switches on in "+(delayMs/1000L)+" s if the phone is not used...");

AlarmManager alarms=(AlarmManager)appContext.getSystemService(Context.ALARM_SERVICE);

if(alarms!=null){
long at=System.currentTimeMillis()+delayMs;
PendingIntent pending=autoActivateIntent(appContext);

if(Build.VERSION.SDK_INT>=23){
alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pending);
}else{
alarms.set(AlarmManager.RTC_WAKEUP,at,pending);
}
}
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Could not schedule Auto-activate: "+e+"...");
}
}

private static synchronized void autoActivateNow(){
try{
if(!started||appContext==null){
return;
}

ExtraSettings.init(appContext);

if(ExtraSettings.getInt(ExtraSettings.AUTO_ACTIVATE_S)<=0||ExtraSettings.getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT)){
return;
}

long now=SystemClock.elapsedRealtime();
long idleMs=ExtraSettings.getInt(ExtraSettings.AUTO_ACTIVATE_S)*1000L;

if(isScreenOnAndUnlocked(appContext)&&lastInteractionMs!=0L&&now-lastInteractionMs<idleMs+GESTURE_ALLOWANCE_MS){
// Used again in the meantime: count again from the last touch
rescheduleAutoActivate();
return;
}

ExtraSettings.Values values=ExtraSettings.getValues();
values.setBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT,true);
ExtraSettings.saveValues(values);

cancelAutoActivate();
AppLog.w("[INFO] [PhoneUseMonitor] Auto-activate: Repeat Unplugged Alert switched on, the phone was not in use...");
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Auto-activate failed: "+e+"...");
}
}

// ===================== Screen state =====================

private static boolean isScreenOnAndUnlocked(Context context){
try{
PowerManager power=(PowerManager)context.getSystemService(Context.POWER_SERVICE);

if(power==null){
return false;
}

boolean on=Build.VERSION.SDK_INT>=20?power.isInteractive():power.isScreenOn();

if(!on){
return false;
}

KeyguardManager keyguard=(KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE);

if(keyguard==null){
return true;
}

boolean locked=Build.VERSION.SDK_INT>=22?keyguard.isKeyguardLocked():keyguard.inKeyguardRestrictedInputMode();

return !locked;
}catch(Exception e){
return false;
}
}

// ===================== Touch window =====================

/** A view that is told about every touch outside of itself and does nothing else. */
private static final class TouchWatcher extends View{

TouchWatcher(Context context){
super(context);
}

@Override
public boolean onTouchEvent(MotionEvent event){
if(event!=null){
int action=event.getActionMasked();

if(action==MotionEvent.ACTION_OUTSIDE||action==MotionEvent.ACTION_DOWN){
touched(true);
}
}

return false;
}
}

private static void addTouchWindow(){
final Context context=appContext;

if(context==null){
return;
}

if(Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(context)){
AppLog.w("[INFO] [PhoneUseMonitor] No overlay permission: only unlocks and screen-ons are noticed...");
return;
}

MAIN.post(new Runnable(){
@Override
public void run(){
synchronized(PhoneUseMonitor.class){
if(!started||touchView!=null){
return;
}

try{
WindowManager manager=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);

if(manager==null){
return;
}

int type=Build.VERSION.SDK_INT>=26
?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:WindowManager.LayoutParams.TYPE_PHONE;

WindowManager.LayoutParams params=new WindowManager.LayoutParams(
1,
1,
type,
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
PixelFormat.TRANSLUCENT
);

params.gravity=Gravity.TOP|Gravity.LEFT;
params.x=0;
params.y=0;

TouchWatcher view=new TouchWatcher(context);

manager.addView(view,params);

windowManager=manager;
touchView=view;
}catch(Exception e){
AppLog.w("[ERROR] [PhoneUseMonitor] Could not add the touch window: "+e+"...");
}
}
}
});
}

private static void removeTouchWindow(){
MAIN.post(new Runnable(){
@Override
public void run(){
synchronized(PhoneUseMonitor.class){
try{
if(touchView!=null&&windowManager!=null){
windowManager.removeView(touchView);
}
}catch(Exception ignored){}

touchView=null;
windowManager=null;
}
}
});
}

}
