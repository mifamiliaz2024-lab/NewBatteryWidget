package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.InputFilter;
import android.text.SpannableString;
import android.text.method.LinkMovementMethod;
import android.text.style.ClickableSpan;
import android.text.TextPaint;
import android.util.TypedValue;
import android.widget.HorizontalScrollView;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.InputType;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.inputmethod.EditorInfo;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The "Notification History Tool" page.
 *
 * Cards, top to bottom:
 *  1. Service: on/off switch and the Notification access row (GRANT)
 *  2. Display: five compact rectangular control rows (limit + date, app, search + SEARCH + REFRESH, SELECT NONE/PAGE/ALL, DELETE)
 *     and a live selection status line. Selection is tracked by database record id; each card has a bottom-right checkbox.
 *  3. Notification list: light cards floating over a generated, blurred multicolour background
 *     (followed by the pagination card: Previous, Next and a page picker; only shown when there is more than one page)
 *  4. History: size, CLEAR HISTORY and GENERATE REPORT
 *  5. Recording settings: maximum records, pictures switch and the apps popup
 *
 * The first page (10 records unless the Most Recent spinner says otherwise) is loaded automatically when the page opens, and the
 * list is reloaded whenever a filter changes. The Most Recent spinner is the page size, for the list and for search results. All database and file work runs on background threads.
 */
public class NotificationHistoryPage{

public static final int REQUEST_SAVE_REPORT=4203;
public static final int REQUEST_SAVE_BACKUP=4204;

private static final int COLOR_TEXT=0xFFFFFFFF;
private static final int COLOR_SUBTEXT=0xFFD5E2EE;
private static final int COLOR_HINT=0xFF8FA7BA;
private static final int COLOR_DIVIDER=0xFF29465E;
private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_DANGER=0xFFFF8A80;
private static final int COLOR_GRANTED=0xFF7FE3A3;
private static final int COLOR_WARNING=0xFFFFC800;
private static final int COLOR_SPINNER_BG=0xFF26325B;
// Ordinary buttons keep their dark background; only the border differs from the inputs and spinners (cyan)
private static final int COLOR_BUTTON_BG=0xFF102C42;
private static final int COLOR_BUTTON_BORDER=0xFF5F8FB5;
private static final int COLOR_PANEL_BG=0xFF121B2B;
private static final int COLOR_PANEL_STROKE=0xFF2C3B53;
private static final int COLOR_ENTRY_BG=0xFF102333;

// Light theme of the individual notification cards
private static final int LIGHT_CARD_BG=0xFFEBEEF1;
private static final int LIGHT_CARD_STROKE=0xFFD3D9DF;
private static final int LIGHT_TEXT=0xFF14202B;
private static final int LIGHT_SUBTEXT=0xFF3C4955;
private static final int LIGHT_HINT=0xFF66737F;
private static final int LIGHT_ACCENT=0xFF0A7C84;
private static final int LIGHT_BADGE_BG=0xFFD9E3E8;

// Controlled palette of the generated background (5 to 7 of these are picked at random)
private static final int[] BG_PALETTE=new int[]{
0xFFFF5C8A,0xFFFF8A3D,0xFFFFC53D,0xFF2ED8A3,0xFF2EC4D6,0xFF3D8BFF,
0xFF5B5BFF,0xFF8F5BFF,0xFFC24DFF,0xFFFF4DB8,0xFF19B5A5,0xFF6FD34D
};
// Hold a notification this long to make its delete (X) button appear
private static final long HOLD_TO_REVEAL_MS=800L;
private static final long X_FADE_MS=180L;
// After the finger is lifted the X stays this long before it starts to fade out
private static final long X_FADE_DELAY_MS=2500L;

private static final int BG_BITMAP_W=64;
private static final int BG_BITMAP_H=96;

private static final int[] RECENT_OPTIONS=new int[]{3,5,10,25,50,75,100,200};
// 10 Most Recent
private static final int DEFAULT_RECENT_INDEX=2;
private static final long PAGER_FADE_MS=250L;

private final Activity activity;
private final LinearLayout list;
private final float density;
private final NotificationHistoryDb db;

// Service card
private Switch serviceSwitch;
private TextView serviceStatus;
private TextView accessStatus;
private Button accessGrant;
private View rootRow;
private Button rootButton;
private TextView rootResult;
private boolean binding=false;

// Display card
private Spinner recentSpinner;
private TextView dateButton;
private Spinner appSpinner;
private LinearLayout entriesBox;
private TextView entriesMessage;
private Button refreshButton;
private EditText searchField;
private Button searchButton;
// Selection (by unique database record id, never by list position)
private Button selectNoneButton;
private Button selectPageButton;
private Button selectAllButton;
private Button deleteSelectedButton;
private TextView selectionStatus;
private final HashSet<Long> selectedIds=new HashSet<Long>();
private final ArrayList<Long> pageIds=new ArrayList<Long>();
private boolean selectionMode=false;
// Search mode: the list shows search results; the last load settings (lastLimit/lastPkg/lastFrom/lastTo) stay saved for RESET
private boolean searchActive=false;
private boolean searchHasResults=false;
private String searchQuery="";
private Button trimButton;
private EditText trimCountField;
private final Handler sizeHandler=new Handler(Looper.getMainLooper());
private final Runnable sizeRefreshRunnable=new Runnable(){
@Override
public void run(){
if(!activity.isFinishing()){
refreshSize();
sizeHandler.postDelayed(this,3000L);
}
}
};
private BlurBackgroundView blurView;
private boolean renderBlur=false;

private boolean pendingReload=false;
private boolean pendingSearchReload=false;

// Pagination card (0 based page numbers)
private LinearLayout pagerCard;
private Button pagerPrev;
private Button pagerNext;
private Spinner pagerSpinner;
private ArrayAdapter<String> pagerAdapter;
private int pagerPageCount=1;
private int currentPage=0;
private boolean pagerTouched=false;
private boolean scrollToListAfterLoad=false;
private int lastRecentPosition=DEFAULT_RECENT_INDEX;

// The query of the last load, used by REFRESH
private boolean hasLoaded=false;
private int lastLimit=0;
private int lastPage=0;
private String lastPkg=null;
private long lastFrom=-1;
private long lastTo=-1;

private long dateStart=-1; // start of the chosen day, or -1 for any date
private final ArrayList<NotificationHistoryDb.AppItem> filterApps=new ArrayList<NotificationHistoryDb.AppItem>();
private ArrayAdapter<String> appAdapter;
private String selectedFilterPackage=null;
private boolean fillingAppSpinner=false;

// History card
private TextView sizeText;

// Settings card
private EditText maxField;
private Switch picturesSwitch;

private boolean busy=false;
private Button maxUpdate;
private int loadToken=0;

private final SimpleDateFormat timeFormat=new SimpleDateFormat("dd MMM yyyy  HH:mm:ss",Locale.getDefault());
private final SimpleDateFormat dayFormat=new SimpleDateFormat("dd MMM yyyy",Locale.getDefault());

public NotificationHistoryPage(Activity activity,LinearLayout list){
this.activity=activity;
this.list=list;
this.density=activity.getResources().getDisplayMetrics().density;
this.db=NotificationHistoryDb.get(activity);

buildServiceCard();
buildDisplayCard();
buildRecordingCard();
}

// ===================== Page life cycle =====================

/** The page was opened from the menu or by a swipe. Nothing is loaded from the history here. */
public void onOpen(){
// A new background every time the screen is opened; it stays the same while the screen is open
regenerateBackground();
refreshAccess();
bindSettings();
reloadAppFilter();
refreshSize();
refreshBackupList();
startSizeRefreshTimer();

// The history is shown right away (10 most recent unless the filters say otherwise)
loadHistory();
}

/** The app came back to the front (for example from the system notification access screen). */
public void onResume(){
refreshAccess();
startSizeRefreshTimer();
}

public void onPause(){
sizeHandler.removeCallbacks(sizeRefreshRunnable);
}

public void onClose(){
sizeHandler.removeCallbacks(sizeRefreshRunnable);
}

private void startSizeRefreshTimer(){
sizeHandler.removeCallbacks(sizeRefreshRunnable);
sizeHandler.postDelayed(sizeRefreshRunnable,3000L);
}

// ===================== Card 1: Service =====================

private void buildServiceCard(){
LinearLayout card=newCard("Notification History Service");

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);

serviceSwitch=new Switch(activity);
tintSwitch(serviceSwitch);
row.addView(serviceSwitch);

TextView caption=text("Record notifications",13f,false,COLOR_SUBTEXT);
LinearLayout.LayoutParams captionParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
captionParams.leftMargin=dp(8);
row.addView(caption,captionParams);

card.addView(row);

serviceStatus=text("",11f,false,COLOR_HINT);
serviceStatus.setPadding(0,dp(4),0,dp(4));
card.addView(serviceStatus);

card.addView(divider());

// SECURITY: the page only opens after the system asked for the screen lock
LinearLayout lockRow=new LinearLayout(activity);
lockRow.setOrientation(LinearLayout.HORIZONTAL);
lockRow.setGravity(Gravity.CENTER_VERTICAL);

lockCheck=new Switch(activity);
tintSwitch(lockCheck);
lockRow.addView(lockCheck);

TextView lockCaption=text("SECURITY: Require PIN/Password/Biometrics to view this page",13f,false,COLOR_SUBTEXT);
LinearLayout.LayoutParams lockCaptionParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
lockCaptionParams.leftMargin=dp(8);
lockRow.addView(lockCaption,lockCaptionParams);

lockCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

if(checked&&!PageLock.isSecure(activity)){
Toast.makeText(activity,"Set a screen lock (PIN, pattern, password or fingerprint) in Android settings first",Toast.LENGTH_LONG).show();
binding=true;
button.setChecked(false);
binding=false;
return;
}

NotificationHistorySettings.setRequireUnlock(activity,checked);
AppLog.w("[INFO] [NotificationHistory] Screen lock for this page switched "+(checked?"on":"off")+"...");
}
});
card.addView(lockRow);

card.addView(divider());

// Notification access row (same look as the Usage access row of the Auto-Rotate Helper page)
LinearLayout accessRow=new LinearLayout(activity);
accessRow.setOrientation(LinearLayout.HORIZONTAL);
accessRow.setGravity(Gravity.CENTER_VERTICAL);
accessRow.setPadding(0,dp(6),0,dp(2));

LinearLayout names=new LinearLayout(activity);
names.setOrientation(LinearLayout.VERTICAL);
names.addView(text("Notification access",13f,false,COLOR_TEXT));

accessStatus=text("Checking...",12f,false,COLOR_SUBTEXT);
names.addView(accessStatus);

accessRow.addView(names,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

accessGrant=smallButton("GRANT",COLOR_ACCENT);
accessRow.addView(accessGrant,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(36)));

card.addView(accessRow);

if(Build.VERSION.SDK_INT>=33){
TextView hint=text(
"Installed from a file (sideloaded) on Android 13 or newer? If the system will not let you turn on notification access, open Settings > Apps > this app, tap the three dots menu and choose \"Allow restricted settings\", then press GRANT again.",
11f,false,COLOR_HINT
);
hint.setPadding(0,dp(4),0,0);
card.addView(hint);
}

// GRANT WITH ROOT: same look as the one on the Auto-Rotate Helper page, on its own line
LinearLayout rootLine=new LinearLayout(activity);
rootLine.setOrientation(LinearLayout.VERTICAL);
rootLine.setPadding(0,dp(8),0,0);

LinearLayout rootTop=new LinearLayout(activity);
rootTop.setOrientation(LinearLayout.HORIZONTAL);
rootTop.setGravity(Gravity.CENTER_VERTICAL);

TextView rootCaption=text("Have root? Grant it directly.",12f,false,COLOR_SUBTEXT);
rootTop.addView(rootCaption,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

rootButton=smallButton("GRANT WITH ROOT",COLOR_ACCENT);
rootTop.addView(rootButton,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(36)));

rootLine.addView(rootTop);

rootResult=text("",12f,false,COLOR_SUBTEXT);
rootResult.setPadding(0,dp(6),0,0);
rootResult.setVisibility(View.GONE);
rootLine.addView(rootResult);

rootRow=rootLine;
card.addView(rootLine);

rootButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
grantWithRoot();
}
});

accessGrant.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
openAccessSettings();
}
});

serviceSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

NotificationHistorySettings.setServiceEnabled(activity,checked);
NotificationHistoryService.notifySettingsChanged();
AppLog.w("[INFO] [NotificationHistory] Recording switched "+(checked?"on":"off")+"...");
refreshAccess();
}
});
}

private boolean runRoot(String command)throws Exception{
return RootSession.run(command,30000L,null)==0;
}

private String enabledListeners(){
try{
String flat=Settings.Secure.getString(activity.getContentResolver(),"enabled_notification_listeners");
return flat==null?"":flat;
}catch(Exception e){
return "";
}
}

/** Grants notification access with root, like GRANT WITH ROOT on the Auto-Rotate Helper page. */
private void grantWithRoot(){
rootResult.setVisibility(View.VISIBLE);
rootResult.setText("Waiting for root approval...");
rootButton.setEnabled(false);

final String pkg=activity.getPackageName();
final String component=new ComponentName(activity,NotificationHistoryService.class).flattenToString();
final String existing=enabledListeners();

new Thread(new Runnable(){
@Override
public void run(){
final StringBuilder report=new StringBuilder();

try{
if(Build.VERSION.SDK_INT>=33){
// Lets a sideloaded app use notification access (best effort, the result does not matter)
try{
runRoot("appops set "+pkg+" ACCESS_RESTRICTED_SETTINGS allow");
}catch(Exception ignored){
}
}

runRoot("cmd notification allow_listener '"+component+"'");

try{
Thread.sleep(400);
}catch(InterruptedException ignored){
}

boolean granted=hasNotificationAccess();

if(!granted){
String merged=existing.length()==0?component:(existing.contains(component)?existing:existing+":"+component);
runRoot("settings put secure enabled_notification_listeners '"+merged+"'");

try{
Thread.sleep(400);
}catch(InterruptedException ignored){
}

granted=hasNotificationAccess();
}

report.append("Notification access: ").append(granted?"OK":"FAILED");
}catch(Exception e){
report.setLength(0);
report.append("Root not available or access was denied.");
}

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
rootResult.setText(report.toString());
rootButton.setEnabled(true);
refreshAccess();
}
});
}
}).start();
}

private boolean hasNotificationAccess(){
try{
String flat=Settings.Secure.getString(activity.getContentResolver(),"enabled_notification_listeners");

if(flat==null||flat.length()==0){
return false;
}

String[] parts=flat.split(":");

for(int i=0;i<parts.length;i++){
ComponentName name=ComponentName.unflattenFromString(parts[i]);

if(name!=null&&activity.getPackageName().equals(name.getPackageName())){
return true;
}
}
}catch(Exception ignored){
}

return false;
}

