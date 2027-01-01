package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RemoteViews;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The Widget Settings page: one card for every widget that is on a home screen.
 *
 * Every card works on a draft copy of the settings of its widget. The preview shows the draft,
 * nothing changes on the real widget until Apply is pressed. Reset to Default only loads the
 * defaults into the draft. Leaving the page throws unapplied drafts away.
 */
public class WidgetSettingsPage{

public static final int REQUEST_PICK_FONT=4201;

private static final int COLOR_CARD=0xFF163047;
private static final int COLOR_CARD_STROKE=0xFF29465E;
private static final int COLOR_FLASH=0xFF18C8D0;
private static final int COLOR_TEXT=0xFFFFFFFF;
private static final int COLOR_SUBTEXT=0xFFD5E2EE;
private static final int COLOR_HINT=0xFF8FA7BA;
private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_LINK=0xFF3598DB;
private static final int COLOR_PREVIEW_BACKDROP=0xFF52667A;

private static final String BROWSE_VALUE="browse";

private final Activity activity;
private final LinearLayout list;
private final Handler handler=new Handler(Looper.getMainLooper());
private final ArrayList<Card> cards=new ArrayList<Card>();
private final float density;

private int[] builtIds=new int[0];
private Card pendingFontCard=null;
private int pendingFontWhich=0;

private class Card{

int id;
WidgetSettings saved;
WidgetSettings draft;

int layoutRes;
float widthDp;
float heightDp;

BatteryMemoryWidgetProvider.Stats stats;

LinearLayout root;
GradientDrawable background;
FrameLayout previewHolder;
FrameLayout previewInner;

Spinner[] fontSpinners=new Spinner[2];
ArrayList<String> labelFontValues=new ArrayList<String>();
ArrayList<String> numberFontValues=new ArrayList<String>();

View[] colorBoxes=new View[4];

Spinner sizeModeSpinner;
LinearLayout customSizeOuter;
LinearLayout customSizeBox;
SeekBar[] sizeBars=new SeekBar[3];
TextView[] sizeValues=new TextView[3];

Spinner tapSpinner;

Switch testSwitch;
Spinner testIntervalSpinner;

Button applyButton;

boolean binding=false;

Runnable testRunnable=null;
Runnable flashRunnable=null;
}

public WidgetSettingsPage(Activity activity,LinearLayout list){
this.activity=activity;
this.list=list;
this.density=activity.getResources().getDisplayMetrics().density;
}

// ===================== Page lifecycle =====================

/** Builds all cards again from the saved settings (this throws unapplied drafts away). */
public void rebuild(){
stopTimers();

list.removeAllViews();
cards.clear();

ServiceWarning.sync(list,null,ServiceWarning.KIND_WIDGETS);

int[] ids=getWidgetIds();
builtIds=ids;

if(ids.length==0){
TextView empty=new TextView(activity);
empty.setText("No widgets are on your home screen yet.\n\nAdd the Battery & Memory widget and its settings will show up here.");
empty.setTextColor(COLOR_SUBTEXT);
empty.setTextSize(12f);
empty.setPadding(dp(10),dp(10),dp(10),dp(10));
list.addView(empty);
return;
}

for(int id:ids){
try{
Card card=createCard(id);
cards.add(card);
list.addView(card.root);
}catch(Exception e){
AppLog.w("[ERROR] [WidgetSettingsPage] Could not build the card of widget "+id+": "+e+"...");
}
}

for(Card card:cards){
refreshPreview(card);
startTestTimer(card);
}
}

/** Rebuilds only when widgets were added or removed while the app was in the background. */
/** Shows or hides the "service is off" warning card at the top of the page. */
public void refreshServiceWarning(){
ServiceWarning.sync(list,null,ServiceWarning.KIND_WIDGETS);
}

public void syncIfWidgetsChanged(){
if(!Arrays.equals(builtIds,getWidgetIds())){
rebuild();
}
}

/** Stops the test mode animation of the previews and any border flash. */
public void stopTimers(){
handler.removeCallbacksAndMessages(null);

for(Card card:cards){
card.testRunnable=null;
card.flashRunnable=null;
card.background.setStroke(dp(1),COLOR_CARD_STROKE);
}
}

/** Starts the test mode previews again (after the app was in the background). */
public void resumeTimers(){
for(Card card:cards){
startTestTimer(card);
}
}

private int[] getWidgetIds(){
try{
AppWidgetManager manager=AppWidgetManager.getInstance(activity);

int[] ids=manager.getAppWidgetIds(
new ComponentName(
activity,
BatteryMemoryWidgetProvider.class
)
);

if(ids==null){
return new int[0];
}

// A widget the launcher has not placed yet reports no size at all: no card for it
ArrayList<Integer> placed=new ArrayList<Integer>();

for(int id:ids){
Bundle o=manager.getAppWidgetOptions(id);

boolean hasSize=o!=null&&(
o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,0)>0||
o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,0)>0||
o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,0)>0||
o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,0)>0
);

if(hasSize&&!WidgetSettings.isRemoved(activity,id)){
placed.add(id);
}
}

int[] sorted=new int[placed.size()];

for(int i=0;i<sorted.length;i++){
sorted[i]=placed.get(i);
}

Arrays.sort(sorted);
return sorted;
}catch(Exception e){
return new int[0];
}
}

