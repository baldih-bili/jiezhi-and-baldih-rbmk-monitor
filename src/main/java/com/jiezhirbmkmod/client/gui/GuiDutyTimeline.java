package com.jiezhirbmkmod.client.gui;

import java.util.ArrayList;
import java.util.List;

import com.jiezhirbmkmod.dfc.DutyTimeline;
import com.jiezhirbmkmod.network.NetGuard;
import com.jiezhirbmkmod.network.msg.MessageDutyTimeline;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * v18.8 值班时间线 GUI：终端 {@code timeline gui} 打开。
 *
 * <p>纯查询界面 —— 列表由服务端经 {@link MessageDutyTimeline} 下发，
 * 导出按钮也只发一个请求，由服务端写文件并把路径回显在这里。</p>
 */
@SideOnly(Side.CLIENT)
public class GuiDutyTimeline extends GuiScreen {

    private static final int W = 340;
    private static final int H = 232;
    private static final int ROWS = 10;
    private static final int BTN_REFRESH = 0;
    private static final int BTN_EXPORT = 1;
    private static final int BTN_UP = 2;
    private static final int BTN_DOWN = 3;

    private static List<DutyTimeline.Event> LAST_EVENTS = new ArrayList<DutyTimeline.Event>();
    private static String LAST_STATUS = "";

    private int page;

    /** 网络回执入口（客户端线程，由包 handler 调用） */
    public static void receive(int kind, String payload) {
        if (kind == MessageDutyTimeline.REPLY_LIST) {
            LAST_EVENTS = DutyTimeline.fromJson(payload);
        } else if (kind == MessageDutyTimeline.REPLY_EXPORT) {
            LAST_STATUS = payload == null ? "" : payload;
        }
    }

    @Override
    public void initGui() {
        this.buttonList.add(new GuiButton(BTN_REFRESH, this.width / 2 - 160,
                this.height / 2 + H / 2 - 24, 74, 20, "Refresh"));
        this.buttonList.add(new GuiButton(BTN_EXPORT, this.width / 2 - 82,
                this.height / 2 + H / 2 - 24, 78, 20, "Export"));
        this.buttonList.add(new GuiButton(BTN_UP, this.width / 2 + 2,
                this.height / 2 + H / 2 - 24, 28, 20, "^"));
        this.buttonList.add(new GuiButton(BTN_DOWN, this.width / 2 + 34,
                this.height / 2 + H / 2 - 24, 28, 20, "v"));
        NetGuard.sendToServer(new MessageDutyTimeline(MessageDutyTimeline.REQUEST_LIST, ""));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button == null) {
            return;
        }
        if (button.id == BTN_REFRESH) {
            NetGuard.sendToServer(new MessageDutyTimeline(MessageDutyTimeline.REQUEST_LIST, ""));
        } else if (button.id == BTN_EXPORT) {
            LAST_STATUS = "exporting...";
            NetGuard.sendToServer(new MessageDutyTimeline(MessageDutyTimeline.REQUEST_EXPORT, ""));
        } else if (button.id == BTN_UP) {
            this.page = Math.max(0, this.page - 1);
        } else if (button.id == BTN_DOWN) {
            this.page = Math.min(Math.max(0, LAST_EVENTS.size() / ROWS), this.page + 1);
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        this.drawDefaultBackground();
        int x = this.width / 2 - W / 2;
        int y = this.height / 2 - H / 2;
        drawRect(x, y, x + W, y + H, 0xFF1B1F24);
        drawRect(x, y, x + W, y + 18, 0xFF2B3138);
        this.drawString(this.fontRenderer, I18n.format("gui.jiezhirbmkmod.timeline.title"),
                x + 8, y + 5, 0xFF8BE9FD);

        int total = LAST_EVENTS.size();
        int pages = Math.max(1, (total + ROWS - 1) / ROWS);
        if (this.page >= pages) {
            this.page = pages - 1;
        }
        this.drawString(this.fontRenderer, "page " + (this.page + 1) + "/" + pages
                + "   events " + total, x + 8, y + 22, 0xFF767676);

        for (int i = 0; i < ROWS; ++i) {
            int idx = this.page * ROWS + i;
            int rowY = y + 36 + i * 15;
            if (idx >= total) {
                break;
            }
            DutyTimeline.Event e = LAST_EVENTS.get(idx);
            int color = "SCRAM".equals(e.kind) || "ALERT".equals(e.kind) || "LINK".equals(e.kind)
                    ? 0xFFFF5555 : ("GUARD".equals(e.kind) ? 0xFFFFD23F : 0xFFD8DEE9);
            String line = e.line();
            if (this.fontRenderer.getStringWidth(line) > W - 16) {
                line = this.fontRenderer.trimStringToWidth(line, W - 16);
            }
            this.drawString(this.fontRenderer, line, x + 8, rowY, color);
        }

        if (!LAST_STATUS.isEmpty()) {
            String status = this.fontRenderer.trimStringToWidth(LAST_STATUS, W - 16);
            this.drawString(this.fontRenderer, status, x + 8, y + H - 48, 0xFF50FA7B);
        }
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
