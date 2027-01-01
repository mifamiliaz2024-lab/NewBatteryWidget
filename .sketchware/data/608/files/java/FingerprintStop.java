package com.mifamiliaz.nbw3;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Third way to stop the Repeat Unplugged Alert (after plugging in and turning the setting off):
 * - screen off or phone locked: unlocking the phone (fingerprint, PIN, pattern...) stops it;
 * - screen on and unlocked: 3 seconds later a small dialog appears (FingerprintStopActivity)
 *   that accepts a fingerprint, or the PIN / pattern / password.
 * Only active while an alert is repeating and "Also stop the Alert with Fingerprint, PIN or Pattern" is on.
 */
public class FingerprintStop{

// The dialog comes up this long after the alert starts (or after the screen turns on)
private static final long DIALOG_DELAY_MS=3000L;

private static final Object LOCK=new Object();
private static final Handler handler=new Handler(Looper.getMainLooper());

private static final Runnable showRunnable=new Runnable(){
@Override
public void run(){
Context app;

synchronized(LOCK){
if(receiver==null||appContext==null){
return;
}

app=appContext;
}

// Still in use and unlocked 3 seconds later: show the dialog
if(isScreenOnAndUnlocked(app)){
showDialog(app);
}
}
};

private static void scheduleDialog(){
handler.removeCallbacks(showRunnable);
handler.postDelayed(showRunnable,DIALOG_DELAY_MS);
}
private static BroadcastReceiver receiver=null;
private static Context appContext=null;

private FingerprintStop(){
}

/** True when this phone has fingerprint hardware and at least one enrolled fingerprint. */
@SuppressWarnings("deprecation")
public static boolean isSupported(Context context){
if(Build.VERSION.SDK_INT<23){
return false;
}

try{
FingerprintManager manager=(FingerprintManager)context.getSystemService(Context.FINGERPRINT_SERVICE);

return manager!=null&&manager.isHardwareDetected()&&manager.hasEnrolledFingerprints();
}catch(Throwable t){
return false;
}
}

/** True when a screen lock (PIN, pattern, password) is set up. */
public static boolean isDeviceSecure(Context context){
try{
KeyguardManager keyguard=(KeyguardManager)context.getSystemService(Context.KEYGUARD_SERVICE);

if(keyguard==null){
return false;
}

return Build.VERSION.SDK_INT>=23?keyguard.isDeviceSecure():keyguard.isKeyguardSecure();
}catch(Throwable t){
return false;
}
}

/** True when the phone can confirm the owner in some way: a fingerprint or a screen lock. */
public static boolean isAvailable(Context context){
return isSupported(context)||isDeviceSecure(context);
}

/** The repeat alert has just started. */
public static void onAlertStarted(Context context){
try{
ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.REPEAT_FINGERPRINT_STOP)||!isAvailable(context)){
return;
}

Context app=context.getApplicationContext()!=null?context.getApplicationContext():context;

synchronized(LOCK){
unregisterLocked();
appContext=app;

receiver=new BroadcastReceiver(){
@Override
public void onReceive(Context c,Intent intent){
String action=intent!=null?intent.getAction():null;

if(Intent.ACTION_USER_PRESENT.equals(action)){
// The phone was unlocked (fingerprint, PIN, pattern...) while the alert was playing
BatteryForegroundService.stopAlertFromFingerprint();
}else if(Intent.ACTION_SCREEN_ON.equals(action)){
// Screen on: if the phone is in use and unlocked 3 seconds later, the dialog comes up
scheduleDialog();
}
}
};

IntentFilter filter=new IntentFilter();
filter.addAction(Intent.ACTION_USER_PRESENT);
filter.addAction(Intent.ACTION_SCREEN_ON);
app.registerReceiver(receiver,filter);
}

AppLog.w("[INFO] [FingerprintStop] Listening for an unlock or a fingerprint to stop the alert...");

// If the phone is in use and unlocked 3 seconds from now, the dialog comes up
scheduleDialog();
}catch(Throwable t){
AppLog.w("[ERROR] [FingerprintStop] Could not start: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

/** The repeat alert has ended (any reason). */
public static void onAlertStopped(){
handler.removeCallbacks(showRunnable);

synchronized(LOCK){
unregisterLocked();
}

FingerprintStopActivity.closeIfOpen();
}

private static void unregisterLocked(){
if(receiver!=null&&appContext!=null){
try{
appContext.unregisterReceiver(receiver);
}catch(Throwable ignored){
}
}

receiver=null;
}

static void showDialog(Context context){
try{
if(FingerprintStopActivity.isOpen()){
return;
}

Intent intent=new Intent(context,FingerprintStopActivity.class);
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS);
context.startActivity(intent);
}catch(Throwable t){
AppLog.w("[WARN] [FingerprintStop] Could not show the fingerprint dialog (is Display over other apps allowed?): "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

static boolean isScreenOnAndUnlocked(Context context){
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
}catch(Throwable t){
return false;
}
}
}