private void openAccessSettings(){
ComponentName component=new ComponentName(activity,NotificationHistoryService.class);

try{
if(Build.VERSION.SDK_INT>=30){
Intent detail=new Intent("android.settings.NOTIFICATION_LISTENER_DETAIL_SETTINGS");
detail.putExtra("android.provider.extra.NOTIFICATION_LISTENER_COMPONENT_NAME",component.flattenToString());
activity.startActivity(detail);
return;
}
}catch(Exception ignored){
}

try{
activity.startActivity(new Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"));
}catch(Exception e){
try{
activity.startActivity(new Intent("android.settings.NOTIFICATION_LISTENER_SETTINGS"));
}catch(Exception e2){
Toast.makeText(activity,"Could not open the notification access settings",Toast.LENGTH_LONG).show();
}
}
}

private void refreshAccess(){
boolean granted=hasNotificationAccess();
boolean enabled=NotificationHistorySettings.isServiceEnabled(activity);

accessStatus.setText(granted?"Granted":"Not granted");
accessStatus.setTextColor(granted?COLOR_GRANTED:COLOR_WARNING);
accessGrant.setVisibility(granted?View.GONE:View.VISIBLE);
rootRow.setVisibility(granted&&rootResult.getVisibility()!=View.VISIBLE?View.GONE:View.VISIBLE);

if(!granted){
serviceStatus.setText("Not recording: notification access is needed (see below).");
serviceStatus.setTextColor(COLOR_WARNING);
}else if(!enabled){
serviceStatus.setText("Paused: new notifications are not recorded. Your history is kept.");
serviceStatus.setTextColor(COLOR_HINT);
}else{
serviceStatus.setText("Recording notifications.");
serviceStatus.setTextColor(COLOR_GRANTED);
}

if(granted&&enabled){
NotificationHistoryService.requestRebindIfNeeded(activity);
}
}

// ===================== Card 2: Display =====================

private void buildDisplayCard(){
LinearLayout card=newCard("History",dp(8),dp(4));

// Dark blue/indigo panel behind the compact controls
GradientDrawable panelBackground=new GradientDrawable();
panelBackground.setColor(COLOR_PANEL_BG);
panelBackground.setStroke(dp(1),COLOR_PANEL_STROKE);
panelBackground.setCornerRadius(dp(6));
card.setBackground(panelBackground);

// Row 1: how many records + date
LinearLayout row1=new LinearLayout(activity);
row1.setOrientation(LinearLayout.HORIZONTAL);
row1.setGravity(Gravity.CENTER_VERTICAL);

recentSpinner=new Spinner(activity);
styleSquareSpinner(recentSpinner);
ShortDropdown.apply(activity,recentSpinner,5,0xF226325B,COLOR_ACCENT,null);

String[] recentLabels=new String[RECENT_OPTIONS.length];

for(int i=0;i<RECENT_OPTIONS.length;i++){
recentLabels[i]=RECENT_OPTIONS[i]+" Most Recent";
}

recentSpinner.setAdapter(createSpinnerAdapter(recentLabels));
recentSpinner.setSelection(DEFAULT_RECENT_INDEX);

recentSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(position!=lastRecentPosition){
lastRecentPosition=position;
if(trimCountField!=null){
trimCountField.setText(String.valueOf(RECENT_OPTIONS[Math.max(0,Math.min(position,RECENT_OPTIONS.length-1))]));
}
if(searchActive){
// The search results are paginated by the same spinner: show them again from the first page
if(busy){
pendingSearchReload=true;
}else{
currentPage=0;
lastLimit=currentLimit();
runSearch(searchQuery,0,false);
}
}else{
loadHistory();
}
}
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});

row1.addView(recentSpinner,new LinearLayout.LayoutParams(0,dp(38),1f));

dateButton=new TextView(activity);
styleDateButton();

LinearLayout.LayoutParams dateParams=new LinearLayout.LayoutParams(0,dp(38),1f);
dateParams.leftMargin=dp(4);
row1.addView(dateButton,dateParams);

card.addView(row1);

// Row 2: app filter, full width
appSpinner=new Spinner(activity);
styleSquareSpinner(appSpinner);
ShortDropdown.apply(activity,appSpinner,7,0xF226325B,COLOR_ACCENT,null);
appAdapter=createSpinnerAdapter(new String[]{"All Apps"});
appSpinner.setAdapter(appAdapter);
LinearLayout.LayoutParams appRowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(38));
appRowParams.topMargin=dp(4);
card.addView(appSpinner,appRowParams);

// Row 3: search field (takes the remaining width) + SEARCH + REFRESH (fixed compact widths)
LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setGravity(Gravity.CENTER_VERTICAL);

searchField=new EditText(activity);
searchField.setSingleLine(true);
searchField.setTextSize(14f);
searchField.setTextColor(COLOR_TEXT);
searchField.setHintTextColor(COLOR_HINT);
searchField.setHint("Search");
searchField.setInputType(InputType.TYPE_CLASS_TEXT);
searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
searchField.setPadding(dp(8),0,dp(8),0);
GradientDrawable searchBg=new GradientDrawable();
searchBg.setColor(COLOR_SPINNER_BG);
searchBg.setStroke(dp(2),COLOR_ACCENT);
searchField.setBackground(searchBg);
LinearLayout.LayoutParams searchFieldParams=new LinearLayout.LayoutParams(0,dp(38),1f);
searchFieldParams.rightMargin=dp(4);
buttons.addView(searchField,searchFieldParams);

searchButton=squareButton("SEARCH");
LinearLayout.LayoutParams searchButtonParams=new LinearLayout.LayoutParams(dp(68),dp(38));
searchButtonParams.rightMargin=dp(4);
buttons.addView(searchButton,searchButtonParams);

refreshButton=squareButton("REFRESH");
buttons.addView(refreshButton,new LinearLayout.LayoutParams(dp(72),dp(38)));

LinearLayout.LayoutParams buttonsParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
buttonsParams.topMargin=dp(4);
card.addView(buttons,buttonsParams);

// Row 4: SELECT NONE / SELECT PAGE / SELECT ALL on one line
LinearLayout selectRow=new LinearLayout(activity);
selectRow.setOrientation(LinearLayout.HORIZONTAL);
selectRow.setGravity(Gravity.CENTER_VERTICAL);

selectNoneButton=squareButton("SELECT NONE");
selectPageButton=squareButton("SELECT PAGE");
selectAllButton=squareButton("SELECT ALL");

LinearLayout.LayoutParams noneParams=new LinearLayout.LayoutParams(0,dp(36),1f);
noneParams.rightMargin=dp(4);
selectRow.addView(selectNoneButton,noneParams);
LinearLayout.LayoutParams pageParams=new LinearLayout.LayoutParams(0,dp(36),1f);
pageParams.rightMargin=dp(4);
selectRow.addView(selectPageButton,pageParams);
selectRow.addView(selectAllButton,new LinearLayout.LayoutParams(0,dp(36),1f));

LinearLayout.LayoutParams selectRowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
selectRowParams.topMargin=dp(4);
card.addView(selectRow,selectRowParams);

// Row 5: DELETE on its own line (red/coral, square, no border)
deleteSelectedButton=new Button(activity);
deleteSelectedButton.setText("DELETE");
deleteSelectedButton.setTextSize(11f);
deleteSelectedButton.setTextColor(0xFF101820);
deleteSelectedButton.setAllCaps(true);
deleteSelectedButton.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
deleteSelectedButton.setMinWidth(0);
deleteSelectedButton.setMinimumWidth(0);
deleteSelectedButton.setMinHeight(0);
deleteSelectedButton.setMinimumHeight(0);
deleteSelectedButton.setPadding(dp(8),0,dp(8),0);
deleteSelectedButton.setGravity(Gravity.CENTER);
GradientDrawable deleteBg=new GradientDrawable();
deleteBg.setColor(COLOR_DANGER);
deleteSelectedButton.setBackground(deleteBg);
if(Build.VERSION.SDK_INT>=21){
deleteSelectedButton.setStateListAnimator(null);
}
LinearLayout.LayoutParams deleteParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(36));
deleteParams.topMargin=dp(4);
card.addView(deleteSelectedButton,deleteParams);

// Dynamic selection status, directly below DELETE
selectionStatus=new TextView(activity);
selectionStatus.setTextSize(11.5f);
selectionStatus.setTextColor(0xFF9FD8E4);
selectionStatus.setGravity(Gravity.CENTER);
selectionStatus.setPadding(dp(8),dp(2),dp(8),dp(2));
GradientDrawable statusBg=new GradientDrawable();
statusBg.setColor(0xFF1A2740);
statusBg.setCornerRadius(dp(8));
selectionStatus.setBackground(statusBg);
LinearLayout.LayoutParams statusParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
statusParams.topMargin=dp(5);
card.addView(selectionStatus,statusParams);
updateSelectionUi();

selectNoneButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
selectNone();
}
});

selectPageButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
selectPage();
}
});

selectAllButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
selectAll();
}
});

deleteSelectedButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmDeleteSelected();
}
});

// ----- The notification list: its own card with the generated blurred background -----
LinearLayout listCard=newCard(null,dp(6),0);

FrameLayout host=new FrameLayout(activity);

blurView=new BlurBackgroundView(activity);
renderBlur=applyRenderBlur(blurView);
host.addView(blurView,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

entriesBox=new LinearLayout(activity);
entriesBox.setOrientation(LinearLayout.VERTICAL);
entriesBox.setPadding(dp(12),dp(12),dp(12),dp(2));
entriesBox.setMinimumHeight(dp(130));
host.addView(entriesBox,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

if(Build.VERSION.SDK_INT>=21){
final float radius=dp(10);
host.setOutlineProvider(new ViewOutlineProvider(){
@Override
public void getOutline(View view,Outline outline){
outline.setRoundRect(0,0,view.getWidth(),view.getHeight(),radius);
}
});
host.setClipToOutline(true);
}

listCard.addView(host,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

regenerateBackground();

buildPaginationCard();

entriesMessage=text("",12f,false,LIGHT_SUBTEXT);
entriesMessage.setGravity(Gravity.CENTER);
entriesMessage.setPadding(dp(12),dp(14),dp(12),dp(14));
entriesMessage.setLayoutParams(messageParams());

GradientDrawable messageBackground=new GradientDrawable();
messageBackground.setColor(LIGHT_CARD_BG);
messageBackground.setCornerRadius(dp(14));
entriesMessage.setBackground(messageBackground);

showMessage("Loading...");

appSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(fillingAppSpinner){
return;
}

String chosen=position>0&&position-1<filterApps.size()?filterApps.get(position-1).pkg:null;
boolean changed=chosen==null?selectedFilterPackage!=null:!chosen.equals(selectedFilterPackage);

selectedFilterPackage=chosen;
updateSelectionUi();

// Only a real change of the selection reloads the list
if(changed){
loadHistory();
}
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});

dateButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showDatePicker();
}
});

refreshButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
refreshHistory();
}
});

searchButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startSearch();
}
});

searchField.setOnEditorActionListener(new TextView.OnEditorActionListener(){
@Override
public boolean onEditorAction(TextView v,int actionId,KeyEvent event){
if(actionId==EditorInfo.IME_ACTION_SEARCH||actionId==EditorInfo.IME_ACTION_DONE){
startSearch();
return true;
}
return false;
}
});

}

private void styleDateButton(){
GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_SPINNER_BG);
background.setStroke(dp(2),COLOR_ACCENT);

dateButton.setBackground(background);
dateButton.setTextColor(COLOR_TEXT);
dateButton.setTextSize(14f);
dateButton.setSingleLine(true);
dateButton.setEllipsize(TextUtils.TruncateAt.END);
dateButton.setGravity(Gravity.CENTER_VERTICAL);
dateButton.setPadding(dp(8),dp(2),dp(8),dp(2));
dateButton.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.ic_menu_my_calendar,0);
dateButton.setCompoundDrawablePadding(dp(6));
dateButton.setClickable(true);
updateDateButtonText();
}

private void updateDateButtonText(){
dateButton.setText(dateStart<0?"Any date":dayFormat.format(new Date(dateStart)));
}

private void showDatePicker(){
Calendar c=Calendar.getInstance();

if(dateStart>=0){
c.setTimeInMillis(dateStart);
}

DatePickerDialog dialog=new DatePickerDialog(
activity,
AlertDialog.THEME_DEVICE_DEFAULT_DARK,
new DatePickerDialog.OnDateSetListener(){
@Override
public void onDateSet(android.widget.DatePicker view,int year,int month,int day){
Calendar picked=Calendar.getInstance();
picked.set(year,month,day,0,0,0);
picked.set(Calendar.MILLISECOND,0);
long newStart=picked.getTimeInMillis();
boolean changed=newStart!=dateStart;
dateStart=newStart;
updateDateButtonText();

if(changed){
loadHistory();
}
}
},
c.get(Calendar.YEAR),
c.get(Calendar.MONTH),
c.get(Calendar.DAY_OF_MONTH)
);

dialog.setButton(DialogInterface.BUTTON_NEUTRAL,"ANY DATE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
boolean changed=dateStart!=-1;
dateStart=-1;
updateDateButtonText();

if(changed){
loadHistory();
}
}
});

dialog.show();
}

private void showMessage(String message){
entriesBox.removeAllViews();
pageIds.clear();
updateSelectionUi();
entriesMessage.setText(message);

if(entriesMessage.getParent()!=null){
((ViewGroup)entriesMessage.getParent()).removeView(entriesMessage);
}

entriesBox.addView(entriesMessage,messageParams());
}

private LinearLayout.LayoutParams messageParams(){
LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
params.bottomMargin=dp(10);
return params;
}

/** The "Filter by App" list: All Apps, then every app that has at least one record. */
private void reloadAppFilter(){
new Thread(new Runnable(){
@Override
public void run(){
final ArrayList<NotificationHistoryDb.AppItem> apps;

try{
apps=db.getAppsWithRecords();
}catch(Exception e){
return;
}

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
fillAppFilter(apps);
}
});
}
}).start();
}

private void fillAppFilter(ArrayList<NotificationHistoryDb.AppItem> apps){
String keep=selectedFilterPackage;

filterApps.clear();
filterApps.addAll(apps);

HashMap<String,Integer> nameCount=new HashMap<String,Integer>();

for(int i=0;i<apps.size();i++){
String key=apps.get(i).name.toLowerCase(Locale.getDefault());
Integer old=nameCount.get(key);
nameCount.put(key,Integer.valueOf(old==null?1:old.intValue()+1));
}

fillingAppSpinner=true;

appAdapter.clear();
appAdapter.add("All Apps");

int select=0;

for(int i=0;i<apps.size();i++){
NotificationHistoryDb.AppItem app=apps.get(i);
Integer count=nameCount.get(app.name.toLowerCase(Locale.getDefault()));
boolean duplicate=count!=null&&count.intValue()>1;

String label=duplicate?app.name+" ("+app.pkg+")":app.name;
appAdapter.add(label+" ("+app.count+" "+(app.count==1?"record":"records")+")");

if(keep!=null&&keep.equals(app.pkg)){
select=i+1;
}
}

appAdapter.notifyDataSetChanged();
appSpinner.setSelection(select);

// An app that no longer has records disappears from the list: back to All Apps
selectedFilterPackage=select>0?keep:null;
updateSelectionUi();

fillingAppSpinner=false;
}

// ----- SELECTION (by unique record id) AND DELETE -----

/** Wording of the status line: records or search results, plus the active app and date filters. */
private String selectionNoun(int n){
if(searchActive){
return n==1?"search result":"search results";
}
return n==1?"record":"records";
}

private String selectionScope(){
StringBuilder scope=new StringBuilder();

if(selectedFilterPackage!=null){
String name=selectedFilterPackage;
for(int i=0;i<filterApps.size();i++){
if(selectedFilterPackage.equals(filterApps.get(i).pkg)){
name=filterApps.get(i).name;
break;
}
}
scope.append(" for ").append(name);
}

if(dateStart>=0){
scope.append(" on ").append(dayFormat.format(new Date(dateStart)));
}

return scope.toString();
}

