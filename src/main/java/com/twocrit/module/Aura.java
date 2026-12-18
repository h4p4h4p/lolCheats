package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.ModeSetting;
import com.twocrit.settings.RangeSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.ClickState;
import com.twocrit.util.CombatArbiter;
import com.twocrit.util.RotationManager;
import com.twocrit.util.RotationSmoother;
import com.twocrit.util.RotationUtil;
import com.twocrit.util.SilentLook;
import com.twocrit.util.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.settings.KeyBinding;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.SharedMonsterAttributes;
import net.minecraft.entity.ai.attributes.AttributeModifier;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemAxe;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemSword;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MouseHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Timer;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.MouseEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Selects visible targets in range, turns toward them and attacks them with AutoClicker-style
 * CPS pacing.
 *
 * Single holds one target; Switch keeps up to Max Targets in the cycle, and each successful hit
 * moves the aim to the next one once the target switch delay has passed. Through Walls allows a
 * hit without a clear line when the target is inside Walls Range. Sword blocking is left to the
 * AutoBlock module, which starts and releases the block on its own.
 *
 * <p>While the module is on it also owns the player's combat input: a manual click on an entity
 * or a manual sword block is dropped, so only the aura's own hits and AutoBlock's blocks reach
 * the server. A click on a block still starts the normal dig.</p>
 */
public class Aura extends Module {

    private static Aura instance;

    public static final String ROTATION_LOCK_VIEW = "Lock View";
    public static final String ROTATION_SILENT = "Silent";

    /** Head, body and leg height as a fraction of the box; the closest visible one is aimed at. */
    private static final double[] AIM_POINT_FRACTIONS = {0.92D, 0.75D, 0.25D};

    public static final String PRIORITY_SMART = "Smart";
    public static final String PRIORITY_DAMAGE = "Damage";
    public static final String PRIORITY_HEALTH = "Health";
    public static final String PRIORITY_DISTANCE = "Distance";

    public static final String TYPE_SINGLE = "Single";
    public static final String TYPE_SWITCH = "Switch";

    private static final String ROTATION_SMOOTHING_GROUP = "Rotation Smoothing";
    private static final String RANGE_GROUP = "Range";
    private static final String CONDITIONS_GROUP = "Conditions";
    /** How long the view may take easing back to the camera, in ticks. */
    private static final int MAX_RETURN_TICKS = 60;

    public static final String NOISE_NONE = "None";
    public static final String NOISE_NORMAL = "Normal";
    public static final String NOISE_EXTRA = "Extra";
    /** Hand noise in degrees: a slight tremble, then a heavy one. */
    private static final double NOISE_NORMAL_DEGREES = 0.6D;
    private static final double NOISE_EXTRA_DEGREES = 2.5D;

    // Silent: the server receives the aim while the camera stays under the player's control.
    private final ModeSetting rotationSetting = new ModeSetting("Rotations",
            new String[]{ROTATION_LOCK_VIEW, ROTATION_SILENT}, 1);
    /** Single holds one target; Switch keeps the Max Targets cycle and the switch delay. */
    private final ModeSetting attackTypeSetting = new ModeSetting("Attack Type",
            new String[]{TYPE_SINGLE, TYPE_SWITCH}, 1);
    private final ModeSetting prioritySetting = new ModeSetting("Priority",
            new String[]{PRIORITY_SMART, PRIORITY_DAMAGE, PRIORITY_HEALTH, PRIORITY_DISTANCE}, 0);
    private final SliderSetting rangeSetting = new SliderSetting("Range", 4.5, 3.0, 8.0, 0.5);
    private final SliderSetting targetsSetting = new SliderSetting("Max Targets", "Targets", 1, 1, 4, 1);
    private final SliderSetting targetSwitchDelaySetting =
            new SliderSetting("Target Switch Delay (ms)", "Target Switch Delay",
                    100, 10, 500, 10);
    private final SliderSetting reachSetting = new SliderSetting("Reach", 3.0, 3.0, 6.0, 0.1);
    private final SliderSetting fovSetting = new SliderSetting("FOV", 180, 1, 360, 1);
    private final RangeSetting cpsSetting = new RangeSetting("CPS", 12, 12, 1, 20, 1);
    private final ModeSetting smoothingSetting = new ModeSetting("Smoothing",
            new String[]{RotationUtil.SMOOTHING_LINEAR, RotationUtil.SMOOTHING_ACCELERATION,
                    RotationUtil.SMOOTHING_ORGANIC, RotationUtil.SMOOTHING_CURVES}, 0);
    /** Hand noise on the aim the packet carries, on top of whichever smoothing is selected. */
    private final ModeSetting noiseSetting = new ModeSetting("Noise",
            new String[]{NOISE_NONE, NOISE_NORMAL, NOISE_EXTRA}, 0);
    private final RangeSetting horizontalSpeedSetting =
            new RangeSetting("Horizontal Speed", 180, 180, 0, 180, 1);
    private final RangeSetting verticalSpeedSetting =
            new RangeSetting("Vertical Speed", 180, 180, 0, 180, 1);
    /** Acceleration limits in degrees per tick squared, used by Acceleration. */
    private final RangeSetting yawAccelerationSetting =
            new RangeSetting("Yaw Acceleration", 20, 25, 1, 180, 1);
    private final RangeSetting pitchAccelerationSetting =
            new RangeSetting("Pitch Acceleration", 20, 25, 1, 180, 1);
    /** OpenAdjust's Organic parameters, used by the Organic smoothing mode. */
    private final SliderSetting organicSpeedSetting =
            new SliderSetting("Max Angle", 60, 10, 180, 1);
    private final SliderSetting driftSetting =
            new SliderSetting("Drift Intensity", 1.2, 0.5, 2.0, 0.1);
    private final SliderSetting jitterSetting =
            new SliderSetting("Jitter Intensity", 0.12, 0.0, 0.3, 0.01);
    private final BooleanSetting wallCheckSetting = new BooleanSetting("Wall Check", true);
    private final BooleanSetting throughWallsSetting = new BooleanSetting("Through Walls", false);
    /** How far a target behind a wall can be hit; only used while Through Walls is on. */
    private final SliderSetting wallsRangeSetting =
            new SliderSetting("Walls Range", 4.0, 3.0, 6.0, 0.5);
    private final BooleanSetting weaponOnlySetting = new BooleanSetting("Weapon Only", false);
    private final BooleanSetting holdAttackSetting = new BooleanSetting("Hold Attack", false);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final List<EntityLivingBase> targets = new ArrayList<>();
    private EntityLivingBase target;
    private int targetIndex;
    /** When the target last changed, for the target switch delay. */
    private long lastTargetSwitch;
    private double clickBudget = 1.0D;
    private final RotationSmoother aim = new RotationSmoother();
    private final Random random = new Random();
    /** This tick's noise, added when the aim is sent and never fed back into the smoother. */
    private float noiseYaw;
    private float noisePitch;
    private boolean aimInitialised;
    /** Minecraft.timer is private; cached for the Lock View target interpolation. */
    private Timer clientTimer;
    /** The mouse helper that replaces vanilla's while Lock View holds a target. */
    private MouseHelper savedMouseHelper;
    private LockViewMouseHelper lockViewMouse;
    /** True while a silent aim is being eased back to the camera after the last target. */
    private boolean returning;
    /** True while a return waits for a screen to close before it takes its next step. */
    private boolean returnPaused;
    private int returnTicks;

