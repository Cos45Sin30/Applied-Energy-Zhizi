package cn.blockforge.zhizi.blockentity;

import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.*;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.block.ZhiziDeviceBlock;
import cn.blockforge.zhizi.config.ExecutionLimits;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/** Server-thread node lifecycle. Identity survives unload; current proof never does. */
public abstract class ZhiziDeviceBlockEntity extends BlockEntity implements cn.blockforge.zhizi.membership.WorldDevice, IInWorldGridNodeHost, AeNodeLifecycle {
    protected UUID instanceId = UUID.randomUUID();
    protected UUID ownerId;
    private final EnumMap<NodeRole,IManagedGridNode> nodes = new EnumMap<>(NodeRole.class);
    private final EnumMap<NodeRole,Long> epochs = new EnumMap<>(NodeRole.class);
    private CompoundTag nodeData = new CompoundTag();
    private boolean scheduled;
    private int generation;
    protected long lastServiceTick = Long.MIN_VALUE;
    private static final Map<ServerLevel,TickBudget> BUDGETS = new WeakHashMap<>();
    // Physical loaded object registration, deliberately not the persistent/copyable instanceId.
    private final UUID stateServiceRegistration=UUID.randomUUID();
    private ServerLevel stateServiceLevel;
    private static final class TickBudget {
        long tick=Long.MIN_VALUE;int rebuilds;
        final cn.blockforge.zhizi.runtime.FairStateServiceQueue devices=
            new cn.blockforge.zhizi.runtime.FairStateServiceQueue(ExecutionLimits.WORLD_DEVICE_STATES_PER_TICK);
    }

