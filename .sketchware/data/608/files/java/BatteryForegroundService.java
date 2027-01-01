package com.mifamiliaz.nbw3;

import android.app.ActivityManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.os.BatteryManager;
import android.os.Build;
import android.provider.Settings;
import android.os.Handler;
import android.os.Vibrator;
import android.os.VibrationEffect;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.io.IOException;
import java.util.Date;
import java.text.SimpleDateFormat;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

public class BatteryForegroundService extends Service{

private static final String CHANNEL_ID="BAMWS2026v1";
private static final int NOTIFICATION_ID=1001;

private static final long UPDATE_INTERVAL_MS=1000L;
private static final long ROOT_READ_INTERVAL_MS=5000L;
// Test mode check rate; every widget has its own interval (1000-5000 ms) in Widget Settings
private static final long TEST_UPDATE_INTERVAL_MS=1000L;
private static final long ROOT_LINE_TIMEOUT_MS=10000L;

// Case of AM / PM in the time strings of the notification:
// less than 2 = lowercase (am pm), 2 = uppercase (AM PM), more than 2 = capitalized (Am Pm)
private static final int AM_PM_CASE=2;

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_USE_ROOT_BATTERY_PERCENTAGE="use_root_battery_percentage";
private static final String KEY_NOTIFICATION_SERVICE_ENABLED="notification_service_enabled";
private static final String KEY_LAST_UNPLUGGED_TIMESTAMP="last_unplugged_timestamp";
private static final String KEY_LAST_PLUGGED_TIMESTAMP="last_plugged_timestamp";

// Which lines the notification shows, and the vibration and sound when the charger is plugged in
// or unplugged, are set in Extra App Settings (ExtraSettings, EventEffects).

private static final String ROOT_BATTERY_PATH="/sys/class/power_supply/tran-auto-test/ui_soc";
private static final String ROOT_READY_MARKER="nbw3_ROOT_READY";
private static final String ROOT_BATTERY_MARKER="nbw3_BATTERY_END";

private Handler handler;
private Runnable updateRunnable;
private Runnable testWidgetRunnable;
private BroadcastReceiver batteryReceiver;
private NotificationManager notificationManager;

private volatile boolean serviceDestroyed=false;

// The running service, so the fingerprint dialog / unlock can end the repeat alert
private static volatile BatteryForegroundService runningInstance=null;

/** True while the service is running (ScreenCaptureService uses it to know if the shared notification still has an owner). */
public static boolean isRunning(){
return runningInstance!=null;
}

/** Rebuilds the notification now (Clipboard History was switched on or off: its status line). */
public static void requestRefresh(){
BatteryForegroundService service=runningInstance;

if(service!=null){
try{
service.updateNotification();
}catch(Exception ignored){
}
}
}

/** Ends the Repeat Unplugged Alert right now (a fingerprint was accepted or the phone was unlocked). */
public static void stopAlertFromFingerprint(){
BatteryForegroundService service=runningInstance;

if(service==null){
return;
}

AppLog.w("[INFO] [BatteryForegroundService] Repeat Unplugged Alert stopped by fingerprint/unlock...");
service.stopRepeatUnpluggedAlert();
}

// Repeat Unplugged Alert: the unplugged sound is played again (after the repeat delay that
// starts when the MediaPlayer reports the end of the sound) until the charger is back.
// All of this state is guarded by alertLock; every callback is checked against alertSession.
// First Android version whose expanded InboxStyle notification shows 7 lines (older: 5)
private static final int INBOX_7_LINES_MIN_SDK=24;
private static final int MAX_CONSECUTIVE_REPEAT_FAILURES=5;
private static final long REPEAT_FAILURE_MIN_DELAY_MS=1500L;
private final Handler repeatHandler=new Handler(Looper.getMainLooper());
private final Object alertLock=new Object();
private long alertSession=0L;// bumped to invalidate every callback of the previous alert
private boolean repeatActive=false;// an alert sequence is running
private boolean soundPlaying=false;// a sound was requested and has not ended yet
private boolean repeatDelayPending=false;// waiting for the repeat delay to run out
private boolean vibrationActive=false;// the alert's own vibration is running
private int consecutiveRepeatFailures=0;
private int soundsPlayed=0;// sounds of this alert that played to the end (for Repeat Times)
private Runnable repeatDelayRunnable=null;
private Runnable vibrationStartRunnable=null;// the first vibration waits for the sound delay
private Runnable vibrationEndRunnable=null;
private Runnable vibrationGapRunnable=null;
private Vibrator alertVibrator=null;

private final EventEffects.PlaybackListener alertListener=new EventEffects.PlaybackListener(){

@Override
public void onPlaybackStarted(long session){
handlePlaybackStarted(session);
}

@Override
public void onPlaybackFinished(long session){
handlePlaybackEnded(session,false,"finished");
}

@Override
public void onPlaybackFailed(long session){
handlePlaybackEnded(session,true,"failed");
}

@Override
public void onPlaybackInterrupted(long session){
handlePlaybackEnded(session,false,"interrupted");
}
};

// Stops or adjusts a running alert when the settings are saved
private final Runnable settingsChangedRunnable=new Runnable(){
@Override
public void run(){
onExtraSettingsChanged();
}
};
private final Object notifyLock=new Object();
private volatile double lastRootBatteryPercentage=-1.0;
// Bypass charging read through the root shell: -1 unknown, 0 inactive, 1 active
private volatile int lastRootBypass=-1;

private boolean plugStateInitialized=false;
private boolean wasPlugged=false;

// A flickering cable must not repeat the effects: a plug change within this time of the last
// accepted one is ignored for now and picked up again by the one second check if it lasts
private static final long PLUG_DEBOUNCE_MS=1500L;
private long lastPlugChangeRealtime=0L;

private volatile String lastUnpluggedLine="Not Yet";
private volatile String lastPluggedLine="Not observed yet";
private AutoRotateEngine autoRotateEngine;

// ----- cached helpers so the one second notification refresh stays cheap -----
private volatile Intent latestBatteryIntent=null;
private int batterySafetyTick=0;
private PendingIntent cachedTapIntent=null;
private static java.lang.reflect.Method foregroundBehaviorMethod=null;
private static boolean foregroundBehaviorChecked=false;
private Icon cachedDateIcon=null;
private int cachedDateIconDay=-1;
private Icon cachedBlankIcon=null;
private ActivityManager cachedActivityManager=null;
private String lastNotificationKey=null;
private volatile long lastNotifyAtMs=0L;

// SimpleDateFormat is not thread safe: always used inside synchronized(formatLock)
private final Object formatLock=new Object();
private final SimpleDateFormat dateFormat=new SimpleDateFormat("EEE, MMM d",Locale.ENGLISH);
private final SimpleDateFormat dayFormat=new SimpleDateFormat("d",Locale.ENGLISH);
private final SimpleDateFormat yearTimeFormat=new SimpleDateFormat("yyyy '@' hh:mm:ss a",Locale.ENGLISH);

private final Object rootLock=new Object();
private Thread rootReaderThread;
private volatile java.lang.Process rootProcess;
private volatile DataOutputStream rootOutput;
private volatile BufferedReader rootReader;

@Override
public void onCreate(){
super.onCreate();

runningInstance=this;
AppShortcuts.setTerminated(this,false);

AppLog.w("[INFO] [BatteryForegroundService] onCreate()...");

ExtraSettings.init(this);
ExtraSettings.addOnChangedListener(settingsChangedRunnable);

UptimeTracker.init(this);

// Starts watching for phone use when the volume limit is on
PhoneUseMonitor.sync(this);

AppLog.w("[INFO] [BatteryForegroundService] Initializing notification manager...");
notificationManager=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);

AppLog.w("[INFO] [BatteryForegroundService] Creating notification channel...");
createNotificationChannel();

if(!isNotificationServiceEnabled()){

AppLog.w("[INFO] [BatteryForegroundService] onCreate() while disabled in settings; stopping immediately...");

synchronized(notifyLock){
serviceDestroyed=true;
}

try{
if(Build.VERSION.SDK_INT>=26){
startForeground(NOTIFICATION_ID,buildStubNotification());
}
}catch(Exception ignored){}

try{
stopForeground(true);
}catch(Exception ignored){}

try{
if(notificationManager!=null){
notificationManager.cancel(NOTIFICATION_ID);
}
}catch(Exception ignored){}

stopSelf();
return;
}

AppLog.w("[INFO] [BatteryForegroundService] Loading last unplugged record...");
loadLastUnpluggedRecord();
loadLastPluggedRecord();
autoRotateEngine=new AutoRotateEngine(this);
AutoRotateEngine.warmUpRoot(this);

AppLog.w("[INFO] [BatteryForegroundService] Starting foreground notification...");
startForeground(NOTIFICATION_ID,buildNotification(false));

// Clipboard History runs inside this service (no notification of its own)
ClipboardCapture.attachIfEnabled(this);

batteryReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context context,Intent intent){
if(intent==null){
return;
}

latestBatteryIntent=intent;

updatePlugState(intent);

// The one second timer refreshes the notification; only refresh here when it is overdue
if(android.os.SystemClock.elapsedRealtime()-lastNotifyAtMs>=900L){
updateNotification();
}

BatteryMemoryWidgetProvider.updateAllWidgetsIfChanged(context);
}
};

