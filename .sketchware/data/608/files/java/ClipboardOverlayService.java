package com.mifamiliaz.nbw3;

import android.app.Service;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Clipboard overlay: a transparent window over other apps with the Clipboard History, newest first, 10 entries per page.
 *
 * - The title bar moves the window; the [ x ] box at its right turns the overlay switch off (Clipboard History settings).
 * - The box left of the [ x ] box collapses the window to its title bar (shorter) and opens it again.
 * - The grip in the bottom-right corner resizes it. The window starts at half the screen width and height.
 * - Every entry has Copy, Paste, two scroll buttons and Delete (Delete moves the entry to the Trash of Clipboard History).
 * - Font size, text color, background color and their opacity come from the Clipboard History settings.
 *
 * Needs "Display over other apps". The window has square corners.
 */
public class ClipboardOverlayService extends Service{

private static final String ACTION_STOP="com.mifamiliaz.nbw3.CLIP_OVERLAY_STOP";
private static final String ACTION_REFRESH="com.mifamiliaz.nbw3.CLIP_OVERLAY_REFRESH";

// Sent (inside this app only) when the overlay turned itself off: the x box, or the permission was taken away.
// The Clipboard History page listens to it so its overlay switch follows at once.
public static final String ACTION_CLOSED="com.mifamiliaz.nbw3.CLIP_OVERLAY_CLOSED";

/** Tells this app that the overlay is off now (the saved setting is already off). */
public static void notifyClosed(Context context){
try{
Intent intent=new Intent(ACTION_CLOSED);
intent.setPackage(context.getPackageName());
context.sendBroadcast(intent);
}catch(Throwable ignored){
}
}
private static final String LOG_TAG="[ClipboardOverlay]";

private static final int PAGE_SIZE=10;
private static final int MIN_W_DP=170;
private static final int MIN_H_DP=150;
private static final long POLL_MS=2000L;
private static final int TITLE_H_DP=32;

private WindowManager windowManager;
private WindowManager.LayoutParams params;
private FrameLayout root;
private LinearLayout itemBox;
private ScrollView scroll;
private TextView pageLabel;
private TextView prevButton;
private TextView nextButton;

private final Handler ui=new Handler(Looper.getMainLooper());
private ClipboardDb db;
private float density;

private List<ClipboardDb.Clip> clips=new ArrayList<ClipboardDb.Clip>();
private int page=0;
// Entries tapped open: they show twice the lines
private final java.util.HashSet<Long> expanded=new java.util.HashSet<Long>();
// Per entry: the first text line shown, and the longer text once it has been read
private final java.util.HashMap<Long,Integer> firstLines=new java.util.HashMap<Long,Integer>();
private final java.util.HashMap<Long,String> fullTexts=new java.util.HashMap<Long,String>();
private static final int FULL_MAX=20000;
private int lastCount=-1;
private boolean loading=false;

// Collapsed: only the title bar shows, in a shorter window. The size of the open window is kept in expW and expH meanwhile.
private boolean collapsed=false;
// Third mode (always collapsed too): only the square paste button
private boolean bubble=false;
private static final int BUBBLE_W_DP=26; // the same size as the title bar's buttons
private static final int BUBBLE_H_DP=24;
private int expW=0;
private int expH=0;
private boolean shown=false;
private Context overlayHost;

// ----- Public helpers -----

public static boolean canDraw(Context context){
if(Build.VERSION.SDK_INT<23){
return true;
}
return Settings.canDrawOverlays(context);
}

public static boolean isEnabledInPrefs(Context context){
return ClipboardPrefs.getBool(context,ClipboardPrefs.OVERLAY_ENABLED);
}

public static void start(Context context){
try{
context.startService(new Intent(context,ClipboardOverlayService.class));
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to start: "+e.getMessage());
}
}

public static void stop(Context context){
try{
context.stopService(new Intent(context,ClipboardOverlayService.class));
}catch(Exception ignored){
}
}

/** The settings were saved: the window picks up font and colors right away. */
public static void refreshSettings(Context context){
if(!isEnabledInPrefs(context)||!canDraw(context)){
return;
}

try{
Intent intent=new Intent(context,ClipboardOverlayService.class);
intent.setAction(ACTION_REFRESH);
context.startService(intent);
}catch(Exception e){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to refresh: "+e.getMessage());
}
}

// ----- Service -----

@Override
public IBinder onBind(Intent intent){
return null;
}

@Override
public void onCreate(){
super.onCreate();
density=getResources().getDisplayMetrics().density;
windowManager=(WindowManager)getSystemService(Context.WINDOW_SERVICE);
db=ClipboardDb.get(this);
}

@Override
public int onStartCommand(Intent intent,int flags,int startId){
String action=intent!=null?intent.getAction():null;

if(ACTION_STOP.equals(action)){
removeOverlay();
stopSelf();
return START_NOT_STICKY;
}

if(!canDraw(this)||!isEnabledInPrefs(this)){
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_ENABLED,false);
removeOverlay();
stopSelf();
notifyClosed(this);
return START_NOT_STICKY;
}

if(shown&&ACTION_REFRESH.equals(action)){
rebuild();
}else if(!shown){
showOverlay();
}

return START_STICKY;
}

@Override
public void onConfigurationChanged(Configuration newConfig){
super.onConfigurationChanged(newConfig);

if(shown){
clampToScreen();
applyLayout();
rebuild();
}
}

@Override
public void onDestroy(){
removeOverlay();
super.onDestroy();
}

// ----- Window -----

private int overlayType(){
if(Build.VERSION.SDK_INT>=26){
return WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
}
return WindowManager.LayoutParams.TYPE_PHONE;
}

private int dp(int v){
return Math.round(v*density);
}

private int screenW(){
return getResources().getDisplayMetrics().widthPixels;
}

private int screenH(){
return getResources().getDisplayMetrics().heightPixels;
}

private void showOverlay(){
try{
int w=ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_W);
int h=ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_H);
int x=ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_X);
int y=ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_Y);

// First start: half the screen, in the middle
if(w<=0||h<=0){
w=screenW()/2;
h=screenH()/2;
x=-1;
y=-1;
}

