package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.fingerprint.FingerprintManager;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Small dialog that stops the Repeat Unplugged Alert while the phone is in use: touch the fingerprint
 * sensor, or tap PIN / Pattern to confirm with the screen lock (PIN, pattern or password).
 */
public class FingerprintStopActivity extends Activity{

private static final int CYAN=0xFF18C8D0;
private static final int BORDER_BLUE=0xFF40C4FF;

private static final int REQUEST_CREDENTIAL=7101;

private static FingerprintStopActivity current=null;

private CancellationSignal cancelSignal;
private TextView statusView;
private Button cancelButton;
private boolean finished=false;
private boolean awaitingCredential=false;// the PIN / pattern screen is open on top of this dialog

static boolean isOpen(){
return current!=null;
}

/** Closes the dialog (the alert ended some other way). */
static void closeIfOpen(){
final FingerprintStopActivity activity=current;

if(activity==null){
return;
}

new Handler(Looper.getMainLooper()).post(new Runnable(){
@Override
public void run(){
activity.closeQuietly();
}
});
}

@Override
protected void onCreate(Bundle savedInstanceState){
super.onCreate(savedInstanceState);

current=this;
buildUi();
startListening();
}

private int dp(int value){
return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP,value,getResources().getDisplayMetrics()));
}

private void buildUi(){
FrameLayout root=new FrameLayout(this);
root.setBackgroundColor(0x66000000);

// A tap outside the panel closes the dialog (the alert keeps repeating)
root.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
closeQuietly();
}
});

LinearLayout panel=new LinearLayout(this);
panel.setOrientation(LinearLayout.VERTICAL);
panel.setGravity(Gravity.CENTER_HORIZONTAL);
panel.setPadding(dp(18),dp(16),dp(18),dp(14));
panel.setClickable(true);

GradientDrawable background=new GradientDrawable();
background.setColor(0xF2303030);
background.setCornerRadius(dp(8));
background.setStroke(dp(1),BORDER_BLUE,dp(1),dp(1));
panel.setBackgroundDrawable(background);
// Dotted strokes need the software renderer on older Android versions
panel.setLayerType(View.LAYER_TYPE_SOFTWARE,null);

TextView title=new TextView(this);
title.setText("Stop the Alert");
title.setTextColor(0xFFFFFFFF);
title.setTextSize(TypedValue.COMPLEX_UNIT_SP,16);
title.setTypeface(Typeface.DEFAULT_BOLD);
panel.addView(title);

boolean hasFingerprint=FingerprintStop.isSupported(this);
boolean hasLock=FingerprintStop.isDeviceSecure(this);

statusView=new TextView(this);
statusView.setText(hasFingerprint?(hasLock?"Touch the fingerprint sensor, or use your PIN / pattern":"Touch the fingerprint sensor"):"Use your PIN / pattern");
statusView.setTextColor(0xFFE0E0E0);
statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP,13);
statusView.setGravity(Gravity.CENTER);
statusView.setPadding(0,dp(10),0,dp(12));
panel.addView(statusView);

LinearLayout buttonRow=new LinearLayout(this);
buttonRow.setOrientation(LinearLayout.HORIZONTAL);
buttonRow.setGravity(Gravity.CENTER);

if(hasLock){
Button lockButton=new Button(this);
lockButton.setText("PIN / Pattern");
lockButton.setAllCaps(false);
lockButton.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
lockButton.setTypeface(Typeface.DEFAULT_BOLD);
lockButton.setTextColor(0xFF101820);
lockButton.setPadding(dp(8),0,dp(8),0);

GradientDrawable lockBackground=new GradientDrawable();
lockBackground.setColor(CYAN);
lockBackground.setCornerRadius(dp(18));
lockButton.setBackgroundDrawable(lockBackground);

lockButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
askScreenLock();
}
});

LinearLayout.LayoutParams lockParams=new LinearLayout.LayoutParams(0,dp(36),1f);
lockParams.rightMargin=dp(5);
buttonRow.addView(lockButton,lockParams);
}

cancelButton=new Button(this);
cancelButton.setText("Cancel");
cancelButton.setAllCaps(false);
cancelButton.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
cancelButton.setTextColor(CYAN);
cancelButton.setPadding(dp(8),0,dp(8),0);

GradientDrawable buttonBackground=new GradientDrawable();
buttonBackground.setColor(0x00000000);
buttonBackground.setCornerRadius(dp(18));
buttonBackground.setStroke(dp(1),CYAN);
cancelButton.setBackgroundDrawable(buttonBackground);

cancelButton.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
closeQuietly();
}
});

LinearLayout.LayoutParams cancelParams=new LinearLayout.LayoutParams(0,dp(36),1f);

