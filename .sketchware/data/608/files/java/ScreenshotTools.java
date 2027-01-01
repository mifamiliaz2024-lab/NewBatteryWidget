package com.mifamiliaz.nbw3;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Saving screenshots: the screen capture is first made as a JPEG, or as a WEBP when that is on in Floating Button
 * Settings, at the Screenshot Quality set there (default 90%), in the app's own tmp folder
 * (Android/data/<app>/files/tmp), and so is the root version (screencap -p makes a PNG that is converted the same way,
 * PNG deleted). publish then puts the finished file into Pictures/Screenshot, once, so the gallery only ever sees the
 * final file.
 * Every method blocks: call them from a background thread.
 */
public class ScreenshotTools{

public static class Result{
public boolean ok;
public String name;
public String error;
public String path;// full path of the file (in the tmp folder until it is published, then in Pictures/Screenshot)
public String mime;// image/jpeg, image/webp or image/png
public boolean inTmp;// true while the file is only in the app's tmp folder (the gallery cannot see it)
public long takenMs;// when the screenshot was taken (System.currentTimeMillis)

// What the picture went through (for the EXIF comment)
public int origWidth;// the size the screen capture had before it was resized (0 = not known)
public int origHeight;
public int width;// the size that was saved
public int height;
public long originalBytes;// the size of the PNG of the root capture, before it was converted (0 = none)
public long savedBytes;// the size of the converted file
public int quality;// the compression quality it was saved with
public String codec;// JPEG or WEBP

public static Result success(String name){
Result r=new Result();
r.ok=true;
r.name=name;
r.takenMs=System.currentTimeMillis();
return r;
}

public static Result fail(String error){
Result r=new Result();
r.ok=false;
r.error=error;
return r;
}
}

public static String timestamp(){
return new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date());
}

// The time stamp for a saved screenshot. Two screenshots in the same second would get the same name and the second would
// replace the first, so the later ones get -1, -2 ... after the time.
private static String lastStamp="";
private static int stampRepeat=0;

private static synchronized String uniqueStamp(){
String stamp=timestamp();

if(stamp.equals(lastStamp)){
stampRepeat++;
return stamp+"-"+stampRepeat;
}

lastStamp=stamp;
stampRepeat=0;
return stamp;
}

// WEBP: the lossy format on Android 11+ (found by name, the older SDKs do not have it), the plain WEBP before that
private static Bitmap.CompressFormat webpFormat(){
if(Build.VERSION.SDK_INT>=30){
try{
return Bitmap.CompressFormat.valueOf("WEBP_LOSSY");
}catch(Exception ignored){}
}

return Bitmap.CompressFormat.WEBP;
}

// For one screenshot (the one the hold on the Take Screenshot slice starts): another resize and quality than the
// settings say. -1 = the settings are used.
private static volatile int overrideResizeX100=-1;
private static volatile int overrideQuality=-1;

public static void setOverride(int resizeX100,int quality){
overrideResizeX100=resizeX100;
overrideQuality=quality;
}

public static void clearOverride(){
overrideResizeX100=-1;
overrideQuality=-1;
}

/** /sdcard/Pictures/Screenshot/Screenshot_YYYYMMDD-HHmmss.jpg (or .webp), at the Screenshot Quality, and a check that the file is really there. */
public static Result saveJpeg(Context context,Bitmap bitmap){
ExtraSettings.init(context);

// Screenshot Resize (Floating Button Settings): 100.0% keeps the screen size
int resize=overrideResizeX100>0?overrideResizeX100:ExtraSettings.getInt(ExtraSettings.FMB_SCREENSHOT_RESIZE_X100);
Bitmap toSave=bitmap;

if(resize<10000){
try{
int w=Math.max(1,Math.round(bitmap.getWidth()*resize/10000f));
int h=Math.max(1,Math.round(bitmap.getHeight()*resize/10000f));
toSave=Bitmap.createScaledBitmap(bitmap,w,h,true);
}catch(Throwable t){
toSave=bitmap;
}
}

try{
Result saved=saveEncoded(context,toSave);

if(saved!=null&&saved.ok){
saved.origWidth=bitmap.getWidth();
saved.origHeight=bitmap.getHeight();
saved.width=toSave.getWidth();
saved.height=toSave.getHeight();
}

return saved;
}finally{
if(toSave!=bitmap){
toSave.recycle();
}
}
}

/**
 * The app's own tmp folder: Android/data/<app>/files/tmp (the cache folder when that is not available).
 * A .nomedia file is put in it before anything else, so no media scanner or gallery ever looks at what is in there.
 */
