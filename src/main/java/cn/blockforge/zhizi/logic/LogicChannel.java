package cn.blockforge.zhizi.logic;

import java.util.List;
import java.util.Objects;
import net.minecraft.resources.ResourceLocation;

/** A detector or subscriber attached to a single logical channel and device face. */
public final class LogicChannel {
    private LogicChannel() {}

    public enum Mode { RESOURCE, STATE, ENVIRONMENT, DEVICE, TRIGGER, SAMPLE, SUPPLY }
    public enum Test { AMOUNT, FE, ACTIVE, DESTROYED, MINING, TIME, DAY, NIGHT, SUNRISE, SUNSET, CLEAR, RAIN, THUNDER }
    public enum Comparison {
        GT, LT, EQ, NE, GE, LE;
        public boolean matches(long left, long right) {
            return switch (this) {
                case GT -> left > right;
                case LT -> left < right;
                case EQ -> left == right;
                case NE -> left != right;
                case GE -> left >= right;
                case LE -> left <= right;
            };
        }
    }
    public enum Output { REDSTONE, LOGIC }
    public enum Action {
        REDSTONE, CHANNEL, BREAK, PLACE, DISPENSE, DROP;
        public boolean worldAction() { return this != REDSTONE && this != CHANNEL; }
        public boolean batch() { return this == DISPENSE || this == DROP; }
    }
    public record Supply(ResourceFilter items, ResourceFilter fluids) implements Setting {
        public Supply(ResourceFilter items) { this(items, ResourceFilter.EMPTY); }
        public Supply {
            Objects.requireNonNull(items);
            Objects.requireNonNull(fluids);
            if (!items.supports(ValueType.ITEM_AMOUNT) || !fluids.supports(ValueType.FLUID_AMOUNT_MB))
                throw new IllegalArgumentException("RESOURCE_FILTER");
        }
        @Override public Mode mode() { return Mode.SUPPLY; }
    }

    public static DispatchWorkspace.Placement other(Setting setting) {
        return switch (setting) {
            case Detector d -> d.other();
            case Trigger t -> t.source();
            default -> null;
        };
    }

    public record Detector(Mode mode, Test test, ValueType resource, List<ResourceMark> marks, List<String> tags,
                           Comparison comparison, long threshold, DispatchWorkspace.Placement other,
                           Integer signal, boolean logic, int ticks) implements Setting {
        public Detector {
            Objects.requireNonNull(mode);
            Objects.requireNonNull(test);
            Objects.requireNonNull(comparison);
            marks = List.copyOf(marks);
            tags = List.copyOf(tags);
            if (marks.size() > 3 || tags.size() > 3 || ticks < 0 || ticks > 1200
                || signal != null && (signal < 0 || signal > 15) || threshold < 0)
                throw new IllegalArgumentException("LOGIC_LIMIT");
            if (!switch (mode) {
                case RESOURCE -> test == Test.AMOUNT && (resource == ValueType.ITEM_AMOUNT
                    || resource == ValueType.FLUID_AMOUNT_MB || resource == ValueType.CHEMICAL_AMOUNT);
                case DEVICE -> test == Test.FE || test == Test.ACTIVE;
                case STATE -> test == Test.DESTROYED || test == Test.MINING;
                case ENVIRONMENT -> switch (test) {
                    case TIME, DAY, NIGHT, SUNRISE, SUNSET, CLEAR, RAIN, THUNDER -> true;
                    default -> false;
                };
                case SAMPLE -> test == Test.FE || test == Test.ACTIVE || test == Test.AMOUNT && resource != null;
                case TRIGGER, SUPPLY -> false;
            }) throw new IllegalArgumentException("LOGIC_TEST");
            if (mode != Mode.RESOURCE && !(mode == Mode.SAMPLE && test == Test.AMOUNT) && (resource != null || !marks.isEmpty() || !tags.isEmpty())
                || marks.stream().anyMatch(mark -> !mark.supports(resource))
                || tags.stream().anyMatch(tag -> tag.length() > 128 || ResourceLocation.tryParse(tag) == null)
                || other != null && (other.endpointId() == null || mode == Mode.STATE || mode == Mode.ENVIRONMENT)
                || test == Test.TIME && threshold >= 24000
                || (test == Test.ACTIVE || test == Test.DESTROYED || test == Test.MINING
                    || mode == Mode.ENVIRONMENT && test != Test.TIME) && threshold > 1)
                throw new IllegalArgumentException("LOGIC_INPUT");
        }
    }

