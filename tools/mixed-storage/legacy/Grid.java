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
    static boolean fill(ServerPlayer player,DimensionsNet net,ItemStackKey item) {
        Grid menu=new Grid(player,net);
        player.containerMenu=menu;
        menu.transferRecipe(List.of(item,item),List.of(1L,1L),false);
        return menu.craftSlots.getItem(0).is(item.getSource()) && menu.craftSlots.getItem(1).is(item.getSource());
    }
}
