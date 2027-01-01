package com.mifamiliaz.nbw3;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ListPopupWindow;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;
import android.widget.TextView;

/**
 * A dropdown list for a Spinner that is at most a few rows high and scrolls inside (the normal one fills the screen).
 * It is as wide as the spinner, has a very thin border in the accent color (30% darker) and a background that is a
 * little transparent. Used by the Notification History Tool page; the Extra App Settings page has its own copy.
 */
final class ShortDropdown{
private ShortDropdown(){}

/**
 * @param rows       most rows shown at once
 * @param background the fill color of the list (its alpha is the transparency)
 * @param accent     the color of the spinner borders; the list border is this color, 30% darker
 * @param onOpen     called when the person opens the list (may be null)
 */
static void apply(final Activity activity,final Spinner spinner,final int rows,final int background,final int accent,final Runnable onOpen){
final float density=activity.getResources().getDisplayMetrics().density;
final ListPopupWindow[] open=new ListPopupWindow[1];

spinner.setOnTouchListener(new View.OnTouchListener(){
@Override
public boolean onTouch(View v,MotionEvent event){
if(event.getActionMasked()!=MotionEvent.ACTION_UP){
return true;
}

if(!spinner.isEnabled()||(open[0]!=null&&open[0].isShowing())){
return true;
}

final SpinnerAdapter source=spinner.getAdapter();

if(source==null||source.getCount()==0){
return true;
}

if(onOpen!=null){
onOpen.run();
}

final ListPopupWindow popup=new ListPopupWindow(activity);
open[0]=popup;
popup.setAnchorView(spinner);
popup.setWidth(spinner.getWidth());
popup.setHeight(Math.round(Math.min(source.getCount(),rows)*40*density));
popup.setModal(true);

int line=Math.max(1,Math.round(density*0.75f));
int border=Color.rgb(
Math.round(Color.red(accent)*0.7f),
Math.round(Color.green(accent)*0.7f),
Math.round(Color.blue(accent)*0.7f));
GradientDrawable frame=new GradientDrawable();
frame.setColor(background);
frame.setStroke(line,border);
popup.setBackgroundDrawable(new InsetDrawable(frame,line));

popup.setAdapter(new BaseAdapter(){
@Override
public int getCount(){
return source.getCount();
}

@Override
public Object getItem(int position){
return source.getItem(position);
}

@Override
public long getItemId(int position){
return position;
}

@Override
public View getView(int position,View convertView,ViewGroup parent){
View row=source.getDropDownView(position,convertView,parent);

if(row instanceof TextView){
row.setMinimumHeight(Math.round(40*density));
((TextView)row).setMinHeight(Math.round(40*density));
row.setPadding(Math.round(12*density),Math.round(6*density),Math.round(12*density),Math.round(6*density));
}

row.setBackgroundColor(position==spinner.getSelectedItemPosition()?0x33FFFFFF:0x00000000);
return row;
}
});

popup.setOnItemClickListener(new AdapterView.OnItemClickListener(){
@Override
public void onItemClick(AdapterView<?> parent,View view,int position,long id){
spinner.setSelection(position);
popup.dismiss();
}
});

popup.show();

if(popup.getListView()!=null){
popup.setSelection(Math.max(0,spinner.getSelectedItemPosition()-1));
}

return true;
}
});
}
}
