# 屏幕空间聚光灯（SSS）· 光源接入指南

> 适用版本：RBMK 显示屏 18.7.0 及以后。
> 给自己未来加"探照灯 / 吊顶灯 / 地面灯"，或让**别的模组**接入 SSS 光照，看这一份就够。

---

## 一、整套系统的三个环节

```
方块实体 (TileEntity)          →  收集器 AlarmSpotlights      →  着色器 DepthDebugPass
  位置 / 颜色 / 朝向 / 转速          按距离挑最近的 32 路         屏幕空间加法光照
```

| 环节 | 文件 | 职责 | **唯一真源** |
|---|---|---|---|
| 安装方式 | `client/render/LightType.java` | 判 POST / BRACKET / PENDANT / POINT，给光锥与射程 | ✔ 类型 + 角度 + 射程 + 束数 |
| 方向 | `client/render/AlarmBeam.java` | `beamWorldDir()` 算世界方向 | ✔ 光束方向 |
| 收集 | `client/render/AlarmSpotlights.java` | 分片登记、有序槽位挑选、射线遮挡 | ✔ 遮挡策略 |
| 着色 | `client/render/DepthDebugPass.java` | 反投影 + 锥体/衰减/N·L | ✔ 光照公式 |

**铁律：加新灯时只允许改这四个文件（通常是前两个），绝不在别处再写一份"角度/射程/朝向"的判断。**

---

## 二、四种光源类型的完整参数

| 类型 | 判据（`FACING` 法线） | 光锥 内/外 | 射程 | 光束 | 全向 |
|---|---|---|---|---|---|
| `POST` 立杆 | `axis.y > 0.5` | 33° / 54° | 9 格 | 2 条对扫 | 否 |
| `BRACKET` 挂壁 | 其余（`axis.y` 的绝对值 ≤ 0.5） | 16° / 48° | 11 格 | 1 条（墙面画圆） | 否 |
| `PENDANT` 吊顶 | `axis.y < -0.5` | 43° / 72° | 10 格 | 1 条（垂直向下） | 否 |
| `POINT` 点光源 | 第三方显式指定 | 0° / 180°（语义全覆盖） | 8 格（可被 `getLightRange()` 覆盖） | — | **是** |

兼容别名：`FLOOR = POST`、`WALL = BRACKET`、`CEILING = PENDANT`、`SIGN = POINT`。
早期接入的代码用旧名字照样能编译运行。

★ `POINT` 的全向判定**不靠** cos 值，而是 `uLightCone[i].z` 里的 `omni` 标志：
着色器用 `spot = mix(smoothstep(outer, inner, theta), 1.0, omni)`，所以点光源的 `spot` 恒为 1，
只剩距离衰减 + 射程削尾。直接把 cosInner=1/cosOuter=-1 塞进 smoothstep
会让中心像素只有 50% 亮度 —— 别这么干。

---

## 三、加一盏新灯：五步

### 1. 方块 + 方块实体

照抄 `BlockAlarmLight` / `TileAlarmLight`：
- 方块 `getRenderType` 用 `EnumBlockRenderType.INVISIBLE`（外形全交给 TESR）
- `FACING` 用 `PropertyEnum.create("facing", EnumFacing.class)` 六向
- ★★ 方块实体**两个入口都要写**：`createTileEntity(World, IBlockState)` 和 `createNewTileEntity(World, int)`
  —— 1.12.2 实际调用前者，只写后者会**静默失效**

### 2. 决定它属于哪种 `LightType`

**不要新建枚举常量**，先看 `classify()` 能否覆盖；第三方新光源直接用 `POINT`。

### 3. 写 `beamWorldDir`

`AlarmBeam.beamWorldDir` 是整个模组里**唯一**算光束方向的地方，返回归一化世界方向。
光斑、遮挡射线、TESR 全部读它，再写第二份必然出现"光斑在左、光照在右"。

