package com.zhuyuhang.beyondemc.mixedtest;

import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.integration.module.jei.transfer.TransferHelper;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeIngredientRole;
import java.lang.reflect.Proxy;
import java.util.List;

final class RecipeCheck {
    // 只替代 JEI 的两个只读输入槽，转移计划由真实 BD TransferHelper 计算。
    static boolean accepts(List<KeyAmount> base,ItemStackKey key) {
        var cl=RecipeCheck.class.getClassLoader();
        var slot=(IRecipeSlotView) Proxy.newProxyInstance(cl,new Class[]{IRecipeSlotView.class},(p,m,a)->switch(m.getName()) {
            case "getRole" -> RecipeIngredientRole.INPUT;
            case "getIngredients" -> java.util.stream.Stream.of(key.getReadOnlyStack().copyWithCount(1));
            default -> throw new UnsupportedOperationException(m.getName());
        });
        var slots=(IRecipeSlotsView) Proxy.newProxyInstance(cl,new Class[]{IRecipeSlotsView.class},
                (p,m,a)->List.of(slot,slot));
        return TransferHelper.transferRecipe(List.of(),base,List.of(),slots,false,false,false)==null;
    }
}
