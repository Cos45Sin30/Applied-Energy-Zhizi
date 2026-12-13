package cn.blockforge.zhizi.client.editor;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.logic.*;
import java.util.*;
import java.util.function.BiFunction;

/** Text-bearing edit buffer, separate from immutable IR so partial numeric input is never lost. */
public final class EntryDraft {
    private EntryDraft(){}
    public static final class Variable {
        public final UUID id;
        public String name;
        public ValueType type;
        public ExpressionDraft.Node definition;
        public Variable(Program.Variable value){id=value.id();name=value.name();type=value.type();definition=ExpressionDraft.Node.from(value.definition());}
        public Program.Variable build(BiFunction<ValueType,String,Object> keys){
            name(name);return new Program.Variable(id,name,type,definition.build(keys));
        }
    }
    public static final class Rule {
        public final UUID id;
        public String name,priority,interval;
        public boolean enabled;
        public Program.Trigger trigger;
        public ExpressionDraft.Node condition;
        public final List<Action> actions=new ArrayList<>();
        public Rule(Program.Rule value){id=value.id();name=value.name();priority=""+value.priority();interval=""+value.intervalTicks();enabled=value.enabled();trigger=value.trigger();condition=ExpressionDraft.Node.from(value.condition());
            for(var action:value.actions())actions.add(action instanceof Program.Transfer t?new Transfer(t):new Redstone((Program.SetRedstone)action));}
        public Program.Rule build(BiFunction<ValueType,String,Object> keys){
            name(name);if(actions.size()>16)throw new IllegalArgumentException("ACTION_LIMIT");
            var built=new ArrayList<Program.Action>();for(var action:actions)built.add(action.build(keys));
            return new Program.Rule(id,name,enabled,ExpressionDraft.integer(priority),ExpressionDraft.interval(interval),condition.build(keys),built,trigger);
        }
    }
    public sealed interface Action permits Transfer,Redstone {
        UUID id();Program.Action build(BiFunction<ValueType,String,Object> keys);
    }
    public static final class Transfer implements Action {
        public final UUID id;
        public ValueType type;
        public String selector,first,last,priority;
        public cn.blockforge.zhizi.logic.ResourceMark mark;
        public void acceptGhost(cn.blockforge.zhizi.logic.ResourceMark value){if(!value.supports(type))throw new IllegalArgumentException("RESOURCE_MARK_TYPE_MISMATCH");mark=value;}
        public ExpressionDraft.Node amount,retain;
        public final List<EndpointRef> sources=new ArrayList<>(),targets=new ArrayList<>();
        public Transfer(Program.Transfer value){id=value.id();type=value.amountType();selector=value.selector();first=""+value.firstSlot();last=""+value.lastSlot();priority=""+value.priority();mark=value.mark();
            amount=ExpressionDraft.Node.from(value.amountPerRun());retain=ExpressionDraft.Node.from(value.retainAtSource());sources.addAll(value.sources());targets.addAll(value.targets());}
        public static Transfer create(ValueType type){
            String selector = switch (type) {
                case FE_AMOUNT -> "fe";
                case SOURCE_AMOUNT, MANA_AMOUNT, CHEMICAL_AMOUNT -> "";
                case FLUID_AMOUNT_MB -> "minecraft:water";
                default -> "minecraft:stone";
            };
            return new Transfer(new Program.Transfer(UUID.randomUUID(),type,selector,
                ExpressionDraft.literal(UUID.randomUUID(),type,"1"),ExpressionDraft.literal(UUID.randomUUID(),type,"0"),List.of(),List.of(),-1,-1,0));
        }
        @Override public UUID id(){return id;}
        @Override public Program.Transfer build(BiFunction<ValueType,String,Object> keys){return new Program.Transfer(id,type,selector,amount.build(keys),retain.build(keys),sources,targets,ExpressionDraft.integer(first),ExpressionDraft.integer(last),ExpressionDraft.integer(priority),mark);}
    }
    public static final class Redstone implements Action {
        public final UUID id;
        public String endpoint;
        public int pulseTicks;
        public ExpressionDraft.Node level;
        public Redstone(Program.SetRedstone value){id=value.id();endpoint=value.interfaceId()==null?"":ExpressionDraft.endpointText(value.endpoint());level=ExpressionDraft.Node.from(value.level());pulseTicks=value.pulseTicks();}
        public static Redstone create(){return new Redstone(new Program.SetRedstone(UUID.randomUUID(),null,ExpressionDraft.literal(UUID.randomUUID(),ValueType.REDSTONE_LEVEL,"15")));}
        @Override public UUID id(){return id;}
        @Override public Program.SetRedstone build(BiFunction<ValueType,String,Object> keys) {
            if (!(ExpressionDraft.endpoint(endpoint) instanceof EndpointRef.Interface ref))
                throw new IllegalArgumentException("INVALID_ENDPOINT");
            return new Program.SetRedstone(id,ref.endpointId(),level.build(keys),pulseTicks,ref.face());
        }
    }
    private static void name(String name){if(name==null||name.isBlank()||name.length()>64)throw new IllegalArgumentException("NAME");}
}
