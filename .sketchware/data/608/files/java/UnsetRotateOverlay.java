package com.mifamiliaz.nbw3;

import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The Auto-Rotate Helper for UNSET Apps overlay.
 *
 * Shown for a short time when an app that has no Auto-Rotate rule (NOT SET) comes to the front.
 * It shows whether the screen auto-rotation is on or off right now and has an ON and an OFF button
 * that change the system setting directly. It never touches the app's rule in the Auto-Rotate
 * Helper page (that stays NOT SET).
 *
 * It appears and disappears at once (no fade). Look, position and how long it shows are set in Extended App Settings (ExtraSettings.UNSET_*).
 * It is drawn as an overlay window, so it needs "Display over other apps" (and "Modify system
 * settings" to change the rotation). Without the overlay permission nothing is shown.
 */
public class UnsetRotateOverlay{

private static final Handler HANDLER=new Handler(Looper.getMainLooper());

private static WindowManager currentManager;
private static View currentView;
private static Runnable currentRemoveRunnable;

private static TextView currentStatus;
private static TextView currentOn;
private static TextView currentOff;

private static boolean warnedNoPermission=false;

// Apps whose eye icon was tapped: pkg -> time (uptimeMillis) until which no overlay is shown for them.
// Long.MAX_VALUE = until reset() is called (app restart of the service, RESET TO DEFAULTS or APPLY with the feature on).
// Tap levels: 1 = 15 s, 2 = 30 s, 3 = 2 min, 4 = until reset().
private static final java.util.HashMap<String,Long> SUPPRESSED_UNTIL=new java.util.HashMap<String,Long>();
private static final java.util.HashMap<String,Integer> TAP_LEVEL=new java.util.HashMap<String,Integer>();
private static final long[] LEVEL_MS=new long[]{15000L,30000L,120000L};

// The color of the eye icon of each app: every tap on it gives it a new random hue (same saturation,
// lightness and brightness as the text color)
private static final java.util.HashMap<String,Integer> EYE_COLOR=new java.util.HashMap<String,Integer>();
private static final java.util.Random RANDOM=new java.util.Random();

// A tapped element shows its tap colors for this long, then does what it is for
private static final long TAP_DELAY_MS=300L;
private static boolean tapBusy=false;

// How long the eye waits for the second tap of a double tap (a little longer than the tap colors last)
private static final long DOUBLE_TAP_WAIT_MS=550L;

// The "set Auto-Rotate for this app permanently" dialog (second double tap and later)
private static android.app.AlertDialog currentDialog=null;

// The eye waits DOUBLE_TAP_WAIT_MS for a second tap: one tap = the usual pause (15 s, 30 s, 2 min, until reset),
// the first double tap = 5 minutes, the next double taps for that app = a dialog to set its Auto-Rotate rule
// permanently (ON / OFF / NOT SET)
private static boolean eyeAwaitingDouble=false;
private static Runnable eyeSingleRunnable=null;
private static final long DOUBLE_TAP_PAUSE_MS=5L*60L*1000L;
private static final java.util.HashMap<String,Integer> DOUBLE_LEVEL=new java.util.HashMap<String,Integer>();

// Saved position of the overlay after the user moved it (kept until the Position setting changes)
private static final String POS_PREFS="nbw3_unset_overlay_pos";
private static final String POS_KEY_X="x";
private static final String POS_KEY_Y="y";
private static final String POS_KEY_FOR="for_position";
private static final int SNAP_DP=18;

/** Makes the overlay show again for every app (also forgets the eye icon taps). */
public static void reset(){
synchronized(SUPPRESSED_UNTIL){
SUPPRESSED_UNTIL.clear();
TAP_LEVEL.clear();
EYE_COLOR.clear();
DOUBLE_LEVEL.clear();
}
}

/** Forgets the position the user dragged the overlay to (used when the Position setting changes). */
public static void clearSavedPosition(Context context){
try{
if(context!=null){
context.getApplicationContext().getSharedPreferences(POS_PREFS,Context.MODE_PRIVATE).edit().clear().apply();
}
}catch(Exception ignored){}
}

private static boolean isSuppressed(String pkg){
if(pkg==null){
return false;
}

synchronized(SUPPRESSED_UNTIL){
Long until=SUPPRESSED_UNTIL.get(pkg);

if(until==null){
return false;
}

if(until.longValue()==Long.MAX_VALUE||android.os.SystemClock.uptimeMillis()<until.longValue()){
return true;
}

// The pause is over: the overlay shows again (the tap level stays, so the next tap goes one step further)
SUPPRESSED_UNTIL.remove(pkg);
return false;
}
}

private static int tapLevel(String pkg){
synchronized(SUPPRESSED_UNTIL){
Integer level=pkg==null?null:TAP_LEVEL.get(pkg);
return level==null?0:level.intValue();
}
}

/** One more tap on the eye: returns the new level (1..4). */
private static int registerTap(String pkg){
synchronized(SUPPRESSED_UNTIL){
int level=Math.min(4,tapLevel(pkg)+1);
TAP_LEVEL.put(pkg,Integer.valueOf(level));

long until=level>=4?Long.MAX_VALUE:android.os.SystemClock.uptimeMillis()+LEVEL_MS[level-1];
SUPPRESSED_UNTIL.put(pkg,Long.valueOf(until));
return level;
}
}

// 1 = the first double tap (5 minutes), 2 and more = the dialog (until reset, unless a rule is set in it)
private static int registerDoubleTap(String pkg){
synchronized(SUPPRESSED_UNTIL){
Integer old=DOUBLE_LEVEL.get(pkg);
int count=old==null?1:old.intValue()+1;
DOUBLE_LEVEL.put(pkg,Integer.valueOf(count));

// From the second double tap on, the overlay stays away until reset unless the dialog sets a rule
long until=count>=2?Long.MAX_VALUE:android.os.SystemClock.uptimeMillis()+DOUBLE_TAP_PAUSE_MS;
SUPPRESSED_UNTIL.put(pkg,Long.valueOf(until));
return count;
}
}

private static String appLabel(Context context,String pkg){
try{
android.content.pm.PackageManager pm=context.getPackageManager();
return pm.getApplicationLabel(pm.getApplicationInfo(pkg,0)).toString();
}catch(Exception e){
return pkg;
}
}

private UnsetRotateOverlay(){}

/** Shows the overlay for the app that just came to the front (safe to call from any thread). */
public static void show(final Context context,final String pkg){
if(context==null){
return;
}

final Context appContext=context.getApplicationContext()!=null?context.getApplicationContext():context;

HANDLER.post(new Runnable(){
@Override
public void run(){
try{
showOnMainThread(appContext,pkg);
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateOverlay] Could not show the overlay: "+e);
removeNow();
}
}
});
}

/** Removes the overlay (safe to call from any thread). */
/** Window opacity of the overlay to 0 (hide) or 1 (back), for a screenshot. True when it was on screen. Main thread. */
public static boolean hideForScreenshot(boolean hide){
View view=currentView;
WindowManager manager=currentManager;

if(view==null||manager==null||!view.isAttachedToWindow()||!(view.getLayoutParams() instanceof WindowManager.LayoutParams)){
return false;
}

try{
WindowManager.LayoutParams lp=(WindowManager.LayoutParams)view.getLayoutParams();
lp.alpha=hide?0f:1f;
manager.updateViewLayout(view,lp);
return true;
}catch(Throwable t){
return false;
}
}

public static void dismiss(){
if(currentView==null&&currentDialog==null){
return;
}

HANDLER.post(new Runnable(){
@Override
public void run(){
removeNow();
dismissDialog();
}
});
}

private static void dismissDialog(){
android.app.AlertDialog dialog=currentDialog;
currentDialog=null;

if(dialog!=null){
try{
dialog.dismiss();
}catch(Exception ignored){}
}
}

// ----- Permanent Auto-Rotate rule from the overlay (second double tap and later) -----

private static final String HELPER_PREFS="autorotate_helper_prefs";
private static final String HELPER_KEY_RULES="rules_json";

private static String readRule(Context context,String pkg){
try{
String raw=context.getSharedPreferences(HELPER_PREFS,Context.MODE_PRIVATE).getString(HELPER_KEY_RULES,"{}");
return new org.json.JSONObject(raw).optString(pkg,"");
}catch(Exception e){
return "";
}
}

/** rule: "yes" (ON), "no" (OFF) or "" (NOT SET, the rule is removed): the same values the Auto–Rotate Helper page uses. */
private static void saveRule(Context context,String pkg,String rule){
try{
android.content.SharedPreferences prefs=context.getSharedPreferences(HELPER_PREFS,Context.MODE_PRIVATE);
org.json.JSONObject rules=new org.json.JSONObject(prefs.getString(HELPER_KEY_RULES,"{}"));

if(rule.length()==0){
rules.remove(pkg);
}else{
rules.put(pkg,rule);
}

prefs.edit().putString(HELPER_KEY_RULES,rules.toString()).apply();
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateOverlay] Could not save the Auto-Rotate rule: "+e);
}
}

