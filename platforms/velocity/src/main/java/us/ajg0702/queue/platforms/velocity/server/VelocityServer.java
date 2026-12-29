package us.ajg0702.queue.platforms.velocity.server;

import com.velocitypowered.api.network.ProtocolVersion;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.server.PingOptions;
import com.velocitypowered.api.proxy.server.RegisteredServer;
import com.velocitypowered.api.proxy.server.ServerPing;
import us.ajg0702.queue.api.AjQueueAPI;
import us.ajg0702.queue.api.players.AdaptedPlayer;
import us.ajg0702.queue.api.server.AdaptedServer;
import us.ajg0702.queue.api.server.AdaptedServerInfo;
import us.ajg0702.queue.api.server.AdaptedServerPing;
import us.ajg0702.queue.api.util.QueueLogger;
import us.ajg0702.queue.platforms.velocity.players.VelocityPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

public class VelocityServer implements AdaptedServer {

    private final RegisteredServer handle;

    private AdaptedServerPing lastPing = null;
    private AdaptedServerPing lastSuccessfulPing = null;
    private long lastOffline = 0;

    private int offlineTime = 0;

    private final PingOptions pingOptions;

    public VelocityServer(RegisteredServer handle) {
        this.handle = handle;

        AjQueueAPI api = AjQueueAPI.getInstance();

        double pingTimeout = api.getConfig().getDouble("ping-timeout");
        int protocolVersion = api.getConfig().getInt("ping-protocol-version");
        PingOptions.Builder builder = PingOptions.builder();
        if(pingTimeout > 0) {
            builder.timeout((long) (pingTimeout * 1e3), TimeUnit.MILLISECONDS);
        }
        if(protocolVersion > 0) {
            ProtocolVersion version = ProtocolVersion.getProtocolVersion(protocolVersion);
            if(version.isUnknown()) {
                api.getLogger().warn(
                        "Unknown protocol version: " + protocolVersion + "! (ping-protocol-version) Velocity resolved it as " +
                                version + " so " + version.getProtocol() +" will be used."
                );
            }
            builder.version(version);
        }
        pingOptions = builder.build();
    }

    @Override
    public AdaptedServerInfo getServerInfo() {
        return new VelocityServerInfo(handle.getServerInfo());
    }

    @Override
    public String getName() {
        return handle.getServerInfo().getName();
    }

    @Override
    public CompletableFuture<AdaptedServerPing> ping(boolean debug, QueueLogger logger) {
        CompletableFuture<AdaptedServerPing> future = new CompletableFuture<>();

        long sent = System.currentTimeMillis();

        CompletableFuture<ServerPing> serverPing = pingOptions == null ? handle.ping() : handle.ping(pingOptions);

        if(debug) logger.info("[pinger] [" + getName() + "] sending ping");

        serverPing.thenRunAsync(() -> {
            VelocityServerPing ping;
            try {
                ping = new VelocityServerPing(serverPing.get(), sent);
            } catch (Throwable e) {
                markOffline(debug, logger, future, sent, e);
                return;
            }

            offlineTime = 0;
            lastSuccessfulPing = ping;

            if(debug) logger.info(
                    "[pinger] [" + getName() + "] online. motd: "+ping.getPlainDescription()+" " +
                            " players: "+ping.getPlayerCount()+"/"+ping.getMaxPlayers()
            );

            future.complete(ping);
            lastPing = ping;
        }).exceptionally(e -> {
            markOffline(debug, logger, future, sent, e);
            return null;
        });
        return future;
    }

    private void markOffline(boolean debug, QueueLogger logger, CompletableFuture<AdaptedServerPing> future, long sent, Throwable e) {
        long lastOnline = lastSuccessfulPing == null ? 0 : lastSuccessfulPing.getFetchedTime();
        offlineTime = (int) Math.min(sent - lastOnline, Integer.MAX_VALUE) / 1000;

        lastOffline = sent;

        future.completeExceptionally(e);
        lastPing = null;
        tps = null;
        mspt = null;
        if(debug) logger.info("[pinger] [" + getName() + "] offline:", e);
    }

    @Override
    public Optional<AdaptedServerPing> getLastPing() {
        return Optional.ofNullable(lastPing);
    }

    @Override
    public boolean canAccess(AdaptedPlayer player) {
        return true;
    }

    @Override
    public List<AdaptedPlayer> getPlayers() {
        List<AdaptedPlayer> players = new ArrayList<>();
        for(Player player : handle.getPlayersConnected()) {
            players.add(new VelocityPlayer(player));
        }
        return players;
    }

    @Override
    public int getOfflineTime() {
        return offlineTime;
    }

    @Override
    public boolean justWentOnline() {
        return System.currentTimeMillis()-lastOffline <= (AjQueueAPI.getInstance().getConfig().getDouble("wait-time") * 2 * 1000) && isOnline();
    }

    @Override
    public boolean shouldWaitAfterOnline() {
        return System.currentTimeMillis()-lastOffline <= (AjQueueAPI.getInstance().getConfig().getDouble("wait-after-online") * 2 * 1000) && getLastPing().isPresent();
    }

    private long lastTPS = 0;
    private Double tps = null;
    @Override
    public void setTPS(double tps) {
        lastTPS = System.currentTimeMillis();
        this.tps = tps;
    }

    @Override
    public Optional<Double> getTPS() {
        if(System.currentTimeMillis() - lastTPS > 10e3) return Optional.empty();
        return Optional.ofNullable(tps);
    }


    private long lastMSPT = 0;
    private Double mspt = null;
    @Override
    public void setMSPT(double mspt) {
        lastMSPT = System.currentTimeMillis();
        this.mspt = mspt;
    }

    @Override
    public Optional<Double> getMSPT() {
        if(System.currentTimeMillis() - lastMSPT > 10e3) return Optional.empty();
        return Optional.ofNullable(mspt);
    }


    @Override
    public RegisteredServer getHandle() {
        return handle;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof VelocityServer)) return false;
        VelocityServer that = (VelocityServer) o;
        return getHandle().equals(that.getHandle());
    }

    @Override
    public int hashCode() {
        return Objects.hash(getHandle());
    }
}
