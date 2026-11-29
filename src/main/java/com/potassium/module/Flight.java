package com.potassium.module;

import com.potassium.settings.BooleanSetting;
import com.potassium.settings.ModeSetting;
import com.potassium.settings.Setting;
import com.potassium.settings.SliderSetting;
import io.netty.channel.Channel;
import io.netty.channel.ChannelHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.block.Block;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.client.C03PacketPlayer;
import net.minecraft.network.play.server.S08PacketPlayerPosLook;
import net.minecraft.network.play.server.S12PacketEntityVelocity;
import net.minecraft.potion.Potion;
import net.minecraft.util.AxisAlignedBB;
import net.minecraft.util.BlockPos;
import net.minecraft.util.Timer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/**
 * Creative-style flight without touching the allowFlying capability.
 *
 * <p>Vanilla mode sets isFlying so vanilla uses its flying movement branch: jump ascends,
 * sneak descends, and the fly speed from the player's capabilities drives horizontal
 * movement. Vertical motion is cleared every tick so the player hovers when no key is held.
 * Re-applying it each tick matters because vanilla clears isFlying when a flying player
 * touches the ground.</p>
 *
 * <p>Packet mode never touches the capability. It replaces the tick's movement with its own
 * motion and lets vanilla send that position, so the server sees a normal player moving
 * without gravity. A ground-flagged position packet is mixed in so the server keeps seeing a
 * grounded player instead of a long airborne streak.</p>
 *
 * <p>Rewound mode is a port of LiquidBounce's FlyRewound: on the ground it sends the 0.425
 * self-damage packet sequence, waits through the three launch stages, then maintains NCP base
 * speed multiplied by the Speed setting and decays it by 1/Decay each tick. 1.8.9 has no
 * PlayerMoveEvent, so each tick remembers where it started, discards vanilla's own movement,
 * and applies LiquidBounce's motion from that anchor before the outgoing movement packet. The
 * packet handler cancels the server's velocity packets and the optional timer boost ramps down
 * over BoostTicks. There is no jump/sneak control and no vertical speed setting.</p>
 */
public class Flight extends Module {

    public static final String MODE_VANILLA = "Vanilla";
    public static final String MODE_PACKET = "Packet";
    public static final String MODE_REWOUND = "Rewound";

    // Every fourth tick carries the grounded flag; every tick would look like a stuck
    // onGround value next to the real movement packet.
    private static final int SPOOF_INTERVAL = 4;
    private static final double START_CLIP = 0.5D;

    private static final String HANDLER_NAME = "potassium_flight_rewound";
    private static final double REWOUND_DAMAGE_OFFSET = 0.425D;
    private static final double REWOUND_STAGE_TWO_BOOST = 2.149D;
    private static final double REWOUND_STAGE_TWO_MOTION = 0.3999D;
    private static final double REWOUND_GROUND_EPSILON = 1.0E-4D;
    private static final double REWOUND_GROUND_OFFSET = 1.0E-14D;
    private static final double NCP_BASE_MOVE_SPEED = 0.2873D;

    private final ModeSetting modeSetting = new ModeSetting("Mode",
            new String[]{MODE_VANILLA, MODE_PACKET, MODE_REWOUND}, 0);
    private final SliderSetting horizontalSpeedSetting = new SliderSetting("Horizontal Speed",
            0.24, 0.05, 1.0, 0.01);
    private final SliderSetting verticalSpeedSetting = new SliderSetting("Vertical Speed",
            0.062, 0.01, 0.5, 0.001);
    private final SliderSetting rewoundSpeedSetting = new SliderSetting("Speed",
            "Speed", 4.2D, 3.5D, 5.5D, 0.1D);
    private final SliderSetting rewoundDecaySetting = new SliderSetting("Decay",
            "Decay", 159.0D, 159.0D, 600.0D, 1.0D);
    private final SliderSetting rewoundBoostTimerSetting = new SliderSetting("BoostTimer",
            "BoostTimer", 2.0D, 1.0D, 3.5D, 0.05D);
    private final SliderSetting rewoundBoostTicksSetting = new SliderSetting("BoostTicks",
            "BoostTicks", 15.0D, 1.0D, 40.0D, 1.0D);
    private final BooleanSetting rewoundTimerSetting =
            new BooleanSetting("Timer", "Timer", false);
    private final BooleanSetting startClipSetting = new BooleanSetting("Start Clip", true);
    private final BooleanSetting spoofGroundSetting = new BooleanSetting("Spoof Ground", true);