/** Updates the status line and the enabled state of the selection buttons. */
private void updateSelectionUi(){
if(selectionStatus==null){
return;
}

int n=selectedIds.size();

// With two or more records selected the button says DELETE ALL; with none or one it is DELETE again
if(deleteSelectedButton!=null){
deleteSelectedButton.setText(n>=2?"DELETE ALL":"DELETE");
}

if(n==0){
int shown=pageIds.size();
selectionStatus.setText("Currently showing "+shown+" "+selectionNoun(shown)+" on this page (0 selected)");
}else{
selectionStatus.setText(n+" "+selectionNoun(n)+selectionScope()+" selected");
}

boolean enabled=!busy;
Button[] all=new Button[]{selectNoneButton,selectPageButton,selectAllButton,deleteSelectedButton};
for(int i=0;i<all.length;i++){
if(all[i]!=null){
all[i].setEnabled(enabled);
all[i].setAlpha(enabled?1f:0.4f);
}
}
}

// The record whose card must stay where it is on the screen while the selection mode starts (-1: the first
// card that can be seen)
private long anchorCardId=-1L;

private android.widget.ScrollView scrollParentOf(View view){
android.view.ViewParent parent=view.getParent();

while(parent!=null){
if(parent instanceof android.widget.ScrollView){
return (android.widget.ScrollView)parent;
}

parent=parent.getParent();
}

return null;
}

// The card that must not move on the screen: the one that was pressed, or else the first one in view
private View findAnchorCard(android.widget.ScrollView scroll){
int[] scrollLocation=new int[2];
scroll.getLocationOnScreen(scrollLocation);

View firstVisible=null;

for(int i=0;i<entriesBox.getChildCount();i++){
View child=entriesBox.getChildAt(i);
Object tag=child.getTag();

if(!(tag instanceof CardRef)){
continue;
}

if(anchorCardId>=0&&((CardRef)tag).id==anchorCardId){
return child;
}

if(firstVisible==null){
int[] location=new int[2];
child.getLocationOnScreen(location);

if(location[1]+child.getHeight()>scrollLocation[1]){
firstVisible=child;
}
}
}

return firstVisible;
}

/**
 * Redraws every checkbox on the page from selectedIds and shows or hides them with the selection mode.
 * Every card always has the room for the checkbox (19 dp more at the bottom), so the cards do not change height when the selection
 * mode starts or ends. The scroll correction below stays as a safety net: it only acts when a card did move.
 */
private void applySelectionViews(){
if(entriesBox==null){
return;
}

final android.widget.ScrollView scroll=scrollParentOf(entriesBox);
final View anchor=scroll==null?null:findAnchorCard(scroll);
anchorCardId=-1L;

int beforeTop=0;

if(anchor!=null){
int[] location=new int[2];
anchor.getLocationOnScreen(location);
beforeTop=location[1];
}

final int fBeforeTop=beforeTop;

for(int i=0;i<entriesBox.getChildCount();i++){
Object tag=entriesBox.getChildAt(i).getTag();

if(tag instanceof CardRef){
refreshCardSelection((CardRef)tag);
}
}

if(anchor!=null){
anchor.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
@Override
public boolean onPreDraw(){
android.view.ViewTreeObserver observer=anchor.getViewTreeObserver();

if(observer.isAlive()){
observer.removeOnPreDrawListener(this);
}

int[] location=new int[2];
anchor.getLocationOnScreen(location);
int delta=location[1]-fBeforeTop;

if(delta!=0){
// The anchor card moved: scroll back by the same amount, then draw again
scroll.scrollBy(0,delta);
return false;
}

return true;
}
});
}
}

private void refreshCardSelection(CardRef ref){
boolean checked=selectedIds.contains(Long.valueOf(ref.id));

ref.hit.setVisibility(selectionMode?View.VISIBLE:View.GONE);
ref.checkbox.setBackground(checked?checkedBackground():uncheckedBackground());
ref.checkbox.setText(checked?"\u2713":"");

// Room for the checkbox at the bottom-right so it never covers text or the thumbnail. The room is always there (also while no
// card is held), so a card never changes height when the selection mode starts or ends.
ref.card.setPadding(ref.padLeft,ref.padTop,ref.padRight,ref.padBottom+dp(19));
}

private GradientDrawable uncheckedBackground(){
GradientDrawable oval=new GradientDrawable();
oval.setShape(GradientDrawable.OVAL);
oval.setColor(0xFFF7F9FA);
oval.setStroke(dp(2),0xFF66737F);
return oval;
}

private GradientDrawable checkedBackground(){
GradientDrawable oval=new GradientDrawable();
oval.setShape(GradientDrawable.OVAL);
oval.setColor(COLOR_ACCENT);
oval.setStroke(dp(2),COLOR_ACCENT);
return oval;
}

private void toggleSelected(long id){
Long key=Long.valueOf(id);

if(selectedIds.contains(key)){
selectedIds.remove(key);
}else{
selectedIds.add(key);
}

if(selectedIds.isEmpty()){
selectionMode=false;
}

applySelectionViews();
updateSelectionUi();
}

/** Long-press on a card: starts the selection mode with that record selected. */
private void startSelectionWith(long id){
if(selectionMode){
return;
}

selectionMode=true;
selectedIds.add(Long.valueOf(id));

// The card that was held stays under the finger while the other cards make room for their checkboxes
anchorCardId=id;
applySelectionViews();
updateSelectionUi();
}

private void selectNone(){
selectedIds.clear();
selectionMode=false;
applySelectionViews();
updateSelectionUi();
}

/** Selects the records on the page that is showing; selections made on other pages stay. */
private void selectPage(){
if(pageIds.isEmpty()){
return;
}

selectionMode=true;
selectedIds.addAll(pageIds);
applySelectionViews();
updateSelectionUi();
}

/** Selects every record that matches the app, date and search filters, on every page. */
private void selectAll(){
if(busy){
return;
}

final boolean searching=searchActive;
final String query=searchQuery;
final boolean useCurrent=searching||!hasLoaded;
final String pkg=useCurrent?selectedFilterPackage:lastPkg;
final long from=useCurrent?dateStart:lastFrom;
final long to=useCurrent?(dateStart>=0?dateEnd(dateStart):-1):lastTo;

setBusy(true);

new Thread(new Runnable(){
@Override
public void run(){
final ArrayList<Long> ids=new ArrayList<Long>();
boolean failed=false;

try{
NotificationHistoryService.flushNow(2000);

if(searching){
ArrayList<NotificationHistoryDb.Record> all=db.search(pkg,from,to,query);
for(int i=0;i<all.size();i++){
ids.add(Long.valueOf(all.get(i).id));
}
}else{
ids.addAll(db.idsFiltered(pkg,from,to));
}
}catch(Throwable t){
failed=true;
AppLog.w("[ERROR] [NotificationHistory] SELECT ALL failed: "+t.getClass().getSimpleName()+"...");
}

final boolean error=failed;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(error){
Toast.makeText(activity,"Could not select the records",Toast.LENGTH_SHORT).show();
}else if(!ids.isEmpty()){
selectionMode=true;
selectedIds.addAll(ids);
}

applySelectionViews();
setBusy(false);
}
});
}
}).start();
}

private void confirmDeleteSelected(){
if(busy){
return;
}

final int n=selectedIds.size();

if(n==0){
Toast.makeText(activity,"Select at least one notification first",Toast.LENGTH_SHORT).show();
return;
}

final ArrayList<Long> ids=new ArrayList<Long>(selectedIds);

if(!NotificationHistorySettings.isConfirmDelete(activity)){
deleteSelected(ids);
return;
}

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete selected notifications?")
.setMessage("Permanently delete "+n+(n==1?" notification record":" notification records")+" (and their picture thumbnails)? Records that are not selected are kept.")
.setPositiveButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
deleteSelected(ids);
}
})
.setNegativeButton("Cancel",null)
.show();
}

private void deleteSelected(final ArrayList<Long> ids){
setBusy(true);
final String filterPkg=selectedFilterPackage;

new Thread(new Runnable(){
@Override
public void run(){
int deleted=0;
boolean appGone=false;

try{
NotificationBackups.create(activity,"before delete");
NotificationHistoryService.flushNow(2000);
deleted=db.deleteRecords(ids);
// The app filter falls back to All Apps when its app has no record left
appGone=filterPkg!=null&&!db.hasApp(filterPkg);
AppLog.w("[INFO] [NotificationHistory] Deleted "+deleted+" selected records...");
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Selected records deletion failed: "+t.getClass().getSimpleName()+"...");
}

final int count=deleted;
final boolean filterGone=appGone;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
selectedIds.clear();
selectionMode=false;

if(filterGone){
selectedFilterPackage=null;
}

setBusy(false);
refreshBackupList();
reloadAppFilter();

if(filterGone&&!searchActive){
loadHistory();
}else{
reloadCurrent(false);
}

updateSelectionUi();
refreshSize();
Toast.makeText(activity,count==0?"No records were deleted":"Deleted "+count+(count==1?" record":" records"),Toast.LENGTH_SHORT).show();
}
});
}
}).start();
}

// ----- LOAD -----

private int currentLimit(){
return RECENT_OPTIONS[Math.max(0,Math.min(recentSpinner.getSelectedItemPosition(),RECENT_OPTIONS.length-1))];
}

private void loadHistory(){
if(busy){
// Something else is running: load again as soon as it is finished
pendingReload=true;
return;
}

pendingReload=false;
pendingSearchReload=false;
searchActive=false;
searchHasResults=false;
// A new list (filters changed): the old selection no longer belongs to what is shown
selectedIds.clear();
selectionMode=false;
updateSelectionUi();

int limit=currentLimit();
String pkg=selectedFilterPackage;
long from=dateStart;
long to=dateStart>=0?dateEnd(dateStart):-1;

hasLoaded=true;
lastLimit=limit;
lastPkg=pkg;
lastFrom=from;
lastTo=to;
lastPage=0;
currentPage=0;

runLoad(limit,pkg,from,to,0,false);
}

/** Reads the page that is showing again (list or search results). silent: the old list stays until the new one is ready. */
private void reloadCurrent(boolean silent){
if(busy){
return;
}

if(searchActive){
runSearch(searchQuery,currentPage,silent);
return;
}

if(!hasLoaded){
loadHistory();
return;
}

runLoad(lastLimit,lastPkg,lastFrom,lastTo,currentPage,silent);
}

/** REFRESH: reads the list again with the filters of the last load (or loads if there was none). */
private void refreshHistory(){
reloadCurrent(false);
}

/** Previous / Next / the page picker. */
private void goToPage(int page){
if(busy||page<0||page>=pagerPageCount||page==currentPage){
updatePagerEnabled();
return;
}

currentPage=page;
scrollToListAfterLoad=true;
reloadCurrent(false);
}

/** Magnifier / keyboard search: an empty box goes back to the normal list. */
private void startSearch(){
if(busy){
return;
}

String q=searchField.getText().toString().trim();

android.view.inputmethod.InputMethodManager imm=(android.view.inputmethod.InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
if(imm!=null){
imm.hideSoftInputFromWindow(searchField.getWindowToken(),0);
}

if(q.length()==0){
if(searchActive){
resetSearch();
}
return;
}

searchActive=true;
searchHasResults=false;
selectedIds.clear();
selectionMode=false;
updateSelectionUi();
searchQuery=q;
currentPage=0;
lastLimit=currentLimit();
runSearch(q,0,false);
}

/** RESET: back to the list that was showing before the search (the saved last-load settings, same page). */
private void resetSearch(){
searchActive=false;
searchHasResults=false;
selectedIds.clear();
selectionMode=false;
updateSelectionUi();
searchQuery="";
searchField.setText("");

if(hasLoaded){
currentPage=lastPage;
runLoad(lastLimit,lastPkg,lastFrom,lastTo,lastPage,false);
}else{
loadHistory();
}
}

private void runSearch(final String query,final int page,final boolean silent){
final int token=++loadToken;
final String pkg=selectedFilterPackage;
final long from=dateStart;
final long to=dateStart>=0?dateEnd(dateStart):-1;
final int limit=currentLimit();

setBusy(true);
if(!silent){
showMessage("Searching...");
}

new Thread(new Runnable(){
@Override
public void run(){
ArrayList<Entry> entries=new ArrayList<Entry>();
boolean failed=false;
int shownPage=0;
int pages=1;

try{
NotificationHistoryService.flushNow(2000);

ArrayList<NotificationHistoryDb.Record> all=db.search(pkg,from,to,query);

// Only the records of the wanted page are turned into cards
pages=Math.max(1,(all.size()+limit-1)/limit);
shownPage=Math.max(0,Math.min(page,pages-1));
int firstIndex=shownPage*limit;
int lastIndex=Math.min(all.size(),firstIndex+limit);
ArrayList<NotificationHistoryDb.Record> records=new ArrayList<NotificationHistoryDb.Record>(all.subList(Math.min(firstIndex,all.size()),lastIndex));
HashMap<String,Bitmap> icons=new HashMap<String,Bitmap>();

for(int i=0;i<records.size();i++){
NotificationHistoryDb.Record r=records.get(i);
Entry e=new Entry();
e.record=r;

if(!icons.containsKey(r.pkg)){
icons.put(r.pkg,decodeIcon(db.getAppIcon(r.pkg)));
}

e.icon=icons.get(r.pkg);

if(r.picture!=null&&r.picture.length()>0){
e.picture=decodePicture(db.pictureFile(r.picture));
}

entries.add(e);
}
}catch(Throwable t){
failed=true;
AppLog.w("[ERROR] [NotificationHistory] SEARCH failed: "+t.getClass().getSimpleName()+"...");
}

final ArrayList<Entry> result=entries;
final boolean error=failed;
final int resultPage=shownPage;
final int resultPages=pages;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(token!=loadToken){
return;
}

searchHasResults=!error&&!result.isEmpty();
setBusy(false);

if(error){
hidePagination();
showMessage("Could not search the history.");
}else if(result.isEmpty()){
hidePagination();
showNoSearchResults(query);
}else{
showEntries(result,-1);
updatePagination(resultPage,resultPages);
finishPageChange();
}

refreshSize();
}
});
}
}).start();
}

private void showNoSearchResults(String query){
showMessage("No notifications found for \""+query+"\".");

Button reset=compactButton("RESET",COLOR_ACCENT);
reset.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
resetSearch();
}
});

LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(38));
params.gravity=Gravity.CENTER_HORIZONTAL;
params.bottomMargin=dp(10);
entriesBox.addView(reset,params);
}

