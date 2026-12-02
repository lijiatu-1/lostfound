-- A student ID may be bound to only one current WeChat account. MySQL permits
-- multiple NULLs, so rejected applicants can clear their identity and retry.
-- Existing duplicates deliberately fail migration for manual review; do not
-- silently merge or delete personal records.
ALTER TABLE users ADD CONSTRAINT uk_users_student_id UNIQUE (student_id);
