package com.jiezhirbmkmod.verify;

import com.jiezhirbmkmod.compat.JiezhiCompat;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 节枝后端版本闸门的纯逻辑测试：不加载 Forge 类、不依赖节枝是否存在。 */
public class JiezhiVersionGateTest {

    @Test
    public void onlyJiezhiFiveEightOrNewerIsAccepted() {
        // 5.8+ 放行
        assertTrue(JiezhiCompat.isFiveEightOrNewer("5.8.0"));
        assertTrue(JiezhiCompat.isFiveEightOrNewer("5.8"));
        assertTrue(JiezhiCompat.isFiveEightOrNewer("5.9.1"));
        assertTrue(JiezhiCompat.isFiveEightOrNewer("5.10.0"));
        assertTrue(JiezhiCompat.isFiveEightOrNewer("5.8.0-beta"));
        // 5.7.x 与更早拒绝 —— 这些版本没有 ISpotLightSource 接口
        assertFalse(JiezhiCompat.isFiveEightOrNewer("5.7.9"));
        assertFalse(JiezhiCompat.isFiveEightOrNewer("5.7"));
        assertFalse(JiezhiCompat.isFiveEightOrNewer("5.6.0"));
        // 其它大版本也拒绝
        assertFalse(JiezhiCompat.isFiveEightOrNewer("6.0.0"));
        assertFalse(JiezhiCompat.isFiveEightOrNewer("4.9.9"));
        // 畸形/空版本安全拒绝
        assertFalse(JiezhiCompat.isFiveEightOrNewer(null));
        assertFalse(JiezhiCompat.isFiveEightOrNewer(""));
        assertFalse(JiezhiCompat.isFiveEightOrNewer("unknown"));
        assertFalse(JiezhiCompat.isFiveEightOrNewer("5.x.0"));
    }
}