private void runLoad(final int limit,final String pkg,final long from,final long to,final int page,final boolean silent){
final int token=++loadToken;

setBusy(true);
if(!silent){
showMessage("Loading...");
}

new Thread(new Runnable(){
@Override
public void run(){
ArrayList<Entry> entries=new ArrayList<Entry>();
boolean failed=false;
long total=-1;
int shownPage=0;
int pages=1;

try{
// The latest version of every ongoing notification is written first
NotificationHistoryService.flushNow(2000);

// A page number that no longer exists (records were deleted) falls back to the last page
long matching=db.countFiltered(pkg,from,to);
pages=(int)Math.max(1L,Math.min(Integer.MAX_VALUE,(matching+limit-1)/limit));
shownPage=Math.max(0,Math.min(page,pages-1));

ArrayList<NotificationHistoryDb.Record> records=db.query(pkg,from,to,limit,(long)shownPage*limit);
HashMap<String,Bitmap> icons=new HashMap<String,Bitmap>();

for(int i=0;i<records.size();i++){
NotificationHistoryDb.Record r=records.get(i);
Entry e=new Entry();
e.record=r;

if(!icons.containsKey(r.pkg)){
icons.put(r.pkg,decodeIcon(db.getAppIcon(r.pkg)));
}

e.icon=icons.get(r.pkg);

if(r.picture!=null&&r.picture.length()>0){
e.picture=decodePicture(db.pictureFile(r.picture));
}

entries.add(e);
}

if(records.isEmpty()){
// Tells "nothing saved at all" apart from "nothing matches the filters"
total=db.count();
}
}catch(Throwable t){
failed=true;
AppLog.w("[ERROR] [NotificationHistory] LOAD failed: "+t.getClass().getSimpleName()+"...");
}

final ArrayList<Entry> result=entries;
final boolean error=failed;
final long savedTotal=total;
final int resultPage=shownPage;
final int resultPages=pages;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(token!=loadToken){
return;
}

setBusy(false);

if(error){
hidePagination();
showMessage("Could not load the history.");
}else{
showEntries(result,savedTotal);
lastPage=resultPage;
updatePagination(resultPage,resultPages);
finishPageChange();
}

refreshSize();
reloadAppFilter();
}
});
}
}).start();
}

// ----- Pagination card -----

/** The pagination card below the list: [<< PREVIOUS] [NEXT >>] [Page n/N], centered on one line, no labels. */
private void buildPaginationCard(){
pagerCard=newCard(null,dp(8),0);
pagerCard.setVisibility(View.GONE);

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER);

pagerPrev=pagerButton("<< Previous");
pagerNext=pagerButton("Next >>");

LinearLayout.LayoutParams prevParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(32));
prevParams.rightMargin=dp(8);
row.addView(pagerPrev,prevParams);

LinearLayout.LayoutParams nextParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(32));
nextParams.rightMargin=dp(8);
row.addView(pagerNext,nextParams);

pagerSpinner=new Spinner(activity);
styleSpinner(pagerSpinner);
pagerSpinner.setPadding(dp(8),dp(2),dp(8),dp(2));
pagerAdapter=createPagerAdapter();
pagerSpinner.setAdapter(pagerAdapter);
row.addView(pagerSpinner,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(32)));

pagerCard.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

pagerPrev.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
goToPage(currentPage-1);
}
});

pagerNext.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
goToPage(currentPage+1);
}
});

// Only a pick made by the person counts, not the spinner following the current page: opening the list marks it
ShortDropdown.apply(activity,pagerSpinner,5,0xF226325B,COLOR_ACCENT,new Runnable(){
@Override
public void run(){
pagerTouched=true;
}
});

pagerSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(!pagerTouched){
return;
}

pagerTouched=false;

if(position!=currentPage){
goToPage(position);
}
}

@Override
public void onNothingSelected(AdapterView<?> parent){}
});
}

private Button pagerButton(String label){
Button button=new Button(activity);
button.setText(label);
button.setTextSize(11f);
button.setTextColor(0xFF101820);
button.setAllCaps(true);
button.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
button.setMinWidth(0);
button.setMinimumWidth(0);
button.setMinHeight(0);
button.setMinimumHeight(0);
button.setPadding(dp(10),0,dp(10),0);
button.setBackgroundTintList(ColorStateList.valueOf(COLOR_ACCENT));
return button;
}

/** "Page n/N" for every page. The items are made when they are shown, so any number of pages is fine. */
private ArrayAdapter<String> createPagerAdapter(){
ArrayAdapter<String> adapter=new ArrayAdapter<String>(activity,android.R.layout.simple_spinner_item,new ArrayList<String>()){
private View style(View v,boolean dropDown){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFFFFFFFF);
t.setTextSize(13f);
t.setSingleLine(true);
t.setEllipsize(TextUtils.TruncateAt.END);
t.setGravity(Gravity.CENTER_VERTICAL);

if(dropDown){
t.setMinHeight(dp(44));
t.setPadding(dp(12),dp(8),dp(12),dp(8));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setMinHeight(dp(24));
t.setMinWidth(dp(64));
t.setPadding(dp(2),dp(2),dp(2),dp(2));
t.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0);
}
}

return v;
}

@Override
public int getCount(){
return pagerPageCount;
}

@Override
public String getItem(int position){
return "Page "+(position+1)+"/"+pagerPageCount;
}

@Override
public View getView(int position,View convertView,ViewGroup parentView){
return style(super.getView(position,convertView,parentView),false);
}

@Override
public View getDropDownView(int position,View convertView,ViewGroup parentView){
return style(super.getDropDownView(position,convertView,parentView),true);
}
};

adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
return adapter;
}

/** Shows the card for more than one page (fading in when it was hidden); hides it for one page or none. */
private void updatePagination(int page,int pages){
if(pagerCard==null){
return;
}

if(pages<=1){
hidePagination();
return;
}

currentPage=page;
pagerPageCount=pages;
pagerAdapter.notifyDataSetChanged();
pagerTouched=false;
pagerSpinner.setSelection(page,false);
updatePagerEnabled();

if(pagerCard.getVisibility()!=View.VISIBLE){
// Inserted invisible first, then faded in
pagerCard.animate().cancel();
pagerCard.setAlpha(0f);
pagerCard.setVisibility(View.VISIBLE);
pagerCard.animate().alpha(1f).setDuration(PAGER_FADE_MS).start();
}
}

private void hidePagination(){
pagerPageCount=1;

if(pagerCard!=null){
pagerCard.animate().cancel();
pagerCard.setVisibility(View.GONE);
pagerCard.setAlpha(1f);
}
}

private void updatePagerEnabled(){
if(pagerPrev==null){
return;
}

boolean hasPrev=!busy&&currentPage>0;
boolean hasNext=!busy&&currentPage<pagerPageCount-1;
boolean canPick=!busy&&pagerPageCount>1;

pagerPrev.setEnabled(hasPrev);
pagerPrev.setAlpha(hasPrev?1f:0.4f);
pagerNext.setEnabled(hasNext);
pagerNext.setAlpha(hasNext?1f:0.4f);
pagerSpinner.setEnabled(canPick);
pagerSpinner.setAlpha(canPick?1f:0.4f);
}

/** After Previous / Next / the page picker: brings the top of the new page into view. */
private void finishPageChange(){
if(!scrollToListAfterLoad){
return;
}

scrollToListAfterLoad=false;

entriesBox.post(new Runnable(){
@Override
public void run(){
try{
int top=0;
View v=entriesBox;
android.view.ViewParent parent=v.getParent();

while(parent instanceof View&&!(parent instanceof android.widget.ScrollView)){
top+=v.getTop();
v=(View)parent;
parent=v.getParent();
}

if(parent instanceof android.widget.ScrollView){
((android.widget.ScrollView)parent).smoothScrollTo(0,Math.max(0,top+v.getTop()-dp(8)));
}
}catch(Throwable ignored){
}
}
});
}

private long dateEnd(long start){
Calendar c=Calendar.getInstance();
c.setTimeInMillis(start);
c.add(Calendar.DAY_OF_MONTH,1);
return c.getTimeInMillis();
}

/** What a notification card needs to know about its selection checkbox (kept in the tag of the card holder). */
private static final class CardRef{
long id;
View hit;
TextView checkbox;
View card;
TextView app;
TextView time;
int padLeft;
int padTop;
int padRight;
int padBottom;
}

private static final class Entry{
NotificationHistoryDb.Record record;
Bitmap icon;
Bitmap picture;
}

private Bitmap decodeIcon(byte[] data){
if(data==null||data.length==0){
return null;
}

try{
return BitmapFactory.decodeByteArray(data,0,data.length);
}catch(Throwable t){
return null;
}
}

/** Thumbnails are shown at a small size, so they are decoded at no more than about 200 px. */
private Bitmap decodePicture(File file){
try{
if(!file.exists()){
return null;
}

BitmapFactory.Options bounds=new BitmapFactory.Options();
bounds.inJustDecodeBounds=true;
BitmapFactory.decodeFile(file.getPath(),bounds);

int longest=Math.max(bounds.outWidth,bounds.outHeight);
int sample=1;

while(longest/sample>200){
sample*=2;
}

BitmapFactory.Options options=new BitmapFactory.Options();
options.inSampleSize=sample;

return BitmapFactory.decodeFile(file.getPath(),options);
}catch(Throwable t){
return null;
}
}

/** The message for an empty history: nothing saved yet, plus the reason when access is missing. */
private String noHistoryMessage(){
if(!hasNotificationAccess()){
return "No notifications have been saved yet.\n\nNotification access has not been granted, so nothing can be recorded. Grant it in the Notification History Service card above.";
}

if(!NotificationHistorySettings.isServiceEnabled(activity)){
return "No notifications have been saved yet.\n\nRecording is switched off. Turn it on in the Notification History Service card above.";
}

return "No notifications have been saved yet.";
}

private void showEntries(ArrayList<Entry> entries,long savedTotal){
entriesBox.removeAllViews();

if(entries.isEmpty()){
hidePagination();

if(savedTotal==0){
showMessage(noHistoryMessage());
}else{
showMessage("No notifications match these filters.");
}

return;
}

pageIds.clear();

for(int i=0;i<entries.size();i++){
pageIds.add(Long.valueOf(entries.get(i).record.id));
entriesBox.addView(buildEntryCard(entries.get(i)));
}

updateSelectionUi();
}

private View buildEntryCard(Entry entry){
NotificationHistoryDb.Record r=entry.record;

LinearLayout card=new LinearLayout(activity);
card.setOrientation(LinearLayout.HORIZONTAL);
card.setPadding(dp(12),dp(12),dp(12),dp(12));

GradientDrawable background=new GradientDrawable();
background.setColor(LIGHT_CARD_BG);
background.setStroke(dp(1),LIGHT_CARD_STROKE);
background.setCornerRadius(dp(14));
card.setBackground(background);

if(Build.VERSION.SDK_INT>=21){
card.setElevation(dp(3));
}

// The card sits in a holder together with its hidden delete (X) button
FrameLayout holder=new FrameLayout(activity);
LinearLayout.LayoutParams holderParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
holderParams.bottomMargin=dp(10);
holder.setLayoutParams(holderParams);

ImageView icon=new ImageView(activity);
icon.setScaleType(ImageView.ScaleType.FIT_CENTER);

if(entry.icon!=null){
icon.setImageBitmap(entry.icon);
}else{
icon.setImageResource(android.R.drawable.sym_def_app_icon);
}

LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(36),dp(36));
iconParams.rightMargin=dp(10);
card.addView(icon,iconParams);

LinearLayout body=new LinearLayout(activity);
body.setOrientation(LinearLayout.VERTICAL);

// App name and time
final TextView app=text(r.appName.length()>0?r.appName:r.pkg,12f,true,LIGHT_ACCENT);
app.setSingleLine(true);
app.setEllipsize(TextUtils.TruncateAt.END);
body.addView(app);

final TextView time=text(timeFormat.format(new Date(r.posted)),11f,false,LIGHT_HINT);
body.addView(time);

if(r.kind==NotificationHistoryDb.KIND_ONGOING_FIRST||r.kind==NotificationHistoryDb.KIND_ONGOING_LATEST){
TextView badge=text(r.kind==NotificationHistoryDb.KIND_ONGOING_FIRST?"Ongoing (first seen)":"Ongoing (latest)",10f,true,LIGHT_ACCENT);

GradientDrawable badgeBackground=new GradientDrawable();
badgeBackground.setColor(LIGHT_BADGE_BG);
badgeBackground.setStroke(dp(1),LIGHT_ACCENT);
badgeBackground.setCornerRadius(dp(8));
badge.setBackground(badgeBackground);
badge.setPadding(dp(8),dp(1),dp(8),dp(1));

LinearLayout.LayoutParams badgeParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
badgeParams.topMargin=dp(3);
body.addView(badge,badgeParams);
}

// Title and text
if(r.title.length()>0){
TextView title=text(r.title,13f,true,LIGHT_TEXT);
title.setPadding(0,dp(4),0,0);
body.addView(title);
}

String content=r.bigText.length()>0?r.bigText:r.text;

if(content.length()>0){
final TextView message=text(content,12f,false,LIGHT_SUBTEXT);
message.setPadding(0,dp(2),0,0);
message.setMaxLines(6);
message.setEllipsize(TextUtils.TruncateAt.END);
body.addView(message);

// Tap the card to read a long text in full, tap again to fold it
card.setOnClickListener(new View.OnClickListener(){
private boolean expanded=false;

@Override
public void onClick(View v){
expanded=!expanded;
message.setMaxLines(expanded?Integer.MAX_VALUE:6);
message.setEllipsize(expanded?null:TextUtils.TruncateAt.END);
}
});
}

// The thumbnail only when one exists
if(entry.picture!=null){
ImageView picture=new ImageView(activity);
picture.setImageBitmap(entry.picture);
picture.setAdjustViewBounds(true);
picture.setScaleType(ImageView.ScaleType.FIT_START);
picture.setMaxHeight(dp(150));
picture.setMaxWidth(dp(220));

LinearLayout.LayoutParams pictureParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
pictureParams.topMargin=dp(6);
body.addView(picture,pictureParams);
}

card.addView(body,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

holder.addView(card,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

// ----- Round X button: hidden until the card is held, then fades in -----
TextView xButton=new TextView(activity);
xButton.setText("\u00D7");
xButton.setTextColor(0xFFFFFFFF);
xButton.setTextSize(22f);
xButton.setTypeface(Typeface.DEFAULT_BOLD);
xButton.setGravity(Gravity.CENTER);
xButton.setIncludeFontPadding(false);
xButton.setContentDescription("Delete this notification");
xButton.setBackground(xBackground());
xButton.setAlpha(0f);
xButton.setVisibility(View.GONE);

if(Build.VERSION.SDK_INT>=21){
xButton.setElevation(dp(6));
}

FrameLayout.LayoutParams xParams=new FrameLayout.LayoutParams(dp(34),dp(34),Gravity.TOP|Gravity.END);
xParams.topMargin=dp(8);
xParams.rightMargin=dp(8);
holder.addView(xButton,xParams);

// ----- Round copy button: appears together with the X, right before it (to its left) -----
ImageView copyButton=new ImageView(activity);
copyButton.setImageResource(R.drawable.ic_menu_copy);
copyButton.setScaleType(ImageView.ScaleType.FIT_CENTER);
copyButton.setPadding(dp(8),dp(8),dp(8),dp(8));
copyButton.setContentDescription("Copy this notification");
copyButton.setBackground(copyBackground());
copyButton.setAlpha(0f);
copyButton.setVisibility(View.GONE);

if(Build.VERSION.SDK_INT>=21){
copyButton.setElevation(dp(6));
}

FrameLayout.LayoutParams copyParams=new FrameLayout.LayoutParams(dp(34),dp(34),Gravity.TOP|Gravity.END);
copyParams.topMargin=dp(8);
copyParams.rightMargin=dp(8+34+8);
holder.addView(copyButton,copyParams);

// ----- Selection checkbox: inside the card, bottom-right, 21 dp circle in a larger tap area -----
FrameLayout hit=new FrameLayout(activity);
hit.setVisibility(View.GONE);

if(Build.VERSION.SDK_INT>=21){
hit.setElevation(dp(6));
}

TextView checkbox=new TextView(activity);
checkbox.setTextColor(0xFFFFFFFF);
checkbox.setTextSize(13f);
checkbox.setTypeface(Typeface.DEFAULT_BOLD);
checkbox.setGravity(Gravity.CENTER);
checkbox.setIncludeFontPadding(false);
checkbox.setContentDescription("Select this notification");
hit.addView(checkbox,new FrameLayout.LayoutParams(dp(21),dp(21),Gravity.CENTER));

// 36 dp tap area around the 21 dp circle leaves about 8 dp from the card's right and bottom edges
holder.addView(hit,new FrameLayout.LayoutParams(dp(36),dp(36),Gravity.BOTTOM|Gravity.END));

final CardRef ref=new CardRef();
ref.id=r.id;
ref.hit=hit;
ref.checkbox=checkbox;
ref.card=card;
ref.app=app;
ref.time=time;
ref.padLeft=dp(12);
ref.padTop=dp(12);
ref.padRight=dp(12);
ref.padBottom=dp(12);
holder.setTag(ref);

// The checkbox is a sibling of the card, so tapping it never reaches the card's own click action
hit.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
toggleSelected(ref.id);
}
});

