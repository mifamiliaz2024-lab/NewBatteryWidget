package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.ActivityManager;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.widget.CheckBox;
import android.widget.ListView;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URLEncoder;
import java.security.MessageDigest;

public class MainActivity extends Activity{

// Keep text size independent of Android font size (when switched on in General/UI Settings)
@Override
protected void attachBaseContext(Context newBase){
super.attachBaseContext(TextScale.wrap(newBase));
}

/** Restarts this screen (new text size) and comes back to the same page and position. */
public void recreateKeepingPage(){
AppLog.w("[INFO] [MainActivity] Restarting for a new text size (page "+currentPage+")...");

try{
View pageView=getPageView(currentPage);
int scrollY=pageView instanceof android.widget.ScrollView?pageView.getScrollY():0;

getSharedPreferences(LAST_PAGE_PREFS,MODE_PRIVATE)
.edit()
.putInt(KEY_LAST_PAGE,currentPage)
.putInt(KEY_LAST_SCROLL,scrollY)
.putBoolean("force_restore",true)
.commit();
}catch(Exception ignored){
}

recreate();
}

private static final int NOTIFICATION_PERMISSION_REQUEST=1001;
private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_BATTERY_PROMPT_SHOWN="battery_prompt_shown";
private static final String KEY_USE_ROOT_BATTERY_PERCENTAGE="use_root_battery_percentage";
private static final String KEY_ANNOUNCE_TIME_ENABLED="announce_time_enabled";
private static final String KEY_ANNOUNCE_TIME_VOLUME="announce_time_volume";
private static final String KEY_NOTIFICATION_SERVICE_ENABLED="notification_service_enabled";
private static final String KEY_WIDGET_SERVICE_ENABLED="widget_service_enabled";
private static final String KEY_INTERVAL_VALUE="announce_interval_value";
private static final String KEY_INTERVAL_UNIT_INDEX="announce_interval_unit_index";
private static final String KEY_INTERVAL_UNIT="announce_interval_unit";
private static final String KEY_TTS_LANGUAGE_INDEX="tts_language_index";
private static final String KEY_TTS_LANGUAGE="tts_language";
private static final String KEY_ENABLE_RANDOM_VOICES="enable_random_voices";
private static final String KEY_COMPLETE_RANDOMIZATION="complete_randomization";

public static final String ACTION_START_WIDGET_UPDATES="com.mifamiliaz.nbw3.ACTION_START_WIDGET_UPDATES";
public static final String ACTION_STOP_WIDGET_UPDATES="com.mifamiliaz.nbw3.ACTION_STOP_WIDGET_UPDATES";

private static final int MAX_NOTIFICATION_REQUESTS=2;
private static final int MAX_BATTERY_PROMPTS_PER_RUN=2;
private static final int MAX_BATTERY_PROMPTS_TOTAL=4;

private static final int DEFAULT_VOLUME=70;
private static final int MIN_VOLUME=20;
private static final int DEFAULT_INTERVAL=30;

private static final int CHECK_SERVICES_INTERVAL=2000;
private static final int SERVICE_ACTION_TIMEOUT=6000;
private static final int RESTART_PAUSE=600;
private static final int TIME_SERVICE_RESTART_DELAY=1200;
private static final int ROOT_SETUP_TIMEOUT=10000;

private static final int SERVICE_NOTIFICATION=0;
private static final int SERVICE_WIDGET=1;
private static final int SERVICE_TIME=2;
private static final int SERVICE_COUNT=3;

private static final int ACTION_START=0;
private static final int ACTION_STOP=1;
private static final int ACTION_RESTART=2;

private static final int STATUS_RUNNING=0;
private static final int STATUS_NOT_RUNNING=1;
private static final int STATUS_DISABLED=2;
private static final int STATUS_DISABLED_RUNNING=3;

private static final String[] SERVICE_KEYS={
KEY_NOTIFICATION_SERVICE_ENABLED,
KEY_WIDGET_SERVICE_ENABLED,
KEY_ANNOUNCE_TIME_ENABLED
};

private static final String[] SERVICE_NAMES={
"Notification Service",
"Widget Service",
"Time Announcer Service"
};

private final Switch[] serviceSwitches=new Switch[SERVICE_COUNT];
private ImageView rootSetupButton;
private boolean rootSetupRunning=false;
private int rootSetupRunGeneration=0;
private volatile java.lang.Process rootSetupProcess=null;
private Runnable rootSetupFailsafe=null;
private final TextView[] enabledLabels=new TextView[SERVICE_COUNT];
private final TextView[] statusLabels=new TextView[SERVICE_COUNT];
private final boolean[] serviceBusy=new boolean[SERVICE_COUNT];
private final int[] actionGeneration=new int[SERVICE_COUNT];
private final int[] lastStatus={-1,-1,-1};
private final Runnable[] failsafeRunnables=new Runnable[SERVICE_COUNT];

private Switch rootAccessSwitch;
private TextView rootAccessLabel;
private EditText intervalInput;
private Spinner intervalUnitSpinner;
private Spinner ttsLanguageSpinner;
private SeekBar volumeSeekBar;
private TextView volumeText;
private TextView testAnnouncementButton;
private android.animation.ObjectAnimator testBusyPulse;
private static final long TEST_BUSY_TIMEOUT_MS=25000L;
private final Runnable testBusyTimeoutRunnable=new Runnable(){
@Override
public void run(){
setTestButtonBusy(false);
}
};

// Busy look: dimmed pulsing "..." and the button cannot be tapped again
private void setTestButtonBusy(boolean busy){

statusHandler.removeCallbacks(testBusyTimeoutRunnable);

if(testBusyPulse!=null){
testBusyPulse.cancel();
testBusyPulse=null;
}

if(testAnnouncementButton==null){
return;
}

testAnnouncementButton.setAlpha(1f);
testAnnouncementButton.setEnabled(!busy);
testAnnouncementButton.setText(busy?"...":"TEST");

if(busy){
testBusyPulse=android.animation.ObjectAnimator.ofFloat(
testAnnouncementButton,
"alpha",
1f,
0.45f
);
testBusyPulse.setDuration(550L);
testBusyPulse.setRepeatCount(android.animation.ValueAnimator.INFINITE);
testBusyPulse.setRepeatMode(android.animation.ValueAnimator.REVERSE);
testBusyPulse.start();

// Safety net in case the service never reports back
statusHandler.postDelayed(testBusyTimeoutRunnable,TEST_BUSY_TIMEOUT_MS);
}
}
private Switch randomVoiceLessSwitch;
private Switch randomVoiceEachIntervalSwitch;
private Button hideButton;
private Button exitButton;

private boolean notificationRequestInProgress=false;
private boolean batterySequenceStarted=false;
private boolean waitingForBatterySettings=false;
private boolean exiting=false;
private boolean loadingSettings=false;

private boolean animateBattery=true;
private boolean animateMemoryChip=true;
private boolean animateHeaderIcon=true;

private int notificationAttempts=0;
private int batteryPromptsThisRun=0;

private final Handler rootHandler=new Handler(Looper.getMainLooper());
private final Handler statusHandler=new Handler(Looper.getMainLooper());
private final Handler appListHandler=new Handler(Looper.getMainLooper());
private int rootSetupGeneration=0;

private final Runnable statusRunnable=new Runnable(){
@Override
public void run(){

if(exiting||isFinishing()){
return;
}

refreshAllStatuses();

statusHandler.postDelayed(
this,
CHECK_SERVICES_INTERVAL
);
}
};

private final Runnable restartTimeServiceRunnable=new Runnable(){
@Override
public void run(){

if(exiting||isFinishing()){
return;
}

if(isServiceEnabled(SERVICE_TIME)&&!serviceBusy[SERVICE_TIME]){

AppLog.w("[INFO] [MainActivity] Restarting TimeAnnouncerService to apply changed settings");

runServiceAction(
SERVICE_TIME,
ACTION_RESTART
);
}
}
};

@Override
protected void onCreate(Bundle savedInstanceState){
super.onCreate(savedInstanceState);
AppShortcuts.setTerminated(this,false);

UptimeTracker.init(this);
AppLog.init(this);
AppLog.w("[INFO] [MainActivity] onCreate()");

setTitle("Battery & Memory Widget App");
setContentView(R.layout.main);

initializeViews();
setupMenuButton();
setupHeaderTap();
applyHeaderIcon();
startStatusTimer();
loadSettings();
setupListeners();
setupAutoRotatePage();
setupFloatingMuteCard();
shrinkFmbTitle();
setupWidgetSettingsPage();
setupExtraSettingsPage();
setupNotificationHistoryPage();
setupSwipeNavigation();
scheduleBackgroundAppListLoad();

applyServicesFromPrefs();

if(hasNotificationPermission()){
AppLog.w("[INFO] [MainActivity] Notification permission already granted");
}else{
AppLog.w("[INFO] [MainActivity] Notification permission not granted");
requestNotificationPermission();
}
}

@Override
protected void onResume(){
super.onResume();

relockAfterAbsence();

registerFmbStateReceiver();
AppShortcuts.refresh(this);

AppLog.w("[INFO] [MainActivity] onResume()");
refreshAutoRotatePermissions();

// Back from an Android settings screen: the permission list of the update dialog is checked again
if(permWizardRefresh!=null){
permWizardRefresh.run();
}

if(currentPage==PAGE_AUTOROTATE_HELPER){
updateAutoRotateServiceWarning();
}

if(extraSettingsPage!=null&&currentPage==PAGE_EXTENSIVE_SETTINGS){
extraSettingsPage.refreshServiceWarning();
extraSettingsPage.startLogInfoTimer();
}

if(notificationHistoryPage!=null&&currentPage==PAGE_NOTIFICATION_HISTORY){
notificationHistoryPage.onResume();
}

if(clipboardHistoryPage!=null&&currentPage==PAGE_CLIPBOARD_HISTORY){
clipboardHistoryPage.onResume();
}

if(widgetSettingsPage!=null&&currentPage==PAGE_WIDGET_SETTINGS){
widgetSettingsPage.syncIfWidgetsChanged();
widgetSettingsPage.refreshServiceWarning();
widgetSettingsPage.resumeTimers();
}

if(exiting){
AppLog.w("[INFO] [MainActivity] onResume() ignored because app is exiting");
return;
}

startStatusTimer();
refreshMoreAppServiceSettings();

if(hasNotificationPermission()){

applyServicesFromPrefs();
}

// No battery optimization ("run in the background") prompt here any more: the APP APK UPDATE DETECTED! dialog
// handles it (root: whitelist step; without root: the "Battery whitelist" step)
}

@Override
protected void onPause(){
super.onPause();

pausedAtMs=android.os.SystemClock.elapsedRealtime();

unregisterFmbStateReceiver();
saveLastPageNow();
AppShortcuts.refresh(this);

if(widgetSettingsPage!=null){
widgetSettingsPage.stopTimers();
}
if(notificationHistoryPage!=null){
notificationHistoryPage.onPause();
}

if(clipboardHistoryPage!=null){
clipboardHistoryPage.onPause();
}

if(extraSettingsPage!=null){
extraSettingsPage.stopSounds();
extraSettingsPage.stopLogInfoTimer();
}

setHeaderAnimation(false);

statusHandler.removeCallbacks(statusRunnable);
}

@Override
protected void onDestroy(){
super.onDestroy();
closeAboutWindow();
appCheckHandler.removeCallbacks(permissionReminderRunnable);

appCheckHandler.removeCallbacksAndMessages(null);
permWizardRefresh=null;

if(appUpdateDialog!=null){
try{
appUpdateDialog.setOnDismissListener(null);
appUpdateDialog.dismiss();
}catch(Exception ignored){}
appUpdateDialog=null;
}

LogViewer.dismiss();
LastActivityViewer.dismiss();
AdditionalFiltersDialog.dismiss();

if(extraSettingsPage!=null){
extraSettingsPage.stopLogInfoTimer();
}

if(widgetSettingsPage!=null){
widgetSettingsPage.stopTimers();
}

statusHandler.removeCallbacksAndMessages(null);
rootHandler.removeCallbacksAndMessages(null);
appListHandler.removeCallbacksAndMessages(null);

if(testBusyPulse!=null){
testBusyPulse.cancel();
}

TimeAnnouncerService.testStateListener=null;
}

private SharedPreferences prefs(){
return getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);
}

public void refreshMoreAppServiceSettings(){
ExtraSettings.init(this);
animateHeaderIcon=ExtraSettings.getBool(ExtraSettings.HEADER_ICON_ANIMATION_ENABLED);
animateBattery=ExtraSettings.getBool(ExtraSettings.BATTERY_ICON_ANIMATION_ENABLED);
animateMemoryChip=ExtraSettings.getBool(ExtraSettings.MEMORY_ICON_ANIMATION_ENABLED);
applyHeaderIcon();
setHeaderAnimation(animateHeaderIcon);
}

private void applyHeaderIcon(){

ImageView icon=(ImageView)findViewById(R.id.imageview_app_icon);

if(icon==null){
return;
}

int resourceId=R.drawable.ic_battery_cpu;

if(Build.VERSION.SDK_INT>=21&&animateHeaderIcon){

if(animateBattery&&animateMemoryChip){
resourceId=R.drawable.ic_battery_cpu_animated;
}else if(animateBattery){
resourceId=R.drawable.ic_battery_cpu_animated_battery;
}else if(animateMemoryChip){
resourceId=R.drawable.ic_battery_cpu_animated_chip;
}
}

icon.setImageResource(resourceId);
}

private void setupHeaderIconToggle(){

ImageView icon=(ImageView)findViewById(R.id.imageview_app_icon);

if(icon==null){
return;
}

icon.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){

// Animation preferences are controlled in Extra App Settings.
}
});
}

private void setHeaderAnimation(boolean run){

if(Build.VERSION.SDK_INT<21){
return;
}

ImageView icon=(ImageView)findViewById(R.id.imageview_app_icon);

if(icon==null){
return;
}

Drawable drawable=icon.getDrawable();

if(!(drawable instanceof Animatable)){
return;
}

Animatable animatable=(Animatable)drawable;

try{

if(run){

if(!animatable.isRunning()){
animatable.start();
}

}else if(animatable.isRunning()){
animatable.stop();
}

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not change header animation: "+
e.getMessage()
);
}
}

private void initializeViews(){
AppLog.w("[INFO] [MainActivity] Initializing views");

serviceSwitches[SERVICE_NOTIFICATION]=(Switch)findViewById(R.id.switch_notification_service);
serviceSwitches[SERVICE_WIDGET]=(Switch)findViewById(R.id.switch_widget_service);
serviceSwitches[SERVICE_TIME]=(Switch)findViewById(R.id.switch_time_service);

rootSetupButton=(ImageView)findViewById(R.id.button_root_setup);

enabledLabels[SERVICE_NOTIFICATION]=(TextView)findViewById(R.id.textview_enabled_notification_service);
enabledLabels[SERVICE_WIDGET]=(TextView)findViewById(R.id.textview_enabled_widget_service);
enabledLabels[SERVICE_TIME]=(TextView)findViewById(R.id.textview_enabled_time_service);

statusLabels[SERVICE_NOTIFICATION]=(TextView)findViewById(R.id.status_notification_service);
statusLabels[SERVICE_WIDGET]=(TextView)findViewById(R.id.status_widget_service);
statusLabels[SERVICE_TIME]=(TextView)findViewById(R.id.status_time_service);

rootAccessSwitch=(Switch)findViewById(R.id.switch_root_access);
rootAccessLabel=(TextView)findViewById(R.id.textview_root_access);

intervalInput=(EditText)findViewById(R.id.input_announcement_interval);
intervalUnitSpinner=(Spinner)findViewById(R.id.spinner_interval_unit);
ttsLanguageSpinner=(Spinner)findViewById(R.id.spinner_tts_language);

volumeSeekBar=(SeekBar)findViewById(R.id.seekbar_announcement_volume);
volumeText=(TextView)findViewById(R.id.textview_announcement_volume);
setupVolumeValueLink();
testAnnouncementButton=(TextView)findViewById(R.id.test_announcement_now_button);

TimeAnnouncerService.testStateListener=
new TimeAnnouncerService.TestStateListener(){
@Override
public void onTestBusyChanged(boolean busy){
setTestButtonBusy(busy);
}
};

if(TimeAnnouncerService.testBusy){
setTestButtonBusy(true);
}

randomVoiceLessSwitch=(Switch)findViewById(R.id.switch_random_voice_less);
randomVoiceEachIntervalSwitch=(Switch)findViewById(R.id.switch_random_voice_each_interval);

hideButton=(Button)findViewById(R.id.hide_app_button);
exitButton=(Button)findViewById(R.id.exit_button);

if(intervalInput!=null){
intervalInput.setTextSize(
TypedValue.COMPLEX_UNIT_SP,
13
);
}
}

private ArrayAdapter<String> createSpinnerAdapter(String[] items){
return createSpinnerAdapter(items,false);
}

private ArrayAdapter<String> createSpinnerAdapter(String[] items,final boolean colorizeSelected){

ArrayAdapter<String> adapter=new ArrayAdapter<String>(
this,
android.R.layout.simple_spinner_item,
items
){
@Override
public View getView(
int position,
View convertView,
ViewGroup parent
){

TextView textView=(TextView)super.getView(
position,
convertView,
parent
);

textView.setTextSize(
TypedValue.COMPLEX_UNIT_SP,
13
);

int textColor=0xFF172B3A;

if(colorizeSelected){
String item=String.valueOf(getItem(position));

if(item.equals("ON")){
textColor=0xFF0B5A27;
}else if(item.equals("OFF")){
textColor=0xFF8F1414;
}
}

textView.setTextColor(textColor);
textView.setTypeface(
colorizeSelected&&textColor!=0xFF172B3A
?Typeface.DEFAULT_BOLD
:Typeface.DEFAULT
);
textView.setGravity(Gravity.CENTER);
textView.setSingleLine(true);
textView.setPadding(4,0,4,0);

// Chevron after the selected text (the open list has none)
Drawable chevron=getResources().getDrawable(R.drawable.ic_chevron_down);
chevron.setBounds(0,0,dpToPx(16),dpToPx(16));
textView.setCompoundDrawables(null,null,chevron,null);
textView.setCompoundDrawablePadding(dpToPx(2));

return textView;
}

@Override
public View getDropDownView(
int position,
View convertView,
ViewGroup parent
){

TextView textView=(TextView)super.getDropDownView(
position,
convertView,
parent
);

textView.setTextSize(
TypedValue.COMPLEX_UNIT_SP,
13
);

textView.setTextColor(0xFF172B3A);
textView.setGravity(Gravity.CENTER);
textView.setPadding(8,12,8,12);
textView.setCompoundDrawables(null,null,null,null);

return textView;
}
};

adapter.setDropDownViewResource(
android.R.layout.simple_spinner_dropdown_item
);

return adapter;
}

private void loadSettings(){
AppLog.w("[INFO] [MainActivity] Loading saved settings");

loadingSettings=true;

SharedPreferences prefs=prefs();
SharedPreferences.Editor editor=prefs.edit();

for(int i=0;i<SERVICE_COUNT;i++){

boolean enabled=prefs.getBoolean(
SERVICE_KEYS[i],
true
);

if(serviceSwitches[i]!=null){
serviceSwitches[i].setChecked(enabled);
}

updateEnabledLabel(i,enabled);

editor.putBoolean(
SERVICE_KEYS[i],
enabled
);
}

boolean useRoot=prefs.getBoolean(
KEY_USE_ROOT_BATTERY_PERCENTAGE,
false
);

if(rootAccessSwitch!=null){
rootAccessSwitch.setChecked(useRoot);
}

updateRootLabel(useRoot,"");

updateRootSetupButtonState();

int interval=prefs.getInt(
KEY_INTERVAL_VALUE,
DEFAULT_INTERVAL
);

if(interval<=0){
interval=DEFAULT_INTERVAL;
}

if(intervalInput!=null){
intervalInput.setText(String.valueOf(interval));
}

editor.putInt(
KEY_INTERVAL_VALUE,
interval
);

String[] unitItems=getResources().getStringArray(
R.array.interval_unit_options
);

if(intervalUnitSpinner!=null&&unitItems.length>0){

intervalUnitSpinner.setAdapter(
createSpinnerAdapter(unitItems)
);
// Less side padding so the text and the chevron fit the narrow box
intervalUnitSpinner.setPadding(dpToPx(4),0,dpToPx(4),0);

int unitIndex=prefs.getInt(
KEY_INTERVAL_UNIT_INDEX,
0
);

if(unitIndex<0||unitIndex>=unitItems.length){
unitIndex=0;
}

intervalUnitSpinner.setSelection(
unitIndex,
false
);

editor.putInt(
KEY_INTERVAL_UNIT_INDEX,
unitIndex
);

editor.putString(
KEY_INTERVAL_UNIT,
unitItems[unitIndex]
);
}

String[] languageItems=getResources().getStringArray(
R.array.tts_language_options
);

if(ttsLanguageSpinner!=null&&languageItems.length>0){

ttsLanguageSpinner.setAdapter(
createSpinnerAdapter(languageItems)
);
ttsLanguageSpinner.setPadding(dpToPx(4),0,dpToPx(4),0);

int languageIndex=prefs.getInt(
KEY_TTS_LANGUAGE_INDEX,
0
);

if(languageIndex<0||languageIndex>=languageItems.length){
languageIndex=0;
}

ttsLanguageSpinner.setSelection(
languageIndex,
false
);

editor.putInt(
KEY_TTS_LANGUAGE_INDEX,
languageIndex
);

editor.putString(
KEY_TTS_LANGUAGE,
languageItems[languageIndex]
);
}

int volume=prefs.getInt(
KEY_ANNOUNCE_TIME_VOLUME,
DEFAULT_VOLUME
);

if(volume<MIN_VOLUME){
volume=MIN_VOLUME;
}

if(volumeSeekBar!=null){

if(volume>volumeSeekBar.getMax()+MIN_VOLUME){
volume=volumeSeekBar.getMax()+MIN_VOLUME;
}

volumeSeekBar.setProgress(volume-MIN_VOLUME);
}

if(volumeText!=null){
volumeText.setText(volume+"%");
}

editor.putInt(
KEY_ANNOUNCE_TIME_VOLUME,
volume
);

boolean randomLess=prefs.getBoolean(
KEY_ENABLE_RANDOM_VOICES,
false
);

boolean randomEach=prefs.getBoolean(
KEY_COMPLETE_RANDOMIZATION,
false
);

if(randomVoiceLessSwitch!=null){
randomVoiceLessSwitch.setChecked(randomLess);
}

if(randomVoiceEachIntervalSwitch!=null){
randomVoiceEachIntervalSwitch.setChecked(randomEach);
}

editor.putBoolean(
KEY_ENABLE_RANDOM_VOICES,
randomLess
);

editor.putBoolean(
KEY_COMPLETE_RANDOMIZATION,
randomEach
);

editor.apply();

loadingSettings=false;

if(useRoot){
AppLog.w("[INFO] [MainActivity] Root battery option already enabled");
updateRootLabel(true,"Checking Root...");
checkRootAccess();
}
}

private void setupListeners(){
AppLog.w("[INFO] [MainActivity] Setting up listeners");

for(int i=0;i<SERVICE_COUNT;i++){

final int id=i;

if(serviceSwitches[i]!=null){

serviceSwitches[i].setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(
CompoundButton buttonView,
boolean isChecked
){

if(loadingSettings){
return;
}

onServiceSwitchChanged(
id,
isChecked
);
}
}
);
}

}

if(rootSetupButton!=null){

rootSetupButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
onRootSetupButtonClicked();
}
}
);
}

if(rootAccessSwitch!=null){

rootAccessSwitch.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(
CompoundButton buttonView,
boolean isChecked
){

if(loadingSettings){
return;
}

prefs().edit().putBoolean(
KEY_USE_ROOT_BATTERY_PERCENTAGE,
isChecked
).apply();

rootSetupGeneration++;

AppLog.w(
"[INFO] [MainActivity] Root battery option changed: "+
isChecked
);

updateRootSetupButtonState();

if(isChecked){
updateRootLabel(true,"Checking Root...");
checkRootAccess();
}else{
updateRootLabel(false,"");
}
}
}
);
}

if(intervalInput!=null){

intervalInput.addTextChangedListener(
new TextWatcher(){
@Override
public void beforeTextChanged(
CharSequence s,
int start,
int count,
int after
){
}

@Override
public void onTextChanged(
CharSequence s,
int start,
int before,
int count
){
}

@Override
public void afterTextChanged(Editable editable){

if(loadingSettings){
return;
}

String typedText=editable.toString();

AppLog.w(
"[INFO] [MainActivity] Interval typed by user: \""+
typedText+
"\""
);

int value=parsePositiveInt(
typedText
);

if(value<=0){
AppLog.w(
"[INFO] [MainActivity] Interval input ignored; not a positive number: \""+
typedText+
"\""
);
return;
}

SharedPreferences prefs=prefs();

int previousValue=prefs.getInt(
KEY_INTERVAL_VALUE,
DEFAULT_INTERVAL
);

if(value==previousValue){
AppLog.w(
"[INFO] [MainActivity] Interval input unchanged at "+
value
);
return;
}

prefs.edit().putInt(
KEY_INTERVAL_VALUE,
value
).apply();

AppLog.w(
"[INFO] [MainActivity] New interval typed and saved: "+
previousValue+
" -> "+
value+
" ("+
prefs.getString(KEY_INTERVAL_UNIT,"Mins")+
")"
);

scheduleTimeServiceRestart();
}
}
);

intervalInput.setOnFocusChangeListener(
new View.OnFocusChangeListener(){
@Override
public void onFocusChange(
View view,
boolean hasFocus
){

if(hasFocus){
return;
}

if(parsePositiveInt(intervalInput.getText().toString())>0){
return;
}

AppLog.w(
"[INFO] [MainActivity] Interval input left invalid on focus loss; restoring saved value "+
prefs().getInt(
KEY_INTERVAL_VALUE,
DEFAULT_INTERVAL
)
);

loadingSettings=true;

intervalInput.setText(
String.valueOf(
prefs().getInt(
KEY_INTERVAL_VALUE,
DEFAULT_INTERVAL
)
)
);

loadingSettings=false;
}
}
);
}

if(intervalUnitSpinner!=null){

intervalUnitSpinner.setOnItemSelectedListener(
new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(
AdapterView<?> parent,
View view,
int position,
long id
){

if(loadingSettings){
return;
}

SharedPreferences prefs=prefs();

if(
position==prefs.getInt(
KEY_INTERVAL_UNIT_INDEX,
0
)
){
return;
}

String unit=String.valueOf(
parent.getItemAtPosition(position)
);

prefs.edit()
.putInt(KEY_INTERVAL_UNIT_INDEX,position)
.putString(KEY_INTERVAL_UNIT,unit)
.apply();

AppLog.w(
"[INFO] [MainActivity] Announcement interval unit set to "+
unit
);

scheduleTimeServiceRestart();
}

@Override
public void onNothingSelected(
AdapterView<?> parent
){
}
}
);
}

if(ttsLanguageSpinner!=null){

ttsLanguageSpinner.setOnItemSelectedListener(
new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(
AdapterView<?> parent,
View view,
int position,
long id
){

if(loadingSettings){
return;
}

SharedPreferences prefs=prefs();

if(
position==prefs.getInt(
KEY_TTS_LANGUAGE_INDEX,
0
)
){
return;
}

String language=String.valueOf(
parent.getItemAtPosition(position)
);

prefs.edit()
.putInt(KEY_TTS_LANGUAGE_INDEX,position)
.putString(KEY_TTS_LANGUAGE,language)
.apply();

AppLog.w(
"[INFO] [MainActivity] TTS language set to "+
language
);

scheduleTimeServiceRestart();
}

@Override
public void onNothingSelected(
AdapterView<?> parent
){
}
}
);
}

if(volumeSeekBar!=null){

volumeSeekBar.setOnSeekBarChangeListener(
new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(
SeekBar seekBar,
int progress,
boolean fromUser
){

int volume=progress+MIN_VOLUME;

if(volumeText!=null){
volumeText.setText(volume+"%");
}

if(fromUser&&!loadingSettings){

prefs().edit().putInt(
KEY_ANNOUNCE_TIME_VOLUME,
volume
).apply();
}
}

@Override
public void onStartTrackingTouch(
SeekBar seekBar
){
}

@Override
public void onStopTrackingTouch(
SeekBar seekBar
){

AppLog.w(
"[INFO] [MainActivity] Announcement volume set to "+
(seekBar.getProgress()+MIN_VOLUME)+
"%"
);
}
}
);
}

if(randomVoiceLessSwitch!=null){

randomVoiceLessSwitch.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(
CompoundButton buttonView,
boolean isChecked
){

if(loadingSettings){
return;
}

prefs().edit().putBoolean(
KEY_ENABLE_RANDOM_VOICES,
isChecked
).apply();

AppLog.w(
"[INFO] [MainActivity] Random voices (less times) changed: "+
isChecked
);
}
}
);
}

if(randomVoiceEachIntervalSwitch!=null){

randomVoiceEachIntervalSwitch.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(
CompoundButton buttonView,
boolean isChecked
){

if(loadingSettings){
return;
}

prefs().edit().putBoolean(
KEY_COMPLETE_RANDOMIZATION,
isChecked
).apply();

AppLog.w(
"[INFO] [MainActivity] Complete randomization changed: "+
isChecked
);
}
}
);
}

if(testAnnouncementButton!=null){

testAnnouncementButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
AppLog.w("[INFO] [MainActivity] Test announcement button pressed");
setTestButtonBusy(true);
testTimeAnnouncement();
}
}
);

// Visible press feedback: the button shrinks slightly while it is held down
testAnnouncementButton.setOnTouchListener(
new View.OnTouchListener(){
@Override
public boolean onTouch(View view,android.view.MotionEvent event){
int action=event.getActionMasked();

if(action==android.view.MotionEvent.ACTION_DOWN){
view.animate().scaleX(0.88f).scaleY(0.88f).setDuration(70L).start();
}else if(action==android.view.MotionEvent.ACTION_UP||
action==android.view.MotionEvent.ACTION_CANCEL){
view.animate().scaleX(1f).scaleY(1f).setDuration(140L).start();
}

return false;
}
}
);
}

if(hideButton!=null){

hideButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
AppLog.w("[INFO] [MainActivity] Hide button pressed");
hideApplication();
}
}
);
}

if(exitButton!=null){

exitButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
AppLog.w("[INFO] [MainActivity] Exit button pressed");
exitApplication();
}
}
);
}
}

private int parsePositiveInt(String text){

try{

return Integer.parseInt(
text.trim()
);

}catch(Exception e){

return 0;
}
}

private boolean isServiceEnabled(int id){
return prefs().getBoolean(
SERVICE_KEYS[id],
true
);
}

private void updateEnabledLabel(
int id,
boolean enabled
){

if(enabledLabels[id]!=null){

enabledLabels[id].setText(
enabled?"Enabled":"Disabled"
);
}
}

private void startStatusTimer(){
statusHandler.removeCallbacks(statusRunnable);
statusHandler.post(statusRunnable);
}