expW=w;
expH=h;
collapsed=ClipboardPrefs.getBool(this,ClipboardPrefs.OVERLAY_COLLAPSED);
bubble=collapsed&&ClipboardPrefs.getBool(this,ClipboardPrefs.OVERLAY_BUBBLE);

overlayHost=OverlayHost.context(this,ExtraSettings.CLIP_ACCESSIBILITY);
windowManager=OverlayHost.manager(overlayHost);

params=new WindowManager.LayoutParams(
w,
h,
OverlayHost.type(overlayHost),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
PixelFormat.TRANSLUCENT
);
params.gravity=Gravity.TOP|Gravity.START;
params.x=x>=0?x:(screenW()-w)/2;
params.y=y>=0?y:(screenH()-h)/2;

if(collapsed){
sizeCollapsed();
}

clampToScreen();

root=new FrameLayout(this);
OverlayHost.add(this,ExtraSettings.CLIP_ACCESSIBILITY,root,params);
shown=true;
rebuild();
ui.postDelayed(poll,POLL_MS);
AppLog.w("[INFO] "+LOG_TAG+" Overlay shown, restored mode: "+(bubble?"paste button":collapsed?"title bar":"full window")+"...");
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to show the overlay: "+t.getClass().getSimpleName()+"...");
shown=false;
stopSelf();
}
}

private void removeOverlay(){
closePasteMenu();
ui.removeCallbacks(poll);
ui.removeCallbacks(rebuildLater);

if(root!=null){
try{
windowManager.removeView(root);
}catch(Exception ignored){
}
root=null;
}

shown=false;
}

private void clampToScreen(){
int minW=bubble?dp(BUBBLE_W_DP):collapsed?dp(60):dp(MIN_W_DP);
int minH=bubble?dp(BUBBLE_H_DP):collapsed?dp(TITLE_H_DP):dp(MIN_H_DP);
params.width=Math.max(minW,Math.min(params.width,screenW()));
params.height=Math.max(minH,Math.min(params.height,screenH()));
params.x=Math.max(0,Math.min(params.x,screenW()-params.width));
params.y=Math.max(0,Math.min(params.y,screenH()-params.height));
}

private void applyLayout(){
if(root==null){
return;
}

try{
windowManager.updateViewLayout(root,params);
}catch(Throwable ignored){
}
}

private void saveGeometry(){
ClipboardPrefs.setInt(this,ClipboardPrefs.OVERLAY_X,params.x);
ClipboardPrefs.setInt(this,ClipboardPrefs.OVERLAY_Y,params.y);
// While collapsed, the size of the open window is what is kept
ClipboardPrefs.setInt(this,ClipboardPrefs.OVERLAY_W,collapsed&&expW>0?expW:params.width);
ClipboardPrefs.setInt(this,ClipboardPrefs.OVERLAY_H,collapsed&&expH>0?expH:params.height);
}

// ----- Style -----

private int argb(int rgb,int percent){
int a=Math.max(0,Math.min(100,percent))*255/100;
return (a<<24)|(rgb&0xFFFFFF);
}

private int fgColor(){
return argb(ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FG),ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FG_ALPHA));
}

private int bgPercent(){
return ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_BG_ALPHA);
}

private int bgColor(){
return argb(ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_BG),bgPercent());
}

/** Font size: Auto follows the window width; the other four are two steps smaller and two steps bigger than 14 sp. */
private float fontSp(){
int mode=ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FONT);

switch(mode){
case 1:
return 10f;
case 2:
return 12f;
case 3:
return 16f;
case 4:
return 18f;
default:
float widthDp=(collapsed&&expW>0?expW:params.width)/density;
return Math.max(10f,Math.min(18f,widthDp/22f));
}
}

// How long a button stays lit after the finger lifts, before it acts
private static final long TAP_HOLD_MS=100L;
private static final int TAP_FG=0xFFFFFFFF;

/** One short tick under the finger. The phone's own touch vibration setting can still switch it off. */
private void buzz(View v){
v.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY,android.view.HapticFeedbackConstants.FLAG_IGNORE_VIEW_SETTING);
}

/** Lights the view up, then runs its action once the hold is over. */
private void holdThen(final View v,final Runnable action){
if(v.isActivated()){
return;
}
buzz(v);
v.setActivated(true);
v.invalidate();
ui.postDelayed(new Runnable(){
@Override
public void run(){
v.setActivated(false);
v.invalidate();
action.run();
}
},TAP_HOLD_MS);
}

private final class TapText extends TextView{
boolean button;

TapText(){
super(ClipboardOverlayService.this);
}

@Override
public boolean performClick(){
if(!button){
return super.performClick();
}
holdThen(this,new Runnable(){
@Override
public void run(){
TapText.super.performClick();
}
});
return true;
}
}

/** White lettering while pressed and during the hold. */
private void asButton(TextView t){
((TapText)t).button=true;
int normal=t.getCurrentTextColor();
t.setTextColor(new android.content.res.ColorStateList(
new int[][]{{android.R.attr.state_pressed},{android.R.attr.state_activated},{}},
new int[]{TAP_FG,TAP_FG,normal}));
}

private TextView textView(String value,float sp,boolean bold){
TextView t=new TapText();
t.setText(value);
t.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
t.setTextColor(fgColor());

if(bold){
t.setTypeface(Typeface.DEFAULT_BOLD);
}

return t;
}

private GradientDrawable square(int fill,int stroke){
GradientDrawable d=new GradientDrawable();
d.setColor(fill);
d.setStroke(dp(1),stroke);
return d;
}

// Tap colors: blue for ordinary buttons, red for Delete and the x box
private static final int TAP_BLUE=0xAA2979FF;
private static final int TAP_RED=0xAAE53935;

private android.graphics.drawable.Drawable pressable(int stroke,int tap){
android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
states.addState(new int[]{android.R.attr.state_pressed},square(tap,stroke));
states.addState(new int[]{android.R.attr.state_activated},square(tap,stroke));
states.addState(new int[0],square(0x00000000,stroke));
return states;
}

// ----- Collapse / expand -----

