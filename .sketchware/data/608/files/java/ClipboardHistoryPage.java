package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.InputType;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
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
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Clipboard History page (opened from the NBW3 three-dot menu).
 *
 * Layout, top to bottom: toolbar (title, Folders button, page overflow menu) / compact service card (Pastes tab only) /
 * the clipboard list (the only part that scrolls) / bottom navigation (Trash, Pastes, Search).
 * Everything is built in code with the NBW3 colors, so the page follows the app look without extra resource files.
 * Lists, search and every bulk change run on one background thread; only tiny folder/tag edits happen on the UI thread.
 */
/**
 * The "Clipboard History List" page: an ordinary page of the main screen (same app header, same sliding between pages),
 * not a separate screen. It is a ContextWrapper around the main activity, so dialogs, resources and system services work as before.
 */
public class ClipboardHistoryPage extends ContextWrapper implements ClipboardDb.ChangeListener{

public static final int REQUEST_EXPORT=4211;
public static final int REQUEST_IMPORT=4212;

private static final int COLOR_TEXT=0xFFFFFFFF;
private static final int COLOR_SUBTEXT=0xFFD5E2EE;
private static final int COLOR_HINT=0xFF8FA7BA;
private static final int COLOR_DIVIDER=0xFF29465E;
private static final int COLOR_ACCENT=0xFF18C8D0;
// Fill of the round "add an entry" button (green instead of the cyan accent)
private static final int COLOR_FAB=0xFF4CD98A;
private static final int COLOR_DANGER=0xFFFF8A80;
private static final int COLOR_GRANTED=0xFF7FE3A3;
private static final int COLOR_WARNING=0xFFFFC800;
private static final int COLOR_SPINNER_BG=0xFF26325B;
private static final int COLOR_BUTTON_BG=0xFF102C42;
private static final int COLOR_BUTTON_BORDER=0xFF5F8FB5;
private static final int COLOR_PANEL_BG=0xFF121B2B;
private static final int COLOR_PANEL_STROKE=0xFF2C3B53;
private static final int COLOR_CARD_BG=0xFF163047;
// Clipboard entries: a violet-slate tone, two close shades used in turn, so they do not look like the teal-blue cards of the page
private static final int COLOR_ITEM_BG_A=0xFF241F40;
private static final int COLOR_ITEM_BG_B=0xFF2B2550;
private static final int COLOR_ITEM_STROKE=0xFF4A4378;
private static final int COLOR_ITEM_SELECTED_BG=0xFF3A2F6E;
private static final int COLOR_ON_ACCENT=0xFF061321;
// "Page 1 of 10": the current page and the << >> icons have the green of the round add button, the number of pages is cyan
private static final int COLOR_PAGE_TOTAL=0xFF18C8D0;

private static final int TAB_TRASH=0;
private static final int TAB_PASTES=1;
private static final int TAB_SEARCH=2;

private ClipboardDb db;
private final ExecutorService worker=Executors.newSingleThreadExecutor();
private final Handler ui=new Handler(Looper.getMainLooper());
private boolean destroyed=false;

// The overlay turned itself off (its x box): the switch of this page follows at once, while the page is showing
private BroadcastReceiver overlayClosedReceiver=null;
private float density;

// Views
private LinearLayout toolbar;
private TextView titleView;
private LinearLayout listHeaderCard;
private LinearLayout selectionBar;
private TextView selectionCount;
private LinearLayout serviceCard;
private Switch serviceSwitch;
private Switch overlaySwitch;
private Button permissionsButton;
private Button rootButton;
private LinearLayout searchBar;
private EditText searchInput;
private Spinner searchFolderSpinner;
private Spinner searchTagSpinner;
private Spinner searchSortSpinner;
private CheckBox pinnedCheck;
private CheckBox collectedCheck;
private LinearLayout infoStrip;
private TextView infoText;
private Button infoButton;
private ListView listView;
private TextView emptyView;
private ImageView fab;
private LinearLayout bottomNav;
private LinearLayout actionBar;
private final ImageView[] tabIcons=new ImageView[3];

// Pagination: the whole result list is kept in allRows, items is the page that shows
private final ArrayList<ClipboardDb.Clip> allRows=new ArrayList<ClipboardDb.Clip>();
private int pageIndex=0;
private int pageTotal=1;
private String listSignature="";
private LinearLayout pagerBox;
private LinearLayout tabsBox;
private TextView pageText;
private ImageView pagePrev;
private ImageView pageNext;
private int pagerIconPx=0;
private int pagerIconHPad=0;

// State
private int tab=TAB_PASTES;
private long openFolderId=-1;
// The Favorites view of the Pastes tab: every favorite entry, whatever its folder (Favorites is a mark on an entry, not a folder)
private boolean favoritesView=false;
// The Edited view of the Pastes tab: every entry whose text was edited, whatever its folder
private boolean editedView=false;
private boolean selecting=false;
private final LinkedHashSet<Long> selected=new LinkedHashSet<Long>();
private final HashSet<Long> expanded=new HashSet<Long>();
private long lastCopiedId=-1;
private final ArrayList<ClipboardDb.Clip> items=new ArrayList<ClipboardDb.Clip>();
private ClipAdapter adapter;
private boolean bindingSearch=false;
private List<ClipboardDb.Folder> searchFolders=new ArrayList<ClipboardDb.Folder>();
private List<ClipboardDb.Tag> searchTags=new ArrayList<ClipboardDb.Tag>();
private int reloadToken=0;
private boolean housekeepingDone=false;

private final Runnable searchRunnable=new Runnable(){
@Override
public void run(){
reload();
}
};

private int dp(int v){
return Math.round(v*density);
}

private final Activity host;
private final LinearLayout pageRoot;

public ClipboardHistoryPage(Activity host,LinearLayout pageRoot){
super(host);
this.host=host;
this.pageRoot=pageRoot;
density=getResources().getDisplayMetrics().density;
db=ClipboardDb.get(this);

pageRoot.removeAllViews();
pageRoot.addView(buildContent(),new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

refreshServiceCard();
refreshTabs();
reload();
}

// ===================== Page life cycle (called by the main screen) =====================

/** The page was opened from the menu, by a swipe or from the notification. */
public void onOpen(){
ClipboardDb.setChangeListener(this);
listenForOverlayClosed();
refreshServiceCard();
refreshTabs();
reload();
captureWhenFocused();
}

private void listenForOverlayClosed(){
if(overlayClosedReceiver!=null){
return;
}

overlayClosedReceiver=new BroadcastReceiver(){
@Override
public void onReceive(Context context,Intent intent){
if(!destroyed){
refreshServiceCard();
}
}
};

try{
IntentFilter filter=new IntentFilter(ClipboardOverlayService.ACTION_CLOSED);

if(Build.VERSION.SDK_INT>=33){
getApplicationContext().registerReceiver(overlayClosedReceiver,filter,4);// 4 = RECEIVER_NOT_EXPORTED (the number, like the rest of the app does)
}else{
getApplicationContext().registerReceiver(overlayClosedReceiver,filter);
}
}catch(Throwable t){
overlayClosedReceiver=null;
}
}

private void stopListeningForOverlayClosed(){
if(overlayClosedReceiver==null){
return;
}

try{
getApplicationContext().unregisterReceiver(overlayClosedReceiver);
}catch(Throwable ignored){
}

overlayClosedReceiver=null;
}

/** The app came back to the front while this page is showing. */
public void onResume(){
ClipboardDb.setChangeListener(this);
listenForOverlayClosed();
refreshServiceCard();
// Text captured while the app was in the background is already in the database: show it right away
reload();
}

public void onPause(){
// The listener stays registered: a copy captured now is in the list the moment the app comes back
}

public void onClose(){
ClipboardDb.setChangeListener(null);
stopListeningForOverlayClosed();
ui.removeCallbacks(searchRunnable);
if(selecting){
exitSelection();
}
hideKeyboard(pageRoot);
}

/** Back button: true when the page used it (it closed the selection), false to let the main screen go back. */
public boolean onBackPressed(){
if(selecting){
exitSelection();
return true;
}
return false;
}

@Override
public void onClipboardChanged(){
if(!destroyed){
reload();
}
}

/** The window has focus again, so Android lets us read the clipboard. */
public void onWindowFocus(boolean hasFocus){
if(hasFocus){
captureWhenFocused();
}
}

/** Picks up what was copied while we could not see it (Android only lets the app in focus read the clipboard). */
private void captureWhenFocused(){
if(destroyed){
return;
}
if(!ClipboardPrefs.getBool(this,ClipboardPrefs.SERVICE_ENABLED)||!ClipboardPrefs.getBool(this,ClipboardPrefs.CAPTURE_ON_OPEN)){
return;
}
if(ClipboardPrefs.getBool(this,ClipboardPrefs.IGNORE_OWN)&&ClipboardPrefs.isOwnCopyRecent()){
return;
}
final Context app=getApplicationContext();
worker.execute(new Runnable(){
@Override
public void run(){
String text=ClipboardCapture.readClipboardText(app);
if(text!=null&&db.addCaptured(text)){
ui.post(new Runnable(){
@Override
public void run(){
if(!destroyed){
reload();
}
}
});
}
}
});
}

// ================================================================== building the screen

private View buildContent(){
LinearLayout root=new LinearLayout(this);
root.setOrientation(LinearLayout.VERTICAL);

root.addView(buildToolbar(),new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

FrameLayout body=new FrameLayout(this);
LinearLayout column=new LinearLayout(this);
column.setOrientation(LinearLayout.VERTICAL);

column.addView(buildServiceCard(),cardParams());
column.addView(buildListHeaderCard(),cardParams());
column.addView(buildSearchBar(),cardParams());
column.addView(buildInfoStrip(),cardParams());

listView=new ListView(this);
listView.setDivider(null);
listView.setDividerHeight(0);
listView.setSelector(new ColorDrawable(0x00000000));
listView.setClipToPadding(false);
// Room at the end of the list for the bottom bars (that float over the list) and the round add button above them
listView.setPadding(0,dp(2),0,dp(144));
listView.setScrollBarStyle(View.SCROLLBARS_OUTSIDE_OVERLAY);
adapter=new ClipAdapter();
listView.setAdapter(adapter);
listView.setOnItemClickListener(new AdapterView.OnItemClickListener(){
@Override
public void onItemClick(AdapterView<?> parent,View view,int position,long id){
if(position>=0&&position<items.size()){
onEntryTap(items.get(position));
}
}
});
listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener(){
@Override
public boolean onItemLongClick(AdapterView<?> parent,View view,int position,long id){
if(position>=0&&position<items.size()){
onEntryLongPress(items.get(position));
return true;
}
return false;
}
});
column.addView(listView,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));
body.addView(column,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT));

emptyView=new TextView(this);
emptyView.setTextColor(COLOR_HINT);
emptyView.setTextSize(14);
emptyView.setGravity(Gravity.CENTER);
emptyView.setPadding(dp(32),dp(32),dp(32),dp(32));
emptyView.setVisibility(View.GONE);
FrameLayout.LayoutParams emptyParams=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER);
body.addView(emptyView,emptyParams);

fab=new ImageView(this);
fab.setImageResource(R.drawable.ic_edit_pencil);
fab.setColorFilter(COLOR_ON_ACCENT,PorterDuff.Mode.SRC_IN);
fab.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
fab.setPadding(dp(14),dp(14),dp(14),dp(14));
GradientDrawable fabBg=new GradientDrawable();
fabBg.setShape(GradientDrawable.OVAL);
fabBg.setColor(COLOR_FAB);
fab.setBackground(fabBg);
if(Build.VERSION.SDK_INT>=21){
fab.setElevation(dp(6));
}
fab.setContentDescription("Add a clipboard entry");
fab.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showEditor(-1);
}
});
FrameLayout.LayoutParams fabParams=new FrameLayout.LayoutParams(dp(54),dp(54),Gravity.BOTTOM|Gravity.END);
// Above the bottom bars (they float over the list now)
fabParams.setMargins(0,0,dp(16),dp(78));
body.addView(fab,fabParams);

root.addView(body,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,0,1f));

// The bottom bars float over the bottom of the list (they used to sit under it, on the plain page color, so their opacity showed nothing):
// the entries now scroll under the two boxes and show through them
body.addView(buildBottomNav(),new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.BOTTOM));

applyBarOpacity();
root.addView(buildActionBar(),new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

return root;
}

private LinearLayout.LayoutParams cardParams(){
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
p.setMargins(dp(10),dp(6),dp(10),dp(2));
return p;
}

private View buildToolbar(){
FrameLayout frame=new FrameLayout(this);

// Heading row like the other pages: icon + title (Folders and the page menu are in the list header card below)
toolbar=new LinearLayout(this);
toolbar.setOrientation(LinearLayout.HORIZONTAL);
toolbar.setGravity(Gravity.CENTER_VERTICAL);
toolbar.setPadding(dp(14),dp(8),dp(6),dp(2));

ImageView icon=new ImageView(this);
icon.setImageResource(R.drawable.ic_clip_paste);
icon.setColorFilter(COLOR_ACCENT,PorterDuff.Mode.SRC_IN);
icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
LinearLayout.LayoutParams iconParams=new LinearLayout.LayoutParams(dp(25),dp(25));
iconParams.setMargins(0,0,dp(8),0);
toolbar.addView(icon,iconParams);

titleView=new TextView(this);
titleView.setText("Clipboard History Tool");
titleView.setTextColor(COLOR_TEXT);
titleView.setTextSize(18);
titleView.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
titleView.setSingleLine(true);
titleView.setEllipsize(TextUtils.TruncateAt.END);
toolbar.addView(titleView,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));


frame.addView(toolbar,new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

// Selection bar replaces the toolbar while entries are selected
selectionBar=new LinearLayout(this);
selectionBar.setOrientation(LinearLayout.HORIZONTAL);
selectionBar.setGravity(Gravity.CENTER_VERTICAL);
selectionBar.setPadding(dp(4),dp(6),dp(8),dp(6));
selectionBar.setBackground(roundedBox(COLOR_CARD_BG,COLOR_PANEL_STROKE,10));
selectionBar.setVisibility(View.GONE);

TextView close=new TextView(this);
close.setText("\u2715");
close.setTextColor(COLOR_TEXT);
close.setTextSize(20);
close.setGravity(Gravity.CENTER);
close.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
exitSelection();
}
});
selectionBar.addView(close,new LinearLayout.LayoutParams(dp(44),dp(44)));

selectionCount=new TextView(this);
selectionCount.setTextColor(COLOR_TEXT);
selectionCount.setTextSize(17);
selectionCount.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
selectionBar.addView(selectionCount,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

Button all=smallButton("SELECT PAGE");
all.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
selectAllShown();
}
});
selectionBar.addView(all,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(36)));

FrameLayout.LayoutParams selectionParams=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
selectionParams.setMargins(dp(10),dp(6),dp(10),dp(2));
frame.addView(selectionBar,selectionParams);
return frame;
}

private ImageView iconButton(int res,String description){
ImageView v=new ImageView(this);
v.setImageResource(res);
v.setColorFilter(COLOR_TEXT,PorterDuff.Mode.SRC_IN);
v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
v.setPadding(dp(9),dp(9),dp(9),dp(9));
v.setContentDescription(description);
v.setClickable(true);
return v;
}

private GradientDrawable roundedBox(int fill,int stroke,int radiusDp){
GradientDrawable d=new GradientDrawable();
d.setColor(fill);
d.setStroke(dp(1),stroke);
d.setCornerRadius(dp(radiusDp));
return d;
}