// ===================== Scroll to a widget and flash its card =====================

/** Scrolls to the card of a widget and flashes its border a few times. */
public void focusWidget(final int widgetId,long delayMs){
handler.postDelayed(new Runnable(){
@Override
public void run(){

Card card=findCard(widgetId);

if(card==null){
syncIfWidgetsChanged();
card=findCard(widgetId);
}

if(card==null){
return;
}

final Card target=card;

target.root.post(new Runnable(){
@Override
public void run(){
scrollToCard(target);
flash(target);
}
});
}
},delayMs);
}

private Card findCard(int widgetId){
for(Card card:cards){
if(card.id==widgetId){
return card;
}
}
return null;
}

private void scrollToCard(Card card){
View scroll=activity.findViewById(R.id.page_widget_settings);

if(!(scroll instanceof ScrollView)){
return;
}

int top=0;
View v=card.root;

while(v!=null&&v!=scroll){
top+=v.getTop();

if(!(v.getParent() instanceof View)){
break;
}

v=(View)v.getParent();
}

((ScrollView)scroll).smoothScrollTo(0,Math.max(0,top-dp(8)));
}

private void flash(final Card card){
final int[] step={0};

card.flashRunnable=new Runnable(){
@Override
public void run(){

if(card.flashRunnable!=this){
return;
}

boolean on=step[0]%2==0;

card.background.setStroke(
on?dp(3):dp(1),
on?COLOR_FLASH:COLOR_CARD_STROKE
);

step[0]++;

if(step[0]<6){
handler.postDelayed(this,250);
}else{
card.background.setStroke(dp(1),COLOR_CARD_STROKE);
card.flashRunnable=null;
}
}
};

card.flashRunnable.run();
}

// ===================== Card =====================

private Card createCard(int widgetId){
final Card c=new Card();
c.id=widgetId;
c.saved=WidgetSettings.load(activity,widgetId);
c.draft=c.saved.copy();

AppWidgetManager manager=AppWidgetManager.getInstance(activity);
Bundle options=manager.getAppWidgetOptions(widgetId);

logReconfigureSupport(manager,widgetId);

c.layoutRes=BatteryMemoryWidgetProvider.getLayoutResourceForOptions(options);
c.widthDp=BatteryMemoryWidgetProvider.getWidgetWidthDp(activity,options);

c.heightDp=154f;

if(options!=null){
boolean landscape=
activity.getResources().getConfiguration().orientation==
android.content.res.Configuration.ORIENTATION_LANDSCAPE;

c.heightDp=options.getInt(
landscape
?AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT
:AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
184
);

if(c.heightDp<=0){
c.heightDp=184f;
}
}

try{
c.stats=BatteryMemoryWidgetProvider.readStats(activity);
}catch(Exception e){
c.stats=new BatteryMemoryWidgetProvider.Stats();
c.stats.batteryPct=43;
c.stats.memoryPct=74;
c.stats.phoneName="Phone";
}

c.background=new GradientDrawable();
c.background.setColor(COLOR_CARD);
c.background.setCornerRadius(dp(14));
c.background.setStroke(dp(1),COLOR_CARD_STROKE);

c.root=new LinearLayout(activity);
c.root.setOrientation(LinearLayout.VERTICAL);
c.root.setPadding(dp(10),dp(10),dp(10),dp(10));
c.root.setBackground(c.background);

LinearLayout.LayoutParams rootParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
rootParams.bottomMargin=dp(8);
c.root.setLayoutParams(rootParams);

// ----- Header -----
TextView title=text("Widget "+widgetId,13f,true,COLOR_TEXT);
c.root.addView(title);

TextView dims=text(describeDimensions(c,options),11f,false,COLOR_SUBTEXT);
dims.setPadding(0,dp(2),0,dp(8));
c.root.addView(dims);

// ----- Preview -----
buildPreviewHolder(c);

// ----- Font -----
c.root.addView(sectionTitle("Label font style"));
c.fontSpinners[0]=makeSpinner();
c.root.addView(c.fontSpinners[0],spinnerParams(MATCH,32));
setupFontSpinner(c,0);

c.root.addView(sectionTitle("Number & % font style"));
c.fontSpinners[1]=makeSpinner();
c.root.addView(c.fontSpinners[1],spinnerParams(MATCH,32));
setupFontSpinner(c,1);

// ----- Colors -----
c.root.addView(sectionTitle("Text colors"));
addColorRow(c,0,"Label (phone name, Memory)");
addColorRow(c,1,"Number");
addColorRow(c,2,"Percent sign");
addColorRow(c,3,"Warning (number and %)");

// ----- Font size -----
c.root.addView(sectionTitle("Font size"));
c.sizeModeSpinner=makeSpinner();
setSpinnerItems(c.sizeModeSpinner,new String[]{"Auto (follows the widget size)","Custom"});
c.root.addView(c.sizeModeSpinner,spinnerParams(MATCH,32));

// Outer container: as wide as the spinner above it, keeps the inner one centered under it
c.customSizeOuter=new LinearLayout(activity);
c.customSizeOuter.setOrientation(LinearLayout.HORIZONTAL);
c.customSizeOuter.setGravity(Gravity.CENTER_HORIZONTAL);
c.customSizeOuter.setPadding(0,dp(12),0,0);

c.root.addView(c.customSizeOuter,new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
));