if(hasLock){
cancelParams.leftMargin=dp(5);
}

buttonRow.addView(cancelButton,cancelParams);
panel.addView(buttonRow,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

int width=Math.min((int)(getResources().getDisplayMetrics().widthPixels*0.72f),dp(260));
FrameLayout.LayoutParams panelParams=new FrameLayout.LayoutParams(width,ViewGroup.LayoutParams.WRAP_CONTENT,Gravity.CENTER);
root.addView(panel,panelParams);

setContentView(root);
}

@SuppressWarnings("deprecation")
private void startListening(){
// No fingerprint set up: the PIN / pattern button is the way to stop the alert
if(Build.VERSION.SDK_INT<23||!FingerprintStop.isSupported(this)){
return;
}

try{
FingerprintManager manager=(FingerprintManager)getSystemService(Context.FINGERPRINT_SERVICE);
cancelSignal=new CancellationSignal();

manager.authenticate(null,cancelSignal,0,new FingerprintManager.AuthenticationCallback(){
@Override
public void onAuthenticationSucceeded(FingerprintManager.AuthenticationResult result){
if(finished){
return;
}

AppLog.w("[INFO] [FingerprintStop] Fingerprint accepted...");
alertStopped();
}

@Override
public void onAuthenticationFailed(){
if(!finished){
statusView.setText("Fingerprint not recognised, try again");
statusView.setTextColor(0xFFFF8A80);
}
}

@Override
public void onAuthenticationHelp(int helpCode,CharSequence helpString){
if(!finished&&helpString!=null){
statusView.setText(helpString);
statusView.setTextColor(0xFFE0E0E0);
}
}

@Override
public void onAuthenticationError(int errorCode,CharSequence errString){
// Cancelled by us (closing the dialog): nothing to show
if(finished||errorCode==FingerprintManager.FINGERPRINT_ERROR_CANCELED){
return;
}

statusView.setText(errString!=null?errString:"Fingerprint sensor not available");
statusView.setTextColor(0xFFFF8A80);
}
},null);
}catch(Throwable t){
AppLog.w("[ERROR] [FingerprintStop] Fingerprint sensor could not be started: "+t.getClass().getSimpleName()+": "+t.getMessage());
statusView.setText("Fingerprint sensor not available");
}
}

private void alertStopped(){
finished=true;
stopListening();

BatteryForegroundService.stopAlertFromFingerprint();
CustomToast.show(getApplicationContext(),"Alert stopped");
finish();
}

/** Asks for the PIN / pattern / password through Android's own confirm screen. */
private void askScreenLock(){
try{
KeyguardManager keyguard=(KeyguardManager)getSystemService(Context.KEYGUARD_SERVICE);
Intent confirm=keyguard!=null?keyguard.createConfirmDeviceCredentialIntent("Stop the Alert","Confirm your screen lock to stop the alert"):null;

if(confirm==null){
statusView.setText("No screen lock is set up on this phone");
statusView.setTextColor(0xFFFF8A80);
return;
}

awaitingCredential=true;
stopListening();
startActivityForResult(confirm,REQUEST_CREDENTIAL);
}catch(Throwable t){
awaitingCredential=false;
AppLog.w("[ERROR] [FingerprintStop] Screen lock confirm failed: "+t.getClass().getSimpleName()+": "+t.getMessage());
statusView.setText("Could not open the screen lock");
statusView.setTextColor(0xFFFF8A80);
startListening();
}
}

@Override
protected void onActivityResult(int requestCode,int resultCode,Intent data){
super.onActivityResult(requestCode,resultCode,data);

if(requestCode!=REQUEST_CREDENTIAL){
return;
}

awaitingCredential=false;

if(finished){
return;
}

if(resultCode==RESULT_OK){
AppLog.w("[INFO] [FingerprintStop] Screen lock confirmed...");
alertStopped();
}else{
statusView.setText("Not confirmed, try again");
statusView.setTextColor(0xFFFF8A80);
startListening();
}
}

private void closeQuietly(){
if(finished){
return;
}

finished=true;
stopListening();
finish();
}

private void stopListening(){
try{
if(cancelSignal!=null){
cancelSignal.cancel();
}
}catch(Throwable ignored){
}

cancelSignal=null;
}

@Override
protected void onStop(){
super.onStop();

// Screen turned off or another app took over: the dialog is not wanted any more
// (not while the PIN / pattern screen is open on top of this dialog)
if(!finished&&!awaitingCredential){
finished=true;
stopListening();
finish();
}
}

@Override
protected void onDestroy(){
stopListening();

if(current==this){
current=null;
}

super.onDestroy();
}
}
