package com.twocrit.module.builder;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.PlayerCapabilities;
import net.minecraft.potion.Potion;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * A local landing predictor for Head Hitter.
 *
 * <p>OpenAdjust drives a private {@code SimulationPlayer} through the vanilla player update.
 * This client has no such helper, so the port keeps the same idea in a minimal fake player:
 * copy the real player's position, motion, box and input, tick it with jump held, and record
 * the boxes until the first landing. The roof is then one block above the landing cell and a
 * further seven ticks are recorded so the support search can avoid the player's follow-up
 * movement.</p>
 */
public final class HeadHitterSimulation {

    private static final int MAX_FALL_TICKS = 20;
    private static final int POST_LANDING_TICKS = 7;

    private HeadHitterSimulation() {
    }

    public static HeadHitterPlan predict(EntityPlayerSP source, float forward, float strafe) {
        Minecraft mc = Minecraft.getMinecraft();
        if (source == null || mc.theWorld == null || source.isRiding()) return null;

        FakePlayer sim = new FakePlayer(mc.theWorld);
        sim.posX = source.posX;
        sim.posY = source.posY;
        sim.posZ = source.posZ;
        sim.prevPosX = source.prevPosX;
        sim.prevPosY = source.prevPosY;
        sim.prevPosZ = source.prevPosZ;
        sim.lastTickPosX = source.lastTickPosX;
        sim.lastTickPosY = source.lastTickPosY;
        sim.lastTickPosZ = source.lastTickPosZ;
        sim.motionX = source.motionX;
        sim.motionY = source.motionY;
        sim.motionZ = source.motionZ;
        sim.setEntityBoundingBox(source.getEntityBoundingBox());
        sim.width = source.width;
        sim.height = source.height;
        sim.stepHeight = source.stepHeight;
        sim.onGround = source.onGround;
        sim.isCollidedHorizontally = source.isCollidedHorizontally;
        sim.isCollidedVertically = source.isCollidedVertically;
        sim.isCollided = source.isCollided;
        sim.rotationYaw = source.rotationYaw;
        sim.rotationPitch = source.rotationPitch;
        sim.fallDistance = source.fallDistance;
        sim.ticksExisted = source.ticksExisted;
        sim.setSprinting(source.isSprinting());
        sim.movementSpeed = source.getAIMoveSpeed();
        sim.setAIMoveSpeed(sim.movementSpeed);

        PlayerCapabilities capabilities = new PlayerCapabilities();
        capabilities.setFlySpeed(source.capabilities.getFlySpeed());
        capabilities.setPlayerWalkSpeed(source.capabilities.getWalkSpeed());
        capabilities.disableDamage = source.capabilities.disableDamage;
        capabilities.isFlying = source.capabilities.isFlying;
        capabilities.allowFlying = source.capabilities.allowFlying;
        capabilities.isCreativeMode = source.capabilities.isCreativeMode;
        capabilities.allowEdit = source.capabilities.allowEdit;
        sim.capabilities = capabilities;

        for (PotionEffect effect : source.getActivePotionEffects()) {
            sim.addPotionEffect(new PotionEffect(effect));
        }

        sim.movementInput.moveForward = forward;
        sim.movementInput.moveStrafe = strafe;
        sim.movementInput.jump = true;

        List<AxisAlignedBB> boxes = new ArrayList<AxisAlignedBB>(MAX_FALL_TICKS + 10);
        boxes.add(copy(sim.getEntityBoundingBox()));
        boolean airborne = !sim.onGround;
        boolean landed = false;
        for (int tick = 0; tick < MAX_FALL_TICKS; tick++) {
            sim.tick();
            boxes.add(copy(sim.getEntityBoundingBox()));
            if (sim.onGround && airborne) {
                landed = true;
                break;
            }
            if (!sim.onGround) airborne = true;
        }
        if (!landed) return null;

        BlockPos landing = new BlockPos(sim.posX, sim.posY, sim.posZ);
        AxisAlignedBB landingBox = copy(sim.getEntityBoundingBox());
        sim.tick();
        boxes.add(copy(sim.getEntityBoundingBox()));

        BlockPos roof = new BlockPos(sim.posX, landing.getY() + 2, sim.posZ);
        for (int tick = 0; tick < POST_LANDING_TICKS; tick++) {
            sim.tick();
            boxes.add(copy(sim.getEntityBoundingBox()));
        }
        List<AxisAlignedBB> movement = new ArrayList<AxisAlignedBB>(boxes);

        HeadHitterPlan original = new HeadHitterPlan(landing, roof, movement, landingBox);
        if (!BuilderUtil.isReplaceable(roof)
                || !HeadHitterSolver.findSupports(original).isEmpty()) {
            return original;
        }

        List<Candidate> candidates = new ArrayList<Candidate>();
        int minX = MathHelper.floor_double(landingBox.minX);
        int maxX = MathHelper.floor_double(landingBox.maxX - 0.000001D);
        int minZ = MathHelper.floor_double(landingBox.minZ);
        int maxZ = MathHelper.floor_double(landingBox.maxZ - 0.000001D);
        for (int x = minX; x <= maxX; x++) {
            double overlapX = Math.min(landingBox.maxX, x + 1.0D) - Math.max(landingBox.minX, x);
            if (overlapX < 0.15D) continue;
            for (int z = minZ; z <= maxZ; z++) {
                if (x == roof.getX() && z == roof.getZ()) continue;
                double overlapZ = Math.min(landingBox.maxZ, z + 1.0D)
                        - Math.max(landingBox.minZ, z);
                if (overlapZ < 0.15D) continue;
                HeadHitterPlan alternative = new HeadHitterPlan(landing,
                        new BlockPos(x, roof.getY(), z), movement, landingBox);
                for (HeadHitterSupport support : HeadHitterSolver.findSupports(alternative)) {
                    candidates.add(new Candidate(alternative, support, overlapX * overlapZ));
                }
            }
        }

        candidates.sort(new Comparator<Candidate>() {
            @Override
            public int compare(Candidate a, Candidate b) {
                int byLength = Integer.compare(a.support.positions.size(),
                        b.support.positions.size());
                if (byLength != 0) return byLength;
                int byClearance = Double.compare(b.support.clearance, a.support.clearance);
                if (byClearance != 0) return byClearance;
                int byOverlap = Double.compare(b.overlap, a.overlap);
                if (byOverlap != 0) return byOverlap;
                int byX = Integer.compare(a.plan.roof.getX(), b.plan.roof.getX());
                if (byX != 0) return byX;
                return Integer.compare(a.plan.roof.getZ(), b.plan.roof.getZ());
            }
        });
        return candidates.isEmpty() ? original : candidates.get(0).plan;
    }

