package com.framora.util;

import java.util.Locale;

public final class FileNames {

    private FileNames() {}

    /** Lower-case extension without the dot, or an empty string. */
    public static String extension(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /** Removes any path and replaces unsafe characters, so the name can be used inside a storage key. */
    public static String safe(String filename) {
        if (filename == null || filename.isBlank()) {
            return "file";
        }
        String name = filename;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[^A-Za-z0-9._-]", "_").replaceAll("_{2,}", "_");
        // no leading dots, so the name can never be a hidden file or ".."
        name = name.replaceAll("^\\.+", "");
        if (name.length() > 120) {
            name = name.substring(name.length() - 120);
        }
        return name.isBlank() ? "file" : name;
    }
}
