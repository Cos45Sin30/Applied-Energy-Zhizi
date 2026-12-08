package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.logic.*;
import com.google.gson.*;
import java.util.*;
import static cn.blockforge.zhizi.management.BoundedManagementJson.*;

/** Incremental command and single-entry IR representations. Wrappers are decode-only, never validated
 * as complete programs: referenced variables and IDs are checked only in the actual whole candidate. */
public final class ManagementCommandCodec {
    private final JsonProgramCodec codec;
    public ManagementCommandCodec(JsonProgramCodec codec){this.codec=Objects.requireNonNull(codec);}
    private Program wrapper(JsonObject entry,boolean variable){
        var root=new JsonObject();root.addProperty("schemaVersion",1);root.addProperty("programId",new UUID(0,0).toString());
        root.addProperty("revision",0);root.addProperty("enabled",false);var values=new JsonArray();values.add(entry);
        root.add("variables",variable?values:new JsonArray());root.add("rules",variable?new JsonArray():values);
        var decoded=codec.decode(encode(root,16384));
        if(!(decoded.result() instanceof EvalResult.Known<Program> known))throw new IllegalArgumentException("INVALID_IR");return known.value();
    }
    public Program.Variable variable(JsonObject object){return wrapper(object,true).variables().getFirst();}
    public Program.Rule rule(JsonObject object){return wrapper(object,false).rules().getFirst();}
    private JsonObject entry(Program.Variable variable,Program.Rule rule){
        var p=new Program(1,new UUID(0,0),0,false,variable==null?List.of():List.of(variable),rule==null?List.of():List.of(rule));
        var root=parse(codec.encode(p),65536);return root.getAsJsonArray(variable==null?"rules":"variables").get(0).getAsJsonObject();
    }
    public JsonObject encodeVariable(Program.Variable value){return entry(value,null);}
    public JsonObject encodeRule(Program.Rule value){return entry(null,value);}
    public EditCommand decode(JsonObject o){
        String kind=string(o,"kind",32);
        return switch(kind){
            case "put_variable"->new EditCommand.PutVariable(variable(o.getAsJsonObject("value")), placement(o));
            case "remove_variable"->{fields(o,"kind","id");yield new EditCommand.RemoveVariable(uuid(o,"id"));}
            case "put_rule"->new EditCommand.PutRule(rule(o.getAsJsonObject("value")), placement(o));
            case "remove_rule"->{fields(o,"kind","id");yield new EditCommand.RemoveRule(uuid(o,"id"));}
            case "enabled"->{fields(o,"kind","value");yield new EditCommand.SetProgramEnabled(bool(o,"value"));}
            case "workspace_channel_unit" -> {
                fields(o, "kind", "channel", "name", "enabled", "unit");
                yield new EditCommand.SetWorkspaceChannel(integer(o,"channel"),string(o,"name",64),bool(o,"enabled"),
                    null, 0, integer(o,"unit"));
            }
            case "workspace_channel_interval" -> {
                fields(o,"kind","channel","name","enabled","interval");
                yield new EditCommand.SetWorkspaceChannel(integer(o,"channel"),string(o,"name",64),bool(o,"enabled"),
                    null, integer(o,"interval"));
            }
            case "workspace_channel"->{fields(o,"kind","channel","name","enabled");
                yield new EditCommand.SetWorkspaceChannel(integer(o,"channel"),string(o,"name",64),bool(o,"enabled"));}
            case "workspace_channel_kind"->{fields(o,"kind","channel","name","enabled","resource");
                yield new EditCommand.SetWorkspaceChannel(integer(o,"channel"),string(o,"name",64),bool(o,"enabled"),
                    DispatchWorkspace.ChannelKind.valueOf(string(o,"resource",16)));}
            case "upgrade_open" -> {
                fields(o, "kind", "cell");
                var cell = o.getAsJsonObject("cell");
                fields(cell, "channel", "endpoint", "face");
                yield new EditCommand.OpenBreakUpgrades(new DispatchWorkspace.Placement(integer(cell,"channel"),
                    uuid(cell,"endpoint"), string(cell,"face",8)));
            }
            case "sfm_clear" -> {
                fields(o,"kind");
                yield new EditCommand.ClearSfmData();
            }
            case "sfm_icon" -> {
                fields(o,"kind","endpoint","label");
                yield new EditCommand.SetSfmIcon(uuid(o, "endpoint"), string(o, "label", 64));
            }
            case "sfm_label" -> {
                fields(o, "kind", "endpoint", "label", "remove");
                yield new EditCommand.EditSfmLabel(uuid(o, "endpoint"), string(o, "label", 64), bool(o, "remove"));
            }
            case "workspace_delete" -> {
                fields(o, "kind", "channel");
                yield new EditCommand.DeleteWorkspaceChannel(integer(o, "channel"));
            }
            case "workspace_copy" -> {
                fields(o, "kind", "source", "destination");
                yield new EditCommand.CopyWorkspaceChannel(integer(o, "source"), integer(o, "destination"));
            }
            case "workspace_fill" -> {
                fields(o, "kind", "channel", "mode", "unit");
                yield new EditCommand.FillWorkspacePorts(integer(o,"channel"),
                    DispatchWorkspace.IoMode.valueOf(string(o,"mode",8)), number(o,"unit"), java.util.List.of());
            }
            case "workspace_logic" -> {
                fields(o,"kind","cell","setting");
                var cell=o.getAsJsonObject("cell");
                fields(cell,"channel","endpoint","face");
                yield new EditCommand.SetWorkspaceLogic(new DispatchWorkspace.Placement(integer(cell,"channel"),
                    uuid(cell,"endpoint"),string(cell,"face",8)), o.get("setting").isJsonNull() ? null : decodeLogic(o.getAsJsonObject("setting")));
            }
            case "workspace_port"->{fields(o,"kind","cell","port");
                var cell=o.getAsJsonObject("cell");fields(cell,"channel","endpoint","face");
                yield new EditCommand.SetWorkspacePort(new DispatchWorkspace.Placement(integer(cell,"channel"),uuid(cell,"endpoint"),string(cell,"face",8)),
                    o.get("port").isJsonNull()?null:decodePort(o.getAsJsonObject("port")));}
            case "workspace_device"->{fields(o,"kind","endpoint","defaultFace","addedFaces");
                Set<String> faces=new HashSet<>();
                for(var face:o.getAsJsonArray("addedFaces")){
                    if(!face.isJsonPrimitive()||!face.getAsJsonPrimitive().isString()||!faces.add(face.getAsString()))throw new IllegalArgumentException("WORKSPACE_FACE");
                }
                yield new EditCommand.SetDeviceDirections(uuid(o,"endpoint"),string(o,"defaultFace",8),faces);}
            case "select_target"->{fields(o,"kind","id","machineFace");
                var face=net.minecraft.core.Direction.byName(string(o,"machineFace",8));
                if(face==null)throw new IllegalArgumentException("MACHINE_FACE");
                yield new EditCommand.SelectTarget(uuid(o,"id"),face);}
            case "bind"->{fields(o,"kind","id");yield new EditCommand.Bind(uuid(o,"id"));}
            case "release"->{fields(o,"kind","id");yield new EditCommand.Release(uuid(o,"id"));}
            case "transfer"->{fields(o,"kind","id","next","expectedNext");long expected=number(o,"expectedNext");
                if(expected<0)throw new IllegalArgumentException("REVISION");yield new EditCommand.Transfer(uuid(o,"id"),uuid(o,"next"),expected);}
            case "rename"->{fields(o,"kind","id","name");String name=string(o,"name",64);if(!ManagementNames.valid(name))throw new IllegalArgumentException("NAME");yield new EditCommand.Rename(uuid(o,"id"),name);}
            case "grant"->{fields(o,"kind","id","player","permission");var permission=AccessPolicy.Permission.valueOf(string(o,"permission",8));
                if(permission==AccessPolicy.Permission.OWNER)throw new IllegalArgumentException("PERMISSION");yield new EditCommand.GrantAccess(uuid(o,"id"),uuid(o,"player"),permission);}
            case "revoke"->{fields(o,"kind","id","player");yield new EditCommand.RevokeAccess(uuid(o,"id"),uuid(o,"player"));}
            case "claim_recovery"->{fields(o,"kind","recordId","nonce");yield new EditCommand.ClaimRecovery(uuid(o,"recordId"),uuid(o,"nonce"));}
            case "deliver_recovered"->{fields(o,"kind","operation","action","expectedPending","target");
                long pending=number(o,"expectedPending");if(pending<0)throw new IllegalArgumentException("PENDING");
                var target=o.getAsJsonObject("target");fields(target,"kind","id");
                cn.blockforge.zhizi.access.EndpointRef endpoint=switch(string(target,"kind",16)) {
                    case "interface"->new cn.blockforge.zhizi.access.EndpointRef.Interface(uuid(target,"id"));
                    case "me"->new cn.blockforge.zhizi.access.EndpointRef.Me(uuid(target,"id"));
                    default->throw new IllegalArgumentException("TARGET_KIND");
                };
                yield new EditCommand.DeliverRecovered(uuid(o,"operation"),uuid(o,"action"),pending,endpoint);
            }
            default->throw new IllegalArgumentException("UNKNOWN_COMMAND");
        };
    }
    private static DispatchWorkspace.Placement placement(JsonObject command) {
        if (!command.has("placement")) {
            fields(command,"kind","value");
            return null;
        }
        fields(command,"kind","value","placement");
        var row = command.getAsJsonObject("placement");
        boolean sided = row.has("endpoint");
        if (sided) fields(row,"channel","endpoint","face");
        else fields(row,"channel");
        return new DispatchWorkspace.Placement(Math.toIntExact(number(row,"channel")),
            sided ? uuid(row,"endpoint") : null, sided ? string(row,"face",8) : null);
    }

