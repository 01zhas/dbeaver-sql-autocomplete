package dev.sqlghost;

/** #189: the room reserved for multiline Ghost Text is found again after an edit moved or dropped line attributes. */
public class ReservedLineTest {
   public static void main(String[] args) {
      int px = 17;
      // Nothing moved: the remembered line.
      expect(GhostTextAddIn.locateReservation(3, 10, line -> line == 3 ? px : 0, px), 3, "unmoved");
      // Delete Line above the reserved line: StyledText moved the room one line up before the add-in heard of the edit.
      expect(GhostTextAddIn.locateReservation(3, 9, line -> line == 2 ? px : 0, px), 2, "moved up");
      // A multiline paste above it moved the room down.
      expect(GhostTextAddIn.locateReservation(3, 12, line -> line == 6 ? px : 0, px), 6, "moved down");
      // The edit removed the reserved line itself: nothing left to release, and the old index may be past the end.
      expect(GhostTextAddIn.locateReservation(3, 3, line -> 0, px), -1, "dropped");
      expect(GhostTextAddIn.locateReservation(3, 10, line -> 0, px), -1, "dropped, line exists");
      // Another line's indent is not ours.
      expect(GhostTextAddIn.locateReservation(3, 10, line -> line == 5 ? px + 4 : 0, px), -1, "other indent");
      System.out.println("ReservedLineTest passed");
   }

   private static void expect(int actual, int expected, String what) {
      if (actual != expected) throw new AssertionError(what + ": " + actual + ", expected " + expected);
   }
}
