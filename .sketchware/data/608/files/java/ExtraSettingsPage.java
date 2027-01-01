package com.mifamiliaz.nbw3;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

/**
 * The cards of the Extra App Settings page: Application Logs, Sounds & Vibration,
 * Status Bar and Notification Content, and Custom Toast Settings.
 * (The Floating Multi-action Button Settings card is on the Widget Settings page.)
 *
 * Every control edits a draft copy of the settings. Nothing is written to the SharedPreferences
 * until Save is pressed. Reset to Default only loads the defaults into the draft (spinners
 * and checkboxes included); press Save to keep them. Opening the page again throws an unsaved
 * draft away.
 */
public class ExtraSettingsPage{

public static final int REQUEST_SAVE_LOGS=4202;

// The save / open dialogs of this page all come back through REQUEST_SAVE_LOGS (MainActivity passes that result to
// onLogsDestinationPicked); this says what the file that was picked is for
private static final int PICK_LOGS=0;
private static final int PICK_EXPORT=1;
private static final int PICK_IMPORT=2;
private int pendingPick=PICK_LOGS;

private static final int COLOR_TEXT=0xFFFFFFFF;
private static final int COLOR_SUBTEXT=0xFFD5E2EE;
private static final int COLOR_HINT=0xFF8FA7BA;
private static final int COLOR_LINK=0xFF3598DB;
private static final int COLOR_DIVIDER=0xFF29465E;
private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_DANGER=0xFFFF8A80;

// The sound spinners have their own look: dark indigo with a bright border and white text
private static final int COLOR_SOUND_BG=0xFF26325B;

private interface IntCallback{
void onValue(int value);
}

private static final class Gate{
int checkId;
int parentCheckId=-1; // -1 = no parent gate
boolean inverse=false; // true = enabled while the checkbox is OFF
View view;
}

private final Activity activity;
private final LinearLayout list;
private final LinearLayout actions;
private final float density;

private ExtraSettings.Values saved;
private ExtraSettings.Values draft;

// Everything that has to be set again from the draft (on open and on Reset to Default)
private final ArrayList<Runnable> binders=new ArrayList<Runnable>();
private final ArrayList<Gate> gates=new ArrayList<Gate>();
private final HashMap<Integer,EditText> fieldViews=new HashMap<Integer,EditText>();
private final HashMap<Integer,String> fieldMessages=new HashMap<Integer,String>();
private final HashSet<Integer> invalid=new HashSet<Integer>();

private TextView folderValue;
private TextView logInfoValue;
private Button viewLogButton;
private Button viewActivityButton;
private ValueAnimator activityAnimator;
private Button saveButton;

// Refreshes the Current log file line and the VIEW MOST RECENT LOG FILE button while this page is on screen
private final Handler logInfoHandler=new Handler(Looper.getMainLooper());
private final Runnable logInfoRunnable=new Runnable(){
@Override
public void run(){
if(!activity.isFinishing()){
refreshLogInfo(true);
logInfoHandler.postDelayed(this,3000L);
}
}
};

private boolean binding=false;

public ExtraSettingsPage(Activity activity,LinearLayout list,LinearLayout actions){
this.activity=activity;
this.list=list;
this.actions=actions;
this.density=activity.getResources().getDisplayMetrics().density;

ExtraSettings.init(activity);

// Auto-activate (or the shortcut) can switch Repeat Unplugged Alert on while this page is open: show it
ExtraSettings.addOnChangedListener(new Runnable(){
@Override
public void run(){
if(ExtraSettingsPage.this.activity.isFinishing()){
ExtraSettings.removeOnChangedListener(this);
return;
}

showOutsideRepeatChange();
}
});

buildMoreAppServicesCard();
buildLogsCard();
buildSoundsCard();
buildStatusBarCard();
buildAutoRotateCard();
buildToastCard();
buildBackupCard();
buildActions();

refresh();
}

// Takes over a Repeat Unplugged Alert change made outside this page, keeping other unsaved edits
private void showOutsideRepeatChange(){
if(saved==null||draft==null){
return;
}

boolean now=ExtraSettings.getValues().getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT);

if(now==saved.getBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT)){
return;
}

saved.setBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT,now);
draft.setBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT,now);
bindControls();
}

/** Loads the saved settings into the draft again (this throws unsaved changes away). */
public void refresh(){
saved=ExtraSettings.getValues();
draft=saved.copy();

bindControls();

refreshServiceWarning();
}

/** Shows or hides the "service is off" warning card (does not touch unsaved changes). */
public void refreshServiceWarning(){
ServiceWarning.sync(list,null,ServiceWarning.KIND_EXTRA);
}

/** Stops any sound that was started from this page. */
public void stopSounds(){
EventEffects.stopPreviewSound(previewListener);
}

// ----- Sound previews: the PLAY button turns into STOP while its sound is playing -----

private long previewSessionCounter=0L;
private final HashMap<Long,Button> previewButtons=new HashMap<Long,Button>();

private final EventEffects.PlaybackListener previewListener=new EventEffects.PlaybackListener(){
@Override
public void onPlaybackStarted(long session){}

@Override
public void onPlaybackFinished(long session){
previewEnded(session);
}

@Override
public void onPlaybackFailed(long session){
previewEnded(session);
}

@Override
public void onPlaybackInterrupted(long session){
previewEnded(session);
}
};

private void previewEnded(long session){
Button button=previewButtons.remove(Long.valueOf(session));

if(button!=null){
button.setText("PLAY");
}
}

private boolean isPreviewPlaying(Button button){
return previewButtons.containsValue(button);
}

// Sets every control from the draft without triggering the listeners
private void bindControls(){
binding=true;

try{
for(Runnable binder:binders){
binder.run();
}

invalid.clear();

for(EditText field:fieldViews.values()){
field.setError(null);
}

String path=AppLog.getLogDirectoryPath();
folderValue.setText(path==null?"Not available yet":path);

refreshLogInfo();
}finally{
binding=false;
}

updateGates();
updateSaveState();
}

private void updateSaveState(){
boolean enabled=!draft.sameAs(saved)||!invalid.isEmpty();

saveButton.setEnabled(enabled);
saveButton.setAlpha(enabled?1f:0.4f);
}

// Greys out the options of an effect whose checkbox is off.
// A gate with a parent is only enabled when the parent checkbox is on too.
// Parent gates must be added before their child gates (they are applied in order).
private void updateGates(){
for(Gate gate:gates){
boolean own=draft.getBool(gate.checkId);

if(gate.inverse){
own=!own;
}

boolean on=own;

if(gate.parentCheckId!=-1&&!draft.getBool(gate.parentCheckId)){
on=false;
}

setEnabledDeep(gate.view,on);
gate.view.setAlpha(on?1f:0.45f);
}
}

private void setEnabledDeep(View v,boolean enabled){
v.setEnabled(enabled);

if(v instanceof ViewGroup){
ViewGroup group=(ViewGroup)v;

for(int i=0;i<group.getChildCount();i++){
setEnabledDeep(group.getChildAt(i),enabled);
}
}
}

private void gate(int checkId,View view){
Gate gate=new Gate();
gate.checkId=checkId;
gate.view=view;
gates.add(gate);
}

// Enabled only while the checkbox is OFF and the parent checkbox is ON
private void gateInverse(int checkId,int parentCheckId,View view){
Gate gate=new Gate();
gate.checkId=checkId;
gate.parentCheckId=parentCheckId;
gate.inverse=true;
gate.view=view;
gates.add(gate);
}

// Enabled only while the checkbox is OFF
private void gateInverse(int checkId,View view){
Gate gate=new Gate();
gate.checkId=checkId;
gate.inverse=true;
gate.view=view;
gates.add(gate);
}

private void gate(int checkId,int parentCheckId,View view){
Gate gate=new Gate();
gate.checkId=checkId;
gate.parentCheckId=parentCheckId;
gate.view=view;
gates.add(gate);
}

// ===================== Save / Reset =====================

private void buildActions(){
saveButton=new Button(activity);
saveButton.setText("APPLY");
saveButton.setTextSize(12f);
saveButton.setTextColor(0xFF101820);
saveButton.setBackgroundTintList(ColorStateList.valueOf(COLOR_ACCENT));

LinearLayout.LayoutParams saveParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
saveParams.rightMargin=dp(5);
actions.addView(saveButton,saveParams);

Button reset=new Button(activity);
reset.setText("RESET TO DEFAULTS");
reset.setTextSize(12f);
reset.setTextColor(0xFF101820);
reset.setBackgroundTintList(ColorStateList.valueOf(0xFFE4EAF0));

LinearLayout.LayoutParams resetParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
resetParams.leftMargin=dp(5);
actions.addView(reset,resetParams);

saveButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
save();
}
});

reset.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
EventEffects.stopPreviewSound(previewListener);

ExtraSettings.Values defaults=ExtraSettings.getDefaults();
keepFloatingMuteValues(defaults,draft);
draft=defaults;
bindControls();

// Showability of the Auto-Rotate overlay is reset for all apps at once (the eye icon taps are forgotten)
UnsetRotateOverlay.reset();
AppLog.w("[INFO] [UnsetRotateOverlay] Showability reset for all apps by RESET TO DEFAULTS...");
}
});
}

private void save(){
// A box that still holds a wrong number: show what is wrong instead of saving
if(!invalid.isEmpty()){
boolean first=true;

for(Integer id:invalid){
EditText field=fieldViews.get(id);

if(field==null){
continue;
}

field.setError(fieldMessages.get(id));

if(first){
field.requestFocus();
first=false;
}
}

Toast.makeText(activity,"Fix the marked boxes first",Toast.LENGTH_SHORT).show();
return;
}

// Page Position cannot work without Last Page: switch Last Page on too and show it ticked
boolean lastPageForced=false;

if(draft.getBool(ExtraSettings.REMEMBER_POSITION_ENABLED)&&!draft.getBool(ExtraSettings.REMEMBER_PAGE_ENABLED)){
draft.setBool(ExtraSettings.REMEMBER_PAGE_ENABLED,true);
lastPageForced=true;
bindControls();
}

// The unlock stop needs a fingerprint or a screen lock (PIN, pattern, password) on the phone
String fingerprintNotice=null;

if(draft.getBool(ExtraSettings.REPEAT_FINGERPRINT_STOP)&&!FingerprintStop.isAvailable(activity)){
draft.setBool(ExtraSettings.REPEAT_FINGERPRINT_STOP,false);
fingerprintNotice="No fingerprint or screen lock is set up on this phone, so the unlock stop was turned off";
bindControls();
}

try{
ExtraSettings.Values before=saved;
ExtraSettings.Values after=draft.copy();
ExtraSettings.Values current=ExtraSettings.getValues();

// A setting this page did not change but something else did meanwhile (an icon shortcut) keeps its newer value
boolean mergedOutsideChange=false;

for(int id=0;id<ExtraSettings.count();id++){
if(draft.sameValue(before,id)&&!after.sameValue(current,id)){
after.copyValue(current,id);
mergedOutsideChange=true;
}
}

// Sound settings changed by hand: the icon shortcut alarm forgets the settings it remembered
boolean soundChangedByHand=false;

for(int id:UnplugAlarm.WATCHED_IDS){
if(!draft.sameValue(before,id)&&!after.sameValue(current,id)){
soundChangedByHand=true;
}
}

if(soundChangedByHand&&UnplugAlarm.isActive(activity)){
UnplugAlarm.forget(activity);
}

// The Floating Multi-action Button settings are edited on the Widget Settings page: never overwrite them here
keepFloatingMuteValues(after,ExtraSettings.getValues());

boolean wasLogging=before.getBool(ExtraSettings.LOGGING_ENABLED);
boolean willLog=after.getBool(ExtraSettings.LOGGING_ENABLED);

// Last line before logging stops
if(wasLogging&&!willLog){
AppLog.w("[INFO] [ExtraSettings] Logging disabled by the user...");
}

ExtraSettings.saveValues(after);
saved=after.copy();
keepFloatingMuteValues(draft,after);

if(mergedOutsideChange){
// Show the newer values that were kept
draft=after.copy();
bindControls();
}

FloatingMuteService.refreshSettings(activity);
PhoneUseMonitor.sync(activity);
AppShortcuts.refresh(activity);

// A new text size needs a restart of the screen (it comes back to this page)
boolean textScaleChanged=before.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)!=after.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)
||(after.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)&&before.getInt(ExtraSettings.UI_BASE_WIDTH_DP)!=after.getInt(ExtraSettings.UI_BASE_WIDTH_DP));

if(textScaleChanged){
AppLog.w("[INFO] [TextScale] Applied: enabled "+before.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)+" -> "+after.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)
+", baseline "+before.getInt(ExtraSettings.UI_BASE_WIDTH_DP)+" dp -> "+after.getInt(ExtraSettings.UI_BASE_WIDTH_DP)+" dp; restarting the screen...");
}

if(textScaleChanged&&activity instanceof MainActivity){
Toast.makeText(activity,"Applying the text size...",Toast.LENGTH_SHORT).show();
activity.getWindow().getDecorView().postDelayed(new Runnable(){
@Override
public void run(){
((MainActivity)activity).recreateKeepingPage();
}
},400);
}
if(activity instanceof MainActivity){
((MainActivity)activity).refreshMoreAppServiceSettings();
}

if(!wasLogging&&willLog){
AppLog.w("[INFO] [ExtraSettings] Logging enabled by the user...");
}

AppLog.w("[INFO] [ExtraSettings] Extra app settings saved...");

// The overlay was moved by hand: that spot is kept until its Position setting is changed here
if(before.getInt(ExtraSettings.UNSET_POSITION)!=after.getInt(ExtraSettings.UNSET_POSITION)){
UnsetRotateOverlay.clearSavedPosition(activity);
}

// Enable Auto-Rotate Overlay for Unset Apps is on: APPLY makes it show again for every app
if(after.getBool(ExtraSettings.UNSET_HELPER_ENABLED)){
UnsetRotateOverlay.reset();
AppLog.w("[INFO] [UnsetRotateOverlay] Showability reset for all apps by APPLY...");
}

// The alternative tile was turned off (also when the overlay was turned on instead): it goes away; the settings saved for
// the apps stay and come back when it is turned on again
if(before.getBool(ExtraSettings.UNSET_ALT_ENABLED)&&!after.getBool(ExtraSettings.UNSET_ALT_ENABLED)){
UnsetRotateTile.dismiss();
AppLog.w("[INFO] [UnsetRotateTile] Tile turned off (the saved settings of the apps are kept)...");
}

// "Save the tile's setting for each app" was turned off: everything saved for the apps is cleared
if(before.getBool(ExtraSettings.TILE_SAVE)&&!after.getBool(ExtraSettings.TILE_SAVE)){
UnsetRotateTile.clearAllSaved(activity);
AppLog.w("[INFO] [UnsetRotateTile] Saved settings of all apps cleared ('save per app' turned off)...");
}

if(before.getInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S)!=after.getInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S)){
UptimeTracker.onSaveIntervalChanged();
AppLog.w("[INFO] [ExtraSettings] Uptime save interval set to "+after.getInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S)+" s...");
}

