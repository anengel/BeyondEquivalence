package com.zhuyuhang.beyondemc.craft;

import com.wintercogs.beyonddimensions.api.dimensionnet.DimensionsNet;
import com.zhuyuhang.beyondemc.BeyondEmc;
import com.zhuyuhang.beyondemc.network.*;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

import com.zhuyuhang.beyondemc.exchange.ExchangeService;
import com.zhuyuhang.beyondemc.exchange.KnowledgeSyncNotifier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.*;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** 请求中没有配方产出、价格或库存。每次预览、提交及开工均由服务端决定。 */
public final class CraftPackets {
    public static final int VIEW=0,PREVIEW=1,ORDER=2,SUPPLY=3,CANCEL=4,PAUSE=5,FIRST=6,EDIT=7;
    public record Request(int net,int action,CompoundTag args) implements CustomPacketPayload {
        static final Type<Request> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("beyondemc","craft_request"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Request::net,ByteBufCodecs.VAR_INT,Request::action,
                ByteBufCodecs.COMPOUND_TAG,Request::args,Request::new);
        public Type<Request> type(){return TYPE;}
    }
    public record Reply(int net,CompoundTag data) implements CustomPacketPayload {
        static final Type<Reply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("beyondemc","craft_view"));
        static final StreamCodec<RegistryFriendlyByteBuf,Reply> CODEC=StreamCodec.composite(
                ByteBufCodecs.VAR_INT,Reply::net,ByteBufCodecs.COMPOUND_TAG,Reply::data,Reply::new);
        public Type<Reply> type(){return TYPE;}
    }

    public static void register(PayloadRegistrar r) {
        r.playToServer(Request.TYPE,Request.CODEC,CraftPackets::handle);
        r.playToClient(Reply.TYPE,Reply.CODEC,(p,c)->c.enqueueWork(()->com.zhuyuhang.beyondemc.client.CraftScreen.accept(p)));
    }

    private static final Map<ServerPlayer,Integer> last=new WeakHashMap<>();
    private static void handle(Request req,IPayloadContext context) {
        context.enqueueWork(()->{
            if(!(context.player() instanceof ServerPlayer player) || player.isSpectator())return;
            var net=KnowledgeSyncNotifier.viewing(player);
            if(net==null || net.getId()!=req.net || !ExchangeService.canAccess(player,net)) return;
            var reply=new CompoundTag();
            reply.putInt("seq",req.args.getInt("seq"));
            try {
                int now=player.getServer().getTickCount();
                if(req.action==PREVIEW && last.getOrDefault(player,-1)==now) return;
                if(req.action==PREVIEW) last.put(player,now);
                run(player,net,req,reply);
            } catch(Plan.Complex e) {
                reply.putString("notice","配方分支过多，请指定材料或减少数量");
            } catch(IllegalArgumentException e) {
                reply.putString("notice","请求无效或任务已满");
            } catch(RuntimeException e) {
                BeyondEmc.LOGGER.warn("合成请求处理失败",e);
                reply.putString("notice","无法处理此配方");
            }
            PacketDistributor.sendToPlayer(player,new Reply(net.getId(),reply));
        });
    }

    static void run(ServerPlayer player,DimensionsNet net,Request req,CompoundTag reply) {
        var workshop=Workshop.of(net);
        boolean manager=net.isOwner(player)||net.isManager(player);
        var access=player.registryAccess();
        var args=req.args;
        int action=req.action;
        if(action==PREVIEW || action==ORDER || action==SUPPLY) {
            boolean auto=action==SUPPLY || action==PREVIEW && args.getBoolean("auto");
            if(auto && !manager) {reply.putString("notice","需要网络管理权限");return;}
            if(args.getCompound("item").sizeInBytes()>4096)throw new IllegalArgumentException();
            var target=Batch.key(access,args.getCompound("item"));
            int n=args.getInt("n"), low=auto?args.getInt("low"):0;
            if(target.isEmpty() || n<1 || n>Plan.LIMIT || low<0 || low>n || auto && low==0)
                throw new IllegalArgumentException();
            var pins=args.getCompound("pins");
            if(pins.size()>256 || pins.sizeInBytes()>24000)throw new IllegalArgumentException();
            for(String field:pins.getAllKeys()) if(field.length()>64 || !field.matches("[ri]0([.][0-8])*")
                    || ResourceLocation.tryParse(pins.getString(field))==null) throw new IllegalArgumentException();
            if(Plan.recipes(player.serverLevel(),target).isEmpty()) {
                reply.putString("notice","没有支持的工作台配方");return;
            }
            if(action==PREVIEW) {
                var plan=Plan.calculate(player.serverLevel(),net,target,n,pins,auto?Device.SUPPLY:Device.CRAFT,true);
                var view=describe(plan,access);
                view.putLong("inventory",net.getUnifiedStorage().getStackByKey(target).amount());
                reply.put("plan",view);
                return;
            }
            workshop.order(net,player.getUUID(),target,n,low,pins,args.getBoolean("bag"));
            reply.putString("notice",auto?"补货规则已保存":"已加入合成队列");
        } else if(action!=VIEW) {
            var id=args.getUUID("id");
            var job=workshop.jobs.stream().filter(j->j.id.equals(id)).findFirst().orElse(null);
            if(job==null)return;
            if(!manager && (job.auto() || !job.owner.equals(player.getUUID()) || action!=CANCEL)) {
                reply.putString("notice","无权操作该任务");return;
            }
            switch(action) {
                case CANCEL -> workshop.cancel(job);
                case PAUSE -> {job.paused=!job.paused;job.retry=0;}
                case FIRST -> {workshop.jobs.remove(job);workshop.jobs.addFirst(job);job.retry=0;}
                case EDIT -> {
                    var t=job.summary(access);
                    t.put("pins",job.pins.copy());
                    reply.put("edit",t);
                    return;
                }
                default -> {return;}
            }
            Workshop.wake(net);
        }
        var list=new ListTag();
        for(var job:workshop.jobs) {
            var t=job.summary(access);
            t.putLong("stock",net.getUnifiedStorage().getStackByKey(job.target).amount());
            t.putBoolean("own",job.owner.equals(player.getUUID()));
            list.add(t);
        }
        reply.put("jobs",list);
        reply.putBoolean("manager",manager);
    }

    private static ListTag strings(List<String> values) {
        var list=new ListTag();
        for(String s:values)list.add(StringTag.valueOf(s));
        return list;
    }
    static CompoundTag describe(Plan plan,HolderLookup.Provider access) {
        var tag=new CompoundTag();
        tag.putLong("cost",plan.cost);
        tag.putBoolean("ok",plan.complete);
        tag.putInt("max",plan.max);
        var rows=new ListTag();
        for(var node:plan.nodes) {
            var row=new CompoundTag();
            row.putString("key",Plan.id(node.key));
            if(!node.key.getReadOnlyStack().getComponentsPatch().isEmpty())
                row.put("stack",Batch.stack(access,node.key));
            row.putString("path",node.path);
            row.putString("recipe",node.recipe);
            row.putLong("n",node.n);
            row.putLong("made",node.made);
            row.putLong("stock",node.stock);
            row.putLong("extra",node.extra);
            row.putLong("buy",node.bought);
            row.putLong("cost",node.cost);
            row.putLong("miss",node.missing);
            row.put("recipes",strings(node.recipes));
            row.put("choices",strings(node.choices));
            rows.add(row);
            if(rows.sizeInBytes()>750000) throw new Plan.Complex();
        }
        tag.put("rows",rows);
        return tag;
    }
}