/** A confirmation dialog: set the Auto-Rotate of this app to ON / OFF / NOT SET for good. */
private static void showRuleDialog(final Context context,final String pkg){
dismissDialog();

if(pkg==null||!canDraw(context)){
return;
}

final String label=appLabel(context,pkg);
String rule=readRule(context,pkg);
final int[] choice=new int[]{rule.equals("yes")?0:rule.equals("no")?1:2};

android.app.AlertDialog.Builder builder=new android.app.AlertDialog.Builder(context,android.app.AlertDialog.THEME_DEVICE_DEFAULT_DARK);
builder.setTitle("Set Auto\u2013Rotate for "+label+" permanently?");
builder.setSingleChoiceItems(new CharSequence[]{"ON","OFF","NOT SET"},choice[0],new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
choice[0]=which;
}
});
builder.setNegativeButton("CANCEL",null);
builder.setPositiveButton("OK",new android.content.DialogInterface.OnClickListener(){
@Override
public void onClick(android.content.DialogInterface dialog,int which){
if(choice[0]==2){
// NOT SET: no rule, and the overlay stays away until reset
synchronized(SUPPRESSED_UNTIL){
SUPPRESSED_UNTIL.put(pkg,Long.valueOf(Long.MAX_VALUE));
}

AppLog.w("[INFO] [UnsetRotateOverlay] "+pkg+" stays NOT SET; overlay switched off until reset...");
CustomToast.show(context,label+" stays NOT SET: overlay switched off until reset");
return;
}

String newRule=choice[0]==0?"yes":"no";

saveRule(context,pkg,newRule);

// The app has a rule now, so nothing needs hiding for it
synchronized(SUPPRESSED_UNTIL){
SUPPRESSED_UNTIL.remove(pkg);
}

AutoRotateEngine.applyRuleNow(pkg);

AppLog.w("[INFO] [UnsetRotateOverlay] Auto-Rotate of "+pkg+" set to "+(choice[0]==0?"ON":"OFF")+" permanently from the overlay...");
CustomToast.show(context,"Auto\u2013Rotate of "+label+" set to "+(choice[0]==0?"ON":"OFF")+" permanently");
}
});

