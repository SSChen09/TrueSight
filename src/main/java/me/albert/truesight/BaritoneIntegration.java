package me.albert.truesight;

import net.minecraft.world.level.block.Block;

import java.lang.reflect.Method;
import java.util.Set;

/**
 * 可选的 Baritone 整合:通过反射调用 baritone.api,客户端未安装 Baritone 时静默不可用。
 * 不引入编译依赖,避免不同 Baritone 版本/映射导致编译问题。
 */
final class BaritoneIntegration {

    private static boolean initialized;
    private static boolean available;
    private static Object mineProcess;
    private static Method mineBlocks;
    private static Method mineByName;
    private static Method cancel;

    private BaritoneIntegration() {
    }

    private static synchronized void init() {
        if (initialized) return;
        initialized = true;
        try {
            Class<?> apiClass = Class.forName("baritone.api.BaritoneAPI");
            Object provider = apiClass.getMethod("getProvider").invoke(null);
            Class<?> providerClass = Class.forName("baritone.api.IBaritoneProvider");
            Object baritone = providerClass.getMethod("getPrimaryBaritone").invoke(provider);
            Class<?> baritoneClass = Class.forName("baritone.api.IBaritone");
            Object process = baritoneClass.getMethod("getMineProcess").invoke(baritone);
            Class<?> mineProcessClass = Class.forName("baritone.api.process.IMineProcess");

            for (Method method : mineProcessClass.getMethods()) {
                Class<?>[] params = method.getParameterTypes();
                if (method.getName().equals("mine") && params.length == 1 && params[0].isArray()
                        && params[0].getComponentType().isAssignableFrom(Block.class)) {
                    mineBlocks = method;
                } else if (method.getName().equals("mineByName") && params.length == 1 && params[0] == String[].class) {
                    mineByName = method;
                } else if (method.getName().equals("cancel") && params.length == 0) {
                    cancel = method;
                }
            }
            if (mineBlocks == null && mineByName == null) return;
            mineProcess = process;
            available = true;
        } catch (Throwable ignored) {
            available = false;
        }
    }

    static boolean isAvailable() {
        init();
        return available;
    }

    /**
     * 让 Baritone 开始挖掘当前目标矿物。成功返回 true。
     * 优先调用 IMineProcess.mine(Block...),旧版 API 回退到 mineByName(String...)。
     */
    static boolean startMining(Set<Block> blocks) {
        init();
        if (!available || blocks.isEmpty()) return false;
        try {
            if (mineBlocks != null) {
                Block[] array = blocks.toArray(new Block[0]);
                mineBlocks.invoke(mineProcess, (Object) array);
                return true;
            }
            if (mineByName != null) {
                String[] names = TrueSight.getSelectedOreNames().stream()
                        .map(name -> "minecraft:" + name)
                        .toArray(String[]::new);
                if (names.length == 0) return false;
                mineByName.invoke(mineProcess, (Object) names);
                return true;
            }
        } catch (Throwable ignored) {
            // API 调用失败时退回不自动挖掘,不影响真视本体的发包与高亮
        }
        return false;
    }

    static void stopMining() {
        init();
        if (!available || mineProcess == null || cancel == null) return;
        try {
            cancel.invoke(mineProcess);
        } catch (Throwable ignored) {
        }
    }
}
