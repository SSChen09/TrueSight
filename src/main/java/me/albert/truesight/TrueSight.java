package me.albert.truesight;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 发包策略按 Paper 反矿透的真实实现设计(见 D:\projects\Canvas 里的
 * ChunkPacketBlockControllerAntiXray / ServerPlayerGameMode.handleBlockBreakAction):
 * <ul>
 *   <li>服务器收到挖掘动作包后在 handleBlockBreakAction 末尾调 onPlayerLeftClickBlock →
 *       updateNearbyBlocks,把目标格周围 update-radius 范围内的真实方块广播出来:radius=2 是曼哈顿距离 1~2 的 24 格
 *       (不含目标格本身,也不含 (±1,±1,±1) 角),radius=1 只有 6 个面邻居。而且只广播真实方块属于伪装名单
 *       (obfuscateGlobal)的格子,其余的服务器不会回。</li>
 *   <li>不同服务端/反矿透实现只认真实左键点击(START_DESTROY_BLOCK),单发 ABORT 不触发揭示;
 *       所以对每个目标格模拟一次左键:先发 START 触发揭示,紧接着发 ABORT 取消破坏状态,方块不会被真的打掉。
 *       会被瞬间破坏的方块(植物、火把等)和创造模式不发 START,否则 START 会直接打掉方块。</li>
 *   <li>玩家正在真挖矿(左键按住某个方块)时暂停自动发包,避免 START/ABORT 重置服务端的 destroyPos 打断挖掘。</li>
 *   <li>但 handleBlockBreakAction 开头先做 isWithinBlockInteractionRange(pos, 1.0),超出交互距离直接 return,
 *       钩子根本不跑——所以只对可达的格子发包,远处发了全是白发。眼睛到方块 5.5 格是服务器硬上限,
 *       任何发包都揭不到更远的。</li>
 *   <li>既然一个包揭一片,就不必每格都发:radius=2 按点阵 x+3y+8z ≡ 0 (mod 16) 发(穷举验证过这是能盖满全空间的最稀点阵,
 *       每 16 格发 1 个包),radius=1 按完美点阵 x+2y+3z ≡ 0 (mod 7) 发;边缘盖不到的再贪心补几个。</li>
 * </ul>
 * <b>只有服务器真发过更新包的格子才可信</b>:反矿透只伪装整块的区块包,单格/分段更新包一律是真方块,所以
 * 揭示记录只在收到 ClientboundBlockUpdatePacket / ClientboundSectionBlocksUpdatePacket 时登记(见 ClientPacketListenerMixin),
 * 钻石矿也在收包时当场判定。发了包但服务器没回的格子(超距、被 Folia 区域线程丢弃、真方块不在伪装名单……)不会被当真;
 * 规划层另记每格被覆盖过几次,超过上限就放弃,避免对永远不回的格子无限重发。
 * 服务器的 update-radius 不用猜:按收到的更新相对本轮目标格的距离统计,只见距离 1 从不见距离 2 就切到 radius=1 的球和点阵。
 * 服务器重发区块(客户端 CHUNK_LOAD/UNLOAD)时那块的记录作废,回到伪装状态,下一轮自然重发。
 * 整个流程挂在客户端 tick 上走状态机:规划 → 分批发包 → 等回包 → 结算 → 歇息,全在主线程,没有线程和 sleep。
 * 用 /truesight 手动开关或调整参数,断线自动关闭;/truesight ore set|add|remove|list|reset 自定义目标矿物;
 * /truesight height <Y> 设置触发高度,只对 Y 低于该高度的矿物发揭示包并高亮。
 * 若客户端安装了 Baritone,默认通过其 API 自动挖掘已揭示的目标矿物,
 * 可用 /truesight mine on|off 开关。
 * 揭示出来的目标矿画成透视方块。
 */
public final class TrueSight {

    private static final Minecraft MC = Minecraft.getInstance();

