package cn.blockforge.zhizi.management;

import com.google.gson.*;
import java.util.UUID;
import static cn.blockforge.zhizi.management.BoundedManagementJson.*;

/** C7 request contract. Selection is an assertion against server state; only SELECT changes it. */
public record ManagementRequest(int containerId,UUID sessionId,long requestId,UUID selection,
    Operation operation,ManagementService.Revisions expected,int offset,int limit,String search,UUID target,JsonObject command) {
    public enum Operation { DISCOVER, SELECT, DEVICES, VARIABLES, RULES, GET_VARIABLE, GET_RULE, DIAGNOSTICS, RESOURCES, APPLY, WORKSPACE_PORTS, SFM_IMPORT, SFM_EXPORT, SFM_LABELS, LOCATE_DEVICE, CODE_EXPORT }
    public ManagementRequest {
        if(containerId<0 || sessionId==null || requestId<0 || operation==null || expected==null
            || expected.program()<0 || expected.membership()<0 || expected.config()<0
            || offset<0 || limit<1 || limit>32 || search==null || search.length()>128 || command==null)
            throw new IllegalArgumentException("INVALID_REQUEST");command=command.deepCopy();
    }
    @Override public JsonObject command(){return command.deepCopy();}
    public boolean mutation(){return operation==Operation.APPLY || operation==Operation.SFM_IMPORT;}
    public byte[] encode(){var o=new JsonObject();o.addProperty("container",containerId);uuid(o,"session",sessionId);o.addProperty("request",requestId);
        uuid(o,"selection",selection);o.addProperty("op",operation.name());o.addProperty("programExpected",expected.program());
        o.addProperty("membershipExpected",expected.membership());o.addProperty("configExpected",expected.config());
        o.addProperty("offset",offset);o.addProperty("limit",limit);o.addProperty("search",search);uuid(o,"target",target);o.add("command",command);
        return BoundedManagementJson.encode(o,16384);
    }
    public static ManagementRequest decode(byte[] bytes){var o=parse(bytes,16384);
        fields(o,"container","session","request","selection","op","programExpected","membershipExpected","configExpected","offset","limit","search","target","command");
        return new ManagementRequest(integer(o,"container"),uuid(o,"session"),number(o,"request"),nullableUuid(o,"selection"),Operation.valueOf(string(o,"op",24)),
            new ManagementService.Revisions(number(o,"programExpected"),number(o,"membershipExpected"),number(o,"configExpected")),integer(o,"offset"),integer(o,"limit"),
            string(o,"search",128),nullableUuid(o,"target"),o.getAsJsonObject("command"));
    }
}
