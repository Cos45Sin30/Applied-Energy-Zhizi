package cn.blockforge.zhizi.ae;

/** Transient authorization is separate from both this diagnostic and ownerClaim. */
public enum InterfaceConnectionMode {
    DIRECT_COUNTED, VERIFYING, QUARANTINED, DELEGATED;
    public boolean requiresChannel() { return false; }
    public static boolean stable(long since,long now,int ticks) {
        return since!=Long.MIN_VALUE && now>=since && now-since>=ticks;
    }
    public static boolean rebuildDue(long previous,long now,int interval) {
        return previous==Long.MIN_VALUE || now>=previous && now-previous>=interval;
    }
}
