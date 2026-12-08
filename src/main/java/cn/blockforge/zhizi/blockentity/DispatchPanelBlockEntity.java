package cn.blockforge.zhizi.blockentity;

import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/** Passive main-grid management anchor; no subnet/program/resource buffer. */
public final class DispatchPanelBlockEntity extends ZhiziDeviceBlockEntity {
    public static final double IDLE_AE_PER_TICK=0;
    public DispatchPanelBlockEntity(BlockPos pos,BlockState state) {super(ZhiziRegistries.DISPATCH_PANEL_BE.get(),pos,state);}
    @Override protected double idleUsage(NodeRole role) {return 0;}
    @Override protected boolean requiresChannel(NodeRole role){return false;}
    public List<DispatcherBlockEntity> primaryCandidates() {
        var node=node(NodeRole.PRIMARY);
        if(node==null || !serviceTickCurrent() || !physicallyConnected(NodeRole.PRIMARY)
            || !cn.blockforge.zhizi.membership.MembershipRuntime.certified(this))return List.of();
        return cn.blockforge.zhizi.management.ManagementAnchor.of(this).candidates();
    }
}
