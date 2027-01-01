package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * The vibration and the sound that go with the charger being plugged in or unplugged.
 * Everything is read from ExtraSettings (Extra App Settings > Sounds & Vibration).
 * Sounds are the files in the app's assets/sounds folder.
 */
public final class EventEffects{

private static final String SOUND_DIR="sounds";

private static final Handler HANDLER=new Handler(Looper.getMainLooper());

/**
 * Reports what happens to one sound that was started with a session id. Every method is called
 * on the main thread, at most one of finished / failed / interrupted is reported per session,
 * and nothing is reported for a session that was replaced (stale callbacks never arrive).
 */
public interface PlaybackListener{

/** The MediaPlayer really started to play (after any sound delay and volume boost). */
void onPlaybackStarted(long session);

/** The MediaPlayer's OnCompletionListener fired: the whole sound has been played. */
void onPlaybackFinished(long session);

/** The sound could not be played or the MediaPlayer reported an error. */
void onPlaybackFailed(long session);

/** The sound was stopped or replaced by something else before it finished. */
void onPlaybackInterrupted(long session);
}

private static final int NOTIFY_STARTED=0;
private static final int NOTIFY_FINISHED=1;
private static final int NOTIFY_FAILED=2;
private static final int NOTIFY_INTERRUPTED=3;

// The playback request that is waiting for its delay or playing right now (null = nobody listens)
private static long trackedSession=0L;
private static PlaybackListener trackedListener=null;

private static MediaPlayer player=null;
private static Runnable pendingSound=null;
private static Runnable pendingLoudStart=null;
private static AudioManager boostedAudioManager=null;
private static int savedNotificationVolume=-1;
private static boolean savedNotificationVolumeValid=false;
// Anti-theft alert (Repeat Unplugged Alert on): it plays on the alarm volume, which is put back like the other one
private static AudioManager alarmAudioManager=null;
private static int savedAlarmVolume=-1;
private static boolean savedAlarmVolumeValid=false;
private static final int ANTI_THEFT_VOLUME_PERCENT=90;
// True while a held (repeat alert) volume was set lower because of the in-use limit
private static boolean heldVolumeLimited=false;

private EventEffects(){}

// ===================== Events =====================

public static void onPluggedIn(Context context){
stopSound();

// While the repeat unplugged alarm is enabled, Sound11 plays instead of the plugged-in sound
String replacement=null;

try{
ExtraSettings.init(context);

if(ExtraSettings.getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT)){
replacement=findSound(context,"Sound11");
}
}catch(Exception ignored){
}

runEvent(
context,
ExtraSettings.PLUGGED_VIB_ENABLED,
ExtraSettings.PLUGGED_VIB_COUNT,
ExtraSettings.PLUGGED_VIB_INTENSITY,
ExtraSettings.PLUGGED_VIB_DURATION_MS,
ExtraSettings.PLUGGED_VIB_GAP_MS,
ExtraSettings.PLUGGED_SOUND_ENABLED,
ExtraSettings.PLUGGED_SOUND,
ExtraSettings.PLUGGED_SOUND_DELAY_MS,
ExtraSettings.PLUGGED_SOUND_LOUDER,
ExtraSettings.PLUGGED_SOUND_VOLUME,
ExtraSettings.PHONE_USE_PLUGGED_PCT,
false,
false,
0L,
null,
replacement
);
}

