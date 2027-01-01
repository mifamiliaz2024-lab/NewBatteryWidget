package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Environment;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * VIEW MOST RECENT LOG FILE (Extra App Settings, Application Logs card).
 *
 * 1. Lists the log files of the app's data folder and of the Documents folder (the Documents one
 *    only when the permissions allow it) and picks the most recent one.
 * 2. Builds a compact HTML report of it in /sdcard/Android/data/[package]/files/tmp/.
 * 3. Shows the report in a Dialog with a WebView that floats over the app.
 * 4. Deletes the report file when the dialog is closed.
 */
public final class LogViewer{

private static final String REPORT_PREFIX="log_report_";
private static final String REPORT_SUFFIX=".html";

private static final Pattern NAME_DATE=Pattern.compile("(\\d{4}-\\d{2}-\\d{2})");

private static final int COLOR_PANEL=0xFF0B1620;
private static final int COLOR_BORDER=0xFF29465E;
private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_BLUE=0xFF3598DB;

private static boolean busy=false;
private static Dialog openDialog=null;

private LogViewer(){
}

// ===================== Which log file =====================

/** The most recent log file of the data folder and the Documents folder, or null if there is none. */
public static File findMostRecentLog(Context context){
File best=null;
String bestDate="";

try{
String appCode=appCode(context);
ArrayList<File> folders=logFolders(context,appCode);
HashSet<String> seen=new HashSet<String>();

for(int f=0;f<folders.size();f++){
File[] files=folders.get(f).listFiles();

// null: the folder does not exist or the permissions do not allow reading it
if(files==null){
continue;
}

for(int i=0;i<files.length;i++){
File file=files[i];

if(file==null||!file.isFile()||!file.canRead()){
continue;
}

String lower=file.getName().toLowerCase(Locale.US);

if(!lower.startsWith(appCode.toLowerCase(Locale.US)+"_")||!lower.endsWith(".txt")){
continue;
}

if(!seen.add(file.getAbsolutePath())){
continue;
}

String date=dateInName(file.getName());

if(best==null||isMoreRecent(file,date,best,bestDate)){
best=file;
bestDate=date;
}
}
}
}catch(Exception ignored){
}

return best;
}

/** True when there is at least one log file to show (this is what enables the button). */
public static boolean hasLogFile(Context context){
return findMostRecentLog(context)!=null;
}

// The date in the file name decides first (nbw3_2026-11-12.log.TXT); for the same day the last change decides
private static boolean isMoreRecent(File file,String date,File best,String bestDate){
int byDate=date.compareTo(bestDate);

if(byDate!=0){
return byDate>0;
}

if(file.lastModified()!=best.lastModified()){
return file.lastModified()>best.lastModified();
}

return file.length()>best.length();
}

private static String dateInName(String name){
Matcher m=NAME_DATE.matcher(name);

return m.find()?m.group(1):"";
}

// The data folder first, then the Documents folder; each with its prev_logs folder
private static ArrayList<File> logFolders(Context context,String appCode){
ArrayList<File> roots=new ArrayList<File>();

try{
File active=AppLog.getLogDirectory();

if(active!=null){
roots.add(active);
}
}catch(Exception ignored){
}

try{
File data=context.getExternalFilesDir(null);

if(data!=null){
roots.add(new File(data,"logs"));
}
}catch(Exception ignored){
}

try{
File documents=Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);

if(documents!=null){
roots.add(new File(documents,appCode+"_logs"));
}
}catch(Exception ignored){
}

ArrayList<File> folders=new ArrayList<File>();
HashSet<String> seen=new HashSet<String>();

for(int i=0;i<roots.size();i++){
File root=roots.get(i);

if(seen.add(root.getAbsolutePath())){
folders.add(root);
}

File previous=new File(root,"prev_logs");

if(seen.add(previous.getAbsolutePath())){
folders.add(previous);
}
}

return folders;
}

// Same rule as AppLog: the last part of the package name
private static String appCode(Context context){
try{
String packageName=context.getPackageName();

if(packageName==null||packageName.length()==0){
return "app";
}

int lastDot=packageName.lastIndexOf('.');

if(lastDot>=0&&lastDot<packageName.length()-1){
return packageName.substring(lastDot+1);
}

return packageName;
}catch(Exception e){
return "app";
}
}

/** Closes the dialog if it is open (the report file is deleted by its dismiss listener). */
public static void dismiss(){
Dialog dialog=openDialog;

if(dialog!=null){
try{
dialog.dismiss();
}catch(Exception ignored){
}
}
}

// ===================== Open =====================

/** Does everything: picks the log file, builds the report in the background and shows the dialog. */
public static void open(final Activity activity){
if(activity==null||busy||(openDialog!=null&&openDialog.isShowing())){
return;
}

busy=true;

new Thread(new Runnable(){
@Override
public void run(){
File log=null;
LogReport.Result result=null;
String error=null;

try{
log=findMostRecentLog(activity);

if(log!=null){
File folder=reportFolder(activity);

deleteOldReports(folder);

String stamp=new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss",Locale.US).format(new Date());

result=LogReport.build(log,new File(folder,REPORT_PREFIX+stamp+REPORT_SUFFIX));
}
}catch(Throwable t){
error=String.valueOf(t);
result=null;
}

final File logFile=log;
final LogReport.Result report=result;
final String failure=error;

activity.runOnUiThread(new Runnable(){
@Override
public void run(){
busy=false;

if(logFile==null){
Toast.makeText(activity,"There are no log files yet",Toast.LENGTH_SHORT).show();
return;
}

if(report==null){
AppLog.w("[ERROR] [LogViewer] Could not build the log report: "+failure+"...");
Toast.makeText(activity,"Could not build the log report",Toast.LENGTH_SHORT).show();
return;
}

if(activity.isFinishing()){
report.file.delete();
return;
}

try{
show(activity,logFile,report);
}catch(Throwable t){
report.file.delete();
AppLog.w("[ERROR] [LogViewer] Could not show the log report: "+t+"...");
Toast.makeText(activity,"Could not show the log report",Toast.LENGTH_SHORT).show();
}
}
});
}
}).start();
}

