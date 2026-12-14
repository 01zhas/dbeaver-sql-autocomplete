# Synthetic corpus written by the author of this harness; NOT an independent holdout. One group = one schema and query
# family. Statements run in order; only earlier ones are in history. Lines: table, fk, SQL ended by ";", ?probes.
== retail_revenue
table retail.sales sale_id store_id sold_on net_amount discount channel
table retail.stores store_id city region opened_on
fk sales.store_id=stores.store_id
SELECT s.store_id, sum(s.net_amount) AS revenue
FROM retail.sales s
WHERE s.channel = 'web'
GROUP BY s.store_id
ORDER BY revenue DESC
;
SELECT st.region, sum(s.net_amount) AS revenue
FROM retail.sales s
JOIN retail.stores st ON s.store_id = st.store_id
WHERE s.sold_on >= '2026-01-01'
GROUP BY st.region
;
?ABSTAIN SELECT sum(s.net_amount) AS
?ONE_OF store_id|city|region|opened_on SELECT * FROM retail.stores st WHERE st.
== web_funnel
table web.events visitor_id event_name page_path occurred_at device
SELECT e.device, count(DISTINCT e.visitor_id) AS visitors
FROM web.events e
WHERE e.event_name = 'checkout'
GROUP BY e.device
;
SELECT e.page_path, count(*) AS hits
FROM web.events e
WHERE e.occurred_at >= '2026-03-01' AND e.device = 'mobile'
GROUP BY e.page_path
HAVING count(*) > 100
ORDER BY hits DESC
LIMIT 20
;
?ABSTAIN SELECT e.device FROM web.events e WHERE e.zzq
== hr_headcount
table hr.employees emp_id dept_id hired_on salary grade manager_id
table hr.departments dept_id dept_name cost_center
fk employees.dept_id=departments.dept_id
SELECT d.dept_name, count(*) AS headcount, avg(e.salary) AS avg_salary
FROM hr.employees e
JOIN hr.departments d ON e.dept_id = d.dept_id
GROUP BY d.dept_name
ORDER BY headcount DESC
;
SELECT d.cost_center, max(e.salary) AS top_salary
FROM hr.employees e
JOIN hr.departments d ON e.dept_id = d.dept_id
WHERE e.hired_on < '2025-01-01'
GROUP BY d.cost_center
;
?ABSTAIN SELECT e.grade AS
== iot_sensors
table iot.readings device_uid metric reading_value read_at quality
SELECT r.device_uid, avg(r.reading_value) AS mean_value, max(r.reading_value) AS peak
FROM iot.readings r
WHERE r.metric = 'temperature' AND r.quality > 0
GROUP BY r.device_uid
;
SELECT r.device_uid, r.read_at, r.reading_value,
  lag(r.reading_value) OVER (PARTITION BY r.device_uid ORDER BY r.read_at) AS previous_value
FROM iot.readings r
WHERE r.metric = 'temperature'
;
?ONE_OF device_uid|metric|reading_value|read_at|quality SELECT * FROM iot.readings r WHERE r.
== billing_aging
table billing.invoices invoice_no account_ref issued_on due_on balance_due state
SELECT i.account_ref,
  sum(CASE WHEN i.due_on < current_date THEN i.balance_due ELSE 0 END) AS overdue
