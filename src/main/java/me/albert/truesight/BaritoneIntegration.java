package me.albert.truesight;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 可选的 Baritone 联动:通过反射访问 baritone.api,客户端未安装 Baritone 时静默不可用。
 * 不引入编译依赖,避免不同 Baritone 版本/映射导致编译问题。
 *
 * <p>用户自己运行 Baritone 的 {@code #mine} 任务时,真视把已揭示的真实矿物坐标写到该任务的
 * {@code knownOreLocations},并把任务的筛选器同步为真视当前目标矿物;同时临时把
 * {@code mineGoalUpdateInterval} 设为 0,防止 Baritone 自己的后台重扫用假矿覆盖这份坐标列表。
 * 真视不会主动启动或取消 Baritone 的挖掘任务。</p>
 */
final class BaritoneIntegration {

    private static boolean initialized;
    private static boolean available;
    private static Object mineProcess;
    private static Method isActiveMethod;
    private static Field filterField;
    private static Field knownOreLocationsField;
    private static Constructor<?> lookupConstructor;
    private static Object mineGoalUpdateIntervalSetting;
    private static Field settingValueField;

    /** 被真视临时改掉的 mineGoalUpdateInterval 原值;未临时修改时为 null。 */
    private static Integer savedMineGoalUpdateInterval;
    /** 真视写进 filter 的 BlockOptionalMetaLookup 实例,用于识别用户是否重新执行了 #mine。 */
    private static Object appliedLookup;
    private static Set<Block> appliedLookupBlocks;

    private BaritoneIntegration() {
    }

    private static Field findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Field field = c.getDeclaredField(name);
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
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

            Method active = mineProcessClass.getMethod("isActive");
            Field filter = findField(process.getClass(), "filter");
            Field known = findField(process.getClass(), "knownOreLocations");
            Class<?> lookupClass = Class.forName("baritone.api.utils.BlockOptionalMetaLookup");
            Constructor<?> lookupCtor = lookupClass.getConstructor(Block[].class);

            Object settings = apiClass.getMethod("getSettings").invoke(null);
            Field intervalField = settings.getClass().getField("mineGoalUpdateInterval");
            Object intervalSetting = intervalField.get(settings);
            Field valueField = intervalSetting.getClass().getField("value");

            if (filter == null || known == null || !List.class.isAssignableFrom(known.getType())) return;

            mineProcess = process;
            isActiveMethod = active;
            filterField = filter;
            knownOreLocationsField = known;
            lookupConstructor = lookupCtor;
            mineGoalUpdateIntervalSetting = intervalSetting;
            settingValueField = valueField;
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
     * 每 tick 调用:若用户正在运行 Baritone 的 {@code #mine} 任务,就把真视已揭示的目标矿物写入该任务。
     * 用户没有运行挖掘任务时不做任何修改,并恢复被临时挂起的 Baritone 重扫设置。
     *
     * @return true 表示当前正在向 Baritone 的挖掘任务提供坐标
     */
    static boolean syncHandoff(Set<Block> targetOres, Set<BlockPos> displayedOres) {
        init();
        if (!available) return false;
        try {
            boolean active = (Boolean) isActiveMethod.invoke(mineProcess);
            if (!active) {
                stopHandoff();
                return false;
            }
            if (targetOres.isEmpty()) {
                stopHandoff();
                return false;
            }
            suspendRescan();
            Set<Block> wanted = Set.copyOf(targetOres);
            Object currentFilter = filterField.get(mineProcess);
            if (appliedLookup == null || currentFilter != appliedLookup || !wanted.equals(appliedLookupBlocks)) {
                Block[] blocks = wanted.toArray(new Block[0]);
                Object lookup = lookupConstructor.newInstance((Object) blocks);
                filterField.set(mineProcess, lookup);
                appliedLookup = lookup;
                appliedLookupBlocks = wanted;
            }
            knownOreLocationsField.set(mineProcess, new ArrayList<>(displayedOres));
            return true;
        } catch (Throwable ignored) {
            stopHandoff();
            return false;
        }
    }

    /** 停止与 Baritone 的交接并恢复被临时修改的设置(不取消用户自己的 #mine 任务)。 */
    static void stopHandoff() {
        restoreRescan();
        appliedLookup = null;
        appliedLookupBlocks = null;
    }

    private static void suspendRescan() {
        if (savedMineGoalUpdateInterval != null || mineGoalUpdateIntervalSetting == null || settingValueField == null) return;
        try {
            Object value = settingValueField.get(mineGoalUpdateIntervalSetting);
            if (!(value instanceof Number number)) return;
            savedMineGoalUpdateInterval = number.intValue();
            settingValueField.set(mineGoalUpdateIntervalSetting, 0);
        } catch (Throwable ignored) {
            savedMineGoalUpdateInterval = null;
        }
    }

    private static void restoreRescan() {
        if (savedMineGoalUpdateInterval == null) return;
        try {
            settingValueField.set(mineGoalUpdateIntervalSetting, savedMineGoalUpdateInterval);
        } catch (Throwable ignored) {
        } finally {
            savedMineGoalUpdateInterval = null;
        }
    }
}