AppLog.w("[INFO] [BatteryForegroundService] Registering battery receiver...");

Intent stickyBatteryIntent=registerReceiver(
batteryReceiver,
new IntentFilter(Intent.ACTION_BATTERY_CHANGED)
);

if(stickyBatteryIntent!=null){
latestBatteryIntent=stickyBatteryIntent;
wasPlugged=isPlugged(stickyBatteryIntent);
plugStateInitialized=true;

AppLog.w(
"[INFO] [BatteryForegroundService] Initial battery plug state: "+
(wasPlugged?"PLUGGED":"UNPLUGGED")+"..."
);
}else{
AppLog.w(
"[ERROR] [BatteryForegroundService] Could not obtain initial battery state..."
);
}

handler=new Handler(Looper.getMainLooper());

updateRunnable=new Runnable(){
@Override
public void run(){
if(serviceDestroyed){
return;
}

// The battery receiver reports every change; this is only a safety net, every 5th tick
batterySafetyTick++;

if(batterySafetyTick%5==0){
try{
Intent plugCheck=registerReceiver(
null,
new IntentFilter(Intent.ACTION_BATTERY_CHANGED)
);

if(plugCheck!=null){
latestBatteryIntent=plugCheck;
updatePlugState(plugCheck);
}
}catch(Exception ignored){}
}

if(autoRotateEngine!=null){
autoRotateEngine.tick();
}

updateNotification();
handler.postDelayed(this,UPDATE_INTERVAL_MS);
}
};

testWidgetRunnable=new Runnable(){
@Override
public void run(){
if(serviceDestroyed){
return;
}

// Each widget decides itself whether it is in test mode and how often it changes
BatteryMemoryWidgetProvider.tickTestWidgets(
BatteryForegroundService.this
);

handler.postDelayed(this,TEST_UPDATE_INTERVAL_MS);
}
};

handler.postDelayed(updateRunnable,UPDATE_INTERVAL_MS);
handler.postDelayed(testWidgetRunnable,TEST_UPDATE_INTERVAL_MS);

AppLog.w(
"[INFO] [BatteryForegroundService] Service initialization completed..."
);
}

private void loadLastUnpluggedRecord(){
SharedPreferences prefs=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

long timestamp=prefs.getLong(
KEY_LAST_UNPLUGGED_TIMESTAMP,
0L
);

if(timestamp>0L){
lastUnpluggedLine=formatLastUnpluggedTimestamp(timestamp);

AppLog.w(
"[INFO] [BatteryForegroundService] Loaded last unplugged record: "+
lastUnpluggedLine+"..."
);
}else{
lastUnpluggedLine="Not observed yet";

AppLog.w(
"[INFO] [BatteryForegroundService] No previous unplugged record found..."
);
}
}

private void loadLastPluggedRecord(){
SharedPreferences prefs=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

long timestamp=prefs.getLong(
KEY_LAST_PLUGGED_TIMESTAMP,
0L
);

if(timestamp>0L){
lastPluggedLine=formatLastUnpluggedTimestamp(timestamp);
}else{
lastPluggedLine="Not observed yet";
}
}

private void recordPluggedTimestamp(){
long timestamp=System.currentTimeMillis();

getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
).edit()
.putLong(KEY_LAST_PLUGGED_TIMESTAMP,timestamp)
.apply();

lastPluggedLine=formatLastUnpluggedTimestamp(timestamp);

AppLog.w(
"[INFO] [BatteryForegroundService] Plugged-in timestamp recorded: "+
lastPluggedLine+"..."
);
}

private boolean isPlugged(Intent intent){
int plugged=intent.getIntExtra(
BatteryManager.EXTRA_PLUGGED,
0
);

return plugged!=0;
}

private void updatePlugState(Intent intent){
boolean currentlyPlugged=isPlugged(intent);

if(!plugStateInitialized){
wasPlugged=currentlyPlugged;
plugStateInitialized=true;

AppLog.w(
"[INFO] [BatteryForegroundService] Battery plug state initialized: "+
(currentlyPlugged?"PLUGGED":"UNPLUGGED")+"..."
);

return;
}

if(currentlyPlugged!=wasPlugged){
long nowRealtime=SystemClock.elapsedRealtime();

if(lastPlugChangeRealtime!=0L&&nowRealtime-lastPlugChangeRealtime<PLUG_DEBOUNCE_MS){
return;
}

lastPlugChangeRealtime=nowRealtime;
}

if(wasPlugged&&!currentlyPlugged){
AppLog.w(
"[INFO] [BatteryForegroundService] Device unplugged; recording timestamp..."
);

recordUnpluggedTimestamp();

startUnpluggedAlert();
}

if(!wasPlugged&&currentlyPlugged){
AppLog.w(
"[INFO] [BatteryForegroundService] Device plugged in..."
);

recordPluggedTimestamp();

stopRepeatUnpluggedAlert();
EventEffects.onPluggedIn(this);
}

wasPlugged=currentlyPlugged;
}

/**
 * The charger was unplugged: plays the unplugged effects once. When Repeat Unplugged Alert is
 * on, that first sound is followed (it is reported through alertListener) and repeated.
 */
