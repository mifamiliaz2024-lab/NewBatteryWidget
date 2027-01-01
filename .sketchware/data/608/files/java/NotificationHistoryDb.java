package com.mifamiliaz.nbw3;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

/**
 * The Notification History database (private to the app).
 *
 *  history : one row per record (package, app name as captured, title, text, big text,
 *            time posted, notification key, ongoing kind, thumbnail file name)
 *  apps    : one row per app (package, name, small icon), saved the first time the app is seen
 *
 * Every method is safe to call from any thread (they all share one lock). Nothing here writes
 * notification text or picture data to AppLog.
 */
public final class NotificationHistoryDb extends SQLiteOpenHelper{

public static final String DB_NAME="notification_history.db";
public static final String PICTURE_DIR="notification_history_pictures";

public static final int KIND_NORMAL=0;
public static final int KIND_ONGOING_FIRST=1;
public static final int KIND_ONGOING_LATEST=2;

public static final class Record{
public long id=-1;
public String pkg="";
public String appName="";
public String title="";
public String text="";
public String bigText="";
public long posted;
public String key="";
public int kind=KIND_NORMAL;
public String picture=null; // file name only
}

public static final class AppItem{
public String pkg;
public String name;
public int count;
}

public static final class Group{
public String pkg;
public String name;
public int count;
}

private static final Object LOCK=new Object();
private static NotificationHistoryDb instance;
private static long cachedCount=-1;

private final Context appContext;

public static NotificationHistoryDb get(Context context){
synchronized(LOCK){
if(instance==null){
NotificationBackups.recover(context);
instance=new NotificationHistoryDb(context.getApplicationContext());
}
return instance;
}
}

private NotificationHistoryDb(Context context){
super(context,DB_NAME,null,1);
appContext=context;
}

@Override
public void onCreate(SQLiteDatabase db){
db.execSQL(
"CREATE TABLE history("
+"_id INTEGER PRIMARY KEY AUTOINCREMENT,"
+"pkg TEXT NOT NULL,"
+"app_name TEXT,"
+"title TEXT,"
+"body TEXT,"
+"big_text TEXT,"
+"posted INTEGER NOT NULL,"
+"nkey TEXT,"
+"ongoing INTEGER NOT NULL DEFAULT 0,"
+"picture TEXT)"
);

db.execSQL("CREATE TABLE apps(pkg TEXT PRIMARY KEY,name TEXT,icon BLOB)");

db.execSQL("CREATE INDEX idx_history_posted ON history(posted)");
db.execSQL("CREATE INDEX idx_history_pkg ON history(pkg,posted)");
db.execSQL("CREATE INDEX idx_history_key ON history(nkey)");
}

@Override
public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
}

// ===================== Pictures =====================

public File pictureDir(){
File dir=new File(appContext.getFilesDir(),PICTURE_DIR);

if(!dir.exists()){
dir.mkdirs();
}

return dir;
}

public File pictureFile(String name){
return new File(pictureDir(),name);
}

public String newPictureName(){
return "p"+System.currentTimeMillis()+"_"+Integer.toHexString((int)(Math.random()*0x7fffffff))+".webp";
}

public void deletePictureFile(String name){
if(name==null||name.length()==0){
return;
}

try{
// Only plain file names are ever stored, never a path
File file=new File(pictureDir(),new File(name).getName());
file.delete();
}catch(Exception ignored){
}
}

private void deleteAllPictureFiles(){
try{
File[] files=pictureDir().listFiles();

if(files!=null){
for(int i=0;i<files.length;i++){
files[i].delete();
}
}
}catch(Exception ignored){
}
}

// ===================== Row helpers =====================

private static final String COLUMNS="_id,pkg,app_name,title,body,big_text,posted,nkey,ongoing,picture";

private static ContentValues toValues(Record r){
ContentValues v=new ContentValues();
v.put("pkg",r.pkg);
v.put("app_name",r.appName);
v.put("title",r.title);
v.put("body",r.text);
v.put("big_text",r.bigText);
v.put("posted",Long.valueOf(r.posted));
v.put("nkey",r.key);
v.put("ongoing",Integer.valueOf(r.kind));
v.put("picture",r.picture);
return v;
}

