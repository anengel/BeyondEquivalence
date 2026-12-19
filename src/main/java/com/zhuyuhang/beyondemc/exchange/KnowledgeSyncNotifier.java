package com.zhuyuhang.beyondemc.exchange;

import com.wintercogs.beyonddimensions.api.dimensionnet.*;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.config.BeyondEmcConfig;
import com.zhuyuhang.beyondemc.core.EmcAvailability;
import com.zhuyuhang.beyondemc.emc.EmcDepositHandler;
import com.zhuyuhang.beyondemc.knowledge.NetKnowledgeStore;
import com.zhuyuhang.beyondemc.network.PanelPacket;
import moze_intel.projecte.api.ItemInfo;
import moze_intel.projecte.api.proxy.IEMCProxy;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.*;

public final class KnowledgeSyncNotifier {
    private static final int BATCH = 256;
    public static void batches(List<KnowledgeSyncPacket.LearnedEntry> rows, boolean full,
            java.util.function.BiConsumer<Boolean,List<KnowledgeSyncPacket.LearnedEntry>> receiver) {
        for (int i=0;i<rows.size() || (i==0 && full);i+=BATCH) {
            receiver.accept(i==0 && full,List.copyOf(rows.subList(i,Math.min(rows.size(),i+BATCH))));
        }
    }
    private static final Map<DimensionsNet,Set<ItemInfo>> additions = new IdentityHashMap<>();
    private static final Set<DimensionsNet> reset = Collections.newSetFromMap(new IdentityHashMap<>());
    private static volatile boolean remapped;
    private KnowledgeSyncNotifier() {}

    public static void notifyLearned(DimensionsNet net,ItemInfo info) {
        if (net != null && !reset.contains(net)) additions.computeIfAbsent(net,k -> new LinkedHashSet<>()).add(info);
    }
    public static void resync(DimensionsNet net) {
        reset.add(net);
        additions.remove(net);
    }
    public static void notifyCleared(DimensionsNet net) { resync(net); }
    public static void remapped() { remapped = true; }
    public static void clear() {
        remapped = false;
        additions.clear();
        reset.clear();
        PanelPacket.invalidate();
    }

    public static DimensionsNet viewing(ServerPlayer player) {
        if (player.containerMenu instanceof DimensionsNetMenu menu && menu.storage instanceof UnifiedStorage storage)
            return storage.getNet();
        return null;
    }

    public static void flush(MinecraftServer server) {
        boolean all = remapped;
        remapped = false;
        if (all) PanelPacket.invalidate();
        if (!all && reset.isEmpty() && additions.isEmpty()) return;
        var viewers = new IdentityHashMap<DimensionsNet,List<ServerPlayer>>();
        for (var player : server.getPlayerList().getPlayers()) {
            var net = viewing(player);
            if (net!=null && (all || reset.contains(net) || additions.containsKey(net)))
                viewers.computeIfAbsent(net,k -> new ArrayList<>()).add(player);
        }
        viewers.forEach((net,players) -> send(players,net,all || reset.contains(net)));
        reset.clear();
        additions.clear();
    }

    public static void open(ServerPlayer player, DimensionsNet net) { send(List.of(player),net,true); }

    private static void send(List<ServerPlayer> players, DimensionsNet net, boolean full) {
        var items = full ? NetKnowledgeStore.snapshot(net) : additions.get(net);
        boolean allow = BeyondEmcConfig.allowInterfaceWithdraw() && EmcAvailability.isReady();
        var rows = new ArrayList<KnowledgeSyncPacket.LearnedEntry>(items.size());
        for (var info : items) {
            long price=0;
            try { price=IEMCProxy.INSTANCE.getValue(info); }
            catch (RuntimeException ignored) { }
            rows.add(new KnowledgeSyncPacket.LearnedEntry(info,price,
                    allow && price>0 && EmcDepositHandler.skipReason(info.createStack())==null));
        }
        batches(rows,full,(initial,batch)->{
            for (var player : players) {
                if (initial) PacketDistributor.sendToPlayer(player,
                        new KnowledgeSyncPacket(net.getId(),batch,BeyondEmc.isMaterializeActive()));
                else PacketDistributor.sendToPlayer(player,new KnowledgeLearnedPacket(net.getId(),batch));
            }
        });
        if (full) for (var player:players) PanelPacket.settings(player,net,false);
    }
}
