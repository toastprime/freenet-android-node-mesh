package win.freecushion.meshnative;
import android.content.Context;
import android.os.SystemClock;
import android.util.Log;
import java.io.File;
import java.io.IOException;
import java.util.*;
import org.freenet.androidnode.BuildConfig;
/** The Android radio sidecar shares only live endpoint/public-key metadata with NodeService. */
public final class MeshRegistry {
 public static final class Link {
  public final String local,remote,key;public final int localPort,remotePort;public final long network;
  Link(String l,String r,String k,int lp,int rp){this(l,r,k,lp,rp,0);}
  Link(String l,String r,String k,int lp,int rp,long n){local=l;remote=r;key=k;localPort=lp;remotePort=rp;network=n;}
  public String gateway(){return remote+":"+remotePort+","+key;}
  public boolean equals(Object o){if(!(o instanceof Link))return false;Link x=(Link)o;return local.equals(x.local)&&remote.equals(x.remote)&&key.equals(x.key)&&localPort==x.localPort&&remotePort==x.remotePort&&network==x.network;}
  public int hashCode(){return Objects.hash(local,remote,key,localPort,remotePort,network);}
 }
 private static final MeshLinkTable links=new MeshLinkTable();private static Runnable listener;private static boolean enabled;private static int port=31388;
 private static LiveMeshRoutePublisher routePublisher;
 private static boolean multiInterface;
 private static final Map<Link,Long> verified=new HashMap<>();
 private static volatile boolean wanUsable;
 public static void setWanUsable(boolean usable){wanUsable=usable;}
 public static boolean wanUsable(){return wanUsable;}
 public static synchronized java.util.List<Link> snapshot(){return links.snapshot();}
 public static synchronized Link current(){java.util.List<Link> live=links.snapshot();return live.isEmpty()?null:live.get(0);}
 public static synchronized int port(){return port;}
 public static synchronized void listener(Runnable r){listener=r;}
 public static synchronized boolean running(){return enabled;}
 public static void prepareIdentity(Context c)throws Exception{NativeSession.stockIdentity(c);}
 public static synchronized File ensureRouteFile(Context c)throws IOException{
  if(!BuildConfig.LIVE_MESH_CORE)throw new IOException("Live mesh core is not packaged");
  if(routePublisher==null)routePublisher=new LiveMeshRoutePublisher(c.getApplicationContext());
  if(!routePublisher.path().isFile()&&!publishSnapshotLocked())throw new IOException("Private route file unavailable");
  return routePublisher.path();
 }
 /** Refresh only routes whose own signed radio exchanges remain fresh. */
 private static boolean publishSnapshotLocked(){
  if(!BuildConfig.LIVE_MESH_CORE)return true;
  if(routePublisher==null)return false;
  List<Link> current=links.snapshot(); verified.keySet().retainAll(current);
  long now=SystemClock.elapsedRealtime();List<Link> fresh=new ArrayList<>();
  for(Link link:current){Long last=verified.get(link);if(last!=null&&LiveMeshSnapshot.fresh(now,last))fresh.add(link);}
  try{routePublisher.publish(fresh);return true;}
  catch(IOException|RuntimeException e){Log.w("FreenetMeshRoutes","Private route snapshot could not be published");return false;}
 }
 public static void start(Context c,int desiredPort)throws IOException{
  synchronized(MeshRegistry.class){if(enabled)return;if(desiredPort<1024||desiredPort>65535||desiredPort==8089)throw new IllegalArgumentException("Invalid mesh UDP port");
   if(BuildConfig.LIVE_MESH_CORE){ensureRouteFile(c);links.clear();verified.clear();if(!publishSnapshotLocked())throw new IOException("Private mesh route file unavailable");}
   port=desiredPort;multiInterface=BuildConfig.LIVE_MESH_CORE&&RouterLabSettings.enabled(c);enabled=true;}
  try{c.startForegroundService(PeerService.startIntent(c,true));}catch(RuntimeException e){synchronized(MeshRegistry.class){enabled=false;}throw e;}
 }
 public static void stop(Context c){
  Runnable notify;synchronized(MeshRegistry.class){if(!enabled)return;enabled=false;links.clear();verified.clear();publishSnapshotLocked();notify=listener;}
  c.stopService(new android.content.Intent(c,PeerService.class));if(notify!=null)notify.run();
 }
 static boolean publish(Object session,Link proposed){
  Runnable notify;boolean accepted=true;
  synchronized(MeshRegistry.class){
   if(!enabled)return false;MeshLinkTable.Admission admission=links.admit(session,proposed,multiInterface);if(admission==MeshLinkTable.Admission.REJECTED)return false;
   if(BuildConfig.LIVE_MESH_CORE){verified.put(proposed,SystemClock.elapsedRealtime());if(!publishSnapshotLocked()){links.clear(session);verified.remove(proposed);publishSnapshotLocked();accepted=false;}}
   if(admission==MeshLinkTable.Admission.UNCHANGED&&accepted)return true;notify=listener;
  }
  if(notify!=null)notify.run();return accepted;
 }
 static void clear(Object session){
  Runnable notify;synchronized(MeshRegistry.class){if(!links.clear(session))return;publishSnapshotLocked();notify=listener;}if(notify!=null)notify.run();
 }
 static void discoveryStopped(){Runnable notify;synchronized(MeshRegistry.class){enabled=false;links.clear();verified.clear();publishSnapshotLocked();notify=listener;}if(notify!=null)notify.run();}
}