float sideWeight=(100f-SIZE_ROWS_WIDTH_PERCENT)/2f;

c.customSizeOuter.addView(new View(activity),new LinearLayout.LayoutParams(0,1,sideWeight));

// Inner container: the three rows, left aligned inside it
c.customSizeBox=new LinearLayout(activity);
c.customSizeBox.setOrientation(LinearLayout.VERTICAL);

c.customSizeOuter.addView(c.customSizeBox,new LinearLayout.LayoutParams(
0,
ViewGroup.LayoutParams.WRAP_CONTENT,
SIZE_ROWS_WIDTH_PERCENT
));

c.customSizeOuter.addView(new View(activity),new LinearLayout.LayoutParams(0,1,sideWeight));

addSizeRow(c,0,"Label",WidgetSettings.LABEL_MIN_SP,WidgetSettings.LABEL_MAX_SP);
addSizeRow(c,1,"Number",WidgetSettings.NUMBER_MIN_SP,WidgetSettings.NUMBER_MAX_SP);
addSizeRow(c,2,"Percent",WidgetSettings.PERCENT_MIN_SP,WidgetSettings.PERCENT_MAX_SP);

c.sizeModeSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(c.binding){
return;
}

c.draft.sizeAuto=position==0;
c.customSizeOuter.setVisibility(c.draft.sizeAuto?View.GONE:View.VISIBLE);
draftChanged(c);
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});

// ----- Tap action -----
c.root.addView(sectionTitle("Tap action"));
c.tapSpinner=makeSpinner();
setSpinnerItems(c.tapSpinner,WidgetSettings.TAP_LABELS);
c.root.addView(c.tapSpinner,spinnerParams(MATCH,32));

c.tapSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(c.binding){
return;
}

c.draft.tapAction=position;
draftChanged(c);
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});

// ----- Test mode -----
c.root.addView(sectionTitle("Test mode"));

LinearLayout testRow=new LinearLayout(activity);
testRow.setOrientation(LinearLayout.HORIZONTAL);
testRow.setGravity(Gravity.CENTER_VERTICAL);

c.testSwitch=new Switch(activity);
c.testSwitch.setText("Random fills");
c.testSwitch.setTextColor(COLOR_SUBTEXT);
c.testSwitch.setTextSize(12f);
tintSwitch(c.testSwitch);

testRow.addView(c.testSwitch,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

c.testIntervalSpinner=makeSpinner();

int count=(WidgetSettings.TEST_INTERVAL_MAX_MS-WidgetSettings.TEST_INTERVAL_MIN_MS)/WidgetSettings.TEST_INTERVAL_STEP_MS+1;
String[] intervals=new String[count];

for(int i=0;i<count;i++){
intervals[i]=(WidgetSettings.TEST_INTERVAL_MIN_MS+i*WidgetSettings.TEST_INTERVAL_STEP_MS)+" ms";
}

setSpinnerItems(c.testIntervalSpinner,intervals);

LinearLayout.LayoutParams intervalParams=new LinearLayout.LayoutParams(dp(110),dp(SPINNER_HEIGHT_DP));
intervalParams.leftMargin=dp(8);
testRow.addView(c.testIntervalSpinner,intervalParams);

c.root.addView(testRow);

c.testSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(c.binding){
return;
}

c.draft.testMode=checked;
c.testIntervalSpinner.setEnabled(checked);
c.testIntervalSpinner.setAlpha(checked?1f:0.5f);
draftChanged(c);
startTestTimer(c);
}
});

c.testIntervalSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(c.binding){
return;
}

c.draft.testIntervalMs=WidgetSettings.TEST_INTERVAL_MIN_MS+position*WidgetSettings.TEST_INTERVAL_STEP_MS;
draftChanged(c);
startTestTimer(c);
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});

// ----- Buttons -----
LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setPadding(0,dp(12),0,0);

c.applyButton=new Button(activity);
c.applyButton.setText("APPLY");
c.applyButton.setTextSize(12f);
c.applyButton.setTextColor(0xFF101820);
c.applyButton.setBackgroundTintList(ColorStateList.valueOf(COLOR_ACCENT));

LinearLayout.LayoutParams applyParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
applyParams.rightMargin=dp(5);
buttons.addView(c.applyButton,applyParams);

Button reset=new Button(activity);
reset.setText("RESET TO DEFAULTS");
reset.setTextSize(12f);
reset.setTextColor(0xFF101820);
reset.setBackgroundTintList(ColorStateList.valueOf(0xFFE4EAF0));

LinearLayout.LayoutParams resetParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
resetParams.leftMargin=dp(5);
buttons.addView(reset,resetParams);

c.root.addView(buttons);

c.applyButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
apply(c);
}
});

reset.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
c.draft=new WidgetSettings();
bindControls(c);
draftChanged(c);
startTestTimer(c);
}
});

bindControls(c);
updateApplyState(c);

return c;
}

