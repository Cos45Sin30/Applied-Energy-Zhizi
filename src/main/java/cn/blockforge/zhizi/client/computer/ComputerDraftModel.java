package cn.blockforge.zhizi.client.computer;

import cn.blockforge.zhizi.computer.core.TypedDocumentCodec;
import cn.blockforge.zhizi.computer.menu.ComputerJson;
import com.google.gson.*;
import java.util.*;

/** Editable scalar fields survive failed saves, old ACKs and background summary responses. */
public final class ComputerDraftModel {
    private JsonObject document;private long version,entryRevision;private boolean dirty;
    public JsonObject document(){return document;}
    public long version(){return version;}
    public long entryRevision(){return entryRevision;}
    public boolean dirty(){return dirty;}
    public void newDocument(String mode,UUID owner){var d=new JsonObject();d.addProperty("mode",mode);d.addProperty("type","zhizi:user/"+owner+"/"+UUID.randomUUID());d.addProperty("name",mode.toLowerCase(Locale.ROOT));d.add("refs",new JsonArray());
        switch(mode){case "SOFTWARE"->{var p=new JsonObject();p.addProperty("behavior","finite_counter");p.addProperty("duration","200");d.add("parameters",p);d.add("features",new JsonArray());d.addProperty("ru",1);}case "SCORE"->{d.addProperty("bpm",120);d.add("events",new JsonArray());}case "LOGIC"->{var n=new JsonObject();n.addProperty("id",0);n.addProperty("op","zhizi:const_true");n.add("inputs",new JsonArray());var a=new JsonArray();a.add(n);d.add("nodes",a);}default->throw new IllegalArgumentException("MODE");}
        document=d;entryRevision=0;changed();}
    public void changed(){version++;dirty=true;}
    public void text(JsonObject object,String key,String value,int max){object.addProperty(key,ComputerJson.checked(value,max));changed();}
    public void integer(JsonObject object,String key,String value){if(!value.matches("[0-9]{1,6}"))throw new IllegalArgumentException("INTEGER");object.addProperty(key,Integer.parseInt(value));changed();}
    public boolean receive(JsonObject incoming,long sentVersion,boolean explicitRead){
        var copy=incoming.deepCopy();long revision=copy.remove("entryRevision").getAsLong();TypedDocumentCodec.validate(TypedDocumentCodec.decode(copy));
        if(explicitRead){if(dirty)return false;document=copy;entryRevision=revision;version++;return true;}
        if(document==null||!document.get("type").equals(copy.get("type")))return false;
        entryRevision=revision;if(version==sentVersion){document=copy;dirty=false;}return true;
    }
    public void allowRead(){document=null;dirty=false;version++;entryRevision=0;}
    public boolean acceptComposition(JsonObject incoming,long expectedVersion){
        if(document==null||version!=expectedVersion||!document.get("type").equals(incoming.get("type"))
            ||entryRevision!=incoming.get("entryRevision").getAsLong())return false;
        var copy=incoming.deepCopy();
        copy.remove("entryRevision");
        TypedDocumentCodec.validate(TypedDocumentCodec.decode(copy));
        document=copy;
        changed();
        return true;
    }
}
