package com.mifamiliaz.nbw3;
import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.text.style.BackgroundColorSpan;
import android.view.*;
import android.widget.*;
import java.util.*;
/** Alert UI "SystemAlert": one small yellow window per alert, cascading. Main thread only. */
final class SystemAlertWindow{
private static final class Win{
AlertWindow.Alert alert;
View root,sign;
TextView time;
int number;
Context host;
}
private static final ArrayList<Win> windows=new ArrayList<Win>();
private static final Handler main=new Handler(Looper.getMainLooper());
private static int counter;
private static Context c;

private static int dp(int v){return (int)(v*c.getResources().getDisplayMetrics().density+0.5f);}
private static WindowManager wm(Win w){return OverlayHost.manager(w.host!=null?w.host:c);}


/** Returns true when an open window of the same message was only refreshed. */
static boolean show(Context context,AlertWindow.Alert a){
c=context;
int number=0;
for(Win w:new ArrayList<Win>(windows)){
if(w.alert.key.equals(a.key)){number=w.number;remove(w);}
}
boolean update=number>0;
if(windows.size()>=10)remove(windows.get(0));
if(windows.isEmpty()&&!update)counter=0;
final Win w=new Win();
w.alert=a;
w.number=update?number:++counter;
build(w);
windows.add(w);
main.removeCallbacks(tick);
tick.run();
return update;
}

static boolean open(){return !windows.isEmpty();}

private static void remove(Win w){
AlertSound.closed();
try{wm(w).removeView(w.root);}catch(Exception ignored){}
windows.remove(w);
if(windows.isEmpty())main.removeCallbacks(tick);
if(AlertWindow.PREVIEW.equals(w.alert.key))AlertWindow.previewEnded();
}

static void removeByKey(String key){
for(Win w:new ArrayList<Win>(windows)){if(w.alert.key.equals(key))remove(w);}
}

private static TextView label(String s,float size,int color,boolean bold){
TextView t=new TextView(c);
t.setText(s);
t.setTextSize(size);
t.setTextColor(color);
t.setGravity(Gravity.CENTER);
if(bold)t.setTypeface(null,Typeface.BOLD);
return t;
}
private static GradientDrawable box(int color,int stroke,int radius){
GradientDrawable g=new GradientDrawable();
g.setColor(color);
g.setStroke(dp(stroke),0xFF000000);
g.setCornerRadius(dp(radius));
return g;
}

/** The red caution triangle, white inside. */
private static final class Sign extends View{
private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
Sign(Context context){super(context);}
@Override
protected void onDraw(Canvas canvas){
float h=getHeight(),x=getWidth()/2f;
Path p=new Path();
p.moveTo(x,h*0.08f);
p.lineTo(x+h*0.60f,h*0.92f);
p.lineTo(x-h*0.60f,h*0.92f);
p.close();
paint.setStyle(Paint.Style.FILL);
paint.setColor(0xFFFFFFFF);
canvas.drawPath(p,paint);
paint.setStyle(Paint.Style.STROKE);
paint.setStrokeJoin(Paint.Join.ROUND);
paint.setStrokeWidth(h*0.12f);
paint.setColor(0xFFFF0505);
canvas.drawPath(p,paint);
paint.setStyle(Paint.Style.FILL);
Path mark=new Path();
mark.addArc(new RectF(x-h*0.07f,h*0.29f,x+h*0.07f,h*0.43f),180f,180f);
mark.lineTo(x+h*0.035f,h*0.63f);
mark.lineTo(x-h*0.035f,h*0.63f);
mark.close();
canvas.drawPath(mark,paint);
canvas.drawCircle(x,h*0.75f,h*0.072f,paint);
}
}

/** The speech bubble around the message: a rounded box with a tail at the top right. */
private static final class Callout extends android.graphics.drawable.Drawable{
private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
@Override
public void draw(Canvas canvas){
Rect r=getBounds();
float edge=dp(1),top=r.top+dp(19),right=r.right-edge;
Path p=new Path();
p.addRoundRect(new RectF(r.left+edge,top,right,r.bottom-edge),dp(15),dp(15),Path.Direction.CW);
Path tail=new Path();
tail.moveTo(right-dp(48),top+dp(1));
tail.lineTo(right-dp(9),r.top+edge);
tail.lineTo(right-dp(24),top+dp(1));
tail.close();
p.op(tail,Path.Op.UNION);
paint.setStyle(Paint.Style.FILL);
paint.setColor(0xFFFEDD9E);
canvas.drawPath(p,paint);
paint.setStyle(Paint.Style.STROKE);
paint.setStrokeJoin(Paint.Join.ROUND);
paint.setStrokeWidth(dp(2));
paint.setColor(0xFFF80808);
canvas.drawPath(p,paint);
}
@Override public void setAlpha(int alpha){}
@Override public void setColorFilter(ColorFilter filter){}
@Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
}

/** A filled shape with rounded corners and no outline. */
private static GradientDrawable corners(int color,float topLeft,float topRight){
GradientDrawable g=new GradientDrawable();
g.setColor(color);
g.setCornerRadii(new float[]{topLeft,topLeft,topRight,topRight,0,0,0,0});
return g;
}

private static void build(final Win w){
final AlertWindow.Alert a=w.alert;
LinearLayout root=new LinearLayout(c);
root.setOrientation(LinearLayout.VERTICAL);
root.setPadding(dp(3),dp(3),dp(3),dp(3));
root.setBackground(box(AlertPrefs.num(c,"sys_back",0xFFFDFD0D),3,0));
final int ink=AlertPrefs.num(c,"sys_text",0xFFE30808);
final boolean sign=AlertPrefs.flag(c,"sys_sign",true);

LinearLayout bar=new LinearLayout(c);
bar.setBackground(corners(0xFFFDF5DC,0,0));
TextView title=label("NOTIFICATION ALERT #"+w.number,16f,0xFF000000,true);
bar.addView(title,new LinearLayout.LayoutParams(0,dp(36),1f));
TextView x=label("\u2715",20f,0xFF000000,true);
x.setBackground(corners(0xFFD5D5E1,0,0));
View divider=new View(c);
divider.setBackgroundColor(0xFF000000);
bar.addView(divider,new LinearLayout.LayoutParams(dp(2),dp(36)));
x.setOnClickListener(new View.OnClickListener(){public void onClick(View v){remove(w);}});
bar.addView(x,new LinearLayout.LayoutParams(dp(52),dp(36)));
root.addView(bar);
View line=new View(c);
line.setBackgroundColor(0xFF000000);
root.addView(line,new LinearLayout.LayoutParams(-1,dp(2)));

w.sign=new Sign(c);
LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,dp(72));
sp.topMargin=dp(6);
if(sign)root.addView(w.sign,sp);

LinearLayout message=new LinearLayout(c);
message.setGravity(Gravity.CENTER_VERTICAL);
ImageView logo=new ImageView(c);
try{logo.setImageDrawable(c.getPackageManager().getApplicationIcon(a.pkg));}catch(Exception ignored){}
if(AlertPrefs.flag(c,"sys_logo",true))message.addView(logo,new LinearLayout.LayoutParams(dp(52),dp(52)));
SpannableString text=new SpannableString(a.text);
String hay=a.exact?a.text:a.text.toLowerCase(Locale.ROOT);
if(AlertPrefs.flag(c,"mark",false)&&hay.length()==a.text.length()){
for(String part:a.parts){
for(int i=hay.indexOf(part);i>=0;i=hay.indexOf(part,i+part.length())){
text.setSpan(new BackgroundColorSpan(0xFFFFFFFF),i,i+part.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}
}
}
final TextView body=label("",AlertPrefs.num(c,"sys_text_size",17),ink,true);
body.setText(text);
body.setGravity(Gravity.LEFT);
body.setPadding(dp(10),0,0,0);
// The text sits in a ScrollView, so that the opened view can be scrolled
final ScrollView scroll=new ScrollView(c);
scroll.addView(body,new FrameLayout.LayoutParams(-1,-2));
message.addView(scroll,new LinearLayout.LayoutParams(0,-2,1f));
// Closed: at most 3 lines (fewer on a very small height limit), then an ellipsis
final int limit=Math.max(dp(48),c.getResources().getDisplayMetrics().heightPixels*AlertPrefs.num(c,"sys_height",40)/100-dp(sign?208:142));
final int closedLines=Math.max(1,Math.min(3,(limit-dp(12))/body.getLineHeight()));
final float closedSize=AlertPrefs.num(c,"sys_text_size",17);
body.setMaxLines(closedLines);
body.setEllipsize(android.text.TextUtils.TruncateAt.END);
// A tap on a cut-off text opens it: smaller letters, the window up to 20% taller, the rest scrolls. Tap again to close
body.setOnClickListener(new View.OnClickListener(){
private boolean opened=false;
public void onClick(View v){
ViewGroup.LayoutParams size=scroll.getLayoutParams();
if(opened){
opened=false;
body.setTextSize(closedSize);
body.setMaxLines(closedLines);
body.setEllipsize(android.text.TextUtils.TruncateAt.END);
size.height=ViewGroup.LayoutParams.WRAP_CONTENT;
scroll.setLayoutParams(size);
scroll.scrollTo(0,0);
return;
}
Layout shown=body.getLayout();
if(shown==null||shown.getLineCount()==0)return;
int last=shown.getLineCount()-1;
if(shown.getEllipsisCount(last)==0&&shown.getLineEnd(last)>=body.getText().length())return;
opened=true;
int tallest=scroll.getHeight()+w.root.getHeight()/5;
body.setTextSize(Math.max(11f,closedSize*0.75f));
body.setEllipsize(null);
body.setMaxLines(Integer.MAX_VALUE);
body.measure(View.MeasureSpec.makeMeasureSpec(scroll.getWidth(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
size.height=Math.min(body.getMeasuredHeight(),tallest);
scroll.setLayoutParams(size);
}
});
LinearLayout bubble=new LinearLayout(c);
bubble.setOrientation(LinearLayout.VERTICAL);
bubble.setBackground(new Callout());
bubble.setPadding(dp(12),dp(27),dp(10),dp(5));
bubble.addView(message,new LinearLayout.LayoutParams(-1,-2));
w.time=label("",11f,0xFF333333,false);
w.time.setTypeface(null,Typeface.ITALIC);
w.time.setGravity(Gravity.RIGHT);
bubble.addView(w.time,new LinearLayout.LayoutParams(-1,-2));
LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);
bp.leftMargin=dp(8);
bp.rightMargin=dp(8);
bp.topMargin=sign?-dp(12):0;
root.addView(bubble,bp);

TextView ok=label("OPEN",20f,0xFFFFFFFF,true);
ok.setBackground(box(AlertPrefs.num(c,"sys_button",0xFFFB7A06),2,8));
// OPEN and the app icon open the notification and close the window
View.OnClickListener open=new View.OnClickListener(){public void onClick(View v){
AlertWindow.open(a);
remove(w);
}};
ok.setOnClickListener(open);
logo.setOnClickListener(open);
LinearLayout.LayoutParams op=new LinearLayout.LayoutParams(dp(108),dp(36));
op.gravity=Gravity.CENTER_HORIZONTAL;
op.topMargin=dp(8);
op.bottomMargin=dp(12);
root.addView(ok,op);
w.root=root;

w.host=OverlayHost.context(c,ExtraSettings.ALERT_ACCESSIBILITY);
final WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
(int)(Math.min(c.getResources().getDisplayMetrics().widthPixels,c.getResources().getDisplayMetrics().heightPixels)*AlertPrefs.num(c,"sys_width",86)/100f),
WindowManager.LayoutParams.WRAP_CONTENT,
OverlayHost.type(w.host),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
PixelFormat.TRANSLUCENT);
int step=(w.number-1)%8;
lp.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
lp.x=dp(step*7-21);
lp.y=c.getResources().getDisplayMetrics().heightPixels*12/100+dp(step*34);
OverlayHost.add(c,ExtraSettings.ALERT_ACCESSIBILITY,root,lp);

// Dragging the title moves the window
title.setOnTouchListener(new View.OnTouchListener(){
float downX,downY;
int startX,startY;
public boolean onTouch(View v,MotionEvent e){
if(e.getActionMasked()==MotionEvent.ACTION_DOWN){
downX=e.getRawX();downY=e.getRawY();
startX=lp.x;startY=lp.y;
}else if(e.getActionMasked()==MotionEvent.ACTION_MOVE){
lp.x=startX+(int)(e.getRawX()-downX);
lp.y=Math.max(0,startY+(int)(e.getRawY()-downY));
try{wm(w).updateViewLayout(w.root,lp);}catch(Exception ignored){}
}
return true;
}
});
}

/** Flashes the caution signs at the chosen rate, for the chosen minutes. */
private static final Runnable blinker=new Runnable(){public void run(){
main.removeCallbacks(this);
long now=System.currentTimeMillis();
long blinkFor=AlertPrefs.num(c,"sys_blink_minutes",10)*60000L;
int rate=Math.max(1,Math.min(5,AlertPrefs.num(c,"sys_blink_rate",1)));
boolean on=AlertPrefs.flag(c,"sys_blink",true)&&Settings.Global.getFloat(c.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f;
boolean more=false;
for(Win w:windows){
boolean active=on&&now-w.alert.added<blinkFor;
boolean dim=active&&((now-w.alert.added)*rate*2/1000)%2==1;
w.sign.setAlpha(dim?0.15f:1f);
more|=active;
}
if(more)main.postDelayed(this,500/rate);
}};

/** Twice a second: the time lines, the blinking sign (for 10 minutes) and auto-dismiss. */
private static final Runnable tick=new Runnable(){public void run(){
long now=System.currentTimeMillis();
long close=AlertPrefs.num(c,"sys_close",15)*60000L; // 0 = never
for(Win w:new ArrayList<Win>(windows)){
if(close>0&&now-w.alert.added>=close){remove(w);continue;}
long s=Math.max(0,(now-w.alert.time)/1000);
long n=s<60?s:s<3600?s/60:s/3600;
String unit=s<60?"second":s<3600?"minute":"hour";
w.time.setText(android.text.format.DateFormat.getTimeFormat(c).format(new Date(w.alert.time))+" ("+n+" "+unit+(n==1?"":"s")+" ago)");
}
blinker.run();
main.removeCallbacks(this);
if(!windows.isEmpty())main.postDelayed(this,500);
}};
}
