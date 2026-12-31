package win.freecushion.meshnative;

import java.util.*;

/** In-memory peer discovery only. No stable identity, route, or file persistence. */
final class MeshDirectory {
    static final long TTL_MS=90_000, RETRY_COOLDOWN_MS=15_000;
    static final int MAX_PEERS=8;
    static final class Candidate {
        final MeshInvitation invitation;
        final String address;
        final long firstSeen,lastSeen;
        Candidate(MeshInvitation invitation,String address,long firstSeen,long lastSeen){
            this.invitation=invitation;this.address=address;this.firstSeen=firstSeen;this.lastSeen=lastSeen;
        }
    }
    private final MeshInvitation own;
    private final Map<String,Candidate> candidates=new HashMap<>();
    private final Map<String,Long> failedUntil=new HashMap<>();
    MeshDirectory(MeshInvitation own){this.own=own;}
    synchronized boolean observe(MeshInvitation invitation,String address,long now){
        expire(now);
        if(invitation==null||own.same(invitation)||!MeshTiming.exactPeerAddress(address,address))return false;
        Candidate old=candidates.get(invitation.key);
        if(old!=null&&(!old.invitation.same(invitation)||!old.address.equalsIgnoreCase(address)))return false;
        if(old==null&&candidates.size()>=MAX_PEERS)return false;
        candidates.put(invitation.key,new Candidate(invitation,address,old==null?now:old.firstSeen,now));
        return true;
    }
    synchronized void expire(long now){candidates.values().removeIf(c->now-c.lastSeen>TTL_MS);failedUntil.entrySet().removeIf(e->e.getValue()<=now||!candidates.containsKey(e.getKey()));}
    synchronized Candidate byKey(String key,long now){expire(now);return candidates.get(key);}
    synchronized Candidate byAddress(String address,long now){
        expire(now);
        List<Candidate> matching=new ArrayList<>();
        for(Candidate c:candidates.values())if(MeshTiming.exactPeerAddress(c.address,address))matching.add(c);
        return matching.size()==1?matching.get(0):null;
    }
    synchronized List<Candidate> snapshot(long now){
        expire(now);return new ArrayList<>(candidates.values());
    }
    synchronized List<Candidate> available(long now){
        expire(now);ArrayList<Candidate> result=new ArrayList<>();for(Candidate candidate:candidates.values())if(!failedUntil.containsKey(candidate.invitation.key))result.add(candidate);return result;
    }
    synchronized Candidate select(long now){
        // No grace period on the first attempt. Only failed candidates cool off.
        return available(now).stream()
            .max(Comparator.comparing(c->c.invitation.key)).orElse(null);
    }
    synchronized void failed(String key,long now){expire(now);if(candidates.containsKey(key))failedUntil.put(key,now+RETRY_COOLDOWN_MS);}
}
