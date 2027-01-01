package com.mifamiliaz.nbw3;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Zipped backup copies of the Notification History database.
 *
 * A copy (database and picture thumbnails) is made (always on a background thread of the caller) right before a notification is deleted, the history is
 * cleared or trimmed, or a backup is restored. The newest MAX_BACKUPS copies are kept. Each file is named
 * NHyyyyMMddHHmmssSSS.zip, so the names sort by time. A copy is skipped when the database did not change since the
 * newest copy was made.
 */
public final class NotificationBackups{

public static final int MAX_BACKUPS=10;

private static final String DIR="db_backups";
private static final String PREFIX="NH";
private static final String PICTURES="pictures/";
private static final Object LOCK=new Object();

public static final class Item{
public File file;
public String label;
public long size;
}

private NotificationBackups(){
}

private static File dir(Context context){
File d=new File(context.getApplicationContext().getFilesDir(),DIR);

if(!d.exists()){
d.mkdirs();
}

return d;
}

private static boolean isBackupName(String name){
return name.matches("NH[0-9]{17}\\.zip");
}

/** Newest first. */
public static ArrayList<Item> list(Context context){
ArrayList<Item> items=new ArrayList<Item>();
File[] files=dir(context).listFiles();

if(files!=null){
for(File f:files){
if(f.isFile()&&isBackupName(f.getName())){
Item item=new Item();
item.file=f;
item.label=f.getName().substring(0,f.getName().length()-4);
item.size=f.length();
items.add(item);
}
}
}

Collections.sort(items,new Comparator<Item>(){
@Override
public int compare(Item a,Item b){
return b.label.compareTo(a.label);
}
});

return items;
}

private static String newLabel(File dir){
SimpleDateFormat format=new SimpleDateFormat("yyyyMMddHHmmssSSS",Locale.US);
long time=System.currentTimeMillis();
String label=PREFIX+format.format(new Date(time));

while(new File(dir,label+".zip").exists()){
time++;
label=PREFIX+format.format(new Date(time));
}

return label;
}

/**
 * Makes a backup now. Blocks until it is done, so call it on a background thread.
 * Returns the label, or null when nothing was made (database unchanged since the newest copy, or an error).
 */
public static String create(Context context,String reason){
synchronized(LOCK){
try{
return make(context.getApplicationContext(),reason,null);
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Backup failed: "+t.getClass().getSimpleName()+"...");
return null;
}
}
}

/** Returns null when no new copy was needed, throws when it failed. keep is never pruned. */
private static String make(final Context app,String reason,File keep)throws Exception{
NotificationHistoryService.flushNow(2000);

final File dir=dir(app);
final String label=newLabel(dir);
final File tmp=new File(dir,label+".tmp");
final File out=new File(dir,label+".zip");
final boolean[] skipped=new boolean[]{false};

try{
NotificationHistoryDb.get(app).checkpointAndRun(new NotificationHistoryDb.FileTask(){
@Override
public void run(File dbFile)throws Exception{
if(!dbFile.exists()){
skipped[0]=true;
return;
}

ArrayList<Item> existing=list(app);

if(!existing.isEmpty()&&existing.get(0).file.lastModified()>=dbFile.lastModified()){
skipped[0]=true;
return;
}

ZipOutputStream zip=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)));

try{
zip.putNextEntry(new ZipEntry(NotificationHistoryDb.DB_NAME));
copy(new FileInputStream(dbFile),zip,false);
zip.closeEntry();

// The picture thumbnails go in too (already compressed images, so they are stored as they are)
File[] pictures=NotificationHistoryDb.get(app).pictureDir().listFiles();

if(pictures!=null){
for(File picture:pictures){
if(!picture.isFile()){
continue;
}

ZipEntry entry=new ZipEntry(PICTURES+picture.getName());
zip.putNextEntry(entry);
copy(new FileInputStream(picture),zip,false);
zip.closeEntry();
}
}
}finally{
zip.close();
}
}
});

}catch(Exception e){
tmp.delete();
throw e;
}

if(skipped[0]){
tmp.delete();
return null;
}

if(!tmp.renameTo(out)){
tmp.delete();
throw new IOException("backup rename");
}

prune(app,keep);
AppLog.w("[INFO] [NotificationHistory] Backup "+label+" made ("+reason+")...");
return label;
}

private static void prune(Context context,File keep){
ArrayList<Item> items=list(context);

for(int i=MAX_BACKUPS;i<items.size();i++){
if(keep==null||!keep.equals(items.get(i).file)){
items.get(i).file.delete();
}
}
}

