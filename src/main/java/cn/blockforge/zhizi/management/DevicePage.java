package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.membership.MembershipSnapshot;
import java.util.List;
import java.util.UUID;

public record DevicePage(UUID dispatcherId, long configRevision, long programRevision,
                         long membershipRevision, int offset, int total,
                         List<MembershipSnapshot.Endpoint> rows) {
    public DevicePage { rows = List.copyOf(rows); }
}
