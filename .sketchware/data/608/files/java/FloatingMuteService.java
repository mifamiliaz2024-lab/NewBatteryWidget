package com.mifamiliaz.nbw3;

import android.app.AlertDialog;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Choreographer;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;

/**
 * Floating Multi-action Button ("FMB") overlay.
 *
 * - Press and hold the button for 2 seconds (without moving it): every audio stream that Android
 *   lets this app change is set to 0 and the volumes that were there before are saved.
 * - A short tap while muted puts every saved volume back.
 * - Dragging never mutes or restores anything.
 *
 * The button is one small touchable window; the glow and the ripple rings live in a second,
 * bigger window that cannot be touched, so touches around the button still reach the app below.
 *
 * Needs "Display over other apps". Muting is best-effort: Android may refuse some streams
 * (ring / notification while Do Not Disturb access is missing, voice call on some devices,
 * fixed-volume devices). Streams that could not be silenced are reported, never hidden.
 */
public class FloatingMuteService extends Service {

// ----- Settings you may want to change -----
// Streams that are muted. Turn one off if you do not want it silenced.
public static final boolean MUTE_ALARM_STREAM=true;
public static final boolean MUTE_VOICE_CALL_STREAM=true;

private static final int RIPPLE_EXTRA_DP=26;
// Extra of the intent that opens the app on the Expanded Menu settings
public static final String EXTRA_OPEN_EM_SETTINGS="open_em_settings";

private static final long RIPPLE_PERIOD_MS=2600L;
private static final int RIPPLE_COUNT=3;

// Colors, fill opacity, sizes and the hold time come from "Floating Multi-action Button Settings"
// (Widget Settings page); the defaults are in ExtraSettings.

public static final String PREFS_NAME="floating_mute_prefs";
private static final String KEY_ENABLED="enabled";
private static final String KEY_MUTED="muted";
private static final String KEY_SILENCED_MASK="silenced_mask";
private static final String KEY_SAVED_RINGER="saved_ringer";
private static final String KEY_SAVED_PREFIX="saved_stream_";
private static final String KEY_POS_X="pos_x_fraction";
private static final String KEY_POS_Y="pos_y_fraction";

private static final String ACTION_STOP="com.mifamiliaz.nbw3.FLOATING_MUTE_STOP";
// Sent to the app itself when the button closes by an action, so the switch on the main screen follows
public static final String ACTION_STATE_CHANGED="com.mifamiliaz.nbw3.FLOATING_MUTE_STATE";
private static final String ACTION_REFRESH="com.mifamiliaz.nbw3.FLOATING_MUTE_REFRESH";
private static final String LOG_TAG="[FloatingMute]";

private static final int[] STREAMS=buildStreamList();
private static final String[] STREAM_NAMES=buildStreamNames();

// ----- Public helpers used by MainActivity and BootReceiver -----

public static boolean isEnabledInPrefs(Context context){
return prefs(context).getBoolean(KEY_ENABLED,false);
}

public static void setEnabledInPrefs(Context context,boolean enabled){
prefs(context).edit().putBoolean(KEY_ENABLED,enabled).commit();
}

// Called after the settings were saved: the button picks up new colors right away
public static void refreshSettings(Context context){
if(!isEnabledInPrefs(context)||!canDraw(context)){
return;
}
try{
Intent intent=new Intent(context,FloatingMuteService.class);
intent.setAction(ACTION_REFRESH);
context.startService(intent);
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to refresh: "+e.getMessage());
}
}

public static boolean canDraw(Context context){
if(Build.VERSION.SDK_INT<23){
return true;
}
return Settings.canDrawOverlays(context);
}

public static void start(Context context){
try{
context.startService(new Intent(context,FloatingMuteService.class));
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to start: "+e.getMessage());
}
}

// Stops the overlay. If the sound is muted at that moment it is restored first,
// so the device is never left silent without a button to bring the sound back.
public static void stop(Context context){
try{
Intent intent=new Intent(context,FloatingMuteService.class);
intent.setAction(ACTION_STOP);
context.startService(intent);
}catch(Exception e){
// Service is not running (or cannot be reached): do the cleanup here
try{
restoreVolumesStatic(context);
}catch(Exception ignored){
}
try{
context.stopService(new Intent(context,FloatingMuteService.class));
}catch(Exception ignored){
}
}
}

private static SharedPreferences prefs(Context context){
return context.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
}

private static int[] buildStreamList(){
java.util.ArrayList<Integer> list=new java.util.ArrayList<Integer>();
if(MUTE_VOICE_CALL_STREAM){
list.add(AudioManager.STREAM_VOICE_CALL);
}
list.add(AudioManager.STREAM_SYSTEM);
list.add(AudioManager.STREAM_RING);
list.add(AudioManager.STREAM_MUSIC);
if(MUTE_ALARM_STREAM){
list.add(AudioManager.STREAM_ALARM);
}
list.add(AudioManager.STREAM_NOTIFICATION);
list.add(AudioManager.STREAM_DTMF);
if(Build.VERSION.SDK_INT>=26){
list.add(10); // AudioManager.STREAM_ACCESSIBILITY
}
int[] out=new int[list.size()];
for(int i=0;i<out.length;i++){
out[i]=list.get(i).intValue();
}
return out;
}

private static String[] buildStreamNames(){
String[] out=new String[STREAMS.length];
for(int i=0;i<STREAMS.length;i++){
out[i]=streamName(STREAMS[i]);
}
return out;
}

private static String streamName(int stream){
switch(stream){
case AudioManager.STREAM_VOICE_CALL:
return "Call";
case AudioManager.STREAM_SYSTEM:
return "System";
case AudioManager.STREAM_RING:
return "Ring";
case AudioManager.STREAM_MUSIC:
return "Media";
case AudioManager.STREAM_ALARM:
return "Alarm";
case AudioManager.STREAM_NOTIFICATION:
return "Notification";
case AudioManager.STREAM_DTMF:
return "Dial tones";
default:
return "Accessibility";
}
}

// ----- State -----

private WindowManager windowManager;
private Context overlayHost;

private int windowType(){
return OverlayHost.type(overlayHost!=null?overlayHost:this);
}
private AudioManager audioManager;
private Handler handler;

// The running service, so that the Touch & App Detector can tell it that a volume button was pressed
private static volatile FloatingMuteService activeInstance=null;

/** Window opacity of the button and its ripples to 0 (hide) or 1 (back), for a screenshot. True when they were on screen. Main thread. */
static boolean hideForScreenshot(boolean hide){
FloatingMuteService s=activeInstance;

if(s==null||s.windowManager==null||s.buttonView==null||s.rippleView==null||s.buttonParams==null||s.rippleParams==null){
return false;
}

if(!s.buttonView.isAttachedToWindow()||!s.rippleView.isAttachedToWindow()){
return false;
}

try{
s.buttonParams.alpha=hide?0f:1f;
s.rippleParams.alpha=hide?0f:1f;
s.windowManager.updateViewLayout(s.rippleView,s.rippleParams);
s.windowManager.updateViewLayout(s.buttonView,s.buttonParams);

// The Expanded Menu has its own window: it stays open, but is not in the picture
PieMenuView menu=s.pieView;
if(menu!=null&&menu.isAttachedToWindow()&&menu.getLayoutParams() instanceof WindowManager.LayoutParams){
WindowManager.LayoutParams menuParams=(WindowManager.LayoutParams)menu.getLayoutParams();
menuParams.alpha=hide?0f:1f;
s.windowManager.updateViewLayout(menu,menuParams);
}
return true;
}catch(Throwable t){
return false;
}
}
private SharedPreferences prefs;

private ButtonView buttonView;
private RippleView rippleView;
private WindowManager.LayoutParams buttonParams;
private WindowManager.LayoutParams rippleParams;

private int buttonSizePx;
private int rippleExtraPx;
private int screenW;
private int screenH;

private boolean muted=false;
private boolean screenOn=true;
private boolean receiverRegistered=false;

private final BroadcastReceiver screenReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context context,Intent intent){
if(intent==null||intent.getAction()==null){
return;
}
if(Intent.ACTION_SCREEN_OFF.equals(intent.getAction())){
screenOn=false;
closeMenu(false);
cancelPeek();
updateRipples();
}else if(Intent.ACTION_SCREEN_ON.equals(intent.getAction())){
screenOn=true;
updateRipples();

if(invisibleMode&&!invisiblePreview){
scheduleNextPeek();
}

if(startPeekPending){
handler.postDelayed(startPeek,600L);
}
}
}
};

@Override
public IBinder onBind(Intent intent){
return null;
}

// The overlay button keeps its own text scale when the setting is on
@Override
protected void attachBaseContext(Context newBase){
super.attachBaseContext(TextScale.wrap(newBase));
}

@Override
public void onCreate(){
super.onCreate();
windowManager=(WindowManager)getSystemService(Context.WINDOW_SERVICE);
audioManager=(AudioManager)getSystemService(Context.AUDIO_SERVICE);
handler=new Handler(Looper.getMainLooper());
activeInstance=this;
prefs=prefs(this);
ExtraSettings.init(this);

// Charger state (the ripples of the hidden button fade to red while it is unplugged)
try{
Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
chargerPlugged=battery==null||battery.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED,0)!=0;

IntentFilter powerFilter=new IntentFilter();
powerFilter.addAction(Intent.ACTION_POWER_CONNECTED);
powerFilter.addAction(Intent.ACTION_POWER_DISCONNECTED);
registerReceiver(powerReceiver,powerFilter);
powerReceiverRegistered=true;
}catch(Exception e){
AppLog.w("[WARN] "+LOG_TAG+" Charger state could not be followed: "+e);
}
}

// True while a charger is plugged in
private boolean chargerPlugged=true;
private boolean powerReceiverRegistered=false;

private final BroadcastReceiver powerReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context context,Intent intent){
chargerPlugged=Intent.ACTION_POWER_CONNECTED.equals(intent.getAction());

if(buttonView!=null){
// applyLook hands the new target to the ripples, which fade to it
applyLook();
}
}
};

@Override
public int onStartCommand(Intent intent,int flags,int startId){

if(intent!=null&&ACTION_STOP.equals(intent.getAction())){
shutDown(true);
return START_NOT_STICKY;
}

if(intent!=null&&ACTION_REFRESH.equals(intent.getAction())&&buttonView!=null&&rippleView!=null){
// A new button size needs new windows: build the overlay again (position and mute state are kept)
if(desiredButtonSizePx()!=buttonSizePx){
removeOverlay();

if(!showOverlay()){
shutDown(false);
return START_NOT_STICKY;
}

return START_STICKY;
}

applyLook();
return START_STICKY;
}

// Service came back after the process was killed, or the switch is off: nothing to show
if(!prefs.getBoolean(KEY_ENABLED,false)){
shutDown(true);
return START_NOT_STICKY;
}

// Permission was revoked: switch the feature off cleanly
if(!canDraw(this)){
AppLog.w("[WARN] "+LOG_TAG+" Overlay permission missing; feature turned off");
prefs.edit().putBoolean(KEY_ENABLED,false).commit();
shutDown(true);
return START_NOT_STICKY;
}

// Never create a second overlay
if(buttonView!=null){
return START_STICKY;
}

muted=prefs.getBoolean(KEY_MUTED,false);

if(muted&&externallyRestored()){
// The user raised the volumes by hand while we were not running: do not stay "muted"
AppLog.w("[INFO] "+LOG_TAG+" Volumes were restored outside the app; clearing mute state");
prefs.edit().putBoolean(KEY_MUTED,false).commit();
muted=false;
}

// Closed while hidden: start hidden again, after one peek
boolean startHidden=ExtraSettings.getBool(ExtraSettings.FMB_REMEMBER_HIDDEN)&&prefs.getBoolean(KEY_LAST_HIDDEN,false);
invisibleMode=startHidden;
startPeekPending=startHidden;

if(!showOverlay()){
shutDown(false);
return START_NOT_STICKY;
}

if(startPeekPending){
handler.postDelayed(startPeek,600L);
}

return START_STICKY;
}

@Override
public void onConfigurationChanged(Configuration newConfig){
super.onConfigurationChanged(newConfig);
if(buttonView!=null){
closeMenu(false);
readScreenSize();
applyPositionFromPrefs();
}
}

@Override
public void onDestroy(){
if(activeInstance==this){
activeInstance=null;
}

if(handler!=null){
handler.removeCallbacks(shotTick);
handler.removeCallbacks(shotMenuCloser);
handler.removeCallbacks(copyTick);
handler.removeCallbacks(copyMenuCloser);
}

if(powerReceiverRegistered){
try{
unregisterReceiver(powerReceiver);
}catch(Exception ignored){}

powerReceiverRegistered=false;
}

shotCountdownLeft=-1;
removeOverlay();
ScreenCaptureService.stop(this);
super.onDestroy();
}

// ----- Overlay creation / removal -----

// Button size from the settings (dp), in pixels
private int desiredButtonSizePx(){
float density=getResources().getDisplayMetrics().density;
int sizeDp=invisibleMode?ExtraSettings.getInt(ExtraSettings.FMB_INV_SIZE_DP):ExtraSettings.getInt(ExtraSettings.FMB_BUTTON_SIZE_DP);
return Math.round(sizeDp*density);
}

private void readScreenSize(){
DisplayMetrics metrics=new DisplayMetrics();
windowManager.getDefaultDisplay().getRealMetrics(metrics);
screenW=metrics.widthPixels;
screenH=metrics.heightPixels;
navInsetPx=computeNavInsetPx(metrics.heightPixels);
}

// The height of the navigation bar (3 button / 2 button navigation) or of the gesture area at the bottom of the screen.
// The button is never dragged into it: it would cover the buttons there and could not be used any more.
private int navInsetPx=0;

private int computeNavInsetPx(int realHeight){
int inset=0;

// The part of the screen the apps get is shorter than the real screen when a navigation bar is there
try{
DisplayMetrics app=new DisplayMetrics();
windowManager.getDefaultDisplay().getMetrics(app);
inset=Math.max(0,realHeight-app.heightPixels);
}catch(Throwable ignored){
}

// Android 11 and newer: ask for the navigation bar insets (by reflection, so it also builds with an older android.jar)
if(inset==0&&Build.VERSION.SDK_INT>=30){
try{
Object metricsObj=WindowManager.class.getMethod("getCurrentWindowMetrics").invoke(windowManager);
Object insets=Class.forName("android.view.WindowMetrics").getMethod("getWindowInsets").invoke(metricsObj);
int navType=((Integer)Class.forName("android.view.WindowInsets$Type").getMethod("navigationBars").invoke(null)).intValue();
Object bars=android.view.WindowInsets.class.getMethod("getInsetsIgnoringVisibility",int.class).invoke(insets,Integer.valueOf(navType));
inset=Math.max(inset,Class.forName("android.graphics.Insets").getField("bottom").getInt(bars));
}catch(Throwable ignored){
}
}

// Last resort: the system says it has navigation buttons (and gesture navigation is not on)
if(inset==0){
try{
android.content.res.Resources res=android.content.res.Resources.getSystem();
int showId=res.getIdentifier("config_showNavigationBar","bool","android");
int heightId=res.getIdentifier("navigation_bar_height","dimen","android");
int mode=android.provider.Settings.Secure.getInt(getContentResolver(),"navigation_mode",-1);

if(showId>0&&heightId>0&&res.getBoolean(showId)&&(mode==0||mode==1)){
inset=res.getDimensionPixelSize(heightId);
}
}catch(Throwable ignored){
}
}

// Never more than 80 dp: a wrong answer must not take the whole bottom of the screen
float density=getResources().getDisplayMetrics().density;
return Math.max(0,Math.min(inset,Math.round(80f*density)));
}

