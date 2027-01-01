package com.mifamiliaz.nbw3;
import android.content.*;
/** Settings of "Alert on Phrase" (keys start with alert_). */
final class AlertPrefs{
static SharedPreferences get(Context c){return c.getApplicationContext().getSharedPreferences("nbw3_notification_history_prefs",Context.MODE_PRIVATE);}
static int num(Context c,String k,int d){return get(c).getInt("alert_"+k,d);}
static boolean flag(Context c,String k,boolean d){return get(c).getBoolean("alert_"+k,d);}
}
