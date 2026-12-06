package com.jiezhirbmkmod.client.render;

import com.jiezhirbmkmod.RbmkMonitorMod;
import com.jiezhirbmkmod.api.ISpotLightSource;
import com.jiezhirbmkmod.block.BlockAlarmLight;
import com.jiezhirbmkmod.block.TileAlarmLight;
import net.minecraft.block.state.IBlockState;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.world.World;
import net.minecraft.world.chunk.Chunk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 屏幕空间聚光灯（SSS）的光源收集器：把世界里<b>真的在转、真的亮着</b>的
 * {@link TileAlarmLight} 以及任何实现 {@link ISpotLightSource} 的第三方方块实体，
 * 变成着色器能用的 uniform 数组。
 *
 * <h3>为什么不是"每帧扫一遍世界找灯"</h3>
 * 每帧遍历 64 格内所有区块的方块实体表，在 HBM 这种整合包里是几千次 map 迭代 ——
 * 60fps 下就是每秒十几万次，纯属自杀。这里分两层：
 * <ul>
 *   <li><b>候选表</b>：每 {@link #RESCAN_FRAMES} 帧、或玩家移动超过 {@link #RESCAN_MOVE} 格、
 *       或换了世界，才重新扫一遍 9×9 个区块的 {@code getTileEntityMap()}，
 *       把 64 格内的光源缓存成 {@link #lamps}；</li>
 *   <li><b>每帧</b>：只遍历这个小缓存，读方块状态判开关、算转角、按距离排序。</li>
 * </ul>
 *
 * <h3>★ v18.7.0：8 → 32 路光源 + 开放 API</h3>
 * 32 路 = 最多 16 盏挂壁灯 / 32 盏立杆灯 / 任意第三方 {@link ISpotLightSource} 点光源。
 * 每帧按<b>玩家距离升序</b>取最近 32 路，远处的灯自动让位。扫描逻辑从"只认警示灯"
 * 改为遍历 {@code Chunk#getTileEntityMap()} 中所有 {@link ISpotLightSource} 实现者。
 *
 * <h3>亮度为什么按颜色归一化</h3>
 * 按最大分量归一化到 {@link #PEAK}：红 {@code 0xFF0000} 与白 {@code 0xFFFFFF} 的峰值
 * 都是 {@code PEAK}，只有色相不同 —— 换什么颜色的灯都不会突然刺眼或看不见。
 */
public final class AlarmSpotlights {

    /**
     * 着色器里 {@code uLightPos[N]} 的长度，两边必须一致。
     *
     * <h3>★ v5.2.0：4 → 8；★ v18.7.0：8 → 32</h3>
     * 32 路 = 最多 16 盏挂壁灯 / 32 盏立杆灯 / 任意第三方 {@link ISpotLightSource} 点光源。
     * 片元着色器里 {@code MAX_LIGHTS} 次循环每像素都要跑，所以有"按玩家距离取最近 32 个"的
     * 截断逻辑 —— 离得远的灯权重本来就低，跳过不影响画面。
     *
     * <p>★ 改这个数必须同步三处：本常量、{@link DepthDebugPass} 的 {@code uniform ... [N]}
     * 声明、以及那个 {@code for (int i = 0; i < N; i++)} 循环上限。
     * Java 侧的 {@code pos/dir/rgb/cone/omni/range/plane} 数组都由本常量算长度，会自动跟随。
     * （{@code uniform vec4[N]} 每个占 1 个 uniform slot，32×5=160，桌面 GPU 的
     *  {@code MAX_FRAGMENT_UNIFORM_VECTORS} 通常 &ge; 1024，安全。）</p>
     */
    public static final int MAX_LIGHTS = 32;

    /** 搜索半径（格） */
    private static final double SCAN_RADIUS = 64.0D;
    private static final double SCAN_RADIUS_SQ = SCAN_RADIUS * SCAN_RADIUS;
    /** 候选表重扫间隔（帧）；40 帧 ≈ 0.66 秒 */
    private static final int RESCAN_FRAMES = 40;
    /** 玩家移动超过这个距离就提前重扫（走路时不至于 0.6 秒才发现新灯） */
    private static final double RESCAN_MOVE = 2.0D;

    /** 归一化后的峰值亮度 */
    private static final float PEAK = 1.8F;

    /** 挂壁灯是否参与屏幕空间光照（兜底开关，改一行即可彻底关掉挂壁灯 SSS） */
    private static final boolean WALL_MOUNT_SSS = true;

    /** 近距命中阈值（格）：锥轴射出去不到这个距离就撞到方块时，走"近距特殊处理" */
    private static final double MIN_CLEAR_DIST = 1.0D;
    /** 近距命中时端盖平面至少推到灯口外多远 */
    private static final double WALL_CAP_MIN = 1.5D;
    /** 端盖平面沿光束方向外推的距离 */
    private static final double CAP_PUSH = 0.02D;
    /** 裁剪平面沿法线向外推的距离 */
    private static final double PLANE_PUSH = 0.10D;

    // ---- 输出（复用同一组数组，绝不每帧 new）----
    /** xyz × {@link #MAX_LIGHTS} */
    public final float[] pos = new float[MAX_LIGHTS * 3];
    /** 已归一化的方向 × {@link #MAX_LIGHTS} */
    public final float[] dir = new float[MAX_LIGHTS * 3];
    /** rgb（已含归一化增益）× {@link #MAX_LIGHTS} */
    public final float[] rgb = new float[MAX_LIGHTS * 3];
    /** cosInner, cosOuter × {@link #MAX_LIGHTS} */
    public final float[] cone = new float[MAX_LIGHTS * 2];
    /**
     * 全向标志 × {@link #MAX_LIGHTS}：1 = 点光源（{@link LightType#SIGN}），
     * 着色器据此把锥体判定 {@code spot} 恒置 1，只剩距离衰减。
     */
    public final float[] omni = new float[MAX_LIGHTS];
    /** 射程 × {@link #MAX_LIGHTS} */
    public final float[] range = new float[MAX_LIGHTS];
    /**
     * 遮挡平面 × {@link #MAX_LIGHTS} = {@code vec4(nx, ny, nz, d)}，
     * <b>全 0 = 不裁</b>（射线没打到东西），因为 {@code dot(0, P) - 0 == 0} 自失效。
     */
    public final float[] plane = new float[MAX_LIGHTS * 4];
    /** 本帧有效光源数（0 = 附近没有开着的光源） */
    public int count;

    /** 候选光源缓存（只在重扫时改动；v18.7.0 起装所有 ISpotLightSource） */
    private final List<TileEntity> lamps = new ArrayList<TileEntity>();
    private final List<TileEntity> scratch = new ArrayList<TileEntity>();
    /** 每帧"过滤 + 按距离排序"后的待发光源（复用，不每帧 new） */
    private final List<TileEntity> frame = new ArrayList<TileEntity>();

    private World scannedWorld;
    private int rescanTimer;
    private double scanX;
    private double scanY;
    private double scanZ;
    private double camX;
    private double camY;
    private double camZ;

    /**
     * 按玩家距离升序的比较器 —— "最近 32 个"的稳定排序。
     * 距离并列时按坐标 tie-break，避免两盏等距的灯每帧互抢槽位、光斑跟着抖。
     */
    private final Comparator<TileEntity> distanceOrder = new Comparator<TileEntity>() {
        @Override
        public int compare(TileEntity a, TileEntity b) {
            double da = a.getPos().distanceSq(camX, camY, camZ);
            double db = b.getPos().distanceSq(camX, camY, camZ);
            if (da < db) {
                return -1;
            }
            if (da > db) {
                return 1;
            }
            return a.getPos().compareTo(b.getPos());
        }
    };

    /** 日志节流：只在"有没有光源"变化时打一行 */
    private String lastReport = "";

    /**
     * 每帧调一次：刷新候选表（按需）并填充本帧的光源数组。
     *
     * @param partialTicks 帧插值，转角必须用它，否则 20Hz 的转速看起来一顿一顿
     */
    public void update(World world, double camX, double camY, double camZ, float partialTicks) {
        this.count = 0;
        if (world == null) {
            this.lamps.clear();
            this.frame.clear();
            this.scannedWorld = null;
            return;
        }
        maybeRescan(world, camX, camY, camZ);

        // ---- 每帧：过滤掉关着 / 已失效 / 不再是本世界的，然后按距离升序 ----
        this.camX = camX;
        this.camY = camY;
        this.camZ = camZ;
        this.frame.clear();
        for (int i = 0; i < this.lamps.size(); i++) {
            TileEntity te = this.lamps.get(i);
            if (te == null || te.isInvalid() || te.getWorld() != world) {
                continue;
            }
            if (!(te instanceof ISpotLightSource)) {
                continue;
            }
            if (te instanceof TileAlarmLight) {
                // 警报灯多一道门槛：必须是"真的开着"的警报灯，且颜色非全黑、走 SSS 路径
                TileAlarmLight al = (TileAlarmLight) te;
                BlockPos p = al.getPos();
                IBlockState state = world.getBlockState(p);
                if (!(state.getBlock() instanceof BlockAlarmLight)) {
                    continue;
                }
                if (!state.getValue(BlockAlarmLight.ON).booleanValue()) {
                    continue;
                }
                if (al.getColor() == 0) {
                    continue; // 全黑 = 没有可见光，别浪费一个槽位
                }
                // 指定走几何锥体的灯不许占 SSS 槽位
                if (!al.usesSss()) {
                    continue;
                }
            }
            this.frame.add(te);
        }
        // ★ v18.7.0：distanceSq 升序，最近的最先占槽位；超出 MAX_LIGHTS 的被静默截掉
        Collections.sort(this.frame, this.distanceOrder);

        TileAlarmLight nearestAlarm = null;
        for (int i = 0; i < this.frame.size() && this.count < MAX_LIGHTS; i++) {
            TileEntity te = this.frame.get(i);
            if (te instanceof TileAlarmLight) {
                TileAlarmLight al = (TileAlarmLight) te;
                if (nearestAlarm == null) {
                    nearestAlarm = al;
                }
                emit(al, world, partialTicks);
            } else {
                emitGeneric((ISpotLightSource) te);
            }
        }
        report(nearestAlarm, world);
    }

    // ------------------------------------------------------------------
    // 候选表
    // ------------------------------------------------------------------

    private void maybeRescan(World world, double camX, double camY, double camZ) {
        boolean moved = (camX - this.scanX) * (camX - this.scanX)
                + (camZ - this.scanZ) * (camZ - this.scanZ) > RESCAN_MOVE * RESCAN_MOVE;
        if (world == this.scannedWorld && !moved && --this.rescanTimer > 0) {
            return;
        }
        rescan(world, camX, camY, camZ);
    }

    /**
     * 重扫 64 格内的区块，缓存所有实现了 {@link ISpotLightSource} 的方块实体。
     *
     * <p>用 {@code Chunk#getTileEntityMap()} 而不是 {@code world.loadedTileEntityList}：
     * 后者是整个维度所有已加载的方块实体（HBM 整合包里轻松上万），
     * 而我们只关心 9×9 区块里的那一点点。</p>
     */
    private void rescan(World world, double camX, double camY, double camZ) {
        this.scannedWorld = world;
        this.rescanTimer = RESCAN_FRAMES;
        this.scanX = camX;
        this.scanY = camY;
        this.scanZ = camZ;

        this.scratch.clear();
        int chunkRadius = (int) Math.ceil(SCAN_RADIUS / 16.0D);
        int centerX = floor(camX) >> 4;
        int centerZ = floor(camZ) >> 4;
        for (int dx = -chunkRadius; dx <= chunkRadius; dx++) {
            for (int dz = -chunkRadius; dz <= chunkRadius; dz++) {
                int cx = centerX + dx;
                int cz = centerZ + dz;
                Chunk chunk;
                try {
                    chunk = world.getChunk(cx, cz);
                } catch (Throwable ignored) {
                    // 区块正好在卸载 / 维度切换的瞬间，跳过这一块
                    continue;
                }
                if (chunk == null || chunk.isEmpty()) {
                    continue;
                }
                for (TileEntity te : chunk.getTileEntityMap().values()) {
                    // ★ v18.7.0：不再只认 TileAlarmLight —— 任何 ISpotLightSource 都收集
                    if (!(te instanceof ISpotLightSource) || te.isInvalid()) {
                        continue;
                    }
                    double d = te.getPos().distanceSq(camX, camY, camZ);
                    if (d <= SCAN_RADIUS_SQ) {
                        this.scratch.add(te);
                    }
                }
            }
        }
        this.lamps.clear();
        this.lamps.addAll(this.scratch);

        // 稳定排序只是让"最近 32 个"在距离并列时跨帧选到同一批，避免互抢槽位闪抖
        Collections.sort(this.lamps, new Comparator<TileEntity>() {
            @Override
            public int compare(TileEntity a, TileEntity b) {
                return a.getPos().compareTo(b.getPos());
            }
        });
    }

    // ------------------------------------------------------------------
    // 单盏警报灯 → 1~2 条光束（条数由 LightType 决定）
    // ------------------------------------------------------------------

    private void emit(TileAlarmLight te, World world, float partialTicks) {
        BlockPos p = te.getPos();
        IBlockState state = world.getBlockState(p);
        if (!(state.getBlock() instanceof BlockAlarmLight)) {
            return;
        }
        // 正交基与 TESR 完全同源（AlarmBeam）：axis = 灯口朝外，u/v 是径向
        Vec3i n = state.getValue(BlockAlarmLight.FACING).getDirectionVec();
        Vec3d axis = new Vec3d(n.getX(), n.getY(), n.getZ());
        Vec3d u = AlarmBeam.perpendicular(axis);
        Vec3d v = axis.crossProduct(u);

        Vec3d mouth = AlarmBeam.beamMouth(p, axis);

        int argb = te.getColor() & 0xFFFFFF;
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float blue = (argb & 0xFF) / 255.0F;
        float peak = Math.max(r, Math.max(g, blue));
        float gain = peak < 0.02F ? 0.0F : PEAK / peak;

        float angle = te.angleDeg(partialTicks);
        LightType type = LightType.classify(axis);
        if (type.wallMounted() && !WALL_MOUNT_SSS) {
            return;                      // 兜底开关：挂壁灯完全不传光源
        }
        final int beams = type.beamCount();
        final float cosInner = type.cosInner();
        final float cosOuter = type.cosOuter();
        final float range = type.range();
        for (int b = 0; b < beams && this.count < MAX_LIGHTS; b++) {
            Vec3d d = AlarmBeam.beamWorldDir(axis, u, v, angle + 180.0D * b);
            int slot = this.count;
            // trace 在写 pos/dir/rgb 之前调：它可能改写 this.range[slot] 与遮挡平面
            trace(world, mouth, d, p, slot, range, type);
            int s = slot * 3;
            this.pos[s] = (float) mouth.x;
            this.pos[s + 1] = (float) mouth.y;
            this.pos[s + 2] = (float) mouth.z;
            this.dir[s] = (float) d.x;
            this.dir[s + 1] = (float) d.y;
            this.dir[s + 2] = (float) d.z;
            this.rgb[s] = r * gain;
            this.rgb[s + 1] = g * gain;
            this.rgb[s + 2] = blue * gain;
            this.cone[slot * 2] = cosInner;
            this.cone[slot * 2 + 1] = cosOuter;
            this.omni[slot] = 0.0F;   // 警报灯是定向光，走锥体判定
            this.count++;
        }
    }

    /**
     * 通用点光源发射器（v18.7.0）：任何实现了 {@link ISpotLightSource} 的第三方方块实体。
     *
     * <p>统一按<b>点光</b>处理：不生成遮挡平面（{@code plane} 全 0 = 不裁）、
     * 不做锥体判定（{@code omni = 1}），只按距离衰减、再按 {@code getLightRange()} 削尾。
     * 方向占位成 {@code (0,1,0)} —— 点光源根本用不到它。</p>
     */
    private void emitGeneric(ISpotLightSource src) {
        if (this.count >= MAX_LIGHTS) {
            return;
        }
        Vec3d p = src.getLightPos();
        if (p == null) {
            return;
        }
        int argb = src.getLightColor() & 0xFFFFFF;
        if (argb == 0) {
            return; // 全黑 = 无可见光
        }
        float r = ((argb >> 16) & 0xFF) / 255.0F;
        float g = ((argb >> 8) & 0xFF) / 255.0F;
        float b = (argb & 0xFF) / 255.0F;
        float peak = Math.max(r, Math.max(g, b));
        float gain = peak < 0.02F ? 0.0F : PEAK / peak;
        if (gain == 0.0F) {
            return;
        }

        LightType type = src.getLightType();
        if (type == null) {
            type = LightType.SIGN; // 没给类型 → 最保守的点光
        }
        int slot = this.count;
        int base = slot * 4;
        this.plane[base] = 0.0F;
        this.plane[base + 1] = 0.0F;
        this.plane[base + 2] = 0.0F;
        this.plane[base + 3] = 0.0F;
        this.range[slot] = src.getLightRange();

        int s = slot * 3;
        this.pos[s] = (float) p.x;
        this.pos[s + 1] = (float) p.y;
        this.pos[s + 2] = (float) p.z;
        this.dir[s] = 0.0F;       // 点光用不到方向，占位
        this.dir[s + 1] = 1.0F;
        this.dir[s + 2] = 0.0F;
        this.rgb[s] = r * gain;
        this.rgb[s + 1] = g * gain;
        this.rgb[s + 2] = b * gain;
        this.cone[slot * 2] = type.cosInner();
        this.cone[slot * 2 + 1] = type.cosOuter();
        this.omni[slot] = type.omni() ? 1.0F : 0.0F;
        this.count++;
    }

    /**
     * 沿光束打一条体素射线，用命中结果生成<b>遮挡半空间</b>（<b>不改射程</b>）。
     *
     * <p>只有满方块的竖直面才生成平面；点光源（SIGN）与挂壁灯（WALL）不打射线、
     * 不生成任何裁剪平面 —— 深度测试已经保证被挡的像素画不出来，半空间平面只会乱切。</p>
     */
    private void trace(World world, Vec3d mouth, Vec3d dir, BlockPos selfPos,
                       int slot, float range, LightType type) {
        int base = slot * 4;
        this.plane[base] = 0.0F;
        this.plane[base + 1] = 0.0F;
        this.plane[base + 2] = 0.0F;
        this.plane[base + 3] = 0.0F;
        this.range[slot] = range;

        // ★ v18.7.0：点光源（SIGN）不打射线、不生成裁剪平面。
        if (type == LightType.SIGN) {
            return;
        }
        // ★ v5.5.6：挂壁灯彻底不打射线、不生成裁剪平面（光斑贴墙，深度测试已保证遮挡）。
        if (type == LightType.WALL) {
            return;
        }

        Vec3d end = mouth.add(dir.scale(range));
        Vec3d from = mouth.add(dir.scale(0.02D));
        for (int guard = 0; guard < 6; guard++) {
            RayTraceResult r = world.rayTraceBlocks(from, end, false, true, false);
            if (r == null || r.typeOfHit != RayTraceResult.Type.BLOCK || r.sideHit == null) {
                return;                      // 一路打空：没有平面，光自然铺开
            }
            IBlockState st = world.getBlockState(r.getBlockPos());
            boolean solid = st.getBlock().getCollisionBoundingBox(st, world, r.getBlockPos())
                    != net.minecraft.block.Block.NULL_AABB;
            boolean self = selfPos != null && selfPos.equals(r.getBlockPos());
            boolean tooClose = from.distanceTo(r.hitVec) < 0.5D;
            if (solid && !self && !tooClose) {
                double hitDist = mouth.distanceTo(r.hitVec);
                if (hitDist < MIN_CLEAR_DIST) {
                    if (type == LightType.WALL) {
                        double cap = Math.max(hitDist, WALL_CAP_MIN) + CAP_PUSH;
                        this.plane[base] = (float) dir.x;
                        this.plane[base + 1] = (float) dir.y;
                        this.plane[base + 2] = (float) dir.z;
                        this.plane[base + 3] = (float) (dir.x * mouth.x + dir.y * mouth.y
                                + dir.z * mouth.z + cap);
                    }
                    // 立杆 / 吊顶：忽略这次命中，按原本射程正常发光
                    return;
                }
                Vec3i n = r.sideHit.getDirectionVec();
                // 只有竖直面（n.y == 0）+ 满方块才生成裁剪平面，别放宽。
                if (st.isFullCube() && n.getY() == 0) {
                    this.plane[base] = n.getX();
                    this.plane[base + 1] = n.getY();
                    this.plane[base + 2] = n.getZ();
                    this.plane[base + 3] = (float) (n.getX() * r.hitVec.x
                            + n.getY() * r.hitVec.y + n.getZ() * r.hitVec.z
                            + PLANE_PUSH);
                }
                return;
            }
            from = r.hitVec.add(dir.scale(0.05D));
            if (from.distanceTo(end) < 0.10D) {
                return;
            }
        }
    }

    /** 只在"有没有光源"变化时打一行，方便从日志判断到底找没找到光源 */
    private void report(TileAlarmLight nearest, World world) {
        String now = nearest == null
                ? (this.count == 0 ? "0" : this.count + "x点光源")
                : this.lamps.size() + "@" + nearest.getPos().toString();
        if (now.equals(this.lastReport)) {
            return;
        }
        this.lastReport = now;
        if (this.count == 0) {
            RbmkMonitorMod.warn("[SSS] 64 格内没有开启的光源（警报灯或 ISpotLightSource），本帧不画光"
                    + "（开着的灯才会被收集，检查一下 ON 状态 / 颜色是不是黑的）。");
        }
    }

    private static int floor(double v) {
        int i = (int) v;
        return v < i ? i - 1 : i;
    }
}
