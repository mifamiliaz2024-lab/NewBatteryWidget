package com.mifamiliaz.nbw3;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Last Activity history: decides WHEN a record is made and fills it. (The records are kept by LastActivityDb and shown by
 * LastActivityViewer.)
 *
 * What it listens to (all from the Touch & App Detector, nothing about what was touched or typed is ever read):
 *  - every touch and every app that comes to the front: only remembered in memory (time of the last touch, the app in front,
 *    the time each app was in front since the last record). Nothing is written for them one by one.
 *  - the screen turning on and off.
 *
 * When a record is written (this is what keeps the history from filling up):
 *  - PAUSE: the person has not touched the phone for "inactive" seconds (default 180, which is 3 minutes), and there was activity since the previous
 *    record. The record gets the time of the LAST touch, which is the true last activity.
 *  - ACTIVE: the person did not pause for "active" seconds (default 10 minutes): a record every that long while the use goes on.
 *  - SCREEN OFF: the screen turned off and there was activity since the previous record (so no second record for the same use).
 *  - NOTIFICATION: a backup of the Last Activity line of the notification. When the person uses the phone again after it was not in use for the "inactive" time,
 *    the line is about to be replaced by the new time; the time it showed is saved as a record first. It does not follow the Additional Filterings
 *    (any app, no screenshot, no per-day limit line).
 * An idle phone writes nothing at all.
 *
 * Screenshots (only with root; without root a record still gets everything that Accessibility knows): a candidate shot is made
 * about 2.5 seconds after a burst of touches settles, at most one per minute, never when the screen is off or locked. The next record
 * takes it along. The root shell is the same one the Auto-Rotate Helper uses (RootSession), opened when it is not open yet.
 * The picture is scaled to the chosen size (50% of the width and height by default), saved as WEBP from quality 95 down in steps of 5 until it is smaller than the maximum
 * size, but never below the lowest quality (then it is kept as it is). Nothing is resized a second time.
 *
 * The other apps of a record (the ones the person can switch to) come from root (dumpsys activity recents); without root they are the
 * apps that were used since the previous record.
 */
