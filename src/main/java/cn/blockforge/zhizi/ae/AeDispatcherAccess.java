package cn.blockforge.zhizi.ae;

import appeng.api.networking.IGrid;
import appeng.api.networking.security.IActionHost;
import java.util.Optional;
import java.util.UUID;

public interface AeDispatcherAccess extends IActionHost {
    UUID dispatcherId();
    long primaryEpoch();
    long secondaryEpoch();
    boolean primaryActive();
    Optional<IGrid> primaryGrid();
    Optional<IGrid> secondaryGrid();
    NetworkGateSnapshot networkGate();
}
