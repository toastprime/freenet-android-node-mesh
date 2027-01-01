package win.freecushion.meshnative;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.InetAddress;

public final class MeshProofTest {
    @Test public void maskedMembershipCannotAuthorizeMultipleClients(){
        String mac="aa:bb:cc:dd:ee:ff",mask="02:00:00:00:00:00";
        assertTrue(MeshMembership.matches(mac,java.util.Collections.singletonList(mask),true));
        assertFalse(MeshMembership.matches(mac,java.util.Collections.singletonList(mask),false));
        assertFalse(MeshMembership.matches(mac,java.util.Arrays.asList(mask,mask),true));
        assertTrue(MeshMembership.matches(mac,java.util.Arrays.asList(mask,mac),false));
    }
    @Test public void staleGroupCleanupRequiresExactCompleteMembership(){
        String a="aa:bb:cc:dd:ee:ff",b="aa:bb:cc:dd:ee:00",mask="02:00:00:00:00:00";
        assertTrue(MeshMembership.exactGroup(java.util.Arrays.asList(a,b),java.util.Arrays.asList(b,a)));
        assertFalse(MeshMembership.exactGroup(java.util.Arrays.asList(a,b),java.util.Arrays.asList(a,mask)));
        assertFalse(MeshMembership.exactGroup(java.util.Arrays.asList(a,b),java.util.Collections.singletonList(a)));
    }
    @Test public void groupOwnerRetainsRemainingRoutesWhenOneClientLeaves() throws Exception {
        MeshLinkTable table=new MeshLinkTable();
        Object a=new Object(),b=new Object();
        MeshRegistry.Link first=new MeshRegistry.Link("192.168.49.1","192.168.49.2",NativeKeys.generate().publicHex,31388,31389);
        MeshRegistry.Link second=new MeshRegistry.Link("192.168.49.1","192.168.49.3",NativeKeys.generate().publicHex,31388,31390);
        assertTrue(table.publish(a,first));
        assertTrue(table.publish(b,second));
        assertFalse(table.publish(a,first));
        assertFalse(table.publish(new Object(),first));
        assertEquals(MeshLinkTable.Admission.UNCHANGED,table.admit(a,first));
        assertEquals(MeshLinkTable.Admission.REJECTED,table.admit(new Object(),first));
        java.util.List<String> args=MeshLaunchArguments.routingAll(table.snapshot(),31388,java.util.Collections.emptyList());
        assertEquals(2,java.util.Collections.frequency(args,"--gateway"));
        assertTrue(args.contains(first.gateway()));assertTrue(args.contains(second.gateway()));
        assertTrue(table.clear(a));assertEquals(java.util.Collections.singletonList(second),table.snapshot());
        assertFalse(table.clear(a));
        assertTrue(table.clear(b));assertTrue(table.snapshot().isEmpty());
    }
    @Test public void groupPeerCapAndInterfaceIsolation() throws Exception {
        MeshLinkTable table=new MeshLinkTable();
        for(int i=0;i<MeshLinkTable.MAX_LINKS;i++){
            assertTrue(table.publish(new Object(),new MeshRegistry.Link("192.168.49.1","192.168.49."+(i+2),NativeKeys.generate().publicHex,31388,31389)));
        }
        assertFalse(table.publish(new Object(),new MeshRegistry.Link("192.168.49.1","192.168.49.99",NativeKeys.generate().publicHex,31388,31389)));
        assertEquals(MeshLinkTable.MAX_LINKS,table.snapshot().size());
        table.clear();
        assertTrue(table.publish(new Object(),new MeshRegistry.Link("192.168.49.1","192.168.49.2",NativeKeys.generate().publicHex,31388,31389)));
        assertFalse(table.publish(new Object(),new MeshRegistry.Link("192.168.50.1","192.168.50.2",NativeKeys.generate().publicHex,31388,31389)));
    }
    @Test public void heartbeatAndDiscoveryAreBounded() {
        assertEquals(15000L,MeshTiming.IDLE_HEARTBEAT_MS);
        assertTrue(MeshTiming.WAKE_LEASE_MS<MeshTiming.IDLE_HEARTBEAT_MS);
        assertTrue(MeshTiming.IDLE_READ_TIMEOUT_MS>=4*MeshTiming.IDLE_HEARTBEAT_MS);
    }
    @Test public void optInRouterKeepsIndependentInterfacesAndRevokesOnlyLostLink() throws Exception {
        MeshLinkTable table=new MeshLinkTable();Object upstream=new Object(),downstream=new Object();
        MeshRegistry.Link a=new MeshRegistry.Link("10.88.10.2","10.88.10.1",NativeKeys.generate().publicHex,31388,31389);
        MeshRegistry.Link b=new MeshRegistry.Link("192.168.49.1","192.168.49.2",NativeKeys.generate().publicHex,31388,31390);
        assertEquals(MeshLinkTable.Admission.ADDED,table.admit(upstream,a,true));
        assertEquals(MeshLinkTable.Admission.ADDED,table.admit(downstream,b,true));
        assertEquals(2,table.snapshot().size());
        assertEquals(MeshLinkTable.Admission.REJECTED,table.admit(new Object(),a,true));
        assertEquals(MeshLinkTable.Admission.REJECTED,table.admit(new Object(),new MeshRegistry.Link("10.88.10.2","10.88.10.3",NativeKeys.generate().publicHex,31399,31389),true));
        assertTrue(table.clear(upstream));assertEquals(java.util.Collections.singletonList(b),table.snapshot());
    }
    @Test public void authenticatedRoutingWakeIsRenewedAndBounded() {
        assertTrue(MeshTiming.ROUTING_WAKE_LEASE_MS>MeshTiming.IDLE_READ_TIMEOUT_MS);
        assertTrue(MeshTiming.ROUTING_WAKE_RENEW_MS<MeshTiming.ROUTING_WAKE_LEASE_MS);
        assertTrue(MeshTiming.renewRoutingWake(false,1_000,0));
        assertTrue(MeshTiming.renewRoutingWake(true,1_000,0));
        assertFalse(MeshTiming.renewRoutingWake(true,60_999,1_000));
        assertTrue(MeshTiming.renewRoutingWake(true,61_000,1_000));
        assertTrue(MeshTiming.renewRoutingWake(false,2_000,1_000));
    }
    @Test public void cleanupOnlyTargetsRecentExactPeer() {
        String peer="aa:bb:cc:dd:ee:ff";
        assertTrue(MeshTiming.recentOwnedGroup(peer,"AA:BB:CC:DD:EE:FF",12000,1000));
        assertFalse(MeshTiming.recentOwnedGroup(peer,"aa:bb:cc:dd:ee:00",12000,1000));
        assertFalse(MeshTiming.recentOwnedGroup(peer,"02:00:00:00:00:00",12000,1000));
        assertFalse(MeshTiming.recentOwnedGroup("02:00:00:00:00:00","02:00:00:00:00:00",12000,1000));
        assertFalse(MeshTiming.recentOwnedGroup(peer,peer,122001,1000));
        assertFalse(MeshTiming.recentOwnedGroup(peer,peer,12000,0));
    }
    @Test public void routingRolesAreIndependent() throws Exception {
        String key=NativeKeys.generate().publicHex;
        String seed="8.8.8.8:31337,"+key; // fixture only; no network access
        MeshRegistry.Link link=new MeshRegistry.Link("192.168.49.1","192.168.49.2",key,31388,31389);
        java.util.List<String> standalone=MeshLaunchArguments.routing(null,31388,java.util.Collections.singletonList(seed));
        assertFalse(standalone.contains("--is-gateway"));
        assertFalse(standalone.contains("--public-network-address"));
        assertTrue(standalone.contains(seed));
        java.util.List<String> mesh=MeshLaunchArguments.routing(link,31388,java.util.Collections.emptyList());
        assertTrue(mesh.contains("--is-gateway"));
        assertTrue(mesh.contains("192.168.49.1"));
        assertFalse(mesh.contains(seed));
        java.util.List<String> hybrid=MeshLaunchArguments.routing(link,31388,java.util.Collections.singletonList(seed));
        assertTrue(hybrid.contains(seed));
        assertEquals(2,java.util.Collections.frequency(hybrid,"--gateway"));
        try{MeshLaunchArguments.routing(null,31388,java.util.Collections.emptyList());fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void reusedIdentityDerivesSamePublicKey() throws Exception {
        NativeKeys keys = NativeKeys.generate();
        assertEquals(keys.publicHex, NativeSession.derivePublicHex(
            new String(keys.privateHex, StandardCharsets.US_ASCII)));
        java.util.Arrays.fill(keys.privateHex, (byte)0);
    }
    @Test public void meshOfferContainsPublicKeyAndConfiguredPort() throws Exception {
        String key = NativeKeys.generate().publicHex;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new NativeWire(key, 49123).write(out);
        NativeWire decoded = NativeWire.read(new ByteArrayInputStream(out.toByteArray()));
        assertEquals(key, decoded.key);
        assertEquals(49123, decoded.port);
        MeshRegistry.Link link = new MeshRegistry.Link("192.168.49.2", "192.168.49.1", key, 49124, decoded.port);
        assertEquals("192.168.49.1:49123,"+key, link.gateway());
    }
    @Test public void rejectsInvalidOffers() throws Exception {
        try { new NativeWire("private-data", 31388); fail(); } catch (IOException expected) {}
        try { new NativeWire("", 8089); fail(); } catch (IOException expected) {}
    }
    @Test public void bootstrapOnlyUsesOfficialIndexLocations() throws Exception {
        String index = "[[gateways]]\npublic_key = \"keys/public.nova.gw.pem\"\n[gateways.address]\nhostname = \"gw1.freenet.org:31337\"\n"
            + "[[gateways]]\npublic_key = \"keys/public.x.pem\"\n[gateways.address]\nhostname = \"untrusted.example:31337\"\n";
        assertEquals(1, NativeBootstrapIndex.parse(index).size());
        assertEquals(31337, NativeBootstrapIndex.parse(index).get(0).port);
        assertFalse(NativeBootstrapIndex.publicIPv4(InetAddress.getByName("192.168.49.1")));
        assertFalse(NativeBootstrapIndex.publicIPv4(InetAddress.getByName("127.0.0.1")));
    }
}