    private static AxisAlignedBB copy(AxisAlignedBB box) {
        return new AxisAlignedBB(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ);
    }

    private static final class Candidate {

        private final HeadHitterPlan plan;
        private final HeadHitterSupport support;
        private final double overlap;

        private Candidate(HeadHitterPlan plan, HeadHitterSupport support, double overlap) {
            this.plan = plan;
            this.support = support;
            this.overlap = overlap;
        }
    }

    /** The smallest EntityPlayer that still runs vanilla's walking, jumping and collision. */
    private static final class FakePlayer extends EntityPlayer {

        private static final GameProfile PROFILE = new GameProfile(UUID.randomUUID(),
                "BuilderHeadHitter");
        private final MovementInput movementInput = new MovementInput();
        private float movementSpeed = Float.NaN;
        private int sprintingTicksLeft;
        private int sprintToggleTimer;
        private boolean sprintKeyDown;

        private FakePlayer(World world) {
            super(world, PROFILE);
        }

        @Override
        public void setSprinting(boolean sprinting) {
            super.setSprinting(sprinting);
            sprintingTicksLeft = sprinting ? 600 : 0;
        }

        @Override
        public float getAIMoveSpeed() {
            return Float.isNaN(movementSpeed) ? super.getAIMoveSpeed() : movementSpeed;
        }

        @Override
        public void onLivingUpdate() {
            if (sprintingTicksLeft > 0 && --sprintingTicksLeft == 0) setSprinting(false);
            if (sprintToggleTimer > 0) --sprintToggleTimer;

            float oldForward = movementInput.moveForward;
            boolean usingItem = isUsingItem();
            boolean enoughFood = getFoodStats().getFoodLevel() > 6.0F || capabilities.allowFlying;
            if (onGround && !movementInput.sneak && oldForward < 0.8F
                    && movementInput.moveForward >= 0.8F && !isSprinting() && enoughFood
                    && !usingItem && !isPotionActive(Potion.blindness)) {
                if (sprintToggleTimer <= 0 && !sprintKeyDown) {
                    sprintToggleTimer = 7;
                } else {
                    setSprinting(true);
                }
            }
            if (!isSprinting() && movementInput.moveForward >= 0.8F && enoughFood && !usingItem
                    && !isPotionActive(Potion.blindness) && sprintKeyDown) {
                setSprinting(true);
            }
            if (isSprinting() && (movementInput.moveForward < 0.8F
                    || isCollidedHorizontally || !enoughFood)) {
                setSprinting(false);
            }
            super.onLivingUpdate();
        }

        @Override
        protected void updateEntityActionState() {
            super.updateEntityActionState();
            moveStrafing = movementInput.moveStrafe;
            moveForward = movementInput.moveForward;
            isJumping = movementInput.jump;
        }

        public void tick() {
            ++ticksExisted;
            onLivingUpdate();
        }

        @Override
        public boolean isSpectator() {
            return false;
        }

        @Override
        public boolean isServerWorld() {
            return true;
        }

        @Override
        public void onItemUseFinish() {
        }

        @Override
        protected void resetHeight() {
        }

        @Override
        public void spawnRunningParticles() {
        }

        @Override
        public void playSound(String name, float volume, float pitch) {
        }

        @Override
        protected boolean canTriggerWalking() {
            return false;
        }
    }
}
