package cn.blockforge.zhizi.computer.blockentity;

import appeng.api.features.IPlayerRegistry;
import appeng.api.networking.*;
import cn.blockforge.zhizi.computer.block.*;
import cn.blockforge.zhizi.computer.hardware.*;
import cn.blockforge.zhizi.computer.runtime.ComputerWorldService;
import cn.blockforge.zhizi.computer.storage.VolumeReference;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** Independent ordinary-channel node, physical inventory and small persistent identities only. */
public final class ComputerDeviceBlockEntity extends BlockEntity implements IInWorldGridNodeHost, cn.blockforge.zhizi.computer.runtime.ComputerEndpoint {
    private final UUID registration = UUID.randomUUID();
    private UUID instanceId = UUID.randomUUID(), ownerId;
    private UUID computerId = UUID.randomUUID(), hostId = UUID.randomUUID();
    private UUID selectedComputer, selectedHost;
    private long hostGeneration, selectionRevision, hardwareRevision;
    private VolumeReference fixedVolume;
    private final SimpleContainer inventory;
    private IManagedGridNode managed;
    private CompoundTag nodeData = new CompoundTag();
    private boolean scheduled, loading, identityBlocked;
    private int generation;
    private long nodeEpoch, topologyEpoch;
    public record IngestIntent(UUID operation, String item, String fingerprint, String state) {
        public IngestIntent {
            if (operation==null || item==null || item.length()>240 || !fingerprint.matches("[0-9a-f]{64}")
                    || !Set.of("PREPARED","RECORDED","RETURN_PENDING").contains(state)) throw new IllegalArgumentException("ingest intent");
        }
        public IngestIntent state(String value) { return new IngestIntent(operation,item,fingerprint,value); }
    }
    private IngestIntent ingestIntent;
    private UUID lastIngestOperation;
    private cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode ingestStatus = cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode.OK;
    public Optional<IngestIntent> ingestIntent() { return Optional.ofNullable(ingestIntent); }
    public Optional<UUID> lastIngestOperation() { return Optional.ofNullable(lastIngestOperation); }
    public void ingestIntent(IngestIntent intent) { ingestIntent=intent; setChanged(); }
    public void finishIngest(UUID operation) { lastIngestOperation=operation; ingestIntent=null; setChanged(); }
    public cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode ingestStatus() { return ingestStatus; }
    public void ingestStatus(cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode code) { ingestStatus=code; }
    public ComputerDeviceBlockEntity(BlockPos pos, BlockState state) {
        super(ZhiziRegistries.COMPUTER_BE.get(), pos, state);
        inventory = new SimpleContainer(kind().physicalSlots()) {
            @Override public void setChanged() {
                super.setChanged();
                if (!loading) {
                    if (kind().isHost()) { hardwareRevision++; invalidate(false); }
                    ComputerDeviceBlockEntity.this.setChanged();
                }
            }
        };
    }
    public ComputerMachineKind kind() { return ((ComputerMachineBlock) getBlockState().getBlock()).kind(); }
    @Override public ComputerMachineKind machineKind() { return kind(); }
    @Override public boolean actual() {
        return !isRemoved() && level != null && level.isLoaded(worldPosition)
            && level.getChunkAt(worldPosition).getBlockEntities().get(worldPosition) == this;
    }
    public UUID registration() { return registration; }
    public UUID instanceId() { return instanceId; }
    public UUID computerId() { return computerId; }
    public UUID hostId() { return hostId; }
    public long hostGeneration() { return hostGeneration; }
    public long selectionRevision() { return selectionRevision; }
    public long hardwareRevision() { return hardwareRevision; }
    public Optional<UUID> selectedHost() { return Optional.ofNullable(selectedHost); }
    public Optional<UUID> selectedComputer() { return Optional.ofNullable(selectedComputer); }
    public Optional<UUID> ownerId() { return Optional.ofNullable(ownerId); }
    public Optional<VolumeReference> fixedVolume() { return Optional.ofNullable(fixedVolume); }
    public void fixedVolume(VolumeReference reference) { fixedVolume = reference; hardwareRevision++; setChanged(); }
    public void selectHost(UUID computer, UUID host) {
        if (Objects.equals(computer, selectedComputer) && Objects.equals(host, selectedHost)) return;
        selectedComputer = computer; selectedHost = host; selectionRevision++; invalidate(false); setChanged();
    }
    public SimpleContainer physicalInventory() { return inventory; }
    public long nodeEpoch() { return nodeEpoch; }
    public long topologyEpoch() { return topologyEpoch; }
    public String persistentLocation() { return level.dimension().identifier() + "/" + worldPosition.asLong(); }
    public Direction port() { return getBlockState().getValue(ComputerMachineBlock.FACING).getOpposite(); }
    public Set<Direction> exposedSides(){return kind()==ComputerMachineKind.DISPLAY_PANEL?Set.of(port()):EnumSet.allOf(Direction.class);}
    public Optional<IManagedGridNode> managedNode() { return Optional.ofNullable(managed); }
    public IGridNode gridNode(){return isRemoved()||managed==null?null:managed.getNode();}
    @Override public IGridNode getGridNode(Direction side) {return side!=null&&exposedSides().contains(side)?gridNode():null;}
    private boolean connectedLight() {
        var node = gridNode();
        return cn.blockforge.zhizi.visual.DeviceChannelVisual.lit(node)
            && exposedSides().stream().anyMatch(side -> {
                var edge = node.getInWorldConnections().get(side);
                if (edge == null || !edge.isInWorld()) return false;
                var adjacent = GridHelper.getNodeHost(level, worldPosition.relative(side));
                return adjacent != null && adjacent.getGridNode(side.getOpposite()) == edge.getOtherSide(node);
            });
    }

