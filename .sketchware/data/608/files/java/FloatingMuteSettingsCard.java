package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.Spanned;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.util.DisplayMetrics;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

/**
 * The "FMB Settings" part of the Widget Settings page: it is added to the end of the
 * "FMB Tool (Floating Multi-action Button)" card, below a divider.
 *
 * The settings themselves live in ExtraSettings (the floating button reads them from there).
 * Every control edits a draft copy; nothing is stored until APPLY is pressed.
 * RESET TO DEFAULTS asks for confirmation first and then loads the defaults into the draft
 * (press APPLY to keep them).
 */
public class FloatingMuteSettingsCard{

private static final int COLOR_TEXT=0xFFFFFFFF;
private static final int COLOR_SUBTEXT=0xFFD5E2EE;
private static final int COLOR_HINT=0xFF8FA7BA;
private static final int COLOR_DIVIDER=0xFF29465E;
private static final int COLOR_ACCENT=0xFF18C8D0;

// Every setting this card edits
private static final int[] IDS={
ExtraSettings.FMB_NORMAL_TEXT_COLOR,
ExtraSettings.FMB_NORMAL_BORDER_COLOR,
ExtraSettings.FMB_NORMAL_FILL_COLOR,
ExtraSettings.FMB_MUTED_TEXT_COLOR,
ExtraSettings.FMB_MUTED_BORDER_COLOR,
ExtraSettings.FMB_MUTED_FILL_COLOR,
ExtraSettings.FMB_FILL_OPACITY,
ExtraSettings.FMB_HOLD_MS,
ExtraSettings.FMB_BUTTON_SIZE_DP,
ExtraSettings.FMB_TEXT_SIZE_DP,
ExtraSettings.FMB_TAP_ACTION,
ExtraSettings.FMB_HOLD_ACTION,
ExtraSettings.FMB_DOUBLE_TAP_ACTION,
ExtraSettings.FMB_TRIPLE_TAP_ACTION,
ExtraSettings.FMB_TAP_WAIT_MS,
ExtraSettings.FMB_SCREENSHOT_QUALITY,
ExtraSettings.FMB_GPS_MAX_AGE_MIN,
ExtraSettings.FMB_SCREENSHOT_RESIZE_X100,
ExtraSettings.EM_SHOT_TIMER_S,
ExtraSettings.FMB_VOLUME_STEP_X100,
ExtraSettings.FMB_VOLUME_TEXT_COLOR,
ExtraSettings.FMB_VOLUME_FILL_COLOR,
ExtraSettings.FMB_VOLUME_TEXT_SIZE_DP,
ExtraSettings.EM_SLICES,
ExtraSettings.FMB_RIPPLE_COLOR,
ExtraSettings.FMB_RIPPLE_SPEED,
ExtraSettings.FMB_INV_RIPPLE_COLOR,
ExtraSettings.FMB_INV_RIPPLE_UNPLUG_COLOR,
ExtraSettings.FMB_INV_BORDER_UNPLUG_COLOR,
ExtraSettings.FMB_INV_BORDER_COLOR,
ExtraSettings.FMB_INV_SIZE_DP,
ExtraSettings.FMB_LABEL_STYLE,
ExtraSettings.FMB_INV_SPEED,
ExtraSettings.FMB_INV_PREVIEW_MS,
ExtraSettings.FMB_INV_PEEK_MS,
ExtraSettings.FMB_INV_FLASH_SIZE_DP,
ExtraSettings.FMB_INV_FLASH_COLOR,
ExtraSettings.FMB_INV_FLASH_BORDER_DP,
ExtraSettings.FMB_INV_FLASH_COUNT,
ExtraSettings.FMB_INV_FLASH_GAP_MS,
ExtraSettings.FMB_INV_FLASH_AFTER,
ExtraSettings.FMB_INV_RESTORE,
ExtraSettings.FMB_INV_FLASH_BG_COLOR,
ExtraSettings.FMB_INV_FLASH_AFTER_COLOR,
ExtraSettings.FMB_INV_FLASH_UNPLUG_COLOR,
ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_COLOR,
ExtraSettings.FMB_INV_MARK_COLOR,
ExtraSettings.FMB_INV_MARK_UNPLUG_COLOR,
ExtraSettings.FMB_INV_MARK_OPACITY,
ExtraSettings.FMB_INV_MARK_DELAY_MS,
ExtraSettings.FMB_INV_FLASH_LEAD_MS,
ExtraSettings.FMB_INV_FLASH_BG_OPACITY,
ExtraSettings.EM_PRESSED_ICON_COLOR,
ExtraSettings.EM_MUTED_ICON_COLOR,
ExtraSettings.EM_ICON_COLOR,
ExtraSettings.EM_BG_COLOR,
ExtraSettings.EM_BG_OPACITY
};

private final Activity activity;
private final ViewGroup parent;
private final int index;
private LinearLayout root;
private final float density;

private ExtraSettings.Values draft;

private final ArrayList<Runnable> binders=new ArrayList<Runnable>();
private final ArrayList<ArrayAdapter<String>> actionAdapters=new ArrayList<ArrayAdapter<String>>();
private final HashMap<Integer,EditText> fieldViews=new HashMap<Integer,EditText>();
private final HashMap<Integer,String> fieldMessages=new HashMap<Integer,String>();
private final HashSet<Integer> invalid=new HashSet<Integer>();

private Button applyButton;
private boolean binding=false;

/** Adds the card to parent at index (-1 = at the end). */
public FloatingMuteSettingsCard(Activity activity,ViewGroup parent,int index){
this.activity=activity;
this.parent=parent;
this.index=index;
this.density=activity.getResources().getDisplayMetrics().density;

ExtraSettings.init(activity);
draft=ExtraSettings.getValues();

build();
bindControls();

lastStoredTap=ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION);

// While this page is on screen, a Tap action changed by Next / Previous Action on the button shows up here at once
root.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
@Override
public void onViewAttachedToWindow(View v){
lastStoredTap=ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION);
ExtraSettings.addOnChangedListener(externalChange);
}

@Override
public void onViewDetachedFromWindow(View v){
ExtraSettings.removeOnChangedListener(externalChange);
}
});

if(root.isAttachedToWindow()){
ExtraSettings.addOnChangedListener(externalChange);
}
}

private int lastStoredTap=0;

// Runs after every save. Only a changed stored Tap action is taken over (other unsaved edits stay as they are).
private final Runnable externalChange=new Runnable(){
@Override
public void run(){
int stored=ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION);

if(stored==lastStoredTap){
return;
}

lastStoredTap=stored;
draft.setInt(ExtraSettings.FMB_TAP_ACTION,stored);
bindControls();
updateLabelState();
updateApplyState();
}
};

// ===================== Build =====================

