package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * See-through screen opened by ClipboardReaderService. It has focus for a moment, which is what Android 10 and
 * newer require to read the clipboard; it stores the text like a normal capture and closes right away.
 */
public class ClipboardReadActivity extends Activity{

private static final long RETRY_MS=120L;
private static final long GIVE_UP_MS=1200L;

private final Handler handler=new Handler(Looper.getMainLooper());
private boolean started=false;
private boolean finishedAlready=false;

@Override
protected void onCreate(Bundle savedInstanceState){
super.onCreate(savedInstanceState);

// Safety: never stay on screen if the focus never comes
handler.postDelayed(new Runnable(){
@Override
public void run(){
closeNow();
}
},GIVE_UP_MS);
}

@Override
public void onWindowFocusChanged(boolean hasFocus){
super.onWindowFocusChanged(hasFocus);

if(!hasFocus||started){
return;
}

started=true;

if(ClipboardCapture.captureNow(this)){
closeNow();
return;
}

// Nothing could be read yet: one more try a moment later (focus can take a moment to reach the clipboard service)
handler.postDelayed(new Runnable(){
@Override
public void run(){
ClipboardCapture.captureNow(ClipboardReadActivity.this);
closeNow();
}
},RETRY_MS);
}

private void closeNow(){
if(finishedAlready){
return;
}

finishedAlready=true;
handler.removeCallbacksAndMessages(null);
finish();
overridePendingTransition(0,0);
}

@Override
protected void onDestroy(){
handler.removeCallbacksAndMessages(null);
super.onDestroy();
}
}
