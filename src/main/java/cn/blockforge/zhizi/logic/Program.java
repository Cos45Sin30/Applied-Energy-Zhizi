package cn.blockforge.zhizi.logic;

import cn.blockforge.zhizi.access.EndpointRef;
import java.util.List;
import java.util.UUID;

/** Immutable schema-v1 IR used directly by validation, editing, evaluation and persistence. */
public record Program(int schemaVersion, UUID programId, long revision, boolean enabled,
                      List<Variable> variables, List<Rule> rules, DispatchWorkspace workspace) {
    public Program {
        variables = List.copyOf(variables);
        rules = List.copyOf(rules);
        java.util.Objects.requireNonNull(workspace);
        if (!workspace.placements().isEmpty()) {
            var entries = new java.util.HashSet<UUID>();
            for (Variable variable : variables) entries.add(variable.id());
            for (Rule rule : rules) entries.add(rule.id());
            if (!entries.containsAll(workspace.placements().keySet())) throw new IllegalArgumentException("WORKSPACE_ENTRY");
        }
    }
    public Program(int schemaVersion, UUID programId, long revision, boolean enabled,
                   List<Variable> variables, List<Rule> rules) {
        this(schemaVersion, programId, revision, enabled, variables, rules, DispatchWorkspace.EMPTY);
    }
    public static final int SCHEMA_VERSION = 1;
    public static final int DEFAULT_INTERVAL_TICKS = 20;
    public record Variable(UUID id, String name, ValueType type, Expression definition) {}
    public enum Trigger { LEVEL, RISING, LOGIC_LEVEL }
    public record Rule(UUID id, String name, boolean enabled, int priority, int intervalTicks,
                       Expression condition, List<Action> actions,Trigger trigger) {
        public Rule { actions = List.copyOf(actions);java.util.Objects.requireNonNull(trigger); }
        public Rule(UUID id,String name,boolean enabled,int priority,int intervalTicks,Expression condition,List<Action> actions){
            this(id,name,enabled,priority,intervalTicks,condition,actions,Trigger.LEVEL);
        }
        public Rule(UUID id, String name, boolean enabled, int priority, Expression condition, List<Action> actions) {
            this(id, name, enabled, priority, DEFAULT_INTERVAL_TICKS, condition, actions,Trigger.LEVEL);
        }
    }
    public sealed interface Expression permits Literal, Reference, Read, Operation { UUID id(); }
    /** C3 validates the concrete value against type; native keys retain their complete components. */
    public record Literal(UUID id, ValueType type, Object value) implements Expression {}
    public record Reference(UUID id, UUID variableId) implements Expression {}
    public record Read(UUID id, EndpointRef endpoint, ValueType type, String selector,ResourceMark mark) implements Expression {
        public static final String DISPATCHER_REDSTONE_INPUT = "dispatcher.redstone_input";

        public boolean isDispatcherRedstoneInput() {
            return endpoint instanceof EndpointRef.Me && type == ValueType.BOOL && mark == null
                && DISPATCHER_REDSTONE_INPUT.equals(selector);
        }
        public Read(UUID id,EndpointRef endpoint,ValueType type,String selector){this(id,endpoint,type,selector,null);}
    }
    public record Operation(UUID id, Operator operator, List<Expression> arguments) implements Expression {
        public Operation { arguments = List.copyOf(arguments); }
    }
    public enum Operator { AND, OR, NOT, EQ, NE, LT, LE, GT, GE, ADD, SUBTRACT, MULTIPLY, DIVIDE, MAX_SIGNAL, SIGNAL_WHEN }
    public sealed interface Action permits Transfer, SetRedstone { UUID id(); }
    public record Transfer(UUID id, ValueType amountType, String selector, Expression amountPerRun,
                           Expression retainAtSource, List<EndpointRef> sources, List<EndpointRef> targets,
                           int firstSlot, int lastSlot, int priority,ResourceMark mark,
                           ResourceFilter sourceFilter, ResourceFilter targetFilter, boolean fillTargets) implements Action {
        public Transfer(UUID id, ValueType amountType, String selector, Expression amountPerRun,
                Expression retainAtSource, List<EndpointRef> sources, List<EndpointRef> targets,
                int firstSlot, int lastSlot, int priority, ResourceMark mark, ResourceFilter sourceFilter, ResourceFilter targetFilter) {
            this(id, amountType, selector, amountPerRun, retainAtSource, sources, targets, firstSlot, lastSlot, priority, mark,
                sourceFilter, targetFilter, false);
        }
        public Transfer(UUID id, ValueType amountType, String selector, Expression amountPerRun,
                Expression retainAtSource, List<EndpointRef> sources, List<EndpointRef> targets,
                int firstSlot, int lastSlot, int priority, ResourceMark mark) {
            this(id, amountType, selector, amountPerRun, retainAtSource, sources, targets, firstSlot, lastSlot,
                priority, mark, ResourceFilter.EMPTY, ResourceFilter.EMPTY);
        }
        public Transfer { sources = List.copyOf(sources); targets = List.copyOf(targets); }
        public Transfer(UUID id,ValueType amountType,String selector,Expression amountPerRun,Expression retainAtSource,
                List<EndpointRef> sources,List<EndpointRef> targets,int firstSlot,int lastSlot,int priority){
            this(id,amountType,selector,amountPerRun,retainAtSource,sources,targets,firstSlot,lastSlot,priority,null);
        }
    }
    public record SetRedstone(UUID id, UUID interfaceId, Expression level, int pulseTicks, EndpointRef.Face face) implements Action {
        public SetRedstone(UUID id,UUID interfaceId,Expression level){this(id,interfaceId,level,0);}
        public SetRedstone(UUID id,UUID interfaceId,Expression level,int pulseTicks){this(id,interfaceId,level,pulseTicks,null);}
        public EndpointRef.Interface endpoint() { return new EndpointRef.Interface(interfaceId, face); }
    }
    // Unknown future schemas must retain their original bytes outside this parsed IR and stay disabled.
}
