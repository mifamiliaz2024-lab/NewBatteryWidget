package com.mifamiliaz.nbw3;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import java.text.DateFormat;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

public class TimeAnnouncerService extends Service{

private static final long CHECK_INTERVAL_MS=1000L;

// Announcements off: look again for a change every 5 seconds
private static final long DISABLED_CHECK_INTERVAL_MS=5000L;

// Longest sleep between two checks, so a changed interval or setting is noticed within 15 seconds
private static final long MAX_IDLE_CHECK_MS=15000L;
// Delay before speaking, delay before restoring the volume, speech rate, pitch and the audio
// focus / volume options are set in Extra App Settings (ExtraSettings)

private static final long MIN_INTERVAL_SECONDS=10L;
private static final long MAX_INTERVAL_SECONDS=86400L;
private static final long SLOT_WINDOW_SECONDS=60L;

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_LAST_ANNOUNCED_SLOT="last_announced_slot";
private static final String KEY_ANNOUNCE_TIME_ENABLED="announce_time_enabled";
private static final String KEY_ANNOUNCE_TIME_VOLUME="announce_time_volume";
private static final String KEY_INTERVAL_VALUE="announce_interval_value";
private static final String KEY_INTERVAL_UNIT="announce_interval_unit";
private static final String KEY_TTS_LANGUAGE="tts_language";
private static final String KEY_ENABLE_RANDOM_VOICES="enable_random_voices";
private static final String KEY_COMPLETE_RANDOMIZATION="complete_randomization";

// While an announcement has changed the media volume, the volume to put back is also kept here, so it is not lost when the
// process is killed in the middle of the speech (the next start puts it back if that was less than 2 minutes ago)
private static final String KEY_RESTORE_VOLUME="announce_restore_volume";
private static final String KEY_RESTORE_VOLUME_AT="announce_restore_volume_at";
private static final long RESTORE_VOLUME_MAX_AGE_MS=120000L;

private static final int DEFAULT_VOLUME=80;
private static final int MIN_VOLUME=20;
private static final int MAX_VOLUME=100;
private static final int DEFAULT_INTERVAL=30;

private static final String[][] LANGUAGE_TAGS={
{"english uk","en-GB"},
{"english us","en-US"},
{"british","en-GB"},
{"(uk)","en-GB"},
{"australia","en-AU"},
{"canad","en-CA"},
{"indian english","en-IN"},
{"english (india","en-IN"},
{"english","en-US"},
{"spanish","es"},
{"español","es"},
{"espanol","es"},
{"french","fr"},
{"français","fr"},
{"francais","fr"},
{"german","de"},
{"deutsch","de"},
{"italian","it"},
{"italiano","it"},
{"brazil","pt-BR"},
{"portuguese","pt"},
{"português","pt"},
{"japanese","ja"},
{"korean","ko"},
{"chinese","zh"},
{"mandarin","zh"},
{"hindi","hi"},
{"arabic","ar"},
{"russian","ru"},
{"dutch","nl"},
{"turkish","tr"},
{"polish","pl"},
{"swedish","sv"},
{"indonesian","id"},
{"tagalog","tl"},
{"filipino","fil"},
{"vietnamese","vi"},
{"thai","th"}
};

public static final String ACTION_TEST_ANNOUNCEMENT="com.mifamiliaz.nbw3.TEST_TIME_ANNOUNCEMENT";

// Lets the TEST button show a busy state while a test announcement is running
public interface TestStateListener{
void onTestBusyChanged(boolean busy);
}

public static volatile TestStateListener testStateListener=null;
public static volatile boolean testBusy=false;

private static void setTestBusy(final boolean busy){

testBusy=busy;

final TestStateListener listener=testStateListener;

if(listener!=null){
new Handler(Looper.getMainLooper()).post(
new Runnable(){
@Override
public void run(){
listener.onTestBusyChanged(busy);
}
}
);
}
}
public static final String ACTION_SLOT_ALARM="com.mifamiliaz.nbw3.TIME_SLOT_ALARM";

private static final int ALARM_REQUEST_CODE=2001;
private static final long MIN_ALARM_INTERVAL_SECONDS=60L;
private static final long ALARM_TRIGGER_PADDING_MS=250L;
private static final long WAKE_LOCK_TIMEOUT_MS=60000L;

private Handler handler;
private PowerManager.WakeLock wakeLock;
private Runnable checkRunnable;
private Runnable delayedSpeechRunnable;
private Runnable delayedRestoreRunnable;
private Runnable watchdogRunnable;

private AudioManager audioManager;
private TextToSpeech textToSpeech;
private AudioFocusRequest audioFocusRequest;

private boolean ttsReady=false;
private boolean announcementInProgress=false;
private boolean originalVolumeSaved=false;
private boolean testRequested=false;
private boolean currentIsTest=false;
private boolean audioFocusRequested=false;
private boolean useWordTime=true;
private volatile boolean destroyed=false;

private int originalMediaVolume=-1;
private int targetVolumePercent=DEFAULT_VOLUME;

private String pendingUtteranceId=null;
private String pendingSpokenTime=null;

private Locale ttsLocale=Locale.US;
private Voice defaultVoice=null;

private final Object announcementLock=new Object();
private final Random random=new Random();
private final List<Voice> matchingVoices=new ArrayList<Voice>();
private final List<Voice> alternativeVoices=new ArrayList<Voice>();

private final AudioManager.OnAudioFocusChangeListener audioFocusChangeListener=
new AudioManager.OnAudioFocusChangeListener(){
@Override
public void onAudioFocusChange(int focusChange){
AppLog.w("Audio focus changed: "+focusChange);
}
};

@Override
public void onCreate(){
super.onCreate();

ExtraSettings.init(this);

AppLog.w("onCreate()");

handler=new Handler(Looper.getMainLooper());

audioManager=(AudioManager)getSystemService(Context.AUDIO_SERVICE);

AppLog.w("AudioManager initialized");

restoreVolumeAfterKilledRun();

textToSpeech=new TextToSpeech(
this,
new TextToSpeech.OnInitListener(){
@Override
public void onInit(int status){
AppLog.w("TextToSpeech initialization callback received");

if(destroyed||textToSpeech==null){
AppLog.w("TextToSpeech initialization ignored because service is destroyed");
return;
}

if(status!=TextToSpeech.SUCCESS){
ttsReady=false;
AppLog.w("TextToSpeech initialization failed");
if(watchdogRunnable!=null){
handler.removeCallbacks(watchdogRunnable);
watchdogRunnable.run();
}

return;
}

AppLog.w("TextToSpeech initialized successfully");

ttsLocale=resolveLocale(getSavedLanguage());

AppLog.w(
"Requested TextToSpeech language: "+
getSavedLanguage()+
" -> "+
ttsLocale.toString()
);

int languageResult=textToSpeech.setLanguage(ttsLocale);

if(languageResult==TextToSpeech.LANG_MISSING_DATA||
languageResult==TextToSpeech.LANG_NOT_SUPPORTED){

AppLog.w(
"TextToSpeech language "+
ttsLocale.toString()+
" is unavailable; falling back to US English"
);

ttsLocale=Locale.US;
languageResult=textToSpeech.setLanguage(ttsLocale);

if(languageResult==TextToSpeech.LANG_MISSING_DATA||
languageResult==TextToSpeech.LANG_NOT_SUPPORTED){
ttsReady=false;
AppLog.w("US English TextToSpeech language is unavailable");
if(watchdogRunnable!=null){
handler.removeCallbacks(watchdogRunnable);
watchdogRunnable.run();
}

return;
}
}

useWordTime="en".equalsIgnoreCase(ttsLocale.getLanguage());

textToSpeech.setSpeechRate(ExtraSettings.getFloat(ExtraSettings.TA_SPEECH_RATE));
textToSpeech.setPitch(ExtraSettings.getFloat(ExtraSettings.TA_PITCH));

AppLog.w("TextToSpeech speech rate and pitch configured");

if(Build.VERSION.SDK_INT>=21){
try{
defaultVoice=textToSpeech.getVoice();

if(defaultVoice!=null){
AppLog.w(
"Default voice: "+
defaultVoice.getName()
);
}

}catch(Exception e){
defaultVoice=null;
AppLog.w(
"Could not determine default voice: "+
getExceptionMessage(e)
);
}
}

loadVoices();

textToSpeech.setOnUtteranceProgressListener(
new UtteranceProgressListener(){

@Override
public void onStart(String utteranceId){
AppLog.w(
"TextToSpeech started utterance: "+
utteranceId
);
}

@Override
public void onDone(String utteranceId){
AppLog.w(
"TextToSpeech completed utterance: "+
utteranceId
);
finishFromTtsCallback(utteranceId);
}

@Override
public void onError(String utteranceId){
AppLog.w(
"TextToSpeech error for utterance: "+
utteranceId
);
finishFromTtsCallback(utteranceId);
}

@Override
public void onError(String utteranceId,int errorCode){
AppLog.w(
"TextToSpeech error for utterance "+
utteranceId+
", error code: "+
errorCode
);
finishFromTtsCallback(utteranceId);
}

@Override
public void onStop(String utteranceId,boolean interrupted){
AppLog.w(
"TextToSpeech stopped utterance: "+
utteranceId+
", interrupted="+
interrupted
);
finishFromTtsCallback(utteranceId);
}
}
);

ttsReady=true;

AppLog.w("Time announcement engine is ready");

if(testRequested){
testRequested=false;

AppLog.w("Pending test announcement detected");

armWatchdog();

startAnnouncement(true);
}
}
}
);

checkRunnable=new Runnable(){
@Override
public void run(){
if(destroyed){
return;
}

checkTime();

handler.postDelayed(this,computeNextCheckDelayMs());
}
};

handler.post(checkRunnable);

AppLog.w("Time announcement scheduler started");
}

@Override
public int onStartCommand(Intent intent,int flags,int startId){

AppLog.w(
"onStartCommand(), startId="+
startId+
", action="+
(intent==null?"null":intent.getAction())
);

if(intent!=null&&ACTION_SLOT_ALARM.equals(intent.getAction())){

AppLog.w("Slot alarm fired");

if(!isAnnouncementEnabled()){

AppLog.w("Slot alarm ignored; time announcer is disabled in settings; stopping service");

stopSelf();

return START_NOT_STICKY;
}

acquireAnnouncementWakeLock();
scheduleNextSlotAlarm();
checkTime();

return START_STICKY;
}

if(intent!=null&&ACTION_TEST_ANNOUNCEMENT.equals(intent.getAction())){

AppLog.w("Test announcement requested");

if(announcementInProgress){
AppLog.w("Test announcement ignored because an announcement is already in progress");
setTestBusy(false);
return START_STICKY;
}

armWatchdog();

testRequested=true;

if(ttsReady){
testRequested=false;

AppLog.w("Starting test announcement immediately");

startAnnouncement(true);
}else{
AppLog.w("Test announcement queued until TextToSpeech is ready");
}

return START_STICKY;
}

if(!isAnnouncementEnabled()){

AppLog.w("Time announcer is disabled in settings; stopping service");

stopSelf();

return START_NOT_STICKY;
}

scheduleNextSlotAlarm();

return START_STICKY;
}

private void armWatchdog(){
disarmWatchdog();

if(handler==null){
return;
}

long limit=ttsReady
?ExtraSettings.getInt(ExtraSettings.TA_SPEECH_DELAY_MS)
+ExtraSettings.getInt(ExtraSettings.TA_RESTORE_DELAY_MS)+10000L
:4000L;

watchdogRunnable=new Runnable(){
@Override
public void run(){
watchdogRunnable=null;

AppLog.w("Announcement watchdog fired");

testRequested=false;

try{
if(textToSpeech!=null){
textToSpeech.stop();
}
}catch(Exception ignored){}

android.widget.Toast.makeText(
getApplicationContext(),
"Announcement cancelled: TTS unavailable or took too long",
android.widget.Toast.LENGTH_LONG
).show();

if(announcementInProgress){
finishAnnouncement();
}else{
setTestBusy(false);
}
}
};

handler.postDelayed(watchdogRunnable,limit);
}

private void disarmWatchdog(){
if(handler!=null&&watchdogRunnable!=null){
handler.removeCallbacks(watchdogRunnable);
}

watchdogRunnable=null;
}

private PendingIntent buildSlotAlarmIntent(){
Intent alarmIntent=new Intent(this,TimeAnnouncerService.class);
alarmIntent.setAction(ACTION_SLOT_ALARM);

int flags=PendingIntent.FLAG_UPDATE_CURRENT;

if(Build.VERSION.SDK_INT>=23){
flags|=PendingIntent.FLAG_IMMUTABLE;
}

return PendingIntent.getService(
this,
ALARM_REQUEST_CODE,
alarmIntent,
flags
);
}

private void cancelSlotAlarm(){
try{
AlarmManager alarmManager=(AlarmManager)getSystemService(Context.ALARM_SERVICE);

if(alarmManager!=null){
alarmManager.cancel(buildSlotAlarmIntent());
}
}catch(Exception ignored){}
}

private void scheduleNextSlotAlarm(){
try{

if(destroyed||!isAnnouncementEnabled()){
return;
}

AlarmManager alarmManager=(AlarmManager)getSystemService(Context.ALARM_SERVICE);

if(alarmManager==null){
return;
}

long intervalSeconds=getIntervalSeconds();

if(intervalSeconds<MIN_ALARM_INTERVAL_SECONDS){
cancelSlotAlarm();

AppLog.w("Slot alarm skipped; interval is below "+MIN_ALARM_INTERVAL_SECONDS+"s, relying on polling only");

return;
}

Calendar now=Calendar.getInstance();

long secondsOfDay=
now.get(Calendar.HOUR_OF_DAY)*3600L+
now.get(Calendar.MINUTE)*60L+
now.get(Calendar.SECOND);

long nextSlotSeconds=((secondsOfDay/intervalSeconds)+1L)*intervalSeconds;

Calendar trigger=(Calendar)now.clone();
trigger.set(Calendar.HOUR_OF_DAY,0);
trigger.set(Calendar.MINUTE,0);
trigger.set(Calendar.SECOND,0);
trigger.set(Calendar.MILLISECOND,0);
trigger.add(Calendar.SECOND,(int)nextSlotSeconds);

long triggerAt=trigger.getTimeInMillis()+ALARM_TRIGGER_PADDING_MS;

if(triggerAt<=System.currentTimeMillis()){
triggerAt=System.currentTimeMillis()+1000L;
}

PendingIntent pendingIntent=buildSlotAlarmIntent();

boolean exact=true;

if(Build.VERSION.SDK_INT>=31){
try{
Object allowed=AlarmManager.class
.getMethod("canScheduleExactAlarms")
.invoke(alarmManager);

exact=!(allowed instanceof Boolean)||
((Boolean)allowed).booleanValue();
}catch(Exception e){
exact=true;
}
}

if(exact){
try{
if(Build.VERSION.SDK_INT>=23){
alarmManager.setExactAndAllowWhileIdle(
AlarmManager.RTC_WAKEUP,
triggerAt,
pendingIntent
);
}else{
alarmManager.setExact(
AlarmManager.RTC_WAKEUP,
triggerAt,
pendingIntent
);
}
}catch(SecurityException e){
exact=false;
}
}

if(!exact){
if(Build.VERSION.SDK_INT>=23){
alarmManager.setAndAllowWhileIdle(
AlarmManager.RTC_WAKEUP,
triggerAt,
pendingIntent
);
}else{
alarmManager.set(
AlarmManager.RTC_WAKEUP,
triggerAt,
pendingIntent
);
}
}

AppLog.w(
"Next slot alarm set for "+
new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).format(trigger.getTime())+
" ("+(exact?"exact":"INEXACT - exact alarm permission missing")+")"
);

}catch(Exception e){
AppLog.w(
"Unable to schedule slot alarm: "+
(e.getMessage()==null?"Unknown error":e.getMessage())
);
}
}

