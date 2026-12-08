package cn.blockforge.zhizi.access;

import java.util.UUID;
import net.minecraft.core.Direction;

/** C4/C5 resolves only naturally loaded targetPos, using the explicit physical targetFace. */
public interface CapabilityAccess {
    ResourcePort<?> port(UUID interfaceId, ResourcePort.Kind kind, Direction targetFace);
    void invalidate(UUID interfaceId);
    // Capability-cache callbacks mark dirty only; unsupported is not a fabricated zero balance.
}
