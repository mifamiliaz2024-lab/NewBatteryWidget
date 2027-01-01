package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Additional Filterings..." (Extra App Settings > Last Activity History, beside the screenshot checkbox).
 *
 * A dialog in the style of VIEW LAST ACTIVITY (rounded panel, cyan border, cyan gradient title bar) with only the close
 * square at the top right. In portrait it is 60% of the screen high at most.
 *
 * Sequence: the window opens empty; 500 ms later a hollow circular progress bar with the percentage in its centre and
 * "Loading App Filters (12/99)..." under it (the three dots are animated every 250 ms) shows while the apps are read in the
 * background; 500 ms after 100% the table replaces it. The table has three columns (a checkbox, default on; the app name
 * with its package name in brackets; the screenshots per day, default 3) with a border around the table and between the columns.
 * The header stays on top, the rows scroll up and down, the checkbox and per-day columns are always in view and only the
 * App (package) column scrolls sideways (all its rows together). Most recently recorded apps come first, then the other apps
 * of the phone by name.
 *
 * Changes are kept in the window until APPLY is pressed (it saves them in LastActivityFilters, which ActivityRecorder uses,
 * and stays open). CLOSE, the close square and the back button close the window and ask first when something was not applied.
 * An unchecked app gets no records and no screenshots, per day 3 (default) = at most 3 a day, -1 = unlimited, 0 = no screenshots, N = at most N a day.
 */
public final class AdditionalFiltersDialog{

private static final long START_DELAY_MS=500L;
private static final long LIST_DELAY_MS=500L;
private static final long DOTS_MS=250L;

private static final int TITLE_BAR_DP=34;
private static final int ROW_DP=28;
private static final int CHECK_COL_DP=36;
private static final int DAY_COL_DP=64;
private static final float TEXT_SP=10f;

private static final int COLOR_PANEL=0xFF0B1620;
private static final int COLOR_ROW_A=0xFF0B1620;
private static final int COLOR_ROW_B=0xFF102333;
private static final int COLOR_HEADER=0xFF16384D;
private static final int COLOR_BORDER=0xFF29465E;
private static final int COLOR_LINE=0xFF2F7F8A;// the lines between the columns and under the header
private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_DANGER=0xFFFF8A80;
private static final int COLOR_CLOSE=0xFF5DADE2;// the bluish CLOSE button
private static final int COLOR_TEXT=0xFFE6EEF5;
private static final int COLOR_HINT=0xFF8FA7BA;

private static final ExecutorService LOADER=Executors.newSingleThreadExecutor();

private static Dialog openDialog=null;
private static Activity openActivity=null;
private static Session openSession=null;

private AdditionalFiltersDialog(){
}

/** One line of the table. */
private static final class AppRow{
String pkg;
String label;
boolean recorded;
int perDay;
// What is saved now: the row has an unapplied change while it differs from these
boolean origRecorded;
int origPerDay;

boolean changed(){
return recorded!=origRecorded||perDay!=origPerDay;
}
}

// ===================== Open / close =====================

/** Closes the window (MainActivity calls it when the screen is destroyed). */
public static void dismiss(){
Dialog dialog=openDialog;
Session session=openSession;

openDialog=null;
openActivity=null;
openSession=null;

if(session!=null){
session.stop();
}

if(dialog!=null){
try{
dialog.dismiss();
}catch(Exception ignored){
}
}
}

public static void open(final Activity activity){
if(activity==null){
return;
}

if(openDialog!=null){
boolean alive=false;

try{
alive=openDialog.isShowing()
&&openActivity==activity
&&!activity.isFinishing()
&&!activity.isDestroyed()
&&openDialog.getWindow()!=null
&&openDialog.getWindow().getDecorView().isAttachedToWindow();
}catch(Exception ignored){
alive=false;
}

if(alive){
return;
}

dismiss();
}

final float density=activity.getResources().getDisplayMetrics().density;

final Dialog dialog=new Dialog(activity);
dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

final Session session=new Session(activity,dialog,density);

LinearLayout panel=new LinearLayout(activity);
panel.setOrientation(LinearLayout.VERTICAL);

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_PANEL);
background.setCornerRadius(14*density);
background.setStroke(Math.round(2*density),COLOR_ACCENT);
panel.setBackground(background);
panel.setPadding(Math.round(3*density),Math.round(3*density),Math.round(3*density),Math.round(3*density));

// ----- Title bar: the same cyan gradient as the Last Activity window, with only the close square -----
LinearLayout titleBar=new LinearLayout(activity);
titleBar.setOrientation(LinearLayout.HORIZONTAL);
titleBar.setGravity(Gravity.CENTER_VERTICAL);
titleBar.setPadding(Math.round(10*density),0,Math.round(3*density),0);

GradientDrawable titleBackground=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF0A5566,0xFF12899B,0xFF1FC4D4});
float corner=11*density;
titleBackground.setCornerRadii(new float[]{corner,corner,corner,corner,0f,0f,0f,0f});
titleBar.setBackground(titleBackground);

