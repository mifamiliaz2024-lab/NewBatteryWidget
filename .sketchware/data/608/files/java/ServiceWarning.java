package com.mifamiliaz.nbw3;

import android.app.ActivityManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Warning card shown at the top of the pages that depend on the Notification Service
 * (BatteryForegroundService: widget updates, the Auto-Rotate Helper, status bar notification
 * and plug / unplug effects) when that service is turned off or is not running.
 */
public class ServiceWarning{

public static final int KIND_WIDGETS=0;
public static final int KIND_AUTOROTATE=1;
public static final int KIND_EXTRA=2;

private static final String PREFS_NAME="nbw3_prefs";
private static final String KEY_NOTIFICATION_SERVICE_ENABLED="notification_service_enabled";
private static final String KEY_WIDGET_SERVICE_ENABLED="widget_service_enabled";

private static final String CARD_TAG="service_warning_card";

private static final int COLOR_BG=0xFF3D2E0F;
private static final int COLOR_STROKE=0xFFE6A23C;
private static final int COLOR_TITLE=0xFFFFC857;
private static final int COLOR_MESSAGE=0xFFF3E3C3;

private ServiceWarning(){}

/** True while BatteryForegroundService is running. */
public static boolean isNotificationServiceRunning(Context context){
try{
ActivityManager manager=(ActivityManager)context.getSystemService(
Context.ACTIVITY_SERVICE
);

if(manager==null){
return true;
}

for(ActivityManager.RunningServiceInfo info:manager.getRunningServices(Integer.MAX_VALUE)){
if(BatteryForegroundService.class.getName().equals(info.service.getClassName())){
return true;
}
}

return false;

}catch(Exception e){
// Cannot tell: do not show a warning that might be wrong
return true;
}
}

/** Returns {title, message} for the warning, or null when everything the page needs is on. */
private static String[] getProblem(Context context,int kind){

SharedPreferences prefs=context.getSharedPreferences(
PREFS_NAME,
Context.MODE_PRIVATE
);

boolean enabled=prefs.getBoolean(KEY_NOTIFICATION_SERVICE_ENABLED,true);
boolean running=enabled&&isNotificationServiceRunning(context);

if(!enabled||!running){

String title=enabled
?"Notification Service is not running"
:"Notification Service is turned off";

String action=enabled
?"Check its status in Main App Services."
:"Turn it on in Main App Services.";

String effect;

if(kind==KIND_WIDGETS){
effect="Your widgets only update while it is running, so they will stay frozen and test mode will not run. ";
}else if(kind==KIND_AUTOROTATE){
effect="The Auto–Rotate Helper runs inside it, so it will not change your rotation until the service is running. ";
}else{
effect="Settings here that depend on it (status bar and notification content, plug in / unplug sounds and vibration, Auto–Rotate toasts) will not take effect until the service is running. ";
}

return new String[]{title,effect+action};
}

if(kind==KIND_WIDGETS&&!prefs.getBoolean(KEY_WIDGET_SERVICE_ENABLED,true)){
return new String[]{
"Widget Service is turned off",
"Your widgets will not update until it is turned on in Main App Services."
};
}

return null;
}

/**
 * Makes sure the warning card is at the top of the page when it is needed and gone when it is
 * not. anchor = the view the card goes in front of, or null to put it first in the parent.
 */
public static void sync(ViewGroup parent,View anchor,int kind){

if(parent==null){
return;
}

try{

for(int i=parent.getChildCount()-1;i>=0;i--){
if(CARD_TAG.equals(parent.getChildAt(i).getTag())){
parent.removeViewAt(i);
}
}

String[] problem=getProblem(parent.getContext(),kind);

if(problem==null){
return;
}

int index=anchor==null?0:Math.max(0,parent.indexOfChild(anchor));

parent.addView(buildCard(parent.getContext(),problem[0],problem[1]),index);

}catch(Exception e){
AppLog.w("[ERROR] [ServiceWarning] Could not update the warning card: "+e+"...");
}
}

private static View buildCard(Context context,String title,String message){

float density=context.getResources().getDisplayMetrics().density;

GradientDrawable background=new GradientDrawable();
background.setColor(COLOR_BG);
background.setCornerRadius(14*density);
background.setStroke(Math.round(1*density),COLOR_STROKE);

LinearLayout card=new LinearLayout(context);
card.setOrientation(LinearLayout.VERTICAL);
card.setPadding(Math.round(10*density),Math.round(10*density),Math.round(10*density),Math.round(10*density));
card.setBackground(background);
card.setTag(CARD_TAG);

LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(
ViewGroup.LayoutParams.MATCH_PARENT,
ViewGroup.LayoutParams.WRAP_CONTENT
);
params.bottomMargin=Math.round(8*density);
card.setLayoutParams(params);

TextView titleView=new TextView(context);
titleView.setText("Warning: "+title);
titleView.setTextColor(COLOR_TITLE);
titleView.setTextSize(13f);
titleView.setTypeface(titleView.getTypeface(),android.graphics.Typeface.BOLD);
card.addView(titleView);

TextView messageView=new TextView(context);
messageView.setText(message);
messageView.setTextColor(COLOR_MESSAGE);
messageView.setTextSize(12f);
messageView.setPadding(0,Math.round(4*density),0,0);
card.addView(messageView);

return card;
}

}
