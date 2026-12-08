package cn.blockforge.zhizi.config;

/** Default contract values; C3/C6 wire validated configuration and fair world budgets. */
public record ExecutionLimits(int expressionSteps, int capabilityCalls, int scannedSlots,
                              int astDepth, int variables, int rules, int actionsPerRule,
                              int endpoints, int commandBytes, int programBytes, int pageRows) {
    public static final ExecutionLimits DEFAULT = new ExecutionLimits(
        1024, 64, 128, 32, 64, 64, 16, 256, 16 * 1024, 64 * 1024, 32);
    public static final int WORLD_STEPS_PER_TICK = 4096;
    public static final int WORLD_CALLS_PER_TICK = 256;
    public static final boolean AUTO_CLAIM_DEFAULT = false;
    public static final int DOWNSTREAM_AUDIT_NODES = 512;
    public static final int MODE_STABLE_TICKS = 20;
    public static final int MODE_REBUILD_INTERVAL = 20;
    public static final int WORLD_MODE_REBUILDS_PER_TICK = 16;
    public static final int WORLD_DEVICE_STATES_PER_TICK = 256;
    public static final double SECONDARY_AE_PER_TICK = 128;
    public static final double AE_TRANSIT_CAPACITY = 1024;
}