// Last Activity history: switched on or off, or one of its limits changed
boolean activityChanged=false;
int[] activityIds=new int[]{
ExtraSettings.LA_ENABLED,ExtraSettings.LA_SCREENSHOT,ExtraSettings.LA_SWITCH_S,ExtraSettings.LA_INACTIVE_S,ExtraSettings.LA_ACTIVE_S,
ExtraSettings.LA_KEEP_DAYS,ExtraSettings.LA_MAX_MB,ExtraSettings.LA_SHOT_MAX_KB,ExtraSettings.LA_SHOT_MIN_QUALITY
};

for(int k=0;k<activityIds.length;k++){
if(!before.sameValue(after,activityIds[k])){
activityChanged=true;
}
}

if(activityChanged){
ActivityRecorder.onSettingsChanged(activity);
AppLog.w("[INFO] [ExtraSettings] Last Activity history: "+(after.getBool(ExtraSettings.LA_ENABLED)?"on":"off")+"...");

if(after.getBool(ExtraSettings.LA_ENABLED)&&!TouchAppDetectService.isEnabled(activity)){
Toast.makeText(activity,"Last Activity needs the Touch & App Detector turned on in Accessibility",Toast.LENGTH_LONG).show();
}
}

// The settings are applied (and the lines above are written): show the new log file size and state
refreshLogInfo();

updateSaveState();

String savedMessage=lastPageForced?"Settings saved (Remember Last Page turned on too)":"Settings saved";

if(fingerprintNotice!=null){
savedMessage=savedMessage+". "+fingerprintNotice;
}

Toast.makeText(activity,savedMessage,Toast.LENGTH_LONG).show();
}catch(Exception e){
AppLog.w("[ERROR] [ExtraSettingsPage] Save failed: "+e+"...");
Toast.makeText(activity,"Could not save the settings",Toast.LENGTH_SHORT).show();
}
}

// ===================== More App Services Settings =====================

private void buildMoreAppServicesCard(){
LinearLayout card=newCard("General/UI Settings");
addSettingsSwitch(card,"Enable Top–Right App Icon Animation",ExtraSettings.HEADER_ICON_ANIMATION_ENABLED);
addSettingsSwitch(card,"Enable Battery Icon Animation",ExtraSettings.BATTERY_ICON_ANIMATION_ENABLED);
addSettingsSwitch(card,"Enable Memory Icon Animation",ExtraSettings.MEMORY_ICON_ANIMATION_ENABLED);

card.addView(divider());

addCheck(card,"Remember Last Page",ExtraSettings.REMEMBER_PAGE_ENABLED);
addCheck(card,"Remember Page Position",ExtraSettings.REMEMBER_POSITION_ENABLED);

LinearLayout rememberBox=new LinearLayout(activity);
rememberBox.setOrientation(LinearLayout.VERTICAL);
addRememberDelayRow(rememberBox);

card.addView(rememberBox);
gate(ExtraSettings.REMEMBER_PAGE_ENABLED,rememberBox);

// The note under the delay: one line while closed, the whole text after a tap (closed again on the next tap)
final String noteShort="ms = milliseconds, thousandths of a second (1000 ms = 1 second)...";
final String noteFull="ms = milliseconds, thousandths of a second (1000 ms = 1 second). Remember Page Position (the scroll position on that page) cannot work without Remember Last Page: if only Page Position is ticked, APPLY turns Last Page on too. The delay is how long the app waits after it starts before it jumps back; a longer delay gives the pages more time to load first. Opening Widget Settings from a widget and the launcher icon shortcuts are never affected.";
final TextView note=text(noteShort,10f,false,COLOR_HINT);
note.setPadding(0,dp(2),0,dp(2));
note.setOnClickListener(new View.OnClickListener(){
private boolean open=false;

@Override
public void onClick(View view){
open=!open;
((TextView)view).setText(open?noteFull:noteShort);
}
});
card.addView(note);

card.addView(divider());

// Start-up permission reminder: 5 seconds after start, 2 runs a day on 2 days of the week
addCheck(card,"Check for Denied Permissions on StartUp (a few times a week)",ExtraSettings.PERM_REMINDER_ENABLED);

card.addView(divider());

// Check on start-up whether the APK changed; the dialog times are set here
addCheck(card,"Check if App has been Modified on StartUp",ExtraSettings.CHECK_MODIFIED_ENABLED);

// The two ways the start-up check can go, started by hand: the permissions one by one (no root) or the root setup
Button normalMethod=smallButton("INITIATE NORMAL METHOD",COLOR_ACCENT);
normalMethod.setSingleLine(false);
normalMethod.setMaxLines(2);
normalMethod.setTextSize(10f);
normalMethod.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(activity instanceof MainActivity){
((MainActivity)activity).initiateNormalUpdateMethod();
}
}
});

Button rootMethod=smallButton("INITIATE ROOT METHOD",COLOR_ACCENT);
rootMethod.setSingleLine(false);
rootMethod.setMaxLines(2);
rootMethod.setTextSize(10f);
rootMethod.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(activity instanceof MainActivity){
((MainActivity)activity).initiateRootUpdateMethod();
}
}
});

LinearLayout methodButtons=new LinearLayout(activity);
methodButtons.setOrientation(LinearLayout.HORIZONTAL);
methodButtons.setGravity(Gravity.CENTER);

LinearLayout.LayoutParams normalParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(40));
normalParams.rightMargin=dp(4);
methodButtons.addView(normalMethod,normalParams);

LinearLayout.LayoutParams rootParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(40));
rootParams.leftMargin=dp(4);
methodButtons.addView(rootMethod,rootParams);

LinearLayout.LayoutParams methodRowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
methodRowParams.topMargin=dp(4);
methodRowParams.bottomMargin=dp(4);
card.addView(methodButtons,methodRowParams);

// Off together with the check box
gate(ExtraSettings.CHECK_MODIFIED_ENABLED,methodButtons);

LinearLayout modifiedBox=new LinearLayout(activity);
modifiedBox.setOrientation(LinearLayout.VERTICAL);
addMsSpinnerRow(modifiedBox,"Check Delay","Wait after start before checking",CHECK_DELAYS_MS,ExtraSettings.CHECK_MODIFIED_DELAY_MS,0);
addMsSpinnerRow(modifiedBox,"On Success Close Dialog","Root setup had no errors",CLOSE_OK_MS,ExtraSettings.CHECK_MODIFIED_OK_CLOSE_MS,3);
addMsSpinnerRow(modifiedBox,"On Error Close Dialog","Root setup had an error",CLOSE_ERR_MS,ExtraSettings.CHECK_MODIFIED_ERR_CLOSE_MS,4);
card.addView(modifiedBox);
gate(ExtraSettings.CHECK_MODIFIED_ENABLED,modifiedBox);

card.addView(divider());

addCheck(card,"Keep text size independent of Android font size",ExtraSettings.UI_FIXED_TEXT_ENABLED);

LinearLayout textBox=new LinearLayout(activity);
textBox.setOrientation(LinearLayout.VERTICAL);

addIntField(textBox,"Baseline screen width (default: 1080x2400)","dp",ExtraSettings.UI_BASE_WIDTH_DP);

Button useScreen=smallButton("USE THIS SCREEN AS BASELINE",COLOR_ACCENT);
useScreen.setSingleLine(false);
useScreen.setMaxLines(2);
useScreen.setTextSize(10f);
useScreen.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
int width=TextScale.smallestWidthDp(activity);
width=Math.max(ExtraSettings.minInt(ExtraSettings.UI_BASE_WIDTH_DP),Math.min(ExtraSettings.maxInt(ExtraSettings.UI_BASE_WIDTH_DP),width));
int before=draft.getInt(ExtraSettings.UI_BASE_WIDTH_DP);
draft.setInt(ExtraSettings.UI_BASE_WIDTH_DP,width);
AppLog.w("[INFO] [TextScale] Baseline set to this screen: "+width+" dp (was "+before+" dp); waiting for APPLY...");
bindControls();
updateSaveState();
}
});

// Puts both screen settings back to their defaults and saves them at once (no APPLY needed)
Button resetScreen=smallButton("RESET TO DEFAULTS",COLOR_ACCENT);
resetScreen.setSingleLine(false);
resetScreen.setMaxLines(2);
resetScreen.setTextSize(10f);
resetScreen.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmResetScreenSettings();
}
});

LinearLayout screenButtons=new LinearLayout(activity);
screenButtons.setOrientation(LinearLayout.HORIZONTAL);
screenButtons.setGravity(Gravity.CENTER_VERTICAL);

LinearLayout.LayoutParams useParams=new LinearLayout.LayoutParams(0,dp(40),1.3f);
screenButtons.addView(useScreen,useParams);

LinearLayout.LayoutParams resetParams=new LinearLayout.LayoutParams(0,dp(40),1f);
resetParams.leftMargin=dp(8);
screenButtons.addView(resetScreen,resetParams);

LinearLayout.LayoutParams buttonsRowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
buttonsRowParams.topMargin=dp(4);

card.addView(textBox);
gate(ExtraSettings.UI_FIXED_TEXT_ENABLED,textBox);
card.addView(screenButtons,buttonsRowParams);
// Only the "use this screen" button depends on the checkbox: RESET TO DEFAULTS must work while it is off
gate(ExtraSettings.UI_FIXED_TEXT_ENABLED,useScreen);

final TextView textInfo=text("",11f,false,COLOR_SUBTEXT);
textInfo.setPadding(0,dp(6),0,0);
card.addView(textInfo);

binders.add(new Runnable(){
@Override
public void run(){
textInfo.setText(buildTextScaleInfo());
}
});

TextView textNote=text("Instead of Android's Font size, the app works out its own text size from the width of the screen compared with the baseline: the same width is 100%, a narrower screen gets smaller text and a wider one larger text (90% to 115%). The default baseline is the Tecno CK8n, the phone the app was made on (360 dp). To use another phone as the 100% reference, set Android's Display size to Default there and tap USE THIS SCREEN AS BASELINE. Notifications, widgets and system dialogs still follow Android. APPLY restarts the screen.",10f,false,COLOR_HINT);
textNote.setPadding(0,dp(2),0,0);
card.addView(textNote);
}

// RESET TO DEFAULTS next to the baseline button: asks first, then the two screen settings are saved right away
private void confirmResetScreenSettings(){
ExtraSettings.Values defaults=ExtraSettings.getDefaults();

AppLog.w("[INFO] [TextScale] Reset to defaults asked for...");

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Reset screen settings?")
.setMessage("\"Keep text size independent of Android font size\" goes back to "
+(defaults.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)?"on":"off")
+" and the baseline screen width to "+defaults.getInt(ExtraSettings.UI_BASE_WIDTH_DP)
+" dp (the Tecno CK8n, 1080x2400). This is saved right away, without APPLY, and the screen restarts if the text size changes.")
.setPositiveButton("RESET",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
resetScreenSettings();
}
})
.setNegativeButton("Cancel",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
AppLog.w("[INFO] [TextScale] Reset to defaults cancelled by the user...");
}
})
.show();
}

private void resetScreenSettings(){
try{
ExtraSettings.Values defaults=ExtraSettings.getDefaults();
ExtraSettings.Values current=ExtraSettings.getValues();

AppLog.w("[INFO] [TextScale] Resetting screen settings: enabled "+current.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)
+" -> "+defaults.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)
+", baseline "+current.getInt(ExtraSettings.UI_BASE_WIDTH_DP)+" dp -> "+defaults.getInt(ExtraSettings.UI_BASE_WIDTH_DP)+" dp...");

boolean changed=!current.sameValue(defaults,ExtraSettings.UI_FIXED_TEXT_ENABLED)||!current.sameValue(defaults,ExtraSettings.UI_BASE_WIDTH_DP);

current.copyValue(defaults,ExtraSettings.UI_FIXED_TEXT_ENABLED);
current.copyValue(defaults,ExtraSettings.UI_BASE_WIDTH_DP);
ExtraSettings.saveValues(current);

// The page follows for these two settings only: anything else waiting for APPLY stays as it is
draft.copyValue(defaults,ExtraSettings.UI_FIXED_TEXT_ENABLED);
draft.copyValue(defaults,ExtraSettings.UI_BASE_WIDTH_DP);
saved.copyValue(defaults,ExtraSettings.UI_FIXED_TEXT_ENABLED);
saved.copyValue(defaults,ExtraSettings.UI_BASE_WIDTH_DP);

Integer baseKey=Integer.valueOf(ExtraSettings.UI_BASE_WIDTH_DP);
invalid.remove(baseKey);
EditText baseField=fieldViews.get(baseKey);

if(baseField!=null){
baseField.setError(null);
}

bindControls();
updateSaveState();

AppLog.w("[INFO] [TextScale] Screen settings reset and saved (changed: "+changed+")...");

if(changed&&activity instanceof MainActivity){
Toast.makeText(activity,"Screen settings reset",Toast.LENGTH_SHORT).show();
activity.getWindow().getDecorView().postDelayed(new Runnable(){
@Override
public void run(){
((MainActivity)activity).recreateKeepingPage();
}
},400);
}else{
Toast.makeText(activity,"Screen settings reset",Toast.LENGTH_SHORT).show();
}
}catch(Exception e){
AppLog.w("[ERROR] [TextScale] Reset of the screen settings failed: "+e.getClass().getSimpleName()+"...");
Toast.makeText(activity,"Could not reset the screen settings",Toast.LENGTH_SHORT).show();
}
}

private String buildTextScaleInfo(){
int width=TextScale.smallestWidthDp(activity);
float system=TextScale.systemFontScale(activity);
String label=system<0.95f?"Small":(system<1.05f?"Default":(system<1.2f?"Large":"Largest"));
float app=draft.getBool(ExtraSettings.UI_FIXED_TEXT_ENABLED)?TextScale.scaleFor(width,draft.getInt(ExtraSettings.UI_BASE_WIDTH_DP)):system;

return "This screen: "+width+" dp wide. Android font size: "+label+" ("+String.format(java.util.Locale.US,"%.2f",system)+"). App text: "+Math.round(app*100f)+"%.";
}

private static final int[] REMEMBER_DELAYS_MS={100,250,500,1000,2000,3000,5000};
private static final int[] CHECK_DELAYS_MS={250,500,1000,2000,3000};
private static final int[] CLOSE_OK_MS={250,500,1000,2500,4500,15000};
private static final int[] CLOSE_ERR_MS={250,500,1000,2500,4500,15000};

private void addRememberDelayRow(LinearLayout parent){
addMsSpinnerRow(parent,"Restore delay","Wait after start before restoring",REMEMBER_DELAYS_MS,ExtraSettings.REMEMBER_PAGE_DELAY_MS,2);
}

// A row with a title, a small hint and a spinner of millisecond values that is kept in the draft setting "id"
private void addMsSpinnerRow(LinearLayout parent,String title,String hint,final int[] values,final int id,final int fallbackIndex){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(4),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text(title,12f,false,COLOR_SUBTEXT));
names.addView(text(hint,10f,false,COLOR_HINT));
row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

String[] items=new String[values.length];

