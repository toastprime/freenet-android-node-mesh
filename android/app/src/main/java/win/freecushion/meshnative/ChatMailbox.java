package win.freecushion.meshnative;

import java.io.*;
import java.util.*;

/** A session-only, bounded, acknowledged mailbox. No disk, contacts or other apps. */
final class ChatMailbox {
    static final int MAX_PENDING=16, MAX_HISTORY=50;
    final String node,session;
    private String peer="",peerSession="";
    private long sent=0,received=0,acked=0;
    private final ArrayDeque<Entry> pending=new ArrayDeque<>();
    private final ArrayDeque<Entry> history=new ArrayDeque<>();
    private static final class Entry {
        final long seq;final boolean local;final String text; boolean delivered;
        Entry(long seq,boolean local,String text,boolean delivered){this.seq=seq;this.local=local;this.text=text;this.delivered=delivered;}
    }
    ChatMailbox(String node,String session){this.node=node;this.session=session;}
    synchronized boolean ready(){return !peer.isEmpty();}
    synchronized int pendingCount(){return pending.size();}
    synchronized long queue(String text)throws IOException{
        if(!ready())throw new IOException("Wait for a connected peer");
        if(text.trim().isEmpty())throw new IOException("Enter a message");
        if(ChatWire.encode(text).length>ChatWire.MAX_BYTES)throw new IOException("Message exceeds 1024 UTF-8 bytes");
        if(pending.size()>=MAX_PENDING)throw new IOException("Send queue full");
        Entry e=new Entry(++sent,true,text,false);pending.add(e);addHistory(e);return e.seq;
    }
    private void addHistory(Entry e){history.add(e);while(history.size()>MAX_HISTORY)history.remove();}
    synchronized ChatWire outgoing()throws IOException{
        Entry next=pending.peek();
        return new ChatWire(node,session,next==null?0:next.seq,received,next==null?"":next.text);
    }
    synchronized void accept(ChatWire f)throws IOException{
        if(f.node.equals(node))throw new IOException("Self packet");
        if(!peer.isEmpty()&&(!peer.equals(f.node)||!peerSession.equals(f.session)))throw new IOException("Peer session changed");
        Entry head=pending.peek();
        if(f.ack>acked&&(head==null||head.seq!=f.ack))throw new IOException("Unexpected acknowledgment");
        if(f.seq>received&&f.seq!=received+1)throw new IOException("Unexpected sequence");
        if(peer.isEmpty()){peer=f.node;peerSession=f.session;}
        if(f.ack>acked){pending.remove();head.delivered=true;acked=f.ack;}
        if(f.seq>received){received=f.seq;addHistory(new Entry(f.seq,false,f.text,true));}
    }
    synchronized String transcript(){
        if(history.isEmpty())return "No messages. Test text only; history clears when the link ends.";
        StringBuilder b=new StringBuilder();
        for(Entry e:history){
            if(b.length()>0)b.append("\n\n");
            b.append(e.local?"You":"Peer "+peer).append(e.local?(e.delivered?" [delivered]":" [pending]"):"").append(":\n").append(e.text);
        }
        return b.toString();
    }
}
