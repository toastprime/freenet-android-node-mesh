package win.freecushion.meshnative;

import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

/** Owns only the app-requested local-only Wi-Fi network. Never binds the process. */
final class StationAssociation implements AutoCloseable {
    private static final String TAG="FreenetMeshStation";
    private final ConnectivityManager connectivity;
    private final NetworkRequest request;
    private final Runnable lost,settled;
    private ConnectivityManager.NetworkCallback callback;
    private Network network;
    private boolean closed, unavailable;
    private long lostAt;

    StationAssociation(ConnectivityManager connectivity,String ssid,String password,Runnable lost,Runnable settled)throws java.io.IOException {
        if(Build.VERSION.SDK_INT<29 || !RouterLabSettings.validAssociation(ssid,password))
            throw new java.io.IOException("Local-only Wi-Fi request not configured or supported");
        this.connectivity=connectivity;this.lost=lost;this.settled=settled;
        WifiNetworkSpecifier specifier=new WifiNetworkSpecifier.Builder().setSsid(ssid).setWpa2Passphrase(password).build();
        request=new NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).setNetworkSpecifier(specifier).build();
    }
    synchronized Network selected(){return network;}
    synchronized boolean unavailable(){return unavailable;}
    synchronized void maintain(){
        if(closed||unavailable)return;
        if(callback!=null){
            if(network!=null||lostAt==0||SystemClock.elapsedRealtime()-lostAt<10_000)return;
            unregister(); // a lost association may require a new request after a bounded pause
        }
        ConnectivityManager.NetworkCallback next=new ConnectivityManager.NetworkCallback(){
            @Override public void onAvailable(Network n){
                synchronized(StationAssociation.this){if(closed||callback!=this)return;network=n;lostAt=0;}
                Log.i(TAG,"App-requested local-only Wi-Fi available");
                settled.run();
            }
            @Override public void onLost(Network n){
                synchronized(StationAssociation.this){if(closed||callback!=this||!n.equals(network))return;network=null;lostAt=SystemClock.elapsedRealtime();}
                Log.i(TAG,"App-requested local-only Wi-Fi lost");lost.run();
            }
            @Override public void onUnavailable(){
                synchronized(StationAssociation.this){if(closed||callback!=this)return;network=null;unavailable=true;}
                // A denial or unsupported request is terminal until the operator restarts the node.
                Log.i(TAG,"Local-only Wi-Fi request unavailable; waiting for operator restart");lost.run();settled.run();
            }
        };
        callback=next;lostAt=0;
        try{connectivity.requestNetwork(request,next,30_000);}
        catch(RuntimeException error){unavailable=true;unregister();Log.i(TAG,"Local-only Wi-Fi request failed: "+error.getClass().getSimpleName());settled.run();}
    }
    private void unregister(){
        ConnectivityManager.NetworkCallback old=callback;callback=null;network=null;
        if(old!=null)try{connectivity.unregisterNetworkCallback(old);}catch(IllegalArgumentException ignored){}
    }
    @Override public synchronized void close(){closed=true;unregister();}
}
