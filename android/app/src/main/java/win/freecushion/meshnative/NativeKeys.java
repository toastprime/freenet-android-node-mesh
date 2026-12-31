package win.freecushion.meshnative;
import java.security.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** JCA X25519, exact standard encodings, no custom curve arithmetic. */
final class NativeKeys {
    final byte[] privateHex;final String publicHex;
    NativeKeys(byte[] privateHex,String publicHex){this.privateHex=privateHex;this.publicHex=publicHex;}
    static NativeKeys generate()throws GeneralSecurityException{
        KeyPairGenerator generator;
        try{generator=KeyPairGenerator.getInstance("X25519");}catch(NoSuchAlgorithmException e){generator=KeyPairGenerator.getInstance("XDH");}
        KeyPair pair=generator.generateKeyPair();
        byte[] pr=pair.getPrivate().getEncoded(),pu=pair.getPublic().getEncoded();
        byte[] raw=extract(pr,"302e020100300506032b656e04220420"),pub=extract(pu,"302a300506032b656e032100");
        byte[] hex=new byte[64];byte[] alphabet="0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
        for(int i=0;i<32;i++){hex[i*2]=alphabet[(raw[i]&255)>>>4];hex[i*2+1]=alphabet[raw[i]&15];}
        Arrays.fill(raw,(byte)0);Arrays.fill(pr,(byte)0);
        return new NativeKeys(hex,hex(pub));
    }
    static byte[] extract(byte[] bytes,String prefix)throws GeneralSecurityException{
        int n=prefix.length()/2;
        if(bytes==null||bytes.length!=n+32||!hex(Arrays.copyOf(bytes,n)).equals(prefix))throw new GeneralSecurityException("Unsupported X25519 encoding");
        return Arrays.copyOfRange(bytes,n,bytes.length);
    }
    static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte a:b)s.append(String.format(Locale.ROOT,"%02x",a&255));return s.toString();}
}
