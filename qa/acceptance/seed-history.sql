-- SQL Ghost acceptance: history seed (MANUAL-ACCEPTANCE.md phase 3). Run the whole script twice with Alt+X.
SELECT a.Title, r.Name FROM Album a JOIN Artist r ON r.ArtistId = a.ArtistId;
SELECT t.Name, t.Milliseconds FROM Track t ORDER BY t.Name;
SELECT a.ArtistId, COUNT(*) AS tracks FROM Album a GROUP BY a.ArtistId ORDER BY tracks DESC;
SELECT t.AlbumId, COUNT(*) FROM Track t GROUP BY t.AlbumId;
SELECT * FROM Album al WHERE al.Title = 'First Light' AND al.ArtistId = 1;
SELECT a.Title
  FROM Album a
  WHERE a.ArtistId IS NOT NULL;