private Button smallButton(String text){
Button b=new Button(this);
b.setText(text);
b.setAllCaps(false);
b.setTextColor(COLOR_TEXT);
b.setTextSize(12);
b.setSingleLine(true);
b.setEllipsize(TextUtils.TruncateAt.END);
b.setMinHeight(0);
b.setMinimumHeight(0);
b.setMinWidth(0);
b.setMinimumWidth(0);
b.setPadding(dp(10),0,dp(10),0);
b.setBackground(roundedBox(COLOR_BUTTON_BG,COLOR_BUTTON_BORDER,8));
return b;
}

private void styleSwitch(Switch s){
if(Build.VERSION.SDK_INT>=23){
s.setThumbTintList(getResources().getColorStateList(R.color.switch_thumb_tint));
s.setTrackTintList(getResources().getColorStateList(R.color.switch_track_tint));
}
}

/** Compact service card: title + switch, one short line, then Permissions and Root Helper side by side. */
/** Heading of the list: the tool name with Folders and the page menu (an oval with three dots) on its right. */
private View buildListHeaderCard(){
listHeaderCard=new LinearLayout(this);
listHeaderCard.setOrientation(LinearLayout.HORIZONTAL);
listHeaderCard.setGravity(Gravity.CENTER_VERTICAL);
listHeaderCard.setBackgroundResource(R.drawable.bg_service_card);
listHeaderCard.setPadding(dp(14),dp(4),dp(10),dp(4));

TextView name=new TextView(this);
name.setText("Clipboard History List");
name.setTextColor(COLOR_TEXT);
name.setTextSize(15);
name.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
name.setSingleLine(true);
name.setEllipsize(TextUtils.TruncateAt.END);
listHeaderCard.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

ImageView folders=iconButton(R.drawable.ic_clip_folder,"Folders");
folders.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showFoldersDialog();
}
});
listHeaderCard.addView(folders,new LinearLayout.LayoutParams(dp(40),dp(40)));

// Oval button with three dots
ImageView more=new ImageView(this);
more.setImageResource(R.drawable.ic_clip_more_dots);
more.setColorFilter(COLOR_TEXT,PorterDuff.Mode.SRC_IN);
more.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
more.setPadding(dp(8),dp(2),dp(8),dp(2));
more.setContentDescription("More");
more.setClickable(true);
GradientDrawable oval=new GradientDrawable();
oval.setShape(GradientDrawable.RECTANGLE);
oval.setColor(0x1AFFFFFF);
oval.setStroke(dp(1),COLOR_PANEL_STROKE);
oval.setCornerRadius(dp(16));
more.setBackground(oval);
more.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showPageMenu(v);
}
});
LinearLayout.LayoutParams moreParams=new LinearLayout.LayoutParams(dp(52),dp(32));
moreParams.setMargins(dp(4),0,0,0);
listHeaderCard.addView(more,moreParams);

return listHeaderCard;
}

private View buildServiceCard(){
serviceCard=new LinearLayout(this);
serviceCard.setOrientation(LinearLayout.VERTICAL);
serviceCard.setBackgroundResource(R.drawable.bg_service_card);
serviceCard.setPadding(dp(12),dp(8),dp(12),dp(8));

LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);

LinearLayout texts=new LinearLayout(this);
texts.setOrientation(LinearLayout.VERTICAL);

TextView title=new TextView(this);
title.setText("Enable Clipboard History Service");
title.setTextColor(COLOR_TEXT);
title.setTextSize(14);
title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
title.setSingleLine(true);
title.setEllipsize(TextUtils.TruncateAt.END);
texts.addView(title);

TextView desc=new TextView(this);
desc.setText("Automatically capture accessible clipboard content.");
desc.setTextColor(COLOR_HINT);
desc.setTextSize(11.5f);
desc.setSingleLine(true);
desc.setEllipsize(TextUtils.TruncateAt.END);
texts.addView(desc);

row.addView(texts,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

serviceSwitch=new Switch(this);
styleSwitch(serviceSwitch);
serviceSwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton b,boolean checked){
if(bindingCard){
return;
}
setServiceEnabled(checked);
}
});
row.addView(serviceSwitch);
serviceCard.addView(row);

// Clipboard overlay: the floating window over other apps (its font and colors stay in the Settings dialog)
LinearLayout overlayRow=new LinearLayout(this);
overlayRow.setOrientation(LinearLayout.HORIZONTAL);
overlayRow.setGravity(Gravity.CENTER_VERTICAL);
overlayRow.setPadding(0,dp(6),0,0);

LinearLayout overlayTexts=new LinearLayout(this);
overlayTexts.setOrientation(LinearLayout.VERTICAL);

TextView overlayTitle=new TextView(this);
overlayTitle.setText("Show Clipboard Overlay");
overlayTitle.setTextColor(COLOR_TEXT);
overlayTitle.setTextSize(14);
overlayTitle.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
overlayTitle.setSingleLine(true);
overlayTitle.setEllipsize(TextUtils.TruncateAt.END);
overlayTexts.addView(overlayTitle);

TextView overlayDesc=new TextView(this);
overlayDesc.setText("Floating clipboard list over other apps.");
overlayDesc.setTextColor(COLOR_HINT);
overlayDesc.setTextSize(11.5f);
overlayDesc.setSingleLine(true);
overlayDesc.setEllipsize(TextUtils.TruncateAt.END);
overlayTexts.addView(overlayDesc);

overlayRow.addView(overlayTexts,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

overlaySwitch=new Switch(this);
styleSwitch(overlaySwitch);
overlaySwitch.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton b,boolean checked){
if(bindingCard){
return;
}
setOverlayEnabled(checked);
}
});
overlayRow.addView(overlaySwitch);
serviceCard.addView(overlayRow);

LinearLayout buttons=new LinearLayout(this);
buttons.setOrientation(LinearLayout.HORIZONTAL);
LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(34),1f);
bp.setMargins(0,dp(6),dp(4),0);
permissionsButton=smallButton("Permissions");
permissionsButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showPermissionsDialog();
}
});
buttons.addView(permissionsButton,bp);
LinearLayout.LayoutParams bp2=new LinearLayout.LayoutParams(0,dp(34),1f);
bp2.setMargins(dp(4),dp(6),0,0);
rootButton=smallButton("Root Helper");
rootButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
runRootHelper();
}
});
buttons.addView(rootButton,bp2);
serviceCard.addView(buttons);
return serviceCard;
}

private ArrayAdapter<String> spinnerAdapter(List<String> labels){
ArrayAdapter<String> a=new ArrayAdapter<String>(this,android.R.layout.simple_spinner_item,labels){
@Override
public View getView(int position,View convertView,ViewGroup parent){
TextView t=(TextView)super.getView(position,convertView,parent);
t.setTextColor(COLOR_TEXT);
t.setTextSize(13);
t.setSingleLine(true);
t.setPadding(dp(8),dp(4),dp(4),dp(4));
return t;
}
@Override
public View getDropDownView(int position,View convertView,ViewGroup parent){
TextView t=(TextView)super.getDropDownView(position,convertView,parent);
t.setTextColor(COLOR_TEXT);
t.setBackgroundColor(COLOR_SPINNER_BG);
t.setTextSize(14);
t.setPadding(dp(12),dp(10),dp(12),dp(10));
return t;
}
};
a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
return a;
}

private Spinner makeSpinner(){
Spinner s=new Spinner(this);
s.setBackground(roundedBox(COLOR_SPINNER_BG,COLOR_ACCENT,8));
if(Build.VERSION.SDK_INT>=16){
s.setPopupBackgroundDrawable(new ColorDrawable(COLOR_SPINNER_BG));
}
return s;
}

/** Search tab: text box, folder and tag filters, pinned/collected filters and the sort order. */
private View buildSearchBar(){
searchBar=new LinearLayout(this);
searchBar.setOrientation(LinearLayout.VERTICAL);
searchBar.setBackgroundResource(R.drawable.bg_service_card);
searchBar.setPadding(dp(10),dp(8),dp(10),dp(8));
searchBar.setVisibility(View.GONE);

searchInput=new EditText(this);
searchInput.setHint("Search clipboard");
searchInput.setHintTextColor(COLOR_HINT);
searchInput.setTextColor(COLOR_TEXT);
searchInput.setTextSize(14);
searchInput.setSingleLine(true);
searchInput.setBackground(roundedBox(COLOR_SPINNER_BG,COLOR_ACCENT,8));
searchInput.setPadding(dp(10),dp(6),dp(10),dp(6));
searchInput.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int a,int b,int c){
}
@Override
public void onTextChanged(CharSequence s,int a,int b,int c){
}
@Override
public void afterTextChanged(Editable s){
if(!bindingSearch){
scheduleSearch();
}
}
});
searchBar.addView(searchInput,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(38)));

// (no vertical centering here: with a top margin on the children it pushed the spinners down and the row cut off their bottom line)
LinearLayout filters=new LinearLayout(this);
filters.setOrientation(LinearLayout.HORIZONTAL);
searchFolderSpinner=makeSpinner();
searchTagSpinner=makeSpinner();
LinearLayout.LayoutParams fp=new LinearLayout.LayoutParams(0,dp(34),1f);
fp.setMargins(0,dp(6),dp(4),dp(6));
filters.addView(searchFolderSpinner,fp);
LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(0,dp(34),1f);
tp.setMargins(dp(4),dp(6),0,dp(6));
filters.addView(searchTagSpinner,tp);
searchBar.addView(filters);

LinearLayout flags=new LinearLayout(this);
flags.setOrientation(LinearLayout.HORIZONTAL);
flags.setGravity(Gravity.CENTER_VERTICAL);
pinnedCheck=makeCheck("Pinned");
collectedCheck=makeCheck("Favorites");
flags.addView(pinnedCheck,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(34)));
flags.addView(collectedCheck,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(34)));
searchSortSpinner=makeSpinner();
ArrayList<String> sorts=new ArrayList<String>();
sorts.add("Newest");
sorts.add("Oldest");
sorts.add("A \u2013 Z");
searchSortSpinner.setAdapter(spinnerAdapter(sorts));
LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,dp(34),1f);
sp.setMargins(dp(8),0,0,0);
flags.addView(searchSortSpinner,sp);
searchBar.addView(flags,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

AdapterView.OnItemSelectedListener changed=new AdapterView.OnItemSelectedListener(){
@Override
public void onItemSelected(AdapterView<?> parent,View view,int position,long id){
if(!bindingSearch){
reload();
}
}
@Override
public void onNothingSelected(AdapterView<?> parent){
}
};
searchFolderSpinner.setOnItemSelectedListener(changed);
searchTagSpinner.setOnItemSelectedListener(changed);
searchSortSpinner.setOnItemSelectedListener(changed);
CompoundButton.OnCheckedChangeListener checkChanged=new CompoundButton.OnCheckedChangeListener(){
@Override
public void onCheckedChanged(CompoundButton b,boolean checked){
if(!bindingSearch){
reload();
}
}
};
pinnedCheck.setOnCheckedChangeListener(checkChanged);
collectedCheck.setOnCheckedChangeListener(checkChanged);
return searchBar;
}

private CheckBox makeCheck(String text){
CheckBox c=new CheckBox(this);
c.setText(text);
c.setTextColor(COLOR_SUBTEXT);
c.setTextSize(13);
c.setPadding(dp(2),0,dp(8),0);
return c;
}

private void scheduleSearch(){
ui.removeCallbacks(searchRunnable);
ui.postDelayed(searchRunnable,180L);
}

/** Thin strip above the list: open-folder banner on Pastes, retention note and Empty Trash on Trash. */
private View buildInfoStrip(){
infoStrip=new LinearLayout(this);
infoStrip.setOrientation(LinearLayout.HORIZONTAL);
infoStrip.setGravity(Gravity.CENTER_VERTICAL);
infoStrip.setPadding(dp(10),dp(2),dp(6),dp(2));
infoStrip.setVisibility(View.GONE);

infoText=new TextView(this);
infoText.setTextColor(COLOR_SUBTEXT);
infoText.setTextSize(12.5f);
infoStrip.addView(infoText,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

infoButton=smallButton("");
infoButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
onInfoButton();
}
});
infoStrip.addView(infoButton,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(32)));
return infoStrip;
}

/**
 * The bottom bar: two separate rectangles with a small gap. Left: "Page 1 of 10" (a touch asks for a page) and the
 * << | >> buttons. Right: the Trash, Pastes and Search tabs, as icons only.
 */
private View buildBottomNav(){
bottomNav=new LinearLayout(this);
bottomNav.setOrientation(LinearLayout.HORIZONTAL);
bottomNav.setPadding(dp(6),dp(4),dp(6),dp(6));

// ----- Part 1: pages -----
pagerBox=new LinearLayout(this);
pagerBox.setOrientation(LinearLayout.VERTICAL);
pagerBox.setGravity(Gravity.CENTER);
pagerBox.setPadding(dp(6),dp(4),dp(6),dp(4));
pagerBox.setBackground(roundedBox(COLOR_PANEL_BG,COLOR_PANEL_STROKE,12));

pageText=new TextView(this);
pageText.setTextSize(13f);
pageText.setGravity(Gravity.CENTER);
pageText.setPadding(dp(8),dp(4),dp(8),dp(2));
pageText.setClickable(true);
pageText.setContentDescription("Go to a page");
pageText.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showGoToPageDialog();
}
});
pagerBox.addView(pageText,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout arrows=new LinearLayout(this);
arrows.setOrientation(LinearLayout.HORIZONTAL);
arrows.setGravity(Gravity.CENTER);

pagePrev=pagerIcon(R.drawable.ic_page_prev,"Previous page");
pagePrev.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
goToPage(pageIndex-1);
}
});
arrows.addView(pagePrev,new LinearLayout.LayoutParams(0,dp(PAGE_ICON_DP+6),1f));

View bar=new View(this);
bar.setBackgroundColor(COLOR_PANEL_STROKE);
arrows.addView(bar,new LinearLayout.LayoutParams(dp(1),dp(16)));

pageNext=pagerIcon(R.drawable.ic_page_next,"Next page");
pageNext.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
goToPage(pageIndex+1);
}
});
arrows.addView(pageNext,new LinearLayout.LayoutParams(0,dp(PAGE_ICON_DP+6),1f));
applyPagerScale(1f);

pagerBox.addView(arrows,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

// Widths are set by layoutBottomBar() once the bar has its width: pages box a fixed 40%, tabs box the rest
LinearLayout.LayoutParams pagerParams=new LinearLayout.LayoutParams(dp(120),ViewGroup.LayoutParams.MATCH_PARENT);
bottomNav.addView(pagerBox,pagerParams);

// ----- Part 2: tabs (icons only) -----
tabsBox=new LinearLayout(this);
tabsBox.setOrientation(LinearLayout.HORIZONTAL);
tabsBox.setGravity(Gravity.CENTER);
tabsBox.setBackground(roundedBox(COLOR_PANEL_BG,COLOR_PANEL_STROKE,12));

int[] icons=new int[]{R.drawable.ic_clip_trash,R.drawable.ic_clip_paste,R.drawable.ic_search};
String[] names=new String[]{"Trash","Pastes","Search"};
for(int i=0;i<3;i++){
final int index=i;
LinearLayout item=new LinearLayout(this);
item.setGravity(Gravity.CENTER);
item.setPadding(0,dp(10),0,dp(10));
item.setClickable(true);
item.setContentDescription(names[i]);

ImageView icon=new ImageView(this);
icon.setImageResource(icons[i]);
item.addView(icon,new LinearLayout.LayoutParams(dp(24),dp(24)));
tabIcons[i]=icon;

item.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
switchTab(index);
}
});
tabsBox.addView(item,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.MATCH_PARENT,1f));
}

