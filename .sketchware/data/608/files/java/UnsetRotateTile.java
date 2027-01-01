package com.mifamiliaz.nbw3;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.HashMap;
import java.util.HashSet;

/**
 * The Auto-Rotate Helper alternative for all apps: a quick-settings style tile with animated arrows
 * (the look and animation follow the Quick settings tile prototype).
 *
 * It is drawn as an overlay window (needs "Display over other apps") and shows for a moment every time another app
 * comes to the front and every time the device is turned. A tap changes the rotation for that app only, plays the
 * animation, stays a little longer so the choice can be changed (every tap renews that time) and then hides.
 *
 * The tap is saved for the app, permanently (SharedPreferences "nbw3_tile_app_settings", part of the settings backup),
 * and applied again whenever the app comes to the front. Without root a tap switches the auto-rotation on or off. With
 * "force screen orientation (Root)" the first tap forces the orientation opposite to the way the screen is now
 * (portrait <-> landscape) and the next tap goes back to auto-rotate on.
 *
 * Looks: bluish = the app has a setting saved by the tile, greyish = none (the rules of the Auto-Rotate Helper page are
 * not used while the tile is on). Arrows = auto-rotate on; no arrows = off or an orientation forced with root.
 */
public class UnsetRotateTile{

private static final Handler HANDLER=new Handler(Looper.getMainLooper());

// Saved rotation status per app: package -> 0 (auto-rotate off), 1 (auto-rotate on) or 10 + rotation (orientation forced
// with root). Permanent.
private static final String SAVED_PREFS="nbw3_tile_app_settings";
private static final String SAVED_KEY="apps_json";

// While "save per app" is off the statuses are only kept here (until the service or the app restarts)
private static final HashMap<String,Integer> SESSION=new HashMap<String,Integer>();

private static WindowManager currentManager;
private static TileView currentView;
private static boolean warnedNoPermission=false;

// Where the tile was dragged to (used while the position setting is Custom)
private static final String POS_PREFS="nbw3_unset_tile_pos";
private static final String POS_KEY_X="x";
private static final String POS_KEY_Y="y";

private static Runnable hideRunnable=null;


private static final int MARGIN_DP=16;

private UnsetRotateTile(){}

// ----- Saved status of the apps -----

/** Kept only so older calls still compile: the saved statuses are permanent and are not forgotten any more. */
public static void resetAll(){
synchronized(SESSION){
SESSION.clear();
}
}

/** The status saved for this app: 0 = auto-rotate off, 1 = on, 10..13 = forced with root, -1 = nothing saved. */
public static int savedValue(Context context,String pkg){
if(context==null||pkg==null){
return -1;
}

ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.TILE_SAVE)){
synchronized(SESSION){
Integer value=SESSION.get(pkg);
return value==null?-1:value.intValue();
}
}

try{
String raw=context.getSharedPreferences(SAVED_PREFS,Context.MODE_PRIVATE).getString(SAVED_KEY,"{}");
return new org.json.JSONObject(raw).optInt(pkg,-1);
}catch(Exception e){
return -1;
}
}

/** Forgets what was saved for this app (a long press on the tile). */
public static void clearSaved(Context context,String pkg){
if(context==null||pkg==null){
return;
}

synchronized(SESSION){
SESSION.remove(pkg);
}

try{
SharedPreferences prefs=context.getSharedPreferences(SAVED_PREFS,Context.MODE_PRIVATE);
org.json.JSONObject all=new org.json.JSONObject(prefs.getString(SAVED_KEY,"{}"));
all.remove(pkg);
prefs.edit().putString(SAVED_KEY,all.toString()).apply();
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateTile] Could not clear the setting of "+pkg+": "+e);
}
}

/** Forgets what was saved for every app ("save per app" was turned off). */
public static void clearAllSaved(Context context){
synchronized(SESSION){
SESSION.clear();
}

if(context!=null){
context.getSharedPreferences(SAVED_PREFS,Context.MODE_PRIVATE).edit().remove(SAVED_KEY).apply();
}
}

private static void putSaved(Context context,String pkg,int value){
if(context==null||pkg==null){
return;
}

ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.TILE_SAVE)){
synchronized(SESSION){
SESSION.put(pkg,Integer.valueOf(value));
}
return;
}

try{
SharedPreferences prefs=context.getSharedPreferences(SAVED_PREFS,Context.MODE_PRIVATE);
org.json.JSONObject all=new org.json.JSONObject(prefs.getString(SAVED_KEY,"{}"));
all.put(pkg,value);
prefs.edit().putString(SAVED_KEY,all.toString()).apply();
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateTile] Could not save the setting of "+pkg+": "+e);
}
}

// ----- Showing and hiding -----

/** Shows the tile for the unset app that just came to the front (safe to call from any thread). */
public static void show(final Context context,final String pkg){
show(context,pkg,false);
}

