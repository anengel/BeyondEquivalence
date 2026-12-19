package com.zhuyuhang.beyondemc.mixedtest;
import com.wintercogs.beyonddimensions.common.menu.DimensionsNetMenu;
import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;

final class Grid {
    static boolean fill(ServerPlayer player,DimensionsNet net,ItemStackKey item) {
        var menu=new DimensionsNetMenu(null,99,player.getInventory(),net.getUnifiedStorage());
        player.containerMenu=menu;
        var grid=menu.crafting();
        return grid.fillRecipe(List.of(item,item),List.of(1L,1L),false,null)
                && grid.inputSlots().get(0).getItem().is(item.getSource()) && grid.inputSlots().get(1).getItem().is(item.getSource());
    }
}
