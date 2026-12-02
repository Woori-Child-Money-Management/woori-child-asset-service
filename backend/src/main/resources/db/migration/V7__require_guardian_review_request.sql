-- Retire unfinished automatic reviews when upgrading an existing local database.
UPDATE plan_change_approval_rounds a
JOIN plan_review_options o ON o.id = a.option_id
JOIN review_preparations p ON p.review_id = o.review_id
JOIN review_events e ON e.id = p.event_id
SET a.status = 'INVALID', a.open_event_key = NULL, a.closed_at = UTC_TIMESTAMP(6)
WHERE e.status = 'OPEN' AND a.open_event_key IS NOT NULL;

UPDATE plan_review_options o
JOIN review_preparations p ON p.review_id = o.review_id
JOIN review_events e ON e.id = p.event_id
SET o.active = FALSE WHERE e.status = 'OPEN';

UPDATE plan_reviews r
JOIN review_preparations p ON p.review_id = r.id
JOIN review_events e ON e.id = p.event_id
SET r.status = 'CANCELLED', r.worker_token = NULL, r.lease_until = NULL
WHERE e.status = 'OPEN';

UPDATE review_preparations SET status = 'SUPERSEDED' WHERE status IN ('QUEUED', 'STARTED');
