package cn.blockforge.zhizi.runtime;

import appeng.api.networking.GridHelper;
import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.access.WorldRedstoneAccess;
import cn.blockforge.zhizi.blockentity.LogicEndpoint;
import cn.blockforge.zhizi.logic.*;
import cn.blockforge.zhizi.membership.WorldClaimService;
import cn.blockforge.zhizi.mixin.ServerPlayerGameModeMiningAccess;
import cn.blockforge.zhizi.transfer.WorldTransferService;
import java.util.*;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

final class LogicChannelRuntime {
    private final ServerLevel level;
    private final WorldClaimService claims;
    private final WorldTransferService transfers;
    private final WorldRedstoneAccess redstone;
    private final Map<DispatchWorkspace.Placement, Signal> signals = new HashMap<>();
    private final Set<DispatchWorkspace.Placement> sampled = new HashSet<>();
    private int cursor;
    private record Activation(LogicChannel.Trigger trigger, long nextTick) {}
    private final Map<DispatchWorkspace.Placement, Activation> fired = new HashMap<>();
    private DispatchWorkspace workspace = DispatchWorkspace.EMPTY;

    private static final class Signal {
        boolean high;
        boolean previousPresent;
        boolean sampledBlock;
        boolean active;
        long expires;
    }

    LogicChannelRuntime(ServerLevel level, WorldTransferService transfers, WorldRedstoneAccess redstone) {
        this.level = level;
        this.transfers = transfers;
        this.redstone = redstone;
        this.claims = new WorldClaimService(level);
    }

    void clear() { signals.clear(); sampled.clear(); cursor = 0; }

    void sample(DispatchWorkspace workspace, WorldTransferService.Frame frame, Evaluator.Budget budget) {
        this.workspace = workspace;
        fired.entrySet().removeIf(entry -> !entry.getValue().trigger().equals(workspace.logic().get(entry.getKey())));
        sampled.clear();
        var detectors = workspace.logic().entrySet().stream()
            .filter(entry -> workspace.channel(entry.getKey().channel()).enabled() && workspace.faceEnabled(entry.getKey()))
            .filter(entry -> entry.getValue() instanceof LogicChannel.Detector detector && detector.mode() != LogicChannel.Mode.SAMPLE)
            .sorted(Map.Entry.comparingByKey(Comparator.comparing(DispatchWorkspace.Placement::toString))).toList();
        if (detectors.isEmpty()) return;
        int start = Math.floorMod(cursor++, detectors.size());
        for (int index = 0; index < detectors.size(); index++) {
            var entry = detectors.get((start + index) % detectors.size());
            var cell = entry.getKey();
            var detector = (LogicChannel.Detector) entry.getValue();
            var state = signals.computeIfAbsent(cell, ignored -> new Signal());
            var condition = condition(cell, detector, state, frame, budget);
            if (condition.isEmpty()) {
                signals.remove(cell);
                continue;
            }
            sampled.add(cell);
            long now = frame.context().gameTime();
            boolean high = condition.getAsLong() != 0;
            if (detector.ticks() == 0) state.active = high;
            else {
                if (high && !state.high) state.expires = now + detector.ticks();
                state.active = now < state.expires;
            }
            state.high = high;
        }
    }

    EvalResult<?> read(Program.Read read, WorldTransferService.Frame frame) {
        var id = read.endpoint() instanceof EndpointRef.Interface endpoint ? endpoint.endpointId()
            : ((EndpointRef.Me) read.endpoint()).dispatcherId();
        var cell = LogicChannel.signalCell(id, read.selector());
        if (cell == null || !workspace.faceEnabled(cell) || !workspace.channel(cell.channel()).enabled()
            || !(workspace.logic().get(cell) instanceof LogicChannel.Trigger trigger)
            || !redstone.fresh(frame.context(), List.of(workspace.endpoint(cell))))
            return new EvalResult.Unavailable<>("LOGIC_TRIGGER");
        int signal = triggerSignal(cell, trigger);
        return read.type() == ValueType.BOOL ? new EvalResult.Known<>(signal != 0) : new EvalResult.Known<>((long) signal);
    }

    private int triggerSignal(DispatchWorkspace.Placement cell, LogicChannel.Trigger trigger) {
        if (trigger.source() != null) return output(trigger.source(), trigger.output());
        int signal = 0;
        for (var detector : sampled) {
            if (detector.channel() == cell.channel()) signal = Math.max(signal, output(detector, LogicChannel.Output.REDSTONE));
        }
        return signal;
    }

