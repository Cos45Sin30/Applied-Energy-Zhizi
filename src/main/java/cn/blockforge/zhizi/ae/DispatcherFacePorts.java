package cn.blockforge.zhizi.ae;

import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.*;
import cn.blockforge.zhizi.blockentity.DispatcherBlockEntity;
import cn.blockforge.zhizi.config.ExecutionLimits;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

/** Six physically independent nodes. No internal edge, energy transfer or storage service. */
public final class DispatcherFacePorts {
    private static final class Port {
        final Direction face;
        IManagedGridNode managed;
        NodeRole role=NodeRole.PRIMARY,pending;
        CompoundTag saved=new CompoundTag();
        long candidate=Long.MIN_VALUE,since=Long.MIN_VALUE,lastRebuild=Long.MIN_VALUE,recreateAt=Long.MAX_VALUE;
        boolean withdrawn;
        IGrid observedGrid;
        long observedSince,observedRevision,lastObservation=Long.MIN_VALUE;
        Port(Direction face){this.face=face;}
        IGridNode node(){return managed==null?null:managed.getNode();}
    }
    private final DispatcherBlockEntity host;
    private final BooleanSupplier rebuildBudget;
    private final EnumMap<Direction,Port> ports=new EnumMap<>(Direction.class);
    private long revision,shortPairs;
    /** Retain an external splice until separation or a stable, fully audited child is proven. */
    public boolean shorted() {
        if(shortPairs!=0)return true;
        var all=Direction.values();
        for(int i=0;i<all.length;i++)for(int j=i+1;j<all.length;j++) {
            var a=ports.get(all[i]);var b=ports.get(all[j]);
            if(!connected(a)||!connected(b)||a.node().getGrid()!=b.node().getGrid())continue;
            if(a.role!=b.role && DownstreamPolicy.audit(a.node().getGrid()).provesMain())return true;
        }
        return false;
    }
    public NetworkGateSnapshot.Fault safetyFault() {
        if(shorted())return NetworkGateSnapshot.Fault.GRID_SHORT;
        for(var port:ports.values())if(connected(port)) {
            var fault=DownstreamPolicy.audit(port.node().getGrid()).fault();
            if(fault==NetworkGateSnapshot.Fault.PRIVATE_GRID_CONFLICT || fault==NetworkGateSnapshot.Fault.LIMIT_EXCEEDED
                || fault==NetworkGateSnapshot.Fault.UNKNOWN)return fault;
        }
        return NetworkGateSnapshot.Fault.NONE;
    }
    private boolean confirmedUnwired(Port port) {
        var level=(ServerLevel)host.getLevel();
        var neighbor=host.getBlockPos().relative(port.face);
        var chunk=level.getChunkSource().getChunkNow(neighbor.getX()>>4,neighbor.getZ()>>4);
        if(chunk==null)return false;
        // A cable bus or other block entity may have been read before its AE capability is ready.
        return !chunk.getBlockState(neighbor).hasBlockEntity() && GridHelper.getNodeHost(level,neighbor)==null;
    }
    private void observeBootedGrid(Port port,long now) {
        var grid=connected(port) && port.node().hasGridBooted()?port.node().getGrid():null;
        long auditRevision=grid==null?0:DownstreamPolicy.audit(grid).revision();
        if(grid!=port.observedGrid || auditRevision!=port.observedRevision || port.lastObservation!=now-1)
            port.observedSince=now;
        port.observedGrid=grid;
        port.observedRevision=auditRevision;
        port.lastObservation=now;
    }
    private boolean confirmedSeparated(Port a,Port b,long now) {
        if(!connected(a) && confirmedUnwired(a) || !connected(b) && confirmedUnwired(b))return true;
        if(a.observedGrid==null || b.observedGrid==null
            || now-Math.max(a.observedSince,b.observedSince)<ExecutionLimits.MODE_STABLE_TICKS)return false;
        if(a.observedGrid!=b.observedGrid)return true;
        // Multiple faces may legitimately touch one child. Removing a remote main splice
        // restores that child without splitting these two face nodes into separate grids.
        var audit=DownstreamPolicy.audit(a.observedGrid);
        return audit.supported() && audit.anchor().host()==host;
    }
    private void updateShorts() {
        long now=host.getLevel().getGameTime(),next=0;var all=Direction.values();
        if(shortPairs!=0)for(var port:ports.values())observeBootedGrid(port,now);
        for(int i=0;i<all.length;i++)for(int j=i+1;j<all.length;j++) {
            var a=ports.get(all[i]);var b=ports.get(all[j]);long bit=1L<<(i*6+j);
            if((shortPairs&bit)!=0){
                if(!confirmedSeparated(a,b,now))next|=bit;
                continue;
            }
            if(!connected(a)||!connected(b)||a.node().getGrid()!=b.node().getGrid())continue;
            if(a.role!=b.role && DownstreamPolicy.audit(a.node().getGrid()).provesMain())next|=bit;
        }
        if(next!=shortPairs){
            shortPairs=next;
            if(next==0)for(var port:ports.values())port.observedGrid=null;
            changed(true);
        }
    }
    private int generation;
    private boolean scheduled;
    public DispatcherFacePorts(DispatcherBlockEntity host,BooleanSupplier rebuildBudget) {
        this.host=host;this.rebuildBudget=rebuildBudget;
        for(var face:Direction.values())ports.put(face,new Port(face));
    }
    public long revision(){return revision;}
    public record Status(Direction face,String role,boolean connected,boolean booted,boolean powered,
                         boolean requiresChannel,boolean channelSatisfied,String fault){}
    /** Display-only snapshots; authorization continues to use current live nodes and audits. */
    public List<Status> statuses(){
        var result=new ArrayList<Status>();
        for(var face:Direction.values()){
            var port=ports.get(face);var node=port.node();boolean connected=connected(port);
            var audit=connected?DownstreamPolicy.audit(node.getGrid()):null;
            String role=!connected?"DISCONNECTED":port.withdrawn||port.pending!=null||port.since!=Long.MIN_VALUE || audit.duty()==DownstreamPolicy.Duty.UNVERIFIED
                || (port.role==NodeRole.PRIMARY)!=audit.provesMain()?"VERIFYING"
                :port.role==NodeRole.PRIMARY?"PRIMARY_INPUT":"SECONDARY_OUTPUT";
            String fault=!connected?"DISCONNECTED":audit.fault().name();
            if(connected && port.role==NodeRole.PRIMARY && audit.provesMain())
                fault=!node.hasGridBooted()?"BOOTING":!node.isPowered()?"NO_POWER":!node.meetsChannelRequirements()?"NO_CHANNEL":"NONE";
            result.add(new Status(face,role,connected,node!=null&&node.hasGridBooted(),node!=null&&node.isPowered(),
                node!=null&&node.hasFlag(GridFlags.REQUIRE_CHANNEL),node!=null&&node.meetsChannelRequirements(),fault));
        }
        return List.copyOf(result);
    }
    private void changed(boolean topology) {revision++;host.facePortsInvalidated(topology);host.setChanged();}
    private IManagedGridNode make(Port port) {
        var owner=new DispatcherNodeOwner(host,port.role,host.instanceId(),port.face);
        var managed=GridHelper.createManagedNode(owner,new IGridNodeListener<DispatcherNodeOwner>() {
            public void onSaveChanges(DispatcherNodeOwner owner,IGridNode node){host.setChanged();}
            public void onGridChanged(DispatcherNodeOwner owner,IGridNode node){changed(true);}
            public void onInWorldConnectionChanged(DispatcherNodeOwner owner,IGridNode node){changed(true);}
            public void onStateChanged(DispatcherNodeOwner owner,IGridNode node,State state){changed(false);}
        }).setTagName("node").setInWorldNode(true).setExposedOnSides(Set.of(port.face))
            .setIdlePowerUsage(port.role==NodeRole.PRIMARY?DispatcherBlockEntity.IDLE_AE_PER_TICK:0);
        if(port.role==NodeRole.PRIMARY)managed.setFlags(GridFlags.REQUIRE_CHANNEL);else managed.setFlags();
        if(host.ownerId().isPresent() && host.getLevel() instanceof ServerLevel server)
            managed.setOwningPlayerId(IPlayerRegistry.getMapping(server).getPlayerId(host.ownerId().orElseThrow()));
        managed.loadFromNBT(port.saved);
        return managed;
    }
    public void firstTick() {
        if(scheduled || host.isRemoved() || !(host.getLevel() instanceof ServerLevel))return;
        if(ports.values().stream().allMatch(p->p.managed!=null||p.recreateAt!=Long.MAX_VALUE))return;
        scheduled=true;int ticket=generation;
        GridHelper.onFirstTick(host,be->{
            if(ticket!=generation || be.isRemoved() || !(be.getLevel() instanceof ServerLevel))return;
            scheduled=false;
            for(var port:ports.values())if(port.managed==null && port.recreateAt==Long.MAX_VALUE)create(port);
        });
    }
    private void create(Port port) {
        port.managed=make(port);port.withdrawn=false;port.recreateAt=Long.MAX_VALUE;
        port.managed.create(host.getLevel(),host.getBlockPos());changed(true);
    }
    public IGridNode node(Direction face){var port=ports.get(face);return port==null?null:port.node();}
    public boolean owns(NodeRole role,IGridNode node) {
        if(node==null)return false;
        for(var port:ports.values())if(port.role==role && port.node()==node)return true;
        return false;
    }
    private boolean connected(Port port) {
        var node=port.node();return !port.withdrawn && node!=null && node.getInWorldConnections().containsKey(port.face);
    }
    private boolean donor(Port port) {
        var node=port.node();
        return port.role==NodeRole.PRIMARY && connected(port) && node.hasFlag(GridFlags.REQUIRE_CHANNEL)
            && node.hasGridBooted() && node.isActive()
            && DownstreamPolicy.audit(node.getGrid()).provesMain();
    }
    public IGridNode view(NodeRole role) {
        if(role==NodeRole.PRIMARY) {
            for(var port:ports.values())if(donor(port))return port.node();
            return null;
        }
        for(var port:ports.values())if(port.role==role && connected(port)) {
            var audit=DownstreamPolicy.audit(port.node().getGrid());
            if(audit.supported() && audit.anchor().host()==host)return port.node();
        }
        return null;
    }
    public Optional<IManagedGridNode> managed(NodeRole role) {
        var node=view(role);
        for(var port:ports.values())if(node!=null && port.node()==node)return Optional.of(port.managed);
        return Optional.empty();
    }
    public boolean physicallyConnected(NodeRole role) {
        for(var port:ports.values())if(port.role==role && connected(port))return true;
        return false;
    }
    public boolean active(){for(var port:ports.values())if(donor(port))return true;return false;}
    public List<IGrid> donorGrids() {
        var result=new ArrayList<IGrid>();
        for(var port:ports.values())if(donor(port) && !result.contains(port.node().getGrid()))result.add(port.node().getGrid());
        return List.copyOf(result);
    }
    public List<IGrid> secondaryGrids() {
        var result=new ArrayList<IGrid>();
        for(var port:ports.values())if(port.role==NodeRole.SECONDARY && connected(port)) {
            var grid=port.node().getGrid();var audit=DownstreamPolicy.audit(grid);
            if(audit.supported() && audit.anchor().host()==host && !result.contains(grid))result.add(grid);
        }
        return List.copyOf(result);
    }
    /** Raw secondary views let the host fail closed during an external splice/conflict. */
    public List<IGrid> attachedSecondaryGrids() {
        var result=new ArrayList<IGrid>();
        for(var port:ports.values())if(port.role==NodeRole.SECONDARY && connected(port) && !result.contains(port.node().getGrid()))
            result.add(port.node().getGrid());
        return List.copyOf(result);
    }
    public void tick() {
        firstTick();updateShorts();long now=host.getLevel().getGameTime();
        for(var port:ports.values()) {
            if(port.managed==null) {
                if(port.recreateAt!=Long.MAX_VALUE && now>=port.recreateAt)create(port);
                continue;
            }
            if(port.withdrawn) {rebuild(port,now);continue;}
            if(!connected(port)) {port.candidate=Long.MIN_VALUE;port.since=Long.MIN_VALUE;continue;}
            var audit=DownstreamPolicy.audit(port.node().getGrid());
            NodeRole desired=audit.supported()&&audit.anchor().host()==host?NodeRole.SECONDARY:NodeRole.PRIMARY;
            // Limits/identity failures never grant free membership or a counted donor proof.
            if(desired==port.role) {port.candidate=Long.MIN_VALUE;port.since=Long.MIN_VALUE;continue;}
            if(port.role==NodeRole.SECONDARY) {
                port.pending=NodeRole.PRIMARY;withdraw(port);rebuild(port,now);continue;
            }
            long candidate=audit.revision();
            if(port.candidate!=candidate || port.since==Long.MIN_VALUE) {port.candidate=candidate;port.since=now;}
            if(now-port.since>=ExecutionLimits.MODE_STABLE_TICKS) {
                port.pending=desired;withdraw(port);rebuild(port,now);
            }
        }
    }
    private void withdraw(Port port) {
        port.withdrawn=true;changed(true);port.managed.setExposedOnSides(Set.of());
    }
    private void rebuild(Port port,long now) {
        if(port.pending==null || !InterfaceConnectionMode.rebuildDue(port.lastRebuild,now,ExecutionLimits.MODE_REBUILD_INTERVAL)
            || !rebuildBudget.getAsBoolean())return;
        port.managed.saveToNBT(port.saved);var old=port.managed;port.managed=null;old.destroy();
        port.role=port.pending;port.pending=null;port.lastRebuild=now;
        port.candidate=Long.MIN_VALUE;port.since=Long.MIN_VALUE;port.recreateAt=now+1;changed(true);
    }
    public void destroy() {
        generation++;scheduled=false;
        for(var port:ports.values()) {
            if(port.managed!=null){port.managed.saveToNBT(port.saved);var old=port.managed;port.managed=null;old.destroy();}
            port.pending=null;port.withdrawn=false;port.recreateAt=Long.MAX_VALUE;port.since=Long.MIN_VALUE;
            port.observedGrid=null;port.lastObservation=Long.MIN_VALUE;
        }
        changed(true);
    }
    public void save(CompoundTag tag) {
        var faces=new CompoundTag();
        for(var port:ports.values()) {
            if(port.managed!=null)port.managed.saveToNBT(port.saved);
            faces.put(port.face.getSerializedName(),port.saved.copy());
        }
        tag.putInt("facesVersion",1);tag.put("faceNodes",faces);tag.putLong("faceShortPairs",shortPairs);
    }
    public void load(CompoundTag tag) {
        destroy();shortPairs=tag.getLong("faceShortPairs");var faces=tag.getCompound("faceNodes");
        for(var port:ports.values()) {
            port.saved=faces.getCompound(port.face.getSerializedName()).copy();
            // Reload starts counted; persisted role never grants a channel exemption.
            port.role=NodeRole.PRIMARY;port.lastRebuild=Long.MIN_VALUE;
        }
    }
}
