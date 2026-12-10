package cn.blockforge.zhizi.part;

import appeng.api.networking.*;
import appeng.api.parts.*;
import appeng.api.util.AECableType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Real cable-bus parts: DISPLAY joins the computer authority; DISPATCH keeps management routing. */
public final class PanelPart implements IPart, cn.blockforge.zhizi.computer.runtime.ComputerEndpoint {
    public enum Kind { DISPLAY, DISPATCH, INTEGRATION }
    public record Anchor(ResourceKey<Level> dimension, BlockPos hostPos, Direction side, UUID instance) {}
    private static final IGridNodeListener<PanelPart> LISTENER = new IGridNodeListener<>() {
        @Override public void onSaveChanges(PanelPart part, IGridNode node) { part.changed(); }
        @Override public void onStateChanged(PanelPart part, IGridNode node, State state) { part.invalidateComputer(false); part.changed(); }
        @Override public void onGridChanged(PanelPart part, IGridNode node) { part.invalidateComputer(true); }
        @Override public void onInWorldConnectionChanged(PanelPart part, IGridNode node) { part.invalidateComputer(true); }
    };
    private final PanelPartItem item;
    private IManagedGridNode managed;
    private IPartHost host;
    private BlockEntity hostEntity;
    private Direction side;
    private final UUID registration = UUID.randomUUID();
    private UUID selectedComputer, selectedHost;
    private long selectionRevision, nodeEpoch, topologyEpoch;
    private byte displayState;
    private long dispatchDarkSince = Long.MIN_VALUE;
    private UUID instance = UUID.randomUUID();
    private UUID owner;
    private boolean added;
    private int generation;