private static Record fromCursor(Cursor c){
Record r=new Record();
r.id=c.getLong(0);
r.pkg=nn(c.getString(1));
r.appName=nn(c.getString(2));
r.title=nn(c.getString(3));
r.text=nn(c.getString(4));
r.bigText=nn(c.getString(5));
r.posted=c.getLong(6);
r.key=nn(c.getString(7));
r.kind=c.getInt(8);
r.picture=c.getString(9);
return r;
}

private static String nn(String s){
return s==null?"":s;
}

// ===================== Writing =====================

/** Inserts a record and then deletes the oldest records if the limit is exceeded. Returns the new row id. */
public long insertRecord(Record r,int maxRecords){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
long id=db.insert("history",null,toValues(r));

if(id>=0){
if(cachedCount>=0){
cachedCount++;
}

if(countLocked(db)>maxRecords){
deleteOldestLocked(db,maxRecords);
}

publishCountLocked();
}

return id;
}
}

/** Updates a record in place. Returns the number of rows changed (0 if the row is gone). */
public int updateRecord(long id,Record r){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
String[] arg=new String[]{String.valueOf(id)};
String oldPicture=null;

Cursor c=db.rawQuery("SELECT picture FROM history WHERE _id=?",arg);

try{
if(c.moveToFirst()){
oldPicture=c.getString(0);
}
}finally{
c.close();
}

int changed=db.update("history",toValues(r),"_id=?",arg);

if(changed>0&&oldPicture!=null&&oldPicture.length()>0&&!oldPicture.equals(r.picture)){
deletePictureFile(oldPicture);
}

return changed;
}
}

/** The newest record of this notification key that is not an ongoing one, or null. */
public Record findNormalByKey(String key){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT "+COLUMNS+" FROM history WHERE nkey=? AND ongoing=0 ORDER BY _id DESC LIMIT 1",
new String[]{key}
);

try{
return c.moveToFirst()?fromCursor(c):null;
}finally{
c.close();
}
}
}

/** A normal record of this app with the same title and text posted since the given time, or null. */
public Record findRecentTwin(String pkg,String title,String text,long since){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT "+COLUMNS+" FROM history WHERE pkg=? AND IFNULL(title,'')=? AND IFNULL(body,'')=? AND posted>=? AND ongoing=0 ORDER BY posted DESC,_id DESC LIMIT 1",
new String[]{pkg,title==null?"":title,text==null?"":text,String.valueOf(since)}
);

try{
return c.moveToFirst()?fromCursor(c):null;
}finally{
c.close();
}
}
}

/** The newest record of this app (any kind), or null. */
public Record newestOfApp(String pkg){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT "+COLUMNS+" FROM history WHERE pkg=? ORDER BY posted DESC,_id DESC LIMIT 1",
new String[]{pkg}
);

try{
return c.moveToFirst()?fromCursor(c):null;
}finally{
c.close();
}
}
}

public boolean hasApp(String pkg){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT 1 FROM apps WHERE pkg=?",new String[]{pkg});

try{
return c.moveToFirst();
}finally{
c.close();
}
}
}

public void saveApp(String pkg,String name,byte[] icon){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
ContentValues v=new ContentValues();
v.put("pkg",pkg);
v.put("name",name);
v.put("icon",icon);
db.insertWithOnConflict("apps",null,v,SQLiteDatabase.CONFLICT_IGNORE);
}
}

// ===================== Deleting =====================

private long countLocked(SQLiteDatabase db){
if(cachedCount<0){
Cursor c=db.rawQuery("SELECT COUNT(*) FROM history",null);

try{
cachedCount=c.moveToFirst()?c.getLong(0):0;
}finally{
c.close();
}
}

return cachedCount;
}

/** Deletes everything except the newest "keep" records, with their pictures and unused apps. */
private int deleteOldestLocked(SQLiteDatabase db,int keep){
String older="SELECT _id FROM history ORDER BY posted DESC,_id DESC LIMIT -1 OFFSET "+Math.max(0,keep);

ArrayList<String> pictures=new ArrayList<String>();
Cursor c=db.rawQuery(
"SELECT picture FROM history WHERE picture IS NOT NULL AND picture<>'' AND _id IN ("+older+")",
null
);

try{
while(c.moveToNext()){
pictures.add(c.getString(0));
}
}finally{
c.close();
}

int deleted=0;

db.beginTransaction();

try{
deleted=db.delete("history","_id IN ("+older+")",null);
db.execSQL("DELETE FROM apps WHERE pkg NOT IN (SELECT DISTINCT pkg FROM history)");
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}

for(int i=0;i<pictures.size();i++){
deletePictureFile(pictures.get(i));
}

if(cachedCount>=0){
cachedCount=Math.max(0,cachedCount-deleted);
}

publishCountLocked();

return deleted;
}

