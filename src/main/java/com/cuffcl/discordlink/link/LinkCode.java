package com.cuffcl.discordlink.link;

import java.util.UUID;

public record LinkCode(String code, UUID uuid, String minecraftName, long createdAt, long expiresAt) {

    public boolean expired(long now) {
        return now >= expiresAt;
    }
}