TextView title=new TextView(activity);
title.setText("Additional Filterings...");
title.setTextColor(0xFFFFFFFF);
title.setTextSize(12.5f);
title.setTypeface(Typeface.DEFAULT_BOLD);
title.setSingleLine(true);
title.setEllipsize(TextUtils.TruncateAt.END);
title.setShadowLayer(2f,0f,1f,0x66000000);
title.setPadding(0,Math.round(3*density),0,Math.round(3*density));
titleBar.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

ImageView close=new ImageView(activity);
close.setImageResource(R.drawable.ic_la_close);
close.setColorFilter(0xFFFFFFFF);
close.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
close.setContentDescription("Close");
close.setClickable(true);

int pad=Math.round(5*density);
close.setPadding(pad,pad,pad,pad);

GradientDrawable closeBackground=new GradientDrawable();
closeBackground.setColor(0xFFC0392B);
closeBackground.setCornerRadius(4*density);
close.setBackground(closeBackground);

int side=Math.round(26*density);
titleBar.addView(close,new LinearLayout.LayoutParams(side,side));

titleBar.setMinimumHeight(Math.round(TITLE_BAR_DP*density));
panel.addView(titleBar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

// ----- Body: empty first, then the progress, then the table -----
session.body=new FrameLayout(activity);
panel.addView(session.body,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

dialog.setContentView(panel);
// A tap outside does not close it: a change that is not applied yet could be lost by accident
dialog.setCanceledOnTouchOutside(false);

// The close square works like CLOSE: it asks first when there are changes that were not applied
close.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
session.requestExit();
}
});

// The back button too
dialog.setOnKeyListener(new DialogInterface.OnKeyListener(){
@Override
public boolean onKey(DialogInterface d,int keyCode,android.view.KeyEvent event){
if(keyCode==android.view.KeyEvent.KEYCODE_BACK){
if(event.getAction()==android.view.KeyEvent.ACTION_UP){
session.requestExit();
}

return true;
}

return false;
}
});

// The screen turned (portrait / landscape) while the window is open: the window gets the new size and the table is laid out again
final ScreenTurnWatcher sizeWatcher=ScreenTurnWatcher.start(activity,new Runnable(){
@Override
public void run(){
if(dialog.isShowing()){
session.bodyWidth=Session.sizeWindow(activity,dialog.getWindow());
session.onResized();
}
}
});

dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface d){
sizeWatcher.stop();

if(openDialog==dialog){
openDialog=null;
openActivity=null;
openSession=null;
}

session.stop();
AppLog.w("[INFO] [AdditionalFiltersDialog] Closed...");
}
});

Window window=dialog.getWindow();

if(window!=null){
window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN);

WindowManager.LayoutParams params=window.getAttributes();
params.dimAmount=0.65f;
window.setAttributes(params);
}

openDialog=dialog;
openActivity=activity;
openSession=session;
dialog.show();

