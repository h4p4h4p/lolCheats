package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ColorSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ChamsRenderer;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.RenderUtil;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.Arrays;
import java.util.List;

/**
 * Player boxes in 2D, 3D, CSGO, Head, Fake2D and Skeleton modes.
 *
 * <p>The 2D pass projects through {@link EspRenderer}, the same shared projection BlockESP
 * uses, and queues every rectangle in one reusable batch for the overlay pass. CSGO uses that
 * same 2D projection and adds a health bar beside each box, with a golden absorption
 * segment stacked on the normal health fill. Head projects one round dot onto every player's
 * head in the overlay pass. 3D, Fake2D and Skeleton use the
 * shared world-space renderer so every module keeps identical geometry and GL state. Corners
 * trims 2D and Fake2D down to their corner segments, and vanilla nametags are left alone.</p>
 *
 * <p>Chams is a toggle here rather than a separate module; it renders a flat silhouette of
 * other players through walls.</p>
 */
public class Esp extends Module {

    public static final String MODE_2D = EspRenderer.MODE_2D;
    public static final String MODE_3D = EspRenderer.MODE_3D;
    public static final String MODE_FAKE_2D = EspRenderer.MODE_FAKE_2D;
    public static final String MODE_SKELETON = EspRenderer.MODE_SKELETON;
    public static final String MODE_CSGO = EspRenderer.MODE_CSGO;
    public static final String MODE_HEAD = EspRenderer.MODE_HEAD;

    public static final String HEALTH_SIDE_LEFT = "Left";
    public static final String HEALTH_SIDE_BOTTOM = "Bottom";
    public static final String HEALTH_SIDE_RIGHT = "Right";

    private static final int FILL_ALPHA = 100;
    private static final int HEALTH_BAR_BACKGROUND = 0xC0000000;
    private static final int HEALTH_BAR_DEFAULT = 0xFF41D95D;
    private static final int HEALTH_BAR_ABSORPTION = 0xFFFFB300;
    private static final String CHAMS_GROUP = "Chams";

