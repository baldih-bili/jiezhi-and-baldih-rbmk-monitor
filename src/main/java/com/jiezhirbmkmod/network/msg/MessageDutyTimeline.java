package com.jiezhirbmkmod.network.msg;

import com.jiezhirbmkmod.client.gui.GuiDutyTimeline;
import com.jiezhirbmkmod.dfc.DutyTimeline;
import com.jiezhirbmkmod.network.NetGuard;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;

/**
 * v18.8 值班时间线请求/回执（同一类，两方向）。
 *
 * <p>kind 0/1 = 最近事件列表请求/回执；kind 2/3 = 导出请求/路径回执。
 * 服务端只按已登录玩家身份处理，payload 永远不当命令执行。</p>
 */
public class MessageDutyTimeline implements IMessage {

    public static final int REQUEST_LIST = 0;
    public static final int REPLY_LIST = 1;
    public static final int REQUEST_EXPORT = 2;
    public static final int REPLY_EXPORT = 3;

    private int kind;
    private String payload = "";

    public MessageDutyTimeline() {
    }

    public MessageDutyTimeline(int kind, String payload) {
        this.kind = kind;
        this.payload = payload == null ? "" : payload;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.kind);
        ByteBufUtils.writeUTF8String(buf, this.payload);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.kind = buf.readInt();
        this.payload = ByteBufUtils.readUTF8String(buf);
    }

    public static class Handler implements IMessageHandler<MessageDutyTimeline, IMessage> {

        @Override
        public IMessage onMessage(MessageDutyTimeline msg, MessageContext ctx) {
            try {
                if (ctx.side == Side.SERVER) {
                    final EntityPlayerMP player = ctx.getServerHandler().player;
                    if (player == null) {
                        return null;
                    }
                    player.getServerWorld().addScheduledTask(() -> {
                        int replyKind;
                        String reply;
                        if (msg.kind == REQUEST_EXPORT) {
                            replyKind = REPLY_EXPORT;
                            reply = DutyTimeline.export();
                        } else {
                            replyKind = REPLY_LIST;
                            reply = DutyTimeline.toJson(200);
                        }
                        NetGuard.sendTo(new MessageDutyTimeline(replyKind, reply), player);
                    });
                    return null;
                }
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getMinecraft();
                mc.addScheduledTask(() -> GuiDutyTimeline.receive(msg.kind, msg.payload));
                return null;
            } catch (Throwable t) {
                NetGuard.reportHandler("MessageDutyTimeline", t);
                return null;
            }
        }
    }
}