/** TRIM: keeps the newest "keep" records. Returns how many were deleted. */
public int trimKeeping(int keep){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
int deleted=deleteOldestLocked(db,keep);

if(deleted>0){
try{
db.execSQL("VACUUM");
}catch(Exception ignored){
}
}

return deleted;
}
}

/** Deletes ONE history record and its saved picture file. Returns true if a record was deleted. */
public boolean deleteRecord(long id){
if(id<0){
return false;
}
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
String picture=null;
Cursor c=db.rawQuery("SELECT picture FROM history WHERE _id=?",new String[]{String.valueOf(id)});
try{
if(c.moveToFirst()){
picture=c.getString(0);
}
}finally{
c.close();
}
int deleted=0;
db.beginTransaction();
try{
deleted=db.delete("history","_id=?",new String[]{String.valueOf(id)});
if(deleted>0){
// An app without any record left does not keep its icon
db.execSQL("DELETE FROM apps WHERE pkg NOT IN (SELECT DISTINCT pkg FROM history)");
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
if(deleted>0){
deletePictureFile(picture);
if(cachedCount>=0){
cachedCount=Math.max(0,cachedCount-deleted);
}
publishCountLocked();
}
return deleted>0;
}
}

/** Deletes the given history records (by id) and their saved picture files in one go, e.g. all the results of a search. Returns how many records were deleted. */
public int deleteRecords(java.util.List<Long> ids){
if(ids==null||ids.isEmpty()){
return 0;
}
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
ArrayList<String> pictures=new ArrayList<String>();
int deleted=0;
db.beginTransaction();
try{
// In chunks, so the SQL statement never gets too long
for(int start=0;start<ids.size();start+=400){
int end=Math.min(ids.size(),start+400);
StringBuilder list=new StringBuilder();
for(int i=start;i<end;i++){
if(i>start){
list.append(',');
}
list.append(ids.get(i).longValue());
}

Cursor c=db.rawQuery("SELECT picture FROM history WHERE _id IN ("+list+") AND picture IS NOT NULL AND picture<>''",null);
try{
while(c.moveToNext()){
pictures.add(c.getString(0));
}
}finally{
c.close();
}

deleted+=db.delete("history","_id IN ("+list+")",null);
}

if(deleted>0){
// An app without any record left does not keep its icon
db.execSQL("DELETE FROM apps WHERE pkg NOT IN (SELECT DISTINCT pkg FROM history)");
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
for(int i=0;i<pictures.size();i++){
deletePictureFile(pictures.get(i));
}
if(cachedCount>=0){
cachedCount=Math.max(0,cachedCount-deleted);
}
publishCountLocked();
return deleted;
}
}

/** Deletes every history record belonging to one app, including its saved picture files. */
public int deleteRecordsForApp(String pkg){
if(pkg==null||pkg.length()==0){
return 0;
}
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
ArrayList<String> pictures=new ArrayList<String>();
Cursor c=db.rawQuery("SELECT picture FROM history WHERE pkg=? AND picture IS NOT NULL AND picture<>''",new String[]{pkg});
try{
while(c.moveToNext()){
pictures.add(c.getString(0));
}
}finally{
c.close();
}
int deleted=0;
db.beginTransaction();
try{
deleted=db.delete("history","pkg=?",new String[]{pkg});
db.delete("apps","pkg=?",new String[]{pkg});
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
for(int i=0;i<pictures.size();i++){
deletePictureFile(pictures.get(i));
}
if(cachedCount>=0){
cachedCount=Math.max(0,cachedCount-deleted);
}
publishCountLocked();
return deleted;
}
}

/** File work on the database file (backup / restore), done by NotificationBackups. */
public interface FileTask{
void run(File dbFile)throws Exception;
}

/** Flushes the write-ahead log into the database file and runs the task while no other thread uses the database. */
public void checkpointAndRun(FileTask task)throws Exception{
synchronized(LOCK){
try{
SQLiteDatabase d=getWritableDatabase();
Cursor c=d.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)",null);
try{
c.moveToFirst();
}finally{
c.close();
}
}catch(Exception ignored){
}
task.run(appContext.getDatabasePath(DB_NAME));
}
}

/** Closes the database, lets the task replace the file, then opens it again and publishes the new record count. */
public void replaceFileAndReopen(FileTask task)throws Exception{
synchronized(LOCK){
try{
close();
}catch(Exception ignored){
}
File f=appContext.getDatabasePath(DB_NAME);
new File(f.getPath()+"-wal").delete();
new File(f.getPath()+"-shm").delete();
new File(f.getPath()+"-journal").delete();
try{
task.run(f);
}finally{
cachedCount=-1;
try{
cachedCount=countLocked(getWritableDatabase());
publishCountLocked();
}catch(Exception ignored){
}
}
}
}

/** CLEAR HISTORY: all records, all thumbnail files and the per-app table. */
public void clearAll(){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

db.beginTransaction();

try{
db.delete("history",null,null);
db.delete("apps",null,null);
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}

cachedCount=0;
publishCountLocked();
deleteAllPictureFiles();

try{
db.execSQL("VACUUM");
}catch(Exception ignored){
}
}
}

