package com.jiezhirbmkmod.dfc;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;

/**
 * v18.5 多屏拼接的世界级注册表（随存档持久化）。
 *
 * <p>只负责「矩阵 id ⇄ 矩阵内容 ⇄ 成员控制器」的索引与落盘，不做扫描。
 * 合并/解散的判定在第二步的 ScreenMerger 里。任何读写都用 try-catch 兜住：
 * 存档损坏时最多丢掉这份拼接表，绝不让服务端崩。</p>
 */
public final class ScreenMergeRegistry extends WorldSavedData {

    /** MapStorage 里的文件名。 */
    public static final String DATA_NAME = "jiezhirbmkmod_screen_merge";

    private final Map<Long, ScreenMatrix> matrices = new LinkedHashMap<Long, ScreenMatrix>();
    /** 控制器坐标 → 矩阵 id，O(1) 反查。 */
    private final Map<BlockPos, Long> byController = new HashMap<BlockPos, Long>();
    private long nextId = 1L;

    public ScreenMergeRegistry() {
        super(DATA_NAME);
    }

    public ScreenMergeRegistry(String name) {
        super(name);
    }

    // ------------------------------------------------------------------
    // 取得注册表
    // ------------------------------------------------------------------

    /**
     * 取这个存档的拼接表；世界为空或存储层异常时返回 {@code null}
     * （调用方一律按「没有拼接」处理，不抛异常）。
     */
    public static ScreenMergeRegistry get(World world) {
        if (world == null || world.isRemote) {
            return null;
        }
        try {
            MapStorage storage = world.getMapStorage();
            if (storage == null) {
                return null;
            }
            ScreenMergeRegistry reg = (ScreenMergeRegistry) storage.getOrLoadData(
                    ScreenMergeRegistry.class, DATA_NAME);
            if (reg == null) {
                reg = new ScreenMergeRegistry();
                storage.setData(DATA_NAME, reg);
            }
            return reg;
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // 查询
    // ------------------------------------------------------------------

    public ScreenMatrix byId(long id) {
        return id == 0L ? null : this.matrices.get(Long.valueOf(id));
    }

    public ScreenMatrix matrixAt(BlockPos controllerPos) {
        if (controllerPos == null) {
            return null;
        }
        Long id = this.byController.get(controllerPos);
        return id == null ? null : this.matrices.get(id);
    }

    public boolean isMerged(BlockPos controllerPos) {
        return controllerPos != null && this.byController.containsKey(controllerPos);
    }

    public Collection<ScreenMatrix> all() {
        return Collections.unmodifiableCollection(this.matrices.values());
    }

    public int size() {
        return this.matrices.size();
    }

    // ------------------------------------------------------------------
    // 写入（第二步的 ScreenMerger 会用）
    // ------------------------------------------------------------------

    /** 分配一个新矩阵 id（不落盘，创建者随后调用 {@link #put}）。 */
    public long allocateId() {
        long id = this.nextId++;
        if (this.nextId <= 0L) {
            this.nextId = 1L;
        }
        return id;
    }

    /** 覆盖写入/更新一个矩阵，并重建成员反查。 */
    public void put(ScreenMatrix matrix) {
        if (matrix == null || matrix.id == 0L) {
            return;
        }
        ScreenMatrix old = this.matrices.get(Long.valueOf(matrix.id));
        if (old != null) {
            for (BlockPos p : old.members) {
                this.byController.remove(p);
            }
        }
        this.matrices.put(Long.valueOf(matrix.id), matrix);
        for (BlockPos p : matrix.members) {
            this.byController.put(p, Long.valueOf(matrix.id));
        }
        if (matrix.id >= this.nextId) {
            this.nextId = matrix.id + 1L;
        }
        this.markDirty();
    }

    /** 解散一个矩阵（成员反查一并清掉）。 */
    public boolean remove(long id) {
        ScreenMatrix m = this.matrices.remove(Long.valueOf(id));
        if (m == null) {
            return false;
        }
        for (BlockPos p : m.members) {
            this.byController.remove(p);
        }
        this.markDirty();
        return true;
    }

    /** 把某个控制器从它所在的矩阵里摘掉；矩阵空了就自动删除。 */
    public ScreenMatrix detach(BlockPos controllerPos) {
        ScreenMatrix m = this.matrixAt(controllerPos);
        if (m == null) {
            return null;
        }
        m.members.remove(controllerPos);
        this.byController.remove(controllerPos);
        if (m.members.isEmpty()) {
            this.matrices.remove(Long.valueOf(m.id));
        }
        this.markDirty();
        return m;
    }

    /** 只重建反查索引（读档后用）。 */
    private void reindex() {
        this.byController.clear();
        for (ScreenMatrix m : this.matrices.values()) {
            if (m.master == null || !m.members.contains(m.master)) {
                // 主控丢了：把第一个成员顶上，保持矩阵可用
                if (!m.members.isEmpty()) {
                    m.master = m.members.iterator().next();
                }
            }
            for (BlockPos p : m.members) {
                this.byController.put(p, Long.valueOf(m.id));
            }
            if (m.id >= this.nextId) {
                this.nextId = m.id + 1L;
            }
        }
    }

    // ------------------------------------------------------------------
    // NBT
    // ------------------------------------------------------------------

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        this.matrices.clear();
        this.byController.clear();
        this.nextId = 1L;
        if (nbt == null) {
            return;
        }
        try {
            this.nextId = Math.max(1L, nbt.getLong("NextId"));
            NBTTagList list = nbt.getTagList("Matrices", 10);
            for (int i = 0; i < list.tagCount(); ++i) {
                ScreenMatrix m = ScreenMatrix.read(list.getCompoundTagAt(i));
                if (m != null) {
                    this.matrices.put(Long.valueOf(m.id), m);
                }
            }
            this.reindex();
        } catch (Throwable t) {
            // 存档里这份表坏了：丢掉重建，不影响主存档
            this.matrices.clear();
            this.byController.clear();
            this.nextId = 1L;
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound nbt) {
        NBTTagCompound out = nbt == null ? new NBTTagCompound() : nbt;
        try {
            out.setLong("NextId", this.nextId);
            NBTTagList list = new NBTTagList();
            for (ScreenMatrix m : this.matrices.values()) {
                if (m != null && m.isValid()) {
                    list.appendTag(m.write());
                }
            }
            out.setTag("Matrices", list);
        } catch (Throwable t) {
            // 写失败也把空表写回去，避免下次读档崩在半个 tag 上
            out.setTag("Matrices", new NBTTagList());
        }
        return out;
    }

    /** 调试/统计用：所有矩阵的简短描述。 */
    public List<String> describeAll() {
        List<String> out = new ArrayList<String>();
        for (ScreenMatrix m : this.matrices.values()) {
            out.add(m.toString());
        }
        return out;
    }
}
