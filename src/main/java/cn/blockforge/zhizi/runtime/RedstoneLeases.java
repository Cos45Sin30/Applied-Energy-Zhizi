package cn.blockforge.zhizi.runtime;

import java.util.*;
import java.util.function.Predicate;
import cn.blockforge.zhizi.access.EndpointRef.Face;

/** Transient per-interface output authority. Callers gate every real read/output against the world. */
public final class RedstoneLeases {
    public record Lease(UUID source,long revision,UUID rule,int level,long expiresAt,long sequence,Face face) { }
    private final Map<UUID,Lease> leases=new HashMap<>();
    private long sequence,lastTime=Long.MIN_VALUE;
    public void set(UUID source,long revision,UUID rule,int level,long expiresAt){
        set(source,revision,rule,level,expiresAt,null);
    }
    public void set(UUID source,long revision,UUID rule,int level,long expiresAt,Face face){
        Objects.requireNonNull(source);Objects.requireNonNull(rule);
        if(revision<0||level<0||level>15)throw new IllegalArgumentException("INVALID_LEASE");
        leases.put(rule,new Lease(source,revision,rule,level,expiresAt,++sequence,face));
    }
    public int output(long now,boolean freshGate,long revision){
        if(now<lastTime||!freshGate){clear();lastTime=now;return 0;}
        lastTime=now;
        leases.values().removeIf(lease->lease.revision()!=revision||now>=lease.expiresAt());
        return leases.values().stream().max(Comparator.comparingLong(Lease::sequence)).map(Lease::level).orElse(0);
    }
    public Optional<Lease> winner(){return leases.values().stream().max(Comparator.comparingLong(Lease::sequence));}
    public void revokeRule(UUID rule){leases.remove(rule);}
    public void revokeWhere(Predicate<Lease> invalid){leases.values().removeIf(invalid);}
    public void clear(){leases.clear();}
}
