-- K-19 follow-up (2026-11-29): drop request-log indexes no query can use. The request-logs
-- path filter is a case-insensitive CONTAINS (lower(path) LIKE '%x%') — a plain B-tree on
-- path never serves it; status has a handful of distinct values, so the planner prefers a
-- scan. Both only cost index maintenance on every request-log INSERT. Kept: trace_id and
-- user_id (exact lookups), created_at (default sort, date range, RequestLogPurgeJob).
DROP INDEX IF EXISTS idx_request_logs_path;
DROP INDEX IF EXISTS idx_request_logs_status;