LinearLayout.LayoutParams tabsParams=new LinearLayout.LayoutParams(dp(200),ViewGroup.LayoutParams.MATCH_PARENT);
bottomNav.addView(tabsBox,tabsParams);
bottomNav.setMinimumHeight(dp(54));
bottomNav.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
@Override
public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
if(r-l!=or-ol){
bottomNav.post(new Runnable(){
@Override
public void run(){
layoutBottomBar();
}
});
}
}
});

updatePager();
return bottomNav;
}

// A previous / next icon (a double chevron drawn as a vector, in the green of the round add button)
private ImageView pagerIcon(int drawable,String description){
ImageView v=new ImageView(this);
v.setImageResource(drawable);
v.setColorFilter(COLOR_FAB,PorterDuff.Mode.SRC_IN);
v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
v.setClickable(true);
v.setContentDescription(description);
return v;
}

/** Entries per page (Settings > Appearance), 1 - 100. */
private int pageSize(){
return Math.max(1,Math.min(100,ClipboardPrefs.getInt(this,ClipboardPrefs.PAGE_SIZE)));
}

/** Cuts the current page out of the whole list and shows it. */
private void applyPage(){
int size=pageSize();
pageTotal=Math.max(1,(allRows.size()+size-1)/size);

if(pageIndex>=pageTotal){
pageIndex=pageTotal-1;
}

if(pageIndex<0){
pageIndex=0;
}

int from=pageIndex*size;
int to=Math.min(allRows.size(),from+size);

items.clear();

if(from<to){
items.addAll(allRows.subList(from,to));
}

adapter.notifyDataSetChanged();
updatePager();
}

private void goToPage(int page){
int target=Math.max(0,Math.min(pageTotal-1,page));

if(target==pageIndex){
return;
}

pageIndex=target;
applyPage();
listView.setSelection(0);
}

/** "Page 1 of 10": the current page green, the number of pages cyan; the << and >> icons (green) grey out at the ends. */
/**
 * Bottom bar widths: the "Page 1 of 10" box is a fixed 40% of the bar; when its text does not fit, the text and the << | >>
 * icons are made smaller (down to half size) until they do. The Trash / Pastes / Search box takes all the remaining width
 * after a 4 dp gap, so it is about 60% of the bar.
 */
private static final float PAGE_TEXT_SP=13f;
private static final int PAGE_ICON_DP=26;

private int measurePagerNeed(){
int unspec=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
pageText.measure(unspec,unspec);
int boxPadding=pagerBox.getPaddingLeft()+pagerBox.getPaddingRight();
int textNeed=pageText.getMeasuredWidth()+boxPadding;
int arrowsNeed=2*(pagerIconPx+2*pagerIconHPad)+dp(1)+boxPadding;
return Math.max(textNeed,arrowsNeed);
}

private void applyPagerScale(float scale){
pageText.setTextSize(PAGE_TEXT_SP*scale);

// The icons get smaller together with the text
pagerIconPx=Math.max(dp(12),Math.round(dp(PAGE_ICON_DP)*scale));
pagerIconHPad=Math.max(1,Math.round(dp(6)*scale));
int vPad=Math.max(1,Math.round(dp(3)*scale));
ImageView[] icons=new ImageView[]{pagePrev,pageNext};

for(int i=0;i<icons.length;i++){
ImageView icon=icons[i];

if(icon==null){
continue;
}

icon.setPadding(pagerIconHPad,vPad,pagerIconHPad,vPad);

if(icon.getLayoutParams() instanceof LinearLayout.LayoutParams){
LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)icon.getLayoutParams();
int height=pagerIconPx+2*vPad;

if(lp.height!=height){
lp.height=height;
icon.setLayoutParams(lp);
}
}
}
}

// The overall opacity of the round add button (70 % by default), the "Page 1 of 10" box and the Trash / Pastes / Search box (90 % by default); set in the Clipboard History settings
private float opacityOf(String key){
return Math.max(10,Math.min(100,ClipboardPrefs.getInt(this,key)))/100f;
}

private void applyBarOpacity(){
try{
if(fab!=null){
fab.setAlpha(opacityOf(ClipboardPrefs.FAB_OPACITY));
}

if(pagerBox!=null){
pagerBox.setAlpha(opacityOf(ClipboardPrefs.PAGER_OPACITY));
}

if(tabsBox!=null){
tabsBox.setAlpha(opacityOf(ClipboardPrefs.NAV_OPACITY));
}
}catch(Exception e){
AppLog.w("[WARN] [ClipboardHistory] Could not apply the bar opacity: "+e.getMessage());
}
}

private void layoutBottomBar(){
try{
if(bottomNav==null||pagerBox==null||tabsBox==null||pageText==null||pagePrev==null||pageNext==null){
return;
}
int total=bottomNav.getWidth();
if(total<=0){
return;
}
int avail=total-bottomNav.getPaddingLeft()-bottomNav.getPaddingRight();
int gap=dp(4);

// The pages box is a fixed 40% of the bar. When its text needs more than that, the text and the arrows are made smaller
// (down to half size) until they fit; the Trash / Pastes / Search box takes all the rest, after the small gap
int pagerW=Math.round(avail*0.40f);
float scale=1f;
applyPagerScale(scale);
int need=measurePagerNeed();
for(int pass=0;pass<5&&need>pagerW&&scale>0.5f;pass++){
scale=Math.max(0.5f,scale*((float)pagerW/(float)need)*0.97f);
applyPagerScale(scale);
need=measurePagerNeed();
}
int tabsW=avail-pagerW-gap;

LinearLayout.LayoutParams pp=(LinearLayout.LayoutParams)pagerBox.getLayoutParams();
LinearLayout.LayoutParams tp=(LinearLayout.LayoutParams)tabsBox.getLayoutParams();
if(pp.width==pagerW&&tp.width==tabsW&&tp.leftMargin==gap){
return;
}
pp.width=pagerW;
tp.width=tabsW;
tp.leftMargin=gap;
pagerBox.setLayoutParams(pp);
tabsBox.setLayoutParams(tp);
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Bottom bar layout failed: "+e.getClass().getSimpleName()+"...");
}
}

private void updatePager(){
if(pageText==null){
return;
}

String current=String.valueOf(pageIndex+1);
String total=String.valueOf(pageTotal);
String full="Page "+current+" of "+total;
SpannableString text=new SpannableString(full);
text.setSpan(new ForegroundColorSpan(COLOR_TEXT),0,full.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

int currentStart=5;
text.setSpan(new ForegroundColorSpan(COLOR_FAB),currentStart,currentStart+current.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),currentStart,currentStart+current.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

int totalStart=full.length()-total.length();
text.setSpan(new ForegroundColorSpan(COLOR_PAGE_TOTAL),totalStart,full.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
text.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),totalStart,full.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
pageText.setText(text);

pagePrev.setAlpha(pageIndex>0?1f:0.35f);
pageNext.setAlpha(pageIndex<pageTotal-1?1f:0.35f);

if(bottomNav!=null){
bottomNav.post(new Runnable(){
@Override
public void run(){
layoutBottomBar();
}
});
}
}

private final Runnable clearPageUnderline=new Runnable(){
@Override
public void run(){
if(pageText!=null){
pageText.setPaintFlags(pageText.getPaintFlags()&~android.graphics.Paint.UNDERLINE_TEXT_FLAG);
}
}
};

/** Touching "Page 1 of 10": it is underlined for half a second and a box asks for the page to go to. */
private void showGoToPageDialog(){
pageText.setPaintFlags(pageText.getPaintFlags()|android.graphics.Paint.UNDERLINE_TEXT_FLAG);
ui.removeCallbacks(clearPageUnderline);
ui.postDelayed(clearPageUnderline,500L);

if(pageTotal<=1){
toast("There is only one page");
return;
}

final int total=pageTotal;
final LinearLayout box=new LinearLayout(this);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(22),dp(8),dp(22),0);

String first="1";
String last=String.valueOf(total);
String message="Enter a page from "+first+" to "+last+".";
SpannableString messageText=new SpannableString(message);
int firstStart=message.indexOf(first);
messageText.setSpan(new ForegroundColorSpan(COLOR_ACCENT),firstStart,firstStart+first.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
int lastStart=message.lastIndexOf(last);
messageText.setSpan(new ForegroundColorSpan(COLOR_PAGE_TOTAL),lastStart,lastStart+last.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

TextView hint=new TextView(this);
hint.setText(messageText);
hint.setTextColor(COLOR_TEXT);
hint.setTextSize(14f);
box.addView(hint);

final EditText input=new EditText(this);
input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
input.setSingleLine(true);
input.setTextColor(COLOR_TEXT);
input.setHintTextColor(COLOR_HINT);
input.setHint("Page");
input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_GO);
input.setText(String.valueOf(pageIndex+1));
input.selectAll();
box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

final AlertDialog dialog=dialogBuilder()
.setTitle(cyanTitle("Go to page"))
.setView(box)
.setPositiveButton("GO",null)
.setNegativeButton("CANCEL",null)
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

if(page<1||page>total){
toast("Enter a page from 1 to "+total);
return;
}

dialog.dismiss();
goToPage(page-1);
}
};

input.setOnEditorActionListener(new TextView.OnEditorActionListener(){
@Override
public boolean onEditorAction(TextView v,int actionId,android.view.KeyEvent event){
go.run();
return true;
}
});

if(dialog.getWindow()!=null){
dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
}

dialog.show();

// GO checks the number first, the box stays open on a wrong page
dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
go.run();
}
});
}

private Button actionCopy;
private Button actionShare;
private Button actionMove;
private Button actionTag;
private Button actionPin;
private Button actionDelete;
private Button actionRestore;

/** Bulk actions, shown instead of the bottom navigation while entries are selected. */
private View buildActionBar(){
actionBar=new LinearLayout(this);
actionBar.setOrientation(LinearLayout.HORIZONTAL);
actionBar.setGravity(Gravity.CENTER);
actionBar.setBackgroundColor(COLOR_PANEL_BG);
actionBar.setPadding(dp(4),dp(6),dp(4),dp(6));
actionBar.setVisibility(View.GONE);

actionCopy=actionButton("Copy",new Runnable(){public void run(){bulkCopy();}});
actionShare=actionButton("Share",new Runnable(){public void run(){bulkShare();}});
actionMove=actionButton("Move",new Runnable(){public void run(){bulkMove();}});
actionTag=actionButton("Tags",new Runnable(){public void run(){bulkTags();}});
actionPin=actionButton("Pin",new Runnable(){public void run(){bulkPin();}});
actionDelete=actionButton("Delete",new Runnable(){public void run(){bulkDelete();}});
actionRestore=actionButton("Restore",new Runnable(){public void run(){bulkRestore();}});
return actionBar;
}

private Button actionButton(String text,final Runnable action){
Button b=new Button(this);
b.setText(text);
b.setAllCaps(false);
b.setTextColor(COLOR_ACCENT);
b.setTextSize(12.5f);
b.setSingleLine(true);
b.setMinHeight(0);
b.setMinimumHeight(0);
b.setMinWidth(0);
b.setMinimumWidth(0);
b.setPadding(dp(4),dp(6),dp(4),dp(6));
b.setBackgroundColor(0x00000000);
b.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
if(selected.size()==0){
toast("Select at least one entry");
return;
}
action.run();
}
});
actionBar.addView(b,new LinearLayout.LayoutParams(0,dp(40),1f));
return b;
}

// ================================================================== small helpers

private void toast(String text){
Toast.makeText(this,text,Toast.LENGTH_SHORT).show();
}