private void startUnpluggedAlert(){
synchronized(alertLock){
stopRepeatUnpluggedAlert();

if(serviceDestroyed||!shouldRepeatUnpluggedAlert()){
EventEffects.onUnplugged(this);
return;
}

long session=alertSession;

repeatActive=true;
soundPlaying=true;
consecutiveRepeatFailures=0;
soundsPlayed=0;

AppLog.w("[INFO] [BatteryForegroundService] Repeat Unplugged Alert started (session "+session+")...");

// The volume is raised once (with its wait) for the first sound and stays raised until the
// alert ends; it is put back once when the alert ends
EventEffects.startVolumeHold();

// With "Vibrate while the Alert is being Played" the vibration is started below, on its own clock
// (its first pulse waits for the same "Delay before the sound plays" as the sound)
EventEffects.onUnplugged(
this,
session,
alertListener,
ExtraSettings.getBool(ExtraSettings.REPEAT_VIBRATE_ENABLED)
);

startRepeatVibration(session,ExtraSettings.getInt(ExtraSettings.UNPLUGGED_SOUND_DELAY_MS));

// Fingerprint stop (when switched on): unlock while locked, small dialog while in use
FingerprintStop.onAlertStarted(this);
}
}

/**
 * Ends the alert sequence right now: invalidates every callback, removes the pending repeat,
 * stops the sound that is playing and the alert's vibration. Safe to call at any time.
 */
private void stopRepeatUnpluggedAlert(){
synchronized(alertLock){
boolean wasActive=repeatActive;
boolean hadSound=soundPlaying;

// Any callback that still arrives for the old session is ignored
alertSession++;
repeatActive=false;
soundPlaying=false;
repeatDelayPending=false;
consecutiveRepeatFailures=0;
soundsPlayed=0;

if(repeatDelayRunnable!=null){
repeatHandler.removeCallbacks(repeatDelayRunnable);
repeatDelayRunnable=null;
}

cancelRepeatVibration();

if(hadSound){
EventEffects.stopSound();
}

if(wasActive){
// Puts the original notification volume back, once, without any waiting
EventEffects.releaseVolumeHold();
}

if(wasActive){
AppLog.w("[INFO] [BatteryForegroundService] Repeat Unplugged Alert stopped...");
FingerprintStop.onAlertStopped();
}
}
}

// ----- Playback callbacks (main thread, checked against the session) -----

private boolean isCurrentAlert(long session){
return !serviceDestroyed&&repeatActive&&session==alertSession;
}

private void handlePlaybackStarted(long session){
synchronized(alertLock){
if(!isCurrentAlert(session)){
return;
}

soundPlaying=true;
consecutiveRepeatFailures=0;
}
}

private void handlePlaybackEnded(long session,boolean failed,String how){
synchronized(alertLock){
if(!isCurrentAlert(session)){
return;
}

soundPlaying=false;

// The vibration is independent of the sound: it is not touched here

if(failed){
consecutiveRepeatFailures++;

AppLog.w(
"[WARN] [BatteryForegroundService] Repeat alert sound "+how+" ("+
consecutiveRepeatFailures+"/"+MAX_CONSECUTIVE_REPEAT_FAILURES+")..."
);

if(consecutiveRepeatFailures>=MAX_CONSECUTIVE_REPEAT_FAILURES){
AppLog.w("[ERROR] [BatteryForegroundService] Repeat alert gave up after repeated sound failures...");
stopRepeatUnpluggedAlert();
return;
}
}

if(!shouldRepeatUnpluggedAlert()){
stopRepeatUnpluggedAlert();
return;
}

// Repeat Times: 0 = forever, otherwise the alert ends after that many sounds
if(!failed){
soundsPlayed++;
}

int repeatTimes=ExtraSettings.getInt(ExtraSettings.REPEAT_TIMES);

if(repeatTimes>0&&soundsPlayed>=repeatTimes){
AppLog.w("[INFO] [BatteryForegroundService] Repeat Unplugged Alert reached its "+repeatTimes+" plays...");
stopRepeatUnpluggedAlert();
return;
}

long delay=ExtraSettings.getInt(ExtraSettings.REPEAT_DELAY_MS);

if(failed){
delay=Math.max(delay,REPEAT_FAILURE_MIN_DELAY_MS);
}

if(delay<=0){
// 0 ms: the next playback starts right after the completion callback
playRepeatNow(session);
return;
}

scheduleRepeat(session,delay);
}
}

/** Starts the countdown that begins when the sound ended (never at the start of the sound). */
private void scheduleRepeat(final long session,long delayMs){
repeatDelayPending=true;

final Runnable run=new Runnable(){
@Override
public void run(){
synchronized(alertLock){
if(repeatDelayRunnable!=this){
return;
}

repeatDelayRunnable=null;
repeatDelayPending=false;

if(!isCurrentAlert(session)){
return;
}

playRepeatNow(session);
}
}
};

repeatDelayRunnable=run;
repeatHandler.postDelayed(run,delayMs);
}

private void playRepeatNow(long session){
if(!isCurrentAlert(session)){
return;
}

if(!shouldRepeatUnpluggedAlert()){
stopRepeatUnpluggedAlert();
return;
}

String file=ExtraSettings.getString(ExtraSettings.UNPLUGGED_SOUND);

if(file==null||file.length()==0){
stopRepeatUnpluggedAlert();
return;
}

soundPlaying=true;

// Every repeat is an anti-theft sound: speaker only, alarm volume at 90%
EventEffects.playAntiTheft(
this,
file,
session,
alertListener
);
}

// ----- Vibration of the alert (independent of the sound) -----

/**
 * Starts the vibration of the alert when the alert starts (not when a sound starts or ends).
 * It vibrates for the chosen duration, waits the Repeat Delay, vibrates again, and so on until
 * the alert ends (charger plugged in, settings changed). Android 8.0+ uses
 * VibrationEffect.createOneShot with the amplitude. Older versions only know a duration: the
 * intensity cannot be controlled there (and not on devices without amplitude control either),
 * so the device's normal strength is used.
 */
private void startRepeatVibration(final long session,long firstDelayMs){
synchronized(alertLock){
if(!ExtraSettings.getBool(ExtraSettings.REPEAT_VIBRATE_ENABLED)){
return;
}

cancelRepeatVibration();

if(firstDelayMs<=0){
vibrationPulse(session);
return;
}

// Only the first pulse waits; from there on the vibration runs on its own Repeat Delay
vibrationStartRunnable=new Runnable(){
@Override
public void run(){
synchronized(alertLock){
if(vibrationStartRunnable!=this){
return;
}

vibrationStartRunnable=null;
vibrationPulse(session);
}
}
};

repeatHandler.postDelayed(vibrationStartRunnable,firstDelayMs);
}
}

private boolean isVibrationLoopRunning(){
return vibrationStartRunnable!=null||vibrationEndRunnable!=null||vibrationGapRunnable!=null;
}

