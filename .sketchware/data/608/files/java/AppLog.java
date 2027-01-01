package com.mifamiliaz.nbw3;

import android.content.Context;
import android.os.Environment;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public final class AppLog{

private static final Object LOCK=new Object();

public static boolean LOGCAT_ENABLED=false;

private static Context applicationContext;
private static String appCode;
private static File logDirectory;
private static File previousLogDirectory;
private static boolean initialized=false;

// Reused while LOCK is held (only w() and writeToFile() use them), so no formatter is built per line
private static final SimpleDateFormat DAY_FORMAT=new SimpleDateFormat("yyyy-MM-dd",Locale.US);
private static final SimpleDateFormat TIMESTAMP_FORMAT=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS",Locale.US);

// The file being written to. The log folders are only listed and rotated when it changes
// (new day, first line, folder changed) or when a log limit in Extra App Settings changes
private static String activeFileName=null;
private static File activeLogFile=null;
private static int activeMaxCurrent=-1;
private static int activeMaxPrevious=-1;

private AppLog(){
}

public static void init(Context context){

if(context==null){
return;
}

synchronized(LOCK){

if(initialized){
return;
}

try{

applicationContext=context.getApplicationContext();

appCode=getAppCode(
applicationContext
);

chooseLogDirectory();

initialized=true;

}catch(Exception ignored){
}
}
}

/** Full path of the folder the log files are written to (null until it has been chosen). */
public static String getLogDirectoryPath(){

synchronized(LOCK){

return logDirectory==null
?null
:logDirectory.getAbsolutePath();
}
}

/** The folder the log files are written to (null until it has been chosen). */
public static File getLogDirectory(){

synchronized(LOCK){

return logDirectory;
}
}

/** Today's log file (it may not exist yet), or null if the log folder is not known yet. */
public static File getCurrentLogFile(){

synchronized(LOCK){

if(logDirectory==null||appCode==null){
return null;
}

String date=
new SimpleDateFormat(
"yyyy-MM-dd",
Locale.US
).format(
new Date()
);

return new File(
logDirectory,
appCode+"_"+date+".log.TXT"
);
}
}

/** Deletes everything inside the log folder (the folder itself stays). Returns how many files were deleted. */
public static int deleteAllLogFiles(){

synchronized(LOCK){

if(logDirectory==null){
return 0;
}

activeFileName=null;
activeLogFile=null;

return deleteContents(logDirectory);
}
}

private static int deleteContents(File directory){

int count=0;

File[] files=directory.listFiles();

if(files==null){
return 0;
}

for(File file:files){

if(file.isDirectory()){

count+=deleteContents(file);
file.delete();

}else if(file.delete()){

count++;
}
}

return count;
}

public static void reinit(Context context){

synchronized(LOCK){

try{

if(applicationContext==null){

if(context==null){
return;
}

applicationContext=context.getApplicationContext();
}

if(applicationContext==null){
return;
}

if(appCode==null){
appCode=getAppCode(applicationContext);
}

File oldDirectory=logDirectory;

chooseLogDirectory();

initialized=true;

if(
oldDirectory!=null&&
logDirectory!=null&&
!oldDirectory.getAbsolutePath().equals(
logDirectory.getAbsolutePath()
)
){

migrateCurrentLogs(
oldDirectory,
logDirectory
);

w(
"[INFO] [AppLog] Log directory changed from "+
oldDirectory.getAbsolutePath()+
" to "+
logDirectory.getAbsolutePath()
);

}else if(logDirectory!=null){

w(
"[INFO] [AppLog] Log directory re-checked; still using "+
logDirectory.getAbsolutePath()
);
}

}catch(Exception ignored){
}
}
}

public static void w(String message){

if(message==null){
message="null";
}

synchronized(LOCK){

try{

if(applicationContext!=null){
ExtraSettings.init(applicationContext);
}

String formattedMessage=
formatMessage(message);

String line=
getTimestamp()+
" "+
formattedMessage;

// Enable Logging in Extra App Settings: when off nothing is written to the log files
if(ExtraSettings.isLoggingEnabled()){
writeToFile(line);
}

if(LOGCAT_ENABLED){

try{

Log.d(
getAppCodeForLogcat(),
formattedMessage
);

}catch(Exception ignored){
}
}

}catch(Exception ignored){
}
}
}

private static String formatMessage(
String message
){

if(message==null){
message="null";
}

message=message.trim();

if(
message.endsWith("...")
){

return message;
}

return message+"...";
}

private static void writeToFile(
String line
){

try{

if(applicationContext==null){
return;
}

if(!initialized){

appCode=getAppCode(
applicationContext
);

chooseLogDirectory();

initialized=true;
}

if(logDirectory==null){
return;
}

DAY_FORMAT.setTimeZone(TimeZone.getDefault());

String filename=
appCode+
"_"+DAY_FORMAT.format(new Date())+
".log.TXT";

byte[] data=(line+"\n\n").getBytes("UTF-8");

// Second attempt: if the log folder was deleted while the app ran, it is created again
for(int attempt=0;attempt<2;attempt++){

int maxCurrent=ExtraSettings.getMaxCurrentLogFiles();
int maxPrevious=ExtraSettings.getMaxPreviousLogFiles();

boolean prepared=false;

if(
activeLogFile==null||
!filename.equals(activeFileName)||
maxCurrent!=activeMaxCurrent||
maxPrevious!=activeMaxPrevious
){

if(!logDirectory.exists()){

if(!logDirectory.mkdirs()){
return;
}
}

if(previousLogDirectory==null){

previousLogDirectory=new File(
logDirectory,
"prev_logs"
);
}

if(!previousLogDirectory.exists()){
previousLogDirectory.mkdirs();
}

rotateCurrentLogs();

activeFileName=filename;
activeLogFile=new File(
logDirectory,
filename
);
activeMaxCurrent=maxCurrent;
activeMaxPrevious=maxPrevious;

prepared=true;
}

try{

FileOutputStream output=
new FileOutputStream(
activeLogFile,
true
);

try{

output.write(data);

}finally{

try{
output.close();
}catch(Exception ignored){
}
}

if(prepared){
rotatePreviousLogs();
}

return;

}catch(Exception writeFailed){

// Check the folders again on the next attempt
activeLogFile=null;
activeFileName=null;
}
}

}catch(Exception ignored){
}
}

private static void chooseLogDirectory(){

activeFileName=null;
activeLogFile=null;

try{

File documents=
Environment.getExternalStoragePublicDirectory(
Environment.DIRECTORY_DOCUMENTS
);

if(documents!=null){

File publicLogs=
new File(
documents,
appCode+"_logs"
);

if(canUseDirectory(publicLogs)){

logDirectory=publicLogs;

previousLogDirectory=
new File(
logDirectory,
"prev_logs"
);

return;
}
}

}catch(Exception ignored){
}

try{

File externalDirectory=
applicationContext.getExternalFilesDir(null);

if(externalDirectory!=null){

File fallbackLogs=
new File(
externalDirectory,
"logs"
);

if(!fallbackLogs.exists()){
fallbackLogs.mkdirs();
}

if(fallbackLogs.exists()){

logDirectory=fallbackLogs;

previousLogDirectory=
new File(
logDirectory,
"prev_logs"
);
}
}

}catch(Exception ignored){
}
}

private static boolean canUseDirectory(
File directory
){

try{

if(directory==null){
return false;
}

if(!directory.exists()){

if(!directory.mkdirs()){
return false;
}
}

if(!directory.isDirectory()){
return false;
}

File testFile=
new File(
directory,
".nbw3_log_test"
);

FileOutputStream output=
new FileOutputStream(
testFile
);

output.write(
"test".getBytes("UTF-8")
);

output.flush();
output.close();

testFile.delete();

return true;

}catch(Exception e){

return false;
}
}

private static void rotateCurrentLogs(){

try{

if(
logDirectory==null||
previousLogDirectory==null
){
return;
}

File[] files=
logDirectory.listFiles();

if(files==null){
return;
}

List<File> logFiles=
new ArrayList<File>();

for(File file:files){

if(
file==null||
!file.isFile()
){
continue;
}

String name=
file.getName();

if(
name.startsWith(appCode+"_")&&
name.endsWith(".log.TXT")
){

logFiles.add(file);
}
}

if(
logFiles.size()<=
ExtraSettings.getMaxCurrentLogFiles()
){
return;
}

Collections.sort(
logFiles,
new Comparator<File>(){
@Override
public int compare(
File first,
File second
){

return Long.compare(
second.lastModified(),
first.lastModified()
);
}
}
);

for(
int i=ExtraSettings.getMaxCurrentLogFiles();
i<logFiles.size();
i++
){

File oldFile=
logFiles.get(i);

File destination=
new File(
previousLogDirectory,
oldFile.getName()
);

moveFile(
oldFile,
destination
);
}

}catch(Exception ignored){
}
}

private static void rotatePreviousLogs(){

try{

if(previousLogDirectory==null){
return;
}

File[] files=
previousLogDirectory.listFiles();

if(files==null){
return;
}

List<File> logFiles=
new ArrayList<File>();

for(File file:files){

if(
file==null||
!file.isFile()
){
continue;
}

String name=
file.getName();

if(
name.startsWith(appCode+"_")&&
name.endsWith(".log.TXT")
){

logFiles.add(file);
}
}

if(
logFiles.size()<=
ExtraSettings.getMaxPreviousLogFiles()
){
return;
}

Collections.sort(
logFiles,
new Comparator<File>(){
@Override
public int compare(
File first,
File second
){

return Long.compare(
second.lastModified(),
first.lastModified()
);
}
}
);

for(
int i=ExtraSettings.getMaxPreviousLogFiles();
i<logFiles.size();
i++
){

try{

logFiles.get(i).delete();

}catch(Exception ignored){
}
}

}catch(Exception ignored){
}
}

private static void moveFile(
File source,
File destination
){

try{

if(
source==null||
destination==null
){
return;
}

if(!source.exists()){
return;
}

if(destination.exists()){
destination.delete();
}

if(source.renameTo(destination)){
return;
}

java.io.FileInputStream input=
new java.io.FileInputStream(
source
);

java.io.FileOutputStream output=
new java.io.FileOutputStream(
destination
);

byte[] buffer=
new byte[8192];

int count;

try{

while(
(count=input.read(buffer))!=-1
){

output.write(
buffer,
0,
count
);
}

output.flush();

}finally{

try{
input.close();
}catch(Exception ignored){
}

try{
output.close();
}catch(Exception ignored){
}
}

source.delete();

}catch(Exception ignored){
}
}

private static void migrateCurrentLogs(
File from,
File to
){

try{

if(from==null||to==null){
return;
}

if(!to.exists()){

if(!to.mkdirs()){
return;
}
}

File[] files=from.listFiles();

if(files==null){
return;
}

for(File file:files){

if(file==null||!file.isFile()){
continue;
}

String name=file.getName();

if(!name.endsWith(".log.TXT")){
continue;
}

File destination=new File(
to,
name
);

if(destination.exists()){
appendFile(
file,
destination
);
}else{
moveFile(
file,
destination
);
}
}

}catch(Exception ignored){
}
}

private static void appendFile(
File source,
File destination
){

try{

if(
source==null||
destination==null||
!source.exists()
){
return;
}

java.io.FileInputStream input=
new java.io.FileInputStream(
source
);

java.io.FileOutputStream output=
new java.io.FileOutputStream(
destination,
true
);

byte[] buffer=
new byte[8192];

int count;

try{

while(
(count=input.read(buffer))!=-1
){

output.write(
buffer,
0,
count
);
}

output.flush();

}finally{

try{
input.close();
}catch(Exception ignored){
}

try{
output.close();
}catch(Exception ignored){
}
}

source.delete();

}catch(Exception ignored){
}
}

private static String getTimestamp(){

TIMESTAMP_FORMAT.setTimeZone(TimeZone.getDefault());

return TIMESTAMP_FORMAT.format(new Date());
}

private static String getAppCode(
Context context
){

try{

String packageName=
context.getPackageName();

if(
packageName==null||
packageName.length()==0
){

return "app";
}

int lastDot=
packageName.lastIndexOf('.');

if(
lastDot>=0&&
lastDot<packageName.length()-1
){

return packageName.substring(
lastDot+1
);
}

return packageName;

}catch(Exception e){

return "app";
}
}

private static String getAppCodeForLogcat(){

if(
appCode==null||
appCode.length()==0
){

return "AppLog";
}

return appCode;
}

}