private void refreshAllStatuses(){

for(int i=0;i<SERVICE_COUNT;i++){

int status=computeStatus(i);

if(
status==STATUS_DISABLED_RUNNING&&
i==SERVICE_NOTIFICATION&&
!serviceBusy[i]&&
!exiting
){
AppLog.w("[INFO] [MainActivity] Notification service is running while disabled; stopping it");
stopServiceById(i);
}

applyStatus(i,status);
}
}

private int computeStatus(int id){

if(!isServiceEnabled(id)){

if(id!=SERVICE_WIDGET&&isServiceActive(id)){
return STATUS_DISABLED_RUNNING;
}

return STATUS_DISABLED;
}

return isServiceActive(id)
?STATUS_RUNNING
:STATUS_NOT_RUNNING;
}

private boolean isServiceActive(int id){

switch(id){

case SERVICE_NOTIFICATION:
return isServiceRunning(BatteryForegroundService.class);

case SERVICE_TIME:
return isServiceRunning(TimeAnnouncerService.class);

case SERVICE_WIDGET:
return isServiceRunning(BatteryForegroundService.class)&&hasWidgetInstances();
}

return false;
}

private boolean hasWidgetInstances(){

try{

AppWidgetManager manager=AppWidgetManager.getInstance(this);

int[] ids=manager.getAppWidgetIds(
new ComponentName(
this,
BatteryMemoryWidgetProvider.class
)
);

return ids!=null&&ids.length>0;

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not check widget instances: "+
e.getMessage()
);

return false;
}
}

private void applyStatus(
int id,
int status
){

if(lastStatus[id]==status){
return;
}

lastStatus[id]=status;

TextView label=statusLabels[id];

if(label==null){
return;
}

String text;
int background;
int foreground;

if(status==STATUS_RUNNING){
text="Running";
background=0xFF123C30;
foreground=0xFF61E6A8;
}else if(status==STATUS_DISABLED_RUNNING){
text="Still Running";
background=0xFFB26A00;
foreground=0xFFFFF3E0;
}else if(status==STATUS_DISABLED){
text="Disabled";
background=0xFFD32F2F;
foreground=0xFFFFE6E6;
}else{
text="Not Running";
background=0xFF3C2212;
foreground=0xFFFFF3E0;
}

label.setText(text);
label.setTextColor(foreground);

Drawable drawable=label.getBackground();

if(drawable!=null){

drawable=drawable.mutate();

if(drawable instanceof GradientDrawable){
((GradientDrawable)drawable).setColor(background);
}
}
}

private void setBusy(
int id,
boolean busy
){

serviceBusy[id]=busy;

if(serviceSwitches[id]!=null){
serviceSwitches[id].setEnabled(!busy);
}
}

private void onServiceSwitchChanged(
int id,
boolean checked
){

prefs().edit().putBoolean(
SERVICE_KEYS[id],
checked
).apply();

updateEnabledLabel(id,checked);

AppLog.w(
"[INFO] [MainActivity] "+
SERVICE_NAMES[id]+
" switched "+
(checked?"on":"off")
);

if(id==SERVICE_NOTIFICATION){
syncHelperWithNotificationSwitch(checked);
}

if(
checked&&
id==SERVICE_WIDGET&&
!isServiceEnabled(SERVICE_NOTIFICATION)
){

AppLog.w("[INFO] [MainActivity] Widget service depends on the notification service; turning it on first");

Toast.makeText(
this,
"Turning on Battery & Memory Notification Service first; widget updates depend on it",
Toast.LENGTH_SHORT
).show();

prefs().edit().putBoolean(
KEY_NOTIFICATION_SERVICE_ENABLED,
true
).apply();

updateEnabledLabel(SERVICE_NOTIFICATION,true);

if(serviceSwitches[SERVICE_NOTIFICATION]!=null){

loadingSettings=true;
serviceSwitches[SERVICE_NOTIFICATION].setChecked(true);
loadingSettings=false;
}

if(hasNotificationPermission()){

if(!serviceBusy[SERVICE_NOTIFICATION]){

runServiceAction(
SERVICE_NOTIFICATION,
ACTION_START
);
}

}else{

requestNotificationPermission();
}
}

if(
checked&&
id==SERVICE_NOTIFICATION&&
!hasNotificationPermission()
){

requestNotificationPermission();
refreshAllStatuses();
return;
}

runServiceAction(
id,
checked?ACTION_START:ACTION_STOP
);
}

private void runServiceAction(
final int id,
final int action
){

actionGeneration[id]++;

final int generation=actionGeneration[id];

setBusy(id,true);

if(failsafeRunnables[id]!=null){
statusHandler.removeCallbacks(failsafeRunnables[id]);
}

final Runnable failsafe=new Runnable(){
@Override
public void run(){

if(generation!=actionGeneration[id]){
return;
}

AppLog.w(
"[ERROR] [MainActivity] Timeout while changing "+
SERVICE_NAMES[id]
);

setBusy(id,false);
refreshAllStatuses();
}
};

failsafeRunnables[id]=failsafe;

statusHandler.postDelayed(
failsafe,
SERVICE_ACTION_TIMEOUT
);

new Thread(
new Runnable(){
@Override
public void run(){

try{

if(action==ACTION_RESTART){

stopServiceById(id);

Thread.sleep(RESTART_PAUSE);

startServiceById(id);

}else if(action==ACTION_START){

startServiceById(id);

}else{

if(id==SERVICE_NOTIFICATION){
Thread.sleep(400);
}

stopServiceById(id);
}

}catch(InterruptedException e){

Thread.currentThread().interrupt();

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Service action failed for "+
SERVICE_NAMES[id]+
": "+
e.getMessage()
);
}

runOnUiThread(
new Runnable(){
@Override
public void run(){

if(generation!=actionGeneration[id]){
return;
}

statusHandler.removeCallbacks(failsafe);

setBusy(id,false);

if(!exiting&&!isFinishing()){
refreshAllStatuses();
}
}
}
);
}
}
).start();
}

private void scheduleTimeServiceRestart(){
statusHandler.removeCallbacks(restartTimeServiceRunnable);

statusHandler.postDelayed(
restartTimeServiceRunnable,
TIME_SERVICE_RESTART_DELAY
);
}

private void applyServicesFromPrefs(){

if(exiting){
return;
}

for(int i=0;i<SERVICE_COUNT;i++){

if(serviceBusy[i]){
continue;
}

if(isServiceEnabled(i)){

if(i==SERVICE_WIDGET||!isServiceActive(i)){
startServiceById(i);
}

}else{

if(i==SERVICE_WIDGET||isServiceActive(i)){
stopServiceById(i);
}
}
}

refreshAllStatuses();
}

private void startServiceById(int id){

if(exiting){
return;
}

try{

if(id==SERVICE_NOTIFICATION){

if(!hasNotificationPermission()){

AppLog.w("[INFO] [MainActivity] BatteryForegroundService not started; notification permission missing");

return;
}

Intent intent=new Intent(
MainActivity.this,
BatteryForegroundService.class
);

if(Build.VERSION.SDK_INT>=26){
startForegroundService(intent);
}else{
startService(intent);
}

AppLog.w("[INFO] [MainActivity] BatteryForegroundService start requested");

}else if(id==SERVICE_TIME){

startService(
new Intent(
MainActivity.this,
TimeAnnouncerService.class
)
);

AppLog.w("[INFO] [MainActivity] TimeAnnouncerService start requested");

}else if(id==SERVICE_WIDGET){

Intent startIntent=new Intent(
MainActivity.this,
BatteryMemoryWidgetProvider.class
);

startIntent.setAction(ACTION_START_WIDGET_UPDATES);

sendBroadcast(startIntent);

AppWidgetManager manager=AppWidgetManager.getInstance(this);

int[] ids=manager.getAppWidgetIds(
new ComponentName(
this,
BatteryMemoryWidgetProvider.class
)
);

if(ids!=null&&ids.length>0){

Intent updateIntent=new Intent(
MainActivity.this,
BatteryMemoryWidgetProvider.class
);

updateIntent.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE);
updateIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS,ids);

sendBroadcast(updateIntent);
}

AppLog.w("[INFO] [MainActivity] Widget updates start requested");
}

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not start "+
SERVICE_NAMES[id]+
": "+
e.getMessage()
);
}
}

private void stopServiceById(int id){

try{

if(id==SERVICE_NOTIFICATION){

stopService(
new Intent(
MainActivity.this,
BatteryForegroundService.class
)
);

AppLog.w("[INFO] [MainActivity] BatteryForegroundService stop requested");

}else if(id==SERVICE_TIME){

stopService(
new Intent(
MainActivity.this,
TimeAnnouncerService.class
)
);

AppLog.w("[INFO] [MainActivity] TimeAnnouncerService stop requested");

}else if(id==SERVICE_WIDGET){

Intent stopIntent=new Intent(
MainActivity.this,
BatteryMemoryWidgetProvider.class
);

stopIntent.setAction(ACTION_STOP_WIDGET_UPDATES);

sendBroadcast(stopIntent);

AppLog.w("[INFO] [MainActivity] Widget updates stop requested");
}

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not stop "+
SERVICE_NAMES[id]+
": "+
e.getMessage()
);
}
}

private void testTimeAnnouncement(){
AppLog.w("[INFO] [MainActivity] Testing time announcement");

int volume=DEFAULT_VOLUME;

if(volumeSeekBar!=null){
volume=volumeSeekBar.getProgress()+MIN_VOLUME;
}

prefs().edit().putInt(
KEY_ANNOUNCE_TIME_VOLUME,
volume
).commit();

AppLog.w(
"[INFO] [MainActivity] Test announcement volume: "+
volume+"%"
);

try{

Intent intent=new Intent(
MainActivity.this,
TimeAnnouncerService.class
);

intent.setAction(
TimeAnnouncerService.ACTION_TEST_ANNOUNCEMENT
);

startService(intent);

AppLog.w("[INFO] [MainActivity] Test announcement request sent");

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not test announcement: "+
e.getMessage()
);

Toast.makeText(
this,
"Could not test announcement: "+e.getMessage(),
Toast.LENGTH_LONG
).show();
}
}

private void hideApplication(){
AppLog.w("[INFO] [MainActivity] Hiding application");

moveTaskToBack(true);
finishAndRemoveTask();
}

private void exitApplication(){

if(exiting){
AppLog.w("[INFO] [MainActivity] Exit request ignored; already exiting");
return;
}

AppLog.w("[INFO] [MainActivity] Application exit started");

exiting=true;
AppShortcuts.setTerminated(this,true);
ClipboardCapture.detach();
rootSetupGeneration++;
rootSetupRunGeneration++;

java.lang.Process setupProcess=rootSetupProcess;

if(setupProcess!=null){

try{
setupProcess.destroy();
}catch(Exception ignored){}
}

rootHandler.removeCallbacksAndMessages(null);
statusHandler.removeCallbacksAndMessages(null);

for(int i=0;i<SERVICE_COUNT;i++){
stopServiceById(i);
}

// The floating multi-action button (sound is put back first) and the screen capture
AppShortcuts.stopFloatingServices(this);

moveTaskToBack(true);
finishAndRemoveTask();
finishAffinity();

new Handler(Looper.getMainLooper()).postDelayed(
new Runnable(){
@Override
public void run(){

boolean stillRunning=
isServiceRunning(BatteryForegroundService.class)||
isServiceRunning(TimeAnnouncerService.class);

if(stillRunning){
AppLog.w("[ERROR] [MainActivity] Services still running at exit; not killing process to avoid a sticky restart");
return;
}

AppLog.w("[INFO] [MainActivity] Killing application process");

android.os.Process.killProcess(
android.os.Process.myPid()
);
}
},
1000
);
}

private void updateRootLabel(
boolean enabled,
String rootStatus
){

if(rootAccessLabel==null){
return;
}

if(!enabled||rootStatus==null||rootStatus.length()==0){

rootAccessLabel.setText(
"Use Root Access to acquire Battery Decimal %..."
);

return;
}

rootAccessLabel.setText(
"Use Root Access to acquire Battery Decimal Percentage ("+
rootStatus+
")..."
);
}

private void checkRootAccess(){
final Switch rootSwitch=rootAccessSwitch;
final int generation=rootSetupGeneration;

AppLog.w("[INFO] [MainActivity] Checking root access");

new Thread(
new Runnable(){
@Override
public void run(){

String result;
StringBuilder out=new StringBuilder();

RootSession.forgetFailure();
int exitCode=RootSession.run("id",10000L,out);

if(exitCode==0&&out.indexOf("uid=0")>=0){
result="Root Access Enabled";
AppLog.w("[INFO] [MainActivity] Root access confirmed");
}else{
result="Root Access Denied";
AppLog.w("[ERROR] [MainActivity] Root access denied or unavailable; exit code="+exitCode);
}

final String rootResult=result;

runOnUiThread(
new Runnable(){
@Override
public void run(){

if(exiting||
isFinishing()||
isDestroyed()){
return;
}

if(generation!=rootSetupGeneration||
rootSwitch==null||
!rootSwitch.isChecked()){
return;
}

updateRootLabel(
true,
rootResult
);
}
}
);
}
}
).start();
}

private static final int PAGE_APP_SERVICES=0;
private static final int PAGE_WIDGET_SETTINGS=1;
private static final int PAGE_EXTENSIVE_SETTINGS=2;
private static final int PAGE_AUTOROTATE_HELPER=3;
private static final int PAGE_NOTIFICATION_HISTORY=4;
private static final int PAGE_FLOATING_BUTTON=5;
private static final int PAGE_CLIPBOARD_HISTORY=6;
private static final long PAGE_SLIDE_MS=300L;

// Same order as the overflow menu; swipes and slide directions follow this order
private static final int[] PAGE_ORDER=new int[]{
PAGE_APP_SERVICES,
PAGE_WIDGET_SETTINGS,
PAGE_AUTOROTATE_HELPER,
PAGE_NOTIFICATION_HISTORY,
PAGE_CLIPBOARD_HISTORY,
PAGE_FLOATING_BUTTON,
PAGE_EXTENSIVE_SETTINGS
};

private int pageOrderIndex(int page){
for(int i=0;i<PAGE_ORDER.length;i++){
if(PAGE_ORDER[i]==page){
return i;
}
}
return 0;
}

private android.view.GestureDetector swipeDetector;
private boolean swipeAllowed=false;

private boolean isSwipeIgnoredWidget(View view){
return view instanceof SeekBar
||view instanceof Spinner
||view instanceof Switch
||view instanceof EditText;
}

private boolean touchHitsIgnoredWidget(View view,float rawX,float rawY){

if(view==null||!view.isShown()){
return false;
}

if(isSwipeIgnoredWidget(view)){
int[] location=new int[2];
view.getLocationOnScreen(location);

return rawX>=location[0]
&&rawX<=location[0]+view.getWidth()
&&rawY>=location[1]
&&rawY<=location[1]+view.getHeight();
}

if(view instanceof ViewGroup){
ViewGroup group=(ViewGroup)view;

for(int i=0;i<group.getChildCount();i++){
if(touchHitsIgnoredWidget(group.getChildAt(i),rawX,rawY)){
return true;
}
}
}

return false;
}

private boolean isSwipeStartAllowed(float rawX,float rawY){

if(pageAnimating){
return false;
}

View container=findViewById(R.id.page_container);

if(container==null||!container.isShown()){
return false;
}

int[] location=new int[2];
container.getLocationOnScreen(location);

boolean insideContainer=rawX>=location[0]
&&rawX<=location[0]+container.getWidth()
&&rawY>=location[1]
&&rawY<=location[1]+container.getHeight();

if(!insideContainer){
return false;
}

// Sliders, switches, spinners and text fields keep their own horizontal drags
return !touchHitsIgnoredWidget(getPageView(currentPage),rawX,rawY);
}

private void setupSwipeNavigation(){

swipeDetector=new android.view.GestureDetector(
this,
new android.view.GestureDetector.SimpleOnGestureListener(){
@Override
public boolean onFling(
android.view.MotionEvent e1,
android.view.MotionEvent e2,
float velocityX,
float velocityY
){

if(e1==null||e2==null){
return false;
}

float dx=e2.getX()-e1.getX();
float dy=e2.getY()-e1.getY();

boolean farEnough=Math.abs(dx)>=dpToPx(80);
boolean mostlyHorizontal=Math.abs(dx)>Math.abs(dy)*1.6f;
boolean fastEnough=Math.abs(velocityX)>=dpToPx(250);

if(!(farEnough&&mostlyHorizontal&&fastEnough)){
return false;
}

// Swipe left = next page, swipe right = previous page.
// The last page wraps to the first one (and the first to the last).
int step=dx<0?1:-1;
int count=PAGE_ORDER.length;
int next=(pageOrderIndex(currentPage)+step+count)%count;

View focus=getCurrentFocus();

if(focus!=null){
hideKeyboard(focus);
}

showPage(PAGE_ORDER[next],step);
return true;
}
}
);
}

@Override
public boolean dispatchTouchEvent(android.view.MotionEvent event){

if(event.getActionMasked()==android.view.MotionEvent.ACTION_DOWN){
userTouchedSinceStart=true;
swipeAllowed=isSwipeStartAllowed(event.getRawX(),event.getRawY());
}

if(swipeAllowed&&swipeDetector!=null){
swipeDetector.onTouchEvent(event);
}

return super.dispatchTouchEvent(event);
}


private int currentPage=PAGE_APP_SERVICES;
private boolean pageAnimating=false;

private WidgetSettingsPage widgetSettingsPage;
private ExtraSettingsPage extraSettingsPage;
private NotificationHistoryPage notificationHistoryPage;
private ClipboardHistoryPage clipboardHistoryPage;
private FloatingButtonPage floatingButtonPage;

// Built the first time the page opens, so the app starts as fast as before
private void ensureClipboardHistoryPage(){
if(clipboardHistoryPage!=null){
return;
}

LinearLayout root=(LinearLayout)findViewById(R.id.page_clipboard_history);

if(root==null){
return;
}

try{
clipboardHistoryPage=new ClipboardHistoryPage(this,root);
}catch(Throwable t){
AppLog.w("[ERROR] [MainActivity] Clipboard History page failed to build: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

@Override
public void onWindowFocusChanged(boolean hasFocus){
super.onWindowFocusChanged(hasFocus);

if(clipboardHistoryPage!=null&&currentPage==PAGE_CLIPBOARD_HISTORY){
clipboardHistoryPage.onWindowFocus(hasFocus);
}
}

private void setupNotificationHistoryPage(){

LinearLayout list=(LinearLayout)findViewById(R.id.notification_history_list);

if(list==null){
return;
}

notificationHistoryPage=new NotificationHistoryPage(this,list);
}

private void setupExtraSettingsPage(){

LinearLayout list=(LinearLayout)findViewById(R.id.extra_settings_list);
LinearLayout actions=(LinearLayout)findViewById(R.id.extra_settings_actions);

if(list==null||actions==null){
return;
}

extraSettingsPage=new ExtraSettingsPage(this,list,actions);
}

// The % next to the volume slider is a link: tap it to type a volume instead of sliding
private void setupVolumeValueLink(){

if(volumeText==null){
return;
}

volumeText.setPaintFlags(
volumeText.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG
);

float d=getResources().getDisplayMetrics().density;

volumeText.setPadding(
0,
Math.round(6*d),
0,
Math.round(6*d)
);

volumeText.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showVolumeInputDialog();
}
});
}

private void showVolumeInputDialog(){

if(volumeSeekBar==null){
return;
}

final int min=MIN_VOLUME;
final int max=volumeSeekBar.getMax()+MIN_VOLUME;

float d=getResources().getDisplayMetrics().density;

final EditText input=new EditText(this);
input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});
input.setSingleLine(true);
input.setTextColor(0xFFFFFFFF);
input.setHint(min+" - "+max);
input.setHintTextColor(0xFF8FA7BA);
input.setText(String.valueOf(volumeSeekBar.getProgress()+MIN_VOLUME));
input.setSelection(input.getText().length());

LinearLayout box=new LinearLayout(this);
box.setPadding(Math.round(20*d),Math.round(8*d),Math.round(20*d),0);
box.addView(input,new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
));

final AlertDialog dialog=new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Announcement volume")
.setMessage("Enter a volume from "+min+" to "+max+" %")
.setView(box)
.setPositiveButton("OK",null)
.setNegativeButton("Cancel",null)
.create();

dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
dialog.show();

dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){

int volume;

try{
volume=Integer.parseInt(input.getText().toString().trim());
}catch(Exception e){
input.setError("Enter a number from "+min+" to "+max);
return;
}

if(volume<min||volume>max){
input.setError("Enter a number from "+min+" to "+max);
return;
}

volumeSeekBar.setProgress(volume-MIN_VOLUME);

if(volumeText!=null){
volumeText.setText(volume+"%");
}

// Typing is not a "from user" slider change, so it is saved here
prefs().edit().putInt(
KEY_ANNOUNCE_TIME_VOLUME,
volume
).apply();

AppLog.w(
"[INFO] [MainActivity] Announcement volume set to "+
volume+
"% (typed)"
);

dialog.dismiss();
}
});
}

private void setupWidgetSettingsPage(){

LinearLayout list=(LinearLayout)findViewById(R.id.card_widget_list);

if(list==null){
return;
}

widgetSettingsPage=new WidgetSettingsPage(this,list);
floatingButtonPage=new FloatingButtonPage(this);

// A launch from a widget (Open Widget Settings) is never changed by Remember Last Page / Page Position
boolean widgetLaunch=getIntent()!=null&&(getIntent().getIntExtra(WidgetConfigActivity.EXTRA_OPEN_WIDGET_ID,-1)!=-1||getIntent().getBooleanExtra(FloatingMuteService.EXTRA_OPEN_EM_SETTINGS,false)||getIntent().getBooleanExtra(ClipboardCapture.EXTRA_OPEN_CLIPBOARD,false));

handleWidgetIntent(getIntent());

attachLastPageScrollListener();
// Checks first whether the APK changed (root setup runs again if so); the last page is restored after that
startCheckIfAppModified(widgetLaunch);

// A few seconds later: are permissions missing for features that are on? (limited to a few times a week)
schedulePermissionReminder();
}

// ===================== Check if the app was modified (APK update) =====================

// Live report of the root setup for the "APP APK UPDATE DETECTED!" dialog
private interface RootSetupListener{
void onStatus(String label,boolean ok,String note);
// How many steps the root setup has (for the progress bar)
void onTotal(int total);
// completed = the root shell ran to the end (false: no root, an error or a time-out)
void onFinished(boolean hadError,boolean completed);
}

private static final String APP_CHECK_PREFS="app_integrity_prefs";
private static final int UPDATE_OK_COLOR=0xFF6BE675;
private static final int UPDATE_ERR_COLOR=0xFFFF6B6B;

private final Handler appCheckHandler=new Handler(Looper.getMainLooper());
private volatile RootSetupListener startupRootListener=null;
private AlertDialog appUpdateDialog=null;
private boolean startupRestoreDone=false;

// The check runs once per start of the app (not again when the screen is only recreated)
private static boolean appCheckDoneThisProcess=false;

private static class AppFingerprint{
String md5="unknown";
long size=0L;
int versionCode=0;
String versionName="";
long lastUpdate=0L;
long firstInstall=0L;
}

// Restores the last page, once, after the check (and its dialog) is over
private void restoreAfterCheck(boolean widgetLaunch){
if(startupRestoreDone){
return;
}

startupRestoreDone=true;
restorePending=false;
refreshPermissionRowsAfterSetup();
restoreLastPageIfEnabled(widgetLaunch);
}

private void refreshPermissionRowsAfterSetup(){
if(exiting||isFinishing()||isDestroyed()){
return;
}

try{
refreshAutoRotatePermissions();
refreshTouchDetectRow();
}catch(Exception ignored){}
}

private void startCheckIfAppModified(final boolean widgetLaunch){
ExtraSettings.init(this);

boolean forcedRestore=getSharedPreferences(LAST_PAGE_PREFS,MODE_PRIVATE).getBoolean("force_restore",false);

// Nothing saved yet = the check has never run: it runs once even while the checkbox is off
boolean neverChecked=!getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE).contains("apk_md5");

if(forcedRestore||appCheckDoneThisProcess||(!neverChecked&&!ExtraSettings.getBool(ExtraSettings.CHECK_MODIFIED_ENABLED))){
restoreAfterCheck(widgetLaunch);
return;
}

// Until the restore has run, the saved place must not be overwritten by the start page
if(!widgetLaunch&&rememberEnabled()){
restorePending=true;
}

appCheckHandler.postDelayed(new Runnable(){
@Override
public void run(){
if(exiting||isFinishing()){
return;
}

beginAppModifiedCheck(widgetLaunch);
}
},ExtraSettings.getInt(ExtraSettings.CHECK_MODIFIED_DELAY_MS));
}

// The two ways of the start-up check, started by hand with the buttons under "Check if App has been Modified on StartUp"
// (Extended App Settings). Nothing is saved or counted: only the dialogs come up.

/** Normal method (no root): the permissions that are missing are granted one by one. */
public void initiateNormalUpdateMethod(){
if(exiting||isFinishing()||isDestroyed()){
return;
}

if(appUpdateDialog!=null&&appUpdateDialog.isShowing()){
return;
}

AppLog.w("[INFO] [MainActivity] App check: the normal method (permissions one by one) was started by hand");
captureUpdateVersionsFromPackage();
showPermissionWizardDialog(buildPermSteps(),false,false);
}

/** Root method: the root setup runs like after an update (when root answers). */
public void initiateRootUpdateMethod(){
if(exiting||isFinishing()||isDestroyed()){
return;
}

if(rootSetupRunning||(appUpdateDialog!=null&&appUpdateDialog.isShowing())){
CustomToast.show(this,"The root setup is already running");
return;
}

CustomToast.show(this,"Asking for Root Access...");
AppLog.w("[INFO] [MainActivity] App check: the root method was started by hand");

new Thread(new Runnable(){
@Override
public void run(){
final boolean rootOk=probeRootAvailable();
final AppFingerprint now=rootOk?computeAppFingerprint():null;

runOnUiThread(new Runnable(){
@Override
public void run(){
if(exiting||isFinishing()||isDestroyed()){
return;
}

if(!rootOk||now==null){
CustomToast.show(MainActivity.this,"Root Access is not available");
return;
}

if(rootSetupRunning){
CustomToast.show(MainActivity.this,"The root setup is already running");
return;
}

getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE).edit().putBoolean("root_available",true).commit();

// Started by hand: the APK did not change, so the modified count stays as it is
rerunWithoutCount=true;
showAppUpdateDialog(now,false);
}
});
}
}).start();
}

private void beginAppModifiedCheck(final boolean widgetLaunch){
new Thread(new Runnable(){
@Override
public void run(){
final AppFingerprint now=computeAppFingerprint();
String found=compareAppFingerprint(now);

// Only a modified app needs root; the Root Access switch (for the manual root setup) is not used here.
// An app that is not modified is checked for root too when the last run was without root: if root answers now,
// the setup runs again (it could not do everything before).
SharedPreferences checkPrefs=getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE);
boolean rootNow=false;
boolean rerunForRoot=false;

if(found!=null){
rootNow=probeRootAvailable();
}else if(checkPrefs.contains("root_setup_done")&&!checkPrefs.getBoolean("root_setup_done",true)){
rootNow=probeRootAvailable();

if(rootNow){
found="root is available now and the last run was without root";
rerunForRoot=true;
}
}

final String reason=found;
final boolean rootAvailable=rootNow;
final boolean rootRerun=rerunForRoot;

if(reason!=null){
getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE).edit().putBoolean("root_available",rootAvailable).commit();
}

runOnUiThread(new Runnable(){
@Override
public void run(){
appCheckDoneThisProcess=true;

if(exiting||isFinishing()||isDestroyed()){
return;
}

if(reason==null){
AppLog.w("[INFO] [MainActivity] App check: not modified (md5 "+now.md5+", version "+now.versionName+"/"+now.versionCode+")");

// Denied permissions of features that are on (Usage access and Accessibility of the Auto-Rotate Helper too) are
// reminded of by the start-up reminder, 5 seconds after the start
restoreAfterCheck(widgetLaunch);
return;
}

AppLog.w("[INFO] [MainActivity] App check: MODIFIED - "+reason);
captureUpdateVersions(now.versionName,now.versionCode);

if(rootSetupRunning){
AppLog.w("[INFO] [MainActivity] App check: root setup not run (already running)");
saveAppFingerprint(now);
restoreAfterCheck(widgetLaunch);
return;
}

if(rootAvailable){
// A re-run only because root is back does not count as a modification of the APK
rerunWithoutCount=rootRerun;
showAppUpdateDialog(now,widgetLaunch);
return;
}

// No root: the permissions that are missing are granted one by one by the user
AppLog.w("[INFO] [MainActivity] App check: Root Access is not available, checking the permissions without it");

boolean anyMissing=false;
java.util.ArrayList<PermStep> steps=buildPermSteps();

for(int i=0;i<steps.size();i++){
if(!steps.get(i).granted()){
anyMissing=true;
break;
}
}

saveAppFingerprint(now);

// Done without root: the next start with root runs the setup again
setRootSetupDone(false);

if(!anyMissing){
AppLog.w("[INFO] [MainActivity] App check: every permission is granted, no dialog");
restoreAfterCheck(widgetLaunch);
return;
}

showPermissionWizardDialog(steps,widgetLaunch,false);
}
});
}
}).start();
}

// Asks su for its id; gives up after 6 seconds (the root approval question can wait for the user)
private boolean probeRootAvailable(){
StringBuilder out=new StringBuilder();
RootSession.forgetFailure();
return RootSession.run("id",6000L,out)==0&&out.indexOf("uid=0")>=0;
}

// What identifies this build: the md5 of the running APK (and any split APKs) plus what Android knows about the install
private AppFingerprint computeAppFingerprint(){
AppFingerprint f=new AppFingerprint();

try{
java.util.ArrayList<String> paths=new java.util.ArrayList<String>();
paths.add(getPackageCodePath());

String[] splits=getApplicationInfo().splitSourceDirs;

if(splits!=null){
for(int i=0;i<splits.length;i++){
paths.add(splits[i]);
}
}

MessageDigest digest=MessageDigest.getInstance("MD5");
byte[] buffer=new byte[64*1024];

for(int i=0;i<paths.size();i++){
FileInputStream in=new FileInputStream(paths.get(i));

try{
int n;

while((n=in.read(buffer))>0){
digest.update(buffer,0,n);
f.size+=n;
}
}finally{
try{
in.close();
}catch(Exception ignored){}
}
}

byte[] bytes=digest.digest();
StringBuilder hex=new StringBuilder();

for(int i=0;i<bytes.length;i++){
hex.append(String.format(java.util.Locale.US,"%02x",bytes[i]&0xFF));
}

f.md5=hex.toString();
}catch(Exception e){
AppLog.w("[WARN] [MainActivity] App check: could not read the APK: "+e.getClass().getSimpleName()+"...");
}

try{
android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
f.versionCode=info.versionCode;
f.versionName=info.versionName==null?"":info.versionName;
f.lastUpdate=info.lastUpdateTime;
f.firstInstall=info.firstInstallTime;
}catch(Exception e){
AppLog.w("[WARN] [MainActivity] App check: could not read the package info: "+e.getClass().getSimpleName()+"...");
}

return f;
}

