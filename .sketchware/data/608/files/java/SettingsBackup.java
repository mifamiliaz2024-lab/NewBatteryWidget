package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Export and import of all the user's settings as ONE text (JSON) file.
 *
 * What goes in: every setting of Extended App Settings, the Time Announcer / notification / widget service switches,
 * the Auto-Rotate Helper switch and its app rules, the Floating Multi-action Button switch and position, the
 * Notification History settings, the unset-app overlay / tile positions, and the Touch & App Detector option.
 * What stays out: running state (uptime, plugged / unplugged times, the saved rotation or volumes, record counters)
 * and the settings of each widget (they belong to a widget id that only exists on that phone).
 *
 * The file is read and checked first (see read), nothing is changed until apply is called. The app has to restart
 * afterwards (restartApp), because services and pages keep their settings in memory.
 */
public class SettingsBackup{

public static final int FORMAT=1;

private static final String APP_ID="nbw3";
private static final int MAX_FILE_BYTES=2*1024*1024;

// One entry per SharedPreferences file: its name, then the keys that belong to the backup as key:type
// (b boolean, i int, l long, f float, s string, t set of strings). "*" = every key of the file.
private static final String[][] SPEC=new String[][]{
{"nbw3_extra_settings","*"},
{"nbw3_prefs",
"announce_time_enabled:b","announce_time_volume:i","announce_interval_value:i","announce_interval_unit:s",
"announce_interval_unit_index:i","tts_language:s","tts_language_index:i","enable_random_voices:b",
"complete_randomization:b","use_root_battery_percentage:b","notification_service_enabled:b","widget_service_enabled:b"},
{"autorotate_helper_prefs","helper_enabled:b","rules_json:s"},
{"nbw3_notification_history_prefs",
"service_enabled:b","max_records:i","save_pictures:b","phrase_filter_on:b","filter_phrases:s",
"filter_whatsapp_duplicates:b","filter_duplicates:b","alert_on:b","alert_phrases:s",
"alert_height:i","alert_max_height:i","alert_text_size:i","alert_title:i","alert_border:i","alert_highlight:i","alert_text:i","alert_search:i","alert_auto_dismiss:i","alert_case:b","alert_ignore_ongoing:b","alert_sound:b","alert_vibrate:b",
"alert_mark:b","alert_flash:b","alert_glow:b","alert_pulse:b","alert_marquee:b","alert_enter:b","alert_newest_first:b","alert_x_all:b","alert_item_x:b","alert_while_open:b","alert_flash_rate:i","alert_flash_seconds:i","alert_tap:i","alert_ui:i",
"alert_sys_close:i","alert_sys_height:i","alert_sys_width:i","alert_sys_text_size:i","alert_sys_back:i","alert_sys_text:i","alert_sys_button:i","alert_sys_sign:b","alert_sys_blink:b","alert_sys_blink_minutes:i","alert_sys_logo:b"},
{"nbw3_notification_history_apps","excluded_packages:t"},
{"touch_detect_prefs","also_use_overlay:b"},
{"floating_mute_prefs","enabled:b","pos_x_fraction:f","pos_y_fraction:f"},
{"nbw3_unset_overlay_pos","x:i","y:i","for_position:i"},
{"nbw3_unset_tile_pos","x:i","y:i"},
{"nbw3_tile_app_settings","apps_json:s"}
};

private SettingsBackup(){}

/** What a settings file contains, checked and ready to be applied. */
public static class Plan{
// file name -> (key -> value of the right type)
public final LinkedHashMap<String,LinkedHashMap<String,Object>> values=new LinkedHashMap<String,LinkedHashMap<String,Object>>();
public int count=0;
public int skipped=0;
}

public static String suggestedName(){
return "nbw3_settings_"+new SimpleDateFormat("yyyyMMdd_HHmm",Locale.US).format(new Date())+".json";
}

// ----- Export -----

/** Writes the settings to the file the user picked. Returns how many settings were saved. */
public static int exportTo(Context context,Uri uri) throws Exception{
int[] counter=new int[1];
JSONObject root=build(context,counter);

OutputStream out=null;

try{
out=context.getContentResolver().openOutputStream(uri,"wt");

if(out==null){
throw new IOException("The file could not be opened");
}

out.write(root.toString(2).getBytes("UTF-8"));
out.flush();
}finally{
if(out!=null){
try{
out.close();
}catch(Exception ignored){}
}
}

AppLog.w("[INFO] [SettingsBackup] Exported "+counter[0]+" settings...");
return counter[0];
}

private static JSONObject build(Context context,int[] counter) throws Exception{
JSONObject root=new JSONObject();
root.put("app",APP_ID);
root.put("format",FORMAT);
root.put("exported",new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss",Locale.US).format(new Date()));

JSONObject files=new JSONObject();
int count=0;

for(int s=0;s<SPEC.length;s++){
String[] spec=SPEC[s];
SharedPreferences prefs=context.getSharedPreferences(spec[0],Context.MODE_PRIVATE);
JSONObject out=new JSONObject();

for(Map.Entry<String,?> entry:prefs.getAll().entrySet()){
String key=entry.getKey();

if(!isAllowed(spec,key)){
continue;
}

JSONObject item=encode(entry.getValue());

if(item!=null){
out.put(key,item);
count++;
}
}

if(out.length()>0){
files.put(spec[0],out);
}
}

root.put("files",files);
counter[0]=count;
return root;
}

private static JSONObject encode(Object value) throws Exception{
JSONObject item=new JSONObject();

if(value instanceof Boolean){
item.put("t","b");
item.put("v",((Boolean)value).booleanValue());
}else if(value instanceof Integer){
item.put("t","i");
item.put("v",((Integer)value).intValue());
}else if(value instanceof Long){
item.put("t","l");
item.put("v",((Long)value).longValue());
}else if(value instanceof Float){
item.put("t","f");
item.put("v",((Float)value).doubleValue());
}else if(value instanceof String){
item.put("t","s");
item.put("v",(String)value);
}else if(value instanceof Set){
JSONArray array=new JSONArray();

for(Object o:(Set<?>)value){
if(o!=null){
array.put(String.valueOf(o));
}
}

item.put("t","t");
item.put("v",array);
}else{
return null;
}

return item;
}

private static boolean isAllowed(String[] spec,String key){
return expectedType(spec,key)!=0;
}

// The type letter a key must have in this file ('*' for any type), 0 when the key is not part of the backup
private static char expectedType(String[] spec,String key){
if(spec.length>1&&spec[1].equals("*")){
return '*';
}

for(int i=1;i<spec.length;i++){
int colon=spec[i].indexOf(':');

if(colon>0&&spec[i].substring(0,colon).equals(key)){
return spec[i].charAt(colon+1);
}
}

return 0;
}

// ----- Import -----

/** Reads and checks a settings file. Nothing is changed. Throws an Exception with a message for the user. */
public static Plan read(Context context,Uri uri) throws Exception{
InputStream in=null;
String text;

try{
in=context.getContentResolver().openInputStream(uri);

if(in==null){
throw new IOException("The file could not be opened");
}

ByteArrayOutputStream bytes=new ByteArrayOutputStream();
byte[] buffer=new byte[8192];
int n;

while((n=in.read(buffer))>0){
bytes.write(buffer,0,n);

if(bytes.size()>MAX_FILE_BYTES){
throw new IOException("This file is too big to be a settings file");
}
}

text=bytes.toString("UTF-8");
}finally{
if(in!=null){
try{
in.close();
}catch(Exception ignored){}
}
}

JSONObject root;

try{
root=new JSONObject(text);
}catch(Exception e){
throw new IOException("This is not a settings file");
}

if(!APP_ID.equals(root.optString("app"))){
throw new IOException("This is not a settings file of this app");
}

if(root.optInt("format",0)>FORMAT){
throw new IOException("This file was made by a newer version of the app");
}

JSONObject files=root.optJSONObject("files");

if(files==null){
throw new IOException("There are no settings in this file");
}

Plan plan=new Plan();

for(int s=0;s<SPEC.length;s++){
String[] spec=SPEC[s];
JSONObject section=files.optJSONObject(spec[0]);

if(section==null){
continue;
}

LinkedHashMap<String,Object> map=new LinkedHashMap<String,Object>();
java.util.Iterator<String> keys=section.keys();

while(keys.hasNext()){
String key=keys.next();
char expected=expectedType(spec,key);

if(expected==0){
// A key this version does not know (or that is not a setting)
plan.skipped++;
continue;
}

Object value=decode(section.optJSONObject(key),expected);

if(value==null){
plan.skipped++;
continue;
}

// The Auto-Rotate rules must be readable, or the helper would lose them all
if(key.equals("rules_json")&&!isJson((String)value)){
plan.skipped++;
continue;
}

map.put(key,value);
plan.count++;
}

if(!map.isEmpty()){
plan.values.put(spec[0],map);
}
}

if(plan.count==0){
throw new IOException("There are no usable settings in this file");
}

return plan;
}

private static boolean isJson(String text){
try{
new JSONArray(text);
return true;
}catch(Exception e){
try{
new JSONObject(text);
return true;
}catch(Exception e2){
return false;
}
}
}

// null when the item is damaged or is not the type the setting needs
private static Object decode(JSONObject item,char expected){
if(item==null){
return null;
}

try{
String type=item.optString("t","");

if(type.length()!=1){
return null;
}

char t=type.charAt(0);

if(expected!='*'&&t!=expected){
return null;
}

switch(t){
case 'b':
return Boolean.valueOf(item.getBoolean("v"));

case 'i':
return Integer.valueOf(item.getInt("v"));

case 'l':
return Long.valueOf(item.getLong("v"));

case 'f':
return Float.valueOf((float)item.getDouble("v"));

case 's':
return item.getString("v");

case 't':
JSONArray array=item.getJSONArray("v");
HashSet<String> set=new HashSet<String>();

for(int i=0;i<array.length();i++){
set.add(array.getString(i));
}

return set;
}
}catch(Exception ignored){}

return null;
}

/**
 * Replaces the current settings with the ones of the plan: Extended App Settings are replaced as a whole, for the
 * other files the settings that belong to the backup are replaced and everything else (running state) is kept.
 */
public static void apply(Context context,Plan plan){
for(int s=0;s<SPEC.length;s++){
String[] spec=SPEC[s];
LinkedHashMap<String,Object> map=plan.values.get(spec[0]);

if(map==null){
continue;
}

SharedPreferences prefs=context.getSharedPreferences(spec[0],Context.MODE_PRIVATE);
SharedPreferences.Editor editor=prefs.edit();

if(spec.length>1&&spec[1].equals("*")){
editor.clear();
}else{
for(int i=1;i<spec.length;i++){
editor.remove(spec[i].substring(0,spec[i].indexOf(':')));
}
}

for(Map.Entry<String,Object> entry:map.entrySet()){
String key=entry.getKey();
Object value=entry.getValue();

if(value instanceof Boolean){
editor.putBoolean(key,((Boolean)value).booleanValue());
}else if(value instanceof Integer){
editor.putInt(key,((Integer)value).intValue());
}else if(value instanceof Long){
editor.putLong(key,((Long)value).longValue());
}else if(value instanceof Float){
editor.putFloat(key,((Float)value).floatValue());
}else if(value instanceof String){
editor.putString(key,(String)value);
}else if(value instanceof Set){
@SuppressWarnings("unchecked")
Set<String> set=(Set<String>)value;
editor.putStringSet(key,new HashSet<String>(set));
}
}

// commit: the values must be on disk before the app restarts
editor.commit();
}

// The settings held in memory are the imported ones from now on: anything that saves them before the restart (a tile
// that was dragged, a settings page) writes these and not the old values over the file
ExtraSettings.reloadFromStorage();

// The Anti-Theft (Unplug) Alarm remembered the sound settings of before the import; they no longer mean anything
try{
if(UnplugAlarm.isActive(context)){
UnplugAlarm.forget(context);
}
}catch(Exception ignored){
}

AppLog.w("[INFO] [SettingsBackup] Imported "+plan.count+" settings ("+plan.skipped+" skipped)...");
}

// ----- Restart -----

/**
 * Closes the app and opens it again a moment later (an alarm starts the main screen, the services that were running
 * come back with it). If the phone does not reopen the app by itself it can be opened by hand.
 */
public static void restartApp(final Activity activity){
try{
Context app=activity.getApplicationContext();
Intent launch=app.getPackageManager().getLaunchIntentForPackage(app.getPackageName());

if(launch!=null){
launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TASK);

int flags=PendingIntent.FLAG_CANCEL_CURRENT;

if(Build.VERSION.SDK_INT>=23){
flags|=PendingIntent.FLAG_IMMUTABLE;
}

PendingIntent pending=PendingIntent.getActivity(app,4203,launch,flags);
AlarmManager alarms=(AlarmManager)app.getSystemService(Context.ALARM_SERVICE);

if(alarms!=null){
alarms.set(AlarmManager.RTC,System.currentTimeMillis()+700L,pending);
}
}
}catch(Exception e){
AppLog.w("[ERROR] [SettingsBackup] Could not schedule the reopening of the app: "+e+"...");
}

try{
activity.finishAffinity();
}catch(Exception ignored){}

new Handler(Looper.getMainLooper()).postDelayed(new Runnable(){
@Override
public void run(){
android.os.Process.killProcess(android.os.Process.myPid());
System.exit(0);
}
},250L);
}

}
