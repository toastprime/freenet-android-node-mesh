package win.freecushion.meshnative;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.InetAddress;

/** Explicit private lab configuration. No password or personal data stored. */
public final class RouterLabSettings {
    private static MeshRoundTrip.Identity identity;
    private static String sessionSsid="",sessionPassword="";
    private RouterLabSettings() {}
    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("mesh-router-lab",Context.MODE_PRIVATE); }
    public static boolean enabled(Context c) { return prefs(c).getBoolean("enabled",false); }
    public static String host(Context c) { return prefs(c).getString("host",""); }
    public static String pin(Context c) { return prefs(c).getString("pin",""); }
    public static boolean managed(Context c) { return prefs(c).getBoolean("managed",false); }
    public static boolean validAssociation(String ssid,String password) {
        return ssid!=null && ssid.matches("FreeMesh-Lab-[0-9a-f]{8}") && password!=null && password.matches("[\\x20-\\x7e]{8,63}");
    }
    static synchronized String sessionSsid(){return sessionSsid;}
    static synchronized String sessionPassword(){return sessionPassword;}
    public static synchronized boolean saveAssociation(Context c,boolean managed,String ssid,String password){
        if(managed&&!validAssociation(ssid,password))return false;
        if(!prefs(c).edit().putBoolean("managed",managed).commit())return false;
        sessionSsid=managed?ssid:"";sessionPassword=managed?password:"";return true;
    }
    public static boolean valid(String host,String pin) {
        if(host==null||pin==null||!host.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")||!pin.matches("[0-9a-f]{64}")||pin.matches("0{64}"))return false;
        try{return InetAddress.getByName(host).isSiteLocalAddress();}catch(Exception e){return false;}
    }
    public static boolean save(Context c,boolean enabled,String host,String pin) {
        if(enabled&&!valid(host,pin))return false;
        return prefs(c).edit().putBoolean("enabled",enabled).putString("host",host).putString("pin",pin).commit();
    }
    static synchronized MeshRoundTrip.Identity identity() throws Exception {
        if(identity==null)identity=new MeshRoundTrip.Identity();return identity;
    }
    public static String publicKey() {
        try{return identity().invitation.key;}catch(Exception e){return "Unavailable";}
    }
}
