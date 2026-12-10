package cn.blockforge.zhizi.part;

import appeng.api.networking.*;
import appeng.api.parts.*;
import appeng.api.util.AECableType;
import cn.blockforge.zhizi.ae.NodeRole;
import cn.blockforge.zhizi.blockentity.*;
import cn.blockforge.zhizi.membership.MembershipRuntime;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

/** An internal cable node whose mounted face alone addresses the neighboring machine. */
@EventBusSubscriber(modid="zhizi")
public final class LogicInterfacePart implements IPart, LogicEndpoint {
    private static final Map<ServerLevel,Set<LogicInterfacePart>> LOADED=new WeakHashMap<>();
    private static final Map<ServerLevel,List<LogicInterfacePart>> DEPARTED=new WeakHashMap<>();
    private static final IGridNodeListener<LogicInterfacePart> LISTENER=new IGridNodeListener<>() {
        @Override public void onSaveChanges(LogicInterfacePart part,IGridNode node) { part.setChanged(); }
        @Override public void onGridChanged(LogicInterfacePart part,IGridNode node) { part.invalidate(true); }
        @Override public void onInWorldConnectionChanged(LogicInterfacePart part,IGridNode node) { part.invalidate(true); }
        @Override public void onStateChanged(LogicInterfacePart part,IGridNode node,State state) { part.invalidate(state==State.GRID_BOOT); }
    };
    private final LogicEndpointState logic=new LogicEndpointState(this);
    private final UUID registration=UUID.randomUUID();
    private final LogicInterfacePartItem item;
    private UUID instance=UUID.randomUUID(), owner;
    private long serviced=Long.MIN_VALUE;
    private IManagedGridNode managed;
    private IPartHost host;
    private BlockEntity entity;
    private Direction side;
    private boolean added;
    private int generation;
    private boolean lit;
    private long darkSince = Long.MIN_VALUE;

    private void updateLight(long tick) {
        boolean next = cn.blockforge.zhizi.visual.DeviceChannelVisual.lit(getGridNode());
        if (next || !lit) darkSince = Long.MIN_VALUE;
        if (next == lit) return;
        if (!next) {
            if (darkSince == Long.MIN_VALUE) darkSince = tick;
            if (tick - darkSince < 15) return;
        }
        lit = next;
        host.markForUpdate();
    }

