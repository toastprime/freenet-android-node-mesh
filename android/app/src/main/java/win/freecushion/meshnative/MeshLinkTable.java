package win.freecushion.meshnative;

import java.util.*;

/** Volatile, bounded set of authenticated links. One owner token per session. */
final class MeshLinkTable {
    static final int MAX_LINKS = 5;
    private final Map<Object,MeshRegistry.Link> links = new HashMap<>();
    enum Admission { ADDED, UNCHANGED, REJECTED }

    synchronized boolean publish(Object owner,MeshRegistry.Link link) {
        return admit(owner,link)==Admission.ADDED;
    }
    synchronized Admission admit(Object owner,MeshRegistry.Link link) {
        return admit(owner,link,false);
    }
    synchronized Admission admit(Object owner,MeshRegistry.Link link,boolean multiInterface) {
        MeshRegistry.Link old=links.get(owner);
        if(link.equals(old))return Admission.UNCHANGED;
        if(old==null&&links.size()>=MAX_LINKS)return Admission.REJECTED;
        if(link.network!=0&&!multiInterface)return Admission.REJECTED;
        for(Map.Entry<Object,MeshRegistry.Link> entry:links.entrySet()){
            if(entry.getKey()==owner)continue;
            MeshRegistry.Link other=entry.getValue();
            boolean bothDefault=other.network==0&&link.network==0;
            boolean portConflict=bothDefault?other.localPort!=link.localPort:other.localPort==link.localPort;
            if((!multiInterface&&!other.local.equals(link.local))||portConflict||
                other.key.equals(link.key)||other.remote.equals(link.remote))return Admission.REJECTED;
        }
        links.put(owner,link);
        return Admission.ADDED;
    }
    synchronized boolean clear(Object owner){return links.remove(owner)!=null;}
    synchronized void clear(){links.clear();}
    synchronized List<MeshRegistry.Link> snapshot(){
        ArrayList<MeshRegistry.Link> result=new ArrayList<>(links.values());
        result.sort(Comparator.comparing(MeshRegistry.Link::gateway));
        return Collections.unmodifiableList(result);
    }
}
