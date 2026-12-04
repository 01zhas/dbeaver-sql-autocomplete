-- Synthetic multi-schema PostgreSQL database for the manual acceptance session (qa/3.0/MANUAL-ACCEPTANCE-3.2.0.md).
-- All rows are invented. Loaded by qa/acceptance/setup-acceptance.sh into a disposable local server; reload with
-- "setup-acceptance.sh reset-fixtures". Covers: seven schemas, tables and views, the same table name in several schemas,
-- long and fragment-friendly names, primary, foreign and composite keys, composite indexes, temporal columns and
-- quoted (mixed-case, reserved, spaced) identifiers. 3.2.0: 120 empty bulk_NNN schemas plus zz_large_catalog_target,
-- so one schema lies beyond the first 96 names (#68), and archive.orders has no declared key to archive.customer (#8).
\set ON_ERROR_STOP on
SET client_min_messages = warning;
DROP SCHEMA IF EXISTS sales, finance, reporting, staging, analytics, archive, zz_large_catalog_target CASCADE;
DO $$ DECLARE s text; BEGIN
  FOR s IN SELECT nspname FROM pg_namespace WHERE nspname ~ '^bulk_[0-9]{3}$' LOOP EXECUTE format('DROP SCHEMA %I CASCADE', s); END LOOP;
END $$;
DROP TABLE IF EXISTS public.app_user, public.settings, public."Order", public."CamelCaseTable" CASCADE;
CREATE SCHEMA sales;
CREATE SCHEMA finance;
CREATE SCHEMA reporting;
CREATE SCHEMA staging;
CREATE SCHEMA analytics;
CREATE SCHEMA archive;

-- public
CREATE TABLE public.app_user (user_id integer PRIMARY KEY, login text NOT NULL UNIQUE, display_name text,
  created_date date NOT NULL, last_login_at timestamptz);
CREATE TABLE public.settings (setting_key text PRIMARY KEY, setting_value text, updated_at timestamptz NOT NULL);
CREATE TABLE public."Order" ("OrderId" integer PRIMARY KEY, "CustomerName" text, "OrderDate" date);
CREATE TABLE public."CamelCaseTable" ("Id" integer PRIMARY KEY, "DisplayName" text, "CreatedAt" timestamp);

-- sales
CREATE TABLE sales.customer (customer_id integer PRIMARY KEY, first_name text NOT NULL, last_name text NOT NULL,
  email text NOT NULL, country text, customer_segment text, created_date date NOT NULL, updated_at timestamptz);
CREATE TABLE sales.product (product_id integer PRIMARY KEY, product_name text NOT NULL, category text,
  list_price numeric(10,2) NOT NULL);
CREATE TABLE sales.orders (order_id integer PRIMARY KEY, customer_id integer NOT NULL REFERENCES sales.customer,
  order_date date NOT NULL, created_date date NOT NULL, shipped_date date, status text NOT NULL,
  total_amount numeric(12,2) NOT NULL);
CREATE INDEX orders_customer_date_idx ON sales.orders (customer_id, order_date);
CREATE TABLE sales.order_line (order_id integer REFERENCES sales.orders, line_no integer,
  product_id integer NOT NULL REFERENCES sales.product, quantity integer NOT NULL, unit_price numeric(10,2) NOT NULL,
  PRIMARY KEY (order_id, line_no));
CREATE VIEW sales.v_customer_orders AS
  SELECT c.customer_id, c.first_name, c.last_name, o.order_id, o.order_date, o.total_amount
  FROM sales.customer c JOIN sales.orders o ON o.customer_id = c.customer_id;

-- finance
CREATE TABLE finance.supplier (supplier_id integer PRIMARY KEY, supplier_name text NOT NULL, country text);
CREATE TABLE finance.invoice (invoice_id integer PRIMARY KEY, customer_id integer NOT NULL REFERENCES sales.customer,
  invoice_date date NOT NULL, due_date date NOT NULL, payment_date date, amount numeric(12,2) NOT NULL,
  currency char(3) NOT NULL);
CREATE INDEX invoice_customer_date_idx ON finance.invoice (customer_id, invoice_date);
CREATE TABLE finance.payment (payment_id integer PRIMARY KEY, invoice_id integer NOT NULL REFERENCES finance.invoice,
  payment_date date NOT NULL, amount numeric(12,2) NOT NULL, method text);
CREATE TABLE finance.supplier_invoice (supplier_id integer REFERENCES finance.supplier, invoice_no text,
  invoice_date date NOT NULL, amount numeric(12,2) NOT NULL, PRIMARY KEY (supplier_id, invoice_no));

-- reporting
CREATE TABLE reporting.fact_supplier_invoice_daily_snapshot (snapshot_date date, supplier_id integer
  REFERENCES finance.supplier, open_invoice_count integer NOT NULL, open_amount numeric(14,2) NOT NULL,
  overdue_amount numeric(14,2) NOT NULL, PRIMARY KEY (snapshot_date, supplier_id));
CREATE TABLE reporting.sales_daily_summary (summary_date date PRIMARY KEY, order_count integer NOT NULL,
  revenue numeric(14,2) NOT NULL);
CREATE TABLE reporting.sales_by_region_monthly (month_start date, region text, revenue numeric(14,2) NOT NULL,
  PRIMARY KEY (month_start, region));
CREATE TABLE reporting.customer (customer_id integer PRIMARY KEY, full_name text, lifetime_revenue numeric(14,2));
CREATE VIEW reporting.v_invoice_aging AS
  SELECT i.invoice_id, i.customer_id, i.invoice_date, i.due_date, current_date - i.due_date AS days_overdue, i.amount
  FROM finance.invoice i WHERE i.payment_date IS NULL;

-- staging
CREATE TABLE staging.customer (customer_id integer, raw_name text, raw_email text, loaded_at timestamptz NOT NULL);
CREATE TABLE staging.invoice_import (import_id integer PRIMARY KEY, file_name text, invoice_no text,
  invoice_date text, amount_text text, loaded_at timestamptz NOT NULL);
CREATE TABLE staging."Raw Events" ("Event Id" integer PRIMARY KEY, "Payload" jsonb, "Received At" timestamptz);

-- analytics
CREATE TABLE analytics.customer_lifetime_value (customer_id integer PRIMARY KEY REFERENCES sales.customer,
  first_order_date date, last_order_date date, order_count integer, lifetime_value numeric(14,2));
CREATE TABLE analytics.fact_order_events (event_id bigint PRIMARY KEY, order_id integer REFERENCES sales.orders,
  event_type text NOT NULL, event_ts timestamptz NOT NULL, event_date date NOT NULL);
CREATE INDEX fact_order_events_type_date_idx ON analytics.fact_order_events (event_type, event_date);
CREATE VIEW analytics.daily_active_customers AS
  SELECT o.order_date AS activity_date, count(DISTINCT o.customer_id) AS active_customers
  FROM sales.orders o GROUP BY o.order_date;

-- archive
CREATE TABLE archive.orders (LIKE sales.orders INCLUDING ALL);
CREATE TABLE archive.invoice (LIKE finance.invoice INCLUDING ALL);
CREATE TABLE archive.customer (LIKE sales.customer INCLUDING ALL);

-- large catalog (#68): the target sorts after every bulk schema
DO $$ BEGIN
  FOR i IN 1..120 LOOP EXECUTE format('CREATE SCHEMA bulk_%s', lpad(i::text, 3, '0')); END LOOP;
END $$;
CREATE SCHEMA zz_large_catalog_target;
CREATE TABLE zz_large_catalog_target.found_me (id integer PRIMARY KEY, note text);

-- Synthetic rows
INSERT INTO public.app_user SELECT g, 'user' || g, 'User ' || g, date '2024-01-01' + g, now() - g * interval '1 day'
  FROM generate_series(1, 20) g;
INSERT INTO public.settings VALUES ('theme', 'light', now()), ('page_size', '50', now());
INSERT INTO public."Order" SELECT g, 'Name ' || g, date '2025-01-01' + g FROM generate_series(1, 10) g;
INSERT INTO public."CamelCaseTable" SELECT g, 'Item ' || g, timestamp '2025-01-01' + g * interval '1 hour'
  FROM generate_series(1, 10) g;
INSERT INTO sales.customer SELECT g, 'First' || g, 'Last' || g, 'customer' || g || '@example.invalid',
  (ARRAY['Canada', 'Germany', 'Brazil', 'Japan'])[1 + g % 4], (ARRAY['retail', 'wholesale'])[1 + g % 2],
  date '2023-01-01' + g, now() - g * interval '1 hour' FROM generate_series(1, 200) g;
INSERT INTO sales.product SELECT g, 'Product ' || g, (ARRAY['books', 'music', 'tools'])[1 + g % 3], 5 + g % 50
  FROM generate_series(1, 50) g;
INSERT INTO sales.orders SELECT g, 1 + g % 200, date '2024-01-01' + g % 700, date '2024-01-01' + g % 700,
  date '2024-01-03' + g % 700, (ARRAY['new', 'shipped', 'cancelled'])[1 + g % 3], 10 + g % 500
  FROM generate_series(1, 2000) g;
INSERT INTO sales.order_line SELECT o, l, 1 + (o + l) % 50, 1 + l, 5 + (o * l) % 40
  FROM generate_series(1, 2000) o, generate_series(1, 3) l;
INSERT INTO finance.supplier SELECT g, 'Supplier ' || g, (ARRAY['Canada', 'Germany'])[1 + g % 2]
  FROM generate_series(1, 30) g;
INSERT INTO finance.invoice SELECT g, 1 + g % 200, date '2024-01-01' + g % 700, date '2024-01-31' + g % 700,
  CASE WHEN g % 4 = 0 THEN NULL ELSE date '2024-01-20' + g % 700 END, 20 + g % 900, 'EUR'
  FROM generate_series(1, 1500) g;
INSERT INTO finance.payment SELECT invoice_id, invoice_id, payment_date, amount, 'transfer'
  FROM finance.invoice WHERE payment_date IS NOT NULL;
INSERT INTO finance.supplier_invoice SELECT 1 + g % 30, 'SI-' || g, date '2024-01-01' + g % 700, 100 + g % 1000
  FROM generate_series(1, 600) g;
INSERT INTO reporting.fact_supplier_invoice_daily_snapshot SELECT d::date, s, s % 7, s * 100, s * 10
  FROM generate_series(date '2025-01-01', date '2025-03-31', interval '1 day') d, generate_series(1, 30) s;
INSERT INTO reporting.sales_daily_summary SELECT order_date, count(*), sum(total_amount) FROM sales.orders
  GROUP BY order_date;
INSERT INTO reporting.sales_by_region_monthly SELECT date_trunc('month', o.order_date)::date, c.country,
  sum(o.total_amount) FROM sales.orders o JOIN sales.customer c USING (customer_id) GROUP BY 1, 2;
INSERT INTO reporting.customer SELECT customer_id, first_name || ' ' || last_name, 0 FROM sales.customer;
INSERT INTO staging.customer SELECT customer_id, first_name, email, now() FROM sales.customer WHERE customer_id <= 50;
INSERT INTO staging.invoice_import SELECT g, 'import-' || g || '.csv', 'INV-' || g, '2025-01-' || (1 + g % 28),
  (10 + g)::text, now() FROM generate_series(1, 100) g;
INSERT INTO staging."Raw Events" SELECT g, jsonb_build_object('n', g), now() - g * interval '1 minute'
  FROM generate_series(1, 100) g;
INSERT INTO analytics.customer_lifetime_value SELECT customer_id, min(order_date), max(order_date), count(*),
  sum(total_amount) FROM sales.orders GROUP BY customer_id;
INSERT INTO analytics.fact_order_events SELECT g, 1 + g % 2000, (ARRAY['created', 'paid', 'shipped'])[1 + g % 3],
  timestamptz '2024-01-01' + g * interval '17 minutes', (timestamptz '2024-01-01' + g * interval '17 minutes')::date
  FROM generate_series(1, 5000) g;
INSERT INTO archive.orders SELECT * FROM sales.orders WHERE order_id <= 300;
INSERT INTO archive.invoice SELECT * FROM finance.invoice WHERE invoice_id <= 300;
INSERT INTO archive.customer SELECT * FROM sales.customer WHERE customer_id <= 100;
ANALYZE;
