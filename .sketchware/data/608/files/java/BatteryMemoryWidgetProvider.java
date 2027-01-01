
package com.mifamiliaz.nbw3;

import android.app.ActivityManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.View;
import android.widget.RemoteViews;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;

public class BatteryMemoryWidgetProvider extends AppWidgetProvider {

public static final String ACTION_START_WIDGET_UPDATES="com.mifamiliaz.nbw3.ACTION_START_WIDGET_UPDATES";
public static final String ACTION_STOP_WIDGET_UPDATES="com.mifamiliaz.nbw3.ACTION_STOP_WIDGET_UPDATES";
public static final String ACTION_WIDGET_NOOP="com.mifamiliaz.nbw3.ACTION_WIDGET_NOOP";

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_NOTIFICATION_SERVICE_ENABLED="notification_service_enabled";
private static final String KEY_WIDGET_SERVICE_ENABLED="widget_service_enabled";

private static final Random random=new Random();

private static final int COLOR_NORMAL=0xFF0055D4;
private static final int COLOR_WARNING=0xFFF44336;

private static final int STANDARD_WIDTH=154;
private static final int STANDARD_HEIGHT=184;

private static final int COMPACT_MAX_WIDTH=154;
private static final int COMPACT_MAX_HEIGHT=197;
private static final int LARGE_MIN_WIDTH=154;
private static final int LARGE_MIN_HEIGHT=197;

private static final Map<Integer,String> lastWidgetDimensions=
new HashMap<Integer,String>();

private static Bundle getWidgetOptions(
AppWidgetManager manager,
int widgetId
){

return manager.getAppWidgetOptions(widgetId);
}

private static boolean isStandardWidgetSize(
Bundle options
){

if(options==null){
return false;
}

int minWidth=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
154
);

int minHeight=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
184
);

int maxWidth=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
154
);

int maxHeight=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
184
);

return minWidth==STANDARD_WIDTH
&&minHeight==STANDARD_HEIGHT
&&maxWidth==STANDARD_WIDTH
&&maxHeight==STANDARD_HEIGHT;
}

public static boolean isWidgetUpdatingAllowed(
Context context
){

if(context==null){
return false;
}

try{

SharedPreferences prefs=context.getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

return prefs.getBoolean(
KEY_WIDGET_SERVICE_ENABLED,
true
)&&prefs.getBoolean(
KEY_NOTIFICATION_SERVICE_ENABLED,
true
);

}catch(Exception e){

return true;
}
}

private static int getLayoutResource(
AppWidgetManager manager,
int widgetId
){

return getLayoutResourceForOptions(
getWidgetOptions(
manager,
widgetId
)
);
}

public static int getLayoutResourceForOptions(
Bundle options
){

if(options==null){
return R.layout.widget_layout;
}

if(isStandardWidgetSize(options)){
return R.layout.widget_layout;
}

int minWidth=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
154
);

int minHeight=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
197
);

int maxWidth=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
154
);

int maxHeight=options.getInt(
AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
197
);

if(maxWidth<COMPACT_MAX_WIDTH||
maxHeight<COMPACT_MAX_HEIGHT){

return R.layout.widget_layout_compact;
}

if(minWidth>LARGE_MIN_WIDTH&&
minHeight>LARGE_MIN_HEIGHT){

return R.layout.widget_layout_large;
}

return R.layout.widget_layout;
}

private static String getPhoneName(){

String manufacturer=
Build.MANUFACTURER==null
?""
:Build.MANUFACTURER.trim();

String model=
Build.MODEL==null
?""
:Build.MODEL.trim();

if(manufacturer.isEmpty()){
return model;
}

if(model.isEmpty()){
return manufacturer.toUpperCase();
}

if(model.equalsIgnoreCase(manufacturer)){
return manufacturer.toUpperCase();
}

if(model.length()>manufacturer.length()
&&model.regionMatches(
true,
0,
manufacturer,
0,
manufacturer.length()
)
&&Character.isWhitespace(
model.charAt(manufacturer.length())
)){

return manufacturer.toUpperCase()+
model.substring(manufacturer.length());
}

return manufacturer.toUpperCase()+" "+model;
}

/** Battery and memory values the widget shows. */
public static class Stats{
public int batteryPct=0;
public boolean charging=false;
public int memoryPct=0;
public String phoneName="";
}

private static final Map<Integer,Stats> testStats=
new HashMap<Integer,Stats>();

private static final Map<Integer,Long> lastTestTick=
new HashMap<Integer,Long>();

