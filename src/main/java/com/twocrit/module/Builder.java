package com.twocrit.module;

import com.twocrit.module.builder.BedDefenseFeature;
import com.twocrit.module.builder.BedDefensePresets;
import com.twocrit.module.builder.BlockInFeature;
import com.twocrit.module.builder.BuilderFeature;
import com.twocrit.module.builder.BuilderPlacer;
import com.twocrit.module.builder.BuilderRender;
import com.twocrit.module.builder.HeadHitterFeature;
import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.MovementInputStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.MovementInput;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.EventPriority;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * OpenAdjust's Builder, adapted to this client's settings and placement plumbing.
 *
 * <p>The module is the host for the same three features the source exposes: Bed Defense,
 * Block In and Head Hitter. Each feature only decides which cells should be filled; the shared
 * {@link BuilderPlacer} picks the material slot, requests the rotation and sends the click.
 * The three features therefore behave consistently with Scaffold and do not each carry a
 * private copy of the placement rules.</p>
 */
public class Builder extends Module {

    public static final String FEATURE_BED_DEFENSE = "Bed Defense";
    public static final String FEATURE_BLOCK_IN = "Block In";
    public static final String FEATURE_HEAD_HITTER = "Head Hitter";

    private static final String[] FEATURES = {
            FEATURE_BED_DEFENSE, FEATURE_BLOCK_IN, FEATURE_HEAD_HITTER
    };

    private final Minecraft mc = Minecraft.getMinecraft();
    private final ModeSetting featureSetting = new ModeSetting("Feature", FEATURES, 0);
    private final ModeSetting presetSetting = new ModeSetting("Preset",
            BedDefensePresets.names(), 1);
    private final SliderSetting bedRangeSetting = new SliderSetting("Bed Range",
            16.0D, 4.0D, 32.0D, 1.0D);
    private final SliderSetting waitSetting = new SliderSetting("Wait to Place",
            0.0D, 0.0D, 3.0D, 1.0D);
    private final BooleanSetting optimizeMovementSetting =
            new BooleanSetting("Optimize Movement", false);
    private final BooleanSetting rotationsSetting = new BooleanSetting("Rotations", true);
    private final BooleanSetting renderSetting = new BooleanSetting("Render", true);

    private final BuilderPlacer placer = new BuilderPlacer(this);
    private final BuilderRender renderer = new BuilderRender(this);
    private BuilderFeature feature;
    private String featureKey;
    private String presetKey;
    private boolean suspended;

    public Builder() {
        super("Builder", Category.COMBAT);
        settings.add(featureSetting);
        settings.add(presetSetting);
        settings.add(bedRangeSetting);
        settings.add(waitSetting);
        settings.add(optimizeMovementSetting);
        settings.add(rotationsSetting);
        settings.add(renderSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public void onEnable() {
        suspended = false;
        featureKey = null;
        presetKey = preset();
        feature = null;
        placer.clearTarget();
        syncFeature();
    }

    @Override
    public void onDisable() {
        if (feature != null) feature.reset();
        feature = null;
        featureKey = null;
        presetKey = null;
        suspended = false;
        placer.clearTarget();
        MovementInputStack.uninstall("Builder");
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == presetSetting || setting == bedRangeSetting) {
            return FEATURE_BED_DEFENSE.equals(selectedFeature());
        }
        if (setting == waitSetting) {
            return FEATURE_BED_DEFENSE.equals(selectedFeature())
                    || FEATURE_BLOCK_IN.equals(selectedFeature());
        }
        if (setting == optimizeMovementSetting) {
            return FEATURE_BED_DEFENSE.equals(selectedFeature())
                    || FEATURE_BLOCK_IN.equals(selectedFeature());
        }
        return true;
    }

    @Override
    public String getTag() {
        return feature == null ? selectedFeature() : feature.status();
    }

    public BuilderPlacer placer() {
        return placer;
    }

    public int waitToPlace() {
        return (int) Math.round(waitSetting.getValue());
    }

    public boolean rotations() {
        return rotationsSetting.getValue();
    }

    public boolean renderVisuals() {
        return renderSetting.getValue();
    }

    public boolean optimizeMovement() {
        return optimizeMovementSetting.getValue();
    }

    public int bedRange() {
        return (int) Math.round(bedRangeSetting.getValue());
    }

    public String preset() {
        String value = presetSetting.getValue();
        return value == null ? BedDefensePresets.names()[0] : value;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || player.isDead
                || mc.currentScreen != null) {
            placer.clearTarget();
            return;
        }
        if (scaffoldPlaceReady()) {
            if (!suspended) {
                // Only the pending click is dropped. Resetting the feature would throw away
                // Bed Defense's bed and fallback anchor, and the plan could not be rebuilt.
                placer.clearTarget();
                suspended = true;
            }
            return;
        }
        suspended = false;
        syncFeature();
        if (feature == null) return;
        if (FEATURE_BED_DEFENSE.equals(featureKey) && !preset().equals(presetKey)) {
            // A different layout is a different set of cells; keeping the old target would
            // finish the previous preset with the new name on the module.
            feature.reset();
            presetKey = preset();
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickStart(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (feature == null || suspended || mc.currentScreen != null) return;
        // The solve and its aim left with the end of the previous tick, so the server still
        // holds exactly the position and rotation that click was solved against.
        placer.click();
        MovementInputStack.install("Builder", 260, BuilderInput::new);
    }

    /**
     * Solves after movement, before SilentLook installs the aim and before vanilla builds the
     * movement packet. That packet then carries the position and rotation the next tick's
     * click is judged against, which is the window Scaffold places from.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public void onPlayerSolveTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !isEnabled()) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        if (feature == null || suspended || mc.currentScreen != null) return;
        // Scaffold solved at HIGH and has already armed its own click for this window.
        if (scaffoldPlaceReady()) return;
        feature.update();
        placer.tick();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTickEnd(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (event.player == null || event.player != mc.thePlayer) return;
        MovementInputStack.uninstall("Builder");
    }

    private void syncFeature() {
        String nextKey = selectedFeature();
        if (nextKey.equals(featureKey) && feature != null) return;
        if (feature != null) feature.reset();
        featureKey = nextKey;
        if (FEATURE_BLOCK_IN.equals(nextKey)) {
            feature = new BlockInFeature(this);
        } else if (FEATURE_HEAD_HITTER.equals(nextKey)) {
            feature = new HeadHitterFeature(this);
        } else {
            feature = new BedDefenseFeature(this);
        }
        feature.activate();
    }

    private String selectedFeature() {
        String value = featureSetting.getValue();
        if (FEATURE_BLOCK_IN.equals(value)) return FEATURE_BLOCK_IN;
        if (FEATURE_HEAD_HITTER.equals(value)) return FEATURE_HEAD_HITTER;
        return FEATURE_BED_DEFENSE;
    }

    private boolean scaffoldPlaceReady() {
        Module scaffold = com.twocrit.TwoCrit.INSTANCE == null ? null
                : com.twocrit.TwoCrit.INSTANCE.moduleManager.getModule("Scaffold");
        return scaffold instanceof Scaffold && scaffold.isEnabled()
                && ((Scaffold) scaffold).isPlaceReady();
    }

    /** A wrapper that lets the selected feature steer or hold jump for this player tick. */
    private final class BuilderInput extends MovementInput {

        private final MovementInput delegate;

        private BuilderInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = delegate.moveForward;
            moveStrafe = delegate.moveStrafe;
            jump = delegate.jump;
            sneak = delegate.sneak;
            if (feature != null) feature.applyMovement(this);
        }
    }
}
