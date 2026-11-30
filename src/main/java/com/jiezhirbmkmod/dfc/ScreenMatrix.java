package com.jiezhirbmkmod.dfc;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;

/**
 * v18.5 多屏拼接的「矩阵」描述。
 *
 * <p>一个矩阵由若干个 <b>4×3 基础屏</b>模块拼成。{@code cols}/{@code rows}
 * 存的是<b>模块数</b>（1–4），不是方块数：{@code cols=2, rows=2} 的物理尺寸
 * 是 8×6 个方块，{@code cols=4, rows=4} 是 16×12 个方块。</p>
 *
 * <p>本类只做数据容器与 NBT 序列化，不含世界交互逻辑（扫描/合并/解散在
 * {@link ScreenMergeRegistry} 与 ScreenMerger 里）。</p>
 */
public final class ScreenMatrix {

    /** 横向/纵向最多拼多少个 4×3 模块。 */
    public static final int MAX_MODULES = 4;

    /** 矩阵 id（世界内唯一，0 表示无效）。 */
    public final long id;

    /** 主控方块坐标（必须是 members 里的元素）。 */
    public BlockPos master = BlockPos.ORIGIN;

    /** 模块列数（1–{@value #MAX_MODULES}），不是方块数。 */
    public int cols = 1;

    /** 模块行数（1–{@value #MAX_MODULES}），不是方块数。 */
    public int rows = 1;

    /** 整面墙统一的朝向；拼接时朝向不一致直接拒绝。 */
    public EnumFacing facing = EnumFacing.NORTH;

    /** 整面墙统一的倾斜档位；拼接时不一致直接拒绝。 */
    public int tilt = ScreenStructure.TILT_DEFAULT;

    /** 所有成员控制器的坐标（每块 4×3 屏的控制器）。 */
    public final Set<BlockPos> members = new LinkedHashSet<BlockPos>();

    public ScreenMatrix(long id) {
        this.id = id;
    }

    // ------------------------------------------------------------------
    // 基本查询
    // ------------------------------------------------------------------

    public boolean contains(BlockPos controllerPos) {
        return controllerPos != null && this.members.contains(controllerPos);
    }

    public boolean addMember(BlockPos controllerPos) {
        return controllerPos != null && this.members.add(controllerPos);
    }

    public boolean removeMember(BlockPos controllerPos) {
        return controllerPos != null && this.members.remove(controllerPos);
    }

    public int moduleCount() {
        return this.cols * this.rows;
    }

    /** 整面墙的方块宽度（列 × 4）。 */
    public int blocksWide() {
        return this.cols * ScreenStructure.COLS;
    }

    /** 整面墙的方块高度（行 × 3）。 */
    public int blocksHigh() {
        return this.rows * ScreenStructure.ROWS;
    }

    public boolean isValid() {
        if (this.id == 0L) {
            return false;
        }
        if (this.cols < 1 || this.cols > MAX_MODULES || this.rows < 1 || this.rows > MAX_MODULES) {
            return false;
        }
        if (this.members.isEmpty()) {
            return false;
        }
        return this.master != null && this.members.contains(this.master);
    }

    public Set<BlockPos> membersView() {
        return Collections.unmodifiableSet(this.members);
    }

    // ------------------------------------------------------------------
    // NBT
    // ------------------------------------------------------------------

    public NBTTagCompound write() {
        NBTTagCompound c = new NBTTagCompound();
        c.setLong("Id", this.id);
        c.setInteger("Cols", this.cols);
        c.setInteger("Rows", this.rows);
        c.setInteger("Facing", this.facing == null ? EnumFacing.NORTH.getHorizontalIndex() : this.facing.getHorizontalIndex());
        c.setInteger("Tilt", this.tilt);
        if (this.master != null) {
            c.setInteger("MasterX", this.master.getX());
            c.setInteger("MasterY", this.master.getY());
            c.setInteger("MasterZ", this.master.getZ());
        }
        NBTTagList list = new NBTTagList();
        for (BlockPos p : this.members) {
            NBTTagCompound e = new NBTTagCompound();
            e.setInteger("X", p.getX());
            e.setInteger("Y", p.getY());
            e.setInteger("Z", p.getZ());
            list.appendTag(e);
        }
        c.setTag("Members", list);
        return c;
    }

    /** 读不出来时返回 {@code null}，调用方必须判空。 */
    public static ScreenMatrix read(NBTTagCompound c) {
        if (c == null || !c.hasKey("Id")) {
            return null;
        }
        long id = c.getLong("Id");
        if (id == 0L) {
            return null;
        }
        ScreenMatrix m = new ScreenMatrix(id);
        m.cols = clampModules(c.hasKey("Cols") ? c.getInteger("Cols") : 1);
        m.rows = clampModules(c.hasKey("Rows") ? c.getInteger("Rows") : 1);
        m.facing = EnumFacing.byHorizontalIndex(c.getInteger("Facing"));
        if (m.facing == null || m.facing.getAxis() == EnumFacing.Axis.Y) {
            m.facing = EnumFacing.NORTH;
        }
        m.tilt = c.hasKey("Tilt") ? c.getInteger("Tilt") : ScreenStructure.TILT_DEFAULT;
        if (c.hasKey("MasterX")) {
            m.master = new BlockPos(c.getInteger("MasterX"), c.getInteger("MasterY"), c.getInteger("MasterZ"));
        }
        NBTTagList list = c.getTagList("Members", 10);
        for (int i = 0; i < list.tagCount(); ++i) {
            NBTTagCompound e = list.getCompoundTagAt(i);
            m.members.add(new BlockPos(e.getInteger("X"), e.getInteger("Y"), e.getInteger("Z")));
        }
        return m;
    }

    public static int clampModules(int v) {
        return Math.max(1, Math.min(MAX_MODULES, v));
    }

    @Override
    public String toString() {
        return "ScreenMatrix{id=" + this.id + ", " + this.cols + "x" + this.rows
                + ", blocks=" + this.blocksWide() + "x" + this.blocksHigh()
                + ", facing=" + this.facing + ", tilt=" + this.tilt
                + ", members=" + this.members.size() + "}";
    }
}
