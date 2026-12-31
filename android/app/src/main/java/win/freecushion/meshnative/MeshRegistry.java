package win.freecushion.meshnative;
import android.content.Context;import java.net.*;import java.util.*;
/** The Android radio sidecar shares only live endpoint/public-key metadata with NodeService. */
public final class MeshRegistry {
 public static final class Link {
  public final String local,remote,key;public final int localPort,remotePort;
  Link(String l,String r,String k,int lp,int rp){local=l;remote=r;key=k;localPort=lp;remotePort=rp;}
  public String gateway(){return remote+":"+remotePort+","+key;}
  public boolean equals(Object o){if(!(o instanceof Link))return false;Link x=(Link)o;return local.equals(x.local)&&remote.equals(x.remote)&&key.equals(x.key)&&localPort==x.localPort&&remotePort==x.remotePort;}
  public int hashCode(){return Objects.hash(local,remote,key,localPort,remotePort);}
 }
 private static Link link;private static Object owner;private static Runnable listener;private static boolean enabled;private static int port=31388;
 public static synchronized Link current(){return link;}
 public static synchronized int port(){return port;}
 public static synchronized void listener(Runnable r){listener=r;}
 public static synchronized boolean running(){return enabled;}
 public static void start(Context c,int desiredPort){
  synchronized(MeshRegistry.class){if(enabled)return;if(desiredPort<1024||desiredPort>65535||desiredPort==8089)throw new IllegalArgumentException("Invalid mesh UDP port");port=desiredPort;enabled=true;}
  try{c.startForegroundService(PeerService.startIntent(c,true));}catch(RuntimeException e){synchronized(MeshRegistry.class){enabled=false;}throw e;}
 }
 public static void stop(Context c){
  Runnable notify;synchronized(MeshRegistry.class){if(!enabled)return;enabled=false;link=null;owner=null;notify=listener;}
  c.stopService(new android.content.Intent(c,PeerService.class));if(notify!=null)notify.run();
 }
 static void publish(Object session,Link proposed){
  Runnable notify;synchronized(MeshRegistry.class){if(!enabled||proposed.equals(link))return;owner=session;link=proposed;notify=listener;}if(notify!=null)notify.run();
 }
 static void clear(Object session){
  Runnable notify;synchronized(MeshRegistry.class){if(owner!=session)return;owner=null;link=null;notify=listener;}if(notify!=null)notify.run();
 }
 static void discoveryStopped(){Runnable notify;synchronized(MeshRegistry.class){enabled=false;owner=null;link=null;notify=listener;}if(notify!=null)notify.run();}
}