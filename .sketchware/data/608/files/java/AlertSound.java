package com.mifamiliaz.nbw3;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Vibrator;

/**
 * The sound event of a notification alert (vibration, sound, repeats), also used by the play button of the
 * settings. With the screen off or the phone locked the notification volume is at least 85 % while it plays.
 * Main thread only.
 */
final class AlertSound{

private static final long LOCKED_DELAY_MS=500L;
private static final Handler main=new Handler(Looper.getMainLooper());
private static MediaPlayer player;
private static Context app;
private static int left; // repeats still to play, -1 for ever
private static long gap;
private static boolean sample; // started by the settings' play button
private static Runnable sampleEnded;
private static int savedVolume=-1,raisedVolume;

private static final Runnable again=new Runnable(){public void run(){
if(!sample&&idle()){stop();return;}
try{
player.seekTo(0);
player.start();
}catch(Exception error){
stop();
}
}};

private static final Runnable stopWhenIdle=new Runnable(){public void run(){
if(!sample&&idle())stop();
}};

/** A new alert, with the saved settings. */
static void start(Context context){
boolean sound=AlertPrefs.flag(context,"sound",false);
int repeats=AlertPrefs.flag(context,"sound_repeat",false)?AlertPrefs.num(context,"sound_times",-1):0;
event(context,sound,AlertPrefs.flag(context,"vibrate",false),
AlertPrefs.get(context).getString("alert_sound_file",""),repeats,AlertPrefs.num(context,"sound_gap",1250),false,null);
}

/** The play button: the same event with the values shown in the settings. */
static void preview(Context context,boolean sound,boolean vibrate,String file,int repeats,int gapMs,Runnable ended){
event(context,sound,vibrate,file,repeats,gapMs,true,ended);
}

private static void event(Context context,boolean sound,boolean vibrate,String file,int repeats,int gapMs,boolean isSample,Runnable ended){
stop();
app=context.getApplicationContext();
if(!sound){
if(vibrate)vibrate();
return;
}
sample=isSample;
sampleEnded=ended;
left=repeats;
gap=Math.max(50,Math.min(3000,gapMs));
boolean locked=screenOffOrLocked();
if(locked)raiseVolume();
try{
player=new MediaPlayer();
player.setAudioStreamType(AudioManager.STREAM_NOTIFICATION);
player.setWakeMode(app,PowerManager.PARTIAL_WAKE_LOCK);
load(player,file);
player.setOnCompletionListener(new MediaPlayer.OnCompletionListener(){public void onCompletion(MediaPlayer done){
if(left==0||(!sample&&idle())){stop();return;}
if(left>0)left--;
stayAwake(gap+500L);
main.postDelayed(again,gap);
}});
player.prepare();
if(vibrate)vibrate();
if(locked){
stayAwake(LOCKED_DELAY_MS+500L);
main.postDelayed(again,LOCKED_DELAY_MS);
}else{
player.start();
}
}catch(Exception error){
AppLog.w("[WARN] [AlertSound] "+error.getClass().getSimpleName());
stop();
}
}

/** Called when an alert window closes; checked a moment later, as a refreshed window is closed and reopened. */
static void closed(){
main.post(stopWhenIdle);
}

static void stop(){
main.removeCallbacks(again);
if(player!=null){
try{player.release();}catch(Exception ignored){}
player=null;
}
restoreVolume();
sample=false;
Runnable ended=sampleEnded;
sampleEnded=null;
if(ended!=null)ended.run();
}

static void stopPreview(){
if(sample)stop();
}

static boolean previewing(){
return sample&&player!=null;
}

private static boolean idle(){
return !AlertWindow.open()&&!SystemAlertWindow.open();
}

private static boolean screenOffOrLocked(){
PowerManager power=(PowerManager)app.getSystemService(Context.POWER_SERVICE);
KeyguardManager keyguard=(KeyguardManager)app.getSystemService(Context.KEYGUARD_SERVICE);
return (power!=null&&!power.isInteractive())||(keyguard!=null&&keyguard.isKeyguardLocked());
}

private static void raiseVolume(){
try{
AudioManager audio=(AudioManager)app.getSystemService(Context.AUDIO_SERVICE);
int now=audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION);
int wanted=Math.round(audio.getStreamMaxVolume(AudioManager.STREAM_NOTIFICATION)*0.85f);
if(now<wanted){
audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION,wanted,0);
savedVolume=now;
raisedVolume=wanted;
}
}catch(Exception error){ // Do Not Disturb can refuse
AppLog.w("[WARN] [AlertSound] Volume: "+error.getClass().getSimpleName());
}
}

/** Only when the volume is still the one set here; otherwise the user has changed it. */
private static void restoreVolume(){
if(savedVolume<0)return;
try{
AudioManager audio=(AudioManager)app.getSystemService(Context.AUDIO_SERVICE);
if(audio.getStreamVolume(AudioManager.STREAM_NOTIFICATION)==raisedVolume){
audio.setStreamVolume(AudioManager.STREAM_NOTIFICATION,savedVolume,0);
}
}catch(Exception ignored){}
savedVolume=-1;
}

private static void vibrate(){
try{((Vibrator)app.getSystemService(Context.VIBRATOR_SERVICE)).vibrate(400);}catch(Exception ignored){}
}

private static void stayAwake(long ms){
try{
((PowerManager)app.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"nbw3:alertsound").acquire(ms);
}catch(Exception ignored){}
}

private static void load(MediaPlayer p,String file)throws Exception{
java.util.List<String> files=EventEffects.listSounds(app);
if(files.isEmpty()){
p.setDataSource(app,RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION));
return;
}
if(!files.contains(file))file=files.get(0);
AssetFileDescriptor f=app.getAssets().openFd("sounds/"+file);
try{p.setDataSource(f.getFileDescriptor(),f.getStartOffset(),f.getLength());}finally{f.close();}
}
}