// What the widgets last showed: the service skips a push when nothing visible changed
private static volatile String lastPushedKey=null;

// Is any widget in test mode? Worked out once and again after a widget setting is saved
private static volatile boolean testCacheValid=false;
private static volatile boolean anyTestMode=false;

public static void invalidateTestModeCache(){
testCacheValid=false;
}

/**
 * Called by the service when the battery changes: draws the widgets only when the battery %,
 * memory %, charging state or the set of widgets changed since the last time.
 */
public static void updateAllWidgetsIfChanged(
Context context
){

if(context==null){
return;
}

try{

if(!isWidgetUpdatingAllowed(context)){
lastPushedKey=null;
return;
}

AppWidgetManager manager=
AppWidgetManager.getInstance(context);

int[] ids=manager.getAppWidgetIds(
new ComponentName(
context,
BatteryMemoryWidgetProvider.class
)
);

if(ids==null||ids.length==0){
lastPushedKey=null;
return;
}

Stats stats=readStats(
context
);

String key=
stats.batteryPct+"|"+
stats.memoryPct+"|"+
stats.charging+"|"+
stats.phoneName+"|"+
java.util.Arrays.hashCode(ids);

if(key.equals(lastPushedKey)){
return;
}

lastPushedKey=key;

}catch(Exception e){

// Could not compare: draw them the normal way
lastPushedKey=null;
}

updateAllWidgets(
context
);
}

public static Stats readStats(
Context context
){

Intent batteryIntent=
context.getApplicationContext().registerReceiver(
null,
new IntentFilter(Intent.ACTION_BATTERY_CHANGED)
);

if(batteryIntent==null){

throw new IllegalStateException(
"Could not obtain battery information"
);
}

int level=batteryIntent.getIntExtra(
BatteryManager.EXTRA_LEVEL,
-1
);

int scale=batteryIntent.getIntExtra(
BatteryManager.EXTRA_SCALE,
-1
);

int status=batteryIntent.getIntExtra(
BatteryManager.EXTRA_STATUS,
-1
);

int plugged=batteryIntent.getIntExtra(
BatteryManager.EXTRA_PLUGGED,
0
);

if(level<0||scale<=0){

throw new IllegalStateException(
"Invalid battery information: level="+
level+
", scale="+
scale
);
}

Stats stats=new Stats();

stats.batteryPct=Math.round(
level*100f/scale
);

stats.charging=
status==BatteryManager.BATTERY_STATUS_CHARGING
||status==BatteryManager.BATTERY_STATUS_FULL
||plugged!=0;

stats.phoneName=getPhoneName();

ActivityManager am=
(ActivityManager)context.getSystemService(
Context.ACTIVITY_SERVICE
);

if(am==null){

throw new IllegalStateException(
"Could not obtain ActivityManager"
);
}

ActivityManager.MemoryInfo info=
new ActivityManager.MemoryInfo();

am.getMemoryInfo(info);

long total=info.totalMem;
long available=info.availMem;

if(total<=0){

throw new IllegalStateException(
"Invalid memory information: totalMem="+
total
);
}

stats.memoryPct=Math.round(
(total-available)*100f/total
);

stats.batteryPct=Math.max(0,Math.min(100,stats.batteryPct));
stats.memoryPct=Math.max(0,Math.min(100,stats.memoryPct));

return stats;
}

/** Replaces the battery and memory values with random ones (test mode). */
public static void randomize(
Stats stats
){

synchronized(random){

stats.batteryPct=random.nextInt(101);
stats.memoryPct=random.nextInt(101);
}
}

// Text sizes (sp) each layout uses when the font size is Auto: {label, number, percent}
private static float[] getAutoSizesSp(
int layoutResource
){

if(layoutResource==R.layout.widget_layout_compact){
return new float[]{6f,12f,7f};
}

if(layoutResource==R.layout.widget_layout_large){
return new float[]{14f,34f,17f};
}

return new float[]{11f,25f,13f};
}

// Width (dp) the widget currently has, for the orientation the phone is in
public static float getWidgetWidthDp(
Context context,
Bundle options
){

if(options==null){
return STANDARD_WIDTH;
}

boolean landscape=
context.getResources().getConfiguration().orientation==
android.content.res.Configuration.ORIENTATION_LANDSCAPE;

int width=options.getInt(
landscape
?AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH
:AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
STANDARD_WIDTH
);

return width>0?width:STANDARD_WIDTH;
}

