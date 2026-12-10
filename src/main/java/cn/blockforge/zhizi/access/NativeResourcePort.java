package cn.blockforge.zhizi.access;

import appeng.api.stacks.AEFluidKey;
import appeng.api.stacks.AEItemKey;
import cn.blockforge.zhizi.logic.Evaluator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.neoforged.neoforge.transfer.resource.Resource;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.Transaction;

/** The same native handler operations run in a transaction for simulations and real transfers. */
public final class NativeResourcePort implements ResourcePort<ResourcePort.Key> {
    private final Kind kind;
    private final Supplier<?> provider;
    private final BooleanSupplier available;
    private final BooleanSupplier gate;
    private final int first;
    private final int last;
    private Object selectedProvider;
    private int extractSlot = -1;
    private int insertSlot = -1;

    public NativeResourcePort(Kind kind, Supplier<?> provider, BooleanSupplier available,
                              BooleanSupplier gate, int first, int last) {
        this.kind = java.util.Objects.requireNonNull(kind);
        this.provider = provider;
        this.available = available;
        this.gate = gate;
        this.first = Math.max(0, first);
        this.last = last;
    }

    private static final class Stop extends RuntimeException {
        final Status status;
        Stop(Status status) { this.status = status; }
    }

    private void call(Evaluator.Budget budget) {
        if (!budget.consumeCapability()) throw new Stop(Status.BUDGET_EXHAUSTED);
        if (!gate.getAsBoolean()) throw new Stop(Status.BLOCKED);
    }

    private static void scan(Evaluator.Budget budget) {
        if (!budget.consumeScannedSlot()) throw new Stop(Status.BUDGET_EXHAUSTED);
    }

    private Object handler(Evaluator.Budget budget) {
        if (!available.getAsBoolean()) throw new Stop(Status.UNAVAILABLE);
        if (kind == Kind.CHEMICAL || kind == Kind.REDSTONE) throw new Stop(Status.UNSUPPORTED);
        call(budget);
        var actual = provider.get();
        if (actual == null) throw new Stop(Status.UNSUPPORTED);
        if (actual != selectedProvider) {
            selectedProvider = actual;
            extractSlot = -1;
            insertSlot = -1;
        }
        return actual;
    }

    private static Result<Key> result(Key key, long amount) {
        return new Result<>(Status.KNOWN, Optional.ofNullable(key), amount);
    }

    private static Result<Key> stopped(Status status) {
        return new Result<>(status, Optional.empty(), 0);
    }

    private static Evaluator.Budget defaultBudget() {
        return new Evaluator.LimitedBudget(1024, 64, 128);
    }

    private int start() { return kind == Kind.ITEM ? first : 0; }

    private int end(ResourceHandler<?> handler, Evaluator.Budget budget) {
        call(budget);
        int count = handler.size();
        if (count < 0) throw new Stop(Status.PROVIDER_VIOLATION);
        return kind == Kind.ITEM && last >= 0 ? (int)Math.min(count, (long)last + 1) : count;
    }

    private static long checkedAmount(long amount) {
        if (amount < 0) throw new Stop(Status.PROVIDER_VIOLATION);
        return amount;
    }

    private long energyAmount(Object handler, Evaluator.Budget budget) {
        scan(budget);
        call(budget);
        return checkedAmount(((EnergyHandler)handler).getAmountAsLong());
    }

    private static Key keyOf(Resource resource) {
        if (resource instanceof ItemResource item) {
            return new ResourceKeys.Item(java.util.Objects.requireNonNull(AEItemKey.of(item.toStack(1))));
        }
        if (resource instanceof FluidResource fluid) {
            return new ResourceKeys.Fluid(java.util.Objects.requireNonNull(AEFluidKey.of(fluid.toStack(1))));
        }
        throw new Stop(Status.PROVIDER_VIOLATION);
    }

    private static Resource resourceOf(Key key) {
        return switch (key) {
            case ResourceKeys.Item item -> ItemResource.of(item.nativeKey().toStack(1));
            case ResourceKeys.Fluid fluid -> FluidResource.of(fluid.nativeKey().toStack(1));
            default -> throw new Stop(Status.UNSUPPORTED);
        };
    }

    @Override public Read<Key> read(int scans) { return read(scans, defaultBudget()); }
    @Override public Result<Key> simulateExtract(Key key, long amount) { return simulateExtract(key, amount, defaultBudget()); }
    @Override public Result<Key> extract(Key key, long amount) { return extract(key, amount, defaultBudget()); }
    @Override public Result<Key> simulateInsert(Key key, long amount) { return simulateInsert(key, amount, defaultBudget()); }
    @Override public Result<Key> insert(Key key, long amount) { return insert(key, amount, defaultBudget()); }