for(int i=0;i<values.length;i++){
items[i]=values[i]+" ms";
}

final Spinner spinner=new Spinner(activity);
styleSoundSpinner(spinner);
spinner.setAdapter(createSoundStyledAdapter(items));
row.addView(spinner,new LinearLayout.LayoutParams(dp(110),dp(44)));

parent.addView(row);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> adapterView,View view,int position,long itemId){
if(binding||position<0||position>=values.length){
return;
}

draft.setInt(id,values[position]);
updateSaveState();
}

@Override
public void onNothingSelected(AdapterView<?> adapterView){}
});

binders.add(new Runnable(){
@Override
public void run(){
int value=draft.getInt(id);
int index=fallbackIndex;

for(int i=0;i<values.length;i++){
if(values[i]==value){
index=i;
break;
}
}

spinner.setSelection(index);
}
});
}

private void addSettingsSwitch(LinearLayout parent,String label,final int id){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
final CheckBox control=newCheckControl();
row.addView(control);
TextView caption=text(label,12f,false,COLOR_SUBTEXT);
LinearLayout.LayoutParams captionParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
captionParams.leftMargin=dp(6);
row.addView(caption,captionParams);
parent.addView(row);
control.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding) return;
draft.setBool(id,checked);
updateSaveState();
}
});
binders.add(new Runnable(){
@Override
public void run(){
control.setChecked(draft.getBool(id));
}
});
}

// ===================== Card 1: Application Logs =====================

private void buildLogsCard(){
LinearLayout card=newCard("Application Logs");

// ----- Enable Logging -----
LinearLayout switchRow=new LinearLayout(activity);
switchRow.setOrientation(LinearLayout.HORIZONTAL);
switchRow.setGravity(Gravity.CENTER_VERTICAL);

final CheckBox loggingSwitch=newCheckControl();
switchRow.addView(loggingSwitch);

TextView switchLabel=text("Enable Logging",12f,false,COLOR_SUBTEXT);
LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
labelParams.leftMargin=dp(6);
switchRow.addView(switchLabel,labelParams);

card.addView(switchRow);

loggingSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(ExtraSettings.LOGGING_ENABLED,checked);
updateSaveState();
}
});

binders.add(new Runnable(){
@Override
public void run(){
loggingSwitch.setChecked(draft.getBool(ExtraSettings.LOGGING_ENABLED));
}
});

// ----- Log file limits -----
card.addView(divider());
card.addView(section("Log file limits"));

addLimitLink(card,"Current log files","How many log files stay in the log folder",ExtraSettings.MAX_CURRENT_LOG_FILES);
addLimitLink(card,"Previous log files","How many older log files are kept in the prev_logs folder",ExtraSettings.MAX_PREVIOUS_LOG_FILES);

TextView folderLabel=text("Log folder",12f,false,COLOR_SUBTEXT);
folderLabel.setPadding(0,dp(8),0,dp(2));
card.addView(folderLabel);

folderValue=text("",11f,false,COLOR_HINT);
folderValue.setTextIsSelectable(true);
card.addView(folderValue);

logInfoValue=text("",11f,false,COLOR_HINT);
logInfoValue.setPadding(0,dp(6),0,0);
card.addView(logInfoValue);

// ----- Download / delete -----
LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setPadding(0,dp(10),0,0);

Button download=smallButton("DOWNLOAD & SAVE ALL LOGS",COLOR_ACCENT);
LinearLayout.LayoutParams downloadParams=new LinearLayout.LayoutParams(0,dp(36),1.45f);
downloadParams.rightMargin=dp(4);
buttons.addView(download,downloadParams);

Button delete=smallButton("DELETE ALL LOGS",COLOR_DANGER);
LinearLayout.LayoutParams deleteParams=new LinearLayout.LayoutParams(0,dp(36),1f);
deleteParams.leftMargin=dp(4);
buttons.addView(delete,deleteParams);

card.addView(buttons);

// ----- View most recent log file (centered under the two buttons above, same height and text size) -----
// ----- View most recent log file and View last activity, side by side under the two buttons above -----
LinearLayout viewRow=new LinearLayout(activity);
viewRow.setOrientation(LinearLayout.HORIZONTAL);
viewRow.setPadding(0,dp(8),0,0);

viewLogButton=smallButton("VIEW MOST RECENT LOG FILE",COLOR_LINK);
viewLogButton.setTextSize(10f);
viewLogButton.setPadding(dp(4),0,dp(4),0);

LinearLayout.LayoutParams viewLogParams=new LinearLayout.LayoutParams(0,dp(36),1.4f);
viewLogParams.rightMargin=dp(4);
viewRow.addView(viewLogButton,viewLogParams);

viewActivityButton=smallButton("VIEW LAST ACTIVITY",COLOR_LINK);
viewActivityButton.setTextSize(10f);
gradientButton(viewActivityButton,COLOR_LINK,0xFFB07CD8);
viewActivityButton.setPadding(dp(4),0,dp(4),0);

LinearLayout.LayoutParams viewActivityParams=new LinearLayout.LayoutParams(0,dp(36),1f);
viewActivityParams.leftMargin=dp(4);
viewRow.addView(viewActivityButton,viewActivityParams);

card.addView(viewRow);

viewLogButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
LogViewer.open(activity);
}
});

viewActivityButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
LastActivityViewer.open(activity);
}
});

download.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startLogDownload();
}
});

delete.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmDeleteLogs();
}
});

// ----- Uptime save interval -----
card.addView(divider());
card.addView(section("Uptime save interval"));

TextView intervalHint=text(
"How often the app saves its running time ("+
ExtraSettings.minInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S)+" s - "+
(ExtraSettings.maxInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S)/60)+" min)",
11f,false,COLOR_HINT
);
card.addView(intervalHint);

LinearLayout intervalRow=new LinearLayout(activity);
intervalRow.setOrientation(LinearLayout.HORIZONTAL);
intervalRow.setGravity(Gravity.CENTER_VERTICAL);
intervalRow.setPadding(0,dp(4),0,0);

final int intervalMin=ExtraSettings.minInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S);
final int intervalMax=ExtraSettings.maxInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S);

final SeekBar intervalBar=new SeekBar(activity);
intervalBar.setMax(intervalMax-intervalMin);
intervalBar.setPadding(dp(10),0,dp(10),0);
tintSeekBar(intervalBar);
intervalRow.addView(intervalBar,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final TextView intervalValue=link("");
intervalRow.addView(intervalValue,new LinearLayout.LayoutParams(dp(56),ViewGroup.LayoutParams.WRAP_CONTENT));

card.addView(intervalRow);

intervalBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(SeekBar seekBar,int progress,boolean fromUser){
int seconds=intervalMin+progress;

intervalValue.setText(seconds+" s");

if(!fromUser||binding){
return;
}

draft.setInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S,seconds);
updateSaveState();
}

@Override
public void onStartTrackingTouch(SeekBar seekBar){}

@Override
public void onStopTrackingTouch(SeekBar seekBar){}
});

intervalValue.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showNumberDialog(
"Uptime save interval",
"Seconds between saves",
intervalMin,
intervalMax,
draft.getInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S),
new IntCallback(){
@Override
public void onValue(int value){
draft.setInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S,value);
intervalBar.setProgress(value-intervalMin);
intervalValue.setText(value+" s");
updateSaveState();
}
}
);
}
});

binders.add(new Runnable(){
@Override
public void run(){
int seconds=draft.getInt(ExtraSettings.UPTIME_SAVE_INTERVAL_S);

intervalBar.setProgress(seconds-intervalMin);
intervalValue.setText(seconds+" s");
}
});

buildLastActivitySettings(card);
}

// ----- Last Activity history: a switch that works at once (no APPLY) and opens its other settings with an expand animation -----
private void buildLastActivitySettings(final LinearLayout card){
card.addView(divider());

LinearLayout switchRow=new LinearLayout(activity);
switchRow.setOrientation(LinearLayout.HORIZONTAL);
switchRow.setGravity(Gravity.CENTER_VERTICAL);

final android.widget.Switch enable=new android.widget.Switch(activity);

if(android.os.Build.VERSION.SDK_INT>=23){
enable.setThumbTintList(activity.getResources().getColorStateList(R.color.switch_thumb_tint));
enable.setTrackTintList(activity.getResources().getColorStateList(R.color.switch_track_tint));
}

// The switch is on the left, the label on its right
switchRow.addView(enable);

LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
labelParams.leftMargin=dp(8);
switchRow.addView(text("Last Activity History",12f,true,COLOR_TEXT),labelParams);

card.addView(switchRow);

TextView about=text(
"Saves a record each time you pause using the phone (and every few minutes while you keep using it): the date and time, the app in front and the other apps you can switch to. Needs the Touch & App Detector (Accessibility). Screenshots need root.",
10f,false,COLOR_HINT
);
about.setPadding(dp(4),dp(2),0,dp(4));
card.addView(about);

final LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setVisibility(View.GONE);
card.addView(box);

// The screenshot checkbox (its label may wrap to more lines) with the Additional Filters button beside it
LinearLayout screenshotRow=new LinearLayout(activity);
screenshotRow.setOrientation(LinearLayout.HORIZONTAL);
screenshotRow.setGravity(Gravity.CENTER_VERTICAL);
box.addView(screenshotRow,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

CheckBox screenshotCheck=addCheck(screenshotRow,"Take a screenshot with the records (needs root)",ExtraSettings.LA_SCREENSHOT);
screenshotCheck.setLayoutParams(new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

// It opens the Additional Filterings window (apps to record and screenshots per day). It has the colours of the dropdown boxes under it: dark bluish fill, cyan border, cyan text,
// and it is as wide as they are (90 dp). Two lines of text ("Additional" over "Filterings...")
Button additionalFilters=smallButton("Additional\nFilterings...",COLOR_ACCENT);
additionalFilters.setTextSize(10f);
additionalFilters.setPadding(dp(4),0,dp(4),0);
additionalFilters.setSingleLine(false);
additionalFilters.setMaxLines(2);
additionalFilters.setGravity(Gravity.CENTER);
additionalFilters.setTextColor(COLOR_ACCENT);
purpleOutlineButton(additionalFilters);
LinearLayout.LayoutParams additionalFiltersParams=new LinearLayout.LayoutParams(dp(90),dp(44));
additionalFiltersParams.leftMargin=dp(8);
screenshotRow.addView(additionalFilters,additionalFiltersParams);

additionalFilters.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
AdditionalFiltersDialog.open(activity);
}
});

addValueSpinnerRow(box,"Create a record on every app switch","Once the app stayed in front this long",
new int[]{0,2,3,5,15,30,60,120,300,600,900,1800,3600,5400},new String[]{"OFF","2 s","3 s","5 s","15 s","30 s","1 min","2 min","5 min","10 min","15 min","30 min","60 min","90 min"},ExtraSettings.LA_SWITCH_S,0);

addValueSpinnerRow(box,"Create a record when inactive for","No touch for this long",
new int[]{0,5,15,30,60,180,300,600,900,1800,3600},new String[]{"OFF","5 s","15 s","30 s","1 min","3 min","5 min","10 min","15 min","30 min","1 hr"},ExtraSettings.LA_INACTIVE_S,5);

addValueSpinnerRow(box,"Create a record when active every","Using the phone without a pause",
new int[]{0,180,300,600,900,1200,1800,3600},new String[]{"OFF","3 min","5 min","10 min","15 min","20 min","30 min","1 hr"},ExtraSettings.LA_ACTIVE_S,3);

addIntField(box,"Keep records for","days",ExtraSettings.LA_KEEP_DAYS);
addIntField(box,"Storage limit for screenshots","MB",ExtraSettings.LA_MAX_MB);

LinearLayout shotBox=new LinearLayout(activity);
shotBox.setOrientation(LinearLayout.VERTICAL);
box.addView(shotBox);

addIntField(shotBox,"Maximum screenshot size","%",ExtraSettings.LA_SHOT_SCALE);
addIntField(shotBox,"Maximum screenshot filesize","KB",ExtraSettings.LA_SHOT_MAX_KB);
addIntField(shotBox,"Lowest screenshot quality","%",ExtraSettings.LA_SHOT_MIN_QUALITY);

TextView note=text(
"A screenshot is made as wide and as high as the maximum screenshot size says (a percent of the screen, 40% by default), then saved as WEBP at 95% quality; while it is larger than the maximum filesize the quality goes down by 5% at a time, never below the lowest quality. When the storage limit is reached the oldest screenshots are deleted first.",
10f,false,COLOR_HINT
);
note.setPadding(0,dp(4),0,dp(8));
shotBox.addView(note);

gate(ExtraSettings.LA_SCREENSHOT,shotBox);

addCheck(box,"Attempt to Limit Video Player Screenshots",ExtraSettings.LA_LIMIT_VIDEO);
addCheck(box,"Keep Updating Last Screenshot of the day when an app is about to reach its limit",ExtraSettings.LA_UPDATE_LAST);
addCheck(box,"Temporarily hide FMB & Auto–Rotate Alternative Helper before the screenshot is taken",ExtraSettings.LA_HIDE_OVERLAYS);
addCheck(box,"Delete records or screenshots without confirmation",ExtraSettings.LA_SKIP_DELETE_CONFIRM);
addIntField(box,"Last Activity window opacity","%",ExtraSettings.LA_OPACITY);

// One row: a hollow box with the number of records and their size, then a shorter DELETE ALL button
LinearLayout summaryRow=new LinearLayout(activity);
summaryRow.setOrientation(LinearLayout.HORIZONTAL);
LinearLayout.LayoutParams summaryRowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
summaryRowParams.topMargin=dp(4);
box.addView(summaryRow,summaryRowParams);

activitySummary=new TextView(activity);
activitySummary.setTextSize(10f);
activitySummary.setIncludeFontPadding(false);
activitySummary.setTextColor(COLOR_DANGER);
activitySummary.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
activitySummary.setSingleLine(true);
activitySummary.setGravity(Gravity.CENTER);
activitySummary.setPadding(dp(4),0,dp(4),0);
android.graphics.drawable.GradientDrawable hollow=new android.graphics.drawable.GradientDrawable();
hollow.setColor(0x00000000);
hollow.setStroke(dp(1),COLOR_DANGER);
activitySummary.setBackground(hollow);
LinearLayout.LayoutParams summaryParams=new LinearLayout.LayoutParams(0,dp(26),1f);
summaryParams.rightMargin=dp(6);
summaryRow.addView(activitySummary,summaryParams);

Button deleteAll=smallButton("DELETE ALL",COLOR_DANGER);
deleteAll.setTextSize(10f);
deleteAll.setIncludeFontPadding(false);
// A plain filled box: the standard button background has top and bottom insets that made it look shorter than the box beside it
android.graphics.drawable.GradientDrawable deleteFill=new android.graphics.drawable.GradientDrawable();
deleteFill.setColor(COLOR_DANGER);
deleteAll.setBackgroundTintList(null);
deleteAll.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33000000),deleteFill,null));
summaryRow.addView(deleteAll,new LinearLayout.LayoutParams(dp(110),dp(26)));

updateActivitySummary();