    static JsonObject encodePlacement(DispatchWorkspace.Placement placement) {
        var row = new JsonObject();
        row.addProperty("channel",placement.channel());
        if (placement.endpointId()!=null) {
            uuid(row,"endpoint",placement.endpointId());
            row.addProperty("face",placement.face());
        }
        return row;
    }

    public JsonObject encodeLogic(LogicChannel.Setting setting) { return codec.encodeLogic(setting); }
    public LogicChannel.Setting decodeLogic(JsonObject setting) { return codec.decodeLogic(setting); }

    public JsonObject encodePort(DispatchWorkspace.Port port) { return codec.encodePort(port); }

    public DispatchWorkspace.Port decodePort(JsonObject port) {
        var keys = new java.util.ArrayList<>(java.util.List.of("mode","amount","retain","priority"));
        if (port.has("mark")) keys.add("mark");
        if (port.has("unit")) keys.add("unit");
        if (port.has("card")) keys.add("card");
        if (port.has("signalLevel")) keys.add("signalLevel");
        if (port.has("filters")) keys.add("filters");
        if (port.has("mainInsertLimit")) keys.add("mainInsertLimit");
        if (port.has("tagOutput")) keys.add("tagOutput");
        if (port.has("redstoneDispatch")) keys.add("redstoneDispatch");
        if (port.has("route")) keys.add("route");
        fields(port, keys.toArray(String[]::new));
        return codec.decodePort(port);
    }

