package win.freecushion.meshnative;
import android.content.Context;import android.net.*;import java.net.*;import java.io.*;import java.nio.charset.StandardCharsets;import java.util.*;
public final class NativePublicBootstrap {
 private static final long SEED_TTL_MS=5*60_000;
 private static Network cachedNetwork;
 private static List<String> cachedSeeds=Collections.emptyList();
 private static long cachedAt;
 public static Network uplink(Context c){
  return uplink(c,false);
 }
 public static Network uplink(Context c,boolean unmeteredOnly){
  ConnectivityManager m=c.getSystemService(ConnectivityManager.class);if(m==null)return null;
  Network n=m.getActiveNetwork();if(n==null)return null;NetworkCapabilities x=m.getNetworkCapabilities(n);
  // Do not select a different physical interface than the network policy checked.
  // The prebuilt core has no verified per-Network UDP binding for VPN; fail closed.
  if(x==null||!x.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)||!x.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)||x.hasTransport(NetworkCapabilities.TRANSPORT_VPN))return null;
  if(!(x.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)||x.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)||x.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)))return null;
  if(unmeteredOnly&&!x.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))return null;
  return n;
 }
 private static String fetch(Network n,String path,int max)throws IOException{
  HttpURLConnection c=(HttpURLConnection)n.openConnection(new URL("https://freenet.org/"+path));c.setConnectTimeout(5000);c.setReadTimeout(5000);c.setInstanceFollowRedirects(false);
  try{if(c.getResponseCode()!=200)throw new IOException("Bootstrap HTTP failure");ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[1024];int k;try(InputStream in=c.getInputStream()){while((k=in.read(buf))!=-1){if(b.size()+k>max)throw new IOException("Bootstrap too large");b.write(buf,0,k);}}return new String(b.toByteArray(),StandardCharsets.UTF_8);}finally{c.disconnect();}
 }
 public static synchronized List<String> load(Network uplink)throws IOException{
  long now=android.os.SystemClock.elapsedRealtime();
  if(uplink.equals(cachedNetwork)&&now-cachedAt<SEED_TTL_MS&&!cachedSeeds.isEmpty())return new ArrayList<>(cachedSeeds);
  ArrayList<String> out=new ArrayList<>();for(NativeBootstrapIndex.Entry e:NativeBootstrapIndex.parse(fetch(uplink,"keys/gateways.toml",32768))){
   try{String key=fetch(uplink,e.path,512).trim().toLowerCase(Locale.ROOT);if(!key.matches("[0-9a-f]{64}"))continue;for(InetAddress a:uplink.getAllByName(e.host))if(NativeBootstrapIndex.publicIPv4(a)){out.add(a.getHostAddress()+":"+e.port+","+key);break;}}catch(IOException ignored){}
  }if(out.isEmpty())throw new IOException("No official bootstrap endpoint");
  cachedNetwork=uplink;cachedSeeds=new ArrayList<>(out);cachedAt=android.os.SystemClock.elapsedRealtime();return out;
 }
}