final android.app.AlertDialog dialog=builder.create();

try{
dialog.getWindow().setType(Build.VERSION.SDK_INT>=26
?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:WindowManager.LayoutParams.TYPE_PHONE);
}catch(Exception ignored){}

dialog.setOnDismissListener(new android.content.DialogInterface.OnDismissListener(){
@Override
public void onDismiss(android.content.DialogInterface d){
if(currentDialog==dialog){
currentDialog=null;
}
}
});

currentDialog=dialog;

try{
dialog.show();
}catch(Exception e){
currentDialog=null;
AppLog.w("[ERROR] [UnsetRotateOverlay] Could not show the rule dialog: "+e);
}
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

// The text color with the Text opacity setting applied (the colors given are solid)
private static int textOpacity(int color){
return withOpacity(color,ExtraSettings.getInt(ExtraSettings.UNSET_TEXT_OPACITY));
}

private static int withOpacity(int color,int percent){
int alpha=Math.round(255f*Math.max(0,Math.min(100,percent))/100f);
return (color&0x00FFFFFF)|(alpha<<24);
}

private static void showOnMainThread(final Context context,String pkg){
removeNow();

ExtraSettings.init(context);

if(!ExtraSettings.getBool(ExtraSettings.UNSET_HELPER_ENABLED)){
return;
}

if(pkg!=null&&pkg.equals(context.getPackageName())){
return;
}

if(isSuppressed(pkg)){
return;
}

if(!canDraw(context)){
if(!warnedNoPermission){
warnedNoPermission=true;
AppLog.w("[WARN] [UnsetRotateOverlay] Display over other apps is not allowed: the overlay for UNSET apps cannot be shown...");
}
return;
}

WindowManager manager=(WindowManager)context.getSystemService(Context.WINDOW_SERVICE);

if(manager==null){
return;
}

int textColor=ExtraSettings.getInt(ExtraSettings.UNSET_TEXT_COLOR)|0xFF000000;
int borderColor=ExtraSettings.getInt(ExtraSettings.UNSET_BORDER_COLOR)|0xFF000000;
int bgColor=ExtraSettings.getInt(ExtraSettings.UNSET_BG_COLOR)|0xFF000000;
int opacity=ExtraSettings.getInt(ExtraSettings.UNSET_BG_OPACITY);
int position=ExtraSettings.getInt(ExtraSettings.UNSET_POSITION);
long durationMs=ExtraSettings.getInt(ExtraSettings.UNSET_DURATION_MS);

lastDuration=durationMs;
final int fText=textColor;
final int fBorder=borderColor;
final int fBg=bgColor;

final DragBox box=new DragBox(context);
box.setOrientation(LinearLayout.HORIZONTAL);
box.setGravity(Gravity.CENTER_VERTICAL);
box.setPadding(dp(context,6),dp(context,3),dp(context,6),dp(context,3));

GradientDrawable boxBackground=new GradientDrawable();
boxBackground.setColor(withOpacity(bgColor,opacity));
// Square corners and a thin dotted border (1 dp dots, 1 dp gaps), like the About the App dialog
boxBackground.setStroke(Math.max(1,dp(context,1)),borderColor,Math.max(1,dp(context,1)),Math.max(1,dp(context,1)));
box.setBackground(boxBackground);
// Dashed strokes are only drawn by the software renderer on older Android versions
box.setLayerType(View.LAYER_TYPE_SOFTWARE,null);

ImageView icon=new ImageView(context);
icon.setImageResource(R.drawable.ic_menu_rotate);
icon.setColorFilter(textColor,PorterDuff.Mode.SRC_IN);
icon.setAlpha(ExtraSettings.getInt(ExtraSettings.UNSET_ICON_OPACITY)/100f);
LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(context,13),dp(context,13));
iconParams.rightMargin=dp(context,4);
box.addView(icon,iconParams);

