package cn.blockforge.zhizi.computer.payload;

import cn.blockforge.zhizi.computer.core.ComputerDefinitionSnapshot;
import cn.blockforge.zhizi.computer.menu.ComputerJson;
import com.google.gson.*;
import java.util.*;

/** Public definitions only. Never contains owned data, document bodies, volumes, players or permissions. */
public final class PublicComputerDefinitionView {
    private PublicComputerDefinitionView() { }
    public static final int PAGE_BYTES=24000,MAX_PAGES=4096,MAX_TOTAL_BYTES=8*1024*1024;
    public record Snapshot(long epoch,List<JsonObject> types,List<JsonObject> recipes) {
        public Snapshot { types=types.stream().map(JsonObject::deepCopy).toList();recipes=recipes.stream().map(JsonObject::deepCopy).toList(); }
    }
    public static List<byte[]> pages(ComputerDefinitionSnapshot source) {
        var entries=new ArrayList<JsonObject>();
        var books=new HashMap<String,cn.blockforge.zhizi.computer.books.BookContracts.BookDescriptor>();
        source.books().byItem().values().forEach(b->books.put(b.typeId().value().toString(),b));
        source.dataTypes().values().stream().sorted(Comparator.comparing(d->d.id().value().toString())).forEach(d->{
            var row=new JsonObject();row.addProperty("kind","type");row.addProperty("id",d.id().value().toString());row.addProperty("name",d.nameKey());row.addProperty("icon",d.iconRef().toString());
            var b=books.get(d.id().value().toString());if(b!=null){row.addProperty("fallback",b.fallbackTitle());row.addProperty("model",b.motifSource().toString());row.addProperty("field",b.coverTextureField());row.addProperty("size",b.coverSize());row.addProperty("x",b.motifCrop().x());row.addProperty("y",b.motifCrop().y());row.addProperty("w",b.motifCrop().width());row.addProperty("h",b.motifCrop().height());}entries.add(row);
        });
        source.recipes().values().stream().sorted(Comparator.comparing(r->r.id().toString())).forEach(r->{
            var row=new JsonObject();row.addProperty("kind","recipe");row.addProperty("id",r.id().toString());row.addProperty("result",r.resultType().value().toString());row.addProperty("cpu",r.requiredCompute());row.addProperty("ru",r.memoryRU());row.addProperty("ticks",r.durationTicks());
            var in=new JsonArray();r.inputs().forEach(i->{var v=new JsonObject();v.addProperty("position",i.position());v.addProperty("type",i.type().value().toString());in.add(v);});row.add("inputs",in);entries.add(row);
        });
        var pages=new ArrayList<byte[]>();int total=0;
        for(int start=0;start<entries.size()||start==0;start+=8){var page=new JsonObject();var array=new JsonArray();entries.subList(start,Math.min(start+8,entries.size())).forEach(array::add);page.add("entries",array);byte[] body=ComputerJson.bytes(page,PAGE_BYTES);pages.add(body);total+=body.length;}
        if(pages.size()>MAX_PAGES||total>MAX_TOTAL_BYTES)throw new IllegalArgumentException("PUBLIC_DEFINITION_BOUND");return List.copyOf(pages);
    }
    private static String id(JsonObject o,String key){String s=ComputerJson.string(o,key,240);if(!s.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))throw new IllegalArgumentException("PUBLIC_ID");return s;}
    public static Snapshot validate(long epoch,List<byte[]> pages) {
        if(epoch<0||pages.isEmpty()||pages.size()>MAX_PAGES)throw new IllegalArgumentException("PUBLIC_SCHEMA");
        int bytes=0;var types=new ArrayList<JsonObject>();var recipes=new ArrayList<JsonObject>();var typeIds=new HashSet<String>();var recipeIds=new HashSet<String>();
        for(var body:pages){bytes=Math.addExact(bytes,body.length);if(bytes>MAX_TOTAL_BYTES)throw new IllegalArgumentException("PUBLIC_BYTES");var page=ComputerJson.parse(body,PAGE_BYTES);var entries=page.getAsJsonArray("entries");if(entries==null||entries.size()>8)throw new IllegalArgumentException("PUBLIC_ROWS");
            for(var e:entries){var row=e.getAsJsonObject();String kind=ComputerJson.string(row,"kind",16),identity=id(row,"id");if(kind.equals("type")){if(types.size()>=16384||!typeIds.add(identity))throw new IllegalArgumentException("PUBLIC_TYPE");ComputerJson.string(row,"name",512);id(row,"icon");if(row.has("model")){id(row,"model");ComputerJson.string(row,"fallback",512);ComputerJson.string(row,"field",32);int size=(int)ComputerJson.number(row,"size",16,1024);int x=(int)ComputerJson.number(row,"x",0,size),y=(int)ComputerJson.number(row,"y",0,size),w=(int)ComputerJson.number(row,"w",1,size-1),h=(int)ComputerJson.number(row,"h",1,size-1);if(x+w>size||y+h>size)throw new IllegalArgumentException("PUBLIC_CROP");}types.add(row.deepCopy());}
                else if(kind.equals("recipe")){if(recipes.size()>=4096||!recipeIds.add(identity))throw new IllegalArgumentException("PUBLIC_RECIPE");id(row,"result");ComputerJson.number(row,"cpu",1,1000000);ComputerJson.number(row,"ru",1,1000000);ComputerJson.number(row,"ticks",1,100000000);var inputs=row.getAsJsonArray("inputs");if(inputs==null||inputs.isEmpty()||inputs.size()>9)throw new IllegalArgumentException("PUBLIC_INPUTS");var positions=new HashSet<Long>();for(var input:inputs){var in=input.getAsJsonObject();id(in,"type");if(!positions.add(ComputerJson.number(in,"position",0,8)))throw new IllegalArgumentException("PUBLIC_POSITION");}recipes.add(row.deepCopy());}else throw new IllegalArgumentException("PUBLIC_KIND");}
        }
        for(var r:recipes){if(!typeIds.contains(r.get("result").getAsString()))throw new IllegalArgumentException("PUBLIC_MISSING_RESULT");for(var in:r.getAsJsonArray("inputs"))if(!typeIds.contains(in.getAsJsonObject().get("type").getAsString()))throw new IllegalArgumentException("PUBLIC_MISSING_INPUT");}
        return new Snapshot(epoch,types,recipes);
    }
    public static final class Assembler {
        private UUID generation;private long epoch;private byte[][] bodies;private int received,bytes;
        public Optional<Snapshot> accept(UUID generation,long epoch,int index,int count,byte[] body){
            if(epoch<0||count<1||count>MAX_PAGES||index<0||index>=count||body.length>PAGE_BYTES)throw new IllegalArgumentException("PUBLIC_PAGE");
            if(!generation.equals(this.generation)){if(index!=0)return Optional.empty();this.generation=generation;this.epoch=epoch;bodies=new byte[count][];received=bytes=0;}
            if(epoch!=this.epoch||count!=bodies.length)throw new IllegalArgumentException("PUBLIC_GENERATION");
            if(bodies[index]!=null){if(!Arrays.equals(bodies[index],body))throw new IllegalArgumentException("PUBLIC_DUPLICATE");return Optional.empty();}
            bytes=Math.addExact(bytes,body.length);if(bytes>MAX_TOTAL_BYTES){clear();throw new IllegalArgumentException("PUBLIC_TOTAL");}bodies[index]=body.clone();received++;
            if(received!=count)return Optional.empty();var result=validate(epoch,Arrays.asList(bodies));clear();return Optional.of(result);
        }
        public void clear(){generation=null;bodies=null;received=bytes=0;}
    }
}
