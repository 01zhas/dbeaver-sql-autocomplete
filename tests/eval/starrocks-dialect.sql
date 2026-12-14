# StarRocks dialect workload (workstream F). Each probe is the text before the caret of the statement above it.
# Statements are written for this project from facts in docs.starrocks.io; all pass EXPLAIN on StarRocks 3.3.22.
== func
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT substr(channel_code, 1, 2) FROM shopq.order_item_ledger
?ONE_OF substr( SELECT su
# full: SELECT id, regexp_extract(channel_code, '([a-z]+)', 1) FROM shopq.order_item_ledger
?ONE_OF regexp_extract( SELECT id, regexp_e
# full: SELECT id, split_part(channel_code, '-', 1) FROM shopq.order_item_ledger
?ONE_OF split_part( SELECT id, split_p
# full: SELECT id FROM shopq.order_item_ledger WHERE coalesce(amount_net, 0) > 0
?ONE_OF coalesce( SELECT id FROM shopq.order_item_ledger WHERE coal
# full: SELECT id, ifnull(amount_net, 0) FROM shopq.order_item_ledger
?ONE_OF ifnull( SELECT id, ifn
# full: SELECT id, md5(channel_code) FROM shopq.order_item_ledger
?ONE_OF md5( SELECT id, md
== agg
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT channel_code, sum(amount_net) FROM shopq.order_item_ledger GROUP BY channel_code
?ONE_OF sum( SELECT channel_code, su
# full: SELECT channel_code, max_by(id, amount_net) FROM shopq.order_item_ledger GROUP BY channel_code
?ONE_OF max_by( SELECT channel_code, max_b
# full: SELECT channel_code, min_by(id, amount_net) FROM shopq.order_item_ledger GROUP BY channel_code
?ONE_OF min_by( SELECT channel_code, min_b
# full: SELECT customer_id, group_concat(channel_code) FROM shopq.order_item_ledger GROUP BY customer_id
?ONE_OF group_concat( SELECT customer_id, group_c
# full: SELECT channel_code, approx_count_distinct(customer_id) FROM shopq.order_item_ledger GROUP BY channel_code
?ONE_OF approx_count_distinct( SELECT channel_code, approx_co
# full: SELECT channel_code, percentile_approx(amount_net, 0.9) FROM shopq.order_item_ledger GROUP BY channel_code
?ONE_OF percentile_approx( SELECT channel_code, percentile_a
# full: SELECT customer_id, array_agg(channel_code) FROM shopq.order_item_ledger GROUP BY customer_id
?ONE_OF array_agg( SELECT customer_id, array_ag
# full: SELECT channel_code, bitmap_union_count(to_bitmap(customer_id)) FROM shopq.order_item_ledger GROUP BY channel_code
?ONE_OF bitmap_union_count( SELECT channel_code, bitmap_union_c
# full: SELECT multi_distinct_count(customer_id) FROM shopq.order_item_ledger
?ONE_OF multi_distinct_count( SELECT multi_dis
== window
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT id, row_number() OVER (PARTITION BY customer_id ORDER BY created_at) FROM shopq.order_item_ledger
?ONE_OF row_number( SELECT id, row_n
# full: SELECT id, dense_rank() OVER (ORDER BY amount_net) FROM shopq.order_item_ledger
?ONE_OF dense_rank( SELECT id, dense_r
# full: SELECT id, lag(amount_net) OVER (PARTITION BY customer_id ORDER BY created_at) FROM shopq.order_item_ledger
?ONE_OF lag( SELECT id, la
# full: SELECT id, lead(amount_net) OVER (PARTITION BY customer_id ORDER BY created_at) FROM shopq.order_item_ledger
?ONE_OF lead( SELECT id, lea
# full: SELECT id, first_value(amount_net) OVER (PARTITION BY customer_id ORDER BY created_at) FROM shopq.order_item_ledger
?ONE_OF first_value( SELECT id, first_v
# full: SELECT ntile(4) OVER (ORDER BY amount_net) FROM shopq.order_item_ledger
?ONE_OF ntile( SELECT nti
# full: SELECT row_number() over (ORDER BY id) FROM shopq.order_item_ledger
?ONE_OF over SELECT row_number() ov
# full: SELECT row_number() OVER (partition BY customer_id) FROM shopq.order_item_ledger
?ONE_OF partition SELECT row_number() OVER (par
# full: SELECT sum(amount_net) OVER (ORDER BY created_at rows BETWEEN 6 PRECEDING AND CURRENT ROW) FROM shopq.order_item_ledger
?ONE_OF rows SELECT sum(amount_net) OVER (ORDER BY created_at ro
# full: SELECT sum(amount_net) OVER (ORDER BY created_at ROWS BETWEEN 6 preceding AND CURRENT ROW) FROM shopq.order_item_ledger
?ONE_OF preceding SELECT sum(amount_net) OVER (ORDER BY created_at ROWS BETWEEN 6 prec
== json
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT parse_json('{"a":1}')
?ONE_OF parse_json( SELECT parse_j
# full: SELECT get_json_string(channel_code, '$.a') FROM shopq.order_item_ledger
?ONE_OF get_json_string( SELECT get_json_s
# full: SELECT id, get_json_int(channel_code, '$.a') FROM shopq.order_item_ledger
?ONE_OF get_json_int( SELECT id, get_json_i
# full: SELECT json_query(parse_json('{"a":1}'), '$.a')
?ONE_OF json_query( SELECT json_q
# full: SELECT id, json_object('k', channel_code) FROM shopq.order_item_ledger
?ONE_OF json_object( SELECT id, json_o
# full: SELECT t.id, j.`key` FROM shopq.order_item_ledger t, LATERAL json_each(parse_json(t.channel_code)) j
?ONE_OF json_each( SELECT t.id, j.`key` FROM shopq.order_item_ledger t, LATERAL json_e
== array
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT array_length([1,2])
?ONE_OF array_length( SELECT array_le
# full: SELECT id FROM shopq.order_item_ledger WHERE array_contains([1,2], id)
?ONE_OF array_contains( SELECT id FROM shopq.order_item_ledger WHERE array_co
# full: SELECT id, array_map(x -> x + 1, [1,2]) FROM shopq.order_item_ledger
?ONE_OF array_map( SELECT id, array_m
# full: SELECT array_sum([1,2])
?ONE_OF array_sum( SELECT array_s
# full: SELECT o.id, u.v FROM shopq.order_item_ledger o, unnest(split(o.channel_code, ',')) AS u(v)
?ONE_OF unnest( SELECT o.id, u.v FROM shopq.order_item_ledger o, un
# full: SELECT o.id, u.v FROM shopq.order_item_ledger o CROSS JOIN LATERAL unnest(split(o.channel_code, ',')) AS u(v)
?ONE_OF unnest( SELECT o.id, u.v FROM shopq.order_item_ledger o CROSS JOIN LATERAL un
# full: SELECT o.id, u.v FROM shopq.order_item_ledger o CROSS JOIN lateral unnest(split(o.channel_code, ',')) AS u(v)
?ONE_OF lateral SELECT o.id, u.v FROM shopq.order_item_ledger o CROSS JOIN lat
== date
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT date_trunc('month', created_at) FROM shopq.order_item_ledger
?ONE_OF date_trunc( SELECT date_t
# full: SELECT id FROM shopq.order_item_ledger WHERE created_at < date_add(now(), INTERVAL 1 DAY)
?ONE_OF date_add( SELECT id FROM shopq.order_item_ledger WHERE created_at < date_a
# full: SELECT id, date_format(created_at, '%Y-%m') FROM shopq.order_item_ledger
?ONE_OF date_format( SELECT id, date_f
# full: SELECT id, datediff(now(), created_at) FROM shopq.order_item_ledger
?ONE_OF datediff( SELECT id, dated
# full: SELECT str_to_date('2026-01-01', '%Y-%m-%d')
?ONE_OF str_to_date( SELECT str_to_d
# full: SELECT id, unix_timestamp(created_at) FROM shopq.order_item_ledger
?ONE_OF unix_timestamp( SELECT id, unix_t
# full: SELECT id, minutes_diff(now(), created_at) FROM shopq.order_item_ledger
?ONE_OF minutes_diff( SELECT id, minutes_d
# full: SELECT id, months_add(created_at, 1) FROM shopq.order_item_ledger
?ONE_OF months_add( SELECT id, months_a
# full: SELECT id FROM shopq.order_item_ledger WHERE created_at > now() - interval 7 DAY
?ONE_OF interval SELECT id FROM shopq.order_item_ledger WHERE created_at > now() - inte
== qualify
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT id FROM shopq.order_item_ledger QUALIFY row_number() OVER (PARTITION BY customer_id ORDER BY amount_net DESC) = 1
?ONE_OF qualify SELECT id FROM shopq.order_item_ledger QU
# full: SELECT id FROM shopq.order_item_ledger WHERE id > 0 qualify rank() OVER (ORDER BY id) <= 10
?ONE_OF qualify SELECT id FROM shopq.order_item_ledger WHERE id > 0 qu
# full: SELECT id FROM shopq.order_item_ledger QUALIFY row_number() OVER (ORDER BY id) = 1
?ONE_OF row_number( SELECT id FROM shopq.order_item_ledger QUALIFY row_n
# full: SELECT id FROM shopq.order_item_ledger ORDER BY amount_net DESC limit 10
?ONE_OF limit SELECT id FROM shopq.order_item_ledger ORDER BY amount_net DESC lim
== cte
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: with a AS (SELECT 1 AS x) SELECT x FROM a
?ONE_OF with wi
# full: WITH a AS (SELECT id FROM shopq.customer_dim) SELECT id FROM a order BY id
?ONE_OF order WITH a AS (SELECT id FROM shopq.customer_dim) SELECT id FROM a ord
# full: WITH a AS (SELECT id FROM shopq.customer_dim) select id FROM a
?ONE_OF select WITH a AS (SELECT id FROM shopq.customer_dim) sel
# full: WITH a AS (SELECT customer_id, sum(amount_net) AS s FROM shopq.order_item_ledger GROUP BY 1) SELECT * FROM a
?ONE_OF sum( WITH a AS (SELECT customer_id, su
== join
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT o.id FROM shopq.order_item_ledger o join shopq.customer_dim c ON o.customer_id = c.id
?ONE_OF join SELECT o.id FROM shopq.order_item_ledger o jo
# full: SELECT o.id FROM shopq.order_item_ledger o left anti JOIN shopq.customer_dim c ON o.customer_id = c.id
?ONE_OF left SELECT o.id FROM shopq.order_item_ledger o le
# full: SELECT o.id FROM shopq.order_item_ledger o LEFT anti JOIN shopq.customer_dim c ON o.customer_id = c.id
?ONE_OF anti SELECT o.id FROM shopq.order_item_ledger o LEFT an
# full: SELECT o.id FROM shopq.order_item_ledger o LEFT semi JOIN shopq.customer_dim c ON o.customer_id = c.id
?ONE_OF semi SELECT o.id FROM shopq.order_item_ledger o LEFT se
# full: SELECT o.id FROM shopq.order_item_ledger o full OUTER JOIN shopq.customer_dim c ON o.customer_id = c.id
?ONE_OF full SELECT o.id FROM shopq.order_item_ledger o fu
== partition
table shopq.order_item_ledger id customer_id amount_net created_at channel_code
table shopq.customer_dim id full_name region_code signup_date
# full: SELECT id FROM shopq.order_item_ledger partition (order_item_ledger)
?ONE_OF partition SELECT id FROM shopq.order_item_ledger parti
# full: SELECT channel_code, sum(amount_net) FROM shopq.order_item_ledger GROUP BY grouping SETS ((channel_code), ())
?ONE_OF grouping SELECT channel_code, sum(amount_net) FROM shopq.order_item_ledger GROUP BY group
# full: SELECT channel_code, sum(amount_net) FROM shopq.order_item_ledger GROUP BY rollup (channel_code)
?ONE_OF rollup SELECT channel_code, sum(amount_net) FROM shopq.order_item_ledger GROUP BY roll