FROM billing.invoices i
WHERE i.state <> 'void'
GROUP BY i.account_ref
ORDER BY overdue DESC
;
SELECT i.invoice_no, i.balance_due
FROM billing.invoices i
WHERE i.state <> 'void' AND i.balance_due > 0
ORDER BY i.due_on
;
?ABSTAIN SELECT i.invoice_no FROM billing.invoices i WHERE i.balance_due >
== lms_progress
table lms.enrollments learner_id course_code progress_pct enrolled_at completed_at
table lms.courses course_code title difficulty
fk enrollments.course_code=courses.course_code
WITH done AS (
  SELECT en.course_code, count(*) AS completions
  FROM lms.enrollments en
  WHERE en.completed_at IS NOT NULL
  GROUP BY en.course_code
)
SELECT c.title, done.completions
FROM done
JOIN lms.courses c ON done.course_code = c.course_code
ORDER BY done.completions DESC
;
SELECT c.difficulty, avg(en.progress_pct) AS avg_progress
FROM lms.enrollments en
JOIN lms.courses c ON en.course_code = c.course_code
GROUP BY c.difficulty
;
== logistics_delay
table logi.shipments tracking_no carrier shipped_at delivered_at weight_kg dest_country
SELECT sh.carrier, count(*) AS parcels, avg(datediff(sh.delivered_at, sh.shipped_at)) AS transit_days
FROM logi.shipments sh
WHERE sh.delivered_at IS NOT NULL
GROUP BY sh.carrier
ORDER BY transit_days
;
SELECT sh.dest_country, sum(sh.weight_kg) AS total_weight
FROM logi.shipments sh
WHERE sh.carrier = 'north'
GROUP BY sh.dest_country
;
?ONE_OF carrier|shipped_at|delivered_at|weight_kg|dest_country|tracking_no SELECT * FROM logi.shipments sh ORDER BY sh.
== saas_mrr
table saas.subscriptions workspace_id plan_tier monthly_fee started_on cancelled_on seats
SELECT s.plan_tier, sum(s.monthly_fee) AS mrr, sum(s.seats) AS seats
FROM saas.subscriptions s
WHERE s.cancelled_on IS NULL
GROUP BY s.plan_tier
;
SELECT date_trunc('month', s.cancelled_on) AS churn_month, count(*) AS churned
FROM saas.subscriptions s
WHERE s.cancelled_on IS NOT NULL
GROUP BY churn_month
ORDER BY churn_month
;
== clinic_visits
table clinic.visits visit_key patient_key specialty visit_date duration_min no_show
SELECT v.specialty, avg(v.duration_min) AS avg_minutes,
  sum(CASE WHEN v.no_show = 1 THEN 1 ELSE 0 END) AS missed
FROM clinic.visits v
WHERE v.visit_date BETWEEN '2026-01-01' AND '2026-06-30'
GROUP BY v.specialty
;
SELECT v.patient_key, count(*) AS visit_count
FROM clinic.visits v
GROUP BY v.patient_key
HAVING count(*) >= 3
ORDER BY visit_count DESC
;
?ABSTAIN SELECT v.specialty FROM clinic.visits v WHERE v.specialty = '
== bank_ledger
table bank.postings posting_id ledger_account amount_minor currency posted_at direction
SELECT p.ledger_account, p.currency,
  sum(CASE WHEN p.direction = 'debit' THEN p.amount_minor ELSE -p.amount_minor END) AS net_minor
FROM bank.postings p
GROUP BY p.ledger_account, p.currency
;
SELECT p.ledger_account, p.posted_at,
  sum(p.amount_minor) OVER (PARTITION BY p.ledger_account ORDER BY p.posted_at) AS running_total
