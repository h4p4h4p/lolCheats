package com.twocrit.module.scaffold;

import com.twocrit.module.Scaffold;
import com.twocrit.util.PacketBus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.network.play.client.C0APacketAnimation;
import net.minecraft.util.BlockPos;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.MovingObjectPosition;
import net.minecraft.util.Vec3;

/** Moon Client's ScaffoldWalk placement ({@code MoonClass_ls}). */
public final class ScaffoldPlacer {

    private final Minecraft mc = Minecraft.getMinecraft();
    private final Scaffold scaffold;

    public ScaffoldPlacer(Scaffold scaffold) {
        this.scaffold = scaffold;
    }

    /** Right-clicks the block and reports whether the server accepted the placement. */
    public boolean place(BlockPos pos, EnumFacing facing) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null || pos == null || facing == null || mc.playerController == null) {
            return false;
        }
        ItemStack held = player.inventory.getCurrentItem();
        // Moon's item search refuses a hand that is not a block: no click with a sword.
        if (held == null || !(held.getItem() instanceof ItemBlock)) return false;
        Vec3 hit = getHitVec(pos, scaffold.rotation().yaw(), scaffold.rotation().pitch());
        if (!mc.playerController.onPlayerRightClick(player, mc.theWorld, held, pos, facing, hit)) {
            return false;
        }
        scaffold.setPlaced(true);
        if (scaffold.getOptions().swingAfterPlace()) {
            player.swingItem();
        } else {
            PacketBus.send(new C0APacketAnimation());
        }
        return true;
    }

    /**
     * Moon uses the block the aim ray actually hits, and the block's own corner when the ray
     * hits nothing.
     */
    private Vec3 getHitVec(BlockPos pos, float yaw, float pitch) {
        MovingObjectPosition hit = ScaffoldRotation.rayTrace(yaw, pitch,
                mc.playerController.getBlockReachDistance());
        if (hit == null) return new Vec3(pos.getX(), pos.getY(), pos.getZ());
        return hit.hitVec;
    }
}
