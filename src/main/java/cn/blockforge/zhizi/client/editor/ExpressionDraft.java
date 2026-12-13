package cn.blockforge.zhizi.client.editor;

import cn.blockforge.zhizi.access.EndpointRef;
import cn.blockforge.zhizi.access.ResourceKeys.Magic;
import cn.blockforge.zhizi.compat.magic.MagicSupport;
import cn.blockforge.zhizi.logic.*;
import java.util.*;
import java.util.function.BiFunction;

/** Pure typed form conversions. These checks improve editing; server candidate validation is final. */
public final class ExpressionDraft {
    private ExpressionDraft(){}
    public static final List<ValueType> TYPES=List.of(ValueType.BOOL,ValueType.INT64,ValueType.DECIMAL,ValueType.STRING,
        ValueType.ITEM_AMOUNT,ValueType.FLUID_AMOUNT_MB,ValueType.FE_AMOUNT,ValueType.REDSTONE_LEVEL,ValueType.ENDPOINT_REF,ValueType.ITEM_KEY,ValueType.FLUID_KEY);
    public static List<ValueType> availableTypes() {
        var result = new ArrayList<>(TYPES);
        if (cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available()) {
            result.add(ValueType.CHEMICAL_AMOUNT);
            result.add(ValueType.CHEMICAL_KEY);
        }
        if (MagicSupport.available(Magic.SOURCE)) result.add(ValueType.SOURCE_AMOUNT);
        if (MagicSupport.available(Magic.MANA)) result.add(ValueType.MANA_AMOUNT);
        return List.copyOf(result);
    }
    public static Program.Literal literal(UUID id,ValueType type,String text){
        Objects.requireNonNull(id);Objects.requireNonNull(type);Objects.requireNonNull(text);
        if((type==ValueType.CHEMICAL_AMOUNT||type==ValueType.CHEMICAL_KEY)&&!cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available())throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL");
        Object value;
        try{value=switch(type){
            case BOOL->{if(!text.equals("true")&&!text.equals("false"))throw new IllegalArgumentException("INVALID_BOOL");yield Boolean.valueOf(text);}
            case INT64,ITEM_AMOUNT,FLUID_AMOUNT_MB,FE_AMOUNT,CHEMICAL_AMOUNT,SOURCE_AMOUNT,MANA_AMOUNT,REDSTONE_LEVEL->Long.valueOf(text);
            case DECIMAL->Double.valueOf(text);
            case STRING->text;
            case ENDPOINT_REF->endpoint(text);
            default->throw new IllegalArgumentException("KEY_EDITOR_REQUIRED");
        };}catch(NumberFormatException bad){throw new IllegalArgumentException("INVALID_NUMBER",bad);}
        if(!LogicValues.valid(type,value))throw new IllegalArgumentException("INVALID_LITERAL");return new Program.Literal(id,type,value);
    }
    public static Program.Reference reference(UUID id,UUID variable){return new Program.Reference(Objects.requireNonNull(id),Objects.requireNonNull(variable));}
    public static Program.Operation operation(UUID id,Program.Operator operator,List<Program.Expression> args){
        Objects.requireNonNull(id);Objects.requireNonNull(operator);
        if(args.size()!=(operator==Program.Operator.NOT?1:2)||args.stream().anyMatch(Objects::isNull))throw new IllegalArgumentException("ARITY");
        return new Program.Operation(id,operator,args);
    }
    public static int interval(String text){int n=integer(text);if(n<1||n>1200)throw new IllegalArgumentException("INVALID_INTERVAL");return n;}
    public static int integer(String text){try{return Integer.parseInt(text);}catch(NumberFormatException bad){throw new IllegalArgumentException("INVALID_NUMBER",bad);}}
    public static EndpointRef endpoint(String text){
        if(text==null)throw new IllegalArgumentException("INVALID_ENDPOINT");
        try{
            if(text.startsWith("me:"))return new EndpointRef.Me(UUID.fromString(text.substring(3)));
            String value = text.startsWith("interface:") ? text.substring(10) : text;
            int side = value.indexOf('@');
            if (side < 0) return new EndpointRef.Interface(UUID.fromString(value));
            return new EndpointRef.Interface(UUID.fromString(value.substring(0, side)),
                EndpointRef.Face.valueOf(value.substring(side + 1)));
        }catch(IllegalArgumentException bad){throw new IllegalArgumentException("INVALID_ENDPOINT",bad);}
    }
    public static String endpointText(EndpointRef ref) {
        if (ref instanceof EndpointRef.Me me) return "me:" + me.dispatcherId();
        var endpoint = (EndpointRef.Interface) ref;
        return endpoint.endpointId() + (endpoint.face() == null ? "" : "@" + endpoint.face().name());
    }
    public static String selector(ValueType type,String text){
        if(text==null||text.length()>1024)throw new IllegalArgumentException("INVALID_SELECTOR");
        if(type==ValueType.FE_AMOUNT){if(!text.isEmpty()&&!text.equals("fe")&&!text.equals("energy"))throw new IllegalArgumentException("INVALID_FE_SELECTOR");}
        else if(type==ValueType.SOURCE_AMOUNT || type==ValueType.MANA_AMOUNT) {
            var kind = type == ValueType.SOURCE_AMOUNT ? Magic.SOURCE : Magic.MANA;
            if (!text.isEmpty() && !text.equalsIgnoreCase(kind.name()))
                throw new IllegalArgumentException("INVALID_SELECTOR");
        }
        else if(type==ValueType.ITEM_AMOUNT||type==ValueType.FLUID_AMOUNT_MB||type==ValueType.CHEMICAL_AMOUNT){
            if(type==ValueType.CHEMICAL_AMOUNT&&!cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available())throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL");
            if(type==ValueType.CHEMICAL_AMOUNT&&text.startsWith("#"))throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL_TAG");
            if(!text.matches("#?[a-z0-9_.-]+:[a-z0-9/._-]+"))throw new IllegalArgumentException("INVALID_SELECTOR");
        }else throw new IllegalArgumentException("UNSUPPORTED_RESOURCE");return text;
    }
    public static Program.Transfer transfer(UUID id,ValueType type,String selector,Program.Expression amount,Program.Expression retain,
        List<EndpointRef> sources,List<EndpointRef> targets,int first,int last,int priority){
        if(!LogicValues.quantity(type))throw new IllegalArgumentException("UNSUPPORTED_RESOURCE");selector(type,selector);
        if(first< -1||last< -1||first>last||(first==-1)!=(last==-1)||(type!=ValueType.ITEM_AMOUNT&&first!=-1))throw new IllegalArgumentException("INVALID_SLOT_RANGE");
        if(sources.isEmpty()||targets.isEmpty()||sources.size()>256||targets.size()>256)throw new IllegalArgumentException("MISSING_ENDPOINT");
        if(new HashSet<>(sources).size()!=sources.size()||new HashSet<>(targets).size()!=targets.size())throw new IllegalArgumentException("DUPLICATE_ENDPOINT");
        for(var endpoint:sources)checkEndpoint(endpoint,type);for(var endpoint:targets){checkEndpoint(endpoint,type);if(sources.contains(endpoint))throw new IllegalArgumentException("SELF_TRANSFER");}
        for(var expression:List.of(amount,retain))if(expression instanceof Program.Literal l&&l.type()!=type)throw new IllegalArgumentException("TYPE_MISMATCH");
        if(amount instanceof Program.Literal l&&(!(l.value() instanceof Long n)||n<=0))throw new IllegalArgumentException("INVALID_AMOUNT");
        return new Program.Transfer(Objects.requireNonNull(id),type,selector,amount,retain,sources,targets,first,last,priority);
    }
    private static void checkEndpoint(EndpointRef ref,ValueType type){if(!LogicValues.validEndpoint(ref))throw new IllegalArgumentException("INVALID_ENDPOINT");if(ref instanceof EndpointRef.Me&&(type==ValueType.FE_AMOUNT||type==ValueType.REDSTONE_LEVEL))throw new IllegalArgumentException("UNSUPPORTED_ME_RESOURCE");}
    public static Program.Rule newRule(UUID id,String name){return new Program.Rule(id,name,false,0,20,literal(UUID.randomUUID(),ValueType.BOOL,"true"),List.of(),Program.Trigger.RISING);}
    public static Program.Expression copyExpression(Program.Expression value){return copyExpression(value,1);}
    private static Program.Expression copyExpression(Program.Expression value,int depth){
        if(depth>32)throw new IllegalArgumentException("DEPTH_LIMIT");UUID id=UUID.randomUUID();
        if(value instanceof Program.Literal l)return new Program.Literal(id,l.type(),l.value());
        if(value instanceof Program.Reference r)return new Program.Reference(id,r.variableId());
        if(value instanceof Program.Read r)return new Program.Read(id,r.endpoint(),r.type(),r.selector(),r.mark());
        var operation=(Program.Operation)value;var args=new ArrayList<Program.Expression>();
        for(var child:operation.arguments())args.add(copyExpression(child,depth+1));return new Program.Operation(id,operation.operator(),args);
    }
    public static Program.Variable duplicateVariable(Program.Variable value){return new Program.Variable(UUID.randomUUID(),copyName(value.name()),value.type(),copyExpression(value.definition()));}
    public static Program.Rule duplicateRule(Program.Rule value){
        var actions=new ArrayList<Program.Action>();for(var action:value.actions()){
            if(action instanceof Program.Transfer t)actions.add(new Program.Transfer(UUID.randomUUID(),t.amountType(),t.selector(),copyExpression(t.amountPerRun()),copyExpression(t.retainAtSource()),t.sources(),t.targets(),t.firstSlot(),t.lastSlot(),t.priority(),t.mark(),t.sourceFilter(),t.targetFilter()));
            else{var r=(Program.SetRedstone)action;actions.add(new Program.SetRedstone(UUID.randomUUID(),r.interfaceId(),copyExpression(r.level()),r.pulseTicks(),r.face()));}
        }
        return new Program.Rule(UUID.randomUUID(),copyName(value.name()),false,value.priority(),value.intervalTicks(),copyExpression(value.condition()),actions,value.trigger());
    }
    private static String copyName(String name){return name.substring(0,Math.min(name.length(),57))+" (copy)";}
    public enum Mode { LITERAL,REFERENCE,READ,OPERATION }
    /** Mutable form tree retains node UUID and invalid text through navigation/resizing. */
    public static final class Node {
        public final UUID id;
        public Mode mode=Mode.LITERAL;
        public ValueType type=ValueType.BOOL;
        public String text="true",endpoint="",selector="minecraft:stone";
        public Program.Operator operator=Program.Operator.AND;
        public final List<Node> children=new ArrayList<>();
        private Object retainedKey;
        private cn.blockforge.zhizi.logic.ResourceMark readMark;
        public void acceptGhost(cn.blockforge.zhizi.logic.ResourceMark mark){
            if (mark == null) {
                readMark = null;
                retainedKey = null;
                text = "";
                return;
            }
            if(mode==Mode.READ){if(!mark.supports(type))throw new IllegalArgumentException("RESOURCE_MARK_TYPE_MISMATCH");readMark=mark;}
            else {mode=Mode.LITERAL;type=mark.type();retainedKey=mark.key();retainedKeyType=type;text=mark.key().toString();retainedKeyText=text;}
        }
        public cn.blockforge.zhizi.logic.ResourceMark resourceMark(){return mode==Mode.LITERAL&&retainedKey!=null&&retainedKeyType==type&&Objects.equals(text,retainedKeyText)?new cn.blockforge.zhizi.logic.ResourceMark(type,retainedKey):mode==Mode.READ?readMark:null;}
        private ValueType retainedKeyType;
        private String retainedKeyText;
        public Node(UUID id){this.id=Objects.requireNonNull(id);}
        public static Node from(Program.Expression expression){
            Node n=new Node(expression.id());
            if(expression instanceof Program.Literal l){n.type=l.type();n.text=l.type()==ValueType.ENDPOINT_REF?endpointText((EndpointRef)l.value()):String.valueOf(l.value());
                if(l.type()==ValueType.ITEM_KEY||l.type()==ValueType.FLUID_KEY||l.type()==ValueType.CHEMICAL_KEY){n.retainedKey=l.value();n.retainedKeyType=l.type();n.retainedKeyText=n.text;}}
            else if(expression instanceof Program.Reference r){n.mode=Mode.REFERENCE;n.text=r.variableId().toString();}
            else if(expression instanceof Program.Read r){n.mode=Mode.READ;n.type=r.type();n.endpoint=endpointText(r.endpoint());n.selector=r.selector();n.readMark=r.mark();}
            else if(expression instanceof Program.Operation op){n.mode=Mode.OPERATION;n.operator=op.operator();op.arguments().forEach(e->n.children.add(from(e)));}
            return n;
        }
        /** A comparison is an ordinary operation. A new right-hand value starts with the left operand's unit. */
        public void compare(Program.Operator comparison){
            if(!comparisonOperator(comparison))throw new IllegalArgumentException("INVALID_OPERATOR");
            if(mode!=Mode.OPERATION||!comparisonOperator(operator))children.clear();
            mode=Mode.OPERATION;
            operator=comparison;
            ensureChildren();
        }
        public void chooseType(ValueType next){
            if(type==next)return;
            type=next;
            if(readMark!=null&&!readMark.supports(type))readMark=null;
            if(mode==Mode.READ){
                selector=type==ValueType.FE_AMOUNT?"fe":"";
            }else if(mode==Mode.LITERAL){
                text=switch(type){
                    case BOOL->"true";
                    case STRING,ITEM_KEY,FLUID_KEY,CHEMICAL_KEY,ENDPOINT_REF->"";
                    default->"0";
                };
                retainedKey=null;
            }
        }
        public void selectReadType(ValueType next){
            chooseType(next);
            if(type==ValueType.REDSTONE_LEVEL){
                readMark=null;
                if(!"redstone.strong".equals(selector))selector="redstone";
            }else if(type==ValueType.FE_AMOUNT)selector="fe";
            else if("fe".equals(selector))selector="";
        }
        public void selectResource(String value){selector=value;readMark=null;}
        public void resetLiteral(ValueType unit){
            type=null;
            chooseType(unit);
        }
        public void useVariable(UUID variable,ValueType unit){
            mode=Mode.REFERENCE;
            text=variable.toString();
            type=unit;
        }
        public void matchRightLiteralUnit(ValueType unit){
            if(mode!=Mode.OPERATION||!comparisonOperator(operator)||children.size()!=2)return;
            var right=children.get(1);
            if(right.mode!=Mode.LITERAL||right.type==unit)return;
            String previous=right.text;
            right.chooseType(unit);
            try{literal(right.id,unit,previous);right.text=previous;}catch(IllegalArgumentException ignored){}
        }
        public ValueType resultType(java.util.function.Function<UUID,ValueType> variableType){
            if(mode==Mode.REFERENCE){
                try{return variableType.apply(UUID.fromString(text));}catch(IllegalArgumentException invalid){return null;}
            }
            if(mode!=Mode.OPERATION)return type;
            return switch(operator){
                case MAX_SIGNAL, SIGNAL_WHEN -> ValueType.REDSTONE_LEVEL;
                case ADD,SUBTRACT,MULTIPLY,DIVIDE -> children.isEmpty()?null:children.getFirst().resultType(variableType);
                default -> ValueType.BOOL;
            };
        }
        public static boolean comparisonOperator(Program.Operator op){
            return switch(op){case EQ,NE,LT,LE,GT,GE->true;default->false;};
        }
        public void ensureChildren(){
            int count=operator==Program.Operator.NOT?1:2;
            while(children.size()<count){var child=new Node(UUID.randomUUID());if(operator!=Program.Operator.AND&&operator!=Program.Operator.OR&&operator!=Program.Operator.NOT){child.type=ValueType.INT64;child.text="0";}children.add(child);}
            while(children.size()>count)children.removeLast();
        }
        public Program.Expression build(BiFunction<ValueType,String,Object> keys){return build(keys,1);}
        private Program.Expression build(BiFunction<ValueType,String,Object> keys,int depth){
            if(depth>32)throw new IllegalArgumentException("DEPTH_LIMIT");
            return switch(mode){
                case LITERAL->{
                    if(type==ValueType.ITEM_KEY||type==ValueType.FLUID_KEY||type==ValueType.CHEMICAL_KEY){Object value=retainedKey!=null&&retainedKeyType==type&&Objects.equals(text,retainedKeyText)?retainedKey:type==ValueType.CHEMICAL_KEY?null:keys.apply(type,text);
                         if(value==null)throw new IllegalArgumentException("KEY_EDITOR_REQUIRED");
                        yield new Program.Literal(id,type,value);}
                    yield literal(id,type,text);
                }
                case REFERENCE->reference(id,UUID.fromString(text));
                case READ->{if(!LogicValues.quantity(type)&&type!=ValueType.REDSTONE_LEVEL&&type!=ValueType.ITEM_KEY&&type!=ValueType.FLUID_KEY&&type!=ValueType.CHEMICAL_KEY)throw new IllegalArgumentException("UNSUPPORTED_READ");
                    if((type==ValueType.CHEMICAL_AMOUNT||type==ValueType.CHEMICAL_KEY)&&!cn.blockforge.zhizi.compat.mekanism.ChemicalSupport.available())throw new IllegalArgumentException("UNSUPPORTED_CHEMICAL");
                    if(readMark!=null){if(!readMark.supports(type))throw new IllegalArgumentException("RESOURCE_MARK_TYPE_MISMATCH");}
                    else if(type!=ValueType.REDSTONE_LEVEL)selector(type==ValueType.ITEM_KEY?ValueType.ITEM_AMOUNT:type==ValueType.FLUID_KEY?ValueType.FLUID_AMOUNT_MB:type==ValueType.CHEMICAL_KEY?ValueType.CHEMICAL_AMOUNT:type,selector);
                    var ref=ExpressionDraft.endpoint(endpoint);checkEndpoint(ref,type);yield new Program.Read(id,ref,type,selector,readMark);}
                case OPERATION->{ensureChildren();List<Program.Expression> args=new ArrayList<>();for(var child:children)args.add(child.build(keys,depth+1));yield operation(id,operator,args);}
            };
        }
    }
}
