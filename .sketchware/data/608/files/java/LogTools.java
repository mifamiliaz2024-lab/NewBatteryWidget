package com.mifamiliaz.nbw3;

import android.content.Context;
import android.net.Uri;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** What the buttons of the Application Logs card do: describe, zip and delete the log files. */
public final class LogTools{

private LogTools(){}

/** "Current log file: 12.4 KB (20261110 @ 105132)" */
public static String describeCurrentLog(){
File file=AppLog.getCurrentLogFile();

if(file==null||!file.isFile()){
return "Current log file: none yet";
}

String modified=new SimpleDateFormat("yyyyMMdd @ HHmmss",Locale.US).format(new Date(file.lastModified()));

return "Current log file: "+formatSize(file.length())+" ("+modified+").";
}

public static String formatSize(long bytes){
if(bytes<1024L){
return bytes+" B";
}

if(bytes<1024L*1024L){
return String.format(Locale.US,"%.1f KB",bytes/1024.0);
}

return String.format(Locale.US,"%.2f MB",bytes/(1024.0*1024.0));
}

public static boolean hasLogs(){
File dir=AppLog.getLogDirectory();

return dir!=null&&dir.isDirectory()&&!collectFiles(dir,dir.getName(),new ArrayList<String[]>()).isEmpty();
}

/** Name offered when the user saves the zip, like nbw3_logs_20261110_105132.zip */
public static String suggestedZipName(){
File dir=AppLog.getLogDirectory();

String base=dir!=null?dir.getName():"logs";

return base+"_"+new SimpleDateFormat("yyyyMMdd_HHmmss",Locale.US).format(new Date())+".zip";
}

/** Zips the whole log folder (previous logs included) into the place the user picked. Returns the number of files. */
public static int zipLogsTo(Context context,Uri destination)throws Exception{
File dir=AppLog.getLogDirectory();

if(dir==null||!dir.isDirectory()){
throw new IllegalStateException("The log folder does not exist");
}

List<String[]> entries=collectFiles(dir,dir.getName(),new ArrayList<String[]>());

OutputStream raw=context.getContentResolver().openOutputStream(destination);

if(raw==null){
throw new IllegalStateException("Could not open the chosen file");
}

int written=0;
ZipOutputStream zip=new ZipOutputStream(raw);

try{
byte[] buffer=new byte[16384];

for(String[] entry:entries){
File file=new File(entry[0]);

if(!file.isFile()){
continue;
}

BufferedInputStream in=null;

try{
in=new BufferedInputStream(new FileInputStream(file));

zip.putNextEntry(new ZipEntry(entry[1]));

int read;

while((read=in.read(buffer))>0){
zip.write(buffer,0,read);
}

zip.closeEntry();
written++;
}catch(Exception e){
// A file that disappeared or is being rotated: skip it
}finally{
try{
if(in!=null){
in.close();
}
}catch(Exception ignored){}
}
}

zip.finish();
}finally{
try{
zip.close();
}catch(Exception ignored){}
}

return written;
}

// Each item: {absolute path, path inside the zip}
private static List<String[]> collectFiles(File dir,String prefix,List<String[]> out){
File[] files=dir.listFiles();

if(files==null){
return out;
}

for(File f:files){
if(f.isDirectory()){
collectFiles(f,prefix+"/"+f.getName(),out);
}else if(f.isFile()){
out.add(new String[]{f.getAbsolutePath(),prefix+"/"+f.getName()});
}
}

return out;
}

}
