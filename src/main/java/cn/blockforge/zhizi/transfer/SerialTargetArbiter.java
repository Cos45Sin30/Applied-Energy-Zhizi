package cn.blockforge.zhizi.transfer;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/** Server-thread shared locks, including source locks against callback reentry. */
public final class SerialTargetArbiter implements TargetArbiter {
    private final Set<Target> busy=new HashSet<>();
    public Optional<Lease> acquire(Target source,Target target) {
        if(source.equals(target)||busy.contains(source)||busy.contains(target))return Optional.empty();
        busy.add(source);busy.add(target);
        return Optional.of(new Lease() {
            private boolean closed;
            public void close() {if(!closed){closed=true;busy.remove(source);busy.remove(target);}}
        });
    }
}
