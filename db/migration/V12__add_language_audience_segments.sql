-- V12__add_language_audience_segments.sql
-- Date: 2026-12-07
--
-- Market size per film industry (language): the unique users posting about each language's
-- movies, and how many of them are super spreaders, viral seeds and brand evangelists.
-- Needs V11 (language / author_username on the post tables).
--
-- audience_posts       - every RELEVANT collected post with its language, user and engagement.
--                        Relevant = scored by the sentiment pipeline as about the movie:
--                        sentiment_score > 0 (0 marks an excluded post), not 'invalid', and not
--                        classified irrelevant / bot_spam. Posts still waiting to be scored are left
--                        out until they are scored.
--                        engagement per post: X likes + replies + reposts; Instagram likes +
--                        comments + reshares; Reddit upvotes + comments; YouTube comment likes +
--                        replies (only saved from 2026-12-07; older YouTube comments count as 0).
-- language_audience    - one row per (language, platform, user): the list of unique users, their
--                        stats and segment flags. A user is their handle on that platform; the same
--                        person on two platforms is two rows (accounts can't be linked).
--                        platform_user_id: X user id / Instagram owner id / YouTube channel id
--                        (Reddit: none; the username is permanent). X and YouTube ids are only
--                        saved from this change on, so older-only users have NULL there.
--                        profile_url: link to the user's profile on that platform.
-- language_key_users   - only the super spreaders, viral seeds and brand evangelists, with their
--                        segments, ids and profile links.
-- language_market_size - per language: unique users per platform and in total, and segment counts.
--
-- A post saved under two movies of the same language (id = <post>_<movie>) counts once for posts
-- and engagement, and once per movie for `movies`.
--
-- Segments (flags can overlap). Percentiles are within the same language AND platform, because
-- engagement scales differ: an Instagram like count isn't comparable to an X like count. Official
-- studio and official celebrity accounts are the brand side, not the audience, so they get no flag.
--   super_spreader   - repeatedly reaches many people: 3+ relevant posts and total engagement in the
--                      top 5% of that language/platform's users.
--   viral_seed       - posted something that took off: at least one post in the top 1% of that
--                      language/platform's posts by engagement.
--   brand_evangelist - a loyal, positive fan of the industry: 3+ relevant posts about 2+ of the
--                      language's movies, average sentiment score 76+ (the POSITIVE band), at least
--                      half of them organic (organic_opinion / fan_amplified_promo), and not a
--                      media/press account.
--
-- Idempotent (safe to re-run).

BEGIN;

DROP VIEW IF EXISTS language_market_size, language_key_users, language_audience, audience_posts CASCADE;

CREATE VIEW audience_posts AS
WITH raw AS (
    SELECT language, 'x' AS platform, lower(author_username) AS user_key,
           author_username AS handle, author AS display_name, author_id,
           left(id, length(id) - length(entity) - 1) AS native_id, entity, created_at AS posted_at,
           COALESCE(likes_count, 0) + COALESCE(comment_count, 0) + COALESCE(shares_count, 0) AS engagement,
           COALESCE(views_count, 0)::bigint AS views,
           sentiment_score, sentiment_category, author_type, content_intent, is_promotional, text, permalink
      FROM x_posts
    UNION ALL
    SELECT language, 'instagram', lower(author), author, author_full_name, author_id,
           left(id, length(id) - length(entity) - 1), entity, "timestamp",
           COALESCE(like_count, 0) + COALESCE(comments_count, 0) + COALESCE(reshare_count, 0),
           COALESCE(views, 0)::bigint,
           sentiment_score, sentiment_category, author_type, content_intent, is_promotional, text, permalink
      FROM instagram_posts
    UNION ALL
    SELECT language, 'reddit', lower(author), author, author, NULL::text,
           left(id, length(id) - length(entity) - 1), entity, created_at,
           GREATEST(COALESCE(score, 0), 0) + COALESCE(num_comments, 0), 0::bigint,
           sentiment_score, sentiment_category, author_type, content_intent, is_promotional,
           concat_ws(' ', title, text), permalink
      FROM reddit_posts
     WHERE author NOT IN ('[deleted]', 'AutoModerator')
    UNION ALL
    SELECT language, 'youtube', lower(author), author, author, author_channel_id,
           left(id, length(id) - length(entity) - 1), entity, (published_at AT TIME ZONE 'UTC'),
           COALESCE(likes_count, 0) + COALESCE(reply_count, 0), 0::bigint,
           sentiment_score, sentiment_category, author_type, content_intent, is_promotional, text, permalink
      FROM youtube_comments
)
SELECT *
  FROM raw
 WHERE language IS NOT NULL
   AND user_key IS NOT NULL AND user_key NOT IN ('', 'unknown_user')
   AND sentiment_score > 0
   AND COALESCE(sentiment_category, '') <> 'invalid'
   AND COALESCE(content_intent, '') <> 'irrelevant'
   AND COALESCE(author_type, '') NOT IN ('irrelevant', 'bot_spam');

CREATE VIEW language_audience AS
WITH posts AS (   -- one row per physical post per language
    SELECT DISTINCT ON (language, platform, native_id) *
      FROM audience_posts
     ORDER BY language, platform, native_id, posted_at
),
ranked_posts AS (
    SELECT p.*, percent_rank() OVER (PARTITION BY language, platform ORDER BY engagement) AS engagement_pct
      FROM posts p
),
users AS (
    SELECT language, platform, user_key,
           max(handle)                                          AS handle,
           max(display_name)                                    AS display_name,
           max(author_id)                                       AS platform_user_id,
           mode() WITHIN GROUP (ORDER BY author_type)           AS author_type,
           count(*)                                             AS posts,
           sum(engagement)                                      AS total_engagement,
           max(engagement)                                      AS best_post_engagement,
           max(engagement_pct) FILTER (WHERE engagement > 0)    AS best_post_pct,
           sum(views)                                           AS total_views,
           round(avg(sentiment_score), 1)                       AS avg_sentiment,
           count(*) FILTER (WHERE content_intent IN ('organic_opinion', 'fan_amplified_promo')) AS organic_posts,
           min(posted_at)                                       AS first_post_at,   -- UTC
           max(posted_at)                                       AS last_post_at     -- UTC
      FROM ranked_posts
     GROUP BY language, platform, user_key
),
movies AS (
    SELECT language, platform, user_key, count(DISTINCT entity) AS movies
      FROM audience_posts
     GROUP BY language, platform, user_key
),
scored AS (
    SELECT u.*, m.movies,
           percent_rank() OVER (PARTITION BY u.language, u.platform ORDER BY u.total_engagement) AS engagement_pct,
           COALESCE(u.author_type, '') IN ('official_studio', 'official_celebrity_influencer') AS is_official
      FROM users u JOIN movies m USING (language, platform, user_key)
)
SELECT language, platform, user_key, handle, display_name, platform_user_id,
       CASE platform
           WHEN 'x'         THEN 'https://x.com/' || handle
           WHEN 'instagram' THEN 'https://www.instagram.com/' || handle || '/'
           WHEN 'reddit'    THEN 'https://www.reddit.com/user/' || handle
           WHEN 'youtube'   THEN CASE
               WHEN platform_user_id IS NOT NULL THEN 'https://www.youtube.com/channel/' || platform_user_id
               WHEN handle LIKE '@%'             THEN 'https://www.youtube.com/' || handle
           END
       END AS profile_url,
       author_type,
       posts, movies, total_engagement, best_post_engagement, total_views, avg_sentiment, organic_posts,
       first_post_at, last_post_at,
       round(engagement_pct::numeric, 4) AS engagement_pct,
       round(best_post_pct::numeric, 4)  AS best_post_pct,
       (NOT is_official AND posts >= 3 AND total_engagement > 0 AND engagement_pct >= 0.95) AS super_spreader,
       (NOT is_official AND COALESCE(best_post_pct, 0) >= 0.99)                           AS viral_seed,
       (NOT is_official AND COALESCE(author_type, '') <> 'media_press'
            AND posts >= 3 AND movies >= 2 AND avg_sentiment >= 76
            AND organic_posts * 2 >= posts)                                               AS brand_evangelist
  FROM scored;

-- The super spreaders, viral seeds and brand evangelists of each language, with their profile
-- links: language_audience narrowed to users with at least one segment.
CREATE VIEW language_key_users AS
SELECT language, platform, handle, platform_user_id, profile_url, display_name, author_type,
       array_remove(ARRAY[
           CASE WHEN super_spreader   THEN 'super_spreader'   END,
           CASE WHEN viral_seed       THEN 'viral_seed'       END,
           CASE WHEN brand_evangelist THEN 'brand_evangelist' END], NULL) AS segments,
       super_spreader, viral_seed, brand_evangelist,
       posts, movies, total_engagement, best_post_engagement, avg_sentiment, first_post_at, last_post_at
  FROM language_audience
 WHERE super_spreader OR viral_seed OR brand_evangelist;

CREATE VIEW language_market_size AS
SELECT language,
       count(*)                                       AS unique_users,  -- summed across platforms
       count(*) FILTER (WHERE platform = 'x')         AS x_users,
       count(*) FILTER (WHERE platform = 'instagram') AS instagram_users,
       count(*) FILTER (WHERE platform = 'reddit')    AS reddit_users,
       count(*) FILTER (WHERE platform = 'youtube')   AS youtube_users,
       count(*) FILTER (WHERE super_spreader)         AS super_spreaders,
       count(*) FILTER (WHERE viral_seed)             AS viral_seeds,
       count(*) FILTER (WHERE brand_evangelist)       AS brand_evangelists,
       sum(posts)                                     AS posts,
       count(*) FILTER (WHERE movies > 1)             AS repeat_users   -- posted about 2+ movies
  FROM language_audience
 GROUP BY language;

COMMIT;
