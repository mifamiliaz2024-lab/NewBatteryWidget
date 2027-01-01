package com.mifamiliaz.nbw3;
import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;
import java.util.*;
/** Decides which posted messages alert. Runs on the listener's worker thread. */
final class AlertEngine{
private static final HashMap<String,HashSet<String>> seen=new HashMap<String,HashSet<String>>();

static synchronized void removed(String key){seen.remove(key);}

static synchronized void posted(Context c,StatusBarNotification sbn){
if(!AlertPhraseStore.isOn(c))return;
Notification n=sbn.getNotification();
if(n==null||n.extras==null||(n.flags&Notification.FLAG_GROUP_SUMMARY)!=0)return;
if(AlertPrefs.flag(c,"ignore_ongoing",true)&&(n.flags&(Notification.FLAG_ONGOING_EVENT|Notification.FLAG_FOREGROUND_SERVICE))!=0)return;
Bundle e=n.extras;
String chat=s(e,"android.conversationTitle");
if(chat.length()==0)chat=s(e,"android.title");
chat=chat.replaceAll("\\s*\\(\\d+[^)]*\\)","").trim();
android.os.Parcelable[] messages=e.getParcelableArray("android.messages");
if(messages!=null&&messages.length>0){
// A chat notification: every message is looked at and alerts on its own, oldest first
for(android.os.Parcelable parcel:messages){
if(!(parcel instanceof Bundle))continue;
Bundle m=(Bundle)parcel;
// No sender = the user's own reply
if(m.get("sender")==null&&m.get("sender_person")==null)continue;
String sender=s(m,"sender");
long time=m.getLong("time",sbn.getPostTime());
String title=sender.length()==0||chat.equals(sender)?chat:chat+" - "+sender;
check(c,sbn,title,s(m,"text"),time,chat+"\n"+time+"\n"+s(m,"text"));
}
}else{
String title=s(e,"android.title");
String text=s(e,"android.bigText");
if(text.length()==0)text=s(e,"android.text");
check(c,sbn,title,text,sbn.getPostTime(),title+"\n"+text);
}
}

// "Title: message" when the title has a found phrase, else only the message. Of the message only the lines
// with a phrase are kept; when just the title has one, the whole message is shown after it
private static String shown(String title,String text,List<String> parts,boolean exact){
String lines=matchingLines(text,parts,exact);
if(matchingLines(title,parts,exact).length()==0)return lines.length()>0?lines:text;
String body=lines.length()>0?lines:text.trim();
return body.length()>0?title+": "+body:title;
}
private static String matchingLines(String text,List<String> parts,boolean exact){
StringBuilder out=new StringBuilder();
for(String line:text.split("\n")){
String hay=exact?line:line.toLowerCase(Locale.ROOT);
for(String p:parts){
if(hay.contains(p)){
if(out.length()>0)out.append('\n');
out.append(line.trim());
break;
}
}
}
return out.toString();
}
private static void check(Context c,StatusBarNotification sbn,String title,String text,long time,String identity){
int where=AlertPrefs.num(c,"search",0); // 0 both, 1 title, 2 text
String hay=where==1?title:where==2?text:title+"\n"+text;
boolean exact=AlertPrefs.flag(c,"case",false);
if(!exact)hay=hay.toLowerCase(Locale.ROOT);
for(AlertPhraseStore.Item item:AlertPhraseStore.get(c)){
long since=Math.max(item.since,AlertPhraseStore.onSince(c));
if(!item.on||sbn.getPostTime()<since||time<since)continue;
ArrayList<String> parts=new ArrayList<String>();
boolean all=true;
for(String part:item.phrase.split("&&&")){
String p=exact?part.trim():part.trim().toLowerCase(Locale.ROOT);
if(p.length()==0)continue;
parts.add(p);
all&=hay.contains(p);
}
if(!all||parts.isEmpty())continue;
String key=sbn.getPackageName()+"|"+sbn.getId()+"|"+sbn.getTag();
HashSet<String> done=seen.get(key);
if(done==null){
done=new HashSet<String>();
seen.put(key,done);
}
if(done.add(identity)){
AlertWindow.add(c,key+"\n"+identity,sbn.getPackageName(),shown(title,text,parts,exact),parts,exact,time,sbn.getNotification().contentIntent);
}
return;
}
}

private static String s(Bundle b,String k){
CharSequence v=b.getCharSequence(k);
return v==null?"":v.toString();
}
}
