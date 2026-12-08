package cn.blockforge.zhizi.computer.hardware;

import java.util.*;

/** Pure hardware arithmetic used by physical slots and tests. */
public final class ComputerHardwareRules {
    private ComputerHardwareRules() {}
    public static final List<String> SLOTS = List.of("CPU", "DISK", "DISK", "RAM", "RAM", "GPU", "SOUND_CARD", "FAN", "FAN");
    public record Module(String kind, int compute, int capacity, int memory, Set<String> features) {
        public Module { features = Set.copyOf(features); if (compute < 0 || capacity < 0 || memory < 0) throw new IllegalArgumentException(); }
    }
    public record Totals(int compute, int memory, Set<String> features) {}
    public static boolean fits(int slot, String kind) { return slot >= 0 && slot < SLOTS.size() && SLOTS.get(slot).equals(kind); }
    public static Totals totals(Map<Integer, Module> modules) {
        int cpu = 0, ram = 0; var features = new HashSet<String>();
        for (var entry : modules.entrySet()) {
            var m = entry.getValue(); if (!fits(entry.getKey(), m.kind())) throw new IllegalArgumentException("slot kind");
            // GPU/fan cannot smuggle compute or RU through a malformed definition.
            if (m.kind().equals("CPU")) cpu = Math.addExact(cpu, m.compute());
            if (m.kind().equals("RAM")) ram = Math.addExact(ram, m.memory());
            if (!m.kind().equals("FAN") && !m.kind().equals("GPU")) features.addAll(m.features());
        }
        return new Totals(cpu, ram, Set.copyOf(features));
    }
}
