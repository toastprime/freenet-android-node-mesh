package win.freecushion.meshnative;

/** A missing metadata callback is not proof that an Android P2P group ended. */
final class GroupObservation {
    enum Result { PRESENT, ABSENT, UNCERTAIN }
    private int consecutiveMissing;
    Result observe(boolean metadataPresent, boolean connectionFormed,
                   boolean connectionKnown, boolean usableSnapshot, boolean activeGroup) {
        if (usableSnapshot) {
            consecutiveMissing = 0;
            return Result.PRESENT;
        }
        if (metadataPresent || !connectionKnown || connectionFormed) {
            consecutiveMissing = 0;
            return Result.UNCERTAIN;
        }
        // Both independently queried views must agree twice for an active link.
        if (!activeGroup || ++consecutiveMissing >= 2) {
            consecutiveMissing = 0;
            return Result.ABSENT;
        }
        return Result.UNCERTAIN;
    }
    void reset() { consecutiveMissing = 0; }
}