TextView status=new TextView(context);
status.setTextColor(textOpacity(textColor));
status.setTextSize(TypedValue.COMPLEX_UNIT_SP,10);
status.setTypeface(Typeface.DEFAULT_BOLD);
status.setSingleLine(true);
LinearLayout.LayoutParams statusParams=new LinearLayout.LayoutParams(
ViewGroupWrap(),
ViewGroupWrap()
);
statusParams.rightMargin=dp(context,6);
box.addView(status,statusParams);

TextView on=makeButton(context,"ON");
TextView off=makeButton(context,"OFF");

LinearLayout.LayoutParams onParams=new LinearLayout.LayoutParams(ViewGroupWrap(),dp(context,20));
onParams.rightMargin=dp(context,3);
box.addView(on,onParams);
box.addView(off,new LinearLayout.LayoutParams(ViewGroupWrap(),dp(context,20)));

// Eye icon (like the Expanded Menu's hide icon): each tap pauses the overlay for this app a bit longer:
// 1st tap 15 s, 2nd 30 s, 3rd 2 min, 4th until the service restarts / RESET TO DEFAULTS / APPLY with this feature on.
// The eye fades toward the background color with every tap.
final String fPkg=pkg;
final ImageView again=new ImageView(context);
again.setImageResource(R.drawable.ic_menu_hide);
again.setScaleType(ImageView.ScaleType.FIT_CENTER);
again.setPadding(dp(context,2),dp(context,2),dp(context,2),dp(context,2));
again.setContentDescription("Hide the overlay for this app for a while");
again.setColorFilter(eyeColorFor(pkg,textColor),PorterDuff.Mode.SRC_IN);
again.setAlpha(ExtraSettings.getInt(ExtraSettings.UNSET_ICON_OPACITY)/100f);

LinearLayout.LayoutParams againParams=new LinearLayout.LayoutParams(dp(context,22),dp(context,20));
againParams.leftMargin=dp(context,4);
box.addView(again,againParams);

final Context eyeContext=context;

again.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(fPkg==null){
return;
}

// A short vibration tick for every tap (like the Floating Button's)
v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);

