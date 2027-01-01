package win.freecushion.meshnative;

import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import static org.junit.Assert.*;

public class LiveMeshSnapshotTest {
    private static String key(char value) { return String.join("", Collections.nCopies(64, Character.toString(value))); }
    private static MeshRegistry.Link link(String remote, char digit) {
        return new MeshRegistry.Link("192.168.49.1", remote, key(digit), 31388, 31389);
    }

    @Test public void exactProtocolAndEmptyRetirementSnapshot() {
        byte[] bytes = LiveMeshSnapshot.encode(17, Arrays.asList(link("192.168.49.2", 'a'), link("192.168.49.3", 'b')));
        assertEquals("fmesh1 17\n192.168.49.1:31388 192.168.49.2:31389 " + key('a') +
                "\n192.168.49.1:31388 192.168.49.3:31389 " + key('b') + "\n", new String(bytes, StandardCharsets.US_ASCII));
        assertEquals(17, LiveMeshSnapshot.revision(bytes));
        assertEquals("fmesh1 18\n", new String(LiveMeshSnapshot.encode(18, Collections.emptyList()), StandardCharsets.US_ASCII));
    }

    @Test public void managedRouteUsesDistinctPortAndOpaqueLocalHandle(){
        MeshRegistry.Link direct=link("192.168.49.2",'a');
        MeshRegistry.Link station=new MeshRegistry.Link("192.168.137.2","192.168.137.1",key('b'),41400,31389,123L);
        byte[] bytes=LiveMeshSnapshot.encode(19,Arrays.asList(direct,station));
        assertEquals(19,LiveMeshSnapshot.revision(bytes));
        assertEquals("fmesh2 19\n192.168.49.1:31388 192.168.49.2:31389 "+key('a')+
            " 0\n192.168.137.2:41400 192.168.137.1:31389 "+key('b')+" 123\n",
            new String(bytes,StandardCharsets.US_ASCII));
        MeshLinkTable table=new MeshLinkTable();
        Object owner=new Object();
        assertEquals(MeshLinkTable.Admission.ADDED,table.admit(owner,direct,true));
        Object router=new Object();
        assertEquals(MeshLinkTable.Admission.ADDED,table.admit(router,station,true));
        assertTrue(table.clear(router));
        assertEquals(Collections.singletonList(direct),table.snapshot());
        MeshRegistry.Link clash=new MeshRegistry.Link("192.168.137.2","192.168.137.1",key('b'),31388,31389,123L);
        assertEquals(MeshLinkTable.Admission.REJECTED,table.admit(router,clash,true));
        try{LiveMeshSnapshot.encode(20,Arrays.asList(direct,clash));fail("Scoped port collision");}
        catch(IllegalArgumentException expected){}
        assertEquals(MeshLinkTable.Admission.REJECTED,table.admit(router,station,false));
    }

    @Test public void rejectPublicLoopbackInvalidAndDuplicateRoutes() {
        for (String ip : Arrays.asList("127.0.0.1", "8.8.8.8", "192.168.49.1", "192.168.49.099", "172.32.0.1", "10.0.0.999")) {
            try { LiveMeshSnapshot.encode(1, Collections.singletonList(link(ip, 'a'))); fail("Accepted invalid route " + ip); }
            catch (IllegalArgumentException expected) {}
        }
        try { LiveMeshSnapshot.encode(1, Arrays.asList(link("192.168.49.2", 'a'), link("192.168.49.3", 'a'))); fail("Accepted duplicate peer"); }
        catch (IllegalArgumentException expected) {}
        try { LiveMeshSnapshot.encode(1, Collections.singletonList(link("192.168.49.2", '0'))); fail("Accepted zero key"); }
        catch (IllegalArgumentException expected) {}
    }

    @Test public void verifiedLeaseExpiresIndependently() {
        assertTrue(LiveMeshSnapshot.fresh(45_999, 1_000));
        assertFalse(LiveMeshSnapshot.fresh(46_000, 1_000));
        assertFalse(LiveMeshSnapshot.fresh(1_000, 2_000));
        assertFalse(LiveMeshSnapshot.fresh(1_000, -1));
        assertEquals(-1, LiveMeshSnapshot.revision("broken snapshot".getBytes(StandardCharsets.US_ASCII)));
    }

    @Test public void liveNodeStartsWithStableSocketEvenWithoutPeersOrPublicSeeds() {
        assertEquals(Arrays.asList("--network-address", "0.0.0.0", "--network-port", "31388"),
                MeshLaunchArguments.liveRouting(31388, Collections.emptyList()));
    }

    @Test public void liveNodeOnlyReceivesExplicitWanSeedsAsLaunchArguments() {
        String seed = "198.51.100.14:31337," + key('c');
        List<String> args = MeshLaunchArguments.liveRouting(31388, Collections.singletonList(seed));
        assertEquals(Arrays.asList("--network-address", "0.0.0.0", "--network-port", "31388", "--gateway", seed), args);
        assertFalse(args.contains("--is-gateway"));
        assertFalse(args.contains("--public-network-address"));
    }
}