    private boolean hasTriggerOutput(DispatchWorkspace.Placement cell) {
        return workspace.logic().entrySet().stream()
            .filter(entry -> entry.getKey().channel() == cell.channel() && workspace.faceEnabled(entry.getKey()))
            .anyMatch(entry -> entry.getValue() instanceof LogicChannel.Detector detector
                && detector.mode() != LogicChannel.Mode.SAMPLE && (detector.signal() != null || detector.logic()));
    }

    void actions(WorldTransferService.Frame frame, Evaluator.Budget budget, cn.blockforge.zhizi.blockentity.DispatcherBlockEntity host) {
        var actions = workspace.logic().entrySet().stream()
            .filter(entry -> entry.getValue() instanceof LogicChannel.Trigger trigger && trigger.action().worldAction())
            .sorted(Map.Entry.comparingByKey(Comparator.comparing(DispatchWorkspace.Placement::toString))).toList();
        if (actions.isEmpty()) return;
        int start = Math.floorMod(frame.context().gameTime(), actions.size());
        for (int i = 0; i < actions.size(); i++) {
            var entry = actions.get((start + i) % actions.size());
            var trigger = (LogicChannel.Trigger) entry.getValue();
            var cell = entry.getKey();
            if (!workspace.faceEnabled(cell) || !workspace.channel(cell.channel()).enabled()) continue;
            boolean unconditional = !trigger.redstoneClock() && trigger.interval() >= 0 && trigger.source() == null && !hasTriggerOutput(cell);
            if (!unconditional && triggerSignal(cell, trigger) == 0) {
                if (knownTriggerSignal(cell, trigger)) fired.remove(cell);
                continue;
            }
            long now = frame.context().gameTime();
            var activation = fired.get(cell);
            if (activation != null && now < activation.nextTick() || !budget.consumeCapability()
                || !redstone.fresh(frame.context(), List.of(workspace.endpoint(cell)))
                || !(claims.loaded(cell.endpointId()) instanceof LogicEndpoint endpoint)) continue;
            fired.put(cell, new Activation(trigger, trigger.redstoneClock() || trigger.interval() < 0 ? Long.MAX_VALUE : now + Math.max(1, trigger.interval())));
            var target = endpoint.targetPosition();
            if (trigger.action() == LogicChannel.Action.BREAK) {
                LogicWorldActions.breakBlock(level, target, frame.context().actor(), host.breakUpgradeItems(cell));
                continue;
            }
            if ((trigger.stopWhenOccupied() && !level.getBlockState(target).isAir()) || !workspace.faceEnabled(trigger.supply())
                || !(workspace.logic().get(trigger.supply()) instanceof LogicChannel.Supply supply)) continue;
            var source = workspace.endpoint(trigger.supply());
            if (trigger.action() == LogicChannel.Action.PLACE && transfers.useLogicFluid(source, supply.fluids(),
                frame.context(), budget, fluid -> LogicWorldActions.canPlaceFluid(level, endpoint, fluid),
                fluid -> LogicWorldActions.placeFluid(level, endpoint, fluid, frame.context().actor()))) continue;
            transfers.useLogicItems(source, supply.items(), frame.context(), budget, trigger.batchSize(),
                stack -> LogicWorldActions.use(level, endpoint, trigger.action(), stack));
        }
    }

    private boolean knownTriggerSignal(DispatchWorkspace.Placement cell, LogicChannel.Trigger trigger) {
        if (trigger.source() != null) return sampled.contains(trigger.source());
        return workspace.logic().entrySet().stream()
            .filter(entry -> entry.getKey().channel() == cell.channel() && workspace.faceEnabled(entry.getKey()))
            .filter(entry -> entry.getValue() instanceof LogicChannel.Detector detector
                && detector.mode() != LogicChannel.Mode.SAMPLE && detector.signal() != null)
            .allMatch(entry -> sampled.contains(entry.getKey()));
    }

    private int output(DispatchWorkspace.Placement source, LogicChannel.Output output) {
        var sample = signals.get(source);
        if (!sampled.contains(source) || sample == null || !sample.active || !(workspace.logic().get(source) instanceof LogicChannel.Detector detector)) return 0;
        return output == LogicChannel.Output.LOGIC ? (detector.logic() ? 1 : 0) : Objects.requireNonNullElse(detector.signal(), 0);
    }