private CharSequence cyanTitle(String title){
SpannableString s=new SpannableString(title);
s.setSpan(new ForegroundColorSpan(COLOR_ACCENT),0,title.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
return s;
}

private AlertDialog.Builder dialogBuilder(){
return new AlertDialog.Builder(this,AlertDialog.THEME_DEVICE_DEFAULT_DARK);
}

/** "512B", "2.1KB", "1.5MB": the size of an entry's text. */
private static String formatEntrySize(long bytes){
if(bytes<1024){
return bytes+"B";
}

double kb=bytes/1024.0;

if(kb<1024){
return String.format(java.util.Locale.US,"%.1fKB",kb);
}

return String.format(java.util.Locale.US,"%.1fMB",kb/1024.0);
}

private String formatDate(long time){
return new SimpleDateFormat("MMM d, yyyy  HH:mm",Locale.getDefault()).format(new Date(time));
}

private void runUi(Runnable r){
if(!destroyed){
ui.post(r);
}
}

private ArrayList<Long> selectedList(){
return new ArrayList<Long>(selected);
}

private void hideKeyboard(View v){
try{
InputMethodManager imm=(InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE);
if(imm!=null){
imm.hideSoftInputFromWindow(v.getWindowToken(),0);
}
}catch(Exception ignored){
}
}

// ================================================================== tabs and chrome

private void switchTab(int newTab){
if(selecting){
exitSelection();
}
if(newTab==tab){
return;
}
tab=newTab;
hideKeyboard(listView);
refreshTabs();
if(tab==TAB_SEARCH){
loadSearchFilters();
}
reload();
}

private void refreshTabs(){
for(int i=0;i<3;i++){
int color=(i==tab)?COLOR_ACCENT:COLOR_HINT;
tabIcons[i].setColorFilter(color,PorterDuff.Mode.SRC_IN);
}
updateChrome();
}

private void updateChrome(){
serviceCard.setVisibility((tab==TAB_PASTES&&!selecting)?View.VISIBLE:View.GONE);
listHeaderCard.setVisibility(selecting?View.GONE:View.VISIBLE);
searchBar.setVisibility((tab==TAB_SEARCH&&!selecting)?View.VISIBLE:View.GONE);
fab.setVisibility((tab==TAB_PASTES&&!selecting)?View.VISIBLE:View.GONE);

toolbar.setVisibility(selecting?View.GONE:View.VISIBLE);
selectionBar.setVisibility(selecting?View.VISIBLE:View.GONE);
bottomNav.setVisibility(selecting?View.GONE:View.VISIBLE);
actionBar.setVisibility(selecting?View.VISIBLE:View.GONE);

boolean trash=tab==TAB_TRASH;
int normal=trash?View.GONE:View.VISIBLE;
actionCopy.setVisibility(normal);
actionShare.setVisibility(normal);
actionMove.setVisibility(normal);
actionTag.setVisibility(normal);
actionPin.setVisibility(normal);
actionRestore.setVisibility(trash?View.VISIBLE:View.GONE);
actionDelete.setText(trash?"Delete forever":"Delete");

if(selecting){
selectionCount.setText(selected.size()+" selected");
}
}

private void enterSelection(long firstId){
selecting=true;
selected.clear();
if(firstId>0){
selected.add(Long.valueOf(firstId));
}
updateChrome();
adapter.notifyDataSetChanged();
}

private void exitSelection(){
selecting=false;
selected.clear();
updateChrome();
adapter.notifyDataSetChanged();
}

private void toggleSelect(long id){
Long key=Long.valueOf(id);
if(selected.contains(key)){
selected.remove(key);
}else{
selected.add(key);
}
selectionCount.setText(selected.size()+" selected");
adapter.notifyDataSetChanged();
}

// Selects (or clears) the entries of the page that shows
private void selectAllShown(){
boolean allSelected=items.size()>0;

for(int i=0;i<items.size();i++){
if(!selected.contains(Long.valueOf(items.get(i).id))){
allSelected=false;
}
}

for(int i=0;i<items.size();i++){
if(allSelected){
selected.remove(Long.valueOf(items.get(i).id));
}else{
selected.add(Long.valueOf(items.get(i).id));
}
}
selectionCount.setText(selected.size()+" selected");
adapter.notifyDataSetChanged();
}

// ================================================================== loading the list

private void loadSearchFilters(){
worker.execute(new Runnable(){
@Override
public void run(){
final List<ClipboardDb.Folder> folders=db.listFolders();
final List<ClipboardDb.Tag> tags=db.listTags();
runUi(new Runnable(){
@Override
public void run(){
bindSearchSpinners(folders,tags);
}
});
}
});
}

private void bindSearchSpinners(List<ClipboardDb.Folder> folders,List<ClipboardDb.Tag> tags){
long keepFolder=selectedSearchFolder();
long keepTag=selectedSearchTag();
bindingSearch=true;
searchFolders=folders;
searchTags=tags;
ArrayList<String> fl=new ArrayList<String>();
fl.add("All folders");
int folderPos=0;
for(int i=0;i<folders.size();i++){
fl.add(folders.get(i).name);
if(folders.get(i).id==keepFolder){
folderPos=i+1;
}
}
ArrayList<String> tl=new ArrayList<String>();
tl.add("All tags");
int tagPos=0;
for(int i=0;i<tags.size();i++){
tl.add(tags.get(i).name);
if(tags.get(i).id==keepTag){
tagPos=i+1;
}
}
searchFolderSpinner.setAdapter(spinnerAdapter(fl));
searchTagSpinner.setAdapter(spinnerAdapter(tl));
searchFolderSpinner.setSelection(folderPos,false);
searchTagSpinner.setSelection(tagPos,false);
ui.post(new Runnable(){
@Override
public void run(){
bindingSearch=false;
}
});
}

private long selectedSearchFolder(){
int p=searchFolderSpinner.getSelectedItemPosition();
if(p>0&&p-1<searchFolders.size()){
return searchFolders.get(p-1).id;
}
return -1;
}

private long selectedSearchTag(){
int p=searchTagSpinner.getSelectedItemPosition();
if(p>0&&p-1<searchTags.size()){
return searchTags.get(p-1).id;
}
return -1;
}

private void reload(){
final int token=++reloadToken;
final int currentTab=tab;
final long folder=(currentTab==TAB_PASTES)?openFolderId:(currentTab==TAB_SEARCH?selectedSearchFolder():-1);
final long tagId=(currentTab==TAB_SEARCH)?selectedSearchTag():-1;
final boolean pinnedOnly=currentTab==TAB_SEARCH&&pinnedCheck.isChecked();
final boolean collectedOnly=(currentTab==TAB_SEARCH&&collectedCheck.isChecked())||(currentTab==TAB_PASTES&&favoritesView);
final boolean editedOnly=currentTab==TAB_PASTES&&editedView;
final String query=(currentTab==TAB_SEARCH)?searchInput.getText().toString():null;
final int sort=(currentTab==TAB_SEARCH)?searchSortSpinner.getSelectedItemPosition():ClipboardPrefs.getInt(this,ClipboardPrefs.SORT_MODE);
final boolean pinnedFirst=currentTab==TAB_PASTES&&ClipboardPrefs.getBool(this,ClipboardPrefs.PINNED_FIRST);
final int trashDays=ClipboardPrefs.getInt(this,ClipboardPrefs.TRASH_DAYS);
// A different tab, folder, filter, search text, sort or page size starts at page 1; a reload of the same list keeps the page
final String signature=currentTab+"|"+folder+"|"+tagId+"|"+pinnedOnly+"|"+collectedOnly+"|"+editedOnly+"|"+query+"|"+sort+"|"+pinnedFirst+"|"+pageSize();

worker.execute(new Runnable(){
@Override
public void run(){
try{
if(!housekeepingDone){
housekeepingDone=true;
db.housekeeping();
}
final List<ClipboardDb.Clip> rows=db.listClips(currentTab==TAB_TRASH,folder,tagId,pinnedOnly,collectedOnly,editedOnly,query,sort,pinnedFirst);
final String folderLabel=(currentTab==TAB_PASTES&&favoritesView)?"\u2605 Favorites":((currentTab==TAB_PASTES&&editedView)?"\u270E Edited":((currentTab==TAB_PASTES&&folder>0)?db.folderName(folder):null));
runUi(new Runnable(){
@Override
public void run(){
if(token!=reloadToken||destroyed){
return;
}
allRows.clear();
allRows.addAll(rows);
boolean newList=!signature.equals(listSignature);
if(newList){
listSignature=signature;
pageIndex=0;
}
applyPage();
if(newList){
listView.setSelection(0);
}
HashSet<Long> alive=new HashSet<Long>();
for(int i=0;i<rows.size();i++){
alive.add(Long.valueOf(rows.get(i).id));
}
selected.retainAll(alive);
adapter.notifyDataSetChanged();
showInfoStrip(currentTab,folderLabel,rows.size(),trashDays);
showEmpty(currentTab,rows.size());
if(selecting){
selectionCount.setText(selected.size()+" selected");
}
}
});
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Loading the list failed: "+e.getMessage()+"...");
}
}
});
}

private void showEmpty(int currentTab,int count){
if(count>0){
emptyView.setVisibility(View.GONE);
return;
}
String text;
if(currentTab==TAB_TRASH){
text="The Trash is empty.";
}else if(currentTab==TAB_SEARCH){
text="No entries match.";
}else if(favoritesView){
text="No favorites yet.\nOpen an entry's menu and choose Add to Favorites.";
}else if(editedView){
text="No edited entries yet.\nEntries you edit show up here.";
}else if(openFolderId>0){
text="This folder is empty.";
}else{
text="No clipboard entries yet.\nTurn the service on, or tap the pencil to add one.";
}
emptyView.setText(text);
emptyView.setVisibility(View.VISIBLE);
}

private void showInfoStrip(int currentTab,String folderLabel,int count,int trashDays){
if(currentTab==TAB_TRASH){
infoStrip.setVisibility(View.VISIBLE);
infoText.setText(count+(count==1?" entry":" entries")+" in the Trash"+(trashDays>0?" \u2022 deleted after "+trashDays+" days":" \u2022 kept until emptied"));
infoButton.setText("Empty Trash");
infoButton.setVisibility(count>0?View.VISIBLE:View.GONE);
}else if(currentTab==TAB_PASTES&&folderLabel!=null){
infoStrip.setVisibility(View.VISIBLE);
infoText.setText((favoritesView||editedView?"Showing: ":"Folder: ")+folderLabel);
infoButton.setText("Show all");
infoButton.setVisibility(View.VISIBLE);
}else{
infoStrip.setVisibility(View.GONE);
}
}

private void onInfoButton(){
if(tab==TAB_TRASH){
confirm("Empty the Trash?","All entries in the Trash are deleted permanently, with their edit history.","EMPTY TRASH",new Runnable(){
@Override
public void run(){
worker.execute(new Runnable(){
@Override
public void run(){
db.emptyTrash();
runUi(new Runnable(){
@Override
public void run(){
toast("Trash emptied");
reload();
}
});
}
});
}
});
}else{
openFolderId=-1;
favoritesView=false;
editedView=false;
reload();
}
}

private void confirm(String title,String message,String positive,final Runnable onYes){
dialogBuilder()
.setTitle(cyanTitle(title))
.setMessage(message)
.setPositiveButton(positive,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
onYes.run();
}
})
.setNegativeButton("CANCEL",null)
.show();
}

// ================================================================== list rows

private class Holder{
LinearLayout card;
CheckBox check;
TextView content;
TextView more;
TextView meta;
TextView copied;
ImageView copy;
}

private class ClipAdapter extends BaseAdapter{

@Override
public int getCount(){
return items.size();
}

@Override
public Object getItem(int position){
return items.get(position);
}

@Override
public long getItemId(int position){
return items.get(position).id;
}

@Override
public View getView(int position,View convertView,ViewGroup parent){
Holder h;
if(convertView==null){
h=new Holder();
LinearLayout outer=new LinearLayout(ClipboardHistoryPage.this);
outer.setOrientation(LinearLayout.HORIZONTAL);
outer.setGravity(Gravity.CENTER_VERTICAL);
outer.setPadding(dp(10),dp(8),dp(2),dp(8));

h.check=new CheckBox(ClipboardHistoryPage.this);
h.check.setClickable(false);
h.check.setFocusable(false);
h.check.setPadding(0,0,0,0);
outer.addView(h.check,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout col=new LinearLayout(ClipboardHistoryPage.this);
col.setOrientation(LinearLayout.VERTICAL);

h.content=new TextView(ClipboardHistoryPage.this);
h.content.setTextColor(COLOR_TEXT);
h.content.setTextSize(14.5f);
col.addView(h.content);

h.more=new TextView(ClipboardHistoryPage.this);
h.more.setTextColor(COLOR_ACCENT);
h.more.setTextSize(12.5f);
h.more.setPadding(0,dp(2),dp(12),dp(2));
col.addView(h.more);

h.meta=new TextView(ClipboardHistoryPage.this);
h.meta.setTextColor(COLOR_HINT);
h.meta.setTextSize(11.5f);
col.addView(h.meta);

h.copied=new TextView(ClipboardHistoryPage.this);
h.copied.setTextColor(COLOR_GRANTED);
h.copied.setTextSize(11.5f);
h.copied.setText("\u2713 Copied");
col.addView(h.copied);

outer.addView(col,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

h.copy=new ImageView(ClipboardHistoryPage.this);
h.copy.setImageResource(R.drawable.ic_menu_copy);
h.copy.setColorFilter(COLOR_ACCENT,PorterDuff.Mode.SRC_IN);
h.copy.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
h.copy.setPadding(dp(10),dp(10),dp(10),dp(10));
h.copy.setContentDescription("Copy");
outer.addView(h.copy,new LinearLayout.LayoutParams(dp(44),dp(44)));

h.card=outer;
FrameLayout wrap=new FrameLayout(ClipboardHistoryPage.this);
FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
lp.setMargins(dp(10),dp(3),dp(10),dp(3));
wrap.addView(outer,lp);
wrap.setTag(h);
convertView=wrap;
}else{
h=(Holder)convertView.getTag();
}

final ClipboardDb.Clip clip=items.get(position);
boolean isSelected=selecting&&selected.contains(Long.valueOf(clip.id));
boolean trash=clip.deleted;

h.card.setBackground(isSelected?roundedBox(COLOR_ITEM_SELECTED_BG,COLOR_ACCENT,12):roundedBox((position%2==0)?COLOR_ITEM_BG_A:COLOR_ITEM_BG_B,COLOR_ITEM_STROKE,12));

h.check.setVisibility(selecting?View.VISIBLE:View.GONE);
h.check.setChecked(isSelected);

boolean hide=ClipboardPrefs.getBool(ClipboardHistoryPage.this,ClipboardPrefs.HIDE_PREVIEWS);
int lines=Math.max(1,ClipboardPrefs.getInt(ClipboardHistoryPage.this,ClipboardPrefs.PREVIEW_LINES));
String text=clip.preview==null?"":clip.preview;
// The list only loads the first part of a long entry: an ellipsis shows that there is more, even when Show more has opened all of what was loaded
if(clip.length>text.length()){
text=text+"\u2026";
}
boolean longText=clip.length>160||countLines(text)>lines;
boolean open=expanded.contains(Long.valueOf(clip.id));

if(hide){
h.content.setText("\u2022\u2022\u2022\u2022\u2022\u2022\u2022\u2022");
h.content.setMaxLines(1);
h.more.setVisibility(View.GONE);
}else{
h.content.setText(text);
if(open){
h.content.setMaxLines(Integer.MAX_VALUE);
h.content.setEllipsize(null);
}else{
h.content.setMaxLines(lines);
h.content.setEllipsize(TextUtils.TruncateAt.END);
}
if(longText){
h.more.setVisibility(View.VISIBLE);
h.more.setText(open?"Show less":"Show more");
h.more.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
Long key=Long.valueOf(clip.id);
if(expanded.contains(key)){
expanded.remove(key);
}else{
expanded.add(key);
}
adapter.notifyDataSetChanged();
}
});
}else{
h.more.setVisibility(View.GONE);
h.more.setOnClickListener(null);
}
}

StringBuilder meta=new StringBuilder();
if(ClipboardPrefs.getBool(ClipboardHistoryPage.this,ClipboardPrefs.SHOW_DATE)){
meta.append(trash?"Deleted ":"").append(formatDate(trash?clip.deletedAt:clip.captured));
}
if(clip.pinned){
meta.append("  \u2022  Pinned");
}
if(clip.collected){
meta.append("  \u2022  \u2605 Favorite");
}
if(clip.folderName!=null&&(tab!=TAB_PASTES||openFolderId<=0)){
meta.append("  \u2022  ").append(clip.folderName);
}
meta.append("  \u2022  ").append(clip.length).append(clip.length==1?" Char":" Chars");
meta.append("  \u2022  ").append(formatEntrySize(clip.bytes));
if(clip.tagNames!=null&&clip.tagNames.length()>0){
meta.append("  \u2022  #").append(clip.tagNames.replace(", ",", #"));
}
if(clip.edited>0){
meta.append("  \u2022  edited");
}
// The star marker of a favorite is the same hot pink red as its text
android.text.SpannableString styledMeta=new android.text.SpannableString(meta.toString());
int starAt=clip.collected?meta.indexOf("\u2605 Favorite"):-1;
if(starAt>=0){
styledMeta.setSpan(new android.text.style.ForegroundColorSpan(0xFFFF1466),starAt,starAt+"\u2605 Favorite".length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
}
h.meta.setText(styledMeta);

h.copied.setVisibility(clip.id==lastCopiedId&&!trash?View.VISIBLE:View.GONE);

if(selecting||trash){
h.copy.setVisibility(View.GONE);
h.copy.setOnClickListener(null);
}else{
h.copy.setVisibility(View.VISIBLE);
h.copy.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
copyClip(clip.id,false);
}
});
}
return convertView;
}
}

private int countLines(String s){
int n=1;
for(int i=0;i<s.length();i++){
if(s.charAt(i)=='\n'){
n++;
}
}
return n;
}

// ================================================================== tap, long-press, copy

private void onEntryTap(ClipboardDb.Clip clip){
if(selecting){
toggleSelect(clip.id);
return;
}
if(clip.deleted){
showTrashEntry(clip.id);
}else{
showEditor(clip.id);
}
}

private void onEntryLongPress(ClipboardDb.Clip clip){
if(selecting){
toggleSelect(clip.id);
return;
}
if(clip.deleted){
showTrashMenu(clip);
}else{
showEntryMenu(clip);
}
}

private void setSystemClipboard(String text){
ClipboardPrefs.markOwnCopy();
ClipboardPrefs.prefs(this).edit().putInt(ClipboardPrefs.LAST_HASH,text.hashCode()).commit();
ClipboardManager cm=(ClipboardManager)getSystemService(Context.CLIPBOARD_SERVICE);
cm.setPrimaryClip(ClipData.newPlainText("Clipboard History",text));
}