public final class ActivityRecorder{

private static final long SHOT_SETTLE_MS=2500L;
private static final long SHOT_MAX_WAIT_MS=10000L;
private static final long SHOT_MIN_GAP_MS=60000L;
// App switch records: at least this long after any record, and not again for the app of the previous record within this time
private static final long SWITCH_MIN_GAP_MS=5000L;
private static final long SWITCH_SAME_APP_MS=60000L;
private static final long ROOT_RETRY_MS=10L*60L*1000L;
private static final long PRUNE_EVERY_MS=30L*60L*1000L;
private static final int DUMP_MAX_CHARS=300000;
private static final int MAX_OTHERS=15;
private static final int FIRST_QUALITY=95;
private static final int QUALITY_STEP=5;

private static final String SPLIT="__NBW3_VIS__";
private static final String DUMP_COMMAND=
"dumpsys activity recents | grep -E \"Recent #|mActivityComponent=\"; echo "+SPLIT
+"; dumpsys activity activities | grep -E \"topResumedActivity=|Task\\{.*visible=true\"";

private static final Pattern RECENT_HEADER=Pattern.compile("Recent #\\d+: \\w+\\{\\S+ #(\\d+)");
private static final Pattern TASK_TYPE=Pattern.compile("type=(\\w+)");
private static final Pattern VISIBLE_TASK=Pattern.compile("Task\\{\\S+ #(\\d+)[^}]*visible=true");
private static final Pattern TOP_ACTIVITY=Pattern.compile("topResumedActivity=ActivityRecord\\{\\S+ u\\d+ ([\\w.]+)/");

private static final Object START_LOCK=new Object();
private static HandlerThread thread=null;
private static Handler handler=null;
private static Context app=null;
private static BroadcastReceiver screenReceiver=null;
private static ExecutorService recordExec=null;
private static ExecutorService shotExec=null;

private static volatile boolean screenOn=true;
private static volatile long rootDownUntil=0L;

private static final ConcurrentHashMap<String,String> LABELS=new ConcurrentHashMap<String,String>();

// ----- State: only used on the handler thread -----
private static boolean activity=false;// touches or app switches since the previous record
private static long lastTouchWall=0L;
private static String fgNow=null;
private static String fgAtTouch=null;
private static long fgSinceWall=0L;
private static final LinkedHashMap<String,Long> usedMs=new LinkedHashMap<String,Long>();
private static long lastRecordWall=0L;
private static String lastRecordPkg=null;
private static long fgFrontWall=0L;// when the app in front came to the front
private static String switchPkg=null;// the app the switch timer waits for
private static long lastShotWall=0L;
private static boolean shotRunning=false;
private static boolean shotScheduled=false;
private static long shotWaitSince=0L;
private static boolean activeScheduled=false;
private static Shot pending=null;
private static long lastPruneWall=0L;

private static final class Shot{
String name;
long timeMs;
int width;
int height;
long bytes;
}

private ActivityRecorder(){
}

// ===================== Calls from the Touch & App Detector and the settings page =====================

/** A touch (already limited to one every 0.3 s by the detector). */
public static void onTouch(Context context){
if(!wanted(context)){
return;
}

post(new Runnable(){
@Override
public void run(){
noteActivity();
}
});
}

/** An app came to the front. */
public static void onAppInFront(Context context,final String packageName){
if(packageName==null||!wanted(context)){
return;
}

post(new Runnable(){
@Override
public void run(){
long now=System.currentTimeMillis();

if(!packageName.equals(fgNow)){
closeFg(now);
fgNow=packageName;
// The app with a side picture was left (the shade and keyboards do not count)
if(!"com.android.systemui".equals(packageName)&&!packageName.contains("inputmethod")){
final String left=packageName;
execRecord(new Runnable(){
@Override
public void run(){
if(!left.equals(state(app).getString("spkg",left))){
finishSide(app);
}
}
});
}
handler.removeCallbacks(WATCH);
handler.postDelayed(WATCH,POLL_MS);
fgSinceWall=screenOn?now:0L;
fgFrontWall=now;
planSwitchRecord(packageName);
}

// An app can also come to the front by itself while the phone is on a table: only a lit screen counts
if(screenOn){
noteActivity();
}
}
});
}

/**
 * Called by LastActivityTracker right before the time of the Last Activity line of the notification is replaced by a newer one.
 * When the phone was not in use for the "inactive" time, the time the line showed is saved as a NOTIFICATION record (a backup of that line).
 * The Additional Filterings do not apply to it.
 */
public static void onNotificationLineOverwritten(Context context,final long previousMs,long nowMs){
if(context==null||previousMs<=0L){
return;
}

ExtraSettings.init(context);

// The notification backup keeps its idle time while the inactive records are OFF
if(!ExtraSettings.getBool(ExtraSettings.LA_ENABLED)||nowMs-previousMs<inactiveSeconds()*1000L){
return;
}

if(!wanted(context)){
return;
}

final Context c=context.getApplicationContext();

// Queued before the touch is noted, so the app of the last touch is still the one it was
post(new Runnable(){
@Override
public void run(){
final String fgF=fgAtTouch!=null?fgAtTouch:fgNow;

execRecord(new Runnable(){
@Override
public void run(){
try{
if(LastActivityDb.get(c).hasRecord(LastActivityDb.REASON_NOTIFICATION,previousMs)){
return;
}

write(c,LastActivityDb.REASON_NOTIFICATION,previousMs,fgF,new LinkedHashMap<String,Long>(),null);
}catch(Throwable t){
AppLog.w("[ERROR] [LastActivity] Could not write the notification record: "+t.getClass().getSimpleName()+": "+t.getMessage()+"...");
}
}
});
}
});
}

/** The detector connected: starts the recorder when the feature is on. */
public static void onServiceConnected(Context context){
wanted(context);
}

/** Settings were saved: turns the feature on or off and applies the new limits. */
public static void onSettingsChanged(Context context){
ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.LA_ENABLED)){
if(handler!=null){
post(new Runnable(){
@Override
public void run(){
stopAll();
}
});
}

return;
}

if(!wanted(context)){
return;
}

// New limits (days, size) apply at once
final Context c=context.getApplicationContext();

post(new Runnable(){
@Override
public void run(){
handler.removeCallbacks(SWITCH);
switchPkg=null;
}
});

execRecord(new Runnable(){
@Override
public void run(){
pruneNow(c);
}
});
}

/** True while the feature is switched on. */
public static boolean isOn(Context context){
ExtraSettings.init(context);
return ExtraSettings.getBool(ExtraSettings.LA_ENABLED);
}

// True when the feature is on; the thread and the screen receiver are started the first time
private static boolean wanted(Context context){
if(context==null||AppShortcuts.isTerminated(context)){
return false;
}

ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.LA_ENABLED)){
return false;
}

synchronized(START_LOCK){
if(thread==null){
app=context.getApplicationContext();

thread=new HandlerThread("nbw3-last-activity");
thread.start();
handler=new Handler(thread.getLooper());

recordExec=Executors.newSingleThreadExecutor();
shotExec=Executors.newSingleThreadExecutor();

try{
PowerManager power=(PowerManager)app.getSystemService(Context.POWER_SERVICE);
screenOn=power==null||(Build.VERSION.SDK_INT>=20?power.isInteractive():power.isScreenOn());
}catch(Throwable ignored){
screenOn=true;
}

screenReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context c,Intent intent){
String action=intent==null?null:intent.getAction();

if(Intent.ACTION_SCREEN_OFF.equals(action)){
screenOn=false;
post(new Runnable(){
@Override
public void run(){
onScreenOffNow();
}
});
}else if(Intent.ACTION_SCREEN_ON.equals(action)){
screenOn=true;
post(new Runnable(){
@Override
public void run(){
fgSinceWall=System.currentTimeMillis();
}
});
}
}
};