session.bodyWidth=Session.sizeWindow(activity,window);

AppLog.w("[INFO] [AdditionalFiltersDialog] Opened...");

session.begin();
}

// ===================== The window =====================

private static final class Session{
final Activity activity;
final Context app;
final Dialog dialog;
final float density;
final Handler ui=new Handler(Looper.getMainLooper());

// The window gets 94% of the screen width (at most 640 dp) and 60% of its height in portrait (86% in landscape), for the screen as it is now.
// Returns the width of the body: the dialog minus the 3 dp padding at each side
static int sizeWindow(Activity activity,Window window){
DisplayMetrics metrics=activity.getResources().getDisplayMetrics();
boolean portrait=activity.getResources().getConfiguration().orientation==Configuration.ORIENTATION_PORTRAIT;

int width=Math.min(Math.round(metrics.widthPixels*0.94f),Math.round(640*metrics.density));
int height=Math.round(metrics.heightPixels*(portrait?0.60f:0.86f));

if(window!=null){
window.setLayout(width,height);
}

return width-Math.round(6*metrics.density);
}

FrameLayout body;
int bodyWidth;
volatile boolean stopped=false;

ProgressRing ring;
TextView loadingText;
int dots=0;
int countDone=0;
int countTotal=0;

ArrayList<AppRow> tableRows=new ArrayList<AppRow>();
TextView applyButton;
Dialog confirm;

// The screen turned: a table that is showing is built again for the new width (what was typed in the boxes is kept in the rows)
void onResized(){
if(!stopped&&ring==null&&loadingText==null&&tableRows!=null&&!tableRows.isEmpty()){
showTable(tableRows);
}
}

Session(Activity activity,Dialog dialog,float density){
this.activity=activity;
this.app=activity.getApplicationContext();
this.dialog=dialog;
this.density=density;
}

int dp(float value){
return Math.round(value*density);
}

void stop(){
stopped=true;
ui.removeCallbacksAndMessages(null);

Dialog c=confirm;
confirm=null;

if(c!=null){
try{
c.dismiss();
}catch(Exception ignored){
}
}
}

// 500 ms after the window is there the progress shows and the apps are read
void begin(){
ui.postDelayed(new Runnable(){
@Override
public void run(){
if(stopped){
return;
}

showProgress();
startLoading();
}
},START_DELAY_MS);
}

// ----- Progress: a hollow circle with the percentage inside and the animated text under it -----

void showProgress(){
LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setGravity(Gravity.CENTER);

ring=new ProgressRing(activity,density);
box.addView(ring,new LinearLayout.LayoutParams(dp(92),dp(92)));

loadingText=new TextView(activity);
loadingText.setTextColor(COLOR_TEXT);
loadingText.setTextSize(12f);
loadingText.setTypeface(Typeface.DEFAULT_BOLD);
loadingText.setSingleLine(true);
loadingText.setGravity(Gravity.CENTER);

LinearLayout.LayoutParams textParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
textParams.topMargin=dp(12);
box.addView(loadingText,textParams);

body.addView(box,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT,Gravity.CENTER));

dots=0;
showDots();

ui.postDelayed(new Runnable(){
@Override
public void run(){
if(stopped||loadingText==null){
return;
}

dots=(dots+1)%4;
showDots();
ui.postDelayed(this,DOTS_MS);
}
},DOTS_MS);
}

