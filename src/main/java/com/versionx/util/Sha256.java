package com.versionx.util;

import java.io.IOException;
import java.io.InputStream;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public final class Sha256 {

    private Sha256() {
    }

    public static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", exception);
        }
    }

    public static String hash(byte[] content) {
        return HexFormat.of().formatHex(newDigest().digest(content));
    }

    public static String hash(InputStream input) throws IOException {
        MessageDigest digest = newDigest();
        try (DigestInputStream digestInput = new DigestInputStream(input, digest)) {
            digestInput.transferTo(java.io.OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