private void build(){
LinearLayout card=new LinearLayout(activity);
card.setOrientation(LinearLayout.VERTICAL);

// Inside the FMB Tool card: no card of its own, just a divider and then the settings
boolean merged=parent.getId()==R.id.card_floating_mute;

if(merged){
LinearLayout.LayoutParams mergedParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
card.setLayoutParams(mergedParams);
}else{
card.setPadding(dp(10),dp(10),dp(10),dp(10));
card.setBackgroundResource(R.drawable.bg_service_card);

LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
cardParams.topMargin=dp(8);
cardParams.bottomMargin=dp(8);
card.setLayoutParams(cardParams);
}
root=card;

if(merged){
View firstDivider=divider();
((LinearLayout.LayoutParams)firstDivider.getLayoutParams()).topMargin=dp(14);
card.addView(firstDivider);
}

TextView heading=text("FMB Settings",13f,true,COLOR_TEXT);
heading.setPadding(0,0,0,dp(8));
card.addView(heading);

card.addView(groupTitle("Normal"));
addColorRow(card,"Text color",ExtraSettings.FMB_NORMAL_TEXT_COLOR);
addColorRow(card,"Outer border color",ExtraSettings.FMB_NORMAL_BORDER_COLOR);
addColorRow(card,"Inner fill color",ExtraSettings.FMB_NORMAL_FILL_COLOR);
addColorRow(card,"Ripples color",ExtraSettings.FMB_RIPPLE_COLOR);
addIntField(card,"Ripples speed","%",ExtraSettings.FMB_RIPPLE_SPEED);

card.addView(divider());

card.addView(groupTitle("Muted"));
addColorRow(card,"Text color",ExtraSettings.FMB_MUTED_TEXT_COLOR);
addColorRow(card,"Outer border color",ExtraSettings.FMB_MUTED_BORDER_COLOR);
addColorRow(card,"Inner fill color",ExtraSettings.FMB_MUTED_FILL_COLOR);

card.addView(divider());

card.addView(groupTitle("Size"));
addIntField(card,"Button size","dp",ExtraSettings.FMB_BUTTON_SIZE_DP);
addIntField(card,"Text size","dp",ExtraSettings.FMB_TEXT_SIZE_DP);

TextView sizeHint=text("Typing a button size sets a matching text size automatically; you can then change the text size yourself. If the text is too big for the button it is shrunk to fit.",11f,false,COLOR_HINT);
sizeHint.setPadding(0,dp(2),0,0);
card.addView(sizeHint);

card.addView(divider());

card.addView(groupTitle("Look and behavior"));
addIntField(card,"Inner fill opacity","%",ExtraSettings.FMB_FILL_OPACITY);
addIntField(card,"Hold time to mute","ms",ExtraSettings.FMB_HOLD_MS);

TextView hint=text("The ripple rings and the glow use the Ripples color; Ripples speed 100% is the normal pace and a higher number is faster.",11f,false,COLOR_HINT);
hint.setPadding(0,dp(2),0,0);
card.addView(hint);

card.addView(divider());

card.addView(groupTitle("Tap and hold actions"));
addActionSpinner(card,"Tap action","A short tap on the button",ExtraSettings.FMB_TAP_ACTION,
new String[]{"None (default)","Mute Device Sound","Open App","Take Screenshot","Take Screenshot (Root)","Take Screenshot with FMB","Turn Off FMB","Copy Screen Text","Screen Off (Root)","Homescreen","Volume Up","Volume Down","Expanded Menu","Make FMB Invisible"});
addActionSpinner(card,"Hold action","Hold time is set above",ExtraSettings.FMB_HOLD_ACTION,
new String[]{"None","Mute Device Sound (default)","Open App","Take Screenshot","Take Screenshot (Root)","Take Screenshot with FMB","Turn Off FMB","Copy Screen Text","Screen Off (Root)","Homescreen","Volume Up","Volume Down","Expanded Menu","Make FMB Invisible","Next Action →","Previous Action ←"});
addActionSpinner(card,"Double tap action","Two quick taps",ExtraSettings.FMB_DOUBLE_TAP_ACTION,
new String[]{"None (default)","Mute Device Sound","Open App","Take Screenshot","Take Screenshot (Root)","Take Screenshot with FMB","Turn Off FMB","Copy Screen Text","Screen Off (Root)","Homescreen","Volume Up","Volume Down","Expanded Menu","Make FMB Invisible","Next Action →","Previous Action ←"});
addActionSpinner(card,"Triple tap action","Three quick taps",ExtraSettings.FMB_TRIPLE_TAP_ACTION,
new String[]{"None","Mute Device Sound","Open App","Take Screenshot","Take Screenshot (Root)","Take Screenshot with FMB","Turn Off FMB","Copy Screen Text","Screen Off (Root)","Homescreen","Volume Up","Volume Down","Expanded Menu","Make FMB Invisible","Next Action →","Previous Action ← (default)"});
addIntField(card,"Wait for next tap","ms",ExtraSettings.FMB_TAP_WAIT_MS);
addIntField(card,"Screenshot Quality","%",ExtraSettings.FMB_SCREENSHOT_QUALITY);
addCheckField(card,"Convert to WEBP Instead",ExtraSettings.FMB_SCREENSHOT_WEBP);
addIntField(card,"Screenshot GPS: oldest location allowed (1 to 20160, 2 weeks)","min",ExtraSettings.FMB_GPS_MAX_AGE_MIN);
addCheckField(card,"Write EXIF data (with GPS) in screenshots",ExtraSettings.FMB_ROOT_EXIF);
addResizeField(card,"Screenshot Resize",ExtraSettings.FMB_SCREENSHOT_RESIZE_X100);
addIntField(card,"EM screenshot countdown","s",ExtraSettings.EM_SHOT_TIMER_S);
addCheckField(card,"Keep the button's hold action working while the EM is open",ExtraSettings.EM_BUTTON_HOLD);
addCheckField(card,"Keep EM slice open at countdown start (Root, +1 s)",ExtraSettings.EM_SHOT_STAY_OPEN);
addCheckField(card,"Hold EM screenshot slice for a 6 s countdown (Root)",ExtraSettings.EM_SHOT_HOLD);
addCheckField(card,"Double tap EM screenshot slice: hide FMB, screenshot, bring it back invisible",ExtraSettings.EM_SHOT_DOUBLE);
addCheckField(card,"Accessibility window: floating button and menu",ExtraSettings.FMB_ACCESSIBILITY);
addCheckField(card,"Accessibility window: notification alerts",ExtraSettings.ALERT_ACCESSIBILITY);
addCheckField(card,"Hold EM Copy Screen Text slice for a 6 s countdown",ExtraSettings.EM_COPY_HOLD);
addCheckField(card,"Show Android volume bar with Mute Media Volume",ExtraSettings.EM_MUTE_SHOW_UI);
addCheckField(card,"Show Android volume bar with Volume Up, Volume Down and Mute Device Sound",ExtraSettings.VOL_SHOW_UI);

card.addView(divider());

addDecimalField(card,"Volume step","%",ExtraSettings.FMB_VOLUME_STEP_X100);
addColorRow(card,"Volume text color",ExtraSettings.FMB_VOLUME_TEXT_COLOR);
addColorRow(card,"Volume inner fill color",ExtraSettings.FMB_VOLUME_FILL_COLOR);
addIntField(card,"Volume text size","dp",ExtraSettings.FMB_VOLUME_TEXT_SIZE_DP);

card.addView(divider());

addCheckField(card,"Show a message when Next or Previous Action changes the Tap action",ExtraSettings.FMB_STEP_TOAST);

card.addView(divider());

addLabelField(card);

card.addView(divider());

TextView emTitle=groupTitle("Expanded Menu (EM) Settings");
emAnchor=emTitle;
card.addView(emTitle);
addColorRow(card,"Icon color",ExtraSettings.EM_ICON_COLOR);
addColorRow(card,"Pressed icon color",ExtraSettings.EM_PRESSED_ICON_COLOR);
addColorRow(card,"Muted icon color",ExtraSettings.EM_MUTED_ICON_COLOR);
addColorRow(card,"Background color",ExtraSettings.EM_BG_COLOR);
addIntField(card,"Background opacity","%",ExtraSettings.EM_BG_OPACITY);
addCheckField(card,"Haptic feedback when a slice is touched",ExtraSettings.EM_HAPTIC);
addCheckField(card,"Arrange slices by last used (Volume Up and Down stay first)",ExtraSettings.EM_SORT_RECENT);
addSlicesBox(card);

card.addView(divider());

card.addView(groupTitle("FMB Invisible State"));
addCheckField(card,"Remind me by peeking every now and then (animation)",ExtraSettings.FMB_INV_REMIND);
addCheckField(card,"Peek once when a volume button is pressed (needs the Touch & App Detector)",ExtraSettings.FMB_INV_PEEK_VOLUME);
addCheckField(card,"Show a small + marker where the button is hidden (after the fade out and all flashes)",ExtraSettings.FMB_INV_MARK);
addCheckField(card,"Remember hidden state on app start up",ExtraSettings.FMB_REMEMBER_HIDDEN);

card.addView(divider());

addColorRow(card,"Ripples color",ExtraSettings.FMB_INV_RIPPLE_COLOR);
addCheckField(card,"Fade ripples to another color when charger is unplugged",ExtraSettings.FMB_INV_RIPPLE_UNPLUG);
addColorRow(card,"Unplugged ripples color",ExtraSettings.FMB_INV_RIPPLE_UNPLUG_COLOR);
addColorRow(card,"Unplugged ripples border color",ExtraSettings.FMB_INV_BORDER_UNPLUG_COLOR);
addColorRow(card,"Border color",ExtraSettings.FMB_INV_BORDER_COLOR);
addIntField(card,"Button size","dp",ExtraSettings.FMB_INV_SIZE_DP);
addIntField(card,"Ripples speed","%",ExtraSettings.FMB_INV_SPEED);
addIntField(card,"Preview time","ms",ExtraSettings.FMB_INV_PREVIEW_MS);
addIntField(card,"Peek every","ms",ExtraSettings.FMB_INV_PEEK_MS);

addActionSpinner(card,"Bring back from hidden state with","",ExtraSettings.FMB_INV_RESTORE,new String[]{"Double Tap","Tap"});
card.addView(divider());

addColorRow(card,"Marker border and text color (Plugged-In)",ExtraSettings.FMB_INV_MARK_COLOR);
addColorRow(card,"Marker border and text color (Unplugged)",ExtraSettings.FMB_INV_MARK_UNPLUG_COLOR);
addIntField(card,"Marker overall opacity (10 = faint, 100 = solid)","%",ExtraSettings.FMB_INV_MARK_OPACITY);
addIntField(card,"How long after the last animation before the marker appears","ms",ExtraSettings.FMB_INV_MARK_DELAY_MS);

card.addView(divider());

// The flash of the battery percentage / hour of the day, just before the hidden button fades out completely
addCheckField(card,"Flash battery percentage before the hidden button fades out (abit overkill, DUT?)",ExtraSettings.FMB_INV_FLASH_PCT);
addIntField(card,"Battery box size","dp",ExtraSettings.FMB_INV_FLASH_SIZE_DP);
addIntField(card,"Border thickness","dp",ExtraSettings.FMB_INV_FLASH_BORDER_DP);
addColorRow(card,"Box background color",ExtraSettings.FMB_INV_FLASH_BG_COLOR);
addIntField(card,"Box background opacity (0 = none, 100 = solid)","%",ExtraSettings.FMB_INV_FLASH_BG_OPACITY);
addIntField(card,"Number of flashes while button fades out (G1)","",ExtraSettings.FMB_INV_FLASH_COUNT);
addIntField(card,"Flashes shown after the button has faded out (G2)","",ExtraSettings.FMB_INV_FLASH_AFTER);
addIntField(card,"Time between flashes","ms",ExtraSettings.FMB_INV_FLASH_GAP_MS);
addIntField(card,"How long before the fade out G1 starts flashing","ms",ExtraSettings.FMB_INV_FLASH_LEAD_MS);
addColorRow(card,"G1: Text and border color (Plugged-In)",ExtraSettings.FMB_INV_FLASH_COLOR);
addCheckField(card,"G1: Follow the ripples color (Plugged-In)",ExtraSettings.FMB_INV_FLASH_FOLLOW);
addColorRow(card,"G1: Text and border color (Unplugged)",ExtraSettings.FMB_INV_FLASH_UNPLUG_COLOR);
addCheckField(card,"G1: Follow the ripples color (Unplugged)",ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW);
addColorRow(card,"G2: Text and border color after fade out (Plugged-In)",ExtraSettings.FMB_INV_FLASH_AFTER_COLOR);
addCheckField(card,"G2: Follow the ripples color (Plugged-In)",ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW);
addColorRow(card,"G2: Text and border color after fade out (Unplugged)",ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_COLOR);
addCheckField(card,"G2: Follow the ripples color (Unplugged)",ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW);
addCheckField(card,"Also flash the hour of the day (on its own when battery percentage flashing is off)",ExtraSettings.FMB_INV_FLASH_HOUR);
card.addView(divider());

// APPLY and RESET TO DEFAULTS, same look as the widget cards
LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setPadding(0,dp(2),0,0);

applyButton=new Button(activity);
applyButton.setText("APPLY");
applyButton.setTextSize(12f);
applyButton.setTextColor(0xFF101820);
applyButton.setBackgroundTintList(ColorStateList.valueOf(COLOR_ACCENT));

LinearLayout.LayoutParams applyParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
applyParams.rightMargin=dp(5);
buttons.addView(applyButton,applyParams);

Button reset=new Button(activity);
reset.setText("RESET TO DEFAULTS");
reset.setTextSize(12f);
reset.setTextColor(0xFF101820);
reset.setBackgroundTintList(ColorStateList.valueOf(0xFFE4EAF0));

LinearLayout.LayoutParams resetParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
resetParams.leftMargin=dp(5);
buttons.addView(reset,resetParams);

card.addView(buttons);

applyButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
apply();
}
});

