package com.cuffcl.discordlink.discord;

import com.cuffcl.discordlink.config.Settings;
import java.util.function.Consumer;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.MessageEmbed;

/** Direct messages sent on behalf of other plugins. */
public final class Notices {

    private Notices() {
    }

    public static MessageEmbed punishment(Settings settings, String text) {
        return Embeds.punishment(settings, text);
    }

    public static void dm(JDA jda, String discordId, MessageEmbed embed, Consumer<Throwable> onFailure) {
        jda.openPrivateChannelById(discordId).queue(
                channel -> channel.sendMessageEmbeds(embed).queue(null, onFailure),
                onFailure);
    }
}
