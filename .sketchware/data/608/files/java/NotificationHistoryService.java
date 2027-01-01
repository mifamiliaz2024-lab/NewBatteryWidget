package com.mifamiliaz.nbw3;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.io.ByteArrayOutputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Records notifications into the Notification History database. No root is needed.
 *
 * Everything is handled one after the other on a single background thread, so the main thread
 * is never blocked and the in-memory ongoing notifications need no locks.
 *
 * Ongoing notifications (clocks, speed meters, media...) keep exactly two records per
 * notification key: the first one seen and the latest one. The latest one is only kept in memory
 * while it updates and is written when it is removed, when the listener disconnects, every 45
 * seconds, and when the user taps LOAD.
 *
 * Notification text and pictures are never written to AppLog.
 */
public class NotificationHistoryService extends NotificationListenerService{

private static final long FLUSH_INTERVAL_MS=45000L;
private static final int PICTURE_MAX_SIDE=300;
private static final int PICTURE_QUALITY=75;
private static final int APP_ICON_SIDE=72;

private static volatile NotificationHistoryService instance;
private static volatile boolean connected=false;

private HandlerThread workerThread;
private Handler worker;

// Worker thread only
private final HashMap<String,Ongoing> ongoing=new HashMap<String,Ongoing>();
private final HashMap<String,String> appNames=new HashMap<String,String>();

private static final class Ongoing{
String key;
String pkg;
NotificationHistoryDb.Record latest;
long latestTime;
StatusBarNotification latestSbn;
long firstRowId=-1;
long latestRowId=-1;
boolean dirty=false;
}

private final Runnable periodicFlush=new Runnable(){
@Override
public void run(){
flushAll();

if(worker!=null&&connected){
worker.postDelayed(this,FLUSH_INTERVAL_MS);
}
}
};

// ===================== Static helpers used by the page =====================

public static boolean isConnected(){
return connected;
}

/** Asks Android to bind the listener again (Android 7+). Safe to call at any time. */
public static void requestRebindIfNeeded(Context context){
if(connected||Build.VERSION.SDK_INT<24){
return;
}

try{
NotificationListenerService.requestRebind(
new ComponentName(context.getApplicationContext(),NotificationHistoryService.class)
);
}catch(Exception ignored){
}
}

/** Writes the latest version of every ongoing notification. Blocks, so never call it on the main thread. */
public static void flushNow(long timeoutMs){
runAndWait(new Runnable(){
@Override
public void run(){
NotificationHistoryService service=instance;

if(service!=null){
service.flushAll();
}
}
},timeoutMs);
}

/** Forgets every in-memory ongoing notification (used by CLEAR HISTORY). Blocks. */
public static void dropAllOngoing(long timeoutMs){
runAndWait(new Runnable(){
@Override
public void run(){
NotificationHistoryService service=instance;

if(service!=null){
service.ongoing.clear();
}
}
},timeoutMs);
}

/** Tells the service that the on/off switch or the apps selection changed. Does not block. */
public static void notifySettingsChanged(){
final NotificationHistoryService service=instance;

if(service==null||service.worker==null){
return;
}

service.worker.post(new Runnable(){
@Override
public void run(){
service.applySettingsChange();
}
});
}

private static void runAndWait(final Runnable job,long timeoutMs){
NotificationHistoryService service=instance;

if(service==null||service.worker==null){
return;
}

final CountDownLatch latch=new CountDownLatch(1);

boolean posted=service.worker.post(new Runnable(){
@Override
public void run(){
try{
job.run();
}catch(Exception ignored){
}finally{
latch.countDown();
}
}
});

if(!posted){
return;
}

try{
latch.await(timeoutMs,TimeUnit.MILLISECONDS);
}catch(InterruptedException ignored){
}
}

// ===================== Service life cycle =====================

@Override
public void onCreate(){
super.onCreate();

workerThread=new HandlerThread("nbw3-notification-history");
workerThread.start();
worker=new Handler(workerThread.getLooper());
instance=this;
}

@Override
public void onListenerConnected(){
super.onListenerConnected();

connected=true;

AppLog.w("[INFO] [NotificationHistory] Listener connected...");

if(worker==null){
return;
}

worker.removeCallbacks(periodicFlush);

worker.post(new Runnable(){
@Override
public void run(){
scanActiveOngoing();
}
});

worker.postDelayed(periodicFlush,FLUSH_INTERVAL_MS);
}

@Override
public void onListenerDisconnected(){
connected=false;

AppLog.w("[INFO] [NotificationHistory] Listener disconnected...");

if(worker!=null){
worker.removeCallbacks(periodicFlush);

worker.post(new Runnable(){
@Override
public void run(){
flushAll();
ongoing.clear();
}
});
}

super.onListenerDisconnected();
}

@Override
public void onDestroy(){
connected=false;
instance=null;

if(worker!=null){
worker.removeCallbacks(periodicFlush);

worker.post(new Runnable(){
@Override
public void run(){
flushAll();
ongoing.clear();
}
});
}

if(workerThread!=null){
// Finishes the flush above, then stops the thread
workerThread.quitSafely();
}

worker=null;

super.onDestroy();
}

@Override
public void onNotificationPosted(final StatusBarNotification sbn){
if(sbn==null||worker==null||AppShortcuts.isTerminated(this)){
return;
}

worker.post(new Runnable(){
@Override
public void run(){
try{
AlertEngine.posted(NotificationHistoryService.this,sbn);
}catch(Throwable t){
AppLog.w("[ERROR] [AlertOnPhrase] "+t.getClass().getSimpleName());
}
try{
handlePosted(sbn);
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Could not record a notification: "+t.getClass().getSimpleName()+"...");
}
}
});
}

@Override
public void onNotificationRemoved(final StatusBarNotification sbn){
if(sbn==null||worker==null||AppShortcuts.isTerminated(this)){
return;
}

worker.post(new Runnable(){
@Override
public void run(){
try{
AlertEngine.removed(sbn.getPackageName()+"|"+sbn.getId()+"|"+sbn.getTag());
Ongoing state=ongoing.remove(makeKey(sbn));

if(state!=null){
flushOne(state);
}
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Could not finish an ongoing notification: "+t.getClass().getSimpleName()+"...");
}
}
});
}

// ===================== Recording (worker thread) =====================

private static String makeKey(StatusBarNotification sbn){
String tag=sbn.getTag();
return sbn.getPackageName()+"|"+sbn.getId()+"|"+(tag==null?"":tag);
}

private static boolean isOngoingNotification(Notification n){
return (n.flags&(Notification.FLAG_ONGOING_EVENT|Notification.FLAG_FOREGROUND_SERVICE))!=0;
}

private boolean isEnabled(){
return NotificationHistorySettings.isServiceEnabled(this);
}

private void handlePosted(StatusBarNotification sbn){
if(!isEnabled()){
return;
}

String pkg=sbn.getPackageName();
Notification n=sbn.getNotification();

if(pkg==null||n==null){
return;
}

// An unchecked app is never recorded, ongoing notifications included
if(NotificationHistorySettings.isExcluded(this,pkg)){
return;
}

String key=makeKey(sbn);
NotificationHistoryDb.Record content=readContent(sbn);

if(content==null){
return;
}

// Filter Out Notification by Phrase: a notification with one of the phrases anywhere in it is never recorded
if(NotificationHistorySettings.isPhraseFilterOn(this)&&matchesPhraseFilter(sbn,content)){
logFiltered("Notification filtered out by phrase",content);
return;
}

if(isOngoingNotification(n)){
Ongoing state=ongoing.get(key);

if(state==null){
startOngoing(sbn,key,content);
}else{
boolean changed=!same(state.latest,content);

state.latest=content;
state.latestSbn=sbn;

if(changed){
state.latestTime=System.currentTimeMillis();
state.dirty=true;
}
}

return;
}

// It used to be ongoing and is not any more: finish the ongoing pair first
Ongoing old=ongoing.remove(key);

if(old!=null){
flushOne(old);
}

handleNormal(sbn,key,content);
}

private void handleNormal(StatusBarNotification sbn,String key,NotificationHistoryDb.Record content){
NotificationHistoryDb db=NotificationHistoryDb.get(this);
int max=NotificationHistorySettings.getMaxRecords(this);
long now=System.currentTimeMillis();

content.kind=NotificationHistoryDb.KIND_NORMAL;
content.posted=now;

NotificationHistoryDb.Record existing=db.findNormalByKey(key);

if(existing!=null){
// The same notification key was posted again: update that record
if(same(existing,content)){
return;
}

content.picture=capturePicture(sbn.getNotification());

if(db.updateRecord(existing.id,content)>0){
return;
}

ensureAppSaved(db,content.pkg);
db.insertRecord(content,max);
return;
}

// The same app, title and text again within a minute: not recorded twice. If the earlier copy has no picture
// and this one has (WhatsApp sends the picture in a second notification), the picture is added to the recorded one.
if(NotificationHistorySettings.isFilterDuplicates(this)){
NotificationHistoryDb.Record twin=db.findRecentTwin(content.pkg,content.title,content.text,now-DUPLICATE_MS);

if(twin!=null){
boolean twinHasPicture=twin.picture!=null&&twin.picture.length()>0;

if(!twinHasPicture&&hasPicture(sbn.getNotification())){
content.picture=capturePicture(sbn.getNotification());

if(db.updateRecord(twin.id,content)>0){
logFiltered("Duplicate notification filtered out (its picture was added to the one already recorded)",content);
return;
}
}else{
logFiltered("Duplicate notification filtered out (the one already recorded stays)",content);
return;
}
}
}

// Skip it if it is the same as the newest record of the same app
NotificationHistoryDb.Record newest=db.newestOfApp(content.pkg);

if(newest!=null&&newest.title.equals(content.title)&&newest.text.equals(content.text)){
logFiltered("Duplicate notification filtered out (same as the newest record of the app)",content);
return;
}

ensureAppSaved(db,content.pkg);
content.picture=capturePicture(sbn.getNotification());
db.insertRecord(content,max);
}

// "<what> - <app>: "<start of the text>"" (the text is cut after 160 characters and ... is added)
private void logFiltered(String what,NotificationHistoryDb.Record content){
try{
String app=content.appName!=null&&content.appName.length()>0?content.appName:content.pkg;

String text=content.text;

if(text==null||text.trim().length()==0){
text=content.bigText;
}

if(text==null||text.trim().length()==0){
text=content.title;
}

String snippet=text==null?"":text.replaceAll("\\s+"," ").trim();

if(snippet.length()>160){
snippet=snippet.substring(0,160)+"...";
}

AppLog.w("[INFO] [NotificationHistoryService] "+what+" - "+app+": \""+snippet+"\"");
}catch(Exception ignored){
}
}

private static final long DUPLICATE_MS=60000L;

private static boolean isWhatsApp(String pkg){
return "com.whatsapp".equals(pkg)||"com.whatsapp.w4b".equals(pkg);
}

private boolean hasPicture(Notification n){
try{
return n!=null&&findPicture(n)!=null;
}catch(Throwable t){
return false;
}
}

/** Every readable part of the notification: app, title, texts, lines, ticker, messages. */
private boolean matchesPhraseFilter(StatusBarNotification sbn,NotificationHistoryDb.Record content){
StringBuilder all=new StringBuilder();

all.append(content.pkg).append('\n').append(content.appName).append('\n');
all.append(content.title).append('\n').append(content.text).append('\n').append(content.bigText).append('\n');

Notification n=sbn.getNotification();

if(n!=null){
if(n.tickerText!=null){
all.append(n.tickerText).append('\n');
}

Bundle extras=n.extras;

if(extras!=null){
String[] keys=new String[]{
"android.title","android.title.big","android.text","android.bigText","android.subText",
"android.infoText","android.summaryText","android.conversationTitle"
};

for(int i=0;i<keys.length;i++){
all.append(chars(extras,keys[i])).append('\n');
}

try{
CharSequence[] lines=extras.getCharSequenceArray("android.textLines");

if(lines!=null){
for(int i=0;i<lines.length;i++){
if(lines[i]!=null){
all.append(lines[i]).append('\n');
}
}
}

android.os.Parcelable[] messages=extras.getParcelableArray("android.messages");

if(messages!=null){
for(int i=0;i<messages.length;i++){
if(messages[i] instanceof Bundle){
Bundle message=(Bundle)messages[i];
all.append(chars(message,"text")).append('\n');
all.append(chars(message,"sender")).append('\n');
}
}
}
}catch(Exception ignored){
}
}
}

return NotificationHistorySettings.matchesAnyPhrase(this,all.toString());
}

private static boolean same(NotificationHistoryDb.Record a,NotificationHistoryDb.Record b){
return a.title.equals(b.title)&&a.text.equals(b.text)&&a.bigText.equals(b.bigText);
}

// ----- Ongoing notifications -----

private void startOngoing(StatusBarNotification sbn,String key,NotificationHistoryDb.Record content){
NotificationHistoryDb db=NotificationHistoryDb.get(this);
int max=NotificationHistorySettings.getMaxRecords(this);
long now=System.currentTimeMillis();

NotificationHistoryDb.Record first=copy(content);
first.kind=NotificationHistoryDb.KIND_ONGOING_FIRST;
first.posted=now;
first.picture=capturePicture(sbn.getNotification());

ensureAppSaved(db,first.pkg);

Ongoing state=new Ongoing();
state.key=key;
state.pkg=first.pkg;
state.latest=content;
state.latestTime=now;
state.latestSbn=sbn;
state.firstRowId=db.insertRecord(first,max);

ongoing.put(key,state);
}

/** Writes the latest version of one ongoing notification (insert the first time, update after that). */
private void flushOne(Ongoing state){
if(state.latestRowId>=0&&!state.dirty){
return;
}

if(NotificationHistorySettings.isExcluded(this,state.pkg)){
return;
}

NotificationHistoryDb db=NotificationHistoryDb.get(this);
int max=NotificationHistorySettings.getMaxRecords(this);

NotificationHistoryDb.Record latest=copy(state.latest);
latest.kind=NotificationHistoryDb.KIND_ONGOING_LATEST;
latest.posted=state.latestTime;
latest.picture=capturePicture(state.latestSbn==null?null:state.latestSbn.getNotification());

ensureAppSaved(db,latest.pkg);

if(state.latestRowId>=0){
if(db.updateRecord(state.latestRowId,latest)<=0){
// The row was trimmed away in the meantime
state.latestRowId=db.insertRecord(latest,max);
}
}else{
state.latestRowId=db.insertRecord(latest,max);
}

state.dirty=false;
}

private void flushAll(){
ArrayList<Ongoing> states=new ArrayList<Ongoing>(ongoing.values());

for(int i=0;i<states.size();i++){
try{
flushOne(states.get(i));
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Could not save an ongoing notification: "+t.getClass().getSimpleName()+"...");
}
}
}

/** The on/off switch or the apps selection changed. */
private void applySettingsChange(){
if(!isEnabled()){
// Save what is pending, then forget the ongoing notifications
flushAll();
ongoing.clear();
return;
}

// Apps that were unchecked: their pending ongoing notifications are dropped, not saved
Iterator<Map.Entry<String,Ongoing>> it=ongoing.entrySet().iterator();

while(it.hasNext()){
Ongoing state=it.next().getValue();

if(NotificationHistorySettings.isExcluded(this,state.pkg)){
it.remove();
}
}

// Ongoing notifications that are showing right now start a new pair
scanActiveOngoing();
}

/** The first record of an ongoing notification starts when the listener connects (or the switch is turned on). */
private void scanActiveOngoing(){
if(!connected||!isEnabled()){
return;
}

StatusBarNotification[] active=null;

try{
active=getActiveNotifications();
}catch(Exception e){
active=null;
}

if(active==null){
return;
}

for(int i=0;i<active.length;i++){
StatusBarNotification sbn=active[i];

try{
if(sbn==null||sbn.getNotification()==null||!isOngoingNotification(sbn.getNotification())){
continue;
}

String pkg=sbn.getPackageName();

if(pkg==null||NotificationHistorySettings.isExcluded(this,pkg)){
continue;
}

String key=makeKey(sbn);

if(ongoing.containsKey(key)){
continue;
}

NotificationHistoryDb.Record content=readContent(sbn);

if(content!=null){
startOngoing(sbn,key,content);
}
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Could not read an active notification: "+t.getClass().getSimpleName()+"...");
}
}
}

// ===================== Reading a notification =====================

private static NotificationHistoryDb.Record copy(NotificationHistoryDb.Record r){
NotificationHistoryDb.Record c=new NotificationHistoryDb.Record();
c.id=r.id;
c.pkg=r.pkg;
c.appName=r.appName;
c.title=r.title;
c.text=r.text;
c.bigText=r.bigText;
c.posted=r.posted;
c.key=r.key;
c.kind=r.kind;
c.picture=r.picture;
return c;
}

private static String chars(Bundle extras,String name){
try{
CharSequence value=extras.getCharSequence(name);
return value==null?"":value.toString().trim();
}catch(Exception e){
return "";
}
}

/** Title, text and big text of a notification, or null if it has none of them. */
private NotificationHistoryDb.Record readContent(StatusBarNotification sbn){
Notification n=sbn.getNotification();
Bundle extras=n.extras;

if(extras==null){
return null;
}

String title=chars(extras,Notification.EXTRA_TITLE);

if(title.length()==0){
title=chars(extras,"android.title.big");
}

String text=chars(extras,Notification.EXTRA_TEXT);
String big=chars(extras,Notification.EXTRA_BIG_TEXT);

if(big.length()==0){
try{
CharSequence[] lines=extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);

if(lines!=null&&lines.length>0){
StringBuilder joined=new StringBuilder();

for(int i=0;i<lines.length;i++){
if(lines[i]==null){
continue;
}

if(joined.length()>0){
joined.append('\n');
}

joined.append(lines[i].toString());
}

big=joined.toString().trim();
}
}catch(Exception ignored){
}
}

if(text.length()==0&&big.length()==0){
text=chars(extras,Notification.EXTRA_SUB_TEXT);
}

if(big.equals(text)){
big="";
}

if(title.length()==0&&text.length()==0&&big.length()==0){
return null;
}

NotificationHistoryDb.Record r=new NotificationHistoryDb.Record();
r.pkg=sbn.getPackageName();
r.appName=resolveAppName(r.pkg);
r.title=title;
r.text=text;
r.bigText=big;
r.key=makeKey(sbn);
r.posted=System.currentTimeMillis();
return r;
}

