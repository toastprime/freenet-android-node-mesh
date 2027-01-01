package win.freecushion.meshnative;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.os.*;

/**
 * Lifecycle host only. The radio actor owns Android commands, the transport
 * owns per-peer round trips, and MeshRegistry owns admitted route metadata.
 */
public final class PeerService extends Service {
    private static final String CHANNEL="mesh-direct",START="mesh.START";
    private static final int NOTICE=15;
    private final Handler main=new Handler(Looper.getMainLooper());
    private WifiDirectRadio radio;
    private MeshTransport transport;
    private StationTransport station;
    private MeshRoundTrip.Identity identity;
    private MeshDirectory directory;
    private MeshTransport.Group group;
    private PowerManager.WakeLock wake;
    private long wakeRenewedAt;
    private int transportEpoch;
    private boolean foreground,stopping;
    private final StationStartupGate radioStartup=new StationStartupGate();
    private final Runnable startRadio=this::startRadioOnce;
    private String detail="Idle";
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context context,Intent intent){
            if(radio!=null&&WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(intent.getAction()))radio.groupEvent();
        }
    };
    @Override public void onCreate(){
        super.onCreate();
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"Freenet direct mesh",NotificationManager.IMPORTANCE_LOW));
        IntentFilter filter=new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,filter);
    }
    public static Intent startIntent(Context c,boolean ignored){return new Intent(c,PeerService.class).setAction(START);}
    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null||!START.equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(foreground)return START_NOT_STICKY;
        try{
            startForeground(NOTICE,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            foreground=true;
            PowerManager power=getSystemService(PowerManager.class);
            wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"FreenetMesh:roundtrip");wake.setReferenceCounted(false);
            identity=new MeshRoundTrip.Identity();directory=new MeshDirectory(identity.invitation);
            radio=new WifiDirectRadio(this,main,identity.invitation,directory,MeshRegistry::wanUsable,
                ()->transport==null?0:transport.admittedCount(),()->transport==null?0:transport.pendingCount(),
                new WifiDirectRadio.Listener(){
                    public void status(String message){if(transport==null||transport.admittedCount()==0){startupWake();show(message);}}
                    public void group(MeshTransport.Group snapshot,MeshDirectory.Candidate intended){onGroup(snapshot,intended);}
                    public void groupLost(){closeTransport();show("Direct group lost; recovering");}
                    public void stopped(String message){show(message);stopSelf();}
                });
            boolean deferDirect=RouterLabSettings.enabled(this)&&RouterLabSettings.managed(this);
            if(RouterLabSettings.enabled(this)){
                try{station=new StationTransport(this,()->main.post(()->{if(!stopping){routingWake();show("Authenticated upstream mesh route");}}),()->main.post(startRadio));station.start();}
                catch(Exception error){android.util.Log.i("FreenetMeshStation","Private upstream unavailable");deferDirect=false;}
            }
            startupWake();
            if(deferDirect){show("Requesting local-only Wi-Fi before direct discovery");main.postDelayed(startRadio,35_000);}
            else startRadioOnce();
        }catch(Exception error){
            show("Mesh startup unavailable: "+error.getClass().getSimpleName());stopSelf();
        }
        return START_NOT_STICKY;
    }
    private void startRadioOnce(){
        if(stopping||radio==null||!radioStartup.release())return;
        main.removeCallbacks(startRadio);radio.start();
    }
    private void onGroup(MeshTransport.Group snapshot,MeshDirectory.Candidate intended){
        if(stopping)return;
        if(transport!=null&&group!=null&&group.sameLink(snapshot)){group=snapshot;transport.updateMembers(snapshot);return;}
        closeTransport();group=snapshot;final int epoch=++transportEpoch;
        startupWake();show("Wi-Fi Direct group formed; awaiting verified round trip");
        transport=new MeshTransport(this,identity,directory,snapshot,intended,(count,message)->main.post(()->{
            if(stopping||epoch!=transportEpoch)return;
            if(count>0){routingWake();if(radio!=null)radio.routeProgress();show(count+" authenticated mesh peer"+(count==1?"":"s")+" connected");}
            else{startupWake();show(message);}
        }));
        transport.start();
    }
    private void closeTransport(){
        transportEpoch++;MeshTransport previous=transport;transport=null;group=null;
        if(previous!=null)previous.close();releaseWake();
    }
    private void startupWake(){if(wake!=null&&!wake.isHeld())wake.acquire(MeshTiming.WAKE_LEASE_MS);}
    private void routingWake(){
        if(wake==null)return;long now=SystemClock.elapsedRealtime();
        if(MeshTiming.renewRoutingWake(wake.isHeld(),now,wakeRenewedAt)){
            if(wake.isHeld())wake.release();wake.acquire(MeshTiming.ROUTING_WAKE_LEASE_MS);wakeRenewedAt=now;
        }
    }
    private void releaseWake(){wakeRenewedAt=0;if(wake!=null&&wake.isHeld())wake.release();}
    private Notification notification(){
        Intent open=new Intent(this,org.freenet.androidnode.MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent show=PendingIntent.getActivity(this,15,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,16,org.freenet.androidnode.NodeService.Companion.stopIntent(this),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Freenet mesh").setContentText(detail).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(show).setOngoing(true)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop",stop).build()).build();
    }
    private void show(String message){
        if(message.equals(detail))return;detail=message;android.util.Log.i("FreenetMeshRadio",message);
        if(foreground)getSystemService(NotificationManager.class).notify(NOTICE,notification());
    }
    @Override public void onDestroy(){
        stopping=true;radioStartup.stop();main.removeCallbacks(startRadio);if(station!=null){station.close();station=null;}if(radio!=null){radio.stop();radio=null;}closeTransport();
        releaseWake();wake=null;
        if(foreground){foreground=false;stopForeground(STOP_FOREGROUND_REMOVE);}
        try{unregisterReceiver(receiver);}catch(IllegalArgumentException ignored){}
        MeshRegistry.discoveryStopped();super.onDestroy();
    }
}
