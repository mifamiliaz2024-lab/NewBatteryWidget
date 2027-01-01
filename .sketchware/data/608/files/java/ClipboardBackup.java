package com.mifamiliaz.nbw3;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;

/**
 * Export / import of the whole Clipboard History (entries, Trash, folders, tags, edit history) as one JSON file.
 * Both directions stream, so a large history never has to fit in memory as one object.
 */
public class ClipboardBackup{

public static final String TYPE="nbw3_clipboard_history_backup";
public static final int FORMAT=1;

public static class Result{
public int clips;
public int skipped;
public int folders;
public int tags;
public int versions;
}

private ClipboardBackup(){
}

public static Result export(Context context,OutputStream out)throws Exception{
SQLiteDatabase db=ClipboardDb.get(context).getReadableDatabase();
Result result=new Result();

JsonWriter w=new JsonWriter(new OutputStreamWriter(out,"UTF-8"));
w.beginObject();
w.name("type").value(TYPE);
w.name("version").value((long)FORMAT);
w.name("exported").value(System.currentTimeMillis());

w.name("folders");
w.beginArray();
Cursor c=db.rawQuery("SELECT id,name,is_default FROM folders ORDER BY id",null);
try{
while(c.moveToNext()){
w.beginObject();
w.name("id").value(c.getLong(0));
w.name("name").value(c.getString(1));
w.name("is_default").value(c.getInt(2)==1);
w.endObject();
result.folders++;
}
}finally{
c.close();
}
w.endArray();

w.name("tags");
w.beginArray();
c=db.rawQuery("SELECT id,name FROM tags ORDER BY id",null);
try{
while(c.moveToNext()){
w.beginObject();
w.name("id").value(c.getLong(0));
w.name("name").value(c.getString(1));
w.endObject();
result.tags++;
}
}finally{
c.close();
}
w.endArray();

w.name("clips");
w.beginArray();
c=db.rawQuery("SELECT id,'',captured,edited,folder_id,orig_folder_id,pinned,collected,deleted,deleted_at FROM clips ORDER BY id",null);
try{
while(c.moveToNext()){
long id=c.getLong(0);
w.beginObject();
w.name("id").value(id);
w.name("content").value(ClipboardDb.readText(db,"clips",id));
w.name("captured").value(c.getLong(2));
w.name("edited").value(c.getLong(3));
w.name("folder_id").value(c.getLong(4));
w.name("orig_folder_id").value(c.getLong(5));
w.name("pinned").value(c.getInt(6)==1);
w.name("collected").value(c.getInt(7)==1);
w.name("deleted").value(c.getInt(8)==1);
w.name("deleted_at").value(c.getLong(9));

w.name("tags");
w.beginArray();
Cursor t=db.rawQuery("SELECT tag_id FROM clip_tags WHERE clip_id=?",new String[]{String.valueOf(id)});
try{
while(t.moveToNext()){
w.value(t.getLong(0));
}
}finally{
t.close();
}
w.endArray();

w.name("versions");
w.beginArray();
Cursor v=db.rawQuery("SELECT id,saved_at FROM versions WHERE clip_id=? ORDER BY id ASC",new String[]{String.valueOf(id)});
try{
while(v.moveToNext()){
w.beginObject();
w.name("content").value(ClipboardDb.readText(db,"versions",v.getLong(0)));
w.name("saved_at").value(v.getLong(1));
w.endObject();
}
}finally{
v.close();
}
w.endArray();

w.endObject();
result.clips++;
}
}finally{
c.close();
}
w.endArray();

w.endObject();
w.flush();
return result;
}

private static class ClipData{
String content;
long captured;
long edited;
long folderId=-1;
long origFolderId=-1;
boolean pinned;
boolean collected;
boolean deleted;
long deletedAt;
ArrayList<Long> tags=new ArrayList<Long>();
ArrayList<String> versionContent=new ArrayList<String>();
ArrayList<Long> versionTime=new ArrayList<Long>();
}

/**
 * replace=false: adds what is missing (an entry with the same text and capture time is skipped; folders and tags are matched by name).
 * replace=true: everything is deleted first (the Default folder stays), then the file is loaded.
 * The file is checked completely first, and all changes are one transaction.
 */
public static Result importFrom(Context context,InputStream in,boolean replace)throws Exception{
// A private copy, so the file can be checked first and then read section by section in a fixed order
File copy=File.createTempFile("clip_import",".json",context.getCacheDir());
try{
FileOutputStream out=new FileOutputStream(copy);
try{
byte[] buffer=new byte[16384];
int n;
while((n=in.read(buffer))>0){
out.write(buffer,0,n);
}
}finally{
out.close();
}

validate(copy);
return load(context,copy,replace);
}finally{
copy.delete();
}
}

private static Result load(Context context,File file,boolean replace)throws Exception{
ClipboardDb helper=ClipboardDb.get(context);
SQLiteDatabase db=helper.getWritableDatabase();
Result result=new Result();

HashMap<Long,Long> folderMap=new HashMap<Long,Long>();
HashMap<Long,Long> tagMap=new HashMap<Long,Long>();

db.beginTransaction();
try{
if(replace){
db.execSQL("DELETE FROM versions");
db.execSQL("DELETE FROM clip_tags");
db.execSQL("DELETE FROM clips");
db.execSQL("DELETE FROM tags");
db.execSQL("DELETE FROM folders WHERE is_default=0");
}

JsonReader r=seek(file,"folders");
try{
readFolders(r,db,helper,folderMap,result);
}finally{
r.close();
}

r=seek(file,"tags");
try{
readTags(r,db,tagMap,result);
}finally{
r.close();
}

r=seek(file,"clips");
try{
readClips(r,db,helper,folderMap,tagMap,result);
}finally{
r.close();
}

db.setTransactionSuccessful();
}finally{
db.endTransaction();
}

// The next capture must not be compared with a hash from before the import
ClipboardPrefs.prefs(context).edit().remove(ClipboardPrefs.LAST_HASH).commit();
return result;
}

private static JsonReader open(File file)throws Exception{
return new JsonReader(new InputStreamReader(new FileInputStream(file),"UTF-8"));
}

/** A reader placed at the value of the named top-level section. */
private static JsonReader seek(File file,String section)throws Exception{
JsonReader r=open(file);
r.beginObject();
while(r.hasNext()){
if(section.equals(r.nextName())){
return r;
}
r.skipValue();
}
r.close();
throw new Exception("Backup has no "+section+" section");
}

/** Reads the whole file and throws on anything missing or malformed. Changes nothing. */
private static void validate(File file)throws Exception{
HashSet<String> seen=new HashSet<String>();
JsonReader r=open(file);
try{
r.beginObject();
while(r.hasNext()){
String key=r.nextName();
boolean known=true;

if("type".equals(key)){
require(TYPE.equals(r.nextString()),"Not a Clipboard History backup");
}else if("version".equals(key)){
long version=r.nextLong();
require(version>=1&&version<=FORMAT,"Backup version "+version+" is not supported");
}else if("folders".equals(key)){
checkItems(r,"id:n","name:s");
}else if("tags".equals(key)){
checkItems(r,"id:n","name:s");
}else if("clips".equals(key)){
checkItems(r,"content:s","captured:n","tags:a","versions:v");
}else{
known=false;
r.skipValue();
}

if(known){
require(seen.add(key),"Backup has "+key+" twice");
}
}
r.endObject();
require(r.peek()==JsonToken.END_DOCUMENT,"Backup has extra data at the end");
}finally{
r.close();
}

for(String key:new String[]{"type","version","folders","tags","clips"}){
require(seen.contains(key),"Backup has no "+key+" section");
}
}

/** Checks an array of objects. A field is name:kind (n number, s text, a number list, v versions). */
private static void checkItems(JsonReader r,String... fields)throws Exception{
r.beginArray();
while(r.hasNext()){
HashSet<String> found=new HashSet<String>();
r.beginObject();
while(r.hasNext()){
String name=r.nextName();
char kind=0;

for(String field:fields){
if(field.startsWith(name+":")){
kind=field.charAt(field.length()-1);
found.add(field);
}
}

if(kind=='n'){
r.nextLong();
}else if(kind=='s'){
require(r.peek()==JsonToken.STRING,"Backup has an empty "+name);
r.nextString();
}else if(kind=='a'){
r.beginArray();
while(r.hasNext()){
r.nextLong();
}
r.endArray();
}else if(kind=='v'){
checkItems(r,"content:s","saved_at:n");
}else{
r.skipValue();
}
}
r.endObject();

for(String field:fields){
require(found.contains(field),"Backup item has no "+field.substring(0,field.indexOf(':')));
}
}
r.endArray();
}

private static void require(boolean ok,String message)throws Exception{
if(!ok){
throw new Exception(message);
}
}

private static void readFolders(JsonReader r,SQLiteDatabase db,ClipboardDb helper,HashMap<Long,Long> map,Result result)throws Exception{
r.beginArray();
while(r.hasNext()){
long oldId=-1;
String name=null;
boolean isDefault=false;
r.beginObject();
while(r.hasNext()){
String k=r.nextName();
if("id".equals(k)){
oldId=r.nextLong();
}else if("name".equals(k)){
name=r.nextString();
}else if("is_default".equals(k)){
isDefault=r.nextBoolean();
}else{
r.skipValue();
}
}
r.endObject();

long local;
if(isDefault){
local=helper.defaultFolderId();
}else{
local=findByName(db,"folders",name);
if(local<0&&name!=null&&name.trim().length()>0){
ContentValues v=new ContentValues();
v.put("name",name.trim());
v.put("is_default",0);
local=db.insertOrThrow("folders",null,v);
result.folders++;
}
}
if(local>0){
map.put(Long.valueOf(oldId),Long.valueOf(local));
}
}
r.endArray();
}

private static void readTags(JsonReader r,SQLiteDatabase db,HashMap<Long,Long> map,Result result)throws Exception{
r.beginArray();
while(r.hasNext()){
long oldId=-1;
String name=null;
r.beginObject();
while(r.hasNext()){
String k=r.nextName();
if("id".equals(k)){
oldId=r.nextLong();
}else if("name".equals(k)){
name=r.nextString();
}else{
r.skipValue();
}
}
r.endObject();

long local=findByName(db,"tags",name);
if(local<0&&name!=null&&name.trim().length()>0){
ContentValues v=new ContentValues();
v.put("name",name.trim());
local=db.insertOrThrow("tags",null,v);
result.tags++;
}
if(local>0){
map.put(Long.valueOf(oldId),Long.valueOf(local));
}
}
r.endArray();
}

private static long findByName(SQLiteDatabase db,String table,String name){
if(name==null){
return -1;
}
Cursor c=db.rawQuery("SELECT id FROM "+table+" WHERE name=?",new String[]{name.trim()});
try{
if(c.moveToFirst()){
return c.getLong(0);
}
}finally{
c.close();
}
return -1;
}

private static void readClips(JsonReader r,SQLiteDatabase db,ClipboardDb helper,HashMap<Long,Long> folderMap,HashMap<Long,Long> tagMap,Result result)throws Exception{
long defaultFolder=helper.defaultFolderId();

// The capture times that are already in the history. An entry whose capture time is not among them cannot be a duplicate,
// so the slow text comparison is only done for the few that match (a big import stays fast)
HashSet<Long> knownCaptured=new HashSet<Long>();
Cursor known=db.rawQuery("SELECT captured FROM clips",null);
try{
while(known.moveToNext()){
knownCaptured.add(Long.valueOf(known.getLong(0)));
}
}finally{
known.close();
}

r.beginArray();
while(r.hasNext()){
ClipData d=new ClipData();
r.beginObject();
while(r.hasNext()){
String k=r.nextName();
if(r.peek()==JsonToken.NULL){
r.skipValue();
continue;
}
if("content".equals(k)){
d.content=r.nextString();
}else if("captured".equals(k)){
d.captured=r.nextLong();
}else if("edited".equals(k)){
d.edited=r.nextLong();
}else if("folder_id".equals(k)){
d.folderId=r.nextLong();
}else if("orig_folder_id".equals(k)){
d.origFolderId=r.nextLong();
}else if("pinned".equals(k)){
d.pinned=r.nextBoolean();
}else if("collected".equals(k)){
d.collected=r.nextBoolean();
}else if("deleted".equals(k)){
d.deleted=r.nextBoolean();
}else if("deleted_at".equals(k)){
d.deletedAt=r.nextLong();
}else if("tags".equals(k)){
r.beginArray();
while(r.hasNext()){
d.tags.add(Long.valueOf(r.nextLong()));
}
r.endArray();
}else if("versions".equals(k)){
r.beginArray();
while(r.hasNext()){
String vc=null;
long vt=0;
r.beginObject();
while(r.hasNext()){
String vk=r.nextName();
if("content".equals(vk)&&r.peek()!=JsonToken.NULL){
vc=r.nextString();
}else if("saved_at".equals(vk)){
vt=r.nextLong();
}else{
r.skipValue();
}
}
r.endObject();
if(vc!=null){
d.versionContent.add(vc);
d.versionTime.add(Long.valueOf(vt));
}
}
r.endArray();
}else{
r.skipValue();
}
}
r.endObject();

if(d.content==null||d.content.length()==0){
continue;
}

boolean exists=false;

if(knownCaptured.contains(Long.valueOf(d.captured))){
Cursor dup=db.rawQuery("SELECT 1 FROM clips WHERE content=? AND captured=? LIMIT 1",new String[]{d.content,String.valueOf(d.captured)});
try{
exists=dup.moveToFirst();
}finally{
dup.close();
}
}

if(exists){
result.skipped++;
continue;
}

Long folder=folderMap.get(Long.valueOf(d.folderId));
long folderId=folder==null?defaultFolder:folder.longValue();
Long orig=folderMap.get(Long.valueOf(d.origFolderId));
long origId=orig==null?folderId:orig.longValue();

ContentValues v=new ContentValues();
v.put("content",d.content);
v.put("captured",d.captured>0?d.captured:System.currentTimeMillis());
v.put("edited",d.edited);
v.put("folder_id",folderId);
v.put("orig_folder_id",origId);
v.put("pinned",d.pinned?1:0);
v.put("collected",d.collected?1:0);
v.put("deleted",d.deleted?1:0);
v.put("deleted_at",d.deleted?(d.deletedAt>0?d.deletedAt:System.currentTimeMillis()):0);
long newId=db.insertOrThrow("clips",null,v);
result.clips++;
knownCaptured.add(v.getAsLong("captured"));

HashSet<Long> linked=new HashSet<Long>();
for(int i=0;i<d.tags.size();i++){
Long t=tagMap.get(d.tags.get(i));
if(t!=null&&linked.add(t)){
ContentValues tv=new ContentValues();
tv.put("clip_id",newId);
tv.put("tag_id",t.longValue());
db.insertOrThrow("clip_tags",null,tv);
}
}

// Only the newest versions are kept (same limit as in the editor)
int first=Math.max(0,d.versionContent.size()-ClipboardDb.MAX_VERSIONS);
for(int i=first;i<d.versionContent.size();i++){
ContentValues vv=new ContentValues();
vv.put("clip_id",newId);
vv.put("content",d.versionContent.get(i));
vv.put("saved_at",d.versionTime.get(i).longValue());
db.insertOrThrow("versions",null,vv);
result.versions++;
}
}
r.endArray();
}

}
