package com.twocrit.module.builder;

import com.twocrit.module.Builder;
import com.twocrit.module.scaffold.PlacementFinder;
import com.twocrit.module.scaffold.PlacementTarget;
import com.twocrit.util.ClickArbiter;
import com.twocrit.util.InventoryStateTracker;
import com.twocrit.util.RotationManager;
import com.twocrit.util.SlotSpoofer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.entity.Entity;
import net.minecraft.item.ItemStack;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MathHelper;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/**
 * The Builder's placement loop, adapted from OpenAdjust's {@code BuilderPlacer}.
 *
 * <p>Targets are solved once and then reused while the clicked block and face stay reachable.
 * The solve runs at the end of the player tick, before SilentLook installs the aim, so the
 * movement packet built right after it carries the position and rotation the click is judged
 * against. The click then leaves at the start of the next tick, before vanilla moves the
 * player, which is the same window Scaffold places from.</p>
 */
public final class BuilderPlacer {

    private static final double[] FACE_SAMPLES = {0.5D, 0.25D, 0.75D};

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Builder builder;

    private BuildTarget target;
    private PlacementTarget placement;
    private BuilderBlockFilter placementFilter;
    private int placementSlot = -1;
    private int waitTicks;
    private int clickDelay;
    private boolean spoofedByBuilder;
    private Vec3 tickEyes;

    public BuilderPlacer(Builder builder) {
        this.builder = builder;
    }

    public BuildTarget target() {
        return target;
    }

    public PlacementTarget placement() {
        return placement;
    }

    public void setTarget(BuildTarget value) {
        if (target != value) {
            target = value;
            placement = null;
            placementFilter = null;
            placementSlot = -1;
        }
    }

    public void clearTarget() {
        target = null;
        placement = null;
        placementFilter = null;
        placementSlot = -1;
        waitTicks = 0;
        releaseSpoof();
    }

    /** Runs at the end of the player tick, after movement, before the movement packet. */
    public void tick() {
        EntityPlayerSP player = mc.thePlayer;
        placement = null;
        placementFilter = null;
        tickEyes = player == null ? null : player.getPositionEyes(1.0F);

        if (!builder.isEnabled() || player == null || mc.theWorld == null) {
            clearTarget();
            return;
        }
        if (waitTicks > 0) {
            waitTicks--;
            return;
        }
        if (target == null) {
            releaseSpoof();
            return;
        }

        if (target.ordered) {
            while (!target.pending.isEmpty()) {
                BuilderBlockFilter first = target.pending.get(0);
                IBlockState state = mc.theWorld.getBlockState(first.position);
                if (first.matches(state)) {
                    first.completed = true;
                    target.pending.remove(0);
                    continue;
                }
                if (!state.getBlock().isReplaceable(mc.theWorld, first.position)) {
                    clearTarget();
                    return;
                }
                break;
            }
        } else {
            for (int i = target.pending.size() - 1; i >= 0; i--) {
                BuilderBlockFilter next = target.pending.get(i);
                if (!BuilderUtil.isReplaceable(next.position)) {
                    next.completed = true;
                    target.pending.remove(i);
                }
            }
        }

        if (target.pending.isEmpty()) {
            clearTarget();
            return;
        }

        BuilderBlockFilter candidate = target.pending.get(0);
        PlacementTarget solved = candidate.cachedPlacement;
        if (!validCached(candidate, solved)) {
            solved = findPlacement(candidate);
            candidate.cachedPlacement = solved;
        }
        if (solved == null) {
            // Keep the target. Bed Defense's movement optimization needs the next cell to
            // walk toward, and a cell that is out of reach now can become reachable while
            // the player moves; the source keeps ordered targets in the same situation.
            return;
        }

        int slot = findSlot(candidate);
        if (slot < 0) {
            // The material may be picked up on a later tick; retry rather than abandoning the
            // preset and rebuilding the whole plan.
            return;
        }

        placement = solved;
        placementFilter = candidate;
        placementSlot = slot;
        if (!ensureSpoof(slot)) {
            placement = null;
            placementFilter = null;
            placementSlot = -1;
            return;
        }
        if (target.rotate) {
            RotationManager.request("Builder", com.twocrit.util.CombatArbiter.PRIORITY_MOVEMENT,
                    solved.yaw, solved.pitch, false);
        }
    }

    /**
     * Runs at the start of the next player tick, before vanilla moves the player. The server
     * still holds the previous movement packet, whose position and rotation are the ones the
     * solve was computed from, so the clicked face is the face the server can see. The C08
     * leaves before this tick's C03, exactly like Scaffold's placement window.
     */
    public void click() {
        final BuilderBlockFilter candidate = placementFilter;
        final PlacementTarget solved = placement;
        final int slot = placementSlot;
        if (!builder.isEnabled() || target == null || candidate == null || solved == null) return;
        if (waitTicks > 0 || clickDelay > 0) {
            if (clickDelay > 0) clickDelay--;
            return;
        }

        executeClick(candidate, solved, slot);
    }

