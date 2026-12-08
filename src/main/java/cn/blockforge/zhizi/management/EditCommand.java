package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.logic.Program;
import cn.blockforge.zhizi.logic.DispatchWorkspace;
import java.util.UUID;

/** Bounded atomic edits; no whole-program upload command. C6 validates the whole candidate. */
public sealed interface EditCommand permits EditCommand.PutVariable, EditCommand.RemoveVariable,
    EditCommand.PutRule, EditCommand.RemoveRule, EditCommand.SetProgramEnabled, EditCommand.Bind,
    EditCommand.SelectTarget, EditCommand.Release, EditCommand.Rename, EditCommand.Transfer, EditCommand.GrantAccess, EditCommand.RevokeAccess,
    EditCommand.ClaimRecovery, EditCommand.DeliverRecovered, EditCommand.SetWorkspaceChannel,
    EditCommand.SetWorkspacePort, EditCommand.SetDeviceDirections, EditCommand.FillWorkspacePorts, EditCommand.CopyWorkspaceChannel, EditCommand.SetWorkspaceLogic, EditCommand.DeleteWorkspaceChannel, EditCommand.EditSfmLabel, EditCommand.SetSfmIcon, EditCommand.ClearSfmData, EditCommand.OpenBreakUpgrades {
    record PutVariable(Program.Variable variable, DispatchWorkspace.Placement placement) implements EditCommand {
        public PutVariable(Program.Variable variable) { this(variable, null); }
    }
    record RemoveVariable(UUID variableId) implements EditCommand {}
    record PutRule(Program.Rule rule, DispatchWorkspace.Placement placement) implements EditCommand {
        public PutRule(Program.Rule rule) { this(rule, null); }
    }
    record RemoveRule(UUID ruleId) implements EditCommand {}
    record SetProgramEnabled(boolean enabled) implements EditCommand {}
    record SetWorkspaceChannel(int channel, String name, boolean enabled, DispatchWorkspace.ChannelKind kind, int interval, long unit) implements EditCommand {
        public SetWorkspaceChannel(int channel, String name, boolean enabled, DispatchWorkspace.ChannelKind kind, int interval) {
            this(channel, name, enabled, kind, interval, 0);
        }
        public SetWorkspaceChannel(int channel, String name, boolean enabled, DispatchWorkspace.ChannelKind kind) {
            this(channel, name, enabled, kind, 0);
        }
        public SetWorkspaceChannel(int channel, String name, boolean enabled) { this(channel,name,enabled,null); }
    }
    record FillWorkspacePorts(int channel, DispatchWorkspace.IoMode mode, long unit,
                              java.util.List<DispatchWorkspace.Placement> authorizedCells) implements EditCommand {
        public FillWorkspacePorts {
            authorizedCells = java.util.List.copyOf(authorizedCells);
            if (channel < 1 || channel > DispatchWorkspace.CHANNEL_COUNT || mode == null
                || mode == DispatchWorkspace.IoMode.OFF || unit < 1) throw new IllegalArgumentException("WORKSPACE_PORT");
        }
    }
    record OpenBreakUpgrades(DispatchWorkspace.Placement cell) implements EditCommand {}
    record ClearSfmData() implements EditCommand {}
    record SetSfmIcon(UUID endpointId, String label) implements EditCommand {}
    record EditSfmLabel(UUID endpointId, String label, boolean remove) implements EditCommand {}
    record DeleteWorkspaceChannel(int channel) implements EditCommand {}
    record CopyWorkspaceChannel(int source, int destination) implements EditCommand {}
    record SetWorkspaceLogic(DispatchWorkspace.Placement cell, cn.blockforge.zhizi.logic.LogicChannel.Setting setting) implements EditCommand {}
    record SetWorkspacePort(DispatchWorkspace.Placement cell, DispatchWorkspace.Port port) implements EditCommand {}
    record SetDeviceDirections(UUID endpointId, String defaultFace, java.util.Set<String> addedFaces) implements EditCommand {
        public SetDeviceDirections { addedFaces = java.util.Set.copyOf(addedFaces); }
    }
    record SelectTarget(UUID endpointId, net.minecraft.core.Direction machineFace) implements EditCommand {}
    record Bind(UUID endpointId) implements EditCommand {}
    record Release(UUID endpointId) implements EditCommand {}
    record Rename(UUID deviceId, String name) implements EditCommand {}
    record Transfer(UUID endpointId, UUID nextDispatcherId, long expectedNextMembership) implements EditCommand {}
    record GrantAccess(UUID deviceId, UUID targetPlayerId, AccessPolicy.Permission permission) implements EditCommand {}
    record RevokeAccess(UUID deviceId, UUID targetPlayerId) implements EditCommand {}
    record ClaimRecovery(UUID recordId, UUID nonce) implements EditCommand {}
    record DeliverRecovered(UUID operation, UUID action, long expectedPending, cn.blockforge.zhizi.access.EndpointRef target) implements EditCommand {}
}
