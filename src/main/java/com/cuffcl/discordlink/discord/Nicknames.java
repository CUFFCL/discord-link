package com.cuffcl.discordlink.discord;

/** The " (MinecraftName)" suffix added to a member's nickname on link and removed again on unlink. */
final class Nicknames {

    /** Discord's nickname length limit. */
    static final int MAX_LENGTH = 32;

    private Nicknames() {
    }

    /** "base (name)", with base shortened to fit Discord's limit. */
    static String withSuffix(String base, String minecraftName) {
        String suffix = " (" + minecraftName + ")";
        String trimmed = stripAnyTag(base);
        int room = Math.max(0, MAX_LENGTH - suffix.length());
        if (trimmed.length() > room) {
            trimmed = trimmed.substring(0, room).trim();
        }
        String nickname = trimmed + suffix;
        return nickname.length() > MAX_LENGTH ? nickname.substring(0, MAX_LENGTH) : nickname;
    }

    /** Removes a trailing "(...)" tag, such as the suffix of an earlier link. */
    static String stripAnyTag(String nickname) {
        return nickname.replaceAll("\\s*\\([^()]*\\)$", "").trim();
    }

    /**
     * Removes exactly the suffix this plugin added. A nickname that no longer ends with it was changed after linking
     * and is returned unchanged.
     */
    static String stripSuffix(String nickname, String minecraftName) {
        String suffix = " (" + minecraftName + ")";
        return nickname.endsWith(suffix) ? nickname.substring(0, nickname.length() - suffix.length()).trim() : nickname;
    }
}
