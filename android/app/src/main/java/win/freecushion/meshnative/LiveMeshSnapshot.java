package win.freecushion.meshnative;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Small, deterministic launcher-to-core protocol. No payload or secret keys. */
final class LiveMeshSnapshot {
    static final int MAX_BYTES = 1024;
    static final long RENEW_MS = 15_000;
    static final long VERIFIED_LEASE_MS = 45_000;

    private LiveMeshSnapshot() {}

    static byte[] encode(long revision, List<MeshRegistry.Link> links) {
        if (revision < 0 || links.size() > MeshLinkTable.MAX_LINKS) {
            throw new IllegalArgumentException("Invalid mesh route snapshot");
        }
        boolean scoped=links.stream().anyMatch(link->link.network!=0);
        StringBuilder result = new StringBuilder(scoped?"fmesh2 ":"fmesh1 ").append(revision).append('\n');
        Set<String> keys = new HashSet<>(), endpoints = new HashSet<>();
        Set<Integer> scopedPorts=new HashSet<>();
        for (MeshRegistry.Link link : links) {
            if (!privateIpv4(link.local) || !privateIpv4(link.remote) || link.local.equals(link.remote)
                    || !validPort(link.localPort) || !validPort(link.remotePort)
                    || !link.key.matches("[0-9a-f]{64}") || link.key.matches("0{64}")
                    || !keys.add(link.key) || !endpoints.add(link.remote + ":" + link.remotePort)) {
                throw new IllegalArgumentException("Invalid mesh route");
            }
            if(link.network!=0&&!scopedPorts.add(link.localPort))throw new IllegalArgumentException("Duplicate scoped port");
            result.append(link.local).append(':').append(link.localPort).append(' ')
                    .append(link.remote).append(':').append(link.remotePort).append(' ')
                    .append(link.key);
            if(scoped)result.append(' ').append(Long.toUnsignedString(link.network));
            result.append('\n');
        }
        for(MeshRegistry.Link link:links)if(link.network==0&&scopedPorts.contains(link.localPort))throw new IllegalArgumentException("Scoped port overlaps base");
        byte[] bytes = result.toString().getBytes(StandardCharsets.US_ASCII);
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Mesh snapshot too large");
        return bytes;
    }

    static long revision(byte[] bytes) {
        if (bytes.length > MAX_BYTES) return -1;
        String text = new String(bytes, StandardCharsets.US_ASCII);
        int line = text.indexOf('\n');
        if (line < 0 || (!text.startsWith("fmesh1 ")&&!text.startsWith("fmesh2 "))) return -1;
        try { return Long.parseLong(text.substring(7, line)); }
        catch (NumberFormatException e) { return -1; }
    }

    static boolean fresh(long now, long confirmed) {
        return confirmed >= 0 && now >= confirmed && now - confirmed < VERIFIED_LEASE_MS;
    }

    private static boolean validPort(int port) { return port >= 1024 && port <= 65535; }

    private static boolean privateIpv4(String value) {
        if (!value.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) return false;
        String[] parts = value.split("\\.");
        int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            if (parts[i].length() > 1 && parts[i].startsWith("0")) return false;
            octets[i] = Integer.parseInt(parts[i]);
            if (octets[i] > 255) return false;
        }
        return octets[0] == 10 || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
                || (octets[0] == 192 && octets[1] == 168);
    }
}
