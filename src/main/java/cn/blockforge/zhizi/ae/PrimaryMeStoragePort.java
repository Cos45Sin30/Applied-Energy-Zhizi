package cn.blockforge.zhizi.ae;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.storage.StorageHelper;
import appeng.api.stacks.AEKey;
import cn.blockforge.zhizi.compat.mekanism.MekanismMeKeys;
import cn.blockforge.zhizi.compat.magic.MagicMeKeys;
import cn.blockforge.zhizi.access.*;
import cn.blockforge.zhizi.logic.Evaluator;
import java.util.*;
import java.util.function.BooleanSupplier;

/** Authorized resource access to the selected dispatcher’s actual primary grid. */
public final class PrimaryMeStoragePort implements MeStorageEndpoint<ResourcePort.Key> {
    private final AeDispatcherAccess host;private final ResourcePort.Kind kind;private final Set<ResourcePort.Key> required;
    private final BooleanSupplier gate;private appeng.api.stacks.AEKey discoveryKey;
    public PrimaryMeStoragePort discover(appeng.api.stacks.AEKey seed){discoveryKey=seed;return this;}
    public PrimaryMeStoragePort(AeDispatcherAccess host,ResourcePort.Kind kind,Set<ResourcePort.Key> required,BooleanSupplier gate) {
        this.host=host;this.kind=kind;this.required=Set.copyOf(required);this.gate=gate;
    }
    public AeDispatcherAccess dispatcher(){return host;}
    public static final String REJECTION_CODE="DEPRECATED_MAIN_STORAGE_ACCESS";
    /** Legacy refs are rejected explicitly; BLOCKED is not a known empty inventory. */
    public String rejectionCode(){return REJECTION_CODE;}
    private static Evaluator.Budget budget(){return new Evaluator.LimitedBudget(1024,64,128);}
    public Read<ResourcePort.Key> read(int scans){return read(scans,budget());}
    public Result<ResourcePort.Key> simulateExtract(ResourcePort.Key k,long n){return io(k,n,true,true,budget());}
    public Result<ResourcePort.Key> extract(ResourcePort.Key k,long n){return io(k,n,true,false,budget());}
    public Result<ResourcePort.Key> simulateInsert(ResourcePort.Key k,long n){return io(k,n,false,true,budget());}
    public Result<ResourcePort.Key> insert(ResourcePort.Key k,long n){return io(k,n,false,false,budget());}
    @Override public int preparedInsertCalls() { return 4; }
    public Result<ResourcePort.Key> simulateExtract(ResourcePort.Key k,long n,Evaluator.Budget b){return io(k,n,true,true,b);}
    public Result<ResourcePort.Key> extract(ResourcePort.Key k,long n,Evaluator.Budget b){return io(k,n,true,false,b);}
    public Result<ResourcePort.Key> simulateInsert(ResourcePort.Key k,long n,Evaluator.Budget b){return io(k,n,false,true,b);}
    public Result<ResourcePort.Key> insert(ResourcePort.Key k,long n,Evaluator.Budget b){return io(k,n,false,false,b);}
    private Result<ResourcePort.Key> stopped(Status status){return new Result<>(status,Optional.empty(),0);}
    private Result<ResourcePort.Key> io(ResourcePort.Key key,long n,boolean extraction,boolean simulate,Evaluator.Budget b) {
        if (!gate.getAsBoolean() || !host.primaryActive()) return stopped(Status.BLOCKED);
        if (key == null || key.kind() != kind || (!required.isEmpty() && !required.contains(key)))
            return stopped(Status.UNSUPPORTED);
        var grid = host.primaryGrid().orElse(null);
        if (grid == null || grid == host.secondaryGrid().orElse(null)) return stopped(Status.BLOCKED);
        return poweredIo(grid.getEnergyService(), grid.getStorageService().getInventory(), key, n,
            IActionSource.ofMachine(host), extraction, simulate ? Actionable.SIMULATE : Actionable.MODULATE,
            () -> gate.getAsBoolean() && host.primaryActive() && host.primaryGrid().orElse(null) == grid
                && host.secondaryGrid().orElse(null) != grid, b);
    }

    private static AEKey nativeKey(ResourcePort.Key key) {
        if (key instanceof ResourceKeys.Chemical chemical) return MekanismMeKeys.nativeKey(chemical);
        if (key instanceof ResourceKeys.Magic magic) return MagicMeKeys.nativeKey(magic);
        if (key.kind() == Kind.ITEM || key.kind() == Kind.FLUID) return ResourceKeys.nativeKey(key);
        return null;
    }

    private static ResourcePort.Key wrap(AEKey key) {
        if (key instanceof appeng.api.stacks.AEItemKey || key instanceof appeng.api.stacks.AEFluidKey)
            return ResourceKeys.wrap(key);
        return MekanismMeKeys.wrap(key);
    }