/** Alarm armed (Enable Unplug Alarm): the plugged-in vibration and Sound11 at 80% volume. */
public static void onAlarmArmed(Context context){
try{
ExtraSettings.init(context);
stopSound();

if(ExtraSettings.getBool(ExtraSettings.PLUGGED_VIB_ENABLED)){
vibrate(
context,
ExtraSettings.getInt(ExtraSettings.PLUGGED_VIB_COUNT),
ExtraSettings.getInt(ExtraSettings.PLUGGED_VIB_INTENSITY),
ExtraSettings.getInt(ExtraSettings.PLUGGED_VIB_DURATION_MS),
ExtraSettings.getInt(ExtraSettings.PLUGGED_VIB_GAP_MS)
);
}

String file=findSound(context,"Sound11");

if(file!=null){
playSound(context,file,true,80);
}else{
AppLog.w("[WARN] [EventEffects] Sound11 was not found in assets/sounds...");
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Alarm armed effect failed: "+e+"...");
}
}

/** Alarm disarmed (Disable Unplug Alarm): only the unplugged vibration, no sound. */
public static void onAlarmDisarmed(Context context){
try{
ExtraSettings.init(context);
stopSound();

if(ExtraSettings.getBool(ExtraSettings.UNPLUGGED_VIB_ENABLED)){
vibrate(
context,
ExtraSettings.getInt(ExtraSettings.UNPLUGGED_VIB_COUNT),
ExtraSettings.getInt(ExtraSettings.UNPLUGGED_VIB_INTENSITY),
ExtraSettings.getInt(ExtraSettings.UNPLUGGED_VIB_DURATION_MS),
ExtraSettings.getInt(ExtraSettings.UNPLUGGED_VIB_GAP_MS)
);
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Alarm disarmed effect failed: "+e+"...");
}
}

/** The file name (with extension) of a sound in assets/sounds, e.g. "Sound11" gives "Sound11.ogg", or null. */
private static String findSound(Context context,String baseName){
for(String name:listSounds(context)){
String lower=name.toLowerCase(Locale.US);
String base=baseName.toLowerCase(Locale.US);

if(lower.equals(base+".ogg")||lower.startsWith(base+".")){
return name;
}
}

return null;
}

public static void onUnplugged(Context context){
onUnplugged(context,0L,null,false);
}

/**
 * Same as onUnplugged(Context), but the sound is reported to the listener under the given
 * session. skipVibration leaves the normal unplugged vibration out (the caller vibrates with
 * the sound instead).
 */
public static void onUnplugged(Context context,long session,PlaybackListener listener,boolean skipVibration){
runEvent(
context,
ExtraSettings.UNPLUGGED_VIB_ENABLED,
ExtraSettings.UNPLUGGED_VIB_COUNT,
ExtraSettings.UNPLUGGED_VIB_INTENSITY,
ExtraSettings.UNPLUGGED_VIB_DURATION_MS,
ExtraSettings.UNPLUGGED_VIB_GAP_MS,
ExtraSettings.UNPLUGGED_SOUND_ENABLED,
ExtraSettings.UNPLUGGED_SOUND,
ExtraSettings.UNPLUGGED_SOUND_DELAY_MS,
ExtraSettings.UNPLUGGED_SOUND_LOUDER,
ExtraSettings.UNPLUGGED_SOUND_VOLUME,
// Limits the (first) unplugged sound; the repeats of the repeating alert are not limited
ExtraSettings.PHONE_USE_UNPLUGGED_PCT,
true,
skipVibration,
session,
listener
);
}

private static void runEvent(
Context context,
int vibEnabled,
int vibCount,
int vibIntensity,
int vibDuration,
int vibGap,
int soundEnabled,
int sound,
int soundDelay,
int soundLouder,
int soundVolume,
int limitSettingId,
boolean antiTheftIfRepeat,
boolean skipVibration,
long session,
PlaybackListener listener
){
runEvent(context,vibEnabled,vibCount,vibIntensity,vibDuration,vibGap,soundEnabled,sound,soundDelay,soundLouder,soundVolume,limitSettingId,antiTheftIfRepeat,skipVibration,session,listener,null);
}

private static void runEvent(
Context context,
int vibEnabled,
int vibCount,
int vibIntensity,
int vibDuration,
int vibGap,
int soundEnabled,
int sound,
int soundDelay,
int soundLouder,
int soundVolume,
int limitSettingId,
boolean antiTheftIfRepeat,
boolean skipVibration,
long session,
PlaybackListener listener,
String soundOverride
){
try{
ExtraSettings.init(context);

// Checked first, before any volume or output is touched: with "Repeat Unplugged Alert indefinitely"
// on, the unplugged sound is an anti-theft alert and nothing below (different volume, in-use volume) applies
boolean antiTheft=antiTheftIfRepeat&&ExtraSettings.getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT);

if(!skipVibration&&ExtraSettings.getBool(vibEnabled)){
vibrate(
context,
ExtraSettings.getInt(vibCount),
ExtraSettings.getInt(vibIntensity),
ExtraSettings.getInt(vibDuration),
ExtraSettings.getInt(vibGap)
);
}

if(ExtraSettings.getBool(soundEnabled)){
scheduleSound(
context,
soundOverride!=null?soundOverride:ExtraSettings.getString(sound),
ExtraSettings.getInt(soundDelay),
ExtraSettings.getBool(soundLouder),
ExtraSettings.getInt(soundVolume),
limitSettingId,
antiTheft,
session,
listener
);
}else if(listener!=null){
post(listener,session,NOTIFY_FAILED);
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Effect failed: "+e+"...");

if(listener!=null){
post(listener,session,NOTIFY_FAILED);
}
}
}

// ===================== Vibration =====================

/** Vibrates count times. intensity is 1-255, 0 = the device default. */
public static void vibrate(Context context,int count,int intensity,int durationMs,int gapMs){
try{
Vibrator vibrator=(Vibrator)context.getSystemService(Context.VIBRATOR_SERVICE);

if(vibrator==null||!vibrator.hasVibrator()){
return;
}

count=Math.max(1,count);
durationMs=Math.max(1,durationMs);
gapMs=Math.max(0,gapMs);

// {wait, vibrate, pause, vibrate, ...}
long[] timings=new long[count*2];
int[] amplitudes=new int[count*2];

for(int i=0;i<count;i++){
timings[i*2]=i==0?0L:gapMs;
timings[i*2+1]=durationMs;

amplitudes[i*2]=0;
amplitudes[i*2+1]=intensity>0?Math.min(255,intensity):-1;// -1 = default amplitude
}

if(Build.VERSION.SDK_INT>=26){
vibrator.vibrate(VibrationEffect.createWaveform(timings,amplitudes,-1));
}else{
vibrator.vibrate(timings,-1);
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Vibration failed: "+e+"...");
}
}

// ===================== Sounds =====================

/** File names (with extension) of the sounds in assets/sounds, sorted. */
public static List<String> listSounds(Context context){
List<String> names=new ArrayList<String>();

try{
String[] files=context.getAssets().list(SOUND_DIR);

if(files!=null){
for(String f:files){
String n=f.toLowerCase(Locale.US);

if(n.endsWith(".ogg")||n.endsWith(".oga")||n.endsWith(".mp3")||n.endsWith(".wav")||n.endsWith(".m4a")||n.endsWith(".aac")||n.endsWith(".flac")){
names.add(f);
}
}
}
}catch(Exception ignored){}

Collections.sort(names,new Comparator<String>(){
@Override
public int compare(String a,String b){
return a.compareToIgnoreCase(b);
}
});

return names;
}

/** Name to show for a sound file (no extension). */
public static String displayName(String fileName){
if(fileName==null){
return "";
}

int dot=fileName.lastIndexOf('.');

return dot>0?fileName.substring(0,dot):fileName;
}

private static void scheduleSound(Context context,final String fileName,int delayMs,final boolean louder,final int volumePercent,final int limitSettingId,final boolean antiTheft,final long session,final PlaybackListener listener){
final Context app=context.getApplicationContext()!=null?context.getApplicationContext():context;

if(fileName==null||fileName.length()==0){
if(listener!=null){
post(listener,session,NOTIFY_FAILED);
}

return;
}

synchronized(EventEffects.class){
if(pendingSound!=null){
HANDLER.removeCallbacks(pendingSound);
pendingSound=null;
}

// Whatever was waiting or playing under another session is replaced by this one
interruptTracked();

trackedSession=session;
trackedListener=listener;

final Runnable run=new Runnable(){
@Override
public void run(){
synchronized(EventEffects.class){
pendingSound=null;

// Replaced or stopped while waiting for the delay: do nothing
if(listener!=null&&(trackedListener!=listener||trackedSession!=session)){
return;
}
}

// Anti-theft alert: speaker only, alarm volume at 90%; the in-use volume never applies to it
if(antiTheft){
playAntiTheft(app,fileName,session,listener);
return;
}

// After the Sound Delay: while the phone is in use the sound plays at the in-use volume
int limit=limitSettingId>=0?PhoneUseMonitor.limitPercent(app,limitSettingId):-1;

playSound(app,fileName,louder,volumePercent,limit,session,listener);
}
};

if(delayMs<=0){
pendingSound=run;
HANDLER.post(run);
}else{
pendingSound=run;
HANDLER.postDelayed(run,delayMs);
}
}
}

/** Plays a selected sound. The optional boost is shared by event playback and page previews. */
public static synchronized void playSound(Context context,String fileName){
playSound(context,fileName,false);
}

/** Stops previous playback, optionally raises notification volume to 90% for the sound. */
public static synchronized void playSound(Context context,String fileName,boolean louder){
playSound(context,fileName,louder,90);
}

/** Plays a selected sound, optionally using the selected notification-volume percentage. */
public static synchronized void playSound(Context context,String fileName,boolean louder,int volumePercent){
playSound(context,fileName,louder,volumePercent,0L,null);
}

/**
 * Plays a selected sound and reports it to the listener under the given session
 * (listener null = nobody is told, like the page previews).
 */
public static synchronized void playSound(Context context,String fileName,boolean louder,int volumePercent,long session,PlaybackListener listener){
playSound(context,fileName,louder,volumePercent,-1,session,listener);
}

/**
 * Same, with a limit: limitPercent is the notification volume (percent) the sound plays at (override,
 * lower or higher), or -1 for no override.
 */
public static synchronized void playSound(Context context,String fileName,boolean louder,int volumePercent,int limitPercent,long session,PlaybackListener listener){
// The request of this very session may still be tracked (it waited for its delay): keep it
boolean sameRequest=listener!=null&&trackedListener==listener&&trackedSession==session;

stopSoundInternal(!sameRequest);

trackedSession=session;
trackedListener=listener;

if(context==null||fileName==null||fileName.length()==0){
finishTracked(session,listener,NOTIFY_FAILED);
return;
}

final Context app=context.getApplicationContext()!=null?context.getApplicationContext():context;
final String selectedFileName=fileName;
final long startSession=session;
final PlaybackListener startListener=listener;

boolean raise=louder;
int percent=volumePercent;
boolean lowered=false;

if(limitPercent>=0){
try{
AudioManager limitManager=(AudioManager)app.getSystemService(Context.AUDIO_SERVICE);

if(limitManager!=null){
int now=limitManager.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
int top=limitManager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION);
int nowPercent=top>0?Math.round(now*100f/top):0;

// Override, not cap: while the phone is in use the sound plays at exactly the in-use
// percent, whether that is lower or higher than the normal volume would have been
int normalPercent=louder?Math.max(10,Math.min(90,volumePercent)):nowPercent;

percent=limitPercent;
lowered=percent!=normalPercent;
raise=louder||nowPercent!=limitPercent;
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Could not apply the in-use volume limit: "+e+"...");
}
}

if(!raise){
playSoundNow(app,fileName,session,listener);
return;
}

final int boostPercent=percent;

try{
AudioManager manager=(AudioManager)app.getSystemService(Context.AUDIO_SERVICE);
if(manager==null){
playSoundNow(app,fileName,session,listener);
return;
}

if(holdVolume&&savedNotificationVolumeValid&&boostedAudioManager!=null){
if(heldVolumeLimited&&limitPercent<0){
// The first sound was played at the in-use limit: the repeats use the normal volume,
// the "different volume" when it is checked, otherwise the volume the device had
heldVolumeLimited=false;

int top=manager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION);
int normalVolume=louder
?Math.round(top*(Math.max(10,Math.min(90,volumePercent))/100.0f))
:savedNotificationVolume;

normalVolume=Math.max(0,Math.min(top,normalVolume));

manager.setStreamVolume(AudioManager.STREAM_NOTIFICATION,normalVolume,0);

pendingLoudStart=new Runnable(){
@Override
public void run(){
synchronized(EventEffects.class){
pendingLoudStart=null;
playSoundNow(app,selectedFileName,startSession,startListener);
}
}
};

HANDLER.postDelayed(pendingLoudStart,500L);
return;
}

// A repeat of the alert: the volume is already raised, no change and no 500 ms wait
playSoundNow(app,fileName,session,listener);
return;
}

int original=manager.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
int maximum=manager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION);
int target=Math.round(maximum*((limitPercent>=0?Math.max(0,Math.min(100,boostPercent)):Math.max(10,Math.min(90,boostPercent)))/100.0f));
target=Math.max(0,Math.min(maximum,target));

boostedAudioManager=manager;
savedNotificationVolume=original;
savedNotificationVolumeValid=true;
heldVolumeLimited=holdVolume&&lowered;

manager.setStreamVolume(AudioManager.STREAM_NOTIFICATION,target,0);

pendingLoudStart=new Runnable(){
@Override
public void run(){
synchronized(EventEffects.class){
pendingLoudStart=null;
playSoundNow(app,selectedFileName,startSession,startListener);
}
}
};

HANDLER.postDelayed(pendingLoudStart,500L);
}catch(Exception e){
restoreSavedVolume();
AppLog.w("[ERROR] [EventEffects] Could not raise notification volume: "+e+"...");
playSoundNow(app,fileName,session,listener);
}
}

/**
 * The anti-theft alert (Repeat Unplugged Alert indefinitely is on): plays on the phone speaker only,
 * as an alarm, at 90% of the alarm volume. The "different volume" setting and the in-use volume
 * do not apply. The first sound and every repeat come through here; the old alarm volume is put
 * back when the volume hold ends.
 */
public static synchronized void playAntiTheft(Context context,String fileName,long session,PlaybackListener listener){
boolean sameRequest=listener!=null&&trackedListener==listener&&trackedSession==session;

stopSoundInternal(!sameRequest);

trackedSession=session;
trackedListener=listener;

if(context==null||fileName==null||fileName.length()==0){
finishTracked(session,listener,NOTIFY_FAILED);
return;
}

final Context app=context.getApplicationContext()!=null?context.getApplicationContext():context;
final String selectedFileName=fileName;
final long startSession=session;
final PlaybackListener startListener=listener;
boolean waitForVolume=false;

try{
AudioManager manager=(AudioManager)app.getSystemService(Context.AUDIO_SERVICE);

if(manager!=null){
int maximum=manager.getStreamMaxVolume(AudioManager.STREAM_ALARM);
int target=Math.max(0,Math.min(maximum,Math.round(maximum*(ANTI_THEFT_VOLUME_PERCENT/100.0f))));
int now=manager.getStreamVolume(AudioManager.STREAM_ALARM);

if(!savedAlarmVolumeValid){
// The first sound: remember the volume the device had
alarmAudioManager=manager;
savedAlarmVolume=now;
savedAlarmVolumeValid=true;
}

if(now!=target){
manager.setStreamVolume(AudioManager.STREAM_ALARM,target,0);
waitForVolume=true;
}
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Could not set the alarm volume: "+e+"...");
}

if(!waitForVolume){
playSoundNow(app,fileName,session,listener,true);
return;
}

pendingLoudStart=new Runnable(){
@Override
public void run(){
synchronized(EventEffects.class){
pendingLoudStart=null;
playSoundNow(app,selectedFileName,startSession,startListener,true);
}
}
};

HANDLER.postDelayed(pendingLoudStart,250L);
}

/** Asks Android to play this player on the built-in speaker, whatever headset is connected (Android 9+). */
private static void routeToSpeaker(Context context,MediaPlayer mp){
if(Build.VERSION.SDK_INT<28){
AppLog.w("[INFO] [EventEffects] Anti-theft alert: speaker routing needs Android 9; the alarm sound type is used");
return;
}

try{
AudioManager manager=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);

if(manager==null){
return;
}

AudioDeviceInfo[] outputs=manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);

for(int i=0;i<outputs.length;i++){
if(outputs[i].getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER){
boolean accepted=mp.setPreferredDevice(outputs[i]);
AppLog.w("[INFO] [EventEffects] Anti-theft alert: speaker route "+(accepted?"accepted":"refused"));
return;
}
}

AppLog.w("[WARN] [EventEffects] Anti-theft alert: no built-in speaker found");
}catch(Throwable t){
AppLog.w("[WARN] [EventEffects] Anti-theft alert: speaker routing failed: "+t.getClass().getSimpleName());
}
}

