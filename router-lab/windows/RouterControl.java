package win.freecushion.meshnative;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import javax.crypto.KeyAgreement;
import java.util.Arrays;

/** First private-lab milestone: one pinned client, existing signed v7 protocol.
 * No new packet format, forwarding, device discovery, or public admission.
 */
public final class RouterControl {
    static final int CONTROL_PORT = 8089;
    static final long LEASE_MS = 45_000;
    static final long HANDSHAKE_MS = 10_000;

    static boolean privateIpv4(InetAddress ip) {
        return ip instanceof Inet4Address && ip.isSiteLocalAddress();
    }
    static boolean subnet(InetAddress local, InetAddress peer, int prefix) {
        if (!privateIpv4(local) || !privateIpv4(peer) || local.equals(peer) || prefix < 8 || prefix > 30) return false;
        byte[] a = local.getAddress(), b = peer.getAddress();
        for (int i = 0; i < prefix; i++) {
            int mask = 1 << (7 - i % 8);
            if ((a[i / 8] & mask) != (b[i / 8] & mask)) return false;
        }
        return true;
    }
    static void exactInterface(InetAddress addr, int prefix) throws IOException {
        if (!privateIpv4(addr)) throw new IOException("Expected private lab IPv4 address");
        NetworkInterface iface = NetworkInterface.getByInetAddress(addr);
        if (iface == null || !iface.isUp() || iface.isLoopback()) throw new IOException("Lab interface unavailable");
        boolean matches = iface.getInterfaceAddresses().stream().anyMatch(a -> addr.equals(a.getAddress()) && a.getNetworkPrefixLength() == prefix);
        if (!matches) throw new IOException("Lab interface prefix changed");
        // Refuse overlapping IPv4 subnets on another active interface.
        for (NetworkInterface other : java.util.Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (other.equals(iface) || !other.isUp() || other.isLoopback()) continue;
            for (InterfaceAddress a : other.getInterfaceAddresses()) {
                InetAddress ip = a.getAddress();
                if (!(ip instanceof Inet4Address)) continue;
                int common = Math.min(prefix, a.getNetworkPrefixLength());
                if (ip.equals(addr) || subnet(addr, ip, common)) throw new IOException("Overlapping active private interface");
            }
        }
    }
    static final class Snapshot {
        private final Path path;
        private long revision;
        Snapshot(Path path) throws IOException {
            this.path = path.toAbsolutePath().normalize();
            if (Files.isSymbolicLink(this.path)) throw new IOException("Refusing symlink route file");
            if (Files.exists(this.path)) {
                if (!Files.isRegularFile(this.path) || Files.size(this.path) > 1024) throw new IOException("Invalid route file");
                String header = Files.readAllLines(this.path, StandardCharsets.US_ASCII).get(0);
                if (!header.matches("fmesh1 [0-9]+")) throw new IOException("Invalid route revision");
                revision = Long.parseLong(header.substring(7));
            }
            write("");
        }
        synchronized void write(String records) throws IOException {
            byte[] bytes = ("fmesh1 " + Math.addExact(revision, 1) + "\n" + records).getBytes(StandardCharsets.US_ASCII);
            if (bytes.length > 1024) throw new IOException("Snapshot too large");
            revision++;
            Path temp = Files.createTempFile(path.getParent(), ".mesh-route-", ".tmp");
            try {
                try (FileOutputStream out = new FileOutputStream(temp.toFile())) {
                    out.write(bytes); out.getFD().sync();
                }
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                if (!Arrays.equals(bytes, Files.readAllBytes(path))) throw new IOException("Route write did not verify");
            } finally { Files.deleteIfExists(temp); }
        }
    }
    static String route(InetAddress local, NativeWire own, InetAddress peer, NativeWire offer) throws IOException {
        if (offer.key.equals(own.key) || offer.key.matches("0{64}") || own.key.matches("0{64}") || !privateIpv4(local) || !privateIpv4(peer) || local.equals(peer)) throw new IOException("Invalid route identity");
        return local.getHostAddress() + ":" + own.port + " " + peer.getHostAddress() + ":" + offer.port + " " + offer.key + "\n";
    }
    static String publicFromSecret(byte[] secret) throws Exception {
        if(secret.length != 64) throw new IOException("Invalid transport secret length");
        String hex = new String(secret, StandardCharsets.US_ASCII);
        if(!hex.matches("[0-9a-f]{64}")) throw new IOException("Invalid transport secret encoding");
        byte[] encoded = MeshInvitation.hex("302e020100300506032b656e04220420"+hex);
        try {
            KeyFactory factory=KeyFactory.getInstance("X25519");
            KeyAgreement agreement=KeyAgreement.getInstance("X25519");
            agreement.init(factory.generatePrivate(new PKCS8EncodedKeySpec(encoded)));
            agreement.doPhase(factory.generatePublic(new X509EncodedKeySpec(MeshInvitation.hex("302a300506032b656e03210009"+"00".repeat(31)))),true);
            return NativeKeys.hex(agreement.generateSecret());
        } finally { Arrays.fill(encoded,(byte)0); }
    }
    static Path statePath(String raw) throws IOException {
        String userLocal=System.getenv("LOCALAPPDATA");
        if(userLocal==null)throw new IOException("LOCALAPPDATA unavailable");
        Path base=Path.of(userLocal,"FreeMeshRouterLab").toAbsolutePath().normalize();
        Path state=Path.of(raw).toAbsolutePath().normalize();
        if(!state.startsWith(base)||state.equals(base)||!state.getParent().equals(base))throw new IOException("State must be a dedicated child of the private lab root");
        if(Files.exists(base)&&!base.toRealPath().equals(base))throw new IOException("Redirected state root");
        if(Files.exists(state)&&!state.toRealPath().equals(state))throw new IOException("Redirected state folder");
        return state;
    }
    static void prepare(Path state)throws Exception {
        Files.createDirectories(state.getParent());
        Files.createDirectory(state); // No reuse of another node's identity or data.
        Path secrets=Files.createDirectories(state.resolve("data/secrets"));
        Files.createDirectories(state.resolve("config"));Files.createDirectories(state.resolve("logs"));
        NativeKeys key=NativeKeys.generate();
        try { Files.write(secrets.resolve("transport_keypair"),key.privateHex,StandardOpenOption.CREATE_NEW); }
        finally { Arrays.fill(key.privateHex,(byte)0); }
        new Snapshot(state.resolve("local-mesh.routes"));
        System.out.println("Dedicated lab identity and empty route file prepared. Public transport key: "+key.publicHex);
    }
    static void validate(MeshRoundTrip.Packet request, MeshRoundTrip.Identity local, MeshInvitation pinned, NativeWire own, long now) throws Exception {
        if (!request.sender.same(pinned)) throw new IOException("Unpinned client");
        MeshRoundTrip.validateRequest(request, local, true);
        if (request.offer.key.equals(own.key) || request.offer.key.matches("0{64}") || !local.replay.accept(request, now)) throw new IOException("Invalid or repeated request");
    }
    static InputStream deadline(Socket s, long millis) throws IOException {
        long end = System.nanoTime() + millis * 1_000_000L;
        return new FilterInputStream(s.getInputStream()) {
            void check() throws IOException {
                long left = (end - System.nanoTime()) / 1_000_000L;
                if (left <= 0) throw new SocketTimeoutException("Control deadline");
                s.setSoTimeout((int)left);
            }
            @Override public int read() throws IOException { check(); return in.read(); }
            @Override public int read(byte[] b, int p, int n) throws IOException { check(); return in.read(b,p,n); }
        };
    }
    static void serve(InetAddress local, int prefix, NativeWire own, MeshInvitation pinned, Snapshot snapshot) throws Exception {
        exactInterface(local, prefix);
        MeshRoundTrip.Identity identity = new MeshRoundTrip.Identity();
        System.out.println("Router ephemeral control key (public): " + identity.invitation.key);
        try (ServerSocket server = new ServerSocket()) {
            server.bind(new InetSocketAddress(local, CONTROL_PORT), 1);
            System.out.println("Private lab control listening on selected interface only");
            while (true) {
                try (Socket s = server.accept()) {
                    InetAddress peer = s.getInetAddress();
                    if (!subnet(local, peer, prefix)) continue;
                    NativeWire bound = null;
                    while (true) {
                        MeshRoundTrip.Packet request = MeshRoundTrip.Packet.read(deadline(s, bound == null ? HANDSHAKE_MS : LEASE_MS));
                        validate(request, identity, pinned, own, System.nanoTime()/1_000_000L);
                        if (bound != null && (!bound.key.equals(request.offer.key) || bound.port != request.offer.port)) throw new IOException("Changed transport identity");
                        bound = request.offer;
                        exactInterface(local, prefix);
                        snapshot.write(route(local, own, peer, bound));
                        MeshRoundTrip.reply(identity, request, own).write(s.getOutputStream());
                        System.out.println("Verified peer route renewed");
                    }
                } catch (Exception e) { System.out.println("Control session ended: " + e.getClass().getSimpleName()); }
                finally { snapshot.write(""); }
            }
        } finally { snapshot.write(""); }
    }
    static void require(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void selfTest() throws Exception {
        NativeKeys keys=NativeKeys.generate();
        try { require(publicFromSecret(keys.privateHex).equals(keys.publicHex),"X25519 public-key derivation mismatch"); }
        finally { Arrays.fill(keys.privateHex,(byte)0); }
        MeshRoundTrip.Identity server = new MeshRoundTrip.Identity(), client = new MeshRoundTrip.Identity(), stranger = new MeshRoundTrip.Identity();
        NativeWire own = new NativeWire("1".repeat(64), 31389), remote = new NativeWire("2".repeat(64), 31388);
        MeshRoundTrip.Packet req = MeshRoundTrip.request(client, server.invitation, remote);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(); req.write(bytes);
        MeshRoundTrip.Packet decoded = MeshRoundTrip.Packet.read(new ByteArrayInputStream(bytes.toByteArray()));
        validate(decoded, server, client.invitation, own, 100);
        MeshRoundTrip.validateReply(MeshRoundTrip.reply(server, decoded, own), req, server.invitation);
        try { validate(decoded, server, client.invitation, own, 101); throw new AssertionError("Replay accepted"); } catch (IOException expected) {}
        try { validate(MeshRoundTrip.request(stranger, server.invitation, remote), server, client.invitation, own, 101); throw new AssertionError("Unpinned client accepted"); } catch (IOException expected) {}
        byte[] tampered = bytes.toByteArray(); tampered[tampered.length-1] ^= 1;
        try { validate(MeshRoundTrip.Packet.read(new ByteArrayInputStream(tampered)), server, client.invitation, own, 102); throw new AssertionError("Tampered frame accepted"); } catch (IOException | GeneralSecurityException expected) {}
        InetAddress a = InetAddress.getByName("10.88.10.1"), b = InetAddress.getByName("10.88.10.2");
        require(subnet(a,b,24) && !subnet(a,InetAddress.getByName("10.88.11.2"),24), "Wrong subnet");
        require(!subnet(a,InetAddress.getLoopbackAddress(),24), "loopback allowed");
        Path dir = Files.createTempDirectory("freemesh-router-test");
        Path file = dir.resolve("local-mesh.routes");
        try {
            Snapshot snapshot = new Snapshot(file); snapshot.write(route(a,own,b,remote));
            require(Files.readString(file).equals("fmesh1 2\n10.88.10.1:31389 10.88.10.2:31388 " + remote.key + "\n"), "route format");
            Snapshot restarted = new Snapshot(file);
            require(Files.readString(file).equals("fmesh1 3\n"), "restart resurrected stale link");
            restarted.write(""); require(Files.readString(file).equals("fmesh1 4\n"), "revision not monotonic");
        } finally { Files.deleteIfExists(file); Files.deleteIfExists(dir); }
        System.out.println("PASS: v7 signed round trip, identity pin, nonce replay, tamper, subnet checks, atomic snapshot and restart floor");
    }
    public static void main(String[] args) throws Exception {
        if (args.length == 1 && args[0].equals("--self-test")) { selfTest(); return; }
        if(args.length==2&&args[0].equals("--prepare")){prepare(statePath(args[1]));return;}
        // Serve is intentionally explicit and one-peer only. Never infer a LAN target.
        if (args.length != 6 || !args[0].equals("--serve-private-lab")) throw new IllegalArgumentException("--self-test OR --prepare <private-state-folder> OR --serve-private-lab <local-ip> <prefix> <native-udp-port> <client-control-public-key> <private-state-folder>");
        InetAddress ip = InetAddress.getByName(args[1]);
        int prefix = Integer.parseInt(args[2]); exactInterface(ip,prefix);
        Path state=statePath(args[5]);
        Path secretFile=state.resolve("data/secrets/transport_keypair");
        if(Files.size(secretFile)!=64||!secretFile.toRealPath().startsWith(state))throw new IOException("Invalid private state identity");
        byte[] secret=Files.readAllBytes(secretFile);String publicKey;
        try{publicKey=publicFromSecret(secret);}finally{Arrays.fill(secret,(byte)0);}
        try(var channel=java.nio.channels.FileChannel.open(state.resolve("control.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);var lock=channel.tryLock()){
            if(lock==null)throw new IOException("Another control process owns this lab state");
            serve(ip,prefix,new NativeWire(publicKey,Integer.parseInt(args[3])),new MeshInvitation(args[4]),new Snapshot(state.resolve("local-mesh.routes")));
        }
    }
}
