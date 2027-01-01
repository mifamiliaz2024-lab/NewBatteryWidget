package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.app.Dialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;
import android.util.DisplayMetrics;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * VIEW LAST ACTIVITY (Extra App Settings, Application Logs card): the records of the Last Activity history, newest first,
 * each in its own card, in a dialog that floats over the app.
 *
 * Title bar (compact, cyan gradient): "Last Activity (55 Records)" and the squares SELECT ALL, SELECT NONE, COPY, DELETE and
 * X (close). A long press on a card also starts a selection; a tap on a card then selects or clears it. COPY puts the text of
 * the selected records on the clipboard. DELETE asks whether to delete the records with their screenshots or only the
 * screenshots, and then asks again with the numbers.
 *
 * The cards are shown one page at a time (5 per page, or 10, 15, 25, 50, 100: the choice is kept). The page bar at the bottom,
 * as high as the title bar, shows for 3 seconds while the list is scrolled or dragged: Items Per Page | Page 1 of 10 |
 * Prev, Next. A tap on "Items Per Page" asks for the number, a tap on "Page 1 of 10" for a page to go to. The thumbnails are decoded one by one in the background.
 * A tap on a thumbnail shows the whole screenshot with links to save it to the gallery (Pictures/NBW3 Last Activity), to
 * export it as a file anywhere, or to delete it.
 */
public final class LastActivityViewer{

/** The "save as" dialog of EXPORT comes back through MainActivity.onActivityResult. */
public static final int REQUEST_EXPORT_SHOT=4220;

private static final int TITLE_BAR_DP=34;
private static final float TITLE_MAX_SP=12.5f;
private static final float TITLE_MIN_SP=7f;
private static final float TITLE_WRAP_SP=10f;
private static final long BAR_SHOW_MS=3000L;
private static final int[] IPP_VALUES=new int[]{5,10,15,25,50,100};
private static final String VIEWER_PREFS="last_activity_viewer";

private static final int COLOR_PANEL=0xFF0B1620;
private static final int COLOR_CARD=0xFF102333;
private static final int COLOR_CARD_SELECTED=0xFF16384D;
private static final int COLOR_DANGER=0xFFFF8A80;
private static final int COLOR_BORDER=0xFF29465E;
private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_BLUE=0xFF3598DB;
private static final int COLOR_TEXT=0xFFE6EEF5;
private static final int COLOR_HINT=0xFF8FA7BA;
private static final int COLOR_GREEN=0xFF81C784;
private static final int COLOR_AMBER=0xFFFFB74D;
// The per-day limit line: a near-black strip with bright text (amber) and bright underlined links (light blue)
private static final int COLOR_LIMIT_BG=0xFF03080C;
private static final int COLOR_LIMIT_TEXT=0xFFFFB74D;
private static final int COLOR_LIMIT_LINK=0xFF5DADE2;

// "@ used/limit" label of an entry with a screenshot: a teal as light as the amber
private static final int COLOR_LIMIT_USED=0xFF4FDBB8;
// The under-limit lines on screen, so that a tap on one of them updates all of them
private static final java.util.WeakHashMap<FitLine,LastActivityDb.Record> usedLines=new java.util.WeakHashMap<FitLine,LastActivityDb.Record>();

private static Dialog openDialog=null;
// The screen that opened the window above: a window of a screen that was restarted or closed must not block the next open
private static Activity openActivity=null;
private static Session openSession=null;
// The small windows on top of it (delete choice and question, page boxes, the screenshot viewer): closed together with it
private static final ArrayList<Dialog> childDialogs=new ArrayList<Dialog>();
private static final ExecutorService THUMBS=Executors.newSingleThreadExecutor();

// The file that is waiting for the answer of the "save as" dialog
private static File pendingExport=null;

private LastActivityViewer(){
}

// ===================== Date format (the one of the notification) =====================

/** "Wed, Dec 16ᵗʰ 2026 @ 09:13:55 AM": the format of the first line of the notification. */
public static String formatDate(long ms){
Date date=new Date(ms);

int day=1;

try{
day=Integer.parseInt(new SimpleDateFormat("d",Locale.ENGLISH).format(date));
}catch(Exception ignored){
}

return new SimpleDateFormat("EEE, MMM d",Locale.ENGLISH).format(date)
+ordinal(day)
+" "+new SimpleDateFormat("yyyy '@' hh:mm:ss a",Locale.ENGLISH).format(date);
}

private static String formatTime(long ms){
return new SimpleDateFormat("hh:mm:ss a",Locale.ENGLISH).format(new Date(ms));
}

private static String ordinal(int day){
if(day>=11&&day<=13){
return "ᵗʰ";
}

switch(day%10){
case 1:return "ˢᵗ";
case 2:return "ⁿᵈ";
case 3:return "ʳᵈ";
default:return "ᵗʰ";
}
}

private static String formatSeconds(long seconds){
if(seconds<60L){
return seconds+"s";
}

long minutes=seconds/60L;

if(minutes<60L){
return minutes+"m "+(seconds%60L)+"s";
}

return (minutes/60L)+"h "+(minutes%60L)+"m";
}

// ===================== Open =====================

// Closes the window and every small window on top of it. MainActivity calls it when the screen is destroyed, so no window
// (and no "already open" mark) is left behind from a screen that does not exist any more.
public static void dismiss(){
ArrayList<Dialog> children=new ArrayList<Dialog>(childDialogs);
childDialogs.clear();

for(int i=children.size()-1;i>=0;i--){
try{
children.get(i).dismiss();
}catch(Exception ignored){
}
}

Dialog dialog=openDialog;
Session session=openSession;

openDialog=null;
openActivity=null;
openSession=null;

if(dialog!=null){
try{
dialog.dismiss();
}catch(Exception ignored){
}
}

if(session!=null){
session.stop();
}
}

// Set when the person answered NO to "Go to the next screenshot?": not asked again until the Last Activity window is closed
private static volatile boolean nextAfterDeleteDeclined=false;

// A small window of the viewer: it is remembered while it shows, so dismiss() can close it
private static void track(final Dialog d){
childDialogs.add(d);

d.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface dialog){
childDialogs.remove(d);
}
});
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

// A window that is only still "showing" on paper (its screen was restarted or closed): drop it and open a new one
AppLog.w("[WARN] [LastActivityViewer] An old window was still marked open: it is dropped and a new one opens...");

try{
openDialog.dismiss();
}catch(Exception ignored){
}

openDialog=null;
openActivity=null;
openSession=null;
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

// ----- Title bar: a compact cyan gradient bar like a desktop window; the squares act on the selected records -----
LinearLayout titleBar=new LinearLayout(activity);
titleBar.setOrientation(LinearLayout.HORIZONTAL);
titleBar.setGravity(Gravity.CENTER_VERTICAL);
titleBar.setPadding(Math.round(10*density),0,Math.round(3*density),0);

GradientDrawable titleBackground=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF0A5566,0xFF12899B,0xFF1FC4D4});
float corner=11*density;
titleBackground.setCornerRadii(new float[]{corner,corner,corner,corner,0f,0f,0f,0f});
titleBar.setBackground(titleBackground);

session.title=new TextView(activity);
session.title.setText("Last Activity");
session.title.setTextColor(0xFFFFFFFF);
session.title.setTextSize(12.5f);
session.title.setTypeface(Typeface.DEFAULT_BOLD);
session.title.setSingleLine(true);
session.title.setEllipsize(TextUtils.TruncateAt.END);
session.title.setShadowLayer(2f,0f,1f,0x66000000);
session.title.setPadding(0,Math.round(3*density),0,Math.round(3*density));

// The title fits its line (the text shrinks, then wraps) whenever the room for it changes
session.title.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
@Override
public void onLayoutChange(View v,int left,int top,int right,int bottom,int oldLeft,int oldTop,int oldRight,int oldBottom){
if(right-left!=session.titleWidth){
session.titleWidth=right-left;
session.fitTitle();
}
}
});
titleBar.addView(session.title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

session.selectAllButton=squareButton(activity,R.drawable.ic_la_select_all,"Select all",0x33000000,density);
session.selectNoneButton=squareButton(activity,R.drawable.ic_la_select_none,"Select none",0x33000000,density);
session.copyButton=squareButton(activity,R.drawable.ic_la_copy,"Copy the text of the selected records",0x33000000,density);
session.deleteButton=squareButton(activity,R.drawable.ic_clip_trash,"Delete the selected records",0x33000000,density);
session.closeButton=squareButton(activity,R.drawable.ic_la_close,"Close",0xFFC0392B,density);

titleBar.addView(session.selectAllButton,squareParams(density,2));
titleBar.addView(session.selectNoneButton,squareParams(density,2));
titleBar.addView(session.copyButton,squareParams(density,2));
titleBar.addView(session.deleteButton,squareParams(density,8));
titleBar.addView(session.closeButton,squareParams(density,0));

titleBar.setMinimumHeight(Math.round(TITLE_BAR_DP*density));
panel.addView(titleBar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

// ----- Body: the cards of one page, and the page bar over the bottom of it (it shows while scrolling) -----
FrameLayout body=new FrameLayout(activity);

session.scroll=new ScrollView(activity);
session.list=new LinearLayout(activity);
session.list.setOrientation(LinearLayout.VERTICAL);
session.list.setPadding(Math.round(6*density),Math.round(4*density),Math.round(6*density),Math.round((TITLE_BAR_DP+10)*density));
session.scroll.addView(session.list,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
body.addView(session.scroll,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

session.buildPagerBar(body);

panel.addView(body,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

dialog.setContentView(panel);
dialog.setCanceledOnTouchOutside(true);

// The bar shows while the list is scrolled or dragged (also when the list is too short to move)
session.scroll.getViewTreeObserver().addOnScrollChangedListener(new ViewTreeObserver.OnScrollChangedListener(){
@Override
public void onScrollChanged(){
session.showBar();
}
});

session.scroll.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,MotionEvent event){
if(event.getActionMasked()==MotionEvent.ACTION_MOVE){
session.showBar();
}

return false;
}
});

session.selectAllButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
session.selectAllRecords();
}
});

session.selectNoneButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(session.selecting){
session.stopSelecting();
}
}
});

session.copyButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
session.copySelected();
}
});

session.deleteButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
session.chooseDelete();
}
});

session.closeButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
dialog.dismiss();
}
});