/** allowOwnApp: also for this app itself (the tile that follows the device being turned shows everywhere). */
public static void show(final Context context,final String pkg,final boolean allowOwnApp){
if(context==null){
return;
}

final Context appContext=context.getApplicationContext()!=null?context.getApplicationContext():context;

HANDLER.post(new Runnable(){
@Override
public void run(){
try{
showOnMainThread(appContext,pkg,allowOwnApp);
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateTile] Could not show the tile: "+e);
removeNow();
}
}
});
}

/** Removes the tile (safe to call from any thread). */
/** Window opacity of the tile to 0 (hide) or 1 (back), for a screenshot. True when a tile was on screen. Main thread. */
public static boolean hideForScreenshot(boolean hide){
TileView tile=currentView;
WindowManager manager=currentManager;

if(tile==null||manager==null||!tile.isAttachedToWindow()||!(tile.getLayoutParams() instanceof WindowManager.LayoutParams)){
return false;
}

try{
WindowManager.LayoutParams lp=(WindowManager.LayoutParams)tile.getLayoutParams();
lp.alpha=hide?0f:1f;
manager.updateViewLayout(tile,lp);
return true;
}catch(Throwable t){
return false;
}
}

public static void dismiss(){
// Always queued (also while no tile is on screen yet): a show() that is still waiting in the queue is then removed too,
// so a tile for the app that was just left does not appear after the next app has come to the front
HANDLER.post(new Runnable(){
@Override
public void run(){
removeNow();
}
});
}

private static void cancelHide(){
if(hideRunnable!=null){
HANDLER.removeCallbacks(hideRunnable);
hideRunnable=null;
}
}

// The tile goes away by itself: after "Show for" when it was not tapped yet, after "Stay after a tap" once it was
// (starts again after it was dragged)
private static void scheduleHide(final TileView tile){
cancelHide();

long delay=ExtraSettings.getInt(tile.tapped?ExtraSettings.UNSET_ALT_AFTER_TAP_MS:ExtraSettings.UNSET_ALT_SHOW_MS);

hideRunnable=new Runnable(){
@Override
public void run(){
if(currentView==tile){
removeNow();
}
}
};

HANDLER.postDelayed(hideRunnable,Math.max(500L,delay));
}

private static void removeNow(){
cancelHide();

if(currentManager!=null&&currentView!=null){
try{
currentView.cancelAnimations();
currentManager.removeView(currentView);
}catch(Exception ignored){}
}

currentManager=null;
currentView=null;
}

private static boolean canDraw(Context context){
if(Build.VERSION.SDK_INT<23){
return true;
}

return Settings.canDrawOverlays(context);
}

private static int currentRotation(Context context){
try{
return Settings.System.getInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,1);
}catch(Exception e){
return 1;
}
}

private static int dp(Context context,float value){
return Math.round(TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_DIP,
value,
context.getResources().getDisplayMetrics()
));
}

private static int systemBarHeight(Context context,String name){
try{
int id=context.getResources().getIdentifier(name,"dimen","android");

if(id>0){
return context.getResources().getDimensionPixelSize(id);
}
}catch(Exception ignored){}

return 0;
}

private static Interpolator easeOut(){
// cubic-bezier(.2,0,0,1) of the prototype
if(Build.VERSION.SDK_INT>=21){
return new PathInterpolator(0.2f,0f,0f,1f);
}

return new DecelerateInterpolator(2f);
}

private static Interpolator arrowEase(){
// cubic-bezier(.3,1.2,.5,1) of the prototype (a small overshoot)
if(Build.VERSION.SDK_INT>=21){
return new PathInterpolator(0.3f,1.2f,0.5f,1f);
}

return new DecelerateInterpolator(1.5f);
}

private static void showOnMainThread(final Context context,final String pkg,final boolean allowOwnApp){
removeNow();

ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.UNSET_ALT_ENABLED)){
return;
}

if(pkg==null||(!allowOwnApp&&pkg.equals(context.getPackageName()))){
return;
}

// The accessibility window needs no "Display over other apps" permission, and Android does not hide it
Context host=OverlayHost.context(context,ExtraSettings.UNSET_ALT_ACCESSIBILITY);
TouchAppDetectService service=host instanceof TouchAppDetectService?(TouchAppDetectService)host:null;

if(service==null&&!canDraw(context)){
if(!warnedNoPermission){
warnedNoPermission=true;
AppLog.w("[WARN] [UnsetRotateTile] Display over other apps is not allowed: the tile for UNSET apps cannot be shown...");
}
return;
}

WindowManager manager=(WindowManager)(service!=null?service:context).getSystemService(Context.WINDOW_SERVICE);

if(manager==null){
return;
}

int position=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_POSITION);

