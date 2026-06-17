package com.s4apps.logpipe;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import com.s4apps.logpipe.model.ApacheLog;

// Holds the fields of one Apache log line as strings.
//
// When importing, ImportCommand.process1Line() tokenises the log line and calls
// pushCol() for each field in order. The index constants below map the logical
// column names to their position in the rowColumns array.
//
// The column layout reflects the Apache combined log format:
//
//   index  field
//   -----  -----
//     0    IP address
//     1    ident (almost always "-", unused)
//     2    auth user (almost always "-", unused)
//     3    date/time  (converted to "yyyy-MM-dd HH:mm:ss" UTC)
//     4    HTTP method  (split out of the request line)
//     5    URL path     (split out of the request line)
//     6    query string (split out of the request line, without the "?")
//     7    HTTP version (split out of the request line)
//     8    response code
//     9    response size in bytes
//    10    referer  (called "server" for historical reasons)
//    11    user-agent string (called "server2" for historical reasons)
//    12    browser  (optional extra field; unused in standard combined format)
//
// When reading from the database (e.g. during a rebuild), the constructor that
// accepts an ApacheLog JPA entity is used instead of pushCol().
// The old JDBC ResultSet constructor has been removed — all DB access now goes via JPA.
public class RowStringStorage {

    private static final int IDX_IP = 0;
    private static final int IDX_DATE = 3;
    private static final int IDX_METHOD = 4;
    private static final int IDX_URL = 5;
    private static final int IDX_QUERY_STRING = 6;
    private static final int IDX_HTTP_VER = 7;
    private static final int IDX_RESPONSE = 8;
    private static final int IDX_SIZE = 9;
    private static final int IDX_SERVER = 10;
    private static final int IDX_SERVER2 = 11;
    private static final int IDX_BROWSER = 12;

    private final String[] rowColumns = new String[15];
    private String existingId = null;  // null for new rows; populated when loaded from DB
    private int nextCol = 0;           // cursor used by pushCol() during import
    ConfigData cd;

    public RowStringStorage(ConfigData configData) {
        cd = configData;
    }

    public RowStringStorage(ConfigData configData, ApacheLog log) {
        cd = configData;
        existingId = log.getId();
        rowColumns[IDX_IP] = log.getIp();
        rowColumns[IDX_DATE] = formatDate(log.getDate());
        rowColumns[IDX_METHOD] = log.getMethod();
        rowColumns[IDX_URL] = log.getUrl();
        rowColumns[IDX_QUERY_STRING] = log.getQueryString();
        rowColumns[IDX_RESPONSE] = toStringOrNull(log.getResponse());
        rowColumns[IDX_SIZE] = toStringOrNull(log.getSize());
        rowColumns[IDX_SERVER] = log.getServer();
        rowColumns[IDX_SERVER2] = log.getServer2();
        rowColumns[IDX_BROWSER] = log.getBrowser();
    }

    // --- Ignore-flag helpers ---
    // Each method checks whether this row matches one of the "ignore" rules loaded
    // from the database. "Ignored" rows are kept in the database but excluded from
    // analytics queries (ignoreReason > 0). IPs and methods use exact matching;
    // URLs and servers use prefix matching so a rule like "/wp-admin" covers all
    // sub-paths. Methods are pre-normalised to uppercase in ConfigRepository.

    public boolean ignoreIp() {
        return cd.ipsToIgnore().contains(getIp().toLowerCase());
    }

    public boolean ignoreUrl() {
        for (String findUrl : cd.urlsToIgnore()) {
            if (getUrl().toLowerCase().startsWith(findUrl)) return true;
        }
        return false;
    }

    public boolean ignoreServer() {
        for (String findServer : cd.serversToIgnore()) {
            if (getServer().toLowerCase().startsWith(findServer)) return true;
        }
        return false;
    }

    public boolean ignoreMethod() {
        for (String findMethod : cd.methodsToIgnore()) {
            if (getMethod().toUpperCase().equals(findMethod)) return true;
        }
        return false;
    }

