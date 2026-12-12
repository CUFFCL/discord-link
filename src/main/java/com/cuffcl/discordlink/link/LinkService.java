package com.cuffcl.discordlink.link;

import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.link.LinkResults.CodeResult;
import com.cuffcl.discordlink.link.LinkResults.RedeemResult;
import com.cuffcl.discordlink.link.LinkResults.UnlinkResult;
import com.cuffcl.discordlink.storage.Database;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.LongSupplier;

/**
 * Account linking used by both the in-game commands and the Discord commands. Every method runs its database work on
 * the given executor and never blocks the caller.
 *
 * <p>Linking always goes Minecraft to Discord: the server shows the code only to the player who owns the account,
 * and whoever types it in Discord proves they read it there.
 */
public final class LinkService {

    private final LinkStore store;
    private final Executor executor;
    private final LongSupplier clock;
    private volatile Settings.Link settings;
    private volatile boolean notificationsDefault;
    private volatile AttemptLimiter failedRedeems;

    public LinkService(Database database, Executor executor, LongSupplier clock, Settings settings) {
        this.store = new LinkStore(database);
        this.executor = executor;
        this.clock = clock;
        configure(settings);
    }

    public void configure(Settings settings) {
        Settings.Link link = settings.link();
        if (this.settings == null || this.settings.maxFailedAttempts() != link.maxFailedAttempts()
                || this.settings.failedAttemptWindowMinutes() != link.failedAttemptWindowMinutes()) {
            failedRedeems = new AttemptLimiter(link.maxFailedAttempts(), link.failedAttemptWindowMinutes() * 60_000L, clock);
        }
        this.settings = link;
        this.notificationsDefault = settings.broadcast().notificationsDefault();
    }

    public Settings.Link settings() {
        return settings;
    }

    public CompletableFuture<CodeResult> requestCode(UUID uuid, String minecraftName) {
        Settings.Link link = settings;
        return async(() -> store.issueCode(uuid, minecraftName, clock.getAsLong(), link.codeExpiryMinutes() * 60_000L,
                link.newCodeCooldownSeconds() * 1000L, link.codeLength()));
    }

    public CompletableFuture<RedeemResult> redeem(String rawCode, String discordId) {
        return async(() -> {
            AttemptLimiter limiter = failedRedeems;
            long blockedMs = limiter.blockedForMs(discordId);
            if (blockedMs > 0) {
                return new RedeemResult.TooManyAttempts((blockedMs + 999) / 1000);
            }
            String code = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
            RedeemResult result = store.redeem(code, discordId, clock.getAsLong(), notificationsDefault);
            if (result instanceof RedeemResult.InvalidCode) {
                limiter.recordFailure(discordId);
            } else if (result instanceof RedeemResult.Linked) {
                limiter.reset(discordId);
            }
            return result;
        });
    }

    public CompletableFuture<Optional<LinkedAccount>> byUuid(UUID uuid) {
        return async(() -> store.byUuid(uuid));
    }

    public CompletableFuture<Optional<LinkedAccount>> byDiscordId(String discordId) {
        return async(() -> store.byDiscordId(discordId));
    }

    public CompletableFuture<UnlinkResult> unlink(UUID uuid) {
        return async(() -> toResult(store.unlinkByUuid(uuid)));
    }

    public CompletableFuture<UnlinkResult> unlink(String discordId) {
        return async(() -> toResult(store.unlinkByDiscordId(discordId)));
    }

    private static UnlinkResult toResult(Optional<LinkedAccount> removed) {
        return removed.<UnlinkResult>map(UnlinkResult.Unlinked::new).orElseGet(UnlinkResult.NotLinked::new);
    }

    /** The new setting, or empty when the Discord user is not linked. */
    public CompletableFuture<Optional<Boolean>> toggleNotifications(String discordId) {
        return async(() -> store.toggleNotifications(discordId));
    }

    /** The account as it was before the rename, or empty when the player is not linked or kept the name. */
    public CompletableFuture<Optional<LinkedAccount>> rename(UUID uuid, String name) {
        return async(() -> store.rename(uuid, name));
    }

    public CompletableFuture<List<LinkedAccount>> withNotifications() {
        return async(store::withNotifications);
    }

    public CompletableFuture<List<LinkedAccount>> recent(int limit) {
        return async(() -> store.recent(limit));
    }

    public CompletableFuture<Integer> count() {
        return async(store::count);
    }

    /** Housekeeping, run periodically. */
    public CompletableFuture<Integer> purge() {
        return async(() -> {
            failedRedeems.purge();
            return store.purgeExpiredCodes(clock.getAsLong());
        });
    }

    @FunctionalInterface
    private interface SqlWork<T> {
        T run() throws SQLException;
    }

    private <T> CompletableFuture<T> async(SqlWork<T> work) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return work.run();
            } catch (SQLException e) {
                throw new CompletionException(e);
            }
        }, executor);
    }
}
