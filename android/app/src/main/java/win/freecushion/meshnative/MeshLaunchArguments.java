package win.freecushion.meshnative;

import java.util.*;

/** Standalone WAN, direct-only mesh, or dual-interface mesh gateway. */
public final class MeshLaunchArguments {
    private MeshLaunchArguments(){}
    /** Stable native socket; verified nearby links arrive through the private route file. */
    public static List<String> liveRouting(int port,List<String> publicSeeds){
        if(port<1024||port>65535||port==8089)throw new IllegalArgumentException("Invalid UDP port");
        ArrayList<String> out=new ArrayList<>(Arrays.asList("--network-address","0.0.0.0","--network-port",Integer.toString(port)));
        for(String seed:publicSeeds){
            if(!seed.matches("[0-9.]+:[0-9]{1,5},[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid public seed");
            out.addAll(Arrays.asList("--gateway",seed));
        }
        return out;
    }
    public static List<String> routing(MeshRegistry.Link mesh,int port,List<String> publicSeeds){
        return routingAll(mesh==null?Collections.emptyList():Collections.singletonList(mesh),port,publicSeeds);
    }
    public static List<String> routingAll(List<MeshRegistry.Link> peers,int port,List<String> publicSeeds){
        MeshRegistry.Link mesh=peers.isEmpty()?null:peers.get(0);
        if(port<1024||port>65535||port==8089)throw new IllegalArgumentException("Invalid UDP port");
        if(mesh==null&&publicSeeds.isEmpty())throw new IllegalArgumentException("No native routing path");
        if(peers.size()>MeshLinkTable.MAX_LINKS)throw new IllegalArgumentException("Too many mesh peers");
        Set<String> keys=new HashSet<>(),endpoints=new HashSet<>();
        for(MeshRegistry.Link peer:peers){
            if(peer.localPort!=port||!peer.local.equals(mesh.local))throw new IllegalArgumentException("Inconsistent mesh interface");
            if(!keys.add(peer.key)||!endpoints.add(peer.remote))throw new IllegalArgumentException("Duplicate mesh peer");
        }
        ArrayList<String> out=new ArrayList<>(Arrays.asList("--network-address",
            publicSeeds.isEmpty()&&mesh!=null?mesh.local:"0.0.0.0",
            "--network-port",Integer.toString(port)));
        if(mesh!=null)out.addAll(Arrays.asList("--is-gateway","--public-network-address",mesh.local,
            "--public-network-port",Integer.toString(port)));
        for(MeshRegistry.Link peer:peers)out.addAll(Arrays.asList("--gateway",peer.gateway()));
        for(String seed:publicSeeds){
            if(!seed.matches("[0-9.]+:[0-9]{1,5},[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid public seed");
            out.addAll(Arrays.asList("--gateway",seed));
        }
        if(publicSeeds.isEmpty())out.addAll(Arrays.asList("--min-number-of-connections","1","--max-number-of-connections",Integer.toString(Math.max(2,peers.size()+1))));
        return out;
    }
}
