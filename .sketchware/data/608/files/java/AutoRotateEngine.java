package com.mifamiliaz.nbw3;

import android.app.AppOpsManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.OrientationEventListener;
import android.view.Display;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.Toast;

import java.util.HashSet;
import java.util.List;

import org.json.JSONObject;

public class AutoRotateEngine {

private static final String PREFS="autorotate_helper_prefs";
private static final String KEY_ENABLED="helper_enabled";
private static final String KEY_RULES="rules_json";
private static final String KEY_ORIGINAL="original_rotation";
private static final String KEY_APPLIED="applied_rotation";
private static final String KEY_USER_ROTATION="saved_user_rotation";

private static final long INITIAL_LOOKBACK_MS=10L*60L*1000L;
private static final long IME_REFRESH_MS=60L*1000L;

private final Context context;

private long lastQueryEnd=0L;
private String foreground=null;
// The window that is really in front, system UI and keyboard included (foreground only holds real apps)
private volatile String actualFront=null;
private String lastHandled=null;

private String rulesRaw="";
private JSONObject rules=new JSONObject();

private final HashSet<String> imePackages=new HashSet<String>();
private long imeRefreshedAt=0L;

private int savedOriginal=-1;
private int appliedValue=-1;
// The user's own user_rotation (0..3) while the tile has forced an orientation with root, -1 = not forced
private int savedUserRotation=-1;

// The Touch & App Detector accessibility service tells the engine which app came to the front
private static volatile AutoRotateEngine current=null;
private boolean usingAccessibility=false;

public AutoRotateEngine(Context context){
this.context=context.getApplicationContext();
current=this;

// A new service start: the overlay shows again for apps that were switched off with "Show again"
UnsetRotateOverlay.reset();

// ... and the alternative tile forgets the temporary rotation status of every app
UnsetRotateTile.resetAll();

SharedPreferences prefs=prefs();
savedOriginal=prefs.getInt(KEY_ORIGINAL,-1);
appliedValue=prefs.getInt(KEY_APPLIED,-1);
savedUserRotation=prefs.getInt(KEY_USER_ROTATION,-1);
}

private SharedPreferences prefs(){
return context.getSharedPreferences(PREFS,Context.MODE_PRIVATE);
}

public static boolean isHelperEnabled(Context context){
return context
.getSharedPreferences(PREFS,Context.MODE_PRIVATE)
.getBoolean(KEY_ENABLED,false);
}

// Called about once a second from the foreground service timer
public void tick(){

try{

if(!prefs().getBoolean(KEY_ENABLED,false)){
restoreOriginal();
lastHandled=null;
usingAccessibility=false;
UnsetRotateOverlay.dismiss();
UnsetRotateTile.dismiss();
stopOrientationListener();
return;
}

if(!hasPermissions()){
prefs().edit().putBoolean(KEY_ENABLED,false).apply();
restoreOriginal();
lastHandled=null;
usingAccessibility=false;

AppLog.w("[WARN] [AutoRotateEngine] Permission missing; Auto–Rotate Helper turned off...");

Toast.makeText(
context,
"Auto–Rotate Helper turned off: permission missing",
Toast.LENGTH_LONG
).show();

return;
}

syncOrientationListener();

if(TouchAppDetectService.isConnected()){
// Accessibility first: the app in front arrives as events, no polling needed
if(!usingAccessibility){
usingAccessibility=true;
AppLog.w("[INFO] [AutoRotateEngine] App detection: Accessibility (Touch & App Detector)...");

// The app that is open right now (only known through Usage access, when it is allowed)
if(hasUsageAccess()){
handleForeground(pollForeground());
}
}

detectManualChange();
return;
}

if(usingAccessibility){
usingAccessibility=false;
lastQueryEnd=0L;
AppLog.w("[INFO] [AutoRotateEngine] Accessibility is off: app detection uses Usage access...");
}

if(!hasUsageAccess()){
// Neither is available right now (the accessibility service may come back)
return;
}

detectManualChange();
handleForeground(pollForeground());

}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] tick failed: "+e);
}
}

