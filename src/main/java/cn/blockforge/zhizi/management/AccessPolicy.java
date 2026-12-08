package cn.blockforge.zhizi.management;

import java.util.UUID;

/** C6 resolves actor on the server. Panel+dispatcher and endpoint owner checks are cumulative. */
public interface AccessPolicy {
    boolean allowed(UUID actor, UUID deviceInstance, Permission permission);
    enum Permission { VIEW, EDIT, OWNER }
    // EDIT includes VIEW; ACL edits require OWNER. No implicit operator/all-Grid bypass.
}