// Writes to the app log what Android registered for the widget (helps when Reconfigure is missing)
private void logReconfigureSupport(AppWidgetManager manager,int widgetId){
try{
android.appwidget.AppWidgetProviderInfo info=manager.getAppWidgetInfo(widgetId);

if(info==null){
return;
}

String features="n/a (Android older than 9)";

if(Build.VERSION.SDK_INT>=28){
features=String.valueOf(
android.appwidget.AppWidgetProviderInfo.class
.getMethod("getWidgetFeatures")
.invoke(info)
);
}

AppLog.w(
"[INFO] [WidgetSettingsPage] Widget "+widgetId+
" configure="+info.configure+
" widgetFeatures="+features+
" (1 = reconfigurable)..."
);
}catch(Exception ignored){}
}

private String describeDimensions(Card c,Bundle options){
String layoutName="Standard";

if(c.layoutRes==R.layout.widget_layout_compact){
layoutName="Compact";
}else if(c.layoutRes==R.layout.widget_layout_large){
layoutName="Large";
}

if(options==null){
return layoutName+" layout";
}

int minW=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,0);
int minH=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,0);
int maxW=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,0);
int maxH=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,0);

return layoutName+" layout  -  min "+minW+"x"+minH+" dp, max "+maxW+"x"+maxH+" dp";
}

// ===================== Preview =====================

private void buildPreviewHolder(Card c){
DisplayMetrics metrics=activity.getResources().getDisplayMetrics();

float availablePx=metrics.widthPixels-dp(14*2+10*2+8*2);
float widthPx=c.widthDp*density;
float heightPx=c.heightDp*density;

float scale=Math.min(1f,availablePx/widthPx);

FrameLayout backdrop=new FrameLayout(activity);
GradientDrawable backdropBg=new GradientDrawable();
backdropBg.setColor(COLOR_PREVIEW_BACKDROP);
backdropBg.setCornerRadius(dp(10));
backdrop.setBackground(backdropBg);
backdrop.setPadding(dp(8),dp(8),dp(8),dp(8));

LinearLayout.LayoutParams backdropParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
backdropParams.bottomMargin=dp(4);

c.previewHolder=new FrameLayout(activity);
c.previewHolder.setClipChildren(true);

FrameLayout.LayoutParams holderParams=new FrameLayout.LayoutParams(
Math.round(widthPx*scale),
Math.round(heightPx*scale)
);
holderParams.gravity=Gravity.CENTER_HORIZONTAL;

c.previewInner=new FrameLayout(activity);
c.previewInner.setPivotX(0f);
c.previewInner.setPivotY(0f);
c.previewInner.setScaleX(scale);
c.previewInner.setScaleY(scale);

c.previewHolder.addView(c.previewInner,new FrameLayout.LayoutParams(Math.round(widthPx),Math.round(heightPx)));
backdrop.addView(c.previewHolder,holderParams);

// Bin button: top right corner of the preview area
ImageView bin=new ImageView(activity);
bin.setImageResource(R.drawable.ic_delete);
bin.setBackgroundResource(R.drawable.bg_bin_button);
bin.setPadding(dp(6),dp(6),dp(6),dp(6));
bin.setContentDescription("Delete widget "+c.id);

FrameLayout.LayoutParams binParams=new FrameLayout.LayoutParams(dp(34),dp(34));
binParams.gravity=Gravity.TOP|Gravity.END;
backdrop.addView(bin,binParams);

final Card binCard=c;
bin.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmDelete(binCard);
}
});

TextView label=text("Preview (changes show here until you press Apply)",10f,false,COLOR_HINT);
label.setPadding(0,dp(6),0,dp(2));

c.root.addView(backdrop,backdropParams);
c.root.addView(label);
}

private void refreshPreview(Card c){
try{
RemoteViews views=BatteryMemoryWidgetProvider.buildViews(
activity,
c.layoutRes,
c.draft,
c.stats,
c.id,
c.widthDp,
false
);

View applied=views.apply(activity,c.previewInner);

c.previewInner.removeAllViews();
c.previewInner.addView(applied,new FrameLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.MATCH_PARENT
));
}catch(Exception e){
AppLog.w("[ERROR] [WidgetSettingsPage] Preview of widget "+c.id+" failed: "+e+"...");
}
}

private void startTestTimer(final Card c){
c.testRunnable=null;

if(!c.draft.testMode){
// Back to the real values
try{
c.stats=BatteryMemoryWidgetProvider.readStats(activity);
}catch(Exception ignored){}

refreshPreview(c);
return;
}

final Runnable runnable=new Runnable(){
@Override
public void run(){

if(c.testRunnable!=this||!c.draft.testMode){
return;
}

BatteryMemoryWidgetProvider.randomize(c.stats);
refreshPreview(c);

handler.postDelayed(this,c.draft.testIntervalMs);
}
};

c.testRunnable=runnable;
runnable.run();
}

// ===================== Delete widget =====================

private static final int DELETE_HOST_ID=4202;

private void confirmDelete(final Card c){
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete Widget "+c.id+"?")
.setMessage("This unregisters the widget and deletes all of its saved settings. It cannot be undone.")
.setPositiveButton("Delete",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
deleteWidget(c);
}
})
.setNegativeButton("Cancel",null)
.show();
}

private boolean isRegistered(AppWidgetManager manager,int widgetId){
try{
int[] ids=manager.getAppWidgetIds(new ComponentName(activity,BatteryMemoryWidgetProvider.class));

if(ids!=null){
for(int id:ids){
if(id==widgetId){
return true;
}
}
}
}catch(Exception ignored){}

return false;
}

