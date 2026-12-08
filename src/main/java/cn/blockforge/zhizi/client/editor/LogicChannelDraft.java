package cn.blockforge.zhizi.client.editor;

import cn.blockforge.zhizi.logic.DispatchWorkspace;
import cn.blockforge.zhizi.logic.LogicChannel;
import cn.blockforge.zhizi.logic.ResourceMark;
import cn.blockforge.zhizi.logic.ValueType;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class LogicChannelDraft {
    public final LogicChannel.Mode mode;
    public LogicChannel.Test test;
    public ValueType resource = ValueType.ITEM_AMOUNT;
    public final ResourceMark[] marks = new ResourceMark[3];
    public final UUID[] markIds = {UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()};
    public final String[] tags = {"", "", ""};
    public LogicChannel.Comparison comparison = LogicChannel.Comparison.GT;
    public String threshold = "0", redstone = "", ticks = "0";
    public boolean logic;
    public DispatchWorkspace.Placement other;
    public LogicChannel.Output output = LogicChannel.Output.REDSTONE;
    public int targetChannel;
    public LogicChannel.Action action = LogicChannel.Action.REDSTONE;
    public DispatchWorkspace.Placement supply;
    public boolean stopWhenOccupied = true;
    public long unit = 1;
    public String amount = "1";
    public boolean redstoneClock;
    public String interval = "0";

    public LogicChannelDraft(LogicChannel.Mode mode) {
        this.mode = mode;
        this.test = switch (mode) {
            case RESOURCE -> LogicChannel.Test.AMOUNT;
            case DEVICE -> LogicChannel.Test.FE;
            case STATE -> LogicChannel.Test.DESTROYED;
            case ENVIRONMENT -> LogicChannel.Test.TIME;
            case SAMPLE -> LogicChannel.Test.FE;
            case TRIGGER, SUPPLY -> null;
        };
        if (mode == LogicChannel.Mode.STATE) {
            ticks = "1";
            comparison = LogicChannel.Comparison.EQ;
            threshold = "1";
        }
    }

    public LogicChannelDraft(LogicChannel.Setting setting) {
        this(setting.mode());
        if (setting instanceof LogicChannel.Detector detector) {
            test = detector.test();
            resource = detector.resource();
            for (int i = 0; i < detector.marks().size(); i++) marks[i] = detector.marks().get(i);
            for (int i = 0; i < detector.tags().size(); i++) tags[i] = detector.tags().get(i);
            comparison = detector.comparison();
            threshold = Long.toString(detector.threshold());
            redstone = detector.signal() == null ? "" : detector.signal().toString();
            logic = detector.logic();
            ticks = Integer.toString(detector.ticks());
            other = detector.other();
        } else if (setting instanceof LogicChannel.Trigger trigger) {
            output = trigger.output();
            redstoneClock = trigger.redstoneClock();
            other = trigger.source();
            targetChannel = trigger.resourceChannel();
            action = trigger.action();
            supply = trigger.supply();
            stopWhenOccupied = trigger.stopWhenOccupied();
            unit = trigger.unit();
            if (targetChannel > 0 || action.batch()) setNativeAmount(action.batch() ? trigger.batchSize() : trigger.amount());
            interval = trigger.interval() == -1 ? "" : Integer.toString(trigger.interval());
        } else if (setting instanceof LogicChannel.Supply stored) {
            if (!stored.items().marks().isEmpty()) marks[0] = stored.items().marks().getFirst();
            if (!stored.fluids().marks().isEmpty()) marks[1] = stored.fluids().marks().getFirst();
            if (!stored.items().tags().isEmpty()) tags[0] = stored.items().tags().getFirst();
            if (!stored.fluids().tags().isEmpty()) tags[1] = stored.fluids().tags().getFirst();
        }
    }

    public void changeUnit(long next) {
        try {
            long nativeAmount = new java.math.BigDecimal(amount).multiply(java.math.BigDecimal.valueOf(unit)).longValueExact();
            unit = next;
            setNativeAmount(nativeAmount);
        } catch (ArithmeticException | NumberFormatException invalid) {
            unit = next;
        }
    }

    private void setNativeAmount(long nativeAmount) {
        amount = java.math.BigDecimal.valueOf(nativeAmount).divide(java.math.BigDecimal.valueOf(unit)).stripTrailingZeros().toPlainString();
    }

    private cn.blockforge.zhizi.logic.ResourceFilter supplyFilter(int index) {
        String tag = tags[index].strip();
        if (tag.startsWith("#")) tag = tag.substring(1);
        return new cn.blockforge.zhizi.logic.ResourceFilter(marks[index] == null ? List.of() : List.of(marks[index]),
            tag.isEmpty() ? List.of() : List.of(tag), List.of());
    }

    public LogicChannel.Setting build() {
        try {
            if (mode == LogicChannel.Mode.TRIGGER) {
                long quantity = targetChannel > 0 || action.batch()
                    ? new java.math.BigDecimal(amount).multiply(java.math.BigDecimal.valueOf(unit)).longValueExact() : 0;
                return new LogicChannel.Trigger(other, output, targetChannel, targetChannel == 0 ? 0 : quantity,
                    targetChannel > 0 || action.batch() ? unit : 1, action, supply, stopWhenOccupied,
                    action.worldAction() && !interval.isBlank() ? Integer.parseInt(interval) : -1,
                    action.batch() ? quantity : 1, action.worldAction() && output == LogicChannel.Output.REDSTONE && redstoneClock);
            }
            boolean resources = mode == LogicChannel.Mode.RESOURCE || mode == LogicChannel.Mode.SAMPLE && test == LogicChannel.Test.AMOUNT
                || mode == LogicChannel.Mode.SUPPLY;
            List<String> selectedTags = resources
                ? Arrays.stream(tags).map(String::strip).filter(tag -> !tag.isEmpty()).map(tag -> tag.startsWith("#") ? tag.substring(1) : tag).toList()
                : List.of();
            if (mode == LogicChannel.Mode.SUPPLY) return new LogicChannel.Supply(supplyFilter(0), supplyFilter(1));
            if (mode == LogicChannel.Mode.SAMPLE) return new LogicChannel.Detector(mode, test, resources ? resource : null,
                resources ? Arrays.stream(marks).filter(Objects::nonNull).toList() : List.of(), selectedTags,
                LogicChannel.Comparison.EQ, 0, null, null, false, 0);
            return new LogicChannel.Detector(mode, test, resources ? resource : null,
                resources ? Arrays.stream(marks).filter(Objects::nonNull).toList() : List.of(), selectedTags,
                comparison, Long.parseLong(threshold), other, redstone.isBlank() ? null : Integer.valueOf(redstone),
                logic, Integer.parseInt(ticks));
        } catch (ArithmeticException | NumberFormatException invalid) {
            throw new IllegalArgumentException("INVALID_NUMBER", invalid);
        }
    }
}