/** Starts the MediaPlayer without changing the volume or stopping another sequence. */
private static synchronized void playSoundNow(Context context,String fileName,final long session,final PlaybackListener listener){
playSoundNow(context,fileName,session,listener,false);
}

private static synchronized void playSoundNow(Context context,String fileName,final long session,final PlaybackListener listener,boolean antiTheft){
MediaPlayer mp=null;

try{
mp=new MediaPlayer();
mp.setAudioStreamType(antiTheft?AudioManager.STREAM_ALARM:AudioManager.STREAM_NOTIFICATION);

if(Build.VERSION.SDK_INT>=21){
mp.setAudioAttributes(
new AudioAttributes.Builder()
// An alarm is played on the speaker (a notification follows the headset) and ignores silent mode
.setUsage(antiTheft?AudioAttributes.USAGE_ALARM:AudioAttributes.USAGE_NOTIFICATION)
.setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
.build()
);
}

if(antiTheft){
routeToSpeaker(context,mp);
}

boolean set=false;

try{
AssetFileDescriptor afd=context.getAssets().openFd(SOUND_DIR+"/"+fileName);

try{
mp.setDataSource(afd.getFileDescriptor(),afd.getStartOffset(),afd.getLength());
set=true;
}finally{
afd.close();
}
}catch(Exception e){
// Compressed asset: play a copy of it instead
set=false;
}

if(!set){
File copy=copyToCache(context,fileName);

if(copy==null){
mp.release();
restoreSavedVolumeUnlessHeld();
finishTracked(session,listener,NOTIFY_FAILED);
return;
}

mp.setDataSource(copy.getAbsolutePath());
}

// The existing completion listener: the sound has been played completely
mp.setOnCompletionListener(new MediaPlayer.OnCompletionListener(){
@Override
public void onCompletion(MediaPlayer finished){
// Release and restore the volume first, then tell the listener
releasePlayer(finished);
finishTracked(session,listener,NOTIFY_FINISHED);
}
});

mp.setOnErrorListener(new MediaPlayer.OnErrorListener(){
@Override
public boolean onError(MediaPlayer failed,int what,int extra){
releasePlayer(failed);
finishTracked(session,listener,NOTIFY_FAILED);
return true;
}
});

mp.prepare();
player=mp;
mp.start();

if(listener!=null&&trackedListener==listener&&trackedSession==session){
post(listener,session,NOTIFY_STARTED);
}
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Could not play \""+fileName+"\": "+e+"...");

try{
if(mp!=null){
mp.release();
}
}catch(Exception ignored){}

if(player==mp){
player=null;
}
restoreSavedVolumeUnlessHeld();
finishTracked(session,listener,NOTIFY_FAILED);
}
}