/** Width of the collapsed window: just enough for the title and the two boxes. */
private int collapsedWidth(){
float sp=Math.max(11f,fontSp());
Paint paint=new Paint();
paint.setTypeface(Typeface.DEFAULT_BOLD);
paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,getResources().getDisplayMetrics()));
int text=(int)Math.ceil(paint.measureText("Clipboard History"));
int w=text+dp(8)+dp(8)+dp(26)+dp(4)+dp(26)+dp(4)+dp(2);
return Math.max(dp(120),Math.min(w,screenW()));
}

private void sizeCollapsed(){
params.width=bubble?dp(BUBBLE_W_DP):collapsedWidth();
params.height=bubble?dp(BUBBLE_H_DP):dp(TITLE_H_DP);
}

/** Title bar mode back to the full window, with the size it had before it was collapsed. */
private void expandFromTitleBar(){
collapsed=false;
bubble=false;
params.width=expW>0?expW:screenW()/2;
params.height=expH>0?expH:screenH()/2;
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_BUBBLE,false);
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_COLLAPSED,false);
AppLog.w("[INFO] "+LOG_TAG+" Mode saved: full window...");
clampToScreen();
saveGeometry();
applyLayout();
ui.removeCallbacks(rebuildLater);
ui.post(rebuildLater);
}

/** Double tap on the title. Full window: half the screen, centered. Title bar only: the full window comes back. */
private void resetSize(){
if(params==null||root==null){
return;
}
if(collapsed){
expandFromTitleBar();
return;
}
params.width=screenW()/2;
params.height=screenH()/2;
params.x=(screenW()-params.width)/2;
params.y=(screenH()-params.height)/2;
clampToScreen();
expW=params.width;
expH=params.height;
saveGeometry();
applyLayout();
ui.removeCallbacks(rebuildLater);
ui.post(rebuildLater);
}

/** The minimize / maximize box: only the title bar stays, or the whole window comes back. */
private void toggleCollapsed(){
if(params==null||root==null){
return;
}

if(bubble){
bubble=false;
collapsed=false;
params.width=expW>0?expW:screenW()/2;
params.height=expH>0?expH:screenH()/2;
}else if(collapsed){
bubble=true;
sizeCollapsed();
}else{
expW=params.width;
expH=params.height;
collapsed=true;
sizeCollapsed();
}

ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_BUBBLE,bubble);
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_COLLAPSED,collapsed);
AppLog.w("[INFO] "+LOG_TAG+" Mode saved: "+(bubble?"paste button":collapsed?"title bar":"full window")+"...");
clampToScreen();
saveGeometry();
applyLayout();

// Built a moment later, not inside the click that asked for it
ui.removeCallbacks(rebuildLater);
ui.post(rebuildLater);
}

/** Icon of the minimize / maximize box, drawn in code: a bar while open (minimize), a square while collapsed (maximize). */
private final class WindowIcon extends View{
private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final boolean square;

WindowIcon(boolean square,int color){
super(ClipboardOverlayService.this);
this.square=square;
paint.setColor(color);
paint.setStyle(Paint.Style.STROKE);
paint.setStrokeWidth(Math.max(2f,density*1.6f));
}

@Override
public boolean performClick(){
holdThen(this,new Runnable(){
@Override
public void run(){
WindowIcon.super.performClick();
}
});
return true;
}

@Override
protected void drawableStateChanged(){
super.drawableStateChanged();
invalidate();
}

@Override
protected void onDraw(Canvas canvas){
paint.setColor(isPressed()||isActivated()?TAP_FG:fgColor());
float w=getWidth();
float h=getHeight();
float s=Math.min(w,h)*0.42f;
float cx=w/2f;
float cy=h/2f;

if(square){
canvas.drawRect(cx-s/2f,cy-s/2f,cx+s/2f,cy+s/2f,paint);
}else{
canvas.drawLine(cx-s/2f,cy+s/2f,cx+s/2f,cy+s/2f,paint);
}
}
}

/** A bordered button picture: 0 copy, 1 delete, 2 scroll up, 3 scroll down. */
private final class ButtonIcon extends android.graphics.drawable.Drawable{
private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final int kind;

ButtonIcon(int kind,int color){
this.kind=kind;
paint.setColor(color);
paint.setStyle(Paint.Style.STROKE);
paint.setStrokeWidth(Math.max(2f,density*1.4f));
}

@Override
public void draw(Canvas canvas){
android.graphics.Rect r=getBounds();
float edge=paint.getStrokeWidth()/2f;
int shade=fgColor();
for(int state:getState()){
if(state==android.R.attr.state_pressed||state==android.R.attr.state_activated){
shade=TAP_FG;
}
}
paint.setColor(shade);
for(int state:getState()){
if(state==android.R.attr.state_pressed||state==android.R.attr.state_activated){
Paint fill=new Paint();
fill.setColor(kind==4?TAP_RED:TAP_BLUE);
canvas.drawRect(r,fill);
}
}
canvas.drawRect(r.left+edge,r.top+edge,r.right-edge,r.bottom-edge,paint);
float x=r.exactCenterX();
float y=r.exactCenterY();
float u=Math.min(r.width(),r.height())/10f;

if(kind==0){
canvas.drawRect(x-2.5f*u,y-2.5f*u,x+u,y+u,paint);
canvas.drawRect(x-u,y-u,x+2.5f*u,y+2.5f*u,paint);
}else if(kind==1){
// Clipboard board with its clip and two lines of text
canvas.drawRect(x-2.3f*u,y-2f*u,x+2.3f*u,y+3f*u,paint);
canvas.drawRect(x-u,y-3f*u,x+u,y-u,paint);
canvas.drawLine(x-1.2f*u,y+0.4f*u,x+1.2f*u,y+0.4f*u,paint);
canvas.drawLine(x-1.2f*u,y+1.7f*u,x+1.2f*u,y+1.7f*u,paint);
}else if(kind==4){
canvas.drawLine(x-2.8f*u,y-1.8f*u,x+2.8f*u,y-1.8f*u,paint);
canvas.drawLine(x-u,y-2.8f*u,x+u,y-2.8f*u,paint);
canvas.drawRect(x-2f*u,y-1.8f*u,x+2f*u,y+2.8f*u,paint);
}else{
float tip=kind==2?-1.5f*u:1.5f*u;
canvas.drawLine(x-2.5f*u,y-tip,x,y+tip,paint);
canvas.drawLine(x,y+tip,x+2.5f*u,y-tip,paint);
}
}

@Override
public boolean isStateful(){
return true;
}

@Override
protected boolean onStateChange(int[] state){
invalidateSelf();
return true;
}

@Override
public void setAlpha(int alpha){
paint.setAlpha(alpha);
}

@Override
public void setColorFilter(android.graphics.ColorFilter filter){
paint.setColorFilter(filter);
}

@Override
public int getOpacity(){
return PixelFormat.TRANSLUCENT;
}
}

