package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import java.util.Locale;

/** The color dialog of the Extra App Settings page: red / green / blue sliders and a hex box. */
public final class ColorPickerDialog{

public interface Callback{
void onColor(int argb);
}

private ColorPickerDialog(){}

/** DEFAULT puts defaultColor into the dialog (OK still has to be pressed); CANCEL closes it; OK keeps the color. */
public static void show(final Activity activity,String title,int startColor,final int defaultColor,final Callback callback){
final float density=activity.getResources().getDisplayMetrics().density;

final int[] rgb={
(startColor>>16)&0xFF,
(startColor>>8)&0xFF,
startColor&0xFF
};

LinearLayout box=new LinearLayout(activity);
box.setOrientation(LinearLayout.VERTICAL);
box.setPadding(Math.round(20*density),Math.round(12*density),Math.round(20*density),Math.round(4*density));

final View swatch=new View(activity);
box.addView(swatch,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,Math.round(40*density)));

final EditText hex=new EditText(activity);
hex.setSingleLine(true);
hex.setTextColor(0xFFFFFFFF);
hex.setHint("RRGGBB");
hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});

LinearLayout.LayoutParams hexParams=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
hexParams.topMargin=Math.round(8*density);
box.addView(hex,hexParams);

final SeekBar[] bars=new SeekBar[3];
final boolean[] updating={false};

final Runnable paint=new Runnable(){
@Override
public void run(){
GradientDrawable d=new GradientDrawable();
d.setColor(0xFF000000|(rgb[0]<<16)|(rgb[1]<<8)|rgb[2]);
d.setCornerRadius(8*density);
d.setStroke(Math.round(density),0xFFE4EAF0);
swatch.setBackground(d);
}
};

String[] channel={"Red","Green","Blue"};

for(int i=0;i<3;i++){
final int index=i;

TextView t=new TextView(activity);
t.setText(channel[i]);
t.setTextSize(11f);
t.setTextColor(0xFFD5E2EE);
t.setTypeface(Typeface.DEFAULT);
t.setPadding(0,Math.round(6*density),0,0);
box.addView(t);

SeekBar bar=new SeekBar(activity);
bar.setMax(255);
bar.setProgress(rgb[i]);
bars[i]=bar;
box.addView(bar);

bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
@Override
public void onProgressChanged(SeekBar seekBar,int progress,boolean fromUser){
if(!fromUser){
return;
}

rgb[index]=progress;
paint.run();

updating[0]=true;
hex.setText(String.format(Locale.US,"%02X%02X%02X",rgb[0],rgb[1],rgb[2]));
updating[0]=false;
}

@Override
public void onStartTrackingTouch(SeekBar seekBar){}

@Override
public void onStopTrackingTouch(SeekBar seekBar){}
});
}

hex.addTextChangedListener(new TextWatcher(){
@Override
public void beforeTextChanged(CharSequence s,int start,int count,int after){}

@Override
public void onTextChanged(CharSequence s,int start,int before,int count){}

@Override
public void afterTextChanged(Editable s){
if(updating[0]){
return;
}

String value=s.toString().trim();

if(value.startsWith("#")){
value=value.substring(1);
}

if(value.length()!=6){
return;
}

try{
int parsed=(int)Long.parseLong(value,16);

rgb[0]=(parsed>>16)&0xFF;
rgb[1]=(parsed>>8)&0xFF;
rgb[2]=parsed&0xFF;

for(int i=0;i<3;i++){
bars[i].setProgress(rgb[i]);
}

paint.run();
}catch(Exception ignored){}
}
});

updating[0]=true;
hex.setText(String.format(Locale.US,"%02X%02X%02X",rgb[0],rgb[1],rgb[2]));
updating[0]=false;
paint.run();

final AlertDialog colorDialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle(title)
.setView(box)
.setNeutralButton("DEFAULT",null)
.setNegativeButton("CANCEL",null)
.setPositiveButton("OK",new DialogInterface.OnClickListener(){
@Override
public void onClick(DialogInterface dialog,int which){
callback.onColor(0xFF000000|(rgb[0]<<16)|(rgb[1]<<8)|rgb[2]);
}
})
.show();

// DEFAULT fills in the hard-coded default color and keeps the dialog open
colorDialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
rgb[0]=(defaultColor>>16)&0xFF;
rgb[1]=(defaultColor>>8)&0xFF;
rgb[2]=defaultColor&0xFF;

for(int i=0;i<3;i++){
bars[i].setProgress(rgb[i]);
}

updating[0]=true;
hex.setText(String.format(Locale.US,"%02X%02X%02X",rgb[0],rgb[1],rgb[2]));
updating[0]=false;
paint.run();
}
});
}

}