IntentFilter filter=new IntentFilter();
filter.addAction(Intent.ACTION_SCREEN_OFF);
filter.addAction(Intent.ACTION_SCREEN_ON);
app.registerReceiver(screenReceiver,filter);

AppLog.w("[INFO] [LastActivity] Recorder started...");

// Finish what an abrupt stop left behind, then start watching
execRecord(new Runnable(){
@Override
public void run(){
finishVideo(app);
finishSide(app);
}
});
handler.postDelayed(WATCH,POLL_MS);
}
}

return true;
}

private static void post(Runnable runnable){
Handler h=handler;

if(h!=null){
h.post(runnable);
}
}

private static void execRecord(Runnable runnable){
ExecutorService e=recordExec;

if(e!=null){
try{
e.execute(runnable);
}catch(Throwable ignored){
}
}
}

// ===================== The rules (handler thread) =====================

/** The "inactive for" seconds; while it is OFF the last time that was not OFF, so the timer and the notification backup go on. */
private static int inactiveSeconds(){
int s=ExtraSettings.getInt(ExtraSettings.LA_INACTIVE_S);
return s>0?s:ExtraSettings.getInt(ExtraSettings.LA_INACTIVE_LAST_S);
}

private static final Runnable PAUSE=new Runnable(){
@Override
public void run(){
// OFF: the timer runs, but no record is made
if(activity&&screenOn&&ExtraSettings.getInt(ExtraSettings.LA_INACTIVE_S)>0){
record(LastActivityDb.REASON_PAUSE,lastTouchWall,fgAtTouch!=null?fgAtTouch:fgNow);
}
}
};

private static final Runnable ACTIVE=new Runnable(){
@Override
public void run(){
activeScheduled=false;

if(activity&&screenOn){
record(LastActivityDb.REASON_ACTIVE,System.currentTimeMillis(),fgNow);
}
}
};

private static final Runnable SWITCH=new Runnable(){
@Override
public void run(){
String pkg=switchPkg;
switchPkg=null;
long now=System.currentTimeMillis();

// Still the same app in front, screen on, and not a copy of a record that was just made
if(pkg==null||!screenOn||!pkg.equals(fgNow)||ExtraSettings.getInt(ExtraSettings.LA_SWITCH_S)<=0){
return;
}

if(now-lastRecordWall<SWITCH_MIN_GAP_MS||(pkg.equals(lastRecordPkg)&&now-lastRecordWall<SWITCH_SAME_APP_MS)){
return;
}

record(LastActivityDb.REASON_SWITCH,now,pkg);
}
};

/** An app came to the front: when app switch records are on, one is made if the app is still in front after the chosen time. */
private static void planSwitchRecord(String pkg){
handler.removeCallbacks(SWITCH);
switchPkg=null;

int seconds=ExtraSettings.getInt(ExtraSettings.LA_SWITCH_S);

if(seconds<=0||!screenOn||!ExtraSettings.getBool(ExtraSettings.LA_ENABLED)){
return;
}

// Never for the notification shade, the lock screen, the keyboard or this app's own windows
if("com.android.systemui".equals(pkg)||pkg.contains("inputmethod")||(app!=null&&pkg.equals(app.getPackageName()))){
return;
}

if(app!=null&&!LastActivityFilters.isRecorded(app,pkg)){
return;
}

switchPkg=pkg;
handler.postDelayed(SWITCH,seconds*1000L);
}

private static final Runnable SHOT=new Runnable(){
@Override
public void run(){
shotScheduled=false;
startShot();
}
};

private static void noteActivity(){
if(!ExtraSettings.getBool(ExtraSettings.LA_ENABLED)||!screenOn){
return;
}

long now=System.currentTimeMillis();

activity=true;
lastTouchWall=now;
fgAtTouch=fgNow;

// The pause timer starts again at every touch
handler.removeCallbacks(PAUSE);

handler.postDelayed(PAUSE,inactiveSeconds()*1000L);

// The active timer runs from the first touch after a record and is not moved by later touches
if(!activeScheduled&&ExtraSettings.getInt(ExtraSettings.LA_ACTIVE_S)>0){
activeScheduled=true;
handler.postDelayed(ACTIVE,ExtraSettings.getInt(ExtraSettings.LA_ACTIVE_S)*1000L);
}

// A candidate screenshot a moment after the touches settle (at most once per minute)
if(ExtraSettings.getBool(ExtraSettings.LA_SCREENSHOT)&&!shotRunning&&now-lastShotWall>=SHOT_MIN_GAP_MS){
if(!shotScheduled){
shotScheduled=true;
shotWaitSince=now;
handler.postDelayed(SHOT,SHOT_SETTLE_MS);
}else if(now-shotWaitSince<SHOT_MAX_WAIT_MS){
// Still touching: wait again, but not for ever (a long scroll must not mean no screenshot at all)
handler.removeCallbacks(SHOT);
handler.postDelayed(SHOT,SHOT_SETTLE_MS);
}
}
}

// ===================== Video players and the last screenshot of the day =====================

private static final long POLL_MS=15000L;
private static String loggedPlayer=null;
private static final long TIMED_MS=10L*60000L;
private static int misses=0;
private static long lastTimed=0L;

