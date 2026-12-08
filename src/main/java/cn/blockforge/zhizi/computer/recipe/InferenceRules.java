package cn.blockforge.zhizi.computer.recipe;

import cn.blockforge.zhizi.computer.books.BookCatalogParser;
import com.google.gson.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;

/** Pure recipe parsing, graph validation and nine-position matching. No registry/bootstrap dependency. */
public final class InferenceRules {
    public record Input(int position, String type) {}
    public record Recipe(String id, String provider, List<Input> inputs, boolean shaped, int compute, int duration, int ru, String result) {
        public Recipe { inputs=List.copyOf(inputs); }
        public String signature() {
            try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(toString().getBytes(StandardCharsets.UTF_8))); }
            catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        }
    }
    private InferenceRules() {}
    public static Recipe parse(byte[] bytes) {
        if (bytes.length>65536) throw new IllegalArgumentException("recipe byte bound");
        var o=JsonParser.parseString(BookCatalogParser.text(bytes)).getAsJsonObject(); BookCatalogParser.integer(o,"schema",1,1);
        String id=BookCatalogParser.resource(BookCatalogParser.string(o,"id")), result=BookCatalogParser.resource(BookCatalogParser.string(o,"resultType"));
        String provider=o.has("providerCondition")?BookCatalogParser.string(o,"providerCondition"):"";
        if (!provider.isEmpty() && !provider.matches("[a-z0-9_]{1,64}")) throw new IllegalArgumentException("provider condition");
        var inputs=new ArrayList<Input>(); var positions=new HashSet<Integer>();
        var array=o.getAsJsonArray("inputs"); if (array==null || array.isEmpty() || array.size()>9) throw new IllegalArgumentException("recipe input bound");
        for (var element:array) {
            var e=element.getAsJsonObject(); int p=BookCatalogParser.integer(e,"position",0,8);
            String type=BookCatalogParser.resource(BookCatalogParser.string(e,"type"));
            if (!positions.add(p) || type.equals(result)) throw new IllegalArgumentException("recipe duplicate position/self reference");
            inputs.add(new Input(p,type));
        }
        inputs.sort(Comparator.comparingInt(Input::position));
        boolean shaped=o.has("shaped3x3");
        if (shaped) {
            var shape=o.getAsJsonObject("shaped3x3"); var pattern=shape.getAsJsonArray("pattern"); var key=shape.getAsJsonObject("key");
            if (pattern==null || pattern.size()!=3 || key==null || key.size()>9) throw new IllegalArgumentException("shaped grid");
            var declared=new ArrayList<Input>();
            for (int row=0;row<3;row++) {
                String line=pattern.get(row).getAsString(); if (line.length()!=3) throw new IllegalArgumentException("shaped width");
                for (int col=0;col<3;col++) if (line.charAt(col)!=' ') {
                    String symbol=String.valueOf(line.charAt(col));
                    if (!key.has(symbol)) throw new IllegalArgumentException("shaped key");
                    declared.add(new Input(row*3+col,BookCatalogParser.resource(key.get(symbol).getAsString())));
                }
            }
            if (!declared.equals(inputs)) throw new IllegalArgumentException("shaped/input disagreement");
        }
        return new Recipe(id,provider,inputs,shaped,BookCatalogParser.integer(o,"requiredCompute",1,1_000_000),
                BookCatalogParser.integer(o,"durationTicks",1,100_000_000),BookCatalogParser.integer(o,"memoryRU",1,1_000_000),result);
    }
    public static boolean matches(Recipe recipe, List<Optional<String>> grid) {
        if (grid.size()!=9 || grid.stream().filter(Optional::isPresent).count()!=recipe.inputs().size()) return false;
        if (recipe.shaped()) {
            for (var i:recipe.inputs()) if (!grid.get(i.position()).filter(i.type()::equals).isPresent()) return false;
            return true;
        }
        var expected=new TreeMap<String,Integer>(); var actual=new TreeMap<String,Integer>();
        recipe.inputs().forEach(i -> expected.merge(i.type(),1,Integer::sum));
        grid.forEach(c -> c.ifPresent(v -> actual.merge(v,1,Integer::sum))); return expected.equals(actual);
    }
    public static void validate(Collection<Recipe> recipes, Set<String> known, int maxCompute, int maxMemory) {
        if (recipes.size()>4096) throw new IllegalArgumentException("recipe total bound");
        var ids=new HashSet<String>(); var produced=new HashSet<String>(); var deps=new HashMap<String,Set<String>>();
        for (var r:recipes) {
            if (!ids.add(r.id()) || !known.contains(r.result()) || r.compute()>maxCompute || r.ru()>maxMemory)
                throw new IllegalArgumentException("duplicate/missing/unreachable hardware recipe " + r.id());
            produced.add(r.result());
            for (var i:r.inputs()) {
                if (!known.contains(i.type()) || i.type().equals(r.result())) throw new IllegalArgumentException("missing/self input " + r.id());
                deps.computeIfAbsent(r.result(),k->new HashSet<>()).add(i.type());
            }
        }
        var visiting=new HashSet<String>(); var done=new HashSet<String>();
        for (var type:deps.keySet()) visit(type,deps,visiting,done);
        var reached=new HashSet<>(known); reached.removeAll(produced);
        boolean changed;
        do { changed=false; for (var r:recipes) if (r.inputs().stream().allMatch(i->reached.contains(i.type()))) changed|=reached.add(r.result()); } while(changed);
        if (!reached.containsAll(produced)) throw new IllegalArgumentException("unreachable recipe graph");
    }
    private static void visit(String t, Map<String,Set<String>> deps, Set<String> visiting, Set<String> done) {
        if (done.contains(t)) return;
        if (!visiting.add(t)) throw new IllegalArgumentException("recipe cycle");
        for (var d:deps.getOrDefault(t,Set.of())) visit(d,deps,visiting,done);
        visiting.remove(t); done.add(t);
    }
}
