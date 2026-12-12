package com.cuffcl.discordlink.link;

import java.security.SecureRandom;

final class CodeGenerator {

    /** No 0/O and 1/I, which are easy to mistype. */
    static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private static final SecureRandom RANDOM = new SecureRandom();

    private CodeGenerator() {
    }

    static String generate(int length) {
        StringBuilder code = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
