package com.mifamiliaz.nbw3;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * Captures clipboard changes for Clipboard History. Event driven (OnPrimaryClipChangedListener), no polling.
 *
 * It is NOT a service and never shows a notification: the listener lives inside the app's own notification service
 * (BatteryForegroundService), so the app still has one notification only; the optional line "Clipboard History: On." of
 * that notification (Extra App Settings > Show Clipboard History Status) tells whether it is capturing.
 *
 * Android 10 and newer only let the focused app (or the default keyboard) read the clipboard; when the system refuses the
 * read, nothing is stored here (the Clipboard Reader, the root read and opening the page pick the text up instead).
 */
public final class ClipboardCapture implements ClipboardManager.OnPrimaryClipChangedListener{

/** Intent extra: open the main screen on the Clipboard History page. */
public static final String EXTRA_OPEN_CLIPBOARD="open_clipboard_history_page";

private static ClipboardCapture instance=null;

private final Context app;
private final ClipboardManager clipboard;

private ClipboardCapture(Context app,ClipboardManager clipboard){
this.app=app;
this.clipboard=clipboard;
}

/** True while the clipboard listener is registered. */
public static synchronized boolean isRunning(){
return instance!=null;
}

/** The app's notification service is not switched off in the app settings (same rule as BatteryForegroundService). */
public static boolean notificationServiceAllowed(Context context){
try{
SharedPreferences prefs=context.getSharedPreferences("nbw3_prefs",Context.MODE_PRIVATE);
return prefs.getBoolean("notification_service_enabled",true);
}catch(Exception e){
return true;
}
}

/**
 * Turns capture on (the on/off setting is saved by the caller). The listener is registered right away when the
 * notification service is running, or the notification service is started and registers it itself.
 * Returns false, doing nothing, when the notification service is switched off: there is no second notification to fall back on
 * (the Clipboard page switches the notification service on first when the user turns Clipboard History on).
 */
public static boolean start(Context context){
if(!notificationServiceAllowed(context)){
AppLog.w("[WARN] [ClipboardHistory] The notification service is off; Clipboard History has nothing to run in...");
return false;
}

if(BatteryForegroundService.isRunning()){
attach(context);
BatteryForegroundService.requestRefresh();
return true;
}

try{
Intent intent=new Intent(context,BatteryForegroundService.class);
if(Build.VERSION.SDK_INT>=26){
context.startForegroundService(intent);
}else{
context.startService(intent);
}
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Unable to start the notification service: "+e.getMessage()+"...");
return false;
}

return true;
}

/** Turns capture off (the caller saves the setting). */
public static void stop(Context context){
detach();
BatteryForegroundService.requestRefresh();
}

/** BatteryForegroundService calls this when it starts: registers the listener when Clipboard History is switched on. */
public static void attachIfEnabled(Context context){
if(ClipboardPrefs.getBool(context,ClipboardPrefs.SERVICE_ENABLED)){
attach(context);
}
}

public static synchronized void attach(Context context){
if(instance!=null){
return;
}

try{
Context app=context.getApplicationContext();
ClipboardManager cm=(ClipboardManager)app.getSystemService(Context.CLIPBOARD_SERVICE);

if(cm==null){
return;
}

ClipboardCapture capture=new ClipboardCapture(app,cm);
cm.addPrimaryClipChangedListener(capture);
instance=capture;
AppLog.w("[INFO] [ClipboardHistory] Capture started (inside the notification service)...");
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Unable to start the capture: "+e.getMessage()+"...");
}
}

public static synchronized void detach(){
ClipboardCapture capture=instance;

if(capture==null){
return;
}

instance=null;

try{
capture.clipboard.removePrimaryClipChangedListener(capture);
}catch(Exception ignored){
}

AppLog.w("[INFO] [ClipboardHistory] Capture stopped...");
}

/** Reads the current clipboard text, or null when empty, not text, or when Android refuses the read. */
public static String readClipboardText(Context context){
try{
ClipboardManager cm=(ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
if(cm==null||!cm.hasPrimaryClip()){
return null;
}
ClipData clip=cm.getPrimaryClip();
if(clip==null||clip.getItemCount()==0){
return null;
}
if(ClipboardPrefs.getBool(context,ClipboardPrefs.IGNORE_SENSITIVE)&&isSensitive(clip)){
return null;
}
CharSequence text=clip.getItemAt(0).coerceToText(context);
return text==null?null:text.toString();
}catch(Exception e){
return null;
}
}

private static boolean isSensitive(ClipData clip){
try{
ClipDescription d=clip.getDescription();
if(d!=null&&d.getExtras()!=null){
return d.getExtras().getBoolean("android.content.extra.IS_SENSITIVE",false);
}
}catch(Exception ignored){
}
return false;
}

@Override
public void onPrimaryClipChanged(){
if(!ClipboardPrefs.getBool(app,ClipboardPrefs.SERVICE_ENABLED)){
return;
}
if(ClipboardPrefs.getBool(app,ClipboardPrefs.IGNORE_OWN)&&ClipboardPrefs.isOwnCopyRecent()){
return;
}

final String text=readClipboardText(app);

if(text==null){
return;
}

storeAsync(app,text);
}

/**
 * Reads the clipboard and stores it like a normal capture. Used by the Clipboard Reader screen, which has focus
 * (Android 10 and newer only let the app in focus read the clipboard). Returns false when nothing could be read.
 */
public static boolean captureNow(Context context){
if(AppShortcuts.isTerminated(context)){
return true;
}
if(!ClipboardPrefs.getBool(context,ClipboardPrefs.SERVICE_ENABLED)){
return true;
}
if(ClipboardPrefs.getBool(context,ClipboardPrefs.IGNORE_OWN)&&ClipboardPrefs.isOwnCopyRecent()){
return true;
}

String text=readClipboardText(context);

if(text==null){
return false;
}

storeAsync(context.getApplicationContext(),text);
return true;
}

/** Stores text that was read some other way (through root), with the same on/off and own-copy rules as a normal capture. */
public static void captureText(Context context,String text){
if(AppShortcuts.isTerminated(context)){
return;
}
if(text==null||!ClipboardPrefs.getBool(context,ClipboardPrefs.SERVICE_ENABLED)){
return;
}
if(ClipboardPrefs.getBool(context,ClipboardPrefs.IGNORE_OWN)&&ClipboardPrefs.isOwnCopyRecent()){
return;
}
storeAsync(context.getApplicationContext(),text);
}

private static void storeAsync(final Context appContext,final String text){
new Thread(new Runnable(){
@Override
public void run(){
boolean changed=false;
try{
changed=ClipboardDb.get(appContext).addCaptured(text);
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Capture failed: "+e.getMessage()+"...");
}
if(changed){
new Handler(Looper.getMainLooper()).post(new Runnable(){
@Override
public void run(){
ClipboardDb.ChangeListener l=ClipboardDb.getChangeListener();
if(l!=null){
l.onClipboardChanged();
}
}
});
}
}
}).start();
}

}
