package com.mifamiliaz.nbw3;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.text.TextPaint;
import android.text.TextUtils;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Prepared fonts, browsed fonts and text-to-bitmap drawing for the widget.
 *
 * A widget (RemoteViews) cannot take a Typeface, so when a font is chosen the texts are drawn
 * into small bitmaps and shown in ImageViews. The system font keeps using normal TextViews.
 *
 * Prepared fonts are read only from the APK assets (assets/fonts/widget). Any other font is
 * browsed for by the user and copied into the app storage.
 */
public class WidgetFonts{

public static final String PREFIX_PREPARED="pre:";
public static final String PREFIX_CUSTOM="cus:";

private static final String ASSET_DIR="fonts/widget";
private static final String INTERNAL_DIR="widget_fonts";
private static final String CUSTOM_FILE_PREFIX="c_";

private static final Map<String,Typeface> CACHE=new HashMap<String,Typeface>();
private static final Map<String,String> NAME_CACHE=new HashMap<String,String>();
private static final int MAX_NAME_FONT_BYTES=16*1024*1024;
// A browsed font file bigger than this is refused (nobody needs a 100 MB font in the app's storage)
private static final long MAX_IMPORT_FONT_BYTES=20L*1024L*1024L;

// A font that could not be loaded is not tried (and logged) again for a minute: the widgets ask for their fonts on every update
private static final Map<String,Long> FAILED=new HashMap<String,Long>();
private static final long FAILED_RETRY_MS=60000L;

private static boolean isFontName(String name){
if(name==null){
return false;
}
String n=name.toLowerCase(java.util.Locale.US);
return n.endsWith(".ttf")||n.endsWith(".otf");
}

private static File internalDir(Context context){
File dir=new File(context.getFilesDir(),INTERNAL_DIR);

if(!dir.exists()){
dir.mkdirs();
}

return dir;
}

/** File names (with extension) of the prepared fonts, sorted. */
public static List<String> listPreparedFonts(Context context){
List<String> names=new ArrayList<String>();

try{
String[] assets=context.getAssets().list(ASSET_DIR);

if(assets!=null){
for(String a:assets){
if(isFontName(a)&&!containsIgnoreCase(names,a)){
names.add(a);
}
}
}
}catch(Exception ignored){}

Collections.sort(names,new Comparator<String>(){
@Override
public int compare(String a,String b){
return a.compareToIgnoreCase(b);
}
});

return names;
}

private static boolean containsIgnoreCase(List<String> list,String value){
for(String s:list){
if(s.equalsIgnoreCase(value)){
return true;
}
}
return false;
}

/** Name to show for a font spec. */
public static String displayName(String spec){
if(spec==null||spec.length()==0){
return "Default";
}

String name=spec;

if(spec.startsWith(PREFIX_PREPARED)){
name=spec.substring(PREFIX_PREPARED.length());
}else if(spec.startsWith(PREFIX_CUSTOM)){
name=spec.substring(PREFIX_CUSTOM.length());

if(name.startsWith(CUSTOM_FILE_PREFIX)){
name=name.substring(CUSTOM_FILE_PREFIX.length());
}
}

int dot=name.lastIndexOf('.');

if(dot>0){
name=name.substring(0,dot);
}

return name;
}

/** The real name written inside the font file (falls back to the file name). */
public static synchronized String realName(Context context,String spec){
if(spec==null||spec.length()==0){
return "Default";
}

String cached=NAME_CACHE.get(spec);

if(cached!=null){
return cached;
}

String name=null;

try{
byte[] data=readFontBytes(context,spec);

if(data!=null){
name=parseFontName(data);
}
}catch(Exception ignored){}

if(name==null||name.trim().length()==0){
name=displayName(spec);
}

name=name.trim();
NAME_CACHE.put(spec,name);

return name;
}

private static byte[] readFontBytes(Context context,String spec)throws Exception{
InputStream in=null;

try{
if(spec.startsWith(PREFIX_PREPARED)){
in=context.getAssets().open(ASSET_DIR+"/"+spec.substring(PREFIX_PREPARED.length()));
}else if(spec.startsWith(PREFIX_CUSTOM)){
File f=new File(internalDir(context),spec.substring(PREFIX_CUSTOM.length()));

if(!f.isFile()){
return null;
}

in=new java.io.FileInputStream(f);
}else{
return null;
}

java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
byte[] buffer=new byte[16384];
int read;
int total=0;

while((read=in.read(buffer))>0){
total+=read;

if(total>MAX_NAME_FONT_BYTES){
return null;
}

out.write(buffer,0,read);
}

return out.toByteArray();
}finally{
try{
if(in!=null){
in.close();
}
}catch(Exception ignored){}
}
}

private static int u16(byte[] d,int o){
return ((d[o]&0xFF)<<8)|(d[o+1]&0xFF);
}

private static long u32(byte[] d,int o){
return ((long)(d[o]&0xFF)<<24)|((d[o+1]&0xFF)<<16)|((d[o+2]&0xFF)<<8)|(d[o+3]&0xFF);
}

// Reads the "name" table of a .ttf / .otf file: full name first, then family names
private static String parseFontName(byte[] d){
if(d.length<12){
return null;
}

int numTables=u16(d,4);
long nameOffset=-1;

for(int i=0;i<numTables;i++){
int rec=12+i*16;

if(rec+16>d.length){
break;
}

if(d[rec]=='n'&&d[rec+1]=='a'&&d[rec+2]=='m'&&d[rec+3]=='e'){
nameOffset=u32(d,rec+8);
break;
}
}

if(nameOffset<0||nameOffset+6>d.length){
return null;
}

int base=(int)nameOffset;
int count=u16(d,base+2);
int stringOffset=u16(d,base+4);

int[] wanted={4,16,1};

for(int nameId:wanted){
String best=null;
int bestScore=-1;

for(int i=0;i<count;i++){
int rec=base+6+i*12;

if(rec+12>d.length){
break;
}

int platform=u16(d,rec);
int encoding=u16(d,rec+2);
int language=u16(d,rec+4);
int id=u16(d,rec+6);
int length=u16(d,rec+8);
int offset=u16(d,rec+10);

if(id!=nameId){
continue;
}

int start=base+stringOffset+offset;

if(start<0||length<=0||start+length>d.length){
continue;
}

String value=decodeName(d,start,length,platform,encoding);

if(value==null||value.trim().length()==0){
continue;
}

int score=platform==3?(language==0x0409?4:3):(platform==0?2:1);

if(score>bestScore){
bestScore=score;
best=value;
}
}

if(best!=null){
return best;
}
}

return null;
}

private static String decodeName(byte[] d,int start,int length,int platform,int encoding){
try{
if(platform==3||platform==0){
return new String(d,start,length,"UTF-16BE");
}

if(platform==1&&encoding==0){
return new String(d,start,length,"ISO-8859-1");
}
}catch(Exception ignored){}

return null;
}

/** The Typeface of a font spec, or null when the system font should be used (or the font can't be loaded). */
public static synchronized Typeface loadTypeface(Context context,String spec){
if(spec==null||spec.length()==0||context==null){
return null;
}

Typeface cached=CACHE.get(spec);

if(cached!=null){
return cached;
}

Long failedAt=FAILED.get(spec);

if(failedAt!=null&&SystemClock.elapsedRealtime()-failedAt.longValue()<FAILED_RETRY_MS){
return null;
}

Typeface tf=null;

try{
if(spec.startsWith(PREFIX_PREPARED)){
String name=spec.substring(PREFIX_PREPARED.length());

try{
tf=Typeface.createFromAsset(context.getAssets(),ASSET_DIR+"/"+name);
}catch(Exception e){
tf=null;
}
}else if(spec.startsWith(PREFIX_CUSTOM)){
File f=new File(internalDir(context),spec.substring(PREFIX_CUSTOM.length()));

if(f.isFile()){
tf=Typeface.createFromFile(f);
}
}
}catch(Exception e){
tf=null;
}

if(tf!=null){
CACHE.put(spec,tf);
FAILED.remove(spec);
}else{
FAILED.put(spec,Long.valueOf(SystemClock.elapsedRealtime()));
AppLog.w("[ERROR] [WidgetFonts] Could not load font \""+spec+"\"; the system font is used...");
}

return tf;
}

/** True if the font spec can be loaded. */
public static boolean isAvailable(Context context,String spec){
return loadTypeface(context,spec)!=null;
}

/** Copies a font the user browsed for into the app storage. Returns its spec, or null if it is not a usable font. */
public static synchronized String importCustomFont(Context context,Uri uri){
if(uri==null){
return null;
}

String displayName=null;
Cursor cursor=null;

try{
cursor=context.getContentResolver().query(uri,null,null,null,null);

if(cursor!=null&&cursor.moveToFirst()){
int index=cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME);

if(index>=0){
displayName=cursor.getString(index);
}
}
}catch(Exception ignored){
}finally{
if(cursor!=null){
cursor.close();
}
}

if(displayName==null||displayName.trim().length()==0){
displayName=uri.getLastPathSegment();
}

if(displayName==null||displayName.trim().length()==0){
displayName="font.ttf";
}

String safe=displayName.replaceAll("[^A-Za-z0-9._-]","_");

if(!isFontName(safe)){
safe=safe+".ttf";
}

String stored=CUSTOM_FILE_PREFIX+safe;
File target=new File(internalDir(context),stored);

// The font is copied to a temporary file first, so a bad or too big file never replaces a font that works
File temp=new File(internalDir(context),stored+".tmp");

InputStream in=null;
FileOutputStream out=null;

try{
in=context.getContentResolver().openInputStream(uri);

if(in==null){
return null;
}

out=new FileOutputStream(temp);

byte[] buffer=new byte[16384];
int read;
long total=0L;

while((read=in.read(buffer))>0){
total+=read;

if(total>MAX_IMPORT_FONT_BYTES){
throw new java.io.IOException("The font file is bigger than 20 MB");
}

out.write(buffer,0,read);
}

out.flush();
}catch(Exception e){
AppLog.w("[ERROR] [WidgetFonts] Could not copy the browsed font: "+e+"...");
temp.delete();
return null;
}finally{
try{
if(in!=null){
in.close();
}
}catch(Exception ignored){}

try{
if(out!=null){
out.close();
}
}catch(Exception ignored){}
}

// It has to be a font before it takes the place of anything
try{
Typeface.createFromFile(temp);
}catch(Throwable t){
AppLog.w("[ERROR] [WidgetFonts] The browsed file is not a usable font: "+t+"...");
temp.delete();
return null;
}

if(!temp.renameTo(target)){
target.delete();

if(!temp.renameTo(target)){
AppLog.w("[ERROR] [WidgetFonts] Could not store the browsed font");
temp.delete();
return null;
}
}

String spec=PREFIX_CUSTOM+stored;
CACHE.remove(spec);
NAME_CACHE.remove(spec);
FAILED.remove(spec);

if(loadTypeface(context,spec)==null){
target.delete();
return null;
}

return spec;
}

