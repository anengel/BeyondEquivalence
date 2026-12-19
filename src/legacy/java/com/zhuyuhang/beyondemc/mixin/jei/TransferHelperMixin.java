package com.zhuyuhang.beyondemc.mixin.jei;

import com.wintercogs.beyonddimensions.api.storage.key.KeyAmount;
import com.wintercogs.beyonddimensions.api.storage.key.impl.ItemStackKey;
import com.wintercogs.beyonddimensions.integration.module.jei.transfer.*;
import com.wintercogs.beyonddimensions.network.packet.c2s.RecipeFillC2SPacket;
import com.zhuyuhang.beyondemc.client.ClientKnowledgeCache;
import com.zhuyuhang.beyondemc.emc.*;
import com.zhuyuhang.beyondemc.exchange.*;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.transfer.IRecipeTransferError;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import java.util.*;

@Mixin(value=TransferHelper.class,remap=false)
abstract class TransferHelperMixin {
    @Inject(method="transferRecipe",at=@At("HEAD"),cancellable=true,require=1)
    private static void beyondemc$plan(List<Slot> grid,List<KeyAmount> storage,List<ItemStack> player,
            IRecipeSlotsView recipe,boolean max,boolean send,boolean compress,CallbackInfoReturnable<IRecipeTransferError> cir) {
        var entry=ClientKnowledgeCache.get();
        if(entry==null) return;
        EmcAvailabilityInjector.noteMixinInvoked();
        Map<ItemStackKey,Long> stock=new HashMap<>();
        for(var slot:grid) RecipeBudget.add(stock,slot.getItem());
        for(var stack:player) RecipeBudget.add(stock,stack);
        long balance=0;
        for(var row:storage) {
            if(row.key() instanceof ItemStackKey key) stock.merge(key,row.amount(),NetEmcAccessor::saturatingAdd);
            if(row.key() instanceof EmcStackKey) balance=row.amount();
        }
        var budget=new RecipeBudget(stock,balance,entry);
        var slots=recipe.getSlotViews(RecipeIngredientRole.INPUT);
        var inputs=new ArrayList<RecipeBudget.Input>();
        for(var slot:slots) {
            var choices=new LinkedHashSet<ItemStackKey>();
            long amount=0;
            for(var stack:slot.getIngredients(VanillaTypes.ITEM_STACK).toList()) {
                if(stack==null || stack.isEmpty()) continue;
                amount=Math.max(amount,stack.getCount());
                choices.add(new ItemStackKey(stack));
            }
            inputs.add(new RecipeBudget.Input(List.copyOf(choices),amount,false));
        }
        var plan=budget.plan(inputs,max?Integer.MAX_VALUE:1);
        if(plan==null) {
            cir.setReturnValue(new MissStackError(slots));
            return;
        }
        if(send) PacketDistributor.sendToServer(new RecipeFillC2SPacket(plan.keys(),plan.amounts(),compress));
        cir.setReturnValue(null);
    }
}
