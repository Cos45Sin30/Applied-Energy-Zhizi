package cn.blockforge.zhizi.management;

import appeng.api.networking.IGrid;
import cn.blockforge.zhizi.ae.DispatcherNodeOwner;
import cn.blockforge.zhizi.ae.NodeRole;
import cn.blockforge.zhizi.blockentity.DispatchPanelBlockEntity;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.blockentity.ZhiziDeviceBlockEntity;
import cn.blockforge.zhizi.membership.MembershipRuntime;
import cn.blockforge.zhizi.membership.MembershipStore;
import cn.blockforge.zhizi.membership.ZhiziMembershipSavedData;
import cn.blockforge.zhizi.part.PanelPart;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;

/** Captures a real host/slot identity. Opening wire is never an input to this authority. */
public final class ManagementAnchor {
    private final ZhiziDeviceBlockEntity legacy;
    private final PanelPart part;
    private final BlockEntity host;
    private final ServerLevel level;
    private final BlockPos pos;
    private final UUID instance;
    private final Direction side;

    private ManagementAnchor(ZhiziDeviceBlockEntity legacy,PanelPart part,BlockEntity host) {
        this.legacy=legacy;this.part=part;this.host=Objects.requireNonNull(host);
        if(!(host.getLevel() instanceof ServerLevel server))throw new IllegalArgumentException("ANCHOR_LEVEL");
        level=server;pos=host.getBlockPos().immutable();
        instance=part==null?legacy.instanceId():part.instanceId();side=part==null?null:part.mountSide();
    }
    public static ManagementAnchor of(ZhiziDeviceBlockEntity anchor) {
        return new ManagementAnchor(Objects.requireNonNull(anchor),null,anchor);
    }
    public static ManagementAnchor of(PanelPart anchor) {
        Objects.requireNonNull(anchor);return new ManagementAnchor(null,anchor,anchor.hostEntity());
    }
    public ServerLevel level(){return level;}
    public BlockPos pos(){return pos;}
    public UUID instanceId(){return instance;}
    public boolean isPanel(){return part!=null?part.kind()!=PanelPart.Kind.DISPLAY:legacy instanceof DispatchPanelBlockEntity;}
    public boolean registerLegacy(){return hostPresent() && (part!=null || MembershipRuntime.register(legacy));}
    private boolean hostPresent(){
        return host.getLevel()==level && !host.isRemoved() && level.isLoaded(pos) && host.getBlockPos().equals(pos)
            && level.getBlockEntity(pos)==host;
    }
    public boolean actual(){
        if(!hostPresent())return false;
        if(part!=null)return isPanel() && part.hostEntity()==host && part.present() && part.mountSide()==side
            && side!=null && instance.equals(part.instanceId());
        return instance.equals(legacy.instanceId()) && MembershipRuntime.certified(legacy);
    }
    public boolean allowed(UUID actor,AccessPolicy.Permission permission){
        if(actor==null || permission==null || !actual())return false;
        if(part!=null)return part.owner().filter(actor::equals).isPresent();
        var data=ZhiziMembershipSavedData.get(level);
        return data.writable() && data.access().allowed(actor,instance,permission);
    }
    public boolean integrates() { return part != null && part.kind() == PanelPart.Kind.INTEGRATION; }
    public boolean ready(){
        if(!isPanel() || !actual())return false;
        if(part!=null)return part.cableReady();
        var node=legacy.node(NodeRole.PRIMARY);
        return node!=null && node.hasGridBooted() && legacy.physicallyConnected(NodeRole.PRIMARY);
    }
    public Optional<IGrid> grid(){
        if(!actual())return Optional.empty();
        var node=part==null?legacy.node(NodeRole.PRIMARY):part.getGridNode();
        return node==null?Optional.empty():Optional.of(node.getGrid());
    }
    public List<DispatcherBlockEntity> candidates(){
        var grid=grid().orElse(null);if(!ready() || grid==null)return List.of();
        var hosts=new LinkedHashSet<DispatcherBlockEntity>();int scanned=0;
        for(var owner:grid.getMachines(DispatcherNodeOwner.class)){
            if(++scanned>256)break;
            if(owner.valid() && owner.node().getGrid()==grid && reachable(owner.host(),grid))hosts.add(owner.host());
        }
        return List.copyOf(hosts);
    }
    public boolean reaches(DispatcherBlockEntity dispatcher){
        return ready() && grid().map(grid->reachable(dispatcher,grid)).orElse(false);
    }
    private boolean reachable(DispatcherBlockEntity dispatcher,IGrid grid){
        return dispatcher.managementConnected(grid) && (!integrates() || dispatcher.isSecondaryGrid(grid));
    }
    public ManagementSession.Anchor sessionAnchor(){
        var kind=part!=null?ManagementSession.Kind.PANEL_PART:isPanel()?ManagementSession.Kind.PANEL:ManagementSession.Kind.LOCAL_DISPATCHER;
        return new ManagementSession.Anchor(kind,level.dimension().identifier().toString(),pos.getX(),pos.getY(),pos.getZ(),instance,side);
    }
    /** Part names/ACL are not routed through the position-unique legacy membership store. */
    public Optional<MembershipStore.DeviceRecord> descriptor(){
        return part==null && actual()?Optional.of(MembershipRuntime.descriptor(legacy)):Optional.empty();
    }
}
