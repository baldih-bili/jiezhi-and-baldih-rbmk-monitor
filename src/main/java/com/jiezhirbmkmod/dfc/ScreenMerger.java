package com.jiezhirbmkmod.dfc;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;

import com.jiezhirbmkmod.block.BlockRbmkScreen;
import com.jiezhirbmkmod.block.ScreenMultiblock;
import com.jiezhirbmkmod.block.TileRbmkMonitorScreen;

/**
 * v18.5 多屏拼接的合并/解散核心逻辑（服务端）。
 *
 * <p>规则（与需求一致）：</p>
 * <ul>
 *   <li>基础单元是一个 4×3 屏幕（12 块），只有<b>最普通的监视屏</b>能参与拼接；
 *       媒体屏 / PPT 屏 / 终端屏 / 真实屏一律拒绝。</li>
 *   <li>整面墙必须同 facing、同 tilt；结构必须完整（12 个零件齐全）。</li>
 *   <li>行列都用<b>模块数</b>计算，最多 4×4 个模块（物理 16×12 方块）。</li>
 *   <li>主控 = 包围盒左上角模块（按 facing 的 right 轴 / UP 轴归一化），
 *       确定性，重启不变。</li>
 * </ul>
 */
public final class ScreenMerger {

    private ScreenMerger() {
    }

    /** 操作结果：是否成功 + 给玩家的提示。 */
    public static final class Result {
        public final boolean ok;
        public final String message;

        Result(boolean ok, String message) {
            this.ok = ok;
            this.message = message;
        }

        public static Result ok(String msg) {
            return new Result(true, msg);
        }

        public static Result fail(String msg) {
            return new Result(false, msg);
        }
    }

    // ==================================================================
    // 对外入口
    // ==================================================================

    /**
     * 智能合并：目标可以是「终端屏」（扫描它四周相邻的基础屏），
     * 也可以直接是一块普通监视屏。
     */
    public static Result mergeSmart(World world, BlockPos anyPos, EntityPlayer player) {
        try {
            if (world == null || anyPos == null || world.isRemote) {
                return Result.fail("只能在服务端执行");
            }
            BlockPos controller = ScreenMultiblock.findController(world, anyPos);
            if (controller == null) {
                return Result.fail("这里不是屏幕");
            }
            boolean terminal = world.getBlockState(controller).getBlock()
                    instanceof com.jiezhirbmkmod.block.BlockRbmkTermScreen;
            List<BlockPos> seeds = new ArrayList<BlockPos>();
            if (terminal) {
                IBlockState st = world.getBlockState(controller);
                EnumFacing facing = st.getValue(BlockRbmkScreen.FACING);
                EnumFacing right = ScreenStructure.rightOf(facing);
                BlockPos[] around = new BlockPos[]{
                        controller.offset(right, ScreenStructure.COLS),
                        controller.offset(right, -ScreenStructure.COLS),
                        controller.offset(EnumFacing.UP, ScreenStructure.ROWS),
                        controller.offset(EnumFacing.UP, -ScreenStructure.ROWS)
                };
                for (BlockPos p : around) {
                    if (isJoinable(world, p, facing, tiltOf(world, controller))) {
                        seeds.add(p);
                    }
                }
                if (seeds.isEmpty()) {
                    return Result.fail("终端四周没有可合并的 4×3 显示屏");
                }
            } else {
                seeds.add(controller);
            }
            return mergeFromSeeds(world, seeds, player);
        } catch (Throwable t) {
            return Result.fail("合并失败：" + t.getClass().getSimpleName());
        }
    }

    /** 解散：目标是终端时，拆掉它四周所有已合并矩阵；是屏幕时拆掉自己所在的。 */
    public static Result dissolveSmart(World world, BlockPos anyPos, EntityPlayer player) {
        try {
            if (world == null || anyPos == null || world.isRemote) {
                return Result.fail("只能在服务端执行");
            }
            BlockPos controller = ScreenMultiblock.findController(world, anyPos);
            if (controller == null) {
                return Result.fail("这里不是屏幕");
            }
            ScreenMergeRegistry reg = ScreenMergeRegistry.get(world);
            if (reg == null) {
                return Result.fail("拼接表不可用");
            }
            List<Long> targets = new ArrayList<Long>();
            ScreenMatrix own = reg.matrixAt(controller);
            if (own != null) {
                targets.add(Long.valueOf(own.id));
            } else {
                // 终端本身不在矩阵里：拆掉四周所有矩阵
                IBlockState st = world.getBlockState(controller);
                EnumFacing facing = st.getValue(BlockRbmkScreen.FACING);
                EnumFacing right = ScreenStructure.rightOf(facing);
                BlockPos[] around = new BlockPos[]{
                        controller.offset(right, ScreenStructure.COLS),
                        controller.offset(right, -ScreenStructure.COLS),
                        controller.offset(EnumFacing.UP, ScreenStructure.ROWS),
                        controller.offset(EnumFacing.UP, -ScreenStructure.ROWS)
                };
                for (BlockPos p : around) {
                    ScreenMatrix m = reg.matrixAt(ScreenMultiblock.findController(world, p));
                    if (m != null && !targets.contains(Long.valueOf(m.id))) {
                        targets.add(Long.valueOf(m.id));
                    }
                }
            }
            if (targets.isEmpty()) {
                return Result.fail("当前没有已合并的屏幕");
            }
            int n = 0;
            for (Long id : targets) {
                n += dissolveMatrix(world, reg, id.longValue());
            }
            return Result.ok("已断开 " + n + " 块屏，恢复为独立 4×3");
        } catch (Throwable t) {
            return Result.fail("断开失败：" + t.getClass().getSimpleName());
        }
    }

