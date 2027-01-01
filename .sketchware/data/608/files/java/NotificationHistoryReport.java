package com.mifamiliaz.nbw3;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;

import java.io.BufferedWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * GENERATE REPORT: writes ALL records of the history (the page filters are ignored) into one
 * HTML file. Records are grouped by app (apps sorted by name, records newest first), all text is
 * HTML-escaped, and pictures are not included.
 *
 * The file is written record by record, so even a very large history does not need much memory.
 */
public final class NotificationHistoryReport{

private NotificationHistoryReport(){
}

/** notification_history_2026-11-11_14-30-05.html */
public static String suggestedName(){
return "notification_history_"
+new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss",Locale.US).format(new Date())
+".html";
}

/** Writes the report to the place the user picked. Returns the number of records written. */
public static int writeTo(Context context,Uri uri) throws Exception{
NotificationHistoryDb db=NotificationHistoryDb.get(context);
ArrayList<NotificationHistoryDb.Group> groups=db.reportGroups();

long total=0;

for(int i=0;i<groups.size();i++){
total+=groups.get(i).count;
}

OutputStream stream=null;

try{
stream=context.getContentResolver().openOutputStream(uri,"wt");
}catch(Exception e){
stream=null;
}

if(stream==null){
stream=context.getContentResolver().openOutputStream(uri,"w");
}

if(stream==null){
throw new java.io.IOException("Could not open the file");
}

SimpleDateFormat format=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US);
BufferedWriter out=new BufferedWriter(new OutputStreamWriter(stream,"UTF-8"),64*1024);
int written=0;

try{
out.write("<!DOCTYPE html>\n");
out.write("<html lang=\"en\">\n<head>\n");
out.write("<meta charset=\"UTF-8\">\n");
out.write("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
out.write("<title>Notification History Report</title>\n");
out.write("<style>\n");
out.write("*{box-sizing:border-box}\n");
out.write("body{margin:0;padding:14px;background:#0b1620;color:#e6eef5;font-family:-apple-system,'Segoe UI',Roboto,Arial,sans-serif;font-size:15px;line-height:1.45}\n");
out.write("header{background:#163047;border:1px solid #29465e;border-radius:14px;padding:14px 16px;margin-bottom:16px}\n");
out.write("h1{margin:0 0 6px;font-size:22px;color:#18c8d0}\n");
out.write(".meta{margin:2px 0;color:#d5e2ee;font-size:14px}\n");
out.write("section.app{margin-bottom:22px}\n");
out.write("h2{margin:0 0 8px;padding:10px 14px;background:#163047;border:1px solid #29465e;border-left:4px solid #18c8d0;border-radius:10px;font-size:17px;color:#fff;overflow-wrap:anywhere}\n");
out.write("h2 .pkg{display:block;font-size:12px;font-weight:normal;color:#8fa7ba}\n");
out.write("h2 .count{display:block;font-size:12px;font-weight:normal;color:#18c8d0}\n");
out.write(".rec{background:#102333;border:1px solid #29465e;border-radius:10px;padding:10px 14px;margin:0 0 8px}\n");
out.write(".time{font-size:12px;color:#8fa7ba}\n");
out.write(".badge{display:inline-block;margin-left:6px;padding:1px 8px;border-radius:10px;background:#26325b;border:1px solid #18c8d0;color:#18c8d0;font-size:11px}\n");
out.write(".title{margin-top:4px;font-weight:bold;color:#fff;white-space:pre-wrap;overflow-wrap:anywhere}\n");
out.write(".text{margin-top:2px;color:#d5e2ee;white-space:pre-wrap;overflow-wrap:anywhere}\n");
out.write("</style>\n</head>\n<body>\n");

out.write("<header>\n");
out.write("<h1>Notification History Report</h1>\n");
out.write("<p class=\"meta\">Generated: "+escape(format.format(new Date()))+"</p>\n");
out.write("<p class=\"meta\">Total records: "+total+" &middot; Apps: "+groups.size()+"</p>\n");
out.write("</header>\n");

for(int g=0;g<groups.size();g++){
NotificationHistoryDb.Group group=groups.get(g);

out.write("<section class=\"app\">\n");
out.write("<h2>"+escape(group.name)
+"<span class=\"pkg\">"+escape(group.pkg)+"</span>"
+"<span class=\"count\">"+group.count+(group.count==1?" record":" records")+"</span></h2>\n");

Cursor cursor=db.openRecordsOfApp(group.pkg);

try{
while(cursor.moveToNext()){
NotificationHistoryDb.Record r=NotificationHistoryDb.recordFromCursor(cursor);

String body=r.bigText.length()>0?r.bigText:r.text;

out.write("<article class=\"rec\">\n");
out.write("<div class=\"time\">"+escape(format.format(new Date(r.posted))));

if(r.kind==NotificationHistoryDb.KIND_ONGOING_FIRST){
out.write("<span class=\"badge\">Ongoing (first seen)</span>");
}else if(r.kind==NotificationHistoryDb.KIND_ONGOING_LATEST){
out.write("<span class=\"badge\">Ongoing (latest)</span>");
}

out.write("</div>\n");

if(r.title.length()>0){
out.write("<div class=\"title\">"+escape(r.title)+"</div>\n");
}

if(body.length()>0){
out.write("<div class=\"text\">"+escape(body)+"</div>\n");
}

out.write("</article>\n");
written++;
}
}finally{
cursor.close();
}

out.write("</section>\n");
}

out.write("</body>\n</html>\n");
out.flush();
}finally{
try{
out.close();
}catch(Exception ignored){
}
}

return written;
}

/** Makes any notification text safe to put inside the page. */
static String escape(String value){
if(value==null){
return "";
}

StringBuilder sb=new StringBuilder(value.length()+16);

for(int i=0;i<value.length();i++){
char c=value.charAt(i);

switch(c){
case '&':
sb.append("&amp;");
break;
case '<':
sb.append("&lt;");
break;
case '>':
sb.append("&gt;");
break;
case '"':
sb.append("&quot;");
break;
case '\'':
sb.append("&#39;");
break;
default:
// Control characters other than new line and tab are dropped
if(c<0x20&&c!='\n'&&c!='\t'&&c!='\r'){
break;
}

sb.append(c);
}
}

return sb.toString();
}
}