public static File tmpDir(Context context){
File base=context.getExternalFilesDir(null);
File dir=base!=null?new File(base,"tmp"):new File(context.getCacheDir(),"tmp");

if(!dir.exists()&&!dir.mkdirs()&&!dir.exists()){
dir=new File(context.getCacheDir(),"tmp");
dir.mkdirs();
}

try{
File nomedia=new File(dir,".nomedia");

if(!nomedia.exists()&&!nomedia.createNewFile()){
AppLog.w("[WARN] [ScreenshotTools] Could not create .nomedia in "+dir.getPath());
}
}catch(Exception e){
AppLog.w("[WARN] [ScreenshotTools] Could not create .nomedia in "+dir.getPath()+": "+e);
}

return dir;
}

// The first copy: made in the tmp folder, not visible to the gallery. publish moves it (or its EXIF copy) to Pictures.
private static Result saveEncoded(Context context,Bitmap bitmap){

final boolean webp=ExtraSettings.getBool(ExtraSettings.FMB_SCREENSHOT_WEBP);
final int quality=overrideQuality>0?overrideQuality:ExtraSettings.getInt(ExtraSettings.FMB_SCREENSHOT_QUALITY);
final Bitmap.CompressFormat format=webp?webpFormat():Bitmap.CompressFormat.JPEG;
final String mime=webp?"image/webp":"image/jpeg";

String name="Screenshot_"+uniqueStamp()+(webp?".webp":".jpg");

try{
File file=new File(tmpDir(context),name);
FileOutputStream out=new FileOutputStream(file);
boolean written=false;

try{
if(!bitmap.compress(format,quality,out)){
throw new IOException("Image compression failed");
}
out.flush();
written=true;
}finally{
out.close();

if(!written){
// No half-written file is left in the tmp folder
file.delete();
}
}

if(file.exists()&&file.length()>0){
Result saved=Result.success(name);
saved.path=file.getAbsolutePath();
saved.mime=mime;
saved.inTmp=true;
saved.quality=quality;
saved.codec=webp?"WEBP":"JPEG";
saved.savedBytes=file.length();
return saved;
}

return Result.fail("The file was not created");
}catch(Exception e){
return Result.fail(String.valueOf(e.getMessage()));
}
}

private static void copyFile(File from,File to) throws IOException{
FileInputStream in=new FileInputStream(from);

try{
FileOutputStream out=new FileOutputStream(to);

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
}finally{
in.close();
}
}

/**
 * Moves the finished file (the first copy, or its EXIF copy) into /sdcard/Pictures/Screenshot under the name of the
 * screenshot, once, with its final content, and tells the gallery about it. The tmp files are left to the caller.
 */
public static Result publish(Context context,Result shot,File source){
String name=shot.name;
String mime=shot.mime!=null?shot.mime:"image/jpeg";
String problem;

try{
File dir=new File(Environment.getExternalStorageDirectory(),"Pictures/Screenshot");

if(!dir.exists()&&!dir.mkdirs()&&!dir.exists()){
throw new IOException("Could not create "+dir.getPath());
}

File file=new File(dir,name);

try{
copyFile(source,file);
}catch(IOException e){
file.delete();
throw e;
}

if(file.exists()&&file.length()>0&&file.length()==source.length()){
scan(context,file.getAbsolutePath(),mime);
Result saved=Result.success(name);
saved.takenMs=shot.takenMs;
saved.path=file.getAbsolutePath();
saved.mime=mime;
return saved;
}

file.delete();
problem="The file was not created";
}catch(Exception e){
problem=String.valueOf(e.getMessage());
}

// Plan B (Android 10 and newer): through MediaStore, into the same folder
if(Build.VERSION.SDK_INT>=29){
try{
ContentValues values=new ContentValues();
values.put(MediaStore.Images.Media.DISPLAY_NAME,name);
values.put(MediaStore.Images.Media.MIME_TYPE,mime);
values.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Screenshot");

Uri uri=context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);

if(uri==null){
throw new IOException("MediaStore refused the file");
}

long size=0;

try{
OutputStream os=context.getContentResolver().openOutputStream(uri);

if(os==null){
throw new IOException("Could not open the file");
}

try{
FileInputStream in=new FileInputStream(source);

try{
byte[] buffer=new byte[16384];
int n;

while((n=in.read(buffer))>0){
os.write(buffer,0,n);
}

os.flush();
}finally{
in.close();
}
}finally{
os.close();
}

ParcelFileDescriptor pfd=context.getContentResolver().openFileDescriptor(uri,"r");

if(pfd!=null){
size=pfd.getStatSize();
pfd.close();
}
}catch(Exception writeFailed){
// The empty entry that insert made is removed, so the gallery does not keep a blank picture
try{
context.getContentResolver().delete(uri,null,null);
}catch(Exception ignored){
}

throw writeFailed;
}

if(size>0){
Result saved=Result.success(name);
saved.takenMs=shot.takenMs;
saved.path=new File(Environment.getExternalStorageDirectory(),"Pictures/Screenshot/"+name).getAbsolutePath();
saved.mime=mime;
return saved;
}

problem="The file was not created";
}catch(Exception e){
problem=String.valueOf(e.getMessage());
}
}