// Called when the service stops: put the user's own setting back
public void shutdown(){
try{
restoreOriginal();
}catch(Exception ignored){}

UnsetRotateOverlay.reset();
UnsetRotateOverlay.dismiss();
UnsetRotateTile.resetAll();
UnsetRotateTile.dismiss();
stopOrientationListener();

lastHandled=null;
usingAccessibility=false;

if(current==this){
current=null;
}
}

/** A rule of this app was just changed (from the overlay): apply it now, do not wait for the next app change. */
public static void applyRuleNow(String pkg){
AutoRotateEngine engine=current;

if(engine==null||pkg==null){
return;
}

try{
if(!engine.prefs().getBoolean(KEY_ENABLED,false)||!Settings.System.canWrite(engine.context)){
return;
}

engine.lastHandled=pkg;
engine.applyRuleFor(pkg);
}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] Applying the new rule failed: "+e);
}
}

/**
 * The tile of an unset app was tapped: switch the screen auto-rotation on (1) or off (0) for this app only.
 * The user's own setting is saved first, so it comes back when another app without a temporary status is in front.
 * Returns false when nothing was changed.
 */
public static boolean applyTemporaryRotation(String pkg,int value){
AutoRotateEngine engine=current;

if(engine==null||pkg==null){
return false;
}

try{
if(!engine.prefs().getBoolean(KEY_ENABLED,false)||!Settings.System.canWrite(engine.context)){
return false;
}

engine.foreground=pkg;
engine.lastHandled=pkg;
engine.setRotation(value);
return true;
}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] Temporary rotation failed: "+e);
return false;
}
}

/**
 * The tile was tapped with "force screen orientation (Root)" on: set the screen to this rotation
 * (0 portrait, 1 landscape, 2 upside-down portrait, 3 upside-down landscape) with su. The user's own settings are saved
 * first and come back when another app without a remembered status is in front. Call it from a background thread.
 */
public static boolean applyForcedOrientation(String pkg,int rotation){
AutoRotateEngine engine=current;

if(engine==null||pkg==null||rotation<0||rotation>3){
return false;
}

try{
if(!engine.prefs().getBoolean(KEY_ENABLED,false)||!Settings.System.canWrite(engine.context)){
return false;
}

engine.foreground=pkg;
engine.lastHandled=pkg;
return engine.forceRotation(rotation);
}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] Forcing the orientation failed: "+e);
return false;
}
}

// ----- Root for the tile: "force screen orientation" is only used while root answers (asked again when the tile is tapped) -----

private static volatile boolean tileRootDown=false;
private static volatile long tileRootCheckedAt=0L;
private static volatile boolean tileRootProbing=false;

private static Context engineContext(){
AutoRotateEngine engine=current;
return engine==null?null:engine.context;
}

/** App start: when forcing the screen orientation with root is on, the root shell is opened now (the first Magisk toast). */
public static void warmUpRoot(Context context){
try{
ExtraSettings.init(context);

if(ExtraSettings.getBool(ExtraSettings.UNSET_ALT_FORCE_ORIENT)){
RootSession.openAsync(context);
}
}catch(Throwable t){
AppLog.w("[WARN] [AutoRotateEngine] Could not open the root shell at start: "+t);
}
}

/** True when the tile works with root: the function is on and root did not fail (it is tried again later when it did). */
public static boolean tileRootMode(){
return ExtraSettings.getBool(ExtraSettings.UNSET_ALT_FORCE_ORIENT)&&!tileRootDown;
}

/** True when the function is on but root failed: the tile then works without root until root answers again. */
public static boolean tileRootIsDown(){
return ExtraSettings.getBool(ExtraSettings.UNSET_ALT_FORCE_ORIENT)&&tileRootDown;
}

private static void markTileRootDown(){
if(!tileRootDown){
AppLog.w("[WARN] [AutoRotateEngine] Root is not answering: the tile works without root until it does again...");
}

tileRootDown=true;
tileRootCheckedAt=System.currentTimeMillis();
}

/**
 * Called when the tile is tapped. While root is down it asks su again first (not more often than every 5 seconds, so quick
 * taps stay quick); when root answers the tile is back in the root mode. "done" runs on the main thread afterwards, and
 * tileRootMode() then tells which mode the tap is for.
 */