// The back button first leaves the selection, then closes the dialog
dialog.setOnKeyListener(new DialogInterface.OnKeyListener(){
@Override
public boolean onKey(DialogInterface d,int keyCode,KeyEvent event){
if(keyCode==KeyEvent.KEYCODE_BACK&&session.selecting){
if(event.getAction()==KeyEvent.ACTION_UP){
session.stopSelecting();
}

return true;
}

return false;
}
});

// The screen turned (portrait / landscape) while the window is open: the window gets the new size
final ScreenTurnWatcher sizeWatcher=ScreenTurnWatcher.start(activity,new Runnable(){
@Override
public void run(){
if(dialog.isShowing()){
sizeWindow(activity,dialog.getWindow());
}
}
});

dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface d){
sizeWatcher.stop();

nextAfterDeleteDeclined=false;

if(openDialog==dialog){
openDialog=null;
openActivity=null;
openSession=null;
}

session.stop();
AppLog.w("[INFO] [LastActivityViewer] Closed...");
}
});

Window window=dialog.getWindow();

if(window!=null){
window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

WindowManager.LayoutParams params=window.getAttributes();
params.dimAmount=0.65f;
params.alpha=opacity();
window.setAttributes(params);
}

openDialog=dialog;
openActivity=activity;
openSession=session;
dialog.show();

sizeWindow(activity,window);

AppLog.w("[INFO] [LastActivityViewer] Opened...");

session.updateChrome();
session.loadCurrentPage(true);
}

// The size of the window: 94% of the screen width (at most 640 dp) and 86% of its height, for the screen as it is now
private static void sizeWindow(Activity activity,Window window){
if(window==null){
return;
}

DisplayMetrics metrics=activity.getResources().getDisplayMetrics();

int width=Math.min(Math.round(metrics.widthPixels*0.94f),Math.round(640*metrics.density));
int height=Math.round(metrics.heightPixels*0.86f);

window.setLayout(width,height);
}

// The opacity of the window and of the screenshot viewer (Extra App Settings > Last Activity History), 0.5 to 1
private static float opacity(){
int percent=ExtraSettings.getInt(ExtraSettings.LA_OPACITY);
return Math.max(50,Math.min(100,percent))/100f;
}

// A small square button of the title bar with a drawable icon in it
private static ImageView squareButton(Context context,int icon,String description,int fill,float density){
ImageView v=new ImageView(context);
v.setImageResource(icon);
v.setColorFilter(0xFFFFFFFF);
v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
v.setContentDescription(description);
v.setClickable(true);

int pad=Math.round(5*density);
v.setPadding(pad,pad,pad,pad);

GradientDrawable bg=new GradientDrawable();
bg.setColor(fill);
bg.setCornerRadius(3*density);
bg.setStroke(Math.max(1,Math.round(density*0.75f)),0x55FFFFFF);
v.setBackground(bg);
return v;
}

private static LinearLayout.LayoutParams squareParams(float density,int rightMarginDp){
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(Math.round(26*density),Math.round(26*density));
p.leftMargin=Math.round(2*density);
p.rightMargin=Math.round(rightMarginDp*density);
return p;
}

private static Button smallButton(Context context,String text,int tint,float density){
Button b=new Button(context);
b.setText(text);
b.setTextSize(11f);
b.setTextColor(0xFF101820);
b.setSingleLine(true);
b.setMinHeight(0);
b.setMinimumHeight(0);
b.setMinWidth(0);
b.setMinimumWidth(0);
b.setPadding(Math.round(14*density),0,Math.round(14*density),0);
b.setBackgroundTintList(ColorStateList.valueOf(tint));
return b;
}

// ===================== The list, the selection and the deleting =====================

private static final class Card{
LastActivityDb.Record record;
LinearLayout view;
CheckBox check;
GradientDrawable background;
}

private static final class Session{
final Activity activity;
final Dialog dialog;
final float density;

TextView title;
ImageView selectAllButton;
ImageView selectNoneButton;
ImageView copyButton;
ImageView deleteButton;
ImageView closeButton;
ScrollView scroll;
LinearLayout list;

// The page bar and the page that shows
FrameLayout bottomBar;
TextView pageLabel;
TextView prevButton;
TextView nextButton;
TextView ippButton;
final Handler ui=new Handler(Looper.getMainLooper());
int pageIndex=0;
int ipp=5;
int loadSeq=0;
boolean labelUnderlined=false;
boolean ippUnderlined=false;
int titleWidth=-1;

final LinkedHashMap<Long,Card> cards=new LinkedHashMap<Long,Card>();
final HashSet<Long> selected=new HashSet<Long>();
boolean selecting=false;
int total=0;
TextView empty=null;

Session(Activity activity,Dialog dialog,float density){
this.activity=activity;
this.dialog=dialog;
this.density=density;
}

private int dp(int v){
return Math.round(v*density);
}

// ----- Loading: one page of records at a time -----

private int pages(){
return Math.max(1,(total+ipp-1)/ipp);
}

// Reads the current page in the background and shows its cards (the page number is brought back into range first)
void loadCurrentPage(final boolean openBarAtEnd){
final int seq=++loadSeq;
final int wantedPage=pageIndex;
final int size=ipp;

new Thread(new Runnable(){
@Override
public void run(){
final LastActivityDb db=LastActivityDb.get(activity);
final int count=db.count();
final int lastPage=Math.max(0,(count+size-1)/size-1);
final int pageNow=Math.min(wantedPage,lastPage);
final ArrayList<LastActivityDb.Record> records=db.pageAt(pageNow*size,size);

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(!dialog.isShowing()||seq!=loadSeq){
return;
}

total=count;
pageIndex=pageNow;

list.removeAllViews();
cards.clear();
empty=null;

if(records.isEmpty()){
showEmpty();
}

for(int i=0;i<records.size();i++){
Card card=buildCard(records.get(i));
cards.put(Long.valueOf(records.get(i).id),card);
list.addView(card.view);
}

scroll.scrollTo(0,0);
updateChrome();
updatePager();

if(openBarAtEnd){
showBar();
}
}
});
}
},"nbw3-last-activity-page").start();
}

private void showEmpty(){
empty=new TextView(activity);
empty.setText("No records yet.");
empty.setTextColor(COLOR_HINT);
empty.setTextSize(12f);
empty.setPadding(dp(8),dp(12),0,0);
list.addView(empty);
}

// ----- The page bar: Items Per Page | Page 1 of 10 | Prev, Next. It shows for 3 seconds while the list is scrolled -----

void buildPagerBar(FrameLayout body){
bottomBar=new FrameLayout(activity);
bottomBar.setVisibility(View.GONE);

GradientDrawable bg=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xF20A3340,0xF2125063,0xF20A3340});
float corner=11*density;
bg.setCornerRadii(new float[]{0f,0f,0f,0f,corner,corner,corner,corner});
bg.setStroke(Math.max(1,Math.round(density)),0x8018C8D0);
bottomBar.setBackground(bg);

HorizontalScrollView scrollBar=new HorizontalScrollView(activity);
scrollBar.setHorizontalScrollBarEnabled(false);
scrollBar.setFillViewport(true);
scrollBar.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,MotionEvent event){
keepBar();
return false;
}
});

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER);
row.setPadding(dp(6),0,dp(6),0);

// Items Per Page: one button; a tap underlines it and asks for the number, like a tap on "Page 1 of 10"
ippButton=pagerSquare("Items Per Page");
ippButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showItemsPerPage();
}
});
row.addView(ippButton,pagerSquareParams());

row.addView(pagerDivider());

pageLabel=new TextView(activity);
pageLabel.setTextSize(10.5f);
pageLabel.setTypeface(Typeface.DEFAULT_BOLD);
pageLabel.setTextColor(COLOR_TEXT);
pageLabel.setSingleLine(true);
pageLabel.setPadding(dp(4),dp(4),dp(4),dp(4));
pageLabel.setClickable(true);
pageLabel.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showGoToPage();
}
});
row.addView(pageLabel,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

row.addView(pagerDivider());

prevButton=pagerSquare("\u00AB Prev");
prevButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
goToPage(pageIndex-1);
}
});
row.addView(prevButton,pagerWideParams());

nextButton=pagerSquare("Next \u00BB");
nextButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
goToPage(pageIndex+1);
}
});
row.addView(nextButton,pagerWideParams());

scrollBar.addView(row,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.MATCH_PARENT));
bottomBar.addView(scrollBar,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

body.addView(bottomBar,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(TITLE_BAR_DP),Gravity.BOTTOM));

ipp=readItemsPerPage();
updatePager();
}

private TextView pagerSquare(String text){
TextView t=new TextView(activity);
t.setText(text);
t.setTextSize(10f);
t.setTypeface(Typeface.DEFAULT_BOLD);
t.setTextColor(0xFFFFFFFF);
t.setGravity(Gravity.CENTER);
t.setSingleLine(true);
t.setMinWidth(dp(48));
t.setPadding(dp(5),0,dp(5),0);
t.setClickable(true);
return t;
}

private LinearLayout.LayoutParams pagerSquareParams(){
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(22));
p.leftMargin=dp(2);
p.rightMargin=dp(2);
return p;
}

// Prev and Next share what is left of the bar
private LinearLayout.LayoutParams pagerWideParams(){
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(22),1f);
p.leftMargin=dp(2);
p.rightMargin=dp(2);
return p;
}

private View pagerDivider(){
View v=new View(activity);
v.setBackgroundColor(0x5518C8D0);
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(Math.max(1,dp(1)),dp(18));
p.leftMargin=dp(5);
p.rightMargin=dp(5);
v.setLayoutParams(p);
return v;
}

// The squares: a filled square each; the current items per page also has a very thin dotted border
private void styleSquare(TextView t,boolean dotted,boolean enabled){
GradientDrawable bg=new GradientDrawable();
bg.setColor(0x26FFFFFF);
bg.setCornerRadius(dp(3));

if(dotted){
bg.setStroke(Math.max(1,Math.round(density*0.75f)),0xFF9AF3FF,density*1.5f,density*1.5f);
}

t.setBackground(bg);
t.setAlpha(enabled?1f:0.35f);
}