reset.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmReset();
}
});

parent.addView(card,index);
}

/** The card view (so the page can remove it before building it again). */
public View getView(){
return root;
}

// ===================== Apply / Reset =====================

private boolean isChanged(){
ExtraSettings.Values stored=ExtraSettings.getValues();

for(int id:IDS){
if(stored.getInt(id)!=draft.getInt(id)){
return true;
}
}

if(!stored.getString(ExtraSettings.FMB_LABEL).equals(draft.getString(ExtraSettings.FMB_LABEL))
||stored.getBool(ExtraSettings.FMB_LABEL_CUSTOM)!=draft.getBool(ExtraSettings.FMB_LABEL_CUSTOM)
||stored.getBool(ExtraSettings.FMB_STEP_TOAST)!=draft.getBool(ExtraSettings.FMB_STEP_TOAST)
||stored.getBool(ExtraSettings.FMB_SCREENSHOT_WEBP)!=draft.getBool(ExtraSettings.FMB_SCREENSHOT_WEBP)
||stored.getBool(ExtraSettings.EM_SHOT_STAY_OPEN)!=draft.getBool(ExtraSettings.EM_SHOT_STAY_OPEN)
||stored.getBool(ExtraSettings.EM_SHOT_HOLD)!=draft.getBool(ExtraSettings.EM_SHOT_HOLD)
||stored.getBool(ExtraSettings.EM_SHOT_DOUBLE)!=draft.getBool(ExtraSettings.EM_SHOT_DOUBLE)
||stored.getBool(ExtraSettings.FMB_ACCESSIBILITY)!=draft.getBool(ExtraSettings.FMB_ACCESSIBILITY)
||stored.getBool(ExtraSettings.ALERT_ACCESSIBILITY)!=draft.getBool(ExtraSettings.ALERT_ACCESSIBILITY)
||stored.getBool(ExtraSettings.EM_BUTTON_HOLD)!=draft.getBool(ExtraSettings.EM_BUTTON_HOLD)
||stored.getBool(ExtraSettings.EM_COPY_HOLD)!=draft.getBool(ExtraSettings.EM_COPY_HOLD)
||stored.getBool(ExtraSettings.EM_MUTE_SHOW_UI)!=draft.getBool(ExtraSettings.EM_MUTE_SHOW_UI)
||stored.getBool(ExtraSettings.FMB_ROOT_EXIF)!=draft.getBool(ExtraSettings.FMB_ROOT_EXIF)
||stored.getBool(ExtraSettings.EM_HAPTIC)!=draft.getBool(ExtraSettings.EM_HAPTIC)
||stored.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG)!=draft.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG)
||stored.getBool(ExtraSettings.FMB_REMEMBER_HIDDEN)!=draft.getBool(ExtraSettings.FMB_REMEMBER_HIDDEN)
||stored.getBool(ExtraSettings.FMB_INV_FLASH_PCT)!=draft.getBool(ExtraSettings.FMB_INV_FLASH_PCT)
||stored.getBool(ExtraSettings.FMB_INV_FLASH_HOUR)!=draft.getBool(ExtraSettings.FMB_INV_FLASH_HOUR)
||stored.getBool(ExtraSettings.FMB_INV_FLASH_FOLLOW)!=draft.getBool(ExtraSettings.FMB_INV_FLASH_FOLLOW)
||stored.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW)!=draft.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW)
||stored.getBool(ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW)!=draft.getBool(ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW)
||stored.getBool(ExtraSettings.FMB_INV_MARK)!=draft.getBool(ExtraSettings.FMB_INV_MARK)
||stored.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW)!=draft.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW)
||stored.getBool(ExtraSettings.FMB_INV_REMIND)!=draft.getBool(ExtraSettings.FMB_INV_REMIND)
||stored.getBool(ExtraSettings.FMB_INV_PEEK_VOLUME)!=draft.getBool(ExtraSettings.FMB_INV_PEEK_VOLUME)
||stored.getBool(ExtraSettings.FMB_NO_LABEL)!=draft.getBool(ExtraSettings.FMB_NO_LABEL)){
return true;
}

