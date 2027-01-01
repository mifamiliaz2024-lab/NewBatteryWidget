package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.*;
import java.util.ArrayList;
import java.util.HashSet;

/** The "Alert on Phrase" section of the Notification History Tool page. */
public class AlertPhraseSection{
private static final int MINT=0xFF3DDC97,VIOLET=0xFFB388FF,TEXT=0xFFE8F1F8,RED=0xFFFF6B6B;
private final Activity activity;
private Switch power;
private LinearLayout box,list;
private Button selectMode,selectAll,delete;
private ArrayList<AlertPhraseStore.Item> items=new ArrayList<AlertPhraseStore.Item>();
private final HashSet<String> selected=new HashSet<String>();
private boolean selecting,binding;

public AlertPhraseSection(Activity activity){this.activity=activity;}

private int dp(int v){return (int)(v*activity.getResources().getDisplayMetrics().density+0.5f);}

private TextView label(String s,float size,int color){
TextView t=new TextView(activity);
t.setText(s);
t.setTextSize(size);
t.setTextColor(color);
return t;
}

private Button button(LinearLayout row,String s){
Button b=new Button(activity);
b.setText(s);
b.setTextSize(10f);
b.setTextColor(0xFF101820);
b.setPadding(0,0,0,0);
b.setMinWidth(0);
b.setMinimumWidth(0);
LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1f);
p.leftMargin=p.rightMargin=dp(2);
row.addView(b,p);
return b;
}

private static void enable(Button b,boolean on,int color){
b.setEnabled(on);
b.setAlpha(on?1f:0.5f);
b.setBackgroundTintList(ColorStateList.valueOf(on?color:0xFF8A8A8A));
}

public void build(LinearLayout card){
LinearLayout head=new LinearLayout(activity);
head.setGravity(Gravity.CENTER_VERTICAL);
TextView title=label("Alert on Phrase",13f,TEXT);
title.setTypeface(null,android.graphics.Typeface.BOLD);
head.addView(title,new LinearLayout.LayoutParams(0,-2,1f));
power=new Switch(activity);
head.addView(power);
ImageView gear=new ImageView(activity);
gear.setImageResource(R.drawable.ic_alert_gear);
gear.setColorFilter(MINT);
gear.setPadding(dp(14),dp(4),dp(4),dp(4));
gear.setContentDescription("Alert settings");
head.addView(gear,new LinearLayout.LayoutParams(dp(44),dp(34)));
card.addView(head);
card.addView(label("A new notification with a checked phrase will show an alert window.",10f,0xFF8EA7BB));

power.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
public void onCheckedChanged(CompoundButton b,boolean checked){
if(binding)return;
AlertPhraseStore.setOn(activity,checked);
if(checked&&Build.VERSION.SDK_INT>=23&&!Settings.canDrawOverlays(activity)){
Toast.makeText(activity,"Allow \"display over other apps\" so alerts can be shown",Toast.LENGTH_LONG).show();
try{
activity.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+activity.getPackageName())));
}catch(Exception ignored){}
}
}
});
gear.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){
AlertSettingsDialog.show(activity);
}
});

box=new LinearLayout(activity);
box.setPadding(dp(2),dp(2),dp(2),dp(2));
ScrollView scroll=new ScrollView(activity){
@Override
public boolean dispatchTouchEvent(MotionEvent e){
int a=e.getActionMasked();
if(getParent()!=null){
boolean done=a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL;
if(done||canScrollVertically(-1)||canScrollVertically(1)){
getParent().requestDisallowInterceptTouchEvent(!done);
}
}
return super.dispatchTouchEvent(e);
}
};
list=new LinearLayout(activity);
list.setOrientation(LinearLayout.VERTICAL);
list.setPadding(dp(6),dp(4),dp(6),dp(4));
scroll.addView(list);
box.addView(scroll,new LinearLayout.LayoutParams(-1,dp(150)));
LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);
bp.topMargin=dp(6);
card.addView(box,bp);

LinearLayout row=new LinearLayout(activity);
row.setBaselineAligned(false); // otherwise a two line caption pushes its button down
Button add=button(row,"ADD");
enable(add,true,MINT);
selectMode=button(row,"SELECTION MODE");
selectAll=button(row,"SELECT ALL");
selectAll.setPadding(dp(14),0,dp(14),0); // so that the caption wraps onto two lines
delete=button(row,"DELETE");
LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,-2);
rp.topMargin=dp(6);
card.addView(row,rp);

add.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){edit(null);}
});
selectMode.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){
selecting=!selecting;
selected.clear();
refresh();
}
});
selectAll.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){
boolean value=!allTicked();
for(AlertPhraseStore.Item item:items){
if(selecting){
if(value)selected.add(item.phrase);else selected.remove(item.phrase);
}else{
if(value&&!item.on)item.since=System.currentTimeMillis();
item.on=value;
}
}
if(!selecting)AlertPhraseStore.save(activity,items);
refresh();
}
});
delete.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){confirmDelete();}
});
refresh();
}

