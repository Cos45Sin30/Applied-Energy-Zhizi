package cn.blockforge.zhizi.computer.runtime;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import cn.blockforge.zhizi.computer.api.ComputerServices.EncodingService;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.core.*;
import cn.blockforge.zhizi.computer.menu.ComputerJson;
import cn.blockforge.zhizi.computer.network.NetworkProof;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Player documents belong to a domain, never to the global definition snapshot. */
public final class ComputerEncodingService implements EncodingService {
    private final ComputerAuthority a;
    ComputerEncodingService(ComputerAuthority a){this.a=a;}
    public Optional<TypedDraft> document(NetworkProof p,DataTypeId type){
        if(a.check(p)!=ResultCode.OK||!a.catalogHas(p,type))return Optional.empty();
        var e=a.catalogEntry(p,type).orElseThrow();var stored=a.documents().get(p.computerId().value(),type.value().toString(),e.payloadHash());
        if(stored.isPresent()){var d=stored.get();if(!d.owner().equals(p.owner())||!d.hash().equals(e.payloadHash()))return Optional.empty();
            return Optional.of(TypedDocumentCodec.decode(ComputerJson.parse(d.body().getBytes(StandardCharsets.UTF_8),15000)));}
        var definition=a.definitions().dataTypes().get(type);return definition==null?Optional.empty():definition.template();
    }
    @Override public Result<TypedDraft> validate(EncodingMode mode,TypedDraft draft,NetworkProof p){
        var code=a.check(p);if(code!=ResultCode.OK)return Result.refused(code);
        if(a.device(p).machineKind()!=ComputerMachineKind.DISPLAY_PANEL)return Result.refused(ResultCode.DOMAIN_DENIED);
        if(mode!=mode(draft))return Result.refused(ResultCode.INVALID_COMMAND);
        try{TypedDocumentCodec.validate(draft);}catch(RuntimeException bad){return new Result<>(ResultCode.INVALID_COMMAND,Optional.empty(),bad.getMessage()==null?"DOCUMENT":bad.getMessage());}
        for(var r:draft.refs())if(a.catalogEntry(p,r.typeId()).filter(e->e.revision().equals(r.revision())).isEmpty())return Result.refused(ResultCode.STALE_REVISION);
        var hardware=a.hardwareSnapshot(p);
        if(draft instanceof ScoreDraft s&&(s.events().size()>hardware.scoreLimit()||!hardware.features().contains(ResourceLocation.parse("zhizi:score"))))return Result.refused(ResultCode.INVALID_PROFILE);
        if(draft instanceof SoftwareDraft s&&!hardware.features().containsAll(s.requiredFeatures()))return Result.refused(ResultCode.INVALID_PROFILE);
        return new Result<>(ResultCode.OK,Optional.of(draft),"");
    }
    public static EncodingMode mode(TypedDraft d){return d instanceof SoftwareDraft?EncodingMode.SOFTWARE:d instanceof ScoreDraft?EncodingMode.SCORE:EncodingMode.LOGIC;}
    public boolean isKnownExactSaveReplay(NetworkProof p,TypedDraft draft,Revision expected,OperationId operation){
        if(a.check(p)!=ResultCode.OK||a.device(p).machineKind()!=ComputerMachineKind.DISPLAY_PANEL)return false;
        try{
            TypedDocumentCodec.validate(draft);
            if(!draft.typeId().value().getNamespace().equals("zhizi")||!draft.typeId().value().getPath().startsWith("user/"+p.owner()+"/"))return false;
            var completed=a.store().completed(p.computerId().value(),operation.value());if(completed.isEmpty())return false;
            var value=completed.get().entry();return completed.get().type().equals(draft.typeId().value().toString())&&value.owner().equals(p.owner())
                &&value.category().equals(mode(draft).name())&&value.revision()>0&&value.revision()-1==expected.value()
                &&value.hash().equals(StoredTypedDocuments.hash(TypedDocumentCodec.encode(draft).toString()));
        }catch(RuntimeException invalid){return false;}
    }
    @Override public Result<DataEntry> save(EncodingMode mode,TypedDraft d,Revision expected,OperationId op,NetworkProof p){
        var gate=a.check(p);if(gate!=ResultCode.OK)return Result.refused(gate);
        if(a.device(p).machineKind()!=ComputerMachineKind.DISPLAY_PANEL||mode!=mode(d))return Result.refused(ResultCode.DOMAIN_DENIED);
        try{TypedDocumentCodec.validate(d);}catch(RuntimeException bad){return Result.refused(ResultCode.INVALID_COMMAND);}
        // Client chooses only a UUID in its own explicit namespace, so rename cannot overwrite another type.
        String prefix="user/"+p.owner()+"/";String path=d.typeId().value().getPath();
        if(!d.typeId().value().getNamespace().equals("zhizi")||!path.startsWith(prefix))return Result.refused(ResultCode.DOMAIN_DENIED);
        try{UUID.fromString(path.substring(prefix.length()));}catch(RuntimeException bad){return Result.refused(ResultCode.INVALID_COMMAND);}
        String body=TypedDocumentCodec.encode(d).toString(),hash=StoredTypedDocuments.hash(body);
        var replay=a.store().completed(p.computerId().value(),op.value());
        if(replay.isPresent()){
            var entry=replay.get().entry();
            if(!replay.get().type().equals(d.typeId().value().toString())||!entry.hash().equals(hash))return Result.refused(ResultCode.INVALID_COMMAND);
            return new Result<>(ResultCode.ALREADY_OWNED,Optional.of(new DataEntry(d.typeId(),DataCategory.valueOf(entry.category()),entry.name(),ResourceLocation.parse(entry.icon()),new Revision(entry.revision()),ResourceLocation.parse(entry.source()),entry.hash(),ResourceLocation.parse(entry.payload()),entry.owner())),"operation replay");
        }
        if(TypedDocumentUse.busy(a.store().tasks(),p.computerId().value(),d.typeId().value().toString()))
            return new Result<>(ResultCode.VOLUME_BUSY,Optional.empty(),"ACTIVE_DOCUMENT_TASK");
        var checked=validate(mode,d,p);if(checked.code()!=ResultCode.OK)return Result.refused(checked.code());
        var old=a.catalogEntry(p,d.typeId());if(old.isPresent()&&(!old.get().owner().equals(p.owner())||old.get().category()!=DataCategory.valueOf(mode.name())))return Result.refused(ResultCode.DOMAIN_DENIED);
        if(old.map(e->e.revision().value()).orElse(0L)!=expected.value())return Result.refused(ResultCode.STALE_REVISION);
        if(!a.documents().room(p.computerId().value(),d.typeId().value().toString(),body))return Result.refused(ResultCode.CAPACITY_FULL);
        var reservation=a.reserve(p,d.typeId(),op);if(reservation.value().isEmpty())return Result.refused(reservation.code());
        var icon=ResourceLocation.parse("zhizi:textures/item/computer/"+(mode==EncodingMode.SCORE?"sound_card_np":mode==EncodingMode.LOGIC?"cpu_np":"ram_np")+".png");
        var value=new DataEntry(d.typeId(),DataCategory.valueOf(mode.name()),d.name(),icon,expected,ResourceLocation.parse("zhizi:typed/"+mode.name().toLowerCase(Locale.ROOT)),hash,d.typeId().value(),p.owner());
        var committed=a.commit(p,reservation.value().get(),value,expected);
        if(committed.code()==ResultCode.OK){var e=committed.value().orElseThrow();a.documents().put(new StoredTypedDocuments.Document(p.computerId().value(),p.owner(),d.typeId().value().toString(),e.revision().value(),hash,body));}
        else a.releaseReservation(reservation.value().get());return committed;
    }
    public boolean beforeAdvance(ComputerStore.Task task,NetworkProof p){
        if(a.jobs().get(task.id()).isPresent())return true;
        if(a.check(p)!=ResultCode.OK)return false;
        var type=new DataTypeId(ResourceLocation.parse(task.type()));var d=document(p,type);
        if(d.isEmpty())return !task.type().startsWith("zhizi:user/") && !a.definitions().dataTypes().containsKey(type);
        var hardware=a.hardwareSnapshot(p);
        if(d.get() instanceof SoftwareDraft software&&!hardware.features().containsAll(software.requiredFeatures()))return false;
        if(d.get() instanceof ScoreDraft score&&(score.events().size()>hardware.scoreLimit()||!hardware.features().contains(ResourceLocation.parse("zhizi:score"))))return false;
        for(var r:d.get().refs())if(a.catalogEntry(p,r.typeId()).filter(e->e.revision().equals(r.revision())).isEmpty())return false;
        if(d.get() instanceof LogicDraft logic)TypedDocumentCodec.evaluate(logic,r->a.catalogEntry(p,r.typeId()).filter(e->e.revision().equals(r.revision())).isPresent());
        return true;
    }
    public String behavior(NetworkProof p,DataTypeId type,long work){var d=document(p,type);if(d.isEmpty())return "unavailable";
        if(d.get() instanceof LogicDraft l)return "boolean="+TypedDocumentCodec.evaluate(l,r->a.catalogEntry(p,r.typeId()).filter(e->e.revision().equals(r.revision())).isPresent());
        if(d.get() instanceof ScoreDraft s)return "score events="+s.events().stream().filter(e->work>0&&e.tick()<work).count()+"/"+s.events().size();return "finite_counter="+work;}
}
