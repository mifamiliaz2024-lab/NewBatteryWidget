package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Settings of ONE widget (every widget id has its own copy).
 * A widget that has no saved settings simply uses the defaults below.
 */
public class WidgetSettings{

public static final String PREFS_NAME="nbw3_widget_prefs";

// ----- Defaults (same look the widget always had) -----
public static final int DEFAULT_LABEL_COLOR=0xFF303244;
public static final int DEFAULT_NUMBER_COLOR=0xFF0055D4;
public static final int DEFAULT_PERCENT_COLOR=0xFF0055D4;
public static final int DEFAULT_WARNING_COLOR=0xFFF44336;

// ----- Custom font size limits (sp) -----
public static final int LABEL_MIN_SP=6;
public static final int LABEL_MAX_SP=40;
public static final int NUMBER_MIN_SP=10;
public static final int NUMBER_MAX_SP=120;
public static final int PERCENT_MIN_SP=6;
public static final int PERCENT_MAX_SP=60;

public static final int DEFAULT_CUSTOM_LABEL_SP=11;
public static final int DEFAULT_CUSTOM_NUMBER_SP=25;
public static final int DEFAULT_CUSTOM_PERCENT_SP=13;

// ----- Tap action -----
public static final int TAP_NONE=0;
public static final int TAP_OPEN_APP=1;
public static final int TAP_OPEN_WIDGET_SETTINGS=2;
public static final int TAP_BATTERY_USAGE=3;
public static final int TAP_BATTERY_SAVER=4;
public static final int TAP_STORAGE=5;
public static final int TAP_DISPLAY=6;
public static final int TAP_WIFI=7;
public static final int TAP_BLUETOOTH=8;
public static final int TAP_ABOUT_PHONE=9;
public static final int TAP_APP_INFO=10;
public static final int TAP_DEFAULT=TAP_OPEN_WIDGET_SETTINGS;

// Shown in the Tap action dropdown; the position in this list is the saved value
public static final String[] TAP_LABELS={
"(None)",
"Open App",
"Open Widget Settings (Default)",
"Battery Usage",
"Battery saver settings",
"Storage settings",
"Display settings",
"Wi-Fi settings",
"Bluetooth settings",
"About phone",
"App info"
};

/** Maps the position saved by the previous list order (Open App first, None second) to the current one. */
private static int migrateOldTap(int old){
switch(old){
case 0:return TAP_OPEN_APP;
case 1:return TAP_NONE;
case 2:return TAP_OPEN_WIDGET_SETTINGS;
case 3:return TAP_BATTERY_SAVER;
case 4:return TAP_STORAGE;
case 5:return TAP_DISPLAY;
case 6:return TAP_WIFI;
case 7:return TAP_BLUETOOTH;
case 8:return TAP_ABOUT_PHONE;
case 9:return TAP_APP_INFO;
default:return TAP_DEFAULT;
}
}

/** The system settings screen a tap action opens (null for Open App, None and Open Widget Settings). */
public static String getTapSettingsAction(int tapAction){
switch(tapAction){
case TAP_BATTERY_SAVER:
return "android.settings.BATTERY_SAVER_SETTINGS";
case TAP_STORAGE:
return "android.settings.INTERNAL_STORAGE_SETTINGS";
case TAP_DISPLAY:
return "android.settings.DISPLAY_SETTINGS";
case TAP_WIFI:
return "android.settings.WIFI_SETTINGS";
case TAP_BLUETOOTH:
return "android.settings.BLUETOOTH_SETTINGS";
case TAP_ABOUT_PHONE:
return "android.settings.DEVICE_INFO_SETTINGS";
case TAP_APP_INFO:
return "android.settings.APPLICATION_DETAILS_SETTINGS";
case TAP_NONE:
case TAP_OPEN_WIDGET_SETTINGS:
case TAP_OPEN_APP:
return null;
default:
return "android.intent.action.POWER_USAGE_SUMMARY";
}
}

// ----- Test mode -----
public static final int TEST_INTERVAL_MIN_MS=1000;
public static final int TEST_INTERVAL_MAX_MS=5000;
public static final int TEST_INTERVAL_STEP_MS=1000;
public static final int DEFAULT_TEST_INTERVAL_MS=3000;

// "" = system font, "pre:Name.ttf" = prepared font, "cus:file" = font the user browsed for
public String labelFont="";
public String numberFont="";// used for the number and the percent sign

public int labelColor=DEFAULT_LABEL_COLOR;
public int numberColor=DEFAULT_NUMBER_COLOR;
public int percentColor=DEFAULT_PERCENT_COLOR;
public int warningColor=DEFAULT_WARNING_COLOR;

public boolean sizeAuto=true;
public int labelSp=DEFAULT_CUSTOM_LABEL_SP;
public int numberSp=DEFAULT_CUSTOM_NUMBER_SP;
public int percentSp=DEFAULT_CUSTOM_PERCENT_SP;

public int tapAction=TAP_DEFAULT;

public boolean testMode=false;
public int testIntervalMs=DEFAULT_TEST_INTERVAL_MS;

public WidgetSettings copy(){
WidgetSettings c=new WidgetSettings();
c.labelFont=labelFont;
c.numberFont=numberFont;
c.labelColor=labelColor;
c.numberColor=numberColor;
c.percentColor=percentColor;
c.warningColor=warningColor;
c.sizeAuto=sizeAuto;
c.labelSp=labelSp;
c.numberSp=numberSp;
c.percentSp=percentSp;
c.tapAction=tapAction;
c.testMode=testMode;
c.testIntervalMs=testIntervalMs;
return c;
}

public boolean sameAs(WidgetSettings o){
if(o==null){
return false;
}
return labelFont.equals(o.labelFont)
&&numberFont.equals(o.numberFont)
&&labelColor==o.labelColor
&&numberColor==o.numberColor
&&percentColor==o.percentColor
&&warningColor==o.warningColor
&&sizeAuto==o.sizeAuto
&&labelSp==o.labelSp
&&numberSp==o.numberSp
&&percentSp==o.percentSp
&&tapAction==o.tapAction
&&testMode==o.testMode
&&testIntervalMs==o.testIntervalMs;
}

private static String key(int widgetId,String name){
return "w"+widgetId+"_"+name;
}

private static int clamp(int value,int min,int max){
return Math.max(min,Math.min(max,value));
}

public static WidgetSettings load(Context context,int widgetId){
WidgetSettings s=new WidgetSettings();

try{
SharedPreferences p=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);

// "font" is the single font older versions saved: it is used for both until changed
String legacy=p.getString(key(widgetId,"font"),"");
String lf=p.getString(key(widgetId,"label_font"),legacy);
String nf=p.getString(key(widgetId,"number_font"),legacy);
s.labelFont=lf==null?"":lf;
s.numberFont=nf==null?"":nf;

s.labelColor=p.getInt(key(widgetId,"label_color"),DEFAULT_LABEL_COLOR);
s.numberColor=p.getInt(key(widgetId,"number_color"),DEFAULT_NUMBER_COLOR);
s.percentColor=p.getInt(key(widgetId,"percent_color"),DEFAULT_PERCENT_COLOR);
s.warningColor=p.getInt(key(widgetId,"warning_color"),DEFAULT_WARNING_COLOR);

s.sizeAuto=p.getBoolean(key(widgetId,"size_auto"),true);
s.labelSp=clamp(p.getInt(key(widgetId,"label_sp"),DEFAULT_CUSTOM_LABEL_SP),LABEL_MIN_SP,LABEL_MAX_SP);
s.numberSp=clamp(p.getInt(key(widgetId,"number_sp"),DEFAULT_CUSTOM_NUMBER_SP),NUMBER_MIN_SP,NUMBER_MAX_SP);
s.percentSp=clamp(p.getInt(key(widgetId,"percent_sp"),DEFAULT_CUSTOM_PERCENT_SP),PERCENT_MIN_SP,PERCENT_MAX_SP);

int tap;
if(p.contains(key(widgetId,"tap_action_v2"))){
tap=p.getInt(key(widgetId,"tap_action_v2"),TAP_DEFAULT);
}else if(p.contains(key(widgetId,"tap_action"))){
tap=migrateOldTap(p.getInt(key(widgetId,"tap_action"),0));
}else{
tap=TAP_DEFAULT;
}
s.tapAction=(tap>=0&&tap<TAP_LABELS.length)?tap:TAP_DEFAULT;

s.testMode=p.getBoolean(key(widgetId,"test_mode"),false);
s.testIntervalMs=clamp(p.getInt(key(widgetId,"test_interval_ms"),DEFAULT_TEST_INTERVAL_MS),TEST_INTERVAL_MIN_MS,TEST_INTERVAL_MAX_MS);
}catch(Exception ignored){}

return s;
}