private int overlayType(){
if(Build.VERSION.SDK_INT>=26){
return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
}
return WindowManager.LayoutParams.TYPE_PHONE;
}

private boolean showOverlay(){

try{
float density=getResources().getDisplayMetrics().density;
buttonSizePx=desiredButtonSizePx();
rippleExtraPx=Math.round(RIPPLE_EXTRA_DP*density);
readScreenSize();

int rippleSize=buttonSizePx+rippleExtraPx*2;

overlayHost=OverlayHost.context(this,ExtraSettings.FMB_ACCESSIBILITY);
windowManager=OverlayHost.manager(overlayHost);

// Glow + ripples: bigger window, never receives touches
rippleView=new RippleView(this,buttonSizePx,rippleExtraPx);
rippleParams=new WindowManager.LayoutParams(
rippleSize,
rippleSize,
windowType(),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
PixelFormat.TRANSLUCENT
);
rippleParams.gravity=Gravity.TOP|Gravity.START;

// The button itself: exactly as big as the circle
buttonView=new ButtonView(this,buttonSizePx);
buttonParams=new WindowManager.LayoutParams(
buttonSizePx,
buttonSizePx,
windowType(),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
PixelFormat.TRANSLUCENT
);
buttonParams.gravity=Gravity.TOP|Gravity.START;

applyPositionToParams(
prefs.getFloat(KEY_POS_X,0.92f),
prefs.getFloat(KEY_POS_Y,0.35f)
);

// Rebuilt at another size (invisible state): the center of the button stays where it was
if(keepCenterX>=0f){
setButtonPosition(Math.round(keepCenterX-buttonSizePx/2f),Math.round(keepCenterY-buttonSizePx/2f));
keepCenterX=-1f;
keepCenterY=-1f;
}

OverlayHost.add(this,ExtraSettings.FMB_ACCESSIBILITY,rippleView,rippleParams);
OverlayHost.add(this,ExtraSettings.FMB_ACCESSIBILITY,buttonView,buttonParams);

applyLook();

buttonView.setTouchHandler(new TouchHandler());

IntentFilter filter=new IntentFilter();
filter.addAction(Intent.ACTION_SCREEN_OFF);
filter.addAction(Intent.ACTION_SCREEN_ON);
registerReceiver(screenReceiver,filter);
receiverRegistered=true;

android.os.PowerManager pm=(android.os.PowerManager)getSystemService(Context.POWER_SERVICE);
screenOn=pm==null||Build.VERSION.SDK_INT<20||pm.isInteractive();
updateRipples();

AppLog.w("[INFO] "+LOG_TAG+" Overlay shown (muted="+muted+")");
return true;

}catch(Throwable t){
// BadTokenException / SecurityException when the permission disappears, or any window failure
AppLog.w("[ERROR] "+LOG_TAG+" Unable to show overlay: "+t);
removeOverlay();

// Only a missing permission switches the feature off. Any other failure leaves your choice as it is: the button comes
// back the next time the service starts (after a reboot or when you switch it on again)
if(!canDraw(this)){
prefs.edit().putBoolean(KEY_ENABLED,false).commit();
}else{
AppLog.w("[WARN] "+LOG_TAG+" The overlay permission is fine, so the feature stays switched on");
}

return false;
}
}

private void removeOverlay(){

screenshotBusy=false;
shotHidden=false;
closeMenu(false);
volumeLabel=null;
flashRunning=false;
markerPending=false;
removeFlashWindow();

if(handler!=null){
handler.removeCallbacksAndMessages(null);
}

if(receiverRegistered){
try{
unregisterReceiver(screenReceiver);
}catch(Exception ignored){
}
receiverRegistered=false;
}

if(rippleView!=null){
rippleView.stopRipples();
try{
windowManager.removeViewImmediate(rippleView);
}catch(Exception ignored){
}
rippleView=null;
}

if(buttonView!=null){
buttonView.setTouchHandler(null);
try{
windowManager.removeViewImmediate(buttonView);
}catch(Exception ignored){
}
buttonView=null;
}
}

// restoreFirst: put the sound back if we are currently muting it
private void shutDown(boolean restoreFirst){
if(restoreFirst){
try{
restoreVolumesStatic(this);
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Restore on shutdown failed: "+e.getMessage());
}
}
muted=false;
removeOverlay();
stopSelf();
}

// ----- Position -----

// The button and the room around it for the glow and the ripples always stay on the screen: nothing of the button or
// its ripples is cut off at an edge. (The positions are saved as a fraction between the nearest and the farthest spot.)
private int minX(){
return Math.max(0,Math.min(rippleExtraPx,(screenW-buttonSizePx)/2));
}

private int minY(){
return Math.max(0,Math.min(rippleExtraPx,(screenH-buttonSizePx)/2));
}

private int maxX(){
return Math.max(minX(),screenW-buttonSizePx-minX());
}

private int maxY(){
// The room at the bottom for the navigation bar is kept free: the button (and its ripples) stay above it
return Math.max(minY(),screenH-buttonSizePx-minY()-navInsetPx);
}

private void applyPositionToParams(float fx,float fy){
fx=Math.max(0f,Math.min(1f,fx));
fy=Math.max(0f,Math.min(1f,fy));
setButtonPosition(minX()+Math.round(fx*(maxX()-minX())),minY()+Math.round(fy*(maxY()-minY())));
}

private void applyPositionFromPrefs(){
applyPositionToParams(
prefs.getFloat(KEY_POS_X,0.92f),
prefs.getFloat(KEY_POS_Y,0.35f)
);
try{
if(buttonView!=null){
windowManager.updateViewLayout(buttonView,buttonParams);
}
if(rippleView!=null){
windowManager.updateViewLayout(rippleView,rippleParams);
}

if(flashView!=null&&flashParams!=null){
flashParams.x=buttonParams.x;
flashParams.y=buttonParams.y;
windowManager.updateViewLayout(flashView,flashParams);
}
}catch(Exception ignored){
}
}

private void setButtonPosition(int x,int y){
x=Math.max(minX(),Math.min(maxX(),x));
y=Math.max(minY(),Math.min(maxY(),y));
buttonParams.x=x;
buttonParams.y=y;
rippleParams.x=x-rippleExtraPx;
rippleParams.y=y-rippleExtraPx;
}

private void savePosition(){
int rangeX=maxX()-minX();
int rangeY=maxY()-minY();
float fx=rangeX<=0?0f:(float)(buttonParams.x-minX())/(float)rangeX;
float fy=rangeY<=0?0f:(float)(buttonParams.y-minY())/(float)rangeY;
prefs.edit().putFloat(KEY_POS_X,fx).putFloat(KEY_POS_Y,fy).apply();
}

// ----- Ripple / look state -----

// Hold action (none): the button looks and feels muted (colors, no ripples, haptic) but the sound is
// not touched and no toast is shown. It stays that way until the button is tapped again.
private boolean fakeMuted=false;

private void updateRipples(){
if(rippleView==null){
return;
}
boolean showMuted=muted||fakeMuted;
rippleView.setMuted(showMuted);
if(!showMuted&&screenOn&&!menuOpen&&(!invisibleMode||invisiblePreview)){
rippleView.startRipples();
}else{
rippleView.stopRipples();
}
}

// True after the Mute Device Sound slice of the menu muted the device (its label on the button is MDS)
private boolean mdsActive=false;

private void applyMutedLook(){
if(!muted){
mdsActive=false;
}

applyLook();

// The Mute Device Sound slice of the open menu follows (V+ / V- or a tap on the button can switch the mute off)
if(pieView!=null){
pieView.setDeviceMuteIndicator(muted);
}
}

// Initials of an action for the button: Mute Device Sound, Open App, Take Screenshot, Take Screenshot (Root),
// Take Screenshot with FMB, Hide FMB (Button), Copy Screen Text. None has no initials.
private static String actionInitials(int value){
switch(value){
case ExtraSettings.FMB_TAP_MUTE:
return "MDS";
case ExtraSettings.FMB_TAP_OPEN_APP:
return "OA";
case ExtraSettings.FMB_TAP_SCREENSHOT:
return "TS";
case ExtraSettings.FMB_TAP_SCREENSHOT_ROOT:
return "TSR";
case ExtraSettings.FMB_TAP_SCREENSHOT_FMB:
return "TSB";
case ExtraSettings.FMB_TAP_HIDE:
return "TOB";
case ExtraSettings.FMB_TAP_COPY_TEXT:
return "CST";
case ExtraSettings.FMB_TAP_SCREEN_OFF_ROOT:
return "SOR";
case ExtraSettings.FMB_TAP_HOME:
return "HS";
case ExtraSettings.FMB_TAP_VOL_UP:
return "V+";
case ExtraSettings.FMB_TAP_VOL_DOWN:
return "V-";
case ExtraSettings.FMB_TAP_EXPANDED:
return "EM";
case ExtraSettings.FMB_TAP_INVISIBLE:
return "INV";
case ExtraSettings.FMB_TAP_NEXT:
return "NA";
case ExtraSettings.FMB_TAP_PREV:
return "PA";
default:
return null;
}
}

// The text on the button: the custom label when that is switched on (and not empty), otherwise the
// initials of the tap action, else the hold action, else the double tap action, and FMB if all are None
// (but "..." while Next / Previous Action has stepped the tap action onto None)
// The button label in another look: 1 = calligraphy (script), 2 = italics. The label is first turned into small letters (EM becomes em,
// MDS becomes mds, OA becomes oa) and then the letters a to z are changed; digits and signs stay. Unicode keeps a few of these letters in
// another place than the rest of the alphabet (script e, g and o, italic h), so those four are mapped one by one.
// The volume text of the volume slices (like V66%) is not styled.
static String styleLabel(String text,int style){
if(text==null||style<=0||style>2){
return text;
}

String lower=text.toLowerCase(java.util.Locale.ROOT);
StringBuilder out=new StringBuilder(lower.length()*2);

for(int i=0;i<lower.length();i++){
char c=lower.charAt(i);

if(c<'a'||c>'z'){
out.append(c);
continue;
}

int k=c-'a';
int codePoint;

if(style==1){
codePoint=0x1D4B6+k;

if(c=='e'){
codePoint=0x212F;
}else if(c=='g'){
codePoint=0x210A;
}else if(c=='o'){
codePoint=0x2134;
}
}else{
codePoint=0x1D44E+k;

if(c=='h'){
codePoint=0x210E;
}
}

out.appendCodePoint(codePoint);
}

return out.toString();
}

private static String buttonLabel(){
if(ExtraSettings.getBool(ExtraSettings.FMB_LABEL_CUSTOM)){
String chosen=ExtraSettings.getString(ExtraSettings.FMB_LABEL);
StringBuilder clean=new StringBuilder();

if(chosen!=null){
for(int i=0;i<chosen.length()&&clean.length()<3;i++){
char c=chosen.charAt(i);

if(Character.isLetterOrDigit(c)){
clean.append(c);
}
}
}

if(clean.length()>0){
return clean.toString();
}
}

if(ExtraSettings.isStepNone()&&ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION)==ExtraSettings.FMB_TAP_NONE){
return "...";
}

return automaticLabel(
ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION),
ExtraSettings.getInt(ExtraSettings.FMB_HOLD_ACTION),
ExtraSettings.getInt(ExtraSettings.FMB_DOUBLE_TAP_ACTION)
);
}

// Initials of the first action that is not None (tap, then hold, then double tap); FMB if all are None.
// Also used by the Floating Multi-action Button settings to show the current automatic label.
static String automaticLabel(int tapAction,int holdAction,int doubleTapAction){
int[] order=new int[]{tapAction,holdAction,doubleTapAction};

for(int value:order){
String initials=actionInitials(value);

if(initials!=null){
return initials;
}
}

return "FMB";
}

// Reads the colors from the settings and repaints the button for the current state
private void applyLook(){
int opacity=ExtraSettings.getInt(ExtraSettings.FMB_FILL_OPACITY);

int textColor;
int borderColor;
int fillColor;

if(muted||fakeMuted){
textColor=ExtraSettings.getInt(ExtraSettings.FMB_MUTED_TEXT_COLOR);
borderColor=ExtraSettings.getInt(ExtraSettings.FMB_MUTED_BORDER_COLOR);
fillColor=ExtraSettings.getInt(ExtraSettings.FMB_MUTED_FILL_COLOR);
}else{
textColor=ExtraSettings.getInt(ExtraSettings.FMB_NORMAL_TEXT_COLOR);
borderColor=ExtraSettings.getInt(ExtraSettings.FMB_NORMAL_BORDER_COLOR);
fillColor=ExtraSettings.getInt(ExtraSettings.FMB_NORMAL_FILL_COLOR);
}

// While the volume level (V78%) is shown, it has its own text color
if(volumeLabel!=null){
textColor=ExtraSettings.getInt(ExtraSettings.FMB_VOLUME_TEXT_COLOR);
fillColor=ExtraSettings.getInt(ExtraSettings.FMB_VOLUME_FILL_COLOR);
}

int fillAlpha=Math.round(255f*opacity/100f);
fillColor=(fillAlpha<<24)|(fillColor&0x00FFFFFF);

// The volume level (V78%) comes first; after the Mute Device Sound slice the button says MDS until the slice is tapped again
// "Skip the Button label" leaves the button empty; only the volume level still shows
String label=volumeLabel!=null?volumeLabel:(ExtraSettings.getBool(ExtraSettings.FMB_NO_LABEL)?"":styleLabel((mdsActive&&muted)?"MDS":buttonLabel(),ExtraSettings.getInt(ExtraSettings.FMB_LABEL_STYLE)));

if(invisibleMode){
// Invisible state: its own border color, inner fill and label 100% transparent
borderColor=ExtraSettings.getInt(ExtraSettings.FMB_INV_BORDER_COLOR);
fillColor=fillColor&0x00FFFFFF;
label="";
}

if(buttonView!=null){
buttonView.setLook(textColor|0xFF000000,borderColor|0xFF000000,fillColor);

// Hidden state, charger unplugged: the border fades to the unplugged border color, in step with the ripples
buttonView.setBorderFade(
ExtraSettings.getInt(ExtraSettings.FMB_INV_BORDER_UNPLUG_COLOR)|0xFF000000,
invisibleMode&&ExtraSettings.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG)&&!chargerPlugged
);
buttonView.setTextSizePx((volumeLabel!=null?ExtraSettings.getInt(ExtraSettings.FMB_VOLUME_TEXT_SIZE_DP):ExtraSettings.getInt(ExtraSettings.FMB_TEXT_SIZE_DP))*getResources().getDisplayMetrics().density);
buttonView.setLabel(label);
}

if(rippleView!=null){
// Glow and rings: the Ripples color and speed (or the invisible state's own)
rippleView.setColor((invisibleMode?ExtraSettings.getInt(ExtraSettings.FMB_INV_RIPPLE_COLOR):ExtraSettings.getInt(ExtraSettings.FMB_RIPPLE_COLOR))|0xFF000000);
rippleView.setSpeedPercent(invisibleMode?ExtraSettings.getInt(ExtraSettings.FMB_INV_SPEED):ExtraSettings.getInt(ExtraSettings.FMB_RIPPLE_SPEED));

// Hidden state, charger unplugged: the ripples fade to the unplugged color (any color you pick; back again when it is plugged in)
rippleView.setFade(
ExtraSettings.getInt(ExtraSettings.FMB_INV_RIPPLE_UNPLUG_COLOR)|0xFF000000,
invisibleMode&&ExtraSettings.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG)&&!chargerPlugged
);
}

applyInvisibleAlpha();
updateRipples();

if(invisibleMode&&!invisiblePreview){
// (Re)starts the reminder timer: a new "Peek every" value, or the checkbox, takes effect at once
scheduleNextPeek();
}