// The caption follows the history while this page is open: new records, pruning and deletes all change it
LastActivityDb.setChangeListener(new LastActivityDb.ChangeListener(){
@Override
public void onChanged(){
if(activitySummary==null||!activitySummary.isAttachedToWindow()){
if(LastActivityDb.getChangeListener()==this){
LastActivityDb.setChangeListener(null);
}
return;
}

updateActivitySummary();
}
});

deleteAll.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmDeleteActivity();
}
});

enable.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

// The switch works at once: only this setting is saved, the other changes in the boxes wait for APPLY
applyActivityEnabledNow(checked);
setExpanded(card,box,checked,true);
}
});

binders.add(new Runnable(){
@Override
public void run(){
boolean on=draft.getBool(ExtraSettings.LA_ENABLED);

enable.setChecked(on);
setExpanded(card,box,on,false);
}
});
}

// The Last Activity switch: saves just this one setting and starts (or stops) the recording right now
private void applyActivityEnabledNow(boolean on){
draft.setBool(ExtraSettings.LA_ENABLED,on);

try{
ExtraSettings.Values stored=ExtraSettings.getValues();
stored.setBool(ExtraSettings.LA_ENABLED,on);
ExtraSettings.saveValues(stored);

// What APPLY compares with: this setting is not a pending change
saved.setBool(ExtraSettings.LA_ENABLED,on);

ActivityRecorder.onSettingsChanged(activity);
AppLog.w("[INFO] [ExtraSettings] Last Activity history: "+(on?"on":"off")+" (switched, no APPLY needed)...");

if(on&&!TouchAppDetectService.isEnabled(activity)){
Toast.makeText(activity,"Last Activity History is on, but it needs the Touch & App Detector turned on in Accessibility",Toast.LENGTH_LONG).show();
}else{
Toast.makeText(activity,on?"Last Activity History is on":"Last Activity History is off",Toast.LENGTH_SHORT).show();
}
}catch(Exception e){
AppLog.w("[ERROR] [ExtraSettingsPage] Last Activity switch failed: "+e+"...");
Toast.makeText(activity,"Could not change Last Activity History",Toast.LENGTH_SHORT).show();
}

updateSaveState();
}

// Opens or closes the box of settings below the checkbox: the height grows (or shrinks) and the box fades in (or out)
private void setExpanded(final LinearLayout card,final View box,final boolean expand,boolean animate){
if(activityAnimator!=null){
activityAnimator.cancel();
activityAnimator=null;
}

final ViewGroup.LayoutParams params=box.getLayoutParams();
int width=card.getWidth()-card.getPaddingLeft()-card.getPaddingRight();

if(!animate||width<=0){
params.height=ViewGroup.LayoutParams.WRAP_CONTENT;
box.setLayoutParams(params);
box.setAlpha(1f);
box.setVisibility(expand?View.VISIBLE:View.GONE);
return;
}

int start=box.getVisibility()==View.VISIBLE?box.getHeight():0;
int end=0;

if(expand){
box.measure(
View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED)
);
end=box.getMeasuredHeight();
}

params.height=start;
box.setLayoutParams(params);
box.setVisibility(View.VISIBLE);

final ValueAnimator animator=ValueAnimator.ofInt(start,end);
animator.setDuration(260L);

animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(ValueAnimator a){
params.height=((Integer)a.getAnimatedValue()).intValue();
box.setLayoutParams(params);
box.setAlpha(expand?a.getAnimatedFraction():1f-a.getAnimatedFraction());
}
});

animator.addListener(new android.animation.AnimatorListenerAdapter(){
private boolean cancelled=false;

@Override
public void onAnimationCancel(android.animation.Animator a){
cancelled=true;
}

@Override
public void onAnimationEnd(android.animation.Animator a){
if(cancelled){
return;
}

params.height=ViewGroup.LayoutParams.WRAP_CONTENT;
box.setLayoutParams(params);
box.setAlpha(1f);
box.setVisibility(expand?View.VISIBLE:View.GONE);
}
});

activityAnimator=animator;
animator.start();
}

// A row with a title, a small hint and a spinner of fixed values (shown with their labels) that is kept in the draft setting "id"
/** Replaces the long dropdown of a spinner by a list of at most this many rows that scrolls inside. */
private void shortDropdown(final Spinner spinner,final int rows){
final android.widget.ListPopupWindow[] open=new android.widget.ListPopupWindow[1];

spinner.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,android.view.MotionEvent event){
if(event.getActionMasked()==android.view.MotionEvent.ACTION_UP){
if(!spinner.isEnabled()||(open[0]!=null&&open[0].isShowing())){
return true;
}

final android.widget.SpinnerAdapter source=spinner.getAdapter();

if(source==null||source.getCount()==0){
return true;
}

final android.widget.ListPopupWindow popup=new android.widget.ListPopupWindow(activity);
open[0]=popup;
popup.setAnchorView(spinner);
popup.setWidth(spinner.getWidth());
popup.setHeight(Math.min(source.getCount(),rows)*dp(40));
popup.setModal(true);

// A very thin solid border: the border color of the spinners, a bit darker (70%)
float density=activity.getResources().getDisplayMetrics().density;
int line=Math.max(1,Math.round(density*0.75f));
int borderColor=android.graphics.Color.rgb(
Math.round(android.graphics.Color.red(COLOR_ACCENT)*0.7f),
Math.round(android.graphics.Color.green(COLOR_ACCENT)*0.7f),
Math.round(android.graphics.Color.blue(COLOR_ACCENT)*0.7f));
GradientDrawable frame=new GradientDrawable();
// 95% opaque
frame.setColor((COLOR_SOUND_BG&0x00FFFFFF)|0xF2000000);
frame.setStroke(line,borderColor);
popup.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(frame,line));

// The rows of the normal dropdown, a little lower, the chosen one lighter
popup.setAdapter(new android.widget.BaseAdapter(){
@Override
public int getCount(){
return source.getCount();
}

@Override
public Object getItem(int position){
return source.getItem(position);
}

@Override
public long getItemId(int position){
return position;
}

@Override
public View getView(int position,View convertView,ViewGroup parentView){
View row=source.getDropDownView(position,convertView,parentView);

if(row instanceof TextView){
row.setMinimumHeight(dp(40));
((TextView)row).setMinHeight(dp(40));
row.setPadding(dp(12),dp(6),dp(12),dp(6));
}

row.setBackgroundColor(position==spinner.getSelectedItemPosition()?0x33FFFFFF:0x00000000);
return row;
}
});

popup.setOnItemClickListener(new AdapterView.OnItemClickListener(){
@Override
public void onItemClick(AdapterView<?> parent,View view,int position,long id){
spinner.setSelection(position);
popup.dismiss();
}
});

popup.show();

if(popup.getListView()!=null){
popup.setSelection(Math.max(0,spinner.getSelectedItemPosition()-1));
}
}

return true;
}
});
}

private void addValueSpinnerRow(LinearLayout parent,String title,String hint,final int[] values,String[] labels,final int id,final int fallbackIndex){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(4),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text(title,12f,false,COLOR_SUBTEXT));
names.addView(text(hint,10f,false,COLOR_HINT));
row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final Spinner spinner=new Spinner(activity);
styleSoundSpinner(spinner);
spinner.setAdapter(createSoundStyledAdapter(labels));
row.addView(spinner,new LinearLayout.LayoutParams(dp(90),dp(44)));

parent.addView(row);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> adapterView,View view,int position,long itemId){
if(binding||position<0||position>=values.length){
return;
}

if(id==ExtraSettings.LA_INACTIVE_S){
// OFF keeps the time that was in use before it, for the NOTIFICATION backup
int shown=values[position]>0?values[position]:draft.getInt(id);

if(shown>0){
draft.setInt(ExtraSettings.LA_INACTIVE_LAST_S,shown);
}
}

draft.setInt(id,values[position]);
updateSaveState();
}

@Override
public void onNothingSelected(AdapterView<?> adapterView){}
});

binders.add(new Runnable(){
@Override
public void run(){
int value=draft.getInt(id);
int index=fallbackIndex;

for(int i=0;i<values.length;i++){
if(values[i]==value){
index=i;
break;
}
}

spinner.setSelection(index);
}
});
}

private TextView activitySummary;
private boolean activitySummaryBusy=false;
private boolean activitySummaryAgain=false;

/** "10 Records (1.2 MB)": the number of records and the size of the database files plus all saved screenshots. Safe from any thread. */
private void updateActivitySummary(){
if(activitySummary==null){
return;
}

synchronized(this){
if(activitySummaryBusy){
activitySummaryAgain=true;
return;
}
activitySummaryBusy=true;
}

new Thread(new Runnable(){
@Override
public void run(){
String caption;

try{
int count=LastActivityDb.hasAny(activity)?LastActivityDb.get(activity).count():0;
long bytes=LastActivityDb.storageBytes(activity);
caption=count+(count==1?" Record":" Records")+" ("+formatBytes(bytes)+")";
}catch(Throwable t){
caption="0 Records (0 B)";
}

final String text=caption;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(activitySummary!=null){
activitySummary.setText(text);
}
}
});

boolean again;

synchronized(ExtraSettingsPage.this){
again=activitySummaryAgain;
activitySummaryAgain=false;
activitySummaryBusy=false;
}

if(again){
updateActivitySummary();
}
}
},"nbw3-last-activity-size").start();
}

private static String formatBytes(long bytes){
if(bytes<1024){
return bytes+" B";
}

double kb=bytes/1024.0;

if(kb<1024){
return String.format(java.util.Locale.US,"%.0f KB",kb);
}

double mb=kb/1024.0;

if(mb<1024){
return String.format(java.util.Locale.US,mb<10?"%.2f MB":(mb<100?"%.1f MB":"%.0f MB"),mb);
}

return String.format(java.util.Locale.US,"%.2f GB",mb/1024.0);
}

private void confirmDeleteActivity(){
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete all activity records?")
.setMessage("This permanently deletes every Last Activity record and every screenshot saved with them.")
.setPositiveButton("DELETE",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
new Thread(new Runnable(){
@Override
public void run(){
LastActivityDb.get(activity).clearAll();
AppLog.w("[INFO] [ExtraSettings] All Last Activity records deleted by the user...");

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
refreshLogInfo();
Toast.makeText(activity,"All activity records deleted",Toast.LENGTH_SHORT).show();
}
});
}
},"nbw3-last-activity-clear").start();
}
})
.setNegativeButton("Cancel",null)
.show();
}

// A row "label ........ 3" where the number is a link that opens a box to type a new one
private void addLimitLink(LinearLayout parent,String label,final String message,final int id){
final TextView value=link("");

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);

TextView name=text(label,12f,false,COLOR_SUBTEXT);
row.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
row.addView(value,new LinearLayout.LayoutParams(dp(56),ViewGroup.LayoutParams.WRAP_CONTENT));

parent.addView(row);

final String title=label;

value.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showNumberDialog(
title,
message,
ExtraSettings.minInt(id),
ExtraSettings.maxInt(id),
draft.getInt(id),
new IntCallback(){
@Override
public void onValue(int number){
draft.setInt(id,number);
value.setText(String.valueOf(number));
updateSaveState();
}
}
);
}
});

binders.add(new Runnable(){
@Override
public void run(){
value.setText(String.valueOf(draft.getInt(id)));
}
});
}

// ----- Current log information -----

/** Starts the 3 second refresh (only while this page is on screen) and refreshes right away. */
public void startLogInfoTimer(){
logInfoHandler.removeCallbacks(logInfoRunnable);
refreshLogInfo();
logInfoHandler.postDelayed(logInfoRunnable,3000L);
}

public void stopLogInfoTimer(){
logInfoHandler.removeCallbacks(logInfoRunnable);
}

/** Updates the Current log file line and enables the VIEW MOST RECENT LOG FILE button only when there is a log file. */
public void refreshLogInfo(){
refreshLogInfo(false);
}

/**
 * skipLineWhenLoggingOff is used by the 3 second timer: while the Enable Logging switch is off the
 * Current log file line is left as it is. Opening the page, APPLY, Reset and DELETE ALL LOGS always update it.
 */
private void refreshLogInfo(boolean skipLineWhenLoggingOff){
if(logInfoValue==null){
return;
}

boolean loggingOn=draft==null||draft.getBool(ExtraSettings.LOGGING_ENABLED);

if(loggingOn||!skipLineWhenLoggingOff){
String info=LogTools.describeCurrentLog();

if(!info.contentEquals(logInfoValue.getText())){
logInfoValue.setText(info);
}
}

if(viewLogButton!=null){
boolean hasLog=LogViewer.hasLogFile(activity);

if(viewLogButton.isEnabled()!=hasLog){
viewLogButton.setEnabled(hasLog);
viewLogButton.setAlpha(hasLog?1f:0.4f);
}
}

updateActivitySummary();

if(viewActivityButton!=null){
boolean hasRecord=LastActivityDb.hasAny(activity);

if(viewActivityButton.isEnabled()!=hasRecord){
viewActivityButton.setEnabled(hasRecord);
viewActivityButton.setAlpha(hasRecord?1f:0.4f);
}
}
}

// ----- Download & save all logs -----

private void startLogDownload(){
if(!LogTools.hasLogs()){
Toast.makeText(activity,"There are no log files yet",Toast.LENGTH_SHORT).show();
return;
}

try{
Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("application/zip");
intent.putExtra(Intent.EXTRA_TITLE,LogTools.suggestedZipName());

pendingPick=PICK_LOGS;
activity.startActivityForResult(intent,REQUEST_SAVE_LOGS);
}catch(Exception e){
AppLog.w("[ERROR] [ExtraSettingsPage] Could not open the save dialog: "+e+"...");
Toast.makeText(activity,"Could not open the save dialog",Toast.LENGTH_SHORT).show();
}
}

/** Called by MainActivity with the place the user picked for the zip (null if nothing was picked). */
public void onLogsDestinationPicked(final Uri uri){
int mode=pendingPick;
pendingPick=PICK_LOGS;

if(uri==null){
return;
}

if(mode==PICK_EXPORT){
runExport(uri);
return;
}

if(mode==PICK_IMPORT){
runImport(uri);
return;
}

new Thread(new Runnable(){
@Override
public void run(){
String message;

try{
int count=LogTools.zipLogsTo(activity,uri);

AppLog.w("[INFO] [ExtraSettings] Logs saved as zip ("+count+" files)...");
message="Saved "+count+" log files";
}catch(Exception e){
AppLog.w("[ERROR] [ExtraSettings] Saving the logs failed: "+e+"...");
message="Could not save the logs";
}

final String toastText=message;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
Toast.makeText(activity,toastText,Toast.LENGTH_LONG).show();
}
});
}
}).start();
}

// ----- Delete all logs -----

private void confirmDeleteLogs(){
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete all logs?")
.setMessage("This permanently deletes every file in the log folder, the previous logs included.")
.setPositiveButton("DELETE",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
int count=AppLog.deleteAllLogFiles();

AppLog.w("[INFO] [ExtraSettings] All logs deleted by the user ("+count+" files)...");

refreshLogInfo();

Toast.makeText(activity,"Deleted "+count+" files",Toast.LENGTH_SHORT).show();
}
})
.setNegativeButton("Cancel",null)
.show();
}

