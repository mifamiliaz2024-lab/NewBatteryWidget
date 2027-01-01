package com.mifamiliaz.nbw3;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * VIEW MOST RECENT LOG FILE: turns one raw log file into a compact HTML page (newest entry first,
 * every entry numbered and color coded, errors counted).
 *
 * A log line looks like  "2026-11-12 10:20:30.420 [INFO] [ExtraSettings] Extra app settings saved..."
 * and AppLog follows every entry with an empty line. Empty lines are skipped (they are not
 * numbered); a line that does not start with a time stamp is added to the entry before it.
 *
 * This class uses no Android classes on purpose.
 */
public final class LogReport{

/** Entries drawn in the report (the newest ones). The counts in the header still cover the whole file. */
public static final int MAX_SHOWN_ENTRIES=3000;

private static final int SNIPPET_LENGTH=140;

// 2026-11-12 10:20:30.420 [INFO] rest
private static final Pattern ENTRY_START=Pattern.compile(
"^(\\d{4}-\\d{2}-\\d{2}) (\\d{2}:\\d{2}:\\d{2})(?:\\.(\\d{1,3}))? \\[([A-Za-z]+)\\]\\s?(.*)$"
);

private LogReport(){
}

/** What was written: the counts for the log message and for the toast. */
public static final class Result{
public File file;
public int entries;
public int errors;
public int warnings;
public int shown;
}

private static final class Entry{
int number;
String date="";
String time="";
String level="";
String tag="";
String text="";
boolean error;
boolean warn;
}

/** Reads logFile and writes the HTML report to reportFile. */
public static Result build(File logFile,File reportFile) throws Exception{
long rawSize=logFile.length();

ArrayList<Entry> entries=readEntries(logFile);

int errors=0;
int warnings=0;
Entry lastError=null;

for(int i=0;i<entries.size();i++){
Entry e=entries.get(i);

if(e.error){
errors++;
lastError=e;
}else if(e.warn){
warnings++;
}
}

int total=entries.size();
int firstShown=Math.max(0,total-MAX_SHOWN_ENTRIES);
int shown=total-firstShown;

BufferedWriter out=new BufferedWriter(
new OutputStreamWriter(new FileOutputStream(reportFile),"UTF-8"),
32*1024
);

try{
writeHead(out);

out.write("<body>\n<div class=\"hd\">\n");
out.write("<h1>"+escape(logFile.getName())+"</h1>\n");
out.write("<div class=\"st\">");
out.write("<span>Generated <b>"+escape(new SimpleDateFormat("yyyy-MM-dd HH:mm:ss",Locale.US).format(new Date()))+"</b></span>");
out.write("<span>Raw size <b>"+formatSize(rawSize)+"</b> ("+rawSize+" bytes)</span>");
out.write("<span>Entries <b>"+total+"</b></span>");
out.write("<span>Errors <b class=\""+(errors>0?"bad":"ok")+"\">"+errors+"</b></span>");

if(warnings>0){
out.write("<span>Warnings <b class=\"wrn\">"+warnings+"</b></span>");
}

out.write("</div>\n");

if(lastError!=null){
boolean linked=lastError.number>firstShown;

out.write("<div class=\"last\"><b>Last error</b> #"+lastError.number+" &middot; "
+escape(lastError.date+" "+lastError.time)+"<br>");

String snippet=snippet(lastError);

if(linked){
out.write("<a href=\"#e"+lastError.number+"\">"+escape(snippet)+"</a>");
}else{
out.write(escape(snippet));
}

out.write("</div>\n");
}else{
out.write("<div class=\"none\">No errors in this log file.</div>\n");
}

if(firstShown>0){
out.write("<div class=\"note\">Showing the newest "+shown+" of "+total+" entries.</div>\n");
}

out.write("</div>\n");

if(total==0){
out.write("<div class=\"note\">This log file has no entries.</div>\n");
}

String lastDate=null;

// Newest first
for(int i=total-1;i>=firstShown;i--){
Entry e=entries.get(i);

if(e.date.length()>0&&!e.date.equals(lastDate)){
out.write("<div class=\"day\">"+escape(e.date)+"</div>\n");
lastDate=e.date;
}

String cls=e.error?"e er":(e.warn?"e wn":"e in");

out.write("<div class=\""+cls+"\" id=\"e"+e.number+"\">");
out.write("<div class=\"mt\"><span class=\"n\">#"+e.number+"</span> ");

if(e.time.length()>0){
out.write("<span class=\"t\">"+escape(e.time)+"</span> ");
}

if(e.level.length()>0){
out.write("<span class=\"lv\">"+escape(e.level)+"</span> ");
}

if(e.tag.length()>0){
out.write("<span class=\"tag c"+tagColor(e.tag)+"\">"+escape(e.tag)+"</span>");
}

out.write("</div><div class=\"m\">"+escape(e.text)+"</div></div>\n");
}

out.write("</body>\n</html>\n");
out.flush();
}finally{
try{
out.close();
}catch(Exception ignored){
}
}

Result result=new Result();
result.file=reportFile;
result.entries=total;
result.errors=errors;
result.warnings=warnings;
result.shown=shown;
return result;
}

// ===================== Reading =====================

private static ArrayList<Entry> readEntries(File logFile) throws Exception{
ArrayList<Entry> entries=new ArrayList<Entry>();

BufferedReader reader=new BufferedReader(
new InputStreamReader(new FileInputStream(logFile),"UTF-8"),
32*1024
);

try{
String line;
boolean first=true;
Entry current=null;

while((line=reader.readLine())!=null){
if(first){
first=false;

// A byte order mark at the start of the file is not part of the first line
if(line.length()>0&&line.charAt(0)=='\uFEFF'){
line=line.substring(1);
}
}

if(line.trim().length()==0){
continue;
}

Matcher m=ENTRY_START.matcher(line);

if(m.matches()){
current=new Entry();
current.number=entries.size()+1;
current.date=m.group(1);
current.time=m.group(2)+(m.group(3)!=null?"."+m.group(3):"");
current.level=m.group(4).toUpperCase(Locale.US);

String rest=m.group(5);

// "[Tag] message..."
if(rest.startsWith("[")){
int close=rest.indexOf(']');

if(close>1){
current.tag=rest.substring(1,close);
rest=rest.substring(close+1);

if(rest.startsWith(" ")){
rest=rest.substring(1);
}
}
}

current.text=rest;

current.error=current.level.equals("ERROR")
||current.level.equals("FATAL")
||current.level.equals("SEVERE");

current.warn=current.level.equals("WARN")||current.level.equals("WARNING");

entries.add(current);

}else if(current!=null){
// Second line of the same entry
current.text=current.text+"\n"+line;
}else{
// Text before the first time stamp: kept as an entry of its own
current=new Entry();
current.number=entries.size()+1;
current.text=line;
entries.add(current);
}
}
}finally{
try{
reader.close();
}catch(Exception ignored){
}
}

return entries;
}

// ===================== Writing =====================

private static void writeHead(BufferedWriter out) throws Exception{
out.write("<!DOCTYPE html>\n<html lang=\"en\">\n<head>\n");
out.write("<meta charset=\"UTF-8\">\n");
out.write("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">\n");
out.write("<title>Log report</title>\n<style>\n");
out.write("*{box-sizing:border-box}\n");
out.write("body{margin:0;padding:8px;background:#0b1620;color:#e6eef5;font:12px/1.35 -apple-system,'Segoe UI',Roboto,Arial,sans-serif}\n");
out.write(".hd{background:#163047;border:1px solid #29465e;border-radius:10px;padding:8px 10px;margin-bottom:8px}\n");
out.write("h1{margin:0 0 5px;font-size:14px;color:#18c8d0;overflow-wrap:anywhere}\n");
out.write(".st{display:flex;flex-wrap:wrap;gap:3px 14px;color:#d5e2ee}\n");
out.write(".st b{color:#fff}\n");
out.write(".st b.bad{color:#ff8a80}\n");
out.write(".st b.ok{color:#81c784}\n");
out.write(".st b.wrn{color:#ffb74d}\n");
out.write(".last{margin-top:7px;padding:5px 8px;background:#3a1a1e;border-left:3px solid #ff5252;border-radius:6px;color:#ffd0cc;overflow-wrap:anywhere}\n");
out.write(".last a{color:#ffd0cc}\n");
out.write(".none{margin-top:7px;color:#81c784}\n");
out.write(".note{margin-top:6px;color:#8fa7ba}\n");
out.write(".day{margin:9px 2px 3px;color:#8fa7ba;font-size:11px;letter-spacing:.6px}\n");
out.write(".e{margin:0 0 3px;padding:3px 7px;border-left:3px solid #3598db;border-radius:4px;background:#102333}\n");
out.write(".e.wn{border-left-color:#ffb74d;background:#2b2312}\n");
out.write(".e.er{border-left-color:#ff5252;background:#3a1a1e}\n");
out.write(".mt{font-size:11px;color:#8fa7ba}\n");
out.write(".n{color:#6f8aa0}\n");
out.write(".t{color:#8fa7ba}\n");
out.write(".lv{color:#3598db;font-weight:bold}\n");
out.write(".wn .lv{color:#ffb74d}\n");
out.write(".er .lv{color:#ff5252}\n");
out.write(".tag{font-weight:bold}\n");
out.write(".c0{color:#18c8d0}.c1{color:#81c784}.c2{color:#b39ddb}.c3{color:#f48fb1}.c4{color:#fff176}.c5{color:#ffab91}\n");
out.write(".m{margin-top:1px;color:#e6eef5;white-space:pre-wrap;overflow-wrap:anywhere}\n");
out.write(".er .m{color:#ffd0cc}\n");
out.write(".wn .m{color:#ffe0a8}\n");
out.write("</style>\n</head>\n");
}

private static String snippet(Entry e){
String text=(e.tag.length()>0?"["+e.tag+"] ":"")+e.text.replace('\n',' ');

if(text.length()>SNIPPET_LENGTH){
text=text.substring(0,SNIPPET_LENGTH)+"...";
}

return text;
}

// The same tag always gets the same one of six colors
private static int tagColor(String tag){
return (tag.hashCode()&0x7FFFFFFF)%6;
}

private static String formatSize(long bytes){
if(bytes<1024L){
return bytes+" B";
}

if(bytes<1024L*1024L){
return String.format(Locale.US,"%.1f KB",bytes/1024.0);
}

return String.format(Locale.US,"%.2f MB",bytes/(1024.0*1024.0));
}

private static String escape(String text){
if(text==null){
return "";
}

StringBuilder out=new StringBuilder(text.length()+16);

for(int i=0;i<text.length();i++){
char c=text.charAt(i);

switch(c){
case '&':
out.append("&amp;");
break;
case '<':
out.append("&lt;");
break;
case '>':
out.append("&gt;");
break;
case '"':
out.append("&quot;");
break;
default:
out.append(c);
}
}

return out.toString();
}

}
