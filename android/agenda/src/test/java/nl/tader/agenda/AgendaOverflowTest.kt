package nl.tader.agenda
import org.junit.Assert.*
import org.junit.Test
class AgendaOverflowTest {
 @Test fun weekCountsHiddenEntriesAboveAndBelow(){
  assertEquals(0 to 0,AgendaOverflow.week(0,0,5))
  assertEquals(0 to 0,AgendaOverflow.week(4,0,5))
  assertEquals(0 to 0,AgendaOverflow.week(5,0,5))
  assertEquals(0 to 3,AgendaOverflow.week(8,0,5))
  assertEquals(2 to 1,AgendaOverflow.week(8,2,5))
  assertEquals(4 to 0,AgendaOverflow.week(8,4,5))
 }
 @Test fun dayListsEntriesOutsideTheHourWindowInTimeOrder(){
  val (earlier,later)=AgendaOverflow.day(listOf(1 to 7*60,2 to 6*60+30,3 to 5*60,4 to 23*60,5 to 22*60+59),6)
  assertEquals(listOf(3 to 5*60),earlier)
  assertEquals(listOf(4 to 23*60),later)
  val (none,late)=AgendaOverflow.day(listOf(1 to 17*60,2 to 16*60+59),0)
  assertTrue(none.isEmpty());assertEquals(listOf(1 to 17*60),late)
 }
}