private void acquireAnnouncementWakeLock(){
try{

if(wakeLock==null){
PowerManager powerManager=(PowerManager)getSystemService(Context.POWER_SERVICE);

if(powerManager==null){
return;
}

wakeLock=powerManager.newWakeLock(
PowerManager.PARTIAL_WAKE_LOCK,
"nbw3:announcer"
);

wakeLock.setReferenceCounted(false);
}

wakeLock.acquire(WAKE_LOCK_TIMEOUT_MS);

AppLog.w("Announcement wake lock acquired for "+(WAKE_LOCK_TIMEOUT_MS/1000L)+"s");

}catch(Exception e){
AppLog.w(
"Unable to acquire wake lock: "+
(e.getMessage()==null?"Unknown error":e.getMessage())
);
}
}

private void releaseAnnouncementWakeLock(){
try{
if(wakeLock!=null&&wakeLock.isHeld()){
wakeLock.release();
}
}catch(Exception ignored){}
}

private String getSavedLanguage(){
return getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
).getString(
KEY_TTS_LANGUAGE,
""
);
}

private Locale resolveLocale(String name){

if(name==null||name.trim().length()==0){
return Locale.US;
}

String lower=name.trim().toLowerCase(Locale.US);

if(lower.matches("[a-z]{2,3}([-_][a-z]{2})?")){

Locale locale=Locale.forLanguageTag(
lower.replace('_','-')
);

if(locale.getLanguage().length()>0){
return locale;
}
}

for(String[] entry:LANGUAGE_TAGS){

if(lower.contains(entry[0])){
return Locale.forLanguageTag(entry[1]);
}
}

return Locale.US;
}

