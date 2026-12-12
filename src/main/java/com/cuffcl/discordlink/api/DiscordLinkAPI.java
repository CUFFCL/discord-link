package com.cuffcl.discordlink.api;

import com.cuffcl.discordlink.integration.PunishmentNotifier;
import java.util.UUID;

/**
 * Entry point for other plugins. Add the DiscordLink jar as a compile-only dependency and, after applying a
 * punishment, call {@code DiscordLinkAPI.notifyPunishment(target.getUniqueId(), "Griefing")}.
 *
 * <p>Without a compile dependency the same notice can be sent from the console:
 * {@code discord notifypunish <player> <category>}.
 */
public final class DiscordLinkAPI {

    private static volatile PunishmentNotifier punishments;

    private DiscordLinkAPI() {
    }

    /**
     * DMs the player's linked Discord account an informational notice. Never throws.
     *
     * @return false when DiscordLink is not enabled; true does not mean the DM was delivered
     */
    public static boolean notifyPunishment(UUID player, String category) {
        PunishmentNotifier notifier = punishments;
        if (notifier == null) {
            return false;
        }
        notifier.notify(player, category);
        return true;
    }

    /** Called by DiscordLink itself on enable and disable. */
    public static void bind(PunishmentNotifier notifier) {
        punishments = notifier;
    }
}
