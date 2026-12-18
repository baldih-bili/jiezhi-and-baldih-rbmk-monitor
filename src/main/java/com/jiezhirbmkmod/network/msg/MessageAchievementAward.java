package com.jiezhirbmkmod.network.msg;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.server.MinecraftServer;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;

/**
 * Client -> server：客户端侧发生的成就事件（如曲线滚轮回放）请求服务端授予。
 *
 * <p>只传成就 id，玩家身份一律从 {@link MessageContext} 取——不信任客户端报的名字，
 * 防止伪造他人进度。id 白名单校验在 AchievementTracker 内。</p>
 */
public class MessageAchievementAward implements IMessage {

    private String id = "";

    public MessageAchievementAward() {
    }

    public MessageAchievementAward(String id) {
        this.id = id == null ? "" : id;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        int len = buf.readShort();
        byte[] b = new byte[len];
        buf.readBytes(b);
        this.id = new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        byte[] b = this.id.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        buf.writeShort(Math.min(b.length, 255));
        buf.writeBytes(b, 0, Math.min(b.length, 255));
    }

    public static class Handler implements IMessageHandler<MessageAchievementAward, IMessage> {
        @Override
        public IMessage onMessage(final MessageAchievementAward msg, MessageContext ctx) {
            if (ctx.side != Side.SERVER || ctx.getServerHandler() == null
                    || ctx.getServerHandler().player == null) {
                return null;
            }
            final EntityPlayerMP player = ctx.getServerHandler().player;
            final MinecraftServer server = player.getServer();
            if (server == null) {
                return null;
            }
            server.addScheduledTask(() -> {
                try {
                    // id 即 counter key：递增计数（触发该键下所有阈值成就）并授予特定首成就
                    com.jiezhirbmkmod.dfc.AchievementTracker.onEvent(msg.id, 1);
                    com.jiezhirbmkmod.dfc.AchievementTracker.award(player, msg.id);
                } catch (Throwable t) {
                    com.jiezhirbmkmod.RbmkMonitorMod.warn(
                            "[rbmkachv] C2S 授予失败: " + t);
                }
            });
            return null;
        }
    }
}
