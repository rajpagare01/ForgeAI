-- V11: Scope code_links uniqueness by repository_id so identical external refs (e.g. PR-#12)
-- from two linked repositories can co-exist on the same task while remaining idempotent per repo.

ALTER TABLE code_links DROP CONSTRAINT IF EXISTS uq_code_links_task_type_ref;
ALTER TABLE code_links
    ADD CONSTRAINT uq_code_links_task_type_ref_repo
    UNIQUE (task_id, link_type, external_ref, repository_id);