// ----- Reporting to the listener -----

/** Reports the end of a session once (finished or failed), unless it was replaced meanwhile. */
private static synchronized void finishTracked(long session,PlaybackListener listener,int kind){
if(listener==null){
return;
}

if(trackedListener!=listener||trackedSession!=session){
return;// stale: a newer sound or a stop already took over
}

trackedListener=null;
trackedSession=0L;

post(listener,session,kind);
}

/** Tells the tracked listener (if any) that its sound was stopped or replaced. */
private static void interruptTracked(){
PlaybackListener listener=trackedListener;
long session=trackedSession;

trackedListener=null;
trackedSession=0L;

if(listener!=null){
post(listener,session,NOTIFY_INTERRUPTED);
}
}

private static void post(final PlaybackListener listener,final long session,final int kind){
HANDLER.post(new Runnable(){
@Override
public void run(){
try{
switch(kind){
case NOTIFY_STARTED:
listener.onPlaybackStarted(session);
break;
case NOTIFY_FINISHED:
listener.onPlaybackFinished(session);
break;
case NOTIFY_FAILED:
listener.onPlaybackFailed(session);
break;
default:
listener.onPlaybackInterrupted(session);
break;
}
}catch(Throwable t){
AppLog.w("[ERROR] [EventEffects] Playback listener failed: "+t+"...");
}
}
});
}

