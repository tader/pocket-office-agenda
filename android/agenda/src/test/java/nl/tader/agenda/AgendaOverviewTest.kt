package nl.tader.agenda
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.json.*
import java.time.LocalDate
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class AgendaOverviewTest {
 @Test fun overnightAndExclusiveAllDayEndsAcrossLeapDay(){
  val entries=JSONArray("""[{"date":"2024-02-28","time":"23:30","duration":90},{"date":"2024-02-29","time":"","external":{"end":{"date":"2024-03-02"}}},{"date":"bad"}]""")
  val index=AgendaOverview.index(entries)
  assertEquals(1410,index[LocalDate.parse("2024-02-28")]!!.single().from)
  assertEquals(60,index[LocalDate.parse("2024-02-29")]!!.first().until)
  assertEquals(1,index[LocalDate.parse("2024-03-01")]!!.size)
  assertNull(index[LocalDate.parse("2024-03-02")])
 }
 @Test fun midnightEndDoesNotCreateExtraDayAndTasksStayUntimed(){
  val index=AgendaOverview.index(JSONArray("""[{"date":"2026-12-31","time":"23:00","duration":60},{"date":"2026-12-31","time":"09:00","task":true}]"""))
  assertEquals(2,index[LocalDate.parse("2026-12-31")]!!.size);assertNull(index[LocalDate.parse("2027-01-01")]);assertTrue(index.values.first().last().untimed)
 }
 @Test fun providerEndUsesCalendarZoneAcrossDaylightSaving(){
  val index=AgendaOverview.index(JSONArray("""[{"date":"2026-03-29","time":"01:30","duration":60,"overviewZone":"Europe/Amsterdam","external":{"end":{"dateTime":"2026-03-29T01:30:00Z"}}}]"""))
  assertEquals(210,index.values.single().single().until)
 }
}