private boolean isVoiceForLocale(Voice voice){
if(voice==null||voice.getLocale()==null){
return false;
}

Locale voiceLocale=voice.getLocale();

if(!ttsLocale.getLanguage().equalsIgnoreCase(
voiceLocale.getLanguage()
)){
return false;
}

if(ttsLocale.getCountry().length()>0){
return ttsLocale.getCountry().equalsIgnoreCase(
voiceLocale.getCountry()
);
}

return true;
}

private void loadVoices(){
matchingVoices.clear();
alternativeVoices.clear();

if(Build.VERSION.SDK_INT<21||textToSpeech==null){
AppLog.w("Cannot load voices on this Android version");
return;
}

try{
Set<Voice> availableVoices=textToSpeech.getVoices();

if(availableVoices==null){
AppLog.w("TextToSpeech returned no voices");
return;
}

for(Voice voice:availableVoices){

if(!isVoiceForLocale(voice)){
continue;
}

matchingVoices.add(voice);

if(defaultVoice==null||
!voice.getName().equals(defaultVoice.getName())){
alternativeVoices.add(voice);
}
}

if(defaultVoice!=null&&
isVoiceForLocale(defaultVoice)&&
alternativeVoices.isEmpty()&&
matchingVoices.size()>1){

for(Voice voice:matchingVoices){
if(!voice.getName().equals(defaultVoice.getName())){
alternativeVoices.add(voice);
}
}
}

AppLog.w(
"Loaded "+matchingVoices.size()+
" voices for "+ttsLocale.toString()+", "+
alternativeVoices.size()+
" alternatives"
);

}catch(Exception e){
matchingVoices.clear();
alternativeVoices.clear();

AppLog.w(
"Could not load voices: "+
getExceptionMessage(e)
);
}
}