    /** Timer's NormalizeDuringCombat checks this instead of keeping a second combat clock. */
    public static boolean hasTarget() {
        return instance != null && instance.isEnabled() && instance.target != null
                && instance.target.isEntityAlive();
    }

    public Aura() {
        super("Aura", Category.COMBAT);
        instance = this;
        smoothingSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        noiseSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        horizontalSpeedSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        verticalSpeedSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        yawAccelerationSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        pitchAccelerationSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        organicSpeedSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        driftSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        jitterSetting.setGroup(ROTATION_SMOOTHING_GROUP);
        rangeSetting.setGroup(RANGE_GROUP);
        reachSetting.setGroup(RANGE_GROUP);
        fovSetting.setGroup(RANGE_GROUP);
        wallsRangeSetting.setGroup(RANGE_GROUP);
        wallCheckSetting.setGroup(CONDITIONS_GROUP);
        throughWallsSetting.setGroup(CONDITIONS_GROUP);
        weaponOnlySetting.setGroup(CONDITIONS_GROUP);
        holdAttackSetting.setGroup(CONDITIONS_GROUP);
        settings.add(rotationSetting);
        settings.add(attackTypeSetting);
        settings.add(prioritySetting);
        settings.add(targetsSetting);
        settings.add(targetSwitchDelaySetting);
        settings.add(rangeSetting);
        settings.add(reachSetting);
        settings.add(fovSetting);
        settings.add(wallsRangeSetting);
        settings.add(cpsSetting);
        settings.add(smoothingSetting);
        settings.add(noiseSetting);
        settings.add(horizontalSpeedSetting);
        settings.add(verticalSpeedSetting);
        settings.add(yawAccelerationSetting);
        settings.add(pitchAccelerationSetting);
        settings.add(organicSpeedSetting);
        settings.add(driftSetting);
        settings.add(jitterSetting);
        settings.add(throughWallsSetting);
        settings.add(wallCheckSetting);
        settings.add(weaponOnlySetting);
        settings.add(holdAttackSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        // A silent aim the server still holds is unwound even with the module off, so turning
        // it off eases the view home through the smoother instead of snapping in one packet.
        if (!isEnabled()) {
            restoreLockViewMouse();
            tickReturn();
            return;
        }

        if (mc.thePlayer == null || mc.theWorld == null || mc.currentScreen != null
                || mc.thePlayer.isDead) {
            reset();
            return;
        }

        if (weaponOnlySetting.getValue() && !holdingWeapon()) {
            reset();
            return;
        }

        List<TargetCandidate> candidates = findTargets();
        if (candidates.isEmpty()) {
            clearTarget();
            restoreLockViewMouse();
            // The server's rotation goes back to the camera on its own curve; the next target
            // then picks up from wherever the view really is.
            beginReturn();
            tickReturn();
            return;
        }

        returning = false;
        EntityLivingBase previousTarget = target;
        updateTargets(candidates);
        target = targets.get(targetIndex);
        if (target != previousTarget) markTargetSwitch();
        syncLockViewMouse();

        EntityLivingBase current = target;
        // Bank this tick's CPS before any gate can hold the hit. Fed only on allowed ticks,
        // the budget made every gated click wait an extra interval and slowed the whole aura.
        boolean due = clickDue();
        runAttack(current, due);

        // Lock View sets the camera at the same frame the mouse input is sampled; Silent keeps
        // its own aim for the packet. Either way the aim is chosen once for this tick.
        aimAt(current);
        // Rise's post-attack stage runs after the click decision and before movement. When
        // Aura is off, AutoBlock's late start pass does the same for its own threat scan.
        AutoBlock.afterAuraTick();
    }

    /** One attack decision on the rotation the last movement packet sent to the server. */
    private void runAttack(EntityLivingBase current, boolean due) {
        boolean canHit = canAttack(current);
        boolean attackNow = !usingOtherItem() && canHit
                && AutoBlock.canAuraAttack()
                && (!holdAttackSetting.getValue() || attackKeyHeld()) && due;
        if (attackNow && HitSelect.suppressing(current)) {
            HitSelect.fakeSwing();
            attackNow = false;
        }
        if (attackNow) {
            HitSelect.consumeSecondHit(current);
            // AutoBlock gates the hit while its block is up. Sending a C07 or C09 here would put
            // a use/release packet in the same tick as the C02, which Grim PacketOrderI flags.
            AutoBlock.beforeAuraAttack();
            if (attack(current)) {
                consumeClick();
                HitSelect.noteHit(current);
                advanceTarget();
            }
        }
    }

    /**
     * Takes the player's own combat input while the aura is on. A manual click on an entity
     * would add a C02 beside the aura's paced hits, so the press is dropped before vanilla
     * turns it into a click. A click on a block is left alone: that click starts the vanilla
     * dig instead of an attack. A sword right click is dropped for the same reason, because
     * vanilla's use item would put a manual block beside AutoBlock's own C08.
     */
    @SubscribeEvent
    public void onMouseInput(MouseEvent event) {
        if (!isEnabled() || !event.buttonstate) return;
        if (mc.currentScreen != null || mc.thePlayer == null || mc.theWorld == null) return;
        if (event.button == 0) {
            // Mining stays vanilla; only an entity under the crosshair would be attacked.
            if (mc.objectMouseOver != null
                    && mc.objectMouseOver.typeOfHit == MovingObjectPosition.MovingObjectType.ENTITY) {
                event.setCanceled(true);
            }
            return;
        }
        if (event.button == 1 && isHoldingSword()) event.setCanceled(true);
    }

    /**
     * The backstop for a sword use that did not come from a mouse press, such as one that was
     * already held when the module turned on. Vanilla gates its air use on this event.
     */
    @SubscribeEvent
    public void onPlayerInteract(PlayerInteractEvent event) {
        if (!isEnabled() || event.entityPlayer != mc.thePlayer) return;
        if (event.action != PlayerInteractEvent.Action.RIGHT_CLICK_AIR
                && event.action != PlayerInteractEvent.Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        if (isHoldingSword()) event.setCanceled(true);
    }

    /** A sword in hand, the only item a right click turns into a block. */
    private boolean isHoldingSword() {
        ItemStack held = mc.thePlayer == null ? null : mc.thePlayer.getHeldItem();
        return held != null && held.getItem() instanceof ItemSword;
    }

    /**
     * Hold Attack gates every swing on the attack key, so the aura keeps aiming but only hits
     * while the player is holding the button themselves. The physical key is checked too,
     * because a click on an entity is swallowed before it can set the binding's state.
     */
    private boolean attackKeyHeld() {
        if (mc.gameSettings == null) return false;
        KeyBinding attack = mc.gameSettings.keyBindAttack;
        if (attack.isKeyDown()) return true;
        int keyCode = attack.getKeyCode();
        if (keyCode < 0) {
            int button = keyCode + 100;
            return button >= 0 && Mouse.isButtonDown(button);
        }
        return keyCode > 0 && Keyboard.isKeyDown(keyCode);
    }

    /**
     * A hit only goes out when the rotation the server already holds really reaches the
     * target. Angles alone were not enough: a hit fired 10 degrees off the aim missed the
     * box the server traces, which is what an impossible-hit check reports.
     */
    private boolean canAttack(EntityLivingBase target) {
        return RotationManager.hasServerRotation()
                && canAttackAt(target, RotationManager.serverYaw(), RotationManager.serverPitch());
    }

    /** A ray hit at the given rotation, or a wall hit inside Walls Range when enabled. */
    private boolean canAttackAt(EntityLivingBase target, float yaw, float pitch) {
        if (!ClickState.canAttack(mc.thePlayer.ticksExisted)) return false;
        if (rayHits(target, yaw, pitch)) return true;
        return throughWallsSetting.getValue()
                && hitDistance(target) <= wallsRangeSetting.getValue();
    }

    /** A sword block the player is holding, whichever module or right-click started it. */
    private boolean isBlockingWithSword() {
        ItemStack held = mc.thePlayer.getHeldItem();
        return mc.thePlayer.isUsingItem() && held != null && held.getItem() instanceof ItemSword;
    }

    /** Eating, drinking or drawing a bow; a sword block is not another item in use. */
    private boolean usingOtherItem() {
        return mc.thePlayer.isUsingItem() && !isBlockingWithSword();
    }

    /**
     * Vanilla's hit test, run over the Reach slider: an eye trace against the box, grown by
     * the same 0.1 vanilla grows it. Range only decides which targets are considered.
     */
    private boolean rayHits(EntityLivingBase target, float yaw, float pitch) {
        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        double yawRadians = Math.toRadians(yaw);
        double pitchRadians = Math.toRadians(pitch);
        double cosPitch = Math.cos(pitchRadians);
        Vec3 direction = new Vec3(-Math.sin(yawRadians) * cosPitch, -Math.sin(pitchRadians),
                Math.cos(yawRadians) * cosPitch);
        double reach = Reach.extendEntity(reachSetting.getValue());
        Vec3 end = eyes.addVector(direction.xCoord * reach,
                direction.yCoord * reach, direction.zCoord * reach);

        float border = target.getCollisionBorderSize();
        MovingObjectPosition hit = interpolatedBox(target, 1.0F)
                .expand(border, border, border).calculateIntercept(eyes, end);
        if (hit == null) return false;

        // A wall between the eye and the box makes the hit impossible no matter how well
        // the angles line up, and vanilla's mouse-over drops the entity in that case too.
        MovingObjectPosition block = mc.theWorld.rayTraceBlocks(eyes, end, false, true, false);
        if (block == null) return true;
        return block.hitVec.squareDistanceTo(eyes) >= hit.hitVec.squareDistanceTo(eyes) - 1.0E-4D;
    }

    /** Minecraft.timer is private; accept both the MCP and SRG field names. */
    private float renderPartialTicks() {
        if (clientTimer == null) {
            clientTimer = ReflectionHelper.getPrivateValue(Minecraft.class, mc,
                    "timer", "field_71428_T");
        }
        return clientTimer == null ? 1.0F : clientTimer.renderPartialTicks;
    }

    private List<TargetCandidate> findTargets() {
        EntityPlayer player = mc.thePlayer;
        double eyeX = player.posX;
        double eyeY = player.posY + player.getEyeHeight();
        double eyeZ = player.posZ;

        float currentYaw = player.rotationYaw;
        float currentPitch = player.rotationPitch;
        float fov = (float) fovSetting.getValue();

        // Reach's entity range group is the 0.43.0 attack range; keep the aura's own range as
        // the floor so a lower Reach setting cannot shrink a deliberately longer Aura range.
        // Through Walls can reach past Range, up to Walls Range, so the scan has to widen too.
        double scanRange = rangeSetting.getValue();
        if (throughWallsSetting.getValue()) {
            scanRange = Math.max(scanRange, wallsRangeSetting.getValue());
        }
        double maxDistance = Reach.extendEntity(scanRange);
        List<TargetCandidate> candidates = new ArrayList<>();

        for (Entity entity : mc.theWorld.loadedEntityList) {
            if (!(entity instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) entity;
            if (!canTarget(living)) continue;

            // Range is measured from the eyes to the closest point on the target's hitbox,
            // rather than to its centre; the centre made the reach depend on target height.
            double distance = hitDistance(living);
            if (distance > maxDistance) continue;

            Vec3 targetPosition = interpolatedPosition(living, 1.0F);
            double targetX = targetPosition.xCoord;
            double targetY = targetPosition.yCoord + living.getEyeHeight();
            double targetZ = targetPosition.zCoord;
            double dx = targetX - eyeX;
            double dy = targetY - eyeY;
            double dz = targetZ - eyeZ;
            double horizontal = Math.sqrt(dx * dx + dz * dz);

            float yaw = (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, horizontal));
            float yawDifference = Math.abs(MathHelper.wrapAngleTo180_float(yaw - currentYaw));
            float pitchDifference = Math.abs(pitch - currentPitch);
            if (yawDifference > fov || pitchDifference > fov) continue;
            if (!throughWallsSetting.getValue() && wallCheckSetting.getValue()
                    && aimPoint(living) == null
                    && hitDistance(living) > Reach.throughWallsRange()) continue;

            candidates.add(new TargetCandidate(living, scoreTarget(living, distance)));
        }

        candidates.sort((a, b) -> Double.compare(a.score, b.score));
        return candidates;
    }

    /** Whether a living entity passes the shared Targets filters, before range or FOV. */
    private boolean canTarget(EntityLivingBase living) {
        return mc.thePlayer != null && Targets.canTarget(living);
    }

    /** Target ordering: OpenAdjust's Smart/Damage/Health/Distance priority options. */
    private double scoreTarget(EntityLivingBase target, double distance) {
        String priority = prioritySetting.getValue();
        double distanceSq = distance * distance;
        if (PRIORITY_DISTANCE.equals(priority)) return distanceSq;

        double health = target.getHealth() + target.getAbsorptionAmount();
        if (PRIORITY_HEALTH.equals(priority)) return health * 100.0D;

        double damage = estimatedDamage(target);
        if (PRIORITY_DAMAGE.equals(priority)) {
            return health + (10000.0D - damage) * 1000.0D;
        }
        return health + (100.0D - damage) + distanceSq / 1000.0D;
    }

    /** A cheap damage estimate, following the base weapon and armour steps OpenAdjust uses. */
    private double estimatedDamage(EntityLivingBase target) {
        if (mc.thePlayer == null) return 0.0D;
        double damage = 1.0D;
        if (mc.thePlayer.getEntityAttribute(SharedMonsterAttributes.attackDamage) != null) {
            damage = mc.thePlayer.getEntityAttribute(SharedMonsterAttributes.attackDamage)
                    .getAttributeValue();
        }
        ItemStack weapon = mc.thePlayer.getHeldItem();
        if (weapon != null) {
            for (AttributeModifier modifier : weapon.getAttributeModifiers()
                    .get("generic.attackDamage")) {
                damage += modifier.getAmount();
            }
        }
        damage *= (25.0D - Math.min(20, target.getTotalArmorValue())) / 25.0D;
        return Math.max(0.0D, damage);
    }

    /**
     * Keeps at most Targets entries in the cycle, preferring the ones already engaged so a
     * new best candidate cannot reset the rotation every tick. Empty slots are filled from
     * the score-ordered scan.
     */
    private void updateTargets(List<TargetCandidate> candidates) {
        int limit = isSingleType() ? 1 : targetsLimit();
        List<EntityLivingBase> next = new ArrayList<>(limit);
        if (limit == 1) {
            // Single holds the engaged target for as long as it is valid. Switch spends the
            // switch delay first, then lets priority choose the best target again.
            EntityLivingBase current = target;
            boolean keepCurrent = current != null && isCandidate(candidates, current)
                    && (isSingleType() || !targetSwitchDelayElapsed());
            next.add(keepCurrent ? current : candidates.get(0).entity);
        } else {
            // The multi-target cycle keeps engaged targets so a hit can move to the next one;
            // priority order decides which new candidates fill the remaining slots.
            for (EntityLivingBase previous : targets) {
                if (next.size() >= limit) break;
                if (isCandidate(candidates, previous)) next.add(previous);
            }
            for (TargetCandidate candidate : candidates) {
                if (next.size() >= limit) break;
                if (!next.contains(candidate.entity)) next.add(candidate.entity);
            }
        }

        targets.clear();
        targets.addAll(next);
        if (target != null && targets.contains(target)) {
            // Keep the selected entity while it is still valid, even if earlier cycle entries
            // dropped out and shifted the list, so only a real target change starts the delay.
            targetIndex = targets.indexOf(target);
        } else if (targetIndex >= targets.size()) {
            targetIndex = 0;
        }
    }

    private boolean isCandidate(List<TargetCandidate> candidates, EntityLivingBase entity) {
        for (TargetCandidate candidate : candidates) {
            if (candidate.entity == entity) return true;
        }
        return false;
    }

    /** The next attack goes to the next target once the switch delay has passed. */
    private void advanceTarget() {
        if (isSingleType() || targets.size() <= 1 || !targetSwitchDelayElapsed()) return;
        targetIndex = (targetIndex + 1) % targets.size();
        target = targets.get(targetIndex);
        markTargetSwitch();
    }

    private boolean targetSwitchDelayElapsed() {
        return System.currentTimeMillis() - lastTargetSwitch >= targetSwitchDelaySetting.getValue();
    }

    private void markTargetSwitch() {
        lastTargetSwitch = System.currentTimeMillis();
    }

    private int targetsLimit() {
        return Math.max(1, Math.min(4, (int) Math.round(targetsSetting.getValue())));
    }

    private boolean isSingleType() {
        return TYPE_SINGLE.equals(attackTypeSetting.getValue());
    }

    /**
     * Chooses this tick's aim. Silent rotations keep a rotation of their own, so the target is
     * handed to the smoother and sampled here for the packet. Lock View rotations are the
     * camera: the target is applied at once, and the mouse helper keeps it locked every frame.
     */
    private void aimAt(EntityLivingBase target) {
        float[] rotations = rotationsTo(target);
        String smoothing = smoothingSetting.getValue();
        // A draw inside each range every tick, like LiquidBounce's speed ranges, so the turn
        // does not step at one flat rate the way a single number would.
        double yawStep = RotationUtil.speed(horizontalSpeedSetting.random());
        double pitchStep = RotationUtil.speed(verticalSpeedSetting.random());

        if (!isSilentRotations()) {
            // OpenAdjust's Lock on applies the whole target delta to the camera every input
            // sample, not a speed-limited turn. Do the same here; applying it at tick start as
            // well covers the first frame before the helper runs.
            aimInitialised = false;
            applyLockViewRotation(1.0F);
            return;
        }

        if (returnPaused) {
            // The view may have moved while a screen was open. Rejoin the rotation the server
            // really holds before aiming, so the new look is a turn and not a jump back.
            returnPaused = false;
            if (RotationManager.hasServerRotation()) {
                aim.reset(RotationManager.serverYaw(), RotationManager.serverPitch());
            }
        }
        if (!aimInitialised) {
            // Start from the rotation the server already holds, so the first look is a turn
            // rather than a jump.
            aim.reset(RotationManager.hasServerRotation() ? RotationManager.serverYaw()
                            : mc.thePlayer.rotationYaw,
                    RotationManager.hasServerRotation() ? RotationManager.serverPitch()
                            : mc.thePlayer.rotationPitch);
            aimInitialised = true;
        }
        if (isAccelerationSmoothing()) {
            aim.setAcceleration(yawAccelerationSetting.getLow(), yawAccelerationSetting.getHigh(),
                    pitchAccelerationSetting.getLow(), pitchAccelerationSetting.getHigh());
        } else if (isOrganicSmoothing()) {
            aim.setOrganic(organicSpeedSetting.getValue(), driftSetting.getValue(),
                    jitterSetting.getValue());
        }
        // One tick's turn, and the value this tick's packet samples below. A silent aim that is
        // still catching up when the packet is built is a look one tick behind the target.
        aim.tick(rotations[0], rotations[1], yawStep, pitchStep, smoothing);
        applyNoise();
        requestSilentAim();
    }

    /**
     * Draws this tick's hand noise. The offset is new every tick and is never fed back into the
     * smoother, so the aim stays on the target and only the rotation the server receives
     * trembles. Pitch gets half the yaw amount: a large pitch wave is what the micro-pitch
     * checks look for.
     */
    private void applyNoise() {
        double amount = noiseDegrees();
        if (amount <= 0.0D) {
            noiseYaw = 0.0F;
            noisePitch = 0.0F;
            return;
        }
        noiseYaw = (float) ((random.nextDouble() * 2.0D - 1.0D) * amount);
        noisePitch = (float) ((random.nextDouble() * 2.0D - 1.0D) * amount * 0.5D);
    }

    /** How far the noise may pull the aim either way, in degrees. */
    private double noiseDegrees() {
        String mode = noiseSetting.getValue();
        if (NOISE_NORMAL.equals(mode)) return NOISE_NORMAL_DEGREES;
        if (NOISE_EXTRA.equals(mode)) return NOISE_EXTRA_DEGREES;
        return 0.0D;
    }

    /**
     * OpenAdjust's Lock on: replace the player's rotation with the target aim on every mouse
     * input sample. The angle is snapped to the sensitivity grid relative to the current
     * camera, and the previous rotation is moved with it so the renderer has no one-tick lag.
     */
    private boolean applyLockViewRotation(float partialTicks) {
        EntityPlayerSP player = mc.thePlayer;
        EntityLivingBase current = target;
        if (!isEnabled() || isSilentRotations() || player == null || current == null
                || mc.theWorld == null || mc.currentScreen != null
                || current.worldObj != mc.theWorld || !current.isEntityAlive()) {
            return false;
        }
        // Freecam has its own camera; never fight it for the player's rotation.
        if (mc.getRenderViewEntity() != player) return false;

        float[] rotations = rotationsTo(current, partialTicks);
        // Keep the delta on the short way around the yaw wrap; without this a target at
        // -179 seen from +179 becomes a nearly full extra turn instead of a two-degree one.
        float baseYaw = MathHelper.wrapAngleTo180_float(player.rotationYaw);
        float targetYaw = MathHelper.wrapAngleTo180_float(rotations[0]);
        float yawDelta = MathHelper.wrapAngleTo180_float(targetYaw - baseYaw);
        float[] snapped = RotationUtil.snapToMouse(baseYaw + yawDelta, rotations[1],
                baseYaw, player.rotationPitch);
        player.rotationYaw = MathHelper.wrapAngleTo180_float(snapped[0]);
        player.rotationPitch = snapped[1];
        player.prevRotationYaw = player.rotationYaw;
        player.prevRotationPitch = player.rotationPitch;
        return true;
    }

    /** Replaces vanilla's mouse helper while Lock View is actively holding a target. */
    private void syncLockViewMouse() {
        boolean wanted = isEnabled() && !isSilentRotations() && target != null
                && mc.thePlayer != null && mc.theWorld != null && mc.currentScreen == null
                && mc.getRenderViewEntity() == mc.thePlayer;
        if (!wanted) {
            restoreLockViewMouse();
            return;
        }
        installLockViewMouse();
    }

    private void installLockViewMouse() {
        if (lockViewMouse != null) return;
        MouseHelper current = mc.mouseHelper;
        if (current == null) return;
        savedMouseHelper = current;
        lockViewMouse = new LockViewMouseHelper(current);
        mc.mouseHelper = lockViewMouse;
    }

    private void restoreLockViewMouse() {
        if (lockViewMouse == null) return;
        if (mc.mouseHelper == lockViewMouse && savedMouseHelper != null) {
            mc.mouseHelper = savedMouseHelper;
        }
        lockViewMouse = null;
        savedMouseHelper = null;
    }

    /** A mouse helper that keeps the camera on the target while Lock View has one. */
    private final class LockViewMouseHelper extends MouseHelper {

        private final MouseHelper delegate;

        private LockViewMouseHelper(MouseHelper delegate) {
            this.delegate = delegate;
        }

        @Override
        public void mouseXYChange() {
            delegate.mouseXYChange();
            deltaX = delegate.deltaX;
            deltaY = delegate.deltaY;
            if (!applyLockViewRotation(renderPartialTicks())) {
                return;
            }
            // The camera was moved directly; letting vanilla apply the physical delta as well
            // would add the player's mouse movement back into the locked view.
            deltaX = 0;
            deltaY = 0;
        }

        @Override
        public void grabMouseCursor() {
            delegate.grabMouseCursor();
            deltaX = 0;
            deltaY = 0;
        }

        @Override
        public void ungrabMouseCursor() {
            delegate.ungrabMouseCursor();
        }
    }

    /**
     * Hands the aim to the packet layer as a whole mouse step from the last one sent. The aim
     * itself stays continuous; only what the server is told is rounded onto the grid a hand
     * moves on.
     */
    private void requestSilentAim() {
        requestSilentAim(CombatArbiter.PRIORITY_COMBAT);
    }

    /**
     * Hands this tick's aim to the arbiter at the given rank: a target aim outranks a
     * placement, while easing back to the camera yields to both.
     */
    private void requestSilentAim(int priority) {
        // The manager snaps this aim onto the mouse grid from the rotation the server already
        // holds, so the packet's delta is a whole mouse count. No per-caller movement mode:
        // SilentLook falls back to the global MoveFix module.
        RotationManager.request("Aura", priority, aim.yaw() + noiseYaw,
                MathHelper.clamp_float(aim.pitch() + noisePitch, -90.0F, 90.0F), true);
    }

    /**
     * Starts easing a silent aim back to the camera. On Lock View rotations the aim already is
     * the camera, so there is nothing to unwind; the view stays on the last target until the
     * player moves it.
     */
    private void beginReturn() {
        if (!aimInitialised) return;
        if (!isSilentRotations()) {
            endReturn();
            return;
        }
        if (returning) return;
        returning = true;
        returnTicks = 0;
    }

    /**
     * One tick's step back to the camera, at the quick end of the configured speeds, so the
     * server sees the view come home through the smoother instead of being snapped back in
     * one packet. Once the aim is within one mouse step of the camera it is sent one last
     * time and the player's own rotation takes over on the next packet.
     */
    private void tickReturn() {
        if (!returning) return;
        if (mc.thePlayer == null || !isSilentRotations()) {
            endReturn();
            return;
        }
        // A screen must not drop the aim. Keep the return pending; when the screen closes it
        // resumes from the rotation the server really holds, so closing the module in the
        // ClickGUI still eases home.
        if (mc.currentScreen != null) {
            returnPaused = true;
            return;
        }
        if (returnPaused) {
            returnPaused = false;
            if (RotationManager.hasServerRotation()) {
                aim.reset(RotationManager.serverYaw(), RotationManager.serverPitch());
            }
        }
        if (++returnTicks > MAX_RETURN_TICKS) {
            endReturn();
            return;
        }

        float cameraYaw = SilentLook.cameraYaw();
        float cameraPitch = SilentLook.cameraPitch();
        // A quick turn home: the top of each range, still stepped by the smoother and rounded
        // onto the mouse grid, so the packet follows the turn instead of jumping to the camera.
        aim.tick(cameraYaw, cameraPitch,
                RotationUtil.speed(horizontalSpeedSetting.getHigh()),
                RotationUtil.speed(verticalSpeedSetting.getHigh()), smoothingSetting.getValue());

        double step = RotationUtil.mouseStep();
        boolean home = step > 0.0D
                && Math.abs(MathHelper.wrapAngleTo180_float(cameraYaw - aim.yaw())) < step
                && Math.abs(cameraPitch - aim.pitch()) < step;

        // Another module may already own this tick's rotation. Returning is the lowest claim,
        // so the arbiter keeps that aim and drops this one instead of overwriting it.
        // Send the final step before the handover: ending first dropped it, and the next
        // packet jumped from the previous aim straight to the camera. The way home is not an
        // aim, so it carries no hand noise.
        noiseYaw = 0.0F;
        noisePitch = 0.0F;
        requestSilentAim(CombatArbiter.PRIORITY_RETURN);
        if (home) {
            endReturn();
        }
    }

    private void endReturn() {
        returning = false;
        returnPaused = false;
        returnTicks = 0;
        aimInitialised = false;
    }

    private String rotationMode() {
        String mode = rotationSetting.getValue();
        return mode == null ? ROTATION_LOCK_VIEW : mode;
    }

    private boolean isSilentRotations() {
        return ROTATION_SILENT.equals(rotationMode());
    }

    private boolean isOrganicSmoothing() {
        return RotationUtil.SMOOTHING_ORGANIC.equals(smoothingSetting.getValue());
    }

    private boolean isAccelerationSmoothing() {
        return RotationUtil.SMOOTHING_ACCELERATION.equals(smoothingSetting.getValue());
    }

    private float[] rotationsTo(EntityLivingBase target) {
        return rotationsTo(target, 1.0F);
    }

    private float[] rotationsTo(EntityLivingBase target, float partialTicks) {
        Vec3 point = aimPoint(target, partialTicks);
        if (point == null) {
            Vec3 position = interpolatedPosition(target, partialTicks);
            point = new Vec3(position.xCoord, position.yCoord + target.getEyeHeight() * 0.9D,
                    position.zCoord);
        }
        Vec3 eyes = mc.thePlayer.getPositionEyes(partialTicks);
        return RotationUtil.getRotations(point, eyes);
    }

    /**
     * The point the aim goes to: whichever of the head, body and leg heights is closest to the
     * eye and actually visible, so the turn is as short as the target allows and the choice no
     * longer has to be configured. A hit aimed through a wall is one the server cannot
     * reproduce, so the fallback is the closest point of the box the eye can see, and null when
     * nothing on the box is exposed.
     */
    private Vec3 aimPoint(EntityLivingBase target) {
        return aimPoint(target, 1.0F);
    }

    private Vec3 aimPoint(EntityLivingBase target, float partialTicks) {
        Vec3 eyes = mc.thePlayer.getPositionEyes(partialTicks);
        float border = target.getCollisionBorderSize();
        AxisAlignedBB box = interpolatedBox(target, partialTicks)
                .expand(border, border, border);
        if (box.isVecInside(eyes)) return eyes;

        double centreX = (box.minX + box.maxX) * 0.5D;
        double centreZ = (box.minZ + box.maxZ) * 0.5D;
        Vec3 best = null;
        double bestDistance = Double.MAX_VALUE;
        for (double fraction : AIM_POINT_FRACTIONS) {
            Vec3 point = new Vec3(centreX,
                    box.minY + (box.maxY - box.minY) * fraction, centreZ);
            if (!clearLine(eyes, point)) continue;
            double distance = eyes.squareDistanceTo(point);
            if (distance < bestDistance) {
                bestDistance = distance;
                best = point;
            }
        }
        if (best != null) return best;

        Vec3 closest = new Vec3(
                MathHelper.clamp_double(eyes.xCoord, box.minX + 0.03D, box.maxX - 0.03D),
                MathHelper.clamp_double(eyes.yCoord, box.minY + 0.03D, box.maxY - 0.03D),
                MathHelper.clamp_double(eyes.zCoord, box.minZ + 0.03D, box.maxZ - 0.03D));
        if (clearLine(eyes, closest)) return closest;
        return null;
    }

    /**
     * The target's box at the rendered position, so the range, wall and aim checks all see the
     * same box.
     */
    private AxisAlignedBB interpolatedBox(EntityLivingBase target, float partialTicks) {
        AxisAlignedBB box = target.getEntityBoundingBox();
        Vec3 position = interpolatedPosition(target, partialTicks);
        double dx = position.xCoord - target.posX;
        double dy = position.yCoord - target.posY;
        double dz = position.zCoord - target.posZ;
        return new AxisAlignedBB(box.minX + dx, box.minY + dy, box.minZ + dz,
                box.maxX + dx, box.maxY + dy, box.maxZ + dz);
    }

    /** The target's position between ticks, which every range, wall and aim check uses. */
    private Vec3 interpolatedPosition(EntityLivingBase target, float partialTicks) {
        return new Vec3(
                target.lastTickPosX + (target.posX - target.lastTickPosX) * partialTicks,
                target.lastTickPosY + (target.posY - target.lastTickPosY) * partialTicks,
                target.lastTickPosZ + (target.posZ - target.lastTickPosZ) * partialTicks);
    }

    private boolean clearLine(Vec3 from, Vec3 to) {
        return mc.theWorld.rayTraceBlocks(from, to, false, true, false) == null;
    }

    private boolean clickDue() {
        // The CPS range replaces the old Jitter percentage: every tick banks a fraction of a
        // click drawn from the range, so the pacing varies without a burst-prone chance roll.
        double cps = cpsSetting.random();
        if (cps <= 0.0D) return false;

        // Two clicks of credit, so a gate that holds a hit costs one interval and not the
        // whole pace; the cap keeps a longer stall from turning into a burst.
        clickBudget = Math.min(2.0D, clickBudget + cps / 20.0D);
        return clickBudget >= 1.0D;
    }

    /** Spends the banked click once the hit really went out. */
    private void consumeClick() {
        clickBudget = Math.max(0.0D, clickBudget - 1.0D);
    }

    private boolean attack(EntityLivingBase target) {
        if (mc.playerController == null || !target.isEntityAlive()) return false;

        // The rotation this hit relies on is the one the previous tick's movement packet
        // carried; canAttack only fires when that ray already reaches the box.
        mc.thePlayer.swingItem();
        mc.playerController.attackEntity(mc.thePlayer, target);
        ClickState.markAttack(mc.thePlayer.ticksExisted);
        return true;
    }

    /** Distance from the player's eyes to the closest point on the target's hitbox. */
    private double hitDistance(EntityLivingBase target) {
        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        AxisAlignedBB box = interpolatedBox(target, 1.0F);
        double x = MathHelper.clamp_double(eyes.xCoord, box.minX, box.maxX);
        double y = MathHelper.clamp_double(eyes.yCoord, box.minY, box.maxY);
        double z = MathHelper.clamp_double(eyes.zCoord, box.minZ, box.maxZ);
        double dx = eyes.xCoord - x;
        double dy = eyes.yCoord - y;
        double dz = eyes.zCoord - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private boolean holdingWeapon() {
        ItemStack held = mc.thePlayer.getHeldItem();
        if (held == null) return false;
        Item item = held.getItem();
        return item instanceof ItemSword || item instanceof ItemAxe;
    }

    /** Clears the target cycle and its switch timer. */
    private void clearTarget() {
        target = null;
        targets.clear();
        targetIndex = 0;
        lastTargetSwitch = 0L;
        clickBudget = 1.0D;
        noiseYaw = 0.0F;
        noisePitch = 0.0F;
    }

    private void reset() {
        restoreLockViewMouse();
        clearTarget();
        if (aimInitialised && isSilentRotations()) {
            // Let the server's rotation return on its own step rather than dropping it. The
            // pause makes the return resume from the server rotation after a reset.
            returning = true;
            returnPaused = true;
            returnTicks = 0;
        } else {
            endReturn();
        }
    }

    private static final class TargetCandidate {

        private final EntityLivingBase entity;
        private final double score;

        private TargetCandidate(EntityLivingBase entity, double score) {
            this.entity = entity;
            this.score = score;
        }
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        // Walls Range only means something while Through Walls is on; that mode replaces the
        // ordinary visibility check.
        if (setting == wallsRangeSetting) return throughWallsSetting.getValue();
        if (setting == wallCheckSetting) return !throughWallsSetting.getValue();
        // Max Targets and the switch delay describe the Switch cycle, not a held target.
        if (setting == targetsSetting || setting == targetSwitchDelaySetting) {
            return !isSingleType();
        }
        // Lock View uses OpenAdjust's instant camera lock; these only affect Silent.
        if (setting == smoothingSetting || setting == noiseSetting) {
            return isSilentRotations();
        }
        // Organic (OpenAdjust's hand model) sets its own turn speed and hand motion.
        if (setting == horizontalSpeedSetting || setting == verticalSpeedSetting) {
            return isSilentRotations() && !isOrganicSmoothing() && !isAccelerationSmoothing();
        }
        if (setting == yawAccelerationSetting || setting == pitchAccelerationSetting) {
            return isSilentRotations() && isAccelerationSmoothing();
        }
        if (setting == organicSpeedSetting || setting == driftSetting
                || setting == jitterSetting) {
            return isSilentRotations() && isOrganicSmoothing();
        }
        return true;
    }

    /** The aura instance, used by AutoBlock. */
    public static Aura instance() {
        return instance;
    }

    /** The target the aura is aiming at, or null when it has none. */
    public EntityLivingBase getTarget() {
        return target;
    }

    /** How many targets the aura currently has in its cycle. */
    @Override
    public String getTag() {
        return Integer.toString(targets.size());
    }

    @Override
    public void onEnable() {
        reset();
        syncLockViewMouse();
    }

    @Override
    public void onDisable() {
        restoreLockViewMouse();
        // Keep the server's silent aim alive and turn it home. Dropping it here made the next
        // packet jump straight to the camera instead of following the smoothed return.
        if (aimInitialised && isSilentRotations()) {
            beginReturn();
        } else {
            endReturn();
        }
        clearTarget();
    }
}
