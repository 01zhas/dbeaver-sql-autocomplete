#!/usr/bin/env python3
"""Create the synthetic SQLite databases for the manual acceptance session (qa/3.0/MANUAL-ACCEPTANCE.md).

All rows are invented. Usage: create-fixtures.py <output-directory>. Refuses to overwrite existing files.
"""
import os
import sqlite3
import sys

MUSIC = """
CREATE TABLE Artist (ArtistId INTEGER PRIMARY KEY, Name TEXT NOT NULL);
CREATE TABLE Album (AlbumId INTEGER PRIMARY KEY, Title TEXT NOT NULL,
  ArtistId INTEGER NOT NULL REFERENCES Artist(ArtistId));
CREATE INDEX IFK_AlbumArtistId ON Album (ArtistId);
CREATE TABLE Genre (GenreId INTEGER PRIMARY KEY, Name TEXT);
CREATE TABLE MediaType (MediaTypeId INTEGER PRIMARY KEY, Name TEXT);
CREATE TABLE Track (TrackId INTEGER PRIMARY KEY, Name TEXT NOT NULL,
  AlbumId INTEGER REFERENCES Album(AlbumId), MediaTypeId INTEGER NOT NULL REFERENCES MediaType(MediaTypeId),
  GenreId INTEGER REFERENCES Genre(GenreId), Composer TEXT, Milliseconds INTEGER NOT NULL, Bytes INTEGER,
  UnitPrice NUMERIC(10,2) NOT NULL);
CREATE INDEX IFK_TrackAlbumId ON Track (AlbumId);
CREATE INDEX IFK_TrackGenreId ON Track (GenreId);
CREATE TABLE Customer (CustomerId INTEGER PRIMARY KEY, FirstName TEXT NOT NULL, LastName TEXT NOT NULL,
  City TEXT, State TEXT, Country TEXT, Email TEXT NOT NULL);
CREATE TABLE Invoice (InvoiceId INTEGER PRIMARY KEY, CustomerId INTEGER NOT NULL REFERENCES Customer(CustomerId),
  InvoiceDate DATETIME NOT NULL, BillingCountry TEXT, Total NUMERIC(10,2) NOT NULL);
CREATE INDEX IFK_InvoiceCustomerId ON Invoice (CustomerId);
CREATE TABLE InvoiceLine (InvoiceLineId INTEGER PRIMARY KEY, InvoiceId INTEGER NOT NULL REFERENCES Invoice(InvoiceId),
  TrackId INTEGER NOT NULL REFERENCES Track(TrackId), UnitPrice NUMERIC(10,2) NOT NULL, Quantity INTEGER NOT NULL);
CREATE INDEX IFK_InvoiceLineInvoiceId ON InvoiceLine (InvoiceId);
CREATE INDEX IFK_InvoiceLineTrackId ON InvoiceLine (TrackId);
"""

# 42 columns: MA-10 needs more than 20 candidates so that rows past the 20 preloaded labels exist.
WIDE = "CREATE TABLE WideMetrics (MetricId INTEGER PRIMARY KEY, Label TEXT NOT NULL, " + ", ".join(
    f"Value{i:02d} REAL" for i in range(1, 41)) + ");"


def music(path):
    db = sqlite3.connect(path)
    db.executescript(MUSIC + WIDE)
    db.executemany("INSERT INTO Artist VALUES (?, ?)", [(1, "Northern Lights"), (2, "Quiet Engine"), (3, "Paper Boats")])
    db.executemany("INSERT INTO Album VALUES (?, ?, ?)",
                   [(1, "First Light", 1), (2, "Polar Night", 1), (3, "Idle Gears", 2), (4, "Harbour", 3)])
    db.executemany("INSERT INTO Genre VALUES (?, ?)", [(1, "Ambient"), (2, "Rock")])
    db.executemany("INSERT INTO MediaType VALUES (?, ?)", [(1, "Lossless"), (2, "Compressed")])
    tracks = [(i, f"Track {i}", 1 + i % 4, 1 + i % 2, 1 + i % 2, None if i % 3 else "A. Composer",
               180000 + i * 1000, 3000000 + i, 0.99) for i in range(1, 13)]
    db.executemany("INSERT INTO Track VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)", tracks)
    # Five customers: State holds four uppercase codes and one NULL (MA-21 expects "Examples: 4 uppercase").
    db.executemany("INSERT INTO Customer VALUES (?, ?, ?, ?, ?, ?, ?)", [
        (1, "Ana", "Lima", "Sao Paulo", "SP", "Brazil", "ana@example.invalid"),
        (2, "Marc", "Roy", "Montreal", "QC", "Canada", "marc@example.invalid"),
        (3, "Jo", "Kim", "San Jose", "CA", "USA", "jo@example.invalid"),
        (4, "Lea", "Berg", "Berlin", None, "Germany", "lea@example.invalid"),
        (5, "Sam", "Hall", "Buffalo", "NY", "USA", "sam@example.invalid")])
    db.executemany("INSERT INTO Invoice VALUES (?, ?, ?, ?, ?)", [
        (1, 1, "2026-01-05 10:00:00", "Brazil", 1.98), (2, 2, "2026-02-11 12:30:00", "Canada", 2.97),
        (3, 3, "2026-03-20 09:15:00", "USA", 0.99)])
    # Several lines per invoice: the Invoice -> InvoiceLine join multiplies invoice rows (MA-19).
    db.executemany("INSERT INTO InvoiceLine VALUES (?, ?, ?, ?, ?)", [
        (1, 1, 1, 0.99, 1), (2, 1, 2, 0.99, 1), (3, 2, 3, 0.99, 1), (4, 2, 4, 0.99, 1), (5, 2, 5, 0.99, 1),
        (6, 3, 6, 0.99, 1)])
    db.executemany("INSERT INTO WideMetrics VALUES (" + ", ".join("?" * 42) + ")",
                   [(i, f"metric {i}", *[float(i * 100 + c) for c in range(1, 41)]) for i in range(1, 4)])
    db.commit()
    db.close()


def second(path):
    # A different schema for connection switching (MA-12): no Album table here.
    db = sqlite3.connect(path)
    db.executescript("""
CREATE TABLE Warehouse (WarehouseId INTEGER PRIMARY KEY, Code TEXT NOT NULL, Region TEXT);
CREATE TABLE Stock (StockId INTEGER PRIMARY KEY, WarehouseId INTEGER NOT NULL REFERENCES Warehouse(WarehouseId),
  Sku TEXT NOT NULL, Quantity INTEGER NOT NULL);
INSERT INTO Warehouse VALUES (1, 'NORTH', 'EU'), (2, 'SOUTH', 'EU');
INSERT INTO Stock VALUES (1, 1, 'SKU-1', 10), (2, 2, 'SKU-2', 5);
""")
    db.commit()
    db.close()


def main():
    if len(sys.argv) != 2:
        sys.exit("usage: create-fixtures.py <output-directory>")
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    targets = {"acceptance-music.db": music, "acceptance-warehouse.db": second}
    for name in targets:
        if os.path.exists(os.path.join(out, name)):
            sys.exit(f"refusing to overwrite {os.path.join(out, name)}")
    for name, create in targets.items():
        create(os.path.join(out, name))
        print(os.path.join(out, name))


if __name__ == "__main__":
    main()