// Bluish = the app has a setting (saved by the tile, or an ON / OFF rule of the Auto-Rotate Helper page), greyish = none.
// Arrows = auto-rotate on, no arrows = off or an orientation forced with root. The screen icon shows whether the
// screen is in portrait or landscape right now.
int saved=savedValue(context,pkg);

// With root the tile has its own saved settings and ignores the rules of the Auto-Rotate Helper page; without root it
// works on those rules (a tap saves ON / OFF there)
boolean rootMode=AutoRotateEngine.tileRootMode();

if(!rootMode){
saved=-1;
}

String rule=rootMode?"":AutoRotateEngine.ruleFor(pkg);
boolean on;
boolean arrows;

if(saved>=10){
on=true;
arrows=false;
}else if(saved==1){
on=true;
arrows=true;
}else if(saved==0){
on=true;
arrows=false;
}else if(rule.equals("yes")){
on=true;
arrows=true;
}else if(rule.equals("no")){
on=true;
arrows=false;
}else{
on=false;
arrows=currentRotation(context)==1;
}

final TileView tile=new TileView(context,pkg,on,arrows);

int type=service!=null
?WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
:Build.VERSION.SDK_INT>=26
?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:WindowManager.LayoutParams.TYPE_PHONE;

int size=dp(context,ExtraSettings.getInt(ExtraSettings.UNSET_ALT_SIZE_DP));

// Window coordinates are screen coordinates (no system bar limits), so the tile can be dragged anywhere
WindowManager.LayoutParams params=new WindowManager.LayoutParams(
size,
size,
type,
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
PixelFormat.TRANSLUCENT
);

// Blur of what is behind the tile (the window is only as big as the tile). Android 12+ and only where the system allows it.
int blur=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_BLUR);

if(blur>0&&Build.VERSION.SDK_INT>=31){
applyBlur(manager,params,blur);
}

placeTile(context,params,position,size);

tile.setup(manager,params);

OverlayHost.add(context,ExtraSettings.UNSET_ALT_ACCESSIBILITY,tile,params);

currentManager=manager;
currentView=tile;

// The screen may still be turning (a rule was just applied): the icon is checked again a moment later
HANDLER.postDelayed(new Runnable(){
@Override
public void run(){
if(currentView==tile&&!tile.tapped){
tile.resyncOrientation();
}
}
},800L);

scheduleHide(tile);
}

// The blur calls are only in the newest Android SDKs, so they are reached by name (nothing happens where they are missing)
private static void applyBlur(WindowManager manager,WindowManager.LayoutParams params,int blur){
try{
Object allowed=manager.getClass().getMethod("isCrossWindowBlurEnabled").invoke(manager);

if(!(allowed instanceof Boolean)||!((Boolean)allowed).booleanValue()){
return;
}

// FLAG_BLUR_BEHIND (0x4) and the blurBehindRadius field of WindowManager.LayoutParams
params.flags|=0x00000004;
params.getClass().getField("blurBehindRadius").setInt(params,blur);
}catch(Throwable ignored){}
}

// Sets the gravity and offsets of the window for one of the positions
private static void placeTile(Context context,WindowManager.LayoutParams params,int position,int size){
int margin=dp(context,MARGIN_DP);
int top=systemBarHeight(context,"status_bar_height")+dp(context,8);
int bottom=systemBarHeight(context,"navigation_bar_height")+margin;

if(position==9){
SharedPreferences prefs=context.getSharedPreferences(POS_PREFS,Context.MODE_PRIVATE);

if(prefs.contains(POS_KEY_X)){
int[] screenPx=screenSize(context);

params.gravity=Gravity.TOP|Gravity.LEFT;
params.x=Math.max(0,Math.min(Math.max(0,screenPx[0]-size),prefs.getInt(POS_KEY_X,0)));
params.y=Math.max(0,Math.min(Math.max(0,screenPx[1]-size),prefs.getInt(POS_KEY_Y,0)));
return;
}

// Custom, but never dragged yet: Bottom Right
position=8;
}

int column=position%3;
int row=position/3;

int horizontal;
int vertical;

if(column==0){
horizontal=Gravity.LEFT;
params.x=margin;
}else if(column==1){
horizontal=Gravity.CENTER_HORIZONTAL;
params.x=0;
}else{
horizontal=Gravity.RIGHT;
params.x=margin;
}

if(row==0){
vertical=Gravity.TOP;
params.y=top;
}else if(row==1){
vertical=Gravity.CENTER_VERTICAL;
params.y=0;
}else{
vertical=Gravity.BOTTOM;
params.y=bottom;
}

params.gravity=horizontal|vertical;
}

