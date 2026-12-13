package cn.blockforge.zhizi.access;

import cn.blockforge.zhizi.logic.Evaluator;
import java.util.List;
import java.util.Optional;

/** Exact keys and real receipts. Counts are items, mB or FE, never AE energy. */
public interface ResourcePort<K extends ResourcePort.Key> {
    Read<K> read(int scanBudget);
    Result<K> simulateExtract(K key, long requested);
    Result<K> extract(K key, long requested);
    Result<K> simulateInsert(K key, long offered);
    Result<K> insert(K key, long offered);
    default int preparedInsertCalls() { return 1; }
    default Read<K> read(int scans, Evaluator.Budget budget) {
        return budget.consumeCapability() ? read(scans) : new Read<>(Status.BUDGET_EXHAUSTED,List.of());
    }
    default Result<K> simulateExtract(K key,long n,Evaluator.Budget b) { return b.consumeCapability()?simulateExtract(key,n):blocked(); }
    default Result<K> extract(K key,long n,Evaluator.Budget b) { return b.consumeCapability()?extract(key,n):blocked(); }
    default Result<K> simulateInsert(K key,long n,Evaluator.Budget b) { return b.consumeCapability()?simulateInsert(key,n):blocked(); }
    default Result<K> insert(K key,long n,Evaluator.Budget b) { return b.consumeCapability()?insert(key,n):blocked(); }
    private Result<K> blocked() { return new Result<>(Status.BUDGET_EXHAUSTED,Optional.empty(),0); }
    interface Key { Kind kind(); default int maxStackSize() { return 64; } }
    enum Kind { ITEM, FLUID, FE, REDSTONE, CHEMICAL, SOURCE, MANA }
    enum Status { KNOWN, UNSUPPORTED, UNAVAILABLE, UNLOADED, OFFLINE, UNKNOWN, STALE, GRID_MISMATCH,
                  CONFLICT, BLOCKED, RECOVERY_PENDING, BUDGET_EXHAUSTED, INCOMPLETE, PROVIDER_VIOLATION }
    record Amount<K extends Key>(K key,long amount) { }
    record Read<K extends Key>(Status status,List<Amount<K>> amounts) { public Read { amounts=List.copyOf(amounts); } }
    /** actual is extracted/accepted, not requested. Invalid external counts must remain diagnosable. */
    record Result<K extends Key>(Status status,Optional<K> actualKey,long actual,Optional<Amount<K>> unexpectedReturn) {
        public Result(Status status,Optional<K> actualKey,long actual){this(status,actualKey,actual,Optional.empty());}
    }
}