// null = same build as the one saved at the last check; otherwise the reason it counts as modified.
// Nothing saved yet (the first start with this feature) counts as modified.
private String compareAppFingerprint(AppFingerprint now){
SharedPreferences saved=getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE);

if(!saved.contains("apk_md5")){
return "no saved fingerprint yet (first check)";
}

boolean md5Known=!"unknown".equals(now.md5)&&!"unknown".equals(saved.getString("apk_md5","unknown"));

if(md5Known&&!now.md5.equals(saved.getString("apk_md5",""))){
return "APK changed (md5 "+saved.getString("apk_md5","?")+" -> "+now.md5+")";
}

if(now.versionCode!=saved.getInt("version_code",-1)){
return "version code changed ("+saved.getInt("version_code",-1)+" -> "+now.versionCode+")";
}

if(now.lastUpdate!=saved.getLong("last_update_time",-1L)){
return "app was updated or reinstalled (install time changed)";
}

if(now.firstInstall!=saved.getLong("first_install_time",-1L)){
return "app was installed again (first install time changed)";
}

return null;
}

// True while the next run was started only because root is back (the APK itself did not change)
private boolean rerunWithoutCount=false;

// Whether the last setup was done with root; false = the next start with root runs it again
private void setRootSetupDone(boolean done){
getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE).edit().putBoolean("root_setup_done",done).commit();
}

private void saveAppFingerprint(AppFingerprint f){
SharedPreferences saved=getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE);

// How many times the APK was found modified or updated (the very first check only starts the count)
int modifiedCount=saved.contains("apk_md5")?saved.getInt("modified_count",0)+(rerunWithoutCount?0:1):0;
rerunWithoutCount=false;

saved
.edit()
.putInt("modified_count",modifiedCount)
.putLong("last_modified_detected_at",System.currentTimeMillis())
.putString("apk_md5",f.md5)
.putLong("apk_size",f.size)
.putInt("version_code",f.versionCode)
.putString("version_name",f.versionName)
.putLong("last_update_time",f.lastUpdate)
.putLong("first_install_time",f.firstInstall)
.commit();

AppLog.w("[INFO] [MainActivity] App check: fingerprint saved (md5 "+f.md5+", modified "+modifiedCount+" times)");
}

// ===================== Update dialog without root: the permissions are granted one by one =====================

private static final int REQUEST_PERM_WIZARD=7731;
private Runnable permWizardRefresh=null;

private abstract class PermStep{
final String label;

PermStep(String label){
this.label=label;
}

abstract boolean granted();
abstract void request();
}

private void openSettingsScreen(Intent intent){
try{
startActivity(intent);
}catch(Exception e){
try{
startActivity(new Intent(Settings.ACTION_SETTINGS));
}catch(Exception e2){
Toast.makeText(MainActivity.this,"Could not open settings",Toast.LENGTH_SHORT).show();
}
}
}

private Intent packageIntent(String action){
return new Intent(action,Uri.parse("package:"+getPackageName()));
}

private boolean isAccessibilityComponentEnabled(ComponentName component){
try{
String enabled=Settings.Secure.getString(getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

if(enabled==null||enabled.length()==0){
return false;
}

String full=component.flattenToString();
String shortName=component.flattenToShortString();

for(String part:enabled.split(":")){
if(part.equalsIgnoreCase(full)||part.equalsIgnoreCase(shortName)){
return true;
}
}
}catch(Throwable ignored){}

return false;
}

private boolean canScheduleExactAlarmsSafe(){
if(Build.VERSION.SDK_INT<31){
return true;
}

try{
android.app.AlarmManager alarm=(android.app.AlarmManager)getSystemService(Context.ALARM_SERVICE);
return alarm==null||((Boolean)android.app.AlarmManager.class.getMethod("canScheduleExactAlarms").invoke(alarm)).booleanValue();
}catch(Throwable t){
return true;
}
}

private boolean hasRuntimePermission(String permission){
return Build.VERSION.SDK_INT<23||checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED;
}

// The permissions the app needs that Android lets the user grant without root, in the order they are asked for
private java.util.ArrayList<PermStep> buildPermSteps(){
java.util.ArrayList<PermStep> list=new java.util.ArrayList<PermStep>();

list.add(new PermStep("App Notifications"){
@Override
boolean granted(){
android.app.NotificationManager nm=(android.app.NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
return hasNotificationPermission()&&(nm==null||nm.areNotificationsEnabled());
}

@Override
void request(){
if(Build.VERSION.SDK_INT>=33&&!hasNotificationPermission()){
requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},REQUEST_PERM_WIZARD);
}else{
Intent i=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
i.putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
openSettingsScreen(i);
}
}
});

list.add(new PermStep("Display over other apps"){
@Override
boolean granted(){
return Build.VERSION.SDK_INT<23||Settings.canDrawOverlays(MainActivity.this);
}

@Override
void request(){
openSettingsScreen(packageIntent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
}
});

list.add(new PermStep("Do Not Disturb access"){
@Override
boolean granted(){
android.app.NotificationManager nm=(android.app.NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);
return Build.VERSION.SDK_INT<23||(nm!=null&&nm.isNotificationPolicyAccessGranted());
}

@Override
void request(){
openSettingsScreen(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
}
});

list.add(new PermStep("Write Settings"){
@Override
boolean granted(){
return hasWriteSettingsPermission();
}

@Override
void request(){
openSettingsScreen(packageIntent(Settings.ACTION_MANAGE_WRITE_SETTINGS));
}
});

list.add(new PermStep("Usage Access"){
@Override
boolean granted(){
return hasUsageAccessPermission();
}

@Override
void request(){
openSettingsScreen(packageIntent(Settings.ACTION_USAGE_ACCESS_SETTINGS));
}
});

list.add(new PermStep("Touch & App Detector (Accessibility)"){
@Override
boolean granted(){
return TouchAppDetectService.isEnabled(MainActivity.this);
}

@Override
void request(){
openSettingsScreen(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
}
});

list.add(new PermStep("Copy Screen Text (Accessibility)"){
@Override
boolean granted(){
return isAccessibilityComponentEnabled(new ComponentName(MainActivity.this,ScreenTextService.class));
}

@Override
void request(){
openSettingsScreen(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
}
});

list.add(new PermStep("Exact Alarm Permissions"){
@Override
boolean granted(){
return canScheduleExactAlarmsSafe();
}

@Override
void request(){
openSettingsScreen(packageIntent("android.settings.REQUEST_SCHEDULE_EXACT_ALARM"));
}
});

list.add(new PermStep("All Files Permissions"){
@Override
boolean granted(){
return hasScreenshotStoragePermission();
}

@Override
void request(){
if(Build.VERSION.SDK_INT>=30){
openSettingsScreen(packageIntent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION));
}else{
requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},REQUEST_PERM_WIZARD);
}
}
});

list.add(new PermStep("Location Permissions"){
@Override
boolean granted(){
return hasRuntimePermission("android.permission.ACCESS_FINE_LOCATION");
}

@Override
void request(){
requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION","android.permission.ACCESS_COARSE_LOCATION"},REQUEST_PERM_WIZARD);
}
});

list.add(new PermStep("Background Location"){
@Override
boolean granted(){
return Build.VERSION.SDK_INT<29||hasRuntimePermission("android.permission.ACCESS_BACKGROUND_LOCATION");
}

@Override
void request(){
if(!hasRuntimePermission("android.permission.ACCESS_FINE_LOCATION")){
requestPermissions(new String[]{"android.permission.ACCESS_FINE_LOCATION","android.permission.ACCESS_COARSE_LOCATION"},REQUEST_PERM_WIZARD);
}else if(Build.VERSION.SDK_INT>=30){
// "Allow all the time" is only offered in the app's own permission screen
openSettingsScreen(packageIntent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
}else{
requestPermissions(new String[]{"android.permission.ACCESS_BACKGROUND_LOCATION"},REQUEST_PERM_WIZARD);
}
}
});

list.add(new PermStep("Battery whitelist"){
@Override
boolean granted(){
return isBatteryOptimizationDisabled();
}

@Override
void request(){
openBatteryOptimizationFromHelperPage();
}
});

return list;
}

// ===================== Permission reminder at start-up =====================
// 5 seconds after the app starts, a check looks for permissions that are denied while the feature that needs them is on. If one is,
// a dialog of the APP APK UPDATE DETECTED! kind opens: the first run of a day shows the permissions one by one (no root), the second
// run of that day asks su and, when it is granted, shows the root dialog instead. The check itself only runs on a few starts:
// at most REMIND_RUNS_PER_DAY times a day, on at most REMIND_DAYS_PER_WEEK different days in any 7 days.
// Extra App Settings > "Check for Denied Permissions on StartUp" switches it off (default on).

private static final long REMIND_DELAY_MS=5000L;
private static final int REMIND_RUNS_PER_DAY=2;
private static final int REMIND_DAYS_PER_WEEK=2;
private int remindRetries=0;

private final Runnable permissionReminderRunnable=new Runnable(){
@Override
public void run(){
runPermissionReminder();
}
};

private void schedulePermissionReminder(){
appCheckHandler.postDelayed(permissionReminderRunnable,REMIND_DELAY_MS);
}

// Which permission steps (by name) the features that are switched on need
private java.util.HashSet<String> neededPermissionLabels(){
java.util.HashSet<String> need=new java.util.HashSet<String>();

try{
// The notification, widget and time services (and Clipboard History, which runs inside the notification service)
if(isServiceEnabled(SERVICE_NOTIFICATION)||isServiceEnabled(SERVICE_WIDGET)||isServiceEnabled(SERVICE_TIME)){
need.add("App Notifications");
need.add("Battery whitelist");
}

if(isServiceEnabled(SERVICE_TIME)){
need.add("Exact Alarm Permissions");
}

// The floating buttons that are drawn over other apps
if(FloatingMuteService.isEnabledInPrefs(this)||ClipboardPrefs.getBool(this,ClipboardPrefs.OVERLAY_ENABLED)){
need.add("Display over other apps");
}

// The Auto-Rotate Helper must see which app is in front, and (without the root method) change the rotation setting
if(helperPrefs().getBoolean(KEY_AUTOROTATE_ENABLED,false)){
need.add("Usage Access");
need.add("Touch & App Detector (Accessibility)");

ExtraSettings.init(this);

if(!ExtraSettings.getBool(ExtraSettings.UNSET_ALT_FORCE_ORIENT)){
need.add("Write Settings");
}
}
}catch(Throwable t){
AppLog.w("[WARN] [MainActivity] Permission reminder: could not read the settings: "+t);
}

return need;
}

// A start counts as one run of the day; returns which run of the day this is (1, 2) or 0 when this start may not run the check
private int takePermissionReminderSlot(){
SharedPreferences saved=getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE);

long now=System.currentTimeMillis();
long today=(now+java.util.TimeZone.getDefault().getOffset(now))/86400000L;

java.util.TreeSet<Long> days=new java.util.TreeSet<Long>();

for(String part:saved.getString("remind_days","").split(",")){
try{
long day=Long.parseLong(part.trim());

// Only the last 7 days (today and the 6 before) count
if(today-day<7&&day<=today){
days.add(Long.valueOf(day));
}
}catch(NumberFormatException ignored){
}
}

int runsToday=saved.getLong("remind_runs_day",-1L)==today?saved.getInt("remind_runs",0):0;

if(days.contains(Long.valueOf(today))){
if(runsToday>=REMIND_RUNS_PER_DAY){
return 0;
}
}else{
if(days.size()>=REMIND_DAYS_PER_WEEK){
return 0;
}

days.add(Long.valueOf(today));
runsToday=0;
}

StringBuilder joined=new StringBuilder();

for(Long day:days){
if(joined.length()>0){
joined.append(',');
}
joined.append(day.longValue());
}

saved.edit()
.putString("remind_days",joined.toString())
.putLong("remind_runs_day",today)
.putInt("remind_runs",runsToday+1)
.commit();

return runsToday+1;
}

private void runPermissionReminder(){
if(exiting||isFinishing()||isDestroyed()){
return;
}

ExtraSettings.init(this);

if(!ExtraSettings.getBool(ExtraSettings.PERM_REMINDER_ENABLED)){
return;
}

// The APK check (or another dialog) is still busy: try again in a moment, without using up a run
if(!appCheckDoneThisProcess||(appUpdateDialog!=null&&appUpdateDialog.isShowing())){
if(remindRetries<5){
remindRetries++;
appCheckHandler.postDelayed(permissionReminderRunnable,2000L);
}
return;
}

if(!hasWindowFocus()){
return;
}

final int run=takePermissionReminderSlot();

if(run<=0){
AppLog.w("[INFO] [MainActivity] Permission reminder: not today (limit reached)");
return;
}

java.util.HashSet<String> need=neededPermissionLabels();
final java.util.ArrayList<PermStep> steps=new java.util.ArrayList<PermStep>();
boolean anyMissing=false;

for(PermStep step:buildPermSteps()){
if(need.contains(step.label)){
steps.add(step);

if(!step.granted()){
anyMissing=true;
}
}
}

if(!anyMissing){
AppLog.w("[INFO] [MainActivity] Permission reminder: nothing missing for the features that are on");
return;
}

final String intro="Some features that are switched on are missing permissions. Grant them one by one:";

if(run<2){
AppLog.w("[INFO] [MainActivity] Permission reminder (run "+run+"): a permission is denied for a feature that is on, showing the permissions dialog");
showPermissionWizardDialog(steps,false,true,intro);
return;
}

// Second run of the day: if su is granted the root dialog sets everything up; without root the permissions dialog is shown as before
AppLog.w("[INFO] [MainActivity] Permission reminder (run "+run+"): a permission is denied for a feature that is on, checking su");

new Thread(new Runnable(){
@Override
public void run(){
final boolean root=probeRootAvailable();
final AppFingerprint fingerprint=root?computeAppFingerprint():null;

runOnUiThread(new Runnable(){
@Override
public void run(){
if(exiting||isFinishing()||isDestroyed()||(appUpdateDialog!=null&&appUpdateDialog.isShowing())){
return;
}

if(root&&fingerprint!=null&&!rootSetupRunning){
AppLog.w("[INFO] [MainActivity] Permission reminder: su is granted, showing the root dialog");
// The APK itself did not change: this run does not count as a modification
rerunWithoutCount=true;
showAppUpdateDialog(fingerprint,false);
}else{
AppLog.w("[INFO] [MainActivity] Permission reminder: su is not available, showing the permissions dialog");
showPermissionWizardDialog(steps,false,true,intro);
}
}
});
}
}).start();
}

// The APP APK UPDATE DETECTED! dialogs are built from fixed dp sizes. On a screen that is narrower or wider (in dp) than the
// baseline screen (Extended App Settings > baseline screen width; width in dp already includes the screen's DPI / Display size)
// they would look bigger or smaller than they should, so the sizes follow the same factor as the text: width / baseline,
// between 90% and 115%. Off together with "Keep text size independent of Android font size".
private float dialogScale(){
try{
ExtraSettings.init(this);

if(!ExtraSettings.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)){
return 1f;
}

return TextScale.scaleFor(TextScale.smallestWidthDp(this),ExtraSettings.getInt(ExtraSettings.UI_BASE_WIDTH_DP));
}catch(Throwable t){
return 1f;
}
}

private int dlgPx(int dp){
return Math.round(dpToPx(dp)*dialogScale());
}

// ----- Version lines at the top of the status box of the APP APK UPDATE DETECTED! dialogs -----
// Previous Version (the version the last check saw), New Version (the installed one) and Status: Upgrade (higher version code,
// green), Downgrade (lower) or Update (the same version again, e.g. a rebuild; both red)
private String updPrevName="";
private int updPrevCode=-1;
private String updNewName="";
private int updNewCode=-1;
private boolean updInfoReady=false;

private static final int UPDATE_PREV_COLOR=0xFFFF6B6B;
private static final int UPDATE_NEW_COLOR=0xFF17B8E6;
private static final String UPDATE_DIVIDER="//////";

// Call before the new fingerprint is saved: the saved one is still the previous build
private void captureUpdateVersions(String newName,int newCode){
SharedPreferences saved=getSharedPreferences(APP_CHECK_PREFS,MODE_PRIVATE);

updPrevName=saved.getString("version_name","");
updPrevCode=saved.getInt("version_code",-1);
updNewName=newName==null?"":newName;
updNewCode=newCode;
updInfoReady=true;
}

private void captureUpdateVersionsFromPackage(){
String name="";
int code=0;

try{
android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
name=info.versionName==null?"":info.versionName;
code=info.versionCode;
}catch(Exception ignored){
}

captureUpdateVersions(name,code);
}

private void appendColored(android.text.SpannableStringBuilder out,String text,int color){
int start=out.length();

out.append(text);
out.setSpan(new android.text.style.ForegroundColorSpan(color),start,out.length(),android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
}

// Labels and the full stops keep the normal text color; only the version and the status word are colored
private void appendUpdateHeader(android.text.SpannableStringBuilder out){
if(!updInfoReady){
return;
}

String prev=updPrevName.length()>0?updPrevName:(updPrevCode>=0?"code "+updPrevCode:"unknown");
String now=updNewName.length()>0?updNewName:"code "+updNewCode;

String status;
int statusColor;

if(updPrevCode>=0&&updNewCode>updPrevCode){
status="Upgrade";
statusColor=UPDATE_OK_COLOR;
}else if(updPrevCode>=0&&updNewCode<updPrevCode){
status="Downgrade";
statusColor=UPDATE_ERR_COLOR;
}else{
status="Update";
statusColor=UPDATE_ERR_COLOR;
}

out.append("Previous Version: ");
appendColored(out,prev,UPDATE_PREV_COLOR);
out.append(".\n");

out.append("New Version: ");
appendColored(out,now,UPDATE_NEW_COLOR);
out.append(".\n");

out.append("Status: ");
appendColored(out,status,statusColor);
out.append(".\n");

out.append(UPDATE_DIVIDER+"\n");
}

private void showPermissionWizardDialog(final java.util.ArrayList<PermStep> steps,final boolean widgetLaunch,final boolean reminder){
showPermissionWizardDialog(steps,widgetLaunch,reminder,null);
}

private void showPermissionWizardDialog(final java.util.ArrayList<PermStep> steps,final boolean widgetLaunch,final boolean reminder,final String introText){
final AlertDialog dialog=new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK).create();
appUpdateDialog=dialog;

TextView title=new TextView(this);
title.setText("APP APK UPDATE DETECTED!");
title.setTextSize(TypedValue.COMPLEX_UNIT_SP,14f);
title.setTypeface(Typeface.DEFAULT_BOLD);

final TextView flashTitle=title;
final Runnable flash=new Runnable(){
private boolean bright=false;

@Override
public void run(){
bright=!bright;
flashTitle.setTextColor(bright?0xFFFF9800:0x55FF9800);
appCheckHandler.postDelayed(this,300);
}
};
title.setTextColor(0xFFFF9800);
appCheckHandler.postDelayed(flash,300);

TextView closeBox=new TextView(this);
// Hollow box: no fill, the same dotted border as the dialog itself, with a green x
closeBox.setText("\u00D7");
closeBox.setTextColor(UPDATE_OK_COLOR);
closeBox.setTextSize(TypedValue.COMPLEX_UNIT_SP,20f);
closeBox.setTypeface(Typeface.DEFAULT_BOLD);
closeBox.setGravity(Gravity.CENTER);
closeBox.setPadding(0,0,0,dlgPx(2));

GradientDrawable closeBg=new GradientDrawable();
closeBg.setColor(0x00000000);
closeBg.setCornerRadius(0f);
closeBg.setStroke(dlgPx(1),ABOUT_BORDER_BLUE);
closeBox.setBackgroundDrawable(closeBg);
closeBox.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){
dialog.dismiss();
}
});

LinearLayout titleRow=new LinearLayout(this);
titleRow.setOrientation(LinearLayout.HORIZONTAL);
titleRow.setGravity(Gravity.CENTER_VERTICAL);
titleRow.setPadding(dlgPx(18),dlgPx(10),dlgPx(14),dlgPx(4));
titleRow.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
titleRow.addView(closeBox,new LinearLayout.LayoutParams(dlgPx(30),dlgPx(30)));

TextView intro=new TextView(this);
intro.setText(introText!=null?introText:(reminder
?"The Auto-Rotate Helper is on but needs Usage access or Accessibility to see which app is in front. Grant the missing permissions one by one:"
:"Root Access is not available. Grant the missing permissions one by one:"));
intro.setTextColor(0xFFE0E0E0);
intro.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
intro.setPadding(dlgPx(18),dlgPx(2),dlgPx(18),dlgPx(6));

final TextView statusView=new TextView(this);
statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP,12f);
statusView.setLineSpacing(0f,1.08f);
statusView.setPadding(dlgPx(8),dlgPx(6),dlgPx(8),dlgPx(6));
statusView.setTextColor(0xFFE0E0E0);

final android.widget.ScrollView statusScroll=new android.widget.ScrollView(this);
statusScroll.setVerticalScrollBarEnabled(true);
statusScroll.setScrollbarFadingEnabled(false);
statusScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
statusScroll.addView(statusView);

final GradientDrawable barFill=new GradientDrawable();
barFill.setColor(ABOUT_CYAN);

GradientDrawable barTrack=new GradientDrawable();
barTrack.setColor(0x22FFFFFF);

android.graphics.drawable.LayerDrawable barLayers=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
barTrack,
new android.graphics.drawable.ClipDrawable(barFill,Gravity.LEFT,android.graphics.drawable.ClipDrawable.HORIZONTAL)
});
barLayers.setId(0,android.R.id.background);
barLayers.setId(1,android.R.id.progress);

final android.widget.ProgressBar progressBar=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
progressBar.setIndeterminate(false);
progressBar.setMax(1000);
progressBar.setProgress(0);
progressBar.setProgressDrawable(barLayers);

GradientDrawable boxBorder=new GradientDrawable();
boxBorder.setColor(0x33000000);
boxBorder.setCornerRadius(dlgPx(3));
boxBorder.setStroke(dlgPx(1),0x66E0E0E0);

LinearLayout statusBox=new LinearLayout(this);
statusBox.setOrientation(LinearLayout.VERTICAL);
statusBox.setBackgroundDrawable(boxBorder);
statusBox.addView(statusScroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
statusBox.addView(progressBar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dlgPx(3)));

// The buttons: grant the next missing permission, or skip it
final Button grantButton=new Button(this);
grantButton.setAllCaps(false);
grantButton.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);
grantButton.setTextColor(0xFF001018);

GradientDrawable grantBg=new GradientDrawable();
grantBg.setColor(ABOUT_CYAN);
grantBg.setCornerRadius(dlgPx(3));
grantButton.setBackgroundDrawable(grantBg);

final Button skipButton=new Button(this);
skipButton.setAllCaps(false);
skipButton.setText("Skip");
skipButton.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);
skipButton.setTextColor(0xFFE0E0E0);

GradientDrawable skipBg=new GradientDrawable();
skipBg.setColor(0x00000000);
skipBg.setCornerRadius(dlgPx(3));
skipBg.setStroke(dlgPx(1),0x66E0E0E0);
skipButton.setBackgroundDrawable(skipBg);

LinearLayout buttonRow=new LinearLayout(this);
buttonRow.setOrientation(LinearLayout.HORIZONTAL);
buttonRow.setGravity(Gravity.CENTER_VERTICAL);

// The grant button grows with its text (a long permission name wraps to a second line); Skip is as tall as the row
grantButton.setMinHeight(dlgPx(44));
grantButton.setMinimumHeight(dlgPx(44));
grantButton.setPadding(dlgPx(10),dlgPx(8),dlgPx(10),dlgPx(8));
skipButton.setMinHeight(dlgPx(44));
skipButton.setMinimumHeight(dlgPx(44));

LinearLayout.LayoutParams grantParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
buttonRow.addView(grantButton,grantParams);

LinearLayout.LayoutParams skipParams=new LinearLayout.LayoutParams(dlgPx(72),ViewGroup.LayoutParams.MATCH_PARENT);
skipParams.leftMargin=dlgPx(8);
buttonRow.addView(skipButton,skipParams);

LinearLayout root=new LinearLayout(this);
root.setOrientation(LinearLayout.VERTICAL);
addBoxedTitleBar(root,titleRow,title,closeBox);
root.addView(intro);

LinearLayout.LayoutParams boxParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
Math.min((int)(getResources().getDisplayMetrics().heightPixels*0.36f),dlgPx(288)));
boxParams.leftMargin=dlgPx(14);
boxParams.rightMargin=dlgPx(14);
root.addView(statusBox,boxParams);

LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
rowParams.leftMargin=dlgPx(14);
rowParams.rightMargin=dlgPx(14);
rowParams.topMargin=dlgPx(10);
rowParams.bottomMargin=dlgPx(6);
root.addView(buttonRow,rowParams);

// A small note: how to turn Accessibility and Usage access on, and a link to the App info screen (Allow restricted settings)
String noteText="How to: Accessibility - Settings > Accessibility > Installed apps > this app > turn on. Usage access - Settings > Special app access > Usage access > this app > allow. If the switch is greyed out or Android says \"Restricted setting\": ";
String linkText="Open App info";
String noteEnd=", tap the three dots (top right) > Allow restricted settings, then try again.";

android.text.SpannableStringBuilder noteSpan=new android.text.SpannableStringBuilder(noteText);
int linkStart=noteSpan.length();
noteSpan.append(linkText);
noteSpan.setSpan(new android.text.style.ClickableSpan(){
@Override
public void onClick(View widget){
openSettingsScreen(packageIntent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
}

@Override
public void updateDrawState(android.text.TextPaint ds){
ds.setColor(ABOUT_CYAN);
ds.setUnderlineText(true);
}
},linkStart,noteSpan.length(),android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
noteSpan.append(noteEnd);

TextView note=new TextView(this);
note.setText(noteSpan);
note.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
note.setTextColor(0xFFB0BEC5);
note.setTextSize(TypedValue.COMPLEX_UNIT_SP,10.5f);
note.setLineSpacing(0f,1.05f);

LinearLayout.LayoutParams noteParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
noteParams.leftMargin=dlgPx(18);
noteParams.rightMargin=dlgPx(18);
noteParams.bottomMargin=dlgPx(14);
root.addView(note,noteParams);

dialog.setView(root,0,0,0,0);
dialog.setCanceledOnTouchOutside(false);

final java.util.HashSet<String> skipped=new java.util.HashSet<String>();
final PermStep[] next=new PermStep[1];

// Checks everything again (also when the user comes back from an Android settings screen)
permWizardRefresh=new Runnable(){
@Override
public void run(){
if(!dialog.isShowing()){
return;
}

android.text.SpannableStringBuilder lines=new android.text.SpannableStringBuilder();
int grantedCount=0;
next[0]=null;

if(!reminder){
appendUpdateHeader(lines);
}

for(int i=0;i<steps.size();i++){
PermStep step=steps.get(i);
boolean ok=step.granted();

lines.append(step.label+": ");

int wordStart=lines.length();

if(ok){
grantedCount++;
lines.append("OK");
lines.setSpan(new android.text.style.ForegroundColorSpan(UPDATE_OK_COLOR),wordStart,lines.length(),android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
}else if(skipped.contains(step.label)){
lines.append("SKIPPED");
lines.setSpan(new android.text.style.ForegroundColorSpan(0xFFFF9800),wordStart,lines.length(),android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
}else{
lines.append("NOT GRANTED");
lines.setSpan(new android.text.style.ForegroundColorSpan(UPDATE_ERR_COLOR),wordStart,lines.length(),android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);

if(next[0]==null){
next[0]=step;
lines.append(" (next)");
}
}

lines.append(".\n");
}

lines.append("\nNeeds root (not done here): Write Secure Settings, Restricted settings, Run Any In Background, Standby Bucket. Screen capture is asked on the first screenshot.");

statusView.setText(lines);

android.animation.ObjectAnimator.ofInt(progressBar,"progress",grantedCount*1000/Math.max(1,steps.size())).setDuration(200).start();

if(next[0]!=null){
grantButton.setText("Grant: "+next[0].label);
skipButton.setVisibility(View.VISIBLE);
barFill.setColor(ABOUT_CYAN);
}else{
grantButton.setText("Done - close");
skipButton.setVisibility(View.GONE);
barFill.setColor(grantedCount==steps.size()?UPDATE_OK_COLOR:0xFFFF9800);
}
}
};

final java.util.HashMap<String,Integer> grantTaps=new java.util.HashMap<String,Integer>();

grantButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){
if(next[0]==null){
dialog.dismiss();
return;
}

try{
// Second tap on the same step and it is still not granted: the normal request is not working (blocked prompt, restricted setting...), so App info opens instead
Integer taps=grantTaps.get(next[0].label);
int tapCount=taps==null?1:taps.intValue()+1;
grantTaps.put(next[0].label,Integer.valueOf(tapCount));

// Accessibility steps alternate: Accessibility settings, App info (restricted setting), Accessibility settings, ...
boolean accessibilityStep=next[0].label.indexOf("Accessibility")>=0;
boolean openAppInfo=accessibilityStep?(tapCount%2==0):(tapCount>=2);

if(openAppInfo){
Toast.makeText(MainActivity.this,"Opening App info: allow \""+next[0].label+"\" there",Toast.LENGTH_LONG).show();
openSettingsScreen(packageIntent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
}else{
next[0].request();
}
}catch(Exception e){
Toast.makeText(MainActivity.this,"Could not open the permission screen",Toast.LENGTH_SHORT).show();
}
}
});

skipButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){
if(next[0]!=null){
skipped.add(next[0].label);
}

permWizardRefresh.run();
}
});

// No timer here: the dialog stays until the user closes it with [ x ] (or Done / the back button)
dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface d){
appCheckHandler.removeCallbacks(flash);
permWizardRefresh=null;

if(appUpdateDialog==dialog){
appUpdateDialog=null;
}

restoreAfterCheck(widgetLaunch);
}
});

dialog.show();

android.view.Window window=dialog.getWindow();

if(window!=null){
GradientDrawable panel=new GradientDrawable();
panel.setColor(0xE6424242);
panel.setCornerRadius(0f);
panel.setStroke(dpToPx(1),UPDATE_FRAME_COLOR);
window.setBackgroundDrawable(panel);
window.getDecorView().setLayerType(View.LAYER_TYPE_SOFTWARE,null);

int width=Math.min((int)(getResources().getDisplayMetrics().widthPixels*0.88f),dlgPx(340));
window.setLayout(width,ViewGroup.LayoutParams.WRAP_CONTENT);
window.setGravity(Gravity.CENTER);
window.setDimAmount(0.55f);
}

permWizardRefresh.run();
}

// Title bar like a window's: the blinking title in its own box, the close square filling the right end, lines between
private static final int UPDATE_FRAME_COLOR=0xFF40C4FF;

