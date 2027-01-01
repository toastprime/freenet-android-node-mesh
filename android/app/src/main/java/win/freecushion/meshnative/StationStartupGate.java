package win.freecushion.meshnative;

/** Release direct discovery once, after the station result or bounded timeout. */
final class StationStartupGate {
    private boolean released,stopped;
    synchronized boolean release(){if(released||stopped)return false;released=true;return true;}
    synchronized void stop(){stopped=true;}
}