    private OptionalLong condition(DispatchWorkspace.Placement cell, LogicChannel.Detector detector, Signal state,
                                   WorldTransferService.Frame frame, Evaluator.Budget budget) {
        var left = sampleValue(cell, detector, state, frame, budget);
        if (left.isEmpty()) return left;
        var configured = detector.other() == null ? null : workspace.logic().get(detector.other());
        if (detector.other() != null && (!(configured instanceof LogicChannel.Detector sample) || sample.mode() != LogicChannel.Mode.SAMPLE))
            return OptionalLong.empty();
        var other = configured instanceof LogicChannel.Detector sample ? sample : detector;
        if (other.test() != detector.test() || other.resource() != detector.resource()) return OptionalLong.empty();
        var right = detector.other() == null ? OptionalLong.of(detector.threshold())
            : sampleValue(detector.other(), other, state, frame, budget);
        if (right.isEmpty()) return right;
        return OptionalLong.of(detector.comparison().matches(left.getAsLong(), right.getAsLong()) ? 1 : 0);
    }

    private OptionalLong sampleValue(DispatchWorkspace.Placement cell, LogicChannel.Detector detector, Signal state,
                                     WorldTransferService.Frame frame, Evaluator.Budget budget) {
        var ref = workspace.endpoint(cell);
        if (!workspace.faceEnabled(cell) || !budget.consumeStep() || !redstone.fresh(frame.context(), List.of(ref)))
            return OptionalLong.empty();
        if (ref instanceof EndpointRef.Me) {
            return switch (detector.test()) {
                case AMOUNT -> !detector.marks().isEmpty() || !detector.tags().isEmpty()
                    ? transfers.readLogicAmount(ref, detector.resource(), detector.marks(), detector.tags(), frame.context(), budget)
                    : OptionalLong.empty();
                case FE, ACTIVE -> transfers.readMainEnergy(ref, detector.test() == LogicChannel.Test.ACTIVE, frame.context(), budget);
                default -> OptionalLong.empty();
            };
        }
        if (!(claims.loaded(cell.endpointId()) instanceof LogicEndpoint endpoint)) return OptionalLong.empty();
        var position = endpoint.targetPosition();
        var block = level.getBlockState(position);
        return switch (detector.test()) {
            case AMOUNT -> detector.marks().isEmpty() && detector.tags().isEmpty() ? OptionalLong.empty()
                : transfers.readLogicAmount(ref, detector.resource(), detector.marks(), detector.tags(), frame.context(), budget);
            case FE -> transfers.readLogicAmount(ref, ValueType.FE_AMOUNT, List.of(), List.of(), frame.context(), budget);
            case ACTIVE -> budget.consumeCapability() ? activity(block, position, endpoint.machineFace(((EndpointRef.Interface) ref).face()))
                : OptionalLong.empty();
            case DESTROYED -> {
                boolean present = !block.isAir();
                boolean destroyed = state.sampledBlock && state.previousPresent && !present;
                state.sampledBlock = true;
                state.previousPresent = present;
                yield bit(destroyed);
            }
            case MINING -> bit(!block.isAir() && level.players().stream().anyMatch(player -> {
                var mode = (ServerPlayerGameModeMiningAccess) (Object) player.gameMode;
                return mode.zhizi$isDestroyingBlock() && position.equals(mode.zhizi$destroyPos())
                    || mode.zhizi$hasDelayedDestroy() && position.equals(mode.zhizi$delayedDestroyPos());
            }));
            default -> {
                if (!block.isAir() || endpoint.targetFace() != Direction.DOWN) yield OptionalLong.empty();
                long time = Math.floorMod(level.getOverworldClockTime(), 24000L);
                boolean rain = level.isRainingAt(position);
                yield switch (detector.test()) {
                    case TIME -> OptionalLong.of(time);
                    case DAY -> bit(time >= 1000 && time < 12000);
                    case NIGHT -> bit(time >= 14000 && time < 23000);
                    case SUNRISE -> bit(time >= 23000 || time < 1000);
                    case SUNSET -> bit(time >= 12000 && time < 14000);
                    case CLEAR -> bit(!level.isRaining());
                    case RAIN -> bit(rain && !level.isThundering());
                    case THUNDER -> bit(rain && level.isThundering());
                    default -> OptionalLong.empty();
                };
            }
        };
    }

    private OptionalLong activity(BlockState state, net.minecraft.core.BlockPos pos, Direction face) {
        for (String name : List.of("active", "lit", "running", "powered")) {
            if (state.getBlock().getStateDefinition().getProperty(name) instanceof BooleanProperty property)
                return bit(state.getValue(property));
        }
        var node = GridHelper.getExposedNode(level, pos, face);
        return node == null ? OptionalLong.empty() : bit(node.isActive());
    }

    private static OptionalLong bit(boolean value) { return OptionalLong.of(value ? 1 : 0); }
}
