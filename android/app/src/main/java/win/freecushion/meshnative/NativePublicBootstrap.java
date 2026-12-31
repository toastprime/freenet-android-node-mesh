package win.freecushion.meshnative;
import android.content.Context;import android.net.*;import java.net.*;import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;
public final class NativePublicBootstrap {
 public static Network uplink(Context c){
  ConnectivityManager m=c.getSystemService(ConnectivityManager.class);if(m==null)return null;
  for(Network n:m.getAllNetworks()){NetworkCapabilities x=m.getNetworkCapabilities(n);if(x!=null&&x.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)&&x.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)&&(x.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||x.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)))return n;}return null;
 }
 private static String fetch(Network n,String path,int max)throws IOException{
  HttpURLConnection c=(HttpURLConnection)n.openConnection(new URL("https://freenet.org/"+path));c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);
  try{if(c.getResponseCode()!=200)throw new IOException("Bootstrap HTTP failure");ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[1024];int k;try(InputStream in=c.getInputStream()){while((k=in.read(buf))!=-1){if(b.size()+k>max)throw new IOException("Bootstrap too large");b.write(buf,0,k);}}return new String(b.toByteArray(),StandardCharsets.UTF_8);}finally{c.disconnect();}
 }
 public static List<String> load(Network uplink)throws IOException{
  ArrayList<String> out=new ArrayList<>();for(NativeBootstrapIndex.Entry e:NativeBootstrapIndex.parse(fetch(uplink,"keys/gateways.toml",32768))){
   try{String key=fetch(uplink,e.path,512).trim().toLowerCase(Locale.ROOT);if(!key.matches("[0-9a-f]{64}"))continue;for(InetAddress a:uplink.getAllByName(e.host))if(NativeBootstrapIndex.publicIPv4(a)){out.add(a.getHostAddress()+":"+e.port+","+key);break;}}catch(IOException ignored){}
  }if(out.isEmpty())throw new IOException("No official bootstrap endpoint");return out;
 }
}