// The marker of the hidden state shows (or goes away) with the settings
refreshHiddenMarker();
}

// ----- Invisible state (the Expanded Menu's Hide FMB slice) -----
//
// The button shrinks, takes the invisible state colors and speed, its inner fill and label turn 100%
// transparent and the whole button is made invisible (it still takes touches). A tap shows it for a moment,
// a double tap brings everything back. Nothing is saved: the normal settings are never touched, and after
// a restart of the service the button is normal again.

private boolean invisibleMode=false;
private static final String KEY_LAST_HIDDEN="fmb_last_hidden";
private boolean startPeekPending=false;

// One look at the hidden button after a start, like a volume key peek. Waits for the screen to be on.
private final Runnable startPeek=new Runnable(){
@Override
public void run(){
if(!startPeekPending||!screenOn||!invisibleMode||buttonView==null||rippleView==null){
return;
}
startPeekPending=false;
if(invisiblePreview||flashRunning||menuOpen){
return;
}
cancelPeek();
invisiblePreview=true;
updateRipples();
fadeInvisibleTo(1f,null);
handler.removeCallbacks(endInvisiblePreview);
handler.postDelayed(endInvisiblePreview,INV_FADE_MS+ExtraSettings.getInt(ExtraSettings.FMB_INV_PREVIEW_MS));
}
};
private boolean invisiblePreview=false;
private float keepCenterX=-1f;
private float keepCenterY=-1f;

private static final long INV_FADE_MS=300L;

private boolean peekScheduled=false;

// After the Preview time the button fades out again
private final Runnable endInvisiblePreview=new Runnable(){
@Override
public void run(){
hideInvisibleFade();
}
};

// The reminder: now and then the button fades in, stays for the Preview time and fades out
private final Runnable peekRunnable=new Runnable(){
@Override
public void run(){
peekScheduled=false;
autoPeek();
}
};

private void stopInvisibleAnimations(){
if(buttonView!=null){
buttonView.animate().cancel();
}

if(rippleView!=null){
rippleView.animate().cancel();
}
}

// The alpha of the current state, set at once
private void applyInvisibleAlpha(){
stopInvisibleAnimations();

float alpha=(invisibleMode&&!invisiblePreview)?0f:1f;

if(buttonView!=null){
buttonView.setAlpha(alpha);
}

if(rippleView!=null){
rippleView.setAlpha(alpha);
}
}

private void fadeInvisibleTo(float target,final Runnable end){
if(buttonView==null||rippleView==null){
if(end!=null){
end.run();
}
return;
}

stopInvisibleAnimations();

rippleView.animate().alpha(target).setDuration(INV_FADE_MS);
buttonView.animate().alpha(target).setDuration(INV_FADE_MS).withEndAction(new Runnable(){
@Override
public void run(){
if(end!=null){
end.run();
}
}
});
}

// New windows at the size of the current state, around the same center
private void rebuildOverlayKeepingCenter(){
if(buttonView==null||buttonParams==null){
return;
}

keepCenterX=buttonParams.x+buttonSizePx/2f;
keepCenterY=buttonParams.y+buttonSizePx/2f;

removeOverlay();

if(!showOverlay()){
shutDown(false);
}
}

private void enterInvisibleMode(){
if(invisibleMode||buttonView==null){
return;
}

invisibleMode=true;
invisiblePreview=false;
prefs.edit().putBoolean(KEY_LAST_HIDDEN,true).commit();
rebuildOverlayKeepingCenter();
scheduleNextPeek();
showMessage(ExtraSettings.getInt(ExtraSettings.FMB_INV_RESTORE)==1
?"FMB invisible: tap where it was to bring it back"
:"FMB invisible: touch where it was to see it, double tap to bring it back");
}

private void exitInvisibleMode(){
if(!invisibleMode){
return;
}

invisibleMode=false;
invisiblePreview=false;
startPeekPending=false;
prefs.edit().putBoolean(KEY_LAST_HIDDEN,false).commit();

if(handler!=null){
handler.removeCallbacks(endInvisiblePreview);
}

cancelPeek();
cancelFlash();
stopInvisibleAnimations();
rebuildOverlayKeepingCenter();

// The place the button was moved to (also while invisible) is kept
savePosition();
}

// Touching the invisible button: it shows at once (also while it is being moved)
private void showInvisibleNow(){
if(!invisibleMode||buttonView==null||rippleView==null){
return;
}

handler.removeCallbacks(endInvisiblePreview);
cancelPeek();
cancelFlash();

invisiblePreview=true;
stopInvisibleAnimations();
buttonView.setAlpha(1f);
rippleView.setAlpha(1f);
updateRipples();
}

// After the touch is over it stays for the Preview time, then fades out
private void scheduleInvisibleHide(){
if(!invisibleMode){
return;
}

handler.removeCallbacks(endInvisiblePreview);
handler.postDelayed(endInvisiblePreview,ExtraSettings.getInt(ExtraSettings.FMB_INV_PREVIEW_MS));
}

private void hideInvisibleFade(){
if(!invisibleMode){
return;
}

// With flashing on, the box flashes first and the button fades out when that is over
if(startFlashSequence()){
return;
}

fadeOutInvisible();
}

// ----- The flash of the battery percentage / hour of the day, just before the hidden button fades out -----

private int[] flashKinds=new int[2];
private int flashGroups=0;

// The flashes in the order they come: the first group (while the button is still there and fading out), then the second group (after
// it has faded out), then the hour box (when the battery box is on too). Each entry is the box (1 battery, 2 hour) plus 16 for a flash of the second group.
private int[] flashPlan=new int[48];
private int flashPlanLen=0;
private int flashIndex=0;
private boolean flashOn=false;
private boolean flashRunning=false;
private boolean flashFadeDone=false;
private boolean flashFadeScheduled=false;

// When the hidden button is gone completely (uptime in ms): the second group of flashes does not start before that
private long flashFadeEndAt=Long.MAX_VALUE;
private FlashView flashView=null;
private WindowManager.LayoutParams flashParams=null;

// The button starts to fade out while it is still flashing, so the last flashes show after it has gone
private final Runnable flashFadeRunnable=new Runnable(){
@Override
public void run(){
if(invisibleMode){
fadeOutInvisible();
}
}
};

private final Runnable flashRunnable=new Runnable(){
@Override
public void run(){
flashTick();
}
};

private boolean startFlashSequence(){
ExtraSettings.init(this);

boolean percent=ExtraSettings.getBool(ExtraSettings.FMB_INV_FLASH_PCT);
boolean hour=ExtraSettings.getBool(ExtraSettings.FMB_INV_FLASH_HOUR);

if((!percent&&!hour)||buttonView==null){
return false;
}

flashGroups=0;

if(percent){
flashKinds[flashGroups++]=1;
}

if(hour){
flashKinds[flashGroups++]=2;
}

ensureFlashWindow();

if(flashView==null){
return false;
}

flashIndex=0;
flashOn=false;
flashRunning=true;
flashFadeDone=false;

int firstTimes=ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_COUNT);
int secondTimes=ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_AFTER);

// The order: the battery box flashes in the first group (while the button fades out), then in the second group (after it has faded out),
// then the hour box flashes (after the button has faded out: the first group's number of flashes, the second group's colors).
// Every part is optional: with the battery box off, the hour box takes its place in both groups.
flashPlanLen=0;

if(percent){
for(int r=0;r<firstTimes&&flashPlanLen<flashPlan.length;r++){
flashPlan[flashPlanLen++]=1;
}

for(int r=0;r<secondTimes&&flashPlanLen<flashPlan.length;r++){
flashPlan[flashPlanLen++]=1|16;
}

if(hour){
// The hour box flashes as many times as the first group
int hourTimes=firstTimes;

for(int r=0;r<hourTimes&&flashPlanLen<flashPlan.length;r++){
flashPlan[flashPlanLen++]=2|16;
}
}
}else{
for(int r=0;r<firstTimes&&flashPlanLen<flashPlan.length;r++){
flashPlan[flashPlanLen++]=2;
}

for(int r=0;r<secondTimes&&flashPlanLen<flashPlan.length;r++){
flashPlan[flashPlanLen++]=2|16;
}
}

handler.removeCallbacks(flashRunnable);
handler.removeCallbacks(flashFadeRunnable);
handler.post(flashRunnable);

// The fade-out starts this many ms after the first flash (kept inside the range of the setting)
int lead=Math.max(ExtraSettings.minInt(ExtraSettings.FMB_INV_FLASH_LEAD_MS),Math.min(ExtraSettings.maxInt(ExtraSettings.FMB_INV_FLASH_LEAD_MS),ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_LEAD_MS)));
long delay=lead;

flashFadeScheduled=true;
handler.postDelayed(flashFadeRunnable,delay);
flashFadeEndAt=SystemClock.uptimeMillis()+delay+INV_FADE_MS;

return true;
}

// The small + marker: shown while the button is hidden, after the fade-out and all the flashes, so its place can still be seen
private boolean markerWanted(){
return !shotHidden&&invisibleMode&&!invisiblePreview&&!flashRunning&&buttonView!=null&&ExtraSettings.getBool(ExtraSettings.FMB_INV_MARK);
}

// Shows the marker when it is wanted (after the "marker appears" delay counted from the last animation), takes it away when it is not.
// A marker that is already there only gets the new look at once. It never replaces a flash that is still going.
private boolean markerPending=false;

private final Runnable markerRunnable=new Runnable(){
@Override
public void run(){
markerPending=false;

if(markerWanted()){
showMarkerNow();
}
}
};

private void refreshHiddenMarker(){
if(flashRunning){
return;
}

if(!markerWanted()){
if(handler!=null){
handler.removeCallbacks(markerRunnable);
}

markerPending=false;

if(flashView!=null){
removeFlashWindow();
}

return;
}

if(flashView!=null&&flashView.isMarker()){
showMarkerNow();
return;
}

if(!markerPending){
markerPending=true;
int delay=Math.max(ExtraSettings.minInt(ExtraSettings.FMB_INV_MARK_DELAY_MS),Math.min(ExtraSettings.maxInt(ExtraSettings.FMB_INV_MARK_DELAY_MS),ExtraSettings.getInt(ExtraSettings.FMB_INV_MARK_DELAY_MS)));
handler.postDelayed(markerRunnable,delay);
}
}

// The marker's border and + color: its own color for the plugged in or the unplugged state
private int markColorNow(){
return ExtraSettings.getInt(chargerPlugged?ExtraSettings.FMB_INV_MARK_COLOR:ExtraSettings.FMB_INV_MARK_UNPLUG_COLOR);
}

private void showMarkerNow(){
ensureFlashWindow();

if(flashView==null){
return;
}

float density=getResources().getDisplayMetrics().density;

flashView.showMarker(
12f*density,
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_BORDER_DP)*density,
markColorNow(),
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_BG_COLOR),
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_BG_OPACITY),
ExtraSettings.getInt(ExtraSettings.FMB_INV_MARK_OPACITY)
);
}

private void ensureFlashWindow(){
if(flashView!=null||windowManager==null||buttonParams==null){
return;
}

try{
flashView=new FlashView(this);
flashParams=new WindowManager.LayoutParams(
buttonSizePx,
buttonSizePx,
windowType(),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
PixelFormat.TRANSLUCENT
);
flashParams.gravity=Gravity.TOP|Gravity.START;
flashParams.x=buttonParams.x;
flashParams.y=buttonParams.y;
OverlayHost.add(this,ExtraSettings.FMB_ACCESSIBILITY,flashView,flashParams);
}catch(Throwable t){
flashView=null;
}
}

private void removeFlashWindow(){
if(flashView!=null){
try{
windowManager.removeViewImmediate(flashView);
}catch(Exception ignored){
}

flashView=null;
}
}

// On for the time between flashes, off for the same time; the battery percentage first, then the hour of the day
private void flashTick(){
if(!invisibleMode||buttonView==null||flashView==null){
cancelFlash();
return;
}

long gap=ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_GAP_MS);
float density=getResources().getDisplayMetrics().density;

if(!flashOn){
int entry=flashPlan[flashIndex];
int kind=entry&15;
String text=kind==1?batteryPercentText():hourText();

// The second group of flashes (after the button has faded out) has its own color, except its very first flash when the group
// has more than one: that one still has the color of the first group (with only one flash in the group, it has its own color)
boolean lateFlash=(entry&16)!=0;

if(lateFlash&&(flashIndex==0||(flashPlan[flashIndex-1]&16)==0)&&ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_AFTER)>1){
lateFlash=false;
}

// Each group has its own text and border color (and its own "follow the ripples color" box) for the plugged in and for the unplugged state
boolean unpluggedNow=!chargerPlugged;
int followId;
int colorId;

if(lateFlash){
followId=unpluggedNow?ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW:ExtraSettings.FMB_INV_FLASH_AFTER_FOLLOW;
colorId=unpluggedNow?ExtraSettings.FMB_INV_FLASH_AFTER_UNPLUG_COLOR:ExtraSettings.FMB_INV_FLASH_AFTER_COLOR;
}else{
followId=unpluggedNow?ExtraSettings.FMB_INV_FLASH_UNPLUG_FOLLOW:ExtraSettings.FMB_INV_FLASH_FOLLOW;
colorId=unpluggedNow?ExtraSettings.FMB_INV_FLASH_UNPLUG_COLOR:ExtraSettings.FMB_INV_FLASH_COLOR;
}

int flashColorNow=ExtraSettings.getBool(followId)?followRipplesColor():ExtraSettings.getInt(colorId);

flashView.showFlash(
kind,
text,
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_SIZE_DP)*density,
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_BORDER_DP)*density,
flashColorNow,
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_BG_COLOR),
ExtraSettings.getInt(ExtraSettings.FMB_INV_FLASH_BG_OPACITY)
);

flashOn=true;
handler.postDelayed(flashRunnable,gap);
return;
}

flashView.clearFlash();
flashOn=false;
flashIndex++;

if(flashIndex>=flashPlanLen){
// Done
flashRunning=false;
flashView.clearFlash();

// With the marker on, the window stays for it once the button is gone completely
if(flashFadeDone&&markerWanted()){
refreshHiddenMarker();
}else{
removeFlashWindow();
}

// (when the fade-out is still going, its end schedules the next reminder)
if(flashFadeDone){
scheduleNextPeek();
}

return;
}

long wait=gap;

if((flashPlan[flashIndex]&16)!=0&&(flashPlan[flashIndex-1]&16)==0){
// The second group does not begin before the button has faded out completely
wait=Math.max(gap,flashFadeEndAt-SystemClock.uptimeMillis());
}

handler.postDelayed(flashRunnable,wait);
}

// The ripples color of the moment: the hidden button's Ripples color, or the Unplugged ripples color while the charger is
// unplugged and that fade is on (the same rule the ripples themselves follow)
private int followRipplesColor(){
boolean unplugged=ExtraSettings.getBool(ExtraSettings.FMB_INV_RIPPLE_UNPLUG)&&!chargerPlugged;

return ExtraSettings.getInt(unplugged?ExtraSettings.FMB_INV_RIPPLE_UNPLUG_COLOR:ExtraSettings.FMB_INV_RIPPLE_COLOR);
}

// Stops the flashing at once (a touch, leaving the hidden state)
private void cancelFlash(){
if(handler!=null){
handler.removeCallbacks(flashRunnable);
handler.removeCallbacks(flashFadeRunnable);
handler.removeCallbacks(markerRunnable);
}

markerPending=false;
flashOn=false;
flashRunning=false;

if(flashView!=null){
flashView.clearFlash();
removeFlashWindow();
}
}

private String batteryPercentText(){
try{
Intent battery=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));