    @Override
    public Read<Key> read(int limit, Evaluator.Budget budget) {
        try {
            var actual = handler(budget);
            if (kind == Kind.FE) {
                return new Read<>(Status.KNOWN, List.of(new Amount<>(ResourceKeys.Energy.FE, energyAmount(actual, budget))));
            }
            var resources = (ResourceHandler<?>)actual;
            var amounts = new LinkedHashMap<Key, Long>();
            int start = start();
            int end = end(resources, budget);
            for (int slot = start; slot < end; slot++) {
                if (slot - start >= Math.max(0, limit)) throw new Stop(Status.INCOMPLETE);
                scan(budget);
                call(budget);
                Resource resource = resources.getResource(slot);
                if (resource.isEmpty()) continue;
                call(budget);
                long amount = checkedAmount(resources.getAmountAsLong(slot));
                if (amount != 0) amounts.merge(keyOf(resource), amount, Math::addExact);
            }
            return new Read<>(Status.KNOWN, amounts.entrySet().stream()
                .map(entry -> new Amount<>(entry.getKey(), entry.getValue())).toList());
        } catch (Stop failure) {
            return new Read<>(failure.status, List.of());
        }
    }

    /** A completed range below the threshold is an exact count. */
    public Result<Key> countThrough(Key key, long threshold, Evaluator.Budget budget) {
        if (threshold <= 0) return result(key, 0);
        if (key.kind() != kind) return stopped(Status.UNSUPPORTED);
        try {
            var actual = handler(budget);
            if (kind == Kind.FE) return result(key, Math.min(energyAmount(actual, budget), threshold));
            var handler = (ResourceHandler<?>)actual;
            var requested = resourceOf(key);
            long found = 0;
            int end = end(handler, budget);
            for (int slot = start(); slot < end; slot++) {
                scan(budget);
                call(budget);
                if (!requested.equals(handler.getResource(slot))) continue;
                call(budget);
                long amount = checkedAmount(handler.getAmountAsLong(slot));
                if (amount >= threshold - found) return result(key, threshold);
                found += amount;
            }
            return result(key, found);
        } catch (Stop failure) {
            return stopped(failure.status);
        }
    }

    @Override public Result<Key> simulateExtract(Key key, long amount, Evaluator.Budget budget) {
        return transfer(key, amount, budget, true, true);
    }
    @Override public Result<Key> extract(Key key, long amount, Evaluator.Budget budget) {
        return transfer(key, amount, budget, true, false);
    }
    @Override public Result<Key> simulateInsert(Key key, long amount, Evaluator.Budget budget) {
        return transfer(key, amount, budget, false, true);
    }
    @Override public Result<Key> insert(Key key, long amount, Evaluator.Budget budget) {
        return transfer(key, amount, budget, false, false);
    }

    @SuppressWarnings("unchecked") // The capability associated with the resource kind determines the handler type.
    private Result<Key> transfer(Key key, long amount, Evaluator.Budget budget, boolean extract, boolean simulate) {
        if (amount <= 0 || key.kind() != kind) return result(key, 0);
        try {
            var actual = handler(budget);
            int request = (int)Math.min(amount, Integer.MAX_VALUE);
            try (var transaction = Transaction.openRoot()) {
                int moved;
                if (kind == Kind.FE) {
                    var energy = (EnergyHandler)actual;
                    call(budget);
                    moved = checkedMove(extract ? energy.extract(request, transaction) : energy.insert(request, transaction), request);
                } else {
                    moved = transferSlots((ResourceHandler<Resource>)actual, resourceOf(key), request, budget,
                        extract, simulate, transaction);
                }
                if (!simulate && moved > 0) transaction.commit();
                return result(key, moved);
            }
        } catch (Stop failure) {
            return stopped(failure.status);
        }
    }

    private int transferSlots(ResourceHandler<Resource> handler, Resource resource, int request,
                              Evaluator.Budget budget, boolean extract, boolean simulate, Transaction transaction) {
        if (resource instanceof ItemResource item) {
            request = Math.min(request, item.getMaxStackSize());
            int selected = extract ? extractSlot : insertSlot;
            if (!simulate && selected >= 0) return move(handler, resource, request, selected, extract, budget, transaction);
            if (extract) extractSlot = -1;
            else insertSlot = -1;
            int end = end(handler, budget);
            for (int slot = start(); slot < end; slot++) {
                scan(budget);
                if (extract) {
                    call(budget);
                    if (!resource.equals(handler.getResource(slot))) continue;
                }
                int moved = move(handler, resource, request, slot, extract, budget, transaction);
                if (moved == 0) continue;
                if (extract) extractSlot = slot;
                else insertSlot = slot;
                return moved;
            }
            return 0;
        }
        int moved = 0;
        int end = end(handler, budget);
        for (int slot = start(); slot < end && moved < request; slot++) {
            scan(budget);
            moved += move(handler, resource, request - moved, slot, extract, budget, transaction);
        }
        return moved;
    }

    private int move(ResourceHandler<Resource> handler, Resource resource, int request, int slot,
                     boolean extract, Evaluator.Budget budget, Transaction transaction) {
        call(budget);
        return checkedMove(extract ? handler.extract(slot, resource, request, transaction)
            : handler.insert(slot, resource, request, transaction), request);
    }

    private static int checkedMove(int moved, int requested) {
        if (moved < 0 || moved > requested) throw new Stop(Status.PROVIDER_VIOLATION);
        return moved;
    }
}