// "Loading App Filters (12/99)" plus 0 to 3 dots every 250 ms. The dots that are not shown yet are there but see-through, so the text does not jump
void showDots(){
String base=countTotal>0?"Loading App Filters ("+countDone+"/"+countTotal+")":"Loading App Filters";
SpannableString s=new SpannableString(base+"...");
int from=base.length()+dots;

if(from<s.length()){
s.setSpan(new ForegroundColorSpan(0x00000000),from,s.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}

loadingText.setText(s);
}

// From the loading thread: the number of apps done, the total and the percentage
void update(final int done,final int total,final int percent){
ui.post(new Runnable(){
@Override
public void run(){
if(stopped){
return;
}

countDone=done;
countTotal=total;

if(ring!=null){
ring.setPercent(percent);
}

if(loadingText!=null){
showDots();
}
}
});
}

// ----- Reading the apps (background thread) -----

void startLoading(){
LOADER.execute(new Runnable(){
@Override
public void run(){
final ArrayList<AppRow> rows=new ArrayList<AppRow>();

try{
load(rows);
}catch(Throwable t){
AppLog.w("[WARN] [AdditionalFiltersDialog] Reading the apps failed: "+t.getClass().getSimpleName()+": "+t.getMessage()+"...");
}

ui.post(new Runnable(){
@Override
public void run(){
if(stopped){
return;
}

if(ring!=null){
ring.setPercent(100);
}

// The table comes 500 ms after 100%
ui.postDelayed(new Runnable(){
@Override
public void run(){
if(!stopped){
showTable(rows);
}
}
},LIST_DELAY_MS);
}
});
}
});
}

void load(ArrayList<AppRow> rows){
PackageManager pm=app.getPackageManager();

update(0,0,2);

// 1) the apps that have records, the newest first
ArrayList<String[]> recent=LastActivityDb.get(app).recentApps();
update(0,0,8);

// 2) the apps with a launcher icon (and so the ones that can be in front)
Intent main=new Intent(Intent.ACTION_MAIN,null);
main.addCategory(Intent.CATEGORY_LAUNCHER);

java.util.List<ResolveInfo> launchers=null;

try{
launchers=pm.queryIntentActivities(main,0);
}catch(Throwable t){
AppLog.w("[WARN] [AdditionalFiltersDialog] Listing the apps failed: "+t.getClass().getSimpleName()+"...");
}

update(0,0,15);

// The list without duplicates first, so the total is known before the names are read
HashSet<String> seen=new HashSet<String>();
ArrayList<String[]> recentList=new ArrayList<String[]>();
ArrayList<ResolveInfo> otherList=new ArrayList<ResolveInfo>();

for(int i=0;i<recent.size();i++){
if(seen.add(recent.get(i)[0])){
recentList.add(recent.get(i));
}
}

if(launchers!=null){
for(int i=0;i<launchers.size();i++){
ResolveInfo info=launchers.get(i);
String pkg=info.activityInfo==null?null:info.activityInfo.packageName;

if(pkg!=null&&seen.add(pkg)){
otherList.add(info);
}
}
}

int total=recentList.size()+otherList.size();
int done=0;

update(0,total,15);

for(int i=0;i<recentList.size();i++){
String[] r=recentList.get(i);

AppRow row=new AppRow();
row.pkg=r[0];

String name=null;

try{
CharSequence l=pm.getApplicationLabel(pm.getApplicationInfo(r[0],0));

if(l!=null&&l.length()>0){
name=l.toString();
}
}catch(Throwable ignored){
}

// An app that is gone keeps the name it had in its records
row.label=name!=null?name:(r[1]!=null&&r[1].length()>0?r[1]:r[0]);
rows.add(row);

done++;
update(done,total,15+(done*85)/Math.max(1,total));
}

ArrayList<AppRow> others=new ArrayList<AppRow>();

for(int i=0;i<otherList.size();i++){
ResolveInfo info=otherList.get(i);

AppRow row=new AppRow();
row.pkg=info.activityInfo.packageName;

String name=null;

try{
CharSequence l=info.loadLabel(pm);
name=l==null?null:l.toString();
}catch(Throwable ignored){
}

row.label=name!=null&&name.length()>0?name:row.pkg;
others.add(row);

done++;
update(done,total,15+(done*85)/Math.max(1,total));
}

Collections.sort(others,new Comparator<AppRow>(){
@Override
public int compare(AppRow a,AppRow b){
return a.label.toLowerCase(Locale.getDefault()).compareTo(b.label.toLowerCase(Locale.getDefault()));
}
});

rows.addAll(others);

for(int i=0;i<rows.size();i++){
AppRow row=rows.get(i);
row.recorded=LastActivityFilters.isRecorded(app,row.pkg);
row.perDay=LastActivityFilters.perDay(app,row.pkg);
row.origRecorded=row.recorded;
row.origPerDay=row.perDay;
}

update(total,total,100);
}

// ----- The table -----

void showTable(ArrayList<AppRow> rows){
body.removeAllViews();
loadingText=null;
ring=null;
tableRows=rows;

LinearLayout root=new LinearLayout(activity);
root.setOrientation(LinearLayout.VERTICAL);

// One border around the whole table
LinearLayout frame=new LinearLayout(activity);
frame.setOrientation(LinearLayout.VERTICAL);

GradientDrawable frameBackground=new GradientDrawable();
frameBackground.setColor(COLOR_PANEL);
frameBackground.setCornerRadius(0f);
frameBackground.setStroke(dp(1),COLOR_ACCENT);
frame.setBackground(frameBackground);
frame.setPadding(dp(1),dp(1),dp(1),dp(1));

LinearLayout.LayoutParams frameParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f);
frameParams.setMargins(dp(4),dp(4),dp(4),0);
root.addView(frame,frameParams);

int line=dp(1);

// The checkbox and the per-day columns are always visible; the App column takes what is left and scrolls on its own
int inner=bodyWidth-dp(8)-dp(2);
int appView=inner-dp(CHECK_COL_DP)-dp(DAY_COL_DP)-line*2;

// The text of the App column is as wide as the longest "Name (package)" needs, or the column itself when that is wider
Paint measure=new Paint(Paint.ANTI_ALIAS_FLAG);
measure.setTextSize(TEXT_SP*activity.getResources().getDisplayMetrics().scaledDensity);

float longest=measure.measureText("App (package)");

for(int i=0;i<rows.size();i++){
float w=measure.measureText(appText(rows.get(i)));

if(w>longest){
longest=w;
}
}

int appTextWidth=Math.max(appView,Math.round(longest)+dp(12));

// Header row (it stays on top while the rows scroll)
LinearLayout header=new LinearLayout(activity);
header.setOrientation(LinearLayout.HORIZONTAL);
header.setGravity(Gravity.CENTER_VERTICAL);
header.setBackgroundColor(COLOR_HEADER);
header.addView(cell("On",dp(CHECK_COL_DP),Gravity.CENTER,true));
header.addView(divider(line,dp(ROW_DP)));
header.addView(cell("App (package)",appView,Gravity.CENTER_VERTICAL|Gravity.LEFT,true));
header.addView(divider(line,dp(ROW_DP)));
header.addView(cell("Per day",dp(DAY_COL_DP),Gravity.CENTER,true));
frame.addView(header,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(ROW_DP)));
frame.addView(divider(ViewGroup.LayoutParams.MATCH_PARENT,line));

