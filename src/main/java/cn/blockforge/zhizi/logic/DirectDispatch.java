package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Compiles connector settings into the same bounded actions used by saved programs. */
final class DirectDispatch {
    private DirectDispatch() {}

    private record GatedTargets(Program.Expression condition, Map<EndpointRef, DispatchWorkspace.Placement> cells) {}

    static List<Program.Rule> rules(Program program, Map<DispatchWorkspace.Placement, Program.Rule> cardConditions) {
        return rules(program, cardConditions, null);
    }

    static List<Program.Rule> rules(Program program, Map<DispatchWorkspace.Placement, Program.Rule> cardConditions, UUID dispatcher) {
        return rules(program, cardConditions, dispatcher, new java.util.HashMap<>());
    }

    static List<Program.Rule> rules(Program program, Map<DispatchWorkspace.Placement, Program.Rule> cardConditions,
            UUID dispatcher, Map<UUID, ProgramValidator.TransferCells> transferCells) {
        var workspace = program.workspace();
        boolean useDispatcherSignal = dispatcher != null;
        var result = new ArrayList<>(program.rules());
        var cellConditions = new java.util.HashMap<DispatchWorkspace.Placement, Program.Rule>();
        for (var rule : program.rules()) {
            var placement = workspace.placements().get(rule.id());
            if (placement != null && rule.actions().isEmpty()) cellConditions.put(placement, rule);
        }
        cellConditions.putAll(cardConditions);
        var triggers = new java.util.HashMap<DispatchWorkspace.Placement, Map.Entry<DispatchWorkspace.Placement, LogicChannel.Trigger>>();
        workspace.logic().entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().toString())).forEach(entry -> {
            var cell = entry.getKey();
            if (!workspace.channel(cell.channel()).enabled() || !workspace.faceEnabled(cell)
                || !(entry.getValue() instanceof LogicChannel.Trigger trigger)) return;
            if (trigger.action() == LogicChannel.Action.REDSTONE) {
                result.add(logicRedstone(program, cell));
            } else if (trigger.action() == LogicChannel.Action.CHANNEL) {
                var resource = LogicChannel.moved(cell, trigger.resourceChannel());
                if (workspace.port(resource) != null) triggers.putIfAbsent(resource, Map.entry(cell, trigger));
            }
        });
        for (int number = 1; number <= DispatchWorkspace.CHANNEL_COUNT; number++) {
            var channel = workspace.channel(number);
            if (!channel.enabled() || channel.kind() == null || channel.kind() == DispatchWorkspace.ChannelKind.LOGIC) continue;
            int column = number;
            var ports = workspace.ports().entrySet().stream()
                .filter(e -> e.getKey().channel() == column)
                .filter(e -> workspace.faceEnabled(e.getKey()))
                .sorted(Comparator.<Map.Entry<DispatchWorkspace.Placement,DispatchWorkspace.Port>>comparingInt(e -> e.getValue().priority())
                    .reversed().thenComparing(e -> e.getKey().toString())).toList();
            var inputs = ports.stream().filter(e -> e.getValue().mode() == DispatchWorkspace.IoMode.EXTRACT).toList();
            var outputs = ports.stream().filter(e -> e.getValue().mode() == DispatchWorkspace.IoMode.INSERT).toList();
            if (inputs.isEmpty() || outputs.isEmpty()) continue;
            if (channel.kind() == DispatchWorkspace.ChannelKind.REDSTONE) {
                for (var output : outputs) {
                    var rule = cellConditions.get(output.getKey());
                    if (rule == null || rule.enabled())
                        result.add(redstone(program, inputs, output, rule, cellConditions));
                }
            } else {
                for (var input : inputs) {
                    var sourceFilter = input.getValue().filter();
                    if (Boolean.TRUE.equals(input.getValue().tagOutput()) && sourceFilter.empty()) continue;
                    var route = input.getValue().route();
                    var from = workspace.endpoint(input.getKey());
                    var sourceRule = cellConditions.get(input.getKey());
                    if (sourceRule != null && !sourceRule.enabled()) continue;
                    var sourceTrigger = triggers.get(input.getKey());
                    var unconditional = new LinkedHashMap<EndpointRef, DispatchWorkspace.Placement>();
                    GatedTargets gated = null;
                    for (var output : outputs) {
                        var targetRoute = output.getValue().route();
                        if (route == null ? targetRoute != null : targetRoute == null || !targetRoute.accepts(route.block())) continue;
                        boolean orderedStatement = targetRoute != null && targetRoute.outputLine() != 0;
                        var targetFilter = output.getValue().filter();
                        if (targetFilter.equals(sourceFilter)) targetFilter = ResourceFilter.EMPTY;
                        if (route == null && !Boolean.FALSE.equals(input.getValue().tagOutput())
                            && sourceFilter.empty() && targetFilter.empty() && !channel.orderedOutputs()
                            && !output.getValue().redstoneDispatch() && channel.kind() != DispatchWorkspace.ChannelKind.ENERGY) continue;
                        var to = workspace.endpoint(output.getKey());
                        if (from.equals(to)) continue;
                        var targetRule = cellConditions.get(output.getKey());
                        var targetTrigger = triggers.get(output.getKey());
                        boolean gatedOutput = output.getValue().redstoneDispatch();
                        if (gatedOutput && !useDispatcherSignal) continue;
                        var signalGate = gatedOutput ? dispatcherGate(program, input.getKey(), output.getKey(), dispatcher) : null;
                        if (!orderedStatement && targetRule == null && targetTrigger == null && sourceTrigger == null && targetFilter.empty()) {
                            if (signalGate == null) {
                                unconditional.putIfAbsent(to, output.getKey());
                            } else {
                                if (gated == null) gated = new GatedTargets(signalGate, new LinkedHashMap<>());
                                gated.cells().putIfAbsent(to, output.getKey());
                            }
                        } else if (targetRule == null || targetRule.enabled()) {
                            result.add(transfer(program, channel, input, sourceFilter, targetFilter, from, Map.of(to, output.getKey()), sourceRule, targetRule,
                                sourceTrigger, targetTrigger, output.getKey().toString(), signalGate, transferCells));
                        }
                    }
                    if (gated != null) {
                        result.add(transfer(program, channel, input, sourceFilter, ResourceFilter.EMPTY, from, gated.cells(),
                            sourceRule, null, null, null, "dispatcher", gated.condition(), transferCells));
                    }
                    if (!unconditional.isEmpty()) {
                        result.add(transfer(program, channel, input, sourceFilter, ResourceFilter.EMPTY, from, unconditional,
                            sourceRule, null, null, null, "", null, transferCells));
                    }
                }
            }
        }
        return List.copyOf(result);
    }

    private static Program.Rule transfer(Program program, DispatchWorkspace.Channel channel,
            Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port> input, ResourceFilter sourceFilter, ResourceFilter targetFilter,
            EndpointRef from, Map<EndpointRef, DispatchWorkspace.Placement> destinations, Program.Rule sourceRule, Program.Rule targetRule,
            Map.Entry<DispatchWorkspace.Placement, LogicChannel.Trigger> sourceTrigger,
            Map.Entry<DispatchWorkspace.Placement, LogicChannel.Trigger> targetTrigger, String suffix, Program.Expression signalGate,
            Map<UUID, ProgramValidator.TransferCells> transferCells) {
        String root = program.programId() + ":port:" + input.getKey() + ":" + suffix;
        var type = channel.kind().type();
        var port = input.getValue();
        long amount = sourceTrigger == null ? port.amount() : sourceTrigger.getValue().amount();
        if (targetTrigger != null) amount = sourceTrigger == null ? targetTrigger.getValue().amount()
            : Math.min(amount, targetTrigger.getValue().amount());
        var move = new Program.Transfer(id(root, "action"), type, "",
            literal(root, "amount", type, amount), literal(root, "retain", type, port.retain()),
            List.of(from), List.copyOf(destinations.keySet()), -1, -1, port.priority(), null, sourceFilter, targetFilter,
            channel.orderedOutputs() || port.route() != null || from instanceof EndpointRef.Me
                || destinations.keySet().stream().anyMatch(EndpointRef.Me.class::isInstance));
        transferCells.put(move.id(), new ProgramValidator.TransferCells(input.getKey(), destinations));
        var condition = gate(root, sourceRule, targetRule);
        if (sourceTrigger != null) condition = new Program.Operation(id(root, "sourceTrigger"), Program.Operator.AND,
            List.of(logicRead(program, root, "sourceSignal", sourceTrigger.getKey(), ValueType.BOOL), condition));
        if (targetTrigger != null) condition = new Program.Operation(id(root, "targetTrigger"), Program.Operator.AND,
            List.of(logicRead(program, root, "targetSignal", targetTrigger.getKey(), ValueType.BOOL), condition));
        if (signalGate != null)
            condition = new Program.Operation(id(root, "redstone_gate"), Program.Operator.AND, List.of(signalGate, condition));
        boolean triggered = sourceTrigger != null || targetTrigger != null;
        var gateRule = sourceRule != null ? sourceRule : targetRule;
        int interval = port.route() == null ? channel.interval() : port.route().interval();
        var outputRoute = program.workspace().port(destinations.values().iterator().next()).route();
        // Script outputs run in source order, then try their registered inputs in declaration order.
        int priority = outputRoute != null && outputRoute.outputLine() != 0
            ? -101 * outputRoute.outputLine() - port.route().block() : port.priority();
        return new Program.Rule(id(root, "rule"), channel.name(), true, priority,
            signalGate != null ? 1 : gateRule == null ? interval : gateRule.intervalTicks(), condition, List.of(move),
            signalGate != null ? Program.Trigger.RISING : triggered ? Program.Trigger.LOGIC_LEVEL : gateRule == null ? Program.Trigger.LEVEL : gateRule.trigger());
    }

    private static Program.Expression gate(String root, Program.Rule source, Program.Rule target) {
        if (source == null && target == null) return new Program.Literal(id(root, "test"), ValueType.BOOL, true);
        if (source == null) return copy(root + ":target", target.condition());
        if (target == null) return copy(root + ":source", source.condition());
        return new Program.Operation(id(root, "both"), Program.Operator.AND,
            List.of(copy(root + ":source", source.condition()), copy(root + ":target", target.condition())));
    }

    private static Program.Expression copy(String root, Program.Expression value) {
        var key = id(root, value.id().toString());
        return switch (value) {
            case Program.Literal literal -> new Program.Literal(key, literal.type(), literal.value());
            case Program.Reference reference -> new Program.Reference(key, reference.variableId());
            case Program.Read read -> new Program.Read(key, read.endpoint(), read.type(), read.selector(), read.mark());
            case Program.Operation operation -> new Program.Operation(key, operation.operator(),
                operation.arguments().stream().map(argument -> copy(root, argument)).toList());
        };
    }

    private static Program.Rule logicRedstone(Program program, DispatchWorkspace.Placement cell) {
        String root = program.programId() + ":logic:" + cell;
        var endpoint = (EndpointRef.Interface) program.workspace().endpoint(cell);
        var signal = logicRead(program, root, "level", cell, ValueType.REDSTONE_LEVEL);
        var action = new Program.SetRedstone(id(root, "action"), endpoint.endpointId(), signal, 0, endpoint.face());
        return new Program.Rule(id(root, "rule"), "Logic", true, 0, 1,
            new Program.Literal(id(root, "test"), ValueType.BOOL, true), List.of(action), Program.Trigger.LOGIC_LEVEL);
    }

    private static Program.Read logicRead(Program program, String root, String field, DispatchWorkspace.Placement cell, ValueType type) {
        return new Program.Read(id(root, field), program.workspace().endpoint(cell), type, LogicChannel.selector(cell));
    }

    private static Program.Rule redstone(Program program,
            List<Map.Entry<DispatchWorkspace.Placement,DispatchWorkspace.Port>> inputs,
            Map.Entry<DispatchWorkspace.Placement,DispatchWorkspace.Port> output, Program.Rule rule,
            Map<DispatchWorkspace.Placement, Program.Rule> cellConditions) {
        String root = program.programId() + ":signal:" + output.getKey();
        var endpoint = (EndpointRef.Interface) program.workspace().endpoint(output.getKey());
        var level = redstoneLevel(program.workspace(), root, inputs, output, cellConditions);
        var action = new Program.SetRedstone(id(root, "action"), endpoint.endpointId(), signalWhen(root, rule, level), 0, endpoint.face());
        return new Program.Rule(id(root, "rule"), "Redstone", true, output.getValue().priority(),
            rule == null ? program.workspace().channel(output.getKey().channel()).interval() : rule.intervalTicks(),
            new Program.Literal(id(root, "test"), ValueType.BOOL, true), List.of(action));
    }

    private static Program.Expression dispatcherGate(Program program, DispatchWorkspace.Placement source,
            DispatchWorkspace.Placement target, UUID dispatcher) {
        String root = program.programId() + ":dispatcher-signal:" + source + ":" + target;
        return new Program.Read(id(root, "powered"), new EndpointRef.Me(dispatcher), ValueType.BOOL,
            Program.Read.DISPATCHER_REDSTONE_INPUT);
    }

    private static Program.Expression redstoneLevel(DispatchWorkspace ws, String root,
            List<Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port>> inputs,
            Map.Entry<DispatchWorkspace.Placement, DispatchWorkspace.Port> output,
            Map<DispatchWorkspace.Placement, Program.Rule> conditions) {
        var endpoint = (EndpointRef.Interface) ws.endpoint(output.getKey());
        var reads = new ArrayList<Program.Expression>();
        for (var input : inputs) {
            var source = (EndpointRef.Interface) ws.endpoint(input.getKey());
            var sourceRule = conditions.get(input.getKey());
            if (source.endpointId().equals(endpoint.endpointId())
                || sourceRule != null && !sourceRule.enabled()) continue;
            String key = root + ":source:" + input.getKey();
            var read = new Program.Read(id(key, "read"), source, ValueType.REDSTONE_LEVEL, "redstone");
            reads.add(signalWhen(key, sourceRule, read));
        }
        var level = reads.isEmpty() ? literal(root, "level", ValueType.REDSTONE_LEVEL, 0)
            : highestSignal(root, reads, 0, reads.size());
        if (output.getValue().signalLevel() == null) return level;
        var powered = new Program.Operation(id(root, "powered"), Program.Operator.GT,
            List.of(level, literal(root, "zero", ValueType.REDSTONE_LEVEL, 0)));
        return new Program.Operation(id(root, "fixed"), Program.Operator.SIGNAL_WHEN,
            List.of(powered, literal(root, "fixed_level", ValueType.REDSTONE_LEVEL, output.getValue().signalLevel())));
    }

    private static Program.Expression signalWhen(String root, Program.Rule rule, Program.Expression signal) {
        if (rule == null) return signal;
        return new Program.Operation(id(root, "when"), Program.Operator.SIGNAL_WHEN,
            List.of(copy(root + ":condition", rule.condition()), signal));
    }

    private static Program.Expression highestSignal(String root, List<Program.Expression> signals, int from, int to) {
        if (to - from == 1) return signals.get(from);
        int split = (from + to) / 2;
        return new Program.Operation(id(root, "max:" + from + ":" + to), Program.Operator.MAX_SIGNAL,
            List.of(highestSignal(root, signals, from, split), highestSignal(root, signals, split, to)));
    }

    private static Program.Literal literal(String root,String field,ValueType type,long value) {
        return new Program.Literal(id(root,field),type,value);
    }

    private static UUID id(String root,String field) {
        return UUID.nameUUIDFromBytes((root+":"+field).getBytes(StandardCharsets.UTF_8));
    }
}