private void selectVoice(){
if(Build.VERSION.SDK_INT<21||
textToSpeech==null){
return;
}

SharedPreferences preferences=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

boolean completeRandomization=preferences.getBoolean(
KEY_COMPLETE_RANDOMIZATION,
true
);

boolean randomVoicesLessTimes=preferences.getBoolean(
KEY_ENABLE_RANDOM_VOICES,
true
);

try{

if(!completeRandomization&&!randomVoicesLessTimes){

if(defaultVoice!=null){

textToSpeech.setVoice(defaultVoice);

AppLog.w(
"Random voices disabled; using default voice: "+
defaultVoice.getName()
);
}

return;
}

if(completeRandomization){

if(!matchingVoices.isEmpty()){

Voice selectedVoice=matchingVoices.get(
random.nextInt(matchingVoices.size())
);

textToSpeech.setVoice(selectedVoice);

AppLog.w(
"Selected random voice: "+
selectedVoice.getName()
);
}

return;
}

boolean useDefaultVoice=random.nextBoolean();

if(useDefaultVoice){

if(defaultVoice!=null&&
isVoiceForLocale(defaultVoice)){

textToSpeech.setVoice(defaultVoice);

AppLog.w(
"Selected default voice: "+
defaultVoice.getName()
);

}else if(!matchingVoices.isEmpty()){

Voice selectedVoice=matchingVoices.get(
random.nextInt(matchingVoices.size())
);

textToSpeech.setVoice(selectedVoice);

AppLog.w(
"Selected fallback voice: "+
selectedVoice.getName()
);
}

return;
}

if(!alternativeVoices.isEmpty()){

Voice selectedVoice=alternativeVoices.get(
random.nextInt(alternativeVoices.size())
);

textToSpeech.setVoice(selectedVoice);

AppLog.w(
"Selected alternative voice: "+
selectedVoice.getName()
);

}else if(defaultVoice!=null&&
isVoiceForLocale(defaultVoice)){

textToSpeech.setVoice(defaultVoice);

AppLog.w(
"No alternative voice available; using default voice"
);

}else if(!matchingVoices.isEmpty()){

Voice selectedVoice=matchingVoices.get(
random.nextInt(matchingVoices.size())
);

textToSpeech.setVoice(selectedVoice);

AppLog.w(
"Selected fallback voice: "+
selectedVoice.getName()
);
}

}catch(Exception e){

AppLog.w(
"Could not select voice: "+
getExceptionMessage(e)
);
}
}

private boolean isAnnouncementEnabled(){
SharedPreferences preferences=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

return preferences.getBoolean(
KEY_ANNOUNCE_TIME_ENABLED,
true
);
}

