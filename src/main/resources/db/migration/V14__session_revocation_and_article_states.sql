-- Version zero keeps pre-migration sessions valid until the next password change.
ALTER TABLE sys_user ADD COLUMN session_version BIGINT NOT NULL DEFAULT 0
    CHECK (session_version >= 0);

-- Unknown legacy states are kept as drafts so they cannot become published accidentally.
UPDATE content_article SET status = 'draft' WHERE status NOT IN ('draft', 'published');
ALTER TABLE content_article ADD CONSTRAINT ck_content_article_status
    CHECK (status IN ('draft', 'published'));
