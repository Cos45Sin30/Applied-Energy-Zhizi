package cn.blockforge.zhizi.management;

import cn.blockforge.zhizi.search.PinyinSearch;
import java.util.*;

/** Filters authority before search or paging, so denied devices cannot affect disclosed totals. */
public final class ManagementDiscovery {
    private ManagementDiscovery(){}
    public record Candidate(UUID deviceId,UUID instanceId,String name){}
    public static List<Candidate> page(UUID actor,AccessPolicy acl,List<Candidate> candidates,int offset,int limit,String search){
        if(offset<0 || limit<1 || limit>32 || search==null || search.length()>128)throw new IllegalArgumentException("INVALID_PAGE");
        var query = PinyinSearch.query(search);
        return candidates.stream().filter(c->acl.allowed(actor,c.instanceId(),AccessPolicy.Permission.VIEW))
            .filter(c -> query.matches(c.name())).skip(offset).limit(limit).toList();
    }
}