private boolean allTicked(){
for(AlertPhraseStore.Item item:items){
if(selecting?!selected.contains(item.phrase):!item.on)return false;
}
return !items.isEmpty();
}

private void updateButtons(){
enable(selectMode,true,selecting?VIOLET:MINT);
selectAll.setText(allTicked()?"SELECT NONE":"SELECT ALL");
enable(selectAll,!items.isEmpty(),MINT);
delete.setText(selected.size()>1?"DELETE ALL":"DELETE");
enable(delete,selecting&&!selected.isEmpty(),RED);
}

public void refresh(){
if(list==null)return;
binding=true;
power.setChecked(AlertPhraseStore.isOn(activity));
binding=false;
items=AlertPhraseStore.get(activity);
int accent=selecting?VIOLET:MINT;
GradientDrawable bg=new GradientDrawable();
bg.setColor(selecting?0xFF171224:0xFF0C221E);
bg.setStroke(dp(selecting?2:1),accent);
bg.setCornerRadius(dp(8));
box.setBackground(bg);
list.removeAllViews();
if(items.isEmpty()){
TextView empty=label("Nothing has been added yet. Tap ADD to add your first phrase to be alerted on.",12f,0xFF8EA7BB);
empty.setGravity(Gravity.CENTER);
empty.setPadding(dp(8),dp(28),dp(8),dp(28));
list.addView(empty);
}
for(final AlertPhraseStore.Item item:items){
LinearLayout row=new LinearLayout(activity);
row.setGravity(Gravity.CENTER_VERTICAL);
final CheckBox tick=new CheckBox(activity);
tick.setButtonTintList(ColorStateList.valueOf(accent));
tick.setChecked(selecting?selected.contains(item.phrase):item.on);
tick.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener(){
public void onCheckedChanged(CompoundButton b,boolean checked){
if(selecting){
if(checked)selected.add(item.phrase);else selected.remove(item.phrase);
}else{
item.on=checked;
if(checked)item.since=System.currentTimeMillis();
AlertPhraseStore.save(activity,items);
}
updateButtons();
}
});
row.addView(tick);
TextView name=label(item.phrase,12f,selecting?0xFFD9C6FF:TEXT);
name.setPadding(dp(4),dp(8),dp(4),dp(8));
name.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){tick.toggle();}
});
row.addView(name,new LinearLayout.LayoutParams(0,-2,1f));
if(!selecting){
ImageView pen=new ImageView(activity);
pen.setImageResource(R.drawable.ic_edit_pencil);
pen.setColorFilter(MINT);
pen.setPadding(dp(8),dp(8),dp(8),dp(8));
pen.setContentDescription("Edit phrase");
pen.setOnClickListener(new View.OnClickListener(){
public void onClick(View v){edit(item);}
});
row.addView(pen,new LinearLayout.LayoutParams(dp(38),dp(38)));
}
list.addView(row);
}
updateButtons();
}

private void edit(final AlertPhraseStore.Item existing){
final EditText input=new EditText(activity);
input.setSingleLine(true);
input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
input.setHint("Phrase");
input.setTextColor(TEXT);
input.setHintTextColor(0xFF8EA7BB);
if(existing!=null){
input.setText(existing.phrase);
input.setSelection(input.length());
}
final AlertDialog dialog=new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle(existing==null?"Add alert phrase":"Edit alert phrase")
.setView(input)
.setPositiveButton(existing==null?"ADD":"SAVE",null)
.setNegativeButton("CANCEL",null)
.create();
dialog.show();
// Set after show(), so a wrong entry does not close the dialog
dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener(){
public void onClick(View v){
String phrase=input.getText().toString().trim();
if(phrase.length()==0){
input.setError("Type a phrase");
return;
}
for(AlertPhraseStore.Item other:items){
if(other!=existing&&other.phrase.equalsIgnoreCase(phrase)){
input.setError("That phrase is already in the list");
return;
}
}
if(existing==null){
items.add(new AlertPhraseStore.Item(phrase,true,System.currentTimeMillis()));
}else if(!existing.phrase.equals(phrase)){
existing.phrase=phrase;
existing.since=System.currentTimeMillis();
}
AlertPhraseStore.save(activity,items);
dialog.dismiss();
refresh();
}
});
}

private void confirmDelete(){
if(selected.isEmpty())return;
new AlertDialog.Builder(activity,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setTitle("Delete")
.setMessage(selected.size()==1?"Delete this phrase?\n\n"+selected.iterator().next():"Delete the "+selected.size()+" selected phrases?")
.setPositiveButton("DELETE",new DialogInterface.OnClickListener(){
public void onClick(DialogInterface d,int which){
ArrayList<AlertPhraseStore.Item> keep=new ArrayList<AlertPhraseStore.Item>();
for(AlertPhraseStore.Item item:items){
if(!selected.contains(item.phrase))keep.add(item);
}
AlertPhraseStore.save(activity,keep);
selected.clear();
refresh();
}
})
.setNegativeButton("CANCEL",null)
.show();
}
}
