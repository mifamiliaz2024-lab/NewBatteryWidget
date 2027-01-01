package com.mifamiliaz.nbw3;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.drawable.*;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
/** The gear window of "Alert on Phrase": compact rows in three groups, all colors set explicitly. */
final class AlertSettingsDialog{
private static final String[] NAMES={"Mint","Blue","Teal","Violet","Red","Pink","White","Black","Yellow","Orange","Bright red"};
private static final int[] COLORS={0xFF3DDC97,0xFF1FA2FF,0xFF00796B,0xFF7C4DFF,0xFFE53935,0xFFEC407A,0xFFFFFFFF,0xFF000000,0xFFFDFD0D,0xFFFB7A06,0xFFE30808};
private static final int MINT=0xFF3DDC97,TEXT=0xFFE8F1F8,CARD=0xFF1B2F45;
// The window border and the line under the title: the mint with 30% less green
private static final int BORDER=0xFF3D9A97;

private final Activity a;
private final ArrayList<Runnable> saves=new ArrayList<Runnable>();
private SharedPreferences.Editor editor;
private LinearLayout group;
private android.widget.Spinner soundSpinner;
private Switch soundSwitch,repeatSwitch,vibrateSwitch;
private EditText timesBox,gapBox;
private Dialog dialog;

private AlertSettingsDialog(Activity activity){a=activity;}
static void show(Activity activity){new AlertSettingsDialog(activity).open();}

private int dp(int v){return (int)(v*a.getResources().getDisplayMetrics().density+0.5f);}

private TextView label(String s,float size,int color){
TextView t=new TextView(a);
t.setText(s);
t.setTextSize(size);
t.setTextColor(color);
return t;
}
private static GradientDrawable shape(int color,float radius){
GradientDrawable g=new GradientDrawable();
g.setColor(color);
g.setCornerRadius(radius);
return g;
}

private void section(LinearLayout body,String name){
TextView t=label(name,11f,MINT);
t.setTypeface(null,android.graphics.Typeface.BOLD);
t.setPadding(dp(4),dp(8),0,dp(3));
body.addView(t);
group=new LinearLayout(a);
group.setOrientation(LinearLayout.VERTICAL);
group.setBackground(shape(CARD,dp(3)));
group.setPadding(dp(8),dp(1),dp(8),dp(1));
body.addView(group);
}
private LinearLayout row(String name,View control,int width){
LinearLayout r=new LinearLayout(a);
r.setGravity(Gravity.CENTER_VERTICAL);
r.setMinimumHeight(dp(34));
r.addView(label(name,12f,TEXT),new LinearLayout.LayoutParams(0,-2,1f));
r.addView(control,new LinearLayout.LayoutParams(width,-2));
group.addView(r);
return r;
}
private EditText number(String name,final String key,final int def,final int min,final int max){
final EditText e=new EditText(a);
e.setInputType(InputType.TYPE_CLASS_NUMBER);
e.setText(String.valueOf(AlertPrefs.num(a,key,def)));
e.setTextSize(12.5f);
e.setTextColor(0xFFFFFFFF);
e.setGravity(Gravity.CENTER);
e.setBackground(shape(0xFF2C4763,dp(3)));
e.setPadding(0,dp(3),0,dp(3));
row(name+" ("+min+"-"+max+")",e,dp(58));
saves.add(new Runnable(){public void run(){
int v=def;
try{v=Integer.parseInt(e.getText().toString().trim());}catch(Exception ignored){}
editor.putInt("alert_"+key,Math.max(min,Math.min(max,v)));
}});
return e;
}
private Switch toggle(String name,final String key,boolean def){
final Switch s=new Switch(a);
s.setChecked(AlertPrefs.flag(a,key,def));
s.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked},{}},new int[]{MINT,0xFFB0BEC5}));
row(name,s,-2);
saves.add(new Runnable(){public void run(){editor.putBoolean("alert_"+key,s.isChecked());}});
return s;
}
/** The sounds of assets/sounds; "(Default)", the notification tone, only when there are none. */
private void soundPicker(){
final java.util.List<String> files=EventEffects.listSounds(a);
String[] names=new String[Math.max(1,files.size())];
names[0]="(Default)";
for(int i=0;i<files.size();i++)names[i]=EventEffects.displayName(files.get(i));
final android.widget.Spinner s=new android.widget.Spinner(a);
soundSpinner=s;
final android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<String>(a,android.R.layout.simple_spinner_item,names){
private View style(View v){
if(v instanceof TextView){
((TextView)v).setTextColor(0xFFFFFFFF);
((TextView)v).setTextSize(12f);
((TextView)v).setSingleLine(true);
((TextView)v).setEllipsize(android.text.TextUtils.TruncateAt.END);
}
return v;
}
@Override
public View getView(int position,View old,android.view.ViewGroup parent){
View v=style(super.getView(position,old,parent));
if(v instanceof TextView){
TextView t=(TextView)v;
t.setGravity(Gravity.CENTER_VERTICAL);
t.setPadding(dp(8),0,dp(4),0);
t.setMinHeight(dp(30));
t.setCompoundDrawablesWithIntrinsicBounds(0,0,android.R.drawable.arrow_down_float,0);
}
return v;
}
@Override
public View getDropDownView(int position,View old,android.view.ViewGroup parent){
View v=style(super.getDropDownView(position,old,parent));
v.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,dp(32))); // short rows
return v;
}
};
adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
s.setAdapter(adapter);
// A spinner cannot limit the height of its own list, so a tap opens one that does
final android.widget.ListPopupWindow[] open=new android.widget.ListPopupWindow[1];
final android.widget.ArrayAdapter<String> list=new android.widget.ArrayAdapter<String>(a,android.R.layout.simple_spinner_dropdown_item,names){
@Override
public View getView(int position,View old,android.view.ViewGroup parent){
return adapter.getDropDownView(position,old,parent);
}
};
final int listHeight=Math.min(names.length*dp(32),dp(230));
s.setOnTouchListener(new View.OnTouchListener(){
public boolean onTouch(View v,android.view.MotionEvent event){
if(s.isEnabled()&&event.getActionMasked()==android.view.MotionEvent.ACTION_UP&&(open[0]==null||!open[0].isShowing())){
final android.widget.ListPopupWindow popup=new android.widget.ListPopupWindow(a);
open[0]=popup;
popup.setAnchorView(s);
popup.setWidth(s.getWidth());
popup.setHeight(listHeight);
popup.setModal(true);
GradientDrawable listFrame=shape(0xFF0E5A43,dp(3));
listFrame.setStroke(Math.max(1,dp(1)),MINT);
// the inset leaves the border visible around the rows
popup.setBackgroundDrawable(new android.graphics.drawable.InsetDrawable(listFrame,Math.max(1,dp(1))));
popup.setAdapter(list);
popup.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener(){
public void onItemClick(android.widget.AdapterView<?> parent,View row,int position,long id){
s.setSelection(position);
popup.dismiss();
}
});
popup.show();
if(popup.getListView()!=null){
popup.getListView().setDivider(new ColorDrawable((MINT&0x00FFFFFF)|0x66000000));
popup.getListView().setDividerHeight(Math.max(1,dp(1)));
}
popup.setSelection(Math.max(0,s.getSelectedItemPosition()-1));
}
return true;
}
});
GradientDrawable back=shape(0xFF0E5A43,dp(3));
back.setStroke(Math.max(1,dp(1)),MINT);
s.setBackground(back);
s.setPadding(dp(1),dp(1),dp(4),dp(1)); // keeps the text and arrow inside the border
s.setPopupBackgroundDrawable(new ColorDrawable(0xFF0E5A43));
s.setSelection(Math.max(0,files.indexOf(AlertPrefs.get(a).getString("alert_sound_file",""))));
LinearLayout r=row("Sound file",s,dp(83));
// Orange triangle in its text form (no emoji box); a square while the sound plays
final String playSign="\u25B6\uFE0E",stopSign="\u25A0";
final TextView play=label(playSign,16f,0xFFFF9800);
play.setGravity(Gravity.LEFT|Gravity.CENTER_VERTICAL);
play.setIncludeFontPadding(false);
play.setContentDescription("Play or stop the selected sound");
r.addView(play,0,new LinearLayout.LayoutParams(dp(18),dp(34)));
final Runnable ended=new Runnable(){public void run(){play.setText(playSign);}};
play.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
if(AlertSound.previewing()){
AlertSound.stopPreview();
return;
}
int i=s.getSelectedItemPosition();
// What a new alert would do with the values shown now
int times=read(timesBox,AlertPrefs.num(a,"sound_times",-1));
boolean sound=soundSwitch.isChecked()&&!(repeatSwitch.isChecked()&&times==0);
if(!sound&&!vibrateSwitch.isChecked()){
Toast.makeText(a,"Sound and Vibration are off",Toast.LENGTH_SHORT).show();
return;
}
int repeats=repeatSwitch.isChecked()?(times<0?-1:Math.min(100,times)):0;
AlertSound.preview(a,sound,vibrateSwitch.isChecked(),i>=0&&i<files.size()?files.get(i):"",repeats,read(gapBox,1250),ended);
if(AlertSound.previewing())play.setText(stopSign);
}});
final int[] shown={s.getSelectedItemPosition()};
s.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
public void onItemSelected(android.widget.AdapterView<?> parent,View v,int position,long id){
if(position!=shown[0]){
shown[0]=position;
AlertSound.stopPreview();
}
}
public void onNothingSelected(android.widget.AdapterView<?> parent){}
});
dialog.setOnDismissListener(new DialogInterface.OnDismissListener(){public void onDismiss(DialogInterface d){AlertSound.stopPreview();}});
saves.add(new Runnable(){public void run(){
int i=s.getSelectedItemPosition();
editor.putString("alert_sound_file",i>=0&&i<files.size()?files.get(i):"");
}});
}
/** -1 repeats until the alert is closed; 0 and other invalid entries keep the old value; 100 at most. */
private void repeatTimes(){
final EditText e=new EditText(a);
e.setInputType(InputType.TYPE_CLASS_NUMBER|InputType.TYPE_NUMBER_FLAG_SIGNED);
e.setText(String.valueOf(AlertPrefs.num(a,"sound_times",-1)));
e.setTextSize(12.5f);
e.setTextColor(0xFFFFFFFF);
e.setGravity(Gravity.CENTER);
e.setBackground(shape(0xFF2C4763,dp(3)));
e.setPadding(0,dp(3),0,dp(3));
row("Repeat Times (-1 = forever)",e,dp(58));
timesBox=e;
saves.add(new Runnable(){public void run(){
int v=0;
try{v=Integer.parseInt(e.getText().toString().trim());}catch(Exception ignored){}
if(v==-1||v>0)editor.putInt("alert_sound_times",Math.min(100,v));
else if("0".equals(e.getText().toString().trim()))editor.putBoolean("alert_sound",false); // 0 times: no sound
}});
}
private static int read(EditText e,int fallback){
try{return Integer.parseInt(e.getText().toString().trim());}catch(Exception ignored){return fallback;}
}
/** The sound options are greyed out while Sound is off. */
private void enableSound(boolean on){
if(!on)AlertSound.stopPreview();
for(View v:new View[]{soundSpinner,repeatSwitch,timesBox,gapBox}){
v.setEnabled(on);
v.setAlpha(on?1f:0.4f);
}
}
private TextView chip(){
TextView t=label("",12f,0xFFFFFFFF);
t.setGravity(Gravity.CENTER);
t.setPadding(dp(6),dp(4),dp(6),dp(4));
return t;
}
/** A colored box; a tap shows the list of colors. */
private void color(String name,final String key,int def){
final TextView t=chip();
final int[] picked={0};
int current=AlertPrefs.num(a,key,def);
for(int i=0;i<COLORS.length;i++)if(COLORS[i]==current)picked[0]=i;
paint(t,picked[0]);
t.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
new AlertDialog.Builder(a,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setItems(NAMES,new DialogInterface.OnClickListener(){public void onClick(DialogInterface d,int which){
picked[0]=which;
paint(t,which);
}}).show();
}});
row(name,t,dp(78));
saves.add(new Runnable(){public void run(){editor.putInt("alert_"+key,COLORS[picked[0]]);}});
}
private void paint(TextView t,int index){
GradientDrawable g=shape(COLORS[index],dp(3));
g.setStroke(dp(1),0xFF8EA7BB);
t.setBackground(g);
t.setText(NAMES[index]);
t.setTextColor(index==0||index==6||index==8?0xFF101820:0xFFFFFFFF);
}
/** A box that steps through its options on each tap. */
private void choice(String name,final String key,final String[] options){
final TextView t=chip();
final int[] picked={Math.max(0,Math.min(options.length-1,AlertPrefs.num(a,key,0)))};
t.setText(options[picked[0]]);
t.setBackground(shape(0xFF2C4763,dp(3)));
t.setOnClickListener(new View.OnClickListener(){public void onClick(View v){
picked[0]=(picked[0]+1)%options.length;
t.setText(options[picked[0]]);
}});
LinearLayout r=row(name,t,dp(118));
if("ui".equals(key)){
// Holding the Alert UI box (or its row) hides this window and shows a sample alert in the chosen style
View.OnLongClickListener hold=new View.OnLongClickListener(){public boolean onLongClick(View v){preview(picked[0]);return true;}};
t.setOnLongClickListener(hold);
r.setOnLongClickListener(hold);
}
saves.add(new Runnable(){public void run(){editor.putInt("alert_"+key,picked[0]);}});
}

