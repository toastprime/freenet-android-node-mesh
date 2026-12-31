package win.freecushion.meshnative;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;

/** Immutable ephemeral signing key advertisement; no durable Freenet identity. */
final class MeshInvitation {
    static final String TYPE="_fmesh7._tcp", VERSION="7";
    private static final String BASE32="abcdefghijklmnopqrstuvwxyz234567";
    final String key,node,session;
    MeshInvitation(String key){
        if(key==null||!key.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid invitation key");
        this.key=key;
        try{
            String hash=NativeKeys.hex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.US_ASCII)));
            node=hash.substring(0,8);session=hash.substring(8,14);
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    String label(){return "fm-"+encode32(hex(key));}
    Map<String,String> records(){Map<String,String> records=new HashMap<>();records.put("version",VERSION);records.put("key",key);return records;}
    static MeshInvitation parseLabel(String name){
        if(name==null||!name.toLowerCase(Locale.ROOT).matches("fm-[a-z2-7]{52}"))return null;
        try{
            String normalized=name.toLowerCase(Locale.ROOT);
            MeshInvitation invitation=new MeshInvitation(NativeKeys.hex(decode32(normalized.substring(3))));
            return invitation.label().equals(normalized)?invitation:null;
        }catch(IllegalArgumentException ignored){return null;}
    }
    static MeshInvitation parseRecords(Map<String,String> records){
        if(records==null||!VERSION.equals(records.get("version")))return null;
        try{return new MeshInvitation(records.get("key"));}catch(IllegalArgumentException ignored){return null;}
    }
    boolean same(MeshInvitation other){return other!=null&&key.equals(other.key);}
    static byte[] hex(String value){
        byte[] result=new byte[value.length()/2];
        for(int i=0;i<result.length;i++)result[i]=(byte)Integer.parseInt(value.substring(i*2,i*2+2),16);
        return result;
    }
    private static String encode32(byte[] data){
        StringBuilder out=new StringBuilder();int buffer=0,bits=0;
        for(byte value:data){buffer=(buffer<<8)|(value&255);bits+=8;while(bits>=5){bits-=5;out.append(BASE32.charAt((buffer>>bits)&31));}}
        if(bits>0)out.append(BASE32.charAt((buffer<<(5-bits))&31));return out.toString();
    }
    private static byte[] decode32(String value){
        byte[] result=new byte[value.length()*5/8];int buffer=0,bits=0,index=0;
        for(char c:value.toCharArray()){int digit=BASE32.indexOf(c);if(digit<0)throw new IllegalArgumentException("Base32");buffer=(buffer<<5)|digit;bits+=5;if(bits>=8){bits-=8;result[index++]=(byte)(buffer>>bits);}}
        return result;
    }
}
