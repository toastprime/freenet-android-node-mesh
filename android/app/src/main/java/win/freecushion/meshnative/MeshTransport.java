package win.freecushion.meshnative;

import android.content.Context;
import android.os.SystemClock;
import java.io.*;
import java.net.*;
import java.security.GeneralSecurityException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Bounded per-peer control sessions over one Android-authorized P2P group. */
final class MeshTransport implements AutoCloseable {
    static final int PORT=8089, HANDSHAKE_MS=10_000, CONNECT_MS=5_000, PENDING_LIMIT=1;
    interface Listener { void changed(int connected,String detail); }
    static final class Group {
        final String iface,ownerAddress;
        final InetAddress owner;
        final boolean localOwner;
        final List<String> members;
        Group(String iface,InetAddress owner,boolean localOwner,String ownerAddress,List<String> members){
            this.iface=iface;this.owner=owner;this.localOwner=localOwner;this.ownerAddress=ownerAddress;
            this.members=Collections.unmodifiableList(new ArrayList<>(members));
        }
        boolean sameLink(Group other){
            return other!=null&&iface.equals(other.iface)&&owner.equals(other.owner)&&localOwner==other.localOwner;
        }
    }
    private static final class Connection {
        final Socket socket;final NativeSession relay;final String peerAddress;
        Connection(Socket socket,NativeSession relay,String peerAddress){this.socket=socket;this.relay=relay;this.peerAddress=peerAddress;}
        void close(){relay.close();try{socket.close();}catch(IOException ignored){}}
    }
    private final Context context;
    private final MeshRoundTrip.Identity identity;
    private final MeshDirectory directory;
    private final Listener listener;
    private final MeshDirectory.Candidate intended;
    private final Map<InetAddress,Socket> pending=new ConcurrentHashMap<>();
    private final Map<String,Connection> admitted=new ConcurrentHashMap<>();
    private final Set<Socket> sockets=ConcurrentHashMap.newKeySet();
    private volatile boolean closed;
    private volatile Group group;
    private volatile ServerSocket server;
    private String lastStatus="";
    MeshTransport(Context context,MeshRoundTrip.Identity identity,MeshDirectory directory,Group group,
                  MeshDirectory.Candidate intended,Listener listener){
        this.context=context.getApplicationContext();this.identity=identity;this.directory=directory;this.group=group;
        this.intended=intended;this.listener=listener;
    }
    int admittedCount(){return admitted.size();}
    int pendingCount(){return pending.size();}
    synchronized void report(String text){
        if(closed)return;String value=admitted.size()+":"+text;
        if(!value.equals(lastStatus)){lastStatus=value;listener.changed(admitted.size(),text);}
    }
    void start(){
        Thread thread=new Thread(group.localOwner?this::listen:this::connect,"mesh-group-control");
        thread.setDaemon(true);thread.start();
    }
    void updateMembers(Group snapshot){
        if(closed||!group.sameLink(snapshot))return;group=snapshot;
        if(!snapshot.localOwner||snapshot.members.stream().anyMatch(MeshMembership::masked))return;
        for(Connection connection:admitted.values()){
            if(connection.peerAddress!=null&&!MeshMembership.matches(connection.peerAddress,snapshot.members,false))
                connection.close();
        }
    }
    private static InetAddress localAddress(Group g)throws IOException{
        NetworkInterface iface=NetworkInterface.getByName(g.iface);
        if(iface==null)throw new IOException("P2P interface unavailable");
        for(InetAddress ip:Collections.list(iface.getInetAddresses()))if(ip instanceof Inet4Address&&ip.isSiteLocalAddress())return ip;
        throw new IOException("P2P IPv4 unavailable");
    }
    private static boolean sameSubnet(Group g,InetAddress local,InetAddress remote)throws IOException{
        if(!(local instanceof Inet4Address)||!(remote instanceof Inet4Address)||!remote.isSiteLocalAddress()||local.equals(remote))return false;
        NetworkInterface iface=NetworkInterface.getByName(g.iface);if(iface==null)return false;
        for(InterfaceAddress address:iface.getInterfaceAddresses()){
            if(!local.equals(address.getAddress()))continue;
            int bits=address.getNetworkPrefixLength();if(bits<1||bits>32)return false;
            byte[] a=local.getAddress(),b=remote.getAddress();
            for(int i=0;i<bits;i++){int mask=1<<(7-i%8);if((a[i/8]&mask)!=(b[i/8]&mask))return false;}
            return true;
        }
        return false;
    }
    private synchronized boolean track(Socket socket){
        if(closed)return false;sockets.add(socket);return true;
    }
    private void listen(){
        while(!closed){
            try(ServerSocket localServer=new ServerSocket()){
                Group g=group;InetAddress ip=localAddress(g);
                if(!ip.equals(g.owner))throw new IOException("P2P owner interface not ready");
                localServer.bind(new InetSocketAddress(ip,PORT));
                synchronized(this){if(closed)return;server=localServer;}
                report("Group owner listening for mesh control");
                while(!closed){
                    Socket socket=localServer.accept();
                    boolean handedOff=false;
                    try{
                        InetAddress remote=socket.getInetAddress();
                        if(admitted.size()>=MeshLinkTable.MAX_LINKS||pending.size()>=PENDING_LIMIT||
                            !sameSubnet(group,ip,remote)||pending.putIfAbsent(remote,socket)!=null)continue;
                        if(!track(socket))return;
                        Thread worker=new Thread(()->serve(socket),"mesh-peer-control");
                        worker.setDaemon(true);worker.start();handedOff=true;
                    }finally{
                        if(!handedOff){
                            pending.remove(socket.getInetAddress(),socket);sockets.remove(socket);
                            try{socket.close();}catch(IOException ignored){}
                        }
                    }
                }
            }catch(IOException|RuntimeException error){if(!closed){report("Owner listener retry: "+error.getClass().getSimpleName());pause(2_000);}}
            finally{server=null;}
        }
    }
    private MeshDirectory.Candidate expectedOwner(){
        Group g=group;long now=SystemClock.elapsedRealtime();
        if(intended!=null&&(MeshMembership.masked(g.ownerAddress)||MeshTiming.exactPeerAddress(intended.address,g.ownerAddress)))return intended;
        MeshDirectory.Candidate known=directory.byAddress(g.ownerAddress,now);
        if(known!=null)return known;
        return null;
    }
    private MeshDirectory.Candidate expectedClient(MeshRoundTrip.Packet hello)throws IOException{
        MeshDirectory.Candidate found=directory.byKey(hello.sender.key,SystemClock.elapsedRealtime());
        if(found==null)return null;
        // If the OS exposes exact member addresses, a discovered candidate must be one of them.
        List<String> members=group.members;
        if(!members.isEmpty()&&members.stream().noneMatch(MeshMembership::masked)&&
            !MeshMembership.matches(found.address,members,false))throw new IOException("Peer is not a group member");
        if(!found.invitation.same(hello.sender))throw new IOException("Discovered invitation changed");
        return found;
    }
    private void serve(Socket socket){
        NativeSession relay=new NativeSession(context);Connection connection=null;String id=null;
        try(Socket s=socket){
            s.setSoTimeout(HANDSHAKE_MS);
            MeshRoundTrip.Packet client=MeshRoundTrip.Packet.read(deadline(s,HANDSHAKE_MS));
            MeshDirectory.Candidate expected=expectedClient(client);
            MeshRoundTrip.validateRequest(client,identity,expected!=null);
            if(!identity.replay.accept(client,SystemClock.elapsedRealtime()))throw new IOException("Duplicate request");
            id=client.sender.key;connection=new Connection(s,relay,expected==null?null:expected.address);
            synchronized(this){
                if(closed)return;
                if(admitted.size()>=MeshLinkTable.MAX_LINKS||admitted.containsKey(id))throw new IOException("Duplicate or full group");
                relay.accept(client.offer,s.getLocalAddress(),s.getInetAddress());relay.tick();
                admitted.put(id,connection);
            }
            MeshRoundTrip.reply(identity,client,relay.outgoing()).write(s.getOutputStream());
            pending.remove(s.getInetAddress(),s);
            report("Authenticated round trip complete");
            while(!closed){
                s.setSoTimeout(MeshTiming.IDLE_READ_TIMEOUT_MS);
                int first=s.getInputStream().read();
                if(first<0)throw new EOFException("Control closed");
                MeshRoundTrip.Packet ping=MeshRoundTrip.Packet.read(new SequenceInputStream(new ByteArrayInputStream(new byte[]{(byte)first}),deadline(s,HANDSHAKE_MS)));
                if(!ping.sender.same(client.sender))throw new IOException("Control sender changed");
                MeshRoundTrip.validateRequest(ping,identity,true);
                if(!identity.replay.accept(ping,SystemClock.elapsedRealtime()))throw new IOException("Duplicate request");
                relay.accept(ping.offer,s.getLocalAddress(),s.getInetAddress());relay.tick();
                MeshRoundTrip.reply(identity,ping,relay.outgoing()).write(s.getOutputStream());
                listener.changed(admitted.size(),"Authenticated round trip complete");
            }
        }catch(Exception error){if(!closed)report("Owner control ended: "+error.getClass().getSimpleName());}
        finally{
            relay.close();if(id!=null&&connection!=null)admitted.remove(id,connection);
            pending.remove(socket.getInetAddress(),socket);sockets.remove(socket);
            if(!closed)report("Group owner listening for mesh control");
        }
    }
    private void connect(){
        while(!closed){
            NativeSession relay=new NativeSession(context);Connection connection=null;String id=null;
            try(Socket socket=new Socket()){
                if(!track(socket))return;
                try{
                    Group g=group;InetAddress localAddr=localAddress(g);
                    if(!sameSubnet(g,localAddr,g.owner))throw new IOException("P2P subnet unavailable");
                    socket.bind(new InetSocketAddress(localAddr,0));socket.connect(new InetSocketAddress(g.owner,PORT),CONNECT_MS);
                    socket.setSoTimeout(HANDSHAKE_MS);
                    MeshDirectory.Candidate candidate=expectedOwner();
                    MeshInvitation expected=candidate==null?null:candidate.invitation;
                    MeshRoundTrip.Packet request=MeshRoundTrip.request(identity,expected,relay.outgoing());
                    request.write(socket.getOutputStream());
                    MeshRoundTrip.Packet owner=MeshRoundTrip.Packet.read(deadline(socket,HANDSHAKE_MS));
                    MeshRoundTrip.validateReply(owner,request,expected);
                    id=owner.sender.key;connection=new Connection(socket,relay,g.ownerAddress);
                    synchronized(this){
                        if(closed)return;
                        relay.accept(owner.offer,socket.getLocalAddress(),socket.getInetAddress());relay.tick();
                        admitted.put(id,connection);
                    }
                    report("Authenticated round trip complete");
                    while(!closed){
                        pause(MeshTiming.IDLE_HEARTBEAT_MS);
                        if(closed)break;
                        MeshRoundTrip.Packet ping=MeshRoundTrip.request(identity,owner.sender,relay.outgoing());
                        ping.write(socket.getOutputStream());
                        MeshRoundTrip.Packet pong=MeshRoundTrip.Packet.read(deadline(socket,HANDSHAKE_MS));
                        MeshRoundTrip.validateReply(pong,ping,owner.sender);
                        relay.accept(pong.offer,socket.getLocalAddress(),socket.getInetAddress());relay.tick();
                        listener.changed(admitted.size(),"Authenticated round trip complete");
                    }
                }finally{sockets.remove(socket);}
            }catch(Exception error){if(!closed)report("Client control retry: "+error.getClass().getSimpleName());}
            finally{
                relay.close();if(id!=null&&connection!=null)admitted.remove(id,connection);
                if(!closed)report("Group client reconnecting control");
            }
            if(!closed)pause(2_000);
        }
    }
    private static InputStream deadline(Socket socket,int millis)throws IOException{
        final long end=System.nanoTime()+millis*1_000_000L;
        return new FilterInputStream(socket.getInputStream()){
            private void check()throws IOException{
                long left=(end-System.nanoTime())/1_000_000L;
                if(left<=0)throw new SocketTimeoutException("Control transaction deadline");
                socket.setSoTimeout((int)Math.min(Integer.MAX_VALUE,left));
            }
            @Override public int read()throws IOException{check();return in.read();}
            @Override public int read(byte[] b,int off,int len)throws IOException{check();return in.read(b,off,len);}
        };
    }
    private static void pause(long millis){try{Thread.sleep(millis);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
    @Override public synchronized void close(){
        if(closed)return;closed=true;
        if(server!=null)try{server.close();}catch(IOException ignored){}
        for(Connection c:admitted.values())c.close();
        for(Socket s:sockets)try{s.close();}catch(IOException ignored){}
        admitted.clear();pending.clear();sockets.clear();
    }
}
