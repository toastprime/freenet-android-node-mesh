package win.freecushion.meshnative;

import android.content.Context;
import android.net.*;
import java.io.*;
import java.net.*;
import java.nio.channels.DatagramChannel;
import java.util.*;

/** Manually associated or app-requested, pinned, local-only upstream for the private router lab.
 * The downstream Wi-Fi Direct actor remains independent. No global binding.
 */
final class StationTransport implements AutoCloseable {
    private final Context context;
    private final ConnectivityManager connectivity;
    private final InetAddress host;
    private final MeshInvitation pinned;
    private final MeshRoundTrip.Identity identity;
    private final Runnable verified;
    private final StationAssociation association;
    private volatile boolean closed;
    private Socket active;
    StationTransport(Context context,Runnable verified,Runnable associationSettled)throws Exception {
        this.context=context.getApplicationContext();this.verified=verified;
        String h=RouterLabSettings.host(context),p=RouterLabSettings.pin(context);
        if(!RouterLabSettings.enabled(context)||!RouterLabSettings.valid(h,p))throw new IOException("Router lab not configured");
        host=InetAddress.getByName(h);pinned=new MeshInvitation(p);identity=RouterLabSettings.identity();
        connectivity=context.getSystemService(ConnectivityManager.class);
        if(connectivity==null)throw new IOException("Network service unavailable");
        association=RouterLabSettings.managed(context)?new StationAssociation(connectivity,RouterLabSettings.sessionSsid(),RouterLabSettings.sessionPassword(),this::closeActive,associationSettled):null;
    }
    private static final class Link {
        final Network network;final InetAddress local;
        Link(Network network,InetAddress local){this.network=network;this.local=local;}
    }
    private Link selected()throws IOException {
        Link result=null;
        Network requested=association==null?null:association.selected();
        if(association!=null&&requested==null)throw new IOException("Local-only Wi-Fi request pending");
        for(Network network:association==null?connectivity.getAllNetworks():new Network[]{requested}){
            NetworkCapabilities caps=connectivity.getNetworkCapabilities(network);
            LinkProperties properties=connectivity.getLinkProperties(network);
            if(caps==null||properties==null||!StationNetworkPolicy.accept(association!=null,
               caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI),caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN),
               caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)))continue;
            for(LinkAddress address:properties.getLinkAddresses()){
                InetAddress local=address.getAddress();int prefix=address.getPrefixLength();
                if(!(local instanceof Inet4Address)||!local.isSiteLocalAddress()||local.equals(host)||prefix<8||prefix>30||!new IpPrefix(local,prefix).contains(host))continue;
                if(result!=null)throw new IOException("Ambiguous station network");
                NetworkInterface station=NetworkInterface.getByInetAddress(local);
                if(station==null||!station.isUp())continue;
                // A downstream or other active interface must not overlap the upstream subnet.
                for(NetworkInterface other:Collections.list(NetworkInterface.getNetworkInterfaces())){
                    if(other.equals(station)||!other.isUp()||other.isLoopback())continue;
                    for(InterfaceAddress a:other.getInterfaceAddresses()){
                        if(!(a.getAddress() instanceof Inet4Address))continue;
                        int common=Math.min(prefix,a.getNetworkPrefixLength());
                        if(common>0&&new IpPrefix(local,common).contains(a.getAddress()))throw new IOException("Overlapping station subnet");
                    }
                }
                result=new Link(network,local);
            }
        }
        if(result==null)throw new IOException("No distinct local Wi-Fi station route");
        return result;
    }
    // Compare route selection without sending packets or changing process binding.
    private static String probeUdp(Network network,InetAddress local,InetAddress remote,int port){
        try(DatagramChannel channel=DatagramChannel.open()){
            channel.bind(new InetSocketAddress(0));
            if(network!=null)network.bindSocket(channel.socket());
            channel.connect(new InetSocketAddress(remote,port));
            InetAddress source=((InetSocketAddress)channel.getLocalAddress()).getAddress();
            return StationNetworkPolicy.sourceResult(local,source);
        }catch(IOException|RuntimeException error){return "unavailable:"+error.getClass().getSimpleName();}
    }
    private void reportUdpSelection(Link link,int remotePort){
        String ordinary=probeUdp(null,link.local,host,remotePort);
        String scoped=probeUdp(link.network,link.local,host,remotePort);
        android.util.Log.i("FreenetMeshStation","Native UDP source probe: default="+ordinary+" scoped="+scoped);
    }
    void start(){Thread worker=new Thread(this::run,"mesh-station-lab");worker.setDaemon(true);worker.start();}
    private synchronized boolean track(Socket socket){if(closed)return false;active=socket;return true;}
    private static int stationPort()throws IOException{
        // Ask the OS for an unused port. The native process verifies and binds
        // it on the selected network before it ever sends a packet.
        for(int attempt=0;attempt<4;attempt++){
            try(DatagramSocket socket=new DatagramSocket(0)){
                int port=socket.getLocalPort();
                if(port>=1024&&port!=8089&&port!=MeshRegistry.port())return port;
            }
        }
        throw new IOException("No distinct station UDP port");
    }
    private void run(){
        while(!closed){
            NativeSession relay=null;
            try{
                if(association!=null)association.maintain();
                Link link=selected();
                long handle=link.network.getNetworkHandle();
                if(handle==0)throw new IOException("Missing station network handle");
                relay=new NativeSession(context,stationPort(),handle);
                try(Socket socket=link.network.getSocketFactory().createSocket()){
                    if(!track(socket))return;
                    socket.bind(new InetSocketAddress(link.local,0));socket.connect(new InetSocketAddress(host,MeshTransport.PORT),MeshTransport.CONNECT_MS);
                    boolean probed=false;
                    while(!closed){
                        Link current=selected();
                        if(!current.network.equals(link.network)||!current.local.equals(link.local))throw new IOException("Station route changed");
                        MeshRoundTrip.Packet req=MeshRoundTrip.request(identity,pinned,relay.outgoing());req.write(socket.getOutputStream());
                        MeshRoundTrip.Packet reply=MeshRoundTrip.Packet.read(deadline(socket));
                        MeshRoundTrip.validateReply(reply,req,pinned);
                        relay.accept(reply.offer,socket.getLocalAddress(),socket.getInetAddress());relay.tick();verified.run();
                        if(!probed){reportUdpSelection(link,reply.offer.port);probed=true;}
                        android.os.SystemClock.sleep(MeshTiming.IDLE_HEARTBEAT_MS);
                    }
                }
            }catch(Exception error){if(!closed)android.util.Log.i("FreenetMeshStation","Private station retry: "+error.getClass().getSimpleName());}
            finally{if(relay!=null)relay.close();synchronized(this){active=null;}}
            if(association!=null&&association.unavailable())return;
            if(!closed)android.os.SystemClock.sleep(5_000);
        }
    }
    private static InputStream deadline(Socket socket)throws IOException {
        final long end=System.nanoTime()+MeshTransport.HANDSHAKE_MS*1_000_000L;
        return new FilterInputStream(socket.getInputStream()){
            private void check()throws IOException{long left=(end-System.nanoTime())/1_000_000L;if(left<=0)throw new SocketTimeoutException("Control deadline");socket.setSoTimeout((int)left);}
            @Override public int read()throws IOException{check();return in.read();}
            @Override public int read(byte[] data,int off,int count)throws IOException{check();return in.read(data,off,count);}
        };
    }
    private synchronized void closeActive(){if(active!=null)try{active.close();}catch(IOException ignored){}}
    @Override public void close(){closed=true;closeActive();if(association!=null)association.close();}
}
