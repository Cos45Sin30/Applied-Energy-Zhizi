package cn.blockforge.zhizi.ae;

import appeng.api.networking.IGrid;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.blockentity.LogicInterfaceBlockEntity;
import cn.blockforge.zhizi.part.LogicInterfacePart;
import java.util.List;

/** Exact owner classes, including inactive nodes when proving uniqueness. ACL belongs to C2/C6. */
public final class AeGridDirectory {
    private AeGridDirectory() { }
    public static List<DispatcherBlockEntity> dispatchers(IGrid grid, NodeRole role) {
        return grid.getMachines(DispatcherNodeOwner.class).stream()
            .filter(o -> o.role() == role && o.valid() && o.node().getGrid() == grid)
            .map(DispatcherNodeOwner::host).distinct().toList();
    }
    public static List<LogicEndpoint> interfaces(IGrid grid) {
        return java.util.stream.Stream.<LogicEndpoint>concat(grid.getMachines(LogicInterfaceBlockEntity.class).stream(),grid.getMachines(LogicInterfacePart.class).stream())
            .filter(be -> !be.isRemoved() && be.node(NodeRole.PRIMARY) != null
                && be.node(NodeRole.PRIMARY).getGrid() == grid).toList();
    }
}