// Room (px) the label text has inside one tile
private static int getTileTextWidthPx(
Context context,
int layoutResource,
float widgetWidthDp
){

float widgetPadding=7f;
float tileMargin=3f;
float contentPadding=8f;

if(layoutResource==R.layout.widget_layout_compact){
widgetPadding=2f;
tileMargin=1f;
contentPadding=1f;
}else if(layoutResource==R.layout.widget_layout_large){
widgetPadding=10f;
tileMargin=4f;
contentPadding=12f;
}

float tileDp=
(widgetWidthDp-2f*widgetPadding)/2f-
tileMargin-
2f*contentPadding;

return Math.max(
1,
Math.round(
tileDp*context.getResources().getDisplayMetrics().density
)
);
}

private static void applyText(
Context context,
RemoteViews views,
int textId,
int imageId,
String text,
Typeface typeface,
int color,
float sizeSp,
boolean customSize,
int maxWidthPx,
int maxLines,
boolean shrinkToFit
){

if(typeface==null){

views.setViewVisibility(textId,View.VISIBLE);
views.setViewVisibility(imageId,View.GONE);
views.setTextViewText(textId,text);
views.setTextColor(textId,color);

if(customSize){

views.setTextViewTextSize(
textId,
TypedValue.COMPLEX_UNIT_SP,
sizeSp
);
}

return;
}

float sizePx=TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_SP,
sizeSp,
context.getResources().getDisplayMetrics()
);

Bitmap bitmap=WidgetFonts.renderText(
text,
typeface,
sizePx,
color,
maxWidthPx,
maxLines,
shrinkToFit
);

views.setImageViewBitmap(imageId,bitmap);
views.setContentDescription(imageId,text);
views.setViewVisibility(imageId,View.VISIBLE);
views.setViewVisibility(textId,View.GONE);
}

// What happens when the widget is tapped
private static PendingIntent createTapPendingIntent(
Context context,
int tapAction,
int widgetId
){

int flags=
PendingIntent.FLAG_UPDATE_CURRENT|
PendingIntent.FLAG_IMMUTABLE;

if(tapAction==WidgetSettings.TAP_NONE){

// The launcher keeps the old click handler when only the changes are applied, so it has
// to be replaced by one that does nothing
Intent noopIntent=new Intent(
context,
BatteryMemoryWidgetProvider.class
);

noopIntent.setAction(ACTION_WIDGET_NOOP);

return PendingIntent.getBroadcast(
context,
widgetId,
noopIntent,
flags
);
}

if(tapAction==WidgetSettings.TAP_OPEN_APP){
Intent openAppIntent=new Intent(context,MainActivity.class);
openAppIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
return PendingIntent.getActivity(context,widgetId,openAppIntent,flags);
}

if(tapAction==WidgetSettings.TAP_OPEN_WIDGET_SETTINGS){

Intent openIntent=new Intent(
context,
MainActivity.class
);

openIntent.putExtra(
WidgetConfigActivity.EXTRA_OPEN_WIDGET_ID,
widgetId
);

openIntent.addFlags(
Intent.FLAG_ACTIVITY_NEW_TASK|
Intent.FLAG_ACTIVITY_CLEAR_TOP|
Intent.FLAG_ACTIVITY_SINGLE_TOP
);

return PendingIntent.getActivity(
context,
widgetId,
openIntent,
flags
);
}

Intent settingsIntent=new Intent(
WidgetSettings.getTapSettingsAction(tapAction)
);

if(tapAction==WidgetSettings.TAP_APP_INFO){

settingsIntent.setData(
android.net.Uri.parse(
"package:"+context.getPackageName()
)
);
}

settingsIntent.addFlags(
Intent.FLAG_ACTIVITY_NEW_TASK
);

return PendingIntent.getActivity(
context,
widgetId,
settingsIntent,
flags
);
}

/**
 * Builds everything the widget shows. The real widget and the preview in Widget Settings
 * both use this, so the preview always looks exactly like the widget.
 */
