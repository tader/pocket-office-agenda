package nl.tader.agenda

import java.time.LocalDate
import java.time.LocalDateTime
import org.json.JSONArray

/** Immutable date index shared by the overview renderers. */
internal object AgendaOverview {
 val worker=java.util.concurrent.Executors.newSingleThreadExecutor { r->Thread(r,"agenda-overview").apply{isDaemon=true} }
 data class Span(val index:Int,val from:Int,val until:Int,val untimed:Boolean)
 fun index(entries:JSONArray):Map<LocalDate,List<Span>> {
  val result=mutableMapOf<LocalDate,MutableList<Span>>()
  for(i in 0 until entries.length())try {
   val e=entries.getJSONObject(i);val date=LocalDate.parse(e.getString("date"));val time=e.optString("time")
   if(time.isEmpty()||e.optBoolean("task")){
    val end=runCatching{LocalDate.parse(e.getJSONObject("external").getJSONObject("end").getString("date"))}.getOrNull()?.takeIf{it>date}?:date.plusDays(1)
    var d=date;val limit=minOf(end,date.plusYears(2));while(d<limit){result.getOrPut(d){mutableListOf()}.add(Span(i,0,1440,true));d=d.plusDays(1)}
   }else{
    val start=LocalDateTime.parse("${date}T$time");val fallback=start.plusMinutes(e.optLong("duration",60).coerceIn(1,1051200));val end=runCatching{java.time.OffsetDateTime.parse(e.getJSONObject("external").getJSONObject("end").getString("dateTime")).atZoneSameInstant(java.time.ZoneId.of(e.getString("overviewZone"))).toLocalDateTime()}.getOrNull()?.takeIf{it>start&&it<start.plusYears(2)}?:fallback;var d=date
    while(d<=end.toLocalDate()) {val lo=if(d==date)start.hour*60+start.minute else 0;val hi=if(d==end.toLocalDate())end.hour*60+end.minute else 1440;if(hi>lo)result.getOrPut(d){mutableListOf()}.add(Span(i,lo,hi,false));d=d.plusDays(1)}
   }
  }catch(_:Exception){ /* Invalid legacy entries cannot prevent the remaining calendar from opening. */ }
  return result
 }
}