/** Hides this window, shows a sample alert (saved settings, the style picked in the box), and shows this window again when it is closed. */
private void preview(int ui){
if(android.os.Build.VERSION.SDK_INT>=23&&!android.provider.Settings.canDrawOverlays(a)){
Toast.makeText(a,"Allow Display over other apps first",Toast.LENGTH_LONG).show();
return;
}

dialog.hide();
AlertWindow.preview(a,ui,new Runnable(){public void run(){
if(dialog!=null&&!a.isFinishing())dialog.show();
}});
}
private TextView action(LinearLayout bar,String name,int back,int front){
TextView t=label(name,12.5f,front);
t.setGravity(Gravity.CENTER);
t.setBackground(shape(back,dp(3)));
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(34),1f);
p.setMargins(dp(4),0,dp(4),0);
bar.addView(t,p);
return t;
}

private void open(){
dialog=new Dialog(a);
dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
LinearLayout root=new LinearLayout(a);
root.setOrientation(LinearLayout.VERTICAL);
GradientDrawable frame=shape(0xFF101C2C,0);
frame.setStroke(dp(2),BORDER);
root.setBackground(frame);
root.setPadding(dp(2),dp(2),dp(2),dp(2)); // keeps the contents inside the border

TextView title=label("Notification Alerts Settings",15f,0xFFFFFFFF);
title.setTypeface(null,android.graphics.Typeface.BOLD);
title.setGravity(Gravity.CENTER);
title.setPadding(dp(12),dp(8),dp(12),dp(8));
title.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,new int[]{0xFF0A4A74,0xFF0E5A43}));
root.addView(title);

