package cn.blockforge.zhizi.management;

import java.util.ArrayDeque;

/** Server-player owned, bounded rolling windows. Call with monotonic milliseconds. */
public final class ManagementRateLimit {
    private final ArrayDeque<Long> edits=new ArrayDeque<>(10),requests=new ArrayDeque<>(40);
    private long observed=Long.MIN_VALUE;
    public boolean allow(boolean mutation,long millis){
        long now=Math.max(millis,observed);observed=now;
        while(!requests.isEmpty() && now-requests.peekFirst()>=1000)requests.removeFirst();
        while(!edits.isEmpty() && now-edits.peekFirst()>=1000)edits.removeFirst();
        if(requests.size()>=40 || (mutation && edits.size()>=10))return false;
        requests.addLast(now);if(mutation)edits.addLast(now);return true;
    }
}
