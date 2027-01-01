package com.mifamiliaz.nbw3;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.accessibility.AccessibilityEvent;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;

/**
 * "Clipboard Reader": helps Clipboard History catch text copied in OTHER apps on Android 10 and newer, where only
 * the app in focus can read the clipboard.
 *
 * It does NOT read the screen (declared without access to window content). It only notices that a copy probably
 * just happened: a tap on a "Copy" / "Cut" button, the "Copied" toast (Android 12 and older) or the clipboard
 * confirmation of System UI (Android 13 and newer). Then it opens ClipboardReadActivity, a see-through screen that
 * has focus for a moment, reads the clipboard and closes. Nothing about the screen is stored or logged, only the
 * kind of signal that fired.
 *
 * When this service is not turned on in Accessibility settings, Clipboard History works as before.
 */
public class ClipboardReaderService extends AccessibilityService{

private static final long READ_DELAY_MS=350L;
private static final long MIN_GAP_MS=900L;
private static final int SYSTEMUI_LOG_MAX=25;

// Button labels that mean "this puts text on the clipboard" (whole text, lower case)
private static final String[] COPY_WORDS={
"copy","cut","copy text","copy all","copy link","copy url","copy code","copy to clipboard","copied",
"copiar","cortar","copiar texto","copier","couper","kopieren","ausschneiden","copia","taglia","copiar tudo",
"\u043a\u043e\u043f\u0438\u0440\u043e\u0432\u0430\u0442\u044c","\u0432\u044b\u0440\u0435\u0437\u0430\u0442\u044c",
"kopi\u00ebren","knippen","kopiera","klipp ut","salin","potong","kopyala","kes",
"\u0646\u0633\u062e","\u0642\u0635","\u590d\u5236","\u526a\u5207","\u30b3\u30d4\u30fc","\u5207\u308a\u53d6\u308a","\ubcf5\uc0ac","\uc798\ub77c\ub0b4\uae30"
};

// Parts of a toast or System UI text that mean "copied"
private static final String[] COPIED_WORDS={
"copied","copiado","copiada","copi\u00e9","kopiert","copiato","\u0441\u043a\u043e\u043f\u0438\u0440\u043e\u0432\u0430\u043d","gekopieerd","kopierad","disalin","kopyaland","\u5df2\u590d\u5236","\u30b3\u30d4\u30fc\u3057\u307e\u3057\u305f","\ubcf5\uc0ac\ub428"
};

private static volatile ClipboardReaderService instance=null;
private static boolean nextOpensAppInfo=false;

private final Handler handler=new Handler(Looper.getMainLooper());
private long lastLaunchMs=-100000L;
private boolean launchPending=false;
private static volatile int rootFailures=0;
private final HashSet<String> seenSignals=new HashSet<String>();
private final HashSet<String> seenSystemUi=new HashSet<String>();

private final Runnable launchRunnable=new Runnable(){
@Override
public void run(){
launchPending=false;
launchReader();
}
};

// ===================== Status =====================

/** True while Android has the service running. */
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

ComponentName name=new ComponentName(context,ClipboardReaderService.class);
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

/** Shell line that adds this service to the accessibility services that are already on (nothing else in the list is touched). */
public static String enableScript(Context context){
ComponentName name=new ComponentName(context,ClipboardReaderService.class);
String full=name.flattenToString();
String shortName=name.flattenToShortString();

return
"C='"+full+"'; S='"+shortName+"'; "
+"CUR=$(settings get secure enabled_accessibility_services); "
+"case \":$CUR:\" in *\":$C:\"*|*\":$S:\"*) ;; "
+"*) if [ -z \"$CUR\" ] || [ \"$CUR\" = \"null\" ]; then NEW=\"$C\"; else NEW=\"$CUR:$C\"; fi; "
+"settings put secure enabled_accessibility_services \"$NEW\";; esac; "
+"settings put secure accessibility_enabled 1";
}

/** Takes turns like the Touch & App Detector button: Accessibility settings, then App info (Allow restricted settings), and so on. */
public static void promptEnable(Context context){
if(nextOpensAppInfo){
nextOpensAppInfo=false;

if(Build.VERSION.SDK_INT>=33){
CustomToast.show(context,"Switch greyed out? Tap the 3 dots here and choose Allow restricted settings");
}else{
CustomToast.show(context,"App info opened. Press GRANT again to go back to Accessibility");
}

TouchAppDetectService.openAppInfo(context);
return;
}

nextOpensAppInfo=true;
CustomToast.show(context,"Turn on nbw3: Clipboard Reader in Accessibility");
TouchAppDetectService.openAccessibilitySettings(context);
}

// ===================== Service =====================

@Override
protected void onServiceConnected(){
super.onServiceConnected();
instance=this;
seenSignals.clear();
rootFailures=0;
AppLog.w("[INFO] [ClipboardReader] Accessibility service connected...");
}

@Override
public boolean onUnbind(Intent intent){
if(instance==this){
instance=null;
handler.removeCallbacks(launchRunnable);
AppLog.w("[INFO] [ClipboardReader] Accessibility service disconnected...");
}

return super.onUnbind(intent);
}

@Override
public void onDestroy(){
if(instance==this){
instance=null;
}

handler.removeCallbacks(launchRunnable);
super.onDestroy();
}

@Override
public void onInterrupt(){
}

@Override
public void onAccessibilityEvent(AccessibilityEvent event){
if(event==null||Build.VERSION.SDK_INT<29){
return;
}

try{
CharSequence packageText=event.getPackageName();
String pkg=packageText==null?"":packageText.toString();

// Nothing to do for this app's own screens (its own copies are skipped by the capture anyway)
if(pkg.equals(getPackageName())){
return;
}

String signal=null;
int type=event.getEventType();

if(type==AccessibilityEvent.TYPE_VIEW_CLICKED){
if(clickedCopyButton(event)){
signal="copy button";
}
}else if(type==AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED){
if(textMeansCopied(event)){
signal="copied toast";
}
}else if(type==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){
if(pkg.equals("com.android.systemui")){
CharSequence cls=event.getClassName();
String name=cls==null?"":cls.toString();

// The class names System UI uses on this phone are logged once each, to tune the detection
if(seenSystemUi.size()<SYSTEMUI_LOG_MAX&&seenSystemUi.add(name)){
AppLog.w("[INFO] [ClipboardReader] System UI window class: "+name+"...");
}

if(name.toLowerCase(Locale.US).contains("clip")||textMeansCopied(event)){
signal="system clipboard confirmation";
}
}
}

if(signal!=null){
requestRead(signal);
}
}catch(Throwable t){
AppLog.w("[ERROR] [ClipboardReader] Event failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}

private boolean clickedCopyButton(AccessibilityEvent event){
List<CharSequence> texts=event.getText();

if(texts!=null){
for(CharSequence t:texts){
if(isCopyWord(t)){
return true;
}
}
}

return isCopyWord(event.getContentDescription());
}

private boolean isCopyWord(CharSequence value){
if(value==null){
return false;
}

String text=value.toString().trim().toLowerCase(Locale.getDefault());

if(text.length()==0||text.length()>30){
return false;
}

for(String word:COPY_WORDS){
if(text.equals(word)){
return true;
}
}

return false;
}

private boolean textMeansCopied(AccessibilityEvent event){
List<CharSequence> texts=event.getText();

if(texts!=null){
for(CharSequence t:texts){
if(containsCopiedWord(t)){
return true;
}
}
}

return containsCopiedWord(event.getContentDescription());
}

private boolean containsCopiedWord(CharSequence value){
if(value==null){
return false;
}

String text=value.toString().toLowerCase(Locale.getDefault());

if(text.length()>80){
return false;
}

for(String word:COPIED_WORDS){
if(text.contains(word)){
return true;
}
}

return false;
}

// One read per copy: the button tap and the confirmation of the same copy arrive close together
private void requestRead(String signal){
if(AppShortcuts.isTerminated(this)){
return;
}
if(!ClipboardPrefs.getBool(this,ClipboardPrefs.SERVICE_ENABLED)||!ClipboardPrefs.getBool(this,ClipboardPrefs.READER_ENABLED)){
return;
}

if(seenSignals.add(signal)){
AppLog.w("[INFO] [ClipboardReader] First copy signal of this kind: "+signal+"...");
}

long now=SystemClock.elapsedRealtime();

if(launchPending||now-lastLaunchMs<MIN_GAP_MS){
return;
}

launchPending=true;
handler.postDelayed(launchRunnable,READ_DELAY_MS);
}

/** The Root Helper test worked, so root reads are tried again. */
public static void resetRootFailures(){
rootFailures=0;
}

private void launchReader(){
lastLaunchMs=SystemClock.elapsedRealtime();

// Root first (no screen flash, so no video pausing); the see-through screen only when root could not answer
if(ClipboardPrefs.getBool(this,ClipboardPrefs.ROOT_READ)&&ClipboardRootReader.isSupported()&&rootFailures<3){
final Context app=getApplicationContext();

new Thread(new Runnable(){
@Override
public void run(){
final ClipboardRootReader.Outcome outcome=ClipboardRootReader.read();

handler.post(new Runnable(){
@Override
public void run(){
if(outcome.answered){
rootFailures=0;

if(outcome.text!=null&&!(outcome.sensitive&&ClipboardPrefs.getBool(app,ClipboardPrefs.IGNORE_SENSITIVE))){
ClipboardCapture.captureText(app,outcome.text);
}
return;
}

rootFailures++;
AppLog.w("[WARN] [ClipboardReader] Root could not read the clipboard ("+rootFailures+"/3); using the reader screen...");
openReaderScreen();
}
});
}
}).start();
return;
}

openReaderScreen();
}

private void openReaderScreen(){
try{
Intent intent=new Intent(this,ClipboardReadActivity.class);
intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_NO_ANIMATION|Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS|Intent.FLAG_ACTIVITY_NO_HISTORY);
startActivity(intent);
}catch(Throwable t){
AppLog.w("[WARN] [ClipboardReader] Could not open the reader screen: "+t.getClass().getSimpleName()+": "+t.getMessage());
}
}
}