if(battery!=null){
int level=battery.getIntExtra("level",-1);
int scale=battery.getIntExtra("scale",100);

if(level>=0&&scale>0){
return String.valueOf(Math.round(level*100f/scale));
}
}
}catch(Exception ignored){}

return "--";
}

// The hour of the day the way the phone shows it: 13 (24 hour clock) or 1 (12 hour clock)
private String hourText(){
java.util.Calendar now=java.util.Calendar.getInstance();

if(android.text.format.DateFormat.is24HourFormat(this)){
return String.format(java.util.Locale.US,"%02d",now.get(java.util.Calendar.HOUR_OF_DAY));
}

int hour=now.get(java.util.Calendar.HOUR);
return String.valueOf(hour==0?12:hour);
}

private void fadeOutInvisible(){
fadeInvisibleTo(0f,new Runnable(){
@Override
public void run(){
invisiblePreview=false;
updateRipples();
flashFadeDone=true;

// While the last flashes are still going, the end of the flashing schedules the next reminder (and shows the marker)
if(!flashRunning){
scheduleNextPeek();
refreshHiddenMarker();
}
}
});
}

private void cancelPeek(){
peekScheduled=false;

if(handler!=null){
handler.removeCallbacks(peekRunnable);
}
}

// The next reminder comes the "Peek every" time after the last one has faded out
private void scheduleNextPeek(){
cancelPeek();

if(!invisibleMode||!ExtraSettings.getBool(ExtraSettings.FMB_INV_REMIND)||!screenOn){
return;
}

peekScheduled=true;
handler.postDelayed(peekRunnable,ExtraSettings.getInt(ExtraSettings.FMB_INV_PEEK_MS));
}

private void autoPeek(){
if(!invisibleMode||!ExtraSettings.getBool(ExtraSettings.FMB_INV_REMIND)||!screenOn){
return;
}

if(invisiblePreview){
// Being touched right now: the end of that preview schedules the next reminder
return;
}

if(menuOpen){
scheduleNextPeek();
return;
}

cancelFlash();

invisiblePreview=true;
updateRipples();
fadeInvisibleTo(1f,null);

handler.removeCallbacks(endInvisiblePreview);
handler.postDelayed(endInvisiblePreview,INV_FADE_MS+ExtraSettings.getInt(ExtraSettings.FMB_INV_PREVIEW_MS));
}

/**
 * A volume button was pressed (told by the Touch & App Detector, once per press). The hidden button peeks once,
 * when "Peek once when a volume button is pressed" is on. Safe to call from any thread, and at any time.
 */
public static void volumeKeyPressed(){
final FloatingMuteService service=activeInstance;

if(service==null||service.handler==null){
return;
}

service.handler.post(new Runnable(){
@Override
public void run(){
service.peekFromVolumeKey();
}
});
}

private void peekFromVolumeKey(){
if(shotHidden){
return;
}

if(!invisibleMode||!screenOn||buttonView==null||rippleView==null||!ExtraSettings.getBool(ExtraSettings.FMB_INV_PEEK_VOLUME)){
return;
}

// Already peeking (a reminder, an earlier press or a touch preview, up to the end of its fade out), the flashes are still going
// or the menu is open: nothing new starts, so the presses never pile up
if(invisiblePreview||flashRunning||menuOpen){
return;
}

// The reminder timer starts again when this peek has faded out
cancelPeek();

invisiblePreview=true;
updateRipples();
fadeInvisibleTo(1f,null);

handler.removeCallbacks(endInvisiblePreview);
handler.postDelayed(endInvisiblePreview,INV_FADE_MS+ExtraSettings.getInt(ExtraSettings.FMB_INV_PREVIEW_MS));
}

// ----- Touch handling -----

// What a tap, hold or double tap can do (the numbers in Widget Settings are turned into these)
private static final int ACT_NONE=0;
private static final int ACT_MUTE=1;
private static final int ACT_OPEN_APP=2;
private static final int ACT_HIDE=3;
private static final int ACT_LOOK=4;
private static final int ACT_SHOT=5;
private static final int ACT_SHOT_ROOT=6;
private static final int ACT_SHOT_FMB=7;
private static final int ACT_COPY_TEXT=8;
private static final int ACT_SCREEN_OFF=9;
private static final int ACT_HOME=10;
private static final int ACT_NEXT=11;
private static final int ACT_PREV=12;
private static final int ACT_VOL_UP=13;
private static final int ACT_VOL_DOWN=14;
private static final int ACT_EXPANDED=15;
private static final int ACT_INVISIBLE=16;

/** The tap, hold and double tap lists are the same: None, Mute Device Sound, Open App, Take Screenshot, Take Screenshot (Root), Take Screenshot with FMB, Hide FMB, Copy Screen Text. */
private static int toAct(int value){
switch(value){
case ExtraSettings.FMB_TAP_MUTE:
return ACT_MUTE;
case ExtraSettings.FMB_TAP_OPEN_APP:
return ACT_OPEN_APP;
case ExtraSettings.FMB_TAP_SCREENSHOT:
return ACT_SHOT;
case ExtraSettings.FMB_TAP_SCREENSHOT_ROOT:
return ACT_SHOT_ROOT;
case ExtraSettings.FMB_TAP_SCREENSHOT_FMB:
return ACT_SHOT_FMB;
case ExtraSettings.FMB_TAP_HIDE:
return ACT_HIDE;
case ExtraSettings.FMB_TAP_COPY_TEXT:
return ACT_COPY_TEXT;
case ExtraSettings.FMB_TAP_SCREEN_OFF_ROOT:
return ACT_SCREEN_OFF;
case ExtraSettings.FMB_TAP_HOME:
return ACT_HOME;
case ExtraSettings.FMB_TAP_VOL_UP:
return ACT_VOL_UP;
case ExtraSettings.FMB_TAP_VOL_DOWN:
return ACT_VOL_DOWN;
case ExtraSettings.FMB_TAP_EXPANDED:
return ACT_EXPANDED;
case ExtraSettings.FMB_TAP_INVISIBLE:
return ACT_INVISIBLE;
case ExtraSettings.FMB_TAP_NEXT:
return ACT_NEXT;
case ExtraSettings.FMB_TAP_PREV:
return ACT_PREV;
default:
return ACT_NONE;
}
}

private static int tapToAct(int value){
return toAct(value);
}

/** None as hold action only changes the colors (until the next tap). */
private static int holdToAct(int value){
int act=toAct(value);
return act==ACT_NONE?ACT_LOOK:act;
}

/** None as double tap action does nothing at all. */
private static int doubleToAct(int value){
return toAct(value);
}

private boolean screenshotBusy=false;

private class TouchHandler implements View.OnTouchListener{

private final int touchSlop=Math.round(ViewConfiguration.get(FloatingMuteService.this).getScaledTouchSlop()*1.5f);

private long holdMs=1500L;
private float downRawX;
private float downRawY;
private int downX;
private int downY;
private long downTime;
private boolean dragging;
private boolean longPressFired;
private boolean tracking;
private boolean pendingTap=false;
private int tapAct=ACT_NONE;
private int holdAct=ACT_MUTE;
private int doubleAct=ACT_NONE;
private int tripleAct=ACT_NONE;
private int tapCount=0;

private final Runnable longPressRunnable=new Runnable(){
@Override
public void run(){
if(!tracking||dragging){
return;
}

switch(holdAct){

case ACT_HIDE:
// Hide FMB works whether the sound is muted or not (the sound is put back first)
longPressFired=true;
holdHaptic();
hideNow();
return;

case ACT_LOOK:
// Everything of the mute action except muting the sound and the toast
if(!muted&&!fakeMuted){
longPressFired=true;
fakeMuted=true;
applyLook();
holdHaptic();
}
return;

case ACT_MUTE:
if(muted){
return;
}
longPressFired=true;
muteNow();
holdHaptic();
return;

case ACT_SHOT:
case ACT_SHOT_ROOT:
longPressFired=true;
holdHaptic();
takeScreenshot(holdAct==ACT_SHOT_ROOT);
return;

case ACT_SHOT_FMB:
longPressFired=true;
holdHaptic();
takeScreenshotWithFmb();
return;

case ACT_OPEN_APP:
longPressFired=true;
holdHaptic();
openApp();
return;

case ACT_COPY_TEXT:
longPressFired=true;
holdHaptic();
copyScreenText();
return;

case ACT_SCREEN_OFF:
case ACT_HOME:
case ACT_NEXT:
case ACT_PREV:
case ACT_VOL_UP:
case ACT_VOL_DOWN:
case ACT_EXPANDED:
case ACT_INVISIBLE:
longPressFired=true;
holdHaptic();
runAction(holdAct);
return;

default:
return;
}
}
};

// The first tap of a possible double tap: if no second tap follows, the normal tap happens now
private final Runnable pendingTapRunnable=new Runnable(){
@Override
public void run(){
int count=tapCount;
tapCount=0;
pendingTap=false;

if(invisibleMode){
// (the button was shown when it was touched)
return;
}

if(count==2&&doubleAct!=ACT_NONE){
runAction(doubleAct);
}else{
runShortTap();
}
}
};

private void holdHaptic(){
if(buttonView!=null){
buttonView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
}
}

// The lightest haptic there is: the VIRTUAL_KEY tick that comes with dragging (start and end) and every tap
private void dragHaptic(){
if(buttonView!=null){
buttonView.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
}
}

// A short tap: the sound comes back, or the colors go back, or the tap action runs
private void runShortTap(){
if(muted){
restoreNow();
}else if(fakeMuted){
fakeMuted=false;
applyLook();
}else{
runAction(tapAct);
}
}

// Counts quick taps: 1 = tap action, 2 = double tap action, 3 = triple tap action. With no double and no
// triple tap action set, a tap happens at once; otherwise it waits a moment to see if more taps follow.
private void onShortTap(){
dragHaptic();

// Invisible state. With "Tap" as the way to bring it back, one tap does that at once (the whole button, the way it was
// before it was hidden). With "Double Tap": one tap shows the button for a moment, two taps bring it back.
if(invisibleMode){
if(ExtraSettings.getInt(ExtraSettings.FMB_INV_RESTORE)==1){
tapCount=0;
pendingTap=false;
handler.removeCallbacks(pendingTapRunnable);

// The windows are rebuilt after this touch is over
handler.post(new Runnable(){
@Override
public void run(){
exitInvisibleMode();
}
});
return;
}

tapCount++;
handler.removeCallbacks(pendingTapRunnable);

if(tapCount>=2){
tapCount=0;
pendingTap=false;

// The windows are rebuilt after this touch is over
handler.post(new Runnable(){
@Override
public void run(){
exitInvisibleMode();
}
});
return;
}

pendingTap=true;
handler.postDelayed(pendingTapRunnable,ExtraSettings.getInt(ExtraSettings.FMB_TAP_WAIT_MS));
return;
}

if(doubleAct==ACT_NONE&&tripleAct==ACT_NONE){
runShortTap();
return;
}

tapCount++;
handler.removeCallbacks(pendingTapRunnable);

int most=(tripleAct!=ACT_NONE)?3:2;

if(tapCount>=most){
int count=tapCount;
tapCount=0;
pendingTap=false;
runAction(count==3?tripleAct:doubleAct);
return;
}

pendingTap=true;
handler.postDelayed(pendingTapRunnable,ExtraSettings.getInt(ExtraSettings.FMB_TAP_WAIT_MS));
}

@Override
public boolean onTouch(View view,MotionEvent event){

switch(event.getActionMasked()){

case MotionEvent.ACTION_DOWN:
tracking=true;
dragging=false;
longPressFired=false;

// Invisible state: touching where the button is shows it at once (it stays while it is moved)
if(invisibleMode){
showInvisibleNow();
}

downRawX=event.getRawX();
downRawY=event.getRawY();
downX=buttonParams.x;
downY=buttonParams.y;
downTime=SystemClock.uptimeMillis();
holdMs=ExtraSettings.getInt(ExtraSettings.FMB_HOLD_MS);
tapAct=tapToAct(ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION));
holdAct=holdToAct(ExtraSettings.getInt(ExtraSettings.FMB_HOLD_ACTION));
doubleAct=doubleToAct(ExtraSettings.getInt(ExtraSettings.FMB_DOUBLE_TAP_ACTION));
tripleAct=toAct(ExtraSettings.getInt(ExtraSettings.FMB_TRIPLE_TAP_ACTION));

// Tap and hold both set to Mute Device Sound: the tap does the muting, so the hold is switched off
boolean holdOff=(tapAct==ACT_MUTE&&holdAct==ACT_MUTE);

boolean canHold;
switch(holdAct){
case ACT_MUTE:
case ACT_LOOK:
canHold=!muted&&!fakeMuted;
break;
case ACT_HIDE:
case ACT_OPEN_APP:
case ACT_COPY_TEXT:
case ACT_SHOT:
case ACT_SHOT_ROOT:
case ACT_SHOT_FMB:
case ACT_SCREEN_OFF:
case ACT_HOME:
case ACT_NEXT:
case ACT_PREV:
case ACT_VOL_UP:
case ACT_VOL_DOWN:
case ACT_EXPANDED:
case ACT_INVISIBLE:
canHold=true;
break;
default:
canHold=false;
break;
}

if(invisibleMode){
canHold=false;
}

handler.removeCallbacks(longPressRunnable);
if(!holdOff&&canHold){
handler.postDelayed(longPressRunnable,holdMs);
}
return true;

case MotionEvent.ACTION_MOVE:
if(!tracking){
return true;
}
float dx=event.getRawX()-downRawX;
float dy=event.getRawY()-downRawY;
if(!dragging&&(Math.abs(dx)>touchSlop||Math.abs(dy)>touchSlop)){
// Real movement: this is a drag, so the long-press timer is cancelled for good
dragging=true;
handler.removeCallbacks(longPressRunnable);
// Very slight tick: the drag has begun
dragHaptic();
}
if(dragging){
setButtonPosition(downX+Math.round(dx),downY+Math.round(dy));
try{
windowManager.updateViewLayout(buttonView,buttonParams);
windowManager.updateViewLayout(rippleView,rippleParams);
}catch(Exception ignored){
}
}
return true;

case MotionEvent.ACTION_UP:
handler.removeCallbacks(longPressRunnable);
if(tracking){
if(dragging){
// (while invisible the place is saved when the button comes back)
if(!invisibleMode){
savePosition();
}

// Very slight tick: the drag has ended
dragHaptic();
}else if(!longPressFired&&SystemClock.uptimeMillis()-downTime<holdMs){
onShortTap();
}
}
if(invisibleMode){
scheduleInvisibleHide();
}

tracking=false;
dragging=false;
return true;

case MotionEvent.ACTION_CANCEL:
handler.removeCallbacks(longPressRunnable);
if(tracking&&dragging){
if(!invisibleMode){
savePosition();
}

dragHaptic();
}

if(invisibleMode){
scheduleInvisibleHide();
}

tracking=false;
dragging=false;
return true;

default:
return true;
}
}
}

// ----- Tap, hold and double tap actions -----

private void runAction(int act){
switch(act){

case ACT_MUTE:
if(!muted){
muteNow();
if(buttonView!=null){
buttonView.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
}
}
break;

case ACT_OPEN_APP:
openApp();
break;

case ACT_COPY_TEXT:
copyScreenText();
break;

case ACT_HIDE:
hideNow();
break;

case ACT_SHOT:
takeScreenshot(false);
break;

case ACT_SHOT_ROOT:
takeScreenshot(true);
break;

case ACT_SHOT_FMB:
takeScreenshotWithFmb();
break;

case ACT_SCREEN_OFF:
screenOffRoot();
break;

case ACT_HOME:
goHome();
break;

case ACT_NEXT:
stepTapAction(1);
break;

case ACT_PREV:
stepTapAction(-1);
break;

case ACT_VOL_UP:
changeVolume(1);
break;

case ACT_VOL_DOWN:
changeVolume(-1);
break;

case ACT_EXPANDED:
toggleMenu();
break;

case ACT_INVISIBLE:
enterInvisibleMode();
break;

default:
break;
}
}