    public JsonObject encodeCommand(EditCommand command){
        var o=new JsonObject();
        if(command instanceof EditCommand.PutVariable c){o.addProperty("kind","put_variable");o.add("value",encodeVariable(c.variable()));
            if(c.placement()!=null)o.add("placement",encodePlacement(c.placement()));}
        else if(command instanceof EditCommand.PutRule c){o.addProperty("kind","put_rule");o.add("value",encodeRule(c.rule()));
            if(c.placement()!=null)o.add("placement",encodePlacement(c.placement()));}
        else if(command instanceof EditCommand.RemoveVariable c){o.addProperty("kind","remove_variable");uuid(o,"id",c.variableId());}
        else if(command instanceof EditCommand.RemoveRule c){o.addProperty("kind","remove_rule");uuid(o,"id",c.ruleId());}
        else if(command instanceof EditCommand.SetProgramEnabled c){o.addProperty("kind","enabled");o.addProperty("value",c.enabled());}
        else if (command instanceof EditCommand.OpenBreakUpgrades upgrade) {
            o.addProperty("kind", "upgrade_open");
            o.add("cell", encodePlacement(upgrade.cell()));
        }
        else if (command instanceof EditCommand.ClearSfmData) o.addProperty("kind", "sfm_clear");
        else if (command instanceof EditCommand.SetSfmIcon icon) {
            o.addProperty("kind", "sfm_icon");
            o.addProperty("endpoint", icon.endpointId().toString());
            o.addProperty("label", icon.label());
        }
        else if (command instanceof EditCommand.EditSfmLabel label) {
            o.addProperty("kind", "sfm_label");
            o.addProperty("endpoint", label.endpointId().toString());
            o.addProperty("label", label.label());
            o.addProperty("remove", label.remove());
        }
        else if (command instanceof EditCommand.DeleteWorkspaceChannel delete) {
            o.addProperty("kind", "workspace_delete");
            o.addProperty("channel", delete.channel());
        }
        else if (command instanceof EditCommand.CopyWorkspaceChannel copy) {
            o.addProperty("kind", "workspace_copy");
            o.addProperty("source", copy.source());
            o.addProperty("destination", copy.destination());
        }
        else if(command instanceof EditCommand.SetWorkspaceChannel c){o.addProperty("kind",c.unit()!=0?"workspace_channel_unit":c.interval()!=0?"workspace_channel_interval":c.kind()==null?"workspace_channel":"workspace_channel_kind");
            if(c.interval()!=0)o.addProperty("interval",c.interval());
            if(c.unit()!=0)o.addProperty("unit",c.unit());
            o.addProperty("channel",c.channel());o.addProperty("name",c.name());o.addProperty("enabled",c.enabled());
            if(c.kind()!=null)o.addProperty("resource",c.kind().name());}
        else if(command instanceof EditCommand.FillWorkspacePorts c){
            o.addProperty("kind","workspace_fill");o.addProperty("channel",c.channel());
            o.addProperty("mode",c.mode().name());o.addProperty("unit",c.unit());}
        else if (command instanceof EditCommand.SetWorkspaceLogic change) {
            o.addProperty("kind", "workspace_logic");
            o.add("cell", encodePlacement(change.cell()));
            o.add("setting", change.setting() == null ? JsonNull.INSTANCE : encodeLogic(change.setting()));
        }
        else if(command instanceof EditCommand.SetWorkspacePort c){o.addProperty("kind","workspace_port");
            o.add("cell",encodePlacement(c.cell()));o.add("port",c.port()==null?JsonNull.INSTANCE:encodePort(c.port()));}
        else if(command instanceof EditCommand.SetDeviceDirections c){o.addProperty("kind","workspace_device");
            uuid(o,"endpoint",c.endpointId());o.addProperty("defaultFace",c.defaultFace());
            var faces=new JsonArray();c.addedFaces().stream().sorted().forEach(faces::add);o.add("addedFaces",faces);}
        else if(command instanceof EditCommand.SelectTarget c){o.addProperty("kind","select_target");uuid(o,"id",c.endpointId());o.addProperty("machineFace",c.machineFace().getName());}
        else if(command instanceof EditCommand.Bind c){o.addProperty("kind","bind");uuid(o,"id",c.endpointId());}
        else if(command instanceof EditCommand.Release c){o.addProperty("kind","release");uuid(o,"id",c.endpointId());}
        else if(command instanceof EditCommand.Transfer c){o.addProperty("kind","transfer");uuid(o,"id",c.endpointId());uuid(o,"next",c.nextDispatcherId());o.addProperty("expectedNext",c.expectedNextMembership());}
        else if(command instanceof EditCommand.Rename c){o.addProperty("kind","rename");uuid(o,"id",c.deviceId());o.addProperty("name",c.name());}
        else if(command instanceof EditCommand.GrantAccess c){o.addProperty("kind","grant");uuid(o,"id",c.deviceId());uuid(o,"player",c.targetPlayerId());o.addProperty("permission",c.permission().name());}
        else if(command instanceof EditCommand.RevokeAccess c){o.addProperty("kind","revoke");uuid(o,"id",c.deviceId());uuid(o,"player",c.targetPlayerId());}
        else if(command instanceof EditCommand.ClaimRecovery c){o.addProperty("kind","claim_recovery");uuid(o,"recordId",c.recordId());uuid(o,"nonce",c.nonce());}
        else if(command instanceof EditCommand.DeliverRecovered c){
            if(c.expectedPending()<0||c.target()==null)throw new IllegalArgumentException("PENDING_OR_TARGET");
            o.addProperty("kind","deliver_recovered");uuid(o,"operation",c.operation());uuid(o,"action",c.action());o.addProperty("expectedPending",c.expectedPending());
            var target=new JsonObject();
            if(c.target() instanceof cn.blockforge.zhizi.access.EndpointRef.Interface i){target.addProperty("kind","interface");uuid(target,"id",i.endpointId());}
            else if(c.target() instanceof cn.blockforge.zhizi.access.EndpointRef.Me m){target.addProperty("kind","me");uuid(target,"id",m.dispatcherId());}
            else throw new IllegalArgumentException("TARGET_KIND");o.add("target",target);
        }
        else throw new IllegalArgumentException("UNKNOWN_COMMAND");return o;
    }
}
