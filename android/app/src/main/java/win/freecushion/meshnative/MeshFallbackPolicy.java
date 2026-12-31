package win.freecushion.meshnative;

/** WAN-first: reachable gateways advertise; isolated peers initiate one attempt. */
final class MeshFallbackPolicy {
    private MeshFallbackPolicy(){}
    static boolean mayInitiate(boolean wanUsable,boolean groupFormed,boolean attemptPending){
        return !wanUsable&&!groupFormed&&!attemptPending;
    }
    static boolean mayInvite(boolean wanUsable,boolean owner,int admitted,int pending){
        return !wanUsable&&owner&&admitted<MeshLinkTable.MAX_LINKS&&pending==0;
    }
}