// Action "Screen Off (Root)": KEYCODE_SLEEP (223) through su, off the main thread
private void screenOffRoot(){
new Thread(new Runnable(){
@Override
public void run(){
int code;

try{
code=ScreenshotTools.runRoot("input keyevent 223",4000L);
}catch(Throwable t){
code=-1;
}

final boolean ok=(code==0);

handler.post(new Runnable(){
@Override
public void run(){
if(ok){
AppLog.w("[INFO] "+LOG_TAG+" Screen turned off by an action");
}else{
AppLog.w("[ERROR] "+LOG_TAG+" Screen Off (Root) failed (is root allowed for this app?)");
showSuMessage(true,"Screen Off failed: root is needed");
}
}
});
}
}).start();
}

// Action "Homescreen": sends the current app to the home screen. No root needed: the button's overlay
// window lets the app start the launcher from the background.
private void goHome(){
try{
Intent home=new Intent(Intent.ACTION_MAIN);
home.addCategory(Intent.CATEGORY_HOME);
home.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
startActivity(home);
AppLog.w("[INFO] "+LOG_TAG+" Home screen opened from the button");
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Could not open the home screen: "+e.getMessage());
showMessage("Could not open the home screen");
}
}

// Actions "Next Action" and "Previous Action": the Tap action moves one step forward or back in its list
// (None, Mute Device Sound, Open App, ... Homescreen). After the last it goes back to the first, and the
// other way round. These two are not in the Tap list, so the Tap action itself is never one of them.
private void stepTapAction(int direction){
int current=ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION);
int size=ExtraSettings.FMB_TAP_INVISIBLE+1;
int next=((current+direction)%size+size)%size;

ExtraSettings.Values values=ExtraSettings.getValues();
values.setInt(ExtraSettings.FMB_TAP_ACTION,next);
ExtraSettings.saveValues(values);
ExtraSettings.setStepNone(next==ExtraSettings.FMB_TAP_NONE);

applyLook();
AppLog.w("[INFO] "+LOG_TAG+" Tap action changed to "+actionName(next));
if(ExtraSettings.getBool(ExtraSettings.FMB_STEP_TOAST)){
showMessage("Tap action: "+actionName(next));
}
}

// ----- Volume Up / Volume Down and the Expanded Menu -----

private String volumeLabel=null;

private final Runnable clearVolumeLabel=new Runnable(){
@Override
public void run(){
volumeLabel=null;
applyLook();
}
};

// Media volume goes up or down by the Volume step (percent of the maximum). For 1.5 seconds the button
// then shows the new level instead of its abbreviation: V1%, V66%, V100%.
private void changeVolume(int direction){
if(audioManager==null){
return;
}

if(muted){
restoreNow();
}

try{
int max=audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);

if(max<=0){
return;
}

int current=audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
// The step is in hundredths of a percent; Android's volume has whole levels, so a tap moves at least one
float step=ExtraSettings.getInt(ExtraSettings.FMB_VOLUME_STEP_X100)/100f;
int delta=Math.max(1,Math.round(max*step/100f));
int target=Math.max(0,Math.min(max,current+direction*delta));

audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,target,volumeBarFlags());

int now=audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);
int percent=Math.round(now*100f/max);

// Lowered to 0 with Volume Down: the Mute slice can bring that volume back
if(now==0&&current>0){
savedMediaVolume=current;
}

if(pieView!=null){
pieView.setMuteIndicator(now==0);
}

volumeLabel="V"+percent+"%";
applyLook();

handler.removeCallbacks(clearVolumeLabel);
handler.postDelayed(clearVolumeLabel,1500L);
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Volume change failed: "+t);
showMessage("Could not change the volume");
}
}

private PieMenuView pieView=null;
private boolean menuOpen=false;
private Boolean rootOk=null;
private boolean rootChecking=false;

private final Runnable menuTimeout=new Runnable(){
@Override
public void run(){
closeMenu();
}
};

private final PieMenuView.Host pieHost=new PieMenuView.Host(){
@Override
public void onSlice(int id){
// A tap on the Copy Screen Text slice while it counts down cancels it
if(id==PieMenuView.ID_COPY&&copyCountdownLeft>=0){
cancelCopyCountdown();
showMessage("Copy countdown cancelled");
scheduleMenuTimeout();
return;
}

if(id==PieMenuView.ID_VOL_UP){
changeVolume(1);
scheduleMenuTimeout();
return;
}

if(id==PieMenuView.ID_VOL_DOWN){
changeVolume(-1);
scheduleMenuTimeout();
return;
}

if(id==PieMenuView.ID_RESTART){
// A restart cannot be undone: the menu closes and a question asks first
closeMenu();

handler.postDelayed(new Runnable(){
@Override
public void run(){
showRestartConfirm();
}
},150L);
return;
}

if(id==PieMenuView.ID_TERMINATE){
// Closing the app cannot be undone from here: the menu closes and a question asks first
closeMenu();

handler.postDelayed(new Runnable(){
@Override
public void run(){
showTerminateDialog();
}
},150L);
return;
}

if(id==PieMenuView.ID_MUTE_DEVICE){
// The device-wide mute (every sound stream, like the Mute Device Sound action of the button): it switches on and
// off, the menu stays open and the slice icon turns red while it is on
if(muted){
mdsActive=false;
restoreNow();
}else{
// Muted by this slice: the button says MDS until the slice is tapped again
mdsActive=true;
muteNow();

if(!muted){
mdsActive=false;
}

applyLook();
}

if(pieView!=null){
pieView.setDeviceMuteIndicator(muted);
}

scheduleMenuTimeout();
return;
}

if(id==PieMenuView.ID_CLIP_OVERLAY){
// Turns the clipboard overlay on, or off again when it is showing. Needs the Clipboard History service on and
// Display over other apps. The menu closes so the overlay can be seen.
closeMenu();
toggleClipboardOverlay();
return;
}

if(id==PieMenuView.ID_MUTE){
// In the menu, Mute switches the media sound off and on again (the button keeps its colors, the menu
// stays open and the slice icon shows the state)
toggleMediaMute();
scheduleMenuTimeout();
return;
}

if(id==PieMenuView.ID_SHOT&&ExtraSettings.getBool(ExtraSettings.EM_SHOT_STAY_OPEN)){
// With a countdown set, the menu stays open for the first seconds of it so the slice can be seen counting down
if(shotCountdownLeft>=0){
cancelShotCountdown();
scheduleMenuTimeout();
return;
}

int timer=ExtraSettings.getInt(ExtraSettings.EM_SHOT_TIMER_S);

if(timer>0){
scheduleMenuTimeout();
menuShotStayOpen(Math.max(3,Math.min(600,timer))+1,true);
return;
}
}

closeMenu();

final int chosen=id;

// The menu is given a moment to disappear (it must not be in a screenshot)
handler.postDelayed(new Runnable(){
@Override
public void run(){
runMenuAction(chosen);
}
},chosen==PieMenuView.ID_SHOT?350L:120L);
}

// Holding the Take Screenshot slice: a 6 second root countdown, whatever the countdown setting is
@Override
public void onSliceHold(int id){
if(id==PieMenuView.ID_COPY){
startCopyCountdown();
return;
}

if(id!=PieMenuView.ID_SHOT||shotCountdownLeft>=0){
return;
}

scheduleMenuTimeout();
holdShotPending=true;
menuShotStayOpen(6,false);
}

// Double tap on Take Screenshot: the button is taken out of the picture, and comes back 3 s later in its invisible state
@Override
public void onShotDoubleTap(){
if(screenshotBusy||shotHidden){
return;
}

handler.removeCallbacks(shotTick);
handler.removeCallbacks(shotMenuCloser);
holdShotPending=false;
shotCountdownLeft=-1;
closeMenu(false);

resolveRoot(new RootResult(){
@Override
public void done(final boolean root,boolean probed){
// A moment for the menu to leave the screen
handler.postDelayed(new Runnable(){
@Override
public void run(){
takeHiddenScreenshot(root);
}
},350L);
}
});
}

@Override
public void onCenterHold(){
runButtonHoldFromMenu();
}

@Override
public void onMenuClose(){
closeMenu();
}

@Override
public void onMenuTouched(){
scheduleMenuTimeout();
}

// Dragging the button while the menu is open: the button moves and the menu follows it
@Override
public void onDragStart(){
if(buttonParams!=null){
pieDownX=buttonParams.x;
pieDownY=buttonParams.y;
}
}

@Override
public void onDragTo(int dx,int dy){
if(buttonParams==null||buttonView==null||rippleView==null){
return;
}

setButtonPosition(pieDownX+dx,pieDownY+dy);

try{
windowManager.updateViewLayout(buttonView,buttonParams);
windowManager.updateViewLayout(rippleView,rippleParams);
}catch(Exception ignored){
}

if(pieView!=null){
pieView.setCenter(buttonParams.x+buttonSizePx/2f,buttonParams.y+buttonSizePx/2f);
}

scheduleMenuTimeout();
}

@Override
public void onDragEnd(){
savePosition();
scheduleMenuTimeout();
}
};

private int pieDownX=0;
private int pieDownY=0;

private long restartArmedAt=0L;

// Restart the device with root (svc power reboot, or reboot on phones without it)
private void restartDeviceRoot(){
new Thread(new Runnable(){
@Override
public void run(){
int code;

try{
AppLog.w("[INFO] "+LOG_TAG+" Restarting the device from the Expanded Menu");
code=ScreenshotTools.runRoot("svc power reboot || reboot",4000L);
}catch(Throwable t){
code=-1;
}

final boolean failed=(code!=0&&code!=-999);

if(failed){
handler.post(new Runnable(){
@Override
public void run(){
showSuMessage(true,"Restart failed: root is needed");
}
});
}
}
}).start();
}

// The menu's screenshot: root is only asked about when this slice is tapped (never while the menu opens).
// Root when it is available, the normal way otherwise.
private interface RootResult{
// probed: the root check (a su command) has only just run
void done(boolean root,boolean probed);
}

// The Take Screenshot slice: root when it is available, the normal way otherwise. A tap while the countdown runs cancels it.
private void menuScreenshot(){
if(shotCountdownLeft>=0){
cancelShotCountdown();
return;
}

final int timer=ExtraSettings.getInt(ExtraSettings.EM_SHOT_TIMER_S);

resolveRoot(new RootResult(){
@Override
public void done(boolean root,boolean probed){
beginMenuShot(root,timer,probed);
}
});
}

private void resolveRoot(final RootResult then){
if(ExtraSettings.rootState==1){
then.done(true,false);
return;
}

if(ExtraSettings.rootState==0){
then.done(false,false);
return;
}

new Thread(new Runnable(){
@Override
public void run(){
boolean ok=false;

try{
ok=(ScreenshotTools.runRoot("id",3000L)==0);
}catch(Throwable ignored){
}

final boolean result=ok;

handler.post(new Runnable(){
@Override
public void run(){
ExtraSettings.rootState=result?1:0;
then.done(result,true);
}
});
}
}).start();
}

// ----- Button hold while the menu is open -----

// The same action as holding the button with the menu closed; the menu closes first
private void runButtonHoldFromMenu(){
final int tap=tapToAct(ExtraSettings.getInt(ExtraSettings.FMB_TAP_ACTION));
final int hold=holdToAct(ExtraSettings.getInt(ExtraSettings.FMB_HOLD_ACTION));

if(hold==ACT_NONE||(tap==ACT_MUTE&&hold==ACT_MUTE)||((hold==ACT_MUTE||hold==ACT_LOOK)&&(muted||fakeMuted))){
scheduleMenuTimeout();
return;
}

closeMenu();

// Holding to open the Expanded Menu: it was open, so closing it is all there is to do
if(hold==ACT_EXPANDED){
return;
}

handler.postDelayed(new Runnable(){
@Override
public void run(){
if(hold==ACT_HIDE){
hideNow();
}else if(hold==ACT_LOOK){
fakeMuted=true;
applyLook();
}else if(hold==ACT_MUTE){
muteNow();
}else if(hold==ACT_SHOT||hold==ACT_SHOT_ROOT){
takeScreenshot(hold==ACT_SHOT_ROOT);
}else if(hold==ACT_SHOT_FMB){
takeScreenshotWithFmb();
}else{
runAction(hold);
}
}
},350L);
}

// ----- Copy Screen Text slice countdown -----

private int copyCountdownLeft=-1;

private final Runnable copyMenuCloser=new Runnable(){
@Override
public void run(){
if(menuOpen&&copyCountdownLeft>=0){
closeMenu();
}
}
};

private final Runnable copyTick=new Runnable(){
@Override
public void run(){
if(copyCountdownLeft<0){
return;
}

copyCountdownLeft--;

if(copyCountdownLeft>0){
syncCopyIndicator();
handler.postDelayed(this,1000L);
return;
}

copyCountdownLeft=-1;
syncCopyIndicator();
handler.removeCallbacks(copyMenuCloser);

if(menuOpen){
// The menu's own text must not be copied
closeMenu();

handler.postDelayed(new Runnable(){
@Override
public void run(){
copyScreenText();
}
},350L);
return;
}

copyScreenText();
}
};

private void startCopyCountdown(){
if(copyCountdownLeft>=0){
return;
}

if(!ScreenTextService.isConnected()){
closeMenu();
ScreenTextService.promptEnable(this);
return;
}

copyCountdownLeft=6;
syncCopyIndicator();
scheduleMenuTimeout();
showMessage("Copying screen text in 6 s (tap the slice to cancel)");
handler.removeCallbacks(copyTick);
handler.postDelayed(copyTick,1000L);
handler.removeCallbacks(copyMenuCloser);
handler.postDelayed(copyMenuCloser,3000L);
}

private void cancelCopyCountdown(){
handler.removeCallbacks(copyTick);
handler.removeCallbacks(copyMenuCloser);
copyCountdownLeft=-1;
syncCopyIndicator();
}

private void syncCopyIndicator(){
if(pieView!=null){
pieView.setCopyCountdown(copyCountdownLeft);
}
}

// ----- Take Screenshot slice countdown -----

// Seconds left of the countdown (-1 = none) and whether the screenshot is then taken with root
private int shotCountdownLeft=-1;
private boolean shotCountdownRoot=false;

// The screenshot at the end of a countdown. The special size and quality of a hold screenshot are only kept when this
// screenshot really starts: if another one is still going (or no capture can start) they are dropped at once, so they
// cannot end up on the next ordinary screenshot
private void takeCountdownScreenshot(boolean root,boolean heldShot){
boolean wasBusy=screenshotBusy;
takeScreenshot(root);

if(heldShot&&(wasBusy||!screenshotBusy)){
ScreenshotTools.clearOverride();
}
}

private final Runnable shotTick=new Runnable(){
@Override
public void run(){
if(shotCountdownLeft<0){
return;
}

shotCountdownLeft--;

if(shotCountdownLeft<=0){
shotCountdownLeft=-1;
syncShotIndicator();
handler.removeCallbacks(shotMenuCloser);

final boolean heldShot=holdShotPending;

if(holdShotPending){
// Full size and 95% quality for this one screenshot (cleared again when it is finished)
holdShotPending=false;
ScreenshotTools.setOverride(10000,95);
}

if(menuOpen){
// The menu must not be in the screenshot
closeMenu();

handler.postDelayed(new Runnable(){
@Override
public void run(){
takeCountdownScreenshot(shotCountdownRoot,heldShot);
}
},350L);
return;
}

takeCountdownScreenshot(shotCountdownRoot,heldShot);
return;
}

syncShotIndicator();
handler.postDelayed(this,1000L);
}
};

