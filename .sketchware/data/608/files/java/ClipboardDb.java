package com.mifamiliaz.nbw3;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/**
 * Local database of the Clipboard History feature (clipboard_history.db).
 * Tables: clips, versions (max 5 previous versions per clip), folders, tags, clip_tags.
 * Clip ids are stable (AUTOINCREMENT). Deleted clips stay in clips with deleted=1 until the Trash purges them.
 */
public class ClipboardDb extends SQLiteOpenHelper{

public static final String NAME="clipboard_history.db";
public static final int VERSION=1;
public static final int MAX_VERSIONS=5;

public static final int SORT_NEWEST=0;
public static final int SORT_OLDEST=1;
public static final int SORT_ALPHA=2;

/** Called on the UI thread after a clip was captured in the background. */
public interface ChangeListener{
void onClipboardChanged();
}

public static class Clip{
public long id;
public String content;      // only set by getClip(); the list queries fill preview and length instead
public String preview;
public int length;
public long bytes;           // size of the text as it is stored (UTF-8); only filled by the list queries
public long captured;
public long edited;
public long folderId;
public long origFolderId;
public boolean pinned;
public boolean collected;
public boolean deleted;
public long deletedAt;
public String tagNames;
public String folderName;
}

public static class Folder{
public long id;
public String name;
public boolean isDefault;
public int count;
}

public static class Tag{
public long id;
public String name;
public int count;
}

public static class Version{
public long id;
public long clipId;
public String content;
public long savedAt;
}

private static ClipboardDb instance;
private static volatile ChangeListener changeListener;

public static synchronized ClipboardDb get(Context context){
if(instance==null){
instance=new ClipboardDb(context.getApplicationContext());
}
return instance;
}

public static void setChangeListener(ChangeListener listener){
changeListener=listener;
}

public static ChangeListener getChangeListener(){
return changeListener;
}

private final Context appContext;

private ClipboardDb(Context context){
super(context,NAME,null,VERSION);
appContext=context;
}

@Override
public void onCreate(SQLiteDatabase db){
db.execSQL("CREATE TABLE folders(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL UNIQUE,is_default INTEGER NOT NULL DEFAULT 0)");
db.execSQL("CREATE TABLE tags(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL UNIQUE)");
db.execSQL("CREATE TABLE clips(id INTEGER PRIMARY KEY AUTOINCREMENT,content TEXT NOT NULL,captured INTEGER NOT NULL,edited INTEGER NOT NULL DEFAULT 0,folder_id INTEGER NOT NULL,orig_folder_id INTEGER NOT NULL DEFAULT 0,pinned INTEGER NOT NULL DEFAULT 0,collected INTEGER NOT NULL DEFAULT 0,deleted INTEGER NOT NULL DEFAULT 0,deleted_at INTEGER NOT NULL DEFAULT 0)");
db.execSQL("CREATE TABLE versions(id INTEGER PRIMARY KEY AUTOINCREMENT,clip_id INTEGER NOT NULL,content TEXT NOT NULL,saved_at INTEGER NOT NULL)");
db.execSQL("CREATE TABLE clip_tags(clip_id INTEGER NOT NULL,tag_id INTEGER NOT NULL,PRIMARY KEY(clip_id,tag_id))");
db.execSQL("CREATE INDEX idx_clips_deleted ON clips(deleted,captured)");
db.execSQL("CREATE INDEX idx_versions_clip ON versions(clip_id)");

ContentValues v=new ContentValues();
v.put("name","Default");
v.put("is_default",1);
db.insert("folders",null,v);
}

@Override
public void onUpgrade(SQLiteDatabase db,int oldVersion,int newVersion){
}

@Override
public void onOpen(SQLiteDatabase db){
super.onOpen(db);
// The Default folder always exists
Cursor c=db.rawQuery("SELECT id FROM folders WHERE is_default=1 LIMIT 1",null);
boolean found=c.moveToFirst();
c.close();
if(!found){
ContentValues v=new ContentValues();
v.put("name","Default");
v.put("is_default",1);
if(db.insert("folders",null,v)<0){
db.execSQL("UPDATE folders SET is_default=1 WHERE name='Default'");
}
}
}

// ------------------------------------------------------------------ folders

public long defaultFolderId(){
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT id FROM folders WHERE is_default=1 LIMIT 1",null);
try{
if(c.moveToFirst()){
return c.getLong(0);
}
}finally{
c.close();
}
return 1;
}

/** The folder new captures go to (the chosen one in Settings, or Default). */
public long captureFolderId(){
long chosen=ClipboardPrefs.getInt(appContext,ClipboardPrefs.DEFAULT_FOLDER_ID);
if(chosen>0&&folderExists(chosen)){
return chosen;
}
return defaultFolderId();
}

public boolean folderExists(long id){
Cursor c=getReadableDatabase().rawQuery("SELECT 1 FROM folders WHERE id=?",new String[]{String.valueOf(id)});
try{
return c.moveToFirst();
}finally{
c.close();
}
}

public List<Folder> listFolders(){
ArrayList<Folder> out=new ArrayList<Folder>();
Cursor c=getReadableDatabase().rawQuery(
"SELECT f.id,f.name,f.is_default,(SELECT COUNT(*) FROM clips WHERE folder_id=f.id AND deleted=0) FROM folders f ORDER BY f.is_default DESC,f.name COLLATE NOCASE",null);
try{
while(c.moveToNext()){
Folder f=new Folder();
f.id=c.getLong(0);
f.name=c.getString(1);
f.isDefault=c.getInt(2)==1;
f.count=c.getInt(3);
out.add(f);
}
}finally{
c.close();
}
return out;
}

public String folderName(long id){
Cursor c=getReadableDatabase().rawQuery("SELECT name FROM folders WHERE id=?",new String[]{String.valueOf(id)});
try{
if(c.moveToFirst()){
return c.getString(0);
}
}finally{
c.close();
}
return "Default";
}

/** Returns the new id, or -1 when the name is empty or already used. */
public long createFolder(String name){
name=name==null?"":name.trim();
if(name.length()==0){
return -1;
}
ContentValues v=new ContentValues();
v.put("name",name);
v.put("is_default",0);
try{
return getWritableDatabase().insertOrThrow("folders",null,v);
}catch(Exception e){
return -1;
}
}

public boolean renameFolder(long id,String name){
name=name==null?"":name.trim();
if(name.length()==0){
return false;
}
ContentValues v=new ContentValues();
v.put("name",name);
try{
return getWritableDatabase().update("folders",v,"id=? AND is_default=0",new String[]{String.valueOf(id)})>0;
}catch(Exception e){
return false;
}
}

/** The Default folder cannot be deleted. Its entries (also the ones in the Trash) move to Default. */
public boolean deleteFolder(long id){
SQLiteDatabase db=getWritableDatabase();
long def=defaultFolderId();
if(id==def){
return false;
}
db.beginTransaction();
try{
String[] args=new String[]{String.valueOf(def),String.valueOf(id)};
db.execSQL("UPDATE clips SET folder_id=? WHERE folder_id=?",args);
db.execSQL("UPDATE clips SET orig_folder_id=? WHERE orig_folder_id=?",args);
int n=db.delete("folders","id=? AND is_default=0",new String[]{String.valueOf(id)});
db.setTransactionSuccessful();
return n>0;
}finally{
db.endTransaction();
}
}

// ------------------------------------------------------------------ tags

public List<Tag> listTags(){
ArrayList<Tag> out=new ArrayList<Tag>();
Cursor c=getReadableDatabase().rawQuery(
"SELECT t.id,t.name,(SELECT COUNT(*) FROM clip_tags ct JOIN clips cl ON cl.id=ct.clip_id WHERE ct.tag_id=t.id AND cl.deleted=0) FROM tags t ORDER BY t.name COLLATE NOCASE",null);
try{
while(c.moveToNext()){
Tag t=new Tag();
t.id=c.getLong(0);
t.name=c.getString(1);
t.count=c.getInt(2);
out.add(t);
}
}finally{
c.close();
}
return out;
}

public long createTag(String name){
name=name==null?"":name.trim();
if(name.length()==0){
return -1;
}
ContentValues v=new ContentValues();
v.put("name",name);
try{
return getWritableDatabase().insertOrThrow("tags",null,v);
}catch(Exception e){
return -1;
}
}

public boolean renameTag(long id,String name){
name=name==null?"":name.trim();
if(name.length()==0){
return false;
}
ContentValues v=new ContentValues();
v.put("name",name);
try{
return getWritableDatabase().update("tags",v,"id=?",new String[]{String.valueOf(id)})>0;
}catch(Exception e){
return false;
}
}

public void deleteTag(long id){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
db.delete("clip_tags","tag_id=?",new String[]{String.valueOf(id)});
db.delete("tags","id=?",new String[]{String.valueOf(id)});
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

public List<Long> tagIdsOf(long clipId){
ArrayList<Long> out=new ArrayList<Long>();
Cursor c=getReadableDatabase().rawQuery("SELECT tag_id FROM clip_tags WHERE clip_id=?",new String[]{String.valueOf(clipId)});
try{
while(c.moveToNext()){
out.add(Long.valueOf(c.getLong(0)));
}
}finally{
c.close();
}
return out;
}

/** Replaces the tags of one clip. */
public void setTags(long clipId,List<Long> tagIds){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
db.delete("clip_tags","clip_id=?",new String[]{String.valueOf(clipId)});
for(int i=0;i<tagIds.size();i++){
ContentValues v=new ContentValues();
v.put("clip_id",clipId);
v.put("tag_id",tagIds.get(i).longValue());
db.insertWithOnConflict("clip_tags",null,v,SQLiteDatabase.CONFLICT_IGNORE);
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

/** Adds (add=true) or removes one tag on several clips. */
public void tagClips(List<Long> clipIds,long tagId,boolean add){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
for(int i=0;i<clipIds.size();i++){
if(add){
ContentValues v=new ContentValues();
v.put("clip_id",clipIds.get(i).longValue());
v.put("tag_id",tagId);
db.insertWithOnConflict("clip_tags",null,v,SQLiteDatabase.CONFLICT_IGNORE);
}else{
db.delete("clip_tags","clip_id=? AND tag_id=?",new String[]{String.valueOf(clipIds.get(i)),String.valueOf(tagId)});
}
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

// ------------------------------------------------------------------ clips

private static String escapeLike(String s){
return s.replace("\\","\\\\").replace("%","\\%").replace("_","\\_");
}

/**
 * Lists clips (preview only). folderId and tagId: -1 = any. query: null or empty = all.
 */
public List<Clip> listClips(boolean trash,long folderId,long tagId,boolean pinnedOnly,boolean collectedOnly,String query,int sort,boolean pinnedFirst){
return listClips(trash,folderId,tagId,pinnedOnly,collectedOnly,false,query,sort,pinnedFirst);
}

/** editedOnly: only entries whose text was edited (the Edited category of the Folders list). */
public List<Clip> listClips(boolean trash,long folderId,long tagId,boolean pinnedOnly,boolean collectedOnly,boolean editedOnly,String query,int sort,boolean pinnedFirst){
ArrayList<Clip> out=new ArrayList<Clip>();
StringBuilder sql=new StringBuilder();
ArrayList<String> args=new ArrayList<String>();

sql.append("SELECT c.id,substr(c.content,1,700),length(c.content),c.captured,c.edited,c.folder_id,c.orig_folder_id,c.pinned,c.collected,c.deleted,c.deleted_at,");
sql.append("(SELECT GROUP_CONCAT(t.name,', ') FROM clip_tags ct JOIN tags t ON t.id=ct.tag_id WHERE ct.clip_id=c.id),");
sql.append("(SELECT name FROM folders WHERE id=c.folder_id),length(CAST(c.content AS BLOB)) FROM clips c WHERE c.deleted=");
sql.append(trash?"1":"0");

if(folderId>0){
sql.append(" AND c.folder_id=?");
args.add(String.valueOf(folderId));
}
if(tagId>0){
sql.append(" AND c.id IN(SELECT clip_id FROM clip_tags WHERE tag_id=?)");
args.add(String.valueOf(tagId));
}
if(pinnedOnly){
sql.append(" AND c.pinned=1");
}
if(collectedOnly){
sql.append(" AND c.collected=1");
}
if(editedOnly){
sql.append(" AND c.edited>0");
}
if(query!=null&&query.trim().length()>0){
sql.append(" AND (c.content LIKE ? ESCAPE '\\' OR c.id IN(SELECT ct.clip_id FROM clip_tags ct JOIN tags t ON t.id=ct.tag_id WHERE t.name LIKE ? ESCAPE '\\'))");
String like="%"+escapeLike(query.trim())+"%";
args.add(like);
args.add(like);
}

sql.append(" ORDER BY ");
if(trash){
sql.append("c.deleted_at DESC,c.id DESC");
}else{
if(pinnedFirst){
sql.append("c.pinned DESC,");
}
if(sort==SORT_OLDEST){
sql.append("c.captured ASC,c.id ASC");
}else if(sort==SORT_ALPHA){
sql.append("c.content COLLATE NOCASE ASC,c.id ASC");
}else{
sql.append("c.captured DESC,c.id DESC");
}
}

Cursor c=getReadableDatabase().rawQuery(sql.toString(),args.toArray(new String[args.size()]));
try{
while(c.moveToNext()){
Clip k=new Clip();
k.id=c.getLong(0);
k.preview=c.getString(1);
k.length=c.getInt(2);
k.captured=c.getLong(3);
k.edited=c.getLong(4);
k.folderId=c.getLong(5);
k.origFolderId=c.getLong(6);
k.pinned=c.getInt(7)==1;
k.collected=c.getInt(8)==1;
k.deleted=c.getInt(9)==1;
k.deletedAt=c.getLong(10);
k.tagNames=c.getString(11);
k.folderName=c.getString(12);
k.bytes=c.getLong(13);
out.add(k);
}
}finally{
c.close();
}
return out;
}

// A row with a very long text does not fit the 2 MB window of a cursor (Android throws "Row too big to fit into CursorWindow").
// So the full text of an entry or of a version is read in pieces of this many characters (up to 4 bytes each = 1.2 MB at most).
private static final int READ_CHUNK=300000;

/** The whole text of one row of the table (clips or versions), read piece by piece. Safe for texts of any length. */
public static String readText(SQLiteDatabase db,String table,long id){
Cursor c=db.rawQuery("SELECT length(content) FROM "+table+" WHERE id=?",new String[]{String.valueOf(id)});
int length;

try{
if(!c.moveToFirst()){
return null;
}

length=c.getInt(0);
}finally{
c.close();
}

if(length<=0){
return "";
}

StringBuilder sb=new StringBuilder(length);

for(int pos=1;pos<=length;pos+=READ_CHUNK){
Cursor part=db.rawQuery("SELECT substr(content,"+pos+","+READ_CHUNK+") FROM "+table+" WHERE id=?",new String[]{String.valueOf(id)});

try{
if(part.moveToFirst()&&part.getString(0)!=null){
sb.append(part.getString(0));
}
}finally{
part.close();
}
}

return sb.toString();
}

public Clip getClip(long id){
Cursor c=getReadableDatabase().rawQuery(
"SELECT id,'',length(content),captured,edited,folder_id,orig_folder_id,pinned,collected,deleted,deleted_at FROM clips WHERE id=?",new String[]{String.valueOf(id)});
try{
if(c.moveToFirst()){
Clip k=new Clip();
k.id=c.getLong(0);
k.content=readText(getReadableDatabase(),"clips",k.id);
k.preview=k.content;
k.length=c.getInt(2);
k.captured=c.getLong(3);
k.edited=c.getLong(4);
k.folderId=c.getLong(5);
k.origFolderId=c.getLong(6);
k.pinned=c.getInt(7)==1;
k.collected=c.getInt(8)==1;
k.deleted=c.getInt(9)==1;
k.deletedAt=c.getLong(10);
return k;
}
}finally{
c.close();
}
return null;
}

/** Full text of several clips, joined by a blank line (bulk copy and share). Newest last stays in list order given. */
public String joinedContent(List<Long> ids){
StringBuilder sb=new StringBuilder();
for(int i=0;i<ids.size();i++){
Clip k=getClip(ids.get(i).longValue());
if(k==null||k.content==null){
continue;
}
if(sb.length()>0){
sb.append("\n\n");
}
sb.append(k.content);
}
return sb.toString();
}

/** How many entries (not in the Trash) were edited. */
public int countEdited(){
Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM clips WHERE deleted=0 AND edited>0",null);
try{
c.moveToFirst();
return c.getInt(0);
}finally{
c.close();
}
}

/** How many entries (not in the Trash) are in the Favorites. */
public int countFavorites(){
Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM clips WHERE deleted=0 AND collected=1",null);
try{
c.moveToFirst();
return c.getInt(0);
}finally{
c.close();
}
}

public int countClips(boolean trash){
Cursor c=getReadableDatabase().rawQuery("SELECT COUNT(*) FROM clips WHERE deleted="+(trash?"1":"0"),null);
try{
c.moveToFirst();
return c.getInt(0);
}finally{
c.close();
}
}

/** Adds a clip by hand (floating pencil button). Returns its id. */
public long addManual(String content,long folderId){
if(content==null||content.length()==0){
return -1;
}
long target=(folderId>0&&folderExists(folderId))?folderId:captureFolderId();
long id=insertClip(content,target);
enforceMaxHistory();
return id;
}

private long insertClip(String content,long folderId){
ContentValues v=new ContentValues();
v.put("content",content);
v.put("captured",System.currentTimeMillis());
v.put("edited",0);
v.put("folder_id",folderId);
v.put("orig_folder_id",folderId);
return getWritableDatabase().insert("clips",null,v);
}

/**
 * Stores captured clipboard text according to the preferences.
 * Returns true when something was added or moved to the top.
 */
public boolean addCaptured(String text){
if(text==null){
return false;
}
int min=ClipboardPrefs.getInt(appContext,ClipboardPrefs.MIN_LENGTH);
int max=ClipboardPrefs.getInt(appContext,ClipboardPrefs.MAX_LENGTH);
if(text.trim().length()==0||text.length()<min){
return false;
}
if(max>0&&text.length()>max){
text=text.substring(0,max);
}

int hash=text.hashCode();
if(ClipboardPrefs.prefs(appContext).getInt(ClipboardPrefs.LAST_HASH,0)==hash&&ClipboardPrefs.prefs(appContext).contains(ClipboardPrefs.LAST_HASH)){
return false;
}
ClipboardPrefs.prefs(appContext).edit().putInt(ClipboardPrefs.LAST_HASH,hash).commit();

SQLiteDatabase db=getWritableDatabase();

if(ClipboardPrefs.getInt(appContext,ClipboardPrefs.DUP_MODE)==0){
Cursor c=db.rawQuery("SELECT id FROM clips WHERE deleted=0 AND content=? LIMIT 1",new String[]{text});
long existing=-1;
try{
if(c.moveToFirst()){
existing=c.getLong(0);
}
}finally{
c.close();
}
if(existing>0){
ContentValues v=new ContentValues();
v.put("captured",System.currentTimeMillis());
db.update("clips",v,"id=?",new String[]{String.valueOf(existing)});
return true;
}
}

insertClip(text,captureFolderId());
enforceMaxHistory();
return true;
}

/** Overwrites the content of an existing clip. A previous version is stored only when the text really changed. */
public boolean updateContent(long id,String newContent){
if(newContent==null||newContent.length()==0){
return false;
}
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
Clip old=getClip(id);
if(old==null||old.content==null||old.content.equals(newContent)){
return false;
}
pushVersion(db,id,old.content);
ContentValues v=new ContentValues();
v.put("content",newContent);
v.put("edited",System.currentTimeMillis());
db.update("clips",v,"id=?",new String[]{String.valueOf(id)});
db.setTransactionSuccessful();
return true;
}finally{
db.endTransaction();
}
}

private void pushVersion(SQLiteDatabase db,long clipId,String content){
ContentValues v=new ContentValues();
v.put("clip_id",clipId);
v.put("content",content);
v.put("saved_at",System.currentTimeMillis());
db.insert("versions",null,v);
// Keep the newest MAX_VERSIONS; the oldest ones go
db.execSQL("DELETE FROM versions WHERE clip_id=? AND id NOT IN(SELECT id FROM versions WHERE clip_id=? ORDER BY id DESC LIMIT "+MAX_VERSIONS+")",
new Object[]{Long.valueOf(clipId),Long.valueOf(clipId)});
}

public List<Version> versionsOf(long clipId){
ArrayList<Version> out=new ArrayList<Version>();
Cursor c=getReadableDatabase().rawQuery("SELECT id,clip_id,'',saved_at FROM versions WHERE clip_id=? ORDER BY id DESC",new String[]{String.valueOf(clipId)});
try{
while(c.moveToNext()){
Version v=new Version();
v.id=c.getLong(0);
v.clipId=c.getLong(1);
v.content=readText(getReadableDatabase(),"versions",v.id);
v.savedAt=c.getLong(3);
out.add(v);
}
}finally{
c.close();
}
return out;
}

public void deleteVersion(long versionId){
getWritableDatabase().delete("versions","id=?",new String[]{String.valueOf(versionId)});
}

/** The current text becomes a previous version; the chosen version becomes the current text (and leaves the version list). */
public boolean restoreVersion(long versionId){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
Cursor c=db.rawQuery("SELECT clip_id FROM versions WHERE id=?",new String[]{String.valueOf(versionId)});
long clipId;
String content;
try{
if(!c.moveToFirst()){
return false;
}
clipId=c.getLong(0);
}finally{
c.close();
}
content=readText(db,"versions",versionId);
Clip cur=getClip(clipId);
if(cur==null){
return false;
}
db.delete("versions","id=?",new String[]{String.valueOf(versionId)});
if(cur.content!=null&&!cur.content.equals(content)){
pushVersion(db,clipId,cur.content);
}
ContentValues v=new ContentValues();
v.put("content",content);
v.put("edited",System.currentTimeMillis());
db.update("clips",v,"id=?",new String[]{String.valueOf(clipId)});
db.setTransactionSuccessful();
return true;
}finally{
db.endTransaction();
}
}

public void setPinned(List<Long> ids,boolean pinned){
setFlag(ids,"pinned",pinned);
}

public void setCollected(List<Long> ids,boolean collected){
setFlag(ids,"collected",collected);
}

private void setFlag(List<Long> ids,String column,boolean on){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
for(int i=0;i<ids.size();i++){
db.execSQL("UPDATE clips SET "+column+"="+(on?"1":"0")+" WHERE id=?",new Object[]{ids.get(i)});
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

public void moveToFolder(List<Long> ids,long folderId){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
for(int i=0;i<ids.size();i++){
db.execSQL("UPDATE clips SET folder_id=?,orig_folder_id=? WHERE id=?",new Object[]{Long.valueOf(folderId),Long.valueOf(folderId),ids.get(i)});
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

// ------------------------------------------------------------------ trash

public void moveToTrash(List<Long> ids){
SQLiteDatabase db=getWritableDatabase();
long now=System.currentTimeMillis();
db.beginTransaction();
try{
for(int i=0;i<ids.size();i++){
db.execSQL("UPDATE clips SET deleted=1,deleted_at=?,orig_folder_id=folder_id WHERE id=? AND deleted=0",new Object[]{Long.valueOf(now),ids.get(i)});
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

/** Clear All: every entry that is not in the Trash goes to the Trash. */
public int clearAllToTrash(){
SQLiteDatabase db=getWritableDatabase();
int n=countClips(false);
db.execSQL("UPDATE clips SET deleted=1,deleted_at=?,orig_folder_id=folder_id WHERE deleted=0",new Object[]{Long.valueOf(System.currentTimeMillis())});
return n;
}

/** Back to the original folder when it still exists, otherwise to Default. */
public void restoreFromTrash(List<Long> ids){
SQLiteDatabase db=getWritableDatabase();
long def=defaultFolderId();
db.beginTransaction();
try{
for(int i=0;i<ids.size();i++){
Clip k=getClip(ids.get(i).longValue());
if(k==null){
continue;
}
long target=(k.origFolderId>0&&folderExists(k.origFolderId))?k.origFolderId:def;
db.execSQL("UPDATE clips SET deleted=0,deleted_at=0,folder_id=?,orig_folder_id=? WHERE id=?",new Object[]{Long.valueOf(target),Long.valueOf(target),ids.get(i)});
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

public void deletePermanently(List<Long> ids){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
for(int i=0;i<ids.size();i++){
String[] a=new String[]{String.valueOf(ids.get(i))};
db.delete("versions","clip_id=?",a);
db.delete("clip_tags","clip_id=?",a);
db.delete("clips","id=?",a);
}
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

public void emptyTrash(){
SQLiteDatabase db=getWritableDatabase();
db.beginTransaction();
try{
db.execSQL("DELETE FROM versions WHERE clip_id IN(SELECT id FROM clips WHERE deleted=1)");
db.execSQL("DELETE FROM clip_tags WHERE clip_id IN(SELECT id FROM clips WHERE deleted=1)");
db.execSQL("DELETE FROM clips WHERE deleted=1");
db.setTransactionSuccessful();
}finally{
db.endTransaction();
}
}

/** Deletes Trash entries older than the retention period (days; 0 or less = keep forever). */
public int purgeExpiredTrash(int days){
if(days<=0){
return 0;
}
long cutoff=System.currentTimeMillis()-days*86400000L;
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT id FROM clips WHERE deleted=1 AND deleted_at>0 AND deleted_at<?",new String[]{String.valueOf(cutoff)});
ArrayList<Long> ids=new ArrayList<Long>();
try{
while(c.moveToNext()){
ids.add(Long.valueOf(c.getLong(0)));
}
}finally{
c.close();
}
if(ids.size()>0){
deletePermanently(ids);
}
return ids.size();
}

/** Moves entries older than the given number of days to the Trash (0 = off). Pinned and collected entries can be protected. */
public int autoCleanup(int days){
if(days<=0){
return 0;
}
long cutoff=System.currentTimeMillis()-days*86400000L;
boolean protect=ClipboardPrefs.getBool(appContext,ClipboardPrefs.PROTECT_ORGANIZED);
String where="deleted=0 AND captured<?"+(protect?" AND pinned=0 AND collected=0":"");
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT id FROM clips WHERE "+where,new String[]{String.valueOf(cutoff)});
ArrayList<Long> ids=new ArrayList<Long>();
try{
while(c.moveToNext()){
ids.add(Long.valueOf(c.getLong(0)));
}
}finally{
c.close();
}
if(ids.size()>0){
moveToTrash(ids);
}
return ids.size();
}

/** Keeps at most the Maximum history entries: the oldest ones (not pinned/collected when protected) go to the Trash. */
public void enforceMaxHistory(){
int max=ClipboardPrefs.getInt(appContext,ClipboardPrefs.MAX_HISTORY);
if(max<=0){
return;
}
int total=countClips(false);
if(total<=max){
return;
}
boolean protect=ClipboardPrefs.getBool(appContext,ClipboardPrefs.PROTECT_ORGANIZED);
SQLiteDatabase db=getWritableDatabase();
Cursor c=db.rawQuery("SELECT id FROM clips WHERE deleted=0"+(protect?" AND pinned=0 AND collected=0":"")+" ORDER BY captured ASC,id ASC LIMIT "+(total-max),null);
ArrayList<Long> ids=new ArrayList<Long>();
try{
while(c.moveToNext()){
ids.add(Long.valueOf(c.getLong(0)));
}
}finally{
c.close();
}
if(ids.size()>0){
moveToTrash(ids);
}
}

/** Housekeeping when the page opens (no background timers): Trash retention and automatic cleanup. */
public void housekeeping(){
purgeExpiredTrash(ClipboardPrefs.getInt(appContext,ClipboardPrefs.TRASH_DAYS));
autoCleanup(ClipboardPrefs.getInt(appContext,ClipboardPrefs.CLEANUP_DAYS));
enforceMaxHistory();
}

}