private static android.content.SharedPreferences state(Context c){
return c.getSharedPreferences("la_session",Context.MODE_PRIVATE);
}

private static boolean isVideoPlayer(Context c,String pkg){
try{
Intent i=new Intent(Intent.ACTION_VIEW);
i.setDataAndType(android.net.Uri.parse("content://media/v.mp4"),"video/*");
i.setPackage(pkg);
return !c.getPackageManager().queryIntentActivities(i,0).isEmpty();
}catch(Throwable t){
return false;
}
}

// Root: is a window of this app keeping the screen on? (worker thread)
private static boolean keepsAwake(Context c,String pkg){
StringBuilder out=new StringBuilder();
try{
RootSession.exec(c,"dumpsys window windows | grep -E 'Window #|KEEP_SCREEN_ON'; dumpsys window | grep mHoldScreenWindow",10000L,null,out,DUMP_MAX_CHARS);
}catch(Throwable t){
return false;
}
boolean mine=false;
for(String line:out.toString().split("\n")){
if(line.contains("mHoldScreenWindow")){
if(line.contains(" "+pkg+"/")){
return true;
}
}else if(line.contains("Window #")){
mine=line.contains(" "+pkg+"/");
}else if(mine&&line.contains("KEEP_SCREEN_ON")){
return true;
}
}
return false;
}

private static final Runnable WATCH=new Runnable(){
@Override
public void run(){
handler.removeCallbacks(WATCH);
handler.postDelayed(WATCH,POLL_MS);
final Context c=app;
final String pkg=fgNow;
final boolean watching=state(c).getString("vpkg",null)!=null;
if(!screenOn||!ExtraSettings.getBool(ExtraSettings.LA_ENABLED)||!ExtraSettings.getBool(ExtraSettings.LA_LIMIT_VIDEO)){
if(watching){
endVideo();
}
return;
}
if(!rootUsable()||pkg==null||!isVideoPlayer(c,pkg)){
loggedPlayer=null;
if(watching&&++misses>=2){
endVideo();
}
return;
}
// Once per visit, not at every check
if(!pkg.equals(loggedPlayer)){
loggedPlayer=pkg;
AppLog.w("[INFO] [LastActivity] Suspected video player in front: "+pkg+" (waiting for it to keep the screen awake)...");
}
shotExec.execute(new Runnable(){
@Override
public void run(){
final boolean awake=keepsAwake(c,pkg);
post(new Runnable(){
@Override
public void run(){
onPoll(c,pkg,awake);
}
});
}
});
}
};

private static void onPoll(Context c,String pkg,boolean awake){
if(!screenOn||!pkg.equals(fgNow)){
return;
}
android.content.SharedPreferences s=state(c);
String old=s.getString("vpkg",null);
if(!awake){
if(old!=null&&++misses>=2){
endVideo();
}
return;
}
misses=0;
long now=System.currentTimeMillis();
if(!pkg.equals(old)){
if(old!=null){
endVideo();
return;
}
s.edit().putString("vpkg",pkg).putLong("vstart",fgFrontWall).putLong("vlast",now).commit();
AppLog.w("[INFO] [LastActivity] Video player keeping the screen awake: "+pkg+", its records will be limited to one...");
// The next check takes a picture, so the one record has one
lastTimed=0L;
return;
}
s.edit().putLong("vlast",now).commit();
// Nobody touches the screen during a film: a timed picture now and then, within the app's daily limit
if(now-lastTimed>=TIMED_MS&&ExtraSettings.getBool(ExtraSettings.LA_SCREENSHOT)){
lastTimed=now;
startShot();
handler.postDelayed(new Runnable(){
@Override
public void run(){
if(screenOn&&pending!=null){
record(LastActivityDb.REASON_ACTIVE,System.currentTimeMillis(),fgNow);
}
}
},10000L);
}
}

private static void endVideo(){
misses=0;
final Context c=app;
execRecord(new Runnable(){
@Override
public void run(){
finishVideo(c);
}
});
}

// Record thread: runs after every record queued before it
private static void finishVideo(Context c){
try{
android.content.SharedPreferences s=state(c);
String pkg=s.getString("vpkg",null);
if(pkg==null){
return;
}
long start=s.getLong("vstart",0L);
long last=s.getLong("vlast",0L);
LastActivityDb.get(c).keepOneRecord(pkg,start,last+POLL_MS);
AppLog.w("[INFO] [LastActivity] Video session of "+pkg+": one record kept...");
s.edit().remove("vpkg").remove("vstart").remove("vlast").commit();
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Video session not finished (tries again later): "+t);
}
}

private static boolean sideWanted(Context c,String pkg){
return pkg!=null&&ExtraSettings.getBool(ExtraSettings.LA_UPDATE_LAST)
&&LastActivityFilters.isRecorded(c,pkg)&&LastActivityFilters.todayLimit(c,pkg)>0
&&!LastActivityFilters.shotAllowed(c,pkg)&&!isVideoPlayer(c,pkg);
}