// A border under the title bar, in the color of the window border
View titleLine=new View(a);
titleLine.setBackgroundColor(BORDER);
root.addView(titleLine,new LinearLayout.LayoutParams(-1,dp(2)));

LinearLayout body=new LinearLayout(a);
body.setOrientation(LinearLayout.VERTICAL);
body.setPadding(dp(8),0,dp(8),dp(8));
section(body,"STYLE");
choice("Alert UI","ui",new String[]{"AlertBoard","CautionPopUp"});
section(body,"CAUTIONPOPUP UI");
number("Auto close, minutes","sys_close",15,0,240);
number("Max height %","sys_height",40,25,60);
number("Width %","sys_width",86,60,98);
number("Text size","sys_text_size",17,12,28);
color("Window color","sys_back",0xFFFDFD0D);
color("Message color","sys_text",0xFFE30808);
color("OK button color","sys_button",0xFFFB7A06);
toggle("Caution sign","sys_sign",true);
toggle("Blink the sign","sys_blink",true);
number("Blink, minutes","sys_blink_minutes",10,1,60);
number("Sign flashes per second","sys_blink_rate",1,1,5);
toggle("App logo","sys_logo",true);
section(body,"APPEARANCE (ALERTBOARD)");
number("Window height %","height",50,30,70);
number("Maximum height %","max_height",70,50,90);
number("Text size","text_size",22,12,40);
color("Title bar color","title",0xFF1FA2FF);
color("Border color","border",MINT);
color("Highlight color","highlight",0xFF00796B);
color("Text color","text",0xFFFFFFFF);
toggle("Border glow","glow",true);
toggle("Newest alert on top","newest_first",true);
section(body,"BEHAVIOUR");
choice("Search in","search",new String[]{"Title and text","Title only","Text only"});
choice("Tap opens","tap",new String[]{"Chat, app, root","App, chat, root"});
number("Auto-dismiss (AlertBoard), s","auto_dismiss",0,0,3600);
toggle("Case sensitive","case",false);
toggle("Ignore ongoing","ignore_ongoing",true);
toggle("X closes all alerts","x_all",true);
toggle("X on each alert","item_x",true);
toggle("Alert while app is open","while_open",true);
toggle("Notification Alerts over lockscreen","lockscreen",false);
soundSwitch=toggle("Sound","sound",false);
soundPicker();
repeatSwitch=toggle("Repeat Sounds","sound_repeat",false);
repeatTimes();
gapBox=number("ms between repeats","sound_gap",1250,50,3000);
vibrateSwitch=toggle("Vibration","vibrate",false);
soundSwitch.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener(){
public void onCheckedChanged(android.widget.CompoundButton button,boolean on){enableSound(on);}
});
enableSound(soundSwitch.isChecked());
section(body,"ANIMATION");
toggle("Highlight found phrase","mark",false);
toggle("Flash the highlight","flash",true);
number("Flashes per second","flash_rate",2,1,3);
number("Flash seconds","flash_seconds",10,1,60);
toggle("Border pulse","pulse",true);
toggle("Scroll long lines","marquee",true);
toggle("Window enter animation","enter",true);
ScrollView scroll=new ScrollView(a);
scroll.addView(body);
root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));

LinearLayout bar=new LinearLayout(a);
bar.setPadding(dp(6),dp(6),dp(6),dp(6));
action(bar,"CANCEL",0xFF2C4763,TEXT).setOnClickListener(new View.OnClickListener(){public void onClick(View v){dialog.dismiss();}});
action(bar,"SAVE",MINT,0xFF101820).setOnClickListener(new View.OnClickListener(){public void onClick(View v){
editor=AlertPrefs.get(a).edit();
for(Runnable save:saves)save.run();
editor.apply();
OverlayHost.changed();
if(!AlertPrefs.flag(a,"sound",false))AlertSound.stop();
dialog.dismiss();
}});
root.addView(bar);

dialog.setContentView(root);
dialog.show();
Window w=dialog.getWindow();
if(w!=null){
w.setBackgroundDrawable(new ColorDrawable(0));
w.setLayout((int)(a.getResources().getDisplayMetrics().widthPixels*0.9f),(int)(a.getResources().getDisplayMetrics().heightPixels*0.60f));
}
}
}