// ----- Build -----

/** Builds the whole window content again (first show, new settings, new window size, new screen orientation). */
/** Rebuilds the window content from the main loop, after the current touch event has finished. */
private final Runnable rebuildLater=new Runnable(){
@Override
public void run(){
rebuild();
}
};

private boolean rebuilding=false;

private void rebuild(){
if(root==null||rebuilding){
return;
}

rebuilding=true;
closePasteMenu();

final int listY=scroll!=null?scroll.getScrollY():0;

try{
rebuildNow();
if(scroll!=null&&listY>0){
final ScrollView list=scroll;
list.post(new Runnable(){
@Override
public void run(){
list.scrollTo(0,listY);
}
});
}
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to build the window: "+t.getClass().getSimpleName()+"...");
}

rebuilding=false;
}

private void rebuildNow(){
root.removeAllViews();

float sp=fontSp();
int fg=fgColor();

if(bubble){
buildBubble(fg);
return;
}
int line=argb(ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FG),35);

LinearLayout column=new LinearLayout(this);
column.setOrientation(LinearLayout.VERTICAL);
column.setBackground(square(bgColor(),line));
root.addView(column,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

// Title bar, like a desktop window: title on the left, [ x ] box on the right
LinearLayout title=new LinearLayout(this);
title.setOrientation(LinearLayout.HORIZONTAL);
title.setGravity(Gravity.CENTER_VERTICAL);
title.setPadding(dp(8),0,dp(4),0);
title.setBackgroundColor(argb(ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FG),20));

TextView titleText=textView("Clipboard History",Math.max(11f,sp),true);
titleText.setSingleLine(true);
titleText.setEllipsize(android.text.TextUtils.TruncateAt.END);
title.addView(titleText,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final WindowIcon toggle=new WindowIcon(false,fg);
toggle.setBackground(pressable(fg,TAP_BLUE));
toggle.setContentDescription(collapsed?"Shrink to a paste button":"Collapse the clipboard overlay to its title bar");
toggle.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
toggleCollapsed();
}
});
if(collapsed){
// Title bar mode: tap shrinks to the paste button, hold brings the full window back
toggle.setOnLongClickListener(new View.OnLongClickListener(){
@Override
public boolean onLongClick(View v){
buzz(v);
ui.post(new Runnable(){
@Override
public void run(){
if(params!=null&&root!=null&&collapsed&&!bubble){
expandFromTitleBar();
}
}
});
return true;
}
});
}
LinearLayout.LayoutParams toggleParams=new LinearLayout.LayoutParams(dp(26),dp(24));
toggleParams.rightMargin=dp(4);
title.addView(toggle,toggleParams);

TextView close=textView("x",Math.max(11f,sp),true);
close.setGravity(Gravity.CENTER);
asButton(close);
close.setBackground(pressable(fg,TAP_RED));
close.setContentDescription("Turn the clipboard overlay off");
close.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
ClipboardPrefs.setBool(ClipboardOverlayService.this,ClipboardPrefs.OVERLAY_ENABLED,false);
saveGeometry();
removeOverlay();
stopSelf();
notifyClosed(ClipboardOverlayService.this);
}
});
title.addView(close,new LinearLayout.LayoutParams(dp(26),dp(24)));
column.addView(title,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(TITLE_H_DP)));
title.setOnTouchListener(new DragListener());

// The title text drags like the rest of the bar, and a double tap resets the size
final DragListener titleDrag=new DragListener();
final android.view.GestureDetector taps=new android.view.GestureDetector(this,new android.view.GestureDetector.SimpleOnGestureListener(){
@Override
public boolean onDoubleTapEvent(MotionEvent e){
if(e.getActionMasked()==MotionEvent.ACTION_UP){
if(root!=null){
buzz(root);
}
ui.post(new Runnable(){
@Override
public void run(){
resetSize();
}
});
}
return true;
}
});
titleText.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,MotionEvent e){
taps.onTouchEvent(e);
titleDrag.onTouch(v,e);
return true;
}
});

if(collapsed){
// Only the title bar: no list, pager or resize grip
itemBox=null;
scroll=null;
pageLabel=null;
prevButton=null;
nextButton=null;
params.width=collapsedWidth();
params.height=dp(TITLE_H_DP);
clampToScreen();
applyLayout();
return;
}

// Entries
scroll=new ScrollView(this);
scroll.setFillViewport(false);
itemBox=new LinearLayout(this);
itemBox.setOrientation(LinearLayout.VERTICAL);
itemBox.setPadding(dp(6),dp(4),dp(6),dp(4));
scroll.addView(itemBox,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
column.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

// Pager (the bottom-right corner is left free for the resize grip)
LinearLayout pager=new LinearLayout(this);
pager.setOrientation(LinearLayout.HORIZONTAL);
pager.setGravity(Gravity.CENTER_VERTICAL);
pager.setPadding(dp(6),0,dp(30),0);
pager.setBackgroundColor(argb(ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FG),12));

prevButton=textView("< Prev",Math.max(11f,sp),true);
asButton(prevButton);
prevButton.setBackground(pressable(0x00000000,TAP_BLUE));
prevButton.setPadding(dp(8),dp(4),dp(8),dp(4));
prevButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(page>0){
page--;
showPage(true);
}
}
});
pager.addView(prevButton);

pageLabel=textView("",Math.max(11f,sp),false);
pageLabel.setGravity(Gravity.CENTER);
pager.addView(pageLabel,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

nextButton=textView("Next >",Math.max(11f,sp),true);
asButton(nextButton);
nextButton.setBackground(pressable(0x00000000,TAP_BLUE));
nextButton.setPadding(dp(8),dp(4),dp(8),dp(4));
nextButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(page<pageCount()-1){
page++;
showPage(true);
}
}
});
pager.addView(nextButton);
column.addView(pager,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(32)));

