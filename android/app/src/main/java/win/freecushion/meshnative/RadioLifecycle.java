package win.freecushion.meshnative;

/** Single-thread actor state; at most one Android radio operation is in flight. */
final class RadioLifecycle {
    enum Phase { STOPPED, CHECKING, REGISTERING, DISCOVERING, INVITING, GROUP, RECOVERING, EXTERNAL_GROUP }
    enum Operation { INSPECT_GROUP, ADD_SERVICE, ADD_REQUEST, DISCOVER, CONNECT, CANCEL_CONNECT, REMOVE_GROUP, REMOVE_REQUEST, REMOVE_SERVICE, STOP_DISCOVERY }
    static final class Ticket {
        final long epoch,serial; final Operation operation;
        private Ticket(long epoch,long serial,Operation operation){this.epoch=epoch;this.serial=serial;this.operation=operation;}
    }
    private long epoch,serial;
    private Phase phase=Phase.STOPPED;
    private Ticket inFlight;
    Phase phase(){return phase;}
    boolean busy(){return inFlight!=null;}
    boolean active(){return phase!=Phase.STOPPED;}
    void start(){if(active())throw new IllegalStateException("Already started");epoch++;phase=Phase.CHECKING;}
    void stop(){epoch++;inFlight=null;phase=Phase.STOPPED;}
    void move(Phase next){
        if(!active()||busy()||next==Phase.STOPPED)throw new IllegalStateException("Invalid radio transition");
        boolean allowed=phase==next||next==Phase.RECOVERING;
        switch(phase){
            case CHECKING: allowed|=next==Phase.REGISTERING||next==Phase.EXTERNAL_GROUP;break;
            case REGISTERING: allowed|=next==Phase.DISCOVERING;break;
            case DISCOVERING: allowed|=next==Phase.INVITING||next==Phase.GROUP;break;
            case INVITING: allowed|=next==Phase.GROUP;break;
            case GROUP: allowed|=next==Phase.REGISTERING||next==Phase.EXTERNAL_GROUP;break;
            case RECOVERING: case EXTERNAL_GROUP: allowed|=next==Phase.REGISTERING||next==Phase.EXTERNAL_GROUP;break;
            default: break;
        }
        if(!allowed)throw new IllegalStateException("Invalid radio transition "+phase+" -> "+next);
        phase=next;
    }
    Ticket begin(Operation work){
        if(!active()||busy())return null;
        boolean allowed;
        switch(work){
            case INSPECT_GROUP: allowed=phase!=Phase.REGISTERING;break;
            case CONNECT: allowed=phase==Phase.INVITING||phase==Phase.GROUP;break;
            case CANCEL_CONNECT: allowed=phase==Phase.INVITING;break;
            case REMOVE_GROUP: allowed=phase==Phase.RECOVERING;break;
            case DISCOVER: allowed=phase==Phase.DISCOVERING;break;
            default: allowed=phase==Phase.REGISTERING;break;
        }
        if(!allowed)throw new IllegalStateException("Operation "+work+" not allowed in "+phase);
        return inFlight=new Ticket(epoch,++serial,work);
    }
    boolean current(Ticket ticket){return ticket!=null&&ticket==inFlight&&ticket.epoch==epoch;}
    boolean complete(Ticket ticket){if(!current(ticket))return false;inFlight=null;return true;}
    void resetChannel(){if(!active())return;epoch++;inFlight=null;phase=Phase.CHECKING;}
}
