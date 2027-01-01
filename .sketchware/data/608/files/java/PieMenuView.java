package com.mifamiliaz.nbw3;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

/**
 * The Expanded Menu of the Floating Multi-action Button: slices of a pie ("arc") next to the button.
 *
 * The view covers the whole screen (its own overlay window). Only the arc is drawn; a touch anywhere that
 * is not on a slice (the button itself included) closes the menu.
 *
 * Five slices are visible. The first two (Volume Up, Volume Down) are fixed; the other three show a
 * scrolling list, so more slices can be added later by adding one entry to scrollIds (and an icon).
 * Drag along the arc to slide the list.
 *
 * Where the arc opens depends on the free space around the button: toward the middle of the screen
 * sideways first, then up or down, then diagonally. Volume Up and Down are at the bottom when the arc
 * opens left or right, and at the left end when it opens up or down.
 */
public class PieMenuView extends View {

public interface Host {
void onSlice(int id);
// A slice was held (see EM_SHOT_HOLD, EM_COPY_HOLD): Take Screenshot and Copy Screen Text report it
void onSliceHold(int id);
// Take Screenshot was tapped twice quickly
void onShotDoubleTap();
// The button was held while the menu is open (see EM_BUTTON_HOLD)
void onCenterHold();
void onMenuClose();
void onMenuTouched();
// The button itself can be dragged while the menu is open (the menu follows it)
void onDragStart();
void onDragTo(int dx,int dy);
void onDragEnd();
}

public static final int ID_VOL_UP=1;
public static final int ID_VOL_DOWN=2;
public static final int ID_SHOT=3;
public static final int ID_MUTE=4;
public static final int ID_COPY=5;
public static final int ID_HOME=6;
public static final int ID_OFF=7;
public static final int ID_HIDE=8;
public static final int ID_OPEN_APP=9;
public static final int ID_RESTART=10;
public static final int ID_TURN_OFF=11;
public static final int ID_TERMINATE=12;
public static final int ID_MUTE_DEVICE=13;
public static final int ID_CLIP_OVERLAY=14;

// Fixed slices first, then the list that scrolls. Add new slices at the end of scrollIds.
private static final int[] FIXED_IDS=new int[]{ID_VOL_UP,ID_VOL_DOWN};
// Every slice there is, in the order they appear (the settings list them the same way)
public static final int[] ALL_IDS=new int[]{ID_VOL_UP,ID_VOL_DOWN,ID_MUTE,ID_SHOT,ID_COPY,ID_TERMINATE,ID_MUTE_DEVICE,ID_CLIP_OVERLAY,ID_HOME,ID_OFF,ID_OPEN_APP,ID_HIDE,ID_RESTART,ID_TURN_OFF};
public static final String[] ALL_LABELS=new String[]{"Volume Up","Volume Down","Mute Media Volume","Take Screenshot (Root/Normal)","Copy Screen Text","Terminate App (Root/Background)","Mute Device Sound","Clipboard Overlay","Homescreen","Screen Off (Root)","Open App","Make FMB Invisible","Restart Device (Root)","Turn Off FMB"};
public static final int MIN_SLICES=5;

// Slices that cannot work without root (they are left out of the menu once we know there is no root)
public static boolean needsRoot(int id){
return id==ID_OFF||id==ID_RESTART;
}

// The Clipboard Overlay slice works only while the Clipboard History service is on (its box in the settings is greyed out otherwise)
public static boolean needsClipboardService(int id){
return id==ID_CLIP_OVERLAY;
}

// Left out of the menu: a root slice without root, or the Clipboard Overlay slice while the Clipboard History service is off
private static boolean unavailable(Context context,int id){
if(needsRoot(id)&&ExtraSettings.rootState==0){
return true;
}

return needsClipboardService(id)&&!ClipboardPrefs.getBool(context,ClipboardPrefs.SERVICE_ENABLED);
}

private static final String USED_PREFS="pie_slices_used";

// Recorded even while the option is off, so the order is ready when it is switched on
private void noteUsed(int id){
if(!isMandatory(id)){
getContext().getSharedPreferences(USED_PREFS,Context.MODE_PRIVATE).edit()
.putLong("s"+id,System.currentTimeMillis()).apply();
}
}

public static boolean isMandatory(int id){
return id==ID_VOL_UP||id==ID_VOL_DOWN;
}

// Is the slice on in the Shortcuts to Display mask (bit number = slice id)?
public static boolean isSelected(int mask,int id){
return isMandatory(id)||((mask>>id)&1)==1;
}

public static int countSelected(int mask){
int count=0;

for(int i=0;i<ALL_IDS.length;i++){
if(isSelected(mask,ALL_IDS[i])){
count++;
}
}

return count;
}

private static final int VISIBLE=5;
private static final float SLICE_DEG=30f;

private final Host host;
private final float density;
private float cx;
private float cy;
private float theta=0f;
private final float r0;
private final float r1;
private final float rm;
private final int screenW;
private final int screenH;
// Where this window's top-left corner is on the real screen (the status bar can push it down)
private final int originX;
private final int originY;
private final int touchSlop;

private float startAngle;
private int dir=1;

private float scroll=0f;
private final float maxScroll;
// The slices of the scrolling part: the ones switched on in Shortcuts to Display
private final int[] scrollIds;

private final Paint fillPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint iconPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint countPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
// Seconds left of the Take Screenshot countdown (-1 = none): the slice then shows them instead of its icon
private int shotSecondsLeft=-1;
private final Path path=new Path();
private final RectF outerRect=new RectF();
private final RectF innerRect=new RectF();
private final RectF tmpRect=new RectF();

// Colors from the settings
private final int bgRgb;
private final int bgAlpha;
private final int pressedRgb;
private final int iconRgb;
private final int pressedIconRgb;
private final boolean hapticOn;

// Holding the Take Screenshot slice (a setting): the hold fires after the system's long-press time
private final boolean holdShot;
private boolean holdFired=false;
private final boolean doubleShot;

// A single tap on Take Screenshot waits this long for a second one
private boolean shotTapPending=false;
private final Runnable shotTapRunnable=new Runnable(){
@Override
public void run(){
shotTapPending=false;
if(!closing){
noteUsed(ID_SHOT);
host.onSlice(ID_SHOT);
}
}
};
private final boolean holdCopy;
private final boolean holdButton;
private int copySecondsLeft=-1;
private final Runnable centerHoldRunnable=new Runnable(){
@Override
public void run(){
if(centerDown&&!dragging&&!closing){
holdFired=true;
centerDown=false;
performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
host.onCenterHold();
}
}
};
private final Runnable holdRunnable=new Runnable(){
@Override
public void run(){
if((pressedId==ID_SHOT||pressedId==ID_COPY)&&!dragging&&!centerDown&&!closing){
int held=pressedId;
removeCallbacks(shotTapRunnable);
shotTapPending=false;
holdFired=true;
pressedId=0;
performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
invalidate();
noteUsed(held);
host.onSliceHold(held);
}
}
};
private final int mutedIconRgb;
private boolean deviceMuted=false;
// Is the media sound muted right now? (the Mute slice shows it)
private boolean mediaMuted=false;
// Is the clipboard overlay showing right now? (the Clipboard Overlay slice shows it)
private boolean overlayOn=false;

// 0 = collapsed, 1 = fully open (opening and closing animations)
private float anim=0f;
private boolean closing=false;
private ValueAnimator animator;

private boolean centerDown;
private float downRawX;
private float downRawY;

private float downX;
private float downY;
private float lastP;
private boolean outsideDown;
private boolean dragging;
private int pressedId=0;
private ValueAnimator snapper;

public PieMenuView(Context context,float centerX,float centerY,float buttonRadius,int screenWidth,int screenHeight,int windowOriginX,int windowOriginY,Host menuHost){
super(context);
host=menuHost;
density=context.getResources().getDisplayMetrics().density;
cx=centerX;
cy=centerY;
screenW=screenWidth;
screenH=screenHeight;
originX=windowOriginX;
originY=windowOriginY;
touchSlop=ViewConfiguration.get(context).getScaledTouchSlop();

r0=buttonRadius+8f*density;
r1=r0+64f*density;
rm=(r0+r1)/2f;

outerRect.set(cx-r1,cy-r1,cx+r1,cy+r1);
innerRect.set(cx-r0,cy-r0,cx+r0,cy+r0);

int mask=ExtraSettings.getInt(ExtraSettings.EM_SLICES);
int[] picked=new int[ALL_IDS.length];
int pickedCount=0;

for(int i=0;i<ALL_IDS.length;i++){
int id=ALL_IDS[i];

if(!isMandatory(id)&&isSelected(mask,id)&&!unavailable(context,id)){
picked[pickedCount++]=id;
}
}

// Always enough slices to fill the three scrolling places
for(int i=0;i<ALL_IDS.length&&pickedCount<VISIBLE-FIXED_IDS.length;i++){
int id=ALL_IDS[i];
boolean has=false;

for(int k=0;k<pickedCount;k++){
if(picked[k]==id){
has=true;
}
}

if(!has&&!isMandatory(id)&&!unavailable(context,id)){
picked[pickedCount++]=id;
}
}

// Most recently used first; never used slices keep their usual order after them
if(ExtraSettings.getBool(ExtraSettings.EM_SORT_RECENT)){
android.content.SharedPreferences used=context.getSharedPreferences(USED_PREFS,Context.MODE_PRIVATE);
for(int i=1;i<pickedCount;i++){
int id=picked[i];
long when=used.getLong("s"+id,0L);
int k=i-1;
while(k>=0&&used.getLong("s"+picked[k],0L)<when){
picked[k+1]=picked[k];
k--;
}
picked[k+1]=id;
}
}

scrollIds=new int[pickedCount];
System.arraycopy(picked,0,scrollIds,0,pickedCount);

maxScroll=Math.max(0,scrollIds.length-(VISIBLE-FIXED_IDS.length));
hapticOn=ExtraSettings.getBool(ExtraSettings.EM_HAPTIC);
holdShot=ExtraSettings.getBool(ExtraSettings.EM_SHOT_HOLD);
doubleShot=ExtraSettings.getBool(ExtraSettings.EM_SHOT_DOUBLE);
holdCopy=ExtraSettings.getBool(ExtraSettings.EM_COPY_HOLD);
holdButton=ExtraSettings.getBool(ExtraSettings.EM_BUTTON_HOLD);
mutedIconRgb=ExtraSettings.getInt(ExtraSettings.EM_MUTED_ICON_COLOR)&0x00FFFFFF;
pressedIconRgb=ExtraSettings.getInt(ExtraSettings.EM_PRESSED_ICON_COLOR)&0x00FFFFFF;

bgRgb=ExtraSettings.getInt(ExtraSettings.EM_BG_COLOR)&0x00FFFFFF;
bgAlpha=Math.round(255f*ExtraSettings.getInt(ExtraSettings.EM_BG_OPACITY)/100f);
iconRgb=ExtraSettings.getInt(ExtraSettings.EM_ICON_COLOR)&0x00FFFFFF;

// Pressed slice: the background color a bit lighter
int pr=((bgRgb>>16)&0xFF);
int pg=((bgRgb>>8)&0xFF);
int pb=(bgRgb&0xFF);
pr+=Math.round((255-pr)*0.3f);
pg+=Math.round((255-pg)*0.3f);
pb+=Math.round((255-pb)*0.3f);
pressedRgb=(pr<<16)|(pg<<8)|pb;

chooseDirection(false);

fillPaint.setStyle(Paint.Style.FILL);

iconPaint.setStyle(Paint.Style.STROKE);
iconPaint.setStrokeCap(Paint.Cap.ROUND);
iconPaint.setStrokeJoin(Paint.Join.ROUND);
}

// ===================== Where the arc opens =====================

// keepCurrent: the arc stays where it is as long as it still fits (so it does not flip back and forth)
private void chooseDirection(boolean keepCurrent){
if(keepCurrent&&countOutside(theta)==0){
return;
}

float midX=screenW/2f-originX;
float midY=screenH/2f-originY;

float h1=cx<midX?0f:180f;
float h2=h1==0f?180f:0f;
float v1=cy<midY?90f:-90f;
float v2=v1==90f?-90f:90f;
float diag=(float)Math.toDegrees(Math.atan2(midY-cy,midX-cx));

float[] candidates=new float[]{h1,v1,h2,v2,diag,45f,135f,-45f,-135f};

float bestTheta=h1;
int bestOutside=Integer.MAX_VALUE;

for(float theta:candidates){
int outside=countOutside(theta);

if(outside<bestOutside){
bestOutside=outside;
bestTheta=theta;
}

if(outside==0){
break;
}
}

theta=bestTheta;

float aLow=bestTheta-SLICE_DEG*VISIBLE/2f;
float aHigh=bestTheta+SLICE_DEG*VISIBLE/2f;

double cosT=Math.cos(Math.toRadians(bestTheta));
double sinT=Math.sin(Math.toRadians(bestTheta));

boolean startAtLow;

if(Math.abs(cosT)>=Math.abs(sinT)){
// Opens left or right: the first slices are at the bottom end
startAtLow=Math.sin(Math.toRadians(aLow))>=Math.sin(Math.toRadians(aHigh));
}else{
// Opens up or down: the first slices are at the left end
startAtLow=Math.cos(Math.toRadians(aLow))<=Math.cos(Math.toRadians(aHigh));
}

if(startAtLow){
startAngle=aLow;
dir=1;
}else{
startAngle=aHigh;
dir=-1;
}
}

// How many sample points of the arc would be off the screen when it opens toward theta
private int countOutside(float theta){
int outside=0;
float margin=2f*density;
float total=SLICE_DEG*VISIBLE;

for(float a=theta-total/2f;a<=theta+total/2f+0.01f;a+=5f){
double rad=Math.toRadians(a);
float[] radii=new float[]{r1+margin,r0};

for(float r:radii){
float x=cx+(float)(Math.cos(rad)*r);
float y=cy+(float)(Math.sin(rad)*r);

if(x+originX<0f||y+originY<0f||x+originX>screenW||y+originY>screenH){
outside++;
}
}
}

return outside;
}

// ===================== Geometry helpers =====================

private float angleOf(float x,float y){
return (float)Math.toDegrees(Math.atan2(y-cy,x-cx));
}

// Position along the arc in slices: 0 at the first end, 5 at the far end; values past 5 are outside the arc
private float pOfAngle(float angle){
float diff=(angle-startAngle)*dir;
diff=((diff%360f)+360f)%360f;
return diff/SLICE_DEG;
}

private float angleOfP(float p){
return startAngle+dir*p*SLICE_DEG;
}

// Slice (or part of the arc) between p0 and p1, shrunk by gapDeg on each side
private Path slicePath(float p0,float p1,float gapDeg){
float a0=angleOfP(p0)+dir*gapDeg;
float a1=angleOfP(p1)-dir*gapDeg;
float sweep=a1-a0;

path.reset();

double r0rad=Math.toRadians(a0);
path.moveTo(cx+(float)(Math.cos(r0rad)*r1),cy+(float)(Math.sin(r0rad)*r1));
path.arcTo(outerRect,a0,sweep);

double r1rad=Math.toRadians(a1);
path.lineTo(cx+(float)(Math.cos(r1rad)*r0),cy+(float)(Math.sin(r1rad)*r0));
path.arcTo(innerRect,a1,-sweep);
path.close();

return path;
}

// Which slice is under the point (0 = none)
private int hit(float x,float y){
float dx=x-cx;
float dy=y-cy;
float r=(float)Math.sqrt(dx*dx+dy*dy);

if(r<r0||r>r1){
return 0;
}

float p=pOfAngle(angleOf(x,y));

if(p>VISIBLE){
return 0;
}

if(p<FIXED_IDS.length){
return FIXED_IDS[(int)p];
}

int index=(int)Math.floor(p-FIXED_IDS.length+scroll);

if(index<0||index>=scrollIds.length){
return 0;
}

return scrollIds[index];
}

// ===================== Drawing =====================

@Override
protected void onDraw(Canvas canvas){
float open=Math.max(0f,Math.min(1f,anim));

if(open<=0f){
return;
}

float gap=Math.max(1f,(float)Math.toDegrees(1.6f*density/rm));

// Opening: the pie grows out of the button while it fans open a little; closing runs it backwards
canvas.save();
float scale=0.55f+0.45f*open;
canvas.scale(scale,scale,cx,cy);
canvas.rotate(-(1f-open)*25f*dir,cx,cy);

for(int i=0;i<FIXED_IDS.length;i++){
drawSlice(canvas,FIXED_IDS[i],i,gap,open);
}

int firstScroll=FIXED_IDS.length;

canvas.save();
canvas.clipPath(slicePath(firstScroll,VISIBLE,0f));

for(int i=0;i<scrollIds.length;i++){
float p=firstScroll+i-scroll;

if(p+1f<=firstScroll||p>=VISIBLE){
continue;
}

drawSlice(canvas,scrollIds[i],p,gap,open);
}

canvas.restore();
canvas.restore();
}

private void drawSlice(Canvas canvas,int id,float p,float gap,float open){
int alpha;
int rgb;

if(id==pressedId){
alpha=Math.max(bgAlpha,200);
rgb=pressedRgb;
}else{
alpha=bgAlpha;
rgb=bgRgb;
}

fillPaint.setColor((Math.round(alpha*open)<<24)|rgb);
canvas.drawPath(slicePath(p,p+1f,gap),fillPaint);

int shown=iconRgb;

if(id==pressedId){
shown=pressedIconRgb;
}else if(id==ID_MUTE&&mediaMuted){
shown=mutedIconRgb;
}else if(id==ID_MUTE_DEVICE&&deviceMuted){
// Mute Device Sound is on: red (the muted icon color)
shown=mutedIconRgb;
}else if(id==ID_CLIP_OVERLAY&&overlayOn){
// The clipboard overlay is on: red (the muted icon color, like Mute Device Sound)
shown=mutedIconRgb;
}

iconPaint.setColor((Math.round(255f*open)<<24)|shown);

double rad=Math.toRadians(angleOfP(p+0.5f));
float ix=cx+(float)(Math.cos(rad)*rm);
float iy=cy+(float)(Math.sin(rad)*rm);

int left=id==ID_SHOT?shotSecondsLeft:(id==ID_COPY?copySecondsLeft:-1);

if(left>=0){
// Countdown: small text with the icon's color, a little dimmer
int dim=Math.round(255f*open*0.7f);
countPaint.setColor((dim<<24)|shown);
countPaint.setTextAlign(Paint.Align.CENTER);
countPaint.setTypeface(Typeface.DEFAULT_BOLD);
countPaint.setTextSize(density*9f);
canvas.drawText(left+"s",ix,iy+density*1f,countPaint);
countPaint.setTextSize(density*7f);
canvas.drawText("left",ix,iy+density*9f,countPaint);
return;
}

drawIcon(canvas,id,ix,iy);
}

// Tells the Take Screenshot slice how many seconds are left (-1 = no countdown: the icon shows again)
public void setShotCountdown(int secondsLeft){
if(shotSecondsLeft!=secondsLeft){
shotSecondsLeft=secondsLeft;
invalidate();
}
}

// The same for the Copy Screen Text slice
public void setCopyCountdown(int secondsLeft){
if(copySecondsLeft!=secondsLeft){
copySecondsLeft=secondsLeft;
invalidate();
}
}

// Icons are drawn on a grid of -12..12 so they stay upright however the arc is turned
private void drawIcon(Canvas canvas,int id,float x,float y){
float unit=density*0.95f;

canvas.save();
canvas.translate(x,y);
canvas.scale(unit,unit);
iconPaint.setStrokeWidth(2.2f);

switch(id){

case ID_VOL_UP:
drawSpeaker(canvas,-1f);
canvas.drawLine(4f,0f,10f,0f,iconPaint);
canvas.drawLine(7f,-3f,7f,3f,iconPaint);
break;

case ID_VOL_DOWN:
drawSpeaker(canvas,-1f);
canvas.drawLine(4f,0f,10f,0f,iconPaint);
break;

case ID_MUTE:
drawSpeaker(canvas,-1f);

if(mediaMuted){
// Muted: a cross (and the icon takes the muted color)
canvas.drawLine(4f,-3f,10f,3f,iconPaint);
canvas.drawLine(4f,3f,10f,-3f,iconPaint);
}else{
// Sound on: two sound waves
tmpRect.set(-5f,-5f,5f,5f);
canvas.drawArc(tmpRect,-45f,90f,false,iconPaint);
tmpRect.set(-9f,-9f,9f,9f);
canvas.drawArc(tmpRect,-45f,90f,false,iconPaint);
}
break;

case ID_MUTE_DEVICE:
// The Mute Media Volume icon with its cross in front, always: white while the device sound is on, red once muted
drawSpeaker(canvas,-1f);
canvas.drawLine(4f,-3f,10f,3f,iconPaint);
canvas.drawLine(4f,3f,10f,-3f,iconPaint);
break;

case ID_CLIP_OVERLAY:
// A small window with a title bar (filled while the overlay is on) and two lines of text
tmpRect.set(-10f,-8f,10f,8f);
canvas.drawRoundRect(tmpRect,1.5f,1.5f,iconPaint);
canvas.drawLine(-10f,-3f,10f,-3f,iconPaint);

if(overlayOn){
iconPaint.setStyle(Paint.Style.FILL);
tmpRect.set(-10f,-8f,10f,-3f);
canvas.drawRect(tmpRect,iconPaint);
iconPaint.setStyle(Paint.Style.STROKE);
}

canvas.drawLine(-6f,1.5f,6f,1.5f,iconPaint);
canvas.drawLine(-6f,5f,2f,5f,iconPaint);
break;

case ID_HOME:
path.reset();
path.moveTo(-9f,9f);
path.lineTo(-9f,-1f);
path.lineTo(0f,-9f);
path.lineTo(9f,-1f);
path.lineTo(9f,9f);
path.close();
canvas.drawPath(path,iconPaint);
break;

case ID_OFF:
// A phone with a power sign on its screen
tmpRect.set(-6.5f,-10.5f,6.5f,10.5f);
canvas.drawRoundRect(tmpRect,2.5f,2.5f,iconPaint);
tmpRect.set(-3.5f,-3f,3.5f,4f);
canvas.drawArc(tmpRect,-60f,300f,false,iconPaint);
canvas.drawLine(0f,-5.5f,0f,-0.5f,iconPaint);
break;

case ID_OPEN_APP:
// A window with an arrow leaving it: open this app
path.reset();
path.moveTo(-1f,-9f);
path.lineTo(-9f,-9f);
path.lineTo(-9f,9f);
path.lineTo(9f,9f);
path.lineTo(9f,1f);
canvas.drawPath(path,iconPaint);
canvas.drawLine(0f,0f,10f,-10f,iconPaint);
path.reset();
path.moveTo(3f,-10f);
path.lineTo(10f,-10f);
path.lineTo(10f,-3f);
canvas.drawPath(path,iconPaint);
break;

case ID_RESTART:
// A circular arrow: restart the device
tmpRect.set(-8f,-8f,8f,8f);
canvas.drawArc(tmpRect,-60f,280f,false,iconPaint);
{
double th=Math.toRadians(220.0);
float ex=(float)(8.0*Math.cos(th));
float ey=(float)(8.0*Math.sin(th));
float tx=(float)(-Math.sin(th));
float ty=(float)Math.cos(th);
float tipX=ex+tx*2f;
float tipY=ey+ty*2f;
double spread=Math.toRadians(35.0);

for(int side=-1;side<=1;side+=2){
double ang=Math.atan2(ty,tx)+Math.PI+side*spread;
canvas.drawLine(tipX,tipY,tipX+(float)(Math.cos(ang)*4.5),tipY+(float)(Math.sin(ang)*4.5),iconPaint);
}
}
break;

case ID_TERMINATE:
// A circle with a cross: close this app completely (a question asks first: restart / terminate / cancel)
canvas.drawCircle(0f,0f,9.5f,iconPaint);
canvas.drawLine(-4f,-4f,4f,4f,iconPaint);
canvas.drawLine(-4f,4f,4f,-4f,iconPaint);
break;

case ID_TURN_OFF:
// A switch that is off: the knob is on the left (turns the button off, like the switch on the main screen)
tmpRect.set(-10f,-5.5f,10f,5.5f);
canvas.drawRoundRect(tmpRect,5.5f,5.5f,iconPaint);
canvas.drawCircle(-4.5f,0f,2.2f,iconPaint);
break;

case ID_HIDE:
// An eye with a slash: hide the button
path.reset();
path.moveTo(-11f,0f);
path.quadTo(0f,-10f,11f,0f);
path.quadTo(0f,10f,-11f,0f);
canvas.drawPath(path,iconPaint);
canvas.drawCircle(0f,0f,3f,iconPaint);
canvas.drawLine(-9f,-9f,9f,9f,iconPaint);
break;

case ID_COPY:
tmpRect.set(-9f,-4f,3f,10f);
canvas.drawRoundRect(tmpRect,1.5f,1.5f,iconPaint);
path.reset();
path.moveTo(-3f,-4f);
path.lineTo(-3f,-9f);
path.lineTo(9f,-9f);
path.lineTo(9f,5f);
path.lineTo(3f,5f);
canvas.drawPath(path,iconPaint);
canvas.drawLine(-6f,1f,0f,1f,iconPaint);
canvas.drawLine(-6f,5f,0f,5f,iconPaint);
break;

case ID_SHOT:
path.reset();
path.moveTo(-9f,-3f);
path.lineTo(-9f,-9f);
path.lineTo(-3f,-9f);
path.moveTo(3f,-9f);
path.lineTo(9f,-9f);
path.lineTo(9f,-3f);
path.moveTo(-9f,3f);
path.lineTo(-9f,9f);
path.lineTo(-3f,9f);
path.moveTo(3f,9f);
path.lineTo(9f,9f);
path.lineTo(9f,3f);
canvas.drawPath(path,iconPaint);
canvas.drawCircle(0f,0f,3f,iconPaint);
break;

default:
break;
}

canvas.restore();
}

private void drawSpeaker(Canvas canvas,float offsetX){
path.reset();
path.moveTo(-9f+offsetX,-3f);
path.lineTo(-5f+offsetX,-3f);
path.lineTo(0f+offsetX,-8f);
path.lineTo(0f+offsetX,8f);
path.lineTo(-5f+offsetX,3f);
path.lineTo(-9f+offsetX,3f);
path.close();
canvas.drawPath(path,iconPaint);
}

// ===================== Touch =====================

@Override
public boolean onTouchEvent(MotionEvent event){
float x=event.getX();
float y=event.getY();

if(closing){
return true;
}

switch(event.getActionMasked()){

case MotionEvent.ACTION_DOWN:
stopSnap();
downX=x;
downY=y;
downRawX=event.getRawX();
downRawY=event.getRawY();
dragging=false;
host.onMenuTouched();

float cdx=x-cx;
float cdy=y-cy;
centerDown=Math.sqrt(cdx*cdx+cdy*cdy)<r0;

if(centerDown){
// On the button itself: a drag moves the button (and the menu with it), a tap closes the menu
pressedId=0;
outsideDown=false;
host.onDragStart();
holdFired=false;
removeCallbacks(centerHoldRunnable);
if(holdButton){
postDelayed(centerHoldRunnable,ExtraSettings.getInt(ExtraSettings.FMB_HOLD_MS));
}
invalidate();
return true;
}

pressedId=hit(x,y);
outsideDown=(pressedId==0);
lastP=pOfAngle(angleOf(x,y));

holdFired=false;
removeCallbacks(holdRunnable);

if((holdShot&&pressedId==ID_SHOT)||(holdCopy&&pressedId==ID_COPY)){
postDelayed(holdRunnable,ViewConfiguration.getLongPressTimeout());
}

// A short tick when a slice is touched
if(pressedId!=0&&hapticOn){
performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
}

invalidate();
return true;

case MotionEvent.ACTION_MOVE:
if(holdFired){
return true;
}

if(centerDown){
if(!dragging){
float mx=x-downX;
float my=y-downY;

if(Math.sqrt(mx*mx+my*my)>touchSlop){
dragging=true;
removeCallbacks(centerHoldRunnable);
}
}

if(dragging){
host.onDragTo(Math.round(event.getRawX()-downRawX),Math.round(event.getRawY()-downRawY));
}
return true;
}

if(outsideDown){
return true;
}

if(!dragging){
float dx=x-downX;
float dy=y-downY;

if(Math.sqrt(dx*dx+dy*dy)>touchSlop){
dragging=true;
pressedId=0;
removeCallbacks(holdRunnable);
lastP=pOfAngle(angleOf(x,y));
}
}

if(dragging&&maxScroll>0f){
float p=pOfAngle(angleOf(x,y));
float delta=p-lastP;
float period=360f/SLICE_DEG;

if(delta>period/2f){
delta-=period;
}else if(delta<-period/2f){
delta+=period;
}

lastP=p;
scroll=Math.max(0f,Math.min(maxScroll,scroll-delta));
host.onMenuTouched();
invalidate();
}
return true;

case MotionEvent.ACTION_UP:
removeCallbacks(holdRunnable);
removeCallbacks(centerHoldRunnable);

if(holdFired){
// The hold already did its job: letting go is not a tap
holdFired=false;
pressedId=0;
invalidate();
return true;
}

if(centerDown){
centerDown=false;

if(dragging){
host.onDragEnd();
}else{
host.onMenuClose();
}

dragging=false;
return true;
}

if(outsideDown){
if(!dragging){
host.onMenuClose();
}
}else if(dragging){
snap();
}else{
int id=pressedId;
pressedId=0;
invalidate();

if(id==ID_SHOT&&doubleShot){
removeCallbacks(shotTapRunnable);
if(shotTapPending){
shotTapPending=false;
host.onShotDoubleTap();
}else{
shotTapPending=true;
postDelayed(shotTapRunnable,ViewConfiguration.getDoubleTapTimeout());
}
}else if(id!=0){
removeCallbacks(shotTapRunnable);
shotTapPending=false;
noteUsed(id);
host.onSlice(id);
}
}
pressedId=0;
invalidate();
return true;

case MotionEvent.ACTION_CANCEL:
removeCallbacks(holdRunnable);
removeCallbacks(centerHoldRunnable);
holdFired=false;

if(centerDown&&dragging){
host.onDragEnd();
}
centerDown=false;
pressedId=0;
dragging=false;
snap();
invalidate();
return true;

default:
return true;
}
}

// Tells the Mute Device Sound slice whether the device is muted (the icon turns red)
public void setDeviceMuteIndicator(boolean muted){
if(deviceMuted!=muted){
deviceMuted=muted;
invalidate();
}
}

// Tells the Clipboard Overlay slice whether the overlay is showing (the icon turns red)
public void setOverlayIndicator(boolean on){
if(overlayOn!=on){
overlayOn=on;
invalidate();
}
}

// Tells the Mute slice whether the media sound is muted (icon and color change)
public void setMuteIndicator(boolean muted){
if(mediaMuted!=muted){
mediaMuted=muted;
invalidate();
}
}

// The button moved: the menu follows it, and turns to the side with room if the current side runs out
public void setCenter(float x,float y){
cx=x;
cy=y;
outerRect.set(cx-r1,cy-r1,cx+r1,cy+r1);
innerRect.set(cx-r0,cy-r0,cx+r0,cy+r0);
chooseDirection(true);
invalidate();
}

// ===================== Opening and closing animations =====================

@Override
protected void onAttachedToWindow(){
super.onAttachedToWindow();
animateTo(1f,170L,new DecelerateInterpolator(),null);
}

// Folds back into the button, then runs done (which removes the window)
public void animateClose(Runnable done){
if(closing){
return;
}

closing=true;
animateTo(0f,110L,new AccelerateInterpolator(),done);
}

private void animateTo(float target,long durationMs,TimeInterpolator interpolator,final Runnable done){
if(animator!=null){
animator.cancel();
}

final boolean[] cancelled=new boolean[1];

animator=ValueAnimator.ofFloat(anim,target);
animator.setDuration(durationMs);
animator.setInterpolator(interpolator);
animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(ValueAnimator animation){
anim=((Float)animation.getAnimatedValue()).floatValue();
invalidate();
}
});
animator.addListener(new AnimatorListenerAdapter(){
@Override
public void onAnimationCancel(Animator animation){
cancelled[0]=true;
}

@Override
public void onAnimationEnd(Animator animation){
if(!cancelled[0]&&done!=null){
done.run();
}
}
});
animator.start();
}

private void stopSnap(){
if(snapper!=null){
snapper.cancel();
snapper=null;
}
}

// After a drag the list settles on whole slices
private void snap(){
stopSnap();

float target=Math.round(scroll);

if(Math.abs(target-scroll)<0.01f){
scroll=target;
invalidate();
return;
}

snapper=ValueAnimator.ofFloat(scroll,target);
snapper.setDuration(140L);
snapper.addUpdateListener(new ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(ValueAnimator animation){
scroll=((Float)animation.getAnimatedValue()).floatValue();
invalidate();
}
});
snapper.start();
}

@Override
protected void onDetachedFromWindow(){
removeCallbacks(shotTapRunnable);
shotTapPending=false;
removeCallbacks(holdRunnable);
removeCallbacks(centerHoldRunnable);
stopSnap();

if(animator!=null){
animator.cancel();
animator=null;
}

super.onDetachedFromWindow();
}
}
