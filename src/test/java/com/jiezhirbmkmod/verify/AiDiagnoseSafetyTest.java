package com.jiezhirbmkmod.verify;

import com.jiezhirbmkmod.dfc.RbmkConfig;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** v18.8.2 AI 咨询安全性与调用路径回归测试。 */
public class AiDiagnoseSafetyTest {

    private static final File ROOT = new File(".");

    private static String src(String rel) throws Exception {
        File f = new File(ROOT, rel);
        assertTrue("missing " + rel, f.isFile());
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void endpointPolicyAllowsOnlyTlsOrLoopback() {
        assertTrue(RbmkConfig.isAllowedAiUrl("https://api.openai.com/v1/chat/completions"));
        assertTrue(RbmkConfig.isAllowedAiUrl("https://example.com"));
        assertTrue(RbmkConfig.isAllowedAiUrl("http://localhost:11434/v1/chat/completions"));
        assertTrue(RbmkConfig.isAllowedAiUrl("http://127.0.0.1:8080/v1"));
        assertFalse(RbmkConfig.isAllowedAiUrl("http://evil.example.com/v1"));
        assertFalse(RbmkConfig.isAllowedAiUrl("http://192.168.1.10/v1"));
        assertFalse(RbmkConfig.isAllowedAiUrl("ftp://example.com/v1"));
        assertFalse(RbmkConfig.isAllowedAiUrl("not a url"));
        assertFalse(RbmkConfig.isAllowedAiUrl(null));
        assertFalse(RbmkConfig.isAllowedAiUrl(""));
    }

    @Test
    public void obsoleteThreadIsGoneAndSingleDispatcherIsUsed() throws Exception {
        String terminal = src("src/main/java/com/jiezhirbmkmod/client/gui/GuiTerminal.java");
        assertFalse("裸 diagnose 仍在用废弃的 AiDiagnoseThread",
                terminal.contains("AiDiagnoseThread"));
        assertTrue("裸 diagnose 未接入统一调度器",
                terminal.contains("AiDiagnoseDispatcher.diagnose(data"));
        assertFalse("旧实现文件仍存在",
                new File(ROOT, "src/main/java/com/jiezhirbmkmod/client/ai/AiDiagnoseThread.java").exists());
    }

    @Test
    public void busyGateIsReleasedOnlyAfterCallback() throws Exception {
        String d = src("src/main/java/com/jiezhirbmkmod/client/ai/AiDiagnoseDispatcher.java");
        assertFalse("BUSY 仍在 post 之前释放",
                d.contains("finally {\n                    BUSY.set(false);\n                }\n                post(out, cb);"));
        assertTrue("post 未负责释放 BUSY",
                d.indexOf("private static void post") < d.lastIndexOf("BUSY.set(false);"));
        assertTrue("请求前未做地址安全复核",
                d.contains("isAllowedAiUrl(RbmkConfig.aiApiUrl)"));
        assertTrue("响应 content 字段缺失未检查",
                d.contains("!msg.has(\"content\")"));
        assertTrue("中文折行标点边界逻辑丢失",
                d.contains("c == '。'"));
    }

    @Test
    public void apiKeyIsNotWrittenInPlainText() throws Exception {
        String c = src("src/main/java/com/jiezhirbmkmod/dfc/RbmkConfig.java");
        assertTrue("未使用混淆写入", c.contains("encodeAiKey(aiApiKey)"));
        assertFalse("仍写入明文 key",
                c.contains("sb.append(\"key=\").append(aiApiKey)"));
        assertTrue("未收紧文件权限", c.contains("setPosixFilePermissions"));
        assertTrue("未兼容旧明文配置", c.contains("decodeAiKey(value)"));
    }

    @Test
    public void closedTerminalResultsAreParked() throws Exception {
        String t = src("src/main/java/com/jiezhirbmkmod/client/gui/GuiTerminal.java");
        assertTrue("未缓存关闭后的 AI 结果", t.contains("PENDING_AI_OUTPUT"));
        assertTrue("initGui 未回显缓存", t.contains("replay AI answers"));
    }
}