// The whole screen in pixels (the window is placed by screen coordinates, with no system bar limits): the same size the
// preset positions use, so dragging, snapping and a saved position all agree
private static int[] screenSize(Context context){
try{
DisplayMetrics dm=new DisplayMetrics();
WindowManager manager=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);
manager.getDefaultDisplay().getRealMetrics(dm);
return new int[]{dm.widthPixels,dm.heightPixels};
}catch(Exception e){
DisplayMetrics dm=context.getResources().getDisplayMetrics();
return new int[]{dm.widthPixels,dm.heightPixels};
}
}

// The top-left corner (screen coordinates) of one of the 9 preset positions (0 Top Left ... 8 Bottom Right), with the
// same edge gaps placeTile uses
private static int[] presetOrigin(Context context,int position,int size){
int[] screenPx=screenSize(context);

int margin=dp(context,MARGIN_DP);
int top=systemBarHeight(context,"status_bar_height")+dp(context,8);
int bottom=systemBarHeight(context,"navigation_bar_height")+margin;

int column=position%3;
int row=position/3;

int x=column==0?margin:(column==1?(screenPx[0]-size)/2:screenPx[0]-size-margin);
int y=row==0?top:(row==1?(screenPx[1]-size)/2:screenPx[1]-size-bottom);

return new int[]{x,y};
}

// The tile was let go on one of the preset positions: the spinner in Extended App Settings now says that position
private static void saveSnappedPosition(int position){
try{
if(ExtraSettings.getInt(ExtraSettings.UNSET_ALT_POSITION)!=position){
ExtraSettings.Values values=ExtraSettings.getValues();
values.setInt(ExtraSettings.UNSET_ALT_POSITION,position);
ExtraSettings.saveValues(values);
}
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateTile] Could not save the snapped position: "+e);
}
}

private static void saveCustomPosition(Context context,int x,int y){
try{
context.getSharedPreferences(POS_PREFS,Context.MODE_PRIVATE).edit()
.putInt(POS_KEY_X,x)
.putInt(POS_KEY_Y,y)
.apply();

// The spinner in Extended App Settings now says Custom (dragged)
if(ExtraSettings.getInt(ExtraSettings.UNSET_ALT_POSITION)!=9){
ExtraSettings.Values values=ExtraSettings.getValues();
values.setInt(ExtraSettings.UNSET_ALT_POSITION,9);
ExtraSettings.saveValues(values);
}
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateTile] Could not save the tile position: "+e);
}
}

// ----- The tap -----

// "Force screen orientation (Root)": a loop of three taps. Not forced yet: the orientation opposite to the way the screen is
// now is forced (portrait -> landscape, landscape -> portrait). Second tap: the other orientation. Third tap: auto-rotate
// goes on again. Every step is saved for the app (10 + rotation = first forced step, 20 + rotation = second one). Portrait and landscape are forced with su; which side comes from the way the device is held (the sensor), so it
// also works upside down: device turned clockwise 90 -> screen rotation 3, counter-clockwise 90 -> 1, upside down -> 2.
private static void tapForce(final Context context,final String pkg,final TileView tile){
int screen=AutoRotateEngine.screenRotation(context);

if(screen<0){
screen=0;
}

boolean landscape=(screen==1||screen==3);
int bucket=AutoRotateEngine.deviceBucket();
final int savedBefore=savedValue(context,pkg);

// The next state: 0 portrait, 1 landscape, 2 auto-rotate
final int next;

if(savedBefore>=20){
next=2;
}else if(savedBefore>=10){
// The other orientation than the one forced first
int firstRotation=(savedBefore-10)%10;
next=(firstRotation==1||firstRotation==3)?0:1;
}else if(landscape){
next=0;
}else{
next=1;
}

final int target;

if(next==0){
target=(bucket==2)?2:0;
}else if(next==1){
target=(bucket==1)?3:1;
}else{
target=-1;
}

// How the screen icon will be held after the tap
final boolean landscapeAfter;

if(next==1){
landscapeAfter=true;
}else if(next==0){
landscapeAfter=false;
}else{
landscapeAfter=(bucket>=0)?(bucket==1||bucket==3):landscape;
}

cancelHide();

// Saved for this app BEFORE the screen changes: 1 = auto-rotate on, 10 / 20 + the rotation = forced (first / second step).
// The Auto-Rotate engine may look at this app again while the screen turns, and it must then find the new step; it also
// does not matter any more if the tile was replaced meanwhile. A failed change puts the old value back.
final int savedNow=(next==2)?1:(savedBefore>=10?20:10)+target;

putSaved(context,pkg,savedNow);

AppLog.w("[INFO] [UnsetRotateTile] Tap for "+pkg+": saved "+savedBefore+" -> "+savedNow+" (next "+next+", target "+target+", screen "+screen+", device "+bucket+")...");

new Thread(new Runnable(){
@Override
public void run(){
final boolean ok=(next==2)
?AutoRotateEngine.applyTemporaryRotation(pkg,1)
:AutoRotateEngine.applyForcedOrientation(pkg,target);

if(!ok){
if(savedBefore>=0){
putSaved(context,pkg,savedBefore);
}else{
clearSaved(context,pkg);
}

AppLog.w("[WARN] [UnsetRotateTile] The change for "+pkg+" failed; the saved value is back to "+savedBefore+"...");
}

HANDLER.post(new Runnable(){
@Override
public void run(){
if(ok){
if(tile==currentView){
tile.tapped=true;
tile.animateTo(true,landscapeAfter,next==2);
}
}else if(next!=2&&AutoRotateEngine.tileRootIsDown()){
// Root did not answer: this tap is done without root (and the tile stays in that mode until root answers again)
if(tile==currentView){
tapNonRoot(context,pkg,tile);
}
return;
}else{
android.widget.Toast.makeText(context,next==2?"Could not turn auto-rotate on":"Could not force the orientation",android.widget.Toast.LENGTH_LONG).show();
}

if(tile==currentView){
scheduleHide(tile);
}
}
});
}
},"nbw3-tile-force").start();
}