    private final Minecraft mc = Minecraft.getMinecraft();
    private final FlightPacketHandler packetHandler = new FlightPacketHandler();
    private Timer clientTimer;
    private String activeMode;
    private boolean wasFlying;

    // Packet and Rewound modes share the same anchored movement: remember where vanilla
    // started the tick and replace its movement with our own motion.
    private boolean packetFlying;
    private double anchorX;
    private double anchorY;
    private double anchorZ;
    private int spoofTicks;

    // LiquidBounce's FlyRewound state. Step 0 is the first tick, steps 1-3 are the three
    // launch waits, and step 4 is the repeating flight loop.
    private boolean rewoundActive;
    private int rewoundStep;
    private int rewoundWaitTicks;
    private double rewoundMoveSpeed;
    private Double rewoundMotionY;
    private double rewoundTickVanillaY;
    private int rewoundBoostTick = Integer.MAX_VALUE;
    private boolean rewoundMoveActive;
    private boolean rewoundTimerOwned;
    private float rewoundTimerLast = 1.0F;
    private volatile boolean rewoundArmed;
    private volatile boolean rewoundSetback;

    public Flight() {
        super("Flight", Category.MOVEMENT);
        settings.add(modeSetting);
        settings.add(horizontalSpeedSetting);
        settings.add(verticalSpeedSetting);
        settings.add(rewoundSpeedSetting);
        settings.add(rewoundDecaySetting);
        settings.add(rewoundBoostTimerSetting);
        settings.add(rewoundBoostTicksSetting);
        settings.add(rewoundTimerSetting);
        settings.add(startClipSetting);
        settings.add(spoofGroundSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        if (setting == horizontalSpeedSetting || setting == verticalSpeedSetting
                || setting == startClipSetting || setting == spoofGroundSetting) {
            return packet();
        }
        if (setting == rewoundSpeedSetting || setting == rewoundDecaySetting
                || setting == rewoundBoostTimerSetting || setting == rewoundBoostTicksSetting
                || setting == rewoundTimerSetting) {
            return rewound();
        }
        return super.isSettingVisible(setting);
    }

    private boolean packet() {
        return MODE_PACKET.equals(modeSetting.getValue());
    }

    private boolean rewound() {
        return MODE_REWOUND.equals(modeSetting.getValue());
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.player == null || event.player != mc.thePlayer) return;
        if (!isEnabled()) return;

        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return;

        String mode = modeSetting.getValue();
        if (mode == null) mode = MODE_VANILLA;
        boolean custom = !MODE_VANILLA.equals(mode);

        // Hand the flight state over when the mode changes mid-air. Vanilla mode leaves
        // isFlying on, and the custom modes bail out while it is set, so without this the
        // switch would keep creative flight running and the new mode would never move.
        if (!mode.equals(activeMode)) {
            activeMode = mode;
            packetFlying = false;
            spoofTicks = 0;
            resetRewound();
            player.motionX = 0.0D;
            player.motionY = 0.0D;
            player.motionZ = 0.0D;
            player.capabilities.isFlying = !custom;
            if (custom && packet() && startClipSetting.getValue() && player.onGround) {
                player.setPosition(player.posX, player.posY + START_CLIP, player.posZ);
            }
            if (rewound()) {
                beginRewound();
                armChannel();
            }
        }

        if (!custom) {
            if (event.phase != TickEvent.Phase.START) return;
            player.capabilities.isFlying = true;
            player.motionY = 0.0D;
            return;
        }

        if (rewound()) {
            if (!rewoundActive) beginRewound();
            armChannel();
        }

        if (packet()) {
            if (event.phase == TickEvent.Phase.START) {
                packetStart(player);
            } else {
                packetEnd(player);
            }
        } else if (rewound()) {
            if (event.phase == TickEvent.Phase.START) {
                rewoundStart(player);
            } else {
                rewoundEnd(player);
            }
        }
    }

