package com.mifamiliaz.nbw3;

import android.content.Context;
import android.os.PowerManager;

import java.io.BufferedReader;
import java.io.DataOutputStream;
import java.io.InputStreamReader;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * One root shell kept open, so Magisk shows its "Superuser granted" toast once per session instead of once per command
 * (the same idea as the root shell of the battery reader).
 *
 * The session opens the first time root is needed (or at app start when the forced screen orientation is on) and stays open
 * while the phone is in use and for IDLE_CLOSE_MS after it was last in use. When the phone has not been in use for longer
 * than that, the shell is closed; the next command opens a new one.
 *
 * "In use" relies on touches first and foremost (taps, swipes, scrolls, typing: Last Activity, from the Touch & App Detector,
 * the overlay touch window or Usage access). A screen that is kept on without any touch (a stay-awake setting, a video, an app that
 * holds the screen on) does not keep the shell open. Only when no touch source is on at all does a screen that is on count as in use,
 * and then for SCREEN_ON_FALLBACK_MAX_MS in a row at most.
 */
public final class RootSession{

/** Stays open at least this long after the phone was last in use. */
public static final long IDLE_CLOSE_MS=10L*60L*1000L;

/** With the screen off, the shell closes once no command has used it for this long. */
public static final long SCREEN_OFF_CLOSE_MS=2L*60L*1000L;

private static volatile long lastCommandAt=0L;
private static long screenOffSince=0L;
private static final int CAPTURE_DEFAULT=200000;

private static final long WATCH_INTERVAL_MS=30000L;

// Without any touch source: a screen that stays on counts as in use for this long in a row (then only a touch or a command counts)
private static final long SCREEN_ON_FALLBACK_MAX_MS=30L*60L*1000L;
private static final long OPEN_TIMEOUT_MS=15000L;

// After root was refused (or did not answer) it is not asked for again for this long: otherwise every app switch would
// start another su and bring up another Magisk question / toast
private static final long OPEN_RETRY_MS=10000L;
private static volatile long openFailedAt=0L;
private static final String DONE="__NBW3_DONE__";

private static final Object LOCK=new Object();

private static Process process=null;
private static DataOutputStream out=null;
private static LinkedBlockingQueue<String> lines=null;
private static volatile long lastActiveAt=0L;
private static long screenOnSince=0L;// when the screen on streak started (fallback without touch source), 0 = screen off
private static long counter=0L;
private static Thread watchdog=null;

private RootSession(){
}

/** A person asked for root on purpose (the settings checkbox): the next command really tries again. */
public static void forgetFailure(){
openFailedAt=0L;
}

public static boolean isOpen(){
synchronized(LOCK){
return process!=null;
}
}

/** Opens the session on a background thread (app start). Nothing happens when it is already open. */
public static void openAsync(final Context context){
final Context app=context.getApplicationContext();

new Thread(new Runnable(){
@Override
public void run(){
synchronized(LOCK){
if(process==null){
open(app);
}
}
}
},"nbw3-root-session-open").start();
}

// For callers that have no Context at hand
private static Context appContext(){
try{
return (Context)Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null);
}catch(Throwable t){
AppLog.w("[WARN] [RootSession] No application context: "+t);
return null;
}
}

/** Runs one command in the shared session. The output goes to "capture" (may be null). Background threads only. */
public static int run(String command,long timeoutMs,StringBuilder capture){
return exec(appContext(),command,timeoutMs,null,capture,CAPTURE_DEFAULT);
}

/** The same, for commands with a lot of output. */
public static int run(String command,long timeoutMs,StringBuilder capture,int captureMax){
return exec(appContext(),command,timeoutMs,null,capture,captureMax);
}

/**
 * Runs one command in the open session (it is opened first when needed). Returns the exit code of the command,
 * -1 when root could not be opened and -999 when the command did not finish in time (the session is then closed).
 * Call it from a background thread.
 */
public static int exec(Context context,String command,long timeoutMs,StringBuilder log){
return exec(context,command,timeoutMs,log,null,0);
}

/**
 * The same as exec, but the output of the command (stdout and stderr, one line at a time) is put in "capture", up to
 * captureMax characters (the rest of the output is thrown away), instead of the short copy in the log. Used by Last Activity to read dumpsys.
 */