/** One vibration; its end schedules the next one. */
private void vibrationPulse(final long session){
if(!isCurrentAlert(session)||!ExtraSettings.getBool(ExtraSettings.REPEAT_VIBRATE_ENABLED)){
return;
}

try{
Vibrator vibrator=(Vibrator)getSystemService(Context.VIBRATOR_SERVICE);

if(vibrator==null||!vibrator.hasVibrator()){
return;
}

final int duration=ExtraSettings.getInt(ExtraSettings.REPEAT_VIB_DURATION_MS);
int intensity=ExtraSettings.getInt(ExtraSettings.REPEAT_VIB_INTENSITY);

if(Build.VERSION.SDK_INT>=26){
int amplitude=VibrationEffect.DEFAULT_AMPLITUDE;

if(intensity>0&&vibrator.hasAmplitudeControl()){
amplitude=Math.max(1,Math.min(255,intensity));
}

vibrator.vibrate(VibrationEffect.createOneShot(duration,amplitude));
}else{
vibrator.vibrate(duration);
}

alertVibrator=vibrator;
vibrationActive=true;

vibrationEndRunnable=new Runnable(){
@Override
public void run(){
synchronized(alertLock){
if(vibrationEndRunnable!=this){
return;
}

vibrationEndRunnable=null;
vibrationActive=false;

if(!isCurrentAlert(session)||!ExtraSettings.getBool(ExtraSettings.REPEAT_VIBRATE_ENABLED)){
return;
}

long gap=ExtraSettings.getInt(ExtraSettings.REPEAT_DELAY_MS);

if(gap<=0){
vibrationPulse(session);
return;
}

vibrationGapRunnable=new Runnable(){
@Override
public void run(){
synchronized(alertLock){
if(vibrationGapRunnable!=this){
return;
}

vibrationGapRunnable=null;
vibrationPulse(session);
}
}
};

repeatHandler.postDelayed(vibrationGapRunnable,gap);
}
}
};

repeatHandler.postDelayed(vibrationEndRunnable,duration);
}catch(Exception e){
AppLog.w("[ERROR] [BatteryForegroundService] Alert vibration failed: "+e+"...");
}
}

private void cancelRepeatVibration(){
synchronized(alertLock){
if(vibrationStartRunnable!=null){
repeatHandler.removeCallbacks(vibrationStartRunnable);
vibrationStartRunnable=null;
}

if(vibrationEndRunnable!=null){
repeatHandler.removeCallbacks(vibrationEndRunnable);
vibrationEndRunnable=null;
}

if(vibrationGapRunnable!=null){
repeatHandler.removeCallbacks(vibrationGapRunnable);
vibrationGapRunnable=null;
}

if(vibrationActive&&alertVibrator!=null){
try{
alertVibrator.cancel();
}catch(Exception ignored){}
}

vibrationActive=false;
alertVibrator=null;
}
}

/** Settings were saved: end the alert if it was turned off, or silence its vibration. */
private void onExtraSettingsChanged(){
synchronized(alertLock){
if(!repeatActive){
return;
}

if(serviceDestroyed||!shouldRepeatUnpluggedAlert()){
AppLog.w("[INFO] [BatteryForegroundService] Repeat Unplugged Alert turned off while active...");
stopRepeatUnpluggedAlert();
return;
}

boolean vibrateOn=ExtraSettings.getBool(ExtraSettings.REPEAT_VIBRATE_ENABLED);

if(!vibrateOn&&(isVibrationLoopRunning()||vibrationActive)){
cancelRepeatVibration();
}else if(vibrateOn&&!isVibrationLoopRunning()){
// "Vibrate while the Alert is being Played" was checked while the alert is running
startRepeatVibration(alertSession,0L);
}
}
}

private boolean shouldRepeatUnpluggedAlert(){
try{
ExtraSettings.init(this);

return ExtraSettings.getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT)&&
ExtraSettings.getBool(ExtraSettings.UNPLUGGED_SOUND_ENABLED);
}catch(Exception e){
return false;
}
}

private void recordUnpluggedTimestamp(){
long timestamp=System.currentTimeMillis();

SharedPreferences prefs=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

prefs.edit()
.putLong(KEY_LAST_UNPLUGGED_TIMESTAMP,timestamp)
.apply();

lastUnpluggedLine=formatLastUnpluggedTimestamp(timestamp);

AppLog.w(
"[INFO] [BatteryForegroundService] Unplugged timestamp recorded: "+
lastUnpluggedLine+"..."
);
}

private String applyAmPmCase(String time){
if(AM_PM_CASE<2){
return time.replace("AM","am").replace("PM","pm");
}

if(AM_PM_CASE==2){
return time.replace("am","AM").replace("pm","PM");
}

return time.replace("AM","Am").replace("PM","Pm");
}

private String formatLastUnpluggedTimestamp(long timestamp){
Date date=new Date(timestamp);

SimpleDateFormat timeFormat=new SimpleDateFormat(
"hh:mm:ss a",
Locale.ENGLISH
);

SimpleDateFormat monthDayFormat=new SimpleDateFormat(
"MMM d",
Locale.ENGLISH
);

int day=Integer.parseInt(
new SimpleDateFormat("d",Locale.ENGLISH).format(date)
);

return applyAmPmCase(timeFormat.format(date))
+" ("+monthDayFormat.format(date)
+getOrdinal(day)+")";
}

private boolean isNotificationServiceEnabled(){
return getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
).getBoolean(
KEY_NOTIFICATION_SERVICE_ENABLED,
true
);
}

@Override
public int onStartCommand(Intent intent,int flags,int startId){

AppLog.w(
"[INFO] [BatteryForegroundService] onStartCommand()..."
);

if(!isNotificationServiceEnabled()){

AppLog.w(
"[INFO] [BatteryForegroundService] Notification service is disabled in settings; stopping..."
);

synchronized(notifyLock){
serviceDestroyed=true;
}

try{
stopForeground(true);
}catch(Exception ignored){}

try{
if(notificationManager!=null){
notificationManager.cancel(NOTIFICATION_ID);
}
}catch(Exception ignored){}

stopSelf();

return START_NOT_STICKY;
}

updateNotification();

return START_STICKY;
}

// The latest battery intent: from the receiver, or read once if none arrived yet
private Intent getBatteryIntent(){
Intent cached=latestBatteryIntent;

if(cached!=null){
return cached;
}

try{
Intent fresh=registerReceiver(
null,
new IntentFilter(Intent.ACTION_BATTERY_CHANGED)
);

if(fresh!=null){
latestBatteryIntent=fresh;
}

return fresh;

}catch(Exception e){
return null;
}
}

private int getBatteryPercentage(){
Intent intent=getBatteryIntent();

if(intent==null){
AppLog.w(
"[ERROR] [BatteryForegroundService] Could not read battery state..."
);

return 0;
}

int level=intent.getIntExtra(BatteryManager.EXTRA_LEVEL,-1);
int scale=intent.getIntExtra(BatteryManager.EXTRA_SCALE,-1);

if(level<0||scale<=0){
AppLog.w(
"[ERROR] [BatteryForegroundService] Invalid battery level or scale..."
);

return 0;
}

return Math.round(level*100f/scale);
}

private boolean isRootBatteryPercentageEnabled(){
SharedPreferences prefs=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

return prefs.getBoolean(
KEY_USE_ROOT_BATTERY_PERCENTAGE,
false
);
}

// The root shell is kept open for the decimal battery percentage and, when the ordinary read fails, for Bypass Charging
private boolean isRootReaderNeeded(){
return isRootBatteryPercentageEnabled()||ExtraSettings.getBool(ExtraSettings.SHOW_BYPASS_CHARGING);
}

