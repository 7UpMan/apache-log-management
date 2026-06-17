package com.s4apps.logpipe;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityTransaction;
import jakarta.persistence.Persistence;
import jakarta.persistence.TypedQuery;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.s4apps.logpipe.model.ApacheLog;
import com.s4apps.logpipe.model.ProcessedLog;

// Single database session for one command run (import, rebuild, sync-crm, etc.).
// Uses the "processlog" persistence unit which has full read/write access to
// all tables. Call close() when done — it commits any open transaction first.
public class LogRepository {

    // getAllRows() pages through the table in chunks to avoid loading the entire
    // table into memory at once. BATCH_SIZE controls how many rows are fetched
    // per query.
    private static final int BATCH_SIZE = 1000;

    private final EntityManagerFactory emf;
    private final EntityManager em;

    // State for the getAllRows() streaming cursor
    private List<ApacheLog> allRowsBatch = null;
    private int allRowsIndex = 0;   // position within the current batch
    private int allRowsOffset = 0;  // total rows already consumed (for next query's OFFSET)

    public LogRepository() {
        SecretsConfig secrets = SecretsConfig.load();
        Map<String, Object> props = new HashMap<>(secrets.getPersistenceProperties("processlog"));
        props.put("jakarta.persistence.jdbc.driver", "com.mysql.cj.jdbc.Driver");
        props.put("hibernate.hbm2ddl.auto", "validate");
        props.put("hibernate.hikari.minimumIdle", "2");
        props.put("hibernate.hikari.maximumPoolSize", "10");
        props.put("hibernate.hikari.idleTimeout", "30000");
        props.put("hibernate.hikari.connectionTimeout", "30000");
        props.put("hibernate.hikari.poolName", "processlog-hikari");

        emf = Persistence.createEntityManagerFactory("processlog", props);
        em = emf.createEntityManager();
    }

    // Insert a new row, skipping it silently if the same ID already exists.
    // This makes re-importing the same log file safe: duplicate rows are ignored.
    // Returns 1 if inserted, 0 if skipped.
    public int insertRow(RowStringStorage rowStringStorage) {
        ensureTransaction();
        ApacheLog existing = em.find(ApacheLog.class, rowStringStorage.getId());
        if (existing != null) {
            return 0;
        }
        ApacheLog entity = new ApacheLog();
        toApacheLog(rowStringStorage, entity);
        em.persist(entity);
        return 1;
    }

    // Used by RebuildCommand: re-evaluates the ignore/delete flags for an existing
    // row against the current rules without touching the data fields themselves.
    public int updateRowFlags(RowStringStorage rowStringStorage) {
        ensureTransaction();
        ApacheLog entity = em.find(ApacheLog.class, rowStringStorage.getId());
        if (entity == null) return 0;
        applyFlags(rowStringStorage, entity);
        em.merge(entity);
        return 1;
    }

    public int delRow(RowStringStorage rowStringStorage) {
        ensureTransaction();
        ApacheLog entity = em.find(ApacheLog.class, rowStringStorage.getId());
        if (entity == null) return 0;
        em.remove(entity);
        return 1;
    }

    public int delOld(LocalDateTime delBeforeDate) {
        ensureTransaction();
        return em.createQuery("DELETE FROM ApacheLog a WHERE a.date < :cutoff")
                .setParameter("cutoff", delBeforeDate)
                .executeUpdate();
    }

    public RowStringStorage getAllRows(ConfigData cd) {
        if (allRowsBatch == null || allRowsIndex >= allRowsBatch.size()) {
            loadNextBatch();
            if (allRowsBatch.isEmpty()) return null;
        }
        return new RowStringStorage(cd, allRowsBatch.get(allRowsIndex++));
    }