// Resize grip, bottom-right corner
TextView grip=textView("\u25E2",14f,false);
grip.setGravity(Gravity.CENTER);
grip.setOnTouchListener(new ResizeListener());
FrameLayout.LayoutParams gripParams=new FrameLayout.LayoutParams(dp(28),dp(28));
gripParams.gravity=Gravity.BOTTOM|Gravity.END;
root.addView(grip,gripParams);

showPage(false);
reload();
}

/** Moves one entry's text; a long entry first gets more than its 700 character preview. */
private void scrollEntry(final TextView body,final ClipboardDb.Clip clip,final int direction){
final Long id=Long.valueOf(clip.id);
if(direction<0||fullTexts.containsKey(id)||clip.preview==null||clip.length<=clip.preview.length()){
moveLater(body,clip.id,direction);
return;
}

new Thread(new Runnable(){
@Override
public void run(){
String text=null;
try{
ClipboardDb.Clip full=db.getClip(clip.id);
text=full!=null?full.content:null;
}catch(Throwable ignored){
}
final String content=text;
ui.post(new Runnable(){
@Override
public void run(){
if(content!=null){
String shownText=content.length()>FULL_MAX?content.substring(0,FULL_MAX)+"...":content;
shownText=shownText.replace('\r',' ');
fullTexts.put(id,shownText);
body.setText(shownText);
}
moveLater(body,clip.id,direction);
}
});
}
}).start();
}

/** Waits for the text to be laid out, then moves by one view less a line. */
private void moveLater(final TextView body,final long clipId,final int direction){
body.post(new Runnable(){
@Override
public void run(){
android.text.Layout layout=body.getLayout();
if(layout==null){
return;
}
Long id=Long.valueOf(clipId);
int visible=expanded.contains(id)?34:4;
Integer saved=firstLines.get(id);
int first=(saved!=null?saved.intValue():0)+direction*(visible-1);
first=Math.max(0,Math.min(first,layout.getLineCount()-visible));
firstLines.put(id,Integer.valueOf(first));
body.scrollTo(0,layout.getLineTop(first));
}
});
}

/** Words while the five buttons fit the window, icons when they do not. */
private void fitActions(LinearLayout actions){
float needed=0;
for(int b=0;b<actions.getChildCount();b++){
TextView button=(TextView)actions.getChildAt(b);
needed+=button.getPaint().measureText((String)button.getTag())+dp(10)+(b>0?dp(4):0);
}
boolean icons=needed>params.width-dp(22);
// Icons shrink when even five of them do not fit. 0 = words
int side=icons?Math.max(1,Math.min(dp(32),(params.width-dp(22)-dp(4)*(actions.getChildCount()-1))/actions.getChildCount())):0;
if(Integer.valueOf(side).equals(actions.getTag())){
return;
}
actions.setTag(Integer.valueOf(side));

for(int b=0;b<actions.getChildCount();b++){
TextView button=(TextView)actions.getChildAt(b);
button.setText(icons?"":(String)button.getTag());
button.setBackground(icons?new ButtonIcon(b,fgColor()):pressable(fgColor(),b==4?TAP_RED:TAP_BLUE));
ViewGroup.LayoutParams size=button.getLayoutParams();
size.width=icons?side:ViewGroup.LayoutParams.WRAP_CONTENT;
button.setLayoutParams(size);
}
}

/** While the grip is dragged, every entry's buttons follow the width at once. */
private void fitAllActions(){
if(itemBox==null){
return;
}
for(int i=0;i<itemBox.getChildCount();i++){
View row=itemBox.getChildAt(i);
if(row instanceof LinearLayout){
// A row holds the text first and its buttons second
fitActions((LinearLayout)((LinearLayout)row).getChildAt(1));
}
}
}

/** The smallest mode: one square paste button. A tap opens the full window, a drag moves it. */
private void buildBubble(int fg){
itemBox=null;
scroll=null;
pageLabel=null;
prevButton=null;
nextButton=null;

View paste=new View(this){
private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);

@Override
public boolean performClick(){
final View self=this;
holdThen(self,new Runnable(){
@Override
public void run(){
openFromPaste(self);
}
});
return true;
}

@Override
protected void onDraw(Canvas canvas){
int fg=isPressed()||isActivated()?TAP_FG:fgColor();
int solid=0xB3000000| // 70% opaque, 30% see-through
ClipboardPrefs.getInt(ClipboardOverlayService.this,ClipboardPrefs.OVERLAY_BG);
float u=Math.min(getWidth(),getHeight())/24f;
float x=getWidth()/2f;
float y=getHeight()/2f;

// Solid square with a border
canvas.drawColor(solid);
if(isPressed()||isActivated()){
canvas.drawColor(TAP_BLUE);
}
paint.setColor(fg);
paint.setStyle(Paint.Style.STROKE);
paint.setStrokeWidth(density);
canvas.drawRect(density/2f,density/2f,getWidth()-density/2f,getHeight()-density/2f,paint);

// Clipboard: board, filled clip on top, three lines of text
canvas.drawRect(x-6f*u,y-6f*u,x+6f*u,y+8f*u,paint);
paint.setStyle(Paint.Style.FILL);
canvas.drawRect(x-3f*u,y-8f*u,x+3f*u,y-4.5f*u,paint);
paint.setStyle(Paint.Style.STROKE);
for(int i=0;i<3;i++){
float line=y-1f*u+i*3f*u;
canvas.drawLine(x-3.5f*u,line,x+3.5f*u,line,paint);
}
}
};
paste.setContentDescription("Paste button: open the clipboard overlay");
final DragListener drag=new DragListener();
final int slop=android.view.ViewConfiguration.get(this).getScaledTouchSlop();
paste.setOnTouchListener(new View.OnTouchListener(){
private float downX;
private float downY;
private boolean moved;

@Override
public boolean onTouch(View v,MotionEvent e){
int action=e.getActionMasked();
if(action==MotionEvent.ACTION_DOWN){
v.setPressed(true);
v.invalidate();
downX=e.getRawX();
downY=e.getRawY();
moved=false;
}else if(action==MotionEvent.ACTION_MOVE){
if(!moved&&Math.hypot(e.getRawX()-downX,e.getRawY()-downY)<slop){
return true;
}
moved=true;
v.setPressed(false);
v.invalidate();
}
drag.onTouch(v,e);
if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
v.setPressed(false);
v.invalidate();
}
if(action==MotionEvent.ACTION_UP&&!moved){
v.performClick();
}
return true;
}
});
root.addView(paste,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));
sizeCollapsed();
clampToScreen();
applyLayout();
}

