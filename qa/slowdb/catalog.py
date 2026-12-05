"""Synthetic enterprise catalogs for the slow-database benchmarks (#27, #87): SQL on stdout, one statement per line,
each committed on its own (psql/mysql autocommit), so a million-object catalog never holds one huge transaction.

    python3 -I catalog.py --dialect pg|starrocks --schemas S --tables T --views V --columns C

S schemas gen_00000.. (StarRocks: databases), each with T tables of C columns and V views (each view selects all
columns of one table, so it adds C columns). Objects = S + S*T + S*V + S*(T+V)*C. Realistic names: a table name is a
business word plus a number (orders_00012), a column a common column name or c_<n>.

The last schema also gets the seeded needle zz_scale_needle_target (columns needle_target_id, needle_amount), sorted
after every generated table: a relevant candidate beyond the first page of an unfiltered listing.
"""
import argparse
import sys

WORDS = ["orders", "customers", "invoices", "payments", "shipments", "products", "inventory", "events", "sessions",
         "accounts", "ledger", "refunds", "suppliers", "contracts", "tickets", "campaigns", "clicks", "devices"]
COLUMNS = [("id", "bigint"), ("created_at", "timestamp"), ("updated_at", "timestamp"), ("status", "integer"),
           ("amount", "numeric(12,2)"), ("customer_id", "bigint"), ("region_code", "integer"), ("quantity", "integer"),
           ("order_date", "date"), ("price", "numeric(12,2)")]


def columns(count, dialect):
    result = []
    for i in range(count):
        name, kind = COLUMNS[i] if i < len(COLUMNS) else (f"c_{i:03d}", "integer")
        if dialect == "starrocks":
            kind = {"timestamp": "datetime", "numeric(12,2)": "decimal(12,2)"}.get(kind, kind)
        result.append((name, kind))
    return result


def table(dialect, schema, name, cols):
    body = ", ".join(f"{c} {k}" for c, k in cols)
    if dialect == "pg":
        return f"CREATE TABLE {schema}.{name} ({body});"
    return (f"CREATE TABLE {schema}.{name} ({body}) DUPLICATE KEY({cols[0][0]}) DISTRIBUTED BY HASH({cols[0][0]}) "
            f"BUCKETS 1 PROPERTIES (\"replication_num\" = \"1\");")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dialect", choices=["pg", "starrocks"], default="pg")
    parser.add_argument("--schemas", type=int, required=True)
    parser.add_argument("--tables", type=int, required=True)
    parser.add_argument("--views", type=int, default=0)
    parser.add_argument("--columns", type=int, required=True)
    args = parser.parse_args()
    if args.columns < 2 or args.views > args.tables:
        sys.exit("need at least 2 columns and no more views than tables")
    cols = columns(args.columns, args.dialect)
    out = sys.stdout
    for s in range(args.schemas):
        schema = f"gen_{s:05d}"
        out.write(f"CREATE {'SCHEMA' if args.dialect == 'pg' else 'DATABASE'} {schema};\n")
        for t in range(args.tables):
            out.write(table(args.dialect, schema, f"{WORDS[t % len(WORDS)]}_{t:05d}", cols) + "\n")
        for v in range(args.views):
            source = f"{WORDS[v % len(WORDS)]}_{v:05d}"
            out.write(f"CREATE VIEW {schema}.v_{source} AS SELECT * FROM {schema}.{source};\n")
    last = f"gen_{args.schemas - 1:05d}"
    out.write(table(args.dialect, last, "zz_scale_needle_target",
                    [("needle_target_id", "bigint"), ("needle_amount", "decimal(12,2)" if args.dialect == "starrocks" else "numeric(12,2)")]) + "\n")
    objects = args.schemas + args.schemas * (args.tables + args.views) * (1 + args.columns) + 3
    print(f"objects={objects} schemas={args.schemas} relations={args.schemas * (args.tables + args.views) + 1} "
          f"columns={args.schemas * (args.tables + args.views) * args.columns + 2}", file=sys.stderr)


if __name__ == "__main__":
    main()
