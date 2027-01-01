package com.mifamiliaz.nbw3;
import android.animation.*;
import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.RingtoneManager;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.text.style.CharacterStyle;
import android.view.*;
import android.widget.*;
import java.util.*;
/** The alert window over other apps. All of it runs on the main thread. */
final class AlertWindow{
static final class Alert{
String key,pkg,app,text;
List<String> parts;
boolean exact;
long time,added;
PendingIntent action;
}
private static final Handler main=new Handler(Looper.getMainLooper());
private static final ArrayList<Alert> alerts=new ArrayList<Alert>();
private static final ArrayList<Flash> flashes=new ArrayList<Flash>();
private static final ArrayList<TextView> times=new ArrayList<TextView>();
private static FrameLayout root;
private static ValueAnimator pulse;
private static Runnable ticker;
private static Boolean expanded; // null = automatic
private static Context c;

/** The key of the sample alert of the settings window. */
static final String PREVIEW="__preview__";
private static Runnable previewDone;
private static final Runnable previewTimeout=new Runnable(){public void run(){
for(Alert x:new ArrayList<Alert>(alerts)){if(PREVIEW.equals(x.key))dismiss(x);}
SystemAlertWindow.removeByKey(PREVIEW);
previewEnded();
}};

/** The sample alert is closed (or timed out): the settings window comes back. */
static void previewEnded(){
if(previewDone==null)return;
Runnable r=previewDone;
previewDone=null;
main.removeCallbacks(previewTimeout);
r.run();
}

/** A sample alert, in the Default UI (ui 0) or SystemAlert (ui 1), with the saved settings. Closes by itself after 30 s. */
static void preview(Context context,final int ui,final Runnable done){
final Context app=context.getApplicationContext();
main.post(new Runnable(){public void run(){
try{
c=app;
previewDone=done;
Alert a=new Alert();
a.key=PREVIEW;
a.pkg=c.getPackageName();
a.text="Alert UI Preview: this is how a notification that contains your phrase looks";
a.parts=Arrays.asList("phrase");
a.exact=false;
a.time=System.currentTimeMillis();
a.added=a.time;
try{a.app=c.getPackageManager().getApplicationLabel(c.getApplicationInfo()).toString();}catch(Exception e){a.app=a.pkg;}
if(ui==1){
SystemAlertWindow.show(c,a);
}else{
for(int i=alerts.size()-1;i>=0;i--){if(PREVIEW.equals(alerts.get(i).key))alerts.remove(i);}
alerts.add(0,a);
render();
}
main.removeCallbacks(previewTimeout);
main.postDelayed(previewTimeout,30000L);
}catch(Exception e){
AppLog.w("[ERROR] [AlertOnPhrase] Preview: "+e.getClass().getSimpleName());
previewEnded();
}
}});
}

/** The found phrase. Changing "lit" and redrawing does not restart the marquee. */
private static final class Flash extends CharacterStyle{
final Alert alert;
final TextView view;
boolean lit=true;
Flash(Alert a,TextView v){alert=a;view=v;}
public void updateDrawState(TextPaint p){if(lit)p.bgColor=AlertPrefs.num(c,"highlight",0xFF00796B);}
}

static void add(Context context,final String key,final String pkg,final String text,final List<String> parts,final boolean exact,final long time,final PendingIntent action){
final Context app=context.getApplicationContext();
main.post(new Runnable(){public void run(){
try{
c=app;
if(Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(c))return;
if(!AlertPrefs.flag(c,"while_open",true)){
ActivityManager.RunningAppProcessInfo info=new ActivityManager.RunningAppProcessInfo();
ActivityManager.getMyMemoryState(info);
if(info.importance==ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND)return;
}
boolean update=false;
for(int i=alerts.size()-1;i>=0;i--){
if(alerts.get(i).key.equals(key)){alerts.remove(i);update=true;}
}
Alert a=new Alert();
a.key=key;a.pkg=pkg;a.text=text;a.parts=parts;a.exact=exact;a.time=time;a.action=action;
a.added=System.currentTimeMillis();
try{a.app=c.getPackageManager().getApplicationLabel(c.getPackageManager().getApplicationInfo(pkg,0)).toString();}catch(Exception e){a.app=pkg;}
if(AlertPrefs.num(c,"ui",0)==1){
update=SystemAlertWindow.show(c,a);
}else{
alerts.add(0,a);
if(alerts.size()>30)alerts.remove(30);
render();
}
if(!update){
AlertSound.start(c); // sound and vibration, as set
}
}catch(Exception ex){
AppLog.w("[ERROR] [AlertOnPhrase] "+ex.getClass().getSimpleName());
}
}});
}

private static int dp(int v){return (int)(v*c.getResources().getDisplayMetrics().density+0.5f);}
private static Context shownIn;
private static WindowManager wm(){return OverlayHost.manager(shownIn!=null?shownIn:c);}

private static boolean animations(){
return Settings.Global.getFloat(c.getContentResolver(),Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f;
}

static boolean open(){return !alerts.isEmpty();}

private static void close(){
AlertSound.closed();
if(ticker!=null)main.removeCallbacks(ticker);
if(pulse!=null)pulse.cancel();
if(root!=null){
try{wm().removeView(root);}catch(Exception ignored){}
}
root=null;
expanded=null;
alerts.clear();
flashes.clear();
times.clear();
previewEnded();
}

private static void dismiss(Alert a){
alerts.remove(a);
if(alerts.isEmpty())close();else render();
if(PREVIEW.equals(a.key))previewEnded();
}

private static TextView label(String s,float size,int color){
TextView t=new TextView(c);
t.setText(s);
t.setTextSize(size);
t.setTextColor(color);
return t;
}
private static TextView barButton(LinearLayout bar,String s){
TextView t=label(s,20f,0xFFFFFFFF);
t.setGravity(Gravity.CENTER);
bar.addView(t,new LinearLayout.LayoutParams(dp(48),dp(44)));
return t;
}

private static void phrase(TextView view,String text,Alert a){
SpannableString s=new SpannableString(text);
String hay=a.exact?text:text.toLowerCase(Locale.ROOT);
if(AlertPrefs.flag(c,"mark",false)&&hay.length()==text.length()){
for(String p:a.parts){
for(int i=hay.indexOf(p);i>=0;i=hay.indexOf(p,i+p.length())){
Flash f=new Flash(a,view);
flashes.add(f);
s.setSpan(f,i,i+p.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}
}
}
view.setText(s,TextView.BufferType.SPANNABLE);
}

private static void render(){
boolean fresh=root==null;
if(ticker!=null)main.removeCallbacks(ticker);
if(pulse!=null)pulse.cancel();
flashes.clear();
times.clear();
if(fresh)root=new FrameLayout(c);else root.removeAllViews();
int accent=AlertPrefs.num(c,"border",0xFF3DDC97);
int color=AlertPrefs.num(c,"text",0xFFFFFFFF);
float size=AlertPrefs.num(c,"text_size",22);

GradientDrawable glow=new GradientDrawable();
boolean glowOn=AlertPrefs.flag(c,"glow",true);
glow.setStroke(dp(6),glowOn?(accent&0x00FFFFFF)|0x80000000:0);
root.setBackground(glow);
root.setPadding(dp(5),dp(5),dp(5),dp(5));
LinearLayout box=new LinearLayout(c);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(3),dp(3),dp(3),dp(3));
GradientDrawable bg=new GradientDrawable();
bg.setColor(0xFF101C2C);
bg.setStroke(dp(3),accent);
box.setBackground(bg);
root.addView(box);

LinearLayout bar=new LinearLayout(c);
bar.setGravity(Gravity.CENTER_VERTICAL);
bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{AlertPrefs.num(c,"title",0xFF1FA2FF),accent}));
TextView title=label(alerts.size()>1?"  NOTIFICATION ALERTS ("+alerts.size()+")":"  NOTIFICATION ALERT",17f,0xFFFFFFFF);
title.setTypeface(null,android.graphics.Typeface.BOLD);
bar.addView(title,new LinearLayout.LayoutParams(0,-2,1f));
final boolean big=expanded!=null?expanded:alerts.size()>=3;
barButton(bar,big?"\u25BC":"\u25B2").setOnClickListener(new View.OnClickListener(){public void onClick(View v){
expanded=!big;
render();
}});
barButton(bar,"\u2715").setOnClickListener(new View.OnClickListener(){public void onClick(View v){
if(AlertPrefs.flag(c,"x_all",true))close();else dismiss(alerts.get(0));
}});
box.addView(bar);

LinearLayout list=new LinearLayout(c);
list.setOrientation(LinearLayout.VERTICAL);
boolean single=alerts.size()==1;
ArrayList<Alert> order=new ArrayList<Alert>(alerts);
if(!AlertPrefs.flag(c,"newest_first",true))Collections.reverse(order);
for(final Alert a:order){
LinearLayout row=new LinearLayout(c);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(dp(12),dp(8),dp(4),dp(8));
LinearLayout col=new LinearLayout(c);
col.setOrientation(LinearLayout.VERTICAL);
TextView time=label("",13f,0xFF8EA7BB);
time.setTag(a);
times.add(time);
TextView body=label("",single?size:size*0.75f,color);
phrase(body,single?a.text:a.text.replace('\n',' '),a);
if(single){
col.addView(body);
col.addView(time);
}else{
body.setSingleLine(true);
if(AlertPrefs.flag(c,"marquee",true)&&animations()){
body.setEllipsize(TextUtils.TruncateAt.MARQUEE);
body.setMarqueeRepeatLimit(-1);
body.setSelected(true);
}else{
body.setEllipsize(TextUtils.TruncateAt.END);
}
col.addView(time);
col.addView(body);
}
row.addView(col,new LinearLayout.LayoutParams(0,-2,1f));
if(!single&&AlertPrefs.flag(c,"item_x",true)){
TextView x=label("\u2715",18f,0xFF8EA7BB);
x.setPadding(dp(12),dp(10),dp(12),dp(10));
x.setOnClickListener(new View.OnClickListener(){public void onClick(View v){dismiss(a);}});
row.addView(x);
}
View.OnClickListener open=new View.OnClickListener(){public void onClick(View v){
open(a);
dismiss(a);
}};
row.setOnClickListener(open);
body.setOnClickListener(open);
list.addView(row);
}
ScrollView scroll=new ScrollView(c);
scroll.addView(list);
box.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));

