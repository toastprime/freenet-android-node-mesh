package win.freecushion.meshnative;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Bounded, versioned wire format for the local two-phone text experiment. */
final class ChatWire {
    static final int MAX_BYTES=1024;
    final String node,session,text;
    final long seq,ack;
    ChatWire(String node,String session,long seq,long ack,String text)throws IOException{
        if(node==null||!node.matches("[0-9a-f]{8}")||session==null||!session.matches("[0-9a-f]{6}")||seq<0||ack<0||text==null)throw new IOException("Invalid envelope");
        byte[] body=encode(text);
        if(body.length>MAX_BYTES||(seq==0&&body.length!=0)||(seq!=0&&body.length==0))throw new IOException("Invalid message length");
        this.node=node;this.session=session;this.seq=seq;this.ack=ack;this.text=text;
    }
    static byte[] encode(String s)throws IOException{
        try{
            ByteBuffer b=StandardCharsets.UTF_8.newEncoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).encode(CharBuffer.wrap(s));
            byte[] bytes=new byte[b.remaining()];b.get(bytes);return bytes;
        }catch(CharacterCodingException e){throw new IOException("Invalid UTF-8",e);}
    }
    void write(OutputStream output)throws IOException{
        DataOutputStream out=new DataOutputStream(output);
        byte[] body=encode(text);out.write(("M3"+node+session).getBytes(StandardCharsets.US_ASCII));out.writeLong(seq);out.writeLong(ack);out.writeShort(body.length);out.write(body);out.flush();
    }
    static ChatWire read(InputStream input)throws IOException{
        DataInputStream in=new DataInputStream(input);byte[] header=new byte[16];in.readFully(header);
        String id=new String(header,StandardCharsets.US_ASCII);if(!id.matches("M3[0-9a-f]{14}"))throw new IOException("Incompatible protocol");
        long seq=in.readLong(), ack=in.readLong();int size=in.readUnsignedShort();if(size>MAX_BYTES)throw new IOException("Payload too large");
        byte[] body=new byte[size];in.readFully(body);
        String text;
        try{text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString();}
        catch(CharacterCodingException e){throw new IOException("Invalid payload",e);}
        return new ChatWire(id.substring(2,10),id.substring(10),seq,ack,text);
    }
}