// ===================== Import / Export Settings =====================

private void buildBackupCard(){
// This card comes last, after the APPLY / RESET TO DEFAULTS row (which sits below the list)
ViewGroup below=actions.getParent() instanceof ViewGroup?(ViewGroup)actions.getParent():list;
LinearLayout card=newCard("Import / Export Settings",below);

if(below!=list){
((LinearLayout.LayoutParams)card.getLayoutParams()).topMargin=dp(10);
}

TextView hint=text("Save all your settings to one file, or load them from such a file (for example on a new phone). It covers this page, the Time Announcer, the Floating Multi-action Button, the Auto-Rotate rules and the Notification History settings. Widget settings and running state (uptime, saved volumes) are not included. Press APPLY first for changes you have not saved yet.",11f,false,COLOR_HINT);
card.addView(hint);

LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setPadding(0,dp(10),0,0);

Button export=smallButton("EXPORT SETTINGS",COLOR_ACCENT);
LinearLayout.LayoutParams exportParams=new LinearLayout.LayoutParams(0,dp(36),1f);
exportParams.rightMargin=dp(4);
buttons.addView(export,exportParams);

Button importButton=smallButton("IMPORT SETTINGS",COLOR_LINK);
LinearLayout.LayoutParams importParams=new LinearLayout.LayoutParams(0,dp(36),1f);
importParams.leftMargin=dp(4);
buttons.addView(importButton,importParams);

card.addView(buttons);

export.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startSettingsExport();
}
});

importButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startSettingsImport();
}
});
}

private void startSettingsExport(){
try{
Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("application/json");
intent.putExtra(Intent.EXTRA_TITLE,SettingsBackup.suggestedName());

pendingPick=PICK_EXPORT;
activity.startActivityForResult(intent,REQUEST_SAVE_LOGS);
}catch(Exception e){
pendingPick=PICK_LOGS;
AppLog.w("[ERROR] [ExtraSettingsPage] Could not open the save dialog for the settings: "+e+"...");
Toast.makeText(activity,"Could not open the save dialog",Toast.LENGTH_SHORT).show();
}
}

private void startSettingsImport(){
try{
Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("*/*");

pendingPick=PICK_IMPORT;
activity.startActivityForResult(intent,REQUEST_SAVE_LOGS);
}catch(Exception e){
pendingPick=PICK_LOGS;
AppLog.w("[ERROR] [ExtraSettingsPage] Could not open the file picker for the settings: "+e+"...");
Toast.makeText(activity,"Could not open the file picker",Toast.LENGTH_SHORT).show();
}
}

private void runExport(final Uri uri){
new Thread(new Runnable(){
@Override
public void run(){
String message;

try{
int count=SettingsBackup.exportTo(activity,uri);
message="Exported "+count+" settings";
}catch(Exception e){
AppLog.w("[ERROR] [ExtraSettings] Exporting the settings failed: "+e+"...");
message="Could not export the settings";
}

final String toastText=message;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
Toast.makeText(activity,toastText,Toast.LENGTH_LONG).show();
}
});
}
}).start();
}

// The file is read and checked first; only after the user agrees are the settings replaced
private void runImport(final Uri uri){
new Thread(new Runnable(){
@Override
public void run(){
SettingsBackup.Plan found=null;
String error=null;

try{
found=SettingsBackup.read(activity,uri);
}catch(Exception e){
AppLog.w("[ERROR] [ExtraSettings] Reading the settings file failed: "+e+"...");
error=e.getMessage()!=null&&e.getMessage().length()>0?e.getMessage():"Could not read this file";
}

final SettingsBackup.Plan plan=found;
final String errorText=error;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(plan==null){
Toast.makeText(activity,errorText,Toast.LENGTH_LONG).show();
return;
}

confirmImport(plan);
}
});
}
}).start();
}

private void confirmImport(final SettingsBackup.Plan plan){
String message="Import "+plan.count+" settings from this file? Your current settings are replaced"
+(plan.skipped>0?" ("+plan.skipped+" entries of the file cannot be used and are skipped)":"")
+". Changes on this page that are not applied are lost, and the app restarts afterwards.";

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Import settings?")
.setMessage(message)
.setPositiveButton("IMPORT",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
applyImport(plan);
}
})
.setNegativeButton("Cancel",null)
.show();
}

private void applyImport(final SettingsBackup.Plan plan){
new Thread(new Runnable(){
@Override
public void run(){
boolean ok=true;

try{
SettingsBackup.apply(activity,plan);
}catch(Exception e){
ok=false;
AppLog.w("[ERROR] [ExtraSettings] Importing the settings failed: "+e+"...");
}

final boolean success=ok;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(!success){
Toast.makeText(activity,"Could not import the settings",Toast.LENGTH_LONG).show();
return;
}

showRestartAfterImport();
}
});
}
}).start();
}

private void showRestartAfterImport(){
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Settings imported")
.setMessage("The app has to restart to use them. It closes now and opens again by itself; if it does not, just open it again.")
.setCancelable(false)
.setPositiveButton("RESTART NOW",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
SettingsBackup.restartApp(activity);
}
})
.show();
}

// ===================== Card 2: Sounds & Vibration =====================

// Repeat Unplugged Alert: the checkbox, the vibration checkbox and the three small spinners
private void buildRepeatAlertGroup(LinearLayout card){
addCheck(card,"Repeat Unplugged Alert until the Device is Plugged-In again, etc...",ExtraSettings.REPEAT_UNPLUGGED_ALERT);

// Repeat Times (greyed out with the checkbox above) and Auto-activate (greyed out with
// "Override App Volume Levels while the Phone is in use") side by side, like the vibration spinners
LinearLayout timesRow=new LinearLayout(activity);
timesRow.setOrientation(LinearLayout.HORIZONTAL);
timesRow.setGravity(Gravity.BOTTOM);
timesRow.setPadding(dp(28),dp(2),0,0);

LinearLayout timesColumn=addCompactSpinner(
timesRow,
"Repeat Times (sound plays in total)",
ExtraSettings.REPEAT_TIMES,
new int[]{0,2,4,5,10,15,20,30,50,100},
new String[]{"Forever (default)","2x","4x","5x","10x","15x","20x","30x","50x","100x"},
new String[]{"Forever","2x","4x","5x","10x","15x","20x","30x","50x","100x"},
0,
0
);

LinearLayout autoColumn=addCompactSpinner(
timesRow,
"Auto-activate (idle time)",
ExtraSettings.AUTO_ACTIVATE_S,
new int[]{0,5,10,20,30,60,120,300,480,600,900,1200,1800,3600,5400,7200},
new String[]{"Off (default)","5 seconds","10 seconds","20 seconds","30 seconds","1 minute","2 minutes","5 minutes","8 minutes","10 minutes","15 minutes","20 minutes","30 minutes","1 hour","1½ hours","2 hours"},
new String[]{"Off","5s","10s","20s","30s","1m","2m","5m","8m","10m","15m","20m","30m","1hr","1½hr","2hr"},
0,
dp(4)
);

// An empty slot keeps both spinners as wide as the three vibration spinners below
timesRow.addView(new View(activity),new LinearLayout.LayoutParams(0,1,1f));
card.addView(timesRow);

TextView autoNote=text("Auto-activate: once the phone has not been in use for this long, Repeat Unplugged Alert is switched on by itself. Off = never. It works while Override App Volume Levels while the Phone is in use is on, and it is not greyed out by the Repeat checkbox.",10f,false,COLOR_HINT);
autoNote.setPadding(dp(32),dp(2),0,dp(2));
card.addView(autoNote);

// Everything below belongs to the checkbox above: indented, greyed out while it is off
LinearLayout repeatBox=new LinearLayout(activity);
repeatBox.setOrientation(LinearLayout.VERTICAL);
repeatBox.setPadding(dp(28),0,0,dp(6));

addCheck(repeatBox,"Also stop the Alert with Fingerprint, PIN or Pattern",ExtraSettings.REPEAT_FINGERPRINT_STOP);

TextView fingerprintNote=text("Screen off or phone locked: unlocking the phone (fingerprint, PIN, pattern, etc.) stops the alert. Screen on and unlocked: 3 seconds after the alert starts a small dialog appears; touch the fingerprint sensor or tap PIN / Pattern. Needs a fingerprint or screen lock set up on the phone, and Display over other apps for the dialog.",10f,false,COLOR_HINT);
fingerprintNote.setPadding(dp(32),0,0,dp(4));
repeatBox.addView(fingerprintNote);

// The vibration checkbox comes after Repeat Times, followed by its own three spinners
addCheck(repeatBox,"Vibrate while the Alert is being Played",ExtraSettings.REPEAT_VIBRATE_ENABLED);

LinearLayout spinnerRow=new LinearLayout(activity);
spinnerRow.setOrientation(LinearLayout.HORIZONTAL);
spinnerRow.setGravity(Gravity.BOTTOM);
spinnerRow.setPadding(0,0,0,0);

LinearLayout delayColumn=addCompactSpinner(
spinnerRow,
"Repeat Delay",
ExtraSettings.REPEAT_DELAY_MS,
new int[]{0,250,500,1000,1500,2000,2500,3000,5000},
new String[]{"0 ms (no repeat delay)","250 ms","500 ms","1000 ms","1500 ms (default)","2000 ms","2500 ms","3000 ms","5000 ms"},
new String[]{"0 ms","250 ms","500 ms","1000 ms","1500 ms","2000 ms","2500 ms","3000 ms","5000 ms"},
4,
0
);

LinearLayout durationColumn=addCompactSpinner(
spinnerRow,
"Vibration Duration",
ExtraSettings.REPEAT_VIB_DURATION_MS,
new int[]{500,1000,1500,2000,2500},
new String[]{"500 ms","1000 ms (default)","1500 ms","2000 ms","2500 ms"},
new String[]{"500 ms","1000 ms","1500 ms","2000 ms","2500 ms"},
1,
dp(4)
);

LinearLayout intensityColumn=addCompactSpinner(
spinnerRow,
"Vibration Intensity",
ExtraSettings.REPEAT_VIB_INTENSITY,
new int[]{0,25,50,75,100,125,150,180,200,225,255},
new String[]{"Device Default (0)","25","50","75","100","125","150","180 (default)","200","225","255 (maximum)"},
new String[]{"Default (0)","25","50","75","100","125","150","180","200","225","255"},
7,
dp(4)
);

repeatBox.addView(spinnerRow);
card.addView(repeatBox);

// Order matters: the parent gate first, then the gates that depend on it
gate(ExtraSettings.REPEAT_UNPLUGGED_ALERT,timesColumn);
gate(ExtraSettings.PHONE_USE_LIMIT_ENABLED,autoColumn);
gate(ExtraSettings.REPEAT_UNPLUGGED_ALERT,repeatBox);
gate(ExtraSettings.REPEAT_VIBRATE_ENABLED,ExtraSettings.REPEAT_UNPLUGGED_ALERT,durationColumn);
gate(ExtraSettings.REPEAT_VIBRATE_ENABLED,ExtraSettings.REPEAT_UNPLUGGED_ALERT,intensityColumn);
}

/**
 * One column of a row of side by side spinners: a small label and a compact spinner.
 * The spinner shows the short text when closed and the full text in its list.
 */
private LinearLayout addCompactSpinner(LinearLayout row,String title,final int id,final int[] values,String[] fullLabels,final String[] shortLabels,final int defaultIndex,int leftMargin){
LinearLayout column=new LinearLayout(activity);
column.setOrientation(LinearLayout.VERTICAL);

TextView label=text(title,10f,false,COLOR_HINT);
label.setGravity(Gravity.BOTTOM);
label.setPadding(dp(2),0,0,dp(2));
column.addView(label);

final Spinner spinner=new Spinner(activity);
styleSoundSpinner(spinner);
spinner.setPadding(dp(6),dp(2),dp(2),dp(2));

final String[] full=fullLabels;

ArrayAdapter<String> adapter=new ArrayAdapter<String>(
activity,
android.R.layout.simple_spinner_item,
full
){
private View style(View v,boolean dropDown,int position){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFFFFFFFF);
t.setSingleLine(true);
t.setGravity(Gravity.CENTER_VERTICAL);

if(dropDown){
t.setText(full[position]);
t.setTextSize(13f);
t.setMinHeight(dp(44));
t.setPadding(dp(12),dp(6),dp(12),dp(6));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setText(shortLabels[position]);
t.setTextSize(11f);
t.setMinHeight(dp(30));
t.setPadding(dp(2),dp(2),dp(2),dp(2));
t.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0);
}
}

return v;
}

@Override
public View getView(int position,View convertView,ViewGroup parentView){
return style(super.getView(position,convertView,parentView),false,position);
}

@Override
public View getDropDownView(int position,View convertView,ViewGroup parentView){
return style(super.getDropDownView(position,convertView,parentView),true,position);
}
};

spinner.setAdapter(adapter);
column.addView(spinner,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(40)));

LinearLayout.LayoutParams columnParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
columnParams.leftMargin=leftMargin;
row.addView(column,columnParams);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parentView,View view,int position,long itemId){
if(binding||position<0||position>=values.length){
return;
}

draft.setInt(id,values[position]);
updateSaveState();
}

@Override
public void onNothingSelected(AdapterView<?> parentView){}
});

binders.add(new Runnable(){
@Override
public void run(){
int value=draft.getInt(id);
int index=defaultIndex;

for(int i=0;i<values.length;i++){
if(values[i]==value){
index=i;
break;
}
}

spinner.setSelection(index);
}
});

return column;
}

private void buildSoundsCard(){
LinearLayout card=newCard("Sounds & Vibration");

addEventGroup(
card,
"Plugged–In",
ExtraSettings.PLUGGED_VIB_ENABLED,
ExtraSettings.PLUGGED_VIB_COUNT,
ExtraSettings.PLUGGED_VIB_INTENSITY,
ExtraSettings.PLUGGED_VIB_DURATION_MS,
ExtraSettings.PLUGGED_VIB_GAP_MS,
ExtraSettings.PLUGGED_SOUND_ENABLED,
ExtraSettings.PLUGGED_SOUND,
ExtraSettings.PLUGGED_SOUND_DELAY_MS,
ExtraSettings.PLUGGED_SOUND_LOUDER,
ExtraSettings.PLUGGED_SOUND_VOLUME
);

card.addView(divider());

addEventGroup(
card,
"Unplugged",
ExtraSettings.UNPLUGGED_VIB_ENABLED,
ExtraSettings.UNPLUGGED_VIB_COUNT,
ExtraSettings.UNPLUGGED_VIB_INTENSITY,
ExtraSettings.UNPLUGGED_VIB_DURATION_MS,
ExtraSettings.UNPLUGGED_VIB_GAP_MS,
ExtraSettings.UNPLUGGED_SOUND_ENABLED,
ExtraSettings.UNPLUGGED_SOUND,
ExtraSettings.UNPLUGGED_SOUND_DELAY_MS,
ExtraSettings.UNPLUGGED_SOUND_LOUDER,
ExtraSettings.UNPLUGGED_SOUND_VOLUME
);

card.addView(divider());
buildRepeatAlertGroup(card);
card.addView(divider());
card.addView(groupTitle("Time Announcer Service"));

addCheck(card,"Change Device's Volume",ExtraSettings.TA_CHANGE_VOLUME);
addCheck(card,"Request Audio Focus",ExtraSettings.TA_REQUEST_FOCUS);
addCheck(card,"Lower the media volume when it's already higher",ExtraSettings.TA_LOWER_VOLUME_IF_HIGHER);

addFloatField(card,"Speech rate","",ExtraSettings.TA_SPEECH_RATE);
addFloatField(card,"Pitch","",ExtraSettings.TA_PITCH);

card.addView(divider());
buildPhoneUseGroup(card);
}