public static void probeTileRoot(final Runnable done){
final Handler main=new Handler(Looper.getMainLooper());

if(!tileRootIsDown()||tileRootProbing||System.currentTimeMillis()-tileRootCheckedAt<5000L){
main.post(done);
return;
}

tileRootProbing=true;

new Thread(new Runnable(){
@Override
public void run(){
boolean ok=false;

try{
ok=RootSession.exec(engineContext(),"id",6000L,new StringBuilder())==0;
}catch(Exception ignored){}

tileRootCheckedAt=System.currentTimeMillis();
tileRootProbing=false;

if(ok){
tileRootDown=false;
AppLog.w("[INFO] [AutoRotateEngine] Root answers again: the tile is back in the root mode...");
}

main.post(done);
}
},"nbw3-root-recheck").start();
}

/** Saves the rule of an app in the Auto-Rotate Helper page: "yes" = auto-rotate on, "no" = off, "" = NOT SET. */
public static void saveRuleFor(String pkg,String rule){
AutoRotateEngine engine=current;

if(engine==null||pkg==null){
return;
}

try{
SharedPreferences p=engine.prefs();
JSONObject all=new JSONObject(p.getString(KEY_RULES,"{}"));

if(rule==null||rule.length()==0){
all.remove(pkg);
}else{
all.put(pkg,rule);
}

p.edit().putString(KEY_RULES,all.toString()).apply();
AppLog.w("[INFO] [AutoRotateEngine] Rule of "+pkg+" in the Auto-Rotate Helper page: "+(rule==null||rule.length()==0?"NOT SET":rule.toUpperCase())+"...");
}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] Could not save the rule of "+pkg+": "+e);
}
}

/** The ON ("yes") / OFF ("no") rule of the Auto-Rotate Helper page for this app, "" when there is none. */
public static String ruleFor(String pkg){
AutoRotateEngine engine=current;

if(engine==null||pkg==null){
return "";
}

return engine.getRule(pkg);
}

/** The way the device is held: 0 upright, 1 turned 90 degrees clockwise, 2 upside down, 3 turned 90 degrees counter-clockwise (-1 = not known yet). */
public static int deviceBucket(){
AutoRotateEngine engine=current;
return engine==null?-1:engine.deviceBucket;
}

/** The rotation the screen has now: 0, 1, 2 or 3 (-1 if it cannot be read). */
public static int screenRotation(Context context){
try{
DisplayManager displays=(DisplayManager)context.getSystemService(Context.DISPLAY_SERVICE);
Display display=displays==null?null:displays.getDisplay(Display.DEFAULT_DISPLAY);
return display==null?-1:display.getRotation();
}catch(Exception e){
return -1;
}
}

// su: auto-rotate off and the screen turned to the rotation (user_rotation is what a locked screen follows)
private boolean forceRotation(int rotation){
if(savedOriginal<0){
savedOriginal=currentRotationSetting();
}

if(savedUserRotation<0){
savedUserRotation=Settings.System.getInt(context.getContentResolver(),Settings.System.USER_ROTATION,0);
}

StringBuilder log=new StringBuilder();
int code;

// Set before the command runs: otherwise detectManualChange (once a second) can see the new setting first and take it for
// a choice of the user, which then comes back as "the user's own setting"
final int appliedBefore=appliedValue;
appliedValue=0;

try{
// One root shell for all of them: Magisk shows its toast once per session, not at every app switch
code=RootSession.exec(
context,
"settings put system accelerometer_rotation 0; settings put system user_rotation "+rotation,
6000L,
log
);
}catch(Exception e){
appliedValue=appliedBefore;
AppLog.w("[ERROR] [AutoRotateEngine] Root command could not run: "+e);
markTileRootDown();
return false;
}

if(code!=0){
appliedValue=appliedBefore;
AppLog.w("[ERROR] [AutoRotateEngine] Forcing the orientation failed (root was denied or the command failed):\n"+log);
markTileRootDown();
return false;
}

appliedValue=0;
saveState();

AppLog.w("[INFO] [AutoRotateEngine] Orientation forced to rotation "+rotation+" for "+foreground+"...\n"+log);
return true;
}

// ----- The sensor that measures how the device is held (for the tile when the screen rotates) -----

private OrientationEventListener orientationListener=null;
// True when this device has no sensor for the angle: it is not tried (and logged) again every second
private boolean orientationUnavailable=false;
private volatile int deviceBucket=-1;
private long lastAlwaysShowAt=0L;

