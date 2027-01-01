package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Additional Filterings (Extra App Settings > Last Activity History): what the Last Activity recorder does for each app.
 *
 *  - checked (default): the app is recorded as usual. Unchecked: no record and no screenshot while that app is in front.
 *  - per day: how many screenshots may be saved for that app each day. 3 (default) = at most 3 screenshots a day, -1 = unlimited, 0 = no screenshots,
 *    N = at most N screenshots a day (the records themselves are still written).
 *
 * Only the apps that differ from the defaults are stored (one line "package TAB on(1/0) TAB perDay" each), in a private
 * SharedPreferences file, so the list stays small however many apps the phone has.
 */
public final class LastActivityFilters{

public static final int UNLIMITED=-1;
// What an app gets when nothing was set for it: at most this many screenshots a day
public static final int DEFAULT_PER_DAY=3;
public static final int MAX_PER_DAY=9999;

private static final String PREFS="last_activity_filters";
private static final String KEY_RULES="rules";
private static final String KEY_RESETS="resets";

private static final ConcurrentHashMap<String,int[]> RULES=new ConcurrentHashMap<String,int[]>();// {on(1/0), perDay}
// The moment (ms) the person tapped Reset on the per-day limit line of an app: today's screenshots before it no longer count
private static final ConcurrentHashMap<String,Long> RESETS=new ConcurrentHashMap<String,Long>();
private static volatile boolean loaded=false;
private static final Object LOCK=new Object();

private LastActivityFilters(){
}

private static void ensureLoaded(Context context){
if(loaded){
return;
}

synchronized(LOCK){
if(loaded){
return;
}

RULES.clear();
RESETS.clear();

try{
String text=context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(KEY_RULES,"");

if(text!=null&&text.length()>0){
String[] lines=text.split("\n");

for(int i=0;i<lines.length;i++){
String[] p=lines[i].split("\t");

if(p.length<3||p[0].length()==0){
continue;
}

try{
RULES.put(p[0],new int[]{"0".equals(p[1])?0:1,clamp(Integer.parseInt(p[2].trim()))});
}catch(NumberFormatException ignored){
}
}
}

String resets=context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString(KEY_RESETS,"");

if(resets!=null&&resets.length()>0){
String[] lines=resets.split("\n");
long today=startOfToday();

for(int i=0;i<lines.length;i++){
String[] p=lines[i].split("\t");

if(p.length<2||p[0].length()==0){
continue;
}

try{
long ms=Long.parseLong(p[1].trim());

if(ms>=today){
RESETS.put(p[0],Long.valueOf(ms));
}
}catch(NumberFormatException ignored){
}
}
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivityFilters] Reading the app filters failed: "+t.getClass().getSimpleName()+"...");
}

loaded=true;
}
}

/** -1 or more, at most MAX_PER_DAY (anything below -1 means unlimited). */
public static int clamp(int perDay){
if(perDay<UNLIMITED){
return UNLIMITED;
}

return Math.min(perDay,MAX_PER_DAY);
}

/** False when the person unchecked the app: it gets no records and no screenshots. */
public static boolean isRecorded(Context context,String pkg){
if(pkg==null){
return true;
}

ensureLoaded(context);

int[] r=RULES.get(pkg);
return r==null||r[0]!=0;
}

/** Screenshots allowed per day for the app: -1 unlimited, 0 none, DEFAULT_PER_DAY (3) when nothing was set for it. */
public static int perDay(Context context,String pkg){
if(pkg==null){
return UNLIMITED;
}

ensureLoaded(context);

int[] r=RULES.get(pkg);
return r==null?DEFAULT_PER_DAY:r[1];
}

/** Sets both values of an app. The defaults (checked and DEFAULT_PER_DAY) remove its line. */
public static void set(Context context,String pkg,boolean recorded,int perDay){
if(pkg==null||pkg.length()==0){
return;
}

ensureLoaded(context);

int value=clamp(perDay);

if(recorded&&value==DEFAULT_PER_DAY){
RULES.remove(pkg);
}else{
RULES.put(pkg,new int[]{recorded?1:0,value});
}

persist(context);

// A new permanent number replaces the one for today
SharedPreferences p=context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE);
p.edit().remove("today_"+pkg).apply();
}

