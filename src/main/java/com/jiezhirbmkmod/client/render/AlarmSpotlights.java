package com.jiezhirbmkmod.client.render;

import com.jiezhirbmkmod.RbmkMonitorMod;
import com.jiezhirbmkmod.api.ISpotLightSource;
import com.jiezhirbmkmod.block.BlockAlarmLight;
import com.jiezhirbmkmod.block.TileAlarmLight;
import com.jiezhirbmkmod.block.TileRbmkSiren;
import net.minecraft.block.state.IBlockState;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 聚光灯场：把世界里正在发光的方块实体整理成着色器可直接消费的一组 uniform 数据。
 *
 * <h3>整体思路</h3>
 * 光照每帧都要算，但"世界里有哪几盏灯"这件事变化很慢。所以本类把工作拆成两半：
 * <ol>
 *   <li><b>候选登记</b>：把 48 格半径内的区块分成 {@link #SCAN_SLICES} 片，每帧只走一片，
 *       轮转一圈后每个区块都被访问过。登记结果放在 {@link #candidates} 里（按坐标索引）。</li>
 *   <li><b>每帧挑选</b>：从候选表里筛出当前真正亮着的灯，用一个固定容量的
 *       <em>有序槽位表</em>（{@link #slots}，按到相机的距离升序）做 Top-K 插入。
 *       只保留最近的 {@link #MAX_LIGHTS} 盏，远处的自动出局。</li>
 * </ol>
 * 这样既不会每帧遍历整个加载世界，也不会每帧对一堆对象做全量排序。
 *
 * <h3>颜色处理</h3>
 * 不同颜色的灯如果直接把 0..255 喂给着色器，纯红和纯白的能量差三倍，
 * 换灯色时画面会忽明忽暗。这里按 Rec.709 的感知亮度算一个增益，
 * 把每种颜色都抬到大致相同的视觉强度，只保留色相差别（见 {@link #emitGeneric}）。
 */
public final class AlarmSpotlights {

    /** 着色器光源槽位数量；改动时必须同步 {@link DepthDebugPass} 的 uniform 声明与循环上限。 */
    public static final int MAX_LIGHTS = 32;

    private static final double SCAN_RADIUS = 56.0D;
    private static final double SCAN_RADIUS_SQ = SCAN_RADIUS * SCAN_RADIUS;
    /** 候选表分 6 片轮转，每帧只摸一片区块 */
    private static final int SCAN_SLICES = 6;
    /** 玩家挪动超过这个距离就立刻重扫（否则分片轮转期间会觉得"灯没跟上"） */
    private static final double RESCAN_MOVE_SQ = 4.0D;

    /** 亮度归一化目标：任何一种纯色都被抬到这个感知强度附近 */
    private static final float TARGET_LUMA = 1.55F;
    /** Rec.709 亮度权重 */
    private static final float LUMA_R = 0.2126F;
    private static final float LUMA_G = 0.7152F;
    private static final float LUMA_B = 0.0722F;

    private static final double MIN_CLEAR_DIST = 1.0D;
    private static final double PLANE_PUSH = 0.12D;

    // ------------------------------------------------------------------
    // 输出：连续 float 数组，布局与 {@code DepthDebugPass.uploadLights()} 的读取顺序一致
    // ------------------------------------------------------------------
    /** 每盏灯 3 个分量：世界坐标 */
    public final float[] pos = new float[MAX_LIGHTS * 3];
    /** 每盏灯 3 个分量：归一化的光锥轴 */
    public final float[] dir = new float[MAX_LIGHTS * 3];
    /** 每盏灯 3 个分量：按感知亮度归一化后的 RGB */
    public final float[] rgb = new float[MAX_LIGHTS * 3];
    /** 每盏灯 2 个分量：内锥 cos、外锥 cos */
    public final float[] cone = new float[MAX_LIGHTS * 2];
    /** 每盏灯 1 个分量：1 = 全向点光，0 = 定向锥光 */
    public final float[] omni = new float[MAX_LIGHTS];
    /** 每盏灯 1 个分量：有效射程 */
    public final float[] range = new float[MAX_LIGHTS];
    /** 每盏灯 4 个分量：遮挡半空间 (nx, ny, nz, d)，全 0 表示不裁剪 */
    public final float[] plane = new float[MAX_LIGHTS * 4];
    /** 本帧实际写入的槽位数 */
    public int count;

    // ------------------------------------------------------------------
    // 内部状态
    // ------------------------------------------------------------------
    /** 候选登记簿：坐标 → 光源；TreeMap 保证遍历顺序稳定，避免等距灯互抢槽位闪抖 */
    private final Map<BlockPos, TileEntity> candidates =
            new TreeMap<BlockPos, TileEntity>();
    /** 本帧按距离升序排列的槽位（下标 0 最近） */
    private final List<Slot> slots = new ArrayList<Slot>(MAX_LIGHTS);
    /** 槽位对象池，避免每帧 new */
    private final List<Slot> pool = new ArrayList<Slot>(MAX_LIGHTS);

    private World world;
    private int slice;
    private double scanX;
    private double scanZ;
    private double camX;
    private double camY;
    private double camZ;
    private String lastReport = "";

    /** 一个光源在本帧的完整描述；复用对象，字段每次覆盖 */
    private static final class Slot {
        TileEntity te;
        ISpotLightSource src;
        Vec3d pos;
        Vec3d dir;
        float r;
        float g;
        float b;
        float range;
        float cosInner;
        float cosOuter;
        float omni;
        float planeX;
        float planeY;
        float planeZ;
        float planeD;
        double distSq;

        void clear() {
            te = null;
            src = null;
            pos = null;
            dir = null;
            planeX = planeY = planeZ = planeD = 0.0F;
        }
    }

    /**
     * 每帧调用一次：先（按需）推进候选登记，再挑出最近的灯并写好输出数组。
     *
     * @param partialTicks 帧插值，灯片转角必须用它，否则旋转会一顿一顿
     */
    public void update(World w, double camX, double camY, double camZ, float partialTicks) {
        this.count = 0;
        this.slots.clear();
        this.camX = camX;
        this.camY = camY;
        this.camZ = camZ;

        if (w == null) {
            this.candidates.clear();
            this.world = null;
            return;
        }
        if (w != this.world) {
            this.world = w;
            this.candidates.clear();
            this.slice = 0;
            this.scanX = camX;
            this.scanZ = camZ;
        }
        double moved = (camX - this.scanX) * (camX - this.scanX)
                + (camZ - this.scanZ) * (camZ - this.scanZ);
        if (moved > RESCAN_MOVE_SQ) {
            this.candidates.clear();
            this.slice = 0;
            this.scanX = camX;
            this.scanZ = camZ;
        }
        scanOneSlice(w, camX, camY, camZ);
        prune();

        for (TileEntity te : this.candidates.values()) {
            if (te.isInvalid() || te.getWorld() != w) {
                continue;
            }
            if (!isLit(te, w)) {
                continue;
            }
            Slot slot = acquire();
            if (te instanceof TileAlarmLight) {
                IBlockState st = w.getBlockState(te.getPos());
                if (st.getBlock() instanceof BlockAlarmLight) {
                    Vec3i n = st.getValue(BlockAlarmLight.FACING).getDirectionVec();
                    Vec3d axis = new Vec3d(n.getX(), n.getY(), n.getZ());
                    if (fillAlarm(slot, (TileAlarmLight) te, w, axis, partialTicks, 0.0D)) {
                        insertOrdered(slot);
                    } else {
                        release(slot);
                    }
                    if (LightType.classify(axis).beamCount() > 1) {
                        Slot second = acquire();
                        if (fillAlarm(second, (TileAlarmLight) te, w, axis, partialTicks, 180.0D)) {
                            insertOrdered(second);
                        } else {
                            release(second);
                        }
                    }
                } else {
                    release(slot);
                }
            } else if (fillGeneric(slot, te)) {
                insertOrdered(slot);
            } else {
                release(slot);
            }
        }

        TileAlarmLight nearestAlarm = null;
        for (int i = 0; i < this.slots.size() && this.count < MAX_LIGHTS; i++) {
            Slot slot = this.slots.get(i);
            write(slot, this.count++);
            if (slot.te instanceof TileAlarmLight && nearestAlarm == null) {
                nearestAlarm = (TileAlarmLight) slot.te;
            }
        }
        // 归还本帧没用上的槽位（被 MAX_LIGHTS 截掉的）
        for (int i = this.slots.size() - 1; i >= MAX_LIGHTS; i--) {
            release(this.slots.get(i));
        }
        report(nearestAlarm);
    }

    /** 灯是否真的在发光：警报灯要查开关与颜色，第三方光源只查颜色。 */
    private boolean isLit(TileEntity te, World w) {
        if (te instanceof TileRbmkSiren) {
            TileRbmkSiren siren = (TileRbmkSiren) te;
            return !siren.usesJiezhiRenderer() && siren.activeLightColor() != 0;
        }
        if (!(te instanceof ISpotLightSource)) {
            return false;
        }
        if (((ISpotLightSource) te).getLightColor() == 0) {
            return false;
        }
        if (te instanceof TileAlarmLight) {
            BlockPos p = te.getPos();
            IBlockState st = w.getBlockState(p);
            if (!(st.getBlock() instanceof BlockAlarmLight)) {
                return false;
            }
            if (!st.getValue(BlockAlarmLight.ON).booleanValue()) {
                return false;
            }
            TileAlarmLight al = (TileAlarmLight) te;
            return al.usesSss();
        }
        return true;
    }

    /** 本帧只扫描一片区块，轮转推进。 */
    private void scanOneSlice(World w, double camX, double camY, double camZ) {
        int chunkRadius = (int) Math.ceil(SCAN_RADIUS / 16.0D);
        int centerX = floor(camX) >> 4;
        int centerZ = floor(camZ) >> 4;
        int span = chunkRadius * 2 + 1;
        int sliceSize = span * span / SCAN_SLICES + 1;
        int from = this.slice * sliceSize;
        int to = Math.min(from + sliceSize, span * span);

        for (int idx = from; idx < to; idx++) {
            int cx = centerX + (idx % span) - chunkRadius;
            int cz = centerZ + (idx / span) - chunkRadius;
            Chunk chunk;
            try {
                chunk = w.getChunk(cx, cz);
            } catch (Throwable ignored) {
                continue; // 区块正在卸载，跳过
            }
            if (chunk == null || chunk.isEmpty()) {
                continue;
            }
            for (TileEntity te : chunk.getTileEntityMap().values()) {
                if ((!(te instanceof ISpotLightSource) && !(te instanceof TileRbmkSiren)) || te.isInvalid()) {
                    continue;
                }
                if (te.getPos().distanceSq(camX, camY, camZ) <= SCAN_RADIUS_SQ) {
                    this.candidates.put(te.getPos(), te);
                } else {
                    this.candidates.remove(te.getPos());
                }
            }
        }
        this.slice = (this.slice + 1) % SCAN_SLICES;
    }

    /** 清掉已经失效、或者离得太远的登记项。 */
    private void prune() {
        Iterator<Map.Entry<BlockPos, TileEntity>> it = this.candidates.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<BlockPos, TileEntity> e = it.next();
            if (e.getValue().isInvalid()
                    || e.getKey().distanceSq(camX, camY, camZ) > SCAN_RADIUS_SQ) {
                it.remove();
            }
        }
    }

    /** 从对象池取一个空槽位。 */
    private Slot acquire() {
        Slot s = this.pool.isEmpty() ? new Slot() : this.pool.remove(this.pool.size() - 1);
        s.clear();
        return s;
    }

    private void release(Slot s) {
        s.clear();
        this.pool.add(s);
    }

    /** 公共字段：实体、距离、按感知亮度归一化后的 RGB。 */
    private boolean base(Slot slot, TileEntity te) {
        slot.te = te;
        slot.src = te instanceof ISpotLightSource ? (ISpotLightSource) te : null;
        slot.distSq = te.getPos().distanceSq(camX, camY, camZ);
        int argb = (te instanceof TileRbmkSiren ? ((TileRbmkSiren) te).activeLightColor()
                : slot.src.getLightColor()) & 0xFFFFFF;
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        float luma = LUMA_R * r + LUMA_G * g + LUMA_B * b;
        if (luma < 0.01F) {
            return false;
        }
        float gain = TARGET_LUMA / luma;
        slot.r = r * gain;
        slot.g = g * gain;
        slot.b = b * gain;
        return true;
    }

    /** 本模组旋转警示灯的一路定向光束。offsetDeg = 0 或 180，用于立杆对扫。 */
    private boolean fillAlarm(Slot slot, TileAlarmLight te, World w, Vec3d axis,
                              float partialTicks, double offsetDeg) {
        if (!base(slot, te)) {
            return false;
        }
        LightType type = LightType.classify(axis);
        if (type.wallMounted() && !WALL_MOUNT_SSS) {
            return false;
        }
        Vec3d u = AlarmBeam.perpendicular(axis);
        Vec3d v = axis.crossProduct(u);
        BlockPos p = te.getPos();
        float angle = te.angleDeg(partialTicks) + (float) offsetDeg;
        slot.pos = AlarmBeam.beamMouth(p, axis);
        slot.dir = AlarmBeam.beamWorldDir(axis, u, v, angle);
        slot.range = type.range();
        slot.cosInner = type.cosInner();
        slot.cosOuter = type.cosOuter();
        slot.omni = 0.0F;
        applyOcclusion(slot, w, p, type);
        return true;
    }

    /** 第三方点光源：统一按全向处理，不生成遮挡平面。 */
    private boolean fillGeneric(Slot slot, TileEntity te) {
        if (!base(slot, te)) {
            return false;
        }
        TileRbmkSiren siren = te instanceof TileRbmkSiren ? (TileRbmkSiren) te : null;
        Vec3d p = siren == null ? slot.src.getLightPos() : siren.getLightPos();
        if (p == null) {
            return false;
        }
        LightType type = siren == null ? slot.src.getLightType() : LightType.POINT;
        if (type == null) {
            type = LightType.POINT;
        }
        slot.pos = p;
        slot.dir = new Vec3d(0.0D, 1.0D, 0.0D); // 点光不用方向，给个占位
        slot.range = Math.max(0.5F, siren == null ? slot.src.getLightRange() : siren.getLightRange());
        slot.cosInner = type.cosInner();
        slot.cosOuter = type.cosOuter();
        slot.omni = type.omni() ? 1.0F : 0.0F;
        return true;
    }

    /** 挂壁灯是否参与屏幕空间光照（一行关掉即可彻底禁用挂壁灯 SSS）。 */
    private static final boolean WALL_MOUNT_SSS = true;

    /**
     * 沿光束方向打一条射线，把首次命中的竖直面记成一个软裁剪半空间。
     * 全向点光和挂壁灯不做这件事——它们的光本来就贴着表面铺开，硬加平面只会乱切。
     */
    private void applyOcclusion(Slot slot, World w, BlockPos self, LightType type) {
        if (type == LightType.POINT || type == LightType.BRACKET) {
            return;
        }
        Vec3d from = slot.pos.add(slot.dir.scale(0.05D));
        Vec3d to = slot.pos.add(slot.dir.scale(slot.range));
        for (int guard = 0; guard < 5; guard++) {
            RayTraceResult hit = w.rayTraceBlocks(from, to, false, true, false);
            if (hit == null || hit.typeOfHit != RayTraceResult.Type.BLOCK || hit.sideHit == null) {
                return;
            }
            BlockPos bp = hit.getBlockPos();
            IBlockState st = w.getBlockState(bp);
            boolean solid = st.getBlock().getCollisionBoundingBox(st, w, bp)
                    != net.minecraft.block.Block.NULL_AABB;
            boolean mine = self != null && self.equals(bp);
            boolean tooClose = from.distanceTo(hit.hitVec) < 0.5D;
            double hitDist = slot.pos.distanceTo(hit.hitVec);
            if (solid && !mine && !tooClose) {
                if (hitDist < MIN_CLEAR_DIST) {
                    return; // 贴在灯口上的方块不算遮挡，否则整束光会被自己掐掉
                }
                Vec3i n = hit.sideHit.getDirectionVec();
                if (st.isFullCube() && n.getY() == 0) {
                    slot.planeX = n.getX();
                    slot.planeY = n.getY();
                    slot.planeZ = n.getZ();
                    slot.planeD = (float) (n.getX() * hit.hitVec.x + n.getY() * hit.hitVec.y
                            + n.getZ() * hit.hitVec.z + PLANE_PUSH);
                }
                return;
            }
            from = hit.hitVec.add(slot.dir.scale(0.05D));
            if (from.distanceTo(to) < 0.10D) {
                return;
            }
        }
    }

    /**
     * 按到相机的距离把一个槽位插进有序表（升序，最远的在末尾）。
     * 表满时：只有比当前最远的灯更近才会挤掉它。
     */
    private void insertOrdered(Slot candidate) {
        int at = this.slots.size();
        for (int i = 0; i < this.slots.size(); i++) {
            if (this.slots.get(i).distSq > candidate.distSq) {
                at = i;
                break;
            }
        }
        if (at >= MAX_LIGHTS) {
            release(candidate);
            return;
        }
        this.slots.add(at, candidate);
        if (this.slots.size() > MAX_LIGHTS) {
            release(this.slots.remove(this.slots.size() - 1));
        }
    }

    /** 把槽位内容写进第 index 个 uniform 槽。 */
    private void write(Slot s, int index) {
        int i3 = index * 3;
        this.pos[i3] = (float) s.pos.x;
        this.pos[i3 + 1] = (float) s.pos.y;
        this.pos[i3 + 2] = (float) s.pos.z;
        this.dir[i3] = (float) s.dir.x;
        this.dir[i3 + 1] = (float) s.dir.y;
        this.dir[i3 + 2] = (float) s.dir.z;
        this.rgb[i3] = s.r;
        this.rgb[i3 + 1] = s.g;
        this.rgb[i3 + 2] = s.b;
        this.cone[index * 2] = s.cosInner;
        this.cone[index * 2 + 1] = s.cosOuter;
        this.omni[index] = s.omni;
        this.range[index] = s.range;
        int i4 = index * 4;
        this.plane[i4] = s.planeX;
        this.plane[i4 + 1] = s.planeY;
        this.plane[i4 + 2] = s.planeZ;
        this.plane[i4 + 3] = s.planeD;
    }

    /** 只在"有没有光源"变化时打一行日志。 */
    private void report(TileAlarmLight nearest) {
        String now = nearest == null
                ? (this.count == 0 ? "0" : this.count + "x点光源")
                : this.candidates.size() + "@" + nearest.getPos();
        if (now.equals(this.lastReport)) {
            return;
        }
        this.lastReport = now;
        if (this.count == 0) {
            RbmkMonitorMod.warn("[SSS] 附近没有正在发光的光源，本帧不叠加光照"
                    + "（检查灯的开关状态与颜色是否为黑）。");
        }
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
