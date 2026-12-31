package win.freecushion.meshnative;
import java.io.*;import java.nio.charset.StandardCharsets;
final class NativeWire {
 final String key;final int port;
 NativeWire(String k,int p)throws IOException{if(k==null||(!k.isEmpty()&&!k.matches("[0-9a-f]{64}"))||p<1024||p>65535||p==8089)throw new IOException("Invalid mesh offer");key=k;port=p;}
 void write(OutputStream s)throws IOException{DataOutputStream o=new DataOutputStream(s);o.writeInt(0x4e4d4631);o.writeShort(port);o.writeByte(key.length());o.write(key.getBytes(StandardCharsets.US_ASCII));o.flush();}
 static NativeWire read(InputStream s)throws IOException{DataInputStream i=new DataInputStream(s);if(i.readInt()!=0x4e4d4631)throw new IOException("Wrong mesh version");int p=i.readUnsignedShort(),n=i.readUnsignedByte();if(n!=0&&n!=64)throw new IOException("Bad key length");byte[] b=new byte[n];i.readFully(b);return new NativeWire(new String(b,StandardCharsets.US_ASCII),p);}
}