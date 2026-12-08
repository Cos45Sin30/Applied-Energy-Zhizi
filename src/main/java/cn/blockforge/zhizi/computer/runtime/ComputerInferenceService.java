package cn.blockforge.zhizi.computer.runtime;

import static cn.blockforge.zhizi.computer.api.ComputerTypes.*;
import static cn.blockforge.zhizi.computer.api.ComputerServices.*;
import cn.blockforge.zhizi.computer.block.ComputerMachineKind;
import cn.blockforge.zhizi.computer.core.ComputerJobStore;
import cn.blockforge.zhizi.computer.core.ComputerStore;
import cn.blockforge.zhizi.computer.network.NetworkProof;
import cn.blockforge.zhizi.computer.recipe.*;
import java.util.*;
import net.minecraft.resources.ResourceLocation;

/** Trusted server facade. C3 supplies transport/session checks; every method still requires a fresh real inference anchor. */
public final class ComputerInferenceService implements InferenceService {
    public record Draft(long revision, long definitionEpoch, ResourceLocation recipe, Grid9<DataRef> grid) {}
    private final ComputerAuthority a;
    private final Map<UUID,Draft> drafts=new LinkedHashMap<>();
    ComputerInferenceService(ComputerAuthority authority) { a=authority; }
    public static InferenceRules.Recipe rules(InferenceRecipe r) {
        return new InferenceRules.Recipe(r.id().toString(),r.providerCondition().orElse(""),
                r.inputs().stream().map(i->new InferenceRules.Input(i.position(),i.type().value().toString())).toList(),
                r.shaped3x3().isPresent(),r.requiredCompute(),r.durationTicks(),r.memoryRU(),r.resultType().value().toString());
    }
    private ResultCode gate(NetworkProof p) {
        var c=a.check(p); if (c!=ResultCode.OK) return c;
        var d=a.device(p); return d instanceof cn.blockforge.zhizi.computer.blockentity.ComputerDeviceBlockEntity && d.machineKind()==ComputerMachineKind.OVERCLOCK_INFERENCE ? ResultCode.OK:ResultCode.DOMAIN_DENIED;
    }
    private ResultCode refs(NetworkProof p, Grid9<DataRef> grid) {
        for (var cell:grid.cells()) if (cell.isPresent()) {
            var ref=cell.get(); var entry=a.catalogEntry(p,ref.typeId());
            if (entry.isEmpty() || !entry.get().revision().equals(ref.revision())) return ResultCode.STALE_REVISION;
            if (!a.definitions().dataTypes().containsKey(ref.typeId())) return ResultCode.DEFINITION_UNAVAILABLE;
        }
        return ResultCode.OK;
    }
    public Result<Draft> setDraft(NetworkProof p, Grid9<DataRef> grid, ResourceLocation recipe, Revision expectedDraftRevision) {
        var c=gate(p); if (c!=ResultCode.OK) return Result.refused(c);
        var old=drafts.get(p.endpointRegistration()); long revision=old==null?0:old.revision();
        if (revision!=expectedDraftRevision.value()) return Result.refused(ResultCode.STALE_REVISION);
        c=refs(p,grid); if (c!=ResultCode.OK) return Result.refused(c);
        if (!a.definitions().recipes().containsKey(recipe)) return Result.refused(ResultCode.INVALID_RECIPE);
        if (!drafts.containsKey(p.endpointRegistration())&&drafts.size()>=ComputerAuthority.MAX_LOADED) return Result.refused(ResultCode.BUDGET_YIELD);
        var draft=new Draft(Math.incrementExact(revision),a.definitions().epoch(),recipe,grid); drafts.put(p.endpointRegistration(),draft);
        return new Result<>(ResultCode.OK,Optional.of(draft),"");
    }
    public Optional<Draft> draft(NetworkProof p) { return gate(p)==ResultCode.OK?Optional.ofNullable(drafts.get(p.endpointRegistration())):Optional.empty(); }
    public void forget(UUID registration) { drafts.remove(registration); }
    @Override public Result<InferencePreview> preview(NetworkProof p, Grid9<DataRef> grid, ResourceLocation recipeId) {
        var c=gate(p); if (c!=ResultCode.OK) return Result.refused(c);
        var r=a.definitions().recipes().get(recipeId); if (r==null) return Result.refused(ResultCode.INVALID_RECIPE);
        var missing=new ArrayList<Integer>();
        for (var i:r.inputs()) if (grid.cells().get(i.position()).isEmpty()) missing.add(i.position());
        c=refs(p,grid);
        if (c==ResultCode.OK && !InferenceRules.matches(rules(r),grid.cells().stream().map(v->v.map(x->x.typeId().value().toString())).toList())) c=ResultCode.INVALID_RECIPE;
        var inventory=a.volumeInventory(p);
        if (c==ResultCode.OK && inventory.compute()<r.requiredCompute()) c=ResultCode.INSUFFICIENT_COMPUTE;
        if (c==ResultCode.OK && a.catalogHas(p,r.resultType())) c=ResultCode.ALREADY_OWNED;
        if (c==ResultCode.OK && inventory.memoryRU()-inventory.usedRU()<r.memoryRU()) c=ResultCode.INSUFFICIENT_MEMORY;
        if (c==ResultCode.OK && inventory.types()+inventory.reservedTypes()>=inventory.capacity()) c=ResultCode.CAPACITY_FULL;
        var view=new InferencePreview(recipeId,c,missing,r.requiredCompute(),r.memoryRU(),r.durationTicks(),r.resultType());
        return new Result<>(c,Optional.of(view),"");
    }
    /** Convenient typed start for server callers: persists a validated draft, then starts that exact revision. */
    public Result<TaskSnapshot> start(NetworkProof p, Grid9<DataRef> grid, ResourceLocation recipe, long expectedDefinitionEpoch,
            Revision expectedDraftRevision, OperationId operation) {
        var c=gate(p); if (c!=ResultCode.OK) return Result.refused(c);
        if (a.definitions().epoch()!=expectedDefinitionEpoch) return Result.refused(ResultCode.STALE_REVISION);
        var replay=replay(p,recipe,grid,operation); if (replay.isPresent()) return replay.get();
        var draft=setDraft(p,grid,recipe,expectedDraftRevision); if (draft.value().isEmpty()) return Result.refused(draft.code());
        return start(p,new Revision(draft.value().get().revision()),operation);
    }
    private Optional<Result<TaskSnapshot>> replay(NetworkProof p, ResourceLocation recipe, Grid9<DataRef> grid, OperationId op) {
        var old=a.jobs().operation(p.computerId().value(),op.value());
        if (old.isEmpty()) return Optional.empty();
        var j=old.get();
        if (!j.owner().equals(p.owner()) || !j.host().equals(p.hostId().value()) || !j.endpoint().equals(a.device(p).instanceId())
                || !j.recipe().equals(recipe.toString()) || !j.references().equals(references(grid))) return Optional.of(Result.refused(ResultCode.INVALID_COMMAND));
        var task=a.store().task(j.task());
        return Optional.of(task.isEmpty()?Result.refused(ResultCode.ALREADY_OWNED):new Result<>(ResultCode.OK,Optional.of(snapshot(task.get())),"operation replay"));
    }
    @Override public Result<TaskSnapshot> start(NetworkProof p, Revision draftRevision, OperationId operation) {
        var c=gate(p); if (c!=ResultCode.OK) return Result.refused(c);
        var d=drafts.get(p.endpointRegistration());
        if (d==null || d.revision()!=draftRevision.value() || d.definitionEpoch()!=a.definitions().epoch()) return Result.refused(ResultCode.STALE_REVISION);
        var replay=replay(p,d.recipe(),d.grid(),operation); if (replay.isPresent()) return replay.get();
        if (a.store().tasks().stream().anyMatch(t -> t.computer().equals(p.computerId().value()) && t.operation().equals(operation.value())))
            return Result.refused(ResultCode.INVALID_COMMAND);
        var preview=preview(p,d.grid(),d.recipe()); if (preview.code()!=ResultCode.OK) return Result.refused(preview.code());
        if (!a.jobs().room(p.computerId().value())) return Result.refused(ResultCode.CAPACITY_FULL);
        var r=a.definitions().recipes().get(d.recipe());
        // Explicit order: CPU/references/epoch first, capacity second, shared RU last.
        var reserved=a.reserve(p,r.resultType(),operation); if (reserved.value().isEmpty()) return Result.refused(reserved.code());
        var task=a.startReservedWork(p,r.resultType(),operation,r.memoryRU(),r.durationTicks());
        if (task.value().isEmpty()) { a.releaseReservation(reserved.value().get()); return task; }
        var t=task.value().get();
        a.jobs().put(new ComputerJobStore.Job(t.id().value(),p.computerId().value(),p.hostId().value(),a.device(p).instanceId(),p.owner(),operation.value(),
                r.id().toString(),rules(r).signature(),references(d.grid()),"ACTIVE"));
        return task;
    }
    private static List<ComputerJobStore.Reference> references(Grid9<DataRef> grid) {
        var refs=new ArrayList<ComputerJobStore.Reference>();
        for (int i=0;i<9;i++) if (grid.cells().get(i).isPresent()) { var r=grid.cells().get(i).get(); refs.add(new ComputerJobStore.Reference(i,r.typeId().value().toString(),r.revision().value())); }
        return List.copyOf(refs);
    }
    @Override public Result<TaskSnapshot> cancel(TaskId task, Actor actor) { return a.stop(task,actor); }
    void stopped(UUID task) {
        a.jobs().get(task).ifPresent(j -> {
            a.store().releaseOperation(j.computer(),j.operation());
            if (j.state().equals("ACTIVE")) a.jobs().put(j.state("CANCELLED"));
        });
    }
    /** Runs BEFORE the core releases RU. A true return permits the one finite core slice. */
    boolean beforeAdvance(ComputerStore.Task task, NetworkProof p, long now) {
        var optional=a.jobs().get(task.id()); if (optional.isEmpty()) return true;
        var j=optional.get();
        if (!j.state().equals("ACTIVE")) { a.store().releaseOperation(j.computer(),j.operation()); return false; }
        if (gate(p)!=ResultCode.OK) { a.store().releaseOperation(j.computer(),j.operation()); return false; }
        if (!j.computer().equals(p.computerId().value()) || !j.host().equals(p.hostId().value()) || !j.owner().equals(p.owner())
                || !j.endpoint().equals(a.device(p).instanceId())) { cancelJob(j); return false; }
        var r=a.definitions().recipes().get(ResourceLocation.parse(j.recipe()));
        if (r==null || !rules(r).signature().equals(j.signature()) || !a.definitions().dataTypes().containsKey(r.resultType())) { cancelJob(j); return false; }
        var cells=new ArrayList<Optional<DataRef>>(Collections.nCopies(9,Optional.empty()));
        for (var ref:j.references()) cells.set(ref.position(),Optional.of(new DataRef(new DataTypeId(ResourceLocation.parse(ref.type())),new Revision(ref.revision()))));
        var grid=new Grid9<>(cells);
        if (refs(p,grid)!=ResultCode.OK || !InferenceRules.matches(rules(r),grid.cells().stream().map(c->c.map(v->v.typeId().value().toString())).toList())
                || a.volumeInventory(p).compute()<r.requiredCompute()) { cancelJob(j); return false; }
        if (a.catalogHas(p,r.resultType())) {
            a.store().releaseOperation(j.computer(),j.operation()); a.store().stop(j.task(),j.owner()); a.jobs().put(j.state("COMPLETED")); return false;
        }
        // Tickets are ephemeral and revision-bound. Rebase ONLY after dependencies and the fresh write gate pass.
        a.store().releaseOperation(j.computer(),j.operation());
        var reserved=a.reserve(p,r.resultType(),new OperationId(j.operation()));
        if (reserved.value().isEmpty()) return false;
        boolean finalSlice=!task.state().equals("PAUSED") && task.nextDue()<=now && task.work()+Math.min(20,task.duration()-task.work())>=task.duration();
        if (!finalSlice) return true;
        var def=a.definitions().dataTypes().get(r.resultType());
        var value=new DataEntry(def.id(),def.category(),def.nameKey(),def.iconRef(),Revision.ZERO,def.source(),j.signature(),r.id(),j.owner());
        var commit=a.commit(p,reserved.value().get(),value,Revision.ZERO);
        if (commit.code()!=ResultCode.OK && commit.code()!=ResultCode.ALREADY_OWNED) { a.releaseReservation(reserved.value().get()); return false; }
        a.jobs().put(j.state("COMPLETED")); return true;
    }
    private void cancelJob(ComputerJobStore.Job j) {
        a.store().releaseOperation(j.computer(),j.operation()); a.store().stop(j.task(),j.owner()); a.jobs().put(j.state("CANCELLED"));
    }
    public List<ComputerJobStore.Job> jobs(NetworkProof p) {
        return gate(p)==ResultCode.OK?a.jobs().snapshot().stream().filter(j->j.computer().equals(p.computerId().value())).toList():List.of();
    }
    private static TaskSnapshot snapshot(ComputerStore.Task t) {
        return new TaskSnapshot(new TaskId(t.id()),new DataTypeId(ResourceLocation.parse(t.type())),TaskState.valueOf(t.state()),t.ru(),t.work());
    }
}