return Result.fail(problem);
}

/** Opens the shared root shell early (blocks while it starts): call it from a background thread before captureRoot. */
public static void warmUpRoot(){
RootSession.run("true",5000L,null);
}

/**
 * Root screenshot through the shared root shell: screencap -p /sdcard/Screenshot_YYYYMMDD-HHmmss.png
 * and a check that the file is really there.
 */
public static Result captureRoot(Context context){
String name=null;
String path=null;
long shotMs=System.currentTimeMillis();

try{
shotMs=System.currentTimeMillis();
name="Screenshot_"+timestamp()+".png";

// The PNG that screencap makes goes into the app's tmp folder (with its .nomedia), NOT into /sdcard: a file made there
// by root is noticed by the media index at once, and when the PNG is deleted a moment later the index keeps an entry
// for a file that is gone, which the gallery shows as a blank picture
path=new File(tmpDir(context),name).getAbsolutePath();

int exit=RootSession.run("screencap -p "+path,10000L,null);

if(exit==-999){
new File(path).delete();
return Result.fail("The root command took too long");
}

if(exit!=0){
new File(path).delete();
return Result.fail("Root was denied or screencap failed (code "+exit+")");
}
}catch(Exception e){
return Result.fail("Root is not available ("+e.getMessage()+")");
}

File file=new File(path);
boolean there=file.exists()&&file.length()>0;

if(!there){
// A file made by root can be unreadable for the app: ask root itself
try{
there=runSu("test -s "+path,5000)==0;
}catch(Exception ignored){
}
}

if(!there){
return Result.fail("The screenshot file was not created");
}

// The PNG from screencap becomes a JPEG (or WEBP) at the Screenshot Quality in the tmp folder (the PNG is deleted).
// If that does not work, the PNG itself goes on as the first copy, so the screenshot is not lost.
Result jpeg=pngToJpeg(context,path);

if(jpeg!=null){
jpeg.takenMs=shotMs;
return jpeg;
}

Result kept=Result.success(name);
kept.path=path;
kept.mime="image/png";
kept.inTmp=true;
kept.takenMs=shotMs;
return kept;
}

/** The JPEG result, or null when the PNG could not be converted (it is then left where it is). */
private static Result pngToJpeg(Context context,String pngPath){
Bitmap bitmap=null;

try{
File png=new File(pngPath);

if(!png.canRead()){
// Made by root: let the app read it
try{
runSu("chmod 644 "+pngPath,5000);
}catch(Exception ignored){
}
}

bitmap=BitmapFactory.decodeFile(pngPath);

if(bitmap==null){
return null;
}

long pngBytes=png.length();
Result result=saveJpeg(context,bitmap);

if(!result.ok){
return null;
}

result.originalBytes=pngBytes;

if(!png.delete()&&png.exists()){
try{
runSu("rm -f "+pngPath,5000);
}catch(Exception ignored){
}
}

return result;
}catch(Throwable t){
return null;
}finally{
if(bitmap!=null){
bitmap.recycle();
}
}
}

/** Runs one command as root (shared shell). Returns the exit code, or -999 on timeout. Call it from a background thread. */
public static int runRoot(String command,long timeoutMs) throws Exception{
return runSu(command,timeoutMs);
}

/** Returns the exit code, or -999 on timeout. */
private static int runSu(String command,long timeoutMs) throws Exception{
return RootSession.run(command,timeoutMs,null);
}

private static void scan(Context context,String path,String mime){
try{
MediaScannerConnection.scanFile(context,new String[]{path},new String[]{mime},null);
}catch(Exception ignored){
}
}

/**
 * Runs one command as root (shared shell) and writes the exact command, exit code (-999 = timeout) and error text
 * into the log. Call it from a background thread.
 */
public static int runRootLogged(String command,long timeoutMs,StringBuilder log) throws Exception{
StringBuilder out=new StringBuilder();
int code=RootSession.run(command,timeoutMs,out);

if(log!=null){
log.append("root: \"").append(command).append("\" -> exit ").append(code);

if(out.length()>0){
log.append(" output: ").append(out.toString().trim());
}

log.append('\n');
}

return code;
}

private static String drain(java.io.InputStream in){
StringBuilder b=new StringBuilder();

try{
byte[] buffer=new byte[512];
int n;

while(b.length()<2000&&in.available()>0&&(n=in.read(buffer))>0){
b.append(new String(buffer,0,n,"UTF-8"));
}
}catch(Exception ignored){
}

try{in.close();}catch(Exception ignored){}

return b.toString().trim();
}
}