return false;
}

// "Peek every" only matters while the reminder is ticked
private void updatePeekFieldState(){
EditText peek=fieldViews.get(Integer.valueOf(ExtraSettings.FMB_INV_PEEK_MS));

if(peek!=null){
boolean on=draft.getBool(ExtraSettings.FMB_INV_REMIND);
peek.setEnabled(on);
peek.setAlpha(on?1f:0.5f);
}
}

private void updateApplyState(){
updatePeekFieldState();

boolean enabled=isChanged()||!invalid.isEmpty();

applyButton.setEnabled(enabled);
applyButton.setAlpha(enabled?1f:0.4f);
}

// Shown by APPLY when Copy Screen Text is chosen but Accessibility is not turned on for this app
private void warnAccessibilityOff(){
try{
String message="Copy Screen Text reads the screen through Android's Accessibility, and it is not turned on for this app yet. Your choice is saved, but the action will not work until you turn it on.";

if(Build.VERSION.SDK_INT>=33){
message+="\n\nIf the switch is greyed out, open App info, tap the 3 dots and choose Allow restricted settings first.";
}

AlertDialog.Builder builder=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Accessibility is off")
.setMessage(message)
.setPositiveButton("Open Settings",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
ScreenTextService.openAccessibilitySettings(activity);
}
})
.setNegativeButton("Later",null);

if(Build.VERSION.SDK_INT>=33){
builder.setNeutralButton("App info",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
ScreenTextService.openAppInfo(activity);
}
});
}

builder.show();
}catch(Throwable t){
AppLog.w("[WARN] [FloatingMuteSettings] Could not show the Accessibility warning: "+t.getClass().getSimpleName()+"...");
}
}

private void apply(){
// A box that still holds a wrong number: show what is wrong instead of applying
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

try{
// Start from what is stored now so no other setting is touched
ExtraSettings.Values values=ExtraSettings.getValues();

for(int id:IDS){
values.setInt(id,draft.getInt(id));
}

values.setString(ExtraSettings.FMB_LABEL,draft.getString(ExtraSettings.FMB_LABEL));
values.setBool(ExtraSettings.FMB_LABEL_CUSTOM,draft.getBool(ExtraSettings.FMB_LABEL_CUSTOM));
values.setBool(ExtraSettings.FMB_NO_LABEL,draft.getBool(ExtraSettings.FMB_NO_LABEL));
values.setBool(ExtraSettings.FMB_INV_PEEK_VOLUME,draft.getBool(ExtraSettings.FMB_INV_PEEK_VOLUME));
values.setBool(ExtraSettings.FMB_STEP_TOAST,draft.getBool(ExtraSettings.FMB_STEP_TOAST));
values.setBool(ExtraSettings.FMB_SCREENSHOT_WEBP,draft.getBool(ExtraSettings.FMB_SCREENSHOT_WEBP));
values.setBool(ExtraSettings.EM_SHOT_STAY_OPEN,draft.getBool(ExtraSettings.EM_SHOT_STAY_OPEN));
values.setBool(ExtraSettings.EM_SHOT_HOLD,draft.getBool(ExtraSettings.EM_SHOT_HOLD));
values.setBool(ExtraSettings.EM_SHOT_DOUBLE,draft.getBool(ExtraSettings.EM_SHOT_DOUBLE));
values.setBool(ExtraSettings.FMB_ACCESSIBILITY,draft.getBool(ExtraSettings.FMB_ACCESSIBILITY));
values.setBool(ExtraSettings.ALERT_ACCESSIBILITY,draft.getBool(ExtraSettings.ALERT_ACCESSIBILITY));
values.setBool(ExtraSettings.EM_BUTTON_HOLD,draft.getBool(ExtraSettings.EM_BUTTON_HOLD));
values.setBool(ExtraSettings.EM_COPY_HOLD,draft.getBool(ExtraSettings.EM_COPY_HOLD));
values.setBool(ExtraSettings.EM_MUTE_SHOW_UI,draft.getBool(ExtraSettings.EM_MUTE_SHOW_UI));
values.setBool(ExtraSettings.FMB_ROOT_EXIF,draft.getBool(ExtraSettings.FMB_ROOT_EXIF));
values.setBool(ExtraSettings.EM_HAPTIC,draft.getBool(ExtraSettings.EM_HAPTIC));
values.setBool(ExtraSettings.FMB_INV_REMIND,draft.getBool(ExtraSettings.FMB_INV_REMIND));
values.setBool(ExtraSettings.FMB_INV_FLASH_PCT,draft.getBool(ExtraSettings.FMB_INV_FLASH_PCT));
values.setBool(ExtraSettings.FMB_INV_FLASH_HOUR,draft.getBool(ExtraSettings.FMB_INV_FLASH_HOUR));
values.setBool(ExtraSettings.FMB_INV_FLASH_FOLLOW,draft.getBool(ExtraSettings.FMB_INV_FLASH_FOLLOW));
values.setBool(ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW,draft.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW));
values.setBool(ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW,draft.getBool(ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW));
values.setBool(ExtraSettings.FMB_INV_MARK,draft.getBool(ExtraSettings.FMB_INV_MARK));
values.setBool(ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW,draft.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW));
values.setBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG,draft.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG));
values.setBool(ExtraSettings.FMB_REMEMBER_HIDDEN,draft.getBool(ExtraSettings.FMB_REMEMBER_HIDDEN));

