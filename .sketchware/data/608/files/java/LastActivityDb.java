package com.mifamiliaz.nbw3;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Local database of the Last Activity history (last_activity.db), one row per record.
 *
 * The time of a record is kept as epoch milliseconds; the date format of the notification is only applied when a record is
 * shown. The record number is the AUTOINCREMENT id, so a number is never used twice, also after old records were deleted.
 * The screenshots are WEBP files in the app's private folder (files/last_activity), the row only holds the file name.
 */
public class LastActivityDb extends SQLiteOpenHelper{

public static final String NAME="last_activity.db";
public static final int VERSION=2;

public static final String REASON_PAUSE="pause";
public static final String REASON_ACTIVE="active";
public static final String REASON_SWITCH="switch";
public static final String REASON_SCREEN_OFF="screen_off";
public static final String REASON_NOTIFICATION="notification";

/** One record. */
public static class Record{
public long id;
public long timeMs;
public String reason;
public String fgPackage;
public String fgLabel;
// One app per line: "package\tlabel"
public String others;
// One app per line: "package\tlabel\tseconds" (the apps that were used since the previous record)
public String used;
public String shotFile;// null = no screenshot
public long shotTimeMs;
public int shotWidth;
public int shotHeight;
public long shotBytes;
// The per-day screenshot limit of the app when this record was made and could not get a screenshot (0 = not reached)
public int limitN;
// What was done about it: 0 reached, 1 reset, 2 increased, 3 decreased
public int limitAct;
}

private static LastActivityDb instance;

public static synchronized LastActivityDb get(Context context){
if(instance==null){
instance=new LastActivityDb(context.getApplicationContext());
}

return instance;
}

private final Context appContext;

private LastActivityDb(Context context){
super(context,NAME,null,VERSION);
appContext=context;
}

@Override
public void onCreate(SQLiteDatabase db){
db.execSQL("CREATE TABLE records("
+"id INTEGER PRIMARY KEY AUTOINCREMENT,"
+"time_ms INTEGER NOT NULL,"
+"reason TEXT,"
+"fg_pkg TEXT,"
+"fg_label TEXT,"
+"others TEXT,"
+"used TEXT,"
+"shot_file TEXT,"
+"shot_time_ms INTEGER,"
+"shot_w INTEGER,"
+"shot_h INTEGER,"
+"shot_bytes INTEGER,"
+"limit_n INTEGER,"
+"limit_act INTEGER)");

db.execSQL("CREATE INDEX idx_records_time ON records(time_ms)");
}

@Override
public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
ensureColumns(db);
}

// A database with a higher version number (from another build) is kept and used, not refused
@Override
public void onDowngrade(SQLiteDatabase db,int oldVersion,int newVersion){
ensureColumns(db);
}

// Whatever the version number says, the two limit columns are there before anything is read (the list needs them)
@Override
public void onOpen(SQLiteDatabase db){
super.onOpen(db);

if(!db.isReadOnly()){
ensureColumns(db);
}
}

