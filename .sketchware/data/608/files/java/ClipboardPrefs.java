package com.mifamiliaz.nbw3;

import android.content.Context;
import android.content.SharedPreferences;

/** Preferences of the Clipboard History feature (separate file, so nbw3_prefs and the other tools are not touched). */
public class ClipboardPrefs{

public static final String PREFS_NAME="clipboard_history_prefs";

public static final String SERVICE_ENABLED="service_enabled";
public static final String MAX_HISTORY="max_history";
public static final String DEFAULT_FOLDER_ID="default_folder_id";
public static final String DUP_MODE="dup_mode";                 // 0 = skip and move the old entry to the top, 1 = keep duplicates
public static final String MIN_LENGTH="min_length";
public static final String MAX_LENGTH="max_length";
public static final String IGNORE_OWN="ignore_own";
public static final String CAPTURE_ON_OPEN="capture_on_open";
public static final String IGNORE_SENSITIVE="ignore_sensitive";
public static final String HIDE_PREVIEWS="hide_previews";
public static final String REQUIRE_UNLOCK="require_unlock";   // SECURITY: ask for the screen lock before the page opens (default off)
public static final String CLEANUP_DAYS="cleanup_days";         // 0 = off
public static final String TRASH_DAYS="trash_days";
public static final String PINNED_FIRST="pinned_first";
public static final String PROTECT_ORGANIZED="protect_organized";
public static final String PREVIEW_LINES="preview_lines";
public static final String PAGE_SIZE="page_size";               // entries per page in the list (1 - 100), default 5
public static final String FAB_OPACITY="fab_opacity";           // the round green add (pencil) button: how solid it is, 10 - 100 %, default 70
public static final String PAGER_OPACITY="pager_opacity";       // the "Page 1 of 10" bar, 10 - 100 %, default 90
public static final String NAV_OPACITY="nav_opacity";           // the Trash / Pastes / Search bar, 10 - 100 %, default 90
public static final String SHOW_DATE="show_date";
public static final String SORT_MODE="sort_mode";              // 0 newest, 1 oldest, 2 alphabetical
public static final String READER_ENABLED="reader_enabled";   // Clipboard Reader accessibility helper (default on; it only works once turned on in Accessibility)
public static final String ROOT_READ="root_read";   // read copies through root when possible (no screen flash); default on
public static final String ROOT_STATE="root_state";            // 0 not checked, 1 verified, 2 no root, 3 denied / failed
public static final String ROOT_DETAIL="root_detail";
public static final String LAST_HASH="last_capture_hash";

// Clipboard overlay (floating window over other apps)
public static final String OVERLAY_ENABLED="overlay_enabled";    // default off
public static final String OVERLAY_FONT="overlay_font";          // 0 auto, 1 two steps smaller, 2 one step smaller, 3 one bigger, 4 two bigger
public static final String OVERLAY_FG="overlay_fg";              // text color, RGB
public static final String OVERLAY_FG_ALPHA="overlay_fg_alpha";  // percent
public static final String OVERLAY_BG="overlay_bg";              // background color, RGB
public static final String OVERLAY_BG_ALPHA="overlay_bg_alpha";  // percent
public static final String OVERLAY_X="overlay_x";                // window position and size in pixels, -1 = not set yet
public static final String OVERLAY_Y="overlay_y";
public static final String OVERLAY_W="overlay_w";
public static final String OVERLAY_H="overlay_h";
public static final String OVERLAY_COLLAPSED="overlay_collapsed";  // only the title bar shows; default off
public static final String OVERLAY_BUBBLE="overlay_bubble";  // collapsed further: only a square paste button

private static long ownCopyUntil=0L;

private ClipboardPrefs(){
}

public static SharedPreferences prefs(Context c){
return c.getApplicationContext().getSharedPreferences(PREFS_NAME,Context.MODE_PRIVATE);
}

public static boolean getBool(Context c,String key){
return prefs(c).getBoolean(key,defaultBool(key));
}

public static void setBool(Context c,String key,boolean value){
prefs(c).edit().putBoolean(key,value).commit();
}

public static int getInt(Context c,String key){
return prefs(c).getInt(key,defaultInt(key));
}

public static void setInt(Context c,String key,int value){
prefs(c).edit().putInt(key,value).commit();
}

public static boolean defaultBool(String key){
if(SERVICE_ENABLED.equals(key)){
return false;
}
if(ROOT_READ.equals(key)||READER_ENABLED.equals(key)||IGNORE_OWN.equals(key)||CAPTURE_ON_OPEN.equals(key)||IGNORE_SENSITIVE.equals(key)||PINNED_FIRST.equals(key)||PROTECT_ORGANIZED.equals(key)||SHOW_DATE.equals(key)){
return true;
}
return false;
}

public static int defaultInt(String key){
if(OVERLAY_FG.equals(key)){
return 0xFFFFFF;
}
if(OVERLAY_BG.equals(key)){
return 0x101820;
}
if(OVERLAY_FG_ALPHA.equals(key)){
return 100;
}
if(OVERLAY_BG_ALPHA.equals(key)){
return 60;
}
if(OVERLAY_X.equals(key)||OVERLAY_Y.equals(key)||OVERLAY_W.equals(key)||OVERLAY_H.equals(key)){
return -1;
}
if(MAX_HISTORY.equals(key)){
return 500;
}
if(DEFAULT_FOLDER_ID.equals(key)){
return -1;
}
if(MIN_LENGTH.equals(key)){
return 1;
}
if(MAX_LENGTH.equals(key)){
return 50000;
}
if(TRASH_DAYS.equals(key)){
return 30;
}
if(PREVIEW_LINES.equals(key)){
return 3;
}
if(PAGE_SIZE.equals(key)){
return 5;
}
if(FAB_OPACITY.equals(key)){
return 70;
}
if(PAGER_OPACITY.equals(key)||NAV_OPACITY.equals(key)){
return 90;
}
return 0;
}

/** Called right before this app puts text on the clipboard itself, so the capture can skip it. */
public static synchronized void markOwnCopy(){
ownCopyUntil=System.currentTimeMillis()+2000L;
}

public static synchronized boolean isOwnCopyRecent(){
return System.currentTimeMillis()<ownCopyUntil;
}

}
