package win.freecushion.meshnative;

/** Managed mode already restricts selection to the exact Network returned by our specifier. */
final class StationNetworkPolicy {
    private StationNetworkPolicy(){}
    static boolean accept(boolean managed,boolean wifi,boolean vpn,boolean validated,boolean internet){
        // Android can mark an app-owned local-only network VALIDATED without INTERNET.
        return wifi&&!vpn&&(managed?!internet:!validated);
    }
    static String sourceResult(java.net.InetAddress expected,java.net.InetAddress actual){
        if(actual==null||actual.isAnyLocalAddress())return "unavailable";
        return expected.equals(actual)?"match":"mismatch";
    }
}
