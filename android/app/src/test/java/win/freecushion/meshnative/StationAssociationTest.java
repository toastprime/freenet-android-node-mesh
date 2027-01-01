package win.freecushion.meshnative;

import org.junit.Test;
import static org.junit.Assert.*;

public class StationAssociationTest {
    @Test public void udpSourceMustMatchExactAuthenticatedInterface()throws Exception{
        java.net.InetAddress local=java.net.InetAddress.getByName("192.168.137.2");
        assertEquals("match",StationNetworkPolicy.sourceResult(local,local));
        assertEquals("mismatch",StationNetworkPolicy.sourceResult(local,java.net.InetAddress.getByName("192.168.49.1")));
        assertEquals("unavailable",StationNetworkPolicy.sourceResult(local,java.net.InetAddress.getByName("0.0.0.0")));
        assertEquals("unavailable",StationNetworkPolicy.sourceResult(local,null));
    }
    @Test public void validatedLocalOnlyNetworkIsAcceptedOnlyWhenRequested(){
        assertTrue(StationNetworkPolicy.accept(true,true,false,true,false));
        assertFalse(StationNetworkPolicy.accept(false,true,false,true,false));
        assertFalse(StationNetworkPolicy.accept(true,true,false,true,true));
        assertFalse(StationNetworkPolicy.accept(true,true,false,false,true));
        assertFalse(StationNetworkPolicy.accept(true,true,true,true,false));
        assertFalse(StationNetworkPolicy.accept(true,false,false,true,false));
        assertTrue(StationNetworkPolicy.accept(false,true,false,false,true));
    }
    @Test public void stationResultAndTimeoutCannotStartDirectDiscoveryTwice(){
        StationStartupGate gate=new StationStartupGate();
        assertTrue(gate.release());assertFalse(gate.release());
        gate.stop();assertFalse(gate.release());
    }
    @Test public void stoppingBeforeWifiRequestCompletesPreventsLateDiscovery(){
        StationStartupGate gate=new StationStartupGate();gate.stop();assertFalse(gate.release());
    }
    @Test public void onlyExactLabSsidAndWpa2PassphraseAreAccepted(){
        assertTrue(RouterLabSettings.validAssociation("FreeMesh-Lab-1a2b3c4d","testpass"));
        assertFalse(RouterLabSettings.validAssociation("FreeMesh-Lab-1a2b3c4d","guest"));
        assertFalse(RouterLabSettings.validAssociation("FreeMesh-Lab-1a2b3c4d","test\npass"));
        assertFalse(RouterLabSettings.validAssociation("FreeMesh-Lab-1a2b3c4d","x".repeat(64)));
        assertFalse(RouterLabSettings.validAssociation("HomeWiFi","testpass"));
        assertFalse(RouterLabSettings.validAssociation("FreeMesh-Lab-1a2b3c4d-extra","testpass"));
        assertFalse(RouterLabSettings.validAssociation(null,"testpass"));
    }
}
