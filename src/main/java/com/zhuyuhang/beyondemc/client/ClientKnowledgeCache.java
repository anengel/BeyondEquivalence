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
    record Offer(ItemStackKey item, EmcItemKey materialized, long price) {}

    public static final class Entry {
        private final int netId;
        private final Map<ItemInfo, Long> prices = new LinkedHashMap<>();
        private final Map<ItemInfo, Long> learned = Collections.unmodifiableMap(prices);
        private final Map<ItemInfo, Offer> offers = new LinkedHashMap<>();

        private Entry(int netId) {
            this.netId = netId;
        }

        private void put(LearnedEntry entry) {
            ItemInfo info = entry.info();
            prices.put(info, entry.unitPrice());
            var stack = info.createStack();
            if (!stack.isEmpty()) {
                offers.put(info, new Offer(new ItemStackKey(stack), new EmcItemKey(info), entry.unitPrice()));
            }
        }

        public int netId() { return netId; }
        public Map<ItemInfo, Long> learned() { return learned; }
        Iterable<Offer> offers() { return offers.values(); }
    }

    private static @Nullable Entry current;
    private static boolean dirty;

    private ClientKnowledgeCache() {}

    public static void accept(int netId, List<LearnedEntry> learned, boolean serverMaterialized) {
        // 保留协议中的物化开关。实际展示逐条判断，开启物化并不意味着覆盖全部知识。
        Entry next = new Entry(netId);
        for (LearnedEntry entry : learned) next.put(entry);
        current = next;
        dirty = true;
    }

    public static void add(int netId, LearnedEntry entry) {
        if (current == null || current.netId() != netId) return;
        current.put(entry);
        dirty = true;
    }

    public static @Nullable Entry get() {
        return current;
    }

    public static void clear() {
        current = null;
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
