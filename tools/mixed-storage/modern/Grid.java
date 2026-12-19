package com.zhuyuhang.beyondemc.mixedtest;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;

final class Grid {
    static void emitter(net.minecraft.server.level.ServerLevel level,DimensionsNet network,ItemStackKey key,long real,long buy) {
        var pos=new net.minecraft.core.BlockPos(0,level.getMaxBuildHeight()-12,0);
        if(!level.isEmptyBlock(pos)) throw new AssertionError("emitter position");
        try {
            level.setBlockAndUpdate(pos,com.wintercogs.beyonddimensions.common.init.BDBlocks.NET_STOCK_EMITTER.get().defaultBlockState());
            var machine=(com.wintercogs.beyonddimensions.common.block.entity.NetStockEmitterBlockEntity)level.getBlockEntity(pos);
            machine.setNetId(network.getId());
            machine.getMarkSlot().setStackDirectly(0,key,1);
            var mode=new com.zhuyuhang.beyondemc.network.EmitterMode(machine);
            if (mode.get()!=0 || machine.amount()!=real) throw new AssertionError("real mode");
            mode.set(1);
            if (machine.amount()!=buy) throw new AssertionError("purchase mode");
            var settings=com.zhuyuhang.beyondemc.network.NetworkData.of(network);
            settings.update(com.zhuyuhang.beyondemc.network.PanelAction.PERMISSION,"OTHER",0);
            if (machine.amount()!=buy) throw new AssertionError("emitter is read only");
            settings.update(com.zhuyuhang.beyondemc.network.PanelAction.PERMISSION,"OTHER",1);
            mode.set(2);
            if (machine.amount()!=real+buy) throw new AssertionError("combined");
            var player=net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(level);
            machine.createMenu(17,player.getInventory(),player);
            var saved=machine.saveWithFullMetadata(level.registryAccess());
            mode.set(0);
            machine.loadWithComponents(saved,level.registryAccess());
            if (mode.get()!=2) throw new AssertionError("mode not persisted");
            com.zhuyuhang.beyondemc.BeyondEmc.LOGGER.info("MIXED_TEST emitter=3 persisted=true");
        } finally { level.removeBlock(pos,false); }
    }
    static void open(ServerPlayer player, DimensionsNet net) {
        player.containerMenu=new DimensionsNetMenu(null,99,player.getInventory(),net.getUnifiedStorage());
    }
    static boolean pair(ServerPlayer player, DimensionsNet net,ItemStackKey a,ItemStackKey b,int want) {
        var menu=new DimensionsNetMenu(null,99,player.getInventory(),net.getUnifiedStorage());
        player.containerMenu=menu;
        try {
            var grid=menu.crafting();
            grid.fillRecipe(List.of(a,b),List.of(12L,12L),false,null);
            return grid.inputSlots().get(0).getItem().getCount()==want && grid.inputSlots().get(1).getItem().getCount()==want;
        } finally { player.containerMenu=player.inventoryMenu; }
    }
    static boolean fill(ServerPlayer player,DimensionsNet net,ItemStackKey item) {
        var menu=new DimensionsNetMenu(null,99,player.getInventory(),net.getUnifiedStorage());
        player.containerMenu=menu;
        var grid=menu.crafting();
        return grid.fillRecipe(List.of(item,item),List.of(1L,1L),false,null)
                && grid.inputSlots().get(0).getItem().is(item.getSource()) && grid.inputSlots().get(1).getItem().is(item.getSource());
    }
}
