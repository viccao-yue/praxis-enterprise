package com.kaiwu.praxis.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;
import java.util.zip.GZIPInputStream;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Reads name, version and the DSH bundle declaration from an uploaded plugin {@code .tgz}. */
final class PluginArchives {
    static final int MAX_ARCHIVE_BYTES = 64 * 1024 * 1024;
    private static final int MAX_UNCOMPRESSED_BYTES = 256 * 1024 * 1024;
    private static final int TAR_BLOCK = 512;

    record Manifest(String name, String version, String displayName, String description) {}

    private PluginArchives() {}

    static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (Exception e) {
            throw new IllegalStateException("Cannot hash plugin archive", e);
        }
    }

    static Manifest read(byte[] archive, ObjectMapper json) {
        if (archive == null || archive.length == 0) bad("Plugin archive required");
        if (archive.length > MAX_ARCHIVE_BYTES) {
            throw new ResponseStatusException(
                    HttpStatus.PAYLOAD_TOO_LARGE, "Plugin archive exceeds 64MB");
        }
        if (archive.length < 2 || archive[0] != 0x1f || archive[1] != (byte) 0x8b)
            bad("Plugin archive must be a .tgz");
        byte[] tar = gunzip(archive);
        byte[] manifest = findPackageJson(tar);
        if (manifest == null) bad("Plugin archive is missing package.json");
        try {
            JsonNode root = json.readTree(manifest);
            String name = text(root, "name");
            String version = text(root, "version");
            if (name == null || version == null)
                bad("Plugin package.json requires name and version");
            JsonNode bundle = root.path("dsh").path("bundle");
            if (bundle.isMissingNode() || bundle.isNull() || !bundle.isObject())
                bad("Plugin package.json must declare dsh.bundle");
            String displayName = text(root, "displayName");
            if (displayName == null) displayName = name;
            String description = text(root, "description");
            return new Manifest(name, version, displayName, description == null ? "" : description);
        } catch (ResponseStatusException e) {
            throw e;
        } catch (Exception e) {
            bad("Plugin package.json is invalid");
            return null;
        }
    }

    private static byte[] gunzip(byte[] archive) {
        try (var in = new GZIPInputStream(new ByteArrayInputStream(archive));
                var out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int read;
            while ((read = in.read(buffer)) >= 0) {
                total += read;
                if (total > MAX_UNCOMPRESSED_BYTES) bad("Plugin archive is too large");
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        } catch (ResponseStatusException e) {
            throw e;
        } catch (IOException e) {
            bad("Plugin archive must be a .tgz");
            return new byte[0];
        }
    }

    private static byte[] findPackageJson(byte[] tar) {
        int offset = 0;
        String longName = null;
        while (offset + TAR_BLOCK <= tar.length) {
            if (isZeroBlock(tar, offset)) break;
            String name = longName != null ? longName : tarName(tar, offset);
            longName = null;
            long size = tarSize(tar, offset);
            int type = tar[offset + 156] & 0xff;
            int dataStart = offset + TAR_BLOCK;
            int dataEnd = dataStart + (int) size;
            if (size < 0 || dataEnd < dataStart || dataEnd > tar.length)
                bad("Invalid plugin archive");
            if (type == 'L') {
                longName =
                        new String(tar, dataStart, (int) size, StandardCharsets.UTF_8)
                                .replace("\0", "")
                                .trim();
            } else if (type == 0 || type == '0') {
                String normalized = name.replace('\\', '/');
                if (normalized.contains("..")) bad("Invalid plugin archive path");
                if (normalized.equals("package.json")
                        || normalized.equals("package/package.json")) {
                    byte[] body = new byte[(int) size];
                    System.arraycopy(tar, dataStart, body, 0, (int) size);
                    return body;
                }
            }
            offset = dataStart + padded(size);
        }
        return null;
    }

    private static String tarName(byte[] tar, int offset) {
        String name = cString(tar, offset, 100);
        String prefix = cString(tar, offset + 345, 155);
        if (!prefix.isEmpty()) name = prefix + "/" + name;
        return name;
    }

    private static long tarSize(byte[] tar, int offset) {
        String raw = cString(tar, offset + 124, 12).trim();
        if (raw.isEmpty()) return 0;
        try {
            return Long.parseLong(raw, 8);
        } catch (NumberFormatException e) {
            bad("Invalid plugin archive");
            return 0;
        }
    }

    private static String cString(byte[] tar, int offset, int length) {
        int end = offset;
        int limit = Math.min(tar.length, offset + length);
        while (end < limit && tar[end] != 0) end++;
        return new String(tar, offset, end - offset, StandardCharsets.UTF_8).trim();
    }

    private static boolean isZeroBlock(byte[] tar, int offset) {
        for (int i = 0; i < TAR_BLOCK; i++) if (tar[offset + i] != 0) return false;
        return true;
    }

    private static int padded(long size) {
        long blocks = (size + TAR_BLOCK - 1) / TAR_BLOCK;
        return (int) (blocks * TAR_BLOCK);
    }

    private static String text(JsonNode root, String field) {
        JsonNode value = root.get(field);
        if (value == null || !value.isTextual()) return null;
        String text = value.asText().trim();
        return text.isEmpty() ? null : text;
    }

    static String catalogId(String packageName) {
        if (packageName == null) bad("Invalid plugin package name");
        String raw = packageName.startsWith("@") ? packageName.substring(1) : packageName;
        String id = raw.replace('/', '-').toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z][a-z0-9._-]{0,63}")) bad("Invalid plugin package name");
        return id;
    }

    private static void bad(String message) {
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
