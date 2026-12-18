package com.twocrit.module;

import com.twocrit.settings.BooleanSetting;
import com.twocrit.settings.Setting;
import com.twocrit.settings.SliderSetting;
import com.twocrit.util.EspRenderer;
import com.twocrit.util.MovementInputStack;
import com.twocrit.util.PacketBus;
import com.twocrit.util.RenderUtil;
import com.twocrit.util.Targets;
import com.twocrit.util.TimerArbiter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.multiplayer.WorldClient;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.network.Packet;
import net.minecraft.network.play.client.C02PacketUseEntity;
import net.minecraft.network.play.server.S07PacketRespawn;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.util.Vec3;
import net.minecraftforge.client.event.RenderWorldLastEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.util.List;
import java.util.Locale;

/**
 * Lag-range timer module, ported from OpenAugustus LagRange.
 *
 * <p>The source freezes the client for a few ticks, catches the ticks up in one frame, and can
 * freeze a second time when Stop is on. Forge has no game-loop elapsed-tick hook, so this port
 * uses the shared {@link TimerArbiter}: a tiny timer speed holds the client still while real
 * time passes, then a calculated fast speed runs the missed ticks in one burst. Predict Ticks
 * checks whether the target will enter reach, Stop adds the second hold and STap, and the
 * target filters reuse the client's shared Targets rows. The reach prediction is a
 * lightweight motion model rather than the source's full collision trajectory.</p>
 */
public class LagRange extends Module {

    private static final String SOURCE = "LagRange";
    private static final String STAP_SOURCE = "LagRange.STap";
    private static final float FREEZE_SPEED = 0.0001F;
    private static final double REACH = 3.0D;
    private static final double TICK_MILLIS = 50.0D;
    private static final long MIN_START_GAP_NANOS = 50_000_000L;

    private enum State {
        NOTHING,
        CHARGE1,
        TIMER1,
        CHARGE2,
        TIMER2
    }

    private final SliderSetting predictTicksSetting =
            new SliderSetting("Predict Ticks", "PredictTicks", 5, 1, 7, 1);
    private final SliderSetting ticksSetting =
            new SliderSetting("Ticks", "Ticks", 3, 1, 7, 1);
    private final BooleanSetting onlyOnGroundSetting =
            new BooleanSetting("Only on Ground", "OnlyOnGround", false);
    private final BooleanSetting notInLiquidSetting =
            new BooleanSetting("Not in Liquid", "NotInLiquid", false);
    private final BooleanSetting stopSetting = new BooleanSetting("Stop", "Stop", false);
    private final BooleanSetting sTapSetting = new BooleanSetting("STap", "STap", false);
    private final SliderSetting delayAfterAttackSetting =
            new SliderSetting("Delay after Attack", "DelayAfterAttack", 0, 0, 10000, 50);
    private final SliderSetting delayBetweenLagsSetting =
            new SliderSetting("Delay between Lags", "DelayBetweenLags", 0, 0, 10000, 50);
    private final SliderSetting stopEarlySetting =
            new SliderSetting("Stop Early", "StopEarly", 0, 0, 3, 1);
    private final BooleanSetting onlyWhileAuraSetting =
            new BooleanSetting("Only While Aura", "OnlyWhileAura", true);
    private final SliderSetting preAimRangeSetting =
            new SliderSetting("Pre Aim Range", "PreAimRange", 4.0D, 0.0D, 15.0D, 0.5D);
    private final BooleanSetting debugSetting = new BooleanSetting("Debug", "Debug", false);
    private final BooleanSetting onlyInThirdPersonSetting =
            new BooleanSetting("Only in Third Person", "OnlyInThirdPerson", true);
    private final SliderSetting timeDebugSetting =
            new SliderSetting("Time Debug Displayed", "TimeDebugDisplayed", 1.0D, 0.1D, 10.0D, 0.1D);

    private final Minecraft mc = Minecraft.getMinecraft();
    private volatile int selfEntityId = -1;
    private volatile boolean velocityReceived;
    private volatile boolean abortRequested;
    private volatile long lastAttackTimeMs;

