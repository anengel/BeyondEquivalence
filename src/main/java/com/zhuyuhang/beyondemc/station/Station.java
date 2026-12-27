package com.zhuyuhang.beyondemc.station;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import net.minecraft.core.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.*;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.*;
import java.util.List;
import java.util.function.Supplier;
import static com.zhuyuhang.beyondemc.BeyondEmc.MOD_ID;

public final class Station extends Block implements EntityBlock {
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS=DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,MOD_ID);
    public static final DeferredBlock<Station> BLOCK=BLOCKS.register("station",()->new Station());
    public static final DeferredItem<BlockItem> ITEM=ITEMS.registerSimpleBlockItem(BLOCK);
    public static final Supplier<BlockEntityType<StationEntity>> TYPE=TYPES.register("station",
            ()->BlockEntityType.Builder.of(StationEntity::new,BLOCK.get()).build(null));
    public static final DeferredBlock<PipeBlock> PIPE=BLOCKS.register("pipe",PipeBlock::new);
    public static final DeferredItem<BlockItem> PIPE_ITEM=ITEMS.registerSimpleBlockItem(PIPE);
    public static final DeferredItem<Item> WRENCH=ITEMS.registerSimpleItem("wrench",new Item.Properties().stacksTo(1));
    public static final Supplier<BlockEntityType<PipeEntity>> PIPE_TYPE=TYPES.register("pipe",
            ()->BlockEntityType.Builder.of(PipeEntity::new,PIPE.get()).build(null));
    public static void register(IEventBus bus){
        BLOCKS.register(bus);ITEMS.register(bus);TYPES.register(bus);
        bus.addListener((BuildCreativeModeTabContentsEvent e)->{
            if(e.getTabKey()==CreativeModeTabs.REDSTONE_BLOCKS){e.accept(ITEM.get());e.accept(PIPE_ITEM.get());e.accept(WRENCH.get());}
        });
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(PipeWorld::tick);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(PipeBlock::useTool);
        bus.addListener(ResourcePorts::register);
        bus.addListener((RegisterCapabilitiesEvent e)->e.registerBlockEntity(Capabilities.ItemHandler.BLOCK,TYPE.get(),
                (station,side)->side==null?null:station.port(side)));
    }
    private Station(){super(Properties.of().strength(3,6).sound(SoundType.METAL));}
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return new StationEntity(pos,state);}
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level world,BlockState state,BlockEntityType<T> type){
        return world.isClientSide || type!=TYPE.get()?null:(l,p,s,be)->((StationEntity)be).work();
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof StationEntity station)
            StationPackets.open(sp,station,hit.getDirection());
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack){
        if(!(level instanceof ServerLevel server) || !(level.getBlockEntity(pos) instanceof StationEntity station))return;
        var data=StationTemplates.resolve(server,stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag());
        if(data!=null && data.contains("templates"))station.restoreTemplates(data,level.registryAccess());
        if(entity instanceof Player player){
            if(data==null)player.displayClientMessage(net.minecraft.network.chat.Component.literal("此存档没有对应的物流站名单，请重新配置"),true);
            station.bind(DimensionsNet.getNetFromPlayer(player));
            for(var side:StationEntity.SIDES){
                var neighbor=pos.relative(side);
                if(server.hasChunkAt(neighbor) && server.getBlockEntity(neighbor) instanceof PipeEntity pipe)
                    PipeWorld.get(server).connectNew(server,pipe,side.getOpposite(),player.getUUID());
            }
        }
    }
    @Override protected List<ItemStack> getDrops(BlockState state,LootParams.Builder builder){
        var drop=new ItemStack(ITEM.get());
        if(builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY) instanceof StationEntity be){
            var t=be.templates(builder.getLevel().registryAccess());
            if(be.configured())drop.set(DataComponents.CUSTOM_DATA,CustomData.of(StationTemplates.pack(builder.getLevel(),t)));
        }
        return List.of(drop);
    }
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        if(!state.is(next.getBlock()) && level.getBlockEntity(pos) instanceof StationEntity be && !level.isClientSide)
            be.dropPending();
        super.onRemove(state,level,pos,next,moved);
    }
}
