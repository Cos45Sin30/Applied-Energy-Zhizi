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
    public String persistentLocation() { return level.dimension().location() + "/" + worldPosition.asLong(); }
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
            if (tag.getInt("schema") != 1 || !tag.getUUID("owner").equals(actor.getUUID())
                    || !tag.getString("machine").equals(kind().id())) return;
            var ref = new cn.blockforge.zhizi.computer.api.ComputerServices.HostReference(
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.ComputerId(tag.getUUID("computer")),
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.HostId(tag.getUUID("host")),
                    GlobalPos.of(server.dimension(), worldPosition), tag.getLong("generation"));
            var result = ComputerWorldService.authority(server).recoverHost(ref,
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.Actor(actor.getUUID()));
            if (result.code() != cn.blockforge.zhizi.computer.api.ComputerTypes.ResultCode.OK) return;
            if (kind().fixedHardware()) {
                var disk = tag.getCompound("fixedVolume");
                fixedVolume = new VolumeReference(new cn.blockforge.zhizi.computer.api.ComputerTypes.VolumeId(disk.getUUID("id")),
                        new cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId(net.minecraft.resources.ResourceLocation.parse(disk.getString("profile"))),
                        disk.getLong("generation"));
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
        data.getCompound("zhiziComputerRecovery").putString("machine", kind().id());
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
        node.loadFromNBT(nodeData);
        if (ownerId != null && level instanceof ServerLevel server)
            node.setOwningPlayerId(IPlayerRegistry.getMapping(server).getPlayerId(ownerId));
        return node;
    }
    private void scheduleCreate() {
        if (scheduled || managed != null || level == null || level.isClientSide || isRemoved()) return;
        scheduled = true; int token = generation;
        GridHelper.onFirstTick(this, host -> {
            if (token != generation || host.isRemoved() || host.level == null || host.level.isClientSide) return;
            scheduled = false;
            if (managed == null) { managed = newManagedNode(); managed.create(host.level, host.worldPosition); }
        });
    }
    private void destroyNode() {
        generation++; scheduled = false; invalidate(true);
        var old = managed; managed = null;
        if (old != null) { old.saveToNBT(nodeData); old.destroy(); }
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
    @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putUUID("computerInstance", instanceId);
        if (lastIngestOperation!=null) tag.putUUID("lastIngestOperation",lastIngestOperation);
        if (ingestIntent!=null) {
            var intent=new CompoundTag(); intent.putInt("schema",1); intent.putUUID("operation",ingestIntent.operation());
            intent.putString("item",ingestIntent.item()); intent.putString("fingerprint",ingestIntent.fingerprint()); intent.putString("state",ingestIntent.state());
            tag.put("ingestIntent",intent);
        }
        if (ownerId != null) tag.putUUID("computerOwner", ownerId);
        tag.putUUID("computerId", computerId); tag.putUUID("hostId", hostId); tag.putLong("hostGeneration", hostGeneration);
        tag.putBoolean("identityBlocked", identityBlocked);
        if (selectedComputer != null) tag.putUUID("selectedComputer", selectedComputer);
        if (selectedHost != null) tag.putUUID("selectedHost", selectedHost);
        tag.putLong("selectionRevision", selectionRevision); tag.putLong("hardwareRevision", hardwareRevision);
        if (fixedVolume != null) {
            var ref = new CompoundTag(); ref.putUUID("id", fixedVolume.volumeId().value());
            ref.putString("profile", fixedVolume.profileId().value().toString()); ref.putLong("generation", fixedVolume.generation());
            tag.put("fixedVolume", ref);
        }
        if (managed != null) managed.saveToNBT(nodeData);
        tag.put("computerNodeData", nodeData.copy());
        var items = NonNullList.withSize(inventory.getContainerSize(), ItemStack.EMPTY);
        for (int i = 0; i < items.size(); i++) items.set(i, inventory.getItem(i));
        var physical = new CompoundTag(); ContainerHelper.saveAllItems(physical, items, registries); tag.put("computerPhysical", physical);
    }
    @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries); if (managed != null) destroyNode(); loading = true;
        if (tag.hasUUID("computerInstance")) instanceId = tag.getUUID("computerInstance");
        lastIngestOperation=tag.hasUUID("lastIngestOperation")?tag.getUUID("lastIngestOperation"):null; ingestIntent=null;
        if (tag.contains("ingestIntent",10)) try {
            var intent=tag.getCompound("ingestIntent");
            if (intent.getInt("schema")!=1) throw new IllegalArgumentException("ingest schema");
            ingestIntent=new IngestIntent(intent.getUUID("operation"),intent.getString("item"),intent.getString("fingerprint"),intent.getString("state"));
        } catch (RuntimeException invalid) { identityBlocked=true; }
        ownerId = tag.hasUUID("computerOwner") ? tag.getUUID("computerOwner") : null;
        if (tag.hasUUID("computerId")) computerId = tag.getUUID("computerId");
        if (tag.hasUUID("hostId")) hostId = tag.getUUID("hostId");
        hostGeneration = Math.max(0, tag.getLong("hostGeneration")); identityBlocked = tag.getBoolean("identityBlocked");
        selectedComputer = tag.hasUUID("selectedComputer") ? tag.getUUID("selectedComputer") : null;
        selectedHost = tag.hasUUID("selectedHost") ? tag.getUUID("selectedHost") : null;
        selectionRevision = Math.max(0, tag.getLong("selectionRevision")); hardwareRevision = Math.max(0, tag.getLong("hardwareRevision"));
        fixedVolume = null;
        var ref = tag.getCompound("fixedVolume");
        if (ref.hasUUID("id")) try {
            fixedVolume = new VolumeReference(new cn.blockforge.zhizi.computer.api.ComputerTypes.VolumeId(ref.getUUID("id")),
                    new cn.blockforge.zhizi.computer.api.ComputerTypes.ProfileId(net.minecraft.resources.ResourceLocation.parse(ref.getString("profile"))),
                    ref.getLong("generation"));
        } catch (RuntimeException invalid) { identityBlocked = true; }
        nodeData = tag.getCompound("computerNodeData").copy();
        var items = NonNullList.withSize(inventory.getContainerSize(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(tag.getCompound("computerPhysical"), items, registries);
        for (int i = 0; i < items.size(); i++) inventory.setItem(i, items.get(i));
        loading = false; invalidate(true);
    }
}