    public PanelPart(PanelPartItem item) {
        this.item = item;
        managed = newNode();
    }
    private IManagedGridNode newNode() {
        var node=GridHelper.createManagedNode(this, LISTENER).setInWorldNode(false)
            .setTagName("node").setIdlePowerUsage(item.kind()==Kind.DISPLAY?0.5:0).setVisualRepresentation(item);
        if(item.kind()==Kind.DISPLAY)node.setFlags(GridFlags.REQUIRE_CHANNEL);
        return node;
    }
    @Override public UUID registration() { return registration; }
    @Override public Optional<UUID> ownerId() { return owner(); }
    @Override public cn.blockforge.zhizi.computer.block.ComputerMachineKind machineKind() {
        return cn.blockforge.zhizi.computer.block.ComputerMachineKind.DISPLAY_PANEL;
    }
    @Override public Optional<UUID> selectedHost() { return Optional.ofNullable(selectedHost); }
    @Override public Optional<UUID> selectedComputer() { return Optional.ofNullable(selectedComputer); }
    @Override public long selectionRevision() { return selectionRevision; }
    @Override public void selectHost(UUID computer, UUID selected) {
        if (java.util.Objects.equals(computer, selectedComputer) && java.util.Objects.equals(selected, selectedHost)) return;
        selectedComputer = computer; selectedHost = selected; selectionRevision++; invalidateComputer(false); changed();
    }
    @Override public long nodeEpoch() { return nodeEpoch; }
    @Override public long topologyEpoch() { return topologyEpoch; }
    @Override public IGridNode gridNode() { return getGridNode(); }
    @Override public Level getLevel() { return hostEntity == null ? null : hostEntity.getLevel(); }
    @Override public BlockPos getBlockPos() { return hostEntity.getBlockPos(); }
    @Override public Direction partSide() { return side; }
    @Override public boolean actual() {
        var level = getLevel();
        return kind() == Kind.DISPLAY && present() && level != null && level.isLoaded(getBlockPos())
                && level.getBlockEntity(getBlockPos()) == hostEntity;
    }
    @Override public boolean physicallyConnected() {
        var node=gridNode();var cable=host==null?null:host.getPart(null);var center=cable==null?null:cable.getGridNode();
        return actual()&&node!=null&&center!=null&&node.getGrid()==center.getGrid()
                &&node.getConnections().stream().anyMatch(edge->edge.getOtherSide(node)==center);
    }
    private static final String[] DISPLAY_STATES={"DISCONNECTED","BOOTING","NO_POWER","NO_CHANNEL","ONLINE"};
    @Override public String networkStatus() {
        if(getLevel()!=null&&getLevel().isClientSide())return DISPLAY_STATES[displayState];
        if(kind()!=Kind.DISPLAY){
            if(!cableReady())return "DISCONNECTED";
            var grid=getGridNode().getGrid();
            return grid.getMachines(cn.blockforge.zhizi.ae.DispatcherNodeOwner.class).stream()
                .filter(cn.blockforge.zhizi.ae.DispatcherNodeOwner::valid)
                .anyMatch(owner->kind()==Kind.INTEGRATION?owner.host().isSecondaryGrid(grid):owner.host().managementConnected(grid))?"ONLINE":"NO_DISPATCHER";
        }
        return cn.blockforge.zhizi.computer.runtime.ComputerEndpoint.super.networkStatus();
    }
    public void refreshDisplay(){
        if(host==null||getLevel()==null||getLevel().isClientSide())return;
        byte next = connectionState();
        if (kind() != Kind.DISPLAY) {
            if (next != 0 || displayState == 0) dispatchDarkSince = Long.MIN_VALUE;
            else {
                long now = getLevel().getGameTime();
                if (dispatchDarkSince == Long.MIN_VALUE) dispatchDarkSince = now;
                if (now - dispatchDarkSince < 15) return;
            }
        }
        if (next != displayState) {displayState=next;host.markForUpdate();}
    }
    private byte connectionState() {
        if (kind() != Kind.DISPLAY) return (byte) (cn.blockforge.zhizi.visual.DeviceChannelVisual.lit(getGridNode()) ? 4 : 0);
        String status=networkStatus();
        for(byte i=0;i<DISPLAY_STATES.length;i++)if(DISPLAY_STATES[i].equals(status))return i;
        return 0;
    }
    @Override public boolean physicallyOnline() {
        var node = gridNode();
        return actual() && cableReady() && node != null && node.isActive() && managed.isActive() && managed.isPowered();
    }
    private void invalidateComputer(boolean topology) {
        if (kind() != Kind.DISPLAY) return;
        nodeEpoch++; if (topology) topologyEpoch++;
        cn.blockforge.zhizi.computer.runtime.ComputerWorldService.invalidate(this);
        if(host!=null)host.markForUpdate();
    }
    public Kind kind() { return item.kind(); }
    public BlockEntity hostEntity(){return hostEntity;}
    public UUID instanceId(){return instance;}
    public Direction mountSide(){return side;}
    public boolean present(){return added&&hostEntity!=null&&!hostEntity.isRemoved()&&host!=null&&side!=null&&host.getPart(side)==this;}
    public boolean cableReady(){
        var node=getGridNode();var cable=host==null?null:host.getPart(null);var center=cable==null?null:cable.getGridNode();
        return present()&&node!=null&&center!=null&&node.hasGridBooted()&&node.getGrid()==center.getGrid()
            &&node.getConnections().stream().anyMatch(edge->edge.getOtherSide(node)==center);
    }
    public Optional<Anchor> anchor() {
        if (hostEntity == null || hostEntity.getLevel() == null || side == null) return Optional.empty();
        return Optional.of(new Anchor(hostEntity.getLevel().dimension(),
            hostEntity.getBlockPos().immutable(), side, instance));
    }
    public Optional<UUID> owner() { return Optional.ofNullable(owner); }
    @Override public IPartItem<?> getPartItem() { return item; }
    @Override public IGridNode getGridNode() { return managed.getNode(); }
    @Override public void setPartHostInfo(Direction side, IPartHost host, BlockEntity blockEntity) {
        if (side == null) throw new IllegalArgumentException("Panels require a cable-bus face");
        this.side = side;
        this.host = host;
        this.hostEntity = blockEntity;
    }
    @Override public void onPlacement(Player player) {
        owner = player.getUUID();
        managed.setOwningPlayer(player);
        changed();
    }
    @Override public void addToWorld() {
        if (added || hostEntity == null || hostEntity.getLevel() == null
            || hostEntity.getLevel().isClientSide()) return;
        added = true;
        cn.blockforge.zhizi.visual.PanelVisualRefresh.add(this);
        int ticket = ++generation;
        var candidate = managed;
        GridHelper.onFirstTick(hostEntity, be -> {
            if (!added || generation != ticket || managed != candidate || be.isRemoved()
                || host.getPart(side) != this || be.getLevel() == null) return;
            if (!candidate.isReady()) candidate.create(be.getLevel(), be.getBlockPos());
            // Deferred creation can happen after the host's automatic connection pass.
            var cable = host.getPart(null);
            var cableNode = cable == null ? null : cable.getGridNode();
            var node = candidate.getNode();
            if (node != null && cableNode != null && node.getConnections().stream()
                .noneMatch(connection -> connection.getOtherSide(node) == cableNode)) {
                GridHelper.createConnection(node, cableNode);
            }
            if (kind() == Kind.DISPLAY && node != null) {
                invalidateComputer(true);
                cn.blockforge.zhizi.computer.runtime.ComputerWorldService.register(this);
            }
            changed();
        });
    }
    @Override public void removeFromWorld() {
        if (kind() == Kind.DISPLAY) {
            cn.blockforge.zhizi.computer.runtime.ComputerWorldService.unregister(this);
            invalidateComputer(true);
        }
        cn.blockforge.zhizi.visual.PanelVisualRefresh.remove(this);
        added = false;
        generation++;
        // Managed nodes cannot be reused after destroy. Retain their persistent owner/network data.
        var saved = new CompoundTag();
        cn.blockforge.zhizi.persistence.CompoundTags.saveNode(managed, saved);
        managed.destroy();
        managed = newNode();
        cn.blockforge.zhizi.persistence.CompoundTags.loadNode(managed, saved);
    }
    @Override public void writeToNBT(net.minecraft.world.level.storage.ValueOutput output) {
        var data = new CompoundTag();
        cn.blockforge.zhizi.persistence.CompoundTags.saveNode(managed, data);
        data.store("instance", net.minecraft.core.UUIDUtil.CODEC, instance);
        if (owner != null) data.store("owner", net.minecraft.core.UUIDUtil.CODEC, owner);
        if (kind() == Kind.DISPLAY) {
            if (selectedComputer != null) data.store("selectedComputer", net.minecraft.core.UUIDUtil.CODEC, selectedComputer);
            if (selectedHost != null) data.store("selectedHost", net.minecraft.core.UUIDUtil.CODEC, selectedHost);
            data.putLong("selectionRevision", selectionRevision);
        }
        cn.blockforge.zhizi.persistence.CompoundTags.writeFields(output, data);
    }
    @Override public void readFromNBT(net.minecraft.world.level.storage.ValueInput input) {
        var data = cn.blockforge.zhizi.persistence.CompoundTags.readFields(input);
        cn.blockforge.zhizi.persistence.CompoundTags.loadNode(managed, data);
        if (data.read("instance", net.minecraft.core.UUIDUtil.CODEC).isPresent()) instance = data.read("instance", net.minecraft.core.UUIDUtil.CODEC).orElseThrow();
        owner = data.read("owner", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? data.read("owner", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
        if (kind() == Kind.DISPLAY) {
            selectedComputer = data.read("selectedComputer", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? data.read("selectedComputer", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
            selectedHost = data.read("selectedHost", net.minecraft.core.UUIDUtil.CODEC).isPresent() ? data.read("selectedHost", net.minecraft.core.UUIDUtil.CODEC).orElseThrow() : null;
            selectionRevision = Math.max(0, data.getLongOr("selectionRevision", 0L));
            invalidateComputer(true);
        }
    }
    @Override public void writeToStream(RegistryFriendlyByteBuf data) {
        data.writeUUID(instance);
        data.writeByte(kind() != Kind.DISPLAY ? displayState : connectionState());
    }
    @Override public boolean readFromStream(RegistryFriendlyByteBuf data) {
        UUID previous = instance;byte previousState=displayState;
        instance = data.readUUID();
        int encoded=data.readUnsignedByte();displayState=(byte)(encoded<DISPLAY_STATES.length?encoded:0);
        return !previous.equals(instance)||previousState!=displayState;
    }
    private void changed() {
        if (host != null) {
            host.markForSave();
            host.markForUpdate();
        }
    }
    @Override public void getBoxes(IPartCollisionHelper boxes) {
        // AE collision coordinates face local +Z; static JSON faces north (-Z).
        boxes.addBox(2, 2, 14, 14, 14, 16);
        boxes.addBox(4, 4, 13, 12, 12, 14);
    }
    @Override public float getCableConnectionLength(AECableType cable) { return 3; }
    @Override public void collectModelData(net.neoforged.neoforge.model.data.ModelData.Builder builder) {
        var state = kind() != Kind.DISPLAY ? displayState != 0 : networkStatus().equals("ONLINE");
        builder.with(appeng.parts.automation.PartModelData.STATUS_INDICATOR,
            state ? appeng.parts.automation.PartModelData.StatusIndicatorState.ACTIVE
                : appeng.parts.automation.PartModelData.StatusIndicatorState.UNPOWERED);
    }
    @Override public boolean onUseWithoutItem(Player player, Vec3 pos) {
        if(player.getMainHandItem().getItem() instanceof cn.blockforge.zhizi.item.LogicWrenchItem)return false;
        if (kind() == Kind.DISPLAY) {
            if (player instanceof net.minecraft.server.level.ServerPlayer server)
                cn.blockforge.zhizi.computer.menu.ComputerMenu.open(server, this);
            return true;
        }
        
        if(player instanceof net.minecraft.server.level.ServerPlayer server)
            cn.blockforge.zhizi.menu.ManagementMenuProvider.open(server,this);
        return true;
    }
    @Override public boolean onUseItemOn(net.minecraft.world.item.ItemStack stack,Player player,net.minecraft.world.InteractionHand hand,Vec3 pos){
        return kind()!=Kind.DISPLAY && !(stack.getItem() instanceof cn.blockforge.zhizi.item.LogicWrenchItem)
            && onUseWithoutItem(player,pos);
    }
}
