package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/**
 * Settings of the Extra App Settings page.
 *
 * They live in their own SharedPreferences file ("nbw3_extra_settings"), separate from the rest
 * of the app's settings. Every setting has an id (the constants below); its key, type, default
 * and limits are listed once in the table at the top, and everything else (loading, saving,
 * resetting, comparing) works from that table.
 *
 * The saved values are also kept in memory so code like AppLog can read them on every call
 * without touching the file. The only way to change them is saveValues().
 */
public final class ExtraSettings{

public static final String PREFS_NAME="nbw3_extra_settings";

// ----- Application Logs -----
public static final int LOGGING_ENABLED=0;
public static final int MAX_CURRENT_LOG_FILES=1;
public static final int MAX_PREVIOUS_LOG_FILES=2;
public static final int UPTIME_SAVE_INTERVAL_S=3;

// ----- Sounds & Vibration: plugged in -----
public static final int PLUGGED_VIB_ENABLED=4;
public static final int PLUGGED_VIB_COUNT=5;
public static final int PLUGGED_VIB_INTENSITY=6;
public static final int PLUGGED_VIB_DURATION_MS=7;
public static final int PLUGGED_VIB_GAP_MS=8;
public static final int PLUGGED_SOUND_ENABLED=9;
public static final int PLUGGED_SOUND=10;
public static final int PLUGGED_SOUND_DELAY_MS=11;

// ----- Sounds & Vibration: unplugged -----
public static final int UNPLUGGED_VIB_ENABLED=12;
public static final int UNPLUGGED_VIB_COUNT=13;
public static final int UNPLUGGED_VIB_INTENSITY=14;
public static final int UNPLUGGED_VIB_DURATION_MS=15;
public static final int UNPLUGGED_VIB_GAP_MS=16;
public static final int UNPLUGGED_SOUND_ENABLED=17;
public static final int UNPLUGGED_SOUND=18;
public static final int UNPLUGGED_SOUND_DELAY_MS=19;

// ----- Time Announcer Service -----
public static final int TA_CHANGE_VOLUME=20;
public static final int TA_REQUEST_FOCUS=21;
public static final int TA_LOWER_VOLUME_IF_HIGHER=22;
public static final int TA_SPEECH_RATE=23;
public static final int TA_PITCH=24;
public static final int TA_SPEECH_DELAY_MS=25;
public static final int TA_RESTORE_DELAY_MS=26;

// ----- Status Bar and Notification Content -----
public static final int SHOW_DAY_IN_STATUS_BAR=27;
public static final int SHOW_DATE_TIME=28;
public static final int SHOW_UNPLUGGED=29;
public static final int SHOW_CHARGER=30;
public static final int SHOW_PLUGGED=31;
public static final int SHOW_AUTOROTATE=32;
public static final int SHOW_UPTIME=33;

// ----- Custom Toast -----
public static final int TOAST_OPACITY=34;
public static final int TOAST_BG_COLOR=35;
public static final int TOAST_TEXT_COLOR=36;
public static final int TOAST_TEXT_SIZE_SP=37;
public static final int TOAST_CORNER_DP=38;
public static final int TOAST_PAD_H_DP=39;
public static final int TOAST_PAD_V_DP=40;
public static final int TOAST_MAX_WIDTH_PERCENT=41;
public static final int TOAST_POSITION=42;
public static final int TOAST_DURATION_MS=43;
public static final int TOAST_OFFSET_DP=44;
public static final int TOAST_FADE=45;
public static final int TOAST_FADE_MS=46;
public static final int TOAST_TEXT_OPACITY=47;

// ----- Sounds & Vibration: louder playback -----
public static final int PLUGGED_SOUND_LOUDER=48;
public static final int UNPLUGGED_SOUND_LOUDER=49;
public static final int TOAST_ENABLED=50;
public static final int PLUGGED_SOUND_VOLUME=51;
public static final int UNPLUGGED_SOUND_VOLUME=52;
public static final int REPEAT_UNPLUGGED_ALERT=57;
public static final int AUTOROTATE_TOASTS_ENABLED=53;
public static final int HEADER_ICON_ANIMATION_ENABLED=54;
public static final int BATTERY_ICON_ANIMATION_ENABLED=55;
public static final int MEMORY_ICON_ANIMATION_ENABLED=56;

// ----- Floating Multi-action Button -----
public static final int FMB_NORMAL_TEXT_COLOR=58;
public static final int FMB_NORMAL_BORDER_COLOR=59;
public static final int FMB_NORMAL_FILL_COLOR=60;
public static final int FMB_MUTED_TEXT_COLOR=61;
public static final int FMB_MUTED_BORDER_COLOR=62;
public static final int FMB_MUTED_FILL_COLOR=63;
public static final int FMB_FILL_OPACITY=64;
public static final int FMB_HOLD_MS=65;

// ----- Auto-Rotate Tool app list -----
public static final int APPLIST_LOAD_DELAY_MS=66;

// Repeat Unplugged Alert: vibration while the sound plays, delay between repetitions
public static final int REPEAT_VIBRATE_ENABLED=67;
public static final int REPEAT_DELAY_MS=68;
public static final int REPEAT_VIB_DURATION_MS=69;
public static final int REPEAT_VIB_INTENSITY=70;

// Notification History line in the notification (after the Auto-Rotate line)
public static final int SHOW_HISTORY_TOOL=71;

// Floating Multi-action Button sizes
public static final int FMB_BUTTON_SIZE_DP=72;
public static final int FMB_TEXT_SIZE_DP=73;

// Time Announcer line in the notification (after the Charger Plugged-In line)
public static final int SHOW_TIME_ANNOUNCER=74;

// Volume limits while the phone is in use
public static final int PHONE_USE_LIMIT_ENABLED=75;
public static final int PHONE_USE_ANNOUNCER_PCT=76;
public static final int PHONE_USE_PLUGGED_PCT=77;
public static final int PHONE_USE_UNPLUGGED_PCT=78;
public static final int PHONE_USE_IDLE_S=79;

// Floating Multi-action Button actions: tap 0 = None, 1 = Mute Device Sound, 2 = Open App;
// tap 3 = Take Screenshot, 4 = Take Screenshot (Root), 5 = Take Screenshot with FMB
// hold and double tap 0 = Mute Device Sound, 1 = Hide FMB, 2 = (none), 3 = Take Screenshot, 4 = Take Screenshot (Root), 5 = Take Screenshot with FMB
public static final int FMB_TAP_ACTION=80;
public static final int FMB_HOLD_ACTION=81;
// Double tap action: the same list as the hold action, but (none) is the default and does nothing at all
public static final int FMB_DOUBLE_TAP_ACTION=82;
// Remember Last Page & Position (General/UI Settings)
public static final int REMEMBER_PAGE_ENABLED=83;
public static final int REMEMBER_PAGE_DELAY_MS=84;
// Keep text size independent of Android font size
public static final int UI_FIXED_TEXT_ENABLED=85;
public static final int UI_BASE_WIDTH_DP=86;
// Remember Page Position: needs Remember Last Page (APPLY switches that on too)
public static final int REMEMBER_POSITION_ENABLED=87;
// Repeat Unplugged Alert can also be stopped with a fingerprint
public static final int REPEAT_FINGERPRINT_STOP=88;
// Repeat Times: 0 = forever, otherwise how many times the alert sound plays in total
public static final int REPEAT_TIMES=89;
// Auto-activate: seconds the phone must stay "not in use" before Repeat Unplugged Alert is switched on (0 = off)
public static final int AUTO_ACTIVATE_S=90;
public static final int FMB_TAP_SCREENSHOT=3;
public static final int FMB_TAP_SCREENSHOT_ROOT=4;
public static final int FMB_TAP_SCREENSHOT_FMB=5;
public static final int FMB_TAP_NONE=0;
public static final int FMB_TAP_MUTE=1;
public static final int FMB_TAP_OPEN_APP=2;
public static final int FMB_TAP_HIDE=6;
public static final int FMB_TAP_COPY_TEXT=7;
// Screen Off (Root), Homescreen (no root needed) and Next Action (moves the Tap action on to the next one in the list)
public static final int FMB_TAP_SCREEN_OFF_ROOT=8;
public static final int FMB_TAP_HOME=9;
// Volume Up / Volume Down (media volume, by the Volume step) and the Expanded Menu (pie of actions next to the button)
public static final int FMB_TAP_VOL_UP=10;
public static final int FMB_TAP_VOL_DOWN=11;
public static final int FMB_TAP_EXPANDED=12;
// Make FMB Invisible: the button turns invisible until it is tapped (see FMB invisible state)
public static final int FMB_TAP_INVISIBLE=13;
// Next / Previous Action step the Tap action (they are not in the Tap list: values 0..13 only)
public static final int FMB_TAP_NEXT=14;
// Previous Action: moves the Tap action back to the one before it (first goes to last)
public static final int FMB_TAP_PREV=15;
// Tap, hold and double tap share one list: None, Mute Device Sound, Open App, Take Screenshot,
// Take Screenshot (Root), Take Screenshot with FMB, Hide FMB, Copy Screen Text. (Hold and double tap used an older order.)
public static final int FMB_ACTIONS_V2=91;
// Custom text for the floating button (up to 3 letters or digits)
public static final int FMB_LABEL=92;
// On: the button shows FMB_LABEL; off: initials of the tap / hold / double tap action
public static final int FMB_LABEL_CUSTOM=93;
// Triple tap action: same list as double tap, Previous Action is the default
public static final int FMB_TRIPLE_TAP_ACTION=94;
// How long the button waits for the next tap of a double or triple tap (ms)
public static final int FMB_TAP_WAIT_MS=95;
// Show a toast when Next / Previous Action changes the Tap action (off by default)
public static final int FMB_STEP_TOAST=96;
// Battery Temperature line in the notification (after the Notification History line)
public static final int SHOW_BATTERY_TEMP=97;
// Percent of the maximum media volume that Volume Up / Volume Down change
public static final int FMB_VOLUME_STEP=98;
// Flag: Next / Previous Action moved from 10 / 11 to 13 / 14 in the action lists
public static final int FMB_ACTIONS_V3=99;
// Expanded Menu look
public static final int EM_ICON_COLOR=100;
public static final int EM_BG_COLOR=101;
public static final int EM_BG_OPACITY=102;
// Which Expanded Menu slices are shown: bit number = slice id (Volume Up and Down are always shown)
public static final int EM_SLICES=103;
public static final int EM_PRESSED_ICON_COLOR=104;
public static final int EM_HAPTIC=105;
// Volume step in hundredths of a percent (1 = 0.01 %, 2500 = 25 %); replaces FMB_VOLUME_STEP
public static final int FMB_VOLUME_STEP_X100=106;
// Color of the V78% text on the button
public static final int FMB_VOLUME_TEXT_COLOR=107;
// Color of the Mute slice icon while the media sound is muted
public static final int EM_MUTED_ICON_COLOR=108;
// Ripples of the normal state
public static final int FMB_RIPPLE_COLOR=109;
public static final int FMB_RIPPLE_SPEED=110;
// FMB invisible state (the Expanded Menu's Hide FMB slice)
public static final int FMB_INV_RIPPLE_COLOR=111;
public static final int FMB_INV_BORDER_COLOR=112;
public static final int FMB_INV_SIZE_DP=113;
public static final int FMB_INV_SPEED=114;
public static final int FMB_INV_PREVIEW_MS=115;
// Invisible state: show the button briefly now and then, so the user remembers where it is
public static final int FMB_INV_REMIND=116;
public static final int FMB_INV_PEEK_MS=117;
// Flag: Next / Previous Action moved from 13 / 14 to 14 / 15 (Make FMB Invisible took 13)
public static final int FMB_ACTIONS_V4=118;

// Is root available? -1 not known yet, 0 no, 1 yes (set by the first check, read by the menu and settings)
public static volatile int rootState=-1;

// The V78% text of the button: its own inner fill color and text size
public static final int FMB_VOLUME_FILL_COLOR=119;
public static final int FMB_VOLUME_TEXT_SIZE_DP=120;

// Auto-Rotate Helper: load the list of apps only when the Load List of Available Apps button is tapped
public static final int APPLIST_ON_DEMAND=121;

// Auto-Rotate Helper for UNSET apps: a temporary overlay with ON / OFF buttons for the screen auto-rotation
public static final int UNSET_HELPER_ENABLED=122;
public static final int UNSET_TEXT_COLOR=123;
public static final int UNSET_BORDER_COLOR=124;
public static final int UNSET_BG_COLOR=125;
public static final int UNSET_BG_OPACITY=126;
// 0 top, 1 middle, 2 bottom
public static final int UNSET_POSITION=127;
public static final int UNSET_DURATION_MS=128;
// Opacity of the whole overlay (text, buttons, border and background together)
public static final int UNSET_OVERALL_OPACITY=129;

// Bypass Charging line in the notification (after the Battery Temperature line, before Application Uptime)
public static final int SHOW_BYPASS_CHARGING=130;

// Auto-Rotate Helper alternative for UNSET apps: a quick-settings style tile (never on together with the overlay above)
public static final int UNSET_ALT_ENABLED=131;
// 0 Top Left, 1 Top Center, 2 Top Right, 3 Center Left, 4 Center Screen, 5 Center Right,
// 6 Bottom Left, 7 Bottom Center, 8 Bottom Right, 9 Custom (dragged)
public static final int UNSET_ALT_POSITION=132;
// Look of the tile: greyish background while rotation is locked, bluish while auto-rotate is on
public static final int UNSET_ALT_BG_OFF_COLOR=133;
public static final int UNSET_ALT_BG_ON_COLOR=134;
public static final int UNSET_ALT_ICON_OFF_COLOR=135;
public static final int UNSET_ALT_ICON_ON_COLOR=136;
// Opacity of the background (the icon stays solid)
public static final int UNSET_ALT_BG_OPACITY=137;
// Blur of what is behind the tile (Android 12+, 0 = off)
public static final int UNSET_ALT_BLUR=138;
// Width and height of the tile in dp
public static final int UNSET_ALT_SIZE_DP=139;
// How long the tile shows when an unset app comes to the front, and how long it stays after each tap (ms)
public static final int UNSET_ALT_SHOW_MS=140;
public static final int UNSET_ALT_AFTER_TAP_MS=141;
// Also show the tile when the screen rotates by itself (the tile was not tapped)
// Not used any more (the tile follows the device angle by itself); the id stays reserved because the tables are indexed by id
public static final int UNSET_ALT_ON_ROTATE=142;
// Shape of the tile: 0 circular, 1 square-shaped (rounded corners)
public static final int UNSET_ALT_SHAPE=143;
// Quality of the saved screenshots (JPEG, or WEBP when the next one is on) and the WEBP switch
public static final int FMB_SCREENSHOT_QUALITY=144;
public static final int FMB_SCREENSHOT_WEBP=145;
// The "Last Activity" line of the notification (after App Uptime)
public static final int SHOW_LAST_ACTIVITY=146;
// Oldest location (in minutes) the screenshot EXIF may use: 30 minutes up to 2 weeks
public static final int FMB_GPS_MAX_AGE_MIN=147;
// Write EXIF data (with GPS) in every screenshot, root or not (on by default)
public static final int FMB_ROOT_EXIF=148;
// Screenshot size in hundredths of a percent: 10000 = 100.0% (no resize), 1000 = 10.0%
public static final int FMB_SCREENSHOT_RESIZE_X100=149;

// Opacity of the icon and the whole tile of the Auto-Rotate Helper alternative (100 = solid)
public static final int UNSET_ALT_ICON_OPACITY=150;
public static final int UNSET_ALT_OVERALL_OPACITY=151;
// Opacity of the texts and of the icons (rotate icon and eye) of the Auto-Rotate overlay (100 = solid)
public static final int UNSET_TEXT_OPACITY=152;
public static final int UNSET_ICON_OPACITY=153;

// Expanded Menu Take Screenshot slice: seconds to count down before the screenshot (0 = no countdown, else 3 to 600)
public static final int EM_SHOT_TIMER_S=154;
// Take Screenshot slice, root mode: the menu stays open for the first 3 seconds of the countdown (1 second is added to it)
public static final int EM_SHOT_STAY_OPEN=155;
// Holding the Take Screenshot slice starts a 6 second root screenshot countdown by itself
public static final int EM_SHOT_HOLD=156;
// The alternative tile snaps to the preset positions while it is dragged (with a small tick), and how close it must get (dp)
public static final int UNSET_ALT_SNAP=157;
public static final int UNSET_ALT_SNAP_DP=158;
// Show the tile whenever the device is turned (a sensor measures its angle), for every app, whether or not auto-rotate is on.
// While this is on, UNSET_ALT_ON_ROTATE is switched off (greyed out) and does nothing
// Not used any more; the id stays reserved
public static final int UNSET_ALT_ALWAYS_ROTATE=159;
// The tile forces the screen orientation with root (portrait <-> landscape, also upside down) instead of switching auto-rotate
public static final int UNSET_ALT_FORCE_ORIENT=160;
// The Mute Media Volume slice also shows Android's own volume bar (the volume panel)
public static final int EM_MUTE_SHOW_UI=161;
// Volume Up, Volume Down and Mute Device Sound also show Android's own volume bar (one checkbox for the three)
public static final int VOL_SHOW_UI=162;
// Check on start-up whether the app (its APK) was changed since the last start; if so the root setup runs again
public static final int CHECK_MODIFIED_ENABLED=163;
public static final int CHECK_MODIFIED_DELAY_MS=164;
public static final int CHECK_MODIFIED_OK_CLOSE_MS=165;
public static final int CHECK_MODIFIED_ERR_CLOSE_MS=166;
// The tile saves its setting per app (permanent); off = only remembered until the service or app restarts, and all saved ones are cleared
public static final int TILE_SAVE=167;
// A long press on the tile clears the saved setting of that app
public static final int TILE_LONG_CLEAR=168;
// The hidden (invisible) FMB: its ripples fade from their own color to this one while the charger is unplugged,
// and back to their own color when it is plugged in
public static final int FMB_INV_RIPPLE_UNPLUG=169;
public static final int FMB_INV_RIPPLE_UNPLUG_COLOR=170;
// ... and the border of the hidden button fades to this one in the same way
public static final int FMB_INV_BORDER_UNPLUG_COLOR=171;
// Hidden button, just before it fades out: a box flashes in its middle with the battery percentage (battery shape)
// and / or the hour of the day (square)
public static final int FMB_INV_FLASH_PCT=172;
public static final int FMB_INV_FLASH_SIZE_DP=173;
public static final int FMB_INV_FLASH_COLOR=174;
public static final int FMB_INV_FLASH_BORDER_DP=175;
public static final int FMB_INV_FLASH_COUNT=176;
public static final int FMB_INV_FLASH_GAP_MS=177;
public static final int FMB_INV_FLASH_HOUR=178;
// How many flashes each box gives (second group) after the hidden button has faded out completely; the first group
// (FMB_INV_FLASH_COUNT) is shown while the button is still there and fading out
public static final int FMB_INV_FLASH_AFTER=179;
// The dark background of the battery and hour boxes (color, and how see-through it is: 0 = none ... 100 = solid)
public static final int FMB_INV_FLASH_BG_COLOR=180;
public static final int FMB_INV_FLASH_BG_OPACITY=181;
// The text and border of the boxes can follow the ripples color of the moment (plugged in / unplugged); the flashes that
// show after the button has faded out have a color of their own, which can follow it too
public static final int FMB_INV_FLASH_FOLLOW=182;
public static final int FMB_INV_FLASH_AFTER_COLOR=183;
public static final int FMB_INV_FLASH_AFTER_FOLLOW=184;
// How many ms the first group of flashes begins before the hidden button starts to fade out. The default (1700 ms) is
// what 4 flashes with 250 ms between them need for the fade-out to end just as the first group ends; the range is half
// to double of that
public static final int FMB_INV_FLASH_LEAD_MS=185;
// How the hidden button is brought out of its hidden state: 0 = double tap (a tap only shows it for a moment), 1 = one tap
public static final int FMB_INV_RESTORE=186;
public static final int FMB_REMEMBER_HIDDEN=224;
// The colors of the flash boxes are set apart for the plugged in / unplugged state: the first group (G1, FMB_INV_FLASH_COLOR and
// FMB_INV_FLASH_FOLLOW are its plugged in color and follow box) and the second group (G2, after the fade-out, FMB_INV_FLASH_AFTER_COLOR and
// FMB_INV_FLASH_AFTER_FOLLOW are its plugged in ones). These are the unplugged ones; "follow" = use the ripples color of the moment
public static final int FMB_INV_FLASH_UNPLUG_COLOR=187;
public static final int FMB_INV_FLASH_UNPLUG_FOLLOW=188;
public static final int FMB_INV_FLASH_AFTER_UNPLUG_COLOR=189;
public static final int FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW=190;
// While the button is hidden (after the fade-out and all the flashes) a small marker (a 12 dp circle with a + in it) can show where it is;
// its border and + have this color, its inner fill and border thickness are the ones of the flash boxes
public static final int FMB_INV_MARK=191;
public static final int FMB_INV_MARK_COLOR=192;
// How see-through the whole marker is (10 = very faint ... 100 = solid)
public static final int FMB_INV_MARK_OPACITY=193;
// How many ms after the last animation (the fade-out or the last flash) the marker appears
public static final int FMB_INV_MARK_DELAY_MS=194;
// Notification line "Clipboard History: On." / "Clipboard History: Off." (after the Auto-Rotate Helper line), off by default
public static final int SHOW_CLIPBOARD_HISTORY=195;

// The marker's border and + color for the plugged in state is FMB_INV_MARK_COLOR; these are the unplugged one and two ids that are no longer used
// (the marker has no "follow the ripples color" boxes any more; the ids stay so the numbers of the other settings do not move)
public static final int FMB_INV_MARK_FOLLOW=196;
public static final int FMB_INV_MARK_UNPLUG_COLOR=197;
public static final int FMB_INV_MARK_UNPLUG_FOLLOW=198;

// Start-up permission reminder (5 seconds after start, a few times a week): on or off, default on
public static final int PERM_REMINDER_ENABLED=199;

// FMB invisible state: a volume button press (seen by the Touch & App Detector) makes the hidden button peek once, default off
public static final int FMB_INV_PEEK_VOLUME=200;

// No text inside the floating button (its label or initials); only the volume level (V66%) still shows. Default off
public static final int FMB_NO_LABEL=201;

// The look of the letters of the button label: 0 Normal, 1 Calligraphy, 2 Italics (the label is turned into small letters first)
public static final int FMB_LABEL_STYLE=202;

// ----- Last Activity history (records of the phone use, see ActivityRecorder) -----
// Whole feature on or off, default off
public static final int LA_ENABLED=203;
// Take a screenshot for the records (needs root), default on
public static final int LA_SCREENSHOT=204;
// Create a record when the person has not touched the phone for this many seconds, 0 = off
public static final int LA_INACTIVE_S=205;
// Create a record every this many seconds while the phone is in use without a pause, 0 = off
public static final int LA_ACTIVE_S=206;
// Records older than this many days are deleted
public static final int LA_KEEP_DAYS=207;
// Largest total size of the saved screenshots in MB; the oldest screenshots go first
public static final int LA_MAX_MB=208;
// Target size of one screenshot in KB and the lowest WEBP quality that is still used to reach it
public static final int LA_SHOT_MAX_KB=209;
public static final int LA_SHOT_MIN_QUALITY=210;
// Delete records or screenshots in the Last Activity viewer without the "Are you sure" question, default off (the question is asked)
public static final int LA_SKIP_DELETE_CONFIRM=211;
// How opaque the Last Activity window and its screenshot viewer are, in percent (50 to 100), default 100
public static final int LA_OPACITY=212;
// Size of a screenshot as a percent of the screen's width and height (10 to 100), default 40
public static final int LA_SHOT_SCALE=213;
// Create a record when an app has stayed in front for this many seconds after a switch, 0 = off (default)
public static final int LA_SWITCH_S=214;
// The last "inactive for" time that was not OFF (not on the settings page): the NOTIFICATION backup keeps using it while that setting is OFF
public static final int LA_INACTIVE_LAST_S=215;
// Hide the floating mute button (with its ripples) and the alternative Auto-Rotate Helper overlay while a screenshot is taken
public static final int LA_HIDE_OVERLAYS=216;
public static final int LA_LIMIT_VIDEO=225;
public static final int LA_UPDATE_LAST=226;

// Holding the button while the Expanded Menu is open still does the button's hold action
public static final int EM_BUTTON_HOLD=217;
// Holding the Copy Screen Text slice starts a 6 second countdown
public static final int EM_COPY_HOLD=218;

// Double tap on the Take Screenshot slice: screenshot without the FMB, which comes back invisible
public static final int EM_SHOT_DOUBLE=219;

// The alternative tile is drawn as an accessibility overlay while the Touch & App Detector is on
public static final int UNSET_ALT_ACCESSIBILITY=220;

// Accessibility window for the floating button and its menu, the Clipboard History overlay and the notification alerts
public static final int FMB_ACCESSIBILITY=221;
public static final int CLIP_ACCESSIBILITY=222;
public static final int ALERT_ACCESSIBILITY=223;

public static final int EM_SORT_RECENT=227;
private static final int COUNT=228;

public static int count(){
return COUNT;
}

// Types: b = boolean, i = whole number (limited), k = color (whole number, not limited),
//        f = decimal number (limited), s = text
private static final String[] KEY=new String[COUNT];
private static final char[] TYPE=new char[COUNT];
private static final Object[] DEFAULT=new Object[COUNT];
private static final float[] MIN=new float[COUNT];
private static final float[] MAX=new float[COUNT];

private static void def(int id,String key,char type,Object defaultValue,float min,float max){
KEY[id]=key;
TYPE[id]=type;
DEFAULT[id]=defaultValue;
MIN[id]=min;
MAX[id]=max;
}

static{

def(LOGGING_ENABLED,"logging_enabled",'b',Boolean.TRUE,0,0);
def(MAX_CURRENT_LOG_FILES,"max_current_log_files",'i',Integer.valueOf(3),1,10);
def(MAX_PREVIOUS_LOG_FILES,"max_previous_log_files",'i',Integer.valueOf(50),1,200);
def(UPTIME_SAVE_INTERVAL_S,"uptime_save_interval_s",'i',Integer.valueOf(60),10,300);

// The same vibrations the service always did: plugged in = one buzz, unplugged = two short buzzes
def(PLUGGED_VIB_ENABLED,"plugged_vib_enabled",'b',Boolean.TRUE,0,0);
def(PLUGGED_VIB_COUNT,"plugged_vib_count",'i',Integer.valueOf(1),1,5);
def(PLUGGED_VIB_INTENSITY,"plugged_vib_intensity",'i',Integer.valueOf(0),0,255);// 0 = device default
def(PLUGGED_VIB_DURATION_MS,"plugged_vib_duration_ms",'i',Integer.valueOf(120),10,3000);
def(PLUGGED_VIB_GAP_MS,"plugged_vib_gap_ms",'i',Integer.valueOf(80),0,3000);
def(PLUGGED_SOUND_ENABLED,"plugged_sound_enabled",'b',Boolean.TRUE,0,0);
def(PLUGGED_SOUND,"plugged_sound",'s',"Sound03.ogg",0,0);
def(PLUGGED_SOUND_DELAY_MS,"plugged_sound_delay_ms",'i',Integer.valueOf(500),0,5000);

def(UNPLUGGED_VIB_ENABLED,"unplugged_vib_enabled",'b',Boolean.TRUE,0,0);
def(UNPLUGGED_VIB_COUNT,"unplugged_vib_count",'i',Integer.valueOf(2),1,5);
def(UNPLUGGED_VIB_INTENSITY,"unplugged_vib_intensity",'i',Integer.valueOf(0),0,255);
def(UNPLUGGED_VIB_DURATION_MS,"unplugged_vib_duration_ms",'i',Integer.valueOf(80),10,3000);
def(UNPLUGGED_VIB_GAP_MS,"unplugged_vib_gap_ms",'i',Integer.valueOf(80),0,3000);
def(UNPLUGGED_SOUND_ENABLED,"unplugged_sound_enabled",'b',Boolean.TRUE,0,0);
def(UNPLUGGED_SOUND,"unplugged_sound",'s',"Sound04.ogg",0,0);
def(UNPLUGGED_SOUND_DELAY_MS,"unplugged_sound_delay_ms",'i',Integer.valueOf(2000),0,5000);
def(PLUGGED_SOUND_LOUDER,"plugged_sound_louder",'b',Boolean.TRUE,0,0);
def(UNPLUGGED_SOUND_LOUDER,"unplugged_sound_louder",'b',Boolean.TRUE,0,0);

// What TimeAnnouncerService always did
def(TA_CHANGE_VOLUME,"ta_change_volume",'b',Boolean.TRUE,0,0);
def(TA_REQUEST_FOCUS,"ta_request_focus",'b',Boolean.TRUE,0,0);
def(TA_LOWER_VOLUME_IF_HIGHER,"ta_lower_volume_if_higher",'b',Boolean.FALSE,0,0);
def(TA_SPEECH_RATE,"ta_speech_rate",'f',Float.valueOf(0.8f),0.1f,3.0f);
def(TA_PITCH,"ta_pitch",'f',Float.valueOf(1.0f),0.1f,2.0f);
def(TA_SPEECH_DELAY_MS,"ta_speech_delay_ms",'i',Integer.valueOf(1000),0,10000);
def(TA_RESTORE_DELAY_MS,"ta_restore_delay_ms",'i',Integer.valueOf(1000),0,10000);

def(SHOW_DAY_IN_STATUS_BAR,"show_day_in_status_bar",'b',Boolean.TRUE,0,0);
def(SHOW_DATE_TIME,"show_date_time",'b',Boolean.TRUE,0,0);
def(SHOW_UNPLUGGED,"show_unplugged",'b',Boolean.TRUE,0,0);
def(SHOW_CHARGER,"show_charger",'b',Boolean.TRUE,0,0);
def(SHOW_PLUGGED,"show_plugged",'b',Boolean.TRUE,0,0);
def(SHOW_AUTOROTATE,"show_autorotate",'b',Boolean.TRUE,0,0);
def(SHOW_UPTIME,"show_uptime",'b',Boolean.TRUE,0,0);
def(SHOW_LAST_ACTIVITY,"show_last_activity",'b',Boolean.FALSE,0,0);
def(SHOW_HISTORY_TOOL,"show_history_tool",'b',Boolean.TRUE,0,0);
def(SHOW_CLIPBOARD_HISTORY,"show_clipboard_history",'b',Boolean.FALSE,0,0);

// The defaults come from the constants at the top of CustomToast
def(TOAST_OPACITY,"toast_opacity",'i',Integer.valueOf(CustomToast.BACKGROUND_OPACITY_PERCENT),0,100);
def(TOAST_BG_COLOR,"toast_bg_color",'k',Integer.valueOf(0xFF000000|CustomToast.BACKGROUND_COLOR_RGB),0,0);
def(TOAST_TEXT_COLOR,"toast_text_color",'k',Integer.valueOf(CustomToast.TEXT_COLOR),0,0);
def(TOAST_ENABLED,"toast_enabled",'b',Boolean.TRUE,0,0);
def(PLUGGED_SOUND_VOLUME,"plugged_sound_volume",'i',Integer.valueOf(90),10,90);
def(UNPLUGGED_SOUND_VOLUME,"unplugged_sound_volume",'i',Integer.valueOf(80),10,90);
def(REPEAT_UNPLUGGED_ALERT,"repeat_unplugged_alert",'b',Boolean.FALSE,0,0);
def(AUTOROTATE_TOASTS_ENABLED,"autorotate_toasts_enabled",'b',Boolean.FALSE,0,0);
def(HEADER_ICON_ANIMATION_ENABLED,"header_icon_animation_enabled",'b',Boolean.TRUE,0,0);
def(BATTERY_ICON_ANIMATION_ENABLED,"battery_icon_animation_enabled",'b',Boolean.TRUE,0,0);
def(MEMORY_ICON_ANIMATION_ENABLED,"memory_icon_animation_enabled",'b',Boolean.TRUE,0,0);
def(TOAST_TEXT_OPACITY,"toast_text_opacity",'i',Integer.valueOf(80),0,100);
def(TOAST_TEXT_SIZE_SP,"toast_text_size_sp",'i',Integer.valueOf(Math.round(CustomToast.TEXT_SIZE_SP)),8,40);
def(TOAST_CORNER_DP,"toast_corner_dp",'i',Integer.valueOf(CustomToast.CORNER_RADIUS_DP),0,40);
def(TOAST_PAD_H_DP,"toast_pad_h_dp",'i',Integer.valueOf(CustomToast.PADDING_HORIZONTAL_DP),0,48);
def(TOAST_PAD_V_DP,"toast_pad_v_dp",'i',Integer.valueOf(CustomToast.PADDING_VERTICAL_DP),0,48);
def(TOAST_MAX_WIDTH_PERCENT,"toast_max_width_percent",'i',Integer.valueOf(Math.round(CustomToast.MAX_WIDTH_PERCENT*100f)),30,100);
def(TOAST_POSITION,"toast_position",'i',Integer.valueOf(CustomToast.DEFAULT_POSITION.ordinal()),0,2);// 0 top, 1 middle, 2 bottom
def(TOAST_DURATION_MS,"toast_duration_ms",'i',Integer.valueOf((int)CustomToast.DEFAULT_DURATION_MS),300,10000);
def(TOAST_OFFSET_DP,"toast_offset_dp",'i',Integer.valueOf(CustomToast.TOP_BOTTOM_OFFSET_DP),0,400);
def(TOAST_FADE,"toast_fade",'b',Boolean.valueOf(CustomToast.FADE_ENABLED),0,0);
def(TOAST_FADE_MS,"toast_fade_ms",'i',Integer.valueOf((int)CustomToast.FADE_DURATION_MS),50,1000);

// Floating Multi-action Button: normal = white text on cyan, muted = everything raspberry pink
def(FMB_NORMAL_TEXT_COLOR,"fmb_normal_text_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_NORMAL_BORDER_COLOR,"fmb_normal_border_color",'k',Integer.valueOf(0xFF00E5FF),0,0);
def(FMB_NORMAL_FILL_COLOR,"fmb_normal_fill_color",'k',Integer.valueOf(0xFF00E5FF),0,0);
def(FMB_MUTED_TEXT_COLOR,"fmb_muted_text_color",'k',Integer.valueOf(0xFFFF64DC),0,0);
def(FMB_MUTED_BORDER_COLOR,"fmb_muted_border_color",'k',Integer.valueOf(0xFFF01C9C),0,0);
def(FMB_MUTED_FILL_COLOR,"fmb_muted_fill_color",'k',Integer.valueOf(0xFFF01C9C),0,0);
def(FMB_FILL_OPACITY,"fmb_fill_opacity",'i',Integer.valueOf(45),0,100);
def(FMB_HOLD_MS,"fmb_hold_ms",'i',Integer.valueOf(1250),500,3000);
// Sizes in dp: 32 dp is the smallest button, 96 dp is still a sensible overlay
def(FMB_BUTTON_SIZE_DP,"fmb_button_size_dp",'i',Integer.valueOf(48),32,96);
def(FMB_TEXT_SIZE_DP,"fmb_text_size_dp",'i',Integer.valueOf(10),5,28);

def(SHOW_TIME_ANNOUNCER,"show_time_announcer",'b',Boolean.TRUE,0,0);

// Limit the volume of the app's sounds while the phone is in use (off by default)
def(PHONE_USE_LIMIT_ENABLED,"phone_use_limit_enabled",'b',Boolean.TRUE,0,0);
def(PHONE_USE_ANNOUNCER_PCT,"phone_use_announcer_pct",'i',Integer.valueOf(40),10,100);
def(PHONE_USE_PLUGGED_PCT,"phone_use_plugged_pct",'i',Integer.valueOf(80),10,100);
def(PHONE_USE_UNPLUGGED_PCT,"phone_use_unplugged_pct",'i',Integer.valueOf(30),10,100);
// Seconds without touching the phone before it counts as not in use
def(PHONE_USE_IDLE_S,"phone_use_idle_s",'i',Integer.valueOf(40),10,900);

// Floating Multi-action Button tap and hold actions
def(FMB_TAP_ACTION,"fmb_tap_action",'i',Integer.valueOf(FMB_TAP_EXPANDED),0,13);
def(FMB_HOLD_ACTION,"fmb_hold_action",'i',Integer.valueOf(FMB_TAP_INVISIBLE),0,15);
def(FMB_DOUBLE_TAP_ACTION,"fmb_double_tap_action",'i',Integer.valueOf(FMB_TAP_NONE),0,15);
def(FMB_TRIPLE_TAP_ACTION,"fmb_triple_tap_action",'i',Integer.valueOf(FMB_TAP_NONE),0,15);
def(FMB_TAP_WAIT_MS,"fmb_tap_wait_ms",'i',Integer.valueOf(600),200,1000);
def(FMB_STEP_TOAST,"fmb_step_toast",'b',Boolean.FALSE,0,0);
def(SHOW_BATTERY_TEMP,"show_battery_temp",'b',Boolean.TRUE,0,0);
def(FMB_VOLUME_STEP,"fmb_volume_step",'i',Integer.valueOf(5),1,25);
def(FMB_ACTIONS_V3,"fmb_actions_v3",'b',Boolean.TRUE,0,0);
def(EM_ICON_COLOR,"em_icon_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(EM_BG_COLOR,"em_bg_color",'k',Integer.valueOf(0xFF00D0E8),0,0);
def(EM_BG_OPACITY,"em_bg_opacity",'i',Integer.valueOf(80),20,100);
def(EM_SLICES,"em_slices",'i',Integer.valueOf(4094),0,32767);
def(EM_PRESSED_ICON_COLOR,"em_pressed_icon_color",'k',Integer.valueOf(0xFFFF0000),0,0);
def(EM_HAPTIC,"em_haptic",'b',Boolean.TRUE,0,0);
def(FMB_VOLUME_STEP_X100,"fmb_volume_step_x100",'i',Integer.valueOf(50),1,2500);
def(FMB_VOLUME_TEXT_COLOR,"fmb_volume_text_color",'k',Integer.valueOf(0xFFFFFF00),0,0);
def(FMB_VOLUME_FILL_COLOR,"fmb_volume_fill_color",'k',Integer.valueOf(0xFF000000),0,0);
def(FMB_VOLUME_TEXT_SIZE_DP,"fmb_volume_text_size_dp",'i',Integer.valueOf(10),5,28);
def(EM_MUTED_ICON_COLOR,"em_muted_icon_color",'k',Integer.valueOf(0xFFFF6E6E),0,0);
def(FMB_RIPPLE_COLOR,"fmb_ripple_color",'k',Integer.valueOf(0xFF00E5FF),0,0);
def(FMB_RIPPLE_SPEED,"fmb_ripple_speed",'i',Integer.valueOf(100),25,300);
def(FMB_INV_RIPPLE_COLOR,"fmb_inv_ripple_color",'k',Integer.valueOf(0xFFFF64DC),0,0);
def(FMB_INV_BORDER_COLOR,"fmb_inv_border_color",'k',Integer.valueOf(0xFFFF64DC),0,0);
def(FMB_INV_SIZE_DP,"fmb_inv_size_dp",'i',Integer.valueOf(32),32,96);
def(FMB_INV_SPEED,"fmb_inv_speed",'i',Integer.valueOf(130),25,300);
def(FMB_INV_PREVIEW_MS,"fmb_inv_preview_ms",'i',Integer.valueOf(1500),500,3000);
def(FMB_INV_REMIND,"fmb_inv_remind",'b',Boolean.TRUE,0,0);
def(FMB_INV_RESTORE,"fmb_inv_restore",'i',Integer.valueOf(0),0,1);
def(FMB_REMEMBER_HIDDEN,"fmb_remember_hidden",'b',Boolean.TRUE,0,0);
def(FMB_INV_RIPPLE_UNPLUG,"fmb_inv_ripple_unplug",'b',Boolean.TRUE,0,0);
def(FMB_INV_RIPPLE_UNPLUG_COLOR,"fmb_inv_ripple_unplug_color",'k',Integer.valueOf(0xFFFF2E2E),0,0);
def(FMB_INV_BORDER_UNPLUG_COLOR,"fmb_inv_border_unplug_color",'k',Integer.valueOf(0xFFFF2E2E),0,0);
def(FMB_INV_FLASH_PCT,"fmb_inv_flash_pct",'b',Boolean.TRUE,0,0);
def(FMB_INV_FLASH_SIZE_DP,"fmb_inv_flash_size_dp",'i',Integer.valueOf(14),12,32);
def(FMB_INV_FLASH_COLOR,"fmb_inv_flash_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_INV_FLASH_BORDER_DP,"fmb_inv_flash_border_dp",'i',Integer.valueOf(1),1,3);
def(FMB_INV_FLASH_COUNT,"fmb_inv_flash_count",'i',Integer.valueOf(4),1,10);
def(FMB_INV_FLASH_GAP_MS,"fmb_inv_flash_gap_ms",'i',Integer.valueOf(250),50,2000);
def(FMB_INV_FLASH_HOUR,"fmb_inv_flash_hour",'b',Boolean.FALSE,0,0);
def(FMB_INV_FLASH_AFTER,"fmb_inv_flash_after",'i',Integer.valueOf(4),0,10);
def(FMB_INV_FLASH_BG_COLOR,"fmb_inv_flash_bg_color",'k',Integer.valueOf(0xFF000000),0,0);
def(FMB_INV_FLASH_BG_OPACITY,"fmb_inv_flash_bg_opacity",'i',Integer.valueOf(50),0,100);
def(FMB_INV_FLASH_FOLLOW,"fmb_inv_flash_follow",'b',Boolean.FALSE,0,0);
def(FMB_INV_FLASH_AFTER_COLOR,"fmb_inv_flash_after_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_INV_FLASH_AFTER_FOLLOW,"fmb_inv_flash_after_follow",'b',Boolean.FALSE,0,0);
def(FMB_INV_FLASH_LEAD_MS,"fmb_inv_flash_lead_ms",'i',Integer.valueOf(1700),850,3400);
def(FMB_INV_FLASH_UNPLUG_COLOR,"fmb_inv_flash_unplug_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_INV_FLASH_UNPLUG_FOLLOW,"fmb_inv_flash_unplug_follow",'b',Boolean.FALSE,0,0);
def(FMB_INV_FLASH_AFTER_UNPLUG_COLOR,"fmb_inv_flash_after_unplug_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_INV_FLASH_AFTER_UNPLUG_FOLLOW,"fmb_inv_flash_after_unplug_follow",'b',Boolean.FALSE,0,0);
def(FMB_INV_MARK,"fmb_inv_mark",'b',Boolean.FALSE,0,0);
def(FMB_INV_MARK_COLOR,"fmb_inv_mark_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_INV_MARK_OPACITY,"fmb_inv_mark_opacity",'i',Integer.valueOf(40),10,100);
def(FMB_INV_MARK_DELAY_MS,"fmb_inv_mark_delay_ms",'i',Integer.valueOf(1000),500,3000);
def(FMB_INV_MARK_FOLLOW,"fmb_inv_mark_follow",'b',Boolean.FALSE,0,0);
def(FMB_INV_MARK_UNPLUG_COLOR,"fmb_inv_mark_unplug_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(FMB_INV_MARK_UNPLUG_FOLLOW,"fmb_inv_mark_unplug_follow",'b',Boolean.FALSE,0,0);
def(FMB_INV_PEEK_MS,"fmb_inv_peek_ms",'i',Integer.valueOf(8000),3000,30000);
def(FMB_ACTIONS_V4,"fmb_actions_v4",'b',Boolean.TRUE,0,0);
def(FMB_ACTIONS_V2,"fmb_actions_v2",'b',Boolean.TRUE,0,0);
def(FMB_LABEL,"fmb_label",'s',"FMB",0,0);
def(FMB_LABEL_CUSTOM,"fmb_label_custom",'b',Boolean.FALSE,0,0);
def(FMB_LABEL_STYLE,"fmb_label_style",'i',Integer.valueOf(0),0,2);

// Remember Last Page / Remember Page Position
def(REMEMBER_PAGE_ENABLED,"remember_page_enabled",'b',Boolean.TRUE,0,0);
def(REMEMBER_PAGE_DELAY_MS,"remember_page_delay_ms",'i',Integer.valueOf(250),0,10000);
def(REMEMBER_POSITION_ENABLED,"remember_position_enabled",'b',Boolean.TRUE,0,0);
def(REPEAT_FINGERPRINT_STOP,"repeat_fingerprint_stop",'b',Boolean.TRUE,0,0);
def(REPEAT_TIMES,"repeat_times",'i',Integer.valueOf(30),0,100);
def(AUTO_ACTIVATE_S,"auto_activate_s",'i',Integer.valueOf(0),0,7200);

// Keep text size independent of Android font size (on by default);
// baseline = width of the screen the app was made on: the Tecno CK8n (Camon 20 Pro 5G), 1080 px wide at density 3.0 = 360 dp
def(UI_FIXED_TEXT_ENABLED,"ui_fixed_text_enabled",'b',Boolean.TRUE,0,0);
def(UI_BASE_WIDTH_DP,"ui_base_width_dp",'i',Integer.valueOf(360),240,900);

// How long after the app starts the Auto-Rotate Tool app list is loaded in the background
def(APPLIST_LOAD_DELAY_MS,"applist_load_delay_ms",'i',Integer.valueOf(2000),2000,6000);

// Load the app list on demand (on by default) and the overlay for apps that are NOT SET (off by default)
def(APPLIST_ON_DEMAND,"applist_on_demand",'b',Boolean.TRUE,0,0);
def(UNSET_HELPER_ENABLED,"unset_helper_enabled",'b',Boolean.FALSE,0,0);
def(UNSET_TEXT_COLOR,"unset_text_color",'k',Integer.valueOf(0xFFFFC800),0,0);
def(UNSET_BORDER_COLOR,"unset_border_color",'k',Integer.valueOf(0xFFFFC800),0,0);
def(UNSET_BG_COLOR,"unset_bg_color",'k',Integer.valueOf(0xFF101820),0,0);
def(UNSET_BG_OPACITY,"unset_bg_opacity",'i',Integer.valueOf(60),0,100);
def(UNSET_POSITION,"unset_position",'i',Integer.valueOf(2),0,2);
def(UNSET_OVERALL_OPACITY,"unset_overall_opacity",'i',Integer.valueOf(80),20,100);
def(SHOW_BYPASS_CHARGING,"show_bypass_charging",'b',Boolean.FALSE,0,0);
def(UNSET_ALT_ENABLED,"unset_alt_enabled",'b',Boolean.TRUE,0,0);
def(UNSET_ALT_POSITION,"unset_alt_position",'i',Integer.valueOf(8),0,9);
def(UNSET_ALT_BG_OFF_COLOR,"unset_alt_bg_off_color",'k',Integer.valueOf(0xFF3C4043),0,0);
def(UNSET_ALT_BG_ON_COLOR,"unset_alt_bg_on_color",'k',Integer.valueOf(0xFF0A6AFF),0,0);
def(UNSET_ALT_ICON_OFF_COLOR,"unset_alt_icon_off_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(UNSET_ALT_ICON_ON_COLOR,"unset_alt_icon_on_color",'k',Integer.valueOf(0xFFFFFFFF),0,0);
def(UNSET_ALT_BG_OPACITY,"unset_alt_bg_opacity",'i',Integer.valueOf(60),1,100);
def(UNSET_ALT_ICON_OPACITY,"unset_alt_icon_opacity",'i',Integer.valueOf(100),1,100);
def(UNSET_ALT_OVERALL_OPACITY,"unset_alt_overall_opacity",'i',Integer.valueOf(100),1,100);
def(UNSET_TEXT_OPACITY,"unset_text_opacity",'i',Integer.valueOf(100),1,100);
def(UNSET_ICON_OPACITY,"unset_icon_opacity",'i',Integer.valueOf(100),1,100);
def(EM_SHOT_TIMER_S,"em_shot_timer_s",'i',Integer.valueOf(0),0,600);
def(EM_SHOT_STAY_OPEN,"em_shot_stay_open",'b',Boolean.TRUE,0,0);
def(EM_SHOT_HOLD,"em_shot_hold",'b',Boolean.TRUE,0,0);
def(EM_SHOT_DOUBLE,"em_shot_double",'b',Boolean.TRUE,0,0);
def(FMB_ACCESSIBILITY,"fmb_accessibility",'b',Boolean.TRUE,0,0);
def(CLIP_ACCESSIBILITY,"clip_accessibility",'b',Boolean.TRUE,0,0);
def(ALERT_ACCESSIBILITY,"alert_accessibility",'b',Boolean.TRUE,0,0);
def(UNSET_ALT_SNAP,"unset_alt_snap",'b',Boolean.TRUE,0,0);
def(UNSET_ALT_ACCESSIBILITY,"unset_alt_accessibility",'b',Boolean.TRUE,0,0);
def(UNSET_ALT_SNAP_DP,"unset_alt_snap_dp",'i',Integer.valueOf(40),10,120);
def(UNSET_ALT_ALWAYS_ROTATE,"unset_alt_always_rotate",'b',Boolean.FALSE,0,0);
def(UNSET_ALT_FORCE_ORIENT,"unset_alt_force_orient",'b',Boolean.FALSE,0,0);
def(EM_MUTE_SHOW_UI,"em_mute_show_ui",'b',Boolean.TRUE,0,0);
def(VOL_SHOW_UI,"vol_show_ui",'b',Boolean.TRUE,0,0);
def(PERM_REMINDER_ENABLED,"perm_reminder_enabled",'b',Boolean.TRUE,0,0);
def(FMB_INV_PEEK_VOLUME,"fmb_inv_peek_volume",'b',Boolean.FALSE,0,0);
def(FMB_NO_LABEL,"fmb_no_label",'b',Boolean.FALSE,0,0);
def(CHECK_MODIFIED_ENABLED,"check_modified_enabled",'b',Boolean.TRUE,0,0);
def(CHECK_MODIFIED_DELAY_MS,"check_modified_delay_ms",'i',Integer.valueOf(250),0,10000);
def(CHECK_MODIFIED_OK_CLOSE_MS,"check_modified_ok_close_ms",'i',Integer.valueOf(2500),0,15000);
def(CHECK_MODIFIED_ERR_CLOSE_MS,"check_modified_err_close_ms",'i',Integer.valueOf(4500),0,15000);
def(TILE_SAVE,"tile_save",'b',Boolean.TRUE,0,0);
def(TILE_LONG_CLEAR,"tile_long_clear",'b',Boolean.TRUE,0,0);
def(UNSET_ALT_BLUR,"unset_alt_blur",'i',Integer.valueOf(30),0,100);
def(UNSET_ALT_SIZE_DP,"unset_alt_size_dp",'i',Integer.valueOf(48),32,96);
def(UNSET_ALT_SHOW_MS,"unset_alt_show_ms",'i',Integer.valueOf(2500),1000,15000);
def(UNSET_ALT_AFTER_TAP_MS,"unset_alt_after_tap_ms",'i',Integer.valueOf(2500),1000,15000);
def(UNSET_ALT_ON_ROTATE,"unset_alt_on_rotate",'b',Boolean.TRUE,0,0);
def(UNSET_ALT_SHAPE,"unset_alt_shape",'i',Integer.valueOf(0),0,1);
def(FMB_SCREENSHOT_QUALITY,"fmb_screenshot_quality",'i',Integer.valueOf(90),30,100);
def(FMB_SCREENSHOT_WEBP,"fmb_screenshot_webp",'b',Boolean.FALSE,0,0);
def(FMB_GPS_MAX_AGE_MIN,"fmb_gps_max_age_min",'i',Integer.valueOf(30),1,20160);
def(FMB_ROOT_EXIF,"fmb_root_exif",'b',Boolean.TRUE,0,0);
def(FMB_SCREENSHOT_RESIZE_X100,"fmb_screenshot_resize_x100",'i',Integer.valueOf(10000),1000,10000);
def(UNSET_DURATION_MS,"unset_duration_ms",'i',Integer.valueOf(3000),1000,15000);

// Repeat Unplugged Alert extras (intensity 0 = device default, 255 = maximum)
def(REPEAT_VIBRATE_ENABLED,"repeat_vibrate_enabled",'b',Boolean.TRUE,0,0);
def(REPEAT_DELAY_MS,"repeat_delay_ms",'i',Integer.valueOf(250),0,5000);
def(REPEAT_VIB_DURATION_MS,"repeat_vib_duration_ms",'i',Integer.valueOf(1500),500,2500);
def(REPEAT_VIB_INTENSITY,"repeat_vib_intensity",'i',Integer.valueOf(0),0,255);

// Last Activity history
def(LA_ENABLED,"la_enabled",'b',Boolean.FALSE,0,0);
def(LA_SCREENSHOT,"la_screenshot",'b',Boolean.TRUE,0,0);
def(LA_INACTIVE_S,"la_inactive_s",'i',Integer.valueOf(180),0,3600);
def(LA_ACTIVE_S,"la_active_s",'i',Integer.valueOf(600),0,3600);
def(LA_KEEP_DAYS,"la_keep_days",'i',Integer.valueOf(14),1,365);
def(LA_MAX_MB,"la_max_mb",'i',Integer.valueOf(80),10,2000);
def(LA_SHOT_MAX_KB,"la_shot_max_kb",'i',Integer.valueOf(50),10,3000);
def(LA_SHOT_MIN_QUALITY,"la_shot_min_quality",'i',Integer.valueOf(40),10,95);
def(LA_SKIP_DELETE_CONFIRM,"la_skip_delete_confirm",'b',Boolean.FALSE,0,0);
def(LA_OPACITY,"la_opacity",'i',Integer.valueOf(100),50,100);
def(LA_SHOT_SCALE,"la_shot_scale",'i',Integer.valueOf(40),10,100);
def(LA_SWITCH_S,"la_switch_s",'i',Integer.valueOf(0),0,5400);
def(LA_INACTIVE_LAST_S,"la_inactive_last_s",'i',Integer.valueOf(180),5,3600);
def(LA_LIMIT_VIDEO,"la_limit_video",'b',Boolean.FALSE,0,0);
def(LA_UPDATE_LAST,"la_update_last",'b',Boolean.FALSE,0,0);
def(EM_SORT_RECENT,"em_sort_recent",'b',Boolean.FALSE,0,0);
def(LA_HIDE_OVERLAYS,"la_hide_overlays",'b',Boolean.TRUE,0,0);
def(EM_BUTTON_HOLD,"em_button_hold",'b',Boolean.TRUE,0,0);
def(EM_COPY_HOLD,"em_copy_hold",'b',Boolean.FALSE,0,0);
}

/** Every setting of the page in one object (the Extra App Settings page edits a copy of it). */
public static final class Values{

private final Object[] v=new Object[COUNT];

public Values(){
System.arraycopy(DEFAULT,0,v,0,COUNT);
}

public Values copy(){
Values c=new Values();
System.arraycopy(v,0,c.v,0,COUNT);
return c;
}

public boolean sameValue(Values o,int id){
return o!=null&&v[id].equals(o.v[id]);
}

public void copyValue(Values o,int id){
v[id]=o.v[id];
}

public boolean sameAs(Values o){
if(o==null){
return false;
}

for(int i=0;i<COUNT;i++){
if(!v[i].equals(o.v[i])){
return false;
}
}

return true;
}

public boolean getBool(int id){
return ((Boolean)v[id]).booleanValue();
}

public int getInt(int id){
return ((Integer)v[id]).intValue();
}

public float getFloat(int id){
return ((Float)v[id]).floatValue();
}

public String getString(int id){
return (String)v[id];
}

public void setBool(int id,boolean value){
v[id]=Boolean.valueOf(value);
}

public void setInt(int id,int value){
if(TYPE[id]=='i'){
value=Math.max((int)MIN[id],Math.min((int)MAX[id],value));
}

v[id]=Integer.valueOf(value);
}

public void setFloat(int id,float value){
v[id]=Float.valueOf(Math.max(MIN[id],Math.min(MAX[id],value)));
}

public void setString(int id,String value){
v[id]=value==null?"":value;
}
}

private static final Object LOCK=new Object();

// Code that must react as soon as settings are saved (for example the Repeat Unplugged Alert)
private static final java.util.concurrent.CopyOnWriteArrayList<Runnable> LISTENERS=
new java.util.concurrent.CopyOnWriteArrayList<Runnable>();
private static Handler listenerHandler=null;

/** The listener runs on the main thread after every saveValues(). */
public static void addOnChangedListener(Runnable listener){
if(listener!=null&&!LISTENERS.contains(listener)){
LISTENERS.add(listener);
}
}

public static void removeOnChangedListener(Runnable listener){
LISTENERS.remove(listener);
}

private static void notifyChanged(){
if(LISTENERS.isEmpty()){
return;
}

synchronized(LOCK){
if(listenerHandler==null){
listenerHandler=new Handler(Looper.getMainLooper());
}
}

listenerHandler.post(new Runnable(){
@Override
public void run(){
for(Runnable listener:LISTENERS){
try{
listener.run();
}catch(Exception ignored){}
}
}
});
}

private static Context appContext;
private static boolean loaded=false;

private static volatile Values current=new Values();

private ExtraSettings(){}

// ----- Limits of a setting -----

public static int minInt(int id){
return (int)MIN[id];
}

public static int maxInt(int id){
return (int)MAX[id];
}

public static float minFloat(int id){
return MIN[id];
}

public static float maxFloat(int id){
return MAX[id];
}

// ----- Loading -----

/** Loads the saved values. Safe to call many times; only the first call does the work. */
public static void init(Context context){
if(context==null){
return;
}

synchronized(LOCK){
if(loaded){
return;
}

appContext=context.getApplicationContext()!=null
?context.getApplicationContext()
:context;

try{
current=loadFrom(prefs());
}catch(Exception ignored){}

loaded=true;
}
}

/**
 * Reads the settings from storage again (after an import replaced the file). Until the app restarts, whatever saves the
 * settings then writes the imported values and not the ones that were in memory before.
 */
public static void reloadFromStorage(){
synchronized(LOCK){
if(!loaded||appContext==null){
return;
}

try{
current=loadFrom(prefs());
}catch(Exception ignored){}
}
}

private static SharedPreferences prefs(){
return appContext.getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
}

private static void convertOldFmbAction(SharedPreferences p,Values values,int id){
try{
if(!p.contains(KEY[id])){
return;
}

int old=p.getInt(KEY[id],0);
int converted=old;

if(old==0){
converted=FMB_TAP_MUTE;
}else if(old==1){
converted=FMB_TAP_HIDE;
}else if(old==2){
converted=FMB_TAP_NONE;
}

values.setInt(id,converted);
}catch(Exception ignored){
}
}

private static Values loadFrom(SharedPreferences p){
Values values=new Values();

for(int id=0;id<COUNT;id++){
try{
switch(TYPE[id]){
case 'b':
values.setBool(id,p.getBoolean(KEY[id],((Boolean)DEFAULT[id]).booleanValue()));
break;
case 'i':
case 'k':
values.setInt(id,p.getInt(KEY[id],((Integer)DEFAULT[id]).intValue()));
break;
case 'f':
values.setFloat(id,p.getFloat(KEY[id],((Float)DEFAULT[id]).floatValue()));
break;
default:
values.setString(id,p.getString(KEY[id],(String)DEFAULT[id]));
break;
}
}catch(Exception ignored){
// A wrong type in the file: the default stays
}
}

// Hold and double tap used an older action order (0 Mute, 1 Hide, 2 None, 3-5 screenshots):
// a file from before the shared list is converted once (the flag is saved with the next save)
if(!p.contains(KEY[FMB_ACTIONS_V2])){
convertOldFmbAction(p,values,FMB_HOLD_ACTION);
convertOldFmbAction(p,values,FMB_DOUBLE_TAP_ACTION);
}

// Next / Previous Action used to be 10 / 11; Volume Up, Volume Down and Expanded Menu took those places
if(!p.contains(KEY[FMB_ACTIONS_V3])){
int[] moved=new int[]{FMB_HOLD_ACTION,FMB_DOUBLE_TAP_ACTION,FMB_TRIPLE_TAP_ACTION};

for(int k=0;k<moved.length;k++){
try{
if(p.contains(KEY[moved[k]])){
int old=p.getInt(KEY[moved[k]],-1);

if(old==10){
values.setInt(moved[k],FMB_TAP_NEXT);
}else if(old==11){
values.setInt(moved[k],FMB_TAP_PREV);
}
}
}catch(Exception ignored){
}
}
}

// Make FMB Invisible took 13: Next / Previous Action moved to 14 / 15
if(!p.contains(KEY[FMB_ACTIONS_V4])){
int[] shifted=new int[]{FMB_HOLD_ACTION,FMB_DOUBLE_TAP_ACTION,FMB_TRIPLE_TAP_ACTION};

for(int k=0;k<shifted.length;k++){
try{
if(p.contains(KEY[shifted[k]])){
int old=p.getInt(KEY[shifted[k]],-1);

if(old==13){
values.setInt(shifted[k],FMB_TAP_NEXT);
}else if(old==14){
values.setInt(shifted[k],FMB_TAP_PREV);
}
}
}catch(Exception ignored){
}
}
}

// Before the two checkboxes were split, "Remember Last Page & Position" remembered both
if(!p.contains(KEY[REMEMBER_POSITION_ENABLED])&&p.getBoolean(KEY[REMEMBER_PAGE_ENABLED],false)){
values.setBool(REMEMBER_POSITION_ENABLED,true);
}

return values;
}

// ----- Reading (what the rest of the app uses) -----

public static boolean getBool(int id){
return current.getBool(id);
}

public static int getInt(int id){
return current.getInt(id);
}

public static float getFloat(int id){
return current.getFloat(id);
}

public static String getString(int id){
return current.getString(id);
}

public static boolean isLoggingEnabled(){
return current.getBool(LOGGING_ENABLED);
}

public static int getMaxCurrentLogFiles(){
return current.getInt(MAX_CURRENT_LOG_FILES);
}

public static int getMaxPreviousLogFiles(){
return current.getInt(MAX_PREVIOUS_LOG_FILES);
}

public static int getUptimeSaveIntervalSeconds(){
return current.getInt(UPTIME_SAVE_INTERVAL_S);
}

public static long getUptimeSaveIntervalMs(){
return current.getInt(UPTIME_SAVE_INTERVAL_S)*1000L;
}

/** The values that are saved right now (a copy the page can edit). */
public static Values getValues(){
return current.copy();
}

/** The factory defaults. */
public static Values getDefaults(){
return new Values();
}

// ----- Writing: the only place settings are saved -----

// True while the Tap action is None because Next / Previous Action stepped onto it: the button then shows "..."
// instead of the initials of another action. Any normal save (the settings page) clears it.
private static volatile boolean stepNone=false;

public static boolean isStepNone(){
return stepNone;
}

public static void setStepNone(boolean value){
stepNone=value;
}

public static void saveValues(Values values){
if(values==null){
return;
}

stepNone=false;

synchronized(LOCK){
Values checked=values.copy();

// Passing every value through its setter keeps it inside its limits
for(int id=0;id<COUNT;id++){
switch(TYPE[id]){
case 'b':
checked.setBool(id,values.getBool(id));
break;
case 'i':
case 'k':
checked.setInt(id,values.getInt(id));
break;
case 'f':
checked.setFloat(id,values.getFloat(id));
break;
default:
checked.setString(id,values.getString(id));
break;
}
}

current=checked;

if(appContext==null){
notifyChanged();
return;
}

try{
SharedPreferences.Editor e=prefs().edit();

for(int id=0;id<COUNT;id++){
switch(TYPE[id]){
case 'b':
e.putBoolean(KEY[id],checked.getBool(id));
break;
case 'i':
case 'k':
e.putInt(KEY[id],checked.getInt(id));
break;
case 'f':
e.putFloat(KEY[id],checked.getFloat(id));
break;
default:
e.putString(KEY[id],checked.getString(id));
break;
}
}

e.apply();
}catch(Exception ignored){}
}

notifyChanged();
}

}
