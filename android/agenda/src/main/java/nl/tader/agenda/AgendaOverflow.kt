package nl.tader.agenda

/** Counts behind the Agenda overflow hints; pure so the rules are testable without drawing. */
internal object AgendaOverflow {
 /** Week day box: [size] entries plus one insertion slot, rows [offset]..[offset]+[capacity]-1 visible. Returns hidden (above, below) entries. */
 fun week(size:Int,offset:Int,capacity:Int):Pair<Int,Int> {val first=offset.coerceIn(0,size);return first to (size-first-capacity.coerceAtLeast(1)).coerceAtLeast(0)}
 /** Day view: timed (index, minute) pairs outside the [startHour]..[startHour]+16 hour window, each side sorted by time. */
 fun day(timed:List<Pair<Int,Int>>,startHour:Int):Pair<List<Pair<Int,Int>>,List<Pair<Int,Int>>> {
  val sorted=timed.sortedWith(compareBy({it.second},{it.first}))
  return sorted.filter{it.second/60<startHour} to sorted.filter{it.second/60>startHour+16}
 }
}
