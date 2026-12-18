package com.bluemoon.auth;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Versioned length-delimited UTF-8 wire codec aligned with ExportWire v1 (contract #90).
 * Strict size/field bounds enforced before allocation; never uses Java object deserialization.
 */
public final class TrustedAuthWire {
    public static final String MIME = "application/vnd.bluemoon.auth-v1";
    public static final int VERSION = 1;
    public static final int MAX_FIELDS = 32;
    public static final int MAX_ENVELOPE_BYTES = 1048576;
    public static final int MAX_AUTH_REQUEST_BYTES = 8192;
    public static final int MAX_KEY_BYTES = 80;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String BEARER_PATTERN = "[A-Za-z0-9_-]{43}";

    private TrustedAuthWire() { }

    public static String generateBearerToken() {
        byte[] bytes = new byte[32]; // 256 bits entropy -> 43 URL-safe Base64 chars without padding
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static boolean isValidBearerFormat(String token) {
        return token != null && token.matches(BEARER_PATTERN);
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    public static byte[] encode(Map<String, String> map) throws IOException {
        if (map == null || map.size() > MAX_FIELDS) {
            throw new IOException("Invalid envelope");
        }
        var bytes = new ByteArrayOutputStream();
        var out = new DataOutputStream(bytes);
        out.writeInt(VERSION);
        out.writeInt(map.size());
        for (var entry : new TreeMap<>(map).entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                throw new IOException("Null wire field");
            }
            writeText(out, entry.getKey(), MAX_KEY_BYTES);
            writeText(out, entry.getValue(), MAX_ENVELOPE_BYTES);
        }
        if (bytes.size() > MAX_ENVELOPE_BYTES) {
            throw new IOException("Envelope limit exceeded");
        }
        return bytes.toByteArray();
    }

    public static Map<String, String> decode(InputStream source, int limit) throws IOException {
        if (limit <= 0 || limit > MAX_ENVELOPE_BYTES) {
            throw new IOException("Invalid decode limit");
        }
        byte[] bytes = source.readNBytes(limit + 1);
        if (bytes.length > limit) {
            throw new IOException("Envelope limit exceeded");
        }
        var in = new DataInputStream(new ByteArrayInputStream(bytes));
        int version = in.readInt();
        if (version != VERSION) {
            throw new IOException("Unsupported wire version");
        }
        int count = in.readInt();
        if (count < 0 || count > MAX_FIELDS) {
            throw new IOException("Field count limit");
        }
        var result = new HashMap<String, String>(count);
        for (int i = 0; i < count; i++) {
            String key = readText(in, MAX_KEY_BYTES);
            String value = readText(in, limit);
            if (result.put(key, value) != null) {
                throw new IOException("Duplicate wire field");
            }
        }
        if (in.read() != -1) {
            throw new IOException("Trailing wire bytes");
        }
        return Map.copyOf(result);
    }

    /** Strictly enforces allowlisted keys; rejects unknown security fields (actorId, role, owner, sessionId, etc.). */
    public static void requireExactFields(Map<String, String> data, Set<String> allowed) {
        if (data == null || !data.keySet().equals(allowed)) {
            throw new IllegalArgumentException("Unexpected or missing wire fields");
        }
    }

    private static void writeText(DataOutputStream out, String text, int maxBytes) throws IOException {
        byte[] encoded;
        try {
            ByteBuffer buf = StandardCharsets.UTF_8.newEncoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .encode(CharBuffer.wrap(text));
            encoded = new byte[buf.remaining()];
            buf.get(encoded);
        } catch (CharacterCodingException ex) {
            throw new IOException("Invalid Unicode text");
        }
        if (encoded.length > maxBytes) {
            throw new IOException("Field byte limit exceeded");
        }
        out.writeInt(encoded.length);
        out.write(encoded);
    }

    private static String readText(DataInputStream in, int maxBytes) throws IOException {
        int len = in.readInt();
        if (len < 0 || len > maxBytes) {
            throw new IOException("Field byte limit");
        }
        byte[] buf = in.readNBytes(len);
        if (buf.length != len) {
            throw new EOFException("Truncated wire field");
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(buf))
                    .toString();
        } catch (CharacterCodingException ex) {
            throw new IOException("Malformed UTF-8 text");
        }
    }
}