/**
 * While the phone is in use the announcement volume is overridden with the in-use percent
 * (when that setting is on). The test announcement from the app is never overridden.
 */
private boolean phoneUseOverride=false;

// Logged just before a scheduled announcement is detected: is "Override App Volume Levels while the Phone is
// in use" on or off, and which volume would the announcement get while the phone is in use?
private void logPhoneUseOverride(){
try{
boolean on=ExtraSettings.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED);
int overridePercent=ExtraSettings.getInt(ExtraSettings.PHONE_USE_ANNOUNCER_PCT);

String line;

if(on){
line="Override App Volume Levels while the Phone is in use: ON (announcement override volume: "
+overridePercent+"%, phone in use right now: "
+(PhoneUseMonitor.isInUse(this)?"yes":"no")+")";
}else{
line="Override App Volume Levels while the Phone is in use: OFF (announcement override volume: "
+overridePercent+"%, not used)";
}

AppLog.w("[INFO] [TimeAnnouncerService] "+line+"...");
}catch(Exception ignored){
}
}

private int limitForPhoneUse(int percent,boolean isTest){
phoneUseOverride=false;

if(isTest){
return percent;
}

int limit=PhoneUseMonitor.limitPercent(this,ExtraSettings.PHONE_USE_ANNOUNCER_PCT);

if(limit>=0){
phoneUseOverride=true;
AppLog.w("[INFO] [TimeAnnouncerService] Phone is in use: announcement volume overridden from "+percent+"% to "+limit+"%...");
return limit;
}

return percent;
}

public static boolean isAnnouncerEnabled(Context context){
try{
return context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).getBoolean(KEY_ANNOUNCE_TIME_ENABLED,true);
}catch(Exception e){
return false;
}
}

private int getConfiguredVolumePercent(){
SharedPreferences preferences=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

int volume=preferences.getInt(
KEY_ANNOUNCE_TIME_VOLUME,
DEFAULT_VOLUME
);

if(volume<MIN_VOLUME){
return MIN_VOLUME;
}

if(volume>MAX_VOLUME){
return MAX_VOLUME;
}

return volume;
}

private long getUnitSeconds(String unit){

String normalized=
unit==null
?""
:unit.trim().toLowerCase(Locale.US);

if(normalized.startsWith("sec")||normalized.equals("s")){
return 1L;
}

if(normalized.startsWith("h")){
return 3600L;
}

if(normalized.startsWith("d")){
return 86400L;
}

return 60L;
}

private long getIntervalSeconds(){
SharedPreferences preferences=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

int value=preferences.getInt(
KEY_INTERVAL_VALUE,
DEFAULT_INTERVAL
);

if(value<=0){
value=DEFAULT_INTERVAL;
}

long seconds=value*getUnitSeconds(
preferences.getString(
KEY_INTERVAL_UNIT,
"Mins"
)
);

if(seconds<MIN_INTERVAL_SECONDS){
seconds=MIN_INTERVAL_SECONDS;
}

if(seconds>MAX_INTERVAL_SECONDS){
seconds=MAX_INTERVAL_SECONDS;
}

return seconds;
}

private final SimpleDateFormat slotDateFormat=new SimpleDateFormat("yyyyMMdd",Locale.US);

private String buildSlot(Calendar calendar,long slotIndex){
slotDateFormat.setTimeZone(calendar.getTimeZone());

return slotDateFormat.format(calendar.getTime())+
"#"+
slotIndex;
}

// How long to wait before the next checkTime(): 1 second while something is going on or a slot
// is waiting to be announced, otherwise until the next slot (never more than MAX_IDLE_CHECK_MS)
private long computeNextCheckDelayMs(){

try{

if(
destroyed||
!ttsReady||
audioManager==null||
announcementInProgress||
testRequested
){
return CHECK_INTERVAL_MS;
}

if(!isAnnouncementEnabled()){
return DISABLED_CHECK_INTERVAL_MS;
}

Calendar calendar=Calendar.getInstance();

long intervalSeconds=getIntervalSeconds();

long secondsOfDay=
calendar.get(Calendar.HOUR_OF_DAY)*3600L+
calendar.get(Calendar.MINUTE)*60L+
calendar.get(Calendar.SECOND);

long offset=secondsOfDay%intervalSeconds;

long window=Math.min(
intervalSeconds,
SLOT_WINDOW_SECONDS
);

if(offset<window){

long slotIndex=secondsOfDay/intervalSeconds;

String lastSlot=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
).getString(
KEY_LAST_ANNOUNCED_SLOT,
""
);

// Inside the window and not announced yet: keep checking every second
if(!buildSlot(calendar,slotIndex).equals(lastSlot)){
return CHECK_INTERVAL_MS;
}
}

long millis=calendar.get(Calendar.MILLISECOND);

long untilSlot=(intervalSeconds-offset)*1000L-millis;
long untilMidnight=(86400L-secondsOfDay)*1000L-millis;

long wait=Math.min(untilSlot,untilMidnight)+50L;

return Math.max(50L,Math.min(MAX_IDLE_CHECK_MS,wait));

}catch(Exception e){
return CHECK_INTERVAL_MS;
}
}

