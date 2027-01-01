package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.SystemClock;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the newest known location for a screenshot's EXIF. It never asks the GPS chip for a new fix (that takes
 * far longer than the screenshot), it only reads the last one the phone already has.
 *
 * Root screenshots: 1) "dumpsys location" as root (no permission needed), then 2) LocationManager, and if the app
 * has no location permission yet, root grants it once with pm grant and LocationManager is tried again.
 * Other screenshots: LocationManager only (needs the location permission in the manifest and granted).
 *
 * A fix is accepted when it is not older than the chosen maximum age. A gps fix wins over fused and network
 * ones; without a usable gps fix the newest fused/network fix is used.
 * Call from a background thread.
 */
public final class GpsFix{

public static final class Fix{
public double latitude;
public double longitude;
public double altitude=Double.NaN;
public float accuracyM=-1f;
public String provider="";
public long ageMs;
public long fixWallMs;
public String via="";
}

private static final Pattern LINE=Pattern.compile("Location\\[(\\w+) (-?\\d+\\.\\d+),(-?\\d+\\.\\d+)([^\\]]*)");
private static final Pattern H_ACC=Pattern.compile("hAcc=([0-9.]+)");
private static final Pattern ALT=Pattern.compile("alt=(-?[0-9.]+)");
private static final Pattern ET=Pattern.compile("et=([+-]?)([0-9a-z]+)");
private static final Pattern PART=Pattern.compile("(\\d+)(ms|d|h|m|s)");

private GpsFix(){}

/** The best fix not older than maxAgeMs, or null (the reason is added to log). */
public static Fix find(Context context,boolean root,long maxAgeMs,StringBuilder log){
Fix fix=null;

if(root){
fix=fromDumpsys(maxAgeMs,log);

if(fix!=null){
return fix;
}
}

fix=fromLocationManager(context,maxAgeMs,log);

if(fix==null&&root&&!hasPermission(context)){
grantByRoot(context,log);
fix=fromLocationManager(context,maxAgeMs,log);
}

if(fix==null){
log.append("GPS: no fix newer than ").append(maxAgeMs/60000L).append(" min\n");
}

return fix;
}

// ===================== Root: dumpsys location =====================

private static Fix fromDumpsys(long maxAgeMs,StringBuilder log){
StringBuilder out=new StringBuilder();

try{
int code=runRootText("dumpsys location | grep 'last location='",8000L,out,log);

if(code!=0&&out.length()==0){
log.append("GPS: dumpsys location gave nothing (exit ").append(code).append(")\n");
return null;
}
}catch(Throwable t){
log.append("GPS: dumpsys location failed: ").append(t).append('\n');
return null;
}

long nowElapsed=SystemClock.elapsedRealtime();
long nowWall=System.currentTimeMillis();
ArrayList<Fix> found=new ArrayList<Fix>();

for(String line:out.toString().split("\n")){
Matcher m=LINE.matcher(line);

if(!m.find()){
continue;
}

String rest=m.group(4);
Long etMs=parseElapsed(rest);

if(etMs==null){
continue;
}

Fix f=new Fix();
f.provider=m.group(1);
f.latitude=Double.parseDouble(m.group(2));
f.longitude=Double.parseDouble(m.group(3));
f.ageMs=Math.max(0L,nowElapsed-etMs.longValue());
f.fixWallMs=nowWall-f.ageMs;
f.via="dumpsys location";

Matcher a=H_ACC.matcher(rest);

if(a.find()){
try{f.accuracyM=Float.parseFloat(a.group(1));}catch(Exception ignored){}
}

Matcher h=ALT.matcher(rest);

if(h.find()){
try{f.altitude=Double.parseDouble(h.group(1));}catch(Exception ignored){}
}

found.add(f);
}

Fix best=pick(found,maxAgeMs);

if(best==null){
log.append("GPS: dumpsys had ").append(found.size()).append(" location line(s), none usable within the age limit\n");
}

return best;
}

// "et=+2h3m55s718ms" is the phone's uptime clock (elapsedRealtime) at the moment of the fix
private static Long parseElapsed(String text){
Matcher m=ET.matcher(text);

if(!m.find()){
return null;
}

long total=0L;
boolean any=false;
Matcher p=PART.matcher(m.group(2));

while(p.find()){
long n=Long.parseLong(p.group(1));
String u=p.group(2);
any=true;

if(u.equals("d")){
total+=n*86400000L;
}else if(u.equals("h")){
total+=n*3600000L;
}else if(u.equals("m")){
total+=n*60000L;
}else if(u.equals("s")){
total+=n*1000L;
}else{
total+=n;
}
}

if(!any){
return null;
}

return Long.valueOf("-".equals(m.group(1))?-total:total);
}

// gps first when it is inside the age limit, else the newest of the rest
private static Fix pick(ArrayList<Fix> all,long maxAgeMs){
Fix gps=null;
Fix other=null;

for(int i=0;i<all.size();i++){
Fix f=all.get(i);

if(f.ageMs>maxAgeMs){
continue;
}

if("gps".equals(f.provider)){
if(gps==null||f.ageMs<gps.ageMs){
gps=f;
}
}else if(other==null||f.ageMs<other.ageMs){
other=f;
}
}

return gps!=null?gps:other;
}

// ===================== LocationManager =====================

private static boolean hasPermission(Context context){
return context.checkCallingOrSelfPermission("android.permission.ACCESS_FINE_LOCATION")==PackageManager.PERMISSION_GRANTED
||context.checkCallingOrSelfPermission("android.permission.ACCESS_COARSE_LOCATION")==PackageManager.PERMISSION_GRANTED;
}

private static Fix fromLocationManager(Context context,long maxAgeMs,StringBuilder log){
if(!hasPermission(context)){
log.append("GPS: LocationManager skipped, the location permission is not granted\n");
return null;
}

try{
LocationManager lm=(LocationManager)context.getSystemService(Context.LOCATION_SERVICE);

if(lm==null){
return null;
}

long nowElapsedNs=SystemClock.elapsedRealtimeNanos();
long nowWall=System.currentTimeMillis();
ArrayList<Fix> found=new ArrayList<Fix>();
String[] providers=new String[]{"gps","fused","network","passive"};

for(int i=0;i<providers.length;i++){
Location l=null;

try{
l=lm.getLastKnownLocation(providers[i]);
}catch(SecurityException denied){
log.append("GPS: LocationManager ").append(providers[i]).append(" denied: ").append(denied.getMessage()).append('\n');
}catch(Exception ignored){
}

if(l==null){
continue;
}

Fix f=new Fix();
f.provider=l.getProvider()!=null?l.getProvider():providers[i];
f.latitude=l.getLatitude();
f.longitude=l.getLongitude();
f.accuracyM=l.hasAccuracy()?l.getAccuracy():-1f;
f.altitude=l.hasAltitude()?l.getAltitude():Double.NaN;
f.ageMs=Math.max(0L,(nowElapsedNs-l.getElapsedRealtimeNanos())/1000000L);
f.fixWallMs=nowWall-f.ageMs;
f.via="LocationManager";
found.add(f);
}

Fix best=pick(found,maxAgeMs);

if(best==null){
log.append("GPS: LocationManager had ").append(found.size()).append(" location(s), none usable within the age limit\n");
}

return best;
}catch(Throwable t){
log.append("GPS: LocationManager failed: ").append(t).append('\n');
return null;
}
}

// Root grants the location permission once (no dialog); Android 10+ also needs the background one
private static void grantByRoot(Context context,StringBuilder log){
String pkg=context.getPackageName();

try{
ScreenshotTools.runRootLogged("pm grant "+pkg+" android.permission.ACCESS_FINE_LOCATION",6000L,log);
ScreenshotTools.runRootLogged("pm grant "+pkg+" android.permission.ACCESS_COARSE_LOCATION",6000L,log);

if(Build.VERSION.SDK_INT>=29){
ScreenshotTools.runRootLogged("pm grant "+pkg+" android.permission.ACCESS_BACKGROUND_LOCATION",6000L,log);
}
}catch(Throwable t){
log.append("GPS: pm grant failed: ").append(t).append('\n');
}
}

// ===================== su with the text it prints =====================

private static int runRootText(String command,long timeoutMs,StringBuilder out,StringBuilder log) throws Exception{
int code=RootSession.run(command,timeoutMs,out);

if(code!=0){
log.append("root: \"").append(command).append("\" -> exit ").append(code).append('\n');
}

return code;
}


}