public static int exec(Context context,String command,long timeoutMs,StringBuilder log,StringBuilder capture,int captureMax){
synchronized(LOCK){
// The shell may have ended since the last command (root revoked, killed): start fresh
if(process!=null&&hasEnded(process)){
closeLocked("shell had ended");
}

if(process==null&&System.currentTimeMillis()-openFailedAt<OPEN_RETRY_MS){
if(log!=null){
log.append("root session: root did not answer a moment ago, not asked again yet\n");
}
return -1;
}

if(process==null&&(context==null||!open(context.getApplicationContext()))){
if(log!=null){
log.append("root session could not be opened\n");
}
return -1;
}

lastActiveAt=System.currentTimeMillis();
lastCommandAt=lastActiveAt;

try{
lines.clear();
long id=++counter;
String marker=DONE+id;

out.write(("( "+command+"\n) </dev/null 2>&1\n").getBytes("UTF-8"));
out.writeBytes("echo \""+marker+":$?\"\n");
out.flush();

StringBuilder output=new StringBuilder();
long end=System.currentTimeMillis()+timeoutMs;

while(true){
long left=end-System.currentTimeMillis();
String line=left<=0?null:lines.poll(left,TimeUnit.MILLISECONDS);

if(line==null){
closeLocked("command timed out");
if(log!=null){
log.append("root session: \"").append(command).append("\" -> timed out\n");
}
return -999;
}

if(line.equals("__NBW3_EOF__")){
closeLocked("shell ended");
if(log!=null){
log.append("root session: \"").append(command).append("\" -> the shell ended\n");
}
return -1;
}

if(line.startsWith(marker+":")){
int code;
try{
code=Integer.parseInt(line.substring(marker.length()+1).trim());
}catch(NumberFormatException e){
code=-1;
}

if(log!=null){
log.append("root session: \"").append(command).append("\" -> exit ").append(code);
if(output.length()>0){
log.append(" output: ").append(output.toString().trim());
}
log.append('\n');
}

lastActiveAt=System.currentTimeMillis();
lastCommandAt=lastActiveAt;
return code;
}

if(capture!=null){
if(capture.length()<captureMax){
capture.append(line).append('\n');
}
}else if(output.length()<2000){
output.append(line).append('\n');
}
}
}catch(Exception e){
closeLocked("command failed: "+e.getClass().getSimpleName());
if(log!=null){
log.append("root session failed: ").append(e).append('\n');
}
return -1;
}
}
}

public static void close(){
synchronized(LOCK){
closeLocked("closed");
}
}

// ---------------------------------------------------------------

private static boolean open(Context app){
try{
AppLog.w("[INFO] [RootSession] Opening the root shell...");

Process p=Runtime.getRuntime().exec("su");
final LinkedBlockingQueue<String> queue=new LinkedBlockingQueue<String>();
final BufferedReader reader=new BufferedReader(new InputStreamReader(p.getInputStream()));

Thread t=new Thread(new Runnable(){
@Override
public void run(){
try{
String line;
while((line=reader.readLine())!=null){
queue.add(line);
}
}catch(Exception ignored){
}
queue.add("__NBW3_EOF__");
}
},"nbw3-root-session-reader");
t.setDaemon(true);
t.start();

// Whatever su itself writes to its error output is read and thrown away, so that pipe can never fill up and block it
final java.io.InputStream errors=p.getErrorStream();
Thread e=new Thread(new Runnable(){
@Override
public void run(){
try{
byte[] buffer=new byte[512];
while(errors.read(buffer)>=0){
}
}catch(Exception ignored){
}
}
},"nbw3-root-session-errors");
e.setDaemon(true);
e.start();

DataOutputStream o=new DataOutputStream(p.getOutputStream());
o.writeBytes("id\n");
o.writeBytes("echo __NBW3_READY__\n");
o.flush();

boolean root=false;
boolean ready=false;
long end=System.currentTimeMillis()+OPEN_TIMEOUT_MS;

while(!ready){
long left=end-System.currentTimeMillis();
String line=left<=0?null:queue.poll(left,TimeUnit.MILLISECONDS);

if(line==null||line.equals("__NBW3_EOF__")){
break;
}
if(line.contains("uid=0")){
root=true;
}
if(line.equals("__NBW3_READY__")){
ready=true;
}
}

if(!root||!ready){
try{
p.destroy();
}catch(Exception ignored){
}
openFailedAt=System.currentTimeMillis();
AppLog.w("[WARN] [RootSession] Root did not answer; no session.");
return false;
}

process=p;
out=o;
lines=queue;
lastActiveAt=System.currentTimeMillis();
screenOnSince=0L;
screenOffSince=0L;
lastCommandAt=lastActiveAt;
openFailedAt=0L;
startWatchdog(app);
AppLog.w("[INFO] [RootSession] Root shell is open (closes after "+(IDLE_CLOSE_MS/60000L)+" minutes without the phone in use).");
return true;
}catch(Exception ex){
openFailedAt=System.currentTimeMillis();
AppLog.w("[WARN] [RootSession] Could not open the root shell: "+ex.getClass().getSimpleName()+": "+ex.getMessage());
return false;
}
}