/** Width in px of the bitmap renderText draws for this text (padding included), without any shrinking. */
public static int measureWidthPx(String text,Typeface typeface,float sizePx){
TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);

if(typeface!=null){
paint.setTypeface(typeface);
}

paint.setTextSize(sizePx);
int pad=Math.max(1,Math.round(sizePx*0.05f));
return (int)Math.ceil(paint.measureText(text))+2*pad;
}

/**
 * The size (px) at which the widest of the sample texts fits maxWidthPx (the same rule renderText uses to shrink a
 * text). Texts that are drawn at the size this returns all have the same size, however wide each one is.
 */
public static float fitSizePx(String[] samples,Typeface typeface,float sizePx,int maxWidthPx){
if(samples==null||sizePx<1f||maxWidthPx<=0){
return sizePx;
}

TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);

if(typeface!=null){
paint.setTypeface(typeface);
}

paint.setTextSize(sizePx);

float firstPad=Math.max(1,Math.round(sizePx*0.05f));
float target=Math.max(1f,maxWidthPx-2f*firstPad);
float widest=0f;

for(int i=0;i<samples.length;i++){
widest=Math.max(widest,paint.measureText(samples[i]));
}

if(widest>target){
return Math.max(4f,sizePx*target/widest*0.98f);
}

return sizePx;
}