private void ensureRootReaderStarted(){
if(serviceDestroyed||!isRootReaderNeeded()){
return;
}

synchronized(rootLock){
if(serviceDestroyed){
return;
}

if(rootReaderThread!=null&&rootReaderThread.isAlive()){
return;
}

AppLog.w(
"[INFO] [BatteryForegroundService] Starting root battery reader..."
);

rootReaderThread=new Thread(new Runnable(){
@Override
public void run(){
runRootBatteryReader();
}
},"nbw3-RootBatteryReader");

rootReaderThread.start();
}
}

private void runRootBatteryReader(){
java.lang.Process process=null;
DataOutputStream output=null;
BufferedReader reader=null;
Thread errorThread=null;

AppLog.w(
"[INFO] [BatteryForegroundService] Root battery reader thread started..."
);

try{
while(!serviceDestroyed&&isRootReaderNeeded()){

if(process==null){
try{

AppLog.w(
"[INFO] [BatteryForegroundService] Opening root shell..."
);

process=Runtime.getRuntime().exec("su");

output=new DataOutputStream(
process.getOutputStream()
);

reader=new BufferedReader(
new InputStreamReader(
process.getInputStream()
)
);

final BufferedReader errorReader=new BufferedReader(
new InputStreamReader(
process.getErrorStream()
)
);

errorThread=new Thread(new Runnable(){
@Override
public void run(){
try{
while(errorReader.readLine()!=null){
if(serviceDestroyed){
break;
}
}
}catch(IOException ignored){}
}
},"nbw3-RootErrorReader");

errorThread.setDaemon(true);
errorThread.start();

rootProcess=process;
rootOutput=output;
rootReader=reader;

output.writeBytes("id\n");
output.writeBytes("echo "+ROOT_READY_MARKER+"\n");
output.flush();

boolean rootConfirmed=false;
boolean ready=false;
String line;

while((line=readLineWithTimeout(reader,process))!=null){
if(line.contains("uid=0")){
rootConfirmed=true;
}

if(line.trim().equals(ROOT_READY_MARKER)){
ready=true;
break;
}
}

if(!rootConfirmed||!ready){
throw new IOException("Root shell was not confirmed");
}

AppLog.w(
"[INFO] [BatteryForegroundService] Root shell confirmed..."
);

}catch(Exception e){

AppLog.w(
"[ERROR] [BatteryForegroundService] Failed to initialize root shell: "+
String.valueOf(e.getMessage())+"..."
);

closeRootShell(process,output,reader);

process=null;
output=null;
reader=null;

if(!waitForNextRootAttempt()){
break;
}

continue;
}
}

if(serviceDestroyed||!isRootReaderNeeded()){
break;
}

// Bypass Charging through the root shell (only when the ordinary read is not possible)
if(ExtraSettings.getBool(ExtraSettings.SHOW_BYPASS_CHARGING)&&readBypassOrdinary()<0){
int bypass=readRootBypassFromShell(process,output,reader);

if(bypass!=lastRootBypass){
lastRootBypass=bypass;

if(handler!=null){
handler.post(new Runnable(){
@Override
public void run(){
if(!serviceDestroyed){
updateNotification();
}
}
});
}
}
}

if(!isRootBatteryPercentageEnabled()){
// Decimal percentage is off: nothing more to read this round
if(!waitForNextRootAttempt()){
break;
}

continue;
}

double percentage=readRootBatteryFromShell(process,output,reader);

if(percentage>=0.0&&percentage<=100.0){

lastRootBatteryPercentage=percentage;

if(handler!=null){
handler.post(new Runnable(){
@Override
public void run(){
if(!serviceDestroyed){
updateNotification();

BatteryMemoryWidgetProvider.updateAllWidgetsIfChanged(
BatteryForegroundService.this
);
}
}
});
}

}else{

AppLog.w(
"[ERROR] [BatteryForegroundService] Invalid root battery percentage received..."
);

closeRootShell(process,output,reader);

process=null;
output=null;
reader=null;
}

if(!waitForNextRootAttempt()){
break;
}
}

}catch(Exception e){

AppLog.w(
"[ERROR] [BatteryForegroundService] Root battery reader stopped unexpectedly: "+
String.valueOf(e.getMessage())+"..."
);

}finally{

closeRootShell(process,output,reader);

synchronized(rootLock){
if(rootReaderThread==Thread.currentThread()){
rootReaderThread=null;
}
}

AppLog.w(
"[INFO] [BatteryForegroundService] Root battery reader thread stopped..."
);
}
}

private String readLineWithTimeout(
final BufferedReader reader,
final java.lang.Process process
)throws IOException{
final AtomicBoolean completed=new AtomicBoolean(false);

Thread timeoutThread=new Thread(new Runnable(){
@Override
public void run(){
try{
Thread.sleep(ROOT_LINE_TIMEOUT_MS);
}catch(InterruptedException e){
return;
}

if(completed.compareAndSet(false,true)){
AppLog.w(
"[ERROR] [BatteryForegroundService] Root shell read timed out; terminating shell..."
);

try{
reader.close();
}catch(Exception ignored){}

try{
process.getInputStream().close();
}catch(Exception ignored){}

try{
process.getErrorStream().close();
}catch(Exception ignored){}

try{
process.destroy();
}catch(Exception ignored){}
}
}
},"nbw3-RootReadTimeout");

timeoutThread.setDaemon(true);
timeoutThread.start();

try{
return reader.readLine();
}finally{
completed.set(true);
timeoutThread.interrupt();
}
}

private double readRootBatteryFromShell(
java.lang.Process process,
DataOutputStream output,
BufferedReader reader
)throws IOException{

output.writeBytes("cat "+ROOT_BATTERY_PATH+"\n");
output.writeBytes("echo "+ROOT_BATTERY_MARKER+"\n");
output.flush();

String line;
String value=null;

while((line=readLineWithTimeout(reader,process))!=null){
line=line.trim();

if(line.equals(ROOT_BATTERY_MARKER)){
break;
}

if(line.length()>0){
value=line;
}
}

if(value==null){
AppLog.w(
"[ERROR] [BatteryForegroundService] Root battery shell returned no value..."
);

return -1.0;
}

try{
double rawValue=Double.parseDouble(value);

if(Double.isNaN(rawValue)||Double.isInfinite(rawValue)){
return -1.0;
}

double percentage=rawValue/100.0;

if(percentage<0.0||percentage>100.0){
return -1.0;
}

return percentage;

}catch(NumberFormatException e){

AppLog.w(
"[ERROR] [BatteryForegroundService] Invalid root battery value: "+
value+"..."
);

return -1.0;
}
}

private boolean waitForNextRootAttempt(){
try{
Thread.sleep(ROOT_READ_INTERVAL_MS);

return !serviceDestroyed&&isRootReaderNeeded();

}catch(InterruptedException e){

Thread.currentThread().interrupt();

return false;
}
}

private void closeRootShell(
java.lang.Process process,
DataOutputStream output,
BufferedReader reader
){

if(process==null){
return;
}

try{
if(output!=null){
output.writeBytes("exit\n");
output.flush();
}
}catch(Exception ignored){}

try{
if(output!=null){
output.close();
}
}catch(Exception ignored){}

try{
if(reader!=null){
reader.close();
}
}catch(Exception ignored){}

try{
process.destroy();
}catch(Exception ignored){}

if(rootProcess==process){
rootProcess=null;
rootOutput=null;
rootReader=null;
}
}

