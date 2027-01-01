package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;

import java.util.Locale;

public class UptimeTracker{

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_LAST_RECORDED_RUNNING_DURATION="last_recorded_running_duration";
private static final String KEY_ACCUMULATED_RUNNING_DURATION_MS="accumulated_running_duration_ms";

private static final Object LOCK=new Object();

private static Context appContext;
private static Handler handler;
private static Runnable saveRunnable;
private static boolean initialized=false;
private static long startElapsed=0L;
private static long accumulatedMs=0L;

private UptimeTracker(){}

public static void init(Context context){
synchronized(LOCK){
if(initialized){
return;
}

appContext=context.getApplicationContext()!=null
?context.getApplicationContext()
:context;

ExtraSettings.init(appContext);

accumulatedMs=getPrefs().getLong(KEY_ACCUMULATED_RUNNING_DURATION_MS,0L);

long now=SystemClock.elapsedRealtime();
startElapsed=now;

if(Build.VERSION.SDK_INT>=24){
try{
long processStart=Process.getStartElapsedRealtime();
if(processStart>0L&&processStart<=now){
startElapsed=processStart;
}
}catch(Throwable ignored){}
}

handler=new Handler(Looper.getMainLooper());
saveRunnable=new Runnable(){
@Override
public void run(){
save();
handler.postDelayed(this,ExtraSettings.getUptimeSaveIntervalMs());
}
};
handler.postDelayed(saveRunnable,ExtraSettings.getUptimeSaveIntervalMs());

initialized=true;
}
}

/** Called when the save interval is changed in Extra App Settings: the new interval starts now. */
public static void onSaveIntervalChanged(){
synchronized(LOCK){
if(!initialized||handler==null||saveRunnable==null){
return;
}

handler.removeCallbacks(saveRunnable);
handler.postDelayed(saveRunnable,ExtraSettings.getUptimeSaveIntervalMs());
}
}

public static long getSessionMillis(){
synchronized(LOCK){
if(!initialized){
return 0L;
}
return Math.max(0L,SystemClock.elapsedRealtime()-startElapsed);
}
}

public static long getTotalMillis(){
synchronized(LOCK){
return accumulatedMs+getSessionMillis();
}
}

public static String formatSession(){
long totalSeconds=getSessionMillis()/1000L;
return String.format(
Locale.US,
"%02dh %02dm %02ds",
totalSeconds/3600L,
(totalSeconds%3600L)/60L,
totalSeconds%60L
);
}

public static void save(){
synchronized(LOCK){
if(!initialized||appContext==null){
return;
}

getPrefs().edit()
.putLong(KEY_ACCUMULATED_RUNNING_DURATION_MS,getTotalMillis())
.putString(KEY_LAST_RECORDED_RUNNING_DURATION,formatSession())
.apply();
}
}

private static SharedPreferences getPrefs(){
return appContext.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
}

}