    // ==================================================================
    // 合并
    // ==================================================================

    private static Result mergeFromSeeds(World world, List<BlockPos> seeds, EntityPlayer player) {
        ScreenMergeRegistry reg = ScreenMergeRegistry.get(world);
        if (reg == null) {
            return Result.fail("拼接表不可用");
        }

        BlockPos first = seeds.get(0);
        IBlockState firstState = world.getBlockState(first);
        EnumFacing facing = firstState.getValue(BlockRbmkScreen.FACING);
        int tilt = tiltOf(world, first);
        if (tilt < 0) {
            return Result.fail("目标屏状态异常");
        }

        EnumFacing right = ScreenStructure.rightOf(facing);

        // 以第一个种子为原点建相对网格（单位：模块）
        Map<BlockPos, int[]> grid = new LinkedHashMap<BlockPos, int[]>();
        Deque<BlockPos> queue = new ArrayDeque<BlockPos>();
        for (BlockPos s : seeds) {
            if (s != null && !grid.containsKey(s) && isJoinable(world, s, facing, tilt)) {
                grid.put(s, new int[]{0, 0});
                queue.add(s);
            }
        }
        if (grid.isEmpty()) {
            return Result.fail("没有可合并的 4×3 显示屏");
        }

        while (!queue.isEmpty()) {
            BlockPos cur = queue.poll();
            BlockPos[] nb = new BlockPos[]{
                    cur.offset(right, ScreenStructure.COLS),
                    cur.offset(right, -ScreenStructure.COLS),
                    cur.offset(EnumFacing.UP, ScreenStructure.ROWS),
                    cur.offset(EnumFacing.UP, -ScreenStructure.ROWS)
            };
            for (BlockPos p : nb) {
                if (p == null || grid.containsKey(p)) {
                    continue;
                }
                if (!isJoinable(world, p, facing, tilt)) {
                    continue;
                }
                int[] rel = relativeGrid(first, p, right);
                if (rel == null) {
                    continue;
                }
                grid.put(p, rel);
                queue.add(p);
            }
        }

        // 包围盒 + 孔洞检查
        int minGx = Integer.MAX_VALUE, maxGx = Integer.MIN_VALUE;
        int minGy = Integer.MAX_VALUE, maxGy = Integer.MIN_VALUE;
        for (int[] rel : grid.values()) {
            minGx = Math.min(minGx, rel[0]);
            maxGx = Math.max(maxGx, rel[0]);
            minGy = Math.min(minGy, rel[1]);
            maxGy = Math.max(maxGy, rel[1]);
        }
        int cols = maxGx - minGx + 1;
        int rows = maxGy - minGy + 1;
        if (cols <= 0 || rows <= 0) {
            return Result.fail("无法计算拼接尺寸");
        }
        if (cols > ScreenMatrix.MAX_MODULES || rows > ScreenMatrix.MAX_MODULES) {
            return Result.fail("拼接后为 " + cols + "×" + rows + " 个模块，超过上限 "
                    + ScreenMatrix.MAX_MODULES + "×" + ScreenMatrix.MAX_MODULES);
        }
        if (cols * rows != grid.size()) {
            return Result.fail("拼接区域不连续（中间缺屏）");
        }

        // 归一化：左上角 = (0,0)
        long id = reg.allocateId();
        ScreenMatrix matrix = new ScreenMatrix(id);
        matrix.cols = cols;
        matrix.rows = rows;
        matrix.facing = facing;
        matrix.tilt = tilt;

        BlockPos masterPos = null;
        Map<BlockPos, int[]> normalized = new LinkedHashMap<BlockPos, int[]>();
        for (Map.Entry<BlockPos, int[]> e : grid.entrySet()) {
            int gx = e.getValue()[0] - minGx;
            int gy = e.getValue()[1] - minGy;
            normalized.put(e.getKey(), new int[]{gx, gy});
            if (gx == 0 && gy == 0) {
                masterPos = e.getKey();
            }
        }
        if (masterPos == null) {
            return Result.fail("主控选举失败");
        }
        matrix.master = masterPos;
        matrix.members.addAll(normalized.keySet());

        // 写回每块屏
        for (Map.Entry<BlockPos, int[]> e : normalized.entrySet()) {
            BlockPos p = e.getKey();
            int gx = e.getValue()[0];
            int gy = e.getValue()[1];
            TileEntity te = world.getTileEntity(p);
            if (!(te instanceof TileRbmkMonitorScreen)) {
                continue;
            }
            TileRbmkMonitorScreen tile = (TileRbmkMonitorScreen) te;
            tile.applyMerge(id, p.equals(masterPos), gx, gy, cols, rows, masterPos);
            notify(world, p);
        }

        reg.put(matrix);
        if (player != null) {
            player.sendStatusMessage(new TextComponentString(TextFormatting.AQUA
                    + "[jiezhirbmkmod] 已合并 " + cols + "×" + rows + " 个模块（"
                    + matrix.blocksWide() + "×" + matrix.blocksHigh() + " 方块），主控在 "
                    + masterPos.getX() + " " + masterPos.getY() + " " + masterPos.getZ()), false);
        }
        return Result.ok("merged " + cols + "x" + rows);
    }

