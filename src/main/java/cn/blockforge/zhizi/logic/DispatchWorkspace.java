package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/** The controller's logical channels, saved atomically with its rules and variables. */
public record DispatchWorkspace(Map<Integer, Channel> channels, Map<UUID, Placement> placements,
                                Map<Placement, Port> ports, Map<UUID, DeviceDirections> devices,
                                Map<Placement, LogicChannel.Setting> logic) {
    public static final int CHANNEL_COUNT = 15;
    public static final String BASE_FACE = "north";
    public static final String MAIN_NETWORK = "me";
    public static final DispatchWorkspace EMPTY = new DispatchWorkspace(Map.of(), Map.of());
    public static final Set<String> FACES = Set.of("up", "down", "front", "back", "left", "right", "n", "s", "e", "w", BASE_FACE);

    public DispatchWorkspace(Map<Integer, Channel> channels, Map<UUID, Placement> placements) {
        this(channels, placements, Map.of(), Map.of());
    }

    public DispatchWorkspace(Map<Integer, Channel> channels, Map<UUID, Placement> placements,
                             Map<Placement, Port> ports, Map<UUID, DeviceDirections> devices) {
        this(channels, placements, ports, devices, Map.of());
    }

    public DispatchWorkspace {
        channels = Map.copyOf(channels);
        placements = Map.copyOf(placements);
        ports = Map.copyOf(ports);
        devices = Map.copyOf(devices);
        logic = Map.copyOf(logic);
        if (logic.size() > 64) throw new IllegalArgumentException("LOGIC_LIMIT");
        for (var entry : logic.entrySet()) {
            var cell = entry.getKey();
            var setting = entry.getValue();
            var channel = channels.get(cell.channel());
            var related = LogicChannel.other(setting);
            if (cell.endpointId() == null || channel == null || channel.kind() != ChannelKind.LOGIC
                || MAIN_NETWORK.equals(cell.face()) && (setting.mode() == LogicChannel.Mode.ENVIRONMENT
                    || setting.mode() == LogicChannel.Mode.STATE
                    || setting instanceof LogicChannel.Trigger mainTrigger && mainTrigger.action() != LogicChannel.Action.CHANNEL)
                || related != null && (related.channel() != cell.channel() || related.equals(cell))
                || setting instanceof LogicChannel.Trigger trigger && (trigger.resourceChannel() == cell.channel()
                    || trigger.supply() != null && (trigger.supply().channel() != cell.channel()
                        || trigger.supply().equals(cell))))
                throw new IllegalArgumentException("LOGIC_CELL");
        }
        if (placements.size() > 128 || ports.size() > 128 || devices.size() > 256) throw new IllegalArgumentException("WORKSPACE_LIMIT");
        for (int number : channels.keySet()) validateChannel(number);
        for (var entry : ports.entrySet()) {
            if (entry.getKey().endpointId() == null) throw new IllegalArgumentException("WORKSPACE_PORT");
            var channel = channels.get(entry.getKey().channel());
            if (channel == null || channel.kind() == null || !entry.getValue().supports(channel.kind())
                || MAIN_NETWORK.equals(entry.getKey().face()) && !channel.kind().supportsMe())
                throw new IllegalArgumentException("WORKSPACE_PORT_TYPE");
        }
    }

    public enum ChannelKind {
        ITEM(ValueType.ITEM_AMOUNT), FLUID(ValueType.FLUID_AMOUNT_MB), ENERGY(ValueType.FE_AMOUNT), CHEMICAL(ValueType.CHEMICAL_AMOUNT), REDSTONE(ValueType.REDSTONE_LEVEL), LOGIC(ValueType.BOOL), SOURCE(ValueType.SOURCE_AMOUNT), MANA(ValueType.MANA_AMOUNT);
        private final ValueType type;
        ChannelKind(ValueType type) { this.type = type; }
        public ValueType type() { return type; }
        public boolean filterable() { return this == ITEM || this == FLUID || this == CHEMICAL; }
        public boolean supportsMe() { return filterable() || this == SOURCE || this == MANA; }
    }
    public static java.util.List<Long> units(ChannelKind kind) {
        return switch (kind) {
            case ITEM -> java.util.List.of(1L, 32L, 64L, 128L, 192L);
            case FLUID, CHEMICAL, ENERGY, SOURCE, MANA -> java.util.List.of(1L, 1_000L, 1_000_000L);
            case REDSTONE, LOGIC -> java.util.List.of(1L);
        };
    }

    public enum IoMode { OFF, EXTRACT, INSERT }
    public record Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card, Integer signalLevel,
                       ResourceFilter additional, boolean redstoneDispatch, RouteLink route, Long mainInsertLimit,
                       Boolean tagOutput) {
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card, Integer signalLevel,
                    ResourceFilter additional, boolean redstoneDispatch, RouteLink route, Long mainInsertLimit) {
            this(mode, mark, amount, retain, priority, unit, card, signalLevel, additional, redstoneDispatch, route, mainInsertLimit, null);
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card, Integer signalLevel,
                    ResourceFilter additional, boolean redstoneDispatch, RouteLink route) {
            this(mode, mark, amount, retain, priority, unit, card, signalLevel, additional, redstoneDispatch, route, null);
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card, Integer signalLevel,
                    ResourceFilter additional, boolean redstoneDispatch) {
            this(mode, mark, amount, retain, priority, unit, card, signalLevel, additional, redstoneDispatch, null);
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card, Integer signalLevel,
                    ResourceFilter additional) {
            this(mode, mark, amount, retain, priority, unit, card, signalLevel, additional, false);
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card, Integer signalLevel) {
            this(mode, mark, amount, retain, priority, unit, card, signalLevel, ResourceFilter.EMPTY);
        }
        public ResourceFilter filter() {
            return Boolean.FALSE.equals(tagOutput) ? ResourceFilter.EMPTY : configuredFilter();
        }
        public ResourceFilter configuredFilter() {
            return mark == null ? additional : additional.withMark(mark);
        }
        public boolean taggedOutput() {
            return tagOutput == null ? !configuredFilter().empty() : tagOutput;
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit, UUID card) {
            this(mode, mark, amount, retain, priority, unit, card, null);
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority, long unit) {
            this(mode, mark, amount, retain, priority, unit, null);
        }
        public Port withCard(UUID id) {
            return new Port(mode, mark, amount, retain, priority, unit, id, signalLevel, additional, redstoneDispatch, route, mainInsertLimit, tagOutput);
        }
        public Port withRoute(RouteLink link) {
            return new Port(mode, mark, amount, retain, priority, unit, card, signalLevel, additional, redstoneDispatch, link, mainInsertLimit, tagOutput);
        }
        public Port(IoMode mode, ResourceMark mark, long amount, long retain, int priority) {
            this(mode, mark, amount, retain, priority, 1);
        }
        public Port {
            Objects.requireNonNull(mode);
            Objects.requireNonNull(additional);
            if (tagOutput != null && mode != IoMode.EXTRACT) throw new IllegalArgumentException("WORKSPACE_OUTPUT_MODE");
            if (mark != null && additional.marks().size() >= ResourceFilter.MAX_GROUPS)
                throw new IllegalArgumentException("RESOURCE_FILTER");
            if (redstoneDispatch && mode != IoMode.INSERT) throw new IllegalArgumentException("WORKSPACE_REDSTONE_GATE");
            if (amount < 0 || retain < 0 || unit <= 0) throw new IllegalArgumentException("WORKSPACE_AMOUNT");
            if (mainInsertLimit != null && (mainInsertLimit <= 0 || mode != IoMode.INSERT))
                throw new IllegalArgumentException("WORKSPACE_AMOUNT");
            if (route != null && !route.additionalBlocks().isEmpty() && mode != IoMode.INSERT)
                throw new IllegalArgumentException("SFM_ROUTE");
        }
        public boolean supports(ChannelKind kind) {
            if (kind == ChannelKind.LOGIC || route != null && kind == ChannelKind.REDSTONE) return false;
            if (!kind.filterable() && tagOutput != null) return false;
            if (mode == IoMode.OFF) return true;
            if (kind == ChannelKind.REDSTONE) return !redstoneDispatch && filter().empty() && amount <= 15 && retain < Program.DEFAULT_INTERVAL_TICKS
                && (signalLevel == null || mode == IoMode.INSERT && signalLevel >= 0 && signalLevel <= 15);
            if (signalLevel != null || !kind.filterable() && !configuredFilter().empty()) return false;
            return amount > 0 && units(kind).contains(unit) && filter().supports(kind.type());
        }
    }
    public record RouteLink(int block, String label, int interval, int outputLine, boolean sharedInput,
                            List<Integer> additionalBlocks) {
        public RouteLink(int block, String label, int interval, int outputLine, boolean sharedInput) {
            this(block, label, interval, outputLine, sharedInput, List.of());
        }

        public RouteLink(int block, String label, int interval) {
            this(block, label, interval, 0);
        }

        public RouteLink(int block, String label, int interval, int outputLine) {
            this(block, label, interval, outputLine, false);
        }

        public RouteLink {
            Objects.requireNonNull(label);
            additionalBlocks = additionalBlocks.stream().distinct().sorted().toList();
            if (block < 1 || block > 100 || label.isBlank() || label.length() > 64
                || label.codePoints().anyMatch(Character::isISOControl) || interval < 1 || interval > 1200
                || outputLine < 0 || outputLine > 100 || outputLine != 0 && outputLine <= block
                || additionalBlocks.stream().anyMatch(line -> line < 1 || line == block || line >= outputLine))
                throw new IllegalArgumentException("SFM_ROUTE");
        }

        public boolean accepts(int sourceBlock) {
            return block == sourceBlock || additionalBlocks.contains(sourceBlock);
        }

        public boolean sharesRoute(RouteLink other) {
            return accepts(other.block) || other.accepts(block)
                || additionalBlocks.stream().anyMatch(other.additionalBlocks::contains);
        }

        public RouteLink withBlock(int sourceBlock) {
            if (accepts(sourceBlock)) return this;
            var joined = new java.util.ArrayList<>(additionalBlocks);
            joined.add(sourceBlock);
            return new RouteLink(block, label, interval, outputLine, sharedInput, joined);
        }

        public RouteLink withoutBlock(int sourceBlock) {
            var kept = new java.util.ArrayList<>(additionalBlocks);
            kept.remove(Integer.valueOf(sourceBlock));
            if (block != sourceBlock) return new RouteLink(block, label, interval, outputLine, sharedInput, kept);
            return kept.isEmpty() ? null : new RouteLink(kept.removeFirst(), label, interval, outputLine, sharedInput, kept);
        }
    }

    public record DeviceDirections(String defaultFace, Set<String> addedFaces) {
        public static final DeviceDirections DEFAULT = new DeviceDirections(BASE_FACE, Set.of());
        public DeviceDirections {
            addedFaces = Set.copyOf(addedFaces);
            if (!FACES.contains(defaultFace) || addedFaces.contains(BASE_FACE) || !FACES.containsAll(addedFaces))
                throw new IllegalArgumentException("WORKSPACE_FACE");
        }
    }
    public record Channel(String name, boolean enabled, ChannelKind kind, boolean orderedOutputs, int interval, long unit) {
        public Channel(String name, boolean enabled, ChannelKind kind, boolean orderedOutputs, int interval) {
            this(name, enabled, kind, orderedOutputs, interval, 1);
        }
        public Channel(String name, boolean enabled, ChannelKind kind, boolean orderedOutputs) {
            this(name, enabled, kind, orderedOutputs, Program.DEFAULT_INTERVAL_TICKS);
        }
        public Channel(String name, boolean enabled) { this(name, enabled, null); }
        public Channel(String name, boolean enabled, ChannelKind kind) { this(name, enabled, kind, false); }
        public Channel {
            Objects.requireNonNull(name);
            if (kind == null ? unit != 1 : !units(kind).contains(unit)) throw new IllegalArgumentException("WORKSPACE_AMOUNT");
            if (interval < 1 || interval > 1200) throw new IllegalArgumentException("INVALID_INTERVAL");
            if (name.length() > 64 || name.codePoints().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("CHANNEL_NAME");
            }
        }
    }

    public record Placement(int channel, UUID endpointId, String face) {
        public Placement {
            validateChannel(channel);
            if ((endpointId == null) != (face == null) || face != null && !FACES.contains(face) && !MAIN_NETWORK.equals(face)) {
                throw new IllegalArgumentException("WORKSPACE_FACE");
            }
        }
    }

    private static void validateChannel(int number) {
        if (number < 1 || number > CHANNEL_COUNT) throw new IllegalArgumentException("WORKSPACE_CHANNEL");
    }

    public Channel channel(int number) {
        return channels.getOrDefault(number, new Channel("", true));
    }

    public boolean ruleEnabled(UUID id) {
        var placement = placements.get(id);
        return placement == null || channel(placement.channel()).enabled();
    }

    public boolean acceptsRule(Program.Rule rule) {
        var placement = placements.get(rule.id());
        if (placement == null) return true;
        var kind = channel(placement.channel()).kind();
        if (kind == null) return true;
        return rule.actions().stream().allMatch(action -> action instanceof Program.Transfer transfer
            ? transfer.amountType() == kind.type() : kind == ChannelKind.REDSTONE);
    }

    public DispatchWorkspace place(UUID id, Placement placement) {
        if (placement == null) return this;
        var next = new HashMap<>(placements);
        next.put(id, placement);
        return new DispatchWorkspace(channels, next, ports, devices, logic);
    }

    public DispatchWorkspace remove(UUID id) {
        if (!placements.containsKey(id)) return this;
        var next = new HashMap<>(placements);
        next.remove(id);
        return new DispatchWorkspace(channels, next, ports, devices, logic);
    }

    public DispatchWorkspace setChannel(int number, Channel channel) {
        validateChannel(number);
        var next = new HashMap<>(channels);
        next.put(number, channel);
        var retained = new HashMap<>(ports);
        if (channel(number).kind() != channel.kind()) retained.keySet().removeIf(cell -> cell.channel() == number);
        var logicCells = new HashMap<>(logic);
        if (channel.kind() != ChannelKind.LOGIC) logicCells.keySet().removeIf(cell -> cell.channel() == number);
        return new DispatchWorkspace(next, placements, retained, devices, logicCells);
    }

    public boolean configured(int channel) {
        validateChannel(channel);
        return channels.containsKey(channel) || logic.keySet().stream().anyMatch(cell -> cell.channel() == channel)
            || ports.keySet().stream().anyMatch(cell -> cell.channel() == channel)
            || placements.values().stream().anyMatch(cell -> cell.channel() == channel);
    }

    public DispatchWorkspace deleteChannel(int channel) {
        validateChannel(channel);
        var remainingChannels = new HashMap<>(channels);
        remainingChannels.remove(channel);
        var remainingPlacements = new HashMap<>(placements);
        remainingPlacements.values().removeIf(cell -> cell.channel() == channel);
        var remainingPorts = new HashMap<>(ports);
        remainingPorts.keySet().removeIf(cell -> cell.channel() == channel);
        var remainingLogic = new HashMap<>(logic);
        remainingLogic.keySet().removeIf(cell -> cell.channel() == channel);
        return new DispatchWorkspace(remainingChannels, remainingPlacements, remainingPorts, devices, remainingLogic);
    }

    public DispatchWorkspace copyChannel(int source, int destination) {
        if (!configured(source) || configured(destination)) throw new IllegalArgumentException("CHANNEL_NOT_EMPTY");
        var copied = new HashMap<>(channels);
        copied.put(destination, channel(source));
        var copiedPorts = new HashMap<>(ports);
        ports.forEach((cell, port) -> {
            if (cell.channel() == source) copiedPorts.put(new Placement(destination, cell.endpointId(), cell.face()), port);
        });
        var copiedLogic = new HashMap<>(logic);
        logic.forEach((cell, value) -> {
            if (cell.channel() == source) copiedLogic.put(LogicChannel.moved(cell, destination), LogicChannel.copied(value, destination));
        });
        return new DispatchWorkspace(copied, placements, copiedPorts, devices, copiedLogic);
    }

    public boolean faceEnabled(Placement cell) {
        return MAIN_NETWORK.equals(cell.face()) || BASE_FACE.equals(cell.face())
            || directions(cell.endpointId()).addedFaces().contains(cell.face());
    }

    public Port port(Placement cell) { return ports.get(cell); }

    public DeviceDirections directions(UUID endpoint) { return devices.getOrDefault(endpoint, DeviceDirections.DEFAULT); }

    public EndpointRef endpoint(Placement cell) {
        if (MAIN_NETWORK.equals(cell.face())) return new EndpointRef.Me(cell.endpointId());
        String face = BASE_FACE.equals(cell.face()) ? directions(cell.endpointId()).defaultFace() : cell.face();
        // The legacy default row key is "north". Unconfigured rows follow the interface contact.
        return new EndpointRef.Interface(cell.endpointId(), BASE_FACE.equals(face) ? null
            : EndpointRef.Face.valueOf(face.toUpperCase(java.util.Locale.ROOT)));
    }

    public DispatchWorkspace setPort(Placement cell, Port port) {
        if (port != null && (port.mainInsertLimit() != null || port.additional().limited()) && !MAIN_NETWORK.equals(cell.face()))
            throw new IllegalArgumentException("WORKSPACE_AMOUNT");
        var next = new HashMap<>(ports);
        if (port == null || port.mode() == IoMode.OFF) next.remove(cell);
        else next.put(cell, port);
        return new DispatchWorkspace(channels, placements, next, devices, logic);
    }

    public DispatchWorkspace setLogic(Placement cell, LogicChannel.Setting setting) {
        var next = new HashMap<>(logic);
        if (setting == null) next.remove(cell);
        else next.put(cell, setting);
        return new DispatchWorkspace(channels, placements, ports, devices, next);
    }

    public DispatchWorkspace setDirections(UUID endpoint, DeviceDirections directions) {
        var next = new HashMap<>(devices);
        if (directions.equals(DeviceDirections.DEFAULT)) next.remove(endpoint);
        else next.put(endpoint, directions);
        return new DispatchWorkspace(channels, placements, ports, next, logic);
    }
}
