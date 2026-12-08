package cn.blockforge.zhizi.management;

import com.google.gson.*;
import java.util.*;
import static cn.blockforge.zhizi.management.BoundedManagementJson.*;

/** Bounded display data, never authority. details contains one typed IR entry or finite summaries. */
public record ManagementSnapshot(int containerId,UUID sessionId,long requestId,UUID selection,String operation,String status,
    ManagementService.Revisions revisions,int offset,int total,boolean canEdit,boolean canOwn,
    List<Row> rows,JsonObject details) {
    public record Row(UUID id,UUID instanceId,String name,String kind,String state,boolean editable,String dimension,int x,int y,int z){}
    public ManagementSnapshot{rows=List.copyOf(rows);details=details.deepCopy();if(rows.size()>32)throw new IllegalArgumentException("ROW_LIMIT");}
    @Override public JsonObject details(){return details.deepCopy();}
    public byte[] encode(){var o=new JsonObject();o.addProperty("container",containerId);uuid(o,"session",sessionId);o.addProperty("request",requestId);uuid(o,"selection",selection);
        o.addProperty("op",operation);o.addProperty("status",status);o.addProperty("program",revisions.program());o.addProperty("membership",revisions.membership());o.addProperty("config",revisions.config());
        o.addProperty("offset",offset);o.addProperty("total",total);o.addProperty("edit",canEdit);o.addProperty("owner",canOwn);var array=new JsonArray();
        for(var row:rows){var r=new JsonObject();uuid(r,"id",row.id());uuid(r,"instance",row.instanceId());r.addProperty("name",row.name());r.addProperty("kind",row.kind());
            r.addProperty("state",row.state());r.addProperty("edit",row.editable());r.addProperty("dimension",row.dimension());r.addProperty("x",row.x());r.addProperty("y",row.y());r.addProperty("z",row.z());array.add(r);}
        o.add("rows",array);o.add("details",details);return BoundedManagementJson.encode(o,24576);
    }
    public static ManagementSnapshot decode(byte[] bytes){var o=parse(bytes,24576);
        fields(o,"container","session","request","selection","op","status","program","membership","config","offset","total","edit","owner","rows","details");
        var array=o.getAsJsonArray("rows");if(array.size()>32)throw new IllegalArgumentException("ROW_LIMIT");List<Row> rows=new ArrayList<>(array.size());
        for(var entry:array){var r=entry.getAsJsonObject();fields(r,"id","instance","name","kind","state","edit","dimension","x","y","z");
            rows.add(new Row(uuid(r,"id"),uuid(r,"instance"),string(r,"name",64),string(r,"kind",32),string(r,"state",256),bool(r,"edit"),string(r,"dimension",256),integer(r,"x"),integer(r,"y"),integer(r,"z")));}
        return new ManagementSnapshot(integer(o,"container"),uuid(o,"session"),number(o,"request"),nullableUuid(o,"selection"),string(o,"op",24),string(o,"status",64),
            new ManagementService.Revisions(number(o,"program"),number(o,"membership"),number(o,"config")),integer(o,"offset"),integer(o,"total"),bool(o,"edit"),bool(o,"owner"),rows,o.getAsJsonObject("details"));
    }
}
