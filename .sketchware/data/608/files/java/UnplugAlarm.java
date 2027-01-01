package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.List;

/**
 * The Anti-Theft (Unplug) Alarm of the launcher icon shortcut.
 * Enable: remembers the Unplugged Sound Effect settings, then sets the police siren (Sound09), turns the sound,
 * "Vibrate while the Alert is being Played" and "Repeat Unplugged Alert indefinitely" on, plays at 90% volume after 1000 ms.
 * Disable: puts the remembered sound settings back and turns the repeat off.
 * The remembered settings are dropped as soon as the user changes those sound settings by hand.
 */
public class UnplugAlarm{

private static final String PREFS="unplug_alarm";
private static final String KEY_SAVED="saved";
private static final String KEY_ENABLED="enabled";
private static final String KEY_SOUND="sound";
private static final String KEY_DELAY="delay";
private static final String KEY_LOUDER="louder";
private static final String KEY_VOLUME="volume";

private static final String SIREN="Sound09";

/** The settings the alarm remembers; a manual change of any of them ends the alarm's saved state. */
public static final int[] WATCHED_IDS={
ExtraSettings.UNPLUGGED_SOUND_ENABLED,
ExtraSettings.UNPLUGGED_SOUND,
ExtraSettings.UNPLUGGED_SOUND_DELAY_MS,
ExtraSettings.UNPLUGGED_SOUND_LOUDER,
ExtraSettings.UNPLUGGED_SOUND_VOLUME
};

private static SharedPreferences prefs(Context context){
return context.getApplicationContext().getSharedPreferences(PREFS,Context.MODE_PRIVATE);
}

/** True while the settings from before the alarm are remembered (= the alarm is on). */
public static boolean isActive(Context context){
return prefs(context).getBoolean(KEY_SAVED,false);
}

/** Forgets the remembered settings (the user changed the sound settings by hand). */
public static void forget(Context context){
prefs(context).edit().clear().commit();
AppLog.w("[INFO] [UnplugAlarm] Remembered settings dropped (changed by hand)");
}

private static String findSiren(Context context){
List<String> sounds=EventEffects.listSounds(context);

for(String name:sounds){
if(name.equalsIgnoreCase(SIREN+".ogg")){
return name;
}
}

for(String name:sounds){
if(name.toLowerCase().startsWith(SIREN.toLowerCase())){
return name;
}
}

return null;
}

/** Returns null when done, or what went wrong. */
public static String activate(Context context){
ExtraSettings.init(context);

// Already on: the remembered settings of before must not be overwritten with the alarm's own
if(isActive(context)){
return null;
}

String siren=findSiren(context);

if(siren==null){
return "Sound09 was not found";
}

ExtraSettings.Values values=ExtraSettings.getValues();

prefs(context).edit()
.putBoolean(KEY_SAVED,true)
.putBoolean(KEY_ENABLED,values.getBool(ExtraSettings.UNPLUGGED_SOUND_ENABLED))
.putString(KEY_SOUND,values.getString(ExtraSettings.UNPLUGGED_SOUND))
.putInt(KEY_DELAY,values.getInt(ExtraSettings.UNPLUGGED_SOUND_DELAY_MS))
.putBoolean(KEY_LOUDER,values.getBool(ExtraSettings.UNPLUGGED_SOUND_LOUDER))
.putInt(KEY_VOLUME,values.getInt(ExtraSettings.UNPLUGGED_SOUND_VOLUME))
.commit();

values.setString(ExtraSettings.UNPLUGGED_SOUND,siren);
values.setBool(ExtraSettings.UNPLUGGED_SOUND_ENABLED,true);
// As loud as the app allows (90%) and only 1 second before the siren starts
values.setBool(ExtraSettings.UNPLUGGED_SOUND_LOUDER,true);
values.setInt(ExtraSettings.UNPLUGGED_SOUND_VOLUME,90);
values.setInt(ExtraSettings.UNPLUGGED_SOUND_DELAY_MS,1000);
values.setBool(ExtraSettings.REPEAT_VIBRATE_ENABLED,true);
values.setBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT,true);
ExtraSettings.saveValues(values);

AppLog.w("[INFO] [UnplugAlarm] Activated with "+siren);
return null;
}

public static void deactivate(Context context){
ExtraSettings.init(context);

SharedPreferences saved=prefs(context);
ExtraSettings.Values values=ExtraSettings.getValues();

if(saved.getBoolean(KEY_SAVED,false)){
values.setBool(ExtraSettings.UNPLUGGED_SOUND_ENABLED,saved.getBoolean(KEY_ENABLED,false));
values.setString(ExtraSettings.UNPLUGGED_SOUND,saved.getString(KEY_SOUND,""));
values.setInt(ExtraSettings.UNPLUGGED_SOUND_DELAY_MS,saved.getInt(KEY_DELAY,2000));
values.setBool(ExtraSettings.UNPLUGGED_SOUND_LOUDER,saved.getBoolean(KEY_LOUDER,false));
values.setInt(ExtraSettings.UNPLUGGED_SOUND_VOLUME,saved.getInt(KEY_VOLUME,90));
}

values.setBool(ExtraSettings.REPEAT_UNPLUGGED_ALERT,false);
ExtraSettings.saveValues(values);

saved.edit().clear().commit();
AppLog.w("[INFO] [UnplugAlarm] Deactivated");
}
}