// ===================== Volume limits while the phone is in use =====================

private static final int[] IDLE_SECONDS={10,20,30,40,50,60,120,180,300,900};

private void buildPhoneUseGroup(LinearLayout card){
// ----- Switch (the part in brackets is smaller) -----
LinearLayout switchRow=new LinearLayout(activity);
switchRow.setOrientation(LinearLayout.HORIZONTAL);
switchRow.setGravity(Gravity.CENTER_VERTICAL);

final CheckBox limitSwitch=newCheckControl();
switchRow.addView(limitSwitch);

String main="Override App Volume Levels while the Phone is in use ";
String small="(the repeating unplugged alert is overridden on its first sound only)";
SpannableString label=new SpannableString(main+small);
label.setSpan(new RelativeSizeSpan(0.8f),main.length(),main.length()+small.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

TextView labelView=text("",12f,false,COLOR_SUBTEXT);
labelView.setText(label);

LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
labelParams.leftMargin=dp(6);
switchRow.addView(labelView,labelParams);

card.addView(switchRow);

limitSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED,checked);
updateGates();
updateSaveState();
}
});

binders.add(new Runnable(){
@Override
public void run(){
limitSwitch.setChecked(draft.getBool(ExtraSettings.PHONE_USE_LIMIT_ENABLED));
}
});

// Everything below is only active while the switch is on
LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(0,dp(6),0,0);

TextView hint=text("The phone counts as in use when the screen is on and unlocked and it was touched, unlocked or switched on within the in-use timeout. Then the app uses exactly these volumes, lower or higher than normal.",11f,false,COLOR_HINT);
hint.setPadding(0,0,0,dp(4));
box.addView(hint);

addVolumeLimitRow(box,"Announcer",ExtraSettings.PHONE_USE_ANNOUNCER_PCT);
addVolumeLimitRow(box,"Plugged–In",ExtraSettings.PHONE_USE_PLUGGED_PCT);
addVolumeLimitRow(box,"Unplugged",ExtraSettings.PHONE_USE_UNPLUGGED_PCT);

addIdleTimeRow(box);

card.addView(box);
gate(ExtraSettings.PHONE_USE_LIMIT_ENABLED,box);
}

// A slider row like the font size rows of the widget cards: "name  [-----o-----]  50%"
private void addVolumeLimitRow(LinearLayout parent,final String label,final int id){
final int min=ExtraSettings.minInt(id);
final int max=ExtraSettings.maxInt(id);

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(2),0,dp(2));

TextView name=text(label,12f,false,COLOR_SUBTEXT);
name.setSingleLine(true);
row.addView(name,new LinearLayout.LayoutParams(dp(78),ViewGroup.LayoutParams.WRAP_CONTENT));

final SeekBar bar=new SeekBar(activity);
bar.setMax(max-min);
bar.setPadding(dp(10),0,dp(10),0);
tintSeekBar(bar);
row.addView(bar,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

// The percentage is a link: tap it to type a number instead of sliding
final TextView value=text("",12f,true,COLOR_LINK);
value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
value.setPaintFlags(value.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);
value.setPadding(dp(4),dp(6),0,dp(6));
row.addView(value,new LinearLayout.LayoutParams(dp(46),ViewGroup.LayoutParams.WRAP_CONTENT));

parent.addView(row);

bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(SeekBar seekBar,int progress,boolean fromUser){
int percent=min+progress;

value.setText(percent+"%");

if(!fromUser||binding){
return;
}

draft.setInt(id,percent);
updateSaveState();
}

@Override
public void onStartTrackingTouch(SeekBar seekBar){}

@Override
public void onStopTrackingTouch(SeekBar seekBar){}
});

value.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showNumberDialog(
label+" in-use volume",
"Enter a percentage from "+min+" to "+max,
min,
max,
draft.getInt(id),
new IntCallback(){
@Override
public void onValue(int number){
draft.setInt(id,number);
bar.setProgress(number-min);
value.setText(number+"%");
updateSaveState();
}
}
);
}
});

binders.add(new Runnable(){
@Override
public void run(){
int percent=draft.getInt(id);

bar.setProgress(percent-min);
value.setText(percent+"%");
}
});
}

// "Idle time ........ [40 s]"
private void addIdleTimeRow(LinearLayout parent){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(6),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text("In-use timeout",12f,false,COLOR_SUBTEXT));
names.addView(text("Counts as in use for this long after a touch",10f,false,COLOR_HINT));
row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

String[] items=new String[IDLE_SECONDS.length];

for(int i=0;i<IDLE_SECONDS.length;i++){
items[i]=IDLE_SECONDS[i]+" s";
}

final Spinner spinner=new Spinner(activity);
styleSoundSpinner(spinner);
spinner.setAdapter(createSoundStyledAdapter(items));
row.addView(spinner,new LinearLayout.LayoutParams(dp(100),dp(44)));

parent.addView(row);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> adapterView,View view,int position,long itemId){
if(binding||position<0||position>=IDLE_SECONDS.length){
return;
}

draft.setInt(ExtraSettings.PHONE_USE_IDLE_S,IDLE_SECONDS[position]);
updateSaveState();
}

@Override
public void onNothingSelected(AdapterView<?> adapterView){}
});

binders.add(new Runnable(){
@Override
public void run(){
int seconds=draft.getInt(ExtraSettings.PHONE_USE_IDLE_S);
int index=3;// 40 s (the default)

for(int i=0;i<IDLE_SECONDS.length;i++){
if(IDLE_SECONDS[i]==seconds){
index=i;
break;
}
}

spinner.setSelection(index);
}
});
}

private void addEventGroup(
LinearLayout card,
String eventName,
int vibEnabled,
int vibCount,
int vibIntensity,
int vibDuration,
int vibGap,
int soundEnabled,
int sound,
int soundDelay,
int soundLouder,
int soundVolume
){
card.addView(groupTitle(eventName));

// ----- Vibration -----
addCheck(card,eventName+" Vibration Effect",vibEnabled);

LinearLayout vibration=new LinearLayout(activity);
vibration.setOrientation(LinearLayout.VERTICAL);
vibration.setPadding(dp(28),0,0,dp(6));

addIntField(vibration,"Number of vibrations","",vibCount);
addIntField(vibration,"Intensity (0 = device default)","",vibIntensity);
addIntField(vibration,"Duration of each vibration","ms",vibDuration);
addIntField(vibration,"Delay between vibrations","ms",vibGap);

card.addView(vibration);
gate(vibEnabled,vibration);

// ----- Sound -----
addCheck(card,eventName+" Sound Effect",soundEnabled);

LinearLayout soundBox=new LinearLayout(activity);
soundBox.setOrientation(LinearLayout.VERTICAL);
soundBox.setPadding(dp(28),dp(2),0,dp(6));

addSoundRow(soundBox,sound,soundLouder,soundVolume);
addIntField(soundBox,"Delay before the sound plays (0 = none)","ms",soundDelay);

// Checkbox and volume spinner side by side in one horizontal row
LinearLayout volumeRow=new LinearLayout(activity);
volumeRow.setOrientation(LinearLayout.HORIZONTAL);
volumeRow.setGravity(Gravity.CENTER_VERTICAL);

CheckBox louderBox=addCheck(volumeRow,"Play the Sound Effect at a different Volume",soundLouder);
louderBox.setLayoutParams(new LinearLayout.LayoutParams(dp(140),ViewGroup.LayoutParams.WRAP_CONTENT));

Spinner volumeSpinner=addVolumeSpinner(volumeRow,soundVolume);

soundBox.addView(volumeRow);

card.addView(soundBox);

// Order matters: the parent gate first, then the child gate that depends on it
gate(soundEnabled,soundBox);
gate(soundLouder,soundEnabled,volumeSpinner);
}

// A spinner with the sounds of assets/sounds and a play button next to it
private void addSoundRow(LinearLayout parent,final int id,final int louderId,final int volumeId){
List<String> files=EventEffects.listSounds(activity);

final ArrayList<String> values=new ArrayList<String>();
ArrayList<String> labels=new ArrayList<String>();

values.add("");
labels.add("(none)");

for(String file:files){
values.add(file);
labels.add(EventEffects.displayName(file));
}

// The page is built before the draft exists: use the values that are saved right now
String savedSound=ExtraSettings.getString(id);

if(savedSound.length()>0&&!values.contains(savedSound)){
values.add(savedSound);
labels.add(EventEffects.displayName(savedSound)+" (missing)");
}

final Spinner spinner=new Spinner(activity);

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_SOUND_BG);
background.setStroke(dp(2),COLOR_ACCENT);
background.setCornerRadius(dp(8));

spinner.setBackground(background);
spinner.setPadding(dp(10),dp(4),dp(10),dp(4));
spinner.setPopupBackgroundDrawable(new ColorDrawable(COLOR_SOUND_BG));
shortDropdown(spinner,5);

ArrayAdapter<String> adapter=new ArrayAdapter<String>(
activity,
android.R.layout.simple_spinner_item,
labels.toArray(new String[0])
){
private View style(View v,boolean dropDown){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFFFFFFFF);
t.setTextSize(14f);
t.setSingleLine(true);
t.setGravity(Gravity.CENTER_VERTICAL);

if(dropDown){
t.setMinHeight(dp(48));
t.setPadding(dp(12),dp(8),dp(12),dp(8));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setMinHeight(dp(34));
t.setPadding(dp(2),dp(4),dp(2),dp(4));
t.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0);
}
}

return v;
}

@Override
public View getView(int position,View convertView,ViewGroup parentView){
return style(super.getView(position,convertView,parentView),false);
}

@Override
public View getDropDownView(int position,View convertView,ViewGroup parentView){
return style(super.getDropDownView(position,convertView,parentView),true);
}
};

adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
spinner.setAdapter(adapter);

Button play=new Button(activity);
play.setText("PLAY");
play.setTextSize(12f);
play.setTextColor(0xFF101820);
play.setAllCaps(true);
play.setMinWidth(0);
play.setMinimumWidth(0);
play.setMinHeight(0);
play.setMinimumHeight(0);
play.setPadding(dp(14),0,dp(14),0);
play.setBackgroundTintList(ColorStateList.valueOf(COLOR_ACCENT));

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);

row.addView(spinner,new LinearLayout.LayoutParams(0,dp(44),1f));

LinearLayout.LayoutParams playParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(44));
playParams.leftMargin=dp(8);
row.addView(play,playParams);

parent.addView(row);

if(files.isEmpty()){
TextView none=text("No sounds found in assets/sounds",11f,false,COLOR_HINT);
none.setPadding(0,dp(4),0,0);
parent.addView(none);
}

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> adapterView,View view,int position,long itemId){
if(binding||position<0||position>=values.size()){
return;
}

draft.setString(id,values.get(position));
updateSaveState();
}

@Override
public void onNothingSelected(AdapterView<?> adapterView){}
});

final Button playButton=play;

play.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
// STOP: this button's sound is playing, so a second tap stops it
if(isPreviewPlaying(playButton)){
EventEffects.stopPreviewSound(previewListener);

// Normally the interrupted callback already did this; make sure the label is right
playButton.setText("PLAY");
previewButtons.values().remove(playButton);
return;
}

int position=spinner.getSelectedItemPosition();
String file=position>=0&&position<values.size()?values.get(position):"";

if(file.length()==0){
Toast.makeText(activity,"Pick a sound first",Toast.LENGTH_SHORT).show();
return;
}

// Playing replaces any other sound of this page (that button goes back to PLAY)
previewSessionCounter++;

long session=previewSessionCounter;

previewButtons.put(Long.valueOf(session),playButton);
playButton.setText("STOP");

EventEffects.playSound(activity,file,draft.getBool(louderId),draft.getInt(volumeId),session,previewListener);
}
});

binders.add(new Runnable(){
@Override
public void run(){
int index=values.indexOf(draft.getString(id));

spinner.setSelection(index<0?0:index);
}
});
}

// Shared dark-indigo spinner styling used by sound, volume, and toast-position selectors
private void styleSoundSpinner(Spinner spinner){
GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_SOUND_BG);
background.setStroke(dp(2),COLOR_ACCENT);
background.setCornerRadius(dp(8));
spinner.setBackground(background);
spinner.setPadding(dp(10),dp(4),dp(10),dp(4));
spinner.setPopupBackgroundDrawable(new ColorDrawable(COLOR_SOUND_BG));
shortDropdown(spinner,5);
}

private ArrayAdapter<String> createSoundStyledAdapter(String[] labels){
return new ArrayAdapter<String>(
activity,
android.R.layout.simple_spinner_item,
labels
){
private View style(View v,boolean dropDown){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFFFFFFFF);
t.setTextSize(14f);
t.setSingleLine(true);
t.setGravity(Gravity.CENTER_VERTICAL);
if(dropDown){
t.setMinHeight(dp(48));
t.setPadding(dp(12),dp(8),dp(12),dp(8));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setMinHeight(dp(34));
t.setPadding(dp(2),dp(4),dp(2),dp(4));
t.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0);
}
}
return v;
}
@Override
public View getView(int position,View convertView,ViewGroup parentView){
return style(super.getView(position,convertView,parentView),false);
}
@Override
public View getDropDownView(int position,View convertView,ViewGroup parentView){
return style(super.getDropDownView(position,convertView,parentView),true);
}
};
}

// Volume selector used by both Plugged-In and Unplugged sound effects
private Spinner addVolumeSpinner(LinearLayout parent,final int id){
final ArrayList<Integer> values=new ArrayList<Integer>();
ArrayList<String> labels=new ArrayList<String>();
for(int value=10;value<=90;value+=10){
values.add(Integer.valueOf(value));
labels.add(value+"%");
}
final Spinner spinner=new Spinner(activity);
styleSoundSpinner(spinner);
ArrayAdapter<String> adapter=createSoundStyledAdapter(labels.toArray(new String[0]));
spinner.setAdapter(adapter);

LinearLayout.LayoutParams spinnerParams=new LinearLayout.LayoutParams(dp(135),dp(44));
spinnerParams.leftMargin=dp(8);
parent.addView(spinner,spinnerParams);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parentView,View view,int position,long itemId){
if(binding||position<0||position>=values.size()) return;
draft.setInt(id,values.get(position).intValue());
updateSaveState();
}
@Override
public void onNothingSelected(AdapterView<?> parentView){}
});
binders.add(new Runnable(){
@Override
public void run(){
int value=draft.getInt(id);
int index=(value-10)/10;
if(index<0||index>=values.size()) index=8;
spinner.setSelection(index);
}
});
return spinner;
}

