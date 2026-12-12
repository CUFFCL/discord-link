package com.cuffcl.discordlink.discord;

import com.cuffcl.discordlink.config.Settings;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.logging.Logger;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.exceptions.HierarchyException;
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException;

/** Applies a link to the Discord member (verified role, nickname suffix) and takes it off again. */
final class MemberSync {

    private final Supplier<Settings> settings;
    private final Logger logger;

    MemberSync(Supplier<Settings> settings, Logger logger) {
        this.settings = settings;
        this.logger = logger;
    }

    void linked(Member member, String minecraftName) {
        Settings.Discord discord = settings.get().discord();
        Role role = verifiedRole(member.getGuild(), discord);
        if (role != null && !member.getRoles().contains(role)) {
            run("add the verified role", () -> member.getGuild().addRoleToMember(member, role).queue(null, this::failed));
        }
        if (discord.nicknameSync()) {
            setNickname(member, minecraftName);
        }
    }

    void renamed(Member member, String newName) {
        if (settings.get().discord().nicknameSync()) {
            setNickname(member, newName);
        }
    }

    void unlinked(Member member, String minecraftName) {
        Settings.Discord discord = settings.get().discord();
        Role role = verifiedRole(member.getGuild(), discord);
        if (role != null && member.getRoles().contains(role)) {
            run("remove the verified role", () -> member.getGuild().removeRoleFromMember(member, role).queue(null, this::failed));
        }
        String current = member.getNickname();
        if (discord.nicknameSync() && current != null) {
            String restored = Nicknames.stripSuffix(current, minecraftName);
            if (!restored.equals(current)) {
                run("restore the nickname", () -> member.modifyNickname(restored.isEmpty() ? null : restored).queue(null, this::failed));
            }
        }
    }

    /** Looks the member up by id first; nothing happens when they left the server. */
    void unlinked(JDA jda, String discordId, String minecraftName) {
        withMember(jda, discordId, member -> unlinked(member, minecraftName));
    }

    void renamed(JDA jda, String discordId, String newName) {
        withMember(jda, discordId, member -> renamed(member, newName));
    }

    private void withMember(JDA jda, String discordId, Consumer<Member> action) {
        Guild guild = jda == null ? null : jda.getGuildById(settings.get().discord().guildId());
        if (guild != null) {
            guild.retrieveMemberById(discordId).queue(action, notMember -> { });
        }
    }

    private void setNickname(Member member, String minecraftName) {
        String base = member.getNickname() != null ? member.getNickname() : member.getUser().getName();
        String nickname = Nicknames.withSuffix(base, minecraftName);
        if (!nickname.equals(member.getNickname())) {
            run("change the nickname", () -> member.modifyNickname(nickname).queue(null, this::failed));
        }
    }

    private Role verifiedRole(Guild guild, Settings.Discord discord) {
        if (discord.verifiedRoleId().isEmpty()) {
            return null;
        }
        Role role = guild.getRoleById(discord.verifiedRoleId());
        if (role == null) {
            logger.warning("discord.verified-role-id does not match a role in the Discord server");
        }
        return role;
    }

    /** JDA checks role hierarchy and permissions before sending and throws right away. */
    private void run(String what, Runnable action) {
        try {
            action.run();
        } catch (HierarchyException | InsufficientPermissionException e) {
            logger.warning("Could not " + what + ": " + e.getMessage()
                    + ". The bot's role must be above the members' roles and have Manage Roles / Manage Nicknames.");
        }
    }

    private void failed(Throwable error) {
        logger.warning("Discord rejected a role or nickname change: " + error.getMessage());
    }
}