ExtraSettings.saveValues(values);
FloatingMuteService.refreshSettings(activity);
OverlayHost.changed();

AppLog.w("[INFO] [FloatingMuteSettings] Floating multi-action button settings applied...");
Toast.makeText(activity,"Floating multi-action button settings applied",Toast.LENGTH_SHORT).show();

// Copy Screen Text is saved either way, but it cannot work until Accessibility is on
boolean usesCopyText=draft.getInt(ExtraSettings.FMB_TAP_ACTION)==ExtraSettings.FMB_TAP_COPY_TEXT
||draft.getInt(ExtraSettings.FMB_HOLD_ACTION)==ExtraSettings.FMB_TAP_COPY_TEXT
||draft.getInt(ExtraSettings.FMB_DOUBLE_TAP_ACTION)==ExtraSettings.FMB_TAP_COPY_TEXT
||draft.getInt(ExtraSettings.FMB_TRIPLE_TAP_ACTION)==ExtraSettings.FMB_TAP_COPY_TEXT;

if(usesCopyText&&!ScreenTextService.isEnabled(activity)){
warnAccessibilityOff();
}
}catch(Exception e){
AppLog.w("[ERROR] [FloatingMuteSettings] Could not apply the settings: "+e+"...");
Toast.makeText(activity,"Could not apply the settings",Toast.LENGTH_SHORT).show();
}

updateApplyState();
}

private void confirmReset(){
new AlertDialog.Builder(activity)
.setTitle("Reset to defaults?")
.setMessage("All Floating Multi-action Button settings (colors, sizes, opacity, hold time, button label and the tap, hold and double tap actions) will go back to their defaults.\n\nPress APPLY afterwards to keep them.")
.setPositiveButton("Reset",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
ExtraSettings.Values defaults=ExtraSettings.getDefaults();

for(int id:IDS){
draft.setInt(id,defaults.getInt(id));
}

draft.setString(ExtraSettings.FMB_LABEL,defaults.getString(ExtraSettings.FMB_LABEL));
draft.setBool(ExtraSettings.FMB_LABEL_CUSTOM,defaults.getBool(ExtraSettings.FMB_LABEL_CUSTOM));
draft.setBool(ExtraSettings.FMB_NO_LABEL,defaults.getBool(ExtraSettings.FMB_NO_LABEL));
draft.setBool(ExtraSettings.FMB_INV_PEEK_VOLUME,defaults.getBool(ExtraSettings.FMB_INV_PEEK_VOLUME));
draft.setBool(ExtraSettings.FMB_STEP_TOAST,defaults.getBool(ExtraSettings.FMB_STEP_TOAST));
draft.setBool(ExtraSettings.FMB_SCREENSHOT_WEBP,defaults.getBool(ExtraSettings.FMB_SCREENSHOT_WEBP));
draft.setBool(ExtraSettings.EM_SHOT_STAY_OPEN,defaults.getBool(ExtraSettings.EM_SHOT_STAY_OPEN));
draft.setBool(ExtraSettings.EM_SHOT_HOLD,defaults.getBool(ExtraSettings.EM_SHOT_HOLD));
draft.setBool(ExtraSettings.EM_SHOT_DOUBLE,defaults.getBool(ExtraSettings.EM_SHOT_DOUBLE));
draft.setBool(ExtraSettings.FMB_ACCESSIBILITY,defaults.getBool(ExtraSettings.FMB_ACCESSIBILITY));
draft.setBool(ExtraSettings.ALERT_ACCESSIBILITY,defaults.getBool(ExtraSettings.ALERT_ACCESSIBILITY));
draft.setBool(ExtraSettings.EM_BUTTON_HOLD,defaults.getBool(ExtraSettings.EM_BUTTON_HOLD));
draft.setBool(ExtraSettings.EM_COPY_HOLD,defaults.getBool(ExtraSettings.EM_COPY_HOLD));
draft.setBool(ExtraSettings.EM_MUTE_SHOW_UI,defaults.getBool(ExtraSettings.EM_MUTE_SHOW_UI));
draft.setBool(ExtraSettings.FMB_ROOT_EXIF,defaults.getBool(ExtraSettings.FMB_ROOT_EXIF));
draft.setBool(ExtraSettings.EM_HAPTIC,defaults.getBool(ExtraSettings.EM_HAPTIC));
draft.setBool(ExtraSettings.FMB_INV_REMIND,defaults.getBool(ExtraSettings.FMB_INV_REMIND));
draft.setBool(ExtraSettings.FMB_INV_FLASH_PCT,defaults.getBool(ExtraSettings.FMB_INV_FLASH_PCT));
draft.setBool(ExtraSettings.FMB_INV_FLASH_HOUR,defaults.getBool(ExtraSettings.FMB_INV_FLASH_HOUR));
draft.setBool(ExtraSettings.FMB_INV_FLASH_FOLLOW,defaults.getBool(ExtraSettings.FMB_INV_FLASH_FOLLOW));
draft.setBool(ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW,defaults.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW));
draft.setBool(ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW,defaults.getBool(ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW));
draft.setBool(ExtraSettings.FMB_INV_MARK,defaults.getBool(ExtraSettings.FMB_INV_MARK));
draft.setBool(ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW,defaults.getBool(ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW));
draft.setBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG,defaults.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG));
draft.setBool(ExtraSettings.FMB_REMEMBER_HIDDEN,defaults.getBool(ExtraSettings.FMB_REMEMBER_HIDDEN));

bindControls();
}
})
.setNegativeButton("Cancel",null)
.show();
}

// Text size that fits a button size, using the defaults (button 52 dp, text 16 dp) as the reference
private void autoTextSize(int buttonDp){
ExtraSettings.Values defaults=ExtraSettings.getDefaults();

float ratio=defaults.getInt(ExtraSettings.FMB_TEXT_SIZE_DP)/(float)defaults.getInt(ExtraSettings.FMB_BUTTON_SIZE_DP);
int text=Math.round(buttonDp*ratio);

text=Math.max(ExtraSettings.minInt(ExtraSettings.FMB_TEXT_SIZE_DP),Math.min(ExtraSettings.maxInt(ExtraSettings.FMB_TEXT_SIZE_DP),text));

draft.setInt(ExtraSettings.FMB_TEXT_SIZE_DP,text);

EditText textField=fieldViews.get(Integer.valueOf(ExtraSettings.FMB_TEXT_SIZE_DP));

if(textField!=null){
// Show it without running the text size box's own listener
boolean was=binding;
binding=true;

try{
textField.setText(String.valueOf(text));
textField.setError(null);
}finally{
binding=was;
}

invalid.remove(Integer.valueOf(ExtraSettings.FMB_TEXT_SIZE_DP));
}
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
}finally{
binding=false;
}