    public boolean physicallyOnline() {
        var node=gridNode();
        if(node==null||!node.isActive()||!managed.isActive()||!managed.isPowered()||!managed.hasGridBooted())return false;
        for(var side:exposedSides()){
            var edge=node.getInWorldConnections().get(side);if(edge==null||!edge.isInWorld()||edge.getDirection(node)!=side)continue;
            var adjacent=GridHelper.getNodeHost(level,worldPosition.relative(side));
            if(adjacent!=null&&adjacent.getGridNode(side.getOpposite())==edge.getOtherSide(node))return true;
        }
        return false;
    }
    public void placedBy(Player player) {
        if (ownerId != null) return;
        ownerId = player.getUUID();
        if (managed != null) managed.setOwningPlayer(player);
        invalidate(true); setChanged(); ComputerWorldService.register(this);
    }
    public boolean identityBlocked() { return identityBlocked; }
    public void restoreHostIdentity(UUID computer, UUID host, long generation) {
        computerId = computer; hostId = host; hostGeneration = generation; identityBlocked = false; invalidate(true); setChanged();
    }
    public void recoverFromStack(Player actor, ItemStack stack) {
        var reference = cn.blockforge.zhizi.computer.storage.HostRecoveryReference.read(stack);
        if (reference.isEmpty() || !(level instanceof ServerLevel server) || !kind().isHost()) return;
        var tag = reference.get(); identityBlocked = true;
        try {
            if (tag.getIntOr("schema", 0) != 1 || !tag.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElseThrow().equals(actor.getUUID())
                    || !tag.getStringOr("machine", "").equals(kind().id())) return;
            var ref = new cn.blockforge.zhizi.computer.api.ComputerServices.HostReference(
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.ComputerId(tag.read("computer", net.minecraft.core.UUIDUtil.CODEC).orElseThrow()),
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.HostId(tag.read("host", net.minecraft.core.UUIDUtil.CODEC).orElseThrow()),
                    GlobalPos.of(server.dimension(), worldPosition), tag.getLongOr("generation", 0L));
            var result = ComputerWorldService.authority(server).recoverHost(ref,
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.Actor(actor.getUUID()));
            if (result.code() != cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode.OK) return;
            if (kind().fixedHardware()) {
                var disk = tag.getCompoundOrEmpty("fixedVolume");
                fixedVolume = new VolumeReference(new cn.blockforge.zhizi.computer.api.ComputerTypes.VolumeId(disk.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow()),
                        new cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId(net.minecraft.resources.Identifier.parse(disk.getStringOr("profile", ""))),
                        disk.getLongOr("generation", 0L));
            }
        } catch (RuntimeException invalid) { identityBlocked = true; }
        finally { invalidate(true); setChanged(); }
    }
    /** Pure loot annotation: the future token is unusable until onRemove has sealed its exact physical location. */
    public void annotateRecoveryDrop(ItemStack stack) {
        if (ownerId == null || !kind().isHost() || identityBlocked) return;
        cn.blockforge.zhizi.computer.storage.HostRecoveryReference.attach(stack, computerId, hostId, ownerId,
                Math.addExact(hostGeneration, 1), fixedVolume());
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
        data.getCompoundOrEmpty("zhiziComputerRecovery").putString("machine", kind().id());
        stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(data));
    }
    /** Only the actual block replacement hook calls this, never chunk unload/setRemoved. */
    public void reliableRemoval() {
        if (!(level instanceof ServerLevel server)) return;
        if (kind() == ComputerMachineKind.BOOK_INGESTOR) {
            net.minecraft.world.Containers.dropContents(server, worldPosition, inventory); inventory.clearContent(); return;
        }
        if (!kind().isHost()) return;
        var sealed = ComputerWorldService.authority(server).sealForRemoval(this);
        if (sealed.code() != cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode.OK) return;
        if (!kind().fixedHardware()) {
            net.minecraft.world.Containers.dropContents(server, worldPosition, inventory); inventory.clearContent();
        }
    }
    public boolean mayChangeHardware(Player actor, int slot, ItemStack replacement) {
        if (kind() != ComputerMachineKind.COMPUTER_CASE || slot < 0 || slot >= HardwareSlotLayout.CASE.size()
                || ownerId == null || !ownerId.equals(actor.getUUID()) || isRemoved()) return false;
        if (!replacement.isEmpty()) {
            if (!(replacement.getItem() instanceof cn.blockforge.zhizi.computer.item.ComputerHardwareItem item)
                    || !HardwareSlotLayout.CASE.get(slot).equals(item.hardwareKind())) return false;
        }
        return level instanceof ServerLevel server && ComputerWorldService.authority(server)
                .canChangeHardware(this, slot, replacement);
    }
    /** Called only after vanilla has established a real destination for extraction. */
    public boolean prepareHardwareRemoval(int slot) {
        if (!(level instanceof ServerLevel server)) return false;
        var stack = inventory.getItem(slot); var ref = stack.get(ZhiziRegistries.COMPUTER_VOLUME.get());
        return ref == null || ComputerWorldService.authority(server).unmountPhysical(this, ref);
    }
    private void invalidate(boolean topology) {
        nodeEpoch++; if (topology) topologyEpoch++; ComputerWorldService.invalidate(this);
    }
    private IManagedGridNode newManagedNode() {
        var node = GridHelper.createManagedNode(this, new IGridNodeListener<ComputerDeviceBlockEntity>() {
            @Override public void onSaveChanges(ComputerDeviceBlockEntity host, IGridNode node) { host.setChanged(); }
            @Override public void onGridChanged(ComputerDeviceBlockEntity host, IGridNode node) { host.invalidate(true); }
            @Override public void onInWorldConnectionChanged(ComputerDeviceBlockEntity host, IGridNode node) { host.invalidate(true); }
            @Override public void onStateChanged(ComputerDeviceBlockEntity host, IGridNode node, State state) { host.invalidate(false); }
        }).setTagName("computerNode").setInWorldNode(true).setFlags(GridFlags.REQUIRE_CHANNEL)
            .setExposedOnSides(exposedSides()).setIdlePowerUsage(1.0);
        cn.blockforge.zhizi.persistence.CompoundTags.loadNode(node, nodeData);
        if (ownerId != null && level instanceof ServerLevel server)
            node.setOwningPlayerId(IPlayerRegistry.getMapping(server).getPlayerId(ownerId));
        return node;
    }
    private void scheduleCreate() {
        if (scheduled || managed != null || level == null || level.isClientSide() || isRemoved()) return;
        scheduled = true; int token = generation;
        GridHelper.onFirstTick(this, host -> {
            if (token != generation || host.isRemoved() || host.level == null || host.level.isClientSide()) return;
            scheduled = false;
            if (managed == null) { managed = newManagedNode(); managed.create(host.level, host.worldPosition); }
        });
    }
    private void destroyNode() {
        generation++; scheduled = false; invalidate(true);
        var old = managed; managed = null;
        if (old != null) { cn.blockforge.zhizi.persistence.CompoundTags.saveNode(old, nodeData); old.destroy(); }
    }
    @Override public void setBlockState(BlockState state) {
        boolean changed = kind()==ComputerMachineKind.DISPLAY_PANEL && getBlockState().hasProperty(ComputerMachineBlock.FACING)
            && state.hasProperty(ComputerMachineBlock.FACING)
            && getBlockState().getValue(ComputerMachineBlock.FACING) != state.getValue(ComputerMachineBlock.FACING);
        if (changed && managed != null) managed.setExposedOnSides(Set.of());
        super.setBlockState(state);
        if (changed) { invalidate(true); if (managed != null) managed.setExposedOnSides(exposedSides()); }
    }
    @Override public void onLoad() { super.onLoad(); ComputerWorldService.register(this); scheduleCreate(); }
    @Override public void clearRemoved() { super.clearRemoved(); ComputerWorldService.register(this); scheduleCreate(); }
    @Override public void setRemoved() { ComputerWorldService.unregister(this); destroyNode(); super.setRemoved(); }
    @Override public void onChunkUnloaded() { ComputerWorldService.unregister(this); destroyNode(); super.onChunkUnloaded(); }
    public void serverTick() { if (!isRemoved() && level instanceof ServerLevel) {scheduleCreate();cn.blockforge.zhizi.visual.DeviceChannelVisual.sync(this, kind() == ComputerMachineKind.DISPLAY_PANEL ? physicallyOnline() : connectedLight());} }
    @Override protected void saveAdditional(net.minecraft.world.level.storage.ValueOutput output) {
        super.saveAdditional(output);
        var tag = new CompoundTag();
        saveFields(tag, level.registryAccess());
        cn.blockforge.zhizi.persistence.CompoundTags.writeFields(output, tag);
    }

    protected void saveFields(CompoundTag tag, HolderLookup.Provider registries) {
        tag.store("computerInstance", net.minecraft.core.UUIDUtil.CODEC, instanceId);
        if (lastIngestOperation!=null) tag.store("lastIngestOperation", net.minecraft.core.UUIDUtil.CODEC, lastIngestOperation);
        if (ingestIntent!=null) {
            var intent=new CompoundTag(); intent.putInt("schema",1); intent.store("operation", net.minecraft.core.UUIDUtil.CODEC, ingestIntent.operation());
            intent.putString("item",ingestIntent.item()); intent.putString("fingerprint",ingestIntent.fingerprint()); intent.putString("state",ingestIntent.state());
            tag.put("ingestIntent",intent);
        }
        if (ownerId != null) tag.store("computerOwner", net.minecraft.core.UUIDUtil.CODEC, ownerId);
        tag.store("computerId", net.minecraft.core.UUIDUtil.CODEC, computerId); tag.store("hostId", net.minecraft.core.UUIDUtil.CODEC, hostId); tag.putLong("hostGeneration", hostGeneration);
        tag.putBoolean("identityBlocked", identityBlocked);
        if (selectedComputer != null) tag.store("selectedComputer", net.minecraft.core.UUIDUtil.CODEC, selectedComputer);
        if (selectedHost != null) tag.store("selectedHost", net.minecraft.core.UUIDUtil.CODEC, selectedHost);
        tag.putLong("selectionRevision", selectionRevision); tag.putLong("hardwareRevision", hardwareRevision);
        if (fixedVolume != null) {
            var ref = new CompoundTag(); ref.store("id", net.minecraft.core.UUIDUtil.CODEC, fixedVolume.volumeId().value());
            ref.putString("profile", fixedVolume.profileId().value().toString()); ref.putLong("generation", fixedVolume.generation());
            tag.put("fixedVolume", ref);
        }
        if (managed != null) cn.blockforge.zhizi.persistence.CompoundTags.saveNode(managed, nodeData);
        tag.put("computerNodeData", nodeData.copy());
        var items = NonNullList.withSize(inventory.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) items.set(i, inventory.getItem(i));
        var physical = new CompoundTag(); var inventoryOutput = cn.blockforge.zhizi.persistence.CompoundTags.output(registries); net.minecraft.world.ContainerHelper.saveAllItems(inventoryOutput, items); physical.merge(inventoryOutput.buildResult()); tag.put("computerPhysical", physical);
    }
    @Override protected void loadAdditional(net.minecraft.world.level.storage.ValueInput input) {
        super.loadAdditional(input);
        loadFields(cn.blockforge.zhizi.persistence.CompoundTags.readFields(input), input.lookup());
    }

    protected void loadFields(CompoundTag tag, HolderLookup.Provider registries) {
        if (managed != null) destroyNode(); loading = true;
        if (tag.read("computerInstance", net.minecraft.core.UUIDUtil.CODEC).isPresent()) instanceId = tag.read("computerInstance", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        lastIngestOperation=tag.read("lastIngestOperation", net.minecraft.core.UUIDUtil.CODEC).isPresent()?tag.read("lastIngestOperation", net.minecraft.core.UUIDUtil.CODEC).orElseThrow():null; ingestIntent=null;
        if (cn.blockforge.zhizi.persistence.CompoundTags.contains(tag, "ingestIntent", 10)) try {
            var intent=tag.getCompoundOrEmpty("ingestIntent");
            if (intent.getIntOr("schema", 0)!=1) throw new IllegalArgumentException("ingest schema");
            ingestIntent=new IngestIntent(intent.read("operation", net.minecraft.core.UUIDUtil.CODEC).orElseThrow(),intent.getStringOr("item", ""),intent.getStringOr("fingerprint", ""),intent.getStringOr("state", ""));
        } catch (RuntimeException invalid) { identityBlocked=true; }
        ownerId = tag.read("computerOwner", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? tag.read("computerOwner", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
        if (tag.read("computerId", net.minecraft.core.UUIDUtil.CODEC).isPresent()) computerId = tag.read("computerId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        if (tag.read("hostId", net.minecraft.core.UUIDUtil.CODEC).isPresent()) hostId = tag.read("hostId", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        hostGeneration = Math.max(0, tag.getLongOr("hostGeneration", 0L)); identityBlocked = tag.getBooleanOr("identityBlocked", false);
        selectedComputer = tag.read("selectedComputer", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? tag.read("selectedComputer", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
        selectedHost = tag.read("selectedHost", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? tag.read("selectedHost", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
        selectionRevision = Math.max(0, tag.getLongOr("selectionRevision", 0L)); hardwareRevision = Math.max(0, tag.getLongOr("hardwareRevision", 0L));
        fixedVolume = null;
        var ref = tag.getCompoundOrEmpty("fixedVolume");
        if (ref.read("id", net.minecraft.core.UUIDUtil.CODEC).isPresent()) try {
            fixedVolume = new VolumeReference(new cn.blockforge.zhizi.computer.api.ComputerTypes.VolumeId(ref.read("id", net.minecraft.core.UUIDUtil.CODEC).orElseThrow()),
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId(net.minecraft.resources.Identifier.parse(ref.getStringOr("profile", ""))),
                    ref.getLongOr("generation", 0L));
        } catch (RuntimeException invalid) { identityBlocked = true; }
        nodeData = tag.getCompoundOrEmpty("computerNodeData").copy();
        var items = NonNullList.withSize(inventory.getContainerSize(), ItemStack.EMPTY);
        net.minecraft.world.ContainerHelper.loadAllItems(cn.blockforge.zhizi.persistence.CompoundTags.input(tag.getCompoundOrEmpty("computerPhysical"), registries), items);
        for (int i = 0; i < items.size(); i++) inventory.setItem(i, items.get(i));
        loading = false; invalidate(true);
    }
    @Override public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (level instanceof net.minecraft.server.level.ServerLevel) reliableRemoval();
        super.preRemoveSideEffects(pos, state);
    }
}