// Runs the sensor only while the tile needs the device angle: "Always show overlay when the screen rotates" or the
// forced orientation (which picks the right landscape / portrait from the way the device is held)
private void syncOrientationListener(){
ExtraSettings.init(context);

// The tile shows every time the device is turned (and picks the right side for a forced orientation)
boolean want=ExtraSettings.getBool(ExtraSettings.UNSET_ALT_ENABLED)&&!ExtraSettings.getBool(ExtraSettings.UNSET_HELPER_ENABLED);

if(want&&orientationListener==null&&!orientationUnavailable){
new Handler(Looper.getMainLooper()).post(new Runnable(){
@Override
public void run(){
startOrientationListener();
}
});
}else if(!want){
// Switched off: the next time it is wanted the sensor is looked for again
orientationUnavailable=false;

if(orientationListener!=null){
stopOrientationListener();
}
}
}

private void startOrientationListener(){
if(orientationListener!=null){
return;
}

OrientationEventListener listener=new OrientationEventListener(context,android.hardware.SensorManager.SENSOR_DELAY_NORMAL){
@Override
public void onOrientationChanged(int degrees){
onDeviceAngle(degrees);
}
};

if(!listener.canDetectOrientation()){
orientationUnavailable=true;
AppLog.w("[WARN] [AutoRotateEngine] This device has no sensor to measure how it is held...");
return;
}

orientationListener=listener;
deviceBucket=-1;
listener.enable();
AppLog.w("[INFO] [AutoRotateEngine] Device angle sensor started...");
}

private void stopOrientationListener(){
final OrientationEventListener listener=orientationListener;

orientationListener=null;
deviceBucket=-1;

if(listener!=null){
new Handler(Looper.getMainLooper()).post(new Runnable(){
@Override
public void run(){
try{
listener.disable();
}catch(Exception ignored){}
}
});

AppLog.w("[INFO] [AutoRotateEngine] Device angle sensor stopped...");
}
}

// degrees: how far the device is turned clockwise from upright. It counts as turned once it is 60 degrees away from
// where it was (so it does not flicker around the 45 degree borders).
private void onDeviceAngle(int degrees){
if(degrees==OrientationEventListener.ORIENTATION_UNKNOWN){
return;
}

int nearest=(((degrees+45)%360)/90)%4;

if(deviceBucket<0){
deviceBucket=nearest;
return;
}

int diff=Math.abs(degrees-deviceBucket*90);

if(diff>180){
diff=360-diff;
}

if(diff<60||nearest==deviceBucket){
return;
}

deviceBucket=nearest;
onDeviceTurned();
}

// The device was turned: show the tile for the app in front, whether or not auto-rotate is on and whether or not the
// app has a rule or a saved setting
private void onDeviceTurned(){
try{
ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.UNSET_ALT_ENABLED)||ExtraSettings.getBool(ExtraSettings.UNSET_HELPER_ENABLED)){
return;
}

PowerManager power=(PowerManager)context.getSystemService(Context.POWER_SERVICE);

if(power!=null&&!power.isInteractive()){
return;
}

// The window in front, system UI included. A keyboard in front is not counted: the app it types into is
String pkg=actualFront;

// System UI, the keyboard: the app they belong to is the one the tile is for (so its saved setting is always the same one)
if(pkg==null||isIgnored(pkg)){
pkg=foreground;
}

if(pkg==null){
return;
}

long now=android.os.SystemClock.elapsedRealtime();

if(now-lastAlwaysShowAt<400L){
return;
}

lastAlwaysShowAt=now;
UnsetRotateTile.show(context,pkg,true);
}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] Showing the tile after a turn failed: "+e);
}
}

/** The Touch & App Detector saw an app screen come to the front. */
public static void onAppInFront(String pkg){
AutoRotateEngine engine=current;

if(engine!=null){
engine.accessibilityForeground(pkg);
}
}

private void accessibilityForeground(String pkg){
try{
if(!prefs().getBoolean(KEY_ENABLED,false)||pkg==null||!Settings.System.canWrite(context)){
return;
}

actualFront=pkg;

if(isIgnored(pkg)){
return;
}

foreground=pkg;

if(pkg.equals(lastHandled)){
return;
}

detectManualChange();
lastHandled=pkg;
applyRuleFor(pkg);
}catch(Exception e){
AppLog.w("[ERROR] [AutoRotateEngine] Accessibility app change failed: "+e);
}
}

