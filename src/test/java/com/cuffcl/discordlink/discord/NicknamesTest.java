package com.cuffcl.discordlink.discord;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class NicknamesTest {

    @Test
    void addsTheMinecraftName() {
        assertEquals("Nick (Steve)", Nicknames.withSuffix("Nick", "Steve"));
    }

    @Test
    void replacesAnEarlierSuffix() {
        assertEquals("Nick (Steve2)", Nicknames.withSuffix("Nick (Steve)", "Steve2"));
    }

    @Test
    void shortensLongNamesToDiscordsLimit() {
        String nickname = Nicknames.withSuffix("A very long display name indeed", "LongMinecraftNam");

        assertTrue(nickname.length() <= Nicknames.MAX_LENGTH);
        assertTrue(nickname.endsWith(" (LongMinecraftNam)"));
    }

    @Test
    void stripsOnlyItsOwnSuffix() {
        assertEquals("Nick", Nicknames.stripSuffix("Nick (Steve)", "Steve"));
        assertEquals("Nick (Builder)", Nicknames.stripSuffix("Nick (Builder)", "Steve"));
    }
}