private static void onTileTapped(final Context context,final String pkg,final TileView tile){
if(tile!=currentView){
return;
}

if(AutoRotateEngine.tileRootIsDown()){
// Root was not answering: it is asked again now, and the tap then goes the way the answer says
cancelHide();

AutoRotateEngine.probeTileRoot(new Runnable(){
@Override
public void run(){
if(tile!=currentView){
return;
}

if(AutoRotateEngine.tileRootMode()){
tapForce(context,pkg,tile);
}else{
tapNonRoot(context,pkg,tile);
}
}
});
return;
}

if(AutoRotateEngine.tileRootMode()){
tapForce(context,pkg,tile);
return;
}

tapNonRoot(context,pkg,tile);
}

// Without root (or while root does not answer): switches the auto-rotation on or off and saves ON / OFF as the rule of the app
private static void tapNonRoot(final Context context,final String pkg,final TileView tile){
// Toggle from the real state right now (the user may have changed it from the quick settings meanwhile)
int newValue=currentRotation(context)==1?0:1;

if(!AutoRotateEngine.applyTemporaryRotation(pkg,newValue)){
AppLog.w("[WARN] [UnsetRotateTile] Auto–Rotate was not changed (the Auto–Rotate Helper is off or Modify system settings is not allowed)...");
scheduleHide(tile);
return;
}

// The app's rotation status is saved (permanent) and applied again whenever the app comes to the front
// Without root the app's rule in the Auto-Rotate Helper page is what is saved: ON / OFF
AutoRotateEngine.saveRuleFor(pkg,newValue==1?"yes":"no");

AppLog.w("[INFO] [UnsetRotateTile] Auto–Rotate set to "+(newValue==1?"ON":"OFF")+" for "+pkg+" from the tile...");

tile.tapped=true;
// The app now has a saved setting (bluish colors). The icon turns to the way the screen will be held:
// switched on, it follows the device (sensor, when known); switched off, the screen stays as it is
int screenNow=AutoRotateEngine.screenRotation(context);
boolean landscapeNow=(screenNow==1||screenNow==3);
boolean landscapeAfter=landscapeNow;

if(newValue==1){
int bucket=AutoRotateEngine.deviceBucket();

if(bucket>=0){
landscapeAfter=(bucket==1||bucket==3);
}
}

tile.animateTo(true,landscapeAfter,newValue==1);

// The tile stays a little longer so the choice can be changed (another tap renews that time); then it goes
scheduleHide(tile);
}

// ----- The tile view -----

