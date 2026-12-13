package cn.blockforge.zhizi.logic;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.ResourceLocation;

public record ResourceFilter(List<Group> groups, List<String> legacyIds) {
    public static final int MAX_GROUPS = 5;
    public ResourceFilter(List<Group> groups) { this(groups, List.of()); }
    public record Group(ResourceMark mark, String selector, String excludedTag, Long maximum) {
        public Group(ResourceMark mark, String selector, String excludedTag) {
            this(mark, selector, excludedTag, null);
        }

        public Group {
            if (!selector.isEmpty()) validate(selector.startsWith("#") ? selector.substring(1) : selector);
            if (!excludedTag.isEmpty()) validate(excludedTag);
            if (maximum != null && (maximum <= 0 || mark == null && selector.isEmpty()))
                throw new IllegalArgumentException("RESOURCE_FILTER");
        }

        public boolean empty() { return mark == null && selector.isEmpty() && excludedTag.isEmpty(); }

        private static void validate(String id) {
            if (id.isEmpty() || id.length() > 128 || ResourceLocation.tryParse(id) == null)
                throw new IllegalArgumentException("RESOURCE_FILTER");
        }
    }

    public static final ResourceFilter EMPTY = new ResourceFilter(List.of());

    public ResourceFilter {
        var rows = new ArrayList<>(groups);
        if (rows.size() > MAX_GROUPS) throw new IllegalArgumentException("RESOURCE_FILTER");
        while (!rows.isEmpty() && rows.getLast().empty()) rows.removeLast();
        groups = List.copyOf(rows);
        legacyIds = List.copyOf(legacyIds);
        if (legacyIds.size() > 3) throw new IllegalArgumentException("RESOURCE_FILTER");
        legacyIds.forEach(Group::validate);
    }

    public ResourceFilter(List<ResourceMark> marks, List<String> tags, List<String> ids) {
        this(legacyGroups(marks, tags, ids), ids.subList(Math.min(ids.size(), Math.max(0, 3 - tags.size())), ids.size()));
    }

    private static List<Group> legacyGroups(List<ResourceMark> marks, List<String> tags, List<String> ids) {
        var rows = new ArrayList<Group>();
        var selectors = new ArrayList<String>();
        tags.forEach(tag -> selectors.add("#" + tag));
        if (tags.size() > 3 || ids.size() > 3) throw new IllegalArgumentException("RESOURCE_FILTER");
        selectors.addAll(ids.stream().limit(3 - tags.size()).toList());
        for (int i = 0; i < Math.max(marks.size(), selectors.size()); i++)
            rows.add(new Group(i < marks.size() ? marks.get(i) : null, i < selectors.size() ? selectors.get(i) : "", ""));
        return rows;
    }

    public List<ResourceMark> marks() {
        return groups.stream().map(Group::mark).filter(java.util.Objects::nonNull).toList();
    }

    public List<String> tags() {
        return groups.stream().map(Group::selector).filter(s -> s.startsWith("#")).map(s -> s.substring(1)).toList();
    }

    public List<String> ids() {
        return java.util.stream.Stream.concat(groups.stream().map(Group::selector)
            .filter(s -> !s.isEmpty() && !s.startsWith("#")), legacyIds.stream()).toList();
    }

    public List<String> excludedTags() {
        return groups.stream().map(Group::excludedTag).filter(s -> !s.isEmpty()).toList();
    }

    public boolean empty() { return groups.isEmpty() && legacyIds.isEmpty(); }
    public boolean limited() { return groups.stream().anyMatch(group -> group.maximum() != null); }

    public boolean supports(ValueType type) {
        if (type == ValueType.SOURCE_AMOUNT || type == ValueType.MANA_AMOUNT) return empty();
        return marks().stream().allMatch(mark -> mark.supports(type));
    }

    public ResourceFilter withMark(ResourceMark mark) {
        var rows = new ArrayList<>(groups);
        if (limited()) {
            if (rows.stream().anyMatch(row -> mark.equals(row.mark()))) return this;
            for (int index = 0; index < rows.size(); index++) {
                var row = rows.get(index);
                if (!row.empty()) continue;
                rows.set(index, new Group(mark, "", ""));
                return new ResourceFilter(rows, legacyIds);
            }
            rows.add(new Group(mark, "", ""));
            return new ResourceFilter(rows, legacyIds);
        }
        var keys = new ArrayList<>(marks());
        keys.addFirst(mark);
        if (keys.size() > MAX_GROUPS) throw new IllegalArgumentException("RESOURCE_FILTER");
        while (rows.size() < keys.size()) rows.add(new Group(null, "", ""));
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            rows.set(i, new Group(i < keys.size() ? keys.get(i) : null, row.selector(), row.excludedTag(), row.maximum()));
        }
        return new ResourceFilter(rows, legacyIds);
    }

    public static ResourceFilter of(ResourceMark mark) {
        return mark == null ? EMPTY : new ResourceFilter(List.of(new Group(mark, "", "")));
    }
}
