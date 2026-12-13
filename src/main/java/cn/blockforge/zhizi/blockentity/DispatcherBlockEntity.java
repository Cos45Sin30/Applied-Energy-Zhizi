package cn.blockforge.zhizi.blockentity;

import appeng.api.networking.IGrid;
import appeng.api.networking.IGridNode;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.block.ZhiziDeviceBlock;
import cn.blockforge.zhizi.config.ExecutionLimits;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import static cn.blockforge.zhizi.ae.NetworkGateSnapshot.Fault;

/** Sole action host. Its PRIMARY and SECONDARY never receive an internal AE connection. */
public final class DispatcherBlockEntity extends ZhiziDeviceBlockEntity implements AeDispatcherAccess {
    public static final double IDLE_AE_PER_TICK=2.0;
    private UUID dispatcherId=UUID.randomUUID(),subnetId=UUID.randomUUID(),ledgerId,resourceLedgerId;
    private long candidateSignature=Long.MIN_VALUE,candidateSince=Long.MIN_VALUE,certifiedSignature=Long.MIN_VALUE;
    private boolean certified;
    private long physicalRevision;
    private cn.blockforge.zhizi.logic.ProgramRepository programRepository;
    private cn.blockforge.zhizi.runtime.DispatcherRuntime runtime;
    private boolean registryCodecBound;
    private final cn.blockforge.zhizi.visual.NetworkVisualState visual=new cn.blockforge.zhizi.visual.NetworkVisualState();
    public cn.blockforge.zhizi.visual.NetworkVisualState visual(){return visual;}
    private void updateVisual(){
        var n=node(NodeRole.PRIMARY);int mode=0;
        if(n==null)for(var face:Direction.values()) {
            var candidate=faceNode(face);
            if(candidate!=null && candidate.hasFlag(appeng.api.networking.GridFlags.REQUIRE_CHANNEL)
                && candidate.getInWorldConnections().containsKey(face)){n=candidate;break;}
        }
        if (n != null) mode = cn.blockforge.zhizi.visual.DeviceChannelVisual.lit(n) ? 4 : 1;
        if(visual.update(mode,level.getGameTime()))level.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
    }
    @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries){
        var tag=new CompoundTag();tag.putLong("visualRevision",visual.revision());tag.putInt("visualMode",visual.mode());
        tag.putLong("visualTime",visual.started());tag.putDouble("visualFrom",visual.from());tag.putDouble("visualTo",visual.to());return tag;
    }
    @Override public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket(){
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }
    @Override public void handleUpdateTag(net.minecraft.world.level.storage.ValueInput input){
        var tag = cn.blockforge.zhizi.persistence.CompoundTags.readFields(input);
        if(tag.contains("visualRevision"))visual.accept(tag.getLongOr("visualRevision", 0L),tag.getIntOr("visualMode", 0),tag.getLongOr("visualTime", 0L),tag.getDoubleOr("visualFrom", 0.0),tag.getDoubleOr("visualTo", 0.0));
    }
    @Override public void onDataPacket(net.minecraft.network.Connection connection, net.minecraft.world.level.storage.ValueInput input){
        handleUpdateTag(input);
    }
    public DispatcherBlockEntity(BlockPos pos,BlockState state) { super(ZhiziRegistries.DISPATCHER_BE.get(),pos,state); }
    private boolean pendingProgramSave;
    private boolean legacyProgramming;
    private cn.blockforge.zhizi.logic.ProgramValidator.CompiledPlan cachedSource, cachedCardPlan;
    private java.util.Map<UUID, cn.blockforge.zhizi.item.DispatchCardItem.Content> cachedCards;
    private final net.minecraft.world.SimpleContainer dispatchCards = new net.minecraft.world.SimpleContainer(16) {
        @Override public void setChanged() {
            super.setChanged();
            cachedCards = null;
            cachedSource = null;
            programPublished();
        }
    };
    private cn.blockforge.zhizi.logic.DispatchWorkspace.Placement breakUpgradeCell;
    private UUID breakUpgradeOwner;
    private final net.minecraft.world.SimpleContainer breakUpgrades = new net.minecraft.world.SimpleContainer(3) {
        @Override public void setChanged() {
            super.setChanged();
            DispatcherBlockEntity.this.setChanged();
        }
    };
    public void releaseBreakUpgrades(net.minecraft.server.level.ServerPlayer player, int channel) {
        if (breakUpgradeCell != null && breakUpgradeCell.channel() == channel) selectBreakUpgradeCell(player, null);
    }
    public net.minecraft.world.Container breakUpgradeInventory() { return breakUpgrades; }
    public java.util.List<net.minecraft.world.item.ItemStack> breakUpgradeItems(cn.blockforge.zhizi.logic.DispatchWorkspace.Placement cell) {
        if (!java.util.Objects.equals(cell, breakUpgradeCell)) return java.util.List.of();
        return java.util.stream.IntStream.range(0, 3).mapToObj(breakUpgrades::getItem).toList();
    }
    public boolean ownsBreakUpgrades(UUID actor) {
        return breakUpgrades.isEmpty() || actor.equals(breakUpgradeOwner);
    }
    public boolean hasBreakUpgrades(int channel) {
        return breakUpgradeCell != null && breakUpgradeCell.channel() == channel && !breakUpgrades.isEmpty();
    }
    public boolean isBreakUpgradeCell(cn.blockforge.zhizi.logic.DispatchWorkspace.Placement cell) {
        return cell != null && cell.equals(breakUpgradeCell);
    }
    public net.minecraft.world.Container breakUpgrades(UUID actor, cn.blockforge.zhizi.logic.DispatchWorkspace.Placement cell) {
        return isBreakUpgradeCell(cell) && actor.equals(breakUpgradeOwner) ? breakUpgrades : null;
    }
    public boolean selectBreakUpgradeCell(net.minecraft.server.level.ServerPlayer player, cn.blockforge.zhizi.logic.DispatchWorkspace.Placement cell) {
        var actor = player.getUUID();
        if (!ownsBreakUpgrades(actor)) return false;
        if (java.util.Objects.equals(cell, breakUpgradeCell) && actor.equals(breakUpgradeOwner)) return true;
        for (int slot = 0; slot < 3; slot++) {
            var returned = breakUpgrades.removeItemNoUpdate(slot);
            if (!returned.isEmpty() && !player.getInventory().add(returned)) {
                net.minecraft.world.Containers.dropItemStack(player.level(), player.getX(), player.getY(), player.getZ(), returned);
            }
        }
        breakUpgradeCell = cell;
        breakUpgradeOwner = cell == null ? null : actor;
        setChanged();
        return true;
    }

    public net.minecraft.world.Container dispatchCards() { return dispatchCards; }
    private final java.util.Set<String> sfmLabels = new java.util.TreeSet<>();

    public static final int MAX_SFM_POSITIONS = 4096;
    private java.util.Map<String, java.util.Set<Long>> sfmPositions = java.util.Map.of();
    private UUID sfmRefreshActor;
    private long sfmRefreshAt;
    private long sfmRefreshUntil;

    public void setSfmPositions(java.util.Map<String, java.util.Set<Long>> positions) {
        sfmPositions = java.util.Map.copyOf(positions);
        rememberSfmLabels(positions.keySet());
        setChanged();
    }

    public void scheduleSfmRefresh(UUID actor) {
        if (actor == null || sfmDraftScript.isEmpty() || !(level instanceof ServerLevel server)) return;
        long now = server.getGameTime();
        sfmRefreshActor = actor;
        sfmRefreshAt = now + 1;
        sfmRefreshUntil = now + 100;
        cn.blockforge.zhizi.management.ManagementRequests.queueSfmRefresh(server, this);
    }

    public boolean refreshSfmAfterLabelChange(ServerLevel server) {
        long now = server.getGameTime();
        if (sfmRefreshActor == null || server != level || sfmDraftScript.isEmpty() || now > sfmRefreshUntil) {
            sfmRefreshActor = null;
            return false;
        }
        if (now >= sfmRefreshAt && primaryActive()) {
            sfmRefreshAt = now + 20;
            cn.blockforge.zhizi.management.SfmDispatch.refreshStagedRoutes(server, this, sfmRefreshActor);
        }
        return true;
    }

    public void importSfmPositions(UUID actor, java.util.Map<String, java.util.Set<Long>> positions) {
        setSfmPositions(positions);
        scheduleSfmRefresh(actor);
    }

    public java.util.List<BlockPos> primaryContactPositions() {
        var grid = primaryGrid().orElse(null);
        if (grid == null) return java.util.List.of();
        var positions = new java.util.ArrayList<BlockPos>();
        for (Direction side : Direction.values()) {
            var node = faceNode(side);
            var adjacent = getBlockPos().relative(side);
            if (node != null && ownsRoleNode(NodeRole.PRIMARY, node) && node.getGrid() == grid
                && node.getInWorldConnections().containsKey(side) && level != null && level.isLoaded(adjacent))
                positions.add(adjacent);
        }
        return java.util.List.copyOf(positions);
    }

    public java.util.Set<String> primarySfmLabels() {
        var labels = new java.util.TreeSet<String>();
        for (var pos : primaryContactPositions()) labels.addAll(sfmLabelsAt(pos));
        return labels;
    }

    public void syncSfmLabelsAt(BlockPos pos, java.util.Set<String> labels) {
        var current = sfmLabelsAt(pos);
        if (current.equals(labels)) return;
        var next = new java.util.HashMap<>(sfmPositions);
        long point = pos.asLong();
        for (String label : current) {
            if (labels.contains(label)) continue;
            var coordinates = new java.util.HashSet<>(next.get(label));
            coordinates.remove(point);
            if (coordinates.isEmpty()) next.remove(label);
            else next.put(label, java.util.Set.copyOf(coordinates));
        }
        for (String label : labels) {
            if (current.contains(label) || label.isBlank() || label.length() > 64
                || label.codePoints().anyMatch(Character::isISOControl)) continue;
            var coordinates = new java.util.HashSet<>(next.getOrDefault(label, java.util.Set.of()));
            coordinates.add(point);
            next.put(label, java.util.Set.copyOf(coordinates));
        }
        if (next.size() <= 128 && next.values().stream().mapToInt(java.util.Set::size).sum() <= MAX_SFM_POSITIONS)
            setSfmPositions(next);
    }

    public java.util.Set<String> sfmLabelsAt(BlockPos pos) {
        long key = pos.asLong();
        var labels = new java.util.TreeSet<String>();
        sfmPositions.forEach((label, positions) -> { if (positions.contains(key)) labels.add(label); });
        return labels;
    }

    private java.util.List<String> sfmDraftScript = java.util.List.of();
    private java.util.List<Integer> sfmDraftChannels = java.util.List.of();

    public java.util.List<String> sfmDraftScript() { return sfmDraftScript; }
    public java.util.List<Integer> sfmDraftChannels() { return sfmDraftChannels; }
    public void saveSfmDraft(java.util.List<String> source, java.util.List<Integer> channels) {
        sfmDraftScript = java.util.List.copyOf(source);
        sfmDraftChannels = java.util.List.copyOf(channels);
        rememberSfmChannels(channels);
        setChanged();
    }

    private final java.util.Set<Integer> sfmImportedChannels = new java.util.TreeSet<>();

    public java.util.Set<Integer> sfmImportedChannels() {
        return java.util.Set.copyOf(sfmImportedChannels);
    }

    public void rememberSfmChannels(java.util.Collection<Integer> channels) {
        boolean changed = false;
        for (int channel : channels) {
            if (channel >= 1 && channel <= cn.blockforge.zhizi.logic.DispatchWorkspace.CHANNEL_COUNT)
                changed |= sfmImportedChannels.add(channel);
        }
        if (changed) setChanged();
    }

    public void clearSfmData() {
        sfmLabels.clear();
        sfmPositions = java.util.Map.of();
        sfmDraftScript = java.util.List.of();
        sfmDraftChannels = java.util.List.of();
        sfmImportedChannels.clear();
        sfmRefreshActor = null;
        setChanged();
    }

    public boolean hasSfmLabel(String name) { return sfmLabels.contains(name); }

    public void forgetSfmDraftChannel(int channel) {
        boolean removed = sfmImportedChannels.remove(channel);
        if (sfmDraftChannels.contains(channel)) {
            sfmDraftChannels = sfmDraftChannels.stream().map(number -> number == channel ? 0 : number).toList();
            removed = true;
        }
        if (removed) setChanged();
    }
    public java.util.List<String> sfmLabels() { return java.util.List.copyOf(sfmLabels); }

    public void rememberSfmLabels(java.util.Collection<String> labels) {
        boolean changed = false;
        for (var label : labels) {
            if (sfmLabels.size() >= 128) break;
            if (!label.isBlank() && label.length() <= 64 && label.codePoints().noneMatch(Character::isISOControl))
                changed |= sfmLabels.add(label);
        }
        if (changed) setChanged();
    }

    public boolean legacyProgramming() { return legacyProgramming; }

    public java.util.Map<UUID, cn.blockforge.zhizi.item.DispatchCardItem.Content> cardContents() {
        if (cachedCards != null) return cachedCards;
        var cards = new java.util.HashMap<UUID, cn.blockforge.zhizi.item.DispatchCardItem.Content>();
        if (level != null) for (int slot = 0; slot < dispatchCards.getContainerSize(); slot++) {
            var card = cn.blockforge.zhizi.item.DispatchCardItem.read(dispatchCards.getItem(slot), level.registryAccess());
            if (card != null) cards.putIfAbsent(card.id(), card);
        }
        return cachedCards = java.util.Map.copyOf(cards);
    }
    public cn.blockforge.zhizi.logic.ProgramValidator.CompiledPlan runtimePlan() {
        var source = programs().compiled().orElse(null);
        if (source == null) return null;
        if (source == cachedSource) return cachedCardPlan;
        var program = source.source();
        boolean legacy = legacyProgramming;
        var cards = cardContents();
        boolean bound = program.workspace().ports().values().stream().anyMatch(port -> port.card() != null);
        cachedCardPlan = !legacy && !bound ? source
            : cn.blockforge.zhizi.logic.CardProgram.compile(program, dispatcherId, cards, legacy).orElse(null);
        cachedSource = source;
        return cachedCardPlan;
    }


    /** Only authoritative program store; panel never obtains a second repository/runtime. */
    public cn.blockforge.zhizi.logic.ProgramRepository programs() {
        if(programRepository==null)programRepository=new cn.blockforge.zhizi.logic.ProgramRepository(dispatcherId,
            new DispatcherProgramCodec(new cn.blockforge.zhizi.logic.JsonProgramCodec()),this::canEditProgram,this::programPublished);
        if(!registryCodecBound && level instanceof ServerLevel server) {
            if(!server.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");
            registryCodecBound=true;
            programRepository.useCodec(new DispatcherProgramCodec(new cn.blockforge.zhizi.logic.JsonProgramCodec(new cn.blockforge.zhizi.logic.AeKeyJsonCodec(server.registryAccess()))));
            if (pendingProgramSave) {
                pendingProgramSave = false;
                setChanged();
            }
        }
        return programRepository;
    }
    private boolean canEditProgram(UUID actor) {
        if(actor==null || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()
            || isRemoved() || !cn.blockforge.zhizi.membership.MembershipRuntime.certified(this))return false;
        var data=cn.blockforge.zhizi.membership.ZhiziMembershipSavedData.get(server);
        return data.writable() && data.access().allowed(actor,instanceId(),cn.blockforge.zhizi.management.AccessPolicy.Permission.EDIT);
    }
    private void programPublished() {
        if (level == null) pendingProgramSave = true;
        else setChanged();
        if (runtime != null) runtime.programChanged();
    }
    public boolean publishProgram(UUID actor,long expectedRevision,cn.blockforge.zhizi.logic.Program draft) {
        return programs().publish(actor,expectedRevision,draft);
    }
    public boolean deleteProgram(UUID actor,long expectedRevision) {
        var current=programs().compiled().map(plan->plan.source().programId()).orElseGet(UUID::randomUUID);
        return publishProgram(actor,expectedRevision,new cn.blockforge.zhizi.logic.Program(1,current,expectedRevision,false,java.util.List.of(),java.util.List.of()));
    }
    /** Includes current C1 service budget/identity; stale true output is never an authorization. */
    public boolean runtimeGate() {
        return serviceTickCurrent() && runtimePhysicalGate(networkGate());
    }
    boolean committedSignalGate(NetworkGateSnapshot current) {
        return signalServiceRecent() && runtimePhysicalGate(current);
    }
    private boolean runtimePhysicalGate(NetworkGateSnapshot current) {
        if(!(level instanceof ServerLevel) || isRemoved() || !primaryActive()
            || !physicallyConnected(NodeRole.PRIMARY) || node(NodeRole.PRIMARY)==null || !node(NodeRole.PRIMARY).hasGridBooted())return false;
        if(primaryGrid().orElse(null)==secondaryGrid().orElse(null))return false;
        var fault=current.fault();
        // Direct-counted machines remain legal without an unrelated connected secondary Grid.
        return fault==Fault.NONE || fault==Fault.DISCONNECTED;
    }
    public java.util.List<cn.blockforge.zhizi.transfer.TransferReceipt> recentReceipts() {
        return runtime==null?java.util.List.of():runtime.recentReceipts();
    }
    public java.util.Map<cn.blockforge.zhizi.logic.DispatchWorkspace.Placement, cn.blockforge.zhizi.runtime.DispatcherRuntime.TransferFailure>
            transferFailures() {
        return runtime == null ? java.util.Map.of() : runtime.transferFailures();
    }
    public java.util.List<cn.blockforge.zhizi.runtime.DispatcherRuntime.Diagnostic> runtimeDiagnostics() {
        if(PrimaryMeStoragePort.REJECTION_CODE.equals(programs().status()))return java.util.List.of(
            new cn.blockforge.zhizi.runtime.DispatcherRuntime.Diagnostic(level==null?0:level.getGameTime(),PrimaryMeStoragePort.REJECTION_CODE,null));
        return runtime==null?java.util.List.of():runtime.diagnostics();
    }
    public record ResourceDiagnostics(String status,java.util.List<cn.blockforge.zhizi.transfer.RecoveryLedger.Balance> pending,
                                      java.util.List<cn.blockforge.zhizi.transfer.RecoveryStore.Obligation> obligations) { }
    public ResourceDiagnostics resourceDiagnostics() {
        if(!(level instanceof ServerLevel server))return new ResourceDiagnostics("UNAVAILABLE",java.util.List.of(),java.util.List.of());
        var saved=cn.blockforge.zhizi.transfer.RecoverySavedData.get(server);
        if(!saved.writable())return new ResourceDiagnostics(saved.unavailableReason(),java.util.List.of(),java.util.List.of());
        if(resourceLedgerId==null)return new ResourceDiagnostics("NO_LEDGER",java.util.List.of(),java.util.List.of());
        if(!saved.core().matches(resourceLedgerId,dispatcherId,instanceId()))return new ResourceDiagnostics("LEDGER_BINDING_UNAVAILABLE",java.util.List.of(),java.util.List.of());
        return new ResourceDiagnostics(saved.core().faulted(resourceLedgerId)?"QUARANTINED":"AVAILABLE",saved.core().pending(resourceLedgerId),saved.core().obligations(resourceLedgerId));
    }
    private void closeRuntime() {if(runtime!=null){runtime.close();runtime=null;}}
    @Override public void setRemoved() {closeRuntime();super.setRemoved();}
    @Override public void onChunkUnloaded() {closeRuntime();super.onChunkUnloaded();}
    @Override protected void onServiceBudgetExceeded() {if(runtime!=null)runtime.suspend();}
    public UUID dispatcherId() { return dispatcherId; }
    public UUID subnetId() { return subnetId; }
    public Optional<UUID> powerLedgerId() { return Optional.ofNullable(ledgerId); }
    public Optional<UUID> resourceLedgerId() { return Optional.ofNullable(resourceLedgerId); }
    /** Resource-ledger reference only; runtime schedules actions and SavedData owns all balances. */
    public UUID ensureResourceLedger() {
        if(!(level instanceof ServerLevel server) || !server.getServer().isSameThread()
            || !cn.blockforge.zhizi.membership.MembershipRuntime.certified(this))throw new IllegalStateException("UNAVAILABLE_DISPATCHER");
        var store=cn.blockforge.zhizi.transfer.RecoverySavedData.get(server).core();
        if(resourceLedgerId==null) {resourceLedgerId=store.create(dispatcherId,instanceId(),ownerId().orElse(null));setChanged();}
        if(!store.matches(resourceLedgerId,dispatcherId,instanceId()))throw new IllegalStateException("RECOVERY_BINDING_MISMATCH");
        if(ledgerId!=null && !ledgerId.equals(store.powerLedger(resourceLedgerId)))store.attachPower(resourceLedgerId,ledgerId);
        return resourceLedgerId;
    }
    private final DispatcherFacePorts facePorts=new DispatcherFacePorts(this,this::takeRebuildBudget);
    @Override protected Set<NodeRole> roles() { return Set.of(); }
    @Override protected double idleUsage(NodeRole role) { return role==NodeRole.PRIMARY?IDLE_AE_PER_TICK:0; }
    public IGridNode faceNode(Direction face){return facePorts.node(face);}
    public java.util.List<DispatcherFacePorts.Status> facePortStatus(){return facePorts.statuses();}
    public boolean ownsRoleNode(NodeRole role,IGridNode node){return facePorts.owns(role,node);}
    public boolean nodeBelongs(NodeRole role,IGridNode node){return ownsRoleNode(role,node);}
    /** Active, booted, physically connected counted donors only; identity-deduplicated. */
    public java.util.List<IGrid> donorGrids(){return facePorts.donorGrids();}
    /** All audited physical communication grids, including unpowered ones. */
    public java.util.List<IGrid> secondaryGrids(){return facePorts.secondaryGrids();}
    public boolean isSecondaryGrid(IGrid grid){return grid!=null && secondaryGrids().contains(grid);}
    public boolean isDonorGrid(IGrid grid){return grid!=null && donorGrids().contains(grid);}
    /** Menu lifetime is checked before block entities tick; never require this tick's execution receipt here. */
    public boolean managementConnected(IGrid grid){
        return primaryActive() && facePorts.safetyFault()==Fault.NONE && (isSecondaryGrid(grid)||isDonorGrid(grid));
    }
    @Override public IGridNode node(NodeRole role){return facePorts.view(role);}
    @Override public Optional<appeng.api.networking.IManagedGridNode> managedNode(NodeRole role){return facePorts.managed(role);}
    @Override public IGridNode getGridNode(Direction side){return side==null||isRemoved()?null:faceNode(side);}
    @Override public boolean physicallyConnected(NodeRole role){return facePorts.physicallyConnected(role);}
    @Override public long epoch(NodeRole role){return facePorts.revision();}
    @Override public void destroy(){facePorts.destroy();super.destroy();}
    @Override public IGridNode getActionableNode() { return node(NodeRole.PRIMARY); }
    public Optional<IGrid> primaryGrid() { return currentGrid(NodeRole.PRIMARY); }

    private static final int MAX_FE_PER_TICK = 1000;
    private long feTick = Long.MIN_VALUE;
    private int extractedFe;
    private int reservedFe;
    private IGrid reservedGrid;
    private final Map<Direction, net.neoforged.neoforge.transfer.energy.EnergyHandler> feOutputs =
        new java.util.EnumMap<>(Direction.class);
    private final net.neoforged.neoforge.transfer.transaction.SnapshotJournal<Integer> energyJournal =
        new net.neoforged.neoforge.transfer.transaction.SnapshotJournal<>() {
            @Override protected Integer createSnapshot() { return reservedFe; }

            @Override protected void revertToSnapshot(Integer snapshot) {
                reservedFe = snapshot;
                if (reservedFe == 0) reservedGrid = null;
            }

            @Override protected void onRootCommit(Integer snapshot) {
                var grid = reservedGrid;
                int amount = reservedFe - snapshot;
                reservedFe = snapshot;
                if (reservedFe == 0) reservedGrid = null;
                if (grid != null && amount > 0) {
                    extractedFe += extractGridPower(grid, amount, appeng.api.config.Actionable.MODULATE);
                }
            }
        };

    private static int extractGridPower(IGrid grid, int amount, appeng.api.config.Actionable mode) {
        var ae = appeng.api.config.PowerUnit.AE;
        var fe = appeng.api.config.PowerUnit.FE;
        double extracted = grid.getEnergyService().extractAEPower(fe.convertTo(ae, amount), mode,
            appeng.api.config.PowerMultiplier.ONE);
        return Math.clamp((int)ae.convertTo(fe, extracted), 0, amount);
    }

    private Optional<IGrid> energyOutputGrid(Direction side) {
        if (side == null || !(level instanceof ServerLevel server) || !server.getServer().isSameThread()
            || !runtimeGate() || !primaryActive() || isRemoved()) return Optional.empty();
        var grid = primaryGrid().orElse(null);
        var node = faceNode(side);
        if (grid == null || node != null && node.getInWorldConnections().containsKey(side)
            && (!node.hasGridBooted() || node.getGrid() == grid || isDonorGrid(node.getGrid()))) return Optional.empty();
        return Optional.of(grid);
    }

    public net.neoforged.neoforge.transfer.energy.EnergyHandler energyOutput(Direction side) {
        if (side == null) return null;
        return feOutputs.computeIfAbsent(side, face -> new net.neoforged.neoforge.transfer.energy.EnergyHandler() {
            @Override
            public int insert(int requested, net.neoforged.neoforge.transfer.transaction.TransactionContext transaction) {
                return 0;
            }

            @Override
            public int extract(int requested, net.neoforged.neoforge.transfer.transaction.TransactionContext transaction) {
                var grid = energyOutputGrid(face).orElse(null);
                if (grid == null || requested <= 0 || reservedGrid != null && reservedGrid != grid) return 0;
                long tick = level.getGameTime();
                if (tick != feTick) {
                    feTick = tick;
                    extractedFe = 0;
                }
                int limit = Math.min(requested, MAX_FE_PER_TICK - extractedFe - reservedFe);
                if (limit <= 0) return 0;
                int available = Math.max(0,
                    extractGridPower(grid, limit + reservedFe, appeng.api.config.Actionable.SIMULATE) - reservedFe);
                if (available > 0) {
                    energyJournal.updateSnapshots(transaction);
                    reservedGrid = grid;
                    reservedFe += available;
                }
                return available;
            }

            @Override public long getAmountAsLong() { return stored(false); }
            @Override public long getCapacityAsLong() { return stored(true); }

            private long stored(boolean capacity) {
                return energyOutputGrid(face).map(grid -> {
                    var energy = grid.getEnergyService();
                    return (long)appeng.api.config.PowerUnit.AE.convertTo(appeng.api.config.PowerUnit.FE,
                        capacity ? energy.getMaxStoredPower() : energy.getStoredPower()) - (capacity ? 0 : reservedFe);
                }).map(amount -> Math.max(0L, amount)).orElse(0L);
            }
        });
    }

    private void offerEnergy() {
        if (!(level instanceof ServerLevel server) || !runtimeGate()) return;
        var sides = Direction.values();
        int start = Math.floorMod(server.getGameTime(), sides.length);
        for (int i = 0; i < sides.length; i++) {
            var side = sides[(start + i) % sides.length];
            var target = worldPosition.relative(side);
            if (!server.isLoaded(target) || server.getBlockState(target).isAir()) continue;
            var receiver = server.getCapability(net.neoforged.neoforge.capabilities.Capabilities.Energy.BLOCK,
                target, side.getOpposite());
            if (receiver == null || energyOutputGrid(side).isEmpty()) continue;
            var output = energyOutput(side);
            int available;
            try (var probe = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                available = output.extract(MAX_FE_PER_TICK, probe);
            }
            if (available <= 0) continue;
            try (var transfer = net.neoforged.neoforge.transfer.transaction.Transaction.openRoot()) {
                int accepted = receiver.insert(available, transfer);
                if (accepted > 0 && accepted <= available && output.extract(accepted, transfer) == accepted) {
                    transfer.commit();
                }
            }
        }
    }

    public Optional<IGrid> secondaryGrid() { return secondaryGrids().stream().findFirst(); }
    public long primaryEpoch() { return epoch(NodeRole.PRIMARY); }
    public long secondaryEpoch() { return epoch(NodeRole.SECONDARY); }
    public boolean primaryActive() { return facePorts.active() && cn.blockforge.zhizi.membership.MembershipRuntime.certified(this); }
    public long physicalRevision() { return physicalRevision; }
    boolean networkShorted() { return facePorts.shorted(); }
    public void facePortsInvalidated(boolean topology){
        lastServiceTick=Long.MIN_VALUE;onNetworkInvalidated(NodeRole.PRIMARY,topology);
    }
    @Override protected void onNetworkInvalidated(NodeRole role,boolean topology) {
        if(topology) {physicalRevision++;certified=false;candidateSince=Long.MIN_VALUE;}
        if(runtime!=null)runtime.suspend();
    }
    private record ChildAudit(Fault fault,long revision,boolean present) { }
    private ChildAudit auditChildren() {
        long revision=0;boolean present=false;
        for(var grid:facePorts.attachedSecondaryGrids()) {
            present=true;var audit=DownstreamPolicy.audit(grid);
            revision+=audit.revision();
            if(!audit.supported())return new ChildAudit(audit.fault(),revision,true);
            if(audit.anchor().host()!=this)return new ChildAudit(Fault.PRIVATE_GRID_CONFLICT,revision,true);
            for(var owner:grid.getMachines(DispatcherNodeOwner.class))
                if(owner.valid() && owner.role()==NodeRole.PRIMARY)return new ChildAudit(Fault.GRID_SHORT,revision,true);
        }
        return new ChildAudit(Fault.NONE,revision,present);
    }
    private long signature(ChildAudit audit) {
        return audit.revision() ^ Long.rotateLeft(physicalRevision,17);
    }
    public NetworkGateSnapshot networkGate() { return networkGate(serviceTickCurrent()); }
    NetworkGateSnapshot committedSignalNetworkGate() { return networkGate(signalServiceRecent()); }
    private NetworkGateSnapshot networkGate(boolean admitted) {
        long now=level==null?Long.MIN_VALUE:level.getGameTime();var audit=auditChildren();
        Fault safety=facePorts.safetyFault();Fault fault=safety==Fault.NONE?audit.fault():safety;boolean physical=false;
        if(fault==Fault.NONE) {
            if(!audit.present())fault=Fault.DISCONNECTED;
            else if(!certified||certifiedSignature!=signature(audit))fault=Fault.VERIFYING;
            else physical=true;
        }
        if(!admitted && fault==Fault.NONE) {physical=false;fault=Fault.LIMIT_EXCEEDED;}
        if(!primaryActive() && fault==Fault.NONE)fault=Fault.PRIMARY_INACTIVE;
        if(ledgerId!=null && level instanceof ServerLevel server) {
            var view=AEPowerLedger.get(server).view(ledgerId);
            if(view!=null && view.fault())fault=Fault.POWER_RECEIPT_INVALID;
        }
        return new NetworkGateSnapshot(primaryEpoch(),secondaryEpoch(),0,audit.revision(),now,primaryActive(),physical,fault);
    }
    @Override protected void tickDevice() {
        facePorts.tick();
        var audit=auditChildren();
        if(audit.fault()==Fault.NONE && audit.present()) {
            long signature=signature(audit),now=level.getGameTime();
            if(signature!=candidateSignature || candidateSince==Long.MIN_VALUE) {
                candidateSignature=signature;candidateSince=now;certified=false;
            }
            if(now-candidateSince>=ExecutionLimits.MODE_STABLE_TICKS) {certified=true;certifiedSignature=signature;}
        } else {certified=false;candidateSince=Long.MIN_VALUE;}
        // Channel-only contract: preserve the old ledger and attempt proven-source refunds only.
        if(ledgerId!=null)AEPowerLedger.get((ServerLevel)level).refundOnly(ledgerId,this);
        programs();
        offerEnergy();
        if(runtime==null)runtime=new cn.blockforge.zhizi.runtime.DispatcherRuntime((ServerLevel)level,this);
        runtime.tick();updateVisual();
    }
    private UUID recoveryRecordId;
    public net.minecraft.world.item.ItemStack prepareRecoveryDrop(){
        closeRuntime();
        var result=cn.blockforge.zhizi.recovery.WorldRecoveryService.seal(this);
        if(!result.success()||"ALREADY_SEALED".equals(result.code()))return net.minecraft.world.item.ItemStack.EMPTY;
        return ZhiziRegistries.RECOVERY_TOKEN.get().createToken(result.token());
    }
    public boolean installRecovery(cn.blockforge.zhizi.recovery.WorldRecoveryService.Attachment attachment){
        if(!(level instanceof ServerLevel server)||!server.getServer().isSameThread()||attachment==null
            ||!dispatcherId.equals(attachment.dispatcher())||!instanceId().equals(attachment.instance())
            ||!ownerId().filter(attachment.owner()::equals).isPresent())return false;
        var assigned=cn.blockforge.zhizi.recovery.WorldRecoveryService.assignedAttachmentTrusted(this,attachment.owner());
        if(assigned.isEmpty()||!assigned.get().recordId().equals(attachment.recordId()))return false;
        closeRuntime();ledgerId=attachment.aeLedgerId();resourceLedgerId=attachment.resourceLedgerId();recoveryRecordId=attachment.recordId();
        programs().load(attachment.disabledRaw(),attachment.programRevision());setChanged();return true;
    }
    public java.util.Optional<UUID> recoveryRecordId(){return java.util.Optional.ofNullable(recoveryRecordId);}
    public AEPowerLedger.View powerState() {
        return ledgerId!=null && level instanceof ServerLevel server?AEPowerLedger.get(server).view(ledgerId):null;
    }
    public String powerRecoveryStatus() {
        return ledgerId!=null && level instanceof ServerLevel server?AEPowerLedger.get(server).refundStatus(ledgerId):"NO_LEDGER";
    }
    public void sealPowerLedger() {
        if(level instanceof ServerLevel server) {
            var membership=cn.blockforge.zhizi.membership.ZhiziMembershipSavedData.get(server);
            var identity=membership.writable()?membership.core().record(dispatcherId).orElse(null):null;
            if(identity==null || !identity.instanceId().equals(instanceId())
                || !identity.dimension().equals(server.dimension().identifier().toString())
                || identity.x()!=worldPosition.getX() || identity.y()!=worldPosition.getY() || identity.z()!=worldPosition.getZ())return;
            if(ledgerId!=null)AEPowerLedger.get(server).seal(ledgerId,this);
            var recovery=cn.blockforge.zhizi.transfer.RecoverySavedData.get(server);
            if(resourceLedgerId!=null && recovery.writable() && recovery.core().matches(resourceLedgerId,dispatcherId,instanceId()))
                recovery.core().seal(resourceLedgerId,dispatcherId,instanceId());
        }
    }
    @Override protected void saveFields(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveFields(tag, registries);facePorts.save(tag);tag.store("dispatcherId", net.minecraft.core.UUIDUtil.CODEC, dispatcherId);tag.store("subnetId", net.minecraft.core.UUIDUtil.CODEC, subnetId);
        if(ledgerId!=null)tag.store("aePowerLedgerId", net.minecraft.core.UUIDUtil.CODEC, ledgerId);
        if(resourceLedgerId!=null)tag.store("resourceLedgerId", net.minecraft.core.UUIDUtil.CODEC, resourceLedgerId);
        if(recoveryRecordId!=null)tag.store("recoveryRecordId", net.minecraft.core.UUIDUtil.CODEC, recoveryRecordId);
        tag.putBoolean("legacyProgramming", legacyProgramming);
        var cards = new net.minecraft.nbt.ListTag();
        for (int index = 0; index < dispatchCards.getContainerSize(); index++) {
            var item = dispatchCards.getItem(index);
            if (item.isEmpty()) continue;
            var entry = new CompoundTag();
            entry.putInt("slot", index);
            entry.put("item", cn.blockforge.zhizi.persistence.CompoundTags.saveItem(item, registries));
            cards.add(entry);
        }
        tag.put("dispatchCards", cards);
        var labels = new net.minecraft.nbt.ListTag();
        if (!sfmImportedChannels.isEmpty()) tag.putIntArray("sfmImportedChannels", sfmImportedChannels.stream().mapToInt(Integer::intValue).toArray());
        if (!sfmPositions.isEmpty()) {
            var coordinates = new CompoundTag();
            sfmPositions.forEach((label, points) -> coordinates.putLongArray(label, points.stream().mapToLong(Long::longValue).toArray()));
            tag.put("sfmPositions", coordinates);
        }
        sfmLabels.forEach(label -> labels.add(net.minecraft.nbt.StringTag.valueOf(label)));
        if (!labels.isEmpty()) tag.put("sfmScriptLabels", labels);
        if (!sfmDraftScript.isEmpty()) {
            var lines = new net.minecraft.nbt.ListTag();
            sfmDraftScript.forEach(line -> lines.add(net.minecraft.nbt.StringTag.valueOf(line)));
            tag.put("sfmDraft", lines);
            tag.putIntArray("sfmDraftChannels", sfmDraftChannels.stream().mapToInt(Integer::intValue).toArray());
        }
        if (breakUpgradeCell != null) {
            var upgrade = new CompoundTag();
            upgrade.putInt("channel", breakUpgradeCell.channel());
            upgrade.store("endpoint", net.minecraft.core.UUIDUtil.CODEC, breakUpgradeCell.endpointId());
            if (breakUpgradeOwner != null) upgrade.store("owner", net.minecraft.core.UUIDUtil.CODEC, breakUpgradeOwner);
            upgrade.putString("face", breakUpgradeCell.face());
            var inventoryOutput = cn.blockforge.zhizi.persistence.CompoundTags.output(registries); net.minecraft.world.ContainerHelper.saveAllItems(inventoryOutput, copyBreakUpgrades()); upgrade.merge(inventoryOutput.buildResult());
            tag.put("breakUpgrades", upgrade);
        }
        var program=programs();tag.putByteArray("programRaw",program.raw());tag.putLong("programRevision",program.revision());tag.putBoolean("programEnabled",program.enabled());
    }
    private net.minecraft.core.NonNullList<net.minecraft.world.item.ItemStack> copyBreakUpgrades() {
        var items = net.minecraft.core.NonNullList.withSize(3, net.minecraft.world.item.ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) items.set(i, breakUpgrades.getItem(i));
        return items;
    }

    @Override protected void loadFields(CompoundTag tag, HolderLookup.Provider registries) {
        closeRuntime();
        super.loadFields(tag, registries);facePorts.load(tag);
        if(tag.read("dispatcherId", net.minecraft.core.UUIDUtil.CODEC).isPresent())dispatcherId=tag.read("dispatcherId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        if(tag.read("subnetId", net.minecraft.core.UUIDUtil.CODEC).isPresent())subnetId=tag.read("subnetId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        ledgerId=tag.read("aePowerLedgerId", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("aePowerLedgerId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;
        resourceLedgerId=tag.read("resourceLedgerId", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("resourceLedgerId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;
        recoveryRecordId=tag.read("recoveryRecordId", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("recoveryRecordId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null;
        programRepository=new cn.blockforge.zhizi.logic.ProgramRepository(dispatcherId,new DispatcherProgramCodec(new cn.blockforge.zhizi.logic.JsonProgramCodec()),this::canEditProgram,this::programPublished);
        var scriptLines = tag.getListOrEmpty("sfmDraft");
        var draft = new java.util.ArrayList<String>();
        for (int i = 0; i < Math.min(scriptLines.size(), 100); i++) {
            String line = scriptLines.getStringOr(i, "");
            if (line.length() > 512) break;
            draft.add(line);
        }
        sfmDraftScript = java.util.List.copyOf(draft);
        sfmDraftChannels = java.util.Arrays.stream(tag.getIntArray("sfmDraftChannels").orElseGet(() -> new int[0]))
            .limit(100).boxed().toList();
        sfmImportedChannels.clear();
        var recordedChannels = cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "sfmImportedChannels", net.minecraft.nbt.Tag.TAG_INT_ARRAY)
            ? java.util.Arrays.stream(tag.getIntArray("sfmImportedChannels").orElseGet(() -> new int[0])).boxed().toList() : sfmDraftChannels;
        for (int channel : recordedChannels) {
            if (channel >= 1 && channel <= cn.blockforge.zhizi.logic.DispatchWorkspace.CHANNEL_COUNT)
                sfmImportedChannels.add(channel);
        }
        var imported = new java.util.HashMap<String, java.util.Set<Long>>();
        var coordinates = tag.getCompoundOrEmpty("sfmPositions");
        int remaining = MAX_SFM_POSITIONS;
        for (String label : new java.util.TreeSet<>(coordinates.keySet())) {
            if (imported.size() == 128 || remaining == 0) break;
            if (label.isBlank() || label.length() > 64 || label.codePoints().anyMatch(Character::isISOControl)) continue;
            var positions = java.util.Arrays.stream(coordinates.getLongArray(label).orElseGet(() -> new long[0])).limit(remaining).boxed()
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
            imported.put(label, positions);
            remaining -= positions.size();
        }
        sfmPositions = java.util.Map.copyOf(imported);
        sfmLabels.clear();
        var labels = tag.getListOrEmpty("sfmScriptLabels");
        for (int i = 0; i < Math.min(labels.size(), 128); i++) {
            var label = labels.getStringOr(i, "");
            if (!label.isBlank() && label.length() <= 64 && label.codePoints().noneMatch(Character::isISOControl)) sfmLabels.add(label);
        }
        registryCodecBound=false;
        programRepository.load(tag.getByteArray("programRaw").orElseGet(() -> new byte[0]),tag.getLongOr("programRevision", 0L));
        legacyProgramming = tag.contains("legacyProgramming") ? tag.getBooleanOr("legacyProgramming", false)
            : tag.getByteArray("programRaw").orElseGet(() -> new byte[0]).length != 0;
        breakUpgradeCell = null;
        breakUpgradeOwner = null;
        breakUpgrades.clearContent();
        var upgrades = tag.getCompoundOrEmpty("breakUpgrades");
        if (upgrades.read("endpoint", net.minecraft.core.UUIDUtil.CODEC).isPresent()) {
            try {
                breakUpgradeCell = new cn.blockforge.zhizi.logic.DispatchWorkspace.Placement(upgrades.getIntOr("channel", 0),
                    upgrades.read("endpoint", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(), upgrades.getStringOr("face", ""));
                breakUpgradeOwner = upgrades.read("owner", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? upgrades.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : ownerId().orElse(null);
                var items = copyBreakUpgrades();
                net.minecraft.world.ContainerHelper.loadAllItems(cn.blockforge.zhizi.persistence.CompoundTags.input(upgrades, registries), items);
                for (int i = 0; i < items.size(); i++) breakUpgrades.setItem(i, items.get(i));
            } catch (IllegalArgumentException invalid) { breakUpgradeCell = null; }
        }
        dispatchCards.clearContent();
        var cards = tag.getListOrEmpty("dispatchCards");
        for (int index = 0; index < cards.size(); index++) {
            var entry = cards.getCompoundOrEmpty(index);
            int slot = entry.getIntOr("slot", 0);
            if (slot < 0 || slot >= dispatchCards.getContainerSize()) continue;
            var item = cn.blockforge.zhizi.persistence.CompoundTags.loadItem(registries, entry.getCompoundOrEmpty("item"));
            if (cn.blockforge.zhizi.item.DispatchCardItem.isCard(item))
                dispatchCards.setItem(slot, cn.blockforge.zhizi.item.DispatchCardItem.migrateLegacyCard(item).copyWithCount(1));
        }
        cachedCards = null;
        cachedSource = null;
        certified=false;candidateSince=Long.MIN_VALUE;
    }
}