// Rewrites the bar: the numbers of the pages, the colors and the greyed-out squares
void updatePager(){
if(pageLabel==null){
return;
}

String current=String.valueOf(pageIndex+1);
String last=String.valueOf(pages());
String full="Page "+current+" of "+last;

SpannableString text=new SpannableString(full);
int currentStart=5;
int lastStart=full.length()-last.length();

text.setSpan(new ForegroundColorSpan(COLOR_ACCENT),currentStart,currentStart+current.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
text.setSpan(new ForegroundColorSpan(COLOR_AMBER),lastStart,full.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

if(labelUnderlined){
text.setSpan(new UnderlineSpan(),0,full.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}

pageLabel.setText(text);

SpannableString ippText=new SpannableString("Items Per Page");

if(ippUnderlined){
ippText.setSpan(new UnderlineSpan(),0,ippText.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}

ippButton.setText(ippText);
styleSquare(ippButton,false,true);
styleSquare(prevButton,false,pageIndex>0);
styleSquare(nextButton,false,pageIndex<pages()-1);
}

// Shows the bar and starts the 3 seconds again
void showBar(){
if(bottomBar==null||total<=0){
return;
}

ui.removeCallbacks(hideBar);
bottomBar.animate().cancel();

if(bottomBar.getVisibility()!=View.VISIBLE){
bottomBar.setAlpha(0f);
bottomBar.setVisibility(View.VISIBLE);
bottomBar.animate().alpha(1f).setDuration(150L).start();
}else{
bottomBar.setAlpha(1f);
}

ui.postDelayed(hideBar,BAR_SHOW_MS);
}

// A touch on the bar keeps it for 3 more seconds
private void keepBar(){
if(bottomBar!=null&&bottomBar.getVisibility()==View.VISIBLE){
ui.removeCallbacks(hideBar);
bottomBar.animate().cancel();
bottomBar.setAlpha(1f);
ui.postDelayed(hideBar,BAR_SHOW_MS);
}
}

private final Runnable hideBar=new Runnable(){
@Override
public void run(){
if(bottomBar==null){
return;
}

bottomBar.animate().alpha(0f).setDuration(220L).withEndAction(new Runnable(){
@Override
public void run(){
bottomBar.setVisibility(View.GONE);
}
}).start();
}
};

private final Runnable clearUnderline=new Runnable(){
@Override
public void run(){
labelUnderlined=false;
updatePager();
}
};

// Closing the dialog: no timer is left running
void stop(){
ui.removeCallbacksAndMessages(null);
loadSeq++;
}

private int readItemsPerPage(){
int saved=activity.getSharedPreferences(VIEWER_PREFS,Context.MODE_PRIVATE).getInt("items_per_page",5);

for(int i=0;i<IPP_VALUES.length;i++){
if(IPP_VALUES[i]==saved){
return saved;
}
}

return 5;
}

// Another number of items per page: the page that holds the first card that shows now stays in view
private void setItemsPerPage(int value){
keepBar();

if(value==ipp){
return;
}

int firstIndex=pageIndex*ipp;
ipp=value;
pageIndex=firstIndex/ipp;

activity.getSharedPreferences(VIEWER_PREFS,Context.MODE_PRIVATE).edit().putInt("items_per_page",value).apply();
updatePager();
loadCurrentPage(false);
}

private final Runnable clearIppUnderline=new Runnable(){
@Override
public void run(){
ippUnderlined=false;
updatePager();
}
};

// A tap on "Items Per Page": underlined for 1250 ms, and a box with the numbers to choose from
private void showItemsPerPage(){
keepBar();

ippUnderlined=true;
updatePager();
ui.removeCallbacks(clearIppUnderline);
ui.postDelayed(clearIppUnderline,1250L);

String[] names=new String[IPP_VALUES.length];
int checked=0;

for(int i=0;i<IPP_VALUES.length;i++){
names[i]=String.valueOf(IPP_VALUES[i]);

if(IPP_VALUES[i]==ipp){
checked=i;
}
}

final AlertDialog ask=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Items per page")
.setSingleChoiceItems(names,checked,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
d.dismiss();
setItemsPerPage(IPP_VALUES[which]);
}
})
.setNegativeButton("Cancel",null)
.create();

track(ask);
ask.show();
}

private void goToPage(int page){
keepBar();

if(page<0||page>=pages()||page==pageIndex){
return;
}

pageIndex=page;
updatePager();
loadCurrentPage(false);
}

// A tap on "Page 1 of 10": it is underlined for 1250 ms and a box asks for the page to go to
private void showGoToPage(){
keepBar();

labelUnderlined=true;
updatePager();
ui.removeCallbacks(clearUnderline);
ui.postDelayed(clearUnderline,1250L);

final int pageCount=pages();

if(pageCount<=1){
Toast.makeText(activity,"There is only one page",Toast.LENGTH_SHORT).show();
return;
}

LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(22),dp(8),dp(22),0);

String first="1";
String last=String.valueOf(pageCount);
String message="Enter a page from "+first+" to "+last+".";
SpannableString messageText=new SpannableString(message);
int firstStart=message.indexOf(first);
int lastStart=message.lastIndexOf(last);
messageText.setSpan(new ForegroundColorSpan(COLOR_ACCENT),firstStart,firstStart+first.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
messageText.setSpan(new ForegroundColorSpan(COLOR_AMBER),lastStart,lastStart+last.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

TextView hint=new TextView(activity);
hint.setText(messageText);
hint.setTextColor(COLOR_TEXT);
hint.setTextSize(14f);
box.addView(hint);

final EditText input=new EditText(activity);
input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
input.setSingleLine(true);
input.setTextColor(COLOR_TEXT);
input.setHintTextColor(COLOR_HINT);
input.setHint("Page");
input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
input.setText(String.valueOf(pageIndex+1));
input.selectAll();
box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

final AlertDialog ask=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Go to page")
.setView(box)
.setPositiveButton("GO",null)
.setNegativeButton("Cancel",null)
.create();

final Runnable go=new Runnable(){
@Override
public void run(){
int page;

try{
page=Integer.parseInt(input.getText().toString().trim());
}catch(Exception e){
page=-1;
}

if(page<1||page>pageCount){
Toast.makeText(activity,"Enter a page from 1 to "+pageCount,Toast.LENGTH_SHORT).show();
return;
}

ask.dismiss();
goToPage(page-1);
}
};

input.setOnEditorActionListener(new TextView.OnEditorActionListener(){
@Override
public boolean onEditorAction(TextView v,int actionId,KeyEvent event){
go.run();
return true;
}
});

if(ask.getWindow()!=null){
ask.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
}

track(ask);
ask.show();

// GO checks the number first: the box stays open on a wrong page
ask.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
go.run();
}
});
}

// ----- Selecting -----

void startSelecting(long firstId){
selecting=true;
selected.clear();

if(firstId>=0L){
selected.add(Long.valueOf(firstId));
}

refreshAllCards();
updateChrome();
}

void stopSelecting(){
selecting=false;
selected.clear();
refreshAllCards();
updateChrome();
}

void toggle(long id){
Long key=Long.valueOf(id);

if(selected.contains(key)){
selected.remove(key);
}else{
selected.add(key);
}

Card card=cards.get(key);

if(card!=null){
refreshCard(card);
}

updateChrome();
}

// ALL (the first square): every record is selected, also the ones on other pages
void selectAllRecords(){
if(total<=0){
return;
}

selecting=true;
refreshAllCards();
updateChrome();

new Thread(new Runnable(){
@Override
public void run(){
final ArrayList<Long> ids=LastActivityDb.get(activity).allIds();

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(!dialog.isShowing()||!selecting){
return;
}

selected.clear();
selected.addAll(ids);
refreshAllCards();
updateChrome();
}
});
}
},"nbw3-last-activity-ids").start();
}

private void refreshAllCards(){
for(Card card:cards.values()){
refreshCard(card);
}
}

// The look of one card: the box and the highlight while selecting
private void refreshCard(Card card){
boolean on=selected.contains(Long.valueOf(card.record.id));

card.check.setVisibility(selecting?View.VISIBLE:View.GONE);
card.check.setChecked(on);
card.background.setColor(on?COLOR_CARD_SELECTED:COLOR_CARD);
card.background.setStroke(dp(on?2:1),on?COLOR_ACCENT:COLOR_BORDER);
}

void updateChrome(){
if(selecting){
title.setText(number(selected.size())+" selected of "+number(total)+(total==1?" Record":" Records"));
}else{
title.setText("Last Activity ("+number(total)+(total==1?" Record)":" Records)"));
}

fitTitle();

// The squares: the ones that need a selection are dimmed until there is one
selectAllButton.setAlpha(total>0?1f:0.4f);
selectNoneButton.setAlpha(selecting?1f:0.4f);

float withSelection=selected.size()>0?1f:0.4f;
copyButton.setAlpha(withSelection);
deleteButton.setAlpha(withSelection);

// A tap outside would close the dialog in the middle of a selection
dialog.setCanceledOnTouchOutside(!selecting);
}

private static String number(int n){
return String.format(Locale.US,"%,d",n);
}

// One line while it fits: the text shrinks from 12.5 sp down to 7 sp. When even 7 sp is too wide the title wraps (a readable
// 10 sp, up to three lines) and the bar grows with it. The bar never needs more than three times its usual height.
void fitTitle(){
CharSequence text=title.getText();
int room=title.getWidth()-title.getPaddingLeft()-title.getPaddingRight();

if(room<=0||text==null||text.length()==0){
return;
}

android.text.TextPaint paint=new android.text.TextPaint(title.getPaint());
float scaled=activity.getResources().getDisplayMetrics().scaledDensity;
float fit=0f;

for(float sp=TITLE_MAX_SP;sp>=TITLE_MIN_SP-0.01f;sp-=0.5f){
paint.setTextSize(sp*scaled);

if(paint.measureText(text,0,text.length())<=room){
fit=sp;
break;
}
}

if(fit>0f){
title.setSingleLine(true);
title.setEllipsize(TextUtils.TruncateAt.END);
title.setTextSize(fit);
}else{
title.setSingleLine(false);
title.setMaxLines(3);
title.setEllipsize(TextUtils.TruncateAt.END);
title.setTextSize(TITLE_WRAP_SP);
}
}