### 4. 接进收集器

★ 不需要改收集器：`AlarmSpotlights` 分片扫描 `Chunk#getTileEntityMap()`，
收集所有实现 `ISpotLightSource` 的方块实体（见第六节）。

### 5. 遮挡：射线策略

`applyOcclusion()` 沿锥轴打一条射线，用命中结果生成遮挡半空间平面。
`POINT`（点光）与 `BRACKET`（贴墙光）直接 return、不生成平面 —— 深度测试已经保证遮挡。
★ **射程只许按 `LightType` 定档，近距遮挡一律交给平面**，压缩 `range` 会把光钉在灯口变成"亮盘"。

---

## 四、性能设计

- **分片登记**：把 56 格半径内的区块分成 6 片，每帧只走一片，轮转一圈覆盖全部；
  玩家移动超过 2 格立刻整表重扫。这样不会每帧遍历整个加载世界。
- **有序槽位表**：候选光源按到相机的距离插进一个最多 32 项的有序表（升序），
  只有比当前最远的灯更近才挤掉它 —— 相当于 Top-K 选择，不用每帧全量排序。
- **对象池**：槽位对象复用，稳定帧下每帧零分配。
- 着色器固定 **32 个光源槽位**，`for (int i = 0; i < 32; i++)`，超出的用 `enabled = 0` 跳过。
- ★ 改槽位数必须同步三处，否则**不会报错、只会静默丢光源**：
  `AlarmSpotlights.MAX_LIGHTS`、`DepthDebugPass` 的 `uniform ... [N]` 五处声明、
  `for (int i = 0; i < N; i++)` 循环上限。`SpotlightAlignmentTest` 自测哨兵会盯着，改错必红。

---

## 五、绝对不要做的事

1. **不要用 Java 几何体画光斑**（Billboard / 网格射线 / Stencil）—— 和 SSS 叠加会出现生硬色块。
2. **不要写自研 GLSL 光照管线** —— OptiFine/Iris 会整体接管，一装光影就失效或崩。
3. **不要在 `RenderWorldLast` 里改完 GL 状态不还原** —— 所有状态改动必须 `try/finally`。
4. **不要在方块里写第二份"朝向 / 光锥 / 射程"判断** —— 只会造成两边对不上。

---

## 六、别的模组如何接入 SSS 光照（开放 API）

只要方块实体实现 `com.jiezhirbmkmod.api.ISpotLightSource`，就会被自动收集成一路屏幕空间光源，
**无需改本模组任何代码**。

```java
// 你的方块实体
import com.jiezhirbmkmod.api.ISpotLightSource;
import com.jiezhirbmkmod.client.render.LightType;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.Vec3d;

public class TileNeonSign extends TileEntity implements ISpotLightSource {
    @Override public Vec3d     getLightPos()   { return new Vec3d(pos.getX()+0.5, pos.getY()+0.5, pos.getZ()+0.5); }
    @Override public int       getLightColor() { return 0xFF8822; }      // 0xRRGGBB，全 0 = 不发光
    @Override public float     getLightRange() { return 8.0F; }          // 射程（格）
    @Override public LightType getLightType()  { return LightType.POINT; } // 点光源
}
```

要点：
- **类型**：第三方只建议返回 `LightType.POINT`（全向点光，按距离衰减、不做锥体判定）。
  `POST / BRACKET / PENDANT` 是本模组旋转警示灯专用的定向光，需要灯轴朝向才能算光束方向，第三方没有灯轴时别用。
- **范围**：只在玩家 56 格内、且每帧按距离取最近 32 个，太远或太挤会被跳过。
- **无方向**：点光不需要朝向，收集器自动给占位方向并把锥体判定恒置 1。
- **包路径**：本模组是 `com.jiezhirbmkmod`，按上面示例 import 即可；
  `LightType` 虽在 `client.render` 包，但只依赖 `Vec3d`、无渲染副作用。