// The rows: three columns side by side that scroll up and down together
int count=rows.size();
int columnHeight=Math.max(1,count)*dp(ROW_DP);

LinearLayout checkColumn=new LinearLayout(activity);
checkColumn.setOrientation(LinearLayout.VERTICAL);

LinearLayout appColumn=new LinearLayout(activity);
appColumn.setOrientation(LinearLayout.VERTICAL);

LinearLayout dayColumn=new LinearLayout(activity);
dayColumn.setOrientation(LinearLayout.VERTICAL);

for(int i=0;i<count;i++){
addRow(rows.get(i),i,checkColumn,appColumn,dayColumn,appTextWidth);
}

// Only this column scrolls sideways (all its rows together)
HorizontalScrollView appScroll=new HorizontalScrollView(activity);
appScroll.setHorizontalScrollBarEnabled(false);
appScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
appScroll.addView(appColumn,new ViewGroup.LayoutParams(appTextWidth,columnHeight));

LinearLayout rowsBox=new LinearLayout(activity);
rowsBox.setOrientation(LinearLayout.HORIZONTAL);
rowsBox.addView(checkColumn,new LinearLayout.LayoutParams(dp(CHECK_COL_DP),columnHeight));
rowsBox.addView(divider(line,columnHeight));
rowsBox.addView(appScroll,new LinearLayout.LayoutParams(appView,columnHeight));
rowsBox.addView(divider(line,columnHeight));
rowsBox.addView(dayColumn,new LinearLayout.LayoutParams(dp(DAY_COL_DP),columnHeight));

