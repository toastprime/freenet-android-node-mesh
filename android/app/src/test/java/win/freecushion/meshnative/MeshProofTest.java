package win.freecushion.meshnative;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.net.InetAddress;

public final class MeshProofTest {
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