private void copyClip(final long id,final boolean closeAfter){
worker.execute(new Runnable(){
@Override
public void run(){
final ClipboardDb.Clip clip=db.getClip(id);
runUi(new Runnable(){
@Override
public void run(){
if(clip==null||clip.content==null){
toast("Entry not found");
return;
}
try{
setSystemClipboard(clip.content);
lastCopiedId=id;
adapter.notifyDataSetChanged();
if(closeAfter){
toast("Copied");
}
}catch(Exception e){
toast("Copy failed");
}
}
});
}
});
}

private void shareText(String text){
Intent send=new Intent(Intent.ACTION_SEND);
send.setType("text/plain");
send.putExtra(Intent.EXTRA_TEXT,text);
try{
startActivity(Intent.createChooser(send,"Share"));
}catch(Exception e){
toast("Nothing can share this");
}
}

private void showEntryMenu(final ClipboardDb.Clip clip){
final String[] labels=new String[]{
clip.pinned?"Unpin":"Pin",
clip.collected?"Remove from Favorites":"Add to Favorites",
"Copy & close",
"Share",
"Select",
"Tags",
"Move to",
"Delete",
"Delete permanently"
};
dialogBuilder()
.setItems(labels,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
final ArrayList<Long> one=new ArrayList<Long>();
one.add(Long.valueOf(clip.id));
switch(which){
case 0:
runDb(new Runnable(){public void run(){db.setPinned(one,!clip.pinned);}},null);
break;
case 1:
runDb(new Runnable(){public void run(){db.setCollected(one,!clip.collected);}},clip.collected?null:"Added to Favorites");
break;
case 2:
copyClip(clip.id,true);
break;
case 3:
shareClip(clip.id);
break;
case 4:
enterSelection(clip.id);
break;
case 5:
showClipTags(clip.id);
break;
case 6:
moveClips(one);
break;
case 7:
runDb(new Runnable(){public void run(){db.moveToTrash(one);}},"Moved to Trash");
break;
default:
// Unlike the same item in the Trash, this one asks first
confirm("Delete permanently?","This entry is deleted for good, with its edit history. It does not go to the Trash.","DELETE",new Runnable(){
@Override
public void run(){
runDb(new Runnable(){public void run(){db.deletePermanently(one);}},"Deleted");
}
});
break;
}
}
})
.setTitle(cyanTitle("Entry"))
.show();
}

private void shareClip(final long id){
worker.execute(new Runnable(){
@Override
public void run(){
final ClipboardDb.Clip clip=db.getClip(id);
runUi(new Runnable(){
@Override
public void run(){
if(clip!=null&&clip.content!=null){
shareText(clip.content);
}
}
});
}
});
}

/** Runs a database change on the worker, then reloads the list (and shows an optional toast). */
private void runDb(final Runnable job,final String doneToast){
worker.execute(new Runnable(){
@Override
public void run(){
try{
job.run();
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Database change failed: "+e.getMessage()+"...");
}
runUi(new Runnable(){
@Override
public void run(){
if(doneToast!=null){
toast(doneToast);
}
if(selecting){
exitSelection();
}
reload();
}
});
}
});
}

// ================================================================== bulk actions

private void bulkCopy(){
final ArrayList<Long> ids=selectedList();
worker.execute(new Runnable(){
@Override
public void run(){
final String text=db.joinedContent(ids);
runUi(new Runnable(){
@Override
public void run(){
try{
setSystemClipboard(text);
toast("Copied "+ids.size()+(ids.size()==1?" entry":" entries"));
}catch(Exception e){
toast("Copy failed");
}
exitSelection();
}
});
}
});
}

private void bulkShare(){
final ArrayList<Long> ids=selectedList();
worker.execute(new Runnable(){
@Override
public void run(){
final String text=db.joinedContent(ids);
runUi(new Runnable(){
@Override
public void run(){
shareText(text);
}
});
}
});
}

private void bulkMove(){
moveClips(selectedList());
}

private void bulkTags(){
final ArrayList<Long> ids=selectedList();
showTagPicker("Tags for "+ids.size()+(ids.size()==1?" entry":" entries"),new HashSet<Long>(),"ADD","REMOVE",
new TagResult(){
@Override
public void onResult(final List<Long> checked){
runDb(new Runnable(){public void run(){for(int i=0;i<checked.size();i++){db.tagClips(ids,checked.get(i).longValue(),true);}}},"Tags added");
}
},
new TagResult(){
@Override
public void onResult(final List<Long> checked){
runDb(new Runnable(){public void run(){for(int i=0;i<checked.size();i++){db.tagClips(ids,checked.get(i).longValue(),false);}}},"Tags removed");
}
});
}

private void bulkPin(){
final ArrayList<Long> ids=selectedList();
boolean allPinned=true;
for(int i=0;i<items.size();i++){
if(selected.contains(Long.valueOf(items.get(i).id))&&!items.get(i).pinned){
allPinned=false;
}
}
final boolean pin=!allPinned;
runDb(new Runnable(){public void run(){db.setPinned(ids,pin);}},pin?"Pinned":"Unpinned");
}

private void bulkDelete(){
final ArrayList<Long> ids=selectedList();
if(tab==TAB_TRASH){
confirm("Delete forever?",ids.size()+" selected "+(ids.size()==1?"entry is":"entries are")+" deleted permanently, with the edit history.","DELETE",new Runnable(){
@Override
public void run(){
runDb(new Runnable(){public void run(){db.deletePermanently(ids);}},"Deleted");
}
});
}else{
confirm("Move to Trash?",ids.size()+" selected "+(ids.size()==1?"entry moves":"entries move")+" to the Trash.","DELETE",new Runnable(){
@Override
public void run(){
runDb(new Runnable(){public void run(){db.moveToTrash(ids);}},"Moved to Trash");
}
});
}
}

private void bulkRestore(){
final ArrayList<Long> ids=selectedList();
runDb(new Runnable(){public void run(){db.restoreFromTrash(ids);}},"Restored");
}

// ================================================================== Trash entries

private void showTrashMenu(final ClipboardDb.Clip clip){
final ArrayList<Long> one=new ArrayList<Long>();
one.add(Long.valueOf(clip.id));
dialogBuilder()
.setTitle(cyanTitle("Trash entry"))
.setItems(new String[]{"Restore","Delete permanently","Select"},new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
if(which==0){
runDb(new Runnable(){public void run(){db.restoreFromTrash(one);}},"Restored");
}else if(which==1){
runDb(new Runnable(){public void run(){db.deletePermanently(one);}},"Deleted");
}else{
enterSelection(clip.id);
}
}
})
.show();
}

private void showTrashEntry(final long id){
worker.execute(new Runnable(){
@Override
public void run(){
final ClipboardDb.Clip clip=db.getClip(id);
runUi(new Runnable(){
@Override
public void run(){
if(clip==null){
return;
}
final ArrayList<Long> one=new ArrayList<Long>();
one.add(Long.valueOf(id));
dialogBuilder()
.setTitle(cyanTitle("Deleted "+formatDate(clip.deletedAt)))
.setView(textScroller(clip.content))
.setPositiveButton("RESTORE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
runDb(new Runnable(){public void run(){db.restoreFromTrash(one);}},"Restored");
}
})
.setNegativeButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
runDb(new Runnable(){public void run(){db.deletePermanently(one);}},"Deleted");
}
})
.setNeutralButton("CLOSE",null)
.show();
}
});
}
});
}

private View textScroller(String text){
ScrollView scroll=new ScrollView(this);
TextView t=new TextView(this);
t.setText(text);
t.setTextColor(COLOR_TEXT);
t.setTextSize(14.5f);
t.setTextIsSelectable(true);
t.setPadding(dp(20),dp(8),dp(20),dp(8));
scroll.addView(t);
return scroll;
}

// ================================================================== editor and edit history

private interface VersionRestored{
void onRestored(String content);
}

private void showEditor(final long clipId){
if(clipId<0){
openEditor(-1,"");
return;
}
worker.execute(new Runnable(){
@Override
public void run(){
final ClipboardDb.Clip clip=db.getClip(clipId);
runUi(new Runnable(){
@Override
public void run(){
if(clip==null||clip.content==null){
toast("Entry not found");
reload();
return;
}
openEditor(clipId,clip.content);
}
});
}
});
}

private void openEditor(final long clipId,String original){
LinearLayout box=new LinearLayout(this);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(18),dp(8),dp(18),0);

final EditText input=new EditText(this);
input.setText(original);
input.setTextColor(COLOR_TEXT);
input.setHint("Clipboard text");
input.setHintTextColor(COLOR_HINT);
input.setTextSize(14.5f);
input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
input.setGravity(Gravity.TOP|Gravity.START);
input.setMinLines(6);
input.setMaxLines(14);
input.setVerticalScrollBarEnabled(true);
input.setBackground(roundedBox(COLOR_SPINNER_BG,COLOR_ACCENT,8));
input.setPadding(dp(10),dp(8),dp(10),dp(8));
box.addView(input,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

LinearLayout titleRow=new LinearLayout(this);
titleRow.setOrientation(LinearLayout.HORIZONTAL);
titleRow.setGravity(Gravity.CENTER_VERTICAL);
titleRow.setPadding(dp(20),dp(14),dp(10),dp(4));
TextView title=new TextView(this);
title.setText(clipId<0?"New entry":"Edit entry");
title.setTextColor(COLOR_ACCENT);
title.setTextSize(20);
titleRow.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
if(clipId>=0){
ImageView clock=iconButton(R.drawable.ic_menu_history,"Edit history");
clock.setColorFilter(COLOR_ACCENT,PorterDuff.Mode.SRC_IN);
clock.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showHistory(clipId,new VersionRestored(){
@Override
public void onRestored(String content){
input.setText(content);
input.setSelection(content.length());
}
});
}
});
titleRow.addView(clock,new LinearLayout.LayoutParams(dp(44),dp(44)));
}

final AlertDialog dialog=dialogBuilder()
.setCustomTitle(titleRow)
.setView(box)
.setPositiveButton("SAVE",null)
.setNegativeButton("CANCEL",null)
.create();
dialog.setCanceledOnTouchOutside(false);
dialog.setOnShowListener(new DialogInterface.OnShowListener(){
@Override
public void onShow(DialogInterface d){
dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
final String text=input.getText().toString();
if(text.trim().length()==0){
toast("An empty entry can't be saved");
return;
}
hideKeyboard(input);
dialog.dismiss();
final long addFolder=openFolderId;
worker.execute(new Runnable(){
@Override
public void run(){
final String message;
if(clipId<0){
db.addManual(text,addFolder);
message="Added";
}else{
message=db.updateContent(clipId,text)?"Saved":"No changes";
}
runUi(new Runnable(){
@Override
public void run(){
toast(message);
reload();
}
});
}
});
}
});
}
});
dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
dialog.show();
}

private void showHistory(final long clipId,final VersionRestored callback){
ClipboardVersionsDialog.show(this,db,clipId,worker,new ClipboardVersionsDialog.Listener(){
@Override
public void onRestored(String content){
callback.onRestored(content);
toast("Version restored");
reload();
}
});
}

private void showVersion(final long clipId,final ClipboardDb.Version version,final VersionRestored callback){
dialogBuilder()
.setTitle(cyanTitle("Saved "+formatDate(version.savedAt)))
.setView(textScroller(version.content))
.setPositiveButton("RESTORE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
confirm("Restore this version?","The saved text becomes a previous version and this one becomes the current text. Unsaved changes in the editor are replaced.","RESTORE",new Runnable(){
@Override
public void run(){
worker.execute(new Runnable(){
@Override
public void run(){
final boolean ok=db.restoreVersion(version.id);
runUi(new Runnable(){
@Override
public void run(){
if(ok){
callback.onRestored(version.content);
toast("Version restored");
reload();
}else{
toast("Could not restore");
}
}
});
}
});
}
});
}
})
.setNegativeButton("DELETE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
worker.execute(new Runnable(){
@Override
public void run(){
db.deleteVersion(version.id);
runUi(new Runnable(){
@Override
public void run(){
toast("Version deleted");
showHistory(clipId,callback);
}
});
}
});
}
})
.setNeutralButton("CLOSE",null)
.show();
}

// ================================================================== folders

private interface FolderChoice{
void onChosen(long folderId);
}

/** Lets the user pick a folder (or create one); used by Move to. */
private void chooseFolder(String title,final FolderChoice choice){
final List<ClipboardDb.Folder> folders=db.listFolders();
String[] labels=new String[folders.size()+1];
for(int i=0;i<folders.size();i++){
labels[i]=folders.get(i).name+"  ("+folders.get(i).count+")";
}
labels[folders.size()]="+ New folder\u2026";
dialogBuilder()
.setTitle(cyanTitle(title))
.setItems(labels,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
if(which<folders.size()){
choice.onChosen(folders.get(which).id);
}else{
promptName("New folder","",new NameResult(){
@Override
public void onName(String name){
long id=db.createFolder(name);
if(id<0){
toast("That folder name is empty or already used");
}else{
choice.onChosen(id);
}
}
});
}
}
})
.setNegativeButton("CANCEL",null)
.show();
}

private void moveClips(final List<Long> ids){
chooseFolder("Move to",new FolderChoice(){
@Override
public void onChosen(final long folderId){
runDb(new Runnable(){public void run(){db.moveToFolder(ids,folderId);}},"Moved");
}
});
}

private interface NameResult{
void onName(String name);
}

private void promptName(String title,String initial,final NameResult result){
final EditText input=new EditText(this);
input.setText(initial);
input.setSelection(initial.length());
input.setSingleLine(true);
input.setTextColor(COLOR_TEXT);
input.setHintTextColor(COLOR_HINT);
input.setBackground(roundedBox(COLOR_SPINNER_BG,COLOR_ACCENT,8));
input.setPadding(dp(10),dp(8),dp(10),dp(8));
FrameLayout box=new FrameLayout(this);
box.setPadding(dp(20),dp(8),dp(20),0);
box.addView(input);
final AlertDialog d=dialogBuilder()
.setTitle(cyanTitle(title))
.setView(box)
.setPositiveButton("OK",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dlg,int w){
result.onName(input.getText().toString().trim());
}
})
.setNegativeButton("CANCEL",null)
.create();
d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
d.show();
}

/** Rows of "name (count)" with rename and delete icons; used for folders and tags. */
private interface RowActions{
void onOpen(int index);
void onRename(int index);
void onDelete(int index);
}

private void fillNameRows(LinearLayout container,List<String> names,List<Boolean> locked,boolean openable,final RowActions actions){
container.removeAllViews();
for(int i=0;i<names.size();i++){
final int index=i;
LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(dp(6),dp(2),dp(2),dp(2));

TextView name=new TextView(this);
name.setText(names.get(i));
name.setTextColor(COLOR_TEXT);
name.setTextSize(15);
name.setPadding(dp(6),dp(10),dp(6),dp(10));
if(openable){
name.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
actions.onOpen(index);
}
});
}
row.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

if(!locked.get(i).booleanValue()){
ImageView rename=iconButton(R.drawable.ic_edit_pencil,"Rename");
rename.setColorFilter(COLOR_ACCENT,PorterDuff.Mode.SRC_IN);
rename.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
actions.onRename(index);
}
});
row.addView(rename,new LinearLayout.LayoutParams(dp(40),dp(40)));