/** The limit in force today: the temporary one if it was set since midnight, else the permanent one. */
public static int todayLimit(Context context,String pkg){
if(pkg==null){
return UNLIMITED;
}

String v=context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).getString("today_"+pkg,null);

if(v!=null){
String[] parts=v.split(" ");

try{
if(parts.length==2&&Long.parseLong(parts[0])==startOfToday()){
return Integer.parseInt(parts[1]);
}
}catch(NumberFormatException ignored){
}
}

return perDay(context,pkg);
}

/** A limit that lasts until midnight. */
public static void setTodayLimit(Context context,String pkg,int limit){
context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit()
.putString("today_"+pkg,startOfToday()+" "+clamp(limit)).apply();
}

private static void persist(Context context){
StringBuilder text=new StringBuilder();

for(Map.Entry<String,int[]> e:RULES.entrySet()){
if(text.length()>0){
text.append('\n');
}

text.append(e.getKey()).append('\t').append(e.getValue()[0]).append('\t').append(e.getValue()[1]);
}

try{
context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(KEY_RULES,text.toString()).apply();
}catch(Throwable t){
AppLog.w("[WARN] [LastActivityFilters] Saving the app filters failed: "+t.getClass().getSimpleName()+"...");
}
}

/** Reset: drops the temporary limit, so the permanent one counts all of today's screenshots again.
 * With restartCount the screenshots taken so far today stop counting, a fresh count under the permanent limit. */
public static void resetToday(Context context,String pkg,boolean restartCount){
if(pkg==null||pkg.length()==0){
return;
}

ensureLoaded(context);
if(restartCount){
RESETS.put(pkg,Long.valueOf(System.currentTimeMillis()));
}else{
RESETS.remove(pkg);
}

context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().remove("today_"+pkg).apply();

StringBuilder text=new StringBuilder();
long today=startOfToday();

for(Map.Entry<String,Long> e:RESETS.entrySet()){
if(e.getValue().longValue()<today){
continue;
}

if(text.length()>0){
text.append('\n');
}

text.append(e.getKey()).append('\t').append(e.getValue());
}

try{
context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putString(KEY_RESETS,text.toString()).apply();
}catch(Throwable t){
AppLog.w("[WARN] [LastActivityFilters] Saving the limit reset failed: "+t.getClass().getSimpleName()+"...");
}
}

/** Midnight (local time) that starts today. */
public static long startOfToday(){
java.util.Calendar c=java.util.Calendar.getInstance();
c.set(java.util.Calendar.HOUR_OF_DAY,0);
c.set(java.util.Calendar.MINUTE,0);
c.set(java.util.Calendar.SECOND,0);
c.set(java.util.Calendar.MILLISECOND,0);
return c.getTimeInMillis();
}

/** Midnight before the given moment. */
public static long startOfDay(long ms){
java.util.Calendar c=java.util.Calendar.getInstance();
c.setTimeInMillis(ms);
c.set(java.util.Calendar.HOUR_OF_DAY,0);
c.set(java.util.Calendar.MINUTE,0);
c.set(java.util.Calendar.SECOND,0);
c.set(java.util.Calendar.MILLISECOND,0);
return c.getTimeInMillis();
}

/** From when the screenshots count for a record: its midnight, or a Reset made that day before it. */
public static long countSince(Context context,String pkg,long recordMs){
ensureLoaded(context);
long since=startOfDay(recordMs);
Long reset=RESETS.get(pkg);
return reset!=null&&reset.longValue()>since&&reset.longValue()<=recordMs?reset.longValue():since;
}

/** True when the app may get one more screenshot today (the records of today that already have one are counted). */
public static boolean shotAllowed(Context context,String pkg){
int limit=todayLimit(context,pkg);

if(limit==UNLIMITED){
return true;
}

if(limit==0){
return false;
}

long since=startOfToday();
Long reset=RESETS.get(pkg);

if(reset!=null&&reset.longValue()>since){
since=reset.longValue();
}

return LastActivityDb.get(context).countShotsSince(pkg,since)<limit;
}
}