// The menu closes by itself 3 seconds after a root countdown started with the menu open
// The countdown that a hold on the Take Screenshot slice started: that screenshot is saved at 100% size and 95% quality,
// whatever Screenshot Resize and Screenshot Quality say
private boolean holdShotPending=false;

private final Runnable shotMenuCloser=new Runnable(){
@Override
public void run(){
if(menuOpen&&shotCountdownLeft>=0){
closeMenu();
}
}
};

// A root countdown that starts with the menu still open (the slice shows the seconds), and closes it after 3 seconds.
// Without root, a tap goes on the old way (the menu closes and the normal screenshot follows); a hold only needs root.
private void menuShotStayOpen(final int seconds,final boolean normalWithoutRoot){
resolveRoot(new RootResult(){
@Override
public void done(boolean root,boolean probed){
if(screenshotBusy||shotCountdownLeft>=0){
holdShotPending=false;
return;
}

if(!root){
if(normalWithoutRoot){
closeMenu();

handler.postDelayed(new Runnable(){
@Override
public void run(){
runMenuAction(PieMenuView.ID_SHOT);
}
},350L);
}else{
holdShotPending=false;
showMessage("Root access is needed for the hold screenshot");
}
return;
}

startShotCountdown(seconds,true,probed,true);

handler.removeCallbacks(shotMenuCloser);
handler.postDelayed(shotMenuCloser,3000L);
}
});
}

private void syncShotIndicator(){
if(pieView!=null){
pieView.setShotCountdown(shotCountdownLeft);
}
}

private void beginMenuShot(final boolean root,int timer,final boolean probed){
if(screenshotBusy||shotCountdownLeft>=0){
return;
}

if(timer<=0){
takeScreenshot(root);
return;
}

final int seconds=Math.max(3,Math.min(600,timer));

// Without root the capture permission is asked now, so no system dialog is in the way when the countdown ends
if(!root&&!ScreenCaptureService.isReady()){
askCapturePermission(false,new Runnable(){
@Override
public void run(){
startShotCountdown(seconds,false,false);
}
});
return;
}

startShotCountdown(seconds,root,probed&&root);
}

private void startShotCountdown(int seconds,boolean root,boolean afterSu){
startShotCountdown(seconds,root,afterSu,false);
}

private void startShotCountdown(int seconds,boolean root,boolean afterSu,boolean menuStaysOpen){
shotCountdownRoot=root;
shotCountdownLeft=seconds;
syncShotIndicator();
showSuMessage(afterSu,menuStaysOpen
?"Screenshot in "+seconds+" s (tap the slice to cancel)"
:"Screenshot in "+seconds+" s (open the menu and tap the slice to cancel)");
handler.removeCallbacks(shotTick);
handler.postDelayed(shotTick,1000L);
}

private void cancelShotCountdown(){
handler.removeCallbacks(shotTick);
handler.removeCallbacks(shotMenuCloser);
holdShotPending=false;
shotCountdownLeft=-1;
syncShotIndicator();
showMessage("Screenshot countdown cancelled");
}

// A toast that comes right after a su command goes to the middle of the screen: the su app (Magisk) shows its own
// "Superuser rights granted" toast at the bottom for a moment and ours must not cover it
private void showSuMessage(boolean afterSu,String text){
if(!afterSu){
showMessage(text);
return;
}

try{
CustomToast.show(this,text,CustomToast.Position.MIDDLE);
}catch(Throwable t){
showMessage(text);
}
}

private void runMenuAction(int id){
switch(id){
case PieMenuView.ID_SHOT:
// Root when it is available, the normal way otherwise
menuScreenshot();
break;

case PieMenuView.ID_MUTE:
if(muted){
restoreNow();
}else{
muteNow();
}
break;

case PieMenuView.ID_COPY:
copyScreenText();
break;

case PieMenuView.ID_HOME:
goHome();
break;

case PieMenuView.ID_OFF:
screenOffRoot();
break;

case PieMenuView.ID_OPEN_APP:
openAppAtEmSettings();
break;

case PieMenuView.ID_HIDE:
enterInvisibleMode();
break;

case PieMenuView.ID_TURN_OFF:
hideNow();
break;

default:
break;
}
}

private void toggleMenu(){
if(menuOpen){
closeMenu();
}else{
openMenu();
}
}

// The pie opens next to the button; its ripples and glow stop while it is open
private void openMenu(){
if(menuOpen||buttonView==null||buttonParams==null){
return;
}

try{
readScreenSize();

float cx=buttonParams.x+buttonSizePx/2f;
float cy=buttonParams.y+buttonSizePx/2f;

// The button's windows start below the status bar: the menu window uses the same origin, and the
// menu is told where that origin is on the real screen
int[] where=new int[2];
buttonView.getLocationOnScreen(where);
int originX=where[0]-buttonParams.x;
int originY=where[1]-buttonParams.y;

pieView=new PieMenuView(this,cx,cy,buttonSizePx/2f,screenW,screenH,originX,originY,pieHost);
pieView.setMuteIndicator(isMediaMuted());
pieView.setDeviceMuteIndicator(muted);
pieView.setOverlayIndicator(ClipboardPrefs.getBool(this,ClipboardPrefs.OVERLAY_ENABLED));
pieView.setShotCountdown(shotCountdownLeft);
pieView.setCopyCountdown(copyCountdownLeft);

WindowManager.LayoutParams params=new WindowManager.LayoutParams(
screenW,
screenH,
windowType(),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
PixelFormat.TRANSLUCENT
);
params.gravity=Gravity.TOP|Gravity.START;
params.x=0;
params.y=0;

OverlayHost.add(this,ExtraSettings.FMB_ACCESSIBILITY,pieView,params);

menuOpen=true;
updateRipples();
scheduleMenuTimeout();
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Could not open the Expanded Menu: "+t);
pieView=null;
menuOpen=false;
updateRipples();
}
}

private void toggleClipboardOverlay(){
if(!ClipboardPrefs.getBool(this,ClipboardPrefs.SERVICE_ENABLED)){
CustomToast.show(this,"Turn on the Clipboard History service first");
return;
}

if(ClipboardPrefs.getBool(this,ClipboardPrefs.OVERLAY_ENABLED)){
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_ENABLED,false);
ClipboardOverlayService.stop(this);
CustomToast.show(this,"Clipboard overlay off");
return;
}

if(!ClipboardOverlayService.canDraw(this)){
CustomToast.show(this,"Allow Display over other apps first");
return;
}

ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_ENABLED,true);
ClipboardOverlayService.start(this);
CustomToast.show(this,"Clipboard overlay on");
}

private void closeMenu(){
closeMenu(true);
}

// animate: the pie folds into the button first; without it the window goes at once (shutting down)
private void closeMenu(boolean animate){
if(handler!=null){
handler.removeCallbacks(menuTimeout);
}

final PieMenuView closing=pieView;
final WindowManager owner=windowManager;
pieView=null;

if(closing!=null){
if(animate){
closing.animateClose(new Runnable(){
@Override
public void run(){
try{
owner.removeViewImmediate(closing);
}catch(Exception ignored){
}
}
});
}else{
try{
owner.removeViewImmediate(closing);
}catch(Exception ignored){
}
}
}

if(menuOpen){
menuOpen=false;
updateRipples();
}
}

// Closes by itself after 5 seconds without a touch, so the button animation can never stay stopped
private void scheduleMenuTimeout(){
handler.removeCallbacks(menuTimeout);
handler.postDelayed(menuTimeout,5000L);
}

// Is su available? Asked in the background each time the menu opens until the answer is yes
private void checkRootAsync(){
if((rootOk!=null&&rootOk.booleanValue())||rootChecking){
return;
}

rootChecking=true;

new Thread(new Runnable(){
@Override
public void run(){
boolean ok=false;

try{
ok=(ScreenshotTools.runRoot("id",3000L)==0);
}catch(Throwable ignored){
}

final boolean result=ok;

handler.post(new Runnable(){
@Override
public void run(){
rootOk=Boolean.valueOf(result);
ExtraSettings.rootState=result?1:0;
rootChecking=false;
}
});
}
}).start();
}

private static String actionName(int value){
switch(value){
case ExtraSettings.FMB_TAP_MUTE:
return "Mute Device Sound";
case ExtraSettings.FMB_TAP_OPEN_APP:
return "Open App";
case ExtraSettings.FMB_TAP_SCREENSHOT:
return "Take Screenshot";
case ExtraSettings.FMB_TAP_SCREENSHOT_ROOT:
return "Take Screenshot (Root)";
case ExtraSettings.FMB_TAP_SCREENSHOT_FMB:
return "Take Screenshot with FMB";
case ExtraSettings.FMB_TAP_HIDE:
return "Turn Off FMB";
case ExtraSettings.FMB_TAP_COPY_TEXT:
return "Copy Screen Text";
case ExtraSettings.FMB_TAP_SCREEN_OFF_ROOT:
return "Screen Off (Root)";
case ExtraSettings.FMB_TAP_HOME:
return "Homescreen";
case ExtraSettings.FMB_TAP_VOL_UP:
return "Volume Up";
case ExtraSettings.FMB_TAP_VOL_DOWN:
return "Volume Down";
case ExtraSettings.FMB_TAP_EXPANDED:
return "Expanded Menu";
case ExtraSettings.FMB_TAP_INVISIBLE:
return "Make FMB Invisible";
case ExtraSettings.FMB_TAP_NEXT:
return "Next Action →";
case ExtraSettings.FMB_TAP_PREV:
return "Previous Action ←";
default:
return "None";
}
}

// The Expanded Menu's Open App: opens the app and scrolls to the Expanded Menu (EM) Settings
private void openAppAtEmSettings(){
try{
Intent launch=new Intent(this,MainActivity.class);
launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
launch.putExtra(EXTRA_OPEN_EM_SETTINGS,true);
startActivity(launch);
AppLog.w("[INFO] "+LOG_TAG+" App opened at the Expanded Menu settings");
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Could not open the app: "+e.getMessage());
showMessage("Could not open the app");
}
}

// The Expanded Menu's Restart Device: asks first, then restarts with root
private void showRestartConfirm(){
try{
AlertDialog.Builder builder=new AlertDialog.Builder(new ContextThemeWrapper(this,android.R.style.Theme_DeviceDefault_Dialog_Alert));
builder.setTitle("Restart device?");
builder.setMessage("The device will restart right now (needs root).");
builder.setPositiveButton("Restart",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
restartDeviceRoot();
}
});
builder.setNegativeButton("Cancel",null);

AlertDialog dialog=builder.create();
dialog.getWindow().setType(overlayType());
dialog.show();
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Could not show the restart question: "+t);
showMessage("Could not show the restart question");
}
}

// The Expanded Menu's Terminate App: the newest app that is not this one (Accessibility or Usage access says which)
// Dialog: name (package), then Restart | Terminate Now | Cancel
private void showTerminateDialog(){
new Thread(new Runnable(){
@Override
public void run(){
String pkg=null;

try{
pkg=LastActivityTracker.getRecentOtherPackage(FloatingMuteService.this);
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Could not find the app on screen: "+t);
}

final String target=pkg;
String label=pkg;

try{
if(pkg!=null){
android.content.pm.PackageManager pm=getPackageManager();
label=String.valueOf(pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)));
}
}catch(Throwable ignored){
}

final String name=label;

handler.post(new Runnable(){
@Override
public void run(){
if(target==null){
showMessage(LastActivityTracker.hasActiveSource(FloatingMuteService.this)
?"No other app found yet"
:"Turn on Accessibility or Usage access to find the app");
return;
}

buildTerminateDialog(target,name);
}
});
}
}).start();
}

private void buildTerminateDialog(final String pkg,final String name){
try{
AlertDialog.Builder builder=new AlertDialog.Builder(new ContextThemeWrapper(this,android.R.style.Theme_DeviceDefault_Dialog_Alert));
builder.setTitle("Terminate app?");
builder.setMessage(name+" ("+pkg+")");

// Android lays three buttons out as negative | neutral | positive, so these give Restart | Terminate Now | Cancel
builder.setNegativeButton("Restart",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
terminateOtherApp(pkg,name,true);
}
});
builder.setNeutralButton("Terminate Now",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
terminateOtherApp(pkg,name,false);
}
});
builder.setPositiveButton("Cancel",null);

AlertDialog dialog=builder.create();
dialog.getWindow().setType(overlayType());
dialog.show();
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Could not show the terminate question: "+t);
showMessage("Could not show the terminate question");
}
}

// Root: am force-stop. Without root Android only lets an app end the background part of another app.
private void terminateOtherApp(final String pkg,final String name,final boolean restart){
new Thread(new Runnable(){
@Override
public void run(){
// With root the toasts come right after a su command: they go to the middle
final boolean usedSu=ExtraSettings.rootState!=0;
StringBuilder log=new StringBuilder();
boolean stopped=false;
String how="";

if(ExtraSettings.rootState!=0){
try{
stopped=ScreenshotTools.runRootLogged("am force-stop "+pkg,6000L,log)==0;
how="force stop";
}catch(Throwable t){
log.append("am force-stop failed: ").append(t).append('\n');
}
}

if(!stopped){
try{
android.app.ActivityManager am=(android.app.ActivityManager)getSystemService(Context.ACTIVITY_SERVICE);
am.killBackgroundProcesses(pkg);
stopped=true;
how="background only";
}catch(Throwable t){
log.append("killBackgroundProcesses failed: ").append(t).append('\n');
}
}

AppLog.w((stopped?"[INFO] ":"[ERROR] ")+LOG_TAG+" Terminate "+pkg+" ("+how+")"+(log.length()>0?"\n"+log:""));

final boolean ok=stopped;
final String how2=how;

if(!ok){
handler.post(new Runnable(){
@Override
public void run(){
showSuMessage(usedSu,"Could not terminate "+name);
}
});
return;
}

if(!restart){
handler.post(new Runnable(){
@Override
public void run(){
showSuMessage(usedSu,"Terminated "+name+("background only".equals(how2)?" (background only, root needed for a full stop)":""));
}
});
return;
}

try{
Thread.sleep(700L);
}catch(InterruptedException ignored){
}

handler.post(new Runnable(){
@Override
public void run(){
try{
Intent launch=getPackageManager().getLaunchIntentForPackage(pkg);

if(launch==null){
showSuMessage(usedSu,"Terminated "+name+", it has no screen to reopen");
return;
}

launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
startActivity(launch);
showSuMessage(usedSu,"Restarted "+name);
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Could not reopen "+pkg+": "+t);
showSuMessage(usedSu,"Terminated "+name+", could not reopen it");
}
}
});
}
}).start();
}

private void openApp(){
try{
Intent launch=getPackageManager().getLaunchIntentForPackage(getPackageName());

if(launch==null){
launch=new Intent(this,MainActivity.class);
}

launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
startActivity(launch);
AppLog.w("[INFO] "+LOG_TAG+" App opened from the button");
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Could not open the app: "+e.getMessage());
showMessage("Could not open the app");
}
}

// Action "Hide FMB": the same as turning the switch off on the main screen
// (the sound is put back first, so the device is never left silent without a button)
private void hideNow(){
AppLog.w("[INFO] "+LOG_TAG+" Hidden by an action");
prefs.edit().putBoolean(KEY_ENABLED,false).commit();
AppShortcuts.refresh(this);
showMessage("Floating multi-action button turned off");

// The switch on the main screen turns off right away if the app is open
try{
Intent changed=new Intent(ACTION_STATE_CHANGED);
changed.setPackage(getPackageName());
sendBroadcast(changed);
}catch(Exception ignored){
}

shutDown(true);
}

