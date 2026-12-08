package cn.blockforge.zhizi.management;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Menu-owned authority. Frame is always freshly derived from actual server objects. */
public final class SessionGate {
    public record Frame(String dimension, UUID anchorInstance, boolean alive, boolean spectator,
        boolean chunkLoaded, double distanceSquared, boolean anchorView, boolean anchorEdit,
        boolean dispatcherView, boolean dispatcherEdit, boolean panelActive, boolean primaryActive,
        boolean panelPrimarySameGrid) {}
    private ManagementSession session;
    private boolean closed;
    private long observed=Long.MIN_VALUE;
    public SessionGate(ManagementSession session){this.session=Objects.requireNonNull(session);}
    public ManagementSession session(){return session;}
    public boolean valid(UUID actor,int container,UUID nonce,UUID requestedDispatcher,Frame f,boolean edit,long now){
        if(closed || f==null || now<0 || now<observed)return false;
        observed=now;
        if(now>=session.expiresAtTick() || !session.playerId().equals(actor) || container!=session.containerId()
            || !session.sessionId().equals(nonce) || !session.anchor().dimension().equals(f.dimension())
            || !session.anchor().instanceId().equals(f.anchorInstance()) || !f.chunkLoaded() || !f.alive() || f.spectator()
            || !Double.isFinite(f.distanceSquared()) || f.distanceSquared()<0 || f.distanceSquared()>64
            || !f.anchorView() || (edit && !f.anchorEdit()))return false;
        UUID selected=session.selectedDispatcherId().orElse(null);
        if(!Objects.equals(selected,requestedDispatcher) || (edit && selected==null))return false;
        if(selected!=null && (!f.dispatcherView() || (edit && !f.dispatcherEdit())))return false;
        return session.anchor().kind()==ManagementSession.Kind.LOCAL_DISPATCHER
            || selected==null
            || (f.panelActive() && f.primaryActive() && f.panelPrimarySameGrid());
    }
    /** Only the server service may call this, after independently checking the new PRIMARY candidate. */
    public void select(UUID dispatcher){
        if(closed)throw new IllegalStateException("CLOSED_SESSION");
        session=new ManagementSession(session.sessionId(),session.containerId(),session.playerId(),session.anchor(),Optional.of(dispatcher),session.expiresAtTick());
    }
    /** Activity renewal is explicit: stillValid queries cannot keep a session alive. */
    public void touch(long now){
        if(!closed && now>=0 && now<session.expiresAtTick() && now<=Long.MAX_VALUE-12000)
            session=new ManagementSession(session.sessionId(),session.containerId(),session.playerId(),session.anchor(),session.selectedDispatcherId(),now+12000);
    }
    public void close(){closed=true;}
}
