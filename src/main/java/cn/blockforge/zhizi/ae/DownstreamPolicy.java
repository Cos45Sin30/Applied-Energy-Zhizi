package cn.blockforge.zhizi.ae;

import appeng.api.implementations.parts.ICablePart;
import appeng.api.networking.GridFlags;
import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import appeng.api.storage.IStorageProvider;
import appeng.blockentity.misc.VibrationChamberBlockEntity;
import appeng.blockentity.networking.ControllerBlockEntity;
import appeng.blockentity.networking.CrystalResonanceGeneratorBlockEntity;
import appeng.blockentity.networking.CreativeEnergyCellBlockEntity;
import appeng.blockentity.networking.EnergyAcceptorBlockEntity;
import appeng.blockentity.networking.EnergyCellBlockEntity;
import appeng.parts.networking.EnergyAcceptorPart;
import appeng.parts.networking.QuartzFiberPart;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.blockentity.DispatchPanelBlockEntity;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.config.ExecutionLimits;
import cn.blockforge.zhizi.part.PanelPart;
import java.util.IdentityHashMap;
import static cn.blockforge.zhizi.ae.NetworkGateSnapshot.Fault;

/** Classifies the current physical members independently of AE boot, power and channel allocation. */
public final class DownstreamPolicy {
    private DownstreamPolicy() { }
    public enum Duty { MAIN, COMMUNICATION, UNVERIFIED }
    public record Result(Duty duty, Fault fault, DispatcherNodeOwner anchor, long revision, int examined) {
        public boolean supported() { return duty==Duty.COMMUNICATION; }
        public boolean provesMain() { return duty==Duty.MAIN; }
    }

    private static boolean mainService(IGridNode node, Object owner) {
        return node.hasFlag(GridFlags.REQUIRE_CHANNEL)
            || node.getService(IStorageProvider.class)!=null || owner instanceof ControllerBlockEntity;
    }

    public static boolean powerInfrastructure(Object owner) {
        // These AE2 nodes transport, convert or store only energy. Other machines may also expose
        // an energy buffer, so a generic energy capability cannot certify a private network.
        return owner instanceof EnergyCellBlockEntity || owner instanceof CreativeEnergyCellBlockEntity
            || owner instanceof EnergyAcceptorBlockEntity || owner instanceof EnergyAcceptorPart
            || owner instanceof QuartzFiberPart || owner instanceof CrystalResonanceGeneratorBlockEntity
            || owner instanceof VibrationChamberBlockEntity;
    }

    private static boolean wirelessTransport(IGridNode node, Object owner) {
        if (mainService(node, owner) || !(owner instanceof net.minecraft.world.level.block.entity.BlockEntity block)
            || block.isRemoved()) return false;
        var id = net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(block.getType());
        if (id == null) return false;
        return switch (id.toString()) {
            case "extendedae_plus:wireless_transceiver", "extendedae_plus:labeled_wireless_transceiver",
                "extendedae:wireless_hub", "extendedae:wireless_connect", "extendedae:wireless_connector" ->
                owner instanceof appeng.api.networking.IInWorldGridNodeHost host
                    && java.util.Arrays.stream(net.minecraft.core.Direction.values()).anyMatch(side -> host.getGridNode(side) == node);
            default -> false;
        };
    }

    public static Result audit(IGrid grid) {
        int count=0;
        long signature=Integer.toUnsignedLong(System.identityHashCode(grid));
        boolean main=false,unknown=false,invalid=false;
        var anchors=new IdentityHashMap<DispatcherBlockEntity,DispatcherNodeOwner>();
        for(var node:grid.getNodes()) {
            if(++count>ExecutionLimits.DOWNSTREAM_AUDIT_NODES)
                return new Result(Duty.UNVERIFIED,Fault.LIMIT_EXCEEDED,null,signature,count-1);
            signature+=Integer.toUnsignedLong(System.identityHashCode(node))*0x9E3779B1L;
            Object owner=node.getOwner();
            if(owner instanceof DispatcherNodeOwner marker) {
                if(!marker.valid() || marker.node()!=node || node.getGrid()!=grid)invalid=true;
                else anchors.put(marker.host(),marker);
            } else if(owner instanceof ICablePart cable) {
                if(cable.getGridNode()!=node)invalid=true;
            } else if(owner instanceof LogicEndpoint endpoint) {
                // A newly placed or rebuilding endpoint initially requests a channel itself.
                if(endpoint.isRemoved() || endpoint.node(NodeRole.PRIMARY)!=node)invalid=true;
            } else if(owner instanceof DispatchPanelBlockEntity panel) {
                if(panel.isRemoved() || panel.node(NodeRole.PRIMARY)!=node)invalid=true;
            } else if(owner instanceof PanelPart panel && panel.kind()!=PanelPart.Kind.DISPLAY) {
                if(!panel.present() || panel.getGridNode()!=node)invalid=true;
            } else if(mainService(node,owner)) {
                main=true;
            } else if(!powerInfrastructure(owner) && !wirelessTransport(node,owner)) {
                unknown=true;
            }
        }
        var anchor=anchors.size()==1?anchors.values().iterator().next():null;
        if(invalid)return new Result(Duty.UNVERIFIED,Fault.UNKNOWN,anchor,signature,count);
        // A proven main may be shared by multiple dispatchers. Other grids have a single authority.
        if(main)return new Result(Duty.MAIN,Fault.UNSUPPORTED_DOWNSTREAM_DEVICE,anchor,signature,count);
        if(anchors.size()>1)return new Result(Duty.UNVERIFIED,Fault.PRIVATE_GRID_CONFLICT,null,signature,count);
        if(unknown || anchor==null)return new Result(Duty.UNVERIFIED,Fault.UNKNOWN,anchor,signature,count);
        return new Result(Duty.COMMUNICATION,Fault.NONE,anchor,signature,count);
    }
}