// Repeat Unplugged Alert: the boosted notification volume stays in place between the repeats,
// so the volume is changed (and waited for) once, not before every repeat.
private static boolean holdVolume=false;

/** Keeps the boosted volume between sounds until releaseVolumeHold() is called. */
public static synchronized void startVolumeHold(){
holdVolume=true;
}

/** Ends the hold and puts the original notification volume back (no waiting needed). */
public static synchronized void releaseVolumeHold(){
holdVolume=false;
restoreSavedVolume();
}

private static void restoreSavedVolumeUnlessHeld(){
if(!holdVolume){
restoreSavedVolume();
}
}

private static void restoreSavedVolume(){
heldVolumeLimited=false;

if(savedAlarmVolumeValid&&alarmAudioManager!=null){
try{
int alarmMaximum=alarmAudioManager.getStreamMaxVolume(AudioManager.STREAM_ALARM);
int alarmRestore=Math.max(0,Math.min(alarmMaximum,savedAlarmVolume));
alarmAudioManager.setStreamVolume(AudioManager.STREAM_ALARM,alarmRestore,0);
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Could not restore alarm volume: "+e+"...");
}
}

savedAlarmVolumeValid=false;
savedAlarmVolume=-1;
alarmAudioManager=null;

if(savedNotificationVolumeValid&&boostedAudioManager!=null){
try{
int maximum=boostedAudioManager.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION);
int restore=Math.max(0,Math.min(maximum,savedNotificationVolume));
boostedAudioManager.setStreamVolume(AudioManager.STREAM_NOTIFICATION,restore,0);
}catch(Exception e){
AppLog.w("[ERROR] [EventEffects] Could not restore notification volume: "+e+"...");
}
}

