package com.s4apps.logpipe;

import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class ToolsAndConstants {

    // Utility class — not meant to be instantiated
    private ToolsAndConstants() {}

    // Define the correct data format string
    public static final String DATE_FORMAT_STRING = "yyyy-MM-dd HH:mm:ss";

    // Bitmask values for the ignoreReason column in ApacheLog.
    // Each bit represents one reason the row was flagged for exclusion from analytics.
    // The stored integer is the OR of all applicable bits, so a value of 6 means
    // the row was ignored because of both its IP (2) and its URL (4).
    //
    //   0  = not ignored (normal row)
    //   2  = IP address matched an IgnoreIp rule
    //   4  = URL path matched an IgnoreUrl rule (prefix match)
    //   8  = server/referer matched an IgnoreServer rule
    //  16  = HTTP method matched an IgnoreMethod rule
    public static final int REASON_IP = 2;
    public static final int REASON_URL = 4;
    public static final int REASON_SERVER = 8;
    public static final int REASON_METHOD = 16;
    public static final int REASON_BOT = 32;

    // How often should we commit changes to the database?
    public static final int COMMIT_FREQUENCY = 1000;

    // How often to show a *    
    public static final int PROGRESS_FREQUENCY = 1000;
    public static final int PROGRESS_FREQUENCY_SLOW = 50000;
    
    
    /**
     * Hash the value using SHA-256 and return the hex string. If the value is
     * null then null is returned. If SHA-256 is not available then a message is
     * returned to say so.
     * @param value
     * @return
     */
    public static String hash(String value) {
        if (value == null) {
            return null;
        }

        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");

            // Get its hash
            byte[] encodedhash = digest.digest(value.getBytes(StandardCharsets.UTF_8));

            return bytesToHex(encodedhash);
        } catch (NoSuchAlgorithmException ex) {
            LoggerFactory.getLogger(ToolsAndConstants.class).error("SHA-256 not available", ex);
            return "SHA-256 not available";
        }
    }

    /**
     * Apply escape characters to a field suitable for a CSV around the use of
     * the double quote mark (shift 2).
     *
     * @param field
     * @return
     */
    public static String escapeCSV(String field) {
        if (field == null) {
            return "";
        }
        if (field.equals("-")) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < field.length(); i++) {
            char ch = field.charAt(i);
            if (ch == '"') {
                sb.append('"');
                sb.append('"');
            } else {
                sb.append(ch);
            }
        }

        return sb.toString();
    }

    /**
     * Ensure a string is never returned null.
     *
     * @param input
     * @return
     */
    public static String nullToEmpty(String input) {
        if (input == null) {
            return "";
        }
        return input;
    }

    private static String bytesToHex(byte[] hash) {
        StringBuilder hexString = new StringBuilder(2 * hash.length);
        for (int i = 0; i < hash.length; i++) {
            String hex = Integer.toHexString(0xff & hash[i]);
            if (hex.length() == 1) {
                hexString.append('0');
            }
            hexString.append(hex);
        }
        return hexString.toString();
    }

}