private String resolveAppName(String pkg){
String cached=appNames.get(pkg);

if(cached!=null){
return cached;
}

String name=pkg;

try{
PackageManager pm=getPackageManager();
CharSequence label=pm.getApplicationLabel(pm.getApplicationInfo(pkg,0));

if(label!=null&&label.toString().trim().length()>0){
name=label.toString().trim();
}
}catch(Exception ignored){
}

appNames.put(pkg,name);
return name;
}

// ===================== Per-app table =====================

/** Saves the app name and one small icon the first time an app is seen. */
private void ensureAppSaved(NotificationHistoryDb db,String pkg){
if(db.hasApp(pkg)){
return;
}

byte[] icon=null;

try{
Drawable drawable=getPackageManager().getApplicationIcon(pkg);
Bitmap bitmap=drawableToBitmap(drawable,APP_ICON_SIDE);

if(bitmap!=null){
ByteArrayOutputStream out=new ByteArrayOutputStream();
bitmap.compress(Bitmap.CompressFormat.PNG,100,out);
icon=out.toByteArray();
}
}catch(Throwable ignored){
}

db.saveApp(pkg,resolveAppName(pkg),icon);
}

// ===================== Pictures =====================

/**
 * Takes the big picture (or the large icon) from the notification itself, shrinks it, and saves it
 * as a small WebP file in the app's private storage. Nothing is ever downloaded: if the picture is
 * only a link that cannot be read, nothing is saved. Returns the file name or null.
 */
