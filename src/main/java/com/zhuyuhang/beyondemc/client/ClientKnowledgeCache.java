package com.zhuyuhang.beyondemc.client;

import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.zhuyuhang.beyondemc.emc.EmcItemKey;
import com.zhuyuhang.beyondemc.exchange.KnowledgeSyncPacket.LearnedEntry;
import moze_intel.projecte.api.ItemInfo;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 当前网络的知识和服务端购买价。同步包在客户端主线程应用。 */
public final class ClientKnowledgeCache {
    // 键只在学习或全量同步时构造一次。搜索、滚动和余额变化可复用。
    public record Offer(ItemInfo info, ItemStackKey item, EmcItemKey materialized, long price) {}

    public static final class Entry {
        private final int netId;
        public final com.zhuyuhang.beyondemc.network.NetworkData settings = new com.zhuyuhang.beyondemc.network.NetworkData();
        public boolean manager;
        public final Map<ItemInfo,Long> catalogue = new LinkedHashMap<>();
        private final java.util.Set<ItemInfo> blocked = new java.util.HashSet<>();
        public boolean automated(ItemInfo info) { return !blocked.contains(info); }
        private final Map<ItemInfo, Long> prices = new LinkedHashMap<>();
        private final Map<ItemInfo, Long> learned = Collections.unmodifiableMap(prices);
        private final Map<ItemStackKey,Offer> byKey=new java.util.HashMap<>();
        private final Map<net.minecraft.world.item.Item,java.util.Set<ItemStackKey>> variants=new java.util.HashMap<>();
        public Offer offer(ItemStackKey key) {return byKey.get(key);}
        public java.util.Set<ItemStackKey> variants(net.minecraft.world.item.Item item) {
            return variants.getOrDefault(item,java.util.Set.of());
        }
        private final Map<ItemInfo, Offer> offers = new LinkedHashMap<>();

        private final java.util.Set<ItemInfo> added = new java.util.HashSet<>();
        boolean rebuild = true;

        Iterable<Offer> changes(boolean full, java.util.Set<ItemInfo> changed) {
            if (full || rebuild) {
                added.clear();
                rebuild = false;
                return offers.values();
            }
            added.addAll(changed);
            var rows = new java.util.ArrayList<Offer>();
            for (var id : added) {
                var row = offers.get(id);
                if (row != null) rows.add(row);
            }
            added.clear();
            return rows;
        }

        private Entry(int netId) {
            this.netId = netId;
        }

        private void put(LearnedEntry entry) {
            ItemInfo info = entry.info();
            if (entry.automated()) blocked.remove(info); else blocked.add(info);
            prices.put(info, entry.unitPrice());
            var stack = info.createStack();
            if (!stack.isEmpty()) {
                var offer=new Offer(info,new ItemStackKey(stack),new EmcItemKey(info),entry.unitPrice());
                offers.put(info,offer);
                byKey.put(offer.item(),offer);
                variants.computeIfAbsent(stack.getItem(),k->new java.util.LinkedHashSet<>()).add(offer.item());
            }
        }

        public int netId() { return netId; }
        public Map<ItemInfo, Long> learned() { return learned; }
        public ItemStackKey key(ItemInfo info) { var row = offers.get(info); return row == null ? null : row.item(); }
    }

    private static @Nullable Entry current;
    private static boolean dirty;
    private static boolean reset;

    static boolean consumeFullReset() {
        boolean full=reset;
        reset=false;
        return full;
    }

    private ClientKnowledgeCache() {}

    public static void accept(int netId, List<LearnedEntry> learned, boolean serverMaterialized) {
        // 保留协议中的物化开关。实际展示逐条判断，开启物化并不意味着覆盖全部知识。
        Entry next = new Entry(netId);
        for (LearnedEntry entry : learned) next.put(entry);
        current = next;
        reset = true;
        dirty = true;
    }

    public static void add(int netId, LearnedEntry entry) {
        if (current == null || current.netId() != netId) return;
        current.put(entry);
        current.added.add(entry.info());
        dirty = true;
    }

    public static @Nullable Entry get() {
        return current;
    }

    public static void clear() {
        current = null;
        reset = false;
        dirty = false;
    }

    public static Map<ItemInfo, Long> learnedOrEmpty() {
        return current == null ? Collections.emptyMap() : current.learned();
    }

    public static boolean consumeDirty() {
        boolean changed = dirty;
        dirty = false;
        return changed;
    }
}
