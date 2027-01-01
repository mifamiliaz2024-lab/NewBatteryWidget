package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.appwidget.AppWidgetManager;
import android.content.Intent;
import android.os.Bundle;

/**
 * Launched by the launcher when a widget is added and when "Reconfigure" / "Settings" is picked
 * in the long-press menu of a widget. It does not show anything: it reports OK to the launcher
 * (so the widget is kept). Adding a widget stops there; Reconfigure also opens Widget Settings
 * on the card of that widget.
 */
public class WidgetConfigActivity extends Activity{

public static final String EXTRA_OPEN_WIDGET_ID="com.mifamiliaz.nbw3.EXTRA_OPEN_WIDGET_ID";

@Override
protected void onCreate(Bundle savedInstanceState){
super.onCreate(savedInstanceState);

setResult(RESULT_CANCELED);

int widgetId=AppWidgetManager.INVALID_APPWIDGET_ID;
Intent incoming=getIntent();

if(incoming!=null&&incoming.getExtras()!=null){
widgetId=incoming.getExtras().getInt(
AppWidgetManager.EXTRA_APPWIDGET_ID,
AppWidgetManager.INVALID_APPWIDGET_ID
);
}

if(widgetId==AppWidgetManager.INVALID_APPWIDGET_ID){
finish();
return;
}

Intent result=new Intent();
result.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID,widgetId);
setResult(RESULT_OK,result);

AppWidgetManager manager=AppWidgetManager.getInstance(this);

// The first run is the widget being added: just let the launcher keep it.
// Later runs (long-press > Reconfigure / Settings) open the card of this widget.
boolean reconfigure=WidgetSettings.isConfigured(this,widgetId);

if(!reconfigure&&WidgetSettings.isSeen(this,widgetId)){
try{
Bundle options=manager.getAppWidgetOptions(widgetId);

reconfigure=options!=null&&(
options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,0)>0||
options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH,0)>0
);
}catch(Exception ignored){}
}

WidgetSettings.markConfigured(this,widgetId);

AppLog.w("[INFO] [WidgetConfigActivity] Widget "+widgetId+(reconfigure?" reconfigure requested; opening Widget Settings...":" is being added..."));

try{
// A widget with a configure screen is not drawn by the system until this is done
BatteryMemoryWidgetProvider.updateWidget(this,manager,widgetId);
}catch(Exception e){
AppLog.w("[ERROR] [WidgetConfigActivity] First update failed: "+e+"...");
}

if(reconfigure){
Intent open=new Intent(this,MainActivity.class);
open.putExtra(EXTRA_OPEN_WIDGET_ID,widgetId);
open.addFlags(
Intent.FLAG_ACTIVITY_NEW_TASK|
Intent.FLAG_ACTIVITY_CLEAR_TOP|
Intent.FLAG_ACTIVITY_SINGLE_TOP
);
startActivity(open);
}

finish();
}

}