    private final ModeSetting modeSetting = new ModeSetting("Mode", EspRenderer.MODES, 1);
    private final SliderSetting rangeSetting =
            new SliderSetting("Range", 512.0D, 1.0D, 512.0D, 1.0D);
    private final BooleanSetting onlyVisibleSetting = new BooleanSetting("Only Visible", false);
    private final BooleanSetting cornersSetting = new BooleanSetting("Corners", false);
    private final ColorSetting colorSetting = new ColorSetting("Color", 0xFFFFFFFF);
    private final ColorSetting healthbarColorSetting =
            new ColorSetting("Healthbar Color", HEALTH_BAR_DEFAULT);
    private final ModeSetting healthSideSetting = new ModeSetting("Healthbar Side",
            new String[]{HEALTH_SIDE_LEFT, HEALTH_SIDE_BOTTOM, HEALTH_SIDE_RIGHT}, 0);
    private final BooleanSetting healthGradientSetting =
            new BooleanSetting("Health Gradient", false);
    private final BooleanSetting healthPercentageSetting =
            new BooleanSetting("Health Percentage", false);
    private final BooleanSetting outlineSetting = new BooleanSetting("Outline", true);
    private final BooleanSetting fillSetting = new BooleanSetting("Fill", true);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", true);
    private final BooleanSetting chamsSetting =
            new BooleanSetting("Enabled", "Chams", false);
    private final ColorSetting chamsColorSetting =
            new ColorSetting("Chams Color", 0xFFFF4D4D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final EspRenderer.RectBatch batch = new EspRenderer.RectBatch();
    private final float[] boxScratch = new float[4];
    private final float[] pointScratch = new float[2];
    /** Seven floats per player: x, y, width, height, health, absorption, max health. */
    private float[] healthBars = new float[32 * 7];
    private int healthBarCount;
    /** Three floats per player: x, y, radius of the Head mode dot. */
    private float[] headDots = new float[32 * 3];
    private int headDotCount;
    /** RenderLivingEvent does not carry a partial tick, so cache the current frame's. */
    private float chamsPartialTicks = 1.0F;

    public Esp() {
        super("ESP", Category.RENDER);
        // This changes which other settings are visible, so the ClickGUI has to rebuild rows.
        healthGradientSetting.setLayoutAffecting(true);
        chamsSetting.setGroup(CHAMS_GROUP);
        chamsColorSetting.setGroup(CHAMS_GROUP);
        settings.add(modeSetting);
        settings.add(rangeSetting);
        settings.add(onlyVisibleSetting);
        settings.add(cornersSetting);
        settings.add(colorSetting);
        settings.add(healthbarColorSetting);
        settings.add(healthSideSetting);
        settings.add(healthGradientSetting);
        settings.add(healthPercentageSetting);
        settings.add(outlineSetting);
        settings.add(fillSetting);
        settings.add(throughWallsSetting);
        settings.add(chamsSetting);
        settings.add(chamsColorSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        String mode = modeSetting.getValue();
        boolean csgo = MODE_CSGO.equals(mode);
        if (setting == healthSideSetting || setting == healthGradientSetting
                || setting == healthPercentageSetting) {
            return csgo;
        }
        if (setting == healthbarColorSetting) return csgo && !healthGradientSetting.getValue();
        if (setting == cornersSetting) {
            return MODE_2D.equals(mode) || MODE_FAKE_2D.equals(mode);
        }
        if (setting == outlineSetting || setting == fillSetting) {
            return MODE_3D.equals(mode);
        }
        if (setting == throughWallsSetting) {
            return MODE_3D.equals(mode) || MODE_FAKE_2D.equals(mode) || MODE_SKELETON.equals(mode);
        }
        return true;
    }

    /** Every ESP mode uses this cap; the slider's 512 maximum is enforced even for config edits. */
    private boolean inRange(Entity entity) {
        double range = Math.max(1.0D, Math.min(512.0D, rangeSetting.getValue()));
        return mc.thePlayer.getDistanceSqToEntity(entity) <= range * range;
    }

    /**
     * Only Visible keeps a player while any clear line from the camera reaches the hitbox.
     * Vanilla's canEntityBeSeen traces one line to the target's eyes, so a player whose head
     * was behind a wall but whose body was visible was dropped. It also treats glass, leaves
     * and fences as solid walls. This checks several points on the hitbox and ignores blocks
     * that do not hide the target.
     */
    private boolean passesVisibility(Entity entity) {
        if (!onlyVisibleSetting.getValue()) return true;
        if (mc.thePlayer == null || mc.theWorld == null) return false;
        if (mc.thePlayer.canEntityBeSeen(entity)) return true;

        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        AxisAlignedBB box = entity.getEntityBoundingBox();
        double centerX = (box.minX + box.maxX) * 0.5D;
        double centerZ = (box.minZ + box.maxZ) * 0.5D;
        double height = box.maxY - box.minY;
        // Head top, chest, waist and legs. The top point catches a player peeking over a wall
        // whose eye line is still blocked.
        double[] fractions = {0.98D, 0.75D, 0.45D, 0.15D};
        for (double fraction : fractions) {
            if (clearSight(eyes, new Vec3(centerX, box.minY + height * fraction, centerZ))) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when the line reaches the point without an opaque block in the way. Glass, leaves,
     * fences, slabs and water are see-through for this check; only an opaque cube hides a
     * player.
     */
    private boolean clearSight(Vec3 from, Vec3 to) {
        MovingObjectPosition hit = mc.theWorld.rayTraceBlocks(from, to, false, true, false);
        if (hit == null) return true;
        BlockPos pos = hit.getBlockPos();
        IBlockState state = mc.theWorld.getBlockState(pos);
        Block block = state.getBlock();
        return !block.isOpaqueCube();
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled()) return;
        if (mc.thePlayer == null || mc.theWorld == null) return;

        batch.reset();
        healthBarCount = 0;
        headDotCount = 0;
        if (!EspRenderer.beginFrame(event)) return;

        String mode = modeSetting.getValue();
        if (MODE_2D.equals(mode)) {
            collect2D(event.partialTicks);
        } else if (MODE_CSGO.equals(mode)) {
            collectCsgo(event.partialTicks);
        } else if (MODE_HEAD.equals(mode)) {
            collectHeads(event.partialTicks);
        } else if (MODE_3D.equals(mode)) {
            render3D(event.partialTicks);
        } else {
            renderOtherModes(event.partialTicks);
        }
    }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Post event) {
        if (!isEnabled()) return;
        if (event.type != RenderGameOverlayEvent.ElementType.ALL) return;
        if (batch.size() > 0) batch.draw(colorSetting.getValue());
        drawHeads();
        drawHealthBars();
    }

    /** Fake2D and Skeleton both draw in world space; see EspRenderer for the mode bodies. */
    private void renderOtherModes(float partialTicks) {
        String mode = modeSetting.getValue();
        boolean corners = MODE_FAKE_2D.equals(mode) && cornersSetting.getValue();
        renderWorldMode(mode, corners, partialTicks);
    }

    private void renderWorldMode(String mode, boolean corners, float partialTicks) {
        int color = colorSetting.getValue();
        boolean throughWalls = throughWallsSetting.getValue();

        EspRenderer.beginWorldBatch(throughWalls);
        try {
            for (Entity entity : mc.theWorld.playerEntities) {
                if (entity == mc.thePlayer) continue;
                if (!inRange(entity)) continue;
                if (!passesVisibility(entity)) continue;
                if (AntiBot.isBot(entity)) continue;
                EspRenderer.renderWorld(entity, mode, color, throughWalls, corners, partialTicks);
            }
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    /**
     * World-space boxes the size of the entity's real hitbox, so the outline matches
     * what the server and vanilla ray tracing use rather than an enlarged test box.
     */
    private void render3D(float partialTicks) {
        int color = colorSetting.getValue();
        boolean throughWalls = throughWallsSetting.getValue();
        boolean outline = outlineSetting.getValue();
        boolean fill = fillSetting.getValue();
        if (!outline && !fill) return;

        EspRenderer.beginWorldBatch(throughWalls);
        try {
            for (Entity entity : mc.theWorld.playerEntities) {
                if (entity == mc.thePlayer) continue;
                if (!inRange(entity)) continue;
                if (!passesVisibility(entity)) continue;
                if (AntiBot.isBot(entity)) continue;
                EspRenderer.renderWorld(entity, MODE_3D, color, throughWalls, false,
                        partialTicks, fill ? FILL_ALPHA : 0, outline);
            }
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    private void collect2D(float partialTicks) {
        boolean corners = cornersSetting.getValue();
        List<EntityPlayer> players = mc.theWorld.playerEntities;
        for (int i = 0; i < players.size(); i++) {
            Entity entity = players.get(i);
            if (entity == mc.thePlayer) continue;
            if (!inRange(entity)) continue;
            if (!passesVisibility(entity)) continue;
            if (AntiBot.isBot(entity)) continue;
            if (!EspRenderer.projectBox(entity, partialTicks, boxScratch)) continue;
            batch.addBox(boxScratch[0], boxScratch[1], boxScratch[2], boxScratch[3], corners);
        }
    }

    /** CSGO is strictly the 2D box with a health bar beside it. */
    private void collectCsgo(float partialTicks) {
        List<EntityPlayer> players = mc.theWorld.playerEntities;
        for (int i = 0; i < players.size(); i++) {
            EntityPlayer player = players.get(i);
            if (player == mc.thePlayer) continue;
            if (!inRange(player)) continue;
            if (!passesVisibility(player)) continue;
            if (AntiBot.isBot(player)) continue;
            if (!EspRenderer.projectBox(player, partialTicks, boxScratch)) continue;

            batch.addBox(boxScratch[0], boxScratch[1], boxScratch[2], boxScratch[3], false);

            float health = Math.max(0.0F, player.getHealth());
            float absorption = Math.max(0.0F, player.getAbsorptionAmount());
            addHealthBar(boxScratch[0], boxScratch[1], boxScratch[2], boxScratch[3],
                    health, absorption, player.getMaxHealth());
        }
    }

    /**
     * Head mode puts one round dot on each player's head. The point is projected in the world
     * pass and drawn with the overlay, so the dot stays round and readable at any distance.
     */
    private void collectHeads(float partialTicks) {
        List<EntityPlayer> players = mc.theWorld.playerEntities;
        for (int i = 0; i < players.size(); i++) {
            EntityPlayer player = players.get(i);
            if (player == mc.thePlayer) continue;
            if (!inRange(player)) continue;
            if (!passesVisibility(player)) continue;
            if (AntiBot.isBot(player)) continue;
            if (!EspRenderer.projectBox(player, partialTicks, boxScratch)) continue;

            double x = player.lastTickPosX + (player.posX - player.lastTickPosX) * partialTicks;
            double y = player.lastTickPosY + (player.posY - player.lastTickPosY) * partialTicks
                    + player.height * 0.9D;
            double z = player.lastTickPosZ + (player.posZ - player.lastTickPosZ) * partialTicks;
            if (!EspRenderer.projectPoint(x, y, z, pointScratch)) continue;

            // The projected box height keeps the dot proportional to the head on screen.
            float radius = Math.max(2.0F, Math.min(6.0F, boxScratch[3] * 0.07F));
            addHeadDot(pointScratch[0], pointScratch[1], radius);
        }
    }

    private void addHeadDot(float x, float y, float radius) {
        if ((headDotCount + 1) * 3 > headDots.length) {
            headDots = Arrays.copyOf(headDots, headDots.length * 2);
        }
        int offset = headDotCount * 3;
        headDots[offset] = x;
        headDots[offset + 1] = y;
        headDots[offset + 2] = radius;
        headDotCount++;
    }

    /** Circles are rounded rectangles with a radius of half their size. */
    private void drawHeads() {
        if (headDotCount == 0) return;
        int color = colorSetting.getValue();
        int outline = 0x90000000;
        for (int i = 0; i < headDotCount; i++) {
            int offset = i * 3;
            float x = headDots[offset];
            float y = headDots[offset + 1];
            float radius = headDots[offset + 2];
            RenderUtil.drawRoundedRect(x - radius - 1.0F, y - radius - 1.0F,
                    (radius + 1.0F) * 2.0F, (radius + 1.0F) * 2.0F, radius + 1.0F, outline);
            RenderUtil.drawRoundedRect(x - radius, y - radius,
                    radius * 2.0F, radius * 2.0F, radius, color);
        }
    }

    private void addHealthBar(float x, float y, float width, float height,
                              float health, float absorption, float maxHealth) {
        if ((healthBarCount + 1) * 7 > healthBars.length) {
            healthBars = Arrays.copyOf(healthBars, healthBars.length * 2);
        }
        int offset = healthBarCount * 7;
        healthBars[offset] = x;
        healthBars[offset + 1] = y;
        healthBars[offset + 2] = width;
        healthBars[offset + 3] = height;
        healthBars[offset + 4] = health;
        healthBars[offset + 5] = absorption;
        healthBars[offset + 6] = maxHealth;
        healthBarCount++;
    }

    private void drawHealthBars() {
        if (healthBarCount == 0) return;
        String side = healthSideSetting.getValue();
        boolean bottom = HEALTH_SIDE_BOTTOM.equals(side);
        boolean right = HEALTH_SIDE_RIGHT.equals(side);
        boolean gradient = healthGradientSetting.getValue();
        boolean percentage = healthPercentageSetting.getValue();
        ScaledResolution resolution = percentage ? new ScaledResolution(mc) : null;
        float screenWidth = resolution == null ? 0.0F : resolution.getScaledWidth();
        float screenHeight = resolution == null ? 0.0F : resolution.getScaledHeight();

        for (int i = 0; i < healthBarCount; i++) {
            int offset = i * 7;
            float x = healthBars[offset];
            float y = healthBars[offset + 1];
            float width = healthBars[offset + 2];
            float height = healthBars[offset + 3];
            float health = healthBars[offset + 4];
            float absorption = healthBars[offset + 5];
            float maxHealth = healthBars[offset + 6];
            // The bar covers max health, or the effective health when absorption pushes past it.
            float scale = Math.max(maxHealth, health + absorption);
            float normalFraction = scale > 0.0F ? health / scale : 0.0F;
            float absorptionFraction = scale > 0.0F ? absorption / scale : 0.0F;
            float percentFraction = maxHealth > 0.0F ? health / maxHealth : 0.0F;
            normalFraction = Math.max(0.0F, Math.min(1.0F, normalFraction));
            absorptionFraction = Math.max(0.0F,
                    Math.min(1.0F - normalFraction, absorptionFraction));
            percentFraction = Math.max(0.0F, Math.min(1.0F, percentFraction));
            int fillColor = gradient
                    ? healthGradient(percentFraction) : healthbarColorSetting.getValue();

            if (bottom) {
                float barHeight = Math.max(1.0F, Math.min(2.0F, width / 24.0F));
                float barY = y + height + 2.0F;
                drawBar(x, barY, width, barHeight, normalFraction, absorptionFraction,
                        true, fillColor);
                if (percentage) {
                    drawHealthText(x, barY, width, barHeight, percentFraction, true, false,
                            screenWidth, screenHeight);
                }
            } else {
                float barWidth = Math.max(1.0F, Math.min(2.0F, height / 24.0F));
                float barX = right ? x + width + 2.0F : x - barWidth - 2.0F;
                drawBar(barX, y, barWidth, height, normalFraction, absorptionFraction,
                        false, fillColor);
                if (percentage) {
                    drawHealthText(barX, y, barWidth, height, percentFraction, false, right,
                            screenWidth, screenHeight);
                }
            }
        }
    }

    /** Health and absorption share one bar, with absorption appended to the normal fill. */
    private static void drawBar(float x, float y, float width, float height,
                                float normalFraction, float absorptionFraction,
                                boolean horizontal, int fillColor) {
        boolean hasAbsorption = absorptionFraction > 0.0F;
        boolean hasHealth = normalFraction > 0.0F;

        RenderUtil.drawRect(x, y, width, height, HEALTH_BAR_BACKGROUND);
        if (hasHealth) {
            if (horizontal) {
                RenderUtil.drawRect(x, y, width * normalFraction, height, fillColor);
            } else {
                float normalHeight = height * normalFraction;
                RenderUtil.drawRect(x, y + height - normalHeight, width, normalHeight, fillColor);
            }
        }
        if (hasAbsorption) {
            if (horizontal) {
                RenderUtil.drawRect(x + width * normalFraction, y,
                        width * absorptionFraction, height, HEALTH_BAR_ABSORPTION);
            } else {
                float normalHeight = height * normalFraction;
                RenderUtil.drawRect(x, y + height - normalHeight - height * absorptionFraction,
                        width, height * absorptionFraction, HEALTH_BAR_ABSORPTION);
            }
        }
    }

    private static void drawHealthText(float barX, float barY, float barWidth, float barHeight,
                                       float fraction, boolean horizontal, boolean right,
                                       float screenWidth, float screenHeight) {
        String text = Math.round(fraction * 100.0F) + "%";
        float textWidth = RenderUtil.getGuiTextWidth(text);
        float textHeight = RenderUtil.getGuiTextHeight();
        float textX;
        float textY;
        if (horizontal) {
            textX = barX + barWidth * 0.5F - textWidth * 0.5F;
            textY = barY + barHeight + 2.0F;
            if (textY + textHeight > screenHeight) textY = barY - textHeight - 2.0F;
        } else {
            textY = barY + barHeight * 0.5F - textHeight * 0.5F;
            if (right) {
                textX = barX + barWidth + 2.0F;
                if (textX + textWidth > screenWidth) textX = barX - textWidth - 2.0F;
            } else {
                textX = barX - textWidth - 2.0F;
                if (textX < 0.0F) textX = barX + barWidth + 2.0F;
            }
        }
        RenderUtil.drawGuiString(text, textX, textY, 0xFFFFFFFF);
    }

    /** Red at zero, amber at half, green at full. */
    private static int healthGradient(float fraction) {
        float t = Math.max(0.0F, Math.min(1.0F, fraction));
        int red = t < 0.5F ? 255 : Math.round(510.0F * (1.0F - t));
        int green = t < 0.5F ? Math.round(510.0F * t) : 255;
        return 0xFF000000 | (red << 16) | (green << 8);
    }

    @SubscribeEvent
    public void onRenderLiving(RenderLivingEvent.Pre event) {
        if (!isEnabled() || !chamsSetting.getValue()
                || mc.thePlayer == null || mc.theWorld == null) return;
        if (!(event.entity instanceof EntityPlayer)) return;

        EntityPlayer player = (EntityPlayer) event.entity;
        if (player == mc.thePlayer || player.worldObj != mc.theWorld) return;
        if (AntiBot.isBot(player)) return;

        ChamsRenderer.renderLive(player, event.renderer.getMainModel(),
                event.x, event.y, event.z, chamsPartialTicks, chamsColorSetting.getValue());
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase == TickEvent.Phase.START) chamsPartialTicks = event.renderTickTime;
    }

    @Override
    public void onEnable() {
        batch.reset();
        healthBarCount = 0;
        headDotCount = 0;
    }

    @Override
    public void onDisable() {
        batch.reset();
        healthBarCount = 0;
        headDotCount = 0;
    }
}
