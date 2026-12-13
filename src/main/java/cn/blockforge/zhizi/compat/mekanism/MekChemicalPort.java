package cn.blockforge.zhizi.compat.mekanism;

import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.logic.Evaluator;
import cn.blockforge.zhizi.logic.ResourceMark;
import java.util.*;
import java.util.function.BooleanSupplier;
import mekanism.api.Action;
import mekanism.api.MekanismAPI;
import mekanism.api.chemical.ChemicalStack;
import mekanism.api.chemical.IChemicalHandler;
import mekanism.common.capabilities.Capabilities;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;

/** Optional native chemical adapter. Chemical remainders are not fluid fill receipts. */
public final class MekChemicalPort implements ResourcePort<ResourcePort.Key> {
    private final ServerLevel level;private final BlockPos pos;private final Direction face;private final BooleanSupplier gate;
    private int extractionTank=-1;private IChemicalHandler selected;
    public MekChemicalPort(ServerLevel level,BlockPos pos,Direction face,BooleanSupplier gate){this.level=level;this.pos=pos.immutable();this.face=face;this.gate=gate;}
    public static boolean registered(ResourceLocation id){return !id.equals(MekanismAPI.CHEMICAL_REGISTRY.getDefaultKey())&&MekanismAPI.CHEMICAL_REGISTRY.containsKey(id);}
    static boolean tagged(ResourceLocation id, ResourceLocation tag) {
        var chemical = MekanismAPI.CHEMICAL_REGISTRY.get(id);
        return chemical != null && chemical.is(net.minecraft.tags.TagKey.create(MekanismAPI.CHEMICAL_REGISTRY.key(), tag));
    }
    static List<ResourceMark> preview(ResourceLocation id, boolean tag) {
        var keys = tag ? MekanismAPI.CHEMICAL_REGISTRY.getTag(net.minecraft.tags.TagKey.create(MekanismAPI.CHEMICAL_REGISTRY.key(), id))
            .stream().flatMap(entries -> entries.stream()).limit(128)
            .flatMap(holder -> holder.unwrapKey().stream()).map(key -> key.location()).toList()
            : registered(id) ? List.of(id) : List.<ResourceLocation>of();
        return keys.stream().map(key -> new ResourceMark(cn.blockforge.zhizi.logic.ValueType.CHEMICAL_KEY,
            new ResourceKeys.Chemical(key))).toList();
    }
    static boolean hasPort(ServerLevel level,BlockPos pos,Direction face){
        return level.getCapability(Capabilities.CHEMICAL.block(),pos,face)!=null;
    }
    private static final class Stop extends RuntimeException{final Status status;Stop(Status s){status=s;}}
    private void call(Evaluator.Budget b){if(!b.consumeCapability())throw new Stop(Status.BUDGET_EXHAUSTED);}
    private void scan(Evaluator.Budget b){if(!b.consumeScannedSlot())throw new Stop(Status.BUDGET_EXHAUSTED);}
    private void live(){if(!level.getServer().isSameThread())throw new IllegalStateException("SERVER_THREAD_REQUIRED");if(!level.isLoaded(pos))throw new Stop(Status.UNAVAILABLE);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);}
    private IChemicalHandler handler(Evaluator.Budget b){live();call(b);var h=level.getCapability(Capabilities.CHEMICAL.block(),pos,face);if(h==null)throw new Stop(Status.UNSUPPORTED);if(h!=selected){selected=h;extractionTank=-1;}return h;}
    private static ResourceKeys.Chemical key(ChemicalStack stack){return new ResourceKeys.Chemical(stack.getChemicalHolder().unwrapKey().orElseThrow().location());}
    private static Result<ResourcePort.Key> result(ResourcePort.Key key,long n){return new Result<>(Status.KNOWN,Optional.of(key),n);}
    private static Result<ResourcePort.Key> stopped(Status s){return new Result<>(s,Optional.empty(),0);}
    private static Evaluator.Budget budget(){return new Evaluator.LimitedBudget(1024,64,128);}
    @Override public Read<ResourcePort.Key> read(int n){return read(n,budget());}
    @Override public Read<ResourcePort.Key> read(int maximum,Evaluator.Budget b){try{
        var h=handler(b);call(b);int count=h.getChemicalTanks();if(count<0)throw new Stop(Status.PROVIDER_VIOLATION);
        var amounts=new LinkedHashMap<ResourcePort.Key,Long>();for(int i=0;i<count;i++){
            if(i>=maximum)throw new Stop(Status.INCOMPLETE);scan(b);live();call(b);var stack=h.getChemicalInTank(i);
            if(!stack.isEmpty())amounts.merge(key(stack),stack.getAmount(),Math::addExact);
        }
        return new Read<>(Status.KNOWN,amounts.entrySet().stream().map(e->new Amount<ResourcePort.Key>(e.getKey(),e.getValue())).toList());
    }catch(Stop stop){return new Read<>(stop.status,List.of());}}
    @Override public Result<ResourcePort.Key> simulateExtract(ResourcePort.Key k,long n){return extract0(k,n,budget(),true);}
    @Override public Result<ResourcePort.Key> extract(ResourcePort.Key k,long n){return extract0(k,n,budget(),false);}
    @Override public Result<ResourcePort.Key> simulateInsert(ResourcePort.Key k,long n){return insert0(k,n,budget(),true);}
    @Override public Result<ResourcePort.Key> insert(ResourcePort.Key k,long n){return insert0(k,n,budget(),false);}
    @Override public int preparedInsertCalls() { return 2; }
    @Override public Result<ResourcePort.Key> simulateExtract(ResourcePort.Key k,long n,Evaluator.Budget b){return extract0(k,n,b,true);}
    @Override public Result<ResourcePort.Key> extract(ResourcePort.Key k,long n,Evaluator.Budget b){return extract0(k,n,b,false);}
    @Override public Result<ResourcePort.Key> simulateInsert(ResourcePort.Key k,long n,Evaluator.Budget b){return insert0(k,n,b,true);}
    @Override public Result<ResourcePort.Key> insert(ResourcePort.Key k,long n,Evaluator.Budget b){return insert0(k,n,b,false);}
    private Result<ResourcePort.Key> extract0(ResourcePort.Key raw,long n,Evaluator.Budget b,boolean simulate){try{
        if(!(raw instanceof ResourceKeys.Chemical wanted)||!registered(wanted.id()))throw new Stop(Status.UNSUPPORTED);
        if(n<=0)return result(raw,0);var h=handler(b);
        if(simulate||extractionTank<0){extractionTank=-1;call(b);int count=h.getChemicalTanks();
            for(int i=0;i<count;i++){scan(b);live();call(b);var stack=h.getChemicalInTank(i);if(!stack.isEmpty()&&key(stack).equals(wanted)){extractionTank=i;break;}}
        }
        if(extractionTank<0)return result(raw,0);live();call(b);var actual=h.extractChemical(extractionTank,n,simulate?Action.SIMULATE:Action.EXECUTE);
        return actual.isEmpty()?result(raw,0):result(key(actual),actual.getAmount());
    }catch(Stop stop){return stopped(stop.status);}}
    private Result<ResourcePort.Key> insert0(ResourcePort.Key raw,long n,Evaluator.Budget b,boolean simulate){try{
        if(!(raw instanceof ResourceKeys.Chemical wanted)||!registered(wanted.id()))throw new Stop(Status.UNSUPPORTED);
        if(n<=0)return result(raw,0);var h=handler(b);live();call(b);
        var remainder=h.insertChemical(new ChemicalStack(MekanismAPI.CHEMICAL_REGISTRY.get(wanted.id()),n),simulate?Action.SIMULATE:Action.EXECUTE);
        if(!remainder.isEmpty()&&(!key(remainder).equals(wanted)||remainder.getAmount()>n))
            return new Result<>(Status.PROVIDER_VIOLATION,Optional.of(raw),0,Optional.of(new Amount<ResourcePort.Key>(key(remainder),remainder.getAmount())));
        return result(raw,n-remainder.getAmount());
    }catch(Stop stop){return stopped(stop.status);}}
}