private void deleteWidget(Card c){
try{
c.testRunnable=null;
c.flashRunnable=null;

AppWidgetManager manager=AppWidgetManager.getInstance(activity);

// Ask Android to unregister the widget id (this also removes it from the home screen when allowed)
try{
new AppWidgetHost(activity,DELETE_HOST_ID).deleteAppWidgetId(c.id);
}catch(Throwable t){
AppLog.w("[WARN] [WidgetSettingsPage] deleteAppWidgetId failed for widget "+c.id+": "+t+"...");
}

boolean stillThere=isRegistered(manager,c.id);

// Settings go either way
WidgetSettings.delete(activity,c.id);

if(stillThere){
// Android kept it (the launcher owns it): hide it from the app and show a note on the home screen
WidgetSettings.markRemoved(activity,c.id);
BatteryMemoryWidgetProvider.forgetRemovedDrawn(c.id);
BatteryMemoryWidgetProvider.updateWidget(activity,manager,c.id);
}

AppLog.w("[INFO] [WidgetSettingsPage] Widget "+c.id+" deleted (still registered by Android: "+stillThere+")...");

if(pendingFontCard==c){
pendingFontCard=null;
}

cards.remove(c);
list.removeView(c.root);
builtIds=getWidgetIds();

if(cards.isEmpty()){
rebuild();
}

Toast.makeText(
activity,
stillThere?"Widget "+c.id+" deleted from the app. Remove it from the home screen too.":"Widget "+c.id+" deleted",
Toast.LENGTH_LONG
).show();
}catch(Exception e){
AppLog.w("[ERROR] [WidgetSettingsPage] Delete failed for widget "+c.id+": "+e+"...");
Toast.makeText(activity,"Could not delete the widget",Toast.LENGTH_SHORT).show();
}
}

// ===================== Draft handling =====================

private void draftChanged(Card c){
refreshPreview(c);
updateApplyState(c);
}

private void updateApplyState(Card c){
boolean changed=!c.draft.sameAs(c.saved);

c.applyButton.setEnabled(changed);
c.applyButton.setAlpha(changed?1f:0.4f);
}

private void apply(Card c){
try{
if(!isDraftFontUsable(c)){
if(!isFontUsable(c.draft.labelFont)){
c.draft.labelFont="";
}

if(!isFontUsable(c.draft.numberFont)){
c.draft.numberFont="";
}

bindControls(c);
refreshPreview(c);
Toast.makeText(activity,"That font could not be loaded, the system font is used",Toast.LENGTH_LONG).show();
}

WidgetSettings.save(activity,c.id,c.draft);
c.saved=c.draft.copy();

updateApplyState(c);

boolean allowed=BatteryMemoryWidgetProvider.isWidgetUpdatingAllowed(activity);

BatteryMemoryWidgetProvider.updateWidget(
activity,
AppWidgetManager.getInstance(activity),
c.id
);

AppLog.w("[INFO] [WidgetSettingsPage] Settings applied to widget "+c.id+"...");

Toast.makeText(
activity,
allowed?"Applied to widget "+c.id:"Saved; the widget updates when the Widget Service is on",
Toast.LENGTH_SHORT
).show();
}catch(Exception e){
AppLog.w("[ERROR] [WidgetSettingsPage] Apply failed for widget "+c.id+": "+e+"...");
Toast.makeText(activity,"Could not apply the settings",Toast.LENGTH_SHORT).show();
}
}

private boolean isFontUsable(String font){
return font.length()==0||WidgetFonts.isAvailable(activity,font);
}

private boolean isDraftFontUsable(Card c){
return isFontUsable(c.draft.labelFont)&&isFontUsable(c.draft.numberFont);
}

/** Sets every control of the card from its draft without triggering the listeners. */
private void bindControls(Card c){
c.binding=true;

try{
setupFontSpinner(c,0);
setupFontSpinner(c,1);

for(int i=0;i<4;i++){
paintColorBox(c,i);
}

c.sizeModeSpinner.setSelection(c.draft.sizeAuto?0:1);
c.customSizeOuter.setVisibility(c.draft.sizeAuto?View.GONE:View.VISIBLE);

setSize(c,0,c.draft.labelSp,WidgetSettings.LABEL_MIN_SP);
setSize(c,1,c.draft.numberSp,WidgetSettings.NUMBER_MIN_SP);
setSize(c,2,c.draft.percentSp,WidgetSettings.PERCENT_MIN_SP);

c.tapSpinner.setSelection(c.draft.tapAction);

c.testSwitch.setChecked(c.draft.testMode);
c.testIntervalSpinner.setSelection(
Math.max(0,(c.draft.testIntervalMs-WidgetSettings.TEST_INTERVAL_MIN_MS)/WidgetSettings.TEST_INTERVAL_STEP_MS)
);
c.testIntervalSpinner.setEnabled(c.draft.testMode);
c.testIntervalSpinner.setAlpha(c.draft.testMode?1f:0.5f);
}finally{
c.binding=false;
}
}

// ===================== Font =====================

private String getFont(Card c,int which){
return which==0?c.draft.labelFont:c.draft.numberFont;
}