// ===================== Card 3: Status Bar and Notification Content =====================

private void buildStatusBarCard(){
LinearLayout card=newCard("Status Bar and Notification Content");

addCheck(card,"Show Day of the Month in Status Bar",ExtraSettings.SHOW_DAY_IN_STATUS_BAR);
addCheck(card,"Show Current Date & Time",ExtraSettings.SHOW_DATE_TIME);
addCheck(card,"Show Time Unplugged",ExtraSettings.SHOW_UNPLUGGED);
addCheck(card,"Show Charger Status",ExtraSettings.SHOW_CHARGER);
addCheck(card,"Show Time Announcer Service Status",ExtraSettings.SHOW_TIME_ANNOUNCER);
addCheck(card,"Show Plugged–In Time",ExtraSettings.SHOW_PLUGGED);
addCheck(card,"Show Auto–Rotate Tool Status",ExtraSettings.SHOW_AUTOROTATE);
addCheck(card,"Show Clipboard History Status",ExtraSettings.SHOW_CLIPBOARD_HISTORY);
addCheck(card,"Show Notification History Tool Status",ExtraSettings.SHOW_HISTORY_TOOL);
addCheck(card,"Show Battery Temperature",ExtraSettings.SHOW_BATTERY_TEMP);
addCheck(card,"Show Bypass Charging Status (might require root)",ExtraSettings.SHOW_BYPASS_CHARGING);
addCheck(card,"Show Application Uptime",ExtraSettings.SHOW_UPTIME);
addCheck(card,"Show Last Activity (Usage access or Accessibility)",ExtraSettings.SHOW_LAST_ACTIVITY);
}

// ===================== Card 4: Auto–Rotate Helper Settings =====================

private void buildAutoRotateCard(){
LinearLayout card=newCard("Auto–Rotate Helper Settings");

// ----- Load the list of apps only when asked -----
addCheck(card,"Load List of Available Apps on-Demand",ExtraSettings.APPLIST_ON_DEMAND);

TextView onDemandHint=text("On: the Auto–Rotate Helper page shows a Load List of Apps button and the app list is not loaded in the background after the app starts.",11f,false,COLOR_HINT);
onDemandHint.setPadding(0,dp(2),0,dp(8));
card.addView(onDemandHint);

// Only used while on-demand loading is off
LinearLayout delayBox=new LinearLayout(activity);
delayBox.setOrientation(LinearLayout.VERTICAL);

addIntField(delayBox,"Load app list after launch","ms",ExtraSettings.APPLIST_LOAD_DELAY_MS);

TextView appListHint=text("When on-demand loading is off, the Auto–Rotate Tool app list is loaded in the background this long after the app starts, so its page opens without lag.",11f,false,COLOR_HINT);
appListHint.setPadding(0,dp(2),0,0);
delayBox.addView(appListHint);

card.addView(delayBox);
gateInverse(ExtraSettings.APPLIST_ON_DEMAND,delayBox);

card.addView(divider());

// ----- Enable Auto-Rotate Toasts -----
addCheck(card,"Enable Auto–Rotate Toasts",ExtraSettings.AUTOROTATE_TOASTS_ENABLED);

card.addView(divider());

// ----- Enable Auto-Rotate Helper for UNSET Apps -----
final CheckBox unsetOverlayBox=addCheck(card,"Enable Auto–Rotate Overlay for Unset Apps",ExtraSettings.UNSET_HELPER_ENABLED);

TextView unsetHint=text("When an app that is NOT SET in the Auto–Rotate Helper (an unset app) comes to the front, a small overlay shows for a moment with ON and OFF buttons for the screen auto-rotation and whether it is on or off now. It never changes the app's NOT SET rule. Needs Display over other apps and Modify system settings. Drag the overlay to move it (it snaps to the center of the screen); its spot is remembered until Position below is changed. Tap the eye icon to hide it for that app: 1st tap 15 s, 2nd tap 30 s, 3rd tap 2 min, 4th tap until the app is restarted, RESET TO DEFAULTS is tapped or APPLY is tapped while this checkbox is on (the eye fades with every tap).",11f,false,COLOR_HINT);
unsetHint.setPadding(0,dp(2),0,dp(8));
card.addView(unsetHint);

LinearLayout unsetLook=new LinearLayout(activity);
unsetLook.setOrientation(LinearLayout.VERTICAL);
unsetLook.setPadding(dp(28),0,0,0);

addIntField(unsetLook,"Overall opacity (whole overlay)","%",ExtraSettings.UNSET_OVERALL_OPACITY);
addColorRow(unsetLook,"Text color",ExtraSettings.UNSET_TEXT_COLOR);
addColorRow(unsetLook,"Border color",ExtraSettings.UNSET_BORDER_COLOR);
addColorRow(unsetLook,"Background color",ExtraSettings.UNSET_BG_COLOR);
addIntField(unsetLook,"Background opacity","%",ExtraSettings.UNSET_BG_OPACITY);
addIntField(unsetLook,"Text opacity","%",ExtraSettings.UNSET_TEXT_OPACITY);
addIntField(unsetLook,"Icon opacity (rotate icon and eye)","%",ExtraSettings.UNSET_ICON_OPACITY);
addChoiceRow(unsetLook,"Position",ExtraSettings.UNSET_POSITION,new String[]{"Top","Middle","Bottom"});
addIntField(unsetLook,"Show for","ms",ExtraSettings.UNSET_DURATION_MS);

card.addView(unsetLook);
gate(ExtraSettings.UNSET_HELPER_ENABLED,unsetLook);

card.addView(divider());

// ----- Auto-Rotate Helper Alternative for all Apps (a quick-settings style tile) -----
final CheckBox unsetAltBox=addCheck(card,"Use Auto–Rotate Helper Alternative for all Apps",ExtraSettings.UNSET_ALT_ENABLED);

TextView altHint=text("Instead of the overlay above, a small tile shows for a moment (Show for) every time another app comes to the front and every time the device is turned. Tap it to change the rotation for that app; the tap is saved for the app and applied again whenever it comes to the front. Greyish = no setting yet, bluish = a setting; arrows = auto-rotate on. Without root a tap switches auto-rotate on or off and saves ON / OFF as the rule of that app in the Auto–Rotate Helper page; holding the tile sets the rule to NOT SET and brings back the quick settings rotation as it was before the app came to the front. With the root functionality below the taps go in a loop of three (first the orientation opposite to the one the screen has now, then the other one, then auto-rotate on), saved by the tile itself, and the rules of the Auto–Rotate Helper page are not used. If root is denied or not available the tile switches to the no-root mode by itself and goes back to the root mode when you tap the tile and root answers again.",11f,false,COLOR_HINT);
altHint.setPadding(0,dp(2),0,dp(4));
card.addView(altHint);

LinearLayout altRow=addChoiceRow(card,"Overlay position",ExtraSettings.UNSET_ALT_POSITION,new String[]{"Top Left","Top Center","Top Right","Center Left","Center Screen","Center Right","Bottom Left","Bottom Center","Bottom Right","Custom (dragged)"},150);
gate(ExtraSettings.UNSET_ALT_ENABLED,altRow);

LinearLayout altShapeRow=addChoiceRow(card,"Overlay shape",ExtraSettings.UNSET_ALT_SHAPE,new String[]{"Circular","Square-shaped"},150);
gate(ExtraSettings.UNSET_ALT_ENABLED,altShapeRow);

CheckBox altAccessBox=addCheck(card,"Use the Accessibility window (needs Touch & App Detector; shows over Files etc.)",ExtraSettings.UNSET_ALT_ACCESSIBILITY);
gate(ExtraSettings.UNSET_ALT_ENABLED,altAccessBox);

CheckBox altSnapBox=addCheck(card,"Allow overlay to snap to preset positions",ExtraSettings.UNSET_ALT_SNAP);
gate(ExtraSettings.UNSET_ALT_ENABLED,altSnapBox);

LinearLayout altSnapRow=addIntField(card,"Snap distance","dp",ExtraSettings.UNSET_ALT_SNAP_DP);
gate(ExtraSettings.UNSET_ALT_SNAP,ExtraSettings.UNSET_ALT_ENABLED,altSnapRow);

CheckBox altForceBox=addCheck(card,"Use tile functionality to force screen orientation (Root)",ExtraSettings.UNSET_ALT_FORCE_ORIENT);
// Ticking it asks for root first: without root the box stays unticked (the tile then has two states: auto-rotate on / off)
guardRootCheck(altForceBox,ExtraSettings.UNSET_ALT_FORCE_ORIENT,"Forcing the screen orientation");
gate(ExtraSettings.UNSET_ALT_ENABLED,altForceBox);

CheckBox altSaveBox=addCheck(card,"Root functionality: save the tile's setting for each app (unticked + APPLY clears all saved settings)",ExtraSettings.TILE_SAVE);
gate(ExtraSettings.UNSET_ALT_ENABLED,altSaveBox);

CheckBox altClearBox=addCheck(card,"Long press the tile to clear the setting of that app (NOT SET)",ExtraSettings.TILE_LONG_CLEAR);
gate(ExtraSettings.UNSET_ALT_ENABLED,altClearBox);

card.addView(divider());

// The look of the tile
LinearLayout altLook=new LinearLayout(activity);
altLook.setOrientation(LinearLayout.VERTICAL);
altLook.setPadding(0,0,0,0);

addColorRow(altLook,"Background color: no setting yet (grey)",ExtraSettings.UNSET_ALT_BG_OFF_COLOR);
addColorRow(altLook,"Background color: saved setting (blue)",ExtraSettings.UNSET_ALT_BG_ON_COLOR);
addColorRow(altLook,"Icon color: no setting yet",ExtraSettings.UNSET_ALT_ICON_OFF_COLOR);
addColorRow(altLook,"Icon color: saved setting",ExtraSettings.UNSET_ALT_ICON_ON_COLOR);
addIntField(altLook,"Background opacity (transparency)","%",ExtraSettings.UNSET_ALT_BG_OPACITY);
addIntField(altLook,"Icon opacity","%",ExtraSettings.UNSET_ALT_ICON_OPACITY);
addIntField(altLook,"Overall opacity (whole tile)","%",ExtraSettings.UNSET_ALT_OVERALL_OPACITY);
addIntField(altLook,"Background blur","",ExtraSettings.UNSET_ALT_BLUR);
addIntField(altLook,"Button size","dp",ExtraSettings.UNSET_ALT_SIZE_DP);
addIntField(altLook,"Show for","ms",ExtraSettings.UNSET_ALT_SHOW_MS);
addIntField(altLook,"Stay after a tap","ms",ExtraSettings.UNSET_ALT_AFTER_TAP_MS);

TextView blurHint=text("Blur softens what is behind the tile. It needs Android 12 or newer with window blur allowed by the system, and 0 turns it off. A lower opacity lets more of it show through.",11f,false,COLOR_HINT);
blurHint.setPadding(0,dp(2),0,dp(4));
altLook.addView(blurHint);

card.addView(altLook);
gate(ExtraSettings.UNSET_ALT_ENABLED,altLook);

// The overlay and its alternative never run together: turning one on turns the other off (both can be off)
makeExclusive(unsetOverlayBox,ExtraSettings.UNSET_HELPER_ENABLED,unsetAltBox,ExtraSettings.UNSET_ALT_ENABLED);
}

// A checkbox that needs root: ticking it asks su first. Without root a message shows and the box stays unticked.
private void guardRootCheck(final CheckBox box,final int id,final String what){
box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

if(!checked){
draft.setBool(id,false);
updateGates();
updateSaveState();
return;
}

// Stays unticked until root answered
setCheckedQuietly(box,false);
draft.setBool(id,false);
updateGates();
updateSaveState();

box.setEnabled(false);
android.widget.Toast.makeText(activity,"Checking Root Access...",android.widget.Toast.LENGTH_SHORT).show();

new Thread(new Runnable(){
@Override
public void run(){
final boolean rootOk=probeRoot();

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
box.setEnabled(true);

if(rootOk){
setCheckedQuietly(box,true);
draft.setBool(id,true);
updateGates();
updateSaveState();
}else{
android.widget.Toast.makeText(activity,what+" needs Root Access, which is not available or was denied",android.widget.Toast.LENGTH_LONG).show();
}
}
});
}
},"nbw3-root-probe").start();
}
});
}

private boolean probeRoot(){
try{
// The checkbox was ticked on purpose: root is really asked for, also right after it was refused
RootSession.forgetFailure();
return RootSession.exec(activity,"id",6000L,new StringBuilder())==0;
}catch(Exception e){
return false;
}
}

private void makeExclusive(final CheckBox first,final int firstId,final CheckBox second,final int secondId){
first.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(firstId,checked);

if(checked&&draft.getBool(secondId)){
draft.setBool(secondId,false);
setCheckedQuietly(second,false);
}

updateGates();
updateSaveState();
}
});

second.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(secondId,checked);

if(checked&&draft.getBool(firstId)){
draft.setBool(firstId,false);
setCheckedQuietly(first,false);
}

updateGates();
updateSaveState();
}
});
}

private void setCheckedQuietly(CheckBox box,boolean checked){
boolean was=binding;
binding=true;

try{
box.setChecked(checked);
}finally{
binding=was;
}
}

// ===================== Card 5: Custom Toast Settings =====================

private void buildToastCard(){
LinearLayout card=newCard("Custom Toast Settings");

// ----- Enable Custom Toasts (off by default) -----
addCheck(card,"Enable Custom Toasts",ExtraSettings.TOAST_ENABLED);
card.addView(divider());

addIntField(card,"Background opacity","%",ExtraSettings.TOAST_OPACITY);
addColorRow(card,"Background color",ExtraSettings.TOAST_BG_COLOR);
addColorRow(card,"Text color",ExtraSettings.TOAST_TEXT_COLOR);
addIntField(card,"Text opacity","%",ExtraSettings.TOAST_TEXT_OPACITY);
addIntField(card,"Text size","sp",ExtraSettings.TOAST_TEXT_SIZE_SP);

card.addView(divider());

addIntField(card,"Corner radius","dp",ExtraSettings.TOAST_CORNER_DP);
addIntField(card,"Horizontal padding","dp",ExtraSettings.TOAST_PAD_H_DP);
addIntField(card,"Vertical padding","dp",ExtraSettings.TOAST_PAD_V_DP);
addIntField(card,"Maximum width (of the screen)","%",ExtraSettings.TOAST_MAX_WIDTH_PERCENT);

card.addView(divider());

addChoiceRow(card,"Position",ExtraSettings.TOAST_POSITION,new String[]{"Top","Middle","Bottom"});
addIntField(card,"Duration","ms",ExtraSettings.TOAST_DURATION_MS);
addIntField(card,"Top / bottom offset","dp",ExtraSettings.TOAST_OFFSET_DP);

card.addView(divider());

addCheck(card,"Fade in and out",ExtraSettings.TOAST_FADE);

LinearLayout fade=new LinearLayout(activity);
fade.setOrientation(LinearLayout.VERTICAL);
fade.setPadding(dp(28),0,0,0);

addIntField(fade,"Fade time","ms",ExtraSettings.TOAST_FADE_MS);

card.addView(fade);
gate(ExtraSettings.TOAST_FADE,fade);
}

