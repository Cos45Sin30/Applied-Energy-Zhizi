package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.config.ExecutionLimits;
import cn.blockforge.zhizi.item.DispatchCardItem.Content;
import java.util.*;

/** Builds a transient plan from the cards currently in the dispatcher inventory. */
public final class CardProgram {
    private CardProgram() {}

    public static Optional<ProgramValidator.CompiledPlan> compile(Program source, UUID dispatcher,
            Map<UUID, Content> cards, boolean legacy) {
        var configured = source.workspace();
        var variables = new ArrayList<Program.Variable>();
        var rules = new ArrayList<Program.Rule>();
        var placements = new HashMap<UUID, DispatchWorkspace.Placement>();
        var ports = new HashMap<>(configured.ports());
        var legacyCells = new HashSet<>(configured.placements().values());
        if (legacy) {
            for (var placement : legacyCells) {
                if (placement.endpointId() == null)
                    ports.keySet().removeIf(cell -> cell.channel() == placement.channel() && ports.get(cell).card() == null);
            }
        }
        if (!legacy) {
            variables.addAll(source.variables());
            rules.addAll(source.rules());
            placements.putAll(configured.placements());
        }
        var validator = new LogicValidator();
        var catalog = ProgramValidator.Catalog.standard(dispatcher);
        for (var card : cards.values()) {
            if (card.variable() == null || variables.stream().anyMatch(v -> v.id().equals(card.id()))) continue;
            var dependencies = new LinkedHashMap<UUID, Program.Variable>();
            collect(card.variable(), cards, dependencies);
            var standalone = new Program(1, source.programId(), source.revision(), true,
                List.copyOf(dependencies.values()), List.of());
            if (validator.validate(standalone, catalog, ExecutionLimits.DEFAULT).plan().isPresent()) variables.add(card.variable());
        }
        var gates = new HashMap<DispatchWorkspace.Placement, Program.Rule>();
        var validated = new HashMap<UUID, Optional<Program.Rule>>();
        for (var entry : configured.ports().entrySet()) {
            var cell = entry.getKey();
            var port = entry.getValue();
            if (port.card() == null) {
                if (legacy && legacyCells.contains(cell)) ports.remove(cell);
                continue;
            }
            var gate = validated.computeIfAbsent(port.card(), card ->
                validateGate(cards.get(card), source, variables, validator, catalog));
            if (gate.isPresent()) gates.put(cell, gate.get());
            else ports.remove(cell);
        }
        var program = new Program(1, source.programId(), source.revision(), source.enabled(), variables, rules,
            new DispatchWorkspace(configured.channels(), placements, ports, configured.devices(), configured.logic()));
        return validator.validate(program, catalog, ExecutionLimits.DEFAULT, gates).plan();
    }

    private static Optional<Program.Rule> validateGate(Content card, Program source, List<Program.Variable> variables,
            LogicValidator validator, ProgramValidator.Catalog catalog) {
        if (card == null) return Optional.empty();
        var rule = card.rule();
        if (rule == null && card.variable().type() == ValueType.BOOL) {
            UUID gateId = UUID.nameUUIDFromBytes((card.id() + ":gate").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            UUID conditionId = UUID.nameUUIDFromBytes((card.id() + ":ref").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            rule = new Program.Rule(gateId, card.name(), true, 0,
                new Program.Reference(conditionId, card.id()), List.of());
        }
        if (rule == null || !rule.enabled()) return Optional.empty();
        var standalone = new Program(1, source.programId(), source.revision(), true, variables, List.of(rule));
        return validator.validate(standalone, catalog, ExecutionLimits.DEFAULT).plan().isPresent()
            ? Optional.of(rule) : Optional.empty();
    }

    private static void collect(Program.Variable value, Map<UUID, Content> cards,
            Map<UUID, Program.Variable> dependencies) {
        if (dependencies.putIfAbsent(value.id(), value) == null) collect(value.definition(), cards, dependencies);
    }

    public static List<Program.Variable> dependencies(Program.Expression expression, Map<UUID, Content> cards) {
        var dependencies = new LinkedHashMap<UUID, Program.Variable>();
        collect(expression, cards, dependencies);
        return List.copyOf(dependencies.values());
    }

    private static void collect(Program.Expression expression, Map<UUID, Content> cards,
            Map<UUID, Program.Variable> dependencies) {
        if (expression instanceof Program.Reference reference) {
            var card = cards.get(reference.variableId());
            if (card != null && card.variable() != null) collect(card.variable(), cards, dependencies);
        } else if (expression instanceof Program.Operation operation) {
            operation.arguments().forEach(argument -> collect(argument, cards, dependencies));
        }
    }
}