private void addBoxedTitleBar(LinearLayout root,LinearLayout titleRow,TextView title,TextView closeBox){
GradientDrawable bar=new GradientDrawable();
bar.setColor(0xFF2F3B45);
titleRow.setBackgroundDrawable(bar);
titleRow.setPadding(0,0,0,0);
titleRow.removeAllViews();

title.setGravity(Gravity.CENTER);
title.setPadding(dpToPx(4),0,dpToPx(4),0);
title.setTextSize(TypedValue.COMPLEX_UNIT_SP,16f);
titleRow.addView(title,new LinearLayout.LayoutParams(0,dpToPx(36),1f));

View upright=new View(this);
upright.setBackgroundColor(UPDATE_FRAME_COLOR);
titleRow.addView(upright,new LinearLayout.LayoutParams(dpToPx(1),dpToPx(36)));

// The bar and its lines frame the close square, so it needs no border of its own
closeBox.setBackgroundColor(0xFF1A1A1A);
// A red X in a near-black box
closeBox.setText("\u2715");
closeBox.setContentDescription("Close");
closeBox.setTextColor(0xFFFF3B30);
closeBox.setTextSize(TypedValue.COMPLEX_UNIT_SP,20f);
closeBox.setTypeface(Typeface.DEFAULT_BOLD);
closeBox.setPadding(0,0,0,0);
titleRow.addView(closeBox,new LinearLayout.LayoutParams(dpToPx(52),dpToPx(36)));

LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
rowParams.setMargins(dpToPx(1),dpToPx(1),dpToPx(1),0);
root.addView(titleRow,rowParams);

View under=new View(this);
under.setBackgroundColor(UPDATE_FRAME_COLOR);
LinearLayout.LayoutParams underParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dpToPx(1));
underParams.bottomMargin=dpToPx(6);
root.addView(under,underParams);
}

private void showAppUpdateDialog(final AppFingerprint fingerprint,final boolean widgetLaunch){
// The saved fingerprint is still the previous build here (it is saved when the setup has finished)
captureUpdateVersions(fingerprint.versionName,fingerprint.versionCode);

final AlertDialog dialog=new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK).create();
appUpdateDialog=dialog;

// Title and the [ x ] box that closes the dialog (the root setup carries on in the background)
TextView title=new TextView(this);
title.setText("APP APK UPDATE DETECTED!");
title.setTextColor(ABOUT_CYAN);
title.setTextSize(TypedValue.COMPLEX_UNIT_SP,14f);
title.setTypeface(Typeface.DEFAULT_BOLD);

// The title flashes: bright orange, then dim orange, every 300 ms
final TextView flashTitle=title;
final Runnable flash=new Runnable(){
private boolean bright=false;

@Override
public void run(){
bright=!bright;
flashTitle.setTextColor(bright?0xFFFF9800:0x55FF9800);
appCheckHandler.postDelayed(this,300);
}
};
title.setTextColor(0xFFFF9800);
appCheckHandler.postDelayed(flash,300);

TextView closeBox=new TextView(this);
// Hollow box: no fill, the same dotted border as the dialog itself, with a green x
closeBox.setText("\u00D7");
closeBox.setTextColor(UPDATE_OK_COLOR);
closeBox.setTextSize(TypedValue.COMPLEX_UNIT_SP,20f);
closeBox.setTypeface(Typeface.DEFAULT_BOLD);
closeBox.setGravity(Gravity.CENTER);
closeBox.setPadding(0,0,0,dlgPx(2));

GradientDrawable closeBg=new GradientDrawable();
closeBg.setColor(0x00000000);
closeBg.setCornerRadius(0f);
closeBg.setStroke(dlgPx(1),ABOUT_BORDER_BLUE);
closeBox.setBackgroundDrawable(closeBg);
closeBox.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){
dialog.dismiss();
}
});

LinearLayout titleRow=new LinearLayout(this);
titleRow.setOrientation(LinearLayout.HORIZONTAL);
titleRow.setGravity(Gravity.CENTER_VERTICAL);
titleRow.setPadding(dlgPx(18),dlgPx(10),dlgPx(14),dlgPx(4));
titleRow.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
titleRow.addView(closeBox,new LinearLayout.LayoutParams(dlgPx(30),dlgPx(30)));

final TextView running=new TextView(this);
running.setText("Re-Running Root Setup...");
running.setTextColor(0xFFE0E0E0);
running.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
running.setPadding(dlgPx(18),dlgPx(2),dlgPx(18),dlgPx(6));

// The statuses: own scrollable box with a thin pale border and visible scroll bars
final TextView statusView=new TextView(this);
statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP,12f);
statusView.setLineSpacing(0f,1.08f);
statusView.setPadding(dlgPx(8),dlgPx(6),dlgPx(8),dlgPx(6));
statusView.setTextColor(0xFFE0E0E0);

android.text.SpannableStringBuilder firstText=new android.text.SpannableStringBuilder();
appendUpdateHeader(firstText);
appendColored(firstText,"Waiting for Root Access...",0xFFA0A0A0);
statusView.setText(firstText);

final android.widget.ScrollView statusScroll=new android.widget.ScrollView(this);
statusScroll.setVerticalScrollBarEnabled(true);
statusScroll.setScrollbarFadingEnabled(false);
statusScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_INSET);
statusScroll.addView(statusView);

// The progress bar is the bottom edge of the status box
final GradientDrawable barFill=new GradientDrawable();
barFill.setColor(ABOUT_CYAN);

GradientDrawable barTrack=new GradientDrawable();
barTrack.setColor(0x22FFFFFF);

android.graphics.drawable.LayerDrawable barLayers=new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
barTrack,
new android.graphics.drawable.ClipDrawable(barFill,Gravity.LEFT,android.graphics.drawable.ClipDrawable.HORIZONTAL)
});
barLayers.setId(0,android.R.id.background);
barLayers.setId(1,android.R.id.progress);

final android.widget.ProgressBar progressBar=new android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal);
progressBar.setIndeterminate(false);
progressBar.setMax(1000);
progressBar.setProgress(0);
progressBar.setProgressDrawable(barLayers);

GradientDrawable boxBorder=new GradientDrawable();
boxBorder.setColor(0x33000000);
boxBorder.setCornerRadius(dlgPx(3));
boxBorder.setStroke(dlgPx(1),0x66E0E0E0);

LinearLayout statusBox=new LinearLayout(this);
statusBox.setOrientation(LinearLayout.VERTICAL);
statusBox.setBackgroundDrawable(boxBorder);
statusBox.addView(statusScroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
statusBox.addView(progressBar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dlgPx(3)));

LinearLayout root=new LinearLayout(this);
root.setOrientation(LinearLayout.VERTICAL);
addBoxedTitleBar(root,titleRow,title,closeBox);
root.addView(running);

LinearLayout.LayoutParams boxParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
Math.min((int)(getResources().getDisplayMetrics().heightPixels*0.378f),dlgPx(302)));
boxParams.leftMargin=dlgPx(14);
boxParams.rightMargin=dlgPx(14);
boxParams.bottomMargin=dlgPx(14);
root.addView(statusBox,boxParams);

dialog.setView(root,0,0,0,0);
dialog.setCanceledOnTouchOutside(false);

final boolean[] autoCloseCancelled=new boolean[]{false};

final Runnable autoClose=new Runnable(){
@Override
public void run(){
if(dialog.isShowing()){
dialog.dismiss();
}
}
};

// Double tap on the status box: the dialog stays open until it is closed by hand (also when the setup is still running)
final android.view.GestureDetector doubleTap=new android.view.GestureDetector(MainActivity.this,new android.view.GestureDetector.SimpleOnGestureListener(){
@Override
public boolean onDoubleTap(android.view.MotionEvent e){
if(!autoCloseCancelled[0]){
autoCloseCancelled[0]=true;
appCheckHandler.removeCallbacks(autoClose);
running.setText("Auto-close cancelled. Close it with the [ x ] box.");
}
return false;
}
});

statusScroll.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,android.view.MotionEvent event){
doubleTap.onTouchEvent(event);
return false;
}
});

// Closed by the [ x ] box, the back button or the timer: only then is the last page restored
dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface d){
appCheckHandler.removeCallbacks(autoClose);
appCheckHandler.removeCallbacks(flash);

if(appUpdateDialog==dialog){
appUpdateDialog=null;
}

restoreAfterCheck(widgetLaunch);
}
});

final android.text.SpannableStringBuilder lines=new android.text.SpannableStringBuilder();
appendUpdateHeader(lines);

// Steps reported so far and the total (the bar stays a little short of full until the setup is really finished)
final int[] stepCount=new int[]{0};
final int[] stepTotal=new int[]{24};

startupRootListener=new RootSetupListener(){
@Override
public void onTotal(int total){
if(total>0){
stepTotal[0]=total;
}
}

@Override
public void onStatus(String label,boolean ok,String note){
// Label and note keep the normal text color; only the OK or FAILED word is green or red
String word=ok?"OK":"FAILED";

lines.append(label+": ");

int wordStart=lines.length();

lines.append(word);
lines.setSpan(new android.text.style.ForegroundColorSpan(ok?UPDATE_OK_COLOR:UPDATE_ERR_COLOR),wordStart,lines.length(),android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
String tail=(note!=null&&note.length()>0)?note:"";

lines.append(tail);

if(!tail.endsWith(".")){
lines.append(".");
}

lines.append("\n");

stepCount[0]++;

if(dialog.isShowing()){
int target=Math.min(950,stepCount[0]*1000/Math.max(1,stepTotal[0]));
android.animation.ObjectAnimator.ofInt(progressBar,"progress",target).setDuration(200).start();
}

if(!dialog.isShowing()){
return;
}

statusView.setTextColor(0xFFE0E0E0);
statusView.setText(lines);
statusScroll.post(new Runnable(){
@Override
public void run(){
statusScroll.fullScroll(View.FOCUS_DOWN);
}
});
}

@Override
public void onFinished(boolean hadError,boolean completed){
// A run that did not finish (no root, error, time-out) is tried again at the next start
if(completed){
saveAppFingerprint(fingerprint);
setRootSetupDone(true);
}

AppLog.w("[INFO] [MainActivity] App check: root setup finished ("+(hadError?"with errors":"no errors")+")");

// The bar is full now, green (no errors) or red
barFill.setColor(hadError?UPDATE_ERR_COLOR:UPDATE_OK_COLOR);
android.animation.ObjectAnimator.ofInt(progressBar,"progress",1000).setDuration(250).start();

// The "Granted" rows of the FMB page (the same refresh as after GRANT WITH ROOT); the long result list stays with that button
refreshPermissionRowsAfterSetup();

// Accessibility services can take a moment to connect: look once more
appCheckHandler.postDelayed(new Runnable(){
@Override
public void run(){
refreshPermissionRowsAfterSetup();
}
},1500L);

if(dialog.isShowing()&&!autoCloseCancelled[0]){
ExtraSettings.init(MainActivity.this);
// 500 ms extra, so the last status can be read before the countdown starts
appCheckHandler.postDelayed(autoClose,500L+(hadError?ExtraSettings.getInt(ExtraSettings.CHECK_MODIFIED_ERR_CLOSE_MS):ExtraSettings.getInt(ExtraSettings.CHECK_MODIFIED_OK_CLOSE_MS)));
}
}
};

dialog.show();

android.view.Window window=dialog.getWindow();

if(window!=null){
GradientDrawable panel=new GradientDrawable();
panel.setColor(0xE6424242);
panel.setCornerRadius(0f);
panel.setStroke(dpToPx(1),UPDATE_FRAME_COLOR);
window.setBackgroundDrawable(panel);
window.getDecorView().setLayerType(View.LAYER_TYPE_SOFTWARE,null);

int width=Math.min((int)(getResources().getDisplayMetrics().widthPixels*0.88f),dlgPx(340));
window.setLayout(width,ViewGroup.LayoutParams.WRAP_CONTENT);
window.setGravity(Gravity.CENTER);
window.setDimAmount(0.55f);
}

AppLog.w("[INFO] [MainActivity] App check: re-running root setup after an APK update");
startRootSetup();
}

// ===================== Remember Last Page / Page Position =====================

private static final String LAST_PAGE_PREFS="last_page_prefs";
private static final String KEY_LAST_PAGE="last_page";
private static final String KEY_LAST_SCROLL="last_scroll";

private final Handler lastPageHandler=new Handler(Looper.getMainLooper());
private boolean userTouchedSinceStart=false;
private boolean restorePending=false;

private final Runnable saveLastPageRunnable=new Runnable(){
@Override
public void run(){
saveLastPageNow();
}
};

private boolean rememberEnabled(){
ExtraSettings.init(this);
return ExtraSettings.getBool(ExtraSettings.REMEMBER_PAGE_ENABLED);
}

// The scroll position is only remembered together with the page (APPLY keeps the two settings in step)
private boolean rememberPositionEnabled(){
ExtraSettings.init(this);
return ExtraSettings.getBool(ExtraSettings.REMEMBER_PAGE_ENABLED)&&ExtraSettings.getBool(ExtraSettings.REMEMBER_POSITION_ENABLED);
}

// After a page change (once the slide is over)
private void scheduleSaveLastPage(){
lastPageHandler.removeCallbacks(saveLastPageRunnable);
lastPageHandler.postDelayed(saveLastPageRunnable,PAGE_SLIDE_MS+100L);
}

// While scrolling: saved a moment after the scrolling pauses
private void attachLastPageScrollListener(){
View container=findViewById(R.id.page_container);

if(container==null){
return;
}

container.getViewTreeObserver().addOnScrollChangedListener(new android.view.ViewTreeObserver.OnScrollChangedListener(){
@Override
public void onScrollChanged(){
if(!rememberPositionEnabled()){
return;
}

lastPageHandler.removeCallbacks(saveLastPageRunnable);
lastPageHandler.postDelayed(saveLastPageRunnable,250L);
}
});
}

private void saveLastPageNow(){
try{
// Before the restore has run, the saved place must not be overwritten by the start page
if(exiting||restorePending||!rememberEnabled()){
return;
}

View pageView=getPageView(currentPage);
int scrollY=(rememberPositionEnabled()&&pageView instanceof android.widget.ScrollView)?pageView.getScrollY():0;

getSharedPreferences(LAST_PAGE_PREFS,MODE_PRIVATE)
.edit()
.putInt(KEY_LAST_PAGE,currentPage)
.putInt(KEY_LAST_SCROLL,scrollY)
.apply();
}catch(Exception ignored){
}
}

private void restoreLastPageIfEnabled(boolean skip){
SharedPreferences saved=getSharedPreferences(LAST_PAGE_PREFS,MODE_PRIVATE);

// After a restart for the new text size the page always comes back, whatever the Remember setting says
final boolean forced=saved.getBoolean("force_restore",false);

if(forced){
saved.edit().remove("force_restore").commit();
}

if(skip||(!forced&&!rememberEnabled())){
return;
}

final int page=saved.getInt(KEY_LAST_PAGE,PAGE_APP_SERVICES);
final int scrollY=(forced||rememberPositionEnabled())?saved.getInt(KEY_LAST_SCROLL,0):0;

if(page==PAGE_APP_SERVICES&&scrollY==0){
return;
}

restorePending=true;
long delay=forced?100L:ExtraSettings.getInt(ExtraSettings.REMEMBER_PAGE_DELAY_MS);

lastPageHandler.postDelayed(new Runnable(){
@Override
public void run(){
// Touched in the meantime: the user is already doing something, so leave everything as it is
if(userTouchedSinceStart||exiting||currentPage!=PAGE_APP_SERVICES){
restorePending=false;
return;
}

AppLog.w("[INFO] [MainActivity] Restoring last page "+page+", position "+scrollY);

long wait=0L;

if(page!=currentPage){
showPage(page);
wait=PAGE_SLIDE_MS+80L;
}

lastPageHandler.postDelayed(new Runnable(){
@Override
public void run(){
applyLastScroll(page,scrollY,0);
}
},wait);
}
},delay);
}

// Pages (Widget Settings builds its cards when it opens) can still be growing: try again a few times.
// Saving is allowed again once the position is reached, the user touched the screen, or the tries are used up.
private void cancelPendingRestore(){
userTouchedSinceStart=true;
restorePending=false;
lastPageHandler.removeCallbacksAndMessages(null);
}

private void applyLastScroll(final int page,final int scrollY,final int attempt){
if(userTouchedSinceStart||currentPage!=page){
restorePending=false;
return;
}

View pageView=getPageView(page);

if(pageView instanceof android.widget.ScrollView){
pageView.scrollTo(0,scrollY);

boolean reached=Math.abs(pageView.getScrollY()-scrollY)<=2;

if(!reached&&attempt<12){
lastPageHandler.postDelayed(new Runnable(){
@Override
public void run(){
applyLastScroll(page,scrollY,attempt+1);
}
},150L);
return;
}
}

restorePending=false;
}

// Opened from the launcher's Reconfigure / Settings entry of a widget: show that widget's card
private void handleWidgetIntent(Intent intent){

// From the Clipboard History notification: show the Clipboard History page
if(intent!=null&&intent.getBooleanExtra(ClipboardCapture.EXTRA_OPEN_CLIPBOARD,false)){
intent.removeExtra(ClipboardCapture.EXTRA_OPEN_CLIPBOARD);
cancelPendingRestore();

View clipboardContainer=findViewById(R.id.page_container);

if(clipboardContainer!=null){
clipboardContainer.post(new Runnable(){
@Override
public void run(){
showPage(PAGE_CLIPBOARD_HISTORY);
}
});
}
return;
}

if(intent==null||widgetSettingsPage==null||floatingButtonPage==null){
return;
}

// From the Expanded Menu's Open App slice: show the Floating Button page scrolled to the Expanded Menu (EM) Settings
if(intent.getBooleanExtra(FloatingMuteService.EXTRA_OPEN_EM_SETTINGS,false)){
intent.removeExtra(FloatingMuteService.EXTRA_OPEN_EM_SETTINGS);
cancelPendingRestore();

View emContainer=findViewById(R.id.page_container);

emContainer.post(new Runnable(){
@Override
public void run(){
boolean alreadyThere=currentPage==PAGE_FLOATING_BUTTON;

if(!alreadyThere){
showPage(PAGE_FLOATING_BUTTON);
}

floatingButtonPage.scrollToEmSettings(alreadyThere?0L:PAGE_SLIDE_MS+500L);
}
});
return;
}

final int widgetId=intent.getIntExtra(
WidgetConfigActivity.EXTRA_OPEN_WIDGET_ID,
-1
);

if(widgetId==-1){
return;
}

intent.removeExtra(WidgetConfigActivity.EXTRA_OPEN_WIDGET_ID);

// Open Widget Settings wins: a restore of the last page that is still waiting is dropped
cancelPendingRestore();

AppLog.w("[INFO] [MainActivity] Opening Widget Settings for widget "+widgetId+"...");

View container=findViewById(R.id.page_container);

container.post(new Runnable(){
@Override
public void run(){

boolean alreadyThere=currentPage==PAGE_WIDGET_SETTINGS;

if(alreadyThere){
widgetSettingsPage.syncIfWidgetsChanged();
}else{
showPage(PAGE_WIDGET_SETTINGS);
}

widgetSettingsPage.focusWidget(
widgetId,
alreadyThere?0L:PAGE_SLIDE_MS+80L
);
}
});
}

@Override
protected void onNewIntent(Intent intent){
super.onNewIntent(intent);
setIntent(intent);
handleWidgetIntent(intent);
}

private View getPageView(int page){
if(page==PAGE_WIDGET_SETTINGS){
return findViewById(R.id.page_widget_settings);
}else if(page==PAGE_EXTENSIVE_SETTINGS){
return findViewById(R.id.page_extensive_settings);
}else if(page==PAGE_AUTOROTATE_HELPER){
return findViewById(R.id.page_autorotate);
}else if(page==PAGE_NOTIFICATION_HISTORY){
return findViewById(R.id.page_notification_history);
}else if(page==PAGE_CLIPBOARD_HISTORY){
return findViewById(R.id.page_clipboard_history);
}else if(page==PAGE_FLOATING_BUTTON){
return findViewById(R.id.page_floating_button);
}
return findViewById(R.id.scrollview_main);
}

private void showPage(final int targetPage){
showPage(targetPage,0);
}

// ===================== SECURITY: screen lock for the history pages =====================

// A history page whose "require the screen lock" setting is on only opens after the system confirmed the PIN / pattern / password /
// fingerprint. It is locked again when the page is left, and after the app was out of sight for a minute.
private static final long PAGE_LOCK_GRACE_MS=60000L;
private boolean notificationUnlocked=false;
private boolean clipboardUnlocked=false;
private int pendingLockPage=-1;
private int pendingLockDirection=0;
private long pausedAtMs=0L;

private boolean pageLocked(int page){
try{
if(page==PAGE_NOTIFICATION_HISTORY){
return !notificationUnlocked&&NotificationHistorySettings.isRequireUnlock(this)&&PageLock.isSecure(this);
}

if(page==PAGE_CLIPBOARD_HISTORY){
return !clipboardUnlocked&&ClipboardPrefs.getBool(this,ClipboardPrefs.REQUIRE_UNLOCK)&&PageLock.isSecure(this);
}
}catch(Throwable ignored){
}

return false;
}

private void askPageUnlock(int page,int direction){
if(pendingLockPage!=-1){
return;
}

boolean notification=page==PAGE_NOTIFICATION_HISTORY;

pendingLockPage=page;
pendingLockDirection=direction;

boolean started=PageLock.confirm(
this,
notification?PageLock.REQUEST_NOTIFICATION_HISTORY:PageLock.REQUEST_CLIPBOARD_HISTORY,
notification?"Notification History":"Clipboard History",
"Confirm your screen lock to open this page"
);

if(!started){
pendingLockPage=-1;
CustomToast.show(this,"Could not ask for the screen lock");
}
}

// True when the result belonged to a page lock check
private boolean handlePageLockResult(int requestCode,int resultCode){
if(requestCode!=PageLock.REQUEST_NOTIFICATION_HISTORY&&requestCode!=PageLock.REQUEST_CLIPBOARD_HISTORY){
return false;
}

int page=pendingLockPage;
int direction=pendingLockDirection;
pendingLockPage=-1;

if(resultCode==RESULT_OK){
// The check itself took the app out of sight for a moment: that does not count as an absence
pausedAtMs=0L;

if(requestCode==PageLock.REQUEST_NOTIFICATION_HISTORY){
notificationUnlocked=true;
}else{
clipboardUnlocked=true;
}

if(page!=-1){
showPage(page,direction);
}
}else{
CustomToast.show(this,"The page stays locked");
}

return true;
}

// onResume: back after a long absence while a locked page is showing = lock again and go to the first page
private void relockAfterAbsence(){
long was=pausedAtMs;
pausedAtMs=0L;

if(was==0L||android.os.SystemClock.elapsedRealtime()-was<PAGE_LOCK_GRACE_MS){
return;
}

notificationUnlocked=false;
clipboardUnlocked=false;

if(currentPage!=PAGE_APP_SERVICES&&pageLocked(currentPage)){
showPage(PAGE_APP_SERVICES);
}
}

// forcedDirection: 1 = new page enters from the right, -1 = from the left, 0 = decided by the page order
private void showPage(final int targetPage,final int forcedDirection){

if(targetPage==currentPage||pageAnimating){
return;
}

// SECURITY: a locked history page only opens after the screen lock was confirmed
if(pageLocked(targetPage)){
askPageUnlock(targetPage,forcedDirection);
return;
}

// Leaving such a page locks it again
if(currentPage==PAGE_NOTIFICATION_HISTORY&&targetPage!=PAGE_NOTIFICATION_HISTORY){
notificationUnlocked=false;
}

if(currentPage==PAGE_CLIPBOARD_HISTORY&&targetPage!=PAGE_CLIPBOARD_HISTORY){
clipboardUnlocked=false;
}

if(currentPage==PAGE_NOTIFICATION_HISTORY&&notificationHistoryPage!=null&&targetPage!=PAGE_NOTIFICATION_HISTORY){
notificationHistoryPage.onClose();
}

if(currentPage==PAGE_CLIPBOARD_HISTORY&&clipboardHistoryPage!=null&&targetPage!=PAGE_CLIPBOARD_HISTORY){
clipboardHistoryPage.onClose();
}

if(targetPage==PAGE_CLIPBOARD_HISTORY){
ensureClipboardHistoryPage();

if(clipboardHistoryPage!=null){
clipboardHistoryPage.onOpen();
}
}

if(targetPage==PAGE_WIDGET_SETTINGS){
// Fresh cards every time the page opens; unapplied changes are discarded
if(widgetSettingsPage!=null){
widgetSettingsPage.rebuild();
}
}else if(currentPage==PAGE_WIDGET_SETTINGS){
if(widgetSettingsPage!=null){
widgetSettingsPage.stopTimers();
}
}

if(targetPage==PAGE_FLOATING_BUTTON&&floatingButtonPage!=null){
// Fresh settings every time the page opens; unapplied changes are discarded
floatingButtonPage.rebuild();
}

if(targetPage==PAGE_EXTENSIVE_SETTINGS&&extraSettingsPage!=null){
extraSettingsPage.refresh();
extraSettingsPage.startLogInfoTimer();
}else if(currentPage==PAGE_EXTENSIVE_SETTINGS&&extraSettingsPage!=null){
extraSettingsPage.stopSounds();
extraSettingsPage.stopLogInfoTimer();
}

if(targetPage==PAGE_NOTIFICATION_HISTORY&&notificationHistoryPage!=null){
// Opens fast: the history itself is only loaded when LOAD is tapped
notificationHistoryPage.onOpen();
}

if(targetPage==PAGE_AUTOROTATE_HELPER){
onAutoRotatePageOpened();
updateAutoRotateServiceWarning();
}

final View from=getPageView(currentPage);
final View to=getPageView(targetPage);
View container=findViewById(R.id.page_container);

if(from==null||to==null||container==null){
return;
}

// Going to a higher page slides in from the right, going back slides in from the left
final int direction=forcedDirection!=0
?forcedDirection
:(pageOrderIndex(targetPage)>pageOrderIndex(currentPage)?1:-1);
final int width=container.getWidth();

currentPage=targetPage;
scheduleSaveLastPage();

if(width<=0){
from.setVisibility(View.GONE);
to.setVisibility(View.VISIBLE);
if(targetPage==PAGE_AUTOROTATE_HELPER){
fitAppListHeight();
}
return;
}

pageAnimating=true;

// Slide + soft cross-fade: the new page glides in and settles, the old page slides out,
// shrinks slightly and fades, so the two pages never look overlapped.
to.setTranslationX(direction*width);
to.setAlpha(0.35f);
to.setVisibility(View.VISIBLE);

if(targetPage==PAGE_AUTOROTATE_HELPER){
fitAppListHeight();
}

final android.view.animation.Interpolator pageInterpolator=
new android.view.animation.DecelerateInterpolator(1.6f);

to.animate()
.translationX(0f)
.alpha(1f)
.setDuration(PAGE_SLIDE_MS)
.setInterpolator(pageInterpolator)
.withEndAction(new Runnable(){
@Override
public void run(){
to.setTranslationX(0f);
to.setAlpha(1f);
}
})
.start();

from.animate()
.translationX(-direction*width)
.alpha(0f)
.scaleX(0.94f)
.scaleY(0.94f)
.setDuration(PAGE_SLIDE_MS)
.setInterpolator(pageInterpolator)
.withEndAction(new Runnable(){
@Override
public void run(){
from.setVisibility(View.GONE);
from.setTranslationX(0f);
from.setAlpha(1f);
from.setScaleX(1f);
from.setScaleY(1f);
pageAnimating=false;
}
})
.start();
}

@Override
public void onBackPressed(){
if(currentPage==PAGE_CLIPBOARD_HISTORY&&clipboardHistoryPage!=null&&clipboardHistoryPage.onBackPressed()){
return;
}

if(currentPage!=PAGE_APP_SERVICES){
showPage(PAGE_APP_SERVICES);
}else{
super.onBackPressed();
}
}

private static final String AUTOROTATE_PREFS="autorotate_helper_prefs";
private static final String KEY_AUTOROTATE_ENABLED="helper_enabled";
private static final String KEY_AUTOROTATE_RESUME="resume_with_notification";
private boolean suppressAutoRotateSwitch=false;

private boolean hasWriteSettingsPermission(){
if(Build.VERSION.SDK_INT<23){
return true;
}
return Settings.System.canWrite(this);
}

private boolean hasUsageAccessPermission(){
try{
android.app.AppOpsManager appOps=
(android.app.AppOpsManager)getSystemService(Context.APP_OPS_SERVICE);

int mode=appOps.checkOpNoThrow(
"android:get_usage_stats",
android.os.Process.myUid(),
getPackageName()
);

if(mode==android.app.AppOpsManager.MODE_DEFAULT){
return checkCallingOrSelfPermission(
"android.permission.PACKAGE_USAGE_STATS"
)==android.content.pm.PackageManager.PERMISSION_GRANTED;
}

return mode==android.app.AppOpsManager.MODE_ALLOWED;
}catch(Exception e){
return false;
}
}

private void setPermissionStatus(int textViewId,int buttonId,boolean granted){
TextView status=(TextView)findViewById(textViewId);
Button grant=(Button)findViewById(buttonId);

if(status!=null){
status.setText(granted?"Granted":"Not granted");
status.setTextColor(granted?0xFF7FE3A3:0xFFFFC800);
}

if(grant!=null){
grant.setVisibility(granted?View.GONE:View.VISIBLE);
}
}

private void refreshAutoRotatePermissions(){

boolean write=hasWriteSettingsPermission();
boolean usage=hasUsageAccessPermission();

setPermissionStatus(
R.id.textview_perm_write_status,
R.id.button_perm_write_grant,
write
);

setPermissionStatus(
R.id.textview_perm_usage_status,
R.id.button_perm_usage_grant,
usage
);

// The Touch & App Detector accessibility service can detect the app in front instead of Usage access
boolean accessibilityOn=TouchAppDetectService.isEnabled(this);
TextView usageStatus=(TextView)findViewById(R.id.textview_perm_usage_status);

if(usageStatus!=null&&!usage&&accessibilityOn){
usageStatus.setText("Not needed while Accessibility is on");
usageStatus.setTextColor(0xFFD5E2EE);
}

boolean battery=isBatteryOptimizationDisabled();

setPermissionStatus(
R.id.textview_perm_battery_status,
R.id.button_perm_battery_grant,
battery
);

// "Display over other apps" is needed by the custom toast and by the Floating Multi-action Button
View toastRow=findViewById(R.id.row_perm_toast);

if(toastRow!=null){
toastRow.setVisibility(View.VISIBLE);
}

boolean overlay=CustomToast.canShow(this);

setPermissionStatus(
R.id.textview_perm_toast_status,
R.id.button_perm_toast_grant,
overlay
);

TextView toastStatus=(TextView)findViewById(R.id.textview_perm_toast_status);

if(toastStatus!=null&&!overlay){
toastStatus.setText("Not granted (system toast is used, floating multi-action button unavailable)");
}

refreshFloatingMuteCard(overlay);

TextView batteryStatus=(TextView)findViewById(R.id.textview_perm_battery_status);

if(batteryStatus!=null&&!battery){
batteryStatus.setText("Not granted (recommended)");
}

Switch helperSwitch=(Switch)findViewById(R.id.switch_autorotate_helper);
TextView note=(TextView)findViewById(R.id.textview_autorotate_note);

if(helperSwitch==null){
return;
}

boolean allGranted=write&&(usage||accessibilityOn);
SharedPreferences prefs=getSharedPreferences(AUTOROTATE_PREFS,Context.MODE_PRIVATE);

if(!allGranted&&prefs.getBoolean(KEY_AUTOROTATE_ENABLED,false)){
prefs.edit().putBoolean(KEY_AUTOROTATE_ENABLED,false).apply();
}

suppressAutoRotateSwitch=true;
helperSwitch.setChecked(prefs.getBoolean(KEY_AUTOROTATE_ENABLED,false));
helperSwitch.setEnabled(allGranted);
suppressAutoRotateSwitch=false;

if(note!=null){
note.setText(
allGranted
?"Permissions granted. Turning this on also turns on the Battery & Memory Notification Service."
:"Grant Modify system settings and either Usage access or Accessibility (bottom of this page) to enable the helper."
);
}
}