private void openFromPaste(View paste){
// Ignore a late tap on a button that has already been replaced
if(bubble&&paste.getParent()!=null){
toggleCollapsed();
}
}

private int pageCount(){
return Math.max(1,(clips.size()+PAGE_SIZE-1)/PAGE_SIZE);
}

private void showPage(boolean scrollToTop){
if(itemBox==null){
return;
}

int pages=pageCount();
page=Math.max(0,Math.min(page,pages-1));
itemBox.removeAllViews();

float sp=fontSp();
int line=argb(ClipboardPrefs.getInt(this,ClipboardPrefs.OVERLAY_FG),25);

if(clips.isEmpty()){
TextView empty=textView(loading?"Loading...":"Nothing copied yet.",sp,false);
empty.setPadding(dp(4),dp(8),dp(4),dp(8));
itemBox.addView(empty);
}

int from=page*PAGE_SIZE;
int to=Math.min(clips.size(),from+PAGE_SIZE);

for(int i=from;i<to;i++){
final ClipboardDb.Clip clip=clips.get(i);

LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.VERTICAL);
row.setPadding(dp(4),dp(6),dp(4),dp(6));

String preview=clip.preview!=null?clip.preview.replace('\r',' '):"";

if(clip.length>preview.length()){
preview=preview+"...";
}

String full=fullTexts.get(Long.valueOf(clip.id));
final TextView body=textView(full!=null?full:preview.length()==0?"(empty)":preview,sp,false);
body.setMaxLines(expanded.contains(Long.valueOf(clip.id))?34:4);
body.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
Long id=Long.valueOf(clip.id);
boolean open=!expanded.remove(id);
if(open){
expanded.add(id);
}
body.setMaxLines(open?34:4);
scrollEntry(body,clip,0);
}
});
row.addView(body,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout actions=new LinearLayout(this);
actions.setOrientation(LinearLayout.HORIZONTAL);

TextView copy=actionButton("Copy",sp);
copy.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
copyClip(clip);
}
});
actions.addView(copy);

final TextView paste=actionButton("Paste",sp);
paste.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showPasteMenu(paste,clip);
}
});
LinearLayout.LayoutParams pasteParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
pasteParams.leftMargin=dp(4);
actions.addView(paste,pasteParams);

for(int way=-1;way<=1;way+=2){
final int direction=way;
TextView arrow=actionButton(direction<0?"Scroll\u2191":"Scroll\u2193",sp);
arrow.setContentDescription(direction<0?"Scroll up":"Scroll down");
arrow.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
scrollEntry(body,clip,direction);
}
});
LinearLayout.LayoutParams arrowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
arrowParams.leftMargin=dp(4);
actions.addView(arrow,arrowParams);
}
TextView delete=actionButton("Delete",sp);
delete.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
deleteClip(clip);
}
});
delete.setOnLongClickListener(new View.OnLongClickListener(){
@Override
public boolean onLongClick(View v){
buzz(v);
showDeletePrompt(v,clip);
return true;
}
});
LinearLayout.LayoutParams deleteParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
deleteParams.leftMargin=dp(4);
actions.addView(delete,deleteParams);

// Narrow padding so the five buttons fit a half-width window
for(int b=0;b<actions.getChildCount();b++){
actions.getChildAt(b).setPadding(dp(5),dp(5),dp(5),dp(5));
}

for(int b=0;b<actions.getChildCount();b++){
TextView button=(TextView)actions.getChildAt(b);
button.setTag(button.getText().toString());
if(button.getContentDescription()==null){
button.setContentDescription(button.getText());
}
}
fitActions(actions);
if(expanded.contains(Long.valueOf(clip.id))){
scrollEntry(body,clip,0);
}else{
moveLater(body,clip.id,0);
}

LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
ap.topMargin=dp(4);
row.addView(actions,ap);

itemBox.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

View divider=new View(this);
divider.setBackgroundColor(line);
itemBox.addView(divider,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(1)));
}

pageLabel.setText((page+1)+" / "+pages);
prevButton.setAlpha(page>0?1f:0.35f);
nextButton.setAlpha(page<pages-1?1f:0.35f);

if(scrollToTop){
scroll.scrollTo(0,0);
}
}

private TextView actionButton(String label,float sp){
TextView t=textView(label,Math.max(11f,sp-1f),true);
t.setGravity(Gravity.CENTER);
t.setPadding(dp(12),dp(5),dp(12),dp(5));
asButton(t);
t.setBackground(pressable(fgColor(),TAP_BLUE));
return t;
}

// ----- Data -----

private void reload(){
if(loading){
return;
}

loading=true;

new Thread(new Runnable(){
@Override
public void run(){
List<ClipboardDb.Clip> rows=null;
int count=-1;

try{
rows=db.listClips(false,-1,-1,false,false,null,0,false);
count=rows.size();
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to read the history: "+t.getClass().getSimpleName()+"...");
}

final List<ClipboardDb.Clip> result=rows;
final int total=count;

ui.post(new Runnable(){
@Override
public void run(){
loading=false;

if(result!=null&&shown){
// Start entries from their top again only when the list really changed, not after a resize
if(total!=lastCount){
firstLines.clear();
fullTexts.clear();
}
clips=result;
lastCount=total;
showPage(false);
}
}
});
}
}).start();
}

/** Looks for new entries every 2 seconds (a cheap count) and reads the list again only when it changed. */
private final Runnable poll=new Runnable(){
@Override
public void run(){
if(!shown){
return;
}

new Thread(new Runnable(){
@Override
public void run(){
int count=-1;

try{
count=db.countClips(false);
}catch(Throwable ignored){
}

final int now=count;

ui.post(new Runnable(){
@Override
public void run(){
if(shown&&now>=0&&now!=lastCount){
reload();
}
}
});
}
}).start();

ui.postDelayed(this,POLL_MS);
}
};