public static void save(Context context,int widgetId,WidgetSettings s){
SharedPreferences.Editor e=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE).edit();

e.putString(key(widgetId,"label_font"),s.labelFont);
e.putString(key(widgetId,"number_font"),s.numberFont);
e.putInt(key(widgetId,"label_color"),s.labelColor);
e.putInt(key(widgetId,"number_color"),s.numberColor);
e.putInt(key(widgetId,"percent_color"),s.percentColor);
e.putInt(key(widgetId,"warning_color"),s.warningColor);
e.putBoolean(key(widgetId,"size_auto"),s.sizeAuto);
e.putInt(key(widgetId,"label_sp"),s.labelSp);
e.putInt(key(widgetId,"number_sp"),s.numberSp);
e.putInt(key(widgetId,"percent_sp"),s.percentSp);
e.putInt(key(widgetId,"tap_action_v2"),s.tapAction);
e.putBoolean(key(widgetId,"test_mode"),s.testMode);
e.putInt(key(widgetId,"test_interval_ms"),s.testIntervalMs);
e.apply();

BatteryMemoryWidgetProvider.invalidateTestModeCache();
}

/** True once the launcher's configure screen has run for this widget (the first run is the "add"). */
public static boolean isConfigured(Context context,int widgetId){
return context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE)
.getBoolean(key(widgetId,"configured"),false);
}