updateApplyState();
}

// ===================== Controls =====================

private LinearLayout labelRow;
private CheckBox labelCheck;
private CheckBox skipLabelCheck;
private TextView labelNoteView;
private EditText labelField;

// "[x] Button label ...... [ABC]": the box is only usable while the checkbox is ticked. Unticked, the button
// shows the initials of the tap action, else the hold action, else the double tap action (FMB if all are None).
private void addLabelField(LinearLayout parent){
labelCheck=new CheckBox(activity);
labelCheck.setText("Button label");
labelCheck.setTextColor(COLOR_SUBTEXT);
labelCheck.setTextSize(12f);
labelCheck.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));

// "Skip the Button label": the button shows no text at all (the volume level still shows); the label box above greys out
skipLabelCheck=new CheckBox(activity);
skipLabelCheck.setText("Skip the Button label");
skipLabelCheck.setTextColor(COLOR_SUBTEXT);
skipLabelCheck.setTextSize(12f);
skipLabelCheck.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));

labelField=new EditText(activity);
labelField.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
labelField.setSingleLine(true);
labelField.setGravity(Gravity.CENTER);
labelField.setTextSize(13f);
labelField.setTextColor(COLOR_TEXT);
labelField.setHintTextColor(COLOR_HINT);
labelField.setHint("FMB");
labelField.setPadding(dp(6),0,dp(6),0);

// Only letters and digits, at most 3
labelField.setFilters(new InputFilter[]{
new InputFilter(){
@Override
public CharSequence filter(CharSequence source,int start,int end,Spanned dest,int dstart,int dend){
StringBuilder kept=new StringBuilder();

for(int i=start;i<end;i++){
char c=source.charAt(i);

if(Character.isLetterOrDigit(c)){
kept.append(c);
}
}

return kept.length()==end-start?null:kept.toString();
}
},
new InputFilter.LengthFilter(3)
});

GradientDrawable background=new GradientDrawable();
background.setColor(0xFF0E2336);
background.setStroke(dp(1),COLOR_DIVIDER);
background.setCornerRadius(dp(8));
labelField.setBackground(background);

labelRow=new LinearLayout(activity);
labelRow.setOrientation(LinearLayout.HORIZONTAL);
labelRow.setGravity(Gravity.CENTER_VERTICAL);
labelRow.setPadding(0,0,0,dp(3));

// The two checkboxes side by side
LinearLayout checks=new LinearLayout(activity);
checks.setOrientation(LinearLayout.HORIZONTAL);
checks.setGravity(Gravity.CENTER_VERTICAL);
checks.setPadding(0,dp(8),0,0);
checks.addView(labelCheck,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout.LayoutParams skipParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
skipParams.leftMargin=dp(12);
checks.addView(skipLabelCheck,skipParams);

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
TextView labelNote=text("Up to 3 letters or digits. Off: the button shows the initials of the Tap action (MDS, OA, TS, TSR, TSB, TOB, CST, SOR, HS, V+, V-, EM, INV, NA or PA); if that is None, the Hold action; then the Double tap action; FMB if all are None. After Next or Previous Action lands on None, the button shows \"...\" instead.",10f,false,COLOR_HINT);
// The tick box sits about 7 dp in from the left edge of the checkbox view; the note starts at the same place
labelNote.setPadding(dp(7),0,0,0);
labelNoteView=labelNote;
names.addView(labelNote);
labelRow.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

LinearLayout.LayoutParams fieldParams=new LinearLayout.LayoutParams(dp(88),dp(40));
fieldParams.leftMargin=dp(8);
labelRow.addView(labelField,fieldParams);

parent.addView(checks);
parent.addView(labelRow);

// The way the label looks: it is turned into small letters first, then styled (digits and signs stay as they are; the volume text of the volume slices is not styled)
addActionSpinner(parent,"Button label style","",ExtraSettings.FMB_LABEL_STYLE,new String[]{"Normal","Calligraphy","Italics"});

skipLabelCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(ExtraSettings.FMB_NO_LABEL,checked);
updateLabelState();
updateApplyState();
}
});

labelCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(ExtraSettings.FMB_LABEL_CUSTOM,checked);

// Ticking starts from the label the button shows now, ready to edit
if(checked&&draft.getString(ExtraSettings.FMB_LABEL).trim().length()==0){
draft.setString(ExtraSettings.FMB_LABEL,currentAutomaticLabel());
}

updateLabelState();
updateApplyState();
}
});

labelField.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int start,int count,int after){}

@Override
public void onTextChanged(CharSequence s,int start,int before,int count){}

@Override
public void afterTextChanged(Editable s){
if(binding){
return;
}

draft.setString(ExtraSettings.FMB_LABEL,s.toString().trim());
updateApplyState();
}
});

binders.add(new Runnable(){
@Override
public void run(){
labelCheck.setChecked(draft.getBool(ExtraSettings.FMB_LABEL_CUSTOM));
skipLabelCheck.setChecked(draft.getBool(ExtraSettings.FMB_NO_LABEL));
updateLabelState();
}
});
}

private String currentAutomaticLabel(){
return FloatingMuteService.automaticLabel(
draft.getInt(ExtraSettings.FMB_TAP_ACTION),
draft.getInt(ExtraSettings.FMB_HOLD_ACTION),
draft.getInt(ExtraSettings.FMB_DOUBLE_TAP_ACTION)
);
}

// Not ticked: the box is greyed out and shows the automatic label the button has right now (it follows the
// action spinners). Ticked: the box shows your own label.
private void updateLabelState(){
if(labelRow==null||labelField==null||labelCheck==null){
return;
}

boolean custom=draft.getBool(ExtraSettings.FMB_LABEL_CUSTOM);
boolean was=binding;
binding=true;

try{
labelField.setText(custom?draft.getString(ExtraSettings.FMB_LABEL):currentAutomaticLabel());
}finally{
binding=was;
}

// Skip the Button label on: the whole label setting is greyed out (the checkbox, its box and its note)
boolean skip=draft.getBool(ExtraSettings.FMB_NO_LABEL);

labelCheck.setEnabled(!skip);
labelCheck.setAlpha(skip?0.45f:1f);
labelField.setEnabled(custom&&!skip);
labelField.setAlpha((custom&&!skip)?1f:0.45f);

if(labelNoteView!=null){
labelNoteView.setAlpha(skip?0.45f:1f);
}
}

// A plain checkbox row bound to a boolean setting of the draft
private void addCheckField(LinearLayout parent,String text,final int id){
final CheckBox box=new CheckBox(activity);
box.setText(text);
box.setTextColor(COLOR_SUBTEXT);
box.setTextSize(12f);
box.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
box.setPadding(dp(4),dp(2),0,dp(2));
parent.addView(box);

box.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

draft.setBool(id,checked);
updateApplyState();
}
});

binders.add(new Runnable(){
@Override
public void run(){
box.setChecked(draft.getBool(id));
}
});
}

// "Label ........ [spinner]" with the light spinner look of the widget cards and a chevron
private void addActionSpinner(LinearLayout parent,String label,String hintText,final int id,final String[] items){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text(label,12f,false,COLOR_SUBTEXT));

