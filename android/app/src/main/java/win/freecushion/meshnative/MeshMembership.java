package win.freecushion.meshnative;

import java.util.*;

/** Conservative membership rules for Android's sometimes-redacted P2P addresses. */
final class MeshMembership {
    static boolean masked(String address){
        return address==null||address.equals("02:00:00:00:00:00")||address.equals("00:00:00:00:00:00");
    }
    static boolean matches(String advertised,List<String> members,boolean singleUnambiguous){
        if(!MeshTiming.exactPeerAddress(advertised,advertised))return false;
        for(String member:members)if(MeshTiming.exactPeerAddress(advertised,member))return true;
        return singleUnambiguous&&members.size()==1&&masked(members.get(0));
    }
    static boolean exactGroup(List<String> saved,List<String> actual){
        if(saved.isEmpty()||saved.size()!=actual.size())return false;
        Set<String> a=new HashSet<>(),b=new HashSet<>();
        for(String member:saved){if(!MeshTiming.exactPeerAddress(member,member))return false;a.add(member.toLowerCase(Locale.ROOT));}
        for(String member:actual){if(!MeshTiming.exactPeerAddress(member,member))return false;b.add(member.toLowerCase(Locale.ROOT));}
        return a.size()==saved.size()&&b.size()==actual.size()&&a.equals(b);
    }
}