public static RemoteViews buildViews(
Context context,
int layoutResource,
WidgetSettings settings,
Stats stats,
int widgetId,
float widgetWidthDp,
boolean withClicks
){

RemoteViews views=new RemoteViews(
context.getPackageName(),
layoutResource
);

if(withClicks){

PendingIntent tapPendingIntent=createTapPendingIntent(
context,
settings.tapAction,
widgetId
);

views.setOnClickPendingIntent(
R.id.widget_root,
tapPendingIntent
);

views.setOnClickPendingIntent(
R.id.tile1,
tapPendingIntent
);

views.setOnClickPendingIntent(
R.id.tile2,
tapPendingIntent
);
}

boolean lowBattery=stats.batteryPct<21;
boolean highMemory=stats.memoryPct>79;

Typeface labelTypeface=WidgetFonts.loadTypeface(
context,
settings.labelFont
);

Typeface numberTypeface=WidgetFonts.loadTypeface(
context,
settings.numberFont
);

float[] auto=getAutoSizesSp(layoutResource);

boolean custom=!settings.sizeAuto;

float labelSp=custom?settings.labelSp:auto[0];
float numberSp=custom?settings.numberSp:auto[1];
float percentSp=custom?settings.percentSp:auto[2];

int tileTextWidth=getTileTextWidthPx(
context,
layoutResource,
widgetWidthDp
);

// The number shares its row with the % sign: it leaves the sign its room, so the sign is never squeezed smaller
int numberTextWidth=tileTextWidth;

if(numberTypeface!=null){
float percentPx=TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_SP,
percentSp,
context.getResources().getDisplayMetrics()
);

int percentRoom=Math.max(
WidgetFonts.measureWidthPx("%",numberTypeface,percentPx),
WidgetFonts.measureWidthPx("+",numberTypeface,percentPx)
);

numberTextWidth=Math.max(tileTextWidth/3,tileTextWidth-percentRoom);
}

// Both numbers get the same size: the one at which the widest value (100) fits. Otherwise 100 would be shrunk
// to fit while 59 was not, and they would look different.
float numberFitSp=numberSp;

if(numberTypeface!=null){
float numberPx=TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_SP,
numberSp,
context.getResources().getDisplayMetrics()
);

float fitPx=WidgetFonts.fitSizePx(
new String[]{"100","88"},
numberTypeface,
numberPx,
numberTextWidth
);

numberFitSp=numberSp*fitPx/numberPx;
}

int tile1LabelLines=
layoutResource==R.layout.widget_layout_compact?1:2;

int numberColor1=lowBattery?settings.warningColor:settings.numberColor;
int percentColor1=lowBattery?settings.warningColor:settings.percentColor;
int numberColor2=highMemory?settings.warningColor:settings.numberColor;
int percentColor2=highMemory?settings.warningColor:settings.percentColor;

// Tile 1: phone / battery
applyText(
context,views,
R.id.tile1_label,R.id.tile1_label_img,
stats.phoneName,labelTypeface,settings.labelColor,
labelSp,custom,tileTextWidth,tile1LabelLines,false
);

applyText(
context,views,
R.id.tile1_number,R.id.tile1_number_img,
String.valueOf(stats.batteryPct),numberTypeface,numberColor1,
numberFitSp,custom,numberTextWidth,1,true
);

applyText(
context,views,
R.id.tile1_percent,R.id.tile1_percent_img,
stats.charging?"+":"%",numberTypeface,percentColor1,
percentSp,custom,tileTextWidth,1,true
);

views.setImageViewResource(
R.id.tile1_fill,
lowBattery
?R.drawable.fill_clip_warning
:R.drawable.fill_clip
);

views.setInt(
R.id.tile1_fill,
"setImageLevel",
stats.batteryPct*100
);

views.setViewVisibility(
R.id.tile1_warning_border,
lowBattery?View.VISIBLE:View.GONE
);

// Tile 2: memory
applyText(
context,views,
R.id.tile2_label,R.id.tile2_label_img,
"Memory",labelTypeface,settings.labelColor,
labelSp,custom,tileTextWidth,1,false
);

applyText(
context,views,
R.id.tile2_number,R.id.tile2_number_img,
String.valueOf(stats.memoryPct),numberTypeface,numberColor2,
numberFitSp,custom,numberTextWidth,1,true
);

applyText(
context,views,
R.id.tile2_percent,R.id.tile2_percent_img,
"%",numberTypeface,percentColor2,
percentSp,custom,tileTextWidth,1,true
);

views.setImageViewResource(
R.id.tile2_fill,
highMemory
?R.drawable.fill_clip_warning
:R.drawable.fill_clip
);

views.setInt(
R.id.tile2_fill,
"setImageLevel",
stats.memoryPct*100
);

views.setViewVisibility(
R.id.tile2_warning_border,
highMemory?View.VISIBLE:View.GONE
);

return views;
}

private static final java.util.HashSet<Integer> removedDrawn=new java.util.HashSet<Integer>();