    private State state = State.NOTHING;
    private int charge1Ticks;
    private int catchupRemaining;
    private long charge1StartedNanos;
    private long charge2StartedNanos;
    private long lastLagTimeMs;
    private long lastLagEndNanos;
    private long lastRenderNanos;
    private double lastFrameMs = 50.0D;
    private boolean timerOwned;
    private boolean inHitRangeAfterCharge;
    private WorldClient lastWorld;

    private AxisAlignedBB debugStartBounds;
    private AxisAlignedBB debugEndBounds;
    private Vec3 debugStartPos;
    private long debugDisplayStartMs;
    private int debugTotalTicks;
    private int debugElapsedTicks;
    private boolean debugPending;

    public LagRange() {
        super(SOURCE, Category.EXPLOITS);
        onlyWhileAuraSetting.setGroup("Targets");
        preAimRangeSetting.setGroup("Targets");
        debugSetting.setGroup("Debug");
        onlyInThirdPersonSetting.setGroup("Debug");
        timeDebugSetting.setGroup("Debug");
        settings.add(predictTicksSetting);
        settings.add(ticksSetting);
        settings.add(onlyOnGroundSetting);
        settings.add(notInLiquidSetting);
        settings.add(stopSetting);
        settings.add(sTapSetting);
        settings.add(delayAfterAttackSetting);
        settings.add(delayBetweenLagsSetting);
        settings.add(stopEarlySetting);
        settings.add(onlyWhileAuraSetting);
        settings.add(preAimRangeSetting);
        settings.add(debugSetting);
        settings.add(onlyInThirdPersonSetting);
        settings.add(timeDebugSetting);
        MinecraftForge.EVENT_BUS.register(this);
        PacketBus.subscribe(SOURCE + ".Inbound", PacketBus.Direction.INBOUND, 0, this::onInbound);
        PacketBus.subscribe(SOURCE + ".Outbound", PacketBus.Direction.OUTBOUND, 0,
                this::onOutbound);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == sTapSetting) return stopSetting.getValue();
        if (setting == preAimRangeSetting) return !onlyWhileAuraSetting.getValue();
        if (setting == onlyInThirdPersonSetting || setting == timeDebugSetting) {
            return debugSetting.getValue();
        }
        return super.isSettingVisible(setting);
    }

    @Override
    public String getTag() {
        return state == State.NOTHING ? null : "Lag";
    }

    private void onInbound(PacketBus.Event event) {
        if (!isEnabled()) return;
        Packet packet = event.packet();
        if (packet instanceof S12PacketEntityVelocity) {
            if (selfEntityId >= 0
                    && ((S12PacketEntityVelocity) packet).getEntityID() == selfEntityId) {
                velocityReceived = true;
            }
        } else if (packet instanceof S08PacketPlayerPosLook
                || packet instanceof S07PacketRespawn) {
            abortRequested = true;
        }
    }

    private void onOutbound(PacketBus.Event event) {
        if (!isEnabled()) return;
        Packet packet = event.packet();
        if (packet instanceof C02PacketUseEntity
                && ((C02PacketUseEntity) packet).getAction()
                == C02PacketUseEntity.Action.ATTACK) {
            lastAttackTimeMs = System.currentTimeMillis();
        }
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;

        EntityPlayerSP player = mc.thePlayer;
        if (!isEnabled()) {
            if (state != State.NOTHING || timerOwned) stopTimerNow();
            resetState();
            return;
        }
        if (player == null || mc.theWorld == null || player.isDead || player.isSpectator()) {
            if (state != State.NOTHING || timerOwned) stopTimerNow();
            resetState();
            return;
        }
        selfEntityId = player.getEntityId();
        if (mc.theWorld != lastWorld) {
            lastWorld = mc.theWorld;
            if (state != State.NOTHING || timerOwned) stopTimerNow();
            resetState();
            return;
        }
        if (abortRequested) {
            abortRequested = false;
            if (state != State.NOTHING || timerOwned) stopTimerNow();
            resetState();
            return;
        }

        if (state == State.TIMER1 || state == State.TIMER2) {
            handleCatchupTick(System.nanoTime());
            return;
        }
        if (state == State.CHARGE1 || state == State.CHARGE2) {
            // The timer is nearly stopped, but keep the freeze claim if a frame still ticks.
            TimerArbiter.request(SOURCE, TimerArbiter.PRIORITY_LAGRANGE, FREEZE_SPEED);
            timerOwned = true;
            return;
        }

        if (inHitRangeAfterCharge) inHitRangeAfterCharge = false;
        long now = System.nanoTime();
        if (now - lastLagEndNanos < MIN_START_GAP_NANOS) return;
        long realNowMs = System.currentTimeMillis();
        if (lastLagTimeMs != 0L
                && realNowMs - lastLagTimeMs <= Math.round(delayBetweenLagsSetting.getValue())) {
            return;
        }
        int predictTicks = (int) Math.round(predictTicksSetting.getValue());
        EntityLivingBase target = findTarget(player);
        if (!shouldStartCharge(player, target, predictTicks)) return;
        beginCharge();
    }

    @SubscribeEvent
    public void onClientTickEnd(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !debugPending) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || !isEnabled()) {
            debugPending = false;
            return;
        }
        debugElapsedTicks++;
        if (debugElapsedTicks < debugTotalTicks) return;
        debugPending = false;
        double dx = player.posX - debugStartPos.xCoord;
        double dy = player.posY - debugStartPos.yCoord;
        double dz = player.posZ - debugStartPos.zCoord;
        double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
        player.addChatMessage(new ChatComponentText(String.format(Locale.ROOT,
                "[LagRange] Teleported %.3f blocks in %d ticks", distance, debugTotalTicks)));
        debugEndBounds = player.getEntityBoundingBox();
        debugDisplayStartMs = System.currentTimeMillis();
    }

    @SubscribeEvent
    public void onRenderTick(TickEvent.RenderTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        long now = System.nanoTime();
        double frameMs;
        if (lastRenderNanos == 0L) {
            frameMs = 50.0D;
        } else {
            frameMs = (now - lastRenderNanos) / 1_000_000.0D;
            if (frameMs < 1.0D) frameMs = 1.0D;
            if (frameMs > 200.0D) frameMs = 200.0D;
        }
        lastRenderNanos = now;
        lastFrameMs = frameMs;

        if (!isEnabled()) return;
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || player.isDead) {
            if (state != State.NOTHING || timerOwned) stopTimerNow();
            resetState();
            return;
        }
        if (abortRequested) {
            abortRequested = false;
            if (state != State.NOTHING || timerOwned) stopTimerNow();
            resetState();
            return;
        }
        if (state == State.CHARGE1) {
            tickCharge1(player, frameMs);
        } else if (state == State.CHARGE2) {
            tickCharge2(player, frameMs);
        }
    }

    private void beginCharge() {
        state = State.CHARGE1;
        charge1Ticks = 0;
        inHitRangeAfterCharge = false;
        velocityReceived = false;
        abortRequested = false;
        charge1StartedNanos = System.nanoTime();
        lastLagTimeMs = System.currentTimeMillis();
        timerOwned = true;
        TimerArbiter.request(SOURCE, TimerArbiter.PRIORITY_LAGRANGE, FREEZE_SPEED);
    }

    private void tickCharge1(EntityPlayerSP player, double frameMs) {
        long now = System.nanoTime();
        double elapsedMs = (now - charge1StartedNanos) / 1_000_000.0D;
        int elapsedTicks = (int) (elapsedMs / TICK_MILLIS);
        if (elapsedTicks < 1) return;

        int maxTicks = Math.max(1, (int) Math.round(ticksSetting.getValue()));
        EntityLivingBase target = findTarget(player);
        boolean release = elapsedTicks >= maxTicks || velocityReceived
                || shouldReleaseEarly(player, target, elapsedTicks);
        if (!release) return;

        charge1Ticks = Math.max(1, Math.min(10, elapsedTicks));
        inHitRangeAfterCharge = charge1Ticks >= 1 && !velocityReceived
                && canHitTargetAfterTicks(player, target, charge1Ticks);
        lastLagTimeMs = System.currentTimeMillis();
        captureDebug(player, charge1Ticks);
        beginCatchup(State.TIMER1, charge1Ticks, frameMs);
    }

    private void tickCharge2(EntityPlayerSP player, double frameMs) {
        long now = System.nanoTime();
        double elapsedMs = (now - charge2StartedNanos) / 1_000_000.0D;
        int elapsedTicks = (int) (elapsedMs / TICK_MILLIS);
        if (elapsedTicks < 1) return;

        int required = Math.max(1, charge1Ticks);
        if (elapsedTicks < required && !velocityReceived) return;

        int ticks = Math.max(1, Math.min(10, elapsedTicks));
        lastLagTimeMs = System.currentTimeMillis();
        captureDebug(player, ticks);
        beginCatchup(State.TIMER2, ticks, frameMs);
    }

    private void beginCatchup(State catchupState, int ticks, double frameMs) {
        state = catchupState;
        catchupRemaining = Math.max(1, ticks);
        timerOwned = true;
        TimerArbiter.request(SOURCE, TimerArbiter.PRIORITY_LAGRANGE,
                catchupSpeed(catchupRemaining, frameMs));
        TimerArbiter.apply();
    }

    private void handleCatchupTick(long now) {
        if (state == State.TIMER2 && catchupRemaining > 0
                && stopSetting.getValue() && sTapSetting.getValue()
                && inHitRangeAfterCharge && !velocityReceived) {
            MovementInputStack.install(STAP_SOURCE, MovementInputStack.PRIORITY_LAGRANGE,
                    StapInput::new);
        }
        if (catchupRemaining > 0) catchupRemaining--;
        if (catchupRemaining > 0) {
            TimerArbiter.request(SOURCE, TimerArbiter.PRIORITY_LAGRANGE,
                    catchupSpeed(catchupRemaining, lastFrameMs));
            return;
        }

        if (state == State.TIMER1) {
            if (stopSetting.getValue() && inHitRangeAfterCharge) {
                state = State.CHARGE2;
                charge2StartedNanos = now;
                lastLagTimeMs = System.currentTimeMillis();
                timerOwned = true;
                TimerArbiter.request(SOURCE, TimerArbiter.PRIORITY_LAGRANGE, FREEZE_SPEED);
            } else {
                state = State.NOTHING;
                inHitRangeAfterCharge = false;
                lastLagTimeMs = System.currentTimeMillis();
                lastLagEndNanos = now;
                timerOwned = false;
            }
        } else {
            state = State.NOTHING;
            inHitRangeAfterCharge = false;
            lastLagTimeMs = System.currentTimeMillis();
            lastLagEndNanos = now;
            timerOwned = false;
        }
    }

    private float catchupSpeed(int ticks, double frameMs) {
        double ticksPerFrame = Math.max(0.01D, frameMs / 1000.0D * 20.0D);
        double speed = ticks / ticksPerFrame;
        if (speed < 1.05D) speed = 1.05D;
        if (speed > 25.0D) speed = 25.0D;
        return (float) speed;
    }

    private void captureDebug(EntityPlayerSP player, int ticks) {
        if (!debugSetting.getValue()) {
            debugPending = false;
            return;
        }
        if (ticks <= 1) return;
        debugTotalTicks = ticks;
        debugElapsedTicks = 0;
        debugStartBounds = player.getEntityBoundingBox();
        debugStartPos = new Vec3(player.posX, player.posY, player.posZ);
        debugPending = true;
    }

    private EntityLivingBase findTarget(EntityPlayerSP player) {
        if (player == null || mc.theWorld == null) return null;
        Aura aura = Aura.instance();
        EntityLivingBase active = aura != null && aura.isEnabled() ? aura.getTarget() : null;
        if (active != null && (active == player || active.isDead || !active.isEntityAlive()
                || !Targets.canTarget(active))) {
            active = null;
        }
        if (onlyWhileAuraSetting.getValue()) return active;
        if (active != null) return active;

        double range = Math.max(0.0D, preAimRangeSetting.getValue());
        if (range <= 0.0D) return null;
        EntityLivingBase best = null;
        double bestDistance = range * range;
        List<Entity> entities = mc.theWorld.getEntitiesWithinAABBExcludingEntity(player,
                player.getEntityBoundingBox().expand(range, range, range));
        for (Entity object : entities) {
            if (!(object instanceof EntityLivingBase)) continue;
            EntityLivingBase living = (EntityLivingBase) object;
            if (living == player || living.isDead || !living.isEntityAlive()) continue;
            if (!Targets.canTarget(living)) continue;
            double distance = player.getDistanceSqToEntity(living);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = living;
            }
        }
        return best;
    }

    private boolean shouldStartCharge(EntityPlayerSP player, EntityLivingBase target,
                                      int predictTicks) {
        if (onlyOnGroundSetting.getValue() && !player.onGround) return false;
        if (notInLiquidSetting.getValue()
                && (player.isInWater() || player.isInLava())) {
            return false;
        }
        if (target == null || target.ticksExisted < 20) return false;
        if (currentDistance(player, target) < REACH) return false;
        return canHitTargetAfterTicks(player, target, predictTicks);
    }

    private boolean canHitTargetAfterTicks(EntityPlayerSP player, EntityLivingBase target,
                                           int ticks) {
        if (target == null || target.ticksExisted < 20) return false;
        if (System.currentTimeMillis() - lastAttackTimeMs
                < Math.round(delayAfterAttackSetting.getValue())) {
            return false;
        }
        if (onlyOnGroundSetting.getValue() && !player.onGround) return false;
        if (notInLiquidSetting.getValue()
                && (player.isInWater() || player.isInLava())) {
            return false;
        }
        if (currentDistance(player, target) <= REACH) return false;
        return predictedInReach(player, target, ticks);
    }

    private boolean shouldReleaseEarly(EntityPlayerSP player, EntityLivingBase target,
                                       int currentTicks) {
        if (target == null || target.ticksExisted < 20) return true;
        int extra = (int) Math.round(stopEarlySetting.getValue());
        return predictedInReach(player, target, currentTicks + extra);
    }

    private boolean predictedInReach(EntityPlayerSP player, EntityLivingBase target, int ticks) {
        if (ticks < 0) ticks = 0;
        double motionX = clamp(player.motionX, 1.0D);
        double motionZ = clamp(player.motionZ, 1.0D);
        double eyeX = player.posX + motionX * ticks;
        double eyeY = predictY(player, ticks) + player.getEyeHeight();
        double eyeZ = player.posZ + motionZ * ticks;

        double targetX = target.posX + targetMotionX(target) * ticks;
        double targetY = predictY(target, ticks);
        double targetZ = target.posZ + targetMotionZ(target) * ticks;
        float half = target.width / 2.0F;
        AxisAlignedBB box = new AxisAlignedBB(targetX - half, targetY, targetZ - half,
                targetX + half, targetY + target.height, targetZ + half);
        return distanceToBox(new Vec3(eyeX, eyeY, eyeZ), box) <= REACH;
    }

    private static double predictY(Entity entity, int ticks) {
        if (ticks <= 0 || entity.onGround) return entity.posY;
        double y = entity.posY;
        double motionY = entity.motionY;
        if (Math.abs(motionY) < 1.0E-4D) motionY = entity.posY - entity.lastTickPosY;
        for (int i = 0; i < ticks; i++) {
            y += motionY;
            motionY = (motionY - 0.08D) * 0.98D;
        }
        return y;
    }

    private static double targetMotionX(EntityLivingBase target) {
        double motion = target.motionX;
        if (Math.abs(motion) < 1.0E-4D) motion = target.posX - target.lastTickPosX;
        return clamp(motion, 0.7D);
    }

    private static double targetMotionZ(EntityLivingBase target) {
        double motion = target.motionZ;
        if (Math.abs(motion) < 1.0E-4D) motion = target.posZ - target.lastTickPosZ;
        return clamp(motion, 0.7D);
    }

    private static double clamp(double value, double limit) {
        if (Double.isNaN(value) || Double.isInfinite(value)) return 0.0D;
        return Math.max(-limit, Math.min(limit, value));
    }

    private double currentDistance(EntityPlayerSP player, EntityLivingBase target) {
        return distanceToBox(player.getPositionEyes(1.0F), target.getEntityBoundingBox());
    }

    private static double distanceToBox(Vec3 point, AxisAlignedBB box) {
        double x = MathHelper.clamp_double(point.xCoord, box.minX, box.maxX);
        double y = MathHelper.clamp_double(point.yCoord, box.minY, box.maxY);
        double z = MathHelper.clamp_double(point.zCoord, box.minZ, box.maxZ);
        double dx = point.xCoord - x;
        double dy = point.yCoord - y;
        double dz = point.zCoord - z;
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    @SubscribeEvent
    public void onRenderWorld(RenderWorldLastEvent event) {
        if (!isEnabled() || !debugSetting.getValue()) return;
        if (mc.thePlayer == null || mc.theWorld == null) return;
        if (onlyInThirdPersonSetting.getValue() && mc.gameSettings.thirdPersonView == 0) return;
        if (debugStartBounds == null || debugEndBounds == null) return;
        long now = System.currentTimeMillis();
        if (now - debugDisplayStartMs
                > (long) (timeDebugSetting.getValue() * 1000.0D)) {
            return;
        }

        double camX = mc.getRenderManager().viewerPosX;
        double camY = mc.getRenderManager().viewerPosY;
        double camZ = mc.getRenderManager().viewerPosZ;
        EspRenderer.beginWorldBatch(false);
        try {
            Tessellator tessellator = Tessellator.getInstance();
            RenderUtil.drawOutlinedBox(tessellator,
                    debugStartBounds.offset(-camX, -camY, -camZ), 255, 60, 60, 255);
            RenderUtil.drawOutlinedBox(tessellator,
                    debugEndBounds.offset(-camX, -camY, -camZ), 80, 140, 255, 255);
        } finally {
            EspRenderer.endWorldBatch();
        }
    }

    private void stopTimerNow() {
        timerOwned = false;
        TimerArbiter.release(SOURCE);
        TimerArbiter.apply();
    }

    private void resetState() {
        state = State.NOTHING;
        charge1Ticks = 0;
        catchupRemaining = 0;
        inHitRangeAfterCharge = false;
        velocityReceived = false;
        abortRequested = false;
        debugPending = false;
        MovementInputStack.uninstall(STAP_SOURCE);
    }

    private void clearDebug() {
        debugStartBounds = null;
        debugEndBounds = null;
        debugStartPos = null;
        debugDisplayStartMs = 0L;
        debugTotalTicks = 0;
        debugElapsedTicks = 0;
        debugPending = false;
    }

    @Override
    public void onEnable() {
        TimerArbiter.release(SOURCE);
        timerOwned = false;
        lastAttackTimeMs = 0L;
        lastLagTimeMs = 0L;
        lastLagEndNanos = 0L;
        lastRenderNanos = 0L;
        lastFrameMs = 50.0D;
        selfEntityId = mc.thePlayer == null ? -1 : mc.thePlayer.getEntityId();
        lastWorld = mc.theWorld;
        resetState();
        clearDebug();
    }

    @Override
    public void onDisable() {
        if (state != State.NOTHING || timerOwned) stopTimerNow();
        else TimerArbiter.release(SOURCE);
        resetState();
        clearDebug();
        selfEntityId = -1;
    }

    private static final class StapInput extends MovementInput {

        private final MovementInput delegate;

        private StapInput(MovementInput delegate) {
            this.delegate = delegate;
        }

        @Override
        public void updatePlayerMoveState() {
            delegate.updatePlayerMoveState();
            moveForward = -1.0F;
            moveStrafe = 0.0F;
            jump = delegate.jump;
            sneak = delegate.sneak;
        }
    }
}
