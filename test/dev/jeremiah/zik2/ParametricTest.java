package dev.jeremiah.zik2;

public final class ParametricTest {
  public static void main(String[] args) {
    eq(Parametric.FLAT, Parametric.encode(Parametric.rows(Parametric.FLAT)));
    String[][] rows = Parametric.rows(Parametric.FLAT);
    rows[0] = new String[] {"20000", "4", "-12"};
    rows[4] = new String[] {"20", ",35", "+12"};
    eq("20,381,960,2419,20000,0.35,0.8,1,0.8,4,12,0,0,0,-12", Parametric.encode(rows));
    checkInvalid(0, "20.2");
    checkInvalid(0, "20001");
    checkInvalid(1, "0.29");
    checkInvalid(1, "4.01");
    checkInvalid(2, "12.01");
    checkInvalid(2, "-12.01");
    checkInvalid(2, "NaN");
    checkInvalid(1, "1&arg=2");
    checkInvalid(0, "");
    System.out.println("Zik 2 parametric EQ fixtures passed");
  }

  private static void checkInvalid(int field, String value) {
    String[][] rows = Parametric.rows(Parametric.FLAT);
    rows[2][field] = value;
    try {
      Parametric.encode(rows);
      throw new AssertionError("unexpected acceptance of " + value);
    } catch (Parametric.InvalidField e) {
      if (e.band != 2 || e.field != field) throw new AssertionError("incorrect error location");
    }
  }

  private static void eq(String expected, String actual) {
    if (!expected.equals(actual)) throw new AssertionError(expected + " vs " + actual);
  }
}