/** Draws the "removed" note once per widget id (until the process restarts). */
public static void drawRemovedPlaceholder(Context context,AppWidgetManager manager,int widgetId){
try{
synchronized(removedDrawn){
if(removedDrawn.contains(widgetId)){
return;
}
removedDrawn.add(widgetId);
}

manager.updateAppWidget(widgetId,new RemoteViews(context.getPackageName(),R.layout.widget_removed));
}catch(Exception e){
AppLog.w("[ERROR] [BatteryMemoryWidgetProvider] Could not draw the removed note of widget "+widgetId+": "+getExceptionMessage(e)+"...");
}
}

/** Forgets that the removed note was drawn (used right before it must be drawn again). */
public static void forgetRemovedDrawn(int widgetId){
synchronized(removedDrawn){
removedDrawn.remove(widgetId);
}
}

public static synchronized void updateWidget(
Context context,
AppWidgetManager manager,
int widgetId
){

updateWidgetInternal(
context,
manager,
widgetId,
false
);
}

private static void updateWidgetInternal(
Context context,
AppWidgetManager manager,
int widgetId,
boolean newRandomValues
){

try{

if(context==null){
throw new IllegalArgumentException(
"Context is null"
);
}

if(manager==null){
throw new IllegalArgumentException(
"AppWidgetManager is null"
);
}

// Deleted inside the app but still on the home screen: show a note instead of data
if(WidgetSettings.isRemoved(context,widgetId)){
drawRemovedPlaceholder(context,manager,widgetId);
return;
}

if(!isWidgetUpdatingAllowed(context)){
return;
}

try{

WidgetSettings settings=WidgetSettings.load(
context,
widgetId
);

Bundle options=getWidgetOptions(
manager,
widgetId
);

int layoutResource=getLayoutResourceForOptions(
options
);

Stats stats=readStats(
context
);

if(settings.testMode){

synchronized(testStats){

Stats test=testStats.get(widgetId);

if(test==null||newRandomValues){

test=new Stats();
randomize(test);
testStats.put(widgetId,test);
}

stats.batteryPct=test.batteryPct;
stats.memoryPct=test.memoryPct;
}

}else{

synchronized(testStats){
testStats.remove(widgetId);
}
}

RemoteViews views=buildViews(
context,
layoutResource,
settings,
stats,
widgetId,
getWidgetWidthDp(context,options),
true
);

manager.updateAppWidget(
widgetId,
views
);

WidgetSettings.markSeen(
context,
widgetId
);

}catch(Exception e){

// The widget keeps what it showed before. Forget what was "last pushed", so the next check tries again at once
// and does not wait for the battery or memory value to change
lastPushedKey=null;

AppLog.w(
"[ERROR] [BatteryMemoryWidgetProvider] Widget "+
widgetId+
" failed to update: "+
getExceptionMessage(e)+
"..."
);
}
}catch(Exception ignored){}
}

/**
 * Called by the service every second: gives new random values to the widgets that are in
 * test mode and whose own test interval has passed.
 */
public static void tickTestWidgets(
Context context
){

try{

if(context==null||!isWidgetUpdatingAllowed(context)){
return;
}

// No widget is in test mode: nothing to do (checked again after a settings change)
if(testCacheValid&&!anyTestMode){
return;
}

AppWidgetManager manager=
AppWidgetManager.getInstance(context);

int[] ids=manager.getAppWidgetIds(
new ComponentName(
context,
BatteryMemoryWidgetProvider.class
)
);

if(ids==null){
return;
}

long now=SystemClock.elapsedRealtime();

boolean foundTestMode=false;

for(int id:ids){

WidgetSettings settings=WidgetSettings.load(
context,
id
);

if(!settings.testMode){
continue;
}

foundTestMode=true;

synchronized(lastTestTick){

Long last=lastTestTick.get(id);

// 150 ms of tolerance so a 1000 ms interval is not skipped by timer jitter
if(last!=null&&now-last+150<settings.testIntervalMs){
continue;
}

lastTestTick.put(id,now);
}

synchronized(BatteryMemoryWidgetProvider.class){

updateWidgetInternal(
context,
manager,
id,
true
);
}
}

anyTestMode=foundTestMode;
testCacheValid=true;

}catch(Exception e){

AppLog.w(
"[ERROR] [BatteryMemoryWidgetProvider] Test mode tick failed: "+
getExceptionMessage(e)+
"..."
);
}
}