if(hintText!=null&&hintText.length()>0){
names.addView(text(hintText,10f,false,COLOR_HINT));
}

row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final Spinner spinner=new Spinner(activity);
spinner.setBackgroundResource(R.drawable.bg_spinner);
spinner.setPopupBackgroundDrawable(new ColorDrawable(0xFFE4EAF0));
spinner.setPadding(dp(8),0,dp(4),0);

ArrayAdapter<String> adapter=new ArrayAdapter<String>(activity,android.R.layout.simple_spinner_item,items){
// Actions that need root (their name ends with (Root)) cannot be picked when there is no root
private boolean blocked(int position){
return ExtraSettings.rootState==0&&position>=0&&position<items.length&&items[position].contains("(Root)");
}

@Override
public boolean areAllItemsEnabled(){
return false;
}

@Override
public boolean isEnabled(int position){
return !blocked(position);
}

private View style(View v,boolean dropDown,int position){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFF202020);
t.setAlpha(blocked(position)?0.4f:1f);

if(dropDown&&blocked(position)){
t.setText(items[position]+" (needs root)");
}
t.setSingleLine(true);
t.setGravity(Gravity.CENTER_VERTICAL);

if(dropDown){
t.setTextSize(13f);
t.setMinHeight(dp(44));
t.setPadding(dp(12),dp(8),dp(12),dp(8));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setTextSize(12f);
t.setMinHeight(dp(30));
t.setPadding(dp(2),dp(4),dp(2),dp(4));

Drawable chevron=activity.getResources().getDrawable(R.drawable.ic_chevron_down);
chevron.setBounds(0,0,dp(18),dp(18));
t.setCompoundDrawables(null,null,chevron,null);
t.setCompoundDrawablePadding(dp(2));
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

adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
spinner.setAdapter(adapter);
actionAdapters.add(adapter);

LinearLayout.LayoutParams spinnerParams=new LinearLayout.LayoutParams(dp(176),dp(40));
spinnerParams.leftMargin=dp(8);
row.addView(spinner,spinnerParams);

parent.addView(row);

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parentView,View view,int position,long itemId){
if(binding||position<0||position>=items.length){
return;
}

draft.setInt(id,position);
updateLabelState();
updateApplyState();
}

@Override
public void onNothingSelected(AdapterView<?> parentView){}
});

binders.add(new Runnable(){
@Override
public void run(){
int index=draft.getInt(id);

if(index<0||index>=items.length){
index=0;
}

spinner.setSelection(index);
}
});
}

private void addIntField(LinearLayout parent,String label,String unit,final int id){
final int min=ExtraSettings.minInt(id);
final int max=ExtraSettings.maxInt(id);

final EditText field=new EditText(activity);
field.setInputType(InputType.TYPE_CLASS_NUMBER);
field.setSingleLine(true);
field.setGravity(Gravity.CENTER);
field.setTextSize(13f);
field.setTextColor(COLOR_TEXT);
field.setHintTextColor(COLOR_HINT);
field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(String.valueOf(max).length())});
field.setPadding(dp(6),0,dp(6),0);

GradientDrawable background=new GradientDrawable();
background.setColor(0xFF0E2336);
background.setStroke(dp(1),COLOR_DIVIDER);
background.setCornerRadius(dp(8));
field.setBackground(background);

// The Expanded Menu screenshot countdown is 0 (no countdown) or 3 to max
final boolean zeroOrFrom3=id==ExtraSettings.EM_SHOT_TIMER_S;
final String message=zeroOrFrom3?"Enter 0 (no countdown) or a number from 3 to "+max:"Enter a number from "+min+" to "+max;
String range=zeroOrFrom3?"0 = no countdown, or 3 - "+max+" "+unit:min+" - "+max+(unit.length()>0?" "+unit:"");

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text(label,12f,false,COLOR_SUBTEXT));
names.addView(text(range,10f,false,COLOR_HINT));
row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

LinearLayout.LayoutParams fieldParams=new LinearLayout.LayoutParams(dp(88),dp(40));
fieldParams.leftMargin=dp(8);
row.addView(field,fieldParams);

parent.addView(row);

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

if(value>=min&&value<=max&&!(zeroOrFrom3&&value>0&&value<3)){
draft.setInt(id,value);
ok=true;
}
}catch(Exception ignored){}

if(ok){
invalid.remove(key);
field.setError(null);

// Only the button size box calculates the text size; typing the text size changes nothing else
if(id==ExtraSettings.FMB_BUTTON_SIZE_DP){
autoTextSize(draft.getInt(id));
}
}else{
invalid.add(key);
}

updateApplyState();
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
}

// Like addIntField, but the value is kept in hundredths and typed with decimals (5 or 0.25)
private void addDecimalField(LinearLayout parent,String label,String unit,final int id){
final int min=ExtraSettings.minInt(id);
final int max=ExtraSettings.maxInt(id);

final EditText field=new EditText(activity);
field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
field.setSingleLine(true);
field.setGravity(Gravity.CENTER);
field.setTextSize(13f);
field.setTextColor(COLOR_TEXT);
field.setHintTextColor(COLOR_HINT);
field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
field.setPadding(dp(6),0,dp(6),0);

GradientDrawable background=new GradientDrawable();
background.setColor(0xFF0E2336);
background.setStroke(dp(1),COLOR_DIVIDER);
background.setCornerRadius(dp(8));
field.setBackground(background);

final String message="Enter a number from "+formatHundredths(min)+" to "+formatHundredths(max);
String range=formatHundredths(min)+" - "+formatHundredths(max)+(unit.length()>0?" "+unit:"");

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text(label,12f,false,COLOR_SUBTEXT));
names.addView(text(range,10f,false,COLOR_HINT));
row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

LinearLayout.LayoutParams fieldParams=new LinearLayout.LayoutParams(dp(88),dp(40));
fieldParams.leftMargin=dp(8);
row.addView(field,fieldParams);

parent.addView(row);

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
double typed=Double.parseDouble(s.toString().trim().replace(',','.'));
int hundredths=(int)Math.round(typed*100.0);

if(hundredths>=min&&hundredths<=max){
draft.setInt(id,hundredths);
ok=true;
}
}catch(Exception ignored){}

if(ok){
invalid.remove(key);
field.setError(null);
}else{
invalid.add(key);
}

updateApplyState();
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
field.setText(formatHundredths(draft.getInt(id)));
}
});
}

// "Screenshot Resize": a percent with one decimal (100.0), and under it the picture size in pixels:
// 100.0% -> (1080x2400)   less than 100.0% -> (540x1200/1080x2400)
private void addResizeField(LinearLayout parent,String label,final int id){
final int min=ExtraSettings.minInt(id);
final int max=ExtraSettings.maxInt(id);

final EditText field=new EditText(activity);
field.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_DECIMAL);
field.setSingleLine(true);
field.setGravity(Gravity.CENTER);
field.setTextSize(13f);
field.setTextColor(COLOR_TEXT);
field.setHintTextColor(COLOR_HINT);
field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
field.setPadding(dp(6),0,dp(6),0);

GradientDrawable background=new GradientDrawable();
background.setColor(0xFF0E2336);
background.setStroke(dp(1),COLOR_DIVIDER);
background.setCornerRadius(dp(8));
field.setBackground(background);

final String message="Enter a number from "+formatTenths(min)+" to "+formatTenths(max);