private void setFont(Card c,int which,String value){
if(which==0){
c.draft.labelFont=value;
}else{
c.draft.numberFont=value;
}
}

// which: 0 = label font, 1 = number and percent font
private void setupFontSpinner(final Card c,final int which){
final ArrayList<String> values=which==0?c.labelFontValues:c.numberFontValues;
final Spinner spinner=c.fontSpinners[which];

List<String> labels=new ArrayList<String>();
values.clear();

values.add("");
labels.add("Default (system font)");

List<String> prepared=WidgetFonts.listPreparedFonts(activity);

for(String name:prepared){
String spec=WidgetFonts.PREFIX_PREPARED+name;
values.add(spec);
labels.add(uniqueLabel(labels,WidgetFonts.realName(activity,spec),spec));
}

String current=getFont(c,which);

if(current.length()>0&&!values.contains(current)){
values.add(current);

if(current.startsWith(WidgetFonts.PREFIX_CUSTOM)){
labels.add("Custom: "+WidgetFonts.realName(activity,current));
}else{
labels.add(WidgetFonts.displayName(current)+" (not found)");
}
}

values.add(BROWSE_VALUE);
labels.add("Custom (browse for a font)...");

boolean wasBinding=c.binding;
c.binding=true;

setSpinnerItems(spinner,labels.toArray(new String[0]));

int index=values.indexOf(current);
spinner.setSelection(index<0?0:index);

c.binding=wasBinding;

spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(c.binding||position<0||position>=values.size()){
return;
}

String value=values.get(position);

if(BROWSE_VALUE.equals(value)){
pendingFontCard=c;
pendingFontWhich=which;
browseForFont();
return;
}

if(value.equals(getFont(c,which))){
return;
}

setFont(c,which,value);

if(value.length()>0&&!WidgetFonts.isAvailable(activity,value)){
Toast.makeText(activity,"That font could not be loaded",Toast.LENGTH_SHORT).show();
}

draftChanged(c);
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});
}

// Two fonts can have the same real name: add the file name to tell them apart
private String uniqueLabel(List<String> labels,String label,String spec){
if(!labels.contains(label)){
return label;
}

String file=spec.substring(spec.indexOf(':')+1);

return label+" ("+file+")";
}

private void browseForFont(){
try{
Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("*/*");
activity.startActivityForResult(intent,REQUEST_PICK_FONT);
}catch(Exception e){
AppLog.w("[ERROR] [WidgetSettingsPage] Could not open the file picker: "+e+"...");
Toast.makeText(activity,"Could not open the file picker",Toast.LENGTH_SHORT).show();

if(pendingFontCard!=null){
final Card card=pendingFontCard;
pendingFontCard=null;
bindControls(card);
}
}
}

/** Called by MainActivity with the file the user picked (null if nothing was picked). */
public void onFontPicked(Uri uri){
Card card=pendingFontCard;
pendingFontCard=null;

if(card==null||!cards.contains(card)){
return;
}

if(uri==null){
bindControls(card);
return;
}

// Copying and checking the font file can take a moment (up to 20 MB), so it is not done on the screen's thread
final Card pickedCard=card;
final int pickedWhich=pendingFontWhich;
final Uri pickedUri=uri;

new Thread(new Runnable(){
@Override
public void run(){
String imported=null;

try{
imported=WidgetFonts.importCustomFont(activity,pickedUri);
}catch(Throwable t){
AppLog.w("[ERROR] [WidgetSettingsPage] Importing the font failed: "+t.getClass().getSimpleName()+": "+t.getMessage()+"...");
}

final String spec=imported;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(!cards.contains(pickedCard)){
return;
}

if(spec==null){
Toast.makeText(activity,"That file is not a usable font (.ttf or .otf)",Toast.LENGTH_LONG).show();
bindControls(pickedCard);
return;
}

setFont(pickedCard,pickedWhich,spec);
bindControls(pickedCard);
draftChanged(pickedCard);
}
});
}
},"nbw3-font-import").start();
}

// ===================== Colors =====================

private static final String[] COLOR_NAMES={"Label","Number","Percent sign","Warning"};

private int getColor(Card c,int which){
switch(which){
case 0:
return c.draft.labelColor;
case 1:
return c.draft.numberColor;
case 2:
return c.draft.percentColor;
default:
return c.draft.warningColor;
}
}

private void setColor(Card c,int which,int color){
switch(which){
case 0:
c.draft.labelColor=color;
break;
case 1:
c.draft.numberColor=color;
break;
case 2:
c.draft.percentColor=color;
break;
default:
c.draft.warningColor=color;
break;
}
}

private void addColorRow(final Card c,final int which,String label){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(3),0,dp(3));

TextView name=text(label,12f,false,COLOR_SUBTEXT);
row.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

View box=new View(activity);
c.colorBoxes[which]=box;
row.addView(box,new LinearLayout.LayoutParams(dp(56),dp(26)));

View.OnClickListener open=new View.OnClickListener(){
@Override
public void onClick(View v){
showColorDialog(c,which);
}
};

row.setOnClickListener(open);
box.setOnClickListener(open);

c.root.addView(row);
}

private void paintColorBox(Card c,int which){
GradientDrawable d=new GradientDrawable();
d.setColor(getColor(c,which)|0xFF000000);
d.setCornerRadius(dp(6));
d.setStroke(dp(1),0xFFE4EAF0);
c.colorBoxes[which].setBackground(d);
}