private double getDisplayedBatteryPercentage(){
if(isRootBatteryPercentageEnabled()){
ensureRootReaderStarted();

double rootPercentage=lastRootBatteryPercentage;

if(rootPercentage>=0.0&&rootPercentage<=100.0){
return rootPercentage;
}
}

return (double)getBatteryPercentage();
}

private double getMemoryPercentage(){
ActivityManager am=cachedActivityManager;

if(am==null){
am=(ActivityManager)getSystemService(
Context.ACTIVITY_SERVICE
);

cachedActivityManager=am;
}

if(am==null){
return 0.0;
}

ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
am.getMemoryInfo(info);

if(info.totalMem<=0){
return 0.0;
}

return (info.totalMem-info.availMem)*100.0/info.totalMem;
}

private String getOrdinal(int day){
if(day>=11&&day<=13){
return "ᵗʰ";
}

switch(day%10){
case 1:return "ˢᵗ";
case 2:return "ⁿᵈ";
case 3:return "ʳᵈ";
default:return "ᵗʰ";
}
}

private String getDateTimeLine(double batteryPct){
Date now=new Date();

String datePart;
String timePart;
int day;

synchronized(formatLock){
java.util.TimeZone zone=java.util.TimeZone.getDefault();

dateFormat.setTimeZone(zone);
dayFormat.setTimeZone(zone);
yearTimeFormat.setTimeZone(zone);

datePart=dateFormat.format(now);
day=Integer.parseInt(dayFormat.format(now));
timePart=yearTimeFormat.format(now);
}

return datePart
+getOrdinal(day)
+" "+applyAmPmCase(timePart)
+" (B:"+Math.round(batteryPct)+"%)...";
}

private int getCurrentDay(){
synchronized(formatLock){
dayFormat.setTimeZone(java.util.TimeZone.getDefault());

return Integer.parseInt(dayFormat.format(new Date()));
}
}

private String getStatusBarDateText(){
int day=Integer.parseInt(
new SimpleDateFormat("d",Locale.US).format(new Date())
);

String suffix;

if(day>=11&&day<=13){
suffix="TH";
}else{
switch(day%10){
case 1:suffix="ST";break;
case 2:suffix="ND";break;
case 3:suffix="RD";break;
default:suffix="TH";break;
}
}

return day+suffix;
}

// Status bar icon without the day of the month: fully transparent
private Icon getBlankStatusBarIcon(){
if(cachedBlankIcon==null){
cachedBlankIcon=createBlankStatusBarIcon();
}

return cachedBlankIcon;
}

// The day icon only changes when the day changes, so it is drawn once per day
private Icon getDateStatusBarIcon(int day){
if(cachedDateIcon==null||cachedDateIconDay!=day){
cachedDateIcon=createDateStatusBarIcon(day);
cachedDateIconDay=day;
}

return cachedDateIcon;
}

private Icon createBlankStatusBarIcon(){
Bitmap bitmap=Bitmap.createBitmap(
48,
48,
Bitmap.Config.ALPHA_8
);

return Icon.createWithBitmap(bitmap);
}

private Icon createDateStatusBarIcon(int day){

String suffix;

if(day>=11&&day<=13){
suffix="TH";
}else{
switch(day%10){
case 1:suffix="ST";break;
case 2:suffix="ND";break;
case 3:suffix="RD";break;
default:suffix="TH";break;
}
}

float density=getResources().getDisplayMetrics().density;

int iconSize=Math.round(48*density);

float numberSize=iconSize*0.62f;
float suffixSize=numberSize*0.70f;

float numberBaseline=iconSize*0.53f;
float suffixBaseline=iconSize*0.96f;

Bitmap bitmap=Bitmap.createBitmap(
iconSize,
iconSize,
Bitmap.Config.ALPHA_8
);

Canvas canvas=new Canvas(bitmap);

Paint numberPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
numberPaint.setColor(android.graphics.Color.WHITE);
numberPaint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
numberPaint.setTextAlign(Paint.Align.CENTER);
numberPaint.setTextSize(numberSize);

Paint suffixPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
suffixPaint.setColor(android.graphics.Color.WHITE);
suffixPaint.setTypeface(Typeface.create("sans-serif",Typeface.BOLD));
suffixPaint.setTextAlign(Paint.Align.CENTER);
suffixPaint.setTextSize(suffixSize);

String number=String.valueOf(day);

float centerX=iconSize/2f;
float availableWidth=iconSize*0.90f;

float numberWidth=numberPaint.measureText(number);

if(numberWidth>availableWidth){
numberPaint.setTextSize(
numberSize*(availableWidth/numberWidth)
);
}

float suffixWidth=suffixPaint.measureText(suffix);

if(suffixWidth>availableWidth){
suffixPaint.setTextSize(
suffixSize*(availableWidth/suffixWidth)
);
}

canvas.drawText(
number,
centerX,
numberBaseline,
numberPaint
);

canvas.drawText(
suffix,
centerX,
suffixBaseline,
suffixPaint
);

return Icon.createWithBitmap(bitmap);
}

private String getBatteryMemoryLine(double battery){
double memory=getMemoryPercentage();

return String.format(
Locale.US,
"Battery: %.2f%% · Memory/RAM: %.2f%%.",
battery,
memory
);
}

// ----- Bypass Charging -----
// 1) Ordinary Android: Settings.Global os_bypass_status / game_bypass_charging (no root).
// 2) Root fallback (only when both are unreadable): settings get global ..., then content query on the Settings provider.
// 1 = Active, 0 = Inactive, both unavailable = Unknown. os_bypass_status wins when the two disagree.
private static final String BYPASS_MARKER="nbw3_BYPASS_END";

/** The value of one global setting without root: 0 or 1, or -1 when it cannot be read. */
private int readBypassSetting(String name){
try{
int value=Settings.Global.getInt(getContentResolver(),name);
return value==0?0:1;
}catch(Exception e){
return -1;
}
}

/** Combine the two settings: os_bypass_status first, game_bypass_charging as the second source. -1 = neither readable. */
private static int combineBypass(int os,int game){
if(os>=0){
return os;
}

return game;
}

/** Bypass Charging read without root: 0, 1 or -1 (unknown). A read 0 is valid and never triggers the root fallback. */
private int readBypassOrdinary(){
return combineBypass(readBypassSetting("os_bypass_status"),readBypassSetting("game_bypass_charging"));
}

/** Runs one command in the open root shell and returns its output lines (up to the marker). */
private String shellCapture(
java.lang.Process process,
DataOutputStream output,
BufferedReader reader,
String command
)throws IOException{
output.writeBytes(command+" 2>/dev/null\n");
output.writeBytes("echo "+BYPASS_MARKER+"\n");
output.flush();

StringBuilder out=new StringBuilder();
String line;

while((line=readLineWithTimeout(reader,process))!=null){
line=line.trim();

if(line.equals(BYPASS_MARKER)){
break;
}

if(line.length()>0){
out.append(line).append('\n');
}
}

return out.toString();
}

private static int parseBypassValue(String text){
if(text==null){
return -1;
}

String t=text.trim();

if(t.equals("1")){
return 1;
}

if(t.equals("0")){
return 0;
}

return -1;
}