if(eyeAwaitingDouble){
// ----- Second tap in time: a double tap -----
eyeAwaitingDouble=false;

if(eyeSingleRunnable!=null){
HANDLER.removeCallbacks(eyeSingleRunnable);
eyeSingleRunnable=null;
}

// Reddish for a moment: red hue, the same saturation, lightness and brightness as the eye's own color
again.setColorFilter(withHue(fText,0f),PorterDuff.Mode.SRC_IN);

tapBusy=true;
holdOverlay();

HANDLER.postDelayed(new Runnable(){
@Override
public void run(){
tapBusy=false;

if(currentView!=box){
return;
}

int count=registerDoubleTap(fPkg);
String label=appLabel(eyeContext,fPkg);

removeNow();

if(count==1){
AppLog.w("[INFO] [UnsetRotateOverlay] Overlay switched off for "+fPkg+" for 5 min (double tap 1)...");
CustomToast.show(eyeContext,"Auto\u2013Rotate overlay switched off for "+label+" for 5 minutes");
}else{
// Second double tap and later: ask what to do with this app for good
AppLog.w("[INFO] [UnsetRotateOverlay] Double tap "+count+" for "+fPkg+": asking for a permanent Auto-Rotate rule...");
showRuleDialog(eyeContext,fPkg);
}
}
},TAP_DELAY_MS);
return;
}

if(tapBusy){
return;
}

// ----- First tap: the eye gets a new random hue and waits a moment for a second tap -----
int newColor=randomHueColor(fText,eyeColorFor(fPkg,fText));

synchronized(SUPPRESSED_UNTIL){
EYE_COLOR.put(fPkg,Integer.valueOf(newColor));
}

again.setColorFilter(newColor,PorterDuff.Mode.SRC_IN);

eyeAwaitingDouble=true;
tapBusy=true;
holdOverlay();

eyeSingleRunnable=new Runnable(){
@Override
public void run(){
eyeSingleRunnable=null;
eyeAwaitingDouble=false;
tapBusy=false;

if(currentView!=box){
// The overlay is gone already (another app came to the front)
return;
}

int level=registerTap(fPkg);

AppLog.w("[INFO] [UnsetRotateOverlay] Overlay switched off for "+fPkg+(level==1?" for 15 s":level==2?" for 30 s":level==3?" for 2 min":" until reset")+" (tap "+level+")...");
removeNow();

CustomToast.show(eyeContext,"Auto\u2013Rotate overlay switched off for "+appLabel(eyeContext,fPkg)
+(level==1?" for 15 seconds":level==2?" for 30 seconds":level==3?" for 2 minutes":" until reset"));
}
};

HANDLER.postDelayed(eyeSingleRunnable,DOUBLE_TAP_WAIT_MS);
}
});

currentStatus=status;
currentOn=on;
currentOff=off;

final Context ctx=context;
final long fDuration=durationMs;

on.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
pressRotationButton(ctx,box,(TextView)v,1,fText,fBorder,fBg,fDuration);
}
});

off.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
pressRotationButton(ctx,box,(TextView)v,0,fText,fBorder,fBg,fDuration);
}
});

updateState(context,textColor,borderColor,bgColor);

int type=Build.VERSION.SDK_INT>=26
?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:WindowManager.LayoutParams.TYPE_PHONE;

// Touchable (the buttons), but it never takes the keyboard focus away from the app
WindowManager.LayoutParams params=new WindowManager.LayoutParams(
WindowManager.LayoutParams.WRAP_CONTENT,
WindowManager.LayoutParams.WRAP_CONTENT,
type,
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
PixelFormat.TRANSLUCENT
);

int baseX=0;
int baseY;

if(position==0){
params.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
baseY=dp(context,48);
}else if(position==1){
params.gravity=Gravity.CENTER;
baseY=0;
}else{
params.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
baseY=dp(context,64);
}

// A position the user dragged the overlay to is used until the Position setting changes
android.content.SharedPreferences posPrefs=context.getSharedPreferences(POS_PREFS,Context.MODE_PRIVATE);

if(posPrefs.contains(POS_KEY_X)&&posPrefs.getInt(POS_KEY_FOR,-1)==position){
baseX=posPrefs.getInt(POS_KEY_X,0);
baseY=posPrefs.getInt(POS_KEY_Y,baseY);
}else if(posPrefs.contains(POS_KEY_X)){
posPrefs.edit().clear().apply();
}

params.x=baseX;
params.y=baseY;

box.setup(manager,params,position,posPrefs);

