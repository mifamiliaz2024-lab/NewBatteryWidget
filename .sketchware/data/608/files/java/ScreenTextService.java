package com.mifamiliaz.nbw3;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Lets the Floating Multi-action Button action "Copy Screen Text" read the text of the app on screen, the
 * way a screen reader does (no OCR). It never reads anything by itself: the screen is only read
 * when that action is used.
 */
public class ScreenTextService extends AccessibilityService{

private static final int MAX_NODES=6000;
private static final int MAX_DEPTH=70;
private static final int MAX_CHARS=400000;
private static final long SETTINGS_REPEAT_MS=60000L;

private static volatile ScreenTextService instance=null;
private static long lastSettingsOpenMs=0L;

/** True while Android has the service running (turned on in Accessibility settings). */
public static boolean isConnected(){
return instance!=null;
}

/** True when the service is turned on in Accessibility settings (it may still be starting). */
public static boolean isEnabled(Context context){
if(instance!=null){
return true;
}

try{
String enabled=Settings.Secure.getString(context.getContentResolver(),Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);

if(enabled==null||enabled.length()==0){
return false;
}

ComponentName name=new ComponentName(context,ScreenTextService.class);
String full=name.flattenToString();
String shortName=name.flattenToShortString();

for(String part:enabled.split(":")){
if(part.equalsIgnoreCase(full)||part.equalsIgnoreCase(shortName)){
return true;
}
}
}catch(Throwable ignored){
}

return false;
}

public static void openAccessibilitySettings(Context context){
try{
Intent intent=new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
context.startActivity(intent);
}catch(Throwable t){
AppLog.w("[WARN] [ScreenText] Could not open Accessibility settings: "+t.getClass().getSimpleName()+"...");
}
}

public static void openAppInfo(Context context){
try{
Intent intent=new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+context.getPackageName()));
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
context.startActivity(intent);
}catch(Throwable t){
AppLog.w("[WARN] [ScreenText] Could not open App info: "+t.getClass().getSimpleName()+"...");
}
}

/**
 * The action was used without Accessibility turned on: say so and open the settings, but not on
 * every tap. A second try within a minute (the switch could be greyed out by Android 13's
 * restricted settings) opens this app's App info page instead.
 */
public static void promptEnable(Context context){
long now=SystemClock.elapsedRealtime();
boolean again=lastSettingsOpenMs!=0L&&now-lastSettingsOpenMs<SETTINGS_REPEAT_MS;

if(!again){
CustomToast.show(context,"Turn on Accessibility for this app to copy screen text");
lastSettingsOpenMs=now;
openAccessibilitySettings(context);
return;
}

if(Build.VERSION.SDK_INT>=33){
CustomToast.show(context,"Switch greyed out? In App info tap the 3 dots and allow restricted settings");
lastSettingsOpenMs=now;
openAppInfo(context);
}else{
CustomToast.show(context,"Turn on Accessibility for this app to copy screen text");
}
}

/** The editable field that has the input focus in the app on screen, or null. Look it up again for every use. */
public static AccessibilityNodeInfo findInput(){
ScreenTextService service=instance;
if(service==null||Build.VERSION.SDK_INT<21){
return null;
}
AccessibilityNodeInfo root=null;
try{
AccessibilityNodeInfo node=service.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
if(node==null){
root=service.getRootInActiveWindow();
node=root==null?null:root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT);
}
return node!=null&&node.isEditable()&&node.isEnabled()?node:null;
}catch(Throwable t){
AppLog.w("[WARN] [ScreenText] Could not find the input field: "+t.getClass().getSimpleName()+"...");
return null;
}
}

/** Presses "Paste" in the focused field. The text must already be on the clipboard. */
public static boolean pasteIntoInput(){
AccessibilityNodeInfo node=findInput();
try{
return node!=null&&node.performAction(AccessibilityNodeInfo.ACTION_PASTE);
}catch(Throwable t){
return false;
}
}