// The delete square: a small red window; each choice shows its icons (the record and / or the screenshot).
// The usual question follows after a choice, unless it is turned off in Extra App Settings > Last Activity History.
void chooseDelete(){
if(selected.isEmpty()){
Toast.makeText(activity,"Select records first: long press a card, or use the select all square",Toast.LENGTH_SHORT).show();
return;
}

int n=selected.size();
String s=n==1?"":"s";

LinearLayout[] body=new LinearLayout[1];
final Dialog ask=redDialog("Delete "+n+" selected",body);

body[0].addView(deleteChoice(ask,new int[]{R.drawable.ic_la_record,R.drawable.ic_la_screenshot},
"Delete the record"+s+" and the screenshot"+s,
"Nothing of "+(n==1?"it":"them")+" stays",true));

body[0].addView(deleteChoice(ask,new int[]{R.drawable.ic_la_screenshot},
"Delete only the screenshot"+s,
"The record"+s+" stay"+(n==1?"s":"")+" in the list",false));

showRed(ask);
}

// The red delete windows (the choice and the question after it) share one look: a red gradient title bar with a trash icon,
// the title and a close square, a red 2 dp border and rounded corners. The caller fills body[0], then calls showRed.
private Dialog redDialog(String title,LinearLayout[] body){
final Dialog d=new Dialog(activity);
d.requestWindowFeature(Window.FEATURE_NO_TITLE);

LinearLayout panel=new LinearLayout(activity);
panel.setOrientation(LinearLayout.VERTICAL);

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_PANEL);
background.setCornerRadius(14*density);
background.setStroke(Math.round(2*density),0xFF9E1B2C);
panel.setBackground(background);
panel.setPadding(dp(3),dp(3),dp(3),dp(3));

LinearLayout titleBar=new LinearLayout(activity);
titleBar.setOrientation(LinearLayout.HORIZONTAL);
titleBar.setGravity(Gravity.CENTER_VERTICAL);
titleBar.setPadding(dp(10),0,dp(3),0);

GradientDrawable titleBackground=new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF5C0F1A,0xFF9E1B2C,0xFFE0485A});
float corner=11*density;
titleBackground.setCornerRadii(new float[]{corner,corner,corner,corner,0f,0f,0f,0f});
titleBar.setBackground(titleBackground);

ImageView titleIcon=new ImageView(activity);
titleIcon.setImageResource(R.drawable.ic_clip_trash);
titleIcon.setColorFilter(0xFFFFFFFF);
LinearLayout.LayoutParams titleIconParams=new LinearLayout.LayoutParams(dp(16),dp(16));
titleIconParams.rightMargin=dp(6);
titleBar.addView(titleIcon,titleIconParams);

TextView titleText=new TextView(activity);
titleText.setText(title);
titleText.setTextColor(0xFFFFFFFF);
titleText.setTextSize(12.5f);
titleText.setTypeface(Typeface.DEFAULT_BOLD);
titleText.setSingleLine(true);
titleText.setEllipsize(TextUtils.TruncateAt.END);
titleText.setShadowLayer(2f,0f,1f,0x66000000);
titleText.setPadding(0,dp(3),0,dp(3));
titleBar.addView(titleText,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

ImageView closeButton=squareButton(activity,R.drawable.ic_la_close,"Cancel",0x44000000,density);
closeButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
d.dismiss();
}
});
titleBar.addView(closeButton,squareParams(density,0));

titleBar.setMinimumHeight(Math.round(TITLE_BAR_DP*density));
panel.addView(titleBar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

body[0]=new LinearLayout(activity);
body[0].setOrientation(LinearLayout.VERTICAL);
body[0].setPadding(dp(8),dp(8),dp(8),dp(8));
panel.addView(body[0],new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

d.setContentView(panel);
d.setCanceledOnTouchOutside(true);

Window window=d.getWindow();

if(window!=null){
window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

WindowManager.LayoutParams params=window.getAttributes();
params.dimAmount=0.65f;
window.setAttributes(params);
}

return d;
}

private void showRed(Dialog d){
track(d);
d.show();

Window window=d.getWindow();

if(window!=null){
DisplayMetrics metrics=activity.getResources().getDisplayMetrics();
int width=Math.min(Math.round(metrics.widthPixels*0.9f),Math.round(400*density));
window.setLayout(width,ViewGroup.LayoutParams.WRAP_CONTENT);
}
}

// One choice of the delete window: its icons on the left, then the text and a small hint under it
private View deleteChoice(final Dialog ask,int[] icons,String label,String hint,final boolean records){
LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(dp(10),dp(10),dp(10),dp(10));
row.setClickable(true);

GradientDrawable fill=new GradientDrawable();
fill.setColor(COLOR_CARD);
fill.setCornerRadius(8*density);
row.setBackground(new android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x4418C8D0),fill,null));

LinearLayout.LayoutParams rowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
rowParams.topMargin=records?0:dp(6);
row.setLayoutParams(rowParams);

// The icons box has the room of two icons, so the texts of both choices start at the same place
LinearLayout iconBox=new LinearLayout(activity);
iconBox.setOrientation(LinearLayout.HORIZONTAL);
iconBox.setGravity(Gravity.CENTER_VERTICAL);

for(int i=0;i<icons.length;i++){
ImageView icon=new ImageView(activity);
icon.setImageResource(icons[i]);
icon.setColorFilter(COLOR_DANGER);
icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);

LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(26),dp(26));
iconParams.rightMargin=dp(4);
iconBox.addView(icon,iconParams);
}

row.addView(iconBox,new LinearLayout.LayoutParams(dp(62),ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout texts=new LinearLayout(activity);
texts.setOrientation(LinearLayout.VERTICAL);

TextView labelView=new TextView(activity);
labelView.setText(label);
labelView.setTextColor(COLOR_TEXT);
labelView.setTextSize(13.5f);
labelView.setTypeface(Typeface.DEFAULT_BOLD);
texts.addView(labelView);

TextView hintView=new TextView(activity);
hintView.setText(hint);
hintView.setTextColor(COLOR_HINT);
hintView.setTextSize(10.5f);
hintView.setPadding(0,dp(2),0,0);
texts.addView(hintView);

row.addView(texts,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

row.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
ask.dismiss();
confirmDelete(records);
}
});

return row;
}

// ----- Copying -----

// The text of the selected records (newest first, a blank line between them) goes to the clipboard
void copySelected(){
if(selected.isEmpty()){
Toast.makeText(activity,"Select at least one record first",Toast.LENGTH_SHORT).show();
return;
}

final ArrayList<Long> ids=new ArrayList<Long>(selected);
Collections.sort(ids,Collections.reverseOrder());

new Thread(new Runnable(){
@Override
public void run(){
ArrayList<LastActivityDb.Record> records=LastActivityDb.get(activity).byIds(ids);
StringBuilder text=new StringBuilder();

for(int i=0;i<records.size();i++){
if(i>0){
text.append("\n\n");
}

text.append(recordText(records.get(i)));
}

final String all=text.toString();
final int count=records.size();

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
try{
ClipboardManager clipboard=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);
clipboard.setPrimaryClip(ClipData.newPlainText("Last Activity",all));
Toast.makeText(activity,"Text of "+count+(count==1?" record":" records")+" copied",Toast.LENGTH_SHORT).show();
}catch(Throwable t){
AppLog.w("[WARN] [LastActivityViewer] Copy failed: "+t.getClass().getSimpleName()+"...");
Toast.makeText(activity,"Could not copy (too much text? select fewer records)",Toast.LENGTH_LONG).show();
}
}
});
}
},"nbw3-last-activity-copy").start();
}

// ----- Deleting -----

// records=true: the records with their screenshots; records=false: only the screenshots
void confirmDelete(final boolean records){
if(selected.isEmpty()){
Toast.makeText(activity,"Select at least one record first",Toast.LENGTH_SHORT).show();
return;
}

final ArrayList<Long> ids=new ArrayList<Long>(selected);

new Thread(new Runnable(){
@Override
public void run(){
final int shots=LastActivityDb.get(activity).countShots(ids);

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(!dialog.isShowing()){
return;
}

if(!records&&shots==0){
Toast.makeText(activity,"None of the selected records has a screenshot",Toast.LENGTH_SHORT).show();
return;
}

showConfirm(records,ids,shots);
}
});
}
},"nbw3-last-activity-count").start();
}

private void showConfirm(final boolean records,final ArrayList<Long> ids,int shots){
// Turned on in Extra App Settings > Last Activity History: no question, the delete is done at once
if(ExtraSettings.getBool(ExtraSettings.LA_SKIP_DELETE_CONFIRM)){
runDelete(records,ids);
return;
}

int n=ids.size();
String title;
String message;

if(records){
boolean all=total>0&&n>=total;
title=all?"Delete ALL records?":"Delete "+(n==1?"this record?":n+" records?");
message=(all?"All "+n+" records":(n==1?"The record":"The "+n+" selected records"))
+(shots>0?" and "+(shots==1?"its screenshot":(all?"all":"the")+" "+shots+" screenshots"):"")
+" will be deleted for good.";
}else{
title="Delete "+(shots==1?"this screenshot?":shots+" screenshots?");
message="The screenshot"+(shots==1?"":"s")+" of the selected record"+(n==1?"":"s")+" will be deleted for good. The record"+(n==1?" stays":"s stay")+", only the picture"+(shots==1?" goes":"s go")+".";
}

LinearLayout[] body=new LinearLayout[1];
final Dialog confirm=redDialog(title,body);

TextView text=new TextView(activity);
text.setText(message);
text.setTextColor(COLOR_TEXT);
text.setTextSize(13f);
text.setPadding(dp(6),dp(6),dp(6),dp(12));
body[0].addView(text);

LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);

Button cancel=smallButton(activity,"CANCEL",COLOR_HINT,density);
cancel.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirm.dismiss();
}
});
buttons.addView(cancel,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(32)));

Button delete=smallButton(activity,"DELETE",COLOR_DANGER,density);
delete.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirm.dismiss();
runDelete(records,ids);
}
});
LinearLayout.LayoutParams deleteParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(32));
deleteParams.leftMargin=dp(8);
buttons.addView(delete,deleteParams);

body[0].addView(buttons,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

showRed(confirm);
}