private String capturePicture(Notification n){
if(n==null||!NotificationHistorySettings.isSavePictures(this)){
return null;
}

try{
Bitmap picture=findPicture(n);

if(picture==null){
return null;
}

Bitmap small=shrink(picture,PICTURE_MAX_SIDE);

if(small==null){
return null;
}

NotificationHistoryDb db=NotificationHistoryDb.get(this);
String name=db.newPictureName();
boolean ok=false;
FileOutputStream out=new FileOutputStream(db.pictureFile(name));

try{
ok=small.compress(webpFormat(),PICTURE_QUALITY,out);
out.flush();
}finally{
out.close();
}

if(!ok){
db.deletePictureFile(name);
return null;
}

return name;
}catch(Throwable t){
return null;
}
}

@SuppressWarnings("deprecation")
private static Bitmap.CompressFormat webpFormat(){
if(Build.VERSION.SDK_INT>=30){
try{
return Bitmap.CompressFormat.valueOf("WEBP_LOSSY");
}catch(Exception ignored){
}
}

return Bitmap.CompressFormat.WEBP;
}

private Bitmap findPicture(Notification n){
Bundle extras=n.extras;
Bitmap bitmap=null;

if(extras!=null){
bitmap=toBitmap(extras.get(Notification.EXTRA_PICTURE));

if(bitmap==null&&Build.VERSION.SDK_INT>=31){
bitmap=toBitmap(extras.get("android.pictureIcon"));
}

if(bitmap==null){
bitmap=toBitmap(extras.get(Notification.EXTRA_LARGE_ICON));
}
}

if(bitmap==null&&Build.VERSION.SDK_INT>=23){
bitmap=largeIconToBitmap(n);
}

return bitmap;
}