    private void executeClick(BuilderBlockFilter candidate, PlacementTarget solved, int slot) {
        EntityPlayerSP player = mc.thePlayer;
        if (!builder.isEnabled() || player == null || mc.theWorld == null) return;
        if (target == null || candidate != placementFilter || solved != placement) return;
        if (!BuilderUtil.isReplaceable(candidate.position)) return;
        if (!serverAimReaches(solved)) return;
        if (SlotSpoofer.active()
                && InventoryStateTracker.serverSlot() != SlotSpoofer.serverSlot()) {
            SlotSpoofer.syncWithServer();
            return;
        }
        if (!SlotSpoofer.active() || SlotSpoofer.serverSlot() != slot) return;
        if (waitTicks > 0) return;

        ClickArbiter.pinVanillaDelay(4);
        int tick = player.ticksExisted;
        if (!ClickArbiter.tryUse("Builder", ClickArbiter.PRIORITY_BUILDER, tick)) return;

        boolean swap = SlotSpoofer.active();
        if (swap) SlotSpoofer.swapClientToServer();
        try {
            ItemStack held = player.getHeldItem();
            if (!BuilderUtil.matchesMaterial(held, candidate)) return;
            mc.objectMouseOver = new MovingObjectPosition(solved.hitVec, solved.facing, solved.pos);
            if (!mc.playerController.onPlayerRightClick(player, mc.theWorld, held,
                    solved.pos, solved.facing, solved.hitVec)) {
                clickDelay = 1;
                return;
            }
            player.swingItem();
            PlacementFinder.clearCache();
            candidate.completed = true;
            if (target != null) {
                target.pending.remove(candidate);
                waitTicks = target.waitToPlace;
                if (target.pending.isEmpty()) {
                    clearTarget();
                }
            }
        } finally {
            if (swap) SlotSpoofer.restoreClient();
        }
    }

    /** True when the rotation the server already holds can see the solved face. */
    private boolean serverAimReaches(PlacementTarget solved) {
        if (solved == null || mc.thePlayer == null) return false;
        if (!RotationManager.hasServerRotation()) return false;
        Vec3 eyes = tickEyes != null ? tickEyes : mc.thePlayer.getPositionEyes(1.0F);
        return PlacementFinder.aimsAt(eyes, RotationManager.serverYaw(),
                RotationManager.serverPitch(), BuilderUtil.reach(), solved.pos, solved.facing);
    }

    private boolean validCached(BuilderBlockFilter candidate, PlacementTarget solved) {
        if (solved == null || !solved.placedPos.equals(candidate.position)) return false;
        if (!BuilderUtil.isReplaceable(candidate.position)) return false;
        // Any solid box is fine; this only rejects a support that disappeared entirely.
        if (PlacementFinder.collisionBox(solved.pos) == null) return false;
        // Someone can put a block in front of the face between two ticks. Re-solve rather
        // than holding a solved face the next ray cannot see.
        EntityPlayerSP player = mc.thePlayer;
        return player != null && PlacementFinder.aimsAt(player.getPositionEyes(1.0F),
                solved.yaw, solved.pitch, BuilderUtil.reach(), solved.pos, solved.facing);
    }

    /**
     * Solves one cell by trying the exposed face of every collidable neighbour. The nearest
     * visible face wins, with a preference for the top face because that is the one a bridge
     * or a defensive shell most often exposes.
     */
    public PlacementTarget findPlacement(BuilderBlockFilter filter) {
        if (filter == null || mc.theWorld == null || mc.thePlayer == null) return null;
        BlockPos cell = filter.position;
        if (cell.getY() < 0 || cell.getY() > 255) return null;
        if (!BuilderUtil.isReplaceable(cell)) return null;

        AxisAlignedBB cellBox = BuilderUtil.box(cell);
        if (mc.thePlayer.getEntityBoundingBox().intersectsWith(cellBox)) return null;
        // A dropped item is harmless, but an entity that blocks spawning is not.
        for (Entity entity : mc.theWorld.getEntitiesWithinAABBExcludingEntity(null, cellBox)) {
            if (entity != null && !entity.isDead && entity.preventEntitySpawning) return null;
        }

        Vec3 eyes = mc.thePlayer.getPositionEyes(1.0F);
        double reach = BuilderUtil.reach();
        if (eyes.distanceTo(BuilderUtil.center(cell)) > reach + 0.5D) return null;

        PlacementTarget best = null;
        double bestScore = Double.MAX_VALUE;
        for (EnumFacing facing : EnumFacing.VALUES) {
            BlockPos support = cell.offset(facing);
            AxisAlignedBB box = PlacementFinder.collisionBox(support);
            if (box == null) continue;
            EnumFacing side = facing.getOpposite();

            for (double first : FACE_SAMPLES) {
                for (double second : FACE_SAMPLES) {
                    Vec3 point = facePoint(box, side, first, second);
                    double distance = eyes.distanceTo(point);
                    if (distance > reach) continue;
                    float[] rotation = rotationTo(eyes, point, mc.thePlayer.rotationYaw);
                    Vec3 look = lookVector(rotation[0], rotation[1]);
                    Vec3 end = eyes.addVector(look.xCoord * reach, look.yCoord * reach,
                            look.zCoord * reach);
                    MovingObjectPosition trace = mc.theWorld.rayTraceBlocks(eyes, end, false, true,
                            false);
                    if (trace == null
                            || trace.typeOfHit != MovingObjectPosition.MovingObjectType.BLOCK) {
                        continue;
                    }
                    if (!trace.getBlockPos().equals(support) || trace.sideHit != side) continue;
                    double score = distance + (side == EnumFacing.UP ? 0.0D : 1.0D);
                    if (score < bestScore) {
                        bestScore = score;
                        best = new PlacementTarget(support, side, trace.hitVec,
                                rotation[0], rotation[1]);
                    }
                    break;
                }
            }
        }
        return best;
    }