private void handleForeground(String pkg){
if(pkg==null||pkg.equals(lastHandled)){
return;
}

lastHandled=pkg;
applyRuleFor(pkg);
}

// Needs "Modify system settings" plus Usage access or the Touch & App Detector accessibility service
private boolean hasPermissions(){

if(!Settings.System.canWrite(context)){
return false;
}

return hasUsageAccess()||TouchAppDetectService.isEnabled(context);
}

private boolean hasUsageAccess(){

try{
AppOpsManager appOps=
(AppOpsManager)context.getSystemService(Context.APP_OPS_SERVICE);

int mode=appOps.checkOpNoThrow(
"android:get_usage_stats",
android.os.Process.myUid(),
context.getPackageName()
);

if(mode==AppOpsManager.MODE_DEFAULT){
return context.checkCallingOrSelfPermission(
"android.permission.PACKAGE_USAGE_STATS"
)==PackageManager.PERMISSION_GRANTED;
}

return mode==AppOpsManager.MODE_ALLOWED;

}catch(Exception e){
return false;
}
}

private String pollForeground(){

UsageStatsManager usageStats=
(UsageStatsManager)context.getSystemService(Context.USAGE_STATS_SERVICE);

if(usageStats==null){
return foreground;
}

long now=System.currentTimeMillis();

long begin=lastQueryEnd==0L
?now-INITIAL_LOOKBACK_MS
:lastQueryEnd-1000L;

UsageEvents events=usageStats.queryEvents(begin,now);
UsageEvents.Event event=new UsageEvents.Event();

while(events!=null&&events.hasNextEvent()){
events.getNextEvent(event);

if(event.getEventType()==UsageEvents.Event.MOVE_TO_FOREGROUND){
String pkg=event.getPackageName();

if(pkg!=null){
actualFront=pkg;
}

if(pkg!=null&&!isIgnored(pkg)){
foreground=pkg;
}
}
}

lastQueryEnd=now;

return foreground;
}

private boolean isIgnored(String pkg){

if(pkg.equals("com.android.systemui")||pkg.equals("android")){
return true;
}

refreshInputMethods();

return imePackages.contains(pkg);
}

private void refreshInputMethods(){

long now=System.currentTimeMillis();

if(now-imeRefreshedAt<IME_REFRESH_MS&&imeRefreshedAt!=0L){
return;
}

imeRefreshedAt=now;

try{
InputMethodManager imm=
(InputMethodManager)context.getSystemService(Context.INPUT_METHOD_SERVICE);

List<InputMethodInfo> list=imm.getEnabledInputMethodList();

imePackages.clear();

if(list!=null){
for(InputMethodInfo info:list){
imePackages.add(info.getPackageName());
}
}
}catch(Exception ignored){}
}

private String getRule(String pkg){

String raw=prefs().getString(KEY_RULES,"{}");

if(!raw.equals(rulesRaw)){
rulesRaw=raw;

try{
rules=new JSONObject(raw);
}catch(Exception e){
rules=new JSONObject();
}
}

return rules.optString(pkg,"");
}

private int currentRotationSetting(){
return Settings.System.getInt(
context.getContentResolver(),
Settings.System.ACCELEROMETER_ROTATION,
1
);
}

