package cn.blockforge.zhizi.computer.menu;

import com.google.gson.*;
import com.google.gson.stream.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Bounded UTF-8 tree codec shared by transport and durable typed documents; never reflective. */
public final class ComputerJson {
    private ComputerJson() {}
    public static JsonObject parse(byte[] bytes, int max) { return parse(bytes,max,256,2048,4096); }
    public static JsonObject parse(byte[] bytes,int max,int listMax,int stringMax,int tokenMax) {
        if(bytes.length>max) throw new IllegalArgumentException("JSON_BYTES");
        try {
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            var reader=new JsonReader(new StringReader(text));reader.setLenient(false);
            JsonElement tree=read(reader,0,new int[]{0},listMax,stringMax,tokenMax);
            if(reader.peek()!=JsonToken.END_DOCUMENT || !tree.isJsonObject())throw new IllegalArgumentException("JSON_TRAILING");
            return tree.getAsJsonObject();
        }catch(IOException e){throw new IllegalArgumentException("JSON_UTF8",e);}
    }
    private static JsonElement read(JsonReader r,int depth,int[] tokens,int listMax,int stringMax,int tokenMax)throws IOException {
        if(depth>12 || ++tokens[0]>tokenMax)throw new IllegalArgumentException("JSON_DEPTH_OR_TOKENS");
        return switch(r.peek()) {
            case BEGIN_OBJECT -> {r.beginObject();var o=new JsonObject();int n=0;while(r.hasNext()){
                String key=checked(r.nextName(),128);if(++n>64||o.has(key))throw new IllegalArgumentException("JSON_KEYS");o.add(key,read(r,depth+1,tokens,listMax,stringMax,tokenMax));
            }r.endObject();yield o;}
            case BEGIN_ARRAY -> {r.beginArray();var a=new JsonArray();while(r.hasNext()){if(a.size()>=listMax)throw new IllegalArgumentException("JSON_LIST");a.add(read(r,depth+1,tokens,listMax,stringMax,tokenMax));}r.endArray();yield a;}
            case STRING -> new JsonPrimitive(checked(r.nextString(),stringMax));
            case NUMBER -> {String s=r.nextString();if(s.length()>32||!Double.isFinite(Double.parseDouble(s)))throw new IllegalArgumentException("JSON_NUMBER");yield new JsonPrimitive(new java.math.BigDecimal(s));}
            case BOOLEAN -> new JsonPrimitive(r.nextBoolean());
            case NULL -> {r.nextNull();yield JsonNull.INSTANCE;}
            default -> throw new IllegalArgumentException("JSON_TOKEN");
        };
    }
    public static String checked(String s,int max){
        if(s==null||s.length()>max)throw new IllegalArgumentException("TEXT_BOUND");
        for(int i=0;i<s.length();i++){char c=s.charAt(i);if(Character.isHighSurrogate(c)){if(++i>=s.length()||!Character.isLowSurrogate(s.charAt(i)))throw new IllegalArgumentException("LONE_SURROGATE");}
            else if(Character.isLowSurrogate(c))throw new IllegalArgumentException("LONE_SURROGATE");}
        return s;
    }
    public static byte[] bytes(JsonObject tree,int max){byte[] b=checked(tree.toString(),max).getBytes(StandardCharsets.UTF_8);if(b.length>max)throw new IllegalArgumentException("JSON_BYTES");return b;}
    public static void keys(JsonObject o,String... allowed){var set=Set.of(allowed);if(!set.containsAll(o.keySet()))throw new IllegalArgumentException("UNKNOWN_FIELD");}
    public static String string(JsonObject o,String key,int max){var v=o.get(key);if(v==null||!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isString())throw new IllegalArgumentException("STRING_"+key);return checked(v.getAsString(),max);}
    public static long number(JsonObject o,String key,long min,long max){var v=o.get(key);if(v==null||!v.isJsonPrimitive()||!v.getAsJsonPrimitive().isNumber())throw new IllegalArgumentException("NUMBER_"+key);
        long n;try{n=v.getAsBigDecimal().longValueExact();}catch(ArithmeticException e){throw new IllegalArgumentException("INTEGER_"+key);}if(n<min||n>max)throw new IllegalArgumentException("RANGE_"+key);return n;}
    public static JsonArray array(JsonObject o,String key,int max){var v=o.get(key);if(v==null||!v.isJsonArray()||v.getAsJsonArray().size()>max)throw new IllegalArgumentException("ARRAY_"+key);return v.getAsJsonArray();}
}