private static boolean hasEnded(Process p){
try{
p.exitValue();
return true;
}catch(IllegalThreadStateException running){
return false;
}
}

private static void closeLocked(String why){
Process p=process;

if(p!=null){
AppLog.w("[INFO] [RootSession] Root shell closed ("+why+").");
try{
if(out!=null){
out.writeBytes("exit\n");
out.flush();
}
}catch(Exception ignored){
}
try{
p.destroy();
}catch(Exception ignored){
}
}

process=null;
out=null;
lines=null;
}

// Checks every 30 seconds: a touch since the last check counts as in use (without a touch source: a screen that is on, for 30 minutes at most);
// once the phone has not been in use for 15 minutes the shell closes
private static void startWatchdog(final Context app){
if(watchdog!=null&&watchdog.isAlive()){
return;
}

watchdog=new Thread(new Runnable(){
@Override
public void run(){
while(true){
try{
Thread.sleep(WATCH_INTERVAL_MS);
}catch(InterruptedException e){
return;
}

// Touches first (read outside the lock: Usage access can take a moment)
long touchAt=0L;
boolean touchSource=false;

try{
touchSource=LastActivityTracker.hasActiveSource(app);

if(touchSource){
touchAt=LastActivityTracker.getLastActivityMillis(app);
}
}catch(Throwable ignored){
}

synchronized(LOCK){
if(process==null){
watchdog=null;
return;
}

long now=System.currentTimeMillis();

// Screen off: close after a short grace time without commands, so a quick lock does not restart the shell
try{
PowerManager screen=(PowerManager)app.getSystemService(Context.POWER_SERVICE);

if(screen!=null&&!screen.isInteractive()){
if(screenOffSince==0L){
screenOffSince=now;
}

if(now-Math.max(screenOffSince,lastCommandAt)>=SCREEN_OFF_CLOSE_MS){
closeLocked("screen off");
watchdog=null;
return;
}
}else{
screenOffSince=0L;
}
}catch(Exception ignored){
}

if(touchSource){
// A touch, swipe, scroll or typing since the last check keeps the shell open; a screen that is on does not
if(touchAt>lastActiveAt&&touchAt<=now+1000L){
lastActiveAt=Math.min(touchAt,now);
}

screenOnSince=0L;
}else{
// No touch source is on: the screen is all there is to go by, for a limited time in a row
try{
PowerManager power=(PowerManager)app.getSystemService(Context.POWER_SERVICE);

if(power!=null&&power.isInteractive()){
if(screenOnSince==0L){
screenOnSince=now;
}

if(now-screenOnSince<SCREEN_ON_FALLBACK_MAX_MS){
lastActiveAt=now;
}
}else{
screenOnSince=0L;
}
}catch(Exception ignored){
}
}

if(System.currentTimeMillis()-lastActiveAt>=IDLE_CLOSE_MS){
closeLocked("phone not in use for "+(IDLE_CLOSE_MS/60000L)+" minutes"+(touchSource?" (no touches)":" (screen only)"));
watchdog=null;
return;
}
}
}
}
},"nbw3-root-session-watch");
watchdog.setDaemon(true);
watchdog.start();
}
}