    // 可配置参数(默认:候选半径6,每批40个包,休息100ms = 400包/秒)。半径只是上限,实际受服务器交互距离约束。
    private static int radius = 6;
    private static int batchSize = 40;
    private static long batchSleepMs = 100;
    private static final long SCAN_INTERVAL_MS = 250;
    /** 最后一批发完后等服务器回包的 tick 数。 */
    private static final int REPLY_WAIT_TICKS = 2;
    /** 一个格子被发包覆盖这么多次还没收到服务器更新就放弃(直到区块重载)。 */
    private static final int MAX_ATTEMPTS = 2;
    /** 判定服务器 update-radius=1 所需的证据:收到这么多距离 1 的更新、且一个距离 2 的都没有。 */
    private static final int RADIUS1_EVIDENCE = 20;

    /** 所有可选矿物名 → 方块。顺序即 tab 补全顺序。 */
    private static final Map<String, Block> ORE_BLOCKS = buildOreBlocks();
    private static final Set<Block> DEFAULT_TARGET_ORES = Set.of(Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.ANCIENT_DEBRIS);
    /** 当前目标矿物,可由 /truesight ore 命令修改。 */
    private static final Set<Block> targetOres = new HashSet<>(DEFAULT_TARGET_ORES);
    /** 触发高度:只有 Y 严格小于该值的矿物才会被规划发包并高亮显示。默认 128,可避免依赖默认值时误伤。 */
    private static final int DEFAULT_TRIGGER_MAX_Y = 128;
    private static int triggerMaxY = DEFAULT_TRIGGER_MAX_Y;
    /** 是否在揭示到目标矿后交给 Baritone 自动挖掘。 */
    private static boolean autoMine = true;
    /** 当前是否由真视启动了 Baritone 的挖掘进程(用于关闭时只取消自己启动的任务)。 */
    private static boolean baritoneMiningStarted;
    /** 高亮颜色(ARGB,透明度 0.6):统一亮绿。绿色在灰色深板岩和红色地狱岩上都是对比色,橙色在地狱里和岩浆混在一起看不见。 */
    private static final int ESP_COLOR = 0x9900FF00;
    /** 射线颜色(比方块淡一点)和线宽(像素)。 */
    private static final int TRACER_COLOR = 0x8000FF00;
    private static final float TRACER_WIDTH = 2.0F;
    /** 射线起点在相机正前方这么远(以相机为原点),看起来就是从准星射出去。 */
    private static final float TRACER_START = 0.3F;

    /** update-radius=2 时一个目标格揭示的 24 个偏移:曼哈顿距离 1~2。 */
    private static final List<Vec3i> BALL_2 = buildBall(2);
    /** update-radius=1 时揭示的 6 个面邻居。 */
    private static final List<Vec3i> BALL_1 = buildBall(1);

    // ===== 运行状态(只在客户端主线程读写) =====
    private static boolean running;
    private static ClientLevel trackedLevel;
    /** 本轮还没发出去的目标格。 */
    private static final ArrayDeque<BlockPos> sendQueue = new ArrayDeque<>();
    /** 队列已清空、正在等服务器回包,下一步该结算。 */
    private static boolean awaitingReply;
    private static int cooldownTicks;
    /** 服务器实际回过更新包的格子(累计,按区块重载作废)。 */
    private static final Set<BlockPos> revealed = new HashSet<>();
    /** 规划层:每个格子被发包覆盖过几次,达到 MAX_ATTEMPTS 不再为它发包。 */
    private static final Map<BlockPos, Integer> attempts = new HashMap<>();
    private static final Set<BlockPos> displayedOres = new HashSet<>();
    /** 本轮结算以来新收到的钻石矿数,用于提示。 */
    private static int newOres;

    // ===== 服务器 update-radius 识别 =====
    private static int revealRadius = 2;
    private static boolean radiusConfirmed;
    /** 本轮发过包的目标格,用来把收到的更新归到"距离 1 / 距离 2"。 */
    private static final Set<BlockPos> roundTargets = new HashSet<>();
    private static int hitDist1;
    private static int hitDist2;

    private TrueSight() {
    }

