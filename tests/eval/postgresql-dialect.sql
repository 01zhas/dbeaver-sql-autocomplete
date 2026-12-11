# PostgreSQL dialect workload (workstream F, #182). Each probe is the text before the caret of the statement above it.
# Statements are written for this project from facts in postgresql.org/docs; all pass EXPLAIN on PostgreSQL 16.16
# against the synthetic acceptance schema.
== upsert
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONFLICT (product_id) DO UPDATE SET product_name = excluded.product_name RETURNING product_id
?ONE_OF conflict INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONF
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update set product_name = excluded.product_name
?ONE_OF conflict INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on co
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update set product_name = excluded.product_name
?ONE_OF update INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do up
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONFLICT DO NOTHING
?ONE_OF nothing INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONFLICT DO NO
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do nothing
?ONE_OF nothing INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do noth
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update set product_name = excluded.product_name
?ONE_OF set INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update se
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update set product_name = excluded.product_name
?ONE_OF excluded INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') on conflict (product_id) do update set product_name = excl
# full: INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONFLICT (product_id) DO UPDATE SET product_name = excluded.product_name RETURNING product_id
?ONE_OF returning INSERT INTO sales.product (product_id, product_name) VALUES (1, 'x') ON CONFLICT (product_id) DO UPDATE SET product_name = excluded.product_name RETU
== filter
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT customer_id, count(*) FILTER (WHERE status = 'paid') AS paid FROM sales.orders GROUP BY customer_id
?ONE_OF filter|filter( SELECT customer_id, count(*) FIL
# full: select sum(total_amount) filter (where status = 'paid') from sales.orders
?ONE_OF filter|filter( select sum(total_amount) filt
# full: SELECT customer_id, array_agg(order_id) FILTER (WHERE total_amount > 0) FROM sales.orders GROUP BY customer_id
?ONE_OF filter|filter( SELECT customer_id, array_agg(order_id) FI
# full: SELECT customer_id, count(*) FILTER (WHERE status = 'paid') AS paid FROM sales.orders GROUP BY customer_id
?ONE_OF where SELECT customer_id, count(*) FILTER (WH
# full: select sum(total_amount) filter (where status = 'paid') from sales.orders
?ONE_OF where select sum(total_amount) filter (wh
== distinct
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT DISTINCT ON (customer_id) customer_id, order_id FROM sales.orders ORDER BY customer_id, order_date DESC
?ONE_OF on|on( SELECT DISTINCT O
# full: SELECT DISTINCT ON (customer_id) customer_id, order_id FROM sales.orders ORDER BY customer_id, order_date DESC
?ONE_OF customer_id SELECT DISTINCT ON (cust
# full: SELECT DISTINCT ON (customer_id) customer_id, order_id FROM sales.orders ORDER BY customer_id, order_date DESC
?ONE_OF customer_id SELECT DISTINCT ON (customer_id) customer_id, order_id FROM sales.orders ORDER BY cust
== recursive
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: WITH RECURSIVE nums(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM nums WHERE n < 10) SELECT n FROM nums
?ONE_OF recursive WITH RECUR
# full: with recursive chain as (select order_id, customer_id from sales.orders where order_id = 1 union all select o.order_id, o.customer_id from sales.orders o join chain c on o.order_id = c.order_id + 1) select order_id from chain
?ONE_OF recursive with re
# full: WITH RECURSIVE nums(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM nums WHERE n < 10) SELECT n FROM nums
?ONE_OF union WITH RECURSIVE nums(n) AS (SELECT 1 UNI
# full: WITH RECURSIVE nums(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM nums WHERE n < 10) SELECT n FROM nums
?ONE_OF all WITH RECURSIVE nums(n) AS (SELECT 1 UNION AL
# full: with recursive chain as (select order_id, customer_id from sales.orders where order_id = 1 union all select o.order_id, o.customer_id from sales.orders o join chain c on o.order_id = c.order_id + 1) select order_id from chain
?ONE_OF all with recursive chain as (select order_id, customer_id from sales.orders where order_id = 1 union al
== window
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT customer_id, row_number() OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF row_number( SELECT customer_id, row_n
# full: SELECT customer_id, rank() OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF rank( SELECT customer_id, ran
# full: SELECT customer_id, dense_rank() OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF dense_rank( SELECT customer_id, dense_r
# full: SELECT customer_id, ntile(4) OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF ntile( SELECT customer_id, ntil
# full: SELECT customer_id, lag(total_amount) OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF lag( SELECT customer_id, la
# full: SELECT customer_id, lead(total_amount) OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF lead( SELECT customer_id, lea
# full: SELECT customer_id, first_value(total_amount) OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF first_value( SELECT customer_id, first_v
# full: SELECT customer_id, last_value(total_amount) OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF last_value( SELECT customer_id, last_v
# full: SELECT customer_id, percent_rank() OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF percent_rank( SELECT customer_id, percent_r
# full: SELECT customer_id, cume_dist() OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF cume_dist( SELECT customer_id, cume_d
# full: SELECT customer_id, nth_value(total_amount, 2) OVER (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF nth_value( SELECT customer_id, nth_v
# full: SELECT row_number() OVER (ORDER BY order_date), order_id FROM sales.orders
?ONE_OF row_number( SELECT row_n
# full: SELECT order_id FROM sales.orders ORDER BY row_number() OVER (ORDER BY order_date)
?ONE_OF row_number( SELECT order_id FROM sales.orders ORDER BY row_n
== over
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT customer_id, row_number() over (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF over|over( SELECT customer_id, row_number() ov
# full: SELECT customer_id, ntile(4) over (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF over|over( SELECT customer_id, ntile(4) ov
# full: SELECT customer_id, first_value(total_amount) over (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF over|over( SELECT customer_id, first_value(total_amount) ov
# full: SELECT customer_id, count(*) over (PARTITION BY customer_id ORDER BY order_date) FROM sales.orders
?ONE_OF over|over( SELECT customer_id, count(*) ov
== frame
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) FROM sales.orders
?ONE_OF rows SELECT sum(total_amount) OVER (ORDER BY order_date RO
# full: SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) FROM sales.orders
?ONE_OF unbounded SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBO
# full: SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) FROM sales.orders
?ONE_OF preceding SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBOUNDED PRE
# full: SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW) FROM sales.orders
?ONE_OF current SELECT sum(total_amount) OVER (ORDER BY order_date ROWS BETWEEN UNBOUNDED PRECEDING AND CUR
# full: SELECT count(*) OVER w FROM sales.orders WINDOW w AS (PARTITION BY customer_id)
?ONE_OF window SELECT count(*) OVER w FROM sales.orders WIND
== lateral
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT c.customer_id, x.order_id FROM sales.customer c CROSS JOIN LATERAL (SELECT o.order_id FROM sales.orders o WHERE o.customer_id = c.customer_id LIMIT 3) x
?ONE_OF lateral SELECT c.customer_id, x.order_id FROM sales.customer c CROSS JOIN LAT
# full: select c.customer_id, x.order_id from sales.customer c left join lateral (select o.order_id from sales.orders o where o.customer_id = c.customer_id) x on true
?ONE_OF lateral select c.customer_id, x.order_id from sales.customer c left join late
# full: SELECT g.d FROM sales.customer c, generate_series(1, 3) AS g(d)
?ONE_OF generate_series( SELECT g.d FROM sales.customer c, generate_s
# full: SELECT d FROM generate_series(1, 3) AS d
?ONE_OF generate_series( SELECT d FROM generate_s
# full: SELECT e FROM public.sg_rows s CROSS JOIN LATERAL jsonb_array_elements(s.doc) AS e
?ONE_OF jsonb_array_elements( SELECT e FROM public.sg_rows s CROSS JOIN LATERAL jsonb_array_el
== func
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT customer_id, string_agg(status, ',') FROM sales.orders GROUP BY customer_id
?ONE_OF string_agg( SELECT customer_id, string_a
# full: SELECT customer_id, array_agg(order_id) FROM sales.orders GROUP BY customer_id
?ONE_OF array_agg( SELECT customer_id, array_ag
# full: SELECT customer_id, jsonb_agg(order_id) FROM sales.orders GROUP BY customer_id
?ONE_OF jsonb_agg( SELECT customer_id, jsonb_ag
# full: SELECT customer_id, bool_and(total_amount > 0) FROM sales.orders GROUP BY customer_id
?ONE_OF bool_and( SELECT customer_id, bool_an
# full: SELECT customer_id, percentile_cont(0.5) WITHIN GROUP (ORDER BY total_amount) FROM sales.orders GROUP BY customer_id
?ONE_OF percentile_cont( SELECT customer_id, percentile_c
# full: SELECT customer_id, max(order_date) FROM sales.orders GROUP BY customer_id
?ONE_OF max( SELECT customer_id, ma
# full: SELECT customer_id, jsonb_build_object('n', count(*)) FROM sales.orders GROUP BY customer_id
?ONE_OF jsonb_build_object( SELECT customer_id, jsonb_build_o
# full: SELECT date_trunc('month', order_date) FROM sales.orders
?ONE_OF date_trunc( SELECT date_tr
# full: SELECT order_id, to_char(order_date, 'YYYY') FROM sales.orders
?ONE_OF to_char( SELECT order_id, to_ch
# full: SELECT order_id FROM sales.orders WHERE coalesce(total_amount, 0) > 0
?ONE_OF coalesce( SELECT order_id FROM sales.orders WHERE coal
# full: SELECT label FROM public.sg_rows WHERE jsonb_typeof(doc) = 'object'
?ONE_OF jsonb_typeof( SELECT label FROM public.sg_rows WHERE jsonb_ty
== other
table sales.orders order_id customer_id order_date created_date shipped_date status total_amount
table sales.customer customer_id first_name last_name email country customer_segment created_date updated_at
table sales.product product_id product_name category list_price
table sales.order_line order_id line_no product_id quantity unit_price
table public.sg_rows amount dt flag doc label
# full: SELECT customer_id, percentile_cont(0.5) WITHIN GROUP (ORDER BY total_amount) FROM sales.orders GROUP BY customer_id
?ONE_OF within SELECT customer_id, percentile_cont(0.5) WITH
# full: SELECT customer_id FROM sales.customer WHERE email ILIKE '%x%'
?ONE_OF ilike SELECT customer_id FROM sales.customer WHERE email ILI
# full: SELECT order_id FROM sales.orders ORDER BY shipped_date DESC NULLS LAST
?ONE_OF nulls SELECT order_id FROM sales.orders ORDER BY shipped_date DESC NU
# full: select order_id from sales.orders order by shipped_date nulls first
?ONE_OF nulls select order_id from sales.orders order by shipped_date nu
# full: UPDATE sales.product SET list_price = 1 WHERE product_id = 1 RETURNING product_id
?ONE_OF returning UPDATE sales.product SET list_price = 1 WHERE product_id = 1 RETU
# full: delete from sales.product where product_id = 1 returning product_id
?ONE_OF returning delete from sales.product where product_id = 1 retu
# full: MERGE INTO sales.product t USING sales.product s ON t.product_id = s.product_id WHEN MATCHED THEN UPDATE SET list_price = s.list_price
?ONE_OF matched MERGE INTO sales.product t USING sales.product s ON t.product_id = s.product_id WHEN MAT