ImageView del=iconButton(R.drawable.ic_clip_trash,"Delete");
del.setColorFilter(COLOR_DANGER,PorterDuff.Mode.SRC_IN);
del.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
actions.onDelete(index);
}
});
row.addView(del,new LinearLayout.LayoutParams(dp(40),dp(40)));
}
container.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

View line=new View(this);
line.setBackgroundColor(COLOR_DIVIDER);
container.addView(line,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,1));
}
}

private void showFoldersDialog(){
final LinearLayout rows=new LinearLayout(this);
rows.setOrientation(LinearLayout.VERTICAL);
ScrollView scroll=new ScrollView(this);
scroll.setPadding(dp(14),dp(4),dp(14),0);
scroll.addView(rows);

final AlertDialog dialog=dialogBuilder()
.setTitle(cyanTitle("Folders"))
.setView(scroll)
.setPositiveButton("NEW FOLDER",null)
.setNegativeButton("CLOSE",null)
.create();

final Runnable[] refill=new Runnable[1];
refill[0]=new Runnable(){
@Override
public void run(){
final List<ClipboardDb.Folder> folders=db.listFolders();
final int total=db.countClips(false);
final ArrayList<String> names=new ArrayList<String>();
final ArrayList<Boolean> locked=new ArrayList<Boolean>();
names.add("All entries  ("+total+")");
locked.add(Boolean.TRUE);
names.add("\u2605 Favorites  ("+db.countFavorites()+")");
locked.add(Boolean.TRUE);
names.add("\u270E Edited  ("+db.countEdited()+")");
locked.add(Boolean.TRUE);
for(int i=0;i<folders.size();i++){
names.add(folders.get(i).name+"  ("+folders.get(i).count+")"+(folders.get(i).isDefault?"  \u2022 default":""));
locked.add(Boolean.valueOf(folders.get(i).isDefault));
}
fillNameRows(rows,names,locked,true,new RowActions(){
@Override
public void onOpen(int index){
favoritesView=index==1;
editedView=index==2;
openFolderId=index<=2?-1:folders.get(index-3).id;
dialog.dismiss();
if(tab!=TAB_PASTES){
switchTab(TAB_PASTES);
}else{
reload();
}
}
@Override
public void onRename(int index){
final ClipboardDb.Folder f=folders.get(index-3);
promptName("Rename folder",f.name,new NameResult(){
@Override
public void onName(String name){
if(!db.renameFolder(f.id,name)){
toast("That folder name is empty or already used");
}
refill[0].run();
reload();
}
});
}
@Override
public void onDelete(int index){
final ClipboardDb.Folder f=folders.get(index-3);
confirm("Delete folder \""+f.name+"\"?","Its "+f.count+(f.count==1?" entry moves":" entries move")+" to Default.","DELETE",new Runnable(){
@Override
public void run(){
if(db.deleteFolder(f.id)){
if(openFolderId==f.id){
openFolderId=-1;
}
}
refill[0].run();
reload();
}
});
}
});
}
};
refill[0].run();

dialog.setOnShowListener(new DialogInterface.OnShowListener(){
@Override
public void onShow(DialogInterface d){
dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
promptName("New folder","",new NameResult(){
@Override
public void onName(String name){
if(db.createFolder(name)<0){
toast("That folder name is empty or already used");
}
refill[0].run();
}
});
}
});
}
});
dialog.show();
}

// ================================================================== tags

private interface TagResult{
void onResult(List<Long> checkedIds);
}

private void showClipTags(final long clipId){
HashSet<Long> pre=new HashSet<Long>(db.tagIdsOf(clipId));
showTagPicker("Tags",pre,"SAVE",null,new TagResult(){
@Override
public void onResult(final List<Long> checked){
runDb(new Runnable(){public void run(){db.setTags(clipId,checked);}},null);
}
},null);
}

/** Multi-choice list of tags with a box to create a new tag on the spot. neutralLabel null = no third button. */
private void showTagPicker(String title,Set<Long> preChecked,String positiveLabel,String neutralLabel,final TagResult onPositive,final TagResult onNeutral){
final HashSet<Long> checked=new HashSet<Long>(preChecked);
final ArrayList<ClipboardDb.Tag> tags=new ArrayList<ClipboardDb.Tag>(db.listTags());

LinearLayout box=new LinearLayout(this);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(16),dp(4),dp(16),0);

LinearLayout addRow=new LinearLayout(this);
addRow.setOrientation(LinearLayout.HORIZONTAL);
addRow.setGravity(Gravity.CENTER_VERTICAL);
final EditText newTag=new EditText(this);
newTag.setHint("New tag");
newTag.setHintTextColor(COLOR_HINT);
newTag.setTextColor(COLOR_TEXT);
newTag.setSingleLine(true);
newTag.setTextSize(14);
newTag.setBackground(roundedBox(COLOR_SPINNER_BG,COLOR_ACCENT,8));
newTag.setPadding(dp(10),dp(6),dp(10),dp(6));
addRow.addView(newTag,new LinearLayout.LayoutParams(0,dp(38),1f));
Button addButton=smallButton("ADD");
LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(38));
ap.setMargins(dp(6),0,0,0);
addRow.addView(addButton,ap);
box.addView(addRow);

final ListView list=new ListView(this);
list.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
final ArrayAdapter<String> listAdapter=new ArrayAdapter<String>(this,android.R.layout.simple_list_item_multiple_choice,new ArrayList<String>()){
@Override
public View getView(int position,View convertView,ViewGroup parent){
TextView t=(TextView)super.getView(position,convertView,parent);
t.setTextColor(COLOR_TEXT);
t.setTextSize(15);
return t;
}
};
list.setAdapter(listAdapter);
LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(230));
lp.setMargins(0,dp(6),0,0);
box.addView(list,lp);

final Runnable[] rebuild=new Runnable[1];
rebuild[0]=new Runnable(){
@Override
public void run(){
listAdapter.clear();
for(int i=0;i<tags.size();i++){
listAdapter.add(tags.get(i).name);
}
listAdapter.notifyDataSetChanged();
for(int i=0;i<tags.size();i++){
list.setItemChecked(i,checked.contains(Long.valueOf(tags.get(i).id)));
}
}
};
rebuild[0].run();

list.setOnItemClickListener(new AdapterView.OnItemClickListener(){
@Override
public void onItemClick(AdapterView<?> parent,View view,int position,long id){
Long key=Long.valueOf(tags.get(position).id);
if(list.isItemChecked(position)){
checked.add(key);
}else{
checked.remove(key);
}
}
});

addButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
String name=newTag.getText().toString().trim();
if(name.length()==0){
return;
}
long id=db.createTag(name);
if(id<0){
toast("That tag already exists");
return;
}
checked.add(Long.valueOf(id));
tags.clear();
tags.addAll(db.listTags());
newTag.setText("");
rebuild[0].run();
}
});

AlertDialog.Builder b=dialogBuilder()
.setTitle(cyanTitle(title))
.setView(box)
.setPositiveButton(positiveLabel,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
onPositive.onResult(new ArrayList<Long>(checked));
}
})
.setNegativeButton("CANCEL",null);
if(neutralLabel!=null&&onNeutral!=null){
b.setNeutralButton(neutralLabel,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
onNeutral.onResult(new ArrayList<Long>(checked));
}
});
}
b.show();
}

private void showManageTags(){
final LinearLayout rows=new LinearLayout(this);
rows.setOrientation(LinearLayout.VERTICAL);
ScrollView scroll=new ScrollView(this);
scroll.setPadding(dp(14),dp(4),dp(14),0);
scroll.addView(rows);

final AlertDialog dialog=dialogBuilder()
.setTitle(cyanTitle("Tags"))
.setView(scroll)
.setPositiveButton("NEW TAG",null)
.setNegativeButton("CLOSE",null)
.create();

final Runnable[] refill=new Runnable[1];
refill[0]=new Runnable(){
@Override
public void run(){
final List<ClipboardDb.Tag> tags=db.listTags();
ArrayList<String> names=new ArrayList<String>();
ArrayList<Boolean> locked=new ArrayList<Boolean>();
for(int i=0;i<tags.size();i++){
names.add(tags.get(i).name+"  ("+tags.get(i).count+")");
locked.add(Boolean.FALSE);
}
if(tags.size()==0){
names.add("No tags yet");
locked.add(Boolean.TRUE);
}
fillNameRows(rows,names,locked,false,new RowActions(){
@Override
public void onOpen(int index){
}
@Override
public void onRename(int index){
final ClipboardDb.Tag t=tags.get(index);
promptName("Rename tag",t.name,new NameResult(){
@Override
public void onName(String name){
if(!db.renameTag(t.id,name)){
toast("That tag name is empty or already used");
}
refill[0].run();
reload();
}
});
}
@Override
public void onDelete(int index){
final ClipboardDb.Tag t=tags.get(index);
confirm("Delete tag \""+t.name+"\"?","The tag is removed from "+t.count+(t.count==1?" entry":" entries")+". The entries stay.","DELETE",new Runnable(){
@Override
public void run(){
db.deleteTag(t.id);
refill[0].run();
reload();
}
});
}
});
}
};
refill[0].run();

dialog.setOnShowListener(new DialogInterface.OnShowListener(){
@Override
public void onShow(DialogInterface d){
dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
promptName("New tag","",new NameResult(){
@Override
public void onName(String name){
if(db.createTag(name)<0){
toast("That tag name is empty or already used");
}
refill[0].run();
}
});
}
});
}
});
dialog.show();
}

// ================================================================== page overflow menu

private void showPageMenu(View anchor){
LinearLayout menu=new LinearLayout(this);
menu.setOrientation(LinearLayout.VERTICAL);
menu.setBackgroundResource(R.drawable.bg_menu_dark);
menu.setMinimumWidth(dp(200));
menu.setPadding(dp(6),dp(6),dp(6),dp(6));

final PopupWindow popup=new PopupWindow(menu,ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT,true);
popup.setBackgroundDrawable(new ColorDrawable(0x00000000));
popup.setOutsideTouchable(true);
if(Build.VERSION.SDK_INT>=21){
popup.setElevation(dp(8));
}

String[] labels=new String[]{"Sort","Select","Clear All","Settings"};
for(int i=0;i<labels.length;i++){
final int index=i;
TextView row=new TextView(this);
row.setText(labels[i]);
row.setTextColor(COLOR_TEXT);
row.setTextSize(16);
row.setPadding(dp(16),dp(12),dp(16),dp(12));
row.setClickable(true);
row.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
popup.dismiss();
onPageMenuItem(index);
}
});
menu.addView(row,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
}
popup.showAsDropDown(anchor,0,0);
}

private void onPageMenuItem(int index){
if(index==0){
showSortDialog();
}else if(index==1){
if(tab==TAB_PASTES||tab==TAB_SEARCH||tab==TAB_TRASH){
enterSelection(-1);
}
}else if(index==2){
showClearAll();
}else{
showSettingsDialog();
}
}

private void showSortDialog(){
int current=ClipboardPrefs.getInt(this,ClipboardPrefs.SORT_MODE);
dialogBuilder()
.setTitle(cyanTitle("Sort"))
.setSingleChoiceItems(new String[]{"Newest first","Oldest first","Alphabetical"},current,new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int which){
ClipboardPrefs.setInt(ClipboardHistoryPage.this,ClipboardPrefs.SORT_MODE,which);
d.dismiss();
if(tab==TAB_SEARCH){
searchSortSpinner.setSelection(which);
}
reload();
}
})
.setNegativeButton("CANCEL",null)
.show();
}

private void showClearAll(){
confirm("Clear all entries?","Every entry in every folder moves to the Trash, where it can still be restored until the Trash is emptied.","CLEAR ALL",new Runnable(){
@Override
public void run(){
runDb(new Runnable(){public void run(){db.clearAllToTrash();}},"Moved to Trash");
}
});
}

// ================================================================== service card, permissions, Root Helper

private boolean bindingCard=false;

private void setServiceEnabled(boolean enabled){
ClipboardPrefs.setBool(this,ClipboardPrefs.SERVICE_ENABLED,enabled);
if(enabled){
// Clipboard History runs inside the app's notification service (no second notification): turn that on first when it is off
if(!ClipboardCapture.notificationServiceAllowed(this)&&host instanceof MainActivity){
((MainActivity)host).ensureNotificationService("Clipboard History");
}

if(!ClipboardCapture.start(this)){
ClipboardPrefs.setBool(this,ClipboardPrefs.SERVICE_ENABLED,false);
toast("Clipboard History could not start; the notification service is off");
refreshServiceCard();
return;
}
}else{
ClipboardCapture.stop(this);
}
AppLog.w("[INFO] [ClipboardHistory] Service switched "+(enabled?"on":"off")+"...");
}

private boolean notificationsGranted(){
if(Build.VERSION.SDK_INT<33){
return true;
}
return checkSelfPermission("android.permission.POST_NOTIFICATIONS")==PackageManager.PERMISSION_GRANTED;
}

private boolean batteryUnrestricted(){
if(Build.VERSION.SDK_INT<23){
return true;
}
try{
PowerManager pm=(PowerManager)getSystemService(Context.POWER_SERVICE);
return pm!=null&&pm.isIgnoringBatteryOptimizations(getPackageName());
}catch(Exception e){
return false;
}
}

private String rootStateLabel(){
int state=ClipboardPrefs.getInt(this,ClipboardPrefs.ROOT_STATE);
if(state==1){
return "Ready";
}else if(state==2){
return "No root";
}else if(state==3){
return "Denied";
}else if(state==4){
return "Partial";
}
return "Check";
}

private void refreshServiceCard(){
boolean enabled=ClipboardPrefs.getBool(this,ClipboardPrefs.SERVICE_ENABLED);
bindingCard=true;
serviceSwitch.setChecked(enabled);
// The overlay's x box turns the overlay off by itself: the switch follows the saved value
overlaySwitch.setChecked(ClipboardPrefs.getBool(this,ClipboardPrefs.OVERLAY_ENABLED));
bindingCard=false;

int ok=(notificationsGranted()?1:0)+(batteryUnrestricted()?1:0);
permissionsButton.setText("Permissions \u2022 "+(ok==2?"OK":ok+"/2"));
permissionsButton.setTextColor(ok==2?COLOR_GRANTED:COLOR_WARNING);
rootButton.setText("Root Helper \u2022 "+rootStateLabel());
int state=ClipboardPrefs.getInt(this,ClipboardPrefs.ROOT_STATE);
rootButton.setTextColor(state==1?COLOR_GRANTED:(state==0?COLOR_TEXT:COLOR_WARNING));

// The switch is saved as on: make sure the capture service is really running (after an update or a reboot)
if(enabled&&!ClipboardCapture.isRunning()){
ClipboardCapture.start(this);
}
}

private void openSettingsIntent(Intent intent){
try{
startActivity(intent);
}catch(Exception e){
try{
startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
}catch(Exception e2){
toast("Can't open the Android settings");
}
}
}

private void showPermissionsDialog(){
LinearLayout box=new LinearLayout(this);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(18),dp(6),dp(18),0);

boolean notif=notificationsGranted();
addPermissionRow(box,"Notifications",notif?"Allowed":"Not allowed",notif,"OPEN",new Runnable(){
@Override
public void run(){
Intent i;
if(Build.VERSION.SDK_INT>=26){
i=new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS);
i.putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName());
}else{
i=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
}
openSettingsIntent(i);
}
});

