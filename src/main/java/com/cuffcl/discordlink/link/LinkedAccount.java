package com.cuffcl.discordlink.link;

import java.util.UUID;

public record LinkedAccount(UUID uuid, String minecraftName, String discordId, long linkedAt, boolean notificationsEnabled) {
}
