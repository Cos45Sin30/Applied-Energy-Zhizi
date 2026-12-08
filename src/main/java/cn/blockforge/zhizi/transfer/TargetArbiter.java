package cn.blockforge.zhizi.transfer;

import cn.blockforge.zhizi.access.ResourcePort;
import java.util.Optional;

/** Server-thread serial arbitration; same target position/resource is conservatively identical. */
public interface TargetArbiter {
    Optional<Lease> acquire(Target source, Target target);
    record Target(String dimension, int x, int y, int z, ResourcePort.Kind kind) {}
    interface Lease extends AutoCloseable { @Override void close(); }
    // C4 rejects known self-transfer before extraction; cross-position shared storage is a stated limit.
}