private void applyRuleFor(String pkg){

String rule=getRule(pkg);

// The overlay of the previous app goes away as soon as another app comes to the front
UnsetRotateOverlay.dismiss();
UnsetRotateTile.dismiss();

ExtraSettings.init(context);

// The tile (Auto-Rotate Helper Alternative) and the overlay never run together
boolean overlayOn=ExtraSettings.getBool(ExtraSettings.UNSET_HELPER_ENABLED);
boolean altOn=ExtraSettings.getBool(ExtraSettings.UNSET_ALT_ENABLED)&&!overlayOn;

// With root (forcing the orientation) the tile has its own saved settings per app and the ON / OFF rules of the
// Auto-Rotate Helper page are not used (they are kept). Without root the tile works on those rules: a tap saves ON / OFF there.
boolean tileRoot=altOn&&tileRootMode();

if(tileRoot){
rule="";
}

// What the tile saved for this app (root only)
int saved=tileRoot?UnsetRotateTile.savedValue(context,pkg):-1;

// 10..13 = an orientation forced with root (10 + the screen rotation); only while that function is on
if(saved>=10&&!tileRootMode()){
saved=-1;
}

if(saved>=0){
AppLog.w("[INFO] [AutoRotateEngine] Saved tile setting "+saved+" applied for "+pkg+"...");
}

if(saved>=10){
// Needs su, so not on this thread
final int rotation=saved%10;
final String forcedPkg=pkg;

new Thread(new Runnable(){
@Override
public void run(){
if(!forceRotation(rotation)){
// Root failed: the app is set up again without root (its rule, or the user's own setting)
new Handler(Looper.getMainLooper()).post(new Runnable(){
@Override
public void run(){
applyRuleNow(forcedPkg);
}
});
}
}
},"nbw3-force-orientation").start();
}else if(saved>=0){
// The tile saved a rotation status for this app: it is applied again (the tile below then shows it)
setRotation(saved);
}else if(rule.equals("yes")){
setRotation(1);
}else if(rule.equals("no")){
setRotation(0);
}else{
restoreOriginal();
}

// NOT SET app: the overlay (if enabled in Extended App Settings) lets the user switch the screen
// auto-rotation on or off for now, without changing the rule
if(overlayOn){
if(rule.length()==0){
UnsetRotateOverlay.show(context,pkg);
}
}else if(altOn){
// The alternative: a quick-settings style tile for every app (never on together with the overlay)
UnsetRotateTile.show(context,pkg,true);
}
}

// Colors used for the On / Off word in the toast (hex RRGGBB or a color name)
private static final String TOAST_COLOR_ON="green";
private static final String TOAST_COLOR_OFF="red";

private void showRotateToast(boolean on){
ExtraSettings.init(context);
if(!ExtraSettings.getBool(ExtraSettings.AUTOROTATE_TOASTS_ENABLED)){
return;
}

String text=
"{Auto–Rotate: [color="+(on?TOAST_COLOR_ON:TOAST_COLOR_OFF)+"]"+
(on?"On":"Off")+
"[/color]}";

if(ExtraSettings.getBool(ExtraSettings.TOAST_ENABLED)){
CustomToast.show(context,text);
}else{
Toast.makeText(
context,
CustomToast.stripTags(text),
Toast.LENGTH_SHORT
).show();
}
}

private void setRotation(int value){

if(savedOriginal<0){
savedOriginal=currentRotationSetting();
}

// appliedValue first, so detectManualChange does not take this change for one made by the user
appliedValue=value;

Settings.System.putInt(
context.getContentResolver(),
Settings.System.ACCELEROMETER_ROTATION,
value
);

saveState();

AppLog.w(
"[INFO] [AutoRotateEngine] Auto–Rotate set to "+
(value==1?"ON":"OFF")+
" for "+foreground+"..."
);

showRotateToast(value==1);
}

// If the user toggled rotation by hand while a rule was active, keep their choice
private void detectManualChange(){

if(savedOriginal<0){
return;
}

int current=currentRotationSetting();

if(current!=appliedValue){
savedOriginal=current;
appliedValue=current;
saveState();
}
}

private void restoreOriginal(){

if(savedOriginal<0){
return;
}

Settings.System.putInt(
context.getContentResolver(),
Settings.System.ACCELEROMETER_ROTATION,
savedOriginal
);

// An orientation forced with root: the user's own user_rotation comes back too
if(savedUserRotation>=0){
Settings.System.putInt(
context.getContentResolver(),
Settings.System.USER_ROTATION,
savedUserRotation
);

savedUserRotation=-1;
}

AppLog.w(
"[INFO] [AutoRotateEngine] Auto–Rotate restored to "+
(savedOriginal==1?"ON":"OFF")+"..."
);

savedOriginal=-1;
appliedValue=-1;
saveState();
}

private void saveState(){
prefs().edit()
.putInt(KEY_ORIGINAL,savedOriginal)
.putInt(KEY_APPLIED,appliedValue)
.putInt(KEY_USER_ROTATION,savedUserRotation)
.apply();
}

}