private void runDelete(final boolean records,final ArrayList<Long> ids){
new Thread(new Runnable(){
@Override
public void run(){
LastActivityDb db=LastActivityDb.get(activity);
final int done=records?db.deleteRecords(ids):db.deleteShots(ids);
final int count=db.count();

AppLog.w("[INFO] [LastActivityViewer] "+(records?done+" records (with their screenshots)":done+" screenshots")+" deleted by the user...");

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(records){
afterRecordsDeleted(ids,count);
}else{
afterShotsDeleted(ids);
}

Toast.makeText(activity,records?"Deleted "+done+(done==1?" record":" records"):"Deleted "+done+(done==1?" screenshot":" screenshots"),Toast.LENGTH_SHORT).show();
}
});
}
},"nbw3-last-activity-delete").start();
}

private void afterRecordsDeleted(ArrayList<Long> ids,int count){
total=count;
selecting=false;
selected.clear();

// The page is read again: the cards of the next records move up into it (and a page that is gone is left)
updateChrome();
updatePager();
loadCurrentPage(false);
}

private void afterShotsDeleted(ArrayList<Long> ids){
for(int i=0;i<ids.size();i++){
Card card=cards.get(ids.get(i));

if(card!=null){
clearShot(card.record);
replaceCard(card);
}
}

selecting=false;
selected.clear();
refreshAllCards();
updateChrome();
}

private static void clearShot(LastActivityDb.Record r){
r.shotFile=null;
r.shotTimeMs=0L;
r.shotWidth=0;
r.shotHeight=0;
r.shotBytes=0L;
}

// The card of one record is built again (its screenshot is gone); it keeps its place in the list
void replaceCard(Card old){
int index=list.indexOfChild(old.view);

if(index<0){
return;
}

Card fresh=buildCard(old.record);
list.removeViewAt(index);
list.addView(fresh.view,index);
cards.put(Long.valueOf(old.record.id),fresh);
}

// ----- The per-day screenshot limit line of a record -----

private void addLimitLine(LinearLayout card,final LastActivityDb.Record r){
final FitLine view=new FitLine(activity,10f,5f);
view.setTextColor(COLOR_LIMIT_TEXT);
view.setPadding(dp(6),dp(4),dp(6),dp(4));

GradientDrawable strip=new GradientDrawable();
strip.setColor(COLOR_LIMIT_BG);
strip.setCornerRadius(4*density);
view.setBackground(strip);
if(r.limitN<=0){
usedLines.put(view,r);
}
view.setText(limitLineText(view,r));
listenToLimitLinks(view,r);
LinearLayout.LayoutParams stripParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
stripParams.topMargin=dp(8);
card.addView(view,stripParams);
}

private CharSequence limitLineText(final FitLine view,final LastActivityDb.Record r){
final boolean under=r.limitN<=0;
String head;

if(under){
// Which screenshot of that day (or since the last Reset) this one is; the limit is today's, or the permanent one for past days
long day=LastActivityFilters.startOfDay(r.timeMs);
long since=LastActivityFilters.countSince(activity,r.fgPackage,r.timeMs);
int used=LastActivityDb.get(activity).countShotsBetween(r.fgPackage,since,r.timeMs);
int limit=day==LastActivityFilters.startOfDay(System.currentTimeMillis())
?LastActivityFilters.todayLimit(activity,r.fgPackage):LastActivityFilters.perDay(activity,r.fgPackage);
head="Per-day Screenshot limit @ "+used+"/"+(limit<0?"\u221E":String.valueOf(limit))+": ";
}else{
head="Per-day Screenshot Limit "+limitWord(r.limitAct)+" ("+r.limitN+"): ";
}

SpannableString text=new SpannableString(head+"Reset / Increase / Decrease");
if(under){
text.setSpan(new android.text.style.ForegroundColorSpan(COLOR_LIMIT_USED),0,head.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}

String[] names=new String[]{"Reset","Increase","Decrease"};
int from=head.length();

for(int i=0;i<names.length;i++){
final int which=i;
int start=text.toString().indexOf(names[i],from);
int end=start+names[i].length();

text.setSpan(new android.text.style.ClickableSpan(){
@Override
public void onClick(View widget){
if(!selecting){
limitAction(view,r,which,false);
}
}

@Override
public void updateDrawState(android.text.TextPaint ds){
ds.setColor(COLOR_LIMIT_LINK);
ds.setUnderlineText(true);
}
},start,end,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

from=end;
}

return text;
}

// which: 0 Reset, 1 Increase, 2 Decrease. A tap changes the limit until midnight, a 2 second hold changes the
// per-day number of the app for good (the Additional Filterings box)
private void limitAction(FitLine view,final LastActivityDb.Record r,int which,boolean permanent){
String pkg=r.fgPackage;
final boolean under=r.limitN<=0;
int base=LastActivityFilters.perDay(activity,pkg);

if(which==0){
LastActivityFilters.resetToday(activity,pkg,permanent);
r.limitAct=1;

if(base>0){
r.limitN=base;
}

if(permanent){
limitToast("Today's screenshot count restarted"+(base>0?" ("+base+" per day)":""));
}else{
limitToast(base>0?"Limit reset to "+base+" per day":"Temporary limit removed");
}
}else{
int current=permanent?base:LastActivityFilters.todayLimit(activity,pkg);

if(current<1){
limitToast(current==0?"No screenshots are allowed for this app (0 per day)":"This app has no per-day limit");
return;
}

int next=which==1?Math.min(current+1,LastActivityFilters.MAX_PER_DAY):current-1;

if(next<1){
limitToast("1 per day is the lowest");
return;
}

if(permanent){
LastActivityFilters.set(activity,pkg,LastActivityFilters.isRecorded(activity,pkg),next);
limitToast("Per-day limit permanently set to "+next);
}else{
LastActivityFilters.setTodayLimit(activity,pkg,next);
limitToast("Limit is "+next+" until midnight");
}

r.limitN=next;
r.limitAct=which==1?2:3;
}

if(under){
// Nothing was reached for this record: keep it that way and only redraw the counts
r.limitN=0;
r.limitAct=0;

for(java.util.Map.Entry<FitLine,LastActivityDb.Record> e:usedLines.entrySet()){
e.getKey().setText(limitLineText(e.getKey(),e.getValue()));
}
return;
}

view.setText(limitLineText(view,r));

final long id=r.id;
final int n=r.limitN;
final int act=r.limitAct;

new Thread(new Runnable(){
@Override
public void run(){
LastActivityDb.get(activity).setLimit(id,n,act);
}
}).start();
}

private Toast limitMessage;

private void limitToast(String text){
if(limitMessage!=null){
limitMessage.cancel();
}

limitMessage=Toast.makeText(activity,text,Toast.LENGTH_SHORT);
limitMessage.show();
}

/** Tap or 2 second hold on one of the links. Touches beside the links go to the card as before. */
private void listenToLimitLinks(final FitLine view,final LastActivityDb.Record r){
view.setOnTouchListener(new View.OnTouchListener(){
private int which=-1;
private float downX;
private float downY;
private final Runnable hold=new Runnable(){
@Override
public void run(){
if(which>=0&&!selecting&&view.getWindowToken()!=null){
view.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
limitAction(view,r,which,true);
}
which=-1;
}
};

@Override
public boolean onTouch(View v,android.view.MotionEvent e){
int action=e.getActionMasked();

if(action==android.view.MotionEvent.ACTION_DOWN){
view.removeCallbacks(hold);
which=selecting?-1:limitLinkAt(view,e.getX(),e.getY());

if(which<0){
return false;
}

downX=e.getX();
downY=e.getY();
view.postDelayed(hold,2000);
return true;
}

if(which>=0){
float slop=12*density;

if(action==android.view.MotionEvent.ACTION_UP){
view.removeCallbacks(hold);
limitAction(view,r,which,false);
which=-1;
}else if(action==android.view.MotionEvent.ACTION_CANCEL||Math.abs(e.getX()-downX)>slop||Math.abs(e.getY()-downY)>slop){
view.removeCallbacks(hold);
which=-1;
}
}

return true;
}
});
}

/** 0 Reset, 1 Increase, 2 Decrease, or -1 when the point is not on a link. */
private int limitLinkAt(FitLine view,float x,float y){
if(!(view.getText() instanceof Spanned)){
return -1;
}

int at=view.getOffsetForPosition(x,y);

for(int i=0;i<3;i++){
int[] span=limitLinkSpan(view,i);

if(span!=null&&at>=span[0]&&at<span[1]){
return i;
}
}

return -1;
}

// ----- One card -----

Card buildCard(final LastActivityDb.Record r){
final Card result=new Card();
result.record=r;

LinearLayout card=new LinearLayout(activity);
card.setOrientation(LinearLayout.VERTICAL);
card.setPadding(dp(10),dp(8),dp(10),dp(10));

GradientDrawable bg=new GradientDrawable();
bg.setColor(COLOR_CARD);
bg.setCornerRadius(10*density);
bg.setStroke(dp(1),COLOR_BORDER);
card.setBackground(bg);

LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
cardParams.topMargin=dp(6);
card.setLayoutParams(cardParams);

result.view=card;
result.background=bg;

// Title row: [box] Activity Record #n .... reason
LinearLayout titleRow=new LinearLayout(activity);
titleRow.setOrientation(LinearLayout.HORIZONTAL);
titleRow.setGravity(Gravity.CENTER_VERTICAL);

CheckBox check=new CheckBox(activity);
check.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
check.setClickable(false);
check.setFocusable(false);
check.setVisibility(View.GONE);
LinearLayout.LayoutParams checkParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
checkParams.rightMargin=dp(4);
titleRow.addView(check,checkParams);
result.check=check;

titleRow.addView(line(activity,"Activity Record #"+r.id,13f,COLOR_ACCENT,true),new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

int reasonColor=LastActivityDb.REASON_ACTIVE.equals(r.reason)||LastActivityDb.REASON_SWITCH.equals(r.reason)?COLOR_GREEN:(LastActivityDb.REASON_SCREEN_OFF.equals(r.reason)?COLOR_AMBER:(LastActivityDb.REASON_NOTIFICATION.equals(r.reason)?COLOR_ACCENT:COLOR_BLUE));
titleRow.addView(line(activity,reasonText(r.reason),10f,reasonColor,true));

card.addView(titleRow);

TextView date=line(activity,formatDate(r.timeMs),12f,COLOR_TEXT,false);
date.setPadding(0,dp(2),0,dp(4));
card.addView(date);

// Foreground app
String fgName=r.fgLabel!=null?r.fgLabel:(r.fgPackage!=null?r.fgPackage:"Unknown app");
String fgPkg=r.fgPackage!=null?r.fgPackage:"?";

TextView fg=line(activity,fgName+" / "+fgPkg+" ",11f,COLOR_TEXT,false);
fg.append(coloredText("[Foreground]",COLOR_GREEN));
card.addView(fg);

// Other apps
if(r.others!=null&&r.others.length()>0){
String[] rows=r.others.split("\n");

for(int i=0;i<rows.length;i++){
String[] f=rows[i].split("\t",-1);
String name=f.length>1&&f[1].length()>0?f[1]:f[0];

TextView other=line(activity,name+" / "+f[0],11f,COLOR_HINT,false);

if(f.length>2&&f[2].equals("v")){
other.append(" ");
other.append(coloredText("[Visible]",COLOR_ACCENT));
}

card.addView(other);
}
}else{
card.addView(line(activity,"No other apps seen.",11f,COLOR_HINT,false));
}

// Used since the previous record
if(r.used!=null&&r.used.length()>0){
StringBuilder used=new StringBuilder("Used since the last record: ");
String[] rows=r.used.split("\n");

for(int i=0;i<rows.length;i++){
String[] f=rows[i].split("\t",-1);

if(f.length<3){
continue;
}

if(i>0){
used.append(", ");
}

long seconds=0L;

try{
seconds=Long.parseLong(f[2]);
}catch(Exception ignored){
}

used.append(f[1].length()>0?f[1]:f[0]).append(' ').append(formatSeconds(seconds));
}

TextView usedView=line(activity,used.toString(),10f,COLOR_HINT,false);
usedView.setPadding(0,dp(4),0,0);
card.addView(usedView);
}

// Screenshot
final ImageView thumb;

if(r.shotFile!=null){
File file=LastActivityDb.shotFile(activity,r.shotFile);

TextView shotTitle=line(activity,"Screenshot (Time taken "+formatTime(r.shotTimeMs)+")",11f,COLOR_TEXT,true);
shotTitle.setPadding(0,dp(8),0,dp(4));
card.addView(shotTitle);

LinearLayout shotRow=new LinearLayout(activity);
shotRow.setOrientation(LinearLayout.HORIZONTAL);

thumb=new ImageView(activity);
thumb.setAdjustViewBounds(true);
thumb.setScaleType(ImageView.ScaleType.FIT_START);
thumb.setMaxHeight(dp(170));
thumb.setBackgroundColor(0xFF000000);
shotRow.addView(thumb,new LinearLayout.LayoutParams(dp(80),ViewGroup.LayoutParams.WRAP_CONTENT));

String size=String.format(Locale.US,"%.1f KB",r.shotBytes/1024.0);
TextView info=line(activity,r.shotWidth+" × "+r.shotHeight+" / "+size+"\nTap the picture to see all of it",10f,COLOR_HINT,false);
info.setPadding(dp(10),0,0,0);
shotRow.addView(info,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

card.addView(shotRow);

if(file.exists()){
loadThumb(activity,dialog,thumb,file,dp(80));
}else{
info.setText(r.shotWidth+" × "+r.shotHeight+" / "+size+"\nThe file is gone");
}
}else{
thumb=null;
}

// The per-day screenshot limit of the app was reached when this record was made: a warning line with links
if((r.limitN>0||r.shotFile!=null)&&r.fgPackage!=null){
addLimitLine(card,r);
}

// A tap on the card (or its picture) selects it while selecting; a long press starts a selection
card.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(selecting){
toggle(r.id);
}
}
});

View.OnLongClickListener startSelection=new View.OnLongClickListener(){
@Override
public boolean onLongClick(View v){
if(!selecting){
startSelecting(r.id);
}else{
toggle(r.id);
}

return true;
}
};

card.setOnLongClickListener(startSelection);

if(thumb!=null){
thumb.setOnLongClickListener(startSelection);
thumb.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(selecting){
toggle(r.id);
return;
}

if(r.shotFile==null||!LastActivityDb.shotFile(activity,r.shotFile).exists()){
return;
}

showFull(activity,r,new ShotDeletedListener(){
@Override
public void onDeleted(LastActivityDb.Record deleted){
// The screenshot was deleted in the big picture: the card is built again without it
Card current=cards.get(Long.valueOf(deleted.id));

if(current!=null){
clearShot(current.record);
replaceCard(current);
}
}
});
}
});
}