ScrollView vertical=new ScrollView(activity);
vertical.setVerticalScrollBarEnabled(true);
vertical.addView(rowsBox,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
frame.addView(vertical,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

if(count==0){
TextView empty=new TextView(activity);
empty.setText("No apps found.");
empty.setTextColor(COLOR_HINT);
empty.setTextSize(12f);
empty.setGravity(Gravity.CENTER);
frame.removeView(vertical);
frame.addView(empty,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
}

// APPLY and CLOSE under the table
LinearLayout bar=new LinearLayout(activity);
bar.setOrientation(LinearLayout.HORIZONTAL);
bar.setPadding(dp(4),dp(4),dp(4),dp(4));

applyButton=barButton("APPLY",COLOR_ACCENT);
applyButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
applyChanges();
}
});

TextView exit=barButton("CLOSE",COLOR_CLOSE);
exit.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
requestExit();
}
});

LinearLayout.LayoutParams applyParams=new LinearLayout.LayoutParams(0,dp(32),1f);
applyParams.rightMargin=dp(4);
bar.addView(applyButton,applyParams);

LinearLayout.LayoutParams exitParams=new LinearLayout.LayoutParams(0,dp(32),1f);
exitParams.leftMargin=dp(4);
bar.addView(exit,exitParams);

root.addView(bar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

body.addView(root,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

refreshApply();
}

String appText(AppRow row){
return row.label+" ("+row.pkg+")";
}

View divider(int width,int height){
View v=new View(activity);
v.setBackgroundColor(COLOR_LINE);
v.setLayoutParams(new LinearLayout.LayoutParams(width,height));
return v;
}

TextView cell(String text,int width,int gravity,boolean bold){
TextView t=new TextView(activity);
t.setText(text);
t.setTextColor(COLOR_ACCENT);
t.setTextSize(TEXT_SP);
t.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
t.setSingleLine(true);
t.setIncludeFontPadding(false);
t.setGravity(gravity);
t.setPadding(dp(6),0,dp(6),0);
t.setLayoutParams(new LinearLayout.LayoutParams(width,ViewGroup.LayoutParams.MATCH_PARENT));
return t;
}

// A square-cornered hollow button of the bar under the table
TextView barButton(String text,int color){
TextView b=new TextView(activity);
b.setText(text);
b.setTextColor(color);
b.setTextSize(11f);
b.setTypeface(Typeface.DEFAULT_BOLD);
b.setGravity(Gravity.CENTER);
b.setSingleLine(true);
b.setClickable(true);

GradientDrawable shape=new GradientDrawable();
shape.setColor(0xFF0B1620);
shape.setCornerRadius(dp(2));
shape.setStroke(dp(1),color);
b.setBackground(shape);
return b;
}

// One app: its cell in each of the three columns
void addRow(final AppRow row,int index,LinearLayout checkColumn,LinearLayout appColumn,LinearLayout dayColumn,int appTextWidth){
int shade=index%2==0?COLOR_ROW_A:COLOR_ROW_B;

// Column 1: the checkbox (on by default)
FrameLayout checkCell=new FrameLayout(activity);
checkCell.setBackgroundColor(shade);

final CheckBox check=new CheckBox(activity);
check.setChecked(row.recorded);
check.setPadding(0,0,0,0);

if(Build.VERSION.SDK_INT>=21){
check.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
}

checkCell.addView(check,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER));
checkColumn.addView(checkCell,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(ROW_DP)));