FROM bank.postings p
WHERE p.currency = 'EUR'
;
== game_sessions
table game.play_sessions player_tag started_at ended_at level_reached platform coins_spent
SELECT g.platform, count(*) AS sessions, avg(g.level_reached) AS avg_level
FROM game.play_sessions g
GROUP BY g.platform
ORDER BY sessions DESC
;
SELECT g.player_tag, sum(g.coins_spent) AS spent
FROM game.play_sessions g
WHERE g.platform = 'switch'
GROUP BY g.player_tag
ORDER BY spent DESC
LIMIT 50
;
== energy_meters
table grid.meter_intervals meter_code interval_start kwh tariff_band
SELECT m.tariff_band, sum(m.kwh) AS consumption
FROM grid.meter_intervals m
WHERE m.interval_start >= '2026-02-01'
GROUP BY m.tariff_band
;
SELECT m.meter_code, max(m.kwh) AS peak_kwh
FROM grid.meter_intervals m
WHERE m.tariff_band = 'peak'
GROUP BY m.meter_code
HAVING max(m.kwh) > 12
;
== support_sla
table support.tickets ticket_ref priority opened_at first_reply_at closed_at team_name
SELECT t.team_name, t.priority, count(*) AS open_tickets
FROM support.tickets t
WHERE t.closed_at IS NULL
GROUP BY t.team_name, t.priority
ORDER BY open_tickets DESC
;
SELECT t.team_name, avg(timestampdiff(MINUTE, t.opened_at, t.first_reply_at)) AS reply_minutes
FROM support.tickets t
WHERE t.priority = 'high'
GROUP BY t.team_name
;
?ABSTAIN SELECT t.team_name FROM support.tickets t WHERE t.nothing
== ads_spend
table ads.impressions campaign_slug creative_id shown_at clicked cost_micros
table ads.campaigns campaign_slug advertiser objective
fk impressions.campaign_slug=campaigns.campaign_slug
SELECT i.campaign_slug, sum(i.cost_micros) AS spend, sum(i.clicked) AS clicks
FROM ads.impressions i
GROUP BY i.campaign_slug
;
SELECT c.advertiser, sum(i.clicked) / count(*) AS ctr
FROM ads.impressions i
JOIN ads.campaigns c ON i.campaign_slug = c.campaign_slug
WHERE c.objective = 'traffic'
GROUP BY c.advertiser
;
== factory_quality
table mfg.inspections lot_code line_no inspected_at defects units_checked inspector
SELECT n.line_no, sum(n.defects) * 100.0 / sum(n.units_checked) AS defect_rate
FROM mfg.inspections n
GROUP BY n.line_no
ORDER BY defect_rate DESC
;
SELECT n.lot_code, n.defects
FROM mfg.inspections n
WHERE n.line_no = 4 AND n.defects > 0
ORDER BY n.inspected_at DESC
;
== library_loans
table lib.loans loan_id isbn member_no borrowed_on returned_on
table lib.books isbn book_title author_name genre
fk loans.isbn=books.isbn
SELECT b.genre, count(*) AS loan_count
FROM lib.loans l
JOIN lib.books b ON l.isbn = b.isbn
GROUP BY b.genre
ORDER BY loan_count DESC
;
SELECT l.member_no, b.book_title
FROM lib.loans l
JOIN lib.books b ON l.isbn = b.isbn
WHERE l.returned_on IS NULL
;
== flight_ops
table air.legs flight_no origin_code dest_code sched_dep actual_dep tail_number
WITH delays AS (
  SELECT f.origin_code, timestampdiff(MINUTE, f.sched_dep, f.actual_dep) AS delay_min
  FROM air.legs f
)
SELECT delays.origin_code, avg(delays.delay_min) AS avg_delay
FROM delays
WHERE delays.delay_min > 0
GROUP BY delays.origin_code
;
SELECT f.tail_number, count(*) AS legs_flown
FROM air.legs f
GROUP BY f.tail_number
ORDER BY legs_flown DESC
;
== food_orders
table eats.deliveries order_uuid kitchen_name placed_at prep_seconds tip_value rating
SELECT d.kitchen_name, avg(d.prep_seconds) AS avg_prep, avg(d.rating) AS avg_rating
FROM eats.deliveries d
WHERE d.rating IS NOT NULL
GROUP BY d.kitchen_name
HAVING avg(d.rating) < 4
;
SELECT hour(d.placed_at) AS placed_hour, sum(d.tip_value) AS tips
FROM eats.deliveries d
GROUP BY placed_hour
ORDER BY placed_hour
;
== realestate
table estate.listings listing_id district asking_price floor_area listed_on sold_on bedrooms
SELECT l.district, avg(l.asking_price / l.floor_area) AS price_per_area
FROM estate.listings l
WHERE l.sold_on IS NULL
GROUP BY l.district
ORDER BY price_per_area DESC
;
SELECT l.bedrooms, count(*) AS sold_count
FROM estate.listings l
WHERE l.sold_on >= '2026-01-01'
GROUP BY l.bedrooms
;
?ONE_OF district|asking_price|floor_area|listed_on|sold_on|bedrooms|listing_id SELECT * FROM estate.listings l WHERE l.
== fleet_fuel
table fleet.refuels vehicle_plate driver_code litres odometer_km fueled_at station
SELECT r.vehicle_plate, max(r.odometer_km) - min(r.odometer_km) AS distance, sum(r.litres) AS fuel
FROM fleet.refuels r
GROUP BY r.vehicle_plate
;
SELECT r.station, sum(r.litres) AS volume
FROM fleet.refuels r
WHERE r.fueled_at >= '2026-04-01'
GROUP BY r.station
ORDER BY volume DESC
;
