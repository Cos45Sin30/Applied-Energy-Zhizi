package cn.blockforge.zhizi.computer.core;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.menu.ComputerJson.*;
import com.google.gson.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Explicit scalar document schema. Logic is a finite boolean DAG, never source code. */
public final class TypedDocumentCodec {
    private TypedDocumentCodec() {}
    public static DataRef ref(JsonObject o){keys(o,"type","revision");return new DataRef(new DataTypeId(ResourceLocation.parse(string(o,"type",240))),new Revision(number(o,"revision",1,Long.MAX_VALUE)));}
    public static JsonObject ref(DataRef r){var o=new JsonObject();o.addProperty("type",r.typeId().value().toString());o.addProperty("revision",r.revision().value());return o;}
    public static TypedDraft decode(JsonObject o){
        String mode=string(o,"mode",16);var type=new DataTypeId(ResourceLocation.parse(string(o,"type",240)));String name=string(o,"name",80);
        var refs=new ArrayList<DataRef>();for(var r:array(o,"refs",32))refs.add(ref(r.getAsJsonObject()));
        return switch(mode){
            case "SOFTWARE" -> {keys(o,"mode","type","name","refs","parameters","features","ru");var parameters=new TreeMap<String,String>();var p=o.getAsJsonObject("parameters");if(p==null||p.size()>16)throw new IllegalArgumentException("PARAMETERS");
                for(var e:p.entrySet())parameters.put(checked(e.getKey(),32),string(p,e.getKey(),128));var features=new HashSet<ResourceLocation>();for(var f:array(o,"features",16))features.add(ResourceLocation.parse(checked(f.getAsString(),128)));
                yield new SoftwareDraft(type,name,refs,parameters,features,(int)number(o,"ru",1,256));}
            case "SCORE" -> {keys(o,"mode","type","name","refs","bpm","events");var events=new ArrayList<ScoreEvent>();for(var e:array(o,"events",128)){var n=e.getAsJsonObject();keys(n,"tick","channel","note","velocity","duration");events.add(new ScoreEvent((int)number(n,"tick",0,72000),(int)number(n,"channel",0,15),(int)number(n,"note",0,127),(int)number(n,"velocity",1,127),(int)number(n,"duration",1,1200)));}
                yield new ScoreDraft(type,name,refs,(int)number(o,"bpm",20,300),events);}
            case "LOGIC" -> {keys(o,"mode","type","name","refs","nodes");var nodes=new ArrayList<LogicNode>();for(var e:array(o,"nodes",64)){var n=e.getAsJsonObject();keys(n,"id","op","inputs","ref");var inputs=new ArrayList<Integer>();for(var i:array(n,"inputs",2)){var v=new JsonObject();v.add("i",i);inputs.add((int)number(v,"i",0,63));}
                nodes.add(new LogicNode((int)number(n,"id",0,63),ResourceLocation.parse(string(n,"op",80)),inputs,n.has("ref")?Optional.of(ref(n.getAsJsonObject("ref"))):Optional.empty()));}
                yield new LogicDraft(type,name,refs,nodes);}
            default -> throw new IllegalArgumentException("MODE");
        };
    }
    public static JsonObject encode(TypedDraft d){
        var o=new JsonObject();o.addProperty("mode",d instanceof SoftwareDraft?"SOFTWARE":d instanceof ScoreDraft?"SCORE":"LOGIC");o.addProperty("type",d.typeId().value().toString());o.addProperty("name",d.name());var refs=new JsonArray();d.refs().forEach(r->refs.add(ref(r)));o.add("refs",refs);
        if(d instanceof SoftwareDraft s){var p=new JsonObject();new TreeMap<>(s.parameters()).forEach(p::addProperty);o.add("parameters",p);var f=new JsonArray();s.requiredFeatures().stream().map(Object::toString).sorted().forEach(f::add);o.add("features",f);o.addProperty("ru",s.memoryRU());}
        else if(d instanceof ScoreDraft s){o.addProperty("bpm",s.beatsPerMinute());var a=new JsonArray();for(var e:s.events()){var n=new JsonObject();n.addProperty("tick",e.tick());n.addProperty("channel",e.channel());n.addProperty("note",e.note());n.addProperty("velocity",e.velocity());n.addProperty("duration",e.duration());a.add(n);}o.add("events",a);}
        else if(d instanceof LogicDraft s){var a=new JsonArray();for(var e:s.nodes()){var n=new JsonObject();n.addProperty("id",e.id());n.addProperty("op",e.operation().toString());var i=new JsonArray();e.inputs().forEach(i::add);n.add("inputs",i);e.reference().ifPresent(r->n.add("ref",ref(r)));a.add(n);}o.add("nodes",a);}
        return o;
    }
    public static void validate(TypedDraft d){
        // Reparse enforces identical constraints for trusted Java callers and packets.
        decode(encode(d));if(d.name().isBlank())throw new IllegalArgumentException("NAME");
        if(d instanceof SoftwareDraft s){if(!Set.of("behavior","duration").containsAll(s.parameters().keySet()))throw new IllegalArgumentException("PARAMETER_KEY");
            if(!"finite_counter".equals(s.parameters().getOrDefault("behavior","finite_counter")))throw new IllegalArgumentException("UNSUPPORTED_BEHAVIOR");
            String duration=s.parameters().getOrDefault("duration","200");if(!duration.matches("[0-9]{1,5}")||Integer.parseInt(duration)<20||Integer.parseInt(duration)>72000)throw new IllegalArgumentException("DURATION");}
        if(d instanceof ScoreDraft s){int previous=-1;for(var e:s.events()){if(e.tick()<previous)throw new IllegalArgumentException("SCORE_ORDER");previous=e.tick();}}
        if(d instanceof LogicDraft l){if(l.nodes().isEmpty())throw new IllegalArgumentException("LOGIC_EMPTY");var nodes=new HashMap<Integer,LogicNode>();for(var n:l.nodes())if(nodes.put(n.id(),n)!=null)throw new IllegalArgumentException("NODE_DUPLICATE");
            for(var n:l.nodes()){String op=n.operation().toString();int arity=switch(op){case "zhizi:const_true","zhizi:const_false","zhizi:dataref"->0;case "zhizi:not"->1;case "zhizi:and","zhizi:or","zhizi:compare"->2;default->throw new IllegalArgumentException("LOGIC_OP");};
                if(n.inputs().size()!=arity||n.reference().isPresent()!=op.equals("zhizi:dataref")||n.reference().filter(r->!d.refs().contains(r)).isPresent())throw new IllegalArgumentException("LOGIC_ARITY_OR_REF");}
            var visiting=new HashSet<Integer>();var done=new HashSet<Integer>();for(var n:l.nodes())visit(n.id(),nodes,visiting,done);}
    }
    private static void visit(int id,Map<Integer,LogicNode> nodes,Set<Integer> visiting,Set<Integer> done){if(done.contains(id))return;if(!nodes.containsKey(id)||!visiting.add(id))throw new IllegalArgumentException("LOGIC_CYCLE_OR_MISSING");for(int i:nodes.get(id).inputs())visit(i,nodes,visiting,done);visiting.remove(id);done.add(id);}
    public static boolean evaluate(LogicDraft d,java.util.function.Predicate<DataRef> owned){validate(d);var values=new HashMap<Integer,Boolean>();for(var n:d.nodes())eval(n.id(),d,owned,values);return values.get(d.nodes().getLast().id());}
    private static boolean eval(int id,LogicDraft d,java.util.function.Predicate<DataRef> owned,Map<Integer,Boolean> values){if(values.containsKey(id))return values.get(id);var n=d.nodes().stream().filter(x->x.id()==id).findFirst().orElseThrow();var in=n.inputs().stream().map(i->eval(i,d,owned,values)).toList();boolean v=switch(n.operation().getPath()){case "const_true"->true;case "const_false"->false;case "dataref"->owned.test(n.reference().orElseThrow());case "not"->!in.getFirst();case "and"->in.get(0)&&in.get(1);case "or"->in.get(0)||in.get(1);case "compare"->in.get(0).equals(in.get(1));default->throw new IllegalArgumentException("LOGIC_OP");};values.put(id,v);return v;}
}
