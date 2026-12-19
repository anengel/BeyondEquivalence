package com.zhuyuhang.beyondemc.network;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.zhuyuhang.beyondemc.emc.NetEmcAccessor;
import com.zhuyuhang.beyondemc.materialize.ItemMaterializer;
import moze_intel.projecte.api.ItemInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import java.util.*;

/** 一个网络的管理设置和最近的收支。数值 0 为自动，-1 为仅存实物，正数为保留量。 */
public final class NetworkData {
    public static final String KEY = "beyondemc:settings";
    private static final Map<DimensionsNet,NetworkData> DATA = new WeakHashMap<>();
    public static synchronized NetworkData of(DimensionsNet net) {
        return DATA.computeIfAbsent(Objects.requireNonNull(net), k -> new NetworkData());
    }
    public static synchronized void reset() { DATA.clear(); }
    public static String id(ItemInfo item) {
        return BuiltInRegistries.ITEM.getKey(item.getItem().value()).toString();
    }
    private final Set<String> pins = new LinkedHashSet<>();
    private final Map<String,Long> rules = new HashMap<>();
    private final EnumSet<Device> blocked=EnumSet.noneOf(Device.class);
    private final EnumSet<Device> display=EnumSet.noneOf(Device.class);
    private long revision;
    public long revision() { return revision; }
    public boolean allows(Device device) { return !blocked.contains(device); }
    public boolean displays(Device device) { return display.contains(device); }
    public Set<String> priorities() { return Collections.unmodifiableSet(pins); }

    // 仅在服务端通过权限验证后或客户端收到权威差量后调用。
    public boolean update(int action,String id,long amount) {
        if (action==PanelAction.RESERVE && amount>=0 && amount!=reserve) setReserve(amount);
        else if (action==PanelAction.KEEP && amount>=-1 && keep(id)!=amount) setKeep(id,amount);
        else if (action==PanelAction.PIN && pinned(id)!=(amount!=0)) pin(id,amount!=0);
        else if (action==PanelAction.PERMISSION || action==PanelAction.DISPLAY) {
            Device device;
            try { device=Device.valueOf(id); } catch (IllegalArgumentException bad) { return false; }
            if (action==PanelAction.DISPLAY && device!=Device.AE2 && device!=Device.RS) return false;
            var set=action==PanelAction.DISPLAY?display:blocked;
            boolean add=action==PanelAction.DISPLAY?amount!=0:amount==0;
            if (!(add?set.add(device):set.remove(device))) return false;
        } else return false;
        revision++;
        return true;
    }
    private long reserve;
    private record Group(long window, String source, String item, boolean income) {}
    public record Line(long time, String source, String item, long delta) {}
    private final LinkedHashMap<Group,Line> history = new LinkedHashMap<>();
    public Collection<Line> lines() { return Collections.unmodifiableCollection(history.reversed().values()); }
    public long reserve() { return reserve; }
    public long keep(String id) { return rules.getOrDefault(id,0L); }
    public boolean pinned(String id) { return pins.contains(id); }
    public void setReserve(long amount) { reserve = Math.max(0,amount); }
    public void setKeep(String item,long amount) {
        if (amount == 0) rules.remove(item); else rules.put(item,Math.max(-1,amount));
    }
    public void pin(String item,boolean value) {
        if (value) pins.add(item); else pins.remove(item);
    }

    public void changed(DimensionsNet net) {
        net.setDirty();
        ItemMaterializer.invalidate(net);
        ItemMaterializer.scheduleRefresh(net);
        com.zhuyuhang.beyondemc.exchange.KnowledgeSyncNotifier.resync(net);
    }

    public void record(DimensionsNet net, String source, String item, long delta) {
        if (delta == 0) return;
        append(new Line(System.currentTimeMillis(), source, item, delta));
        net.setDirty();
    }
    private void append(Line line) {
        if (line.delta == Long.MIN_VALUE || line.delta == 0) return;
        Group key = new Group(line.time / 10000, line.source, line.item, line.delta > 0);
        Line old = history.remove(key);
        long amount = NetEmcAccessor.saturatingAdd(old == null ? 0 : Math.abs(old.delta), Math.abs(line.delta));
        history.put(key, new Line(line.time,line.source,line.item,key.income ? amount : -amount));
        if (history.size() > 200) history.pollFirstEntry();
    }
    public CompoundTag save(boolean ledger) {
        var tag = new CompoundTag();
        tag.putLong("reserve",reserve);
        for(var d:Device.values()) {
            if(blocked.contains(d)) tag.putBoolean("deny_"+d.name(),true);
            if(display.contains(d)) tag.putBoolean("show_"+d.name(),true);
        }
        var list = new ListTag();
        for (String id : pins) list.add(StringTag.valueOf(id));
        tag.put("pins",list);
        var modes = new CompoundTag();
        rules.forEach(modes::putLong);
        tag.put("rules",modes);
        if (ledger) {
            var log = new ListTag();
            for (var line : history.values()) {
                var row = new CompoundTag();
                row.putLong("time",line.time);
                row.putString("source",line.source);
                row.putString("item",line.item);
                row.putLong("delta",line.delta);
                log.add(row);
            }
            tag.put("log",log);
        }
        return tag;
    }
    public void read(CompoundTag tag) {
        revision++;
        blocked.clear();
        display.clear();
        for(var d:Device.values()) {
            if(tag.getBoolean("deny_"+d.name())) blocked.add(d);
            if(tag.getBoolean("show_"+d.name())) display.add(d);
        }
        setReserve(tag.getLong("reserve"));
        pins.clear();
        rules.clear();
        for (var id : tag.getList("pins",Tag.TAG_STRING)) pins.add(id.getAsString());
        var modes = tag.getCompound("rules");
        for (String id : modes.getAllKeys()) setKeep(id,modes.getLong(id));
        if (tag.contains("log")) {
            history.clear();
            for (var entry : tag.getList("log",Tag.TAG_COMPOUND)) {
                var row = (CompoundTag)entry;
                append(new Line(row.getLong("time"),row.getString("source"),row.getString("item"),row.getLong("delta")));
            }
        }
    }
    public void merge(NetworkData other) {
        if (other == this) return;
        blocked.addAll(other.blocked);
        pins.addAll(other.pins);
        other.rules.forEach(rules::putIfAbsent);
        reserve = NetEmcAccessor.saturatingAdd(reserve,other.reserve);
        var all = new ArrayList<>(history.values());
        all.addAll(other.history.values());
        all.sort(Comparator.comparingLong(Line::time));
        history.clear();
        all.forEach(this::append);
    }
}