// The newest side picture of an app at its limit; saved at once so that it survives a kill
private static void holdSide(final Context c,final String pkg,final Shot shot){
execRecord(new Runnable(){
@Override
public void run(){
android.content.SharedPreferences s=state(c);
if(!pkg.equals(s.getString("spkg",pkg))){
finishSide(c);
}
String old=s.getString("sfile",null);
s.edit().putString("spkg",pkg).putString("sfile",shot.name).putLong("stime",shot.timeMs)
.putInt("sw",shot.width).putInt("sh",shot.height).putLong("sbytes",shot.bytes).commit();
if(old!=null&&!old.equals(shot.name)){
LastActivityDb.shotFile(c,old).delete();
}
}
});
}

private static void finishSide(Context c){
try{
android.content.SharedPreferences s=state(c);
String pkg=s.getString("spkg",null);
if(pkg==null){
return;
}
LastActivityDb.Record r=new LastActivityDb.Record();
r.shotFile=s.getString("sfile",null);
r.shotTimeMs=s.getLong("stime",0L);
r.shotWidth=s.getInt("sw",0);
r.shotHeight=s.getInt("sh",0);
r.shotBytes=s.getLong("sbytes",0L);
if(r.shotFile!=null&&LastActivityDb.shotFile(c,r.shotFile).exists()){
java.util.Calendar day=java.util.Calendar.getInstance();
day.setTimeInMillis(r.shotTimeMs);
day.set(java.util.Calendar.HOUR_OF_DAY,0);
day.set(java.util.Calendar.MINUTE,0);
day.set(java.util.Calendar.SECOND,0);
day.set(java.util.Calendar.MILLISECOND,0);
if(!LastActivityDb.get(c).replaceLastShot(pkg,day.getTimeInMillis(),r)){
// No record of that day is left to update: the picture is not added over the limit
LastActivityDb.shotFile(c,r.shotFile).delete();
}
}
s.edit().remove("spkg").remove("sfile").commit();
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Last screenshot not updated (tries again later): "+t);
}
}

private static void onScreenOffNow(){
handler.removeCallbacks(SWITCH);
switchPkg=null;
handler.removeCallbacks(SHOT);
shotScheduled=false;

long now=System.currentTimeMillis();

if(ExtraSettings.getBool(ExtraSettings.LA_ENABLED)&&activity){
record(LastActivityDb.REASON_SCREEN_OFF,now,fgNow);
}else{
closeFg(now);
}

fgSinceWall=0L;

endVideo();
execRecord(new Runnable(){
@Override
public void run(){
finishSide(app);
}
});
}

private static void stopAll(){
handler.removeCallbacks(PAUSE);
handler.removeCallbacks(ACTIVE);
handler.removeCallbacks(SHOT);
handler.removeCallbacks(SWITCH);
handler.removeCallbacks(WATCH);
switchPkg=null;
activeScheduled=false;
shotScheduled=false;
activity=false;
usedMs.clear();

if(pending!=null){
LastActivityDb.shotFile(app,pending.name).delete();
pending=null;
}

AppLog.w("[INFO] [LastActivity] Turned off: timers stopped...");
}

// Time the app in front has been in front (only while the screen is on) goes to the "used" list
private static void closeFg(long now){
if(fgNow!=null&&fgSinceWall>0L&&now>fgSinceWall){
Long old=usedMs.get(fgNow);
usedMs.put(fgNow,Long.valueOf((old==null?0L:old.longValue())+(now-fgSinceWall)));
}

fgSinceWall=0L;
}

private static void record(String reason,long timeMs,String fgPackage){
if(AppShortcuts.isTerminated(app)){
stopAll();
return;
}

long now=System.currentTimeMillis();

handler.removeCallbacks(PAUSE);
handler.removeCallbacks(ACTIVE);
activeScheduled=false;
activity=false;

closeFg(now);

if(screenOn){
fgSinceWall=now;
}

// What was used since the previous record (longest first is decided when it is shown; here the order of use)
final LinkedHashMap<String,Long> used=new LinkedHashMap<String,Long>(usedMs);
usedMs.clear();

Shot shot=pending;
pending=null;

// A screenshot from before the previous record belongs to that one, not to this one
if(shot!=null&&shot.timeMs<lastRecordWall){
LastActivityDb.shotFile(app,shot.name).delete();
shot=null;
}

// An app switch record only takes a screenshot made after the app came to the front
if(shot!=null&&LastActivityDb.REASON_SWITCH.equals(reason)&&shot.timeMs<fgFrontWall){
LastActivityDb.shotFile(app,shot.name).delete();
shot=null;
}

lastRecordWall=now;
lastRecordPkg=fgPackage;

final String reasonF=reason;
final long timeF=timeMs;
final String fgF=fgPackage;
final Shot shotF=shot;
final Context c=app;

execRecord(new Runnable(){
@Override
public void run(){
try{
write(c,reasonF,timeF,fgF,used,shotF);
}catch(Throwable t){
AppLog.w("[ERROR] [LastActivity] Could not write a record: "+t.getClass().getSimpleName()+": "+t.getMessage()+"...");

if(shotF!=null){
LastActivityDb.shotFile(c,shotF.name).delete();
}
}
}
});
}