int normal=AlertPrefs.num(c,"height",50);
int percent=big?Math.max(normal,AlertPrefs.num(c,"max_height",70)):normal;
if(fresh)shownIn=OverlayHost.context(c,ExtraSettings.ALERT_ACCESSIBILITY);
WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
(int)(Math.min(c.getResources().getDisplayMetrics().widthPixels,c.getResources().getDisplayMetrics().heightPixels)*0.96f), // short side: same width in landscape as in portrait
c.getResources().getDisplayMetrics().heightPixels*percent/100,
OverlayHost.type(shownIn),
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
PixelFormat.TRANSLUCENT);
if(fresh){
OverlayHost.add(c,ExtraSettings.ALERT_ACCESSIBILITY,root,lp);
if(AlertPrefs.flag(c,"enter",true)&&animations()){
root.setAlpha(0f);root.setScaleX(0.8f);root.setScaleY(0.8f);
root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(250);
}
}else{
lp.type=((WindowManager.LayoutParams)root.getLayoutParams()).type; // the type of a shown window cannot change
wm().updateViewLayout(root,lp);
}
if(glowOn&&AlertPrefs.flag(c,"pulse",true)&&animations()){
pulse=ObjectAnimator.ofInt(glow,"alpha",255,60);
pulse.setDuration(800);
pulse.setRepeatCount(ValueAnimator.INFINITE);
pulse.setRepeatMode(ValueAnimator.REVERSE);
pulse.start();
}