private static class TileView extends FrameLayout{
private final Context ctx;
private final String pkg;

private final ImageView screen;
private final ImageView arrowA;
private final ImageView arrowB;
private final GradientDrawable background=new GradientDrawable();

private final float smallRadius;
private final float bigRadius;
private final int iconPx;
private final int bgOpacity;
private final float iconAlpha;
private final int bgOffColor;
private final int bgOnColor;
private final int iconOffColor;
private final int iconOnColor;
// Where the arrows and the screen are turned to (every tap adds a turn, also while one is still running)
private float screenTarget=0f;
private float arrowTarget=0f;
// Whether the screen icon is drawn in landscape now
private boolean landscapeNow=false;
// Whether the arrows are shown (auto-rotate on)
private boolean arrowsOn=false;

// True once the tile was tapped: it then hides after the "Stay after a tap" time
boolean tapped=false;

// A long press that cleared the saved setting of this app (the release after it is not a tap)
private boolean longPressed=false;

private final Runnable longPressRunnable=new Runnable(){
@Override
public void run(){
if(dragging||currentView!=TileView.this){
return;
}

longPressed=true;
performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
if(AutoRotateEngine.tileRootMode()){
clearSaved(ctx,pkg);
}else{
// Without root the rule of the app in the Auto-Rotate Helper page goes back to NOT SET
AutoRotateEngine.saveRuleFor(pkg,"");
}

AppLog.w("[INFO] [UnsetRotateTile] Saved setting of "+pkg+" cleared by a long press...");

// The quick settings rotation goes back to what it was before the app came to the front, and the tile shows its new look
AutoRotateEngine.applyRuleNow(pkg);
}
};

private boolean on;
private int bgColor;
private int iconColor;
private float radius;

private final ArgbEvaluator evaluator=new ArgbEvaluator();
private ValueAnimator colorAnimator;
private ValueAnimator radiusAnimator;
private ValueAnimator rippleAnimator;

// The ripple of the prototype: a circle that grows from the touch point and fades
private final Paint ripplePaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Path clip=new Path();
private final RectF clipRect=new RectF();
private float rippleX;
private float rippleY;
private float rippleMax;
private float rippleProgress=1f;

// Snapping to the preset positions while dragging (a setting): the spot it is on now (-1 = none)
private final boolean snapOn;
private final int snapPx;
private int[][] presets;
private int snapped=-1;

// How far the tile can go (the screen minus the tile), read once when a drag begins
private int dragMaxX=0;
private int dragMaxY=0;

private WindowManager wm;
private WindowManager.LayoutParams lp;
private float downX;
private float downY;
private int startX;
private int startY;
private boolean dragging=false;
private final int slop;

TileView(Context context,String pkg,boolean initialOn,boolean initialArrows){
super(context);
this.ctx=context;
this.pkg=pkg;
this.on=initialOn;
this.arrowsOn=initialArrows;

int sizePx=dp(context,ExtraSettings.getInt(ExtraSettings.UNSET_ALT_SIZE_DP));

// The proportions of the 56 dp tile of the prototype: corners 16, icon 36. The shape setting decides the corners:
// circular (half the size) or square-shaped (rounded corners), the same whether the tile is on or off
boolean circular=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_SHAPE)==0;
smallRadius=circular?sizePx/2f:sizePx*16f/56f;
bigRadius=smallRadius;
iconPx=Math.round(sizePx*36f/56f);

bgOpacity=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_BG_OPACITY);
iconAlpha=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_ICON_OPACITY)/100f;
setAlpha(ExtraSettings.getInt(ExtraSettings.UNSET_ALT_OVERALL_OPACITY)/100f);
bgOffColor=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_BG_OFF_COLOR)|0xFF000000;
bgOnColor=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_BG_ON_COLOR)|0xFF000000;
iconOffColor=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_ICON_OFF_COLOR)|0xFF000000;
iconOnColor=ExtraSettings.getInt(ExtraSettings.UNSET_ALT_ICON_ON_COLOR)|0xFF000000;
slop=ViewConfiguration.get(context).getScaledTouchSlop();
snapOn=ExtraSettings.getBool(ExtraSettings.UNSET_ALT_SNAP);
snapPx=dp(context,ExtraSettings.getInt(ExtraSettings.UNSET_ALT_SNAP_DP));

bgColor=bgFor(on);
iconColor=iconFor(on);
radius=on?bigRadius:smallRadius;

paintBackground();
background.setCornerRadius(radius);
setBackground(background);
setWillNotDraw(false);
setContentDescription("Auto-rotate");

screen=makeIcon(R.drawable.ic_rotate_tile_screen);
arrowA=makeIcon(R.drawable.ic_rotate_tile_arrow_a);
arrowB=makeIcon(R.drawable.ic_rotate_tile_arrow_b);

addView(screen);
addView(arrowA);
addView(arrowB);

// No arrows while auto-rotate is off or an orientation is forced
if(!initialArrows){
arrowA.setAlpha(0f);
arrowB.setAlpha(0f);
}

// The screen icon starts in the orientation the screen has now (0 upright, 1 / 3 landscape, 2 upside down)
int screenRotation=AutoRotateEngine.screenRotation(context);

if(screenRotation<0){
screenRotation=0;
}

landscapeNow=(screenRotation==1||screenRotation==3);
screenTarget=-90f*screenRotation;
screen.setRotation(screenTarget);
}

// The icon is turned to the screen's real orientation if it differs from what it shows
void resyncOrientation(){
int rotation=AutoRotateEngine.screenRotation(ctx);

if(rotation<0){
return;
}

boolean landscape=(rotation==1||rotation==3);

if(landscape!=landscapeNow){
landscapeNow=landscape;
screenTarget-=90f;
screen.animate().rotation(screenTarget).setDuration(500L).setStartDelay(0L).setInterpolator(easeOut()).start();
}
}

void setup(WindowManager manager,WindowManager.LayoutParams params){
wm=manager;
lp=params;
}

