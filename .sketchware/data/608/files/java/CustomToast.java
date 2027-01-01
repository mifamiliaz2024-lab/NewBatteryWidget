package com.mifamiliaz.nbw3;

import android.content.Context;
import android.graphics.PixelFormat;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Old-style toast: translucent black background, white text.
 * Drawn as a small overlay window, so it needs "Display over other apps".
 * If that permission is missing (or anything fails) the normal system toast is used.
 *
 * Text can use simple tags (they can be nested):
 *   [color=FF0000]red[/color]   [color=#80FF0000]with transparency[/color]   [color=green]named[/color]
 *   [b]bold[/b]   [i]italic[/i]   [size=150]150% of the normal size[/size]
 * Colors: RRGGBB, #RRGGBB, AARRGGBB or a name (red, green, blue, yellow, orange, white, black,
 * gray, cyan, magenta, purple, pink, gold, lime, teal). Names are bright shades made for dark backgrounds.
 * Invalid tags are shown as normal text, unclosed tags last until the end of the text,
 * and the system toast fallback shows the text without tags.
 */
public class CustomToast {

public enum Position{
TOP,
MIDDLE,
BOTTOM
}

// ----- Look -----
// Background opacity from 0 (invisible) to 100 (solid) and its color (RRGGBB)
public static final int BACKGROUND_OPACITY_PERCENT=80;
public static final int BACKGROUND_COLOR_RGB=0x000000;
public static final int TEXT_COLOR=0xFFFFFFFF;
public static final float TEXT_SIZE_SP=14f;
public static final int CORNER_RADIUS_DP=4;
public static final int PADDING_HORIZONTAL_DP=12;
public static final int PADDING_VERTICAL_DP=6;
public static final float MAX_WIDTH_PERCENT=0.85f;

// ----- Behavior -----
public static final Position DEFAULT_POSITION=Position.BOTTOM;
public static final long DEFAULT_DURATION_MS=1500L;
public static final int TOP_BOTTOM_OFFSET_DP=96;

// ----- Fade in / fade out -----
public static final boolean FADE_ENABLED=true;
public static final long FADE_DURATION_MS=200L;

private static final Handler HANDLER=new Handler(Looper.getMainLooper());

private static WindowManager currentManager;
private static View currentView;
private static Runnable currentRemoveRunnable;

public static boolean canShow(Context context){
if(Build.VERSION.SDK_INT<23){
return true;
}
return Settings.canDrawOverlays(context);
}

// What the toast looks like and does by default is set in Extra App Settings (ExtraSettings)
private static Position configuredPosition(Context context){
ExtraSettings.init(context);

int index=ExtraSettings.getInt(ExtraSettings.TOAST_POSITION);

if(index==0){
return Position.TOP;
}

return index==2?Position.BOTTOM:Position.MIDDLE;
}

private static long configuredDuration(Context context){
ExtraSettings.init(context);
return ExtraSettings.getInt(ExtraSettings.TOAST_DURATION_MS);
}

private static boolean configuredFade(Context context){
ExtraSettings.init(context);
return ExtraSettings.getBool(ExtraSettings.TOAST_FADE);
}

public static void show(Context context,CharSequence text){
show(context,text,configuredPosition(context),configuredDuration(context),configuredFade(context));
}

public static void show(Context context,CharSequence text,Position position){
show(context,text,position,configuredDuration(context),configuredFade(context));
}

public static void show(Context context,CharSequence text,Position position,long durationMs){
show(context,text,position,durationMs,configuredFade(context));
}

public static void show(
final Context context,
final CharSequence text,
final Position position,
final long durationMs,
final boolean fade
){
if(Looper.myLooper()==Looper.getMainLooper()){
showOnMainThread(context,text,position,durationMs,fade);
}else{
HANDLER.post(
new Runnable(){
@Override
public void run(){
showOnMainThread(context,text,position,durationMs,fade);
}
}
);
}
}

private static void showOnMainThread(
Context context,
CharSequence text,
Position position,
long durationMs,
boolean fade
){

final Context appContext=context.getApplicationContext();

ExtraSettings.init(appContext);

if(!ExtraSettings.getBool(ExtraSettings.TOAST_ENABLED)){
showSystemToast(appContext,stripTags(text),durationMs);
return;
}

final long fadeMs=ExtraSettings.getInt(ExtraSettings.TOAST_FADE_MS);

final Spannable styled=parse(text);
final int textOpacity=Math.max(0,Math.min(100,ExtraSettings.getInt(ExtraSettings.TOAST_TEXT_OPACITY)));
applyTextOpacity(styled,textOpacity);
final String plain=styled.toString();

if(!canShow(appContext)){
showSystemToast(appContext,plain,durationMs);
return;
}

try{
removeNow();

WindowManager manager=
(WindowManager)appContext.getSystemService(Context.WINDOW_SERVICE);

final TextView view=new TextView(appContext);
view.setText(styled);
view.setTextColor(withTextOpacity(ExtraSettings.getInt(ExtraSettings.TOAST_TEXT_COLOR),textOpacity));
view.setTextSize(TypedValue.COMPLEX_UNIT_SP,ExtraSettings.getInt(ExtraSettings.TOAST_TEXT_SIZE_SP));
view.setGravity(Gravity.CENTER);
view.setPadding(
dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_PAD_H_DP)),
dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_PAD_V_DP)),
dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_PAD_H_DP)),
dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_PAD_V_DP))
);
view.setMaxWidth(
(int)(appContext.getResources().getDisplayMetrics().widthPixels*ExtraSettings.getInt(ExtraSettings.TOAST_MAX_WIDTH_PERCENT)/100f)
);

