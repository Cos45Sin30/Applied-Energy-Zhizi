package cn.blockforge.zhizi.computer.menu;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.menu.ComputerJson.*;
import cn.blockforge.zhizi.computer.core.TypedDocumentCodec;
import cn.blockforge.zhizi.computer.core.ComputerComposition;
import com.google.gson.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Strict command grammar. Physical item movement is exclusively vanilla container slots. */
public final class ComputerWire {
    private ComputerWire(){}
    public static JsonObject decode(byte[] bytes){var o=parse(bytes,16000);String command=string(o,"command",32);
        switch(command){
            case "refresh" -> keys(o,"command");
            case "page" -> {keys(o,"command","search","cursor","limit");string(o,"search",128);string(o,"cursor",64);number(o,"limit",1,32);}
            case "recipes" -> {keys(o,"command","page");number(o,"page",0,128);}
            case "select_host" -> {keys(o,"command","host","selection");UUID.fromString(string(o,"host",36));number(o,"selection",0,Long.MAX_VALUE);}
            case "set_ref" -> {keys(o,"command","position","ref","draft");number(o,"position",0,8);number(o,"draft",0,Long.MAX_VALUE);TypedDocumentCodec.ref(o.getAsJsonObject("ref"));}
            case "clear_ref" -> {keys(o,"command","position","draft");number(o,"position",0,8);number(o,"draft",0,Long.MAX_VALUE);}
            case "recipe" -> {keys(o,"command","recipe","draft");ResourceLocation.parse(string(o,"recipe",240));number(o,"draft",0,Long.MAX_VALUE);}
            case "preview" -> keys(o,"command");
            case "start_inference" -> {keys(o,"command","draft","operation");number(o,"draft",0,Long.MAX_VALUE);operation(o);}
            case "read_document" -> {keys(o,"command","type");ResourceLocation.parse(string(o,"type",240));}
            case "compose" -> {
                keys(o,"command","type","mode","name","entryRevision","inputs");
                type(o);
                EncodingMode.valueOf(string(o,"mode",16));
                string(o,"name",80);
                number(o,"entryRevision",0,Long.MAX_VALUE);
                var inputs = array(o,"inputs",ComputerComposition.CELL_COUNT);
                if (inputs.size() != ComputerComposition.CELL_COUNT) throw new IllegalArgumentException("PROGRAM_INPUTS");
                for (var input : inputs) if (!input.isJsonNull()) TypedDocumentCodec.ref(input.getAsJsonObject());
            }
            case "save" -> {keys(o,"command","document","entryRevision","operation");TypedDocumentCodec.validate(TypedDocumentCodec.decode(o.getAsJsonObject("document")));number(o,"entryRevision",0,Long.MAX_VALUE);operation(o);}
            case "start_task" -> {keys(o,"command","type","operation");ResourceLocation.parse(string(o,"type",240));operation(o);}
            case "stop_task" -> {keys(o,"command","task");UUID.fromString(string(o,"task",36));}
            default -> throw new IllegalArgumentException("UNKNOWN_COMMAND");
        }return o;
    }
    public static boolean mutation(JsonObject o){return !Set.of("refresh","page","read_document","preview","recipes").contains(string(o,"command",32));}
    public static OperationId operation(JsonObject o){return new OperationId(UUID.fromString(string(o,"operation",36)));}
    public static JsonObject command(String name){var o=new JsonObject();o.addProperty("command",name);return o;}
    public static DataTypeId type(JsonObject o){return new DataTypeId(ResourceLocation.parse(string(o,"type",240)));}
}