private ImageView makeIcon(int resId){
ImageView view=new ImageView(ctx);
view.setImageResource(resId);
view.setScaleType(ImageView.ScaleType.FIT_CENTER);
view.setColorFilter(iconColor,PorterDuff.Mode.SRC_IN);
view.setAlpha(iconAlpha);

FrameLayout.LayoutParams params=new FrameLayout.LayoutParams(iconPx,iconPx);
params.gravity=Gravity.CENTER;
view.setLayoutParams(params);
return view;
}

private int bgFor(boolean active){
return active?bgOnColor:bgOffColor;
}

private int iconFor(boolean active){
return active?iconOnColor:iconOffColor;
}

// The background is see-through by the opacity setting; the icon has its own Icon opacity
private void paintBackground(){
int alpha=Math.round(255f*Math.max(0,Math.min(100,bgOpacity))/100f);
background.setColor((bgColor&0x00FFFFFF)|(alpha<<24));
}

private void applyIconColor(int color){
iconColor=color;
screen.setColorFilter(color,PorterDuff.Mode.SRC_IN);
arrowA.setColorFilter(color,PorterDuff.Mode.SRC_IN);
arrowB.setColorFilter(color,PorterDuff.Mode.SRC_IN);
}

void cancelAnimations(){
if(colorAnimator!=null){
colorAnimator.cancel();
}

if(radiusAnimator!=null){
radiusAnimator.cancel();
}

if(rippleAnimator!=null){
rippleAnimator.cancel();
}

screen.animate().cancel();
arrowA.animate().cancel();
arrowB.animate().cancel();
animate().cancel();
}

/** The tap animation of the prototype: colors .25 s, shape .3 s, screen a quarter turn (.5 s) and arrows a half turn
 *  (.75 s, the second one 60 ms later), always anticlockwise. newOn: the bluish colors (the app has a setting) or the
 *  greyish ones. arrowsAfter: the arrows stay (turning) or fade away. landscapeAfter: how the screen icon ends up: it turns a quarter when portrait changes to
 *  landscape or back, and a half turn (looks the same) when the orientation stays. */
void animateTo(boolean newOn,boolean landscapeAfter,boolean arrowsAfter){
on=newOn;

final int fromBg=bgColor;
final int toBg=bgFor(newOn);
final int fromIcon=iconColor;
final int toIcon=iconFor(newOn);

if(colorAnimator!=null){
colorAnimator.cancel();
}

if(radiusAnimator!=null){
radiusAnimator.cancel();
}

colorAnimator=ValueAnimator.ofFloat(0f,1f);
colorAnimator.setDuration(250L);
colorAnimator.setInterpolator(easeOut());
colorAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(ValueAnimator animation){
float t=(Float)animation.getAnimatedValue();
bgColor=(Integer)evaluator.evaluate(t,fromBg,toBg);
paintBackground();
applyIconColor((Integer)evaluator.evaluate(t,fromIcon,toIcon));
}
});
colorAnimator.start();

final float fromRadius=radius;
final float toRadius=newOn?bigRadius:smallRadius;

// The shapes are the same on and off for now (smallRadius==bigRadius): then there is nothing to animate
if(fromRadius!=toRadius){
radiusAnimator=ValueAnimator.ofFloat(fromRadius,toRadius);
radiusAnimator.setDuration(300L);
radiusAnimator.setInterpolator(easeOut());
radiusAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(ValueAnimator animation){
radius=(Float)animation.getAnimatedValue();
background.setCornerRadius(radius);
invalidate();
}
});
radiusAnimator.start();
}

screenTarget-=(landscapeAfter!=landscapeNow)?90f:180f;
landscapeNow=landscapeAfter;
arrowTarget-=180f;

screen.animate().rotation(screenTarget).setDuration(500L).setStartDelay(0L).setInterpolator(easeOut()).start();

// The arrows turn when they are there afterwards; they fade away (off / forced) or fade in (on)
float arrowAlpha=arrowsAfter?iconAlpha:0f;

arrowA.animate().rotation(arrowTarget).alpha(arrowAlpha).setDuration(750L).setStartDelay(0L).setInterpolator(arrowEase()).start();
arrowB.animate().rotation(arrowTarget).alpha(arrowAlpha).setDuration(750L).setStartDelay(60L).setInterpolator(arrowEase()).start();
arrowsOn=arrowsAfter;
}

private void pressDown(float x,float y){
animate().scaleX(0.93f).scaleY(0.93f).setDuration(180L).setInterpolator(easeOut()).start();

float w=getWidth();
float h=getHeight();
rippleX=x;
rippleY=y;
rippleMax=(float)Math.hypot(Math.max(x,w-x),Math.max(y,h-y));

if(rippleAnimator!=null){
rippleAnimator.cancel();
}

rippleAnimator=ValueAnimator.ofFloat(0f,1f);
rippleAnimator.setDuration(550L);
rippleAnimator.setInterpolator(easeOut());
rippleAnimator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(ValueAnimator animation){
rippleProgress=(Float)animation.getAnimatedValue();
invalidate();
}
});
rippleAnimator.start();
}

