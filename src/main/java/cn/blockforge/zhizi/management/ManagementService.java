package cn.blockforge.zhizi.management;

import java.util.UUID;

/** Server authority shared by dispatcher and panel; all requests revalidate the session. */
public interface ManagementService {
    ManagementSession open(UUID actor, int containerId, ManagementSession.Anchor anchor);
    EditResult select(ManagementSession session, UUID dispatcherId);
    DevicePage list(ManagementSession session, int offset, int limit, String search);
    EditResult apply(ManagementSession session, Revisions expectedRevision, EditCommand command);
    record Revisions(long program, long membership, long config) {}
    // Distance <=8 from anchor. Remote sessions require panel Grid == dispatcher PRIMARY Grid;
    // delegated endpoint SECONDARY Grid membership is independent of that menu relationship.
    // WorldManagementService implements actual menu/player/anchor revalidation and sanitized replies.
}