refreshCard(result);
return result;
}
}

private static String limitWord(int act){
if(act==1){
return "Reset";
}

if(act==2){
return "Increased";
}

if(act==3){
return "Decreased";
}

return "Reached";
}

/** A one-line text whose size shrinks (down to minSp) until all of it fits the width, so it never wraps. */
private static final class FitLine extends TextView{
private final float maxPx;
private final float minPx;

FitLine(Context context,float maxSp,float minSp){
super(context);
float scale=context.getResources().getDisplayMetrics().scaledDensity;
maxPx=maxSp*scale;
minPx=minSp*scale;
setSingleLine(true);
setEllipsize(null);
setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,maxPx);
}

@Override
protected void onMeasure(int widthSpec,int heightSpec){
int available=View.MeasureSpec.getSize(widthSpec)-getPaddingLeft()-getPaddingRight();
CharSequence text=getText();

if(available>0&&text!=null&&text.length()>0){
Paint paint=new Paint(getPaint());
paint.setTypeface(getPaint().getTypeface());
float size=maxPx;
paint.setTextSize(size);

while(size>minPx&&paint.measureText(text,0,text.length())>available){
size-=0.5f;
paint.setTextSize(size);
}

if(Math.abs(getTextSize()-size)>0.01f){
setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,size);
}
}

super.onMeasure(widthSpec,heightSpec);
}
}

private static TextView line(Activity activity,String text,float sp,int color,boolean bold){
TextView t=new TextView(activity);
t.setText(text);
t.setTextSize(sp);
t.setTextColor(color);

if(bold){
t.setTypeface(Typeface.DEFAULT_BOLD);
}

return t;
}

/** The text of one record as plain text: what its card shows (without the picture). */
private static String recordText(LastActivityDb.Record r){
StringBuilder b=new StringBuilder();

b.append("Activity Record #").append(r.id).append(" (").append(reasonText(r.reason)).append(")\n");
b.append(formatDate(r.timeMs)).append('\n');

String fgName=r.fgLabel!=null?r.fgLabel:(r.fgPackage!=null?r.fgPackage:"Unknown app");
String fgPkg=r.fgPackage!=null?r.fgPackage:"?";
b.append(fgName).append(" / ").append(fgPkg).append(" [Foreground]");

if(r.others!=null&&r.others.length()>0){
String[] rows=r.others.split("\n");

for(int i=0;i<rows.length;i++){
String[] f=rows[i].split("\t",-1);
String name=f.length>1&&f[1].length()>0?f[1]:f[0];

b.append('\n').append(name).append(" / ").append(f[0]);

if(f.length>2&&f[2].equals("v")){
b.append(" [Visible]");
}
}
}else{
b.append("\nNo other apps seen.");
}

if(r.used!=null&&r.used.length()>0){
StringBuilder used=new StringBuilder();
String[] rows=r.used.split("\n");

for(int i=0;i<rows.length;i++){
String[] f=rows[i].split("\t",-1);

if(f.length<3){
continue;
}

if(used.length()>0){
used.append(", ");
}

long seconds=0L;

try{
seconds=Long.parseLong(f[2]);
}catch(Exception ignored){
}

used.append(f[1].length()>0?f[1]:f[0]).append(' ').append(formatSeconds(seconds));
}

if(used.length()>0){
b.append("\nUsed since the last record: ").append(used);
}
}

if(r.shotFile!=null){
b.append("\nScreenshot (Time taken ").append(formatTime(r.shotTimeMs)).append(")");
b.append("\n").append(r.shotWidth).append(" × ").append(r.shotHeight).append(" / ")
.append(String.format(Locale.US,"%.1f KB",r.shotBytes/1024.0));
}

if(r.limitN>0&&r.fgPackage!=null){
b.append("\nPer-day Screenshot Limit ").append(limitWord(r.limitAct)).append(" (").append(r.limitN).append("): Reset / Increase / Decrease");
}

return b.toString();
}

private static String reasonText(String reason){
if(LastActivityDb.REASON_ACTIVE.equals(reason)){
return "ACTIVE USE";
}

if(LastActivityDb.REASON_SWITCH.equals(reason)){
return "APP SWITCH";
}

if(LastActivityDb.REASON_SCREEN_OFF.equals(reason)){
return "SCREEN OFF";
}

if(LastActivityDb.REASON_NOTIFICATION.equals(reason)){
return "NOTIFICATION";
}

return "PAUSE";
}

private static android.text.SpannableString coloredText(String text,int color){
android.text.SpannableString s=new android.text.SpannableString(text);
s.setSpan(new android.text.style.ForegroundColorSpan(color),0,text.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
return s;
}

// Decodes a small version of the picture on the thumbnail thread
private static void loadThumb(final Activity activity,final Dialog dialog,final ImageView view,final File file,final int targetWidthPx){
THUMBS.execute(new Runnable(){
@Override
public void run(){
Bitmap bitmap=null;

try{
BitmapFactory.Options bounds=new BitmapFactory.Options();
bounds.inJustDecodeBounds=true;
BitmapFactory.decodeFile(file.getAbsolutePath(),bounds);

int sample=1;

while(bounds.outWidth/(sample*2)>=targetWidthPx*2){
sample*=2;
}

BitmapFactory.Options options=new BitmapFactory.Options();
options.inSampleSize=sample;
bitmap=BitmapFactory.decodeFile(file.getAbsolutePath(),options);
}catch(Throwable ignored){
}

final Bitmap result=bitmap;

if(result!=null){
activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(dialog.isShowing()){
view.setImageBitmap(result);
}
}
});
}
}
});
}

// ===================== The whole screenshot =====================

/** Told which record lost its screenshot in the big picture (not always the one that was opened). */
private interface ShotDeletedListener{
void onDeleted(LastActivityDb.Record record);
}