private void pressUp(){
animate().scaleX(1f).scaleY(1f).setDuration(180L).setInterpolator(easeOut()).start();
}

@Override
protected void dispatchDraw(Canvas canvas){
super.dispatchDraw(canvas);

if(rippleProgress>=1f){
return;
}

clipRect.set(0f,0f,getWidth(),getHeight());
clip.reset();
clip.addRoundRect(clipRect,radius,radius,Path.Direction.CW);

canvas.save();
canvas.clipPath(clip);

ripplePaint.setColor(iconColor);
ripplePaint.setAlpha(Math.round(255f*0.22f*(1f-rippleProgress)));
canvas.drawCircle(rippleX,rippleY,rippleMax*rippleProgress,ripplePaint);

canvas.restore();
}

@Override
public boolean onTouchEvent(MotionEvent e){
switch(e.getActionMasked()){
case MotionEvent.ACTION_DOWN:
cancelHide();
downX=e.getRawX();
downY=e.getRawY();
dragging=false;
longPressed=false;
pressDown(e.getX(),e.getY());

// A long press clears the saved setting of this app (the tap itself is not delayed: it still acts on release)
if(ExtraSettings.getBool(ExtraSettings.TILE_LONG_CLEAR)){
postDelayed(longPressRunnable,ViewConfiguration.getLongPressTimeout());
}
return true;

case MotionEvent.ACTION_MOVE:
if(!dragging&&(Math.abs(e.getRawX()-downX)>slop||Math.abs(e.getRawY()-downY)>slop)){
removeCallbacks(longPressRunnable);
beginDrag();
}

if(dragging){
moveTo(e.getRawX()-downX,e.getRawY()-downY);
}
return true;

case MotionEvent.ACTION_UP:
removeCallbacks(longPressRunnable);
pressUp();

if(dragging){
// Also after a long press (the finger kept going and dragged the tile): the position is saved and the hide timer starts
dragging=false;
longPressed=false;
savePosition();
scheduleHide(this);
}else if(longPressed){
longPressed=false;
}else{
performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
onTileTapped(ctx,pkg,this);
}
return true;

case MotionEvent.ACTION_CANCEL:
removeCallbacks(longPressRunnable);
pressUp();

if(dragging){
// The tile is where the drag left it: that spot is kept
dragging=false;
savePosition();
}

if(this==currentView){
scheduleHide(this);
}
return true;
}

return super.onTouchEvent(e);
}

private void beginDrag(){
if(lp==null||wm==null){
return;
}

dragging=true;
pressUp();

// From now on the window is placed by screen coordinates
int[] location=new int[2];
getLocationOnScreen(location);

startX=location[0];
startY=location[1];

snapped=-1;

int[] screenPx=screenSize(ctx);
dragMaxX=Math.max(0,screenPx[0]-getWidth());
dragMaxY=Math.max(0,screenPx[1]-getHeight());

if(snapOn){
try{
presets=new int[9][];

for(int i=0;i<9;i++){
presets[i]=presetOrigin(ctx,i,getWidth());
}
}catch(Exception e){
presets=null;
}
}

lp.gravity=Gravity.TOP|Gravity.LEFT;
lp.x=startX;
lp.y=startY;

try{
wm.updateViewLayout(this,lp);
}catch(Exception ignored){}
}

private void moveTo(float dx,float dy){
int x=Math.round(startX+dx);
int y=Math.round(startY+dy);

x=Math.max(0,Math.min(dragMaxX,x));
y=Math.max(0,Math.min(dragMaxY,y));

// Close enough to a preset position: the tile locks onto it (a small tick each time it locks onto a new one)
// and lets go again when the finger moves farther away
if(snapOn&&presets!=null){
int best=-1;
double bestDistance=snapPx+1;

for(int i=0;i<presets.length;i++){
double distance=Math.hypot(x-presets[i][0],y-presets[i][1]);

if(distance<=snapPx&&distance<bestDistance){
best=i;
bestDistance=distance;
}
}

if(best>=0){
x=presets[best][0];
y=presets[best][1];
}

if(best!=snapped){
snapped=best;

if(best>=0){
performHapticFeedback(Build.VERSION.SDK_INT>=21?HapticFeedbackConstants.CLOCK_TICK:HapticFeedbackConstants.VIRTUAL_KEY);
}
}
}

lp.x=x;
lp.y=y;

try{
wm.updateViewLayout(this,lp);
}catch(Exception ignored){}
}

private void savePosition(){
if(lp==null){
return;
}

if(snapped>=0){
// Let go on a preset position: it becomes that position, not Custom
saveSnappedPosition(snapped);
}else{
saveCustomPosition(ctx,lp.x,lp.y);
}

snapped=-1;
}
}

}
