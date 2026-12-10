package com.twocrit.module;

import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.PlayerControllerMP;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.network.NetworkManager;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import net.minecraft.world.WorldSettings;

/**
 * LiquidBounce 0.43.0 Reach.
 *
 * <p>The entity range group raises the interaction range from vanilla's 3.0 blocks, and
 * BlockRangeIncrease raises the block interaction range from 4.5/5.0. In 1.8.9 both values are
 * read through {@link PlayerControllerMP#getBlockReachDistance()}, so this installs a controller
 * subclass and returns a range that covers both. Aura attacks read the entity range directly.</p>
 *
 * <p>Adaptive mode adds a bonus scaled by the server-reported ping, so a higher ping gets a
 * little more reach. Static mode leaves the existing two range sliders unchanged.</p>
 */
public class Reach extends Module {

    public static final String MODE_STATIC = "Static";
    public static final String MODE_ADAPTIVE = "Adaptive";

    private final ModeSetting modeSetting = new ModeSetting("Mode", "Reach.Mode",
            new String[]{MODE_STATIC, MODE_ADAPTIVE}, 0);
    private final SliderSetting entityIncreaseSetting =
            new SliderSetting("Range Increase", "Entity.RangeIncrease", 1.0D, 0.0D, 5.0D, 0.05D);
    private final SliderSetting throughWallsSetting =
            new SliderSetting("Through Walls Range", "Entity.ThroughWallsRange", 0.0D, 0.0D, 8.0D, 0.05D);
    private final SliderSetting blockIncreaseSetting =
            new SliderSetting("Block Range Increase", "BlockRangeIncrease", 0.5D, 0.0D, 64.0D, 0.05D);
    private final SliderSetting pingPerBlockSetting =
            new SliderSetting("Ping Per Block", "Reach.PingPerBlock", 200.0D, 25.0D, 1000.0D, 5.0D);
    private final SliderSetting maxPingBonusSetting =
            new SliderSetting("Max Ping Bonus", "Reach.MaxPingBonus", 1.0D, 0.0D, 3.0D, 0.05D);

    private final Minecraft mc = Minecraft.getMinecraft();

    /** The controller that was active before Reach replaced it, restored on disable. */
    private PlayerControllerMP originalController;

    private static Reach instance;

    public Reach() {
        super("Reach", Category.COMBAT);
        settings.add(modeSetting);
        settings.add(entityIncreaseSetting);
        settings.add(throughWallsSetting);
        settings.add(blockIncreaseSetting);
        settings.add(pingPerBlockSetting);
        settings.add(maxPingBonusSetting);
        instance = this;
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == pingPerBlockSetting || setting == maxPingBonusSetting) {
            return MODE_ADAPTIVE.equals(modeSetting.getValue());
        }
        return true;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (isEnabled()) installController();
    }

    /** Entity interaction range: vanilla 3.0 plus the configured increase. */
    public static double extendEntity(double original) {
        Reach reach = instance;
        double range = original;
        if (reach != null && reach.isEnabled()) {
            range = Math.max(range, reach.entityRange());
        }
        return range;
    }

    public static double throughWallsRange() {
        Reach reach = instance;
        if (reach == null || !reach.isEnabled()) return 0.0D;
        return reach.throughWallsSetting.getValue();
    }

    private void installController() {
        if (mc.thePlayer == null || mc.getNetHandler() == null) return;
        PlayerControllerMP current = mc.playerController;
        if (current instanceof ReachPlayerController) return;

        // Keep the exact controller Minecraft was using. A replacement created on disable
        // would lose currentPlayerItem, block-breaking progress and the other interaction
        // state that lives on PlayerControllerMP.
        originalController = current;
        ReachPlayerController replacement = new ReachPlayerController(mc, mc.getNetHandler());
        copyGameType(current, replacement);
        mc.playerController = replacement;
    }

    private void restoreController() {
        PlayerControllerMP current = mc.playerController;
        if (!(current instanceof ReachPlayerController)) return;

        PlayerControllerMP original = originalController;
        originalController = null;
        if (original == null) return;

        copyGameType(current, original);
        mc.playerController = original;
    }

    private static void copyGameType(PlayerControllerMP from, PlayerControllerMP to) {
        try {
            WorldSettings.GameType type = ReflectionHelper.getPrivateValue(PlayerControllerMP.class,
                    from, "currentGameType", "field_78779_k");
            ReflectionHelper.setPrivateValue(PlayerControllerMP.class, to, type,
                    "currentGameType", "field_78779_k");
        } catch (Throwable ignored) {
        }
    }

    /** 1.8.9 has one reach number for blocks and entities; use the larger configured range. */
    private final class ReachPlayerController extends PlayerControllerMP {

        private ReachPlayerController(Minecraft mc, net.minecraft.client.network.NetHandlerPlayClient netHandler) {
            super(mc, netHandler);
        }

        @Override
        public float getBlockReachDistance() {
            float vanilla = super.getBlockReachDistance();
            float bonus = (float) pingBonus();
            float blockRange = vanilla + (float) blockIncreaseSetting.getValue() + bonus;
            float entityRange = 3.0F + (float) entityIncreaseSetting.getValue() + bonus;
            return Math.max(blockRange, entityRange);
        }
    }

    private double entityRange() {
        return 3.0D + entityIncreaseSetting.getValue() + pingBonus();
    }

    /** The server-reported ping of the local player, or zero when unknown. */
    private int ping() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.getNetHandler() == null) return 0;
        NetworkPlayerInfo info = mc.getNetHandler().getPlayerInfo(player.getUniqueID());
        return info == null ? 0 : Math.max(0, info.getResponseTime());
    }

    /**
     * Adaptive's ping bonus: one block per Ping Per Block milliseconds, capped at Max Ping
     * Bonus. Static mode, a missing ping, or a non-positive scale contributes nothing.
     */
    private double pingBonus() {
        if (!MODE_ADAPTIVE.equals(modeSetting.getValue())) return 0.0D;
        int ping = ping();
        if (ping <= 0) return 0.0D;

        double perBlock = pingPerBlockSetting.getValue();
        if (perBlock <= 0.0D) return 0.0D;
        double maxBonus = Math.max(0.0D, maxPingBonusSetting.getValue());
        return Math.min(maxBonus, ping / perBlock);
    }

    @Override
    public String getTag() {
        return String.format("%.2f", entityRange());
    }

    @Override
    public void onEnable() {
        installController();
    }

    @Override
    public void onDisable() {
        restoreController();
    }
}