    protected ZhiziDeviceBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) { super(type,pos,state); }
    public final UUID instanceId() { return instanceId; }
    public final Optional<UUID> ownerId() { return Optional.ofNullable(ownerId); }
    public final boolean serviceTickCurrent() {return level!=null && lastServiceTick==level.getGameTime();}
    /** Committed outputs are readable until this tick's service decision or any explicit invalidation. */
    public final boolean signalServiceRecent() {
        return level!=null && lastServiceTick!=Long.MIN_VALUE &&
                (lastServiceTick==level.getGameTime() || lastServiceTick==level.getGameTime()-1);
    }
    public long epoch(NodeRole role) { return epochs.getOrDefault(role,0L); }
    public Optional<IManagedGridNode> managedNode(NodeRole role) { return Optional.ofNullable(nodes.get(role)); }
    public IGridNode node(NodeRole role) {
        var managed = nodes.get(role); return managed == null ? null : managed.getNode();
    }
    public Optional<IGrid> currentGrid(NodeRole role) {
        var n = node(role); return n == null ? Optional.empty() : Optional.of(n.getGrid());
    }
    protected Set<NodeRole> roles() { return Set.of(NodeRole.PRIMARY); }
    protected abstract double idleUsage(NodeRole role);
    protected boolean requiresChannel(NodeRole role) { return role == NodeRole.PRIMARY; }
    protected Object nodeOwner(NodeRole role) { return this; }
    public Direction port(NodeRole role) { return getBlockState().getValue(ZhiziDeviceBlock.FACING).getOpposite(); }
    protected Set<Direction> exposedSides(NodeRole role) { return Set.of(port(role)); }
    @Override public IGridNode getGridNode(Direction side) {
        if (side == null || isRemoved()) return null;
        for (NodeRole role : roles()) if (exposedSides(role).contains(side)) return node(role);
        return null;
    }
    public boolean physicallyConnected(NodeRole role) {
        var n=node(role); return n!=null && n.getInWorldConnections().keySet().stream().anyMatch(exposedSides(role)::contains);
    }
    public final boolean nodeActive(NodeRole role) {
        var n=node(role); return n!=null && n.isActive() && physicallyConnected(role)
            && cn.blockforge.zhizi.membership.MembershipRuntime.certified(this);
    }
    public final void placedBy(Player player) {
        if (ownerId != null) return;
        ownerId=player.getUUID();
        for (var node:nodes.values()) node.setOwningPlayer(player);
        setChanged();
    }
    public boolean canRotate(Player player) { return ownerId != null && ownerId.equals(player.getUUID()); }
    public final void orientationChanged() {
        for (NodeRole role:roles()) {
            invalidate(role,true);
            var managed=nodes.get(role);
            if (managed!=null) managed.setExposedOnSides(Set.of());
        }
        for (NodeRole role:roles()) {
            var managed=nodes.get(role);
            if (managed!=null) managed.setExposedOnSides(exposedSides(role));
        }
        setChanged();
    }
    private <T> IManagedGridNode createManaged(T owner, NodeRole role) {
        var result=GridHelper.createManagedNode(owner,new IGridNodeListener<T>() {
            @Override public void onSaveChanges(T owner,IGridNode node) { setChanged(); }
            @Override public void onGridChanged(T owner,IGridNode node) { invalidate(role,true); }
            @Override public void onInWorldConnectionChanged(T owner,IGridNode node) { invalidate(role,true); }
            @Override public void onStateChanged(T owner,IGridNode node,State state) {
                invalidate(role,state==State.GRID_BOOT);
            }
        }).setTagName(role==NodeRole.PRIMARY ? "primaryNode":"secondaryNode")
          .setInWorldNode(true).setExposedOnSides(exposedSides(role)).setIdlePowerUsage(idleUsage(role));
        if (requiresChannel(role)) result.setFlags(GridFlags.REQUIRE_CHANNEL); else result.setFlags();
        if (ownerId!=null && level instanceof ServerLevel server)
            result.setOwningPlayerId(IPlayerRegistry.getMapping(server).getPlayerId(ownerId));
        cn.blockforge.zhizi.persistence.CompoundTags.loadNode(result, nodeData);
        return result;
    }
    protected final void invalidate(NodeRole role,boolean topology) {
        epochs.put(role,epoch(role)+1);
        lastServiceTick=Long.MIN_VALUE;
        onNetworkInvalidated(role,topology);
    }
    protected void onNetworkInvalidated(NodeRole role,boolean topology) { }
    private void registerStateService() {
        if(!(level instanceof ServerLevel server)||isRemoved())return;
        if(stateServiceLevel!=server){unregisterStateService();stateServiceLevel=server;}
        BUDGETS.computeIfAbsent(server,k->new TickBudget()).devices.register(stateServiceRegistration);
    }
    private void unregisterStateService() {
        if(stateServiceLevel!=null){var b=BUDGETS.get(stateServiceLevel);if(b!=null)b.devices.unregister(stateServiceRegistration);stateServiceLevel=null;}
    }
    @Override public void onLoad() { super.onLoad();registerStateService();scheduleCreate(); }
    @Override public void clearRemoved() { super.clearRemoved();registerStateService();scheduleCreate(); }
    @Override public final void scheduleCreate() {
        if (scheduled || level==null || level.isClientSide() || isRemoved()) return;
        scheduled=true;
        int token=generation;
        GridHelper.onFirstTick(this, be -> {
            if (token!=generation || be.isRemoved() || be.level==null || be.level.isClientSide()) return;
            scheduled=false;
            for (NodeRole role:roles()) {
                if (!nodes.containsKey(role)) {
                    var managed=createManaged(nodeOwner(role),role);
                    nodes.put(role,managed);
                    managed.create(level,worldPosition);
                }
            }
        });
    }
    /** Save before destroy, then create a fresh managed node on a subsequent safe tick. */
    protected final void rebuildNode(NodeRole role) {
        invalidate(role,true);
        var old=nodes.remove(role);
        if (old!=null) { cn.blockforge.zhizi.persistence.CompoundTags.saveNode(old, nodeData); old.destroy(); }
        scheduleCreate(); setChanged();
    }
    protected final void withdrawPort(NodeRole role) {
        invalidate(role,true);
        var managed=nodes.get(role);
        if (managed!=null) managed.setExposedOnSides(Set.of());
    }
    @Override public void destroy() {
        generation++; scheduled=false;
        for (NodeRole role:roles()) {
            invalidate(role,true);
            var old=nodes.remove(role);
            if (old!=null) { cn.blockforge.zhizi.persistence.CompoundTags.saveNode(old, nodeData); old.destroy(); }
        }
    }
    @Override public void setRemoved() {
        cn.blockforge.zhizi.membership.MembershipRuntime.unloaded(this);
        unregisterStateService();
        destroy(); super.setRemoved();
    }
    @Override public void onChunkUnloaded() {
        cn.blockforge.zhizi.membership.MembershipRuntime.unloaded(this);
        unregisterStateService();
        destroy(); super.onChunkUnloaded();
    }
    public static void registerPartService(ServerLevel level,UUID registration) {
        BUDGETS.computeIfAbsent(level,k->new TickBudget()).devices.register(registration);
    }
    public static void unregisterPartService(ServerLevel level,UUID registration) {
        var b=BUDGETS.get(level);if(b!=null)b.devices.unregister(registration);
    }
    public static boolean admitPartService(ServerLevel level,UUID registration) {
        return budget(level).devices.admit(registration,level.getGameTime());
    }
    private static TickBudget budget(ServerLevel server) {
        var b=BUDGETS.computeIfAbsent(server,k->new TickBudget());
        if (b.tick!=server.getGameTime()) { b.tick=server.getGameTime();b.rebuilds=0; }
        return b;
    }
    protected final boolean takeRebuildBudget() { return takeRebuildBudget((ServerLevel)level); }
    public static boolean takeRebuildBudget(ServerLevel level) { var b=budget(level); if(b.rebuilds>=ExecutionLimits.WORLD_MODE_REBUILDS_PER_TICK)return false; b.rebuilds++;return true; }
    public final void serverTick() {
        if (isRemoved() || !(level instanceof ServerLevel)) return;
        if (nodes.size()!=roles().size()) scheduleCreate();
        registerStateService();var b=budget((ServerLevel)level);
        if (!b.devices.admit(stateServiceRegistration,level.getGameTime())) { lastServiceTick=Long.MIN_VALUE;onServiceBudgetExceeded();return; }
        lastServiceTick=level.getGameTime();
        if(!cn.blockforge.zhizi.membership.MembershipRuntime.register(this)) {
            lastServiceTick=Long.MIN_VALUE;onServiceBudgetExceeded();return;
        }
        tickDevice();
        cn.blockforge.zhizi.visual.DeviceChannelVisual.sync(this,cn.blockforge.zhizi.visual.DeviceChannelVisual.connected(this));
    }
    protected void tickDevice() { }
    protected void onServiceBudgetExceeded() { }
    @Override protected void saveAdditional(net.minecraft.world.level.storage.ValueOutput output) {
        super.saveAdditional(output);
        var tag = new CompoundTag();
        saveFields(tag, level.registryAccess());
        cn.blockforge.zhizi.persistence.CompoundTags.writeFields(output, tag);
    }

    protected void saveFields(CompoundTag tag, HolderLookup.Provider registries) {
        tag.store("instanceId", net.minecraft.core.UUIDUtil.CODEC, instanceId);
        if(ownerId!=null)tag.store("ownerId", net.minecraft.core.UUIDUtil.CODEC, ownerId);
        for(var managed:nodes.values()) cn.blockforge.zhizi.persistence.CompoundTags.saveNode(managed, nodeData);
        tag.put("aeNodes",nodeData.copy());
    }
    @Override protected void loadAdditional(net.minecraft.world.level.storage.ValueInput input) {
        super.loadAdditional(input);
        loadFields(cn.blockforge.zhizi.persistence.CompoundTags.readFields(input), input.lookup());
    }

    protected void loadFields(CompoundTag tag, HolderLookup.Provider registries) {
        if(!nodes.isEmpty()) destroy();
        if(tag.read("instanceId", net.minecraft.core.UUIDUtil.CODEC).isPresent())instanceId=tag.read("instanceId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        ownerId=tag.read("ownerId", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("ownerId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;
        nodeData=tag.getCompoundOrEmpty("aeNodes").copy();
        lastServiceTick=Long.MIN_VALUE;
    }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof ServerLevel server) {
            if (this instanceof DispatcherBlockEntity dispatcher) {
                var token = dispatcher.prepareRecoveryDrop();
                if (!token.isEmpty()) Block.popResource(server, pos, token);
                dispatcher.sealPowerLedger();
                net.minecraft.world.Containers.dropContents(server, pos, dispatcher.dispatchCards());
                net.minecraft.world.Containers.dropContents(server, pos, dispatcher.breakUpgradeInventory());
            }
            cn.blockforge.zhizi.membership.MembershipRuntime.removed(this);
        }
        super.preRemoveSideEffects(pos, state);
    }
}
