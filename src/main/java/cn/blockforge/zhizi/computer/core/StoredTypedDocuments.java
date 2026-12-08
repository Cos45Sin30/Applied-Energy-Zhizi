package cn.blockforge.zhizi.computer.core;

import static cn.blockforge.zhizi.computer.menu.ComputerJson.*;
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Same-SavedData append-only metadata; body uses explicit scalar JSON, never Gson reflection on MC types. */
public final class StoredTypedDocuments {
    public static final int MAX_DOCUMENTS=2048, MAX_TOTAL_BYTES=8*1024*1024, MAX_ENVELOPE_BYTES=MAX_TOTAL_BYTES*2+MAX_DOCUMENTS*1024;
    public record Document(UUID computer,UUID owner,String type,long revision,String hash,String body){}
    private final Map<String,Document> documents=new LinkedHashMap<>();
    private final Runnable dirty;
    public StoredTypedDocuments(Runnable dirty){this.dirty=dirty;}
    private static String key(UUID computer,String type,String hash){return computer+"/"+type+"/"+hash;}
    public Optional<Document> get(UUID computer,String type){return documents.values().stream().filter(d->d.computer().equals(computer)&&d.type().equals(type)).max(Comparator.comparingLong(Document::revision));}
    public Optional<Document> get(UUID computer,String type,String hash){return Optional.ofNullable(documents.get(key(computer,type,hash)));}
    public boolean room(UUID computer,String type,String body){String key=key(computer,type,hash(body));int size=body.getBytes(StandardCharsets.UTF_8).length;
        int previous=documents.containsKey(key)?documents.get(key).body().getBytes(StandardCharsets.UTF_8).length:0;
        return (documents.containsKey(key)||documents.size()<MAX_DOCUMENTS)&&size<=15000
            &&documents.values().stream().mapToInt(d->d.body().getBytes(StandardCharsets.UTF_8).length).sum()-previous+size<=MAX_TOTAL_BYTES;}
    public void put(Document d){if(!room(d.computer(),d.type(),d.body()))throw new IllegalStateException("DOCUMENT_CAPACITY");documents.put(key(d.computer(),d.type(),d.hash()),d);dirty.run();}
    public String serialize(){var root=new JsonObject();root.addProperty("schema",1);var list=new JsonArray();for(var d:documents.values()){var o=new JsonObject();o.addProperty("computer",d.computer().toString());o.addProperty("owner",d.owner().toString());o.addProperty("type",d.type());o.addProperty("revision",d.revision());o.addProperty("hash",d.hash());o.addProperty("body",d.body());list.add(o);}root.add("documents",list);return root.toString();}
    public static StoredTypedDocuments restore(String raw,ComputerStore store,Runnable dirty){
        if(raw.getBytes(StandardCharsets.UTF_8).length>MAX_ENVELOPE_BYTES)throw new IllegalArgumentException("DOCUMENT_BYTES");
        // Envelope contains up to 2048 separately bounded documents; parse each body with the strict wire parser.
        var root=parse(raw.getBytes(StandardCharsets.UTF_8),MAX_ENVELOPE_BYTES,MAX_DOCUMENTS,15000,MAX_DOCUMENTS*32);keys(root,"schema","documents");if(number(root,"schema",1,1)!=1)throw new IllegalArgumentException("DOCUMENT_SCHEMA");
        var result=new StoredTypedDocuments(dirty);var list=root.getAsJsonArray("documents");if(list==null||list.size()>MAX_DOCUMENTS)throw new IllegalArgumentException("DOCUMENT_COUNT");
        for(var e:list){var o=e.getAsJsonObject();keys(o,"computer","owner","type","revision","hash","body");UUID computer=UUID.fromString(string(o,"computer",36)),owner=UUID.fromString(string(o,"owner",36));String type=string(o,"type",240),body=string(o,"body",15000),hash=string(o,"hash",64);long revision=number(o,"revision",1,Long.MAX_VALUE);
            var draft=TypedDocumentCodec.decode(parse(body.getBytes(StandardCharsets.UTF_8),15000));TypedDocumentCodec.validate(draft);
            if(!draft.typeId().value().toString().equals(type)||store.domain(computer).filter(domain->domain.owner().equals(owner)).isEmpty()||!hash.equals(hash(body))||result.get(computer,type,hash).isPresent())throw new IllegalArgumentException("DOCUMENT_IDENTITY");
            result.put(new Document(computer,owner,type,revision,hash,body));}
        return result;
    }
    public static String hash(String body){try{return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8)));}catch(java.security.NoSuchAlgorithmException e){throw new IllegalStateException(e);}}
}
