package cn.blockforge.zhizi.visual;

import appeng.api.networking.IGridNode;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.blockentity.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/** Server-authored display state only. It never grants any execution authority. */
public final class DeviceChannelVisual {
    public static final BooleanProperty ONLINE=BooleanProperty.create("online");
    private DeviceChannelVisual(){}
    private static final java.util.Map<BlockEntity, Long> DARK_SINCE = new java.util.WeakHashMap<>();

    public static boolean lit(IGridNode node) {
        return node != null && (node.isPowered() || node.getUsedChannels() > 0);
    }
    public static void sync(BlockEntity be,boolean online){
        var level=be.getLevel();if(level==null||level.isClientSide()||be.isRemoved())return;
        var state = be.getBlockState();
        if (!state.hasProperty(ONLINE)) return;
        if (online || !state.getValue(ONLINE)) DARK_SINCE.remove(be);
        if (online == state.getValue(ONLINE)) return;
        if (!online && level.getGameTime() - DARK_SINCE.computeIfAbsent(be, ignored -> level.getGameTime()) < 15) return;
        level.setBlock(be.getBlockPos(), state.setValue(ONLINE, online), 2);
    }
    public static boolean connected(ZhiziDeviceBlockEntity be){
        if (be instanceof DispatcherBlockEntity dispatcher) {
            for (var direction : net.minecraft.core.Direction.values()) {
                if (lit(dispatcher.faceNode(direction))) return true;
            }
            return false;
        }
        if(be instanceof LogicInterfaceBlockEntity endpoint){
            var node=endpoint.node(NodeRole.PRIMARY);if(node==null||!endpoint.physicallyConnected(NodeRole.PRIMARY))return false;
            return lit(node);
        }
        if(be instanceof DispatchPanelBlockEntity panel)return lit(panel.node(NodeRole.PRIMARY));
        return false;
    }
}
