package cn.blockforge.zhizi.ae;

import appeng.api.networking.IGrid;
import appeng.api.networking.IManagedGridNode;
import java.util.Optional;

/** Role-explicit lifecycle; destroyed managed nodes are never reusable. */
public interface AeNodeLifecycle {
    Optional<IManagedGridNode> managedNode(NodeRole role);
    Optional<IGrid> currentGrid(NodeRole role);
    long epoch(NodeRole role);
    void scheduleCreate();
    void destroy();
}