private static void showFull(final Activity activity,final LastActivityDb.Record first,final ShotDeletedListener onShotDeleted){
final File firstFile=LastActivityDb.shotFile(activity,first.shotFile);

if(!firstFile.exists()){
Toast.makeText(activity,"The file is gone",Toast.LENGTH_SHORT).show();
return;
}

final float density=activity.getResources().getDisplayMetrics().density;
final Dialog full=new Dialog(activity,android.R.style.Theme_Black_NoTitleBar_Fullscreen);

// The screenshot on show: the buttons and the links always use the current one
final LastActivityDb.Record[] cur=new LastActivityDb.Record[]{first};
final File[] curFile=new File[]{firstFile};
final boolean[] busy=new boolean[]{false};
// Set when the person agreed to go on to the next screenshot after a delete: it then stays on until the viewer closes
final boolean[] keepGoing=new boolean[]{false};

LinearLayout root=new LinearLayout(activity);
root.setOrientation(LinearLayout.VERTICAL);
root.setBackgroundColor(0xFF000000);

final ImageView image=new ImageView(activity);
image.setScaleType(ImageView.ScaleType.FIT_CENTER);

try{
image.setImageBitmap(BitmapFactory.decodeFile(firstFile.getAbsolutePath()));
}catch(Throwable t){
AppLog.w("[WARN] [LastActivityViewer] Could not show the screenshot: "+t.getClass().getSimpleName()+"...");
}

// The frame clips the zoomed picture, so it never draws over the caption and the links under it
final FrameLayout imageFrame=new FrameLayout(activity);
imageFrame.addView(image,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

// Previous / next show for a moment, the close button stays
final ShotIcon previousIcon=new ShotIcon(activity,ShotIcon.LEFT);
final ShotIcon nextIcon=new ShotIcon(activity,ShotIcon.RIGHT);
ShotIcon closeIcon=new ShotIcon(activity,ShotIcon.CLOSE);

int arrowSize=Math.round(52*density);
int gap=Math.round(12*density);
FrameLayout.LayoutParams leftParams=new FrameLayout.LayoutParams(arrowSize,arrowSize,Gravity.LEFT|Gravity.CENTER_VERTICAL);
leftParams.leftMargin=gap;
FrameLayout.LayoutParams rightParams=new FrameLayout.LayoutParams(arrowSize,arrowSize,Gravity.RIGHT|Gravity.CENTER_VERTICAL);
rightParams.rightMargin=gap;
int closeSize=Math.round(40*density);
FrameLayout.LayoutParams closeParams=new FrameLayout.LayoutParams(closeSize,closeSize,Gravity.TOP|Gravity.RIGHT);
closeParams.topMargin=gap;
closeParams.rightMargin=gap;

imageFrame.addView(previousIcon,leftParams);
imageFrame.addView(nextIcon,rightParams);
imageFrame.addView(closeIcon,closeParams);
closeIcon.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
flash(v);
full.dismiss();
}
});

root.addView(imageFrame,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

final TextView caption=line(activity,captionText(first),10f,COLOR_HINT,false);
caption.setGravity(Gravity.CENTER);
caption.setPadding(Math.round(8*density),Math.round(6*density),Math.round(8*density),Math.round(2*density));
root.addView(caption);

LinearLayout links=new LinearLayout(activity);
links.setOrientation(LinearLayout.VERTICAL);
links.setGravity(Gravity.CENTER_HORIZONTAL);
links.setPadding(0,Math.round(4*density),0,Math.round(10*density));

LinearLayout firstRow=new LinearLayout(activity);
firstRow.setOrientation(LinearLayout.HORIZONTAL);
firstRow.setGravity(Gravity.CENTER);

TextView save=link(activity,"SAVE TO GALLERY",density);
TextView export=link(activity,"EXPORT AS FILE",density);
TextView delete=link(activity,"DELETE SCREENSHOT",density);

firstRow.addView(save);
firstRow.addView(export);
firstRow.addView(delete);
links.addView(firstRow);
root.addView(links);

full.setContentView(root);

Window fullWindow=full.getWindow();

if(fullWindow!=null){
WindowManager.LayoutParams fullParams=fullWindow.getAttributes();
fullParams.alpha=opacity();
fullWindow.setAttributes(fullParams);
}

// Pinch to zoom from 100% up to 200%, drag to move the zoomed picture
final float[] zoom=new float[]{1f,0f,0f};
final boolean[] pinched=new boolean[]{false};

// Goes to the previous (older=false) or next (older=true) screenshot of any app, in the order of the list
final class Stepper{
void go(boolean older){
go(older,false);
}

// afterDelete: look the other way too when nothing is left in this direction, and close when nothing is left at all
void go(final boolean older,final boolean afterDelete){
if(busy[0]){
return;
}

busy[0]=true;
final long fromId=cur[0].id;

new Thread(new Runnable(){
@Override
public void run(){
LastActivityDb.Record found=null;
File foundFile=null;
Bitmap bitmap=null;
boolean[] ways=afterDelete?new boolean[]{older,!older}:new boolean[]{older};

for(int way=0;way<ways.length&&found==null;way++){
long id=fromId;

for(int i=0;i<30&&found==null;i++){
LastActivityDb.Record n=LastActivityDb.get(activity).shotNeighbour(id,ways[way]);

if(n==null){
break;
}

id=n.id;
File f=LastActivityDb.shotFile(activity,n.shotFile);

if(f.exists()){
try{
bitmap=BitmapFactory.decodeFile(f.getAbsolutePath());
}catch(Throwable ignored){
}

if(bitmap!=null){
found=n;
foundFile=f;
}
}
}
}

final LastActivityDb.Record shown=found;
final File shownFile=foundFile;
final Bitmap shownBitmap=bitmap;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
busy[0]=false;

if(!full.isShowing()){
return;
}

if(shown==null&&afterDelete){
Toast.makeText(activity,"No more screenshots",Toast.LENGTH_SHORT).show();
full.dismiss();
return;
}

if(shown==null){
Toast.makeText(activity,older?"No older screenshot":"No newer screenshot",Toast.LENGTH_SHORT).show();
}else{
cur[0]=shown;
curFile[0]=shownFile;
image.setImageBitmap(shownBitmap);
zoom[0]=1f;
zoom[1]=0f;
zoom[2]=0f;
applyZoom(image,zoom);
caption.setText(captionText(shown));
}

flashIcon(previousIcon);
flashIcon(nextIcon);
}
});
}
},"nbw3-last-activity-step").start();
}
}
final Stepper stepper=new Stepper();

final ScaleGestureDetector scaleDetector=new ScaleGestureDetector(activity,new ScaleGestureDetector.SimpleOnScaleGestureListener(){
@Override
public boolean onScaleBegin(ScaleGestureDetector detector){
pinched[0]=true;
return true;
}

@Override
public boolean onScale(ScaleGestureDetector detector){
zoom[0]=Math.max(1f,Math.min(2f,zoom[0]*detector.getScaleFactor()));
applyZoom(image,zoom);
return true;
}
});

final GestureDetector tapDetector=new GestureDetector(activity,new GestureDetector.SimpleOnGestureListener(){
@Override
public boolean onDown(MotionEvent e){
return true;
}

@Override
public boolean onScroll(MotionEvent e1,MotionEvent e2,float distanceX,float distanceY){
if(zoom[0]>1f&&!scaleDetector.isInProgress()){
zoom[1]-=distanceX;
zoom[2]-=distanceY;
applyZoom(image,zoom);
}

return true;
}

// A swipe to the left shows the next screenshot, a swipe to the right the previous one (not while zoomed in)
@Override
public boolean onFling(MotionEvent e1,MotionEvent e2,float velocityX,float velocityY){
if(e1==null||e2==null||pinched[0]||zoom[0]>1.02f){
return false;
}

float dx=e2.getX()-e1.getX();
float dy=e2.getY()-e1.getY();

if(Math.abs(dx)<60*density||Math.abs(dx)<Math.abs(dy)*1.5f||Math.abs(velocityX)<600f){
return false;
}

if(dx<0){
nextIcon.flash();
stepper.go(true);
}else{
previousIcon.flash();
stepper.go(false);
}

return true;
}

// The left and right middle of the picture go to the previous and next screenshot, anywhere else closes
@Override
public boolean onSingleTapUp(MotionEvent e){
if(pinched[0]){
return true;
}

float w=imageFrame.getWidth();
float h=imageFrame.getHeight();
boolean middle=e.getY()>=h*0.40f&&e.getY()<=h*0.66f;

if(middle&&e.getX()<w*0.38f){
previousIcon.flash();
stepper.go(false);
}else if(middle&&e.getX()>w*0.62f){
nextIcon.flash();
stepper.go(true);
}else{
full.dismiss();
}

return true;
}
});

imageFrame.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,MotionEvent event){
if(event.getActionMasked()==MotionEvent.ACTION_DOWN){
pinched[0]=false;
}

scaleDetector.onTouchEvent(event);
tapDetector.onTouchEvent(event);
return true;
}
});

save.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
flash(v);
saveToGallery(activity,curFile[0],cur[0]);
}
});

export.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
flash(v);
startExport(activity,curFile[0],cur[0]);
}
});

delete.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
flash(v);
final LastActivityDb.Record target=cur[0];

AlertDialog shotQuestion=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete this screenshot?")
.setMessage("The screenshot of record #"+target.id+" will be deleted for good. The record stays, only the picture goes.")
.setPositiveButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
new Thread(new Runnable(){
@Override
public void run(){
ArrayList<Long> ids=new ArrayList<Long>();
ids.add(Long.valueOf(target.id));
LastActivityDb.get(activity).deleteShots(ids);
AppLog.w("[INFO] [LastActivityViewer] Screenshot of record #"+target.id+" deleted by the user...");

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(onShotDeleted!=null){
onShotDeleted.onDeleted(target);
}

Toast.makeText(activity,"Screenshot deleted",Toast.LENGTH_SHORT).show();

if(keepGoing[0]){
stepper.go(true,true);
return;
}

if(nextAfterDeleteDeclined){
full.dismiss();
return;
}

AlertDialog nextQuestion=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Go to the next screenshot?")
.setMessage("The viewer stays open and shows the next screenshot. This stays on after every delete, until you close the viewer.")
.setPositiveButton("YES",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
keepGoing[0]=true;
stepper.go(true,true);
}
})
.setNegativeButton("NO",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
nextAfterDeleteDeclined=true;
full.dismiss();
}
})
.setOnCancelListener(new DialogInterface.OnCancelListener(){
@Override
public void onCancel(DialogInterface d){
nextAfterDeleteDeclined=true;
full.dismiss();
}
})
.create();

