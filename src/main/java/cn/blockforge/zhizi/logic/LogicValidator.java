package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.config.ExecutionLimits;
import java.util.*;

/** Validates every branch, including disabled rules; never resolves a world resource. */
public final class LogicValidator implements ProgramValidator {
    public static final int MAX_NODES = 8192;
    public static final Comparator<Program.Rule> RULE_ORDER = Comparator.comparingInt(Program.Rule::priority)
        .reversed().thenComparing(r -> r.id().toString());
    @Override public Result validate(Program program, Catalog catalog, ExecutionLimits limits) {
        return validate(program, catalog, limits, Map.of());
    }
    Result validate(Program program, Catalog catalog, ExecutionLimits limits,
                    Map<DispatchWorkspace.Placement, Program.Rule> cellCards) {
        return new Validation(program, catalog, limits, cellCards).run();
    }
    private record Plan(Program source, Map<UUID, Program.Variable> variables,
                        Map<UUID, ValueType> expressionTypes, Map<UUID, String> expressionPaths,
                        List<Program.Rule> orderedRules, ExecutionLimits limits, UUID dispatcherId,
                        Map<UUID, TransferCells> transferCells) implements CompiledPlan {
        private Plan {
            variables = Map.copyOf(variables); expressionTypes = Map.copyOf(expressionTypes);
            expressionPaths = Map.copyOf(expressionPaths); orderedRules = List.copyOf(orderedRules);
            transferCells = Map.copyOf(transferCells);
        }
    }
    private static final class Validation {
        final Program p; final Catalog catalog; final ExecutionLimits limits;
        final Map<DispatchWorkspace.Placement, Program.Rule> cellCards;
        final List<Diagnostic> diagnostics = new ArrayList<>();
        final Map<UUID, Program.Variable> variables = new LinkedHashMap<>();
        final Map<UUID, Set<UUID>> dependencies = new HashMap<>();
        final Map<UUID, ValueType> types = new HashMap<>();
        final Map<UUID, String> paths = new HashMap<>(), variablePaths = new HashMap<>();
        final Set<UUID> identities = new HashSet<>();
        final Map<UUID, TransferCells> transferCells = new HashMap<>();
        List<Program.Rule> compiledRules=List.of();
        int nodes;
        Validation(Program p, Catalog catalog, ExecutionLimits limits, Map<DispatchWorkspace.Placement, Program.Rule> cellCards) {
            this.p = p; this.catalog = catalog; this.limits = limits; this.cellCards = cellCards;
        }
        void fail(String path, String code) {
            if (diagnostics.size() < 128) diagnostics.add(new Diagnostic(path, code, code));
        }
        boolean identity(UUID id, String path) {
            if (id == null) { fail(path, "MISSING_ID"); return false; }
            if (!identities.add(id)) { fail(path, "DUPLICATE_ID"); return false; }
            return true;
        }
        void text(String value, String path) { if (value == null || value.length() > 1024) fail(path, "STRING_LIMIT"); }
        void type(ValueType t, String path) {
            if (t == null) fail(path, "MISSING_TYPE");
            else if (!catalog.supports(t)) fail(path,
                t == ValueType.CHEMICAL_KEY || t == ValueType.CHEMICAL_AMOUNT ? "UNSUPPORTED_CHEMICAL" : "UNSUPPORTED_TYPE");
        }
        Result run() {
            if (p == null || catalog == null || limits == null) {
                fail("program", "INVALID_CONTEXT"); return result();
            }
            if (limits.astDepth() < 1 || limits.expressionSteps() < 1 || limits.capabilityCalls() < 0
                || limits.scannedSlots() < 0 || limits.variables() < 0
                || limits.rules() < 0 || limits.actionsPerRule() < 0 || limits.endpoints() < 1) {
                fail("limits", "INVALID_LIMITS"); return result();
            }
            if (p.schemaVersion() != 1) { fail("schemaVersion", "UNSUPPORTED_SCHEMA"); return result(); }
            identity(p.programId(), "programId");
            if (p.revision() < 0) fail("revision", "INVALID_REVISION");
            if (p.variables().size() > Math.min(64, limits.variables())) fail("variables", "VARIABLE_LIMIT");
            if (p.rules().size() > Math.min(64, limits.rules())) fail("rules", "RULE_LIMIT");
            if (!diagnostics.isEmpty()) return result();
            for (int i = 0; i < p.variables().size(); i++) {
                var v = p.variables().get(i); String path = "variables[" + i + "]";
                identity(v.id(), path + ".id"); text(v.name(), path + ".name"); type(v.type(), path + ".type");
                if (v.id() != null) {
                    variables.putIfAbsent(v.id(), v); dependencies.putIfAbsent(v.id(), new LinkedHashSet<>());
                    variablePaths.putIfAbsent(v.id(), path);
                }
            }
            for (int i = 0; i < p.variables().size(); i++) {
                var v = p.variables().get(i); String path = "variables[" + i + "].definition";
                expect(expression(v.definition(), path, 1, v.id()), v.type(), path);
            }
            for (var cell : p.workspace().ports().keySet()) {
                if (DispatchWorkspace.MAIN_NETWORK.equals(cell.face())) {
                    endpoint(p.workspace().endpoint(cell), p.workspace().channel(cell.channel()).kind().type(), "workspace.ports");
                }
            }
            compiledRules=DirectDispatch.rules(p, cellCards, catalog.dispatcherId(), transferCells);
            for (int i = 0; i < compiledRules.size(); i++) {
                var r = compiledRules.get(i); String path = "rules[" + i + "]";
                identity(r.id(), path + ".id"); text(r.name(), path + ".name");
                if (!p.workspace().acceptsRule(r)) fail(path + ".actions", "WORKSPACE_CHANNEL_TYPE");
                if (r.intervalTicks() < 1 || r.intervalTicks() > 1200) fail(path + ".intervalTicks", "INVALID_INTERVAL");
                expect(expression(r.condition(), path + ".condition", 1, null), ValueType.BOOL, path + ".condition");
                if (r.actions().size() > Math.min(16, limits.actionsPerRule())) { fail(path + ".actions", "ACTION_LIMIT"); continue; }
                for (int a = 0; a < r.actions().size(); a++) {
                    var current=r.actions().get(a);String actionPath=path+".actions["+a+"]";
                    if(current instanceof Program.SetRedstone signal && (signal.pulseTicks()<0||signal.pulseTicks()>1200
                        ||signal.pulseTicks()>0&&signal.pulseTicks()>=r.intervalTicks()))fail(actionPath+".pulseTicks","INVALID_PULSE_DURATION");
                    action(current,actionPath);
                }
            }
            Map<UUID, Integer> colors = new HashMap<>();
            for (UUID id : variables.keySet()) cycle(id, colors);
            if(diagnostics.isEmpty()) {
                var memo=new HashMap<UUID,Integer>();
                for(var v:p.variables()) checkExpanded(v.definition(),memo);
                for(var r:compiledRules) {
                    checkExpanded(r.condition(),memo);
                    for(var action:r.actions()) {
                        if(action instanceof Program.Transfer t){checkExpanded(t.amountPerRun(),memo);checkExpanded(t.retainAtSource(),memo);}
                        else if(action instanceof Program.SetRedstone rs)checkExpanded(rs.level(),memo);
                    }
                }
            }
            return result();
        }
        Result result() {
            if (!diagnostics.isEmpty()) return new Result(Optional.empty(), diagnostics);
            return new Result(Optional.of(new Plan(p, variables, types, paths,
                compiledRules.stream().sorted(RULE_ORDER).toList(), limits, catalog.dispatcherId(), transferCells)), List.of());
        }
        void expect(ValueType actual, ValueType expected, String path) {
            if (actual != null && expected != null && actual != expected) fail(path, "TYPE_MISMATCH");
        }
        ValueType expression(Program.Expression e, String path, int depth, UUID owner) {
            if (e == null) { fail(path, "MISSING_EXPRESSION"); return null; }
            if (depth > Math.min(32, limits.astDepth())) { fail(path, "DEPTH_LIMIT"); return null; }
            if (++nodes > MAX_NODES) { fail(path, "NODE_LIMIT"); return null; }
            if (!identity(e.id(), path + ".id")) return null;
            paths.put(e.id(), path);
            ValueType result = null;
            if (e instanceof Program.Literal l) {
                result = l.type(); type(result, path + ".type");
                if (!LogicValues.valid(result, l.value())) fail(path + ".value", "INVALID_LITERAL");
                if (result == ValueType.ENDPOINT_REF && l.value() instanceof EndpointRef ref) endpoint(ref, null, path + ".value");
            } else if (e instanceof Program.Reference ref) {
                var target = variables.get(ref.variableId());
                if (target == null) fail(path + ".variableId", "UNKNOWN_VARIABLE");
                else {
                    result = target.type();
                    if (owner != null) dependencies.get(owner).add(ref.variableId());
                }
            } else if (e instanceof Program.Read r) {
                result = r.type(); type(result, path + ".type"); text(r.selector(), path + ".selector");
                if(r.mark()!=null&&!r.mark().supports(r.type()))fail(path+".mark","RESOURCE_MARK_TYPE_MISMATCH");
                if (Program.Read.DISPATCHER_REDSTONE_INPUT.equals(r.selector())) {
                    if (!r.isDispatcherRedstoneInput())
                        fail(path, "INVALID_DISPATCHER_REDSTONE_READ");
                    endpoint(r.endpoint(), null, path + ".endpoint");
                } else endpoint(r.endpoint(), result, path + ".endpoint");
            } else if (e instanceof Program.Operation op) {
                if (op.operator() == null) { fail(path + ".operator", "UNKNOWN_OPERATOR"); return null; }
                int required = op.operator() == Program.Operator.NOT ? 1 : 2;
                if (op.arguments().size() != required) { fail(path + ".arguments", "ARITY"); return null; }
                ValueType a = expression(op.arguments().get(0), path + ".arguments[0]", depth + 1, owner);
                ValueType b = required == 2 ? expression(op.arguments().get(1), path + ".arguments[1]", depth + 1, owner) : null;
                result = switch (op.operator()) {
                    case AND, OR, NOT -> {
                        expect(a, ValueType.BOOL, path + ".arguments[0]");
                        if (required == 2) expect(b, ValueType.BOOL, path + ".arguments[1]");
                        yield ValueType.BOOL;
                    }
                    case EQ, NE -> { expect(b, a, path + ".arguments[1]"); yield ValueType.BOOL; }
                    case LT, LE, GT, GE -> {
                        expect(b, a, path + ".arguments[1]");
                        if (a != null && !LogicValues.ordered(a)) fail(path + ".arguments[0]", "TYPE_MISMATCH");
                        yield ValueType.BOOL;
                    }
                    case MAX_SIGNAL -> {
                        expect(a, ValueType.REDSTONE_LEVEL, path + ".arguments[0]");
                        expect(b, ValueType.REDSTONE_LEVEL, path + ".arguments[1]");
                        yield ValueType.REDSTONE_LEVEL;
                    }
                    case SIGNAL_WHEN -> {
                        expect(a, ValueType.BOOL, path + ".arguments[0]");
                        expect(b, ValueType.REDSTONE_LEVEL, path + ".arguments[1]");
                        yield ValueType.REDSTONE_LEVEL;
                    }
                    case ADD, SUBTRACT, MULTIPLY, DIVIDE -> {
                        expect(b, a, path + ".arguments[1]");
                        if (a != null && !LogicValues.scalar(a)) fail(path + ".arguments[0]", "TYPE_MISMATCH");
                        yield a;
                    }
                };
            }
            if (result != null) types.put(e.id(), result);
            return result;
        }
        void endpoint(EndpointRef ref, ValueType resource, String path) {
            if (!LogicValues.validEndpoint(ref)) { fail(path, "INVALID_ENDPOINT"); return; }
            if (ref instanceof EndpointRef.Me me) {
                if (resource != null && resource != ValueType.ITEM_AMOUNT && resource != ValueType.FLUID_AMOUNT_MB
                    && resource != ValueType.ITEM_KEY && resource != ValueType.FLUID_KEY
                    && resource != ValueType.CHEMICAL_AMOUNT && resource != ValueType.CHEMICAL_KEY) {
                    fail(path, "UNSUPPORTED_ME_RESOURCE"); return;
                }
                if (catalog.dispatcherId() == null) fail(path, "CURRENT_DISPATCHER_REQUIRED");
                else if (!catalog.dispatcherId().equals(me.dispatcherId())) fail(path, "FOREIGN_DISPATCHER");
            }
        }
        void action(Program.Action action, String path) {
            identity(action.id(), path + ".id");
            if (action instanceof Program.SetRedstone rs) {
                if (rs.interfaceId() == null) fail(path + ".interfaceId", "INVALID_ENDPOINT");
                expect(expression(rs.level(), path + ".level", 1, null), ValueType.REDSTONE_LEVEL, path + ".level");
            } else if (action instanceof Program.Transfer t) {
                type(t.amountType(), path + ".amountType");
                if (!LogicValues.quantity(t.amountType())) fail(path + ".amountType", "UNSUPPORTED_RESOURCE");
                text(t.selector(), path + ".selector");
                if (!t.sourceFilter().supports(t.amountType()) || !t.targetFilter().supports(t.amountType()))
                    fail(path, "RESOURCE_FILTER");
                if(t.mark()!=null&&!t.mark().supports(t.amountType()))fail(path+".mark","RESOURCE_MARK_TYPE_MISMATCH");
                expect(expression(t.amountPerRun(), path + ".amountPerRun", 1, null), t.amountType(), path + ".amountPerRun");
                expect(expression(t.retainAtSource(), path + ".retainAtSource", 1, null), t.amountType(), path + ".retainAtSource");
                if (t.amountPerRun() instanceof Program.Literal l && l.value() instanceof Long n && n <= 0)
                    fail(path + ".amountPerRun", "INVALID_AMOUNT");
                if (t.sources().isEmpty() || t.targets().isEmpty()) fail(path, "MISSING_ENDPOINT");
                if (t.sources().size() > Math.min(256, limits.endpoints()) || t.targets().size() > Math.min(256, limits.endpoints())) {
                    fail(path, "ENDPOINT_LIMIT"); return;
                }
                Set<EndpointRef> seen = new HashSet<>();
                for (int i = 0; i < t.sources().size(); i++) {
                    var ref = t.sources().get(i); endpoint(ref, t.amountType(), path + ".sources[" + i + "]");
                    if (!seen.add(ref)) fail(path + ".sources[" + i + "]", "DUPLICATE_ENDPOINT");
                }
                Set<EndpointRef> targets = new HashSet<>();
                for (int i = 0; i < t.targets().size(); i++) {
                    var ref = t.targets().get(i); endpoint(ref, t.amountType(), path + ".targets[" + i + "]");
                    if (!targets.add(ref)) fail(path + ".targets[" + i + "]", "DUPLICATE_ENDPOINT");
                    if (seen.contains(ref)) fail(path + ".targets[" + i + "]", "SELF_TRANSFER");
                }
                if (t.firstSlot() < -1 || t.lastSlot() < -1 || t.firstSlot() > t.lastSlot()
                    || (t.firstSlot() == -1) != (t.lastSlot() == -1)
                    || (t.amountType() != ValueType.ITEM_AMOUNT && t.firstSlot() != -1)) fail(path + ".firstSlot", "INVALID_SLOT_RANGE");
            }
        }
        void checkExpanded(Program.Expression expression,Map<UUID,Integer> memo) {
            if(expanded(expression,memo)>128)fail(paths.getOrDefault(expression.id(),"program"),"EXPANDED_DEPTH_LIMIT");
        }
        int expanded(Program.Expression e,Map<UUID,Integer> memo) {
            record Visit(Program.Expression expression,boolean exit) { }
            var stack=new ArrayDeque<Visit>();stack.push(new Visit(e,false));
            while(!stack.isEmpty()) {
                var visit=stack.pop();var current=visit.expression();
                if(memo.containsKey(current.id()))continue;
                var children=current instanceof Program.Reference ref?List.of(variables.get(ref.variableId()).definition()):
                    current instanceof Program.Operation op?op.arguments():List.<Program.Expression>of();
                if(!visit.exit()) {
                    stack.push(new Visit(current,true));
                    for(var child:children)if(!memo.containsKey(child.id()))stack.push(new Visit(child,false));
                } else {
                    int depth=1;for(var child:children)depth=Math.max(depth,1+memo.get(child.id()));
                    memo.put(current.id(),Math.min(129,depth));
                }
            }
            return memo.get(e.id());
        }
        void cycle(UUID id, Map<UUID, Integer> colors) {
            int color = colors.getOrDefault(id, 0);
            if (color == 2) return;
            if (color == 1) { fail(variablePaths.get(id) + ".definition", "DEPENDENCY_CYCLE"); return; }
            colors.put(id, 1);
            for (UUID target : dependencies.getOrDefault(id, Set.of())) cycle(target, colors);
            colors.put(id, 2);
        }
    }
}
