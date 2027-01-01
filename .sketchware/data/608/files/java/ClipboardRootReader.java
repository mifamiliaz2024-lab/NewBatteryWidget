package com.mifamiliaz.nbw3;

import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Reads the clipboard through root, without opening any screen (no video pausing).
 *
 * Android 14 lets the shell user read the clipboard from the background, so this runs
 *   su 2000 -c "service call clipboard 4 s16 com.android.shell s16 nbw3 i32 0 i32 0"
 * (call 4 = "get clip" on Android 14, tested on a Magisk phone) and decodes the reply. The call numbers differ on other
 * Android versions, so this is only used on Android 14; elsewhere the Clipboard Reader screen is used instead.
 */
public final class ClipboardRootReader{

private static final String COMMAND="service call clipboard 4 s16 com.android.shell s16 nbw3 i32 0 i32 0";
private static final long TIMEOUT_MS=3500L;
private static final int MAX_OUTPUT=6*1024*1024;

public static final class Outcome{
/** Android answered the request (even when the clipboard was empty or not text). False means "did not work". */
public boolean answered=false;
/** The clip is marked sensitive (password managers); the text is not returned for it. */
public boolean sensitive=false;
public String text=null;
}

private ClipboardRootReader(){
}

/** Only Android 14 has been checked on a real phone. */
public static boolean isSupported(){
return Build.VERSION.SDK_INT==34;
}

public static Outcome read(){
Outcome result=new Outcome();

if(!isSupported()){
return result;
}

String output=runRoot();

if(output!=null){
result=parse(output);
}

return result;
}

private static String runRoot(){
// Through the shared root shell (no toast per copy), still running as the shell user (2000)
StringBuilder output=new StringBuilder();
int code=RootSession.run("su 2000 -c '"+COMMAND.replace("'","'\\''")+"'",TIMEOUT_MS,output,MAX_OUTPUT);
return code==-1||code==-999?null:output.toString();
}

/** Turns the text of "service call" (rows like "0x00000010: 00000001 0000000a ... '....'") into the clip text. Pure Java, no Android classes. */
public static Outcome parse(String output){
Outcome result=new Outcome();

if(output==null||output.indexOf("Parcel(")<0){
return result;
}

ArrayList<Integer> list=new ArrayList<Integer>();

for(String line:output.split("\n")){
int mark=line.indexOf("0x");
int colon=mark<0?-1:line.indexOf(':',mark);

if(colon<0){
continue;
}

String values=line.substring(colon+1);
int quote=values.indexOf('\'');

if(quote>=0){
values=values.substring(0,quote);
}

for(String token:values.trim().split("\\s+")){
if(token.length()==8){
try{
list.add((int)Long.parseLong(token,16));
}catch(NumberFormatException ignored){
}
}
}
}

int n=list.size();

if(n==0){
// "Result: Parcel(00000000 00000000 '........')" : Android answered with no clip at all
if(output.indexOf("Parcel(00000000 00000000")>=0||output.replaceAll("\\s+"," ").indexOf("Parcel( 00000000 00000000")>=0){
result.answered=true;
}
return result;
}

int[] w=new int[n];

for(int i=0;i<n;i++){
w[i]=list.get(i);
}

// First word is the exception code: anything but 0 means Android refused
if(w[0]!=0){
return result;
}

result.answered=true;

// Password managers mark their clips sensitive; the key is stored as UTF-16 text in the reply
byte[] all=new byte[n*4];
for(int i=0;i<n;i++){
all[i*4]=(byte)w[i];
all[i*4+1]=(byte)(w[i]>>8);
all[i*4+2]=(byte)(w[i]>>16);
all[i*4+3]=(byte)(w[i]>>24);
}
result.sensitive=containsUtf16(all,"IS_SENSITIVE");

// The item text is [1 or 0][byte length][bytes][0], after the clip description (so not before word 14)
for(int i=14;i+2<n;i++){
if(w[i]!=1&&w[i]!=0){
continue;
}
if(w[i-2]!=0||w[i-1]<1||w[i-1]>100){
continue;
}

int len=w[i+1];

if(len<=0||len>MAX_OUTPUT){
continue;
}

int dataWords=(len+4)/4;

if(i+2+dataWords>n){
continue;
}

int start=(i+2)*4;
boolean valid=all[start+len]==0;

for(int k=0;valid&&k<len;k++){
if(all[start+k]==0){
valid=false;
}
}

if(!valid){
continue;
}

try{
String text=StandardCharsets.UTF_8.newDecoder()
.onMalformedInput(CodingErrorAction.REPORT)
.onUnmappableCharacter(CodingErrorAction.REPORT)
.decode(ByteBuffer.wrap(all,start,len)).toString();

if(text.length()>0){
result.text=text;
return result;
}
}catch(CharacterCodingException ignored){
}
}

return result;
}

private static boolean containsUtf16(byte[] data,String ascii){
int m=ascii.length()*2;

for(int i=0;i+m<=data.length;i++){
boolean hit=true;

for(int k=0;k<ascii.length();k++){
if(data[i+k*2]!=(byte)ascii.charAt(k)||data[i+k*2+1]!=0){
hit=false;
break;
}
}

if(hit){
return true;
}
}

return false;
}
}