// Warning card in front of the first Auto–Rotate Helper card while the Notification Service is off
private void updateAutoRotateServiceWarning(){
View firstCard=findViewById(R.id.card_autorotate_service);

if(firstCard==null||!(firstCard.getParent() instanceof ViewGroup)){
return;
}

ServiceWarning.sync(
(ViewGroup)firstCard.getParent(),
firstCard,
ServiceWarning.KIND_AUTOROTATE
);
}

private boolean suppressFloatingMuteSwitch=false;

// The floating button can close itself (action "Hide FMB"): its switch turns off right away
private BroadcastReceiver fmbStateReceiver=null;

private void registerFmbStateReceiver(){
if(fmbStateReceiver!=null){
return;
}

fmbStateReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context context,Intent intent){
try{
refreshFloatingMuteCard(Settings.canDrawOverlays(MainActivity.this));
}catch(Exception ignored){
}
}
};

IntentFilter filter=new IntentFilter(FloatingMuteService.ACTION_STATE_CHANGED);

try{
if(Build.VERSION.SDK_INT>=33){
// 4 = RECEIVER_NOT_EXPORTED
registerReceiver(fmbStateReceiver,filter,4);
}else{
registerReceiver(fmbStateReceiver,filter);
}
}catch(Exception e){
fmbStateReceiver=null;
}
}

private void unregisterFmbStateReceiver(){
if(fmbStateReceiver==null){
return;
}

try{
unregisterReceiver(fmbStateReceiver);
}catch(Exception ignored){
}

fmbStateReceiver=null;
}

// Keeps the Floating Multi-action Button switch, its saved state and the overlay service in sync
// with the "Display over other apps" permission (also handles the permission being revoked)
private void refreshFloatingMuteCard(boolean overlayGranted){

Switch muteSwitch=(Switch)findViewById(R.id.switch_floating_mute);

if(muteSwitch==null){
return;
}

boolean wanted=FloatingMuteService.isEnabledInPrefs(this);

if(!overlayGranted&&wanted){
// Permission was revoked while the feature was on: stop the overlay and put the sound back
FloatingMuteService.setEnabledInPrefs(this,false);
FloatingMuteService.stop(this);
wanted=false;
AppLog.w("[WARN] [MainActivity] Floating Multi-action Button turned off because the overlay permission is missing");
}

suppressFloatingMuteSwitch=true;
muteSwitch.setChecked(wanted);
muteSwitch.setEnabled(overlayGranted);
suppressFloatingMuteSwitch=false;

// Permission status and GRANT button inside the card itself
setPermissionStatus(
R.id.textview_fmb_perm_status,
R.id.button_fmb_perm_grant,
overlayGranted
);

if(overlayGranted&&wanted&&!exiting){
// Cheap and safe: the service ignores the call if the button is already showing
FloatingMuteService.start(this);
}

refreshTouchDetectRow();
refreshScreenshotPermissions();
}

// ===================== Screenshot permissions (below Display over other apps) =====================

private static final int REQUEST_STORAGE_PERMISSION=7430;

private boolean hasScreenshotStoragePermission(){
if(Build.VERSION.SDK_INT>=30){
return android.os.Environment.isExternalStorageManager();
}

if(Build.VERSION.SDK_INT>=23){
return checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)==PackageManager.PERMISSION_GRANTED;
}

return true;
}

private void setupScreenshotPermissionRows(){

Button captureButton=(Button)findViewById(R.id.button_fmb_capture_grant);

if(captureButton!=null){
captureButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
// Android shows its screen capture question now; the screenshot itself comes later
ScreenCaptureService.setListener(new ScreenCaptureService.Listener(){
@Override
public void onReady(){
runOnUiThread(new Runnable(){
@Override
public void run(){
refreshScreenshotPermissions();
}
});
}

@Override
public void onDenied(){
runOnUiThread(new Runnable(){
@Override
public void run(){
refreshScreenshotPermissions();
}
});
}
});

try{
Intent ask=new Intent(MainActivity.this,ScreenCapturePermissionActivity.class);
startActivity(ask);
}catch(Exception e){
Toast.makeText(MainActivity.this,"Could not ask for the permission",Toast.LENGTH_SHORT).show();
}
}
}
);
}

Button storageButton=(Button)findViewById(R.id.button_fmb_storage_grant);

if(storageButton!=null){
storageButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
try{
if(Build.VERSION.SDK_INT>=30){
startActivity(
new Intent(
Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
Uri.parse("package:"+getPackageName())
)
);
}else if(Build.VERSION.SDK_INT>=23){
requestPermissions(
new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
REQUEST_STORAGE_PERMISSION
);
}
}catch(Exception e){
Toast.makeText(MainActivity.this,"Could not open settings",Toast.LENGTH_SHORT).show();
}
}
}
);
}
}

private void refreshScreenshotPermissions(){

// Screen capture: Android only allows it for as long as the capture runs, so it cannot be checked in advance
TextView captureStatus=(TextView)findViewById(R.id.textview_fmb_capture_status);
Button captureButton=(Button)findViewById(R.id.button_fmb_capture_grant);
boolean capturing=ScreenCaptureService.isReady();

if(captureStatus!=null){
captureStatus.setText(capturing?"Allowed (capture is running)":"Asked on the first screenshot");
captureStatus.setTextColor(capturing?0xFF7FE3A3:0xFFD5E2EE);
}

if(captureButton!=null){
captureButton.setVisibility(capturing?View.GONE:View.VISIBLE);
}

// Folder access for Pictures/Screenshot (without it Android 10 and newer save through the gallery instead)
setPermissionStatus(
R.id.textview_fmb_storage_status,
R.id.button_fmb_storage_grant,
hasScreenshotStoragePermission()
);
}

// ===================== Touch & App Detector (Accessibility) =====================

private boolean suppressTouchOverlayCheckbox=false;

private void setupTouchDetectRows(){

Button grant=(Button)findViewById(R.id.button_touch_detect_grant);

if(grant!=null){
grant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
TouchAppDetectService.promptEnable(MainActivity.this);
}
}
);
}

CheckBox both=(CheckBox)findViewById(R.id.checkbox_touch_overlay_too);

if(both!=null){
both.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton buttonView,boolean isChecked){

if(suppressTouchOverlayCheckbox){
return;
}

TouchAppDetectService.setAlsoOverlayWanted(MainActivity.this,isChecked);
PhoneUseMonitor.onDetectorChanged();
AppLog.w("[INFO] [MainActivity] Touch detection also uses the overlay: "+isChecked);
}
}
);
}
}

private void refreshTouchDetectRow(){

TextView status=(TextView)findViewById(R.id.textview_touch_detect_status);
Button grant=(Button)findViewById(R.id.button_touch_detect_grant);
boolean connected=TouchAppDetectService.isConnected();
boolean enabled=connected||TouchAppDetectService.isEnabled(this);

if(status!=null){
status.setText(
connected
?"Granted (running)"
:(enabled?"Granted (starting...)":"Not granted (the overlay and Usage access are used instead)")
);
status.setTextColor(enabled?0xFF7FE3A3:0xFFFFC800);
}

if(grant!=null){
grant.setVisibility(enabled?View.GONE:View.VISIBLE);
}

CheckBox both=(CheckBox)findViewById(R.id.checkbox_touch_overlay_too);

if(both!=null){
suppressTouchOverlayCheckbox=true;
both.setChecked(TouchAppDetectService.isAlsoOverlayWanted(this));
suppressTouchOverlayCheckbox=false;
}
}

private void setupFloatingMuteCard(){

Switch muteSwitch=(Switch)findViewById(R.id.switch_floating_mute);

if(muteSwitch==null){
return;
}

Button muteGrant=(Button)findViewById(R.id.button_fmb_perm_grant);

if(muteGrant!=null){
muteGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
try{
startActivity(
new Intent(
Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
Uri.parse("package:"+getPackageName())
)
);
}catch(Exception e){
Toast.makeText(
MainActivity.this,
"Could not open settings",
Toast.LENGTH_SHORT
).show();
}
}
}
);
}

setupScreenshotPermissionRows();
setupTouchDetectRows();
setupFmbRootGrant();

muteSwitch.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton buttonView,boolean isChecked){

if(suppressFloatingMuteSwitch){
return;
}

if(isChecked&&!CustomToast.canShow(MainActivity.this)){
Toast.makeText(
MainActivity.this,
"Grant Display over other apps first",
Toast.LENGTH_SHORT
).show();
refreshAutoRotatePermissions();
return;
}

FloatingMuteService.setEnabledInPrefs(MainActivity.this,isChecked);

if(isChecked){
FloatingMuteService.start(MainActivity.this);
}else{
FloatingMuteService.stop(MainActivity.this);
}

AppLog.w("[INFO] [MainActivity] Floating Multi-action Button switch: "+isChecked);
}
}
);
}

private void setupAutoRotatePage(){

Switch helperSwitch=(Switch)findViewById(R.id.switch_autorotate_helper);

if(helperSwitch!=null){
helperSwitch.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton buttonView,boolean isChecked){

if(suppressAutoRotateSwitch){
return;
}

if(isChecked&&!(hasWriteSettingsPermission()&&(hasUsageAccessPermission()||TouchAppDetectService.isEnabled(MainActivity.this)))){
Toast.makeText(
MainActivity.this,
"Grant the permissions first",
Toast.LENGTH_SHORT
).show();
refreshAutoRotatePermissions();
return;
}

getSharedPreferences(AUTOROTATE_PREFS,Context.MODE_PRIVATE)
.edit()
.putBoolean(KEY_AUTOROTATE_ENABLED,isChecked)
.putBoolean(KEY_AUTOROTATE_RESUME,false)
.apply();

if(isChecked){
ensureNotificationServiceForHelper();

// The service needs a moment to start; check again so the warning goes away
new Handler(Looper.getMainLooper()).postDelayed(
new Runnable(){
@Override
public void run(){
if(currentPage==PAGE_AUTOROTATE_HELPER){
updateAutoRotateServiceWarning();
}
}
},1500L
);
}

AppLog.w(
"[INFO] [MainActivity] Auto–Rotate Helper switch: "+isChecked
);
}
}
);
}

Button writeGrant=(Button)findViewById(R.id.button_perm_write_grant);

if(writeGrant!=null){
writeGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
try{
startActivity(
new Intent(
Settings.ACTION_MANAGE_WRITE_SETTINGS,
Uri.parse("package:"+getPackageName())
)
);
}catch(Exception e){
Toast.makeText(
MainActivity.this,
"Could not open settings",
Toast.LENGTH_SHORT
).show();
}
}
}
);
}

Button usageGrant=(Button)findViewById(R.id.button_perm_usage_grant);

if(usageGrant!=null){
usageGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
try{
startActivity(
new Intent(
Settings.ACTION_USAGE_ACCESS_SETTINGS,
Uri.parse("package:"+getPackageName())
)
);
}catch(Exception e){
try{
startActivity(
new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
);
}catch(Exception e2){
Toast.makeText(
MainActivity.this,
"Could not open settings",
Toast.LENGTH_SHORT
).show();
}
}
}
}
);
}

Button toastGrant=(Button)findViewById(R.id.button_perm_toast_grant);

if(toastGrant!=null){
toastGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
try{
startActivity(
new Intent(
Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
Uri.parse("package:"+getPackageName())
)
);
}catch(Exception e){
Toast.makeText(
MainActivity.this,
"Could not open settings",
Toast.LENGTH_SHORT
).show();
}
}
}
);
}

Button batteryGrant=(Button)findViewById(R.id.button_perm_battery_grant);

if(batteryGrant!=null){
batteryGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
openBatteryOptimizationFromHelperPage();
}
}
);
}

View loadApps=findViewById(R.id.button_load_apps);

if(loadApps!=null){
loadApps.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
// The button goes away and the list loads and shows as it always did
appListRequested=true;
loadInstalledApps();
}
}
);
}

View applyRules=findViewById(R.id.button_autorotate_apply);

if(applyRules!=null){
applyRules.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
applyRuleDraft();
}
}
);
}

View resetRules=findViewById(R.id.button_autorotate_reset);

if(resetRules!=null){
resetRules.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
confirmResetRules();
}
}
);
}

updateRuleButtons();

View refreshApps=findViewById(R.id.button_refresh_apps);

if(refreshApps!=null){
refreshApps.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
if(appsLoading){
return;
}

view.animate().rotationBy(360f).setDuration(500L).start();

appsLoaded=false;
loadInstalledApps();
}
}
);
}

Button exportButton=(Button)findViewById(R.id.button_backup_export);

if(exportButton!=null){
exportButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
startHelperExport();
}
}
);
}

Button importButton=(Button)findViewById(R.id.button_backup_import);

if(importButton!=null){
importButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
confirmHelperImport();
}
}
);
}

Button rootGrant=(Button)findViewById(R.id.button_grant_root);

if(rootGrant!=null){
rootGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
grantPermissionsWithRoot();
}
}
);
}

setupAutoRotateAppsCard();
refreshAutoRotatePermissions();
}

private void openBatteryOptimizationFromHelperPage(){
try{
Intent intent=new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
intent.setData(Uri.parse("package:"+getPackageName()));
startActivity(intent);
}catch(Exception e){
try{
startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
}catch(Exception e2){
Toast.makeText(
MainActivity.this,
"Could not open battery settings",
Toast.LENGTH_SHORT
).show();
}
}
}

private void ensureNotificationServiceForHelper(){
ensureNotificationService("the helper");
}

// Used by the Auto-Rotate Helper and by Clipboard History (ClipboardHistoryPage): both run inside the notification service
void ensureNotificationService(String who){

if(!isServiceEnabled(SERVICE_NOTIFICATION)){

Toast.makeText(
this,
"Turning on Battery & Memory Notification Service first; "+who+" runs inside it",
Toast.LENGTH_SHORT
).show();

prefs().edit().putBoolean(
KEY_NOTIFICATION_SERVICE_ENABLED,
true
).apply();

updateEnabledLabel(SERVICE_NOTIFICATION,true);

if(serviceSwitches[SERVICE_NOTIFICATION]!=null){
loadingSettings=true;
serviceSwitches[SERVICE_NOTIFICATION].setChecked(true);
loadingSettings=false;
}
}

if(!isServiceRunning(BatteryForegroundService.class)){

if(hasNotificationPermission()){
if(!serviceBusy[SERVICE_NOTIFICATION]){
runServiceAction(SERVICE_NOTIFICATION,ACTION_START);
}
}else{
requestNotificationPermission();
}
}
}

private void syncHelperWithNotificationSwitch(boolean notificationOn){

SharedPreferences helper=getSharedPreferences(
AUTOROTATE_PREFS,
Context.MODE_PRIVATE
);

boolean helperOn=helper.getBoolean(KEY_AUTOROTATE_ENABLED,false);
boolean resume=helper.getBoolean(KEY_AUTOROTATE_RESUME,false);

if(!notificationOn){

if(helperOn){
helper.edit()
.putBoolean(KEY_AUTOROTATE_ENABLED,false)
.putBoolean(KEY_AUTOROTATE_RESUME,true)
.apply();

Toast.makeText(
this,
"Auto–Rotate Helper turned off with the notification service",
Toast.LENGTH_SHORT
).show();

AppLog.w("[INFO] [MainActivity] Auto–Rotate Helper turned off; will resume with the notification service");
}

}else if(resume){

SharedPreferences.Editor editor=helper.edit()
.putBoolean(KEY_AUTOROTATE_RESUME,false);

if(hasWriteSettingsPermission()&&(hasUsageAccessPermission()||TouchAppDetectService.isEnabled(this))){
editor.putBoolean(KEY_AUTOROTATE_ENABLED,true);
AppLog.w("[INFO] [MainActivity] Auto–Rotate Helper resumed with the notification service");
}

editor.apply();
}

refreshAutoRotatePermissions();
}

private boolean runRootCommand(String command)throws Exception{
// What the command printed is kept, so that a FAILED can be explained in the log
StringBuilder collected=new StringBuilder();
int exit=RootSession.run(command,30000L,collected,1024);
String output=collected.toString().trim();

if(exit!=0){
AppLog.w("[WARN] [MainActivity] Root command failed (exit "+exit+"): "+command.replace('\n',' ')+(output.length()>0?" -> "+output.replace('\n',' '):"")+"...");
}

return exit==0;
}

/**
 * Turns the Touch & App Detector accessibility service on by writing the secure settings directly
 * (the Settings screen, and its "restricted settings" lock, is not involved). The service is added
 * to the list that is already there, so other accessibility services (TalkBack, Copy Screen Text,
 * ...) stay on. Runs on a background thread.
 */
private boolean enableTouchDetectorWithRoot(){
boolean ran=enableAccessibilityServiceWithRoot(new ComponentName(this,TouchAppDetectService.class),"Touch & App Detector");

return ran&&TouchAppDetectService.isEnabled(this);
}

/** Same for the Copy Screen Text accessibility service (the Floating Multi-action Button tool needs both). */
private boolean enableScreenTextWithRoot(){
boolean ran=enableAccessibilityServiceWithRoot(new ComponentName(this,ScreenTextService.class),"Copy Screen Text");

return ran&&ScreenTextService.isEnabled(this);
}

// The shell line that adds one accessibility service to the list that is already switched on and then
// switches accessibility on (nothing else in the list is touched)
private String accessibilityEnableScript(ComponentName component){
String full=component.flattenToString();
String shortName=component.flattenToShortString();

return
"C='"+full+"'; S='"+shortName+"'; "
+"CUR=$(settings get secure enabled_accessibility_services); "
+"case \":$CUR:\" in *\":$C:\"*|*\":$S:\"*) ;; "
+"*) if [ -z \"$CUR\" ] || [ \"$CUR\" = \"null\" ]; then NEW=\"$C\"; else NEW=\"$CUR:$C\"; fi; "
+"settings put secure enabled_accessibility_services \"$NEW\";; esac; "
+"settings put secure accessibility_enabled 1";
}

// Adds one accessibility service to the list that is already switched on, then switches accessibility on
private boolean enableAccessibilityServiceWithRoot(ComponentName component,String label){
try{
boolean ran=runRootCommand(accessibilityEnableScript(component));

AppLog.w("[INFO] [MainActivity] "+label+" turned on with root: ran="+ran+"...");

return ran;
}catch(Exception e){
AppLog.w("[ERROR] [MainActivity] Could not turn on "+label+" with root: "+e+"...");
return false;
}
}

// ===================== GRANT WITH ROOT of the FMB tool card =====================

private void setupFmbRootGrant(){
Button rootGrant=(Button)findViewById(R.id.button_fmb_root_grant);

if(rootGrant!=null){
rootGrant.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
grantFmbPermissionsWithRoot();
}
}
);
}
}

/** Everything the Floating Multi-action Button tool needs, granted with su; every step is reported and logged. */
private void grantFmbPermissionsWithRoot(){

final TextView result=(TextView)findViewById(R.id.textview_fmb_root_result);
final Button rootButton=(Button)findViewById(R.id.button_fmb_root_grant);

if(result!=null){
result.setVisibility(View.VISIBLE);
result.setText("Waiting for root approval...");
}

if(rootButton!=null){
rootButton.setEnabled(false);
}

AppLog.w("[INFO] [MainActivity] GRANT WITH ROOT (floating button tool) started...");

final String pkg=getPackageName();

new Thread(
new Runnable(){
@Override
public void run(){

final StringBuilder report=new StringBuilder();

try{
report.append("Display over other apps: ")
.append(runRootCommand("appops set "+pkg+" SYSTEM_ALERT_WINDOW allow")?"OK":"FAILED")
.append("\n");

report.append("Do Not Disturb access: ")
.append(runRootCommand("cmd notification allow_dnd "+pkg)?"OK":"FAILED")
.append("\n");

// Android 13+ locks accessibility switches of apps installed from a file ("restricted settings"):
// this takes the lock off first, so the switches work in Settings afterwards as well
if(Build.VERSION.SDK_INT>=33){
report.append("Restricted settings allowed: ")
.append(runRootCommand("appops set "+pkg+" ACCESS_RESTRICTED_SETTINGS allow")?"OK":"FAILED")
.append("\n");
}

report.append("Touch & App Detector (Accessibility): ")
.append(enableTouchDetectorWithRoot()?"OK":"FAILED")
.append("\n");

report.append("Copy Screen Text (Accessibility): ")
.append(enableScreenTextWithRoot()?"OK":"FAILED")
.append("\n");

if(Build.VERSION.SDK_INT>=33){
report.append("Notifications: ")
.append(runRootCommand("pm grant "+pkg+" android.permission.POST_NOTIFICATIONS")?"OK":"FAILED")
.append("\n");
}

// Folder access for Pictures/Screenshot
if(Build.VERSION.SDK_INT>=30){
report.append("Screenshot folder access: ")
.append(runRootCommand("appops set "+pkg+" MANAGE_EXTERNAL_STORAGE allow")?"OK":"FAILED")
.append("\n");
}else if(Build.VERSION.SDK_INT>=23){
report.append("Screenshot folder access: ")
.append(runRootCommand("pm grant "+pkg+" android.permission.WRITE_EXTERNAL_STORAGE")?"OK":"FAILED")
.append("\n");
}

// Android may still ask for the screen capture once: this only tries to skip that question
report.append("Screen capture: ")
.append(runRootCommand("appops set "+pkg+" PROJECT_MEDIA allow")?"OK (Android may still ask once)":"FAILED (Android asks once)")
.append("\n");

report.append("Battery whitelist: ")
.append(runRootCommand("dumpsys deviceidle whitelist +"+pkg)?"OK":"FAILED");

}catch(Exception e){
report.setLength(0);
report.append("Root not available or access was denied.");
AppLog.w("[ERROR] [MainActivity] GRANT WITH ROOT (floating button tool) failed: "+e.getClass().getSimpleName()+"...");
}

AppLog.w("[INFO] [MainActivity] GRANT WITH ROOT (floating button tool) result: "+report.toString().replace('\n',';')+"...");

runOnUiThread(
new Runnable(){
@Override
public void run(){
if(result!=null){
result.setText(report.toString());
}
if(rootButton!=null){
rootButton.setEnabled(true);
}

refreshAutoRotatePermissions();
refreshTouchDetectRow();
}
}
);
}
}
).start();
}

private void grantPermissionsWithRoot(){

final TextView result=(TextView)findViewById(R.id.textview_root_result);
final Button rootButton=(Button)findViewById(R.id.button_grant_root);

if(result!=null){
result.setVisibility(View.VISIBLE);
result.setText("Waiting for root approval...");
}

if(rootButton!=null){
rootButton.setEnabled(false);
}

final String pkg=getPackageName();

new Thread(
new Runnable(){
@Override
public void run(){

final StringBuilder report=new StringBuilder();

try{
if(Build.VERSION.SDK_INT>=33){
report.append("Restricted settings allowed: ")
.append(runRootCommand("appops set "+pkg+" ACCESS_RESTRICTED_SETTINGS allow")?"OK":"FAILED")
.append("\n");
}

report.append("Modify system settings: ")
.append(runRootCommand("appops set "+pkg+" WRITE_SETTINGS allow")?"OK":"FAILED")
.append("\n");

report.append("Usage access: ")
.append(runRootCommand("appops set "+pkg+" GET_USAGE_STATS allow")?"OK":"FAILED")
.append("\n");

report.append("Display over other apps: ")
.append(runRootCommand("appops set "+pkg+" SYSTEM_ALERT_WINDOW allow")?"OK":"FAILED")
.append("\n");

report.append("Do Not Disturb access (floating mute): ")
.append(runRootCommand("cmd notification allow_dnd "+pkg)?"OK":"FAILED")
.append("\n");

if(Build.VERSION.SDK_INT>=33){
report.append("Notifications: ")
.append(runRootCommand("pm grant "+pkg+" android.permission.POST_NOTIFICATIONS")?"OK":"FAILED")
.append("\n");
}

report.append("Battery whitelist: ")
.append(runRootCommand("dumpsys deviceidle whitelist +"+pkg)?"OK":"FAILED")
.append("\n");

report.append("Touch & App Detector (Accessibility): ")
.append(enableTouchDetectorWithRoot()?"OK":"FAILED")
.append("\n");

report.append("Copy Screen Text (Accessibility): ")
.append(enableScreenTextWithRoot()?"OK":"FAILED");

}catch(Exception e){
report.setLength(0);
report.append("Root not available or access was denied.");
}

runOnUiThread(
new Runnable(){
@Override
public void run(){
if(result!=null){
result.setText(report.toString());
}
if(rootButton!=null){
rootButton.setEnabled(true);
}
refreshAutoRotatePermissions();
}
}
);
}
}
).start();
}

private static class AppEntry{
String pkg;
String label;
android.content.pm.ResolveInfo info;
// Apps without a launcher activity (home screen apps, system apps with a rule): icon and name come from here
android.content.pm.ApplicationInfo appInfo;
}

// App icons are loaded when a row is shown (and kept in a small cache) instead of all at once
private final android.util.LruCache<String,Drawable> appIconCache=
new android.util.LruCache<String,Drawable>(80);

private java.util.concurrent.ThreadPoolExecutor appIconExecutor;

private void bindAppIcon(final ImageView view,final AppEntry entry){

view.setTag(entry.pkg);

Drawable cached=appIconCache.get(entry.pkg);

if(cached!=null){
view.setImageDrawable(newIconCopy(cached));
return;
}

view.setImageDrawable(null);

if(entry.info==null&&entry.appInfo==null){
return;
}

if(appIconExecutor==null){
appIconExecutor=new java.util.concurrent.ThreadPoolExecutor(
1,
1,
5L,
java.util.concurrent.TimeUnit.SECONDS,
new java.util.concurrent.LinkedBlockingQueue<Runnable>()
);

appIconExecutor.allowCoreThreadTimeOut(true);
}

appIconExecutor.execute(
new Runnable(){
@Override
public void run(){

// The row was reused for another app while this waited: skip it
if(!entry.pkg.equals(view.getTag())){
return;
}

Drawable loaded=null;

try{
loaded=entry.info!=null?entry.info.loadIcon(getPackageManager()):entry.appInfo.loadIcon(getPackageManager());
}catch(Exception ignored){}

final Drawable icon=loaded;

if(icon==null){
return;
}

runOnUiThread(
new Runnable(){
@Override
public void run(){
appIconCache.put(entry.pkg,icon);

if(entry.pkg.equals(view.getTag())){
view.setImageDrawable(newIconCopy(icon));
}
}
}
);
}
}
);
}

// A Drawable can only belong to one view at a time, so each row gets its own copy
private Drawable newIconCopy(Drawable icon){

try{
android.graphics.drawable.Drawable.ConstantState state=icon.getConstantState();

if(state!=null){
return state.newDrawable(getResources());
}
}catch(Exception ignored){}

return icon;
}

private static final String KEY_RULES_JSON="rules_json";
private static final String KEY_CATEGORIES_JSON="categories_json";
private static final String KEY_SELECTED_CATEGORY="selected_category";

// true  = the Auto–Rotate Helper page opens on the category the user last selected
// false = it always opens on ALL
private static final boolean RESTORE_LAST_CATEGORY=true;

// true  = the Auto–Rotate Tool shows its message with CustomToast (overlay, needs
//         "Display over other apps"; falls back to the system toast without it)
// false = always use the normal system toast
public static final boolean ARTOOL_USE_CUSTOM_TOAST=true;

private final java.util.List<AppEntry> allApps=new java.util.ArrayList<AppEntry>();
private final java.util.List<AppEntry> shownApps=new java.util.ArrayList<AppEntry>();
private final java.util.HashMap<String,String> categoryLabels=new java.util.HashMap<String,String>();
private org.json.JSONObject helperRules=new org.json.JSONObject();
// The rules as they are being edited on the page: they only become the real rules when APPLY is pressed
private org.json.JSONObject helperRulesDraft=new org.json.JSONObject();
private boolean appListRequested=false;
private org.json.JSONObject helperCategories=new org.json.JSONObject();
private String selectedCategory="";
private boolean categoryEditMode=false;
private boolean appsLoaded=false;
private boolean appsLoading=false;
private boolean appsLoadFinished=false;
private boolean appListRevealed=false;
private boolean suppressCategorySpinner=false;
private android.widget.BaseAdapter appListAdapter;

private SharedPreferences helperPrefs(){
return getSharedPreferences(AUTOROTATE_PREFS,Context.MODE_PRIVATE);
}

private void loadHelperData(){
SharedPreferences prefs=helperPrefs();

try{
helperRules=new org.json.JSONObject(prefs.getString(KEY_RULES_JSON,"{}"));
}catch(Exception e){
helperRules=new org.json.JSONObject();
}

helperRulesDraft=copyJson(helperRules);

try{
helperCategories=new org.json.JSONObject(prefs.getString(KEY_CATEGORIES_JSON,"{}"));
}catch(Exception e){
helperCategories=new org.json.JSONObject();
}

selectedCategory=RESTORE_LAST_CATEGORY
?prefs.getString(KEY_SELECTED_CATEGORY,"")
:"";

if(selectedCategory.length()>0&&!helperCategories.has(selectedCategory)){
selectedCategory="";
}
}

private void saveHelperData(){
helperPrefs().edit()
.putString(KEY_RULES_JSON,helperRules.toString())
.putString(KEY_CATEGORIES_JSON,helperCategories.toString())
.putString(KEY_SELECTED_CATEGORY,selectedCategory)
.apply();
}

private java.util.List<String> getCategoryNames(){
java.util.List<String> names=new java.util.ArrayList<String>();
java.util.Iterator<String> keys=helperCategories.keys();

while(keys.hasNext()){
names.add(keys.next());
}

return names;
}

private String findCategoryIgnoreCase(String name){
for(String existing:getCategoryNames()){
if(existing.equalsIgnoreCase(name)){
return existing;
}
}
return null;
}

private boolean isInCategory(String category,String pkg){
org.json.JSONArray members=helperCategories.optJSONArray(category);

if(members==null){
return false;
}

for(int i=0;i<members.length();i++){
if(pkg.equals(members.optString(i))){
return true;
}
}

return false;
}

