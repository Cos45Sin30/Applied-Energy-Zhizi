package cn.blockforge.zhizi.ae;

import appeng.api.networking.IGridNode;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import java.util.UUID;
import net.minecraft.core.Direction;

/** An exact live face identity; role views are never used to resolve a second donor. */
public record DispatcherNodeOwner(DispatcherBlockEntity host, NodeRole role, UUID instanceId, Direction face) {
    public DispatcherNodeOwner(DispatcherBlockEntity host,NodeRole role,UUID instanceId) {
        this(host,role,instanceId,null);
    }
    public IGridNode node() { return face==null?host.node(role):host.faceNode(face); }
    public boolean valid() {
        var node=node();
        return !host.isRemoved() && host.instanceId().equals(instanceId)
            && node!=null && node.getOwner()==this && host.ownsRoleNode(role,node);
    }
}
