package cn.blockforge.zhizi.ae;

/** No persistent Grid handles. Consumers must obtain a fresh snapshot immediately before a side effect. */
public record NetworkGateSnapshot(long primaryEpoch, long secondaryEpoch, long modeRevision,
        long policyRevision, long gameTime, boolean primaryActive, boolean physicallyCertified, Fault fault) {
    public enum Fault {
        NONE, DISCONNECTED, BOOTING, PRIMARY_INACTIVE, VERIFYING, GRID_SHORT,
        PRIVATE_GRID_CONFLICT, UNSUPPORTED_DOWNSTREAM_DEVICE, UNKNOWN, OWNER_MISMATCH,
        UNBOUND, MODE_MISMATCH, ENDPOINT_INACTIVE, LIMIT_EXCEEDED, POWER_RECEIPT_INVALID
    }
    public boolean permitsExecution() {
        return primaryActive && physicallyCertified && fault == Fault.NONE;
    }
    public boolean sameProof(NetworkGateSnapshot other) {
        return other != null && permitsExecution() && other.permitsExecution()
            && primaryEpoch == other.primaryEpoch && secondaryEpoch == other.secondaryEpoch
            && modeRevision == other.modeRevision && policyRevision == other.policyRevision
            && gameTime == other.gameTime;
    }
}
