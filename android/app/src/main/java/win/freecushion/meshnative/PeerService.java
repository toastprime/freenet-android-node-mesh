package win.freecushion.meshnative;

import android.Manifest;
import android.app.*;
import android.content.pm.ServiceInfo;
import android.content.pm.PackageManager;
import android.content.*;
import android.net.*;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.*;
import android.net.wifi.p2p.nsd.*;
import android.os.*;
import android.view.WindowManager;
import android.widget.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.net.*;
import java.io.*;

public final class PeerService extends Service {
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Map<String,Peer> peers=new HashMap<>();
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private String selected="", statusText="Idle", listText="No invitations";
    private boolean autoPair=false, foreground=false, simulating=false;
    private volatile ChatMailbox mailbox; private volatile NativeSession bridge;
    private PowerManager.WakeLock wakeLock;
    private static final String CHANNEL="mesh-direct", START="mesh.START", STOP="mesh.STOP";
    private static final int NOTICE=15;
    private static final long MAX_SESSION_MS=2*60*60*1000L;
    private final Runnable limit=()->end("Two-hour test limit reached.");
    final class LocalBinder extends Binder { PeerService service(){return PeerService.this;} }
    private final LocalBinder binder=new LocalBinder();
    private String node,session;
    private volatile boolean running=false, connected=false; private boolean requested=false, wasConnected=false; private boolean registering=false, needsRegistration=true, removingGroup=false, registeredOnce=false; private volatile int linkEpoch=0; private boolean listenerRole=false;
    private volatile int generation=0; private int ok=0, misses=0, replies=0, linkLosses=0; private long lastPacket=0, connectedSince=0; private volatile String linkExpected=""; private long rtt=-1;
    private ServerSocket server;
    private InetAddress currentOwner;
    private String groupInterface="";
    private WifiP2pDnsSdServiceInfo service;
    private WifiP2pDnsSdServiceRequest discovery;
    private String note="";
    private static final String TYPE="_meshfork._tcp";
    private static final class Peer {
        String id, session, address; long seen;
        Peer(String i,String s,String a){id=i;session=s;address=a;seen=SystemClock.elapsedRealtime();}
    }
    private final BroadcastReceiver receiver=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){
            if(running && WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(i.getAction()))checkGroup(generation);
        }
    };

    @Override public void onCreate(){
        super.onCreate();
        SharedPreferences pref=getSharedPreferences("mesh_identity",MODE_PRIVATE);
        node=pref.getString("node_id","");
        if(node.isEmpty()){node=random(8);pref.edit().putString("node_id",node).apply();}
        pref.edit().remove("selected_test_peer").apply();session="";
        IntentFilter filter=new IntentFilter(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        if(Build.VERSION.SDK_INT>=33)registerReceiver(receiver,filter,Context.RECEIVER_EXPORTED);else registerReceiver(receiver,filter);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"Direct mesh connection",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public IBinder onBind(Intent i){return binder;}
    public static Intent startIntent(Context c,boolean auto){return new Intent(c,PeerService.class).setAction(START).putExtra("auto",auto);}
    static Intent stopIntent(Context c){return new Intent(c,PeerService.class).setAction(STOP);}
    @Override public int onStartCommand(Intent i,int flags,int id){
        if(i!=null&&STOP.equals(i.getAction())){end("Stopped");return START_NOT_STICKY;}
        if(i==null||!START.equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if(foreground)return START_NOT_STICKY;
        autoPair=true;
        try{
            startForeground(NOTICE,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);foreground=true;
            wakeLock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"MeshLab:direct-test");
            wakeLock.setReferenceCounted(false);wakeLock.acquire(MAX_SESSION_MS);main.postDelayed(limit,MAX_SESSION_MS);
            begin();if(!running)end(note.isEmpty()?"Could not start discovery.":note);
        }catch(RuntimeException ex){end("Android refused background mesh startup.");}
        return START_NOT_STICKY;
    }
    private Notification notification(){
        Intent open=new Intent(this,org.freenet.androidnode.MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent show=PendingIntent.getActivity(this,15,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,16,org.freenet.androidnode.NodeService.Companion.stopIntent(this),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_notify_sync)
            .setContentTitle("Freenet mesh discovery").setContentText("Wi-Fi Direct radio link; tap to open")
            .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(show).setOngoing(true)
            .addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel,"Stop",stop).build()).build();
    }
    boolean activeSession(){return foreground;}
    boolean canSimulate(){return running&&connected&&!simulating;}
    boolean canType(){ChatMailbox box=mailbox;return running&&connected&&box!=null&&box.ready();}
    boolean canSend(){ChatMailbox box=mailbox;return canType()&&box!=null&&box.pendingCount()<ChatMailbox.MAX_PENDING;}
    boolean canSelect(){return running&&!requested&&!connected;}
    boolean isAutoPair(){return autoPair;}
    String node(){return node;}
    String selected(){return selected;}
    String statusText(){return statusText;}
    String listText(){return listText;}
    String transcript(){ChatMailbox box=mailbox;return box==null?"Waiting for direct peer.":box.transcript();}
    Set<String> peerIds(){return new HashSet<>(peers.keySet());}
    private static String random(int n){return UUID.randomUUID().toString().replace("-","").substring(0,n);}
    private boolean offline(){
        ConnectivityManager c=getSystemService(ConnectivityManager.class);
        if(c==null)return false;
        for(Network n:c.getAllNetworks()){NetworkCapabilities a=c.getNetworkCapabilities(n);if(a!=null&&a.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))return false;}
        return true;
    }
    private WifiP2pManager.ActionListener result(String operation,Runnable success,int gen){
        return new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(running&&gen==generation&&success!=null)success.run();}
            public void onFailure(int reason){if(running&&gen==generation){note=operation+" failed ("+reason+")";render();}}
        };
    }
    private void begin(){
        if(running)return;
        // Wi-Fi Direct is independent of the internet uplink. Report WAN status separately.
        String id=selected.trim().toLowerCase(Locale.ROOT);
        if(!id.isEmpty()&&(!id.matches("[0-9a-f]{8}")||id.equals(node))){note="Invalid peer ID.";render();return;}
        manager=getSystemService(WifiP2pManager.class);
        if(manager==null||!getPackageManager().hasSystemFeature(PackageManager.FEATURE_WIFI_DIRECT)){note="Wi-Fi Direct unsupported.";render();return;}
        int channelGen=generation+1;channel=manager.initialize(this,getMainLooper(),()->{if(active(channelGen))end("Wi-Fi Direct channel disconnected.");});
        if(channel==null){note="Wi-Fi Direct unavailable.";render();return;}
        running=true;requested=false;connected=false;wasConnected=false;registering=false;needsRegistration=true;removingGroup=false;registeredOnce=false;linkEpoch++;ok=misses=replies=linkLosses=0;lastPacket=0;rtt=-1;peers.clear();session=random(6);note="Starting discovery...";
        int gen=++generation;render();
        try{
            manager.requestGroupInfo(channel,g->{
                if(!running||gen!=generation)return;
                if(g!=null){end("Existing Wi-Fi Direct group detected. Disconnect it first.");return;}
                advertise(gen);
            });
        }catch(SecurityException e){end("Android denied Wi-Fi Direct permission.");}
    }
    private void advertise(int gen){
        Map<String,String> txt=new HashMap<>();txt.put("node",node);txt.put("session",session);txt.put("version","3");
        service=WifiP2pDnsSdServiceInfo.newInstance("Mesh-"+node+"-"+session,TYPE,txt);
        discovery=WifiP2pDnsSdServiceRequest.newInstance();
        manager.setDnsSdResponseListeners(channel,(name,type,device)->{
            if(!running||gen!=generation)return;
            replies++;
            // PTR contains the service instance name. Its advertised token is
            // sufficient for this test even when Android does not deliver TXT.
            if(name!=null && type!=null && type.toLowerCase(Locale.ROOT).contains(TYPE)){
                java.util.regex.Matcher m=java.util.regex.Pattern.compile("^Mesh-([0-9a-f]{8})-([0-9a-f]{6})$",java.util.regex.Pattern.CASE_INSENSITIVE).matcher(name);
                if(m.matches())acceptPeer(m.group(1).toLowerCase(Locale.ROOT),m.group(2).toLowerCase(Locale.ROOT),device,gen);
            }
            render();
        },(domain,record,device)->{
            if(!running||gen!=generation)return;
            replies++;
            if(record!=null && domain!=null && domain.toLowerCase(Locale.ROOT).contains(TYPE) && "3".equals(record.get("version")))acceptPeer(record.get("node"),record.get("session"),device,gen);
            render();
        });
        tick(gen);
    }
    private boolean active(int gen){return running&&gen==generation;}
    private WifiP2pManager.ActionListener registrationStep(String name,Runnable next,int gen){
        return new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(active(gen))next.run();}
            public void onFailure(int reason){if(active(gen)){registering=false;needsRegistration=true;note=name+" failed ("+reason+"); retrying.";render();}}
        };
    }
    private void registerDiscovery(int gen){
        if(!active(gen)||registering||connected||requested||removingGroup)return;
        registering=true;note="Restoring broadcast and discovery...";render();
        // Fresh start uses the original proven addLocalService -> addServiceRequest path.
        // On recovery, removal is best-effort and scoped to our own registrations.
        if(registeredOnce){
            if(service!=null)manager.removeLocalService(channel,service,null);
            if(discovery!=null)manager.removeServiceRequest(channel,discovery,null);
            discovery=WifiP2pDnsSdServiceRequest.newInstance();
        }
        Runnable request=()->manager.addServiceRequest(channel,discovery,registrationStep("Service request",()->{
            registeredOnce=true;registering=false;needsRegistration=false;discover(gen);
        },gen));
        manager.addLocalService(channel,service,new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(active(gen)){registeredOnce=true;request.run();}}
            public void onFailure(int reason){
                if(!active(gen))return;
                // Local service may already be registered after a group loss.
                // Try the discovery request instead of making cleanup a prerequisite.
                if(registeredOnce&&reason==WifiP2pManager.ERROR){request.run();return;}
                registering=false;needsRegistration=true;note="Advertise failed ("+reason+"); retrying.";render();
            }
        });
    }
    private void discover(int gen){
        if(!active(gen)||connected||requested||removingGroup)return;
        if(needsRegistration){registerDiscovery(gen);return;}
        manager.discoverServices(channel,new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(active(gen)&&!connected&&!requested){note="Advertising and listening";render();}}
            public void onFailure(int reason){
                if(!active(gen))return;
                if(reason==WifiP2pManager.NO_SERVICE_REQUESTS){
                    needsRegistration=true;note="Restoring lost discovery registration";render();registerDiscovery(gen);
                }else{note="Discovery temporarily unavailable ("+reason+"); retrying.";render();}
            }
        });
    }
    private void acceptPeer(String n,String s,WifiP2pDevice device,int gen){
        if(device==null||device.deviceAddress==null||n==null||s==null||!n.matches("[0-9a-f]{8}")||!s.matches("[0-9a-f]{6}")||n.equals(node))return;
        peers.put(n,new Peer(n,s,device.deviceAddress));
        if(autoPair&&selected.length()==0&&!connected&&!requested&&peers.size()==1){main.postDelayed(()->{if(running&&gen==generation&&autoPair&&selected.length()==0&&!connected&&!requested&&peers.size()==1)choosePeer(peers.keySet().iterator().next());},3000);}
        String expected=selected.trim().toLowerCase(Locale.ROOT);
        if(expected.equals(n)&&node.compareTo(n)<0&&!requested&&!connected)join(device.deviceAddress,gen);
    }
    private void tick(int gen){
        if(!running||gen!=generation)return;
        // Other network connectivity does not stop an isolated peer link.
        String chosen=selected;
        long now=SystemClock.elapsedRealtime();
        peers.values().removeIf(p->now-p.seen>30000);
        if((!connected&&!chosen.isEmpty()&&!peers.containsKey(chosen))||(connected&&now-(lastPacket==0?connectedSince:lastPacket)>30000)){
            if(connected){removingGroup=true;connected=false;linkEpoch++;mailbox=null;linkLosses++;closeServer();manager.removeGroup(channel,null);needsRegistration=true;}
            else if(requested){manager.cancelConnect(channel,null);needsRegistration=true;}
            requested=false;selected="";note="Peer expired; searching again.";
        }
        if(!connected&&!requested&&!removingGroup&&!registering)discover(gen);
        checkGroup(gen);render();
        main.postDelayed(()->tick(gen),10000);
    }
    private void join(String address,int gen){
        requested=true;note="Invitation found. Waiting for Android connection confirmation.";render();
        WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=address;config.wps.setup=WpsInfo.PBC;
        manager.connect(channel,config,new WifiP2pManager.ActionListener(){
            public void onSuccess(){if(running&&gen==generation){note="Connection requested; accept on the other phone.";render();}}
            public void onFailure(int reason){if(running&&gen==generation){note="Join failed ("+reason+"). Stop/start to retry.";render();}}
        });
    }
    private void checkGroup(int gen){
        if(!running||gen!=generation||channel==null)return;
        manager.requestConnectionInfo(channel,info->{
            if(!running||gen!=generation)return;
            if(!info.groupFormed||info.groupOwnerAddress==null){
                if(removingGroup){removingGroup=false;needsRegistration=true;}
                if(connected){connected=false;linkEpoch++;mailbox=null;linkLosses++;closeServer();needsRegistration=true;note="Peer link lost; rediscovering.";peers.remove(selected);selected="";requested=false;currentOwner=null;render();}
                return;
            }
            if(removingGroup){manager.removeGroup(channel,null);return;}
            if(connected)return;
            manager.requestGroupInfo(channel,g->{
                if(!running||gen!=generation||connected||g==null)return;
                // The operator may accept a group invite. Probe only its dedicated interface.
                String expected=selected.trim().toLowerCase(Locale.ROOT);
                if(expected.isEmpty()&&!autoPair){note="Group formed; select a test peer before probing.";render();return;}
                if(info.isGroupOwner&&g.getClientList().size()!=1){note="Group formed; waiting for one direct client.";render();return;}
                groupInterface=g.getInterface();
                if(groupInterface==null||groupInterface.isEmpty())return;
                if(!(info.groupOwnerAddress instanceof Inet4Address)||!info.groupOwnerAddress.isSiteLocalAddress()){note="Refused non-private peer address.";render();return;}
                currentOwner=info.groupOwnerAddress;connected=true;linkEpoch++;mailbox=new ChatMailbox(node,session); bridge=new NativeSession(this);listenerRole=info.isGroupOwner;connectedSince=SystemClock.elapsedRealtime();lastPacket=0;linkExpected=expected;wasConnected=true;requested=true;
                note="Direct link established; exchanging node IDs.";render();
                if(info.isGroupOwner)listen(gen,linkEpoch,info.groupOwnerAddress);else probe(gen,linkEpoch,info.groupOwnerAddress,groupInterface);
            });
        });
    }
    private InetAddress bindAddress(String iface)throws Exception{
        NetworkInterface n=NetworkInterface.getByName(iface);if(n==null)throw new IOException("interface unavailable");
        for(InetAddress ip:Collections.list(n.getInetAddresses()))if(ip instanceof Inet4Address && ip.isSiteLocalAddress())return ip;
        throw new IOException("No local IPv4");
    }
    private boolean sameSubnet(String iface, InetAddress local, InetAddress remote)throws Exception{
        if(!(local instanceof Inet4Address)||!(remote instanceof Inet4Address)||!remote.isSiteLocalAddress())return false;
        NetworkInterface net=NetworkInterface.getByName(iface);if(net==null)return false;
        for(InterfaceAddress a:net.getInterfaceAddresses()){
            if(!local.equals(a.getAddress()))continue;
            int bits=a.getNetworkPrefixLength();if(bits<1||bits>32)return false;
            byte[] l=local.getAddress(),r=remote.getAddress();
            for(int i=0;i<bits;i++){int mask=1<<(7-i%8);if((l[i/8]&mask)!=(r[i/8]&mask))return false;}
            return true;
        }
        return false;
    }
    private void validatePeer(ChatWire f)throws IOException {
        if(f.node.equals(node)||(!linkExpected.isEmpty()&&!linkExpected.equals(f.node)))throw new IOException("Unexpected test identity");
    }
    private void seenPacket(ChatWire frame,long elapsed,int gen,int epoch){
        if(!running||gen!=generation||!connected||epoch!=linkEpoch)return;
        if(!linkExpected.isEmpty()&&!linkExpected.equals(frame.node))return;
        linkExpected=frame.node;selected=frame.node;
        Peer old=peers.get(frame.node);peers.put(frame.node,new Peer(frame.node,frame.session,old==null?"":old.address));
        ok++;lastPacket=SystemClock.elapsedRealtime();if(elapsed>=0)rtt=elapsed;
        note="Direct link established; exchanging packets.";render();
    }
    private void listen(int gen,int epoch,InetAddress owner){
        try{
            if(!bindAddress(groupInterface).equals(owner))throw new IOException("group address mismatch");
            server=new ServerSocket();server.bind(new InetSocketAddress(owner,8089));final ServerSocket local=server;final String iface=groupInterface;final ChatMailbox box=mailbox;final NativeSession relay=bridge;
            Thread thread=new Thread(()->{
                while(!local.isClosed())try(Socket s=local.accept()){
                    s.setSoTimeout(3000);
                    if(!sameSubnet(iface,owner,s.getInetAddress()))continue;
                    ChatWire frame=ChatWire.read(s.getInputStream());validatePeer(frame);NativeWire incoming=NativeWire.read(s.getInputStream());box.accept(frame);relay.accept(incoming,s.getLocalAddress(),s.getInetAddress());if(box.ready())relay.tick();box.outgoing().write(s.getOutputStream());relay.outgoing().write(s.getOutputStream());
                    main.post(()->seenPacket(frame,-1,gen,epoch));
                }catch(Exception e){if(local.isClosed())return;}
            },"mesh-direct-listener");thread.setDaemon(true);thread.start();
        }catch(Exception e){note="Direct link exists, but probe bind failed.";render();}
    }
    private void probe(int gen,int epoch,InetAddress owner,String iface){
        final ChatMailbox box=mailbox;final NativeSession relay=bridge;
        Thread thread=new Thread(()->{
            while(running&&gen==generation&&connected&&epoch==linkEpoch){
                long begin=SystemClock.elapsedRealtime();ChatWire received=null;
                try(Socket s=new Socket()){
                    InetAddress local=bindAddress(iface);
                    if(!owner.isSiteLocalAddress())throw new IOException("Non-local group owner");
                    s.bind(new InetSocketAddress(local,0));s.connect(new InetSocketAddress(owner,8089),1000);s.setSoTimeout(3000);
                    box.outgoing().write(s.getOutputStream());relay.outgoing().write(s.getOutputStream());ChatWire f=ChatWire.read(s.getInputStream());validatePeer(f);NativeWire incoming=NativeWire.read(s.getInputStream());box.accept(f);relay.accept(incoming,s.getLocalAddress(),s.getInetAddress());if(box.ready())relay.tick();received=f;
                }catch(Exception ignored){}
                final ChatWire frame=received;final long elapsed=SystemClock.elapsedRealtime()-begin;
                main.post(()->{if(running&&gen==generation&&connected&&epoch==linkEpoch){if(frame!=null)seenPacket(frame,elapsed,gen,epoch);else {misses++;render();}}});
                try{Thread.sleep(1000);}catch(InterruptedException e){return;}
            }
        },"mesh-direct-probe");thread.setDaemon(true);thread.start();
    }
    String bridgeStatus(){NativeSession b=bridge;return b==null?"Connect both lab phones first.":b.status();}
    void sendMessage(String text)throws IOException{
        ChatMailbox box=mailbox;
        if(box==null||!connected)throw new IOException("Wait for a connected peer");
        box.queue(text);render();
    }
    void simulateDisconnect(){
        if(!running||!connected||simulating)return;
        int priorOk=ok,priorMiss=misses,priorReplies=replies,priorLoss=linkLosses+1;
        reset("Simulated out of range");
        simulating=true;
        int gen=generation;
        long until=SystemClock.elapsedRealtime()+45000;
        Runnable countdown=new Runnable(){
            public void run(){
                if(!simulating||gen!=generation)return;
                long left=Math.max(0,until-SystemClock.elapsedRealtime());
                statusText="Simulated out of range: "+((left+999)/1000)+"s remaining\nTest group and advertisements stopped. Normal Wi-Fi unchanged.\nPrior packets: "+priorOk+" OK / "+priorMiss+" missed.";
                if(left>0){main.postDelayed(this,Math.min(left,1000));return;}
                simulating=false;begin();if(!running){end(note);return;}ok=priorOk;misses=priorMiss;replies=priorReplies;linkLosses=priorLoss;render();
            }
        };
        countdown.run();
    }
    private void render(){
        statusText="Node "+node+" / session "+session+"\n"+note+"\nInternet uplink: "+(offline()?"not validated":"detected (not used for probes)")+"\nDirect packets: "+ok+" OK / "+misses+" missed"+(listenerRole?" (listener counts received only)":"")+"; link losses "+linkLosses+"\nLast packet: "+(lastPacket==0?"none":((SystemClock.elapsedRealtime()-lastPacket)/1000)+"s ago")+(rtt<0?"":" / "+rtt+"ms RTT");
        StringBuilder b=new StringBuilder("Discovery responses: "+replies+"\nNearby Mesh invitations ("+peers.size()+")");
        for(Peer p:peers.values())b.append("\nMesh-").append(p.id).append("-").append(p.session).append(" · ").append((SystemClock.elapsedRealtime()-p.seen)/1000).append("s ago");
        listText=b.toString();
    }
    void choosePeer(String id){
        if(!running||requested||connected)return;
        Peer p=peers.get(id);if(p==null||SystemClock.elapsedRealtime()-p.seen>30000)return;
        selected=id;
        // Session-only selection; forget on expiry or stop.

        note="Selected "+id+"; waiting for the matching peer.";
        if(node.compareTo(id)<0)join(p.address,generation);
        else checkGroup(generation);
        render();
    }
    private void touchSelected(){Peer p=peers.get(selected);if(p!=null)p.seen=SystemClock.elapsedRealtime();}
    private void closeServer(){NativeSession relay=bridge;bridge=null;if(relay!=null)relay.close();if(server!=null){try{server.close();}catch(IOException ignored){}server=null;}}
    private void reset(String reason){
        boolean wasRunning=running;simulating=false;running=false;generation++;linkEpoch++;mailbox=null;registering=false;closeServer();
        if(wasRunning&&manager!=null&&channel!=null){
            try{manager.stopPeerDiscovery(channel,null);if(service!=null)manager.removeLocalService(channel,service,null);if(discovery!=null)manager.removeServiceRequest(channel,discovery,null);if(connected||wasConnected)manager.removeGroup(channel,null);else if(requested){manager.cancelConnect(channel,null);needsRegistration=true;}}catch(Exception ignored){}
        }
        connected=false;requested=false;wasConnected=false;service=null;discovery=null;peers.clear();selected="";linkExpected="";note=reason;
        render();
    }

    private void end(String reason){
        reset(reason);main.removeCallbacks(limit);
        if(wakeLock!=null){if(wakeLock.isHeld())wakeLock.release();wakeLock=null;}
        if(foreground){foreground=false;stopForeground(STOP_FOREGROUND_REMOVE);}
        stopSelf();
    }
    @Override public void onDestroy(){
        end("Closed");main.removeCallbacksAndMessages(null);
        try{unregisterReceiver(receiver);}catch(Exception ignored){}
        MeshRegistry.discoveryStopped();super.onDestroy();
    }
}
