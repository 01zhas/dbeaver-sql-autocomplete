-- Synthetic Oracle Database Free fixture (#182, qa/research/oracle-test-environment.md). All rows are invented.
-- Run as SYS in FREEPDB1 by `qa/isolated/isolated.sh oracle`; "&1" is the throwaway password of the connection user
-- SQLGHOST (passed through stdin, never written to the repository or to logs). Two owner schemas give the same table
-- name in several schemas; DUAL, a view, a sequence, a composite key, a quoted mixed-case name and a long name
-- exercise the Oracle-specific catalog paths.
WHENEVER SQLERROR EXIT FAILURE
SET DEFINE ON VERIFY OFF FEEDBACK OFF
ALTER SESSION SET CONTAINER = FREEPDB1;
CREATE USER sqlghost IDENTIFIED BY "&1" QUOTA UNLIMITED ON USERS;
GRANT CREATE SESSION, CREATE TABLE, CREATE VIEW, CREATE SEQUENCE, CREATE PROCEDURE, SELECT ANY DICTIONARY TO sqlghost;
CREATE USER sales_demo NO AUTHENTICATION QUOTA UNLIMITED ON USERS;
CREATE USER finance_demo NO AUTHENTICATION QUOTA UNLIMITED ON USERS;
SET DEFINE OFF

CREATE TABLE sales_demo.customer (customer_id NUMBER(10) PRIMARY KEY, first_name VARCHAR2(60) NOT NULL,
  last_name VARCHAR2(60) NOT NULL, email VARCHAR2(120) NOT NULL, country VARCHAR2(40), created_date DATE NOT NULL);
CREATE TABLE sales_demo.orders (order_id NUMBER(10) PRIMARY KEY, customer_id NUMBER(10) NOT NULL REFERENCES sales_demo.customer,
  order_date DATE NOT NULL, status VARCHAR2(20) NOT NULL, total_amount NUMBER(12,2) NOT NULL);
CREATE TABLE sales_demo.order_line (order_id NUMBER(10) REFERENCES sales_demo.orders, line_no NUMBER(5),
  product_name VARCHAR2(80) NOT NULL, quantity NUMBER(5) NOT NULL, unit_price NUMBER(10,2) NOT NULL,
  PRIMARY KEY (order_id, line_no));
CREATE INDEX sales_demo.orders_customer_date_idx ON sales_demo.orders (customer_id, order_date);
CREATE VIEW sales_demo.v_customer_orders AS
  SELECT c.customer_id, c.last_name, o.order_id, o.order_date, o.total_amount
  FROM sales_demo.customer c JOIN sales_demo.orders o ON o.customer_id = c.customer_id;
CREATE SEQUENCE sales_demo.order_seq;
CREATE TABLE finance_demo.customer (customer_id NUMBER(10) PRIMARY KEY, ledger_code VARCHAR2(20) NOT NULL);
CREATE TABLE finance_demo.invoice (invoice_id NUMBER(10) PRIMARY KEY, customer_id NUMBER(10) NOT NULL,
  issued_on DATE NOT NULL, due_on DATE, amount NUMBER(12,2) NOT NULL);
CREATE TABLE finance_demo."MixedCaseLedger" ("EntryId" NUMBER(10) PRIMARY KEY, "EntryText" VARCHAR2(100));
CREATE TABLE finance_demo.very_long_synthetic_reconciliation_batch_detail_table (batch_id NUMBER(10) PRIMARY KEY,
  detail_text VARCHAR2(200));

INSERT INTO sales_demo.customer VALUES (1, 'Ada', 'Example', 'ada@example.invalid', 'DE', DATE '2024-01-05');
INSERT INTO sales_demo.customer VALUES (2, 'Ben', 'Sample', 'ben@example.invalid', 'FR', DATE '2024-02-11');
INSERT INTO sales_demo.orders VALUES (10, 1, DATE '2024-03-01', 'SHIPPED', 120.50);
INSERT INTO sales_demo.orders VALUES (11, 2, DATE '2024-03-02', 'NEW', 75.00);
INSERT INTO sales_demo.order_line VALUES (10, 1, 'Widget', 2, 60.25);
INSERT INTO finance_demo.customer VALUES (1, 'L-001');
INSERT INTO finance_demo.invoice VALUES (100, 1, DATE '2024-03-05', DATE '2024-04-05', 120.50);
INSERT INTO finance_demo."MixedCaseLedger" VALUES (1, 'opening balance');
COMMIT;
GRANT SELECT ON sales_demo.customer TO sqlghost;
GRANT SELECT ON sales_demo.orders TO sqlghost;
GRANT SELECT ON sales_demo.order_line TO sqlghost;
GRANT SELECT ON sales_demo.v_customer_orders TO sqlghost;
GRANT SELECT ON finance_demo.customer TO sqlghost;
GRANT SELECT ON finance_demo.invoice TO sqlghost;
GRANT SELECT ON finance_demo."MixedCaseLedger" TO sqlghost;
GRANT SELECT ON finance_demo.very_long_synthetic_reconciliation_batch_detail_table TO sqlghost;
CREATE TABLE sqlghost.settings (setting_key VARCHAR2(60) PRIMARY KEY, setting_value VARCHAR2(200));
EXIT