refreshCardSelection(ref);

// Every card must take part in touch events, also those that have nothing to fold open
card.setClickable(true);
card.setOnTouchListener(new HoldToDeleteListener(card,xButton,copyButton,buildCopyText(r),holder,r));

return holder;
}

// The whole text of a notification for the clipboard: title, then the full text (not the 6 line preview)
private String buildCopyText(NotificationHistoryDb.Record r){
StringBuilder out=new StringBuilder();

if(r.title!=null&&r.title.length()>0){
out.append(r.title);
}

String content=(r.bigText!=null&&r.bigText.length()>0)?r.bigText:r.text;

if(content!=null&&content.length()>0){
if(out.length()>0){
out.append("\n");
}
out.append(content);
}

return out.toString();
}

private GradientDrawable copyBackground(){
GradientDrawable oval=new GradientDrawable();
oval.setShape(GradientDrawable.OVAL);
oval.setColor(0xFF1E88E5);
oval.setStroke(dp(2),0xFFFFFFFF);
return oval;
}

private GradientDrawable xBackground(){
GradientDrawable oval=new GradientDrawable();
oval.setShape(GradientDrawable.OVAL);
oval.setColor(0xFFE53935);
oval.setStroke(dp(2),0xFFFFFFFF);
return oval;
}

/**
 * Hold a card for 0.8 s: the X fades in. After the finger is lifted the X stays for 2.5 s and
 * then fades out; tap it during that time to delete the record right away. A normal tap on the
 * card still folds a long text open or shut, and scrolling never shows the X.
 */
private final class HoldToDeleteListener implements View.OnTouchListener{
private final View card;
private final TextView xButton;
private final ImageView copyButton;
private final String copyText;
private final View holder;
private final NotificationHistoryDb.Record record;
private final Handler handler=new Handler(Looper.getMainLooper());
private final int slop;

private boolean visible=false;
private boolean revealedByThisTouch=false;
private float downX;
private float downY;
private long downTime;

private final Runnable reveal=new Runnable(){
@Override
public void run(){
showX();
}
};

private final Runnable fadeOut=new Runnable(){
@Override
public void run(){
hideX();
}
};

HoldToDeleteListener(View card,TextView xButton,ImageView copyButton,String copyText,View holder,NotificationHistoryDb.Record record){
this.card=card;
this.xButton=xButton;
this.copyButton=copyButton;
this.copyText=copyText;
this.holder=holder;
this.record=record;
this.slop=ViewConfiguration.get(activity).getScaledTouchSlop();

xButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
handler.removeCallbacks(fadeOut);
hideX();
confirmDeleteOne(HoldToDeleteListener.this.holder,HoldToDeleteListener.this.record);
}
});

copyButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
copyToClipboard();

// Keep both buttons for another moment so a second tap is still possible
handler.removeCallbacks(fadeOut);
handler.postDelayed(fadeOut,X_FADE_DELAY_MS);
}
});
}

private void copyToClipboard(){
try{
ClipboardManager clipboard=(ClipboardManager)activity.getSystemService(Context.CLIPBOARD_SERVICE);

if(clipboard==null||copyText.length()==0){
Toast.makeText(activity,"Nothing to copy",Toast.LENGTH_SHORT).show();
return;
}

clipboard.setPrimaryClip(ClipData.newPlainText("Notification",copyText));
Toast.makeText(activity,"Notification text copied",Toast.LENGTH_SHORT).show();
}catch(Exception e){
Toast.makeText(activity,"Could not copy the text",Toast.LENGTH_SHORT).show();
}
}

@Override
public boolean onTouch(View v,MotionEvent event){
switch(event.getActionMasked()){
case MotionEvent.ACTION_DOWN:
downX=event.getRawX();
downY=event.getRawY();
downTime=event.getDownTime();
revealedByThisTouch=false;

// A new touch keeps a visible X from fading out under the finger
handler.removeCallbacks(fadeOut);
handler.removeCallbacks(reveal);
handler.postDelayed(reveal,HOLD_TO_REVEAL_MS);
return false;

case MotionEvent.ACTION_MOVE:
if(revealedByThisTouch){
return true;
}

// A finger that moves is scrolling or swiping, not holding
if(Math.abs(event.getRawX()-downX)>slop||Math.abs(event.getRawY()-downY)>slop){
handler.removeCallbacks(reveal);
}

return false;

case MotionEvent.ACTION_UP:
case MotionEvent.ACTION_CANCEL:
handler.removeCallbacks(reveal);

if(visible){
handler.removeCallbacks(fadeOut);
handler.postDelayed(fadeOut,X_FADE_DELAY_MS);
}

if(revealedByThisTouch){
revealedByThisTouch=false;
return true;
}

return false;

default:
return false;
}
}

private void reserveTopRight(boolean on){
Object tag=holder.getTag();

if(tag instanceof CardRef){
CardRef ref=(CardRef)tag;
int pad=on?dp(84):0;
ref.app.setPadding(0,0,pad,0);
ref.time.setPadding(0,0,pad,0);
}
}

private void showX(){
visible=true;
revealedByThisTouch=true;

// Keep the app name and the time clear of the Copy and X buttons at the top-right
reserveTopRight(true);

// A long press also starts the selection mode with this notification selected
startSelectionWith(record.id);

// The card must not treat this touch as a tap, and the list must not scroll away from it
long now=SystemClock.uptimeMillis();
MotionEvent cancel=MotionEvent.obtain(downTime,now,MotionEvent.ACTION_CANCEL,0f,0f,0);
card.onTouchEvent(cancel);
cancel.recycle();

if(card.getParent()!=null){
card.getParent().requestDisallowInterceptTouchEvent(true);
}

try{
card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
}catch(Exception ignored){
}

xButton.animate().cancel();
xButton.setVisibility(View.VISIBLE);
xButton.animate().alpha(1f).setDuration(X_FADE_MS);

copyButton.animate().cancel();
copyButton.setVisibility(View.VISIBLE);
copyButton.animate().alpha(1f).setDuration(X_FADE_MS);
}

private void hideX(){
visible=false;

xButton.animate().cancel();
xButton.animate().alpha(0f).setDuration(X_FADE_MS).withEndAction(new Runnable(){
@Override
public void run(){
if(!visible){
xButton.setVisibility(View.GONE);
reserveTopRight(false);
}
}
});

copyButton.animate().cancel();
copyButton.animate().alpha(0f).setDuration(X_FADE_MS).withEndAction(new Runnable(){
@Override
public void run(){
if(!visible){
copyButton.setVisibility(View.GONE);
}
}
});
}
}

/** The X button: asks first unless the "ask before deleting" box is unchecked. */
private void confirmDeleteOne(final View holder,final NotificationHistoryDb.Record record){
if(!NotificationHistorySettings.isConfirmDelete(activity)){
deleteOne(holder,record.id);
return;
}

String who=record.appName!=null&&record.appName.length()>0?record.appName:record.pkg;
String what=record.title!=null?record.title.trim():"";

if(what.length()>60){
what=what.substring(0,60)+"...";
}

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete this notification?")
.setMessage((who!=null?who:"")+(what.length()>0?"\n"+what:"")+"\n\nIt is deleted from the history. A backup of the database is made first, so it can be restored from the backup list.")
.setPositiveButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
deleteOne(holder,record.id);
}
})
.setNegativeButton("Cancel",null)
.show();
}

private void deleteOne(final View holder,final long id){
new Thread(new Runnable(){
@Override
public void run(){
boolean removed=false;
boolean error=false;

try{
NotificationBackups.create(activity,"before delete");
removed=db.deleteRecord(id);
AppLog.w("[INFO] [NotificationHistory] Single record "+(removed?"deleted":"was already gone")+"...");
}catch(Throwable t){
error=true;
AppLog.w("[ERROR] [NotificationHistory] Single delete failed: "+t.getClass().getSimpleName()+"...");
}

final boolean failed=error;
final boolean existed=removed;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
// Only a real error keeps the card; a record that is already gone is simply taken off the list
if(failed){
Toast.makeText(activity,"Could not delete the notification",Toast.LENGTH_SHORT).show();
return;
}

refreshBackupList();
entriesBox.removeView(holder);
selectedIds.remove(Long.valueOf(id));
pageIds.remove(Long.valueOf(id));

if(selectedIds.isEmpty()){
selectionMode=false;
}

applySelectionViews();
updateSelectionUi();

// The page is read again (quietly) so it fills up from the next page and the page count stays right.
// When nothing is left it shows the right "nothing here" message for the current filters
reloadCurrent(true);

Toast.makeText(activity,existed?"Notification deleted":"Notification was already deleted",Toast.LENGTH_SHORT).show();
refreshSize();
reloadAppFilter();
}
});
}
}).start();
}

// ----- TRIM -----

private void startTrimFromField(){
if(busy){
return;
}
int keep;
try{
keep=Integer.parseInt(trimCountField.getText().toString().trim());
}catch(Exception e){
Toast.makeText(activity,"Enter a valid number of records",Toast.LENGTH_SHORT).show();
return;
}
if(keep<1){
Toast.makeText(activity,"The number must be at least 1",Toast.LENGTH_SHORT).show();
return;
}
final int requestedKeep=keep;
setBusy(true);
new Thread(new Runnable(){
@Override
public void run(){
long total=0;
try{
NotificationHistoryService.flushNow(2000);
total=db.count();
}catch(Throwable ignored){}
final long records=total;
activity.runOnUiThread(new Runnable(){
@Override
public void run(){
setBusy(false);
if(requestedKeep>=records){
Toast.makeText(activity,"Nothing to trim: the history has "+records+(records==1?" record.":" records."),Toast.LENGTH_LONG).show();
return;
}
long deleting=records-requestedKeep;
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Trim history?")
.setMessage("Keep the newest "+requestedKeep+" records and permanently delete "+deleting+" older records and their picture thumbnails?")
.setPositiveButton("TRIM",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
runTrim(requestedKeep);
}
})
.setNegativeButton("Cancel",null)
.show();
}
});
}
}).start();
}

private void runTrim(final int keep){
setBusy(true);
new Thread(new Runnable(){
@Override
public void run(){
int deleted=0;
try{
NotificationBackups.create(activity,"before trim");
deleted=db.trimKeeping(keep);
AppLog.w("[INFO] [NotificationHistory] Trim: "+deleted+" records deleted...");
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Trim failed: "+t.getClass().getSimpleName()+"...");
}
final int count=deleted;
activity.runOnUiThread(new Runnable(){
@Override
public void run(){
setBusy(false);
refreshBackupList();
loadHistory();
Toast.makeText(activity,count==0?"Nothing was deleted":"Deleted "+count+(count==1?" record":" records"),Toast.LENGTH_SHORT).show();
refreshSize();
reloadAppFilter();
}
});
}
}).start();
}

private void setBusy(boolean value){
busy=value;
refreshButton.setEnabled(!value);
refreshButton.setAlpha(value?0.4f:1f);
if(searchButton!=null){searchButton.setEnabled(!value);searchButton.setAlpha(value?0.4f:1f);}
updateSelectionUi();
if(trimButton!=null){trimButton.setEnabled(!value);}
if(trimCountField!=null){trimCountField.setEnabled(!value);}
updatePagerEnabled();

if(!value&&pendingSearchReload){
list.post(new Runnable(){
@Override
public void run(){
if(pendingSearchReload&&!busy){
pendingSearchReload=false;

if(searchActive){
currentPage=0;
lastLimit=currentLimit();
runSearch(searchQuery,0,false);
}
}
}
});
}

if(!value&&pendingReload){
list.post(new Runnable(){
@Override
public void run(){
if(pendingReload&&!busy){
loadHistory();
}
}
});
}
}

// ===================== Card 3: History size, CLEAR HISTORY, GENERATE REPORT =====================

private void buildHistorySection(LinearLayout card){
card.addView(sectionHeading("History size"));

sizeText=text("Calculating...",12f,false,COLOR_SUBTEXT);
card.addView(sizeText);

LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);

Button clear=bigButton("CLEAR HISTORY",COLOR_DANGER);
LinearLayout.LayoutParams clearParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
clearParams.rightMargin=dp(5);
buttons.addView(clear,clearParams);

Button report=bigButton("GENERATE REPORT",COLOR_ACCENT);
LinearLayout.LayoutParams reportParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
reportParams.leftMargin=dp(5);
buttons.addView(report,reportParams);

LinearLayout.LayoutParams buttonsParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
buttonsParams.topMargin=dp(8);
card.addView(buttons,buttonsParams);

TextView trimLabel=text("Reduce the Number of stored Records",12f,false,COLOR_SUBTEXT);
LinearLayout.LayoutParams labelParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
labelParams.topMargin=dp(12);
card.addView(trimLabel,labelParams);

LinearLayout trimRow=new LinearLayout(activity);
trimRow.setOrientation(LinearLayout.HORIZONTAL);
trimRow.setGravity(Gravity.CENTER_VERTICAL);
trimCountField=new EditText(activity);
trimCountField.setSingleLine(true);
trimCountField.setTextSize(14f);
trimCountField.setTextColor(COLOR_TEXT);
trimCountField.setHintTextColor(COLOR_HINT);
trimCountField.setInputType(InputType.TYPE_CLASS_NUMBER);
trimCountField.setHint("Number of records to keep");
trimCountField.setPadding(dp(10),0,dp(10),0);
GradientDrawable inputBg=new GradientDrawable();
inputBg.setColor(COLOR_SPINNER_BG);
inputBg.setCornerRadius(dp(8));
inputBg.setStroke(dp(1),COLOR_ACCENT);
trimCountField.setBackground(inputBg);
trimCountField.setText(String.valueOf(RECENT_OPTIONS[Math.max(0,Math.min(lastRecentPosition,RECENT_OPTIONS.length-1))]));
LinearLayout.LayoutParams inputParams=new LinearLayout.LayoutParams(0,dp(42),1f);
inputParams.rightMargin=dp(8);
trimRow.addView(trimCountField,inputParams);
trimButton=bigButton("TRIM",COLOR_DANGER);
trimRow.addView(trimButton,new LinearLayout.LayoutParams(dp(100),dp(50)));
LinearLayout.LayoutParams trimParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
trimParams.topMargin=dp(-3);
card.addView(trimRow,trimParams);

clear.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmClear();
}
});

report.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startReport();
}
});

trimButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startTrimFromField();
}
});

card.addView(divider());
buildConfirmDeleteCheck(card);
card.addView(divider());
buildBackupSection(card);
}

