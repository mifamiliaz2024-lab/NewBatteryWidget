package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.view.View;

// Tells a window when the screen turned (portrait / landscape).
// The ComponentCallbacks of an Activity are called BEFORE the Activity has its new screen size, so a window that sized itself
// there got the OLD orientation's size. This watches the real size of the Activity's own window instead: its layout changes
// only after the new screen size is in place, so the size read at that moment is the new one.
final class ScreenTurnWatcher{

private final Activity activity;
private final Runnable onTurned;
private View.OnLayoutChangeListener listener;
private View decor;

private ScreenTurnWatcher(Activity activity,Runnable onTurned){
this.activity=activity;
this.onTurned=onTurned;
}

// Starts watching. Call stop() when the window closes.
static ScreenTurnWatcher start(Activity activity,Runnable onTurned){
ScreenTurnWatcher w=new ScreenTurnWatcher(activity,onTurned);
w.begin();
return w;
}

private void begin(){
try{
if(activity.getWindow()==null){
return;
}

decor=activity.getWindow().getDecorView();
}catch(Throwable t){
return;
}

final int[] last=new int[]{decor.getWidth(),decor.getHeight()};

listener=new View.OnLayoutChangeListener(){
@Override
public void onLayoutChange(View v,int left,int top,int right,int bottom,int oldLeft,int oldTop,int oldRight,int oldBottom){
int width=right-left;
int height=bottom-top;

if(width<=0||height<=0||(width==last[0]&&height==last[1])){
return;
}

last[0]=width;
last[1]=height;

// After this layout pass, not inside it
v.post(new Runnable(){
@Override
public void run(){
try{
onTurned.run();
}catch(Throwable ignored){
}
}
});
}
};

decor.addOnLayoutChangeListener(listener);
}

void stop(){
try{
if(decor!=null&&listener!=null){
decor.removeOnLayoutChangeListener(listener);
}
}catch(Throwable ignored){
}

listener=null;
}

}