    private static final class IoStopped extends RuntimeException {
        final Status status;IoStopped(Status status){super(status.name());this.status=status;}
    }
    /** Same seam used by real primary I/O and public-provider boundary tests. AE alone calculates/pays the fee. */
    public static Result<ResourcePort.Key> poweredIo(appeng.api.networking.energy.IEnergySource energy,
        appeng.api.storage.MEStorage inventory,ResourcePort.Key key,long n,IActionSource source,boolean extraction,
        Actionable mode,BooleanSupplier freshGate,Evaluator.Budget budget) {
        var nativeKey = nativeKey(key);
        if (nativeKey == null) return new Result<>(Status.UNSUPPORTED, Optional.empty(), 0);
        // Check at each forwarded callback, including the helper's internal simulations. A callback may revoke
        // authorization or change epochs before the helper next attempts a fee debit or inventory mutation.
        Runnable before=()->{
            if(!freshGate.getAsBoolean())throw new IoStopped(Status.BLOCKED);
            if(!budget.consumeCapability())throw new IoStopped(Status.BUDGET_EXHAUSTED);
            if(!freshGate.getAsBoolean())throw new IoStopped(Status.BLOCKED);
        };
        appeng.api.networking.energy.IEnergySource guardedEnergy=(amount,action,multiplier)->{
            before.run();return energy.extractAEPower(amount,action,multiplier);
        };
        appeng.api.storage.MEStorage guardedInventory=new appeng.api.storage.MEStorage() {
            public net.minecraft.network.chat.Component getDescription(){return inventory.getDescription();}
            public long insert(appeng.api.stacks.AEKey actual,long amount,Actionable action,IActionSource caller) {
                before.run();return inventory.insert(actual,amount,action,caller);
            }
            public long extract(appeng.api.stacks.AEKey actual,long amount,Actionable action,IActionSource caller) {
                before.run();return inventory.extract(actual,amount,action,caller);
            }
        };
        try {
            long actual=extraction?StorageHelper.poweredExtraction(guardedEnergy,guardedInventory,nativeKey,Math.max(0,n),source,mode)
                :StorageHelper.poweredInsert(guardedEnergy,guardedInventory,nativeKey,Math.max(0,n),source,mode);
            // Never replace a completed actual receipt with zero merely because its callback revoked the gate.
            // For simulation there was no mutation, so a now-stale result cannot authorize later effects.
            if((mode==Actionable.SIMULATE||actual==0)&&!freshGate.getAsBoolean())return new Result<>(Status.BLOCKED,Optional.empty(),0);
            return new Result<>(Status.KNOWN,Optional.of(key),actual);
        }catch(IoStopped stopped){return new Result<>(stopped.status,Optional.empty(),0);}
    }
    @Override public Read<ResourcePort.Key> read(int scans,Evaluator.Budget b) {
        if (!gate.getAsBoolean() || !host.primaryActive()) return new Read<>(Status.BLOCKED, List.of());
        var grid = host.primaryGrid().orElse(null);
        if (grid == null || grid == host.secondaryGrid().orElse(null)) return new Read<>(Status.BLOCKED, List.of());
        if (!b.consumeCapability()) return new Read<>(Status.BUDGET_EXHAUSTED, List.of());
        var inventory = grid.getStorageService().getCachedInventory();
        var amounts = new ArrayList<Amount<ResourcePort.Key>>();
        var magic = ResourceKeys.Magic.forKind(kind);
        var keys = magic == null ? required : Set.<ResourcePort.Key>of(magic);
        if (!keys.isEmpty()) {
            if (keys.size() > scans) return new Read<>(Status.INCOMPLETE, List.of());
            for (var key : keys) {
                if (!b.consumeScannedSlot()) return new Read<>(Status.BUDGET_EXHAUSTED, List.of());
                var nativeKey = nativeKey(key);
                if (nativeKey == null) return new Read<>(Status.UNSUPPORTED, List.of());
                long amount = inventory.get(nativeKey);
                if (amount > 0) amounts.add(new Amount<>(key, amount));
            }
        } else {
            var entries = discoveryKey == null ? inventory : inventory.findFuzzy(discoveryKey, appeng.api.config.FuzzyMode.IGNORE_ALL);
            for (var entry : entries) {
                if (scans-- <= 0) return new Read<>(Status.INCOMPLETE, List.of());
                if (!b.consumeScannedSlot()) return new Read<>(Status.BUDGET_EXHAUSTED, List.of());
                var key = wrap(entry.getKey());
                if (key != null && key.kind() == kind && entry.getLongValue() > 0)
                    amounts.add(new Amount<>(key, entry.getLongValue()));
            }
        }
        boolean fresh = gate.getAsBoolean() && host.primaryActive() && host.primaryGrid().orElse(null) == grid;
        return fresh ? new Read<>(Status.KNOWN, amounts) : new Read<>(Status.BLOCKED, List.of());
    }
}
