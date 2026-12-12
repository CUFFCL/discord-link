package com.cuffcl.discordlink.discord;

import com.cuffcl.discordlink.config.Settings;
import com.cuffcl.discordlink.link.LinkService;
import com.cuffcl.discordlink.link.LinkedAccount;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.Role;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

/** Sends an announcement as DMs to members who turned notifications on, as a channel post, or both. */
public final class Broadcaster {

    public record Result(int dms, boolean posted) {
    }

    private Broadcaster() {
    }

    public static CompletableFuture<Result> send(JDA jda, Settings settings, LinkService links, String message) {
        MessageEmbed embed = Embeds.broadcast(settings, message);
        Settings.Broadcast broadcast = settings.broadcast();
        CompletableFuture<Integer> dms = broadcast.dm() ? dm(jda, links, embed) : CompletableFuture.completedFuture(0);
        CompletableFuture<Boolean> posted = broadcast.channel() ? post(jda, broadcast, embed) : CompletableFuture.completedFuture(false);
        return dms.thenCombine(posted, Result::new);
    }

    private static CompletableFuture<Integer> dm(JDA jda, LinkService links, MessageEmbed embed) {
        return links.withNotifications().thenCompose(accounts -> {
            AtomicInteger sent = new AtomicInteger();
            List<CompletableFuture<?>> deliveries = accounts.stream()
                    .map(LinkedAccount::discordId)
                    .<CompletableFuture<?>>map(id -> jda.openPrivateChannelById(id).submit()
                            .thenCompose(channel -> channel.sendMessageEmbeds(embed).submit())
                            .thenRun(sent::incrementAndGet)
                            // DMs closed, user gone: skipped
                            .exceptionally(error -> null))
                    .toList();
            // JDA's rate limiter spaces these requests out; nothing is sent in parallel bursts
            return CompletableFuture.allOf(deliveries.toArray(CompletableFuture[]::new)).thenApply(done -> sent.get());
        });
    }

    private static CompletableFuture<Boolean> post(JDA jda, Settings.Broadcast broadcast, MessageEmbed embed) {
        TextChannel channel = jda.getTextChannelById(broadcast.channelId());
        if (channel == null) {
            return CompletableFuture.completedFuture(false);
        }
        Role role = broadcast.pingRoleId().isEmpty() ? null : jda.getRoleById(broadcast.pingRoleId());
        return channel.sendMessage(role == null ? "" : role.getAsMention())
                .setEmbeds(embed)
                // only the configured role may be pinged, never @everyone typed into the announcement
                .setAllowedMentions(EnumSet.noneOf(Message.MentionType.class))
                .mentionRoles(role == null ? new String[0] : new String[] {role.getId()})
                .submit()
                .thenApply(sentMessage -> true)
                .exceptionally(error -> false);
    }
}