// The Floating Multi-action Button settings belong to the Widget Settings page; this page copies them untouched
private static void keepFloatingMuteValues(ExtraSettings.Values target,ExtraSettings.Values source){
int[] ids={
ExtraSettings.FMB_NORMAL_TEXT_COLOR,ExtraSettings.FMB_NORMAL_BORDER_COLOR,ExtraSettings.FMB_NORMAL_FILL_COLOR,
ExtraSettings.FMB_MUTED_TEXT_COLOR,ExtraSettings.FMB_MUTED_BORDER_COLOR,ExtraSettings.FMB_MUTED_FILL_COLOR,
ExtraSettings.FMB_FILL_OPACITY,ExtraSettings.FMB_HOLD_MS,
ExtraSettings.FMB_BUTTON_SIZE_DP,ExtraSettings.FMB_TEXT_SIZE_DP
};

for(int id:ids){
target.setInt(id,source.getInt(id));
}
}

// ===================== Controls =====================

private LinearLayout newCard(String title){
return newCard(title,list);
}

private LinearLayout newCard(String title,ViewGroup target){
LinearLayout card=new LinearLayout(activity);
card.setOrientation(LinearLayout.VERTICAL);
card.setPadding(dp(10),dp(10),dp(10),dp(10));
card.setBackgroundResource(R.drawable.bg_service_card);

LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
cardParams.bottomMargin=dp(8);
card.setLayoutParams(cardParams);

TextView heading=text(title,13f,true,COLOR_TEXT);
heading.setPadding(0,0,0,dp(8));
card.addView(heading);

target.addView(card);

return card;
}

private CheckBox addCheck(LinearLayout parent,String label,final int id){
final CheckBox box=new CheckBox(activity);
box.setText(label);
box.setTextColor(COLOR_SUBTEXT);
box.setTextSize(12f);

if(Build.VERSION.SDK_INT>=21){
box.setButtonTintList(new ColorStateList(
new int[][]{
new int[]{android.R.attr.state_checked},
new int[]{}
},
new int[]{COLOR_ACCENT,COLOR_HINT}
));
}

parent.addView(box);

box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(id,checked);
updateGates();
updateSaveState();
}
});

binders.add(new Runnable(){
@Override
public void run(){
box.setChecked(draft.getBool(id));
}
});

return box;
}

// A row "label (range) ........ [number box]"
private LinearLayout fieldRow(LinearLayout parent,String label,String rangeText,EditText field){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);

names.addView(text(label,12f,false,COLOR_SUBTEXT));
names.addView(text(rangeText,10f,false,COLOR_HINT));

row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

LinearLayout.LayoutParams fieldParams=new LinearLayout.LayoutParams(dp(88),dp(40));
fieldParams.leftMargin=dp(8);
row.addView(field,fieldParams);

parent.addView(row);

return row;
}

private EditText makeField(boolean decimal,int maxLength){
EditText field=new EditText(activity);

if(decimal){
field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
}else{
field.setInputType(InputType.TYPE_CLASS_NUMBER);
}

field.setSingleLine(true);
field.setGravity(Gravity.CENTER);
field.setTextSize(13f);
field.setTextColor(COLOR_TEXT);
field.setHintTextColor(COLOR_HINT);
field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
field.setPadding(dp(6),0,dp(6),0);

GradientDrawable background=new GradientDrawable();
background.setColor(0xFF0E2336);
background.setStroke(dp(1),COLOR_DIVIDER);
background.setCornerRadius(dp(8));
field.setBackground(background);

return field;
}

// A whole number box with its limits taken from ExtraSettings
private LinearLayout addIntField(LinearLayout parent,String label,String unit,final int id){
final int min=ExtraSettings.minInt(id);
final int max=ExtraSettings.maxInt(id);

final EditText field=makeField(false,String.valueOf(max).length());

// Sizes show their unit on both numbers ("10 KB - 3000 KB"), so the first number is not just a 10
boolean sizeUnit=unit.equals("KB")||unit.equals("MB");
String range=sizeUnit?min+" "+unit+" - "+max+" "+unit:min+" - "+max+(unit.length()>0?" "+unit:"");
final String message="Enter a number from "+min+" to "+max+(sizeUnit?" "+unit:"");

LinearLayout row=fieldRow(parent,label,range,field);

final Integer key=Integer.valueOf(id);

fieldViews.put(key,field);
fieldMessages.put(key,message);

field.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int start,int count,int after){}

@Override
public void onTextChanged(CharSequence s,int start,int before,int count){}

@Override
public void afterTextChanged(Editable s){
if(binding){
return;
}

boolean ok=false;

try{
int value=Integer.parseInt(s.toString().trim());

if(value>=min&&value<=max){
draft.setInt(id,value);
ok=true;
}
}catch(Exception ignored){}

if(ok){
invalid.remove(key);
field.setError(null);
}else{
invalid.add(key);
}

updateSaveState();
}
});

field.setOnFocusChangeListener(new View.OnFocusChangeListener(){
@Override
public void onFocusChange(View v,boolean hasFocus){
if(!hasFocus&&invalid.contains(key)){
field.setError(message);
}
}
});

binders.add(new Runnable(){
@Override
public void run(){
field.setText(String.valueOf(draft.getInt(id)));
}
});

return row;
}

// A decimal number box (speech rate, pitch)
private LinearLayout addFloatField(LinearLayout parent,String label,String unit,final int id){
final float min=ExtraSettings.minFloat(id);
final float max=ExtraSettings.maxFloat(id);

final EditText field=makeField(true,5);

// Sizes show their unit on both numbers ("10 KB - 3000 KB"), so the first number is not just a 10
boolean sizeUnit=unit.equals("KB")||unit.equals("MB");
String range=sizeUnit?min+" "+unit+" - "+max+" "+unit:min+" - "+max+(unit.length()>0?" "+unit:"");
final String message="Enter a number from "+min+" to "+max+(sizeUnit?" "+unit:"");

LinearLayout row=fieldRow(parent,label,range,field);

final Integer key=Integer.valueOf(id);

fieldViews.put(key,field);
fieldMessages.put(key,message);

field.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int start,int count,int after){}

@Override
public void onTextChanged(CharSequence s,int start,int before,int count){}

@Override
public void afterTextChanged(Editable s){
if(binding){
return;
}

boolean ok=false;

try{
float value=Float.parseFloat(s.toString().trim().replace(',','.'));

if(value>=min&&value<=max){
draft.setFloat(id,value);
ok=true;
}
}catch(Exception ignored){}

if(ok){
invalid.remove(key);
field.setError(null);
}else{
invalid.add(key);
}

updateSaveState();
}
});

field.setOnFocusChangeListener(new View.OnFocusChangeListener(){
@Override
public void onFocusChange(View v,boolean hasFocus){
if(!hasFocus&&invalid.contains(key)){
field.setError(message);
}
}
});

binders.add(new Runnable(){
@Override
public void run(){
field.setText(String.valueOf(draft.getFloat(id)));
}
});

return row;
}

// Same color box as the text colors of the widget settings: tap it to pick a color
private void addColorRow(LinearLayout parent,final String label,final int id){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

TextView name=text(label,12f,false,COLOR_SUBTEXT);
row.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final View box=new View(activity);
// As wide as the edit fields of this page
row.addView(box,new LinearLayout.LayoutParams(dp(88),dp(26)));

parent.addView(row);

View.OnClickListener open=new View.OnClickListener(){
@Override
public void onClick(View v){
ColorPickerDialog.show(
activity,
label,
draft.getInt(id),
ExtraSettings.getDefaults().getInt(id),
new ColorPickerDialog.Callback(){
@Override
public void onColor(int argb){
draft.setInt(id,argb);
paintColorBox(box,argb);
updateSaveState();
}
}
);
}
};

row.setOnClickListener(open);
box.setOnClickListener(open);

binders.add(new Runnable(){
@Override
public void run(){
paintColorBox(box,draft.getInt(id));
}
});
}

private void paintColorBox(View box,int color){
GradientDrawable d=new GradientDrawable();
d.setColor(color|0xFF000000);
d.setCornerRadius(dp(6));
d.setStroke(dp(1),0xFFE4EAF0);
box.setBackground(d);
}

// A row "label ........ [spinner]" with the light spinner look used on the widget cards
private void addChoiceRow(LinearLayout parent,String label,final int id,String[] items){
addChoiceRow(parent,label,id,items,90);
}

private LinearLayout addChoiceRow(LinearLayout parent,String label,final int id,String[] items,int widthDp){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

TextView name=text(label,12f,false,COLOR_SUBTEXT);
row.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final Spinner spinner=new Spinner(activity);
styleSoundSpinner(spinner);
ArrayAdapter<String> adapter=createSoundStyledAdapter(items);
spinner.setAdapter(adapter);

row.addView(spinner,new LinearLayout.LayoutParams(dp(widthDp),dp(44)));

parent.addView(row);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> adapterView,View view,int position,long itemId){
if(binding){
return;
}

draft.setInt(id,position);
updateSaveState();
}

@Override
public void onNothingSelected(AdapterView<?> adapterView){}
});

binders.add(new Runnable(){
@Override
public void run(){
spinner.setSelection(draft.getInt(id));
}
});

return row;
}

// ===================== Number dialog (log limits, uptime interval) =====================

private void showNumberDialog(String title,String message,final int min,final int max,int current,final IntCallback callback){
final EditText input=new EditText(activity);
input.setInputType(InputType.TYPE_CLASS_NUMBER);
input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(4)});
input.setSingleLine(true);
input.setTextColor(COLOR_TEXT);
input.setHint(min+" - "+max);
input.setHintTextColor(COLOR_HINT);
input.setText(String.valueOf(current));
input.setSelection(input.getText().length());

LinearLayout box=new LinearLayout(activity);
box.setPadding(dp(20),dp(8),dp(20),0);
box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

final AlertDialog dialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle(title)
.setMessage(message+" ("+min+" to "+max+")")
.setView(box)
.setPositiveButton("OK",null)
.setNegativeButton("Cancel",null)
.create();

dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
dialog.show();

dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
int value;

try{
value=Integer.parseInt(input.getText().toString().trim());
}catch(Exception e){
input.setError("Enter a number from "+min+" to "+max);
return;
}

if(value<min||value>max){
input.setError("Enter a number from "+min+" to "+max);
return;
}

callback.onValue(value);
dialog.dismiss();
}
});
}

// ===================== View helpers =====================

private int dp(int value){
return Math.round(value*density);
}

private TextView text(String value,float sp,boolean bold,int color){
TextView t=new TextView(activity);
t.setText(value);
t.setTextSize(sp);
t.setTextColor(color);

if(bold){
t.setTypeface(Typeface.DEFAULT_BOLD);
}

return t;
}

private TextView section(String value){
TextView t=text(value,12f,true,COLOR_TEXT);
t.setPadding(0,0,0,dp(4));
return t;
}

// Heading of a group inside a card
private TextView groupTitle(String value){
TextView t=text(value,12f,true,COLOR_ACCENT);
t.setPadding(0,0,0,dp(4));
return t;
}

// Small button like the GRANT buttons of the Auto–Rotate Helper page
private Button smallButton(String label,int tint){
Button b=new Button(activity);
b.setText(label);
b.setTextSize(11f);
b.setTextColor(0xFF101820);
b.setSingleLine(true);
b.setMinHeight(0);
b.setMinimumHeight(0);
b.setMinWidth(0);
b.setMinimumWidth(0);
b.setPadding(dp(8),0,dp(8),0);
b.setBackgroundTintList(ColorStateList.valueOf(tint));
return b;
}

// A button with the dropdown boxes' dark bluish fill, 2 dp cyan border and a cyan touch ripple, but the corners of the
// normal buttons (2 dp, not the 8 dp of the dropdown boxes)
// Like the dropdown boxes (rounded 8 dp, cyan border), but the fill is a slight gradient from their dark blue to a soft purple
private void purpleOutlineButton(Button b){
GradientDrawable shape=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{COLOR_SOUND_BG,0xFF4A3478});
shape.setStroke(dp(2),COLOR_ACCENT);
shape.setCornerRadius(dp(8));

b.setBackgroundTintList(null);

if(Build.VERSION.SDK_INT>=21){
GradientDrawable mask=new GradientDrawable();
mask.setColor(0xFFFFFFFF);
mask.setCornerRadius(dp(8));
b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x3318C8D0),shape,mask));
}else{
b.setBackground(shape);
}
}

private void outlineButton(Button b){
GradientDrawable shape=new GradientDrawable();
shape.setColor(COLOR_SOUND_BG);
shape.setStroke(dp(2),COLOR_ACCENT);
shape.setCornerRadius(dp(2));

b.setBackgroundTintList(null);

if(Build.VERSION.SDK_INT>=21){
b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x3318C8D0),shape,null));
}else{
b.setBackground(shape);
}
}

// A button painted with a left-to-right gradient (instead of one flat colour), with the usual touch ripple
private void gradientButton(Button b,int from,int to){
android.graphics.drawable.GradientDrawable gradient=new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,new int[]{from,to});
gradient.setCornerRadius(dp(2));

// The normal button background has an empty margin around its colour (4 dp at the sides, 6 dp above and below);
// the gradient gets the same margin, so this button is as tall as the buttons next to it
android.graphics.drawable.InsetDrawable inset=new android.graphics.drawable.InsetDrawable(gradient,dp(4),dp(6),dp(4),dp(6));

b.setBackgroundTintList(null);

if(Build.VERSION.SDK_INT>=21){
b.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x44FFFFFF),inset,null));
}else{
b.setBackground(inset);
}
}

// Underlined blue value: tap it to type a number
private TextView link(String value){
TextView t=text(value,12f,true,COLOR_LINK);
t.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
t.setPaintFlags(t.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);
t.setPadding(dp(8),dp(6),0,dp(6));
return t;
}

private View divider(){
View v=new View(activity);
v.setBackgroundColor(COLOR_DIVIDER);

LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(1));
params.topMargin=dp(10);
params.bottomMargin=dp(10);
v.setLayoutParams(params);

return v;
}

// A checkbox without text (the label is a separate text next to it), tinted like the other checkboxes
private CheckBox newCheckControl(){
CheckBox box=new CheckBox(activity);

if(Build.VERSION.SDK_INT>=21){
box.setButtonTintList(new ColorStateList(
new int[][]{
new int[]{android.R.attr.state_checked},
new int[]{}
},
new int[]{COLOR_ACCENT,COLOR_HINT}
));
}

return box;
}

private void tintSeekBar(SeekBar bar){
if(Build.VERSION.SDK_INT>=21){
bar.setProgressTintList(ColorStateList.valueOf(0xFF3498DB));
bar.setThumbTintList(ColorStateList.valueOf(0xFFE0E0E0));
}
}

}