// ===================== Confirm before deleting + database backups =====================

private CheckBox confirmDeleteCheck;
private LinearLayout backupBox;
private File pendingExportFile;

private void buildConfirmDeleteCheck(LinearLayout card){
confirmDeleteCheck=newCheckBox("Ask before deleting a notification (X button and DELETE button)");
confirmDeleteCheck.setChecked(NotificationHistorySettings.isConfirmDelete(activity));
confirmDeleteCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(!binding){
NotificationHistorySettings.setConfirmDelete(activity,checked);
}
}
});
card.addView(confirmDeleteCheck);
}

private void buildBackupSection(LinearLayout card){
card.addView(sectionHeading("Database backups"));

TextView hint=text("A zipped copy of the database is made in the background before a notification is deleted, the history is cleared or trimmed, or a backup is restored. The newest "+NotificationBackups.MAX_BACKUPS+" are kept.",11f,false,COLOR_HINT);
card.addView(hint);

HorizontalScrollView scroller=new HorizontalScrollView(activity);
scroller.setHorizontalScrollBarEnabled(true);
scroller.setFillViewport(false);

backupBox=new LinearLayout(activity);
backupBox.setOrientation(LinearLayout.VERTICAL);
scroller.addView(backupBox,new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout.LayoutParams scrollParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
scrollParams.topMargin=dp(6);
card.addView(scroller,scrollParams);
}

/** One text size for every line: the largest (12 down to 9 sp) that lets a whole line fit this screen; narrower screens scroll sideways. */
private float backupTextSp(String sample){
android.util.DisplayMetrics metrics=activity.getResources().getDisplayMetrics();
float available=metrics.widthPixels-list.getPaddingLeft()-list.getPaddingRight()-dp(10)*2-dp(24);
Paint paint=new Paint();
paint.setTypeface(Typeface.MONOSPACE);

for(float sp=12f;sp>9f;sp-=0.5f){
paint.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP,sp,metrics));

if(paint.measureText(sample)<=available){
return sp;
}
}

return 9f;
}

public void refreshBackupList(){
if(backupBox==null){
return;
}

new Thread(new Runnable(){
@Override
public void run(){
final ArrayList<NotificationBackups.Item> items=NotificationBackups.list(activity);

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
showBackupList(items);
}
});
}
}).start();
}

private void showBackupList(ArrayList<NotificationBackups.Item> items){
backupBox.removeAllViews();

if(items.isEmpty()){
backupBox.addView(text("No backups yet.",12f,false,COLOR_SUBTEXT));
return;
}

float sp=backupTextSp("01. NH20261213115341003 [ Restore ] [ Export ] [ Delete ]");

for(int i=0;i<items.size();i++){
final NotificationBackups.Item item=items.get(i);
String number=String.format(Locale.US,"%02d. ",i+1);
String line=number+item.label+" [ Restore ] [ Export ] [ Delete ]";

SpannableString span=new SpannableString(line);
int at=number.length()+item.label.length();
final int restoreStart=line.indexOf("Restore",at);
final int exportStart=line.indexOf("Export",at);
final int deleteStart=line.indexOf("Delete",at);

linkSpan(span,restoreStart,"Restore".length(),COLOR_ACCENT,new Runnable(){
@Override
public void run(){
confirmRestore(item);
}
});
linkSpan(span,exportStart,"Export".length(),COLOR_ACCENT,new Runnable(){
@Override
public void run(){
startExport(item);
}
});
linkSpan(span,deleteStart,"Delete".length(),COLOR_DANGER,new Runnable(){
@Override
public void run(){
confirmDeleteBackup(item);
}
});

TextView row=new TextView(activity);
row.setText(span);
row.setTypeface(Typeface.MONOSPACE);
row.setTextSize(TypedValue.COMPLEX_UNIT_SP,sp);
row.setTextColor(COLOR_SUBTEXT);
row.setSingleLine(true);
row.setHorizontallyScrolling(true);
row.setMovementMethod(LinkMovementMethod.getInstance());
row.setHighlightColor(0x00000000);
row.setPadding(0,dp(7),dp(4),dp(7));
backupBox.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));
}
}

private void linkSpan(SpannableString span,int start,int length,final int color,final Runnable action){
if(start<0){
return;
}

span.setSpan(new ClickableSpan(){
@Override
public void onClick(View widget){
action.run();
}

@Override
public void updateDrawState(TextPaint ds){
ds.setColor(color);
ds.setUnderlineText(true);
}
},start,start+length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}

private void confirmRestore(final NotificationBackups.Item item){
if(busy){
return;
}

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Restore "+item.label+"?")
.setMessage("The history is replaced by this backup. A backup of the current history is made first.")
.setPositiveButton("RESTORE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
runRestore(item);
}
})
.setNegativeButton("Cancel",null)
.show();
}

private void runRestore(final NotificationBackups.Item item){
setBusy(true);

new Thread(new Runnable(){
@Override
public void run(){
final boolean ok=NotificationBackups.restore(activity,item.file);

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
selectedIds.clear();
selectionMode=false;
selectedFilterPackage=null;
setBusy(false);
refreshBackupList();
loadHistory();
refreshSize();
reloadAppFilter();
Toast.makeText(activity,ok?"Backup restored":"Could not restore the backup",Toast.LENGTH_LONG).show();
}
});
}
}).start();
}

private void confirmDeleteBackup(final NotificationBackups.Item item){
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete backup?")
.setMessage("Permanently delete "+item.label+"? This cannot be undone.")
.setPositiveButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
boolean gone=item.file.delete();
refreshBackupList();
Toast.makeText(activity,gone?"Backup deleted":"Could not delete the backup",Toast.LENGTH_SHORT).show();
}
})
.setNegativeButton("Cancel",null)
.show();
}

private void startExport(NotificationBackups.Item item){
pendingExportFile=item.file;

try{
Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("application/zip");
intent.putExtra(Intent.EXTRA_TITLE,item.label+".zip");
activity.startActivityForResult(intent,REQUEST_SAVE_BACKUP);
}catch(Exception e){
Toast.makeText(activity,"Could not open the save dialog",Toast.LENGTH_SHORT).show();
}
}

/** Called by MainActivity with the place the user picked for the exported backup (null if nothing was picked). */
public void onBackupDestinationPicked(final Uri uri){
final File file=pendingExportFile;
pendingExportFile=null;

if(uri==null||file==null){
return;
}

new Thread(new Runnable(){
@Override
public void run(){
final boolean ok=NotificationBackups.exportTo(activity,file,uri);

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
Toast.makeText(activity,ok?"Backup exported":"Could not export the backup",Toast.LENGTH_LONG).show();
}
});
}
}).start();
}

/** Counts the records and measures the database and the pictures on a background thread. */
public void refreshSize(){
new Thread(new Runnable(){
@Override
public void run(){
String result;

try{
long records=db.count();
long database=db.databaseBytes();
long pictures=db.picturesBytes();
int pictureFiles=db.pictureCount();
boolean pictureFeature=NotificationHistorySettings.isSavePictures(activity)||pictureFiles>0;

StringBuilder sb=new StringBuilder();
sb.append(records).append(records==1?" record":" records");
sb.append("  -  ").append(NotificationHistoryDb.formatBytes(database+pictures));

if(pictureFeature){
sb.append("\nDatabase: ").append(NotificationHistoryDb.formatBytes(database));
sb.append("\nPictures: ").append(NotificationHistoryDb.formatBytes(pictures));
sb.append(" (").append(pictureFiles).append(pictureFiles==1?" file)":" files)");
}

result=sb.toString();
}catch(Throwable t){
result="Could not read the history size.";
}

final String shown=result;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
sizeText.setText(shown);
}
});
}
}).start();
}

// ----- CLEAR HISTORY -----

private void confirmClear(){
if(busy){
return;
}

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Clear history?")
.setMessage("This permanently deletes all records, all picture thumbnails and the saved app icons. Your settings and the app selection are not changed.")
.setPositiveButton("CLEAR HISTORY",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
runClear();
}
})
.setNegativeButton("Cancel",null)
.show();
}

private void runClear(){
setBusy(true);

new Thread(new Runnable(){
@Override
public void run(){
boolean ok=true;

try{
NotificationBackups.create(activity,"before clear");
// Ongoing notifications that are showing right now start a new pair afterwards
NotificationHistoryService.dropAllOngoing(2000);
db.clearAll();
AppLog.w("[INFO] [NotificationHistory] History cleared by the user...");
}catch(Throwable t){
ok=false;
AppLog.w("[ERROR] [NotificationHistory] Clear failed: "+t.getClass().getSimpleName()+"...");
}

final boolean success=ok;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
setBusy(false);
refreshBackupList();
loadHistory();
Toast.makeText(activity,success?"History cleared":"Could not clear the history",Toast.LENGTH_SHORT).show();
refreshSize();
reloadAppFilter();
}
});
}
}).start();
}

// ----- GENERATE REPORT -----

private void startReport(){
if(busy){
return;
}

setBusy(true);

new Thread(new Runnable(){
@Override
public void run(){
long total=0;

try{
NotificationHistoryService.flushNow(2000);
total=db.count();
}catch(Throwable ignored){
}

final long records=total;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
setBusy(false);

if(records==0){
Toast.makeText(activity,"There are no records to put in a report",Toast.LENGTH_SHORT).show();
return;
}

try{
Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("text/html");
intent.putExtra(Intent.EXTRA_TITLE,NotificationHistoryReport.suggestedName());

activity.startActivityForResult(intent,REQUEST_SAVE_REPORT);
}catch(Exception e){
AppLog.w("[ERROR] [NotificationHistory] Could not open the save dialog: "+e.getClass().getSimpleName()+"...");
Toast.makeText(activity,"Could not open the save dialog",Toast.LENGTH_SHORT).show();
}
}
});
}
}).start();
}

/** Called by MainActivity with the place the user picked for the report (null if nothing was picked). */
public void onReportDestinationPicked(final Uri uri){
if(uri==null){
return;
}

setBusy(true);
Toast.makeText(activity,"Generating the report...",Toast.LENGTH_SHORT).show();

new Thread(new Runnable(){
@Override
public void run(){
String message;

try{
NotificationHistoryService.flushNow(2000);

int count=NotificationHistoryReport.writeTo(activity,uri);

AppLog.w("[INFO] [NotificationHistory] Report saved ("+count+" records)...");
message="Report saved ("+count+(count==1?" record)":" records)");
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Saving the report failed: "+t.getClass().getSimpleName()+": "+t.getMessage()+"...");
message="Could not save the report";

// A half written report is no use: the file the picker made is removed again
try{
android.provider.DocumentsContract.deleteDocument(activity.getContentResolver(),uri);
}catch(Throwable ignored){
}
}

final String toastText=message;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
setBusy(false);
Toast.makeText(activity,toastText,Toast.LENGTH_LONG).show();
}
});
}
}).start();
}

// ===================== Card 4: Recording settings =====================

private void buildSettingsSection(LinearLayout card){
card.addView(sectionHeading("Recording Settings"));

// Maximum number of stored records
card.addView(text("Maximum stored records",12f,false,COLOR_SUBTEXT));
card.addView(text(
NotificationHistorySettings.MIN_MAX_RECORDS+" - 1,000,000. When the limit is exceeded the oldest records are deleted first. An ongoing notification uses 2 records.",
10f,false,COLOR_HINT
));

maxField=new EditText(activity);
maxField.setInputType(InputType.TYPE_CLASS_NUMBER);
maxField.setSingleLine(true);
maxField.setGravity(Gravity.CENTER);
maxField.setTextSize(13f);
maxField.setTextColor(COLOR_TEXT);
maxField.setHintTextColor(COLOR_HINT);
maxField.setImeOptions(EditorInfo.IME_ACTION_DONE);
maxField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
maxField.setPadding(dp(6),0,dp(6),0);

GradientDrawable fieldBackground=new GradientDrawable();
fieldBackground.setColor(0xFF0E2336);
fieldBackground.setStroke(dp(1),COLOR_DIVIDER);
fieldBackground.setCornerRadius(dp(8));
maxField.setBackground(fieldBackground);

// The number is applied only when UPDATE is tapped, never while the user types,
// so a half-typed number can never delete anything
LinearLayout maxRow=new LinearLayout(activity);
maxRow.setOrientation(LinearLayout.HORIZONTAL);
maxRow.setGravity(Gravity.CENTER_VERTICAL);

maxRow.addView(maxField,new LinearLayout.LayoutParams(dp(120),dp(40)));

maxUpdate=smallButton("UPDATE",COLOR_ACCENT);
LinearLayout.LayoutParams updateParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(40));
updateParams.leftMargin=dp(8);
maxRow.addView(maxUpdate,updateParams);

LinearLayout.LayoutParams maxRowParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
maxRowParams.topMargin=dp(6);
card.addView(maxRow,maxRowParams);

// The keyboard's Done key only closes the keyboard
maxField.setOnEditorActionListener(new android.widget.TextView.OnEditorActionListener(){
@Override
public boolean onEditorAction(android.widget.TextView v,int actionId,android.view.KeyEvent event){
if(actionId==EditorInfo.IME_ACTION_DONE){
maxField.clearFocus();
return false;
}

return false;
}
});

maxUpdate.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
commitMaxRecords();
maxField.clearFocus();

try{
android.view.inputmethod.InputMethodManager imm=(android.view.inputmethod.InputMethodManager)activity.getSystemService(Context.INPUT_METHOD_SERVICE);
imm.hideSoftInputFromWindow(maxField.getWindowToken(),0);
}catch(Exception ignored){
}
}
});

card.addView(divider());

// Save notification pictures
LinearLayout pictureRow=new LinearLayout(activity);
pictureRow.setOrientation(LinearLayout.HORIZONTAL);
pictureRow.setGravity(Gravity.CENTER_VERTICAL);

picturesSwitch=new Switch(activity);
tintSwitch(picturesSwitch);
pictureRow.addView(picturesSwitch);

TextView pictureCaption=text("Save notification pictures",12f,false,COLOR_SUBTEXT);
LinearLayout.LayoutParams pictureCaptionParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
pictureCaptionParams.leftMargin=dp(8);
pictureRow.addView(pictureCaption,pictureCaptionParams);

card.addView(pictureRow);

card.addView(text(
"Takes the big picture (or the large icon) from the notification itself, shrinks it and keeps a small WebP thumbnail in the app's private storage. Nothing is downloaded. A picture that is only a link is not saved.",
10f,false,COLOR_HINT
));

picturesSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

NotificationHistorySettings.setSavePictures(activity,checked);
refreshSize();
}
});

}

// ===================== One card: apps, phrase filter, recording settings, history size =====================

private CheckBox phraseFilterCheck;
private Switch lockCheck;
private CheckBox duplicateCheck;
private LinearLayout phraseList;
private Button phraseDelete;
private AlertPhraseSection alertSection;
private final HashSet<String> selectedPhrases=new HashSet<String>();

private TextView sectionHeading(String title){
TextView heading=text(title,13f,true,COLOR_TEXT);
heading.setPadding(0,0,0,dp(8));
return heading;
}

private CheckBox newCheckBox(String label){
CheckBox box=new CheckBox(activity);
box.setText(label);
box.setTextColor(COLOR_SUBTEXT);
box.setTextSize(12f);
box.setButtonTintList(ColorStateList.valueOf(COLOR_ACCENT));
return box;
}