GradientDrawable background=new GradientDrawable();
background.setColor(backgroundColor());
background.setCornerRadius(dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_CORNER_DP)));
view.setBackground(background);

WindowManager.LayoutParams params=new WindowManager.LayoutParams(
WindowManager.LayoutParams.WRAP_CONTENT,
WindowManager.LayoutParams.WRAP_CONTENT,
Build.VERSION.SDK_INT>=26
?WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
:WindowManager.LayoutParams.TYPE_PHONE,
WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
PixelFormat.TRANSLUCENT
);

if(position==Position.TOP){
params.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
params.y=dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_OFFSET_DP));
}else if(position==Position.BOTTOM){
params.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
params.y=dp(appContext,ExtraSettings.getInt(ExtraSettings.TOAST_OFFSET_DP));
}else{
params.gravity=Gravity.CENTER;
}

if(fade){
view.setAlpha(0f);
}

manager.addView(view,params);

currentManager=manager;
currentView=view;

if(fade){
view.animate().alpha(1f).setDuration(fadeMs).start();
}

final boolean fadeOut=fade;

currentRemoveRunnable=new Runnable(){
@Override
public void run(){
if(currentView!=view){
return;
}

if(fadeOut){
view.animate()
.alpha(0f)
.setDuration(fadeMs)
.withEndAction(
new Runnable(){
@Override
public void run(){
if(currentView==view){
removeNow();
}
}
}
)
.start();
}else{
removeNow();
}
}
};

HANDLER.postDelayed(currentRemoveRunnable,durationMs);

}catch(Exception e){
AppLog.w("[WARN] [CustomToast] Overlay toast failed, using system toast: "+e);
removeNow();
showSystemToast(appContext,plain,durationMs);
}
}

private static int withTextOpacity(int color,int percent){
int alpha=Math.round(Color.alpha(color)*Math.max(0,Math.min(100,percent))/100f);
return Color.argb(alpha,Color.red(color),Color.green(color),Color.blue(color));
}

private static void applyTextOpacity(Spannable text,int percent){
ForegroundColorSpan[] spans=text.getSpans(0,text.length(),ForegroundColorSpan.class);
for(int i=0;i<spans.length;i++){
ForegroundColorSpan old=spans[i];
int start=text.getSpanStart(old);
int end=text.getSpanEnd(old);
int flags=text.getSpanFlags(old);
int color=withTextOpacity(old.getForegroundColor(),percent);
text.removeSpan(old);
text.setSpan(new ForegroundColorSpan(color),start,end,flags);
}
}

public static int backgroundColor(){
int percent=Math.max(0,Math.min(100,ExtraSettings.getInt(ExtraSettings.TOAST_OPACITY)));
int alpha=Math.round(percent*255f/100f);
return (alpha<<24)|(ExtraSettings.getInt(ExtraSettings.TOAST_BG_COLOR)&0xFFFFFF);
}

// Text without any tags, for the system toast fallback
public static String stripTags(CharSequence input){
return parse(input).toString();
}

private static final Pattern TAG_PATTERN=Pattern.compile(
"\\[(/?)(color|size|b|i)(?:=([^\\]\\[]*))?\\]",
Pattern.CASE_INSENSITIVE
);