/** One setting through the root shell: settings get first, then the content query on the Settings provider. */
private int readRootSetting(
java.lang.Process process,
DataOutputStream output,
BufferedReader reader,
String name
)throws IOException{
int value=parseBypassValue(shellCapture(process,output,reader,"settings get global "+name));

if(value>=0){
return value;
}

String row=shellCapture(
process,output,reader,
"content query --uri content://settings/global --projection name:value --where \"name='"+name+"'\""
);

int at=row.indexOf("value=");

if(at>=0){
String rest=row.substring(at+6);
int end=0;

while(end<rest.length()&&Character.isLetterOrDigit(rest.charAt(end))){
end++;
}

return parseBypassValue(rest.substring(0,end));
}

return -1;
}

private int readRootBypassFromShell(
java.lang.Process process,
DataOutputStream output,
BufferedReader reader
)throws IOException{
int os=readRootSetting(process,output,reader,"os_bypass_status");
int game=readRootSetting(process,output,reader,"game_bypass_charging");

return combineBypass(os,game);
}

/** "Bypass Charging: Active." / "Inactive." / "Unknown." */
private String getBypassChargingLine(){
int state=readBypassOrdinary();

if(state<0){
// Ordinary access failed: the answer comes from the root shell (started here when needed)
ensureRootReaderStarted();
state=lastRootBypass;
}

return "Bypass Charging: "+(state==1?"Active":state==0?"Inactive":"Unknown")+".";
}

private String getAppRunningLine(){
long totalSeconds=UptimeTracker.getSessionMillis()/1000L;
long hours=totalSeconds/3600L;
long minutes=(totalSeconds%3600L)/60L;
long seconds=totalSeconds%60L;

return String.format(
Locale.US,
"App Uptime: %02dh %02dm %02ds.",
hours,
minutes,
seconds
);
}

/**
 * "Last Activity @ 03:12:44 PM (Dec 1st)." The last time the phone was used, from the Touch & App Detector
 * (Accessibility) and/or Usage access, whichever is on.
 */
private String getLastActivityLine(){
long millis=0L;

try{
millis=LastActivityTracker.getLastActivityMillis(this);
}catch(Throwable t){
AppLog.w("[WARN] [BatteryForegroundService] Last Activity failed: "+t.getClass().getSimpleName()+"...");
}

if(millis>0L){
return "Last Activity @ "+formatLastUnpluggedTimestamp(millis)+".";
}

if(!LastActivityTracker.hasActiveSource(this)){
return "Last Activity @ Needs Usage Access or Accessibility.";
}

return "Last Activity @ Not observed yet.";
}

private String getLastUnpluggedLine(){
return "Device Unplugged @ "+lastUnpluggedLine+".";
}

private String getAutoRotateHelperLine(){
return "Auto–Rotate Helper: "+
(AutoRotateEngine.isHelperEnabled(this)?"Active":"Off")+".";
}

/**
 * "Battery Temperature: 38.0°C." Read from the sticky battery broadcast (EXTRA_TEMPERATURE, in tenths of a
 * degree Celsius); no permission is needed. Returns null when the phone does not report a temperature.
 */
private String getBatteryTemperatureLine(){
Intent intent=getBatteryIntent();

if(intent==null||!intent.hasExtra(android.os.BatteryManager.EXTRA_TEMPERATURE)){
return null;
}

int tenths=intent.getIntExtra(android.os.BatteryManager.EXTRA_TEMPERATURE,Integer.MIN_VALUE);

if(tenths==Integer.MIN_VALUE){
return null;
}

int abs=Math.abs(tenths);
String sign=tenths<0?"-":"";
String value=sign+(abs/10)+"."+(abs%10);

return "Battery Temperature: "+value+"\u00B0C.";
}

/** "Notification History: 100 Records." or, while the history service is off, "Notification History: Off." */
private String getNotificationHistoryLine(){
try{
if(!NotificationHistorySettings.isServiceEnabled(this)){
return "Notification History: Off.";
}

int total=NotificationHistorySettings.getTotalRecords(this);

if(total<0){
// Not stored yet (first run after the update): count once, which also stores it
total=(int)Math.min((long)Integer.MAX_VALUE,NotificationHistoryDb.get(this).count());
}

return "Notification History: "+total+(total==1?" Record.":" Records.");
}catch(Exception e){
return "Notification History: Off.";
}
}

/** "Clipboard History: On." or "Clipboard History: Off." */
private String getClipboardHistoryLine(){
try{
return "Clipboard History: "+(ClipboardCapture.isRunning()?"On":"Off")+".";
}catch(Exception e){
return "Clipboard History: Off.";
}
}

/** "Time Announcer Service: On." or "Time Announcer Service: Off." */
private String getTimeAnnouncerLine(){
return "Time Announcer Service: "+(TimeAnnouncerService.isAnnouncerEnabled(this)?"On":"Off")+".";
}

private String getLastPluggedLine(){
return "Plugged–In @ "+lastPluggedLine+".";
}

private String getChargerPluggedLine(){
boolean plugged=wasPlugged;

Intent intent=getBatteryIntent();

if(intent!=null){
plugged=isPlugged(intent);
}

return "Charger Plugged–In: "+(plugged?"Yes":"No")+".";
}

private PendingIntent getTapPendingIntent(){
if(cachedTapIntent==null){
Intent tapIntent=new Intent(this,MainActivity.class);

int pendingFlags=PendingIntent.FLAG_UPDATE_CURRENT;

if(Build.VERSION.SDK_INT>=23){
pendingFlags|=PendingIntent.FLAG_IMMUTABLE;
}

cachedTapIntent=PendingIntent.getActivity(
this,
0,
tapIntent,
pendingFlags
);
}

return cachedTapIntent;
}