// Column 2: "App name (package.name)", one line, never cut (this column scrolls sideways)
final TextView name=new TextView(activity);
name.setText(appText(row));
name.setTextColor(row.recorded?COLOR_TEXT:COLOR_HINT);
name.setTextSize(TEXT_SP);
name.setSingleLine(true);
name.setIncludeFontPadding(false);
name.setGravity(Gravity.CENTER_VERTICAL);
name.setPadding(dp(6),0,dp(6),0);
name.setBackgroundColor(shade);
appColumn.addView(name,new LinearLayout.LayoutParams(appTextWidth,dp(ROW_DP)));

// Column 3: screenshots per day, default 3, -1 = unlimited, 0 = none. A box with square corners
FrameLayout dayCell=new FrameLayout(activity);
dayCell.setBackgroundColor(shade);

final EditText day=new EditText(activity);
day.setText(String.valueOf(row.perDay));
day.setTextColor(COLOR_TEXT);
day.setTextSize(TEXT_SP);
day.setSingleLine(true);
day.setIncludeFontPadding(false);
day.setGravity(Gravity.CENTER);
day.setPadding(dp(2),0,dp(2),0);
day.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED);
day.setImeOptions(EditorInfo.IME_ACTION_DONE);
day.setSelectAllOnFocus(true);

GradientDrawable box=new GradientDrawable();
box.setColor(0xFF0B1620);
box.setCornerRadius(0f);
box.setStroke(dp(1),COLOR_BORDER);
day.setBackground(box);

dayCell.addView(day,new FrameLayout.LayoutParams(dp(48),dp(22),Gravity.CENTER));
dayColumn.addView(dayCell,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(ROW_DP)));

check.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton b,boolean checked){
row.recorded=checked;
name.setTextColor(checked?COLOR_TEXT:COLOR_HINT);
refreshApply();
}
});

day.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int a,int b,int c){
}

@Override
public void onTextChanged(CharSequence s,int a,int b,int c){
}

@Override
public void afterTextChanged(Editable s){
// An empty or unreadable box counts as the default (3) but is left as the person typed it until the box loses focus
int value=LastActivityFilters.DEFAULT_PER_DAY;

try{
value=LastActivityFilters.clamp(Integer.parseInt(s.toString().trim()));
}catch(NumberFormatException ignored){
}

row.perDay=value;
refreshApply();
}
});

day.setOnFocusChangeListener(new View.OnFocusChangeListener(){
@Override
public void onFocusChange(View v,boolean hasFocus){
if(!hasFocus){
// Shows the value that is really used (3 for empty, 9999 at most)
day.setText(String.valueOf(row.perDay));
}
}
});
}

// ----- APPLY and CLOSE -----

boolean hasChanges(){
for(int i=0;i<tableRows.size();i++){
if(tableRows.get(i).changed()){
return true;
}
}

return false;
}

// APPLY looks usable only while there is something to apply
void refreshApply(){
if(applyButton==null){
return;
}

boolean changes=hasChanges();
applyButton.setEnabled(changes);
applyButton.setAlpha(changes?1f:0.4f);
}

// Saves every changed row; the window stays open
boolean applyChanges(){
int saved=0;

for(int i=0;i<tableRows.size();i++){
AppRow row=tableRows.get(i);

if(row.changed()){
LastActivityFilters.set(app,row.pkg,row.recorded,row.perDay);
row.origRecorded=row.recorded;
row.origPerDay=row.perDay;
saved++;
}
}

if(saved>0){
AppLog.w("[INFO] [AdditionalFiltersDialog] Applied "+saved+" app filter change"+(saved==1?"":"s")+"...");
}

refreshApply();
return true;
}

// CLOSE, the close square and the back button: closes at once, or asks first when something was not applied
void requestExit(){
if(stopped){
return;
}

if(confirm!=null&&confirm.isShowing()){
return;
}

if(!hasChanges()){
dialog.dismiss();
return;
}

showExitQuestion();
}

