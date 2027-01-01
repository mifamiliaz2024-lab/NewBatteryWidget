package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;

/**
 * Settings of the Notification History tool.
 *
 * Two separate preferences files are used (neither one is the history database):
 *  - nbw3_notification_history_prefs : service switch, maximum records, pictures switch
 *  - nbw3_notification_history_apps  : ONLY the list of excluded (unchecked) apps
 */
public final class NotificationHistorySettings{

public static final int DEFAULT_MAX_RECORDS=100;
public static final int MIN_MAX_RECORDS=10;
public static final int MAX_MAX_RECORDS=1000000;

private static final String PREFS="nbw3_notification_history_prefs";
private static final String APPS_PREFS="nbw3_notification_history_apps";

private static final String KEY_ENABLED="service_enabled";
private static final String KEY_MAX_RECORDS="max_records";
private static final String KEY_PICTURES="save_pictures";
private static final String KEY_EXCLUDED="excluded_packages";
private static final String KEY_TOTAL_RECORDS="total_records";
private static final String KEY_PHRASE_FILTER="phrase_filter_on";
private static final String KEY_PHRASES="filter_phrases";
private static final String KEY_FILTER_WHATSAPP="filter_whatsapp_duplicates";
private static final String KEY_FILTER_DUPLICATES="filter_duplicates";
private static final String KEY_REQUIRE_UNLOCK="require_unlock";

private static final Object LOCK=new Object();
private static HashSet<String> excludedCache=null;
private static ArrayList<String> phraseCache=null;

private NotificationHistorySettings(){
}

private static SharedPreferences prefs(Context context){
return context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE);
}

private static SharedPreferences appsPrefs(Context context){
return context.getApplicationContext().getSharedPreferences(APPS_PREFS,Context.MODE_PRIVATE);
}

public static boolean isServiceEnabled(Context context){
return prefs(context).getBoolean(KEY_ENABLED,false);
}

public static void setServiceEnabled(Context context,boolean enabled){
prefs(context).edit().putBoolean(KEY_ENABLED,enabled).apply();
}

public static int getMaxRecords(Context context){
int value=prefs(context).getInt(KEY_MAX_RECORDS,DEFAULT_MAX_RECORDS);

if(value<MIN_MAX_RECORDS){
return MIN_MAX_RECORDS;
}

if(value>MAX_MAX_RECORDS){
return MAX_MAX_RECORDS;
}

return value;
}

public static void setMaxRecords(Context context,int value){
if(value<MIN_MAX_RECORDS){
value=MIN_MAX_RECORDS;
}

if(value>MAX_MAX_RECORDS){
value=MAX_MAX_RECORDS;
}

prefs(context).edit().putInt(KEY_MAX_RECORDS,value).apply();
}

/** The number of records in the history, kept up to date by NotificationHistoryDb. -1 = not known yet. */
public static int getTotalRecords(Context context){
return prefs(context).getInt(KEY_TOTAL_RECORDS,-1);
}

public static void setTotalRecords(Context context,long total){
int value=(int)Math.max(0L,Math.min((long)Integer.MAX_VALUE,total));

SharedPreferences p=prefs(context);

if(p.getInt(KEY_TOTAL_RECORDS,-2)!=value){
p.edit().putInt(KEY_TOTAL_RECORDS,value).apply();
}
}

/** SECURITY: the Notification History page only opens after the screen lock was confirmed (off by default). */
public static boolean isRequireUnlock(Context context){
return prefs(context).getBoolean(KEY_REQUIRE_UNLOCK,false);
}

public static void setRequireUnlock(Context context,boolean enabled){
prefs(context).edit().putBoolean(KEY_REQUIRE_UNLOCK,enabled).apply();
}

/** Ask before a notification is deleted with its X button or with the DELETE button (default on). */
public static boolean isConfirmDelete(Context context){
return prefs(context).getBoolean("confirm_delete",true);
}

public static void setConfirmDelete(Context context,boolean enabled){
prefs(context).edit().putBoolean("confirm_delete",enabled).apply();
}

public static boolean isSavePictures(Context context){
return prefs(context).getBoolean(KEY_PICTURES,false);
}

public static void setSavePictures(Context context,boolean enabled){
prefs(context).edit().putBoolean(KEY_PICTURES,enabled).apply();
}

// ----- Excluded apps (only the unchecked ones are stored) -----

private static void loadExcludedLocked(Context context){
if(excludedCache!=null){
return;
}

HashSet<String> loaded=new HashSet<String>();

try{
java.util.Set<String> stored=appsPrefs(context).getStringSet(KEY_EXCLUDED,null);

if(stored!=null){
loaded.addAll(stored);
}
}catch(Exception ignored){
}

excludedCache=loaded;
}

public static boolean isExcluded(Context context,String packageName){
synchronized(LOCK){
loadExcludedLocked(context);
return excludedCache.contains(packageName);
}
}

/** A copy of the excluded list. */
public static HashSet<String> getExcluded(Context context){
synchronized(LOCK){
loadExcludedLocked(context);
return new HashSet<String>(excludedCache);
}
}

public static void setExcluded(Context context,String packageName,boolean excluded){
synchronized(LOCK){
loadExcludedLocked(context);

boolean changed=excluded?excludedCache.add(packageName):excludedCache.remove(packageName);

if(changed){
saveExcludedLocked(context);
}
}
}