// Returns null when skipIfUnchanged is true and nothing visible changed since the last one
private Notification buildNotification(boolean skipIfUnchanged){

double batteryPct=getDisplayedBatteryPercentage();

String dateTimeLine=getDateTimeLine(batteryPct);
String batteryMemoryLine=getBatteryMemoryLine(batteryPct);

boolean showDateTime=ExtraSettings.getBool(ExtraSettings.SHOW_DATE_TIME);
boolean showDayIcon=ExtraSettings.getBool(ExtraSettings.SHOW_DAY_IN_STATUS_BAR);

String unpluggedLine=ExtraSettings.getBool(ExtraSettings.SHOW_UNPLUGGED)
?getLastUnpluggedLine()
:null;

String pluggedLine=ExtraSettings.getBool(ExtraSettings.SHOW_PLUGGED)
?getLastPluggedLine()
:null;

String chargerLine=ExtraSettings.getBool(ExtraSettings.SHOW_CHARGER)
?getChargerPluggedLine()
:null;

String announcerLine=ExtraSettings.getBool(ExtraSettings.SHOW_TIME_ANNOUNCER)
?getTimeAnnouncerLine()
:null;

String autoRotateLine=ExtraSettings.getBool(ExtraSettings.SHOW_AUTOROTATE)
?getAutoRotateHelperLine()
:null;

String clipboardLine=ExtraSettings.getBool(ExtraSettings.SHOW_CLIPBOARD_HISTORY)
?getClipboardHistoryLine()
:null;

String historyLine=ExtraSettings.getBool(ExtraSettings.SHOW_HISTORY_TOOL)
?getNotificationHistoryLine()
:null;

String temperatureLine=ExtraSettings.getBool(ExtraSettings.SHOW_BATTERY_TEMP)
?getBatteryTemperatureLine()
:null;

String bypassLine=ExtraSettings.getBool(ExtraSettings.SHOW_BYPASS_CHARGING)
?getBypassChargingLine()
:null;

String uptimeLine=ExtraSettings.getBool(ExtraSettings.SHOW_UPTIME)
?getAppRunningLine()
:null;

String activityLine=ExtraSettings.getBool(ExtraSettings.SHOW_LAST_ACTIVITY)
?getLastActivityLine()
:null;

int day=showDayIcon?getCurrentDay():-1;

String key=
(showDateTime?dateTimeLine:"-")+"\n"+
batteryMemoryLine+"\n"+
unpluggedLine+"\n"+
pluggedLine+"\n"+
chargerLine+"\n"+
announcerLine+"\n"+
autoRotateLine+"\n"+
clipboardLine+"\n"+
historyLine+"\n"+
temperatureLine+"\n"+
bypassLine+"\n"+
uptimeLine+"\n"+
activityLine+"\n"+
day;

long nowMs=android.os.SystemClock.elapsedRealtime();

// Nothing changed: skip the notify() call (but repost at least every 5 seconds)
if(
skipIfUnchanged&&
key.equals(lastNotificationKey)&&
nowMs-lastNotifyAtMs<5000L
){
return null;
}

lastNotificationKey=key;
lastNotifyAtMs=nowMs;

Notification.Builder builder;

if(Build.VERSION.SDK_INT>=26){
builder=new Notification.Builder(this,CHANNEL_ID);
}else{
builder=new Notification.Builder(this);
builder.setPriority(Notification.PRIORITY_DEFAULT);
}

if(Build.VERSION.SDK_INT>=31){
try{
if(!foregroundBehaviorChecked){
foregroundBehaviorChecked=true;

foregroundBehaviorMethod=Notification.Builder.class.getMethod(
"setForegroundServiceBehavior",
int.class
);
}

if(foregroundBehaviorMethod!=null){
foregroundBehaviorMethod.invoke(builder,1);
}
}catch(Exception ignored){}
}

java.util.ArrayList<String> lines=new java.util.ArrayList<String>();

if(showDateTime){
lines.add(dateTimeLine);
}

lines.add(batteryMemoryLine);

if(unpluggedLine!=null){
lines.add(unpluggedLine);
}

if(pluggedLine!=null){
lines.add(pluggedLine);
}

if(chargerLine!=null){
lines.add(chargerLine);
}

if(announcerLine!=null){
lines.add(announcerLine);
}

if(autoRotateLine!=null){
lines.add(autoRotateLine);
}

if(clipboardLine!=null){
lines.add(clipboardLine);
}

if(historyLine!=null){
lines.add(historyLine);
}

if(temperatureLine!=null){
lines.add(temperatureLine);
}

if(bypassLine!=null){
lines.add(bypassLine);
}

if(uptimeLine!=null){
lines.add(uptimeLine);
}

if(activityLine!=null){
lines.add(activityLine);
}

// InboxStyle shows 5 lines on older Android and 7 on newer; anything beyond is cut off.
// BigTextStyle has no line count limit, so it takes over when the chosen lines do not fit.
int inboxLimit=Build.VERSION.SDK_INT>=INBOX_7_LINES_MIN_SDK?7:5;

Notification.Style style;

if(lines.size()>inboxLimit){
StringBuilder big=new StringBuilder();

for(int i=0;i<lines.size();i++){
if(i>0){
big.append('\n');
}
big.append(lines.get(i));
}

style=new Notification.BigTextStyle()
.bigText(big.toString())
.setBigContentTitle("Battery & Memory Widget Service")
.setSummaryText("Battery and memory status");
}else{
Notification.InboxStyle inbox=new Notification.InboxStyle();

for(int i=0;i<lines.size();i++){
inbox.addLine(lines.get(i));
}

inbox
.setBigContentTitle("Battery & Memory Widget Service")
.setSummaryText("Battery and memory status");

style=inbox;
}

return builder
.setContentTitle("Battery & Memory Widget Service")
.setContentText(showDateTime?dateTimeLine:batteryMemoryLine)
.setStyle(style)
.setSmallIcon(
showDayIcon
?getDateStatusBarIcon(day)
:getBlankStatusBarIcon()
)
.setContentIntent(getTapPendingIntent())
.setOngoing(true)
.setOnlyAlertOnce(true)
.build();
}

private Notification buildStubNotification(){
Notification.Builder stubBuilder=new Notification.Builder(this,CHANNEL_ID);
return stubBuilder
.setContentTitle("Battery & Memory Widget Service")
.setSmallIcon(android.R.drawable.ic_dialog_info)
.build();
}

private void updateNotification(){
synchronized(notifyLock){
if(notificationManager!=null&&!serviceDestroyed){
Notification notification=buildNotification(true);

if(notification!=null){
notificationManager.notify(
NOTIFICATION_ID,
notification
);
}
}
}
}

private void createNotificationChannel(){
if(Build.VERSION.SDK_INT>=26){
NotificationChannel channel=new NotificationChannel(
CHANNEL_ID,
"BAMWS2026v1",
NotificationManager.IMPORTANCE_DEFAULT
);

channel.setDescription(
"Shows date, time, battery, memory, device unplugged time and app uptime"
);

channel.setShowBadge(false);

notificationManager.createNotificationChannel(channel);
}
}

@Override
public IBinder onBind(Intent intent){
return null;
}

@Override
public void onDestroy(){

AppLog.w(
"[INFO] [BatteryForegroundService] onDestroy()..."
);

UptimeTracker.save();

ExtraSettings.removeOnChangedListener(settingsChangedRunnable);

// Cancels the pending repeat, the sound and the vibration; no callback can restart the alert
synchronized(alertLock){
serviceDestroyed=true;
stopRepeatUnpluggedAlert();
}

if(runningInstance==this){
runningInstance=null;
}

repeatHandler.removeCallbacksAndMessages(null);

if(autoRotateEngine!=null){
autoRotateEngine.shutdown();
}

synchronized(notifyLock){
serviceDestroyed=true;

try{
stopForeground(true);
}catch(Exception ignored){}

try{
if(notificationManager!=null){
notificationManager.cancel(NOTIFICATION_ID);
}
}catch(Exception ignored){}
}

if(handler!=null){
if(updateRunnable!=null){
handler.removeCallbacks(updateRunnable);
}

if(testWidgetRunnable!=null){
handler.removeCallbacks(testWidgetRunnable);
}
}

if(batteryReceiver!=null){
try{
unregisterReceiver(batteryReceiver);

AppLog.w(
"[INFO] [BatteryForegroundService] Battery receiver unregistered..."
);

}catch(IllegalArgumentException ignored){}
}

java.lang.Process process=rootProcess;

if(process!=null){
closeRootShell(process,rootOutput,rootReader);

AppLog.w(
"[INFO] [BatteryForegroundService] Root shell process and streams closed..."
);
}

Thread readerThread=rootReaderThread;

if(readerThread!=null){
readerThread.interrupt();

AppLog.w(
"[INFO] [BatteryForegroundService] Root reader thread interrupted..."
);
}

AppLog.w(
"[INFO] [BatteryForegroundService] Service destroyed..."
);

// Clipboard History lives inside this service
ClipboardCapture.detach();

super.onDestroy();
}

}