// ===================== Writing a record (worker thread) =====================

private static void write(Context c,String reason,long timeMs,String fgPackage,LinkedHashMap<String,Long> used,Shot shot){
// The other apps: root first (what the person can switch to), the apps used since the previous record otherwise
String fg=fgPackage;
ArrayList<String[]> others=null;

// The NOTIFICATION record (backup of the notification line) is not filtered: any app, no screenshot, no root dump
boolean backup=LastActivityDb.REASON_NOTIFICATION.equals(reason);

if(!backup&&rootUsable()){
StringBuilder dump=new StringBuilder();
int code=-1;

try{
code=RootSession.exec(c,DUMP_COMMAND,10000L,null,dump,DUMP_MAX_CHARS);
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Root dump failed: "+t.getClass().getSimpleName()+"...");
}

if(code==-1){
rootDownUntil=System.currentTimeMillis()+ROOT_RETRY_MS;
AppLog.w("[WARN] [LastActivity] Root is not available: records use Accessibility only (tries again in "+(ROOT_RETRY_MS/60000L)+" min)...");
}else if(code==0){
String[] top=new String[1];

others=parseDump(dump.toString(),top);

if(fg==null){
fg=top[0];
}
}
}

if(others==null||others.isEmpty()){
others=new ArrayList<String[]>();

for(String pkg:used.keySet()){
others.add(new String[]{pkg,""});
}
}

// Additional Filterings: an unchecked app gets no record and no screenshot; the per-day number limits its screenshots
if(!backup&&fg!=null&&!LastActivityFilters.isRecorded(c,fg)){
if(shot!=null){
LastActivityDb.shotFile(c,shot.name).delete();
}

AppLog.w("[INFO] [LastActivity] No record: "+fg+" is unchecked in Additional Filterings...");
return;
}

// The per-day limit of this app was reached (screenshots on, a limit above 0): the record says so, with links to change it
int limitReached=0;

if(!backup&&fg!=null&&ExtraSettings.getBool(ExtraSettings.LA_SCREENSHOT)){
int limitNow=LastActivityFilters.todayLimit(c,fg);

if(limitNow>0&&!LastActivityFilters.shotAllowed(c,fg)){
limitReached=limitNow;
}
}

if(!backup&&shot!=null&&fg!=null&&!LastActivityFilters.shotAllowed(c,fg)){
LastActivityDb.shotFile(c,shot.name).delete();
shot=null;
}

LastActivityDb.Record r=new LastActivityDb.Record();

r.timeMs=timeMs;
r.reason=reason;
r.fgPackage=fg;
r.fgLabel=fg==null?null:label(c,fg);
r.limitN=limitReached;
r.limitAct=0;

StringBuilder othersText=new StringBuilder();
int count=0;

for(int i=0;i<others.size()&&count<MAX_OTHERS;i++){
String[] o=others.get(i);

if(o[0].equals(fg)){
continue;
}

if(othersText.length()>0){
othersText.append('\n');
}

othersText.append(o[0]).append('\t').append(label(c,o[0])).append('\t').append(o[1]);
count++;
}

r.others=othersText.toString();

// Apps used since the previous record, with the seconds each was in front (the app in front now is the one of the record)
StringBuilder usedText=new StringBuilder();

for(Map.Entry<String,Long> e:used.entrySet()){
long seconds=e.getValue().longValue()/1000L;

if(seconds<1L){
continue;
}

if(usedText.length()>0){
usedText.append('\n');
}

usedText.append(e.getKey()).append('\t').append(label(c,e.getKey())).append('\t').append(seconds);
}

r.used=usedText.toString();

if(shot!=null&&LastActivityDb.shotFile(c,shot.name).exists()){
r.shotFile=shot.name;
r.shotTimeMs=shot.timeMs;
r.shotWidth=shot.width;
r.shotHeight=shot.height;
r.shotBytes=shot.bytes;
}

LastActivityDb db=LastActivityDb.get(c);
long id=db.insert(r);

AppLog.w("[INFO] [LastActivity] Record #"+id+" ("+reason+", "+(fg==null?"?":fg)+(r.shotFile!=null?", screenshot "+(r.shotBytes/1024)+" KB":"")+")...");

if(System.currentTimeMillis()-lastPruneWall>=PRUNE_EVERY_MS){
pruneNow(c);
}
}

private static void pruneNow(Context c){
lastPruneWall=System.currentTimeMillis();

LastActivityDb.get(c).prune(
ExtraSettings.getInt(ExtraSettings.LA_KEEP_DAYS),
ExtraSettings.getInt(ExtraSettings.LA_MAX_MB)*1024L*1024L
);
}

private static boolean rootUsable(){
return System.currentTimeMillis()>=rootDownUntil;
}

/** Name of the app (kept with the record, so it still reads well when the app is removed later). */
public static String label(Context c,String pkg){
String known=LABELS.get(pkg);

if(known!=null){
return known;
}

String name=pkg;

try{
PackageManager pm=c.getPackageManager();
CharSequence l=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0));

