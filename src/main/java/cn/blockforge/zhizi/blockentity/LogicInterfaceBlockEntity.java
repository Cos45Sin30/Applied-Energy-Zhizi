package cn.blockforge.zhizi.blockentity;

import appeng.api.networking.GridFlags;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.block.ZhiziDeviceBlock;
import cn.blockforge.zhizi.config.ExecutionLimits;
import cn.blockforge.zhizi.registry.ZhiziRegistries;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import static cn.blockforge.zhizi.ae.NetworkGateSnapshot.Fault;

/** Legacy placed interfaces retain their identities and saved claims. */
public final class LogicInterfaceBlockEntity extends ZhiziDeviceBlockEntity implements LogicEndpoint {
    public static final double IDLE_AE_PER_TICK=0.5;
    private final LogicEndpointState logic = new LogicEndpointState(this);
    private Direction chosenFace;
    private boolean restorePlacementTarget;
    private java.util.List<Direction> candidates=java.util.List.of();
    public LogicInterfaceBlockEntity(BlockPos pos,BlockState state) { super(ZhiziRegistries.LOGIC_INTERFACE_BE.get(),pos,state); }
    @Override public LogicEndpointState logic() { return logic; }
    @Override public Direction targetFace() {
        if(chosenFace!=null)return chosenFace;
        var placedFace=getBlockState().getValue(ZhiziDeviceBlock.FACING);
        return candidates.isEmpty()||candidates.contains(placedFace)?placedFace:candidates.getFirst();
    }
    @Override public boolean targetResolved() { return true; }
    @Override public java.util.List<Direction> targetCandidates() { return candidates; }
    public boolean selectTarget(Direction face) {
        if(!candidates.contains(face))return false;
        if(chosenFace!=face){chosenFace=face;claimChanged();setChanged();}
        return true;
    }
    public void retainTargetOnBind() {
        if(chosenFace==null&&candidates.contains(targetFace())) {
            chosenFace=targetFace();
            setChanged();
        }
    }
    private void refreshTargets() {
        var next=new java.util.ArrayList<Direction>();
        for(var side:Direction.values()) {
            var pos=worldPosition.relative(side);
            if(!level.isLoaded(pos))continue;
            var state=level.getBlockState(pos);
            if(state.isAir())continue;
            var be=level.getBlockEntity(pos);
            if(be instanceof appeng.api.parts.IPartHost || be instanceof ZhiziDeviceBlockEntity
                    || DownstreamPolicy.powerInfrastructure(be) || be instanceof appeng.blockentity.networking.ControllerBlockEntity)continue;
            var face=side.getOpposite();
            if(state.isSignalSource() || state.is(net.minecraft.world.level.block.Blocks.REDSTONE_LAMP) || state.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED) || (be!=null && !(be instanceof appeng.api.networking.IInWorldGridNodeHost)) || level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK,pos,face)!=null
                || level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.FluidHandler.BLOCK,pos,face)!=null
                || level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.EnergyStorage.BLOCK,pos,face)!=null)next.add(face);
        }
        if(restorePlacementTarget) {
            var original=getBlockState().getValue(ZhiziDeviceBlock.FACING);
            if(level.isLoaded(worldPosition.relative(original.getOpposite()))) {
                restorePlacementTarget=false;
                if(chosenFace==null && next.contains(original))chosenFace=original;
                setChanged();
            }
        }
        if(!next.equals(candidates)){
            var previous=targetFace();boolean resolved=targetResolved();
            candidates=java.util.List.copyOf(next);
            if(previous!=targetFace() || resolved!=targetResolved())logic.invalidate(false);
        }
        if(ownerClaim().isPresent())retainTargetOnBind();
    }
    @Override public Direction port(NodeRole role) { return ZhiziDeviceBlock.localUp(getBlockState()); }
    @Override public appeng.api.util.AECableType getCableConnectionType(Direction side){return appeng.api.util.AECableType.SMART;}
    private java.util.Set<Direction> lastExposed;
    @Override protected java.util.Set<Direction> exposedSides(NodeRole role) {
        var sides=java.util.EnumSet.allOf(Direction.class);
        if(level!=null) {
            for(var machineFace:candidates)sides.remove(machineFace.getOpposite());
            var target=targetPosition();
            boolean cable=level.getBlockEntity(target) instanceof appeng.api.parts.IPartHost host
                && host.getPart(null) instanceof appeng.api.implementations.parts.ICablePart;
            if(!level.getBlockState(target).isAir() && !cable)sides.remove(targetFace().getOpposite());
        }
        return java.util.Set.copyOf(sides);
    }
    /** Real neighbor changes are rechecked every admitted service tick without capability probing. */
    private void refreshExposedSides() {
        var sides=exposedSides(NodeRole.PRIMARY);
        if(!sides.equals(lastExposed)) {
            lastExposed=sides;
            // setExposedOnSides reports actual edge changes through the AE callbacks.
            // An empty machine-side exposure change alone must not restart the stable grid proof.
            managedNode(NodeRole.PRIMARY).ifPresent(managed->managed.setExposedOnSides(logic.portWithdrawn()?java.util.Set.of():sides));
        }
    }
    @Override protected double idleUsage(NodeRole role) { return IDLE_AE_PER_TICK; }
    @Override protected boolean requiresChannel(NodeRole role) { return requiresChannelNow(); }
    @Override public boolean canRotate(Player player) { return ownerClaim().isEmpty() && super.canRotate(player); }
    @Override public void rebuildEndpointNode() { rebuildNode(NodeRole.PRIMARY); }
    @Override public void withdrawEndpointNode() { withdrawPort(NodeRole.PRIMARY); }
    @Override public boolean takeEndpointRebuildBudget() { return takeRebuildBudget(); }
    @Override public void claimChanged() { invalidate(NodeRole.PRIMARY,false); }
    @Override protected void onNetworkInvalidated(NodeRole role,boolean topology) { logic.invalidate(topology); }
    @Override protected void tickDevice() { refreshTargets();refreshExposedSides();logic.tickDevice(); }
    @Override protected void onServiceBudgetExceeded() { logic.onServiceBudgetExceeded(); }
    @Override public void setRemoved() { logic.revokeResourceLease();super.setRemoved(); }
    @Override public void onChunkUnloaded() { logic.revokeResourceLease();super.onChunkUnloaded(); }
    @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.saveAdditional(tag,registries);logic.save(tag);
        if(!restorePlacementTarget)tag.putInt("targetSelectionVersion",1);
        if(chosenFace!=null)tag.putString("machineFace",chosenFace.getName());
    }
    @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider registries) {
        super.loadAdditional(tag,registries);logic.load(tag);
        chosenFace=Direction.byName(tag.getString("machineFace"));
        restorePlacementTarget=chosenFace==null && !tag.contains("targetSelectionVersion");
    }
}