/** Replaces the whole excluded list (used by SELECT ALL and SELECT NONE). */
public static void replaceExcluded(Context context,java.util.Collection<String> packages){
synchronized(LOCK){
excludedCache=new HashSet<String>(packages);
saveExcludedLocked(context);
}
}

// ----- Filter out notifications by phrase -----

public static boolean isPhraseFilterOn(Context context){
return prefs(context).getBoolean(KEY_PHRASE_FILTER,false);
}

public static void setPhraseFilterOn(Context context,boolean on){
prefs(context).edit().putBoolean(KEY_PHRASE_FILTER,on).apply();
}

public static boolean isFilterDuplicates(Context context){
SharedPreferences p=prefs(context);

// The old "Filter out duplicate WhatsApp notifications" checkbox is gone: if it was on, the general one takes over once
if(p.contains(KEY_FILTER_WHATSAPP)){
boolean legacy=p.getBoolean(KEY_FILTER_WHATSAPP,false);
SharedPreferences.Editor e=p.edit().remove(KEY_FILTER_WHATSAPP);

if(legacy){
e.putBoolean(KEY_FILTER_DUPLICATES,true);
}

e.apply();
}

return p.getBoolean(KEY_FILTER_DUPLICATES,false);
}

public static void setFilterDuplicates(Context context,boolean on){
prefs(context).edit().putBoolean(KEY_FILTER_DUPLICATES,on).apply();
}

private static void loadPhrasesLocked(Context context){
if(phraseCache!=null){
return;
}

ArrayList<String> loaded=new ArrayList<String>();

try{
String stored=prefs(context).getString(KEY_PHRASES,null);

if(stored!=null){
JSONArray array=new JSONArray(stored);

for(int i=0;i<array.length();i++){
String phrase=array.optString(i,"").trim();

if(phrase.length()>0){
loaded.add(phrase);
}
}
}
}catch(Exception ignored){
}

phraseCache=loaded;
}

private static void savePhrasesLocked(Context context){
JSONArray array=new JSONArray();

for(int i=0;i<phraseCache.size();i++){
array.put(phraseCache.get(i));
}

prefs(context).edit().putString(KEY_PHRASES,array.toString()).apply();
}

private static int indexOfPhraseLocked(String phrase){
String wanted=phrase.trim().toLowerCase(Locale.ROOT);

for(int i=0;i<phraseCache.size();i++){
if(phraseCache.get(i).toLowerCase(Locale.ROOT).equals(wanted)){
return i;
}
}

return -1;
}

/** A copy of the phrases, in the order they were added. */
public static ArrayList<String> getPhrases(Context context){
synchronized(LOCK){
loadPhrasesLocked(context);
return new ArrayList<String>(phraseCache);
}
}

/** false when the phrase is empty or already there (upper and lower case do not matter). */
public static boolean addPhrase(Context context,String phrase){
String clean=phrase==null?"":phrase.trim();

if(clean.length()==0){
return false;
}

synchronized(LOCK){
loadPhrasesLocked(context);

if(indexOfPhraseLocked(clean)>=0){
return false;
}

phraseCache.add(clean);
savePhrasesLocked(context);
return true;
}
}

/** Changes one phrase in place. false when the new text is empty or is another phrase of the list. */
public static boolean replacePhrase(Context context,String oldPhrase,String newPhrase){
String clean=newPhrase==null?"":newPhrase.trim();

if(clean.length()==0){
return false;
}

synchronized(LOCK){
loadPhrasesLocked(context);

int at=phraseCache.indexOf(oldPhrase);

if(at<0){
return false;
}

int other=indexOfPhraseLocked(clean);

if(other>=0&&other!=at){
return false;
}

phraseCache.set(at,clean);
savePhrasesLocked(context);
return true;
}
}

public static int deletePhrases(Context context,java.util.Collection<String> phrases){
synchronized(LOCK){
loadPhrasesLocked(context);

int before=phraseCache.size();
phraseCache.removeAll(phrases);

if(phraseCache.size()!=before){
savePhrasesLocked(context);
}

return before-phraseCache.size();
}
}

/** A phrase may hold several parts joined with &&& (Dog&&&Cat): then ALL of the parts must be in the text (AND, never OR). */
public static final String AND_SEPARATOR="&&&";

private static boolean matchesPhrase(String haystack,String phrase){
String lower=phrase.toLowerCase(Locale.ROOT);

if(!lower.contains(AND_SEPARATOR)){
return haystack.contains(lower);
}

boolean any=false;
String[] parts=lower.split(java.util.regex.Pattern.quote(AND_SEPARATOR));

for(int i=0;i<parts.length;i++){
String part=parts[i].trim();

if(part.length()==0){
continue;
}

any=true;

if(!haystack.contains(part)){
return false;
}
}

return any;
}

/** Does the text contain one of the phrases? (upper and lower case do not matter) */
public static boolean matchesAnyPhrase(Context context,String text){
if(text==null||text.length()==0){
return false;
}

String haystack=text.toLowerCase(Locale.ROOT);

synchronized(LOCK){
loadPhrasesLocked(context);

for(int i=0;i<phraseCache.size();i++){
if(matchesPhrase(haystack,phraseCache.get(i))){
return true;
}
}
}

return false;
}

private static void saveExcludedLocked(Context context){
// A new HashSet every time: the set returned by getStringSet must never be edited in place
appsPrefs(context).edit()
.putStringSet(KEY_EXCLUDED,new HashSet<String>(excludedCache))
.apply();
}
}
