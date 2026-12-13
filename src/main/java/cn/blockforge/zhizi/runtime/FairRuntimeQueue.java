package cn.blockforge.zhizi.runtime;

import cn.blockforge.zhizi.config.ExecutionLimits;
import cn.blockforge.zhizi.logic.Evaluator;
import java.util.*;
import java.util.function.BiConsumer;

/** Loaded registrations only. Every level owns a distinct queue and finite rotating tick budget. */
public final class FairRuntimeQueue {
    private final LinkedHashSet<UUID> hosts=new LinkedHashSet<>();
    private UUID next;
    private long lastTick=Long.MIN_VALUE;
    private boolean running;
    public void register(UUID host){hosts.add(Objects.requireNonNull(host));}
    public void unregister(UUID host){hosts.remove(host);if(Objects.equals(next,host))next=null;}
    public void run(long now,BiConsumer<UUID,Evaluator.Budget> work){
        Objects.requireNonNull(work);
        if(running||lastTick==now)return;
        lastTick=now;running=true;
        try {
            List<UUID> order=new ArrayList<>(hosts);if(order.isEmpty())return;
            int start=next==null?0:order.indexOf(next);if(start<0)start=0;
            int[] world={4096,256,4096,2048};
            for(int i=0;i<order.size();i++){
                int index=(start+i)%order.size();UUID host=order.get(index);
                next=order.get((index+1)%order.size());
                if(!hosts.contains(host))continue;
                var budget=new Slice(world);
                try{work.accept(host,budget);}finally{budget.active=false;}
                if(world[0]==0||world[1]==0)break;
            }
        } finally {running=false;}
    }
    static Evaluator.Budget detectionBudget(Evaluator.Budget budget) {
        if (!(budget instanceof Slice slice)) return budget;
        return new Evaluator.Budget() {
            private int steps = 512, calls = 256, scans = 256;
            public boolean consumeStep() {
                if (!slice.active || steps == 0 || slice.world[2] == 0) return false;
                steps--;
                slice.world[2]--;
                return true;
            }
            public boolean consumeCapability() {
                if (!slice.active || calls == 0 || slice.world[3] == 0) return false;
                calls--;
                slice.world[3]--;
                return true;
            }
            public boolean consumeScannedSlot() {
                if (!slice.active || scans == 0) return false;
                scans--;
                return true;
            }
        };
    }

    static Evaluator.Budget orderedScriptTransfers(Evaluator.Budget budget) {
        if (!(budget instanceof Slice slice)) return budget;
        return new Evaluator.Budget() {
            public boolean consumeStep() { return slice.consumeStep(); }
            public boolean consumeScannedSlot() { return slice.consumeScannedSlot(); }
            public boolean hasCapabilityCalls(int count) { return slice.active && slice.world[1] >= count; }
            public boolean consumeCapability() {
                if (!slice.active || slice.world[1] == 0) return false;
                slice.world[1]--;
                return true;
            }
        };
    }

    private static final class Slice implements Evaluator.Budget {
        private final int[] world;
        private int steps=1024,calls=ExecutionLimits.DEFAULT.capabilityCalls(),scans=128;
        private boolean active=true;
        Slice(int[] world){this.world=world;}
        public boolean consumeStep(){if(!active||steps==0||world[0]==0)return false;steps--;world[0]--;return true;}
        public boolean consumeCapability(){if(!active||calls==0||world[1]==0)return false;calls--;world[1]--;return true;}
        public boolean hasCapabilityCalls(int count){return active&&calls>=count&&world[1]>=count;}
        public boolean consumeScannedSlot(){if(!active||scans==0)return false;scans--;return true;}
    }
}