void showExitQuestion(){
final Dialog question=new Dialog(activity);
question.requestWindowFeature(Window.FEATURE_NO_TITLE);

LinearLayout panel=new LinearLayout(activity);
panel.setOrientation(LinearLayout.VERTICAL);
panel.setPadding(dp(12),dp(12),dp(12),dp(10));

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_PANEL);
background.setCornerRadius(dp(12));
background.setStroke(dp(2),COLOR_ACCENT);
panel.setBackground(background);

TextView message=new TextView(activity);
message.setText("Some changes were not applied. Apply them before leaving?");
message.setTextColor(COLOR_TEXT);
message.setTextSize(12f);
message.setGravity(Gravity.CENTER);
panel.addView(message,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);

TextView applyExit=barButton("APPLY",COLOR_ACCENT);
TextView discard=barButton("DISCARD",COLOR_DANGER);
TextView cancel=barButton("CANCEL",COLOR_HINT);

applyExit.setTextSize(10f);
discard.setTextSize(10f);
cancel.setTextSize(10f);

LinearLayout.LayoutParams p1=new LinearLayout.LayoutParams(0,dp(32),1f);
p1.rightMargin=dp(3);
LinearLayout.LayoutParams p2=new LinearLayout.LayoutParams(0,dp(32),1f);
p2.leftMargin=dp(3);
p2.rightMargin=dp(3);
LinearLayout.LayoutParams p3=new LinearLayout.LayoutParams(0,dp(32),1f);
p3.leftMargin=dp(3);

buttons.addView(applyExit,p1);
buttons.addView(discard,p2);
buttons.addView(cancel,p3);

LinearLayout.LayoutParams buttonsParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
buttonsParams.topMargin=dp(12);
panel.addView(buttons,buttonsParams);

question.setContentView(panel);
question.setCanceledOnTouchOutside(false);

applyExit.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
applyChanges();
question.dismiss();
dialog.dismiss();
}
});

discard.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
question.dismiss();
dialog.dismiss();
}
});

cancel.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
question.dismiss();
}
});

Window w=question.getWindow();

if(w!=null){
w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
}

confirm=question;
question.show();

if(w!=null){
int width=Math.min(Math.round(activity.getResources().getDisplayMetrics().widthPixels*0.86f),dp(340));
w.setLayout(width,ViewGroup.LayoutParams.WRAP_CONTENT);
}
}
}

// ===================== The hollow circular progress bar =====================

private static final class ProgressRing extends View{
private final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint arc=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Paint text=new Paint(Paint.ANTI_ALIAS_FLAG);
private final RectF oval=new RectF();
private final float stroke;
private int percent=0;

ProgressRing(Context context,float density){
super(context);

stroke=6*density;

track.setStyle(Paint.Style.STROKE);
track.setStrokeWidth(stroke);
track.setColor(COLOR_BORDER);

arc.setStyle(Paint.Style.STROKE);
arc.setStrokeWidth(stroke);
arc.setStrokeCap(Paint.Cap.ROUND);
arc.setColor(COLOR_ACCENT);

text.setColor(COLOR_TEXT);
text.setTextAlign(Paint.Align.CENTER);
text.setTypeface(Typeface.DEFAULT_BOLD);
text.setTextSize(18*density);
}

void setPercent(int value){
percent=Math.max(0,Math.min(100,value));
invalidate();
}

@Override
protected void onDraw(Canvas canvas){
float half=stroke/2f;
oval.set(half,half,getWidth()-half,getHeight()-half);

// Hollow: only the ring is drawn, the inside stays empty apart from the number
canvas.drawArc(oval,0f,360f,false,track);

if(percent>0){
canvas.drawArc(oval,-90f,360f*percent/100f,false,arc);
}

float y=getHeight()/2f-(text.descent()+text.ascent())/2f;
canvas.drawText(percent+"%",getWidth()/2f,y,text);
}
}
}