    public record Trigger(DispatchWorkspace.Placement source, Output output, int resourceChannel, long amount, long unit,
                          Action action, DispatchWorkspace.Placement supply, boolean stopWhenOccupied,
                          int interval, long batchSize, boolean redstoneClock) implements Setting {
        public static final int MAX_INTERVAL = 1200;
        public static final int MAX_BATCH = 192;
        public Trigger(DispatchWorkspace.Placement source, Output output, int resourceChannel, long amount, long unit,
                       Action action, DispatchWorkspace.Placement supply, boolean stopWhenOccupied, int interval, long batchSize) {
            this(source, output, resourceChannel, amount, unit, action, supply, stopWhenOccupied, interval, batchSize, false);
        }
        public Trigger(DispatchWorkspace.Placement source, Output output, int resourceChannel, long amount, long unit,
                       Action action, DispatchWorkspace.Placement supply, boolean stopWhenOccupied) {
            this(source, output, resourceChannel, amount, unit, action, supply, stopWhenOccupied, -1, 1);
        }
        public Trigger(DispatchWorkspace.Placement source, Output output, int resourceChannel, long amount, long unit) {
            this(source, output, resourceChannel, amount, unit, resourceChannel == 0 ? Action.REDSTONE : Action.CHANNEL, null, true);
        }
        public Trigger(DispatchWorkspace.Placement source, Output output, int resourceChannel, long amount) {
            this(source, output, resourceChannel, amount, 1);
        }
        public Trigger {
            Objects.requireNonNull(output);
            Objects.requireNonNull(action);
            if (interval < -1 || interval > MAX_INTERVAL || !action.worldAction() && interval != -1
                || redstoneClock && (!action.worldAction() || output != Output.REDSTONE)
                || batchSize < 1 || batchSize > MAX_BATCH || !action.batch() && batchSize != 1
                || action.batch() && !DispatchWorkspace.units(DispatchWorkspace.ChannelKind.ITEM).contains(unit))
                throw new IllegalArgumentException("LOGIC_ACTION_INTERVAL");
            if ((action == Action.CHANNEL) != (resourceChannel > 0) || supply != null && supply.endpointId() == null
                || (action == Action.PLACE || action == Action.DISPENSE || action == Action.DROP) != (supply != null))
                throw new IllegalArgumentException("LOGIC_ACTION");
            if (source == null && output != Output.REDSTONE || source != null && source.endpointId() == null
                || unit <= 0 || resourceChannel < 0 || resourceChannel > DispatchWorkspace.CHANNEL_COUNT
                || resourceChannel == 0 && (amount != 0 || action == Action.REDSTONE && output != Output.REDSTONE) || resourceChannel > 0 && amount < 1)
                throw new IllegalArgumentException("LOGIC_TRIGGER");
        }
        @Override public Mode mode() { return Mode.TRIGGER; }
    }
    public sealed interface Setting permits Detector, Trigger, Supply { Mode mode(); }

    public static DispatchWorkspace.Placement moved(DispatchWorkspace.Placement cell, int channel) {
        return cell == null ? null : new DispatchWorkspace.Placement(channel, cell.endpointId(), cell.face());
    }

    public static final String SIGNAL_PREFIX = "zhizi:logic/";
    static String selector(DispatchWorkspace.Placement cell) {
        return SIGNAL_PREFIX + cell.channel() + "/" + cell.face();
    }
    public static DispatchWorkspace.Placement signalCell(java.util.UUID endpoint, String selector) {
        if (!selector.startsWith(SIGNAL_PREFIX)) return null;
        var path = selector.substring(SIGNAL_PREFIX.length()).split("/", 2);
        if (path.length != 2 || !DispatchWorkspace.FACES.contains(path[1]) && !DispatchWorkspace.MAIN_NETWORK.equals(path[1])) return null;
        try { return new DispatchWorkspace.Placement(Integer.parseInt(path[0]), endpoint, path[1]); }
        catch (IllegalArgumentException invalid) { return null; }
    }

    public static Setting copied(Setting setting, int channel) {
        return switch (setting) {
            case Detector d -> new Detector(d.mode(), d.test(), d.resource(), d.marks(), d.tags(), d.comparison(),
                d.threshold(), moved(d.other(), channel), d.signal(), d.logic(), d.ticks());
            case Trigger t -> new Trigger(moved(t.source(), channel), t.output(), t.resourceChannel(), t.amount(), t.unit(),
                t.action(), moved(t.supply(), channel), t.stopWhenOccupied(), t.interval(), t.batchSize(), t.redstoneClock());
            case Supply supply -> supply;
        };
    }
}
