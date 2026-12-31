package win.freecushion.meshnative;

import org.junit.Test;
import static org.junit.Assert.*;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

public final class MeshArchitectureTest {
    private static NativeWire offer(char digit,int port)throws IOException{
        return new NativeWire(String.join("",Collections.nCopies(64,String.valueOf(digit))),port);
    }
    @Test public void discoveryIsImmutableAndCompact()throws Exception{
        MeshRoundTrip.Identity identity=new MeshRoundTrip.Identity();
        MeshInvitation invitation=identity.invitation;
        assertTrue(invitation.label().length()<=63);
        assertTrue(invitation.same(MeshInvitation.parseLabel(invitation.label().toUpperCase(Locale.ROOT))));
        assertTrue(invitation.same(MeshInvitation.parseRecords(invitation.records())));
        assertNull(MeshInvitation.parseLabel(invitation.label()+"x"));
        assertFalse(invitation.same(new MeshRoundTrip.Identity().invitation));
    }
    @Test public void wanFirstDoesNotInitiateAnotherRadioLink(){
        assertFalse(MeshFallbackPolicy.mayInitiate(true,false,false));
        assertTrue(MeshFallbackPolicy.mayInitiate(false,false,false));
        assertFalse(MeshFallbackPolicy.mayInitiate(false,true,false));
        assertFalse(MeshFallbackPolicy.mayInitiate(false,false,true));
        assertFalse(MeshFallbackPolicy.mayInvite(true,true,1,0));
        assertTrue(MeshFallbackPolicy.mayInvite(false,true,1,0));
        assertFalse(MeshFallbackPolicy.mayInvite(false,true,1,1));
    }
    @Test public void wanFirstFallsBackAfterActualPublicFailure(){
        WanFallbackState wan=new WanFallbackState();
        assertTrue(wan.usable(true,"wifi",1000));
        assertFalse(wan.usable(false,"wifi",1000));
        wan.failed("wifi",1000);
        assertFalse(wan.usable(true,"wifi",1001));
        assertTrue(wan.usable(true,"cellular",1001));
        assertTrue(wan.usable(true,"wifi",1000+WanFallbackState.RETRY_MS));
        wan.confirmed();assertTrue(wan.usable(true,"wifi",1001));
    }
    @Test public void radioSerializesAndIgnoresOldCallbacks(){
        RadioLifecycle radio=new RadioLifecycle();radio.start();
        RadioLifecycle.Ticket inspect=radio.begin(RadioLifecycle.Operation.INSPECT_GROUP);
        assertNull(radio.begin(RadioLifecycle.Operation.CONNECT));
        assertTrue(radio.complete(inspect));assertFalse(radio.complete(inspect));
        radio.move(RadioLifecycle.Phase.REGISTERING);
        RadioLifecycle.Ticket registration=radio.begin(RadioLifecycle.Operation.ADD_SERVICE);
        radio.resetChannel();assertFalse(radio.complete(registration));
        RadioLifecycle.Ticket next=radio.begin(RadioLifecycle.Operation.INSPECT_GROUP);assertTrue(radio.complete(next));
        radio.move(RadioLifecycle.Phase.REGISTERING);
        assertTrue(radio.complete(radio.begin(RadioLifecycle.Operation.ADD_SERVICE)));
        assertTrue(radio.complete(radio.begin(RadioLifecycle.Operation.ADD_REQUEST)));
        radio.move(RadioLifecycle.Phase.DISCOVERING);
        radio.move(RadioLifecycle.Phase.INVITING);
        assertTrue(radio.complete(radio.begin(RadioLifecycle.Operation.CONNECT)));
        radio.move(RadioLifecycle.Phase.GROUP);radio.stop();
        assertFalse(radio.active());assertFalse(radio.complete(next));
    }
    @Test public void missingGroupInfoDoesNotDisconnectAFormedGroup(){
        GroupObservation observer=new GroupObservation();
        assertEquals(GroupObservation.Result.PRESENT,observer.observe(true,true,true,true,true));
        for(int i=0;i<10;i++)
            assertEquals(GroupObservation.Result.UNCERTAIN,observer.observe(false,true,true,false,true));
        assertEquals(GroupObservation.Result.PRESENT,observer.observe(true,true,true,true,true));
        assertEquals(GroupObservation.Result.UNCERTAIN,observer.observe(false,false,true,false,true));
        assertEquals(GroupObservation.Result.PRESENT,observer.observe(true,true,true,true,true));
        assertEquals(GroupObservation.Result.UNCERTAIN,observer.observe(false,false,true,false,true));
        assertEquals(GroupObservation.Result.ABSENT,observer.observe(false,false,true,false,true));
    }
    @Test public void ambiguousCallbacksNeverTriggerRegistrationOverExistingGroup(){
        GroupObservation observer=new GroupObservation();
        assertEquals(GroupObservation.Result.UNCERTAIN,observer.observe(false,true,true,false,false));
        assertEquals(GroupObservation.Result.UNCERTAIN,observer.observe(true,false,true,false,false));
        assertEquals(GroupObservation.Result.UNCERTAIN,observer.observe(false,false,false,false,false));
        assertEquals(GroupObservation.Result.ABSENT,observer.observe(false,false,true,false,false));
    }
    @Test public void failedCandidateRotatesWithoutWaitingForFirstAttempt()throws Exception{
        MeshDirectory directory=new MeshDirectory(new MeshRoundTrip.Identity().invitation);
        MeshInvitation a=new MeshRoundTrip.Identity().invitation,b=new MeshRoundTrip.Identity().invitation;
        assertTrue(directory.observe(a,"aa:bb:cc:dd:ee:01",0));
        assertTrue(directory.observe(b,"aa:bb:cc:dd:ee:02",0));
        MeshDirectory.Candidate first=directory.select(0);assertNotNull(first);
        directory.failed(first.invitation.key,0);
        assertFalse(directory.select(1).invitation.same(first.invitation));
        assertEquals(2,directory.available(MeshDirectory.RETRY_COOLDOWN_MS).size());
        assertTrue(directory.snapshot(MeshDirectory.TTL_MS+1).isEmpty());
    }
    @Test public void oneWayDiscoveryDoesNotNeedExtraHandshake()throws Exception{
        MeshRoundTrip.Identity a=new MeshRoundTrip.Identity(),b=new MeshRoundTrip.Identity();
        MeshRoundTrip.Packet request=MeshRoundTrip.request(a,b.invitation,offer('a',31388));
        MeshRoundTrip.validateRequest(request,b,false);
        MeshRoundTrip.Packet reply=MeshRoundTrip.reply(b,request,offer('b',31389));
        MeshRoundTrip.validateReply(reply,request,b.invitation);
        MeshRoundTrip.Packet reverse=MeshRoundTrip.request(b,null,offer('b',31389));
        try{MeshRoundTrip.validateRequest(reverse,a,false);fail("Unsolicited wildcard accepted");}catch(IOException expected){}
        MeshRoundTrip.validateRequest(reverse,a,true);
        MeshRoundTrip.validateReply(MeshRoundTrip.reply(a,reverse,offer('a',31388)),reverse,null);
    }
    @Test public void rejectTamperingReplayAndWrongPeer()throws Exception{
        MeshRoundTrip.Identity a=new MeshRoundTrip.Identity(),b=new MeshRoundTrip.Identity(),c=new MeshRoundTrip.Identity();
        MeshRoundTrip.Packet request=MeshRoundTrip.request(a,b.invitation,offer('a',31388));
        MeshRoundTrip.ReplayWindow replay=new MeshRoundTrip.ReplayWindow();
        assertTrue(replay.accept(request,0));assertFalse(replay.accept(request,1));
        try{MeshRoundTrip.validateRequest(request,c,false);fail("Wrong destination accepted");}catch(IOException expected){}
        MeshRoundTrip.Packet changed=new MeshRoundTrip.Packet(false,request.sender,request.recipient,request.nonce,offer('a',31390),request.signature);
        try{MeshRoundTrip.validateRequest(changed,b,true);fail("Altered signed port accepted");}catch(IOException expected){}
        MeshRoundTrip.Packet wrong=MeshRoundTrip.reply(c,request,offer('c',31390));
        try{MeshRoundTrip.validateReply(wrong,request,b.invitation);fail("Wrong responder accepted");}catch(IOException expected){}
    }
    @Test public void twoIndependentActualLoopbackRoundTrips()throws Exception{
        MeshRoundTrip.Identity owner=new MeshRoundTrip.Identity();
        ExecutorService executor=Executors.newSingleThreadExecutor();
        try(ServerSocket server=new ServerSocket(0,2,InetAddress.getLoopbackAddress())){
            server.setSoTimeout(5000);
            Future<Integer> result=executor.submit(()->{
                int count=0;MeshRoundTrip.ReplayWindow replay=new MeshRoundTrip.ReplayWindow();
                while(count<2)try(Socket socket=server.accept()){
                    socket.setSoTimeout(5000);
                    MeshRoundTrip.Packet request=MeshRoundTrip.Packet.read(socket.getInputStream());
                    MeshRoundTrip.validateRequest(request,owner,false);
                    if(!replay.accept(request,count))throw new IOException("Replay");
                    MeshRoundTrip.reply(owner,request,offer('b',31389)).write(socket.getOutputStream());
                    count++;
                }
                return count;
            });
            for(char digit:new char[]{'a','c'})try(Socket client=new Socket(InetAddress.getLoopbackAddress(),server.getLocalPort())){
                client.setSoTimeout(5000);
                MeshRoundTrip.Identity identity=new MeshRoundTrip.Identity();
                MeshRoundTrip.Packet request=MeshRoundTrip.request(identity,owner.invitation,offer(digit,31388));
                request.write(client.getOutputStream());
                MeshRoundTrip.Packet response=MeshRoundTrip.Packet.read(client.getInputStream());
                MeshRoundTrip.validateReply(response,request,owner.invitation);
                assertEquals(31389,response.offer.port);
            }
            assertEquals(2,(int)result.get(5,TimeUnit.SECONDS));
        }finally{executor.shutdownNow();}
    }
}