    public LogicInterfacePart(LogicInterfacePartItem item) { this.item=item;managed=newNode(); }
    private IManagedGridNode newNode() {
        var result=GridHelper.createManagedNode(this,LISTENER).setInWorldNode(false).setTagName("primaryNode")
                .setIdlePowerUsage(LogicInterfaceBlockEntity.IDLE_AE_PER_TICK).setVisualRepresentation(item);
        return result;
    }
    @Override public IPartItem<?> getPartItem() { return item; }
    @Override public void setPartHostInfo(Direction side,IPartHost host,BlockEntity entity) {
        this.side=Objects.requireNonNull(side);this.host=host;this.entity=entity;
    }
    @Override public void onPlacement(Player player) { owner=player.getUUID();managed.setOwningPlayer(player);setChanged(); }
    @Override public UUID instanceId() { return instance; }
    @Override public Optional<UUID> ownerId() { return Optional.ofNullable(owner); }
    @Override public Direction mountSide() { return side; }
    @Override public Direction targetFace() { return side.getOpposite(); }
    @Override public Direction port(NodeRole role) { return side.getOpposite(); }
    @Override public BlockPos getBlockPos() { return entity.getBlockPos(); }
    @Override public Level getLevel() { return entity==null?null:entity.getLevel(); }
    @Override public boolean isRemoved() {
        return !added || entity==null || entity.isRemoved() || host.getPart(side)!=this
                || getLevel()==null || !getLevel().isLoaded(getBlockPos()) || getLevel().getBlockEntity(getBlockPos())!=entity;
    }
    @Override public void setChanged() { if(host!=null)host.markForSave(); }
    @Override public LogicEndpointState logic() { return logic; }
    @Override public IGridNode getGridNode() { return managed.getNode(); }
    @Override public IGridNode node(NodeRole role) { return role==NodeRole.PRIMARY?getGridNode():null; }
    @Override public Optional<IGrid> currentGrid(NodeRole role) { return Optional.ofNullable(node(role)).map(IGridNode::getGrid); }
    @Override public boolean physicallyConnected(NodeRole role) {
        var n=node(role);var cable=host==null?null:host.getPart(null);var center=cable==null?null:cable.getGridNode();
        return !isRemoved() && n!=null && center!=null && n.getGrid()==center.getGrid()
                && n.getConnections().stream().anyMatch(edge->edge.getOtherSide(n)==center);
    }
    @Override public boolean nodeActive(NodeRole role) {
        return physicallyConnected(role) && node(role).isActive() && MembershipRuntime.certified(this);
    }
    @Override public boolean serviceTickCurrent() { return getLevel()!=null && serviced==getLevel().getGameTime(); }
    @Override public boolean signalServiceRecent() {
        return getLevel()!=null && serviced!=Long.MIN_VALUE &&
                (serviced==getLevel().getGameTime() || serviced==getLevel().getGameTime()-1);
    }
    private void invalidate(boolean topology) { serviced=Long.MIN_VALUE;logic.invalidate(topology); }
    @Override public void claimChanged() { invalidate(false); }
    @Override public boolean takeEndpointRebuildBudget() { return ZhiziDeviceBlockEntity.takeRebuildBudget((ServerLevel)getLevel()); }
    private void resetNode() {
        generation++;
        var saved=new CompoundTag();cn.blockforge.zhizi.persistence.CompoundTags.saveNode(managed, saved);managed.destroy();
        managed=newNode();cn.blockforge.zhizi.persistence.CompoundTags.loadNode(managed, saved);invalidate(true);
    }
    @Override public void withdrawEndpointNode() { resetNode(); }
    @Override public void rebuildEndpointNode() { resetNode();scheduleCreate(); }
    private void scheduleCreate() {
        int ticket=++generation;
        GridHelper.onFirstTick(entity,be->{
            if(generation!=ticket || isRemoved())return;
            managed.create(getLevel(),getBlockPos());
            var cable=host.getPart(null);var center=cable==null?null:cable.getGridNode();var n=getGridNode();
            if(center!=null && n!=null && n.getConnections().stream().noneMatch(edge->edge.getOtherSide(n)==center))
                GridHelper.createConnection(n,center);
            setChanged();
        });
    }
    @Override public void addToWorld() {
        if(added || !(getLevel() instanceof ServerLevel level))return;
        added=true;LOADED.computeIfAbsent(level,k->new LinkedHashSet<>()).add(this);
        ZhiziDeviceBlockEntity.registerPartService(level,registration);scheduleCreate();
    }
    @Override public void removeFromWorld() {
        if(!added || !(getLevel() instanceof ServerLevel level))return;
        MembershipRuntime.unloaded(this);added=false;
        var parts=LOADED.get(level);if(parts!=null){parts.remove(this);if(parts.isEmpty())LOADED.remove(level);}
        DEPARTED.computeIfAbsent(level,k->new ArrayList<>()).add(this);
        ZhiziDeviceBlockEntity.unregisterPartService(level,registration);resetNode();
    }
    @SubscribeEvent
    public static void serverStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        LOADED.keySet().removeIf(level->level.getServer()==event.getServer());
        DEPARTED.keySet().removeIf(level->level.getServer()==event.getServer());
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public static void tick(LevelTickEvent.Post event) {
        if(!(event.getLevel() instanceof ServerLevel level))return;
        var departed=DEPARTED.remove(level);
        if(departed!=null)for(var old:departed) {
            // An absent BE can be an unloading cable bus. Require a loaded chunk with either a
            // different block or a live cable container proving that this particular slot changed.
            var pos=old.getBlockPos();
            var chunk=level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4);
            if(chunk==null)continue;
            if(chunk.getBlockState(pos).getBlock()==old.entity.getBlockState().getBlock()) {
                var be=chunk.getBlockEntity(pos);
                if(!(be instanceof IPartHost h) || be.isRemoved())continue;
                if(!h.isInWorld()) {
                    // AE may bring a newly placed host online later in this same tick.
                    if(be!=old.entity)DEPARTED.computeIfAbsent(level,key->new ArrayList<>()).add(old);
                    continue;
                }
                if(h.getPart(old.side) instanceof LogicInterfacePart current && current.instanceId().equals(old.instanceId()))continue;
            }
            MembershipRuntime.removed(old);
        }
        var parts=LOADED.get(level);if(parts==null)return;
        for(var part:List.copyOf(parts)){
            if(part.isRemoved())continue;
            if(!ZhiziDeviceBlockEntity.admitPartService(level,part.registration) || !MembershipRuntime.register(part)) {
                part.serviced=Long.MIN_VALUE;part.logic.onServiceBudgetExceeded();continue;
            }
            part.serviced=level.getGameTime();part.logic.tickDevice();part.updateLight(level.getGameTime());
        }
    }
    @Override public void writeToNBT(net.minecraft.world.level.storage.ValueOutput output) {
        var tag = new CompoundTag();
        tag.store("instanceId", net.minecraft.core.UUIDUtil.CODEC, instance);if(owner!=null)tag.store("ownerId", net.minecraft.core.UUIDUtil.CODEC, owner);
        cn.blockforge.zhizi.persistence.CompoundTags.saveNode(managed, tag);logic.save(tag);
        cn.blockforge.zhizi.persistence.CompoundTags.writeFields(output, tag);
    }
    @Override public void readFromNBT(net.minecraft.world.level.storage.ValueInput input) {
        var tag = cn.blockforge.zhizi.persistence.CompoundTags.readFields(input);
        if(tag.read("instanceId", net.minecraft.core.UUIDUtil.CODEC).isPresent())instance=tag.read("instanceId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        owner=tag.read("ownerId", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("ownerId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;
        logic.load(tag);cn.blockforge.zhizi.persistence.CompoundTags.loadNode(managed, tag);
    }
    @Override public void writeToStream(RegistryFriendlyByteBuf data) { data.writeUUID(instance); data.writeBoolean(lit); }
    @Override public boolean readFromStream(RegistryFriendlyByteBuf data) {
        var next=data.readUUID();var light=data.readBoolean();boolean changed=!next.equals(instance)||light!=lit;instance=next;lit=light;return changed;
    }
    @Override public boolean canConnectRedstone() { return true; }
    @Override public int isProvidingStrongPower() { return runtimeSignal(); }
    @Override public int isProvidingWeakPower() { return runtimeSignal(); }
    @Override public void getBoxes(IPartCollisionHelper boxes) {
        boxes.addBox(2,2,14,14,14,16);boxes.addBox(5,5,12,11,11,14);
    }
    @Override public float getCableConnectionLength(AECableType cable) { return 4; }
    @Override public void collectModelData(net.neoforged.neoforge.model.data.ModelData.Builder builder) {
        var state = lit;
        builder.with(appeng.parts.automation.PartModelData.STATUS_INDICATOR,
            state ? appeng.parts.automation.PartModelData.StatusIndicatorState.ACTIVE
                : appeng.parts.automation.PartModelData.StatusIndicatorState.UNPOWERED);
    }
}
