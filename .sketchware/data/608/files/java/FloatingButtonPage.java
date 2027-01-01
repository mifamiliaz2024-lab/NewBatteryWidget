package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ScrollView;

/**
 * The Floating Button page: the Floating Multi-action Button (FMB) tool card (switch, permissions) with its
 * settings card added at the end of it. The settings are built again every time the page opens, so changes
 * that were not applied are thrown away.
 */
public class FloatingButtonPage {

private final Activity activity;
private final Handler handler=new Handler(Looper.getMainLooper());

private View settingsView=null;
private FloatingMuteSettingsCard settings=null;

public FloatingButtonPage(Activity activity){
this.activity=activity;
}

/** Builds the settings card again from the saved settings. */
public void rebuild(){
try{
if(settingsView!=null&&settingsView.getParent() instanceof ViewGroup){
((ViewGroup)settingsView.getParent()).removeView(settingsView);
}

settingsView=null;
settings=null;

View tool=activity.findViewById(R.id.card_floating_mute);

if(!(tool instanceof ViewGroup)){
return;
}

FloatingMuteSettingsCard card=new FloatingMuteSettingsCard(activity,(ViewGroup)tool,-1);
settingsView=card.getView();
settings=card;
}catch(Exception e){
AppLog.w("[ERROR] [FloatingButtonPage] Could not build the Floating Multi-action Button settings: "+e+"...");
}
}

/** Scrolls to the Expanded Menu (EM) Settings (the menu's Open App slice does this). */
public void scrollToEmSettings(long delayMs){
handler.postDelayed(new Runnable(){
@Override
public void run(){
View scroll=activity.findViewById(R.id.page_floating_button);

if(!(scroll instanceof ScrollView)||settings==null){
return;
}

View anchor=settings.getEmSettingsAnchor();

if(anchor==null){
return;
}

int top=0;
View v=anchor;

while(v!=null&&v!=scroll){
top+=v.getTop();

if(!(v.getParent() instanceof View)){
break;
}

v=(View)v.getParent();
}

int margin=Math.round(8f*activity.getResources().getDisplayMetrics().density);
((ScrollView)scroll).smoothScrollTo(0,Math.max(0,top-margin));
}
},delayMs);
}
}
