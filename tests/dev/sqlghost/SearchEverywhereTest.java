package dev.sqlghost;


import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class SearchEverywhereTest {
   private static int failures;
   private static void assertTrue(String m, boolean c) { if (!c) { failures++; System.out.println("FAIL " + m); } }
   private static void assertTrue(boolean c) { assertTrue("assertion", c); }
   private static void assertFalse(boolean c) { assertTrue(!c); }
   private static void assertEquals(Object a, Object b) { assertTrue("expected <" + a + "> got <" + b + ">", a.equals(b)); }
   private static void assertEquals(String m, Object a, Object b) { assertTrue(m + ": expected <" + a + "> got <" + b + ">", a.equals(b)); }

   private static SearchItem obj(String name, String detail) { return new SearchItem(SearchItem.Kind.OBJECT, name, detail, detail + "/" + name); }

   static void contextualTemplates() {
      SearchIndex index = new SearchIndex();
      var a = obj("orders", "sales");
      var b = obj("orders", "archive");
      index.replace("db:a", List.of(a));
      index.replace("db:b", List.of(b));
      var template = new SearchItem(SearchItem.Kind.TEMPLATE, "scount", "select count", "sql/scount");
      var live = List.of(template);
      assertEquals(template, index.search(":", 10, Map.of(), live).get(0).item());
      assertEquals(1, index.search(":count", 10, Map.of(), live).size());
      assertTrue(index.search(":orders", 10, Map.of(), live).isEmpty());
      assertEquals(a, index.search("@orders", 10, Map.of(), live, "a", "").get(0).item());
      assertEquals(b, index.search("@orders", 10, Map.of(), live, "b", "").get(0).item());
      assertFalse(SearchCode.words("CREATE VIEW sample AS SELECT \"confidential_value\" AS token", "sample")
         .contains("confidential_value"));
      assertTrue(SearchCode.words("CREATE VIEW v AS SELECT \"Customer Name\", \"payment-status\" FROM orders", "v", true)
         .containsAll(List.of("Customer", "Name", "payment", "status")));
      assertTrue(SearchCode.identifierWords("customer's_code ordinary_column", "t").containsAll(List.of("s_code", "ordinary_column")));
      String array = "CREATE VIEW sample AS SELECT ARRAY['confidential_value'] AS token";
      assertFalse(SearchCode.words(array, "sample").contains("confidential_value"));
      assertEquals(List.of("ARRAY", "token"), SearchCode.words(array, "sample", true));
      var names = SearchCode.words("CREATE VIEW sample AS SELECT '--' AS marker,\n 'confidential_value' AS token, id FROM orders", "sample");
      assertTrue(names.contains("id") && names.contains("token") && !names.contains("confidential_value"));
      assertFalse(SearchCode.words("SELECT $$secret_word$$, '/*' AS marker, 'secret_word' AS token", "").contains("secret_word"));
   }

   static void fuzzyBasics() throws Exception {
      assertTrue(SearchFuzzy.score("usr", "users") > 0);
      assertEquals(-1, SearchFuzzy.score("xyz", "users"));
      assertTrue(SearchFuzzy.score("users", "users") > SearchFuzzy.score("users", "all_users"));
      assertTrue(SearchFuzzy.score("us", "users") > SearchFuzzy.score("us", "status"));
      assertTrue("camel humps", SearchFuzzy.score("cid", "CustomerId") > 0);
      assertTrue("word starts beat scattered", SearchFuzzy.score("oi", "order_items") > SearchFuzzy.score("oi", "xoxxxxi"));
      assertEquals(0, SearchFuzzy.score("", "anything"));
      assertEquals(-1, SearchFuzzy.score("longer", "no"));
   }

   static void ordersByScoreAndMatchesDetail() throws Exception {
      SearchIndex ix = new SearchIndex();
      ix.replace("db:a", List.of(obj("users", "public"), obj("user_roles", "public"), obj("id", "public.users"), obj("orders", "sales")));
      var hits = ix.search("users", 10, Map.of(), null);
      assertEquals("users", hits.get(0).item().name());
      var byPath = ix.search("sales ord", 10, Map.of(), null);
      assertEquals("orders", byPath.get(0).item().name());
      assertEquals(1, byPath.size());
      assertTrue(ix.search("zzz", 10, Map.of(), null).isEmpty());
   }

   static void looseMatchesAreDroppedWhenSomethingMatchesWell() throws Exception {
      SearchIndex ix = new SearchIndex();
      ix.replace("s", List.of(obj("shop", "d"), obj("Show Perspective", "d")));
      assertEquals(1, ix.search("shop", 10, Map.of(), null).size());
      assertEquals("loose alone still shown", 1, ix.search("shpe", 10, Map.of(), null).size());
   }

   static void detailMatchesOnlyAsSubstring() throws Exception {
      SearchIndex ix = new SearchIndex();
      ix.replace("s", List.of(obj("id", "Preferences > Editors > Data Editor")));
      assertTrue(ix.search("order", 10, Map.of(), null).isEmpty());
      assertEquals(1, ix.search("editors", 10, Map.of(), null).size());
   }

   static void sourceIsBoundedAndStaleKeysAreRemoved() throws Exception {
      SearchIndex ix = new SearchIndex();
      List<SearchItem> many = new java.util.ArrayList<>();
      for (int i = 0; i < SearchIndex.MAX_PER_SOURCE + 10; i++) many.add(obj("t" + i, "db"));
      ix.replace("db:a", many);
      assertEquals(SearchIndex.MAX_PER_SOURCE, ix.size("db:a"));
      assertTrue("oldest dropped", ix.search("t0", 5, Map.of(), null).stream().noneMatch(h -> h.item().name().equals("t0")));
      ix.patch("db:a", i -> false, List.of(obj("fresh", "db")));
      assertEquals(SearchIndex.MAX_PER_SOURCE, ix.size("db:a"));
      assertEquals("db:a", ix.removeKey("db/fresh"));
      assertEquals(SearchIndex.MAX_PER_SOURCE - 1, ix.size("db:a"));
      assertTrue(ix.removeKey("db/fresh") == null);
      ix.replace("db:a", List.of(obj("a", "db"), obj("b", "db"), obj("c", "db")));
      assertEquals("db:a", ix.removeKey("db/b"));
      assertEquals(2, ix.size("db:a"));
   }

   static void unusedExpiresFrequentUseStaysLonger() throws Exception {
      long[] now = {1_000_000_000_000L};
      SearchUseStats st = new SearchUseStats(() -> now[0]);
      st.touch("seen"); st.touch("often");
      for (int i = 0; i < 5; i++) st.picked("often");
      now[0] += 100L * 86_400_000L;
      assertTrue("never used, 90 days: expired", st.expired("seen", 90));
      assertFalse(st.expired("often", 90));
      assertFalse(st.expired("seen", 0));
      assertTrue("boost only for used", st.boost("often") > 0 && st.boost("seen") == 0);
      now[0] += 600L * 86_400_000L;
      assertTrue(st.expired("often", 90));
      java.nio.file.Path f = java.nio.file.Files.createTempFile("usage", ".tsv");
      st.picked("OBJECT\tnode://a/b");
      st.save(f);
      SearchUseStats back = new SearchUseStats(() -> now[0]);
      back.load(f);
      assertEquals(st.size(), back.size());
      assertTrue(back.boost("OBJECT\tnode://a/b") > 0);
   }

   static void codeWordsAreFoundByPartOfAName() throws Exception {
      var w = SearchCode.words("CREATE PROCEDURE Etlt_Sales AS BEGIN -- note hidden_in_comment\n SELECT price_with_123, Qty FROM Sales WHERE Qty > 1 /* skip_me */ ; END", "Etlt_Sales");
      assertTrue("kept " + w, w.contains("price_with_123") && w.contains("Sales") && w.contains("Qty"));
      assertEquals(1L, w.stream().filter(x -> x.equalsIgnoreCase("qty")).count());
      assertFalse(w.contains("SELECT") || w.contains("Etlt_Sales") || w.contains("hidden_in_comment") || w.contains("skip_me"));
      var pg = SearchCode.words("CREATE PROCEDURE public.etlt_sales(p_limit integer) LANGUAGE plpgsql AS $procedure$ DECLARE v_rate numeric; BEGIN RAISE NOTICE 'loading price_in_text'; END $procedure$", "etlt_sales");
      assertTrue("pg " + pg, pg.contains("v_rate") && pg.contains("p_limit") && !pg.contains("procedure$") && !pg.contains("price_in_text"));
      SearchIndex ix = new SearchIndex();
      ix.replace("code:x", List.of(new SearchItem(SearchItem.Kind.OBJECT, "price_with_123", "Etlt_Sales · Procedure · code", "node://p/etlt" + SearchCode.SEP + "price_with_123")));
      var hits = ix.search("price_with", 5, Map.of(), null);
      assertEquals(1, hits.size());
      assertEquals("node://p/etlt", SearchCode.objectUri(hits.get(0).item().key()));
   }

   static void filtersNarrowByGroupAndActiveConnection() throws Exception {
      SearchIndex ix = new SearchIndex();
      ix.replace("db:a", List.of(new SearchItem(SearchItem.Kind.OBJECT, "sales", "Table · A", "node://a/sales")));
      ix.replace("db:b", List.of(new SearchItem(SearchItem.Kind.OBJECT, "sales_b", "Table · B", "node://b/sales")));
      ix.replace("code:a", List.of(new SearchItem(SearchItem.Kind.OBJECT, "sales_total", "etl · Function · code", "node://a/etl" + SearchCode.SEP + "sales_total")));
      ix.replace("scripts", List.of(new SearchItem(SearchItem.Kind.SCRIPT, "sales.sql", "/p", "/p/sales.sql")));
      assertEquals(4, ix.search("sales", 10, Map.of(), null, "a", "", SearchIndex.Filter.NONE).size());
      var codeOnly = ix.search("sales", 10, Map.of(), null, "a", "", new SearchIndex.Filter(java.util.Set.of("code"), false));
      assertEquals(1, codeOnly.size());
      var objects = ix.search("sales", 10, Map.of(), null, "a", "", new SearchIndex.Filter(java.util.Set.of("objects"), false));
      assertEquals(2, objects.size());
      var active = ix.search("sales", 10, Map.of(), null, "a", "", new SearchIndex.Filter(java.util.Set.of(), true));
      assertTrue("other connection hidden", active.stream().noneMatch(h -> h.item().key().startsWith("node://b")));
      assertEquals(3, active.size());
      assertEquals("%a\\_b\\%%", SearchLive.like("A_b%"));
   }

   static void kindPrefixAndLimit() throws Exception {
      SearchIndex ix = new SearchIndex();
      ix.replace("x", List.of(obj("save", "db"), new SearchItem(SearchItem.Kind.COMMAND, "Save", "", "org.save"),
            new SearchItem(SearchItem.Kind.SCRIPT, "save.sql", "Scripts", "/s/save.sql")));
      assertEquals(3, ix.search("save", 10, Map.of(), null).size());
      var cmds = ix.search(">save", 10, Map.of(), null);
      assertEquals(1, cmds.size());
      assertEquals(SearchItem.Kind.COMMAND, cmds.get(0).item().kind());
      assertEquals(1, ix.search("@save", 10, Map.of(), null).size());
      assertEquals(2, ix.search("save", 2, Map.of(), null).size());
   }

   static void recentsComeFirstAndShowOnEmptyQuery() throws Exception {
      SearchIndex ix = new SearchIndex();
      SearchItem a = obj("alpha", "d"), b = obj("alphabet", "d");
      ix.replace("s", List.of(a, b));
      SearchRecents r = new SearchRecents();
      assertTrue(ix.search("", 10, r.ranks(), null).isEmpty());
      r.used(b);
      assertEquals("alphabet", ix.search("", 10, r.ranks(), null).get(0).item().name());
      assertEquals("alphabet", ix.search("alph", 10, r.ranks(), null).get(0).item().name());
      r.used(a);
      assertEquals("alpha", ix.search("", 10, r.ranks(), null).get(0).item().name());
   }

   static void replaceIsPerSourceAndEmptyRemoves() throws Exception {
      SearchIndex ix = new SearchIndex();
      ix.replace("a", List.of(obj("one", "")));
      ix.replace("b", List.of(obj("two", "")));
      ix.replace("a", List.of());
      assertEquals(1, ix.size());
      assertEquals(List.of("b"), ix.sourceIds());
   }

   static void snapshotRoundTripAndCorruption() throws Exception {
      Path dir = Files.createTempDirectory("se");
      Path f = dir.resolve("s.tsv");
      List<SearchItem> in = List.of(obj("we\tird\nname", "pub\\lic"), obj("plain", "x"));
      SearchSnapshot.save(f, in);
      assertEquals(in, SearchSnapshot.load(f));
      Files.writeString(f, "v1\nOBJECT\tonly two\n");
      assertTrue(SearchSnapshot.load(f).isEmpty());
      Files.writeString(f, "garbage");
      assertTrue(SearchSnapshot.load(f).isEmpty());
      assertTrue(SearchSnapshot.load(dir.resolve("missing")).isEmpty());
   }

   static void recentsPersistAndCap() throws Exception {
      Path f = Files.createTempDirectory("se").resolve("r.txt");
      SearchRecents r = new SearchRecents();
      for (int i = 0; i < SearchRecents.MAX + 20; i++) r.used(obj("n" + i, ""));
      assertEquals(SearchRecents.MAX, r.idsNewestFirst().size());
      r.save(f);
      SearchRecents r2 = new SearchRecents();
      r2.load(f);
      assertEquals(r.idsNewestFirst(), r2.idsNewestFirst());
   }

   static void searchIsFastOn200kNames() throws Exception {
      SearchIndex ix = new SearchIndex();
      List<SearchItem> items = new ArrayList<>();
      for (int i = 0; i < 200_000; i++) items.add(obj("table_" + i + "_col" + (i % 37), "schema" + (i % 50)));
      ix.replace("big", items);
      ix.search("tbl7c", 50, Map.of(), null); // warm up
      long t = System.nanoTime();
      var hits = ix.search("tbl7c", 50, Map.of(), null);
      long ms = (System.nanoTime() - t) / 1_000_000;
      assertFalse(hits.isEmpty());
      assertTrue("200k scan took " + ms + " ms", ms < 400);
      System.out.println("200k-name search: " + ms + " ms");
   }

   static void relationsFromExecutedSql() {
      assertEquals(java.util.List.of("orders", "public.customers"), SearchUsage.relations("select * from orders o join public.customers c on c.id=o.customer_id"));
      assertEquals(java.util.List.of("My Tab"), SearchUsage.relations("select 1 from \"My Tab\" -- from fake\n"));
      assertEquals(java.util.List.of("t"), SearchUsage.relations("with x as (select 1) select * from x join t on true"));
      assertEquals(java.util.List.of("db.sch.t2"), SearchUsage.relations("update db.sch.t2 set a=1"));
      assertTrue(SearchUsage.relations("select * from (select 1) q").isEmpty());
      assertTrue(SearchUsage.relations(null).isEmpty());
      assertTrue(SearchUsage.relations("SELECT '\\', 'from confidential_value'").isEmpty());
      assertTrue(SearchUsage.relations("SELECT q'[it's from confidential_value]' FROM dual").isEmpty());
      assertEquals(List.of("orders"), SearchUsage.relations("SELECT 'from secret', 'x'' join secret', $tag$from hidden$tag$ FROM orders"));
      assertTrue(SearchUsage.relations("SELECT 'from confidential_value'").isEmpty());
   }

   public static void main(String[] args) throws Exception {
      contextualTemplates();
      fuzzyBasics();
      ordersByScoreAndMatchesDetail();
      looseMatchesAreDroppedWhenSomethingMatchesWell();
      detailMatchesOnlyAsSubstring();
      sourceIsBoundedAndStaleKeysAreRemoved();
      filtersNarrowByGroupAndActiveConnection();
      codeWordsAreFoundByPartOfAName();
      unusedExpiresFrequentUseStaysLonger();
      kindPrefixAndLimit();
      recentsComeFirstAndShowOnEmptyQuery();
      replaceIsPerSourceAndEmptyRemoves();
      snapshotRoundTripAndCorruption();
      recentsPersistAndCap();
      if (args.length == 0 || !"regression".equals(args[0])) searchIsFastOn200kNames();
      relationsFromExecutedSql();
      if (failures > 0) { System.out.println(failures + " failure(s)"); System.exit(1); }
      System.out.println("OK SearchEverywhereTest");
   }
}