/** /sdcard/Android/data/[package]/files/tmp/ (the app's own folder in the internal storage if that one is missing) */
private static File reportFolder(Context context) throws Exception{
File folder=context.getExternalFilesDir("tmp");

if(folder==null){
folder=new File(context.getFilesDir(),"tmp");
}

if(!folder.exists()&&!folder.mkdirs()){
throw new java.io.IOException("Could not create "+folder.getAbsolutePath());
}

return folder;
}

// A report left behind (for example when the app was closed while the dialog was open)
private static void deleteOldReports(File folder){
try{
File[] files=folder.listFiles();

if(files==null){
return;
}

for(int i=0;i<files.length;i++){
String name=files[i].getName();

if(name.startsWith(REPORT_PREFIX)&&name.endsWith(REPORT_SUFFIX)){
files[i].delete();
}
}
}catch(Exception ignored){
}
}

// ===================== The dialog =====================

private static void show(final Activity activity,File logFile,final LogReport.Result report){
final float density=activity.getResources().getDisplayMetrics().density;

final Dialog dialog=new Dialog(activity);
dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

// Rounded dark panel: header row (file name + CLOSE) above the WebView
LinearLayout panel=new LinearLayout(activity);
panel.setOrientation(LinearLayout.VERTICAL);

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_PANEL);
background.setCornerRadius(14*density);
background.setStroke(Math.round(2*density),COLOR_ACCENT);
panel.setBackground(background);
panel.setPadding(Math.round(3*density),Math.round(3*density),Math.round(3*density),Math.round(3*density));

LinearLayout header=new LinearLayout(activity);
header.setOrientation(LinearLayout.HORIZONTAL);
header.setGravity(Gravity.CENTER_VERTICAL);
header.setPadding(Math.round(10*density),Math.round(4*density),Math.round(6*density),Math.round(4*density));

TextView title=new TextView(activity);
title.setText("Most recent log: "+logFile.getName());
title.setTextColor(COLOR_ACCENT);
title.setTextSize(12f);
title.setSingleLine(true);
title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
header.addView(title,new LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f));

Button close=new Button(activity);
close.setText("CLOSE");
close.setTextSize(11f);
close.setTextColor(0xFF101820);
close.setSingleLine(true);
close.setMinHeight(0);
close.setMinimumHeight(0);
close.setMinWidth(0);
close.setMinimumWidth(0);
close.setPadding(Math.round(14*density),0,Math.round(14*density),0);
close.setBackgroundTintList(ColorStateList.valueOf(COLOR_BLUE));

LinearLayout.LayoutParams closeParams=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.WRAP_CONTENT,
Math.round(32*density)
);
closeParams.leftMargin=Math.round(8*density);
header.addView(close,closeParams);

panel.addView(header,new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
));

final WebView webView=new WebView(activity);
webView.setBackgroundColor(COLOR_PANEL);
webView.setWebViewClient(new WebViewClient());

WebSettings settings=webView.getSettings();
settings.setJavaScriptEnabled(false);
settings.setAllowFileAccess(true);
settings.setAllowContentAccess(false);
settings.setSupportZoom(true);
settings.setBuiltInZoomControls(true);
settings.setDisplayZoomControls(false);

panel.addView(webView,new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
0,
1f
));

dialog.setContentView(panel);
dialog.setCanceledOnTouchOutside(true);

close.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
dialog.dismiss();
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

// Closed (CLOSE, the back button or a tap outside): the report file goes away
dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){
@Override
public void onDismiss(DialogInterface d){
sizeWatcher.stop();

try{
webView.stopLoading();
}catch(Exception ignored){
}

try{
ViewGroup parent=(ViewGroup)webView.getParent();

if(parent!=null){
parent.removeView(webView);
}

webView.destroy();
}catch(Exception ignored){
}

boolean deleted=report.file.delete();

openDialog=null;

AppLog.w("[INFO] [LogViewer] Log report closed"+(deleted?" and its file deleted":"")+"...");
}
});

Window window=dialog.getWindow();

if(window!=null){
window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);

WindowManager.LayoutParams params=window.getAttributes();
params.dimAmount=0.65f;
window.setAttributes(params);
}

openDialog=dialog;

AppLog.w("[INFO] [LogViewer] Log report opened for "+logFile.getName()
+" ("+report.entries+" entries, "+report.errors+" errors)...");

webView.loadUrl(Uri.fromFile(report.file).toString());

dialog.show();

// Size is set after show(): about 94% of the width (but not wider than 640 dp) and 86% of the height
sizeWindow(activity,window);
}

// The size of the window for the screen as it is now (it is set again when the screen turns)
private static void sizeWindow(Activity activity,Window window){
if(window==null){
return;
}

DisplayMetrics metrics=activity.getResources().getDisplayMetrics();

int width=Math.min(Math.round(metrics.widthPixels*0.94f),Math.round(640*metrics.density));
int height=Math.round(metrics.heightPixels*0.86f);

window.setLayout(width,height);
}

}
