package com.zhuyuhang.beyondemc.station;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.server.level.*;
import net.minecraft.world.item.ItemStack;

import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.TagKey;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;

public final class PipeBlock extends Block implements EntityBlock {
    public static final BooleanProperty[] ARMS=Arrays.stream(Direction.values())
            .map(d->BooleanProperty.create(d.getName())).toArray(BooleanProperty[]::new);
    private static final VoxelShape[] SHAPES=new VoxelShape[64];
    private static final TagKey<net.minecraft.world.item.Item> TOOLS=TagKey.create(Registries.ITEM,ResourceLocation.parse("c:tools/wrench"));
    private record Merge(BlockPos a,BlockPos b,long revision,long until){}
    private static final Map<ServerPlayer,Merge> pending=new WeakHashMap<>();
    static void useTool(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event){
        if(event.isCanceled() || event.getUseBlock()==net.neoforged.neoforge.common.util.TriState.FALSE)return;
        if(event.getItemStack().is(TOOLS) && event.getLevel().getBlockState(event.getPos()).is(Station.PIPE.get()))
            event.setUseBlock(net.neoforged.neoforge.common.util.TriState.TRUE);
    }
    PipeBlock(){
        super(Properties.of().strength(1.5f,4).sound(SoundType.METAL).noOcclusion()
                .pushReaction(net.minecraft.world.level.material.PushReaction.BLOCK));
        var state=defaultBlockState();
        for(var x:ARMS)state=state.setValue(x,false);
        registerDefaultState(state);
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b){b.add(ARMS);}
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext context){
        int mask=0;
        for(int i=0;i<6;i++)if(state.getValue(ARMS[i]))mask|=1<<i;
        if(SHAPES[mask]==null){
            var shape=box(5,5,5,11,11,11);
            for(var d:StationEntity.SIDES)if((mask&(1<<d.ordinal()))!=0){
                int x=d.getStepX(),y=d.getStepY(),z=d.getStepZ();
                shape=Shapes.or(shape,box(x<0?0:5,y<0?0:5,z<0?0:5,x>0?16:11,y>0?16:11,z>0?16:11));
            }
            SHAPES[mask]=shape;
        }
        return SHAPES[mask];
    }
    @Override public BlockEntity newBlockEntity(BlockPos p,BlockState s){return new PipeEntity(p,s);}
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,LivingEntity entity,ItemStack stack){
        if(level instanceof ServerLevel l && entity instanceof Player p && l.getBlockEntity(pos) instanceof PipeEntity e)
            PipeWorld.get(l).place(l,e,p.getUUID());
    }
    @Override protected List<ItemStack> getDrops(BlockState state,LootParams.Builder b){return List.of(new ItemStack(this));}
    @Override protected void onRemove(BlockState state,Level level,BlockPos pos,BlockState next,boolean moved){
        if(!next.is(this) && !level.isClientSide && level.getBlockEntity(pos) instanceof PipeEntity e)
            for(var p:e.ports.values())p.drop();
        super.onRemove(state,level,pos,next,moved);
    }
    @Override protected void neighborChanged(BlockState state,Level level,BlockPos pos,Block block,BlockPos neighbor,boolean moved){
        if(level instanceof ServerLevel l && l.getBlockEntity(pos) instanceof PipeEntity e && l.hasChunkAt(neighbor)){
            var d=Direction.fromDelta(neighbor.getX()-pos.getX(),neighbor.getY()-pos.getY(),neighbor.getZ()-pos.getZ());
            if(d==null)return;
            var p=e.ports.get(d);
            if(p==null && !state.getValue(ARMS[d.ordinal()]) && l.getBlockEntity(neighbor)==null
                    && !PipeFlow.capable(l,neighbor,d.getOpposite()))return;
            if(p==null || p.seen!=l.getBlockEntity(neighbor) || !p.device.equals(PipeWorld.device(l,neighbor))){
                if(p!=null)p.pause();
                PipeWorld.get(l).dirty=true;
            }
        }
    }
    // The exposed side of an arm is usually perpendicular to its axis.
    // Use the same 6/16-wide core as getShape, not the face normal.
    static Direction hitArm(BlockPos pos,BlockHitResult hit){
        var v=hit.getLocation().subtract(pos.getCenter());
        return Math.max(Math.abs(v.x),Math.max(Math.abs(v.y),Math.abs(v.z)))>3.0/16+1e-6
                ?Direction.getNearest(v.x,v.y,v.z):null;
    }
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player player,BlockHitResult hit){
        if(player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof PipeEntity e)
            PipePackets.open(p,e,hitArm(pos,hit),false);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    @Override protected ItemInteractionResult useItemOn(ItemStack stack,BlockState state,Level level,BlockPos pos,Player player,InteractionHand hand,BlockHitResult hit){
        if(stack.is(this.asItem()))return ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if(!stack.is(TOOLS) && !stack.is(Station.WRENCH.get()))return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if(player instanceof ServerPlayer p && level.getBlockEntity(pos) instanceof PipeEntity e && !p.isSpectator()){
            Direction d=Objects.requireNonNullElse(hitArm(pos,hit),hit.getDirection());
            String note=wrench(p,e,d);
            p.displayClientMessage(Component.literal(note),true);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
    static String wrench(ServerPlayer p,PipeEntity e,Direction d){
        var l=p.serverLevel();var w=PipeWorld.get(l);w.rebuild(l);
        var g=w.groups.get(e);var id=p.getUUID();
        if(g==null || !g.permits(id))return "需要管线及所接网络管理权限";
        if(p.isShiftKeyDown()){l.destroyBlock(e.getBlockPos(),true,p);return "已拆管";}
        var pos=e.getBlockPos().relative(d);
        var next=w.nodes.get(pos);
        var other=w.groups.get(next);
        int bit=1<<d.ordinal(),reverse=1<<d.getOpposite().ordinal();
        if(other!=null && other!=g){
            if(!other.permits(id) || !other.line.owner.equals(g.line.owner))return "管线所有者不同或无管理权限";
            var last=pending.remove(p);
            if(last==null || !last.a.equals(e.getBlockPos()) || !last.b.equals(pos) || last.revision!=w.revision || last.until<l.getGameTime()){
                pending.put(p,new Merge(e.getBlockPos(),pos,w.revision,l.getGameTime()+200));
                return "合并 "+g.pipes.size()+" + "+other.pipes.size()+" 根管，端口 "+g.ends.size()+" + "+other.ends.size()+"，沿用本侧权限与限速。10 秒内再点确认";
            }
            for(var pipe:other.pipes){pipe.line=g.line.id;pipe.changed();}
            for(var x:List.of(g,other))for(var port:x.ends)if(!port.paused){port.editor=id;port.pipe.setChanged();}
            e.cuts&=~bit;next.cuts&=~reverse;next.changed();e.changed();return "已合并";
        }
        boolean connect=e.cut(d) || next!=null && next.cut(d.getOpposite());
        if(connect && !l.hasChunkAt(pos))return "请先加载相邻区块";
        if(connect && l.hasChunkAt(pos) && l.getBlockEntity(pos) instanceof StationEntity station && !PipeWorld.admin(id,station.network))
            return "需要物流站网络管理权限";
        if(connect)e.cuts&=~bit;else e.cuts|=bit;
        if(next!=null){if(connect)next.cuts&=~reverse;else next.cuts|=reverse;next.changed();}
        e.changed();return connect?"已接通":"已断开";
    }
}
