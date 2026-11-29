package com.potassium.module;

import com.potassium.settings.SliderSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerControllerMP;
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
 */
public class Reach extends Module {

    private final SliderSetting entityIncreaseSetting =
            new SliderSetting("RangeIncrease", "Entity.RangeIncrease", 1.0D, 0.0D, 5.0D, 0.05D);
    private final SliderSetting throughWallsSetting =
            new SliderSetting("ThroughWallsRange", "Entity.ThroughWallsRange", 0.0D, 0.0D, 8.0D, 0.05D);
    private final SliderSetting blockIncreaseSetting =
            new SliderSetting("BlockRangeIncrease", "BlockRangeIncrease", 0.5D, 0.0D, 64.0D, 0.05D);

    private final Minecraft mc = Minecraft.getMinecraft();

    private static Reach instance;

    public Reach() {
        super("Reach", Category.COMBAT);
        settings.add(entityIncreaseSetting);
        settings.add(throughWallsSetting);
        settings.add(blockIncreaseSetting);
        instance = this;
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (isEnabled()) installController();
    }

    /** Entity interaction range: vanilla 3.0 plus the configured increase. */
    public static double extendEntity(double original) {
        Reach reach = instance;
        if (reach == null || !reach.isEnabled()) return original;
        return Math.max(original, 3.0D + reach.entityIncreaseSetting.getValue());
    }

    public static double throughWallsRange() {
        Reach reach = instance;
        return reach == null ? 0.0D : reach.throughWallsSetting.getValue();
    }

    private void installController() {
        if (mc.thePlayer == null || mc.getNetHandler() == null) return;
        PlayerControllerMP current = mc.playerController;
        if (current instanceof ReachPlayerController) return;

        ReachPlayerController replacement = new ReachPlayerController(mc, mc.getNetHandler());
        copyGameType(current, replacement);
        mc.playerController = replacement;
    }

    private void restoreController() {
        PlayerControllerMP current = mc.playerController;
        if (!(current instanceof ReachPlayerController)) return;
        if (mc.getNetHandler() == null) return;

        PlayerControllerMP vanilla = new PlayerControllerMP(mc, mc.getNetHandler());
        copyGameType(current, vanilla);
        mc.playerController = vanilla;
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
            float blockRange = vanilla + (float) blockIncreaseSetting.getValue();
            float entityRange = 3.0F + (float) entityIncreaseSetting.getValue();
            return Math.max(blockRange, entityRange);
        }
    }

    @Override
    public String getTag() {
        return String.format("%.2f", 3.0D + entityIncreaseSetting.getValue());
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
