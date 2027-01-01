package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.provider.Settings;
import android.util.DisplayMetrics;

/**
 * "Keep text size independent of Android font size": the app ignores the Font size of Android
 * and works out its own text scale from the width of this screen (in dp) compared with a baseline
 * width (the screen the app was made on). Same width = 100%; narrower = smaller, wider = larger,
 * kept between 90% and 115%.
 */
public class TextScale{

/** The Tecno CK8n (Camon 20 Pro 5G) the app was made on: 1080 px wide at density 3.0. */
public static final int DEFAULT_BASE_WIDTH_DP=360;

public static final float MIN_SCALE=0.90f;
public static final float MAX_SCALE=1.15f;

/** Used by the screens and the floating button: gives them a context with the app's own font scale. */
public static Context wrap(Context base){
try{
// Read straight from the saved settings: the app context may not exist yet
SharedPreferences prefs=base.getSharedPreferences(ExtraSettings.PREFS_NAME,Context.MODE_PRIVATE);

if(!prefs.getBoolean("ui_fixed_text_enabled",true)){
return base;
}

Configuration current=base.getResources().getConfiguration();
float scale=scaleFor(smallestWidthDp(base),prefs.getInt("ui_base_width_dp",DEFAULT_BASE_WIDTH_DP));

if(Math.abs(current.fontScale-scale)<0.001f){
return base;
}

Configuration changed=new Configuration(current);
changed.fontScale=scale;

AppLog.w("[INFO] [TextScale] "+base.getClass().getSimpleName()+": text scale "+Math.round(scale*100f)+"% (screen "+smallestWidthDp(base)
+" dp, baseline "+prefs.getInt("ui_base_width_dp",DEFAULT_BASE_WIDTH_DP)+" dp, Android font scale "+current.fontScale+")...");

return base.createConfigurationContext(changed);
}catch(Throwable t){
return base;
}
}

/** The text scale for a screen width: width / baseline, limited to 90% - 115%. */
public static float scaleFor(int widthDp,int baselineDp){
float scale=(float)widthDp/(float)Math.max(1,baselineDp);

if(scale<MIN_SCALE){
scale=MIN_SCALE;
}

if(scale>MAX_SCALE){
scale=MAX_SCALE;
}

return Math.round(scale*100f)/100f;
}

/** The smaller side of the screen in dp (it follows Android's Display size, not the Font size). */
public static int smallestWidthDp(Context context){
Configuration configuration=context.getResources().getConfiguration();

if(configuration.smallestScreenWidthDp>0){
return configuration.smallestScreenWidthDp;
}

DisplayMetrics metrics=context.getResources().getDisplayMetrics();
return Math.round(Math.min(metrics.widthPixels,metrics.heightPixels)/metrics.density);
}

/** The Font size that is set in Android's display settings (1.0 = Default). */
public static float systemFontScale(Context context){
try{
return Settings.System.getFloat(context.getContentResolver(),Settings.System.FONT_SCALE,1f);
}catch(Throwable t){
return 1f;
}
}
}