/** Replaces the current database with the one in the backup. The current state is backed up first. Background thread only. */
public static boolean restore(Context context,final File zipFile){
synchronized(LOCK){
final Context app=context.getApplicationContext();
File tmp=null;
final File staging=new File(dir(app),"restore_pictures");

try{
// Throws when the safety copy cannot be made, so nothing is touched then
make(app,"before restore",zipFile);
deleteTree(staging);
if(!staging.mkdirs()){
throw new IOException("staging");
}

// Unpack and check the copy first, so a bad file never touches the live database
tmp=new File(dir(app),"restore.tmp");
tmp.delete();
boolean found=false;
ZipInputStream zin=new ZipInputStream(new BufferedInputStream(new FileInputStream(zipFile)));

try{
ZipEntry entry;

while((entry=zin.getNextEntry())!=null){
String name=entry.getName();

if(NotificationHistoryDb.DB_NAME.equals(name)){
copyEntry(zin,new FileOutputStream(tmp));
found=true;
}else if(name.startsWith(PICTURES)&&!entry.isDirectory()){
// Only the plain file name is used, never a path from the zip
String plain=new File(name).getName();

if(plain.length()>0){
copyEntry(zin,new FileOutputStream(new File(staging,plain)));
}
}
}
}finally{
zin.close();
}

if(!found){
tmp.delete();
deleteTree(staging);
return false;
}

SQLiteDatabase check=null;

try{
check=SQLiteDatabase.openDatabase(tmp.getPath(),null,SQLiteDatabase.OPEN_READONLY);
verify(check);
}finally{
if(check!=null){
check.close();
}
}

NotificationHistoryService.dropAllOngoing(2000);

final File ready=tmp;

NotificationHistoryDb.get(app).replaceFileAndReopen(new NotificationHistoryDb.FileTask(){
@Override
public void run(File dbFile)throws Exception{
swap(app,dbFile,ready,staging);
}
});

deleteTree(staging);

AppLog.w("[INFO] [NotificationHistory] Backup restored: "+zipFile.getName()+"...");
return true;
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Restore failed: "+t.getClass().getSimpleName()+"...");

if(tmp!=null){
tmp.delete();
}

deleteTree(staging);
return false;
}
}
}

private static void verify(SQLiteDatabase db)throws IOException{
if(db.getVersion()!=1){
throw new IOException("database version");
}

Cursor c=db.rawQuery("PRAGMA quick_check",null);

try{
if(!c.moveToFirst()||!"ok".equalsIgnoreCase(c.getString(0))){
throw new IOException("database damaged");
}
}finally{
c.close();
}

db.rawQuery("SELECT _id,pkg,app_name,title,body,big_text,posted,nkey,ongoing,picture FROM history LIMIT 1",null).close();
db.rawQuery("SELECT pkg,name,icon FROM apps LIMIT 1",null).close();
}

private static File marker(Context app){
return new File(dir(app),"restore.journal");
}

private static File old(File f){
return new File(f.getPath()+".old");
}

private static void move(File from,File to)throws IOException{
if(!from.renameTo(to)){
throw new IOException("rename "+from.getName());
}
}

/** Moves the current data aside, moves the new data in; any failure puts the old data back. Database must be closed. */
private static void swap(Context app,File dbFile,File ready,File staging)throws Exception{
File pictures=NotificationHistoryDb.get(app).pictureDir();
recover(app);

if(old(dbFile).exists()||old(pictures).exists()||marker(app).exists()){
throw new IOException("earlier restore not cleaned up");
}

// While this file exists, the .old copies are the real data
if(!marker(app).createNewFile()){
throw new IOException("marker");
}

try{
if(dbFile.exists()){
move(dbFile,old(dbFile));
}

move(pictures,old(pictures));
move(staging,pictures);
move(ready,dbFile);

SQLiteDatabase check=SQLiteDatabase.openDatabase(dbFile.getPath(),null,SQLiteDatabase.OPEN_READWRITE);

try{
verify(check);
}finally{
check.close();
}

if(!marker(app).delete()){
throw new IOException("marker delete");
}
}finally{
// Rolls back when the marker is still there, otherwise removes the .old copies
recover(app);
}
}

/** Finishes or undoes a restore, also one cut off by the app being killed. Call only while the database is closed. */
static void recover(Context context){
Context app=context.getApplicationContext();
File db=app.getDatabasePath(NotificationHistoryDb.DB_NAME);
File pictures=new File(app.getFilesDir(),NotificationHistoryDb.PICTURE_DIR);
File marker=marker(app);

if(!marker.exists()){
old(db).delete();
deleteTree(old(pictures));
return;
}

boolean ok=true;

if(old(db).exists()){
new File(db.getPath()+"-wal").delete();
new File(db.getPath()+"-shm").delete();
new File(db.getPath()+"-journal").delete();
db.delete();
ok=old(db).renameTo(db);
}

if(old(pictures).exists()){
deleteTree(pictures);
ok=old(pictures).renameTo(pictures)&&ok;
}

if(ok){
marker.delete();
}

AppLog.w("[WARN] [NotificationHistory] Unfinished restore rolled back"+(ok?"":" (incomplete)")+"...");
}

private static void deleteTree(File f){
File[] children=f.listFiles();

if(children!=null){
for(File c:children){
deleteTree(c);
}
}

f.delete();
}

/** Copies a backup to the place the user picked (Export). */
public static boolean exportTo(Context context,File zipFile,android.net.Uri uri){
try{
OutputStream out=context.getContentResolver().openOutputStream(uri);

if(out==null){
return false;
}

copy(new FileInputStream(zipFile),out,true);
return true;
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Backup export failed: "+t.getClass().getSimpleName()+"...");
return false;
}
}

/** Copies one zip entry: the output is closed, the zip stream stays open for the next entry. */
private static void copyEntry(InputStream in,OutputStream out)throws java.io.IOException{
try{
byte[] buffer=new byte[16384];
int n;

while((n=in.read(buffer))>0){
out.write(buffer,0,n);
}

out.flush();
}finally{
out.close();
}
}

/** Copies everything from in to out. Closes the input always; closes the output only when closeOut is true. */
private static void copy(InputStream in,OutputStream out,boolean closeOut)throws java.io.IOException{
try{
byte[] buffer=new byte[16384];
int n;

while((n=in.read(buffer))>0){
out.write(buffer,0,n);
}

out.flush();
}finally{
try{
in.close();
}catch(Exception ignored){
}

if(closeOut){
try{
out.close();
}catch(Exception ignored){
}
}
}
}

}
