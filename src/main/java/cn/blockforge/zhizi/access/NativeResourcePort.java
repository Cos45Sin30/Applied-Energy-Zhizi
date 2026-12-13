package cn.blockforge.zhizi.access;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import cn.blockforge.zhizi.logic.Evaluator;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

/** Standard capability adapter. Exactly one external mutation per extract/insert receipt. */
public final class NativeResourcePort implements ResourcePort<ResourcePort.Key> {
    private final Kind kind;private final Supplier<?> provider;private final BooleanSupplier available,gate;
    private final int first,last;private Object selectedProvider;private int extractSlot=-1,insertSlot=-1;
    public NativeResourcePort(Kind kind,Supplier<?> provider,BooleanSupplier available,BooleanSupplier gate,int first,int last) {
        this.kind=Objects.requireNonNull(kind);this.provider=provider;this.available=available;this.gate=gate;this.first=Math.max(0,first);this.last=last;
    }
    private static final class Stop extends RuntimeException {final Status status;Stop(Status s){status=s;}}
    private void call(Evaluator.Budget budget) {if(!budget.consumeCapability())throw new Stop(Status.BUDGET_EXHAUSTED);}
    private void scan(Evaluator.Budget budget) {if(!budget.consumeScannedSlot())throw new Stop(Status.BUDGET_EXHAUSTED);}
    private Object handler(Evaluator.Budget b) {
        if(!available.getAsBoolean())throw new Stop(Status.UNAVAILABLE);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
        if(kind==Kind.CHEMICAL||kind==Kind.REDSTONE)throw new Stop(Status.UNSUPPORTED);
        call(b);var p=provider.get();if(p==null)throw new Stop(Status.UNSUPPORTED);
        if(selectedProvider!=p){selectedProvider=p;extractSlot=-1;insertSlot=-1;}return p;
    }
    private static Result<Key> result(Key key,long n) {return new Result<>(Status.KNOWN,Optional.ofNullable(key),n);}
    private static Result<Key> stopped(Status s) {return new Result<>(s,Optional.empty(),0);}
    private static Evaluator.Budget defaultBudget(){return new Evaluator.LimitedBudget(1024,64,128);}
    public Read<Key> read(int scans){return read(scans,defaultBudget());}
    public Result<Key> simulateExtract(Key k,long n){return simulateExtract(k,n,defaultBudget());}
    public Result<Key> extract(Key k,long n){return extract(k,n,defaultBudget());}
    public Result<Key> simulateInsert(Key k,long n){return simulateInsert(k,n,defaultBudget());}
    public Result<Key> insert(Key k,long n){return insert(k,n,defaultBudget());}
    @Override public int preparedInsertCalls() { return kind == Kind.FE ? 3 : 2; }
    @Override public Read<Key> read(int limit,Evaluator.Budget b) {
        try {
            var p=handler(b);var amounts=new LinkedHashMap<Key,Long>();int count;
            if(kind==Kind.ITEM) {call(b);count=((IItemHandler)p).getSlots();}
            else if(kind==Kind.FLUID){call(b);count=((IFluidHandler)p).getTanks();}
            else {scan(b);call(b);long n=((IEnergyStorage)p).getEnergyStored();if(n<0)return new Read<>(Status.PROVIDER_VIOLATION,List.of());return new Read<>(Status.KNOWN,List.of(new Amount<>(ResourceKeys.Energy.FE,n)));}
            if(count<0)throw new Stop(Status.PROVIDER_VIOLATION);
            int start=kind==Kind.ITEM?first:0,end=kind==Kind.ITEM&&last>=0?(int)Math.min(count,(long)last+1):count;
            int done=0;for(int i=start;i<end;i++) {
                if(done++>=Math.max(0,limit))throw new Stop(Status.INCOMPLETE);scan(b);call(b);
                if(kind==Kind.ITEM) {var stack=((IItemHandler)p).getStackInSlot(i);if(!stack.isEmpty())amounts.merge(new ResourceKeys.Item(Objects.requireNonNull(AEItemKey.of(stack))),(long)stack.getCount(),Math::addExact);}
                else {var fluid=((IFluidHandler)p).getFluidInTank(i);if(!fluid.isEmpty())amounts.merge(new ResourceKeys.Fluid(Objects.requireNonNull(AEFluidKey.of(fluid))),(long)fluid.getAmount(),Math::addExact);}
            }
            return new Read<>(Status.KNOWN,amounts.entrySet().stream().map(e->new Amount<Key>(e.getKey(),e.getValue())).toList());
        }catch(Stop ex){return new Read<>(ex.status,List.of());}
    }
    /** Fresh exact-key lower-bound proof, not a complete inventory count. Stop once threshold is met.
     * A completed range below threshold is an exact count; budget/incomplete scans return no usable amount.
     * This prevents a retain check from scanning irrelevant remaining slots after sufficient stock is proven. */
    public Result<Key> countThrough(Key key,long threshold,Evaluator.Budget b) {
        if(threshold<=0)return result(key,0);if(key.kind()!=kind)return stopped(Status.UNSUPPORTED);
        try {
            var p=handler(b);long found=0;
            if(kind==Kind.ITEM&&key instanceof ResourceKeys.Item item) {
                call(b);var h=(IItemHandler)p;int count=h.getSlots();if(count<0)throw new Stop(Status.PROVIDER_VIOLATION);
                int end=last<0?count:(int)Math.min(count,(long)last+1);
                for(int i=first;i<end;i++) {
                    scan(b);call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                    var stack=h.getStackInSlot(i);if(item.nativeKey().matches(stack))found=Math.addExact(found,stack.getCount());
                    if(found>=threshold)return result(key,threshold);
                }
            } else if(kind==Kind.FLUID&&key instanceof ResourceKeys.Fluid fluid) {
                call(b);var h=(IFluidHandler)p;int count=h.getTanks();if(count<0)throw new Stop(Status.PROVIDER_VIOLATION);
                for(int i=0;i<count;i++) {
                    scan(b);call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                    var stack=h.getFluidInTank(i);if(fluid.nativeKey().matches(stack))found=Math.addExact(found,stack.getAmount());
                    if(found>=threshold)return result(key,threshold);
                }
            } else if(kind==Kind.FE&&key==ResourceKeys.Energy.FE) {
                scan(b);call(b);found=((IEnergyStorage)p).getEnergyStored();if(found<0)throw new Stop(Status.PROVIDER_VIOLATION);
                return result(key,Math.min(found,threshold));
            } else return stopped(Status.UNSUPPORTED);
            return result(key,found);
        }catch(Stop ex){return stopped(ex.status);}
    }
    @Override public Result<Key> simulateExtract(Key k,long n,Evaluator.Budget b){return extract0(k,n,b,true);}
    @Override public Result<Key> extract(Key k,long n,Evaluator.Budget b){return extract0(k,n,b,false);}
    private Result<Key> extract0(Key k,long n,Evaluator.Budget b,boolean simulate) {
        try {
            if(n<=0||k.kind()!=kind)return result(k,0);var p=handler(b);int request=(int)Math.min(n,Integer.MAX_VALUE);
            if(kind==Kind.ITEM&&k instanceof ResourceKeys.Item item) {
                var handler = (IItemHandler) p;
                int wanted = Math.min(request, item.maxStackSize());
                if (simulate || extractSlot < 0) {
                    extractSlot = -1;
                    call(b);
                    int count = handler.getSlots();
                    if (count < 0) throw new Stop(Status.PROVIDER_VIOLATION);
                    int end = last < 0 ? count : (int) Math.min(count, (long) last + 1);
                    for (int slot = first; slot < end; slot++) {
                        scan(b); call(b);
                        if (!gate.getAsBoolean()) throw new Stop(Status.BLOCKED);
                        if (!item.nativeKey().matches(handler.getStackInSlot(slot))) continue;
                        call(b);
                        if (!gate.getAsBoolean()) throw new Stop(Status.BLOCKED);
                        var available = handler.extractItem(slot, wanted, true);
                        if (available.isEmpty()) continue;
                        extractSlot = slot;
                        if (simulate) return itemResult(k, available);
                        break;
                    }
                }
                if (extractSlot < 0) return result(k,0);
                call(b);
                if (!gate.getAsBoolean()) throw new Stop(Status.BLOCKED);
                return itemResult(k, handler.extractItem(extractSlot, wanted, false));
            }
            if(kind==Kind.FLUID&&k instanceof ResourceKeys.Fluid fluid) {
                call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                FluidStack actual=((IFluidHandler)p).drain(fluid.nativeKey().toStack(request),simulate?IFluidHandler.FluidAction.SIMULATE:IFluidHandler.FluidAction.EXECUTE);
                return actual.isEmpty()?result(k,0):result(new ResourceKeys.Fluid(Objects.requireNonNull(AEFluidKey.of(actual))),actual.getAmount());
            }
            if(kind==Kind.FE&&k==ResourceKeys.Energy.FE) {
                var h=(IEnergyStorage)p;call(b);if(!h.canExtract())return result(k,0);call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                return result(k,h.extractEnergy(request,simulate));
            }
            return stopped(Status.UNSUPPORTED);
        }catch(Stop ex){return stopped(ex.status);}
    }
    private Result<Key> itemResult(Key requested, ItemStack stack) {
        return stack.isEmpty() ? result(requested, 0)
            : result(new ResourceKeys.Item(Objects.requireNonNull(AEItemKey.of(stack))), stack.getCount());
    }
    @Override public Result<Key> simulateInsert(Key k,long n,Evaluator.Budget b){return insert0(k,n,b,true);}
    @Override public Result<Key> insert(Key k,long n,Evaluator.Budget b){return insert0(k,n,b,false);}
    private Result<Key> insert0(Key k,long n,Evaluator.Budget b,boolean simulate) {
        try {
            if(n<=0||k.kind()!=kind)return result(k,0);var p=handler(b);int request=(int)Math.min(n,Integer.MAX_VALUE);
            if(kind==Kind.ITEM&&k instanceof ResourceKeys.Item item) {
                var h=(IItemHandler)p;int slot=insertSlot;
                request=Math.min(request,item.maxStackSize());
                if(simulate||slot<0) {
                    call(b);int count=h.getSlots();if(count<0)throw new Stop(Status.PROVIDER_VIOLATION);
                    int end=last<0?count:(int)Math.min(count,(long)last+1);insertSlot=-1;
                    for(int i=first;i<end;i++) {
                        scan(b);call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                        var remainder=h.insertItem(i,item.nativeKey().toStack(request),true);var r=remainder(k,request,remainder);
                        if(r.status()!=Status.KNOWN)return r;if(r.actual()>0){insertSlot=i;return simulate?r:insertAt(h,item,request,i,b);}
                    }
                    return result(k,0);
                }
                return insertAt(h,item,request,slot,b);
            }
            if(kind==Kind.FLUID&&k instanceof ResourceKeys.Fluid fluid) {
                call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                return result(k,((IFluidHandler)p).fill(fluid.nativeKey().toStack(request),simulate?IFluidHandler.FluidAction.SIMULATE:IFluidHandler.FluidAction.EXECUTE));
            }
            if(kind==Kind.FE&&k==ResourceKeys.Energy.FE) {
                var h=(IEnergyStorage)p;call(b);if(!h.canReceive())return result(k,0);call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
                return result(k,h.receiveEnergy(request,simulate));
            }
            return stopped(Status.UNSUPPORTED);
        }catch(Stop ex){return stopped(ex.status);}
    }
    private Result<Key> insertAt(IItemHandler h,ResourceKeys.Item key,int request,int slot,Evaluator.Budget b) {
        call(b);if(!gate.getAsBoolean())throw new Stop(Status.BLOCKED);
        return remainder(key,request,h.insertItem(slot,key.nativeKey().toStack(request),false));
    }
    private Result<Key> remainder(Key key,int offered,ItemStack remainder) {
        if(!remainder.isEmpty()&&(!(key instanceof ResourceKeys.Item item)||!item.nativeKey().matches(remainder)||remainder.getCount()>offered))
            return new Result<>(Status.PROVIDER_VIOLATION,Optional.of(key),0,Optional.of(new Amount<Key>(new ResourceKeys.Item(Objects.requireNonNull(AEItemKey.of(remainder))),remainder.getCount())));
        long accepted=(long)offered-remainder.getCount();return result(key,accepted);
    }
}
