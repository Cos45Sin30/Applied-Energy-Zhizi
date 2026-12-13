package cn.blockforge.zhizi.client.editor;

import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.management.*;
import com.google.gson.JsonObject;
import java.util.*;

/** Pure menu/draft state. Display permission flags are UX only; every edit still goes to C6. */
public final class DraftEditorModel {
    private final int container;
    private final UUID session;
    private UUID selection;
    private ManagementService.Revisions revisions=new ManagementService.Revisions(0,0,0);
    // The entry and its revision are one snapshot. Background catalog reads can advance revisions.
    private ManagementService.Revisions draftBase;
    private ManagementSnapshot snapshot;
    private ManagementRequest pending;
    private long nextRequest=1,accepted=-1,lastRead=Long.MIN_VALUE,sentAt,draftVersion,submittedVersion;
    private boolean initialized,dirty;
    private String status="WAITING",pendingStatus="WAITING";
    private Program.Variable variable,originalVariable;
    private Program.Rule rule,originalRule;
    public DraftEditorModel(int container,UUID session){
        if(container<0)throw new IllegalArgumentException("CONTAINER");this.container=container;this.session=Objects.requireNonNull(session);
    }
    public boolean matches(ManagementSnapshot value){
        if(value.containerId()!=container||!session.equals(value.sessionId())||value.requestId()<=accepted)return false;
        if(!initialized)return value.requestId()==0;
        if(pending==null||pending.requestId()!=value.requestId()||!pending.operation().name().equals(value.operation()))return false;
        if("INVALID_SESSION".equals(value.status())&&value.selection()==null)return true;
        // A panel can acquire its first authorized selection during a discovery refresh.
        if(selection==null&&pending.operation()==ManagementRequest.Operation.DISCOVER&&"OK".equals(value.status()))return true;
        UUID expected=pending.operation()==ManagementRequest.Operation.SELECT&&"OK".equals(value.status())?pending.target():selection;
        return Objects.equals(expected,value.selection());
    }
    public boolean accept(ManagementSnapshot value){
        if(!matches(value))return false;
        if(initialized&&"INVALID_SESSION".equals(value.status())&&value.selection()==null){accepted=value.requestId();pending=null;status="INVALID_SESSION";snapshot=null;return true;}
        boolean changed=!Objects.equals(selection,value.selection());
        if(initialized&&(changed||pending!=null&&pending.operation()==ManagementRequest.Operation.SELECT&&"OK".equals(value.status())))clearDraft();
        initialized=true;selection=value.selection();revisions=value.revisions();snapshot=value;accepted=value.requestId();status=value.status();
        if(pending!=null&&pending.operation()==ManagementRequest.Operation.APPLY&&"OK".equals(status)&&draftVersion==submittedVersion){
            String kind=pending.command().has("kind")?pending.command().get("kind").getAsString():"";
            if(kind.equals("put_variable")&&variable!=null||kind.equals("put_rule")&&rule!=null){dirty=false;originalVariable=variable;originalRule=rule;draftBase=revisions;}
        }
        pending=null;return true;
    }
    /** Encode before changing pending state; oversize/invalid requests leave the editor retryable. */
    public ManagementRequest request(ManagementRequest.Operation operation,UUID target,int offset,String search,JsonObject command,long now){
        if(!initialized)throw new IllegalStateException("WAITING");
        if(status.equals("INVALID_SESSION"))throw new IllegalStateException("INVALID_SESSION");
        if(pending!=null)throw new IllegalStateException("WAITING_RESPONSE");
        boolean read=operation!=ManagementRequest.Operation.APPLY&&operation!=ManagementRequest.Operation.SELECT&&operation!=ManagementRequest.Operation.SFM_IMPORT;
        if(read&&!canRead(operation,offset,now))throw new IllegalStateException("REFRESH_COOLDOWN");
        var expected=revisions;
        if(operation==ManagementRequest.Operation.APPLY&&draftBase!=null&&command.has("kind")){
            expected=switch(command.get("kind").getAsString()){
                case "put_variable","remove_variable","put_rule","remove_rule" -> draftBase;
                default -> revisions;
            };
        }
        var result=new ManagementRequest(container,session,nextRequest,selection,operation,expected,offset,32,search,target,command);
        result.encode();nextRequest=Math.incrementExact(nextRequest);pending=result;sentAt=now;submittedVersion=draftVersion;pendingStatus=status;status="WAITING_RESPONSE";
        if(read)lastRead=now;
        if(operation==ManagementRequest.Operation.SELECT)snapshot=null;
        return result;
    }
    /** Silent rate limits/packet loss never auto retry mutations; timeout enables explicit refresh. */
    public boolean timeout(long now){
        if(pending==null||now-sentAt<10000)return false;
        pending=null;status="RESPONSE_TIMEOUT";return true;
    }
    public boolean canRead(long now){return canRead(null,0,now);}
    public boolean canRead(ManagementRequest.Operation operation,int offset,long now){
        // Bounded device pages can follow at 10/s within the server's shared 40/s budget.
        long delay = operation == ManagementRequest.Operation.WORKSPACE_PORTS || operation == ManagementRequest.Operation.CODE_EXPORT
            || operation == ManagementRequest.Operation.DEVICES && offset > 0 ? 100 : 1000;
        return initialized&&pending==null&&(lastRead==Long.MIN_VALUE||now-lastRead>=delay);
    }
    public boolean initialized(){return initialized;}
    public void openVariable(Program.Variable value){
        if(variable!=null&&variable.id().equals(value.id())&&dirty)return;
        variable=originalVariable=Objects.requireNonNull(value);rule=originalRule=null;dirty=false;draftBase=revisions;
    }
    public void changeVariable(Program.Variable value){
        if(variable==null||!variable.id().equals(value.id()))throw new IllegalArgumentException("ENTRY_ID");
        variable=value;dirty=true;
    }
    public void openRule(Program.Rule value){
        if(rule!=null&&rule.id().equals(value.id())&&dirty)return;
        rule=originalRule=Objects.requireNonNull(value);variable=originalVariable=null;dirty=false;draftBase=revisions;
    }
    public void changeRule(Program.Rule value){
        if(rule==null||!rule.id().equals(value.id()))throw new IllegalArgumentException("ENTRY_ID");rule=value;dirty=true;
    }
    public void markDirty(){dirty=true;draftVersion++;}
    public void cancelDraft(){variable=originalVariable;rule=originalRule;dirty=false;}
    public record DraftState(Program.Variable variable, Program.Variable originalVariable,
                             Program.Rule rule, Program.Rule originalRule, ManagementService.Revisions base,
                             long version, boolean dirty) {}

    public DraftState saveDraft() {
        return new DraftState(variable, originalVariable, rule, originalRule, draftBase, draftVersion, dirty);
    }

    public void restoreDraft(DraftState saved) {
        variable = saved.variable(); originalVariable = saved.originalVariable();
        rule = saved.rule(); originalRule = saved.originalRule();
        draftBase = saved.base(); draftVersion = saved.version(); dirty = saved.dirty();
    }

    public void clearDraft(){variable=originalVariable=null;rule=originalRule=null;dirty=false;draftBase=null;}
    public boolean staleDraft(){return draftBase!=null&&draftBase.program()!=revisions.program();}
    public Program.Variable variable(){return variable;}
    public Program.Rule rule(){return rule;}
    public UUID selection(){return selection;}
    public ManagementSnapshot snapshot(){return snapshot;}
    public ManagementService.Revisions revisions(){return revisions;}
    public boolean dirty(){return dirty;}
    public boolean waiting(){return pending!=null;}
    public String status(){return status;}
    public ManagementRequest pending(){return pending;}
    public String previousStatus(){return pendingStatus;}
}
