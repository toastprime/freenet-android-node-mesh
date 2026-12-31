package win.freecushion.meshnative;

/** Shared timing constraints for active routes and scoped group recovery. */
final class MeshTiming {
    static final long WAKE_LEASE_MS = 12_000;
    // An authenticated mesh peer must be reachable with the screen off.
    // Renew only on successful exchanges; if the link stalls this expires.
    static final long ROUTING_WAKE_LEASE_MS = 180_000;
    static final long ROUTING_WAKE_RENEW_MS = 60_000;
    static final long OWNED_GROUP_TTL_MS = 120_000;
    static final long IDLE_HEARTBEAT_MS = 15_000;
    static final int IDLE_READ_TIMEOUT_MS = 60_000;
    static boolean renewRoutingWake(boolean held,long now,long renewedAt) {
        return !held || renewedAt==0 || now-renewedAt>=ROUTING_WAKE_RENEW_MS;
    }
    static boolean exactPeerAddress(String expected,String actual) {
        return expected!=null&&actual!=null&&expected.matches("(?i)([0-9a-f]{2}:){5}[0-9a-f]{2}")
            &&!expected.equalsIgnoreCase("02:00:00:00:00:00")
            &&!expected.equalsIgnoreCase("00:00:00:00:00:00")
            &&expected.equalsIgnoreCase(actual);
    }
    static boolean recentOwnedGroup(String expected,String actual,long now,long savedAt) {
        return savedAt>0&&now>=savedAt&&now-savedAt<=OWNED_GROUP_TTL_MS&&exactPeerAddress(expected,actual);
    }
}