private static void ensureColumns(SQLiteDatabase db){
try{
java.util.HashSet<String> have=new java.util.HashSet<String>();
Cursor c=db.rawQuery("PRAGMA table_info(records)",null);

try{
while(c.moveToNext()){
have.add(c.getString(1));
}
}finally{
c.close();
}

if(!have.contains("limit_n")){
db.execSQL("ALTER TABLE records ADD COLUMN limit_n INTEGER");
}

if(!have.contains("limit_act")){
db.execSQL("ALTER TABLE records ADD COLUMN limit_act INTEGER");
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Checking the columns of the records failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

// ===================== Files =====================

/** The folder of the screenshots (private to the app). */
/** Told (from any thread) whenever records or screenshots were added or deleted. */
public interface ChangeListener{
void onChanged();
}

private static volatile ChangeListener changeListener;

public static void setChangeListener(ChangeListener listener){
changeListener=listener;
}

public static ChangeListener getChangeListener(){
return changeListener;
}

private static void notifyChanged(){
ChangeListener l=changeListener;

if(l!=null){
try{
l.onChanged();
}catch(Throwable ignored){
}
}
}

/** Size of everything the history uses: the database files (with journal / wal) and every saved screenshot. */
public static long storageBytes(Context context){
long total=0;
File db=context.getDatabasePath(NAME);
String[] suffixes=new String[]{"","-journal","-wal","-shm"};

for(int i=0;i<suffixes.length;i++){
File f=new File(db.getPath()+suffixes[i]);

if(f.isFile()){
total+=f.length();
}
}

File[] shots=shotsDir(context).listFiles();

if(shots!=null){
for(int i=0;i<shots.length;i++){
if(shots[i].isFile()){
total+=shots[i].length();
}
}
}

return total;
}

public static File shotsDir(Context context){
File dir=new File(context.getFilesDir(),"last_activity");

if(!dir.exists()){
dir.mkdirs();
}

return dir;
}

public static File shotFile(Context context,String name){
return new File(shotsDir(context),name);
}

// ===================== Writing =====================

public synchronized long insert(Record r){
ContentValues v=new ContentValues();

v.put("time_ms",Long.valueOf(r.timeMs));
v.put("reason",r.reason);
v.put("fg_pkg",r.fgPackage);
v.put("fg_label",r.fgLabel);
v.put("others",r.others);
v.put("used",r.used);

if(r.limitN>0){
v.put("limit_n",Integer.valueOf(r.limitN));
v.put("limit_act",Integer.valueOf(r.limitAct));
}

if(r.shotFile!=null){
v.put("shot_file",r.shotFile);
v.put("shot_time_ms",Long.valueOf(r.shotTimeMs));
v.put("shot_w",Integer.valueOf(r.shotWidth));
v.put("shot_h",Integer.valueOf(r.shotHeight));
v.put("shot_bytes",Long.valueOf(r.shotBytes));
}

long newId=getWritableDatabase().insert("records",null,v);
notifyChanged();
return newId;
}

/** One record of the app stays for the time between the two moments: the one with the middle screenshot (the later middle for an even number), or the last one when there is no screenshot. */
public synchronized void keepOneRecord(String pkg,long from,long to){
SQLiteDatabase db=getWritableDatabase();
ArrayList<String[]> all=new ArrayList<String[]>();
ArrayList<String> withShot=new ArrayList<String>();
Cursor c=db.rawQuery("SELECT id,shot_file FROM records WHERE fg_pkg=? AND time_ms>=? AND time_ms<=? ORDER BY time_ms,id",
new String[]{pkg,String.valueOf(from),String.valueOf(to)});
try{
while(c.moveToNext()){
all.add(new String[]{c.getString(0),c.getString(1)});
if(c.getString(1)!=null){
withShot.add(c.getString(0));
}
}
}finally{
c.close();
}
if(all.size()<2){
return;
}
String keep=withShot.isEmpty()?all.get(all.size()-1)[0]:withShot.get(withShot.size()/2);
for(String[] row:all){
if(row[0].equals(keep)){
continue;
}
db.delete("records","id=?",new String[]{row[0]});
if(row[1]!=null){
deleteShotFile(row[1]);
}
}
notifyChanged();
}

/** Puts a newer picture on the app's last record with a screenshot since the moment; false when there is none. */
public synchronized boolean replaceLastShot(String pkg,long since,Record r){
SQLiteDatabase db=getWritableDatabase();
String id=null;
String old=null;
long oldTime=0L;
Cursor c=db.rawQuery("SELECT id,shot_file,shot_time_ms FROM records WHERE fg_pkg=? AND shot_file IS NOT NULL AND time_ms>=? ORDER BY shot_time_ms DESC,id DESC LIMIT 1",
new String[]{pkg,String.valueOf(since)});
try{
if(c.moveToFirst()){
id=c.getString(0);
old=c.getString(1);
oldTime=c.getLong(2);
}
}finally{
c.close();
}
if(id==null){
return false;
}
if(oldTime>=r.shotTimeMs){
if(!r.shotFile.equals(old)){
deleteShotFile(r.shotFile);
}
return true;
}
ContentValues v=new ContentValues();
v.put("shot_file",r.shotFile);
v.put("shot_time_ms",Long.valueOf(r.shotTimeMs));
v.put("shot_w",Integer.valueOf(r.shotWidth));
v.put("shot_h",Integer.valueOf(r.shotHeight));
v.put("shot_bytes",Long.valueOf(r.shotBytes));
db.update("records",v,"id=?",new String[]{id});
deleteShotFile(old);
notifyChanged();
return true;
}

/**
 * Deletes the records older than keepDays (with their screenshots), then the oldest screenshots (the records stay) until the
 * screenshots together are not larger than maxBytes.
 */
public void prune(int keepDays,long maxBytes){
pruneInner(keepDays,maxBytes);
notifyChanged();
}

private synchronized void pruneInner(int keepDays,long maxBytes){
try{
SQLiteDatabase db=getWritableDatabase();
long limit=System.currentTimeMillis()-keepDays*24L*60L*60L*1000L;

Cursor old=db.rawQuery("SELECT shot_file FROM records WHERE time_ms<? AND shot_file IS NOT NULL",new String[]{String.valueOf(limit)});

try{
while(old.moveToNext()){
deleteShotFile(old.getString(0));
}
}finally{
old.close();
}

db.delete("records","time_ms<?",new String[]{String.valueOf(limit)});

long total=0L;
Cursor sum=db.rawQuery("SELECT COALESCE(SUM(shot_bytes),0) FROM records WHERE shot_file IS NOT NULL",null);

try{
if(sum.moveToFirst()){
total=sum.getLong(0);
}
}finally{
sum.close();
}

if(total>maxBytes){
Cursor oldest=db.rawQuery("SELECT id,shot_file,shot_bytes FROM records WHERE shot_file IS NOT NULL ORDER BY time_ms ASC,id ASC",null);
ArrayList<Long> ids=new ArrayList<Long>();

try{
while(oldest.moveToNext()&&total>maxBytes){
deleteShotFile(oldest.getString(1));
total-=oldest.getLong(2);
ids.add(Long.valueOf(oldest.getLong(0)));
}
}finally{
oldest.close();
}

for(int i=0;i<ids.size();i++){
ContentValues v=new ContentValues();
v.putNull("shot_file");
v.putNull("shot_time_ms");
v.putNull("shot_w");
v.putNull("shot_h");
v.putNull("shot_bytes");
db.update("records",v,"id=?",new String[]{String.valueOf(ids.get(i))});
}

AppLog.w("[INFO] [LastActivity] Storage limit reached: "+ids.size()+" oldest screenshots deleted...");
}

// Files that no record points to any more (left behind by a crash)
cleanStrayFiles(db);
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Pruning failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

private void cleanStrayFiles(SQLiteDatabase db){
File[] files=shotsDir(appContext).listFiles();

if(files==null||files.length==0){
return;
}

java.util.HashSet<String> known=new java.util.HashSet<String>();
Cursor c=db.rawQuery("SELECT shot_file FROM records WHERE shot_file IS NOT NULL",null);

try{
while(c.moveToNext()){
known.add(c.getString(0));
}
}finally{
c.close();
}

long recent=System.currentTimeMillis()-10L*60L*1000L;

for(int i=0;i<files.length;i++){
// A shot that was just taken may not have its record yet
if(!known.contains(files[i].getName())&&files[i].lastModified()<recent){
files[i].delete();
}
}
}

private void deleteShotFile(String name){
if(name!=null){
shotFile(appContext,name).delete();
}
}

/** Deletes every record and every screenshot. */
public void clearAll(){
clearAllInner();
notifyChanged();
}

private synchronized void clearAllInner(){
try{
getWritableDatabase().delete("records",null,null);
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Clearing failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

File[] files=shotsDir(appContext).listFiles();

if(files!=null){
for(int i=0;i<files.length;i++){
files[i].delete();
}
}
}

// ===================== Reading =====================

private static final String COLUMNS="id,time_ms,reason,fg_pkg,fg_label,others,used,shot_file,shot_time_ms,shot_w,shot_h,shot_bytes,limit_n,limit_act";

private static Record read(Cursor c){
Record r=new Record();

r.id=c.getLong(0);
r.timeMs=c.getLong(1);
r.reason=c.getString(2);
r.fgPackage=c.getString(3);
r.fgLabel=c.getString(4);
r.others=c.getString(5);
r.used=c.getString(6);
r.shotFile=c.getString(7);
r.shotTimeMs=c.getLong(8);
r.shotWidth=c.getInt(9);
r.shotHeight=c.getInt(10);
r.shotBytes=c.getLong(11);
r.limitN=c.getInt(12);
r.limitAct=c.getInt(13);

return r;
}

/** The nearest record with a screenshot older (older=true) or newer than the record with this id, or null. */
public synchronized Record shotNeighbour(long id,boolean older){
Record found=null;

try{
Cursor c=getReadableDatabase().rawQuery(
"SELECT "+COLUMNS+" FROM records WHERE shot_file IS NOT NULL AND id"+(older?"<":">")+"? ORDER BY id "+(older?"DESC":"ASC")+" LIMIT 1",
new String[]{String.valueOf(id)}
);

try{
if(c.moveToFirst()){
found=read(c);
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Reading the next screenshot failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return found;
}

/** The newest records first: the ones with an id lower than beforeId (use Long.MAX_VALUE for the first page). */
public synchronized ArrayList<Record> page(long beforeId,int limit){
ArrayList<Record> list=new ArrayList<Record>();

try{
Cursor c=getReadableDatabase().rawQuery(
"SELECT "+COLUMNS+" FROM records WHERE id<? ORDER BY id DESC LIMIT "+limit,
new String[]{String.valueOf(beforeId)}
);

try{
while(c.moveToNext()){
list.add(read(c));
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Reading records failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return list;
}

/** The records from the position offset on (0 = the newest), at most limit of them: one page of the viewer. */
public synchronized ArrayList<Record> pageAt(int offset,int limit){
ArrayList<Record> list=new ArrayList<Record>();

try{
Cursor c=getReadableDatabase().rawQuery(
"SELECT "+COLUMNS+" FROM records ORDER BY id DESC LIMIT "+limit+" OFFSET "+offset,
null
);

try{
while(c.moveToNext()){
list.add(read(c));
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Reading records failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return list;
}

public synchronized int count(){
try{
Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM records",null);

try{
return c.moveToFirst()?c.getInt(0):0;
}finally{
c.close();
}
}catch(Throwable t){
return 0;
}
}

// ===================== Selecting and deleting (the viewer) =====================

private static String placeholders(int n){
StringBuilder b=new StringBuilder();

for(int i=0;i<n;i++){
if(i>0){
b.append(',');
}

b.append('?');
}

return b.toString();
}

private static String[] idArgs(List<Long> part){
String[] args=new String[part.size()];

for(int i=0;i<args.length;i++){
args[i]=String.valueOf(part.get(i));
}

return args;
}

/** The numbers of all records, newest first (for SELECT ALL: records that are not loaded in the list yet count too). */
public synchronized ArrayList<Long> allIds(){
ArrayList<Long> ids=new ArrayList<Long>();

try{
Cursor c=getReadableDatabase().rawQuery("SELECT id FROM records ORDER BY id DESC",null);

try{
while(c.moveToNext()){
ids.add(Long.valueOf(c.getLong(0)));
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Reading the record numbers failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return ids;
}

/** How many of these records have a screenshot. */
public synchronized int countShots(List<Long> ids){
int total=0;

try{
SQLiteDatabase db=getReadableDatabase();

for(int from=0;from<ids.size();from+=300){
List<Long> part=ids.subList(from,Math.min(ids.size(),from+300));
Cursor c=db.rawQuery("SELECT COUNT(*) FROM records WHERE shot_file IS NOT NULL AND id IN ("+placeholders(part.size())+")",idArgs(part));

try{
if(c.moveToFirst()){
total+=c.getInt(0);
}
}finally{
c.close();
}
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Counting screenshots failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return total;
}

/** These records, newest first (to copy their text, also the ones that are not loaded in the list). */
public synchronized ArrayList<Record> byIds(List<Long> ids){
ArrayList<Record> list=new ArrayList<Record>();

try{
SQLiteDatabase db=getReadableDatabase();

for(int from=0;from<ids.size();from+=300){
List<Long> part=ids.subList(from,Math.min(ids.size(),from+300));
Cursor c=db.rawQuery("SELECT "+COLUMNS+" FROM records WHERE id IN ("+placeholders(part.size())+") ORDER BY id DESC",idArgs(part));

try{
while(c.moveToNext()){
list.add(read(c));
}
}finally{
c.close();
}
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Reading the selected records failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return list;
}

/** Deletes these records and their screenshots. Returns how many records were deleted. */
public int deleteRecords(List<Long> ids){
int n=deleteRecordsInner(ids);
notifyChanged();
return n;
}

private synchronized int deleteRecordsInner(List<Long> ids){
return remove(ids,true);
}

/** Deletes only the screenshots of these records (the files too); the records stay. Returns how many screenshots were deleted. */
public int deleteShots(List<Long> ids){
int n=deleteShotsInner(ids);
notifyChanged();
return n;
}

private synchronized int deleteShotsInner(List<Long> ids){
return remove(ids,false);
}

private int remove(List<Long> ids,boolean wholeRecords){
int done=0;

try{
SQLiteDatabase db=getWritableDatabase();

for(int from=0;from<ids.size();from+=300){
List<Long> part=ids.subList(from,Math.min(ids.size(),from+300));
String[] args=idArgs(part);
String in=" IN ("+placeholders(part.size())+")";

Cursor c=db.rawQuery("SELECT shot_file FROM records WHERE shot_file IS NOT NULL AND id"+in,args);

try{
while(c.moveToNext()){
deleteShotFile(c.getString(0));

if(!wholeRecords){
done++;
}
}
}finally{
c.close();
}

if(wholeRecords){
done+=db.delete("records","id"+in,args);
}else{
ContentValues v=new ContentValues();
v.putNull("shot_file");
v.putNull("shot_time_ms");
v.putNull("shot_w");
v.putNull("shot_h");
v.putNull("shot_bytes");
db.update("records",v,"id"+in,args);
}
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Deleting failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return done;
}

/** True when there is at least one record. Does not create the database when it does not exist yet. */
public static boolean hasAny(Context context){
try{
if(!context.getDatabasePath(NAME).exists()){
return false;
}

return get(context).count()>0;
}catch(Throwable t){
return false;
}
}

// ===================== For the Additional Filterings window =====================

/** The apps that have records, the one recorded most recently first: {package, name kept with the record, time of its newest record}. */
public synchronized ArrayList<String[]> recentApps(){
ArrayList<String[]> list=new ArrayList<String[]>();

try{
Cursor c=getReadableDatabase().rawQuery(
"SELECT fg_pkg,fg_label,MAX(time_ms) AS last FROM records WHERE fg_pkg IS NOT NULL AND fg_pkg<>'' GROUP BY fg_pkg ORDER BY last DESC",
null
);

try{
while(c.moveToNext()){
list.add(new String[]{c.getString(0),c.getString(1),String.valueOf(c.getLong(2))});
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Reading the recorded apps failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return list;
}

/** True when a record with this reason and time already exists (a NOTIFICATION backup is not written twice for the same time). */
public synchronized boolean hasRecord(String reason,long timeMs){
boolean found=false;

try{
Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM records WHERE reason=? AND time_ms=? LIMIT 1",new String[]{reason,String.valueOf(timeMs)});

try{
found=c.moveToFirst();
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Checking a record failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return found;
}

/** Stores what happened to the per-day limit line of one record (the number shown and what was done: 0 reached, 1 reset, 2 increased, 3 decreased). */
public synchronized void setLimit(long id,int limitN,int limitAct){
try{
ContentValues v=new ContentValues();
v.put("limit_n",Integer.valueOf(limitN));
v.put("limit_act",Integer.valueOf(limitAct));
getWritableDatabase().update("records",v,"id=?",new String[]{String.valueOf(id)});
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Saving the limit of a record failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

/** Records of the app with a screenshot between the two moments (both included). */
public synchronized int countShotsBetween(String pkg,long fromMs,long toMs){
int n=0;

try{
Cursor c=getReadableDatabase().rawQuery(
"SELECT COUNT(*) FROM records WHERE fg_pkg=? AND shot_file IS NOT NULL AND time_ms>=? AND time_ms<=?",
new String[]{pkg,String.valueOf(fromMs),String.valueOf(toMs)});

try{
if(c.moveToFirst()){
n=c.getInt(0);
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Counting the screenshots failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
return n;
}

/** How many records of the app, from sinceMs on, have a screenshot (the per-day limit of the Additional Filterings). */
public synchronized int countShotsSince(String pkg,long sinceMs){
int n=0;

try{
Cursor c=getReadableDatabase().rawQuery(
"SELECT COUNT(*) FROM records WHERE fg_pkg=? AND shot_file IS NOT NULL AND time_ms>=?",
new String[]{pkg,String.valueOf(sinceMs)}
);

try{
if(c.moveToFirst()){
n=c.getInt(0);
}
}finally{
c.close();
}
}catch(Throwable t){
AppLog.w("[WARN] [LastActivity] Counting the screenshots failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}

return n;
}
}
