package com.cuffcl.discordlink.link;

import com.cuffcl.discordlink.link.LinkResults.CodeResult;
import com.cuffcl.discordlink.link.LinkResults.RedeemResult;
import com.cuffcl.discordlink.storage.Database;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * All SQL for links and codes. Operations that check and then write run in one transaction, and a code is claimed
 * with a conditional delete, so two Discord users redeeming the same code cannot both succeed.
 */
final class LinkStore {

    private static final String ACCOUNT_COLUMNS = "minecraft_uuid, minecraft_name, discord_id, linked_at, notifications_enabled";

    private final Database db;

    LinkStore(Database db) {
        this.db = db;
    }

    @FunctionalInterface
    private interface Work<T> {
        T run(Connection c) throws SQLException;
    }

    private <T> T transaction(Work<T> work) throws SQLException {
        try (Connection c = db.connection()) {
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                c.rollback();
                throw e;
            }
        }
    }

    private <T> T read(Work<T> work) throws SQLException {
        try (Connection c = db.connection()) {
            return work.run(c);
        }
    }

    Optional<LinkedAccount> byUuid(UUID uuid) throws SQLException {
        return read(c -> accountWhere(c, "minecraft_uuid = ?", uuid.toString()));
    }

    Optional<LinkedAccount> byDiscordId(String discordId) throws SQLException {
        return read(c -> accountWhere(c, "discord_id = ?", discordId));
    }

    CodeResult issueCode(UUID uuid, String name, long now, long lifetimeMs, long cooldownMs, int length) throws SQLException {
        return transaction(c -> {
            Optional<LinkedAccount> linked = accountWhere(c, "minecraft_uuid = ?", uuid.toString());
            if (linked.isPresent()) {
                return new CodeResult.AlreadyLinked(linked.get());
            }
            Optional<LinkCode> previous = codeWhere(c, "minecraft_uuid = ? ORDER BY created_at DESC", uuid.toString());
            if (previous.isPresent()) {
                LinkCode code = previous.get();
                if (!code.expired(now)) {
                    return new CodeResult.Issued(code);
                }
                long wait = code.createdAt() + cooldownMs - now;
                if (wait > 0) {
                    return new CodeResult.Cooldown((wait + 999) / 1000);
                }
            }
            update(c, "DELETE FROM link_codes WHERE minecraft_uuid = ?", uuid.toString());
            LinkCode code = new LinkCode(uniqueCode(c, length), uuid, name, now, now + lifetimeMs);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO link_codes (code, minecraft_uuid, minecraft_name, created_at, expires_at) VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, code.code());
                ps.setString(2, uuid.toString());
                ps.setString(3, name);
                ps.setLong(4, code.createdAt());
                ps.setLong(5, code.expiresAt());
                ps.executeUpdate();
            }
            return new CodeResult.Issued(code);
        });
    }

    private String uniqueCode(Connection c, int length) throws SQLException {
        // 32^6 possible codes against a handful of pending ones: a retry is practically never needed
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = CodeGenerator.generate(length);
            if (codeWhere(c, "code = ?", candidate).isEmpty()) {
                return candidate;
            }
        }
        throw new SQLException("Could not find an unused link code");
    }

    /** Returns {@link RedeemResult.InvalidCode} for unknown, expired and already claimed codes alike. */
    RedeemResult redeem(String code, String discordId, long now, boolean notifications) throws SQLException {
        return transaction(c -> {
            Optional<LinkCode> found = codeWhere(c, "code = ?", code);
            if (found.isEmpty()) {
                return new RedeemResult.InvalidCode();
            }
            LinkCode linkCode = found.get();
            if (linkCode.expired(now)) {
                update(c, "DELETE FROM link_codes WHERE code = ?", code);
                return new RedeemResult.InvalidCode();
            }
            Optional<LinkedAccount> minecraftLinked = accountWhere(c, "minecraft_uuid = ?", linkCode.uuid().toString());
            if (minecraftLinked.isPresent()) {
                return new RedeemResult.MinecraftAlreadyLinked(minecraftLinked.get());
            }
            Optional<LinkedAccount> discordLinked = accountWhere(c, "discord_id = ?", discordId);
            if (discordLinked.isPresent()) {
                return new RedeemResult.DiscordAlreadyLinked(discordLinked.get());
            }
            if (update(c, "DELETE FROM link_codes WHERE code = ?", code) != 1) {
                return new RedeemResult.InvalidCode(); // claimed by a concurrent redeem
            }
            LinkedAccount account = new LinkedAccount(linkCode.uuid(), linkCode.minecraftName(), discordId, now, notifications);
            try (PreparedStatement ps = c.prepareStatement(
                    "INSERT INTO linked_accounts (" + ACCOUNT_COLUMNS + ") VALUES (?, ?, ?, ?, ?)")) {
                ps.setString(1, account.uuid().toString());
                ps.setString(2, account.minecraftName());
                ps.setString(3, account.discordId());
                ps.setLong(4, account.linkedAt());
                ps.setBoolean(5, account.notificationsEnabled());
                ps.executeUpdate();
            }
            return new RedeemResult.Linked(account);
        });
    }

    Optional<LinkedAccount> unlinkByUuid(UUID uuid) throws SQLException {
        return unlink("minecraft_uuid = ?", uuid.toString());
    }

    Optional<LinkedAccount> unlinkByDiscordId(String discordId) throws SQLException {
        return unlink("discord_id = ?", discordId);
    }

    private Optional<LinkedAccount> unlink(String where, String value) throws SQLException {
        return transaction(c -> {
            Optional<LinkedAccount> account = accountWhere(c, where, value);
            if (account.isPresent() && update(c, "DELETE FROM linked_accounts WHERE " + where, value) == 1) {
                return account;
            }
            return Optional.<LinkedAccount>empty();
        });
    }

    /** The new setting, or empty when the Discord user is not linked. */
    Optional<Boolean> toggleNotifications(String discordId) throws SQLException {
        return transaction(c -> {
            Optional<LinkedAccount> account = accountWhere(c, "discord_id = ?", discordId);
            if (account.isEmpty()) {
                return Optional.<Boolean>empty();
            }
            boolean enabled = !account.get().notificationsEnabled();
            try (PreparedStatement ps = c.prepareStatement("UPDATE linked_accounts SET notifications_enabled = ? WHERE discord_id = ?")) {
                ps.setBoolean(1, enabled);
                ps.setString(2, discordId);
                ps.executeUpdate();
            }
            return Optional.of(enabled);
        });
    }

    /** Stores a new Minecraft name; returns the account as it was before, or empty when nothing changed. */
    Optional<LinkedAccount> rename(UUID uuid, String name) throws SQLException {
        return transaction(c -> {
            Optional<LinkedAccount> account = accountWhere(c, "minecraft_uuid = ?", uuid.toString());
            if (account.isEmpty() || account.get().minecraftName().equals(name)) {
                return Optional.<LinkedAccount>empty();
            }
            update(c, "UPDATE linked_accounts SET minecraft_name = ? WHERE minecraft_uuid = ?", name, uuid.toString());
            return account;
        });
    }

    List<LinkedAccount> withNotifications() throws SQLException {
        return read(c -> accounts(c, "SELECT " + ACCOUNT_COLUMNS + " FROM linked_accounts WHERE notifications_enabled = ?", true));
    }

    List<LinkedAccount> recent(int limit) throws SQLException {
        return read(c -> accounts(c, "SELECT " + ACCOUNT_COLUMNS + " FROM linked_accounts ORDER BY linked_at DESC LIMIT " + limit));
    }

    int count() throws SQLException {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM linked_accounts"); ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        });
    }

    int purgeExpiredCodes(long now) throws SQLException {
        return read(c -> {
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM link_codes WHERE expires_at <= ?")) {
                ps.setLong(1, now);
                return ps.executeUpdate();
            }
        });
    }

    // ---------------------------------------------------------------- helpers

    private static int update(Connection c, String sql, Object... args) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            return ps.executeUpdate();
        }
    }

    private static Optional<LinkedAccount> accountWhere(Connection c, String where, String value) throws SQLException {
        List<LinkedAccount> found = accounts(c, "SELECT " + ACCOUNT_COLUMNS + " FROM linked_accounts WHERE " + where, value);
        return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
    }

    private static List<LinkedAccount> accounts(Connection c, String sql, Object... args) throws SQLException {
        List<LinkedAccount> result = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            bind(ps, args);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    result.add(new LinkedAccount(UUID.fromString(rs.getString(1)), rs.getString(2), rs.getString(3),
                            rs.getLong(4), rs.getBoolean(5)));
                }
            }
        }
        return result;
    }

    private static Optional<LinkCode> codeWhere(Connection c, String where, String value) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(
                "SELECT code, minecraft_uuid, minecraft_name, created_at, expires_at FROM link_codes WHERE " + where)) {
            ps.setString(1, value);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new LinkCode(rs.getString(1), UUID.fromString(rs.getString(2)), rs.getString(3),
                        rs.getLong(4), rs.getLong(5)));
            }
        }
    }

    private static void bind(PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            ps.setObject(i + 1, args[i]);
        }
    }
}
