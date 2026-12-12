package com.cuffcl.discordlink.discord;

import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.integration.BedrockSupport;
import com.cuffcl.discordlink.link.LinkResults.RedeemResult;
import com.cuffcl.discordlink.link.LinkResults.UnlinkResult;
import com.cuffcl.discordlink.link.LinkService;
import com.cuffcl.discordlink.link.LinkedAccount;
import java.time.Instant;
import java.util.List;
import java.util.function.Supplier;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.InteractionHook;
import net.dv8tion.jda.api.interactions.commands.DefaultMemberPermissions;
import net.dv8tion.jda.api.interactions.commands.OptionMapping;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.CommandData;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.OptionData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;

/**
 * The bot's slash commands. All replies are ephemeral: only the member who ran the command sees them.
 *
 * <p>{@code /broadcast} and {@code /linked} are registered as staff commands (Administrator and Manage Server by
 * default); server owners can change who may use them under Server Settings, Integrations.
 */
final class SlashCommands extends ListenerAdapter {

    private static final int LINKED_LIST_SIZE = 25;

    private final Supplier<Settings> settings;
    private final LinkService links;
    private final MemberSync members;
    private final BedrockSupport bedrock;
    private final Logger logger;

    SlashCommands(Supplier<Settings> settings, LinkService links, MemberSync members, BedrockSupport bedrock, Logger logger) {
        this.settings = settings;
        this.links = links;
        this.members = members;
        this.bedrock = bedrock;
        this.logger = logger;
    }

    static List<CommandData> definitions() {
        return List.of(
                Commands.slash("link", "Link your Discord account to your Minecraft account")
                        .addOptions(new OptionData(OptionType.STRING, "code", "The code shown in-game after /link", true)
                                .setMinLength(6).setMaxLength(12)),
                Commands.slash("unlink", "Remove the link between your Discord and Minecraft accounts"),
                Commands.slash("status", "Show which Minecraft account your Discord account is linked to"),
                Commands.slash("notifications", "Announcements sent to you as direct messages")
                        .addSubcommands(new SubcommandData("toggle", "Turn announcement DMs on or off")),
                Commands.slash("broadcast", "Send an announcement to linked members")
                        .addOptions(new OptionData(OptionType.STRING, "message", "The announcement", true).setMaxLength(4000))
                        .setDefaultPermissions(DefaultMemberPermissions.DISABLED),
                Commands.slash("linked", "Look up linked accounts")
                        .addOptions(new OptionData(OptionType.USER, "member", "Show only this member", false))
                        .setDefaultPermissions(DefaultMemberPermissions.enabledFor(Permission.MANAGE_SERVER)));
    }

    @Override
    public void onSlashCommandInteraction(SlashCommandInteractionEvent event) {
        String guildId = settings.get().discord().guildId();
        if (event.getGuild() == null || !event.getGuild().getId().equals(guildId)) {
            return; // commands of another bot, or this bot added to a second server
        }
        try {
            switch (event.getName()) {
                case "link" -> link(event);
                case "unlink" -> unlink(event);
                case "status" -> status(event);
                case "notifications" -> notifications(event);
                case "broadcast" -> broadcast(event);
                case "linked" -> linked(event);
                default -> { }
            }
        } catch (RuntimeException e) {
            logger.log(Level.SEVERE, "Discord command /" + event.getName() + " failed", e);
        }
    }

    private void link(SlashCommandInteractionEvent event) {
        String code = event.getOption("code", "", OptionMapping::getAsString);
        Member member = event.getMember();
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        links.redeem(code, event.getUser().getId()).whenComplete((result, error) -> {
            if (error != null) {
                failed(hook, "linking an account", error);
                return;
            }
            if (result instanceof RedeemResult.Linked linked) {
                LinkedAccount account = linked.account();
                Settings current = settings.get();
                hook.sendMessageEmbeds(Embeds.linked(current, display(account))).queue();
                if (member != null) {
                    members.linked(member, account.minecraftName());
                }
                if (current.discord().dmOnLink()) {
                    sendWelcome(event.getUser(), current, account);
                }
            } else if (result instanceof RedeemResult.TooManyAttempts limited) {
                long minutes = Math.max(1, (limited.secondsRemaining() + 59) / 60);
                hook.sendMessage("Too many invalid codes. Try again in " + minutes + (minutes == 1 ? " minute." : " minutes.")).queue();
            } else if (result instanceof RedeemResult.MinecraftAlreadyLinked) {
                hook.sendMessage("That Minecraft account is already linked to another Discord account.").queue();
            } else if (result instanceof RedeemResult.DiscordAlreadyLinked own) {
                hook.sendMessage("Your Discord account is already linked to **" + Embeds.escape(display(own.account()))
                        + "**. Use `/unlink` first.").queue();
            } else {
                hook.sendMessage("That code is invalid or has expired. Run `/link` in-game to get a new one.").queue();
            }
        });
    }