if(l!=null&&l.length()>0){
name=l.toString();
}
}catch(Throwable ignored){
int dot=pkg.lastIndexOf('.');

if(dot>=0&&dot<pkg.length()-1){
name=pkg.substring(dot+1);
}
}

LABELS.put(pkg,name);
return name;
}

// ===================== Reading dumpsys =====================

/**
 * Recent tasks of "dumpsys activity recents" (the apps the person can switch to, newest first, the home screen left out) as
 * {package, "v" when the task is visible on the screen or ""}; top[0] gets the package of the resumed activity when it is found.
 */
static ArrayList<String[]> parseDump(String text,String[] top){
ArrayList<String[]> result=new ArrayList<String[]>();

int split=text.indexOf(SPLIT);
String recents=split>=0?text.substring(0,split):text;
String visibleText=split>=0?text.substring(split+SPLIT.length()):"";

HashSet<String> visibleIds=new HashSet<String>();
String[] lines=visibleText.split("\n");

for(int i=0;i<lines.length;i++){
Matcher v=VISIBLE_TASK.matcher(lines[i]);

if(v.find()){
visibleIds.add(v.group(1));
}else if(top!=null&&top[0]==null){
Matcher t=TOP_ACTIVITY.matcher(lines[i]);

if(t.find()){
top[0]=t.group(1);
}
}
}

HashSet<String> seen=new HashSet<String>();
String taskId=null;
String type="";
boolean waiting=false;

lines=recents.split("\n");

for(int i=0;i<lines.length;i++){
String line=lines[i];
Matcher h=RECENT_HEADER.matcher(line);

if(h.find()){
taskId=h.group(1);
type="";
waiting=true;

Matcher t=TASK_TYPE.matcher(line);

if(t.find()){
type=t.group(1);
}

continue;
}

int at=line.indexOf("mActivityComponent=");

if(at>=0&&waiting){
waiting=false;

String comp=line.substring(at+"mActivityComponent=".length()).trim();
int slash=comp.indexOf('/');
String pkg=slash>0?comp.substring(0,slash):comp;

if(pkg.length()==0||type.equals("home")||type.equals("recents")||!seen.add(pkg)){
continue;
}

result.add(new String[]{pkg,taskId!=null&&visibleIds.contains(taskId)?"v":""});
}
}

return result;
}

// ===================== Screenshots (worker thread) =====================

/** Opacity of the overlays to 0 (hide) or back to 1. True when any of them was on screen. */
private static boolean hideOverlays(final boolean hide){
// The overlay windows may only be changed on the main thread; screenshots run on the worker thread
if(android.os.Looper.myLooper()==android.os.Looper.getMainLooper()){
return applyOverlays(hide);
}

final boolean[] result=new boolean[]{true};
final java.util.concurrent.CountDownLatch done=new java.util.concurrent.CountDownLatch(1);

new Handler(android.os.Looper.getMainLooper()).post(new Runnable(){
@Override
public void run(){
try{
result[0]=applyOverlays(hide);
}finally{
done.countDown();
}
}
});

try{
// On a timeout the result stays true, so that the restore is still done
done.await(1000L,java.util.concurrent.TimeUnit.MILLISECONDS);
}catch(InterruptedException e){
Thread.currentThread().interrupt();
}

return result[0];
}

private static boolean applyOverlays(boolean hide){
boolean any=false;

try{
any|=FloatingMuteService.hideForScreenshot(hide);
}catch(Throwable ignored){
}

try{
any|=UnsetRotateTile.hideForScreenshot(hide);
}catch(Throwable ignored){
}

try{
any|=UnsetRotateOverlay.hideForScreenshot(hide);
}catch(Throwable ignored){
}

return any;
}

// Failsafe: the overlays are never left invisible
private static final Runnable RESTORE_OVERLAYS=new Runnable(){
@Override
public void run(){
hideOverlays(false);
}
};