public static Spannable parse(CharSequence input){

String source=input==null?"":input.toString();
SpannableStringBuilder out=new SpannableStringBuilder();

if(source.indexOf('[')<0){
out.append(source);
return out;
}

// open tag: {tag, start, value}   finished span: {tag, start, end, value}
ArrayList<Object[]> open=new ArrayList<Object[]>();
ArrayList<Object[]> done=new ArrayList<Object[]>();

Matcher matcher=TAG_PATTERN.matcher(source);
int last=0;

while(matcher.find()){

out.append(source,last,matcher.start());
last=matcher.end();

boolean closing=matcher.group(1).length()>0;
String tag=matcher.group(2).toLowerCase(Locale.US);
String argument=matcher.group(3);

if(closing){
for(int i=open.size()-1;i>=0;i--){
Object[] item=open.get(i);

if(item[0].equals(tag)){
open.remove(i);
done.add(new Object[]{tag,item[1],Integer.valueOf(out.length()),item[2]});
break;
}
}

// a closing tag without an opening tag is ignored
continue;
}

Object value=null;
boolean valid=true;

if(tag.equals("color")){
Integer color=parseColor(argument);

if(color==null){
valid=false;
}else{
value=color;
}

}else if(tag.equals("size")){
Float scale=parseSizeScale(argument);

if(scale==null){
valid=false;
}else{
value=scale;
}

}else if(argument!=null){
valid=false;
}

if(!valid){
out.append(matcher.group());
continue;
}

open.add(new Object[]{tag,Integer.valueOf(out.length()),value});
}

out.append(source,last,source.length());

// tags that were never closed last until the end
for(Object[] item:open){
done.add(new Object[]{item[0],item[1],Integer.valueOf(out.length()),item[2]});
}

for(Object[] span:done){
String tag=(String)span[0];
int start=((Integer)span[1]).intValue();
int end=((Integer)span[2]).intValue();

if(end<=start){
continue;
}

Object what;

if(tag.equals("color")){
what=new ForegroundColorSpan(((Integer)span[3]).intValue());
}else if(tag.equals("size")){
what=new RelativeSizeSpan(((Float)span[3]).floatValue());
}else if(tag.equals("b")){
what=new StyleSpan(Typeface.BOLD);
}else{
what=new StyleSpan(Typeface.ITALIC);
}

out.setSpan(what,start,end,Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
}

return out;
}

private static Integer parseColor(String argument){

if(argument==null){
return null;
}

String value=argument.trim().toLowerCase(Locale.US);

if(value.startsWith("#")){
value=value.substring(1);
}

if(value.equals("red")) return Integer.valueOf(0xFFFF5252);
if(value.equals("green")) return Integer.valueOf(0xFF00E676);
if(value.equals("blue")) return Integer.valueOf(0xFF448AFF);
if(value.equals("yellow")) return Integer.valueOf(0xFFFFEB3B);
if(value.equals("orange")) return Integer.valueOf(0xFFFF9800);
if(value.equals("white")) return Integer.valueOf(0xFFFFFFFF);
if(value.equals("black")) return Integer.valueOf(0xFF000000);
if(value.equals("gray")||value.equals("grey")) return Integer.valueOf(0xFF9E9E9E);
if(value.equals("cyan")) return Integer.valueOf(0xFF00E5FF);
if(value.equals("magenta")) return Integer.valueOf(0xFFFF4081);
if(value.equals("purple")) return Integer.valueOf(0xFFB388FF);
if(value.equals("pink")) return Integer.valueOf(0xFFFF80AB);
if(value.equals("gold")) return Integer.valueOf(0xFFFFD700);
if(value.equals("lime")) return Integer.valueOf(0xFFC6FF00);
if(value.equals("teal")) return Integer.valueOf(0xFF1DE9B6);

if(value.length()!=6&&value.length()!=8){
return null;
}

try{
long number=Long.parseLong(value,16);

if(value.length()==6){
number=0xFF000000L|number;
}

return Integer.valueOf((int)number);

}catch(Exception e){
return null;
}
}

// [size=150] = 150% of the normal text size (limited to 30 to 400)
private static Float parseSizeScale(String argument){

if(argument==null){
return null;
}

String value=argument.trim();

if(value.endsWith("%")){
value=value.substring(0,value.length()-1).trim();
}

try{
float percent=Float.parseFloat(value);

if(Float.isNaN(percent)||percent<=0f){
return null;
}

return Float.valueOf(Math.max(30f,Math.min(400f,percent))/100f);

}catch(Exception e){
return null;
}
}

private static void removeNow(){

if(currentRemoveRunnable!=null){
HANDLER.removeCallbacks(currentRemoveRunnable);
currentRemoveRunnable=null;
}

if(currentManager!=null&&currentView!=null){
try{
currentView.animate().cancel();
currentManager.removeViewImmediate(currentView);
}catch(Exception ignored){}
}

currentManager=null;
currentView=null;
}

private static void showSystemToast(Context context,CharSequence text,long durationMs){
Toast.makeText(
context,
text,
durationMs>2000L?Toast.LENGTH_LONG:Toast.LENGTH_SHORT
).show();
}

private static int dp(Context context,int value){
return Math.round(
TypedValue.applyDimension(
TypedValue.COMPLEX_UNIT_DIP,
value,
context.getResources().getDisplayMetrics()
)
);
}

}