    // Fetches Apache log rows that are candidates for syncing to EspoCRM:
    //   - not ignored (ignoreReason = 0)
    //   - a LinkedIn tracking click (queryString starts with "u=")
    //   - not already synced (no matching row in ProcessedLogs)
    // The optional date range is applied if provided.
    @SuppressWarnings("unchecked")
    public List<ApacheLog> fetchLogsForSync(LocalDateTime start, LocalDateTime end) {
        StringBuilder q = new StringBuilder(
            "SELECT a.* FROM ApacheLogs a "
            + "WHERE a.ignoreReason = 0 AND a.queryString LIKE 'u=%' "
            + "AND NOT EXISTS (SELECT 1 FROM ProcessedLogs p WHERE p.apacheLogId = a.id)");
        if (start != null && end != null) q.append(" AND a.date >= :start AND a.date <= :end");
        else if (start != null)           q.append(" AND a.date >= :start");
        else if (end   != null)           q.append(" AND a.date <= :end");

        var query = em.createNativeQuery(q.toString(), ApacheLog.class);
        if (start != null) query.setParameter("start", start);
        if (end   != null) query.setParameter("end",   end);
        return query.getResultList();
    }

    // Records that an ApacheLog row has been successfully synced to EspoCRM.
    // Called once per row in SyncCrmCommand after the CRM action is created.
    public void insertProcessedLog(String apacheLogId, String leadId) {
        ensureTransaction();
        em.persist(new ProcessedLog(apacheLogId, leadId));
    }

    public List<String> getIgnoreIps() {
        return em.createQuery("SELECT i.ip FROM IgnoreIp i", String.class).getResultList();
    }

    public List<String> getIgnoreMethods() {
        return em.createQuery("SELECT i.method FROM IgnoreMethod i", String.class).getResultList();
    }

    public List<String> getIgnoreServers() {
        return em.createQuery("SELECT i.server FROM IgnoreServer i", String.class).getResultList();
    }

    public List<String> getIgnoreUrls() {
        return em.createQuery("SELECT i.url FROM IgnoreUrl i", String.class).getResultList();
    }

    public List<String> getDeleteIps() {
        return em.createQuery("SELECT d.ip FROM DeleteIp d", String.class).getResultList();
    }

    public List<String> getDeleteMethods() {
        return em.createQuery("SELECT d.method FROM DeleteMethod d", String.class).getResultList();
    }

    public List<String> getDeleteServers() {
        return em.createQuery("SELECT d.server FROM DeleteServer d", String.class).getResultList();
    }

    public List<String> getDeleteUrls() {
        return em.createQuery("SELECT d.url FROM DeleteUrl d", String.class).getResultList();
    }

