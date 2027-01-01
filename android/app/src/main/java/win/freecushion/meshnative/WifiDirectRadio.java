package win.freecushion.meshnative;

import android.content.Context;
import android.net.wifi.WpsInfo;
import android.net.wifi.p2p.*;
import android.net.wifi.p2p.nsd.*;
import android.os.Handler;
import android.os.SystemClock;
import java.net.Inet4Address;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntSupplier;

/**
 * Sole owner of Android Wi-Fi Direct commands. One immutable service per
 * session; one asynchronous command ticket; one association attempt at a time.
 */
final class WifiDirectRadio {
    interface Listener {
        void status(String detail);
        void group(MeshTransport.Group group,MeshDirectory.Candidate intended);
        void groupLost();
        void stopped(String detail);
    }
    private interface Command { void run(WifiP2pManager.ActionListener callback); }
    private static final long COMMAND_TIMEOUT=12_000, ASSOCIATION_TIMEOUT=45_000, CONTROL_TIMEOUT=45_000;
    private final Context context;
    private final Handler main;
    private final MeshInvitation invitation;
    private final MeshDirectory directory;
    private final Listener listener;
    private final BooleanSupplier wan;
    private final IntSupplier admitted,pending;
    private final RadioLifecycle lifecycle=new RadioLifecycle();
    private final GroupObservation observation=new GroupObservation();
    private final Runnable pulse=this::inspect;
    private WifiP2pManager manager;
    private WifiP2pManager.Channel channel;
    private WifiP2pDnsSdServiceInfo service;
    private WifiP2pDnsSdServiceRequest request;
    private MeshTransport.Group group;
    private MeshDirectory.Candidate intended;
    private long attemptAt,groupAt,lastProgressAt,nextDiscoveryAt,lastAdditionalInvite;
    private int failures,channelEpoch;
    private boolean groupOwned;
    private boolean uncertainReported;
    private static MeshTransport.Group previousOwned;
    private static long previousOwnedAt;