    public boolean ignoreBot() {
        String browser = getBrowser().toLowerCase();
        return browser.contains("bot") || browser.contains("crawler") || browser.contains("spider");
    }

    // Returns a bitmask encoding every reason this row should be ignored.
    // The bit values are defined in ToolsAndConstants (REASON_IP=2, REASON_URL=4,
    // REASON_SERVER=8, REASON_METHOD=16). A value of 0 means "do not ignore".
    // Storing individual boolean columns AND the combined bitmask lets the
    // CheckCommand verify they are consistent.
    public int getIgnoreReason() {
        int ignoreReasons = 0;
        if (ignoreIp())     ignoreReasons |= ToolsAndConstants.REASON_IP;
        if (ignoreUrl())    ignoreReasons |= ToolsAndConstants.REASON_URL;
        if (ignoreServer()) ignoreReasons |= ToolsAndConstants.REASON_SERVER;
        if (ignoreMethod()) ignoreReasons |= ToolsAndConstants.REASON_METHOD;
        if (ignoreBot())    ignoreReasons |= ToolsAndConstants.REASON_BOT;
        return ignoreReasons;
    }

    public void pushCol(String val) {
        rowColumns[nextCol++] = val;
    }

    public String getIp()          { return rowColumns[IDX_IP]; }
    public String getDate()        { return rowColumns[IDX_DATE]; }
    public String getMethod()      { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_METHOD]); }
    public String getUrl()         { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_URL]); }
    public String getQueryString() { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_QUERY_STRING]); }
    public String getHttpVer()     { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_HTTP_VER]); }
    public String getResponse()    { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_RESPONSE]); }
    public String getSize()        { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_SIZE]); }
    public String getServer()      { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_SERVER]); }
    public String getBrowser()     { return ToolsAndConstants.nullToEmpty(rowColumns[IDX_BROWSER]); }

    public String getServer2() {
        String s = ToolsAndConstants.nullToEmpty(rowColumns[IDX_SERVER2]);
        return s.length() > 200 ? s.substring(0, 200) : s;
    }

    // Returns true if this row matches a "delete" rule. Unlike ignore rules, delete
    // rules cause the row to be physically removed from the database (not just flagged).
    // Matching logic is the same as ignore: exact match for IPs/methods, prefix
    // match for URLs/servers.
    public boolean isDeleteRow() {
        if (cd.ipsToDelete().contains(getIp().toLowerCase())) return true;
        for (String u : cd.urlsToDelete()) {
            if (getUrl().toLowerCase().startsWith(u)) return true;
        }
        for (String s : cd.serversToDelete()) {
            if (getServer().toLowerCase().startsWith(s)) return true;
        }
        return cd.methodsToDelete().contains(getMethod().toUpperCase());
    }

    // Returns the row's unique identifier.
    // For rows loaded from the database the stored ID is used directly.
    // For new rows (during import) the ID is derived by concatenating all field
    // values and hashing them with SHA-256. This gives us a deterministic,
    // duplicate-resistant key: re-importing the same log file will produce the
    // same IDs, so insertRow() in LogRepository can skip rows that already exist.
    public String getId() {
        if (existingId != null) return existingId;
        StringBuilder sb = new StringBuilder();
        for (String col : rowColumns) sb.append(col);
        return ToolsAndConstants.hash(sb.toString());
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append('"').append(getId()).append('"');
        for (String col : rowColumns) {
            sb.append(",\"").append(ToolsAndConstants.escapeCSV(col)).append('"');
        }
        sb.append(",\"").append(getIgnoreReason()).append('"');
        return sb.toString();
    }

    private String formatDate(LocalDateTime dt) {
        if (dt == null) return null;
        return dt.format(DateTimeFormatter.ofPattern(ToolsAndConstants.DATE_FORMAT_STRING));
    }

    private String toStringOrNull(Integer value) {
        return value == null ? null : value.toString();
    }
}