boolean battery=batteryUnrestricted();
addPermissionRow(box,"Battery optimization",battery?"Unrestricted":"Optimized (Android may stop the service)",battery,"OPEN",new Runnable(){
@Override
public void run(){
Intent i;
if(Build.VERSION.SDK_INT>=23&&!batteryUnrestricted()){
i=new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,Uri.parse("package:"+getPackageName()));
}else{
i=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()));
}
openSettingsIntent(i);
}
});

boolean readerOn=ClipboardReaderService.isEnabled(this);
if(Build.VERSION.SDK_INT>=29){
addPermissionRow(box,"Clipboard Reader (Accessibility)",readerOn?(ClipboardReaderService.isConnected()?"On: catches text copied in other apps":"On: starting..."):"Off: copies made in other apps are missed",readerOn,readerOn?"OPEN":"GRANT",new Runnable(){
@Override
public void run(){
ClipboardReaderService.promptEnable(ClipboardHistoryPage.this);
}
});
}

String clipStatus;
boolean clipOk;
if(Build.VERSION.SDK_INT<29){
clipStatus="No Android restriction";
clipOk=true;
}else if(readerOn){
clipStatus="Copies in other apps are read by the Clipboard Reader";
clipOk=true;
}else{
clipStatus="Android 10+: only while this page or your keyboard has focus";
clipOk=false;
}
addPermissionRow(box,"Clipboard in background",clipStatus,clipOk,null,null);

boolean overlayOk=ClipboardOverlayService.canDraw(this);
addPermissionRow(box,"Display over other apps",overlayOk?"Allowed (the clipboard overlay can show)":"Not allowed (needed for the clipboard overlay)",overlayOk,"OPEN",new Runnable(){
@Override
public void run(){
openOverlayPermission();
}
});

int rootState=ClipboardPrefs.getInt(this,ClipboardPrefs.ROOT_STATE);
String rootText;
switch(rootState){
case 1:
rootText="Root works: set up and verified";
break;
case 2:
rootText="No root on this phone";
break;
case 3:
rootText="Root was denied or did not answer";
break;
case 4:
rootText="Root works, but some settings could not be applied";
break;
default:
rootText="Not run yet. Grants what it can through root";
break;
}
addPermissionRow(box,"Root Helper",rootText,rootState==1,"RUN",new Runnable(){
@Override
public void run(){
runRootHelper();
}
});

final AlertDialog d=dialogBuilder()
.setTitle(cyanTitle("Permissions"))
.setView(box)
.setPositiveButton("CLOSE",null)
.create();
d.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface dialog){
refreshServiceCard();
}
});
d.show();
}

private void addPermissionRow(LinearLayout box,String name,String status,boolean ok,String buttonLabel,final Runnable action){
LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(6),0,dp(6));

LinearLayout texts=new LinearLayout(this);
texts.setOrientation(LinearLayout.VERTICAL);
TextView n=new TextView(this);
n.setText(name);
n.setTextColor(COLOR_TEXT);
n.setTextSize(15);
texts.addView(n);
TextView s=new TextView(this);
s.setText(status);
s.setTextColor(ok?COLOR_GRANTED:COLOR_WARNING);
s.setTextSize(12.5f);
texts.addView(s);
row.addView(texts,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

if(buttonLabel!=null){
Button b=smallButton(buttonLabel);
b.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
action.run();
}
});
LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(34));
bp.setMargins(dp(8),0,0,0);
row.addView(b,bp);
}
box.addView(row);
}

private static class RootOut{
int code=-1;
String out="";
boolean failed=false;
}

private RootOut rootExec(String command,final long timeoutMs){
RootOut r=new RootOut();
StringBuilder sb=new StringBuilder();
r.code=RootSession.run(command,timeoutMs,sb);
r.out=sb.toString().trim();
return r;
}

/**
 * Root Helper: checks that su works, then tries the supported enhanced capture settings and verifies each one
 * (nothing is reported as done unless Android confirms it). Runs only when the button is pressed.
 */
private void runRootHelper(){
toast("Waiting for root approval\u2026");
rootButton.setEnabled(false);
final String pkg=getPackageName();

worker.execute(new Runnable(){
@Override
public void run(){
final StringBuilder report=new StringBuilder();
int state;

RootOut id=rootExec("id",30000L);
if(id.failed){
state=2;
report.append("\u2718 Root is not available on this phone (su not found).\n");
}else if(id.code!=0||!id.out.contains("uid=0")){
state=3;
report.append("\u2718 Root access was denied or su did not answer.\n");
}else{
report.append("\u2714 Root access granted.\n");
state=1;
boolean partial=false;

if(Build.VERSION.SDK_INT>=29){
// Only the app-op: Android can still limit background reads to the app in focus, which the Clipboard Reader covers
rootExec("appops set "+pkg+" READ_CLIPBOARD allow",10000L);
report.append("\u2714 Clipboard app-op set to allow (Android may still limit background reads).\n");

rootExec(ClipboardReaderService.enableScript(ClipboardHistoryPage.this),15000L);
if(ClipboardReaderService.isEnabled(ClipboardHistoryPage.this)){
report.append("\u2714 Clipboard Reader: turned on in Accessibility.\n");
}else{
partial=true;
report.append("\u2718 Clipboard Reader: still off (Android may need Allow restricted settings in App info).\n");
}
}else{
report.append("\u2714 Android 9 or older: the clipboard has no background restriction.\n");
}

// Silent read through root (the shell user may read the clipboard in the background on Android 14)
if(!ClipboardRootReader.isSupported()){
report.append("\u2022 Root clipboard read: only checked on Android 14, so this phone uses the reader screen.\n");
}else{
ClipboardRootReader.Outcome rr=ClipboardRootReader.read();
if(rr.answered&&rr.text!=null){
ClipboardReaderService.resetRootFailures();
report.append("\u2714 Root clipboard read works ("+rr.text.length()+" characters read just now).\n");
}else if(rr.answered){
ClipboardReaderService.resetRootFailures();
report.append("\u2714 Root clipboard read works, but nothing readable is copied right now.\n");
}else{
report.append("\u2718 Root clipboard read did not work; the reader screen is used instead.\n");
}
}

if(Build.VERSION.SDK_INT>=33){
rootExec("pm grant "+pkg+" android.permission.POST_NOTIFICATIONS",10000L);
if(notificationsGranted()){
report.append("\u2714 Notifications: allowed (verified).\n");
}else{
partial=true;
report.append("\u2718 Notifications: still not allowed.\n");
}
}

rootExec("dumpsys deviceidle whitelist +"+pkg,10000L);
if(batteryUnrestricted()){
report.append("\u2714 Battery optimization: unrestricted (verified).\n");
}else{
partial=true;
report.append("\u2718 Battery optimization: still optimized.\n");
}
if(partial){
state=4;
}
}

final int finalState=state;
ClipboardPrefs.setInt(ClipboardHistoryPage.this,ClipboardPrefs.ROOT_STATE,finalState);
runUi(new Runnable(){
@Override
public void run(){
rootButton.setEnabled(true);
refreshServiceCard();
dialogBuilder()
.setTitle(cyanTitle("Root Helper"))
.setMessage(report.toString().trim())
.setPositiveButton("OK",null)
.show();
}
});
}
});
}

private String firstLine(String s){
int i=s.indexOf('\n');
String line=i>=0?s.substring(0,i):s;
return line.length()>80?line.substring(0,80):line;
}

// ================================================================== Settings dialog

private Switch settingsSwitchRow(LinearLayout box,String label,boolean value){
LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(4),0,dp(4));
TextView t=new TextView(this);
t.setText(label);
t.setTextColor(COLOR_TEXT);
t.setTextSize(14);
row.addView(t,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
Switch s=new Switch(this);
styleSwitch(s);
s.setChecked(value);
row.addView(s);
box.addView(row);
return s;
}

private EditText settingsNumberRow(LinearLayout box,String label,int value){
LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.HORIZONTAL);
row.setGravity(Gravity.CENTER_VERTICAL);
row.setPadding(0,dp(4),0,dp(4));
TextView t=new TextView(this);
t.setText(label);
t.setTextColor(COLOR_TEXT);
t.setTextSize(14);
row.addView(t,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));
EditText e=new EditText(this);
e.setInputType(InputType.TYPE_CLASS_NUMBER);
e.setText(String.valueOf(value));
e.setTextColor(COLOR_TEXT);
e.setTextSize(14);
e.setSingleLine(true);
e.setGravity(Gravity.CENTER);
e.setBackground(roundedBox(COLOR_SPINNER_BG,COLOR_ACCENT,8));
e.setPadding(dp(6),dp(4),dp(6),dp(4));
row.addView(e,new LinearLayout.LayoutParams(dp(84),dp(38)));
box.addView(row);
return e;
}

private Spinner settingsSpinnerRow(LinearLayout box,String label,List<String> options,int selected){
LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.VERTICAL);
row.setPadding(0,dp(4),0,dp(4));
TextView t=new TextView(this);
t.setText(label);
t.setTextColor(COLOR_TEXT);
t.setTextSize(14);
row.addView(t);
Spinner s=makeSpinner();
s.setAdapter(spinnerAdapter(options));
s.setSelection(selected);
LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,dp(38));
sp.setMargins(0,dp(4),0,0);
row.addView(s,sp);
box.addView(row);
return s;
}

private void settingsHeader(LinearLayout box,String title){
TextView h=new TextView(this);
h.setText(title);
h.setTextColor(COLOR_ACCENT);
h.setTextSize(15);
h.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
h.setPadding(0,dp(14),0,dp(2));
box.addView(h);
View line=new View(this);
line.setBackgroundColor(COLOR_DIVIDER);
box.addView(line,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,1));
}

private void settingsNote(LinearLayout box,String text){
TextView n=new TextView(this);
n.setText(text);
n.setTextColor(COLOR_HINT);
n.setTextSize(12);
n.setPadding(0,dp(2),0,dp(2));
box.addView(n);
}

private int parseInt(EditText e,int min,int max,int fallback){
try{
int v=Integer.parseInt(e.getText().toString().trim());
return Math.max(min,Math.min(max,v));
}catch(Exception ex){
return fallback;
}
}

// ===================== Export / Import =====================

private void startExport(){
try{
Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("application/json");
intent.putExtra(Intent.EXTRA_TITLE,"nbw3_clipboard_history_"+new SimpleDateFormat("yyyy-MM-dd",Locale.US).format(new Date())+".json");
host.startActivityForResult(intent,REQUEST_EXPORT);
}catch(Exception e){
toast("Could not open the save screen");
}
}

private void startImport(){
try{
Intent intent=new Intent(Intent.ACTION_OPEN_DOCUMENT);
intent.addCategory(Intent.CATEGORY_OPENABLE);
intent.setType("*/*");
host.startActivityForResult(intent,REQUEST_IMPORT);
}catch(Exception e){
toast("Could not open the file picker");
}
}

/** Called by the main screen with the file the user chose for the export (null = cancelled). */
public void onExportDestinationPicked(final Uri uri){
if(uri==null){
return;
}
final Context app=getApplicationContext();
toast("Exporting\u2026");
worker.execute(new Runnable(){
@Override
public void run(){
String message;
try{
java.io.OutputStream out=app.getContentResolver().openOutputStream(uri,"w");
if(out==null){
throw new Exception("No output");
}
ClipboardBackup.Result r;
try{
r=ClipboardBackup.export(app,out);
}finally{
out.close();
}
message="Exported "+r.clips+(r.clips==1?" entry":" entries")+", "+r.folders+(r.folders==1?" folder":" folders")+", "+r.tags+(r.tags==1?" tag":" tags");
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Export failed: "+e.getClass().getSimpleName()+": "+e.getMessage());
message="Export failed";

// A half written backup is no use: the file the picker made is removed again
try{
android.provider.DocumentsContract.deleteDocument(app.getContentResolver(),uri);
}catch(Throwable ignored){
}
}
final String text=message;
runUi(new Runnable(){
@Override
public void run(){
Toast.makeText(host,text,Toast.LENGTH_LONG).show();
}
});
}
});
}

/** Called by the main screen with the file the user chose to import (null = cancelled). */
public void onImportFilePicked(final Uri uri){
if(uri==null){
return;
}
dialogBuilder()
.setTitle(cyanTitle("Import backup"))
.setMessage("MERGE adds what is missing and keeps your current entries.\n\nREPLACE deletes all current entries, the Trash, folders and tags first, then loads the file.")
.setPositiveButton("MERGE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
runImport(uri,false);
}
})
.setNegativeButton("REPLACE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
confirm("Replace everything?","All current clipboard entries, the Trash, folders and tags are deleted before the file is loaded. A damaged file changes nothing.","REPLACE",new Runnable(){
@Override
public void run(){
runImport(uri,true);
}
});
}
})
.setNeutralButton("CANCEL",null)
.show();
}

private void runImport(final Uri uri,final boolean replace){
final Context app=getApplicationContext();
toast("Importing\u2026");
worker.execute(new Runnable(){
@Override
public void run(){
String message;
try{
java.io.InputStream in=app.getContentResolver().openInputStream(uri);
if(in==null){
throw new Exception("No input");
}
ClipboardBackup.Result r;
try{
r=ClipboardBackup.importFrom(app,in,replace);
}finally{
in.close();
}
message="Imported "+r.clips+(r.clips==1?" entry":" entries")+(r.skipped>0?" ("+r.skipped+" already there)":"")+", "+r.versions+" old versions; new folders: "+r.folders+", new tags: "+r.tags;
}catch(Exception e){
AppLog.w("[ERROR] [ClipboardHistory] Import failed: "+e.getClass().getSimpleName()+": "+e.getMessage());

// Say what went wrong: a file of another kind, a damaged file, or a file that could not be read
String reason=e.getMessage()!=null&&e.getMessage().startsWith("Not a Clipboard")
?"not a Clipboard History backup"
:e.getMessage()!=null&&e.getMessage().startsWith("Backup version")?"made by a newer version of the app"
:(e instanceof java.io.IOException||e instanceof java.io.FileNotFoundException)?"the file could not be read":"the file is damaged";
message="Import failed: "+reason+" (nothing was changed)";
}
final String text=message;
runUi(new Runnable(){
@Override
public void run(){
Toast.makeText(host,text,Toast.LENGTH_LONG).show();
housekeepingDone=true;
reload();
}
});
}
});
}

/** A color box (opens the color dialog) and an opacity slider (0 - 100 %) in one settings row. Returns the slider. */
private SeekBar overlayColorRow(LinearLayout box,final String label,final int[] rgb,int percent,final int defaultRgb){
LinearLayout row=new LinearLayout(this);
row.setOrientation(LinearLayout.VERTICAL);
row.setPadding(0,dp(6),0,dp(4));

LinearLayout top=new LinearLayout(this);
top.setOrientation(LinearLayout.HORIZONTAL);
top.setGravity(Gravity.CENTER_VERTICAL);

TextView name=new TextView(this);
name.setText(label);
name.setTextColor(COLOR_TEXT);
name.setTextSize(14);
top.addView(name,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

final View swatch=new View(this);
swatch.setBackground(roundedBox(0xFF000000|(rgb[0]&0xFFFFFF),COLOR_BUTTON_BORDER,6));
top.addView(swatch,new LinearLayout.LayoutParams(dp(84),dp(30)));
row.addView(top);

final TextView opacityLabel=new TextView(this);
opacityLabel.setTextColor(COLOR_SUBTEXT);
opacityLabel.setTextSize(12);
opacityLabel.setPadding(0,dp(4),0,0);
row.addView(opacityLabel);

final SeekBar bar=new SeekBar(this);
bar.setMax(100);
bar.setProgress(Math.max(0,Math.min(100,percent)));
opacityLabel.setText("Opacity: "+bar.getProgress()+"%");
bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(SeekBar seekBar,int progress,boolean fromUser){
opacityLabel.setText("Opacity: "+progress+"%");
}

@Override
public void onStartTrackingTouch(SeekBar seekBar){
}

@Override
public void onStopTrackingTouch(SeekBar seekBar){
}
});
row.addView(bar);