private Bitmap largeIconToBitmap(Notification n){
try{
return toBitmap(n.getLargeIcon());
}catch(Throwable t){
return null;
}
}

private Bitmap toBitmap(Object value){
if(value instanceof Bitmap){
return (Bitmap)value;
}

if(Build.VERSION.SDK_INT>=23&&value instanceof Icon){
try{
// Reads only resources and local content; a web link cannot be loaded here
Drawable drawable=((Icon)value).loadDrawable(this);
return drawable==null?null:drawableToBitmap(drawable,PICTURE_MAX_SIDE);
}catch(Throwable t){
return null;
}
}

return null;
}

private static Bitmap drawableToBitmap(Drawable drawable,int maxSide){
if(drawable==null){
return null;
}

int width=drawable.getIntrinsicWidth();
int height=drawable.getIntrinsicHeight();

if(width<=0||height<=0){
width=maxSide;
height=maxSide;
}

float scale=Math.min(1f,(float)maxSide/(float)Math.max(width,height));
int targetWidth=Math.max(1,Math.round(width*scale));
int targetHeight=Math.max(1,Math.round(height*scale));

Bitmap bitmap=Bitmap.createBitmap(targetWidth,targetHeight,Bitmap.Config.ARGB_8888);
Canvas canvas=new Canvas(bitmap);

drawable.setBounds(0,0,targetWidth,targetHeight);
drawable.draw(canvas);

return bitmap;
}

private static Bitmap shrink(Bitmap source,int maxSide){
Bitmap bitmap=source;

// Hardware bitmaps cannot be scaled directly
if("HARDWARE".equals(String.valueOf(bitmap.getConfig()))){
bitmap=bitmap.copy(Bitmap.Config.ARGB_8888,false);

if(bitmap==null){
return null;
}
}

int width=bitmap.getWidth();
int height=bitmap.getHeight();
int longest=Math.max(width,height);

if(longest<=maxSide){
return bitmap;
}

float scale=(float)maxSide/(float)longest;

return Bitmap.createScaledBitmap(
bitmap,
Math.max(1,Math.round(width*scale)),
Math.max(1,Math.round(height*scale)),
true
);
}
}