private void buildRecordingCard(){
LinearLayout card=newCard(null);

buildAppsSection(card);
card.addView(divider());

buildFilterSection(card);
card.addView(divider());

alertSection=new AlertPhraseSection(activity);
alertSection.build(card);
card.addView(divider());

buildSettingsSection(card);
card.addView(divider());

buildHistorySection(card);
}

private void buildAppsSection(LinearLayout card){
Button apps=bigButton("CHOOSE APPS TO RECORD",COLOR_ACCENT);
card.addView(apps,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

apps.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showAppsPopup();
}
});
}

private void buildFilterSection(LinearLayout card){
card.addView(sectionHeading("Filter Out Notification by Phrase"));

phraseFilterCheck=newCheckBox("Filter out notifications that contain a phrase");
card.addView(phraseFilterCheck);

card.addView(text(
"A notification is not recorded when any part of it (app name, title, text, lines, messages) contains one of the phrases below. Upper and lower case do not matter. To need several phrases at once, join them with &&& (for example Dog&&&Cat&&&Sheep): the notification is only blocked when it contains Dog AND Cat AND Sheep (all of them, not just one).",
10f,false,COLOR_HINT
));

phraseFilterCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

NotificationHistorySettings.setPhraseFilterOn(activity,checked);
}
});

// The phrases: a box that scrolls
LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);

GradientDrawable boxBackground=new GradientDrawable();
// A darker box with its own blue-teal tint (the border is as before)
boxBackground.setColor(0xFF0F2432);
boxBackground.setStroke(dp(1),0xFF5B93B5);
boxBackground.setCornerRadius(dp(8));
box.setBackground(boxBackground);

// A box that keeps the drag for itself: while its list can scroll, the page does not (this also works when
// the finger starts on a row, which the old touch listener missed)
android.widget.ScrollView scroll=new android.widget.ScrollView(activity){
@Override
public boolean dispatchTouchEvent(MotionEvent event){
int action=event.getActionMasked();

if(getParent()!=null){
if(action==MotionEvent.ACTION_DOWN||action==MotionEvent.ACTION_MOVE){
if(canScrollVertically(-1)||canScrollVertically(1)){
getParent().requestDisallowInterceptTouchEvent(true);
}
}else if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
getParent().requestDisallowInterceptTouchEvent(false);
}
}

return super.dispatchTouchEvent(event);
}
};
phraseList=new LinearLayout(activity);
phraseList.setOrientation(LinearLayout.VERTICAL);
phraseList.setPadding(dp(6),dp(4),dp(6),dp(4));
scroll.addView(phraseList);

box.addView(scroll,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(150)));

LinearLayout.LayoutParams boxParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
boxParams.topMargin=dp(6);
card.addView(box,boxParams);

// ADD and DELETE
LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);

Button add=bigButton("ADD",COLOR_ACCENT);
LinearLayout.LayoutParams addParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
addParams.rightMargin=dp(5);
buttons.addView(add,addParams);

phraseDelete=bigButton("DELETE",COLOR_DANGER);
LinearLayout.LayoutParams deleteParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
deleteParams.leftMargin=dp(5);
buttons.addView(phraseDelete,deleteParams);

LinearLayout.LayoutParams buttonsParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
buttonsParams.topMargin=dp(8);
card.addView(buttons,buttonsParams);

add.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showPhraseDialog(null);
}
});

phraseDelete.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
confirmDeletePhrases();
}
});

// Duplicates
duplicateCheck=newCheckBox("Filter out duplicate notifications");
LinearLayout.LayoutParams duplicateParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
duplicateParams.topMargin=dp(8);
card.addView(duplicateCheck,duplicateParams);

card.addView(text(
"A notification with the same app, title and text as one recorded in the last minute (for example the same outgoing message) is not recorded again. If the earlier copy has no picture and the new one has (like WhatsApp sends them), the picture is added to the recorded one instead.",
10f,false,COLOR_HINT
));

duplicateCheck.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(binding){
return;
}

NotificationHistorySettings.setFilterDuplicates(activity,checked);
}
});

refreshPhraseList();
}

private void refreshPhraseList(){
if(phraseList==null){
return;
}

phraseList.removeAllViews();

ArrayList<String> phrases=NotificationHistorySettings.getPhrases(activity);

// A phrase that is gone cannot stay selected
selectedPhrases.retainAll(phrases);

if(phrases.isEmpty()){
TextView empty=text("Nothing has been added yet. Tap ADD to add your first phrase to filter out.",12f,false,COLOR_HINT);
empty.setGravity(Gravity.CENTER);
empty.setPadding(dp(8),dp(28),dp(8),dp(28));
phraseList.addView(empty);
}else{
for(int i=0;i<phrases.size();i++){
final String phrase=phrases.get(i);

LinearLayout row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);

final CheckBox pick=newCheckBox("");
pick.setChecked(selectedPhrases.contains(phrase));
pick.setPadding(0,0,0,0);
pick.setMinWidth(0);
pick.setMinimumWidth(0);
pick.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton button,boolean checked){
if(checked){
selectedPhrases.add(phrase);
}else{
selectedPhrases.remove(phrase);
}

updatePhraseButtons();
}
});
row.addView(pick,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

TextView label=text(phrase,12f,false,COLOR_TEXT);
label.setPadding(dp(4),dp(6),dp(4),dp(6));
label.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
pick.setChecked(!pick.isChecked());
}
});
row.addView(label,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

ImageView edit=new ImageView(activity);
edit.setImageResource(R.drawable.ic_edit_pencil);
edit.setColorFilter(COLOR_ACCENT);
edit.setPadding(dp(8),dp(8),dp(8),dp(8));
edit.setContentDescription("Edit phrase");
edit.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showPhraseDialog(phrase);
}
});
row.addView(edit,new LinearLayout.LayoutParams(dp(38),dp(38)));

phraseList.addView(row);
}
}

updatePhraseButtons();
}

private void updatePhraseButtons(){
if(phraseDelete!=null){
boolean any=!selectedPhrases.isEmpty();
phraseDelete.setEnabled(any);
phraseDelete.setAlpha(any?1f:0.5f);
}
}

// A dialog title in the color of the DELETE button
private CharSequence coloredTitle(String title){
android.text.SpannableString text=new android.text.SpannableString(title);
text.setSpan(new android.text.style.ForegroundColorSpan(COLOR_DANGER),0,title.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
return text;
}

/** existing == null: a new phrase is added; otherwise that phrase is edited. */
private void showPhraseDialog(final String existing){
final EditText input=new EditText(activity);
input.setSingleLine(true);
input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
input.setHint("Phrase");

// The dialog is dark: the typed text has the color of the hint (#8EA7BB), and a light underline
input.setTextColor(0xFF8EA7BB);
input.setHintTextColor(0xFF8EA7BB);

if(Build.VERSION.SDK_INT>=21){
input.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF18C8D0));
}

if(existing!=null){
input.setText(existing);
input.setSelection(existing.length());
}

LinearLayout box=new LinearLayout(activity);
box.setPadding(dp(20),dp(8),dp(20),0);
box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

final AlertDialog dialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle(coloredTitle(existing==null?"Add phrase":"Edit phrase"))
.setView(box)
.setPositiveButton(existing==null?"ADD":"SAVE",null)
.setNegativeButton("CANCEL",null)
.create();

dialog.setOnShowListener(new DialogInterface.OnShowListener(){
@Override
public void onShow(DialogInterface d){
// Set here, so a wrong entry does not close the dialog
dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
String phrase=input.getText().toString().trim();

if(phrase.length()==0){
input.setError("Type a phrase");
return;
}

boolean ok=existing==null
?NotificationHistorySettings.addPhrase(activity,phrase)
:NotificationHistorySettings.replacePhrase(activity,existing,phrase);

if(!ok){
input.setError("That phrase is already in the list");
return;
}

if(existing!=null&&selectedPhrases.remove(existing)){
selectedPhrases.add(phrase);
}

refreshPhraseList();
dialog.dismiss();
Toast.makeText(activity,existing==null?"Phrase added":"Phrase changed",Toast.LENGTH_SHORT).show();
}
});
}
});

dialog.show();

if(dialog.getWindow()!=null){
dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
}
}

private void confirmDeletePhrases(){
if(selectedPhrases.isEmpty()){
return;
}

final ArrayList<String> toDelete=new ArrayList<String>(selectedPhrases);

String message=toDelete.size()==1
?"Delete this phrase?\n\n"+toDelete.get(0)
:"Delete the "+toDelete.size()+" selected phrases?";

new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete")
.setMessage(message)
.setPositiveButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
NotificationHistorySettings.deletePhrases(activity,toDelete);
selectedPhrases.clear();
refreshPhraseList();
Toast.makeText(activity,"Deleted",Toast.LENGTH_SHORT).show();
}
})
.setNegativeButton("CANCEL",null)
.show();
}

private void commitMaxRecords(){
int value=-1;

try{
value=Integer.parseInt(maxField.getText().toString().trim());
}catch(Exception ignored){
}

if(value<NotificationHistorySettings.MIN_MAX_RECORDS||value>NotificationHistorySettings.MAX_MAX_RECORDS){
Toast.makeText(
activity,
"Enter a number from "+NotificationHistorySettings.MIN_MAX_RECORDS+" to 1,000,000",
Toast.LENGTH_SHORT
).show();

// Back to the value that is in use
maxField.setText(String.valueOf(NotificationHistorySettings.getMaxRecords(activity)));
return;
}

NotificationHistorySettings.setMaxRecords(activity,value);
maxField.setText(String.valueOf(NotificationHistorySettings.getMaxRecords(activity)));
Toast.makeText(activity,"Maximum stored records updated",Toast.LENGTH_SHORT).show();
}

/** Shows the saved settings in the controls without triggering their listeners. */
private void bindSettings(){
binding=true;

serviceSwitch.setChecked(NotificationHistorySettings.isServiceEnabled(activity));
picturesSwitch.setChecked(NotificationHistorySettings.isSavePictures(activity));

if(lockCheck!=null){
lockCheck.setChecked(NotificationHistorySettings.isRequireUnlock(activity));
}

if(confirmDeleteCheck!=null){
confirmDeleteCheck.setChecked(NotificationHistorySettings.isConfirmDelete(activity));
}
maxField.setText(String.valueOf(NotificationHistorySettings.getMaxRecords(activity)));

if(phraseFilterCheck!=null){
phraseFilterCheck.setChecked(NotificationHistorySettings.isPhraseFilterOn(activity));
duplicateCheck.setChecked(NotificationHistorySettings.isFilterDuplicates(activity));
}

refreshPhraseList();
if(alertSection!=null){
alertSection.refresh();
}

binding=false;
}

// ===================== Apps popup =====================

private static final class AppRow{
String pkg;
String name;
}

private void showAppsPopup(){
final LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(12),dp(8),dp(12),0);

final TextView status=text("Loading apps...",12f,false,COLOR_HINT);
status.setPadding(dp(4),dp(8),dp(4),dp(8));
box.addView(status);

final ListView listView=new ListView(activity);
listView.setDivider(new ColorDrawable(COLOR_DIVIDER));
listView.setDividerHeight(1);
listView.setVisibility(View.GONE);

int screenHeight=activity.getResources().getDisplayMetrics().heightPixels;
box.addView(listView,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,Math.max(dp(200),Math.round(screenHeight*0.5f))));

LinearLayout buttons=new LinearLayout(activity);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setGravity(Gravity.CENTER);
buttons.setPadding(0,dp(8),0,dp(4));

final Button selectAll=smallButton("SELECT ALL",COLOR_ACCENT);
final Button selectNone=smallButton("SELECT NONE",0xFFE4EAF0);

LinearLayout.LayoutParams allParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(38));
allParams.rightMargin=dp(8);
buttons.addView(selectAll,allParams);

LinearLayout.LayoutParams noneParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(38));
noneParams.leftMargin=dp(8);
buttons.addView(selectNone,noneParams);

box.addView(buttons);

selectAll.setEnabled(false);
selectNone.setEnabled(false);

final AppsAdapter adapter=new AppsAdapter();
listView.setAdapter(adapter);

AlertDialog dialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Apps to record")
.setView(box)
.setPositiveButton("DONE",null)
.create();

// The screen turned while the popup is open: the list gets half of the new screen height
final ScreenTurnWatcher listSizer=ScreenTurnWatcher.start(activity,new Runnable(){
@Override
public void run(){
int height=Math.max(dp(200),Math.round(activity.getResources().getDisplayMetrics().heightPixels*0.5f));
ViewGroup.LayoutParams lp=listView.getLayoutParams();

if(lp!=null){
lp.height=height;
listView.setLayoutParams(lp);
}
}
});

dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface d){
listSizer.stop();

adapter.shutdown();
}
});

dialog.show();

// The list of installed apps is read on a background thread, only now that the popup is open
new Thread(new Runnable(){
@Override
public void run(){
final ArrayList<AppRow> rows=new ArrayList<AppRow>();

try{
PackageManager pm=activity.getPackageManager();
List<ApplicationInfo> installed=pm.getInstalledApplications(0);

for(int i=0;i<installed.size();i++){
ApplicationInfo info=installed.get(i);
AppRow row=new AppRow();
row.pkg=info.packageName;

CharSequence label=null;

try{
label=pm.getApplicationLabel(info);
}catch(Exception ignored){
}

row.name=label==null||label.toString().trim().length()==0?info.packageName:label.toString().trim();
rows.add(row);
}
}catch(Throwable t){
AppLog.w("[ERROR] [NotificationHistory] Could not read the installed apps: "+t.getClass().getSimpleName()+"...");
}

Collections.sort(rows,new Comparator<AppRow>(){
@Override
public int compare(AppRow a,AppRow b){
int r=a.name.compareToIgnoreCase(b.name);
return r!=0?r:a.pkg.compareTo(b.pkg);
}
});

final HashSet<String> excluded=NotificationHistorySettings.getExcluded(activity);

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(adapter.isShutdown()){
return;
}

adapter.setData(rows,excluded);
status.setVisibility(rows.isEmpty()?View.VISIBLE:View.GONE);
status.setText("No apps found.");
listView.setVisibility(rows.isEmpty()?View.GONE:View.VISIBLE);
selectAll.setEnabled(!rows.isEmpty());
selectNone.setEnabled(!rows.isEmpty());
}
});
}
}).start();

selectAll.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
// Every app is checked: nothing is excluded
adapter.selectAll();
NotificationHistoryService.notifySettingsChanged();
}
});

selectNone.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
adapter.selectNone();
NotificationHistoryService.notifySettingsChanged();
}
});
}