swatch.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
ColorPickerDialog.show(host,label,0xFF000000|(rgb[0]&0xFFFFFF),0xFF000000|defaultRgb,new ColorPickerDialog.Callback(){
@Override
public void onColor(int argb){
rgb[0]=argb&0xFFFFFF;
swatch.setBackground(roundedBox(0xFF000000|rgb[0],COLOR_BUTTON_BORDER,6));
}
});
}
});

box.addView(row);
return bar;
}

/** The overlay switch of the service card: needs Display over other apps; without it the switch goes back off and the Android screen opens. */
private void setOverlayEnabled(boolean enabled){
if(enabled){
if(ClipboardOverlayService.canDraw(this)){
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_ENABLED,true);
ClipboardOverlayService.start(this);
}else{
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_ENABLED,false);
bindingCard=true;
overlaySwitch.setChecked(false);
bindingCard=false;
toast("Allow Display over other apps first, then turn the overlay on again");
openOverlayPermission();
}
}else{
ClipboardPrefs.setBool(this,ClipboardPrefs.OVERLAY_ENABLED,false);
ClipboardOverlayService.stop(this);
}
}

private void openOverlayPermission(){
try{
Intent i=new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()));
openSettingsIntent(i);
}catch(Exception e){
toast("Could not open the Display over other apps screen");
}
}

private void showSettingsDialog(){
final Context c=this;
final List<ClipboardDb.Folder> folders=db.listFolders();

LinearLayout box=new LinearLayout(this);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(dp(18),dp(0),dp(18),dp(8));

// Overlay: a window over other apps with the clipboard list
settingsHeader(box,"Clipboard overlay");
settingsNote(box,"The overlay is turned on and off with the Show Clipboard Overlay switch at the top of the Clipboard History page. Move it by the title bar, resize it with the corner at the bottom right, and close it with the x box. Needs Display over other apps.");
ArrayList<String> overlayFonts=new ArrayList<String>();
overlayFonts.add("Auto (follows the window width)");
overlayFonts.add("Smaller (2 steps)");
overlayFonts.add("Small (1 step)");
overlayFonts.add("Big (1 step)");
overlayFonts.add("Bigger (2 steps)");
final Spinner overlayFont=settingsSpinnerRow(box,"Overlay font size",overlayFonts,Math.max(0,Math.min(4,ClipboardPrefs.getInt(c,ClipboardPrefs.OVERLAY_FONT))));
ExtraSettings.init(c);
final Switch overlayAccess=settingsSwitchRow(box,"Use the Accessibility window (needs Touch & App Detector)",ExtraSettings.getBool(ExtraSettings.CLIP_ACCESSIBILITY));
final int[] overlayFg={ClipboardPrefs.getInt(c,ClipboardPrefs.OVERLAY_FG)};
final int[] overlayBg={ClipboardPrefs.getInt(c,ClipboardPrefs.OVERLAY_BG)};
final SeekBar fgAlpha=overlayColorRow(box,"Overlay text color",overlayFg,ClipboardPrefs.getInt(c,ClipboardPrefs.OVERLAY_FG_ALPHA),0xFFFFFF);
final SeekBar bgAlpha=overlayColorRow(box,"Overlay background color",overlayBg,ClipboardPrefs.getInt(c,ClipboardPrefs.OVERLAY_BG_ALPHA),0x101820);

// General
settingsHeader(box,"General");
final EditText maxHistory=settingsNumberRow(box,"Maximum history (0 = no limit)",ClipboardPrefs.getInt(c,ClipboardPrefs.MAX_HISTORY));
ArrayList<String> folderNames=new ArrayList<String>();
folderNames.add("Default");
final ArrayList<Long> folderIds=new ArrayList<Long>();
folderIds.add(Long.valueOf(-1));
int folderSel=0;
long savedFolder=ClipboardPrefs.getInt(c,ClipboardPrefs.DEFAULT_FOLDER_ID);
for(int i=0;i<folders.size();i++){
if(folders.get(i).isDefault){
continue;
}
folderNames.add(folders.get(i).name);
folderIds.add(Long.valueOf(folders.get(i).id));
if(folders.get(i).id==savedFolder){
folderSel=folderNames.size()-1;
}
}
final Spinner defaultFolder=settingsSpinnerRow(box,"Folder for new entries",folderNames,folderSel);
ArrayList<String> dups=new ArrayList<String>();
dups.add("Skip duplicates (move the old entry to the top)");
dups.add("Keep duplicates");
final Spinner dupMode=settingsSpinnerRow(box,"Duplicates",dups,ClipboardPrefs.getInt(c,ClipboardPrefs.DUP_MODE)==1?1:0);

// Clipboard
settingsHeader(box,"Clipboard");
final Switch captureOnOpen=settingsSwitchRow(box,"Also capture when this page opens",ClipboardPrefs.getBool(c,ClipboardPrefs.CAPTURE_ON_OPEN));
final Switch useReader=settingsSwitchRow(box,"Use the Clipboard Reader for copies in other apps",ClipboardPrefs.getBool(c,ClipboardPrefs.READER_ENABLED));
final Switch useRoot=settingsSwitchRow(box,"Read copies through root (no screen flash)",ClipboardPrefs.getBool(c,ClipboardPrefs.ROOT_READ));
final Switch ignoreOwn=settingsSwitchRow(box,"Ignore text copied from this page",ClipboardPrefs.getBool(c,ClipboardPrefs.IGNORE_OWN));
final EditText minLen=settingsNumberRow(box,"Shortest text to keep (characters)",ClipboardPrefs.getInt(c,ClipboardPrefs.MIN_LENGTH));
final EditText maxLen=settingsNumberRow(box,"Longest text to keep (characters)",ClipboardPrefs.getInt(c,ClipboardPrefs.MAX_LENGTH));
settingsNote(box,"Android 10 and newer only let the app in focus read the clipboard. With the Clipboard Reader turned on in Accessibility, the app notices a copy and reads it. With root (Android 14) it reads silently; otherwise it briefly opens a see-through screen (the app underneath may pause for a moment).");

// History
settingsHeader(box,"History");
final EditText cleanupDays=settingsNumberRow(box,"Move entries older than (days, 0 = never)",ClipboardPrefs.getInt(c,ClipboardPrefs.CLEANUP_DAYS));
settingsNote(box,"Old entries go to the Trash first. The cleanup runs when this page opens.");

// Trash
settingsHeader(box,"Trash");
final EditText trashDays=settingsNumberRow(box,"Delete Trash entries after (days, 0 = never)",ClipboardPrefs.getInt(c,ClipboardPrefs.TRASH_DAYS));

// Organization
settingsHeader(box,"Organization");
final Switch pinnedFirst=settingsSwitchRow(box,"Show pinned entries first",ClipboardPrefs.getBool(c,ClipboardPrefs.PINNED_FIRST));
final Switch protect=settingsSwitchRow(box,"Keep pinned and favorite entries out of cleanup",ClipboardPrefs.getBool(c,ClipboardPrefs.PROTECT_ORGANIZED));
Button manageTags=smallButton("Manage tags");
LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,dp(36));
mp.setMargins(0,dp(6),0,0);
manageTags.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
showManageTags();
}
});
box.addView(manageTags,mp);

// Appearance
settingsHeader(box,"Appearance");
settingsNote(box,"Colors, fonts and text size follow the NBW3 theme and the text size chosen in Extended App Settings.");
final Switch showDate=settingsSwitchRow(box,"Show capture date and time",ClipboardPrefs.getBool(c,ClipboardPrefs.SHOW_DATE));
final EditText previewLines=settingsNumberRow(box,"Preview lines per entry (1 - 10)",ClipboardPrefs.getInt(c,ClipboardPrefs.PREVIEW_LINES));
final EditText pageSizeField=settingsNumberRow(box,"Entries per page (1 - 100)",ClipboardPrefs.getInt(c,ClipboardPrefs.PAGE_SIZE));
final EditText fabOpacityField=settingsNumberRow(box,"Add button (green pencil) opacity (10 - 100 %)",ClipboardPrefs.getInt(c,ClipboardPrefs.FAB_OPACITY));
final EditText pagerOpacityField=settingsNumberRow(box,"Page bar (Page 1 of 10) opacity (10 - 100 %)",ClipboardPrefs.getInt(c,ClipboardPrefs.PAGER_OPACITY));
final EditText navOpacityField=settingsNumberRow(box,"Navigation bar (Trash / Pastes / Search) opacity (10 - 100 %)",ClipboardPrefs.getInt(c,ClipboardPrefs.NAV_OPACITY));

// Privacy
settingsHeader(box,"Privacy");
final Switch ignoreSensitive=settingsSwitchRow(box,"Skip content marked sensitive (passwords)",ClipboardPrefs.getBool(c,ClipboardPrefs.IGNORE_SENSITIVE));
final Switch hidePreviews=settingsSwitchRow(box,"Hide entry text in the list",ClipboardPrefs.getBool(c,ClipboardPrefs.HIDE_PREVIEWS));
final Switch requireUnlock=settingsSwitchRow(box,"SECURITY: Ask for the screen lock (PIN, pattern, password or fingerprint) before Clipboard History opens",ClipboardPrefs.getBool(c,ClipboardPrefs.REQUIRE_UNLOCK));
settingsNote(box,"Entries stay on this phone, in the app's private storage.");
TextView encryptionNote=new TextView(this);
encryptionNote.setText("The records themselves are not encrypted. Encryption may come in the future, but nobody has asked for it yet!");
encryptionNote.setTextColor(COLOR_HINT);
encryptionNote.setTextSize(10);
encryptionNote.setPadding(0,dp(2),0,dp(2));
box.addView(encryptionNote);

// Export / Import
settingsHeader(box,"Export / Import");
settingsNote(box,"Saves every entry, the Trash, folders, tags and edit history in one file, or loads such a file back.");
LinearLayout backupRow=new LinearLayout(this);
backupRow.setOrientation(LinearLayout.HORIZONTAL);
Button exportButton=smallButton("EXPORT");
exportButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startExport();
}
});
LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(0,dp(36),1f);
ep.setMargins(0,dp(6),dp(4),0);
backupRow.addView(exportButton,ep);
Button importButton=smallButton("IMPORT");
importButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
startImport();
}
});
LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(0,dp(36),1f);
ip.setMargins(dp(4),dp(6),0,0);
backupRow.addView(importButton,ip);
box.addView(backupRow);

ScrollView scroll=new ScrollView(this);
scroll.addView(box);

dialogBuilder()
.setTitle(cyanTitle("Clipboard History settings"))
.setView(scroll)
.setPositiveButton("SAVE",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface d,int w){
ClipboardPrefs.setInt(c,ClipboardPrefs.MAX_HISTORY,parseInt(maxHistory,0,100000,500));
int fp=defaultFolder.getSelectedItemPosition();
ClipboardPrefs.setInt(c,ClipboardPrefs.DEFAULT_FOLDER_ID,fp>=0&&fp<folderIds.size()?(int)folderIds.get(fp).longValue():-1);
ClipboardPrefs.setInt(c,ClipboardPrefs.DUP_MODE,dupMode.getSelectedItemPosition());
ClipboardPrefs.setBool(c,ClipboardPrefs.CAPTURE_ON_OPEN,captureOnOpen.isChecked());
ClipboardPrefs.setBool(c,ClipboardPrefs.READER_ENABLED,useReader.isChecked());
ClipboardPrefs.setBool(c,ClipboardPrefs.ROOT_READ,useRoot.isChecked());
ClipboardPrefs.setBool(c,ClipboardPrefs.IGNORE_OWN,ignoreOwn.isChecked());
ClipboardPrefs.setInt(c,ClipboardPrefs.MIN_LENGTH,parseInt(minLen,1,1000,1));
ClipboardPrefs.setInt(c,ClipboardPrefs.MAX_LENGTH,parseInt(maxLen,100,1048576,50000));
ClipboardPrefs.setInt(c,ClipboardPrefs.CLEANUP_DAYS,parseInt(cleanupDays,0,3650,0));
ClipboardPrefs.setInt(c,ClipboardPrefs.TRASH_DAYS,parseInt(trashDays,0,3650,30));
ClipboardPrefs.setBool(c,ClipboardPrefs.PINNED_FIRST,pinnedFirst.isChecked());
ClipboardPrefs.setBool(c,ClipboardPrefs.PROTECT_ORGANIZED,protect.isChecked());
ClipboardPrefs.setBool(c,ClipboardPrefs.SHOW_DATE,showDate.isChecked());
ClipboardPrefs.setInt(c,ClipboardPrefs.PREVIEW_LINES,parseInt(previewLines,1,10,3));
ClipboardPrefs.setInt(c,ClipboardPrefs.PAGE_SIZE,parseInt(pageSizeField,1,100,5));
ClipboardPrefs.setInt(c,ClipboardPrefs.FAB_OPACITY,parseInt(fabOpacityField,10,100,70));
ClipboardPrefs.setInt(c,ClipboardPrefs.PAGER_OPACITY,parseInt(pagerOpacityField,10,100,90));
ClipboardPrefs.setInt(c,ClipboardPrefs.NAV_OPACITY,parseInt(navOpacityField,10,100,90));
applyBarOpacity();
ClipboardPrefs.setBool(c,ClipboardPrefs.IGNORE_SENSITIVE,ignoreSensitive.isChecked());
ClipboardPrefs.setBool(c,ClipboardPrefs.HIDE_PREVIEWS,hidePreviews.isChecked());

boolean wantLock=requireUnlock.isChecked();

if(wantLock&&!PageLock.isSecure(c)){
wantLock=false;
toast("Set a screen lock (PIN, pattern, password or fingerprint) in Android settings first");
}

ClipboardPrefs.setBool(c,ClipboardPrefs.REQUIRE_UNLOCK,wantLock);

ClipboardPrefs.setInt(c,ClipboardPrefs.OVERLAY_FONT,overlayFont.getSelectedItemPosition());
ClipboardPrefs.setInt(c,ClipboardPrefs.OVERLAY_FG,overlayFg[0]&0xFFFFFF);
ClipboardPrefs.setInt(c,ClipboardPrefs.OVERLAY_BG,overlayBg[0]&0xFFFFFF);
ClipboardPrefs.setInt(c,ClipboardPrefs.OVERLAY_FG_ALPHA,fgAlpha.getProgress());
ClipboardPrefs.setInt(c,ClipboardPrefs.OVERLAY_BG_ALPHA,bgAlpha.getProgress());

ExtraSettings.Values access=ExtraSettings.getValues();
access.setBool(ExtraSettings.CLIP_ACCESSIBILITY,overlayAccess.isChecked());
ExtraSettings.saveValues(access);

// The overlay switch is on the page itself: the window just picks up the new font and colors
ClipboardOverlayService.refreshSettings(c);

housekeepingDone=false;
toast("Settings saved");
reload();
}
})
.setNegativeButton("CANCEL",null)
.show();
}

}
