package com.cuffcl.discordlink.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.link.LinkResults.CodeResult;
import com.cuffcl.discordlink.link.LinkResults.RedeemResult;
import com.cuffcl.discordlink.link.LinkResults.UnlinkResult;
import com.cuffcl.discordlink.storage.Database;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LinkServiceTest {

    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final String DISCORD_A = "100000000000000001";
    private static final String DISCORD_B = "100000000000000002";

    @TempDir
    Path folder;

    private final AtomicLong now = new AtomicLong(1_700_000_000_000L);
    private Database database;
    private ExecutorService executor;
    private LinkService links;

    @BeforeEach
    void open() throws Exception {
        Settings settings = Settings.from(new YamlConfiguration());
        database = Database.open(settings.database(), folder, Logger.getLogger("test"));
        // several threads, so the concurrency tests really race inside the store
        executor = Executors.newFixedThreadPool(4);
        links = new LinkService(database, executor, now::get, settings);
    }

    @AfterEach
    void close() {
        executor.shutdownNow();
        database.close();
    }

    private LinkCode issue(UUID uuid, String name) {
        return assertInstanceOf(CodeResult.Issued.class, links.requestCode(uuid, name).join()).code();
    }

    @Test
    void codeLinksTheAccountsOnce() {
        LinkCode code = issue(STEVE, "Steve");

        RedeemResult result = links.redeem(code.code().toLowerCase(), DISCORD_A).join();

        LinkedAccount account = assertInstanceOf(RedeemResult.Linked.class, result).account();
        assertEquals(STEVE, account.uuid());
        assertEquals(DISCORD_A, account.discordId());
        assertFalse(account.notificationsEnabled());
        assertTrue(links.byDiscordId(DISCORD_A).join().isPresent());
        assertInstanceOf(RedeemResult.InvalidCode.class, links.redeem(code.code(), DISCORD_B).join());
    }

    @Test
    void askingAgainReturnsTheSameValidCode() {
        LinkCode first = issue(STEVE, "Steve");
        now.addAndGet(60_000);

        assertEquals(first.code(), issue(STEVE, "Steve").code());
    }

    @Test
    void expiredCodeIsReplaced() {
        Settings.Link link = links.settings();
        LinkCode first = issue(STEVE, "Steve");
        now.addAndGet(link.codeExpiryMinutes() * 60_000L + 1);

        LinkCode second = issue(STEVE, "Steve");
        assertNotEquals(first.code(), second.code());
        assertInstanceOf(RedeemResult.InvalidCode.class, links.redeem(first.code(), DISCORD_A).join());
    }

    @Test
    void cooldownLongerThanTheExpiryDelaysTheNextCode() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("link:\n  code-expiry-minutes: 5\n  new-code-cooldown-seconds: 600\n");
        links.configure(Settings.from(config));
        issue(STEVE, "Steve");
        now.addAndGet(5 * 60_000L + 1);

        CodeResult.Cooldown cooldown = assertInstanceOf(CodeResult.Cooldown.class, links.requestCode(STEVE, "Steve").join());

        assertEquals(300, cooldown.secondsRemaining());
        now.addAndGet(300_000L);
        assertInstanceOf(CodeResult.Issued.class, links.requestCode(STEVE, "Steve").join());
    }

    @Test
    void linkedPlayerGetsNoCode() {
        links.redeem(issue(STEVE, "Steve").code(), DISCORD_A).join();

        assertInstanceOf(CodeResult.AlreadyLinked.class, links.requestCode(STEVE, "Steve").join());
    }

    @Test
    void oneDiscordAccountCannotLinkTwoPlayers() {
        links.redeem(issue(STEVE, "Steve").code(), DISCORD_A).join();
        LinkCode alex = issue(ALEX, "Alex");

        assertInstanceOf(RedeemResult.DiscordAlreadyLinked.class, links.redeem(alex.code(), DISCORD_A).join());
        // the code stays usable by the right person
        assertInstanceOf(RedeemResult.Linked.class, links.redeem(alex.code(), DISCORD_B).join());
    }

    @Test
    void wrongCodesPauseRedeemingForThatUser() {
        int max = links.settings().maxFailedAttempts();
        for (int i = 0; i < max; i++) {
            assertInstanceOf(RedeemResult.InvalidCode.class, links.redeem("WRONG" + i, DISCORD_B).join());
        }
        LinkCode code = issue(STEVE, "Steve");

        assertInstanceOf(RedeemResult.TooManyAttempts.class, links.redeem(code.code(), DISCORD_B).join());
        assertInstanceOf(RedeemResult.Linked.class, links.redeem(code.code(), DISCORD_A).join());
    }

    @Test
    void concurrentRedeemsOfOneCodeLinkExactlyOnce() throws Exception {
        LinkCode code = issue(STEVE, "Steve");
        CountDownLatch start = new CountDownLatch(1);
        List<CompletableFuture<RedeemResult>> attempts = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            String discordId = "2000000000000000" + (10 + i);
            attempts.add(CompletableFuture.supplyAsync(() -> {
                try {
                    start.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
                return links.redeem(code.code(), discordId).join();
            }));
        }
        start.countDown();

        long linked = attempts.stream().map(CompletableFuture::join).filter(RedeemResult.Linked.class::isInstance).count();

        assertEquals(1, linked);
        assertEquals(1, links.count().join());
    }

    @Test
    void unlinkFromEitherSide() {
        links.redeem(issue(STEVE, "Steve").code(), DISCORD_A).join();
        links.redeem(issue(ALEX, "Alex").code(), DISCORD_B).join();

        assertInstanceOf(UnlinkResult.Unlinked.class, links.unlink(STEVE).join());
        assertInstanceOf(UnlinkResult.Unlinked.class, links.unlink(DISCORD_B).join());
        assertInstanceOf(UnlinkResult.NotLinked.class, links.unlink(STEVE).join());
        assertEquals(0, links.count().join());
    }

    @Test
    void toggleNotificationsAndList() {
        links.redeem(issue(STEVE, "Steve").code(), DISCORD_A).join();

        assertEquals(true, links.toggleNotifications(DISCORD_A).join().orElseThrow());
        assertEquals(1, links.withNotifications().join().size());
        assertTrue(links.toggleNotifications(DISCORD_B).join().isEmpty());
    }

    @Test
    void renameReportsThePreviousNameOnlyWhenItChanged() {
        links.redeem(issue(STEVE, "Steve").code(), DISCORD_A).join();

        assertTrue(links.rename(STEVE, "Steve").join().isEmpty());
        assertEquals("Steve", links.rename(STEVE, "Steve2").join().orElseThrow().minecraftName());
        assertEquals("Steve2", links.byUuid(STEVE).join().orElseThrow().minecraftName());
        assertTrue(links.rename(ALEX, "Alex").join().isEmpty());
    }

    @Test
    void purgeRemovesExpiredCodes() {
        issue(STEVE, "Steve");
        issue(ALEX, "Alex");
        now.addAndGet(links.settings().codeExpiryMinutes() * 60_000L + 1);

        assertEquals(2, links.purge().join());
    }

    @Test
    void dataSurvivesReopening() throws Exception {
        links.redeem(issue(STEVE, "Steve").code(), DISCORD_A).join();
        database.close();

        Settings settings = Settings.from(new YamlConfiguration());
        database = Database.open(settings.database(), folder, Logger.getLogger("test"));
        links = new LinkService(database, executor, now::get, settings);

        assertEquals(DISCORD_A, links.byUuid(STEVE).join().orElseThrow().discordId());
    }
}