savedNotificationVolumeValid=false;
savedNotificationVolume=-1;
boostedAudioManager=null;
}

private static File copyToCache(Context context,String fileName){
InputStream in=null;
FileOutputStream out=null;

try{
File target=new File(context.getCacheDir(),"sound_"+fileName);

in=context.getAssets().open(SOUND_DIR+"/"+fileName);
out=new FileOutputStream(target);

byte[] buffer=new byte[16384];
int read;

while((read=in.read(buffer))>0){
out.write(buffer,0,read);
}

out.flush();
return target;
}catch(Exception e){
return null;
}finally{
try{
if(in!=null){
in.close();
}
}catch(Exception ignored){}

try{
if(out!=null){
out.close();
}
}catch(Exception ignored){}
}
}

private static synchronized void releasePlayer(MediaPlayer mp){
try{
mp.release();
}catch(Exception ignored){}

if(player==mp){
player=null;
restoreSavedVolumeUnlessHeld();
}
}

/** Stops the sound that is playing (and a sound that is waiting for its delay). */
public static synchronized void stopSound(){
stopSoundInternal(true);
}

/**
 * Stops a page preview: a sound nobody listens to, or one reported to the given listener (the
 * page's own preview listener, which then gets onPlaybackInterrupted). A sound reported to
 * someone else, such as the Repeat Unplugged Alert, is left alone.
 */
public static synchronized void stopPreviewSound(PlaybackListener previewListener){
if(trackedListener==null||trackedListener==previewListener){
stopSoundInternal(true);
}
}

private static void stopSoundInternal(boolean notifyListener){
if(pendingSound!=null){
HANDLER.removeCallbacks(pendingSound);
pendingSound=null;
}

if(pendingLoudStart!=null){
HANDLER.removeCallbacks(pendingLoudStart);
pendingLoudStart=null;
}

if(player!=null){
MediaPlayer old=player;
player=null;

// The completion and error listeners must not report a sound that is stopped on purpose
try{
old.setOnCompletionListener(null);
old.setOnErrorListener(null);
}catch(Exception ignored){}

try{
old.stop();
}catch(Exception ignored){}

try{
old.release();
}catch(Exception ignored){}
}

restoreSavedVolumeUnlessHeld();

if(notifyListener){
interruptTracked();
}else{
trackedListener=null;
trackedSession=0L;
}
}

}