// ----- Screenshots -----

// True from the double tap until the button is brought back
private boolean shotHidden=false;

private final Runnable restoreAfterShot=new Runnable(){
@Override
public void run(){
shotHidden=false;
setOverlayHidden(false);

if(!invisibleMode){
enterInvisibleMode();
return;
}

invisiblePreview=false;
applyInvisibleAlpha();
scheduleNextPeek();
refreshHiddenMarker();
}
};

// At once after a normal screenshot, 3 s later after a double tap one
private void showButtonAfterShot(){
if(shotHidden){
handler.removeCallbacks(restoreAfterShot);
handler.postDelayed(restoreAfterShot,3000L);
}else{
setOverlayHidden(false);
}
}

private void takeHiddenScreenshot(boolean root){
if(screenshotBusy||shotHidden){
return;
}

if(!root&&!ScreenCaptureService.isReady()){
askCapturePermission(false);
return;
}

// Nothing of the hidden state may show up: reminders, flashes and the + marker
handler.removeCallbacks(endInvisiblePreview);
cancelPeek();
cancelFlash();
shotHidden=true;
refreshHiddenMarker();
takeScreenshot(root);
}

private void setOverlayHidden(boolean hidden){
int visibility=hidden?View.INVISIBLE:View.VISIBLE;

if(buttonView!=null){
buttonView.setVisibility(visibility);
}
if(rippleView!=null){
rippleView.setVisibility(visibility);
}
}

/** Screen area of the button and its ripples (with a small margin), or null when they are not there. */
private Rect overlayRegion(){
Rect region=null;
View[] views=new View[]{rippleView,buttonView};

for(int i=0;i<views.length;i++){
View v=views[i];

if(v==null||v.getWidth()<=0||v.getHeight()<=0){
continue;
}

int[] at=new int[2];
v.getLocationOnScreen(at);
Rect r=new Rect(at[0],at[1],at[0]+v.getWidth(),at[1]+v.getHeight());

if(region==null){
region=r;
}else{
region.union(r);
}
}

if(region!=null){
region.inset(-8,-8);
}

return region;
}

/** Runs "then" on the main thread after the given number of drawn frames (or after maxMs, whichever comes first). */
private void afterFrames(final int frames,final long maxMs,final Runnable then){
final boolean[] done=new boolean[1];

final Runnable finish=new Runnable(){
@Override
public void run(){
if(!done[0]){
done[0]=true;
then.run();
}
}
};

handler.postDelayed(finish,maxMs);

Choreographer.FrameCallback callback=new Choreographer.FrameCallback(){
int left=frames;

@Override
public void doFrame(long frameTimeNanos){
if(done[0]){
return;
}

left--;

if(left<=0){
handler.removeCallbacks(finish);
finish.run();
}else{
Choreographer.getInstance().postFrameCallback(this);
}
}
};

Choreographer.getInstance().postFrameCallback(callback);
}

/**
 * Hide FMB, then capture as soon as it is really gone, check that the file exists and show the
 * result (custom toast) and show FMB again at once.
 * Normal: the screen under the button is compared before/after hiding, so the shot is taken at
 * the first picture where it changed (at most 500 ms). Root: su starts while 2 frames are drawn.
 */
private void takeScreenshot(final boolean root){
if(screenshotBusy){
return;
}

if(!root&&!ScreenCaptureService.isReady()){
askCapturePermission(false);
return;
}

screenshotBusy=true;

if(root){
takeRootScreenshot();
}else{
takeNormalScreenshot();
}
}

/** Screenshot with the button left visible: nothing is hidden and nothing is waited for. */
private void takeScreenshotWithFmb(){
if(screenshotBusy){
return;
}

if(!ScreenCaptureService.isReady()){
askCapturePermission(true);
return;
}

screenshotBusy=true;

new Thread(new Runnable(){
@Override
public void run(){
ScreenshotTools.Result outcome;

try{
outcome=ScreenCaptureService.captureAsIs(FloatingMuteService.this);
}catch(Throwable t){
outcome=ScreenshotTools.Result.fail(t.getClass().getSimpleName());
}

finishScreenshot(outcome,"screen capture with the button visible");
}
}).start();
}

private void takeNormalScreenshot(){
final Rect region=overlayRegion();

// Remember how the screen looks under the visible button, then hide it
new Thread(new Runnable(){
@Override
public void run(){
try{
ScreenCaptureService.prepareReference(region);
}catch(Throwable ignored){
}

handler.post(new Runnable(){
@Override
public void run(){
setOverlayHidden(true);

// Capture waits by itself for the changed picture; 2 frames first so the hide is already drawn
afterFrames(2,150,new Runnable(){
@Override
public void run(){
new Thread(new Runnable(){
@Override
public void run(){
ScreenshotTools.Result outcome;

try{
outcome=ScreenCaptureService.capture(FloatingMuteService.this);
}catch(Throwable t){
outcome=ScreenshotTools.Result.fail(t.getClass().getSimpleName());
}

finishScreenshot(outcome,"screen capture");
}
}).start();
}
});
}
});
}
}).start();
}

private void takeRootScreenshot(){
final java.util.concurrent.CountDownLatch framesDone=new java.util.concurrent.CountDownLatch(1);

setOverlayHidden(true);

// The root shell is made ready in the background while the hide is drawn; screencap runs when both are ready
new Thread(new Runnable(){
@Override
public void run(){
try{
ScreenshotTools.warmUpRoot();
}catch(Throwable ignored){
// captureRoot reports the problem
}

try{
framesDone.await(1000,java.util.concurrent.TimeUnit.MILLISECONDS);
}catch(InterruptedException ignored){
}

ScreenshotTools.Result outcome;

try{
outcome=ScreenshotTools.captureRoot(FloatingMuteService.this);
}catch(Throwable t){
outcome=ScreenshotTools.Result.fail(t.getClass().getSimpleName());
}

finishScreenshot(outcome,"root");
}
}).start();

afterFrames(2,150,new Runnable(){
@Override
public void run(){
framesDone.countDown();
}
});
}

/**
 * The screenshot was made in the app's tmp folder. The button comes back at once; the rest (EXIF, then the move into
 * Pictures/Screenshot) goes on in the background, and its toasts come back here. Can be called from any thread.
 */
private void finishScreenshot(final ScreenshotTools.Result shot,final String mode){
handler.post(new Runnable(){
@Override
public void run(){
// The picture is made: the settings count again for the next screenshot
ScreenshotTools.clearOverride();

// A root screenshot has just run su: its toasts go to the middle (the EXIF one too)
final boolean middle=mode.startsWith("root");

if(!shot.ok){
AppLog.w("[ERROR] "+LOG_TAG+" Screenshot failed: "+shot.error);
showSuMessage(middle,"Screenshot failed: "+shot.error);
showButtonAfterShot();
screenshotBusy=false;
return;
}

showButtonAfterShot();

boolean exifOn=ExtraSettings.getBool(ExtraSettings.FMB_ROOT_EXIF);

if(!exifOn){
AppLog.w("[INFO] "+LOG_TAG+" EXIF skipped: turned off in Floating Button Settings");
}

ScreenshotExif.finish(FloatingMuteService.this,shot,mode.startsWith("root")?"root":mode,exifOn,new ScreenshotExif.Listener(){
@Override
public void onSaved(final ScreenshotTools.Result saved){
handler.post(new Runnable(){
@Override
public void run(){
if(saved.ok){
AppLog.w("[INFO] "+LOG_TAG+" Screenshot saved: "+saved.name);
showSuMessage(middle,"Screenshot saved: "+saved.name);
}else{
AppLog.w("[ERROR] "+LOG_TAG+" Screenshot could not be saved: "+saved.error);
showSuMessage(middle,"Screenshot failed: "+saved.error);
}

screenshotBusy=false;
}
});
}

@Override
public void onExif(boolean ok,final String toastText){
// Its toast comes 1.5 seconds after the "Screenshot saved" one
handler.postDelayed(new Runnable(){
@Override
public void run(){
showSuMessage(middle,toastText);
}
},1500L);
}
});
}
});
}

// The first Take Screenshot: Android asks once, then the screenshot goes on by itself
private void askCapturePermission(final boolean withFmb){
askCapturePermission(withFmb,null);
}

// then: what goes on once the permission is there (null = the screenshot itself)
private void askCapturePermission(final boolean withFmb,final Runnable then){
ScreenCaptureService.setListener(new ScreenCaptureService.Listener(){
@Override
public void onReady(){
handler.post(new Runnable(){
@Override
public void run(){
if(then!=null){
then.run();
}else if(withFmb){
takeScreenshotWithFmb();
}else{
takeScreenshot(false);
}
}
});
}

@Override
public void onDenied(){
handler.post(new Runnable(){
@Override
public void run(){
showMessage("Screenshot permission was not given");
}
});
}
});

try{
Intent ask=new Intent(this,ScreenCapturePermissionActivity.class);
ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
startActivity(ask);
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Could not ask for the screenshot permission: "+e.getMessage());
showMessage("Could not ask for the screenshot permission");
}
}

// ----- Mute / restore -----

// The volume the media sound had before the Mute slice (or Volume Down) took it to 0
private int savedMediaVolume=-1;

// Flags for the media volume change of the Mute Media Volume slice: Android's own volume bar when that is on
private int mediaMuteFlags(){
return ExtraSettings.getBool(ExtraSettings.EM_MUTE_SHOW_UI)?AudioManager.FLAG_SHOW_UI:0;
}

// Flags for Volume Up, Volume Down and Mute Device Sound: Android's own volume bar when that is on
private static int volumeBarFlags(){
return ExtraSettings.getBool(ExtraSettings.VOL_SHOW_UI)?AudioManager.FLAG_SHOW_UI:0;
}

private boolean isMediaMuted(){
return audioManager!=null&&audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)==0;
}

// The Expanded Menu's mute: the media sound goes to 0, and the next tap brings back the volume it had.
// Nothing else changes: no muted state for the button, the button keeps its colors.
private void toggleMediaMute(){
if(audioManager==null){
return;
}

try{
if(muted){
// The button's own mute is on: the same slice gives everything back
restoreNow();
}else{
if(Build.VERSION.SDK_INT>=21&&audioManager.isVolumeFixed()){
showMessage("This device uses fixed volume; sound cannot be muted");
return;
}

int current=audioManager.getStreamVolume(AudioManager.STREAM_MUSIC);

if(current>0){
savedMediaVolume=current;
audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,0,mediaMuteFlags());
}else{
int max=audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
int target=savedMediaVolume>0?Math.min(savedMediaVolume,max):Math.max(1,max/2);

audioManager.setStreamVolume(AudioManager.STREAM_MUSIC,target,mediaMuteFlags());
}
}
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Could not mute or unmute the media sound: "+t);
showMessage("Could not change the media sound");
}

if(pieView!=null){
pieView.setMuteIndicator(isMediaMuted());
}
}

private void muteNow(){

fakeMuted=false;

if(muted){
// Already muted: never overwrite the saved volumes
return;
}

if(Build.VERSION.SDK_INT>=21&&audioManager.isVolumeFixed()){
android.widget.Toast.makeText(this,"This device uses fixed volume; sound cannot be muted",android.widget.Toast.LENGTH_LONG).show();
return;
}

// 1) save everything first and make sure it is on disk
SharedPreferences.Editor save=prefs.edit();
save.putInt(KEY_SAVED_RINGER,audioManager.getRingerMode());
for(int i=0;i<STREAMS.length;i++){
save.putInt(KEY_SAVED_PREFIX+STREAMS[i],safeGetVolume(STREAMS[i]));
}
save.putBoolean(KEY_MUTED,true);
save.putInt(KEY_SILENCED_MASK,0);
save.commit();

// 2) set every stream to 0, one by one, so one refusal does not stop the others
StringBuilder blocked=new StringBuilder();
int mask=0;

for(int i=0;i<STREAMS.length;i++){
int stream=STREAMS[i];
int before=safeGetVolume(stream);
boolean ok=true;

try{
audioManager.setStreamVolume(stream,0,stream==AudioManager.STREAM_MUSIC?volumeBarFlags():0);
}catch(SecurityException e){
ok=false;
AppLog.w("[WARN] "+LOG_TAG+" Android refused to change "+STREAM_NAMES[i]+": "+e.getMessage());
}catch(Exception e){
ok=false;
AppLog.w("[WARN] "+LOG_TAG+" Could not change "+STREAM_NAMES[i]+": "+e);
}

int after=safeGetVolume(stream);

if(after==0){
mask|=(1<<i);
}else if(before>0||!ok){
if(blocked.length()>0){
blocked.append(", ");
}
blocked.append(STREAM_NAMES[i]);
}
}

prefs.edit().putInt(KEY_SILENCED_MASK,mask).commit();

muted=true;
applyMutedLook();

if(mask==0){
// Nothing could be silenced: do not pretend we are muted
AppLog.w("[WARN] "+LOG_TAG+" No stream could be muted");
prefs.edit().putBoolean(KEY_MUTED,false).commit();
muted=false;
applyMutedLook();
showMessage("Android blocked muting ("+blocked+")");
return;
}

if(blocked.length()>0){
AppLog.w("[WARN] "+LOG_TAG+" Muted with restrictions; not silenced: "+blocked);
showMessage("Muted, except: "+blocked+" (blocked by Android)");
}else{
AppLog.w("[INFO] "+LOG_TAG+" Muted");
showMessage("Muted");
}
}

private void restoreNow(){
restoreVolumesStatic(this,volumeBarFlags());
muted=false;
applyMutedLook();
showMessage("Volume restored");
}

// Puts every saved volume back. Safe to call when nothing is muted (does nothing then).
private static void restoreVolumesStatic(Context context){
restoreVolumesStatic(context,0);
}

// musicFlags: flags for the media stream only (Android's volume bar), so one bar shows instead of one per stream
private static void restoreVolumesStatic(Context context,int musicFlags){

SharedPreferences p=prefs(context);

if(!p.getBoolean(KEY_MUTED,false)){
return;
}

AudioManager am=(AudioManager)context.getSystemService(Context.AUDIO_SERVICE);

// Ringer mode first: leaving silent/vibrate can make Android ignore ring volume changes
if(p.contains(KEY_SAVED_RINGER)){
try{
am.setRingerMode(p.getInt(KEY_SAVED_RINGER,AudioManager.RINGER_MODE_NORMAL));
}catch(Exception e){
AppLog.w("[WARN] "+LOG_TAG+" Could not restore ringer mode: "+e.getMessage());
}
}

for(int i=0;i<STREAMS.length;i++){
int stream=STREAMS[i];
String key=KEY_SAVED_PREFIX+stream;

if(!p.contains(key)){
continue;
}

try{
am.setStreamVolume(stream,p.getInt(key,0),stream==AudioManager.STREAM_MUSIC?musicFlags:0);
}catch(Exception e){
AppLog.w("[WARN] "+LOG_TAG+" Could not restore "+STREAM_NAMES[i]+": "+e.getMessage());
}
}

p.edit().putBoolean(KEY_MUTED,false).putInt(KEY_SILENCED_MASK,0).commit();
AppLog.w("[INFO] "+LOG_TAG+" Volumes restored");
}

// True when we think we are muted but none of the streams we silenced is at 0 any more
private boolean externallyRestored(){
int mask=prefs.getInt(KEY_SILENCED_MASK,0);

if(mask==0){
return true;
}

for(int i=0;i<STREAMS.length;i++){
if((mask&(1<<i))!=0&&safeGetVolume(STREAMS[i])==0){
return false;
}
}

return true;
}

