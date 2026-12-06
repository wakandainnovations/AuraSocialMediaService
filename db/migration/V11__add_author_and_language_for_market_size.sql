-- V11__add_author_and_language_for_market_size.sql
-- Date: 2026-12-06
--
-- Market size per film industry (language): how many distinct people post about that language's
-- movies, and who they are.
--
-- 1) language on every collected post (x_posts, instagram_posts, reddit_posts, youtube_comments).
--    DatabaseService.save*(...) fills it at insert time from the movie's tracked_releases.language,
--    falling back to managed_entities.language, lower-cased ('tamil', 'telugu', ...). Stored on the
--    post so the count doesn't change if a movie is later edited or removed from tracked_releases.
--    Existing rows are backfilled the same way below.
--
-- 2) Stable author identity.
--    x_posts.author holds the display name ("sriram"), which is not unique, so the handle is now
--    stored too: author_username (the @handle, unique on X) and author_id (X's numeric user id).
--    Old rows get author_username from their permalink (https://x.com/<handle>/status/<id>).
--    youtube_comments.author is already the @handle; author_channel_id (UC...) is added for new rows.
--    instagram_posts.author (username) and reddit_posts.author (username) are already unique.
--
-- The per-language audience views built on these columns are in V12.
--
-- Idempotent (safe to re-run).

BEGIN;

ALTER TABLE x_posts          ADD COLUMN IF NOT EXISTS language          TEXT;
ALTER TABLE x_posts          ADD COLUMN IF NOT EXISTS author_id         TEXT;
ALTER TABLE x_posts          ADD COLUMN IF NOT EXISTS author_username   TEXT;
ALTER TABLE instagram_posts  ADD COLUMN IF NOT EXISTS language          TEXT;
ALTER TABLE reddit_posts     ADD COLUMN IF NOT EXISTS language          TEXT;
ALTER TABLE youtube_comments ADD COLUMN IF NOT EXISTS language          TEXT;
ALTER TABLE youtube_comments ADD COLUMN IF NOT EXISTS author_channel_id TEXT;

CREATE INDEX IF NOT EXISTS idx_x_posts_language          ON x_posts (language);
CREATE INDEX IF NOT EXISTS idx_instagram_posts_language  ON instagram_posts (language);
CREATE INDEX IF NOT EXISTS idx_reddit_posts_language     ON reddit_posts (language);
CREATE INDEX IF NOT EXISTS idx_youtube_comments_language ON youtube_comments (language);

-- Same lookup DatabaseService uses at insert time.
CREATE OR REPLACE FUNCTION entity_language(p_entity TEXT) RETURNS TEXT
LANGUAGE sql STABLE AS $$
    SELECT lower(COALESCE(
        (SELECT NULLIF(t.language, '') FROM tracked_releases t WHERE t.entity_name = p_entity),
        (SELECT NULLIF(m.language, '') FROM managed_entities m
          WHERE lower(m.name) = lower(p_entity) AND NULLIF(m.language, '') IS NOT NULL
          ORDER BY m.id DESC LIMIT 1)))
$$;

-- Backfill.
UPDATE x_posts          SET language = entity_language(entity) WHERE language IS NULL;
UPDATE instagram_posts  SET language = entity_language(entity) WHERE language IS NULL;
UPDATE reddit_posts     SET language = entity_language(entity) WHERE language IS NULL;
UPDATE youtube_comments SET language = entity_language(entity) WHERE language IS NULL;

UPDATE x_posts
   SET author_username = substring(permalink FROM '^https?://[^/]+/([^/]+)/status/')
 WHERE author_username IS NULL;

COMMIT;