    // ==================================================================
    // 解散
    // ==================================================================

    private static int dissolveMatrix(World world, ScreenMergeRegistry reg, long id) {
        ScreenMatrix m = reg.byId(id);
        if (m == null) {
            return 0;
        }
        int n = 0;
        for (BlockPos p : new ArrayList<BlockPos>(m.members)) {
            TileEntity te = world.getTileEntity(p);
            if (te instanceof TileRbmkMonitorScreen) {
                ((TileRbmkMonitorScreen) te).clearMerge();
                notify(world, p);
                ++n;
            }
        }
        reg.remove(id);
        return n;
    }

    /** 敲碎任意一块时调用：把它所在的矩阵整个解散。 */
    public static void onBlockBroken(World world, BlockPos anyPos) {
        try {
            if (world == null || world.isRemote || anyPos == null) {
                return;
            }
            ScreenMergeRegistry reg = ScreenMergeRegistry.get(world);
            if (reg == null) {
                return;
            }
            BlockPos controller = ScreenMultiblock.findController(world, anyPos);
            ScreenMatrix m = reg.matrixAt(controller != null ? controller : anyPos);
            if (m != null) {
                int n = dissolveMatrix(world, reg, m.id);
                com.jiezhirbmkmod.RbmkMonitorMod.warn(
                        "[ScreenMerger] 结构被破坏，解散矩阵 {}（{} 块）", Long.valueOf(m.id), Integer.valueOf(n));
            }
        } catch (Throwable ignored) {
            // 拆方块时的任何异常都不许抛到主线程
        }
    }

    // ==================================================================
    // 工具
    // ==================================================================

    private static boolean isJoinable(World world, BlockPos controller, EnumFacing facing, int tilt) {
        if (controller == null || !world.isBlockLoaded(controller)) {
            return false;
        }
        IBlockState st = world.getBlockState(controller);
        Block block = st.getBlock();
        if (!(block instanceof BlockRbmkScreen)) {
            return false;
        }
        // 只认最普通的监视屏：媒体 / PPT / 终端 / 真实屏都是子类，这里排掉
        if (block.getClass() != BlockRbmkScreen.class) {
            return false;
        }
        EnumFacing actualFacing;
        try {
            actualFacing = (EnumFacing) st.getValue(BlockRbmkScreen.FACING);
        } catch (Throwable t) {
            return false;   // 没有 FACING 属性的方块直接不参与拼接
        }
        if (actualFacing != facing) {
            return false;
        }
        TileEntity te = world.getTileEntity(controller);
        if (te == null || te.getClass() != TileRbmkMonitorScreen.class) {
            return false;
        }
        TileRbmkMonitorScreen tile = (TileRbmkMonitorScreen) te;
        if (tile.isMerged()) {
            return false;
        }
        if (tile.getTilt() != tilt) {
            return false;
        }
        if (!ScreenMultiblock.structureIntact(world, controller, facing)) {
            return false;
        }
        return ScreenMultiblock.countParts(world, controller, facing) == ScreenStructure.PARTS;
    }

    private static int tiltOf(World world, BlockPos controller) {
        TileEntity te = world.getTileEntity(controller);
        return te instanceof TileRbmkMonitorScreen ? ((TileRbmkMonitorScreen) te).getTilt() : -1;
    }

    /** 相对第一个种子的模块坐标；计算不整除时返回 null。 */
    private static int[] relativeGrid(BlockPos origin, BlockPos p, EnumFacing right) {
        int dx = p.getX() - origin.getX();
        int dy = p.getY() - origin.getY();
        int dz = p.getZ() - origin.getZ();
        int rx = dx * right.getXOffset() + dz * right.getZOffset();
        if (rx % ScreenStructure.COLS != 0) {
            return null;
        }
        int row = -dy;
        if (row % ScreenStructure.ROWS != 0) {
            return null;
        }
        return new int[]{rx / ScreenStructure.COLS, row / ScreenStructure.ROWS};
    }

    private static void notify(World world, BlockPos p) {
        try {
            IBlockState st = world.getBlockState(p);
            world.notifyBlockUpdate(p, st, st, 3);
            TileEntity te = world.getTileEntity(p);
            if (te != null) {
                te.markDirty();
            }
        } catch (Throwable ignored) {
        }
    }
}