    public long countDeleteIpMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, DeleteIp d WHERE al.ip = d.ip", Long.class).getSingleResult();
    }

    public long countDeleteUrlMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, DeleteUrl d WHERE substring(al.url, 1, length(d.url)) = d.url", Long.class).getSingleResult();
    }

    public long countDeleteServerMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, DeleteServer d WHERE al.server = d.server", Long.class).getSingleResult();
    }

    public long countDeleteMethodMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, DeleteMethod d WHERE substring(al.method, 1, length(d.method)) = d.method", Long.class).getSingleResult();
    }

    public long countIgnoreIpMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, IgnoreIp ig WHERE al.ip = ig.ip", Long.class).getSingleResult();
    }

    public long countIgnoreIpFlagged() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al WHERE al.ignoreIp = true", Long.class).getSingleResult();
    }

    public long countIgnoreUrlMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, IgnoreUrl ig WHERE substring(al.url, 1, length(ig.url)) = ig.url", Long.class).getSingleResult();
    }

    public long countIgnoreUrlFlagged() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al WHERE al.ignoreUrl = true", Long.class).getSingleResult();
    }

    public long countIgnoreServerMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, IgnoreServer ig WHERE al.server = ig.server", Long.class).getSingleResult();
    }

    public long countIgnoreServerFlagged() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al WHERE al.ignoreServer = true", Long.class).getSingleResult();
    }

    public long countIgnoreMethodMatches() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al, IgnoreMethod ig WHERE al.method = ig.method", Long.class).getSingleResult();
    }

    public long countIgnoreMethodFlagged() {
        return em.createQuery("SELECT COUNT(al) FROM ApacheLog al WHERE al.ignoreMethod = true", Long.class).getSingleResult();
    }

    public long countIgnoreBotFlagged() {
        return em.createQuery(
                "SELECT COUNT(al) FROM ApacheLog al WHERE al.ignoreBot = true",
                Long.class).getSingleResult();
    }

    public long countIgnoreReasonMismatch() {
        return em.createQuery(
                "SELECT COUNT(al) FROM ApacheLog al WHERE "
                + "(CASE WHEN al.ignoreIp = true THEN 2 ELSE 0 END) "
                + "+ (CASE WHEN al.ignoreUrl = true THEN 4 ELSE 0 END) "
                + "+ (CASE WHEN al.ignoreServer = true THEN 8 ELSE 0 END) "
                + "+ (CASE WHEN al.ignoreMethod = true THEN 16 ELSE 0 END) "
                + "+ (CASE WHEN al.ignoreBot = true THEN 32 ELSE 0 END) "
                + "<> al.ignoreReason", Long.class).getSingleResult();
    }

    public void commit() {
        EntityTransaction tx = em.getTransaction();
        if (tx.isActive()) tx.commit();
    }

    public void rollback() {
        EntityTransaction tx = em.getTransaction();
        if (tx.isActive()) tx.rollback();
    }

    public void close() {
        try {
            commit();
        } finally {
            em.close();
            emf.close();
        }
    }

    private void ensureTransaction() {
        EntityTransaction tx = em.getTransaction();
        if (!tx.isActive()) tx.begin();
    }

    private void loadNextBatch() {
        TypedQuery<ApacheLog> query = em.createQuery("SELECT a FROM ApacheLog a ORDER BY a.id", ApacheLog.class);
        query.setFirstResult(allRowsOffset);
        query.setMaxResults(BATCH_SIZE);
        allRowsBatch = query.getResultList();
        allRowsIndex = 0;
        allRowsOffset += allRowsBatch.size();
    }

    // Maps all fields from a RowStringStorage (string form) to a JPA entity.
    // truncate() guards against values that exceed the column lengths defined
    // in ApacheLog. blankToNull() converts Apache's "-" placeholder and empty
    // strings to SQL NULL so queries don't have to handle both forms.
    private void toApacheLog(RowStringStorage r, ApacheLog e) {
        e.setId(truncate(r.getId(), 64));
        e.setIp(truncate(blankToNull(r.getIp()), 32));
        e.setDate(parseDateTime(r.getDate()));
        e.setMethod(truncate(blankToNull(r.getMethod()), 10));
        e.setUrl(truncate(blankToNull(r.getUrl()), 500));
        e.setQueryString(truncate(blankToNull(r.getQueryString()), 500));
        e.setResponse(parseInteger(r.getResponse()));
        e.setSize(parseInteger(r.getSize()));
        e.setServer(truncate(blankToNull(r.getServer()), 200));
        e.setServer2(truncate(blankToNull(r.getServer2()), 300));
        e.setBrowser(truncate(blankToNull(r.getBrowser()), 500));
        applyFlags(r, e);
    }

    // Writes the four ignore boolean columns and the combined ignoreReason bitmask.
    // Kept separate from toApacheLog() so RebuildCommand can update flags only,
    // without touching the data fields.
    private void applyFlags(RowStringStorage r, ApacheLog e) {
        e.setIgnoreReason(r.getIgnoreReason());
        e.setIgnoreIp(r.ignoreIp());
        e.setIgnoreUrl(r.ignoreUrl());
        e.setIgnoreServer(r.ignoreServer());
        e.setIgnoreMethod(r.ignoreMethod());
        e.setIgnoreBot(r.ignoreBot());
    }

    private String truncate(String value, int maxLength) {
        return (value != null && value.length() > maxLength) ? value.substring(0, maxLength) : value;
    }

    // Apache uses "-" as a placeholder for missing fields; treat it the same as
    // null or blank so the database stores NULL rather than the literal string "-".
    private String blankToNull(String value) {
        return (value == null || value.isBlank() || value.equals("-")) ? null : value;
    }

    private Integer parseInteger(String value) {
        if (value == null || value.isBlank() || value.equals("-")) return null;
        return Integer.parseInt(value);
    }

    private LocalDateTime parseDateTime(String text) {
        if (text == null || text.isBlank() || text.equals("-")) return null;
        try {
            SimpleDateFormat dateFormat = new SimpleDateFormat(ToolsAndConstants.DATE_FORMAT_STRING);
            Date parsedDate = dateFormat.parse(text);
            return parsedDate.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
        } catch (Exception ex) {
            return null;
        }
    }
}
