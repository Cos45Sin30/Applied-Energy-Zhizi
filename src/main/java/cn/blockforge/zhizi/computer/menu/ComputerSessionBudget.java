package cn.blockforge.zhizi.computer.menu;

import java.util.*;

/** Server-thread rolling limiter; shared per actual ServerPlayer across reopened menus. */
public final class ComputerSessionBudget {
    private final ArrayDeque<Long> total=new ArrayDeque<>(),mutations=new ArrayDeque<>();
    private boolean pending;private long lastRequest=-1;
    public boolean admit(long now,long request,boolean mutation){
        while(!total.isEmpty()&&now-total.getFirst()>=1000)total.removeFirst();
        while(!mutations.isEmpty()&&now-mutations.getFirst()>=1000)mutations.removeFirst();
        if(pending||request<=lastRequest||total.size()>=40||mutation&&mutations.size()>=10)return false;
        total.addLast(now);if(mutation)mutations.addLast(now);lastRequest=request;pending=true;return true;
    }
    public boolean chargeMutation(long now){while(!mutations.isEmpty()&&now-mutations.getFirst()>=1000)mutations.removeFirst();if(mutations.size()>=10)return false;mutations.addLast(now);return true;}
    public void finish(long request){if(request==lastRequest)pending=false;}
    public void finish(){pending=false;}
    public boolean pending(){return pending;}
    public static boolean live(long admitted,long now){return now>=admitted&&now-admitted<=2000;}
    /** Client correlation: no old ACK may overwrite the currently edited draft or newer page. */
    public static boolean accepts(int container,UUID nonce,UUID registration,UUID instance,long view,long request,
            int gotContainer,UUID gotNonce,UUID gotRegistration,UUID gotInstance,long gotView,long gotRequest){
        return container==gotContainer&&nonce.equals(gotNonce)&&registration.equals(gotRegistration)&&instance.equals(gotInstance)&&view==gotView&&request==gotRequest;
    }
}
