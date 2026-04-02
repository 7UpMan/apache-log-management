package com.s4apps.logpipe;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import com.s4apps.logpipe.model.ApacheLog;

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
    private String existingId = null;
    private int nextCol = 0;
    ConfigData cd;

    public RowStringStorage(ConfigData configData) {
        cd = configData;
    }

    public RowStringStorage(ConfigData configData, ResultSet rs) throws SQLException {
        cd = configData;
        existingId = rs.getString("id");
        rowColumns[IDX_IP] = rs.getString("ip");
        rowColumns[IDX_DATE] = new SimpleDateFormat(ToolsAndConstants.DATE_FORMAT_STRING).format(rs.getTimestamp("date"));
        rowColumns[IDX_METHOD] = rs.getString("method");
        rowColumns[IDX_URL] = rs.getString("url");
        rowColumns[IDX_QUERY_STRING] = rs.getString("queryString");
        rowColumns[IDX_RESPONSE] = rs.getString("response");
        rowColumns[IDX_SIZE] = rs.getString("size");
        rowColumns[IDX_SERVER] = rs.getString("server");
        rowColumns[IDX_SERVER2] = rs.getString("server2");
        rowColumns[IDX_BROWSER] = rs.getString("browser");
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

    public int getIgnoreReason() {
        int ignoreReasons = 0;
        if (ignoreIp())     ignoreReasons |= ToolsAndConstants.REASON_IP;
        if (ignoreUrl())    ignoreReasons |= ToolsAndConstants.REASON_URL;
        if (ignoreServer()) ignoreReasons |= ToolsAndConstants.REASON_SERVER;
        if (ignoreMethod()) ignoreReasons |= ToolsAndConstants.REASON_METHOD;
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
