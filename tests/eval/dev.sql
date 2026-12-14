# Dev split: same author as train.sql, so it checks overfitting to particular groups, not independence.
== school_grades
table edu.results pupil_ref subject score term_label sat_on
SELECT r.subject, avg(r.score) AS mean_score
FROM edu.results r
WHERE r.term_label = 'spring'
GROUP BY r.subject
ORDER BY mean_score DESC
;
SELECT r.pupil_ref, r.subject, r.score,
  rank() OVER (PARTITION BY r.subject ORDER BY r.score DESC) AS position_in_subject
FROM edu.results r
WHERE r.term_label = 'spring'
;
?ABSTAIN SELECT r.score AS
== hotel_occupancy
table stay.bookings booking_code room_type check_in check_out nightly_rate source_channel
SELECT b.room_type, sum(datediff(b.check_out, b.check_in)) AS room_nights
FROM stay.bookings b
GROUP BY b.room_type
;
SELECT b.source_channel, avg(b.nightly_rate) AS adr
FROM stay.bookings b
WHERE b.check_in >= '2026-05-01'
GROUP BY b.source_channel
ORDER BY adr DESC
;
== warehouse_stock
table wms.stock sku_code bin_label on_hand reserved updated_at
table wms.products sku_code product_name category reorder_point
fk stock.sku_code=products.sku_code
SELECT p.category, sum(k.on_hand - k.reserved) AS available
FROM wms.stock k
JOIN wms.products p ON k.sku_code = p.sku_code
GROUP BY p.category
;
SELECT p.product_name, k.bin_label, k.on_hand
FROM wms.stock k
JOIN wms.products p ON k.sku_code = p.sku_code
WHERE k.on_hand < p.reorder_point
ORDER BY k.on_hand
;
== telecom_usage
table tel.calls msisdn_hash cell_tower duration_sec started_at dropped
SELECT c.cell_tower, sum(c.dropped) / count(*) AS drop_ratio
FROM tel.calls c
GROUP BY c.cell_tower
HAVING count(*) > 50
ORDER BY drop_ratio DESC
;
SELECT date(c.started_at) AS call_day, sum(c.duration_sec) AS seconds
FROM tel.calls c
WHERE c.dropped = 0
GROUP BY call_day
;
?ABSTAIN SELECT c.cell_tower FROM tel.calls c WHERE c.qqz
== insurance_claims
table ins.claims claim_no policy_no peril claimed_amount paid_amount filed_on status_code
SELECT cl.peril, sum(cl.paid_amount) / sum(cl.claimed_amount) AS payout_ratio
FROM ins.claims cl
WHERE cl.status_code = 'closed'
GROUP BY cl.peril
;
SELECT cl.policy_no, count(*) AS claim_count, sum(cl.paid_amount) AS paid
FROM ins.claims cl
GROUP BY cl.policy_no
HAVING count(*) > 1
ORDER BY paid DESC
;
== farm_yield
table agri.harvests field_code crop_name harvested_on tonnes hectares
SELECT h.crop_name, sum(h.tonnes) / sum(h.hectares) AS yield_per_ha
FROM agri.harvests h
GROUP BY h.crop_name
;
SELECT h.field_code, h.harvested_on, h.tonnes
FROM agri.harvests h
WHERE h.crop_name = 'barley'
ORDER BY h.harvested_on DESC
;
?ONE_OF field_code|crop_name|harvested_on|tonnes|hectares SELECT * FROM agri.harvests h WHERE h.
== nonprofit_gifts
table give.donations donor_ref appeal_code gift_value given_at recurring
WITH per_donor AS (
  SELECT g.donor_ref, sum(g.gift_value) AS lifetime
  FROM give.donations g
  GROUP BY g.donor_ref
)
SELECT per_donor.donor_ref, per_donor.lifetime
FROM per_donor
WHERE per_donor.lifetime > 1000
ORDER BY per_donor.lifetime DESC
;
SELECT g.appeal_code, count(*) AS gifts
FROM give.donations g
WHERE g.recurring = 1
GROUP BY g.appeal_code
;
== transit_ridership
table metro.taps card_hash station_code tapped_at fare_paid direction_flag
SELECT t.station_code, count(*) AS entries
FROM metro.taps t
WHERE t.direction_flag = 'in'
GROUP BY t.station_code
ORDER BY entries DESC
LIMIT 10
;
SELECT hour(t.tapped_at) AS tap_hour, sum(t.fare_paid) AS fares
FROM metro.taps t
GROUP BY tap_hour
;
== streaming_watch
table media.views profile_key title_code watched_seconds viewed_at country_iso
table media.titles title_code title_name runtime_seconds
fk views.title_code=titles.title_code
SELECT m.title_name, avg(v.watched_seconds / m.runtime_seconds) AS completion
FROM media.views v
JOIN media.titles m ON v.title_code = m.title_code
GROUP BY m.title_name
ORDER BY completion DESC
;
SELECT v.country_iso, count(DISTINCT v.profile_key) AS profiles
FROM media.views v
WHERE v.viewed_at >= '2026-06-01'
GROUP BY v.country_iso
;
== crm_pipeline
table crm.deals deal_key owner_alias stage_name deal_value expected_close
SELECT d.stage_name, count(*) AS deals, sum(d.deal_value) AS pipeline_value
FROM crm.deals d
GROUP BY d.stage_name
;
SELECT d.owner_alias, sum(d.deal_value) AS open_value
FROM crm.deals d
WHERE d.stage_name <> 'lost' AND d.expected_close < '2026-09-30'
GROUP BY d.owner_alias
ORDER BY open_value DESC
;
?ABSTAIN SELECT d.deal_key FROM crm.deals d WHERE d.stage_name = '