public static void markConfigured(Context context,int widgetId){
context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE)
.edit().putBoolean(key(widgetId,"configured"),true).apply();
}

/** True if the widget was already drawn once by the app. */
public static boolean isSeen(Context context,int widgetId){
return context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE)
.getBoolean(key(widgetId,"seen"),false);
}

public static void markSeen(Context context,int widgetId){
SharedPreferences p=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);

if(!p.getBoolean(key(widgetId,"seen"),false)){
p.edit().putBoolean(key(widgetId,"seen"),true).apply();
}
}

// ----- Widgets the user deleted inside the app (Android may still list them) -----
private static final String REMOVED_KEY="removed_widget_ids";

public static boolean isRemoved(Context context,int widgetId){
try{
return context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE)
.getStringSet(REMOVED_KEY,new java.util.HashSet<String>())
.contains(String.valueOf(widgetId));
}catch(Exception e){
return false;
}
}

public static void markRemoved(Context context,int widgetId){
try{
SharedPreferences p=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
java.util.HashSet<String> set=new java.util.HashSet<String>(p.getStringSet(REMOVED_KEY,new java.util.HashSet<String>()));
set.add(String.valueOf(widgetId));
p.edit().putStringSet(REMOVED_KEY,set).apply();
}catch(Exception ignored){}
}

public static void clearRemoved(Context context,int widgetId){
try{
SharedPreferences p=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
java.util.HashSet<String> set=new java.util.HashSet<String>(p.getStringSet(REMOVED_KEY,new java.util.HashSet<String>()));
if(set.remove(String.valueOf(widgetId))){
p.edit().putStringSet(REMOVED_KEY,set).apply();
}
}catch(Exception ignored){}
}

public static void delete(Context context,int widgetId){
try{
SharedPreferences p=context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
SharedPreferences.Editor e=p.edit();
String prefix="w"+widgetId+"_";

for(String k:p.getAll().keySet()){
if(k.startsWith(prefix)){
e.remove(k);
}
}

e.apply();

BatteryMemoryWidgetProvider.invalidateTestModeCache();
}catch(Exception ignored){}
}

}