    public static void init() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> forgetChunk(chunk));
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> forgetChunk(chunk));
        LevelRenderEvents.COLLECT_SUBMITS.register(TrueSight::onRender);
    }

    private static List<Vec3i> buildBall(int r) {
        List<Vec3i> ball = new ArrayList<>();
        for (BlockPos p : BlockPos.betweenClosed(-r, -r, -r, r, r, r)) {
            int dist = manhattan(p);
            if (dist >= 1 && dist <= r) ball.add(p.immutable());
        }
        return List.copyOf(ball);
    }

    private static Map<String, Block> buildOreBlocks() {
        Map<String, Block> map = new LinkedHashMap<>();
        map.put("coal_ore", Blocks.COAL_ORE);
        map.put("deepslate_coal_ore", Blocks.DEEPSLATE_COAL_ORE);
        map.put("iron_ore", Blocks.IRON_ORE);
        map.put("deepslate_iron_ore", Blocks.DEEPSLATE_IRON_ORE);
        map.put("copper_ore", Blocks.COPPER_ORE);
        map.put("deepslate_copper_ore", Blocks.DEEPSLATE_COPPER_ORE);
        map.put("gold_ore", Blocks.GOLD_ORE);
        map.put("deepslate_gold_ore", Blocks.DEEPSLATE_GOLD_ORE);
        map.put("redstone_ore", Blocks.REDSTONE_ORE);
        map.put("deepslate_redstone_ore", Blocks.DEEPSLATE_REDSTONE_ORE);
        map.put("emerald_ore", Blocks.EMERALD_ORE);
        map.put("deepslate_emerald_ore", Blocks.DEEPSLATE_EMERALD_ORE);
        map.put("lapis_ore", Blocks.LAPIS_ORE);
        map.put("deepslate_lapis_ore", Blocks.DEEPSLATE_LAPIS_ORE);
        map.put("diamond_ore", Blocks.DIAMOND_ORE);
        map.put("deepslate_diamond_ore", Blocks.DEEPSLATE_DIAMOND_ORE);
        map.put("nether_gold_ore", Blocks.NETHER_GOLD_ORE);
        map.put("nether_quartz_ore", Blocks.NETHER_QUARTZ_ORE);
        map.put("ancient_debris", Blocks.ANCIENT_DEBRIS);
        return Collections.unmodifiableMap(map);
    }

    private static int manhattan(Vec3i v) {
        return Math.abs(v.getX()) + Math.abs(v.getY()) + Math.abs(v.getZ());
    }

    private static List<Vec3i> ball() {
        return revealRadius == 1 ? BALL_1 : BALL_2;
    }

    /**
     * 点阵:每个格子都落在某个点阵点的球里(含点阵点自己)。
     * radius=2 用 x+3y+8z ≡ 0 (mod 16);radius=1 用 x+2y+3z ≡ 0 (mod 7)(6 个面邻居映射到 ±1,±2,±3,是完美覆盖)。
     */
    private static boolean isLatticePoint(BlockPos pos) {
        if (revealRadius == 1) return Math.floorMod(pos.getX() + 2 * pos.getY() + 3 * pos.getZ(), 7) == 0;
        return Math.floorMod(pos.getX() + 3 * pos.getY() + 8 * pos.getZ(), 16) == 0;
    }

    private static int ticks(long ms) {
        return (int) Math.max(1, ms / 50);
    }

    /** 服务器能接受的最远目标格:眼睛到方块包围盒 < 交互距离 + 1(默认 4.5 + 1 = 5.5),取整后作为候选立方体半径。 */
    private static int reachRadius(LocalPlayer player) {
        return (int) Math.ceil(player.blockInteractionRange() + 1.0);
    }

    public static int getBatchSize() {
        return batchSize;
    }

    public static long getBatchSleepMs() {
        return batchSleepMs;
    }

    public static void configure(int newRadius, int newBatchSize, long newBatchSleep) {
        radius = newRadius;
        batchSize = newBatchSize;
        batchSleepMs = newBatchSleep;
        log("半径=" + radius + " 每批" + batchSize + "包 休息" + batchSleepMs + "ms ≈ " + (batchSize * 1000 / batchSleepMs) + "包/秒", ChatFormatting.GRAY);
    }

    public static Set<String> getSelectableOreNames() {
        return ORE_BLOCKS.keySet();
    }

    public static Set<String> getSelectedOreNames() {
        Set<String> selected = new java.util.LinkedHashSet<>();
        for (Map.Entry<String, Block> entry : ORE_BLOCKS.entrySet()) {
            if (targetOres.contains(entry.getValue())) selected.add(entry.getKey());
        }
        return selected;
    }

    private static String normalizeOreName(String raw) {
        String name = raw.trim().toLowerCase(Locale.ROOT);
        if (name.startsWith("minecraft:")) name = name.substring("minecraft:".length());
        return name;
    }

    private static String describeTargetOres() {
        Set<String> selected = getSelectedOreNames();
        return selected.isEmpty() ? "无" : String.join(", ", selected);
    }

    /** 目标集合/触发高度变化后,按当前世界已揭示的方块重建高亮列表。 */
    private static void refreshDisplayedOres() {
        displayedOres.clear();
        newOres = 0;
        ClientLevel level = MC.level;
        if (level == null) return;
        for (BlockPos pos : revealed) {
            if (pos.getY() < triggerMaxY && targetOres.contains(level.getBlockState(pos).getBlock())) displayedOres.add(pos);
        }
        if (running) syncAutoMine(false);
    }

    public static boolean isAutoMineEnabled() {
        return autoMine;
    }

    public static void setAutoMine(boolean enabled) {
        autoMine = enabled;
        if (enabled) {
            log("自动挖掘已开启", ChatFormatting.GREEN);
            if (running) syncAutoMine(true);
        } else {
            log("自动挖掘已关闭", ChatFormatting.RED);
            stopAutoMineIfStarted();
        }
    }

    public static void listAutoMine() {
        log("自动挖掘(Baritone): " + (autoMine ? "已开启" : "已关闭")
                + (BaritoneIntegration.isAvailable() ? "" : ",未检测到 Baritone"), ChatFormatting.GRAY);
        log("/truesight mine on|off 切换", ChatFormatting.GRAY);
    }

    /** 同步自动挖掘状态:可用且开启时把当前目标矿物交给 Baritone 的 IMineProcess。 */
    private static void syncAutoMine(boolean announce) {
        if (!autoMine || !running) {
            stopAutoMineIfStarted();
            return;
        }
        if (!BaritoneIntegration.isAvailable()) {
            if (announce) log("未检测到 Baritone,自动挖掘不可用", ChatFormatting.YELLOW);
            return;
        }
        if (targetOres.isEmpty()) {
            stopAutoMineIfStarted();
            return;
        }
        boolean ok = BaritoneIntegration.startMining(targetOres);
        if (ok) {
            baritoneMiningStarted = true;
            if (announce) log("已通知 Baritone 自动挖掘目标矿物", ChatFormatting.GRAY);
        } else if (announce) {
            log("调用 Baritone API 失败,自动挖掘未启动", ChatFormatting.RED);
        }
    }

    private static void stopAutoMineIfStarted() {
        if (!baritoneMiningStarted) return;
        BaritoneIntegration.stopMining();
        baritoneMiningStarted = false;
    }

    public static int getTriggerMaxY() {
        return triggerMaxY;
    }

    public static void setTriggerHeight(int y) {
        triggerMaxY = y;
        sendQueue.removeIf(pos -> pos.getY() >= triggerMaxY);
        refreshDisplayedOres();
        log("触发高度已设为: Y < " + triggerMaxY + "(只有低于该高度的矿物才会触发)", ChatFormatting.GREEN);
    }

    public static void resetTriggerHeight() {
        triggerMaxY = DEFAULT_TRIGGER_MAX_Y;
        sendQueue.removeIf(pos -> pos.getY() >= triggerMaxY);
        refreshDisplayedOres();
        log("触发高度已恢复默认: Y < " + triggerMaxY, ChatFormatting.GREEN);
    }

    public static void listTriggerHeight() {
        log("当前触发高度: Y < " + triggerMaxY + "(低于该高度的矿物才会触发)", ChatFormatting.GRAY);
        log("/truesight height <Y> 设置,/truesight height reset 恢复默认", ChatFormatting.GRAY);
    }

    /** 单选:把目标矿物设为指定的一个。 */
    public static boolean selectOre(String raw) {
        String name = normalizeOreName(raw);
        Block block = ORE_BLOCKS.get(name);
        if (block == null) {
            log("未知矿物: " + raw + ",可用 /truesight ore list 查看并在输入时按 Tab 补全", ChatFormatting.RED);
            return false;
        }
        targetOres.clear();
        targetOres.add(block);
        refreshDisplayedOres();
        log("目标矿物已设为: " + describeTargetOres(), ChatFormatting.GREEN);
        return true;
    }

    /** 多选:追加一个目标矿物。 */
    public static boolean addTargetOre(String raw) {
        String name = normalizeOreName(raw);
        Block block = ORE_BLOCKS.get(name);
        if (block == null) {
            log("未知矿物: " + raw + ",可用 /truesight ore list 查看并在输入时按 Tab 补全", ChatFormatting.RED);
            return false;
        }
        if (!targetOres.add(block)) {
            log("目标矿物已包含: " + name + ",当前目标: " + describeTargetOres(), ChatFormatting.YELLOW);
            return true;
        }
        refreshDisplayedOres();
        log("已添加 " + name + ",当前目标: " + describeTargetOres(), ChatFormatting.GREEN);
        return true;
    }

    /** 从目标列表移除一个矿物。 */
    public static boolean removeTargetOre(String raw) {
        String name = normalizeOreName(raw);
        Block block = ORE_BLOCKS.get(name);
        if (block == null) {
            log("未知矿物: " + raw + ",可用 /truesight ore list 查看并在输入时按 Tab 补全", ChatFormatting.RED);
            return false;
        }
        if (!targetOres.remove(block)) {
            log("目标矿物不包含: " + name + ",当前目标: " + describeTargetOres(), ChatFormatting.YELLOW);
            return false;
        }
        refreshDisplayedOres();
        log("已移除 " + name + ",当前目标: " + describeTargetOres(), ChatFormatting.GREEN);
        return true;
    }

    public static void resetTargetOres() {
        targetOres.clear();
        targetOres.addAll(DEFAULT_TARGET_ORES);
        refreshDisplayedOres();
        log("目标矿物已恢复默认: " + describeTargetOres(), ChatFormatting.GREEN);
    }

    public static void listTargetOres() {
        log("当前目标矿物: " + describeTargetOres(), ChatFormatting.GRAY);
        log("/truesight ore set|add|remove|reset <矿物名>,输入时按 Tab 可补全", ChatFormatting.GRAY);
    }

    /** 开启真视。由 /truesight 命令调用。 */
    public static void start() {
        if (running) return;
        running = true;
        log("真视已开启!半径" + radius + " 每批" + batchSize + "包 休息" + batchSleepMs + "ms", ChatFormatting.GREEN);
        LocalPlayer player = MC.player;
        if (player != null && radius > reachRadius(player)) {
            log("服务器只处理交互距离内(眼睛 " + (player.blockInteractionRange() + 1.0) + " 格)的发包,半径按 " + reachRadius(player) + " 生效", ChatFormatting.YELLOW);
        }
        log("使用 /truesight 关闭", ChatFormatting.GRAY);
        if (autoMine) syncAutoMine(true);
    }

    public static void toggle() {
        if (running) {
            stop();
            log("真视已关闭", ChatFormatting.RED);
            return;
        }
        start();
    }

    public static void stop() {
        running = false;
        trackedLevel = null;
        sendQueue.clear();
        awaitingReply = false;
        cooldownTicks = 0;
        clearWorldState();
        stopAutoMineIfStarted();
    }

    /** 换世界/关闭时清掉所有和方块位置绑定的记录。update-radius 的判定结果跟服务器走,不清。 */
    private static void clearWorldState() {
        revealed.clear();
        attempts.clear();
        displayedOres.clear();
        roundTargets.clear();
        newOres = 0;
        hitDist1 = 0;
        hitDist2 = 0;
    }

    /** 区块被(重新)加载或卸载:那块的方块回到服务器伪装状态,记录作废。 */
    private static void forgetChunk(LevelChunk chunk) {
        if (!running) return;
        ChunkPos cp = chunk.getPos();
        revealed.removeIf(cp::contains);
        attempts.keySet().removeIf(cp::contains);
        displayedOres.removeIf(cp::contains);
        roundTargets.removeIf(cp::contains);
    }

    private static void log(String msg, ChatFormatting color) {
        LocalPlayer player = MC.player;
        if (player == null) return;
        player.sendSystemMessage(Component.literal(msg).withStyle(color));
    }

    // ===== 收包:服务器发来的方块更新才是真方块(客户端主线程,见 ClientPacketListenerMixin) =====

    public static void onServerBlock(BlockPos rawPos, BlockState state) {
        if (!running) return;
        BlockPos pos = rawPos.immutable();
        revealed.add(pos);
        if (pos.getY() < triggerMaxY && targetOres.contains(state.getBlock())) {
            if (displayedOres.add(pos)) newOres++;
        } else {
            displayedOres.remove(pos);
        }
        if (radiusConfirmed || roundTargets.isEmpty()) return;
        for (Vec3i v : BALL_2) {
            if (!roundTargets.contains(pos.subtract(v))) continue;
            if (manhattan(v) == 1) hitDist1++;
            else hitDist2++;
        }
    }

    /** 上一轮收包情况足够说明问题就定下服务器的 update-radius。 */
    private static void detectRevealRadius() {
        if (radiusConfirmed) return;
        if (hitDist2 > 0) {
            radiusConfirmed = true;
            return;
        }
        if (hitDist1 < RADIUS1_EVIDENCE) return;
        radiusConfirmed = true;
        revealRadius = 1;
        log("服务器 update-radius=1(一包只揭 6 格),已切换点阵", ChatFormatting.YELLOW);
    }

    // ===== 每 tick 推进一步的状态机 =====

    private static void tick() {
        LocalPlayer player = MC.player;
        ClientLevel level = MC.level;
        if (!running || player == null || level == null) return;
        if (level != trackedLevel) {
            // 换维度/重进世界:旧世界的记录全部作废
            trackedLevel = level;
            sendQueue.clear();
            clearWorldState();
        }
        if (cooldownTicks > 0) {
            cooldownTicks--;
            return;
        }
        // 玩家自己在挖方块时暂停:服务端同一时间只跟踪一个 destroyPos,我们的 START/ABORT 会把它重置,打断挖掘。
        if (miningTarget() != null) return;
        if (!sendQueue.isEmpty()) {
            sendBatch(player);
            return;
        }
        if (awaitingReply) {
            awaitingReply = false;
            reportNewOres();
            cooldownTicks = ticks(SCAN_INTERVAL_MS);
            return;
        }
        detectRevealRadius();
        List<BlockPos> targets = planTargets(player, level);
        sendQueue.addAll(targets);
        roundTargets.clear();
        roundTargets.addAll(targets);
        hitDist1 = 0;
        hitDist2 = 0;
        awaitingReply = true;
    }

    private static void sendBatch(LocalPlayer player) {
        for (int i = 0; i < batchSize && !sendQueue.isEmpty(); i++) {
            BlockPos pos = sendQueue.poll();
            if (pos.equals(miningTarget())) continue;
            // 模拟一次左键点击:START 让服务端走完整 handleBlockBreakAction(触发反矿透揭示),
            // 紧接着 ABORT 取消破坏状态,方块不会被真的打掉。
            BlockState state = player.level().getBlockState(pos);
            boolean safeStart = !player.getAbilities().instabuild && !state.isAir()
                    && state.getDestroyProgress(player, player.level(), pos) < 1.0F;
            if (safeStart) {
                player.connection.send(new ServerboundPlayerActionPacket(
                        ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP));
            }
            player.connection.send(new ServerboundPlayerActionPacket(
                    ServerboundPlayerActionPacket.Action.ABORT_DESTROY_BLOCK, pos, Direction.UP));
        }
        cooldownTicks = sendQueue.isEmpty() ? REPLY_WAIT_TICKS : ticks(batchSleepMs);
    }

    /** 玩家正在挖掘的方块。正在挖掘时就不发自动包,否则会重置服务端的 destroyPos 打断挖掘。 */
    private static BlockPos miningTarget() {
        if (MC.gameMode == null || !MC.gameMode.isDestroying()) return null;
        if (MC.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK) return hit.getBlockPos();
        return null;
    }

    /** 只在真有新矿时提示。晚到的回包算到下一轮提示里。 */
    private static void reportNewOres() {
        if (newOres == 0) return;
        log("新发现 " + newOres + " 个矿,共 " + displayedOres.size() + " 个", ChatFormatting.GREEN);
        newOres = 0;
        syncAutoMine(false);
    }

    private static Iterable<BlockPos> cube(BlockPos center, int r) {
        return BlockPos.betweenClosed(center.offset(-r, -r, -r), center.offset(r, r, r));
    }

    /**
     * 规划本轮要发包的目标格。可达 = 与服务器同口径的 isWithinBlockInteractionRange(pos, 1.0);
     * 要揭示的 = 可达、客户端看是非空气、服务器还没回过、且没被放弃的格子;发包点只能选可达格(不可达的服务器直接丢)。
     */
    private static List<BlockPos> planTargets(LocalPlayer player, ClientLevel level) {
        List<BlockPos> reachable = new ArrayList<>();
        Set<BlockPos> uncovered = new HashSet<>();
        int r = Math.min(radius, reachRadius(player));
        BlockPos mining = miningTarget();
        for (BlockPos p : cube(player.blockPosition(), r + 1)) {
            if (!player.isWithinBlockInteractionRange(p, 1.0)) continue;
            BlockPos pos = p.immutable();
            if (pos.getY() >= triggerMaxY) continue;
            if (pos.equals(mining)) continue;
            reachable.add(pos);
            if (level.getBlockState(pos).isAir() || revealed.contains(pos)) continue;
            if (attempts.getOrDefault(pos, 0) < MAX_ATTEMPTS) uncovered.add(pos);
        }
        if (uncovered.isEmpty()) return List.of();
        Set<BlockPos> reachableSet = new HashSet<>(reachable);

        // 1. 点阵点全发,一个包揭一片;揭不到任何新格子的点阵点跳过
        List<BlockPos> targets = new ArrayList<>();
        for (BlockPos pos : reachable) {
            if (!isLatticePoint(pos) || revealGain(pos, uncovered) == 0) continue;
            targets.add(pos);
            markCovered(uncovered, pos);
        }

        // 2. 边缘补漏:点阵点落在可达区外的那些格子,挑一个能多盖几格的可达点补发
        for (BlockPos q : new ArrayList<>(uncovered)) {
            if (!uncovered.contains(q)) continue;
            BlockPos best = bestSenderFor(q, reachableSet, uncovered);
            if (best == null) continue; // 周围没有任何可达点能揭到它,放弃
            targets.add(best);
            markCovered(uncovered, best);
        }
        return targets;
    }

    /** 在能揭到 q 的可达点里挑"顺带还能揭最多未揭格"的那个;没有返回 null。 */
    private static BlockPos bestSenderFor(BlockPos q, Set<BlockPos> reachableSet, Set<BlockPos> uncovered) {
        BlockPos best = null;
        int bestGain = 0;
        for (Vec3i v : ball()) {
            BlockPos p = q.offset(v);
            if (!reachableSet.contains(p)) continue;
            int gain = revealGain(p, uncovered);
            if (gain <= bestGain) continue;
            best = p;
            bestGain = gain;
        }
        return best;
    }

    /** 对 p 发一个包能揭到多少个未揭格。 */
    private static int revealGain(BlockPos p, Set<BlockPos> uncovered) {
        int gain = 0;
        for (Vec3i o : ball()) {
            if (uncovered.contains(p.offset(o))) gain++;
        }
        return gain;
    }

    /** 选定 target 发包:它球里的格子本轮不再需要别的包,并记一次覆盖尝试。 */
    private static void markCovered(Set<BlockPos> uncovered, BlockPos target) {
        for (Vec3i v : ball()) {
            BlockPos pos = target.offset(v);
            uncovered.remove(pos);
            attempts.merge(pos, 1, Integer::sum);
        }
    }

    // ===== 渲染 =====

    /**
     * Fabric LevelRenderEvents.COLLECT_SUBMITS 回调:把高亮方块作为自定义几何体交给原版的 submit 管线画。
     * 上下文里的 PoseStack 以相机为原点,顶点坐标要减掉相机位置。
     */
    private static void onRender(LevelRenderContext ctx) {
        ClientLevel level = MC.level;
        if (!running || level == null || displayedOres.isEmpty()) return;

        // 挖掉的当场剔除(客户端预测先于服务器回包)
        displayedOres.removeIf(pos -> pos.getY() >= triggerMaxY || !targetOres.contains(level.getBlockState(pos).getBlock()));
        if (displayedOres.isEmpty()) return;

        CameraRenderState camera = ctx.levelState().cameraRenderState;
        Vec3 cam = camera.pos;
        SubmitNodeCollector collector = ctx.submitNodeCollector();
        collector.submitCustomGeometry(ctx.poseStack(), TrueSightRenderTypes.ESP_QUADS, (pose, buf) -> {
            for (BlockPos pos : displayedOres) {
                fillBox(pose, buf, ESP_COLOR, (float) (pos.getX() - cam.x), (float) (pos.getY() - cam.y), (float) (pos.getZ() - cam.z));
            }
        });
        // 只给离相机最近的一个矿画射线;原版 Camera 的 FORWARDS 是 (0,0,-1),按相机朝向旋转就是视线方向
        BlockPos nearest = nearestOre(cam);
        Vector3f start = new Vector3f(0, 0, -TRACER_START).rotate(camera.orientation);
        Vector3f end = new Vector3f((float) (nearest.getX() + 0.5 - cam.x), (float) (nearest.getY() + 0.5 - cam.y), (float) (nearest.getZ() + 0.5 - cam.z));
        Vector3f dir = end.sub(start, new Vector3f()).normalize();
        collector.submitCustomGeometry(ctx.poseStack(), TrueSightRenderTypes.ESP_LINES, (pose, buf) -> {
            lineVertex(buf, pose, start, dir);
            lineVertex(buf, pose, end, dir);
        });
    }

    /** displayedOres 非空时离 cam 最近的矿。 */
    private static BlockPos nearestOre(Vec3 cam) {
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (BlockPos pos : displayedOres) {
            double d = cam.distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
            if (d >= bestDist) continue;
            best = pos;
            bestDist = d;
        }
        return best;
    }

    /** 线段顶点:原版 LINES 管线靠 normal 拿线方向、按 setLineWidth 的像素宽度展开。 */
    private static void lineVertex(VertexConsumer buf, PoseStack.Pose pose, Vector3f p, Vector3f dir) {
        buf.addVertex(pose, p.x, p.y, p.z).setColor(TRACER_COLOR).setNormal(pose, dir.x, dir.y, dir.z).setLineWidth(TRACER_WIDTH);
    }

    /** 以 (minX, minY, minZ) 为角的单位立方体,六个面各一个四边形。 */
    private static void fillBox(PoseStack.Pose pose, VertexConsumer buf, int color, float minX, float minY, float minZ) {
        float maxX = minX + 1, maxY = minY + 1, maxZ = minZ + 1;

        vertex(buf, pose, color, minX, minY, minZ);
        vertex(buf, pose, color, maxX, minY, minZ);
        vertex(buf, pose, color, maxX, minY, maxZ);
        vertex(buf, pose, color, minX, minY, maxZ);

        vertex(buf, pose, color, minX, maxY, minZ);
        vertex(buf, pose, color, minX, maxY, maxZ);
        vertex(buf, pose, color, maxX, maxY, maxZ);
        vertex(buf, pose, color, maxX, maxY, minZ);

        vertex(buf, pose, color, minX, minY, minZ);
        vertex(buf, pose, color, minX, maxY, minZ);
        vertex(buf, pose, color, maxX, maxY, minZ);
        vertex(buf, pose, color, maxX, minY, minZ);

        vertex(buf, pose, color, minX, minY, maxZ);
        vertex(buf, pose, color, maxX, minY, maxZ);
        vertex(buf, pose, color, maxX, maxY, maxZ);
        vertex(buf, pose, color, minX, maxY, maxZ);

        vertex(buf, pose, color, minX, minY, minZ);
        vertex(buf, pose, color, minX, minY, maxZ);
        vertex(buf, pose, color, minX, maxY, maxZ);
        vertex(buf, pose, color, minX, maxY, minZ);

        vertex(buf, pose, color, maxX, minY, minZ);
        vertex(buf, pose, color, maxX, maxY, minZ);
        vertex(buf, pose, color, maxX, maxY, maxZ);
        vertex(buf, pose, color, maxX, minY, maxZ);
    }

    private static void vertex(VertexConsumer buf, PoseStack.Pose pose, int color, float x, float y, float z) {
        buf.addVertex(pose, x, y, z).setColor(color);
    }
}