final int step=500/Math.max(1,Math.min(3,AlertPrefs.num(c,"flash_rate",2)));
ticker=new Runnable(){public void run(){
long now=System.currentTimeMillis();
int auto=AlertPrefs.num(c,"auto_dismiss",0);
if(auto>0){
for(Alert a:new ArrayList<Alert>(alerts)){
if(now-a.added>=auto*1000L){dismiss(a);return;} // render() starts a new ticker
}
}
boolean on=AlertPrefs.flag(c,"flash",true)&&animations();
long length=AlertPrefs.num(c,"flash_seconds",10)*1000L;
for(Flash f:flashes){
boolean lit=!on||now-f.alert.added>=length||((now-f.alert.added)/step)%2==0;
if(lit!=f.lit){f.lit=lit;f.view.invalidate();}
}
for(TextView t:times){
Alert a=(Alert)t.getTag();
long m=Math.max(0,(now-a.time)/60000);
String s=(alerts.size()>1?a.app+"  \u2022  ":"\n")+android.text.format.DateFormat.getTimeFormat(c).format(new Date(a.time))+" ("+(m==0?"just now":m==1?"1 minute ago":m+" minutes ago")+")";
if(!s.contentEquals(t.getText()))t.setText(s);
}
main.postDelayed(this,step);
}};
ticker.run();
}

/** Tap: the notification's own action, then the app, then root (the first two can be swapped). */
static void open(Alert a){
if(PREVIEW.equals(a.key)){dismiss(a);return;}
boolean appFirst=AlertPrefs.num(c,"tap",0)==1;
if(appFirst?(launch(a)||send(a)):(send(a)||launch(a)))return;
final String pkg=a.pkg;
new Thread(){public void run(){
RootSession.run("monkey -p "+pkg+" -c android.intent.category.LAUNCHER 1",10000L,null);
}}.start();
}
private static boolean send(Alert a){
if(a.action==null)return false;
try{
if(Build.VERSION.SDK_INT>=23){
Bundle options=new Bundle();
options.putBoolean("android.pendingIntent.backgroundActivityAllowed",true);
a.action.send(c,0,null,null,null,null,options);
}else{
a.action.send();
}
return true;
}catch(Exception e){return false;}
}
private static boolean launch(Alert a){
try{
Intent i=c.getPackageManager().getLaunchIntentForPackage(a.pkg);
if(i==null)return false;
c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
return true;
}catch(Exception e){return false;}
}
}
