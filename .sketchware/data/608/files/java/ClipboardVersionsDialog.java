package com.mifamiliaz.nbw3;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;

/**
 * "Previous versions" of a clipboard entry: one block per saved version (date, text), blocks separated by dividers,
 * and under each one square RESTORE and DELETE buttons. Both act at once, with no confirmation.
 * Smaller type than the other dialogs so several versions fit on the screen.
 */
public final class ClipboardVersionsDialog{

public interface Listener{
/** The version was restored: its text is now the current text of the entry. */
void onRestored(String content);
}

private static final int COLOR_ACCENT=0xFF18C8D0;
private static final int COLOR_TEXT=0xFFFFFFFF;
private static final int COLOR_SUBTEXT=0xFFB9C9DA;
private static final int COLOR_RESTORE=0xFF7FE3A3;
private static final int COLOR_DELETE=0xFFFF8A80;
private static final int COLOR_DIVIDER=0xFF3A4F6B;

private static final int COLLAPSED_LINES=5;
private static final int MAX_SHOWN_CHARS=10000;

private ClipboardVersionsDialog(){
}

public static void show(final Context context,final ClipboardDb db,final long clipId,final Executor worker,final Listener listener){
final Handler ui=new Handler(Looper.getMainLooper());

worker.execute(new Runnable(){
@Override
public void run(){
final List<ClipboardDb.Version> versions=db.versionsOf(clipId);

ui.post(new Runnable(){
@Override
public void run(){
if(versions.size()==0){
Toast.makeText(context,"No previous versions yet",Toast.LENGTH_SHORT).show();
return;
}

build(context,db,worker,ui,versions,listener);
}
});
}
});
}

private static void build(final Context context,final ClipboardDb db,final Executor worker,final Handler ui,List<ClipboardDb.Version> versions,final Listener listener){
final float density=context.getResources().getDisplayMetrics().density;

final LinearLayout list=new LinearLayout(context);
list.setOrientation(LinearLayout.VERTICAL);
list.setPadding(dp(density,20),dp(density,4),dp(density,20),dp(density,4));

ScrollView scroll=new ScrollView(context);
scroll.addView(list);

TextView title=new TextView(context);
title.setText("Previous versions (max "+ClipboardDb.MAX_VERSIONS+")");
title.setTextColor(COLOR_ACCENT);
title.setTextSize(15f);
title.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
title.setPadding(dp(density,20),dp(density,16),dp(density,20),dp(density,8));

final AlertDialog dialog=new AlertDialog.Builder(context,AlertDialog.THEME_DEVICE_DEFAULT_DARK)
.setCustomTitle(title)
.setView(scroll)
.setNegativeButton("CLOSE",null)
.create();

for(ClipboardDb.Version version:versions){
list.addView(buildBlock(context,density,db,worker,ui,version,list,dialog,listener));
}

fixDividers(list);
dialog.show();
}

// One version: [divider] date, text, and the RESTORE / DELETE buttons
private static View buildBlock(final Context context,final float density,final ClipboardDb db,final Executor worker,final Handler ui,final ClipboardDb.Version version,final LinearLayout list,final AlertDialog dialog,final Listener listener){
final LinearLayout block=new LinearLayout(context);
block.setOrientation(LinearLayout.VERTICAL);

View divider=new View(context);
divider.setBackgroundColor(COLOR_DIVIDER);
divider.setTag("divider");
block.addView(divider,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,Math.max(1,dp(density,1))));

LinearLayout body=new LinearLayout(context);
body.setOrientation(LinearLayout.VERTICAL);
body.setPadding(0,dp(density,10),0,dp(density,10));
block.addView(body,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

TextView date=new TextView(context);
date.setText(new SimpleDateFormat("MMM d, yyyy  HH:mm",Locale.getDefault()).format(new Date(version.savedAt)));
date.setTextColor(COLOR_SUBTEXT);
date.setTextSize(11f);
body.addView(date);

String shown=version.content==null?"":version.content;
if(shown.length()>MAX_SHOWN_CHARS){
shown=shown.substring(0,MAX_SHOWN_CHARS)+"\u2026";
}

final TextView content=new TextView(context);
content.setText(shown);
content.setTextColor(COLOR_TEXT);
content.setTextSize(13f);
content.setMaxLines(COLLAPSED_LINES);
content.setEllipsize(TextUtils.TruncateAt.END);
content.setPadding(0,dp(density,4),0,dp(density,8));
content.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
// Tap the text to show all of it or fold it again
boolean folded=content.getMaxLines()==COLLAPSED_LINES;
content.setMaxLines(folded?Integer.MAX_VALUE:COLLAPSED_LINES);
content.setEllipsize(folded?null:TextUtils.TruncateAt.END);
}
});
body.addView(content);

LinearLayout buttons=new LinearLayout(context);
buttons.setOrientation(LinearLayout.HORIZONTAL);
buttons.setGravity(Gravity.END);
body.addView(buttons,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));

final TextView restore=squareButton(context,density,"RESTORE",COLOR_RESTORE);
final TextView delete=squareButton(context,density,"DELETE",COLOR_DELETE);

LinearLayout.LayoutParams gap=new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,ViewGroup.LayoutParams.WRAP_CONTENT);
gap.leftMargin=dp(density,10);

buttons.addView(restore);
buttons.addView(delete,gap);

restore.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
restore.setEnabled(false);
delete.setEnabled(false);

worker.execute(new Runnable(){
@Override
public void run(){
final boolean ok=db.restoreVersion(version.id);

ui.post(new Runnable(){
@Override
public void run(){
if(ok){
listener.onRestored(version.content);
dialog.dismiss();
}else{
restore.setEnabled(true);
delete.setEnabled(true);
Toast.makeText(context,"Could not restore",Toast.LENGTH_SHORT).show();
}
}
});
}
});
}
});

delete.setOnClickListener(new View.OnClickListener(){
@Override
public void onClick(View v){
restore.setEnabled(false);
delete.setEnabled(false);

worker.execute(new Runnable(){
@Override
public void run(){
db.deleteVersion(version.id);

ui.post(new Runnable(){
@Override
public void run(){
list.removeView(block);
fixDividers(list);

if(list.getChildCount()==0){
dialog.dismiss();
Toast.makeText(context,"No previous versions left",Toast.LENGTH_SHORT).show();
}
}
});
}
});
}
});

return block;
}

// Square button: no rounded corners, border and text in the same color
private static TextView squareButton(Context context,float density,String label,int color){
TextView b=new TextView(context);
b.setText(label);
b.setTextColor(color);
b.setTextSize(11f);
b.setTypeface(Typeface.DEFAULT,Typeface.BOLD);
b.setGravity(Gravity.CENTER);
b.setPadding(dp(density,14),dp(density,7),dp(density,14),dp(density,7));
b.setClickable(true);

GradientDrawable box=new GradientDrawable();
box.setShape(GradientDrawable.RECTANGLE);
box.setColor(0x00000000);
box.setStroke(Math.max(1,dp(density,1)),color);
box.setCornerRadius(0f);
b.setBackground(box);

return b;
}

// No divider above the first block
private static void fixDividers(LinearLayout list){
for(int i=0;i<list.getChildCount();i++){
View block=list.getChildAt(i);

if(block instanceof ViewGroup){
View divider=((ViewGroup)block).findViewWithTag("divider");

if(divider!=null){
divider.setVisibility(i==0?View.GONE:View.VISIBLE);
}
}
}
}

private static int dp(float density,int v){
return Math.round(v*density);
}
}
