package com.versionx.util;

import com.versionx.exception.InvalidRelativePathException;

import java.nio.file.Path;
import java.util.Locale;
import java.util.regex.Pattern;

public final class RelativePath {

    private static final Pattern WINDOWS_DRIVE = Pattern.compile("^[a-zA-Z]:.*");

    private RelativePath() {
    }

    public static String normalize(String value) {
        if (value == null || value.isBlank() || value.length() > 1000
                || value.indexOf('\0') >= 0 || value.indexOf('\\') >= 0
                || value.startsWith("/") || WINDOWS_DRIVE.matcher(value).matches()) {
            throw new InvalidRelativePathException("A safe relative file path is required");
        }

        String[] segments = value.split("/", -1);
        for (String segment : segments) {
            if (segment.isBlank() || segment.equals(".") || segment.equals("..")
                    || segment.indexOf(':') >= 0 || segment.matches(".*[<>\"|?*].*")
                    || segment.endsWith(".") || segment.endsWith(" ")
                    || segment.chars().anyMatch(Character::isISOControl)) {
                throw new InvalidRelativePathException("File paths must not contain empty, dot, or traversal segments");
            }
            String deviceName = segment.split("\\.", 2)[0].toUpperCase(Locale.ROOT);
            if (deviceName.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]")) {
                throw new InvalidRelativePathException("File path contains a reserved device name");
            }
        }

        Path path = Path.of(value).normalize();
        if (path.isAbsolute() || path.startsWith("..") || path.getNameCount() == 0) {
            throw new InvalidRelativePathException("A safe relative file path is required");
        }
        return String.join("/", segments);
    }
}
