package cn.blockforge.zhizi.membership;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Persistent identity catalog; transient loaded-state cache must not force chunk loading. */
public interface DeviceRegistry {
    Optional<Device> find(UUID instanceId);
    List<Device> page(int offset, int limit);
    record Device(UUID instanceId, UUID deviceId, Kind kind, String dimension, int x, int y, int z,
                  UUID owner, Optional<UUID> ownerClaim, boolean confirmedRemoved, LoadState loadState) {}
    enum Kind { DISPATCHER, LOGIC_INTERFACE, DISPATCH_PANEL }
    enum LoadState { LOADED, UNLOADED, UNKNOWN, QUARANTINED }
    // C2 commits registration/tombstones in SavedData; no persisted IGrid or physical edge graph.
}