private void checkTime(){

if(destroyed||
!ttsReady||
audioManager==null||
announcementInProgress||
testRequested){
return;
}

if(!isAnnouncementEnabled()){
return;
}

Calendar calendar=Calendar.getInstance();

long intervalSeconds=getIntervalSeconds();

long secondsOfDay=
calendar.get(Calendar.HOUR_OF_DAY)*3600L+
calendar.get(Calendar.MINUTE)*60L+
calendar.get(Calendar.SECOND);

long offset=secondsOfDay%intervalSeconds;

long window=Math.min(
intervalSeconds,
SLOT_WINDOW_SECONDS
);

if(offset>=window){
return;
}

long slotIndex=secondsOfDay/intervalSeconds;

String slot=buildSlot(calendar,slotIndex);

SharedPreferences preferences=getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

String lastSlot=preferences.getString(
KEY_LAST_ANNOUNCED_SLOT,
""
);

if(slot.equals(lastSlot)){
return;
}

// Not while a call (phone or VoIP) is going on or ringing: nothing is marked, so it is tried again at the next check
// and is spoken after the call if that ends within the minute of the slot
if(isCallActive()){
return;
}

logPhoneUseOverride();

AppLog.w(
"Scheduled announcement detected for slot: "+
slot+
" (interval "+intervalSeconds+"s)"
);

startScheduledAnnouncement(calendar,slot);
}

private void startScheduledAnnouncement(
Calendar calendar,
String slot
){

synchronized(announcementLock){

if(destroyed||announcementInProgress){
return;
}

announcementInProgress=true;
currentIsTest=false;

pendingUtteranceId="time_"+slot;
pendingSpokenTime=buildSpokenTime(calendar);

getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
).edit().putString(
KEY_LAST_ANNOUNCED_SLOT,
slot
).apply();

targetVolumePercent=limitForPhoneUse(getConfiguredVolumePercent(),false);

AppLog.w(
"Starting scheduled announcement: "+
pendingSpokenTime+
" at "+targetVolumePercent+"% volume"
);
}

armWatchdog();

beginAnnouncementSequence();
}

private void startAnnouncement(boolean isTest){

if(destroyed||
!ttsReady||
audioManager==null||
announcementInProgress){
return;
}

Calendar calendar=Calendar.getInstance();

synchronized(announcementLock){

if(destroyed||announcementInProgress){
return;
}

announcementInProgress=true;
currentIsTest=isTest;

if(isTest){

setTestBusy(true);

pendingUtteranceId="test_"+System.currentTimeMillis();

AppLog.w("Starting test announcement");

}else{

pendingUtteranceId="time_"+getCurrentSlot(calendar);

AppLog.w("Starting manual scheduled announcement");
}

pendingSpokenTime=buildSpokenTime(calendar);
targetVolumePercent=limitForPhoneUse(getConfiguredVolumePercent(),isTest);

AppLog.w(
"Announcement text: "+
pendingSpokenTime+
", target volume: "+
targetVolumePercent+"%"
);
}

beginAnnouncementSequence();
}

private void beginAnnouncementSequence(){

AppLog.w("Beginning announcement audio sequence");

// Speech rate and pitch can be changed in Extra App Settings while the service is running
try{
if(textToSpeech!=null){
textToSpeech.setSpeechRate(ExtraSettings.getFloat(ExtraSettings.TA_SPEECH_RATE));
textToSpeech.setPitch(ExtraSettings.getFloat(ExtraSettings.TA_PITCH));
}
}catch(Exception ignored){}

if(ExtraSettings.getBool(ExtraSettings.TA_CHANGE_VOLUME)||phoneUseOverride){
saveAndSetVolume();
}else{
AppLog.w("Device volume left unchanged (turned off in Extra App Settings)");
}

if(ExtraSettings.getBool(ExtraSettings.TA_REQUEST_FOCUS)){
requestAudioFocus();
}else{
AppLog.w("Audio focus not requested (turned off in Extra App Settings)");
}

delayedSpeechRunnable=new Runnable(){
@Override
public void run(){

delayedSpeechRunnable=null;

if(destroyed||!ttsReady||textToSpeech==null){

AppLog.w(
"Speech sequence aborted because TextToSpeech is unavailable"
);

finishAnnouncement();
return;
}

speakCurrentTime();
}
};

handler.postDelayed(
delayedSpeechRunnable,
ExtraSettings.getInt(ExtraSettings.TA_SPEECH_DELAY_MS)
);
}

private boolean isCallActive(){
try{
if(audioManager==null){
return false;
}

int mode=audioManager.getMode();

return mode==AudioManager.MODE_IN_CALL
||mode==AudioManager.MODE_IN_COMMUNICATION
||mode==AudioManager.MODE_RINGTONE;
}catch(Exception e){
return false;
}
}

private void markVolumeForRestore(int volume){
try{
getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).edit()
.putInt(KEY_RESTORE_VOLUME,volume)
.putLong(KEY_RESTORE_VOLUME_AT,System.currentTimeMillis())
.apply();
}catch(Exception ignored){}
}

private void clearVolumeRestoreMark(){
try{
getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).edit()
.remove(KEY_RESTORE_VOLUME)
.remove(KEY_RESTORE_VOLUME_AT)
.apply();
}catch(Exception ignored){}
}

// A previous run was killed while the announcement volume was on: the volume it had before is put back
private void restoreVolumeAfterKilledRun(){
try{
SharedPreferences preferences=getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);

if(!preferences.contains(KEY_RESTORE_VOLUME)||audioManager==null){
return;
}

int volume=preferences.getInt(KEY_RESTORE_VOLUME,-1);
long at=preferences.getLong(KEY_RESTORE_VOLUME_AT,0L);

clearVolumeRestoreMark();

if(volume>=0&&System.currentTimeMillis()-at<RESTORE_VOLUME_MAX_AGE_MS){
audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,volume,0);
AppLog.w("[INFO] [TimeAnnouncerService] The announcer was stopped in the middle of an announcement: media volume put back to "+volume+"...");
}
}catch(Exception e){
AppLog.w("[WARN] [TimeAnnouncerService] Could not put the media volume back after a stopped announcement: "+e+"...");
}
}