private void setCategoryMembership(String category,String pkg,boolean member){
org.json.JSONArray members=helperCategories.optJSONArray(category);

if(members==null){
return;
}

boolean present=isInCategory(category,pkg);

if(member&&!present){
members.put(pkg);
}else if(!member&&present){
org.json.JSONArray rebuilt=new org.json.JSONArray();

for(int i=0;i<members.length();i++){
String item=members.optString(i);
if(!pkg.equals(item)){
rebuilt.put(item);
}
}

try{
helperCategories.put(category,rebuilt);
}catch(Exception ignored){}
}
}

private void rebuildCategoryLabels(){
categoryLabels.clear();

for(String category:getCategoryNames()){
org.json.JSONArray members=helperCategories.optJSONArray(category);

if(members==null){
continue;
}

for(int i=0;i<members.length();i++){
String pkg=members.optString(i);
String current=categoryLabels.get(pkg);
categoryLabels.put(pkg,current==null?category:current+", "+category);
}
}
}

// An app that has no launcher icon (a home screen app, a system app) is still installed
private boolean isPackageInstalled(String pkg){
try{
getPackageManager().getApplicationInfo(pkg,0);
return true;
}catch(Exception e){
return false;
}
}

private void pruneRemovedApps(){
if(allApps.isEmpty()){
return;
}

java.util.HashSet<String> installed=new java.util.HashSet<String>();

for(AppEntry entry:allApps){
installed.add(entry.pkg);
}

boolean changed=false;

java.util.List<String> ruleKeys=new java.util.ArrayList<String>();
java.util.Iterator<String> it=helperRules.keys();

while(it.hasNext()){
ruleKeys.add(it.next());
}

for(String pkg:ruleKeys){
if(!(installed.contains(pkg)||isPackageInstalled(pkg))){
helperRules.remove(pkg);
changed=true;
}
}

java.util.List<String> draftKeys=new java.util.ArrayList<String>();
java.util.Iterator<String> draftIt=helperRulesDraft.keys();

while(draftIt.hasNext()){
draftKeys.add(draftIt.next());
}

for(String pkg:draftKeys){
if(!(installed.contains(pkg)||isPackageInstalled(pkg))){
helperRulesDraft.remove(pkg);
}
}

for(String category:getCategoryNames()){
org.json.JSONArray members=helperCategories.optJSONArray(category);

if(members==null){
continue;
}

org.json.JSONArray kept=new org.json.JSONArray();

for(int i=0;i<members.length();i++){
String pkg=members.optString(i);
if((installed.contains(pkg)||isPackageInstalled(pkg))){
kept.put(pkg);
}else{
changed=true;
}
}

try{
helperCategories.put(category,kept);
}catch(Exception ignored){}
}

if(changed){
saveHelperData();
}
}

// Loads the Auto–Rotate Tool app list shortly after the app starts (delay: Extended App Settings),
// so the page does not have to do it when it is opened
// The Floating Button page title uses one size for the whole line ("FMB (Floating Multi-action Button)"):
// its normal size, made smaller evenly (never below 60%) only when the line is too narrow for it
private int fmbTitleFitWidth=-1;
private float fmbTitleBasePx=-1f;

private void shrinkFmbTitle(){
final TextView title=(TextView)findViewById(R.id.textview_fmb_title);

if(title==null){
return;
}

if(!(title.getParent() instanceof ViewGroup)){
return;
}

final ViewGroup row=(ViewGroup)title.getParent();

row.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
@Override
public void onLayoutChange(View v,int left,int top,int right,int bottom,int oldLeft,int oldTop,int oldRight,int oldBottom){
fitFmbTitle(title,row);
}
});

row.post(new Runnable(){
@Override
public void run(){
fitFmbTitle(title,row);
}
});
}

// Works out how much of the line is left for the title (the row minus the icon and the margins) and picks one size for all of it
private void fitFmbTitle(TextView title,ViewGroup row){
int avail=row.getWidth()-row.getPaddingLeft()-row.getPaddingRight();

for(int i=0;i<row.getChildCount();i++){
View child=row.getChildAt(i);

if(child==title){
continue;
}

avail-=child.getWidth();

if(child.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)child.getLayoutParams();
avail-=lp.leftMargin+lp.rightMargin;
}
}

if(title.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)title.getLayoutParams();
avail-=lp.leftMargin+lp.rightMargin;
}

if(avail<=0||avail==fmbTitleFitWidth){
return;
}

fmbTitleFitWidth=avail;

if(fmbTitleBasePx<=0f){
fmbTitleBasePx=title.getTextSize();
}

String full="FMB (Floating Multi-action Button)";

android.graphics.Paint paint=new android.graphics.Paint(title.getPaint());
paint.setTextSize(fmbTitleBasePx);
float width=paint.measureText(full);

if(width<=0f){
return;
}

// 2% to spare so the last letter never gets cut
float scale=(avail*0.98f)/width;
scale=Math.max(0.6f,Math.min(1.0f,scale));

title.setText(full);
title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,fmbTitleBasePx*scale);
}

private void scheduleBackgroundAppListLoad(){
ExtraSettings.init(this);

// Load List of Available Apps on-Demand: nothing is loaded in the background; the Auto–Rotate Helper
// page has a button for it
if(ExtraSettings.getBool(ExtraSettings.APPLIST_ON_DEMAND)){
return;
}

long delay=ExtraSettings.getInt(ExtraSettings.APPLIST_LOAD_DELAY_MS);

appListHandler.postDelayed(
new Runnable(){
@Override
public void run(){
if(exiting||isFinishing()||isDestroyed()){
return;
}
AppLog.w("[INFO] [MainActivity] Loading the Auto–Rotate app list in the background");
loadInstalledApps();
}
},
delay
);
}

private static org.json.JSONObject copyJson(org.json.JSONObject source){
try{
return new org.json.JSONObject(source.toString());
}catch(Exception e){
return new org.json.JSONObject();
}
}

private boolean sameRules(org.json.JSONObject a,org.json.JSONObject b){
if(a.length()!=b.length()){
return false;
}

java.util.Iterator<String> keys=a.keys();

while(keys.hasNext()){
String key=keys.next();

if(!a.optString(key,"").equals(b.optString(key,""))){
return false;
}
}

return true;
}

// ----- APPLY / RESET TO DEFAULTS of the Auto–Rotate Helper page -----

private void updateRuleButtons(){
View apply=findViewById(R.id.button_autorotate_apply);

if(apply==null){
return;
}

boolean dirty=!sameRules(helperRules,helperRulesDraft);
apply.setEnabled(dirty);
apply.setAlpha(dirty?1f:0.4f);
}

private void applyRuleDraft(){
helperRules=copyJson(helperRulesDraft);
saveHelperData();
updateRuleButtons();

AppLog.w("[INFO] [MainActivity] Auto–Rotate Helper rules applied ("+helperRules.length()+" app rules)...");
Toast.makeText(this,"Applied",Toast.LENGTH_SHORT).show();
}

private void confirmResetRules(){
new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Reset to defaults")
.setMessage("Set the Auto–Rotation of every app back to NOT SET? Your categories are kept. Press APPLY afterwards to keep this change.")
.setNegativeButton("Cancel",null)
.setPositiveButton("Reset",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
helperRulesDraft=new org.json.JSONObject();

if(appListAdapter!=null){
appListAdapter.notifyDataSetChanged();
}

updateRuleButtons();
}
})
.show();
}

// Opening the page: unapplied changes are thrown away; the list of apps loads now unless it is on-demand
private void onAutoRotatePageOpened(){
// A rule can also be set from the overlay (service side): read the saved rules again
try{
helperRules=new org.json.JSONObject(helperPrefs().getString(KEY_RULES_JSON,"{}"));
}catch(Exception ignored){}

helperRulesDraft=copyJson(helperRules);

if(appListAdapter!=null){
appListAdapter.notifyDataSetChanged();
}

updateRuleButtons();

ExtraSettings.init(this);

if(ExtraSettings.getBool(ExtraSettings.APPLIST_ON_DEMAND)){
refreshShownApps();
}else{
loadInstalledApps();
}
}

// With Load List of Available Apps on-Demand on, a LOAD LIST OF APPS button stands in place of the list until it is tapped
private void updateAppListSection(){
View loadBox=findViewById(R.id.layout_load_apps);
View section=findViewById(R.id.layout_apps_section);
TextView title=(TextView)findViewById(R.id.textview_apps_title);

if(loadBox==null||section==null){
return;
}

ExtraSettings.init(this);

boolean needButton=ExtraSettings.getBool(ExtraSettings.APPLIST_ON_DEMAND)
&&!appsLoading&&!appsLoadFinished&&!appListRequested;

loadBox.setVisibility(needButton?View.VISIBLE:View.GONE);
section.setVisibility(needButton?View.GONE:View.VISIBLE);

if(title!=null){
title.setText(appsLoading||!appsLoadFinished?"Loading List of Available Apps...":"List of Available Apps:");
}
}

private void loadInstalledApps(){

if(appsLoaded||appsLoading){
return;
}

appsLoading=true;
appListRequested=true;
refreshShownApps();

// Apps that already have a rule or are in a category must stay in the list even without a launcher icon
final java.util.HashSet<String> wantedPkgs=new java.util.HashSet<String>();
java.util.Iterator<String> ruleIt=helperRules.keys();

while(ruleIt.hasNext()){
wantedPkgs.add(ruleIt.next());
}

for(String category:getCategoryNames()){
org.json.JSONArray members=helperCategories.optJSONArray(category);

if(members==null){
continue;
}

for(int i=0;i<members.length();i++){
wantedPkgs.add(members.optString(i));
}
}

new Thread(
new Runnable(){
@Override
public void run(){

final java.util.List<AppEntry> found=new java.util.ArrayList<AppEntry>();

try{
android.content.pm.PackageManager pm=getPackageManager();

Intent main=new Intent(Intent.ACTION_MAIN);
main.addCategory(Intent.CATEGORY_LAUNCHER);

java.util.List<android.content.pm.ResolveInfo> list=
pm.queryIntentActivities(main,0);

java.util.HashSet<String> seen=new java.util.HashSet<String>();

// Home screen apps (launchers) have no launcher icon of their own, but they can have a rule too
Intent home=new Intent(Intent.ACTION_MAIN);
home.addCategory(Intent.CATEGORY_HOME);
list.addAll(pm.queryIntentActivities(home,0));

for(android.content.pm.ResolveInfo info:list){
String pkg=info.activityInfo.packageName;

if(!seen.add(pkg)){
continue;
}

AppEntry entry=new AppEntry();
entry.pkg=pkg;
entry.label=String.valueOf(info.loadLabel(pm));
entry.info=info;
found.add(entry);
}

for(String pkg:wantedPkgs){
if(pkg==null||pkg.length()==0||!seen.add(pkg)){
continue;
}

try{
android.content.pm.ApplicationInfo appInfo=pm.getApplicationInfo(pkg,0);

AppEntry entry=new AppEntry();
entry.pkg=pkg;
entry.label=String.valueOf(appInfo.loadLabel(pm));
entry.appInfo=appInfo;
found.add(entry);
}catch(Exception notInstalled){
// really uninstalled: pruneRemovedApps takes it out of the rules
}
}

java.util.Collections.sort(
found,
new java.util.Comparator<AppEntry>(){
@Override
public int compare(AppEntry a,AppEntry b){
return a.label.compareToIgnoreCase(b.label);
}
}
);
}catch(Exception e){
AppLog.w("[ERROR] [MainActivity] Loading apps failed: "+e);
}

runOnUiThread(
new Runnable(){
@Override
public void run(){
allApps.clear();
allApps.addAll(found);
appsLoaded=!found.isEmpty();
appsLoading=false;
appsLoadFinished=true;
pruneRemovedApps();
refreshShownApps();
}
}
);
}
}
).start();
}

private void refreshShownApps(){

updateAppListSection();

shownApps.clear();

boolean filtered=selectedCategory.length()>0&&!categoryEditMode;

for(AppEntry entry:allApps){
if(!filtered||isInCategory(selectedCategory,entry.pkg)){
shownApps.add(entry);
}
}

rebuildCategoryLabels();

if(appListAdapter!=null){
appListAdapter.notifyDataSetChanged();
fitAppListHeight();
}

TextView status=(TextView)findViewById(R.id.textview_apps_status);

if(status==null){
return;
}

if(appsLoading||!appsLoadFinished){
status.setText("Loading apps...");
status.setVisibility(View.VISIBLE);
}else if(shownApps.isEmpty()){
if(allApps.isEmpty()){
status.setText("No apps found.");
}else{
status.setText("No apps in this category yet. Tap EDIT to add apps.");
}
status.setVisibility(View.VISIBLE);
revealAppList();
}else if(!appListRevealed){
// keep "Loading apps..." until the list has been laid out, then fade it in
status.setText("Loading apps...");
status.setVisibility(View.VISIBLE);
}else{
status.setVisibility(View.GONE);
}
}

private void updateCategoryButtons(){
View actions=findViewById(R.id.layout_category_actions);
Button edit=(Button)findViewById(R.id.button_category_edit);

if(actions!=null){
actions.setVisibility(selectedCategory.length()>0?View.VISIBLE:View.GONE);
}

if(edit!=null){
edit.setText(categoryEditMode?"DONE":"EDIT");
}
}

private void refreshCategorySpinner(){
Spinner spinner=(Spinner)findViewById(R.id.spinner_category);

if(spinner==null){
return;
}

java.util.List<String> names=getCategoryNames();
String[] items=new String[names.size()+1];
items[0]="ALL";

for(int i=0;i<names.size();i++){
items[i+1]=names.get(i);
}

suppressCategorySpinner=true;
spinner.setAdapter(createSpinnerAdapter(items));
// Spinner width: 160dp in main.xml x CATEGORY_SPINNER_WIDTH_SCALE,
// capped so the "App Categories" label always keeps room on narrow screens
ViewGroup.LayoutParams spinnerParams=spinner.getLayoutParams();
if(spinnerParams!=null){
float screenWidthDp=getResources().getDisplayMetrics().widthPixels/
getResources().getDisplayMetrics().density;
float maxWidthDp=screenWidthDp-48f-115f-42f;
float wantedDp=160f*CATEGORY_SPINNER_WIDTH_SCALE;
spinnerParams.width=dpToPx(Math.round(Math.max(120f,Math.min(wantedDp,maxWidthDp))));
spinner.setLayoutParams(spinnerParams);
}
spinner.setSelection(selectedCategory.length()==0?0:names.indexOf(selectedCategory)+1,false);
suppressCategorySpinner=false;
}

private void hideKeyboard(View view){
try{
android.view.inputmethod.InputMethodManager imm=
(android.view.inputmethod.InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
imm.hideSoftInputFromWindow(view.getWindowToken(),0);
}catch(Exception ignored){}
}

private String validateCategoryName(String name,String allowSame){
if(name.length()==0){
return "Enter a category name";
}

if(name.equalsIgnoreCase("ALL")){
return "ALL is reserved";
}

String existing=findCategoryIgnoreCase(name);

if(existing!=null&&!existing.equals(allowSame)){
return "That category already exists";
}

return null;
}

private void showRenameCategoryDialog(){
final String oldName=selectedCategory;

if(oldName.length()==0){
return;
}

final EditText input=new EditText(this);
input.setSingleLine(true);
input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(24)});
input.setText(oldName);
input.setSelection(oldName.length());

LinearLayout box=new LinearLayout(this);
box.setPadding(dpToPx(20),dpToPx(8),dpToPx(20),0);
box.addView(input,new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
));

new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Rename category")
.setView(box)
.setNegativeButton("Cancel",null)
.setPositiveButton("Rename",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
String newName=input.getText().toString().trim();
String error=validateCategoryName(newName,oldName);

if(error!=null){
Toast.makeText(MainActivity.this,error,Toast.LENGTH_SHORT).show();
return;
}

try{
org.json.JSONObject rebuilt=new org.json.JSONObject();

for(String key:getCategoryNames()){
rebuilt.put(key.equals(oldName)?newName:key,helperCategories.optJSONArray(key));
}

helperCategories=rebuilt;
selectedCategory=newName;
saveHelperData();
refreshCategorySpinner();
refreshShownApps();
}catch(Exception e){
Toast.makeText(MainActivity.this,"Rename failed",Toast.LENGTH_SHORT).show();
}
}
})
.show();
}

private void showDeleteCategoryDialog(){
final String name=selectedCategory;

if(name.length()==0){
return;
}

new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete category")
.setMessage("Delete \""+name+"\"? The apps keep their Auto–Rotation rules.")
.setNegativeButton("Cancel",null)
.setPositiveButton("Delete",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
helperCategories.remove(name);
selectedCategory="";
categoryEditMode=false;
saveHelperData();
refreshCategorySpinner();
updateCategoryButtons();
refreshShownApps();
}
})
.show();
}

// Fades the app list in (150 ms) once it has been loaded and laid out
private void revealAppList(){

if(appListRevealed){
return;
}

appListRevealed=true;

TextView status=(TextView)findViewById(R.id.textview_apps_status);
ListView list=(ListView)findViewById(R.id.listview_apps);

if(status!=null&&!shownApps.isEmpty()){
status.setVisibility(View.GONE);
}

if(list!=null){
list.animate().alpha(1f).setDuration(150L).start();
}
}

private void revealAppListWhenLaidOut(final ListView list){

list.getViewTreeObserver().addOnGlobalLayoutListener(
new android.view.ViewTreeObserver.OnGlobalLayoutListener(){
@Override
public void onGlobalLayout(){
list.getViewTreeObserver().removeOnGlobalLayoutListener(this);
revealAppList();
}
}
);

// Safety net in case no layout pass happens
list.postDelayed(
new Runnable(){
@Override
public void run(){
revealAppList();
}
},
400L
);
}

// Sizes the app list to show every row, so the whole page scrolls instead of the list.
// Only one sample row is built: every row has the same height, except rows that show a
// category label, which are slightly taller.
private boolean fitAppListPending=false;

private void fitAppListHeight(){
final ListView list=(ListView)findViewById(R.id.listview_apps);

if(list==null||appListAdapter==null||fitAppListPending){
return;
}

fitAppListPending=true;
list.setVerticalScrollBarEnabled(false);

list.post(new Runnable(){
@Override
public void run(){
fitAppListPending=false;

int count=shownApps.size();
int total=0;

if(count>0){
int width=list.getWidth();

if(width<=0){
width=getResources().getDisplayMetrics().widthPixels-dpToPx(48);
}

int widthSpec=View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY);
int heightSpec=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);

View sample=appListAdapter.getView(0,null,list);
View[] parts=(View[])sample.getTag();
TextView sampleLabel=(TextView)parts[3];

sampleLabel.setVisibility(View.GONE);
sample.measure(widthSpec,heightSpec);
int plainHeight=sample.getMeasuredHeight();

sampleLabel.setText("Label");
sampleLabel.setVisibility(View.VISIBLE);
sample.measure(widthSpec,heightSpec);
int labelHeight=sample.getMeasuredHeight();

int labeledRows=0;

for(AppEntry entry:shownApps){
if(categoryLabels.get(entry.pkg)!=null){
labeledRows++;
}
}

total=count*plainHeight+labeledRows*(labelHeight-plainHeight);
total+=list.getDividerHeight()*(count-1);
}

ViewGroup.LayoutParams params=list.getLayoutParams();
params.height=total;
list.setLayoutParams(params);

if(!appListRevealed&&appsLoadFinished){
revealAppListWhenLaidOut(list);
}
}
});
}

// Green for ON, red for OFF, default look for NOT SET
private void applyRuleSpinnerStyle(Spinner spinner,int position){
Object last=spinner.getTag();

if(last instanceof Integer&&((Integer)last).intValue()==position){
return;
}

spinner.setTag(Integer.valueOf(position));

spinner.setBackgroundResource(
position==1
?R.drawable.bg_spinner_on
:position==2
?R.drawable.bg_spinner_off
:R.drawable.bg_spinner_rule
);
}

private void setupAutoRotateAppsCard(){

loadHelperData();

final Spinner categorySpinner=(Spinner)findViewById(R.id.spinner_category);
final EditText newCategory=(EditText)findViewById(R.id.edittext_new_category);
ListView listView=(ListView)findViewById(R.id.listview_apps);

if(categorySpinner==null||newCategory==null||listView==null){
return;
}

listView.setAlpha(0f);

refreshCategorySpinner();
updateCategoryButtons();

categorySpinner.setOnItemSelectedListener(
new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){

if(suppressCategorySpinner){
return;
}

java.util.List<String> names=getCategoryNames();
String chosen=position==0||position>names.size()?"":names.get(position-1);

if(chosen.equals(selectedCategory)){
return;
}

selectedCategory=chosen;
categoryEditMode=false;
saveHelperData();
updateCategoryButtons();
refreshShownApps();
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
}
);

findViewById(R.id.button_category_add).setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
String name=newCategory.getText().toString().trim();
String error=validateCategoryName(name,null);

if(error!=null){
Toast.makeText(MainActivity.this,error,Toast.LENGTH_SHORT).show();
return;
}

try{
helperCategories.put(name,new org.json.JSONArray());
}catch(Exception e){
Toast.makeText(MainActivity.this,"Could not add category",Toast.LENGTH_SHORT).show();
return;
}

selectedCategory=name;
categoryEditMode=false;
saveHelperData();
newCategory.setText("");
hideKeyboard(newCategory);
refreshCategorySpinner();
updateCategoryButtons();
refreshShownApps();
}
}
);

findViewById(R.id.button_category_rename).setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
showRenameCategoryDialog();
}
}
);

findViewById(R.id.button_category_delete).setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
showDeleteCategoryDialog();
}
}
);

findViewById(R.id.button_category_edit).setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
categoryEditMode=!categoryEditMode;
updateCategoryButtons();
refreshShownApps();
}
}
);

final ArrayAdapter<String> ruleSpinnerAdapter=
createSpinnerAdapter(new String[]{"NOT SET","ON","OFF"},true);

appListAdapter=new android.widget.BaseAdapter(){

@Override
public int getCount(){
return shownApps.size();
}

@Override
public Object getItem(int position){
return shownApps.get(position);
}

@Override
public long getItemId(int position){
return position;
}

@Override
public View getView(int position,View convertView,ViewGroup parent){

final AppEntry entry=shownApps.get(position);

LinearLayout row;
CheckBox checkBox;
ImageView icon;
TextView name;
TextView categoryText;
Spinner ruleSpinner;

if(convertView==null){
row=new LinearLayout(MainActivity.this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(dpToPx(8),dpToPx(6),dpToPx(4),dpToPx(6));

checkBox=new CheckBox(MainActivity.this);
checkBox.setFocusable(false);
if(Build.VERSION.SDK_INT>=21){
checkBox.setButtonTintList(android.content.res.ColorStateList.valueOf(MENU_GOLD));
}
row.addView(checkBox,new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.WRAP_CONTENT,
ViewGroup.LayoutParams.WRAP_CONTENT
));

icon=new ImageView(MainActivity.this);
LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dpToPx(36),dpToPx(36));
iconParams.setMargins(0,0,dpToPx(10),0);
row.addView(icon,iconParams);

LinearLayout textColumn=new LinearLayout(MainActivity.this);
textColumn.setOrientation(LinearLayout.VERTICAL);

name=new TextView(MainActivity.this);
name.setTextColor(0xFFFFFFFF);
name.setTextSize(TypedValue.COMPLEX_UNIT_SP,14);
name.setSingleLine(true);
name.setEllipsize(android.text.TextUtils.TruncateAt.END);
textColumn.addView(name);

categoryText=new TextView(MainActivity.this);
categoryText.setTextColor(0xFF8FA9C0);
categoryText.setTextSize(TypedValue.COMPLEX_UNIT_SP,11);
categoryText.setSingleLine(true);
categoryText.setEllipsize(android.text.TextUtils.TruncateAt.END);
textColumn.addView(categoryText);

row.addView(textColumn,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

ruleSpinner=new Spinner(MainActivity.this);
ruleSpinner.setBackgroundResource(R.drawable.bg_spinner_rule);
ruleSpinner.setPopupBackgroundDrawable(new ColorDrawable(0xFFE4EAF0));
ruleSpinner.setAdapter(ruleSpinnerAdapter);
ruleSpinner.setTag(Integer.valueOf(0));
row.addView(ruleSpinner,new LinearLayout.LayoutParams(dpToPx(100),dpToPx(32)));

row.setTag(new View[]{checkBox,icon,name,categoryText,ruleSpinner});
}else{
row=(LinearLayout)convertView;
}

View[] views=(View[])row.getTag();
checkBox=(CheckBox)views[0];
icon=(ImageView)views[1];
name=(TextView)views[2];
categoryText=(TextView)views[3];
ruleSpinner=(Spinner)views[4];

bindAppIcon(icon,entry);
name.setText(entry.label);

String labels=categoryLabels.get(entry.pkg);

if(labels==null){
categoryText.setVisibility(View.GONE);
}else{
categoryText.setText(labels);
categoryText.setVisibility(View.VISIBLE);
}

boolean editing=categoryEditMode&&selectedCategory.length()>0;
checkBox.setOnCheckedChangeListener(null);
checkBox.setVisibility(editing?View.VISIBLE:View.GONE);
checkBox.setChecked(editing&&isInCategory(selectedCategory,entry.pkg));
checkBox.setOnCheckedChangeListener(
new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton buttonView,boolean isChecked){
setCategoryMembership(selectedCategory,entry.pkg,isChecked);
saveHelperData();
rebuildCategoryLabels();
notifyDataSetChanged();
fitAppListHeight();
}
}
);

String rule=helperRulesDraft.optString(entry.pkg,"");
ruleSpinner.setOnItemSelectedListener(null);
int ruleIndex=rule.equals("yes")?1:rule.equals("no")?2:0;
ruleSpinner.setSelection(ruleIndex,false);
applyRuleSpinnerStyle(ruleSpinner,ruleIndex);
ruleSpinner.setOnItemSelectedListener(
new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int pos,long id){
applyRuleSpinnerStyle((Spinner)parent,pos);

String chosen=pos==1?"yes":pos==2?"no":"";
String current=helperRulesDraft.optString(entry.pkg,"");

if(chosen.equals(current)){
return;
}

try{
if(chosen.length()==0){
helperRulesDraft.remove(entry.pkg);
}else{
helperRulesDraft.put(entry.pkg,chosen);
}
}catch(Exception ignored){}

// Nothing is saved until APPLY is pressed
updateRuleButtons();
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
}
);

return row;
}
};

listView.setAdapter(appListAdapter);
refreshShownApps();
}

private static final float CATEGORY_SPINNER_WIDTH_SCALE=1.0f;
private static final int REQUEST_EXPORT_HELPER=4101;
private static final int REQUEST_IMPORT_HELPER=4102;

private void startHelperExport(){
try{
Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("application/json");
intent.putExtra(
Intent.EXTRA_TITLE,
"nbw3_helper_backup_"+
new java.text.SimpleDateFormat("yyyy-MM-dd",java.util.Locale.US)
.format(new java.util.Date())+
".json"
);
startActivityForResult(intent,REQUEST_EXPORT_HELPER);
}catch(Exception e){
Toast.makeText(this,"Could not open the save screen",Toast.LENGTH_SHORT).show();
}
}

private void confirmHelperImport(){
new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Import backup")
.setMessage("Importing replaces all current Auto–Rotate rules and categories. Continue?")
.setNegativeButton("Cancel",null)
.setPositiveButton("Choose file",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
try{
Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("*/*");
startActivityForResult(intent,REQUEST_IMPORT_HELPER);
}catch(Exception e){
Toast.makeText(MainActivity.this,"Could not open the file picker",Toast.LENGTH_SHORT).show();
}
}
})
.show();
}

private void writeHelperBackup(Uri uri){
try{
org.json.JSONObject backup=new org.json.JSONObject();
backup.put("type","nbw3_autorotate_helper_backup");
backup.put("version",1);
backup.put(
"exported",
new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",java.util.Locale.US)
.format(new java.util.Date())
);
backup.put("rules",helperRules);
backup.put("categories",helperCategories);

java.io.OutputStream out=getContentResolver().openOutputStream(uri,"wt");

if(out==null){
throw new java.io.IOException("No output stream");
}

try{
out.write(backup.toString(2).getBytes("UTF-8"));
out.flush();
}finally{
out.close();
}

AppLog.w("[INFO] [MainActivity] Helper backup exported...");
Toast.makeText(this,"Backup saved",Toast.LENGTH_SHORT).show();

}catch(Exception e){
AppLog.w("[ERROR] [MainActivity] Helper backup export failed: "+e);
Toast.makeText(this,"Export failed",Toast.LENGTH_SHORT).show();
}
}

private void readHelperBackup(Uri uri){
try{
java.io.InputStream in=getContentResolver().openInputStream(uri);

if(in==null){
throw new java.io.IOException("No input stream");
}

StringBuilder text=new StringBuilder();

try{
java.io.BufferedReader reader=new java.io.BufferedReader(
new java.io.InputStreamReader(in,"UTF-8")
);

char[] buffer=new char[4096];
int read;

while((read=reader.read(buffer))!=-1){
text.append(buffer,0,read);

if(text.length()>2*1024*1024){
throw new java.io.IOException("File too large");
}
}
}finally{
in.close();
}

org.json.JSONObject backup=new org.json.JSONObject(text.toString());

if(!"nbw3_autorotate_helper_backup".equals(backup.optString("type"))){
Toast.makeText(this,"This is not a helper backup file",Toast.LENGTH_LONG).show();
return;
}

org.json.JSONObject rulesIn=backup.optJSONObject("rules");
org.json.JSONObject categoriesIn=backup.optJSONObject("categories");

if(rulesIn==null||categoriesIn==null){
Toast.makeText(this,"The backup file is incomplete",Toast.LENGTH_LONG).show();
return;
}

org.json.JSONObject newRules=new org.json.JSONObject();
java.util.Iterator<String> ruleKeys=rulesIn.keys();

while(ruleKeys.hasNext()){
String pkg=ruleKeys.next();
String value=rulesIn.optString(pkg,"");

if(value.equals("yes")||value.equals("no")){
newRules.put(pkg,value);
}
}

org.json.JSONObject newCategories=new org.json.JSONObject();
java.util.HashSet<String> usedNames=new java.util.HashSet<String>();
java.util.Iterator<String> categoryKeys=categoriesIn.keys();

while(categoryKeys.hasNext()){
String name=categoryKeys.next().trim();

if(name.length()==0||name.equalsIgnoreCase("ALL")||!usedNames.add(name.toLowerCase())){
continue;
}

org.json.JSONArray membersIn=categoriesIn.optJSONArray(name);
org.json.JSONArray members=new org.json.JSONArray();

if(membersIn!=null){
for(int i=0;i<membersIn.length();i++){
String pkg=membersIn.optString(i,"");

if(pkg.length()>0){
members.put(pkg);
}
}
}

newCategories.put(name,members);
}

helperRules=newRules;
helperRulesDraft=copyJson(newRules);
helperCategories=newCategories;
selectedCategory="";
categoryEditMode=false;
saveHelperData();

refreshCategorySpinner();
updateCategoryButtons();
refreshShownApps();

AppLog.w("[INFO] [MainActivity] Helper backup imported...");

Toast.makeText(
this,
"Imported "+newRules.length()+" rules and "+newCategories.length()+" categories",
Toast.LENGTH_LONG
).show();

}catch(Exception e){
AppLog.w("[ERROR] [MainActivity] Helper backup import failed: "+e);
Toast.makeText(this,"Import failed: not a valid backup file",Toast.LENGTH_LONG).show();
}
}

