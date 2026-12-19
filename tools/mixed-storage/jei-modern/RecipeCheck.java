package com.zhuyuhang.beyondemc.mixedtest;

import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.client.recipe.RecipeFillPlan;
import java.util.*;

final class RecipeCheck {
    static boolean accepts(List<KeyAmount> base,ItemStackKey key) {
        var pool=new RecipeFillPlan.Pool();
        long balance=0;
        for(var row:base) {
            if(row.key() instanceof ItemStackKey id) pool.add(id,row.amount());
            if(row.key() instanceof com.zhuyuhang.beyondemc.emc.EmcStackKey) balance=row.amount();
        }
        ((com.zhuyuhang.beyondemc.exchange.BudgetPool)(Object)pool).beyondemc$bind(balance);
        var one=new RecipeFillPlan.Input(pool.matching(List.of(key.getSource()),key::equals),1,false);
        return pool.plan(List.of(one,one),1).complete();
    }
}
