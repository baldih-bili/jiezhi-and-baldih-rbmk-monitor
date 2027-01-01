package com.jiezhirbmkmod.dfc;

import java.time.LocalDate;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.text.TextComponentString;

/**
 * 1 月 1 日元旦彩蛋（v18.9.1）。
 *
 * <p>只在系统本地日期为 1 月 1 日当天生效：任意显示屏"启动（开机）"的那一刻，
 * 在启动它的玩家聊天框里弹出提示：</p>
 * <pre>彩蛋！今天是元旦，作者在这里说新年快乐！</pre>
 *
 * <p>触发点（全部在服务端，且都在"屏幕从关到开"的那一下）：</p>
 * <ul>
 *   <li>普通屏幕（及轮播/自定义/曲线/媒体/PPT/终端大屏等 4x3 家族）：
 *       蹲下右键开机（{@code TileRbmkMonitorScreen#togglePower}）；</li>
 *   <li>普通屏幕：放置时自动开机（{@code BlockRbmkScreen#onBlockPlacedBy} → {@code powerOn()}）；</li>
 *   <li>普通落地终端：放置即启用（{@code BlockRbmkTerminal#onBlockPlacedBy}）；</li>
 *   <li>真实版屏幕 / 真实版落地终端：点击切换到 ON（{@code handleRealClick}）。</li>
 * </ul>
 *
 * <p>非 1/1 时：{@link #isActive()} 恒为 false，调用点直接早退，不发送任何消息、
 * 不改动任何状态，零副作用。</p>
 */
public final class NewYearEasterEgg {

    /** 彩蛋台词（按用户给定原文，一字不改）。 */
    public static final String EGG_LINE = "彩蛋！今天是元旦，作者在这里说新年快乐！";

    private NewYearEasterEgg() {
    }

    /**
     * 唯一的日期闸门：系统本地日期是否为 1 月 1 日。
     * 与 {@link AprilFoolsEasterEgg#isActive()} 同一写法（{@code LocalDate.now()}），
     * 非 1/1 恒 false。
     */
    public static boolean isActive() {
        LocalDate d = LocalDate.now();
        return d.getMonthValue() == 1 && d.getDayOfMonth() == 1;
    }

    /**
     * 显示屏启动（开机）时调用。调用方只需在"从关到开"的分支里调一次；
     * 日期闸门、玩家为空（无玩家上下文的自动开关）与远端世界守卫都在这里收口。
     */
    public static void onDisplayStarted(EntityPlayer player) {
        if (player == null || player.world == null || player.world.isRemote) {
            return;
        }
        if (!isActive()) {
            return;
        }
        player.sendMessage(new TextComponentString(EGG_LINE));
    }
}