@Override
protected void onActivityResult(int requestCode,int resultCode,Intent data){
super.onActivityResult(requestCode,resultCode,data);

if(handlePageLockResult(requestCode,resultCode)){
return;
}

if(requestCode==ExtraSettingsPage.REQUEST_SAVE_LOGS){
if(extraSettingsPage!=null){
extraSettingsPage.onLogsDestinationPicked(
resultCode==RESULT_OK&&data!=null?data.getData():null
);
}
return;
}

if(requestCode==LastActivityViewer.REQUEST_EXPORT_SHOT){
LastActivityViewer.onExportPicked(this,resultCode==RESULT_OK&&data!=null?data.getData():null);
return;
}

if(requestCode==NotificationHistoryPage.REQUEST_SAVE_BACKUP){
if(notificationHistoryPage!=null){
notificationHistoryPage.onBackupDestinationPicked(
resultCode==RESULT_OK&&data!=null?data.getData():null
);
}
return;
}

if(requestCode==NotificationHistoryPage.REQUEST_SAVE_REPORT){
if(notificationHistoryPage!=null){
notificationHistoryPage.onReportDestinationPicked(
resultCode==RESULT_OK&&data!=null?data.getData():null
);
}
return;
}

if(requestCode==ClipboardHistoryPage.REQUEST_EXPORT||requestCode==ClipboardHistoryPage.REQUEST_IMPORT){
if(clipboardHistoryPage!=null){
Uri picked=resultCode==RESULT_OK&&data!=null?data.getData():null;
if(requestCode==ClipboardHistoryPage.REQUEST_EXPORT){
clipboardHistoryPage.onExportDestinationPicked(picked);
}else{
clipboardHistoryPage.onImportFilePicked(picked);
}
}
return;
}

if(requestCode==WidgetSettingsPage.REQUEST_PICK_FONT){
if(widgetSettingsPage!=null){
widgetSettingsPage.onFontPicked(
resultCode==RESULT_OK&&data!=null?data.getData():null
);
}
return;
}

if(resultCode!=RESULT_OK||data==null||data.getData()==null){
return;
}

if(requestCode==REQUEST_EXPORT_HELPER){
writeHelperBackup(data.getData());
}else if(requestCode==REQUEST_IMPORT_HELPER){
readHelperBackup(data.getData());
}
}

private static final int MENU_COFFEE=1;
private static final int MENU_ABOUT=2;
private static final int MENU_AUTOROTATE=3;
private static final int MENU_PARAMETERS=4;
private static final int MENU_WIDGET_SETTINGS=5;
private static final int MENU_APP_SERVICES=6;
private static final int MENU_HIDE_APP=7;
private static final int MENU_TERMINATE_APP=11;
private static final int MENU_NOTIFICATION_HISTORY=8;
private static final int MENU_FLOATING_BUTTON=9;
private static final int MENU_CLIPBOARD_HISTORY=10;
private static final int MENU_TEXT_COLOR=0xFFFFFFFF;
private static final int MENU_GOLD=0xFFFFC800;
private static final int ABOUT_CYAN=0xFF18C8D0;
// Brighter, bluer color for the dotted border of the About box only
private static final int ABOUT_BORDER_BLUE=0xFF40C4FF;

// Vertical nudge of the gear icon in the overflow menu, in dp (positive = down, negative = up)
private static final float MENU_GEAR_OFFSET_Y_DP=1f;
private static final String COFFEE_URL=AppShortcuts.COFFEE_URL;

private int dpToPx(int dp){
return Math.round(
TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_DIP,
dp,
getResources().getDisplayMetrics()
)
);
}

// Tapping the logo, the app name or the subtitle (exactly the logo and the text, not the empty space of the header bar)
// opens the main App Services page. The 3-dots icon keeps its own tap (the menu).
private void setupHeaderTap(){
View header=findViewById(R.id.header_container);

if(header!=null){
header.setOnClickListener(null);
header.setClickable(false);
}

View.OnClickListener openServices=new View.OnClickListener(){
@Override
public void onClick(View view){
showPage(PAGE_APP_SERVICES);
}
};

int[] ids=new int[]{R.id.imageview_app_icon,R.id.textview_app_title,R.id.textview_app_subtitle};

for(int id:ids){
View target=findViewById(id);

if(target!=null){
target.setClickable(true);
target.setOnClickListener(openServices);
}
}
}

private void setupMenuButton(){

ImageView menuButton=(ImageView)findViewById(R.id.imageview_menu);

if(menuButton==null){
return;
}

menuButton.setClickable(true);

menuButton.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
showAppMenu(view);
}
}
);
}

private void showAppMenu(View anchor){

if(exiting){
return;
}

AppLog.w("[INFO] [MainActivity] App menu opened");

LinearLayout menu=new LinearLayout(this);
menu.setOrientation(LinearLayout.VERTICAL);
menu.setBackgroundResource(R.drawable.bg_menu_dark);
menu.setMinimumWidth(dpToPx(250));
menu.setPadding(
dpToPx(6),
dpToPx(6),
dpToPx(6),
dpToPx(6)
);

final PopupWindow popup=new PopupWindow(
menu,
ViewGroup.LayoutParams.WRAP_CONTENT,
ViewGroup.LayoutParams.WRAP_CONTENT,
true
);

popup.setBackgroundDrawable(
new ColorDrawable(0x00000000)
);

popup.setOutsideTouchable(true);

if(Build.VERSION.SDK_INT>=21){
popup.setElevation(dpToPx(8));
}

Typeface cookie=null;

try{
cookie=Typeface.createFromAsset(
getAssets(),
"fonts/cookie_regular.ttf"
);
}catch(Exception e){
cookie=null;
AppLog.w("[WARN] [MainActivity] assets/fonts/cookie_regular.ttf not found, using default");
}

addMenuItem(menu,popup,R.drawable.ic_app_services,"Main Services",MENU_APP_SERVICES,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_widget,"Widget Settings",MENU_WIDGET_SETTINGS,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_rotate,"Auto–Rotate Tool",MENU_AUTOROTATE,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_history,"Notification History",MENU_NOTIFICATION_HISTORY,null,16);
addMenuItem(menu,popup,R.drawable.ic_clip_paste,"Clipboard History Tool",MENU_CLIPBOARD_HISTORY,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_floating,"Floating Button Settings",MENU_FLOATING_BUTTON,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_params,"Extended App Settings",MENU_PARAMETERS,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_coffee,"Buy Me a Coffee",MENU_COFFEE,cookie,22);
addMenuItem(menu,popup,R.drawable.ic_menu_info,"About the App",MENU_ABOUT,null,16);
addMenuItem(menu,popup,R.drawable.ic_menu_hide,"Hide the App",MENU_HIDE_APP,null,16);
addMenuItem(menu,popup,R.drawable.ic_la_close,"Terminate the App",MENU_TERMINATE_APP,null,16);

popup.showAsDropDown(
anchor,
0,
0,
Gravity.END
);
}

private boolean isMenuItemForCurrentPage(int itemId){
return (itemId==MENU_APP_SERVICES&&currentPage==PAGE_APP_SERVICES)
||(itemId==MENU_WIDGET_SETTINGS&&currentPage==PAGE_WIDGET_SETTINGS)
||(itemId==MENU_AUTOROTATE&&currentPage==PAGE_AUTOROTATE_HELPER)
||(itemId==MENU_PARAMETERS&&currentPage==PAGE_EXTENSIVE_SETTINGS)
||(itemId==MENU_NOTIFICATION_HISTORY&&currentPage==PAGE_NOTIFICATION_HISTORY)
||(itemId==MENU_CLIPBOARD_HISTORY&&currentPage==PAGE_CLIPBOARD_HISTORY)
||(itemId==MENU_FLOATING_BUTTON&&currentPage==PAGE_FLOATING_BUTTON);
}

private void addMenuItem(
LinearLayout menu,
final PopupWindow popup,
int iconResource,
String label,
final int itemId,
Typeface font,
int textSizeSp
){

LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setClickable(true);
row.setPadding(
dpToPx(12),
dpToPx(12),
dpToPx(16),
dpToPx(12)
);

TypedValue background=new TypedValue();

if(
getTheme().resolveAttribute(
android.R.attr.selectableItemBackground,
background,
true
)
){
row.setBackgroundResource(background.resourceId);
}

if(isMenuItemForCurrentPage(itemId)){
GradientDrawable highlight=new GradientDrawable();
highlight.setColor(0x33FFFFFF);
highlight.setCornerRadius(dpToPx(8));
Drawable ripple=row.getBackground();
if(ripple!=null){
row.setBackground(new android.graphics.drawable.LayerDrawable(new Drawable[]{highlight,ripple}));
}else{
row.setBackground(highlight);
}
}

ImageView icon=new ImageView(this);
icon.setImageResource(iconResource);
icon.setColorFilter(MENU_GOLD);

LinearLayout.LayoutParams iconParams=
new LinearLayout.LayoutParams(
dpToPx(24),
dpToPx(24)
);

iconParams.setMargins(
0,
0,
dpToPx(14),
0
);

row.addView(icon,iconParams);

TextView text=new TextView(this);
text.setText(label);
text.setTextColor(MENU_TEXT_COLOR);
if(itemId==MENU_COFFEE){
text.setTypeface(
font!=null?font:Typeface.DEFAULT,
Typeface.BOLD
);
text.setTextColor(MENU_GOLD);
}
text.setTextSize(
TypedValue.COMPLEX_UNIT_SP,
textSizeSp
);

row.addView(
text,
new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.WRAP_CONTENT,
ViewGroup.LayoutParams.WRAP_CONTENT
)
);

row.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
popup.dismiss();
onAppMenuItemSelected(itemId);
}
}
);

menu.addView(
row,
new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
)
);
}

private void onAppMenuItemSelected(int itemId){

if(exiting){
return;
}

if(itemId==MENU_APP_SERVICES){

AppLog.w("[INFO] [MainActivity] Menu: Main Services");
showPage(PAGE_APP_SERVICES);

}else if(itemId==MENU_WIDGET_SETTINGS){

AppLog.w("[INFO] [MainActivity] Menu: Widget Settings");
showPage(PAGE_WIDGET_SETTINGS);

}else if(itemId==MENU_COFFEE){

AppLog.w("[INFO] [MainActivity] Menu: Buy me a coffee");
openCoffeeLink();

}else if(itemId==MENU_ABOUT){

AppLog.w("[INFO] [MainActivity] Menu: About the App");
showAboutDialog();

}else if(itemId==MENU_AUTOROTATE){

AppLog.w("[INFO] [MainActivity] Menu: Auto–Rotate Helper");
showPage(PAGE_AUTOROTATE_HELPER);

}else if(itemId==MENU_PARAMETERS){

AppLog.w("[INFO] [MainActivity] Menu: Extended App Settings");
showPage(PAGE_EXTENSIVE_SETTINGS);

}else if(itemId==MENU_NOTIFICATION_HISTORY){

AppLog.w("[INFO] [MainActivity] Menu: Notification History");
showPage(PAGE_NOTIFICATION_HISTORY);

}else if(itemId==MENU_CLIPBOARD_HISTORY){

AppLog.w("[INFO] [MainActivity] Menu: Clipboard History");
showPage(PAGE_CLIPBOARD_HISTORY);

}else if(itemId==MENU_FLOATING_BUTTON){

AppLog.w("[INFO] [MainActivity] Menu: Floating Button");
showPage(PAGE_FLOATING_BUTTON);

}else if(itemId==MENU_TERMINATE_APP){

AppLog.w("[INFO] [MainActivity] Menu: Terminate the App");
exitApplication();

}else if(itemId==MENU_HIDE_APP){

AppLog.w("[INFO] [MainActivity] Menu: Hide the App");
hideApplication();
}
}

private void openCoffeeLink(){

if(COFFEE_URL.length()==0){

Toast.makeText(
this,
"Coffee link is not set yet",
Toast.LENGTH_SHORT
).show();

return;
}

try{

startActivity(
new Intent(
Intent.ACTION_VIEW,
Uri.parse(COFFEE_URL)
)
);

}catch(Exception e){

Toast.makeText(
this,
"No app can open this link",
Toast.LENGTH_SHORT
).show();
}
}

// About dialog: how long a tapped button or link stays lit before it acts
private static final long ABOUT_FLASH_MS=190L;
private static final int ABOUT_PINK=0xFFFF4394;
private static final int ABOUT_ORANGE=0xFFFFB366;

private void flashAboutButton(final Button button,android.graphics.drawable.GradientDrawable background,int color,final Runnable dismiss,final Runnable then){
button.setTextColor(color);
background.setColor((color&0x00FFFFFF)|0x40000000);
background.setStroke(dpToPx(1),color);
button.postDelayed(new Runnable(){
@Override
public void run(){
if(button.getWindowToken()!=null&&!isFinishing()){
dismiss.run();
then.run();
}
}
},ABOUT_FLASH_MS);
}

// Lights up the tapped email address or number, then runs the action
private void flashAboutLink(View widget,android.text.style.ClickableSpan link,final Runnable then){
if(!(widget instanceof TextView)||!(((TextView)widget).getText() instanceof android.text.Spannable)){
then.run();
return;
}
final android.text.Spannable text=(android.text.Spannable)((TextView)widget).getText();
final android.text.style.ForegroundColorSpan lit=new android.text.style.ForegroundColorSpan(ABOUT_PINK);
text.setSpan(lit,text.getSpanStart(link),text.getSpanEnd(link),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
widget.postDelayed(new Runnable(){
@Override
public void run(){
text.removeSpan(lit);
if(!isFinishing()){
then.run();
}
}
},ABOUT_FLASH_MS);
}

private void showAboutDialog(){

String versionName="unknown";

try{
versionName=getPackageManager()
.getPackageInfo(getPackageName(),0)
.versionName;
}catch(Exception ignored){}

final String email="mi.familiaz2024@gmail.com";
final String title="About the App";
final String reportText=
"(Report an issue!)\n"+
"(Share Feedback!)\n"+
"(Suggest/Request a Feature!)";

final String mainText=
"Battery & Memory Widget App\n\n"+
"Version: "+versionName+".\n"+
"Package: "+getPackageName()+".\n"+
"Android: "+Build.VERSION.RELEASE+" (API "+Build.VERSION.SDK_INT+").\n"+
"App Uptime: "+UptimeTracker.formatSession()+".\n\n";

final String emailLine="Contact: "+email+".";
final String whatsappNumber="+256785962600";
final String whatsappLine="WhatsApp: "+whatsappNumber+".";

final String message=
mainText+emailLine+"\n"+whatsappLine+"\n\n"+reportText;

android.text.SpannableString spannable=
new android.text.SpannableString(message);

int emailLineStart=mainText.length();
int emailStart=emailLineStart+"Contact: ".length();
int reportStart=message.length()-reportText.length();

spannable.setSpan(
new android.text.style.RelativeSizeSpan(0.9f),
emailLineStart,
emailLineStart+emailLine.length(),
android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
);

// The WhatsApp line is the same size as the email line
int whatsappStart=emailLineStart+emailLine.length()+1;

spannable.setSpan(
new android.text.style.RelativeSizeSpan(0.9f),
whatsappStart,
whatsappStart+whatsappLine.length(),
android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
);

// The three feedback lines: 85% size, not clickable
spannable.setSpan(
new android.text.style.RelativeSizeSpan(0.85f),
reportStart,
message.length(),
android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
);

android.text.style.ClickableSpan mailSpan=
new android.text.style.ClickableSpan(){
@Override
public void onClick(View widget){
flashAboutLink(widget,this,new Runnable(){
@Override
public void run(){
try{
Intent mail=new Intent(
Intent.ACTION_SENDTO,
Uri.parse("mailto:")
);
mail.putExtra(Intent.EXTRA_EMAIL,new String[]{email});
mail.putExtra(
Intent.EXTRA_SUBJECT,
"Concerning: NewBatteryWidget3/nbw3"
);
startActivity(mail);
}catch(Exception e){
Toast.makeText(
MainActivity.this,
"No email app found",
Toast.LENGTH_SHORT
).show();
}
}
});
}
};

// WhatsApp's official click-to-chat link: wa.me/ + the number with the country code, digits only
android.text.style.ClickableSpan whatsappSpan=
new android.text.style.ClickableSpan(){
@Override
public void onClick(View widget){
flashAboutLink(widget,this,new Runnable(){
@Override
public void run(){
try{
startActivity(
new Intent(
Intent.ACTION_VIEW,
Uri.parse("https://wa.me/"+whatsappNumber.replaceAll("[^0-9]",""))
)
);
}catch(Exception e){
Toast.makeText(
MainActivity.this,
"No app can open this link",
Toast.LENGTH_SHORT
).show();
}
}
});
}
};

int whatsappNumberStart=whatsappStart+"WhatsApp: ".length();

spannable.setSpan(
whatsappSpan,
whatsappNumberStart,
whatsappNumberStart+whatsappNumber.length(),
android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
);

spannable.setSpan(
mailSpan,
emailStart,
emailStart+email.length(),
android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
);

LinearLayout titleRow=new LinearLayout(this);
titleRow.setOrientation(LinearLayout.HORIZONTAL);
titleRow.setGravity(Gravity.CENTER_VERTICAL);
titleRow.setPadding(
dpToPx(24),
dpToPx(20),
dpToPx(20),
dpToPx(4)
);

TextView titleView=new TextView(this);
titleView.setText(title);
titleView.setTextColor(0xFFFFFFFF);
titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP,20);
titleView.setTypeface(Typeface.DEFAULT_BOLD);

titleRow.addView(
titleView,
new LinearLayout.LayoutParams(
0,
ViewGroup.LayoutParams.WRAP_CONTENT,
1f
)
);

ImageView copyIcon=new ImageView(this);
copyIcon.setImageResource(R.drawable.ic_menu_copy);
copyIcon.setColorFilter(ABOUT_CYAN);
copyIcon.setPadding(
dpToPx(6),
dpToPx(6),
dpToPx(6),
dpToPx(6)
);

copyIcon.setOnClickListener(
new View.OnClickListener(){
@Override
public void onClick(View view){
final ImageView icon=(ImageView)view;
icon.setColorFilter(ABOUT_PINK);
icon.postDelayed(new Runnable(){
@Override
public void run(){
icon.setColorFilter(ABOUT_CYAN);
}
},ABOUT_FLASH_MS);
try{
android.content.ClipboardManager clipboard=
(android.content.ClipboardManager)
getSystemService(Context.CLIPBOARD_SERVICE);

clipboard.setPrimaryClip(
android.content.ClipData.newPlainText(
title,
title+"\n\n"+mainText+emailLine+"\n"+whatsappLine
)
);

Toast.makeText(
MainActivity.this,
"Copied to clipboard",
Toast.LENGTH_SHORT
).show();
}catch(Exception e){
AppLog.w("[WARN] [MainActivity] Copy failed: "+e);
}
}
}
);

titleRow.addView(
copyIcon,
new LinearLayout.LayoutParams(
dpToPx(36),
dpToPx(36)
)
);

// Compact layout: title row, small text and two rounded buttons side by side
titleRow.setPadding(dpToPx(18),dpToPx(12),dpToPx(10),dpToPx(2));
titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP,17);

TextView messageView=new TextView(this);
messageView.setText(spannable);
messageView.setTextColor(0xFFE0E0E0);
messageView.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
messageView.setLineSpacing(0f,1.05f);
messageView.setPadding(dpToPx(18),dpToPx(4),dpToPx(18),dpToPx(8));
messageView.setMovementMethod(android.text.method.LinkMovementMethod.getInstance());
messageView.setLinkTextColor(ABOUT_CYAN);

// Scrolls only if the text ever grows taller than the screen allows
android.widget.ScrollView messageScroll=new android.widget.ScrollView(this);
messageScroll.addView(messageView);

final AlertDialog aboutDialog=new AlertDialog.Builder(
this,
AlertDialog.THEME_DEVICE_DEFAULT_DARK
).create();

// Closes whichever form is showing: the dialog or the floating window
final Runnable dismissAbout=new Runnable(){
@Override
public void run(){
if(aboutDialog.isShowing()){
aboutDialog.dismiss();
}else{
closeAboutWindow();
}
}
};

// Buttons: outlined "Check for Updates" (cyan) and outlined "Close" (same cyan)
Button updateButton=new Button(this);
updateButton.setText("Check for Updates");
updateButton.setAllCaps(false);
updateButton.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
updateButton.setTextColor(ABOUT_CYAN);
updateButton.setPadding(dpToPx(8),0,dpToPx(8),0);
final android.graphics.drawable.GradientDrawable updateBg=new android.graphics.drawable.GradientDrawable();
updateBg.setColor(0x00000000);
updateBg.setCornerRadius(dpToPx(18));
updateBg.setStroke(dpToPx(1),ABOUT_CYAN);
updateButton.setBackgroundDrawable(updateBg);

Button closeButton=new Button(this);
closeButton.setText("Close");
closeButton.setAllCaps(false);
closeButton.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
closeButton.setTextColor(ABOUT_CYAN);
closeButton.setPadding(dpToPx(8),0,dpToPx(8),0);
final android.graphics.drawable.GradientDrawable closeBg=new android.graphics.drawable.GradientDrawable();
closeBg.setColor(0x00000000);
closeBg.setCornerRadius(dpToPx(18));
closeBg.setStroke(dpToPx(1),ABOUT_CYAN);
closeButton.setBackgroundDrawable(closeBg);

final Button update=updateButton;
final Button close=closeButton;
updateButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){
update.setClickable(false);
close.setClickable(false);
flashAboutButton(update,updateBg,ABOUT_PINK,dismissAbout,new Runnable(){
@Override
public void run(){
// The floating window can be used over other apps, and the update check needs the app in front
try{
startActivity(new Intent(MainActivity.this,MainActivity.class)
.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT|Intent.FLAG_ACTIVITY_SINGLE_TOP));
}catch(Exception e){
AppLog.w("[WARN] [MainActivity] Could not bring app forward: "+e);
}
startUpdateCheck();
}
});
}
});
closeButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View view){
update.setClickable(false);
close.setClickable(false);
flashAboutButton(close,closeBg,ABOUT_ORANGE,dismissAbout,new Runnable(){
@Override
public void run(){
}
});
}
});

LinearLayout buttonRow=new LinearLayout(this);
buttonRow.setOrientation(LinearLayout.HORIZONTAL);
buttonRow.setGravity(Gravity.CENTER_VERTICAL);
buttonRow.setPadding(dpToPx(14),dpToPx(2),dpToPx(14),dpToPx(12));

LinearLayout.LayoutParams updateParams=new LinearLayout.LayoutParams(0,dpToPx(36),1.4f);
updateParams.rightMargin=dpToPx(5);
buttonRow.addView(updateButton,updateParams);

LinearLayout.LayoutParams closeParams=new LinearLayout.LayoutParams(0,dpToPx(36),1f);
closeParams.leftMargin=dpToPx(5);
buttonRow.addView(closeButton,closeParams);

LinearLayout aboutRoot=new LinearLayout(this){
@Override
public boolean dispatchKeyEvent(android.view.KeyEvent event){
// Floating window only (the dialog handles Back by itself)
if(aboutFloating==this&&event.getKeyCode()==android.view.KeyEvent.KEYCODE_BACK){
if(event.getAction()==android.view.KeyEvent.ACTION_UP&&!event.isCanceled()){
dismissAbout.run();
}
return true;
}
return super.dispatchKeyEvent(event);
}
};
aboutRoot.setOrientation(LinearLayout.VERTICAL);
aboutRoot.addView(titleRow);
aboutRoot.addView(messageScroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
aboutRoot.addView(buttonRow);

closeAboutWindow();
// Draw over apps granted: floating window. Otherwise (or if it fails): the dialog as before
if((Build.VERSION.SDK_INT<23||Settings.canDrawOverlays(this))
&&showAboutWindow(aboutRoot,titleRow,messageScroll,dismissAbout)){
return;
}

aboutDialog.setView(aboutRoot,0,0,0,0);
aboutDialog.show();

android.view.Window aboutWindow=aboutDialog.getWindow();

if(aboutWindow!=null){
// 90% opaque dark grey panel with a bright blue dotted border (tiny dots: 1 dp dots, 1 dp gaps)
android.graphics.drawable.GradientDrawable aboutBorder=
new android.graphics.drawable.GradientDrawable();
aboutBorder.setColor(0xE6424242);
aboutBorder.setCornerRadius(dpToPx(4));
aboutBorder.setStroke(dpToPx(1),ABOUT_BORDER_BLUE,dpToPx(1),dpToPx(1));
aboutWindow.setBackgroundDrawable(aboutBorder);
// Dashed strokes are only drawn by the software renderer on older Android versions
aboutWindow.getDecorView().setLayerType(View.LAYER_TYPE_SOFTWARE,null);

// Not full width: about 80% of the screen, never wider than 320 dp; as tall as the text needs (at most 80% of the screen)
android.util.DisplayMetrics aboutMetrics=getResources().getDisplayMetrics();
int aboutWidth=Math.min((int)(aboutMetrics.widthPixels*0.80f),dpToPx(320));
aboutWindow.setLayout(aboutWidth,ViewGroup.LayoutParams.WRAP_CONTENT);
aboutWindow.setGravity(Gravity.CENTER);
aboutWindow.setDimAmount(0.55f);
}
}

private View aboutFloating;

private void closeAboutWindow(){
if(aboutFloating==null){
return;
}
try{
((android.view.WindowManager)getApplicationContext().getSystemService(Context.WINDOW_SERVICE))
.removeView(aboutFloating);
}catch(Exception e){
AppLog.w("[WARN] [MainActivity] About window remove failed: "+e);
}
aboutFloating=null;
}