DisplayMetrics real=new DisplayMetrics();

try{
activity.getWindowManager().getDefaultDisplay().getRealMetrics(real);
}catch(Throwable ignored){
}

final int screenW=real.widthPixels;
final int screenH=real.heightPixels;

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text(label,12f,false,COLOR_SUBTEXT));
names.addView(text(formatTenths(min)+" - "+formatTenths(max)+" %",10f,false,COLOR_HINT));
final TextView sizes=text("",10f,false,COLOR_HINT);
names.addView(sizes);
row.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

LinearLayout.LayoutParams fieldParams=new LinearLayout.LayoutParams(dp(88),dp(40));
fieldParams.leftMargin=dp(8);
row.addView(field,fieldParams);

parent.addView(row);

final Runnable showSizes=new Runnable(){
@Override
public void run(){
int value=draft.getInt(id);

if(screenW<=0||screenH<=0){
sizes.setText("");
return;
}

String full=screenW+"x"+screenH;

if(value>=10000){
sizes.setText("("+full+")");
}else{
int w=Math.max(1,Math.round(screenW*value/10000f));
int h=Math.max(1,Math.round(screenH*value/10000f));
sizes.setText("("+w+"x"+h+"/"+full+")");
}
}
};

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
double typed=Double.parseDouble(s.toString().trim().replace(',','.'));
int hundredths=(int)Math.round(typed*100.0);

if(hundredths>=min&&hundredths<=max){
draft.setInt(id,hundredths);
ok=true;
}
}catch(Exception ignored){}

if(ok){
invalid.remove(key);
field.setError(null);
showSizes.run();
}else{
invalid.add(key);
}

updateApplyState();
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
field.setText(formatTenths(draft.getInt(id)));
showSizes.run();
}
});
}

// 10000 -> "100.0", 9550 -> "95.5", 1000 -> "10.0"
private static String formatTenths(int hundredths){
return String.format(java.util.Locale.US,"%.1f",hundredths/100.0);
}

// 500 -> "5", 25 -> "0.25", 150 -> "1.5"
private static String formatHundredths(int value){
int whole=value/100;
int frac=value%100;

if(frac==0){
return String.valueOf(whole);
}

if(frac%10==0){
return whole+"."+(frac/10);
}

return whole+"."+(frac<10?"0":"")+frac;
}

// "Shortcuts to Display": a box with a checkbox for every Expanded Menu slice. At least 5 stay on;
// Volume Up and Volume Down are always on (their boxes are locked).
// The title of the Expanded Menu (EM) Settings (the app scrolls here from the menu's Open App slice)
private View emAnchor=null;

public View getEmSettingsAnchor(){
return emAnchor;
}

private final HashMap<Integer,CheckBox> sliceChecks=new HashMap<Integer,CheckBox>();

// As the page opens: is root available? Everything that needs it (menu slices, Root actions in the lists) is greyed out when it is not.
private void startRootCheck(){
new Thread(new Runnable(){
@Override
public void run(){
boolean ok=false;

try{
ok=(ScreenshotTools.runRoot("id",3000L)==0);
}catch(Throwable ignored){
}

final boolean result=ok;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
ExtraSettings.rootState=result?1:0;
applyRootToSlices(result);
applyRootToActions();
}
});
}
}).start();
}

// The action lists re-read which of their items are allowed
private void applyRootToActions(){
for(ArrayAdapter<String> adapter:actionAdapters){
adapter.notifyDataSetChanged();
}
}

// The Clipboard Overlay slice needs the Clipboard History service: its box is greyed out while the service is off
private void applyClipboardToSlices(){
boolean serviceOn=ClipboardPrefs.getBool(activity,ClipboardPrefs.SERVICE_ENABLED);

for(int i=0;i<PieMenuView.ALL_IDS.length;i++){
int id=PieMenuView.ALL_IDS[i];

if(!PieMenuView.needsClipboardService(id)){
continue;
}

CheckBox check=sliceChecks.get(Integer.valueOf(id));

if(check==null){
continue;
}

check.setEnabled(serviceOn);
check.setAlpha(serviceOn?1f:0.4f);
check.setText(PieMenuView.ALL_LABELS[i]+(serviceOn?"":" (needs the Clipboard History service)"));
}
}

private void applyRootToSlices(boolean rootOk){
for(int i=0;i<PieMenuView.ALL_IDS.length;i++){
int id=PieMenuView.ALL_IDS[i];

if(!PieMenuView.needsRoot(id)){
continue;
}

CheckBox check=sliceChecks.get(Integer.valueOf(id));

if(check==null){
continue;
}

check.setEnabled(rootOk);
check.setAlpha(rootOk?1f:0.4f);
check.setText(PieMenuView.ALL_LABELS[i]+(rootOk?"":" (needs root)"));
}
}

private void addSlicesBox(LinearLayout parent){
LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(10),dp(8),dp(10),dp(8));

GradientDrawable background=new GradientDrawable();
background.setColor(0xFF152C42);
background.setStroke(dp(1),COLOR_DIVIDER);
background.setCornerRadius(dp(8));
box.setBackground(background);

box.addView(text("Shortcuts to Display",12f,true,COLOR_SUBTEXT));
box.addView(text("Pick at least "+PieMenuView.MIN_SLICES+". Volume Up and Volume Down are always shown.",10f,false,COLOR_HINT));

LinearLayout.LayoutParams boxParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
boxParams.topMargin=dp(6);
parent.addView(box,boxParams);

for(int i=0;i<PieMenuView.ALL_IDS.length;i++){
final int sliceId=PieMenuView.ALL_IDS[i];
final CheckBox check=new CheckBox(activity);
check.setText(PieMenuView.ALL_LABELS[i]);
check.setTextColor(COLOR_SUBTEXT);
check.setTextSize(12f);
check.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
check.setPadding(dp(4),dp(2),0,dp(2));

if(PieMenuView.isMandatory(sliceId)){
check.setEnabled(false);
check.setAlpha(0.6f);
}

box.addView(check);
sliceChecks.put(Integer.valueOf(sliceId),check);

check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

int mask=draft.getInt(ExtraSettings.EM_SLICES);
int updated=checked?(mask|(1<<sliceId)):(mask&~(1<<sliceId));

if(PieMenuView.countSelected(updated)<PieMenuView.MIN_SLICES){
// Not allowed: put the tick back
binding=true;
button.setChecked(true);
binding=false;
CustomToast.show(activity,"At least "+PieMenuView.MIN_SLICES+" shortcuts have to stay on");
return;
}

draft.setInt(ExtraSettings.EM_SLICES,updated);
updateApplyState();
}
});

binders.add(new Runnable(){
@Override
public void run(){
check.setChecked(PieMenuView.isSelected(draft.getInt(ExtraSettings.EM_SLICES),sliceId));
}
});
}

applyClipboardToSlices();

// Root answers already known (from earlier checks) are applied at once; the check itself runs in the background
if(ExtraSettings.rootState==0){
applyRootToSlices(false);
applyRootToActions();
}

box.postDelayed(new Runnable(){
@Override
public void run(){
startRootCheck();
}
},300L);
}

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
updateApplyState();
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

// ===================== Small helpers =====================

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

private TextView groupTitle(String value){
TextView t=text(value,12f,true,COLOR_ACCENT);
t.setPadding(0,0,0,dp(4));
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

}
