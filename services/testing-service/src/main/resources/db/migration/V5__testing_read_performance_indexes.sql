-- V5__testing_read_performance_indexes.sql
-- Optimize latest test result lookups per requirement test case and sorted test run queries per workspace/repository

CREATE INDEX IF NOT EXISTS idx_test_results_ws_case_created
    ON test_results (workspace_id, test_case_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_test_runs_ws_repo_started
    ON test_runs (workspace_id, repository_id, started_at DESC);
