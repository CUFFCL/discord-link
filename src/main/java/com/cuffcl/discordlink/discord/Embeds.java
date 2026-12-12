package com.cuffcl.discordlink.discord;

import com.cuffcl.discordlink.config.Settings;
import java.awt.Color;
import java.time.Instant;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.MessageEmbed;

/** Every embed the bot sends, styled with the server's branding from config.yml. */
final class Embeds {

    static final Color SUCCESS = new Color(0x57F287);
    static final Color WARNING = new Color(0xED4245);

    private Embeds() {
    }

    static EmbedBuilder base(Settings settings, String title) {
        return new EmbedBuilder()
                .setTitle(title)
                .setColor(settings.branding().color())
                .setFooter(settings.branding().name())
                .setTimestamp(Instant.now());
    }

    static MessageEmbed linked(Settings settings, String minecraftName) {
        return base(settings, "Account linked")
                .setColor(SUCCESS)
                .setDescription("Your Discord account is now linked to the Minecraft account **" + escape(minecraftName) + "**.")
                .build();
    }

    static MessageEmbed welcome(Settings settings) {
        Settings.Welcome welcome = settings.welcome();
        EmbedBuilder embed = base(settings, welcome.title()).setDescription(welcome.description());
        for (Settings.Field field : welcome.fields()) {
            embed.addField(field.name(), field.value(), field.inline());
        }
        addInvite(settings, embed, "Discord");
        return embed.build();
    }

    static MessageEmbed broadcast(Settings settings, String message) {
        EmbedBuilder embed = base(settings, settings.branding().broadcastTitle()).setDescription(message);
        addInvite(settings, embed, "Join the community");
        return embed.build();
    }

    static MessageEmbed punishment(Settings settings, String text) {
        EmbedBuilder embed = base(settings, "Punishment notice")
                .setColor(WARNING)
                .setDescription(text)
                .setFooter(settings.branding().name() + " • Automated notice; nothing was changed on your Discord account");
        String invite = settings.discord().inviteUrl();
        if (!invite.isEmpty()) {
            embed.addField("Think this is a mistake?", "Contact staff in " + Settings.link(invite), false);
        }
        return embed.build();
    }

    private static void addInvite(Settings settings, EmbedBuilder embed, String label) {
        String invite = settings.discord().inviteUrl();
        if (!invite.isEmpty()) {
            embed.addField(label, Settings.link(invite), false);
        }
    }

    /** Minecraft names may contain underscores, which Discord markdown would turn into italics. */
    static String escape(String text) {
        return text.replaceAll("([_*~`|\\\\>])", "\\\\$1");
    }
}
