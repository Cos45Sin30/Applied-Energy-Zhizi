package cn.blockforge.zhizi.management;

import com.google.gson.*;
import com.google.gson.stream.*;
import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** Byte/string/depth/collection limits run before allocating JSON trees or typed IR. */
public final class BoundedManagementJson {
    private BoundedManagementJson(){}
    public static JsonObject parse(byte[] bytes,int max){
        if(bytes==null || bytes.length>max)throw new IllegalArgumentException("PAYLOAD_LIMIT");
        try{
            String text=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
            // Lexical pass bounds decoded strings before nextString/nextName allocate them.
            int depth=0,length=0,token=0;boolean string=false,escaped=false;
            for(int i=0;i<text.length();i++){char c=text.charAt(i);
                if(string){
                    if(escaped){if(c=='u'){if(i+4>=text.length())throw new IllegalArgumentException("JSON");
                        for(int n=1;n<=4;n++)if(Character.digit(text.charAt(i+n),16)<0)throw new IllegalArgumentException("JSON");i+=4;
                    }else if("\"\\/bfnrt".indexOf(c)<0)throw new IllegalArgumentException("JSON");escaped=false;length++;
                    }else if(c=='\\')escaped=true;else if(c=='\"'){string=false;continue;}else{if(c<32)throw new IllegalArgumentException("JSON");length++;}
                    if(length>1024)throw new IllegalArgumentException("STRING_LIMIT");
                }else if(c=='\"'){string=true;length=0;token=0;}
                else if(c=='{'||c=='['){if(++depth>100)throw new IllegalArgumentException("DEPTH_LIMIT");token=0;}
                else if(c=='}'||c==']'){if(--depth<0)throw new IllegalArgumentException("JSON");token=0;}
                else if(c==','||c==':'||Character.isWhitespace(c))token=0;
                else if(++token>128)throw new IllegalArgumentException("TOKEN_LIMIT");
            }
            if(string||escaped||depth!=0)throw new IllegalArgumentException("JSON");
            try(JsonReader reader=new JsonReader(new StringReader(text))){reader.setLenient(false);
                JsonElement tree=read(reader,0,new int[]{0});if(reader.peek()!=JsonToken.END_DOCUMENT || !tree.isJsonObject())throw new IllegalArgumentException("JSON");
                return tree.getAsJsonObject();}
        }catch(IOException|IllegalStateException ex){throw new IllegalArgumentException("MALFORMED_REQUEST",ex);}
    }
    private static String unicode(String value){
        for(int i=0;i<value.length();i++){char c=value.charAt(i);if(Character.isHighSurrogate(c)){
            if(++i>=value.length()||!Character.isLowSurrogate(value.charAt(i)))throw new IllegalArgumentException("UNICODE");
        }else if(Character.isLowSurrogate(c))throw new IllegalArgumentException("UNICODE");}return value;
    }
    private static JsonElement read(JsonReader reader,int depth,int[] count)throws IOException{
        if(depth>100 || ++count[0]>8192)throw new IllegalArgumentException("JSON_LIMIT");
        return switch(reader.peek()){
            case BEGIN_OBJECT->{reader.beginObject();var object=new JsonObject();int fields=0;
                while(reader.hasNext()){if(++fields>64)throw new IllegalArgumentException("FIELD_LIMIT");String key=unicode(reader.nextName());
                    if(object.has(key))throw new IllegalArgumentException("DUPLICATE_FIELD");object.add(key,read(reader,depth+1,count));}reader.endObject();yield object;}
            case BEGIN_ARRAY->{reader.beginArray();var array=new JsonArray();while(reader.hasNext()){
                if(array.size()>=256)throw new IllegalArgumentException("LIST_LIMIT");array.add(read(reader,depth+1,count));}reader.endArray();yield array;}
            case STRING->new JsonPrimitive(unicode(reader.nextString()));
            case NUMBER->new JsonPrimitive(new java.math.BigDecimal(reader.nextString()));
            case BOOLEAN->new JsonPrimitive(reader.nextBoolean());
            case NULL->{reader.nextNull();yield JsonNull.INSTANCE;}
            default->throw new IllegalArgumentException("JSON");
        };
    }
    public static byte[] encode(JsonObject object,int max){
        byte[] bytes=object.toString().getBytes(StandardCharsets.UTF_8);parse(bytes,max);return bytes;
    }
    public static void fields(JsonObject o,String... names){if(!o.keySet().equals(Set.of(names)))throw new IllegalArgumentException("FIELDS");}
    public static String string(JsonObject o,String key,int max){var e=o.get(key);
        if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isString())throw new IllegalArgumentException("STRING");
        String value=e.getAsString();if(value.length()>max)throw new IllegalArgumentException("STRING_LIMIT");return value;}
    public static long number(JsonObject o,String key){try{var e=o.get(key);if(!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isNumber())throw new IllegalArgumentException("NUMBER");
        return e.getAsBigDecimal().longValueExact();}catch(RuntimeException ex){throw new IllegalArgumentException("NUMBER");}}
    public static int integer(JsonObject o,String key){long value=number(o,key);if(value<Integer.MIN_VALUE||value>Integer.MAX_VALUE)throw new IllegalArgumentException("NUMBER");return (int)value;}
    public static boolean bool(JsonObject o,String key){var e=o.get(key);if(e==null||!e.isJsonPrimitive()||!e.getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException("BOOL");return e.getAsBoolean();}
    public static UUID uuid(JsonObject o,String key){String text=string(o,key,36);UUID id=UUID.fromString(text);if(!id.toString().equals(text))throw new IllegalArgumentException("UUID");return id;}
    public static UUID nullableUuid(JsonObject o,String key){return o.get(key).isJsonNull()?null:uuid(o,key);}
    public static void uuid(JsonObject o,String key,UUID id){if(id==null)o.add(key,JsonNull.INSTANCE);else o.addProperty(key,id.toString());}
}
