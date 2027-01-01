package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.media.ExifInterface;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Finishes a screenshot. The picture is first made in the app's own tmp folder (Android/data/<app>/files/tmp), where
 * the gallery cannot see it, and only then goes into Pictures/Screenshot, once and complete:
 * 1) copy the first copy (also in tmp), 2) write the EXIF tags into that copy, 3) read the copy back and compare
 * every tag, 4) if all went well the EXIF copy is moved into Pictures/Screenshot, otherwise the first copy is,
 * 5) the tmp files are deleted, 6) the file in Pictures is checked once more. Then the toasts (EXIF success! /
 * EXIF failure!) and, in the log, the exact error of a failed step.
 *
 * All of it is done with the app's own file access: a file in tmp belongs to the app, so no root command is needed
 * (root is only used by the location lookup, for root screenshots).
 */
public final class ScreenshotExif{

public interface Listener{
// The screenshot is in Pictures/Screenshot (saved.ok) or could not be moved there (not saved.ok)
void onSaved(ScreenshotTools.Result saved);

// EXIF was tried: ok / failure and the text of the toast
void onExif(boolean ok,String toastText);
}

private ScreenshotExif(){}

// What was written, to check the finished file in Pictures
private static class Written{
String[][] tags;
GpsFix.Fix fix;
boolean hasGps;
long length;
}

/** Collects the facts now (while the screen is as it was) and does the rest on a new thread. */
public static void finish(Context context,final ScreenshotTools.Result shot,final String mode,final boolean exifOn,final Listener listener){
final Context app=context.getApplicationContext()!=null?context.getApplicationContext():context;

if(shot==null||!shot.ok||shot.path==null){
ScreenshotTools.Result failed=ScreenshotTools.Result.fail("No screenshot file");
listener.onSaved(failed);
return;
}

if(!shot.inTmp){
// Already where it belongs (for example a PNG that was kept because it could not be converted)
listener.onSaved(shot);

if(exifOn){
AppLog.w("[INFO] [ScreenshotExif] EXIF skipped: "+shot.name+" was not made through the tmp folder");
}

return;
}

String missing=exifOn?exifMissing():null;

if(missing!=null){
AppLog.w("[ERROR] [ScreenshotExif] EXIF skipped: "+missing);
}

final boolean tryExif=exifOn&&missing==null;

final String software=softwareName(app);
final String device=ascii(Build.MANUFACTURER+" "+Build.MODEL);
final String orientation=screenOrientation(app);
final long taken=shot.takenMs>0L?shot.takenMs:System.currentTimeMillis();

new Thread(new Runnable(){
@Override
public void run(){
// The usage lookup can be slow: it is done here, not on the main thread (the app in front does not change meanwhile)
final String frontApp=frontAppName(app);
StringBuilder log=new StringBuilder();
File first=new File(shot.path);
File work=null;

// Leftovers of a screenshot that was interrupted (older than 10 minutes) are removed from the tmp folder
try{
File[] old=ScreenshotTools.tmpDir(app).listFiles();

if(old!=null){
for(int i=0;i<old.length;i++){
String oldName=old[i].getName();

if(!old[i].equals(first)&&(oldName.startsWith("Screenshot_")||oldName.startsWith("exif_Screenshot_"))&&System.currentTimeMillis()-old[i].lastModified()>600000L){
old[i].delete();
}
}
}
}catch(Throwable ignored){}
Written written=null;
boolean exifOk=false;
String exifError=null;

if(tryExif){
try{
work=new File(first.getParentFile(),"exif_"+first.getName());
written=writeTags(app,shot,first,work,mode,software,device,orientation,frontApp,taken,log);
exifOk=true;
}catch(Throwable t){
exifError=t.getClass().getSimpleName()+": "+t.getMessage();
AppLog.w("[ERROR] [ScreenshotExif] EXIF failed for "+shot.name+": "+exifError
+(log.length()>0?"\nSteps log:\n"+log:"")+"\nThe screenshot is saved without EXIF.");
}
}

File chosen=(exifOk&&work!=null)?work:first;
ScreenshotTools.Result saved=ScreenshotTools.publish(app,shot,chosen);

// Step 5: the tmp files are not needed any more, but only when the screenshot really reached Pictures.
// If the move failed, the first copy stays in the tmp folder so the picture is not lost (the next screenshot
// removes it once it is older than 10 minutes).
if(work!=null){
work.delete();
}

if(saved.ok){
first.delete();
}else{
AppLog.w("[ERROR] [ScreenshotExif] "+shot.name+" could not be moved to Pictures; the first copy was kept in "+first.getPath());
}

// Step 6: the file in Pictures is checked once more
if(exifOk&&saved.ok){
try{
checkPublished(saved,written);
AppLog.w("[INFO] [ScreenshotExif] EXIF written and verified: "+shot.name+" ("+mode+")"+(written.hasGps?"":" without GPS")+"\n"+log);
}catch(Throwable t){
exifOk=false;
exifError=t.getClass().getSimpleName()+": "+t.getMessage();
AppLog.w("[ERROR] [ScreenshotExif] EXIF check of the saved file failed for "+shot.name+": "+exifError+"\n"+log);
}
}

listener.onSaved(saved);

if(tryExif||exifOn){
boolean gps=written!=null&&written.hasGps;
listener.onExif(exifOk,exifOk?(gps?"EXIF success!":"EXIF success! (no GPS)"):"EXIF failure!");
}
}
}).start();
}

// ===================== The size and compression facts of the comment =====================

private static String bytesText(long bytes){
if(bytes>=1024L*1024L){
return String.format(Locale.US,"%.2f MB",bytes/(1024d*1024d));
}

return String.format(Locale.US,"%.1f KB",bytes/1024d);
}

// "1080x2400 px (PNG 2.31 MB)", and where the picture was resized: " -> saved at 540x1200 px"
private static String originalSizeText(ScreenshotTools.Result shot){
if(shot.origWidth<=0||shot.origHeight<=0){
return "unknown";
}

StringBuilder text=new StringBuilder();
text.append(shot.origWidth).append("x").append(shot.origHeight).append(" px");

if(shot.originalBytes>0L){
text.append(" (PNG ").append(bytesText(shot.originalBytes)).append(")");
}

if(shot.width>0&&shot.height>0&&(shot.width!=shot.origWidth||shot.height!=shot.origHeight)){
text.append(" -> saved at ").append(shot.width).append("x").append(shot.height).append(" px");
}

return text.toString();
}

// "JPEG quality 90 (312.4 KB)"
private static String compressionText(ScreenshotTools.Result shot){
if(shot.codec==null||shot.quality<=0){
return "unknown";
}

return shot.codec+" quality "+shot.quality+(shot.savedBytes>0L?" ("+bytesText(shot.savedBytes)+")":"");
}

// ===================== Steps 1 to 3 =====================

private static Written writeTags(Context context,ScreenshotTools.Result shot,File first,File work,String mode,String software,String device,
String orientation,String frontApp,long taken,StringBuilder log) throws Exception{
boolean root="root".equals(mode);

// ---- 1. Copy ----
copy(first,work);
log.append("step 1: copied in the tmp folder\n");

BitmapFactory.Options bounds=new BitmapFactory.Options();
bounds.inJustDecodeBounds=true;
BitmapFactory.decodeFile(work.getPath(),bounds);
final int beforeW=bounds.outWidth;
final int beforeH=bounds.outHeight;

if(beforeW<=0||beforeH<=0){
throw new Exception("The copy is not a readable image");
}

// ---- 2. Write ----
String when=new SimpleDateFormat("yyyy:MM:dd HH:mm:ss",Locale.US).format(new Date(taken));
String sub=String.format(Locale.US,"%03d",taken%1000L);
ExtraSettings.init(context);
long maxAgeMs=ExtraSettings.getInt(ExtraSettings.FMB_GPS_MAX_AGE_MIN)*60000L;
GpsFix.Fix fix=findGpsSafely(context,root,maxAgeMs,log);

String comment="Mode: "+(root?"root":"not root ("+ascii(mode)+")")
+" | App on screen: "+frontApp+" | Orientation: "+orientation+" | Screen: "+screenInfo(context)+" | Device: "+device
+" | Original size: "+originalSizeText(shot)
+" | Compression: "+compressionText(shot)
+(fix!=null?" | GPS: "+ascii(fix.provider)+" fix "+(fix.ageMs/60000L)+" min old"+(fix.accuracyM>=0f?", +-"+Math.round(fix.accuracyM)+" m":"")+" via "+ascii(fix.via):" | GPS: none");
String description="Screenshot - "+frontApp+" ("+(root?"root":"not root")+")";

String[][] tags=new String[][]{
{ExifInterface.TAG_DATETIME,when},
{"DateTimeOriginal",when},
{"DateTimeDigitized",when},
{"SubSecTime",sub},
{"SubSecTimeOriginal",sub},
{"SubSecTimeDigitized",sub},
{"Software",software},
{"ImageDescription",description},
{"UserComment",comment},
{ExifInterface.TAG_MAKE,ascii(Build.MANUFACTURER)},
{ExifInterface.TAG_MODEL,ascii(Build.MODEL)}
};

ExifInterface writer=new ExifInterface(work.getPath());

for(int i=0;i<tags.length;i++){
writer.setAttribute(tags[i][0],tags[i][1]);
}

if(fix!=null){
// android.media.ExifInterface has no setLatLong (only the AndroidX one has), so the tags are written by hand
writer.setAttribute("GPSLatitude",gpsDms(fix.latitude));
writer.setAttribute("GPSLatitudeRef",fix.latitude>=0d?"N":"S");
writer.setAttribute("GPSLongitude",gpsDms(fix.longitude));
writer.setAttribute("GPSLongitudeRef",fix.longitude>=0d?"E":"W");

if(!Double.isNaN(fix.altitude)){
writer.setAttribute("GPSAltitude",Math.round(Math.abs(fix.altitude)*100d)+"/100");
writer.setAttribute("GPSAltitudeRef",fix.altitude>=0d?"0":"1");
}

SimpleDateFormat utcDay=new SimpleDateFormat("yyyy:MM:dd",Locale.US);
SimpleDateFormat utcTime=new SimpleDateFormat("HH:mm:ss",Locale.US);
utcDay.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
utcTime.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
Date fixDate=new Date(fix.fixWallMs);
String[] hms=utcTime.format(fixDate).split(":");
writer.setAttribute("GPSDateStamp",utcDay.format(fixDate));
writer.setAttribute("GPSTimeStamp",Integer.parseInt(hms[0])+"/1,"+Integer.parseInt(hms[1])+"/1,"+Integer.parseInt(hms[2])+"/1");
}

// Orientation stays NORMAL on purpose: that tag turns the picture itself, it is not the phone's orientation
writer.saveAttributes();
log.append("step 2: tags written to the copy\n");

// ---- 3. Verify the copy ----
verify(work.getPath(),tags,"the copy");
verifyGps(work.getPath(),fix,"the copy");

bounds=new BitmapFactory.Options();
bounds.inJustDecodeBounds=true;
BitmapFactory.decodeFile(work.getPath(),bounds);

if(bounds.outWidth!=beforeW||bounds.outHeight!=beforeH){
throw new Exception("Image size changed while writing EXIF ("+beforeW+"x"+beforeH+" -> "+bounds.outWidth+"x"+bounds.outHeight+")");
}

log.append("step 3: copy verified\n");

Written written=new Written();
written.tags=tags;
written.fix=fix;
written.hasGps=fix!=null;
written.length=work.length();
return written;
}

// The file that now sits in Pictures/Screenshot: same size as the verified copy, and the tags read back from it
private static void checkPublished(ScreenshotTools.Result saved,Written written) throws Exception{
File file=new File(saved.path);

if(file.exists()&&file.length()>0L&&written.length>0L&&file.length()!=written.length){
throw new Exception("The saved file has "+file.length()+" bytes but the verified copy has "+written.length);
}

try{
verify(file.getPath(),written.tags,"the saved screenshot");
verifyGps(file.getPath(),written.fix,"the saved screenshot");
}catch(java.io.IOException unreadable){
// The app cannot read it back: the size is the check that is left
AppLog.w("[INFO] [ScreenshotExif] The saved file could not be read back ("+unreadable.getMessage()+"), only its size was checked");
}
}

private static void verifyGps(String path,GpsFix.Fix fix,String what) throws Exception{
if(fix==null){
return;
}

ExifInterface reader=new ExifInterface(path);
float[] ll=new float[2];

if(!reader.getLatLong(ll)){
throw new Exception("EXIF check failed on "+what+": GPS position is missing");
}

if(Math.abs(ll[0]-fix.latitude)>0.0005d||Math.abs(ll[1]-fix.longitude)>0.0005d){
throw new Exception("EXIF check failed on "+what+": GPS position is "+ll[0]+","+ll[1]+" but "+fix.latitude+","+fix.longitude+" was written");
}
}

private static void verify(String path,String[][] tags,String what) throws Exception{
ExifInterface reader=new ExifInterface(path);

for(int i=0;i<tags.length;i++){
String got=clean(reader.getAttribute(tags[i][0]));
String want=clean(tags[i][1]);

if(got==null||!got.equals(want)){
throw new Exception("EXIF check failed on "+what+": tag "+tags[i][0]+" expected \""+want+"\" but found \""+got+"\"");
}
}
}

// ===================== Helpers =====================

private static void copy(File from,File to) throws java.io.IOException{
InputStream in=new FileInputStream(from);

try{
OutputStream out=new FileOutputStream(to);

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

// EXIF text fields are plain ASCII: no accents, no control characters
/** Null when the EXIF class and the methods used here exist on this phone, otherwise what is missing. */
private static String exifMissing(){
try{
Class<?> exif=Class.forName("android.media.ExifInterface");
exif.getMethod("setAttribute",String.class,String.class);
exif.getMethod("getAttribute",String.class);
exif.getMethod("saveAttributes");
return null;
}catch(ClassNotFoundException e){
return "android.media.ExifInterface does not exist on this device";
}catch(NoSuchMethodException e){
return "ExifInterface is missing a method this app needs: "+e.getMessage();
}catch(Throwable t){
return "ExifInterface could not be checked: "+t.getClass().getSimpleName()+": "+t.getMessage();
}
}

/** The GPS lookup must never stop the other EXIF tags: any failure (even a missing class) means no GPS. */
private static GpsFix.Fix findGpsSafely(Context context,boolean root,long maxAgeMs,StringBuilder log){
try{
return GpsFix.find(context,root,maxAgeMs,log);
}catch(Throwable t){
log.append("GPS skipped: ").append(t.getClass().getSimpleName()).append(": ").append(t.getMessage()).append("\n");
return null;
}
}

/** Degrees as the EXIF "deg/1,min/1,sec/1000" text, always positive (the N/S/E/W tag carries the sign). */
private static String gpsDms(double value){
double abs=Math.abs(value);
int deg=(int)abs;
double minutesFull=(abs-deg)*60d;
int min=(int)minutesFull;
long sec=Math.round((minutesFull-min)*60d*1000d);

if(sec>=60000L){
sec-=60000L;
min++;
}

if(min>=60){
min-=60;
deg++;
}

return deg+"/1,"+min+"/1,"+sec+"/1000";
}

private static String ascii(String text){
if(text==null){
return "";
}

StringBuilder b=new StringBuilder();

for(int i=0;i<text.length();i++){
char c=text.charAt(i);
b.append(c>=32&&c<127?c:'?');
}

return b.toString();
}

// What a reader returns for the same text: no NUL, no spaces at the ends, and no "ASCII" prefix of UserComment
private static String clean(String text){
if(text==null){
return null;
}

StringBuilder b=new StringBuilder();

for(int i=0;i<text.length();i++){
char c=text.charAt(i);

if(c>=32){
b.append(c);
}
}

String s=b.toString().trim();

if(s.startsWith("ASCII")&&s.length()>5&&s.indexOf("Mode:")==5){
s=s.substring(5);
}

return s;
}

private static String softwareName(Context context){
String version="?";

try{
version=context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName;
}catch(Throwable ignored){
}

return ascii("nbw3 "+version);
}

private static String screenOrientation(Context context){
try{
WindowManager wm=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);
DisplayMetrics dm=new DisplayMetrics();
wm.getDefaultDisplay().getRealMetrics(dm);
return dm.widthPixels>dm.heightPixels?"landscape":"portrait";
}catch(Throwable t){
return "unknown";
}
}

// The real screen size in pixels (as it is turned now), its diagonal in inches and its density in dpi, for example "1080x2400 px (6.7 in), 420 dpi"
private static String screenInfo(Context context){
try{
WindowManager wm=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);
DisplayMetrics dm=new DisplayMetrics();
wm.getDefaultDisplay().getRealMetrics(dm);
String inches="";

// Physical diagonal from the panel's own dpi (some devices report it wrongly, then it is left out)
if(dm.xdpi>40f&&dm.ydpi>40f){
double w=dm.widthPixels/(double)dm.xdpi;
double h=dm.heightPixels/(double)dm.ydpi;
double diagonal=Math.sqrt(w*w+h*h);

if(diagonal>=1.5d&&diagonal<=30d){
inches=" ("+String.format(Locale.US,"%.1f",diagonal)+" in)";
}
}

return dm.widthPixels+"x"+dm.heightPixels+" px"+inches+", "+dm.densityDpi+" dpi";
}catch(Throwable t){
return "unknown";
}
}

private static String frontAppName(Context context){
try{
String pkg=LastActivityTracker.getForegroundPackage(context);

if(pkg==null){
return "unknown";
}

try{
PackageManager pm=context.getPackageManager();
ApplicationInfo info=pm.getApplicationInfo(pkg,0);
return ascii(pm.getApplicationLabel(info)+" ("+pkg+")");
}catch(Throwable hidden){
return ascii(pkg);
}
}catch(Throwable t){
return "unknown";
}
}
}