box.setAlpha(ExtraSettings.getInt(ExtraSettings.UNSET_OVERALL_OPACITY)/100f);
manager.addView(box,params);

// A saved position is checked against the screen as it is now once the overlay has its size
box.post(new Runnable(){
@Override
public void run(){
box.clampToScreen();
}
});

currentManager=manager;
currentView=box;

scheduleRemove(durationMs);
}

// The eye is the text color until it is tapped; after that it keeps the random hue of its last tap
private static int eyeColorFor(String pkg,int textColor){
synchronized(SUPPRESSED_UNTIL){
Integer saved=pkg==null?null:EYE_COLOR.get(pkg);
return saved==null?textColor:saved.intValue();
}
}

// ----- Colors: hue changes, lightness / saturation / perceived brightness stay -----

private static float[] toHsl(int color){
float r=Color.red(color)/255f;
float g=Color.green(color)/255f;
float b=Color.blue(color)/255f;

float max=Math.max(r,Math.max(g,b));
float min=Math.min(r,Math.min(g,b));
float l=(max+min)/2f;
float h=0f;
float sat=0f;
float d=max-min;

if(d>0.0001f){
sat=l>0.5f?d/(2f-max-min):d/(max+min);

if(max==r){
h=((g-b)/d)+(g<b?6f:0f);
}else if(max==g){
h=((b-r)/d)+2f;
}else{
h=((r-g)/d)+4f;
}

h*=60f;
}

return new float[]{h,sat,l};
}

private static int toByte(float value){
return Math.max(0,Math.min(255,Math.round(value*255f)));
}

private static int fromHsl(float h,float sat,float l){
h=((h%360f)+360f)%360f;

float c=(1f-Math.abs(2f*l-1f))*sat;
float x=c*(1f-Math.abs(((h/60f)%2f)-1f));
float m=l-c/2f;
float r;
float g;
float b;

if(h<60f){
r=c;g=x;b=0f;
}else if(h<120f){
r=x;g=c;b=0f;
}else if(h<180f){
r=0f;g=c;b=x;
}else if(h<240f){
r=0f;g=x;b=c;
}else if(h<300f){
r=x;g=0f;b=c;
}else{
r=c;g=0f;b=x;
}

return Color.rgb(toByte(r+m),toByte(g+m),toByte(b+m));
}

// How bright the eye sees the color (green counts most, blue least)
private static float luma(int color){
return (0.299f*Color.red(color)+0.587f*Color.green(color)+0.114f*Color.blue(color))/255f;
}

/** The color with another hue, the same saturation, and its lightness nudged so it looks as bright as before. */
private static int withHue(int base,float hue){
float[] hsl=toHsl(base);
float target=luma(base);
float l=hsl[2];
int color=fromHsl(hue,hsl[1],l);

for(int i=0;i<24;i++){
float diff=target-luma(color);

if(Math.abs(diff)<0.004f){
break;
}

float next=Math.max(0f,Math.min(1f,l+diff*0.5f));

if(next==l){
break;
}

l=next;
color=fromHsl(hue,hsl[1],l);
}

return color;
}

private static float hueDistance(float a,float b){
float d=Math.abs(a-b)%360f;
return d>180f?360f-d:d;
}

/** A random hue, at least 50 degrees away from the hue the element has now. */
private static int randomHueColor(int base,int current){
float currentHue=toHsl(current)[0];
float hue=0f;

for(int tries=0;tries<20;tries++){
hue=RANDOM.nextFloat()*360f;

if(hueDistance(hue,currentHue)>=50f){
break;
}
}

return withHue(base,hue);
}

// Stops the overlay from going away while a tapped element shows its tap colors
private static void holdOverlay(){
if(currentRemoveRunnable!=null){
HANDLER.removeCallbacks(currentRemoveRunnable);
}
}

/** ON / OFF: the label and border take the tap color (the opposite hue), then 300 ms later the rotation changes. */
private static void pressRotationButton(final Context ctx,final View owner,final TextView button,final int value,final int textColor,final int borderColor,final int bgColor,final long durationMs){
if(tapBusy){
return;
}

// A short vibration tick, like the Floating Button's
button.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);

boolean on=currentRotation(ctx)==1;
boolean active=(value==1)==on;

int tapColor=withHue(textColor,toHsl(textColor)[0]+180f);