    WifiDirectRadio(Context context,Handler main,MeshInvitation invitation,MeshDirectory directory,
                    BooleanSupplier wan,IntSupplier admitted,IntSupplier pending,Listener listener){
        this.context=context;this.main=main;this.invitation=invitation;this.directory=directory;
        this.wan=wan;this.admitted=admitted;this.pending=pending;this.listener=listener;
    }
    void start(){
        lifecycle.start();manager=context.getSystemService(WifiP2pManager.class);
        if(manager==null){fail("Wi-Fi Direct unavailable");return;}
        openChannel();
    }
    private long now(){return SystemClock.elapsedRealtime();}
    private void openChannel(){
        try{
            final int epoch=++channelEpoch;
            channel=manager.initialize(context,main.getLooper(),()->{if(lifecycle.active()&&epoch==channelEpoch)resetChannel("Wi-Fi Direct channel lost");});
            if(channel==null){fail("Wi-Fi Direct unavailable");return;}
            service=WifiP2pDnsSdServiceInfo.newInstance(invitation.label(),MeshInvitation.TYPE,invitation.records());
            request=WifiP2pDnsSdServiceRequest.newInstance();
            manager.setDnsSdResponseListeners(channel,(name,type,device)->{
                if(!lifecycle.active()||epoch!=channelEpoch||type==null||!type.toLowerCase(Locale.ROOT).contains(MeshInvitation.TYPE))return;
                observe(MeshInvitation.parseLabel(name),device);
            },(domain,records,device)->{
                if(!lifecycle.active()||epoch!=channelEpoch||domain==null||!domain.toLowerCase(Locale.ROOT).contains(MeshInvitation.TYPE))return;
                observe(MeshInvitation.parseRecords(records),device);
            });
            schedule(0);
        }catch(RuntimeException error){fail("Radio initialization failed: "+error.getClass().getSimpleName());}
    }
    private void observe(MeshInvitation candidate,WifiP2pDevice device){
        if(device!=null&&directory.observe(candidate,device.deviceAddress,now())&&
            !lifecycle.busy()&&(lifecycle.phase()==RadioLifecycle.Phase.DISCOVERING||lifecycle.phase()==RadioLifecycle.Phase.GROUP)){
            schedule(0);
        }
    }
    /** Android broadcast: query, never infer group state from a stale broadcast payload. */
    void groupEvent(){if(lifecycle.active()&&!lifecycle.busy())schedule(0);}
    void routeProgress(){
        if(!lifecycle.active())return;
        if(admitted.getAsInt()>0){lastProgressAt=now();groupOwned=true;}
    }
    private void schedule(long ms){main.removeCallbacks(pulse);if(lifecycle.active())main.postDelayed(pulse,Math.max(0,ms));}
    private void operation(RadioLifecycle.Operation operation,Command command,Runnable success,Runnable failure){
        RadioLifecycle.Ticket ticket=lifecycle.begin(operation);if(ticket==null)return;
        try{
            command.run(new WifiP2pManager.ActionListener(){
                public void onSuccess(){if(lifecycle.complete(ticket))success.run();}
                public void onFailure(int reason){
                    if(lifecycle.complete(ticket)){listener.status(operation+" unavailable ("+reason+")");failure.run();}
                }
            });
        }catch(RuntimeException error){if(lifecycle.complete(ticket)){listener.status(operation+" denied");failure.run();}}
        main.postDelayed(()->{if(lifecycle.current(ticket))resetChannel(operation+" timed out");},COMMAND_TIMEOUT);
    }
    private void inspect(){
        if(!lifecycle.active()||lifecycle.busy())return;
        RadioLifecycle.Ticket ticket=lifecycle.begin(RadioLifecycle.Operation.INSPECT_GROUP);if(ticket==null)return;
        try{
            manager.requestGroupInfo(channel,g->{
                if(!lifecycle.current(ticket))return;
                manager.requestConnectionInfo(channel,info->{
                    if(!lifecycle.complete(ticket))return;
                    boolean usable=g!=null&&info!=null&&info.groupFormed&&
                        info.groupOwnerAddress instanceof Inet4Address&&info.groupOwnerAddress.isSiteLocalAddress()&&
                        g.getInterface()!=null&&!g.getInterface().isEmpty();
                    GroupObservation.Result evidence=observation.observe(g!=null,info!=null&&info.groupFormed,
                        info!=null,usable,group!=null);
                    if(evidence==GroupObservation.Result.ABSENT){uncertainReported=false;inspection(null);return;}
                    if(evidence==GroupObservation.Result.UNCERTAIN){
                        // Retain an existing authenticated route when only metadata is missing.
                        // A dead, owned link still has a bounded recovery path.
                        if(group!=null&&info!=null&&info.groupFormed&&admitted.getAsInt()==0&&groupOwned&&
                            now()-Math.max(groupAt,lastProgressAt)>CONTROL_TIMEOUT){
                            listener.status("Control unavailable; recovering owned group");
                            lifecycle.move(RadioLifecycle.Phase.RECOVERING);removeGroup();return;
                        }
                        if(lifecycle.phase()==RadioLifecycle.Phase.INVITING&&now()-attemptAt>=ASSOCIATION_TIMEOUT){
                            if(intended!=null)directory.failed(intended.invitation.key,now());
                            operation(RadioLifecycle.Operation.CANCEL_CONNECT,cb->manager.cancelConnect(channel,cb),()->recover("Group interface timed out"),()->recover("Group interface timed out"));return;
                        }
                        if(group!=null&&!uncertainReported){
                            uncertainReported=true;
                            android.util.Log.i("FreenetMeshRadio","Incomplete group snapshot; retaining existing transport until confirmed");
                        }
                        schedule(1_000);return;
                    }
                    uncertainReported=false;
                    List<String> members=new ArrayList<>();
                    for(WifiP2pDevice d:g.getClientList())members.add(d.deviceAddress);
                    WifiP2pDevice owner=g.getOwner();
                    inspection(new MeshTransport.Group(g.getInterface(),info.groupOwnerAddress,info.isGroupOwner,owner==null?null:owner.deviceAddress,members));
                });
            });
        }catch(RuntimeException error){if(lifecycle.complete(ticket))resetChannel("Group query failed");}
        main.postDelayed(()->{if(lifecycle.current(ticket))resetChannel("Group query timed out");},COMMAND_TIMEOUT);
    }
    private boolean exactPrevious(MeshTransport.Group found){
        if(previousOwned==null||now()-previousOwnedAt>MeshTiming.OWNED_GROUP_TTL_MS||!previousOwned.sameLink(found))return false;
        return found.localOwner?MeshMembership.exactGroup(previousOwned.members,found.members):
            MeshTiming.exactPeerAddress(previousOwned.ownerAddress,found.ownerAddress);
    }
    private void inspection(MeshTransport.Group found){
        if(!lifecycle.active())return;
        RadioLifecycle.Phase phase=lifecycle.phase();
        if(found!=null){
            if(phase==RadioLifecycle.Phase.CHECKING||phase==RadioLifecycle.Phase.EXTERNAL_GROUP||phase==RadioLifecycle.Phase.RECOVERING){
                if(exactPrevious(found)){lifecycle.move(RadioLifecycle.Phase.RECOVERING);removeGroup();return;}
                if(group!=null){listener.groupLost();group=null;groupOwned=false;intended=null;}
                lifecycle.move(RadioLifecycle.Phase.EXTERNAL_GROUP);listener.status("Existing Wi-Fi Direct group; waiting for it to end.");schedule(5_000);return;
            }
            if(group==null||!group.sameLink(found)){
                groupOwned=phase==RadioLifecycle.Phase.INVITING;
                group=found;groupAt=lastProgressAt=now();lifecycle.move(RadioLifecycle.Phase.GROUP);
                listener.group(found,intended);
            }else{group=found;listener.group(found,intended);}
            if(admitted.getAsInt()==0&&now()-Math.max(groupAt,lastProgressAt)>CONTROL_TIMEOUT){
                if(groupOwned){listener.status("No authenticated round trip; trying another peer.");lifecycle.move(RadioLifecycle.Phase.RECOVERING);removeGroup();return;}
                listener.groupLost();group=null;intended=null;lifecycle.move(RadioLifecycle.Phase.EXTERNAL_GROUP);
                listener.status("Unverified group; waiting for Android to disconnect.");schedule(5_000);return;
            }
            if(group.localOwner&&admitted.getAsInt()>0&&group.members.size()<=admitted.getAsInt()&&
                MeshFallbackPolicy.mayInvite(wan.getAsBoolean(),true,admitted.getAsInt(),pending.getAsInt())&&now()-lastAdditionalInvite>30_000){
                MeshDirectory.Candidate candidate=directory.available(now()).stream()
                    .filter(c->!group.members.stream().anyMatch(a->MeshTiming.exactPeerAddress(c.address,a)))
                    .findFirst().orElse(null);
                if(candidate!=null&&group.members.stream().noneMatch(MeshMembership::masked)){
                    lastAdditionalInvite=now();invite(candidate,true);return;
                }
            }
            schedule(admitted.getAsInt()>0?30_000:2_000);return;
        }
        if(group!=null){listener.groupLost();group=null;groupOwned=false;intended=null;failures=0;newRegistration(true);return;}
        if(phase==RadioLifecycle.Phase.CHECKING||phase==RadioLifecycle.Phase.EXTERNAL_GROUP||phase==RadioLifecycle.Phase.RECOVERING){
            previousOwned=null;newRegistration(phase==RadioLifecycle.Phase.RECOVERING);return;
        }
        if(phase==RadioLifecycle.Phase.INVITING){
            if(now()-attemptAt<ASSOCIATION_TIMEOUT&&!wan.getAsBoolean()){schedule(1_000);return;}
            if(intended!=null)directory.failed(intended.invitation.key,now());
            operation(RadioLifecycle.Operation.CANCEL_CONNECT,cb->manager.cancelConnect(channel,cb),()->recover("Association ended"),()->recover("Association ended"));return;
        }
        if(phase==RadioLifecycle.Phase.DISCOVERING){
            if(MeshFallbackPolicy.mayInitiate(wan.getAsBoolean(),false,false)){
                MeshDirectory.Candidate candidate=directory.select(now());
                if(candidate!=null){invite(candidate,false);return;}
            }
            if(now()>=nextDiscoveryAt){discover();return;}
            long check=wan.getAsBoolean()?30_000:directory.snapshot(now()).isEmpty()?10_000:1_000;
            schedule(Math.min(check,Math.max(1,nextDiscoveryAt-now())));
        }
    }
    private void newRegistration(boolean cleanup){
        lifecycle.move(RadioLifecycle.Phase.REGISTERING);
        listener.status("Registering immutable mesh invitation");
        Runnable addService=()->operation(RadioLifecycle.Operation.ADD_SERVICE,cb->manager.addLocalService(channel,service,cb),
            ()->operation(RadioLifecycle.Operation.ADD_REQUEST,cb->manager.addServiceRequest(channel,request,cb),this::registered,()->recover("Service request failed")),
            ()->recover("Service advertisement failed"));
        if(!cleanup){addService.run();return;}
        Runnable removeService=()->operation(RadioLifecycle.Operation.REMOVE_SERVICE,cb->manager.removeLocalService(channel,service,cb),addService,addService);
        Runnable removeRequest=()->operation(RadioLifecycle.Operation.REMOVE_REQUEST,cb->manager.removeServiceRequest(channel,request,cb),removeService,removeService);
        operation(RadioLifecycle.Operation.STOP_DISCOVERY,cb->manager.stopPeerDiscovery(channel,cb),removeRequest,removeRequest);
    }
    private void registered(){
        lifecycle.move(RadioLifecycle.Phase.DISCOVERING);nextDiscoveryAt=0;listener.status(wan.getAsBoolean()?"WAN available; advertising for offline nodes":"Offline; advertising and discovering");
        schedule(0);
    }
    private void discover(){
        operation(RadioLifecycle.Operation.DISCOVER,cb->manager.discoverServices(channel,cb),()->{
            failures=0;nextDiscoveryAt=now()+(wan.getAsBoolean()?60_000:15_000);schedule(0);
        },()->recover("Discovery failed; retrying"));
    }
    private void invite(MeshDirectory.Candidate candidate,boolean additional){
        if(!additional){intended=candidate;attemptAt=now();lifecycle.move(RadioLifecycle.Phase.INVITING);}
        WifiP2pConfig config=new WifiP2pConfig();config.deviceAddress=candidate.address;config.wps.setup=WpsInfo.PBC;
        if(!additional)config.groupOwnerIntent=RouterLabSettings.enabled(context)?15:0; // opt-in relay prefers GO
        listener.status(additional?"Inviting another mesh client":"Requesting Wi-Fi Direct association");
        operation(RadioLifecycle.Operation.CONNECT,cb->manager.connect(channel,config,cb),()->schedule(0),()->{
            directory.failed(candidate.invitation.key,now());
            if(additional){schedule(5_000);return;}recover("Invitation failed");
        });
    }
    private void removeGroup(){
        rememberGroup();
        operation(RadioLifecycle.Operation.REMOVE_GROUP,cb->manager.removeGroup(channel,cb),()->{
            if(group!=null)listener.groupLost();group=null;groupOwned=false;if(intended!=null)directory.failed(intended.invitation.key,now());intended=null;schedule(500);
        },()->{listener.status("Group removal refused; waiting for Android");schedule(5_000);});
    }
    private void recover(String detail){
        if(!lifecycle.active())return;lifecycle.move(RadioLifecycle.Phase.RECOVERING);
        failures=Math.min(5,failures+1);listener.status(detail);long jitter=Integer.parseInt(invitation.node.substring(0,3),16)%700;schedule(Math.min(30_000,(1_000L<<failures)+jitter));
    }
    private void resetChannel(String detail){
        if(!lifecycle.active())return;
        listener.status(detail);
        if(group!=null){
            rememberGroup();listener.groupLost();group=null;
        }
        lifecycle.resetChannel();channelEpoch++;
        observation.reset();uncertainReported=false;
        if(channel!=null)try{channel.close();}catch(RuntimeException ignored){}
        channel=null; main.postDelayed(()->{if(lifecycle.active()&&channel==null)openChannel();},2_000);
    }
    private void rememberGroup(){
        if(groupOwned&&group!=null){
            previousOwned=group;previousOwnedAt=now();
        }
    }
    void stop(){
        if(!lifecycle.active())return;
        boolean wasBusy=lifecycle.busy();rememberGroup();lifecycle.stop();channelEpoch++;main.removeCallbacks(pulse);
        if(group!=null)listener.groupLost();
        final WifiP2pManager.Channel old=channel;
        if(old!=null){
            Runnable close=()->{try{old.close();}catch(RuntimeException ignored){}};
            if(!wasBusy&&groupOwned&&group!=null){
                try{manager.removeGroup(old,new WifiP2pManager.ActionListener(){
                    public void onSuccess(){close.run();}
                    public void onFailure(int reason){close.run();}
                });main.postDelayed(close,COMMAND_TIMEOUT);}
                catch(RuntimeException ignored){close.run();}
            }else close.run();
        }
        channel=null;group=null;
    }
    private void fail(String detail){stop();listener.stopped(detail);}
}