private void copyClip(final ClipboardDb.Clip clip){
new Thread(new Runnable(){
@Override
public void run(){
String text=null;

try{
ClipboardDb.Clip full=db.getClip(clip.id);
text=full!=null?full.content:null;
}catch(Throwable ignored){
}

final String content=text;

ui.post(new Runnable(){
@Override
public void run(){
if(content==null){
toast("Could not read the entry");
return;
}

try{
// So Clipboard History does not capture its own copy again
ClipboardPrefs.markOwnCopy();
ClipboardManager cm=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
cm.setPrimaryClip(ClipData.newPlainText("Clipboard History",content));
toast("Copied");
}catch(Exception e){
toast("Could not copy");
}
}
});
}
}).start();
}

private void deleteClip(final ClipboardDb.Clip clip){
new Thread(new Runnable(){
@Override
public void run(){
try{
ArrayList<Long> ids=new ArrayList<Long>();
ids.add(Long.valueOf(clip.id));
db.moveToTrash(ids);
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Delete failed: "+t.getClass().getSimpleName()+"...");
}

ui.post(new Runnable(){
@Override
public void run(){
toast("Moved to the Trash");
reload();
}
});
}
}).start();
}

// ----- Permanent delete -----

/** Hold on Delete: asks first, in a small window of its own (closed like the paste menu). */
private void showDeletePrompt(View anchor,final ClipboardDb.Clip clip){
closePasteMenu();
if(!shown){
return;
}

float sp=fontSp()+1f;
final LinearLayout menu=new LinearLayout(this){
@Override
public boolean onTouchEvent(MotionEvent e){
if(e.getActionMasked()==MotionEvent.ACTION_OUTSIDE){
closePasteMenu();
return true;
}
return super.onTouchEvent(e);
}
};
menu.setOrientation(LinearLayout.VERTICAL);
menu.setPadding(dp(10),dp(8),dp(10),dp(8));
menu.setBackground(square(0xFF000000|bgColor(),fgColor()));

TextView question=textView("Delete this item permanently? This cannot be undone.",sp,true);
menu.addView(question);

TextView yes=actionButton("Delete permanently",sp);
yes.setBackground(pressable(fgColor(),TAP_RED));
yes.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
closePasteMenu();
deleteClipForever(clip);
}
});
TextView no=actionButton("Cancel",sp);
no.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
closePasteMenu();
}
});
for(TextView button:new TextView[]{yes,no}){
LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
bp.topMargin=dp(6);
menu.addView(button,bp);
}

int w=Math.min(screenW(),dp(240));
WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
w,
ViewGroup.LayoutParams.WRAP_CONTENT,
OverlayHost.type(overlayHost),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
PixelFormat.TRANSLUCENT
);
lp.gravity=Gravity.CENTER;

try{
OverlayHost.add(this,ExtraSettings.CLIP_ACCESSIBILITY,menu,lp);
pasteMenu=menu;
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to show the delete prompt: "+t.getClass().getSimpleName()+"...");
}
}

private void deleteClipForever(final ClipboardDb.Clip clip){
new Thread(new Runnable(){
@Override
public void run(){
boolean done=false;
try{
ArrayList<Long> ids=new ArrayList<Long>();
ids.add(Long.valueOf(clip.id));
db.deletePermanently(ids);
done=true;
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Permanent delete failed: "+t.getClass().getSimpleName()+"...");
}
final boolean ok=done;

ui.post(new Runnable(){
@Override
public void run(){
toast(ok?"Deleted permanently":"Delete failed");
reload();
}
});
}
}).start();
}

// ----- Paste menu -----

private static final int PASTE_AUTO=0,PASTE_APP=1,PASTE_ROOT=2,PASTE_REPLACE=3;
private View pasteMenu;

private void closePasteMenu(){
if(pasteMenu!=null){
try{
OverlayHost.manager(overlayHost).removeView(pasteMenu);
}catch(Exception ignored){
}
try{
windowManager.removeView(pasteMenu);
}catch(Exception ignored){
}
pasteMenu=null;
}
}

/** A small window of its own, so it is not cut off by a small overlay. It never takes the focus. */
private void showPasteMenu(View anchor,final ClipboardDb.Clip clip){
closePasteMenu();
if(!shown){
return;
}

float sp=fontSp()+1f;
final LinearLayout menu=new LinearLayout(this){
@Override
public boolean onTouchEvent(MotionEvent e){
if(e.getActionMasked()==MotionEvent.ACTION_OUTSIDE){
closePasteMenu();
return true;
}
return super.onTouchEvent(e);
}
};
menu.setOrientation(LinearLayout.VERTICAL);
menu.setPadding(dp(4),dp(4),dp(4),dp(4));
menu.setBackground(square(0xFF000000|bgColor(),fgColor()));

android.view.accessibility.AccessibilityNodeInfo input=ScreenTextService.findInput();
String app=input==null?"app":appName(input.getPackageName());

String[] labels={"Paste...","Paste into "+app+"...","Paste using Root...","Paste to replace..."};
final TextView[] items=new TextView[labels.length];

for(int i=0;i<labels.length;i++){
final int which=i;
final TextView item=actionButton(labels[i],sp);
item.setGravity(Gravity.START);
item.setPadding(dp(10),dp(9),dp(10),dp(9));
item.setOnClickListener(new View.OnClickListener(){
private boolean confirmed=false;
@Override
public void onClick(View v){
if(which==PASTE_REPLACE&&!confirmed&&hasText(ScreenTextService.findInput())){
confirmed=true;
item.setText("Tap again to replace");
return;
}
closePasteMenu();
pasteClip(clip,which);
}
});
items[i]=item;
LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
lp.topMargin=i>0?dp(4):0;
menu.addView(item,lp);
}

if(input==null){
items[PASTE_APP].setAlpha(0.4f);
}

// Root: gray and disabled until a root command has worked
if(!RootSession.isOpen()){
items[PASTE_ROOT].setEnabled(false);
items[PASTE_ROOT].setAlpha(0.4f);
new Thread(new Runnable(){
@Override
public void run(){
final boolean ok=RootSession.run("true",6000L,null)==0;
ui.post(new Runnable(){
@Override
public void run(){
if(ok){
items[PASTE_ROOT].setEnabled(true);
items[PASTE_ROOT].setAlpha(1f);
}
}
});
}
}).start();
}

menu.measure(View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
int w=Math.min(screenW(),Math.max(menu.getMeasuredWidth(),dp(190)));
int h=menu.getMeasuredHeight();
int[] at=new int[2];
anchor.getLocationOnScreen(at);

WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
w,
ViewGroup.LayoutParams.WRAP_CONTENT,
OverlayHost.type(overlayHost),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
PixelFormat.TRANSLUCENT
);
lp.gravity=Gravity.TOP|Gravity.START;
lp.x=Math.max(0,Math.min(at[0],screenW()-w));
int below=at[1]+anchor.getHeight()+dp(2);
lp.y=below+h<=screenH()?below:Math.max(0,at[1]-h-dp(2));

try{
OverlayHost.add(this,ExtraSettings.CLIP_ACCESSIBILITY,menu,lp);
pasteMenu=menu;
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Unable to show the paste menu: "+t.getClass().getSimpleName()+"...");
}
}

