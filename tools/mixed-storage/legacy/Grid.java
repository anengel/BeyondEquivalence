package com.zhuyuhang.beyondemc.mixedtest;
import com.wintercogs.beyonddimensions.common.menu.DimensionsCraftMenu;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;

final class Grid extends DimensionsCraftMenu {
    Grid(ServerPlayer player,DimensionsNet net) {
        super(null,99,player.getInventory(),net.getUnifiedStorage(),null,null);
    }
    static void emitter(net.minecraft.server.level.ServerLevel level,DimensionsNet network,ItemStackKey key,long real,long buy) {

    }
    static void open(ServerPlayer player, DimensionsNet net) {
        player.containerMenu=new Grid(player,net);
    }
    static boolean pair(ServerPlayer player, DimensionsNet net,ItemStackKey a,ItemStackKey b,int want) {
        var menu=new Grid(player,net);
        player.containerMenu=menu;
        try {
            menu.transferRecipe(List.of(a,b),List.of(12L,12L),false);
            return menu.craftSlots.getItem(0).getCount()==want && menu.craftSlots.getItem(1).getCount()==want;
        } finally { player.containerMenu=player.inventoryMenu; }
    }
    static boolean fill(ServerPlayer player,DimensionsNet net,ItemStackKey item) {
        Grid menu=new Grid(player,net);
        player.containerMenu=menu;
        menu.transferRecipe(List.of(item,item),List.of(1L,1L),false);
        return menu.craftSlots.getItem(0).is(item.getSource()) && menu.craftSlots.getItem(1).is(item.getSource());
    }
}
