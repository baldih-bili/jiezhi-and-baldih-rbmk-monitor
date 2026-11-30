package com.jiezhirbmkmod.network.msg;

import com.jiezhirbmkmod.dfc.ScreenMerger;
import com.jiezhirbmkmod.network.NetGuard;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/**
 * v18.5 多屏拼接请求（C→S）。
 *
 * <p>终端 GUI 上「合并屏幕 / 断开屏幕」两个按钮各发一条；也允许直接对
 * 一块普通监视屏发合并（服务端会自行判定目标类型）。</p>
 *
 * <p>服务端只做三件事：距离校验 → 区块加载校验 → 交给
 * {@link ScreenMerger#mergeSmart} / {@link ScreenMerger#dissolveSmart}。
 * 逻辑异常一律被 ScreenMerger 内部吞掉并回一条提示，不会打到主线程。</p>
 */
public class MessageScreenMerge
implements IMessage {

    public static final byte ACTION_MERGE = 0;
    public static final byte ACTION_DISSOLVE = 1;

    private BlockPos pos = BlockPos.ORIGIN;
    private byte action;

    public MessageScreenMerge() {
    }

    public MessageScreenMerge(BlockPos pos, byte action) {
        this.pos = pos == null ? BlockPos.ORIGIN : pos;
        this.action = action;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.pos = new BlockPos(buf.readInt(), buf.readInt(), buf.readInt());
        this.action = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.pos.getX());
        buf.writeInt(this.pos.getY());
        buf.writeInt(this.pos.getZ());
        buf.writeByte(this.action);
    }

    public static class Handler
    implements IMessageHandler<MessageScreenMerge, IMessage> {
        @Override
        public IMessage onMessage(final MessageScreenMerge msg, MessageContext ctx) {
            try {
                if (!ctx.side.isServer() || ctx.getServerHandler() == null
                        || ctx.getServerHandler().player == null) {
                    return null;
                }
                final EntityPlayerMP player = ctx.getServerHandler().player;
                final BlockPos p = msg.pos;
                final byte act = msg.action;
                player.getServerWorld().addScheduledTask(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            World w = player.world;
                            if (w == null || p == null || !w.isBlockLoaded(p)) {
                                return;
                            }
                            // 防伪造：离屏超过 64 格直接忽略
                            if (player.getDistanceSq((double) p.getX() + 0.5D,
                                    (double) p.getY() + 0.5D, (double) p.getZ() + 0.5D) > 4096.0D) {
                                return;
                            }
                            ScreenMerger.Result r = act == ACTION_MERGE
                                    ? ScreenMerger.mergeSmart(w, p, player)
                                    : ScreenMerger.dissolveSmart(w, p, player);
                            if (!r.ok) {
                                player.sendStatusMessage(new net.minecraft.util.text.TextComponentString(
                                        net.minecraft.util.text.TextFormatting.RED
                                                + "[jiezhirbmkmod] " + r.message), false);
                            }
                        } catch (Throwable t) {
                            NetGuard.reportHandler("ScreenMergeTask", t);
                        }
                    }
                });
            } catch (Throwable t) {
                NetGuard.reportHandler("MessageScreenMerge", t);
            }
            return null;
        }
    }
}