private boolean showAboutWindow(final LinearLayout root,LinearLayout titleRow,
android.widget.ScrollView scroll,final Runnable dismiss){

android.graphics.drawable.GradientDrawable border=new android.graphics.drawable.GradientDrawable();
border.setColor(0xE6424242);
border.setCornerRadius(dpToPx(4));
border.setStroke(dpToPx(1),ABOUT_BORDER_BLUE,dpToPx(1),dpToPx(1));
root.setBackgroundDrawable(border);
root.setLayerType(View.LAYER_TYPE_SOFTWARE,null);

final android.util.DisplayMetrics metrics=getResources().getDisplayMetrics();
final int width=Math.min((int)(metrics.widthPixels*0.80f),dpToPx(320));
root.measure(
View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
int height=root.getMeasuredHeight();
int maxHeight=(int)(metrics.heightPixels*0.80f);
ViewGroup.LayoutParams oldScrollParams=scroll.getLayoutParams();
if(height>maxHeight){
height=maxHeight;
scroll.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
}

final android.view.WindowManager manager=
(android.view.WindowManager)getApplicationContext().getSystemService(Context.WINDOW_SERVICE);
final android.view.WindowManager.LayoutParams params=new android.view.WindowManager.LayoutParams(
width,
height,
Build.VERSION.SDK_INT>=26
?android.view.WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:android.view.WindowManager.LayoutParams.TYPE_PHONE,
android.view.WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
android.graphics.PixelFormat.TRANSLUCENT);
params.gravity=Gravity.TOP|Gravity.LEFT;
params.x=(metrics.widthPixels-width)/2;
params.y=(metrics.heightPixels-height)/2;

final int windowHeight=height;
titleRow.setOnTouchListener(new View.OnTouchListener(){
private float downX;
private float downY;
private int startX;
private int startY;
@Override
public boolean onTouch(View view,android.view.MotionEvent event){
if(event.getAction()==android.view.MotionEvent.ACTION_DOWN){
downX=event.getRawX();
downY=event.getRawY();
startX=params.x;
startY=params.y;
}else if(event.getAction()==android.view.MotionEvent.ACTION_MOVE&&root.getWindowToken()!=null){
android.util.DisplayMetrics now=getResources().getDisplayMetrics();
params.x=Math.max(0,Math.min(now.widthPixels-width,startX+(int)(event.getRawX()-downX)));
params.y=Math.max(0,Math.min(now.heightPixels-windowHeight,startY+(int)(event.getRawY()-downY)));
manager.updateViewLayout(root,params);
}
return true;
}
});

try{
manager.addView(root,params);
aboutFloating=root;
return true;
}catch(Exception e){
AppLog.w("[WARN] [MainActivity] Floating About failed, using dialog: "+e);
titleRow.setOnTouchListener(null);
root.setBackgroundDrawable(null);
root.setLayerType(View.LAYER_TYPE_NONE,null);
scroll.setLayoutParams(oldScrollParams);
return false;
}
}

private void startUpdateCheck(){
final Handler handler=new Handler(Looper.getMainLooper());
final TextView loadingText=new TextView(this);
loadingText.setText("Loading");
loadingText.setTextColor(0xFFFFFFFF);
loadingText.setTextSize(16f);
loadingText.setPadding(dpToPx(24),dpToPx(18),dpToPx(24),dpToPx(18));
final AlertDialog loadingDialog=new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setView(loadingText)
.create();
loadingDialog.setCancelable(false);
loadingDialog.show();
final int[] dots=new int[]{0};
final Runnable animate=new Runnable(){
@Override
public void run(){
if(!loadingDialog.isShowing()){
return;
}
String suffix="";
for(int i=0;i<dots[0];i++){
suffix+=".";
}
loadingText.setText("Loading"+suffix);
dots[0]=(dots[0]+1)%4;
handler.postDelayed(this,250L);
}
};
handler.post(animate);
final Runnable autoClose=new Runnable(){
@Override
public void run(){
if(loadingDialog.isShowing()){
loadingDialog.dismiss();
}
}
};
handler.postDelayed(autoClose,3000L);

new Thread(new Runnable(){
@Override
public void run(){
String md5=null;
String versionName="unknown";
int versionCode=0;
String error=null;
File apkCopy=null;
try{
android.content.pm.PackageInfo info=getPackageManager().getPackageInfo(getPackageName(),0);
versionName=info.versionName==null?"unknown":info.versionName;
versionCode=info.versionCode;
String sourcePath=info.applicationInfo.sourceDir;
File tempDir=getExternalFilesDir("tmp");
if(tempDir==null){
tempDir=new File(getFilesDir(),"tmp");
}
if(!tempDir.exists()&&!tempDir.mkdirs()){
throw new java.io.IOException("Could not create temporary directory");
}
apkCopy=new File(tempDir,"nbw3_update_check.apk");
InputStream in=new FileInputStream(sourcePath);
FileOutputStream out=new FileOutputStream(apkCopy);
try{
byte[] buffer=new byte[16384];
int count;
while((count=in.read(buffer))!=-1){
out.write(buffer,0,count);
}
out.flush();
}finally{
try{in.close();}catch(Exception ignored){}
try{out.close();}catch(Exception ignored){}
}
MessageDigest digest=MessageDigest.getInstance("MD5");
InputStream hashIn=new FileInputStream(apkCopy);
try{
byte[] buffer=new byte[16384];
int count;
while((count=hashIn.read(buffer))!=-1){
digest.update(buffer,0,count);
}
}finally{
hashIn.close();
}
byte[] bytes=digest.digest();
StringBuilder hex=new StringBuilder();
for(int i=0;i<bytes.length;i++){
hex.append(String.format(java.util.Locale.US,"%02x",bytes[i]&0xff));
}
md5=hex.toString();
}catch(Exception e){
error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();
}finally{
if(apkCopy!=null&&apkCopy.exists()){
apkCopy.delete();
}
}
final String resultMd5=md5;
final String resultVersion=versionName;
final int resultCode=versionCode;
final String resultError=error;
handler.removeCallbacks(autoClose);
handler.removeCallbacks(animate);
runOnUiThread(new Runnable(){
@Override
public void run(){
if(loadingDialog.isShowing()){
loadingDialog.dismiss();
}
if(resultMd5==null){
Toast.makeText(MainActivity.this,"Could not check for updates: "+resultError,Toast.LENGTH_LONG).show();
return;
}
try{
String url="https://redir.x10.mx/7/?version="+URLEncoder.encode(resultVersion,"UTF-8")+
"&vc="+resultCode+"&md5="+resultMd5+
"&package="+URLEncoder.encode(getPackageName(),"UTF-8");
Intent browser=new Intent(Intent.ACTION_VIEW,Uri.parse(url));
startActivity(browser);
}catch(Exception e){
Toast.makeText(MainActivity.this,"No browser found to check for updates",Toast.LENGTH_LONG).show();
}
}
});
}
}).start();
}

private void updateRootSetupButtonState(){

if(rootSetupButton==null){
return;
}

boolean rootOn=
rootAccessSwitch!=null&&
rootAccessSwitch.isChecked();

boolean usable=rootOn&&!rootSetupRunning;

rootSetupButton.setEnabled(usable);
rootSetupButton.setClickable(usable);
rootSetupButton.setAlpha(usable?1f:0.4f);
}

private void setRootSetupBusy(boolean busy){

rootSetupRunning=busy;

updateRootSetupButtonState();
}

private String buildRootSetupToastText(){

boolean notificationEnabled=isServiceEnabled(SERVICE_NOTIFICATION);
boolean widgetEnabled=isServiceEnabled(SERVICE_WIDGET);
boolean timeEnabled=isServiceEnabled(SERVICE_TIME);

return "Attempting to use Root Access for the following...\n"+
"Battery & Memory Notification Service = "+(notificationEnabled?"on":"off")+"\n"+
"Battery & Memory Widget Service = "+(widgetEnabled?"on":"off")+"\n"+
"Time Announcer Service = "+(timeEnabled?"on":"off")+"\n"+
"Notification Permission = grant\n"+
"Battery Optimization = whitelist\n"+
"Overlay, Do Not Disturb, Write Settings, Usage Access = grant\n"+
"Accessibility (Touch & App Detector, Copy Screen Text, Clipboard Reader) = turn on";
}

private void onRootSetupButtonClicked(){

if(exiting||rootSetupRunning){
return;
}

AppLog.w("[INFO] [MainActivity] Root setup button pressed");

if(rootAccessSwitch==null||!rootAccessSwitch.isChecked()){

AppLog.w("[INFO] [MainActivity] Root setup ignored because the root access switch is off");

return;
}

Toast.makeText(
this,
buildRootSetupToastText(),
Toast.LENGTH_SHORT
).show();

startRootSetup();
}

private void startRootSetup(){

// Only the run started by the APK update check reports to the dialog
final RootSetupListener listener=startupRootListener;
startupRootListener=null;

rootSetupRunGeneration++;

final int runGeneration=rootSetupRunGeneration;

setRootSetupBusy(true);

if(rootSetupFailsafe!=null){
rootHandler.removeCallbacks(rootSetupFailsafe);
}

rootSetupFailsafe=new Runnable(){
@Override
public void run(){

if(runGeneration!=rootSetupRunGeneration){
return;
}

AppLog.w("[ERROR] [MainActivity] Root setup timed out");

rootSetupRunGeneration++;

java.lang.Process stuckProcess=rootSetupProcess;

if(stuckProcess!=null){

try{
stuckProcess.destroy();
}catch(Exception ignored){}
}

rootSetupProcess=null;

setRootSetupBusy(false);

if(listener!=null){
listener.onStatus("Root setup",false," (timed out)");
listener.onFinished(true,false);
}

if(exiting||
isFinishing()||
isDestroyed()){
return;
}

if(listener==null){
Toast.makeText(
MainActivity.this,
"Root setup timed out. Root Access may not have responded.",
Toast.LENGTH_LONG
).show();
}

refreshAllStatuses();
}
};

rootHandler.postDelayed(
rootSetupFailsafe,
ROOT_SETUP_TIMEOUT
);

AppLog.w("[INFO] [MainActivity] Starting root setup");

new Thread(
new Runnable(){
@Override
public void run(){

java.lang.Process process=null;
java.io.DataOutputStream output=null;
java.io.BufferedReader reader=null;
java.io.BufferedReader errorReader=null;

StringBuilder commandOutput=
new StringBuilder();

StringBuilder failedSteps=
new StringBuilder();

int exitCode=-1;
boolean rootConfirmed=false;
boolean rootUnavailable=false;
String errorMessage=null;

String packageName=getPackageName();

SharedPreferences prefs=prefs();

boolean notificationEnabled=
prefs.getBoolean(
KEY_NOTIFICATION_SERVICE_ENABLED,
true
);

boolean widgetEnabled=
prefs.getBoolean(
KEY_WIDGET_SERVICE_ENABLED,
true
);

boolean announceTimeEnabled=
prefs.getBoolean(
KEY_ANNOUNCE_TIME_ENABLED,
true
);

boolean widgetComponentDisabled=false;

try{

int componentState=getPackageManager().getComponentEnabledSetting(
new ComponentName(
MainActivity.this,
BatteryMemoryWidgetProvider.class
)
);

widgetComponentDisabled=
componentState==PackageManager.COMPONENT_ENABLED_STATE_DISABLED||
componentState==PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;

}catch(Exception ignored){}

String appCode=getAppCode().toUpperCase(java.util.Locale.US);

String rootReadyMarker=appCode+"_ROOT_READY";
String notificationMarker=appCode+"_NOTIFICATION_DONE";
String serviceMarker=appCode+"_SERVICE_DONE";
String timeAnnouncerMarker=appCode+"_TIME_ANNOUNCER_DONE";
String widgetMarker=appCode+"_WIDGET_DONE";
String widgetRefreshMarker=appCode+"_WIDGET_REFRESH_DONE";
String optimizationMarker=appCode+"_OPTIMIZATION_DONE";
String exactAlarmMarker=appCode+"_EXACT_ALARM_DONE";
String storageReadMarker=appCode+"_STORAGE_READ_DONE";
String storageWriteMarker=appCode+"_STORAGE_WRITE_DONE";
String allFilesMarker=appCode+"_ALL_FILES_DONE";
String runInBackgroundMarker=appCode+"_RUN_IN_BACKGROUND_DONE";
String runAnyInBackgroundMarker=appCode+"_RUN_ANY_IN_BACKGROUND_DONE";
String standbyBucketMarker=appCode+"_STANDBY_BUCKET_DONE";
String restrictedMarker=appCode+"_RESTRICTED_SETTINGS_DONE";
String overlayMarker=appCode+"_OVERLAY_DONE";
String dndMarker=appCode+"_DND_DONE";
String writeSettingsMarker=appCode+"_WRITE_SETTINGS_DONE";
String usageMarker=appCode+"_USAGE_ACCESS_DONE";
String captureMarker=appCode+"_SCREEN_CAPTURE_DONE";
String touchAccMarker=appCode+"_TOUCH_ACCESSIBILITY_DONE";
String screenTextAccMarker=appCode+"_SCREEN_TEXT_ACCESSIBILITY_DONE";
String clipboardReadMarker=appCode+"_CLIPBOARD_READ_DONE";
String clipboardReaderAccMarker=appCode+"_CLIPBOARD_READER_ACCESSIBILITY_DONE";
String secureSettingsMarker=appCode+"_SECURE_SETTINGS_DONE";
String locationMarker=appCode+"_LOCATION_DONE";
String backgroundLocationMarker=appCode+"_BACKGROUND_LOCATION_DONE";

String[] markers={
notificationMarker,
exactAlarmMarker,
storageReadMarker,
storageWriteMarker,
allFilesMarker,
runInBackgroundMarker,
runAnyInBackgroundMarker,
standbyBucketMarker,
restrictedMarker,
overlayMarker,
dndMarker,
writeSettingsMarker,
usageMarker,
captureMarker,
touchAccMarker,
screenTextAccMarker,
clipboardReadMarker,
clipboardReaderAccMarker,
serviceMarker,
timeAnnouncerMarker,
widgetMarker,
widgetRefreshMarker,
optimizationMarker,
secureSettingsMarker,
locationMarker,
backgroundLocationMarker
};

String[] labels={
"notification permission",
"exact alarm permission",
"storage read permission",
"storage write permission",
"all files access",
"background run access",
"unrestricted background access",
"standby bucket",
"restricted settings",
"display over other apps",
"do not disturb access",
"modify system settings",
"usage access",
"screen capture access",
"touch and app detector accessibility",
"copy screen text accessibility",
"clipboard background read",
"clipboard reader accessibility",
"notification service",
"time announcer service",
"widget registration",
"widget refresh",
"battery optimization",
"write secure settings",
"location permission",
"background location permission"
};

// Names shown in the APP APK UPDATE DETECTED! dialog (same order as the markers above)
String[] dialogLabels={
"App Notifications",
"Exact Alarm Permissions",
"Storage Read Permissions",
"Storage Write Permissions",
"All Files Permissions",
"Run In Background",
"Run Any In Background",
"Standby Bucket",
"Restricted settings allowed",
"Display over other apps",
"Do Not Disturb access",
"Write Settings",
"Usage Access",
"Screenshot Capture",
"Touch & App Detector (Accessibility)",
"Copy Screen Text (Accessibility)",
"Clipboard Background Read",
"Clipboard Reader (Accessibility)",
"Battery & Memory Notification Service",
"Time Announcer Service",
"Widget Registration",
"Widget Refresh",
"Battery whitelist",
"Write Secure Settings",
"Location Permissions",
"Background Location"
};

try{

AppLog.w(
"[INFO] [MainActivity] Root setup package: "+
packageName
);

process=new ProcessBuilder("su")
.redirectErrorStream(true)
.start();

rootSetupProcess=process;

output=new java.io.DataOutputStream(
process.getOutputStream()
);

reader=new java.io.BufferedReader(
new java.io.InputStreamReader(
process.getInputStream()
)
);

errorReader=new java.io.BufferedReader(
new java.io.InputStreamReader(
process.getErrorStream()
)
);

output.writeBytes("id\n");

output.writeBytes(
"echo "+rootReadyMarker+"\n"
);

output.flush();

String line;
boolean ready=false;

while((line=reader.readLine())!=null){

if(line.contains("uid=0")){
rootConfirmed=true;
}

if(line.contains(rootReadyMarker)){
ready=true;
break;
}
}

if(!rootConfirmed||!ready){

throw new java.io.IOException(
"Root shell was not confirmed."
);
}

AppLog.w("[INFO] [MainActivity] Root shell confirmed; executing root setup commands");

if(Build.VERSION.SDK_INT>=33){

output.writeBytes(
"pm grant "+
packageName+
" android.permission.POST_NOTIFICATIONS\n"
);

output.writeBytes(
"echo "+
notificationMarker+
":$?\n"
);

}else{

output.writeBytes(
"echo "+
notificationMarker+
":0\n"
);
}

// Permissions the Floating Multi-action Button and the helpers need
if(Build.VERSION.SDK_INT>=33){

// Takes the "restricted settings" lock off first (apps installed from a file)
output.writeBytes("cmd appops set "+packageName+" ACCESS_RESTRICTED_SETTINGS allow\n");
output.writeBytes("echo "+restrictedMarker+":$?\n");

}else{
output.writeBytes("echo "+restrictedMarker+":0\n");
}

output.writeBytes("cmd appops set "+packageName+" SYSTEM_ALERT_WINDOW allow\n");
output.writeBytes("echo "+overlayMarker+":$?\n");

if(Build.VERSION.SDK_INT>=28){
output.writeBytes("cmd notification allow_dnd "+packageName+"\n");
output.writeBytes("echo "+dndMarker+":$?\n");
}else{
output.writeBytes("echo "+dndMarker+":0\n");
}

output.writeBytes("cmd appops set "+packageName+" WRITE_SETTINGS allow\n");
output.writeBytes("echo "+writeSettingsMarker+":$?\n");

// Lets the app change secure settings itself (needs the permission in the manifest)
output.writeBytes("pm grant "+packageName+" android.permission.WRITE_SECURE_SETTINGS\n");
output.writeBytes("echo "+secureSettingsMarker+":$?\n");

output.writeBytes("cmd appops set "+packageName+" GET_USAGE_STATS allow\n");
output.writeBytes("echo "+usageMarker+":$?\n");

// Android may still ask for the screen capture once; this only tries to skip that question
output.writeBytes("cmd appops set "+packageName+" PROJECT_MEDIA allow\n");
output.writeBytes("echo "+captureMarker+":$?\n");

output.writeBytes(accessibilityEnableScript(new ComponentName(MainActivity.this,TouchAppDetectService.class))+"\n");
output.writeBytes("echo "+touchAccMarker+":$?\n");

output.writeBytes(accessibilityEnableScript(new ComponentName(MainActivity.this,ScreenTextService.class))+"\n");
output.writeBytes("echo "+screenTextAccMarker+":$?\n");

// Clipboard History: the background read app-op and the Clipboard Reader accessibility service (Android 10+ only)
if(Build.VERSION.SDK_INT>=29){
output.writeBytes("cmd appops set "+packageName+" READ_CLIPBOARD allow\n");
output.writeBytes("echo "+clipboardReadMarker+":$?\n");

output.writeBytes(accessibilityEnableScript(new ComponentName(MainActivity.this,ClipboardReaderService.class))+"\n");
output.writeBytes("echo "+clipboardReaderAccMarker+":$?\n");
}else{
output.writeBytes("echo "+clipboardReadMarker+":0\n");
output.writeBytes("echo "+clipboardReaderAccMarker+":0\n");
}

if(Build.VERSION.SDK_INT>=31){

AppLog.w("[INFO] [MainActivity] Root setup granting exact alarm access");

output.writeBytes(
"cmd appops set "+
packageName+
" SCHEDULE_EXACT_ALARM allow\n"
);

output.writeBytes(
"echo "+
exactAlarmMarker+
":$?\n"
);

}else{

output.writeBytes(
"echo "+
exactAlarmMarker+
":0\n"
);
}

// Location for the GPS in the screenshots' EXIF data
if(Build.VERSION.SDK_INT>=23){
output.writeBytes("pm grant "+packageName+" android.permission.ACCESS_FINE_LOCATION && pm grant "+packageName+" android.permission.ACCESS_COARSE_LOCATION\n");
output.writeBytes("echo "+locationMarker+":$?\n");
}else{
output.writeBytes("echo "+locationMarker+":0\n");
}

if(Build.VERSION.SDK_INT>=29){
output.writeBytes("pm grant "+packageName+" android.permission.ACCESS_BACKGROUND_LOCATION\n");
output.writeBytes("echo "+backgroundLocationMarker+":$?\n");
}else{
output.writeBytes("echo "+backgroundLocationMarker+":0\n");
}

if(Build.VERSION.SDK_INT>=23){

boolean storageGrantTolerant=Build.VERSION.SDK_INT>=33;

AppLog.w("[INFO] [MainActivity] Root setup granting storage permissions");

output.writeBytes(
"pm grant "+
packageName+
" android.permission.READ_EXTERNAL_STORAGE\n"
);

output.writeBytes(
"echo "+
storageReadMarker+
(storageGrantTolerant?":0":":$?")+
"\n"
);

output.writeBytes(
"pm grant "+
packageName+
" android.permission.WRITE_EXTERNAL_STORAGE\n"
);

output.writeBytes(
"echo "+
storageWriteMarker+
(storageGrantTolerant?":0":":$?")+
"\n"
);

}else{

output.writeBytes(
"echo "+
storageReadMarker+
":0\n"
);

output.writeBytes(
"echo "+
storageWriteMarker+
":0\n"
);
}

if(Build.VERSION.SDK_INT>=30){

AppLog.w("[INFO] [MainActivity] Root setup granting all files access");

output.writeBytes(
"cmd appops set "+
packageName+
" MANAGE_EXTERNAL_STORAGE allow\n"
);

output.writeBytes(
"echo "+
allFilesMarker+
":$?\n"
);

}else{

output.writeBytes(
"echo "+
allFilesMarker+
":0\n"
);
}

if(Build.VERSION.SDK_INT>=26){

AppLog.w("[INFO] [MainActivity] Root setup forcing background run access");

output.writeBytes(
"cmd appops set "+
packageName+
" RUN_IN_BACKGROUND allow\n"
);

output.writeBytes(
"echo "+
runInBackgroundMarker+
":$?\n"
);

}else{

output.writeBytes(
"echo "+
runInBackgroundMarker+
":0\n"
);
}

if(Build.VERSION.SDK_INT>=28){

output.writeBytes(
"cmd appops set "+
packageName+
" RUN_ANY_IN_BACKGROUND allow\n"
);

output.writeBytes(
"echo "+
runAnyInBackgroundMarker+
":$?\n"
);

output.writeBytes(
"am set-standby-bucket "+
packageName+
" active\n"
);

output.writeBytes(
"echo "+
standbyBucketMarker+
":$?\n"
);

}else{

output.writeBytes(
"echo "+
runAnyInBackgroundMarker+
":0\n"
);

output.writeBytes(
"echo "+
standbyBucketMarker+
":0\n"
);
}

if(notificationEnabled){

output.writeBytes(
(Build.VERSION.SDK_INT>=26?"am start-foreground-service -n ":"am startservice -n ")+
packageName+
"/.BatteryForegroundService\n"
);

output.writeBytes(
"echo "+
serviceMarker+
":$?\n"
);

}else{

AppLog.w("[INFO] [MainActivity] Notification service is disabled; skipping root BatteryForegroundService start");
}

if(announceTimeEnabled){

AppLog.w("[INFO] [MainActivity] Root setup will start TimeAnnouncerService");

output.writeBytes(
"am startservice -n "+
packageName+
"/.TimeAnnouncerService\n"
);

output.writeBytes(
"echo "+
timeAnnouncerMarker+
":$?\n"
);

}else{

AppLog.w("[INFO] [MainActivity] Time announcer is disabled; skipping root TimeAnnouncerService start");
}

if(widgetEnabled){

if(widgetComponentDisabled){

AppLog.w("[INFO] [MainActivity] Widget receiver is disabled; enabling it (the app may restart once)");

output.writeBytes(
"pm enable "+
packageName+
"/.BatteryMemoryWidgetProvider\n"
);

output.writeBytes(
"echo "+
widgetMarker+
":$?\n"
);

}else{

output.writeBytes(
"echo "+
widgetMarker+
":0\n"
);
}

output.writeBytes(
"am broadcast -n "+
packageName+
"/.BatteryMemoryWidgetProvider -a "+
ACTION_START_WIDGET_UPDATES+
"\n"
);

output.writeBytes(
"echo "+
widgetRefreshMarker+
":$?\n"
);

}else{

AppLog.w("[INFO] [MainActivity] Widget service is disabled; skipping root widget registration");
}

output.writeBytes(
(Build.VERSION.SDK_INT>=24?"cmd deviceidle whitelist +":"dumpsys deviceidle whitelist +")+
packageName+
"\n"
);

output.writeBytes(
"echo "+
optimizationMarker+
":$?\n"
);

output.writeBytes("exit\n");

output.flush();

if(listener!=null){
listener.onTotal(markers.length);
}

while((line=reader.readLine())!=null){

commandOutput.append(
line
).append('\n');

// Live status for the APP APK UPDATE DETECTED! dialog
if(listener!=null){

final String trimmedLine=line.trim();

for(int i=0;i<markers.length;i++){

if(trimmedLine.startsWith(markers[i]+":")){

final boolean stepOk=trimmedLine.equals(markers[i]+":0");
final String stepLabel=dialogLabels[i];
final String stepNote=(stepOk&&markers[i].equals(captureMarker))?" (Android may still ask once)":"";

runOnUiThread(new Runnable(){
@Override
public void run(){
listener.onStatus(stepLabel,stepOk,stepNote);
}
});

break;
}
}
}
}

exitCode=process.waitFor();

AppLog.w(
"[INFO] [MainActivity] Root setup finished with exit code="+
exitCode
);

if(commandOutput.length()>0){

AppLog.w(
"[INFO] [MainActivity] Root setup output: "+
commandOutput.toString().trim()
);
}

String[] outputLines=commandOutput.toString().split("\n");

for(String outputLine:outputLines){

String trimmed=outputLine.trim();

for(int i=0;i<markers.length;i++){

if(
trimmed.startsWith(markers[i]+":")&&
!trimmed.equals(markers[i]+":0")
){

if(failedSteps.length()>0){
failedSteps.append(", ");
}

failedSteps.append(labels[i]);
}
}
}

}catch(Exception e){

if(!rootConfirmed){
rootUnavailable=true;
}

errorMessage=
e.getMessage()==null
?"Unknown error"
:e.getMessage();

commandOutput.append(
"Root setup error: "
).append(
errorMessage
).append('\n');

AppLog.w(
"[ERROR] [MainActivity] Root setup failed: "+
e.getMessage()
);

}finally{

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
if(errorReader!=null){
errorReader.close();
}
}catch(Exception ignored){}

if(process!=null){
process.destroy();
}
}

if(rootConfirmed){
AppLog.reinit(MainActivity.this);
}

final String message;

if(rootUnavailable){

message="Root Access is not available or was denied on this device.";

}else if(errorMessage!=null){

message="Root setup failed: "+errorMessage;

}else if(failedSteps.length()>0){

message="Root setup finished, but these steps reported errors: "+failedSteps.toString();

}else{

message="Root setup completed successfully.";
}

final boolean rootOk=!rootUnavailable;
final boolean hadError=rootUnavailable||errorMessage!=null||failedSteps.length()>0;
final boolean completed=!rootUnavailable&&errorMessage==null;
final String listenerError=rootUnavailable?" (Root Access is not available or was denied)":(errorMessage!=null?" ("+errorMessage+")":null);

runOnUiThread(
new Runnable(){
@Override
public void run(){

if(runGeneration!=rootSetupRunGeneration){
if(listener!=null){
listener.onFinished(true,false);
}
return;
}

if(rootSetupFailsafe!=null){
rootHandler.removeCallbacks(rootSetupFailsafe);
}

rootSetupProcess=null;

setRootSetupBusy(false);

if(exiting||
isFinishing()||
isDestroyed()){
return;
}

AppLog.w(
"[INFO] [MainActivity] Root setup result: "+
message
);

if(listener==null){
Toast.makeText(
MainActivity.this,
message,
Toast.LENGTH_LONG
).show();
}

if(rootAccessSwitch!=null&&rootAccessSwitch.isChecked()){

updateRootLabel(
true,
rootOk
?"Root Access Enabled"
:"Root Access Unavailable"
);
}

applyServicesFromPrefs();

refreshAllStatuses();

if(listener!=null){
if(listenerError!=null){
listener.onStatus("Root setup",false,listenerError);
}

listener.onFinished(hadError,completed);
}
}
}
);
}
}
).start();
}

private String getAppCode(){

try{

String packageName=
getPackageName();

int lastDot=
packageName.lastIndexOf('.');

if(
lastDot>=0&&
lastDot<packageName.length()-1
){

return packageName.substring(
lastDot+1
);
}

return packageName;

}catch(Exception e){

return "app";
}
}

private boolean hasNotificationPermission(){

if(Build.VERSION.SDK_INT<33){
return true;
}

return checkSelfPermission(
"android.permission.POST_NOTIFICATIONS"
)==PackageManager.PERMISSION_GRANTED;
}

private void requestNotificationPermission(){

if(exiting||
notificationRequestInProgress){
return;
}

if(hasNotificationPermission()){

AppLog.w("[INFO] [MainActivity] Notification permission already available");

applyServicesFromPrefs();

return;
}

if(Build.VERSION.SDK_INT<33){

AppLog.w("[INFO] [MainActivity] Android version does not require notification permission");

applyServicesFromPrefs();

return;
}

if(notificationAttempts>=MAX_NOTIFICATION_REQUESTS){

AppLog.w("[ERROR] [MainActivity] Maximum notification permission requests reached");

Toast.makeText(
this,
"Notification permission is denied. Enable notifications in App Settings.",
Toast.LENGTH_LONG
).show();

return;
}

notificationAttempts++;
notificationRequestInProgress=true;

AppLog.w(
"[INFO] [MainActivity] Requesting notification permission; attempt "+
notificationAttempts+
"/"+
MAX_NOTIFICATION_REQUESTS
);

requestPermissions(
new String[]{"android.permission.POST_NOTIFICATIONS"},
NOTIFICATION_PERMISSION_REQUEST
);
}

@Override
public void onRequestPermissionsResult(
int requestCode,
String[] permissions,
int[] grantResults
){

super.onRequestPermissionsResult(
requestCode,
permissions,
grantResults
);

// Update dialog (no root): when Android refuses to show a permission prompt again (denied twice, or denied in App info),
// the answer comes back at once with nothing on screen. Send the user to App info instead of leaving the button dead.
if(requestCode==REQUEST_PERM_WIZARD){

if(permWizardRefresh!=null){
permWizardRefresh.run();
}

if(Build.VERSION.SDK_INT>=23&&permissions!=null&&permissions.length>0&&grantResults!=null&&grantResults.length==permissions.length){

boolean anyGranted=false;
boolean blocked=true;

for(int i=0;i<grantResults.length;i++){
if(grantResults[i]==PackageManager.PERMISSION_GRANTED){
anyGranted=true;
}else if(shouldShowRequestPermissionRationale(permissions[i])){
// The prompt can still be shown next time
blocked=false;
}
}

if(!anyGranted&&blocked){
AppLog.w("[WARN] [MainActivity] Permission wizard: Android will not show the prompt again; opening App info");
Toast.makeText(this,"Android won't ask again. Open Permissions here and allow it.",Toast.LENGTH_LONG).show();
openSettingsScreen(packageIntent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS));
}
}

return;
}

if(requestCode==NOTIFICATION_PERMISSION_REQUEST){

notificationRequestInProgress=false;

AppLog.w("[INFO] [MainActivity] Notification permission result received");

if(exiting){
return;
}

if(hasNotificationPermission()){

AppLog.w("[INFO] [MainActivity] Notification permission granted");

applyServicesFromPrefs();

}else if(notificationAttempts<MAX_NOTIFICATION_REQUESTS){

AppLog.w("[ERROR] [MainActivity] Notification permission denied; retrying");

Toast.makeText(
this,
"Notification permission was denied. Requesting permission again...",
Toast.LENGTH_SHORT
).show();

requestNotificationPermission();

}else{

AppLog.w("[ERROR] [MainActivity] Notification permission permanently unavailable after maximum attempts");

Toast.makeText(
this,
"Notification permission is denied. Enable notifications in App Settings.",
Toast.LENGTH_LONG
).show();
}
}
}

private boolean isServiceRunning(Class<?> serviceClass){

try{

ActivityManager manager=
(ActivityManager)getSystemService(
Context.ACTIVITY_SERVICE
);

if(manager==null){

AppLog.w("[ERROR] [MainActivity] ActivityManager unavailable");

return false;
}

for(
ActivityManager.RunningServiceInfo info:
manager.getRunningServices(Integer.MAX_VALUE)
){

if(
serviceClass.getName().equals(
info.service.getClassName()
)
){

return true;
}
}

return false;

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not determine whether "+
serviceClass.getSimpleName()+
" is running: "+
e.getMessage()
);

return false;
}
}

// Not called at start-up any more (the APP APK UPDATE DETECTED! dialog asks for the battery whitelist instead)
private void startBatteryOptimizationSequence(){

if(exiting||
batterySequenceStarted){
return;
}

batterySequenceStarted=true;

AppLog.w("[INFO] [MainActivity] Starting battery optimization sequence");

checkBatteryOptimizationPermission();
}

private boolean isBatteryOptimizationDisabled(){

if(Build.VERSION.SDK_INT<23){
return true;
}

try{

PowerManager manager=
(PowerManager)getSystemService(
Context.POWER_SERVICE
);

return manager!=null&&
manager.isIgnoringBatteryOptimizations(
getPackageName()
);

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Could not check battery optimization state: "+
e.getMessage()
);

return false;
}
}

private void checkBatteryOptimizationPermission(){

if(
exiting||
isFinishing()||
isDestroyed()
){
return;
}

if(isBatteryOptimizationDisabled()){

AppLog.w("[INFO] [MainActivity] Battery optimization is already disabled");

return;
}

if(
batteryPromptsThisRun>=
MAX_BATTERY_PROMPTS_PER_RUN
){

AppLog.w("[INFO] [MainActivity] Maximum battery optimization prompts for this run reached");

return;
}

SharedPreferences prefs=prefs();

Object savedValue=
prefs.getAll().get(
KEY_BATTERY_PROMPT_SHOWN
);

if(
!(savedValue instanceof Integer)||
(Integer)savedValue<0
){

prefs.edit().putInt(
KEY_BATTERY_PROMPT_SHOWN,
0
).apply();
}

int totalPrompts=
prefs.getInt(
KEY_BATTERY_PROMPT_SHOWN,
0
);

if(
totalPrompts>=
MAX_BATTERY_PROMPTS_TOTAL
){

AppLog.w("[INFO] [MainActivity] Maximum total battery optimization prompts reached");

return;
}

batteryPromptsThisRun++;

prefs.edit().putInt(
KEY_BATTERY_PROMPT_SHOWN,
totalPrompts+1
).apply();

AppLog.w(
"[INFO] [MainActivity] Battery optimization prompt "+
batteryPromptsThisRun+
"/"+
MAX_BATTERY_PROMPTS_PER_RUN+
" this run; "+
(totalPrompts+1)+
"/"+
MAX_BATTERY_PROMPTS_TOTAL+
" total"
);

try{

Intent intent=
new Intent(
Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
);

intent.setData(
Uri.parse(
"package:"+getPackageName()
)
);

waitingForBatterySettings=true;

AppLog.w("[INFO] [MainActivity] Opening direct battery optimization request");

startActivity(intent);

}catch(Exception e){

AppLog.w(
"[ERROR] [MainActivity] Direct battery optimization request failed: "+
e.getMessage()
);

try{

Intent intent=
new Intent(
Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS
);

waitingForBatterySettings=true;

AppLog.w("[INFO] [MainActivity] Opening general battery optimization settings");

startActivity(intent);

}catch(Exception ignored){

AppLog.w("[ERROR] [MainActivity] Could not open battery optimization settings");

waitingForBatterySettings=false;
}
}
}

}
