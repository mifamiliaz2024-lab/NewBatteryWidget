package com.mifamiliaz.nbw3;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/**
 * "Last Activity": the last time the phone was used by a person.
 *
 * Sources, whichever is on in the phone (plus the invisible overlay and unlock / screen on / screen off, via PhoneUseMonitor) (both are used when both are on, the newer time wins):
 * 1) Accessibility: the Touch & App Detector service tells this class about every tap, scroll and typing
 *    (onAccessibilityActivity), and about the app that came to the front (onAppInFront).
 * 2) Usage access: UsageStatsManager events (user interaction and keyguard hidden = unlock; apps to front / back and screen on do not count).
 *
 * Nothing about what was touched or typed is ever stored, only the time (and the package name of the front app).
 */
public final class LastActivityTracker{

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_LAST_ACTIVITY="last_activity_timestamp";

private static final long SAVE_EVERY_MS=5000L;
private static final long USAGE_REFRESH_MS=10000L;
private static final long USAGE_FIRST_LOOKBACK_MS=6L*60L*60L*1000L;

// UsageEvents.Event types by number (some are newer than this app's minimum SDK)
private static final int EV_FOREGROUND=1;
private static final int EV_BACKGROUND=2;
private static final int EV_SCREEN_INTERACTIVE=15;
private static final int EV_KEYGUARD_HIDDEN=18;
private static final int EV_USER_INTERACTION=7;

private static volatile long lastTouchWall=0L;
private static volatile long lastSavedWall=0L;
private static volatile String frontPackage=null;
private static volatile String otherPackage=null;// the newest front app that is not this app

private static long usageLastEventWall=0L;
private static String usageFrontPackage=null;
private static String usageOtherPackage=null;
private static long usageQueryEnd=0L;
private static long usageRefreshedAt=0L;

private static final Object LOCK=new Object();

private LastActivityTracker(){}

// ===================== From the accessibility service =====================

public static void onAccessibilityActivity(Context context){
long now=System.currentTimeMillis();

// The time the notification line shows now, before it is replaced (after a restart: the saved one)
long previous=lastTouchWall;

if(previous==0L&&context!=null){
try{
previous=context.getApplicationContext().getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).getLong(KEY_LAST_ACTIVITY,0L);
}catch(Throwable ignored){
}
}

lastTouchWall=now;

// A long pause is over: the Last Activity history keeps the old time as a NOTIFICATION record
if(context!=null&&previous>0L){
try{
ActivityRecorder.onNotificationLineOverwritten(context,previous,now);
}catch(Throwable ignored){
}
}

if(context!=null&&now-lastSavedWall>=SAVE_EVERY_MS){
lastSavedWall=now;

try{
context.getApplicationContext()
.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE)
.edit()
.putLong(KEY_LAST_ACTIVITY,now)
.apply();
}catch(Throwable ignored){
}
}
}

public static void onAppInFront(Context context,String packageName){
if(packageName!=null&&packageName.length()>0){
frontPackage=packageName;

if(context==null||!packageName.equals(context.getPackageName())){
otherPackage=packageName;
}
}
}

// ===================== Reading =====================

/** Time of the last activity (System.currentTimeMillis), or 0 when there is no record and no source is on. */
public static long getLastActivityMillis(Context context){
long best=lastTouchWall;

if(best==0L){
try{
best=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).getLong(KEY_LAST_ACTIVITY,0L);
}catch(Throwable ignored){
}
}

if(hasUsageAccess(context)){
refreshUsage(context);

synchronized(LOCK){
if(usageLastEventWall>best){
best=usageLastEventWall;
}
}
}

return best;
}

/** True when at least one of the two sources is on right now. */
public static boolean hasActiveSource(Context context){
return TouchAppDetectService.isEnabled(context)||PhoneUseMonitor.isOverlayActive()||hasUsageAccess(context);
}

/** Package name of the app on the screen (accessibility first, then Usage access), or null. */
public static String getForegroundPackage(Context context){
if(TouchAppDetectService.isConnected()&&frontPackage!=null){
return frontPackage;
}

if(hasUsageAccess(context)){
refreshUsage(context);

synchronized(LOCK){
if(usageFrontPackage!=null){
return usageFrontPackage;
}
}
}

return frontPackage;
}

/**
 * The newest app that came to the front other than this app (accessibility first, then Usage access),
 * or null when neither source is on or nothing was seen yet.
 */
public static String getRecentOtherPackage(Context context){
if(TouchAppDetectService.isConnected()&&otherPackage!=null){
return otherPackage;
}

if(hasUsageAccess(context)){
refreshUsage(context,true);

synchronized(LOCK){
if(usageOtherPackage!=null){
return usageOtherPackage;
}
}
}

return otherPackage;
}

// ===================== Usage access =====================

public static boolean hasUsageAccess(Context context){
try{
AppOpsManager appOps=(AppOpsManager)context.getSystemService(Context.APP_OPS_SERVICE);

int mode=appOps.checkOpNoThrow(
"android:get_usage_stats",
android.os.Process.myUid(),
context.getPackageName()
);

if(mode==AppOpsManager.MODE_DEFAULT){
return context.checkCallingOrSelfPermission(
"android.permission.PACKAGE_USAGE_STATS"
)==PackageManager.PERMISSION_GRANTED;
}

return mode==AppOpsManager.MODE_ALLOWED;
}catch(Throwable t){
return false;
}
}

// Reads only the events since the last read, at most every USAGE_REFRESH_MS
private static void refreshUsage(Context context){
refreshUsage(context,false);
}

private static void refreshUsage(Context context,boolean force){
long now=System.currentTimeMillis();

synchronized(LOCK){
if(!force&&now-usageRefreshedAt<USAGE_REFRESH_MS&&usageRefreshedAt!=0L){
return;
}

usageRefreshedAt=now;
}

try{
UsageStatsManager usage=(UsageStatsManager)context.getSystemService(Context.USAGE_STATS_SERVICE);

if(usage==null){
return;
}

long begin;

synchronized(LOCK){
begin=usageQueryEnd==0L?now-USAGE_FIRST_LOOKBACK_MS:usageQueryEnd-1000L;
}

UsageEvents events=usage.queryEvents(begin,now);
UsageEvents.Event event=new UsageEvents.Event();

long latest=0L;
String front=null;
String frontOther=null;
String own=context.getPackageName();

while(events!=null&&events.hasNextEvent()){
events.getNextEvent(event);

int type=event.getEventType();

if(type==EV_FOREGROUND){
String pkg=event.getPackageName();

if(pkg!=null){
front=pkg;

if(!pkg.equals(own)){
frontOther=pkg;
}
}
}

// Only the person's own input counts: apps coming to the front or going to the back and the screen
// turning on also happen by themselves (notifications, lock screen, alarms)
if(type==EV_USER_INTERACTION||type==EV_KEYGUARD_HIDDEN){
if(event.getTimeStamp()>latest){
latest=event.getTimeStamp();
}
}
}

synchronized(LOCK){
usageQueryEnd=now;

if(latest>usageLastEventWall){
usageLastEventWall=latest;
}

if(front!=null){
usageFrontPackage=front;
}

if(frontOther!=null){
usageOtherPackage=frontOther;
}
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Usage access read failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}
}
