package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Bundle;

/**
 * Invisible activity that asks for the screen capture permission and then starts ScreenCaptureService.
 * Opened by the Floating Multi-action Button the first time a Take Screenshot action is used.
 */
public class ScreenCapturePermissionActivity extends Activity{

private static final int REQUEST_CAPTURE=7421;

@Override
protected void onCreate(Bundle savedInstanceState){
super.onCreate(savedInstanceState);

try{
MediaProjectionManager manager=(MediaProjectionManager)getSystemService(Context.MEDIA_PROJECTION_SERVICE);
startActivityForResult(manager.createScreenCaptureIntent(),REQUEST_CAPTURE);
}catch(Exception e){
AppLog.w("[ERROR] [ScreenCapture] Could not ask for the permission: "+e.getMessage());
ScreenCaptureService.notifyDenied();
finish();
}
}

@Override
protected void onActivityResult(int requestCode,int resultCode,Intent data){
super.onActivityResult(requestCode,resultCode,data);

if(requestCode==REQUEST_CAPTURE&&resultCode==RESULT_OK&&data!=null){
Intent start=new Intent(this,ScreenCaptureService.class);
start.putExtra(ScreenCaptureService.EXTRA_CODE,resultCode);
start.putExtra(ScreenCaptureService.EXTRA_DATA,data);

try{
if(Build.VERSION.SDK_INT>=26){
startForegroundService(start);
}else{
startService(start);
}
}catch(Exception e){
AppLog.w("[ERROR] [ScreenCapture] Could not start the capture service: "+e.getMessage());
ScreenCaptureService.notifyDenied();
}
}else{
ScreenCaptureService.notifyDenied();
}

finish();
}
}
