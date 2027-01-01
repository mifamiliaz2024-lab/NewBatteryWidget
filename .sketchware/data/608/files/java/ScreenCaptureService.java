package com.mifamiliaz.nbw3;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.util.DisplayMetrics;
import android.view.WindowManager;

import java.nio.ByteBuffer;

/**
 * Keeps one screen capture (MediaProjection) alive after the user allowed it once, so the
 * Floating Multi-action Button can take a screenshot at any time. Android 14 and newer do not let one
 * permission start several captures, so the capture stays open and the latest picture is read on demand.
 * It is stopped when the Floating Multi-action Button is turned off.
 */
public class ScreenCaptureService extends Service{

public interface Listener{
void onReady();
void onDenied();
}

public static final String EXTRA_CODE="capture_code";
public static final String EXTRA_DATA="capture_data";

private static final String CHANNEL_ID="screen_capture";
private static final int NOTIFICATION_ID=4821;

// The notification of BatteryForegroundService (its NOTIFICATION_ID): shared, so no extra notification appears
private static final int SHARED_NOTIFICATION_ID=1001;
private boolean sharingNotification=false;

private static volatile ScreenCaptureService instance;
private static Listener listener;

private final Handler mainHandler=new Handler(Looper.getMainLooper());
private final Object lock=new Object();

// Set when the capture is being stopped: a screenshot that is waiting for a picture gives up at once, so stopping
// does not wait for it (and the main thread is not held up by the lock)
private volatile boolean stopping=false;

private MediaProjection projection;
private MediaProjection.Callback projectionCallback;
private VirtualDisplay display;
private ImageReader reader;
private int width;
private int height;
private int dpi;

// Pixel check: how the screen looked under the floating button before it was hidden
private static final int GRID=8;
private static final long CHANGE_TIMEOUT_MS=500;
// The last picture: a still screen sends no new picture, so "as is" screenshots can reuse it
private Bitmap lastBitmap;
private int[] referencePixels;
private Rect referenceRegion;

// ===================== Used by the Floating Multi-action Button =====================

public static boolean isReady(){
ScreenCaptureService s=instance;
return s!=null&&s.display!=null;
}

/** Called once when the capture is running, or when the permission was refused. */
public static void setListener(Listener l){
listener=l;
}

public static void notifyDenied(){
Listener l=listener;
listener=null;

if(l!=null){
l.onDenied();
}
}

public static void stop(Context context){
try{
context.stopService(new Intent(context,ScreenCaptureService.class));
}catch(Exception ignored){
}
}

/**
 * Call BEFORE hiding the floating button: remembers how the screen looks where the button is
 * (region in screen pixels). Blocks briefly: call it from a background thread, or a short main thread call.
 */
public static void prepareReference(Rect region){
ScreenCaptureService s=instance;

if(s!=null){
s.makeReference(region);
}
}

/** Takes the screenshot and saves it. Blocks: call it from a background thread. */
public static ScreenshotTools.Result capture(Context context){
ScreenCaptureService s=instance;

if(s==null||s.display==null){
return ScreenshotTools.Result.fail("Screen capture is not running");
}

return s.captureNow(context,false);
}

/**
 * Takes the screenshot of the screen as it is now (nothing hidden, no waiting for a change).
 * If the screen has not changed since the last picture, that last picture is used.
 */
public static ScreenshotTools.Result captureAsIs(Context context){
ScreenCaptureService s=instance;

if(s==null||s.display==null){
return ScreenshotTools.Result.fail("Screen capture is not running");
}

return s.captureNow(context,true);
}

// ===================== Service =====================

@Override
public IBinder onBind(Intent intent){
return null;
}

@Override
public int onStartCommand(Intent intent,int flags,int startId){
if(intent==null||!intent.hasExtra(EXTRA_CODE)){
stopSelf();
return START_NOT_STICKY;
}

try{
startInForeground();
startProjection(intent.getIntExtra(EXTRA_CODE,0),(Intent)intent.getParcelableExtra(EXTRA_DATA));
}catch(Throwable t){
AppLog.w("[ERROR] [ScreenCapture] Could not start: "+t.getClass().getSimpleName()+": "+t.getMessage());
notifyDenied();
stopSelf();
}

return START_NOT_STICKY;
}

@Override
public void onDestroy(){
release();
instance=null;

try{
if(sharingNotification&&BatteryForegroundService.isRunning()){
// The notification belongs to the app's other foreground service: leave it showing
// (when that service is gone, nobody owns it any more and it is removed with the capture)
if(Build.VERSION.SDK_INT>=24){
stopForeground(Service.STOP_FOREGROUND_DETACH);
}else{
stopForeground(false);
}
}else{
stopForeground(true);
}
}catch(Exception ignored){
}

super.onDestroy();
}

private void startInForeground(){
NotificationManager nm=(NotificationManager)getSystemService(Context.NOTIFICATION_SERVICE);

// Preferred: use the notification the app's own foreground service is already showing
Notification shared=null;

if(Build.VERSION.SDK_INT>=23&&nm!=null){
try{
StatusBarNotification[] active=nm.getActiveNotifications();

for(int i=0;i<active.length;i++){
if(active[i].getId()==SHARED_NOTIFICATION_ID&&getPackageName().equals(active[i].getPackageName())){
shared=active[i].getNotification();
break;
}
}
}catch(Exception ignored){
}
}

if(shared!=null){
sharingNotification=true;

if(Build.VERSION.SDK_INT>=29){
startForeground(SHARED_NOTIFICATION_ID,shared,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
}else{
startForeground(SHARED_NOTIFICATION_ID,shared);
}
return;
}

// The app's own foreground service is not running: a minimal notification of our own (silent, no status bar icon)
sharingNotification=false;
Notification.Builder builder;

if(Build.VERSION.SDK_INT>=26){
if(nm!=null){
nm.createNotificationChannel(new NotificationChannel(CHANNEL_ID,"Screenshots",NotificationManager.IMPORTANCE_MIN));
}
builder=new Notification.Builder(this,CHANNEL_ID);
}else{
builder=new Notification.Builder(this);
}

builder.setSmallIcon(android.R.drawable.ic_menu_camera)
.setContentTitle("Screenshots are ready")
.setContentText("Turn off the Floating Multi-action Button to stop the screen capture.")
.setOngoing(true);

Notification notification=builder.build();

if(Build.VERSION.SDK_INT>=29){
startForeground(NOTIFICATION_ID,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
}else{
startForeground(NOTIFICATION_ID,notification);
}
}

private void startProjection(int code,Intent data){
MediaProjectionManager manager=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);

release();
stopping=false;

projection=manager.getMediaProjection(code,data);

if(projection==null){
throw new IllegalStateException("No projection");
}

// Android 14 wants the callback before the display is made
projectionCallback=new MediaProjection.Callback(){
@Override
public void onStop(){
mainHandler.post(new Runnable(){
@Override
public void run(){
stopSelf();
}
});
}
};
projection.registerCallback(projectionCallback,mainHandler);

DisplayMetrics metrics=realMetrics();
width=metrics.widthPixels;
height=metrics.heightPixels;
dpi=metrics.densityDpi;

reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
display=projection.createVirtualDisplay(
"nbw3-screenshot",
width,
height,
dpi,
DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
reader.getSurface(),
null,
null
);

instance=this;
AppLog.w("[INFO] [ScreenCapture] Capture is running ("+width+"x"+height+")");

Listener l=listener;
listener=null;

if(l!=null){
l.onReady();
}
}

private void release(){
stopping=true;

synchronized(lock){
forgetLastBitmap();

try{
if(display!=null){
display.release();
}
}catch(Exception ignored){
}
display=null;

try{
if(reader!=null){
reader.close();
}
}catch(Exception ignored){
}
reader=null;

try{
if(projection!=null){
if(projectionCallback!=null){
projection.unregisterCallback(projectionCallback);
}
projection.stop();
}
}catch(Exception ignored){
}
projection=null;
projectionCallback=null;
}
}

private DisplayMetrics realMetrics(){
DisplayMetrics metrics=new DisplayMetrics();
WindowManager wm=(WindowManager)getSystemService(Context.WINDOW_SERVICE);
wm.getDefaultDisplay().getRealMetrics(metrics);
return metrics;
}

// ===================== Pixel check =====================

private void makeReference(Rect region){
synchronized(lock){
referencePixels=null;
referenceRegion=null;

if(reader==null||region==null||region.isEmpty()){
return;
}

Image image=null;

try{
image=reader.acquireLatestImage();

if(image!=null){
referencePixels=sample(image,region);
referenceRegion=new Rect(region);
}
}catch(Throwable t){
referencePixels=null;
referenceRegion=null;
}finally{
if(image!=null){
image.close();
}
}
}
}

/** GRID x GRID colors spread over the region (clipped to the picture). */
private static int[] sample(Image image,Rect region){
Image.Plane plane=image.getPlanes()[0];
ByteBuffer buffer=plane.getBuffer();
int pixelStride=plane.getPixelStride();
int rowStride=plane.getRowStride();
int w=image.getWidth();
int h=image.getHeight();

int left=Math.max(0,region.left);
int top=Math.max(0,region.top);
int right=Math.min(w-1,region.right-1);
int bottom=Math.min(h-1,region.bottom-1);

int[] out=new int[GRID*GRID];

if(right<left||bottom<top){
return out;
}

for(int iy=0;iy<GRID;iy++){
int y=top+(bottom-top)*iy/(GRID-1);

for(int ix=0;ix<GRID;ix++){
int x=left+(right-left)*ix/(GRID-1);
int offset=y*rowStride+x*pixelStride;
out[iy*GRID+ix]=((buffer.get(offset)&0xFF)<<16)|((buffer.get(offset+1)&0xFF)<<8)|(buffer.get(offset+2)&0xFF);
}
}

return out;
}

/** At least 2 sample points differ clearly: the button is gone (or something else moved there). */
private static boolean changed(int[] now,int[] before){
int different=0;

for(int i=0;i<now.length;i++){
int a=now[i];
int b=before[i];
int diff=Math.abs(((a>>16)&0xFF)-((b>>16)&0xFF))+Math.abs(((a>>8)&0xFF)-((b>>8)&0xFF))+Math.abs((a&0xFF)-(b&0xFF));

if(diff>48){
different++;
}
}

return different>=2;
}

// ===================== Taking the picture =====================

private ScreenshotTools.Result captureNow(Context context,boolean asIs){
Bitmap bitmap=null;
Image image=null;

synchronized(lock){
try{
if(display==null||reader==null){
return ScreenshotTools.Result.fail("Screen capture is not running");
}

// The screen was turned: the capture follows its new size
DisplayMetrics metrics=realMetrics();
if(metrics.widthPixels!=width||metrics.heightPixels!=height){
ImageReader old=reader;
width=metrics.widthPixels;
height=metrics.heightPixels;
dpi=metrics.densityDpi;
referencePixels=null;
referenceRegion=null;
forgetLastBitmap();
reader=ImageReader.newInstance(width,height,PixelFormat.RGBA_8888,3);
display.resize(width,height,dpi);
display.setSurface(reader.getSurface());
old.close();
}

// Pixel check: take the first new picture where the button's area has really changed.
// If it never changes (button over a similar color), the last picture is used after CHANGE_TIMEOUT_MS.
if(referencePixels!=null&&referenceRegion!=null){
long changeEnd=SystemClock.uptimeMillis()+CHANGE_TIMEOUT_MS;

while(!stopping&&SystemClock.uptimeMillis()<changeEnd){
Image next=reader.acquireLatestImage();

if(next==null){
Thread.sleep(10);
continue;
}

if(image!=null){
image.close();
}
image=next;

if(changed(sample(image,referenceRegion),referencePixels)){
break;
}
}

referencePixels=null;
referenceRegion=null;
}

if(image==null){
image=reader.acquireLatestImage();
}
boolean haveLast=asIs&&lastBitmap!=null&&!lastBitmap.isRecycled();
long end=SystemClock.uptimeMillis()+(haveLast?150:2000);

while(image==null&&!stopping&&SystemClock.uptimeMillis()<end){
Thread.sleep(haveLast?10:50);
image=reader.acquireLatestImage();
}

if(image==null&&haveLast){
// Nothing new came: the screen is the same as in the last picture
bitmap=lastBitmap;
return saveAndKeep(context,bitmap);
}

if(image==null){
return ScreenshotTools.Result.fail(stopping?"The screen capture was stopped":"No picture of the screen was received");
}

Image.Plane plane=image.getPlanes()[0];
ByteBuffer buffer=plane.getBuffer();
int pixelStride=plane.getPixelStride();
int rowPadding=plane.getRowStride()-pixelStride*image.getWidth();

Bitmap padded=Bitmap.createBitmap(image.getWidth()+rowPadding/pixelStride,image.getHeight(),Bitmap.Config.ARGB_8888);
padded.copyPixelsFromBuffer(buffer);

if(rowPadding==0){
// No padding at the end of the rows: the picture is used as it is (no second full-size copy)
bitmap=padded;
}else{
bitmap=Bitmap.createBitmap(padded,0,0,image.getWidth(),image.getHeight());
padded.recycle();
}

forgetLastBitmap();
lastBitmap=bitmap;

// The picture is copied out: the reader's buffer is given back before the (slower) saving
image.close();
image=null;

// Saved while the lock is still held: the capture cannot be released, and lastBitmap cannot be recycled,
// while the picture is being compressed
return saveAndKeep(context,bitmap);
}catch(Throwable t){
return ScreenshotTools.Result.fail(t.getClass().getSimpleName()+": "+t.getMessage());
}finally{
if(image!=null){
image.close();
}
}
}
}

/** Saves the picture; it stays in lastBitmap (recycled when the next one replaces it). */
private ScreenshotTools.Result saveAndKeep(Context context,Bitmap bitmap){
return ScreenshotTools.saveJpeg(context,bitmap);
}

private void forgetLastBitmap(){
if(lastBitmap!=null){
try{
lastBitmap.recycle();
}catch(Exception ignored){
}
lastBitmap=null;
}
}
}
