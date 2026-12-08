package cn.blockforge.zhizi.access;

import java.util.List;
import java.util.Optional;

/** Unavailable is explicit; absence never masquerades as an empty inventory. */
public record UnavailableResourcePort(ResourcePort.Status status) implements ResourcePort<ResourcePort.Key> {
    public Read<Key> read(int scans){return new Read<>(status,List.of());}
    private Result<Key> result(){return new Result<>(status,Optional.empty(),0);}
    public Result<Key> simulateExtract(Key key,long n){return result();}
    public Result<Key> extract(Key key,long n){return result();}
    public Result<Key> simulateInsert(Key key,long n){return result();}
    public Result<Key> insert(Key key,long n){return result();}
}