private int safeGetVolume(int stream){
try{
return audioManager.getStreamVolume(stream);
}catch(Exception e){
return 0;
}
}

private boolean copyingScreenText=false;

/** Copy Screen Text: puts all the text of the app on screen on the clipboard (needs Accessibility). */
private void copyScreenText(){
if(!ScreenTextService.isConnected()){
ScreenTextService.promptEnable(this);
return;
}

if(copyingScreenText){
return;
}

copyingScreenText=true;
final Context context=getApplicationContext();

// Reading a big screen can take a moment, so it is not done on the main thread
new Thread(new Runnable(){
@Override
public void run(){
try{
String text=ScreenTextService.readScreenText();

if(text.length()==0){
CustomToast.show(context,"No text found on this screen");
return;
}

android.content.ClipboardManager clipboard=(android.content.ClipboardManager)context.getSystemService(Context.CLIPBOARD_SERVICE);
clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Screen text",text));
CustomToast.show(context,"Copied "+text.length()+" characters");
}catch(Throwable t){
AppLog.w("[ERROR] [FloatingMuteService] Copy Screen Text failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
CustomToast.show(context,"Could not copy the screen text");
}finally{
copyingScreenText=false;
}
}
}).start();
}

private void showMessage(String text){
try{
CustomToast.show(this,text);
}catch(Throwable t){
try{
android.widget.Toast.makeText(this,text,android.widget.Toast.LENGTH_SHORT).show();
}catch(Throwable ignored){
}
}
}

// ----- Views -----

private static class ButtonView extends View{

private final Paint fillPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint borderPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint textPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private String label="FMB";
private final float strokePx;
private float wantedTextPx;

ButtonView(Context context,int sizePx){
super(context);
float density=context.getResources().getDisplayMetrics().density;
strokePx=Math.max(1.5f,1.6f*density);

fillPaint.setStyle(Paint.Style.FILL);

borderPaint.setStyle(Paint.Style.STROKE);
borderPaint.setStrokeWidth(strokePx);

textPaint.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));
textPaint.setTextAlign(Paint.Align.CENTER);
textPaint.setTextSize(sizePx*0.30f);
wantedTextPx=sizePx*0.30f;

setContentDescription("Floating multi-action button");
}

// The text size from the settings; onDraw shrinks it if the label would not fit inside the circle
void setLabel(String text){
if(text!=null&&!text.equals(label)){
label=text;
invalidate();
}
}

void setTextSizePx(float px){
wantedTextPx=px;
invalidate();
}

// The border color of the normal case, the one it fades to and how far it is (0..1)
private int baseBorder=0xFF00E5FF;
private int fadeBorder=0xFFFF5A5A;
private float borderMix=0f;
private boolean borderFadeTarget=false;
private android.animation.ValueAnimator borderFadeAnimator;

void setLook(int textColor,int borderColor,int fillColor){
textPaint.setColor(textColor);
baseBorder=borderColor;
applyBorder();
fillPaint.setColor(fillColor);
invalidate();
}

private void applyBorder(){
int from=baseBorder;
int to=fadeBorder;
int r=Math.round(((from>>16)&0xFF)+(((to>>16)&0xFF)-((from>>16)&0xFF))*borderMix);
int g=Math.round(((from>>8)&0xFF)+(((to>>8)&0xFF)-((from>>8)&0xFF))*borderMix);
int b=Math.round((from&0xFF)+((to&0xFF)-(from&0xFF))*borderMix);
borderPaint.setColor(0xFF000000|(r<<16)|(g<<8)|b);
invalidate();
}

/** active: the border fades to toColor (about 0.7 s); not active: back to its normal color. The same target again does nothing. */
void setBorderFade(int toColor,boolean active){
int target=toColor|0xFF000000;

if(target!=fadeBorder){
fadeBorder=target;
applyBorder();
}

if(active==borderFadeTarget){
return;
}

borderFadeTarget=active;

if(borderFadeAnimator!=null){
borderFadeAnimator.cancel();
}

borderFadeAnimator=android.animation.ValueAnimator.ofFloat(borderMix,active?1f:0f);
borderFadeAnimator.setDuration(700L);
borderFadeAnimator.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(android.animation.ValueAnimator animation){
borderMix=(Float)animation.getAnimatedValue();
applyBorder();
}
});
borderFadeAnimator.start();
}

void setTouchHandler(View.OnTouchListener listener){
setOnTouchListener(listener);
}

@Override
protected void onDraw(Canvas canvas){
float cx=getWidth()/2f;
float cy=getHeight()/2f;
float radius=Math.min(cx,cy)-strokePx/2f;

canvas.drawCircle(cx,cy,radius,fillPaint);
canvas.drawCircle(cx,cy,radius,borderPaint);

// Keep the text inside the circle: at most 78% of the diameter wide.
// Four or five characters (V66%, V100%) start a little smaller.
float startPx=label.length()>3?wantedTextPx*0.88f:wantedTextPx;
textPaint.setTextSize(startPx);
float maxWidth=radius*2f*0.78f;
float width=textPaint.measureText(label);

if(width>maxWidth&&width>0f){
textPaint.setTextSize(startPx*maxWidth/width);
}

Paint.FontMetrics fm=textPaint.getFontMetrics();
float baseline=cy-(fm.ascent+fm.descent)/2f;
canvas.drawText(label,cx,baseline,textPaint);
}
}

// The flash box lives in a window of its own on top of the button, so it stays visible after the button has faded out.
// It never takes touches: they go through to the button below.
private static class FlashView extends View{

FlashView(Context context){
super(context);
}

// The flash box of the hidden state: 0 none, 1 battery percentage (battery shape), 2 hour of the day (square)
private int flashKind=0;
private String flashText="";
private float flashSizePx=0f;
private float flashStrokePx=0f;
private int flashColor=0xFFFFFFFF;
// The dark background of the box (with its opacity already in it); 0 = no background
private int flashBgColor=0;
private final Paint flashPaint=new Paint(Paint.ANTI_ALIAS_FLAG);

void showFlash(int kind,String text,float sizePx,float strokePx,int color,int bgColor,int bgOpacityPercent){
// (the flash boxes are always solid; only the marker is see-through as a whole)
setAlpha(1f);
flashKind=kind;
flashText=text!=null?text:"";
flashSizePx=sizePx;
flashStrokePx=strokePx;
flashColor=color|0xFF000000;

int bgAlpha=Math.round(255f*Math.max(0,Math.min(100,bgOpacityPercent))/100f);
flashBgColor=bgAlpha>0?((bgColor&0x00FFFFFF)|(bgAlpha<<24)):0;
invalidate();
}

// The marker of the hidden state (kind 3): a small circle with a + in it, like a crosshair
void showMarker(float diameterPx,float strokePx,int color,int bgColor,int bgOpacityPercent,int overallOpacityPercent){
showFlash(3,"",diameterPx,strokePx,color,bgColor,bgOpacityPercent);

// The opacity of the whole marker (border, + and inner fill together)
setAlpha(Math.max(10,Math.min(100,overallOpacityPercent))/100f);
}

boolean isMarker(){
return flashKind==3;
}

void clearFlash(){
if(flashKind!=0){
flashKind=0;
invalidate();
}
}

// A box with a dark background (a setting, it can be see-through or off), its border and the text, in the middle of the button. The battery one is wider and has the
// little terminal of a battery on its right; the hour one is a square.
private void drawMarker(Canvas canvas,float cx,float cy){
float d=Math.min(flashSizePx,getWidth()*0.94f);
float r=d/2f;
float stroke=Math.max(1f,Math.min(flashStrokePx,r/2f));

if(flashBgColor!=0){
flashPaint.setColor(flashBgColor);
flashPaint.setStyle(Paint.Style.FILL);
canvas.drawCircle(cx,cy,r,flashPaint);
}

flashPaint.setColor(flashColor);
flashPaint.setStyle(Paint.Style.STROKE);
flashPaint.setStrokeWidth(stroke);
canvas.drawCircle(cx,cy,r-stroke/2f,flashPaint);

// The +: two lines through the middle
float arm=r*0.5f;
canvas.drawLine(cx-arm,cy,cx+arm,cy,flashPaint);
canvas.drawLine(cx,cy-arm,cx,cy+arm,flashPaint);
}

private void drawFlash(Canvas canvas,float cx,float cy){
if(flashKind==3){
drawMarker(canvas,cx,cy);
return;
}

float maxBox=getWidth()*0.94f;
float s=Math.min(flashSizePx,maxBox);
boolean battery=(flashKind==1);
float nub=battery?s*0.14f:0f;
float boxW=battery?Math.min(s*1.45f,maxBox-nub):s;
float stroke=Math.max(1f,Math.min(flashStrokePx,s/4f));
float left=cx-(boxW+nub)/2f;
float top=cy-s/2f;

float corner=s*0.18f;

if(flashBgColor!=0){
// The background fills the whole box, under the border
flashPaint.setColor(flashBgColor);
flashPaint.setStyle(Paint.Style.FILL);
canvas.drawRoundRect(new android.graphics.RectF(left,top,left+boxW,top+s),corner,corner,flashPaint);
}

flashPaint.setColor(flashColor);
flashPaint.setStyle(Paint.Style.STROKE);
flashPaint.setStrokeWidth(stroke);

android.graphics.RectF body=new android.graphics.RectF(left+stroke/2f,top+stroke/2f,left+boxW-stroke/2f,top+s-stroke/2f);
canvas.drawRoundRect(body,corner,corner,flashPaint);

if(battery){
flashPaint.setStyle(Paint.Style.FILL);
float nubHeight=s*0.36f;
android.graphics.RectF terminal=new android.graphics.RectF(left+boxW,cy-nubHeight/2f,left+boxW+nub,cy+nubHeight/2f);
canvas.drawRoundRect(terminal,nub/2f,nub/2f,flashPaint);
}

flashPaint.setStyle(Paint.Style.FILL);
flashPaint.setTypeface(Typeface.create(Typeface.DEFAULT,Typeface.BOLD));
flashPaint.setTextAlign(Paint.Align.CENTER);

float textPx=s*0.52f;
flashPaint.setTextSize(textPx);
float room=boxW-2f*stroke-s*0.14f;
float width=flashPaint.measureText(flashText);

if(width>room&&width>0f){
flashPaint.setTextSize(textPx*room/width);
}

Paint.FontMetrics fm=flashPaint.getFontMetrics();
canvas.drawText(flashText,left+boxW/2f,cy-(fm.ascent+fm.descent)/2f,flashPaint);
}

@Override
protected void onDraw(Canvas canvas){
if(flashKind!=0){
drawFlash(canvas,getWidth()/2f,getHeight()/2f);
}
}
}

// Draws the soft glow behind the button and the expanding rings. It runs only while visible and not muted.
private static class RippleView extends View{

private final Paint glowPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint ringPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final float buttonRadius;
private final float maxRadius;
private boolean muted;
private boolean running;
private long startTime;
private int color=0xFF00E5FF;
private float periodMs=RIPPLE_PERIOD_MS;

// The color the ripples have in the normal case, the one they fade to, and how far they are on the way (0..1)
private int baseColor=0xFF00E5FF;
private int fadeColor=0xFFFF2E2E;
private float fadeMix=0f;
private boolean fadeTarget=false;
private android.animation.ValueAnimator fadeAnimator;

RippleView(Context context,int buttonPx,int extraPx){
super(context);
float density=context.getResources().getDisplayMetrics().density;
buttonRadius=buttonPx/2f;
maxRadius=buttonRadius+extraPx;

ringPaint.setStyle(Paint.Style.STROKE);
ringPaint.setStrokeWidth(Math.max(1.5f,1.6f*density));
glowPaint.setStyle(Paint.Style.FILL);
setColor(0xFF00E5FF);
}

void setColor(int argb){
baseColor=argb|0xFF000000;
applyEffectiveColor();
}

// Ripples and glow take the color between the normal one and the fade color
private void applyEffectiveColor(){
color=blend(baseColor,fadeColor,fadeMix);
ringPaint.setColor(color);
rebuildGlow();
invalidate();
}

private static int blend(int from,int to,float t){
int r=Math.round(((from>>16)&0xFF)+(((to>>16)&0xFF)-((from>>16)&0xFF))*t);
int g=Math.round(((from>>8)&0xFF)+(((to>>8)&0xFF)-((from>>8)&0xFF))*t);
int b=Math.round((from&0xFF)+((to&0xFF)-(from&0xFF))*t);
return 0xFF000000|(r<<16)|(g<<8)|b;
}

/** active: fade to color (about 0.7 s); not active: fade back to the normal color. Repeated calls with the same target do nothing. */
void setFade(int toColor,boolean active){
int target=toColor|0xFF000000;

if(target!=fadeColor){
fadeColor=target;
applyEffectiveColor();
}

if(active==fadeTarget){
return;
}

fadeTarget=active;

if(fadeAnimator!=null){
fadeAnimator.cancel();
}

fadeAnimator=android.animation.ValueAnimator.ofFloat(fadeMix,active?1f:0f);
fadeAnimator.setDuration(700L);
fadeAnimator.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(android.animation.ValueAnimator animation){
fadeMix=(Float)animation.getAnimatedValue();
applyEffectiveColor();
}
});
fadeAnimator.start();
}

// 100 = the normal pace, 200 = twice as fast
void setSpeedPercent(int percent){
periodMs=RIPPLE_PERIOD_MS*100f/Math.max(25,percent);
}

void setMuted(boolean value){
muted=value;
invalidate();
}

private boolean resume=false;

void startRipples(){
if(!running){
running=true;
startTime=SystemClock.uptimeMillis();
postInvalidateOnAnimation();
}
}

void stopRipples(){
if(running){
running=false;
}
invalidate();
}

@Override
protected void onSizeChanged(int w,int h,int oldw,int oldh){
super.onSizeChanged(w,h,oldw,oldh);
rebuildGlow();
}

private void rebuildGlow(){
int w=getWidth();
int h=getHeight();

if(w<=0||h<=0){
return;
}

int rgb=color&0x00FFFFFF;
float glowRadius=buttonRadius+Math.min(maxRadius-buttonRadius,getResources().getDisplayMetrics().density*10f);
glowPaint.setShader(new RadialGradient(
w/2f,
h/2f,
glowRadius,
new int[]{0x66000000|rgb,0x33000000|rgb,rgb},
new float[]{buttonRadius/glowRadius*0.85f,buttonRadius/glowRadius,1f},
Shader.TileMode.CLAMP
));
}

@Override
protected void onDraw(Canvas canvas){
float cx=getWidth()/2f;
float cy=getHeight()/2f;

// Subtle glow stays in both states; only the rings stop when muted
canvas.drawCircle(cx,cy,Math.min(cx,cy),glowPaint);

if(!running||muted){
return;
}

long elapsed=SystemClock.uptimeMillis()-startTime;

for(int i=0;i<RIPPLE_COUNT;i++){
long period=Math.max(200L,(long)periodMs);
float phase=((elapsed%period)/(float)period)+(float)i/RIPPLE_COUNT;
phase=phase%1f;

float radius=buttonRadius+(maxRadius-buttonRadius)*phase;
float fade=1f-phase;
int alpha=Math.round(200f*fade*fade);

ringPaint.setAlpha(Math.max(0,Math.min(255,alpha)));
canvas.drawCircle(cx,cy,radius,ringPaint);
}

postInvalidateOnAnimation();
}

@Override
protected void onAttachedToWindow(){
super.onAttachedToWindow();
if(resume){
resume=false;
startRipples();
}
}

@Override
protected void onDetachedFromWindow(){
resume=running;
running=false;

if(fadeAnimator!=null){
fadeAnimator.cancel();
}

super.onDetachedFromWindow();
}
}
}
