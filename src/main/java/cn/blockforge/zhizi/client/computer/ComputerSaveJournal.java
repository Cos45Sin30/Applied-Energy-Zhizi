package cn.blockforge.zhizi.client.computer;

import cn.blockforge.zhizi.computer.core.StoredTypedDocuments;
import cn.blockforge.zhizi.computer.core.TypedDocumentCodec;
import cn.blockforge.zhizi.computer.menu.ComputerJson;
import cn.blockforge.zhizi.computer.menu.ComputerWire;
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** One immutable save intent survives transport timeouts. Editor changes cannot change its operation/body. */
public final class ComputerSaveJournal {
    public record Route(UUID domain,UUID host,long selection) {
        public Route { Objects.requireNonNull(domain);Objects.requireNonNull(host);if(selection<0)throw new IllegalArgumentException("SAVE_ROUTE"); }
    }
    public record Intent(byte[] documentBytes,String hash,long expectedEntryRevision,UUID operation,long editorVersion,Route route) {
        public Intent { documentBytes=documentBytes.clone();Objects.requireNonNull(hash);Objects.requireNonNull(operation);Objects.requireNonNull(route); }
        @Override public byte[] documentBytes(){return documentBytes.clone();}
    }
    private Intent intent;
    private final LinkedHashMap<Long,Long> attempts=new LinkedHashMap<>();
    private long latestRequest=-1,latestView=-1;
    private boolean rejected,uncertain;
    public Optional<Intent> intent(){return Optional.ofNullable(intent);}
    public boolean present(){return intent!=null;}
    public boolean unresolved(){return present()&&!rejected;}
    public boolean rejected(){return rejected;}
    public boolean uncertain(){return uncertain;}
    public Intent prepare(JsonObject document,long expectedEntryRevision,long editorVersion,Route route){
        if(unresolved())return intent;
        var draft=TypedDocumentCodec.decode(document);TypedDocumentCodec.validate(draft);
        byte[] bytes=ComputerJson.bytes(TypedDocumentCodec.encode(draft),15000);
        String hash=StoredTypedDocuments.hash(new String(bytes,StandardCharsets.UTF_8));
        if(intent!=null&&intent.hash().equals(hash)&&intent.expectedEntryRevision()==expectedEntryRevision&&intent.route().equals(route))return intent;
        if(expectedEntryRevision<0||editorVersion<0)throw new IllegalArgumentException("SAVE_REVISION");
        intent=new Intent(bytes,hash,expectedEntryRevision,UUID.randomUUID(),editorVersion,route);
        attempts.clear();latestRequest=latestView=-1;rejected=uncertain=false;return intent;
    }
    public JsonObject command(){
        if(intent==null)throw new IllegalStateException("NO_SAVE_INTENT");
        var command=ComputerWire.command("save");command.add("document",ComputerJson.parse(intent.documentBytes(),15000));
        command.addProperty("entryRevision",intent.expectedEntryRevision());command.addProperty("operation",intent.operation().toString());return command;
    }
    public boolean commandMatches(JsonObject command){return present()&&command().equals(command);}
    public boolean routeMatches(Route route){return present()&&intent.route().domain().equals(route.domain())&&intent.route().host().equals(route.host());}
    public void attempt(long view,long request){
        if(intent==null||request<0||view<0)throw new IllegalStateException("NO_SAVE_INTENT");
        attempts.put(request,view);latestRequest=request;latestView=view;rejected=uncertain=false;
        while(attempts.size()>8)attempts.remove(attempts.keySet().iterator().next());
    }
    public boolean matchesAttempt(long view,long request){return present()&&Objects.equals(attempts.get(request),view);}
    public void timeout(){if(intent!=null)uncertain=true;}
    /** Only a latest reply explicitly produced by EncodingService may establish non-commit. */
    public boolean refusal(JsonObject outcome,long view,long request){
        if(intent==null||request!=latestRequest||view!=latestView||outcome==null)return false;
        if(!outcome.has("operation")||!intent.operation().toString().equals(outcome.get("operation").getAsString())
                ||!outcome.has("hash")||!intent.hash().equals(outcome.get("hash").getAsString())
                ||!outcome.has("definitive")||!outcome.get("definitive").getAsJsonPrimitive().isBoolean()
                ||!outcome.get("definitive").getAsBoolean())return false;
        rejected=true;uncertain=false;return true;
    }
    /** Success clears the intent only after its original body/hash/revision has been reconciled. */
    public boolean committed(JsonObject incoming,ComputerDraftModel editor){
        if(intent==null)return false;
        var document=incoming.deepCopy();long revision=ComputerJson.number(document,"entryRevision",1,Long.MAX_VALUE);document.remove("entryRevision");
        var draft=TypedDocumentCodec.decode(document);TypedDocumentCodec.validate(draft);
        String hash=StoredTypedDocuments.hash(TypedDocumentCodec.encode(draft).toString());
        if(!intent.hash().equals(hash)||revision!=Math.incrementExact(intent.expectedEntryRevision()))return false;
        editor.receive(incoming,intent.editorVersion(),false);
        intent=null;attempts.clear();latestRequest=latestView=-1;rejected=uncertain=false;return true;
    }
}