    /** Vanilla's look vector for a pair of rotations. */
    private Vec3 lookVector(float yaw, float pitch) {
        float f = MathHelper.cos(-yaw * 0.017453292F - (float) Math.PI);
        float f1 = MathHelper.sin(-yaw * 0.017453292F - (float) Math.PI);
        float f2 = -MathHelper.cos(-pitch * 0.017453292F);
        float f3 = MathHelper.sin(-pitch * 0.017453292F);
        return new Vec3(f1 * f2, f3, f * f2);
    }

    private Vec3 facePoint(AxisAlignedBB box, EnumFacing side, double first, double second) {
        switch (side.getAxis()) {
            case X:
                return new Vec3(side == EnumFacing.EAST ? box.maxX : box.minX,
                        box.minY + (box.maxY - box.minY) * first,
                        box.minZ + (box.maxZ - box.minZ) * second);
            case Y:
                return new Vec3(box.minX + (box.maxX - box.minX) * first,
                        side == EnumFacing.UP ? box.maxY : box.minY,
                        box.minZ + (box.maxZ - box.minZ) * second);
            case Z:
                return new Vec3(box.minX + (box.maxX - box.minX) * first,
                        box.minY + (box.maxY - box.minY) * second,
                        side == EnumFacing.SOUTH ? box.maxZ : box.minZ);
            default:
                return null;
        }
    }

    private float[] rotationTo(Vec3 eyes, Vec3 point, float fallbackYaw) {
        double dx = point.xCoord - eyes.xCoord;
        double dy = point.yCoord - eyes.yCoord;
        double dz = point.zCoord - eyes.zCoord;
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        float yaw = horizontal < 1.0E-4D ? fallbackYaw
                : (float) (Math.toDegrees(Math.atan2(dz, dx)) - 90.0D);
        float pitch = (float) (-Math.toDegrees(Math.atan2(dy, horizontal)));
        return new float[]{
                MathHelper.wrapAngleTo180_float(yaw),
                MathHelper.clamp_float(pitch, -90.0F, 90.0F)
        };
    }

    private int findSlot(BuilderBlockFilter filter) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return -1;
        int selected = SlotSpoofer.active() ? SlotSpoofer.serverSlot()
                : player.inventory.currentItem;
        if (selected >= 0 && selected < 9
                && BuilderUtil.matchesMaterial(player.inventory.mainInventory[selected], filter)) {
            return selected;
        }
        if (filter.type != null) {
            for (int i = 0; i < 9; i++) {
                if (filter.matches(player.inventory.mainInventory[i])) return i;
            }
            return -1;
        }

        int best = -1;
        double bestScore = filter.preferSoft ? Double.MAX_VALUE : Double.MIN_VALUE;
        for (int i = 0; i < 9; i++) {
            Double hardness = BuilderUtil.hardness(player.inventory.mainInventory[i]);
            if (hardness == null) continue;
            if (filter.preferSoft ? hardness < bestScore : hardness > bestScore) {
                bestScore = hardness;
                best = i;
            }
        }
        return best;
    }

    private boolean ensureSpoof(int slot) {
        SlotSpoofer.syncWithServer();
        if (!SlotSpoofer.active()) {
            SlotSpoofer.enable(slot);
            spoofedByBuilder = SlotSpoofer.active();
            return spoofedByBuilder;
        }
        if (SlotSpoofer.serverSlot() == slot) return true;
        if (!spoofedByBuilder) return false;
        SlotSpoofer.enable(slot);
        return SlotSpoofer.active();
    }

    private void releaseSpoof() {
        if (spoofedByBuilder && SlotSpoofer.active()) SlotSpoofer.disable();
        spoofedByBuilder = false;
    }
}
