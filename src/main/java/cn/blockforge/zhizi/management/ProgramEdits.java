package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.logic.*;
import java.util.*;

/** Complete immutable candidate construction; the sole repository validates/CAS/publishes once. */
public final class ProgramEdits {
    private ProgramEdits(){}
    public static boolean apply(ProgramRepository repository,UUID actor,long expected,EditCommand command){
        return apply(repository,actor,expected,command,p->true);
    }
    public static boolean apply(ProgramRepository repository,UUID actor,long expected,EditCommand command,java.util.function.Predicate<Program> candidateAuthority){
        if(command==null || expected!=repository.revision())return false;
        Program current=repository.compiled().map(ProgramValidator.CompiledPlan::source).orElse(null);
        if(current==null){
            if(repository.raw().length!=0)return false;
            current=new Program(1,UUID.randomUUID(),expected,false,List.of(),List.of());
        }
        var variables=new ArrayList<>(current.variables());var rules=new ArrayList<>(current.rules());boolean enabled=current.enabled();
        var workspace = current.workspace();
        if(command instanceof EditCommand.PutVariable put){
            if(put.variable()==null)return false;
            if (occupied(workspace, put.placement(), put.variable().id(), variables.stream().map(Program.Variable::id).toList())) return false;
            variables.removeIf(v->v.id().equals(put.variable().id()));variables.add(put.variable());
            workspace = workspace.place(put.variable().id(), put.placement());
        }else if(command instanceof EditCommand.RemoveVariable remove){
            if(!variables.removeIf(v->v.id().equals(remove.variableId())))return false;
            workspace = workspace.remove(remove.variableId());
        }else if(command instanceof EditCommand.PutRule put){
            if(put.rule()==null)return false;
            if (occupied(workspace, put.placement(), put.rule().id(), rules.stream().map(Program.Rule::id).toList())) return false;
            rules.removeIf(r->r.id().equals(put.rule().id()));rules.add(put.rule());
            workspace = workspace.place(put.rule().id(), put.placement());
        }else if(command instanceof EditCommand.RemoveRule remove){
            if(!rules.removeIf(r->r.id().equals(remove.ruleId())))return false;
            workspace = workspace.remove(remove.ruleId());
        }else if(command instanceof EditCommand.SetWorkspaceChannel set){
            var kind = set.kind() == null ? workspace.channel(set.channel()).kind() : set.kind();
            workspace = workspace.setChannel(set.channel(), new DispatchWorkspace.Channel(set.name(), set.enabled(), kind,
                kind == workspace.channel(set.channel()).kind() && workspace.channel(set.channel()).orderedOutputs(),
                set.interval() == 0 ? workspace.channel(set.channel()).interval() : set.interval(),
                set.unit() != 0 ? set.unit() : kind == workspace.channel(set.channel()).kind()
                    ? workspace.channel(set.channel()).unit() : 1));
            if (set.interval() != 0) {
                for (var entry : workspace.ports().entrySet()) {
                    var link = entry.getValue().route();
                    if (entry.getKey().channel() == set.channel() && link != null)
                        workspace = workspace.setPort(entry.getKey(), entry.getValue().withRoute(
                            new DispatchWorkspace.RouteLink(link.block(), link.label(), set.interval(), link.outputLine(),
                                link.sharedInput(), link.additionalBlocks())));
                }
            }
        }else if (command instanceof EditCommand.FillWorkspacePorts fill) {
            var kind = workspace.channel(fill.channel()).kind();
            if (kind == null || !DispatchWorkspace.units(kind).contains(fill.unit())) return false;
            var port = new DispatchWorkspace.Port(fill.mode(), null, fill.unit(), 0, 0, fill.unit());
            for (var cell : fill.authorizedCells()) {
                if (workspace.ports().size() >= 128) break;
                if (cell.channel() == fill.channel() && workspace.port(cell) == null) {
                    var value = DispatchWorkspace.MAIN_NETWORK.equals(cell.face()) && fill.mode() == DispatchWorkspace.IoMode.EXTRACT
                        ? new DispatchWorkspace.Port(fill.mode(), null, Long.MAX_VALUE, 0, 0, fill.unit()) : port;
                    workspace = workspace.setPort(cell, value);
                }
            }
        }else if (command instanceof EditCommand.DeleteWorkspaceChannel delete) {
            workspace = workspace.deleteChannel(delete.channel());
        }else if (command instanceof EditCommand.CopyWorkspaceChannel copy) {
            workspace = workspace.copyChannel(copy.source(), copy.destination());
        }else if (command instanceof EditCommand.SetWorkspaceLogic change) {
            workspace = workspace.setLogic(change.cell(), change.setting());
        }else if(command instanceof EditCommand.SetWorkspacePort set){
            workspace = workspace.setPort(set.cell(), set.port());
        }else if(command instanceof EditCommand.SetDeviceDirections set){
            workspace = workspace.setDirections(set.endpointId(), new DispatchWorkspace.DeviceDirections(set.defaultFace(),set.addedFaces()));
        }else if(command instanceof EditCommand.SetProgramEnabled set)enabled=set.enabled();
        else return false;
        Program candidate=new Program(current.schemaVersion(),current.programId(),expected,enabled,variables,rules,workspace);
        return candidateAuthority.test(candidate) && repository.publish(actor,expected,candidate);
    }

    private static boolean occupied(DispatchWorkspace workspace, DispatchWorkspace.Placement cell, UUID id, List<UUID> entries) {
        return cell != null && entries.stream().anyMatch(other -> !other.equals(id) && cell.equals(workspace.placements().get(other)));
    }
}
