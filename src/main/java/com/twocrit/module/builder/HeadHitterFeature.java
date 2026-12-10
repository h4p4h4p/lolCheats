package com.twocrit.module.builder;

import com.twocrit.module.Builder;
import com.twocrit.module.scaffold.PlacementTarget;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.util.BlockPos;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovementInput;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * OpenAdjust's Head Hitter.
 *
 * <p>While the player is sprinting forward, this predicts the landing, looks for a roof cell
 * above it, and builds the support path that reaches that roof. It only places the next block
 * on the path, so the roof appears one support at a time instead of trying to place an
 * unsupported block in mid-air.</p>
 */
public final class HeadHitterFeature extends BuilderFeature {

    private HeadHitterPlan plan;
    private boolean checkedEarlyJump;
    private int airTicks;

    public HeadHitterFeature(Builder builder) {
        super(builder);
    }

    @Override
    public void activate() {
        plan = null;
        checkedEarlyJump = false;
        airTicks = 0;
        clearTarget();
    }

    @Override
    public void update() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || mc.theWorld == null || mc.currentScreen != null) {
            clearPlan();
            return;
        }
        if (!mc.gameSettings.keyBindForward.isKeyDown() || !player.isSprinting()) {
            clearPlan();
            return;
        }
        if (player.onGround) {
            airTicks = 0;
            checkedEarlyJump = false;
            clearPlan();
            return;
        }

        airTicks++;
        if (!checkedEarlyJump && (airTicks == 1 || airTicks == 2)) {
            checkedEarlyJump = true;
            HeadHitterPlan early = predict();
            if (early != null && HeadHitterSolver.hasRoofSupport(early.roof)) plan = early;
        } else if (airTicks >= 3) {
            HeadHitterPlan next = predict();
            if (next != null) plan = next;
        }
        if (plan == null) {
            clearTarget();
            return;
        }

        BuildTarget current = builder.placer().target();
        if (retain(current)) return;
        BuildTarget selected = selectTarget(plan);
        if (selected == null) {
            clearTarget();
            return;
        }
        setTarget(selected);
    }

    @Override
    public void reset() {
        plan = null;
        checkedEarlyJump = false;
        airTicks = 0;
        super.reset();
    }

    @Override
    public void applyMovement(MovementInput input) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;
        if (mc.gameSettings.keyBindForward.isKeyDown() && player.isSprinting()) {
            // The jump is held for the same reason the source holds it: the landing and its
            // roof depend on the arc, and releasing the key early changes the arc mid-flight.
            input.jump = true;
        }
    }

    @Override
    public String status() {
        return plan == null ? "Head Hitter" : "Roofing";
    }

    private void clearPlan() {
        plan = null;
        checkedEarlyJump = false;
        clearTarget();
    }

    private HeadHitterPlan predict() {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        float forward = (mc.gameSettings.keyBindForward.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindBack.isKeyDown() ? 1.0F : 0.0F);
        float strafe = (mc.gameSettings.keyBindLeft.isKeyDown() ? 1.0F : 0.0F)
                - (mc.gameSettings.keyBindRight.isKeyDown() ? 1.0F : 0.0F);
        return HeadHitterSimulation.predict(player, forward, strafe);
    }

    /** Keeps the current cell while it is still on the support path and still clickable. */
    private boolean retain(BuildTarget current) {
        if (current == null || current.pending.isEmpty()) return false;
        BuilderBlockFilter filter = current.pending.get(0);
        if (!BuilderUtil.isReplaceable(filter.position)) return false;
        List<HeadHitterSupport> supports = HeadHitterSolver.findSupports(plan);
        for (HeadHitterSupport support : supports) {
            if (!support.lastPosition().equals(filter.position)) continue;
            PlacementTarget hit = builder.placer().findPlacement(filter);
            if (hit == null) return false;
            filter.cachedPlacement = hit;
            return true;
        }
        return false;
    }

    private BuildTarget selectTarget(HeadHitterPlan plan) {
        List<HeadHitterSupport> supports = HeadHitterSolver.findSupports(plan);
        if (supports.isEmpty()) return null;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return null;
        List<Option> options = new ArrayList<Option>(supports.size());
        for (HeadHitterSupport support : supports) {
            BlockPos position = support.lastPosition();
            BuilderBlockFilter filter = new BuilderBlockFilter(position, null, null, -1);
            PlacementTarget hit = builder.placer().findPlacement(filter);
            if (hit == null) continue;
            filter.cachedPlacement = hit;
            float yaw = MathHelper.wrapAngleTo180_float(player.rotationYaw - hit.yaw);
            float pitch = player.rotationPitch - hit.pitch;
            List<BuilderBlockFilter> positions = new ArrayList<BuilderBlockFilter>(1);
            positions.add(filter);
            BuildTarget target = new BuildTarget(positions,
                    new ArrayList<BuilderBlockFilter>(positions), 0, false, true, false);
            options.add(new Option(support, yaw * yaw + pitch * pitch, target));
        }
        if (options.isEmpty()) return null;

        options.sort(new Comparator<Option>() {
            @Override
            public int compare(Option a, Option b) {
                int byLength = Integer.compare(a.support.positions.size(),
                        b.support.positions.size());
                if (byLength != 0) return byLength;
                int byClearance = Double.compare(b.support.clearance, a.support.clearance);
                if (byClearance != 0) return byClearance;
                int byRotation = Double.compare(a.rotationDifference, b.rotationDifference);
                if (byRotation != 0) return byRotation;
                BlockPos posA = a.support.lastPosition();
                BlockPos posB = b.support.lastPosition();
                int byX = Integer.compare(posA.getX(), posB.getX());
                if (byX != 0) return byX;
                int byY = Integer.compare(posA.getY(), posB.getY());
                if (byY != 0) return byY;
                return Integer.compare(posA.getZ(), posB.getZ());
            }
        });
        return options.get(0).target;
    }

    private static final class Option {

        private final HeadHitterSupport support;
        private final double rotationDifference;
        private final BuildTarget target;

        private Option(HeadHitterSupport support, double rotationDifference, BuildTarget target) {
            this.support = support;
            this.rotationDifference = rotationDifference;
            this.target = target;
        }
    }
}
