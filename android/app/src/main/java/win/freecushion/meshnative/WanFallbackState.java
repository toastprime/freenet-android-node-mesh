package win.freecushion.meshnative;

import java.util.Objects;

/** A validated network gets a chance first; failed public bootstrap permits mesh fallback. */
public final class WanFallbackState {
    public static final long RETRY_MS=120_000;
    private String failedNetwork;
    private long retryAt;
    public synchronized boolean usable(boolean allowed,String network,long now){
        return allowed&&(!Objects.equals(network,failedNetwork)||now>=retryAt);
    }
    public synchronized void failed(String network,long now){failedNetwork=network;retryAt=now+RETRY_MS;}
    public synchronized void confirmed(){failedNetwork=null;retryAt=0;}
}