    /** Remembers where vanilla started this tick and cancels its motion. */
    private void packetStart(EntityPlayerSP player) {
        packetFlying = false;
        if (player.isDead || player.getHealth() <= 0.0F) return;
        if (player.capabilities.isFlying) return;
        if (player.isInWater() || player.isInLava() || player.isRiding() || player.isOnLadder()) return;
        if (player.onGround) return;

        anchor(player);
        packetFlying = true;
    }

    /**
     * Discards whatever vanilla moved the player, applies the packet motion instead, and
     * leaves the resulting position for vanilla's outgoing movement packet.
     */
    private void packetEnd(EntityPlayerSP player) {
        if (!packetFlying) return;

        double[] horizontal = inputMotion(player, horizontalSpeedSetting.getValue());
        double vertical = 0.0D;
        if (player.movementInput.jump) {
            vertical = verticalSpeedSetting.getValue();
        } else if (player.movementInput.sneak) {
            vertical = -verticalSpeedSetting.getValue();
        }

        player.setPosition(anchorX, anchorY, anchorZ);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.moveEntity(horizontal[0], vertical, horizontal[1]);
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
        player.fallDistance = 0.0F;

        if (spoofGroundSetting.getValue() && ++spoofTicks % SPOOF_INTERVAL == 0
                && mc.getNetHandler() != null) {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    player.posX, player.posY, player.posZ, true));
        }
    }

    /**
     * The LiquidBounce tick handler, translated to one Forge player-tick start. The original
     * coroutine sends self-damage, waits one tick, sets the 0.3 base speed, waits another,
     * applies the 2.149 stage-two boost and 0.3999 motion, waits once more, then enters the
     * repeating speed-decay loop.
     */
    private void rewoundStart(EntityPlayerSP player) {
        // LiquidBounce's move handler only rewrites SELF movement. While riding, the vehicle
        // owns the player's position, so leave this tick's movement alone instead of fighting
        // updateRiderPosition; the flight state keeps ticking and resumes on dismount.
        rewoundMoveActive = !player.isRiding();

        if (rewoundSetback) {
            rewoundSetback = false;
            rewoundMoveSpeed = ncpBaseMoveSpeed();
            rewoundBoostTick = Integer.MAX_VALUE;
        }

        // LiquidBounce reads the move event's y when motionY is null. On 1.8.9 that is the
        // vanilla movement value for this tick, before our anchored movement replaces it.
        rewoundTickVanillaY = rewoundVanillaY(player);

        if (rewoundStep == 0) {
            if (player.onGround) {
                sendSelfDamagePackets(player);
                rewoundStep = 1;
                rewoundWaitTicks = 1;
            } else {
                startRewoundFlight();
                rewoundStep = 4;
                rewoundWaitTicks = 1;
            }
        } else if (rewoundWaitTicks > 0) {
            rewoundWaitTicks--;
            if (rewoundWaitTicks == 0) {
                if (rewoundStep == 1) {
                    rewoundMoveSpeed = ncpBaseMoveSpeed(0.3D);
                    rewoundStep = 2;
                    rewoundWaitTicks = 1;
                } else if (rewoundStep == 2) {
                    rewoundMoveSpeed = currentRewoundSpeed(player)
                            * REWOUND_STAGE_TWO_BOOST;
                    rewoundMotionY = REWOUND_STAGE_TWO_MOTION;
                    rewoundStep = 3;
                    rewoundWaitTicks = 1;
                } else if (rewoundStep == 3) {
                    startRewoundFlight();
                    rewoundStep = 4;
                    rewoundWaitTicks = 1;
                } else {
                    rewoundMainTick(player);
                }
            }
        } else if (rewoundStep == 4) {
            rewoundMainTick(player);
        }

        if (rewoundMoveActive) {
            captureAnchor(player);
        }
    }

    /**
     * The vertical delta vanilla is about to apply this tick, which is what LiquidBounce reads
     * from the move event when no stage queued a motion. 1.8.9 applies gravity and drag at the
     * end of travel, so the value used now is (motionY - 0.08) * 0.98; a jump replaces it with
     * the jump impulse. Keeping the small descent on the ground matters: a zero delta never
     * collides, so moveEntity would report onGround=false on the launch tick.
     */
    private double rewoundVanillaY(EntityPlayerSP player) {
        if (player.onGround && player.movementInput.jump) {
            double jump = 0.42D;
            if (player.isPotionActive(Potion.jump)) {
                jump += (player.getActivePotionEffect(Potion.jump).getAmplifier() + 1) * 0.1D;
            }
            return jump;
        }
        return (player.motionY - 0.08D) * 0.98D;
    }

    private void startRewoundFlight() {
        rewoundMoveSpeed = ncpBaseMoveSpeed() * rewoundSpeedSetting.getValue();
        rewoundBoostTick = 0;
        requestRewoundTimer();
    }

    /** The repeating LB loop body after its one-tick wait. */
    private void rewoundMainTick(EntityPlayerSP player) {
        double currentSpeed = currentRewoundSpeed(player);
        rewoundMoveSpeed = currentSpeed - currentSpeed / rewoundDecaySetting.getValue();
        rewoundMotionY = 0.0D;
        if (rewoundMoveActive && !isGroundWithin(player)) {
            player.setPosition(player.posX, player.posY - REWOUND_GROUND_OFFSET, player.posZ);
        }
        requestRewoundTimer();
    }

    /**
     * LB's PlayerMoveEvent handler: use motionY when a stage supplied one, otherwise use the
     * vanilla vertical movement, and rebuild the whole horizontal movement from input. The
     * floor at ncpBaseMoveSpeed also applies before the first stage has set moveSpeed.
     */
    private void rewoundEnd(EntityPlayerSP player) {
        if (!rewoundActive || !rewoundMoveActive) return;

        double y = rewoundMotionY == null ? rewoundTickVanillaY : rewoundMotionY;
        rewoundMotionY = null;
        double speed = Math.max(rewoundMoveSpeed, ncpBaseMoveSpeed());
        double[] horizontal = rewoundStrafe(player, speed);

        // Undo whatever vanilla moved this tick and apply LiquidBounce's motion from the
        // position the tick started at. The movement packet goes out after this event, so the
        // server only ever sees the rewound movement.
        player.setPosition(anchorX, anchorY, anchorZ);
        player.motionX = horizontal[0];
        player.motionY = y;
        player.motionZ = horizontal[1];
        player.moveEntity(horizontal[0], y, horizontal[1]);
        // Vanilla accumulated a tick of fall distance before the anchor was restored; clear it
        // so the discarded movement cannot build up fall damage while hovering.
        player.fallDistance = 0.0F;
    }

    /**
     * LB's NCP base speed: 0.2873 scaled by Speed and Slowness, with the jump stage able to
     * request a different base (0.3 in the launch sequence).
     */
    private double ncpBaseMoveSpeed() {
        return ncpBaseMoveSpeed(NCP_BASE_MOVE_SPEED);
    }

    private double ncpBaseMoveSpeed(double base) {
        EntityPlayerSP player = mc.thePlayer;
        if (player == null) return base;

        int speed = player.isPotionActive(Potion.moveSpeed)
                ? player.getActivePotionEffect(Potion.moveSpeed).getAmplifier() + 1 : 0;
        int slowness = player.isPotionActive(Potion.moveSlowdown)
                ? player.getActivePotionEffect(Potion.moveSlowdown).getAmplifier() + 1 : 0;
        return base * (1.0D + 0.2D * speed) / (1.0D + 0.2D * slowness);
    }

    private double currentRewoundSpeed(EntityPlayerSP player) {
        if (player.isCollidedHorizontally || !rewoundInputMoving()) {
            return ncpBaseMoveSpeed();
        }
        return rewoundMoveSpeed;
    }

    private boolean rewoundInputMoving() {
        return forwards() != backwards() || left() != right();
    }

    /**
     * LB's DirectionalInput / withStrafe pair. The input flags are the raw key presses, so
     * opposing keys cancel exactly like LB's untransformed ClientInput.
     */
    private double[] rewoundStrafe(EntityPlayerSP player, double speed) {
        boolean forwards = forwards();
        boolean backwards = backwards();
        boolean left = left();
        boolean right = right();
        if (forwards == backwards && left == right) return new double[]{0.0D, 0.0D};

        float yaw = player.rotationYaw;
        if (backwards && !forwards) yaw += 180.0F;
        float offset = backwards && !forwards ? -0.5F : forwards && !backwards ? 0.5F : 1.0F;
        if (left && !right) yaw -= 90.0F * offset;
        if (right && !left) yaw += 90.0F * offset;

        double radians = Math.toRadians(yaw);
        return new double[]{-Math.sin(radians) * speed, Math.cos(radians) * speed};
    }

    private boolean forwards() {
        return mc.gameSettings.keyBindForward.isKeyDown();
    }

    private boolean backwards() {
        return mc.gameSettings.keyBindBack.isKeyDown();
    }

    private boolean left() {
        return mc.gameSettings.keyBindLeft.isKeyDown();
    }

    private boolean right() {
        return mc.gameSettings.keyBindRight.isKeyDown();
    }

    /**
     * LB's getBlockCollisions check is block-only; 1.8.9's getCollidingBoundingBoxes also
     * includes entities, so walk the block collision boxes directly.
     */
    private static boolean isGroundWithin(EntityPlayerSP player) {
        AxisAlignedBB box = player.getEntityBoundingBox()
                .addCoord(0.0D, -REWOUND_GROUND_EPSILON, 0.0D);
        int minX = (int) Math.floor(box.minX);
        int minY = (int) Math.floor(box.minY);
        int minZ = (int) Math.floor(box.minZ);
        int maxX = (int) Math.floor(box.maxX);
        int maxY = (int) Math.floor(box.maxY);
        int maxZ = (int) Math.floor(box.maxZ);

        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    Block block = player.worldObj.getBlockState(pos).getBlock();
                    List<AxisAlignedBB> collisions = new ArrayList<>();
                    block.addCollisionBoxesToList(player.worldObj, pos,
                            player.worldObj.getBlockState(pos), box, collisions, player);
                    if (!collisions.isEmpty()) return true;
                }
            }
        }
        return false;
    }

    /**
     * LB's silent self-damage ritual: nine 0.425 climbs and nine returns to the original y.
     * Only the final return carries onGround. The 1.8.9 position packet has no separate
     * horizontal-collision field.
     */
    private void sendSelfDamagePackets(EntityPlayerSP player) {
        if (mc.getNetHandler() == null) return;

        double x = player.posX;
        double y = player.posY;
        double z = player.posZ;
        int iterations = (int) Math.ceil(3.0D / REWOUND_DAMAGE_OFFSET);
        for (int i = 0; i <= iterations; i++) {
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    x, y + REWOUND_DAMAGE_OFFSET, z, false));
            mc.getNetHandler().addToSendQueue(new C03PacketPlayer.C04PacketPlayerPosition(
                    x, y, z, i == iterations));
        }
    }

    /**
     * LB's requestTimer: an optional 1.0766 baseline, then a BoostTimer ramp down to that
     * baseline over BoostTicks requests. A setback leaves boostTick at MAX_VALUE so the ramp
     * stays off until the next main-stage setup.
     */
    private void requestRewoundTimer() {
        float normal = rewoundTimerSetting.getValue() ? 1.0766F : 1.0F;
        float boostTimer = (float) rewoundBoostTimerSetting.getValue();
        int boostTicks = Math.max(1, Math.min(40,
                (int) Math.round(rewoundBoostTicksSetting.getValue())));
        float speed = normal;
        if (rewoundBoostTick < boostTicks && boostTimer > normal) {
            speed = boostTimer - (boostTimer - normal) * rewoundBoostTick / boostTicks;
        }
        if (rewoundBoostTick < Integer.MAX_VALUE) rewoundBoostTick++;
        // LiquidBounce keeps requesting its baseline; there is no request stack here, so a plain
        // 1.0 releases the timer instead of pinning it every tick. The optional 1.0766 baseline
        // is a real request and stays held.
        if (speed == 1.0F) {
            releaseTimer();
        } else {
            setTimerSpeed(speed);
        }
    }

    /** Minecraft.timer is private; accept both the MCP and SRG field names. */
    private Timer getClientTimer() {
        if (clientTimer == null) {
            clientTimer = ReflectionHelper.getPrivateValue(Minecraft.class, mc,
                    "timer", "field_71428_T");
        }
        return clientTimer;
    }

    /**
     * 1.8.9 has no timer request stack; remember the exact value written so the release below
     * can tell whether another module has claimed the timer since.
     */
    private void setTimerSpeed(float speed) {
        Timer timer = getClientTimer();
        if (timer == null) return;
        rewoundTimerOwned = true;
        rewoundTimerLast = speed;
        timer.timerSpeed = speed;
    }

    /** Hands the timer back, without overwriting a value another module set after our last write. */
    private void releaseTimer() {
        if (!rewoundTimerOwned) return;
        rewoundTimerOwned = false;
        Timer timer = getClientTimer();
        if (timer != null && timer.timerSpeed == rewoundTimerLast) {
            timer.timerSpeed = 1.0F;
        }
    }

    private void beginRewound() {
        rewoundActive = true;
        rewoundStep = 0;
        rewoundWaitTicks = 0;
        rewoundMoveSpeed = 0.0D;
        rewoundMotionY = null;
        rewoundBoostTick = Integer.MAX_VALUE;
        rewoundArmed = false;
        rewoundSetback = false;
    }

    private void resetRewound() {
        rewoundActive = false;
        rewoundStep = 0;
        rewoundWaitTicks = 0;
        rewoundMoveSpeed = 0.0D;
        rewoundMotionY = null;
        rewoundTickVanillaY = 0.0D;
        rewoundBoostTick = Integer.MAX_VALUE;
        rewoundArmed = false;
        rewoundSetback = false;
        rewoundMoveActive = false;
        releaseTimer();
    }

    private void armChannel() {
        if (!rewoundActive || !rewound()) {
            rewoundArmed = false;
            return;
        }
        if (mc.getNetHandler() == null) {
            rewoundArmed = false;
            return;
        }

        NetworkManager manager = mc.getNetHandler().getNetworkManager();
        Channel channel = manager == null ? null : manager.channel();
        if (channel == null || !channel.isActive()) {
            rewoundArmed = false;
            return;
        }

        if (channel.pipeline().get(HANDLER_NAME) == null) {
            try {
                channel.pipeline().addBefore("packet_handler", HANDLER_NAME, packetHandler);
            } catch (Exception ignored) {
                rewoundArmed = false;
                return;
            }
        }
        // Set the flag only after the handler is installed: clearing it first would let a
        // velocity or setback packet arriving mid-tick slip through the gap.
        rewoundArmed = true;
    }

    /** Remembers the position this tick started from and stops vanilla's motion moving it. */
    private void captureAnchor(EntityPlayerSP player) {
        anchorX = player.posX;
        anchorY = player.posY;
        anchorZ = player.posZ;
        player.motionX = 0.0D;
        player.motionY = 0.0D;
        player.motionZ = 0.0D;
    }

    /** Packet mode also clears the fall distance it carried into the tick. */
    private void anchor(EntityPlayerSP player) {
        captureAnchor(player);
        player.fallDistance = 0.0F;
    }

    /** Horizontal motion for Packet mode, the same way vanilla turns input into motion. */
    private static double[] inputMotion(EntityPlayerSP player, double speed) {
        float forward = player.movementInput.moveForward;
        float strafe = player.movementInput.moveStrafe;
        float yaw = player.rotationYaw;

        if (forward != 0.0F) {
            if (strafe > 0.0F) {
                yaw += forward > 0.0F ? -45.0F : 45.0F;
            } else if (strafe < 0.0F) {
                yaw += forward > 0.0F ? 45.0F : -45.0F;
            }
            strafe = 0.0F;
            forward = forward > 0.0F ? 1.0F : -1.0F;
        }

        double rad = Math.toRadians(yaw);
        double x = forward * speed * -Math.sin(rad) + strafe * speed * Math.cos(rad);
        double z = forward * speed * Math.cos(rad) - strafe * speed * -Math.sin(rad);
        return new double[]{x, z};
    }

    @Override
    public String getTag() {
        return modeSetting.getDisplayValue();
    }

    @Override
    public void onEnable() {
        wasFlying = mc.thePlayer != null && mc.thePlayer.capabilities.isFlying;
        packetFlying = false;
        spoofTicks = 0;
        resetRewound();

        activeMode = modeSetting.getValue();
        if (activeMode == null) activeMode = MODE_VANILLA;
        if (mc.thePlayer == null) return;

        if (MODE_VANILLA.equals(activeMode)) {
            mc.thePlayer.capabilities.isFlying = true;
            return;
        }

        if (rewound()) {
            // Rewound starts from the ground and creates its own damage, so creative
            // flight must not short-circuit the launch.
            mc.thePlayer.capabilities.isFlying = false;
            beginRewound();
            armChannel();
        }

        if (packet() && startClipSetting.getValue() && mc.thePlayer.onGround) {
            // Packet mode needs air under the player; lift off the ground instead of
            // waiting for a jump the server may reject as flying.
            mc.thePlayer.setPosition(mc.thePlayer.posX, mc.thePlayer.posY + START_CLIP,
                    mc.thePlayer.posZ);
            mc.thePlayer.motionY = 0.0D;
        }
    }

    @Override
    public void onDisable() {
        packetFlying = false;
        resetRewound();
        if (mc.thePlayer == null) return;
        // LB's FlyRewound disable stops horizontal velocity; vertical velocity is left to
        // vanilla. Packet and Rewound also hand the capability back to the previous state.
        mc.thePlayer.motionX = 0.0D;
        mc.thePlayer.motionZ = 0.0D;
        mc.thePlayer.capabilities.isFlying = mc.thePlayer.capabilities.allowFlying && wasFlying;
    }

    @ChannelHandler.Sharable
    private final class FlightPacketHandler extends ChannelInboundHandlerAdapter {

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
            if (rewoundArmed) {
                if (msg instanceof S12PacketEntityVelocity) {
                    S12PacketEntityVelocity velocity = (S12PacketEntityVelocity) msg;
                    if (mc.thePlayer != null
                            && velocity.getEntityID() == mc.thePlayer.getEntityId()) {
                        return;
                    }
                }
                if (msg instanceof S08PacketPlayerPosLook) {
                    rewoundSetback = true;
                }
            }
            ctx.fireChannelRead(msg);
        }
    }
}