GradientDrawable shape=new GradientDrawable();
shape.setStroke(Math.max(1,dp(ctx,1)),tapColor);
shape.setColor(active?tapColor:Color.TRANSPARENT);
button.setBackground(shape);
button.setTextColor(textOpacity(active?(bgColor|0xFF000000):tapColor));

tapBusy=true;
holdOverlay();

HANDLER.postDelayed(new Runnable(){
@Override
public void run(){
tapBusy=false;

if(currentView!=owner){
return;
}

setRotation(ctx,value,textColor,borderColor,bgColor,durationMs);

// Back to the normal look (also when the rotation could not be changed)
updateState(ctx,textColor,borderColor,bgColor);
scheduleRemove(durationMs);
}
},TAP_DELAY_MS);
}

private static class DragBox extends LinearLayout{
private WindowManager wm;
private WindowManager.LayoutParams lp;
private int position;
private android.content.SharedPreferences posPrefs;
private float downX,downY;
private int startX,startY;
private boolean dragging=false;
private final int slop;
private final int snap;

DragBox(Context context){
super(context);
slop=android.view.ViewConfiguration.get(context).getScaledTouchSlop();
snap=dp(context,SNAP_DP);
}

void setup(WindowManager manager,WindowManager.LayoutParams params,int pos,android.content.SharedPreferences prefs){
wm=manager;
lp=params;
position=pos;
posPrefs=prefs;
}

@Override
public boolean onInterceptTouchEvent(android.view.MotionEvent e){
switch(e.getActionMasked()){
case android.view.MotionEvent.ACTION_DOWN:
downX=e.getRawX();
downY=e.getRawY();
dragging=false;
break;
case android.view.MotionEvent.ACTION_MOVE:
if(!dragging&&lp!=null&&(Math.abs(e.getRawX()-downX)>slop||Math.abs(e.getRawY()-downY)>slop)){
beginDrag();
}
break;
}

return dragging;
}

private void beginDrag(){
dragging=true;
startX=lp.x;
startY=lp.y;

// While it is being moved it must not disappear
if(currentRemoveRunnable!=null){
HANDLER.removeCallbacks(currentRemoveRunnable);
}

if(getParent()!=null){
getParent().requestDisallowInterceptTouchEvent(true);
}
}

@Override
public boolean onTouchEvent(android.view.MotionEvent e){
switch(e.getActionMasked()){
case android.view.MotionEvent.ACTION_DOWN:
downX=e.getRawX();
downY=e.getRawY();
return true;
case android.view.MotionEvent.ACTION_MOVE:
if(!dragging&&(Math.abs(e.getRawX()-downX)>slop||Math.abs(e.getRawY()-downY)>slop)){
beginDrag();
}

if(dragging){
moveTo(e.getRawX()-downX,e.getRawY()-downY);
}
return true;
case android.view.MotionEvent.ACTION_UP:
case android.view.MotionEvent.ACTION_CANCEL:
if(dragging){
dragging=false;
savePosition();
scheduleRemove(lastDuration);
}
return true;
}

return super.onTouchEvent(e);
}

// Brings a restored position back onto the screen: it was saved when the screen was turned or sized differently
void clampToScreen(){
if(lp==null||wm==null||getWidth()<=0||getHeight()<=0){
return;
}

android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
int maxX=Math.max(0,(dm.widthPixels-getWidth())/2);
int minY;
int maxY;

if(position==1){
maxY=Math.max(0,(dm.heightPixels-getHeight())/2);
minY=-maxY;
}else{
minY=0;
maxY=Math.max(0,dm.heightPixels-getHeight());
}

int x=Math.max(-maxX,Math.min(maxX,lp.x));
int y=Math.max(minY,Math.min(maxY,lp.y));

if(x!=lp.x||y!=lp.y){
lp.x=x;
lp.y=y;

try{
wm.updateViewLayout(this,lp);
}catch(Exception ignored){}

if(posPrefs!=null&&posPrefs.contains(POS_KEY_X)){
savePosition();
}
}
}

private void moveTo(float dx,float dy){
android.util.DisplayMetrics dm=getResources().getDisplayMetrics();
int w=Math.max(getWidth(),1);
int h=Math.max(getHeight(),1);

// x is the distance from the horizontal center; y follows the gravity (top: from the top, bottom: from the bottom)
int x=Math.round(startX+dx);
int y=Math.round(position==2?startY-dy:startY+dy);

int maxX=Math.max(0,(dm.widthPixels-w)/2);
x=Math.max(-maxX,Math.min(maxX,x));

// Close to the middle of the screen: snap so the overlay is centered
if(Math.abs(x)<=snap){
x=0;
}

int maxY;
int minY;

if(position==1){
maxY=Math.max(0,(dm.heightPixels-h)/2);
minY=-maxY;
}else{
minY=0;
maxY=Math.max(0,dm.heightPixels-h);
}

y=Math.max(minY,Math.min(maxY,y));

lp.x=x;
lp.y=y;

try{
wm.updateViewLayout(this,lp);
}catch(Exception ignored){}
}

private void savePosition(){
try{
posPrefs.edit()
.putInt(POS_KEY_X,lp.x)
.putInt(POS_KEY_Y,lp.y)
.putInt(POS_KEY_FOR,position)
.apply();
}catch(Exception ignored){}
}
}

