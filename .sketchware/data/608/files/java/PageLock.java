package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;

/**
 * SECURITY: asks the system for the screen lock (PIN, pattern, password; the fingerprint where the system offers it)
 * before a history page is opened. The system draws the screen and does the check: nothing about the lock is seen or stored here.
 */
public final class PageLock{

public static final int REQUEST_NOTIFICATION_HISTORY=7741;
public static final int REQUEST_CLIPBOARD_HISTORY=7742;

private PageLock(){
}

/** True when the phone has a screen lock (PIN, pattern, password or biometrics) that can be asked for. */
public static boolean isSecure(Context context){
return FingerprintStop.isDeviceSecure(context);
}

/** Opens the system lock screen check; the result comes to onActivityResult with this request code. False when it could not be started. */
public static boolean confirm(Activity activity,int requestCode,String title,String description){
try{
KeyguardManager keyguard=(KeyguardManager)activity.getSystemService(Context.KEYGUARD_SERVICE);

if(keyguard==null||!isSecure(activity)){
return false;
}

Intent intent=keyguard.createConfirmDeviceCredentialIntent(title,description);

if(intent==null){
return false;
}

activity.startActivityForResult(intent,requestCode);
return true;
}catch(Throwable t){
AppLog.w("[WARN] [PageLock] Could not ask for the screen lock: "+t.getClass().getSimpleName()+": "+t.getMessage());
return false;
}
}
}