/** Inserts at the cursor (or over the selection) without the clipboard. False when that cannot be done safely. */
public static boolean insertIntoInput(String text){
AccessibilityNodeInfo node=findInput();
try{
if(node==null||node.isPassword()||android.os.Build.VERSION.SDK_INT<26){
return false;
}
CharSequence now=node.isShowingHintText()?null:node.getText();
String old=now==null?"":now.toString();
int a=node.getTextSelectionStart();
int b=node.getTextSelectionEnd();
if(old.length()==0){
a=0;
b=0;
}
if(a<0||b<0||a>old.length()||b>old.length()){
return false;
}
int start=Math.min(a,b);
int end=Math.max(a,b);
android.os.Bundle args=new android.os.Bundle();
args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,old.substring(0,start)+text+old.substring(end));
if(!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args)){
return false;
}
android.os.Bundle cursor=new android.os.Bundle();
cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT,start+text.length());
cursor.putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT,start+text.length());
node.refresh();
node.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION,cursor);
return true;
}catch(Throwable t){
return false;
}
}

/** Replaces everything in the focused field. */
public static boolean replaceInput(String text){
AccessibilityNodeInfo node=findInput();
try{
if(node==null){
return false;
}
android.os.Bundle args=new android.os.Bundle();
args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,text);
return node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,args);
}catch(Throwable t){
return false;
}
}

/** All the visible text of the app on screen, one piece per line, or "" when there is none. */
public static String readScreenText(){
ScreenTextService service=instance;

if(service==null){
return "";
}

AccessibilityNodeInfo root=null;

try{
root=service.getRootInActiveWindow();

if(root==null){
return "";
}

StringBuilder out=new StringBuilder();
int[] count=new int[]{0};
String[] last=new String[]{""};

collect(root,out,count,last,0);

return out.toString().trim();
}catch(Throwable t){
AppLog.w("[ERROR] [ScreenText] Could not read the screen: "+t.getClass().getSimpleName()+": "+t.getMessage());
return "";
}finally{
recycle(root);
}
}

private static void collect(AccessibilityNodeInfo node,StringBuilder out,int[] count,String[] last,int depth){
if(node==null||depth>MAX_DEPTH||count[0]>=MAX_NODES||out.length()>=MAX_CHARS){
return;
}

count[0]++;

// Parts of the screen that are not showing (scrolled away, hidden tabs) are left out
if(!node.isVisibleToUser()){
return;
}

int children=node.getChildCount();

if(!node.isPassword()){
CharSequence text=node.getText();

if(text==null||text.length()==0){
// A picture or a label that has no text: its description, but not for plain icon buttons
if(children==0&&!node.isClickable()){
text=node.getContentDescription();
}
}

if(text!=null){
String line=text.toString().trim();

if(line.length()>0&&!line.equals(last[0])){
out.append(line).append('\n');
last[0]=line;
}
}
}

for(int i=0;i<children;i++){
AccessibilityNodeInfo child=null;

try{
child=node.getChild(i);
collect(child,out,count,last,depth+1);
}catch(Throwable ignored){
}finally{
recycle(child);
}
}
}

@SuppressWarnings("deprecation")
private static void recycle(AccessibilityNodeInfo node){
if(node==null){
return;
}

try{
node.recycle();
}catch(Throwable ignored){
}
}

@Override
protected void onServiceConnected(){
super.onServiceConnected();
instance=this;
AppLog.w("[INFO] [ScreenText] Accessibility service connected...");
}

@Override
public boolean onUnbind(Intent intent){
if(instance==this){
instance=null;
}

return super.onUnbind(intent);
}

@Override
public void onDestroy(){
if(instance==this){
instance=null;
}

super.onDestroy();
}

@Override
public void onAccessibilityEvent(AccessibilityEvent event){
// Nothing is read until the Copy Screen Text action is used
}

@Override
public void onInterrupt(){
}
}
