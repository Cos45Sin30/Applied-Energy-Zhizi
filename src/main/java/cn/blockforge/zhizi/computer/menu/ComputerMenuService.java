package cn.blockforge.zhizi.computer.menu;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.menu.ComputerJson.*;
import cn.blockforge.zhizi.computer.api.ComputerServices.Endpoint;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.books.BookContracts.*;
import cn.blockforge.zhizi.computer.core.TypedDocumentCodec;
import cn.blockforge.zhizi.computer.core.ComputerComposition;
import cn.blockforge.zhizi.computer.network.NetworkProof;
import cn.blockforge.zhizi.computer.runtime.*;
import com.google.gson.*;
import java.util.*;
import net.minecraft.core.GlobalPos;
import net.minecraft.resources.ResourceLocation;

/** One live menu owns its draft. Only Post calls execute, with a fresh physical/session proof. */
public final class ComputerMenuService {
    public record Response(ResultCode code,JsonObject snapshot){}
    private final ComputerMenu menu;
    private Grid9<DataRef> grid=Grid9.empty();private long draftRevision;
    private ResourceLocation recipe;
    private String search="";private int limit=28,recipePage;
    private long knownMount=-1,knownDefinitions=-1;
    public ComputerMenuService(ComputerMenu menu){this.menu=menu;}
    public void close(){grid=Grid9.empty();recipe=null;draftRevision=0;}
    public Response execute(ComputerAuthority a,Actor actor,JsonObject command,long expected){
        var anchor=menu.anchor();var proofResult=a.currentComputerProof(anchor,actor);var p=proofResult.value().orElse(null);
        String name=string(command,"command",32);ResultCode code=proofResult.code();JsonObject document=null,saveOutcome=null;
        String requestedCursor="";
        boolean read=Set.of("refresh","page","read_document","preview","recipes").contains(name);
        if(!name.equals("refresh")&&!name.equals("select_host")&&p==null)return new Response(code,snapshot(a,actor,null,null,false));
        boolean exactSaveReplay=p!=null&&name.equals("save")&&a.encoding().isKnownExactSaveReplay(p,TypedDocumentCodec.decode(command.getAsJsonObject("document")),new Revision(number(command,"entryRevision",0,Long.MAX_VALUE)),ComputerWire.operation(command));
        if(p!=null&&!name.equals("refresh")&&a.volumeInventory(p).revision()!=expected&&!exactSaveReplay)return new Response(ResultCode.STALE_REVISION,snapshot(a,actor,p,null,false));
        if(p!=null&&knownMount!=-1&&!read&&(knownMount!=p.mountEpoch()||knownDefinitions!=p.definitionEpoch()))return new Response(ResultCode.STALE_PROOF,snapshot(a,actor,p,null,false));
        if(name.equals("select_host")){
            var result=a.selectHost(new Endpoint(anchor.registration(),GlobalPos.of(anchor.getLevel().dimension(),anchor.getBlockPos())),new HostId(UUID.fromString(string(command,"host",36))),actor,new Revision(number(command,"selection",0,Long.MAX_VALUE)));
            if(result.code()==ResultCode.OK){grid=Grid9.empty();recipe=null;draftRevision++;knownMount=knownDefinitions=-1;recipePage=0;}
            return new Response(result.code(),snapshot(a,actor,null,null,false));
        }
        if(name.equals("refresh"))return new Response(code,snapshot(a,actor,p,null,false));
        if(!anchor.machineKind().exposesCatalog())return new Response(ResultCode.DOMAIN_DENIED,snapshot(a,actor,p,null,false));
        code=ResultCode.OK;
        switch(name){
            case "page" -> {search=string(command,"search",128);requestedCursor=string(command,"cursor",64);limit=(int)number(command,"limit",1,32);}
            case "recipes" -> recipePage=(int)number(command,"page",0,128);
            case "set_ref","clear_ref","recipe" -> {
                if(anchor.machineKind()!=ComputerMachineKind.OVERCLOCK_INFERENCE){code=ResultCode.DOMAIN_DENIED;break;}
                if(number(command,"draft",0,Long.MAX_VALUE)!=draftRevision){code=ResultCode.STALE_REVISION;break;}
                if(name.equals("recipe")){var selected=ResourceLocation.parse(string(command,"recipe",240));if(!a.definitions().recipes().containsKey(selected)){code=ResultCode.INVALID_RECIPE;break;}recipe=selected;draftRevision++;}
                else {int pos=(int)number(command,"position",0,8);var cells=new ArrayList<>(grid.cells());Optional<DataRef> ref=name.equals("clear_ref")?Optional.empty():Optional.of(TypedDocumentCodec.ref(command.getAsJsonObject("ref")));
                    if(ref.isPresent()&&a.catalogEntry(p,ref.get().typeId()).filter(e->e.revision().equals(ref.get().revision())).isEmpty()){code=ResultCode.STALE_REVISION;break;}
                    cells.set(pos,ref);grid=new Grid9<>(cells);draftRevision++;}
            }
            case "preview" -> {if(anchor.machineKind()!=ComputerMachineKind.OVERCLOCK_INFERENCE)code=ResultCode.DOMAIN_DENIED;else code=recipe==null?ResultCode.INVALID_RECIPE:a.inference().preview(p,grid,recipe).code();}
            case "start_inference" -> {
                if(anchor.machineKind()!=ComputerMachineKind.OVERCLOCK_INFERENCE){code=ResultCode.DOMAIN_DENIED;break;}
                if(number(command,"draft",0,Long.MAX_VALUE)!=draftRevision||recipe==null){code=ResultCode.STALE_REVISION;break;}
                var current=a.inference().draft(p);var result=a.inference().start(p,grid,recipe,a.definitions().epoch(),new Revision(current.map(ComputerInferenceService.Draft::revision).orElse(0L)),ComputerWire.operation(command));code=result.code();
                a.inference().forget(anchor.registration());
            }
            case "read_document" -> {if(anchor.machineKind()!=ComputerMachineKind.DISPLAY_PANEL){code=ResultCode.DOMAIN_DENIED;break;}var d=a.encoding().document(p,ComputerWire.type(command));if(d.isEmpty())code=ResultCode.DEFINITION_UNAVAILABLE;else {document=TypedDocumentCodec.encode(d.get());document.addProperty("entryRevision",a.catalogEntry(p,d.get().typeId()).orElseThrow().revision().value());}}
            case "compose" -> {
                var composed=compose(a,p,command);
                code=composed.code();
                if(composed.value().isPresent()){
                    document=TypedDocumentCodec.encode(composed.value().get());
                    document.addProperty("entryRevision",number(command,"entryRevision",0,Long.MAX_VALUE));
                }
            }
            case "save" -> {if(anchor.machineKind()!=ComputerMachineKind.DISPLAY_PANEL){code=ResultCode.DOMAIN_DENIED;break;}
                var d=TypedDocumentCodec.decode(command.getAsJsonObject("document"));var operation=ComputerWire.operation(command);
                var saved=a.encoding().save(ComputerEncodingService.mode(d),d,new Revision(number(command,"entryRevision",0,Long.MAX_VALUE)),operation,p);code=saved.code();
                saveOutcome=new JsonObject();saveOutcome.addProperty("operation",operation.value().toString());saveOutcome.addProperty("hash",cn.blockforge.zhizi.computer.core.StoredTypedDocuments.hash(TypedDocumentCodec.encode(d).toString()));
                saveOutcome.addProperty("definitive",Set.of(ResultCode.OK,ResultCode.ALREADY_OWNED,ResultCode.INVALID_COMMAND,ResultCode.INVALID_PROFILE,ResultCode.STALE_REVISION,ResultCode.CAPACITY_FULL,ResultCode.VOLUME_BUSY,ResultCode.INSUFFICIENT_MEMORY).contains(code));
                saveOutcome.addProperty("reason",saved.detail().equals("ACTIVE_DOCUMENT_TASK")?saved.detail():code.name());
                if(saved.value().isPresent()){document=TypedDocumentCodec.encode(d);document.addProperty("entryRevision",saved.value().get().revision().value());}}
            case "start_task" -> code=anchor.machineKind()==ComputerMachineKind.DISPLAY_PANEL?a.start(ComputerWire.type(command),new TaskParameters(Map.of()),ComputerWire.operation(command),p).code():ResultCode.DOMAIN_DENIED;
            case "stop_task" -> {var task=new TaskId(UUID.fromString(string(command,"task",36)));code=a.taskSnapshots(p).stream().noneMatch(t->t.id().equals(task))?ResultCode.DOMAIN_DENIED:a.stop(task,actor).code();}
            default -> code=ResultCode.INVALID_COMMAND;
        }
        var result=snapshot(a,actor,p,document,document!=null,requestedCursor);
        if(saveOutcome!=null){result.add("saveOutcome",saveOutcome);fit(result);}
        if(result.has("pageCode")&&code==ResultCode.OK)code=ResultCode.valueOf(result.get("pageCode").getAsString());
        return new Response(code,result);
    }
    private Result<TypedDraft> compose(ComputerAuthority authority, NetworkProof proof, JsonObject command) {
        if (menu.anchor().machineKind()!=ComputerMachineKind.DISPLAY_PANEL) return Result.refused(ResultCode.DOMAIN_DENIED);
        var type=ComputerWire.type(command);
        if (!type.value().getNamespace().equals("zhizi") || !type.value().getPath().startsWith("user/"+proof.owner()+"/")) {
            return Result.refused(ResultCode.DOMAIN_DENIED);
        }
        long revision=number(command,"entryRevision",0,Long.MAX_VALUE);
        var current=authority.catalogEntry(proof,type);
        if (current.map(entry->entry.revision().value()).orElse(0L)!=revision) return Result.refused(ResultCode.STALE_REVISION);
        var previous=current.isEmpty()?null:authority.encoding().document(proof,type).orElse(null);
        if (current.isPresent()&&previous==null) return Result.refused(ResultCode.DEFINITION_UNAVAILABLE);
        try {
            var mode=EncodingMode.valueOf(string(command,"mode",16));
            var cells=array(command,"inputs",ComputerComposition.CELL_COUNT);
            var inputs=new ArrayList<ComputerComposition.Input>();
            for (int index=0;index<cells.size();index++) {
                if (cells.get(index).isJsonNull()) continue;
                var reference=TypedDocumentCodec.ref(cells.get(index).getAsJsonObject());
                if (authority.catalogEntry(proof,reference.typeId()).filter(entry->entry.revision().equals(reference.revision())).isEmpty()) {
                    return Result.refused(ResultCode.STALE_REVISION);
                }
                var component=authority.encoding().document(proof,reference.typeId()).orElse(null);
                inputs.add(new ComputerComposition.Input(index,reference,component));
            }
            return authority.encoding().validate(mode,ComputerComposition.compose(mode,type,string(command,"name",80),previous,inputs),proof);
        } catch (IllegalArgumentException invalid) {
            return Result.refused(ResultCode.INVALID_COMMAND);
        }
    }
    private JsonObject snapshot(ComputerAuthority a,Actor actor,NetworkProof p,JsonObject document,boolean documentOnly){
        return snapshot(a,actor,p,document,documentOnly,"");
    }
    private JsonObject snapshot(ComputerAuthority a,Actor actor,NetworkProof p,JsonObject document,boolean documentOnly,String cursor){
        var anchor=menu.anchor();var o=new JsonObject();o.addProperty("anchor",anchor.instanceId().toString());o.addProperty("registration",anchor.registration().toString());o.addProperty("kind",anchor.machineKind().name());
        o.addProperty("selection",anchor.selectionRevision());o.addProperty("host",anchor.selectedHost().orElse(anchor instanceof cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity be && be.kind().isHost()?be.hostId():new UUID(0,0)).toString());
        var hosts=new JsonArray();if(a.writable())a.candidateHostIds(anchor,actor).forEach(h->hosts.add(h.toString()));o.add("hosts",hosts);
        o.addProperty("connection",anchor.networkStatus());
        o.addProperty("network",p==null?a.currentComputerProof(anchor,actor).code().name():a.check(p).name());o.addProperty("ingest",(anchor instanceof cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity be?be.ingestStatus():ResultCode.OK).name());o.addProperty("fixed",anchor.machineKind().fixedHardware());
        o.addProperty("cpu",0);o.addProperty("ruUsed",0);o.addProperty("ruMax",0);o.addProperty("typesUsed",0);o.addProperty("typesMax",0);o.addProperty("revision",0);
        if(p!=null&&a.check(p)==ResultCode.OK){var i=a.volumeInventory(p);var h=a.hardwareSnapshot(p);o.addProperty("domain",p.computerId().value().toString());o.addProperty("host",p.hostId().value().toString());o.addProperty("revision",i.revision());o.addProperty("mountEpoch",p.mountEpoch());o.addProperty("definitionEpoch",p.definitionEpoch());knownMount=p.mountEpoch();knownDefinitions=p.definitionEpoch();
            o.addProperty("cpu",i.compute());o.addProperty("ruUsed",i.usedRU());o.addProperty("ruMax",i.memoryRU());o.addProperty("typesUsed",i.types());o.addProperty("typesReserved",i.reservedTypes());o.addProperty("typesMax",i.capacity());o.addProperty("scoreLimit",h.scoreLimit());
            var profiles=new JsonArray();h.features().stream().map(Object::toString).sorted().forEach(profiles::add);o.add("features",profiles);
            if(anchor.machineKind().exposesCatalog()){var tasks=new JsonArray();for(var t:a.taskSnapshots(p).stream().sorted(Comparator.comparingInt((TaskSnapshot t)->Set.of(TaskState.STARTING,TaskState.RUNNING,TaskState.PAUSED).contains(t.state())?0:1).thenComparing(t->t.id().value())).limit(16).toList()){var row=new JsonObject();row.addProperty("inference",a.inference().jobs(p).stream().anyMatch(j->j.task().equals(t.id().value())));row.addProperty("id",t.id().value().toString());row.addProperty("type",t.typeId().value().toString());row.addProperty("state",t.state().name());row.addProperty("ru",t.memoryRU());row.addProperty("work",t.completedWork());row.addProperty("behavior",a.encoding().behavior(p,t.typeId(),t.completedWork()));tasks.add(row);}o.add("tasks",tasks);}
            if(anchor.machineKind().exposesCatalog()&&!documentOnly){
                var page=a.page(p,new CatalogFilter(search,Optional.empty()),cursor.isEmpty()?Optional.empty():Optional.of(cursor),limit);
                o.addProperty("pageCode",page.code().name());
                o.addProperty("catalogSearch",search);
                var rows=new JsonArray();
                if(page.value().isPresent()){
                    var value=page.value().get();
                    for(var entry:value.entries())rows.add(row(a,entry));
                    o.addProperty("next",value.nextCursor().orElse(""));
                    o.addProperty("catalogOffset",cursor.isEmpty()?0:Integer.parseInt(cursor.split(":",2)[1]));
                    o.addProperty("catalogSize",value.matchingTypes());
                }
                o.add("rows",rows);
            }
            if(anchor.machineKind()==ComputerMachineKind.OVERCLOCK_INFERENCE){o.addProperty("draftRevision",draftRevision);var cells=new JsonArray();grid.cells().forEach(c->cells.add(c.map(TypedDocumentCodec::ref).orElse(null)));o.add("draft",cells);var ghostRows=new JsonArray();for(var cell:grid.cells())ghostRows.add(cell.flatMap(ref->a.catalogEntry(p,ref.typeId()).filter(e->e.revision().equals(ref.revision()))).map(e->row(a,e)).orElse(null));o.add("draftRows",ghostRows);o.addProperty("recipe",recipe==null?"":recipe.toString());
                var recipes=new JsonArray();a.definitions().recipes().values().stream().filter(r->r.inputs().stream().allMatch(in->a.catalogHas(p,in.type()))).sorted(Comparator.comparing(r->r.id().toString())).skip((long)recipePage*16).limit(17).forEach(r->{if(recipes.size()<16)recipes.add(r.id().toString());else o.addProperty("moreRecipes",true);});o.add("recipes",recipes);o.addProperty("recipePage",recipePage);
                if(recipe!=null)a.inference().preview(p,grid,recipe).value().ifPresent(v->{var preview=new JsonObject();preview.addProperty("code",v.code().name());preview.addProperty("cpu",v.requiredCompute());preview.addProperty("ru",v.memoryRU());preview.addProperty("duration",v.durationTicks());preview.addProperty("result",v.resultType().value().toString());var definition=a.definitions().dataTypes().get(v.resultType());if(definition!=null)preview.add("row",row(a,new DataEntry(definition.id(),definition.category(),definition.nameKey(),definition.iconRef(),Revision.ZERO,definition.source(),"",definition.id().value(),actor.playerId())));var missing=new JsonArray();v.missingPositions().forEach(missing::add);preview.add("missing",missing);o.add("preview",preview);});}
        }
        if(document!=null)o.add("document",document);
        return fit(o);
    }
    private JsonObject fit(JsonObject o){
        while(o.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length>24576){
            if(o.has("tasks")&&!o.getAsJsonArray("tasks").isEmpty()){var list=o.getAsJsonArray("tasks");list.remove(list.size()-1);o.addProperty("moreTasks",true);continue;}
            if(o.has("recipes")&&!o.getAsJsonArray("recipes").isEmpty()){var list=o.getAsJsonArray("recipes");list.remove(list.size()-1);o.addProperty("moreRecipes",true);continue;}
            if(o.has("rows")&&o.getAsJsonArray("rows").size()>1){var list=o.getAsJsonArray("rows");list.remove(list.size()-1);int offset=o.get("catalogOffset").getAsInt();o.addProperty("next",o.get("revision").getAsLong()+":"+(offset+list.size()));continue;}
            if(o.has("draftRows")){var list=o.getAsJsonArray("draftRows");boolean removed=false;for(int index=list.size()-1;index>=0;index--)if(!list.get(index).isJsonNull()){list.set(index,JsonNull.INSTANCE);removed=true;break;}if(removed)continue;}
            if(o.has("preview")&&o.getAsJsonObject("preview").has("row")){o.getAsJsonObject("preview").remove("row");continue;}
            throw new IllegalStateException("SNAPSHOT_BOUND");
        }
        bytes(o,24576);return o;
    }
    private JsonObject row(ComputerAuthority a,DataEntry e){var o=new JsonObject();o.addProperty("type",e.typeId().value().toString());o.addProperty("revision",e.revision().value());o.addProperty("category",e.category().name());o.addProperty("name",e.nameRef());o.addProperty("icon",e.iconRef().toString());
        a.definitions().books().byItem().values().stream().filter(b->b.typeId().equals(e.typeId())).findFirst().ifPresent(b->{o.addProperty("fallback",b.fallbackTitle());var d=new JsonObject();d.addProperty("item",b.itemId().toString());d.addProperty("model",b.motifSource().toString());d.addProperty("field",b.coverTextureField());d.addProperty("size",b.coverSize());d.addProperty("x",b.motifCrop().x());d.addProperty("y",b.motifCrop().y());d.addProperty("w",b.motifCrop().width());d.addProperty("h",b.motifCrop().height());o.add("book",d);});return o;}
}
