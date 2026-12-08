package cn.blockforge.zhizi.access;

import cn.blockforge.zhizi.logic.Evaluator;
import java.util.Optional;

/** Retain is re-counted from the current exact key before simulate/extract, never from an old condition snapshot. */
public final class RetainedResourcePort implements ResourcePort<ResourcePort.Key> {
    private final ResourcePort<ResourcePort.Key> source;private final long retain;
    public RetainedResourcePort(ResourcePort<ResourcePort.Key> source,long retain){
        this.source=java.util.Objects.requireNonNull(source);if(retain<0)throw new IllegalArgumentException("NEGATIVE_RETAIN");this.retain=retain;
    }
    public Read<Key> read(int n){return source.read(n);}
    public Read<Key> read(int n,Evaluator.Budget b){return source.read(n,b);}
    private Result<Key> extraction(Key key,long n,boolean simulate,Evaluator.Budget b) {
        if(n<=0)return new Result<>(Status.KNOWN,Optional.of(key),0);
        long count=0;
        if(retain>0) {
            if(source instanceof NativeResourcePort nativePort) {
                // Sufficient lower bound is retain+n; no need to traverse remaining unrelated slots/tanks.
                // This is repeated before actual extraction, not cached from simulation or the rule snapshot.
                long threshold=retain>Long.MAX_VALUE-n?Long.MAX_VALUE:retain+n;
                var proof=nativePort.countThrough(key,threshold,b);
                if(proof.status()!=Status.KNOWN)return new Result<>(proof.status(),Optional.empty(),0);
                count=proof.actual();
            } else {
                var read=source.read(128,b);if(read.status()!=Status.KNOWN)return new Result<>(read.status(),Optional.empty(),0);
                for(var amount:read.amounts())if(key.equals(amount.key()))count=Math.addExact(count,amount.amount());
            }
            if(count<=retain)return new Result<>(Status.KNOWN,Optional.of(key),0);
            n=Math.min(n,Math.subtractExact(count,retain));
        }
        return simulate?source.simulateExtract(key,n,b):source.extract(key,n,b);
    }
    public Result<Key> simulateExtract(Key k,long n,Evaluator.Budget b){return extraction(k,n,true,b);}
    public Result<Key> extract(Key k,long n,Evaluator.Budget b){return extraction(k,n,false,b);}
    public Result<Key> simulateInsert(Key k,long n,Evaluator.Budget b){return source.simulateInsert(k,n,b);}
    public Result<Key> insert(Key k,long n,Evaluator.Budget b){return source.insert(k,n,b);}
    private static Evaluator.Budget budget(){return new Evaluator.LimitedBudget(1024,64,128);}
    public Result<Key> simulateExtract(Key k,long n){return simulateExtract(k,n,budget());}
    public Result<Key> extract(Key k,long n){return extract(k,n,budget());}
    public Result<Key> simulateInsert(Key k,long n){return source.simulateInsert(k,n);}
    public Result<Key> insert(Key k,long n){return source.insert(k,n);}
}