private final class AppsAdapter extends BaseAdapter{

private ArrayList<AppRow> rows=new ArrayList<AppRow>();
private HashSet<String> excluded=new HashSet<String>();
private boolean shutdown=false;

private final ExecutorService iconLoader=Executors.newSingleThreadExecutor();
private final LruCache<String,Bitmap> iconCache=new LruCache<String,Bitmap>(80);
private final int iconSize=dp(36);

void setData(ArrayList<AppRow> newRows,HashSet<String> newExcluded){
rows=newRows;
excluded=newExcluded;
notifyDataSetChanged();
}

boolean isShutdown(){
return shutdown;
}

void shutdown(){
shutdown=true;
iconLoader.shutdownNow();
iconCache.evictAll();
}

void selectAll(){
excluded=new HashSet<String>();
NotificationHistorySettings.replaceExcluded(activity,excluded);
notifyDataSetChanged();
}

void selectNone(){
// Keeps apps that are excluded but no longer installed, and adds every app of the list
HashSet<String> all=new HashSet<String>(excluded);

for(int i=0;i<rows.size();i++){
all.add(rows.get(i).pkg);
}

excluded=all;
NotificationHistorySettings.replaceExcluded(activity,excluded);
notifyDataSetChanged();
}

@Override
public int getCount(){
return rows.size();
}

@Override
public Object getItem(int position){
return rows.get(position);
}

@Override
public long getItemId(int position){
return position;
}

@Override
public View getView(int position,View convertView,ViewGroup parent){
LinearLayout row;
ImageView icon;
TextView name;
CheckBox check;

if(convertView==null){
row=new LinearLayout(activity);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(dp(4),dp(6),dp(4),dp(6));

icon=new ImageView(activity);
row.addView(icon,new LinearLayout.LayoutParams(iconSize,iconSize));

name=text("",13f,false,COLOR_TEXT);
name.setSingleLine(true);
name.setEllipsize(TextUtils.TruncateAt.END);

LinearLayout.LayoutParams nameParams=new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f);
nameParams.leftMargin=dp(10);
nameParams.rightMargin=dp(6);
row.addView(name,nameParams);

check=new CheckBox(activity);
check.setFocusable(false);
check.setClickable(false);

if(Build.VERSION.SDK_INT>=21){
check.setButtonTintList(new ColorStateList(
new int[][]{new int[]{android.R.attr.state_checked},new int[]{}},
new int[]{COLOR_ACCENT,COLOR_HINT}
));
}

row.addView(check);
}else{
row=(LinearLayout)convertView;
icon=(ImageView)row.getChildAt(0);
name=(TextView)row.getChildAt(1);
check=(CheckBox)row.getChildAt(2);
}

final AppRow app=rows.get(position);

name.setText(app.name);
check.setChecked(!excluded.contains(app.pkg));

// A tap anywhere on the row ticks or unticks the app; the change applies at once
row.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
boolean nowExcluded=!excluded.contains(app.pkg);

if(nowExcluded){
excluded.add(app.pkg);
}else{
excluded.remove(app.pkg);
}

NotificationHistorySettings.setExcluded(activity,app.pkg,nowExcluded);
NotificationHistoryService.notifySettingsChanged();
notifyDataSetChanged();
}
});

bindIcon(icon,app.pkg);

return row;
}

private void bindIcon(final ImageView view,final String pkg){
view.setTag(pkg);

Bitmap cached=iconCache.get(pkg);

if(cached!=null){
view.setImageBitmap(cached);
return;
}

view.setImageResource(android.R.drawable.sym_def_app_icon);

if(shutdown){
return;
}

try{
iconLoader.execute(new Runnable(){
@Override
public void run(){
Bitmap bitmap=null;

try{
Drawable drawable=activity.getPackageManager().getApplicationIcon(pkg);
bitmap=toBitmap(drawable,iconSize);
}catch(Throwable ignored){
}

if(bitmap==null){
return;
}

iconCache.put(pkg,bitmap);

final Bitmap result=bitmap;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
if(!shutdown&&pkg.equals(view.getTag())){
view.setImageBitmap(result);
}
}
});
}
});
}catch(Exception ignored){
}
}
}

private Bitmap toBitmap(Drawable drawable,int size){
if(drawable==null){
return null;
}

Bitmap bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888);
Canvas canvas=new Canvas(bitmap);
drawable.setBounds(0,0,size,size);
drawable.draw(canvas);
return bitmap;
}

// ===================== Blurred background =====================

/** A view that only draws a (low resolution) bitmap stretched over its whole area. */
private static final class BlurBackgroundView extends View{
private Bitmap bitmap;
private final Paint paint=new Paint(Paint.FILTER_BITMAP_FLAG|Paint.ANTI_ALIAS_FLAG);
private final Rect src=new Rect();
private final Rect dst=new Rect();

BlurBackgroundView(Context context){
super(context);
}

void setBitmap(Bitmap value){
bitmap=value;
invalidate();
}

// Takes the size of its parent but never asks for any size of its own,
// so it can never make the list taller
@Override
protected void onMeasure(int widthSpec,int heightSpec){
int w=View.MeasureSpec.getMode(widthSpec)==View.MeasureSpec.EXACTLY?View.MeasureSpec.getSize(widthSpec):0;
int h=View.MeasureSpec.getMode(heightSpec)==View.MeasureSpec.EXACTLY?View.MeasureSpec.getSize(heightSpec):0;
setMeasuredDimension(w,h);
}

@Override
protected void onDraw(Canvas canvas){
if(bitmap==null||bitmap.isRecycled()){
return;
}

src.set(0,0,bitmap.getWidth(),bitmap.getHeight());
dst.set(0,0,getWidth(),getHeight());
canvas.drawBitmap(bitmap,src,dst,paint);
}
}

/**
 * Android 12+ (API 31): the GPU blur (RenderEffect) is put on the background view only, so the
 * notification cards above it stay sharp. Called through reflection so that the project does not
 * need to be compiled against API 31. Returns false when it is not available.
 */
private boolean applyRenderBlur(View view){
if(Build.VERSION.SDK_INT<31){
return false;
}

try{
Class<?> effectClass=Class.forName("android.graphics.RenderEffect");
Object effect=effectClass
.getMethod("createBlurEffect",float.class,float.class,Shader.TileMode.class)
.invoke(null,Float.valueOf(dp(40)),Float.valueOf(dp(40)),Shader.TileMode.CLAMP);
View.class.getMethod("setRenderEffect",effectClass).invoke(view,effect);
return true;
}catch(Throwable t){
return false;
}
}

/** Makes a new random background. Called when the screen is opened, never while it is open. */
private void regenerateBackground(){
if(blurView==null){
return;
}

try{
Bitmap bitmap=generateBackgroundBitmap();

if(!renderBlur){
// Older Android: strong box blur done in software on the small bitmap
bitmap=boxBlur(bitmap,5,3);
}

blurView.setBitmap(bitmap);
}catch(Throwable t){
blurView.setBitmap(null);
}
}

/** 5 to 7 random colours of the palette, painted as soft blobs over a two-colour base. */
private Bitmap generateBackgroundBitmap(){
Random random=new Random();
int w=BG_BITMAP_W;
int h=BG_BITMAP_H;

Bitmap bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
Canvas canvas=new Canvas(bitmap);

ArrayList<Integer> pool=new ArrayList<Integer>();

for(int i=0;i<BG_PALETTE.length;i++){
pool.add(Integer.valueOf(BG_PALETTE[i]));
}

Collections.shuffle(pool,random);

int count=5+random.nextInt(3);

Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);

// Base: a diagonal blend of the first two colours
boolean flip=random.nextBoolean();
paint.setShader(new LinearGradient(flip?w:0,0,flip?0:w,h,pool.get(0).intValue(),pool.get(1).intValue(),Shader.TileMode.CLAMP));
canvas.drawRect(0,0,w,h,paint);

// Blobs: radial gradients that fade out to the same colour with no opacity
for(int i=0;i<count;i++){
int color=pool.get(i).intValue();
float cx=random.nextFloat()*w;
float cy=random.nextFloat()*h;
float radius=Math.max(w,h)*(0.35f+random.nextFloat()*0.40f);

paint.setShader(new RadialGradient(
cx,cy,radius,
new int[]{(color&0x00FFFFFF)|0xE6000000,(color&0x00FFFFFF)|0x00000000},
null,
Shader.TileMode.CLAMP
));

canvas.drawRect(0,0,w,h,paint);
}

paint.setShader(null);

return bitmap;
}

private static Bitmap boxBlur(Bitmap source,int radius,int passes){
int w=source.getWidth();
int h=source.getHeight();

int[] a=new int[w*h];
int[] b=new int[w*h];
source.getPixels(a,0,w,0,0,w,h);

for(int i=0;i<passes;i++){
blurPass(a,b,w,h,radius,true);
blurPass(b,a,w,h,radius,false);
}

Bitmap out=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
out.setPixels(a,0,w,0,0,w,h);
return out;
}

private static void blurPass(int[] in,int[] out,int w,int h,int radius,boolean horizontal){
int length=horizontal?w:h;
int lines=horizontal?h:w;
int div=radius*2+1;

for(int line=0;line<lines;line++){
int sa=0;
int sr=0;
int sg=0;
int sb=0;

for(int i=-radius;i<=radius;i++){
int c=in[blurIndex(line,Math.max(0,Math.min(length-1,i)),w,horizontal)];
sa+=c>>>24;
sr+=(c>>16)&0xFF;
sg+=(c>>8)&0xFF;
sb+=c&0xFF;
}

for(int i=0;i<length;i++){
out[blurIndex(line,i,w,horizontal)]=((sa/div)<<24)|((sr/div)<<16)|((sg/div)<<8)|(sb/div);

int add=in[blurIndex(line,Math.min(length-1,i+radius+1),w,horizontal)];
int remove=in[blurIndex(line,Math.max(0,i-radius),w,horizontal)];

sa+=(add>>>24)-(remove>>>24);
sr+=((add>>16)&0xFF)-((remove>>16)&0xFF);
sg+=((add>>8)&0xFF)-((remove>>8)&0xFF);
sb+=(add&0xFF)-(remove&0xFF);
}
}
}

private static int blurIndex(int line,int i,int w,boolean horizontal){
return horizontal?line*w+i:i*w+line;
}

// ===================== View helpers =====================

private int dp(int value){
return Math.round(value*density);
}

private TextView text(String value,float sp,boolean bold,int color){
TextView t=new TextView(activity);
t.setText(value);
t.setTextSize(sp);
t.setTextColor(color);

if(bold){
t.setTypeface(Typeface.DEFAULT_BOLD);
}

return t;
}

private LinearLayout newCard(String title){
return newCard(title,dp(10),dp(8));
}

/** title == null: a card without heading. */
private LinearLayout newCard(String title,int padding,int headingBottom){
LinearLayout card=new LinearLayout(activity);
card.setOrientation(LinearLayout.VERTICAL);
card.setPadding(padding,padding,padding,padding);
card.setBackgroundResource(R.drawable.bg_service_card);

LinearLayout.LayoutParams cardParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
cardParams.bottomMargin=dp(8);
card.setLayoutParams(cardParams);

if(title!=null){
TextView heading=text(title,13f,true,COLOR_TEXT);
heading.setPadding(0,0,0,headingBottom);
card.addView(heading);
}

list.addView(card);

return card;
}

private View divider(){
View line=new View(activity);
line.setBackgroundColor(COLOR_DIVIDER);

LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(1));
params.topMargin=dp(8);
params.bottomMargin=dp(8);
line.setLayoutParams(params);

return line;
}

private Button bigButton(String label,int color){
Button button=new Button(activity);
button.setText(label);
button.setTextSize(12f);
button.setTextColor(0xFF101820);
button.setBackgroundTintList(ColorStateList.valueOf(color));
return button;
}

/** The TRIM / REFRESH buttons: as tall as the spinners. */
private Button compactButton(String label,int color){
Button button=new Button(activity);
button.setText(label);
button.setTextSize(12f);
button.setTextColor(0xFF101820);
button.setAllCaps(true);
button.setMinWidth(0);
button.setMinimumWidth(0);
button.setMinHeight(0);
button.setMinimumHeight(0);
button.setPadding(dp(18),0,dp(18),0);
button.setBackgroundTintList(ColorStateList.valueOf(color));
return button;
}

private Button smallButton(String label,int color){
Button button=new Button(activity);
button.setText(label);
button.setTextSize(12f);
button.setTextColor(0xFF101820);
button.setAllCaps(true);
button.setMinWidth(0);
button.setMinimumWidth(0);
button.setMinHeight(0);
button.setMinimumHeight(0);
button.setPadding(dp(14),0,dp(14),0);
button.setBackgroundTintList(ColorStateList.valueOf(color));
return button;
}

private void tintSwitch(Switch s){
if(Build.VERSION.SDK_INT>=23){
try{
s.setThumbTintList(activity.getResources().getColorStateList(R.color.switch_thumb_tint));
s.setTrackTintList(activity.getResources().getColorStateList(R.color.switch_track_tint));
}catch(Exception ignored){
}
}
}

// The dark indigo spinner with the cyan border, as on the Extra App Settings page
private void styleSpinner(Spinner spinner){
GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_SPINNER_BG);
background.setStroke(dp(2),COLOR_ACCENT);
background.setCornerRadius(dp(8));
spinner.setBackground(background);
spinner.setPadding(dp(10),dp(4),dp(10),dp(4));
spinner.setPopupBackgroundDrawable(new ColorDrawable(COLOR_SPINNER_BG));
}

/** Compact rectangular spinner of the Display card: the existing dark indigo background and cyan border, square corners. */
private void styleSquareSpinner(Spinner spinner){
GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_SPINNER_BG);
background.setStroke(dp(2),COLOR_ACCENT);
spinner.setBackground(background);
spinner.setPadding(dp(8),dp(2),dp(8),dp(2));
spinner.setPopupBackgroundDrawable(new ColorDrawable(COLOR_SPINNER_BG));
}

/** Compact rectangular text button: the existing dark button background with a border colour that differs from the inputs. */
private Button squareButton(String label){
Button button=new Button(activity);
button.setText(label);
button.setTextSize(10.5f);
button.setTextColor(COLOR_TEXT);
button.setAllCaps(true);
button.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
button.setSingleLine(true);
button.setGravity(Gravity.CENTER);
button.setMinWidth(0);
button.setMinimumWidth(0);
button.setMinHeight(0);
button.setMinimumHeight(0);
button.setPadding(dp(4),0,dp(4),0);

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_BUTTON_BG);
background.setStroke(dp(2),COLOR_BUTTON_BORDER);
button.setBackground(background);

if(Build.VERSION.SDK_INT>=21){
button.setStateListAnimator(null);
}

return button;
}

private ArrayAdapter<String> createSpinnerAdapter(String[] labels){
ArrayList<String> items=new ArrayList<String>();

for(int i=0;i<labels.length;i++){
items.add(labels[i]);
}

ArrayAdapter<String> adapter=new ArrayAdapter<String>(
activity,
android.R.layout.simple_spinner_item,
items
){
private View style(View v,boolean dropDown,int position){
if(v instanceof TextView){
TextView t=(TextView)v;
t.setTextColor(0xFFFFFFFF);
t.setTextSize(14f);
String raw=getItem(position);
int suffix=raw==null?-1:raw.lastIndexOf(" (");
if(raw!=null&&suffix>=0&&raw.endsWith(" records)")){
SpannableString styled=new SpannableString(raw);
styled.setSpan(new RelativeSizeSpan(0.78f),suffix,raw.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
t.setText(styled);
}else{
t.setText(raw);
}
t.setSingleLine(true);
t.setEllipsize(TextUtils.TruncateAt.END);
t.setGravity(Gravity.CENTER_VERTICAL);

if(dropDown){
t.setMinHeight(dp(48));
t.setPadding(dp(12),dp(8),dp(12),dp(8));
t.setCompoundDrawables(null,null,null,null);
}else{
t.setMinHeight(dp(30));
t.setPadding(dp(2),dp(4),dp(2),dp(4));
t.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0);
}
}

return v;
}

@Override
public View getView(int position,View convertView,ViewGroup parentView){
return style(super.getView(position,convertView,parentView),false,position);
}

@Override
public View getDropDownView(int position,View convertView,ViewGroup parentView){
return style(super.getDropDownView(position,convertView,parentView),true,position);
}
};

adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
return adapter;
}
}