private static void startShot(){
if(AppShortcuts.isTerminated(app)){
return;
}

if(shotRunning||!screenOn||!ExtraSettings.getBool(ExtraSettings.LA_SCREENSHOT)||!rootUsable()){
return;
}

try{
KeyguardManager keyguard=(KeyguardManager)app.getSystemService(Context.KEYGUARD_SERVICE);

if(keyguard!=null&&keyguard.isKeyguardLocked()){
return;
}
}catch(Throwable ignored){
}

// Additional Filterings: no screencap for an unchecked app or one that has reached its screenshots per day
String frontApp=fgNow;

if(frontApp!=null){
boolean skip=false;

try{
skip=!LastActivityFilters.isRecorded(app,frontApp)||(!LastActivityFilters.shotAllowed(app,frontApp)&&!sideWanted(app,frontApp));
}catch(Throwable ignored){
}

if(skip){
lastShotWall=System.currentTimeMillis();
return;
}
}

final String shotPkg=frontApp;
shotRunning=true;
lastShotWall=System.currentTimeMillis();

final Context c=app;

// The floating mute button and the alternative Auto-Rotate Helper overlay are made invisible for the capture
final boolean hidden=ExtraSettings.getBool(ExtraSettings.LA_HIDE_OVERLAYS)&&hideOverlays(true);

if(hidden){
handler.postDelayed(RESTORE_OVERLAYS,8000L);
}

shotExec.execute(new Runnable(){
@Override
public void run(){
Shot made=null;

try{
if(hidden){
// Two or three frames, so the windows are really gone
Thread.sleep(150L);
}

made=takeShot(c);
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Screenshot failed: "+t.getClass().getSimpleName()+": "+t.getMessage()+"...");
}

final Shot result=made;

post(new Runnable(){
@Override
public void run(){
shotRunning=false;

if(hidden){
handler.removeCallbacks(RESTORE_OVERLAYS);
hideOverlays(false);
}

if(result==null){
return;
}

if(sideWanted(c,shotPkg)){
// Only when the same app is still in front, so the picture really is its own
if(shotPkg.equals(fgNow)){
holdSide(c,shotPkg,result);
}else{
LastActivityDb.shotFile(c,result.name).delete();
}
return;
}

if(pending!=null){
LastActivityDb.shotFile(c,pending.name).delete();
}

if(ExtraSettings.getBool(ExtraSettings.LA_ENABLED)){
pending=result;
}else{
LastActivityDb.shotFile(c,result.name).delete();
}
}
});
}
});
}

/** screencap (root) -> the chosen size (50% of the width and height by default) -> WEBP 95%, 90%, ... down to the lowest quality until the file is smaller than the maximum filesize. */
private static Shot takeShot(Context c) throws Exception{
long takenMs=System.currentTimeMillis();

File png=new File(ScreenshotTools.tmpDir(c),"la_"+takenMs+".png");
String path=png.getAbsolutePath();
StringBuilder log=new StringBuilder();

int code=RootSession.exec(c,"screencap -p "+path+" && chmod 666 "+path,15000L,log);

if(code!=0){
if(code==-1){
rootDownUntil=System.currentTimeMillis()+ROOT_RETRY_MS;
AppLog.w("[WARN] [LastActivity] Root is not available: no screenshots for now (tries again in "+(ROOT_RETRY_MS/60000L)+" min)...");
}else{
AppLog.w("[WARN] [LastActivity] screencap failed (code "+code+")...");
}

removePng(c,png);
return null;
}

Bitmap full=null;
Bitmap small=null;

try{
full=BitmapFactory.decodeFile(path);

if(full==null){
return null;
}

int scale=ExtraSettings.getInt(ExtraSettings.LA_SHOT_SCALE);
int width=Math.max(1,Math.round(full.getWidth()*scale/100f));
int height=Math.max(1,Math.round(full.getHeight()*scale/100f));

if(width==full.getWidth()&&height==full.getHeight()){
// 100%: the picture is used as it is
small=full;
}else{
small=Bitmap.createScaledBitmap(full,width,height,true);

if(small!=full){
full.recycle();
}
}

full=null;

// The original PNG is not needed any more and is never changed: only the encoded copies are made from the small bitmap
removePng(c,png);

long limit=ExtraSettings.getInt(ExtraSettings.LA_SHOT_MAX_KB)*1024L;
int lowest=ExtraSettings.getInt(ExtraSettings.LA_SHOT_MIN_QUALITY);
int quality=FIRST_QUALITY;
byte[] data;

while(true){
data=encode(small,quality);

if(data.length<limit||quality<=lowest){
break;
}

quality-=QUALITY_STEP;

if(quality<lowest){
quality=lowest;
}
}

String name="s_"+takenMs+".webp";
FileOutputStream out=new FileOutputStream(LastActivityDb.shotFile(c,name));

try{
out.write(data);
out.flush();
}finally{
out.close();
}

Shot shot=new Shot();

shot.name=name;
shot.timeMs=takenMs;
shot.width=width;
shot.height=height;
shot.bytes=data.length;
return shot;
}finally{
if(full!=null){
full.recycle();
}

if(small!=null){
small.recycle();
}

removePng(c,png);
}
}

private static byte[] encode(Bitmap bitmap,int quality) throws Exception{
ByteArrayOutputStream bytes=new ByteArrayOutputStream(64*1024);

bitmap.compress(webpFormat(),quality,bytes);
return bytes.toByteArray();
}

// The lossy WEBP on Android 11 and newer (found by name, older SDKs do not have it), the plain WEBP before that
private static Bitmap.CompressFormat webpFormat(){
if(Build.VERSION.SDK_INT>=30){
try{
return Bitmap.CompressFormat.valueOf("WEBP_LOSSY");
}catch(Exception ignored){
}
}

return Bitmap.CompressFormat.WEBP;
}

private static void removePng(Context c,File png){
if(png.exists()&&!png.delete()&&png.exists()){
try{
RootSession.exec(c,"rm -f "+png.getAbsolutePath(),5000L,null);
}catch(Throwable ignored){
}
}
}
}