private void showColorDialog(final Card c,final int which){
final int[] rgb={
(getColor(c,which)>>16)&0xFF,
(getColor(c,which)>>8)&0xFF,
getColor(c,which)&0xFF
};

LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(20),dp(12),dp(20),dp(4));

final View swatch=new View(activity);
box.addView(swatch,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(40)));

final EditText hex=new EditText(activity);
hex.setSingleLine(true);
hex.setTextColor(COLOR_TEXT);
hex.setHint("RRGGBB");
hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});

LinearLayout.LayoutParams hexParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
hexParams.topMargin=dp(8);
box.addView(hex,hexParams);

final SeekBar[] bars=new SeekBar[3];
final boolean[] updating={false};

final Runnable paint=new Runnable(){
@Override
public void run(){
int color=0xFF000000|(rgb[0]<<16)|(rgb[1]<<8)|rgb[2];

GradientDrawable d=new GradientDrawable();
d.setColor(color);
d.setCornerRadius(dp(8));
d.setStroke(dp(1),0xFFE4EAF0);
swatch.setBackground(d);
}
};

String[] channel={"Red","Green","Blue"};

for(int i=0;i<3;i++){
final int index=i;

TextView t=text(channel[i],11f,false,COLOR_SUBTEXT);
t.setPadding(0,dp(6),0,0);
box.addView(t);

SeekBar bar=new SeekBar(activity);
bar.setMax(255);
bar.setProgress(rgb[i]);
tintSeekBar(bar);
bars[i]=bar;
box.addView(bar);

bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(SeekBar seekBar,int progress,boolean fromUser){
if(!fromUser){
return;
}

rgb[index]=progress;
paint.run();

updating[0]=true;
hex.setText(String.format(java.util.Locale.US,"%02X%02X%02X",rgb[0],rgb[1],rgb[2]));
updating[0]=false;
}

@Override
public void onStartTrackingTouch(SeekBar seekBar){}

@Override
public void onStopTrackingTouch(SeekBar seekBar){}
});
}

hex.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int start,int count,int after){}

@Override
public void onTextChanged(CharSequence s,int start,int before,int count){}

@Override
public void afterTextChanged(Editable s){
if(updating[0]){
return;
}

String value=s.toString().trim();

if(value.startsWith("#")){
value=value.substring(1);
}

if(value.length()!=6){
return;
}

try{
int parsed=(int)Long.parseLong(value,16);
rgb[0]=(parsed>>16)&0xFF;
rgb[1]=(parsed>>8)&0xFF;
rgb[2]=parsed&0xFF;

for(int i=0;i<3;i++){
bars[i].setProgress(rgb[i]);
}

paint.run();
}catch(Exception ignored){}
}
});

updating[0]=true;
hex.setText(String.format(java.util.Locale.US,"%02X%02X%02X",rgb[0],rgb[1],rgb[2]));
updating[0]=false;
paint.run();

final AlertDialog colorDialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle(COLOR_NAMES[which]+" color")
.setView(box)
.setNeutralButton("DEFAULT",null)
.setNegativeButton("CANCEL",null)
.setPositiveButton("OK",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which2){
setColor(c,which,0xFF000000|(rgb[0]<<16)|(rgb[1]<<8)|rgb[2]);
paintColorBox(c,which);
draftChanged(c);
}
})
.show();

// DEFAULT fills in the hard-coded default color of this text and keeps the dialog open
final int defaultColor=which==0?WidgetSettings.DEFAULT_LABEL_COLOR
:which==1?WidgetSettings.DEFAULT_NUMBER_COLOR
:which==2?WidgetSettings.DEFAULT_PERCENT_COLOR
:WidgetSettings.DEFAULT_WARNING_COLOR;

colorDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
rgb[0]=(defaultColor>>16)&0xFF;
rgb[1]=(defaultColor>>8)&0xFF;
rgb[2]=defaultColor&0xFF;

for(int i=0;i<3;i++){
bars[i].setProgress(rgb[i]);
}

updating[0]=true;
hex.setText(String.format(java.util.Locale.US,"%02X%02X%02X",rgb[0],rgb[1],rgb[2]));
updating[0]=false;
paint.run();
}
});
}

// ===================== Font size =====================

private void addSizeRow(final Card c,final int which,String label,final int min,final int max){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(2),0,dp(2));

TextView name=text(label,12f,false,COLOR_SUBTEXT);
name.setSingleLine(true);
row.addView(name,new LinearLayout.LayoutParams(dp(50),ViewGroup.LayoutParams.WRAP_CONTENT));

SeekBar bar=new SeekBar(activity);
bar.setMax(max-min);
bar.setPadding(dp(10),0,dp(10),0);
tintSeekBar(bar);
c.sizeBars[which]=bar;
row.addView(bar,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

// The value is a link: tap it to type a number instead of sliding
TextView value=text("",12f,true,COLOR_LINK);
value.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
value.setPaintFlags(value.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);
value.setPadding(dp(4),dp(6),0,dp(6));
c.sizeValues[which]=value;
row.addView(value,new LinearLayout.LayoutParams(dp(46),ViewGroup.LayoutParams.WRAP_CONTENT));

value.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showSizeDialog(c,which,min,max);
}
});

