package cn.blockforge.zhizi.blockentity;

import appeng.api.networking.*;
import cn.blockforge.zhizi.access.EndpointRef.Face;
import cn.blockforge.zhizi.ae.*;
import cn.blockforge.zhizi.membership.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import static cn.blockforge.zhizi.ae.NetworkGateSnapshot.Fault;

/** A real cable slot or a legacy world block. Machine faces use the capability provider's perspective. */
public interface LogicEndpoint extends WorldDevice {
    LogicEndpointState logic();
    Direction targetFace();
    Direction port(NodeRole role);
    default BlockPos targetPosition() { return getBlockPos().relative(targetFace().getOpposite()); }
    default Direction machineFace(Face face) {
        if (face == null) return targetFace();
        if (face == Face.UP) return Direction.UP;
        if (face == Face.DOWN) return Direction.DOWN;
        if (face == Face.NORTH) return Direction.NORTH;
        Direction front = Direction.NORTH;
        var level = getLevel();
        var pos = targetPosition();
        if (level != null && level.isLoaded(pos)) {
            var state = level.getBlockState(pos);
            front = state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING)
                .or(() -> state.getOptionalValue(BlockStateProperties.FACING))
                .filter(direction -> direction.getAxis().isHorizontal())
                .orElse(Direction.NORTH);
        }
        return switch (face) {
            case FRONT -> front;
            case BACK -> front.getOpposite();
            case LEFT -> front.getCounterClockWise();
            case RIGHT -> front.getClockWise();
            case UP -> Direction.UP;
            case DOWN -> Direction.DOWN;
            case NORTH, N -> Direction.NORTH;
            case S -> Direction.SOUTH;
            case E -> Direction.EAST;
            case W -> Direction.WEST;
        };
    }
    default List<Direction> targetCandidates() { return List.of(targetFace()); }
    default boolean targetResolved() { return true; }
    IGridNode node(NodeRole role);
    Optional<IGrid> currentGrid(NodeRole role);
    boolean nodeActive(NodeRole role);
    boolean physicallyConnected(NodeRole role);
    boolean serviceTickCurrent();
    boolean signalServiceRecent();
    void setChanged();
    void rebuildEndpointNode();
    void withdrawEndpointNode();
    boolean takeEndpointRebuildBudget();
    void claimChanged();
    default boolean communicationReady() {
        return serviceTickCurrent() && communicationConnected();
    }
    default boolean communicationConnected() {
        var node=node(NodeRole.PRIMARY);
        return node!=null && physicallyConnected(NodeRole.PRIMARY)
                && node.hasGridBooted() && MembershipRuntime.certified(this);
    }
    default UUID endpointId() { return logic().endpointId(); }
    default Optional<UUID> ownerClaim() { return logic().ownerClaim(); }
    default InterfaceConnectionMode connectionMode() { return logic().connectionMode(); }
    default InterfaceConnectionMode lastConfirmedMode() { return logic().lastConfirmedMode(); }
    default long modeRevision() { return logic().modeRevision(); }
    default Fault modeFault() { return logic().modeFault(); }
    default boolean requiresChannelNow() { return false; }
    default UUID runtimeSignalRegistration() { return logic().runtimeSignalRegistration(); }
    default boolean setRuntimeLease(DispatcherBlockEntity dispatcher,cn.blockforge.zhizi.transfer.TransferService.Context proof,
                                   UUID rule,int signal,long deadline,Face face) { return logic().setRuntimeLease(dispatcher, proof, rule, signal, deadline,face); }
    default void revokeRuntimeRule(DispatcherBlockEntity dispatcher,UUID rule) { logic().revokeRuntimeRule(dispatcher, rule); }
    default void clearRuntimeLeases(DispatcherBlockEntity dispatcher) { logic().clearRuntimeLeases(dispatcher); }
    default int runtimeSignal() { return logic().runtimeSignal(); }
    default boolean runtimeSignalsBelongToAnother(DispatcherBlockEntity dispatcher) { return logic().runtimeSignalsBelongToAnother(dispatcher); }
    default boolean runtimeSignalsSettledZero() { return logic().runtimeSignalsSettledZero(); }
    default Optional<cn.blockforge.zhizi.runtime.RedstoneLeases.Lease> runtimeLease() { return logic().runtimeLease(); }
    default void commitRuntimeSignal() { logic().commitRuntimeSignal(); }
    default boolean runtimeSignalReassertNeeded() { return logic().runtimeSignalReassertNeeded(); }
    default void runtimeSignalNotificationSent() { logic().runtimeSignalNotificationSent(); }
    default void runtimeSignalWatchdog() { logic().runtimeSignalWatchdog(); }
    default NetworkGateSnapshot resourceGate(DispatcherBlockEntity dispatcher) { return logic().resourceGate(dispatcher); }
    default boolean compareAndSetClaim(UUID expected,UUID next) { return logic().compareAndSetClaim(expected, next); }
}
