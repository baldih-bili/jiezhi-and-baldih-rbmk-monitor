package com.jiezhirbmkmod.client;

/**
 * v18.5.1 客户端屏幕渲染距离设置（终端 GUI 里循环切换）。
 *
 * <p>纯客户端偏好：只影响本机玩家能看到多远之外的显示屏，不影响服务端逻辑，
 * 也不写存档。由 {@code GuiTerminal} 的按钮修改，并通过
 * {@code MessageSetRenderDistance} 在客户端/服务端之间回环同步。</p>
 *
 * <p>取值：{@code -1} 或 {@code 0} = 关闭剔除（任何距离都渲染）；
 * {@code 16/32/48/64} = 超过该格数的屏幕直接不画。</p>
 */
public final class ClientScreenSettings {

    /** 循环顺序：16 → 32 → 48 → 64 → 始终关闭(-1) → 16。 */
    public static final int[] CYCLE = new int[]{16, 32, 48, 64, -1};

    /** 「始终关闭」档位：不剔除（距离/视角都不管，等价 18.5 全量渲染）。 */
    public static final int ALWAYS_OFF = -1;

    /** 当前最大渲染距离（格）；<= 0 表示关闭剔除。默认 32。 */
    public static int maxRenderDistance = 32;

    private ClientScreenSettings() {
    }

    /** 是否不做距离剔除。 */
    public static boolean isUnlimited() {
        return maxRenderDistance <= 0;
    }

    /** 循环到下一个档位并返回。 */
    public static int next() {
        int cur = maxRenderDistance;
        for (int i = 0; i < CYCLE.length; ++i) {
            if (CYCLE[i] == cur) {
                return CYCLE[(i + 1) % CYCLE.length];
            }
        }
        // 非法值（手改/旧包）：回到默认档
        return 32;
    }

    /** GUI 上显示的文字。 */
    public static String label() {
        if (maxRenderDistance == ALWAYS_OFF) {
            return "渲染距离: 始终关闭";
        }
        if (isUnlimited()) {
            return "渲染距离: 关闭";
        }
        return "渲染距离: " + maxRenderDistance + "格";
    }

    /** 服务端回传时用：只接受合法档位。 */
    public static boolean isValid(int value) {
        if (value <= 0) {
            return value == 0 || value == ALWAYS_OFF;
        }
        for (int v : CYCLE) {
            if (v == value) {
                return true;
            }
        }
        return false;
    }
}