track(nextQuestion);
nextQuestion.show();
}
});
}
},"nbw3-last-activity-delete-shot").start();
}
})
.setNegativeButton("Cancel",null)
.create();

track(shotQuestion);
shotQuestion.show();
}
});

track(full);
full.show();
flashIcon(previousIcon);
flashIcon(nextIcon);
}

private static String captionText(LastActivityDb.Record r){
return "Record #"+r.id+" / "+formatDate(r.shotTimeMs)+" / "+r.shotWidth+" × "+r.shotHeight+" / "
+String.format(Locale.US,"%.1f KB",r.shotBytes/1024.0);
}

private static final int FLASH_COLOR=0xCCFFC107;// amber

/** A tapped button or link: an amber wash over it that fades out in 250 ms. */
static void flash(View v){
if(v==null){
return;
}

if(v instanceof ShotIcon){
((ShotIcon)v).flash();
return;
}

flashRect(v,0,0,v.getWidth(),v.getHeight());
}

private static void flashRect(final View v,int left,int top,int right,int bottom){
if(right-left<=0||bottom-top<=0){
return;
}

try{
final android.graphics.drawable.GradientDrawable wash=new android.graphics.drawable.GradientDrawable();
wash.setColor(FLASH_COLOR);
wash.setCornerRadius(4*v.getResources().getDisplayMetrics().density);
wash.setBounds(left,top,right,bottom);
v.getOverlay().add(wash);

android.animation.ValueAnimator fade=android.animation.ValueAnimator.ofInt(255,0);
fade.setDuration(250);
fade.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener(){
@Override
public void onAnimationUpdate(android.animation.ValueAnimator a){
wash.setAlpha(((Integer)a.getAnimatedValue()).intValue());
v.invalidate();
}
});
fade.addListener(new android.animation.AnimatorListenerAdapter(){
@Override
public void onAnimationEnd(android.animation.Animator a){
try{
v.getOverlay().remove(wash);
}catch(Throwable ignored){
}
}
});
fade.start();
}catch(Throwable ignored){
}
}

/** The part of the limit line text that holds one of its links, or null. */
private static int[] limitLinkSpan(FitLine view,int which){
String all=view.getText().toString();
String[] names=new String[]{"Reset","Increase","Decrease"};
int from=Math.max(0,all.lastIndexOf("Reset / "));
int start=all.indexOf(names[which],from);

if(start<0){
return null;
}

return new int[]{start,start+names[which].length()};
}

/** Shows an icon at full strength, then fades it out. */
private static void flashIcon(View icon){
icon.animate().cancel();
icon.setAlpha(1f);
icon.animate().alpha(0f).setStartDelay(1500).setDuration(500).start();
}

/** Previous / next triangles and the circled cross of the screenshot viewer. */
private static final class ShotIcon extends View{
static final int LEFT=0;
static final int RIGHT=1;
static final int CLOSE=2;

private final int kind;
private boolean lit=false;
private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
private final Path path=new Path();

ShotIcon(Context context,int kind){
super(context);
this.kind=kind;
}

/** Shows the icon in amber for 250 ms. */
void flash(){
lit=true;
invalidate();

postDelayed(new Runnable(){
@Override
public void run(){
lit=false;
invalidate();
}
},250);
}

@Override
protected void onDraw(Canvas canvas){
float w=getWidth();
float h=getHeight();
int gray=(COLOR_BLUE&0x00FFFFFF)|(kind==CLOSE?0x80000000:0xB3000000);// triangles: link blue, 70% opaque; the small close button the same blue, 50%

if(lit){
gray=0x00FFC107|(kind==CLOSE?0xCC000000:0xFF000000);
}

paint.setStyle(Paint.Style.FILL);
paint.setColor(gray);

if(kind==CLOSE){
// The view keeps a roomy touch area, the circle drawn in it is small
float d=Math.min(w,h)*0.4f;
canvas.drawCircle(w/2f,h/2f,d/2f,paint);
paint.setStyle(Paint.Style.STROKE);
paint.setStrokeCap(Paint.Cap.ROUND);
paint.setStrokeWidth(Math.max(2f,d/8f));
paint.setColor(0xB3FFFFFF);// white, 70% opaque
float a=d*0.17f;
canvas.drawLine(w/2f-a,h/2f-a,w/2f+a,h/2f+a,paint);
canvas.drawLine(w/2f+a,h/2f-a,w/2f-a,h/2f+a,paint);
return;
}

path.reset();

if(kind==LEFT){
path.moveTo(w*0.75f,h*0.12f);
path.lineTo(w*0.75f,h*0.88f);
path.lineTo(w*0.20f,h*0.50f);
}else{
path.moveTo(w*0.25f,h*0.12f);
path.lineTo(w*0.25f,h*0.88f);
path.lineTo(w*0.80f,h*0.50f);
}

path.close();
canvas.drawPath(path,paint);
}
}

// Zoom and move of the screenshot viewer: zoom[0] is the zoom (1 to 2), zoom[1] and zoom[2] the move in pixels.
// The move is kept inside the picture, so its edges never leave the middle of the screen.
private static void applyZoom(ImageView image,float[] zoom){
float viewW=image.getWidth();
float viewH=image.getHeight();
float shownW=viewW;
float shownH=viewH;

android.graphics.drawable.Drawable d=image.getDrawable();

if(d!=null&&d.getIntrinsicWidth()>0&&d.getIntrinsicHeight()>0&&viewW>0f&&viewH>0f){
float fit=Math.min(viewW/d.getIntrinsicWidth(),viewH/d.getIntrinsicHeight());
shownW=d.getIntrinsicWidth()*fit;
shownH=d.getIntrinsicHeight()*fit;
}

float maxX=Math.max(0f,(shownW*zoom[0]-viewW)/2f);
float maxY=Math.max(0f,(shownH*zoom[0]-viewH)/2f);

zoom[1]=Math.max(-maxX,Math.min(maxX,zoom[1]));
zoom[2]=Math.max(-maxY,Math.min(maxY,zoom[2]));

image.setScaleX(zoom[0]);
image.setScaleY(zoom[0]);
image.setTranslationX(zoom[1]);
image.setTranslationY(zoom[2]);
}

private static TextView link(Activity activity,String text,float density){
TextView t=new TextView(activity);
t.setText(text);
t.setTextSize(10f);
t.setTextColor(COLOR_BLUE);
t.setTypeface(Typeface.DEFAULT_BOLD);
t.setPaintFlags(t.getPaintFlags()|Paint.UNDERLINE_TEXT_FLAG);
t.setPadding(Math.round(7*density),Math.round(8*density),Math.round(7*density),Math.round(8*density));
return t;
}

private static String exportName(LastActivityDb.Record r){
return "NBW3_LastActivity_"+new SimpleDateFormat("yyyyMMdd-HHmmss",Locale.US).format(new Date(r.shotTimeMs))+"_rec"+r.id+".webp";
}

// Pictures/NBW3 Last Activity (MediaStore on Android 10 and newer, the folder itself before that)
private static void saveToGallery(final Activity activity,final File file,final LastActivityDb.Record r){
new Thread(new Runnable(){
@Override
public void run(){
String message;

try{
String name=exportName(r);

if(Build.VERSION.SDK_INT>=29){
ContentValues values=new ContentValues();
values.put(MediaStore.Images.Media.DISPLAY_NAME,name);
values.put(MediaStore.Images.Media.MIME_TYPE,"image/webp");
values.put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/NBW3 Last Activity");

Uri uri=activity.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values);

if(uri==null){
throw new java.io.IOException("MediaStore refused the file");
}

copyTo(activity,file,uri);
}else{
File dir=new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),"NBW3 Last Activity");

if(!dir.exists()&&!dir.mkdirs()&&!dir.exists()){
throw new java.io.IOException("Could not create "+dir.getPath());
}

File target=new File(dir,name);
copyTo(activity,file,Uri.fromFile(target));
MediaScannerConnection.scanFile(activity,new String[]{target.getAbsolutePath()},new String[]{"image/webp"},null);
}

message="Saved in Pictures/NBW3 Last Activity";
}catch(Throwable t){
AppLog.w("[ERROR] [LastActivityViewer] Save failed: "+t+"...");
message="Could not save the screenshot";
}

final String shown=message;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
Toast.makeText(activity,shown,Toast.LENGTH_SHORT).show();
}
});
}
},"nbw3-last-activity-save").start();
}

// "Save as" dialog: the answer comes back through MainActivity.onActivityResult -> onExportPicked
private static void startExport(Activity activity,File file,LastActivityDb.Record r){
try{
pendingExport=file;

Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("image/webp");
intent.putExtra(Intent.EXTRA_TITLE,exportName(r));
activity.startActivityForResult(intent,REQUEST_EXPORT_SHOT);
}catch(Throwable t){
pendingExport=null;
AppLog.w("[ERROR] [LastActivityViewer] Export could not start: "+t.getClass().getSimpleName()+"...");
Toast.makeText(activity,"Could not open the save dialog",Toast.LENGTH_SHORT).show();
}
}

/** Called by MainActivity with the place the person picked (null when the dialog was cancelled). */
public static void onExportPicked(final Context context,final Uri uri){
final File file=pendingExport;
pendingExport=null;

if(file==null||uri==null){
return;
}

new Thread(new Runnable(){
@Override
public void run(){
String message;

try{
copyTo(context,file,uri);
message="Screenshot exported";
}catch(Throwable t){
AppLog.w("[ERROR] [LastActivityViewer] Export failed: "+t+"...");
message="Could not export the screenshot";
}

final String shown=message;

if(context instanceof Activity){
((Activity)context).runOnUiThread(new Runnable(){
@Override
public void run(){
Toast.makeText(context,shown,Toast.LENGTH_SHORT).show();
}
});
}
}
},"nbw3-last-activity-export").start();
}

private static void copyTo(Context context,File from,Uri to) throws Exception{
InputStream in=new FileInputStream(from);
OutputStream out=null;

try{
out=context.getContentResolver().openOutputStream(to);

if(out==null){
throw new java.io.IOException("Could not write there");
}

byte[] buffer=new byte[16*1024];
int n;

while((n=in.read(buffer))>=0){
out.write(buffer,0,n);
}

out.flush();
}finally{
try{
in.close();
}catch(Exception ignored){
}

if(out!=null){
try{
out.close();
}catch(Exception ignored){
}
}
}
}
}
