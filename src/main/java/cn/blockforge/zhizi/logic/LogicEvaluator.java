package cn.blockforge.zhizi.logic;

import java.util.*;

/** Bounded, typed, short-circuit evaluation. One instance belongs to one dispatcher. */
public final class LogicEvaluator implements Evaluator {
    private record Value(ValueType type, EvalResult<?> result) {}
    private record ReadKey(Object endpoint, ValueType type, String selector,ResourceMark mark) {}
    private final ProgramValidator.CompiledPlan plan;
    private final ReadResolver resolver;
    private Snapshot cachedSnapshot;
    private int snapshotSteps, snapshotCalls, snapshotSlots;
    private boolean consumeStep(Budget outer) {
        int max=plan==null?1024:Math.min(1024,plan.limits().expressionSteps());
        if(snapshotSteps>=max || !outer.consumeStep())return false;
        snapshotSteps++;return true;
    }
    private boolean consumeCall(Budget outer) {
        int max=plan==null?64:Math.min(64,plan.limits().capabilityCalls());
        if(snapshotCalls>=max || !outer.consumeCapability())return false;
        snapshotCalls++;return true;
    }
    private Budget resolverBudget(Budget outer) {
        return new Budget() {
            public boolean consumeStep(){return LogicEvaluator.this.consumeStep(outer);}
            public boolean consumeCapability(){return consumeCall(outer);}
            public boolean consumeScannedSlot(){
                int max=plan==null?128:Math.min(128,plan.limits().scannedSlots());
                if(snapshotSlots>=max || !outer.consumeScannedSlot())return false;
                snapshotSlots++;return true;
            }
        };
    }
    private final Map<UUID, Value> references = new HashMap<>();
    private final Map<ReadKey, Value> reads = new HashMap<>();
    public LogicEvaluator() { this(null, null); }
    public LogicEvaluator(ProgramValidator.CompiledPlan plan) { this(plan, null); }
    public LogicEvaluator(ProgramValidator.CompiledPlan plan, ReadResolver resolver) {
        this.plan = plan; this.resolver = resolver;
    }
    @Override public EvalResult<?> evaluate(Program.Expression expression, Snapshot snapshot, Budget budget) {
        if (snapshot == null || budget == null) return new EvalResult.Error<>("expression", "INVALID_CONTEXT");
        if (cachedSnapshot != snapshot) {
            references.clear(); reads.clear(); cachedSnapshot = snapshot; snapshotSteps = 0; snapshotCalls = 0; snapshotSlots = 0;
        }
        if (plan != null && snapshot.programRevision() != plan.source().revision())
            return new EvalResult.Error<>("program.revision", "STALE_PROGRAM");
        return evaluate(expression, snapshot, budget, new HashSet<>(), 1, 1).result();
    }
    private String path(Program.Expression e) {
        return plan == null ? "expressions[" + e.id() + "]"
            : plan.expressionPaths().getOrDefault(e.id(), "expressions[" + e.id() + "]");
    }
    private boolean chemicalValidated(Program.Expression e) {
        return plan != null && plan.expressionTypes().containsKey(e.id());
    }
    private Value error(Program.Expression e, String code) { return new Value(null, new EvalResult.Error<>(e == null ? "expression" : path(e), code)); }
    private Value known(ValueType t, Object v) { return new Value(t, new EvalResult.Known<>(v)); }
    private Value checked(Program.Expression e, ValueType type, EvalResult<?> result) {
        if (result == null) return error(e, "INVALID_READ_RESULT");
        if (result instanceof EvalResult.Known<?> k && !LogicValues.valid(type, k.value())) return error(e, "TYPE_MISMATCH");
        return new Value(type, result);
    }
    private boolean cacheable(Value v) {
        return !(v.result() instanceof EvalResult.Error<?> e && e.code().equals("BUDGET_EXHAUSTED"));
    }
    private Value evaluate(Program.Expression e, Snapshot snapshot, Budget budget,
                           Set<UUID> activeVariables, int depth, int stack) {
        if (e == null) return error(null, "MISSING_EXPRESSION");
        int maxDepth = plan == null ? 32 : Math.min(32, plan.limits().astDepth());
        if (depth > maxDepth || stack > 128) return error(e, "DEPTH_LIMIT");
        if (!consumeStep(budget)) return error(e, "BUDGET_EXHAUSTED");
        if (e.id() == null) return error(e, "MISSING_ID");
        if (e instanceof Program.Literal l) {
            if ((l.type() == ValueType.CHEMICAL_KEY || l.type() == ValueType.CHEMICAL_AMOUNT) && !chemicalValidated(e)) return error(e,"UNSUPPORTED_CHEMICAL");
            if (!LogicValues.valid(l.type(), l.value())) return error(e, "INVALID_LITERAL");
            return known(l.type(), l.value());
        }
        if (e instanceof Program.Reference ref) {
            Value cached = references.get(ref.variableId());
            if (cached != null) return cached;
            Program.Variable variable = plan == null ? null : plan.variables().get(ref.variableId());
            if (variable == null) return error(e, "UNKNOWN_VARIABLE");
            if (!activeVariables.add(ref.variableId())) return error(e, "DEPENDENCY_CYCLE");
            Value value;
            try { value = evaluate(variable.definition(), snapshot, budget, activeVariables, 1, stack + 1); }
            finally { activeVariables.remove(ref.variableId()); }
            if (value.result() instanceof EvalResult.Known<?> && value.type() != variable.type()) return error(e, "TYPE_MISMATCH");
            if (cacheable(value)) references.put(ref.variableId(), value);
            return value;
        }
        if (e instanceof Program.Read read) {
            if ((read.type() == ValueType.CHEMICAL_KEY || read.type() == ValueType.CHEMICAL_AMOUNT) && !chemicalValidated(e)) return error(e, "UNSUPPORTED_CHEMICAL");
            if (!LogicValues.validEndpoint(read.endpoint())) return error(e, "INVALID_ENDPOINT");
            if (read.endpoint() instanceof cn.blockforge.zhizi.access.EndpointRef.Me me) {
                if (!read.isDispatcherRedstoneInput() && read.type() != ValueType.ITEM_AMOUNT && read.type() != ValueType.FLUID_AMOUNT_MB
                    && read.type() != ValueType.ITEM_KEY && read.type() != ValueType.FLUID_KEY
                    && read.type() != ValueType.CHEMICAL_KEY && read.type() != ValueType.CHEMICAL_AMOUNT) return error(e, "UNSUPPORTED_ME_RESOURCE");
                if (plan == null || plan.dispatcherId() == null || !plan.dispatcherId().equals(me.dispatcherId())) return error(e, "FOREIGN_DISPATCHER");
            }
            ReadKey key = new ReadKey(read.endpoint(), read.type(), read.selector(),read.mark());
            Value cached = reads.get(key);
            if (cached != null) return cached;
            EvalResult<?> result = snapshot.values().get(read.id());
            if (result == null && resolver != null) {
                if (!consumeCall(budget)) return error(e, "BUDGET_EXHAUSTED");
                try { result = resolver.read(read, snapshot, resolverBudget(budget)); }
                catch (RuntimeException fault) { return error(e, "READ_FAILED"); }
            }
            if (result == null) result = new EvalResult.Unavailable<>("READ_UNAVAILABLE");
            Value value = checked(e, read.type(), result);
            if (cacheable(value)) reads.put(key, value);
            return value;
        }
        Program.Operation op = (Program.Operation) e;
        if (op.operator() == null) return error(e, "UNKNOWN_OPERATOR");
        int arity = op.operator() == Program.Operator.NOT ? 1 : 2;
        if (op.arguments().size() != arity) return error(e, "ARITY");
        Value a = evaluate(op.arguments().get(0), snapshot, budget, activeVariables, depth + 1, stack + 1);
        if (!(a.result() instanceof EvalResult.Known<?> first)) return a;
        if (op.operator() == Program.Operator.SIGNAL_WHEN) {
            if (a.type() != ValueType.BOOL) return error(e, "TYPE_MISMATCH");
            if (!(Boolean) first.value()) return known(ValueType.REDSTONE_LEVEL, 0L);
            Value signal = evaluate(op.arguments().get(1), snapshot, budget, activeVariables, depth + 1, stack + 1);
            return signal.type() == ValueType.REDSTONE_LEVEL ? signal : error(e, "TYPE_MISMATCH");
        }
        if (op.operator() == Program.Operator.NOT || op.operator() == Program.Operator.AND || op.operator() == Program.Operator.OR) {
            if (a.type() != ValueType.BOOL) return error(e, "TYPE_MISMATCH");
            boolean flag = (Boolean) first.value();
            if (op.operator() == Program.Operator.NOT) return known(ValueType.BOOL, !flag);
            if (op.operator() == Program.Operator.AND && !flag || op.operator() == Program.Operator.OR && flag)
                return known(ValueType.BOOL, flag);
        }
        Value b = evaluate(op.arguments().get(1), snapshot, budget, activeVariables, depth + 1, stack + 1);
        if (!(b.result() instanceof EvalResult.Known<?> second)) return b;
        if (a.type() != b.type()) return error(e, "TYPE_MISMATCH");
        Object av = first.value(), bv = second.value();
        switch (op.operator()) {
            case AND, OR: return known(ValueType.BOOL, bv);
            case EQ: return known(ValueType.BOOL, a.type() == ValueType.DECIMAL ? ((Double) av).doubleValue() == ((Double) bv).doubleValue() : Objects.equals(av, bv));
            case NE: return known(ValueType.BOOL, a.type() == ValueType.DECIMAL ? ((Double) av).doubleValue() != ((Double) bv).doubleValue() : !Objects.equals(av, bv));
            case LT, LE, GT, GE:
                if (!LogicValues.ordered(a.type())) return error(e, "TYPE_MISMATCH");
                int cmp = a.type() == ValueType.DECIMAL
                    ? (((Double) av).doubleValue() == ((Double) bv).doubleValue() ? 0 : Double.compare((Double) av, (Double) bv))
                    : Long.compare((Long) av, (Long) bv);
                return known(ValueType.BOOL, switch (op.operator()) {
                    case LT -> cmp < 0; case LE -> cmp <= 0; case GT -> cmp > 0; default -> cmp >= 0;
                });
            case MAX_SIGNAL:
                return a.type() == ValueType.REDSTONE_LEVEL
                    ? known(a.type(), Math.max((Long) av, (Long) bv)) : error(e, "TYPE_MISMATCH");
            case ADD, SUBTRACT, MULTIPLY, DIVIDE:
                if (!LogicValues.scalar(a.type())) return error(e, "TYPE_MISMATCH");
                if (a.type() == ValueType.INT64) {
                    long x = (Long) av, y = (Long) bv;
                    if (op.operator() == Program.Operator.DIVIDE && y == 0) return error(e, "DIVISION_BY_ZERO");
                    if (op.operator() == Program.Operator.DIVIDE && x == Long.MIN_VALUE && y == -1) return error(e, "OVERFLOW");
                    try {
                        return known(a.type(), switch (op.operator()) {
                            case ADD -> Math.addExact(x, y); case SUBTRACT -> Math.subtractExact(x, y);
                            case MULTIPLY -> Math.multiplyExact(x, y); default -> x / y;
                        });
                    } catch (ArithmeticException overflow) { return error(e, "OVERFLOW"); }
                }
                double x = (Double) av, y = (Double) bv;
                if (op.operator() == Program.Operator.DIVIDE && y == 0.0) return error(e, "DIVISION_BY_ZERO");
                double result = switch (op.operator()) {
                    case ADD -> x + y; case SUBTRACT -> x - y; case MULTIPLY -> x * y; default -> x / y;
                };
                return Double.isFinite(result) ? known(a.type(), result) : error(e, "NON_FINITE");
            default: return error(e, "UNKNOWN_OPERATOR");
        }
    }
}
