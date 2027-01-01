package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;

/** "Alert on Phrase": the switch and the phrases, kept with the filter-out phrases (same file, JSON text). */
public final class AlertPhraseStore{
public static final class Item{
public String phrase;
public boolean on;
public long since; // added, edited or checked at: only later notifications may alert
Item(String phrase,boolean on,long since){this.phrase=phrase;this.on=on;this.since=since;}
}

private static SharedPreferences prefs(Context c){
return c.getApplicationContext().getSharedPreferences("nbw3_notification_history_prefs",Context.MODE_PRIVATE);
}
public static boolean isOn(Context c){return prefs(c).getBoolean("alert_on",false);}
public static long onSince(Context c){return prefs(c).getLong("alert_on_since",0L);}
public static void setOn(Context c,boolean on){
prefs(c).edit().putBoolean("alert_on",on).putLong("alert_on_since",System.currentTimeMillis()).apply();
}

public static ArrayList<Item> get(Context c){
ArrayList<Item> list=new ArrayList<Item>();
try{
JSONArray a=new JSONArray(prefs(c).getString("alert_phrases","[]"));
for(int i=0;i<a.length();i++){
JSONObject o=a.getJSONObject(i);
list.add(new Item(o.getString("p"),o.optBoolean("on",true),o.optLong("t",0L)));
}
}catch(Exception ignored){}
return list;
}

public static void save(Context c,ArrayList<Item> list){
JSONArray a=new JSONArray();
try{
for(Item item:list){
a.put(new JSONObject().put("p",item.phrase).put("on",item.on).put("t",item.since));
}
}catch(Exception ignored){}
prefs(c).edit().putString("alert_phrases",a.toString()).apply();
}
}