public static void updateAllWidgets(
Context context
){

try{

if(context==null){

AppLog.w(
"[ERROR] [BatteryMemoryWidgetProvider] Failed to update all widgets: Context is null..."
);

return;
}

if(!isWidgetUpdatingAllowed(context)){
return;
}

AppWidgetManager manager=
AppWidgetManager.getInstance(context);

ComponentName component=
new ComponentName(
context,
BatteryMemoryWidgetProvider.class
);

int[] ids=
manager.getAppWidgetIds(component);

if(ids==null){
return;
}

for(int id:ids){

updateWidget(
context,
manager,
id
);
}

}catch(Exception e){

AppLog.w(
"[ERROR] [BatteryMemoryWidgetProvider] Failed to update all widgets: "+
getExceptionMessage(e)+
"..."
);
}
}

@Override
public void onUpdate(
Context context,
AppWidgetManager manager,
int[] ids
){

UptimeTracker.init(context);

if(ids==null){
return;
}

for(int id:ids){

updateWidget(
context,
manager,
id
);
}
}

@Override
public void onDeleted(
Context context,
int[] ids
){

super.onDeleted(
context,
ids
);

if(ids==null){
return;
}

for(int id:ids){

WidgetSettings.delete(
context,
id
);

WidgetSettings.clearRemoved(
context,
id
);

synchronized(removedDrawn){
removedDrawn.remove(id);
}

synchronized(lastWidgetDimensions){
lastWidgetDimensions.remove(id);
}

synchronized(testStats){
testStats.remove(id);
}

synchronized(lastTestTick){
lastTestTick.remove(id);
}
}
}

@Override
public void onAppWidgetOptionsChanged(
Context context,
AppWidgetManager manager,
int widgetId,
Bundle newOptions
){

try{

int minWidth=newOptions.getInt(
AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,
154
);

int minHeight=newOptions.getInt(
AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,
184
);

int maxWidth=newOptions.getInt(
AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,
154
);

int maxHeight=newOptions.getInt(
AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT,
184
);

String dimensions=
minWidth+
"x"+
minHeight+
" - "+
maxWidth+
"x"+
maxHeight;

if(isStandardWidgetSize(newOptions)){

AppLog.w(
"[INFO] [BatteryMemoryWidgetProvider] Widget "+
widgetId+
" standard size detected: "+
dimensions+
"; skipping responsive layout changes..."
);

}else{

boolean dimensionsChanged=false;

synchronized(lastWidgetDimensions){

String previousDimensions=
lastWidgetDimensions.get(widgetId);

if(previousDimensions==null||
!previousDimensions.equals(dimensions)){

dimensionsChanged=true;

lastWidgetDimensions.put(
widgetId,
dimensions
);
}
}

if(dimensionsChanged){

AppLog.w(
"[INFO] [BatteryMemoryWidgetProvider] Widget "+
widgetId+
" resized: "+
dimensions+
"..."
);
}
}

super.onAppWidgetOptionsChanged(
context,
manager,
widgetId,
newOptions
);

updateWidget(
context,
manager,
widgetId
);

}catch(Exception e){

AppLog.w(
"[ERROR] [BatteryMemoryWidgetProvider] Widget "+
widgetId+
" failed during resize/update: "+
getExceptionMessage(e)+
"..."
);
}
}

@Override
public void onReceive(
Context context,
Intent intent
){

try{

super.onReceive(
context,
intent
);

if(intent==null){
return;
}

String action=intent.getAction();

if(Intent.ACTION_BATTERY_CHANGED.equals(action)){

updateAllWidgets(
context
);

}else if(ACTION_START_WIDGET_UPDATES.equals(action)){

AppLog.w(
"[INFO] [BatteryMemoryWidgetProvider] Widget updates start requested..."
);

updateAllWidgets(
context
);

}else if(ACTION_STOP_WIDGET_UPDATES.equals(action)){

AppLog.w(
"[INFO] [BatteryMemoryWidgetProvider] Widget updates stop requested; widgets will freeze..."
);
}

}catch(Exception e){

AppLog.w(
"[ERROR] [BatteryMemoryWidgetProvider] onReceive() failed: "+
getExceptionMessage(e)+
"..."
);
}
}

private static String getExceptionMessage(
Exception exception
){

if(exception==null){
return "Unknown error";
}

String message=exception.getMessage();

if(message==null||
message.trim().isEmpty()){

return exception.getClass().getSimpleName();
}

return exception.getClass().getSimpleName()+
": "+
message;
}

}