/**
 * Draws text into a bitmap using the given font.
 * Texts wider than maxWidthPx are shrunk (shrinkToFit) or wrapped/cut with "..." (otherwise).
 */
public static Bitmap renderText(
String text,
Typeface typeface,
float sizePx,
int color,
int maxWidthPx,
int maxLines,
boolean shrinkToFit
){
if(text==null||text.length()==0||sizePx<1f){
return Bitmap.createBitmap(1,1,Bitmap.Config.ARGB_8888);
}

TextPaint paint=new TextPaint(Paint.ANTI_ALIAS_FLAG);
paint.setColor(color);

if(typeface!=null){
paint.setTypeface(typeface);
}

paint.setTextSize(sizePx);

if(shrinkToFit&&maxWidthPx>0){
float firstPad=Math.max(1,Math.round(sizePx*0.05f));
float target=Math.max(1f,maxWidthPx-2f*firstPad);
float width=paint.measureText(text);

if(width>target){
paint.setTextSize(Math.max(4f,sizePx*target/width*0.98f));
}
}

int pad=Math.max(1,Math.round(paint.getTextSize()*0.05f));
int available=maxWidthPx>0?Math.max(1,maxWidthPx-2*pad):0;

List<String> lines=new ArrayList<String>();

if(available<=0||paint.measureText(text)<=available){
lines.add(text);
}else if(maxLines<=1||shrinkToFit){
lines.add(TextUtils.ellipsize(text,paint,available,TextUtils.TruncateAt.END).toString());
}else{
wrap(text,paint,available,maxLines,lines);
}

Paint.FontMetrics fm=paint.getFontMetrics();
int lineHeight=(int)Math.ceil(fm.descent-fm.ascent);

float widest=0f;

for(String line:lines){
widest=Math.max(widest,paint.measureText(line));
}

int width=Math.max(1,(int)Math.ceil(widest)+2*pad);
int height=Math.max(1,lineHeight*lines.size());

Bitmap bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
Canvas canvas=new Canvas(bitmap);

for(int i=0;i<lines.size();i++){
String line=lines.get(i);
float x=(width-paint.measureText(line))/2f;
float baseline=i*lineHeight-fm.ascent;
canvas.drawText(line,x,baseline,paint);
}

return bitmap;
}

private static void wrap(String text,TextPaint paint,int available,int maxLines,List<String> out){
String[] words=text.trim().split("\\s+");
StringBuilder current=new StringBuilder();
int index=0;

while(index<words.length){
String word=words[index];
String candidate=current.length()==0?word:current+" "+word;

if(paint.measureText(candidate)<=available){
current.setLength(0);
current.append(candidate);
index++;
continue;
}

if(current.length()==0){
// A single word that is too wide for a whole line
out.add(TextUtils.ellipsize(word,paint,available,TextUtils.TruncateAt.END).toString());
index++;
}else{
out.add(current.toString());
current.setLength(0);
}

if(out.size()==maxLines){
break;
}
}

if(out.size()<maxLines&&current.length()>0){
out.add(current.toString());
index=words.length;
}

if(out.size()>=maxLines&&index<words.length){
// Not everything fits: finish the last line with "..."
StringBuilder rest=new StringBuilder(out.get(maxLines-1));

for(int i=index;i<words.length;i++){
rest.append(' ').append(words[i]);
}

while(out.size()>maxLines){
out.remove(out.size()-1);
}

out.set(maxLines-1,TextUtils.ellipsize(rest.toString(),paint,available,TextUtils.TruncateAt.END).toString());
}
}

}
