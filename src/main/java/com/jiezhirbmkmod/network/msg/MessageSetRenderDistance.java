package com.jiezhirbmkmod.network.msg;

import com.jiezhirbmkmod.client.ClientScreenSettings;
import com.jiezhirbmkmod.network.NetGuard;

import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/**
 * v18.5.1 屏幕渲染距离设置（双向同包）。
 *
 * <ul>
 *   <li>C→S：玩家在终端 GUI 点了「渲染距离」按钮，把新档位报上来；</li>
 *   <li>S→C：服务端校验后回传给<b>发起者本人</b>（这是个人显示偏好，
 *       不广播给附近玩家，否则会顺手改掉别人的设置）。</li>
 * </ul>
 *
 * <p>合法值：0 / -1（关闭剔除）、16 / 32 / 48 / 64。其它值服务端直接丢弃。</p>
 */
public class MessageSetRenderDistance
implements IMessage {

    private int distance = 32;

    public MessageSetRenderDistance() {
    }

    public MessageSetRenderDistance(int distance) {
        this.distance = distance;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        this.distance = buf.readInt();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeInt(this.distance);
    }

    public static class Handler
    implements IMessageHandler<MessageSetRenderDistance, IMessage> {
        @Override
        public IMessage onMessage(final MessageSetRenderDistance msg, MessageContext ctx) {
            try {
                if (ctx.side.isServer()) {
                    if (ctx.getServerHandler() == null || ctx.getServerHandler().player == null) {
                        return null;
                    }
                    final EntityPlayerMP player = ctx.getServerHandler().player;
                    final int value = msg.distance;
                    player.getServerWorld().addScheduledTask(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                if (!ClientScreenSettings.isValid(value)) {
                                    return;   // 伪造/越界：静默丢弃
                                }
                                // 回传给发起者本人（客户端 Handler 会更新静态字段）
                                com.jiezhirbmkmod.network.ModNetwork.CHANNEL.sendTo(
                                        new MessageSetRenderDistance(value), player);
                                String shown = value <= 0 ? "关闭" : (value + " 格");
                                player.sendStatusMessage(new TextComponentString(TextFormatting.GRAY
                                        + "[jiezhirbmkmod] 屏幕渲染距离：" + shown), true);
                            } catch (Throwable t) {
                                NetGuard.reportHandler("RenderDistanceServer", t);
                            }
                        }
                    });
                    return null;
                }

                // 客户端：直接落到静态设置，渲染层下一帧就生效
                if (ClientScreenSettings.isValid(msg.distance)) {
                    ClientScreenSettings.maxRenderDistance = msg.distance;
                }
            } catch (Throwable t) {
                NetGuard.reportHandler("MessageSetRenderDistance", t);
            }
            return null;
        }
    }
}