private String appName(CharSequence pkg){
if(pkg==null){
return "app";
}
String name=pkg.toString();
try{
name=getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(name,0)).toString();
}catch(Exception e){
name=name.substring(name.lastIndexOf('.')+1);
}
return name.length()>18?name.substring(0,18)+"\u2026":name;
}

private boolean hasText(android.view.accessibility.AccessibilityNodeInfo node){
if(node==null||node.getText()==null||node.getText().length()==0){
return false;
}
return Build.VERSION.SDK_INT<26||!node.isShowingHintText();
}

/** Reads the full entry, copies it (except for Replace), then pastes. */
private void pasteClip(final ClipboardDb.Clip clip,final int which){
new Thread(new Runnable(){
@Override
public void run(){
String text=null;
try{
ClipboardDb.Clip full=db.getClip(clip.id);
text=full!=null?full.content:null;
}catch(Throwable ignored){
}
final String content=text;
ui.post(new Runnable(){
@Override
public void run(){
if(content==null){
toast("Could not read the entry");
return;
}
if(which==PASTE_REPLACE){
if(ScreenTextService.replaceInput(content)){
toast("Replaced");
}else if(putOnClipboard(content)){
toast("Copied, long-press to paste");
}
return;
}
// Direct insert first, so the clipboard is left alone
if(which!=PASTE_ROOT&&ScreenTextService.insertIntoInput(content)){
toast("Pasted");
return;
}
if(!putOnClipboard(content)){
toast("Could not copy");
return;
}
if(which!=PASTE_ROOT&&ScreenTextService.pasteIntoInput()){
toast("Pasted");
}else if(which==PASTE_APP){
toast("Copied, long-press to paste");
}else{
pasteByRoot();
}
}
});
}
}).start();
}

private boolean putOnClipboard(String content){
try{
// So Clipboard History does not capture its own copy again
ClipboardPrefs.markOwnCopy();
ClipboardManager cm=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
cm.setPrimaryClip(ClipData.newPlainText("Clipboard History",content));
return true;
}catch(Exception e){
return false;
}
}

/** 279 = the Paste key (Android 7 and up). It goes to whatever has the input focus. */
private void pasteByRoot(){
new Thread(new Runnable(){
@Override
public void run(){
final boolean ok=Build.VERSION.SDK_INT>=24&&RootSession.run("input keyevent 279",8000L,null)==0;
ui.post(new Runnable(){
@Override
public void run(){
toast(ok?"Paste key sent":"Copied, long-press to paste");
}
});
}
}).start();
}

private void toast(String text){
Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
}

// ----- Move and resize -----

private final class DragListener implements View.OnTouchListener{
private float downX;
private float downY;
private int startX;
private int startY;

@Override
public boolean onTouch(View v,MotionEvent e){
if(params==null||root==null){
return false;
}

switch(e.getActionMasked()){
case MotionEvent.ACTION_DOWN:
downX=e.getRawX();
downY=e.getRawY();
startX=params.x;
startY=params.y;
return true;

case MotionEvent.ACTION_MOVE:
params.x=startX+Math.round(e.getRawX()-downX);
params.y=startY+Math.round(e.getRawY()-downY);
clampToScreen();
applyLayout();
return true;

case MotionEvent.ACTION_UP:
case MotionEvent.ACTION_CANCEL:
saveGeometry();
return true;
}

return false;
}
}

private final class ResizeListener implements View.OnTouchListener{
private float downX;
private float downY;
private int startW;
private int startH;

@Override
public boolean onTouch(View v,MotionEvent e){
try{
if(params==null||root==null){
return false;
}

switch(e.getActionMasked()){
case MotionEvent.ACTION_DOWN:
downX=e.getRawX();
downY=e.getRawY();
startW=params.width;
startH=params.height;

if(v.getParent()!=null){
v.getParent().requestDisallowInterceptTouchEvent(true);
}

return true;

case MotionEvent.ACTION_MOVE:
params.width=startW+Math.round(e.getRawX()-downX);
params.height=startH+Math.round(e.getRawY()-downY);
clampToScreen();
expW=params.width;
expH=params.height;
applyLayout();
fitAllActions();
return true;

case MotionEvent.ACTION_UP:
case MotionEvent.ACTION_CANCEL:
saveGeometry();

// Auto font size follows the window width. The window content is NOT rebuilt inside this touch event: rebuilding removes
// the grip that is receiving the event (Android then sends it a cancel, which rebuilt again in the middle of the first
// rebuild and crashed the app). It is done a moment later, once the touch event is finished.
if(ClipboardPrefs.getInt(ClipboardOverlayService.this,ClipboardPrefs.OVERLAY_FONT)==0){
ui.removeCallbacks(rebuildLater);
ui.post(rebuildLater);
}else{
ui.post(new Runnable(){
@Override
public void run(){
if(shown&&!collapsed){
showPage(false);
}
}
});
}

return true;
}
}catch(Throwable t){
AppLog.w("[ERROR] "+LOG_TAG+" Resize failed: "+t.getClass().getSimpleName()+"...");
}

return false;
}
}

}
