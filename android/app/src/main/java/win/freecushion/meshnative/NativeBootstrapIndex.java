package win.freecushion.meshnative;
import java.util.*;import java.util.regex.*;import java.net.*;
final class NativeBootstrapIndex {
 static final class Entry{final String host,path;final int port;Entry(String h,int p,String k){host=h;port=p;path=k;}}
 static List<Entry> parse(String input){
  ArrayList<Entry> out=new ArrayList<>();if(input==null||input.length()>32768)return out;
  for(String block:input.split("\\[\\[gateways\\]\\]")){
   Matcher h=Pattern.compile("(?m)^\\s*hostname\\s*=\\s*\"(gw[0-9]{1,2}\\.freenet\\.org):([0-9]{1,5})\"\\s*$").matcher(block);
   Matcher k=Pattern.compile("(?m)^\\s*public_key\\s*=\\s*\"(keys/public\\.[a-zA-Z0-9.\\-]{1,64}\\.pem)\"\\s*$").matcher(block);
   if(h.find()&&k.find()){int p=Integer.parseInt(h.group(2));if(p>0&&p<=65535&&out.size()<8)out.add(new Entry(h.group(1),p,k.group(1)));}
  }return out;
 }
 static boolean publicIPv4(InetAddress ip){
  if(!(ip instanceof Inet4Address)||ip.isAnyLocalAddress()||ip.isLoopbackAddress()||ip.isSiteLocalAddress()||ip.isLinkLocalAddress()||ip.isMulticastAddress())return false;
  byte[] b=ip.getAddress();int a=b[0]&255,c=b[1]&255;return a>0&&a<224&&!(a==100&&c>=64&&c<=127)&&!(a==192&&c==0)&&!(a==198&&(c==18||c==19));
 }
}