private static long lastDuration=3000L;

private static int ViewGroupWrap(){
return LinearLayout.LayoutParams.WRAP_CONTENT;
}

private static TextView makeButton(Context context,String label){
TextView button=new TextView(context);
button.setText(label);
button.setTextSize(TypedValue.COMPLEX_UNIT_SP,9);
button.setTypeface(Typeface.DEFAULT_BOLD);
button.setGravity(Gravity.CENTER);
button.setSingleLine(true);
button.setPadding(dp(context,6),0,dp(context,6),0);
button.setMinWidth(dp(context,26));
return button;
}

// The button of the current state is filled with the border color; the other one is only outlined
private static void updateState(Context context,int textColor,int borderColor,int bgColor){
if(currentStatus==null||currentOn==null||currentOff==null){
return;
}

boolean on=currentRotation(context)==1;

currentStatus.setText(on?"Auto–Rotate: ON":"Auto–Rotate: OFF");

styleButton(context,currentOn,on,textColor,borderColor,bgColor);
styleButton(context,currentOff,!on,textColor,borderColor,bgColor);
}

private static void styleButton(Context context,TextView button,boolean active,int textColor,int borderColor,int bgColor){
GradientDrawable shape=new GradientDrawable();
shape.setStroke(Math.max(1,dp(context,1)),borderColor);
shape.setColor(active?borderColor:Color.TRANSPARENT);
button.setBackground(shape);
button.setTextColor(textOpacity(active?(bgColor|0xFF000000):textColor));
}

private static void setRotation(Context context,int value,int textColor,int borderColor,int bgColor,long durationMs){
try{
if(Build.VERSION.SDK_INT>=23&&!Settings.System.canWrite(context)){
AppLog.w("[WARN] [UnsetRotateOverlay] Modify system settings is not allowed: Auto–Rotate was not changed...");
return;
}

Settings.System.putInt(context.getContentResolver(),Settings.System.ACCELEROMETER_ROTATION,value);

AppLog.w("[INFO] [UnsetRotateOverlay] Auto–Rotate set to "+(value==1?"ON":"OFF")+" from the overlay (the app's rule stays NOT SET)...");
}catch(Exception e){
AppLog.w("[ERROR] [UnsetRotateOverlay] Could not change Auto–Rotate: "+e);
}

updateState(context,textColor,borderColor,bgColor);

// Every tap gives the overlay a fresh time on screen
scheduleRemove(durationMs);
}

private static void scheduleRemove(long durationMs){
if(currentRemoveRunnable!=null){
HANDLER.removeCallbacks(currentRemoveRunnable);
}

currentRemoveRunnable=new Runnable(){
@Override
public void run(){
removeNow();
}
};

HANDLER.postDelayed(currentRemoveRunnable,Math.max(500L,durationMs));
}

private static void removeNow(){
if(currentRemoveRunnable!=null){
HANDLER.removeCallbacks(currentRemoveRunnable);
currentRemoveRunnable=null;
}

eyeAwaitingDouble=false;

if(eyeSingleRunnable!=null){
HANDLER.removeCallbacks(eyeSingleRunnable);
eyeSingleRunnable=null;
}

if(currentManager!=null&&currentView!=null){
try{
currentManager.removeView(currentView);
}catch(Exception ignored){}
}

tapBusy=false;
currentManager=null;
currentView=null;
currentStatus=null;
currentOn=null;
currentOff=null;
}

}