c.customSizeBox.addView(row);

bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(SeekBar seekBar,int progress,boolean fromUser){
int sp=min+progress;

c.sizeValues[which].setText(sp+" sp");

if(!fromUser||c.binding){
return;
}

setDraftSize(c,which,sp);
draftChanged(c);
}

@Override
public void onStartTrackingTouch(SeekBar seekBar){}

@Override
public void onStopTrackingTouch(SeekBar seekBar){}
});
}

private void setDraftSize(Card c,int which,int sp){
if(which==0){
c.draft.labelSp=sp;
}else if(which==1){
c.draft.numberSp=sp;
}else{
c.draft.percentSp=sp;
}
}

// Lets the user type a font size (numbers only, inside the allowed range)
private void showSizeDialog(final Card c,final int which,final int min,final int max){
final EditText input=new EditText(activity);
input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
input.setSingleLine(true);
input.setTextColor(COLOR_TEXT);
input.setHint(min+" - "+max);
input.setHintTextColor(COLOR_HINT);
input.setText(String.valueOf(min+c.sizeBars[which].getProgress()));
input.setSelection(input.getText().length());

LinearLayout box=new LinearLayout(activity);
box.setPadding(dp(20),dp(8),dp(20),0);
box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

final AlertDialog dialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle(sizeTitle(which)+" font size")
.setMessage("Enter a size from "+min+" to "+max+" sp")
.setView(box)
.setPositiveButton("OK",null)
.setNegativeButton("Cancel",null)
.create();

dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
dialog.show();

dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
int sp;

try{
sp=Integer.parseInt(input.getText().toString().trim());
}catch(Exception e){
input.setError("Enter a number from "+min+" to "+max);
return;
}

if(sp<min||sp>max){
input.setError("Enter a number from "+min+" to "+max);
return;
}

setDraftSize(c,which,sp);
c.sizeBars[which].setProgress(sp-min);
c.sizeValues[which].setText(sp+" sp");
draftChanged(c);
dialog.dismiss();
}
});
}

private String sizeTitle(int which){
return which==0?"Label":(which==1?"Number":"Percent");
}

private void setSize(Card c,int which,int sp,int min){
c.sizeBars[which].setProgress(sp-min);
c.sizeValues[which].setText(sp+" sp");
}

// ===================== View helpers =====================

private static final int MATCH=ViewGroup.LayoutParams.MATCH_PARENT;
private static final int SPINNER_HEIGHT_DP=44;
// Width of the three slider rows as a percentage of the spinner above them (centered under it)
private static final float SIZE_ROWS_WIDTH_PERCENT=90f;
private static final int DROPDOWN_ROW_DP=48;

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

private TextView sectionTitle(String value){
TextView t=text(value,12f,true,COLOR_TEXT);
t.setPadding(0,dp(12),0,dp(4));
return t;
}

private LinearLayout.LayoutParams spinnerParams(int width,int heightDp){
return new LinearLayout.LayoutParams(width,dp(Math.max(heightDp,SPINNER_HEIGHT_DP)));
}

private Spinner makeSpinner(){
Spinner s=new Spinner(activity);
s.setBackgroundResource(R.drawable.bg_spinner);
s.setPopupBackgroundDrawable(new ColorDrawable(0xFFE4EAF0));
return s;
}

private void setSpinnerItems(Spinner spinner,String[] items){
ArrayAdapter<String> adapter=new ArrayAdapter<String>(
activity,
android.R.layout.simple_spinner_item,
items
){
private View style(View v,boolean dropDown){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFF202020);
t.setTextSize(14f);
t.setSingleLine(true);
t.setGravity(Gravity.CENTER_VERTICAL);

if(dropDown){
t.setMinHeight(dp(DROPDOWN_ROW_DP));
t.setPadding(dp(12),dp(8),dp(12),dp(8));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setMinHeight(dp(SPINNER_HEIGHT_DP-10));
t.setPadding(dp(2),dp(4),dp(2),dp(4));

// Chevron after the selected text
Drawable chevron=activity.getResources().getDrawable(R.drawable.ic_chevron_down);
chevron.setBounds(0,0,dp(18),dp(18));
t.setCompoundDrawables(null,null,chevron,null);
t.setCompoundDrawablePadding(dp(2));
}
}

return v;
}

@Override
public View getView(int position,View convertView,ViewGroup parent){
return style(super.getView(position,convertView,parent),false);
}

@Override
public View getDropDownView(int position,View convertView,ViewGroup parent){
return style(super.getDropDownView(position,convertView,parent),true);
}
};

adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
spinner.setAdapter(adapter);
}

private void tintSwitch(Switch s){
if(Build.VERSION.SDK_INT>=23){
try{
s.setThumbTintList(activity.getResources().getColorStateList(R.color.switch_thumb_tint));
s.setTrackTintList(activity.getResources().getColorStateList(R.color.switch_track_tint));
}catch(Exception ignored){}
}
}

private void tintSeekBar(SeekBar bar){
if(Build.VERSION.SDK_INT>=21){
bar.setProgressTintList(ColorStateList.valueOf(0xFF3498DB));
bar.setThumbTintList(ColorStateList.valueOf(0xFFE0E0E0));
}
}

}
