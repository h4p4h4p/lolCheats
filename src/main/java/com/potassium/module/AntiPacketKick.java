package com.potassium.module;

import com.potassium.command.CommandManager;
import com.potassium.settings.BooleanSetting;
import com.potassium.settings.Setting;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.handler.timeout.ReadTimeoutException;
import net.minecraft.client.Minecraft;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.ThreadQuickExitException;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import javax.net.ssl.SSLException;
import java.nio.channels.ClosedChannelException;
import java.util.Locale;

/**
 * AntiPacketKick keeps client-side packet errors from closing the connection.
 *
 * <p>The handler only implements {@code exceptionCaught}. It never reads, writes, queues or
 * replaces a packet, so normal packet ordering is untouched. A malformed inbound frame is
 * already consumed by Netty's frame decoder when its decoder throws, which lets the next frame
 * continue; the guard simply stops that exception from reaching {@code NetworkManager}, which
 * would otherwise replace the world with the disconnect screen.</p>
 *
 * <p>Connection-level failures are deliberately not swallowed: read timeouts, closed sockets,
 * SSL failures, thread exits and JVM errors still go through vanilla. A capped number of
 * exceptions per second is also forwarded, so a permanently corrupted stream cannot spin
 * forever. The cap catches ordinary bursts from packet-heavy modules while leaving the final
 * decision to vanilla when the stream is clearly unusable.</p>
 *
 * <p>This cannot defeat a server-side close. If the server's anticheat or packet limiter closes
 * the socket, there is no client-side exception to catch and the kick still happens.</p>
 */
public class AntiPacketKick extends Module {

    private static final String HANDLER_NAME = "potassium_antipacketkick";

    /** Enough for a burst of malformed packets, low enough to stop an endless error loop. */
    private static final int MAX_EXCEPTIONS_PER_SECOND = 64;
    private static final int MAX_LOGS_PER_SECOND = 3;
    private static final int MAX_LOG_MESSAGE_LENGTH = 140;

    private final BooleanSetting catchExceptionsSetting =
            new BooleanSetting("Catch Exceptions", "CatchExceptions", true);
    private final BooleanSetting logExceptionsSetting =
            new BooleanSetting("Log Exceptions", "LogExceptions", true);

    private final Minecraft mc = Minecraft.getMinecraft();

    private Channel boundChannel;
    private KickGuard guard;
    private volatile int caughtCount;

    public AntiPacketKick() {
        super("AntiPacketKick", Category.EXPLOITS);
        settings.add(catchExceptionsSetting);
        settings.add(logExceptionsSetting);
        MinecraftForge.EVENT_BUS.register(this);
    }

    @Override
    public boolean isSettingVisible(Setting setting) {
        return true;
    }

    @SubscribeEvent
    public void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.START || !isEnabled()) return;
        armChannel();
    }

    private void armChannel() {
        if (mc.getNetHandler() == null) return;
        NetworkManager manager = mc.getNetHandler().getNetworkManager();
        if (manager == null) return;
        Channel channel = manager.channel();
        if (channel == null || !channel.isActive()) return;

        if (boundChannel != channel) {
            detach(boundChannel);
            boundChannel = channel;
            guard = new KickGuard();
        }
        if (channel.pipeline().get(HANDLER_NAME) != null) return;

        final KickGuard created = guard;
        if (created == null) return;
        try {
            channel.eventLoop().execute(() -> {
                try {
                    if (isEnabled() && channel.isActive()
                            && channel.pipeline().get(HANDLER_NAME) == null) {
                        channel.pipeline().addBefore("packet_handler", HANDLER_NAME, created);
                    }
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    private void detach(Channel channel) {
        if (channel == null || !channel.isActive()) return;
        try {
            channel.eventLoop().execute(() -> {
                try {
                    if (channel.pipeline().get(HANDLER_NAME) != null) {
                        channel.pipeline().remove(HANDLER_NAME);
                    }
                } catch (Exception ignored) {
                }
            });
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onEnable() {
        caughtCount = 0;
        armChannel();
    }

    @Override
    public void onDisable() {
        Channel channel = boundChannel;
        boundChannel = null;
        guard = null;
        detach(channel);
    }

    @Override
    public String getTag() {
        int count = caughtCount;
        return count == 0 ? null : Integer.toString(count);
    }

    /**
     * Catching is limited to one-second windows. A decoder failure leaves Netty's frame
     * boundaries intact, but an unbounded stream of them means the connection is beyond repair;
     * in that case vanilla is allowed to close it instead of the client hiding it forever.
     */
    private final class KickGuard extends ChannelDuplexHandler {

        private long windowStart;
        private int exceptionsThisWindow;
        private int logsThisWindow;

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) throws Exception {
            if (!isEnabled() || !catchExceptionsSetting.getValue() || !ctx.channel().isActive()
                    || shouldForward(cause)) {
                super.exceptionCaught(ctx, cause);
                return;
            }

            long now = System.currentTimeMillis();
            if (now - windowStart >= 1000L) {
                windowStart = now;
                exceptionsThisWindow = 0;
                logsThisWindow = 0;
            }
            if (++exceptionsThisWindow > MAX_EXCEPTIONS_PER_SECOND) {
                // The stream is producing errors faster than it can be healthy. Do not hide
                // an endless failure; let NetworkManager take its normal disconnect path.
                super.exceptionCaught(ctx, cause);
                return;
            }

            caughtCount++;
            if (logExceptionsSetting.getValue() && logsThisWindow < MAX_LOGS_PER_SECOND) {
                logsThisWindow++;
                log(cause);
            }
            // Swallow the exception. No packet is consumed or reordered here: Netty's frame
            // decoder has already completed the failed frame before this callback runs.
        }

        /** These failures mean the connection itself is gone and must keep vanilla behaviour. */
        private boolean shouldForward(Throwable cause) {
            for (Throwable current = cause; current != null; current = current.getCause()) {
                if (current instanceof VirtualMachineError || current instanceof ThreadDeath
                        || current instanceof LinkageError
                        || current instanceof ThreadQuickExitException
                        || current instanceof ReadTimeoutException
                        || current instanceof ClosedChannelException
                        || current instanceof SSLException) {
                    return true;
                }
                if (current.getCause() == current) break;
            }
            return false;
        }

        private void log(Throwable cause) {
            String description = describe(cause);
            System.err.println("[AntiPacketKick] " + description);
            CommandManager.sendMessage("\u00a77[\u00a7fAntiPacketKick\u00a77] \u00a7cCaught \u00a7f"
                    + description);
        }
    }

    private static String describe(Throwable cause) {
        Throwable root = cause;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String name = root.getClass().getSimpleName();
        if (name.isEmpty()) name = root.getClass().getName();
        String message = root.getMessage();
        if (message == null || message.trim().isEmpty()) return name;
        message = message.replace('\n', ' ').replace('\r', ' ').trim();
        if (message.length() > MAX_LOG_MESSAGE_LENGTH) {
            message = message.substring(0, MAX_LOG_MESSAGE_LENGTH - 3) + "...";
        }
        return String.format(Locale.ROOT, "%s: %s", name, message);
    }
}
