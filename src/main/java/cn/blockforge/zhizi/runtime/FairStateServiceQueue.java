package cn.blockforge.zhizi.runtime;

import java.util.*;

/** Per-level bounded admission, selected once per gameTime independently of actual BE ticker order. */
public final class FairStateServiceQueue {
    private final int limit;
    private final ArrayDeque<UUID> rotation=new ArrayDeque<>();
    private final Set<UUID> registered=new HashSet<>(),selected=new HashSet<>(),claimed=new HashSet<>();
    private long tick;
    private boolean initialized;
    public FairStateServiceQueue(int limit){
        if(limit<1||limit>256)throw new IllegalArgumentException("STATE_SERVICE_LIMIT");
        this.limit=limit;
    }
    public void register(UUID registration){
        Objects.requireNonNull(registration);
        if(registered.add(registration))rotation.addLast(registration);
    }
    public void unregister(UUID registration){
        if(registered.remove(registration))rotation.removeFirstOccurrence(registration);
        // Do not refill a vacated slot or admit a same-tick re-registration twice.
        selected.remove(registration);
    }
    public boolean admit(UUID registration,long gameTime){
        Objects.requireNonNull(registration);
        if(!initialized||tick!=gameTime){
            initialized=true;tick=gameTime;selected.clear();claimed.clear();
            int count=Math.min(limit,rotation.size());
            for(int i=0;i<count;i++){
                UUID next=rotation.removeFirst();selected.add(next);rotation.addLast(next);
            }
        }
        return registered.contains(registration)&&selected.contains(registration)&&claimed.add(registration);
    }
}