private void saveAndSetVolume(){

if(audioManager==null){
AppLog.w("Cannot configure announcement volume: AudioManager unavailable");
return;
}

try{

originalMediaVolume=audioManager.getStreamVolume(
AudioManager.STREAM_MUSIC
);

originalVolumeSaved=true;

int maxVolume=audioManager.getStreamMaxVolume(
AudioManager.STREAM_MUSIC
);

int targetVolume=Math.round(
maxVolume*targetVolumePercent/100.0f
);

targetVolume=Math.max(
0,
Math.min(maxVolume,targetVolume)
);

if(!phoneUseOverride&&!ExtraSettings.getBool(ExtraSettings.TA_LOWER_VOLUME_IF_HIGHER)&&originalMediaVolume>targetVolume){

AppLog.w(
"Media volume "+
originalMediaVolume+
" is above the announcement volume "+
targetVolume+
"; leaving it unchanged"
);

originalVolumeSaved=false;
originalMediaVolume=-1;

return;
}

audioManager.setStreamVolume(
AudioManager.STREAM_MUSIC,
targetVolume,
0
);

markVolumeForRestore(originalMediaVolume);

AppLog.w(
"Media volume changed from "+
originalMediaVolume+
" to "+
targetVolume+
" of "+
maxVolume
);

}catch(Exception e){

originalVolumeSaved=false;
originalMediaVolume=-1;

AppLog.w(
"Could not change media volume: "+
getExceptionMessage(e)
);
}
}

private boolean requestAudioFocus(){

if(audioManager==null){
AppLog.w("Cannot request audio focus: AudioManager unavailable");
return false;
}

try{

if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O){

AudioAttributes attributes=
new AudioAttributes.Builder()
.setUsage(
AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE
)
.setContentType(
AudioAttributes.CONTENT_TYPE_SPEECH
)
.build();

audioFocusRequest=
new AudioFocusRequest.Builder(
AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
)
.setAudioAttributes(attributes)
.setAcceptsDelayedFocusGain(false)
.setWillPauseWhenDucked(false)
.setOnAudioFocusChangeListener(
audioFocusChangeListener,
handler
)
.build();

int result=audioManager.requestAudioFocus(
audioFocusRequest
);

audioFocusRequested=
result==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;

}else{

int result=audioManager.requestAudioFocus(
audioFocusChangeListener,
AudioManager.STREAM_MUSIC,
AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
);

audioFocusRequested=
result==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
}

AppLog.w(
"Audio focus request result: "+
(audioFocusRequested?"granted":"denied")
);

return audioFocusRequested;

}catch(Exception e){

audioFocusRequested=false;

AppLog.w(
"Could not request audio focus: "+
getExceptionMessage(e)
);

return false;
}
}

private String getCurrentSlot(Calendar calendar){

return new SimpleDateFormat(
"yyyyMMddHHmm",
Locale.US
).format(calendar.getTime());
}

private void speakCurrentTime(){

if(destroyed||
!ttsReady||
textToSpeech==null){

AppLog.w(
"Cannot speak announcement: TextToSpeech unavailable"
);

finishAnnouncement();
return;
}

final String utteranceId=pendingUtteranceId;
String spokenTime=pendingSpokenTime;

if(utteranceId==null||spokenTime==null){

AppLog.w(
"Cannot speak announcement: utterance data unavailable"
);

finishAnnouncement();
return;
}

try{

selectVoice();

AppLog.w(
"Speaking announcement: "+
spokenTime
);

int result;

if(Build.VERSION.SDK_INT>=21){

result=textToSpeech.speak(
spokenTime,
TextToSpeech.QUEUE_FLUSH,
null,
utteranceId
);

}else{

HashMap<String,String> parameters=
new HashMap<String,String>();

parameters.put(
TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID,
utteranceId
);

result=textToSpeech.speak(
spokenTime,
TextToSpeech.QUEUE_FLUSH,
parameters
);
}

if(result==TextToSpeech.ERROR){

AppLog.w(
"TextToSpeech.speak() returned ERROR"
);

finishAnnouncement();
}

}catch(Exception e){

AppLog.w(
"Exception while speaking announcement: "+
getExceptionMessage(e)
);

finishAnnouncement();
}
}

private String buildSpokenTime(Calendar calendar){

if(useWordTime){
return getSpokenTime(calendar);
}

return DateFormat.getTimeInstance(
DateFormat.SHORT,
ttsLocale
).format(calendar.getTime());
}

private String getSpokenTime(Calendar calendar){

int hour=calendar.get(Calendar.HOUR);
int minute=calendar.get(Calendar.MINUTE);
int amPm=calendar.get(Calendar.AM_PM);

if(hour==0){
hour=12;
}

String period=amPm==Calendar.AM?"AM":"PM";

if(minute==0){
return numberToWords(hour)+" "+period;
}

if(minute==30){
return numberToWords(hour)+" thirty "+period;
}

if(minute==15){
return "quarter past "+
numberToWords(hour)+" "+period;
}

int nextHour=hour+1;

if(nextHour>12){
nextHour=1;
}

if(minute==45){
return "quarter to "+
numberToWords(nextHour)+" "+period;
}

if(minute<30){

String unit=
minute==1?"minute":"minutes";

return numberToWords(minute)+" "+
unit+" past "+
numberToWords(hour)+" "+
period;
}

int minutesTo=60-minute;

String unit=
minutesTo==1?"minute":"minutes";

return numberToWords(minutesTo)+" "+
unit+" to "+
numberToWords(nextHour)+" "+
period;
}

