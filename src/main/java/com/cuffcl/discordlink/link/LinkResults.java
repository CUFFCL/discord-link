package com.cuffcl.discordlink.link;

/** Outcomes of {@link LinkService} operations; sealed so every caller handles every case. */
public final class LinkResults {

    private LinkResults() {
    }

    public sealed interface CodeResult {
        /** A new code, or the player's code that is still valid. */
        record Issued(LinkCode code) implements CodeResult {}
        record AlreadyLinked(LinkedAccount account) implements CodeResult {}
        record Cooldown(long secondsRemaining) implements CodeResult {}
    }

    public sealed interface RedeemResult {
        record Linked(LinkedAccount account) implements RedeemResult {}
        record InvalidCode() implements RedeemResult {}
        record MinecraftAlreadyLinked(LinkedAccount account) implements RedeemResult {}
        record DiscordAlreadyLinked(LinkedAccount account) implements RedeemResult {}
        record TooManyAttempts(long secondsRemaining) implements RedeemResult {}
    }

    public sealed interface UnlinkResult {
        record Unlinked(LinkedAccount account) implements UnlinkResult {}
        record NotLinked() implements UnlinkResult {}
    }
}
