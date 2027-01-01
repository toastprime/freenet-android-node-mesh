package win.freecushion.meshnative;
import android.content.Context;import java.io.*;import java.net.*;import java.security.*;import java.security.spec.*;import javax.crypto.KeyAgreement;import java.nio.charset.StandardCharsets;import java.util.*;
/** Link control only: upstream NodeService owns the single actual native Freenet process. */
final class NativeSession {
 private final Context context;private final int port;private final long network;private String localKey="",peerKey="",state="Connecting nearby peer";private InetAddress here,there;private int peerPort;private boolean closed;
 NativeSession(Context c){this(c,MeshRegistry.port(),0);}
 NativeSession(Context c,int p,long n){context=c.getApplicationContext();port=p;network=n;}
 synchronized String status(){return state;}
 synchronized NativeWire outgoing()throws IOException{
  if(closed)throw new IOException("Session closed");
  if(localKey.isEmpty())try{localKey=stockIdentity(context);}catch(Exception e){throw new IOException("Mesh identity unavailable",e);}
  return new NativeWire(localKey,port);
 }
 synchronized void accept(NativeWire f,InetAddress l,InetAddress r)throws IOException{
  if(closed)return;if(!(l instanceof Inet4Address)||!(r instanceof Inet4Address)||!l.isSiteLocalAddress()||!r.isSiteLocalAddress()||l.equals(r))throw new IOException("Invalid direct endpoint");
  if(here!=null&&(!here.equals(l)||!there.equals(r)))throw new IOException("Endpoint changed");here=l;there=r;
  if(!f.key.isEmpty()){if(!peerKey.isEmpty()&&(!peerKey.equals(f.key)||peerPort!=f.port)){close();throw new IOException("Peer identity changed");}peerKey=f.key;peerPort=f.port;}
 }
 synchronized void tick()throws IOException{
  if(closed||here==null)throw new IOException("Closed or incomplete mesh route");
  if(localKey.isEmpty())try{localKey=stockIdentity(context);}catch(Exception e){state="Mesh identity unavailable";throw new IOException("Mesh identity unavailable",e);}
  if(peerKey.isEmpty()||localKey.equals(peerKey)){state="Missing or duplicate peer identity";throw new IOException(state);}
  if(!MeshRegistry.publish(this,new MeshRegistry.Link(here.getHostAddress(),there.getHostAddress(),peerKey,port,peerPort,network))){
   state="Mesh route refused";throw new IOException(state);
  }
  state="Mesh connected";
 }
 synchronized void close(){closed=true;MeshRegistry.clear(this);localKey="";}
 synchronized void suspend(){if(!closed){MeshRegistry.clear(this);state="Reconnecting mesh control";}}
 static synchronized String stockIdentity(Context c)throws Exception{
  File dir=new File(c.getFilesDir(),"freenet/prebuilt/data/secrets");if(!dir.mkdirs()&&!dir.isDirectory())throw new IOException("Secret dir");
  File file=new File(dir,"transport_keypair");
  if(!file.exists()){
   NativeKeys k=NativeKeys.generate();File temp=new File(dir,".mesh-transport.tmp");
   try(FileOutputStream out=new FileOutputStream(temp)){temp.setReadable(false,false);temp.setWritable(false,false);temp.setReadable(true,true);temp.setWritable(true,true);out.write(k.privateHex);out.getFD().sync();}finally{Arrays.fill(k.privateHex,(byte)0);}
   if(!temp.renameTo(file))throw new IOException("Key install failed");return k.publicHex;
  }
  if(file.length()>256)throw new IOException("Unsupported transport key");String raw=new String(java.nio.file.Files.readAllBytes(file.toPath()),StandardCharsets.US_ASCII).trim();
  return derivePublicHex(raw);
 }
 static String derivePublicHex(String raw)throws Exception{
  if(!raw.matches("[0-9a-fA-F]{64}"))throw new IOException("Unsupported transport key format");
  KeyFactory f=KeyFactory.getInstance("X25519");byte[] pr=unhex("302e020100300506032b656e04220420"+raw);
  try{PrivateKey priv=f.generatePrivate(new PKCS8EncodedKeySpec(pr));PublicKey base=f.generatePublic(new X509EncodedKeySpec(unhex("302a300506032b656e03210009"+String.join("",Collections.nCopies(31,"00")))));KeyAgreement a=KeyAgreement.getInstance("X25519");a.init(priv);a.doPhase(base,true);return NativeKeys.hex(a.generateSecret());}finally{Arrays.fill(pr,(byte)0);}
 }
 private static byte[] unhex(String h){byte[] b=new byte[h.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(h.substring(i*2,i*2+2),16);return b;}
}
