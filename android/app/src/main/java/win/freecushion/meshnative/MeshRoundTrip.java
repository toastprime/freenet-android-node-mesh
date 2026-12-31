package win.freecushion.meshnative;

import java.io.*;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.*;

/** One signed request and one signed response. Freenet authenticates its own transport. */
final class MeshRoundTrip {
    static final String ANY=String.join("",Collections.nCopies(64,"0"));
    private static final int REQUEST=0x464d5237, REPLY=0x464d5337;
    private static final byte[] ED_PREFIX=MeshInvitation.hex("302a300506032b6570032100");
    static final class Identity {
        final MeshInvitation invitation;
        final ReplayWindow replay=new ReplayWindow();
        private final PrivateKey privateKey;
        Identity()throws GeneralSecurityException{
            KeyPair pair=KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            byte[] encoded=pair.getPublic().getEncoded();
            if(encoded.length!=ED_PREFIX.length+32||!Arrays.equals(ED_PREFIX,Arrays.copyOf(encoded,ED_PREFIX.length)))throw new GeneralSecurityException("Unexpected Ed25519 encoding");
            invitation=new MeshInvitation(NativeKeys.hex(Arrays.copyOfRange(encoded,ED_PREFIX.length,encoded.length)));
            privateKey=pair.getPrivate();
        }
        byte[] sign(byte[] body)throws GeneralSecurityException{
            Signature signature=Signature.getInstance("Ed25519");signature.initSign(privateKey);signature.update(body);return signature.sign();
        }
    }
    static final class Packet {
        final boolean reply;
        final MeshInvitation sender;
        final String recipient;
        final byte[] nonce,signature;
        final NativeWire offer;
        Packet(boolean reply,MeshInvitation sender,String recipient,byte[] nonce,NativeWire offer,byte[] signature)throws IOException{
            if(recipient==null||!recipient.matches("[0-9a-f]{64}")||nonce.length!=32||signature.length!=64||
                offer.key.isEmpty()||sender.key.equals(recipient))throw new IOException("Invalid round trip packet");
            this.reply=reply;this.sender=sender;this.recipient=recipient;this.nonce=nonce.clone();this.offer=offer;this.signature=signature.clone();
        }
        byte[] body()throws IOException{
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
            out.writeInt(reply?REPLY:REQUEST);out.write(MeshInvitation.hex(sender.key));out.write(MeshInvitation.hex(recipient));
            out.write(nonce);offer.write(out);out.flush();return bytes.toByteArray();
        }
        void write(OutputStream stream)throws IOException{stream.write(body());stream.write(signature);stream.flush();}
        static Packet read(InputStream stream)throws IOException{
            DataInputStream in=new DataInputStream(stream);int magic=in.readInt();if(magic!=REQUEST&&magic!=REPLY)throw new IOException("Wrong protocol");
            byte[] sender=new byte[32],recipient=new byte[32],nonce=new byte[32],sig=new byte[64];
            in.readFully(sender);in.readFully(recipient);in.readFully(nonce);NativeWire offer=NativeWire.read(in);in.readFully(sig);
            return new Packet(magic==REPLY,new MeshInvitation(NativeKeys.hex(sender)),NativeKeys.hex(recipient),nonce,offer,sig);
        }
        void verify()throws IOException,GeneralSecurityException{
            byte[] encoded=new byte[ED_PREFIX.length+32];System.arraycopy(ED_PREFIX,0,encoded,0,ED_PREFIX.length);System.arraycopy(MeshInvitation.hex(sender.key),0,encoded,ED_PREFIX.length,32);
            PublicKey pub=KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(encoded));
            Signature verifier=Signature.getInstance("Ed25519");verifier.initVerify(pub);verifier.update(body());
            if(!verifier.verify(signature))throw new IOException("Invalid control signature");
        }
    }
    static Packet request(Identity local,MeshInvitation target,NativeWire offer)throws Exception{
        byte[] nonce=new byte[32];new SecureRandom().nextBytes(nonce);
        return signed(local,false,target==null?ANY:target.key,nonce,offer);
    }
    private static Packet signed(Identity local,boolean reply,String target,byte[] nonce,NativeWire offer)throws Exception{
        Packet unsigned=new Packet(reply,local.invitation,target,nonce,offer,new byte[64]);
        return new Packet(reply,local.invitation,target,nonce,offer,local.sign(unsigned.body()));
    }
    static void validateRequest(Packet request,Identity local,boolean knownFromDiscovery)throws Exception{
        request.verify();
        if(request.reply||request.sender.same(local.invitation)||
            !(request.recipient.equals(local.invitation.key)||(request.recipient.equals(ANY)&&knownFromDiscovery)))
            throw new IOException("Request not addressed to this group member");
    }
    static Packet reply(Identity local,Packet request,NativeWire offer)throws Exception{
        return signed(local,true,request.sender.key,request.nonce,offer);
    }
    static void validateReply(Packet response,Packet request,MeshInvitation expected)throws Exception{
        response.verify();
        if(!response.reply||!response.recipient.equals(request.sender.key)||!MessageDigest.isEqual(response.nonce,request.nonce)||
            (expected!=null&&!response.sender.same(expected))||response.sender.same(request.sender)||response.offer.key.equals(request.offer.key))
            throw new IOException("Reply does not match request");
    }
    static final class ReplayWindow {
        private final LinkedHashMap<String,Long> seen=new LinkedHashMap<>();
        synchronized boolean accept(Packet packet,long now){
            seen.values().removeIf(time->now-time>120_000);
            String id=packet.sender.key+":"+NativeKeys.hex(packet.nonce);
            if(seen.containsKey(id)||seen.size()>=512)return false;
            seen.put(id,now);return true;
        }
    }
}