    private void sendWelcome(User user, Settings current, LinkedAccount account) {
        user.openPrivateChannel().queue(channel -> {
            channel.sendMessageEmbeds(Embeds.linked(current, display(account))).queue(null, closed -> { });
            if (current.welcome().enabled()) {
                channel.sendMessageEmbeds(Embeds.welcome(current)).queue(null, closed -> { });
            }
        }, closed -> { });
    }

    private void unlink(SlashCommandInteractionEvent event) {
        Member member = event.getMember();
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        links.unlink(event.getUser().getId()).whenComplete((result, error) -> {
            if (error != null) {
                failed(hook, "unlinking an account", error);
            } else if (result instanceof UnlinkResult.Unlinked unlinked) {
                hook.sendMessage("Your accounts are no longer linked.").queue();
                if (member != null) {
                    members.unlinked(member, unlinked.account().minecraftName());
                }
            } else {
                hook.sendMessage("Your Discord account is not linked to a Minecraft account.").queue();
            }
        });
    }

    private void status(SlashCommandInteractionEvent event) {
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        links.byDiscordId(event.getUser().getId()).whenComplete((account, error) -> {
            if (error != null) {
                failed(hook, "reading a link", error);
            } else if (account.isEmpty()) {
                hook.sendMessage("You are not linked. Run `/link` in-game to get a code.").queue();
            } else {
                hook.sendMessage("Linked to **" + Embeds.escape(display(account.get())) + "**. Announcement DMs are "
                        + (account.get().notificationsEnabled() ? "**on**." : "**off**.")).queue();
            }
        });
    }

    private void notifications(SlashCommandInteractionEvent event) {
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        links.toggleNotifications(event.getUser().getId()).whenComplete((enabled, error) -> {
            if (error != null) {
                failed(hook, "changing notifications", error);
            } else if (enabled.isEmpty()) {
                hook.sendMessage("Link your account first: run `/link` in-game.").queue();
            } else {
                hook.sendMessage(enabled.get()
                        ? "Announcement DMs are now **on**."
                        : "Announcement DMs are now **off**.").queue();
            }
        });
    }

    private void broadcast(SlashCommandInteractionEvent event) {
        String message = event.getOption("message", "", OptionMapping::getAsString);
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        Broadcaster.send(event.getJDA(), settings.get(), links, message).whenComplete((result, error) -> {
            if (error != null) {
                failed(hook, "sending a broadcast", error);
            } else {
                hook.sendMessage("Sent as " + result.dms() + " direct message(s)"
                        + (result.posted() ? " and posted in the announcement channel." : ".")).queue();
            }
        });
    }

    private void linked(SlashCommandInteractionEvent event) {
        User user = event.getOption("member", null, OptionMapping::getAsUser);
        event.deferReply(true).queue();
        InteractionHook hook = event.getHook();
        Settings current = settings.get();
        if (user != null) {
            links.byDiscordId(user.getId()).whenComplete((account, error) -> {
                if (error != null) {
                    failed(hook, "reading a link", error);
                    return;
                }
                hook.sendMessage(account.map(a -> user.getAsMention() + " is linked to **" + Embeds.escape(display(a))
                                + "** since <t:" + Instant.ofEpochMilli(a.linkedAt()).getEpochSecond() + ":D>.")
                        .orElse(user.getAsMention() + " is not linked.")).queue();
            });
            return;
        }
        links.count().thenCombine(links.recent(LINKED_LIST_SIZE), (total, recent) -> {
            StringBuilder lines = new StringBuilder();
            for (LinkedAccount a : recent) {
                lines.append("<@").append(a.discordId()).append("> — ").append(Embeds.escape(display(a))).append('\n');
            }
            if (total > recent.size()) {
                lines.append("*and ").append(total - recent.size()).append(" more; use the member option to look one up*");
            }
            EmbedBuilder embed = Embeds.base(current, "Linked accounts (" + total + ")")
                    .setDescription(recent.isEmpty() ? "No accounts are linked yet." : lines.toString());
            return embed.build();
        }).whenComplete((embed, error) -> {
            if (error != null) {
                failed(hook, "listing links", error);
            } else {
                hook.sendMessageEmbeds(embed).queue();
            }
        });
    }

    private String display(LinkedAccount account) {
        return bedrock.label(account.uuid(), account.minecraftName());
    }

    private void failed(InteractionHook hook, String what, Throwable error) {
        logger.log(Level.SEVERE, "Database error while " + what, error);
        hook.sendMessage("Something went wrong. Please try again later or contact staff.").queue();
    }
}