private String numberToWords(int number){

String[] ones={
"zero","one","two","three","four","five","six","seven",
"eight","nine","ten","eleven","twelve","thirteen",
"fourteen","fifteen","sixteen","seventeen","eighteen",
"nineteen"
};

String[] tens={
"","","twenty","thirty","forty","fifty","sixty",
"seventy","eighty","ninety"
};

if(number<20){
return ones[number];
}

if(number<100){

int remainder=number%10;

if(remainder==0){
return tens[number/10];
}

return tens[number/10]+" "+ones[remainder];
}

return String.valueOf(number);
}

private void finishFromTtsCallback(
final String utteranceId
){

if(handler==null){
return;
}

handler.post(new Runnable(){
@Override
public void run(){

if(destroyed){

AppLog.w(
"Finishing announcement after service destruction"
);

finishAnnouncement();
return;
}

if(utteranceId==null||
!utteranceId.equals(pendingUtteranceId)){

AppLog.w(
"Ignoring stale TextToSpeech callback: "+
utteranceId
);

return;
}

if(delayedRestoreRunnable!=null){

handler.removeCallbacks(
delayedRestoreRunnable
);
}

AppLog.w(
"TextToSpeech callback accepted; restoring audio state"
);

delayedRestoreRunnable=new Runnable(){
@Override
public void run(){

delayedRestoreRunnable=null;

finishAnnouncement();
}
};

handler.postDelayed(
delayedRestoreRunnable,
ExtraSettings.getInt(ExtraSettings.TA_RESTORE_DELAY_MS)
);
}
});
}

private void finishAnnouncement(){

disarmWatchdog();

if(!announcementInProgress){
return;
}

AppLog.w("Finishing announcement");

boolean stopAfterTest=
currentIsTest&&
!destroyed&&
!isAnnouncementEnabled();

if(currentIsTest){
setTestBusy(false);
}

currentIsTest=false;

if(handler!=null){

if(delayedSpeechRunnable!=null){

handler.removeCallbacks(
delayedSpeechRunnable
);

delayedSpeechRunnable=null;
}

if(delayedRestoreRunnable!=null){

handler.removeCallbacks(
delayedRestoreRunnable
);

delayedRestoreRunnable=null;
}
}

// Audio focus is given back first, then the media volume is restored
abandonAudioFocus();

if(originalVolumeSaved&&
audioManager!=null&&
originalMediaVolume>=0){

try{

audioManager.setStreamVolume(
AudioManager.STREAM_MUSIC,
originalMediaVolume,
0
);

AppLog.w(
"Media volume restored to "+
originalMediaVolume
);

}catch(Exception e){

AppLog.w(
"Could not restore media volume: "+
getExceptionMessage(e)
);
}
}

originalVolumeSaved=false;
originalMediaVolume=-1;
clearVolumeRestoreMark();

pendingUtteranceId=null;
pendingSpokenTime=null;
announcementInProgress=false;

AppLog.w("Announcement finished");

if(stopAfterTest){

AppLog.w("Test finished while time announcer is disabled; stopping service");

stopSelf();
}
}

private void abandonAudioFocus(){

if(!audioFocusRequested||
audioManager==null){

audioFocusRequested=false;
return;
}

try{

if(Build.VERSION.SDK_INT>=Build.VERSION_CODES.O&&
audioFocusRequest!=null){

audioManager.abandonAudioFocusRequest(
audioFocusRequest
);

}else{

audioManager.abandonAudioFocus(
audioFocusChangeListener
);
}

AppLog.w("Audio focus abandoned");

}catch(Exception e){

AppLog.w(
"Could not abandon audio focus: "+
getExceptionMessage(e)
);
}

audioFocusRequested=false;
audioFocusRequest=null;
}

private String getExceptionMessage(Exception e){

if(e==null){
return "Unknown error";
}

String message=e.getMessage();

if(message==null||message.length()==0){
return e.getClass().getSimpleName();
}

return message;
}

@Override
public IBinder onBind(Intent intent){
return null;
}

@Override
public void onDestroy(){

AppLog.w("onDestroy()");

destroyed=true;
testRequested=false;
setTestBusy(false);

cancelSlotAlarm();
releaseAnnouncementWakeLock();

if(handler!=null){

if(checkRunnable!=null){

handler.removeCallbacks(
checkRunnable
);
}

if(delayedSpeechRunnable!=null){

handler.removeCallbacks(
delayedSpeechRunnable
);

delayedSpeechRunnable=null;
}

if(delayedRestoreRunnable!=null){

handler.removeCallbacks(
delayedRestoreRunnable
);

delayedRestoreRunnable=null;
}

handler.removeCallbacksAndMessages(null);
}

if(textToSpeech!=null){

try{

textToSpeech.stop();

AppLog.w("TextToSpeech stopped");

}catch(Exception ignored){}
}

finishAnnouncement();

if(textToSpeech!=null){

try{

textToSpeech.shutdown();

AppLog.w("TextToSpeech shutdown complete");

}catch(Exception ignored){}

textToSpeech=null;
}

matchingVoices.clear();
alternativeVoices.clear();
defaultVoice=null;
ttsReady=false;

AppLog.w("TimeAnnouncerService destroyed");

super.onDestroy();
}

}