// ===================== Reading =====================

public long count(){
synchronized(LOCK){
long total=countLocked(getWritableDatabase());
publishCountLocked();
return total;
}
}

/** Writes the number of records to the Notification History prefs (for the notification line). */
private void publishCountLocked(){
if(cachedCount>=0){
try{
NotificationHistorySettings.setTotalRecords(appContext,cachedCount);
}catch(Exception ignored){
}
}
}

/** Apps that currently have at least one record, sorted by name. */
public ArrayList<AppItem> getAppsWithRecords(){
ArrayList<AppItem> list=new ArrayList<AppItem>();

synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT a.pkg,a.name,(SELECT COUNT(*) FROM history h WHERE h.pkg=a.pkg) FROM apps a WHERE EXISTS (SELECT 1 FROM history h WHERE h.pkg=a.pkg)",
null
);

try{
while(c.moveToNext()){
AppItem item=new AppItem();
item.pkg=c.getString(0);
item.name=nn(c.getString(1));
item.count=c.getInt(2);
list.add(item);
}
}finally{
c.close();
}
}

Collections.sort(list,new Comparator<AppItem>(){
@Override
public int compare(AppItem a,AppItem b){
int r=a.name.compareToIgnoreCase(b.name);
return r!=0?r:a.pkg.compareTo(b.pkg);
}
});

return list;
}

/** The most recent records. pkg may be null (all apps); from/to are a time range, from<0 means any date. */
public ArrayList<Record> query(String pkg,long from,long to,int limit){
return query(pkg,from,to,limit,0L);
}

/** One page of the most recent records: skips the first offset records of the list, then reads limit records. */
public ArrayList<Record> query(String pkg,long from,long to,int limit,long offset){
ArrayList<Record> list=new ArrayList<Record>();
ArrayList<String> args=new ArrayList<String>();
String where=whereClause(pkg,from,to,args);

synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT "+COLUMNS+" FROM history"+where+" ORDER BY posted DESC,_id DESC LIMIT "+Math.max(1,limit)+" OFFSET "+Math.max(0L,offset),
args.toArray(new String[0])
);

try{
while(c.moveToNext()){
list.add(fromCursor(c));
}
}finally{
c.close();
}
}

return list;
}

/** How many records match the app and date filters (used for the number of pages). */
public long countFiltered(String pkg,long from,long to){
ArrayList<String> args=new ArrayList<String>();
String where=whereClause(pkg,from,to,args);

synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT COUNT(*) FROM history"+where,args.toArray(new String[0]));

try{
return c.moveToFirst()?c.getLong(0):0L;
}finally{
c.close();
}
}
}

/** The ids of ALL records that match the app and date filters (not only one page), newest first. Used by SELECT ALL. */
public ArrayList<Long> idsFiltered(String pkg,long from,long to){
ArrayList<Long> ids=new ArrayList<Long>();
ArrayList<String> args=new ArrayList<String>();
String where=whereClause(pkg,from,to,args);

synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT _id FROM history"+where+" ORDER BY posted DESC,_id DESC",args.toArray(new String[0]));

try{
while(c.moveToNext()){
ids.add(Long.valueOf(c.getLong(0)));
}
}finally{
c.close();
}
}

return ids;
}

