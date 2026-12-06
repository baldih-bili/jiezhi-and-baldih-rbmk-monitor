package com.jiezhirbmkmod.verify;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertTrue;

/**
 * 客户端网络 handler 的异步Runnable在客户端主线程稍后执行；外层 try/catch
 * 只能拦住 addScheduledTask 的提交，拦不住 run() 里的异常。如果 run() 直接
 * 对 Minecraft.getMinecraft().world 解引用，切维度/退出世界时到达的延迟包
 * 会让整个客户端崩溃。
 *
 * <p>源码级检查：addScheduledTask 的 lambda/Runnable 块里，凡出现
 * {@code .world.getTileEntity(...)}、{@code .world.get...} 等解引用，必须先
 * 把 world 存进局部变量并判空。纯 JVM 运行，不加载 Forge 类。</p>
 */
public class AsyncHandlerNullSafetyTest {
    private static final File MSG_DIR = new File("src/main/java/com/jiezhirbmkmod/network/msg");
    private static final File GUI_DIR = new File("src/main/java/com/jiezhirbmkmod/client/gui");

    /** 直接对 getMinecraft().world 解引用（没有中间局部变量判空）*/
    private static final Pattern DIRECT_WORLD = Pattern.compile(
            "getMinecraft\\(\\)\\.world\\s*\\.\\s*\\w+");

    @Test
    public void noDirectWorldDereferenceInAsyncHandlers() throws IOException {
        List<String> errors = new ArrayList<String>();
        for (File dir : new File[]{MSG_DIR, GUI_DIR}) {
            File[] files = dir.listFiles();
            if (files == null) {
                continue;
            }
            for (File f : files) {
                if (!f.getName().endsWith(".java")) {
                    continue;
                }
                String text = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
                Matcher m = DIRECT_WORLD.matcher(text);
                while (m.find()) {
                    int line = 1;
                    for (int i = 0; i < m.start(); ++i) {
                        if (text.charAt(i) == '\n') {
                            ++line;
                        }
                    }
                    errors.add(f.getName() + ":" + line + " 直接解引用 getMinecraft().world，"
                            + "须先存局部变量并判空（异步Runnable外层try/catch拦不住）");
                }
            }
        }
        assertTrue(errors.toString(), errors.isEmpty());
    }
}