private static String whereClause(String pkg,long from,long to,ArrayList<String> args){
StringBuilder where=new StringBuilder();

if(pkg!=null){
where.append(" WHERE pkg=?");
args.add(pkg);
}

if(from>=0){
where.append(where.length()==0?" WHERE ":" AND ");
where.append("posted>=? AND posted<?");
args.add(String.valueOf(from));
args.add(String.valueOf(to));
}

return where.toString();
}

/** Case-insensitive search of app name, title, text and big text, within the app and date filters, with no limit on the number of records. Newest first. */
public ArrayList<Record> search(String pkg,long from,long to,String query){
ArrayList<Record> list=new ArrayList<Record>();
ArrayList<String> args=new ArrayList<String>();
StringBuilder where=new StringBuilder();
String needle=query==null?"":query.trim().toLowerCase(java.util.Locale.getDefault());

if(needle.length()==0){
return list;
}

if(pkg!=null){
where.append(" WHERE pkg=?");
args.add(pkg);
}

if(from>=0){
where.append(where.length()==0?" WHERE ":" AND ");
where.append("posted>=? AND posted<?");
args.add(String.valueOf(from));
args.add(String.valueOf(to));
}

synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT "+COLUMNS+" FROM history"+where+" ORDER BY posted DESC,_id DESC",
args.toArray(new String[0])
);

try{
while(c.moveToNext()){
Record r=fromCursor(c);
java.util.Locale loc=java.util.Locale.getDefault();

if(r.appName.toLowerCase(loc).contains(needle)||
r.title.toLowerCase(loc).contains(needle)||
r.text.toLowerCase(loc).contains(needle)||
r.bigText.toLowerCase(loc).contains(needle)){
list.add(r);
}
}
}finally{
c.close();
}
}

return list;
}

public byte[] getAppIcon(String pkg){
synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT icon FROM apps WHERE pkg=?",new String[]{pkg});

try{
return c.moveToFirst()?c.getBlob(0):null;
}finally{
c.close();
}
}
}

// ===================== Report =====================

/** Every app that has records, with its record count, sorted alphabetically by app name. */
public ArrayList<Group> reportGroups(){
ArrayList<Group> list=new ArrayList<Group>();

synchronized(LOCK){
SQLiteDatabase db=getWritableDatabase();

Cursor c=db.rawQuery(
"SELECT h.pkg,COALESCE(a.name,MAX(h.app_name)),COUNT(*) FROM history h "
+"LEFT JOIN apps a ON a.pkg=h.pkg GROUP BY h.pkg",
null
);

try{
while(c.moveToNext()){
Group g=new Group();
g.pkg=c.getString(0);
g.name=nn(c.getString(1));
g.count=c.getInt(2);
list.add(g);
}
}finally{
c.close();
}
}

Collections.sort(list,new Comparator<Group>(){
@Override
public int compare(Group a,Group b){
int r=a.name.compareToIgnoreCase(b.name);
return r!=0?r:a.pkg.compareTo(b.pkg);
}
});

return list;
}

/** Records of one app, newest first. The caller closes the cursor. Columns as in Record order. */
public Cursor openRecordsOfApp(String pkg){
SQLiteDatabase db;

synchronized(LOCK){
db=getWritableDatabase();
}

return db.rawQuery(
"SELECT "+COLUMNS+" FROM history WHERE pkg=? ORDER BY posted DESC,_id DESC",
new String[]{pkg}
);
}

public static Record recordFromCursor(Cursor c){
return fromCursor(c);
}

// ===================== Sizes =====================

public long databaseBytes(){
File db=appContext.getDatabasePath(DB_NAME);
long total=db.length();
String base=db.getPath();

total+=new File(base+"-journal").length();
total+=new File(base+"-wal").length();
total+=new File(base+"-shm").length();

return total;
}

public long picturesBytes(){
long total=0;

try{
File[] files=pictureDir().listFiles();

if(files!=null){
for(int i=0;i<files.length;i++){
total+=files[i].length();
}
}
}catch(Exception ignored){
}

return total;
}

public int pictureCount(){
try{
File[] files=pictureDir().listFiles();
return files==null?0:files.length;
}catch(Exception e){
return 0;
}
}

public static String formatBytes(long bytes){
if(bytes<1024L){
return bytes+" B";
}

double value=bytes;
String[] units=new String[]{"KB","MB","GB","TB"};
int unit=-1;

while(value>=1024d&&unit<units.length-1){
value/=1024d;
unit++;
}

return String.format(java.util.Locale.US,"%.2f %s",Double.valueOf(value),units[unit]);
}
}
